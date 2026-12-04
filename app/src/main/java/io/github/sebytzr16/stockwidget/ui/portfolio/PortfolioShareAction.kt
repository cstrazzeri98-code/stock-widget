package io.github.sebytzr16.stockwidget.ui.portfolio

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioAnalyticsSummary
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioShare
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioShareCard
import io.github.sebytzr16.stockwidget.system.ShareCard
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The "Share snapshot" action: renders the portfolio card from the current summary and opens
 * the system share sheet through the existing stock share-card pipeline. With the eye toggle on,
 * only the percentages are shared, never an amount. When nothing is priced there is no card to
 * render, so [onEmpty] reports why instead.
 */
@Composable
internal fun rememberPortfolioShare(summary: PortfolioAnalyticsSummary, mask: Boolean, onEmpty: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = LocalPalette.current.dark
    return remember(summary, mask, context, dark, onEmpty) {
        {
            val share = PortfolioShareCard.model(summary, hidden = mask)
            if (share.isEmpty) {
                onEmpty()
            } else {
                val text = portfolioShareText(context, summary, share, mask)
                scope.launch {
                    try {
                        ShareCard.sharePortfolio(context, share, dark, text)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Toast.makeText(context, R.string.share_snapshot_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
}

/** The line shared alongside the image, matching the card: masked amounts when hidden. */
internal fun portfolioShareText(
    context: android.content.Context,
    summary: PortfolioAnalyticsSummary,
    share: PortfolioShare,
    hidden: Boolean,
): String {
    val value = if (hidden || share.value == null) {
        context.getString(R.string.share_snapshot_hidden)
    } else {
        Fmt.money(share.value.toDouble(), summary.currency)
    }
    return context.getString(R.string.share_snapshot_text, value)
}
