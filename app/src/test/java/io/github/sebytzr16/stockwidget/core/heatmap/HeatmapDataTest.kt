package io.github.sebytzr16.stockwidget.core.heatmap

import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeatmapDataTest {

    @Test
    fun symbolsWithoutACachedQuoteKeepAnEqualTappableCell() {
        val user = UserData(items = listOf(WatchItem("AAPL", "Apple"), WatchItem("MSFT", "Microsoft")))
        val market = MarketData(
            quotes = mapOf(
                "AAPL" to Quote("AAPL", price = 110.0, previousClose = 100.0, marketCap = 3_000_000_000_000.0),
            ),
        )
        val entries = HeatmapData.entries(user, market, HeatmapScope.ACTIVE)
        assertEquals(listOf("AAPL", "MSFT"), entries.map { it.symbol })
        assertEquals(listOf(1.0, 1.0), entries.map { it.weight })

        val msft = entries.single { it.symbol == "MSFT" }
        assertNull(msft.changePercent)
        // A missing quote must not shrink the tile to a vanishing weight.
        assertEquals(1.0, msft.weight, 0.0)
    }

    @Test
    fun allSymbolsGetTheSameWeightEvenWithKnownMarketCaps() {
        val user = UserData(items = listOf(WatchItem("AAPL", "Apple"), WatchItem("MSFT", "Microsoft")))
        val market = MarketData(
            quotes = mapOf(
                "AAPL" to Quote("AAPL", price = 110.0, previousClose = 100.0, marketCap = 3_000_000_000_000.0),
                "MSFT" to Quote("MSFT", price = 90.0, previousClose = 100.0, marketCap = 10_000_000_000.0),
            ),
        )
        val entries = HeatmapData.entries(user, market, HeatmapScope.ACTIVE)
        assertEquals(listOf(1.0, 1.0), entries.map { it.weight })
    }

    /** The lists show the ticker, so a long company name cannot be cut off in a small cell. */
    @Test
    fun activeAndAllScopesLabelCellsWithTheTicker() {
        val user = UserData(items = listOf(WatchItem("AMD.TO", "Advanced Micro Devices, Inc.")))
        val market = MarketData(
            quotes = mapOf("AMD.TO" to Quote("AMD.TO", name = "Advanced Micro Devices, Inc.", price = 110.0, previousClose = 100.0)),
        )
        assertEquals(listOf("AMD.TO"), HeatmapData.entries(user, market, HeatmapScope.ACTIVE).map { it.label })
        assertEquals(listOf("AMD.TO"), HeatmapData.entries(user, market, HeatmapScope.ALL).map { it.label })
    }

    /** A custom index keeps the name its quote cached from the provider, not just its ticker. */
    @Test
    fun indexCellsKeepTheCachedDisplayNameOfACustomIndex() {
        val user = UserData(settings = Settings(indices = listOf("^FTSE", "CUSTOM.XX")))
        val market = MarketData(
            quotes = mapOf("CUSTOM.XX" to Quote("CUSTOM.XX", name = "Custom Composite", price = 110.0, previousClose = 100.0)),
        )
        val entries = HeatmapData.entries(user, market, HeatmapScope.INDICES)
        assertEquals(listOf("FTSE 100", "Custom Composite"), entries.map { it.label })
    }

    /** The sector scope always shows the eleven SPDR ETFs, in catalog order, priced or not. */
    @Test
    fun sectorsScopeShowsTheElevenSpdrEtfs() {
        val user = UserData()
        val market = MarketData(
            quotes = mapOf("XLK" to Quote("XLK", price = 220.0, previousClose = 200.0)),
        )
        val entries = HeatmapData.entries(user, market, HeatmapScope.SECTORS)
        assertEquals(
            listOf("XLK", "XLF", "XLV", "XLY", "XLP", "XLE", "XLI", "XLU", "XLRE", "XLC", "XLB"),
            entries.map { it.symbol },
        )
        assertEquals(List(11) { 1.0 }, entries.map { it.weight })
        // A cached quote gives its move; the rest have none and stay null, never zero.
        assertEquals(10.0, entries.first { it.symbol == "XLK" }.changePercent!!, 0.0001)
        assertNull(entries.first { it.symbol == "XLF" }.changePercent)
    }

    /** A sector label from resources wins, so tiles read "Technology" rather than "XLK". */
    @Test
    fun sectorLabelsComeFromTheResolver() {
        val entries = HeatmapData.entries(UserData(), MarketData(), HeatmapScope.SECTORS) {
            if (it == "XLK") "Technology" else null
        }
        assertEquals("Technology", entries.first { it.symbol == "XLK" }.label)
        assertEquals("XLF", entries.first { it.symbol == "XLF" }.label)
    }
}
