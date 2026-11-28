package io.github.sebytzr16.stockwidget.core.news

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/** Thumbnail choice and publisher domain reading for news sources. */
object NewsMedia {

    /** The smallest image Yahoo serves is 140x140; anything smaller looks blurry in a list. */
    const val MIN_THUMBNAIL_PX = 140

    data class Thumbnail(val url: String, val width: Int, val height: Int) {
        val area: Long get() = width.toLong() * height
    }

    /**
     * The smallest thumbnail at least [minPx] on its short side, so a list card stays sharp
     * without downloading a full-size photo. When the source only has smaller images, the
     * largest available one is returned so the card is not upscaled; null means there is
     * nothing to show.
     */
    fun pick(resolutions: List<Thumbnail>, minPx: Int = MIN_THUMBNAIL_PX): Thumbnail? {
        val usable = resolutions.filter { it.url.isNotBlank() && it.width > 0 && it.height > 0 }
        if (usable.isEmpty()) return null
        return usable.filter { minOf(it.width, it.height) >= minPx }.minByOrNull { it.area }
            ?: usable.maxByOrNull { it.area }
    }

    /** The publisher's host without "www.", e.g. "reuters.com"; null when [link] is not a URL. */
    fun domain(link: String): String? {
        if (link.isBlank()) return null
        return try {
            val host = URI(link.trim()).host?.lowercase(Locale.ROOT) ?: return null
            host.removePrefix("www.").takeIf { it.isNotBlank() }
        } catch (_: URISyntaxException) {
            null
        }
    }
}
