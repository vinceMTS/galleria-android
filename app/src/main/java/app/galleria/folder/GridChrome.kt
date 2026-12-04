package app.galleria.folder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.galleria.R
import app.galleria.data.MediaFilter

/** Height of the bottom bar of selection mode, above the navigation bar. */
val SELECTION_BAR_HEIGHT = 64.dp

/**
 * Header of a grid (D-027): name and number of items, "Sort and filter" and "Select"; in
 * selection mode "Cancel", the counter and "Select all" (D-026). The photos scroll under it.
 * While a filter is on, a label says so and removes it with a tap (D-025).
 */
@Composable
fun GridHeader(
    title: String,
    count: Int,
    filter: MediaFilter,
    onClearFilter: () -> Unit,
    onSort: () -> Unit,
    selection: Set<Long>?,
    onSelect: (() -> Unit)?,
    onCancelSelection: () -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selection != null) {
            TextButton(onClick = onCancelSelection) { Text(stringResource(R.string.select_cancel)) }
            Text(
                if (selection.isEmpty()) stringResource(R.string.select_hint)
                else pluralStringResource(R.plurals.selected_count, selection.size, selection.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onSelectAll) { Text(stringResource(R.string.select_all)) }
            return@Row
        }
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    pluralStringResource(R.plurals.items_count, count, count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (filter != MediaFilter.All) {
                    Text(
                        stringResource(if (filter == MediaFilter.Videos) R.string.filter_only_videos else R.string.filter_only_photos) + "  ✕",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .clickable(onClick = onClearFilter)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
        TextButton(onClick = onSort) { Text(stringResource(R.string.sort_button)) }
        if (onSelect != null) TextButton(onClick = onSelect) { Text(stringResource(R.string.select_button)) }
    }
}

/** The actions of the selection (D-026), at the bottom near the thumb. */
@Composable
fun SelectionActions(
    enabled: Boolean,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        TextButton(onClick = onShare, enabled = enabled) { Text(stringResource(R.string.action_share)) }
        TextButton(onClick = onCopy, enabled = enabled) { Text(stringResource(R.string.action_copy)) }
        TextButton(onClick = onMove, enabled = enabled) { Text(stringResource(R.string.action_move)) }
        TextButton(onClick = onDelete, enabled = enabled) {
            Text(stringResource(R.string.action_delete), color = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
        }
    }
}
