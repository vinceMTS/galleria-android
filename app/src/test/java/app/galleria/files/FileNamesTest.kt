package app.galleria.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {
    @Test fun freeNameIsKept() {
        assertEquals("IMG_1.jpg", FileNames.unique("IMG_1.jpg") { false })
    }

    @Test fun takenNamesGetANumberBeforeTheExtension() {
        val taken = setOf("IMG_1.jpg", "IMG_1 (1).jpg")
        assertEquals("IMG_1 (2).jpg", FileNames.unique("IMG_1.jpg") { it in taken })
        assertEquals("video (1)", FileNames.unique("video") { it == "video" })
        assertEquals(".hidden (1)", FileNames.unique(".hidden") { it == ".hidden" })
    }

    @Test fun folderNames() {
        assertEquals("Vacanze 2026", FileNames.folderName("  Vacanze 2026 "))
        assertNull(FileNames.folderName(""))
        assertNull(FileNames.folderName("a/b"))
        assertNull(FileNames.folderName(".nascosta"))
        assertNull(FileNames.folderName(".."))
        assertNull(FileNames.folderName("x".repeat(101)))
    }

    @Test fun temporaryNamesAreHiddenAndRecognisable() {
        val tmp = FileNames.temporary("IMG_1.jpg")
        assertTrue(tmp.startsWith("."))
        assertTrue(FileNames.isTemporary(tmp))
        assertFalse(FileNames.isTemporary("IMG_1.jpg"))
    }
}
