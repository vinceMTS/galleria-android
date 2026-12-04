package app.galleria

import android.app.Application
import app.galleria.data.MediaDatabase
import app.galleria.data.MediaRepository
import app.galleria.data.Settings
import app.galleria.files.FileJobs
import app.galleria.files.MediaFiles
import app.galleria.media.ThumbnailCache
import app.galleria.media.ThumbnailFetcher
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/** Hand-wired dependencies (D-032: no Hilt). */
class AppContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob())
    val database = MediaDatabase.create(app)
    val settings = Settings(app)

    /** Saved thumbnails (D-054 B), as large as a tile of the 3-column grid. */
    val thumbnails = app.resources.displayMetrics.let { ThumbnailCache(app, minOf(it.widthPixels, it.heightPixels) / 3) }
    val files = MediaFiles(app)
    val media = MediaRepository(app, database, scope, thumbnails, files)

    /** Actions on files (D-026), running in the app's scope; after each one the index is updated. */
    val jobs = FileJobs(app, files, scope, onChanged = { media.syncInBackground() })
}

class GalleriaApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(ThumbnailFetcher.Factory(contentResolver, container.thumbnails))
                add(ThumbnailFetcher.Key())
            }
            .build()
}
