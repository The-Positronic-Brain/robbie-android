package org.positronicbrain.robbie.core

import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What is written beside a recording while it has no outbox row. */
@Serializable
data class RecordingNote(
    val accountId: String? = null,
    val spaceId: String,
    val mediaType: String,
    val startedAtEpochMs: Long,
    /** Set when the recorder closed the file properly. */
    val durationMs: Long? = null,
    val title: String? = null,
    val diarize: Boolean = false,
    /** The recorder was told to close the file; it may or may not have finished. */
    val stopping: Boolean = false,
    val missionId: String? = null,
)

/**
 * From a closed microphone to an outbox row, without depending on any screen.
 *
 * Whose the recording is goes to disk before it starts, so a finished file whose process died
 * before the row was written can still be filed for the right person. The row's id is the file's
 * name and is inserted only if absent, so filing twice is harmless.
 */
class FinishedRecordings(
    private val dao: OutboxDao,
    /** The last known spaces of an account, null if it is not known. */
    private val spacesOf: (String) -> List<Space>?,
    /** The length of a closed audio file, null when it is not playable. */
    private val durationOf: (File) -> Long? = { null },
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun sidecar(file: File) = File(file.parentFile, "${file.nameWithoutExtension}.rec")

    private fun write(file: File, note: RecordingNote) {
        val target = sidecar(file)
        val part = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(part).use {
            it.write(json.encodeToString(RecordingNote.serializer(), note).toByteArray())
            it.fd.sync()
        }
        part.renameTo(target)
    }

    private fun read(file: File): RecordingNote? =
        runCatching { json.decodeFromString(RecordingNote.serializer(), sidecar(file).readText()) }.getOrNull()

    private data class Draft(val title: String? = null, val diarize: Boolean = false)

    /** Recordings this process is still working on, with what the person has said about them. */
    private val live = ConcurrentHashMap<String, Draft>()

    /** No disk access: from here on [describe] is remembered and [recover] keeps its hands off. */
    fun open(file: File) {
        live.putIfAbsent(file.absolutePath, Draft())
    }

    /** The title and voices choice as they stand, so that any way of stopping keeps them. */
    fun describe(file: File, title: String?, diarize: Boolean) {
        live.computeIfPresent(file.absolutePath) { _, _ -> Draft(title?.takeIf { it.isNotBlank() }, diarize) }
    }

    private fun RecordingNote.described(file: File): RecordingNote =
        live[file.absolutePath]?.let { copy(title = it.title, diarize = it.diarize) } ?: this

    /** Blocks until the owner is on disk. */
    fun begin(file: File, to: CaptureTarget, mediaType: String, startedAtEpochMs: Long) {
        open(file)
        file.parentFile?.mkdirs()
        write(file, RecordingNote(to.accountId, to.spaceId, mediaType, startedAtEpochMs, missionId = to.missionId))
    }

    /** Written before the recorder is told to stop, so that dying inside the stop loses nothing. */
    fun stopping(file: File) {
        val note = read(file) ?: return
        write(file, note.described(file).copy(stopping = true))
    }

    /** The recorder closed [file]. Blocks until that is on disk. */
    fun finish(file: File, durationMs: Long) {
        val note = read(file) ?: return
        write(file, note.described(file).copy(durationMs = durationMs))
    }

    /** Nothing usable was captured. */
    fun abandon(file: File) {
        live.remove(file.absolutePath)
        file.delete()
        sidecar(file).delete()
    }

    /** Write the row for a finished recording. Returns false when there is nothing to write. */
    suspend fun file(file: File): Boolean {
        val note = read(file) ?: return false
        val duration = note.durationMs ?: return false
        if (!file.exists() || file.length() == 0L) {
            sidecar(file).delete()
            return false
        }
        // Access may have been taken away while the microphone was open.
        val writable = note.accountId?.let(spacesOf)?.writable()
        val refused = writable != null &&
            (writable.isEmpty() || (note.spaceId.isNotEmpty() && writable.none { it.id == note.spaceId }))
        dao.insertIfAbsent(
            OutboxNote(
                id = file.nameWithoutExtension,
                filePath = file.absolutePath,
                mediaType = note.mediaType,
                byteSize = file.length(),
                contentHash = sha256Of(file),
                durationMs = duration,
                spaceId = note.spaceId,
                accountId = note.accountId,
                title = note.title,
                diarize = note.diarize,
                recordedAtEpochMs = note.startedAtEpochMs,
                missionId = note.missionId,
                state = if (refused) OutboxNote.STATE_REFUSED else OutboxNote.STATE_PENDING,
                lastError = if (refused) "Not sent: you can no longer write to that organization." else null,
            ),
        )
        sidecar(file).delete()
        live.remove(file.absolutePath)
        return true
    }

    /**
     * File what a dead process left behind. A closed recording is filed as it is; one cut short
     * is filed up to its last whole page. When not even that can be read it is deleted, unless
     * it died inside the stop, where the file stays. [onInterrupted] says which happened, so
     * the person can be told: true when the audio was kept.
     */
    suspend fun recover(dir: File, onInterrupted: (kept: Boolean) -> Unit = {}): Int {
        var filed = 0
        for (side in dir.listFiles { f -> f.name.endsWith(".rec") }.orEmpty()) {
            val audio = File(dir, "${side.nameWithoutExtension}.ogg")
            if (live.containsKey(audio.absolutePath)) continue
            val note = read(audio)?.takeIf { it.accountId != null } ?: continue
            var cutShort = false
            if (note.durationMs == null) {
                var duration = if (note.stopping && audio.exists()) durationOf(audio) else null
                if (duration == null) {
                    duration = salvageOgg(audio)
                    cutShort = duration != null
                }
                if (duration == null) {
                    if (!note.stopping) {
                        abandon(audio)
                        onInterrupted(false)
                    }
                    continue
                }
                finish(audio, duration)
            }
            if (file(audio)) {
                filed += 1
                if (cutShort) onInterrupted(true)
            }
        }
        return filed
    }
}
