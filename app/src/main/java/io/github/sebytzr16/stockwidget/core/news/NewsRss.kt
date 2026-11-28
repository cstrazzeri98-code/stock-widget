package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsItem
import java.io.IOException
import java.io.StringReader
import java.time.DateTimeException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException

/**
 * Parses Yahoo's keyless RSS headline feed, the second news source beside the search
 * endpoint. It carries no ticker tags and no images, only headline, link, date and teaser.
 */
object NewsRss {

    private val RFC_1123 = DateTimeFormatter.RFC_1123_DATE_TIME
    private val NUMERIC_ZONE = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH)

    /**
     * Items of the feed, oldest-last. A malformed or empty document yields no items instead
     * of an exception: the search endpoint is the primary source and must still be shown.
     */
    fun parse(xml: String): List<NewsItem> {
        if (xml.isBlank()) return emptyList()
        val document = try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isExpandEntityReferences = false
                feature("http://apache.org/xml/features/disallow-doctype-decl", true)
                feature("http://xml.org/sax/features/external-general-entities", false)
                feature("http://xml.org/sax/features/external-parameter-entities", false)
            }
            factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        } catch (_: ParserConfigurationException) {
            return emptyList()
        } catch (_: SAXException) {
            return emptyList()
        } catch (_: IOException) {
            return emptyList()
        }
        val nodes = document.getElementsByTagName("item")
        val out = ArrayList<NewsItem>(nodes.length)
        for (i in 0 until nodes.length) {
            val item = nodes.item(i) as? Element ?: continue
            val title = item.childText("title") ?: continue
            val link = item.childText("link")?.let(NewsDedupe::cleanLink) ?: continue
            if (link.isBlank()) continue
            val domain = NewsMedia.domain(link)
            val publisher = domain.orEmpty()
            val classification = NewsClassifier.classify(title, publisher, link)
            out += NewsItem(
                title = title,
                publisher = publisher,
                link = link,
                time = parseTime(item.childText("pubDate")),
                id = item.childText("guid").orEmpty(),
                summary = item.childText("description")?.let(::plainText),
                category = classification.category,
                sourceUrl = domain,
                isUnverified = classification.unverified,
            )
        }
        return out
    }

    /** The date in an RSS feed; 0 when the feed leaves it out. */
    fun parseTime(value: String?): Long {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return 0L
        for (formatter in listOf(RFC_1123, NUMERIC_ZONE)) {
            try {
                return ZonedDateTime.parse(text, formatter).toInstant().toEpochMilli()
            } catch (_: DateTimeException) {
                // Try the next accepted RSS date shape.
            }
        }
        return 0L
    }

    /** Titles and descriptions in a feed are sometimes HTML fragments; show only the words. */
    private fun plainText(raw: String): String? =
        raw.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().takeIf { it.isNotEmpty() }

    private fun Element.childText(tag: String): String? {
        val nodes = getElementsByTagName(tag)
        for (i in 0 until nodes.length) {
            val text = (nodes.item(i) as? Element)?.textContent?.trim()
            if (!text.isNullOrEmpty()) return text
        }
        return null
    }

    /** Some JDK and Android parsers reject a hardening feature; the rest still apply. */
    private fun DocumentBuilderFactory.feature(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: ParserConfigurationException) {
            // Feature unsupported on this parser: parsing continues with the remaining rules.
        } catch (_: SAXException) {
            // Same as above for parsers that report it as a SAX problem.
        }
    }
}
