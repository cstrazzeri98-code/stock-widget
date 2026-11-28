package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.StorageNoticeKind
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.ledger.HoldingInput
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.ledgerPositions
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files

class RepositoryLedgerRecoveryTest {
    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After fun stopScope() = scope.cancel()

    @Test
    fun corruptUserFileWithValidLedgerReportsRecoveryAndSavesNewUserChanges() {
        val bad = "{broken".toByteArray()
        temp.newFile("user.json").writeBytes(bad)
        store().saveLedger(Ledger(listOf(opening())))
        val repo = repository()
        assertEquals(StorageNoticeKind.USER_RECOVERED, repo.storageNotices.value.single().kind)
        val archive = repo.storageNotices.value.single().detail!!
        assertArrayEquals(bad, File(temp.root, archive).readBytes())
        assertEquals(2.0, repo.user.value.holdings.getValue("ABC").shares, 0.0)
        repo.add("ABC", "Example")
        repo.setNote("ABC", "persisted note")
        repo.addAlert("ABC", AlertKind.ABOVE, 15.0)
        repo.updateSettings { it.copy(refreshMinutes = 60) }
        val restarted = repository().user.value
        assertEquals(listOf("ABC"), restarted.items.map { it.symbol })
        assertEquals("persisted note", restarted.notes["ABC"])
        assertEquals(1, restarted.alerts.size)
        assertEquals(60, restarted.settings.refreshMinutes)
        assertTrue(restarted.settings.homeCurrency.isNotBlank())
    }

    @Test
    fun transientUserReadFailureRetriesOnSaveAndPreservesTheOriginal() {
        val original = fixture()
        val file = temp.newFile("user.json").apply { writeBytes(original) }
        store().saveLedger(Ledger(listOf(opening())))
        var locked = true
        var reads = 0
        val store = FileStore(temp.root) {
            if (it.name == "user.json") {
                reads++
                if (locked) throw IOException("File is locked")
            }
            Files.readAllBytes(it.toPath())
        }
        val repo = repository(store)
        assertTrue(repo.storageNotices.value.any { it.kind == StorageNoticeKind.USER_UNAVAILABLE })
        assertTrue(reads >= 2)
        locked = false
        val readsBeforeSave = reads
        repo.addAlert("ABC", AlertKind.ABOVE, 15.0)
        assertTrue(reads > readsBeforeSave)
        assertArrayEquals(original, file.readBytes())
        assertTrue(temp.root.listFiles().orEmpty().none { it.name.startsWith("user.corrupt-") })
        val restarted = repository()
        val savedAlerts = restarted.user.value.alerts.size
        restarted.addAlert("ABC", AlertKind.ABOVE, 15.0)
        assertEquals(savedAlerts + 1, repository().user.value.alerts.size)
    }

    @Test
    fun transientLedgerReadFailurePreservesTheFileAndBlocksWritesForTheSession() {
        temp.newFile("user.json").writeBytes(fixture())
        val ledger = Ledger(listOf(opening()))
        store().saveLedger(ledger)
        val file = File(temp.root, "ledger.json")
        val original = file.readBytes()
        var locked = true
        val store = FileStore(temp.root) {
            if (it.name == "ledger.json" && locked) throw IOException("File is locked")
            Files.readAllBytes(it.toPath())
        }

        val repo = repository(store)
        assertEquals(StorageNoticeKind.LEDGER_UNAVAILABLE, repo.storageNotices.value.single().kind)
        assertEquals(setOf("AAPL", "BTC-USD"), repo.user.value.holdings.keys)
        locked = false
        assertEquals(HoldingSaveResult.LEDGER_UNAVAILABLE, repo.setHolding("ABC", holding("1", "10")))
        assertThrows(IOException::class.java) { store.saveLedger(Ledger()) }
        assertArrayEquals(original, file.readBytes())
        assertTrue(temp.root.listFiles().orEmpty().none { it.name.startsWith("ledger.corrupt-") })
        assertEquals(2.0, repository().user.value.holdings.getValue("ABC").shares, 0.0)
    }

    @Test
    fun corruptLedgerIsArchivedAndRecoveredFromBackupThenAcceptsEdits() {
        val backup = fixture()
        temp.newFile("user.v1.backup.json").writeBytes(backup)
        val corrupt = """{"version":1,"transactions":[""".toByteArray()
        temp.newFile("ledger.json").writeBytes(corrupt)
        val repo = repository()
        val notice = repo.storageNotices.value.single()
        assertEquals(StorageNoticeKind.LEDGER_RECOVERED_FROM_BACKUP, notice.kind)
        assertArrayEquals(corrupt, File(temp.root, notice.detail!!).readBytes())
        assertEquals(setOf("AAPL", "BTC-USD"), repo.user.value.holdings.keys)
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("AAPL", holding("1.25", "100")))
        assertEquals(1.25, repository().user.value.holdings.getValue("AAPL").shares, 0.0)
        assertArrayEquals(backup, File(temp.root, "user.v1.backup.json").readBytes())
    }

    @Test
    fun deletedLedgerRemigratesCurrentSnapshotWithoutResurrectingClearedHoldings() {
        val fixture = fixture()
        temp.newFile("user.json").writeBytes(fixture)
        val repo = repository()
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("AAPL", null))
        val updated = holding("0.1234567890123456789", "40.1234567891")
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("BTC-USD", updated))
        val snapshot = store().loadUser()
        assertEquals(setOf("BTC-USD"), snapshot.holdings.keys)
        assertEquals(updated.quantity, snapshot.holdings.getValue("BTC-USD").quantityExact)
        assertArrayEquals(fixture, File(temp.root, "user.v1.backup.json").readBytes())

        assertTrue(File(temp.root, "ledger.json").delete())
        val restarted = repository().user.value
        assertFalse("AAPL" in restarted.holdings)
        assertEquals(updated.quantity, restarted.holdings.getValue("BTC-USD").quantityExact)
        assertEquals(updated.averageCost, restarted.holdings.getValue("BTC-USD").averageCostExact)
        assertArrayEquals(fixture, File(temp.root, "user.v1.backup.json").readBytes())
    }

    @Test
    fun corruptLedgerPrefersTheCurrentSnapshotToTheLegacyBackup() {
        val backup = fixture()
        temp.newFile("user.json").writeBytes(backup)
        val repo = repository()
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("AAPL", null))
        val remaining = holding("0.25", "42")
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("BTC-USD", remaining))
        val malformedUtf8 = byteArrayOf(0xC3.toByte())
        File(temp.root, "ledger.json").writeBytes(malformedUtf8)

        val restarted = repository()
        val notice = restarted.storageNotices.value.single()
        assertEquals(StorageNoticeKind.LEDGER_RECOVERED, notice.kind)
        assertArrayEquals(malformedUtf8, File(temp.root, notice.detail!!).readBytes())
        assertEquals(setOf("BTC-USD"), restarted.user.value.holdings.keys)
        assertEquals(remaining.quantity, restarted.user.value.holdings.getValue("BTC-USD").quantityExact)
        assertArrayEquals(backup, File(temp.root, "user.v1.backup.json").readBytes())
    }

    @Test
    fun corruptLedgerWithAValidEmptySnapshotDoesNotRestoreClearedHoldings() {
        val backup = fixture()
        temp.newFile("user.json").writeBytes(backup)
        val repo = repository()
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("AAPL", null))
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("BTC-USD", null))
        File(temp.root, "ledger.json").writeText("{broken")

        val restarted = repository()
        assertEquals(StorageNoticeKind.LEDGER_RECOVERED, restarted.storageNotices.value.single().kind)
        assertTrue(restarted.user.value.holdings.isEmpty())
        restarted.setNote("AAPL", "Keep the watchlist")
        assertTrue(store().loadUser().holdings.isEmpty())
        assertTrue(store().loadLedger().ledger!!.transactions.isEmpty())
        assertArrayEquals(backup, File(temp.root, "user.v1.backup.json").readBytes())
    }

    @Test
    fun corruptLedgerLeavesFilesUntouchedWhenTheCurrentSnapshotCannotBeRead() {
        val snapshot = fixture()
        val user = temp.newFile("user.json").apply { writeBytes(snapshot) }
        temp.newFile("user.v1.backup.json").writeBytes(snapshot)
        val corrupt = "{broken".toByteArray()
        val file = temp.newFile("ledger.json").apply { writeBytes(corrupt) }
        var blockSnapshotRead = true
        var userReads = 0
        val store = FileStore(temp.root) {
            if (it == user && ++userReads >= 2 && blockSnapshotRead) throw IOException("Snapshot is locked")
            Files.readAllBytes(it.toPath())
        }

        val repo = repository(store)
        assertEquals(StorageNoticeKind.LEDGER_UNAVAILABLE, repo.storageNotices.value.single().kind)
        assertEquals(setOf("AAPL", "BTC-USD"), repo.user.value.holdings.keys)
        blockSnapshotRead = false
        assertEquals(HoldingSaveResult.LEDGER_UNAVAILABLE, repo.setHolding("ABC", holding("1", "10")))
        assertThrows(IOException::class.java) { store.saveLedger(Ledger()) }
        assertArrayEquals(snapshot, user.readBytes())
        assertArrayEquals(corrupt, file.readBytes())
        assertTrue(temp.root.listFiles().orEmpty().none { it.name.startsWith("ledger.corrupt-") })
    }

    @Test
    fun futureLedgerKeepsSnapshotVisibleEvenWhenItsRowsCannotBeDecoded() {
        val snapshot = fixture()
        temp.newFile("user.json").writeBytes(snapshot)
        val future = """{"version":2,"entries":[{"future":"format"}]}"""
        val file = temp.newFile("ledger.json").apply { writeText(future) }

        val repo = repository()
        assertEquals(StorageNoticeKind.LEDGER_FUTURE_VERSION, repo.storageNotices.value.single().kind)
        assertEquals(setOf("AAPL", "BTC-USD"), repo.user.value.holdings.keys)
        assertEquals(HoldingSaveResult.LEDGER_READ_ONLY, repo.setHolding("AAPL", null))
        repo.setNote("AAPL", "Still visible")
        assertEquals(repo.user.value.holdings, store().loadUser().holdings)
        assertEquals(future, file.readText())
    }

    @Test
    fun ledgerWithOnlyRawRowsKeepsSnapshotVisibleAndSafeOnSave() {
        temp.newFile("user.json").writeBytes(fixture())
        val raw = """{"version":1,"transactions":[{"type":"UNKNOWN"}]}"""
        val file = temp.newFile("ledger.json").apply { writeText(raw) }

        val repo = repository()
        assertEquals(StorageNoticeKind.LEDGER_ROWS_PRESERVED, repo.storageNotices.value.single().kind)
        assertEquals(setOf("AAPL", "BTC-USD"), repo.user.value.holdings.keys)
        assertEquals(HoldingSaveResult.LEDGER_UNAVAILABLE, repo.setHolding("AAPL", null))
        repo.setNote("AAPL", "Still visible")
        assertEquals(repo.user.value.holdings, store().loadUser().holdings)
        assertEquals(raw, file.readText())
    }

    @Test
    fun removingAFlaggedZeroSharePositionHidesItAndPreservesItsHistory() {
        val oversale = opening().copy(id = "oversale", type = TransactionType.SELL)
        store().saveLedger(Ledger(listOf(oversale)))
        val repo = repository()
        val flagged = repo.user.value.holdings.getValue("ABC")
        assertEquals(0.0, flagged.shares, 0.0)
        assertTrue(flagged.hasInconsistency)

        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("ABC", null))
        assertFalse("ABC" in repo.user.value.holdings)
        assertFalse("ABC" in repository().user.value.holdings)
        assertFalse("ABC" in store().loadUser().holdings)
        val ledger = store().loadLedger().ledger!!
        assertEquals(listOf(oversale), ledger.transactions.dropLast(1))
        assertEquals(TransactionType.POSITION_ADJUSTMENT, ledger.transactions.last().type)
        assertTrue(ledgerPositions(ledger.transactions).getValue("ABC").hasInconsistency)
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("ABC", null))
        assertEquals(ledger, store().loadLedger().ledger)
    }

    @Test
    fun failedLedgerRebuildKeepsTheCurrentSnapshotVisible() {
        val store = store()
        val snapshot = mapOf("ABC" to Holding(2.0, -1.0))
        store.saveUser(UserData(holdings = snapshot))
        val corrupt = "{broken".toByteArray()
        val file = temp.newFile("ledger.json").apply { writeBytes(corrupt) }

        val repo = repository(store)
        assertTrue(repo.storageNotices.value.any { it.kind == StorageNoticeKind.LEDGER_UNAVAILABLE })
        assertEquals(snapshot, repo.user.value.holdings)
        assertArrayEquals(corrupt, file.readBytes())
    }

    @Test
    fun remigrationPreservesEstimatesAndInconsistencyIncludingZeroShareRows() {
        val estimate = opening().copy(status = TransactionStatus.ESTIMATED)
        val oversale = Transaction("empty-sale", "EMPTY", TransactionType.SELL, 2,
            "1".toBigDecimal(), "10".toBigDecimal(), "USD")
        val inconsistent = opening().copy(id = "positive", symbol = "POSITIVE", quantity = "4".toBigDecimal())
        val wrongCurrency = oversale.copy(id = "invalid-currency", symbol = "POSITIVE", currency = "EUR")
        store().saveLedger(Ledger(listOf(estimate, oversale, inconsistent, wrongCurrency)))
        val repo = repository()
        assertEquals(repo.user.value.holdings, store().loadUser().holdings)
        assertTrue(File(temp.root, "ledger.json").delete())

        repository()
        val restarted = repository().user.value.holdings
        assertTrue(restarted.getValue("ABC").containsEstimates)
        assertFalse(restarted.getValue("ABC").hasInconsistency)
        assertEquals(2.0, restarted.getValue("ABC").shares, 0.0)
        assertTrue(restarted.getValue("POSITIVE").hasInconsistency)
        assertEquals(4.0, restarted.getValue("POSITIVE").shares, 0.0)
        assertTrue(restarted.getValue("EMPTY").hasInconsistency)
        assertEquals(0.0, restarted.getValue("EMPTY").shares, 0.0)
        assertTrue(store().loadLedger().ledger!!.transactions.all { it.status == TransactionStatus.ESTIMATED })
    }

    @Test
    fun clearAndReaddWithSaleHistoryKeepsRealizedGain() {
        val store = store()
        val history = saleHistory()
        store.saveLedger(Ledger(history))
        val repo = repository()
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("ABC", null))
        val cleared = store.loadLedger().ledger!!
        assertEquals(history, cleared.transactions.dropLast(1))
        assertFalse("ABC" in repo.user.value.holdings)
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("ABC", holding("10.5", "197.3")))
        val reopened = store.loadLedger().ledger!!
        assertEquals(4, reopened.transactions.size)
        assertEquals(10.5, repo.user.value.holdings.getValue("ABC").shares, 0.0)
        for (ledger in listOf(cleared, reopened)) {
            val position = ledgerPositions(ledger.transactions).getValue("ABC")
            assertEquals(0, "105.4".toBigDecimal().compareTo(position.realizedGain))
            assertFalse(position.hasInconsistency)
        }
    }

    @Test
    fun netPositionWithMultipleTradesCanBeSavedAndEdited() {
        val store = store()
        val history = saleHistory()
        store.saveLedger(Ledger(history))
        val repo = repository()
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("ABC", holding("8.5", "197.3")))
        assertEquals(history, store.loadLedger().ledger!!.transactions)

        val edited = holding("9.25", "180.0500000001")
        assertEquals(HoldingSaveResult.SAVED, repo.setHolding("ABC", edited))
        val persisted = store.loadLedger().ledger!!.transactions
        assertEquals(history, persisted.dropLast(1))
        assertEquals(TransactionType.POSITION_ADJUSTMENT, persisted.last().type)
        val position = repository().user.value.holdings.getValue("ABC")
        assertEquals(edited.quantity, position.quantityExact)
        assertEquals(edited.averageCost, position.averageCostExact)
        assertEquals(HoldingSaveResult.CURRENCY_MISMATCH, repo.setHolding("ABC", edited.copy(quoteCurrency = "EUR")))
        assertEquals(persisted, store.loadLedger().ledger!!.transactions)
    }

    private fun store() = FileStore(temp.root)

    private fun repository(store: FileStore = store()) =
        Repository(store, OfflineProvider, scope, SilentEffects, Dispatchers.Unconfined)

    private fun fixture(): ByteArray = requireNotNull(javaClass.getResourceAsStream("/user-1.1.2.json")).use { it.readBytes() }

    private fun opening() = Transaction("opening", "ABC", TransactionType.OPENING_BALANCE, 1,
        "2".toBigDecimal(), "10".toBigDecimal(), "USD")

    private fun saleHistory() = listOf(
        opening().copy(quantity = "10.5".toBigDecimal(), unitPrice = "197.3".toBigDecimal()),
        Transaction("sell", "ABC", TransactionType.SELL, 2, "2".toBigDecimal(), "250".toBigDecimal(), "USD"),
    )

    private fun holding(quantity: String, cost: String) = HoldingInput(quantity.toBigDecimal(), cost.toBigDecimal(), "USD")

    private object OfflineProvider : MarketDataProvider {
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)
        override suspend fun quote(symbol: String, name: String?, previous: Quote?) = unavailable
        override suspend fun history(symbol: String, range: ChartRange) = unavailable
        override suspend fun search(query: String) = unavailable
        override suspend fun news(symbol: String, includeRss: Boolean) = unavailable
    }

    private object SilentEffects : RepositoryEffects {
        override fun updateWidgets() = Unit
        override fun updateShortcuts(user: UserData) = Unit
        override fun scheduleRefresh(minutes: Int) = Unit
        override fun notifyAlert(hit: AlertHit) = Unit
    }
}
