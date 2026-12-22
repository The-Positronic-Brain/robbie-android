package org.positronicbrain.robbie.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.positronicbrain.robbie.wearlink.WatchInbox
import org.positronicbrain.robbie.wearlink.WatchQueue

/**
 * Notes recorded on the watch, joining the outbox exactly like a phone-recorded one.
 *
 * The watch's note id becomes the [OutboxNote] primary key, so the outbox itself is the
 * deduplication record: a retry from the watch finds the row (queued or already sent) and is
 * acknowledged without being queued again. Uploading is then the ordinary [Uploader] path —
 * there is no second upload implementation.
 *
 * [target] is the one thing the phone may not know yet (never paired, or not yet synced).
 * Until it does, notes stay in the [WatchInbox], durable and already
 * acknowledged to the watch, and [adopt] is simply tried again later.
 */
class WatchHandoff(
    private val inbox: WatchInbox,
    private val recordingsDir: File,
    private val dao: OutboxDao,
    /** True for a note whose owner mark says nothing; see [unowned]. */
    private val byNobody: (ownerTag: String?) -> Boolean = { false },
    /** By the mark the watch stored with the note, never by its clock. */
    private val target: suspend (ownerTag: String?) -> CaptureTarget?,
) {
    /** Adopting from two places at once must not queue a note twice. */
    private val lock = Mutex()

    /** A waiting note nobody can be assumed to have made: when and how long, nothing else. */
    data class Unowned(val id: String, val recordedAtEpochMs: Long, val durationMs: Long)

    fun unowned(): List<Unowned> = inbox.waiting()
        .map { it.header }
        .filter { byNobody(it.ownerTag) }
        .map { Unowned(it.id, it.recordedAtEpochMs, it.durationMs) }

    /** "This is mine": queue one unowned note for [to]. */
    suspend fun claim(id: String, to: CaptureTarget): Boolean = lock.withLock {
        val entry = inbox.waiting().firstOrNull { it.header.id == id && byNobody(it.header.ownerTag) }
            ?: return false
        queue(entry, to)
    }

    suspend fun discard(id: String) = lock.withLock {
        if (unowned().any { it.id == id }) inbox.release(id)
    }

    suspend fun isKnown(id: String): Boolean = dao.count(id) > 0 || erasedMarker(recordingsDir, id).exists()

    /** Move every waiting note with a known owner into the outbox. Returns how many were queued. */
    suspend fun adopt(): Int = lock.withLock {
        var queued = 0
        for (entry in inbox.waiting()) {
            val header = entry.header
            if (isKnown(header.id)) {
                inbox.release(header.id)
                continue
            }
            val to = target(header.ownerTag) ?: continue
            if (queue(entry, to)) queued += 1
        }
        queued
    }

    private suspend fun queue(entry: WatchQueue.Entry, to: CaptureTarget): Boolean {
        val header = entry.header
        if (isKnown(header.id)) {
            inbox.release(header.id)
            return false
        }
        // Copied, not moved: the watch may have deleted its own, so the inbox keeps this one
        // until the row is committed. A copy left by an interrupted try is simply replaced.
        val file = File(recordingsDir, "${header.id}.ogg")
        withContext(Dispatchers.IO) { copyDurably(entry.audio, file) }
        dao.insertIfAbsent(
            OutboxNote(
                id = header.id,
                filePath = file.absolutePath,
                mediaType = header.mediaType,
                byteSize = header.byteSize,
                // Verified on arrival against the watch's digest; the same SHA-256.
                contentHash = header.sha256,
                durationMs = header.durationMs,
                spaceId = to.spaceId,
                accountId = to.accountId,
                title = null,
                diarize = false,
                recordedAtEpochMs = header.recordedAtEpochMs,
            ),
        )
        inbox.release(header.id)
        return true
    }

    private fun copyDurably(from: File, to: File) {
        to.parentFile?.mkdirs()
        val part = File(to.parentFile, "${to.name}.part")
        from.inputStream().use { input ->
            FileOutputStream(part).use {
                input.copyTo(it)
                it.fd.sync()
            }
        }
        if (!part.renameTo(to)) throw IOException("Could not store the watch recording.")
    }
}
