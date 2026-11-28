package io.github.sebytzr16.stockwidget.ui.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI

class NewsImageLoaderTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun thumbnailUrlsMustUseAnExactHttpsFixtureHost() {
        assertNotNull(newsImageUri("https://media.zenfs.com/image.jpg"))
        assertNotNull(newsImageUri("https://S.YIMG.COM:443/image.jpg"))
        for (url in listOf(
            "http://media.zenfs.com/image.jpg",
            "https://media.zenfs.com.evil.invalid/image.jpg",
            "https://evil.invalid@media.zenfs.com/image.jpg",
            "https://s.yimg.com:8443/image.jpg",
            "https://127.0.0.1/image.jpg",
            "//s.yimg.com/image.jpg",
        )) {
            assertNull(url, newsImageUri(url))
        }
    }

    @Test
    fun redirectsStayOnTheOriginalHttpsHost() {
        val start = newsImageUri("https://media.zenfs.com/path/image.jpg")!!
        assertEquals("https://media.zenfs.com/next.jpg", newsImageRedirect(start, "../next.jpg").toString())
        assertNull(newsImageRedirect(start, "//s.yimg.com/next.jpg"))
        assertNull(newsImageRedirect(start, "http://media.zenfs.com/next.jpg"))
        assertNull(newsImageRedirect(start, "https://evil.invalid/next.jpg"))
    }

    @Test
    fun decodingCapsBothAxesEvenForExtremelyNarrowImages() {
        assertEquals(1, newsImageSample(256, 256, 256))
        assertEquals(2, newsImageSample(257, 256, 256))
        assertEquals(512, newsImageSample(1, 100_000, 256))
        assertEquals(512, newsImageSample(100_000, 1, 256))
        assertEquals(8_388_608, newsImageSample(Int.MAX_VALUE, Int.MAX_VALUE, 256))
        assertNull(newsImageSample(0, 1, 256))
    }

    @Test
    fun downloaderFollowsOnlySameHostRedirectsAndLimitsHopCount() {
        val start = newsImageUri("https://media.zenfs.com/image")!!
        val requests = mutableListOf<FakeConnection>()
        fun download(location: String, loop: Boolean = false) = downloadNewsImage(start, { uri ->
            val redirect = uri == start || loop
            FakeConnection(uri, if (redirect) 302 else 200, if (redirect) location else null, byteArrayOf(1))
                .also { requests += it }
        }, ByteArray::size)
        assertEquals(1, download("/next"))
        assertEquals(listOf("/image", "/next"), requests.map { it.url.path })
        assertTrue(requests.all { it.disconnected && !it.instanceFollowRedirects && !it.useCaches })
        requests.clear()
        assertNull(download("//s.yimg.com/next"))
        assertEquals(1, requests.size)
        requests.clear()
        assertNull(download("/loop", loop = true))
        assertEquals(4, requests.size)
    }

    @Test
    fun downloadRejectsOversizedDeclaredAndStreamingResponses() {
        val start = newsImageUri("https://media.zenfs.com/image")!!
        val cap = 512 * 1024
        val declared = FakeConnection(start, 200, length = cap + 1L)
        val streamed = FakeConnection(start, 200, body = ByteArray(cap + 1))
        for (connection in listOf(declared, streamed)) {
            val result = downloadNewsImage<Int>(start, { connection }) { error("oversized data reached decode") }
            assertNull(result)
            assertTrue(connection.disconnected)
        }
        assertFalse(declared.openedBody)
        assertTrue(streamed.openedBody)
        assertEquals(cap, downloadNewsImage(start, { FakeConnection(start, 200, body = ByteArray(cap)) }, ByteArray::size))
    }

    @Test
    fun decodeUsesSampleAndRejectsOversizedResult() {
        var released = false
        val result = decodeNewsImage(
            byteArrayOf(1),
            bounds = { 1 to 100_000 },
            decode = { _, sample ->
                assertEquals(512, sample)
                1 to 257
            },
            dimensions = { it },
            release = { released = true },
        )
        assertNull(result)
        assertTrue(released)
    }

    @Test
    fun trimmingEnforcesBothDiskLimitsAndEvictsOldest() {
        val byteDir = temp.newFolder("bytes")
        val oldest = File(byteDir, "old.img")
        val newest = File(byteDir, "new.img")
        for (file in listOf(oldest, newest)) RandomAccessFile(file, "rw").use { it.setLength(9L * 1024 * 1024) }
        assertTrue(oldest.setLastModified(1_700_000_000_000L))
        assertTrue(newest.setLastModified(1_700_000_010_000L))
        trimNewsImageCache(byteDir)
        assertFalse(oldest.exists())
        assertTrue(newest.exists())

        val countDir = temp.newFolder("count")
        repeat(201) { File(countDir, it.toString() + ".img").writeBytes(byteArrayOf(1)) }
        trimNewsImageCache(countDir)
        assertEquals(200, countDir.listFiles()!!.size)
    }

    private class FakeConnection(
        uri: URI,
        private val code: Int,
        private val location: String? = null,
        private val body: ByteArray = byteArrayOf(),
        private val length: Long = -1,
    ) : HttpURLConnection(uri.toURL()) {
        var disconnected = false
        var openedBody = false
        override fun getResponseCode() = code
        override fun getContentLengthLong() = length
        override fun getHeaderField(name: String?) = location.takeIf { name == "Location" }
        override fun getInputStream() = ByteArrayInputStream(body).also { openedBody = true }
        override fun disconnect() { disconnected = true }
        override fun connect() = Unit
        override fun usingProxy() = false
    }
}
