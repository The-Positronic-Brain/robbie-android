package org.positronicbrain.robbie.wearlink

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HeaderTest {
    private val good = WatchNoteHeader(
        id = "0b1c2d3e-aaaa-bbbb-cccc-0123456789ab",
        recordedAtEpochMs = 1_700_000_000_000,
        durationMs = 12_000,
        mediaType = "audio/ogg",
        byteSize = 1000,
        sha256 = "a".repeat(64),
    )

    @Test
    fun `round trips through its wire form`() {
        assertEquals(good, WatchNoteHeader.decode(good.encode()))
    }

    @Test
    fun `uses the documented field names`() {
        val text = good.encode()
        listOf("\"v\":1", "\"recorded_at\"", "\"duration_ms\"", "\"media_type\"", "\"byte_size\"")
            .forEach { assertTrue(it, text.contains(it)) }
    }

    @Test
    fun `rejects foreign or hostile input without throwing`() {
        assertNull(WatchNoteHeader.decode("not json"))
        assertNull(WatchNoteHeader.decode(""))
        assertNull(WatchNoteHeader.decode(good.copy(id = "../../etc/passwd").encode()))
        assertNull(WatchNoteHeader.decode(good.copy(id = "short").encode()))
        assertNull(WatchNoteHeader.decode(good.copy(mediaType = "text/html").encode()))
        assertNull(WatchNoteHeader.decode(good.copy(byteSize = 0).encode()))
        assertNull(WatchNoteHeader.decode(good.copy(byteSize = WatchLink.MAX_BYTES + 1).encode()))
        assertNull(WatchNoteHeader.decode(good.copy(sha256 = "xyz").encode()))
        assertNull(WatchNoteHeader.decode(good.copy(version = 2).encode()))
    }

    @Test
    fun `ack payload carries the id`() {
        assertEquals(good.id, WatchLink.ackedId(WatchLink.ackPayload(good.id)))
    }
}

class FrameTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `header then audio, exactly`() {
        val audio = folder.newFile("a.ogg").apply { writeBytes(ByteArray(500) { it.toByte() }) }
        val header = WatchNoteHeader(
            id = "frame-test-0001", recordedAtEpochMs = 5, durationMs = 6,
            mediaType = "audio/ogg", byteSize = 500, sha256 = sha256Hex(audio),
        )
        val wire = ByteArrayOutputStream().also { WatchFrame.write(it, header, audio) }.toByteArray()

        val input = ByteArrayInputStream(wire)
        assertEquals(header, WatchFrame.readHeader(input))
        assertEquals(500, input.available())
    }

    @Test
    fun `garbage is not a header`() {
        assertNull(WatchFrame.readHeader(ByteArrayInputStream(byteArrayOf(1, 2, 3))))
    }
}

class QueueTest {
    @get:Rule val folder = TemporaryFolder()

    private fun queue() = WatchQueue(File(folder.root, "q"))

    private fun record(q: WatchQueue, id: String, bytes: Int, now: Long): WatchQueue.Entry? {
        val (_, file) = q.newRecording(id)
        file.writeBytes(ByteArray(bytes) { 3 })
        return q.commit(id, file, durationMs = 1_000, mediaType = "audio/ogg", now = now)
    }

    @Test
    fun `a committed recording is queued with its measured size and digest`() {
        val q = queue()
        val entry = record(q, "note-aaaa-0001", 300, now = 10_000)!!
        assertEquals(300, entry.header.byteSize)
        assertEquals(sha256Hex(entry.audio), entry.header.sha256)
        assertEquals(9_000, entry.header.recordedAtEpochMs)
        assertEquals(1, q.count())
    }

    @Test
    fun `an empty recording is discarded, not queued`() {
        val q = queue()
        assertNull(record(q, "note-aaaa-0002", 0, now = 1))
        assertEquals(0, q.count())
    }

    @Test
    fun `oldest first`() {
        val q = queue()
        record(q, "note-bbbb-0002", 10, now = 50_000)
        record(q, "note-bbbb-0001", 10, now = 20_000)
        assertEquals(listOf("note-bbbb-0001", "note-bbbb-0002"), q.pending().map { it.header.id })
    }

    @Test
    fun `sweep removes crash debris but keeps queued notes and the active recording`() {
        val q = queue()
        record(q, "note-cccc-0001", 10, now = 1)
        val dir = File(folder.root, "q")
        File(dir, "note-cccc-0002.ogg").writeBytes(ByteArray(5)) // audio without a header
        File(dir, "note-cccc-0003.rec").writeBytes(ByteArray(5)) // stale recording
        File(dir, "note-cccc-0004.rec").writeBytes(ByteArray(5)) // the live one

        q.sweep(activeId = "note-cccc-0004")

        assertEquals(listOf("note-cccc-0001"), q.pending().map { it.header.id })
        assertFalse(File(dir, "note-cccc-0002.ogg").exists())
        assertFalse(File(dir, "note-cccc-0003.rec").exists())
        assertTrue(File(dir, "note-cccc-0004.rec").exists())
    }

    @Test
    fun `remove ignores ids that are not file-name safe`() {
        val q = queue()
        record(q, "note-dddd-0001", 10, now = 1)
        q.remove("../q/note-dddd-0001")
        assertEquals(1, q.count())
        q.remove("note-dddd-0001")
        assertEquals(0, q.count())
    }

    @Test
    fun `flush deletes only what the phone acknowledged and stops at the first failure`() = runTest {
        val q = queue()
        record(q, "note-eeee-0001", 10, now = 1_000)
        record(q, "note-eeee-0002", 10, now = 2_000)
        record(q, "note-eeee-0003", 10, now = 3_000)
        val attempted = mutableListOf<String>()

        val left = flushQueue(q) { entry ->
            attempted += entry.header.id
            if (entry.header.id.endsWith("0001")) SendOutcome.ACKED else SendOutcome.FAILED
        }

        assertEquals(listOf("note-eeee-0001", "note-eeee-0002"), attempted)
        assertEquals(2, left)
        assertEquals(listOf("note-eeee-0002", "note-eeee-0003"), q.pending().map { it.header.id })
    }

    @Test
    fun `no phone leaves everything queued`() = runTest {
        val q = queue()
        record(q, "note-ffff-0001", 10, now = 1)
        assertEquals(1, flushQueue(q) { SendOutcome.NO_PHONE })
    }
}

class InboxTest {
    @get:Rule val folder = TemporaryFolder()

    private fun inbox() = WatchInbox(File(folder.root, "in"))

    private fun note(bytes: ByteArray, id: String = "inbox-aaaa-0001"): Pair<WatchNoteHeader, ByteArray> {
        val file = folder.newFile().apply { writeBytes(bytes) }
        return WatchNoteHeader(
            id = id, recordedAtEpochMs = 1, durationMs = 2, mediaType = "audio/ogg",
            byteSize = bytes.size.toLong(), sha256 = sha256Hex(file),
        ) to bytes
    }

    @Test
    fun `stores a verified note`() {
        val inbox = inbox()
        val (header, bytes) = note(ByteArray(2000) { it.toByte() })
        assertEquals(WatchInbox.Result.Stored, inbox.receive(header, ByteArrayInputStream(bytes)) { false })
        assertEquals(listOf(header.id), inbox.waiting().map { it.header.id })
        assertEquals(2000, inbox.waiting().single().audio.length())
    }

    @Test
    fun `a retry of the same id is acknowledged but stored once`() {
        val inbox = inbox()
        val (header, bytes) = note(ByteArray(100) { 9 })
        inbox.receive(header, ByteArrayInputStream(bytes)) { false }

        val again = ByteArrayInputStream(bytes)
        assertEquals(WatchInbox.Result.Duplicate, inbox.receive(header, again) { false })
        assertEquals(0, again.available()) // consumed, so the sender is not left blocked
        assertEquals(1, inbox.waiting().size)
    }

    @Test
    fun `an id already further along is a duplicate`() {
        val inbox = inbox()
        val (header, bytes) = note(ByteArray(100) { 9 })
        assertEquals(
            WatchInbox.Result.Duplicate,
            inbox.receive(header, ByteArrayInputStream(bytes)) { it == header.id },
        )
        assertTrue(inbox.waiting().isEmpty())
    }

    @Test
    fun `a truncated transfer is rejected and leaves nothing behind`() {
        val inbox = inbox()
        val (header, bytes) = note(ByteArray(1000) { 1 })
        val result = inbox.receive(header, ByteArrayInputStream(bytes.copyOf(400))) { false }
        assertTrue(result is WatchInbox.Result.Rejected)
        assertTrue(inbox.waiting().isEmpty())
        assertFalse(File(folder.root, "in/${header.id}.part").exists())
    }

    @Test
    fun `corrupt bytes are rejected`() {
        val inbox = inbox()
        val (header, bytes) = note(ByteArray(1000) { 1 })
        val bad = bytes.copyOf().also { it[10] = 99 }
        assertTrue(inbox.receive(header, ByteArrayInputStream(bad)) { false } is WatchInbox.Result.Rejected)
        assertNotNull(inbox.receive(header, ByteArrayInputStream(bytes)) { false })
        assertEquals(1, inbox.waiting().size)
    }

    @Test
    fun `release forgets a note`() {
        val inbox = inbox()
        val (header, bytes) = note(ByteArray(10) { 1 })
        inbox.receive(header, ByteArrayInputStream(bytes)) { false }
        inbox.release(header.id)
        assertTrue(inbox.waiting().isEmpty())
        assertFalse(inbox.has(header.id))
    }

    @Test
    fun `a header without an owner mark is still read, and a mark survives the trip`() {
        val old = """{"v":1,"id":"watch-note-0001","recorded_at":1,"duration_ms":1,""" +
            """"media_type":"audio/ogg","byte_size":1,"sha256":"${"a".repeat(64)}"}"""
        val header = WatchNoteHeader.decode(old)!!
        assertEquals(null, header.ownerTag)
        assertEquals("mark-1", WatchNoteHeader.decode(header.copy(ownerTag = "mark-1").encode())!!.ownerTag)
    }

    @Test
    fun `the watch takes a mark only when there is exactly one`() {
        assertEquals("a", WatchLink.ownerTagFrom(listOf("a", "a", "")))
        assertEquals(null, WatchLink.ownerTagFrom(listOf("")))
        assertEquals(null, WatchLink.ownerTagFrom(emptyList()))
        assertEquals(null, WatchLink.ownerTagFrom(listOf("a", "b")))
    }
}
