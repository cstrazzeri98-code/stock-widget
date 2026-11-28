package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsCategory
import io.github.sebytzr16.stockwidget.core.NewsItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsDedupeTest {

    private fun item(
        title: String,
        link: String,
        publisher: String = "Reuters",
        time: Long = 1_000L,
        symbols: List<String> = emptyList(),
        thumbnail: String? = null,
    ) = NewsItem(
        title = title,
        publisher = publisher,
        link = link,
        time = time,
        relatedSymbols = symbols,
        thumbnailUrl = thumbnail,
        category = NewsCategory.NEWS,
    )

    @Test
    fun canonicalLinkIgnoresTrackingParametersHostCaseAndTrailingSlash() {
        val a = NewsDedupe.canonicalLink("https://www.reuters.com/story/acme-1/?utm_source=app#top")
        val b = NewsDedupe.canonicalLink("http://reuters.com/story/acme-1")
        assertEquals(a, b)
        assertEquals("reuters.com/story/acme-1", a)
    }

    @Test
    fun cleanLinkDropsOnlyTrackingParameters() {
        assertEquals(
            "https://example.com/a?id=7",
            NewsDedupe.cleanLink("https://example.com/a?id=7&utm_medium=social&.tsrc=rss#x"),
        )
    }

    @Test
    fun jaccardSimilarityMatchesRewordedButNotDifferentHeadlines() {
        assertEquals(1.0, NewsDedupe.similarity("Acme shares climb on results", "Shares climb on Acme results"), 1e-9)
        assertTrue(NewsDedupe.similarity(
            "Acme shares climb on strong quarterly results and higher outlook",
            "Acme shares climb on strong quarterly results and a higher outlook",
        ) >= NewsDedupe.DEFAULT_THRESHOLD)
        assertTrue(NewsDedupe.similarity(
            "Acme shares climb on strong quarterly results",
            "Regulator fines a different company",
        ) < NewsDedupe.DEFAULT_THRESHOLD)
        assertFalse(NewsDedupe.normalizeTitle("Hello,  World!").contains(","))
    }

    @Test
    fun sameCanonicalLinkMergesAndKeepsEveryPublisher() {
        val older = item(
            "Acme beats estimates", "https://www.reuters.com/a?utm_source=x", "Reuters", 900L,
            symbols = listOf("ACME"), thumbnail = null,
        )
        val newer = item(
            "Acme beats estimates", "https://finance.yahoo.com/a", "Yahoo Finance", 1_000L,
            symbols = listOf("ACME", "YHOO"), thumbnail = "https://img/1.jpg",
        )
        val merged = NewsDedupe.merge(listOf(older, newer))
        assertEquals(1, merged.size)
        assertEquals("Yahoo Finance", merged[0].publisher)
        assertEquals(1_000L, merged[0].time)
        assertEquals(listOf("Reuters"), merged[0].alsoReportedBy)
        assertEquals("https://img/1.jpg", merged[0].thumbnailUrl)
        assertEquals(listOf("ACME", "YHOO"), merged[0].relatedSymbols)
    }

    @Test
    fun nearIdenticalTitlesMergeEvenWithDifferentLinks() {
        val first = item("Acme shares climb on strong quarterly results", "https://a.com/1", "A", 2_000L)
        val second = item("Acme shares climb on strong quarterly results", "https://b.com/2", "B", 1_000L)
        val merged = NewsDedupe.merge(listOf(first, second))
        assertEquals(1, merged.size)
        assertEquals(listOf("B"), merged[0].alsoReportedBy)
    }

    @Test
    fun differentStoriesStaySeparateAndAreSortedNewestFirst() {
        val older = item("Acme shares climb", "https://a.com/1", time = 1_000L)
        val newer = item("Regulator fines another company", "https://b.com/2", time = 2_000L)
        val merged = NewsDedupe.merge(listOf(older, newer))
        assertEquals(2, merged.size)
        assertEquals(newer.link, merged[0].link)
    }

    @Test
    fun taggingAddsTheSymbolOnce() {
        val tagged = item("Acme news", "https://a.com/1").taggedWith("acme").taggedWith("ACME")
        assertEquals(listOf("ACME"), tagged.relatedSymbols)
    }

    @Test
    fun aPublisherAndItsDomainAreNotListedAsTwoSources() {
        val name = item("Acme beats estimates", "https://a.com/1", "24/7 Wall St.", 2_000L)
        val domain = item("Acme beats estimates", "https://b.com/2", "247wallst.com", 1_000L)
        assertEquals(emptyList<String>(), NewsDedupe.merge(listOf(name, domain)).single().alsoReportedBy)
    }
}
