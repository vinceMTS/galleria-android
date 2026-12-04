package app.galleria.data

import androidx.sqlite.db.SimpleSQLiteQuery

/** What a grid can be sorted by (D-023). "All" offers only the two dates. */
enum class SortField { DateTaken, DateAdded, Name, Size, Duration }

/** The temporary filter of "Sort and filter" (D-025). */
enum class MediaFilter { All, Photos, Videos }

/**
 * The order of a grid, in reading order: [ascending] means the smallest value (oldest date, A,
 * smallest file, shortest video) at the top and the largest at the bottom. The default puts the
 * newest at the bottom (D-024).
 */
data class SortOrder(val field: SortField = SortField.DateTaken, val ascending: Boolean = true) {
    val isDate: Boolean get() = this.field == SortField.DateTaken || this.field == SortField.DateAdded
}

/** Which files a grid shows. */
sealed interface MediaScope {
    /** "All": folders that are neither excluded nor hidden (D-008). */
    data object All : MediaScope

    data class Folder(val folderKey: String) : MediaScope
}

data class MediaQuery(
    val scope: MediaScope,
    val sort: SortOrder = SortOrder(),
    val filter: MediaFilter = MediaFilter.All,
)

/**
 * SQL for the grids. The grids are drawn bottom-up, so index 0 is the bottom-right cell: the
 * SQL order is the reverse of the reading order (reading ascending = SQL descending).
 */
object MediaSql {
    fun paged(q: MediaQuery) = query("SELECT m.*", q, orderBy = true)

    fun count(q: MediaQuery) = query("SELECT COUNT(*)", q, orderBy = false)

    fun ids(q: MediaQuery) = query("SELECT m.id", q, orderBy = true)

    /**
     * Months newest first, by the date the grid is sorted by. SQLite takes the bare columns (the
     * cover) from the row with the newest date of each group, so one pass is enough.
     */
    fun months(q: MediaQuery): SimpleSQLiteQuery {
        val col = column(if (q.sort.field == SortField.DateAdded) SortField.DateAdded else SortField.DateTaken)
        val (from, args) = from(q)
        val sql = """
            SELECT strftime('%Y-%m', $col / 1000, 'unixepoch', 'localtime') AS month,
                COUNT(*) AS itemCount, MAX($col) AS newestMillis,
                m.id AS coverId, m.volume AS coverVolume, m.isVideo AS coverIsVideo,
                m.width AS coverWidth, m.height AS coverHeight
            $from
            GROUP BY month ORDER BY month DESC
        """.trimIndent()
        return SimpleSQLiteQuery(sql, args)
    }

    /** The ORDER BY of the paged grid (exposed for tests). */
    fun orderBy(sort: SortOrder): String {
        val dir = if (sort.ascending) "DESC" else "ASC"
        return "ORDER BY ${column(sort.field)} $dir, m.id $dir"
    }

    private fun query(select: String, q: MediaQuery, orderBy: Boolean): SimpleSQLiteQuery {
        val (from, args) = from(q)
        val sql = listOfNotNull(select, from, if (orderBy) orderBy(q.sort) else null).joinToString(" ")
        return SimpleSQLiteQuery(sql, args)
    }

    private fun from(q: MediaQuery): Pair<String, Array<Any>> {
        val filter = when (q.filter) {
            MediaFilter.All -> ""
            MediaFilter.Photos -> " AND m.isVideo = 0"
            MediaFilter.Videos -> " AND m.isVideo = 1"
        }
        return when (val s = q.scope) {
            MediaScope.All -> "FROM media m LEFT JOIN folder_prefs p ON p.folderKey = m.folderKey " +
                "WHERE COALESCE(p.visibility, 'Normal') = 'Normal'$filter" to emptyArray()
            is MediaScope.Folder -> "FROM media m WHERE m.folderKey = ?$filter" to arrayOf(s.folderKey)
        }
    }

    private fun column(field: SortField): String = when (field) {
        SortField.DateTaken -> "m.dateMillis"
        SortField.DateAdded -> "m.dateAddedMillis"
        SortField.Name -> "m.name COLLATE NOCASE"
        SortField.Size -> "m.sizeBytes"
        SortField.Duration -> "COALESCE(m.durationMillis, 0)"
    }
}
