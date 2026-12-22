package org.positronicbrain.robbie.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Naming a note. While it is only on the phone the name is changed here; once it may be on
 * the server only the server is asked, online and never through a queue.
 */

/** The server's limit on a capture title. */
const val MAX_NOTE_NAME = 500

/** What is sent as a name. Null gives the note back its automatic one. */
fun noteName(typed: String): String? =
    typed.filterNot { it.isISOControl() }.trim().take(MAX_NOTE_NAME).trim().ifEmpty { null }

/** `PATCH /v1/evidence/{id}`. */
@Serializable
data class RenameResult(
    val title: String? = null,
    @SerialName("title_is_auto") val titleIsAuto: Boolean = false,
)

/** What became of a request to name something this phone had not been seen to send. */
sealed interface Naming {
    data object Done : Naming

    /** It is on the server, so the name is changed there. */
    data class Sent(val evidenceId: String) : Naming

    /** It is on its way with what it was first given. Nothing was changed. */
    data object Sending : Naming

    /** No longer on this phone. */
    data object Gone : Naming
}

fun renameProblem(error: Exception): String = when {
    error is BrainError && error.status == 403 -> "You may read this note but not rename it."
    error is BrainError && !error.retryable -> error.message ?: "The name could not be changed."
    else -> "The name was not changed: the server could not be reached."
}
