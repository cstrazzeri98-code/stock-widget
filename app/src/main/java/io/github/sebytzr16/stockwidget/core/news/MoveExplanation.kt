package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Quote
import java.math.BigDecimal

/**
 * Picks the headlines behind a large move: the newest cached stories from the last day.
 * A move under [THRESHOLD] percent has no explanation card.
 */
object MoveExplanation {

    /** Absolute day change, in percent, from which the card is shown. */
    const val THRESHOLD = 3.0

    /** Only stories from this window are shown; older ones no longer explain today's move. */
    const val WINDOW_MS = 24 * 60 * 60 * 1000L

    /** How many headlines the card shows. */
    const val LIMIT = 3

    /** True when [changePercent] is at least [THRESHOLD] in either direction. */
    fun isLargeMovePercent(changePercent: Double?): Boolean =
        changePercent?.takeIf { it.isFinite() }?.let { kotlin.math.abs(it) >= THRESHOLD } == true

    /**
     * True when the quote's day move is at least [THRESHOLD] percent. The percentage is rebuilt
     * with decimal arithmetic from the two quoted prices: floating point can put an exact 3.00%
     * move (110.00 to 113.30) a hair under the cutoff.
     */
    fun isLargeMove(quote: Quote?): Boolean {
        val close = quote?.previousClose?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val price = quote.price.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val exact = BigDecimal.valueOf(price).subtract(BigDecimal.valueOf(close))
            .multiply(BigDecimal(100)).divide(BigDecimal.valueOf(close), java.math.MathContext.DECIMAL128)
        return exact.abs() >= BigDecimal.valueOf(THRESHOLD)
    }

    private val companySuffix = Regex(
        """(?:[,\s]+(?:incorporated|inc|corporation|corp|limited|ltd|plc|llc|class [a-z]|CDR(?: \(CAD Hedged\))?)\.?)+$""",
        RegexOption.IGNORE_CASE,
    )

    /** Recent stories that mention the ticker or company in their title or summary. */
    fun headlines(items: List<NewsItem>, now: Long, quote: Quote): List<NewsItem> {
        val symbol = quote.symbol.removePrefix("^")
        val ticker = if (quote.isCrypto) symbol.substringBeforeLast('-') else symbol.substringBeforeLast('.')
        fun mention(pattern: String) = Regex("""(?<![\p{L}\p{N}])$pattern(?![\p{L}\p{N}])""")
        val matches = buildList {
            if (ticker.isNotBlank()) {
                val token = Regex.escape(ticker.uppercase())
                add(mention(token))
                add(mention("""(?:\x24|(?:NASDAQ|NYSE|AMEX|TSX|TSXV|LSE):\s*)(?i:$token)"""))
                if (ticker != symbol) add(mention("(?i:${Regex.escape(symbol)})"))
            }
            val names = listOfNotNull(quote.name, quote.shortName).map(String::trim)
            for (name in (names + names.map { it.replace(companySuffix, "").trim() }).distinct()) {
                if (name.isNotBlank() && !name.equals(symbol, ignoreCase = true) &&
                    !name.equals(ticker, ignoreCase = true)
                ) add(mention("(?i:${Regex.escape(name)})"))
            }
        }
        return items.asSequence()
            .filter { it.time > 0L && it.time >= now - WINDOW_MS && it.time <= now }
            .filter { item -> matches.any { it.containsMatchIn(item.title) || it.containsMatchIn(item.summary.orEmpty()) } }
            .sortedByDescending { it.time }
            .take(LIMIT)
            .toList()
    }
}
