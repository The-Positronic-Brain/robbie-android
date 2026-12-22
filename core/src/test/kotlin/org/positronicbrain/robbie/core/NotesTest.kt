package org.positronicbrain.robbie.core

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NotesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun note(id: String, at: Int, space: String = "porto", kind: String = "audio", title: String? = null) =
        NoteListItem(
            id = id, spaceId = space, kind = kind, title = title,
            capturedAt = "2026-09-%02dT10:00:00Z".format(at),
        )

    private class Server(private val pages: List<NoteList>, private val status: Int = 200) : NotesApi {
        val asked = mutableListOf<Pair<NotesQuery, String?>>()
        override suspend fun notes(query: NotesQuery, cursor: String?, limit: Int): NoteList {
            asked += query to cursor
            if (status != 200) throw BrainError(ProblemDetails(title = "no", status = status))
            return pages[cursor?.toInt() ?: 0]
        }
        override suspend fun listVoiceNotes(spaceIds: List<String>) = AudioEvidenceList(
            listOf(
                AudioEvidence(id = "v1", spaceId = "porto", title = "Reunión", ingestState = "available", createdAt = "2026-09-03T10:00:00Z"),
                AudioEvidence(id = "v2", spaceId = "other", ingestState = "available", createdAt = "2026-09-04T10:00:00Z"),
            ),
        )
    }

    private val query = NotesQuery(listOf("porto"))

    @Test
    fun `pages follow the cursor, keep the total and never repeat a row`() = runTest {
        val server = Server(
            listOf(
                NoteList(listOf(note("c", 3), note("b", 2)), "1", 3),
                NoteList(listOf(note("b", 2), note("a", 1)), null, 3),
            ),
        )
        val first = server.firstPage(query)
        val all = server.nextPage(query, first)

        assertEquals(listOf("c", "b", "a"), all.items.map { it.id })
        assertEquals(3, all.total)
        assertNull(all.nextCursor)
        assertEquals(all, server.nextPage(query, all))
        assertEquals(listOf(null, "1"), server.asked.map { it.second })
    }

    @Test
    fun `an older server gives the voice list, filtered here, and says so`() = runTest {
        val server = Server(emptyList(), status = 404)
        assertEquals(NotesSource.OLD_SERVER, server.firstPage(query).source)
        assertEquals(listOf("v1"), server.firstPage(query.copy(text = "reunion")).items.map { it.id })
        assertTrue(server.firstPage(query.copy(kind = NOTE_KIND_TEXT)).items.isEmpty())
        assertTrue(runCatching { Server(emptyList(), status = 500).firstPage(query) }.isFailure)
    }

    @Test
    fun `offline search covers what was saved, by kind, space and words`() {
        val saved = listOf(
            note("a", 1, title = "Lease"), note("b", 2, kind = "text"), note("c", 3, space = "gone", title = "Lease"),
        )
        assertEquals(listOf("b", "a"), offlinePage(saved, query).items.map { it.id })
        assertEquals(listOf("b"), offlinePage(saved, query.copy(kind = "text")).items.map { it.id })
        val found = offlinePage(saved, query.copy(text = "notary")) { if (it.id == "b") "Call the Notary" else "" }
        assertEquals(listOf("b"), found.items.map { it.id })
        assertEquals(NotesSource.CACHE, found.source)
    }

    private fun recording(state: String, evidence: String?) = OutboxNote(
        id = "row-1", filePath = "/x", mediaType = "audio/ogg", byteSize = 1, contentHash = "h", durationMs = 5,
        spaceId = "porto", title = "Call", diarize = false, recordedAtEpochMs = 1_790_000_000_000,
        state = state, evidenceId = evidence, accountId = "ines",
    )

    @Test
    fun `a note stays visible from queued to sent to listed, exactly once`() {
        val typed = textCaptureCommand("porto", "Buy the <b> paint", "Paint")
        val queued = localNotes(listOf(recording(OutboxNote.STATE_PENDING, null)), listOf(typed))
        assertEquals(listOf(false, false), queued.map { it.sent })
        val empty = NotesPage()
        assertTrue("still under On this phone", withSent(empty, queued, query).items.isEmpty())

        val sent = localNotes(
            listOf(recording(OutboxNote.STATE_SENT, "ev-1")),
            listOf(typed.copy(state = PendingCommand.STATE_SENT, evidenceId = "ev-2")),
        )
        assertEquals(setOf("ev-1", "ev-2"), withSent(empty, sent, query).items.map { it.id }.toSet())
        assertEquals(2, withSent(empty, sent, query).total)

        assertEquals("identical content, one note", 2, withSent(empty, sent + sent, query).items.size)

        val listed = NotesPage(listOf(note("ev-1", 1)), 1)
        assertEquals(listOf("ev-1", "ev-2"), withSent(listed, sent, query).items.map { it.id }.sorted())
        assertEquals(listOf("row-1"), nowListed(sent, listed.items).map { it.rowId })
        assertTrue(localNotes(listOf(recording(OutboxNote.STATE_SENT, "ev-1").copy(listed = true)), emptyList()).isEmpty())
    }

    @Test
    fun `unsent items follow the filters, and grouping goes from days to months`() {
        val held = textCaptureCommand("", "Held thought", null)
        val local = localNotes(emptyList(), listOf(held, textCaptureCommand("porto", "Porto thought", null)))
        assertEquals(2, notSentYet(local, query, everySpace = true).size)
        assertEquals(1, notSentYet(local, query, everySpace = false).size)
        assertTrue(notSentYet(local, query.copy(kind = NOTE_KIND_AUDIO), true).isEmpty())
        assertEquals(1, notSentYet(local, query.copy(text = "porto"), true).size)

        val today = java.time.LocalDate.of(2026, 9, 20)
        val zone = java.time.ZoneOffset.UTC
        fun group(day: String) = noteGroup("2026-${day}T10:00:00Z", today, zone)
        assertEquals("Today", group("09-20"))
        assertEquals("Yesterday", group("09-19"))
        assertEquals("Monday 14 September", group("09-14"))
        assertEquals("September 2026", group("09-13"))
    }

    @Test
    fun `highlights become emphasis and everything else stays as written`() {
        assertEquals(
            listOf(
                SnippetPart("see ", false), SnippetPart("kestrel", true),
                SnippetPart(" <b>not bold</b> &lt; <img src=x> <i>", false),
            ),
            snippetParts("see <b>kestrel</b> &lt;b&gt;not bold&lt;/b&gt; &amp;lt; &lt;img src=x&gt; <i>"),
        )
        assertEquals(listOf(SnippetPart("open", true)), snippetParts("<b>open"))
    }

    @Test
    fun `refused items are counted apart from what still waits`() {
        val refused = textCaptureCommand("porto", "a", null).copy(state = PendingCommand.STATE_REFUSED)
        val waiting = textCaptureCommand("porto", "b", null)
        val done = textCaptureCommand("porto", "c", null).copy(state = PendingCommand.STATE_SENT)
        val rows = listOf(recording(OutboxNote.STATE_PENDING, null))
        assertEquals(Unsent(waiting = 2, refused = 1), unsent(rows, listOf(refused, waiting, done)))
        assertEquals(setOf(done.clientCommandId), sentIds(rows, listOf(refused, waiting, done)))
    }

    @Test
    fun `automatic refreshes are spaced out`() {
        val throttle = Throttle(60_000)
        assertTrue(throttle.due(0))
        assertFalse(throttle.due(59_999))
        assertTrue(throttle.due(60_000))
    }

    @Test
    fun `a note's claims are the claim points one line from it`() {
        fun node(id: String, kind: String) = GraphNode(id = id, kind = kind, label = id, spaceId = "porto")
        val graph = BeliefGraph(
            nodes = listOf(node("e", "evidence"), node("c", "claim"), node("m", "mission")),
            edges = listOf(GraphEdge("c", "e", "supports"), GraphEdge("e", "m", "part_of")),
        )
        assertEquals(listOf("c"), graph.claimsOn("e").map { it.id })
    }

    /** An Ogg page as the recorder writes it. */
    private fun page(sequence: Int, granule: Long, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        fun little(value: Long, count: Int) = repeat(count) { out.write((value ushr (8 * it)).toInt() and 0xFF) }
        out.write("OggS".toByteArray())
        little(0, 1); little(0, 1); little(granule, 8); little(7, 4); little(sequence.toLong(), 4); little(0, 4)
        little(1, 1); little(body.size.toLong(), 1)
        out.write(body)
        val bytes = out.toByteArray()
        val crc = oggCrc(bytes)
        repeat(4) { bytes[22 + it] = (crc ushr (8 * it)).toByte() }
        return bytes
    }

    private val head = page(0, 0, "OpusHead".toByteArray() + byteArrayOf(1, 1, 0x38, 1, 0, 0, 0, 0))
    private val tags = page(1, 0, "OpusTags".toByteArray())
    private val audio = page(2, 48_312, ByteArray(40) { 9 })

    @Test
    fun `a recording cut short is kept up to its last whole page`() {
        val torn = page(3, 96_000, ByteArray(40) { 3 }).copyOf(30)
        val file = File(folder.root, "cut.ogg").apply { writeBytes(head + tags + audio + torn) }
        assertEquals(1000L, salvageOgg(file))
        assertEquals((head + tags + audio).size.toLong(), file.length())

        val nothing = File(folder.root, "none.ogg").apply { writeBytes(head + tags) }
        assertNull(salvageOgg(nothing))
        assertEquals((head + tags).size.toLong(), nothing.length())
    }

    @Test
    fun `after a force stop the person is told whether the audio was kept`() = runTest {
        val dir = folder.newFolder("recordings")
        val rows = mutableListOf<OutboxNote>()
        val dao = object : OutboxDao by unused() {
            override suspend fun insertIfAbsent(note: OutboxNote) { rows += note }
        }
        val dead = FinishedRecordings(dao, { null })
        fun leave(name: String, bytes: ByteArray) {
            val file = File(dir, "$name.ogg")
            dead.begin(file, CaptureTarget("ines", "porto"), "audio/ogg", 500)
            file.writeBytes(bytes)
        }
        leave("kept", head + tags + audio)
        leave("empty", head)

        val told = mutableListOf<Boolean>()
        assertEquals(1, FinishedRecordings(dao, { null }).recover(dir) { told += it })
        assertEquals(1000L, rows.single().durationMs)
        assertEquals(listOf(false, true), told.sorted())
        assertTrue(dir.listFiles()!!.none { it.name.startsWith("empty") })
    }

    private fun unused(): OutboxDao = java.lang.reflect.Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(OutboxDao::class.java),
    ) { _, method, _ -> error(method.name) } as OutboxDao

    @Test
    fun `the saved list is per account, follows membership and keeps opened text`() = runTest {
        val dao = Saved(noCache())
        var spaces = setOf("porto", "ines-private")
        var readable = true
        val cache = NoteCache(dao, readable = { readable }, visible = { spaces })
        cache.putNoteItems("ines", "porto", listOf(note("a", 1), note("b", 2)))
        cache.putNoteDetail("ines", NoteDetail(id = "a", spaceId = "porto", capturedAt = "2026-09-01T10:00:00Z", segments = listOf(NoteSegment("s", content = "words"))))

        assertTrue(cache.noteItems("lucia").isEmpty())
        cache.putNoteItems("ines", "porto", listOf(note("a", 1)))
        assertEquals(listOf("a"), cache.noteItems("ines").map { it.id })
        assertEquals("words", cache.noteDetails("ines").getValue("a").segments.single().content)

        readable = false
        assertTrue(cache.noteItems("ines").isEmpty())
        readable = true
        spaces = setOf("ines-private")
        cache.keepOnly(spaces)
        assertTrue(dao.items.isEmpty())
        cache.putNoteItems("ines", "porto", listOf(note("late", 1)))
        assertTrue("a late answer cannot bring a lost space back", dao.items.isEmpty())
    }

    private fun detail(id: String, day: Int, text: String = "words") = NoteDetail(
        id = id, spaceId = "porto", capturedAt = "2026-09-%02dT10:00:00Z".format(day),
        segments = listOf(NoteSegment("s", content = text)),
    )

    @Test
    fun `a read note survives the first page moving past it, until it is deleted`() = runTest {
        var clock = 0L
        val dao = Saved(noCache())
        val cache = NoteCache(dao, now = { ++clock })
        cache.putNoteItems("ines", "porto", listOf(note("old", 3), note("mid", 4)))
        cache.putNoteDetail("ines", detail("old", 3))
        cache.putOpened("ines", note("mid", 4))

        cache.putNoteItems("ines", "porto", listOf(note("new", 9), note("newer", 8)), complete = false)
        assertEquals(setOf("new", "newer", "old", "mid"), cache.noteItems("ines").map { it.id }.toSet())
        assertEquals("words", cache.noteDetails("ines").getValue("old").segments.single().content)

        // Inside the page's span and not in it: deleted.
        cache.putNoteItems("ines", "porto", listOf(note("new", 9), note("first", 2)), complete = false)
        assertEquals(setOf("new", "first"), cache.noteItems("ines").map { it.id }.toSet())

        cache.putNoteDetail("ines", detail("gone", 1))
        assertEquals(
            "absence from a complete page is reported, so the audio can go too",
            setOf("first", "gone"),
            cache.putNoteItems("ines", "porto", listOf(note("new", 9))).toSet(),
        )
        assertEquals("a complete page is all there is", listOf("new"), cache.noteItems("ines").map { it.id })
    }

    @Test
    fun `read notes beyond the page are bounded, and forgotten once the server says so`() = runTest {
        var clock = 0L
        val dao = Saved(noCache())
        val cache = NoteCache(dao, now = { ++clock })
        repeat(NoteCache.OPENED_LIMIT + 5) { cache.putNoteDetail("ines", detail("n$it", 1)) }
        cache.putNoteItems("ines", "porto", listOf(note("new", 9)), complete = false)
        assertEquals(NoteCache.OPENED_LIMIT + 1, dao.items.size)
        assertTrue("the least recently read goes first", dao.items.none { it.id == "n0" })

        val gone = cache.forgetDeleted("ines", setOf("new")) {
            if (it == "n10") throw BrainError(ProblemDetails(title = "gone", status = 404))
        }
        assertEquals(listOf("n10"), gone)
        assertTrue(dao.items.none { it.id == "n10" })
        assertEquals(NoteCache.OPENED_LIMIT, dao.items.size)
        cache.forgetDeleted("ines", setOf("new")) { throw java.io.IOException("offline") }
        assertEquals(NoteCache.OPENED_LIMIT, dao.items.size)
    }

    @Test
    fun `no preview is made from a note's own text, and old ones are removed`() = runTest {
        val dao = Saved(noCache())
        NoteCache(dao).putNoteDetail("ines", detail("a", 1, "a key: hunter2"))
        assertNull(NoteCache(dao).noteItems("ines").single().preview)
        assertFalse("hunter2" in dao.items.single().json)

        val earlier = """{"id":"a","space_id":"porto","preview":"a key: hunter2","captured_at":"x"}"""
        assertFalse("preview" in withoutPreview(earlier))
        assertTrue("captured_at" in withoutPreview(earlier))
        assertEquals("not json", withoutPreview("not json"))
    }

    @Test
    fun `a deleted note leaves no transcript behind in the older caches either`() = runTest {
        val dao = Saved(noCache())
        NoteCache(dao).forgetNote("ines", "a")
        assertEquals(listOf("note:a", "transcript:a"), dao.legacy)
    }

    @Test
    fun `text not yet processed is read from the answer and never stored`() = runTest {
        val answer = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(
            NoteDetail.serializer(),
            """{"id":"a","space_id":"porto","kind":"text","captured_at":"2026-09-01T10:00:00Z",
                "segments":[],"unprocessed_text":"a key: hunter2"}""",
        )
        assertEquals("a key: hunter2", answer.unprocessedText)
        val dao = Saved(noCache())
        NoteCache(dao).putNoteDetail("ines", answer)
        assertTrue(dao.items.none { "hunter2" in it.json || "hunter2" in it.detail.orEmpty() })
    }

    private fun noCache(): CacheDao = java.lang.reflect.Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(CacheDao::class.java),
    ) { _, method, _ -> error(method.name) } as CacheDao

    private class Saved(base: CacheDao) : CacheDao by base {
        val items = mutableListOf<CachedNoteItem>()
        override suspend fun putNoteItems(items: List<CachedNoteItem>) {
            items.forEach { new -> this.items.removeAll { it.accountId == new.accountId && it.id == new.id } }
            this.items += items
        }
        override suspend fun noteItems(accountId: String) = items.filter { it.accountId == accountId }
        val legacy = mutableListOf<String>()
        override suspend fun deleteNote(id: String) { legacy += "note:$id" }
        override suspend fun deleteTranscript(id: String) { legacy += "transcript:$id" }
        override suspend fun deleteNoteItem(accountId: String, id: String) {
            items.removeAll { it.accountId == accountId && it.id == id }
        }
        override suspend fun deleteNoteItems(accountId: String, spaceId: String) {
            items.removeAll { it.accountId == accountId && it.spaceId == spaceId }
        }
        override suspend fun deleteNoteItemsOutside(keep: List<String>) { items.removeAll { it.spaceId !in keep } }
        override suspend fun pruneTranscripts() = Unit
        override suspend fun deleteNotesOutside(keep: List<String>) = Unit
        override suspend fun deleteMissionsOutside(keep: List<String>) = Unit
        override suspend fun notifications(limit: Int) = emptyList<CachedNotification>()
    }
}
