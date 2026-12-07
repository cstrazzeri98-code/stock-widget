package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.YahooClient
import io.github.sebytzr16.stockwidget.core.provider.YahooProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

class RepositoryPortfolioHistoryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test(timeout = 10_000)
    fun historiesLoadConcurrentlyWithinTheLimitAndKeepSuccessfulSymbols() = runBlocking {
        val body = javaClass.getResource("/chart/aapl-1y-daily.json")!!.readText()
        val entered = Channel<Unit>(Channel.UNLIMITED)
        val release = CompletableDeferred<Unit>()
        val inFlight = AtomicInteger()
        val peak = AtomicInteger()
        val client = YahooClient(YahooClient.USER_AGENT, System::currentTimeMillis, {}, { 0L }) { url ->
            peak.accumulateAndGet(inFlight.incrementAndGet(), ::maxOf)
            try {
                entered.send(Unit)
                release.await()
                if ("/BAD?" in url) YahooClient.Response(404) else YahooClient.Response(200, body)
            } finally {
                inFlight.decrementAndGet()
            }
        }
        val repo = Repository(FileStore(temp.root), YahooProvider(client), this, SilentEffects)
        val good = (1..8).map { "SYM$it" }
        val start = LocalDate.of(2025, 1, 1)
        val batch = async { repo.portfolioDailySeries((good + "BAD").associateWith { start }, start.plusDays(30)) }
        try {
            repeat(6) { entered.receive() }
            assertFalse(batch.isCompleted)
        } finally {
            release.complete(Unit)
        }
        assertEquals(good.toSet(), batch.await().keys)
        assertEquals(6, peak.get())
    }

    @Test(timeout = 10_000)
    fun cancelledBatchKeepsPermitsUntilItsRequestsFinish() = runBlocking {
        val body = javaClass.getResource("/chart/aapl-1y-daily.json")!!.readText()
        val entered = Channel<String>(Channel.UNLIMITED)
        val release = CompletableDeferred<Unit>()
        val client = YahooClient(YahooClient.USER_AGENT, System::currentTimeMillis, {}, { 0L }) { url ->
            entered.send(url)
            release.await()
            YahooClient.Response(200, body)
        }
        val repo = Repository(FileStore(temp.root), YahooProvider(client), this, SilentEffects)
        val start = LocalDate.of(2025, 1, 1)
        val first = async { repo.portfolioDailySeries((1..6).associate { "FIRST$it" to start }, start) }
        try {
            repeat(6) { assertTrue("/FIRST" in entered.receive()) }
            first.cancelAndJoin()
            val next = async { repo.portfolioDailySeries(mapOf("NEXT" to start.plusMonths(1)), start.plusMonths(1)) }
            assertNull(withTimeoutOrNull(250) { entered.receive() })
            release.complete(Unit)
            assertTrue("/NEXT?" in entered.receive())
            assertEquals(setOf("NEXT"), next.await().keys)
        } finally {
            release.complete(Unit)
        }
    }

    @Test(timeout = 10_000)
    fun historyRequestsUseTheSamePublicWindowAndTrimLocally() = runBlocking {
        val start = LocalDate.of(2025, 1, 1)
        fun seconds(days: Long) = start.plusDays(days).toEpochDay() * 86_400L
        val timestamps = listOf(-20L, -3L, 0L, 2L).map(::seconds)
        val sampledAt = (seconds(2) + 50) * 1000L
        val body = """
            {"chart":{"result":[{"meta":{"currency":"USD","currentTradingPeriod":{"regular":{
            "start":${seconds(2)},"end":${seconds(2) + 100}}}},"timestamp":$timestamps,
            "indicators":{"quote":[{"close":[10,11,12,13]}]}}],"error":null}}
        """.trimIndent()
        val requests = Channel<String>(Channel.UNLIMITED)
        val client = YahooClient(YahooClient.USER_AGENT, { sampledAt }, {}, { 0L }) { url ->
            requests.send(url.substringAfter('?'))
            YahooClient.Response(200, body)
        }
        val repo = Repository(FileStore(temp.root), YahooProvider(client), this, SilentEffects)
        val result = repo.portfolioDailySeries(mapOf("FIRST" to start, "SECOND" to start.plusDays(20)), start.plusDays(20))
        repeat(2) { assertEquals("range=max&interval=1d&includePrePost=false&events=split", requests.receive()) }
        assertEquals(listOf(11.0, 12.0, 13.0), result.getValue("FIRST").points.map { it.price })
        assertEquals(sampledAt, result.getValue("FIRST").provisionalLastBarAt)
        assertTrue(result.getValue("SECOND").points.isEmpty())
        val trimmed = repo.portfolioDailySeries("FIRST", start, start)!!
        assertEquals(listOf(11.0, 12.0), trimmed.points.map { it.price })
        assertNull(trimmed.provisionalLastBarAt)
        assertTrue(requests.tryReceive().isFailure)
    }

    @Test(timeout = 10_000)
    fun allFailedPriceRequestsSurfaceTheFailureButFxMayBeMissing() = runBlocking {
        val client = YahooClient(YahooClient.USER_AGENT, System::currentTimeMillis, {}, { 0L }) {
            YahooClient.Response(404)
        }
        val repo = Repository(FileStore(temp.root), YahooProvider(client), this, SilentEffects)
        val start = LocalDate.of(2025, 1, 1)
        val failed = runCatching { repo.portfolioDailySeries(mapOf("BAD" to start, "MISSING" to start), start) }
        assertTrue(failed.exceptionOrNull() is IOException)
        assertTrue(repo.portfolioHistoryFx(listOf("USD"), "CAD", start, start).isEmpty())
    }

    private object SilentEffects : RepositoryEffects {
        override fun updateWidgets() = Unit
        override fun updateShortcuts(user: UserData) = Unit
        override fun scheduleRefresh(minutes: Int) = Unit
        override fun notifyAlert(hit: AlertHit) = Unit
    }
}
