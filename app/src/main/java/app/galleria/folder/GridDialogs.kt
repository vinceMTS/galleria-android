package app.galleria.folder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.galleria.R
import app.galleria.data.FolderSummary
import app.galleria.data.MediaEntity
import app.galleria.data.MediaFilter
import app.galleria.data.SortField
import app.galleria.data.SortOrder
import app.galleria.files.FileNames
import app.galleria.media.Thumbnail
import app.galleria.media.thumbnailAspect
import coil3.compose.AsyncImage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Sort and filter" (D-023, D-025, D-027): what to show (temporary), the order (one for every
 * folder; only the two dates in "All", always newest at the bottom), original proportions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SortFilterSheet(
    isAll: Boolean,
    sort: SortOrder,
    filter: MediaFilter,
    originalAspect: Boolean,
    onSort: (SortOrder) -> Unit,
    onFilter: (MediaFilter) -> Unit,
    onOriginalAspect: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SheetTitle(R.string.sort_show)
            val filters = MediaFilter.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                filters.forEachIndexed { i, f ->
                    SegmentedButton(
                        selected = f == filter,
                        onClick = { onFilter(f) },
                        shape = SegmentedButtonDefaults.itemShape(i, filters.size),
                        icon = {},
                    ) { Text(stringResource(filterLabel(f))) }
                }
            }

            SheetTitle(R.string.sort_by)
            val fields = if (isAll) listOf(SortField.DateTaken, SortField.DateAdded) else SortField.entries
            fields.forEach { field ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .selectable(
                            selected = field == sort.field,
                            role = Role.RadioButton,
                            onClick = { onSort(sort.copy(field = field)) },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = field == sort.field, onClick = null, modifier = Modifier.padding(8.dp))
                    Text(stringResource(fieldLabel(field)), style = MaterialTheme.typography.bodyLarge)
                }
            }

            if (!isAll) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    listOf(true, false).forEachIndexed { i, ascending ->
                        SegmentedButton(
                            selected = sort.ascending == ascending,
                            onClick = { onSort(sort.copy(ascending = ascending)) },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                            icon = {},
                        ) { Text(stringResource(directionLabel(sort.field, ascending)), maxLines = 1) }
                    }
                }
            } else {
                Text(
                    stringResource(R.string.sort_all_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onOriginalAspect(!originalAspect) }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sort_original_aspect), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.sort_original_aspect_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = originalAspect, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun SheetTitle(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, start = 4.dp),
    )
}

private fun filterLabel(f: MediaFilter) = when (f) {
    MediaFilter.All -> R.string.filter_all
    MediaFilter.Photos -> R.string.filter_photos
    MediaFilter.Videos -> R.string.filter_videos
}

private fun fieldLabel(f: SortField) = when (f) {
    SortField.DateTaken -> R.string.sort_date_taken
    SortField.DateAdded -> R.string.sort_date_added
    SortField.Name -> R.string.sort_name
    SortField.Size -> R.string.sort_size
    SortField.Duration -> R.string.sort_duration
}

/** In reading order: "ascending" = smallest at the top, largest at the bottom. */
private fun directionLabel(f: SortField, ascending: Boolean) = when (f) {
    SortField.DateTaken, SortField.DateAdded -> if (ascending) R.string.dir_newest_bottom else R.string.dir_newest_top
    SortField.Name -> if (ascending) R.string.dir_a_z else R.string.dir_z_a
    SortField.Size -> if (ascending) R.string.dir_largest_bottom else R.string.dir_largest_top
    SortField.Duration -> if (ascending) R.string.dir_longest_bottom else R.string.dir_longest_top
}

/** The quick actions of the long-press preview (D-026). */
enum class PreviewAction { Share, Select, Copy, Move, Cover, Delete }

/**
 * Long press on a thumbnail (D-026): the photo bigger, uncropped, with quick actions; a tap
 * outside closes it. "Use as cover" only inside a folder (D-010).
 */
@Composable
fun MediaPreview(media: MediaEntity, canSetCover: Boolean, onAction: (PreviewAction) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 520.dp).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = Thumbnail(media.id, media.volume, media.isVideo, thumbnailAspect(media.width, media.height), fit = true),
                    contentDescription = media.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 440.dp)
                        .clip(RoundedCornerShape(14.dp)),
                )
                Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(media.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                formatDate(media.dateMillis) + " · " + formatSize(media.sizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider()
                        PreviewRow(R.string.action_share) { onAction(PreviewAction.Share) }
                        PreviewRow(R.string.action_select) { onAction(PreviewAction.Select) }
                        PreviewRow(R.string.action_copy_to) { onAction(PreviewAction.Copy) }
                        PreviewRow(R.string.action_move_to) { onAction(PreviewAction.Move) }
                        if (canSetCover) PreviewRow(R.string.action_cover) { onAction(PreviewAction.Cover) }
                        PreviewRow(R.string.action_delete, color = MaterialTheme.colorScheme.error) { onAction(PreviewAction.Delete) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewRow(text: Int, color: Color = Color.Unspecified, onClick: () -> Unit) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyLarge,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
    )
}

fun formatDate(millis: Long): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
    else -> "%d kB".format((bytes / 1000).coerceAtLeast(1))
}

/**
 * Copy or Move (D-026): an existing folder, most recently changed first, or a new one (created
 * in Pictures). Moving into the folder the files are already in is not offered.
 */
@Composable
fun DestinationDialog(
    move: Boolean,
    count: Int,
    folders: List<FolderSummary>,
    currentFolderKey: String?,
    onPick: (Destination) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val title = pluralStringResource(if (move) R.plurals.move_title else R.plurals.copy_title, count, count)

    if (creating) {
        val valid = FileNames.folderName(name)
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.new_folder_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(stringResource(R.string.new_folder_name)) })
                    Text(stringResource(R.string.new_folder_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = valid != null, onClick = { valid?.let { onPick(Destination.New(it)) } }) {
                    Text(stringResource(if (move) R.string.action_move else R.string.action_copy))
                }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text(stringResource(R.string.back)) } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item {
                    Text(
                        "+  " + stringResource(R.string.new_folder_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { creating = true }
                            .padding(vertical = 14.dp, horizontal = 4.dp),
                    )
                }
                items(folders.filter { !move || it.folderKey != currentFolderKey }, key = { it.folderKey }) { folder ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPick(Destination.Existing(folder)) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            model = Thumbnail(folder.coverId, folder.coverVolume, folder.coverIsVideo, thumbnailAspect(folder.coverWidth, folder.coverHeight)),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(folder.folderName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                folder.relativePath.trimEnd('/'),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.select_cancel)) } },
    )
}
