package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfigCodec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Hand-written JSON for what the app persists; no reflection, so R8 can shrink freely. */
object Codec {

    fun encodeUser(u: UserData): String = JSONObject().apply {
        put("v", 1)
        put("items", JSONArray().apply {
            u.items.forEach { put(JSONObject().put("s", it.symbol).put("n", it.name).put("p", it.pinned)) }
        })
        // Named lists of symbol references; "items" above stays the per-symbol data and its
        // order, so a downgrade still shows the same watchlist.
        put("watchlists", JSONArray().apply {
            u.watchlists.forEach { w ->
                put(JSONObject().put("id", w.id).put("n", w.name).put("s", JSONArray().apply { w.symbols.forEach { put(it) } }))
            }
        })
        put("active", u.activeWatchlistId)
        put("holdings", JSONObject().apply {
            u.holdings.filterValues { it.isSnapshotHolding }.forEach { (s, h) ->
                put(s, JSONObject().put("q", h.shares).put("c", h.avgCost)
                    .putOpt("quantityExact", h.quantityExact?.toString())
                    .putOpt("averageCostExact", h.averageCostExact?.toString())
                    .putOpt("currency", h.costCurrency.takeIf { it.isNotBlank() })
                    .putOpt("containsEstimates", true.takeIf { h.containsEstimates })
                    .putOpt("hasInconsistency", true.takeIf { h.hasInconsistency }))
            }
        })
        put("alerts", JSONArray().apply {
            u.alerts.forEach {
                put(
                    JSONObject().put("id", it.id).put("s", it.symbol).put("k", it.kind.name)
                        .put("v", it.value).put("on", it.enabled).putOpt("d", it.lastFiredDay)
                )
            }
        })
        put("notes", JSONObject().apply { u.notes.forEach { (s, n) -> put(s, n) } })
        put("widgets", JSONObject().apply {
            u.widgets.forEach { (id, symbols) -> put(id.toString(), JSONArray().apply { symbols.forEach { put(it) } }) }
        })
        put("settings", encodeSettings(u.settings))
        put("wthemes", JSONObject().apply { u.widgetThemes.forEach { (id, t) -> put(id.toString(), t.name) } })
        // Versioned configs supersede "widgets"/"wthemes"; both legacy keys are still written
        // above for one release so a downgrade keeps showing the same widgets. Raw entries from
        // a newer app version go last so they are written back exactly as they arrived.
        put("widgetConfigs", JSONObject().apply {
            u.widgetConfigs.forEach { (id, config) -> put(id.toString(), WidgetConfigCodec.encode(config)) }
            u.widgetConfigsRaw.forEach { (id, raw) -> put(id.toString(), JSONObject(raw)) }
        })
    }.toString()

    fun decodeUser(json: String): UserData {
        val o = JSONObject(json)
        val items = o.optJSONArray("items").objects().mapNotNull { i ->
            val s = i.optString("s").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            WatchItem(s, i.optString("n", s), i.optBoolean("p", false))
        }.distinctBy { it.symbol }
        // Files from 1.1.2 and earlier have no "watchlists": they migrate to one default list
        // with the item order. Unknown symbols and duplicate list ids are tolerated.
        val storedLists = o.optJSONArray("watchlists")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { w ->
                val symbols = w.optJSONArray("s")
                Watchlist(
                    id = w.optString("id"),
                    name = w.optString("n"),
                    symbols = if (symbols == null) emptyList()
                    else (0 until symbols.length()).mapNotNull { symbols.optString(it).takeIf { s -> s.isNotBlank() } },
                )
            }
        }
        val (watchlists, activeWatchlistId) = normalizeWatchlists(
            storedLists,
            items,
            o.optString("active").takeIf { it.isNotBlank() },
        )
        // A list that references a symbol without a watch item (an older or hand-edited file)
        // keeps the reference and gets a bare item, so the stock stays visible and editable.
        val listedItems = itemsWithListedSymbols(items, watchlists)
        val holdings = o.optJSONObject("holdings").entries { s, v ->
            (v as? JSONObject)?.let {
                Holding(
                    it.optDouble("q", 0.0), it.optDouble("c", 0.0),
                    it.optString("quantityExact").toBigDecimalOrNull(),
                    it.optString("averageCostExact").toBigDecimalOrNull(),
                    it.optString("currency"),
                    it.optBoolean("containsEstimates"),
                    it.optBoolean("hasInconsistency"),
                )
            }
                ?.takeIf { it.isSnapshotHolding }?.let { s to it }
        }.toMap()
        val alerts = o.optJSONArray("alerts").objects().mapNotNull { a ->
            val kind = enumOr(a.optString("k"), AlertKind.ABOVE)
            val s = a.optString("s").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PriceAlert(
                id = a.optLong("id", 0L),
                symbol = s,
                kind = kind,
                value = a.optDouble("v", 0.0),
                enabled = a.optBoolean("on", true),
                lastFiredDay = if (a.isNull("d")) null else a.optString("d"),
            )
        }
        val notes = o.optJSONObject("notes").entries { s, v -> (v as? String)?.let { s to it } }.toMap()
        val widgets = o.optJSONObject("widgets").entries { id, v ->
            val list = (v as? JSONArray)?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } } }
            id.toIntOrNull()?.let { key -> list?.let { key to it } }
        }.toMap()
        val widgetThemes = o.optJSONObject("wthemes").entries { id, v ->
            id.toIntOrNull()?.let { key -> (v as? String)?.let { key to enumOr(it, WidgetTheme.SYSTEM) } }
        }.toMap()
        val rawConfigs = LinkedHashMap<Int, String>()
        val decodedConfigs = LinkedHashMap<Int, WidgetConfig>()
        val configObject = o.optJSONObject("widgetConfigs")
        if (configObject != null) {
            decodedConfigs += configObject.entries { id, v ->
                val key = id.toIntOrNull() ?: return@entries null
                val config = v as? JSONObject ?: return@entries null
                if (WidgetConfigCodec.isFutureVersion(config)) {
                    // A newer app owns this widget's config; keep its JSON untouched.
                    rawConfigs[key] = config.toString()
                    null
                } else {
                    val decoded = try {
                        WidgetConfigCodec.decode(key, config)
                    } catch (_: JSONException) {
                        null
                    }
                    if (decoded == null) {
                        // Never drop an entry this build cannot read: a later version may
                        // understand it, so it is written back verbatim on every save.
                        rawConfigs[key] = config.toString()
                        null
                    } else {
                        key to decoded
                    }
                }
            }
        }
        // Pre-config widgets keep their kind as LEGACY_UNKNOWN until the launcher reports it.
        // Legacy ids missing from a present "widgetConfigs" (an upgrade where only some
        // widgets were placed before configs existed) are backfilled instead of lost.
        val legacy = WidgetConfigCodec.migrateLegacy(widgets, widgetThemes)
        val widgetConfigs = legacy.filterKeys { it !in decodedConfigs && it !in rawConfigs } + decodedConfigs
        return UserData(
            listedItems, holdings, alerts, notes, widgets, decodeSettings(o.optJSONObject("settings")), widgetThemes,
            widgetConfigs, rawConfigs, watchlists, activeWatchlistId,
        )
    }

    private val Holding.isSnapshotHolding: Boolean
        get() = shares > 0.0 || (shares == 0.0 && (containsEstimates || hasInconsistency))

    fun encodeMarket(m: MarketData): String = JSONObject().apply {
        put("v", 3)
        put("quotes", JSONObject().apply { m.quotes.forEach { (s, q) -> put(s, encodeQuote(q)) } })
        put("fx", JSONObject().apply { m.fx.forEach { (k, r) -> if (r.isFinite()) put(k, r) } })
        put("ok", m.lastSuccess)
        put("try", m.lastAttempt)
        putOpt("err", m.lastError)
        put("movers", JSONObject().apply { m.movers.forEach { (k, s) -> put(k, encodeMovers(s)) } })
    }.toString()

    fun decodeMarket(json: String): MarketData {
        val o = JSONObject(json)
        val legacy = o.optInt("v", 1) < 2
        val quotes = o.optJSONObject("quotes").entries { symbol, value ->
            val quote = value as? JSONObject ?: return@entries null
            if (symbol.isBlank()) return@entries null
            try {
                symbol to decodeQuote(symbol, quote, legacy)
            } catch (_: JSONException) {
                null
            }
        }.toMap()
        val fx = o.optJSONObject("fx").entries { k, v -> (v as? Number)?.toDouble()?.let { k to it } }.toMap()
        val movers = o.optJSONObject("movers").entries { _, v ->
            val snap = v as? JSONObject ?: return@entries null
            try {
                decodeMovers(snap)
            } catch (_: JSONException) {
                null
            }
        }.associateBy { moversKey(it.region, it.category) }
        return MarketData(
            quotes = quotes,
            fx = fx,
            lastSuccess = o.optLong("ok", 0L),
            lastAttempt = o.optLong("try", 0L),
            lastError = if (o.isNull("err")) null else o.optString("err"),
            movers = movers,
        )
    }

    private fun encodeMovers(s: MoversSnapshot) = JSONObject().apply {
        put("r", s.region.name)
        put("c", s.category.name)
        put("t", s.fetchedAt)
        put("u", s.universeLabel)
        put("i", JSONArray().apply {
            s.items.forEach { m ->
                put(
                    JSONObject().put("s", m.symbol)
                        .putOpt("n", m.name)
                        .putOpt("p", m.price?.takeIf { it.isFinite() && it > 0.0 })
                        .putOpt("ch", m.changePct?.takeIf { it.isFinite() })
                        .putOpt("v", m.volume?.takeIf { it > 0L }),
                )
            }
        })
    }

    private fun decodeMovers(o: JSONObject): MoversSnapshot? {
        val region = enumValues<MoverRegion>().firstOrNull { it.name == o.optString("r") } ?: return null
        val category = enumValues<MoverCategory>().firstOrNull { it.name == o.optString("c") } ?: return null
        val array = o.optJSONArray("i")
        val items = ArrayList<Mover>()
        for (i in 0 until (array?.length() ?: 0)) {
            val m = array?.optJSONObject(i) ?: continue
            val symbol = m.optString("s").takeIf { it.isNotBlank() } ?: continue
            items += Mover(
                symbol = symbol,
                name = if (m.isNull("n")) null else m.optString("n").takeIf { it.isNotBlank() },
                price = if (m.isNull("p")) null else m.optDouble("p", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                changePct = if (m.isNull("ch")) null else m.optDouble("ch", Double.NaN).takeIf { it.isFinite() },
                volume = if (m.isNull("v")) null else m.getLong("v").takeIf { it > 0L },
                category = category,
            )
        }
        return MoversSnapshot(region, category, items, o.optLong("t", 0L), o.optString("u", region.universeLabel))
    }

    private fun encodeSettings(s: Settings) = JSONObject()
        .put("theme", s.theme.name)
        .put("black", s.pureBlack)
        .put("dynamic", s.dynamicColor)
        .put("every", s.refreshMinutes)
        .put("open", s.onlyWhenOpen)
        .put("ext", s.extendedHours)
        .put("alerts", s.alertsEnabled)
        .put("home", s.homeCurrency)
        .put("sort", s.sort.name)
        .put("indices", JSONArray().apply { s.indices.forEach { put(it) } })
        .put("ticker", s.indexTickerEnabled)
        .put("tickerSpeed", s.indexTickerSpeed.name)
        .put("movers", s.moversEnabled)
        .put("moversRegion", s.moversRegion.name)
        .put("moversCategories", JSONArray().apply { s.moversCategories.forEach { put(it.name) } })

    private fun decodeSettings(o: JSONObject?): Settings {
        if (o == null) return Settings()
        val d = Settings()
        val indices = o.optJSONArray("indices")
        val moversCategories = o.optJSONArray("moversCategories")
        return Settings(
            theme = enumOr(o.optString("theme"), d.theme),
            pureBlack = o.optBoolean("black", d.pureBlack),
            dynamicColor = o.optBoolean("dynamic", d.dynamicColor),
            refreshMinutes = o.optInt("every", d.refreshMinutes).coerceIn(15, 240),
            onlyWhenOpen = o.optBoolean("open", d.onlyWhenOpen),
            extendedHours = o.optBoolean("ext", d.extendedHours),
            alertsEnabled = o.optBoolean("alerts", d.alertsEnabled),
            homeCurrency = o.optString("home", d.homeCurrency),
            sort = enumOr(o.optString("sort"), d.sort),
            indices = if (indices == null) d.indices
            else (0 until indices.length()).mapNotNull { indices.optString(it).takeIf { s -> s.isNotBlank() } },
            indexTickerEnabled = o.optBoolean("ticker", d.indexTickerEnabled),
            indexTickerSpeed = enumOr(o.optString("tickerSpeed"), d.indexTickerSpeed),
            moversEnabled = o.optBoolean("movers", d.moversEnabled),
            moversRegion = enumOr(o.optString("moversRegion"), d.moversRegion),
            moversCategories = when {
                moversCategories == null -> d.moversCategories
                // An empty array is a deliberate "none"; unknown names (a downgrade after a
                // rename) must not leave the strip permanently silent, so fall back to the default.
                moversCategories.length() == 0 -> emptyList()
                else -> (0 until moversCategories.length()).mapNotNull { i ->
                    val name = moversCategories.optString(i)
                    enumValues<MoverCategory>().firstOrNull { it.name == name }
                }.distinct().ifEmpty { d.moversCategories }
            },
        )
    }

    private fun encodeQuote(q: Quote) = JSONObject().apply {
        put("n", q.name)
        putOpt("p", q.price.takeIf { q.hasPrice })
        putOpt("pc", q.previousClose)
        putOpt("o", q.open)
        putOpt("h", q.dayHigh)
        putOpt("l", q.dayLow)
        putOpt("vol", q.volume)
        putOpt("yh", q.yearHigh)
        putOpt("yl", q.yearLow)
        put("cur", q.currency)
        put("ex", q.exchange)
        put("type", q.type)
        put("hint", q.priceHint)
        put("mt", q.marketTime)
        put("ft", q.fetchedAt)
        put("gmt", q.gmtOffsetSec)
        putOpt("pre", q.pre?.let { JSONArray().put(it.start).put(it.end) })
        putOpt("reg", q.regular?.let { JSONArray().put(it.start).put(it.end) })
        putOpt("post", q.post?.let { JSONArray().put(it.start).put(it.end) })
        q.extPrice?.takeIf { it.isFinite() }?.let { put("xp", it) }
        put("xt", q.extTime)
        put("it", JSONArray().apply { q.intraday.forEach { put(it.time) } })
        put("ip", JSONArray().apply { q.intraday.forEach { put(it.price) } })
    }

    private fun decodeQuote(symbol: String, o: JSONObject, legacy: Boolean): Quote {
        fun number(key: String): Double? {
            if (o.isNull(key)) return null
            val value = o.getDouble(key)
            if (!value.isFinite()) throw JSONException("Invalid quote field $key")
            return value.takeUnless { legacy && it == 0.0 }
        }

        val times = o.optJSONArray("it")
        val prices = o.optJSONArray("ip")
        val n = minOf(times?.length() ?: 0, prices?.length() ?: 0)
        return Quote(
            symbol = symbol,
            name = o.optString("n", symbol),
            price = number("p") ?: 0.0,
            previousClose = number("pc"),
            open = number("o"),
            dayHigh = number("h"),
            dayLow = number("l"),
            volume = if (o.isNull("vol")) null else o.getLong("vol").takeUnless { legacy && it == 0L },
            yearHigh = number("yh"),
            yearLow = number("yl"),
            currency = o.optString("cur"),
            exchange = o.optString("ex"),
            type = o.optString("type"),
            priceHint = o.optInt("hint", -1),
            marketTime = o.optLong("mt", 0L),
            fetchedAt = o.optLong("ft", 0L),
            gmtOffsetSec = o.optInt("gmt", 0),
            pre = session(o.optJSONArray("pre")),
            regular = session(o.optJSONArray("reg")),
            post = session(o.optJSONArray("post")),
            extPrice = number("xp"),
            extTime = o.optLong("xt", 0L),
            intraday = List(n) {
                val price = prices!!.getDouble(it)
                if (!price.isFinite() || price <= 0.0) throw JSONException("Invalid chart price")
                PricePoint(times!!.getLong(it), price)
            },
        )
    }

    private fun session(a: JSONArray?): Session? =
        if (a == null || a.length() < 2) null else Session(a.optLong(0), a.optLong(1))

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun <T> JSONObject?.entries(map: (String, Any?) -> T?): List<T> {
        if (this == null) return emptyList()
        val out = ArrayList<T>()
        val keys = keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map(k, opt(k))?.let { out += it }
        }
        return out
    }
}
