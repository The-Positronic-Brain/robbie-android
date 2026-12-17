package org.positronicbrain.robbie.core

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Where a point lands, in the coordinates of the area it was laid out in. */
data class GraphPoint(val x: Float, val y: Float)

/**
 * A small force layout for the belief graph, the same one the web app uses.
 *
 * Deterministic, so the same graph lands in the same place on every visit and a person can learn
 * where things are; no dependency; and synchronous, which is fine at the few hundred points the
 * server sends at most. Run it off the main thread all the same: it is quadratic in points.
 */
fun layoutGraph(
    nodes: List<GraphNode>,
    edges: List<GraphEdge>,
    width: Float,
    height: Float,
    iterations: Int = 300,
): Map<String, GraphPoint> {
    val n = nodes.size
    if (n == 0) return emptyMap()
    val index = HashMap<String, Int>(n * 2).apply { nodes.forEachIndexed { i, node -> put(node.id, i) } }
    val cx = width / 2.0
    val cy = height / 2.0
    // Start on a spiral: deterministic, and spread enough that repulsion has something to do.
    val x = DoubleArray(n)
    val y = DoubleArray(n)
    for (i in 0 until n) {
        val angle = i * 2.399963 // golden angle
        val radius = 12 * sqrt(i + 1.0)
        x[i] = cx + radius * cos(angle)
        y[i] = cy + radius * sin(angle)
    }
    val links = edges.mapNotNull { e ->
        val a = index[e.source]
        val b = index[e.target]
        if (a == null || b == null || a == b) null else a to b
    }

    val ideal = max(40.0, sqrt(width.toDouble() * height / n) * 0.6)
    val dx = DoubleArray(n)
    val dy = DoubleArray(n)
    for (step in 0 until iterations) {
        val heat = 1 - step.toDouble() / iterations
        dx.fill(0.0)
        dy.fill(0.0)
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                var ux = x[i] - x[j]
                var uy = y[i] - y[j]
                var d2 = ux * ux + uy * uy
                if (d2 < 0.01) {
                    ux = 0.1 * (i - j)
                    uy = 0.1
                    d2 = ux * ux + uy * uy
                }
                val force = ideal * ideal / d2 * 0.05
                dx[i] += ux * force
                dy[i] += uy * force
                dx[j] -= ux * force
                dy[j] -= uy * force
            }
        }
        for ((a, b) in links) {
            val ux = x[b] - x[a]
            val uy = y[b] - y[a]
            val d = sqrt(ux * ux + uy * uy).takeIf { it > 0 } ?: 1.0
            val pull = (d - ideal) / d * 0.1
            dx[a] += ux * pull
            dy[a] += uy * pull
            dx[b] -= ux * pull
            dy[b] -= uy * pull
        }
        for (i in 0 until n) {
            // A gentle pull to the centre keeps unconnected points from drifting off.
            dx[i] += (cx - x[i]) * 0.01
            dy[i] += (cy - y[i]) * 0.01
            val len = sqrt(dx[i] * dx[i] + dy[i] * dy[i]).takeIf { it > 0 } ?: 1.0
            val cap = min(len, 20 * heat + 1)
            x[i] += dx[i] / len * cap
            y[i] += dy[i] / len * cap
        }
    }

    // Fit into the area with a margin.
    val margin = 40.0
    val minX = x.min()
    val maxX = x.max()
    val minY = y.min()
    val maxY = y.max()
    val scale = minOf(
        (width - 2 * margin) / max(maxX - minX, 1.0),
        (height - 2 * margin) / max(maxY - minY, 1.0),
        1.5,
    )
    return nodes.withIndex().associate { (i, node) ->
        node.id to GraphPoint(
            (cx + (x[i] - (minX + maxX) / 2) * scale).toFloat(),
            (cy + (y[i] - (minY + maxY) / 2) * scale).toFloat(),
        )
    }
}

/** The point nearest to ([x], [y]) within [radius], or null: how a tap picks a point. */
fun nearestPoint(points: Map<String, GraphPoint>, x: Float, y: Float, radius: Float): String? =
    points.entries
        .map { (id, p) -> id to ((p.x - x) * (p.x - x) + (p.y - y) * (p.y - y)) }
        .filter { it.second <= radius * radius }
        .minByOrNull { it.second }
        ?.first
