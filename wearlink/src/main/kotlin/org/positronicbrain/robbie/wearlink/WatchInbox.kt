package org.positronicbrain.robbie.wearlink

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * The phone's landing area for notes arriving from the watch.
 *
 * Kept apart from the outbox on purpose: a note can arrive before the phone is paired or knows
 * which space to record into, and it must be stored durably (and acknowledged) regardless.
 * Whatever is here is adopted into the outbox later — see `WatchHandoff` in `:core`.
 */
class WatchInbox(private val dir: File) {

    init {
        dir.mkdirs()
    }

    sealed interface Result {
        /** Stored and verified; safe to acknowledge. */
        data object Stored : Result

        /** Seen before. Nothing was stored; still safe to acknowledge. */
        data object Duplicate : Result

        /** Truncated or corrupt. Do NOT acknowledge: the watch must send it again. */
        data class Rejected(val reason: String) : Result
    }

    fun has(id: String): Boolean = WatchLink.isValidId(id) && File(dir, "$id.json").exists()

    /**
     * Read exactly [WatchNoteHeader.byteSize] bytes from [input], verify them against the
     * header's size and digest, and store them. [isKnown] says whether the id is already
     * further along (queued for upload, or uploaded).
     *
     * A duplicate's bytes are still consumed: the watch is mid-write and a reader that walks
     * away turns a harmless retry into a failed channel and another retry.
     */
    @Synchronized
    fun receive(header: WatchNoteHeader, input: InputStream, isKnown: (String) -> Boolean): Result {
        header.problem()?.let { return Result.Rejected(it) }

        if (has(header.id) || isKnown(header.id)) {
            drain(input, header.byteSize)
            return Result.Duplicate
        }

        val part = File(dir, "${header.id}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            part.outputStream().use { out ->
                val buffer = ByteArray(32 * 1024)
                while (total < header.byteSize) {
                    val want = minOf(buffer.size.toLong(), header.byteSize - total).toInt()
                    val read = input.read(buffer, 0, want)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    total += read
                }
            }
        } catch (error: java.io.IOException) {
            part.delete()
            return Result.Rejected("transfer interrupted")
        }

        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (total != header.byteSize || actual != header.sha256) {
            part.delete()
            return Result.Rejected("size or digest mismatch")
        }

        val audio = File(dir, "${header.id}.ogg")
        if (!part.renameTo(audio)) {
            part.delete()
            return Result.Rejected("could not store the recording")
        }
        // Header last: a note exists once its header does.
        val tmp = File(dir, "${header.id}.json.tmp")
        tmp.writeText(header.encode())
        if (!tmp.renameTo(File(dir, "${header.id}.json"))) {
            tmp.delete()
            audio.delete()
            return Result.Rejected("could not store the recording")
        }
        return Result.Stored
    }

    /** Stored notes waiting to be adopted, oldest first. */
    @Synchronized
    fun waiting(): List<WatchQueue.Entry> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { meta ->
                val header = WatchNoteHeader.decode(runCatching { meta.readText() }.getOrDefault(""))
                val audio = header?.let { File(dir, "${it.id}.ogg") }
                if (header != null && audio != null && audio.exists()) WatchQueue.Entry(header, audio) else null
            }
            .sortedBy { it.header.recordedAtEpochMs }

    /** Forget a note once it is in the outbox. Does not touch the audio: the caller moved it. */
    @Synchronized
    fun release(id: String) {
        if (!WatchLink.isValidId(id)) return
        File(dir, "$id.json").delete()
        File(dir, "$id.ogg").delete()
    }

    /** Remove half-written transfers left by a crash. */
    @Synchronized
    fun sweep() {
        dir.listFiles { f -> f.name.endsWith(".part") || f.name.endsWith(".tmp") }
            ?.forEach { it.delete() }
    }

    private fun drain(input: InputStream, count: Long) {
        val buffer = ByteArray(32 * 1024)
        var left = count
        runCatching {
            while (left > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (read < 0) break
                left -= read
            }
        }
    }
}
