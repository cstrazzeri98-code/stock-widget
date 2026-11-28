package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsItem
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/**
 * Collapses the same story from several sources into one item. Two items are the same story
 * when their canonical link matches or their normalized titles are at least [DEFAULT_THRESHOLD]
 * similar (token Jaccard). The merged item keeps every publisher that carried it.
 */
object NewsDedupe {

    const val DEFAULT_THRESHOLD = 0.8

    private val TRACKING_PARAMS = setOf(
        "yptr", "ncid", "guccounter", "guce_referrer", "guce_referrer_sig", ".tsrc", "tsrc",
    )

    /** The publisher link with fragments and campaign parameters removed, ready to open. */
    fun cleanLink(link: String): String {
        val trimmed = link.trim()
        if (trimmed.isEmpty()) return trimmed
        val hash = trimmed.indexOf('#')
        val noFragment = if (hash >= 0) trimmed.substring(0, hash) else trimmed
        val query = noFragment.indexOf('?')
        if (query < 0) return noFragment
        val base = noFragment.substring(0, query)
        val kept = noFragment.substring(query + 1).split('&').filter { part ->
            val name = part.substringBefore('=').lowercase(Locale.ROOT)
            name.isNotBlank() && !name.startsWith("utm_") && name !in TRACKING_PARAMS
        }
        return if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
    }

    /**
     * What the same story looks like at every publisher: host plus path, without scheme,
     * "www.", query or trailing slash. Empty when the input has no usable link.
     */
    fun canonicalLink(link: String): String {
        val cleaned = cleanLink(link)
        if (cleaned.isEmpty()) return ""
        return try {
            val uri = URI(cleaned)
            val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.")
            val path = uri.path.orEmpty().trimEnd('/')
            if (host == null) cleaned.lowercase(Locale.ROOT) else host + path
        } catch (_: URISyntaxException) {
            cleaned.lowercase(Locale.ROOT)
        }
    }

    /** Lowercase words only, so punctuation and casing never split the same headline. */
    fun normalizeTitle(title: String): String =
        title.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    fun tokens(title: String): Set<String> =
        normalizeTitle(title).split(' ').filter { it.isNotBlank() }.toSet()

    /** Token Jaccard similarity: 1.0 for identical words, 0.0 for none in common. */
    fun similarity(a: String, b: String): Double {
        val left = tokens(a)
        val right = tokens(b)
        if (left.isEmpty() && right.isEmpty()) return 1.0
        val union = left + right
        if (union.isEmpty()) return 0.0
        return (left intersect right).size.toDouble() / union.size
    }

    fun isSameStory(a: NewsItem, b: NewsItem, threshold: Double = DEFAULT_THRESHOLD): Boolean {
        val left = canonicalLink(a.link)
        val right = canonicalLink(b.link)
        if (left.isNotEmpty() && left == right) return true
        if (normalizeTitle(a.title).isEmpty() || normalizeTitle(b.title).isEmpty()) return false
        return similarity(a.title, b.title) >= threshold
    }

    /** Newest first, with duplicate stories merged into the first (newest) copy. */
    fun merge(items: List<NewsItem>, threshold: Double = DEFAULT_THRESHOLD): List<NewsItem> {
        val out = ArrayList<NewsItem>(items.size)
        for (item in items.sortedByDescending { it.time }) {
            val index = out.indexOfFirst { isSameStory(it, item, threshold) }
            if (index < 0) out += item else out[index] = combine(out[index], item)
        }
        return out
    }

    private fun combine(base: NewsItem, other: NewsItem): NewsItem {
        val reported = (base.alsoReportedBy + other.publisher + other.alsoReportedBy)
            .filter { it.isNotBlank() && !sameSource(it, base.publisher) }
            .distinctBy { it.lowercase(Locale.ROOT) }
        return base.copy(
            id = base.id.ifBlank { other.id },
            summary = base.summary ?: other.summary,
            thumbnailUrl = base.thumbnailUrl ?: other.thumbnailUrl,
            thumbnailWidth = if (base.thumbnailUrl == null) other.thumbnailWidth else base.thumbnailWidth,
            thumbnailHeight = if (base.thumbnailUrl == null) other.thumbnailHeight else base.thumbnailHeight,
            sourceUrl = base.sourceUrl ?: other.sourceUrl,
            relatedSymbols = (base.relatedSymbols + other.relatedSymbols).distinct(),
            alsoReportedBy = reported,
            isUnverified = base.isUnverified || other.isUnverified,
            time = maxOf(base.time, other.time),
        )
    }

    /**
     * Whether a publisher name and a publisher domain name the same outlet, e.g.
     * "24/7 Wall St." and "247wallst.com" or "Yahoo Finance" and "finance.yahoo.com".
     */
    private fun sameSource(a: String, b: String): Boolean {
        if (a.equals(b, ignoreCase = true)) return true
        val left = sourceKey(a)
        val right = sourceKey(b)
        if (left.isEmpty() || right.isEmpty()) return false
        if (left == right) return true
        val leftWords = sourceWords(a)
        val rightWords = sourceWords(b)
        return leftWords.isNotEmpty() && rightWords.isNotEmpty() &&
            (leftWords.containsAll(rightWords) || rightWords.containsAll(leftWords))
    }

    private fun sourceKey(value: String): String {
        val key = value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        return if (key.length > 4) key.removeSuffix("com") else key
    }

    private fun sourceWords(value: String): Set<String> =
        value.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }.toSet()
}

/** The same story, tagged with the symbol whose feed it came from. */
fun NewsItem.taggedWith(symbol: String): NewsItem {
    val wanted = symbol.uppercase(Locale.ROOT)
    return if (wanted.isBlank() || wanted in relatedSymbols) this
    else copy(relatedSymbols = relatedSymbols + wanted)
}
