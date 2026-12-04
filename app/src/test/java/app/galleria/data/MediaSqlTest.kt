package app.galleria.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSqlTest {
    @Test fun defaultOrderPutsTheNewestFirstInSqlSoAtTheBottomOfTheGrid() {
        assertEquals("ORDER BY m.dateMillis DESC, m.id DESC", MediaSql.orderBy(SortOrder()))
    }

    @Test fun readingOrderIsTheReverseOfSqlOrder() {
        assertEquals("ORDER BY m.name COLLATE NOCASE DESC, m.id DESC", MediaSql.orderBy(SortOrder(SortField.Name, ascending = true)))
        assertEquals("ORDER BY m.sizeBytes ASC, m.id ASC", MediaSql.orderBy(SortOrder(SortField.Size, ascending = false)))
        assertEquals(
            "ORDER BY COALESCE(m.durationMillis, 0) DESC, m.id DESC",
            MediaSql.orderBy(SortOrder(SortField.Duration)),
        )
        assertEquals("ORDER BY m.dateAddedMillis DESC, m.id DESC", MediaSql.orderBy(SortOrder(SortField.DateAdded)))
    }

    @Test fun folderQueryBindsTheFolderAndAppliesTheFilter() {
        val q = MediaSql.paged(MediaQuery(MediaScope.Folder("external_primary:DCIM/Camera/"), filter = MediaFilter.Videos))
        assertTrue(q.sql, q.sql.contains("WHERE m.folderKey = ? AND m.isVideo = 1"))
        assertEquals(1, q.argCount)
    }

    @Test fun allLeavesOutExcludedAndHiddenFolders() {
        val q = MediaSql.count(MediaQuery(MediaScope.All, filter = MediaFilter.Photos))
        assertTrue(q.sql, q.sql.startsWith("SELECT COUNT(*) FROM media m LEFT JOIN folder_prefs p"))
        assertTrue(q.sql, q.sql.contains("COALESCE(p.visibility, 'Normal') = 'Normal' AND m.isVideo = 0"))
        assertTrue(q.sql, !q.sql.contains("ORDER BY"))
        assertEquals(0, q.argCount)
    }

    @Test fun monthsFollowTheDateTheGridIsSortedBy() {
        val taken = MediaSql.months(MediaQuery(MediaScope.All)).sql
        val added = MediaSql.months(MediaQuery(MediaScope.All, SortOrder(SortField.DateAdded))).sql
        assertTrue(taken.contains("strftime('%Y-%m', m.dateMillis / 1000"))
        assertTrue(added.contains("strftime('%Y-%m', m.dateAddedMillis / 1000"))
    }

    @Test fun dateAddedFallsBackToModifiedAndIsNeverZero() {
        assertEquals(5_000L, dateAddedOf(5, 9))
        assertEquals(9_000L, dateAddedOf(0, 9))
        assertEquals(1L, dateAddedOf(0, 0))
        assertArrayEquals(arrayOf(true), arrayOf(SortOrder().isDate))
    }
}
