package org.positronicbrain.robbie.core

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * The voices of a recording (ADR 0018): how they are shown, named and sent.
 * Display only, except [namingPatches]: what is stored keeps the diarizer's label.
 */

const val MAX_VOICE_NAME = 100

/** What the API takes in one correction. */
const val CORRECTION_BATCH = 500

private val DIARIZER_LABEL = Regex("^speaker_(\\d+)$")
private val LABEL_IN_TEXT = Regex("\\bspeaker_(\\d+)\\b")
private val UNNAMED_IN_TEXT = Regex("\\b(?:speaker_|Voice )(\\d+)\\b")
private val SHOWN_LABEL = Regex("^Voice (\\d+)$")

/** A voice nobody has named yet. */
fun isUnnamedVoice(label: String): Boolean = DIARIZER_LABEL.matches(label)

/** `speaker_1` is "Voice 1"; a name a person typed is shown as it is. */
fun voiceLabel(label: String): String =
    DIARIZER_LABEL.matchEntire(label)?.let { "Voice ${it.groupValues[1]}" } ?: label

/** A claim's words with any `speaker_N` in them shown as "Voice N". */
fun voicesShown(text: String): String = LABEL_IN_TEXT.replace(text) { "Voice ${it.groupValues[1]}" }

/** The graph with its claims worded as they are shown elsewhere. */
fun BeliefGraph.voicesShown(): BeliefGraph =
    copy(nodes = nodes.map { if (it.kind == "claim") it.copy(label = voicesShown(it.label)) else it })

/** The line under a proposal that names a voice nobody has named, or null. */
fun unnamedNotice(statement: String): String? {
    val voices = UNNAMED_IN_TEXT.findAll(statement).map { "Voice ${it.groupValues[1]}" }.distinct().toList()
    return when (voices.size) {
        0 -> null
        1 -> "${voices[0]} has no name yet."
        else -> "${voices.dropLast(1).joinToString(", ")} and ${voices.last()} have no name yet."
    }
}

/** "Voice 2" typed back means the note's `speaker_2`, not a person called that. */
fun typedVoice(typed: String, labels: Collection<String>): String {
    val number = SHOWN_LABEL.matchEntire(typed)?.groupValues?.get(1) ?: return typed
    return "speaker_$number".takeIf { it in labels } ?: typed
}

/** One voice of a note: its lines, and the one a person is likeliest to recognise it by. */
data class Voice(val label: String, val lines: List<TranscriptSegment>) {
    val longest: TranscriptSegment get() = lines.maxBy { it.content.trim().length }
}

/** In order of first appearance. Lines with no label belong to none. */
fun voicesOf(transcript: List<TranscriptSegment>): List<Voice> =
    transcript.filter { !it.speaker.isNullOrBlank() }
        .groupBy { it.speaker.orEmpty() }
        .map { (label, lines) -> Voice(label, lines) }

fun hasUnnamedVoice(transcript: List<TranscriptSegment>): Boolean =
    transcript.any { line -> line.speaker?.let(::isUnnamedVoice) == true }

/**
 * What saving the names sends: every line of each voice whose name changed, without its words,
 * in as many requests as the API needs. [names] is label to typed name; empty leaves a voice be.
 */
fun namingPatches(transcript: List<TranscriptSegment>, names: Map<String, String>): List<List<TranscriptPatch>> {
    val labels = voicesOf(transcript).map { it.label }
    val changed = names.mapNotNull { (label, typed) ->
        val name = typedVoice(typed.trim().take(MAX_VOICE_NAME).trim(), labels)
        if (name.isEmpty() || name == label) null else label to name
    }.toMap()
    return transcript
        .mapNotNull { line -> changed[line.speaker]?.let { TranscriptPatch(id = line.id, speaker = it) } }
        .chunked(CORRECTION_BATCH)
}

/**
 * The transcript with the corrections of it still waiting to be sent, oldest first. Without
 * them a fresh read shows the old words, and saving over those would undo the queued ones.
 */
fun withQueued(
    transcript: List<TranscriptSegment>,
    evidenceId: String,
    commands: List<PendingCommand>,
): List<TranscriptSegment> = commands
    .filter { it.commandType == "transcript.correct" && it.state == PendingCommand.STATE_PENDING }
    .sortedWith(IN_QUEUE_ORDER)
    .fold(transcript) { lines, command ->
        val payload = Json.parseToJsonElement(command.payload).jsonObject
        if (payload["evidence_id"]?.jsonPrimitive?.content != evidenceId) return@fold lines
        val segments = payload["segments"]?.jsonArray ?: return@fold lines
        applyCorrection(lines, Json.decodeFromJsonElement(ListSerializer(TranscriptPatch.serializer()), segments))
    }
