package org.positronicbrain.robbie.core

import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.positronicbrain.robbie.wearlink.WatchInbox
import org.positronicbrain.robbie.wearlink.WatchNoteHeader
import org.positronicbrain.robbie.wearlink.sha256Hex

class WatchHandoffTest {
    @get:Rule val folder = TemporaryFolder()

    private val dao = Dao()
    private lateinit var inbox: WatchInbox
    private val recordings get() = File(folder.root, "recordings")

    private fun arrive(id: String, bytes: ByteArray = ByteArray(64) { 5 }): WatchNoteHeader {
        val file = folder.newFile().apply { writeBytes(bytes) }
        val header = WatchNoteHeader(
            id = id, recordedAtEpochMs = 1_700_000_000_000, durationMs = 4_000,
            mediaType = "audio/ogg", byteSize = bytes.size.toLong(), sha256 = sha256Hex(file),
        )
        inbox.receive(header, ByteArrayInputStream(bytes)) { false }
        return header
    }

    private fun handoff(space: String?) =
        WatchHandoff(inbox, recordings, dao) { space?.let { CaptureTarget("account-1", it) } }

    private fun setUp() { inbox = WatchInbox(File(folder.root, "inbox")) }

    @Test
    fun `a watch note becomes an ordinary outbox row`() = runTest {
        setUp()
        val header = arrive("handoff-aaaa-0001")

        assertEquals(1, handoff("space-1").adopt())

        val row = dao.rows.single()
        assertEquals(header.id, row.id)
        assertEquals("space-1", row.spaceId)
        assertEquals(OutboxNote.STATE_PENDING, row.state)
        assertEquals(header.sha256, row.contentHash)
        assertEquals(header.recordedAtEpochMs, row.recordedAtEpochMs)
        assertEquals(sha256Of(File(row.filePath)), row.contentHash)
        assertTrue(inbox.waiting().isEmpty())
    }

    @Test
    fun `without a known space the note stays safely in the inbox`() = runTest {
        setUp()
        arrive("handoff-aaaa-0002")

        assertEquals(0, handoff(null).adopt())
        assertTrue(dao.rows.isEmpty())
        assertEquals(1, inbox.waiting().size)

        assertEquals(1, handoff("space-1").adopt())
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun `adopting twice queues once`() = runTest {
        setUp()
        arrive("handoff-aaaa-0003")
        handoff("space-1").adopt()
        handoff("space-1").adopt()
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun `a retry after upload is recognised from the outbox`() = runTest {
        setUp()
        val header = arrive("handoff-aaaa-0004")
        val h = handoff("space-1")
        h.adopt()
        dao.rows[0] = dao.rows[0].copy(state = OutboxNote.STATE_SENT)

        assertTrue(h.isKnown(header.id))
        val result = inbox.receive(header, ByteArrayInputStream(ByteArray(64) { 5 })) { runBlockingKnown(h, it) }
        assertEquals(WatchInbox.Result.Duplicate, result)
        assertFalse(inbox.has(header.id))
    }

    @Test
    fun `a kill before the row commits keeps the note, and the retry makes one row`() = runTest {
        setUp()
        val header = arrive("handoff-aaaa-0005")
        dao.dies = "before"
        assertTrue(runCatching { handoff("space-1").adopt() }.isFailure)

        // The watch may have deleted its copy: this one must still be there.
        assertTrue(dao.rows.isEmpty())
        assertEquals(header.sha256, sha256Hex(inbox.waiting().single().audio))
        assertTrue(File(recordings, "${header.id}.ogg").exists())

        dao.dies = null
        assertEquals(1, handoff("space-1").adopt())
        assertEquals(header.sha256, sha256Of(File(dao.rows.single().filePath)))
        assertTrue(inbox.waiting().isEmpty())
    }

    @Test
    fun `a kill after the row commits does not queue it twice`() = runTest {
        setUp()
        arrive("handoff-aaaa-0006")
        dao.dies = "after"
        assertTrue(runCatching { handoff("space-1").adopt() }.isFailure)
        assertEquals(1, inbox.waiting().size)

        dao.dies = null
        assertEquals(0, handoff("space-1").adopt())
        assertEquals(1, dao.rows.size)
        assertTrue(inbox.waiting().isEmpty())
    }

    @Test
    fun `a deleted watch note offered again is not queued again`() = runTest {
        setUp()
        val header = arrive("handoff-aaaa-0007")
        val h = handoff("space-1")
        h.adopt()
        Uploader(dao) { null }.delete(header.id)

        assertTrue(h.isKnown(header.id))
        arrive("handoff-aaaa-0007")
        assertEquals(0, h.adopt())
        assertTrue(dao.rows.isEmpty())
    }

    private fun runBlockingKnown(h: WatchHandoff, id: String) =
        kotlinx.coroutines.runBlocking { h.isKnown(id) }

    private class Dao : OutboxDao {
        val rows = mutableListOf<OutboxNote>()
        override suspend fun insert(note: OutboxNote) { rows += note }
        /** Where the process is killed around the commit: "before", "after" or not at all. */
        var dies: String? = null
        override suspend fun insertIfAbsent(note: OutboxNote) {
            check(dies != "before")
            if (rows.none { it.id == note.id }) rows += note
            check(dies != "after")
        }
        override fun watchAll(): Flow<List<OutboxNote>> = flowOf(rows)
        override suspend fun pending(): List<OutboxNote> = rows.filter { it.state == OutboxNote.STATE_PENDING }
        override fun watchPendingCount(): Flow<Int> = flowOf(rows.size)
        override suspend fun markSession(id: String, uploadId: String) = Unit
        override suspend fun markProgress(id: String, sent: Long) = Unit
        override suspend fun markSent(id: String, evidenceId: String) = Unit
        override suspend fun markFailure(id: String, state: String, error: String) = Unit
        override suspend fun retry(id: String) = Unit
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
