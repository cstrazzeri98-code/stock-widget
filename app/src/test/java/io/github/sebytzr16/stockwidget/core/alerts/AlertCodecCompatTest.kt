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
    fun unknownAlertKindSurvivesRoundTripWithoutBecomingAnActiveRule() {
        val json = """
            {"alerts":[
              {"id":4,"s":"AAPL","k":"SOME_FUTURE_KIND","v":5.0,"on":true,"futureOption":"kept"},
              {"id":5,"s":"AAPL","k":"ABOVE","v":150.0,"on":true}
            ]}
        """.trimIndent()
        val decoded = Codec.decodeUser(json)
        val alerts = decoded.alerts
        assertEquals(1, alerts.size)
        assertEquals(5L, alerts.single().id)
        assertEquals(AlertKind.ABOVE, alerts.single().kind)
        assertTrue(alerts.single().enabled)
        val roundTrip = Codec.decodeUser(Codec.encodeUser(decoded))
        assertEquals(alerts, roundTrip.alerts)
        val raw = org.json.JSONObject(roundTrip.unknownAlerts.single { it.id == 4L }.json)
        assertEquals("SOME_FUTURE_KIND", raw.getString("k"))
        assertEquals("kept", raw.getString("futureOption"))
        assertTrue(raw.getBoolean("on"))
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

    @Test
    fun volumeSpikeAndPortfolioKindsRoundTrip() {
        val portfolioSymbol = io.github.sebytzr16.stockwidget.core.PORTFOLIO_SYMBOL
        val alerts = listOf(
            PriceAlert(20, "AAPL", AlertKind.VOLUME_SPIKE, 2.5, lastFiredDay = "2026-12-01"),
            PriceAlert(21, portfolioSymbol, AlertKind.PORTFOLIO_ABOVE, 12_500.0, armed = false, lastFiredAt = 1_798_000_000_000L),
            PriceAlert(22, portfolioSymbol, AlertKind.PORTFOLIO_BELOW, 9_000.0),
            PriceAlert(23, portfolioSymbol, AlertKind.PORTFOLIO_MOVE, 3.0, lastFiredDay = "2026-12-01"),
        )
        val json = Codec.encodeUser(io.github.sebytzr16.stockwidget.core.UserData(alerts = alerts))
        val decoded = Codec.decodeUser(json).alerts
        assertEquals(alerts, decoded)
        assertTrue(decoded[1].kind.isPortfolio)
    }

    @Test
    fun descriptiveVolumeAndPortfolioNamesDecode() {
        val json = """
            {"alerts":[
              {"id":1,"s":"AAPL","k":"VOLUME_SPIKE","v":2.0},
              {"id":2,"s":"__portfolio__","k":"PORTFOLIO_VALUE_ABOVE","v":1000.0},
              {"id":3,"s":"__portfolio__","k":"PORTFOLIO_VALUE_BELOW","v":500.0},
              {"id":4,"s":"__portfolio__","k":"PORTFOLIO_DAILY_MOVE","v":5.0}
            ]}
        """.trimIndent()
        val alerts = Codec.decodeUser(json).alerts
        assertEquals(
            listOf(
                AlertKind.VOLUME_SPIKE, AlertKind.PORTFOLIO_ABOVE,
                AlertKind.PORTFOLIO_BELOW, AlertKind.PORTFOLIO_MOVE,
            ),
            alerts.map { it.kind },
        )
        assertTrue(alerts.all { it.enabled && it.armed })
    }

    @Test
    fun oldFilesWithoutAverageVolumeStillLoad() {
        val json = """
            {"quotes":{"AAPL":{"n":"Apple","p":100.0,"vol":5000,"cur":"USD","type":"EQUITY"}}}
        """.trimIndent()
        val quote = Codec.decodeMarket(json).quotes.getValue("AAPL")
        assertEquals(5000L, quote.volume)
        assertNull(quote.averageVolume)
    }

    @Test
    fun averageVolumeRoundTripsInTheQuote() {
        val quote = io.github.sebytzr16.stockwidget.core.Quote(
            symbol = "AAPL", price = 100.0, volume = 2_000_000L, averageVolume = 1_000_000L,
            currency = "USD",
        )
        val json = Codec.encodeMarket(io.github.sebytzr16.stockwidget.core.MarketData(quotes = mapOf("AAPL" to quote)))
        val decoded = Codec.decodeMarket(json).quotes.getValue("AAPL")
        assertEquals(1_000_000L, decoded.averageVolume)
        assertEquals(2_000_000L, decoded.volume)
    }
}
