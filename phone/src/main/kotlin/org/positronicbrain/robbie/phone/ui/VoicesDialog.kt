package org.positronicbrain.robbie.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.positronicbrain.robbie.core.MAX_VOICE_NAME
import org.positronicbrain.robbie.core.TranscriptSegment
import org.positronicbrain.robbie.core.isUnnamedVoice
import org.positronicbrain.robbie.core.namingPatches
import org.positronicbrain.robbie.core.voiceLabel
import org.positronicbrain.robbie.core.voicesOf
import org.positronicbrain.robbie.phone.audio.NotePlayer

/** One field per voice of a note, each with enough of what it said to know who it is. */
@Composable
fun VoicesDialog(
    naming: VoiceNaming,
    transcript: List<TranscriptSegment>,
    playback: NotePlayer.Playback,
    onPlay: (Int) -> Unit,
    onPause: () -> Unit,
    onSave: (Map<String, String>) -> Unit,
    onCancel: () -> Unit,
) {
    val voices = remember(transcript) { voicesOf(transcript) }
    // Only what was typed; a field nobody touched follows the transcript.
    var typed by rememberSaveable(naming.evidenceId) { mutableStateOf(HashMap<String, String>()) }
    val changed = namingPatches(transcript, typed).isNotEmpty()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val fields = LocalFocusManager.current

    LaunchedEffect(Unit) {
        if (naming.focus == null) return@LaunchedEffect
        // The dialog's window has to be there before it can take the keyboard.
        withFrameNanos { }
        focus.requestFocus()
        keyboard?.show()
    }

    // The line being played from here, so it stops where it ends.
    var sample by remember { mutableStateOf<TranscriptSegment?>(null) }
    LaunchedEffect(playback.positionMs, playback.playing) {
        val line = sample ?: return@LaunchedEffect
        val end = line.endMs
        if (!playback.playing) {
            sample = null
        } else if (end != null && playback.positionMs >= end) {
            sample = null
            onPause()
        }
    }
    val playingSample by rememberUpdatedState(sample != null && playback.playing)
    val pause by rememberUpdatedState(onPause)
    DisposableEffect(Unit) { onDispose { if (playingSample) pause() } }

    fun save() {
        if (changed && !naming.busy) onSave(typed)
    }

    // A tall dialog's buttons end up under the keyboard unless it makes room for it itself.
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.safeDrawingPadding().padding(vertical = 8.dp),
        properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text("Name the voices") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                naming.error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                voices.forEachIndexed { index, voice ->
                    val label = voiceLabel(voice.label)
                    val line = voice.longest
                    val value = typed[voice.label] ?: voice.label.takeUnless(::isUnnamedVoice).orEmpty()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "“${line.content.trim()}”",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val start = line.startMs
                            if (start != null && playback.durationMs > 0) {
                                val playing = sample?.id == line.id && playback.playing
                                IconButton(
                                    onClick = {
                                        if (playing) {
                                            sample = null
                                            onPause()
                                        } else {
                                            sample = line
                                            onPlay(start)
                                        }
                                    },
                                    modifier = Modifier.semantics {
                                        contentDescription = if (playing) "Pause $label" else "Play $label"
                                    },
                                ) {
                                    if (playing) PauseGlyph(MaterialTheme.colorScheme.onSurface) else Icon(Icons.Filled.PlayArrow, null)
                                }
                            }
                        }
                        val last = index == voices.lastIndex
                        OutlinedTextField(
                            value = value,
                            onValueChange = {
                                if (it.length <= MAX_VOICE_NAME) typed = HashMap(typed).apply { put(voice.label, it) }
                            },
                            placeholder = { Text("Name") },
                            singleLine = true,
                            enabled = !naming.busy,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = if (last) ImeAction.Done else ImeAction.Next,
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = { fields.moveFocus(FocusDirection.Down) },
                                onDone = { save() },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (voice.label == naming.focus) Modifier.focusRequester(focus) else Modifier)
                                // Empty, the field would say only "Name": say whose.
                                .then(if (value.isEmpty()) Modifier.semantics { contentDescription = "Name for $label" } else Modifier),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = ::save, enabled = changed && !naming.busy) {
                Text(if (naming.busy) "Saving…" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !naming.busy) { Text("Cancel") } },
    )
}
