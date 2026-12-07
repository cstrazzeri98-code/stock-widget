package io.github.sebytzr16.stockwidget.core.chart

import org.junit.Assert.assertEquals
import org.junit.Test

class AlertTagCacheTest {
    @Test
    fun arepeatIsNotMeasuredAgainAndOnlyTheMovedTagIs() {
        val cache = AlertTagCache<String>()
        var measured = 0
        fun measure(text: String): String {
            measured++
            return text
        }
        val first = cache.get("1|100.0") { measure("100.0") }
        assertEquals("100.0", first)

        // A drag changes one alert's price: the other tags are hits, the moved one is new.
        cache.get("2|90.0") { measure("90.0") }
        cache.get("1|100.0") { measure("100.0") }
        assertEquals(2, measured)
        cache.get("1|101.0") { measure("101.0") }
        assertEquals(3, measured)
        assertEquals(3, cache.size)
    }

    @Test
    fun theLeastRecentlyUsedTagIsDroppedWhenTheCacheIsFull() {
        val cache = AlertTagCache<Int>(limit = 2)
        cache.get("a") { 1 }
        cache.get("b") { 2 }
        // Touch "a" so "b" becomes the oldest.
        assertEquals(1, cache.get("a") { 9 })
        cache.get("c") { 3 }
        assertEquals(2, cache.size)
        var remeasured = false
        cache.get("b") { remeasured = true; 4 }
        assertEquals(true, remeasured)
    }
}
