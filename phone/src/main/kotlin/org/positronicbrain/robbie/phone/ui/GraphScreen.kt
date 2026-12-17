@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.BeliefGraph
import org.positronicbrain.robbie.core.GraphNode
import org.positronicbrain.robbie.core.GraphPoint
import org.positronicbrain.robbie.core.entityKindName
import org.positronicbrain.robbie.core.graphEdgeCaption
import org.positronicbrain.robbie.core.graphNodeName
import org.positronicbrain.robbie.core.nearestPoint

/** The side of the square the view model lays the graph out in; the screen scales it to fit. */
const val GRAPH_AREA = 1000f

private val ClaimColor = Color(0xFF16C7D9)
private val EvidenceColor = Color(0xFFF4B942)
private val EntityColor = Color(0xFF8B5CF6)

/**
 * How what the brain believes hangs together: claims, the notes they rest on, and missions.
 *
 * The picture is for getting a feel for the shape; it is never the only way in. Tapping a point
 * lists everything one line away as text, each of which can be tapped in turn, and with nothing
 * picked the panel lists the most connected points — so the whole graph can be walked without
 * hitting a dot the size of a fingertip. Pinch to zoom, drag to move.
 */
@Composable
fun GraphScreen(
    graph: BeliefGraph?,
    layout: Map<String, GraphPoint>,
    loading: Boolean,
    error: String?,
    voiceNoteIds: Set<String>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenNote: (String) -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }

    var selected by remember { mutableStateOf<String?>(null) }
    // A selection from a previous load may name a point that is gone now.
    val selectedNode = selected?.let { id -> graph?.nodes?.firstOrNull { it.id == id } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("How it connects") },
                navigationIcon = { BackButton(onBack) },
                actions = { TextButton(onClick = onRefresh, enabled = !loading) { Text("Reload") } },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            error?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            when {
                graph == null -> Unit
                graph.nodes.isEmpty() -> EmptyState(
                    title = "Nothing to connect yet",
                    detail = "Accept a claim in Review and it shows up here, with the notes it " +
                        "rests on.",
                )
                else -> {
                    Legend()
                    if (graph.truncated) {
                        Text(
                            "Showing your newest claims only; older ones are left out of the picture.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    GraphCanvas(
                        graph = graph,
                        layout = layout,
                        selected = selectedNode?.id,
                        onSelect = { selected = it },
                        modifier = Modifier.weight(0.55f).fillMaxWidth(),
                    )
                    HorizontalDivider()
                    GraphPanel(
                        graph = graph,
                        selected = selectedNode,
                        voiceNoteIds = voiceNoteIds,
                        onSelect = { selected = it },
                        onOpenNote = onOpenNote,
                        modifier = Modifier.weight(0.45f).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun nodeColor(kind: String): Color = when (kind) {
    "claim" -> ClaimColor
    "evidence" -> EvidenceColor
    "mission" -> MaterialTheme.colorScheme.onSurface
    "entity" -> EntityColor
    else -> MaterialTheme.colorScheme.outline
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf(
            "claim" to "Claim",
            "evidence" to "Note",
            "entity" to "Person, place…",
            "mission" to "Mission",
        ).forEach {
            (kind, name) ->
            val color = nodeColor(kind)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(modifier = Modifier.size(10.dp)) { drawCircle(color) }
                Text(
                    " $name",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            "red: against",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun GraphCanvas(
    graph: BeliefGraph,
    layout: Map<String, GraphPoint>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier,
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    val edgeColors = mapOf(
        "supports" to MaterialTheme.colorScheme.outline,
        "refutes" to MaterialTheme.colorScheme.error,
        "depends_on" to ClaimColor,
        "contradicts" to MaterialTheme.colorScheme.error,
        "in_mission" to MaterialTheme.colorScheme.outlineVariant,
        "mentions" to EntityColor.copy(alpha = 0.6f),
    )
    val fallbackEdge = MaterialTheme.colorScheme.outlineVariant
    val ring = MaterialTheme.colorScheme.primary
    val kindColors = graph.nodes.associate { it.id to nodeColor(it.kind) }
    val dashed = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))
    val around = selected?.let { id -> graph.neighbours(id).map { it.other.id }.toSet() + id }

    Box(
        modifier = modifier.semantics {
            contentDescription = "Belief graph: ${graph.nodes.size} points, " +
                "${graph.edges.size} connections. The list below reads it as text."
        },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(graph) {
                    detectTransformGestures { centroid, panChange, zoomChange, _ ->
                        val next = (zoom * zoomChange).coerceIn(0.5f, 6f)
                        // Zoom about the fingers, not the corner.
                        pan = centroid - (centroid - pan) * (next / zoom) + panChange
                        zoom = next
                    }
                }
                .pointerInput(graph, layout) {
                    detectTapGestures { tap ->
                        val fit = minOf(size.width, size.height) / GRAPH_AREA
                        val origin = Offset(
                            (size.width - GRAPH_AREA * fit) / 2,
                            (size.height - GRAPH_AREA * fit) / 2,
                        )
                        val scale = fit * zoom
                        val local = (tap - pan - origin * zoom) / scale
                        // Reach is a fingertip on screen, whatever the zoom.
                        val reach = 24.dp.toPx() / scale
                        onSelect(nearestPoint(layout, local.x, local.y, reach))
                    }
                },
        ) {
            val fit = minOf(size.width, size.height) / GRAPH_AREA
            val origin = Offset(
                (size.width - GRAPH_AREA * fit) / 2,
                (size.height - GRAPH_AREA * fit) / 2,
            )
            val scale = fit * zoom
            fun at(p: GraphPoint) = Offset(p.x * scale, p.y * scale) + origin * zoom + pan

            for (edge in graph.edges) {
                val a = layout[edge.source] ?: continue
                val b = layout[edge.target] ?: continue
                val lit = around == null || (edge.source == selected || edge.target == selected)
                drawLine(
                    color = (edgeColors[edge.kind] ?: fallbackEdge).copy(alpha = if (lit) 0.9f else 0.15f),
                    start = at(a),
                    end = at(b),
                    strokeWidth = if (lit && around != null) 3.dp.toPx() else 1.5.dp.toPx(),
                    pathEffect = if (edge.kind == "contradicts" || edge.kind == "in_mission") dashed else null,
                )
            }
            val radius = 5.dp.toPx() * zoom.coerceIn(1f, 2f)
            for (node in graph.nodes) {
                val p = layout[node.id] ?: continue
                val lit = around == null || node.id in around
                val color = kindColors[node.id] ?: fallbackEdge
                drawCircle(
                    color = color.copy(alpha = if (lit) 1f else 0.25f),
                    radius = if (node.kind == "mission") radius * 1.4f else radius,
                    center = at(p),
                )
                if (node.id == selected) {
                    drawCircle(ring, radius = radius * 2.2f, center = at(p), style = Stroke(2.dp.toPx()))
                }
            }
        }
    }
}

@Composable
private fun GraphPanel(
    graph: BeliefGraph,
    selected: GraphNode?,
    voiceNoteIds: Set<String>,
    onSelect: (String?) -> Unit,
    onOpenNote: (String) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selected == null) {
            item {
                SectionLabel("Most connected")
                Text(
                    "Tap a point in the picture, or one of these.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val top = graph.mostConnected(20)
            if (top.isEmpty()) {
                item {
                    Text(
                        "Nothing here is connected to anything else yet.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            items(top, key = { it.first.id }) { (node, lines) ->
                NodeRow(
                    title = node.label,
                    caption = (if (node.kind == "entity") entityKindName(node.detail) else graphNodeName(node.kind)) +
                        " · $lines " +
                        if (lines == 1) "connection" else "connections",
                    color = nodeColor(node.kind),
                    onClick = { onSelect(node.id) },
                )
            }
            return@LazyColumn
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    buildList {
                        add(graphNodeName(selected.kind))
                        selected.detail?.let {
                            add(
                                when (selected.kind) {
                                    "evidence" -> sourceLabel(it)
                                    "entity" -> entityKindName(it)
                                    else -> it.replace('_', ' ')
                                },
                            )
                        }
                        selected.at?.let { add(dayLabel(it)) }
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(selected.label, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (selected.kind == "evidence" && selected.id in voiceNoteIds) {
                        TextButton(onClick = { onOpenNote(selected.id) }) { Text("Open note") }
                    }
                    TextButton(onClick = { onSelect(null) }) { Text("Clear") }
                }
            }
        }
        val neighbours = graph.neighbours(selected.id)
        if (neighbours.isEmpty()) {
            item { Text("Connected to nothing else.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(neighbours.size) { i ->
            val (edge, other, outgoing) = neighbours[i]
            NodeRow(
                title = other.label,
                caption = graphEdgeCaption(edge, outgoing),
                color = nodeColor(other.kind),
                onClick = { onSelect(other.id) },
            )
        }
    }
}

@Composable
private fun NodeRow(title: String, caption: String, color: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(color = color, shape = CircleShape, modifier = Modifier.size(10.dp)) {}
            Column {
                Text(
                    caption,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
