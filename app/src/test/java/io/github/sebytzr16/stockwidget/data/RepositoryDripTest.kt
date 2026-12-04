package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.ledger.TransactionDraft
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.ledgerPositions
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RepositoryDripTest {
    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After fun stopScope() = scope.cancel()

    private val payTime = 1_700_000_000_000L

    @Test
    fun aDividendOnAReinvestingHoldingAlsoBuysShares() = runBlocking {
        val repo = repository()
        repo.setDrip("KO", true)
        val draft = TransactionDraft(
            symbol = "KO",
            type = TransactionType.DIVIDEND,
            tradeTime = payTime,
            quantity = "10".toBigDecimal(),
            unitPrice = "2.00".toBigDecimal(),
            currency = "USD",
        )
        assertEquals(TransactionSaveResult.SAVED, repo.addTransaction(draft).result)
        val ledger = repo.ledgerSnapshot()!!
        val dividend = ledger.transactions.single { it.type == TransactionType.DIVIDEND }
        val buy = ledger.transactions.single { it.type == TransactionType.BUY }
        assertEquals(TransactionSource.DRIP, buy.source)
        assertEquals(dividend.id, buy.linkedId)
        // $20 cash ÷ $40 pay-date close = 0.5 shares.
        assertEquals(0, buy.quantity!!.compareTo("0.5".toBigDecimal()))
        assertEquals(0, ledgerPositions(ledger.transactions).getValue("KO").quantity.compareTo("0.5".toBigDecimal()))
    }

    @Test
    fun aDividendWithoutTheToggleCreatesOnlyTheDividend() = runBlocking {
        val repo = repository()
        val draft = TransactionDraft(
            symbol = "KO", type = TransactionType.DIVIDEND, tradeTime = payTime,
            quantity = "10".toBigDecimal(), unitPrice = "2.00".toBigDecimal(), currency = "USD",
        )
        assertEquals(TransactionSaveResult.SAVED, repo.addTransaction(draft).result)
        val transactions = repo.ledgerSnapshot()!!.transactions
        assertEquals(1, transactions.size)
        assertEquals(TransactionType.DIVIDEND, transactions.single().type)
    }

    @Test
    fun deletingTheDividendDeletesTheLinkedBuy() = runBlocking {
        val repo = repository()
        repo.setDrip("KO", true)
        val draft = TransactionDraft(
            symbol = "KO", type = TransactionType.DIVIDEND, tradeTime = payTime,
            quantity = "10".toBigDecimal(), unitPrice = "2.00".toBigDecimal(), currency = "USD",
        )
        repo.addTransaction(draft)
        val dividendId = repo.ledgerSnapshot()!!.transactions.single { it.type == TransactionType.DIVIDEND }.id
        assertEquals(TransactionSaveResult.SAVED, repo.reverseTransaction(dividendId).result)
        val position = ledgerPositions(repo.ledgerSnapshot()!!.transactions).getValue("KO")
        assertEquals(0, position.quantity.signum())
        assertEquals(0, position.dividends.signum())
    }

    private fun repository(): Repository = Repository(
        FileStore(temp.root),
        PayDateProvider,
        scope,
        SilentEffects,
        Dispatchers.Unconfined,
    )

    private object SilentEffects : RepositoryEffects {
        override fun updateWidgets() = Unit
        override fun updateShortcuts(user: UserData) = Unit
        override fun scheduleRefresh(minutes: Int) = Unit
        override fun notifyAlert(hit: AlertHit) = Unit
    }

    /** Returns one daily close of $40 covering the dividend's pay date. */
    private object PayDateProvider : MarketDataProvider {
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)
        override suspend fun quote(symbol: String, name: String?, previous: Quote?) = unavailable
        override suspend fun history(symbol: String, range: ChartRange): ProviderResult<RangeSeries> =
            ProviderResult.Success(RangeSeries(listOf(PricePoint(1_700_000_000_000L - 86_400_000L, 40.0), PricePoint(1_700_000_000_000L, 40.0)), 40.0, "USD"))
        override suspend fun search(query: String) = unavailable
        override suspend fun news(symbol: String, includeRss: Boolean) = unavailable
    }
}
