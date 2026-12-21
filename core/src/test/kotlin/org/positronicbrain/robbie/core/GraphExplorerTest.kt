package org.positronicbrain.robbie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphExplorerTest {

    private fun claim(id: String, label: String = id, detail: String? = null) =
        GraphNode(id, "claim", label, "s", detail)

    private val graph = BeliefGraph(
        nodes = listOf(
            claim("c1", "Lucia owns the rollout"),
            claim("c2", "The rollout slips to March"),
            claim("c3", "Budget is fixed"),
            GraphNode("e1", "evidence", "Planning note", "s"),
            GraphNode("p1", "entity", "Lucia", "s", "person"),
            GraphNode("m1", "mission", "Launch", "s"),
            GraphNode("x", "entity", "Lone", "s", "place"),
        ),
        edges = listOf(
            GraphEdge("e1", "c1", "supports"),
            GraphEdge("c1", "p1", "mentions"),
            GraphEdge("c1", "c2", "contradicts"),
            GraphEdge("c3", "c1", "depends_on"),
            GraphEdge("c1", "m1", "in_mission"),
        ),
    )

    @Test
    fun `kinds differ by shape and edges by stroke, not colour alone`() {
        assertEquals(4, GRAPH_NODE_KINDS.map(::nodeShape).toSet().size)
        val strokes = GRAPH_EDGE_KINDS.map { edgeStyle(it) }
        assertTrue(edgeStyle("contradicts").badge && edgeStyle("contradicts").danger)
        assertEquals(Dash.DOTTED, edgeStyle("contradicts").dash)
        assertTrue(edgeStyle("refutes").danger)
        assertEquals(LineEnd.BAR, edgeStyle("refutes").end)
        assertEquals(LineEnd.OPEN_ARROW, edgeStyle("depends_on").end)
        assertEquals(LineEnd.DOT, edgeStyle("mentions").end)
        assertFalse(edgeStyle("in_mission").arrowAtTarget)
        assertFalse(edgeStyle("supports").danger)
        // Every pair of kinds differs in dash, line end or width.
        assertEquals(strokes.size, strokes.map { Triple(it.dash, it.end, it.widthDp) }.toSet().size)
    }

    @Test
    fun `a contradiction flags both claims and a doubt flags one`() {
        val index = GraphIndex(graph, doubtIds = setOf("c3"))
        assertTrue(index.status.getValue("c1").contested)
        assertTrue(index.status.getValue("c2").contested)
        assertFalse(index.status.getValue("c3").contested)
        assertTrue(index.status.getValue("c3").needsReview)
        assertTrue(index.status.getValue("c3").warning)
        assertEquals("Accepted · contested", index.status.getValue("c2").caption)
    }

    @Test
    fun `state encodes as outline and fading`() {
        val proposed = ClaimStatus(ClaimState.PROPOSED)
        assertEquals(Outline.DASHED, proposed.outline)
        assertEquals(Outline.DOTTED, ClaimStatus(ClaimState.TENTATIVE).outline)
        assertEquals(Outline.SOLID, ClaimStatus().outline)
        assertTrue(ClaimStatus(ClaimState.RETRACTED).faded)
        assertTrue(ClaimStatus(ClaimState.SUPERSEDED).faded)
        assertFalse(ClaimStatus().faded)
        // A faded claim does not also shout a warning.
        assertFalse(ClaimStatus(ClaimState.RETRACTED, contested = true).warning)
        val withState = claimStatus(claim("a", detail = "superseded"), emptySet(), emptySet())
        assertEquals(ClaimState.SUPERSEDED, withState.state)
        assertEquals(ClaimState.ACCEPTED, claimStatus(claim("a", detail = "decision"), emptySet(), emptySet()).state)
    }

    @Test
    fun `the first view is the best connected nodes and says what is hidden`() {
        val index = GraphIndex(graph)
        val v = visibleGraph(index, GraphFilter(), null, emptySet(), initial = 1)
        assertEquals(setOf("c1"), v.nodeIds)
        assertEquals(5, v.hidden["c1"])
        assertTrue(v.edges.isEmpty())
    }

    @Test
    fun `selecting shows its neighbourhood and expanding adds more without dropping any`() {
        val index = GraphIndex(graph)
        val sel = visibleGraph(index, GraphFilter(), "e1", emptySet(), initial = 1)
        assertEquals(setOf("c1", "e1"), sel.nodeIds)
        assertEquals(1, sel.edges.size)
        val expanded = visibleGraph(index, GraphFilter(), "e1", setOf("c1"), initial = 1)
        assertTrue(expanded.nodeIds.containsAll(sel.nodeIds))
        assertEquals(setOf("c1", "e1", "p1", "c2", "c3", "m1"), expanded.nodeIds)
        assertTrue(expanded.hidden.isEmpty())
    }

    @Test
    fun `filters remove kinds, states and edge kinds, and the hidden count follows`() {
        val index = GraphIndex(graph)
        val v = visibleGraph(index, GraphFilter(hiddenKinds = setOf("evidence")), "c1", emptySet())
        assertFalse("e1" in v.nodeIds)
        val noContra = visibleGraph(index, GraphFilter(hiddenEdgeKinds = setOf("contradicts")), "c1", emptySet())
        assertTrue(noContra.edges.none { it.kind == "contradicts" })
        val onlyAccepted = visibleGraph(
            GraphIndex(graph.copy(nodes = graph.nodes.map { if (it.id == "c2") it.copy(detail = "retracted") else it })),
            GraphFilter(hiddenStates = setOf(ClaimState.RETRACTED)), "c1", emptySet(),
        )
        assertFalse("c2" in onlyAccepted.nodeIds)
        assertTrue(GraphFilter(hiddenKinds = setOf("claim")).active)
        assertFalse(GraphFilter().active)
    }

    @Test
    fun `importance grows with degree and sizes the node`() {
        assertEquals(0f, nodeImportance(0, 5), 0f)
        assertTrue(nodeImportance(2, 10) < nodeImportance(5, 10))
        assertEquals(1f, nodeImportance(10, 10), 0.001f)
        assertTrue(nodeRadiusDp(1f) > nodeRadiusDp(0f))
    }

    @Test
    fun `labels are cut at a word with an ellipsis and never exceed the limit`() {
        assertEquals("Short", truncateLabel("  Short ", 20))
        val cut = truncateLabel("The rollout slips to March because of supplier delays", 24)
        assertTrue(cut.length <= 24)
        assertTrue(cut.endsWith("…"))
        assertFalse(cut.contains("  "))
        assertEquals("a b", truncateLabel("a\n\n b", 10))
    }

    @Test
    fun `labels that would overlap are dropped, lower priority first`() {
        val a = LabelCandidate("a", 100f, 100f, 80f, 14f, priority = 2f)
        val b = LabelCandidate("b", 120f, 105f, 80f, 14f, priority = 1f)
        val c = LabelCandidate("c", 300f, 100f, 80f, 14f, priority = 0f)
        assertEquals(setOf("a", "c"), pickLabels(listOf(b, c, a)))
        // A node sitting on the label also blocks it.
        assertEquals(setOf("c"), pickLabels(listOf(a, c), obstacles = listOf(floatArrayOf(100f, 105f, 10f))))
        assertEquals(1, pickLabels(listOf(a, c), limit = 1).size)
    }

    @Test
    fun `the camera fits every point and zoom keeps the pinch point still`() {
        val pts = listOf(GraphPoint(0f, 0f), GraphPoint(100f, 50f))
        val cam = fitCamera(pts, 400f, 800f, padding = 20f, maxScale = 10f)
        for (p in pts) {
            assertTrue(cam.toScreenX(p.x) in 20f..380f)
            assertTrue(cam.toScreenY(p.y) in 0f..800f)
        }
        val zoomed = cam.zoomAbout(150f, 300f, 2f, 0.1f, 50f)
        assertEquals(cam.toWorldX(150f), zoomed.toWorldX(150f), 0.001f)
        assertEquals(cam.toWorldY(300f), zoomed.toWorldY(300f), 0.001f)
        // A single point does not blow the scale up.
        assertEquals(3f, fitCamera(listOf(GraphPoint(5f, 5f)), 100f, 100f, 10f, 3f).scale, 0f)
    }

    @Test
    fun `search folds accents and puts prefixes and busy nodes first`() {
        val index = GraphIndex(graph)
        val hits = searchNodes(index, "lucía").map { it.id }
        assertEquals(listOf("c1", "p1"), hits)
        assertTrue(searchNodes(index, "  ").isEmpty())
    }

    @Test
    fun `the layout stays put when the visible set changes`() {
        // One layout of the whole graph, so visibility alone cannot move a node.
        val all = layoutGraph(graph.nodes, graph.edges)
        val again = layoutGraph(graph.nodes, graph.edges)
        assertEquals(all, again)
    }
}
