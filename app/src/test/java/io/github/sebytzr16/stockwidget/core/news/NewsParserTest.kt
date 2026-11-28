package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsCategory
import io.github.sebytzr16.stockwidget.core.YahooParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parses the two real samples saved under test resources (AAPL, fetched 2026-11-28). */
class NewsParserTest {

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/news/$name")).use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun searchNewsCarriesIdsThumbnailsCategoriesAndTickers() {
        val items = YahooParser.parseNews(fixture("aapl_search.json"))
        assertEquals(8, items.size)

        val first = items.first()
        assertEquals("467ed26f-1a02-3d56-9553-19323c00aaf0", first.id)
        assertEquals("24/7 Wall St.", first.publisher)
        assertEquals(1_795_881_302_000L, first.time)
        assertNotNull(first.thumbnailUrl)
        assertTrue(first.thumbnailUrl!!.contains("140"))
        assertEquals(140, first.thumbnailWidth)
        assertEquals(140, first.thumbnailHeight)
        assertEquals("finance.yahoo.com", first.sourceUrl)
        assertTrue("AAPL" in first.relatedSymbols)
        assertEquals(NewsCategory.NEWS, first.category)
        assertEquals(first.publisher, first.sourceName)
    }

    @Test
    fun insiderStoryIsClassifiedAndStoriesWithoutImagesStayNull() {
        val items = YahooParser.parseNews(fixture("aapl_search.json"))
        val insider = items.first { it.title.contains("COO") }
        assertEquals(NewsCategory.INSIDER, insider.category)

        val noImage = items.last()
        assertEquals("Investing.com", noImage.publisher)
        assertNull(noImage.thumbnailUrl)
        assertEquals(0, noImage.thumbnailWidth)
        assertEquals(0, noImage.thumbnailHeight)
    }

    @Test
    fun rssFeedParsesHeadlinesSourcesAndDates() {
        val items = NewsRss.parse(fixture("aapl_rss.xml"))
        assertEquals(19, items.size)

        val first = items.first()
        assertEquals("The Big Long? Michael Burry Closes Nasdaq-100 Short, Says His Portfolio Is Now Almost Entirely Long", first.title)
        assertEquals("247wallst.com", first.publisher)
        assertEquals("247wallst.com", first.sourceUrl)
        assertTrue(first.link.endsWith("/the-big-long-michael-burry-closes-nasdaq-100-short-says-his-portfolio-is-now-almost-entirely-long/"))
        assertTrue("tsrc=rss" !in first.link)
        assertEquals(1_795_881_302_000L, first.time)
        assertNotNull(first.summary)
        assertTrue(first.relatedSymbols.isEmpty())
    }

    @Test
    fun malformedFeedShowsNothingInsteadOfThrowing() {
        assertTrue(NewsRss.parse("").isEmpty())
        assertTrue(NewsRss.parse("<rss><channel><item><title>x").isEmpty())
        assertEquals(0L, NewsRss.parseTime("not a date"))
    }
}
