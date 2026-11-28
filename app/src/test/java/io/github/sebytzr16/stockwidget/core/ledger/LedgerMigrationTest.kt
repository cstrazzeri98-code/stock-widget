package io.github.sebytzr16.stockwidget.core.ledger

import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.StorageNoticeKind
import io.github.sebytzr16.stockwidget.core.activeWatchlist
import io.github.sebytzr16.stockwidget.data.removeWatchItem
import io.github.sebytzr16.stockwidget.data.restoreWatchItem
import org.json.JSONObject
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

class LedgerMigrationTest {
    @get:Rule val temp = TemporaryFolder()

    private val market = MarketData(quotes = mapOf("AAPL" to Quote("AAPL", price = 220.0, currency = "USD")))

    @Test
    fun migratesTwoOpeningBalancesAndPreservesTheOriginalBackup() {
        val userFile = installFixture()
        val original = userFile.readBytes()
        val store = FileStore(temp.root)
        val loaded = store.loadLedger(market, now = 123)
        assertTrue(loaded.notices.isEmpty())
        val ledger = requireNotNull(loaded.ledger)
        val rows = ledger.transactions.associateBy { it.symbol }
        assertEquals(setOf("mig-AAPL", "mig-BTC-USD"), ledger.transactions.map { it.id }.toSet())
        assertEquals(2, ledger.transactions.size)
        assertEquals("USD", rows.getValue("AAPL").currency)
        assertEquals("", rows.getValue("BTC-USD").currency)
        assertEquals("0.12345678".toBigDecimal(), rows.getValue("BTC-USD").quantity)
        assertEquals("197.3".toBigDecimal(), rows.getValue("AAPL").unitPrice)
        rows.values.forEach {
            assertEquals(TransactionType.OPENING_BALANCE, it.type)
            assertEquals(TransactionSource.MIGRATED, it.source)
            assertEquals(TransactionStatus.CONFIRMED, it.status)
            assertEquals(123L, it.tradeTime)
            assertEquals("Opening balance migrated from v1 holding", it.note)
        }
        assertArrayEquals(original, userFile.readBytes())
        val backup = File(temp.root, "user.v1.backup.json")
        assertArrayEquals(original, backup.readBytes())

        val legacy = store.loadUser()
        assertEquals(1, legacy.alerts.size)
        assertEquals(1, legacy.notes.size)
        assertEquals(1, legacy.widgets.size)
        store.saveUser(legacy.copy(notes = emptyMap()))
        assertEquals(ledger, FileStore(temp.root).loadLedger(market, now = 456).ledger)
        assertArrayEquals(original, backup.readBytes())
        assertTrue(File(temp.root, "ledger.json").delete())
        assertEquals(2, requireNotNull(FileStore(temp.root).loadLedger(market, now = 789).ledger).transactions.size)
        assertArrayEquals(original, backup.readBytes())
    }

    @Test
    fun malformedUserDataIsMovedAsideVerbatimBeforeSavingDefaults() {
        temp.newFile("user.json").apply { writeText("{broken JSON") }
        temp.newFile("user.corrupt-100.json").apply { writeText("earlier backup") }
        val store = FileStore(temp.root)
        val loaded = store.loadUserState(100)
        assertEquals(StorageNoticeKind.USER_RECOVERED, loaded.notice?.kind)
        assertEquals("user.corrupt-101.json", loaded.notice?.detail)
        assertEquals("{broken JSON", File(temp.root, "user.corrupt-101.json").readText())
        assertEquals("earlier backup", File(temp.root, "user.corrupt-100.json").readText())
        assertFalse(File(temp.root, "user.json").exists())
    }

    @Test
    fun backupFailureLeavesLegacyHoldingsReadable() {
        val original = installFixture().readBytes()
        temp.newFolder("user.v1.backup.json")
        val store = FileStore(temp.root)
        val load = store.loadLedger(market)
        assertEquals(StorageNoticeKind.LEDGER_UNAVAILABLE, load.notices.single().kind)
        assertTrue(load.ledger == null && load.canUseLegacyHoldings)
        assertEquals(2, store.loadUser().holdings.size)
        assertArrayEquals(original, File(temp.root, "user.json").readBytes())
        assertFalse(File(temp.root, "ledger.json").exists())
    }

    @Test
    fun futureVersionIsDecodedReadOnlyAndCannotBeOverwritten() {
        val store = FileStore(temp.root)
        val ledger = migrateHoldings(mapOf("AAPL" to Holding(2.0, 220.0)), market, 123)
        val future = JSONObject(LedgerCodec.encode(ledger)).put("version", 2).put("futureField", "preserve").toString()
        val file = temp.newFile("ledger.json").apply { writeText(future) }
        val loaded = store.loadLedger()
        val readOnly = requireNotNull(loaded.ledger)
        assertTrue(readOnly.isReadOnly)
        assertEquals(ledger.transactions, readOnly.transactions)
        assertEquals(StorageNoticeKind.LEDGER_FUTURE_VERSION, loaded.notices.single().kind)
        assertEquals("2", loaded.notices.single().detail)
        assertThrows(IOException::class.java) { store.saveLedger(readOnly) }
        assertThrows(IOException::class.java) { store.saveLedger(Ledger()) }
        assertEquals(future, file.readText())
    }

    @Test
    fun watchlistRemovalPreservesLedgerAlertsAndPortfolioAndUndoRestoresNote() {
        installFixture()
        val store = FileStore(temp.root)
        val ledger = requireNotNull(store.loadLedger(market).ledger)
        val holdings = ledger.displayHoldings()
        val before = store.loadUser().copy(holdings = holdings)
        val (removed, undo) = requireNotNull(before.removeWatchItem("AAPL", before.activeWatchlist().id))
        assertTrue(removed.items.isEmpty())
        assertTrue(removed.notes.isEmpty())
        assertEquals(before.alerts, removed.alerts)
        assertEquals(holdings, removed.holdings)
        assertEquals(ledger, store.loadLedger(market).ledger)
        val quotes = market.quotes + ("BTC-USD" to Quote("BTC-USD", price = 25_000.0, currency = "USD"))
        val summary = requireNotNull(Portfolio.summarize(removed.holdings, quotes, emptyMap(), "USD"))
        assertTrue(summary.complete)
        assertEquals(220 * 10.5 + 25_000 * 0.12345678, summary.value, 0.001)
        assertEquals(before, removed.restoreWatchItem(undo))
        val withNewAlert = removed.copy(alerts = emptyList())
        assertTrue(withNewAlert.restoreWatchItem(undo).alerts.isEmpty())
    }

    @Test
    fun holdingEditorAppendsEditsAndClearsWithoutRemovingMigrationRows() {
        installFixture()
        val store = FileStore(temp.root)
        val first = requireNotNull(store.loadLedger(market, 123).ledger)
        val edited = first.adjustPosition("AAPL", HoldingInput("2".toBigDecimal(), "42".toBigDecimal(), "USD"), 456)
        val opened = edited.adjustPosition("XYZ", HoldingInput("3".toBigDecimal(), "5".toBigDecimal(), "CAD"), 456)
        store.saveLedger(opened)
        val reloaded = requireNotNull(FileStore(temp.root).loadLedger().ledger)
        assertEquals(4, reloaded.transactions.size)
        assertEquals(first.transactions, reloaded.transactions.take(2))
        assertEquals(2.0, reloaded.displayHoldings().getValue("AAPL").shares, 0.0)
        assertEquals(42.0, reloaded.displayHoldings().getValue("AAPL").avgCost, 0.0)
        assertEquals(3.0, reloaded.displayHoldings().getValue("XYZ").shares, 0.0)
        store.saveLedger(reloaded.adjustPosition("AAPL", null, 789))
        val cleared = requireNotNull(store.loadLedger().ledger)
        assertFalse("AAPL" in cleared.displayHoldings())
        assertEquals(reloaded.transactions, cleared.transactions.dropLast(1))
        assertEquals(Holding(10.5, 197.3), store.loadUser().holdings["AAPL"])
    }

    private fun installFixture(): File {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/user-1.1.2.json")).use { it.readBytes() }
        return temp.newFile("user.json").apply { writeBytes(bytes) }
    }
}
