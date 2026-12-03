package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.ChartRange

/** Progressively larger Yahoo ranges at the same interval. */
enum class CandleInterval(
    val interval: String,
    val ranges: List<String>,
    val group: Int = 1,
    val labelRange: ChartRange,
) {
    M1("1m", listOf("1d", "5d"), labelRange = ChartRange.W1),
    // Yahoo caps 5m, 15m and 30m at 60 days and only accepts its named ranges, so "3mo" is the
    // smallest valid range that reaches that cap: Yahoo truncates it to the interval's maximum.
    M5("5m", listOf("5d", "1mo", "3mo"), labelRange = ChartRange.W1),
    M15("15m", listOf("5d", "1mo", "3mo"), labelRange = ChartRange.W1),
    M30("30m", listOf("5d", "1mo", "3mo"), labelRange = ChartRange.W1),
    H1("60m", listOf("1mo", "6mo", "1y", "2y"), labelRange = ChartRange.M1),
    H4("60m", listOf("3mo", "6mo", "1y", "2y"), 4, ChartRange.M1),
    H8("60m", listOf("6mo", "1y", "2y"), 8, ChartRange.M1),
    DAY("1d", listOf("1y", "5y", "max"), labelRange = ChartRange.Y5),
    WEEK("1wk", listOf("5y", "max"), labelRange = ChartRange.Y5),
    MONTH("1mo", listOf("max"), labelRange = ChartRange.MAX),
    ;

    companion object {
        fun forRange(range: ChartRange): CandleInterval = when (range) {
            ChartRange.D1 -> M5
            ChartRange.W1 -> M15
            ChartRange.M1 -> H1
            ChartRange.M3, ChartRange.M6, ChartRange.YTD, ChartRange.Y1 -> DAY
            ChartRange.Y5 -> WEEK
            ChartRange.MAX -> MONTH
        }
    }
}
