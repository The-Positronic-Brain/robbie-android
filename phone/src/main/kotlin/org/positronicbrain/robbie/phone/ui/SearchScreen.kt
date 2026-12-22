@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.positronicbrain.robbie.phone.ui

import org.positronicbrain.robbie.core.snippetParts
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import org.positronicbrain.robbie.core.NodeShape
import org.positronicbrain.robbie.core.Outline
import org.positronicbrain.robbie.phone.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.SearchHit

/**
 * Search what has been captured (§12.1), from the phone.
 *
 * Every result shows the passage that matched, quoted from the note, because a title alone
 * does not say why something came up. A voice note recorded on this phone opens; anything else
 * (a typed note, an imported file) shows its passages here and opens on a computer.
 */
@Composable
fun SearchScreen(
    query: String,
    hits: List<SearchHit>,
    degraded: List<String>,
    searching: Boolean,
    searched: Boolean,
    voiceNoteIds: Set<String>,
    error: String?,
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    onOpenNote: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(query) }
    val g = graphColors

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { RobbieTopBar("Search", onBack) },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).imePadding().fillMaxSize(),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("What are you looking for?") },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_lucide_search), contentDescription = null, modifier = Modifier.size(20.dp))
                },
                trailingIcon = {
                    if (text.isNotEmpty()) {
                        IconButton(onClick = { text = "" }) {
                            Icon(painterResource(R.drawable.ic_lucide_x), contentDescription = "Clear", modifier = Modifier.size(20.dp))
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(text) }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (searching) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            error?.let { ErrorBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            if (degraded.isNotEmpty()) {
                // The server searched less than it was asked to; say so rather than let a thin
                // result read as "not in your notes".
                Text(
                    "Searched by words only: " + degraded.joinToString("; "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            when {
                !searched && !searching && hits.isEmpty() -> KindEmptyState(
                    NodeShape.HEXAGON, g.evidence, R.drawable.ic_lucide_search,
                    title = "Search everything you said",
                    detail = "Words and meaning, across your notes. A note still on its way, or " +
                        "still being transcribed, is not searchable yet.",
                )
                searched && !searching && hits.isEmpty() && error == null -> KindEmptyState(
                    NodeShape.HEXAGON, g.evidence, R.drawable.ic_lucide_file_x,
                    title = "Nothing found",
                    detail = "No note matched \"$query\". Try other words, or fewer of them.",
                )
            }
            if (hits.isNotEmpty()) {
                Text(
                    if (hits.size == 1) "1 note" else "${hits.size} notes",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, top = 12.dp).semantics { heading() },
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(hits, key = { it.evidenceId }) { hit ->
                    HitCard(
                        hit = hit,
                        opens = hit.evidenceId in voiceNoteIds,
                        onOpen = { onOpenNote(hit.evidenceId) },
                    )
                }
            }
        }
    }
}

/** A result: the note's hexagon, its title (quieter when derived), and the passages that matched. */
@Composable
private fun HitCard(hit: SearchHit, opens: Boolean, onOpen: () -> Unit) {
    val g = graphColors
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (opens) Modifier.clickable(onClickLabel = "Open note", role = Role.Button, onClick = onOpen) else Modifier),
    ) {
        Row(Modifier.padding(14.dp)) {
            NodeGlyph(
                NodeShape.HEXAGON,
                Outline.SOLID,
                g.evidence,
                painterResource(if (opens) R.drawable.ic_lucide_audio_lines else R.drawable.ic_lucide_file_text),
                Modifier.size(36.dp),
                filled = true,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NoteTitle(hit.title?.takeIf { it.isNotBlank() }, hit.titleIsAuto, style = MaterialTheme.typography.titleSmall)
                SpaceTag(hit.spaceId)
                hit.citations.take(2).forEach { citation ->
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(
                            Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(g.evidence.copy(alpha = 0.6f)),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            highlighted(citation.snippet.trim()),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    buildList {
                        hit.createdAt?.let { add("${dayLabel(it)} ${timeLabel(it)}".trim()) }
                        add(sourceLabel(hit.sourceType))
                        if (!opens) add("opens on a computer")
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Where a piece of evidence came from, in words. Shared with the graph. */
internal fun sourceLabel(sourceType: String?): String = when (sourceType) {
    "device" -> "from a device"
    "user" -> "written by you"
    "import" -> "imported"
    "connector" -> "from a connector"
    "model" -> "written by a model"
    else -> "source unknown"
}

/** The server's highlights as emphasis; everything else exactly as it was written. */
private fun highlighted(snippet: String) = buildAnnotatedString {
    snippetParts(snippet).forEach { part ->
        if (part.matched) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part.text) }
        } else {
            append(part.text)
        }
    }
}
