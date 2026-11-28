package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.Quote

/** One holding's share of the portfolio, 0..1. */
data class DiversificationWeight(val symbol: String, val weight: Double)

enum class ConcentrationNoteKind {
    /** The largest single holding's weight. */
    TOP_HOLDING,
    /** The three largest holdings' combined weight. */
    TOP_THREE,
    /** Herfindahl-Hirschman index over holding weights, 0..1. */
    HERFINDAHL,
    /** One currency is almost the whole portfolio. */
    SINGLE_CURRENCY,
}

data class ConcentrationNote(val kind: ConcentrationNoteKind, val value: Double, val currency: String = "")

/** A plain-language observation about the mix; never a recommendation. */
data class DiversificationReport(
    val homeCurrency: String,
    /** Sum of the valued holdings, in the home currency. */
    val total: Double,
    val weights: List<DiversificationWeight>,
    /** Weight of the largest holding, 0..1. */
    val top1: Double?,
    /** Combined weight of the three largest holdings, 0..1. */
    val top3: Double?,
    /** Herfindahl-Hirschman index, 0..1: the sum of the squared holding weights. */
    val herfindahl: Double?,
    val byCurrency: Map<String, Double>,
    val byType: Map<String, Double>,
    val byExchange: Map<String, Double>,
    val counted: Int,
    /** Symbols left out because a price or FX rate was missing. */
    val missing: List<String>,
    val notes: List<ConcentrationNote>,
) {
    val complete: Boolean get() = missing.isEmpty()
}

/**
 * Portfolio concentration and mix. Weights are value-based and in the home currency; a
 * holding with no price or no FX rate is left out and listed in [DiversificationReport.missing]
 * rather than counted as zero. The Herfindahl index is Σ w² over holdings (1 for a single
 * holding, near 0 for a very even mix); higher means more concentrated.
 */
object Diversification {

    fun analyze(
        holdings: Map<String, Holding>,
        quotes: Map<String, Quote>,
        fx: Map<String, Double>,
        home: String,
    ): DiversificationReport? {
        val valued = ArrayList<Triple<String, Quote, Double>>()
        val missing = ArrayList<String>()
        for ((symbol, holding) in holdings) {
            if (holding.shares <= 0.0) continue
            val quote = quotes[symbol]
            val position = quote?.let { Portfolio.position(holding, it) }
            val value = position?.value
            val rate = position?.let { Portfolio.rate(fx, it.currency, home) }
            if (quote == null || position == null || value == null || rate == null) {
                missing += symbol
                continue
            }
            valued += Triple(symbol, quote, value * rate)
        }
        val total = valued.sumOf { it.third }
        if (valued.isEmpty() || total <= 0.0) return null

        val weights = valued
            .map { (symbol, _, value) -> DiversificationWeight(symbol, value / total) }
            .sortedByDescending { it.weight }
        val byCurrency = LinkedHashMap<String, Double>()
        val byType = LinkedHashMap<String, Double>()
        val byExchange = LinkedHashMap<String, Double>()
        for ((symbol, quote, value) in valued) {
            val weight = value / total
            add(byCurrency, Currencies.unit(quote.currency).major.ifBlank { UNKNOWN }, weight)
            add(byType, quote.type.ifBlank { UNKNOWN }, weight)
            add(byExchange, quote.exchange.ifBlank { UNKNOWN }, weight)
        }
        val top1 = weights.firstOrNull()?.weight
        val top3 = weights.take(3).sumOf { it.weight }.takeIf { weights.isNotEmpty() }
        val herfindahl = weights.sumOf { it.weight * it.weight }.takeIf { weights.isNotEmpty() }

        val notes = ArrayList<ConcentrationNote>()
        if (top1 != null) notes += ConcentrationNote(ConcentrationNoteKind.TOP_HOLDING, top1)
        if (top3 != null) notes += ConcentrationNote(ConcentrationNoteKind.TOP_THREE, top3)
        if (herfindahl != null) notes += ConcentrationNote(ConcentrationNoteKind.HERFINDAHL, herfindahl)
        val dominant = byCurrency.maxByOrNull { it.value }
        if (dominant != null && dominant.value >= SINGLE_CURRENCY_THRESHOLD) {
            notes += ConcentrationNote(ConcentrationNoteKind.SINGLE_CURRENCY, dominant.value, dominant.key)
        }
        return DiversificationReport(
            homeCurrency = home,
            total = total,
            weights = weights,
            top1 = top1,
            top3 = top3,
            herfindahl = herfindahl,
            byCurrency = byCurrency.entries.sortedByDescending { it.value }.associate { it.key to it.value },
            byType = byType.entries.sortedByDescending { it.value }.associate { it.key to it.value },
            byExchange = byExchange.entries.sortedByDescending { it.value }.associate { it.key to it.value },
            counted = valued.size,
            missing = missing,
            notes = notes,
        )
    }

    /** Herfindahl index for raw weights that need not be normalized first. */
    fun herfindahl(weights: List<Double>): Double? {
        val total = weights.filter { it.isFinite() && it > 0.0 }.sum()
        if (total <= 0.0) return null
        return weights.filter { it.isFinite() && it > 0.0 }.sumOf { (it / total).let { w -> w * w } }
    }

    private fun add(map: LinkedHashMap<String, Double>, key: String, weight: Double) {
        map[key] = (map[key] ?: 0.0) + weight
    }

    private const val UNKNOWN = "—"
    private const val SINGLE_CURRENCY_THRESHOLD = 0.9
}
