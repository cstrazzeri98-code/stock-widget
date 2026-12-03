package io.github.sebytzr16.stockwidget.core.heatmap

import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Quote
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
