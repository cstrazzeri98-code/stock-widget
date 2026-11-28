package io.github.sebytzr16.stockwidget.core

import org.json.JSONObject
import java.util.Locale

/**
 * Market movers come from Yahoo's keyless predefined screeners (gainers, losers, most active)
 * and its trending endpoint. Only the categories Yahoo actually serves are listed here.
 */
enum class MoverCategory(
    /** The Yahoo screener id, or null for endpoints without one (trending). */
    val screenerId: String?,
) {
    TRENDING(null),
    GAINERS("day_gainers"),
    LOSERS("day_losers"),
    MOST_ACTIVE("most_actives");

    companion object {
        /** The category a stored name refers to, accepting any casing; null when unknown. */
        fun of(name: String?): MoverCategory? =
            MoverCategory.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

/**
 * Only regions verified to serve a distinct movers universe. Yahoo accepts `region=CA` on both
 * endpoints but returns the same US listings (checked 2026-11-28), so Canada is not offered
 * until a real Canadian list can be served.
 */
enum class MoverRegion(val code: String, val universeLabel: String) {
    US("US", "United States"),
}

/**
 * One mover. Price, change and volume stay null when Yahoo does not report them, so the UI
 * never shows missing data as zero.
 */
data class Mover(
    val symbol: String,
    val name: String?,
    val price: Double?,
    val changePct: Double?,
    val volume: Long? = null,
    val category: MoverCategory,
)

/** One fetched movers list for a region and category, kept in the market-data cache. */
data class MoversSnapshot(
    val region: MoverRegion,
    val category: MoverCategory,
    val items: List<Mover>,
    val fetchedAt: Long,
    val universeLabel: String,
)

/** How long a movers list stays usable before the next foreground refresh replaces it. */
const val MOVERS_TTL_MS = 15 * 60_000L

/** Cache key for one region and category, stable across process restarts. */
fun moversKey(region: MoverRegion, category: MoverCategory): String = "${region.code}:${category.name}"

/** A snapshot is fresh only when it was fetched inside the TTL and not in the future. */
fun MoversSnapshot.isFresh(now: Long, ttlMs: Long = MOVERS_TTL_MS): Boolean =
    fetchedAt > 0L && now >= fetchedAt && now - fetchedAt < ttlMs

/** The cached lists to show, in the user's category order; missing lists are skipped. */
fun moversFor(
    cache: Map<String, MoversSnapshot>,
    region: MoverRegion,
    categories: List<MoverCategory>,
): List<MoversSnapshot> = categories.mapNotNull { cache[moversKey(region, it)] }.filter { it.items.isNotEmpty() }

/** Parses Yahoo's predefined screener and trending responses; missing fields stay null. */
object MoversParser {

    fun parseScreener(json: String, region: MoverRegion, category: MoverCategory, now: Long): MoversSnapshot {
        val result = JSONObject(json).optJSONObject("finance")?.optJSONArray("result")?.optJSONObject(0)
        val quotes = result?.optJSONArray("quotes")
        val items = ArrayList<Mover>()
        for (i in 0 until (quotes?.length() ?: 0)) {
            val o = quotes?.optJSONObject(i) ?: continue
            val symbol = str(o, "symbol") ?: continue
            items += Mover(
                symbol = symbol.uppercase(Locale.ROOT),
                name = str(o, "shortName") ?: str(o, "longName"),
                price = num(o, "regularMarketPrice"),
                changePct = percent(o, "regularMarketChangePercent"),
                volume = volume(o, "regularMarketVolume"),
                category = category,
            )
        }
        return MoversSnapshot(region, category, items.distinctBy { it.symbol }, now, region.universeLabel)
    }

    fun parseTrending(json: String, region: MoverRegion, now: Long): MoversSnapshot {
        val quotes = JSONObject(json).optJSONObject("finance")?.optJSONArray("result")?.optJSONObject(0)
            ?.optJSONArray("quotes")
        val items = ArrayList<Mover>()
        for (i in 0 until (quotes?.length() ?: 0)) {
            val o = quotes?.optJSONObject(i) ?: continue
            val symbol = str(o, "symbol") ?: continue
            items += Mover(
                symbol = symbol.uppercase(Locale.ROOT),
                name = str(o, "shortName") ?: str(o, "longName"),
                price = num(o, "regularMarketPrice"),
                changePct = percent(o, "regularMarketChangePercent"),
                volume = volume(o, "regularMarketVolume"),
                category = MoverCategory.TRENDING,
            )
        }
        return MoversSnapshot(region, MoverCategory.TRENDING, items.distinctBy { it.symbol }, now, region.universeLabel)
    }

    private fun str(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotBlank() }

    private fun num(o: JSONObject, key: String): Double? =
        if (o.isNull(key)) null
        else o.optDouble(key, Double.NaN).takeIf { it.isFinite() && it > 0.0 }

    /** A percentage may legitimately be zero or negative; only a missing value becomes null. */
    private fun percent(o: JSONObject, key: String): Double? =
        if (o.isNull(key)) null else o.optDouble(key, Double.NaN).takeIf { it.isFinite() }

    private fun volume(o: JSONObject, key: String): Long? =
        if (o.isNull(key)) null
        else o.optDouble(key, Double.NaN).takeIf { it.isFinite() && it > 0.0 }?.toLong()
}
