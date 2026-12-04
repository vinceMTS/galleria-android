package app.galleria.folder

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Pure rules of selecting by dragging over the thumbnails (D-026), kept apart for tests. */
object DragSelection {
    /**
     * The selection while the finger is over [current], having started on [start]: the cells in
     * between take the state of the first one touched, everything else is as before the drag.
     */
    fun apply(before: Set<Long>, start: Int, current: Int, select: Boolean, idAt: (Int) -> Long?): Set<Long> {
        val range = if (start <= current) start..current else current..start
        val ids = range.mapNotNull(idAt)
        return if (select) before + ids else before - ids.toSet()
    }

    /**
     * Auto-scroll speed in px per frame when the finger is near an edge: positive near the top
     * (towards older files, the grid is bottom-up), negative near the bottom, 0 elsewhere.
     */
    fun autoScrollSpeed(y: Float, top: Float, bottom: Float, zone: Float, max: Float): Float = when {
        y < top + zone -> max * ((top + zone - y) / zone).coerceAtMost(1f)
        y > bottom - zone -> -max * ((y - (bottom - zone)) / zone).coerceAtMost(1f)
        else -> 0f
    }
}

/**
 * Where the visible cells are, so a finger position can be turned into a cell. Cells register
 * themselves only in selection mode; positions are read on demand, so scrolling costs nothing.
 */
class CellRegistry {
    internal val cells = HashMap<Int, LayoutCoordinates>()
    internal var grid: LayoutCoordinates? = null

    fun indexAt(position: Offset): Int? {
        val g = grid?.takeIf { it.isAttached } ?: return null
        for ((index, c) in cells) {
            if (!c.isAttached) continue
            if (Rect(g.localPositionOf(c, Offset.Zero), c.size.toSize()).contains(position)) return index
        }
        return null
    }
}

/** Registers a cell of [registry] (selection mode only). */
fun Modifier.registerCell(registry: CellRegistry?, index: Int): Modifier =
    if (registry == null) this else onPlaced { registry.cells[index] = it }

/**
 * Drag to select (D-026): in selection mode a sideways drag that starts on a cell selects (or,
 * if that cell was selected, deselects) every cell the finger passes over; near the top or bottom
 * edge the grid scrolls by itself. Up-and-down drags still scroll the grid.
 */
@Composable
fun Modifier.dragToSelect(
    enabled: Boolean,
    registry: CellRegistry,
    state: LazyGridState,
    selection: Set<Long>?,
    idAt: (Int) -> Long?,
    onSelection: (Set<Long>) -> Unit,
    edgeTop: Float,
    edgeBottom: Float,
): Modifier {
    val currentSelection by rememberUpdatedState(selection)
    val currentIdAt by rememberUpdatedState(idAt)
    val currentOnSelection by rememberUpdatedState(onSelection)
    val edges by rememberUpdatedState(edgeTop to edgeBottom)
    val drag = remember { DragState() }

    return this
        .onPlaced { registry.grid = it }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            coroutineScope {
                // Auto-scroll while the finger rests near an edge.
                launch {
                    while (isActive) {
                        withFrameNanos { }
                        val y = drag.position?.y ?: continue
                        val (top, bottom) = edges
                        val zone = 56.dp.toPx()
                        val speed = DragSelection.autoScrollSpeed(y, top, bottom, zone, max = 28.dp.toPx())
                        if (speed != 0f) {
                            state.scrollBy(speed)
                            drag.update(registry, currentIdAt, currentOnSelection)
                        }
                    }
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val start = registry.indexAt(down.position)
                    var moved = Offset.Zero
                    var selecting = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } > 1) break // a pinch, not a drag
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (!selecting) {
                            moved += change.positionChange()
                            if (moved.getDistance() < viewConfiguration.touchSlop) continue
                            if (start == null || abs(moved.x) <= abs(moved.y)) break // a scroll
                            val before = currentSelection ?: break
                            val first = currentIdAt(start) ?: break
                            drag.begin(before, start, select = first !in before)
                            selecting = true
                        }
                        change.consume()
                        drag.position = change.position
                        drag.update(registry, currentIdAt, currentOnSelection)
                    }
                    drag.end()
                }
            }
        }
}

private class DragState {
    private var before: Set<Long> = emptySet()
    private var start = -1
    private var select = true
    private var last = -1
    var position: Offset? = null

    fun begin(before: Set<Long>, start: Int, select: Boolean) {
        this.before = before
        this.start = start
        this.select = select
        last = -1
    }

    fun update(registry: CellRegistry, idAt: (Int) -> Long?, onSelection: (Set<Long>) -> Unit) {
        if (start < 0) return
        val p = position ?: return
        val index = registry.indexAt(p) ?: return
        if (index == last) return
        last = index
        onSelection(DragSelection.apply(before, start, index, select, idAt))
    }

    fun end() {
        start = -1
        position = null
    }
}
