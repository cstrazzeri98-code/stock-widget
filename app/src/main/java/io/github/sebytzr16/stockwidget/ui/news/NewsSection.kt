package io.github.sebytzr16.stockwidget.ui.news

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.NewsCategory
import io.github.sebytzr16.stockwidget.core.news.NewsFeed
import io.github.sebytzr16.stockwidget.ui.NewsLoad
import io.github.sebytzr16.stockwidget.ui.components.RowDivider

/** The detail screen's news list: category filters above stories with images and provenance. */
@Composable
fun NewsSectionContent(news: NewsLoad, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    var selectedNames by rememberSaveable { mutableStateOf("") }
    val selected = selectedNames.toCategories()
    Column(modifier.padding(top = 20.dp)) {
        Text(
            stringResource(R.string.news),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        when (news) {
            NewsLoad.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
            NewsLoad.Failed -> Text(
                stringResource(R.string.news_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            is NewsLoad.Ready -> {
                if (news.items.isEmpty()) {
                    Text(
                        stringResource(R.string.news_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                } else {
                    NewsCategoryChips(
                        selected = selected,
                        onToggle = { category -> selectedNames = selected.toggled(category).joinToString(",") { it.name } },
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                    val shown = NewsFeed.filter(news.items, selected)
                    if (shown.isEmpty()) {
                        Text(
                            stringResource(R.string.feed_filter_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    shown.forEachIndexed { i, item ->
                        if (i > 0) Box(Modifier.padding(horizontal = 20.dp)) { RowDivider() }
                        NewsStoryCard(item, onOpen = { onOpen(item.link) })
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
