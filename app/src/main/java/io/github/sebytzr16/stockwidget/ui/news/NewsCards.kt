package io.github.sebytzr16.stockwidget.ui.news

import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.NewsCategory
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import java.util.Calendar

@StringRes
fun newsCategoryLabel(category: NewsCategory): Int = when (category) {
    NewsCategory.NEWS -> R.string.news_category_news
    NewsCategory.OFFICIAL -> R.string.news_category_official
    NewsCategory.INSIDER -> R.string.news_category_insider
    NewsCategory.ANALYST_RUMOR -> R.string.news_category_analyst
}

/** Toggleable category filters, in a row that scrolls rather than squeezing at larger font sizes. */
@Composable
fun NewsCategoryChips(
    selected: Set<NewsCategory>,
    onToggle: (NewsCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        enumValues<NewsCategory>().forEach { category ->
            FilterChip(
                selected = category in selected,
                onClick = { onToggle(category) },
                label = { Text(stringResource(newsCategoryLabel(category)), maxLines = 1) },
            )
        }
    }
}

/** One story: category badge, headline, source, relative and absolute time, and its image. */
@Composable
fun NewsStoryCard(item: NewsItem, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val text3 = LocalPalette.current.text3
    val source = if (item.sourceName.isBlank()) stringResource(R.string.news_source_unknown) else item.sourceName
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NewsCategoryBadge(item.category)
                if (item.isUnverified) {
                    Text(
                        stringResource(R.string.news_unverified),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Text(
                item.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                listOf(source, newsTimeLabel(context, item.time)).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = text3,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (item.alsoReportedBy.isNotEmpty()) {
                Text(
                    stringResource(R.string.news_also_reported_by, item.alsoReportedBy.joinToString(", ")),
                    style = MaterialTheme.typography.labelSmall,
                    color = text3,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        NewsThumbnail(item.thumbnailUrl, item.title)
    }
}

@Composable
fun NewsCategoryBadge(category: NewsCategory) {
    val color = when (category) {
        NewsCategory.OFFICIAL -> MaterialTheme.colorScheme.tertiary
        NewsCategory.INSIDER -> MaterialTheme.colorScheme.primary
        NewsCategory.ANALYST_RUMOR -> MaterialTheme.colorScheme.secondary
        NewsCategory.NEWS -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        stringResource(newsCategoryLabel(category)),
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * The story's image, or a neutral placeholder while it loads or when the source has none.
 * The headline is the content description so TalkBack reads what the picture belongs to.
 */
@Composable
private fun NewsThumbnail(url: String?, headline: String) {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = if (url.isNullOrBlank()) null else NewsImageLoader.load(context, url)
    }
    Box(
        Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = headline,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AppIcon(R.drawable.ic_image, null, Modifier.size(24.dp), tint = LocalPalette.current.text3)
        }
    }
}

/** "2 h ago · Nov 28, 3:55 PM", with the year only when the story is older than this one. */
fun newsTimeLabel(context: Context, time: Long): String {
    if (time <= 0L) return ""
    val now = System.currentTimeMillis()
    val relative = DateUtils.getRelativeTimeSpanString(
        time,
        now,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()
    var flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME
    if (yearOf(time) != yearOf(now)) flags = flags or DateUtils.FORMAT_SHOW_YEAR
    return relative + " · " + DateUtils.formatDateTime(context, time, flags)
}

private fun yearOf(time: Long): Int = Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.YEAR)
