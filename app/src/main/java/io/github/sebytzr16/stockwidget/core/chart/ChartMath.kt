package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Session
import java.time.Instant
import java.time.ZoneId
import kotlin.math.ceil

/**
 * Chart maths with no Android in it: moving averages, comparison alignment, the window of a
 * one-day chart and bar downsampling. The chart draws what these return, so they are unit
 * tested directly.
 */
object ChartMath {

    /** The moving averages a chart can overlay, shortest first. */
    val AVERAGES = listOf(20, 50, 200)

    /** One calendar day in millis, the step a session shifts by. */
    private const val DAY = 86_400_000L

    /**
     * A simple moving average over [window] bars. A value is null until the window is full and
     * wherever the window covers a gap, so the chart breaks the line instead of inventing one.
     */
    fun movingAverage(values: List<Double?>, window: Int): List<Double?> {
        if (window < 1) return List(values.size) { null }
        val out = ArrayList<Double?>(values.size)
        var sum = 0.0
        var missing = 0
        for (i in values.indices) {
            val added = values[i]
            if (added == null || !added.isFinite()) missing++ else sum += added
            if (i >= window) {
                val removed = values[i - window]
                if (removed == null || !removed.isFinite()) missing-- else sum -= removed
            }
            out += if (i >= window - 1 && missing == 0) sum / window else null
        }
        return out
    }

    /**
     * Percent change of [others] from the first timestamp all series share, lined up with
     * [base]'s points. A missing bar keeps the previous price, so a symbol that did not trade
     * stays flat; a line is null until it has a price of its own in range.
     */
    fun normalizeComparison(base: List<PricePoint>, others: List<Pair<String, List<PricePoint>>>): List<CompareLine> {
        if (base.isEmpty()) return emptyList()
        val start = maxOf(
            base.first().time,
            others.maxOfOrNull { (_, points) -> points.firstOrNull()?.time ?: Long.MIN_VALUE } ?: Long.MIN_VALUE,
        )
        return others.map { (symbol, points) -> CompareLine(symbol, changes(base, points, start)) }
    }

    private fun changes(base: List<PricePoint>, points: List<PricePoint>, start: Long): List<Double?> {
        val out = arrayOfNulls<Double>(base.size)
        val first = points.indexOfFirst { it.time >= start && it.price.isFinite() && it.price > 0.0 }
        if (first < 0) return out.toList()
        val reference = points[first].price
        var j = first
        var last: Double? = null
        for (i in base.indices) {
            if (base[i].time < start) continue
            while (j < points.size && points[j].time <= base[i].time) {
                val price = points[j].price
                if (price.isFinite() && price > 0.0) last = price
                j++
            }
            out[i] = last?.let { (it / reference - 1.0) * 100.0 }
        }
        return out.toList()
    }

    /**
     * The window a one-day chart plots, and where each of [bars] sits in it. The bars may be the
     * last session's rather than today's, so the whole day, extended hours included, is shifted
     * onto the day they belong to. Null when the session hours are unknown.
     *
     * [endAtLastBar] ends the window on the last bar instead of the scheduled close, so the inline
     * chart fills its width while the market is still open; the full-screen chart keeps the whole
     * session so its price axis stays put.
     */
    fun dayWindow(
        bars: List<ChartBar>,
        regular: Session?,
        pre: Session?,
        post: Session?,
        endAtLastBar: Boolean = false,
    ): DayWindow? {
        val hours = regular ?: return null
        val last = bars.lastOrNull()?.time ?: return null
        // Where the bars end decides the day: today's, or an earlier one when its window has
        // already closed. Today's pre-market bars start before the open, so they stay today's.
        val firstOpen = pre?.start ?: hours.start
        var shift = 0L
        repeat(7) { if (last < firstOpen + shift) shift -= DAY }
        val regularStart = hours.start + shift
        val points = bars.map { PricePoint(it.time, it.close) }
        if (bars.none { it.extended }) {
            val end = if (endAtLastBar) maxOf(last, regularStart + 1) else hours.end + shift
            return DayWindow(positions(points, regularStart, end), regularStart, regularStart, end)
        }
        val start = firstOpen + shift
        val end = if (endAtLastBar) maxOf(last, start + 1) else (post?.end ?: hours.end) + shift
        return DayWindow(positions(points, start, end), regularStart, start, end)
    }

    /** Where each point sits between [start] and [end], from 0 to 1; null without two points. */
    private fun positions(points: List<PricePoint>, start: Long, end: Long): List<Float>? {
        if (points.size < 2 || end <= start) return null
        val span = (end - start).toFloat()
        return points.map { ((it.time - start) / span).coerceIn(0f, 1f) }
    }

    /**
     * [lines] lined up with [bars] by timestamp, so a chart whose bars were merged for the screen
     * still draws its comparison across the whole plot. A bar keeps the change in force at its
     * time, and stays null until the compared symbol has a price of its own.
     */
    fun alignCompare(points: List<PricePoint>, lines: List<CompareLine>, bars: List<ChartBar>): List<CompareLine> =
        lines.map { line -> CompareLine(line.symbol, changesAt(points, line.values, bars)) }

    private fun changesAt(points: List<PricePoint>, values: List<Double?>, bars: List<ChartBar>): List<Double?> {
        val out = ArrayList<Double?>(bars.size)
        var next = 0
        var last: Double? = null
        for (bar in bars) {
            while (next < points.size && points[next].time <= bar.time) {
                val value = values.getOrNull(next)
                if (value != null) last = value
                next++
            }
            out += last
        }
        return out
    }

    /** Whether any bar carries the open, high and low a candle is drawn from. */
    fun hasOhlc(bars: List<ChartBar>): Boolean =
        bars.any { it.open != null && it.high != null && it.low != null }

    /**
     * The bars of the regular session only: the pre- and post-market ones dropped, so a one-day
     * chart drawn from these is a plain line of the trading day. Other ranges have none to drop.
     */
    fun regularOnly(bars: List<ChartBar>): List<ChartBar> = bars.filter { !it.extended }

    data class BarBucket(val bar: ChartBar, val source: IntRange)

    /**
     * Neighbours merge into candles that keep each bucket's highest high, lowest low, summed
     * volume and last close. Gaps split buckets so the price line still breaks at missing data.
     */
    fun downsampleBarBuckets(bars: List<ChartBar>, max: Int): List<BarBucket> {
        if (max < 2 || bars.size <= max) return bars.mapIndexed { i, bar -> BarBucket(bar, i..i) }
        val size = ceil(bars.size.toDouble() / max).toInt()
        val buckets = ArrayList<BarBucket>()
        var start = 0
        for (i in 1 until bars.size) {
            if (i % size == 0 || bars[i].close.isFinite() != bars[i - 1].close.isFinite()) {
                buckets += BarBucket(merge(bars.subList(start, i)), start until i)
                start = i
            }
        }
        buckets += BarBucket(merge(bars.subList(start, bars.size)), start until bars.size)
        return buckets
    }

    fun downsampleBars(bars: List<ChartBar>, max: Int): List<ChartBar> =
        if (max < 2 || bars.size <= max) bars else downsampleBarBuckets(bars, max).map { it.bar }

    /** Keep the exchange day's last partial candle and start fresh on the next day. */
    fun groupHourlyBars(bars: List<ChartBar>, hours: Int, zone: ZoneId): List<ChartBar> {
        if (hours <= 1 || bars.isEmpty()) return bars
        val grouped = ArrayList<ChartBar>()
        var start = 0
        var day = Instant.ofEpochMilli(bars.first().time).atZone(zone).toLocalDate()
        for (i in 1 until bars.size) {
            val nextDay = Instant.ofEpochMilli(bars[i].time).atZone(zone).toLocalDate()
            if (i - start == hours || nextDay != day || bars[i].time - bars[i - 1].time > 3_600_000L) {
                grouped += merge(bars.subList(start, i))
                start = i
                day = nextDay
            }
        }
        grouped += merge(bars.subList(start, bars.size))
        return grouped
    }

    private fun merge(bucket: List<ChartBar>): ChartBar {
        val first = bucket.first()
        val last = bucket.last()
        var high: Double? = null
        var low: Double? = null
        var volume: Long? = null
        var extended = true
        for (bar in bucket) {
            // Only the highs and lows the provider actually reports count, so a bucket with a
            // missing value never grows a wick beyond the prices that traded.
            bar.high?.let { high = if (high == null) it else maxOf(high!!, it) }
            bar.low?.let { low = if (low == null) it else minOf(low!!, it) }
            bar.volume?.let { volume = (volume ?: 0L) + it }
            extended = extended && bar.extended
        }
        return ChartBar(
            time = first.time,
            open = first.open,
            high = high,
            low = low,
            close = last.close,
            volume = volume,
            adjClose = last.adjClose,
            extended = extended,
            endTime = last.closeTime.takeUnless { it == first.time },
        )
    }
}
