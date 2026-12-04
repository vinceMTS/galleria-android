package app.galleria.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import android.util.Size
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher

/**
 * Thread pools for thumbnails (D-054 A). The heavy work (decoding originals) runs a few at a
 * time and at low priority, so the interface thread always gets the processor. Requests waiting
 * in a pool are cancelled by Coil when their tile leaves the screen.
 */
object ThumbnailWork {
    /** Saved thumbnails and Android's own: quick reads. */
    val quick: CoroutineDispatcher = pool("thumb-quick", 3, Process.THREAD_PRIORITY_BACKGROUND)

    /** Originals reduced to thumbnail size. */
    val heavy: CoroutineDispatcher = pool("thumb-heavy", 2, Process.THREAD_PRIORITY_BACKGROUND)

    /** Background preparation (D-054 D): one at a time, lowest priority. */
    val background: CoroutineDispatcher = pool("thumb-background", 1, Process.THREAD_PRIORITY_LOWEST)

    private fun pool(name: String, threads: Int, priority: Int): CoroutineDispatcher =
        Executors.newFixedThreadPool(threads) { task ->
            Thread({ Process.setThreadPriority(priority); task.run() }, name).apply { isDaemon = true }
        }.asCoroutineDispatcher()
}

/**
 * Thumbnails saved once in the app's cache folder (D-054 B), as Apple and Google do: scrolling
 * never has to reduce the same original twice. Android may empty the folder when space is
 * short; thumbnails are then made again. Only the app's own cache is written, never the files.
 *
 * One square per file, [sizePx] on a side (a tile of the 3-column grid, the largest one):
 * smaller tiles decode it smaller. With "Original proportions" (D-027) a second, uncropped
 * version is saved beside it, its long side [sizePx].
 */
class ThumbnailCache(context: Context, val sizePx: Int) {
    private val resolver: ContentResolver = context.contentResolver
    private val root = File(context.cacheDir, "thumbs-v1-$sizePx")

    private fun folder(volume: String) = File(root, volume)
    private fun file(volume: String, id: Long, fit: Boolean = false) =
        File(folder(volume), if (fit) "$id.fit.webp" else "$id.webp")

    fun has(volume: String, id: Long, fit: Boolean = false): Boolean = file(volume, id, fit).isFile

    /** Whether a tile of [px] is served from this cache (bigger ones would look soft). */
    fun covers(px: Int): Boolean = usesThumbnailCache(px, sizePx)

    /** The saved thumbnail with a side of about [px], or null if there is none. */
    fun read(volume: String, id: Long, px: Int, fit: Boolean = false): Bitmap? {
        val f = file(volume, id, fit)
        if (!f.isFile) return null
        return runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { decoder, info, _ ->
                // Ordinary memory, not graphics memory: see SoftwareThumbnails in Thumbnails.kt.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val long = maxOf(w, h)
                if (px < long) {
                    val scale = px.toFloat() / long
                    decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
                }
            }
        }.onFailure { f.delete() }.getOrNull()
    }

    /**
     * Makes the thumbnail and saves it: Android's own if it is sharp enough, otherwise the
     * original reduced (photos with the EXIF rotation, videos from a frame). Returns it, or null.
     */
    fun make(data: Thumbnail): Bitmap? {
        val uri = data.uri()
        val box = if (data.fit) sizePx else (sizePx * data.aspect).toInt()
        val system = runCatching { resolver.loadThumbnail(uri, Size(box, box), null) }.getOrNull()
        val source = when {
            system != null && isSharpEnough(system.width, system.height, sizePx, data.fit) -> system
            data.isVideo -> runCatching { videoFrame(resolver, uri, sizePx, data.fit) }.getOrNull() ?: system
            else -> runCatching { decodeImage(resolver, uri, sizePx, data.fit) }.getOrNull() ?: system
        } ?: return null
        val result = if (data.fit) fitInside(source, sizePx) else centerSquare(source, sizePx)
        save(data.volume, data.id, result, data.fit)
        return result
    }

    /** Files changed or gone (from the index): their thumbnails are made again when needed. */
    fun remove(volume: String, ids: Collection<Long>) {
        for (id in ids) {
            file(volume, id).delete()
            file(volume, id, fit = true).delete()
        }
    }

    /** MediaStore was rebuilt and its ids may now point to other files. */
    fun clearVolume(volume: String) {
        folder(volume).deleteRecursively()
    }

    private fun save(volume: String, id: Long, bitmap: Bitmap, fit: Boolean) {
        val dir = folder(volume)
        dir.mkdirs()
        // Written aside and renamed: a half-written file is never read, even if the app is killed.
        val tmp = File(dir, "$id.${System.nanoTime()}.tmp")
        runCatching {
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, QUALITY, it) }
            if (!tmp.renameTo(file(volume, id, fit))) tmp.delete()
        }.onFailure { tmp.delete() }
    }

    private companion object {
        const val QUALITY = 80
    }
}

fun Thumbnail.uri(): Uri {
    val collection = if (isVideo) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume)
    return ContentUris.withAppendedId(collection, id)
}

/** A tile is served from the cache up to a little above its size (the same tolerance as [isSharpEnough]). */
fun usesThumbnailCache(px: Int, cachePx: Int): Boolean = px <= cachePx / 0.9f

/** The centred square of a [width]×[height] image: x, y and side. */
fun centerSquareOf(width: Int, height: Int): Triple<Int, Int, Int> {
    val side = min(width, height)
    return Triple((width - side) / 2, (height - side) / 2, side)
}

/** The centred square of [source], [px] on a side, as a software bitmap that can be saved. */
private fun centerSquare(source: Bitmap, px: Int): Bitmap {
    val soft = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
    val (x, y, side) = centerSquareOf(soft.width, soft.height)
    val square = if (side == soft.width && side == soft.height) soft else Bitmap.createBitmap(soft, x, y, side, side)
    return if (side == px) square else Bitmap.createScaledBitmap(square, px, px, true)
}

/** A software copy of [source] whose long side is at most [px]. */
private fun fitInside(source: Bitmap, px: Int): Bitmap {
    val soft = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
    val long = maxOf(soft.width, soft.height)
    if (long <= px) return soft
    val scale = px.toFloat() / long
    return Bitmap.createScaledBitmap(
        soft, (soft.width * scale).roundToInt().coerceAtLeast(1), (soft.height * scale).roundToInt().coerceAtLeast(1), true,
    )
}

/**
 * Decodes the photo so that its short side (or, with [fit], its long side) is [px]; the original
 * file is only read.
 */
internal fun decodeImage(resolver: ContentResolver, uri: Uri, px: Int, fit: Boolean = false): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val w = info.size.width
        val h = info.size.height
        val scale = px.toFloat() / (if (fit) maxOf(w, h) else min(w, h))
        if (scale < 1f) {
            decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
        }
    }

/** A frame from the video, short side (or, with [fit], long side) about [px]. */
internal fun videoFrame(resolver: ContentResolver, uri: Uri, px: Int, fit: Boolean = false): Bitmap? =
    resolver.openFileDescriptor(uri, "r")?.use { fd ->
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(fd.fileDescriptor)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            if (w == null || h == null || w <= 0 || h <= 0) {
                retriever.frameAtTime
            } else {
                val scale = (px.toFloat() / (if (fit) maxOf(w, h) else min(w, h))).coerceAtMost(1f)
                retriever.getScaledFrameAtTime(
                    -1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    (w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
    }
