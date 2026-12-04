package app.galleria.files

import android.app.PendingIntent
import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import androidx.core.content.FileProvider
import app.galleria.data.MediaEntity
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A file in Android's trash (D-043), as shown by "Recently deleted". */
data class TrashedItem(
    val id: Long,
    val volume: String,
    val isVideo: Boolean,
    val name: String,
    /** When Android deletes it for good. */
    val expiresMillis: Long,
    val durationMillis: Long?,
    val width: Int?,
    val height: Int?,
) {
    val uri: Uri get() = mediaUri(volume, id, isVideo)
}

/** What a trash, restore or delete did: [pending] still needs the user's OK in a system dialog. */
data class MediaChange(val done: List<Uri>, val pending: PendingIntent?)

/** The outcome of Copy or Move (D-026, D-042). */
data class TransferResult(
    val done: Int,
    /** Names of files that could not be copied; their originals are untouched. */
    val failed: List<String>,
    /** Move only: copied and verified, but the original could not be deleted. */
    val notDeleted: List<String>,
)

fun mediaUri(volume: String, id: Long, isVideo: Boolean): Uri {
    val collection = if (isVideo) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume)
    return ContentUris.withAppendedId(collection, id)
}

val MediaEntity.uri: Uri get() = mediaUri(volume, id, isVideo)

/**
 * Every change to the user's files goes through here (D-042, D-043): nothing else in the app
 * writes, moves or deletes a photo or a video.
 *
 * - Delete never deletes: the file goes to Android's trash for 30 days (D-043).
 * - Move is always copy → verify → delete the original, so a file is never lost (D-026).
 * - Copy and Move keep the original modification date (D-029) and tell MediaStore afterwards.
 * - Sharing a photo with a location shares a copy without it; the original is untouched (D-045).
 */
class MediaFiles(private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver

    // ---------------------------------------------------------------- trash (D-043)

    /** Moves files to Android's trash, or (with [trashed] false) brings them back. */
    suspend fun setTrashed(uris: List<Uri>, trashed: Boolean): MediaChange = withContext(Dispatchers.IO) {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (trashed) 1 else 0) }
        // With all files access Android usually accepts the change directly, without a dialog.
        for (uri in uris) runCatching { resolver.update(uri, values, null) }
        val states = trashedStates(uris)
        val done = uris.filter { states[it] == trashed }
        val left = uris - done.toSet()
        val pending = if (left.isEmpty()) null else MediaStore.createTrashRequest(resolver, left, trashed)
        MediaChange(done, pending)
    }

    /** Deletes files for good: only from "Recently deleted", after the user confirmed. */
    suspend fun deleteForever(uris: List<Uri>): MediaChange = withContext(Dispatchers.IO) {
        val extras = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
        for (uri in uris) runCatching { resolver.delete(uri, extras) }
        val states = trashedStates(uris)
        val done = uris.filter { it !in states }
        val left = uris - done.toSet()
        val pending = if (left.isEmpty()) null else MediaStore.createDeleteRequest(resolver, left)
        MediaChange(done, pending)
    }

    /** uri → is it in the trash; files that no longer exist are missing from the map. */
    private fun trashedStates(uris: List<Uri>): Map<Uri, Boolean> {
        val result = HashMap<Uri, Boolean>()
        for (uri in uris) {
            val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
            runCatching {
                resolver.query(uri, arrayOf(MediaStore.MediaColumns.IS_TRASHED), args, null)?.use { c ->
                    if (c.moveToFirst()) result[uri] = c.getInt(0) == 1
                }
            }
        }
        return result
    }

    /** The files in Android's trash, the ones expiring first at the top. */
    suspend fun trashed(): List<TrashedItem> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            FileColumns._ID, FileColumns.VOLUME_NAME, FileColumns.MEDIA_TYPE, FileColumns.DISPLAY_NAME,
            FileColumns.DATE_EXPIRES, FileColumns.DURATION, FileColumns.WIDTH, FileColumns.HEIGHT,
        )
        val args = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})",
            )
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${FileColumns.DATE_EXPIRES} ASC")
        }
        val items = ArrayList<TrashedItem>()
        runCatching {
            resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), projection, args, null)?.use { c ->
                fun Int.longOrNull() = if (c.isNull(this)) null else c.getLong(this)
                fun Int.intOrNull() = if (c.isNull(this)) null else c.getInt(this)
                while (c.moveToNext()) {
                    items += TrashedItem(
                        id = c.getLong(0),
                        volume = c.getString(1) ?: continue,
                        isVideo = c.getInt(2) == FileColumns.MEDIA_TYPE_VIDEO,
                        name = c.getString(3) ?: "",
                        expiresMillis = (4.longOrNull() ?: 0L) * 1000, // seconds in MediaStore
                        durationMillis = 5.longOrNull(),
                        width = 6.intOrNull(),
                        height = 7.intOrNull(),
                    )
                }
            }
        }
        items
    }

    // ---------------------------------------------------------------- copy and move (D-026, D-042)

    /** The folder on disk of an indexed folder, from its volume and relative path. */
    fun folderDir(volume: String, relativePath: String): File? = volumeDir(volume)?.let { File(it, relativePath) }

    /** A new folder chosen as destination: it goes in Pictures, on the phone's own storage. */
    fun newFolderDir(name: String): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), name)

    private fun volumeDir(volume: String): File? =
        context.getSystemService(StorageManager::class.java).storageVolumes
            .firstOrNull { it.mediaStoreVolumeName == volume }?.directory

    private fun fileOf(media: MediaEntity): File? = folderDir(media.volume, media.relativePath)?.let { File(it, media.name) }

    /**
     * Copies (or moves) [items] into [dest]. Each file: copy under a hidden temporary name →
     * check that the copy has the same length and the same CRC-32 as the original → give it its
     * name and the original modification date → (move only) delete the original. Names already
     * taken get " (1)", " (2)"… : nothing is ever overwritten.
     */
    suspend fun transfer(
        items: List<MediaEntity>,
        dest: File,
        move: Boolean,
        onProgress: (Int) -> Unit,
    ): TransferResult = withContext(Dispatchers.IO) {
        val failed = ArrayList<String>()
        val notDeleted = ArrayList<String>()
        val toScan = ArrayList<String>()
        var done = 0
        if (!dest.isDirectory && !dest.mkdirs()) {
            return@withContext TransferResult(0, items.map { it.name }, emptyList())
        }
        try {
            items.forEachIndexed { i, media ->
                currentCoroutineContext().ensureActive()
                onProgress(i)
                val source = fileOf(media)
                when {
                    source == null || !source.isFile -> failed += media.name
                    move && source.parentFile?.canonicalPath == dest.canonicalPath -> done++ // already there
                    else -> {
                        val target = copyVerified(source, dest)
                        if (target == null) {
                            failed += media.name
                        } else {
                            toScan += target.path
                            done++
                            if (move) {
                                if (source.delete()) toScan += source.path else notDeleted += media.name
                            }
                        }
                    }
                }
            }
            onProgress(items.size)
        } finally {
            // Tell MediaStore (D-042): new files appear, moved originals disappear.
            if (toScan.isNotEmpty()) MediaScannerConnection.scanFile(context, toScan.toTypedArray(), null, null)
        }
        TransferResult(done, failed, notDeleted)
    }

    /** The verified copy of [source] in [dir], or null (and no leftovers) if anything went wrong. */
    private suspend fun copyVerified(source: File, dir: File): File? {
        val tmp = File(dir, FileNames.temporary(source.name))
        try {
            val sourceCrc = CRC32()
            source.inputStream().use { input ->
                tmp.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        sourceCrc.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                    }
                    output.fd.sync() // on disk before the original can be deleted
                }
            }
            if (tmp.length() != source.length() || crcOf(tmp) != sourceCrc.value) {
                tmp.delete()
                return null
            }
            val target = File(dir, FileNames.unique(source.name) { File(dir, it).exists() })
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return null
            }
            target.setLastModified(source.lastModified()) // D-029
            return target
        } catch (e: Exception) {
            tmp.delete()
            if (e is kotlinx.coroutines.CancellationException) throw e
            return null
        }
    }

    private suspend fun crcOf(file: File): Long {
        val crc = CRC32()
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                crc.update(buffer, 0, n)
            }
        }
        return crc.value
    }

    // ---------------------------------------------------------------- share (D-045)

    /**
     * The system share sheet for [items]. Photos with a location are shared as a copy without it
     * (in the app's cache, deleted after an hour); everything else as the original. Videos keep
     * their location for now (D-045 covers photos only).
     */
    suspend fun shareIntent(items: List<MediaEntity>): Intent = withContext(Dispatchers.IO) {
        val shareRoot = File(context.cacheDir, "share")
        cleanShareCache(shareRoot)
        val batch = File(shareRoot, System.currentTimeMillis().toString())
        val uris = items.map { media ->
            val file = fileOf(media)
            if (!media.isVideo && file != null && hasLocation(file)) {
                withoutLocation(file, batch)?.let { FileProvider.getUriForFile(context, "${context.packageName}.share", it) }
                    ?: throw IOException("Cannot remove the location from ${media.name}")
            } else {
                media.uri
            }
        }
        val mime = when {
            items.all { it.isVideo } -> if (items.size == 1) items[0].mimeType ?: "video/*" else "video/*"
            items.none { it.isVideo } -> if (items.size == 1) items[0].mimeType ?: "image/*" else "image/*"
            else -> "*/*"
        }
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        send.type = mime
        send.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        Intent.createChooser(send, null)
    }

    private fun hasLocation(file: File): Boolean = runCatching { ExifInterface(file.path).getLatLong(FloatArray(2)) }.getOrDefault(false)

    /** A copy of [file] in [dir] with no GPS data; JPEG/PNG/WebP keep their bytes, others become JPEG. */
    private fun withoutLocation(file: File, dir: File): File? {
        dir.mkdirs()
        val copy = File(dir, file.name)
        file.copyTo(copy, overwrite = true)
        val stripped = runCatching {
            val exif = ExifInterface(copy.path)
            GPS_TAGS.forEach { exif.setAttribute(it, null) }
            exif.saveAttributes()
            !ExifInterface(copy.path).getLatLong(FloatArray(2))
        }.getOrDefault(false)
        if (stripped) return copy
        copy.delete()
        // Formats Android cannot edit (e.g. HEIC): a new JPEG, which carries no metadata at all.
        return runCatching {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val jpeg = File(dir, file.nameWithoutExtension + ".jpg")
            jpeg.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            jpeg
        }.getOrNull()
    }

    private fun cleanShareCache(root: File) {
        val limit = System.currentTimeMillis() - 60 * 60 * 1000
        root.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.deleteRecursively() }
    }

    private companion object {
        const val BUFFER = 256 * 1024

        val GPS_TAGS = listOf(
            ExifInterface.TAG_GPS_VERSION_ID, ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_SATELLITES, ExifInterface.TAG_GPS_STATUS, ExifInterface.TAG_GPS_MEASURE_MODE,
            ExifInterface.TAG_GPS_DOP, ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
            ExifInterface.TAG_GPS_TRACK, ExifInterface.TAG_GPS_TRACK_REF, ExifInterface.TAG_GPS_IMG_DIRECTION,
            ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_MAP_DATUM,
            ExifInterface.TAG_GPS_DEST_LATITUDE, ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
            ExifInterface.TAG_GPS_DEST_LONGITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
            ExifInterface.TAG_GPS_DEST_BEARING, ExifInterface.TAG_GPS_DEST_BEARING_REF,
            ExifInterface.TAG_GPS_DEST_DISTANCE, ExifInterface.TAG_GPS_DEST_DISTANCE_REF,
            ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_DIFFERENTIAL,
        )
    }
}
