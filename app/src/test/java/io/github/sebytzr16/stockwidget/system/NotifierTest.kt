package io.github.sebytzr16.stockwidget.system

import io.github.sebytzr16.stockwidget.core.Quote
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

class NotifierTest {
    @Test
    fun utcMidnightEventKeepsItsCalendarDateWestOfUtc() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val event = Instant.parse("2026-12-03T00:00:00Z").toEpochMilli()
            assertEquals("Dec 3, 2026", formatEventDate(event, Quote("VOD.L", exchangeZone = "Europe/London"), Locale.US))
            val tokyoMidnight = Instant.parse("2026-12-02T15:00:00Z").toEpochMilli()
            assertEquals("Dec 3, 2026", formatEventDate(tokyoMidnight, Quote("7203.T", exchangeZone = "Asia/Tokyo"), Locale.US))
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}
