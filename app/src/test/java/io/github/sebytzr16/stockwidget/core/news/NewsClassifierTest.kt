package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsClassifierTest {

    private fun category(title: String, publisher: String = "Reuters", link: String = "https://www.reuters.com/x") =
        NewsClassifier.category(title, publisher, link)

    private fun classify(title: String, publisher: String = "Reuters", link: String = "https://www.reuters.com/x") =
        NewsClassifier.classify(title, publisher, link)

    @Test
    fun pressReleasePublishersAreOfficial() {
        assertEquals(NewsCategory.OFFICIAL, category("Acme raises outlook", "Business Wire"))
        assertEquals(NewsCategory.OFFICIAL, category("Acme raises outlook", "PR Newswire"))
        assertEquals(NewsCategory.OFFICIAL, category("Acme raises outlook", "n/a", "https://www.globenewswire.com/news/1"))
    }

    @Test
    fun announcementAndQuarterlyWordingIsOfficial() {
        assertEquals(NewsCategory.OFFICIAL, category("Acme announces new plant"))
        assertEquals(NewsCategory.OFFICIAL, category("Acme reports Q3 results"))
        assertEquals(NewsCategory.OFFICIAL, category("Acme declares quarterly dividend"))
    }

    @Test
    fun insiderFilingsAreInsider() {
        assertEquals(NewsCategory.INSIDER, category("Form 4: Acme CFO sells shares"))
        assertEquals(NewsCategory.INSIDER, category("Acme COO has now filed to sell $39 million of stock"))
        assertEquals(NewsCategory.INSIDER, category("An insider bought shares last week"))
    }

    @Test
    fun insiderFilingsDistributedByANewswireStayInsider() {
        assertEquals(NewsCategory.INSIDER, category("Form 4: Acme CFO sells shares", "Business Wire"))
        assertEquals(
            NewsCategory.INSIDER,
            category("Acme insider sells shares", "n/a", "https://www.globenewswire.com/news/1"),
        )
    }

    @Test
    fun rumorWordingOnAnOfficialReleaseIsNotUnverified() {
        val official = classify("Acme comments on market rumor", "Business Wire")
        assertEquals(NewsCategory.OFFICIAL, official.category)
        assertFalse(official.unverified)
        val filing = classify("Acme insider reportedly sells shares", "Business Wire")
        assertEquals(NewsCategory.INSIDER, filing.category)
        assertFalse(filing.unverified)
    }

    @Test
    fun analystActionsAreAnalystRumorButNotUnverified() {
        val upgrade = classify("Broker upgrades Acme to Buy with $50 price target")
        assertEquals(NewsCategory.ANALYST_RUMOR, upgrade.category)
        assertFalse(upgrade.unverified)
        assertEquals(NewsCategory.ANALYST_RUMOR, category("Analyst downgrades Acme on margin worry"))
    }

    @Test
    fun rumorWordingIsUnverified() {
        assertTrue(classify("Acme reportedly in talks to buy a rival").unverified)
        assertTrue(classify("Rumor: Acme may raise capital").unverified)
        assertEquals(NewsCategory.ANALYST_RUMOR, category("Acme reportedly in talks to buy a rival"))
    }

    @Test
    fun everythingElseIsPlainNews() {
        val plain = classify("Acme shares climb after strong month")
        assertEquals(NewsCategory.NEWS, plain.category)
        assertFalse(plain.unverified)
    }
}
