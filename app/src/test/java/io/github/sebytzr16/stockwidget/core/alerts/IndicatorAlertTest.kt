package io.github.sebytzr16.stockwidget.core.alerts

import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.UserData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class IndicatorAlertTest {

    private val now = 1_798_000_000_000L
    private val day = 86_400_000L
    private val quote = Quote(symbol = "AAPL", price = 100.0, fetchedAt = now, marketTime = now)

    /** Daily bars ending two days before [now], so the last bar is always a completed one. */
    private fun bars(values: List<Double>): List<PricePoint> =
        values.mapIndexed { i, v -> PricePoint(now - (values.size - i + 1) * day, v) }

    private fun wave(n: Int) = (0 until n).map { 100.0 + 10.0 * sin(it / 10.0) }

    private fun run(alert: PriceAlert, closes: List<Double>) =
        AlertEngine.evaluate(listOf(alert), mapOf("AAPL" to quote), mapOf("AAPL" to bars(closes)), now, 30)

    @Test
    fun sidesFromSimpleSeries() {
        val rising = (1..40).map { 100.0 + it }
        val falling = (1..40).map { 200.0 - it }
        assertEquals(1, AlertEngine.indicatorSide(AlertKind.RSI_ABOVE, 70.0, rising))
        assertEquals(-1, AlertEngine.indicatorSide(AlertKind.RSI_ABOVE, 70.0, falling))
        assertEquals(1, AlertEngine.indicatorSide(AlertKind.SMA_ABOVE, 50.0, List(50) { 100.0 } + 105.0))
        assertEquals(-1, AlertEngine.indicatorSide(AlertKind.SMA_BELOW, 50.0, List(50) { 100.0 } + 95.0))
        // Not enough history for RSI(14), MACD(12,26,9) or the 200-day average.
        assertNull(AlertEngine.indicatorSide(AlertKind.RSI_ABOVE, 70.0, List(10) { 1.0 + it }))
        assertNull(AlertEngine.indicatorSide(AlertKind.MACD_BULLISH, 0.0, List(30) { 1.0 + it }))
        assertNull(AlertEngine.indicatorSide(AlertKind.SMA_ABOVE, 200.0, List(150) { 1.0 + it }))
    }

    @Test
    fun smaCrossingFiresOncePerCrossing() {
        val flat = List(50) { 100.0 }
        val alert = PriceAlert(1, "AAPL", AlertKind.SMA_ABOVE, 50.0)
        // First sight only seeds the side, even though 105 is already above its average.
        val seeded = run(alert, flat + 90.0)
        assertTrue(seeded.hits.isEmpty())
        assertEquals(-1, seeded.updated.single().indicatorSide)
        val crossed = run(seeded.updated.single(), flat + 120.0)
        assertEquals(1, crossed.hits.size)
        val again = run(crossed.updated.single(), flat + 121.0)
        assertTrue(again.hits.isEmpty())
        // The opposite direction does not fire an "above" alert.
        val down = run(again.updated.single(), flat + 80.0)
        assertTrue(down.hits.isEmpty())
        assertEquals(-1, down.updated.single().indicatorSide)
    }

    @Test
    fun rsiCrossesAboveAndBelowItsLevel() {
        val falling = (1..40).map { 200.0 - it }
        val rising = (1..40).map { 100.0 + it }
        val above = PriceAlert(1, "AAPL", AlertKind.RSI_ABOVE, 70.0, indicatorSide = -1)
        assertEquals(1, run(above, rising).hits.size)
        assertTrue(run(above.copy(indicatorSide = 1), rising).hits.isEmpty())
        val below = PriceAlert(2, "AAPL", AlertKind.RSI_BELOW, 30.0, indicatorSide = 1)
        assertEquals(1, run(below, falling).hits.size)
        assertTrue(run(below.copy(indicatorSide = -1), falling).hits.isEmpty())
    }

    @Test
    fun macdAndSmaAlertsFireOnEveryCrossingOfAWave() {
        val series = wave(220)
        for ((kind, level, min) in listOf(
            Triple(AlertKind.MACD_BULLISH, 0.0, 40),
            Triple(AlertKind.MACD_BEARISH, 0.0, 40),
            Triple(AlertKind.SMA_ABOVE, 50.0, 50),
            Triple(AlertKind.SMA_BELOW, 50.0, 50),
        )) {
            val up = kind == AlertKind.MACD_BULLISH || kind == AlertKind.SMA_ABOVE
            val sides = (min..series.size).map { AlertEngine.indicatorSide(kind, level, series.take(it)) }
            val expected = sides.zipWithNext().count { (a, b) -> a != null && b != null && a != b && (b == 1) == up }
            assertTrue("$kind needs a crossing in the test series", expected > 0)
            var alert = PriceAlert(1, "AAPL", kind, level)
            var fired = 0
            for (n in min..series.size) {
                val result = run(alert, series.take(n))
                fired += result.hits.size
                alert = result.updated.single()
            }
            assertEquals("$kind", expected, fired)
        }
    }

    @Test
    fun provisionalBarOfTheOpenSessionIsIgnored() {
        val closes = bars(List(60) { 100.0 })
        val today = PricePoint(now, 500.0)
        val kept = AlertEngine.completedCloses(closes + today, quote, now)
        // A closed (or unknown) market keeps every bar.
        assertEquals(61, kept.size)
    }

    @Test
    fun codecRoundTripsIndicatorAlertsAndTheirSide() {
        val alerts = listOf(
            PriceAlert(1, "AAPL", AlertKind.RSI_ABOVE, 70.0, indicatorSide = -1),
            PriceAlert(2, "AAPL", AlertKind.RSI_BELOW, 25.0, indicatorSide = 1),
            PriceAlert(3, "AAPL", AlertKind.MACD_BULLISH, 0.0),
            PriceAlert(4, "AAPL", AlertKind.MACD_BEARISH, 0.0, indicatorSide = 1),
            PriceAlert(5, "AAPL", AlertKind.SMA_ABOVE, 200.0, indicatorSide = -1),
            PriceAlert(6, "AAPL", AlertKind.SMA_BELOW, 50.0),
        )
        val decoded = Codec.decodeUser(Codec.encodeUser(UserData(alerts = alerts)))
        assertEquals(alerts, decoded.alerts)
    }

    @Test
    fun olderAlertJsonDecodesWithNoIndicatorState() {
        val old = """{"v":1,"alerts":[{"id":3,"s":"AAPL","k":"ABOVE","v":150.0,"on":true,"a":false,"t":5}]}"""
        val alert = Codec.decodeUser(old).alerts.single()
        assertEquals(AlertKind.ABOVE, alert.kind)
        assertEquals(0, alert.indicatorSide)
        assertEquals(150.0, alert.value, 0.0)
    }
}
