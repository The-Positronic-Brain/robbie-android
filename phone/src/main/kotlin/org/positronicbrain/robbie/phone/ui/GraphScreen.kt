@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package org.positronicbrain.robbie.phone.ui

import org.positronicbrain.robbie.core.voicesShown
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.positronicbrain.robbie.core.MAX_ZOOM
import org.positronicbrain.robbie.core.MIN_ZOOM
import org.positronicbrain.robbie.core.drawnRadiusDp
import org.positronicbrain.robbie.core.nodeLook
import org.positronicbrain.robbie.core.radiusDp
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
import org.positronicbrain.robbie.core.ClaimStanding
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
import org.positronicbrain.robbie.core.Space
import org.positronicbrain.robbie.core.inDisplayOrder
import org.positronicbrain.robbie.core.label
import org.positronicbrain.robbie.core.edgeKindChipName
import org.positronicbrain.robbie.core.edgeStyle
import org.positronicbrain.robbie.core.entityKindName
import org.positronicbrain.robbie.core.fitCamera
import org.positronicbrain.robbie.core.graphEdgeCaption
import org.positronicbrain.robbie.core.graphNodeName
import org.positronicbrain.robbie.core.nodeImportance
import org.positronicbrain.robbie.core.nodeKindChipName
import org.positronicbrain.robbie.core.nodeShape
import org.positronicbrain.robbie.core.pickLabels
import org.positronicbrain.robbie.core.searchNodes
import org.positronicbrain.robbie.core.truncateLabel
import org.positronicbrain.robbie.core.visibleGraph
import org.positronicbrain.robbie.phone.R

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
    loaded: BeliefGraph?,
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
    /** The one space shown; null is all of them. */
    spaceChoice: String?,
    onChooseSpace: (String?) -> Unit,
) {
    val graph = remember(loaded) { loaded?.voicesShown() }
    LaunchedEffect(Unit) { onRefresh() }
    val spaces = LocalSpaces.current.inDisplayOrder()
    val spaceColor = spaceColors(spaces)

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
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var filter by remember { mutableStateOf(GraphFilter()) }
    var legendOpen by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var listMode by remember { mutableStateOf(touchExploration) }
    var withdrawing by remember { mutableStateOf<Belief?>(null) }
    // Read only while drawing and in callbacks, so a pan redraws the canvas and recomposes nothing.
    val cameraState = remember { mutableStateOf(Camera(1f, 0f, 0f)) }
    var camera by cameraState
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
        // Never closer than a little past 1:1 on a fit, and never further out than the zoom allows.
        val fitted = fitCamera(pts, w, h, pad, maxScale = 1.3f * density)
        move = CameraMove(
            if (fitted.scale >= MIN_ZOOM * density) fitted
            else Camera(MIN_ZOOM * density, 0f, 0f).let { m ->
                val cx = (pts.minOf { it.x } + pts.maxOf { it.x }) / 2
                val cy = (pts.minOf { it.y } + pts.maxOf { it.y }) / 2
                Camera(m.scale, w / 2 - cx * m.scale, h / 2 - cy * m.scale)
            },
            animate,
        )
    }

    fun neighbourhood(id: String): List<String> =
        listOf(id) + (index?.neighbours(id)?.filter { index.passes(it.other, filter) }?.map { it.other.id }.orEmpty())

    fun select(id: String?) {
        if (id == selected) return
        selected = id
        if (id == null) return
        fit(neighbourhood(id), animate = true, sheet = !listMode, onlyIfOffscreen = true)
    }

    fun expand(id: String) {
        expanded = expanded + id
        fit(neighbourhood(id), animate = true, sheet = selected != null && !listMode)
    }

    fun reset() {
        selected = null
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

    BackHandler(enabled = searching || selectedNode != null || legendOpen) {
        when {
            searching -> { searching = false; query = "" }
            legendOpen -> legendOpen = false
            else -> selected = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("How it connects", maxLines = 1, overflow = TextOverflow.Ellipsis, style = barTitleStyle()) },
                colors = barColors(),
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                        Icon(painterResource(R.drawable.ic_lucide_search), contentDescription = "Search the graph", modifier = Modifier.size(22.dp))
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
            SpaceSelector(spaces, spaceChoice, spaceColor) {
                selected = null
                expanded = emptySet()
                searching = false
                query = ""
                onChooseSpace(it)
            }
            val together = spaceChoice == null && spaces.size > 1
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
                            fit(visibleGraph(index, GraphFilter(), null, emptySet()).nodeIds, animate = true, sheet = false)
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
                                spaces = if (together) spaces else emptyList(),
                                spaceColor = spaceColor,
                                camera = { cameraState.value },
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
                        if (!listMode) {
                            fun zoomBy(factor: Float) {
                                if (size.width == 0) return
                                val h = size.height * if (selectedNode != null) 0.46f else 1f
                                move = CameraMove(
                                    camera.zoomAbout(size.width / 2f, h / 2f, factor, MIN_ZOOM * density, MAX_ZOOM * density),
                                    animate = true,
                                )
                            }
                            ZoomControls(
                                onZoomIn = { zoomBy(1.6f) },
                                onZoomOut = { zoomBy(1 / 1.6f) },
                                onFit = { fit(visible.nodeIds, animate = true, sheet = selectedNode != null) },
                                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                            )
                        }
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

/**
 * Personal, each organization by name, and All: one of them is always the one shown. It wraps
 * rather than scrolls, so none is out of sight, and each name beside its colour is the legend of
 * the picture when all are shown.
 */
@Composable
private fun SpaceSelector(
    spaces: List<Space>,
    chosen: String?,
    color: (String) -> Color,
    onChoose: (String?) -> Unit,
) {
    if (spaces.size < 2) return
    FlowRow(
        modifier = Modifier.padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        spaces.forEach { space ->
            FilterChip(
                selected = chosen == space.id,
                onClick = { if (chosen != space.id) onChoose(space.id) },
                label = { Text(space.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Box(Modifier.size(12.dp).background(color(space.id), CircleShape)) },
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
        FilterChip(
            selected = chosen == null,
            onClick = { if (chosen != null) onChoose(null) },
            label = { Text("All") },
            modifier = Modifier.semantics { role = Role.RadioButton },
        )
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
    /** The organizations to tell apart on the picture; empty while only one is shown. */
    spaces: List<Space>,
    spaceColor: (String) -> Color,
    camera: () -> Camera,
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

    // Radii in dp at zoom 1, the same the layout kept apart.
    val radii = remember(index) { index.graph.nodes.associate { it.id to index.radiusDp(it.id) } }
    val importance = remember(index) {
        index.graph.nodes.associate { it.id to nodeImportance(index.degreeOf(it.id), index.maxDegree) }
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

    // The gesture handlers live as long as the canvas; they read the latest of all of these.
    val latestNodes by rememberUpdatedState(nodes)
    val latestHidden by rememberUpdatedState(hidden)
    val latestLayout by rememberUpdatedState(layout)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestOnExpand by rememberUpdatedState(onExpand)
    val latestOnCamera by rememberUpdatedState(onCamera)
    val latestOnMove by rememberUpdatedState(onMove)
    val latestRadii by rememberUpdatedState(radii)
    val latestCamera by rememberUpdatedState(camera)
    val scope = rememberCoroutineScope()
    val fling = remember { arrayOfNulls<Job>(1) }
    val minScale = MIN_ZOOM * d
    val maxScale = MAX_ZOOM * d

    /** The node (and whether its "+n" badge) under a tap, hit-tested exactly as it is drawn. */
    fun hit(tap: Offset): Pair<GraphNode, Boolean>? {
        val cam = latestCamera()
        val z = cam.scale / d
        val look = nodeLook(z)
        var best: Pair<GraphNode, Boolean>? = null
        var bestD = Float.MAX_VALUE
        for (n in latestNodes.asReversed()) {
            val p = latestLayout[n.id] ?: continue
            val c = Offset(cam.toScreenX(p.x), cam.toScreenY(p.y))
            val r = drawnRadiusDp(latestRadii[n.id] ?: continue, z) * d
            if (look.badges && latestHidden[n.id] != null) {
                val bc = Offset(c.x + r * 0.85f, c.y + r * 0.85f)
                if ((tap - bc).getDistance() <= 16f * d) return n to true
            }
            val dist = (tap - c).getDistance()
            // At least a fingertip, whatever the node's drawn size.
            if (dist <= maxOf(r + 6f * d, 22f * d) && dist < bestD) {
                best = n to false
                bestD = dist
            }
        }
        return best
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged(onSize)
            .semantics { contentDescription = a11y }
            .pointerInput(Unit) {
                // Drag pans, pinch zooms about the fingers, a fast drag keeps gliding.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fling[0]?.cancel()
                    val velocity = VelocityTracker()
                    velocity.addPointerInputChange(down)
                    var zoom = 1f
                    var pan = Offset.Zero
                    var moving = false
                    var pinched = false
                    val slop = viewConfiguration.touchSlop
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) break
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break
                        val z = event.calculateZoom()
                        val p = event.calculatePan()
                        if (!moving) {
                            zoom *= z
                            pan += p
                            val spread = event.calculateCentroidSize(useCurrent = false)
                            if (abs(1 - zoom) * spread > slop || pan.getDistance() > slop) moving = true
                        }
                        if (moving) {
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid != Offset.Unspecified && (z != 1f || p != Offset.Zero)) {
                                latestOnCamera(latestCamera().transform(centroid.x, centroid.y, p.x, p.y, z, minScale, maxScale))
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                        if (pressed > 1) pinched = true
                        event.changes.firstOrNull { it.id == down.id }?.let { velocity.addPointerInputChange(it) }
                    }
                    if (moving && !pinched) {
                        val v = velocity.calculateVelocity()
                        var vx = v.x
                        var vy = v.y
                        if (vx * vx + vy * vy > 400f * d * 400f * d) {
                            fling[0] = scope.launch {
                                var last = withFrameNanos { it }
                                while (vx * vx + vy * vy > 30f * d * 30f * d) {
                                    val now = withFrameNanos { it }
                                    val dt = (now - last) / 1e9f
                                    last = now
                                    latestOnCamera(latestCamera().panBy(vx * dt, vy * dt))
                                    val decay = exp(-4.5f * dt)
                                    vx *= decay
                                    vy *= decay
                                }
                            }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { tap ->
                        val h = hit(tap)
                        when {
                            h == null -> latestOnSelect(null)
                            h.second -> latestOnExpand(h.first.id)
                            else -> latestOnSelect(h.first.id)
                        }
                    },
                    onDoubleTap = { tap ->
                        latestOnMove(latestCamera().zoomAbout(tap.x, tap.y, 2f, minScale, maxScale))
                    },
                )
            },
    ) {
        val cam = camera()
        val z = cam.scale / d
        val look = nodeLook(z)
        val small = look.sizeFactor.coerceAtMost(1f)
        fun at(id: String): Offset? = layout[id]?.let { Offset(cam.toScreenX(it.x), cam.toScreenY(it.y)) }
        fun rad(id: String): Float = drawnRadiusDp(radii[id] ?: 0f, z) * d
        val margin = 60f * d
        fun onScreen(c: Offset) = c.x > -margin && c.y > -margin && c.x < size.width + margin && c.y < size.height + margin
        val dim = 0.2f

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
            // Both ends off the same side of the screen: nothing of it shows.
            if ((a.x < 0 && b.x < 0) || (a.y < 0 && b.y < 0) ||
                (a.x > size.width && b.x > size.width) || (a.y > size.height && b.y > size.height)
            ) continue
            val style = edgeStyle(edge.kind)
            val focus = selected != null && (edge.source == selected || edge.target == selected)
            val lit = selected == null || focus
            val base = when {
                style.danger -> colors.danger
                edge.kind == "depends_on" -> colors.claim
                edge.kind == "mentions" -> colors.entity
                edge.kind == "in_mission" -> muted
                else -> ink
            }
            val alpha = when {
                !lit -> dim * 0.7f
                focus -> 1f
                edge.kind == "in_mission" || edge.kind == "mentions" -> 0.75f
                else -> 0.85f
            }
            drawGraphEdge(
                a, b, rad(edge.source), rad(edge.target), style, base.copy(alpha = alpha), d,
                widthScale = (if (focus) 1.7f else 1f) * (if (look.icons) 1f else 0.7f),
                arrows = look.icons,
            )
        }

        // Contradictions get a mark in the middle, so they read without colour.
        if (look.badges) {
            for (edge in ordered) {
                if (edge.kind != "contradicts") continue
                val a = at(edge.source) ?: continue
                val b = at(edge.target) ?: continue
                val lit = selected == null || edge.source == selected || edge.target == selected
                val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
                if (!onScreen(mid)) continue
                val alpha = if (lit) 1f else 0.3f
                drawCircle(colors.danger.copy(alpha = alpha), 10.dp.toPx(), mid)
                drawIcon(icons.swords, mid, 13.dp.toPx(), Color.White, alpha)
            }
        }

        // Words on the lines around the focus.
        if (selected != null && look.icons) {
            for (edge in ordered) {
                if (edge.source != selected && edge.target != selected) continue
                val a = at(edge.source) ?: continue
                val b = at(edge.target) ?: continue
                if ((a - b).getDistance() < rad(edge.source) + rad(edge.target) + 80.dp.toPx()) continue
                val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2 - (if (edge.kind == "contradicts") 20.dp.toPx() else 0f))
                if (!onScreen(mid)) continue
                val t = measurer.measure(edgeKindChipName(edge.kind), labelStyle, maxLines = 1)
                val w = t.size.width + 10.dp.toPx()
                val h = t.size.height + 2.dp.toPx()
                drawRoundRect(
                    surface.copy(alpha = 0.92f), Offset(mid.x - w / 2, mid.y - h / 2),
                    androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(h / 2),
                )
                drawText(t, color = if (edgeStyle(edge.kind).danger) colors.danger else muted, topLeft = Offset(mid.x - t.size.width / 2f, mid.y - t.size.height / 2f))
            }
        }

        // Nodes.
        for (node in nodes) {
            val c = at(node.id) ?: continue
            if (!onScreen(c)) continue
            val r = rad(node.id)
            val shape = nodeShape(node.kind)
            val status: ClaimStatus? = index.status[node.id]
            val lit = around == null || node.id in around
            val faded = status?.faded == true
            val alpha = (if (lit) 1f else dim) * (if (faded) 0.45f else 1f)
            val kindColor = colors.kind(node.kind)

            if (node.id == selected) {
                // Outside the organization's circle when there is one.
                val clear = if (spaces.isEmpty()) 0f else 5f * small
                drawRing(shape, c, r, (maxOf(9f * small, 4f) + clear) * d, primary, 3.dp.toPx(), null)
            }
            val standing = status?.standing
            drawPath(nodePath(shape, c, r), surface.copy(alpha = alpha))
            if (spaces.isNotEmpty()) {
                // A plain circle outside everything a claim's standing draws.
                drawCircle(spaceColor(node.spaceId).copy(alpha = alpha), r + 8f * small * d, c, style = Stroke(2.5f * d))
            }
            if (standing == ClaimStanding.PROPOSED) {
                // Hollow: a suggestion nothing rests on yet.
                drawPath(nodePath(shape, c, r), kindColor.copy(alpha = alpha * 0.16f), style = Fill)
                drawPath(nodePath(shape, c, r), kindColor.copy(alpha = alpha), style = Stroke(1.75f * d, pathEffect = outlineEffect(Outline.DASHED, d)))
            } else {
                drawPath(nodePath(shape, c, r), kindColor.copy(alpha = alpha), style = Fill)
            }
            if (standing != null && look.icons) {
                drawClaimStanding(standing, shape, c, r, colors, kindColor, d, small, alpha)
            }
            if (look.icons) {
                drawIcon(icons.forNode(node), c, r * 1.15f, if (standing == ClaimStanding.PROPOSED) kindColor else colors.onNode, alpha)
            }
            if (standing != null && look.badges) {
                drawStandingBadge(standing, c, r, colors, icons, 9.dp.toPx(), alpha)
            }
            if (look.badges) {
                hidden[node.id]?.let { n ->
                    val bc = Offset(c.x + r * 0.85f, c.y + r * 0.85f)
                    drawCircle(surface, 11.dp.toPx(), bc)
                    drawCircle(primary, 10.dp.toPx(), bc)
                    val t = measurer.measure("+$n", badgeStyle, maxLines = 1)
                    drawText(t, color = onPrimary, topLeft = Offset(bc.x - t.size.width / 2f, bc.y - t.size.height / 2f))
                }
            }
        }

        // Each organization's name over its own part of the picture.
        for (space in spaces) {
            val own = nodes.filter { it.spaceId == space.id }.mapNotNull { n -> at(n.id)?.let { it to rad(n.id) } }
            if (own.isEmpty()) continue
            val t = measurer.measure(space.label, labelStyle.copy(fontSize = 14.sp), maxLines = 1)
            val x = (own.minOf { it.first.x } + own.maxOf { it.first.x }) / 2
            val y = own.minOf { it.first.y - it.second } - t.size.height - 12.dp.toPx()
            drawText(t, color = ink, topLeft = Offset(x - t.size.width / 2f, y))
        }

        // Labels: the focus, then what is next to it, then the busiest; none on top of another.
        // Zoomed out only the most connected get one; zoom in and the rest appear.
        val candidates = ArrayList<LabelCandidate>()
        val texts = HashMap<String, androidx.compose.ui.text.TextLayoutResult>()
        for (node in nodes) {
            if (around != null && node.id !in around) continue
            val imp = importance[node.id] ?: 0f
            if (around == null && imp < look.labelImportance) continue
            val c = at(node.id) ?: continue
            if (c.x < -50 || c.y < -50 || c.x > size.width + 50 || c.y > size.height + 50) continue
            val r = rad(node.id)
            val priority = when {
                node.id == selected -> 1000f
                around != null -> 500f + 100f * imp
                else -> 100f * imp + (if (node.kind == "entity") 10f else 0f)
            }
            val t = measurer.measure(truncateLabel(node.label, if (node.id == selected) 40 else 24), labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            texts[node.id] = t
            candidates += LabelCandidate(node.id, c.x, c.y + r + 4.dp.toPx(), t.size.width + 8.dp.toPx(), t.size.height.toFloat(), priority)
        }
        val obstacles = nodes.mapNotNull { n -> at(n.id)?.takeIf(::onScreen)?.let { floatArrayOf(it.x, it.y, rad(n.id) + 2.dp.toPx()) } }
        val shown = pickLabels(candidates, obstacles, limit = if (around != null) maxOf(look.labels, 40) else look.labels)
        for (cand in candidates) {
            if (cand.id !in shown) continue
            val t = texts[cand.id] ?: continue
            val lit = around == null || cand.id in around
            drawRoundRect(
                surface.copy(alpha = 0.85f),
                Offset(cand.x - cand.width / 2, cand.y - 1.dp.toPx()),
                androidx.compose.ui.geometry.Size(cand.width, cand.height + 2.dp.toPx()),
                androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
            )
            drawText(t, color = if (lit) ink else muted, topLeft = Offset(cand.x - t.size.width / 2f, cand.y))
        }
    }
}

/** Zoom in, zoom out and fit: the pinch for anyone who cannot or would rather not. */
@Composable
private fun ZoomControls(onZoomIn: () -> Unit, onZoomOut: () -> Unit, onFit: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
        modifier = modifier,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onZoomIn) {
                Icon(painterResource(R.drawable.ic_lucide_zoom_in), contentDescription = "Zoom in")
            }
            IconButton(onClick = onZoomOut) {
                Icon(painterResource(R.drawable.ic_lucide_zoom_out), contentDescription = "Zoom out")
            }
            HorizontalDivider(modifier = Modifier.size(width = 28.dp, height = 1.dp))
            IconButton(onClick = onFit) {
                Icon(painterResource(R.drawable.ic_lucide_maximize), contentDescription = "Fit graph to screen")
            }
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
                        SpaceTag(node.spaceId)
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
                            color = when (it.standing) {
                                ClaimStanding.CONTESTED -> colors.danger
                                ClaimStanding.IN_DOUBT -> colors.doubt
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontWeight = if (it.warning) FontWeight.Bold else null,
                        )
                    }
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close details") }
            }
            Text(node.label, style = MaterialTheme.typography.titleMedium)
            SpaceTag(node.spaceId)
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
                LegendNode("Company or group", NodeShape.CIRCLE, colors.entity, icons.organization, null, false)
                LegendNode("Project", NodeShape.CIRCLE, colors.entity, icons.project, null, false)
                LegendNode("Place", NodeShape.CIRCLE, colors.entity, icons.place, null, false)
                LegendNode("Claim", NodeShape.ROUNDED_SQUARE, colors.claim, icons.claim, null, false)
                LegendNode("Note", NodeShape.HEXAGON, colors.evidence, icons.evidence, null, false)
                LegendNode("Mission", NodeShape.DIAMOND, colors.mission, icons.mission, null, false)
            }
            SectionLabel("Outline and badge: where a claim stands")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ClaimStanding.entries.forEach { standing ->
                    StandingLegend(standing)
                }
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

/** One claim standing in the legend, drawn exactly as on the map. */
@Composable
private fun StandingLegend(standing: ClaimStanding) {
    val colors = graphColors
    val icons = rememberGraphIcons()
    val d = LocalDensity.current.density
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(44.dp)) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = 11.dp.toPx()
            val shape = NodeShape.ROUNDED_SQUARE
            val a = if (standing == ClaimStanding.WITHDRAWN) 0.45f else 1f
            if (standing == ClaimStanding.PROPOSED) {
                drawPath(nodePath(shape, c, r), colors.claim.copy(alpha = 0.16f))
                drawPath(nodePath(shape, c, r), colors.claim, style = Stroke(1.75f * d, pathEffect = outlineEffect(Outline.DASHED, d)))
            } else {
                drawPath(nodePath(shape, c, r), colors.claim.copy(alpha = a))
            }
            drawClaimStanding(standing, shape, c, r, colors, colors.claim, d)
            drawIcon(icons.claim, c, r * 1.15f, if (standing == ClaimStanding.PROPOSED) colors.claim else colors.onNode, a)
            drawStandingBadge(standing, c, r, colors, icons, 7.dp.toPx())
        }
        Text(standing.label, style = MaterialTheme.typography.bodySmall)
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
