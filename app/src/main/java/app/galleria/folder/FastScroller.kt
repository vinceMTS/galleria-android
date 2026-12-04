package app.galleria.folder

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Pure geometry of the fast-scroll handle, kept apart for tests. */
object FastScroll {
    /** Shown only when the grid is several screens long. */
    fun worthShowing(itemCount: Int, columns: Int): Boolean = itemCount > columns * MIN_ROWS

    private const val MIN_ROWS = 30

    /** 0 = newest end (bottom), 1 = oldest end (top): the grid is bottom-up. */
    fun fraction(firstVisible: Int, itemCount: Int): Float =
        if (itemCount <= 1) 0f else (firstVisible.toFloat() / (itemCount - 1)).coerceIn(0f, 1f)

    /** The cell to jump to for a handle at [fraction], at the start of its row. */
    fun indexAt(fraction: Float, itemCount: Int, columns: Int): Int {
        if (itemCount <= 0) return 0
        val index = (fraction.coerceIn(0f, 1f) * (itemCount - 1)).roundToInt()
        return index - index % columns
    }
}

/**
 * Fast scroll (D-027): a handle on the right edge, shown while the grid scrolls and for a moment
 * after; dragging it jumps through the grid and shows where it is ([labelAt]: month and year, or
 * the initial letter when sorted by name).
 */
@Composable
fun FastScroller(
    state: LazyGridState,
    itemCount: Int,
    columns: Int,
    labelAt: (Int) -> String?,
    topPadding: Dp,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    if (!FastScroll.worthShowing(itemCount, columns)) return
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    val active = state.isScrollInProgress || dragging
    LaunchedEffect(active) {
        if (active) visible = true else {
            delay(1_800)
            visible = false
        }
    }
    val scrolled by remember(itemCount) { derivedStateOf { FastScroll.fraction(state.firstVisibleItemIndex, itemCount) } }
    val fraction = if (dragging) dragFraction else scrolled
    val currentCount by rememberUpdatedState(itemCount)
    val currentColumns by rememberUpdatedState(columns)
    var lastLabel by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(dragging) {
        // At the start of a drag, the label of where the grid is now.
        if (dragging) lastLabel = labelAt(state.firstVisibleItemIndex)
    }

    BoxWithConstraints(modifier.fillMaxSize().padding(top = topPadding + 8.dp, bottom = bottomPadding + 8.dp)) {
        val density = LocalDensity.current
        val thumbHeight = 52.dp
        val trackPx = with(density) { (maxHeight - thumbHeight).toPx() }.coerceAtLeast(1f)
        val thumbY = ((1f - fraction) * trackPx).roundToInt()
        val currentTrack by rememberUpdatedState(trackPx)
        val currentScrolled by rememberUpdatedState(scrolled)

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).offset { IntOffset(0, thumbY) },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Right after a jump the page may not be loaded yet: keep the last label meanwhile.
                val fresh = if (dragging) labelAt(FastScroll.indexAt(fraction, itemCount, columns)) else null
                if (fresh != null) lastLabel = fresh
                val label = if (dragging) fresh ?: lastLabel else null
                if (label != null) {
                    Text(
                        label,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
                Box(
                    Modifier
                        .size(width = 40.dp, height = thumbHeight)
                        .pointerInput(Unit) {
                            var y = 0f
                            detectVerticalDragGestures(
                                onDragStart = {
                                    y = (1f - currentScrolled) * currentTrack
                                    dragFraction = currentScrolled
                                    dragging = true
                                },
                                onDragEnd = { dragging = false },
                                onDragCancel = { dragging = false },
                            ) { change, dy ->
                                change.consume()
                                y = (y + dy).coerceIn(0f, currentTrack)
                                dragFraction = 1f - y / currentTrack
                                state.requestScrollToItem(FastScroll.indexAt(dragFraction, currentCount, currentColumns))
                            }
                        },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    // A pill with two grip lines: clearly something to grab, on light and dark photos.
                    Box(
                        Modifier
                            .padding(end = 4.dp)
                            .size(width = 24.dp, height = thumbHeight - 4.dp)
                            .background(
                                if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                                RoundedCornerShape(12.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val grip = if (dragging) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(2) {
                                Box(Modifier.size(width = 2.dp, height = 18.dp).background(grip, RoundedCornerShape(1.dp)))
                            }
                        }
                    }
                }
            }
        }
    }
}
