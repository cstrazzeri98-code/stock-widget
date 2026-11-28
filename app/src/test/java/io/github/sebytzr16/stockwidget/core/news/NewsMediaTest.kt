package io.github.sebytzr16.stockwidget.core.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewsMediaTest {

    private fun thumb(url: String, width: Int, height: Int) = NewsMedia.Thumbnail(url, width, height)

    @Test
    fun picksTheSmallestResolutionAtLeastTheMinimum() {
        val picked = NewsMedia.pick(
            listOf(
                thumb("original.jpg", 2560, 1743),
                thumb("medium.jpg", 600, 400),
                thumb("small.jpg", 140, 140),
                thumb("tiny.jpg", 64, 64),
            ),
        )
        assertEquals("small.jpg", picked?.url)
        assertEquals(140, picked?.width)
    }

    @Test
    fun fallsBackToTheLargestUsableImageWhenAllAreSmall() {
        val picked = NewsMedia.pick(listOf(thumb("a.jpg", 120, 90), thumb("b.jpg", 60, 60)))
        assertEquals("a.jpg", picked?.url)
    }

    @Test
    fun noUsableResolutionMeansNoThumbnail() {
        assertNull(NewsMedia.pick(emptyList()))
        assertNull(NewsMedia.pick(listOf(thumb("", 140, 140), thumb("x.jpg", 0, 0))))
    }

    @Test
    fun publisherDomainComesFromTheLink() {
        assertEquals("reuters.com", NewsMedia.domain("https://www.reuters.com/markets/x?y=1"))
        assertEquals("finance.yahoo.com", NewsMedia.domain("https://finance.yahoo.com/markets/stocks/articles/a.html"))
        assertNull(NewsMedia.domain("not a url"))
        assertNull(NewsMedia.domain(""))
    }
}
