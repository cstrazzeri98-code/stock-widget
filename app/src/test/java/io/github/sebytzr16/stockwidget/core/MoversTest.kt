package io.github.sebytzr16.stockwidget.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoversTest {

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/movers/$name.json")).use { it.readBytes().toString(Charsets.UTF_8) }

    private val now = 1_800_000_000_000L

    @Test
    fun gainersParsePricesChangesAndVolume() {
        val snapshot = MoversParser.parseScreener(fixture("day_gainers"), MoverRegion.US, MoverCategory.GAINERS, now)
        assertEquals(MoverCategory.GAINERS, snapshot.category)
        assertEquals(MoverRegion.US, snapshot.region)
        assertEquals(now, snapshot.fetchedAt)
        assertEquals("United States", snapshot.universeLabel)
        assertEquals(5, snapshot.items.size)
        val first = snapshot.items.first()
        assertEquals("GUNN", first.symbol)
        assertEquals(6.38, first.price!!, 1e-9)
        assertEquals(23.8835, first.changePct!!, 1e-9)
        assertEquals(37_788L, first.volume)
        assertEquals("Gunnison Copper Corp.", first.name)
    }

    @Test
    fun losersKeepNegativeChanges() {
        val snapshot = MoversParser.parseScreener(fixture("day_losers"), MoverRegion.US, MoverCategory.LOSERS, now)
        assertEquals("VRTX", snapshot.items.first().symbol)
        assertTrue(snapshot.items.first().changePct!! < 0.0)
        assertEquals(MoverCategory.LOSERS, snapshot.items.first().category)
    }

    @Test
    fun mostActivesParseLargeVolumes() {
        val snapshot = MoversParser.parseScreener(fixture("most_actives"), MoverRegion.US, MoverCategory.MOST_ACTIVE, now)
        val nvda = snapshot.items.first()
        assertEquals("NVDA", nvda.symbol)
        assertEquals(185_759_641L, nvda.volume)
        assertEquals(MoverCategory.MOST_ACTIVE, nvda.category)
    }

    @Test
    fun trendingHasSymbolsOnlyAndKeepsMissingFieldsNull() {
        val snapshot = MoversParser.parseTrending(fixture("trending"), MoverRegion.US, now)
        assertEquals(MoverCategory.TRENDING, snapshot.category)
        assertEquals(20, snapshot.items.size)
        val first = snapshot.items.first()
        assertEquals("BTC-USD", first.symbol)
        assertNull(first.name)
        assertNull(first.price)
        assertNull(first.changePct)
        assertNull(first.volume)
        assertEquals(MoverCategory.TRENDING, first.category)
    }

    @Test
    fun missingFieldsStayNullInsteadOfZero() {
        val snapshot = MoversParser.parseScreener(fixture("day_gainers_partial"), MoverRegion.US, MoverCategory.GAINERS, now)
        assertNull(snapshot.items[0].price)
        assertEquals(23.8835, snapshot.items[0].changePct!!, 1e-9)
        assertNull(snapshot.items[1].changePct)
        assertNull(snapshot.items[1].volume)
        assertNull(snapshot.items[2].name)
        assertTrue(snapshot.items.drop(1).all { it.price != null })
    }

    @Test
    fun malformedOrEmptyResponsesYieldNoMovers() {
        assertTrue(MoversParser.parseScreener("{}", MoverRegion.US, MoverCategory.GAINERS, now).items.isEmpty())
        assertTrue(MoversParser.parseTrending("{\"finance\":{\"result\":[]}}", MoverRegion.US, now).items.isEmpty())
    }

    @Test
    fun snapshotFreshnessFollowsTheTtl() {
        val snapshot = MoversSnapshot(MoverRegion.US, MoverCategory.GAINERS, emptyList(), now, "United States")
        assertTrue(snapshot.isFresh(now))
        assertTrue(snapshot.isFresh(now + MOVERS_TTL_MS - 1L))
        assertFalse(snapshot.isFresh(now + MOVERS_TTL_MS))
        assertFalse(snapshot.isFresh(now - 1L))
        assertFalse(snapshot.copy(fetchedAt = 0L).isFresh(now))
        assertFalse(snapshot.isFresh(now, ttlMs = 0L))
    }

    @Test
    fun cachedListsAreSelectedByCategoryOrder() {
        val gainers = MoversSnapshot(MoverRegion.US, MoverCategory.GAINERS, listOf(mover("AAPL")), now, "United States")
        val losers = MoversSnapshot(MoverRegion.US, MoverCategory.LOSERS, listOf(mover("MSFT")), now, "United States")
        val empty = MoversSnapshot(MoverRegion.US, MoverCategory.MOST_ACTIVE, emptyList(), now, "United States")
        val cache = mapOf(
            moversKey(MoverRegion.US, MoverCategory.GAINERS) to gainers,
            moversKey(MoverRegion.US, MoverCategory.LOSERS) to losers,
            moversKey(MoverRegion.US, MoverCategory.MOST_ACTIVE) to empty,
        )
        assertEquals(
            listOf(losers, gainers),
            moversFor(
                cache,
                MoverRegion.US,
                listOf(MoverCategory.LOSERS, MoverCategory.GAINERS, MoverCategory.TRENDING, MoverCategory.MOST_ACTIVE),
            ),
        )
        assertEquals(emptyList<MoversSnapshot>(), moversFor(cache, MoverRegion.US, listOf(MoverCategory.TRENDING)))
        assertEquals("US:GAINERS", moversKey(MoverRegion.US, MoverCategory.GAINERS))
    }

    private fun mover(symbol: String) = Mover(symbol, null, null, null, null, MoverCategory.GAINERS)
}
