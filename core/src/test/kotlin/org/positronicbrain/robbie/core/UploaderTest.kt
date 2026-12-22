package org.positronicbrain.robbie.core

import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Draining the outbox (spec §17.3).
 *
 * These run on the JVM with no device, because what they test is not Android: it is the
 * decision of where to resume from, and what to do when the server refuses. That decision is
 * the difference between a note that survives a tunnel and a note that arrives truncated.
 */
class UploaderTest {

    @get:Rule val folder = TemporaryFolder()

    private lateinit var dao: FakeDao
    private lateinit var recording: File

    @Before
    fun setUp() {
        dao = FakeDao()
        recording = folder.newFile("note.ogg").apply { writeBytes(ByteArray(40_000) { 7 }) }
    }

    private fun note(id: String = "n1", uploadId: String? = null) = OutboxNote(
        id = id,
        filePath = recording.absolutePath,
        mediaType = "audio/ogg",
        byteSize = recording.length(),
        contentHash = sha256Of(recording),
        durationMs = 30_000,
        spaceId = "space-1",
        title = "a note",
        diarize = false,
        recordedAtEpochMs = 1_700_000_000_000,
        uploadId = uploadId,
    )

    @Test
    fun `sends a whole recording and records the evidence it became`() = runTest {
        dao.rows += note()
        val server = FakeServer(declaredBytes = 40_000)

        val result = Uploader(dao) { server }.drain()

        assertEquals(1, result.sent)
        assertEquals(40_000, server.received)
        assertEquals("ev-1", dao.rows.single().evidenceId)
        assertEquals(OutboxNote.STATE_SENT, dao.rows.single().state)
        // §17.1 allows a cache, not a second archive: once the server holds it, the phone
        // should not.
        assertTrue(!recording.exists())
    }

    @Test
    fun `resumes from what the server received, not from what the phone believes it sent`() =
        runTest {
            // The phone thinks it sent 30 KB. The server only ever received 20 KB — the last
            // chunk's response was lost, or the request never arrived at all. Trusting the
            // phone here skips 10 KB and produces a recording that is the right length and
            // wrong in the middle.
            dao.rows += note(uploadId = "up-1").copy(sentBytes = 30_000, state = OutboxNote.STATE_SENDING)
            val server = FakeServer(declaredBytes = 40_000, existing = "up-1", received = 20_000)

            Uploader(dao) { server }.drain()

            // `20_000L`, not `20_000`. `firstOffset` is a `Long?`, so JUnit resolves to
            // assertEquals(Object, Object) and an Integer never equals a Long — this assertion
            // failed on every run until the literal was widened, while the behaviour it guards
            // was correct all along.
            assertEquals(20_000L, server.firstOffset)
            assertEquals(40_000, server.received)
        }

    @Test
    fun `reuses the stored session instead of opening a second one`() = runTest {
        // Opening a new session per attempt is how one recording becomes two notes.
        dao.rows += note(uploadId = "up-1").copy(state = OutboxNote.STATE_SENDING)
        val server = FakeServer(declaredBytes = 40_000, existing = "up-1", received = 10_000)

        Uploader(dao) { server }.drain()

        assertEquals(0, server.sessionsOpened)
    }

    @Test
    fun `opens a fresh session when the stored one has expired`() = runTest {
        // Expiry is not a failure — it means the resumable window closed. The server
        // deduplicates by content hash if the first attempt had in fact completed.
        dao.rows += note(uploadId = "gone").copy(state = OutboxNote.STATE_SENDING)
        val server = FakeServer(declaredBytes = 40_000, existing = null)

        val result = Uploader(dao) { server }.drain()

        assertEquals(1, result.sent)
        assertEquals(1, server.sessionsOpened)
    }

    @Test
    fun `a refusal the server will repeat is terminal`() = runTest {
        dao.rows += note()
        val server = FakeServer(declaredBytes = 40_000, failWith = BrainError(
            ProblemDetails(title = "Bad Request", status = 400, detail = "declared content_hash does not match"),
        ))

        val result = Uploader(dao) { server }.drain()

        assertEquals(1, result.refused)
        assertEquals(OutboxNote.STATE_REFUSED, dao.rows.single().state)
        // The recording stays, so the reason can be shown next to the thing it is about.
        assertTrue(recording.exists())
    }

    @Test
    fun `a network failure leaves the note queued for another attempt`() = runTest {
        dao.rows += note()
        val server = FakeServer(declaredBytes = 40_000, failWith = BrainError(
            ProblemDetails(title = "Bad Gateway", status = 502),
        ))

        val result = Uploader(dao) { server }.drain()

        assertEquals(1, result.deferred)
        assertEquals(OutboxNote.STATE_PENDING, dao.rows.single().state)
        assertTrue(recording.exists())
    }

    @Test
    fun `stops at the first network failure rather than draining the whole queue into it`() =
        runTest {
            val second = folder.newFile("second.ogg").apply { writeBytes(ByteArray(100)) }
            dao.rows += note("n1")
            dao.rows += note("n2").copy(filePath = second.absolutePath, byteSize = 100)
            val server = FakeServer(declaredBytes = 40_000, failWith = BrainError(
                ProblemDetails(title = "Service Unavailable", status = 503),
            ))

            Uploader(dao) { server }.drain()

            // The second note would fail identically; trying it only spends battery.
            assertEquals(1, server.attempts)
        }

    @Test
    fun `a recording that is no longer on the device is terminal`() = runTest {
        dao.rows += note()
        recording.delete()

        val result = Uploader(dao) { server() }.drain()

        assertEquals(1, result.refused)
        assertEquals(OutboxNote.STATE_REFUSED, dao.rows.single().state)
    }

    @Test
    fun `does nothing at all without a session`() = runTest {
        dao.rows += note()
        val result = Uploader(dao) { null }.drain()
        assertEquals(0, result.sent + result.refused + result.deferred)
        assertEquals(OutboxNote.STATE_PENDING, dao.rows.single().state)
    }

    /** The server still has the session, and says it can no longer be written to. */
    private fun dead(status: String, expiresAt: String = "2999-01-01T00:00:00.000Z") {
        dao.rows += note(uploadId = "up-1").copy(state = OutboxNote.STATE_SENDING, sentBytes = 20_000)
        val server = FakeServer(declaredBytes = 40_000, existing = "up-1", received = 20_000)
        server.existingStatus = status
        server.existingExpiresAt = expiresAt

        val result = runBlocking { Uploader(dao) { server }.drain() }

        assertEquals(1, result.sent)
        assertEquals(1, server.sessionsOpened)
        assertEquals(listOf("up-new"), server.chunkedInto.distinct())
        assertEquals(0L, server.firstOffset)
        assertEquals(OutboxNote.STATE_SENT, dao.rows.single().state)
    }

    @Test
    fun `an expired session is replaced, not written to`() = dead("expired")

    @Test
    fun `an aborted session is replaced, not written to`() = dead("aborted")

    @Test
    fun `an open session past its time is replaced`() = dead("open", expiresAt = "2020-01-01T00:00:00.000Z")

    @Test
    fun `a session that dies during the upload is replaced`() = runTest {
        dao.rows += note()
        val server = FakeServer(declaredBytes = 40_000)
        server.chunkRefusals = 1

        val result = Uploader(dao) { server }.drain()

        assertEquals(1, result.sent)
        assertEquals(0, result.refused)
        assertEquals(2, server.sessionsOpened)
    }

    @Test
    fun `gives up on new sessions for now, keeps the note and sends the next one`() = runTest {
        val second = folder.newFile("second.ogg").apply { writeBytes(ByteArray(40_000)) }
        dao.rows += note("n1")
        dao.rows += note("n2").copy(filePath = second.absolutePath)
        val server = FakeServer(declaredBytes = 40_000)
        server.chunkRefusals = 3

        val result = Uploader(dao) { server }.drain()

        assertEquals(1, result.deferred)
        assertEquals(1, result.sent)
        assertEquals(OutboxNote.STATE_PENDING, dao.rows.first().state)
        assertTrue(recording.exists())
        assertEquals("three for the first note, one for the second", 4, server.sessionsOpened)
    }

    @Test
    fun `a session that had in fact completed is not sent again`() = runTest {
        dao.rows += note(uploadId = "up-1").copy(state = OutboxNote.STATE_SENDING)
        val server = FakeServer(declaredBytes = 40_000, existing = "up-1", received = 40_000)
        server.existingStatus = "completed"
        server.existingExpiresAt = "2020-01-01T00:00:00.000Z"

        val result = Uploader(dao) { server }.drain()

        assertEquals(1, result.sent)
        assertEquals(0, server.sessionsOpened)
        assertTrue(server.chunkedInto.isEmpty())
    }

    @Test
    fun `a recording deleted before it was sent never is`() = runTest {
        dao.rows += note()
        val server = FakeServer(declaredBytes = 40_000)
        val uploader = Uploader(dao) { server }

        assertEquals(Removal.Erased, uploader.delete("n1"))
        uploader.drain()

        assertTrue(dao.rows.isEmpty())
        assertTrue(!recording.exists())
        assertEquals(0, server.sessionsOpened)
        assertTrue("the watch may offer it again", erasedMarker(folder.root, "n1").exists())
    }

    @Test
    fun `deleting between two chunks stops the upload`() = runTest {
        recording.writeBytes(ByteArray(600_000))
        dao.rows += note()
        val server = FakeServer(declaredBytes = 600_000)
        val uploader = Uploader(dao) { server }
        val answered = CompletableDeferred<Unit>()
        server.chunkHold = answered

        val drain = async { uploader.drain() }
        testScheduler.runCurrent()
        val removal = async { uploader.delete("n1") }
        testScheduler.runCurrent()
        assertTrue("the chunk on its way is waited for", !removal.isCompleted)
        answered.complete(Unit)

        assertEquals(Removal.Erased, removal.await())
        drain.await()
        assertEquals("only the chunk that had already left", 1, server.chunkedInto.size)
    }

    @Test
    fun `deleting while the last chunk is on its way finds it sent`() = runTest {
        dao.rows += note()
        val server = FakeServer(declaredBytes = 40_000)
        val uploader = Uploader(dao) { server }
        val answered = CompletableDeferred<Unit>()
        server.chunkHold = answered

        val drain = async { uploader.drain() }
        testScheduler.runCurrent()
        val removal = async { uploader.delete("n1") }
        testScheduler.runCurrent()
        answered.complete(Unit)

        assertEquals(Removal.Sent("ev-1"), removal.await())
        drain.await()
    }

    /** The last chunk left and nothing came back. */
    private fun unanswered() = note(uploadId = "up-1").copy(state = OutboxNote.STATE_SENDING, sentBytes = 40_000)

    @Test
    fun `an unanswered last chunk is asked about before anything is erased`() = runTest {
        dao.rows += unanswered()
        val server = FakeServer(declaredBytes = 40_000, existing = "up-1", received = 40_000)
        server.existingStatus = "completed"

        assertEquals(Removal.Sent("ev-1"), Uploader(dao) { server }.delete("n1"))
    }

    @Test
    fun `an unanswered last chunk that cannot be asked about stays`() = runTest {
        dao.rows += unanswered()
        val server = FakeServer(declaredBytes = 40_000, failWith = BrainError(ProblemDetails(status = 503)))

        assertEquals(Removal.Unsure, Uploader(dao) { server }.delete("n1"))
        assertEquals(Removal.Unsure, Uploader(dao) { null }.delete("n1"))
        assertEquals(1, dao.rows.size)
        assertTrue(recording.exists())
    }

    @Test
    fun `an unanswered last chunk that never arrived is erased`() = runTest {
        dao.rows += unanswered()
        val server = FakeServer(declaredBytes = 40_000, existing = "up-1", received = 10_000)

        assertEquals(Removal.Erased, Uploader(dao) { server }.delete("n1"))
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun `send again takes a refused recording through a fresh session`() = runTest {
        dao.rows += note(uploadId = "up-1").copy(state = OutboxNote.STATE_REFUSED, sentBytes = 20_000, lastError = "no")
        val server = FakeServer(declaredBytes = 40_000, existing = "up-1", received = 20_000)

        dao.retry("n1")
        val result = Uploader(dao) { server }.drain()

        assertEquals(1, result.sent)
        assertEquals(1, server.sessionsOpened)
        assertEquals(0L, server.firstOffset)
    }

    private fun server() = FakeServer(declaredBytes = 40_000)

    @Test
    fun `a name and voices given before the upload go with it`() = runTest {
        dao.rows += note()
        val server = FakeServer(declaredBytes = 40_000)
        val uploader = Uploader(dao) { server }

        assertEquals(Naming.Done, uploader.describe("n1", "Call with Lucia", true))
        uploader.drain()

        assertEquals("Call with Lucia", server.declared?.title)
        assertEquals(true, server.declared?.diarize)
        assertEquals(Naming.Sent("ev-1"), uploader.describe("n1", "Later", false))
        assertEquals("Call with Lucia", dao.rows.single().title)
    }

    @Test
    fun `nothing changes once the session has been asked for`() = runTest {
        dao.rows += note()
        val server = FakeServer(declaredBytes = 40_000)
        val hold = CompletableDeferred<Unit>()
        server.openHold = hold
        val uploader = Uploader(dao) { server }
        val draining = async { uploader.drain() }
        testScheduler.advanceUntilIdle()

        assertEquals(Naming.Sending, uploader.describe("n1", "Too late", true))
        hold.complete(Unit)
        draining.await()

        assertEquals("a note", dao.rows.single().title)
    }

    @Test
    fun `an interrupted upload keeps its name, a refused one can be renamed`() = runTest {
        dao.rows += note(uploadId = "up-1")
        dao.rows += note(id = "n2", uploadId = "up-2").copy(state = OutboxNote.STATE_REFUSED)
        val uploader = Uploader(dao) { null }

        assertEquals(Naming.Sending, uploader.describe("n1", "New", false))
        assertEquals(Naming.Done, uploader.describe("n2", "New", false))
        assertEquals(Naming.Gone, uploader.describe("n3", "New", false))
    }

    @Test
    fun `a session that could not be opened leaves the recording to be named`() = runTest {
        dao.rows += note()
        val server = FakeServer(declaredBytes = 40_000, failWith = BrainError(ProblemDetails(status = 503)))
        val uploader = Uploader(dao) { server }
        uploader.drain()

        assertEquals(Naming.Done, uploader.describe("n1", null, false))
    }

    @Test
    fun `a note named while an earlier one is being sent goes with its new name`() = runTest {
        dao.rows += note()
        val later = folder.newFile("later.ogg").apply { writeBytes(ByteArray(40_000) { 7 }) }
        dao.rows += note(id = "n2").copy(filePath = later.absolutePath)
        val server = FakeServer(declaredBytes = 40_000)
        val hold = CompletableDeferred<Unit>()
        server.openHold = hold
        val uploader = Uploader(dao) { server }
        val draining = async { uploader.drain() }
        testScheduler.advanceUntilIdle()

        assertEquals(Naming.Done, uploader.describe("n2", "Porto", false))
        hold.complete(Unit)
        draining.await()

        assertEquals("Porto", server.declared?.title)
    }

    // -- fakes ---------------------------------------------------------------

    private class FakeServer(
        private val declaredBytes: Long,
        private val existing: String? = null,
        var received: Long = 0,
        private val failWith: BrainError? = null,
    ) : UploadApi {
        var sessionsOpened = 0
        var declared: CreateUploadBody? = null
        /** Keeps the next session unanswered until completed. */
        var openHold: CompletableDeferred<Unit>? = null
        var attempts = 0
        var firstOffset: Long? = null
        var existingStatus = "open"
        var existingExpiresAt = "2999-01-01T00:00:00.000Z"
        /** How many chunks to refuse as the server does for a session that has expired. */
        var chunkRefusals = 0
        val chunkedInto = mutableListOf<String>()
        /** Keeps the next chunk unanswered until completed. */
        var chunkHold: CompletableDeferred<Unit>? = null

        private fun session(id: String, status: String = "open") = UploadSession(
            uploadId = id,
            spaceId = "space-1",
            status = status,
            byteSize = declaredBytes,
            receivedBytes = received,
            maxChunkBytes = 1024 * 1024,
            expiresAt = if (id == existing) existingExpiresAt else "2999-01-01T00:00:00.000Z",
            evidenceId = if (received >= declaredBytes) "ev-1" else null,
        )

        override suspend fun createUpload(body: CreateUploadBody): UploadSession {
            attempts += 1
            declared = body
            openHold?.let { openHold = null; it.await() }
            failWith?.let { throw it }
            sessionsOpened += 1
            received = 0
            return session("up-new")
        }

        override suspend fun uploadStatus(uploadId: String): UploadSession {
            attempts += 1
            failWith?.let { throw it }
            if (uploadId != existing) {
                throw BrainError(ProblemDetails(title = "Not Found", status = 404))
            }
            return session(uploadId, if (uploadId == existing) existingStatus else "open")
        }

        override suspend fun uploadChunk(
            uploadId: String,
            offset: Long,
            chunk: ByteArray,
            length: Int,
        ): UploadSession {
            failWith?.let { throw it }
            val dead = uploadId == existing && existingStatus != "open"
            if (dead || chunkRefusals > 0) {
                if (!dead) chunkRefusals -= 1
                throw BrainError(
                    ProblemDetails(title = "Conflict", status = 409, detail = "Upload session has expired. Start a new one."),
                )
            }
            chunkedInto += uploadId
            chunkHold?.let { chunkHold = null; it.await() }
            if (firstOffset == null) firstOffset = offset
            received = offset + length
            return session(uploadId, if (received >= declaredBytes) "completed" else "open")
        }
    }

    private class FakeDao : OutboxDao {
        val rows = mutableListOf<OutboxNote>()

        private fun update(id: String, change: (OutboxNote) -> OutboxNote) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) rows[index] = change(rows[index])
        }

        override suspend fun insert(note: OutboxNote) { rows += note }
        override suspend fun insertIfAbsent(note: OutboxNote) { if (rows.none { it.id == note.id }) rows += note }
        override fun watchAll(): Flow<List<OutboxNote>> = flowOf(rows)
        override suspend fun pending(): List<OutboxNote> =
            rows.filter { it.state == OutboxNote.STATE_PENDING || it.state == OutboxNote.STATE_SENDING }
        override fun watchPendingCount(): Flow<Int> = flowOf(rows.size)
        override suspend fun markSession(id: String, uploadId: String) =
            update(id) { it.copy(uploadId = uploadId, state = OutboxNote.STATE_SENDING) }
        override suspend fun markProgress(id: String, sent: Long) = update(id) { it.copy(sentBytes = sent) }
        override suspend fun markSent(id: String, evidenceId: String) =
            update(id) { it.copy(state = OutboxNote.STATE_SENT, evidenceId = evidenceId, sentBytes = it.byteSize) }
        override suspend fun markFailure(id: String, state: String, error: String) =
            update(id) { it.copy(state = state, attempts = it.attempts + 1, lastError = error) }
        override suspend fun retry(id: String) = update(id) {
            if (it.state != OutboxNote.STATE_REFUSED) it
            else it.copy(state = OutboxNote.STATE_PENDING, uploadId = null, sentBytes = 0, attempts = 0, lastError = null)
        }
        override suspend fun all(): List<OutboxNote> = rows.toList()
        override suspend fun claim(id: String, accountId: String) = Unit
        override suspend fun setSpace(id: String, spaceId: String) = Unit
        override suspend fun describe(id: String, title: String?, diarize: Boolean) { rows.replaceAll { if (it.id == id) it.copy(title = title, diarize = diarize) else it } }
        override suspend fun clearTitle(id: String) = Unit
        override suspend fun delete(id: String) { rows.removeAll { it.id == id } }
        override suspend fun count(id: String): Int = rows.count { it.id == id }
        override suspend fun setListed(id: String) = Unit
    }
}

class HashTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `hashes a file the same way the server will`() {
        val file = folder.newFile("x").apply { writeText("hello world") }
        // Same digest the object store computes on arrival, so a truncated upload is caught at
        // completion rather than at playback.
        assertEquals(
            "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9",
            sha256Of(file),
        )
    }
}

class ContractSerializationTest {
    @Test
    fun `upload declaration includes the required kind`() {
        val payload = Json { encodeDefaults = false }.encodeToString(
            CreateUploadBody.serializer(),
            CreateUploadBody(
                spaceId = "space-1",
                kind = "audio",
                mediaType = "audio/ogg",
                byteSize = 42,
            ),
        )

        assertTrue(payload.contains("\"kind\":\"audio\""))
    }
}
