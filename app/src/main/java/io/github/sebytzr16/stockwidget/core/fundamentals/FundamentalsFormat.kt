package io.github.sebytzr16.stockwidget.core.fundamentals

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.Fmt
import java.util.Locale

/*
 * Formatting for the fundamental cards, kept pure so the JVM tests can cover the currency and
 * sign rules without Compose. `currency` is the quote currency, which may be a minor unit such
 * as GBp; reported statements use `Fundamentals.statementCurrency`, which is always major.
 */

/** The major unit of a quote currency: "GBp" → "GBP", "USD" → "USD". */
internal fun majorCurrency(currency: String): String = Currencies.unit(currency).major

/** A large money amount in its currency: "$3.21T", "412.5B SEK". */
internal fun compactMoney(value: Double?, currency: String, locale: Locale = Locale.getDefault()): String =
    Fmt.available(value?.takeIf { it.isFinite() }) { amount ->
        val unit = Currencies.unit(currency)
        val compact = Fmt.compact((amount * unit.factor).toLong(), locale)
        if (unit.major.isBlank()) compact
        else Currencies.symbol(unit.major)?.let { it + compact } ?: "$compact ${unit.major}"
    }

/** A total in major units, converting minor-unit quotes (GBp, ZAc) before formatting. */
internal fun majorMoney(value: Double?, currency: String, locale: Locale = Locale.getDefault()): String {
    val unit = Currencies.unit(currency)
    return Fmt.money(value?.let { it * unit.factor }, unit.major, locale = locale)
}

/** A count of shares, coins or people: "15.3B". */
internal fun compactCount(value: Long?, locale: Locale = Locale.getDefault()): String = Fmt.compact(value, locale)

/** A ratio, margin or weight as a percentage that keeps a minus: "46.21%", "−3.50%". */
internal fun fractionPercent(value: Double?, locale: Locale = Locale.getDefault()): String =
    Fmt.percentValue(value?.takeIf { it.isFinite() }?.times(100.0), locale)

/** A change such as revenue growth, always signed: "+6.10%", "−3.50%". */
internal fun growthPercent(value: Double?, locale: Locale = Locale.getDefault()): String =
    Fmt.percent(value?.takeIf { it.isFinite() }?.times(100.0), signed = true, locale = locale)

/** A per-share amount in the currency it is quoted in, with the decimals the value needs. */
internal fun perShare(value: Double?, currency: String, locale: Locale = Locale.getDefault()): String =
    Fmt.price(value, currency, locale = locale)

/**
 * A price range, always low first regardless of the order the two sides arrive in:
 * "$243.42 – $360.83". A single known end still shows; null when both are missing.
 */
internal fun rangeText(low: Double?, high: Double?, currency: String, locale: Locale = Locale.getDefault()): String? {
    val a = low?.takeIf { it.isFinite() }
    val b = high?.takeIf { it.isFinite() }
    return when {
        a != null && b != null ->
            "${Fmt.price(minOf(a, b), currency, locale = locale)} – ${Fmt.price(maxOf(a, b), currency, locale = locale)}"
        a != null -> Fmt.price(a, currency, locale = locale)
        b != null -> Fmt.price(b, currency, locale = locale)
        else -> null
    }
}
