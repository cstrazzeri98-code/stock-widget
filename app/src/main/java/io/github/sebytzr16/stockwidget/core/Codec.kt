package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.chart.CandleColors
import io.github.sebytzr16.stockwidget.core.chart.ChartStyle

import io.github.sebytzr16.stockwidget.core.fundamentals.FundamentalsCodec
import io.github.sebytzr16.stockwidget.core.portfolio.Rebalance
import io.github.sebytzr16.stockwidget.core.tools.DividendEvent
import io.github.sebytzr16.stockwidget.core.tools.EventsSnapshot
import io.github.sebytzr16.stockwidget.core.tools.SplitEvent
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfigCodec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Hand-written JSON for what the app persists; no reflection, so R8 can shrink freely. */
object Codec {

    fun encodeUser(u: UserData): String = encodeUserObject(u).toString()

    internal fun encodeUserObject(u: UserData): JSONObject = JSONObject().apply {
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
                        .putOpt("n", it.periodDays.takeIf { days -> days > 0 })
                        .putOpt("a", it.armed.takeIf { armed -> !armed })
                        .putOpt("t", it.lastFiredAt.takeIf { at -> at > 0L })
                        .putOpt("b", it.baseline?.takeIf { value -> value.isFinite() && value > 0.0 })
                        .putOpt("eventDays", it.remindedEventDays.takeIf { days -> days.isNotEmpty() }?.let { days -> JSONArray(days.sorted()) })
                        .putOpt("fo", true.takeIf { _ -> it.fireOnce })
                        .putOpt("lf", it.ladderFrom?.takeIf { value -> value.isFinite() && value > 0.0 })
                        .putOpt("lt", it.ladderTo?.takeIf { value -> value.isFinite() && value > 0.0 })
                        .putOpt("ls", it.ladderStep?.takeIf { value -> value.isFinite() && value > 0.0 })
                        .putOpt("lp", it.lastPrice?.takeIf { value -> value.isFinite() && value > 0.0 })
                        .putOpt("lts", it.lastSampleAt.takeIf { at -> at > 0L })
                        .putOpt("is", it.indicatorSide.takeIf { side -> side != 0 })
                )
            }
            u.unknownAlerts.forEach { put(JSONObject(it.json)) }
        })
        put("notes", JSONObject().apply { u.notes.forEach { (s, n) -> put(s, n) } })
        put("widgets", JSONObject().apply {
            u.widgets.forEach { (id, symbols) -> put(id.toString(), JSONArray().apply { symbols.forEach { put(it) } }) }
        })
        put("settings", encodeSettings(u.settings))
        putOpt("portfolioBenchmark", u.portfolioBenchmark)
        if (u.portfolioTargets.isNotEmpty()) {
            put("portfolioTargets", JSONObject().apply {
                u.portfolioTargets.forEach { (symbol, target) -> put(symbol, target.toString()) }
            })
        }
        put("wthemes", JSONObject().apply { u.widgetThemes.forEach { (id, t) -> put(id.toString(), t.name) } })
        // Versioned configs supersede "widgets"/"wthemes"; both legacy keys are still written
        // above for one release so a downgrade keeps showing the same widgets. Raw entries from
        // a newer app version go last so they are written back exactly as they arrived.
        put("widgetConfigs", JSONObject().apply {
            u.widgetConfigs.forEach { (id, config) -> put(id.toString(), WidgetConfigCodec.encode(config)) }
            u.widgetConfigsRaw.forEach { (id, raw) -> put(id.toString(), JSONObject(raw)) }
        })
        if (u.detachedWidgetIds.isNotEmpty()) {
            put("widgetConfigsDetached", JSONArray().apply { u.detachedWidgetIds.forEach { put(it) } })
        }
        // Additive and optional: a file without "drip" simply has no reinvesting holdings.
        if (u.dripSymbols.isNotEmpty()) {
            put("drip", JSONArray().apply { u.dripSymbols.sorted().forEach { put(it) } })
        }
    }

    fun decodeUser(json: String): UserData = decodeUser(JSONObject(json))

    internal fun decodeUser(o: JSONObject): UserData {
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
        val unknownAlerts = mutableListOf<UnknownAlert>()
        val alerts = o.optJSONArray("alerts").objects().mapNotNull { a ->
            val kind = alertKind(a.optString("k"))
            if (kind == null) {
                val id = a.opt("id")?.toString()?.toLongOrNull()?.takeIf { it > 0L }
                unknownAlerts += UnknownAlert(a.toString(), id)
                return@mapNotNull null
            }
            val s = a.optString("s").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val value = a.optDouble("v", 0.0)
            val storedDays = a.optInt("n", 0)
            PriceAlert(
                id = a.optLong("id", 0L),
                symbol = s,
                kind = kind,
                value = value,
                enabled = a.optBoolean("on", true),
                lastFiredDay = if (a.isNull("d")) null else a.optString("d"),
                periodDays = when {
                    storedDays > 0 -> storedDays
                    // A spec-shaped reminder may carry its days in "v" rather than "n".
                    kind == AlertKind.EARNINGS || kind == AlertKind.DIVIDEND ->
                        value.takeIf { it.isFinite() && it > 0.0 }?.toInt() ?: 0
                    else -> 0
                }.coerceIn(0, 30),
                // Old files have no "a": a saved alert is armed unless it was switched off.
                armed = if (a.has("a")) a.optBoolean("a", false) else a.optBoolean("on", true),
                lastFiredAt = a.optLong("t", 0L),
                remindedEventDays = a.optJSONArray("eventDays")?.let { days ->
                    (0 until days.length()).mapNotNull { i -> days.optLong(i, 0L).takeIf { it > 0L } }.toSet()
                }.orEmpty(),
                baseline = if (a.isNull("b")) null else a.optDouble("b", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                // Files written before these fields existed load with the repeating behaviour and
                // no ladder inputs, so every older alert still behaves exactly as before.
                fireOnce = a.optBoolean("fo", false),
                ladderFrom = if (a.isNull("lf")) null else a.optDouble("lf", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                ladderTo = if (a.isNull("lt")) null else a.optDouble("lt", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                ladderStep = if (a.isNull("ls")) null else a.optDouble("ls", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                lastPrice = if (a.isNull("lp")) null else a.optDouble("lp", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                lastSampleAt = a.optLong("lts", 0L),
                indicatorSide = a.optInt("is", 0).coerceIn(-1, 1),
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
        val detached = o.optJSONArray("widgetConfigsDetached")
        val detachedIds = (0 until (detached?.length() ?: 0)).mapNotNull {
            detached?.optString(it)?.toIntOrNull()
        }.toSet()
        if (configObject != null) {
            decodedConfigs += configObject.entries { id, v ->
                val key = id.toIntOrNull() ?: return@entries null
                val config = v as? JSONObject ?: return@entries null
                if (key in detachedIds || WidgetConfigCodec.isFutureVersion(config)) {
                    // Detached ids await a launcher mapping. Future configs stay opaque.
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
        val targets = o.optJSONObject("portfolioTargets").entries { symbol, value ->
            value.toString().toBigDecimalOrNull()?.takeIf(Rebalance::isTarget)?.let { symbol to it }
        }.toMap()
        val dripSymbols = o.optJSONArray("drip")?.let { a ->
            (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
        }.orEmpty()
        return UserData(
            listedItems, holdings, alerts, notes, widgets, decodeSettings(o.optJSONObject("settings")), widgetThemes,
            widgetConfigs, rawConfigs, watchlists, activeWatchlistId, detachedIds.intersect(rawConfigs.keys),
            dripSymbols = dripSymbols,
            portfolioBenchmark = o.optString("portfolioBenchmark").takeIf(DeepLinks::isValidSymbol),
            portfolioTargets = targets,
            unknownAlerts = unknownAlerts,
        )
    }

    private val Holding.isSnapshotHolding: Boolean
        get() = shares > 0.0 || (shares == 0.0 && (containsEstimates || hasInconsistency))

    fun encodeMarket(m: MarketData): String = JSONObject().apply {
        put("v", 4)
        put("quotes", JSONObject().apply { m.quotes.forEach { (s, q) -> put(s, encodeQuote(q)) } })
        put("fx", JSONObject().apply { m.fx.forEach { (k, r) -> if (r.isFinite()) put(k, r) } })
        // Per-pair fetch times; a file without this key predates them and decodes with none.
        put("fxAt", JSONObject().apply { m.fxAt.forEach { (k, t) -> if (t > 0L) put(k, t) } })
        put("ok", m.lastSuccess)
        put("try", m.lastAttempt)
        putOpt("err", m.lastError)
        put("movers", JSONObject().apply { m.movers.forEach { (k, s) -> put(k, encodeMovers(s)) } })
        put("events", JSONObject().apply { m.events.forEach { (s, e) -> put(s, encodeEvents(e)) } })
        put("closes", JSONObject().apply {
            m.dailyCloses.forEach { (symbol, points) ->
                if (points.isNotEmpty()) put(symbol, JSONObject().put("t", JSONArray().apply { points.forEach { put(it.time) } })
                    .put("p", JSONArray().apply { points.forEach { put(it.price) } }))
            }
        })
        // Cached fundamentals: one entry per detail screen opened, never user data.
        put("fund", FundamentalsCodec.encodeAll(m.fundamentals))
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
        val fxAt = o.optJSONObject("fxAt").entries { k, v -> (v as? Number)?.toLong()?.takeIf { it > 0L }?.let { k to it } }.toMap()
        val movers = o.optJSONObject("movers").entries { _, v ->
            val snap = v as? JSONObject ?: return@entries null
            try {
                decodeMovers(snap)
            } catch (_: JSONException) {
                null
            }
        }.associateBy { moversKey(it.region, it.category) }
        // Events are optional and additive: files written before they existed simply have none.
        val events = o.optJSONObject("events").entries { symbol, v ->
            val snap = v as? JSONObject ?: return@entries null
            try {
                decodeEvents(symbol, snap)
            } catch (_: JSONException) {
                null
            }
        }.associateBy { it.symbol }
        val dailyCloses = o.optJSONObject("closes").entries { symbol, value ->
            val points = value as? JSONObject ?: return@entries null
            val times = points.optJSONArray("t") ?: return@entries null
            val prices = points.optJSONArray("p") ?: return@entries null
            val count = minOf(times.length(), prices.length())
            val list = ArrayList<PricePoint>(count)
            for (i in 0 until count) {
                val price = prices.optDouble(i, Double.NaN)
                if (!price.isFinite() || price <= 0.0) continue
                list += PricePoint(times.optLong(i), price)
            }
            if (list.isEmpty()) null else symbol to list.sortedBy { it.time }
        }.toMap()
        return MarketData(
            quotes = quotes,
            fx = fx,
            fxAt = fxAt,
            lastSuccess = o.optLong("ok", 0L),
            lastAttempt = o.optLong("try", 0L),
            lastError = if (o.isNull("err")) null else o.optString("err"),
            movers = movers,
            events = events,
            dailyCloses = dailyCloses,
            // Files written by earlier versions have no "fund" key; nothing else changes for them.
            fundamentals = FundamentalsCodec.decodeAll(o.optJSONObject("fund")),
        )
    }

    private fun encodeEvents(e: EventsSnapshot) = JSONObject().apply {
        put("c", e.currency)
        put("t", e.fetchedAt)
        put("d", JSONArray().apply {
            e.dividends.forEach { put(JSONArray().put(it.epochMs).put(it.amountPerShare.toPlainString())) }
        })
        put("s", JSONArray().apply {
            e.splits.forEach {
                put(JSONArray().put(it.epochMs).put(it.numerator.toPlainString()).put(it.denominator.toPlainString()))
            }
        })
    }

    private fun decodeEvents(symbol: String, o: JSONObject): EventsSnapshot {
        val dividends = ArrayList<DividendEvent>()
        val dividendArray = o.optJSONArray("d")
        for (i in 0 until (dividendArray?.length() ?: 0)) {
            val row = dividendArray?.optJSONArray(i) ?: continue
            val time = row.optLong(0, 0L).takeIf { it > 0L } ?: continue
            val amount = row.optString(1).toBigDecimalOrNull() ?: continue
            if (amount.signum() < 0) continue
            dividends += DividendEvent(symbol, time, amount)
        }
        val splits = ArrayList<SplitEvent>()
        val splitArray = o.optJSONArray("s")
        for (i in 0 until (splitArray?.length() ?: 0)) {
            val row = splitArray?.optJSONArray(i) ?: continue
            val time = row.optLong(0, 0L).takeIf { it > 0L } ?: continue
            val numerator = row.optString(1).toBigDecimalOrNull() ?: continue
            val denominator = row.optString(2).toBigDecimalOrNull() ?: continue
            if (numerator.signum() <= 0 || denominator.signum() <= 0) continue
            splits += SplitEvent(symbol, time, numerator, denominator)
        }
        return EventsSnapshot(
            symbol = symbol,
            currency = o.optString("c"),
            dividends = dividends,
            splits = splits,
            fetchedAt = o.optLong("t", 0L),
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
        .put("watchColumn", s.watchColumn.name)
        .put("indices", JSONArray().apply { s.indices.forEach { put(it) } })
        .put("ticker", s.indexTickerEnabled)
        .put("tickerSpeed", s.indexTickerSpeed.name)
        .put("movers", s.moversEnabled)
        .put("moversRegion", s.moversRegion.name)
        .put("moversCategories", JSONArray().apply { s.moversCategories.forEach { put(it.name) } })
        .put("privacyMask", s.privacyMask)
        .put("appLockEnabled", s.appLockEnabled)
        .put("hideAppContent", s.hideAppContent)
        .put("chartStyle", encodeChartStyle(s.chartStyle))
        .put("csvMapping", JSONObject().apply { s.csvMapping.forEach { (field, header) -> put(field, header) } })
        .put("autoBackup", s.autoBackup.name)
        .put("autoBackupFolder", s.autoBackupFolder)
        .put("autoBackupLastAt", s.autoBackupLastAt)
        .put("autoBackupLastOk", s.autoBackupLastOk)
        .put("autoBackupLastName", s.autoBackupLastName)

    private fun decodeSettings(o: JSONObject?): Settings {
        if (o == null) return Settings()
        val d = Settings()
        val indices = o.optJSONArray("indices")
        val moversCategories = o.optJSONArray("moversCategories")
        return Settings(
            theme = enumOr(o.optString("theme"), d.theme),
            pureBlack = o.optBoolean("black", d.pureBlack),
            dynamicColor = o.optBoolean("dynamic", d.dynamicColor),
            refreshMinutes = RefreshSchedule.decode(o.optInt("every", d.refreshMinutes)),
            onlyWhenOpen = o.optBoolean("open", d.onlyWhenOpen),
            extendedHours = o.optBoolean("ext", d.extendedHours),
            alertsEnabled = o.optBoolean("alerts", d.alertsEnabled),
            homeCurrency = o.optString("home", d.homeCurrency),
            sort = enumOr(o.optString("sort"), d.sort),
            // Files written before the setting existed show the original day change.
            watchColumn = enumOr(o.optString("watchColumn"), d.watchColumn),
            indices = if (indices == null) d.indices
            else (0 until indices.length()).mapNotNull { indices.optString(it).takeIf { s -> s.isNotBlank() } }
                .distinct(),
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
            privacyMask = o.optBoolean("privacyMask", d.privacyMask),
            appLockEnabled = o.optBoolean("appLockEnabled", d.appLockEnabled),
            hideAppContent = o.optBoolean("hideAppContent", d.hideAppContent),
            chartStyle = decodeChartStyle(o.optJSONObject("chartStyle")),
            csvMapping = o.optJSONObject("csvMapping")?.let { m ->
                val keys = m.keys()
                buildMap {
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val header = m.optString(key)
                        if (header.isNotBlank()) put(key, header)
                    }
                }
            } ?: d.csvMapping,
            autoBackup = enumOr(o.optString("autoBackup"), d.autoBackup),
            autoBackupFolder = o.optString("autoBackupFolder", d.autoBackupFolder),
            autoBackupLastAt = o.optLong("autoBackupLastAt", d.autoBackupLastAt),
            autoBackupLastOk = o.optBoolean("autoBackupLastOk", d.autoBackupLastOk),
            autoBackupLastName = o.optString("autoBackupLastName", d.autoBackupLastName),
        )
    }

    private fun encodeChartStyle(s: ChartStyle) = JSONObject()
        .put("bodyUp", s.body.up).put("bodyDown", s.body.down)
        .put("borderUp", s.border.up).put("borderDown", s.border.down)
        .put("wickUp", s.wick.up).put("wickDown", s.wick.down)
        .put("hollowUp", s.hollowUp)
        .putOpt("background", s.background)
        .put("grid", s.grid.name)
        .putOpt("crosshair", s.crosshair)
        .put("lastPriceLine", s.lastPriceLine)
        .put("lastPriceLabel", s.lastPriceLabel)
        .put("bollinger", s.bollinger)
        .put("rsi", s.rsi)
        .put("macd", s.macd)
        .put("logarithmic", s.logarithmic)
        .put("adjustedPrices", s.adjustedPrices)

    private fun decodeChartStyle(o: JSONObject?): ChartStyle {
        val defaults = ChartStyle()
        if (o == null) return defaults
        fun colors(key: String, fallback: CandleColors) = CandleColors(
            o.optInt("${key}Up", fallback.up), o.optInt("${key}Down", fallback.down),
        )
        return ChartStyle(
            body = colors("body", defaults.body),
            border = colors("border", defaults.border),
            wick = colors("wick", defaults.wick),
            hollowUp = o.optBoolean("hollowUp", defaults.hollowUp),
            background = (o.opt("background") as? Number)?.toInt(),
            grid = enumOr(o.optString("grid"), defaults.grid),
            crosshair = (o.opt("crosshair") as? Number)?.toInt(),
            lastPriceLine = o.optBoolean("lastPriceLine", defaults.lastPriceLine),
            lastPriceLabel = o.optBoolean("lastPriceLabel", defaults.lastPriceLabel),
            bollinger = o.optBoolean("bollinger", defaults.bollinger),
            rsi = o.optBoolean("rsi", defaults.rsi),
            macd = o.optBoolean("macd", defaults.macd),
            logarithmic = o.optBoolean("logarithmic", defaults.logarithmic),
            adjustedPrices = o.optBoolean("adjustedPrices", defaults.adjustedPrices),
        )
    }

    private fun encodeQuote(q: Quote) = JSONObject().apply {
        put("n", q.name)
        putOpt("shortName", q.shortName)
        putOpt("p", q.price.takeIf { q.hasPrice })
        putOpt("pc", q.previousClose)
        putOpt("o", q.open)
        putOpt("h", q.dayHigh)
        putOpt("l", q.dayLow)
        putOpt("vol", q.volume)
        putOpt("avgVol", q.averageVolume)
        putOpt("yh", q.yearHigh)
        putOpt("yl", q.yearLow)
        put("cur", q.currency)
        put("ex", q.exchange)
        put("type", q.type)
        put("hint", q.priceHint)
        put("mt", q.marketTime)
        put("ft", q.fetchedAt)
        put("gmt", q.gmtOffsetSec)
        putOpt("exchangeZone", q.exchangeZone)
        putOpt("pre", q.pre?.let { JSONArray().put(it.start).put(it.end) })
        putOpt("reg", q.regular?.let { JSONArray().put(it.start).put(it.end) })
        putOpt("post", q.post?.let { JSONArray().put(it.start).put(it.end) })
        q.extPrice?.takeIf { it.isFinite() }?.let { put("xp", it) }
        put("xt", q.extTime)
        put("it", JSONArray().apply { q.intraday.forEach { put(it.time) } })
        put("ip", JSONArray().apply { q.intraday.forEach { put(it.price) } })
        putOpt("mc", q.marketCap)
        putOpt("ed", q.earningsDate)
        putOpt("dd", q.dividendDate)
        if (q.earningsDate != null || q.dividendDate != null) put("eventZone", true)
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
        val quote = Quote(
            symbol = symbol,
            name = o.optString("n", symbol),
            shortName = o.optString("shortName", "").takeIf { it.isNotBlank() },
            price = number("p") ?: 0.0,
            previousClose = number("pc"),
            open = number("o"),
            dayHigh = number("h"),
            dayLow = number("l"),
            volume = if (o.isNull("vol")) null else o.getLong("vol").takeUnless { legacy && it == 0L },
            averageVolume = if (o.isNull("avgVol")) null else o.getLong("avgVol").takeUnless { it <= 0L },
            yearHigh = number("yh"),
            yearLow = number("yl"),
            currency = o.optString("cur"),
            exchange = o.optString("ex"),
            type = o.optString("type"),
            priceHint = o.optInt("hint", -1),
            marketTime = o.optLong("mt", 0L),
            fetchedAt = o.optLong("ft", 0L),
            gmtOffsetSec = o.optInt("gmt", 0),
            exchangeZone = o.optString("exchangeZone", "").takeIf { it.isNotBlank() },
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
            marketCap = number("mc"),
            earningsDate = o.optLong("ed", 0L).takeIf { it > 0L },
            dividendDate = o.optLong("dd", 0L).takeIf { it > 0L },
        )
        if (o.optBoolean("eventZone")) return quote
        // Previous builds stored event calendar dates at UTC midnight.
        fun localMidnight(value: Long?): Long? = value?.let {
            eventCalendarDate(it, java.time.ZoneOffset.UTC).atStartOfDay(exchangeZone(quote)).toInstant().toEpochMilli()
        }
        return quote.copy(earningsDate = localMidnight(quote.earningsDate), dividendDate = localMidnight(quote.dividendDate))
    }

    private fun session(a: JSONArray?): Session? =
        if (a == null || a.length() < 2) null else Session(a.optLong(0), a.optLong(1))

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback

    /** Decodes old names and the descriptive names from the V2 spec to this build's kinds. */
    private fun alertKind(name: String?): AlertKind? = when (name) {
        "PRICE_ABOVE" -> AlertKind.ABOVE
        "PRICE_BELOW" -> AlertKind.BELOW
        "PCT_CHANGE_DAY" -> AlertKind.MOVE
        "PCT_MOVE_PERIOD" -> AlertKind.PCT_PERIOD
        "NEW_52W_HIGH" -> AlertKind.HIGH_52W
        "NEW_52W_LOW" -> AlertKind.LOW_52W
        "EARNINGS_REMINDER" -> AlertKind.EARNINGS
        "DIVIDEND_REMINDER" -> AlertKind.DIVIDEND
        "VOLUME_SPIKE" -> AlertKind.VOLUME_SPIKE
        "PORTFOLIO_VALUE_ABOVE" -> AlertKind.PORTFOLIO_ABOVE
        "PORTFOLIO_VALUE_BELOW" -> AlertKind.PORTFOLIO_BELOW
        "PORTFOLIO_DAILY_MOVE" -> AlertKind.PORTFOLIO_MOVE
        else -> enumValues<AlertKind>().firstOrNull { it.name == name }
    }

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
