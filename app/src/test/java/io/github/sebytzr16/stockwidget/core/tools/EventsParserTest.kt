package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.YahooParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * The fixture is one plain GET of Yahoo's v8 chart for KO with `events=div|split`
 * (`/v8/finance/chart/KO?range=2y&interval=1d&events=div|split`), a public symbol with no
 * personal data.
 */
class EventsParserTest {

    private fun fixture(): String =
        requireNotNull(javaClass.getResourceAsStream("/events/ko-dividends.json"))
            .use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun parsesDividendsFromTheChartEventsBlock() {
        val chart = YahooParser.parseChart(fixture())
        assertEquals("KO", chart.symbol)
        assertEquals("USD", chart.currency)
        assertEquals(8, chart.events.dividends.size)
        assertTrue(chart.events.splits.isEmpty())

        val first = chart.events.dividends.first()
        assertEquals("KO", first.symbol)
        assertEquals(1_732_890_600_000L, first.epochMs)
        assertEquals(0.485, first.amountPerShare.toDouble(), 1e-9)
        assertEquals(LocalDate.of(2024, 11, 29), first.date)
    }

    @Test
    fun dividendsAreSortedOldestFirstAndKeepTheirAmounts() {
        val dividends = YahooParser.parseChart(fixture()).events.dividends
        assertTrue(dividends.zipWithNext().all { (a, b) -> a.epochMs <= b.epochMs })
        assertEquals(
            listOf(0.485, 0.51, 0.51, 0.51, 0.51, 0.53, 0.53, 0.53),
            dividends.map { it.amountPerShare.toDouble() },
        )
    }

    @Test
    fun parsesSplitsAndSortsOutOfOrderDividends() {
        val json = """
            {"chart":{"result":[{
              "meta":{"symbol":"KO","currency":"USD"},
              "events":{
                "dividends":{
                  "2":{"amount":0.53,"date":1789479000},
                  "1":{"amount":0.485,"date":1732890600}
                },
                "splits":{
                  "1":{"date":1749821400,"numerator":4,"denominator":1}
                }
              }
            }],"error":null}}
        """.trimIndent()
        val events = YahooParser.parseChart(json).events
        assertEquals(2, events.dividends.size)
        assertEquals(listOf(1_732_890_600_000L, 1_789_479_000_000L), events.dividends.map { it.epochMs })
        assertEquals(listOf(0.485, 0.53), events.dividends.map { it.amountPerShare.toDouble() })

        assertEquals(1, events.splits.size)
        val split = events.splits.first()
        assertEquals(1_749_821_400_000L, split.epochMs)
        assertEquals(0, split.numerator.compareTo(java.math.BigDecimal("4")))
        assertEquals(0, split.denominator.compareTo(java.math.BigDecimal("1")))
    }

    @Test
    fun chartWithoutEventsHasAnEmptyEventSet() {
        val chart = YahooParser.parseChart("""{"chart":{"result":[{"meta":{"symbol":"KO"}}],"error":null}}""")
        assertTrue(chart.events.dividends.isEmpty())
        assertTrue(chart.events.splits.isEmpty())
    }
}
