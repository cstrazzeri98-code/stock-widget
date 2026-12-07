package io.github.sebytzr16.stockwidget.core.fundamentals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FundamentalsRulesTest {

    private val now = 1_800_000_000_000L

    @Test
    fun equityShowsCompanyFinancialsAndOwnershipCards() {
        assertEquals(
            listOf(
                FundamentalsCard.KEY_STATS,
                FundamentalsCard.COMPANY,
                FundamentalsCard.FINANCIALS,
                FundamentalsCard.DIVIDENDS,
                FundamentalsCard.ANALYSTS,
                FundamentalsCard.EARNINGS,
                FundamentalsCard.OWNERSHIP,
            ),
            FundamentalsRules.cards(InstrumentKind.EQUITY),
        )
    }

    @Test
    fun fundsShowFundFactsInsteadOfCompanyFinancials() {
        val cards = FundamentalsRules.cards(FundamentalsRules.instrument("SPY", "ETF"))
        assertEquals(listOf(FundamentalsCard.KEY_STATS, FundamentalsCard.ETF, FundamentalsCard.DIVIDENDS), cards)
        assertFalse(FundamentalsCard.COMPANY in cards)
        assertFalse(FundamentalsCard.FINANCIALS in cards)
        assertFalse(FundamentalsCard.ANALYSTS in cards)
        // A mutual fund decodes like an ETF: same cards, same data.
        assertEquals(cards, FundamentalsRules.cards(FundamentalsRules.instrument("VFIAX", "MUTUALFUND")))
    }

    @Test
    fun indexAndCryptoNeverGetCompanyOrAnalystCards() {
        val index = FundamentalsRules.cards(FundamentalsRules.instrument("^GSPC", "INDEX"))
        assertEquals(listOf(FundamentalsCard.KEY_STATS, FundamentalsCard.INDEX), index)
        assertFalse(FundamentalsCard.FINANCIALS in index)
        assertFalse(FundamentalsCard.ANALYSTS in index)
        assertFalse(FundamentalsCard.OWNERSHIP in index)

        val crypto = FundamentalsRules.cards(FundamentalsRules.instrument("BTC-USD", "CRYPTOCURRENCY"))
        assertEquals(listOf(FundamentalsCard.KEY_STATS, FundamentalsCard.CRYPTO), crypto)
        assertFalse(FundamentalsCard.ETF in crypto)
    }

    @Test
    fun currenciesAndFuturesKeepOnlyTheStatsCard() {
        for (type in listOf("CURRENCY", "FUTURE", "")) {
            assertEquals(listOf(FundamentalsCard.KEY_STATS), FundamentalsRules.cards(FundamentalsRules.instrument("EURUSD=X", type)))
        }
        // A caret symbol marks an index even when the stored type is still blank.
        assertEquals(InstrumentKind.INDEX, FundamentalsRules.instrument("^IXIC", ""))
    }

    @Test
    fun paymentCadenceComesFromTheAnnualRateAndTheLastPayment() {
        assertEquals(DividendFrequency.ANNUAL, FundamentalsRules.frequency(1.2, 1.2))
        assertEquals(DividendFrequency.SEMIANNUAL, FundamentalsRules.frequency(1.0, 0.5))
        assertEquals(DividendFrequency.QUARTERLY, FundamentalsRules.frequency(0.96, 0.24))
        assertEquals(DividendFrequency.MONTHLY, FundamentalsRules.frequency(2.4, 0.2))
        assertEquals(DividendFrequency.UNKNOWN, FundamentalsRules.frequency(null, 0.24))
        assertEquals(DividendFrequency.UNKNOWN, FundamentalsRules.frequency(0.96, null))
        assertEquals(DividendFrequency.UNKNOWN, FundamentalsRules.frequency(0.0, 0.24))
        assertEquals(DividendFrequency.UNKNOWN, FundamentalsRules.frequency(0.96, -0.24))
        assertEquals(DividendFrequency.UNKNOWN, FundamentalsRules.frequency(0.96, 0.3))
    }

    @Test
    fun aSnapshotIsStaleOnlyAfterADay() {
        val fresh = fundamentals(fetchedAt = now)
        assertFalse(FundamentalsRules.isStale(fresh, now))
        assertFalse(FundamentalsRules.isStale(fresh, now + FundamentalsRules.CACHE_TTL_MS))
        assertTrue(FundamentalsRules.isStale(fresh, now + FundamentalsRules.CACHE_TTL_MS + 1))
        assertTrue("an unknown fetch time is never treated as fresh", FundamentalsRules.isStale(fundamentals(fetchedAt = 0L), now))
    }

    @Test
    fun pruningDropsTheExpiredSnapshotsSoTheCacheCannotGrowForever() {
        val values = mapOf(
            "FRESH" to fundamentals(fetchedAt = now),
            "OLD" to fundamentals(fetchedAt = now - FundamentalsRules.CACHE_TTL_MS - 1L),
            "UNKNOWN" to fundamentals(fetchedAt = 0L),
        )
        assertEquals(setOf("FRESH"), FundamentalsRules.prune(values, now).keys)
        assertTrue(FundamentalsRules.prune(emptyMap(), now).isEmpty())
    }

    @Test
    fun dividendIncomeNeedsBothTheRateAndOwnedShares() {
        assertEquals(9.6, FundamentalsRules.estimatedAnnualIncome(0.96, 10.0)!!, 1e-9)
        assertNull(FundamentalsRules.estimatedAnnualIncome(null, 10.0))
        assertNull(FundamentalsRules.estimatedAnnualIncome(0.96, null))
        assertNull(FundamentalsRules.estimatedAnnualIncome(0.0, 10.0))
        assertNull(FundamentalsRules.estimatedAnnualIncome(0.96, 0.0))
    }

    private fun fundamentals(fetchedAt: Long) = Fundamentals(
        symbol = "AAPL",
        fetchedAt = fetchedAt,
        currency = "USD",
        type = "EQUITY",
        stats = Fundamentals.Stats(marketCap = 1.0),
    )
}
