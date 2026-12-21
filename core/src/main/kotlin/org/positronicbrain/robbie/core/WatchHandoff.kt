package org.positronicbrain.robbie.core

import java.io.File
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
 * `spaceId` is the one thing the phone may not know yet (never paired, or no signal and
 * nothing cached). Until it does, notes stay in the [WatchInbox], durable and already
 * acknowledged to the watch, and [adopt] is simply tried again later.
 */
class WatchHandoff(
    private val inbox: WatchInbox,
    private val recordingsDir: File,
    private val dao: OutboxDao,
    private val spaceId: suspend () -> String?,
) {
    suspend fun isKnown(id: String): Boolean = dao.count(id) > 0

    /** Move every waiting note into the outbox. Returns how many were queued. */
    suspend fun adopt(): Int {
        val waiting = inbox.waiting()
        if (waiting.isEmpty()) return 0
        recordingsDir.mkdirs()

        var queued = 0
        var space: String? = null
        for (entry in waiting) {
            val header = entry.header
            if (dao.count(header.id) > 0) {
                inbox.release(header.id)
                continue
            }
            space = space ?: spaceId() ?: return queued
            val target = File(recordingsDir, "${header.id}.ogg")
            if (!entry.audio.renameTo(target)) {
                entry.audio.copyTo(target, overwrite = true)
                entry.audio.delete()
            }
            dao.insert(
                OutboxNote(
                    id = header.id,
                    filePath = target.absolutePath,
                    mediaType = header.mediaType,
                    byteSize = header.byteSize,
                    // Verified on arrival against the watch's digest; the same SHA-256.
                    contentHash = header.sha256,
                    durationMs = header.durationMs,
                    spaceId = space,
                    title = null,
                    diarize = false,
                    recordedAtEpochMs = header.recordedAtEpochMs,
                ),
            )
            inbox.release(header.id)
            queued += 1
        }
        return queued
    }
}
