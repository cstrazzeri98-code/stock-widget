package io.github.sebytzr16.stockwidget.data

import android.content.Context
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.AlertRules
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.MarketHours
import io.github.sebytzr16.stockwidget.core.MoverCategory
import io.github.sebytzr16.stockwidget.core.MoverRegion
import io.github.sebytzr16.stockwidget.core.MoversSnapshot
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.SearchResult
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.StorageNotice
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.activeWatchlist
import io.github.sebytzr16.stockwidget.core.isFresh
import io.github.sebytzr16.stockwidget.core.ledger.HoldingCurrencyMismatch
import io.github.sebytzr16.stockwidget.core.ledger.HoldingInput
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.RawLedgerRows
import io.github.sebytzr16.stockwidget.core.ledger.adjustPosition
import io.github.sebytzr16.stockwidget.core.ledger.displayHoldings
import io.github.sebytzr16.stockwidget.core.moversKey
import io.github.sebytzr16.stockwidget.core.nextWatchlistId
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.MoversProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import io.github.sebytzr16.stockwidget.core.provider.YahooMovers
import io.github.sebytzr16.stockwidget.core.provider.YahooProvider
import io.github.sebytzr16.stockwidget.core.watchlist
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetKind
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource
import io.github.sebytzr16.stockwidget.core.widget.remapWidgetConfigs
import io.github.sebytzr16.stockwidget.core.widget.removeWidgetConfigs
import io.github.sebytzr16.stockwidget.core.widget.withResolvedWidgetKind
import io.github.sebytzr16.stockwidget.core.widget.withWidgetConfig
import io.github.sebytzr16.stockwidget.core.withActiveWatchlist
import io.github.sebytzr16.stockwidget.core.withSymbolInWatchlist
import io.github.sebytzr16.stockwidget.core.withWatchlistCreated
import io.github.sebytzr16.stockwidget.core.withWatchlistDeleted
import io.github.sebytzr16.stockwidget.core.withWatchlistOrder
import io.github.sebytzr16.stockwidget.core.withWatchlistRenamed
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
import java.io.File
import java.io.IOException
import java.util.Currency
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class HoldingSaveResult { SAVED, LEDGER_UNAVAILABLE, LEDGER_READ_ONLY, CURRENCY_MISMATCH, INVALID_VALUES, WRITE_FAILED }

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
) {

    constructor(context: Context, provider: MarketDataProvider = YahooProvider()) : this(
        FileStore(File(context.applicationContext.filesDir, "data")),
        provider,
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
        AndroidRepositoryEffects(context.applicationContext),
    )
    private val saveLock = Any()
    private val refreshMutex = Mutex()
    private val moversMutex = Mutex()
    private val widgetMutex = Mutex()

    private val _market = MutableStateFlow(store.loadMarket())
    private val userLoad = store.loadUserState()
    private val ledgerLoad = store.loadLedger(_market.value)
    @Volatile private var ledger = ledgerLoad.ledger
    private val _user = MutableStateFlow(userLoad.user.copy(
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

    private val rangeCache = ConcurrentHashMap<String, Pair<Long, RangeSeries>>()
    private val newsCache = ConcurrentHashMap<String, Pair<Long, List<NewsItem>>>()

    /** Last time a movers fetch was started; throttles foreground retries while offline. */
    private var moversAttemptAt = 0L

    init {
        if (settings.homeCurrency.isBlank()) {
            val home = deviceCurrency()
            _user.updateAndGet { it.copy(settings = it.settings.copy(homeCurrency = home)) }
        }
        if (_user.value != userLoad.user || userLoad.notice != null) saveUser()
    }

    // ---- Watchlist & user data ---------------------------------------------------------

    fun isTracked(symbol: String): Boolean = _user.value.items.any { it.symbol == symbol }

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

    fun addAlert(symbol: String, kind: AlertKind, value: Double) = update(EFFECT_NONE) { cur ->
        val id = (cur.alerts.maxOfOrNull { it.id } ?: 0L) + 1L
        cur.copy(alerts = cur.alerts + PriceAlert(id, symbol, kind, value))
    }

    fun setAlertEnabled(id: Long, enabled: Boolean) = update(EFFECT_NONE) { cur ->
        cur.copy(alerts = cur.alerts.map { if (it.id == id) it.copy(enabled = enabled, lastFiredDay = null) else it })
    }

    fun deleteAlert(id: Long) = update(EFFECT_NONE) { cur -> cur.copy(alerts = cur.alerts.filterNot { it.id == id }) }

    fun setNote(symbol: String, note: String) = update(EFFECT_NONE) { cur ->
        cur.copy(notes = if (note.isBlank()) cur.notes - symbol else cur.notes + (symbol to note.trim()))
    }

    /**
     * Saves a full configuration; the legacy symbol/theme maps are kept in sync for downgrades.
     */
    fun setWidgetConfig(config: WidgetConfig) {
        if (config.appWidgetId in _user.value.widgetConfigsRaw) return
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
        )
    }

    /** After a restore from backup, placed widgets come back under new ids. */
    fun remapWidgets(oldIds: IntArray, newIds: IntArray) = update(EFFECT_WIDGETS) { cur ->
        val moved = oldIds.indices.mapNotNull { i -> cur.widgets[oldIds[i]]?.let { symbols -> newIds.getOrNull(i)?.to(symbols) } }
        val themes = oldIds.indices.mapNotNull { i -> cur.widgetThemes[oldIds[i]]?.let { t -> newIds.getOrNull(i)?.to(t) } }
        val raw = oldIds.indices.mapNotNull { i -> cur.widgetConfigsRaw[oldIds[i]]?.let { r -> newIds.getOrNull(i)?.to(r) } }
        cur.copy(
            widgets = cur.widgets - oldIds.toSet() + moved,
            widgetThemes = cur.widgetThemes - oldIds.toSet() + themes,
            widgetConfigs = remapWidgetConfigs(cur.widgetConfigs, oldIds, newIds),
            widgetConfigsRaw = cur.widgetConfigsRaw - oldIds.toSet() + raw,
        )
    }

    fun updateSettings(transform: (Settings) -> Settings) {
        val before = settings
        val after = update(EFFECT_WIDGETS) { it.copy(settings = transform(it.settings)) }.settings
        if (before.refreshMinutes != after.refreshMinutes) platform.scheduleRefresh(after.refreshMinutes)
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

    // ---- Network ----------------------------------------------------------------------

    /** Symbols needed for the watchlists, portfolio, enabled alerts, widgets and indices. */
    fun trackedSymbols(u: UserData = _user.value, m: MarketData = _market.value): Set<String> =
        (u.items.map { it.symbol } + u.watchlists.flatMap { it.symbols } + u.widgets.values.flatten() +
            u.widgetConfigs.values.flatMap { (it.source as? WidgetSource.Symbols)?.symbols.orEmpty() } +
            u.settings.indices + u.holdings.keys + u.alerts.filter { it.enabled }.map { it.symbol } +
            moverWidgetSymbols(u, m)).toSet()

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
     */
    suspend fun refresh(force: Boolean, only: Set<String>? = null): RefreshResult {
        // Show the spinner while this call waits for another refresh, not only once it starts.
        val showProgress = only == null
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
                    fx[currency + home] = result.value.price
                }
            }
        }

        val keep = trackedSymbols(_user.value) + moverQuoteSymbols(_market.value) + only.orEmpty()
        val updated = MarketData(
            quotes = quotes.filterKeys { it in keep },
            fx = fx,
            lastSuccess = if (only == null && fresh.isNotEmpty()) now else before.lastSuccess,
            lastAttempt = if (only == null) now else before.lastAttempt,
            lastError = refresh.marketError(before.lastError, targeted = only != null),
        )
        // Keep movers that arrived while the quotes were in flight; a refresh never clears them.
        _market.update { current -> updated.copy(movers = current.movers) }
        scope.launch(ioDispatcher) { synchronized(saveLock) { store.saveMarket(_market.value) } }
        if (fresh.isNotEmpty()) {
            updateWidgets()
            checkAlerts(fresh)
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

    /** A detail-chart range; 1D comes straight from the cache, others are fetched and kept briefly. */
    suspend fun range(symbol: String, range: ChartRange): RangeSeries? {
        if (range == ChartRange.D1) {
            val q = _market.value.quotes[symbol] ?: return null
            if (q.intraday.size < 2) return null
            return RangeSeries(q.intraday, q.previousClose)
        }
        val key = "$symbol|${range.name}"
        val now = System.currentTimeMillis()
        rangeCache[key]?.let { (t, s) -> if (now - t < rangeTtl(range)) return s }
        val series = when (val result = provider.history(symbol, range)) {
            is ProviderResult.Success -> result.value
            is ProviderResult.Failure -> when (result.error) {
                ProviderError.NotFound, ProviderError.Unavailable -> return null
                else -> throw IOException(result.error.message())
            }
        }
        rangeCache[key] = now to series
        return series
    }

    suspend fun news(symbol: String): List<NewsItem> {
        val now = System.currentTimeMillis()
        newsCache[symbol]?.let { (t, n) -> if (now - t < NEWS_TTL) return n }
        val result = provider.news(symbol)
        val news = when (result) {
            is ProviderResult.Success -> result.value.take(6)
            is ProviderResult.Failure -> throw IOException(result.error.message())
        }
        newsCache[symbol] = now to news
        return news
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

    // ---- Internals --------------------------------------------------------------------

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

    private fun saveUserNow() = synchronized(saveLock) {
        val current = _user.value
        val snapshot = if (ledger?.canDeriveHoldings() == true) current else current.copy(holdings = userLoad.user.holdings)
        store.saveUser(snapshot).forEach(::reportStorageNotice)
    }

    private fun Ledger.canDeriveHoldings(): Boolean =
        !isReadOnly && (transactions.isNotEmpty() || rawRows == RawLedgerRows())

    private fun reportStorageNotice(notice: StorageNotice) {
        _storageNotices.update { notices -> if (notice in notices) notices else notices + notice }
    }

    private fun updateWidgets() {
        scope.launch { widgetMutex.withLock { platform.updateWidgets() } }
    }

    private fun checkAlerts(fresh: Map<String, Quote>) {
        val u = _user.value
        if (!u.settings.alertsEnabled || u.alerts.none { it.enabled }) return
        val (hits, _) = AlertRules.evaluate(u.alerts, fresh)
        if (hits.isEmpty()) return
        val fired = hits.associateBy { it.alert.id }
        update(EFFECT_NONE) { cur ->
            cur.copy(alerts = cur.alerts.map { a ->
                val hit = fired[a.id] ?: return@map a
                if (a.kind == AlertKind.MOVE) a.copy(lastFiredDay = AlertRules.localDay(hit.quote)) else a.copy(enabled = false)
            })
        }
        hits.forEach(platform::notifyAlert)
    }

    private fun rangeTtl(range: ChartRange): Long = when (range) {
        ChartRange.W1, ChartRange.M1 -> 5 * 60_000L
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
        const val MAX_MOVERS_PARALLEL = 2
        const val NEWS_TTL = 15 * 60_000L
    }
}
