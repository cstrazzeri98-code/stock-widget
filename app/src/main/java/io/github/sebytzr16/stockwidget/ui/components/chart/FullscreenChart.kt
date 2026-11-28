package io.github.sebytzr16.stockwidget.ui.components.chart

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.chart.CompareLine
import io.github.sebytzr16.stockwidget.ui.ChartLoad
import io.github.sebytzr16.stockwidget.ui.components.AppIcon

/**
 * The chart on its own, full screen, so a phone held sideways shows the whole range. It keeps
 * the same controls as the inline chart and shares its choices with it. The window stays open
 * while another range loads, so picking one does not close it.
 */
@Composable
fun FullscreenChart(
    display: String,
    chart: ChartLoad,
    symbol: String,
    quote: Quote?,
    range: ChartRange,
    settings: ChartSettings,
    onSettings: (ChartSettings) -> Unit,
    compare: List<CompareLine>,
    onScrub: (Long?) -> Unit,
    onCompare: (() -> Unit)?,
    onClearCompare: (() -> Unit)?,
    onDismiss: () -> Unit,
    rangeChips: (@Composable () -> Unit)? = null,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        AppIcon(R.drawable.ic_close, stringResource(R.string.chart_close))
                    }
                    Text(
                        "$display · ${range.label}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    when (chart) {
                        is ChartLoad.Ready -> StockChart(
                            series = chart.series,
                            symbol = symbol,
                            quote = quote,
                            range = range,
                            settings = settings,
                            onSettings = onSettings,
                            compare = compare,
                            onScrub = onScrub,
                            onCompare = onCompare,
                            onClearCompare = onClearCompare,
                            modifier = Modifier.fillMaxSize(),
                        )
                        ChartLoad.Loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        ChartLoad.Failed -> Text(
                            stringResource(R.string.chart_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        ChartLoad.Empty -> Text(
                            stringResource(R.string.chart_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                rangeChips?.invoke()
            }
        }
    }
}
