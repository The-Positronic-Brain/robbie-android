@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.positronicbrain.robbie.core.MissionStates
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.core.Outline
import org.positronicbrain.robbie.phone.R

/*
 * The shared vocabulary of every screen: a kind is a shape, an icon and a colour (DESIGN.md), a
 * state is an outline or a badge, and a screen opens with a bold title. Kept in one file so the
 * home, the missions, review, search and the map all draw the same things the same way.
 */

/**
 * A node as the map draws it: a tinted silhouette, an outline in the state's stroke, and the
 * kind's icon. Decorative: every row that uses it says the same thing in words.
 */
@Composable
fun NodeGlyph(
    shape: NodeShape,
    outline: Outline,
    color: Color,
    icon: Painter,
    modifier: Modifier,
    filled: Boolean = false,
    onFilled: Color = graphColors.onNode,
    faded: Boolean = false,
    struck: Boolean = false,
) {
    Canvas(modifier.clearAndSetSemantics { }) {
        val c = center
        val r = size.minDimension * 0.40f
        val d = density
        val a = if (faded) 0.45f else 1f
        drawPath(nodePath(shape, c, r), color.copy(alpha = if (filled) a else 0.14f * a))
        drawPath(
            nodePath(shape, c, r),
            color.copy(alpha = a),
            style = Stroke(1.6f * d, pathEffect = outlineEffect(outline, d), cap = StrokeCap.Round),
        )
        drawIcon(icon, c, r * 1.0f, if (filled) onFilled else color, a)
        if (struck) {
            drawLine(
                color,
                Offset(c.x - r * 1.05f, c.y + r * 0.55f),
                Offset(c.x + r * 1.05f, c.y - r * 0.55f),
                strokeWidth = 2f * d,
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * A mission as every client draws it: the amber diamond with a flag. The state is the outline
 * and the icon: a draft is hollow and dashed, active is solid, blocked wears a pause, in review a
 * ring in the action colour, done a check, abandoned is faded and struck through.
 */
@Composable
fun MissionGlyph(state: String, modifier: Modifier) {
    val g = graphColors
    val icon = painterResource(
        when (state) {
            MissionStates.BLOCKED -> R.drawable.ic_lucide_circle_pause
            MissionStates.DONE -> R.drawable.ic_lucide_circle_check
            else -> R.drawable.ic_lucide_flag
        },
    )
    val ring = MaterialTheme.colorScheme.primary
    val doubt = g.doubt
    Canvas(modifier.clearAndSetSemantics { }) {
        val c = center
        val r = size.minDimension * 0.34f
        val d = density
        val shape = NodeShape.DIAMOND
        when (state) {
            MissionStates.DRAFT -> {
                drawPath(nodePath(shape, c, r), g.mission.copy(alpha = 0.14f))
                drawPath(nodePath(shape, c, r), g.mission, style = Stroke(1.6f * d, pathEffect = outlineEffect(Outline.DASHED, d)))
                drawIcon(icon, c, r * 0.95f, g.mission)
            }
            MissionStates.ABANDONED -> {
                drawPath(nodePath(shape, c, r), g.mission.copy(alpha = 0.35f))
                drawIcon(icon, c, r * 0.95f, g.onNode, 0.6f)
                drawLine(g.mission, Offset(c.x - r * 1.1f, c.y + r * 0.6f), Offset(c.x + r * 1.1f, c.y - r * 0.6f), 2f * d, cap = StrokeCap.Round)
            }
            else -> {
                if (state == MissionStates.REVIEW) drawRing(shape, c, r, 3.5f * d, ring, 2f * d, null)
                if (state == MissionStates.BLOCKED) drawRing(shape, c, r, 3.5f * d, doubt, 2f * d, null)
                drawPath(nodePath(shape, c, r), g.mission.copy(alpha = if (state == MissionStates.DONE) 0.75f else 1f))
                drawIcon(icon, c, r * 0.95f, g.onNode)
            }
        }
    }
}

/**
 * The top of every inner screen: back, a bold title that collapses as the list scrolls, and up
 * to two actions. The same weight as the home's section titles, so a screen opened from the home
 * reads as part of it rather than a settings page.
 */
@Composable
fun RobbieTopBar(
    title: String,
    onBack: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val heading: @Composable () -> Unit = {
        Text(
            title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
            ),
        )
    }
    val colors = TopAppBarDefaults.largeTopAppBarColors(
        containerColor = MaterialTheme.colorScheme.background,
        scrolledContainerColor = MaterialTheme.colorScheme.background,
    )
    // The tall bar would take all the room a field needs above the keyboard.
    if (isCramped()) {
        TopAppBar(heading, navigationIcon = { BackButton(onBack) }, actions = actions, colors = colors, scrollBehavior = scrollBehavior)
    } else {
        LargeTopAppBar(heading, navigationIcon = { BackButton(onBack) }, actions = actions, colors = colors, scrollBehavior = scrollBehavior)
    }
}

/** A bold heading inside a list, with an optional count beside it. */
@Composable
fun ListHeading(text: String, trailing: String? = null, color: Color? = null) {
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = color ?: MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                trailing,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A designed empty, offline or failed state: the kind's glyph, a sentence, what to do, and the
 * one action that helps when there is one. Never a blank screen, never a zero for something
 * that could not be read.
 */
@Composable
fun KindEmptyState(
    shape: NodeShape,
    color: Color,
    icon: Int,
    title: String,
    detail: String,
    outline: Outline = Outline.DOTTED,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
    ) {
        NodeGlyph(shape, outline, color, painterResource(icon), Modifier.size(72.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null && onAction != null) {
            Button(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(action) }
        }
    }
}

/** A failure, in the server's own words, in a tinted box. */
@Composable
fun ErrorBanner(text: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(12.dp),
        )
    }
}

/** A small outlined label: "Corrected", "2 voices", "Due Friday". */
@Composable
fun Pill(label: String, color: Color? = null) {
    val c = color ?: MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = c,
        maxLines = 1,
        modifier = Modifier
            .border(1.dp, c.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/**
 * A note's title: a person's own in full weight; one the system derived (`title_is_auto`) in
 * italics and the secondary colour, so it reads as a suggestion and not as something said.
 */
@Composable
fun NoteTitle(
    title: String?,
    auto: Boolean,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleMedium,
    maxLines: Int = 2,
) {
    Text(
        title ?: "Untitled note",
        style = if (auto || title == null) {
            style.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, fontWeight = FontWeight.Normal)
        } else {
            style
        },
        color = if (auto || title == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** A claim with its standing, exactly as the map draws it (DESIGN.md, "Standing of a claim"). */
@Composable
fun ClaimGlyph(standing: org.positronicbrain.robbie.core.ClaimStanding, modifier: Modifier) {
    val g = graphColors
    val icons = rememberGraphIcons()
    Canvas(modifier.clearAndSetSemantics { }) {
        val c = center
        val r = size.minDimension * 0.28f
        val d = density
        val shape = NodeShape.ROUNDED_SQUARE
        val proposed = standing == org.positronicbrain.robbie.core.ClaimStanding.PROPOSED
        val faded = standing == org.positronicbrain.robbie.core.ClaimStanding.WITHDRAWN
        if (proposed) {
            drawPath(nodePath(shape, c, r), g.claim.copy(alpha = 0.14f))
            drawPath(nodePath(shape, c, r), g.claim, style = Stroke(1.75f * d, pathEffect = outlineEffect(Outline.DASHED, d)))
        } else {
            drawPath(nodePath(shape, c, r), g.claim.copy(alpha = if (faded) 0.45f else 1f))
        }
        drawClaimStanding(standing, shape, c, r, g, g.claim, d)
        drawIcon(icons.claim, c, r * 1.1f, if (proposed) g.claim else g.onNode, if (faded) 0.6f else 1f)
        drawStandingBadge(standing, c, r, g, icons, r * 0.55f)
    }
}

/** The title style of a compact top bar, for screens that need the height (the map, an editor). */
@Composable
fun barTitleStyle(): androidx.compose.ui.text.TextStyle =
    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)

@Composable
fun barColors(): androidx.compose.material3.TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.background,
    scrolledContainerColor = MaterialTheme.colorScheme.background,
)
