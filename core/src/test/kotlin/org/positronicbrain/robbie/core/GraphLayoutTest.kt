package org.positronicbrain.robbie.core

import kotlin.math.sqrt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class GraphLayoutTest {

    private val names = listOf("Ines", "Halcyon", "Porto", "Lucia", "Meridian", "Mariana")

    /**
     * A graph shaped like a real belief graph: a few hub entities and missions, claims that
     * mention them and rest on each other, notes supporting claims, and some loose points.
     */
    private fun generated(size: Int, seed: Int): BeliefGraph {
        val rnd = Random(seed)
        val nodes = ArrayList<GraphNode>()
        val edges = ArrayList<GraphEdge>()
        val hubs = maxOf(2, size / 25)
        repeat(hubs) { nodes += GraphNode("p$it", "entity", "${names[it % names.size]} $it", "s", "person") }
        val missions = maxOf(1, size / 60)
        repeat(missions) { nodes += GraphNode("m$it", "mission", "Mission $it", "s") }
        var c = 0
        var e = 0
        while (nodes.size < size) {
            if (rnd.nextFloat() < 0.6f) {
                val id = "c${c++}"
                nodes += GraphNode(id, "claim", "Claim $id about ${names[rnd.nextInt(names.size)]}", "s")
                // Preferential: early hubs collect most mentions.
                edges += GraphEdge(id, "p${(rnd.nextFloat() * rnd.nextFloat() * hubs).toInt()}", "mentions")
                if (rnd.nextFloat() < 0.4f) edges += GraphEdge(id, "m${rnd.nextInt(missions)}", "in_mission")
                if (c > 1 && rnd.nextFloat() < 0.3f) edges += GraphEdge(id, "c${recent(rnd, c - 1)}", "depends_on")
                if (c > 1 && rnd.nextFloat() < 0.05f) edges += GraphEdge(id, "c${rnd.nextInt(c - 1)}", "contradicts")
            } else if (c > 0 && rnd.nextFloat() < 0.9f) {
                val id = "e${e++}"
                nodes += GraphNode(id, "evidence", "Note $id", "s", "audio")
                edges += GraphEdge(id, "c${recent(rnd, c)}", "supports")
                if (rnd.nextFloat() < 0.3f) edges += GraphEdge(id, "c${recent(rnd, c)}", "supports")
            } else {
                nodes += GraphNode("x${nodes.size}", "entity", "Loose ${nodes.size}", "s", "place")
            }
        }
        return BeliefGraph(nodes, edges)
    }

    /** One of the last few of [count]: notes and claims mostly link to what was said nearby. */
    private fun recent(rnd: Random, count: Int): Int = count - 1 - rnd.nextInt(minOf(count, 8))

    private fun assertNoOverlap(graph: BeliefGraph, layout: Map<String, GraphPoint>) {
        val index = GraphIndex(graph)
        val ids = graph.nodes.map { it.id }
        var closest = Float.MAX_VALUE
        for (i in ids.indices) for (j in i + 1 until ids.size) {
            val a = layout.getValue(ids[i])
            val b = layout.getValue(ids[j])
            val d = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
            val gap = d - index.radiusDp(ids[i]) - index.radiusDp(ids[j])
            closest = minOf(closest, gap)
            assertTrue("${ids[i]} and ${ids[j]} leave only $gap dp between them", gap >= LAYOUT_GAP_DP * 0.98f)
        }
        assertTrue(closest < Float.MAX_VALUE)
    }

    @Test
    fun `no two nodes overlap, at 34, 200 and 1000 points`() {
        for ((size, seed) in listOf(34 to 1, 34 to 2, 200 to 3, 1000 to 4)) {
            val graph = generated(size, seed)
            val started = System.nanoTime()
            val layout = layoutGraph(graph.nodes, graph.edges, aspect = 1.8f)
            val ms = (System.nanoTime() - started) / 1_000_000
            assertTrue("$size points took $ms ms", ms < 5000)
            assertEquals(size, layout.size)
            assertNoOverlap(graph, layout)
        }
    }

    @Test
    fun `connected points end up near each other and the picture stays compact`() {
        val graph = generated(200, 7)
        val layout = layoutGraph(graph.nodes, graph.edges)
        val lengths = graph.edges.map {
            val a = layout.getValue(it.source)
            val b = layout.getValue(it.target)
            sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
        }.sorted()
        val median = lengths[lengths.size / 2]
        // Against the typical distance between any two points: lines are short, not random.
        val ids = graph.nodes.map { it.id }
        val pairs = (0 until 2000).map {
            val a = layout.getValue(ids[(it * 7919) % ids.size])
            val b = layout.getValue(ids[(it * 104729 + 13) % ids.size])
            sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
        }.sorted()
        val typical = pairs[pairs.size / 2]
        assertTrue("median edge $median dp, typical pair $typical dp", median < typical * 0.4f)
        val w = layout.values.maxOf { it.x } - layout.values.minOf { it.x }
        val h = layout.values.maxOf { it.y } - layout.values.minOf { it.y }
        // Roughly the area the nodes need, not a sparse sprawl: a 200-point graph in a few
        // thousand dp, not tens of thousands.
        assertTrue("spread $w x $h", w < 5000 && h < 5000)
        assertTrue("spread $w x $h", w > 800 && h > 800)
    }

    @Test
    fun `a portrait aspect makes the layout taller than wide`() {
        val graph = generated(200, 9)
        val layout = layoutGraph(graph.nodes, graph.edges, aspect = 2f)
        val w = layout.values.maxOf { it.x } - layout.values.minOf { it.x }
        val h = layout.values.maxOf { it.y } - layout.values.minOf { it.y }
        assertTrue("spread $w x $h", h > w * 1.2f)
    }

    @Test
    fun `the layout of a large graph is deterministic`() {
        val graph = generated(300, 11)
        assertEquals(layoutGraph(graph.nodes, graph.edges), layoutGraph(graph.nodes, graph.edges))
    }

    @Test
    fun `points stacked on one spot are pulled apart`() {
        val x = DoubleArray(5)
        val y = DoubleArray(5)
        val r = DoubleArray(5) { 10.0 }
        separate(x, y, r, 4.0)
        for (i in 0 until 5) for (j in i + 1 until 5) {
            val d = sqrt((x[i] - x[j]) * (x[i] - x[j]) + (y[i] - y[j]) * (y[i] - y[j]))
            assertTrue("$i-$j at $d", d >= 23.9)
        }
    }

    @Test
    fun `a pinch keeps the world point under the fingers and respects the zoom limits`() {
        val cam = Camera(2f, 100f, 50f)
        // Fingers spread to twice the distance and the centroid moved from (300, 400) to (310, 395).
        val next = cam.transform(310f, 395f, 10f, -5f, 2f, 0.5f, 10f)
        assertEquals(4f, next.scale, 0f)
        assertEquals(cam.toWorldX(300f), next.toWorldX(310f), 0.001f)
        assertEquals(cam.toWorldY(400f), next.toWorldY(395f), 0.001f)
        // A one-finger drag is a pure pan.
        val dragged = cam.transform(200f, 200f, 30f, 40f, 1f, 0.5f, 10f)
        assertEquals(Camera(2f, 130f, 90f), dragged)
        // Clamped at both ends, still about the centroid.
        val far = cam.transform(300f, 400f, 0f, 0f, 100f, 0.5f, 10f)
        assertEquals(10f, far.scale, 0f)
        assertEquals(cam.toWorldX(300f), far.toWorldX(300f), 0.001f)
        assertEquals(0.5f, cam.transform(0f, 0f, 0f, 0f, 0.001f, 0.5f, 10f).scale, 0f)
    }

    @Test
    fun `zooming out turns nodes into dots and keeps only the important labels`() {
        val far = nodeLook(0.2f)
        val near = nodeLook(2f)
        assertFalse(far.icons)
        assertFalse(far.badges)
        assertTrue(near.icons && near.badges)
        assertTrue(far.labels < near.labels)
        assertTrue(far.labelImportance > near.labelImportance)
        // A node never outgrows the layout's spacing, at any zoom, so nothing overlaps on screen.
        for (z in listOf(MIN_ZOOM, 0.3f, 0.7f, 1f, 1.5f, 3f, MAX_ZOOM)) {
            assertTrue("zoom $z", nodeLook(z).sizeFactor <= z + 1e-6f)
        }
        assertTrue(drawnRadiusDp(26f, MAX_ZOOM) < 26f * 3)
        assertTrue(drawnRadiusDp(15f, MIN_ZOOM) >= 2.5f)
    }
}
