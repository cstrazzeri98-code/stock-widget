package io.github.sebytzr16.stockwidget.core.screener

import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.Watchlist
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenerTest {

    private fun quote(symbol: String, price: Double, prev: Double, currency: String = "USD") = Quote(
        symbol = symbol, name = symbol, price = price, previousClose = prev, currency = currency,
    )

    private fun fundamentals(
        symbol: String,
        cap: Double? = null,
        pe: Double? = null,
        yield: Double? = null,
        sector: String? = null,
    ) = Fundamentals(
        symbol = symbol,
        fetchedAt = 1L,
        currency = "USD",
        stats = Fundamentals.Stats(marketCap = cap),
        company = sector?.let { Fundamentals.Company(sector = it) },
        financials = pe?.let { Fundamentals.Financials(peTrailing = it) },
        dividends = yield?.let { Fundamentals.Dividends(yield = it) },
    )

    private val market = MarketData(
        quotes = mapOf(
            "AAPL" to quote("AAPL", 210.0, 200.0),
            "MSFT" to quote("MSFT", 300.0, 320.0),
            "JNJ" to quote("JNJ", 150.0, 149.0),
            "BARE" to quote("BARE", 10.0, 10.0),
        ),
        fundamentals = mapOf(
            "AAPL" to fundamentals("AAPL", cap = 3.0e12, pe = 30.0, yield = 0.005, sector = "Technology"),
            "MSFT" to fundamentals("MSFT", cap = 2.8e12, pe = 35.0, yield = 0.008, sector = "Technology"),
            "JNJ" to fundamentals("JNJ", cap = 4.0e11, pe = 15.0, yield = 0.03, sector = "Healthcare"),
        ),
    )

    private fun user(vararg lists: List<String>) = UserData(
        items = lists.toList().flatten().distinct().map { WatchItem(it, it) },
        watchlists = lists.mapIndexed { i, symbols ->
            Watchlist(if (i == 0) "default" else "list-$i", "List $i", symbols)
        },
        activeWatchlistId = "default",
    )

    @Test
    fun noCriteriaReturnsEveryPricedSymbolAcrossAllLists() {
        val u = user(listOf("AAPL", "MSFT"), listOf("JNJ", "BARE"))
        val rows = Screener.screen(u, market, ScreenCriteria())
        // Sorted by day change desc by default: AAPL +5%, JNJ +0.67%, MSFT -6.25%, BARE 0%.
        assertEquals(listOf("AAPL", "JNJ", "BARE", "MSFT"), rows.map { it.symbol })
    }

    @Test
    fun changeAndPeBoundsFilterAsExpected() {
        val u = user(listOf("AAPL", "MSFT", "JNJ"))
        val gainers = Screener.screen(u, market, ScreenCriteria(changeMin = 0.0))
        assertEquals(setOf("AAPL", "JNJ"), gainers.map { it.symbol }.toSet())

        val cheap = Screener.screen(u, market, ScreenCriteria(peMin = 10.0, peMax = 20.0))
        assertEquals(listOf("JNJ"), cheap.map { it.symbol })
    }

    @Test
    fun yieldAndMarketCapThresholdsAndSectorFilter() {
        val u = user(listOf("AAPL", "MSFT", "JNJ"))
        assertEquals(setOf("JNJ", "MSFT"), Screener.screen(u, market, ScreenCriteria(yieldMin = 0.007)).map { it.symbol }.toSet())
        assertEquals(
            setOf("AAPL", "MSFT"),
            Screener.screen(u, market, ScreenCriteria(marketCapMin = 1.0e12)).map { it.symbol }.toSet(),
        )
        assertEquals(
            setOf("AAPL", "MSFT"),
            Screener.screen(u, market, ScreenCriteria(sector = "Technology")).map { it.symbol }.toSet(),
        )
        assertEquals(setOf("JNJ"), Screener.screen(u, market, ScreenCriteria(sector = "Healthcare")).map { it.symbol }.toSet())
    }

    @Test
    fun aRequiredFigureThatIsMissingExcludesTheRow() {
        // BARE has no fundamentals, so any P/E, yield or cap bound drops it.
        val u = user(listOf("AAPL", "BARE"))
        assertEquals(listOf("AAPL"), Screener.screen(u, market, ScreenCriteria(peMin = 1.0)).map { it.symbol })
        // A sector filter also drops a symbol whose sector is unknown.
        assertEquals(listOf("AAPL"), Screener.screen(u, market, ScreenCriteria(sector = "Technology")).map { it.symbol })
        // The day change comes from the quote, so it still matches.
        assertEquals(setOf("AAPL", "BARE"), Screener.screen(u, market, ScreenCriteria(changeMin = -1.0)).map { it.symbol }.toSet())
    }

    @Test
    fun sortModesOrderByDescendingValueWithMissingLastAndNameAscending() {
        val u = user(listOf("AAPL", "MSFT", "JNJ", "BARE"))
        assertEquals(listOf("MSFT", "AAPL", "JNJ", "BARE"), Screener.screen(u, market, ScreenCriteria(sort = ScreenSort.PE)).map { it.symbol })
        assertEquals(listOf("JNJ", "MSFT", "AAPL", "BARE"), Screener.screen(u, market, ScreenCriteria(sort = ScreenSort.YIELD)).map { it.symbol })
        assertEquals(listOf("AAPL", "MSFT", "JNJ", "BARE"), Screener.screen(u, market, ScreenCriteria(sort = ScreenSort.MARKET_CAP)).map { it.symbol })
        assertEquals(listOf("AAPL", "BARE", "JNJ", "MSFT"), Screener.screen(u, market, ScreenCriteria(sort = ScreenSort.NAME)).map { it.symbol })
    }

    @Test
    fun aSymbolWithoutAPriceStillGetsARowWhenFundamentalsExist() {
        val unpriced = MarketData(
            quotes = mapOf("AAPL" to Quote("AAPL"), "JNJ" to quote("JNJ", 150.0, 149.0)),
            fundamentals = mapOf("JNJ" to fundamentals("JNJ", pe = 15.0)),
        )
        val u = user(listOf("AAPL", "JNJ"))
        // Every listed symbol gets a row; a missing quote only fails the bounds that need it.
        assertEquals(setOf("AAPL", "JNJ"), Screener.screen(u, unpriced, ScreenCriteria()).map { it.symbol }.toSet())
        assertEquals(listOf("JNJ"), Screener.screen(u, unpriced, ScreenCriteria(changeMin = 0.0)).map { it.symbol })
        // A cached fundamental still satisfies the filter it feeds, even without a quote.
        assertEquals(listOf("JNJ"), Screener.screen(u, unpriced, ScreenCriteria(peMin = 1.0)).map { it.symbol })
    }

    @Test
    fun aPercentYieldInputIsConvertedToTheCachedFraction() {
        assertEquals(0.02, Screener.yieldFraction(2.0)!!, 1e-12)
        assertNull(Screener.yieldFraction(null))
        // A "2%" minimum matches a cached 2% yield instead of requiring 200%.
        assertEquals(
            listOf("JNJ"),
            Screener.screen(user(listOf("JNJ")), market, ScreenCriteria(yieldMin = Screener.yieldFraction(2.0))).map { it.symbol },
        )
    }

    @Test
    fun sectorSortKeepsKnownSectorsAlphabeticalAndUnknownLast() {
        val u = user(listOf("AAPL", "MSFT", "JNJ", "BARE"))
        assertEquals(
            listOf("JNJ", "AAPL", "MSFT", "BARE"),
            Screener.screen(u, market, ScreenCriteria(sort = ScreenSort.SECTOR)).map { it.symbol },
        )
    }

    @Test
    fun marketCapsAreConvertedToTheHomeCurrencyThroughCachedFx() {
        val m = MarketData(
            quotes = mapOf("AAPL" to quote("AAPL", 10.0, 9.0, "USD")),
            fundamentals = mapOf("AAPL" to fundamentals("AAPL", cap = 1_000.0)),
            fx = mapOf("USDEUR" to 0.9),
        )
        val u = user(listOf("AAPL")).copy(settings = Settings(homeCurrency = "EUR"))
        val row = Screener.screen(u, m, ScreenCriteria()).single()
        assertEquals(900.0, row.marketCap!!, 1e-9)
        assertEquals("EUR", row.currency)
        // Without a rate the cap is unknown rather than compared across currencies.
        val noRate = m.copy(fx = emptyMap())
        assertNull(Screener.screen(u, noRate, ScreenCriteria()).single().marketCap)
        assertTrue(Screener.screen(u, noRate, ScreenCriteria(marketCapMin = 1.0)).isEmpty())
    }

    @Test
    fun aFundamentalsOnlyForeignSymbolConvertsItsCapUsingItsOwnCurrency() {
        // No quote is cached, so the currency comes from the fundamentals; without that the cap
        // would be labelled home currency and compared at face value.
        val m = MarketData(
            quotes = emptyMap(),
            fundamentals = mapOf("XYZ" to fundamentals("XYZ", cap = 1_000.0)),
            fx = mapOf("USDEUR" to 0.9),
        )
        val u = user(listOf("XYZ")).copy(settings = Settings(homeCurrency = "EUR"))
        val row = Screener.screen(u, m, ScreenCriteria()).single()
        assertEquals(900.0, row.marketCap!!, 1e-9)
        assertEquals("EUR", row.currency)
    }

    @Test
    fun matchesTreatsMissingBoundsAsNoConstraint() {
        val row = ScreenRow("X", "X", "X", changePercent = 1.0, pe = null, yield = null, marketCap = null, sector = null)
        assertTrue(Screener.matches(row, ScreenCriteria()))
        assertTrue(Screener.matches(row, ScreenCriteria(changeMin = 0.0)))
        assertFalse(Screener.matches(row, ScreenCriteria(peMin = 0.0)))
    }
}
