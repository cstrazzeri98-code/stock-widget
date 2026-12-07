package io.github.sebytzr16.stockwidget.core.fundamentals

import org.json.JSONArray
import org.json.JSONObject

/**
 * Parses Yahoo's v10 quoteSummary payload (modules price, summaryDetail,
 * defaultKeyStatistics, assetProfile, financialData, earnings, calendarEvents,
 * recommendationTrend, majorHoldersBreakdown, insiderTransactions, topHoldings,
 * fundProfile). Values arrive as `{raw, fmt}` objects, plain numbers or are missing;
 * a missing value stays null so the UI can render "—" instead of a misleading zero.
 */
object QuoteSummaryParser {

    /** The modules one quoteSummary request asks for; see [parse]. */
    const val MODULES = "price,summaryDetail,defaultKeyStatistics,assetProfile,financialData,earnings," +
        "earningsHistory,calendarEvents,recommendationTrend,majorHoldersBreakdown,insiderTransactions,topHoldings,fundProfile"

    /** Epoch millis come from Yahoo's second-precision date fields. */
    private const val MILLIS_PER_SECOND = 1000.0

    fun parse(json: String, symbol: String, now: Long): Fundamentals? {
        val summary = JSONObject(json).optJSONObject("quoteSummary") ?: return null
        // A refused or unknown symbol comes back as an error block and no results.
        if (summary.optJSONObject("error") != null) return null
        val data = summary.optJSONArray("result")?.optJSONObject(0) ?: return null

        val price = data.optJSONObject("price")
        val detail = data.optJSONObject("summaryDetail")
        val keys = data.optJSONObject("defaultKeyStatistics")
        val profile = data.optJSONObject("assetProfile")
        val financial = data.optJSONObject("financialData")
        val earnings = data.optJSONObject("earnings")
        val earningsHistory = data.optJSONObject("earningsHistory")
        val calendar = data.optJSONObject("calendarEvents")
        val trend = data.optJSONObject("recommendationTrend")
        val holders = data.optJSONObject("majorHoldersBreakdown")
        val insider = data.optJSONObject("insiderTransactions")
        val top = data.optJSONObject("topHoldings")
        val fund = data.optJSONObject("fundProfile")

        val currency = text(price, "currency") ?: text(detail, "currency")
            ?: text(financial, "financialCurrency") ?: text(earnings, "financialCurrency").orEmpty()
        // Statements are reported in their own currency; for London, Johannesburg and Tel Aviv
        // listings it is the major unit while the quote stays in pence, cents or agorot.
        val financialCurrency = text(financial, "financialCurrency") ?: text(earnings, "financialCurrency").orEmpty()
        // Compute the next report once, so the financials and earnings cards never disagree.
        val nextReport = nextReport(earnings, calendar, now)

        return Fundamentals(
            symbol = symbol,
            fetchedAt = now,
            currency = currency,
            financialCurrency = financialCurrency,
            type = text(price, "quoteType").orEmpty(),
            stats = stats(price, detail, keys),
            company = company(profile),
            financials = financials(
                financial, keys, detail, earnings,
                nextReport?.date,
            ),
            dividends = dividends(detail, keys, calendar),
            analysts = analysts(financial, trend),
            ownership = ownership(holders, keys),
            insiderTransactions = insiderTransactions(insider),
            etf = etf(detail, keys, top, fund),
            crypto = crypto(price, detail),
            earnings = earnings(earnings, earningsHistory, calendar, nextReport),
        )
    }

    private fun stats(price: JSONObject?, detail: JSONObject?, keys: JSONObject?): Fundamentals.Stats? {
        val marketCap = raw(price, "marketCap") ?: raw(detail, "marketCap")
        val enterpriseValue = raw(keys, "enterpriseValue")
        val volume = rawLong(detail, "volume")
        val averageVolume = rawLong(detail, "averageVolume")
        val shares = rawLong(keys, "sharesOutstanding") ?: rawLong(price, "sharesOutstanding")
        val floatShares = rawLong(keys, "floatShares")
        val beta = raw(detail, "beta") ?: raw(keys, "beta")
        val sharesShort = rawLong(keys, "sharesShort")
        val shortRatio = raw(keys, "shortRatio")
        val high = raw(detail, "fiftyTwoWeekHigh")
        val low = raw(detail, "fiftyTwoWeekLow")
        if (listOf(marketCap, enterpriseValue, volume, averageVolume, shares, floatShares, beta, sharesShort, shortRatio, high, low)
                .all { it == null }
        ) {
            return null
        }
        return Fundamentals.Stats(
            marketCap = marketCap,
            enterpriseValue = enterpriseValue,
            volume = volume,
            averageVolume3m = averageVolume,
            sharesOutstanding = shares,
            floatShares = floatShares,
            beta = beta,
            sharesShort = sharesShort,
            shortRatio = shortRatio,
            week52High = high,
            week52Low = low,
        )
    }

    private fun company(profile: JSONObject?): Fundamentals.Company? {
        val description = text(profile, "longBusinessSummary")
        val sector = text(profile, "sector")
        val industry = text(profile, "industry")
        val website = text(profile, "website")
        val employees = rawLong(profile, "fullTimeEmployees")
        val country = text(profile, "country")
        if (listOf(description, sector, industry, website, employees, country).all { it == null }) return null
        return Fundamentals.Company(description, sector, industry, website, employees, country)
    }

    private fun financials(
        financial: JSONObject?,
        keys: JSONObject?,
        detail: JSONObject?,
        earnings: JSONObject?,
        nextEarningsDate: Long?,
    ): Fundamentals.Financials? {
        val revenue = raw(financial, "totalRevenue")
        val earningsValue = raw(keys, "netIncomeToCommon")
        val grossProfit = raw(financial, "grossProfits")
        val ebitda = raw(financial, "ebitda")
        val epsTrailing = raw(keys, "trailingEps")
        val epsForward = raw(keys, "forwardEps")
        val peTrailing = raw(detail, "trailingPE")
        val peForward = raw(detail, "forwardPE")
        val grossMargin = raw(financial, "grossMargins")
        val operatingMargin = raw(financial, "operatingMargins")
        val netMargin = raw(financial, "profitMargins")
        val cash = raw(financial, "totalCash")
        val debt = raw(financial, "totalDebt")
        val freeCash = raw(financial, "freeCashflow")
        val revenueGrowth = raw(financial, "revenueGrowth")
        val earningsGrowth = raw(financial, "earningsGrowth")
        val quarterly = periods(earnings, "quarterly")
        val annual = periods(earnings, "yearly")
        if (listOf(
            revenue, earningsValue, grossProfit, ebitda, epsTrailing, epsForward, peTrailing, peForward,
            grossMargin, operatingMargin, netMargin, cash, debt, freeCash, revenueGrowth, earningsGrowth,
            nextEarningsDate,
        ).all { it == null } && quarterly.isEmpty() && annual.isEmpty()
        ) {
            return null
        }
        return Fundamentals.Financials(
            revenue = revenue,
            earnings = earningsValue,
            grossProfit = grossProfit,
            ebitda = ebitda,
            epsTrailing = epsTrailing,
            epsForward = epsForward,
            peTrailing = peTrailing,
            peForward = peForward,
            grossMargin = grossMargin,
            operatingMargin = operatingMargin,
            netMargin = netMargin,
            totalCash = cash,
            totalDebt = debt,
            freeCashFlow = freeCash,
            revenueGrowth = revenueGrowth,
            earningsGrowth = earningsGrowth,
            nextEarningsDate = nextEarningsDate,
            quarterly = quarterly,
            annual = annual,
        )
    }

    private fun periods(earnings: JSONObject?, key: String): List<Fundamentals.Period> {
        val chart = earnings?.optJSONObject("financialsChart")?.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<Fundamentals.Period>(chart.length())
        for (i in 0 until chart.length()) {
            val item = chart.optJSONObject(i) ?: continue
            val revenue = raw(item, "revenue")
            val earningsValue = raw(item, "earnings")
            if (revenue == null && earningsValue == null) continue
            val label = if (item.isNull("date")) "" else item.optString("date")
            out += Fundamentals.Period(label, revenue, earningsValue)
        }
        return out
    }

    private fun dividends(
        detail: JSONObject?,
        keys: JSONObject?,
        calendar: JSONObject?,
    ): Fundamentals.Dividends? {
        val rate = raw(detail, "dividendRate") ?: raw(detail, "trailingAnnualDividendRate")
        val yield = raw(detail, "dividendYield")
        val lastPayment = raw(keys, "lastDividendValue")
        val exDate = date(detail, "exDividendDate") ?: date(calendar, "exDividendDate")
        val payDate = date(calendar, "dividendDate") ?: date(detail, "dividendDate")
        val payout = raw(detail, "payoutRatio")
        if (listOf(rate, yield, lastPayment, exDate, payDate, payout).all { it == null }) return null
        return Fundamentals.Dividends(
            yield = yield,
            rate = rate,
            frequency = FundamentalsRules.frequency(rate, lastPayment),
            lastPayment = lastPayment,
            exDate = exDate,
            payDate = payDate,
            payoutRatio = payout,
        )
    }

    private fun analysts(financial: JSONObject?, trend: JSONObject?): Fundamentals.Analysts? {
        val mean = raw(financial, "recommendationMean")
        val key = text(financial, "recommendationKey")
        val count = raw(financial, "numberOfAnalystOpinions")?.toInt()
        val low = raw(financial, "targetLowPrice")
        val mid = raw(financial, "targetMeanPrice")
        val high = raw(financial, "targetHighPrice")
        val current = trend?.optJSONArray("trend")?.optJSONObject(0)
        val strongBuy = raw(current, "strongBuy")?.toInt()
        val buy = raw(current, "buy")?.toInt()
        val hold = raw(current, "hold")?.toInt()
        val sell = raw(current, "sell")?.toInt()
        val strongSell = raw(current, "strongSell")?.toInt()
        if (listOf(mean, key, count, low, mid, high, strongBuy, buy, hold, sell, strongSell).all { it == null }) return null
        return Fundamentals.Analysts(
            recommendationMean = mean,
            recommendationKey = key,
            count = count,
            targetLow = low,
            targetMean = mid,
            targetHigh = high,
            strongBuy = strongBuy,
            buy = buy,
            hold = hold,
            sell = sell,
            strongSell = strongSell,
        )
    }

    private fun ownership(holders: JSONObject?, keys: JSONObject?): Fundamentals.Ownership? {
        val insiders = raw(holders, "insidersPercentHeld") ?: raw(keys, "heldPercentInsiders")
        val institutions = raw(holders, "institutionsPercentHeld") ?: raw(keys, "heldPercentInstitutions")
        if (insiders == null && institutions == null) return null
        return Fundamentals.Ownership(insiders, institutions)
    }

    private fun insiderTransactions(insider: JSONObject?): List<Fundamentals.InsiderTransaction> {
        val list = insider?.optJSONArray("transactions") ?: return emptyList()
        val out = ArrayList<Fundamentals.InsiderTransaction>(list.length())
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            // Yahoo relays the filer as filerName/filerRelation/transactionText; the shorter
            // names are kept for payloads that still use them.
            val name = text(item, "filerName") ?: text(item, "name") ?: continue
            out += Fundamentals.InsiderTransaction(
                name = name,
                relation = text(item, "filerRelation") ?: text(item, "position") ?: text(item, "relationship"),
                date = date(item, "startDate") ?: date(item, "latestTransDate"),
                shares = rawLong(item, "shares"),
                value = raw(item, "value"),
                text = text(item, "transactionText") ?: text(item, "text") ?: text(item, "transactionDescription"),
            )
        }
        return out
    }

    private fun etf(
        detail: JSONObject?,
        keys: JSONObject?,
        top: JSONObject?,
        fund: JSONObject?,
    ): Fundamentals.Etf? {
        val assets = raw(keys, "totalAssets")
        // Fund facts only exist for funds; a dividend yield on its own is not evidence of one.
        if (fund == null && top == null && assets == null) return null
        val fees = fund?.optJSONObject("feesExpensesInvestment")
        val expenseRatio = raw(fees, "netExpRatio") ?: raw(fees, "annualReportExpenseRatio")
            ?: raw(fees, "grossExpRatio")
        val yield = raw(detail, "yield") ?: raw(detail, "dividendYield")
            ?: raw(detail, "trailingAnnualDividendYield")
        val holdings = holdings(top)
        val sectors = sectorWeights(top)
        return Fundamentals.Etf(
            expenseRatio = expenseRatio,
            totalAssets = assets,
            yield = yield,
            topHoldings = holdings,
            sectorWeights = sectors,
            stockWeight = raw(top, "stockPosition"),
        )
    }

    private fun holdings(top: JSONObject?): List<Fundamentals.HoldingWeight> {
        val list = top?.optJSONArray("holdings") ?: return emptyList()
        val out = ArrayList<Fundamentals.HoldingWeight>(list.length())
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val symbol = text(item, "symbol") ?: continue
            out += Fundamentals.HoldingWeight(
                symbol = symbol,
                name = text(item, "holdingName"),
                weight = raw(item, "holdingPercent"),
            )
        }
        return out
    }

    /** Each sector weight is an object with a single sector key, e.g. {"technology":{"raw":0.3}}. */
    private fun sectorWeights(top: JSONObject?): List<Fundamentals.SectorWeight> {
        val list = top?.optJSONArray("sectorWeightings") ?: return emptyList()
        val out = ArrayList<Fundamentals.SectorWeight>(list.length())
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val sector = item.keys().asSequence().firstOrNull { item.optJSONObject(it) != null }
                ?: item.keys().asSequence().firstOrNull()
                ?: continue
            out += Fundamentals.SectorWeight(sector, raw(item, sector))
        }
        return out.sortedByDescending { it.weight ?: Double.NEGATIVE_INFINITY }
    }

    private fun crypto(price: JSONObject?, detail: JSONObject?): Fundamentals.Crypto? {
        val supply = raw(detail, "circulatingSupply")
        val volume = raw(detail, "volume24Hr")
        // A market cap alone is not crypto-specific: every instrument has one. Supply or a
        // 24-hour volume only appears for coins.
        if (supply == null && volume == null) return null
        val marketCap = raw(detail, "marketCap") ?: raw(price, "marketCap")
        return Fundamentals.Crypto(circulatingSupply = supply, marketCap = marketCap, volume24h = volume)
    }

    /**
     * Earnings estimates and surprise history from the earnings, earningsHistory and
     * calendarEvents modules. ETFs, indices and crypto carry none, so the result is null and
     * the card stays hidden. The next report date and EPS estimate come from [nextReport], the
     * same earliest-upcoming rule the financials card uses. History merges earningsChart.quarterly
     * with earningsHistory.history by quarter-end date, because either module can be partial.
     */
    private fun earnings(
        earnings: JSONObject?,
        earningsHistory: JSONObject?,
        calendar: JSONObject?,
        nextReport: NextReport?,
    ): Fundamentals.Earnings? {
        val chart = earnings?.optJSONObject("earningsChart")
        val calendarEarnings = calendar?.optJSONObject("earnings")
        val nextDate = nextReport?.date
        val nextEstimateFlag = nextReport?.estimate ?: false
        val nextEstimate = raw(calendarEarnings, "earningsAverage")
            ?: raw(chart, "currentQuarterEstimate")
        // The two modules describe overlapping quarters: merge by quarter-end date, fill the
        // figures one source leaves out from the other, and keep the four newest reports.
        val history = mergeQuarters(
            quarterHistory(chart?.optJSONArray("quarterly")),
            historyModule(earningsHistory?.optJSONArray("history")),
        )
        if (nextDate == null && nextEstimate == null && history.isEmpty()) return null
        return Fundamentals.Earnings(
            nextDate = nextDate,
            nextDateEstimate = nextEstimateFlag,
            nextEpsEstimate = nextEstimate,
            history = history,
        )
    }

    /** One quarter while the two modules are merged; [key] is its quarter-end epoch millis. */
    private data class QuarterRow(
        val key: Long?,
        val index: Int,
        val label: String,
        val actual: Double?,
        val estimate: Double?,
        val surprise: Double?,
        val currency: String,
        val fromChart: Boolean,
    )

    /** earningsChart.quarterly: date label, actual/estimate EPS and a percentage-point surprise. */
    private fun quarterHistory(array: JSONArray?): List<QuarterRow> {
        if (array == null) return emptyList()
        val out = ArrayList<QuarterRow>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val label = text(item, "date") ?: continue
            out += QuarterRow(
                key = date(item, "periodEndDate"),
                index = i,
                label = label,
                actual = raw(item, "actual"),
                estimate = raw(item, "estimate"),
                // surprisePct is a plain string ("6.34") already in percentage points.
                surprise = numberOrText(item, "surprisePct"),
                currency = "",
                fromChart = true,
            )
        }
        return out
    }

    /**
     * earningsHistory.history: quarter-end date, epsActual, epsEstimate, surprisePercent and its
     * own currency. surprisePercent is a fraction here (0.0452 is 4.52%), unlike earningsChart.
     */
    private fun historyModule(array: JSONArray?): List<QuarterRow> {
        if (array == null) return emptyList()
        val out = ArrayList<QuarterRow>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val label = textOrFormatted(item, "quarter") ?: textOrFormatted(item, "period") ?: continue
            out += QuarterRow(
                key = epochMillis(item.opt("quarter")),
                index = i,
                label = label,
                actual = raw(item, "epsActual"),
                estimate = raw(item, "epsEstimate"),
                surprise = raw(item, "surprisePercent")?.times(100.0),
                currency = text(item, "currency").orEmpty(),
                fromChart = false,
            )
        }
        return out
    }

    /** Merges both modules by quarter-end date and returns the four newest reports, oldest first. */
    private fun mergeQuarters(chart: List<QuarterRow>, history: List<QuarterRow>): List<Fundamentals.Quarter> {
        val merged = LinkedHashMap<String, QuarterRow>()
        (chart + history).forEach { row ->
            val key = row.key?.let { "k$it" } ?: "l${row.label}"
            val existing = merged[key]
            merged[key] = if (existing == null) row else combineQuarters(existing, row)
        }
        // Rows without a quarter-end date cannot be ordered, so they are only used to fill in
        // when fewer than four dated quarters exist; they must never evict a dated one.
        val keyed = merged.values.filter { it.key != null }.sortedBy { it.key!! }
        val keyless = merged.values.filter { it.key == null }.sortedBy { it.index }
        val newest = if (keyed.size >= 4) keyed.takeLast(4)
        else keyed + keyless.take(4 - keyed.size)
        return newest.map {
            Fundamentals.Quarter(it.label, it.actual, it.estimate, it.surprise, it.currency)
        }
    }

    /** Prefers the chart's figures, fills what it omits from the history row, keeps its currency. */
    private fun combineQuarters(a: QuarterRow, b: QuarterRow): QuarterRow {
        val primary = when {
            a.fromChart -> a
            b.fromChart -> b
            else -> a
        }
        val secondary = if (primary === a) b else a
        return primary.copy(
            key = primary.key ?: secondary.key,
            actual = primary.actual ?: secondary.actual,
            estimate = primary.estimate ?: secondary.estimate,
            surprise = primary.surprise ?: secondary.surprise,
            currency = primary.currency.ifBlank { secondary.currency },
        )
    }

    /** A text field that Yahoo may send as a plain string or as a {raw, fmt} object. */
    private fun textOrFormatted(o: JSONObject?, key: String): String? {
        if (o == null || o.isNull(key)) return null
        return when (val value = o.opt(key)) {
            is JSONObject -> value.optString("fmt").takeIf { it.isNotBlank() }
                ?: value.opt("raw")?.toString()?.takeIf { it.isNotBlank() }
            is String -> value.takeIf { it.isNotBlank() }
            is Number -> value.toString()
            else -> null
        }
    }

    /** A numeric field that Yahoo sometimes sends as a formatted string: "6.34" or 6.34. */
    private fun numberOrText(o: JSONObject?, key: String): Double? {
        if (o == null || o.isNull(key)) return null
        return when (val value = o.opt(key)) {
            is JSONObject -> if (value.isNull("raw")) null else value.optDouble("raw", Double.NaN).takeIf { it.isFinite() }
            is Number -> value.toDouble().takeIf { it.isFinite() }
            is String -> value.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
            else -> null
        }
    }

    /** One upcoming report; the estimate flag belongs to the source that supplied [date]. */
    private data class NextReport(val date: Long, val estimate: Boolean)

    /**
     * The earliest upcoming report across the earnings module (earningsChart/earnings) and
     * calendarEvents. Expired dates are dropped. On a tie calendarEvents wins as the confirmed
     * source. Both the financials and earnings cards read this one value, so they never show
     * different dates for the same stock.
     */
    private fun nextReport(earnings: JSONObject?, calendar: JSONObject?, now: Long): NextReport? {
        val chart = earnings?.optJSONObject("earningsChart")
        val calendarEarnings = calendar?.optJSONObject("earnings")
        fun report(dates: List<Long>, estimate: Boolean): NextReport? =
            dates.filter { it > now }.minOrNull()?.let { NextReport(it, estimate) }
        val fromCalendar = report(
            dates(calendarEarnings?.optJSONArray("earningsDate")),
            calendarEarnings?.optBoolean("isEarningsDateEstimate", false) ?: false,
        )
        val fromChart = report(
            dates(chart?.optJSONArray("earningsDate")) +
                dates(earnings?.optJSONObject("earnings")?.optJSONArray("earningsDate")),
            chart?.optBoolean("isEarningsDateEstimate", false) ?: false,
        )
        return listOfNotNull(fromCalendar, fromChart).minByOrNull { it.date }
    }

    private fun dates(array: JSONArray?): List<Long> {
        if (array == null) return emptyList()
        val out = ArrayList<Long>(array.length())
        for (i in 0 until array.length()) {
            val value = epochMillis(array.opt(i)) ?: continue
            out += value
        }
        return out
    }

    private fun epochMillis(value: Any?): Long? {
        val seconds = when (value) {
            is JSONObject -> if (value.isNull("raw")) null else value.optDouble("raw", Double.NaN).takeIf { it.isFinite() }
            is Number -> value.toDouble().takeIf { it.isFinite() }
            else -> null
        } ?: return null
        if (seconds <= 0.0) return null
        return (seconds * MILLIS_PER_SECOND).toLong()
    }

    private fun date(o: JSONObject?, key: String): Long? =
        if (o == null || o.isNull(key)) null else epochMillis(o.opt(key))

    private fun raw(o: JSONObject?, key: String): Double? {
        if (o == null || o.isNull(key)) return null
        return when (val value = o.opt(key)) {
            is JSONObject -> if (value.isNull("raw")) null else value.optDouble("raw", Double.NaN).takeIf { it.isFinite() }
            is Number -> value.toDouble().takeIf { it.isFinite() }
            else -> null
        }
    }

    private fun rawLong(o: JSONObject?, key: String): Long? = raw(o, key)?.toLong()?.takeIf { it > 0L }

    private fun text(o: JSONObject?, key: String): String? =
        if (o == null || o.isNull(key)) null else o.optString(key).takeIf { it.isNotBlank() }
}
