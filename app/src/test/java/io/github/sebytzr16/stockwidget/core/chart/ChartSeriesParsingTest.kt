package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.YahooParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Parsing of the two chart shapes a detail chart draws, from real Yahoo responses: a one-day
 * chart fetched with pre- and post-market bars, and a one-year daily chart with adjusted closes.
 */
class ChartSeriesParsingTest {

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/chart/$name.json")).use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun oneDayChartKeepsOhlcVolumeAndPrePostBars() {
        val chart = YahooParser.parseChart(fixture("aapl-1d-prepost"))
        val series = YahooParser.toRangeSeries(chart, intraday = true)!!
        val regular = chart.regular!!
        assertEquals(156, series.bars.size)
        val pre = series.bars.filter { it.extended && it.time < regular.start }
        val post = series.bars.filter { it.extended && it.time >= regular.end }
        assertEquals(65, pre.size)
        assertEquals(49, post.size)
        assertTrue(series.bars.none { !it.extended && (it.time < regular.start || it.time >= regular.end) })
        // Each bar keeps the prices Yahoo reported for it, including a reported zero volume.
        val first = series.bars.first()
        assertEquals(358.98, first.open!!, 1e-9)
        assertEquals(359.07, first.close, 1e-9)
        assertEquals(0L, series.bars.last().volume!!)
        // One-day responses report no adjusted close.
        assertTrue(series.bars.all { it.adjClose == null })
        // The latest extended-hours price is the last after-hours bar; meta carries none here.
        val last = series.bars.last()
        assertTrue(last.extended)
        assertEquals(last.close, series.extPrice!!, 1e-9)
        assertEquals(last.time, series.extTime)
        assertEquals(355.58, series.reference!!, 1e-9)
    }

    @Test
    fun dailyChartKeepsRawAndAdjustedCloseApart() {
        val chart = YahooParser.parseChart(fixture("aapl-1y-daily"))
        val series = YahooParser.toRangeSeries(chart)!!
        assertEquals(251, series.bars.size)
        val first = series.bars.first()
        assertEquals(278.85, first.close, 0.001)
        assertEquals(277.882, first.adjClose!!, 0.001)
        assertTrue(abs(first.close - first.adjClose!!) > 0.001)
        // Daily bars are whole sessions, so none of them is a pre- or post-market bar.
        assertTrue(series.bars.none { it.extended })
        assertEquals(251, series.bars.count { it.adjClose != null })
        assertEquals(277.55, series.reference!!, 1e-9)
        assertNull(series.extPrice)
    }

    @Test
    fun missingOhlcValuesStayUnknown() {
        val json = """{"chart":{"result":[{"meta":{"symbol":"AAPL","chartPreviousClose":10},
            "timestamp":[1000,2000,3000],
            "indicators":{"quote":[{"close":[10.0,11.0,12.0],"open":[9.5,null,11.5],
              "high":[10.2,null,null],"low":[9.4,null,11.2],"volume":[100,200,300]}]}}],"error":null}}"""
        val series = YahooParser.toRangeSeries(YahooParser.parseChart(json))!!
        assertEquals(3, series.bars.size)
        assertEquals(9.5, series.bars[0].open!!, 1e-9)
        assertNull(series.bars[1].open)
        assertNull(series.bars[1].high)
        assertNull(series.bars[1].low)
        assertEquals(11.0, series.bars[1].close, 1e-9)
        assertEquals(200L, series.bars[1].volume!!)
        assertNull(series.bars[0].adjClose)
    }

    @Test
    fun prePostPriceFromMetaWinsOverTheBars() {
        val json = """{"chart":{"result":[{"meta":{"symbol":"AAPL","regularMarketPrice":358.5,
          "postMarketPrice":360.5,"postMarketTime":1795810000,
          "currentTradingPeriod":{"regular":{"start":1795789800,"end":1795802400}}},
          "timestamp":[1795789800,1795790000,1795802500],
          "indicators":{"quote":[{"close":[358.5,358.6,359.2]}]}}],"error":null}}"""
        val series = YahooParser.toRangeSeries(YahooParser.parseChart(json), intraday = true)!!
        assertEquals(360.5, series.extPrice!!, 1e-9)
        assertEquals(1_795_810_000_000L, series.extTime)
        assertTrue(series.bars.last().extended)
    }

    @Test
    fun extendedHoursPriceBelongsToAOneDayChartOnly() {
        // A daily response reports the same post-market price in meta, which its bars never cover.
        val json = """{"chart":{"result":[{"meta":{"symbol":"AAPL","postMarketPrice":360.5,
          "postMarketTime":1795810000,"currentTradingPeriod":{"regular":{"start":1795789800,"end":1795802400}}},
          "timestamp":[1794000000,1794100000,1794200000,1795789800,1795790000],
          "indicators":{"quote":[{"close":[350.0,351.0,352.0,358.5,358.6]}]}}],"error":null}}"""
        val chart = YahooParser.parseChart(json)
        assertNull(YahooParser.toRangeSeries(chart)!!.extPrice)
        assertEquals(0L, YahooParser.toRangeSeries(chart)!!.extTime)
        assertEquals(360.5, YahooParser.toRangeSeries(chart, intraday = true)!!.extPrice!!, 1e-9)
    }

    @Test
    fun aSingleBarIsNoChart() {
        val json = """{"chart":{"result":[{"meta":{"symbol":"AAPL"},"timestamp":[1000],
            "indicators":{"quote":[{"close":[10.0]}]}}]}}"""
        assertNull(YahooParser.toRangeSeries(YahooParser.parseChart(json)))
    }
}
