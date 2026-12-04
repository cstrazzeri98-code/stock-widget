package io.github.sebytzr16.stockwidget.data

import android.content.Context
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.chart.CandleInterval
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.exchangeZone
import io.github.sebytzr16.stockwidget.core.dividends.Drip
import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.backup.Backup
import io.github.sebytzr16.stockwidget.core.backup.BackupBundle
import io.github.sebytzr16.stockwidget.core.backup.BackupException
import io.github.sebytzr16.stockwidget.core.backup.BackupProblem
import io.github.sebytzr16.stockwidget.core.backup.BackupRestoreTicket
import io.github.sebytzr16.stockwidget.core.backup.BackupSnapshot
import io.github.sebytzr16.stockwidget.core.backup.RestoreMode
import io.github.sebytzr16.stockwidget.core.backup.remapBackupWidgets
import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.MarketHours
import io.github.sebytzr16.stockwidget.core.MoverCategory
import io.github.sebytzr16.stockwidget.core.MoverRegion
import io.github.sebytzr16.stockwidget.core.MoversSnapshot
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.SearchResult
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.StorageNotice
import io.github.sebytzr16.stockwidget.core.StorageNoticeKind
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.alertIds
import io.github.sebytzr16.stockwidget.core.nextAlertId
import io.github.sebytzr16.stockwidget.core.activeWatchlist
import io.github.sebytzr16.stockwidget.core.alerts.AlertEngine
import io.github.sebytzr16.stockwidget.core.alerts.AlertEvaluation
import io.github.sebytzr16.stockwidget.core.alerts.commitAlertEvaluation
import io.github.sebytzr16.stockwidget.core.alerts.migrateReminder
import io.github.sebytzr16.stockwidget.core.pruneSnapshots
import io.github.sebytzr16.stockwidget.core.scheduledEventDates
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.fundamentals.FundamentalsRules
import io.github.sebytzr16.stockwidget.core.fundamentals.YahooFundamentals
import io.github.sebytzr16.stockwidget.core.isFresh
import io.github.sebytzr16.stockwidget.core.ledger.HoldingCurrencyMismatch
import io.github.sebytzr16.stockwidget.core.ledger.HoldingInput
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.LedgerCodec
import io.github.sebytzr16.stockwidget.core.ledger.LedgerEdit
import io.github.sebytzr16.stockwidget.core.ledger.RawLedgerRows
import io.github.sebytzr16.stockwidget.core.ledger.RecurringMarket
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionDraft
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.adjustPosition
import io.github.sebytzr16.stockwidget.core.ledger.displayHoldings
import io.github.sebytzr16.stockwidget.core.ledger.duplicateImportRows
import io.github.sebytzr16.stockwidget.core.ledger.editTransaction
import io.github.sebytzr16.stockwidget.core.ledger.errors
import io.github.sebytzr16.stockwidget.core.ledger.reverseTransaction
import io.github.sebytzr16.stockwidget.core.ledger.toTransaction
import io.github.sebytzr16.stockwidget.core.ledger.withImport
import io.github.sebytzr16.stockwidget.core.moversKey
import io.github.sebytzr16.stockwidget.core.news.CachedNews
import io.github.sebytzr16.stockwidget.core.news.NewsDedupe
import io.github.sebytzr16.stockwidget.core.news.NewsFeed
import io.github.sebytzr16.stockwidget.core.news.NewsJson
import io.github.sebytzr16.stockwidget.core.news.taggedWith
import io.github.sebytzr16.stockwidget.core.nextWatchlistId
import io.github.sebytzr16.stockwidget.core.provider.EventsProvider
import io.github.sebytzr16.stockwidget.core.provider.FundamentalsProvider
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.MoversProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import io.github.sebytzr16.stockwidget.core.provider.YahooMovers
import io.github.sebytzr16.stockwidget.core.provider.YahooProvider
import io.github.sebytzr16.stockwidget.core.recurring.ScheduledOccurrence
import io.github.sebytzr16.stockwidget.core.recurring.confirmOccurrence
import io.github.sebytzr16.stockwidget.core.recurring.correctOccurrence
import io.github.sebytzr16.stockwidget.core.recurring.deleteRecurringTransaction
import io.github.sebytzr16.stockwidget.core.recurring.hasTradingCurrency
import io.github.sebytzr16.stockwidget.core.recurring.pruneArchivedPlans
import io.github.sebytzr16.stockwidget.core.recurring.recordRecurringRun
import io.github.sebytzr16.stockwidget.core.recurring.recurringMarket
import io.github.sebytzr16.stockwidget.core.recurring.skipOccurrence
import io.github.sebytzr16.stockwidget.core.recurring.updateRecurringPlan
import io.github.sebytzr16.stockwidget.data.recurring.RecurringExecution
import io.github.sebytzr16.stockwidget.data.recurring.RecurringRun
import io.github.sebytzr16.stockwidget.data.recurring.RecurringSave
import io.github.sebytzr16.stockwidget.core.tools.EventsSnapshot
import io.github.sebytzr16.stockwidget.core.tools.YahooEventsProvider
import io.github.sebytzr16.stockwidget.core.watchlist
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetKind
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource
import io.github.sebytzr16.stockwidget.core.widget.removeWidgetConfigs
import io.github.sebytzr16.stockwidget.core.widget.withResolvedWidgetKind
import io.github.sebytzr16.stockwidget.core.widget.withWidgetConfig
import io.github.sebytzr16.stockwidget.core.withActiveWatchlist
import io.github.sebytzr16.stockwidget.core.withSymbolInWatchlist
import io.github.sebytzr16.stockwidget.core.withWatchlistCreated
import io.github.sebytzr16.stockwidget.core.withWatchlistDeleted
import io.github.sebytzr16.stockwidget.core.withWatchlistOrder
import io.github.sebytzr16.stockwidget.core.withWatchlistRenamed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.io.IOException
import java.time.LocalDate
import java.util.Currency
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class HoldingSaveResult { SAVED, LEDGER_UNAVAILABLE, LEDGER_READ_ONLY, CURRENCY_MISMATCH, INVALID_VALUES, WRITE_FAILED }

enum class TransactionSaveResult {
    SAVED,
    LEDGER_UNAVAILABLE,
    LEDGER_READ_ONLY,
    NOT_FOUND,
    ALREADY_REVERSED,
    INVALID_VALUES,
    /** One or more imported rows already exist in the ledger; nothing was written. */
    DUPLICATE,
    WRITE_FAILED,
}

data class TransactionSave(val result: TransactionSaveResult, val transactionId: String? = null)

/**
 * Outcome of a feed fetch: the merged stories plus the symbols whose request failed, so the UI
 * can tell a partial outage ("some stories") from a total one ("couldn't load news").
 */
data class FeedNewsResult(val items: List<NewsItem>, val failedSymbols: List<String> = emptyList()) {
    val totalFailure: Boolean get() = items.isEmpty() && failedSymbols.isNotEmpty()
}

/**
 * The app's single source of truth. User data and the last market data live in memory as
 * StateFlows backed by local JSON files. Refreshes are serialized, throttled and run
 * the symbol fetches in parallel; widgets and alerts update when new prices arrive.
 */
class Repository internal constructor(
    private val store: FileStore,
    private val provider: MarketDataProvider,
    private val scope: CoroutineScope,
    private val platform: RepositoryEffects,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Creates a movers provider per region and category; null when the provider has none. */
    private val moversFactory: ((MoverRegion, MoverCategory) -> MoversProvider<MoversSnapshot>)? =
        (provider as? YahooProvider)?.let { yahoo ->
            { region: MoverRegion, category: MoverCategory -> YahooMovers(yahoo.client, region, category) }
        },
    /** Disposable cache for the personal feed; never user data. Null in tests and without a context. */
    private val newsCacheFile: File? = null,
    /** Fundamental data; null when the market provider has none (the cards then stay hidden). */
    private val fundamentalsProvider: FundamentalsProvider<Fundamentals>? =
        (provider as? YahooProvider)?.let { YahooFundamentals(it.client) },
) {

    constructor(context: Context, provider: MarketDataProvider = YahooProvider()) : this(
        FileStore(File(context.applicationContext.filesDir, "data")),
        provider,
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
        AndroidRepositoryEffects(context.applicationContext),
        newsCacheFile = File(context.applicationContext.cacheDir, "news-feed.json"),
    )
    private val saveLock = Any()
    private val refreshMutex = Mutex()
    private val moversMutex = Mutex()
    private val widgetMutex = Mutex()
    private val recurringMutex = Mutex()
    private val eventsMutex = Mutex()
    private val fundamentalsMutex = Mutex()
    private val reminderRefreshMutex = Mutex()
    private val reminderRetryAt = mutableMapOf<String, Long>()
    private var reminderCooldownUntil = 0L

    private val _market = MutableStateFlow(store.loadMarket())
    private val userLoad = store.loadUserState()
    // A read or corruption notice means the in-memory settings came from defaults.
    private var localPrivacyAvailable = userLoad.notice == null
    private val ledgerLoad = store.loadLedger(_market.value)
    private val _ledgerFlow = MutableStateFlow(ledgerLoad.ledger)
    /** The ledger as last loaded or saved; null while it is unavailable this session. */
    val ledgerFlow: StateFlow<Ledger?> = _ledgerFlow.asStateFlow()
    /** Same snapshot exposed to the recurring screens; kept in sync by the [ledger] setter. */
    val recurringLedger: StateFlow<Ledger?> = ledgerFlow
    private var fallbackHoldings = userLoad.user.holdings
    private var ledger: Ledger?
        get() = _ledgerFlow.value
        set(value) { _ledgerFlow.value = value }
    private val _user = MutableStateFlow(userLoad.user.copy(
        alerts = userLoad.user.alerts.map { migrateReminder(it, _market.value.quotes[it.symbol]) },
        holdings = ledgerLoad.ledger?.takeIf { it.canDeriveHoldings() }?.displayHoldings()
            ?: ledgerLoad.legacyHoldings
            ?: userLoad.user.holdings.takeIf { ledgerLoad.ledger != null || ledgerLoad.canUseLegacyHoldings }.orEmpty(),
    ))
    private val _refreshing = MutableStateFlow(false)

    /** Full refreshes currently waiting or running; the pulled spinner stays until the last one ends. */
    private val refreshingCount = AtomicInteger(0)
    private val _storageNotices = MutableStateFlow(listOfNotNull(userLoad.notice) + ledgerLoad.notices)

    val user: StateFlow<UserData> = _user.asStateFlow()
    val market: StateFlow<MarketData> = _market.asStateFlow()
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    val settings: Settings get() = _user.value.settings
    val storageNotices = _storageNotices.asStateFlow()

    /** The current ledger snapshot for read-only analytics; null when it could not be read. */
    fun ledgerSnapshot(): Ledger? = ledger

    private val rangeCache = ConcurrentHashMap<String, Pair<Long, RangeSeries>>()
    private val newsCache = ConcurrentHashMap<String, Pair<Long, List<NewsItem>>>()
    private val feedCache = ConcurrentHashMap<String, Pair<Long, List<NewsItem>>>()
    private val feedDiskLock = Any()
    private var feedDisk: CachedNews? = null
    private var feedDiskLoaded = false

    /** Dividend and split events for the calendar; null when the provider has none. */
    private val eventsProvider: EventsProvider<EventsSnapshot>? =
        (provider as? YahooProvider)?.let { yahoo -> YahooEventsProvider(yahoo.client) }
    /** When each symbol's daily closes were last fetched, so a period alert cannot spam. */
    private val dailyClosesAt = ConcurrentHashMap<String, Long>()
    /** Symbols whose cached daily closes are the one-year series needed by indicator alerts. */
    private val dailyClosesLong: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Last time a movers fetch was started; throttles foreground retries while offline. */
    private var moversAttemptAt = 0L

    /** Sector ETFs an open heatmap needs; full refreshes keep their quotes while it is open. */
    private val heatmapSectors = ConcurrentHashMap.newKeySet<String>()

    init {
        if (settings.homeCurrency.isBlank()) {
            val home = deviceCurrency()
            _user.updateAndGet { it.copy(settings = it.settings.copy(homeCurrency = home)) }
        }
        if (_user.value != userLoad.user || userLoad.notice != null) saveUser()
    }

    // ---- Watchlist & user data ---------------------------------------------------------

    @Synchronized
    internal fun backupSnapshot(): BackupSnapshot = backupSnapshot(_user.value)

    internal fun previewBackup(bundle: BackupBundle, mode: RestoreMode): BackupRestoreTicket {
        val (user, current, privacyAvailable) = synchronized(this) {
            val user = _user.value
            Triple(user, backupSnapshot(user, restoring = true), localPrivacyAvailable)
        }
        val prepared = Backup.prepare(bundle, current, mode, platform.liveWidgetIds(), localPrivacyAvailable = privacyAvailable)
        return BackupRestoreTicket(prepared, current.ledgerJson, user, privacyAvailable)
    }

    @Synchronized
    internal fun restoreBackup(ticket: BackupRestoreTicket) {
        val before = _user.value
        val current = backupSnapshot(before, restoring = true)
        if (before != ticket.currentUser || current.ledgerJson != ticket.currentLedgerJson ||
            localPrivacyAvailable != ticket.localPrivacyAvailable
        ) {
            throw BackupException(BackupProblem.CHANGED)
        }
        val prepared = ticket.prepared
        store.restoreBackup(prepared.snapshot, current.copy(ledgerJson = LedgerCodec.encode(checkNotNull(ledger))))
        localPrivacyAvailable = true
        ledger = prepared.ledger
        fallbackHoldings = prepared.user.holdings
        _user.value = prepared.user
        updateWidgets()
        refreshAfterImport()
        scope.launch {
            if (before.settings.refreshMinutes != prepared.user.settings.refreshMinutes) {
                platform.scheduleRefresh(prepared.user.settings.refreshMinutes)
            }
            platform.updateShortcuts(_user.value)
        }
    }

    private fun backupSnapshot(user: UserData, restoring: Boolean = false): BackupSnapshot {
        val current = ledger ?: throw BackupException(BackupProblem.STORAGE)
        if (restoring && current.isReadOnly) throw BackupException(BackupProblem.VERSION)
        val snapshot = if (current.canDeriveHoldings()) user else user.copy(holdings = fallbackHoldings)
        return store.backupSnapshot(Codec.encodeUser(snapshot), current)
    }

    fun isTracked(symbol: String): Boolean = _user.value.items.any { it.symbol == symbol }

    /**
     * After a backup restore or a CSV import the cached quotes may come from another device or
     * be missing altogether, which leaves list sparklines flat until each stock is opened.
     * Fetches every tracked symbol at once through the normal refresh, so quotes, the 1-day
     * charts behind the sparklines and the widgets all update together.
     */
    fun refreshAfterImport() {
        scope.launch {
            refresh(force = true)
            updateWidgets()
        }
    }

    /** Adds a stock to the active list; false when it is already there. */
    fun add(symbol: String, name: String): Boolean =
        addToWatchlist(symbol, name, _user.value.activeWatchlist().id)

    /** Adds a stock to one list, creating its watch item only when it is new. */
    fun addToWatchlist(symbol: String, name: String, listId: String): Boolean {
        val list = _user.value.watchlist(listId) ?: return false
        if (symbol in list.symbols) return false
        update(EFFECT_WIDGETS or EFFECT_SHORTCUTS) { it.withSymbolInWatchlist(listId, symbol, name) }
        scope.launch { refresh(force = true, only = setOf(symbol)) }
        return true
    }

    /** Removes a stock from the active list; see [removeFromWatchlist]. */
    fun remove(symbol: String): RemovedStock? = removeFromWatchlist(symbol, _user.value.activeWatchlist().id)

    /**
     * Removes a stock from one list. The watch item (and its note) goes away only when no list
     * holds the symbol any more; holdings, the ledger and alerts always stay.
     */
    fun removeFromWatchlist(symbol: String, listId: String): RemovedStock? {
        var removed: RemovedStock? = null
        update(EFFECT_WIDGETS or EFFECT_SHORTCUTS) { current ->
            val result = current.removeWatchItem(symbol, listId)
            removed = result?.second
            result?.first ?: current
        }
        return removed
    }

    fun restore(r: RemovedStock) {
        update(EFFECT_WIDGETS or EFFECT_SHORTCUTS) { it.restoreWatchItem(r) }
    }

    fun togglePin(symbol: String) = update(EFFECT_WIDGETS or EFFECT_SHORTCUTS) { cur ->
        val items = cur.items.map { if (it.symbol == symbol) it.copy(pinned = !it.pinned) else it }
        cur.copy(items = items.filter { it.pinned } + items.filterNot { it.pinned })
    }

    /** Saves a new manual order for the active list; pinned stocks always stay above the others. */
    fun reorder(symbols: List<String>) = update(EFFECT_WIDGETS or EFFECT_SHORTCUTS) { cur ->
        val ordered = cur.withWatchlistOrder(cur.activeWatchlist().id, symbols)
        val bySymbol = ordered.items.associateBy { it.symbol }
        val items = symbols.mapNotNull { bySymbol[it] } + ordered.items.filter { it.symbol !in symbols }
        ordered.copy(items = items.filter { it.pinned } + items.filterNot { it.pinned })
    }

    // ---- Named lists --------------------------------------------------------------------

    fun setActiveWatchlist(id: String) = update(EFFECT_NONE) { it.withActiveWatchlist(id) }

    /** Creates an empty list, makes it active and returns its id. */
    fun createWatchlist(name: String): String {
        val id = _user.value.nextWatchlistId()
        update(EFFECT_NONE) { it.withWatchlistCreated(id, name) }
        return id
    }

    fun renameWatchlist(id: String, name: String) = update(EFFECT_NONE) { it.withWatchlistRenamed(id, name) }

    /** Deletes a list; the default list and all financial records are left alone. */
    fun deleteWatchlist(id: String) = update(EFFECT_WIDGETS or EFFECT_SHORTCUTS) { it.withWatchlistDeleted(id) }

    @Synchronized
    fun setHolding(symbol: String, holding: HoldingInput?): HoldingSaveResult {
        val market = _market.value
        val current = ledger ?: store.loadLedger(market).let { loaded ->
            loaded.notices.forEach(::reportStorageNotice)
            val recovered = loaded.ledger ?: return HoldingSaveResult.LEDGER_UNAVAILABLE
            ledger = recovered
            if (recovered.canDeriveHoldings()) {
                _user.updateAndGet { it.copy(holdings = recovered.displayHoldings()) }
                saveUserNow()
            }
            recovered
        }
        if (current.isReadOnly) return HoldingSaveResult.LEDGER_READ_ONLY
        if (!current.canDeriveHoldings()) return HoldingSaveResult.LEDGER_UNAVAILABLE
        val updated = try {
            current.adjustPosition(symbol, holding, System.currentTimeMillis())
        } catch (_: HoldingCurrencyMismatch) {
            return HoldingSaveResult.CURRENCY_MISMATCH
        } catch (_: IllegalArgumentException) {
            return HoldingSaveResult.INVALID_VALUES
        }
        if (updated == current) return HoldingSaveResult.SAVED
        val holdings = updated.displayHoldings()
        try {
            store.saveLedger(updated)
        } catch (_: IOException) {
            return HoldingSaveResult.WRITE_FAILED
        }
        ledger = updated
        _ledgerFlow.value = updated
        val user = _user.updateAndGet { it.copy(holdings = holdings) }
        saveUserNow()
        updateWidgets()
        val home = user.settings.homeCurrency
        val needed = Portfolio.neededCurrencies(holdings, market.quotes, home)
        if ((symbol in holdings && symbol !in market.quotes) || needed.any { Portfolio.rate(market.fx, it, home) == null }) {
            scope.launch { refresh(force = true) }
        }
        return HoldingSaveResult.SAVED
    }

    // ---- Transactions -------------------------------------------------------------------

    /**
     * Records a new transaction. A dividend for a DRIP-enabled symbol first loads the pay-date
     * close (a best-effort network read), then saves the dividend and its linked buy together.
     */
    suspend fun addTransaction(draft: TransactionDraft): TransactionSave {
        if (draft.errors().isNotEmpty()) return TransactionSave(TransactionSaveResult.INVALID_VALUES)
        val row = draft.toTransaction()
        val dripBuy = if (draft.type == TransactionType.DIVIDEND && draft.symbol in _user.value.dripSymbols) {
            dripBuyFor(row)
        } else null
        return saveAddedTransaction(row, dripBuy)
    }

    /**
     * The linked DRIP buy for a freshly recorded dividend, priced at the close on its pay date.
     * The pay-date history is loaded on a best-effort basis: when it cannot be fetched, or no
     * usable close is found, no buy is created rather than inventing shares at a wrong price.
     */
    private suspend fun dripBuyFor(dividend: Transaction): Transaction? {
        val points = try {
            (provider.history(dividend.symbol, ChartRange.Y1) as? ProviderResult.Success)?.value?.points
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        val close = Drip.closeOn(points, dividend.tradeTime, exchangeZone(_market.value.quotes[dividend.symbol]))
            ?: return null
        // The chart close is in the quote's (possibly minor) currency; the dividend may be in the
        // major unit, so tell buyFor which unit it is converting from.
        val quoteCurrency = _market.value.quotes[dividend.symbol]?.currency?.ifBlank { dividend.currency }
            ?: dividend.currency
        return Drip.buyFor(dividend, close, quoteCurrency)
    }

    @Synchronized
    private fun saveAddedTransaction(row: Transaction, dripBuy: Transaction?): TransactionSave {
        val current = when (val access = ledgerForEdit()) {
            is LedgerAccess.Ready -> access.ledger
            LedgerAccess.ReadOnly -> return TransactionSave(TransactionSaveResult.LEDGER_READ_ONLY)
            LedgerAccess.Unavailable -> return TransactionSave(TransactionSaveResult.LEDGER_UNAVAILABLE)
        }
        val updated = current.copy(transactions = current.transactions + row + listOfNotNull(dripBuy))
        return saveEditedLedger(updated, row.id)
    }

    @Synchronized
    fun editTransaction(id: String, draft: TransactionDraft): TransactionSave {
        val current = when (val access = ledgerForEdit()) {
            is LedgerAccess.Ready -> access.ledger
            LedgerAccess.ReadOnly -> return TransactionSave(TransactionSaveResult.LEDGER_READ_ONLY)
            LedgerAccess.Unavailable -> return TransactionSave(TransactionSaveResult.LEDGER_UNAVAILABLE)
        }
        return when (val edit = current.editTransaction(id, draft, System.currentTimeMillis())) {
            is LedgerEdit.Changed -> saveEditedLedger(edit.ledger, edit.transactionId)
            LedgerEdit.NotFound -> TransactionSave(TransactionSaveResult.NOT_FOUND)
            LedgerEdit.AlreadyReversed -> TransactionSave(TransactionSaveResult.ALREADY_REVERSED)
            LedgerEdit.Invalid -> TransactionSave(TransactionSaveResult.INVALID_VALUES)
        }
    }

    @Synchronized
    fun reverseTransaction(id: String): TransactionSave {
        val current = when (val access = ledgerForEdit()) {
            is LedgerAccess.Ready -> access.ledger
            LedgerAccess.ReadOnly -> return TransactionSave(TransactionSaveResult.LEDGER_READ_ONLY)
            LedgerAccess.Unavailable -> return TransactionSave(TransactionSaveResult.LEDGER_UNAVAILABLE)
        }
        return when (val edit = current.reverseTransaction(id, System.currentTimeMillis())) {
            is LedgerEdit.Changed -> saveEditedLedger(edit.ledger, edit.transactionId)
            LedgerEdit.NotFound -> TransactionSave(TransactionSaveResult.NOT_FOUND)
            LedgerEdit.AlreadyReversed -> TransactionSave(TransactionSaveResult.ALREADY_REVERSED)
            LedgerEdit.Invalid -> TransactionSave(TransactionSaveResult.INVALID_VALUES)
        }
    }

    /**
     * Deletes a transaction that belongs to a recurring occurrence and reopens that occurrence.
     * Ordinary rows cannot be deleted this way, so callers only offer it for linked rows.
     */
    @Synchronized
    fun deleteRecurringTransaction(id: String): TransactionSave {
        val current = when (val access = ledgerForEdit()) {
            is LedgerAccess.Ready -> access.ledger
            LedgerAccess.ReadOnly -> return TransactionSave(TransactionSaveResult.LEDGER_READ_ONLY)
            LedgerAccess.Unavailable -> return TransactionSave(TransactionSaveResult.LEDGER_UNAVAILABLE)
        }
        return when (val edit = current.deleteRecurringTransaction(id)) {
            is LedgerEdit.Changed -> saveEditedLedger(edit.ledger, edit.transactionId)
            LedgerEdit.NotFound -> TransactionSave(TransactionSaveResult.NOT_FOUND)
            LedgerEdit.AlreadyReversed -> TransactionSave(TransactionSaveResult.ALREADY_REVERSED)
            LedgerEdit.Invalid -> TransactionSave(TransactionSaveResult.INVALID_VALUES)
        }
    }

    /** Commits the rows the user confirmed in the CSV preview, reversing matched estimates. */
    @Synchronized
    fun importTransactions(rows: List<Transaction>, reconcileEstimateIds: Set<String>): TransactionSave {
        val current = when (val access = ledgerForEdit()) {
            is LedgerAccess.Ready -> access.ledger
            LedgerAccess.ReadOnly -> return TransactionSave(TransactionSaveResult.LEDGER_READ_ONLY)
            LedgerAccess.Unavailable -> return TransactionSave(TransactionSaveResult.LEDGER_UNAVAILABLE)
        }
        if (rows.any { it.type == TransactionType.CORRECTION }) return TransactionSave(TransactionSaveResult.INVALID_VALUES)
        // The preview can be stale (another edit, reconcile or refresh since it was built), so the
        // duplicate check runs again against the ledger that is about to be written.
        if (current.duplicateImportRows(rows, reconcileEstimateIds).isNotEmpty()) {
            return TransactionSave(TransactionSaveResult.DUPLICATE)
        }
        val updated = current.withImport(rows, reconcileEstimateIds, System.currentTimeMillis())
        return saveEditedLedger(updated, rows.lastOrNull()?.id)
    }

    private sealed interface LedgerAccess {
        data class Ready(val ledger: Ledger) : LedgerAccess
        data object ReadOnly : LedgerAccess
        data object Unavailable : LedgerAccess
    }

    private fun ledgerForEdit(): LedgerAccess {
        val current = ledger ?: store.loadLedger(_market.value).let { loaded ->
            loaded.notices.forEach(::reportStorageNotice)
            val recovered = loaded.ledger ?: return LedgerAccess.Unavailable
            ledger = recovered
            _ledgerFlow.value = recovered
            if (recovered.canDeriveHoldings()) {
                _user.updateAndGet { it.copy(holdings = recovered.displayHoldings()) }
                saveUserNow()
            }
            recovered
        }
        if (current.isReadOnly) return LedgerAccess.ReadOnly
        if (!current.canDeriveHoldings()) return LedgerAccess.Unavailable
        return LedgerAccess.Ready(current)
    }

    private fun saveEditedLedger(updated: Ledger, transactionId: String?): TransactionSave {
        val holdings = updated.displayHoldings()
        try {
            store.saveLedger(updated)
        } catch (_: IOException) {
            return TransactionSave(TransactionSaveResult.WRITE_FAILED, transactionId)
        }
        ledger = updated
        _ledgerFlow.value = updated
        val user = _user.updateAndGet { it.copy(holdings = holdings) }
        saveUserNow()
        updateWidgets()
        val market = _market.value
        val home = user.settings.homeCurrency
        val needed = Portfolio.neededCurrencies(holdings, market.quotes, home)
        if (needed.any { Portfolio.rate(market.fx, it, home) == null }) {
            scope.launch { refresh(force = true) }
        }
        return TransactionSave(TransactionSaveResult.SAVED, transactionId)
    }

    fun addAlert(symbol: String, kind: AlertKind, value: Double, periodDays: Int = 0) = update(EFFECT_NONE) { cur ->
        val id = nextAlertId(cur.alertIds())
        cur.copy(alerts = cur.alerts + PriceAlert(
            id, symbol, kind, value,
            periodDays = periodDays.coerceIn(0, 30),
            // The extreme cached before this alert exists is the bar a new 52-week high/low beats.
            baseline = baselineFor(kind, _market.value.quotes[symbol]),
        ))
    }

    fun setAlertEnabled(id: Long, enabled: Boolean) = update(EFFECT_NONE) { cur ->
        cur.copy(alerts = cur.alerts.map {
            if (it.id != id) return@map it
            val ladder = it.kind == AlertKind.LADDER
            it.copy(
                enabled = enabled,
                // A volume spike's day is its once-per-session record; toggling it must not
                // forget that it already fired today.
                lastFiredDay = if (it.kind == AlertKind.VOLUME_SPIKE) it.lastFiredDay else null,
                armed = true,
                // A ladder keeps its firing time so a quiet window that is still running is not
                // cleared; other kinds re-arm from scratch.
                lastFiredAt = if (ladder) it.lastFiredAt else 0L,
                // Re-enabling starts from today's cached extreme, not from an old baseline. A
                // ladder's baseline is its last price, so the next quote only records it again
                // instead of replaying a crossing that happened while the alert was off.
                baseline = if (enabled) baselineFor(it.kind, _market.value.quotes[it.symbol]) else it.baseline,
                lastPrice = if (enabled && ladder) null else it.lastPrice,
                // A re-enabled portfolio crossing seeds again from its next valuation, so a total
                // already past the threshold is not announced as a new crossing.
                lastSampleAt = if (enabled && (ladder || it.kind.isPortfolio)) 0L else it.lastSampleAt,
                // A re-enabled indicator seeds its side again, so a crossing that happened while
                // it was off is not announced late.
                indicatorSide = if (enabled) 0 else it.indicatorSide,
            )
        })
    }

    /**
     * Creates the alert when its id is new, otherwise replaces the alert with the same id.
     * Editing a trigger definition (kind, threshold, days or ladder) re-arms it and clears its
     * firing state; changing only a toggle such as fire-once keeps that state.
     */
    fun saveAlert(alert: PriceAlert, expected: PriceAlert? = null) = update(EFFECT_NONE) { cur ->
        val existing = cur.alerts.firstOrNull { it.id == alert.id }
        // A chart drag edits the rule it picked up. It may have been removed, disabled or
        // moved again before release, and an intervening fire-once edit must stay intact.
        if (expected != null && (existing?.enabled != true || existing.symbol != expected.symbol ||
                existing.kind != expected.kind || existing.value != expected.value)
        ) return@update cur
        if (existing == null) {
            val id = nextAlertId(cur.alertIds())
            cur.copy(alerts = cur.alerts + alert.copy(
                id = id,
                baseline = baselineFor(alert.kind, _market.value.quotes[alert.symbol]),
            ))
        } else {
            val newTrigger = existing.kind != alert.kind || existing.value != alert.value ||
                existing.periodDays != alert.periodDays || existing.ladderFrom != alert.ladderFrom ||
                existing.ladderTo != alert.ladderTo || existing.ladderStep != alert.ladderStep
            // Apply only the sheet's editable fields to the live record. Its enabled flag is a
            // live toggle (a fire-once alert may have fired while the sheet was open) and must
            // not be overwritten by the stale copy the sheet was opened with.
            val edited = existing.copy(
                symbol = alert.symbol,
                kind = alert.kind,
                value = alert.value,
                periodDays = alert.periodDays,
                fireOnce = if (expected == null) alert.fireOnce else existing.fireOnce,
                ladderFrom = alert.ladderFrom,
                ladderTo = alert.ladderTo,
                ladderStep = alert.ladderStep,
            )
            val reminder = existing.kind == alert.kind &&
                (alert.kind == AlertKind.EARNINGS || alert.kind == AlertKind.DIVIDEND)
            val saved = if (newTrigger) {
                edited.copy(
                    armed = true,
                    // Editing a volume spike must not forget a hit already sent this session.
                    lastFiredDay = if (alert.kind == AlertKind.VOLUME_SPIKE) existing.lastFiredDay else null,
                    lastFiredAt = if (alert.kind == AlertKind.VOLUME_SPIKE) existing.lastFiredAt else 0L,
                    lastPrice = null,
                    lastSampleAt = 0L,
                    indicatorSide = 0,
                    // Editing a reminder's lead time must not forget the events already notified.
                    remindedEventDays = if (reminder) existing.remindedEventDays else emptySet(),
                    baseline = baselineFor(alert.kind, _market.value.quotes[alert.symbol]),
                )
            } else {
                edited
            }
            cur.copy(alerts = cur.alerts.map { if (it.id == alert.id) saved else it })
        }
    }

    private fun baselineFor(kind: AlertKind, quote: Quote?): Double? = when (kind) {
        AlertKind.HIGH_52W -> quote?.yearHigh
        AlertKind.LOW_52W -> quote?.yearLow
        else -> null
    }?.takeIf { it.isFinite() && it > 0.0 }

    fun deleteAlert(id: Long) = update(EFFECT_NONE) { cur -> cur.copy(alerts = cur.alerts.filterNot { it.id == id }) }

    internal suspend fun runRecurringCheck(): RecurringRun = withContext(ioDispatcher) {
        recurringMutex.withLock {
            val current = ledger?.takeUnless { it.isReadOnly } ?: return@withLock RecurringRun.FINISHED
            RecurringExecution(provider, { _market.value.quotes[it]?.recurringMarket() }) { plan, rows ->
                saveRecurringRun(plan, rows)
            }.run(current, settings.homeCurrency, System.currentTimeMillis())
        }
    }

    suspend fun recurringMarket(symbol: String): RecurringMarket? = withContext(ioDispatcher) {
        _market.value.quotes[symbol]?.recurringMarket()?.takeIf { it.hasTradingCurrency() }
            ?: when (val result = provider.quote(symbol)) {
                is ProviderResult.Success -> result.value.recurringMarket()
                is ProviderResult.Failure -> null
            }
    }

    suspend fun saveRecurringPlan(plan: RecurringPlan, previous: RecurringPlan?): Boolean = withContext(ioDispatcher) {
        saveRecurringLedger { current ->
            current.updateRecurringPlan(plan, previous, System.currentTimeMillis()) { UUID.randomUUID().toString() }
        }
    }

    suspend fun reviewRecurring(id: String, skip: Boolean = false, actual: Transaction? = null): Boolean =
        withContext(ioDispatcher) {
            saveRecurringLedger { current ->
                when {
                    skip -> current.skipOccurrence(id)
                    actual != null -> current.correctOccurrence(id, actual)
                    else -> current.confirmOccurrence(id)
                }
            }
        }

    @Synchronized
    private fun saveRecurringRun(
        plan: RecurringPlan,
        rows: List<Pair<ScheduledOccurrence, Transaction>>,
    ): RecurringSave {
        val current = ledger ?: return RecurringSave.FAILED
        if (current.isReadOnly) return RecurringSave.FAILED
        val updated = current.recordRecurringRun(plan, rows, System.currentTimeMillis()) ?: return RecurringSave.STALE
        if (updated == current) return RecurringSave.SAVED
        try {
            store.saveLedger(updated)
        } catch (_: IOException) {
            return RecurringSave.FAILED
        }
        ledger = updated
        if (updated.transactions != current.transactions && updated.canDeriveHoldings()) {
            _user.updateAndGet { it.copy(holdings = updated.displayHoldings()) }
            saveUserNow()
            updateWidgets()
        }
        return RecurringSave.SAVED
    }

    @Synchronized
    private fun saveRecurringLedger(transform: (Ledger) -> Ledger): Boolean {
        val current = ledger ?: return false
        if (current.isReadOnly) return false
        val updated = transform(current).pruneArchivedPlans(System.currentTimeMillis())
        if (updated == current) return false
        try {
            store.saveLedger(updated)
        } catch (_: IOException) {
            return false
        }
        ledger = updated
        if (updated.transactions != current.transactions && updated.canDeriveHoldings()) {
            _user.updateAndGet { it.copy(holdings = updated.displayHoldings()) }
            saveUserNow()
            updateWidgets()
        }
        return true
    }

    fun setNote(symbol: String, note: String) = update(EFFECT_NONE) { cur ->
        cur.copy(notes = if (note.isBlank()) cur.notes - symbol else cur.notes + (symbol to note.trim()))
    }

    /** Turns automatic dividend reinvestment on or off for one symbol. */
    fun setDrip(symbol: String, enabled: Boolean) = update(EFFECT_NONE) { cur ->
        cur.copy(dripSymbols = if (enabled) cur.dripSymbols + symbol else cur.dripSymbols - symbol)
    }

    /**
     * Saves a full configuration; the legacy symbol/theme maps are kept in sync for downgrades.
     */
    fun setWidgetConfig(config: WidgetConfig) {
        val current = _user.value
        if (config.appWidgetId in current.widgetConfigsRaw && config.appWidgetId !in current.detachedWidgetIds) return
        update(EFFECT_WIDGETS) { it.withWidgetConfig(config) }
        when (val source = config.source) {
            is WidgetSource.Symbols -> {
                val missing = source.symbols.filter { it !in _market.value.quotes }.toSet()
                if (missing.isNotEmpty()) scope.launch { refresh(force = true, only = missing) }
            }
            is WidgetSource.Movers -> scope.launch {
                // A freshly placed movers widget may not have its list yet; load it, then the
                // quotes its rows need, without waiting for the next background refresh.
                refreshMovers()
                val missing = moverWidgetSymbols(_user.value, _market.value)
                    .filter { it !in _market.value.quotes }.toSet()
                if (missing.isNotEmpty()) refresh(force = true, only = missing)
            }
            else -> Unit
        }
    }

    /**
     * Gives a config migrated from pre-config data the kind of the widget being updated, so its
     * preset fields and look are filled in. Runs once per legacy widget; nothing is written
     * when the config already has a kind or is owned by a newer app.
     */
    fun adoptWidgetKind(id: Int, kind: WidgetKind) {
        val current = _user.value.widgetConfigs[id] ?: return
        if (current.kind != WidgetKind.LEGACY_UNKNOWN) return
        if (id in _user.value.widgetConfigsRaw) return
        update(EFFECT_NONE) { it.withResolvedWidgetKind(id, kind) }
    }

    fun removeWidgets(ids: Collection<Int>) = update(EFFECT_NONE) {
        it.copy(
            widgets = it.widgets - ids.toSet(),
            widgetThemes = it.widgetThemes - ids.toSet(),
            widgetConfigs = removeWidgetConfigs(it.widgetConfigs, ids),
            widgetConfigsRaw = it.widgetConfigsRaw - ids.toSet(),
            detachedWidgetIds = it.detachedWidgetIds - ids.toSet(),
        )
    }

    /** After a restore from backup, placed widgets come back under new ids. */
    internal fun remapWidgets(oldIds: IntArray, newIds: IntArray, kinds: Map<Int, WidgetKind>) = update(EFFECT_WIDGETS) { cur ->
        remapBackupWidgets(cur, oldIds, newIds, kinds)
    }

    fun updateSettings(transform: (Settings) -> Settings) {
        val before = settings
        val after = update(EFFECT_WIDGETS) { it.copy(settings = transform(it.settings)) }.settings
        if (before.refreshMinutes != after.refreshMinutes) platform.scheduleRefresh(after.refreshMinutes)
        if (before.autoBackup != after.autoBackup) platform.scheduleAutoBackup(after.autoBackup)
        if (before.homeCurrency != after.homeCurrency || before.indices != after.indices) {
            scope.launch { refresh(force = true) }
        }
        if (before.moversEnabled != after.moversEnabled ||
            before.moversRegion != after.moversRegion ||
            before.moversCategories != after.moversCategories
        ) {
            if (after.moversEnabled) scope.launch { refreshMovers() }
        }
    }

    fun setPortfolioBenchmark(symbol: String?) {
        update(EFFECT_NONE) { it.copy(portfolioBenchmark = symbol) }
    }

    fun setPortfolioTarget(symbol: String, percent: java.math.BigDecimal?) {
        update(EFFECT_NONE) {
            val targets = if (percent == null) it.portfolioTargets - symbol
                else it.portfolioTargets + (symbol to percent)
            it.copy(portfolioTargets = targets)
        }
    }

    /**
     * Records the outcome of an auto-backup run so Settings can show when it last ran and
     * whether it worked. [fileName] is kept only on success.
     */
    fun recordAutoBackup(succeeded: Boolean, fileName: String?, at: Long = System.currentTimeMillis()) =
        update(EFFECT_NONE) { cur ->
            cur.copy(settings = cur.settings.copy(
                autoBackupLastAt = at,
                autoBackupLastOk = succeeded,
                autoBackupLastName = if (succeeded && fileName != null) fileName else cur.settings.autoBackupLastName,
            ))
        }

    internal suspend fun updatePrivacySettings(appLockEnabled: Boolean? = null, hideAppContent: Boolean? = null): Boolean =
        withContext(ioDispatcher) {
            synchronized(this@Repository) {
                val current = _user.value
                val settings = current.settings.copy(
                    appLockEnabled = appLockEnabled ?: current.settings.appLockEnabled,
                    hideAppContent = hideAppContent ?: current.settings.hideAppContent,
                )
                val updated = current.copy(settings = settings)
                if (updated == current) return@synchronized true
                val notices = saveUserNow(updated)
                val saved = notices.none { it.kind == StorageNoticeKind.USER_SAVE_FAILED || it.kind == StorageNoticeKind.USER_UNAVAILABLE }
                if (!saved) return@synchronized false
                localPrivacyAvailable = true
                _user.value = updated
                true
            }
        }

    // ---- Network ----------------------------------------------------------------------

    /** Symbols needed for the watchlists, portfolio, enabled alerts, widgets and indices. */
    fun trackedSymbols(u: UserData = _user.value, m: MarketData = _market.value): Set<String> =
        (u.items.map { it.symbol } + u.watchlists.flatMap { it.symbols } + u.widgets.values.flatten() +
            u.widgetConfigs.values.flatMap { (it.source as? WidgetSource.Symbols)?.symbols.orEmpty() } +
            u.settings.indices + u.holdings.keys +
            // Portfolio alerts use a placeholder symbol, not a real quote.
            u.alerts.filter { it.enabled && !it.kind.isPortfolio }.map { it.symbol } +
            moverWidgetSymbols(u, m) + heatmapSectors).toSet()

    /**
     * Sector ETFs to keep tracked while the heatmap's SECTORS scope is on screen, so a full
     * refresh neither drops their quotes nor leaves the scope as empty tiles. Pass an empty set
     * when the heatmap closes.
     */
    fun setHeatmapSymbols(symbols: Set<String>) {
        heatmapSectors.clear()
        heatmapSectors.addAll(symbols)
    }

    /** Quotes a placed movers widget needs for the category it shows, once that list is cached. */
    private fun moverWidgetSymbols(u: UserData, m: MarketData): List<String> =
        moverWidgetCategories(u).flatMap { category ->
            m.movers[moversKey(u.settings.moversRegion, category)]?.items?.map { it.symbol }.orEmpty()
        }

    /** The movers categories placed widgets show, even when the home strip is off. */
    private fun moverWidgetCategories(u: UserData): List<MoverCategory> =
        u.widgetConfigs.values.mapNotNull { config ->
            (config.source as? WidgetSource.Movers)?.let { source ->
                MoverCategory.of(source.category) ?: MoverCategory.GAINERS
            }
        }.distinct()

    /** Symbols of every cached movers list: a tapped mover keeps its quote across full refreshes. */
    private fun moverQuoteSymbols(m: MarketData): Set<String> =
        m.movers.values.flatMapTo(mutableSetOf()) { snapshot -> snapshot.items.map { it.symbol } }

    /**
     * Fetches fresh quotes. A non-forced refresh is skipped when the last attempt was under a
     * minute ago, which collapses the app, widgets and WorkManager asking at the same time.
     * [only] limits the fetch to a few symbols (e.g. one just added).
     * [silent] keeps the pull-to-refresh indicator quiet for the Live screen loop.
     */
    suspend fun refresh(force: Boolean, only: Set<String>? = null, silent: Boolean = false): RefreshResult {
        // Show the spinner while this call waits for another refresh, not only once it starts.
        val showProgress = only == null && !silent
        if (showProgress) {
            refreshingCount.incrementAndGet()
            _refreshing.value = true
        }
        try {
            return refreshMutex.withLock { fetchQuotes(force, only) }
        } finally {
            if (showProgress && refreshingCount.decrementAndGet() == 0) _refreshing.value = false
        }
    }

    /**
     * A cheap refresh of the quotes on screen for the Live screen loop: exactly [symbols], no
     * FX rates and no second chart, since nothing visible needs them. It goes through the same
     * lock as [refresh] but sets no attempt timestamp, so it never moves the normal
     * [MIN_REFRESH_GAP] forward and the background chain keeps its own cadence.
     */
    suspend fun refreshVisible(symbols: Set<String>): RefreshResult {
        if (symbols.isEmpty()) return RefreshResult(0, 0, skipped = true)
        return refreshMutex.withLock { fetchVisibleQuotes(symbols) }
    }

    private suspend fun fetchVisibleQuotes(symbols: Set<String>): RefreshResult {
        val before = _market.value
        val u = _user.value
        val names = u.items.associate { it.symbol to it.name }
        val gate = Semaphore(MAX_PARALLEL)
        val fetched = coroutineScope {
            symbols.map { s ->
                async { gate.withPermit { s to provider.quote(s, names[s], before.quotes[s]) } }
            }.awaitAll()
        }
        val quotes = before.quotes.toMutableMap()
        val fresh = LinkedHashMap<String, Quote>()
        for ((symbol, result) in fetched) {
            if (result is ProviderResult.Success) {
                quotes[symbol] = result.value
                fresh[symbol] = result.value
            }
        }
        val refresh = RefreshResult.from(fetched.map { it.second })
        if (fresh.isEmpty()) return refresh
        _market.update { current ->
            current.copy(quotes = current.quotes + fresh, lastError = refresh.marketError(current.lastError, targeted = true))
        }
        scope.launch(ioDispatcher) { synchronized(saveLock) { store.saveMarket(_market.value) } }
        updateWidgets()
        checkAlerts(fresh, u)
        checkDateReminders()
        return refresh
    }

    private suspend fun fetchQuotes(force: Boolean, only: Set<String>?): RefreshResult {
        val now = System.currentTimeMillis()
        val before = _market.value
        if (only == null && !force && now - before.lastAttempt < MIN_REFRESH_GAP) {
            return RefreshResult(0, 0, skipped = true)
        }
        val u = _user.value
        val tracked = trackedSymbols(u)
        // A targeted fetch asks for exactly those symbols, even a mover or search result that
        // no list tracks; only a full refresh is limited to tracked symbols.
        val symbols = if (only == null) tracked else only
        if (symbols.isEmpty()) return RefreshResult(0, 0)

        val gate = Semaphore(MAX_PARALLEL)
        val fetched = coroutineScope {
            symbols.map { s ->
                async {
                    gate.withPermit {
                        s to provider.quote(s, u.items.firstOrNull { it.symbol == s }?.name, before.quotes[s])
                    }
                }
            }.awaitAll()
        }
        val quotes = before.quotes.toMutableMap()
        val fresh = LinkedHashMap<String, Quote>()
        for ((symbol, result) in fetched) {
            if (result is ProviderResult.Success) {
                quotes[symbol] = result.value
                fresh[symbol] = result.value
            }
        }
        val refresh = RefreshResult.from(fetched.map { it.second })

        val fx = before.fx.toMutableMap()
        val fxAt = before.fxAt.toMutableMap()
        val home = u.settings.homeCurrency
        val pairs = Portfolio.neededCurrencies(u.holdings, quotes, home)
        if (pairs.isNotEmpty() && fresh.isNotEmpty()) {
            val rates = coroutineScope {
                pairs.map { c ->
                    async { gate.withPermit { c to provider.quote(Portfolio.fxSymbol(c, home)) } }
                }.awaitAll()
            }
            for ((currency, result) in rates) {
                if (result is ProviderResult.Success && result.value.hasPrice) {
                    val key = currency + home
                    fx[key] = result.value.price
                    fxAt[key] = now
                }
            }
        }

        val keep = trackedSymbols(_user.value) + moverQuoteSymbols(_market.value) + only.orEmpty()
        val updated = MarketData(
            quotes = quotes.filterKeys { it in keep },
            fx = fx,
            fxAt = fxAt,
            lastSuccess = if (only == null && fresh.isNotEmpty()) now else before.lastSuccess,
            lastAttempt = if (only == null) now else before.lastAttempt,
            lastError = refresh.marketError(before.lastError, targeted = only != null),
            dailyCloses = before.dailyCloses,
        )
        // Keep movers that arrived while the quotes were in flight; a refresh never clears them.
        // Cached dividend events and fundamentals live for a day and must survive refreshes too.
        // Daily closes are pruned to the symbols that still have an enabled period alert, so
        // histories of deleted alerts or removed symbols do not stay in market.json forever.
        val periodSymbols = _user.value.alerts
            .filter { it.enabled && (it.kind == AlertKind.PCT_PERIOD || it.kind.isIndicator) }
            .map { it.symbol }
            .toSet()
        _market.update { current ->
            updated.copy(
                quotes = updated.quotes.mapValues { (symbol, quote) ->
                    val cached = current.quotes[symbol]
                    if (cached == null) quote else quote.copy(
                        earningsDate = cached.earningsDate,
                        dividendDate = cached.dividendDate,
                    )
                },
                movers = current.movers,
                events = current.events,
                dailyCloses = current.dailyCloses.filterKeys { it in periodSymbols },
                fundamentals = current.fundamentals,
            ).pruneSnapshots(System.currentTimeMillis())
        }
        scope.launch(ioDispatcher) { synchronized(saveLock) { store.saveMarket(_market.value) } }
        if (fresh.isNotEmpty()) {
            updateWidgets()
            checkAlerts(fresh, u)
            checkDateReminders()
        }
        return refresh
    }

    /**
     * Fetches movers lists that are missing or older than the TTL. Only the visible app calls
     * this (on open and pull-to-refresh); widgets and WorkManager never fetch movers, so the
     * strip keeps its cost tied to the user looking at it. Failures keep the last snapshot.
     * A non-forced call is skipped when the last attempt was under a minute ago, like [refresh],
     * so an offline app coming back to the foreground does not re-issue four failing requests.
     */
    suspend fun refreshMovers(force: Boolean = false) {
        val factory = moversFactory ?: return
        val u = _user.value
        val widgetCategories = moverWidgetCategories(u)
        // A movers widget keeps fetching its category even when the home strip is off.
        if (!u.settings.moversEnabled && widgetCategories.isEmpty()) return
        val region = u.settings.moversRegion
        val categories = (u.settings.moversCategories + widgetCategories).distinct()
        if (categories.isEmpty()) return
        // Never hold the quote refresh lock across movers requests: the watchlist refresh and
        // WorkManager must not queue behind a slow screener call.
        moversMutex.withLock {
            val now = System.currentTimeMillis()
            if (!force && now - moversAttemptAt < MIN_MOVERS_GAP) return
            val before = _market.value
            val todo = categories.filter { category ->
                before.movers[moversKey(region, category)]?.isFresh(now) != true
            }
            if (todo.isEmpty()) return
            moversAttemptAt = now
            val gate = Semaphore(MAX_MOVERS_PARALLEL)
            val fetched = coroutineScope {
                todo.map { category ->
                    async { category to gate.withPermit { factory(region, category).movers() } }
                }.awaitAll()
            }
            val fresh = fetched.mapNotNull { (category, result) ->
                (result as? ProviderResult.Success)?.let { moversKey(region, category) to it.value }
            }.toMap()
            if (fresh.isEmpty()) return
            // Merge into the current copy so quotes fetched meanwhile are not rolled back.
            _market.update { current -> current.copy(movers = current.movers + fresh) }
            scope.launch(ioDispatcher) { synchronized(saveLock) { store.saveMarket(_market.value) } }
            updateWidgets()
        }
    }

    /** Whether a background refresh is worth it now (smart schedule). */
    fun shouldRefreshInBackground(now: Long): Boolean {
        val u = _user.value
        val tracked = trackedSymbols(u)
        if (tracked.isEmpty()) return false
        if (!u.settings.onlyWhenOpen) return true
        return MarketHours.anyActive(tracked.mapNotNull { _market.value.quotes[it] }, now)
    }

    /**
     * A detail-chart range, fetched once and kept briefly. A one-day chart falls back to the
     * points cached with its quote when the request brings nothing (offline, or Yahoo's
     * cooldown), so today's chart never disappears just because a refresh was refused.
     */
    suspend fun range(symbol: String, range: ChartRange): RangeSeries? {
        val key = "$symbol|${range.name}"
        val oneDay = range == ChartRange.D1
        var quote = if (oneDay) _market.value.quotes[symbol] else null
        fun hasRecentQuote() = quote?.let { System.currentTimeMillis() - it.fetchedAt < rangeTtl(range) } == true
        if (oneDay && provider is YahooProvider) {
            if (!hasRecentQuote() && refreshMutex.isLocked) {
                // The refresh may have parsed the chart already and still be publishing its quotes.
                refreshMutex.withLock { quote = _market.value.quotes[symbol] }
            }
            if (hasRecentQuote()) quoteDay(symbol, range)?.let { return it }
        }
        val now = System.currentTimeMillis()
        rangeCache[key]?.let { (t, s) ->
            if (now - t < rangeTtl(range) && t >= (quote?.fetchedAt ?: 0L)) return s
        }
        var failure: ProviderError? = null
        val series = try {
            when (val result = provider.history(symbol, range)) {
                is ProviderResult.Success -> result.value
                is ProviderResult.Failure -> {
                    failure = result.error
                    null
                }
            }
        } catch (e: IOException) {
            return quoteDay(symbol, range) ?: throw e
        }
        if (series == null) {
            val cached = quoteDay(symbol, range)
            if (cached != null) return cached
            val error = failure
            if (error != null && error != ProviderError.NotFound && error != ProviderError.Unavailable) {
                throw IOException(error.message())
            }
            return null
        }
        if (oneDay) {
            val current = _market.value.quotes[symbol]
            if (current?.fetchedAt != quote?.fetchedAt || current?.dayChart != quote?.dayChart) {
                return current?.dayChart ?: series
            }
        }
        rangeCache[key] = now to series
        return series
    }

    val supportsCandleHistory: Boolean get() = provider is YahooProvider

    /** Daily closes with a local lookback for a weekend or holiday boundary. */
    suspend fun portfolioDailySeries(symbol: String, start: LocalDate, end: LocalDate): RangeSeries? {
        val yahoo = provider as? YahooProvider ?: return null
        val key = "$symbol|portfolio"
        val now = System.currentTimeMillis()
        val cached = rangeCache[key]?.takeIf { now - it.first < rangeTtl(ChartRange.M3) }?.second
        val series = cached ?: when (val result = yahoo.dailySeries(symbol)) {
            is ProviderResult.Success -> result.value.also { rangeCache[key] = now to it }
            is ProviderResult.Failure -> throw IOException(result.error.message())
        }
        val first = start.minusDays(7)
        val from = first.toEpochDay() * 86_400_000L
        val until = end.plusDays(1).toEpochDay() * 86_400_000L
        val points = series.points.filter { it.time >= from && it.time < until }
        return series.copy(
            points = points,
            bars = series.bars.filter { it.time >= from && it.time < until },
            splits = series.splits.filter { it.date >= first && it.date <= end },
            provisionalLastBarAt = series.provisionalLastBarAt.takeIf {
                points.lastOrNull()?.time == series.points.lastOrNull()?.time
            },
        )
    }

    suspend fun portfolioDailySeries(
        starts: Map<String, LocalDate>,
        end: LocalDate,
        failIfAll: Boolean = true,
    ): Map<String, RangeSeries> {
        val results = coroutineScope {
            starts.map { (symbol, start) ->
                async {
                    try {
                        Result.success(portfolioDailySeries(symbol, start, end)?.let { symbol to it })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
            }.awaitAll()
        }
        val available = results.mapNotNull { it.getOrNull() }.toMap()
        if (failIfAll && results.isNotEmpty() && results.all { it.isFailure }) {
            throw results.first().exceptionOrNull()!!
        }
        return available
    }

    /** Daily FX closes, including currencies that appear only in the historical ledger. */
    suspend fun portfolioHistoryFx(
        currencies: Collection<String>,
        home: String,
        start: LocalDate,
        end: LocalDate,
    ): Map<String, List<PricePoint>> {
        val target = Currencies.unit(home).major
        val pairs = currencies.map { Currencies.unit(it).major }.distinct()
            .filter { it.isNotBlank() && it != target }
            .associateBy { Portfolio.fxSymbol(it, target) }
        return portfolioDailySeries(pairs.keys.associateWith { start }, end, failIfAll = false).entries.associate { (symbol, series) ->
            pairs.getValue(symbol) to series.points
        }
    }

    suspend fun candles(symbol: String, size: CandleInterval, range: String): RangeSeries? {
        val yahoo = provider as? YahooProvider ?: return null
        val key = "$symbol|candle|${size.name}|$range"
        val now = System.currentTimeMillis()
        rangeCache[key]?.let { (time, series) ->
            if (now - time < 5 * 60_000L) return series
        }
        return when (val result = yahoo.candles(symbol, size, range)) {
            is ProviderResult.Success -> result.value.also { rangeCache[key] = now to it }
            is ProviderResult.Failure -> when (result.error) {
                ProviderError.NotFound, ProviderError.Unavailable -> null
                else -> throw IOException(result.error.message())
            }
        }
    }

    /** The one-day chart already cached with a quote; other ranges have no offline copy. */
    private fun quoteDay(symbol: String, range: ChartRange): RangeSeries? {
        if (range != ChartRange.D1) return null
        val q = _market.value.quotes[symbol] ?: return null
        q.dayChart?.let { return it }
        if (q.intraday.size < 2) return null
        return RangeSeries(q.intraday, q.previousClose, q.currency)
    }

    suspend fun news(
        symbol: String,
        limit: Int = 6,
        fresh: Boolean = false,
        includeRss: Boolean = true,
    ): List<NewsItem> {
        val now = System.currentTimeMillis()
        // Search-only feed lists are cached apart so a detail view still gets the RSS headlines.
        val cacheKey = if (includeRss) symbol else "$symbol|feed"
        if (!fresh) newsCache[cacheKey]?.let { (t, n) -> if (now - t < NEWS_TTL) return n.take(limit) }
        val result = provider.news(symbol, includeRss)
        val news = when (result) {
            is ProviderResult.Success -> result.value
            is ProviderResult.Failure -> throw IOException(result.error.message())
        }
        newsCache[cacheKey] = now to news
        return news.take(limit)
    }

    /**
     * The headlines already cached for [symbol], whatever their age. Unlike [news] this never
     * fetches, so the "why is it moving" card can keep showing a day's headlines after a refresh
     * failed; the ordinary news load refreshes the cache underneath it.
     */
    fun cachedNews(symbol: String): List<NewsItem> = newsCache[symbol]?.second.orEmpty()

    /**
     * News for the personal feed: one fetch per symbol, merged and deduplicated, newest first.
     * A symbol that fails does not hide the others; the result is cached for 30 minutes and
     * kept on disk only as a disposable cache so the feed opens offline. Feed fetches use the
     * cheaper single-source request and a small permit so a 12-symbol open stays well inside
     * Yahoo's rate limits and never trips the client-wide cooldown for quote refreshes.
     */
    suspend fun feedNews(symbols: List<String>, force: Boolean = false): FeedNewsResult {
        val wanted = symbols.map { it.uppercase(Locale.ROOT) }
            .filter { it.isNotBlank() }.distinct().take(NewsFeed.MAX_SYMBOLS)
        if (wanted.isEmpty()) return FeedNewsResult(emptyList())
        val key = wanted.sorted().joinToString(",")
        val now = System.currentTimeMillis()
        if (!force) {
            feedCache[key]?.let { (t, n) -> if (now - t < FEED_TTL) return FeedNewsResult(n) }
            cachedFeed()?.takeIf { it.key == key && now - it.savedAt < FEED_TTL && it.items.isNotEmpty() }?.let { cached ->
                feedCache[key] = cached.savedAt to cached.items
                return FeedNewsResult(cached.items)
            }
        }
        val permits = Semaphore(MAX_FEED_PARALLEL)
        val perSymbol = coroutineScope {
            wanted.map { symbol ->
                async(ioDispatcher) {
                    permits.withPermit {
                        val items = try {
                            news(symbol, limit = NEWS_PER_FEED_SYMBOL, fresh = force, includeRss = false)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: IOException) {
                            null
                        }
                        symbol to items
                    }
                }
            }.awaitAll()
        }
        val failedSymbols = perSymbol.filter { it.second == null }.map { it.first }
        val merged = withContext(Dispatchers.Default) {
            NewsDedupe.merge(perSymbol.flatMap { (symbol, items) -> items.orEmpty().map { it.taggedWith(symbol) } })
        }
        if (merged.isEmpty() && failedSymbols.size == wanted.size) return FeedNewsResult(emptyList(), failedSymbols)
        feedCache[key] = now to merged
        saveFeed(key, merged, now)
        return FeedNewsResult(merged, failedSymbols)
    }

    private suspend fun cachedFeed(): CachedNews? {
        val file = newsCacheFile ?: return null
        synchronized(feedDiskLock) { if (feedDiskLoaded) return feedDisk }
        val loaded = withContext(ioDispatcher) {
            try {
                if (file.isFile) NewsJson.decode(file.readText(Charsets.UTF_8)) else null
            } catch (_: IOException) {
                null
            }
        }
        synchronized(feedDiskLock) {
            feedDisk = loaded
            feedDiskLoaded = true
        }
        return loaded
    }

    private suspend fun saveFeed(key: String, items: List<NewsItem>, now: Long) {
        val file = newsCacheFile ?: return
        synchronized(feedDiskLock) {
            feedDisk = CachedNews(now, key, items)
            feedDiskLoaded = true
        }
        withContext(ioDispatcher) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            try {
                file.parentFile?.mkdirs()
                tmp.writeText(NewsJson.encode(now, key, items), Charsets.UTF_8)
                file.delete()
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: IOException) {
                // Disposable cache: the feed is already in memory and the next open refetches.
                tmp.delete()
            }
        }
    }

    /**
     * Dividends and splits for a symbol, fetched once and cached in market data for 24 hours.
     * A failed fetch returns the previous snapshot (if any) instead of dropping it. The mutex
     * makes concurrent opens share one request per symbol instead of hammering Yahoo.
     */
    suspend fun events(symbol: String): EventsSnapshot? {
        val cached = _market.value.events[symbol]
        if (cached?.isFresh(System.currentTimeMillis()) == true) return cached
        return eventsMutex.withLock {
            val now = System.currentTimeMillis()
            val current = _market.value.events[symbol]
            if (current?.isFresh(now) == true) return@withLock current
            val fetcher = eventsProvider ?: return@withLock current
            when (val result = fetcher.events(symbol)) {
                is ProviderResult.Success -> {
                    // The provider returns zero or one snapshot for a symbol; one request, one symbol.
                    val snapshot = result.value.firstOrNull() ?: return@withLock current
                    _market.update { it.copy(events = it.events + (symbol to snapshot)).pruneSnapshots(System.currentTimeMillis()) }
                    scope.launch(ioDispatcher) { synchronized(saveLock) { store.saveMarket(_market.value) } }
                    snapshot
                }
                is ProviderResult.Failure -> current
            }
        }
    }

    /** Cached fundamentals for a symbol, if its detail screen has been opened in the last day. */
    fun cachedFundamentals(symbol: String): Fundamentals? = _market.value.fundamentals[symbol]

    /**
     * Fundamentals for one symbol, fetched lazily when its detail screen opens and cached for
     * 24 h in the persisted market data. A cached copy older than the TTL is still shown while
     * one refresh is attempted; when that fails the cached copy is returned again, because an old
     * snapshot with its timestamp beats an empty screen. Nothing polls: only the caller fetches.
     */
    suspend fun fundamentals(symbol: String): ProviderResult<Fundamentals> = fundamentals(symbol, keepStale = true)

    private suspend fun fundamentals(symbol: String, keepStale: Boolean): ProviderResult<Fundamentals> {
        val source = fundamentalsProvider ?: return ProviderResult.Failure(ProviderError.Unavailable)
        val cached = cachedFundamentals(symbol)
        if (cached != null && !FundamentalsRules.isStale(cached, System.currentTimeMillis())) {
            return ProviderResult.Success(cached)
        }
        // Serialize the fetches so a recomposition or a second screen never doubles the request.
        return fundamentalsMutex.withLock {
            val current = cachedFundamentals(symbol)
            if (current != null && !FundamentalsRules.isStale(current, System.currentTimeMillis())) {
                return@withLock ProviderResult.Success(current)
            }
            val fetched = withContext(ioDispatcher) { source.fundamentals(symbol) }
            when (fetched) {
                is ProviderResult.Success -> {
                    synchronized(this) {
                        _market.update {
                            it.copy(fundamentals = it.fundamentals + (symbol to fetched.value))
                                .pruneSnapshots(System.currentTimeMillis())
                        }
                    }
                    scope.launch(ioDispatcher) { synchronized(saveLock) { store.saveMarket(_market.value) } }
                    fetched
                }
                is ProviderResult.Failure -> current?.takeIf { keepStale }?.let { ProviderResult.Success(it) } ?: fetched
            }
        }
    }

    /**
     * Curated indices first (so "S&P 500" finds ^GSPC), then Yahoo's results. Offline, the
     * curated matches still show; with none, the failure reaches the caller.
     */
    suspend fun search(query: String): List<SearchResult> {
        val local = Indices.matches(query)
        val remote = when (val result = provider.search(query)) {
            is ProviderResult.Success -> result.value
            is ProviderResult.Failure -> {
                if (local.isEmpty()) throw IOException(result.error.message())
                emptyList()
            }
        }
        return (local + remote).distinctBy { it.symbol }
    }

    /**
     * Fetches one symbol's quote to confirm it exists and to learn its name. Used when the user
     * types a symbol that is not tracked yet (e.g. a new default index). A cached, priced quote
     * for the symbol answers without a request.
     */
    suspend fun lookupQuote(symbol: String): Quote? {
        _market.value.quotes[symbol]?.takeIf { it.hasPrice }?.let { return it }
        return when (val result = provider.quote(symbol)) {
            is ProviderResult.Success -> result.value
            is ProviderResult.Failure -> null
        }
    }

    // ---- Internals --------------------------------------------------------------------

    @Synchronized
    private fun update(effects: Int, transform: (UserData) -> UserData): UserData {
        val updated = _user.updateAndGet(transform)
        saveUser()
        if (effects and EFFECT_WIDGETS != 0) updateWidgets()
        if (effects and EFFECT_SHORTCUTS != 0) scope.launch { platform.updateShortcuts(_user.value) }
        return updated
    }

    private fun saveUser() {
        scope.launch(ioDispatcher) { saveUserNow() }
    }

    /** Writes the user data now and reports any storage notices. */
    @Synchronized
    private fun saveUserNow(user: UserData? = null): List<StorageNotice> {
        val current = user ?: _user.value
        val snapshot = if (ledger?.canDeriveHoldings() == true) current else current.copy(holdings = fallbackHoldings)
        return store.saveUser(snapshot).also { it.forEach(::reportStorageNotice) }
    }

    private fun Ledger.canDeriveHoldings(): Boolean =
        !isReadOnly && (transactions.isNotEmpty() || rawRows == RawLedgerRows())

    private fun reportStorageNotice(notice: StorageNotice) {
        _storageNotices.update { notices -> if (notice in notices) notices else notices + notice }
    }

    private fun updateWidgets() {
        scope.launch { widgetMutex.withLock { platform.updateWidgets() } }
    }

    fun knownEventDates(symbol: String): Pair<LocalDate?, LocalDate?> {
        val market = _market.value
        return scheduledEventDates(market.fundamentals[symbol], market.quotes[symbol], System.currentTimeMillis())
    }

    /** Refresh only the fundamentals needed by enabled reminders, even when markets are closed. */
    internal suspend fun refreshReminderFundamentals() = reminderRefreshMutex.withLock {
        if (fundamentalsProvider == null) return@withLock
        val enabled = reminderSymbols(_user.value)
        reminderRetryAt.keys.retainAll(enabled)
        for (symbol in enabled) {
            val now = System.currentTimeMillis()
            if (now < reminderCooldownUntil) break
            if (now < (reminderRetryAt[symbol] ?: 0L) || symbol !in reminderSymbols(_user.value)) continue
            when (val result = fundamentals(symbol, keepStale = false)) {
                is ProviderResult.Success -> reminderRetryAt.remove(symbol)
                is ProviderResult.Failure -> {
                    val error = result.error
                    val delay = maxOf(
                        REMINDER_RETRY_MS, (error as? ProviderError.RateLimited)?.retryAfterMs ?: 0L,
                    )
                    val failedAt = System.currentTimeMillis()
                    val retryAt = failedAt + delay.coerceAtMost(Long.MAX_VALUE - failedAt)
                    reminderRetryAt[symbol] = retryAt
                    if (error is ProviderError.RateLimited) {
                        reminderCooldownUntil = retryAt
                        break
                    }
                }
            }
        }
    }

    private fun reminderSymbols(user: UserData): Set<String> =
        if (!user.settings.alertsEnabled) emptySet() else user.alerts.asSequence()
            .filter { it.enabled && (it.kind == AlertKind.EARNINGS || it.kind == AlertKind.DIVIDEND) }
            .map { it.symbol }.toSet()

    /**
     * Date-only reminders run even when every market is closed, so a reminder due over a
     * weekend or holiday is not delayed until the next open.
     */
    @Synchronized
    fun checkDateReminders() {
        val u = _user.value
        if (reminderSymbols(u).isEmpty()) return
        val now = System.currentTimeMillis()
        val quotes = _market.updateAndGet { it.pruneSnapshots(now) }.quotes
        val result = AlertEngine.evaluateDateReminders(u.alerts, quotes, now)
        applyEvaluation(u.alerts, result)
    }

    private suspend fun checkAlerts(fresh: Map<String, Quote>, u: UserData) {
        if (!u.settings.alertsEnabled || u.alerts.none { it.enabled }) return
        val now = System.currentTimeMillis()
        val periodSymbols = u.alerts
            .filter { it.enabled && (it.kind == AlertKind.PCT_PERIOD || it.kind.isIndicator) }
            .map { it.symbol }
            .distinct()
        // Indicators (SMA 200, MACD warm-up) need about a year of daily bars, not three months.
        val longSymbols = u.alerts.filter { it.enabled && it.kind.isIndicator }.map { it.symbol }.toSet()
        ensureDailyCloses(periodSymbols, longSymbols)
        // Evaluate every kind that needs no extra request first, so a volume-spike fundamentals
        // lookup cannot delay price, period and reminder alerts.
        val independent = AlertEngine.evaluate(
            u.alerts.filter { it.kind != AlertKind.EARNINGS && it.kind != AlertKind.DIVIDEND && it.kind != AlertKind.VOLUME_SPIKE },
            fresh,
            _market.value.dailyCloses,
            now,
            u.settings.refreshMinutes,
        )
        applyEvaluation(u.alerts, independent)

        // A volume-spike alert needs the average volume, which only the fundamentals cache
        // carries; fetch it for the symbols that have one (cached for a day by fundamentals()).
        val volumeSymbols = u.alerts
            .filter { it.enabled && it.kind == AlertKind.VOLUME_SPIKE && it.symbol in fresh }
            .map { it.symbol }
            .distinct()
        if (volumeSymbols.isNotEmpty()) {
            ensureAverageVolumes(volumeSymbols)
            // Merge the average straight from the cached fundamentals: a Live refresh replaces the
            // cached quote, and a still-fresh fundamentals entry returns without touching it.
            val quotes = fresh.mapValues { (symbol, quote) ->
                val average = cachedFundamentals(symbol)?.stats?.averageVolume3m ?: quote.averageVolume
                if (average != null && average > 0L) quote.copy(averageVolume = average) else quote
            }
            val volume = AlertEngine.evaluate(
                u.alerts.filter { it.kind == AlertKind.VOLUME_SPIKE },
                quotes,
                _market.value.dailyCloses,
                now,
                u.settings.refreshMinutes,
            )
            applyEvaluation(u.alerts, volume)
        }
        checkPortfolioAlerts(now)
    }

    /** Fetches and caches the fundamentals that carry each symbol's average volume. */
    private suspend fun ensureAverageVolumes(symbols: List<String>) {
        if (symbols.isEmpty() || fundamentalsProvider == null) return
        for (symbol in symbols) fundamentals(symbol)
    }

    /**
     * Evaluates the whole-portfolio alerts against the totals in the home currency, using the
     * cached quotes and FX rates the refresh just updated. A missing price or rate leaves the
     * total unknown, and an unknown total never fires. Re-reads the user so the price pass that
     * just ran has already committed its own state.
     */
    private fun checkPortfolioAlerts(now: Long) {
        val u = _user.value
        if (!u.settings.alertsEnabled) return
        if (u.alerts.none { it.enabled && it.kind.isPortfolio }) return
        val market = _market.value
        val home = u.settings.homeCurrency
        // An empty, readable ledger is a confirmed value of zero; an unreadable one is unknown.
        val knownEmpty = u.holdings.isEmpty() && ledger?.canDeriveHoldings() == true
        // Only value the portfolio from fresh inputs: a quote or rate left over from a failed
        // request must not fire an alert or move the crossing state.
        val inputsFresh = u.holdings.isNotEmpty() && u.holdings.keys.all { symbol ->
            val q = market.quotes[symbol]
            q != null && AlertEngine.hasFreshTrade(q, now, u.settings.refreshMinutes) &&
                Portfolio.rate(market.fx, Currencies.unit(q.currency).major, home) != null
        }
        val summary = Portfolio.summarize(u.holdings, market.quotes, market.fx, home)
        val value: Double? = when {
            knownEmpty -> 0.0
            !inputsFresh || summary == null || !summary.complete -> null
            else -> summary.value
        }
        val changePercent = when {
            value == null -> null
            knownEmpty -> 0.0
            else -> summary?.dayChangePercent
        }
        // The session of the freshest quote keys the daily move, so a refresh after midnight with
        // unchanged quotes is still the same trading day.
        val newest = u.holdings.keys.mapNotNull { market.quotes[it] }
            .filter { it.marketTime > 0L }
            .maxByOrNull { it.marketTime }
        val result = AlertEngine.evaluatePortfolio(
            u.alerts,
            value,
            changePercent,
            home,
            now,
            sessionDay = newest?.let { AlertEngine.localDay(it) },
        )
        // Value crossings use the portfolio's own `armed` flag; the daily move is deduplicated
        // by session, so the same evaluation commitment path applies as for price alerts.
        applyEvaluation(u.alerts, result)
    }

    /** Persists re-arm and once-a-day state even when nothing fired, then notifies each hit. */
    @Synchronized
    private fun applyEvaluation(evaluated: List<PriceAlert>, result: AlertEvaluation) {
        while (true) {
            val current = _user.value
            if (!current.settings.alertsEnabled) return
            val committed = commitAlertEvaluation(current.alerts, evaluated, result)
            if (committed.updated == current.alerts) return
            if (_user.compareAndSet(current, current.copy(alerts = committed.updated))) {
                // The disabled state and the cooldown must reach disk before the notification:
                // otherwise process death right after notifying could let the same alert fire
                // again. A user save failure suppresses the notifications, and the privacy mask
                // keeps balances hidden in the notification text.
                if (saveUserNow().none { it.kind == StorageNoticeKind.USER_SAVE_FAILED }) {
                    val redact = current.settings.privacyMask
                    committed.hits.forEach { platform.notifyAlert(it, redact) }
                }
                return
            }
        }
    }

    /**
     * Loads daily closes for period-move alerts from the provider, at most every
     * [DAILY_CLOSES_TTL], and keeps them in market.json so a restart can still evaluate them.
     */
    private suspend fun ensureDailyCloses(symbols: List<String>, long: Set<String> = emptySet()) {
        if (symbols.isEmpty()) return
        val now = System.currentTimeMillis()
        val cached = _market.value.dailyCloses
        // Retry at once when the cache has no history (e.g. pruned while the alert was off), or
        // when an indicator alert needs the one-year series and only the short one was fetched.
        val todo = symbols.filter {
            now - (dailyClosesAt[it] ?: 0L) >= DAILY_CLOSES_TTL || it !in cached ||
                (it in long && it !in dailyClosesLong)
        }
        if (todo.isEmpty()) return
        val gate = Semaphore(MAX_PARALLEL)
        val fetched = coroutineScope {
            todo.map { symbol -> async { symbol to gate.withPermit { provider.history(symbol, if (symbol in long) ChartRange.Y1 else ChartRange.M3) } } }.awaitAll()
        }
        val closes = LinkedHashMap<String, List<PricePoint>>()
        for ((symbol, result) in fetched) {
            // Only a success counts as attempted; a failure must retry sooner than the TTL.
            if (result is ProviderResult.Success) {
                closes[symbol] = result.value.points
                dailyClosesAt[symbol] = now
                if (symbol in long) dailyClosesLong += symbol else dailyClosesLong -= symbol
            }
        }
        if (closes.isEmpty()) return
        _market.update { current -> current.copy(dailyCloses = current.dailyCloses + closes) }
        scope.launch(ioDispatcher) { synchronized(saveLock) { store.saveMarket(_market.value) } }
    }

    private fun rangeTtl(range: ChartRange): Long = when (range) {
        ChartRange.D1, ChartRange.W1, ChartRange.M1 -> 5 * 60_000L
        else -> 60 * 60_000L
    }

    private fun deviceCurrency(): String {
        val code = runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrNull()
        return if (code != null && code in Currencies.HOME_CHOICES) code else "USD"
    }

    private companion object {
        const val EFFECT_NONE = 0
        const val EFFECT_WIDGETS = 1
        const val EFFECT_SHORTCUTS = 2
        const val MIN_REFRESH_GAP = 60_000L
        const val MIN_MOVERS_GAP = 60_000L
        const val MAX_PARALLEL = 6
        const val REMINDER_RETRY_MS = 15 * 60_000L
        const val MAX_MOVERS_PARALLEL = 2
        const val NEWS_TTL = 15 * 60_000L
        const val FEED_TTL = 30 * 60_000L
        // A feed open runs on top of any refresh, so it gets a small slice of the parallel budget.
        const val MAX_FEED_PARALLEL = 3
        const val NEWS_PER_FEED_SYMBOL = 12
        const val DAILY_CLOSES_TTL = 6 * 60 * 60_000L
    }
}
