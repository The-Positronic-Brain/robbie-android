package org.positronicbrain.robbie.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphTest {

    /** The same configuration `BrainClient` uses. */
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    private val wire = """
        {
          "nodes": [
            {"id": "c1", "kind": "claim", "label": "The budget is fixed", "space_id": "s",
             "detail": "constraint", "at": "2026-12-17T10:00:00Z"},
            {"id": "c2", "kind": "claim", "label": "Hire a second editor", "space_id": "s",
             "detail": "decision", "at": null},
            {"id": "e1", "kind": "evidence", "label": "Planning note", "space_id": "s",
             "detail": "audio", "at": null},
            {"id": "e2", "kind": "evidence", "label": "Supplier email", "space_id": "s"},
            {"id": "m1", "kind": "mission", "label": "Launch", "space_id": "s", "detail": "active"},
            {"id": "x1", "kind": "person", "label": "Someone", "space_id": "s"}
          ],
          "edges": [
            {"source": "e1", "target": "c1", "kind": "supports", "detail": "supports"},
            {"source": "e2", "target": "c1", "kind": "refutes"},
            {"source": "c2", "target": "c1", "kind": "depends_on", "detail": "assumes"},
            {"source": "c1", "target": "m1", "kind": "in_mission"},
            {"source": "c2", "target": "gone", "kind": "contradicts"}
          ],
          "truncated": true,
          "generated_by": "a newer server"
        }
    """.trimIndent()

    private val graph = json.decodeFromString(BeliefGraph.serializer(), wire)

    @Test
    fun `the server's graph decodes, unknown kinds included`() {
        assertEquals(6, graph.nodes.size)
        assertEquals(5, graph.edges.size)
        assertTrue(graph.truncated)
        assertEquals("person", graph.nodes.last().kind)
        assertEquals("person", graphNodeName("person"))
    }

    @Test
    fun `neighbours read each line from the point being looked at`() {
        val around = graph.neighbours("c1").map {
            "${graphEdgeName(it.edge.kind, it.outgoing)} ${it.other.label}"
        }
        assertEquals(
            listOf(
                "supports this: Planning note",
                "counts against this: Supplier email",
                "rests on this: Hire a second editor",
                "belongs to Launch",
            ),
            around,
        )
    }

    @Test
    fun `a caption names its qualifier only when it adds something`() {
        val captions = graph.neighbours("c1").map { graphEdgeCaption(it.edge, it.outgoing) }
        assertEquals(
            listOf("Supports this:", "Counts against this:", "Rests on this (assumes):", "Belongs to"),
            captions,
        )
    }

    @Test
    fun `on a tie claims come before notes`() {
        val tied = BeliefGraph(
            nodes = listOf(
                GraphNode("e", "evidence", "A note", "s"),
                GraphNode("c", "claim", "Z claim", "s"),
            ),
            edges = listOf(GraphEdge("e", "c", "supports")),
        )
        assertEquals(listOf("c", "e"), tied.mostConnected(5).map { it.first.id })
    }

    @Test
    fun `an entity reads as named by its claims, and its claims as naming it`() {
        val g = BeliefGraph(
            nodes = listOf(
                GraphNode("c", "claim", "Mariana owns the rollout", "s"),
                GraphNode("p", "entity", "Mariana", "s", detail = "person"),
            ),
            edges = listOf(GraphEdge("c", "p", "mentions")),
        )
        assertEquals("Named by:", graphEdgeCaption(g.neighbours("p").single().edge, outgoing = false))
        assertEquals("Names", graphEdgeCaption(g.neighbours("c").single().edge, outgoing = true))
        assertEquals("Person", entityKindName("person"))
        assertEquals("p", g.mostConnected(1).single().first.id)
    }

    @Test
    fun `a line to a point the server did not send is skipped`() {
        assertEquals(listOf("c1"), graph.neighbours("c2").map { it.other.id })
    }

    @Test
    fun `the most connected point comes first and lone points are left out`() {
        val top = graph.mostConnected(10)
        assertEquals("c1" to 4, top.first().first.id to top.first().second)
        assertTrue(top.none { it.first.id == "x1" })
        assertEquals(2, graph.mostConnected(2).size)
    }

    @Test
    fun `the layout is deterministic and stays inside the area`() {
        val first = layoutGraph(graph.nodes, graph.edges, 600f, 800f)
        val again = layoutGraph(graph.nodes, graph.edges, 600f, 800f)
        assertEquals(first, again)
        assertEquals(graph.nodes.map { it.id }.toSet(), first.keys)
        for (p in first.values) {
            assertTrue("x ${p.x}", p.x in 0f..600f)
            assertTrue("y ${p.y}", p.y in 0f..800f)
        }
        val distinct = first.values.map { it.x.toInt() to it.y.toInt() }.toSet()
        assertEquals(first.size, distinct.size)
    }

    @Test
    fun `an empty or single-point graph lays out without dividing by zero`() {
        assertTrue(layoutGraph(emptyList(), emptyList(), 100f, 100f).isEmpty())
        val one = layoutGraph(graph.nodes.take(1), emptyList(), 100f, 100f).values.single()
        assertEquals(50f, one.x, 0.01f)
        assertEquals(50f, one.y, 0.01f)
    }

    @Test
    fun `a tap picks the nearest point within reach, or none`() {
        val points = mapOf("a" to GraphPoint(10f, 10f), "b" to GraphPoint(30f, 10f))
        assertEquals("b", nearestPoint(points, 24f, 12f, 20f))
        assertNull(nearestPoint(points, 100f, 100f, 20f))
    }
}
