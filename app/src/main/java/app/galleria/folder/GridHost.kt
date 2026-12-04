package app.galleria.folder

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import app.galleria.R
import app.galleria.data.MediaEntity
import app.galleria.data.MediaScope
import app.galleria.data.SortField
import app.galleria.data.SortOrder
import app.galleria.media.formatDuration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** What a grid screen has open on top of the grid. */
class GridUi {
    var sortOpen by mutableStateOf(false)
    var preview by mutableStateOf<MediaEntity?>(null)
    var transfer by mutableStateOf<TransferRequest?>(null)
}

data class TransferRequest(val ids: Set<Long>, val move: Boolean)

/**
 * The grid of a folder or of "All" → Tutte, with everything that goes with it: selection and
 * drag-to-select, long-press preview, fast-scroll handle (D-026, D-027). After a change of order
 * or filter the grid goes back to the bottom (D-024).
 */
@Composable
fun MediaGridBody(
    vm: GridViewModel,
    items: LazyPagingItems<MediaEntity>,
    state: LazyGridState,
    contentPadding: PaddingValues,
    ui: GridUi,
    onOpen: (MediaEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val columns by vm.columns.collectAsStateWithLifecycle()
    val fit by vm.originalAspect.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()

    LaunchedEffect(vm) {
        vm.query.filterNotNull().distinctUntilChanged().drop(1).collect { state.scrollToItem(0) }
    }

    Box(modifier) {
        PagedMediaGrid(
            items = items,
            columns = columns,
            onColumnsChange = vm::setColumns,
            state = state,
            contentPadding = contentPadding,
            onOpen = onOpen,
            selection = selection,
            onToggle = vm::toggle,
            onSelection = vm::setSelection,
            onLongPress = { ui.preview = it },
            fit = fit,
            // The whole screen: a short grid must still sit at the bottom (D-024).
            modifier = Modifier.fillMaxSize(),
        )
        FastScroller(
            state = state,
            itemCount = items.itemCount,
            columns = columns,
            labelAt = { i -> if (i in 0 until items.itemCount) items.peek(i)?.let { scrollLabel(it, sort ?: SortOrder()) } else null },
            topPadding = contentPadding.calculateTopPadding(),
            bottomPadding = contentPadding.calculateBottomPadding(),
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

/** What the fast-scroll handle shows (D-027): month and year, the initial, the size or the length. */
fun scrollLabel(media: MediaEntity, sort: SortOrder, locale: Locale = Locale.getDefault()): String = when (sort.field) {
    SortField.DateTaken, SortField.DateAdded -> {
        val millis = if (sort.field == SortField.DateAdded) media.dateAddedMillis else media.dateMillis
        val ym = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        Periods.monthLabel("%04d-%02d".format(ym.year, ym.monthValue), locale).replaceFirstChar { it.uppercase(locale) }
    }
    SortField.Name -> media.name.firstOrNull()?.uppercase(locale) ?: "#"
    SortField.Size -> formatSize(media.sizeBytes)
    SortField.Duration -> media.durationMillis?.let(::formatDuration) ?: "0:00"
}

/** Runs the selection's actions (D-026); shared by the bottom bar and the preview. */
class GridActions(
    val share: (Set<Long>) -> Unit,
    val copy: (Set<Long>) -> Unit,
    val move: (Set<Long>) -> Unit,
    val delete: (Set<Long>) -> Unit,
)

@Composable
fun rememberGridActions(vm: GridViewModel, ui: GridUi): GridActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shareFailed = stringResource(R.string.share_failed)
    return remember(vm, ui) {
        GridActions(
            share = { ids ->
                scope.launch {
                    val intent = runCatching { vm.shareIntent(ids) }.getOrNull()
                    if (intent == null) vm.message(shareFailed) else try {
                        context.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        vm.message(shareFailed)
                    }
                }
            },
            copy = { ids -> ui.transfer = TransferRequest(ids, move = false) },
            move = { ids -> ui.transfer = TransferRequest(ids, move = true) },
            delete = { ids -> vm.trash(ids) },
        )
    }
}

/** Sort sheet, preview and destination dialog of a grid screen. */
@Composable
fun GridOverlays(vm: GridViewModel, ui: GridUi, actions: GridActions) {
    val sort by vm.sort.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val fit by vm.originalAspect.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()

    if (ui.sortOpen) {
        SortFilterSheet(
            isAll = vm.scope == MediaScope.All,
            sort = sort ?: SortOrder(),
            filter = filter,
            originalAspect = fit,
            onSort = vm::setSort,
            onFilter = vm::setFilter,
            onOriginalAspect = vm::setOriginalAspect,
            onDismiss = { ui.sortOpen = false },
        )
    }

    ui.preview?.let { media ->
        MediaPreview(
            media = media,
            canSetCover = vm.scope is MediaScope.Folder,
            onDismiss = { ui.preview = null },
            onAction = { action ->
                ui.preview = null
                val ids = setOf(media.id)
                when (action) {
                    PreviewAction.Share -> actions.share(ids)
                    PreviewAction.Select -> vm.startSelection(media.id)
                    PreviewAction.Copy -> actions.copy(ids)
                    PreviewAction.Move -> actions.move(ids)
                    PreviewAction.Cover -> vm.setCover(media)
                    PreviewAction.Delete -> actions.delete(ids)
                }
            },
        )
    }

    ui.transfer?.let { request ->
        DestinationDialog(
            move = request.move,
            count = request.ids.size,
            folders = folders,
            currentFolderKey = (vm.scope as? MediaScope.Folder)?.folderKey,
            onPick = { destination ->
                ui.transfer = null
                vm.transfer(request.ids, destination, request.move)
            },
            onDismiss = { ui.transfer = null },
        )
    }
}
