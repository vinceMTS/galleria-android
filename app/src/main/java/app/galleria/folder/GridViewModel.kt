package app.galleria.folder

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import app.galleria.data.FolderSummary
import app.galleria.data.MediaEntity
import app.galleria.data.MediaFilter
import app.galleria.data.MediaQuery
import app.galleria.data.MediaRepository
import app.galleria.data.MediaScope
import app.galleria.data.Settings
import app.galleria.data.SortField
import app.galleria.data.SortOrder
import app.galleria.files.FileJobs
import app.galleria.files.MediaFiles
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Where Copy and Move put the files (D-026). */
sealed interface Destination {
    data class Existing(val folder: FolderSummary) : Destination
    data class New(val name: String) : Destination
}

/**
 * State and actions of a photo grid: a folder or "All". Sort (D-023) is remembered, the filter
 * (D-025) lives only as long as the screen, the selection (D-026) survives rotation.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GridViewModel(
    private val media: MediaRepository,
    private val settings: Settings,
    private val files: MediaFiles,
    private val jobs: FileJobs,
    val scope: MediaScope,
) : ViewModel() {
    private val _filter = MutableStateFlow(MediaFilter.All)
    val filter: StateFlow<MediaFilter> = _filter.asStateFlow()

    private val storedSort = if (scope == MediaScope.All) settings.allSort else settings.folderSort
    val sort: StateFlow<SortOrder?> = storedSort.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null until the stored order is read: no grid is built with the wrong order first. */
    val query: StateFlow<MediaQuery?> = combine(sort, _filter) { s, f -> s?.let { MediaQuery(scope, it, f) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val readyQuery = query.filterNotNull().distinctUntilChanged()

    val items = readyQuery.flatMapLatest { media.paged(it) }.cachedIn(viewModelScope)
    val count: StateFlow<Int> = readyQuery.flatMapLatest { media.count(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Months of "All" (D-022), by the same date and filter as the grid. */
    val months = readyQuery.flatMapLatest { media.months(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val columns = settings.gridColumns.stateIn(viewModelScope, SharingStarted.Eagerly, GridColumns.DEFAULT)
    val originalAspect = settings.originalAspect.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Destinations for Copy and Move: most recently changed folders first. */
    val folders: StateFlow<List<FolderSummary>> = media.folders
        .map { list -> list.sortedByDescending { it.lastModifiedMillis } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selection = MutableStateFlow<Set<Long>?>(null)

    /** Null outside selection mode; otherwise the selected ids (D-026). */
    val selection: StateFlow<Set<Long>?> = _selection.asStateFlow()

    fun setColumns(columns: Int) {
        viewModelScope.launch { settings.setGridColumns(columns) }
    }

    fun setFilter(filter: MediaFilter) {
        _filter.value = filter
    }

    fun setSort(sort: SortOrder) {
        viewModelScope.launch {
            if (scope == MediaScope.All) settings.setAllByDateAdded(sort.field == SortField.DateAdded)
            else settings.setFolderSort(sort)
        }
    }

    fun setOriginalAspect(original: Boolean) {
        viewModelScope.launch { settings.setOriginalAspect(original) }
    }

    // ------------------------------------------------------------ selection

    fun startSelection(first: Long? = null) {
        _selection.value = setOfNotNull(first)
    }

    fun endSelection() {
        _selection.value = null
    }

    fun toggle(id: Long) {
        val current = _selection.value ?: return
        _selection.value = if (id in current) current - id else current + id
    }

    fun setSelection(ids: Set<Long>) {
        if (_selection.value != null) _selection.value = ids
    }

    /** Selects everything the grid shows (with the filter), or nothing if all were selected. */
    fun toggleAll() {
        val q = query.value ?: return
        viewModelScope.launch {
            val all = media.ids(q).toSet()
            _selection.value = if (_selection.value == all) emptySet() else all
        }
    }

    // ------------------------------------------------------------ actions (D-026)

    suspend fun shareIntent(ids: Set<Long>): Intent? {
        val items = media.byIds(ids)
        return if (items.isEmpty()) null else files.shareIntent(items)
    }

    fun trash(ids: Set<Long>) {
        viewModelScope.launch {
            jobs.trash(media.byIds(ids))
            endSelection()
        }
    }

    fun transfer(ids: Set<Long>, destination: Destination, move: Boolean) {
        viewModelScope.launch {
            val (dir, name) = when (destination) {
                is Destination.Existing -> {
                    val f = destination.folder
                    files.folderDir(f.folderKey.substringBefore(':'), f.relativePath) to f.folderName
                }
                is Destination.New -> files.newFolderDir(destination.name) to destination.name
            }
            if (dir == null) return@launch
            jobs.transfer(media.byIds(ids), dir, name, move)
            endSelection()
        }
    }

    /** "Choose cover" (D-010): only inside a folder. */
    fun setCover(item: MediaEntity) {
        val folder = scope as? MediaScope.Folder ?: return
        viewModelScope.launch { media.setCover(folder.folderKey, item.id) }
    }

    fun message(text: String) = jobs.message(text)
}
