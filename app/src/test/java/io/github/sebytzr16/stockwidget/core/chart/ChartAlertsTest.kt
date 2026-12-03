package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.PriceAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartAlertsTest {
    @Test
    fun filtersVisibleEnabledPriceAlertsForTheCurrentSymbol() {
        val above = PriceAlert(1, "ABC", AlertKind.ABOVE, 110.0)
        val below = PriceAlert(2, "ABC", AlertKind.BELOW, 90.0)
        val alerts = ChartAlerts("ABC", listOf(
            above,
            below,
            above.copy(id = 3, enabled = false),
            above.copy(id = 4, symbol = "XYZ"),
            above.copy(id = 5, kind = AlertKind.MOVE),
            above.copy(id = 6, value = 140.0),
        ))

        assertEquals(listOf(above, below), alerts.visible(ChartPriceRange(90.0, 110.0)).map { it.alert })
        assertTrue(alerts.visible(ChartPriceRange(91.0, 109.0)).isEmpty())
    }

    @Test
    fun ladderCapCountsOnlyVisibleRungsAcrossLadders() {
        val ladder = PriceAlert(
            id = 1, symbol = "ABC", kind = AlertKind.LADDER, value = 0.0,
            ladderFrom = 1.0, ladderTo = 162.0, ladderStep = 1.0,
        )
        val second = ladder.copy(id = 2, ladderFrom = 162.1, ladderTo = 170.0, ladderStep = 0.1)
        val single = PriceAlert(3, "ABC", AlertKind.ABOVE, 170.0)
        val visible = ChartAlerts("ABC", listOf(ladder, second, single)).visible(ChartPriceRange(160.0, 170.0))
        assertEquals(single, visible.first().alert)
        assertEquals(50, visible.drop(1).size)
        assertEquals(listOf(160.0, 161.0, 162.0, 162.1), visible.drop(1).take(4).map { it.price })
        assertEquals(166.7, visible.last().price, 0.0)
    }

    @Test
    fun pickedPricesUseTheQuoteDirectionAndKeepTinyPositiveThresholds() {
        assertEquals(120.12, chartAlertPrice(120.123, 2), 0.0)
        assertEquals(AlertKind.ABOVE, chartAlertKind(120.12, 100.0))
        assertEquals(AlertKind.BELOW, chartAlertKind(99.0, 100.0))
        assertNull(chartAlertKind(100.0, 100.0))
        assertNull(chartAlertKind(99.0, null))
        assertNull(chartAlertKind(0.0, 100.0))
        assertTrue(chartAlertPrice(1e-12, 2) > 0.0)
    }

    @Test
    fun anAlertAddedAtTheCurrentPriceSitsJustAboveIt() {
        // The chart's add-at-current-price action must not create an alert the quote has crossed.
        val above = chartAlertAbove(120.0, 2)
        assertTrue(above > 120.0)
        assertEquals(AlertKind.ABOVE, chartAlertKind(above, 120.0))
        assertEquals(120.01, chartAlertAbove(120.0, 2), 0.0)
        assertEquals(120.13, chartAlertAbove(120.123, 2), 0.0)
        // A quote that already has more decimals than the hint still steps past it.
        assertTrue(chartAlertAbove(0.1234, 2) > 0.1234)
        assertTrue(chartAlertAbove(0.1234, 4) > 0.1234)
        assertEquals(0.1235, chartAlertAbove(0.1234, 4), 1e-9)
    }
}
