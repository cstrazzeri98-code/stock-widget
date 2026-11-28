package io.github.sebytzr16.stockwidget.ui.news

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import io.github.sebytzr16.stockwidget.core.YahooClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

private const val MAX_BYTES = 512 * 1024
private const val MAX_DISK_FILES = 200
private const val MAX_DISK_BYTES = 16L * 1024 * 1024
private const val MAX_REDIRECTS = 3
private const val MAX_DECODE_PX = 256
private const val MAX_DECODE_PIXELS = MAX_DECODE_PX * MAX_DECODE_PX
private val imageHosts = setOf("media.zenfs.com", "s.yimg.com")

internal fun newsImageUri(url: String): URI? =
    runCatching { URI(url) }.getOrNull()?.takeIf {
        it.scheme.equals("https", ignoreCase = true) && it.host?.lowercase() in imageHosts &&
            it.rawUserInfo == null && (it.port == -1 || it.port == 443)
    }

internal fun newsImageRedirect(from: URI, location: String): URI? =
    runCatching { from.resolve(location) }.getOrNull()
        ?.let { newsImageUri(it.toString()) }
        ?.takeIf { it.host.equals(from.host, ignoreCase = true) }

internal fun newsImageSample(width: Int, height: Int, maxPx: Int): Int? {
    if (width <= 0 || height <= 0 || maxPx !in 1..MAX_DECODE_PX) return null
    var sample = 1L
    while (true) {
        val w = (width + sample - 1) / sample
        val h = (height + sample - 1) / sample
        if (w <= maxPx && h <= maxPx && w * h <= MAX_DECODE_PIXELS) return sample.toInt()
        sample *= 2
        if (sample > Int.MAX_VALUE) return null
    }
}

internal fun <T> downloadNewsImage(
    initial: URI,
    openConnection: (URI) -> HttpURLConnection,
    decode: (ByteArray) -> T?,
): T? {
    if (newsImageUri(initial.toString()) == null) return null
    var uri = initial
    repeat(MAX_REDIRECTS + 1) { hop ->
        val connection = try {
            openConnection(uri)
        } catch (_: IOException) {
            return null
        }
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 12_000
            connection.setRequestProperty("User-Agent", YahooClient.USER_AGENT)
            connection.setRequestProperty("Accept", "image/*")
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    if (connection.contentLengthLong > MAX_BYTES) return null
                    return connection.inputStream.use(::boundedBytes)?.let(decode)
                }
                301, 302, 303, 307, 308 -> {
                    if (hop == MAX_REDIRECTS) return null
                    val location = connection.getHeaderField("Location") ?: return null
                    uri = newsImageRedirect(uri, location) ?: return null
                }
                else -> return null
            }
        } catch (_: IOException) {
            return null
        } finally {
            connection.disconnect()
        }
    }
    return null
}

private fun boundedBytes(input: InputStream): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) return out.toByteArray()
        if (out.size() + read > MAX_BYTES) return null
        out.write(buffer, 0, read)
    }
}

internal fun <T> decodeNewsImage(
    bytes: ByteArray,
    bounds: (ByteArray) -> Pair<Int, Int>,
    decode: (ByteArray, Int) -> T?,
    dimensions: (T) -> Pair<Int, Int>,
    release: (T) -> Unit,
): T? {
    if (bytes.isEmpty()) return null
    val (width, height) = bounds(bytes)
    val sample = newsImageSample(width, height, MAX_DECODE_PX) ?: return null
    val image = decode(bytes, sample) ?: return null
    val (w, h) = dimensions(image)
    if (w in 1..MAX_DECODE_PX && h in 1..MAX_DECODE_PX && w.toLong() * h <= MAX_DECODE_PIXELS) return image
    release(image)
    return null
}

internal fun trimNewsImageCache(dir: File) {
    val files = dir.listFiles()?.filter { it.isFile } ?: return
    var bytes = files.sumOf { it.length() }
    var count = files.size
    for (file in files.sortedBy { it.lastModified() }) {
        if (count <= MAX_DISK_FILES && bytes <= MAX_DISK_BYTES) break
        val length = file.length()
        if (file.delete()) {
            bytes -= length
            count--
        }
    }
}

/** Coalesces thumbnail downloads and bounds memory, response size and disk use. */
object NewsImageLoader {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val diskLock = Any()
    private var diskInitialized = false
    private val pending = HashMap<String, Deferred<Bitmap?>>()
    private val memory = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun load(context: Context, url: String): Bitmap? {
        val uri = newsImageUri(url) ?: return null
        val dir = File(context.applicationContext.cacheDir, "news-thumbs")
        val call = synchronized(lock) {
            memory.get(url)?.let { return it }
            pending[url] ?: scope.async(start = CoroutineStart.LAZY) {
                synchronized(diskLock) {
                    if (!diskInitialized) {
                        trimNewsImageCache(dir)
                        diskInitialized = true
                    }
                }
                val file = fileFor(dir, url)
                val bitmap = readDisk(file) ?: downloadNewsImage(
                    uri, { it.toURL().openConnection() as HttpURLConnection }, ::decode,
                )?.also { writeDisk(file, it) }
                if (bitmap != null) memory.put(url, bitmap)
                bitmap
            }.also { request ->
                pending[url] = request
                request.invokeOnCompletion { synchronized(lock) { pending.remove(url, request) } }
            }
        }
        return call.await()
    }

    private fun decode(bytes: ByteArray): Bitmap? = try {
        decodeNewsImage(
            bytes,
            bounds = { data ->
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(data, 0, data.size, options)
                options.outWidth to options.outHeight
            },
            decode = { data, sample ->
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(data, 0, data.size, options)
            },
            dimensions = { it.width to it.height },
            release = Bitmap::recycle,
        )
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun readDisk(file: File): Bitmap? {
        if (!file.isFile || file.length() > MAX_BYTES) return null
        return try {
            file.inputStream().use(::boundedBytes)?.let(::decode)
        } catch (_: IOException) {
            null
        }
    }

    private fun writeDisk(file: File, bitmap: Bitmap) {
        synchronized(diskLock) {
            val dir = file.parentFile ?: return
            if (!dir.isDirectory && !dir.mkdirs()) return
            try {
                val temp = File.createTempFile("thumb-", ".tmp", dir)
                try {
                    val compressed = temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    if (compressed && temp.length() <= MAX_BYTES) {
                        Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                    }
                } finally {
                    temp.delete()
                    trimNewsImageCache(dir)
                }
            } catch (_: IOException) {
                // The thumbnail remains available in memory.
            }
        }
    }

    private fun fileFor(dir: File, url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return File(dir, digest.joinToString("") { "%02x".format(it) } + ".img")
    }
}
