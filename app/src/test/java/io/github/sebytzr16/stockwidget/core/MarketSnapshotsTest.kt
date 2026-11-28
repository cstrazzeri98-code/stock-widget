package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.tools.EventsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.time.LocalDate
import org.json.JSONObject

class MarketSnapshotsTest {
    @get:Rule val dir = TemporaryFolder()

    private val day = 86_400_000L
    private val now = Instant.parse("2026-11-28T12:00:00Z").toEpochMilli()

    @Test
    fun reminderDatesReplaceOldValuesButSurviveSnapshotEviction() {
        val old = now + day
        val replacement = Instant.parse("2026-12-03T05:00:00Z").toEpochMilli()
        val snapshot = Fundamentals(
            "AAPL", fetchedAt = now, financials = Fundamentals.Financials(nextEarningsDate = replacement),
        )
        val market = MarketData(
            quotes = mapOf("AAPL" to Quote("AAPL", earningsDate = old, dividendDate = old)),
            fundamentals = mapOf("AAPL" to snapshot),
        )
        val updated = market.pruneSnapshots(now).quotes.getValue("AAPL")
        assertEquals(Instant.parse("2026-12-03T00:00:00Z").toEpochMilli(), updated.earningsDate)
        assertNull(updated.dividendDate)
        val evicted = market.pruneSnapshots(now + 2 * day)
        assertTrue(evicted.fundamentals.isEmpty())
        assertEquals(updated.earningsDate, evicted.pruneSnapshots(now + 3 * day).quotes.getValue("AAPL").earningsDate)
        assertNull(evicted.pruneSnapshots(replacement).quotes.getValue("AAPL").earningsDate)
        val removed = evicted.copy(fundamentals = mapOf("AAPL" to snapshot.copy(financials = null)))
        assertNull(removed.pruneSnapshots(now + 3 * day).quotes.getValue("AAPL").earningsDate)
        val alreadyPassed = snapshot.copy(financials = Fundamentals.Financials(nextEarningsDate = now - 2 * day))
        assertEquals(null to null, scheduledEventDates(alreadyPassed, null, now))
    }

    @Test
    fun bothMapsDropExpiredEntriesAndKeepTheNewestTwoHundredOnLoadAndSave() {
        val clock = System.currentTimeMillis()
        val times = (0..204).associate { "S$it" to clock - 1000L + it } + ("OLD" to clock - 2 * day)
        val original = MarketData(
            events = times.mapValues { (symbol, time) -> EventsSnapshot(symbol, fetchedAt = time) },
            fundamentals = times.mapValues { (symbol, time) -> Fundamentals(symbol, fetchedAt = time) },
        )
        val file = File(dir.root, "market.json")
        val store = FileStore(dir.root)
        fun check(market: MarketData) {
            assertEquals(200, market.events.size)
            assertEquals(market.events.keys, market.fundamentals.keys)
            assertTrue("S204" in market.events)
            assertFalse("S4" in market.events)
            assertFalse("OLD" in market.events)
        }

        check(original.pruneSnapshots(clock))
        file.writeText(Codec.encodeMarket(original))
        check(store.loadMarket())
        store.saveMarket(original)
        check(Codec.decodeMarket(file.readText()))
    }

    @Test
    fun localMidnightSurvivesQuoteCacheRoundTripAndLegacyUtcDatesMigrate() {
        val sourceDate = Instant.parse("2026-12-02T15:00:00Z").toEpochMilli()
        val market = MarketData(quotes = mapOf(
            "7203.T" to Quote("7203.T", exchangeZone = "Asia/Tokyo", earningsDate = sourceDate),
        ))
        val encoded = Codec.encodeMarket(market)
        assertEquals(sourceDate, Codec.decodeMarket(encoded).quotes.getValue("7203.T").earningsDate)
        assertEquals(LocalDate.of(2026, 12, 3), scheduledEventDates(null, market.quotes.getValue("7203.T"), now).first)

        val legacy = JSONObject(Codec.encodeMarket(MarketData(quotes = mapOf(
            "AAPL" to Quote("AAPL", exchangeZone = "America/New_York",
                earningsDate = Instant.parse("2026-12-03T00:00:00Z").toEpochMilli()),
        ))))
        legacy.getJSONObject("quotes").getJSONObject("AAPL").remove("eventZone")
        val decoded = Codec.decodeMarket(legacy.toString()).quotes.getValue("AAPL")
        assertEquals(Instant.parse("2026-12-03T05:00:00Z").toEpochMilli(), decoded.earningsDate)
    }
}
