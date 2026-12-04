package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.chart.ChartBar
import io.github.sebytzr16.stockwidget.core.news.NewsClassifier
import io.github.sebytzr16.stockwidget.core.news.NewsMedia
import io.github.sebytzr16.stockwidget.core.tools.DividendEvent
import io.github.sebytzr16.stockwidget.core.tools.EventSet
import io.github.sebytzr16.stockwidget.core.tools.SplitEvent
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.util.Locale

/** Parses Yahoo Finance's keyless chart and search responses (org.json, no reflection). */
object YahooParser {

    data class Bar(
        val time: Long,
        val open: Double?,
        val high: Double?,
        val low: Double?,
        val close: Double,
        val volume: Long? = null,
        /** Split- and dividend-adjusted close; daily and longer ranges report it. */
        val adjClose: Double? = null,
    )

    /** One chart response: the meta block plus its price bars. */
    data class Chart(
        val symbol: String = "",
        val currency: String = "",
        val exchangeName: String = "",
        val fullExchangeName: String = "",
        val type: String = "",
        val longName: String? = null,
        val shortName: String? = null,
        val price: Double? = null,
        val previousClose: Double? = null,
        val open: Double? = null,
        val chartPreviousClose: Double? = null,
        val dayHigh: Double? = null,
        val dayLow: Double? = null,
        val volume: Long? = null,
        val yearHigh: Double? = null,
        val yearLow: Double? = null,
        val marketCap: Double? = null,
        val marketTime: Long = 0L,
        val gmtOffsetSec: Int = 0,
        val priceHint: Int = -1,
        val pre: Session? = null,
        val regular: Session? = null,
        val post: Session? = null,
        /** Latest pre- or post-market price Yahoo reports in meta, and its time. */
        val extPrice: Double? = null,
        val extTime: Long = 0L,
        val bars: List<Bar> = emptyList(),
        /** Dividends and splits, present only when the request asked for `events`. */
        val events: EventSet = EventSet(),
        val error: String? = null,
        val errorCode: String? = null,
        val exchangeZone: String? = null,
    )

    fun parseChart(json: String): Chart {
        val chart = JSONObject(json).optJSONObject("chart") ?: return Chart(error = "No data")
        val problem = chart.optJSONObject("error")
        val errorCode = problem?.let { str(it, "code") }
        val error = problem?.let { str(it, "description") } ?: errorCode
        val result = chart.optJSONArray("result")?.optJSONObject(0)
            ?: return Chart(error = error ?: "No data", errorCode = errorCode)
        val meta = result.optJSONObject("meta") ?: JSONObject()
        val period = meta.optJSONObject("currentTradingPeriod")
        val symbol = str(meta, "symbol").orEmpty()
        val type = str(meta, "instrumentType").orEmpty()
        // A one-day chart fetched with pre/post data reports the extended-hours price in meta.
        val postPrice = num(meta, "postMarketPrice")
        val prePrice = num(meta, "preMarketPrice")
        val extPrice = postPrice ?: prePrice
        val extTime = if (extPrice != null) {
            (num(meta, if (postPrice != null) "postMarketTime" else "preMarketTime") ?: 0.0).toLong() * 1000L
        } else 0L
        return Chart(
            symbol = symbol,
            currency = str(meta, "currency").orEmpty(),
            exchangeName = str(meta, "exchangeName").orEmpty(),
            fullExchangeName = str(meta, "fullExchangeName").orEmpty(),
            type = type,
            longName = str(meta, "longName"),
            shortName = str(meta, "shortName"),
            price = num(meta, "regularMarketPrice"),
            previousClose = num(meta, "previousClose"),
            open = num(meta, "regularMarketOpen"),
            chartPreviousClose = num(meta, "chartPreviousClose"),
            dayHigh = num(meta, "regularMarketDayHigh"),
            dayLow = num(meta, "regularMarketDayLow"),
            volume = meta.optDouble("regularMarketVolume")
                .takeIf { it.isFinite() && it >= 0.0 }?.toLong()
                ?.takeUnless { it == 0L && (type == "INDEX" || symbol.startsWith("^")) },
            yearHigh = num(meta, "fiftyTwoWeekHigh"),
            yearLow = num(meta, "fiftyTwoWeekLow"),
            marketCap = num(meta, "marketCap"),
            marketTime = (num(meta, "regularMarketTime") ?: 0.0).toLong() * 1000L,
            gmtOffsetSec = meta.optInt("gmtoffset", 0),
            priceHint = meta.optInt("priceHint", -1),
            pre = session(period?.optJSONObject("pre")),
            regular = session(period?.optJSONObject("regular")),
            post = session(period?.optJSONObject("post")),
            extPrice = extPrice,
            extTime = extTime,
            bars = bars(result),
            events = events(result.optJSONObject("events"), symbol),
            error = error,
            errorCode = errorCode,
            exchangeZone = str(meta, "exchangeTimezoneName"),
        )
    }

    /**
     * Builds a [Quote] from a one-day chart fetched with pre/post-market data. Values Yahoo
     * leaves out can fall back to [previous]. A response needs a current price or a price
     * bar to replace the cached quote.
     */
    fun toQuote(
        chart: Chart,
        symbol: String,
        name: String?,
        now: Long,
        previous: Quote? = null,
        maxPoints: Int = 120,
    ): Quote? {
        val regular = chart.regular
        val todayBars = if (regular == null) chart.bars else chart.bars.filter { it.time in regular }
        // Before today's open, and on days the market is closed, show the last session instead.
        val regularBars = todayBars.ifEmpty { regular?.let { earlierSession(chart.bars, it) }.orEmpty() }
        val price = chart.price ?: regularBars.lastOrNull()?.close ?: return null
        val marketTime = if (chart.price != null) chart.marketTime else regularBars.last().time
        val cachedSession = previous?.takeIf { cached ->
            val offset = chart.gmtOffsetSec * 1000L
            (marketTime == 0L && cached.marketTime == 0L) ||
                (marketTime > 0L && cached.marketTime > 0L &&
                    Math.floorDiv(marketTime + offset, 86_400_000L) ==
                    Math.floorDiv(cached.marketTime + offset, 86_400_000L))
        }
        val first = regularBars.firstOrNull()
        val ext = if (regular == null) null else chart.bars.lastOrNull { it.time !in regular }
        val type = chart.type.ifBlank { previous?.type.orEmpty() }
        return Quote(
            symbol = symbol,
            name = name?.takeIf { it.isNotBlank() } ?: chart.longName ?: chart.shortName
                ?: previous?.name ?: symbol,
            shortName = chart.shortName ?: previous?.shortName,
            price = price,
            previousClose = chart.previousClose ?: chart.chartPreviousClose
                ?: cachedSession?.previousClose,
            open = chart.open ?: first?.open ?: cachedSession?.open,
            dayHigh = chart.dayHigh ?: regularBars.mapNotNull { it.high }.maxOrNull(),
            dayLow = chart.dayLow ?: regularBars.mapNotNull { it.low }.minOrNull(),
            volume = chart.volume?.takeUnless { it == 0L && (type == "INDEX" || symbol.startsWith("^")) },
            yearHigh = chart.yearHigh ?: previous?.yearHigh,
            yearLow = chart.yearLow ?: previous?.yearLow,
            // The pre-refresh extremes let an alert detect a genuine new high or low instead of
            // comparing the price with the rolling extreme that already includes it.
            yearHighPrior = previous?.yearHigh,
            yearLowPrior = previous?.yearLow,
            marketCap = chart.marketCap ?: previous?.marketCap,
            // The chart response has no calendar; the repository fills dates from its cached
            // fundamentals hook (knownEventDates) when one is available.
            earningsDate = previous?.earningsDate,
            dividendDate = previous?.dividendDate,
            currency = chart.currency.ifBlank { previous?.currency.orEmpty() },
            exchange = Exchanges.friendly(chart.exchangeName, chart.fullExchangeName)
                .ifBlank { previous?.exchange.orEmpty() },
            type = type,
            priceHint = chart.priceHint,
            marketTime = marketTime,
            fetchedAt = now,
            gmtOffsetSec = chart.gmtOffsetSec,
            pre = chart.pre,
            regular = regular,
            post = chart.post,
            extPrice = ext?.close,
            extTime = ext?.time ?: 0L,
            intraday = regularBars.map { PricePoint(it.time, it.close) }
                .takeIf { it.size >= 2 }?.let { Series.downsample(it, maxPoints) }
                ?: previous?.intraday?.takeIf { it.size >= 2 }
                ?: emptyList(),
            exchangeZone = chart.exchangeZone ?: previous?.exchangeZone,
        )
    }

    /**
     * Bars of the most recent earlier session in a one-day chart: the same trading hours as
     * [regular], on one of the previous seven days. Yahoo returns the last session's bars
     * while today's hasn't started.
     */
    private fun earlierSession(bars: List<Bar>, regular: Session): List<Bar> {
        val day = 86_400_000L
        for (k in 1..7) {
            val window = Session(regular.start - k * day, regular.end - k * day)
            val found = bars.filter { it.time in window }
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    /** The latest day's prices from a multi-day chart fetched without pre- and post-market bars. */
    fun lastSession(chart: Chart): List<PricePoint> {
        val offset = chart.gmtOffsetSec * 1000L
        val day = 86_400_000L
        val last = chart.bars.lastOrNull() ?: return emptyList()
        val lastDay = Math.floorDiv(last.time + offset, day)
        return chart.bars.filter { Math.floorDiv(it.time + offset, day) == lastDay }.map { PricePoint(it.time, it.close) }
    }

    /**
     * A detail-chart range; the change is measured from the close before the range starts.
     * With [intraday] (a one-day chart), bars outside the regular session are marked as the
     * pre- and post-market segment, and the extended-hours price comes from meta when Yahoo
     * reports it or from the last of those bars when it doesn't.
     */
    fun toRangeSeries(chart: Chart, maxPoints: Int = 400, intraday: Boolean = false, minBars: Int = 2): RangeSeries? {
        // Before today's open the response still holds the last session, which is not extended.
        val window = if (intraday) Series.sessionOf(chart.bars.map { PricePoint(it.time, it.close) }, chart.regular) else null
        val bars = chart.bars.map { bar ->
            ChartBar(
                time = bar.time,
                open = bar.open,
                high = bar.high,
                low = bar.low,
                close = bar.close,
                volume = bar.volume,
                adjClose = bar.adjClose,
                extended = window != null && bar.time !in window,
            )
        }
        if (bars.size < minBars) return null
        val reference = chart.chartPreviousClose?.takeIf { it > 0.0 } ?: bars.first().close
        // Only a one-day chart plots extended hours, so only it keeps an extended-hours price;
        // a daily response carries the same meta field, which is not part of its own range.
        val extended = if (intraday) bars.lastOrNull { it.extended } else null
        return RangeSeries(
            points = Series.downsample(bars.map { PricePoint(it.time, it.close) }, maxPoints),
            reference = reference,
            currency = chart.currency,
            bars = bars,
            extPrice = if (intraday) chart.extPrice ?: extended?.close else null,
            extTime = if (intraday) {
                if (chart.extPrice != null) chart.extTime else extended?.time ?: 0L
            } else 0L,
        )
    }

    fun parseSearch(json: String): List<SearchResult> {
        val quotes = JSONObject(json).optJSONArray("quotes") ?: return emptyList()
        val out = ArrayList<SearchResult>()
        for (i in 0 until quotes.length()) {
            val o = quotes.optJSONObject(i) ?: continue
            val symbol = str(o, "symbol") ?: continue
            val type = str(o, "quoteType") ?: continue
            if (type !in TRADEABLE) continue
            out += SearchResult(
                symbol = symbol.uppercase(Locale.ROOT),
                name = str(o, "longname") ?: str(o, "shortname") ?: symbol,
                exchange = str(o, "exchDisp").orEmpty(),
                type = type,
            )
        }
        return out.distinctBy { it.symbol }
    }

    fun parseNews(json: String): List<NewsItem> {
        val news = JSONObject(json).optJSONArray("news") ?: return emptyList()
        val out = ArrayList<NewsItem>()
        for (i in 0 until news.length()) {
            val o = news.optJSONObject(i) ?: continue
            val title = str(o, "title") ?: continue
            val link = str(o, "link") ?: continue
            val publisher = str(o, "publisher").orEmpty()
            val thumbnail = NewsMedia.pick(resolutions(o.optJSONObject("thumbnail")))
            val classification = NewsClassifier.classify(title, publisher, link)
            out += NewsItem(
                title = title,
                publisher = publisher,
                link = link,
                time = o.optLong("providerPublishTime", 0L) * 1000L,
                id = str(o, "uuid").orEmpty(),
                summary = str(o, "summary") ?: str(o, "description"),
                thumbnailUrl = thumbnail?.url,
                thumbnailWidth = thumbnail?.width ?: 0,
                thumbnailHeight = thumbnail?.height ?: 0,
                category = classification.category,
                sourceUrl = NewsMedia.domain(link),
                relatedSymbols = relatedSymbols(o),
                isUnverified = classification.unverified,
            )
        }
        return out
    }

    private fun resolutions(thumbnail: JSONObject?): List<NewsMedia.Thumbnail> {
        val array = thumbnail?.optJSONArray("resolutions") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val r = array.optJSONObject(i) ?: return@mapNotNull null
            val url = str(r, "url") ?: return@mapNotNull null
            NewsMedia.Thumbnail(url, r.optInt("width", 0), r.optInt("height", 0))
        }
    }

    private fun relatedSymbols(o: JSONObject): List<String> {
        val array = o.optJSONArray("relatedTickers") ?: return emptyList()
        return (0 until array.length())
            .mapNotNull { array.optString(it).takeIf { s -> s.isNotBlank() }?.uppercase(Locale.ROOT) }
            .distinct()
    }

    private val TRADEABLE =
        setOf("EQUITY", "ETF", "INDEX", "MUTUALFUND", "CURRENCY", "CRYPTOCURRENCY", "FUTURE")

    private fun bars(result: JSONObject): List<Bar> {
        val times = result.optJSONArray("timestamp") ?: return emptyList()
        val indicators = result.optJSONObject("indicators")
        val prices = indicators?.optJSONArray("quote")?.optJSONObject(0) ?: return emptyList()
        val close = prices.optJSONArray("close") ?: return emptyList()
        val open = prices.optJSONArray("open")
        val high = prices.optJSONArray("high")
        val low = prices.optJSONArray("low")
        val volume = prices.optJSONArray("volume")
        // Daily and longer responses also carry a whole adjusted-close series.
        val adjClose = indicators.optJSONArray("adjclose")?.optJSONObject(0)?.optJSONArray("adjclose")
        val out = ArrayList<Bar>(times.length())
        for (i in 0 until times.length()) {
            val c = num(close, i) ?: continue
            if (c <= 0.0) continue
            out += Bar(times.optLong(i) * 1000L, num(open, i), num(high, i), num(low, i), c, count(volume, i), num(adjClose, i))
        }
        return out
    }

    /** Yahoo's `events` block: dividends and splits keyed by their epoch second. */
    private fun events(o: JSONObject?, symbol: String): EventSet {
        if (o == null) return EventSet()
        val dividends = ArrayList<DividendEvent>()
        o.optJSONObject("dividends")?.let { block ->
            val keys = block.keys()
            while (keys.hasNext()) {
                val item = block.optJSONObject(keys.next()) ?: continue
                val amount = num(item, "amount") ?: continue
                val date = item.optLong("date", 0L).takeIf { it > 0L } ?: continue
                dividends += DividendEvent(symbol, date * 1000L, BigDecimal.valueOf(amount))
            }
        }
        val splits = ArrayList<SplitEvent>()
        o.optJSONObject("splits")?.let { block ->
            val keys = block.keys()
            while (keys.hasNext()) {
                val item = block.optJSONObject(keys.next()) ?: continue
                val numerator = num(item, "numerator") ?: continue
                val denominator = num(item, "denominator") ?: continue
                val date = item.optLong("date", 0L).takeIf { it > 0L } ?: continue
                splits += SplitEvent(
                    symbol = symbol,
                    epochMs = date * 1000L,
                    numerator = BigDecimal.valueOf(numerator),
                    denominator = BigDecimal.valueOf(denominator),
                )
            }
        }
        return EventSet(dividends.sortedBy { it.epochMs }, splits.sortedBy { it.epochMs })
    }

    private fun session(o: JSONObject?): Session? {
        if (o == null) return null
        val start = o.optLong("start", 0L)
        val end = o.optLong("end", 0L)
        return if (start > 0L && end > start) Session(start * 1000L, end * 1000L) else null
    }

    private fun str(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotBlank() }

    private fun num(o: JSONObject, key: String): Double? =
        if (o.isNull(key)) null else o.optDouble(key, Double.NaN).takeIf { it.isFinite() && it > 0.0 }

    private fun num(a: JSONArray?, i: Int): Double? =
        if (a == null || i >= a.length() || a.isNull(i)) null
        else a.optDouble(i, Double.NaN).takeIf { it.isFinite() && it > 0.0 }

    /** A share count: unlike a price, a reported zero is real and stays zero. */
    private fun count(a: JSONArray?, i: Int): Long? =
        if (a == null || i >= a.length() || a.isNull(i)) null
        else a.optDouble(i, Double.NaN).takeIf { it.isFinite() && it >= 0.0 }?.toLong()
}
