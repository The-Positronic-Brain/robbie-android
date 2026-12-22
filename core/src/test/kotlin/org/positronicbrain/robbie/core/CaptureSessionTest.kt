package org.positronicbrain.robbie.core

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
/** The order of events around the microphone, and what a dead process leaves behind. */
class CaptureSessionTest {
    @get:Rule val folder = TemporaryFolder()

    private val dao = Dao()
    private val events = mutableListOf<String>()
    private val spaces = listOf(Space("porto", "Porto", "project", "editor"))
    private val to = CaptureTarget("ines", "porto")

    private fun sidecar(file: File) = File(file.parentFile, "${file.nameWithoutExtension}.rec")

    private inner class Mic : CaptureSession.Microphone {
        override fun start(file: File): Boolean {
            // The owner is on disk before the first sample.
            assertEquals("main", thread)
            assertTrue("\"accountId\":\"ines\"" in sidecar(file).readText())
            file.writeBytes(ByteArray(8) { 1 })
            events += "mic on ${file.nameWithoutExtension}"
            current = file
            return true
        }

        private var current: File? = null

        override fun stop(): Boolean {
            assertEquals("recorder", thread)
            assertTrue("\"stopping\":true" in sidecar(current!!).readText())
            assertTrue(dao.rows.none { it.id == current!!.nameWithoutExtension })
            events += "mic off ${current!!.nameWithoutExtension}"
            return true
        }
    }

    private val listener = CaptureSession.Listener { events += "idle after ${dao.rows.size} row(s)" }

    /** Says which dispatcher the code it runs is on. */
    private inner class Named(private val name: String, private val inner: CoroutineDispatcher) :
        CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = inner.dispatch(context) {
            thread = name
            block.run()
        }
    }

    private var thread = "main"
    private val recordings = FinishedRecordings(dao, { spaces })
    private var time = 0L

    private fun TestScope.session() = StandardTestDispatcher(testScheduler).let { test ->
        CaptureSession(
            recordings, CoroutineScope(Named("main", test)), Named("io", test), Named("recorder", test),
            { time }, onFiled = { events += "filed" },
        )
    }

    private fun audio(name: String) = File(folder.root, "$name.ogg")

    /** A press of the record control, as the phone wires it. */
    private fun CaptureSession.press(name: String, title: String? = null, diarize: Boolean = false) =
        tap(title, diarize) {
            events += "asked $name"
            request(audio(name), to, "audio/ogg", 500)
        }

    @Test
    fun `any stop keeps the title and voices choice typed while recording`() = runTest {
        val session = session()
        session.press("a")
        session.begin(Mic(), listener)
        session.describe("Call with Mariana", true)
        advanceUntilIdle()
        time = 900
        // An unpair stops with nothing in hand.
        session.stop()
        advanceUntilIdle()

        val row = dao.rows.single()
        assertEquals("Call with Mariana", row.title)
        assertTrue(row.diarize)
        assertEquals(900, row.durationMs)
        assertEquals("ines" to "porto", row.accountId to row.spaceId)
    }

    @Test
    fun `voices chosen before recording survive a stop that says nothing`() = runTest {
        val session = session()
        session.press("a", diarize = true)
        session.begin(Mic(), listener)
        advanceUntilIdle()
        session.stop()
        advanceUntilIdle()

        assertTrue(dao.rows.single().diarize)
    }

    @Test
    fun `closing runs off the main thread and ends with the row, then the events`() = runTest {
        val session = session()
        session.press("a")
        session.begin(Mic(), listener)
        advanceUntilIdle()
        session.stop()
        session.stop()
        thread = "main"
        assertTrue("nothing closes on the caller", "mic off a" !in events)
        advanceUntilIdle()

        assertEquals(listOf("asked a", "mic on a", "mic off a", "idle after 1 row(s)", "filed"), events)
    }

    @Test
    fun `a tap while starting means stop and the microphone stays shut`() = runTest {
        val session = session()
        session.press("a")
        assertEquals(CapturePhase.STARTING, session.phase)
        // Before whatever keeps the process alive has even arrived.
        session.press("b")
        assertEquals(CapturePhase.CLOSING, session.phase)
        session.press("c")
        session.begin(Mic(), listener)
        advanceUntilIdle()

        assertEquals(listOf("asked a", "idle after 0 row(s)"), events)
        assertFalse(sidecar(audio("a")).exists())
        assertEquals(CapturePhase.IDLE, session.phase)
    }

    @Test
    fun `a tap while closing is ignored and starts no second take`() = runTest {
        val session = session()
        session.press("a")
        session.begin(Mic(), listener)
        advanceUntilIdle()
        assertEquals(CapturePhase.RECORDING, session.phase)
        session.press("b")
        assertEquals(CapturePhase.CLOSING, session.phase)
        session.press("c")
        assertFalse(session.request(audio("d"), to, "audio/ogg", 500))
        advanceUntilIdle()

        assertEquals(listOf("asked a"), events.filter { it.startsWith("asked") })
        assertEquals(listOf("a"), dao.rows.map { it.id })
        assertEquals(CapturePhase.IDLE, session.phase)
    }

    @Test
    fun `an old keeper going away does not stop the next take`() = runTest {
        val session = session()
        session.press("a")
        session.release(listener)
        assertEquals(CapturePhase.STARTING, session.phase)
    }

    @Test
    fun `a process that died inside the stop loses nothing that is playable`() = runTest {
        val dir = folder.newFolder("recordings")
        fun left(name: String, stop: Boolean): File {
            val file = File(dir, "$name.ogg")
            recordings.begin(file, to, "audio/ogg", 500)
            recordings.describe(file, "Porto", false)
            file.writeBytes(ByteArray(8) { 1 })
            if (stop) recordings.stopping(file)
            return file
        }
        left("closed", stop = true)
        left("broken", stop = true)
        left("open", stop = false)
        // This process is still on them.
        assertEquals(0, recordings.recover(dir))

        val after = FinishedRecordings(dao, { spaces }) { if (it.name == "broken.ogg") null else 1234L }
        assertEquals(1, after.recover(dir))
        val row = dao.rows.single()
        assertEquals("closed", row.id)
        assertEquals(1234, row.durationMs)
        assertEquals("Porto", row.title)
        assertTrue(File(dir, "broken.ogg").exists())
        assertNull(dao.rows.firstOrNull { it.id == "open" })
    }

    @Test
    fun `writes leave the calling thread in order and can be waited for`() = runBlocking {
        val release = CountDownLatch(1)
        val written = mutableListOf<Pair<String, Thread>>()
        val thread = Executors.newSingleThreadExecutor()
        val writer = DurableWriter(thread) {
            release.await()
            written += it to Thread.currentThread()
        }

        writer.write("first")
        writer.write("second")
        // Returned already, with nothing on disk yet.
        assertTrue(written.isEmpty())
        release.countDown()
        writer.durable()

        assertEquals(listOf("first", "second"), written.map { it.first })
        assertFalse(written.any { it.second === Thread.currentThread() })
        thread.shutdown()
    }

    private class Dao : OutboxDao {
        val rows = mutableListOf<OutboxNote>()
        override suspend fun insert(note: OutboxNote) { rows += note }
        override suspend fun insertIfAbsent(note: OutboxNote) { if (rows.none { it.id == note.id }) rows += note }
        override fun watchAll(): Flow<List<OutboxNote>> = flowOf(rows)
        override suspend fun pending(): List<OutboxNote> = rows.toList()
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
