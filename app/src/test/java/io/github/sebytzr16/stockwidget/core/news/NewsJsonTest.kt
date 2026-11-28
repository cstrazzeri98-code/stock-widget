package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsCategory
import io.github.sebytzr16.stockwidget.core.NewsItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsJsonTest {

    @Test
    fun oldFourFieldItemsStillDecode() {
        // The shape the detail screen used before categories and images existed.
        val json = """
            [{"title":"Acme beats estimates","publisher":"Reuters","link":"https://reuters.com/a","time":1500000000000}]
        """.trimIndent()
        val cached = NewsJson.decode(json)
        assertEquals(1, cached!!.items.size)
        val item = cached.items[0]
        assertEquals("Acme beats estimates", item.title)
        assertEquals("Reuters", item.publisher)
        assertEquals("https://reuters.com/a", item.link)
        assertEquals(1_500_000_000_000L, item.time)
        assertEquals(NewsCategory.NEWS, item.category)
        assertNull(item.thumbnailUrl)
        assertFalse(item.isUnverified)
    }

    @Test
    fun defensiveFullFieldNameEnvelopeStillDecodes() {
        // No shipped build wrote this shape; the decoder accepts it defensively so a cache from
        // an experimental or older build still opens instead of being discarded. The real disk
        // path (encode -> file -> decode) is covered by RepositoryNewsTest.
        val json = """
            {"v":1,"items":[
              {"title":"Acme news","publisher":"AP","link":"https://apnews.com/x","time":42,
               "category":"INSIDER","relatedSymbols":["AAPL"]}
            ]}
        """.trimIndent()
        val cached = NewsJson.decode(json)!!
        assertEquals(42L, cached.items.single().time)
        assertEquals(NewsCategory.INSIDER, cached.items.single().category)
        assertEquals(listOf("AAPL"), cached.items.single().relatedSymbols)
    }

    @Test
    fun roundTripKeepsEveryOptionalField() {
        val item = NewsItem(
            title = "Acme shares climb",
            publisher = "Reuters",
            link = "https://reuters.com/a",
            time = 1_700_000_000_000L,
            id = "id-1",
            summary = "Short teaser",
            thumbnailUrl = "https://images.example/t.jpg",
            thumbnailWidth = 140,
            thumbnailHeight = 140,
            category = NewsCategory.ANALYST_RUMOR,
            sourceUrl = "reuters.com",
            relatedSymbols = listOf("ACME", "OTHER"),
            alsoReportedBy = listOf("Yahoo Finance"),
            isUnverified = true,
        )
        val cached = NewsJson.decode(NewsJson.encode(savedAt = 1L, key = "ACME,OTHER", items = listOf(item)))!!
        assertEquals(1L, cached.savedAt)
        assertEquals("ACME,OTHER", cached.key)
        assertEquals(item, cached.items.single())
    }

    @Test
    fun unreadableCacheIsIgnored() {
        assertNull(NewsJson.decode(""))
        assertNull(NewsJson.decode("{not json"))
        assertNull(NewsJson.decode("42"))
    }

    @Test
    fun itemsWithoutTitlesAreSkippedInsteadOfFailingTheList() {
        val json = """[{"publisher":"AP","link":"https://apnews.com/x","time":1},{"title":"Kept","publisher":"AP","link":"https://apnews.com/y","time":2}]"""
        val cached = NewsJson.decode(json)!!
        assertEquals(1, cached.items.size)
        assertTrue(cached.items.single().title == "Kept")
    }
}
