@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package org.positronicbrain.robbie.phone.ui

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch
import org.positronicbrain.robbie.core.AttentionItem
import org.positronicbrain.robbie.core.AttentionKind
import org.positronicbrain.robbie.core.AudioEvidence
import org.positronicbrain.robbie.core.MissionListItem
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.core.NoteCache
import org.positronicbrain.robbie.core.Space
import org.positronicbrain.robbie.core.Stray
import org.positronicbrain.robbie.core.inView
import org.positronicbrain.robbie.core.isUnresolvedOwner
import org.positronicbrain.robbie.core.WatchHandoff
import org.positronicbrain.robbie.core.NoteStage
import org.positronicbrain.robbie.core.Outline
import org.positronicbrain.robbie.core.OutboxNote
import org.positronicbrain.robbie.core.PendingCommand
import org.positronicbrain.robbie.core.attentionLabel
import org.positronicbrain.robbie.core.homeHeadline
import org.positronicbrain.robbie.core.homeSummary
import org.positronicbrain.robbie.core.missionStateName
import org.positronicbrain.robbie.core.noteStage
import org.positronicbrain.robbie.phone.R
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import org.positronicbrain.robbie.core.NoteListItem
import org.positronicbrain.robbie.core.NOTE_KIND_TEXT

internal val SPINE_WIDTH = 56.dp
internal val SPINE_NODE_Y = 30.dp

@Composable
internal fun DayMarker(day: String, first: Boolean) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 16.dp, end = 20.dp),
    ) {
        Canvas(Modifier.width(SPINE_WIDTH).fillMaxHeight().clearAndSetSemantics { }) {
            val x = size.width / 2
            val d = density
            if (!first) drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2f * d)
            drawLine(line, Offset(x, size.height / 2), Offset(x, size.height), strokeWidth = 2f * d)
            drawCircle(line, radius = 4f * d, center = Offset(x, size.height / 2))
        }
        Text(
            day,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 10.dp).semantics { heading() },
        )
    }
}

@Composable
private fun stageColor(stage: NoteStage): Color {
    val g = graphColors
    return when (stage) {
        NoteStage.READY -> g.evidence
        NoteStage.TRANSCRIBING -> g.claim
        NoteStage.WAITING -> MaterialTheme.colorScheme.onSurfaceVariant
        NoteStage.FAILED -> g.danger
    }
}

/**
 * One note on the spine: the map's evidence hexagon, with a microphone or a page for how it was
 * made. The outline says where it is: dotted while it waits, dashed while it is transcribed,
 * solid once it can be read. A ring in Memory Gold marks a transcript a person corrected.
 */
@Composable
internal fun NoteRow(
    note: NoteListItem,
    last: Boolean,
    onClick: (() -> Unit)?,
    preview: Boolean = false,
    /** Said in place of the transcription state, for what is still on this phone. */
    status: String? = null,
) {
    val written = note.kind == NOTE_KIND_TEXT
    val stage = if (status != null) NoteStage.WAITING else if (written) {
        if (note.ingestState == "failed") NoteStage.FAILED else NoteStage.READY
    } else {
        noteStage(note.ingestState)
    }
    val color = stageColor(stage)
    val line = MaterialTheme.colorScheme.outlineVariant
    val gold = humanAuthorityColor
    val corrected = note.transcriptEditedAt != null
    val icon = painterResource(
        when {
            stage == NoteStage.FAILED -> R.drawable.ic_lucide_file_x
            written -> R.drawable.ic_lucide_file_text
            else -> R.drawable.ic_lucide_mic
        },
    )
    val outline = when (stage) {
        NoteStage.WAITING -> Outline.DOTTED
        NoteStage.TRANSCRIBING -> Outline.DASHED
        else -> Outline.SOLID
    }
    val onNode = graphColors.onNode
    val kind = if (written) "Written note" else "Voice note"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClickLabel = "Open note", role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) { stateDescription = kind }
            .padding(start = 16.dp, end = 20.dp),
    ) {
        Canvas(Modifier.width(SPINE_WIDTH).fillMaxHeight().clearAndSetSemantics { }) {
            val d = density
            val x = size.width / 2
            val y = SPINE_NODE_Y.toPx()
            val r = 15f * d
            drawLine(line, Offset(x, 0f), Offset(x, y), strokeWidth = 2f * d)
            if (!last) drawLine(line, Offset(x, y), Offset(x, size.height), strokeWidth = 2f * d)
            val c = Offset(x, y)
            val solid = stage == NoteStage.READY || stage == NoteStage.FAILED
            // Background disc so the spine does not show through a hollow node.
            drawPath(nodePath(NodeShape.HEXAGON, c, r), if (solid) color else Color.Transparent)
            if (!solid) {
                drawPath(nodePath(NodeShape.HEXAGON, c, r), color.copy(alpha = 0.12f))
            }
            drawPath(
                nodePath(NodeShape.HEXAGON, c, r),
                color,
                style = Stroke(1.8f * d, pathEffect = outlineEffect(outline, d), cap = StrokeCap.Round),
            )
            drawIcon(icon, c, r * 1.05f, if (solid) onNode else color)
            if (corrected) {
                drawRing(NodeShape.HEXAGON, c, r, 4f * d, gold, 2f * d, null)
            }
        }
        Column(
            Modifier.weight(1f).padding(top = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                NoteTitle(note.title, note.titleIsAuto, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(
                    timeLabel(note.capturedAt),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (preview) {
                note.preview?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!written) {
                    Text(
                        formatDuration(note.durationMs ?: 0),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // The solid hexagon already says it can be read; words are for what is news.
                val news = status ?: stateLabel(note.ingestState).takeIf { stage != NoteStage.READY }
                news?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (stage == NoteStage.WAITING) MaterialTheme.colorScheme.onSurfaceVariant else color,
                    )
                }
                if (corrected) Pill("Corrected", gold)
                if (note.claims.proposed > 0) Pill("${note.claims.proposed} to review", graphColors.claim)
                if (note.claims.inDoubt > 0) Pill("${note.claims.inDoubt} in doubt", graphColors.doubt)
            }
            SpaceTag(note.spaceId)
        }
    }
}
