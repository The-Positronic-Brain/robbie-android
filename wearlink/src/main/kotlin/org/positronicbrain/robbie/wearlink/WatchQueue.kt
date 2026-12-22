package org.positronicbrain.robbie.wearlink

import java.io.File
import java.util.UUID

/**
 * The watch's transfer queue: a directory, nothing else.
 *
 * For each note `<id>.ogg` is the audio and `<id>.json` is its [WatchNoteHeader]. The header is
 * written last, by atomic rename, so a note is *queued* exactly when its header exists — a crash
 * mid-commit leaves an audio file with no header, which is ignored and swept, never half-sent.
 * A recording in progress is `<id>.rec`.
 */
class WatchQueue(private val dir: File) {

    init {
        dir.mkdirs()
    }

    data class Entry(val header: WatchNoteHeader, val audio: File)

    /** Where a new recording is written; not queued until [commit]. */
    fun newRecording(id: String = UUID.randomUUID().toString()): Pair<String, File> =
        id to File(dir, "$id.rec")

    /**
     * Queue a finished recording. Returns null (and removes the file) when it is empty.
     */
    fun commit(
        id: String,
        recording: File,
        durationMs: Long,
        mediaType: String,
        now: Long = System.currentTimeMillis(),
        /** The phone's mark at the time of recording; see [WatchLink.PATH_OWNER_TAG]. */
        ownerTag: String? = null,
    ): Entry? {
        if (!recording.exists() || recording.length() == 0L) {
            recording.delete()
            return null
        }
        val audio = File(dir, "$id.ogg")
        if (!recording.renameTo(audio)) return null
        val header = WatchNoteHeader(
            id = id,
            recordedAtEpochMs = now - durationMs,
            durationMs = durationMs,
            mediaType = mediaType,
            byteSize = audio.length(),
            sha256 = sha256Hex(audio),
            ownerTag = ownerTag,
        )
        if (header.problem() != null) {
            audio.delete()
            return null
        }
        val tmp = File(dir, "$id.json.tmp")
        tmp.writeText(header.encode())
        if (!tmp.renameTo(File(dir, "$id.json"))) {
            tmp.delete()
            return null
        }
        return Entry(header, audio)
    }

    /** Queued notes, oldest first. Entries whose audio vanished are dropped. */
    fun pending(): List<Entry> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { meta ->
                val header = WatchNoteHeader.decode(runCatching { meta.readText() }.getOrDefault(""))
                val audio = header?.let { File(dir, "${it.id}.ogg") }
                when {
                    header == null || audio == null -> { meta.delete(); null }
                    !audio.exists() -> { meta.delete(); null }
                    else -> Entry(header, audio)
                }
            }
            .sortedBy { it.header.recordedAtEpochMs }

    fun count(): Int = pending().size

    /** Called only after the phone acknowledged the note. */
    fun remove(id: String) {
        if (!WatchLink.isValidId(id)) return
        File(dir, "$id.json").delete()
        File(dir, "$id.ogg").delete()
    }

    /**
     * Delete debris from a crash: unfinished `.rec` files and audio with no header. Skips
     * [activeId], the recording in progress, if any.
     */
    fun sweep(activeId: String? = null) {
        dir.listFiles()?.forEach { f ->
            val base = f.name.substringBefore('.')
            if (base == activeId) return@forEach
            val orphan = when {
                f.name.endsWith(".rec") || f.name.endsWith(".tmp") -> true
                f.name.endsWith(".ogg") -> !File(dir, "$base.json").exists()
                else -> false
            }
            if (orphan) f.delete()
        }
    }
}

/** Result of one attempt to hand a note over. */
enum class SendOutcome { ACKED, NO_PHONE, FAILED }

/** The Data Layer, behind an interface so the queue logic is testable without a watch. */
fun interface NoteTransport {
    suspend fun send(entry: WatchQueue.Entry): SendOutcome
}

/**
 * Offer queued notes to the phone, oldest first, deleting each only once acknowledged.
 * Stops at the first failure: the next note would meet the same problem, and the caller
 * retries later. Returns how many notes are still queued.
 */
suspend fun flushQueue(queue: WatchQueue, transport: NoteTransport): Int {
    for (entry in queue.pending()) {
        when (transport.send(entry)) {
            SendOutcome.ACKED -> queue.remove(entry.header.id)
            SendOutcome.NO_PHONE, SendOutcome.FAILED -> break
        }
    }
    return queue.count()
}
