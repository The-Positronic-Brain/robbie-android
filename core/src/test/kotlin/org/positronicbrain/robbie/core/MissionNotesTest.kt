package org.positronicbrain.robbie.core

import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MissionNotesTest {
    @get:Rule val folder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true }
    private val reason = SuggestionReason("name", listOf("Halcion"))

    private fun snapshot(linked: List<LinkedNote>?, suggested: List<SuggestedNote> = emptyList()) = MissionSnapshot(
        mission = Mission(id = "m1", spaceId = "porto", title = "Lease"),
        linkedNotes = linked,
        suggestedNotes = suggested,
    )

    private fun linked(id: String) = LinkedNote(id, createdAt = "2026-09-01T10:00:00Z")
    private fun suggested(id: String) = SuggestedNote(id, createdAt = "2026-09-01T10:00:00Z", reason = reason)

    private fun decide(decision: NoteDecision, note: String, at: Long, mission: String = "m1") =
        missionNoteCommand(decision, "porto", mission, note).copy(issuedAtEpochMs = at)

    @Test
    fun `decisions state an outcome, so none names a version`() {
        val commands = NoteDecision.entries.map { missionNoteCommand(it, "porto", "m1", "n1") } +
            missionEntitiesCommand("porto", "m1", listOf("e1"))
        assertEquals(
            listOf("mission.link_note", "mission.unlink_note", "mission.dismiss_note", "mission.set_entities"),
            commands.map { it.commandType },
        )
        assertTrue(commands.all { it.expectedVersion == null && it.spaceId == "porto" })
        assertEquals(
            setOf("mission_id", "evidence_id"),
            json.parseToJsonElement(commands.first().payload).jsonObject.keys,
        )
    }

    @Test
    fun `queued decisions show at once, the latest winning, and refused or sent ones do not`() {
        val view = snapshot(listOf(linked("a"), linked("b")), listOf(suggested("c"), suggested("d")))
        val commands = listOf(
            decide(NoteDecision.UNLINK_NOTE, "a", 1),
            decide(NoteDecision.LINK_NOTE, "c", 2),
            decide(NoteDecision.DISMISS_NOTE, "d", 3).copy(state = PendingCommand.STATE_REFUSED),
            decide(NoteDecision.UNLINK_NOTE, "b", 4),
            decide(NoteDecision.LINK_NOTE, "b", 5),
            decide(NoteDecision.LINK_NOTE, "z", 6, mission = "other"),
        )
        val shown = missionNotes(view, commands)!!
        assertEquals(listOf("c", "b"), shown.linked.map { it.evidenceId })
        assertEquals(listOf(true, false), shown.linked.map { it.waiting })
        assertEquals(listOf("d"), shown.suggested.map { it.evidenceId })
        assertNull("an older server offers none of it", missionNotes(snapshot(null), commands))
    }

    @Test
    fun `a note is offered only open missions of its own space that it is not in`() {
        val missions = listOf(
            MissionListItem("m1", "Lease", "active", "porto"),
            MissionListItem("m2", "Move", "active", "porto"),
            MissionListItem("m3", "Closed", "done", "porto"),
            MissionListItem("m4", "Private", "active", "ines-private"),
        )
        val answer = NoteMissions(
            "n1",
            confirmed = listOf(NoteMission("m1", "Lease")),
            suggested = listOf(SuggestedMission("m2", "Move", reason = reason)),
        )
        val before = noteMissionChoices("n1", "porto", answer, missions, emptyList())
        assertEquals(listOf("m2"), before.addable.map { it.id })
        assertEquals(listOf("m2"), before.suggested.map { it.missionId })

        val after = noteMissionChoices(
            "n1", "porto", answer, missions, listOf(decide(NoteDecision.LINK_NOTE, "n1", 1, "m2")),
        )
        assertEquals(listOf("m2" to true, "m1" to false), after.linked.map { it.missionId to it.waiting })
        assertTrue(after.suggested.isEmpty() && after.addable.isEmpty())
    }

    private class Pages(private val pages: List<MissionSuggestionList>, private val status: Int = 200) :
        MissionSuggestionsApi {
        override suspend fun missionSuggestions(spaceIds: List<String>, cursor: String?): MissionSuggestionList {
            if (status != 200) throw BrainError(ProblemDetails(title = "no", status = status))
            return pages[cursor?.toInt() ?: 0]
        }
    }

    private fun waiting(id: String) = WaitingNote(
        id, "porto", createdAt = "2026-09-01T10:00:00Z",
        missions = listOf(SuggestedMission("m1", "Lease", reason = reason), SuggestedMission("m2", "Move", reason = reason)),
    )

    @Test
    fun `the waiting count reads past empty pages, and an older server has none`() = runTest {
        val pages = Pages(
            listOf(
                MissionSuggestionList(emptyList(), "1"),
                MissionSuggestionList(listOf(waiting("a")), "2"),
                MissionSuggestionList(listOf(waiting("b")), null),
            ),
        )
        assertEquals(listOf("a", "b"), pages.waitingNotes(listOf("porto"))!!.map { it.evidenceId })
        assertEquals(emptyList<WaitingNote>(), pages.waitingNotes(emptyList()))
        assertNull(Pages(emptyList(), 404).waitingNotes(listOf("porto")))
        assertTrue(runCatching { Pages(emptyList(), 500).waitingNotes(listOf("porto")) }.isFailure)

        val left = stillWaiting(
            listOf(waiting("a"), waiting("b")),
            listOf(decide(NoteDecision.LINK_NOTE, "a", 1), decide(NoteDecision.DISMISS_NOTE, "b", 2)),
        )
        assertEquals(listOf("b"), left.map { it.evidenceId })
        assertEquals(listOf("m2"), left.single().missions.map { it.missionId })
    }

    @Test
    fun `a late dismiss says the note was already linked`() {
        val conflict = ProblemDetails(title = "Conflict", status = 409)
        assertTrue("already linked" in refusalReason("mission.dismiss_note", conflict))
        assertTrue("more recently" in refusalReason("mission.link_note", conflict))
        assertTrue("mission changed" in refusalReason("mission.transition", conflict))
    }

    @Test
    fun `an older mission answer decodes with notes absent, a newer one with them`() {
        val mission = """"mission":{"id":"m","space_id":"porto","title":"Lease"}"""
        assertNull(json.decodeFromString(MissionSnapshot.serializer(), "{$mission}").linkedNotes)
        val newer = """{$mission,"linked_notes":[],"suggested_notes":[{"evidence_id":"n","title":null,
            "kind":"audio","created_at":"2026-09-01T10:00:00Z",
            "reason":{"kind":"entity","terms":["Halcyon"],"entity":{"id":"e","name":"Halcyon"},"claim":null}}]}"""
        val read = json.decodeFromString(MissionSnapshot.serializer(), newer)
        assertEquals(emptyList<LinkedNote>(), read.linkedNotes)
        assertEquals("Mentions Halcyon, which the mission is about.", reasonText(read.suggestedNotes.single().reason))
    }

    @Test
    fun `a capture made for a mission carries it to the outbox, the queue and the list`() = runTest {
        val outbox = mutableListOf<OutboxNote>()
        val dao = object : OutboxDao by unused(OutboxDao::class.java) {
            override suspend fun insertIfAbsent(note: OutboxNote) { outbox += note }
        }
        val dir = folder.newFolder()
        val audio = File(dir, "one.ogg").apply { writeBytes(byteArrayOf(1)) }
        val recordings = FinishedRecordings(dao, spacesOf = { null })
        recordings.begin(audio, CaptureTarget("ines", "porto", "m1"), "audio/ogg", 0)
        recordings.finish(audio, 5)
        recordings.describe(audio, "Lease", false)
        assertTrue(recordings.file(audio))
        assertEquals("m1", outbox.single().missionId)

        val typed = textCaptureCommand("porto", "words", null, "m1")
        assertEquals(listOf("m1", "m1"), localNotes(outbox, listOf(typed)).map { it.item.missionId })
        assertFalse("mission_id" in textCaptureCommand("porto", "words", null).payload)
    }

    @Test
    fun `a refresh that started earlier is dropped, before it writes anything`() = runTest {
        val latest = LatestOnly()
        val shown = mutableListOf<String>()
        val older = latest.begin()
        val newer = latest.begin()
        val slow = CompletableDeferred<Unit>()
        val first = async { slow.await(); latest.publish(older) { shown += "older" } }
        assertTrue(latest.publish(newer) { shown += "newer" })
        slow.complete(Unit)
        assertFalse(first.await())
        assertEquals(listOf("newer"), shown)
        assertTrue("the same refresh may publish again", latest.publish(newer) { })
    }

    @Test
    fun `a refresh that failed does not hold back an earlier one that succeeds`() = runTest {
        val latest = LatestOnly()
        val older = latest.begin()
        val newer = latest.begin()
        var shown = ""
        assertTrue(latest.unlessSuperseded(newer) { shown = "cache" })
        assertTrue(latest.publish(older) { shown = "older" })
        assertEquals("older", shown)
        assertTrue(latest.publish(newer) { shown = "newer" })
        assertFalse(latest.unlessSuperseded(older) { shown = "cache" })
    }

    @Test
    fun `queued payloads are read away from the caller's thread`() = runTest {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "parsing") }
        var used = false
        val context = java.util.concurrent.Executor { task -> used = true; executor.execute(task) }
            .asCoroutineDispatcher()
        try {
            val local = localNotesOffMain(emptyList(), listOf(textCaptureCommand("porto", "words", null)), context)
            assertEquals("words", local.single().text)
            assertTrue(used)
        } finally {
            executor.shutdown()
        }
    }

    private fun note(id: String, day: Int) =
        NoteListItem(id = id, spaceId = "porto", kind = NOTE_KIND_TEXT, capturedAt = "2026-09-%02dT10:00:00Z".format(day))

    private class TwoPages(private val second: List<NoteListItem>) : NotesApi {
        var asked = 0
        override suspend fun notes(query: NotesQuery, cursor: String?, limit: Int): NoteList {
            asked++
            return if (cursor == null) NoteList(emptyList(), "next", 1) else NoteList(second, null, 1)
        }
        override suspend fun listVoiceNotes(spaceIds: List<String>) = AudioEvidenceList(emptyList())
    }

    @Test
    fun `a cursor is good only for the query it came from`() = runTest {
        val server = TwoPages(listOf(note("a", 1)))
        val page = server.firstPage(NotesQuery(listOf("porto", "ines-private")))
        assertEquals(page, server.nextPage(NotesQuery(listOf("porto", "ines-private"), text = "lease"), page))
        assertEquals(page, server.nextPage(NotesQuery(listOf("porto")), page))
        assertEquals(1, server.asked)
        assertEquals(1, server.nextPage(NotesQuery(listOf("ines-private", "porto")), page).items.size)
    }

    @Test
    fun `a sent note found on a later page stops being kept here`() = runTest {
        val sent = textCaptureCommand("porto", "words", null)
            .copy(state = PendingCommand.STATE_SENT, evidenceId = "ev")
        val listed = mutableListOf<String>()
        val outbox = object : OutboxDao by unused(OutboxDao::class.java) {
            override suspend fun all() = emptyList<OutboxNote>()
        }
        val commands = object : CommandDao by unused(CommandDao::class.java) {
            override suspend fun all() = listOf(sent)
            override suspend fun setListed(id: String) { listed += id }
        }
        val server = TwoPages(listOf(note("ev", 1)))
        val query = NotesQuery(listOf("porto"))
        var published: NotesPage? = null
        server.moreNotes(query, server.firstPage(query), outbox, commands) {
            assertTrue("shown before the local copy steps back", listed.isEmpty())
            published = it
        }
        assertEquals(listOf("ev"), published!!.items.map { it.id })
        assertEquals(listOf(sent.clientCommandId), listed)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> unused(type: Class<T>): T = java.lang.reflect.Proxy.newProxyInstance(
        type.classLoader, arrayOf(type),
    ) { _, method, _ -> error(method.name) } as T
}
