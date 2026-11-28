package io.github.sebytzr16.stockwidget.ui

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.SearchResult
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.SortMode
import io.github.sebytzr16.stockwidget.core.StorageNoticeKind
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.ledger.HoldingInput
import io.github.sebytzr16.stockwidget.data.HoldingSaveResult
import io.github.sebytzr16.stockwidget.data.RemovedStock
import io.github.sebytzr16.stockwidget.repository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

sealed interface ChartLoad {
    data object Loading : ChartLoad
    data class Ready(val series: RangeSeries) : ChartLoad
    data object Empty : ChartLoad
    data object Failed : ChartLoad
}

sealed interface NewsLoad {
    data object Loading : NewsLoad
    data class Ready(val items: List<NewsItem>) : NewsLoad
    data object Failed : NewsLoad
}

data class SearchUi(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<SearchResult> = emptyList(),
    val failed: Boolean = false,
)

sealed interface UiMessage {
    data class Removed(val stock: RemovedStock) : UiMessage
    data class Text(@param:StringRes val res: Int, val arg: String? = null) : UiMessage
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = app.repository

    val user: StateFlow<UserData> = repo.user

    private val ticker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }

    val home: StateFlow<HomeUi> = combine(repo.user, repo.market, repo.refreshing, ticker) { u, m, refreshing, now ->
        Ui.home(app, u, m, refreshing, now)
    }.flowOn(Dispatchers.Default).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        Ui.home(app, repo.user.value, repo.market.value, false, System.currentTimeMillis()),
    )

    // ---- Detail -------------------------------------------------------------------------

    private val selected = MutableStateFlow<String?>(null)
    private val _range = MutableStateFlow(ChartRange.D1)
    val range: StateFlow<ChartRange> = _range.asStateFlow()

    fun select(symbol: String) {
        if (selected.value != symbol) {
            selected.value = symbol
            _range.value = ChartRange.D1
        }
        // Movers and other untracked symbols have no cached quote yet; fetch this one directly.
        if (repo.market.value.quotes[symbol] == null) {
            viewModelScope.launch { repo.refresh(force = false, only = setOf(symbol)) }
        }
    }

    fun setRange(range: ChartRange) {
        _range.value = range
    }

    val detail: StateFlow<DetailUi?> = combine(selected, repo.user, repo.market, ticker) { s, u, m, now ->
        s?.let { Ui.detail(app, it, u, m, now) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val chart: StateFlow<ChartLoad> = combine(selected, _range, repo.market) { s, r, m ->
        Triple(s, r, s?.let { m.quotes[it]?.fetchedAt })
    }.distinctUntilChanged().transformLatest { (s, r, _) ->
        if (s == null) {
            emit(ChartLoad.Empty)
            return@transformLatest
        }
        if (r != ChartRange.D1) emit(ChartLoad.Loading)
        val series = try {
            repo.range(s, r)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(ChartLoad.Failed)
            return@transformLatest
        }
        emit(if (series == null) ChartLoad.Empty else ChartLoad.Ready(series))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChartLoad.Loading)

    val news: StateFlow<NewsLoad> = selected.filterNotNull().transformLatest { s ->
        emit(NewsLoad.Loading)
        emit(
            try {
                NewsLoad.Ready(repo.news(s))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NewsLoad.Failed
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NewsLoad.Loading)

    // ---- Search -------------------------------------------------------------------------

    val query = MutableStateFlow("")
    private var lastResults: List<SearchResult> = emptyList()

    val search: StateFlow<SearchUi> = query.debounce(250).map { it.trim() }.distinctUntilChanged().transformLatest { q ->
        if (q.isEmpty()) {
            lastResults = emptyList()
            emit(SearchUi())
            return@transformLatest
        }
        emit(SearchUi(q, loading = true, results = lastResults))
        emit(
            try {
                SearchUi(q, results = repo.search(q).also { lastResults = it })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SearchUi(q, failed = true)
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUi())

    // ---- Messages -----------------------------------------------------------------------

    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages: Flow<UiMessage> = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            var shown = 0
            repo.storageNotices.collect { notices ->
                for (notice in notices.drop(shown)) {
                    val resource = when (notice.kind) {
                        StorageNoticeKind.USER_RECOVERED -> R.string.msg_user_recovered
                        StorageNoticeKind.USER_UNAVAILABLE -> R.string.msg_user_unavailable
                        StorageNoticeKind.USER_SAVE_FAILED -> R.string.msg_user_save_failed
                        StorageNoticeKind.LEDGER_RECOVERED_FROM_BACKUP -> R.string.msg_ledger_recovered_from_backup
                        StorageNoticeKind.LEDGER_RECOVERED -> R.string.msg_ledger_recovered
                        StorageNoticeKind.LEDGER_UNAVAILABLE -> R.string.msg_ledger_unavailable
                        StorageNoticeKind.LEDGER_FUTURE_VERSION -> R.string.msg_ledger_read_only
                        StorageNoticeKind.LEDGER_ROWS_PRESERVED -> R.string.msg_ledger_rows_preserved
                    }
                    _messages.send(UiMessage.Text(resource, notice.detail))
                }
                shown = notices.size
            }
        }
    }

    // ---- Actions ------------------------------------------------------------------------

    fun refresh() {
        viewModelScope.launch {
            val r = repo.refresh(force = true)
            r.failureMessage()?.let { _messages.send(UiMessage.Text(R.string.msg_refresh_failed, it)) }
            repo.refreshMovers(force = true)
        }
    }

    fun onForeground() {
        viewModelScope.launch {
            repo.refresh(force = false)
            repo.refreshMovers()
        }
    }

    fun isTracked(symbol: String): Boolean = repo.isTracked(symbol)

    fun add(result: SearchResult) {
        if (!repo.add(result.symbol, result.name)) return
        _messages.trySend(UiMessage.Text(R.string.msg_added, displaySymbol(result.symbol)))
    }

    fun remove(symbol: String) {
        repo.remove(symbol)?.let { _messages.trySend(UiMessage.Removed(it)) }
    }

    fun undo(removed: RemovedStock) = repo.restore(removed)

    fun togglePin(symbol: String) {
        repo.togglePin(symbol)
    }

    fun reorder(symbols: List<String>) {
        repo.reorder(symbols)
    }

    // ---- Named lists --------------------------------------------------------------------

    fun setActiveWatchlist(id: String) = repo.setActiveWatchlist(id)

    fun createWatchlist(name: String) {
        repo.createWatchlist(name)
    }

    fun renameWatchlist(id: String, name: String) = repo.renameWatchlist(id, name)

    fun deleteWatchlist(id: String) = repo.deleteWatchlist(id)

    fun setSort(mode: SortMode) = repo.updateSettings { it.copy(sort = mode) }

    fun setHolding(symbol: String, holding: HoldingInput?) {
        viewModelScope.launch(Dispatchers.IO) {
            val resource = when (repo.setHolding(symbol, holding)) {
                HoldingSaveResult.SAVED -> return@launch
                HoldingSaveResult.LEDGER_UNAVAILABLE -> R.string.msg_ledger_unavailable
                HoldingSaveResult.LEDGER_READ_ONLY -> R.string.msg_ledger_read_only
                HoldingSaveResult.CURRENCY_MISMATCH -> R.string.msg_holding_currency_mismatch
                HoldingSaveResult.INVALID_VALUES -> R.string.msg_holding_invalid
                HoldingSaveResult.WRITE_FAILED -> R.string.msg_holding_save_failed
            }
            _messages.send(UiMessage.Text(resource))
        }
    }

    fun addAlert(symbol: String, kind: AlertKind, value: Double) {
        repo.addAlert(symbol, kind, value)
        _messages.trySend(UiMessage.Text(R.string.msg_alert_created, displaySymbol(symbol)))
    }

    fun setAlertEnabled(id: Long, enabled: Boolean) {
        repo.setAlertEnabled(id, enabled)
    }

    fun deleteAlert(id: Long) {
        repo.deleteAlert(id)
    }

    fun setNote(symbol: String, note: String) {
        repo.setNote(symbol, note)
    }

    fun updateSettings(transform: (Settings) -> Settings) = repo.updateSettings(transform)

    fun message(@StringRes res: Int, arg: String? = null) {
        _messages.trySend(UiMessage.Text(res, arg))
    }
}
