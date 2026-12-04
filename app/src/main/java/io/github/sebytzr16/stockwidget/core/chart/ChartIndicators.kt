package io.github.sebytzr16.stockwidget.core.chart

import kotlin.math.sqrt

data class BollingerBands(val middle: Double, val upper: Double, val lower: Double)

data class Macd(val line: Double, val signal: Double?, val histogram: Double?)

object ChartIndicators {
    /** Wilder's RSI, seeded with 14 changes. A flat window has a neutral reading of 50. */
    fun rsi(closes: List<Double>): List<Double?> {
        var previous = Double.NaN
        var changes = 0
        var gain = 0.0
        var loss = 0.0
        return closes.map { close ->
            val change = close - previous
            previous = close
            if (!change.isFinite()) {
                changes = 0
                gain = 0.0
                loss = 0.0
                return@map null
            }
            val up = change.coerceAtLeast(0.0)
            val down = (-change).coerceAtLeast(0.0)
            if (changes < 14) {
                gain += up / 14
                loss += down / 14
                changes++
            } else {
                gain = (gain * 13 + up) / 14
                loss = (loss * 13 + down) / 14
            }
            when {
                changes < 14 -> null
                gain == 0.0 && loss == 0.0 -> 50.0
                else -> 100.0 * (gain / (gain + loss))
            }
        }
    }

    /** 12- and 26-bar EMAs, with a 9-value EMA of their difference as the signal. */
    fun macd(closes: List<Double>): List<Macd?> {
        val fast = ema(closes, 12)
        val slow = ema(closes, 26)
        val line = closes.indices.map { i -> slow[i]?.let { fast[i]?.minus(it) } }
        val signal = ema(line, 9)
        return line.mapIndexed { i, value ->
            value?.let { Macd(it, signal[i], signal[i]?.let { average -> value - average }) }
        }
    }

    /** 20-bar SMA and two population standard deviations on either side. */
    fun bollinger(closes: List<Double>): List<BollingerBands?> = closes.indices.map { i ->
        if (i < 19) return@map null
        var sum = 0.0
        for (j in i - 19..i) sum += closes[j]
        if (!sum.isFinite()) return@map null
        val mean = sum / 20
        var squares = 0.0
        for (j in i - 19..i) {
            val difference = closes[j] - mean
            squares += difference * difference
        }
        val width = 2 * sqrt(squares / 20)
        BollingerBands(mean, mean + width, mean - width)
    }

    private fun ema(values: List<Double?>, period: Int): List<Double?> {
        val weight = 2.0 / (period + 1)
        var count = 0
        var average = 0.0
        return values.map { value ->
            if (value == null || !value.isFinite()) {
                count = 0
                average = 0.0
                return@map null
            }
            if (count < period) {
                average += value / period
                count++
            } else {
                average += (value - average) * weight
            }
            average.takeIf { count == period }
        }
    }
}
