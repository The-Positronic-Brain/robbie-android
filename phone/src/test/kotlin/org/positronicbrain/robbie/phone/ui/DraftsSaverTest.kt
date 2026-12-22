package org.positronicbrain.robbie.phone.ui

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Test
import org.positronicbrain.robbie.core.TranscriptSegment
import org.positronicbrain.robbie.core.TranscriptEdit

class DraftsSaverTest {
    private val heard = listOf(line("a", "first"), line("b", "second"))

    @Test
    fun `an unsaved correction survives the screen being rebuilt`() {
        val saver = draftsSaver(heard)
        val drafts = saver.restore(emptyList<String>())!!
        drafts["b"] = TranscriptEdit("second, fixed", "Ines")

        val saved = with(saver) { SaverScope { true }.save(drafts) }!!

        assertEquals(listOf("b", "second, fixed", "Ines"), saved)
        assertEquals(drafts.toMap(), saver.restore(saved)!!.toMap())
    }

    private fun line(id: String, content: String) = TranscriptSegment(id = id, ordinal = 0, content = content)
}
