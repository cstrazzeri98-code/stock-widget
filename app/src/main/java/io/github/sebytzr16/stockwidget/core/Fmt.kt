package io.github.sebytzr16.stockwidget.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Formatting for prices, changes and totals. Digits and separators follow the phone's
 * locale; currency symbols stay short and consistent ("$227.48", "€702.40", "70.42p").
 */
object Fmt {

    const val MINUS = "−"
    const val UNAVAILABLE = "—"

    inline fun <T : Any> available(value: T?, format: (T) -> String): String =
        value?.let(format) ?: UNAVAILABLE

    /**
     * Marks a derived amount as approximate, e.g. price × volume: "≈ $48.2M". Such a figure is
     * an estimate of the money traded, never an exact turnover. [marker] is the translated
     * prefix, so the symbol is not baked into the code.
     */
    fun approximate(marker: String, value: String): String = if (value == UNAVAILABLE) value else marker + value

    fun amountAndPercent(amount: String, changePercent: Double?): String =
        if (amount == UNAVAILABLE) UNAVAILABLE else "$amount (${percent(changePercent)})"

    fun quoteChange(q: Quote): String =
        amountAndPercent(signedPrice(q.change, q.currency, priceDecimals(q.price, q.priceHint)), q.changePercent)

    /** Decimals for a price: Yahoo's hint when known, more for tiny values (crypto, penny stocks). */
    fun priceDecimals(value: Double, priceHint: Int = -1): Int {
        val a = abs(value)
        val adaptive = when {
            a == 0.0 || a >= 1.0 -> 2
            a >= 0.01 -> 4
            else -> min(10, ceil(-log10(a)).toInt() + 3)
        }
        return when {
            priceHint !in 0..10 -> adaptive
            a < 1.0 -> max(priceHint, adaptive)
            else -> priceHint
        }
    }

    /** The absolute value with exactly [decimals] decimals, in the locale's style. */
    fun number(value: Double, decimals: Int, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
            roundingMode = RoundingMode.HALF_UP
        }.format(abs(value))

    /** A signed number with exactly [decimals] decimals: a negative P/E must not read as positive. */
    fun signedNumber(value: Double, decimals: Int, locale: Locale = Locale.getDefault()): String =
        (if (isNegative(value, decimals)) MINUS else "") + number(value, decimals, locale)

    /** A price in its quote currency: "$227.48", "€702.40", "70.42p", "1.0852". */
    fun price(
        value: Double?,
        currency: String,
        priceHint: Int = -1,
        locale: Locale = Locale.getDefault(),
    ): String = available(value?.takeIf { it.isFinite() }) { price ->
        val decimals = priceDecimals(price, priceHint)
        withCurrency(number(price, decimals, locale), currency, isNegative(price, decimals))
    }

    /**
     * A price that must stay distinguishable from its neighbours, such as a ladder level: as many
     * decimals as the step needs, so 100.005 and 100.010 never both render as 100.00.
     */
    fun priceWithStep(
        value: Double?,
        step: Double?,
        currency: String,
        priceHint: Int = -1,
        locale: Locale = Locale.getDefault(),
    ): String {
        val base = priceDecimals(value ?: 0.0, priceHint)
        val stepScale = step?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { java.math.BigDecimal.valueOf(it).scale() } ?: 0
        return price(value, currency, maxOf(base, stepScale).coerceIn(0, 10), locale)
    }

    /** A signed amount with the given decimals: "+$2.79", "−0.84p". */
    fun signedPrice(
        delta: Double?,
        currency: String,
        decimals: Int,
        locale: Locale = Locale.getDefault(),
    ): String = available(delta?.takeIf { it.isFinite() }) { change ->
        val negative = isNegative(change, decimals)
        val body = withCurrency(number(change, decimals, locale), currency, negative)
        if (negative) body else "+$body"
    }

    /** "+1.24%" / "−0.42%", or the bare "1.24%" when the direction is shown another way. */
    fun percent(value: Double?, signed: Boolean = true, locale: Locale = Locale.getDefault()): String =
        available(value?.takeIf { it.isFinite() }) { percent ->
            val sign = when {
                !signed -> ""
                isNegative(percent, 2) -> MINUS
                else -> "+"
            }
            sign + number(percent, 2, locale) + "%"
        }

    /**
     * A percentage that is a value rather than a change, such as a margin or a fund weight:
     * a loss keeps its minus ("−3.50%") but a gain gets no plus ("46.21%").
     */
    fun percentValue(value: Double?, locale: Locale = Locale.getDefault()): String =
        available(value?.takeIf { it.isFinite() }) { percent ->
            val sign = if (isNegative(percent, 2)) MINUS else ""
            sign + number(percent, 2, locale) + "%"
        }

    /** A total in a real currency (positions, portfolio): two decimals, none for JPY and the like. */
    fun money(
        value: Double?,
        currency: String,
        signed: Boolean = false,
        locale: Locale = Locale.getDefault(),
    ): String = available(value?.takeIf { it.isFinite() }) { amount ->
        val code = Currencies.unit(currency).major
        val decimals = if (code in Currencies.ZERO_DECIMALS) 0 else 2
        val negative = isNegative(amount, decimals)
        val body = withCurrency(number(amount, decimals, locale), code, negative)
        if (signed && !negative) "+$body" else body
    }

    fun moneyExact(value: BigDecimal, currency: String, locale: Locale = Locale.getDefault()): String {
        val code = Currencies.unit(currency).major
        val decimals = if (code in Currencies.ZERO_DECIMALS) 0 else 2
        val rounded = value.setScale(decimals, RoundingMode.HALF_UP)
        val number = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }.format(rounded.abs())
        return withCurrency(number, code, rounded.signum() < 0)
    }

    /** Large counts such as volume: "48.2M", "1.1B", "950K". */
    fun compact(value: Long?, locale: Locale = Locale.getDefault()): String = available(value) { count ->
        val a = abs(count.toDouble())
        when {
            a >= 1e12 -> number(a / 1e12, 1, locale) + "T"
            a >= 1e9 -> number(a / 1e9, 1, locale) + "B"
            a >= 1e6 -> number(a / 1e6, 1, locale) + "M"
            a >= 1e4 -> number(a / 1e3, 1, locale) + "K"
            else -> number(a, 0, locale)
        }
    }

    /** A quantity without trailing zeros: "10", "0.05", "1,250.5". */
    fun quantity(value: Double, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 8
        }.format(value)

    /** A number for an input field: no grouping, so [parse] reads it back unambiguously. */
    fun plain(value: Double, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getNumberInstance(locale).apply {
            isGroupingUsed = false
            minimumFractionDigits = 0
            maximumFractionDigits = 8
        }.format(value)

    /**
     * Every significant digit of a stored value for an input field, so a tiny step such as
     * 0.000001 never rounds to zero and a value never changes silently on save. [plain]'s eight
     * digits are not enough for the smallest triggers.
     */
    fun plainExact(value: Double, locale: Locale = Locale.getDefault()): String =
        plainDecimal(java.math.BigDecimal.valueOf(value), locale)

    /**
     * Reads a number typed by the user, accepting either decimal separator: "1.5", "1,5",
     * "1,250.50", "1.250,50". A lone separator followed by exactly three digits counts as
     * grouping only when it is the locale's grouping character ("1,250" in English, "1.250"
     * in German). Returns null for anything that isn't a finite number.
     */
    fun parse(text: String, locale: Locale = Locale.getDefault()): Double? =
        parseDecimal(text, locale)?.toDouble()?.takeIf { it.isFinite() }

    /**
     * Like [parse], but a leading minus is kept: day-change filters accept "−2" as well as "2".
     * The unicode minus the app renders and a typed "+" are accepted too.
     */
    fun parseSigned(text: String, locale: Locale = Locale.getDefault()): Double? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val negative = trimmed.startsWith("-") || trimmed.startsWith(MINUS)
        val body = if (negative || trimmed.startsWith("+")) trimmed.substring(1) else trimmed
        val value = parse(body, locale) ?: return null
        return if (negative) -value else value
    }

    /** Exact, ungrouped input that round trips even with a three-digit fractional part. */
    fun plainDecimal(value: java.math.BigDecimal, locale: Locale = Locale.getDefault()): String {
        val separator = java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return value.stripTrailingZeros().toPlainString().replace('.', separator)
    }

    fun parseDecimal(text: String, locale: Locale = Locale.getDefault()): java.math.BigDecimal? {
        val s = text.trim().filterNot { it == ' ' || it == ' ' || it == ' ' || it == '\'' }
        if (s.isEmpty() || '-' in s) return null
        val symbols = java.text.DecimalFormatSymbols.getInstance(locale)
        val decimalSeparator = symbols.decimalSeparator
        val groupingSeparator = symbols.groupingSeparator
        // Accept the locale's own separators too: some locales (e.g. Arabic) use neither '.' nor ','.
        if (!s.all {
                it.isDigit() || it == '.' || it == ',' || it == decimalSeparator || it == groupingSeparator
            }
        ) {
            return null
        }
        val dots = s.count { it == '.' }
        val commas = s.count { it == ',' }
        // Which character separates the fraction from the integer part, and which groups it.
        // Only a single separator can be the decimal point; everything else must be a valid
        // thousands grouping, so "1..2" and "1.2.3" are rejected instead of being concatenated.
        val decimal: Char?
        val grouping: Char?
        when {
            decimalSeparator !in ".," && decimalSeparator in s -> {
                if (dots > 0 || commas > 0) return null
                decimal = decimalSeparator
                grouping = null
            }
            dots > 0 && commas > 0 -> {
                decimal = if (s.lastIndexOf('.') > s.lastIndexOf(',')) '.' else ','
                grouping = if (decimal == '.') ',' else '.'
            }
            dots == 1 || commas == 1 -> {
                val sep = if (dots == 1) '.' else ','
                val (whole, frac) = s.split(sep)
                val isGrouping = sep != decimalSeparator && sep == groupingSeparator &&
                    frac.length == 3 && whole.isNotEmpty() && !whole.startsWith("0")
                decimal = if (isGrouping) null else sep
                grouping = if (isGrouping) sep else null
            }
            dots > 1 || commas > 1 -> {
                decimal = null
                grouping = if (dots > 1) '.' else ','
            }
            else -> {
                decimal = null
                grouping = null
            }
        }
        val split = if (decimal == null) s.length else s.indexOf(decimal)
        if (decimal != null && (split < 0 || s.count { it == decimal } != 1)) return null
        val whole = if (decimal == null) s else s.substring(0, split)
        val frac = if (decimal == null) "" else s.substring(split + 1)
        if (decimal != null && (frac.isEmpty() || frac.any { !it.isDigit() })) return null
        val integer = if (grouping != null && grouping in whole) {
            val groups = whole.split(grouping)
            if (groups.size == 1) whole else {
                val first = groups.first().length
                val western = first in 1..3 && groups.drop(1).all { it.length == 3 }
                val indian = locale.country == "IN" && grouping == groupingSeparator &&
                    first in 1..2 && groups.last().length == 3 &&
                    groups.subList(1, groups.lastIndex).all { it.length == 2 }
                if (!western && !indian) return null
                if (groups.any { group -> group.any { !it.isDigit() } }) return null
                groups.joinToString("")
            }
        } else whole
        if (integer.any { !it.isDigit() }) return null
        val normalized = integer.ifEmpty { "0" } + if (decimal == null) "" else ".$frac"
        return normalized.toBigDecimalOrNull()
    }

    private fun isNegative(value: Double, decimals: Int): Boolean =
        value < 0 && abs(value) >= 0.5 * 10.0.pow(-decimals)

    private fun withCurrency(number: String, currency: String, negative: Boolean): String {
        val sign = if (negative) MINUS else ""
        if (currency.isBlank()) return sign + number
        val unit = Currencies.unit(currency)
        if (unit.suffix != null) return sign + number + unit.suffix
        val code = unit.major
        val symbol = Currencies.symbol(code) ?: return "$sign$number $code"
        return when {
            code in Currencies.SUFFIXED -> "$sign$number $symbol"
            symbol.all { it.isLetter() } -> "$sign$symbol $number"
            else -> "$sign$symbol$number"
        }
    }
}
