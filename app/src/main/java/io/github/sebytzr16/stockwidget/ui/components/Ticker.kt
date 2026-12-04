package io.github.sebytzr16.stockwidget.ui.components

import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Fixed card height, so a data update never moves the content below the ticker. */
val TickerHeight = 48.dp

/** Height of the compact market-movers ticker. */
val MoversTickerHeight = 32.dp

/**
 * Timing and loop maths for [AutoTicker]. Pure functions, so the behaviour is unit-testable
 * without Compose or a device.
 */
object TickerMath {

    /** Pixels to travel in [dtSeconds] at [speedDpPerSec] on a screen with [density]. */
    fun stepPx(speedDpPerSec: Float, density: Float, dtSeconds: Float): Float {
        if (!speedDpPerSec.isFinite() || speedDpPerSec <= 0f) return 0f
        if (!density.isFinite() || density <= 0f) return 0f
        if (!dtSeconds.isFinite() || dtSeconds <= 0f) return 0f
        return speedDpPerSec * density * dtSeconds
    }

    /**
     * Moves a first-visible index from a repeated copy back into the first copy. Subtracting one
     * whole cycle keeps the pixels identical, so the loop has no visible seam.
     */
    fun normalizeIndex(firstVisibleIndex: Int, baseCount: Int): Int =
        if (baseCount <= 0) 0 else if (firstVisibleIndex >= baseCount) firstVisibleIndex - baseCount else firstVisibleIndex

    /**
     * One copy while the content fits the viewport (or there is nothing to loop), otherwise three
     * so the seam stays off-screen. A static row [animate]s nothing and only needs one copy:
     * repeating it would make swipes walk the same items several times and make TalkBack announce
     * each item repeatedly.
     */
    fun copies(baseCount: Int, contentFits: Boolean, animate: Boolean = true): Int =
        if (!animate || contentFits || baseCount <= 1) 1 else 3

    /**
     * Copies the row should render right now. Until the row is measured again for a new set of
     * items it shows a single copy, so a changed list can never keep a stale loop or stay clipped.
     */
    fun displayCopies(baseCount: Int, contentFits: Boolean, animate: Boolean, measured: Boolean): Int =
        if (!measured) 1 else copies(baseCount, contentFits, animate)

    /** True only when the measured row really needs the animation. */
    fun shouldScroll(
        measured: Boolean,
        contentFits: Boolean,
        enabled: Boolean,
        reducedMotion: Boolean,
        itemCount: Int,
    ): Boolean = measured && enabled && !reducedMotion && !contentFits && itemCount > 1

    /** The copy a rendered entry belongs to; entries are the base list repeated in order. */
    fun copyIndexOf(entryIndex: Int, baseCount: Int): Int =
        if (baseCount <= 0) 0 else Math.floorDiv(entryIndex, baseCount)

    /** The item inside one copy for a rendered entry. */
    fun itemIndexOf(entryIndex: Int, baseCount: Int): Int =
        if (baseCount <= 0) 0 else Math.floorMod(entryIndex, baseCount)

    /** Repeats [items] [copies] times in order; the input list itself is never modified. */
    fun <T> repeat(items: List<T>, copies: Int): List<T> {
        if (copies <= 1 || items.isEmpty()) return items
        return List(items.size * copies) { items[itemIndexOf(it, items.size)] }
    }

    /** The system's "remove animations" accessibility setting reports a duration scale of zero. */
    fun isReducedMotion(animatorDurationScale: Float): Boolean = animatorDurationScale == 0f

    /** How long a touch or swipe keeps the ticker still. */
    const val RESUME_DELAY_MS = 3_000L
}

/** One copy of an item, so the LazyRow key can tell repeated copies apart. */
private data class TickerEntry<T>(val copy: Int, val item: T)

/**
 * A slow right-to-left ticker. The row scrolls continuously while it has more content than fits
 * the viewport; touching it pauses the scroll (swipes and flings still work) and it resumes after
 * about three seconds of inactivity. It stays still when [enabled] is false, when the system's
 * remove-animations setting is on, or while the screen is not started.
 *
 * The ticker only renders [items]; all data loading stays with the caller. [key] must be stable
 * for an item's identity (e.g. its symbol): it is the LazyRow key and the signal for re-measuring
 * when the set of items changes. [itemWidthFraction] sizes cards against the bounded row viewport
 * when supplied, and otherwise lets their content determine the width.
 */
@Composable
fun <T> AutoTicker(
    items: List<T>,
    key: (T) -> Any,
    speedDpPerSec: Float,
    enabled: Boolean,
    onItemClick: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = TickerHeight,
    contentPadding: PaddingValues = PaddingValues(),
    itemWidthFraction: Float? = null,
    itemContent: @Composable (T) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val reducedMotion = remember(context) {
        TickerMath.isReducedMotion(
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f),
        )
    }
    // The item keys, not the values: a price update must not re-measure (and briefly collapse)
    // the loop, but a different set of items may need a different copy count and a fresh scroll.
    val signature = remember(items) { items.map(key) }
    var fits by remember { mutableStateOf(true) }
    var measured by remember { mutableStateOf(false) }
    val animate = enabled && !reducedMotion
    var paused by remember(animate) { mutableStateOf(false) }
    val resumeJob = remember(animate) { arrayOfNulls<Job>(1) }

    // Measured at the start of the row while a single copy is on screen: scrolling means the
    // content is wider than the row. Resetting on a signature change also discards a restored
    // scroll position and a "fits" value that may be stale for the new widths.
    LaunchedEffect(signature, animate) {
        fits = true
        measured = false
        if (!animate || signature.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo }
            .first { info -> info.totalItemsCount == signature.size && info.visibleItemsInfo.isNotEmpty() }
        listState.scrollToItem(0)
        fits = !listState.canScrollForward && !listState.canScrollBackward
        measured = true
    }

    val copies = TickerMath.displayCopies(items.size, fits, animate, measured)
    val entries = remember(items, copies) {
        val repeated = TickerMath.repeat(items, copies)
        repeated.mapIndexed { index, item ->
            TickerEntry(TickerMath.copyIndexOf(index, items.size), item)
        }
    }

    val scrolling = TickerMath.shouldScroll(measured, fits, enabled, reducedMotion, items.size) && !paused
    LaunchedEffect(scrolling, speedDpPerSec, density, items.size) {
        if (!scrolling) return@LaunchedEffect
        val baseCount = items.size
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastFrame = 0L
            while (true) {
                val now = withFrameNanos { it }
                if (lastFrame != 0L) {
                    val dt = (now - lastFrame) / 1_000_000_000f
                    val step = TickerMath.stepPx(speedDpPerSec, density, dt)
                    if (step > 0f) {
                        listState.scrollBy(step)
                        val first = listState.firstVisibleItemIndex
                        if (first >= baseCount) {
                            listState.scrollToItem(TickerMath.normalizeIndex(first, baseCount), listState.firstVisibleItemScrollOffset)
                        }
                    }
                }
                lastFrame = now
            }
        }
    }

    val pauseOnTouch = if (animate) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                // Observe the gesture without consuming movement from the LazyRow.
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                paused = true
                resumeJob[0]?.cancel()
                do {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
                resumeJob[0] = scope.launch {
                    delay(TickerMath.RESUME_DELAY_MS)
                    paused = false
                }
            }
        }
    } else {
        Modifier
    }
    LazyRow(
        state = listState,
        modifier = modifier.height(height).then(pauseOnTouch),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(entries, key = { entry -> "${entry.copy}:${key(entry.item)}" }) { entry ->
            val width = if (itemWidthFraction != null) Modifier.fillParentMaxWidth(itemWidthFraction) else Modifier
            Box(
                width.fillMaxHeight()
                    .clickable(role = Role.Button) { onItemClick(entry.item) },
            ) {
                itemContent(entry.item)
            }
        }
    }
}
