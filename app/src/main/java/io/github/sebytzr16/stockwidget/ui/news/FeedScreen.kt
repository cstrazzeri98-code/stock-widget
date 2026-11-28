package io.github.sebytzr16.stockwidget.ui.news

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.NewsCategory
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.news.NewsFeed
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.AppIcon

/**
 * The personal feed: news for the stocks the user watches or holds, merged and deduplicated,
 * filtered by category and symbol. It loads once on open, then stays on the repository's
 * 30-minute cache until a pull to refresh or reopen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(vm: AppViewModel, onBack: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadFeed() }
    val feed by vm.feed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var categoryNames by rememberSaveable { mutableStateOf("") }
    var symbolNames by rememberSaveable { mutableStateOf("") }
    val categories = categoryNames.toCategories()
    val symbols = symbolNames.split(',').filter { it.isNotBlank() }.toSet()
    val shown = NewsFeed.filter(feed.items, categories, symbols)
    val background = MaterialTheme.colorScheme.background

    Scaffold(
        containerColor = background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.news_feed), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        AppIcon(R.drawable.ic_back, stringResource(R.string.back), tint = MaterialTheme.colorScheme.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = background, scrolledContainerColor = background),
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = feed.refreshing,
            onRefresh = { vm.loadFeed(force = true) },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            when {
                feed.items.isEmpty() && (feed.loading || feed.refreshing) -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
                feed.items.isEmpty() -> LazyColumn(Modifier.fillMaxSize()) {
                    // A scrollable item keeps nested-scroll events flowing, so pull to refresh works here too.
                    item("message") {
                        Box(
                            Modifier.fillParentMaxSize().padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                stringResource(
                                    if (feed.failedSymbols.isNotEmpty()) R.string.feed_failed else R.string.feed_empty
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item("categories") {
                        NewsCategoryChips(
                            selected = categories,
                            onToggle = { category -> categoryNames = categories.toggled(category).joinToString(",") { it.name } },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    if (feed.totalSymbols > feed.symbols.size) item("symbol-limit") {
                        Text(
                            stringResource(R.string.feed_symbol_limit, feed.symbols.size, feed.totalSymbols),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                        )
                    }
                    if (feed.symbols.isNotEmpty()) item("symbols") {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            feed.symbols.forEach { symbol ->
                                val on = symbol in symbols
                                FilterChip(
                                    selected = on,
                                    onClick = {
                                        symbolNames = if (on) symbolNames.withoutSymbol(symbol) else symbolNames.withSymbol(symbol)
                                    },
                                    label = { Text(displaySymbol(symbol), maxLines = 1) },
                                )
                            }
                        }
                    }
                    if (feed.failedSymbols.isNotEmpty()) item("failed") {
                        Text(
                            stringResource(
                                R.string.feed_partial_failed,
                                feed.failedSymbols.joinToString(", ") { displaySymbol(it) },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    if (shown.isEmpty()) item("no-match") {
                        Text(
                            stringResource(R.string.feed_filter_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    }
                    items(shown) { item ->
                        NewsStoryCard(
                            item = item,
                            onOpen = { if (!openLink(context, item.link)) vm.message(R.string.news_link_failed) },
                        )
                    }
                }
            }
        }
    }
}

private fun String.toCategories(): Set<NewsCategory> =
    split(',').mapNotNull { name -> enumValues<NewsCategory>().firstOrNull { it.name == name } }.toSet()

private fun Set<NewsCategory>.toggled(category: NewsCategory): Set<NewsCategory> =
    if (category in this) this - category else this + category

private fun String.withSymbol(symbol: String): String {
    val names = split(',').filter { it.isNotBlank() }
    return if (symbol in names) this else (names + symbol).joinToString(",")
}

private fun String.withoutSymbol(symbol: String): String =
    split(',').filter { it.isNotBlank() && it != symbol }.joinToString(",")

private fun openLink(context: Context, link: String): Boolean {
    if (link.isBlank()) return false
    return runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }.isSuccess
}
