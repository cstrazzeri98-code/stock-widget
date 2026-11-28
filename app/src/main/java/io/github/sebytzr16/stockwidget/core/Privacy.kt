package io.github.sebytzr16.stockwidget.core

import java.util.Locale

/**
 * One place for the privacy mask: balances, quantities, costs and returns render as [MASK]
 * while the setting is on. A price or its percentage change is public market data and stays
 * visible, and an unavailable value keeps its dash rather than looking like a hidden number.
 */
object Privacy {

    const val MASK = "•••"

    fun masked(enabled: Boolean, value: String): String =
        if (enabled && value != Fmt.UNAVAILABLE) MASK else value

    fun money(
        value: Double?,
        currency: String,
        signed: Boolean = false,
        enabled: Boolean,
        locale: Locale = Locale.getDefault(),
    ): String = masked(enabled, Fmt.money(value, currency, signed, locale))

    fun percent(value: Double?, signed: Boolean = true, enabled: Boolean, locale: Locale = Locale.getDefault()): String =
        masked(enabled, Fmt.percent(value, signed, locale))

    fun quantity(value: Double, enabled: Boolean, locale: Locale = Locale.getDefault()): String =
        masked(enabled, Fmt.quantity(value, locale))
}
