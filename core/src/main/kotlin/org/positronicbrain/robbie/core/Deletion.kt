package org.positronicbrain.robbie.core

import java.io.File
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Deleting a note: erased, not hidden. The server is asked while online and never through a
 * queue; a note that has not left the phone is erased here.
 */

/** `GET /v1/evidence/{id}/deletion`: what deleting the note now would do. */
@Serializable
data class DeletionPreview(
    @SerialName("can_delete") val canDelete: Boolean = false,
    @SerialName("claims_deleted") val claimsDeleted: Int = 0,
    @SerialName("claims_flagged") val claimsFlagged: Int = 0,
    val missions: Int = 0,
)

/** `DELETE /v1/evidence/{id}`. */
@Serializable
data class DeletionResult(
    @SerialName("claims_deleted") val claimsDeleted: Int = 0,
    @SerialName("claims_flagged") val claimsFlagged: Int = 0,
)

interface DeletionApi {
    suspend fun deletionPreview(evidenceId: String): DeletionPreview
    suspend fun deleteEvidence(evidenceId: String): DeletionResult
}

/** Returns once the note is not on the server, whether this call removed it or it was gone. */
suspend fun DeletionApi.deleteNote(evidenceId: String) {
    try {
        deleteEvidence(evidenceId)
    } catch (error: BrainError) {
        if (error.status != 404) throw error
    }
}

fun deletionProblem(error: Exception): String = when {
    error is BrainError && error.status == 403 -> "You may read this note but not delete it."
    error is BrainError && !error.retryable -> error.message ?: "The note could not be deleted."
    else -> "The note was not deleted: the server could not be reached."
}

/** What became of a request to delete something this phone had not been seen to send. */
sealed interface Removal {
    /** Gone from the phone, and it will never be sent. */
    data object Erased : Removal

    /** It is on the server, so the server's deletion applies. */
    data class Sent(val evidenceId: String) : Removal

    /** It may have arrived and the server cannot be asked. Nothing was removed. */
    data object Unsure : Removal
}

/** The dialog's body for a note on the server. [space] null when it is no longer known. */
fun deletionBody(kind: String, space: Space?, preview: DeletionPreview): List<String> {
    val written = kind == NOTE_KIND_TEXT
    val what = if (written) "Its text is" else "Its recording and text are"
    val whom = space?.takeUnless { it.isPersonal }?.let { ", for everybody in ${it.name}" }.orEmpty()
    val claims = preview.claimsDeleted
    val flagged = preview.claimsFlagged
    val missions = preview.missions
    return listOfNotNull(
        "$what erased for good$whom.",
        when {
            claims == 1 -> "1 claim that came only from it is deleted too."
            claims > 1 -> "$claims claims that came only from it are deleted too."
            else -> null
        },
        when {
            flagged == 1 -> "1 claim with other sources stays, marked for you to check."
            flagged > 1 -> "$flagged claims with other sources stay, marked for you to check."
            else -> null
        },
        when {
            missions == 1 -> "It is removed from 1 mission."
            missions > 1 -> "It is removed from $missions missions."
            else -> null
        },
    )
}

fun unsentDeletionBody(kind: String): String = "It has not been sent. This " +
    (if (kind == NOTE_KIND_TEXT) "note" else "recording") + " is erased from this phone."

/**
 * Left beside a recording's place when it is erased: the watch may offer the same note again,
 * and without a row it would be taken for a new one.
 */
fun erasedMarker(dir: File, id: String): File = File(dir, "$id.deleted")

internal suspend fun eraseRecording(note: OutboxNote, outbox: OutboxDao) {
    val audio = File(note.filePath)
    audio.delete()
    audio.parentFile?.takeIf { it.isDirectory }?.let { erasedMarker(it, note.id).createNewFile() }
    File(audio.parentFile, "${audio.nameWithoutExtension}.rec").delete()
    outbox.delete(note.id)
}

/**
 * Take a note the server no longer has off this phone: its cached copies, the rows that made
 * it, and anything still queued that speaks of it. The inbox goes whole, because a line in it
 * may quote the note; it is fetched again.
 */
suspend fun eraseFromPhone(
    evidenceId: String,
    outbox: OutboxDao,
    commands: CommandDao,
    cache: NoteCache,
    account: String?,
) {
    outbox.all().filter { it.evidenceId == evidenceId }.forEach { eraseRecording(it, outbox) }
    commands.all()
        .filter { it.evidenceId == evidenceId || evidenceId in it.payload }
        .forEach { commands.delete(it.clientCommandId) }
    account?.let { cache.forgetNote(it, evidenceId) }
    cache.forgetNotifications()
}
