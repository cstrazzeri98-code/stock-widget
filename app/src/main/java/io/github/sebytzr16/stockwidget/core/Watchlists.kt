package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource

/*
 * Named watchlists (spec 02, "Middle: personal watchlist").
 *
 * A list only holds ordered symbol references: per-symbol data (name, pin, note) stays in
 * [UserData.items], so one stock can be in several lists without duplicating anything. The
 * functions here are pure, so migrations and the multi-list rules are covered by JVM tests.
 */

/** Id of the list every install starts with; it can be renamed but never deleted. */
const val DEFAULT_WATCHLIST_ID = "default"

/** Resource-free name of [DEFAULT_WATCHLIST_ID]; the UI shows a localized name for this id. */
const val DEFAULT_WATCHLIST_NAME = "Watchlist"

/** A named, ordered list of symbols; see the note above about where per-symbol data lives. */
data class Watchlist(val id: String, val name: String, val symbols: List<String>)

/** The list with [id], if it exists. */
fun UserData.watchlist(id: String): Watchlist? = watchlists.firstOrNull { it.id == id }

/** The active list, falling back to the first one when the saved id is unknown. */
fun UserData.activeWatchlist(): Watchlist =
    watchlist(activeWatchlistId) ?: watchlists.firstOrNull() ?: defaultWatchlist(items)

/** The active list's stocks in list order, without duplicates. */
fun UserData.activeWatchItems(): List<WatchItem> {
    val bySymbol = items.associateBy { it.symbol }
    return activeWatchlist().symbols.mapNotNull { bySymbol[it] }.distinctBy { it.symbol }
}

/** The single list a file without "watchlists" (1.1.2 and earlier) migrates to. */
fun defaultWatchlist(items: List<WatchItem>): Watchlist =
    Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, items.map { it.symbol }.distinct())

/**
 * Adds a bare watch item for every symbol a list references but [items] does not, so a file
 * whose lists and items disagree keeps showing the stock instead of silently losing it.
 */
fun itemsWithListedSymbols(items: List<WatchItem>, watchlists: List<Watchlist>): List<WatchItem> {
    val known = items.map { it.symbol }.toSet()
    val missing = watchlists.flatMap { it.symbols }.distinct().filterNot { it in known }
    return if (missing.isEmpty()) items else items + missing.map { WatchItem(it, it) }
}

/**
 * Makes decoded lists usable: blank ids are dropped, duplicate ids keep the first entry and names
 * fall back to the id. A file without any usable list gets the legacy default list built from
 * [items], and [activeId] falls back to the first list. References without a watch item are kept
 * (the decoder synthesizes the missing item) so no stock silently leaves a list.
 */
fun normalizeWatchlists(
    decoded: List<Watchlist>?,
    items: List<WatchItem>,
    activeId: String?,
): Pair<List<Watchlist>, String> {
    val cleaned = decoded.orEmpty().mapNotNull { list ->
        val id = list.id.trim()
        if (id.isEmpty()) return@mapNotNull null
        val name = list.name.trim().ifEmpty { if (id == DEFAULT_WATCHLIST_ID) DEFAULT_WATCHLIST_NAME else id }
        Watchlist(id, name, list.symbols.map { it.trim() }.filter { it.isNotEmpty() }.distinct())
    }.distinctBy { it.id }
    val lists = cleaned.ifEmpty { listOf(defaultWatchlist(items)) }
    val active = activeId?.trim()?.takeIf { id -> lists.any { it.id == id } } ?: lists.first().id
    return lists to active
}

/** Makes [id] the active list; an unknown id changes nothing. */
fun UserData.withActiveWatchlist(id: String): UserData =
    if (watchlists.any { it.id == id }) copy(activeWatchlistId = id) else this

/** Adds an empty list and makes it active; a blank or duplicate [id] changes nothing. */
fun UserData.withWatchlistCreated(id: String, name: String): UserData {
    val cleanId = id.trim()
    if (cleanId.isEmpty() || watchlists.any { it.id == cleanId }) return this
    val label = name.trim().ifEmpty { DEFAULT_WATCHLIST_NAME }
    return copy(watchlists = watchlists + Watchlist(cleanId, label, emptyList()), activeWatchlistId = cleanId)
}

/** Renames a list; a blank name or an unknown id changes nothing. */
fun UserData.withWatchlistRenamed(id: String, name: String): UserData {
    val label = name.trim()
    if (label.isEmpty() || watchlists.none { it.id == id }) return this
    return copy(watchlists = watchlists.map { if (it.id == id) it.copy(name = label) else it })
}

/**
 * Deletes a list. The default list cannot be deleted, and the last remaining list is kept so
 * the app always has one. Stocks that no other list references leave the watchlist, but their
 * holdings, ledger, alerts and notes stay: only the list membership goes away.
 */
fun UserData.withWatchlistDeleted(id: String): UserData {
    if (id == DEFAULT_WATCHLIST_ID) return this
    val remaining = watchlists.filterNot { it.id == id }
    if (remaining.isEmpty() || remaining.size == watchlists.size) return this
    val referenced = remaining.flatMap { it.symbols }.toSet()
    return copy(
        items = items.filter { it.symbol in referenced },
        watchlists = remaining,
        activeWatchlistId = if (remaining.any { it.id == activeWatchlistId }) activeWatchlistId else remaining.first().id,
    )
}

/** Reorders the lists; ids that are not listed keep their relative order after the others. */
fun UserData.withWatchlistsReordered(ids: List<String>): UserData {
    val byId = watchlists.associateBy { it.id }
    val ordered = (ids.mapNotNull { byId[it] } + watchlists).distinctBy { it.id }
    return if (ordered == watchlists) this else copy(watchlists = ordered)
}

/** Adds [symbol] to [listId] (and its watch item when it is new), keeping the list's order. */
fun UserData.withSymbolInWatchlist(listId: String, symbol: String, name: String): UserData {
    val clean = symbol.trim()
    if (clean.isEmpty() || watchlists.none { it.id == listId }) return this
    return copy(
        items = if (items.any { it.symbol == clean }) items else items + WatchItem(clean, name.trim().ifEmpty { clean }),
        watchlists = watchlists.map { list ->
            if (list.id == listId && clean !in list.symbols) list.copy(symbols = list.symbols + clean) else list
        },
    )
}

/**
 * Sets the order of one list from [symbols]; references the list does not hold are ignored and
 * the ones [symbols] omits keep their old order after the listed ones.
 */
fun UserData.withWatchlistOrder(listId: String, symbols: List<String>): UserData {
    val list = watchlists.firstOrNull { it.id == listId } ?: return this
    val known = list.symbols.toSet()
    val ordered = symbols.filter { it in known }.distinct() + list.symbols.filter { it !in symbols }
    if (ordered == list.symbols) return this
    return copy(watchlists = watchlists.map { if (it.id == listId) it.copy(symbols = ordered) else it })
}

/** The first free "list-N" id; stable, so a rename never changes a list's id. */
fun UserData.nextWatchlistId(): String {
    val used = watchlists.map { it.id }.toSet()
    var n = 1
    while ("list-$n" in used) n++
    return "list-$n"
}

/**
 * The symbols a widget shows. A watchlist widget uses its own list; an id from a deleted or
 * newer list falls back to "default", then to the first list, then to the legacy item order.
 */
fun resolveWidgetSymbols(user: UserData, config: WidgetConfig): List<String> = when (val source = config.source) {
    is WidgetSource.Symbols -> source.symbols
    is WidgetSource.Watchlist ->
        (user.watchlist(source.id) ?: user.watchlist(DEFAULT_WATCHLIST_ID) ?: user.watchlists.firstOrNull())
            ?.symbols ?: user.items.map { it.symbol }
    else -> emptyList()
}

/**
 * Orders [listed] the way the app shows a watchlist: pinned stocks first, then the sort chosen
 * in settings. In every sort mode pinned stocks stay above the others.
 */
fun UserData.orderedWatchItems(market: MarketData, listed: List<WatchItem>): List<WatchItem> {
    val home = settings.homeCurrency
    val ordered = listed.filter { it.pinned } + listed.filterNot { it.pinned }
    return when (settings.sort) {
        SortMode.CUSTOM -> ordered
        SortMode.NAME -> ordered.sortedBy { displaySymbol(it.symbol) }
        SortMode.CHANGE -> ordered.sortedByDescending { market.quotes[it.symbol]?.changePercent ?: Double.NEGATIVE_INFINITY }
        SortMode.PRICE -> ordered.sortedByDescending { market.priceInHome(it.symbol, home) }
        SortMode.VALUE -> ordered.sortedByDescending { item ->
            val q = market.quotes[item.symbol]
            val h = holdings[item.symbol]
            if (q == null || !q.hasPrice || h == null) -1.0 else {
                val p = Portfolio.position(h, q)
                (p.value ?: 0.0) * (Portfolio.rate(market.fx, p.currency, home) ?: 0.0)
            }
        }
    }.let { list -> list.filter { it.pinned } + list.filterNot { it.pinned } }
}

private fun MarketData.priceInHome(symbol: String, home: String): Double {
    val q = quotes[symbol]?.takeIf { it.hasPrice } ?: return -1.0
    val unit = Currencies.unit(q.currency)
    return q.price * unit.factor * (Portfolio.rate(fx, unit.major, home) ?: 1.0)
}
