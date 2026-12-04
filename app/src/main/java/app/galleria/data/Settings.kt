package app.galleria.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.galleria.folder.GridColumns
import app.galleria.home.HomeLayout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** Simple settings (D-030). The settings page comes later; for now only defaults are used. */
class Settings(private val context: Context) {
    private object Keys {
        val firstRunDone = booleanPreferencesKey("first_run_done")
        val recentRows = intPreferencesKey("recent_rows")
        val gridColumns = intPreferencesKey("grid_columns")
        val folderSortField = stringPreferencesKey("folder_sort_field")
        val folderSortAscending = booleanPreferencesKey("folder_sort_ascending")
        val allByDateAdded = booleanPreferencesKey("all_by_date_added")
        val originalAspect = booleanPreferencesKey("original_aspect")
    }

    val firstRunDone: Flow<Boolean> = context.dataStore.data.map { it[Keys.firstRunDone] ?: false }

    val recentRows: Flow<Int> =
        context.dataStore.data.map { it[Keys.recentRows] ?: HomeLayout.DEFAULT_RECENT_ROWS }

    /** Columns of every grid except Recents (D-027). */
    val gridColumns: Flow<Int> =
        context.dataStore.data.map { GridColumns.sanitize(it[Keys.gridColumns] ?: GridColumns.DEFAULT) }

    /** One order for every folder (D-023). */
    val folderSort: Flow<SortOrder> = context.dataStore.data.map { prefs ->
        SortOrder(
            field = prefs[Keys.folderSortField]?.let { name -> SortField.entries.firstOrNull { it.name == name } }
                ?: SortField.DateTaken,
            ascending = prefs[Keys.folderSortAscending] ?: true,
        )
    }

    /** "All" sorts only by date, newest at the bottom (D-023, D-024): date taken or date added. */
    val allSort: Flow<SortOrder> = context.dataStore.data.map { prefs ->
        SortOrder(if (prefs[Keys.allByDateAdded] == true) SortField.DateAdded else SortField.DateTaken)
    }

    /** "Original proportions" (D-027): whole photos inside square cells instead of cropped. */
    val originalAspect: Flow<Boolean> = context.dataStore.data.map { it[Keys.originalAspect] ?: false }

    suspend fun setFolderSort(sort: SortOrder) {
        context.dataStore.edit {
            it[Keys.folderSortField] = sort.field.name
            it[Keys.folderSortAscending] = sort.ascending
        }
    }

    suspend fun setAllByDateAdded(byDateAdded: Boolean) {
        context.dataStore.edit { it[Keys.allByDateAdded] = byDateAdded }
    }

    suspend fun setOriginalAspect(original: Boolean) {
        context.dataStore.edit { it[Keys.originalAspect] = original }
    }

    suspend fun setGridColumns(columns: Int) {
        context.dataStore.edit { it[Keys.gridColumns] = columns }
    }

    suspend fun setFirstRunDone() {
        context.dataStore.edit { it[Keys.firstRunDone] = true }
    }
}
