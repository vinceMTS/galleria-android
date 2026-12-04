package app.galleria.media

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.galleria.data.MediaEntity
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter

/**
 * A square thumbnail of a photo or video, used by Recents and by every grid.
 * [media] is null while its page is not loaded yet (a grey cell keeps the grid's shape).
 * [selected]: null outside selection mode, otherwise whether this file is selected (D-026).
 * [fit]: the whole picture inside the square ("Original proportions", D-027).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaTile(
    media: MediaEntity?,
    onClick: () -> Unit,
    corner: Dp = 4.dp,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean? = null,
    fit: Boolean = false,
    badge: String? = null,
    modifier: Modifier = Modifier,
) {
    val scale = if (fit) ContentScale.Fit else ContentScale.Crop
    Box(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(corner))
            .background(if (fit) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant)
            .then(
                when {
                    media == null -> Modifier
                    onLongClick != null -> Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    else -> Modifier.clickable(onClick = onClick)
                },
            ),
    ) {
        if (media == null) return@Box
        val thumbnail = Thumbnail(media.id, media.volume, media.isVideo, thumbnailAspect(media.width, media.height), fit = fit)
        val sharp = rememberAsyncImagePainter(thumbnail, contentScale = scale)
        val sharpState by sharp.state.collectAsState()
        // D-054 C: Android's quick thumbnail underneath until the sharp one is ready.
        if (sharpState !is AsyncImagePainter.State.Success) {
            AsyncImage(
                model = thumbnail.copy(fast = true),
                contentDescription = null,
                contentScale = scale,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Image(
            painter = sharp,
            contentDescription = media.name,
            contentScale = scale,
            modifier = Modifier.fillMaxSize(),
        )
        // D-027: only videos get an indicator, their duration bottom right.
        if (media.isVideo && media.durationMillis != null) {
            Text(
                formatDuration(media.durationMillis),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        if (badge != null) {
            Text(
                badge,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        if (selected != null) SelectionMark(selected, Modifier.align(Alignment.TopEnd))
    }
}

/** The circle of selection mode: empty, or filled with a tick (D-026). */
@Composable
private fun SelectionMark(selected: Boolean, modifier: Modifier) {
    if (selected) {
        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.25f)))
    }
    Box(
        modifier
            .padding(5.dp)
            .size(22.dp)
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.2f), CircleShape)
            .border(1.5.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Text("✓", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

fun formatDuration(millis: Long): String {
    val total = millis / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
