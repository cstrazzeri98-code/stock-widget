package io.github.sebytzr16.stockwidget.core.fundamentals

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Hand-written JSON for the cached fundamentals in market.json, in the same style as
 * [io.github.sebytzr16.stockwidget.core.Codec]: no reflection and no serialization library.
 * Absent fields stay absent, so a snapshot written by a newer build keeps decoding here and
 * one unreadable entry never discards the others (user data is stored elsewhere).
 */
object FundamentalsCodec {

    fun encodeAll(values: Map<String, Fundamentals>): JSONObject = JSONObject().apply {
        values.forEach { (symbol, fundamentals) -> put(symbol, encode(fundamentals)) }
    }

    fun decodeAll(o: JSONObject?): Map<String, Fundamentals> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, Fundamentals>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val symbol = keys.next()
            val value = o.optJSONObject(symbol) ?: continue
            val decoded = try {
                decode(symbol, value)
            } catch (_: JSONException) {
                null
            }
            if (decoded != null) out[symbol] = decoded
        }
        return out
    }

    fun encode(f: Fundamentals): JSONObject = JSONObject()
        .put("t", f.fetchedAt)
        .putText("cur", f.currency)
        .putText("fcur", f.financialCurrency)
        .putText("ty", f.type)
        .also { o ->
            f.stats?.let { o.put("st", encodeStats(it)) }
            f.company?.let { o.put("co", encodeCompany(it)) }
            f.financials?.let { o.put("fi", encodeFinancials(it)) }
            f.dividends?.let { o.put("di", encodeDividends(it)) }
            f.analysts?.let { o.put("an", encodeAnalysts(it)) }
            f.ownership?.let { o.put("ow", encodeOwnership(it)) }
            f.etf?.let { o.put("et", encodeEtf(it)) }
            f.crypto?.let { o.put("cr", encodeCrypto(it)) }
            f.earnings?.let { o.put("ea", encodeEarnings(it)) }
            if (f.insiderTransactions.isNotEmpty()) {
                o.put("in", JSONArray().apply {
                    f.insiderTransactions.forEach { put(encodeInsider(it)) }
                })
            }
        }

    fun decode(symbol: String, o: JSONObject): Fundamentals? {
        val fetchedAt = o.optLong("t", 0L)
        if (fetchedAt <= 0L) return null
        return Fundamentals(
            symbol = symbol,
            fetchedAt = fetchedAt,
            currency = o.optString("cur"),
            // Cached entries from before this field existed simply carry no statement currency.
            financialCurrency = o.optString("fcur"),
            type = o.optString("ty"),
            stats = o.optJSONObject("st")?.let(::decodeStats),
            company = o.optJSONObject("co")?.let(::decodeCompany),
            financials = o.optJSONObject("fi")?.let(::decodeFinancials),
            dividends = o.optJSONObject("di")?.let(::decodeDividends),
            analysts = o.optJSONObject("an")?.let(::decodeAnalysts),
            ownership = o.optJSONObject("ow")?.let(::decodeOwnership),
            insiderTransactions = decodeInsiders(o.optJSONArray("in")),
            etf = o.optJSONObject("et")?.let(::decodeEtf),
            crypto = o.optJSONObject("cr")?.let(::decodeCrypto),
            earnings = o.optJSONObject("ea")?.let(::decodeEarnings),
        )
    }

    private fun encodeStats(s: Fundamentals.Stats) = JSONObject()
        .putNum("cap", s.marketCap)
        .putNum("ev", s.enterpriseValue)
        .putCount("vol", s.volume)
        .putCount("avgVol", s.averageVolume3m)
        .putCount("shares", s.sharesOutstanding)
        .putCount("float", s.floatShares)
        .putNum("beta", s.beta)
        .putCount("short", s.sharesShort)
        .putNum("shortRatio", s.shortRatio)
        .putNum("hi52", s.week52High)
        .putNum("lo52", s.week52Low)

    private fun decodeStats(o: JSONObject) = Fundamentals.Stats(
        marketCap = num(o, "cap"),
        enterpriseValue = num(o, "ev"),
        volume = count(o, "vol"),
        averageVolume3m = count(o, "avgVol"),
        sharesOutstanding = count(o, "shares"),
        floatShares = count(o, "float"),
        beta = num(o, "beta"),
        sharesShort = count(o, "short"),
        shortRatio = num(o, "shortRatio"),
        week52High = num(o, "hi52"),
        week52Low = num(o, "lo52"),
    )

    private fun encodeCompany(c: Fundamentals.Company) = JSONObject()
        .putText("desc", c.description)
        .putText("sector", c.sector)
        .putText("industry", c.industry)
        .putText("web", c.website)
        .putCount("emp", c.employees)
        .putText("country", c.country)

    private fun decodeCompany(o: JSONObject) = Fundamentals.Company(
        description = text(o, "desc"),
        sector = text(o, "sector"),
        industry = text(o, "industry"),
        website = text(o, "web"),
        employees = count(o, "emp"),
        country = text(o, "country"),
    )

    private fun encodeFinancials(f: Fundamentals.Financials) = JSONObject()
        .putNum("rev", f.revenue)
        .putNum("ern", f.earnings)
        .putNum("gp", f.grossProfit)
        .putNum("ebitda", f.ebitda)
        .putNum("eps", f.epsTrailing)
        .putNum("epsFwd", f.epsForward)
        .putNum("pe", f.peTrailing)
        .putNum("peFwd", f.peForward)
        .putNum("gm", f.grossMargin)
        .putNum("om", f.operatingMargin)
        .putNum("nm", f.netMargin)
        .putNum("cash", f.totalCash)
        .putNum("debt", f.totalDebt)
        .putNum("fcf", f.freeCashFlow)
        .putNum("revG", f.revenueGrowth)
        .putNum("ernG", f.earningsGrowth)
        .putCount("next", f.nextEarningsDate)
        .also { o ->
            if (f.quarterly.isNotEmpty()) o.put("q", encodePeriods(f.quarterly))
            if (f.annual.isNotEmpty()) o.put("y", encodePeriods(f.annual))
        }

    private fun decodeFinancials(o: JSONObject) = Fundamentals.Financials(
        revenue = num(o, "rev"),
        earnings = num(o, "ern"),
        grossProfit = num(o, "gp"),
        ebitda = num(o, "ebitda"),
        epsTrailing = num(o, "eps"),
        epsForward = num(o, "epsFwd"),
        peTrailing = num(o, "pe"),
        peForward = num(o, "peFwd"),
        grossMargin = num(o, "gm"),
        operatingMargin = num(o, "om"),
        netMargin = num(o, "nm"),
        totalCash = num(o, "cash"),
        totalDebt = num(o, "debt"),
        freeCashFlow = num(o, "fcf"),
        revenueGrowth = num(o, "revG"),
        earningsGrowth = num(o, "ernG"),
        nextEarningsDate = timestamp(o, "next"),
        quarterly = decodePeriods(o.optJSONArray("q")),
        annual = decodePeriods(o.optJSONArray("y")),
    )

    private fun encodePeriods(periods: List<Fundamentals.Period>) = JSONArray().apply {
        periods.forEach { put(JSONObject().put("l", it.label).putNum("r", it.revenue).putNum("e", it.earnings)) }
    }

    private fun decodePeriods(array: JSONArray?): List<Fundamentals.Period> {
        if (array == null) return emptyList()
        val out = ArrayList<Fundamentals.Period>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            out += Fundamentals.Period(item.optString("l"), num(item, "r"), num(item, "e"))
        }
        return out
    }

    private fun encodeDividends(d: Fundamentals.Dividends) = JSONObject()
        .putNum("yield", d.yield)
        .putNum("rate", d.rate)
        .put("freq", d.frequency.name)
        .putNum("last", d.lastPayment)
        .putCount("ex", d.exDate)
        .putCount("pay", d.payDate)
        .putNum("payout", d.payoutRatio)

    private fun decodeDividends(o: JSONObject) = Fundamentals.Dividends(
        yield = num(o, "yield"),
        rate = num(o, "rate"),
        frequency = enumValues<DividendFrequency>().firstOrNull { it.name == o.optString("freq") }
            ?: DividendFrequency.UNKNOWN,
        lastPayment = num(o, "last"),
        exDate = timestamp(o, "ex"),
        payDate = timestamp(o, "pay"),
        payoutRatio = num(o, "payout"),
    )

    private fun encodeAnalysts(a: Fundamentals.Analysts) = JSONObject()
        .putNum("mean", a.recommendationMean)
        .putText("key", a.recommendationKey)
        .putCount("count", a.count?.toLong())
        .putNum("lo", a.targetLow)
        .putNum("mid", a.targetMean)
        .putNum("hi", a.targetHigh)
        .putCount("sb", a.strongBuy?.toLong())
        .putCount("buy", a.buy?.toLong())
        .putCount("hold", a.hold?.toLong())
        .putCount("sell", a.sell?.toLong())
        .putCount("ss", a.strongSell?.toLong())

    private fun decodeAnalysts(o: JSONObject) = Fundamentals.Analysts(
        recommendationMean = num(o, "mean"),
        recommendationKey = text(o, "key"),
        count = count(o, "count")?.toInt(),
        targetLow = num(o, "lo"),
        targetMean = num(o, "mid"),
        targetHigh = num(o, "hi"),
        strongBuy = count(o, "sb")?.toInt(),
        buy = count(o, "buy")?.toInt(),
        hold = count(o, "hold")?.toInt(),
        sell = count(o, "sell")?.toInt(),
        strongSell = count(o, "ss")?.toInt(),
    )

    private fun encodeOwnership(w: Fundamentals.Ownership) = JSONObject()
        .putNum("ins", w.insiders)
        .putNum("inst", w.institutions)

    private fun decodeOwnership(o: JSONObject) = Fundamentals.Ownership(
        insiders = num(o, "ins"),
        institutions = num(o, "inst"),
    )

    private fun encodeInsider(t: Fundamentals.InsiderTransaction) = JSONObject()
        .put("name", t.name)
        .putText("rel", t.relation)
        .putCount("date", t.date)
        .putCount("shares", t.shares)
        .putNum("value", t.value)
        .putText("text", t.text)
        .putText("src", t.source)

    private fun decodeInsiders(array: JSONArray?): List<Fundamentals.InsiderTransaction> {
        if (array == null) return emptyList()
        val out = ArrayList<Fundamentals.InsiderTransaction>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = text(item, "name") ?: continue
            out += Fundamentals.InsiderTransaction(
                name = name,
                relation = text(item, "rel"),
                date = timestamp(item, "date"),
                shares = count(item, "shares"),
                value = num(item, "value"),
                text = text(item, "text"),
                source = text(item, "src") ?: Fundamentals.InsiderTransaction.SOURCE,
            )
        }
        return out
    }

    private fun encodeEtf(e: Fundamentals.Etf) = JSONObject()
        .putNum("er", e.expenseRatio)
        .putNum("aum", e.totalAssets)
        .putNum("yield", e.yield)
        .putNum("stocks", e.stockWeight)
        .also { o ->
            if (e.topHoldings.isNotEmpty()) {
                o.put("hold", JSONArray().apply {
                    e.topHoldings.forEach { h -> put(JSONObject().put("s", h.symbol).putText("n", h.name).putNum("w", h.weight)) }
                })
            }
            if (e.sectorWeights.isNotEmpty()) {
                o.put("sectors", JSONArray().apply {
                    e.sectorWeights.forEach { s -> put(JSONObject().put("s", s.sector).putNum("w", s.weight)) }
                })
            }
        }

    private fun decodeEtf(o: JSONObject) = Fundamentals.Etf(
        expenseRatio = num(o, "er"),
        totalAssets = num(o, "aum"),
        yield = num(o, "yield"),
        topHoldings = holdings(o.optJSONArray("hold")),
        sectorWeights = sectorWeights(o.optJSONArray("sectors")),
        stockWeight = num(o, "stocks"),
    )

    private fun holdings(array: JSONArray?): List<Fundamentals.HoldingWeight> {
        if (array == null) return emptyList()
        val out = ArrayList<Fundamentals.HoldingWeight>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val symbol = text(item, "s") ?: continue
            out += Fundamentals.HoldingWeight(symbol, text(item, "n"), num(item, "w"))
        }
        return out
    }

    private fun sectorWeights(array: JSONArray?): List<Fundamentals.SectorWeight> {
        if (array == null) return emptyList()
        val out = ArrayList<Fundamentals.SectorWeight>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val sector = text(item, "s") ?: continue
            out += Fundamentals.SectorWeight(sector, num(item, "w"))
        }
        return out
    }

    private fun encodeCrypto(c: Fundamentals.Crypto) = JSONObject()
        .putNum("supply", c.circulatingSupply)
        .putNum("cap", c.marketCap)
        .putNum("vol24", c.volume24h)

    private fun decodeCrypto(o: JSONObject) = Fundamentals.Crypto(
        circulatingSupply = num(o, "supply"),
        marketCap = num(o, "cap"),
        volume24h = num(o, "vol24"),
    )

    private fun encodeEarnings(e: Fundamentals.Earnings) = JSONObject()
        .putCount("next", e.nextDate)
        .putOpt("est", true.takeIf { e.nextDateEstimate })
        .putNum("eps", e.nextEpsEstimate)
        .also { o ->
            if (e.history.isNotEmpty()) {
                o.put("q", JSONArray().apply { e.history.forEach { put(encodeQuarter(it)) } })
            }
        }

    private fun decodeEarnings(o: JSONObject) = Fundamentals.Earnings(
        nextDate = timestamp(o, "next"),
        nextDateEstimate = o.optBoolean("est", false),
        nextEpsEstimate = num(o, "eps"),
        history = decodeQuarters(o.optJSONArray("q")),
    )

    private fun encodeQuarter(q: Fundamentals.Quarter) = JSONObject()
        .put("l", q.label)
        .putNum("a", q.actualEps)
        .putNum("e", q.estimateEps)
        .putNum("s", q.surprisePercent)
        // Absent for older snapshots and for quarters without a currency of their own.
        .putText("cur", q.currency)

    private fun decodeQuarters(array: JSONArray?): List<Fundamentals.Quarter> {
        if (array == null) return emptyList()
        val out = ArrayList<Fundamentals.Quarter>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            out += Fundamentals.Quarter(
                item.optString("l"), num(item, "a"), num(item, "e"), num(item, "s"), text(item, "cur").orEmpty(),
            )
        }
        return out
    }

    private fun JSONObject.putNum(key: String, value: Double?): JSONObject {
        if (value != null && value.isFinite()) put(key, value)
        return this
    }

    private fun JSONObject.putCount(key: String, value: Long?): JSONObject {
        if (value != null) put(key, value)
        return this
    }

    private fun JSONObject.putText(key: String, value: String?): JSONObject {
        if (!value.isNullOrBlank()) put(key, value)
        return this
    }

    private fun num(o: JSONObject, key: String): Double? =
        if (!o.has(key) || o.isNull(key)) null else o.optDouble(key, Double.NaN).takeIf { it.isFinite() }

    private fun count(o: JSONObject, key: String): Long? = num(o, key)?.toLong()?.takeIf { it >= 0L }

    /** Epoch millis; zero means "unknown" and decodes as null rather than 1970. */
    private fun timestamp(o: JSONObject, key: String): Long? = num(o, key)?.toLong()?.takeIf { it > 0L }

    private fun text(o: JSONObject, key: String): String? =
        if (!o.has(key) || o.isNull(key)) null else o.optString(key).takeIf { it.isNotBlank() }
}
