package io.github.sebytzr16.stockwidget.ui.news

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.news.MoveExplanation
import io.github.sebytzr16.stockwidget.ui.components.RowDivider
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import kotlinx.coroutines.delay

/**
 * "Why is it moving?": for a large day move, the newest cached headlines from the last day.
 * Hidden when the move is small or there are no recent stories, so it never shows an empty box.
 * The clock ticks on its own while the screen is started, so a headline that ages out of the
 * window disappears without waiting for another recomposition.
 */
@Composable
fun WhyMovingCard(
    quote: Quote?,
    news: List<NewsItem>,
    now: Long,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (quote == null || !MoveExplanation.isLargeMove(quote)) return
    var clock by remember(now) { mutableLongStateOf(now) }
    val headlines = remember(news, clock, quote.symbol, quote.name, quote.shortName, quote.isCrypto) {
        MoveExplanation.headlines(news, clock, quote)
    }
    if (headlines.isEmpty()) return
    // Declared after the empty check so the ticker stops as soon as the last headline ages out.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(news) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                clock = System.currentTimeMillis()
                val current = clock
                val nextExpiry = news.asSequence()
                    .map { it.time + MoveExplanation.WINDOW_MS }
                    .filter { it > current }
                    .minOrNull()
                // Wake exactly when the newest headline ages out, but never idle more than a minute.
                delay((nextExpiry?.minus(current) ?: 60_000L).coerceIn(1_000L, 60_000L))
            }
        }
    }
    val context = LocalContext.current
    SectionCard(modifier) {
        Text(
            stringResource(R.string.why_moving_title),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(R.string.why_moving_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        headlines.forEachIndexed { i, item ->
            if (i > 0) RowDivider()
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { onOpen(item.link) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOf(
                            item.sourceName.ifBlank { context.getString(R.string.news_source_unknown) },
                            newsTimeLabel(context, item.time),
                        ).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalPalette.current.text3,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}
