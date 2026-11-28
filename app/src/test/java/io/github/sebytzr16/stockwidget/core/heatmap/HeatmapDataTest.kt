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
}
