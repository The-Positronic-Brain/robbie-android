package org.positronicbrain.robbie.core

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Decisions made while there was no signal (spec §17.1 `pending_outbox`, §17.3).
 *
 * The sibling of [OutboxNote], and the asymmetry it removes. Recording a voice note offline has
 * always worked, because a recording carries a file and files had a resumable protocol. Fixing
 * a transcript or citing a line did not, and it is the same person on the same train.
 *
 * A row here is a §10.4 command envelope waiting for `POST /v1/client-commands/batch`. It is
 * written *before* any network call is attempted, for the same reason a recording is: the only
 * way to guarantee capture works with the server unreachable is for the capture path never to
 * touch it.
 */
@Entity(tableName = "pending_commands")
data class PendingCommand(
    /**
     * The idempotency key (§10.4), generated here and never regenerated.
     *
     * Stable across every retry, which is what makes a lost response harmless: the server
     * recognises the second attempt as the same command and returns the first result rather
     * than performing the work twice.
     */
    @PrimaryKey val clientCommandId: String,
    val spaceId: String,
    val commandType: String,
    /** Canonical JSON, exactly as it will be sent. Hashed once, on the way in. */
    val payload: String,
    val payloadHash: String,
    /** When the person did it, not when the phone managed to say so. */
    val issuedAtEpochMs: Long,
    val state: String = STATE_PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    /** Something a person should see: what the server said when it refused. */
    val refusedReason: String? = null,
    /** The revision of the thing this acts on that the person saw (`expected_version`). */
    val expectedVersion: Int? = null,
    /**
     * For `mission.create`: the state to move the new mission to once the server has given it an
     * id. A queued create has no id to name, so "create and start" is two commands the phone
     * writes one after the other.
     */
    val followUpState: String? = null,
    /** Whose it is. Null only for rows written before accounts were recorded. */
    val accountId: String? = null,
    /** For a typed note: the server has listed it. */
    @ColumnInfo(defaultValue = "0") val listed: Boolean = false,
    /** The evidence the server made of it. */
    val evidenceId: String? = null,
    /** Where it stands in the queue; given on insert, because two can share a millisecond. */
    @ColumnInfo(defaultValue = "0") val queueOrder: Long = 0,
    /** For a note's link or unlink: the server's `decision_version` once it was applied. */
    val decisionVersion: Int? = null,
    /** The words the decision was about, to name it by if it is refused. Never sent. */
    val subject: String? = null,
) {
    companion object {
        const val STATE_PENDING = "pending"
        const val STATE_SENT = "sent"
        /** Terminal. The server's considered answer, which repeating cannot change. */
        const val STATE_REFUSED = "refused"

        /**
         * Build a queued command from a payload.
         *
         * The digest is computed here, once, over the same canonical form the server will
         * recompute — see [hashPayload]. Doing it at enqueue rather than at send means the row
         * carries a check on itself: a payload that changes on disk stops matching.
         */
        fun of(
            spaceId: String,
            commandType: String,
            payload: JsonElement,
            issuedAtEpochMs: Long = System.currentTimeMillis(),
            expectedVersion: Int? = null,
            followUpState: String? = null,
            subject: String? = null,
        ): PendingCommand = PendingCommand(
            clientCommandId = UUID.randomUUID().toString(),
            spaceId = spaceId,
            commandType = commandType,
            payload = Json.encodeToString(JsonElement.serializer(), payload),
            payloadHash = hashPayload(payload),
            issuedAtEpochMs = issuedAtEpochMs,
            expectedVersion = expectedVersion,
            followUpState = followUpState,
            subject = subject,
        )
    }
}

@Dao
interface CommandDao {
    @Insert
    suspend fun insertRow(command: PendingCommand)

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insertRowIfAbsent(command: PendingCommand)

    @Query("SELECT COALESCE(MAX(queueOrder), 0) FROM pending_commands")
    suspend fun lastQueueOrder(): Long

    /** Puts [command] at the end of the queue. */
    @Transaction
    suspend fun insert(command: PendingCommand) {
        insertRow(command.copy(queueOrder = lastQueueOrder() + 1))
    }

    /** For commands whose id is derived from another's, so writing one twice is harmless. */
    @Transaction
    suspend fun insertIfAbsent(command: PendingCommand) {
        insertRowIfAbsent(command.copy(queueOrder = lastQueueOrder() + 1))
    }

    @Query("UPDATE pending_commands SET decisionVersion = :version WHERE clientCommandId = :id")
    suspend fun setDecisionVersion(id: String, version: Int)

    @Query("SELECT * FROM pending_commands ORDER BY queueOrder ASC, issuedAtEpochMs ASC")
    fun watchAll(): Flow<List<PendingCommand>>

    /**
     * What to send next, oldest first.
     *
     * Order is the point. A claim proposed and then accepted is two commands, and the second is
     * meaningless first — the person did them in an order, and the queue keeps it.
     */
    @Query(
        "SELECT * FROM pending_commands WHERE state = 'pending' " +
            "ORDER BY queueOrder ASC, issuedAtEpochMs ASC LIMIT :limit",
    )
    suspend fun pending(limit: Int): List<PendingCommand>

    @Query("SELECT COUNT(*) FROM pending_commands WHERE state = 'pending'")
    fun watchPendingCount(): Flow<Int>

    @Query("UPDATE pending_commands SET state = 'sent', lastError = NULL WHERE clientCommandId = :id")
    suspend fun markSent(id: String)

    @Query("UPDATE pending_commands SET evidenceId = :evidenceId WHERE clientCommandId = :id")
    suspend fun setEvidence(id: String, evidenceId: String)

    @Query("UPDATE pending_commands SET listed = 1 WHERE clientCommandId = :id")
    suspend fun setListed(id: String)

    @Query(
        "UPDATE pending_commands SET state = 'refused', attempts = attempts + 1, " +
            "refusedReason = :reason WHERE clientCommandId = :id",
    )
    suspend fun markRefused(id: String, reason: String)

    @Query(
        "UPDATE pending_commands SET attempts = attempts + 1, lastError = :error " +
            "WHERE clientCommandId = :id",
    )
    suspend fun markDeferred(id: String, error: String)

    /** Recorded before a command leaves, so that one whose answer was lost is known to have. */
    @Query("UPDATE pending_commands SET attempts = MAX(attempts, 1) WHERE clientCommandId = :id")
    suspend fun markSubmitted(id: String)

    @Query("SELECT refusedReason FROM pending_commands WHERE clientCommandId = :id")
    suspend fun refusedReason(id: String): String?

    @Query("SELECT * FROM pending_commands")
    suspend fun all(): List<PendingCommand>

    @Query("UPDATE pending_commands SET accountId = :accountId WHERE clientCommandId = :id")
    suspend fun claim(id: String, accountId: String)

    @Query("UPDATE pending_commands SET spaceId = :spaceId WHERE clientCommandId = :id")
    suspend fun setSpace(id: String, spaceId: String)

    @Query("UPDATE pending_commands SET payload = :payload, payloadHash = :payloadHash WHERE clientCommandId = :id")
    suspend fun setPayload(id: String, payload: String, payloadHash: String)

    @Query("DELETE FROM pending_commands WHERE clientCommandId = :id")
    suspend fun delete(id: String)
}

/** The order commands were queued in; the time only separates rows that never were. */
val IN_QUEUE_ORDER: Comparator<PendingCommand> = compareBy({ it.queueOrder }, { it.issuedAtEpochMs })

/**
 * The payloads this app can queue, built here rather than in the screen that triggers them.
 *
 * Wire shapes belong beside the other wire shapes, for the reason `transcriptPatches` does: a
 * payload assembled in a view model is a contract nobody reviews next to the contract it has to
 * match, and it is only testable with a device attached. These are pure functions over data, so
 * `CommandPayloadTest` can check the JSON that actually goes out.
 *
 * It also keeps kotlinx.serialization out of `:phone` entirely, which is the honest boundary:
 * the phone module renders and collects input, and knows nothing about how a command is spelled.
 */

/** [command], a queued `capture.create`, with another title or none. */
fun retitled(command: PendingCommand, title: String?): PendingCommand {
    val payload = JsonObject(
        Json.parseToJsonElement(command.payload).jsonObject.toMutableMap().apply {
            if (title == null) remove("title") else put("title", JsonPrimitive(title))
        },
    )
    return command.copy(payload = Json.encodeToString(JsonElement.serializer(), payload), payloadHash = hashPayload(payload))
}

/** `transcript.correct` (§3.9) — the lines a person changed, and nothing else. */
fun transcriptCorrectionCommand(
    spaceId: String,
    evidenceId: String,
    patches: List<TranscriptPatch>,
): PendingCommand = PendingCommand.of(
    spaceId = spaceId,
    commandType = "transcript.correct",
    payload = buildJsonObject {
        put("evidence_id", evidenceId)
        putJsonArray("segments") {
            patches.forEach { patch ->
                add(
                    buildJsonObject {
                        put("id", patch.id)
                        // Absent, not null: the server reads an omitted field as "leave this
                        // alone", and an explicit null as a value.
                        patch.content?.let { put("content", it) }
                        patch.speaker?.let { put("speaker", it) }
                    },
                )
            }
        }
    },
)

/**
 * `claim.propose` (§3.4, §11.3) — a line of a transcript, offered as a claim.
 *
 * The support names both the recording and the segment. One can be played back; the other is
 * the seconds the claim was actually drawn from, and a context pack renders it as the citation.
 */
fun claimProposalCommand(
    spaceId: String,
    statement: String,
    claimType: String,
    missionId: String?,
    evidenceId: String,
    segmentId: String,
    excerpt: String,
): PendingCommand = PendingCommand.of(
    spaceId = spaceId,
    commandType = "claim.propose",
    payload = buildJsonObject {
        put("statement", statement.trim())
        put("claim_type", claimType)
        missionId?.let { put("mission_id", it) }
        putJsonArray("support") {
            add(
                buildJsonObject {
                    put("evidence_id", evidenceId)
                    put("segment_id", segmentId)
                    put("excerpt", excerpt)
                },
            )
        }
    },
)

/**
 * `claim.accept` (§3.4, §11.3) — a person deciding that a claim holds.
 *
 * [onMyWord] is the explicit user assertion. The server accepts a claim only with supporting
 * evidence or with one, so a claim with nothing attached needs it; the screen says which the
 * person is doing rather than sending it silently. Accepting a claim that is in doubt is how a
 * person says "I re-read it and it still holds" (ADR 0012), and is sent the same way.
 *
 * Queued like every other decision: a review done offline keeps its order and arrives intact.
 *
 * [seenVersion] is the version of the claim the person was shown; null only from a server that
 * sends none. See [acceptCommand], which is how the app builds one.
 */
fun claimAcceptCommand(
    spaceId: String,
    claimId: String,
    onMyWord: Boolean,
    seenVersion: Int? = null,
    replacesClaimId: String? = null,
    statement: String? = null,
): PendingCommand =
    PendingCommand.of(
        spaceId = spaceId,
        commandType = "claim.accept",
        payload = buildJsonObject {
            put("claim_id", claimId)
            // Only when true. Absent and false mean the same thing to the server, and sending
            // nothing is the reading that cannot be mistaken for an assertion.
            if (onMyWord) put("user_assertion", true)
            replacesClaimId?.let { put("replaces_claim_id", it) }
        },
        expectedVersion = seenVersion,
        subject = statement,
    )

/**
 * `claim.retract` (§19.5, ADR 0012) — withdrawing a claim.
 *
 * The row is kept and marked; claims that rested on it are flagged for review, never retracted
 * along with it. The reason is required by the server and is what a later reader sees.
 */
fun claimRetractCommand(spaceId: String, claimId: String, reason: String): PendingCommand =
    PendingCommand.of(
        spaceId = spaceId,
        commandType = "claim.retract",
        payload = buildJsonObject {
            put("claim_id", claimId)
            put("reason", reason.trim())
        },
    )

/**
 * The claim a queued `claim.accept` or `claim.retract` decides, or null for any other command.
 *
 * Lets the review screen show "waiting to send" in place of the buttons, so a decision made
 * offline cannot be made a second time, without `:phone` parsing a payload itself.
 */
fun PendingCommand.decidedClaimId(): String? {
    if (commandType != "claim.accept" && commandType != "claim.retract") return null
    return payloadText("claim_id")
}

/** The accepted claim a queued `claim.accept` replaces, or null. */
fun PendingCommand.replacedClaimId(): String? =
    if (commandType == "claim.accept") payloadText("replaces_claim_id") else null

private fun PendingCommand.payloadText(key: String): String? = runCatching {
    (Json.parseToJsonElement(payload) as? kotlinx.serialization.json.JsonObject)
        ?.get(key)
        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
}.getOrNull()

/**
 * `capture.create` (§11.2, §17.3) — a note typed on the phone.
 *
 * Declared as Markdown (core issue #2): a typed note may use it, and plain prose segments the
 * same either way. Queued like every other write, so a note written underground is kept.
 */
fun textCaptureCommand(spaceId: String, text: String, title: String?, missionId: String? = null): PendingCommand =
    PendingCommand.of(
        spaceId = spaceId,
        commandType = "capture.create",
        payload = buildJsonObject {
            put("kind", "text")
            put("text", text.trim())
            put("media_type", "text/markdown")
            title?.trim()?.takeIf { it.isNotEmpty() }?.let { put("title", it) }
            missionId?.let { put("mission_id", it) }
        },
    )
