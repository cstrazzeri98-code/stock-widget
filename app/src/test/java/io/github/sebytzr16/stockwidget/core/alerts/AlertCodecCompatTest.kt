package io.github.sebytzr16.stockwidget.core.alerts

import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.PriceAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertCodecCompatTest {

    @Test
    fun oldAlertJsonStillDecodesAndKeepsItsState() {
        val json = """
            {"v":1,"items":[],"alerts":[
              {"id":7,"s":"AAPL","k":"MOVE","v":3.0,"on":true,"d":"2026-10-26"},
              {"id":8,"s":"MSFT","k":"ABOVE","v":200.0,"on":false}
            ]}
        """.trimIndent()
        val alerts = Codec.decodeUser(json).alerts
        assertEquals(2, alerts.size)
        val move = alerts[0]
        assertEquals(AlertKind.MOVE, move.kind)
        assertEquals("2026-10-26", move.lastFiredDay)
        assertEquals(0, move.periodDays)
        assertTrue(move.armed)
        assertEquals(0L, move.lastFiredAt)

        val above = alerts[1]
        assertEquals(AlertKind.ABOVE, above.kind)
        assertFalse(above.enabled)
        assertFalse(above.armed)
        assertNull(above.lastFiredDay)
    }

    @Test
    fun descriptiveKindsFromTheSpecDecodeToThisBuildsKinds() {
        val json = """
            {"alerts":[
              {"id":1,"s":"AAPL","k":"PRICE_ABOVE","v":1.0},
              {"id":2,"s":"AAPL","k":"PRICE_BELOW","v":1.0},
              {"id":3,"s":"AAPL","k":"PCT_CHANGE_DAY","v":1.0},
              {"id":4,"s":"AAPL","k":"NEW_52W_HIGH","v":0.0},
              {"id":5,"s":"AAPL","k":"NEW_52W_LOW","v":0.0},
              {"id":6,"s":"AAPL","k":"EARNINGS_REMINDER","v":1.0,"n":3},
              {"id":7,"s":"AAPL","k":"DIVIDEND_REMINDER","v":1.0,"n":2}
            ]}
        """.trimIndent()
        assertEquals(
            listOf(
                AlertKind.ABOVE, AlertKind.BELOW, AlertKind.MOVE, AlertKind.HIGH_52W,
                AlertKind.LOW_52W, AlertKind.EARNINGS, AlertKind.DIVIDEND,
            ),
            Codec.decodeUser(json).alerts.map { it.kind },
        )
        assertEquals(3, Codec.decodeUser(json).alerts[5].periodDays)
    }

    @Test
    fun newAlertFieldsRoundTrip() {
        val alert = PriceAlert(
            id = 9, symbol = "AAPL", kind = AlertKind.PCT_PERIOD, value = 5.0,
            enabled = true, lastFiredDay = "2026-11-27", periodDays = 7,
            armed = false, lastFiredAt = 1_798_000_000_000L, baseline = 199.5,
            remindedEventDays = setOf(20_820L, 20_825L),
        )
        val json = Codec.encodeUser(io.github.sebytzr16.stockwidget.core.UserData(alerts = listOf(alert)))
        val decoded = Codec.decodeUser(json).alerts.single()
        assertEquals(alert, decoded)
    }

    @Test
    fun periodMoveSpecNameAndReminderDaysInValueDecode() {
        val json = """
            {"alerts":[
              {"id":1,"s":"AAPL","k":"PCT_MOVE_PERIOD","v":5.0,"n":7},
              {"id":2,"s":"AAPL","k":"EARNINGS_REMINDER","v":3},
              {"id":3,"s":"AAPL","k":"DIVIDEND_REMINDER","v":2,"n":4}
            ]}
        """.trimIndent()
        val alerts = Codec.decodeUser(json).alerts
        assertEquals(AlertKind.PCT_PERIOD, alerts[0].kind)
        assertEquals(7, alerts[0].periodDays)
        assertEquals(AlertKind.EARNINGS, alerts[1].kind)
        assertEquals(3, alerts[1].periodDays)
        assertEquals(AlertKind.DIVIDEND, alerts[2].kind)
        assertEquals(4, alerts[2].periodDays)
        assertTrue(alerts.all { it.enabled && it.armed })
    }

    @Test
    fun unknownAlertKindIsKeptButDisabled() {
        // A newer build's kind (or a downgrade) must never turn into a live "above <value>".
        val json = """{"alerts":[{"id":4,"s":"AAPL","k":"SOME_FUTURE_KIND","v":5.0,"on":true}]}"""
        val alert = Codec.decodeUser(json).alerts.single()
        assertEquals(5.0, alert.value, 1e-9)
        assertFalse(alert.enabled)
        assertFalse(alert.armed)
    }

    @Test
    fun oldAlertJsonWithoutNewFieldsLoadsWithDefaults() {
        // user.json written before fire-once and ladders existed.
        val json = """
            {"v":1,"items":[],"alerts":[
              {"id":7,"s":"AAPL","k":"ABOVE","v":200.0,"on":true,"d":"2026-10-26"},
              {"id":8,"s":"MSFT","k":"MOVE","v":3.0,"on":true,"a":true,"t":1798000000000}
            ]}
        """.trimIndent()
        val alerts = Codec.decodeUser(json).alerts
        assertEquals(2, alerts.size)
        for (alert in alerts) {
            assertFalse(alert.fireOnce)
            assertNull(alert.ladderFrom)
            assertNull(alert.ladderTo)
            assertNull(alert.ladderStep)
            assertNull(alert.lastPrice)
            assertEquals(0L, alert.lastSampleAt)
        }
        // Existing state is untouched.
        assertEquals("2026-10-26", alerts[0].lastFiredDay)
        assertEquals(1_798_000_000_000L, alerts[1].lastFiredAt)
    }

    @Test
    fun fireOnceAndLadderFieldsRoundTrip() {
        val alert = PriceAlert(
            id = 11, symbol = "AAPL", kind = AlertKind.LADDER, value = 0.0,
            fireOnce = true, ladderFrom = 90.0, ladderTo = 110.0, ladderStep = 5.0,
            lastPrice = 103.0, lastSampleAt = 1_798_000_000_000L,
        )
        val json = Codec.encodeUser(io.github.sebytzr16.stockwidget.core.UserData(alerts = listOf(alert)))
        val decoded = Codec.decodeUser(json).alerts.single()
        assertEquals(alert, decoded)
        assertEquals(AlertKind.LADDER, decoded.kind)
        assertTrue(decoded.fireOnce)
    }
}
