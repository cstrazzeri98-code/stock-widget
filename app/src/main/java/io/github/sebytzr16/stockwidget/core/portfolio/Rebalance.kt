package io.github.sebytzr16.stockwidget.core.portfolio

import java.math.BigDecimal
import java.math.RoundingMode

object Rebalance {
    val fullAllocation: BigDecimal = BigDecimal.valueOf(100)

    fun isTarget(percent: BigDecimal): Boolean = percent.signum() >= 0 && percent <= fullAllocation

    /**
     * Allocate toward deficits at the post-contribution portfolio value. When the budget
     * cannot fill every deficit, split it proportionally. Round in currency units and
     * distribute leftover units by largest remainder, without buying past a target.
     */
    fun buys(
        values: Map<String, BigDecimal>,
        targets: Map<String, BigDecimal>,
        contribution: BigDecimal,
        decimals: Int,
    ): Map<String, BigDecimal> {
        val weights = targets.filterKeys { it in values }
        if (contribution.signum() <= 0 || values.values.any { it.signum() < 0 } ||
            weights.values.any { !isTarget(it) } || weights.values.sum() > fullAllocation
        ) return emptyMap()

        val unit = BigDecimal.ONE.movePointLeft(decimals)
        val budget = contribution.setScale(decimals, RoundingMode.DOWN)
        val projectedValue = values.values.sum() + budget
        val deficits = weights.mapValues { (symbol, target) ->
            target.movePointLeft(2) * projectedValue - values.getValue(symbol)
        }.filterValues { it >= unit }
        val capacity = deficits.mapValues { (_, deficit) -> deficit.setScale(decimals, RoundingMode.DOWN) }
        val spend = budget.min(capacity.values.sum())
        if (spend.signum() == 0) return emptyMap()

        val totalDeficit = deficits.values.sum()
        val buys = deficits.mapValuesTo(linkedMapOf()) { (symbol, deficit) ->
            val amount = (deficit * spend).divide(totalDeficit, decimals, RoundingMode.DOWN)
            amount.min(capacity.getValue(symbol))
        }
        // All remainders have the same divisor, so compare the exact numerators.
        val ranked = deficits.keys.sortedWith(compareByDescending<String> { symbol ->
            deficits.getValue(symbol) * spend - buys.getValue(symbol) * totalDeficit
        }.thenBy { it })
        var remaining = spend - buys.values.sum()
        // Capped rows can leave more than one round's worth of available units.
        while (remaining >= unit) {
            for (symbol in ranked) {
                val amount = buys.getValue(symbol)
                if (amount < capacity.getValue(symbol)) {
                    buys[symbol] = amount + unit
                    remaining -= unit
                    if (remaining < unit) break
                }
            }
        }
        return buys.filterValues { it.signum() > 0 }
    }

    private fun Collection<BigDecimal>.sum(): BigDecimal = fold(BigDecimal.ZERO, BigDecimal::add)
}
