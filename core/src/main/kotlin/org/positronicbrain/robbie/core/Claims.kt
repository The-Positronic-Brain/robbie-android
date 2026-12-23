package org.positronicbrain.robbie.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What a corrected note does to the claims made from it (ADR 0028). The server marks them; the
 * phone says so, names the version it showed when a person accepts, and never retries by itself.
 */

/** Another claim, as a claim names it. */
@Serializable
data class ClaimRef(@SerialName("claim_id") val claimId: String, val statement: String)

/**
 * The person accepting what they were shown. The version goes with it, so a note corrected in the
 * meantime refuses the accept instead of letting words nobody read be believed.
 *
 * [replaceOld] is the person choosing that a new wording takes the place of the accepted claim it
 * corrects. Never assumed: without it both stand.
 */
fun ReviewClaim.acceptCommand(replaceOld: Boolean = false): PendingCommand =
    claimAcceptCommand(
        spaceId = spaceId,
        claimId = id,
        onMyWord = inDoubt || supportCount == 0,
        seenVersion = version,
        replacesClaimId = if (replaceOld) correctionOf?.claimId else null,
        statement = statement,
    )

/** The server's refusal of a proposal that a new reading of its note has replaced. */
const val PROPOSAL_REPLACED =
    "This proposal was replaced after its note was corrected, so it was not accepted."

const val NEWER_PROPOSAL_WAITING = "The note was corrected and a newer proposal is waiting."

/** A refused accept, as the person is told about it: the claim's words, and why. */
data class RefusedAccept(val title: String, val reason: String?)

/** [review] is what waits now: it says whether something has taken the refused proposal's place. */
fun refusedAccept(command: PendingCommand, review: List<ReviewClaim>?): RefusedAccept {
    val id = command.decidedClaimId()
    val replaced = review.orEmpty().flatMap { it.replaces }.firstOrNull { it.claimId == id }
    val words = command.subject
        ?: replaced?.statement
        ?: review.orEmpty().firstOrNull { it.id == id }?.statement
    return RefusedAccept(
        title = words?.let(::voicesShown) ?: "A claim you accepted",
        reason = if (replaced != null) NEWER_PROPOSAL_WAITING else command.refusedReason,
    )
}

/** Commands whose answer may have changed what waits for review. */
fun claimAnswers(commands: List<PendingCommand>): Set<String> = commands
    .filter {
        it.state != PendingCommand.STATE_PENDING &&
            (it.commandType.startsWith("claim.") || it.commandType == "transcript.correct")
    }
    .map { it.clientCommandId }
    .toSet()

/** Indexing a short note takes seconds; after these the screen stops asking. */
val PROCESSING_WAITS_MS = listOf(5_000L, 10_000L, 20_000L, 40_000L)

/** How often a server that does not answer is tried before the screen gives up on it. */
const val UNREACHED_TRIES = 15

enum class Asked { DONE, NOT_YET, UNREACHED }

/** A refusal is an answer. "Busy" and "too slow" (408, 429, 5xx) are not, any more than silence. */
fun askedWithout(error: Throwable): Asked =
    if (error is BrainError && !error.retryable) Asked.NOT_YET else Asked.UNREACHED

/**
 * Ask after each wait, until there is nothing more to ask or the waits run out. A question that
 * never reached the server uses up none of them: it is put again after the longest wait, at most
 * [UNREACHED_TRIES] times.
 */
suspend fun askAgain(
    waits: List<Long> = PROCESSING_WAITS_MS,
    pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    ask: suspend () -> Asked,
) {
    var next = 0
    var unreached = 0
    var wait = waits.firstOrNull() ?: return
    while (true) {
        pause(wait)
        when (ask()) {
            Asked.DONE -> return
            Asked.NOT_YET -> wait = waits.getOrNull(++next) ?: return
            Asked.UNREACHED -> if (++unreached < UNREACHED_TRIES) wait = waits.last() else return
        }
    }
}

/** What a card says about a corrected source, or null when there is nothing to say. */
fun sourceCorrectedNotice(sourceCorrected: Boolean, accepted: Boolean): String? = when {
    !sourceCorrected -> null
    accepted -> "The note was corrected after this was accepted."
    else -> "The note was corrected after this was proposed."
}

@Serializable
data class RereadCorrectedResult(
    val notes: Int = 0,
    val marked: Int = 0,
    val doubted: Int = 0,
    val more: Boolean = false,
)

/** What a run of "read corrected notes again" got through, and why it stopped early if it did. */
data class RereadRun(
    val notes: Int,
    val doubted: Int,
    val more: Boolean,
    val failure: Throwable? = null,
) {
    fun summary(): String {
        val queued = when (notes) {
            0 -> "No notes needed to be read again."
            1 -> "1 note queued to be read again."
            else -> "$notes notes queued to be read again."
        }
        return listOfNotNull(
            if (failure != null && notes == 0) null else queued,
            when (doubted) {
                0 -> null
                1 -> "1 accepted claim needs a second look."
                else -> "$doubted accepted claims need a second look."
            },
            when {
                failure != null -> "It stopped before finishing: ${failure.message ?: "the brain could not be reached"}. Try again."
                more -> "There are more; run it again."
                else -> null
            },
        ).joinToString(" ")
    }
}

/** A hundred notes a call: enough for any one sitting, and an end if the server never says so. */
const val REREAD_MAX_CALLS = 20

/** Ask while the server says there is more, at most [maxCalls] times. What was done is kept. */
suspend fun rereadWhileMore(
    maxCalls: Int = REREAD_MAX_CALLS,
    call: suspend () -> RereadCorrectedResult,
): RereadRun {
    var run = RereadRun(notes = 0, doubted = 0, more = true)
    var calls = 0
    while (run.more && calls < maxCalls) {
        calls += 1
        val answer = try {
            call()
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            return run.copy(failure = error)
        }
        run = RereadRun(run.notes + answer.notes, run.doubted + answer.doubted, answer.more)
    }
    return run
}

/**
 * Answers come back in any order, and only the screen still asking may take one. Each thing opened
 * takes a number; what arrives for an earlier one may update lists and caches, never the screen.
 */
class RequestGuard {
    private var latest = 0L

    fun next(): Long = ++latest

    fun isCurrent(request: Long): Boolean = request == latest
}
