package app.galleria.folder

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import app.galleria.data.MediaEntity
import app.galleria.data.MediaFilter

/** Inside a folder (D-027): only the grid, newest at the bottom by default (D-024). */
@Composable
fun FolderGridScreen(folderName: String, viewModel: GridViewModel, onOpen: (MediaEntity) -> Unit) {
    val items = viewModel.items.collectAsLazyPagingItems()
    val count by viewModel.count.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    val ui = remember { GridUi() }
    val actions = rememberGridActions(viewModel, ui)

    BackHandler(enabled = selection != null) { viewModel.endSelection() }

    Box(Modifier.fillMaxSize()) {
        MediaGridBody(
            vm = viewModel,
            items = items,
            state = gridState,
            contentPadding = gridPadding(bottomExtra = if (selection != null) SELECTION_BAR_HEIGHT else 4.dp),
            ui = ui,
            onOpen = onOpen,
            modifier = Modifier.fillMaxSize(),
        )
        GridHeader(
            title = folderName,
            count = count,
            filter = filter,
            onClearFilter = { viewModel.setFilter(MediaFilter.All) },
            onSort = { ui.sortOpen = true },
            selection = selection,
            onSelect = { viewModel.startSelection() },
            onCancelSelection = viewModel::endSelection,
            onSelectAll = viewModel::toggleAll,
        )
        selection?.let { selected ->
            SelectionActions(
                enabled = selected.isNotEmpty(),
                onShare = { actions.share(selected) },
                onCopy = { actions.copy(selected) },
                onMove = { actions.move(selected) },
                onDelete = { actions.delete(selected) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        GridOverlays(viewModel, ui, actions)
    }
}

/** Room for the top bar above and the system bars (plus [bottomExtra]) below. */
@Composable
internal fun gridPadding(bottomExtra: Dp, horizontal: Dp = 0.dp): PaddingValues = PaddingValues(
    start = horizontal,
    end = horizontal,
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + GRID_TOP_BAR_HEIGHT,
    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + bottomExtra,
)
