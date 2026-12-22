package org.positronicbrain.robbie.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        assertEquals(TileText("Robbie", "Record", "Tap to record"), tileText(false, 0))
        assertEquals(TileText("Robbie", "Record", "2 waiting for phone"), tileText(false, 2))
        assertEquals(TileText("Robbie", "Stop", "Recording… tap to stop"), tileText(true, 2))
    }

    @Test
    fun `breaks the tile status where the round screen needs it`() {
        assertEquals("Recording…\ntap to stop", tileStatusLines("Recording… tap to stop", large = false))
        assertEquals("2 waiting for phone", tileStatusLines("2 waiting for phone", large = false))
        assertEquals("2 waiting\nfor phone", tileStatusLines("2 waiting for phone", large = true))
        assertEquals("Tap to record", tileStatusLines("Tap to record", large = true))
    }

    @Test
    fun `tile geometry keeps a big disc and the text on round screens`() {
        for (screen in listOf(192, 198, 210, 225, 240)) {
            for (scale in listOf(0f, 0.9f, 1f, 1.15f, 1.3f, 2f)) {
                val g = tileGeometry(screen, scale)
                assertTrue("disc at $screen/$scale", g.disc >= 80f)
                assertTrue("title at $screen/$scale", g.titleTop >= 8f)
                val statusLines = 2
                val bottom = g.statusTop + statusLines * g.statusSp * maxOf(scale, 1f) * 1.25f
                assertTrue("status at $screen/$scale", bottom <= screen - 8f)
            }
        }
    }

    @Test
    fun `tile text stops growing at the capped font scale`() {
        assertEquals(tileGeometry(192, 1.3f).statusSp * 1.3f, tileGeometry(192, 2f).statusSp * 2f, 0.01f)
        assertEquals(12f, tileGeometry(192, 1f).statusSp, 0.01f)
    }
}
