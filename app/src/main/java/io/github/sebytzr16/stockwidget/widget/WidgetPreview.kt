package io.github.sebytzr16.stockwidget.widget

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.defaultWatchlist
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetKind as ConfigWidgetKind
import io.github.sebytzr16.stockwidget.core.widget.WidgetPreset
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource
import kotlin.math.roundToInt

internal fun WidgetPreset.previewHeight(): Int = when (kind) {
    ConfigWidgetKind.SINGLE -> if (minWidthDp < 150) 52 else 82
    ConfigWidgetKind.TILE -> 52
    ConfigWidgetKind.STRIP -> 64
    ConfigWidgetKind.TWO -> 150
    ConfigWidgetKind.CHART, ConfigWidgetKind.PORTFOLIO -> 128
    else -> minHeightDp
}

@Composable
internal fun WidgetPreview(
    kind: WidgetKind, config: WidgetConfig, user: UserData, market: MarketData,
    width: Int, height: Int, thumbnail: Boolean,
) {
    val sample = remember(config, user, market, thumbnail) { previewInput(config, user, market, thumbnail) }
    val context = LocalContext.current
    val modifier = if (thumbnail) Modifier.width(width.dp) else Modifier.fillMaxWidth()
    Column(modifier) {
        BoxWithConstraints {
            val available = minOf(maxWidth, width.dp)
            val availableDp = available.value.roundToInt()
            // Building RemoteViews also renders the chart and surface bitmaps; recomposing on every
            // slider pixel would do that on the UI thread. Build once per config/size, apply per host.
            val views = remember(context, kind, sample, availableDp, height) {
                WidgetRenderer.build(context, kind, sample.config, sample.user, sample.market, availableDp, height, preview = true)
            }
            AndroidView(
                factory = { FrameLayout(it) },
                modifier = Modifier.width(available).height(height.dp),
                update = { frame ->
                    frame.removeAllViews()
                    frame.addView(views.apply(frame.context, frame),
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                },
            )
        }
        if (!thumbnail && sample.usesSamples) {
            Text(stringResource(R.string.widget_setup_sample), style = MaterialTheme.typography.labelSmall)
        }
    }
}

private data class PreviewInput(val config: WidgetConfig, val user: UserData, val market: MarketData, val usesSamples: Boolean)

private fun previewInput(config: WidgetConfig, user: UserData, market: MarketData, thumbnail: Boolean): PreviewInput {
    val sampleSymbols = listOf("AAPL", "MSFT", "NVDA", "AMZN")
    val sampleItems = sampleSymbols.map { WatchItem(it, it) }
    val now = System.currentTimeMillis()
    var previewConfig = config
    var previewUser = if (thumbnail) UserData(settings = user.settings.copy(indices = Settings.DEFAULT_INDICES)) else user
    var previewMarket = if (thumbnail) MarketData() else market

    when (val source = config.source) {
        is WidgetSource.Symbols -> if (source.symbols.isEmpty()) {
            val count = when (config.kind) {
                ConfigWidgetKind.SINGLE, ConfigWidgetKind.CHART, ConfigWidgetKind.TILE -> 1
                ConfigWidgetKind.STRIP -> 3
                else -> 2
            }
            previewConfig = config.copy(source = WidgetSource.Symbols(sampleSymbols.take(count)))
        }
        is WidgetSource.Watchlist -> if (previewUser.items.isEmpty() && previewUser.watchlists.all { it.symbols.isEmpty() }) {
            // The thumbnail user is a stub: fill a list too, since rows now come from the list.
            previewUser = previewUser.copy(items = sampleItems, watchlists = listOf(defaultWatchlist(sampleItems)))
        }
        WidgetSource.Portfolio -> {
            val home = user.settings.homeCurrency.ifBlank { "USD" }
            previewUser = previewUser.copy(settings = previewUser.settings.copy(homeCurrency = home))
            // Only a truly empty portfolio gets a sample holding; a real one keeps its own,
            // and its missing quotes are sampled in the market the summary is built from.
            if (previewUser.holdings.isEmpty()) previewUser = previewUser.copy(holdings = mapOf("AAPL" to Holding(40.0, 201.25)))
            val missing = previewUser.holdings.keys.filter { it !in previewMarket.quotes }
            if (missing.isNotEmpty()) {
                previewMarket = previewMarket.copy(quotes = previewMarket.quotes + missing.mapIndexed { index, symbol ->
                    symbol to sampleQuote(symbol, index, home, now)
                })
            }
        }
        WidgetSource.Indices -> if (previewUser.settings.indices.isEmpty()) {
            previewUser = previewUser.copy(settings = previewUser.settings.copy(indices = Settings.DEFAULT_INDICES))
        }
        is WidgetSource.Movers -> Unit
    }

    val symbols = WidgetRenderer.model(previewConfig, previewUser, previewMarket).rows.map { it.symbol }
    val samples = symbols.filter { it !in previewMarket.quotes }.take(4).mapIndexed { index, symbol ->
        symbol to sampleQuote(symbol, index, if (symbol.startsWith("^")) "" else "USD", now)
    }.toMap()
    val sampledMarket = previewMarket != market
    return PreviewInput(previewConfig, previewUser, previewMarket.copy(
        quotes = previewMarket.quotes + samples,
        lastSuccess = previewMarket.lastSuccess.takeIf { it > 0 } ?: if (samples.isNotEmpty() || sampledMarket) now else 0L,
    ), samples.isNotEmpty() || sampledMarket)
}

private fun sampleQuote(symbol: String, index: Int, currency: String, now: Long): Quote {
    val close = (if (symbol.startsWith("^")) 5_681.20 else 224.69) + index * 33.0
    val change = if (index % 2 == 0) 2.79 else -1.57
    val series = listOf(0.04, 0.28, 0.16, 0.5, 0.88, 0.73, 1.0).mapIndexed { i, fraction ->
        PricePoint(now - (6 - i) * 300_000L, close + change * fraction)
    }
    return Quote(symbol, name = if (symbol == "AAPL") "Apple Inc." else symbol, price = close + change,
        previousClose = close, open = close + change * 0.04, dayHigh = close + 3, dayLow = close - 3,
        volume = 28_600_000L, currency = currency, marketTime = now, intraday = series)
}
