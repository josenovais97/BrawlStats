package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordSizeTest {
    @Test
    fun `a tall phone is scaled to 1920 wide and stays even`() {
        assertEquals(1920 to 864, ScreenRecorder.fit(2400, 1080, 1920, 2, 2))
        assertEquals(1920 to 860, ScreenRecorder.fit(2424, 1087, 1920, 2, 2))
    }

    @Test
    fun `a small screen is not blown up, and encoder steps are kept`() {
        assertEquals(1600 to 720, ScreenRecorder.fit(1600, 720, 1920, 2, 2))
        assertEquals(1920 to 848, ScreenRecorder.fit(2424, 1080, 1920, 16, 16))
    }
}
