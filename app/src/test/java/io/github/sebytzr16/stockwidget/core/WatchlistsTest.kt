package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetKind
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.displayHoldings
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import io.github.sebytzr16.stockwidget.data.Repository
import io.github.sebytzr16.stockwidget.data.RepositoryEffects
import io.github.sebytzr16.stockwidget.data.removeWatchItem
import io.github.sebytzr16.stockwidget.data.restoreWatchItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class WatchlistsTest {

    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After fun stopScope() = scope.cancel()

    private val items = listOf(
        WatchItem("AAPL", "Apple"),
        WatchItem("MSFT", "Microsoft", pinned = true),
        WatchItem("BTC-USD", "Bitcoin"),
    )

    private fun itemsJson() = JSONArray().apply {
        put(JSONObject().put("s", "AAPL").put("n", "Apple"))
        put(JSONObject().put("s", "MSFT").put("n", "Microsoft").put("p", true))
        put(JSONObject().put("s", "BTC-USD").put("n", "Bitcoin"))
    }

    @Test
    fun legacyUserFileMigratesToTheDefaultList() {
        val fixture = javaClass.getResource("/user-1.1.2.json")!!.readText()
        val decoded = Codec.decodeUser(fixture)

        assertEquals(listOf("AAPL"), decoded.items.map { it.symbol })
        assertEquals(listOf(Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf("AAPL"))), decoded.watchlists)
        assertEquals(DEFAULT_WATCHLIST_ID, decoded.activeWatchlistId)
        // Nothing else moved: holdings, alerts and notes are untouched.
        assertEquals(10.5, decoded.holdings.getValue("AAPL").shares, 0.0)
        assertEquals("Review after earnings", decoded.notes["AAPL"])
        assertEquals(1, decoded.alerts.size)
    }

    @Test
    fun legacyItemOrderBecomesTheDefaultListOrder() {
        val legacy = JSONObject().put("v", 1).put("items", itemsJson())
        val decoded = Codec.decodeUser(legacy.toString())

        assertEquals(listOf("AAPL", "MSFT", "BTC-USD"), decoded.activeWatchlist().symbols)
        assertEquals(DEFAULT_WATCHLIST_ID, decoded.activeWatchlistId)
        assertEquals(3, decoded.items.size)
    }

    @Test
    fun filesFromALaterVersionKeepTheirLists() {
        val stored = JSONObject()
            .put("v", 1)
            .put("items", itemsJson())
            .put(
                "watchlists",
                JSONArray()
                    .put(JSONObject().put("id", DEFAULT_WATCHLIST_ID).put("n", DEFAULT_WATCHLIST_NAME).put("s", JSONArray().put("AAPL")))
                    .put(JSONObject().put("id", "list-1").put("n", "Tech").put("s", JSONArray().put("MSFT").put("AAPL").put("MSFT")))
                    .put(JSONObject().put("id", "list-1").put("n", "Duplicate id").put("s", JSONArray().put("BTC-USD")))
                    .put(JSONObject().put("id", "").put("n", "Blank id").put("s", JSONArray().put("BTC-USD")))
                    .put(JSONObject().put("id", "list-2").put("n", "Gone").put("s", JSONArray().put("DELISTED"))),
            )
            .put("active", "list-1")
        val decoded = Codec.decodeUser(stored.toString())

        assertEquals(listOf(DEFAULT_WATCHLIST_ID, "list-1", "list-2"), decoded.watchlists.map { it.id })
        // Duplicate symbols in a list are dropped; the first entry wins a duplicate id.
        assertEquals(listOf("MSFT", "AAPL"), decoded.watchlist("list-1")!!.symbols)
        assertEquals("Tech", decoded.watchlist("list-1")!!.name)
        // A reference without a watch item keeps the stock visible instead of dropping it.
        assertEquals(listOf("DELISTED"), decoded.watchlist("list-2")!!.symbols)
        assertTrue(decoded.items.any { it.symbol == "DELISTED" && it.name == "DELISTED" })
        assertEquals("list-1", decoded.activeWatchlistId)

        // An unknown active id falls back to the first list.
        val unknownActive = Codec.decodeUser(stored.put("active", "not-a-list").toString())
        assertEquals(DEFAULT_WATCHLIST_ID, unknownActive.activeWatchlistId)
    }

    @Test
    fun listsRoundTripAndLegacyFieldsStayInSync() {
        val user = UserData(
            items = items,
            holdings = mapOf("AAPL" to Holding(2.0, 100.0)),
            alerts = listOf(PriceAlert(1, "AAPL", AlertKind.ABOVE, 200.0)),
            notes = mapOf("AAPL" to "keep an eye on it"),
            watchlists = listOf(
                Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf("AAPL", "MSFT")),
                Watchlist("list-1", "Crypto", listOf("BTC-USD", "AAPL")),
            ),
            activeWatchlistId = "list-1",
        )
        val encoded = JSONObject(Codec.encodeUser(user))

        // A downgrade still sees every stock, in the item order it always had.
        assertEquals(3, encoded.getJSONArray("items").length())
        assertEquals("list-1", encoded.getString("active"))
        assertEquals(user, Codec.decodeUser(encoded.toString()))
    }

    @Test
    fun deletingAListKeepsHoldingsAlertsAndNotes() {
        val user = UserData(
            items = items,
            holdings = mapOf("MSFT" to Holding(1.0, 300.0)),
            alerts = listOf(PriceAlert(5, "MSFT", AlertKind.MOVE, 4.0)),
            notes = mapOf("MSFT" to "keep me"),
            watchlists = listOf(
                Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf("AAPL")),
                Watchlist("list-1", "Tech", listOf("MSFT", "AAPL")),
                Watchlist("list-2", "Crypto", listOf("BTC-USD")),
            ),
            activeWatchlistId = "list-2",
        )
        val after = user.withWatchlistDeleted("list-2")

        assertEquals(listOf(DEFAULT_WATCHLIST_ID, "list-1"), after.watchlists.map { it.id })
        // Only the stock no other list holds leaves the watchlist; its records stay.
        assertEquals(listOf("AAPL", "MSFT"), after.items.map { it.symbol })
        assertEquals(user.holdings, after.holdings)
        assertEquals(user.alerts, after.alerts)
        assertEquals(mapOf("MSFT" to "keep me"), after.notes)
        // The deleted list was active, so the first remaining list takes over.
        assertEquals(DEFAULT_WATCHLIST_ID, after.activeWatchlistId)

        // The default list and the last remaining list can never be deleted.
        assertEquals(user, user.withWatchlistDeleted(DEFAULT_WATCHLIST_ID))
        val onlyOne = user.copy(
            watchlists = listOf(Watchlist("list-1", "Only", listOf("AAPL"))),
            activeWatchlistId = "list-1",
        )
        assertEquals(onlyOne, onlyOne.withWatchlistDeleted("list-1"))
    }

    @Test
    fun deletingAListLeavesTheLedgerFileAlone() {
        val dir = Files.createTempDirectory("watchlists").toFile()
        try {
            val store = FileStore(dir)
            val ledger = Ledger(
                listOf(
                    Transaction(
                        "opening", "AAPL", TransactionType.OPENING_BALANCE, 1,
                        "2".toBigDecimal(), "100".toBigDecimal(), "USD",
                    ),
                ),
            )
            store.saveLedger(ledger)
            val before = File(dir, "ledger.json").readBytes()
            val user = UserData(
                items = items,
                holdings = ledger.displayHoldings(),
                watchlists = listOf(
                    Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf("AAPL")),
                    Watchlist("list-1", "Tech", listOf("MSFT")),
                ),
                activeWatchlistId = "list-1",
            )

            store.saveUser(user.withWatchlistDeleted("list-1"))

            assertEquals(ledger, store.loadLedger().ledger)
            assertArrayEquals(before, File(dir, "ledger.json").readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun removingASymbolFromOneOfTwoListsKeepsTheWatchItem() {
        val user = UserData(
            items = items,
            notes = mapOf("AAPL" to "still a note"),
            watchlists = listOf(
                Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf("AAPL", "MSFT")),
                Watchlist("list-1", "Tech", listOf("AAPL")),
            ),
            activeWatchlistId = "list-1",
        )
        val (after, removed) = user.removeWatchItem("AAPL", "list-1")!!

        assertEquals(listOf("default", "list-1"), after.watchlists.map { it.id })
        assertEquals(listOf("AAPL", "MSFT"), after.watchlist(DEFAULT_WATCHLIST_ID)!!.symbols)
        assertTrue(after.watchlist("list-1")!!.symbols.isEmpty())
        // The other list still holds it, so the watch item and its note stay.
        assertTrue(after.items.any { it.symbol == "AAPL" })
        assertEquals("still a note", after.notes["AAPL"])
        assertEquals(listOf(DEFAULT_WATCHLIST_ID, "list-1"), removed.lists)

        // Undo puts it back in the list it was removed from; the item was never gone.
        val undoSingle = after.restoreWatchItem(removed)
        assertEquals(listOf("AAPL"), undoSingle.watchlist("list-1")!!.symbols)
        assertEquals(listOf("AAPL", "MSFT"), undoSingle.watchlist(DEFAULT_WATCHLIST_ID)!!.symbols)
        assertTrue(undoSingle.items.any { it.symbol == "AAPL" })

        // Leaving the last list removes the watch item through the existing path.
        val (last, lastRemoved) = after.removeWatchItem("AAPL", DEFAULT_WATCHLIST_ID)!!
        assertTrue(last.items.none { it.symbol == "AAPL" })
        assertNull(last.notes["AAPL"])
        assertTrue(last.watchlists.none { "AAPL" in it.symbols })

        // Undo restores the item, its note and the list membership captured with it, at the
        // position it had inside the list.
        val undone = last.restoreWatchItem(lastRemoved)
        assertEquals(listOf("AAPL", "MSFT", "BTC-USD"), undone.items.map { it.symbol })
        assertEquals("still a note", undone.notes["AAPL"])
        assertEquals(listOf("AAPL", "MSFT"), undone.watchlist(DEFAULT_WATCHLIST_ID)!!.symbols)
        assertTrue(undone.watchlist("list-1")!!.symbols.isEmpty())
    }

    @Test
    fun undoPutsTheSymbolBackAtItsPositionInEveryList() {
        val user = UserData(
            items = items,
            watchlists = listOf(
                Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf("AAPL", "MSFT", "BTC-USD")),
                Watchlist("list-1", "Tech", listOf("MSFT", "AAPL")),
            ),
            activeWatchlistId = DEFAULT_WATCHLIST_ID,
        )
        val (after, removed) = user.removeWatchItem("MSFT", DEFAULT_WATCHLIST_ID)!!

        // list-1 still holds MSFT, so only the default list loses it and the item stays.
        assertEquals(listOf("AAPL", "BTC-USD"), after.watchlist(DEFAULT_WATCHLIST_ID)!!.symbols)
        assertTrue(after.items.any { it.symbol == "MSFT" })

        val undone = after.restoreWatchItem(removed)
        assertEquals(listOf("AAPL", "MSFT", "BTC-USD"), undone.watchlist(DEFAULT_WATCHLIST_ID)!!.symbols)
        assertEquals(listOf("MSFT", "AAPL"), undone.watchlist("list-1")!!.symbols)
    }

    @Test
    fun listEditsStayConsistent() {
        val user = UserData(items = items)

        val created = user.withWatchlistCreated("list-1", "Tech")
        assertEquals(listOf(DEFAULT_WATCHLIST_ID, "list-1"), created.watchlists.map { it.id })
        assertEquals("list-1", created.activeWatchlistId)
        // Blank and duplicate ids change nothing.
        assertEquals(created, created.withWatchlistCreated("list-1", "Again"))
        assertEquals(created, created.withWatchlistCreated(" ", "No id"))

        val renamed = created.withWatchlistRenamed("list-1", "Crypto")
        assertEquals("Crypto", renamed.watchlist("list-1")!!.name)
        assertEquals(renamed, renamed.withWatchlistRenamed("list-1", "  "))
        assertEquals(renamed, renamed.withWatchlistRenamed("missing", "Nope"))

        val reordered = renamed.withWatchlistsReordered(listOf("list-1"))
        assertEquals(listOf("list-1", DEFAULT_WATCHLIST_ID), reordered.watchlists.map { it.id })
        assertEquals("list-2", reordered.nextWatchlistId())
        assertEquals(created, created.withActiveWatchlist("missing"))
        assertEquals("list-1", created.withActiveWatchlist("list-1").activeWatchlistId)

        // A new stock joins one list only, and its watch item is created once.
        val withStock = created.withSymbolInWatchlist("list-1", "TSLA", "Tesla")
        assertEquals(listOf("TSLA"), withStock.watchlist("list-1")!!.symbols)
        assertEquals(listOf("AAPL", "MSFT", "BTC-USD", "TSLA"), withStock.items.map { it.symbol })
        assertEquals(withStock, withStock.withSymbolInWatchlist("list-1", "TSLA", "Tesla"))
        assertEquals(withStock, withStock.withSymbolInWatchlist("missing", "NVDA", "NVIDIA"))
    }

    @Test
    fun widgetsResolveTheirListWithAFallback() {
        val user = UserData(
            items = items,
            watchlists = listOf(
                Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf("AAPL", "MSFT")),
                Watchlist("list-1", "Crypto", listOf("BTC-USD")),
            ),
        )
        fun watchlistWidget(id: String) =
            WidgetConfig(appWidgetId = 1, kind = WidgetKind.LIST, source = WidgetSource.Watchlist(id))

        assertEquals(listOf("BTC-USD"), resolveWidgetSymbols(user, watchlistWidget("list-1")))
        assertEquals(listOf("AAPL", "MSFT"), resolveWidgetSymbols(user, watchlistWidget(DEFAULT_WATCHLIST_ID)))
        assertEquals(listOf("AAPL", "MSFT"), resolveWidgetSymbols(user, watchlistWidget("deleted")))

        val explicit = WidgetConfig(
            appWidgetId = 2,
            kind = WidgetKind.TWO,
            source = WidgetSource.Symbols(listOf("MSFT")),
        )
        assertEquals(listOf("MSFT"), resolveWidgetSymbols(user, explicit))
        val portfolio = WidgetConfig(appWidgetId = 3, kind = WidgetKind.PORTFOLIO, source = WidgetSource.Portfolio)
        assertTrue(resolveWidgetSymbols(user, portfolio).isEmpty())

        // No default list: the first list answers. No lists at all: the legacy item order does.
        val noDefault = user.copy(watchlists = listOf(Watchlist("list-1", "Crypto", listOf("BTC-USD"))))
        assertEquals(listOf("BTC-USD"), resolveWidgetSymbols(noDefault, watchlistWidget("gone")))
        val noLists = user.copy(watchlists = emptyList())
        assertEquals(listOf("AAPL", "MSFT", "BTC-USD"), resolveWidgetSymbols(noLists, watchlistWidget(DEFAULT_WATCHLIST_ID)))
    }

    @Test
    fun reorderingTheActiveListLeavesOtherListsAlone() {
        val repo = repository(
            UserData(
                items = items,
                watchlists = listOf(
                    Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf("AAPL", "MSFT", "BTC-USD")),
                    Watchlist("list-1", "Tech", listOf("MSFT", "AAPL")),
                ),
                activeWatchlistId = DEFAULT_WATCHLIST_ID,
            ),
        )

        repo.reorder(listOf("BTC-USD", "AAPL", "MSFT"))

        assertEquals(listOf("BTC-USD", "AAPL", "MSFT"), repo.user.value.watchlist(DEFAULT_WATCHLIST_ID)!!.symbols)
        assertEquals(listOf("MSFT", "AAPL"), repo.user.value.watchlist("list-1")!!.symbols)
    }

    @Test
    fun refreshTracksEveryListNotJustTheActiveOne() {
        val user = UserData(
            items = listOf(WatchItem("AAPL", "Apple")),
            watchlists = listOf(
                Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf("AAPL")),
                Watchlist("list-1", "Tech", listOf("MSFT")),
                Watchlist("list-2", "Crypto", listOf("BTC-USD")),
            ),
            activeWatchlistId = "list-1",
        )
        val tracked = repository(user).trackedSymbols(user)

        user.watchlists.forEach { assertTrue(tracked.containsAll(it.symbols)) }
    }

    private fun repository(user: UserData): Repository {
        val store = FileStore(temp.root)
        store.saveUser(user)
        return Repository(store, OfflineProvider, scope, SilentEffects, Dispatchers.Unconfined)
    }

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
