package app.galleria.media

import android.content.Context
import android.os.PowerManager
import app.galleria.data.MediaDatabase
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Prepares the missing thumbnails in the background after the index is updated (D-054 D), so
 * that even the first scroll finds them ready, as Apple does. Newest files first, one at a time
 * at the lowest priority; it stops while battery saver is on and resumes at the next update.
 * Whatever is already saved is skipped, so being stopped (app closed) loses nothing.
 */
class ThumbnailPreparer(
    context: Context,
    private val db: MediaDatabase,
    private val cache: ThumbnailCache,
    private val scope: CoroutineScope,
) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val again = AtomicBoolean(false)
    private var job: Job? = null

    /** Called after every index update; if a pass is running, another one follows it. */
    @Synchronized
    fun start() {
        if (job?.isActive == true) {
            again.set(true)
            return
        }
        job = scope.launch(ThumbnailWork.background) {
            do {
                again.set(false)
                prepareMissing()
            } while (again.get())
        }
    }

    private suspend fun prepareMissing() {
        for (row in db.media().thumbnailOrder()) {
            currentCoroutineContext().ensureActive()
            if (power.isPowerSaveMode) return
            if (cache.has(row.volume, row.id)) continue
            runCatching {
                cache.make(Thumbnail(row.id, row.volume, row.isVideo, thumbnailAspect(row.width, row.height)))
            }
        }
    }
}
