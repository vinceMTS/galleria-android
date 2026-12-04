package app.galleria.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CenterSquareTest {
    @Test fun portraitKeepsTheMiddle() = assertEquals(Triple(0, 120, 360), centerSquareOf(360, 600))
    @Test fun landscapeKeepsTheMiddle() = assertEquals(Triple(120, 0, 360), centerSquareOf(600, 360))
    @Test fun squareIsWhole() = assertEquals(Triple(0, 0, 360), centerSquareOf(360, 360))
}

class UsesThumbnailCacheTest {
    // g54: 1080 px wide, saved thumbnails of 360 px.
    @Test fun threeColumnTile() = assertTrue(usesThumbnailCache(360, 360))
    @Test fun smallerTiles() = assertTrue(usesThumbnailCache(154, 360))
    @Test fun slightlyLargerIsAccepted() = assertTrue(usesThumbnailCache(395, 360))
    @Test fun bigCoverIsMadeApart() = assertFalse(usesThumbnailCache(520, 360))
}
