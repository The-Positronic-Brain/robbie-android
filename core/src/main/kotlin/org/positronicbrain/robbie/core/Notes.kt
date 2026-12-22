package org.positronicbrain.robbie.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Where all of a person's notes can be found: what the server lists, what this phone still holds,
 * and what it remembers when there is no connection.
 */

interface NotesApi {
    suspend fun notes(query: NotesQuery, cursor: String? = null, limit: Int = NOTES_PAGE): NoteList

    /** What a server without `/v1/notes` can answer. */
    suspend fun listVoiceNotes(spaceIds: List<String>): AudioEvidenceList
}

const val NOTES_PAGE = 50

/** [kind] null is both kinds. */
data class NotesQuery(val spaceIds: List<String>, val kind: String? = null, val text: String = "")

enum class NotesSource {
    SERVER,

    /** Offline: only what this phone saved, and the screen must say so. */
    CACHE,

    /** Voice notes only: written ones need a newer server. */
    OLD_SERVER,
}

data class NotesPage(
    val items: List<NoteListItem> = emptyList(),
    val total: Int = 0,
    val nextCursor: String? = null,
    val source: NotesSource = NotesSource.SERVER,
    /** What was asked for: [nextCursor] means nothing for any other query. */
    val query: NotesQuery? = null,
)

/** The same question, whatever order the spaces came in. */
fun NotesQuery.sameAs(other: NotesQuery): Boolean =
    spaceIds.toSet() == other.spaceIds.toSet() && kind == other.kind && text.trim() == other.text.trim()

private fun instantOf(iso: String): Instant = runCatching { Instant.parse(iso) }.getOrDefault(Instant.EPOCH)

/** Newest first, by when it was captured and then by id, as the server orders them. */
fun List<NoteListItem>.newestNotesFirst(): List<NoteListItem> =
    sortedWith(compareByDescending<NoteListItem> { instantOf(it.capturedAt) }.thenByDescending { it.id })

fun AudioEvidence.asNote(): NoteListItem = NoteListItem(
    id = id,
    spaceId = spaceId,
    kind = NOTE_KIND_AUDIO,
    title = title,
    titleIsAuto = titleIsAuto,
    capturedAt = occurredAt ?: createdAt,
    createdAt = createdAt,
    ingestState = ingestState,
    durationMs = durationMs,
    transcriptEditedAt = transcriptEditedAt,
)

fun NoteListItem.asVoiceNote(): AudioEvidence = AudioEvidence(
    id = id,
    spaceId = spaceId,
    title = title,
    titleIsAuto = titleIsAuto,
    ingestState = ingestState,
    durationMs = durationMs,
    transcriptEditedAt = transcriptEditedAt,
    createdAt = createdAt ?: capturedAt,
    occurredAt = capturedAt,
)

private fun List<NoteListItem>.matching(query: NotesQuery, body: (NoteListItem) -> String = { "" }) = filter {
    it.spaceId in query.spaceIds && (query.kind == null || it.kind == query.kind) &&
        containsFolded(listOfNotNull(it.title, it.preview, body(it)).joinToString("\n"), query.text)
}

suspend fun NotesApi.firstPage(query: NotesQuery, limit: Int = NOTES_PAGE): NotesPage = try {
    val page = notes(query, null, limit)
    NotesPage(page.items, page.total, page.nextCursor, NotesSource.SERVER, query)
} catch (error: BrainError) {
    if (error.status != 404) throw error
    val voice = listVoiceNotes(query.spaceIds).items.map { it.asNote() }.matching(query).newestNotesFirst()
    NotesPage(voice, voice.size, null, NotesSource.OLD_SERVER, query)
}

/** [page] with the next one appended; unchanged when there is no next for this [query]. */
suspend fun NotesApi.nextPage(query: NotesQuery, page: NotesPage, limit: Int = NOTES_PAGE): NotesPage {
    val cursor = page.nextCursor ?: return page
    if (page.query?.sameAs(query) == false) return page
    val next = notes(query, cursor, limit)
    return page.copy(
        items = (page.items + next.items).distinctBy { it.id },
        total = next.total,
        nextCursor = next.nextCursor,
    )
}

/**
 * One more page, handed to [publish] (null when it could not be had), and, if it was shown, every
 * note it brought confirmed as listed, so a copy waiting on this phone steps back wherever in the list it is.
 */
suspend fun NotesApi.moreNotes(
    query: NotesQuery,
    page: NotesPage,
    outbox: OutboxDao,
    commands: CommandDao,
    /** False when the page is no longer wanted and was not shown. */
    publish: (NotesPage?) -> Boolean,
) {
    val next = try {
        nextPage(query, page)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        null
    }
    // After it is on screen: never a moment with the note in neither place.
    if (publish(next) && next != null) confirmListed(outbox, commands, next.items)
}

/**
 * Lets overlapping refreshes finish in any order: one that started before what is already
 * published is dropped, before it writes or shows anything.
 */
class LatestOnly {
    private val issued = AtomicLong()
    private var published = 0L
    private val lock = Mutex()

    /** Taken before asking the server. */
    fun begin(): Long = issued.incrementAndGet()

    suspend fun publish(ticket: Long, write: suspend () -> Unit): Boolean = lock.withLock {
        if (ticket < published) return@withLock false
        published = ticket
        write()
        true
    }

    /**
     * What to show when [ticket] failed: nothing if a later one got through, and it supersedes
     * nothing, so an earlier one still in flight may yet publish.
     */
    suspend fun unlessSuperseded(ticket: Long, write: suspend () -> Unit): Boolean = lock.withLock {
        if (ticket < published) return@withLock false
        write()
        true
    }
}

/** The search this phone can do alone, over what it saved. [body] adds the saved full text. */
fun offlinePage(saved: List<NoteListItem>, query: NotesQuery, body: (NoteListItem) -> String = { "" }): NotesPage {
    val found = saved.distinctBy { it.id }.matching(query, body).newestNotesFirst()
    return NotesPage(found, found.size, null, NotesSource.CACHE)
}

// --- What is still on this phone ---------------------------------------------------------------

/**
 * A note this phone made and the server has not been seen to list yet. [item]'s id is the
 * server's once sent, and the row's own until then.
 */
data class LocalNote(
    val rowId: String,
    val item: NoteListItem,
    val sent: Boolean,
    val text: String = "",
)

private val lenient = Json { ignoreUnknownKeys = true }

private fun payloadOf(command: PendingCommand): JsonObject? =
    runCatching { lenient.parseToJsonElement(command.payload) as? JsonObject }.getOrNull()

/** Recordings and written notes not yet known to be listed, sent or not. */
fun localNotes(recordings: List<OutboxNote>, commands: List<PendingCommand>): List<LocalNote> {
    val voice = recordings.filterNot { it.listed }.map { row ->
        val sent = row.state == OutboxNote.STATE_SENT && row.evidenceId != null
        LocalNote(
            rowId = row.id,
            sent = sent,
            item = NoteListItem(
                id = if (sent) row.evidenceId!! else row.id,
                spaceId = row.spaceId,
                kind = NOTE_KIND_AUDIO,
                title = row.title,
                capturedAt = Instant.ofEpochMilli(row.recordedAtEpochMs).toString(),
                ingestState = "received",
                durationMs = row.durationMs,
                missionId = row.missionId,
            ),
        )
    }
    val written = commands.filter { it.commandType == "capture.create" && !it.listed }.map { row ->
        val payload = payloadOf(row)
        val text = payload?.get("text")?.jsonPrimitive?.content.orEmpty()
        val sent = row.state == PendingCommand.STATE_SENT && row.evidenceId != null
        LocalNote(
            rowId = row.clientCommandId,
            sent = sent,
            text = text,
            item = NoteListItem(
                id = if (sent) row.evidenceId!! else row.clientCommandId,
                spaceId = row.spaceId,
                kind = NOTE_KIND_TEXT,
                title = payload?.get("title")?.jsonPrimitive?.content,
                preview = text.take(PREVIEW),
                missionId = payload?.get("mission_id")?.jsonPrimitive?.content,
                capturedAt = Instant.ofEpochMilli(row.issuedAtEpochMs).toString(),
                ingestState = "stored",
            ),
        )
    }
    return voice + written
}

/** [localNotes] parses queued payloads, which is not work for the thread that draws. */
suspend fun localNotesOffMain(
    recordings: List<OutboxNote>,
    commands: List<PendingCommand>,
    context: CoroutineContext = Dispatchers.Default,
): List<LocalNote> = withContext(context) { localNotes(recordings, commands) }

private const val PREVIEW = 160

/** Sent from here and not yet in the server's answer: shown so that nothing drops out of sight. */
private fun bridging(listed: List<NoteListItem>, local: List<LocalNote>, query: NotesQuery): List<NoteListItem> {
    val ids = listed.map { it.id }.toSet()
    // The server answers identical content with one id: two rows here, one note there.
    val sent = local.filter { it.sent && it.item.id !in ids }.distinctBy { it.item.id }
    val bodies = sent.associate { it.item.id to it.text }
    return sent.map { it.item }.matching(query) { bodies[it.id].orEmpty() }
}

/** [page] with what has just been sent put where it belongs, once each. */
fun withSent(page: NotesPage, local: List<LocalNote>, query: NotesQuery): NotesPage {
    val extra = bridging(page.items, local, query)
    return page.copy(items = (page.items + extra).newestNotesFirst(), total = page.total + extra.size)
}

/** Ids among [listed] that a row here was still standing in for: that row can step back. */
fun nowListed(local: List<LocalNote>, listed: List<NoteListItem>): List<LocalNote> {
    val ids = listed.map { it.id }.toSet()
    return local.filter { it.sent && it.item.id in ids }
}

suspend fun confirmListed(outbox: OutboxDao, commands: CommandDao, listed: List<NoteListItem>) {
    for (note in nowListed(localNotesOffMain(outbox.all(), commands.all()), listed)) {
        if (note.item.kind == NOTE_KIND_AUDIO) outbox.setListed(note.rowId) else commands.setListed(note.rowId)
    }
}

/** A written note as this phone has it, for reading before the server can be asked. */
fun LocalNote.asDetail(): NoteDetail = NoteDetail(
    id = item.id,
    spaceId = item.spaceId,
    kind = item.kind,
    title = item.title,
    capturedAt = item.capturedAt,
    ingestState = item.ingestState,
    segments = listOf(NoteSegment(id = rowId, content = text)),
)

/** What the brain holds that rests on this note, among the points the graph was sent with. */
fun BeliefGraph.claimsOn(evidenceId: String): List<GraphNode> =
    neighbours(evidenceId).map { it.other }.filter { it.kind == "claim" }.distinctBy { it.id }

// --- Small decisions the screens share ----------------------------------------------------------

/** Server highlights: escaped text with `<b>` around matches and nothing else. */
data class SnippetPart(val text: String, val matched: Boolean)

private val TAGS = Regex("(?=<b>|</b>)|(?<=<b>)|(?<=</b>)")
private val ENTITY = Regex("&(amp|lt|gt|quot|#39);")

fun snippetParts(snippet: String): List<SnippetPart> {
    var matched = false
    return snippet.split(TAGS).mapNotNull { piece ->
        when (piece) {
            "<b>" -> { matched = true; null }
            "</b>" -> { matched = false; null }
            "" -> null
            // One pass, so "&amp;lt;" comes out as the text "&lt;" that was written.
            else -> SnippetPart(
                ENTITY.replace(piece) {
                    when (it.groupValues[1]) {
                        "amp" -> "&"
                        "lt" -> "<"
                        "gt" -> ">"
                        "quot" -> "\""
                        else -> "'"
                    }
                },
                matched,
            )
        }
    }
}

/** What is still on the phone, apart from what the server has already refused. */
data class Unsent(val waiting: Int, val refused: Int)

fun unsent(recordings: List<OutboxNote>, commands: List<PendingCommand>): Unsent {
    val refused = recordings.count { it.state == OutboxNote.STATE_REFUSED } +
        commands.count { it.state == PendingCommand.STATE_REFUSED }
    val open = recordings.count { it.state != OutboxNote.STATE_SENT } +
        commands.count { it.state != PendingCommand.STATE_SENT }
    return Unsent(open - refused, refused)
}

/** Row ids the server has accepted; a new one means it was reached just now. */
fun sentIds(recordings: List<OutboxNote>, commands: List<PendingCommand>): Set<String> =
    recordings.filter { it.state == OutboxNote.STATE_SENT }.map { it.id }.toSet() +
        commands.filter { it.state == PendingCommand.STATE_SENT }.map { it.clientCommandId }

/** At most once per [intervalMs], for refreshes nobody asked for. */
class Throttle(private val intervalMs: Long) {
    private var last: Long? = null

    fun due(nowMs: Long): Boolean {
        val previous = last
        if (previous != null && nowMs - previous < intervalMs) return false
        last = nowMs
        return true
    }
}

/** What has not been sent yet and belongs in this view, newest first. */
fun notSentYet(local: List<LocalNote>, query: NotesQuery, everySpace: Boolean): List<LocalNote> = local.filter {
    !it.sent && (it.item.spaceId in query.spaceIds || (everySpace && it.item.spaceId.isEmpty())) &&
        (query.kind == null || it.item.kind == query.kind) &&
        containsFolded(listOfNotNull(it.item.title, it.text).joinToString("\n"), query.text)
}.sortedByDescending { instantOf(it.item.capturedAt) }

/** Days for the last week, months before that. */
fun noteGroup(iso: String, today: LocalDate, zone: ZoneId): String {
    val date = runCatching { Instant.parse(iso).atZone(zone).toLocalDate() }.getOrNull() ?: return "Earlier"
    return when {
        date == today -> "Today"
        date == today.minusDays(1) -> "Yesterday"
        date > today.minusDays(7) -> DAY.format(date)
        else -> MONTH.format(date)
    }
}

private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
