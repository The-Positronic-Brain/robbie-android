package org.positronicbrain.robbie.core

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Where a point lands, in layout units: one unit is one dp at zoom 1. */
data class GraphPoint(val x: Float, val y: Float)

/** How far apart two connected points like to sit, centre to centre, in dp. */
const val LAYOUT_EDGE_DP = 120f

/** The clear space kept between two node silhouettes, in dp: room for a label line. */
const val LAYOUT_GAP_DP = 22f

/** Radius in dp a node is drawn at zoom 1; the layout keeps these apart. */
fun GraphIndex.radiusDp(id: String): Float = nodeRadiusDp(nodeImportance(degreeOf(id), maxDegree))

/**
 * A force layout for the belief graph, in dp units, so a node's size and the space between nodes
 * share one scale and the camera only has to zoom.
 *
 * Deterministic (same graph, same picture, so a person can learn where things are), no
 * dependency, and n log n: repulsion from far groups is taken in bulk (Barnes-Hut), so a thousand
 * points lay out in about a second on a phone. A final pass pushes apart
 * any two silhouettes closer than [LAYOUT_GAP_DP], so nothing ever sits on top of anything else.
 *
 * [aspect] is height over width of the screen the graph will mostly be seen on: the pull towards
 * the centre is stronger across than down, so a portrait phone is filled rather than letterboxed.
 */
fun layoutGraph(
    nodes: List<GraphNode>,
    edges: List<GraphEdge>,
    aspect: Float = 1f,
    iterations: Int = 320,
): Map<String, GraphPoint> {
    val n = nodes.size
    if (n == 0) return emptyMap()
    val index = GraphIndex(BeliefGraph(nodes, edges))
    val pos = HashMap<String, Int>(n * 2).apply { nodes.forEachIndexed { i, node -> put(node.id, i) } }
    val radius = DoubleArray(n) { index.radiusDp(nodes[it].id).toDouble() }
    val links = edges.mapNotNull { e ->
        val a = pos[e.source]
        val b = pos[e.target]
        if (a == null || b == null || a == b) null else a to b
    }
    val degree = IntArray(n).also { d -> links.forEach { (a, b) -> d[a]++; d[b]++ } }

    // Seed on a golden-angle spiral, busiest first, so the hubs start in the middle and the
    // result does not depend on the order the server happened to send.
    val order = (0 until n).sortedWith(compareByDescending<Int> { degree[it] }.thenBy { nodes[it].id })
    val x = DoubleArray(n)
    val y = DoubleArray(n)
    val k = LAYOUT_EDGE_DP.toDouble()
    val stretch = sqrt(aspect.toDouble().coerceIn(0.4, 2.5))
    order.forEachIndexed { rank, i ->
        val angle = rank * 2.399963
        val r = k * 0.55 * sqrt(rank + 0.5)
        x[i] = r * cos(angle) / stretch
        y[i] = r * sin(angle) * stretch
    }
    if (n == 1) return mapOf(nodes[0].id to GraphPoint(0f, 0f))

    val tree = QuadTree(n)
    val dx = DoubleArray(n)
    val dy = DoubleArray(n)
    // A weak pull to the centre keeps loose points and small islands from drifting off.
    val gravity = 2.0
    val gx = gravity * stretch
    val gy = gravity / stretch
    for (step in 0 until iterations) {
        val heat = 1 - step.toDouble() / iterations
        dx.fill(0.0)
        dy.fill(0.0)
        // Repulsion between every two points (Fruchterman-Reingold, k²/d), far groups taken
        // as one (Barnes-Hut), so it stays n log n.
        tree.build(x, y)
        for (i in 0 until n) tree.repel(i, x[i], y[i], k * k, dx, dy)
        // Attraction along lines (d²/k), damped for hubs so they do not swallow their leaves.
        for ((a, b) in links) {
            val ux = x[b] - x[a]
            val uy = y[b] - y[a]
            val d = sqrt(ux * ux + uy * uy).takeIf { it > 0.01 } ?: 0.01
            val f = d * d / k / sqrt(max(1, min(degree[a], degree[b])).toDouble())
            dx[a] += ux / d * f
            dy[a] += uy / d * f
            dx[b] -= ux / d * f
            dy[b] -= uy / d * f
        }
        val cap = k * 0.5 * heat + 1.0
        for (i in 0 until n) {
            dx[i] -= x[i] * gx
            dy[i] -= y[i] * gy
            val len = sqrt(dx[i] * dx[i] + dy[i] * dy[i])
            if (len < 1e-9) continue
            val move = min(len, cap)
            x[i] += dx[i] / len * move
            y[i] += dy[i] / len * move
        }
    }

    separate(x, y, radius, LAYOUT_GAP_DP.toDouble())

    // Centre on the origin; the camera does the rest.
    val mx = (x.min() + x.max()) / 2
    val my = (y.min() + y.max()) / 2
    return nodes.withIndex().associate { (i, node) ->
        node.id to GraphPoint((x[i] - mx).toFloat(), (y[i] - my).toFloat())
    }
}

/** Room left between two organizations, enough for the name written above the lower one. */
const val LAYOUT_SPACE_GAP_DP = 160f

/**
 * [layoutGraph] for each space on its own, stacked from the top in [spaceOrder] (any other space
 * after those), so that what belongs to one organization is never mixed into another.
 */
fun layoutBySpace(
    nodes: List<GraphNode>,
    edges: List<GraphEdge>,
    spaceOrder: List<String>,
    aspect: Float = 1f,
): Map<String, GraphPoint> {
    val groups = nodes.groupBy { it.spaceId }
    if (groups.size <= 1) return layoutGraph(nodes, edges, aspect = aspect)
    val order = spaceOrder.filter { it in groups } + groups.keys.filterNot { it in spaceOrder }.sorted()
    val out = HashMap<String, GraphPoint>()
    var top = 0f
    for (space in order) {
        val group = groups.getValue(space)
        val ids = group.mapTo(HashSet()) { it.id }
        val placed = layoutGraph(group, edges.filter { it.source in ids && it.target in ids }, aspect = aspect / order.size)
        val minY = placed.values.minOf { it.y }
        placed.forEach { (id, p) -> out[id] = GraphPoint(p.x, p.y - minY + top) }
        top += placed.values.maxOf { it.y } - minY + LAYOUT_SPACE_GAP_DP
    }
    val middle = (top - LAYOUT_SPACE_GAP_DP) / 2
    return out.mapValues { GraphPoint(it.value.x, it.value.y - middle) }
}

/**
 * Push apart every two discs closer than the sum of their radii plus [gap], half each, until none
 * are (or the rounds run out, which a few hundred points never need).
 */
internal fun separate(x: DoubleArray, y: DoubleArray, radius: DoubleArray, gap: Double, rounds: Int = 400) {
    val n = x.size
    if (n < 2) return
    val reach = 2 * radius.max() + gap
    val grid = Grid(reach)
    repeat(rounds) {
        var moved = false
        grid.fill(x, y)
        grid.forEachPair(x, y) { i, j, ux, uy, d2 ->
            val need = radius[i] + radius[j] + gap
            if (d2 >= need * need) return@forEachPair
            val d = sqrt(d2)
            // A little beyond what is needed, so the pair does not land exactly on the boundary.
            val push = (need - d) / 2 + 0.01
            x[i] += ux / d * push
            y[i] += uy / d * push
            x[j] -= ux / d * push
            y[j] -= uy / d * push
            moved = true
        }
        if (!moved) return
    }
}

/**
 * A Barnes-Hut quadtree over the points, rebuilt every step: a far cell acts as one point at its
 * centre of mass. Flat arrays, no allocation per step beyond the first.
 */
private class QuadTree(n: Int) {
    private var cap = 4 * n + 8
    private var mass = DoubleArray(cap)
    private var mx = DoubleArray(cap)
    private var my = DoubleArray(cap)
    private var ox = DoubleArray(cap)
    private var oy = DoubleArray(cap)
    private var side = DoubleArray(cap)
    private var child = IntArray(cap * 4)
    private var point = IntArray(cap)
    private var used = 0
    private val stack = IntArray(4 * 64 + 8)

    private fun newCell(x0: Double, y0: Double, s: Double): Int {
        if (used == cap) grow()
        val c = used++
        mass[c] = 0.0; mx[c] = 0.0; my[c] = 0.0
        ox[c] = x0; oy[c] = y0; side[c] = s
        point[c] = -1
        for (q in 0 until 4) child[c * 4 + q] = -1
        return c
    }

    private fun grow() {
        cap *= 2
        mass = mass.copyOf(cap); mx = mx.copyOf(cap); my = my.copyOf(cap)
        ox = ox.copyOf(cap); oy = oy.copyOf(cap); side = side.copyOf(cap)
        child = child.copyOf(cap * 4); point = point.copyOf(cap)
    }

    fun build(x: DoubleArray, y: DoubleArray) {
        used = 0
        val x0 = x.min()
        val y0 = y.min()
        val s = max(x.max() - x0, y.max() - y0) + 1.0
        val root = newCell(x0, y0, s)
        for (i in x.indices) insert(root, i, x, y)
    }

    private fun quadrant(c: Int, px: Double, py: Double): Int {
        val h = side[c] / 2
        return (if (px >= ox[c] + h) 1 else 0) + (if (py >= oy[c] + h) 2 else 0)
    }

    private fun insert(root: Int, i: Int, x: DoubleArray, y: DoubleArray) {
        var c = root
        var depth = 0
        while (true) {
            val empty = mass[c] == 0.0
            val leaf = point[c] >= 0
            mass[c] += 1.0
            mx[c] += x[i]
            my[c] += y[i]
            if (empty) {
                point[c] = i
                return
            }
            // Past this depth the points coincide in practice: keep them lumped in one leaf.
            if (depth > 40) return
            if (leaf) {
                val j = point[c]
                point[c] = -2
                val cell = childFor(c, x[j], y[j])
                mass[cell] += 1.0
                mx[cell] += x[j]
                my[cell] += y[j]
                point[cell] = j
            } else if (point[c] == -1) {
                point[c] = -2
            }
            c = childFor(c, x[i], y[i])
            depth++
        }
    }

    private fun childFor(c: Int, px: Double, py: Double): Int {
        val q = quadrant(c, px, py)
        val existing = child[c * 4 + q]
        if (existing >= 0) return existing
        val h = side[c] / 2
        val made = newCell(ox[c] + (q and 1) * h, oy[c] + (q shr 1) * h, h)
        child[c * 4 + q] = made
        return made
    }

    /** Adds to ([dx], [dy])[i] the push every other point gives the point at ([px], [py]). */
    fun repel(i: Int, px: Double, py: Double, k2: Double, dx: DoubleArray, dy: DoubleArray) {
        var top = 0
        stack[top++] = 0
        while (top > 0) {
            val c = stack[--top]
            val m = mass[c]
            if (m == 0.0) continue
            if (point[c] == i && m == 1.0) continue
            val cx = mx[c] / m
            val cy = my[c] / m
            var ux = px - cx
            var uy = py - cy
            var d2 = ux * ux + uy * uy
            val leaf = point[c] >= 0
            if (leaf || side[c] * side[c] < THETA2 * d2) {
                val self = if (leaf && point[c] == i) 1.0 else 0.0
                val w = m - self
                if (w <= 0.0) continue
                if (d2 < 1e-6) {
                    ux = 0.01 * ((i % 7) - 3 + 0.5)
                    uy = 0.01
                    d2 = ux * ux + uy * uy
                }
                // k²/d along the unit vector is k² u / d².
                val f = k2 * w / d2
                dx[i] += ux * f
                dy[i] += uy * f
            } else {
                for (q in 0 until 4) {
                    val ch = child[c * 4 + q]
                    if (ch >= 0) stack[top++] = ch
                }
            }
        }
    }

    private companion object {
        const val THETA2 = 0.8 * 0.8
    }
}

/** A uniform grid of buckets [cell] wide: pairs closer than [cell] are always in adjacent buckets. */
private class Grid(private val cell: Double) {
    private val buckets = HashMap<Long, MutableList<Int>>()

    private fun key(cx: Int, cy: Int): Long = (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)

    fun fill(x: DoubleArray, y: DoubleArray) {
        buckets.values.forEach { it.clear() }
        for (i in x.indices) {
            buckets.getOrPut(key(floor(x[i]), floor(y[i]))) { ArrayList(4) } += i
        }
    }

    fun floor(v: Double): Int = kotlin.math.floor(v / cell).toInt()

    /** Calls [f] once per pair (i < j) within [cell], with (ux, uy) = p[i] - p[j] and its length². */
    inline fun forEachPair(x: DoubleArray, y: DoubleArray, f: (Int, Int, Double, Double, Double) -> Unit) {
        val limit = cell * cell
        for (i in x.indices) {
            val cx = floor(x[i])
            val cy = floor(y[i])
            for (ox in -1..1) for (oy in -1..1) {
                val bucket = bucketAt(cx + ox, cy + oy) ?: continue
                for (j in bucket) {
                    if (j <= i) continue
                    var ux = x[i] - x[j]
                    var uy = y[i] - y[j]
                    var d2 = ux * ux + uy * uy
                    if (d2 >= limit) continue
                    if (d2 < 1e-6) {
                        ux = 0.01 * (i - j)
                        uy = 0.01
                        d2 = ux * ux + uy * uy
                    }
                    f(i, j, ux, uy, d2)
                }
            }
        }
    }

    fun bucketAt(cx: Int, cy: Int): List<Int>? = buckets[key(cx, cy)]
}

/** The point nearest to ([x], [y]) within [radius], or null: how a tap picks a point. */
fun nearestPoint(points: Map<String, GraphPoint>, x: Float, y: Float, radius: Float): String? =
    points.entries
        .map { (id, p) -> id to ((p.x - x) * (p.x - x) + (p.y - y) * (p.y - y)) }
        .filter { it.second <= radius * radius }
        .minByOrNull { it.second }
        ?.first
