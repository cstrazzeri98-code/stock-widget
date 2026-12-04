package io.github.sebytzr16.stockwidget.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.annotation.StringRes
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.DataStatus
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.IndexTickerSpeed
import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.MarketHours
import io.github.sebytzr16.stockwidget.core.MarketPhase
import io.github.sebytzr16.stockwidget.core.MoverCategory
import io.github.sebytzr16.stockwidget.core.MoverRegion
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.Privacy
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.SortMode
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchColumn
import io.github.sebytzr16.stockwidget.core.WatchColumns
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.WatchSecondary
import io.github.sebytzr16.stockwidget.core.activeWatchItems
import io.github.sebytzr16.stockwidget.core.activeWatchlist
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.moversFor
import io.github.sebytzr16.stockwidget.core.moversKey
import io.github.sebytzr16.stockwidget.core.orderedWatchItems
import io.github.sebytzr16.stockwidget.core.alerts.AlertEngine
import io.github.sebytzr16.stockwidget.core.quoteDataStatus
import io.github.sebytzr16.stockwidget.core.resolveWidgetSymbols
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig

data class StockRow(
    val symbol: String,
    val display: String,
    val name: String,
    val source: String,
    val pinned: Boolean,
    val hasPrice: Boolean,
    val price: String,
    val change: String,
    val up: Boolean,
    /** The secondary metric under the price, chosen in settings; null before a quote arrives. */
    val secondary: WatchSecondary? = null,
    val extLabel: String?,
    val extChange: String?,
    val extUp: Boolean,
    val holding: String?,
    val positionWarning: String?,
    val spark: List<Double>,
)

/** A row in edit mode: no prices, so a refresh never disturbs a drag in progress. */
data class EditItem(val symbol: String, val display: String, val name: String, val pinned: Boolean)

data class IndexChip(
    val symbol: String,
    val name: String,
    val value: String,
    val change: String,
    val up: Boolean,
    /** False while the quote is missing: the card shows dashes and a neutral background. */
    val hasPrice: Boolean = true,
    val spark: List<Double> = emptyList(),
    val holidayHint: Boolean = false,
)

/** One item in the home-screen movers strip. [up] is null when Yahoo reported no change. */
data class MoverItemUi(
    val symbol: String,
    val display: String,
    val change: String,
    val price: String?,
    val up: Boolean?,
)

/** One movers list ready to show: its label, fetch time and items. */
data class MoversUi(
    val key: String,
    val categoryLabel: String,
    val universeLabel: String,
    val updated: String?,
    val items: List<MoverItemUi>,
)

data class PortfolioUi(
    val currency: String,
    val total: String,
    /** Today's change as an amount, e.g. "+$151.06"; the percent has its own line. */
    val day: String,
    /** Today's percent on its own, so the card can put it on a line of its own. */
    val dayPercent: String,
    val dayUp: Boolean,
    /** All-time gain as an amount, e.g. "+$1,204.10". */
    val gain: String,
    /** All-time percent on its own, next to [gain]. */
    val gainPercent: String,
    val gainUp: Boolean,
    val series: List<Double>,
    val partial: Boolean,
    val warning: String?,
    /** Open positions counted in the totals. */
    val holdings: Int = 0,
)

data class HomeUi(
    val rows: List<StockRow> = emptyList(),
    /** The list in its saved order (pinned first), for edit mode. */
    val editRows: List<EditItem> = emptyList(),
    val indices: List<IndexChip> = emptyList(),
    val indexTickerEnabled: Boolean = false,
    val indexTickerSpeed: IndexTickerSpeed = IndexTickerSpeed.SLOW,
    val portfolio: PortfolioUi? = null,
    val portfolioWarning: String? = null,
    val status: String? = null,
    val statusPhase: MarketPhase? = null,
    val updated: String? = null,
    val lastError: String? = null,
    val refreshing: Boolean = false,
    val sort: SortMode = SortMode.CUSTOM,
    /** Movers lists for the enabled categories, in the user's order; empty when disabled. */
    val movers: List<MoversUi> = emptyList(),
    val moversEnabled: Boolean = false,
    val privacyMask: Boolean = false,
)

data class PositionUi(
    val holding: String,
    val avgCost: String,
    val value: String,
    val day: String,
    val dayUp: Boolean,
    val total: String,
    val totalUp: Boolean,
)

/** Which quote figure a key-stat row shows, so the merged card can drop what fundamentals repeats. */
enum class StatKind {
    OPEN, PREVIOUS_CLOSE, DAY_HIGH, DAY_LOW, DAY_CHANGE, DAY_SWING,
    YEAR_HIGH, YEAR_LOW, FROM_HIGH, FROM_LOW,
    VOLUME, VALUE_TRADED, TRADING_HOURS, LAST_TRADE,
    EXCHANGE, CURRENCY, ASSET_TYPE,
}

/** One key-stat row; [up] colors the value as a gain or loss when set. */
data class StatUi(val label: String, val value: String, val kind: StatKind, val up: Boolean? = null)

/** A titled group of key stats, e.g. "Today" or "52 weeks". */
data class StatGroup(val title: String, val rows: List<StatUi>)

/** The detail screen's fundamentals: fetched when the screen opens, cached for a day. */
sealed interface FundamentalsLoad {
    data object Loading : FundamentalsLoad
    data class Ready(val fundamentals: Fundamentals) : FundamentalsLoad
    data object Unavailable : FundamentalsLoad
}

data class AlertUi(
    /** The stored alert, so the edit sheet can be pre-filled and save the same id. */
    val alert: PriceAlert,
    val id: Long,
    val title: String,
    val subtitle: String,
    val enabled: Boolean,
    /** False when a price crossing already fired and has not re-armed yet. */
    val armed: Boolean = true,
    /** When the alert last fired, formatted for display; null when it never fired. */
    val firedAt: String? = null,
    /** True when the price is missing or stale, so the alert is skipped for now. */
    val waiting: Boolean = false,
)

data class DetailUi(
    val symbol: String,
    val display: String,
    val subtitle: String,
    val inList: Boolean,
    val pinned: Boolean,
    val quote: Quote?,
    val ext: String?,
    val extUp: Boolean,
    val status: String?,
    val statusPhase: MarketPhase?,
    val dataStatus: DataStatus,
    val stats: List<StatGroup>,
    val canHold: Boolean,
    val holding: Holding?,
    val position: PositionUi?,
    val positionWarning: String?,
    val unitLabel: String,
    val alerts: List<AlertUi>,
    val note: String,
    /** Where the quote comes from and its exchange, e.g. "Yahoo · NASDAQ". */
    val source: String,
    /** True when the exchange only models weekends, so the status may be shown as open on holidays. */
    val holidayHint: Boolean = false,
)

/** Builds display models from the repository's state. Pure formatting; no I/O. */
object Ui {

    private fun positionWarning(context: Context, holdings: Collection<Holding>): String? = buildList {
        if (holdings.any { it.containsEstimates }) add(context.getString(R.string.position_estimated))
        if (holdings.any { it.hasInconsistency }) add(context.getString(R.string.position_needs_review))
    }.joinToString(" · ").ifEmpty { null }

    /** The active list in the order the user chose to sort it, pinned stocks first. */
    fun sorted(u: UserData, m: MarketData): List<WatchItem> = u.orderedWatchItems(m, u.activeWatchItems())

    /**
     * The rows a list widget shows: the symbols of its own list (not the active one), in the
     * app's sort order. A symbol without a watch item still gets a row.
     */
    fun widgetItems(u: UserData, m: MarketData, config: WidgetConfig): List<WatchItem> {
        val bySymbol = u.items.associateBy { it.symbol }
        val listed = resolveWidgetSymbols(u, config).distinct().map { bySymbol[it] ?: WatchItem(it, it) }
        return u.orderedWatchItems(m, listed)
    }

    fun home(context: Context, u: UserData, m: MarketData, refreshing: Boolean, now: Long): HomeUi {
        val settings = u.settings
        val listed = u.activeWatchItems()
        val rows = sorted(u, m).map {
            row(context, it, m.quotes[it.symbol], u.holdings[it.symbol], settings.extendedHours, settings.privacyMask, now, settings.watchColumn, m.fundamentals[it.symbol])
        }
        val editRows = (listed.filter { it.pinned } + listed.filterNot { it.pinned })
            .map { EditItem(it.symbol, displaySymbol(it.symbol), it.name, it.pinned) }
        // One chip per chosen index, even before its quote arrives: dropping it would make the
        // row appear or disappear and shift the whole list.
        val indices = settings.indices.distinct().map { s ->
            val q = m.quotes[s]?.takeIf { it.hasPrice }
            IndexChip(
                symbol = s,
                name = Indices.short(s) ?: q?.name ?: displaySymbol(s),
                value = q?.let { Fmt.number(it.price, Fmt.priceDecimals(it.price, it.priceHint)) } ?: Fmt.UNAVAILABLE,
                change = Fmt.percent(q?.changePercent),
                up = q?.isUp ?: true,
                hasPrice = q != null,
                spark = q?.intraday?.map { it.price }.orEmpty(),
                holidayHint = q != null && !q.isCrypto && !q.isCurrency && !MarketHours.holidaysCovered(q),
            )
        }
        val summary = Portfolio.summarize(u.holdings, m.quotes, m.fx, settings.homeCurrency)
        val portfolioWarning = positionWarning(context, u.holdings.values)
        val mask = settings.privacyMask
        val portfolio = summary?.let {
            PortfolioUi(
                currency = it.currency,
                total = Privacy.money(it.value, it.currency, enabled = mask),
                day = Privacy.masked(mask, Fmt.money(it.dayChange, it.currency, signed = true)),
                dayPercent = Privacy.percent(it.dayChangePercent, enabled = mask),
                dayUp = it.dayChange?.let { change -> change >= 0.0 } ?: true,
                gain = Privacy.masked(mask, Fmt.money(it.gain, it.currency, signed = true)),
                gainPercent = Privacy.percent(it.gainPercent, enabled = mask),
                gainUp = it.gain >= 0.0,
                series = it.series,
                partial = !it.complete,
                warning = portfolioWarning,
                // Count the positions that made it into the summary, so the figure matches the
                // totals that exclude unpriced holdings.
                holdings = it.countedHoldingCount,
            )
        }
        val primary = primaryQuote(u.items, m)
        val status = primary?.let { MarketHours.status(it, now) }
        val movers = if (settings.moversEnabled) {
            moversFor(m.movers, settings.moversRegion, settings.moversCategories).map { snap ->
                MoversUi(
                    key = moversKey(snap.region, snap.category),
                    categoryLabel = context.getString(moverCategoryLabel(snap.category)),
                    universeLabel = context.getString(moverRegionLabel(snap.region)),
                    updated = if (snap.fetchedAt > 0L) time(context, snap.fetchedAt) else null,
                    items = snap.items.map { mover ->
                        MoverItemUi(
                            symbol = mover.symbol,
                            display = displaySymbol(mover.symbol),
                            change = Fmt.percent(mover.changePct),
                            price = mover.price?.let { Fmt.number(it, Fmt.priceDecimals(it)) },
                            up = mover.changePct?.let { it >= 0.0 },
                        )
                    },
                )
            }
        } else {
            emptyList()
        }
        return HomeUi(
            rows = rows,
            editRows = editRows,
            indices = indices,
            indexTickerEnabled = settings.indexTickerEnabled,
            indexTickerSpeed = settings.indexTickerSpeed,
            portfolio = portfolio,
            portfolioWarning = portfolioWarning,
            status = primary?.let { q -> status?.let { statusText(context, q, it.phase, it.until, now, withExchange = true) } },
            statusPhase = status?.phase,
            updated = if (m.lastSuccess > 0L) time(context, m.lastSuccess) else null,
            lastError = m.lastError,
            refreshing = refreshing,
            sort = settings.sort,
            movers = movers,
            moversEnabled = settings.moversEnabled,
            privacyMask = mask,
        )
    }

    fun detail(context: Context, symbol: String, u: UserData, m: MarketData, now: Long): DetailUi {
        val item = u.items.firstOrNull { it.symbol == symbol }
        val q = m.quotes[symbol]?.takeIf { it.hasPrice }
        val status = q?.let { MarketHours.status(it, now) }
        val holding = u.holdings[symbol]
        val mask = u.settings.privacyMask
        val position = if (q != null && holding != null && holding.shares > 0.0) {
            val p = Portfolio.position(holding, q)
            PositionUi(
                holding = Privacy.masked(mask, quantity(context, q, holding.shares)),
                avgCost = Privacy.masked(mask, Fmt.price(holding.costInQuoteUnits(q.currency).toDouble(), q.currency, q.priceHint)),
                value = Privacy.money(p.value, p.currency, enabled = mask),
                // The stock's own percentage stays visible; only the money part is private.
                day = Fmt.amountAndPercent(Privacy.money(p.dayChange, p.currency, signed = true, enabled = mask), q.changePercent),
                dayUp = q.isUp,
                total = Privacy.masked(mask, Fmt.amountAndPercent(Fmt.money(p.gain, p.currency, signed = true), p.gainPercent)),
                totalUp = p.gain?.let { it >= 0.0 } ?: true,
            )
        } else null
        val ext = q?.let { ext(context, it, now, u.settings.extendedHours, detailed = true) }
        val name = item?.name ?: q?.name ?: Indices.POPULAR.firstOrNull { it.symbol == symbol }?.name ?: displaySymbol(symbol)
        val dataStatus = quoteDataStatus(q, now, u.settings.refreshMinutes)
        return DetailUi(
            symbol = symbol,
            display = displaySymbol(symbol),
            subtitle = listOfNotNull(
                name,
                q?.currency?.takeIf { it.isNotBlank() }?.let { if (it == "GBp") "GBX" else it },
            ).joinToString(" · "),
            inList = u.activeWatchlist().symbols.contains(symbol),
            pinned = item?.pinned == true,
            quote = q,
            ext = ext?.first,
            extUp = ext?.second ?: true,
            status = if (q != null && status != null) statusText(context, q, status.phase, status.until, now, withExchange = false) else null,
            statusPhase = status?.phase,
            dataStatus = dataStatus,
            stats = stats(context, q),
            canHold = !(q?.isIndex ?: Indices.isCatalogIndex(symbol)) && q?.isCurrency != true,
            holding = holding,
            position = position,
            positionWarning = positionWarning(context, listOfNotNull(holding)),
            unitLabel = q?.let { unitName(context, it, 2.0) } ?: context.getString(R.string.unit_shares),
            alerts = u.alerts.filter { it.symbol == symbol }.map { a ->
                val firedAt = if (a.lastFiredAt > 0L) time(context, a.lastFiredAt) else null
                // Reminders are date-based: the engine evaluates them even when the price is
                // stale, so they must not claim to be waiting for a fresh price.
                val reminder = a.kind == AlertKind.EARNINGS || a.kind == AlertKind.DIVIDEND
                // A volume spike needs both today's volume and the average; without either it
                // cannot be evaluated, so it is waiting rather than armed.
                val volumeMissing = a.kind == AlertKind.VOLUME_SPIKE &&
                    q != null && (q.volume == null || q.averageVolume == null)
                val waiting = a.enabled && !reminder &&
                    (q == null || volumeMissing || !AlertEngine.hasFreshTrade(q, now, u.settings.refreshMinutes))
                val ladder = a.kind == AlertKind.LADDER
                val daily = !ladder && a.kind != AlertKind.ABOVE && a.kind != AlertKind.BELOW
                AlertUi(
                    alert = a,
                    id = a.id,
                    title = alertTitle(context, q, a),
                    subtitle = when {
                        !a.enabled -> context.getString(R.string.alert_off)
                        waiting -> context.getString(R.string.alert_waiting)
                        a.fireOnce && firedAt != null -> context.getString(R.string.alert_fired_once, firedAt)
                        !a.armed && firedAt != null -> context.getString(R.string.alert_fired_rearm, firedAt)
                        !a.armed -> context.getString(R.string.alert_fired_rearm_short)
                        firedAt != null && daily -> context.getString(R.string.alert_fired_daily, firedAt)
                        firedAt != null -> context.getString(R.string.alert_fired, firedAt)
                        daily -> context.getString(R.string.alert_armed_daily)
                        ladder -> context.getString(R.string.alert_armed_ladder)
                        else -> context.getString(R.string.alert_armed_crossing)
                    },
                    enabled = a.enabled,
                    armed = a.armed,
                    firedAt = firedAt,
                    waiting = waiting,
                )
            },
            note = u.notes[symbol].orEmpty(),
            source = sourceLabel(context, q),
            holidayHint = q != null && !q.isCrypto && !q.isCurrency && !MarketHours.holidaysCovered(q),
        )
    }

    /**
     * The line under a symbol's ticker: the data source and the exchange, e.g. "Yahoo · NASDAQ".
     * Before a quote arrives only the source is known, so the line stays "Yahoo".
     */
    private fun sourceLabel(context: Context, q: Quote?): String {
        val exchange = q?.exchange?.takeIf { it.isNotBlank() }
        return if (exchange == null) context.getString(R.string.data_source_yahoo)
        else context.getString(R.string.data_source_yahoo_exchange, exchange)
    }

    /** The list label for an alert kind, with its price or percentage when relevant. */
    private fun alertTitle(context: Context, q: Quote?, a: PriceAlert): String = when (a.kind) {
        AlertKind.ABOVE -> context.getString(R.string.alert_above, price(q, a.value))
        AlertKind.BELOW -> context.getString(R.string.alert_below, price(q, a.value))
        AlertKind.MOVE -> context.getString(R.string.alert_move, Fmt.number(a.value, if (a.value % 1.0 == 0.0) 0 else 1))
        AlertKind.PCT_PERIOD -> context.getString(R.string.alert_period, Fmt.number(a.value, 1), a.periodDays)
        AlertKind.HIGH_52W -> context.getString(R.string.alert_high)
        AlertKind.LOW_52W -> context.getString(R.string.alert_low)
        AlertKind.EARNINGS -> context.getString(R.string.alert_earnings, a.periodDays)
        AlertKind.DIVIDEND -> context.getString(R.string.alert_dividend, a.periodDays)
        AlertKind.LADDER -> context.getString(
            R.string.alert_ladder,
            price(q, a.ladderFrom ?: 0.0),
            price(q, a.ladderTo ?: 0.0),
            price(q, a.ladderStep ?: 0.0),
        )
        AlertKind.VOLUME_SPIKE -> context.getString(R.string.alert_volume_spike, Fmt.number(a.value, 1))
        AlertKind.RSI_ABOVE -> context.getString(R.string.alert_rsi_above, Fmt.number(a.value, 0))
        AlertKind.RSI_BELOW -> context.getString(R.string.alert_rsi_below, Fmt.number(a.value, 0))
        AlertKind.MACD_BULLISH -> context.getString(R.string.alert_macd_bullish)
        AlertKind.MACD_BEARISH -> context.getString(R.string.alert_macd_bearish)
        AlertKind.SMA_ABOVE -> context.getString(R.string.alert_sma_above, a.value.toInt())
        AlertKind.SMA_BELOW -> context.getString(R.string.alert_sma_below, a.value.toInt())
        AlertKind.PORTFOLIO_ABOVE -> context.getString(R.string.alert_portfolio_above, Fmt.money(a.value, q?.currency.orEmpty()))
        AlertKind.PORTFOLIO_BELOW -> context.getString(R.string.alert_portfolio_below, Fmt.money(a.value, q?.currency.orEmpty()))
        AlertKind.PORTFOLIO_MOVE -> context.getString(R.string.alert_portfolio_move, Fmt.number(a.value, 1))
    }

    /** "10 shares", "0.05 BTC". */
    fun quantity(context: Context, q: Quote, shares: Double): String = Fmt.quantity(shares) + " " + unitName(context, q, shares)

    private fun unitName(context: Context, q: Quote, amount: Double): String = when {
        q.isCrypto -> q.symbol.substringBefore('-')
        amount == 1.0 -> context.getString(R.string.unit_share)
        else -> context.getString(R.string.unit_shares)
    }

    private fun row(
        context: Context,
        item: WatchItem,
        q: Quote?,
        holding: Holding?,
        extHours: Boolean,
        privacyMask: Boolean,
        now: Long,
        column: WatchColumn,
        fundamentals: Fundamentals?,
    ): StockRow {
        val has = q != null && q.hasPrice
        val ext = if (has && extHours) ext(context, q!!, now, true, detailed = false) else null
        return StockRow(
            symbol = item.symbol,
            display = displaySymbol(item.symbol),
            name = item.name,
            source = sourceLabel(context, q),
            pinned = item.pinned,
            hasPrice = has,
            price = if (has) Fmt.price(q!!.price, q.currency, q.priceHint) else Fmt.UNAVAILABLE,
            change = if (has) Fmt.quoteChange(q!!) else Fmt.UNAVAILABLE,
            up = q?.isUp ?: true,
            secondary = if (has) WatchColumns.secondary(column, q, fundamentals)?.let { sec ->
                // The day change is self-explanatory; the other columns carry a short label.
                if (column == WatchColumn.DAY_CHANGE) sec
                else sec.copy(text = context.getString(watchColumnLabel(column)) + " " + sec.text)
            } else null,
            extLabel = ext?.let { context.getString(if (isPre(q!!)) R.string.pre_market else R.string.after_hours) },
            extChange = ext?.first,
            extUp = ext?.second ?: true,
            holding = if (has && holding != null && holding.shares > 0.0) {
                val p = Portfolio.position(holding, q!!)
                Privacy.quantity(holding.shares, privacyMask) + " " + unitName(context, q, holding.shares) +
                    " · " + Privacy.money(p.value, p.currency, enabled = privacyMask)
            } else null,
            positionWarning = positionWarning(context, listOfNotNull(holding)),
            spark = q?.intraday?.map { it.price }.orEmpty(),
        )
    }

    /**
     * The pre-market or after-hours move, while one is relevant: the latest extended-hours
     * price is newer than the regular one and the regular session isn't trading.
     */
    private fun ext(context: Context, q: Quote, now: Long, enabled: Boolean, detailed: Boolean): Pair<String, Boolean>? {
        val price = q.extPrice ?: return null
        if (!enabled || q.extTime <= q.marketTime || now - q.extTime > 16 * 3_600_000L) return null
        if (MarketHours.status(q, now).phase == MarketPhase.OPEN) return null
        val delta = price - q.price
        val pct = delta / q.price * 100.0
        val text = if (detailed) {
            context.getString(
                if (isPre(q)) R.string.ext_pre_detail else R.string.ext_after_detail,
                Fmt.price(price, q.currency, q.priceHint),
                Fmt.signedPrice(delta, q.currency, Fmt.priceDecimals(q.price, q.priceHint)) + " (" + Fmt.percent(pct) + ")",
            )
        } else Fmt.percent(pct)
        return text to (delta >= 0.0)
    }

    private fun isPre(q: Quote): Boolean = q.regular != null && q.extTime < q.regular.start

    fun statusText(context: Context, q: Quote, phase: MarketPhase, until: Long?, now: Long, withExchange: Boolean): String {
        val where = if (withExchange) q.exchange.ifBlank { context.getString(R.string.market) } else context.getString(R.string.market)
        return when (phase) {
            MarketPhase.ALWAYS -> context.getString(R.string.status_always)
            MarketPhase.OPEN -> context.getString(R.string.status_open, where, duration(context, (until ?: now) - now))
            MarketPhase.PRE -> context.getString(R.string.status_pre, where, duration(context, (until ?: now) - now))
            MarketPhase.POST -> context.getString(R.string.status_post, where)
            MarketPhase.CLOSED -> if (until == null) context.getString(R.string.status_closed, where)
            else if (until - now < 12 * 3_600_000L) context.getString(R.string.status_closed_in, where, duration(context, until - now))
            else context.getString(
                R.string.status_closed_at, where,
                DateUtils.formatDateTime(context, until, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_TIME),
            )
        }
    }

    private fun duration(context: Context, ms: Long): String {
        val minutes = (ms / 60_000L).coerceAtLeast(1L)
        val h = minutes / 60
        val m = minutes % 60
        return if (h > 0) context.getString(R.string.duration_hm, h, m) else context.getString(R.string.duration_m, m)
    }

    private fun time(context: Context, t: Long): String {
        val flags = if (DateUtils.isToday(t)) DateUtils.FORMAT_SHOW_TIME
        else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME
        return DateUtils.formatDateTime(context, t, flags)
    }

    /** The first stock-market listing in the list: whose open/closed status the header shows. */
    private fun primaryQuote(items: List<WatchItem>, m: MarketData): Quote? {
        val quotes = items.mapNotNull { m.quotes[it.symbol] }.filter { it.regular != null }
        return quotes.firstOrNull { !it.isCrypto && !it.isCurrency } ?: quotes.firstOrNull()
    }

    /**
     * Key stats in four groups: today's prices, the 52-week extremes and how far the price
     * sits from them, trading activity, and facts about the listing. Optional facts are left
     * out when unknown, and so is a group left empty.
     */
    private fun stats(context: Context, q: Quote?): List<StatGroup> {
        fun stat(kind: StatKind, label: Int, value: String, up: Boolean? = null) =
            StatUi(context.getString(label), value, kind, up)
        val today = mutableListOf(
            stat(StatKind.OPEN, R.string.open, priceOrDash(q, q?.open)),
            stat(StatKind.PREVIOUS_CLOSE, R.string.previous_close, priceOrDash(q, q?.previousClose)),
            stat(StatKind.DAY_HIGH, R.string.day_high, priceOrDash(q, q?.dayHigh)),
            stat(StatKind.DAY_LOW, R.string.day_low, priceOrDash(q, q?.dayLow)),
        )
        val year = mutableListOf(
            stat(StatKind.YEAR_HIGH, R.string.stat_high, priceOrDash(q, q?.yearHigh)),
            stat(StatKind.YEAR_LOW, R.string.stat_low, priceOrDash(q, q?.yearLow)),
        )
        val trading = mutableListOf<StatUi>()
        val listing = mutableListOf<StatUi>()
        if (q != null) {
            today += stat(StatKind.DAY_CHANGE, R.string.day_change, Fmt.quoteChange(q), q.change?.let { q.isUp })
            if (q.dayLow != null && q.dayLow > 0.0 && q.dayHigh != null && q.dayHigh >= q.dayLow) {
                today += stat(StatKind.DAY_SWING, R.string.day_swing, Fmt.percent((q.dayHigh - q.dayLow) / q.dayLow * 100.0, signed = false))
            }
            if (q.yearHigh != null && q.yearHigh > 0.0) year += stat(StatKind.FROM_HIGH, R.string.stat_from_high, Fmt.percent((q.price - q.yearHigh) / q.yearHigh * 100.0), q.price >= q.yearHigh)
            if (q.yearLow != null && q.yearLow > 0.0) year += stat(StatKind.FROM_LOW, R.string.stat_from_low, Fmt.percent((q.price - q.yearLow) / q.yearLow * 100.0), q.price >= q.yearLow)
            trading += stat(StatKind.VOLUME, R.string.volume, Fmt.compact(q.volume))
            val unit = Currencies.unit(q.currency)
            // Crypto volume is already quoted in money, so only listings get a value traded.
            if (unit.major.isNotBlank() && !q.isCrypto) {
                // Price × volume is an approximation of the turnover, so it is always marked.
                val traded = Fmt.available(q.volume) {
                    val amount = Fmt.compact((q.price * it * unit.factor).toLong())
                    Currencies.symbol(unit.major)?.let { it + amount } ?: "$amount ${unit.major}"
                }
                trading += stat(
                    StatKind.VALUE_TRADED,
                    R.string.value_traded,
                    Fmt.approximate(context.getString(R.string.value_approximate_marker), traded),
                )
            }
            q.regular?.takeIf { it.end > it.start && it.end - it.start < 86_400_000L }?.let {
                trading += stat(StatKind.TRADING_HOURS, R.string.trading_hours, DateUtils.formatDateRange(context, it.start, it.end, DateUtils.FORMAT_SHOW_TIME))
            }
            if (q.marketTime > 0L) trading += stat(StatKind.LAST_TRADE, R.string.last_trade, time(context, q.marketTime))
            listing += stat(StatKind.EXCHANGE, R.string.exchange, q.exchange.ifBlank { Fmt.UNAVAILABLE })
            if (q.currency.isNotBlank()) listing += stat(StatKind.CURRENCY, R.string.currency, Currencies.unit(q.currency).major)
            typeLabel(q.type)?.let { listing += stat(StatKind.ASSET_TYPE, R.string.asset_type, context.getString(it)) }
        }
        return listOf(
            StatGroup(context.getString(R.string.stats_today), today),
            StatGroup(context.getString(R.string.stats_year), year),
            StatGroup(context.getString(R.string.stats_trading), trading),
            StatGroup(context.getString(R.string.stats_listing), listing),
        ).filter { it.rows.isNotEmpty() }
    }

    /**
     * The quote's key-stat groups with the rows the fundamentals card already shows dropped,
     * so the merged card never lists volume or the 52-week extremes twice. The Today group
     * always stays first.
     */
    fun keyStats(groups: List<StatGroup>, stats: Fundamentals.Stats?): List<StatGroup> {
        val covered = buildSet {
            if (stats?.volume != null) add(StatKind.VOLUME)
            if (stats?.week52High != null || stats?.week52Low != null) {
                add(StatKind.YEAR_HIGH)
                add(StatKind.YEAR_LOW)
            }
        }
        if (covered.isEmpty()) return groups
        return groups.mapNotNull { group ->
            val rows = group.rows.filterNot { it.kind in covered }
            group.copy(rows = rows).takeIf { rows.isNotEmpty() }
        }
    }

    private fun typeLabel(type: String): Int? = when (type) {
        "EQUITY" -> R.string.type_stock
        "ETF" -> R.string.type_etf
        "INDEX" -> R.string.type_index
        "CRYPTOCURRENCY" -> R.string.type_crypto
        "CURRENCY" -> R.string.type_currency
        "FUTURE" -> R.string.type_future
        "MUTUALFUND" -> R.string.type_fund
        else -> null
    }

    private fun priceOrDash(q: Quote?, value: Double?): String =
        Fmt.price(value, q?.currency.orEmpty(), q?.priceHint ?: -1)

    private fun price(q: Quote?, value: Double): String =
        if (q == null) Fmt.number(value, 2) else Fmt.price(value, q.currency, q.priceHint)

    /** A short label prefix for a non-default watch column, so the metric reads unambiguously. */
    @StringRes
    private fun watchColumnLabel(column: WatchColumn): Int = when (column) {
        WatchColumn.DAY_CHANGE -> R.string.watch_column_day_change
        WatchColumn.MARKET_CAP -> R.string.watch_column_market_cap
        WatchColumn.PE -> R.string.watch_column_pe
        WatchColumn.DIVIDEND_YIELD -> R.string.watch_column_yield
        WatchColumn.VOLUME -> R.string.watch_column_volume
        WatchColumn.RANGE_52W -> R.string.watch_column_range
    }

    private fun moverCategoryLabel(category: MoverCategory): Int = when (category) {
        MoverCategory.TRENDING -> R.string.movers_trending
        MoverCategory.GAINERS -> R.string.movers_gainers
        MoverCategory.LOSERS -> R.string.movers_losers
        MoverCategory.MOST_ACTIVE -> R.string.movers_most_active
    }

    private fun moverRegionLabel(region: MoverRegion): Int = when (region) {
        MoverRegion.US -> R.string.movers_universe_us
    }
}
