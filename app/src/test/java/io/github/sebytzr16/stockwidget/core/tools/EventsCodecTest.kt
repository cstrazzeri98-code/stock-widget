package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.MarketData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class EventsCodecTest {

    private val snapshot = EventsSnapshot(
        symbol = "KO",
        currency = "USD",
        dividends = listOf(
            DividendEvent("KO", 1_732_890_600_000L, BigDecimal("0.485")),
            DividendEvent("KO", 1_741_959_000_000L, BigDecimal("0.51")),
        ),
        splits = listOf(SplitEvent("KO", 1_700_000_000_000L, BigDecimal("2"), BigDecimal("1"))),
        fetchedAt = 1_800_000_000_000L,
    )

    @Test
    fun eventsRoundTripThroughMarketJson() {
        val market = MarketData(events = mapOf("KO" to snapshot))
        val decoded = Codec.decodeMarket(Codec.encodeMarket(market))
        assertEquals(mapOf("KO" to snapshot), decoded.events)
    }

    @Test
    fun marketFilesWithoutEventsDecode() {
        val decoded = Codec.decodeMarket("""{"quotes":{},"fx":{}}""")
        assertTrue(decoded.events.isEmpty())
    }

    @Test
    fun brokenEventRowsAreSkippedNotFatal() {
        val json = """{"quotes":{},"fx":{},"events":{"KO":{"c":"USD","t":1,"d":[[1732890600000,"0.48"],["bad","1"]],"s":[["x","2","1"]]}}}"""
        val decoded = Codec.decodeMarket(json)
        val events = decoded.events.getValue("KO")
        assertEquals(1, events.dividends.size)
        assertTrue(events.splits.isEmpty())
    }
}
