package app.galleria.trash

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.galleria.R
import app.galleria.data.MediaEntity
import app.galleria.data.MediaRepository
import app.galleria.files.FileJobs
import app.galleria.files.TrashedItem
import app.galleria.folder.BottomUpGrid
import app.galleria.folder.Ltr
import app.galleria.folder.gridPadding
import app.galleria.media.MediaTile
import kotlin.math.ceil

/**
 * "Recently deleted" (D-043): what is in Android's trash, with the days left before Android
 * deletes it. Restore puts files back where they were; "Delete now" asks first and cannot be
 * undone. Newest deletions at the bottom, like the other grids.
 */
@Composable
fun RecentlyDeletedScreen(media: MediaRepository, jobs: FileJobs) {
    val trashed by media.trashed.collectAsStateWithLifecycle()
    // Ids picked in selection mode; null = not selecting.
    var selection by rememberSaveable { mutableStateOf<List<Long>?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val selected = selection?.toSet()
    // Expiring last = deleted most recently: bottom-right, the first cell of a bottom-up grid.
    val items = trashed.sortedByDescending { it.expiresMillis }
    val chosen = { items.filter { selected == null || it.id in selected } }

    BackHandler(enabled = selection != null) { selection = null }

    Box(Modifier.fillMaxSize()) {
        BottomUpGrid(
            columns = 4,
            state = rememberLazyGridState(),
            contentPadding = gridPadding(bottomExtra = 72.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(items, key = { it.id }) { item ->
                Ltr {
                    MediaTile(
                        media = item.asEntity(),
                        onClick = {
                            val s = selection ?: listOf()
                            selection = if (item.id in s) s - item.id else s + item.id
                        },
                        corner = 0.dp,
                        selected = selected?.let { item.id in it },
                        badge = daysLeftLabel(item),
                    )
                }
            }
        }
        if (items.isEmpty()) {
            Text(
                stringResource(R.string.trash_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(stringResource(R.string.trash_title), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (selected != null && selected.isNotEmpty()) pluralStringResource(R.plurals.selected_count, selected.size, selected.size)
                    else stringResource(R.string.trash_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (selection != null) {
                TextButton(onClick = { selection = null }) { Text(stringResource(R.string.select_cancel)) }
            }
        }

        if (items.isNotEmpty()) {
            // Without a selection the buttons act on everything in the trash.
            val n = if (selected.isNullOrEmpty()) items.size else selected.size
            val enabled = selected == null || selected.isNotEmpty()
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                TextButton(enabled = enabled, onClick = {
                    jobs.restore(chosen().map { it.uri })
                    selection = null
                }) {
                    Text(
                        if (selected.isNullOrEmpty()) stringResource(R.string.trash_restore_all)
                        else pluralStringResource(R.plurals.trash_restore_n, n, n),
                    )
                }
                TextButton(enabled = enabled, onClick = { confirmDelete = true }) {
                    Text(
                        if (selected.isNullOrEmpty()) stringResource(R.string.trash_delete_all)
                        else stringResource(R.string.trash_delete_now),
                        color = if (enabled) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        val n = chosen().size
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(pluralStringResource(R.plurals.trash_confirm_title, n, n)) },
            text = { Text(stringResource(R.string.trash_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    jobs.deleteForever(chosen().map { it.uri })
                    confirmDelete = false
                    selection = null
                }) { Text(stringResource(R.string.trash_delete_now), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.select_cancel)) } },
        )
    }
}

/** "12 g" before Android deletes the file. */
@Composable
private fun daysLeftLabel(item: TrashedItem): String {
    val days = ceil((item.expiresMillis - System.currentTimeMillis()) / 86_400_000.0).toInt().coerceAtLeast(0)
    return pluralStringResource(R.plurals.trash_days_left, days, days)
}

/** Enough of a [MediaEntity] for a thumbnail tile. */
private fun TrashedItem.asEntity() = MediaEntity(
    id = id, volume = volume, folderKey = "", folderName = "", relativePath = "", name = name, isVideo = isVideo,
    mimeType = null, dateTakenMillis = null, dateModifiedMillis = 0, dateMillis = 0, dateAddedMillis = 0,
    sizeBytes = 0, durationMillis = durationMillis, width = width, height = height,
)
