package app.galleria.files

import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import app.galleria.R
import app.galleria.data.MediaEntity
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A short message at the bottom of the screen, optionally with "Undo". */
data class JobMessage(val text: String, val undo: (() -> Unit)? = null)

/** A copy or move in progress. */
data class JobProgress(val text: String, val done: Int, val total: Int)

/** A system dialog the app must show (Android asks the user to confirm some changes). */
class SystemRequest(val intent: PendingIntent, val onResult: (Boolean) -> Unit)

/**
 * Runs the actions of the selection (D-026) in the app's own scope, so leaving a screen does not
 * stop a copy halfway. One job at a time; the interface shows [progress], [messages] and
 * [systemRequest] wherever the user is.
 */
class FileJobs(
    private val context: Context,
    private val files: MediaFiles,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    private val lock = Mutex()
    private val _progress = MutableStateFlow<JobProgress?>(null)
    private val _systemRequest = MutableStateFlow<SystemRequest?>(null)
    private val _messages = Channel<JobMessage>(Channel.BUFFERED)

    val progress: StateFlow<JobProgress?> = _progress.asStateFlow()
    val systemRequest: StateFlow<SystemRequest?> = _systemRequest.asStateFlow()
    val messages: Flow<JobMessage> = _messages.receiveAsFlow()

    /** Called by the interface when the system dialog of [systemRequest] closes. */
    fun onSystemResult(ok: Boolean) {
        val request = _systemRequest.value ?: return
        _systemRequest.value = null
        request.onResult(ok)
    }

    private fun quantity(id: Int, n: Int, vararg args: Any): String =
        context.resources.getQuantityString(id, n, n, *args)

    private fun say(text: String, undo: (() -> Unit)? = null) {
        _messages.trySend(JobMessage(text, undo))
    }

    /** Delete (D-043): to Android's trash, with "Undo". */
    fun trash(items: List<MediaEntity>) {
        val uris = items.map { it.uri }
        if (uris.isEmpty()) return
        scope.launch {
            lock.withLock {
                val change = files.setTrashed(uris, true)
                val finish = { n: Int ->
                    if (n > 0) say(quantity(R.plurals.job_trashed, n)) { restore(uris) }
                    onChanged()
                }
                if (change.pending == null) {
                    finish(change.done.size)
                } else {
                    _systemRequest.value = SystemRequest(change.pending) { ok ->
                        finish(change.done.size + if (ok) uris.size - change.done.size else 0)
                    }
                }
            }
        }
    }

    /** Back from the trash, where they were. */
    fun restore(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            lock.withLock {
                val change = files.setTrashed(uris, false)
                val finish = { n: Int ->
                    if (n > 0) say(quantity(R.plurals.job_restored, n))
                    onChanged()
                }
                if (change.pending == null) {
                    finish(change.done.size)
                } else {
                    _systemRequest.value = SystemRequest(change.pending) { ok ->
                        finish(change.done.size + if (ok) uris.size - change.done.size else 0)
                    }
                }
            }
        }
    }

    /** For good, from "Recently deleted" only (the user has already confirmed). */
    fun deleteForever(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            lock.withLock {
                val change = files.deleteForever(uris)
                val finish = { n: Int ->
                    if (n > 0) say(quantity(R.plurals.job_deleted_forever, n))
                    onChanged()
                }
                if (change.pending == null) {
                    finish(change.done.size)
                } else {
                    _systemRequest.value = SystemRequest(change.pending) { ok ->
                        finish(change.done.size + if (ok) uris.size - change.done.size else 0)
                    }
                }
            }
        }
    }

    /** Copy or Move (D-026) into [dest], shown as [destName]. */
    fun transfer(items: List<MediaEntity>, dest: File, destName: String, move: Boolean) {
        if (items.isEmpty()) return
        scope.launch {
            lock.withLock {
                val label = context.getString(if (move) R.string.job_moving else R.string.job_copying, destName)
                _progress.value = JobProgress(label, 0, items.size)
                val result = try {
                    files.transfer(items, dest, move) { done -> _progress.value = JobProgress(label, done, items.size) }
                } finally {
                    _progress.value = null
                }
                val done = if (move) R.plurals.job_moved else R.plurals.job_copied
                when {
                    result.failed.isEmpty() && result.notDeleted.isEmpty() -> say(quantity(done, result.done, destName))
                    result.failed.isNotEmpty() ->
                        say(quantity(R.plurals.job_failed, result.failed.size) + ": " + result.failed.take(3).joinToString())
                    else -> say(quantity(R.plurals.job_not_deleted, result.notDeleted.size))
                }
                onChanged()
            }
        }
    }

    /** Shows a message coming from elsewhere (e.g. sharing failed). */
    fun message(text: String) = say(text)
}
