package org.positronicbrain.robbie.wear

import org.junit.Assert.assertEquals
import org.junit.Test

class UiTextTest {
    @Test
    fun `formats elapsed time`() {
        assertEquals("0:00", formatElapsed(0))
        assertEquals("0:09", formatElapsed(9_999))
        assertEquals("1:05", formatElapsed(65_000))
        assertEquals("1:01:01", formatElapsed(3_661_000))
        assertEquals("0:00", formatElapsed(-5))
    }

    @Test
    fun `describes the queue`() {
        assertEquals("All sent to phone", pendingLine(0))
        assertEquals("1 waiting for phone", pendingLine(1))
        assertEquals("3 waiting for phone", pendingLine(3))
    }

    @Test
    fun `tile text follows the recorder state`() {
        assertEquals(TileText("Robbie", "Record", "All sent to phone"), tileText(false, 0))
        assertEquals(TileText("Recording…", "Stop", "2 waiting for phone"), tileText(true, 2))
    }
}
