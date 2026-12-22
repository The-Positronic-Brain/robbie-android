package org.positronicbrain.robbie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizationsTest {
    private val personal = Space("p", "Ines", kind = "personal", role = "owner", createdAt = "2026-03-01T00:00:00Z")
    private val meridian = Space("m", "Meridian", role = "editor", createdAt = "2026-01-01T00:00:00Z")
    private val halcyon = Space("h", "Halcyon", role = "reader", createdAt = "2026-01-01T00:00:00.500Z")
    private val porto = Space("a", "Porto", role = "editor", createdAt = "2026-02-01T00:00:00Z")
    private val spaces = listOf(porto, halcyon, personal, meridian)

    @Test
    fun oneOwnSpaceIsCalledPersonal() {
        assertEquals("Personal", personal.label)
        assertEquals("Meridian", meridian.label)
    }

    @Test
    fun coloursFollowTheAgeOfTheOrganizationAndPersonalHasNone() {
        assertEquals(listOf("p", "m", "h", "a"), spaces.inDisplayOrder().map { it.id })
        assertEquals(0, spaces.colourIndex("m", 2))
        assertEquals(1, spaces.colourIndex("h", 2))
        assertEquals(0, spaces.colourIndex("a", 2))
        assertNull(spaces.colourIndex("p", 2))
        assertNull(spaces.colourIndex("gone", 2))
    }

    @Test
    fun theGraphOpensOnPersonalThenOnWhatWasLookedAtLast() {
        assertEquals("p", graphChoice(spaces, null))
        assertEquals("h", graphChoice(spaces, "h"))
        assertNull(graphChoice(spaces, GRAPH_ALL))
        assertEquals("p", graphChoice(spaces, "gone"))
        // All is only a choice when there is more than one.
        assertEquals("p", graphChoice(listOf(personal), GRAPH_ALL))
        assertNull(graphChoice(emptyList(), null))
    }

    @Test
    fun theGraphChoiceIsRememberedApartFromTheListFilter() {
        var stored: String? = null
        val open = { AccountStore({ stored }, { stored = it }, { null }) }
        open().apply {
            signIn("ines", spaces)
            chooseGraphSpace("m")
            chooseViewFilter("h")
        }
        assertEquals("m", open().book.value.data.graphSpace)
        open().chooseGraphSpace(null)
        assertEquals(GRAPH_ALL, open().book.value.data.graphSpace)
        open().chooseGraphSpace("h")
        open().signIn("ines", listOf(personal, meridian))
        assertNull(open().book.value.data.graphSpace)
    }

    private fun node(id: String, space: String) = GraphNode(id = id, kind = "entity", label = id, spaceId = space)

    /** A star of [size] points in one space. */
    private fun star(space: String, size: Int) =
        (0 until size).map { node("$space$it", space) } to
            (1 until size).map { GraphEdge(source = "${space}0", target = "$space$it", kind = "mentions") }

    @Test
    fun everyOrganizationIsOnScreenWhenAllAreShown() {
        val (busy, busyEdges) = star("m", 30)
        val (quiet, quietEdges) = star("h", 3)
        val index = GraphIndex(BeliefGraph(busy + quiet, busyEdges + quietEdges))
        val shown = visibleGraph(index, GraphFilter(), null, emptySet(), initial = 8).nodeIds
        assertTrue(shown.containsAll(listOf("h0", "h1", "h2")))
        assertEquals(4, shown.count { it.startsWith("m") })
    }

    @Test
    fun organizationsAreLaidOutApartInTheirOrder() {
        val (a, aEdges) = star("m", 6)
        val (b, bEdges) = star("h", 6)
        val layout = layoutBySpace(b + a, aEdges + bEdges, listOf("m", "h"))
        val lowestOfFirst = a.maxOf { layout.getValue(it.id).y }
        val highestOfSecond = b.minOf { layout.getValue(it.id).y }
        assertTrue(highestOfSecond - lowestOfFirst >= LAYOUT_SPACE_GAP_DP - 0.5f)
    }
}
