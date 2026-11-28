package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem

/** The watchlist entry and its note, captured for Undo. */
data class RemovedStock(val item: WatchItem, val index: Int, val note: String?)

internal fun UserData.removeWatchItem(symbol: String): Pair<UserData, RemovedStock>? {
    val index = items.indexOfFirst { it.symbol == symbol }
    if (index < 0) return null
    val removed = RemovedStock(items[index], index, notes[symbol])
    return copy(items = items.filterNot { it.symbol == symbol }, notes = notes - symbol) to removed
}

internal fun UserData.restoreWatchItem(removed: RemovedStock): UserData {
    val symbol = removed.item.symbol
    if (items.any { it.symbol == symbol }) return this
    return copy(
        items = items.toMutableList().apply { add(removed.index.coerceIn(0, size), removed.item) },
        notes = if (removed.note != null) notes + (symbol to removed.note) else notes,
    )
}
