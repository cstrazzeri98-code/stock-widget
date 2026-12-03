package io.github.sebytzr16.stockwidget.core

import java.math.BigDecimal
import java.util.Locale

/**
 * Converts between currencies using only the FX rates cached in [MarketData.fx].
 *
 * A cached rate is keyed like "USDEUR": how many EUR one USD buys. A conversion walks the
 * graph of cached pairs, following a direct pair or its inverse, so two currencies that share
 * no USD leg (e.g. GBPCAD and EURCAD cached against CAD) still convert.
 */
object CurrencyConversion {

    /** One edge of a conversion path: the cached key and the multiplier it contributes. */
    private data class Leg(val key: String, val factor: Double)

    /** Currencies the cached rates mention, plus [home], in alphabetical order. */
    fun available(fx: Map<String, Double>, home: String): List<String> {
        val codes = linkedSetOf<String>()
        home.takeIf { it.isNotBlank() }?.let { codes.add(it.uppercase(Locale.ROOT)) }
        for (key in fx.keys) {
            if (key.length != 6) continue
            val from = key.substring(0, 3).uppercase(Locale.ROOT)
            val to = key.substring(3, 6).uppercase(Locale.ROOT)
            if (from.all { it in 'A'..'Z' }) codes.add(from)
            if (to.all { it in 'A'..'Z' }) codes.add(to)
        }
        return codes.sorted()
    }

    /**
     * How many [to] one [from] buys, or null when the cached rates cannot reach it. The shortest
     * chain of direct or inverse pairs is used, so any cached pivot works, not only USD.
     */
    fun rate(fx: Map<String, Double>, from: String, to: String): Double? {
        val source = from.uppercase(Locale.ROOT)
        val target = to.uppercase(Locale.ROOT)
        if (source == target) return 1.0
        val legs = legs(fx, source, target) ?: return null
        return legs.fold(1.0) { acc, leg -> acc * leg.factor }
    }

    /**
     * When the rate behind [rate] was cached, which is the oldest leg of its path. Null when
     * the path is unknown or any leg predates per-pair timestamps.
     */
    fun rateAt(fxAt: Map<String, Long>, fx: Map<String, Double>, from: String, to: String): Long? {
        val source = from.uppercase(Locale.ROOT)
        val target = to.uppercase(Locale.ROOT)
        // A same-currency conversion reads no pair, so it has no fetch time to report.
        if (source == target) return null
        val legs = legs(fx, source, target) ?: return null
        var oldest = Long.MAX_VALUE
        for (leg in legs) {
            val at = fxAt[leg.key] ?: return null
            if (at <= 0L) return null
            if (at < oldest) oldest = at
        }
        return oldest.takeIf { it != Long.MAX_VALUE }
    }

    /** [amount] converted from [from] to [to]; null when no rate is available. */
    fun convert(amount: BigDecimal, from: String, to: String, fx: Map<String, Double>): BigDecimal? {
        val rate = rate(fx, from, to) ?: return null
        return amount.multiply(BigDecimal.valueOf(rate))
    }

    /**
     * The shortest chain of cached pairs from [source] to [target]. Each key contributes either
     * its rate or its reciprocal, depending on the direction it is walked.
     */
    private fun legs(fx: Map<String, Double>, source: String, target: String): List<Leg>? {
        if (source == target) return emptyList()
        val edges = HashMap<String, MutableList<Pair<String, Leg>>>()
        for ((key, value) in fx) {
            if (key.length != 6 || !value.isFinite() || value <= 0.0) continue
            val a = key.substring(0, 3).uppercase(Locale.ROOT)
            val b = key.substring(3, 6).uppercase(Locale.ROOT)
            if (a == b) continue
            edges.getOrPut(a) { ArrayList() } += b to Leg(key, value)
            edges.getOrPut(b) { ArrayList() } += a to Leg(key, 1.0 / value)
        }
        // Breadth-first search keeps the path short, which is the most trustworthy chain.
        val queue = ArrayDeque<String>()
        val cameFrom = HashMap<String, Pair<String, Leg>>()
        val seen = HashSet<String>()
        seen.add(source)
        queue.addLast(source)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current == target) {
                val path = ArrayList<Leg>()
                var node = target
                while (node != source) {
                    val (previous, leg) = cameFrom.getValue(node)
                    path.add(leg)
                    node = previous
                }
                return path.asReversed()
            }
            for ((next, leg) in edges[current].orEmpty()) {
                if (!seen.add(next)) continue
                cameFrom[next] = current to leg
                queue.addLast(next)
            }
        }
        return null
    }
}
