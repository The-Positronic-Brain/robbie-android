package org.positronicbrain.robbie.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMatchTest {
    @Test
    fun `ignores accents and case in both directions`() {
        assertTrue(containsFolded("La reunión se canceló", "reunion"))
        assertTrue(containsFolded("La reunion se cancelo", "REUNIÓN"))
    }

    @Test
    fun `a blank query matches everything`() {
        assertTrue(containsFolded("anything", "   "))
    }

    @Test
    fun `a missing word does not match`() {
        assertFalse(containsFolded("The delivery is in March", "april"))
    }
}
