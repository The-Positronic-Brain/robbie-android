package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.positronicbrain.robbie.core.Dash
import org.positronicbrain.robbie.core.EdgeStyle
import org.positronicbrain.robbie.core.GraphNode
import org.positronicbrain.robbie.core.LineEnd
import org.positronicbrain.robbie.core.ClaimStanding
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.core.Outline
import org.positronicbrain.robbie.core.Space
import org.positronicbrain.robbie.core.colourIndex
import org.positronicbrain.robbie.phone.R

/**
 * The colours of what is stored, from the shared design language (org profile DESIGN.md), so
 * the phone, the watch and the web read alike. Hue says kind only as a second cue: every kind
 * also has its own shape and icon, and every state its own outline or badge.
 *
 *   Claim    rounded square  quote      #0072B2 / #3D9BE0
 *   Note     hexagon         file-text  #2F7A2F / #4FB35A
 *   Mission  diamond         flag       #B8860B / #C99412
 *   Entity   circle          user, …    #C06A99 / #D474A8
 *
 * The palette passes the 3:1 contrast check on white and on `#070E20`. [doubt] is the in-doubt
 * ring (#C2410C / #FB923C), [danger] the contested ring and the lines that count against.
 * Memory Gold is not here: it means "a person confirmed this", see `humanAuthorityColor`.
 */
@Immutable
class GraphColors(
    val claim: Color,
    val evidence: Color,
    val entity: Color,
    val mission: Color,
    val onNode: Color,
    val danger: Color,
    /** In doubt: the orange ring with `triangle-alert`. */
    val doubt: Color,
    /** Kept for warnings that are not a claim's standing (a blocked mission, say). */
    val warning: Color,
    /** Text in a kind's colour on the app's surfaces: the darker shade, for 4.5:1. */
    val missionText: Color,
) {
    fun kind(kind: String): Color = when (kind) {
        "claim" -> claim
        "evidence" -> evidence
        "entity" -> entity
        "mission" -> mission
        else -> mission
    }
}

private val LightGraph = GraphColors(
    claim = Color(0xFF0072B2),
    evidence = Color(0xFF2F7A2F),
    entity = Color(0xFFC06A99),
    mission = Color(0xFFB8860B),
    onNode = Color.White,
    danger = Color(0xFFC62828),
    doubt = Color(0xFFC2410C),
    warning = Color(0xFFC2410C),
    missionText = Color(0xFF8A6508),
)

private val DarkGraph = GraphColors(
    claim = Color(0xFF3D9BE0),
    evidence = Color(0xFF4FB35A),
    entity = Color(0xFFD474A8),
    mission = Color(0xFFC99412),
    onNode = Color(0xFF070E20),
    danger = Color(0xFFFF7B80),
    doubt = Color(0xFFFB923C),
    warning = Color(0xFFFB923C),
    missionText = Color(0xFFE0B040),
)

val graphColors: GraphColors
    @Composable get() = if (isSystemInDarkTheme()) DarkGraph else LightGraph

/**
 * One colour per organization, light then dark, picked by
 * [org.positronicbrain.robbie.core.colourIndex]; the same list as the web app's. Never the only
 * cue: the name is always written too.
 */
private val ORG_PALETTE = listOf(
    Color(0xFF6A4CE2) to Color(0xFF9887EF), // violet
    Color(0xFFA23B72) to Color(0xFFD55181), // raspberry
    Color(0xFF7A6A12) to Color(0xFFA3A32A), // olive
    Color(0xFF0F9D9A) to Color(0xFF00A3B5), // teal
    Color(0xFF7B1FA2) to Color(0xFFAB47BC), // purple
    Color(0xFF558B2F) to Color(0xFF008300), // green
)

/** Personal has no organization colour. */
private val PERSONAL_COLOUR = Color(0xFF53627A) to Color(0xFFA9B4C7)

/** The colour a space is drawn in, for the theme in use. */
@Composable
fun spaceColors(spaces: List<Space>): (String) -> Color {
    val dark = isSystemInDarkTheme()
    return { id ->
        val pair = spaces.colourIndex(id, ORG_PALETTE.size)?.let { ORG_PALETTE[it] } ?: PERSONAL_COLOUR
        if (dark) pair.second else pair.first
    }
}

/** The icons a node can wear: Lucide vectors for kinds and for the standing badges. */
@Immutable
class GraphIcons(
    val user: Painter,
    val organization: Painter,
    val project: Painter,
    val place: Painter,
    val claim: Painter,
    val evidence: Painter,
    val mission: Painter,
    val unknown: Painter,
    val warning: Painter,
    val reread: Painter,
    val swords: Painter,
    val tag: Painter,
) {
    fun forNode(node: GraphNode): Painter = when (node.kind) {
        "claim" -> claim
        "evidence" -> evidence
        "mission" -> mission
        "entity" -> when (node.detail) {
            "person" -> user
            "organization" -> organization
            "project" -> project
            "place" -> place
            "topic", "tag", "concept" -> tag
            else -> unknown
        }
        else -> unknown
    }

    fun forKind(kind: String): Painter = when (kind) {
        "claim" -> claim
        "evidence" -> evidence
        "mission" -> mission
        "entity" -> user
        else -> unknown
    }
}

@Composable
fun rememberGraphIcons(): GraphIcons = GraphIcons(
    user = painterResource(R.drawable.ic_lucide_user),
    organization = painterResource(R.drawable.ic_lucide_building_2),
    project = painterResource(R.drawable.ic_lucide_folder_kanban),
    place = painterResource(R.drawable.ic_lucide_map_pin),
    claim = painterResource(R.drawable.ic_lucide_quote),
    evidence = painterResource(R.drawable.ic_lucide_file_text),
    mission = painterResource(R.drawable.ic_lucide_flag),
    unknown = painterResource(R.drawable.ic_lucide_circle_dot),
    warning = painterResource(R.drawable.ic_lucide_triangle_alert),
    reread = painterResource(R.drawable.ic_lucide_history),
    swords = painterResource(R.drawable.ic_lucide_swords),
    tag = painterResource(R.drawable.ic_lucide_tag),
)

/** The silhouette of a node, centred on [c], with [r] as the radius of the circle that holds it. */
fun nodePath(shape: NodeShape, c: Offset, r: Float): Path = Path().apply {
    when (shape) {
        NodeShape.CIRCLE -> addOval(Rect(c, r))
        NodeShape.ROUNDED_SQUARE -> {
            val h = r * 0.9f
            addRoundRect(RoundRect(Rect(c.x - h, c.y - h, c.x + h, c.y + h), CornerRadius(r * 0.38f)))
        }
        NodeShape.HEXAGON -> polygon(c, r * 1.08f, 6, -PI / 2)
        NodeShape.DIAMOND -> polygon(c, r * 1.22f, 4, -PI / 2)
    }
}

private fun Path.polygon(c: Offset, r: Float, sides: Int, start: Double) {
    for (i in 0 until sides) {
        val a = start + 2 * PI * i / sides
        val x = c.x + r * cos(a).toFloat()
        val y = c.y + r * sin(a).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** An icon of [size] pixels centred on [c], tinted [tint]. */
fun DrawScope.drawIcon(painter: Painter, c: Offset, size: Float, tint: Color, alpha: Float = 1f) {
    translate(c.x - size / 2, c.y - size / 2) {
        with(painter) { draw(Size(size, size), alpha = alpha, colorFilter = ColorFilter.tint(tint)) }
    }
}

/** The stroke pattern of an outline, in pixels per dp [d]. */
fun outlineEffect(outline: Outline, d: Float): PathEffect? = when (outline) {
    Outline.SOLID -> null
    Outline.DASHED -> PathEffect.dashPathEffect(floatArrayOf(6f * d, 4f * d))
    Outline.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(1.5f * d, 4f * d))
}

fun dashEffect(dash: Dash, d: Float): PathEffect? = when (dash) {
    Dash.SOLID -> null
    Dash.DASHED -> PathEffect.dashPathEffect(floatArrayOf(10f * d, 6f * d))
    Dash.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(1.5f * d, 5f * d))
    Dash.LONG_DASH -> PathEffect.dashPathEffect(floatArrayOf(18f * d, 7f * d))
    Dash.DASH_DOT -> PathEffect.dashPathEffect(floatArrayOf(10f * d, 4f * d, 1.5f * d, 4f * d))
}

/**
 * A line from [a] to [b] trimmed back by [ra] and [rb] so it ends at the nodes' edges, in the
 * kind's dash pattern, with the kind's end mark (filled arrow, open arrow, bar or dot) when
 * [arrows] is on. [d] is pixels per dp.
 */
fun DrawScope.drawGraphEdge(
    a: Offset,
    b: Offset,
    ra: Float,
    rb: Float,
    style: EdgeStyle,
    color: Color,
    d: Float,
    widthScale: Float = 1f,
    arrows: Boolean = true,
) {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val len = sqrt(dx * dx + dy * dy)
    if (len < ra + rb + 2f) return
    val ux = dx / len
    val uy = dy / len
    val width = style.widthDp * d * widthScale
    val head = (6f + style.widthDp * 1.6f) * d * (if (widthScale > 1f) 1.2f else 1f)
    val start = Offset(a.x + ux * ra, a.y + uy * ra)
    val end = Offset(b.x - ux * rb, b.y - uy * rb)
    val endMark = if (arrows) style.end else LineEnd.NONE
    // The line stops at the base of a filled arrowhead so a dashed stroke does not poke through.
    val lineEnd = if (endMark == LineEnd.ARROW) Offset(end.x - ux * head * 0.7f, end.y - uy * head * 0.7f) else end
    drawLine(color, start, lineEnd, strokeWidth = width, cap = StrokeCap.Round, pathEffect = dashEffect(style.dash, d))
    val angle = atan2(uy, ux)
    when (endMark) {
        LineEnd.ARROW -> drawArrowHead(end, angle, head, color, filled = true, width = width)
        LineEnd.OPEN_ARROW -> drawArrowHead(end, angle, head, color, filled = false, width = maxOf(width, 1.5f * d))
        LineEnd.BAR -> {
            val half = head * 0.6f
            val px = -uy * half
            val py = ux * half
            drawLine(color, Offset(end.x - px, end.y - py), Offset(end.x + px, end.y + py), strokeWidth = width, cap = StrokeCap.Round)
        }
        LineEnd.DOT -> drawCircle(color, radius = maxOf(width * 1.6f, 3f * d), center = end)
        LineEnd.NONE -> Unit
    }
}

private fun DrawScope.drawArrowHead(tip: Offset, angle: Float, size: Float, color: Color, filled: Boolean, width: Float) {
    val spread = 0.45f
    val p = Path().apply {
        moveTo(tip.x - size * cos(angle - spread), tip.y - size * sin(angle - spread))
        lineTo(tip.x, tip.y)
        lineTo(tip.x - size * cos(angle + spread), tip.y - size * sin(angle + spread))
        if (filled) close()
    }
    if (filled) drawPath(p, color) else drawPath(p, color, style = Stroke(width, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

/** An outline ring around a node's silhouette, [gap] pixels outside it. */
fun DrawScope.drawRing(shape: NodeShape, c: Offset, r: Float, gap: Float, color: Color, width: Float, effect: PathEffect?) {
    drawPath(nodePath(shape, c, r + gap), color, style = Stroke(width, pathEffect = effect, cap = StrokeCap.Round))
}

/**
 * A claim's standing drawn around its silhouette, as every client draws it (DESIGN.md): nothing
 * for held, a dashed outline for proposed, an orange ring for in doubt, a double red ring for
 * contested. Withdrawn is drawn by the caller (faded fill) and struck through here. The badge
 * (`triangle-alert`, `swords`) is [drawStandingBadge], drawn only when there is room for it.
 */
fun DrawScope.drawClaimStanding(
    standing: ClaimStanding,
    shape: NodeShape,
    c: Offset,
    r: Float,
    colors: GraphColors,
    kindColor: Color,
    d: Float,
    scale: Float = 1f,
    alpha: Float = 1f,
) {
    when (standing) {
        ClaimStanding.HELD -> Unit
        ClaimStanding.PROPOSED ->
            drawRing(shape, c, r, 3f * scale * d, kindColor.copy(alpha = alpha), 1.75f * d, outlineEffect(Outline.DASHED, d))
        ClaimStanding.IN_DOUBT ->
            drawRing(shape, c, r, 4f * scale * d, colors.doubt.copy(alpha = alpha), 3f * scale * d, null)
        ClaimStanding.CONTESTED -> {
            drawRing(shape, c, r, 3.5f * scale * d, colors.danger.copy(alpha = alpha), 2f * scale * d, null)
            drawRing(shape, c, r, 7.5f * scale * d, colors.danger.copy(alpha = alpha), 2f * scale * d, null)
        }
        ClaimStanding.WITHDRAWN ->
            drawLine(
                kindColor.copy(alpha = alpha),
                Offset(c.x - r * 1.1f, c.y + r * 0.6f),
                Offset(c.x + r * 1.1f, c.y - r * 0.6f),
                strokeWidth = 2f * d,
                cap = StrokeCap.Round,
            )
    }
}

/** The badge of a standing, top right of the node: `triangle-alert` in doubt, `swords` contested. */
fun DrawScope.drawStandingBadge(
    standing: ClaimStanding,
    c: Offset,
    r: Float,
    colors: GraphColors,
    icons: GraphIcons,
    badgeRadius: Float,
    alpha: Float = 1f,
) {
    val (fill, icon) = when (standing) {
        ClaimStanding.IN_DOUBT -> colors.doubt to icons.warning
        ClaimStanding.CONTESTED -> colors.danger to icons.swords
        else -> return
    }
    val bc = Offset(c.x + r * 0.85f, c.y - r * 0.85f)
    drawCircle(fill.copy(alpha = alpha), badgeRadius, bc)
    drawIcon(icon, bc, badgeRadius * 1.25f, Color.White, alpha)
}
