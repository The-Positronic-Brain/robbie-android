package org.positronicbrain.robbie.phone.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenameTest {
    @Test
    fun `saving a name as it stands asks for nothing`() {
        val asked = Renaming("ev-1", RenameTarget.SERVER, "Water rota", auto = true)
        assertTrue(nothingToSave(asked, "Water rota", null))
        assertFalse(nothingToSave(asked, "", null))
        assertFalse(nothingToSave(asked.copy(voices = false), "Water rota", true))
    }
}
