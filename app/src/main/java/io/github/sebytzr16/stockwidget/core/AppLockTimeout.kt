package io.github.sebytzr16.stockwidget.core

internal fun appLockTimedOut(backgroundedAt: Long?, now: Long): Boolean =
    backgroundedAt != null && now - backgroundedAt >= 60_000L
