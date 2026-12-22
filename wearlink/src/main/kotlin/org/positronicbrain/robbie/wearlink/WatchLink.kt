package org.positronicbrain.robbie.wearlink

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The hand-over from the watch to the phone (ADR 0017).
 *
 * The watch records, keeps the file, and offers it to the phone over the Wearable Data Layer.
 * It holds no credential and never reaches the Brain Server.
 *
 * Wire protocol, version 1:
 *
 * 1. Watch finds a node advertising [CAPABILITY] and opens a channel to it at [PATH_NOTE].
 * 2. On the channel: one `writeUTF` frame with a [WatchNoteHeader] as JSON, then exactly
 *    `byteSize` bytes of audio.
 * 3. Phone stores the audio, checks size and SHA-256, and only then replies with a message at
 *    [PATH_ACK] whose payload is the note id as UTF-8.
 * 4. Watch deletes its copy only on that ack. No ack, or any failure: the file stays and is
 *    offered again. The note id is chosen on the watch and never changes, so the phone can
 *    recognise a retry and acknowledge it without storing the note twice.
 */
object WatchLink {
    const val CAPABILITY = "robbie_phone_receiver"
    const val PATH_NOTE = "/robbie/voice-note"
    const val PATH_ACK = "/robbie/voice-note-ack"

    /**
     * A data item the phone keeps for the watch: an opaque mark of the current pairing under
     * [KEY_OWNER_TAG], empty when withdrawn. The watch stores it with each note it records.
     */
    const val PATH_OWNER_TAG = "/robbie/owner-tag"
    const val KEY_OWNER_TAG = "tag"

    /** The one mark among the values the Data Layer holds; null when none, or they disagree. */
    fun ownerTagFrom(values: List<String?>): String? =
        values.filterNot { it.isNullOrEmpty() }.distinct().singleOrNull()
    const val VERSION = 1

    /** A recording is minutes of 24 kbps speech; anything near this is not one of ours. */
    const val MAX_BYTES = 64L * 1024 * 1024

    private val idPattern = Regex("^[A-Za-z0-9-]{8,64}$")

    /** Ids become file names on both devices, so only a conservative alphabet is allowed. */
    fun isValidId(id: String): Boolean = idPattern.matches(id)

    fun ackPayload(id: String): ByteArray = id.toByteArray(Charsets.UTF_8)

    fun ackedId(payload: ByteArray): String = String(payload, Charsets.UTF_8)
}

@Serializable
data class WatchNoteHeader(
    @SerialName("v") val version: Int = WatchLink.VERSION,
    /** Generated on the watch when recording stops; the idempotency key of the whole hand-over. */
    val id: String,
    /** When it was said (start of the recording), not when it was sent. */
    @SerialName("recorded_at") val recordedAtEpochMs: Long,
    @SerialName("duration_ms") val durationMs: Long,
    @SerialName("media_type") val mediaType: String,
    @SerialName("byte_size") val byteSize: Long,
    val sha256: String,
    /** The mark the watch held when this was recorded; null from a watch app that sends none. */
    @SerialName("owner_tag") val ownerTag: String? = null,
) {
    /** Null when acceptable, otherwise the reason it is not. */
    fun problem(): String? = when {
        version != WatchLink.VERSION -> "unsupported version $version"
        !WatchLink.isValidId(id) -> "invalid note id"
        !mediaType.startsWith("audio/") -> "not an audio type"
        byteSize <= 0 || byteSize > WatchLink.MAX_BYTES -> "invalid size"
        durationMs < 0 -> "invalid duration"
        !Regex("^[0-9a-f]{64}$").matches(sha256) -> "invalid digest"
        else -> null
    }

    fun encode(): String = codec.encodeToString(serializer(), this)

    companion object {
        private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** Null for anything that is not a valid header — never throws on foreign input. */
        fun decode(text: String): WatchNoteHeader? =
            runCatching { codec.decodeFromString(serializer(), text) }
                .getOrNull()
                ?.takeIf { it.problem() == null }
    }
}

/** Framing on the channel: the header, then the audio. */
object WatchFrame {
    /** `writeUTF` caps a frame at 64 KiB; a header is a few hundred bytes. */
    fun write(out: OutputStream, header: WatchNoteHeader, audio: File) {
        val data = DataOutputStream(out)
        data.writeUTF(header.encode())
        audio.inputStream().use { it.copyTo(data) }
        data.flush()
    }

    /** The header, or null if the first frame is not a valid one. The stream is left at the audio. */
    fun readHeader(input: InputStream): WatchNoteHeader? =
        runCatching { WatchNoteHeader.decode(DataInputStream(input).readUTF()) }.getOrNull()
}

fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { stream ->
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
