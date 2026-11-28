package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.DEFAULT_WATCHLIST_ID
import io.github.sebytzr16.stockwidget.core.DEFAULT_WATCHLIST_NAME
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.Watchlist
import io.github.sebytzr16.stockwidget.core.activeWatchlist
import io.github.sebytzr16.stockwidget.core.watchlist

/**
 * The watchlist entry and its note, captured for Undo. [lists] are the lists the symbol was in
 * and [positions] its index inside each of them, so Undo puts it back exactly where it was.
 */
data class RemovedStock(
    val item: WatchItem,
    val index: Int,
    val note: String?,
    val lists: List<String> = emptyList(),
    val positions: Map<String, Int> = emptyMap(),
)

/**
 * Removes [symbol] from [listId] only. The watch item (and its note) goes away only when no
 * list references the symbol any more; holdings, the ledger and alerts are never touched.
 */
internal fun UserData.removeWatchItem(symbol: String, listId: String): Pair<UserData, RemovedStock>? {
    val list = watchlist(listId) ?: return null
    if (symbol !in list.symbols) return null
    val index = items.indexOfFirst { it.symbol == symbol }
    val item = items.getOrNull(index) ?: WatchItem(symbol, symbol)
    val lists = watchlists.filter { symbol in it.symbols }
    val positions = lists.associate { it.id to it.symbols.indexOf(symbol) }
    val remaining = watchlists.map { if (it.id == listId) it.copy(symbols = it.symbols - symbol) else it }
    val removed = RemovedStock(item, index.coerceAtLeast(0), notes[symbol], lists.map { it.id }, positions)
    return if (remaining.any { symbol in it.symbols }) {
        copy(watchlists = remaining) to removed
    } else {
        copy(items = items.filterNot { it.symbol == symbol }, notes = notes - symbol, watchlists = remaining) to removed
    }
}

internal fun UserData.restoreWatchItem(removed: RemovedStock): UserData {
    val symbol = removed.item.symbol
    val restored = if (items.any { it.symbol == symbol }) this else copy(
        items = items.toMutableList().apply { add(removed.index.coerceIn(0, size), removed.item) },
        notes = if (removed.note != null) notes + (symbol to removed.note) else notes,
    )
    if (restored.watchlists.isEmpty()) {
        return restored.copy(
            watchlists = listOf(Watchlist(DEFAULT_WATCHLIST_ID, DEFAULT_WATCHLIST_NAME, listOf(symbol))),
            activeWatchlistId = DEFAULT_WATCHLIST_ID,
        )
    }
    val lists = removed.lists.ifEmpty { listOf(restored.activeWatchlist().id) }
    return restored.copy(watchlists = restored.watchlists.map { list ->
        if (list.id !in lists || symbol in list.symbols) return@map list
        val at = (removed.positions[list.id] ?: list.symbols.size).coerceIn(0, list.symbols.size)
        list.copy(symbols = list.symbols.toMutableList().apply { add(at, symbol) })
    })
}
