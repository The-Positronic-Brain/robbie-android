package org.positronicbrain.robbie.core

/**
 * What the home screen says about the brain, derived from what the phone already holds.
 *
 * Pure on purpose: the home screen is a summary of lists other screens own, and the ordering and
 * wording of "what needs you" is the part worth testing without a device.
 */

/** Where one note is on its way from a recording to something the brain can read. */
enum class NoteStage { WAITING, TRANSCRIBING, READY, FAILED }

fun noteStage(ingestState: String): NoteStage = when (ingestState) {
    "received", "stored" -> NoteStage.WAITING
    "parsed" -> NoteStage.TRANSCRIBING
    "segmented", "indexed", "available" -> NoteStage.READY
    "failed" -> NoteStage.FAILED
    else -> NoteStage.WAITING
}

/**
 * One thing that needs the person, in the order they should see them.
 *
 * The order is urgency, not size: a claim in doubt may already have work resting on it, a refused
 * decision is the server's final answer waiting to be read, and both outrank a fresh proposal.
 */
enum class AttentionKind {
    IN_DOUBT,
    REFUSED,
    PROPOSALS,
    UNREAD,
    FAILED_NOTES,
    WAITING_TO_SEND,
}

data class AttentionItem(val kind: AttentionKind, val count: Int)

data class HomeSummary(
    /** Null while the review queue has never been read: "unknown" is not "zero". */
    val proposals: Int?,
    val inDoubt: Int?,
    val unread: Int,
    /** Recordings and decisions still on this phone, not refused. */
    val waitingToSend: Int,
    val refused: Int,
    val transcribing: Int,
    val failedNotes: Int,
    val activeMissions: Int,
    val attention: List<AttentionItem>,
) {
    /** Everything known needs nothing. False while the review queue is unknown. */
    val allClear: Boolean get() = attention.isEmpty() && proposals != null

    val attentionTotal: Int get() = attention.sumOf { it.count }
}

fun homeSummary(
    notes: List<AudioEvidence>,
    queued: List<OutboxNote>,
    commands: List<PendingCommand>,
    review: List<ReviewClaim>?,
    unread: Int,
    missions: List<MissionListItem>,
): HomeSummary {
    val inDoubt = review?.count { it.inDoubt }
    val proposals = review?.count { !it.inDoubt }
    val waitingNotes = queued.count {
        it.state != OutboxNote.STATE_SENT && it.state != OutboxNote.STATE_REFUSED
    }
    val waitingCommands = commands.count {
        it.state != PendingCommand.STATE_SENT && it.state != PendingCommand.STATE_REFUSED
    }
    val refused = queued.count { it.state == OutboxNote.STATE_REFUSED } +
        commands.count { it.state == PendingCommand.STATE_REFUSED }
    val stages = notes.map { noteStage(it.ingestState) }
    val failed = stages.count { it == NoteStage.FAILED }

    val attention = listOf(
        AttentionItem(AttentionKind.IN_DOUBT, inDoubt ?: 0),
        AttentionItem(AttentionKind.REFUSED, refused),
        AttentionItem(AttentionKind.PROPOSALS, proposals ?: 0),
        AttentionItem(AttentionKind.UNREAD, unread.coerceAtLeast(0)),
        AttentionItem(AttentionKind.FAILED_NOTES, failed),
        AttentionItem(AttentionKind.WAITING_TO_SEND, waitingNotes + waitingCommands),
    ).filter { it.count > 0 }

    return HomeSummary(
        proposals = proposals,
        inDoubt = inDoubt,
        unread = unread.coerceAtLeast(0),
        waitingToSend = waitingNotes + waitingCommands,
        refused = refused,
        transcribing = stages.count { it == NoteStage.WAITING || it == NoteStage.TRANSCRIBING },
        failedNotes = failed,
        activeMissions = missions.count { it.state != "done" && it.state != "archived" },
        attention = attention,
    )
}

/**
 * The one sentence under the home screen's name.
 *
 * A count, not a repeat of the first row: the rows right below it already say what each thing
 * is, and the sentence is what TalkBack reads when the state changes.
 */
fun homeHeadline(summary: HomeSummary): String {
    val total = summary.attentionTotal
    return when {
        total == 0 && summary.proposals == null -> "Your notes, and what came of them."
        total == 0 -> "All caught up."
        total == 1 -> "1 thing needs you."
        else -> "$total things need you."
    }
}

/** Words for one attention item: "2 claims in doubt", "1 proposal to review". */
fun attentionLabel(item: AttentionItem, sentence: Boolean = false): String {
    val n = item.count
    fun s(word: String, plural: String = word + "s") = if (n == 1) word else plural
    val text = when (item.kind) {
        AttentionKind.IN_DOUBT -> "$n ${s("claim")} in doubt"
        AttentionKind.REFUSED -> "$n ${s("change")} refused by the brain"
        AttentionKind.PROPOSALS -> "$n ${s("proposal")} to review"
        AttentionKind.UNREAD -> "$n unread ${s("message")}"
        AttentionKind.FAILED_NOTES -> "$n ${s("note")} failed to transcribe"
        AttentionKind.WAITING_TO_SEND -> "$n waiting to send"
    }
    return if (sentence) text.replaceFirstChar { it.uppercase() } else text
}
