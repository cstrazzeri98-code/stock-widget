package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsCategory
import io.github.sebytzr16.stockwidget.core.NewsItem
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** A news list as it was cached on disk: when, for which symbols, and the items. */
data class CachedNews(val savedAt: Long, val key: String, val items: List<NewsItem>)

/**
 * JSON for the disposable feed cache. Reading also accepts the older four-field shape
 * (title, publisher, link, time) and a bare array, so a cache written by any earlier build
 * still opens; a cache that cannot be read at all is simply ignored by the caller.
 */
object NewsJson {

    fun encode(savedAt: Long, key: String, items: List<NewsItem>): String = JSONObject().apply {
        put("v", 2)
        put("savedAt", savedAt)
        put("key", key)
        put("items", JSONArray().apply { items.forEach { put(encodeItem(it)) } })
    }.toString()

    fun decode(json: String): CachedNews? {
        val text = json.trim()
        if (text.isEmpty()) return null
        val parsed = try {
            JSONTokener(text).nextValue()
        } catch (_: JSONException) {
            return null
        }
        return when (parsed) {
            is JSONArray -> CachedNews(savedAt = 0L, key = "", items = decodeItems(parsed))
            is JSONObject -> CachedNews(
                savedAt = parsed.optLong("savedAt", 0L),
                key = parsed.optString("key"),
                items = decodeItems(parsed.optJSONArray("items") ?: JSONArray()),
            )
            else -> null
        }
    }

    private fun encodeItem(n: NewsItem) = JSONObject().apply {
        put("t", n.title)
        put("p", n.publisher)
        put("l", n.link)
        put("ts", n.time)
        putOpt("id", n.id.takeIf { it.isNotBlank() })
        putOpt("sm", n.summary)
        putOpt("tu", n.thumbnailUrl)
        if (n.thumbnailUrl != null) {
            put("tw", n.thumbnailWidth)
            put("th", n.thumbnailHeight)
        }
        put("c", n.category.name)
        putOpt("su", n.sourceUrl)
        if (n.relatedSymbols.isNotEmpty()) {
            put("rs", JSONArray().apply { n.relatedSymbols.forEach { put(it) } })
        }
        if (n.alsoReportedBy.isNotEmpty()) {
            put("ar", JSONArray().apply { n.alsoReportedBy.forEach { put(it) } })
        }
        if (n.isUnverified) put("u", true)
    }

    private fun decodeItems(array: JSONArray): List<NewsItem> {
        val out = ArrayList<NewsItem>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val title = o.text("t", "title") ?: continue
            val link = o.text("l", "link").orEmpty()
            val thumbnail = o.text("tu", "thumbnailUrl")
            out += NewsItem(
                title = title,
                publisher = o.text("p", "publisher").orEmpty(),
                link = link,
                time = o.value("ts", "time") ?: 0L,
                id = o.text("id").orEmpty(),
                summary = o.text("sm", "summary"),
                thumbnailUrl = thumbnail,
                thumbnailWidth = o.value("tw", "thumbnailWidth")?.toInt() ?: 0,
                thumbnailHeight = o.value("th", "thumbnailHeight")?.toInt() ?: 0,
                category = enumValues<NewsCategory>().firstOrNull { it.name == o.text("c", "category") }
                    ?: NewsCategory.NEWS,
                sourceUrl = o.text("su", "sourceUrl"),
                relatedSymbols = o.strings("rs", "relatedSymbols"),
                alsoReportedBy = o.strings("ar", "alsoReportedBy"),
                isUnverified = o.optBoolean("u", false) || o.optBoolean("isUnverified", false),
            )
        }
        return out
    }

    /** The first non-blank string under any of [keys]. */
    private fun JSONObject.text(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> optString(key).takeIf { it.isNotBlank() } }

    private fun JSONObject.value(vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { key -> if (has(key) && !isNull(key)) optLong(key, 0L) else null }

    private fun JSONObject.strings(vararg keys: String): List<String> =
        keys.firstNotNullOfOrNull { optJSONArray(it) }.strings()

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList()
        else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
}
