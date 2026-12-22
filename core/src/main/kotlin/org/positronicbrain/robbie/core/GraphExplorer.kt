package org.positronicbrain.robbie.core

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/*
 * The pure half of the graph explorer: what to show, how each thing is encoded, where the camera
 * goes. Nothing here draws; the phone module maps these names onto colours, icons and strokes.
 * Kept in :core so it can be tested on the JVM and so the web app's semantics can be matched.
 */

/** The silhouette of a node. Kind is never carried by colour alone: shape and icon say it too. */
enum class NodeShape { CIRCLE, ROUNDED_SQUARE, HEXAGON, DIAMOND }

fun nodeShape(kind: String): NodeShape = when (kind) {
    "entity" -> NodeShape.CIRCLE
    "claim" -> NodeShape.ROUNDED_SQUARE
    "evidence" -> NodeShape.HEXAGON
    "mission" -> NodeShape.DIAMOND
    else -> NodeShape.CIRCLE
}

/** The review state of a claim, in the server's words. */
enum class ClaimState(val wire: String, val label: String) {
    PROPOSED("proposed", "Proposed"),
    TENTATIVE("tentative", "Tentative"),
    ACCEPTED("accepted", "Accepted"),
    REJECTED("rejected", "Rejected"),
    RETRACTED("retracted", "Withdrawn"),
    SUPERSEDED("superseded", "Replaced"),
    ;

    companion object {
        fun fromWire(value: String?): ClaimState? = entries.firstOrNull { it.wire == value }
    }
}

/**
 * Where a claim stands, as the picture shows it. [contested] and [needsReview] only flag an
 * accepted claim: one has a `contradicts` line to or from it, the other was accepted and a
 * premise beneath it has since moved (ADR 0012).
 */
data class ClaimStatus(
    val state: ClaimState = ClaimState.ACCEPTED,
    val contested: Boolean = false,
    val needsReview: Boolean = false,
) {
    /** Outline: solid for settled, dashed for suggestions, dotted for tentative. */
    val outline: Outline
        get() = when (state) {
            ClaimState.PROPOSED -> Outline.DASHED
            ClaimState.TENTATIVE -> Outline.DOTTED
            else -> Outline.SOLID
        }

    /** Retracted, superseded and rejected claims recede; the rest are fully drawn. */
    val faded: Boolean
        get() = state == ClaimState.REJECTED || state == ClaimState.RETRACTED || state == ClaimState.SUPERSEDED

    /** A warning ring (plus a glyph) around the node. */
    val warning: Boolean get() = !faded && (contested || needsReview)

    /**
     * The one standing the design language draws (DESIGN.md, "Standing of a claim"). Contested
     * outranks in doubt: a contradiction is the stronger signal and gets the double red ring.
     */
    val standing: ClaimStanding
        get() = when {
            faded -> ClaimStanding.WITHDRAWN
            contested -> ClaimStanding.CONTESTED
            needsReview -> ClaimStanding.IN_DOUBT
            state == ClaimState.PROPOSED || state == ClaimState.TENTATIVE -> ClaimStanding.PROPOSED
            else -> ClaimStanding.HELD
        }

    /** The few words shown beside the state in lists and the details sheet. */
    val caption: String
        get() = buildList {
            add(state.label)
            if (contested) add("contested")
            if (needsReview) add("needs a re-read")
        }.joinToString(" · ")
}

enum class Outline { SOLID, DASHED, DOTTED }

/**
 * Where a claim stands, as every client draws it: held is a solid fill, proposed a hollow dashed
 * outline, in doubt an orange ring with `triangle-alert`, contested a double red ring with
 * `swords`, withdrawn faded and struck through.
 */
enum class ClaimStanding(val label: String) {
    HELD("Held"),
    PROPOSED("Proposed"),
    IN_DOUBT("In doubt"),
    CONTESTED("Contested"),
    WITHDRAWN("Withdrawn"),
}

/**
 * The graph endpoint sends accepted claims only and puts the claim type in `detail`, so a state
 * on the wire is honoured when a newer server sends one in `detail`, and otherwise a claim is
 * accepted. [doubtIds] are claims the review queue says need a re-read.
 */
fun claimStatus(node: GraphNode, contradicted: Set<String>, doubtIds: Set<String>): ClaimStatus {
    if (node.kind != "claim") return ClaimStatus()
    // The server's own word first (`review_state`, `needs_review`, `contested`); older servers
    // send none of them, and then the edges and the review queue decide.
    val state = ClaimState.fromWire(node.reviewState)
        ?: ClaimState.fromWire(node.detail)
        ?: ClaimState.ACCEPTED
    return ClaimStatus(
        state = state,
        contested = node.contested || node.id in contradicted,
        needsReview = node.needsReview || node.id in doubtIds,
    )
}

enum class Dash { SOLID, DASHED, DOTTED, LONG_DASH, DASH_DOT }

/** What sits at the target end of a line (DESIGN.md, "Relations"). */
enum class LineEnd { NONE, ARROW, OPEN_ARROW, BAR, DOT }

/** How a line is drawn. Every kind differs in stroke and end, not just colour; [danger] ones are red. */
data class EdgeStyle(
    val dash: Dash,
    val end: LineEnd,
    val widthDp: Float,
    val danger: Boolean = false,
    /** A badge in the middle of the line (`swords` on a contradiction). */
    val badge: Boolean = false,
) {
    val arrowAtTarget: Boolean get() = end == LineEnd.ARROW || end == LineEnd.OPEN_ARROW
    val arrowAtSource: Boolean get() = false
}

/**
 * The relation strokes every client shares: supports solid with a filled arrow, rests on long
 * dashes with an open arrow, counts against thick red with a bar end, contradicts thick red dotted
 * with a `swords` badge, belongs to fine dotted with no arrow, names dash-dot with a dot end.
 */
fun edgeStyle(kind: String): EdgeStyle = when (kind) {
    "supports" -> EdgeStyle(Dash.SOLID, LineEnd.ARROW, widthDp = 1.6f)
    "depends_on" -> EdgeStyle(Dash.LONG_DASH, LineEnd.OPEN_ARROW, widthDp = 1.8f)
    "refutes" -> EdgeStyle(Dash.SOLID, LineEnd.BAR, widthDp = 3f, danger = true)
    "contradicts" -> EdgeStyle(Dash.DOTTED, LineEnd.NONE, widthDp = 3f, danger = true, badge = true)
    "in_mission" -> EdgeStyle(Dash.DOTTED, LineEnd.NONE, widthDp = 1f)
    "mentions" -> EdgeStyle(Dash.DASH_DOT, LineEnd.DOT, widthDp = 1.4f)
    else -> EdgeStyle(Dash.SOLID, LineEnd.NONE, widthDp = 1f)
}

/** The names the legend and the filter chips use, in a fixed order. */
val GRAPH_NODE_KINDS = listOf("entity", "claim", "evidence", "mission")
val GRAPH_EDGE_KINDS = listOf("supports", "refutes", "contradicts", "depends_on", "mentions", "in_mission")

fun nodeKindChipName(kind: String): String = when (kind) {
    "entity" -> "People & places"
    "claim" -> "Claims"
    "evidence" -> "Notes"
    "mission" -> "Missions"
    else -> kind
}

fun edgeKindChipName(kind: String): String = when (kind) {
    "supports" -> "Supports"
    "refutes" -> "Counts against"
    "contradicts" -> "Contradicts"
    "depends_on" -> "Rests on"
    "mentions" -> "Names"
    "in_mission" -> "In mission"
    else -> kind.replace('_', ' ')
}

/** What the person has switched off; nothing hidden by default. */
data class GraphFilter(
    val hiddenKinds: Set<String> = emptySet(),
    val hiddenStates: Set<ClaimState> = emptySet(),
    val hiddenEdgeKinds: Set<String> = emptySet(),
) {
    val active: Boolean get() = hiddenKinds.isNotEmpty() || hiddenStates.isNotEmpty() || hiddenEdgeKinds.isNotEmpty()
}

/** A graph with its adjacency worked out once, so every tap does not rescan the edges. */
class GraphIndex(val graph: BeliefGraph, doubtIds: Set<String> = emptySet()) {
    val byId: Map<String, GraphNode> = graph.nodes.associateBy { it.id }
    private val adjacency: Map<String, List<GraphNeighbour>>
    val degree: Map<String, Int>
    val status: Map<String, ClaimStatus>
    val maxDegree: Int

    init {
        val adj = HashMap<String, MutableList<GraphNeighbour>>()
        val contradicted = HashSet<String>()
        for (edge in graph.edges) {
            val s = byId[edge.source] ?: continue
            val t = byId[edge.target] ?: continue
            if (edge.kind == "contradicts") {
                contradicted += edge.source
                contradicted += edge.target
            }
            adj.getOrPut(s.id) { mutableListOf() } += GraphNeighbour(edge, t, outgoing = true)
            adj.getOrPut(t.id) { mutableListOf() } += GraphNeighbour(edge, s, outgoing = false)
        }
        adjacency = adj
        degree = adj.mapValues { it.value.size }
        maxDegree = degree.values.maxOrNull() ?: 0
        status = graph.nodes.filter { it.kind == "claim" }
            .associate { it.id to claimStatus(it, contradicted, doubtIds) }
    }

    fun neighbours(id: String): List<GraphNeighbour> = adjacency[id].orEmpty()
    fun degreeOf(id: String): Int = degree[id] ?: 0

    /** Whether a node survives the kind and state filters. */
    fun passes(node: GraphNode, filter: GraphFilter): Boolean {
        if (node.kind in filter.hiddenKinds) return false
        val st = status[node.id]
        return st == null || st.state !in filter.hiddenStates
    }

    /** The most connected nodes, people and projects first on a tie. */
    fun top(count: Int, filter: GraphFilter): List<GraphNode> =
        graph.nodes.filter { passes(it, filter) && degreeOf(it.id) > 0 }
            .sortedWith(
                compareByDescending<GraphNode> { degreeOf(it.id) }
                    .thenBy { GRAPH_NODE_KINDS.indexOf(it.kind).let { i -> if (i < 0) 99 else i } }
                    .thenBy { it.label },
            )
            .take(count)
}

/** What is on screen now, and how many neighbours each shown node still has out of sight. */
data class VisibleGraph(
    val nodeIds: Set<String>,
    val edges: List<GraphEdge>,
    val hidden: Map<String, Int>,
)

const val INITIAL_FOCUS = 18

/**
 * The focused neighbourhood: the top nodes by degree (or whatever [expanded] and [selected] add),
 * the selected node with everything one line away, and the neighbours of each expanded node.
 * Filters apply last. Positions come from one layout of the whole graph, so showing more never
 * moves what is already there.
 */
fun visibleGraph(
    index: GraphIndex,
    filter: GraphFilter,
    selected: String?,
    expanded: Set<String>,
    initial: Int = INITIAL_FOCUS,
): VisibleGraph {
    val shown = LinkedHashSet<String>()
    firstShown(index, filter, initial).forEach { shown += it.id }
    for (id in expanded) {
        if (id in index.byId) shown += id
        index.neighbours(id).forEach { shown += it.other.id }
    }
    if (selected != null && selected in index.byId) {
        shown += selected
        index.neighbours(selected).forEach { shown += it.other.id }
    }
    val ids = shown.filter { id -> index.byId[id]?.let { index.passes(it, filter) } == true }.toSet()
    val edges = index.graph.edges.filter {
        it.source in ids && it.target in ids && it.kind !in filter.hiddenEdgeKinds
    }
    val hidden = HashMap<String, Int>()
    for (id in ids) {
        val n = index.neighbours(id).count {
            it.other.id !in ids && index.passes(it.other, filter) && it.edge.kind !in filter.hiddenEdgeKinds
        }
        if (n > 0) hidden[id] = n
    }
    return VisibleGraph(ids, edges, hidden)
}

/**
 * The best connected to open with. Across several organizations each gets its share, so a busy
 * one does not leave the others off the screen.
 */
private fun firstShown(index: GraphIndex, filter: GraphFilter, initial: Int): List<GraphNode> {
    val spaces = index.graph.nodes.map { it.spaceId }.distinct().size
    if (spaces <= 1) return index.top(initial, filter)
    val each = max(initial / spaces, 4)
    return index.top(index.graph.nodes.size, filter).groupBy { it.spaceId }.values.flatMap { it.take(each) }
}

/** 0 for a lone node to 1 for the best connected: sizes the node. */
fun nodeImportance(degree: Int, maxDegree: Int): Float {
    if (degree <= 0 || maxDegree <= 0) return 0f
    return (ln(1.0 + degree) / ln(1.0 + max(maxDegree, 2))).toFloat().coerceIn(0f, 1f)
}

/** Radius in dp of a node of the given importance. */
fun nodeRadiusDp(importance: Float): Float = 15f + 11f * importance.coerceIn(0f, 1f)

/** One line of a label: whitespace collapsed, cut at a word where possible, with an ellipsis. */
fun truncateLabel(text: String, max: Int): String {
    val clean = text.trim().replace(Regex("\\s+"), " ")
    if (clean.length <= max) return clean
    if (max <= 1) return "…"
    val cut = clean.take(max - 1)
    val space = cut.lastIndexOf(' ')
    val base = if (space >= max / 2) cut.substring(0, space) else cut
    return base.trimEnd(',', ';', ':', '.', ' ') + "…"
}

/** A label wanting a place on screen, in pixels: [x],[y] is the centre of its top edge. */
data class LabelCandidate(val id: String, val x: Float, val y: Float, val width: Float, val height: Float, val priority: Float)

/**
 * Which labels to draw so none overlaps another or a node ([obstacles] as x,y,radius). Highest
 * priority first, greedy: cheap enough to run on every frame at a few hundred candidates.
 */
fun pickLabels(candidates: List<LabelCandidate>, obstacles: List<FloatArray> = emptyList(), limit: Int = 40): Set<String> {
    val placed = ArrayList<LabelCandidate>()
    for (c in candidates.sortedByDescending { it.priority }) {
        if (placed.size >= limit) break
        val l = c.x - c.width / 2
        val r = c.x + c.width / 2
        val t = c.y
        val b = c.y + c.height
        val clashLabel = placed.any {
            l < it.x + it.width / 2 && r > it.x - it.width / 2 && t < it.y + it.height && b > it.y
        }
        if (clashLabel) continue
        val clashNode = obstacles.any { o ->
            val nx = o[0].coerceIn(l, r)
            val ny = o[1].coerceIn(t, b)
            (nx - o[0]) * (nx - o[0]) + (ny - o[1]) * (ny - o[1]) < o[2] * o[2]
        }
        if (clashNode) continue
        placed += c
    }
    return placed.map { it.id }.toSet()
}

/** screen = point * scale + (offsetX, offsetY). */
data class Camera(val scale: Float, val offsetX: Float, val offsetY: Float) {
    fun toScreenX(x: Float) = x * scale + offsetX
    fun toScreenY(y: Float) = y * scale + offsetY
    fun toWorldX(x: Float) = (x - offsetX) / scale
    fun toWorldY(y: Float) = (y - offsetY) / scale

    /** Zoom by [factor] about a screen point, keeping the point under the finger still. */
    fun zoomAbout(px: Float, py: Float, factor: Float, minScale: Float, maxScale: Float): Camera {
        val next = (scale * factor).coerceIn(minScale, maxScale)
        val k = next / scale
        return Camera(next, px - (px - offsetX) * k, py - (py - offsetY) * k)
    }

    /**
     * One step of a pinch or drag: the fingers' centroid moved by ([panX], [panY]) to ([cx], [cy])
     * and their spread changed by [zoom]. The world point that was under the centroid stays under
     * it, so the picture follows the fingers exactly; the scale stays within [minScale]..[maxScale].
     */
    fun transform(cx: Float, cy: Float, panX: Float, panY: Float, zoom: Float, minScale: Float, maxScale: Float): Camera {
        val wx = toWorldX(cx - panX)
        val wy = toWorldY(cy - panY)
        val next = (scale * zoom).coerceIn(minScale, maxScale)
        return Camera(next, cx - wx * next, cy - wy * next)
    }

    fun panBy(x: Float, y: Float) = Camera(scale, offsetX + x, offsetY + y)
}

/** How far the camera zooms, relative to one layout unit per dp: out to see it all, in to read. */
const val MIN_ZOOM = 0.12f
const val MAX_ZOOM = 5f

/**
 * Semantic zoom: what a node looks like at a zoom (screen dp per layout unit). Zoomed out a node
 * is a small shape and nothing more; icons, state rings and badges come in as there is room for
 * them, and the most connected get their names first. Zoomed in a node grows slower than the
 * space around it, so zooming in always opens the picture up and never piles nodes together.
 */
data class NodeLook(
    /** Multiply the node's dp radius by this to get its drawn radius in dp. */
    val sizeFactor: Float,
    val icons: Boolean,
    val badges: Boolean,
    /** How many labels to try to place at most. */
    val labels: Int,
    /** Below this importance a node gets no label unless it is in focus. */
    val labelImportance: Float,
)

fun nodeLook(zoom: Float): NodeLook {
    val z = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    // Never larger than the layout's own spacing (z), so the gaps the layout keeps survive.
    val size = if (z <= 1f) z else min(z, 1f + (z - 1f) * 0.3f)
    return NodeLook(
        sizeFactor = size,
        icons = z >= 0.35f,
        badges = z >= 0.4f,
        labels = when {
            z < 0.3f -> 6
            z < 0.5f -> 14
            z < 0.8f -> 30
            else -> 80
        },
        labelImportance = when {
            z < 0.3f -> 0.4f
            z < 0.5f -> 0.2f
            else -> 0f
        },
    )
}

/** Drawn radius in dp at [zoom], never under a few dp so a far-out node is still a visible dot. */
fun drawnRadiusDp(radiusDp: Float, zoom: Float): Float = max(radiusDp * nodeLook(zoom).sizeFactor, 2.5f)

/** The camera that fits [points] in a view of [w]×[h] pixels with [padding], never closer than [maxScale]. */
fun fitCamera(points: Collection<GraphPoint>, w: Float, h: Float, padding: Float, maxScale: Float): Camera {
    if (points.isEmpty() || w <= 0f || h <= 0f) return Camera(1f, 0f, 0f)
    val minX = points.minOf { it.x }
    val maxX = points.maxOf { it.x }
    val minY = points.minOf { it.y }
    val maxY = points.maxOf { it.y }
    val sx = (w - 2 * padding) / max(maxX - minX, 1f)
    val sy = (h - 2 * padding) / max(maxY - minY, 1f)
    val scale = min(min(sx, sy), maxScale).coerceAtLeast(0.01f)
    val cx = (minX + maxX) / 2
    val cy = (minY + maxY) / 2
    return Camera(scale, w / 2 - cx * scale, h / 2 - cy * scale)
}

/** Nodes matching [query], best first: label prefix, then word start, then anywhere. */
fun searchNodes(index: GraphIndex, query: String, limit: Int = 30): List<GraphNode> {
    if (query.isBlank()) return emptyList()
    return index.graph.nodes
        .filter { containsFolded(it.label, query) }
        .sortedWith(
            compareBy<GraphNode> { if (containsFolded(it.label.take(query.trim().length), query)) 0 else 1 }
                .thenByDescending { index.degreeOf(it.id) }
                .thenBy { it.label },
        )
        .take(limit)
}
