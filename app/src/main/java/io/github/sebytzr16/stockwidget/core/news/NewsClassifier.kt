package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsCategory
import java.util.Locale

/**
 * Sorts a story into a category from wording Yahoo and its publishers use. It is a heuristic,
 * not a fact check: anything that only rests on rumor wording is flagged [Classification.unverified]
 * so the UI can say so.
 */
object NewsClassifier {

    data class Classification(val category: NewsCategory, val unverified: Boolean = false)

    private val OFFICIAL_PUBLISHERS = listOf(
        "business wire", "businesswire", "globe newswire", "globenewswire",
        "pr newswire", "prnewswire", "accesswire", "newsfile",
    )

    private val INSIDER_WORDS = listOf(
        "form 4", "insider", "bought shares", "buys shares", "sells shares", "sold shares",
        "filed to sell", "files to sell", "stock sale", "share sale", "stock purchase",
        "share purchase", "stake sale",
    )

    private val RUMOR_WORDS = listOf(
        "rumor", "rumour", "reportedly", "speculation", "speculated", "unconfirmed",
    )

    private val ANALYST_WORDS = listOf(
        "upgrade", "downgrade", "price target", "analyst", "analysts",
        "initiates coverage", "initiated coverage", "rating",
    )

    private val OFFICIAL_WORDS = listOf(
        "press release", "announces", "announced", "announcing", "reports q",
        "reports first quarter", "reports second quarter", "reports third quarter",
        "reports fourth quarter", "quarterly results", "quarterly earnings",
        "declares dividend", "declares quarterly dividend", "declares a quarterly dividend",
        "earnings release", "full-year results",
    )

    fun classify(title: String, publisher: String, link: String = ""): Classification {
        val headline = title.lowercase(Locale.ROOT)
        val domain = NewsMedia.domain(link).orEmpty()
        val source = "$publisher $domain".lowercase(Locale.ROOT)
        val officialSource = OFFICIAL_PUBLISHERS.any { it in source }
        val rumor = RUMOR_WORDS.any { it in headline }
        val category = when {
            // Newswires publish Form 4 and insider-sale filings too; the filing wording wins.
            INSIDER_WORDS.any { it in headline } -> NewsCategory.INSIDER
            officialSource -> NewsCategory.OFFICIAL
            rumor -> NewsCategory.ANALYST_RUMOR
            ANALYST_WORDS.any { it in headline } -> NewsCategory.ANALYST_RUMOR
            OFFICIAL_WORDS.any { it in headline } -> NewsCategory.OFFICIAL
            else -> NewsCategory.NEWS
        }
        return Classification(category, unverified = rumor && category == NewsCategory.ANALYST_RUMOR)
    }

    fun category(title: String, publisher: String, link: String = ""): NewsCategory =
        classify(title, publisher, link).category
}
