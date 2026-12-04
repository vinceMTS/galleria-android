package app.galleria.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.util.Size
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import coil3.size.Dimension
import kotlin.math.min
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * A thumbnail of a photo or a video, by MediaStore id.
 * [aspect] is long side / short side (≥ 1), see [thumbnailAspect].
 * [fast]: only Android's own thumbnail, shown while the sharp one is on its way (D-054 C).
 * [fit]: the whole picture, not the centred square ("Original proportions", D-027; previews).
 */
data class Thumbnail(
    val id: Long,
    val volume: String,
    val isVideo: Boolean,
    val aspect: Float = 1f,
    val fast: Boolean = false,
    val fit: Boolean = false,
)

/** Long side / short side from MediaStore's size, capped for panoramas; 1 if unknown. */
fun thumbnailAspect(width: Int?, height: Int?): Float {
    if (width == null || height == null || width <= 0 || height <= 0) return 1f
    return (maxOf(width, height).toFloat() / minOf(width, height)).coerceAtMost(MAX_ASPECT)
}

private const val MAX_ASPECT = 4f

/**
 * Whether the system thumbnail is sharp enough: tiles are cropped squares, so its short side
 * must cover the tile (a little tolerance avoids decoding the original for a few pixels).
 */
fun isSharpEnough(width: Int, height: Int, tilePx: Int, fit: Boolean = false): Boolean =
    (if (fit) maxOf(width, height) else min(width, height)) >= tilePx * 0.9f

/**
 * Loads thumbnails, never from the network (D-054):
 * - fast: Android's own thumbnail (`ContentResolver.loadThumbnail`), often the tiny preview stored
 *   inside the JPEG; skipped when the sharp one is already saved, since that arrives at once.
 * - sharp, grid-sized tiles: the app's saved thumbnail ([ThumbnailCache]), made the first time.
 * - sharp, larger tiles (big covers): made at their size and not saved.
 * The heavy part always waits its turn in [ThumbnailWork.heavy].
 */
class ThumbnailFetcher(
    private val data: Thumbnail,
    private val options: Options,
    private val resolver: ContentResolver,
    private val cache: ThumbnailCache,
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val px = (options.size.width as? Dimension.Pixels)?.px ?: DEFAULT_PX
        val bitmap = when {
            data.fast -> withContext(ThumbnailWork.quick) { fastThumbnail(px) }
            cache.covers(px) -> withContext(ThumbnailWork.quick) { cache.read(data.volume, data.id, px, data.fit) }
                ?: withContext(ThumbnailWork.heavy) {
                    // Another request (or the background preparation) may have made it meanwhile.
                    cache.read(data.volume, data.id, px, data.fit) ?: run {
                        currentCoroutineContext().ensureActive()
                        cache.make(data)
                    }
                }
            else -> withContext(ThumbnailWork.heavy) { largeThumbnail(px) }
        } ?: error("No thumbnail for ${data.uri()}")

        return ImageFetchResult(image = bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    private fun fastThumbnail(px: Int): Bitmap? {
        if (cache.covers(px) && cache.has(data.volume, data.id, data.fit)) return null
        return runCatching { resolver.loadThumbnail(data.uri(), Size(px, px), null) }.getOrNull()
    }

    private suspend fun largeThumbnail(px: Int): Bitmap? {
        val uri = data.uri()
        // loadThumbnail fits the image *inside* the box: ask for a box as large as the long side
        // will be. The aspect is used on both sides because MediaStore ignores the photo rotation.
        val box = if (data.fit) px else (px * data.aspect).toInt()
        val system = runCatching { resolver.loadThumbnail(uri, Size(box, box), null) }.getOrNull()
        if (system != null && isSharpEnough(system.width, system.height, px, data.fit)) return system
        currentCoroutineContext().ensureActive()
        return when {
            data.isVideo -> runCatching { videoFrame(resolver, uri, px, data.fit) }.getOrNull() ?: system
            else -> runCatching { decodeImage(resolver, uri, px, data.fit) }.getOrNull() ?: system
        }
    }

    class Factory(private val resolver: ContentResolver, private val cache: ThumbnailCache) : Fetcher.Factory<Thumbnail> {
        override fun create(data: Thumbnail, options: Options, imageLoader: ImageLoader): Fetcher =
            ThumbnailFetcher(data, options, resolver, cache)
    }

    class Key : Keyer<Thumbnail> {
        override fun key(data: Thumbnail, options: Options): String =
            "thumb:${data.volume}:${data.id}:${if (data.fast) "fast" else "sharp"}:${if (data.fit) "fit" else "crop"}:${options.size}"
    }

    private companion object {
        const val DEFAULT_PX = 256
    }
}

/*
 * SoftwareThumbnails: thumbnails stay in ordinary memory and the drawing thread copies each one
 * to the GPU when it first appears. Graphics-memory ("hardware") bitmaps were tried first, but
 * scrolling makes thousands of them and the garbage collector frees hundreds at once: the drawing
 * thread then stops for 90-190 ms to destroy their textures (trace of 2026-12-04, see 03).
 */
