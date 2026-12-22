package org.positronicbrain.robbie.core

import java.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject

/**
 * Draining queued decisions (spec §17.3).
 *
 * The counterpart to [Uploader]. That one moves bytes that could not be sent; this moves
 * decisions that could not be sent — a transcript corrected in a basement, a line cited where
 * there was no signal.
 *
 * The shape mirrors the uploader deliberately, because the failure modes are the same and a
 * second set of rules for them would be a second set of bugs:
 *
 *   - a 4xx is the server's considered answer, so the command is marked refused and the reason
 *     is kept for a person to see;
 *   - anything else leaves it queued;
 *   - and a lost response costs nothing, because `clientCommandId` never changes and the server
 *     recognises the retry as the same command (§10.4).
 */
class CommandSender(
    private val dao: CommandDao,
    private val accountFor: () -> String? = { null },
    private val clientFor: () -> CommandApi?,
) {

    data class Result(
        val sent: Int = 0,
        val refused: Int = 0,
        val deferred: Int = 0,
        /** Follow-up commands written during this round, not yet sent. */
        val followUps: Int = 0,
    )

    /**
     * Send what is queued. A created mission's "start it" move can only be written once the
     * server has named the mission, so after a round that wrote one the queue is read once more.
     */
    /** Held while commands are on the way, so a deletion waits for their answer. */
    private val gate = Mutex()

    /**
     * Delete a written note not known to be on the server. One that was submitted and not
     * answered is sent again first: the id makes that harmless, and only the answer tells
     * whether there is something on the server to delete.
     */
    suspend fun delete(id: String): Removal {
        suspend fun row() = dao.all().firstOrNull { it.clientCommandId == id }
        suspend fun answered() = gate.withLock {
            val command = row() ?: return@withLock Removal.Erased
            val evidenceId = command.evidenceId
            when {
                command.state == PendingCommand.STATE_SENT && evidenceId != null -> Removal.Sent(evidenceId)
                command.state == PendingCommand.STATE_PENDING && command.attempts > 0 -> Removal.Unsure
                else -> {
                    dao.delete(id)
                    Removal.Erased
                }
            }
        }
        val first = answered()
        if (first != Removal.Unsure) return first
        drain()
        return answered()
    }

    /**
     * Name a written note that has not left. One already submitted keeps what it was sent
     * with: the same command id with other words would be a different command.
     */
    suspend fun rename(id: String, title: String?): Naming = gate.withLock {
        val command = dao.all().firstOrNull { it.clientCommandId == id } ?: return@withLock Naming.Gone
        val evidenceId = command.evidenceId
        when {
            command.state == PendingCommand.STATE_SENT && evidenceId != null -> Naming.Sent(evidenceId)
            command.state == PendingCommand.STATE_PENDING && command.attempts > 0 -> Naming.Sending
            else -> {
                val next = retitled(command, title)
                dao.setPayload(id, next.payload, next.payloadHash)
                Naming.Done
            }
        }
    }

    suspend fun drain(): Result {
        var total = gate.withLock { drainOnce() }
        if (total.followUps > 0) {
            val next = gate.withLock { drainOnce() }
            total = Result(
                sent = total.sent + next.sent,
                refused = total.refused + next.refused,
                deferred = total.deferred + next.deferred,
            )
        }
        return total
    }

    private suspend fun drainOnce(): Result {
        // The queue first, the credential second. This runs on every upload attempt and every
        // app launch, and most of those have nothing to send — building a client reads the
        // encrypted preferences, which is keystore work to do nothing with.
        if (dao.pending(Int.MAX_VALUE).isEmpty()) return Result()
        // The client before the account: a client is bound to the pairing it was built in, so if
        // that changes in between, it is refused a token rather than used for the wrong person.
        val client = clientFor() ?: return Result()
        val account = accountFor()
        val queued = dao.pending(Int.MAX_VALUE)
            .filter { it.accountId == account && it.spaceId.isNotEmpty() }
            .take(BATCH_LIMIT)
        if (queued.isEmpty()) return Result()

        /**
         * The device this queue belongs to (§10.4).
         *
         * Asked rather than stored, which also makes this the drain's connectivity check: if
         * the server cannot be reached, nothing is marked and the queue is untouched.
         *
         * A session with no device is a real gap rather than an error to swallow. §7.5 is what
         * will make a device a first-class credential; until then the dev token carries one, and
         * a token that does not is a token this queue cannot describe itself with.
         */
        val deviceId = try {
            client.me().deviceId
        } catch (error: Exception) {
            return Result(deferred = queued.size)
        }
        if (deviceId == null) {
            for (command in queued) {
                dao.markRefused(command.id(), "This session has no device identity (spec §7.5).")
            }
            return Result(refused = queued.size)
        }

        val envelopes = queued.map { command ->
            CommandEnvelope(
                clientCommandId = command.clientCommandId,
                deviceId = deviceId,
                issuedAt = Instant.ofEpochMilli(command.issuedAtEpochMs).toString(),
                spaceId = command.spaceId,
                commandType = command.commandType,
                payloadHash = command.payloadHash,
                // Re-parsed rather than re-serialized from a model: the stored text is what the
                // hash was taken over, and re-encoding it could reorder a key and invalidate it.
                payload = Json.parseToJsonElement(command.payload),
                expectedVersion = command.expectedVersion,
            )
        }

        queued.forEach { dao.markSubmitted(it.clientCommandId) }
        val response = try {
            client.submitClientCommands(envelopes)
        } catch (error: BrainError) {
            // The batch itself was refused — a bad token, a body the server would not read.
            // Nothing in it was applied, so nothing is marked.
            val reason = error.message.orEmpty()
            if (!error.retryable) {
                for (command in queued) dao.markDeferred(command.clientCommandId, reason)
            }
            return Result(deferred = queued.size)
        } catch (error: Exception) {
            return Result(deferred = queued.size)
        }

        var sent = 0
        var refused = 0
        var deferred = 0
        var followUps = 0
        val byId = response.results.associateBy { it.clientCommandId }

        for (command in queued) {
            when (val result = byId[command.clientCommandId]) {
                // Absent from the response is not the same as refused. Leave it queued; the
                // idempotency key makes sending it again free.
                null -> {
                    deferred += 1
                    dao.markDeferred(command.clientCommandId, "The server did not answer for this.")
                }
                else -> when {
                    result.status != "rejected" -> {
                        // Before the row reads as sent, so it is never sent and nameless.
                        producedEvidence(result)?.let { dao.setEvidence(command.clientCommandId, it) }
                        decisionVersionOf(result)?.let { dao.setDecisionVersion(command.clientCommandId, it) }
                        val next = missionStartFollowUp(command, result)?.copy(accountId = command.accountId)
                        if (next != null) {
                            // Written before the create is marked sent, under an id derived from
                            // the create's: if the process dies in between, the create is resent,
                            // replayed, and the same follow-up is written again as a no-op.
                            dao.insertIfAbsent(next)
                            followUps += 1
                            dao.markSent(command.clientCommandId)
                            sent += 1
                        } else if (command.followUpState != null && command.commandType == "mission.create") {
                            // The server made the mission but did not name it, so the start
                            // cannot be queued. Counted as refused so the screen shows this
                            // reason instead of a plain "created": the person must start it.
                            refused += 1
                            dao.markRefused(
                                command.clientCommandId,
                                "The mission was created as a draft, but the server did not say which one or which revision it was, " +
                                    "so it was not started. Start it from the mission list.",
                            )
                        } else {
                            dao.markSent(command.clientCommandId)
                            sent += 1
                        }
                    }
                    result.retryable -> {
                        deferred += 1
                        dao.markDeferred(
                            command.clientCommandId,
                            result.problem?.detail ?: result.problem?.title ?: "Not applied yet.",
                        )
                    }
                    else -> {
                        refused += 1
                        dao.markRefused(
                            command.clientCommandId,
                            refusalReason(command.commandType, result.problem, command.expectedVersion != null),
                        )
                    }
                }
            }
        }

        return Result(sent = sent, refused = refused, deferred = deferred, followUps = followUps)
    }

    private fun PendingCommand.id() = clientCommandId

    private fun producedEvidence(result: BatchedCommandResult): String? = (result.result as? JsonObject)?.let {
        ((it["evidenceId"] ?: it["evidence_id"]) as? JsonPrimitive)?.content
    }

    private fun decisionVersionOf(result: BatchedCommandResult): Int? = (result.result as? JsonObject)?.let {
        ((it["decisionVersion"] ?: it["decision_version"]) as? JsonPrimitive)?.content?.toIntOrNull()
    }

    companion object {
        /**
         * How many to send at once.
         *
         * The server accepts 100. Fifty leaves room for the queue to keep being drained in
         * pages rather than in one request that a weak connection would drop whole — the same
         * reason the uploader sends a recording in chunks.
         */
        const val BATCH_LIMIT = 50
    }
}
