package org.positronicbrain.robbie.core

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Draining the outbox (spec §17.2, §17.3).
 *
 * One note at a time, in the order it was recorded, resuming rather than restarting. The
 * sequence for each is: make sure a session exists, ask the server how far it got, send what
 * is missing from that offset, and stop.
 *
 * Asking the server is the step that is easy to skip and expensive to have skipped. A phone
 * that trusts its own `sentBytes` will re-send a chunk whose response was lost — harmless,
 * because offsets are explicit — but will also *skip* a chunk it believed it sent when the
 * request never arrived, and that produces a truncated recording the server accepts as
 * complete only because the size matched. The digest catches it at completion; asking first
 * means it never happens.
 */
class Uploader(
    private val dao: OutboxDao,
    /** The signed-in account: only its recordings are ever sent. */
    private val accountFor: () -> String? = { null },
    private val clientFor: () -> UploadApi?,
) {

    data class Result(val sent: Int, val refused: Int, val deferred: Int)

    suspend fun drain(): Result {
        val client = clientFor() ?: return Result(0, 0, 0)
        var sent = 0
        var refused = 0
        var deferred = 0

        val account = accountFor()
        for (note in dao.pending().filter { it.accountId == account && it.spaceId.isNotEmpty() }) {
            when (send(client, note)) {
                Outcome.SENT -> sent += 1
                Outcome.REFUSED -> refused += 1
                // This note's own trouble: it waits for the next run, the others go now.
                Outcome.SKIPPED -> deferred += 1
                // Stop at the first network failure. The next note would fail the same way, and
                // WorkManager will bring the whole queue back when the network returns.
                Outcome.DEFERRED -> { deferred += 1; return Result(sent, refused, deferred) }
            }
        }
        return Result(sent, refused, deferred)
    }

    private enum class Outcome { SENT, REFUSED, DEFERRED, SKIPPED }

    private suspend fun send(client: UploadApi, note: OutboxNote): Outcome {
        val file = File(note.filePath)
        if (!file.exists()) {
            // The recording is gone — cleared by the OS, or deleted by someone. There is
            // nothing to send and nothing a retry would recover.
            dao.markFailure(note.id, OutboxNote.STATE_REFUSED, "The recording is no longer on this device.")
            return Outcome.REFUSED
        }

        return try {
            deliver(client, note, file)
        } catch (error: BrainError) {
            if (error.retryable) {
                dao.markFailure(note.id, OutboxNote.STATE_PENDING, error.message.orEmpty())
                Outcome.DEFERRED
            } else {
                // The server's considered answer. Repeating it forever only drains the battery,
                // and the recording stays on the device so the reason can be shown and acted on.
                dao.markFailure(note.id, OutboxNote.STATE_REFUSED, error.message.orEmpty())
                Outcome.REFUSED
            }
        } catch (error: Exception) {
            dao.markFailure(note.id, OutboxNote.STATE_PENDING, error.message ?: "The upload could not be sent.")
            Outcome.DEFERRED
        }
    }

    /** Get the note into a session that takes it, replacing sessions that die on the way. */
    private suspend fun deliver(client: UploadApi, note: OutboxNote, file: File): Outcome {
        val resumed = resumable(client, note)
        var session = resumed ?: open(client, note)
        var opened = if (resumed == null) 1 else 0
        while (true) {
            if (session.status == "completed") {
                finish(note, session)
                return Outcome.SENT
            }
            try {
                val latest = sendBytes(client, note, file, session)
                if (latest.evidenceId == null) {
                    dao.markFailure(note.id, OutboxNote.STATE_PENDING, "The upload finished without producing a note.")
                    return Outcome.DEFERRED
                }
                finish(note, latest)
                return Outcome.SENT
            } catch (error: BrainError) {
                val dead = dead(client, session, error) ?: throw error
                // Completed after all: its note exists, so no second session.
                if (dead.status == "completed") {
                    session = dead
                } else if (opened < MAX_NEW_SESSIONS) {
                    session = open(client, note)
                    opened += 1
                } else {
                    dao.markFailure(note.id, OutboxNote.STATE_PENDING, error.message.orEmpty())
                    return Outcome.SKIPPED
                }
            }
        }
    }

    /** Send what the server is missing, from where it says it got. */
    private suspend fun sendBytes(client: UploadApi, note: OutboxNote, file: File, session: UploadSession): UploadSession {
        var offset = session.receivedBytes
        val chunkSize = session.maxChunkBytes.coerceAtMost(CHUNK_BYTES)
        val buffer = ByteArray(chunkSize)
        var latest = session
        RandomAccessFile(file, "r").use { handle ->
            while (offset < note.byteSize) {
                handle.seek(offset)
                val read = handle.read(buffer, 0, chunkSize)
                if (read <= 0) break
                latest = client.uploadChunk(session.uploadId, offset, buffer, read)
                offset += read
                dao.markProgress(note.id, offset)
            }
        }
        return latest
    }

    /**
     * The session this note already has, if it can still be used: completed, or open and in
     * time. An `expired` or `aborted` one is still answered by the server, which then refuses
     * every chunk, and that refusal must not be taken as one of the recording.
     */
    private suspend fun resumable(client: UploadApi, note: OutboxNote): UploadSession? {
        val existing = note.uploadId ?: return null
        val session = try {
            client.uploadStatus(existing)
        } catch (error: BrainError) {
            // A network problem is not an answer about the session; let it bubble so the
            // note stays queued. Anything else means this session is no longer usable.
            if (error.retryable) throw error
            return null
        }
        return session.takeIf { it.status == "completed" || (it.status == "open" && !it.isPast()) }
    }

    /**
     * What became of [session] if [refusal] was about the session and not the recording,
     * otherwise null.
     */
    private suspend fun dead(client: UploadApi, session: UploadSession, refusal: BrainError): UploadSession? {
        if (refusal.status != 409) return null
        val now = try {
            client.uploadStatus(session.uploadId)
        } catch (error: BrainError) {
            if (error.retryable) throw error
            return session.copy(status = "expired")
        }
        // The server's clock decides: it can call an open session expired before this one does.
        val expired = refusal.message.orEmpty().contains("expired", ignoreCase = true)
        return now.takeIf { it.status != "open" || it.isPast() || expired }
    }

    private fun UploadSession.isPast(): Boolean =
        runCatching { OffsetDateTime.parse(expiresAt).toInstant().isBefore(Instant.now()) }.getOrDefault(false)

    private suspend fun open(client: UploadApi, note: OutboxNote): UploadSession {
        val session = client.createUpload(
            CreateUploadBody(
                spaceId = note.spaceId,
                kind = "audio",
                mediaType = note.mediaType,
                byteSize = note.byteSize,
                contentHash = note.contentHash,
                title = note.title,
                durationMs = note.durationMs,
                missionId = note.missionId,
                diarize = if (note.diarize) true else null,
                occurredAt = Instant.ofEpochMilli(note.recordedAtEpochMs).toString(),
            ),
        )
        dao.markSession(note.id, session.uploadId)
        dao.markProgress(note.id, session.receivedBytes)
        return session
    }

    /**
     * The note is on the server; the copy on the phone is no longer the only one.
     *
     * §17.1 allows a limited cache, not a second archive. Keeping every recording forever would
     * fill the device with data the Brain Server already holds — so the file goes and the row
     * stays, because the row is what the interface shows until the server's own list catches up.
     */
    private suspend fun finish(note: OutboxNote, session: UploadSession) {
        dao.markSent(note.id, session.evidenceId!!)
        runCatching { File(note.filePath).delete() }
    }

    companion object {
        /**
         * Small on purpose.
         *
         * The server allows a megabyte. A failed chunk is re-sent in full, so on a weak mobile
         * connection the cost of losing one is what should set this — not the ceiling.
         */
        const val CHUNK_BYTES = 256 * 1024

        /** New sessions one note may cost in one run before it waits for the next. */
        private const val MAX_NEW_SESSIONS = 3
    }
}

/** SHA-256 of a file, streamed. A recording does not need to be in memory to be hashed. */
fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { stream ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
