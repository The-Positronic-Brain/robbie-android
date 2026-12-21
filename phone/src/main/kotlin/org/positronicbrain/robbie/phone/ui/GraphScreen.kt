@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package org.positronicbrain.robbie.phone.ui

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.view.accessibility.AccessibilityManager
import org.positronicbrain.robbie.core.Belief
import org.positronicbrain.robbie.core.BeliefGraph
import org.positronicbrain.robbie.core.Camera
import org.positronicbrain.robbie.core.ClaimState
import org.positronicbrain.robbie.core.ClaimStatus
import org.positronicbrain.robbie.core.GRAPH_EDGE_KINDS
import org.positronicbrain.robbie.core.GRAPH_NODE_KINDS
import org.positronicbrain.robbie.core.GraphFilter
import org.positronicbrain.robbie.core.GraphIndex
import org.positronicbrain.robbie.core.GraphNode
import org.positronicbrain.robbie.core.GraphPoint
import org.positronicbrain.robbie.core.LabelCandidate
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.core.Outline
import org.positronicbrain.robbie.core.edgeKindChipName
import org.positronicbrain.robbie.core.edgeStyle
import org.positronicbrain.robbie.core.entityKindName
import org.positronicbrain.robbie.core.fitCamera
import org.positronicbrain.robbie.core.graphEdgeCaption
import org.positronicbrain.robbie.core.graphNodeName
import org.positronicbrain.robbie.core.nodeImportance
import org.positronicbrain.robbie.core.nodeKindChipName
import org.positronicbrain.robbie.core.nodeRadiusDp
import org.positronicbrain.robbie.core.nodeShape
import org.positronicbrain.robbie.core.pickLabels
import org.positronicbrain.robbie.core.searchNodes
import org.positronicbrain.robbie.core.truncateLabel
import org.positronicbrain.robbie.core.visibleGraph
import org.positronicbrain.robbie.phone.R

/** The side of the square the view model lays the graph out in; the camera scales it to fit. */
const val GRAPH_AREA = 2000f

/** AnimatedVisibility without the scope-receiver overload the surrounding Column would pick. */
@Composable
private fun Reveal(
    visible: Boolean,
    modifier: Modifier = Modifier,
    enter: EnterTransition = androidx.compose.animation.fadeIn(),
    exit: ExitTransition = androidx.compose.animation.fadeOut(),
    content: @Composable () -> Unit,
) {
    androidx.compose.animation.AnimatedVisibility(visible = visible, modifier = modifier, enter = enter, exit = exit) { content() }
}

private class CameraMove(val to: Camera, val animate: Boolean)

private fun lerp(a: Camera, b: Camera, t: Float) = Camera(
    a.scale + (b.scale - a.scale) * t,
    a.offsetX + (b.offsetX - a.offsetX) * t,
    a.offsetY + (b.offsetY - a.offsetY) * t,
)

/**
 * How what the brain believes hangs together.
 *
 * It opens on the best-connected handful, not the whole hairball. Tap a node to focus it: its
 * neighbours stay lit, the rest dim, and a sheet gives the full text, the citation and the
 * actions. "Show N more" on a node reveals what is hidden around it without moving anything
 * already on screen (the whole graph is laid out once). Every encoding has two cues — kind is
 * shape + icon + hue, a claim's state is outline + fading + glyph, a line's kind is dash +
 * arrowheads — and the whole graph is reachable as a list for anyone the canvas cannot serve.
 */
@Composable
fun GraphScreen(
    graph: BeliefGraph?,
    layout: Map<String, GraphPoint>,
    loading: Boolean,
    error: String?,
    voiceNoteIds: Set<String>,
    doubtIds: Set<String>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenReview: () -> Unit,
    onWithdraw: (Belief, String) -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }

    val context = LocalContext.current
    val density = LocalDensity.current.density
    val motionScale = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }
    val touchExploration = remember {
        (context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)
            ?.isTouchExplorationEnabled == true
    }

    val index = remember(graph, doubtIds) { graph?.let { GraphIndex(it, doubtIds) } }

    var selected by remember { mutableStateOf<String?>(null) }
    val history = remember { mutableStateListOf<String?>() }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var filter by remember { mutableStateOf(GraphFilter()) }
    var legendOpen by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var listMode by remember { mutableStateOf(touchExploration) }
    var withdrawing by remember { mutableStateOf<Belief?>(null) }
    var camera by remember { mutableStateOf(Camera(1f, 0f, 0f)) }
    var move by remember { mutableStateOf<CameraMove?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    // A selection from a previous load may name a node that is gone now.
    val selectedNode = selected?.let { index?.byId?.get(it) }
    val visible = remember(index, filter, selectedNode?.id, expanded) {
        index?.let { visibleGraph(it, filter, selectedNode?.id, expanded) }
    }

    fun fit(ids: Collection<String>, animate: Boolean, sheet: Boolean, onlyIfOffscreen: Boolean = false) {
        if (size.width == 0) return
        val pts = ids.mapNotNull { layout[it] }
        if (pts.isEmpty()) return
        val w = size.width.toFloat()
        val h = size.height.toFloat() * if (sheet) 0.46f else 1f
        val pad = 56f * density
        if (onlyIfOffscreen) {
            val inside = pts.all {
                val x = camera.toScreenX(it.x)
                val y = camera.toScreenY(it.y)
                x in pad..(w - pad) && y in pad..(h - pad)
            }
            if (inside) return
        }
        move = CameraMove(fitCamera(pts, w, h, pad, maxScale = 1.3f * density), animate)
    }

    fun neighbourhood(id: String): List<String> =
        listOf(id) + (index?.neighbours(id)?.filter { index.passes(it.other, filter) }?.map { it.other.id }.orEmpty())

    fun select(id: String?) {
        if (id == selected) return
        if (id == null) {
            history.clear()
            selected = null
            return
        }
        history.add(selected)
        selected = id
        fit(neighbourhood(id), animate = true, sheet = !listMode, onlyIfOffscreen = true)
    }

    fun expand(id: String) {
        expanded = expanded + id
        fit(neighbourhood(id), animate = true, sheet = selected != null && !listMode)
    }

    fun reset() {
        selected = null
        history.clear()
        expanded = emptySet()
        filter = GraphFilter()
        searching = false
        query = ""
    }

    LaunchedEffect(layout, size, graph) {
        if (size.width > 0 && visible != null && layout.isNotEmpty()) {
            fit(visible.nodeIds, animate = false, sheet = false)
        }
    }

    LaunchedEffect(move) {
        val m = move ?: return@LaunchedEffect
        val from = camera
        if (!m.animate || motionScale == 0f) {
            camera = m.to
            return@LaunchedEffect
        }
        val progress = Animatable(0f)
        progress.animateTo(1f, tween((320 * motionScale).toInt(), easing = FastOutSlowInEasing)) {
            camera = lerp(from, m.to, value)
        }
    }

    BackHandler(enabled = searching || selected != null || legendOpen) {
        when {
            searching -> { searching = false; query = "" }
            legendOpen -> legendOpen = false
            history.isNotEmpty() -> {
                val back = history.removeAt(history.lastIndex)
                selected = back
                if (back != null) fit(neighbourhood(back), animate = true, sheet = !listMode, onlyIfOffscreen = true)
            }
            else -> selected = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("How it connects", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                        Icon(Icons.Filled.Search, contentDescription = "Search the graph")
                    }
                    IconButton(
                        onClick = { visible?.let { fit(it.nodeIds, animate = true, sheet = selectedNode != null && !listMode) } },
                        enabled = !listMode && visible != null,
                    ) {
                        Icon(painterResource(R.drawable.ic_lucide_maximize), contentDescription = "Fit graph to screen")
                    }
                    IconButton(onClick = { listMode = !listMode }) {
                        Icon(
                            if (listMode) painterResource(R.drawable.ic_lucide_circle_dot)
                            else painterResource(R.drawable.ic_lucide_list_tree),
                            contentDescription = if (listMode) "Show graph view" else "Show list view",
                        )
                    }
                    IconButton(onClick = onRefresh, enabled = !loading) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Reload graph")
                    }
                },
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
                graph == null || index == null || visible == null -> Unit
                graph.nodes.isEmpty() -> EmptyState(
                    title = "Nothing to connect yet",
                    detail = "Accept a claim in Review and it shows up here, with the notes it rests on.",
                )
                else -> {
                    if (searching) {
                        SearchBar(query, { query = it }, index, onPick = {
                            searching = false
                            query = ""
                            if (it.id !in visible.nodeIds) expanded = expanded + it.id
                            select(it.id)
                        })
                    }
                    FilterRow(
                        index = index,
                        filter = filter,
                        legendOpen = legendOpen,
                        canReset = filter.active || expanded.isNotEmpty() || selected != null,
                        onFilter = { filter = it },
                        onLegend = { legendOpen = !legendOpen },
                        onReset = {
                            reset()
                            fit(index.top(18, GraphFilter()).map { it.id }, animate = true, sheet = false)
                        },
                    )
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (listMode) {
                            GraphList(index, filter, selectedNode?.id, onSelect = { select(it) })
                        } else {
                            GraphCanvas(
                                index = index,
                                layout = layout,
                                visible = visible.nodeIds,
                                visibleEdges = visible.edges,
                                hidden = visible.hidden,
                                selected = selectedNode?.id,
                                camera = camera,
                                onCamera = { move = null; camera = it },
                                onMove = { move = CameraMove(it, true) },
                                onSize = { size = it },
                                onSelect = { select(it) },
                                onExpand = { expand(it) },
                            )
                        }
                        Text(
                            "Showing ${visible.nodeIds.size} of ${graph.nodes.size}" +
                                if (graph.truncated) " · newest claims only" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                        Reveal(
                            visible = legendOpen,
                            modifier = Modifier.align(Alignment.TopStart).padding(top = 32.dp, start = 8.dp, end = 8.dp),
                        ) { Legend(onClose = { legendOpen = false }) }

                        BoxWithConstraints(modifier = Modifier.align(Alignment.BottomCenter)) {
                            Reveal(
                                visible = selectedNode != null,
                                enter = if (motionScale == 0f) EnterTransition.None else slideInVertically { it },
                                exit = if (motionScale == 0f) ExitTransition.None else slideOutVertically { it },
                            ) {
                                selectedNode?.let { node ->
                                    DetailsSheet(
                                        index = index,
                                        node = node,
                                        hiddenCount = visible.hidden[node.id] ?: 0,
                                        isVoiceNote = node.id in voiceNoteIds,
                                        maxHeight = maxHeight * 0.5f,
                                        onClose = { select(null) },
                                        onSelect = { select(it) },
                                        onExpand = { expand(node.id) },
                                        onOpenNote = { onOpenNote(node.id) },
                                        onOpenReview = onOpenReview,
                                        onWithdraw = {
                                            withdrawing = Belief(
                                                id = node.id,
                                                spaceId = node.spaceId,
                                                statement = node.label,
                                                claimType = node.detail,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    withdrawing?.let { belief ->
        WithdrawDialog(
            belief = belief,
            onCancel = { withdrawing = null },
            onConfirm = { reason ->
                withdrawing = null
                onWithdraw(belief, reason)
            },
        )
    }
}

// ---------------------------------------------------------------------------------- chips ----

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, index: GraphIndex, onPick: (GraphNode) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val hits = remember(query, index) { searchNodes(index, query, 6) }
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            placeholder = { Text("Find a person, claim or note") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { hits.firstOrNull()?.let(onPick) }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        hits.forEach { node ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(node) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KindBadge(node, size = 28.dp)
                Column {
                    Text(truncateLabel(node.label, 70), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(nodeSubtitle(index, node), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (query.isNotBlank() && hits.isEmpty()) {
            Text("Nothing matches “${query.trim()}”.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
        }
    }
}

@Composable
private fun FilterRow(
    index: GraphIndex,
    filter: GraphFilter,
    legendOpen: Boolean,
    canReset: Boolean,
    onFilter: (GraphFilter) -> Unit,
    onLegend: () -> Unit,
    onReset: () -> Unit,
) {
    val colors = graphColors
    val icons = rememberGraphIcons()
    val kindsPresent = GRAPH_NODE_KINDS.filter { k -> index.graph.nodes.any { it.kind == k } }
    val statesPresent = ClaimState.entries.filter { s -> index.status.values.any { it.state == s } && s != ClaimState.ACCEPTED }
    val edgesPresent = GRAPH_EDGE_KINDS.filter { k -> index.graph.edges.any { it.kind == k } }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item("legend") {
            FilterChip(
                selected = legendOpen,
                onClick = onLegend,
                label = { Text("Legend") },
                leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
            )
        }
        items(kindsPresent, key = { "k$it" }) { kind ->
            val shown = kind !in filter.hiddenKinds
            FilterChip(
                selected = shown,
                onClick = {
                    onFilter(filter.copy(hiddenKinds = if (shown) filter.hiddenKinds + kind else filter.hiddenKinds - kind))
                },
                label = { Text(nodeKindChipName(kind), textDecoration = if (shown) null else TextDecoration.LineThrough) },
                leadingIcon = {
                    Icon(icons.forKind(kind), contentDescription = null, tint = colors.kind(kind), modifier = Modifier.size(18.dp))
                },
                modifier = Modifier.semantics { stateDescription = if (shown) "shown" else "hidden" },
            )
        }
        items(statesPresent, key = { "s$it" }) { state ->
            val shown = state !in filter.hiddenStates
            FilterChip(
                selected = shown,
                onClick = {
                    onFilter(filter.copy(hiddenStates = if (shown) filter.hiddenStates + state else filter.hiddenStates - state))
                },
                label = { Text(state.label, textDecoration = if (shown) null else TextDecoration.LineThrough) },
                modifier = Modifier.semantics { stateDescription = if (shown) "shown" else "hidden" },
            )
        }
        items(edgesPresent, key = { "e$it" }) { kind ->
            val shown = kind !in filter.hiddenEdgeKinds
            FilterChip(
                selected = shown,
                onClick = {
                    onFilter(filter.copy(hiddenEdgeKinds = if (shown) filter.hiddenEdgeKinds + kind else filter.hiddenEdgeKinds - kind))
                },
                label = { Text(edgeKindChipName(kind), textDecoration = if (shown) null else TextDecoration.LineThrough) },
                leadingIcon = {
                    val style = edgeStyle(kind)
                    val c = if (style.danger) colors.danger else MaterialTheme.colorScheme.onSurfaceVariant
                    Canvas(Modifier.size(width = 22.dp, height = 18.dp)) {
                        drawGraphEdge(
                            Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 0f, 0f,
                            style.copy(widthDp = style.widthDp.coerceAtMost(2f)), c, density,
                        )
                    }
                },
                modifier = Modifier.semantics { stateDescription = if (shown) "shown" else "hidden" },
            )
        }
        if (canReset) {
            item("reset") {
                AssistChip(onClick = onReset, label = { Text("Reset view") })
            }
        }
    }
}

// ----------------------------------------------------------------------------------- canvas ---

@Composable
private fun GraphCanvas(
    index: GraphIndex,
    layout: Map<String, GraphPoint>,
    visible: Set<String>,
    visibleEdges: List<org.positronicbrain.robbie.core.GraphEdge>,
    hidden: Map<String, Int>,
    selected: String?,
    camera: Camera,
    onCamera: (Camera) -> Unit,
    onMove: (Camera) -> Unit,
    onSize: (IntSize) -> Unit,
    onSelect: (String?) -> Unit,
    onExpand: (String) -> Unit,
) {
    val colors = graphColors
    val icons = rememberGraphIcons()
    val d = LocalDensity.current.density
    val measurer = rememberTextMeasurer()
    val surface = MaterialTheme.colorScheme.surface
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium)
    val badgeStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold)

    val radii = remember(index, d) {
        index.graph.nodes.associate { it.id to nodeRadiusDp(nodeImportance(index.degreeOf(it.id), index.maxDegree)) * d }
    }
    val around = remember(selected, index) {
        selected?.let { id -> index.neighbours(id).map { it.other.id }.toSet() + id }
    }
    val nodes = remember(visible, index, selected) {
        // Draw the quiet ones first and the focus last, so it is never covered.
        visible.mapNotNull { index.byId[it] }
            .sortedBy { if (it.id == selected) 2 else if (around?.contains(it.id) == true) 1 else 0 }
    }
    val a11y = "Belief graph, ${visible.size} of ${index.graph.nodes.size} points shown. " +
        "Use the list view for a screen reader."

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged(onSize)
            .semantics { contentDescription = a11y }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val z = camera.zoomAbout(centroid.x, centroid.y, zoom, 0.02f, 8f * d)
                    onCamera(Camera(z.scale, z.offsetX + pan.x, z.offsetY + pan.y))
                }
            }
            .pointerInput(nodes, hidden, camera) {
                fun hit(tap: Offset): Pair<GraphNode, Boolean>? {
                    var best: Pair<GraphNode, Boolean>? = null
                    var bestD = Float.MAX_VALUE
                    for (n in nodes) {
                        val p = layout[n.id] ?: continue
                        val c = Offset(camera.toScreenX(p.x), camera.toScreenY(p.y))
                        val r = radii[n.id] ?: continue
                        if (hidden[n.id] != null) {
                            val bc = Offset(c.x + r * 0.85f, c.y + r * 0.85f)
                            if ((tap - bc).getDistance() <= 16.dp.toPx()) return n to true
                        }
                        val dist = (tap - c).getDistance()
                        // At least a fingertip, whatever the node's size.
                        if (dist <= maxOf(r + 6.dp.toPx(), 24.dp.toPx()) && dist < bestD) {
                            best = n to false
                            bestD = dist
                        }
                    }
                    return best
                }
                detectTapGestures(
                    onTap = { tap ->
                        val h = hit(tap)
                        when {
                            h == null -> onSelect(null)
                            h.second -> onExpand(h.first.id)
                            else -> onSelect(h.first.id)
                        }
                    },
                    onDoubleTap = { tap ->
                        val h = hit(tap)
                        if (h != null && !h.second) onSelect(h.first.id)
                        else onMove(camera.zoomAbout(tap.x, tap.y, 2f, 0.02f, 8f * d))
                    },
                )
            },
    ) {
        fun at(id: String): Offset? = layout[id]?.let { Offset(camera.toScreenX(it.x), camera.toScreenY(it.y)) }
        val dim = 0.18f

        // Lines: the quiet ones first, then the ones touching the focus, contradictions on top.
        val ordered = visibleEdges.sortedBy {
            when {
                it.kind == "contradicts" -> 2
                selected != null && (it.source == selected || it.target == selected) -> 1
                else -> 0
            }
        }
        for (edge in ordered) {
            val a = at(edge.source) ?: continue
            val b = at(edge.target) ?: continue
            val style = edgeStyle(edge.kind)
            val lit = selected == null || edge.source == selected || edge.target == selected
            val base = when {
                style.danger -> colors.danger
                edge.kind == "depends_on" -> colors.claim
                edge.kind == "mentions" -> colors.entity
                edge.kind == "in_mission" -> muted
                else -> ink.copy(alpha = 0.75f)
            }
            val alpha = if (lit) (if (edge.kind == "in_mission" || edge.kind == "mentions") 0.55f else 0.9f) else dim * 0.8f
            drawGraphEdge(
                a, b, radii[edge.source] ?: 0f, radii[edge.target] ?: 0f, style, base.copy(alpha = alpha), d,
                widthScale = if (selected != null && lit) 1.3f else 1f,
            )
        }

        // Contradictions get a mark in the middle, so they read without colour.
        for (edge in ordered) {
            if (edge.kind != "contradicts") continue
            val a = at(edge.source) ?: continue
            val b = at(edge.target) ?: continue
            val lit = selected == null || edge.source == selected || edge.target == selected
            val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
            val alpha = if (lit) 1f else 0.3f
            drawCircle(colors.danger.copy(alpha = alpha), 9.dp.toPx(), mid)
            val t = measurer.measure("≠", badgeStyle.copy(fontSize = 13.sp), maxLines = 1)
            drawText(t, color = colors.onNode, topLeft = Offset(mid.x - t.size.width / 2f, mid.y - t.size.height / 2f))
        }

        // Words on the lines around the focus.
        if (selected != null) {
            for (edge in ordered) {
                if (edge.source != selected && edge.target != selected) continue
                val a = at(edge.source) ?: continue
                val b = at(edge.target) ?: continue
                if ((a - b).getDistance() < 90.dp.toPx()) continue
                val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2 - (if (edge.kind == "contradicts") 20.dp.toPx() else 0f))
                val t = measurer.measure(edgeKindChipName(edge.kind), labelStyle, maxLines = 1)
                val w = t.size.width + 10.dp.toPx()
                val h = t.size.height + 2.dp.toPx()
                drawRoundRect(
                    surface.copy(alpha = 0.9f), Offset(mid.x - w / 2, mid.y - h / 2),
                    androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(h / 2),
                )
                drawText(t, color = if (edgeStyle(edge.kind).danger) colors.danger else muted, topLeft = Offset(mid.x - t.size.width / 2f, mid.y - t.size.height / 2f))
            }
        }

        // Nodes.
        for (node in nodes) {
            val c = at(node.id) ?: continue
            val r = radii[node.id] ?: continue
            val shape = nodeShape(node.kind)
            val status: ClaimStatus? = index.status[node.id]
            val lit = around == null || node.id in around
            val faded = status?.faded == true
            val alpha = (if (lit) 1f else dim) * (if (faded) 0.45f else 1f)
            val kindColor = colors.kind(node.kind)

            if (node.id == selected) {
                drawRing(shape, c, r, 9.dp.toPx(), primary, 3.dp.toPx(), null)
            }
            // The warning ring sits outside the state outline: two rings means "look at this".
            if (status?.warning == true) {
                drawRing(shape, c, r, 8.dp.toPx(), colors.warning.copy(alpha = alpha), 3.dp.toPx(), null)
            }
            drawPath(nodePath(shape, c, r), surface.copy(alpha = alpha))
            drawPath(nodePath(shape, c, r), kindColor.copy(alpha = alpha), style = Fill)
            if (status != null) {
                drawRing(shape, c, r, 4.dp.toPx(), kindColor.copy(alpha = alpha), 1.75f * d, outlineEffect(status.outline, d))
            }
            drawIcon(icons.forNode(node), c, r * 1.15f, colors.onNode, alpha)
            if (status?.warning == true) {
                val bc = Offset(c.x + r * 0.8f, c.y - r * 0.8f)
                drawCircle(colors.warning, 9.dp.toPx(), bc)
                drawIcon(if (status.contested) icons.warning else icons.reread, bc, 12.dp.toPx(), Color.White)
            }
            hidden[node.id]?.let { n ->
                val bc = Offset(c.x + r * 0.85f, c.y + r * 0.85f)
                drawCircle(primary, 10.dp.toPx(), bc)
                val t = measurer.measure("+$n", badgeStyle, maxLines = 1)
                drawText(t, color = onPrimary, topLeft = Offset(bc.x - t.size.width / 2f, bc.y - t.size.height / 2f))
            }
        }

        // Labels: the focus, then what is next to it, then the busiest; none on top of another.
        val candidates = ArrayList<LabelCandidate>()
        val texts = HashMap<String, androidx.compose.ui.text.TextLayoutResult>()
        for (node in nodes) {
            if (around != null && node.id !in around) continue
            val c = at(node.id) ?: continue
            val r = radii[node.id] ?: continue
            if (c.x < -50 || c.y < -50 || c.x > size.width + 50 || c.y > size.height + 50) continue
            val priority = when {
                node.id == selected -> 1000f
                around != null -> 500f
                else -> 100f * nodeImportance(index.degreeOf(node.id), index.maxDegree) + (if (node.kind == "entity") 10f else 0f)
            }
            val t = measurer.measure(truncateLabel(node.label, if (node.id == selected) 40 else 24), labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            texts[node.id] = t
            candidates += LabelCandidate(node.id, c.x, c.y + r + 10.dp.toPx(), t.size.width + 8.dp.toPx(), t.size.height.toFloat(), priority)
        }
        val obstacles = nodes.mapNotNull { n -> at(n.id)?.let { floatArrayOf(it.x, it.y, (radii[n.id] ?: 0f) + 6.dp.toPx()) } }
        val shown = pickLabels(candidates, obstacles, limit = 45)
        for (cand in candidates) {
            if (cand.id !in shown) continue
            val t = texts[cand.id] ?: continue
            drawRoundRect(
                surface.copy(alpha = 0.82f),
                Offset(cand.x - cand.width / 2, cand.y - 1.dp.toPx()),
                androidx.compose.ui.geometry.Size(cand.width, cand.height + 2.dp.toPx()),
                androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
            )
            drawText(t, color = ink, topLeft = Offset(cand.x - t.size.width / 2f, cand.y))
        }
    }
}

// -------------------------------------------------------------------------------- list view ---

@Composable
private fun GraphList(index: GraphIndex, filter: GraphFilter, selected: String?, onSelect: (String) -> Unit) {
    val rows = remember(index, filter) {
        index.graph.nodes.filter { index.passes(it, filter) }
            .sortedWith(compareByDescending<GraphNode> { index.degreeOf(it.id) }.thenBy { it.label })
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 36.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(rows, key = { it.id }) { node ->
            val sub = nodeSubtitle(index, node)
            Surface(
                onClick = { onSelect(node.id) },
                shape = MaterialTheme.shapes.small,
                tonalElevation = if (node.id == selected) 6.dp else 1.dp,
                modifier = Modifier.fillMaxWidth().semantics {
                    role = Role.Button
                    contentDescription = "${truncateLabel(node.label, 140)}. $sub"
                },
            ) {
                Row(
                    modifier = Modifier.padding(12.dp).clearAndSetSemantics {},
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KindBadge(node, size = 32.dp)
                    Column(Modifier.weight(1f)) {
                        Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(node.label, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun nodeSubtitle(index: GraphIndex, node: GraphNode): String {
    val lines = index.degreeOf(node.id)
    return buildList {
        add(
            when (node.kind) {
                "entity" -> entityKindName(node.detail)
                "claim" -> index.status[node.id]?.caption ?: "Claim"
                "evidence" -> "Note"
                "mission" -> "Mission"
                else -> node.kind
            },
        )
        add("$lines ${if (lines == 1) "connection" else "connections"}")
    }.joinToString(" · ")
}

/** A node's kind as a small badge: its shape in its colour, with its icon. */
@Composable
private fun KindBadge(node: GraphNode, size: androidx.compose.ui.unit.Dp) {
    val colors = graphColors
    val icons = rememberGraphIcons()
    val shape = nodeShape(node.kind)
    val color = colors.kind(node.kind)
    val painter = icons.forNode(node)
    Canvas(Modifier.size(size).clearAndSetSemantics {}) {
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = this.size.minDimension / 2 * 0.86f
        drawPath(nodePath(shape, c, r), color)
        drawIcon(painter, c, r * 1.15f, colors.onNode)
    }
}

// ----------------------------------------------------------------------------- details sheet ---

@Composable
private fun DetailsSheet(
    index: GraphIndex,
    node: GraphNode,
    hiddenCount: Int,
    isVoiceNote: Boolean,
    maxHeight: androidx.compose.ui.unit.Dp,
    onClose: () -> Unit,
    onSelect: (String) -> Unit,
    onExpand: () -> Unit,
    onOpenNote: () -> Unit,
    onOpenReview: () -> Unit,
    onWithdraw: () -> Unit,
) {
    val colors = graphColors
    val status = index.status[node.id]
    val neighbours = remember(node, index) { index.neighbours(node.id) }
    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 8.dp,
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KindBadge(node, size = 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        when (node.kind) {
                            "entity" -> entityKindName(node.detail)
                            else -> graphNodeName(node.kind)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    status?.let {
                        Text(
                            it.caption,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (it.warning) colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (it.warning) FontWeight.Bold else null,
                        )
                    }
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close details") }
            }
            Text(node.label, style = MaterialTheme.typography.titleMedium)
            val meta = buildList {
                if (node.kind == "claim") node.detail?.takeIf { ClaimState.fromWire(it) == null }?.let { add(it.replace('_', ' ')) }
                if (node.kind == "evidence") node.detail?.let { add(sourceLabel(it)) }
                if (node.kind == "mission") node.detail?.let { add(it.replace('_', ' ')) }
                node.at?.let { add(dayLabel(it)) }
            }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (hiddenCount > 0) {
                    FilledTonalButton(onClick = onExpand) {
                        Text("Show $hiddenCount more connection${if (hiddenCount == 1) "" else "s"}")
                    }
                }
                if (node.kind == "evidence" && isVoiceNote) Button(onClick = onOpenNote) { Text("Open note") }
                if (status?.needsReview == true) Button(onClick = onOpenReview) { Text("Review") }
                if (node.kind == "claim" && status?.faded != true) {
                    OutlinedButton(onClick = onWithdraw) { Text("Withdraw…", color = colors.danger) }
                }
            }

            if (neighbours.isEmpty()) {
                Text("Connected to nothing else.", style = MaterialTheme.typography.bodyMedium)
            } else {
                // Contradictions first, then what it rests on (the citation), then the rest.
                val sorted = neighbours.sortedBy {
                    when (it.edge.kind) {
                        "contradicts", "refutes" -> 0
                        "supports" -> 1
                        "depends_on" -> 2
                        else -> 3
                    }
                }
                HorizontalDivider()
                sorted.forEach { n ->
                    val danger = edgeStyle(n.edge.kind).danger
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onSelect(n.other.id) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KindBadge(n.other, size = 28.dp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                graphEdgeCaption(n.edge, n.outgoing),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (danger) colors.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (danger) FontWeight.Bold else null,
                            )
                            Text(n.other.label, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

// --------------------------------------------------------------------------------- legend ---

@Composable
private fun Legend(onClose: () -> Unit) {
    val colors = graphColors
    val icons = rememberGraphIcons()
    val d = LocalDensity.current.density
    val ink = MaterialTheme.colorScheme.onSurface
    Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 6.dp, shadowElevation = 6.dp) {
        Column(
            modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("What you are looking at", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose, colors = IconButtonDefaults.iconButtonColors()) {
                    Icon(Icons.Filled.Close, contentDescription = "Close legend")
                }
            }
            SectionLabel("Shape and icon: what it is")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LegendNode("Person", NodeShape.CIRCLE, colors.entity, icons.user, null, false)
                LegendNode("Organization", NodeShape.CIRCLE, colors.entity, icons.organization, null, false)
                LegendNode("Project", NodeShape.CIRCLE, colors.entity, icons.project, null, false)
                LegendNode("Place", NodeShape.CIRCLE, colors.entity, icons.place, null, false)
                LegendNode("Claim", NodeShape.ROUNDED_SQUARE, colors.claim, icons.claim, Outline.SOLID, false)
                LegendNode("Note", NodeShape.HEXAGON, colors.evidence, icons.evidence, null, false)
                LegendNode("Mission", NodeShape.DIAMOND, colors.mission, icons.mission, null, false)
            }
            SectionLabel("Outline: where a claim stands")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LegendNode("Accepted", NodeShape.ROUNDED_SQUARE, colors.claim, icons.claim, Outline.SOLID, false)
                LegendNode("Proposed", NodeShape.ROUNDED_SQUARE, colors.claim, icons.claim, Outline.DASHED, false)
                LegendNode("Tentative", NodeShape.ROUNDED_SQUARE, colors.claim, icons.claim, Outline.DOTTED, false)
                LegendNode("Withdrawn or replaced", NodeShape.ROUNDED_SQUARE, colors.claim, icons.claim, Outline.SOLID, true)
                LegendNode("Contested or needs a re-read", NodeShape.ROUNDED_SQUARE, colors.claim, icons.claim, Outline.SOLID, false, warning = true)
            }
            Text("A “+3” badge means three connections are not shown yet: tap it.", style = MaterialTheme.typography.bodySmall)
            SectionLabel("Lines")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GRAPH_EDGE_KINDS.forEach { kind ->
                    val style = edgeStyle(kind)
                    val c = when {
                        style.danger -> colors.danger
                        kind == "depends_on" -> colors.claim
                        kind == "mentions" -> colors.entity
                        else -> ink.copy(alpha = 0.75f)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Canvas(Modifier.size(width = 40.dp, height = 20.dp)) {
                            drawGraphEdge(Offset(2f, size.height / 2), Offset(size.width - 2f, size.height / 2), 0f, 0f, style, c, d)
                        }
                        Text(edgeKindChipName(kind), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendNode(
    name: String,
    shape: NodeShape,
    color: Color,
    icon: Painter,
    outline: Outline?,
    faded: Boolean,
    warning: Boolean = false,
) {
    val colors = graphColors
    val d = LocalDensity.current.density
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(40.dp)) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = 12.dp.toPx()
            val a = if (faded) 0.45f else 1f
            if (warning) drawRing(shape, c, r, 8.dp.toPx(), colors.warning, 3.dp.toPx(), null)
            drawPath(nodePath(shape, c, r), color.copy(alpha = a))
            if (outline != null) drawRing(shape, c, r, 4.dp.toPx(), color.copy(alpha = a), 1.75f * d, outlineEffect(outline, d))
            drawIcon(icon, c, r * 1.15f, colors.onNode, a)
        }
        Text(name, style = MaterialTheme.typography.bodySmall)
    }
}
