package org.positronicbrain.robbie.core

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A note the server no longer has leaves the phone, with everything that speaks of it. */
class EraseTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `rows, audio, queued words and cached copies go, and nothing else`() = runTest {
        val audio = folder.newFile("n1.ogg")
        val rows = linkedMapOf(
            "n1" to row("n1", audio.path, "ev-1"),
            "n2" to row("n2", folder.newFile("n2.ogg").path, "ev-2"),
        )
        val outbox = object : OutboxDao by stub(OutboxDao::class.java) {
            override suspend fun all() = rows.values.toList()
            override suspend fun delete(id: String) { rows.remove(id) }
        }
        val about = transcriptCorrectionCommand("s", "ev-1", listOf(TranscriptPatch(id = "seg", content = "x")))
        val written = textCaptureCommand("s", "words", "").copy(evidenceId = "ev-1")
        val other = transcriptCorrectionCommand("s", "ev-2", listOf(TranscriptPatch(id = "seg", content = "y")))
        val queue = mutableListOf(about, written, other)
        val commands = object : CommandDao by stub(CommandDao::class.java) {
            override suspend fun all() = queue.toList()
            override suspend fun delete(id: String) { queue.removeAll { it.clientCommandId == id } }
        }
        val forgotten = mutableListOf<String>()
        val cacheDao = object : CacheDao by stub(CacheDao::class.java) {
            override suspend fun deleteNoteItem(accountId: String, id: String) { forgotten += "item:$id" }
            override suspend fun deleteNote(id: String) { forgotten += "note:$id" }
            override suspend fun deleteTranscript(id: String) { forgotten += "transcript:$id" }
            override suspend fun clearNotifications() { forgotten += "inbox" }
        }

        eraseFromPhone("ev-1", outbox, commands, NoteCache(cacheDao), "ines")

        assertEquals(listOf("n2"), rows.keys.toList())
        assertFalse(audio.exists())
        assertEquals(listOf(other), queue)
        assertEquals(listOf("item:ev-1", "note:ev-1", "transcript:ev-1", "inbox"), forgotten)
    }

    private fun row(id: String, path: String, evidenceId: String) = OutboxNote(
        id = id, filePath = path, mediaType = "audio/ogg", byteSize = 1, contentHash = "h", durationMs = 1,
        spaceId = "s", title = null, diarize = false, recordedAtEpochMs = 0,
        state = OutboxNote.STATE_SENT, evidenceId = evidenceId,
    )

    @Suppress("UNCHECKED_CAST")
    private fun <T> stub(type: Class<T>): T = java.lang.reflect.Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(type),
    ) { _, method, _ -> error(method.name) } as T
}
