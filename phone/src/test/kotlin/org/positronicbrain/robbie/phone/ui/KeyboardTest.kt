package org.positronicbrain.robbie.phone.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardTest {
    @Test
    fun `room is judged by what the keyboard leaves and by the size of the text`() {
        assertFalse("upright", cramped(screenHeightDp = 914f, keyboardDp = 340f, fontScale = 1f))
        assertTrue("turned", cramped(screenHeightDp = 411f, keyboardDp = 230f, fontScale = 1f))
        assertTrue("large text", cramped(screenHeightDp = 914f, keyboardDp = 340f, fontScale = 2f))
        assertFalse("smaller text", cramped(screenHeightDp = 800f, keyboardDp = 320f, fontScale = 0.85f))
    }

    @Test
    fun `a field is no taller than what the keyboard leaves`() {
        assertEquals(486f, fieldRoom(screenHeightDp = 914f, keyboardDp = 340f, statusBarDp = 24f), 0f)
        assertEquals("sideways", 56f, fieldRoom(screenHeightDp = 411f, keyboardDp = 270f, statusBarDp = 24f), 0f)
    }

    /** One place makes room for the keyboard; a second one would be dead code or double room. */
    @Test
    fun `only the window makes room for the keyboard`() {
        val sources = File("src/main/kotlin").walk().filter { it.extension == "kt" }
        assertEquals(listOf("Keyboard.kt"), sources.filter { "imePadding()" in it.readText() }.map { it.name }.toList())
        assertTrue("AboveKeyboard {" in File("src/main/kotlin/org/positronicbrain/robbie/phone/MainActivity.kt").readText())
    }
}
