package org.positronicbrain.robbie.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * The wire shapes this app uses, mirroring `packages/contracts` (spec §20.3).
 *
 * Hand-written rather than generated. [ADR 0017] says clients generate from
 * `contract/openapi.json`, and that is still the intent — but this app touches six endpoints, and
 * a generator would add a build step whose output nobody reads for a surface that fits on one
 * screen. When the surface grows past what a reviewer can hold in their head, generate it.
 *
 * `@SerialName` is on every field whose Kotlin name differs from the wire name, and the JSON
 * parser ignores unknown keys — so a field added on the server is not a crash here.
 */

@Serializable
data class ProblemDetails(
    val type: String = "about:blank",
    val title: String = "Request failed",
    val status: Int = 0,
    val detail: String? = null,
)

@Serializable
data class Space(
    val id: String,
    val name: String,
    /** `personal`, or a shared kind. Absent is read as shared: never assume private. */
    val kind: String = "project",
    val role: String = "reader",
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class Organization(val id: String, val name: String)

@Serializable
data class User(val id: String, @SerialName("display_name") val displayName: String)

@Serializable
data class MeResponse(
    val user: User,
    @SerialName("device_id") val deviceId: String? = null,
    val organizations: List<Organization> = emptyList(),
    val spaces: List<Space> = emptyList(),
)

/** Spec §17.2 — the declaration that opens a resumable upload. */
@Serializable
data class CreateUploadBody(
    @SerialName("space_id") val spaceId: String,
    val kind: String,
    @SerialName("media_type") val mediaType: String,
    @SerialName("byte_size") val byteSize: Long,
    @SerialName("content_hash") val contentHash: String? = null,
    val title: String? = null,
    /** As the recorder measured it, so a note has a length before it has a transcript. */
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("mission_id") val missionId: String? = null,
    val language: String? = null,
    val diarize: Boolean? = null,
    @SerialName("occurred_at") val occurredAt: String? = null,
)

@Serializable
data class UploadSession(
    @SerialName("upload_id") val uploadId: String,
    @SerialName("space_id") val spaceId: String,
    val status: String,
    @SerialName("byte_size") val byteSize: Long,
    /** Where to continue from. The whole reason a dropped connection is survivable (§17.3). */
    @SerialName("received_bytes") val receivedBytes: Long,
    @SerialName("max_chunk_bytes") val maxChunkBytes: Int,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("evidence_id") val evidenceId: String? = null,
    @SerialName("ingest_state") val ingestState: String? = null,
)

@Serializable
data class TranscriptSegment(
    val id: String,
    val ordinal: Int,
    val content: String,
    @SerialName("start_ms") val startMs: Int? = null,
    @SerialName("end_ms") val endMs: Int? = null,
    /**
     * `speaker_1`, `speaker_2`, … and deliberately anonymous: diarization establishes that
     * two voices differ, never whose they are (ADR 0018).
     */
    val speaker: String? = null,
    /**
     * What the model produced, once a person has corrected this line. Null means the text
     * above is still the machine's own — which is what lets the screen mark the difference
     * instead of presenting a human correction as if the model got it right (§3.9).
     */
    @SerialName("original_content") val originalContent: String? = null,
    @SerialName("original_speaker") val originalSpeaker: String? = null,
    @SerialName("edited_at") val editedAt: String? = null,
) {
    val corrected: Boolean get() = editedAt != null
}

@Serializable
data class AudioEvidence(
    val id: String,
    @SerialName("space_id") val spaceId: String,
    val title: String? = null,
    /** The system derived [title] because the note has none of its own; shown quieter than a person's. */
    @SerialName("title_is_auto") val titleIsAuto: Boolean = false,
    @SerialName("media_type") val mediaType: String? = null,
    @SerialName("byte_size") val byteSize: Long? = null,
    @SerialName("ingest_state") val ingestState: String,
    @SerialName("ingest_error") val ingestError: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    val language: String? = null,
    @SerialName("speaker_count") val speakerCount: Int? = null,
    /** The model's own confidence, never the server's judgement (§11.3). */
    @SerialName("transcript_confidence") val transcriptConfidence: Double? = null,
    /** When a person last corrected this transcript, if anyone has. */
    @SerialName("transcript_edited_at") val transcriptEditedAt: String? = null,
    /** Speaker labels were asked for and the worker had no diarizer (ADR 0018). */
    @SerialName("diarization_unavailable") val diarizationUnavailable: Boolean = false,
    @SerialName("created_at") val createdAt: String,
    @SerialName("occurred_at") val occurredAt: String? = null,
    val sensitivity: String = "internal",
)

@Serializable
data class AudioEvidenceList(
    val items: List<AudioEvidence> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class AudioEvidenceDetail(
    val id: String,
    @SerialName("space_id") val spaceId: String,
    val title: String? = null,
    /** The system derived [title] because the note has none of its own; shown quieter than a person's. */
    @SerialName("title_is_auto") val titleIsAuto: Boolean = false,
    @SerialName("ingest_state") val ingestState: String,
    @SerialName("ingest_error") val ingestError: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    val language: String? = null,
    @SerialName("speaker_count") val speakerCount: Int? = null,
    @SerialName("transcript_confidence") val transcriptConfidence: Double? = null,
    @SerialName("transcript_edited_at") val transcriptEditedAt: String? = null,
    @SerialName("diarization_unavailable") val diarizationUnavailable: Boolean = false,
    @SerialName("created_at") val createdAt: String,
    val transcript: List<TranscriptSegment> = emptyList(),
)

/**
 * Correcting a transcript (spec §3.9).
 *
 * One request for a whole editing pass, because that is what it is: a person goes through a
 * transcript once and fixes what the model misheard. The recording is not reachable from this
 * shape — only the system's reading of it.
 */
@Serializable
data class CorrectTranscriptBody(
    @SerialName("client_command_id") val clientCommandId: String,
    val segments: List<TranscriptPatch>,
)

@Serializable
data class TranscriptPatch(
    val id: String,
    /** Omit to leave the words alone and change only the voice. */
    val content: String? = null,
    /**
     * The voice this line belongs to. Null leaves it as it was; an empty string clears the
     * label. Null cannot mean "clear" here — this client serializes with `explicitNulls =
     * false`, so a null field never reaches the wire at all, and the server reads an empty
     * label as no label.
     */
    val speaker: String? = null,
)

@Serializable
data class TranscriptCorrectionResult(
    @SerialName("evidence_id") val evidenceId: String,
    val status: String = "accepted",
    /** Lines whose words or voice actually changed. A no-op edit counts as zero. */
    val corrected: Int = 0,
    /** Lines put back to exactly what the model produced, which clears their marks. */
    val reverted: Int = 0,
)

/**
 * One row of `GET /v1/missions` (§9.5).
 *
 * The two counts are Postgres `count(*)`, which the server's driver sends as strings; read as
 * primitives, like [ReviewClaim.supportCount]. Null when unknown: a mission remembered by the
 * cache keeps only id, title and state, and "unknown" must not read as "none".
 */
@Serializable
data class MissionListItem(
    val id: String,
    val title: String,
    val state: String = "active",
    @SerialName("space_id") val spaceId: String? = null,
    val objective: String? = null,
    val priority: Int? = null,
    @SerialName("due_at") val dueAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("open_loop_count") private val openLoopCountRaw: JsonPrimitive? = null,
    @SerialName("claims_needing_review") private val claimsNeedingReviewRaw: JsonPrimitive? = null,
) {
    val openLoopCount: Int? get() = openLoopCountRaw?.content?.toIntOrNull()
    val claimsInDoubt: Int? get() = claimsNeedingReviewRaw?.content?.toIntOrNull()
}

@Serializable
data class MissionList(val items: List<MissionListItem> = emptyList())

/** An agent's suggested answer on `GET /v1/open-loops`: never a settled one (ADR 0023). */
@Serializable
data class OpenLoopProposal(
    val answer: String,
    @SerialName("proposed_at") val proposedAt: String? = null,
    @SerialName("proposed_by_agent_id") val proposedByAgentId: String? = null,
)

/**
 * One row of `GET /v1/open-loops`: a question with or without a mission.
 *
 * [answer] is a person's, only ever set once answered. While open, an agent's suggestion is in
 * [proposal] and nowhere else.
 */
@Serializable
data class OpenLoopListItem(
    val id: String,
    @SerialName("space_id") val spaceId: String,
    @SerialName("mission_id") val missionId: String? = null,
    @SerialName("mission_title") val missionTitle: String? = null,
    val question: String,
    @SerialName("loop_type") val loopType: String = "question",
    val status: String = "open",
    @SerialName("blocked_on") val blockedOn: String? = null,
    @SerialName("due_at") val dueAt: String? = null,
    val answer: String? = null,
    @SerialName("answered_at") val answeredAt: String? = null,
    val proposal: OpenLoopProposal? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class OpenLoopList(
    val items: List<OpenLoopListItem> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

/**
 * One claim waiting on a person (§3.4, Epic K03): `GET /v1/claims/review-queue`.
 *
 * Two kinds arrive in one list and the screen separates them. A `proposed` claim is a
 * suggestion nothing relies on yet. One with [needsReviewSince] set was already accepted, and a
 * premise beneath it has since been corrected or retracted (ADR 0012): work may already rest on
 * it, so it is the more urgent of the two.
 *
 * `support_count` is a Postgres `count(*)`, which the server's driver sends as a string. It is
 * read as a primitive and converted here, so the number and the string both decode — a field
 * typed `Int` would fail on the first real response while every hand-written fixture passed.
 */
@Serializable
data class ReviewClaim(
    val id: String,
    @SerialName("space_id") val spaceId: String,
    @SerialName("mission_id") val missionId: String? = null,
    /** The note a proposal came from. Null from a server that does not say. */
    @SerialName("evidence_id") val evidenceId: String? = null,
    val statement: String,
    @SerialName("claim_type") val claimType: String? = null,
    @SerialName("review_state") val reviewState: String,
    val confidence: Double? = null,
    @SerialName("source_type") val sourceType: String? = null,
    @SerialName("model_id") val modelId: String? = null,
    @SerialName("needs_review_reason") val needsReviewReason: String? = null,
    @SerialName("needs_review_since") val needsReviewSince: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("support_count") private val supportCountRaw: JsonPrimitive? = null,
    // The rest is absent from a server that predates ADR 0028.
    @SerialName("version") private val versionRaw: JsonPrimitive? = null,
    /** The note was corrected after this was made from it, and nobody has looked since. */
    @SerialName("source_corrected") val sourceCorrected: Boolean = false,
    /** Accepting is refused without the version, even after a new reading. */
    @SerialName("version_required") val versionRequired: Boolean = false,
    /** Earlier claims this one took the place of. */
    val replaces: List<ClaimRef> = emptyList(),
    /** The accepted claim this proposal is a new wording of. */
    @SerialName("correction_of") val correctionOf: ClaimRef? = null,
) {
    /** What a command on this claim names as `expected_version`. */
    val version: Int? get() = versionRaw?.content?.toIntOrNull()

    val supportCount: Int get() = supportCountRaw?.content?.toIntOrNull() ?: 0

    /** Already believed, and in doubt because something it rests on moved. */
    val inDoubt: Boolean get() = needsReviewSince != null
}

@Serializable
data class ReviewQueue(val items: List<ReviewClaim> = emptyList())

/**
 * One claim the brain currently believes: `GET /v1/claims/as-of`, read at "now".
 *
 * Accepted, not retracted, not superseded, and inside its own validity window. This is what
 * the person has said is true, which is why it is also where they take something back: a
 * claim leaves the review queue once accepted, and without this list a phone had no way to
 * withdraw it again.
 */
@Serializable
data class Belief(
    val id: String,
    @SerialName("space_id") val spaceId: String,
    @SerialName("mission_id") val missionId: String? = null,
    val statement: String,
    @SerialName("claim_type") val claimType: String? = null,
    val confidence: Double? = null,
    val sensitivity: String? = null,
    @SerialName("accepted_at") val acceptedAt: String? = null,
    @SerialName("valid_to") val validTo: String? = null,
)

/**
 * [truncated] is the server saying "there were more than you asked for". A list that stops
 * without saying so reads as everything the brain knows, and it is not.
 */
@Serializable
data class Beliefs(
    val items: List<Belief> = emptyList(),
    val truncated: Boolean = false,
    /** The order the server applied, as it says. Absent from servers older than `order`. */
    val order: String? = null,
) {
    /**
     * Whether a cut list left out old claims rather than recent ones.
     *
     * Only the server's own word counts. Assuming the request was honoured fails on a server
     * from before `order=newest`, which ignores it and returns the oldest page; inferring it
     * from the timestamps fails when claims share one, because the tie is broken by id. An
     * uncut list misses nothing, whatever its order.
     */
    val missesOnlyOlder: Boolean
        get() = !truncated || order == "newest"
}

/**
 * Proposing a claim from something that was said (§3.4, §11.3).
 *
 * The route into a context pack. A recording is searchable on its own, but a compiled pack is
 * built from claims and the evidence they cite — so a line nobody cites is a line no agent is
 * ever told about.
 *
 * It lands in `proposed` whoever sends it. There is no field here that accepts a claim, and
 * that is the point of §3.4 rather than an omission.
 */
@Serializable
data class ProposeClaimBody(
    @SerialName("client_command_id") val clientCommandId: String,
    @SerialName("space_id") val spaceId: String,
    val statement: String,
    @SerialName("mission_id") val missionId: String? = null,
    // No Kotlin default. This client encodes with `encodeDefaults = false`, so a field equal to
    // its default is dropped before it reaches the wire — the bug that kept `kind` out of every
    // upload declaration. A required parameter cannot be silently omitted.
    @SerialName("claim_type") val claimType: String,
    val support: List<ClaimSupport> = emptyList(),
)

@Serializable
data class ClaimSupport(
    @SerialName("evidence_id") val evidenceId: String? = null,
    @SerialName("segment_id") val segmentId: String? = null,
    /** The words as spoken, kept beside the claim drawn from them. */
    val excerpt: String? = null,
)

@Serializable
data class ProposeClaimResult(
    @SerialName("claim_id") val claimId: String,
    @SerialName("review_state") val reviewState: String = "proposed",
    @SerialName("support_count") val supportCount: Int = 0,
)

/**
 * The §10.4 command envelope: one decision, waiting for a network.
 *
 * `deviceId` is carried because §10.4 specifies it. The server does not read it — it takes the
 * device from the authenticated principal — and it stays here rather than being dropped because
 * §7.5 device registration is the thing that will make it authoritative, and a field that
 * quietly went missing in the meantime would be one more thing to rediscover then.
 */
@Serializable
data class CommandEnvelope(
    @SerialName("client_command_id") val clientCommandId: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("issued_at") val issuedAt: String,
    @SerialName("space_id") val spaceId: String,
    @SerialName("command_type") val commandType: String,
    @SerialName("payload_hash") val payloadHash: String,
    val payload: JsonElement,
    /** Optimistic concurrency (§10.3): a mission move names the revision the person saw. */
    @SerialName("expected_version") val expectedVersion: Int? = null,
)

@Serializable
data class ClientCommandBatch(val commands: List<CommandEnvelope>)

@Serializable
data class BatchedCommandResult(
    @SerialName("client_command_id") val clientCommandId: String,
    val status: String,
    @SerialName("command_id") val commandId: String? = null,
    val problem: ProblemDetails? = null,
    /**
     * Whether sending this again could ever work.
     *
     * Sent by the server rather than derived here. The same distinction the uploader draws
     * between a dropped socket and a refusal, decided once on the side that knows which it was.
     */
    val retryable: Boolean = false,
    /** What the command produced, e.g. `{"missionId": ...}` for `mission.create`. */
    val result: JsonElement? = null,
)

@Serializable
data class ClientCommandBatchResult(
    val results: List<BatchedCommandResult> = emptyList(),
    val accepted: Int = 0,
    val replayed: Int = 0,
    val rejected: Int = 0,
)

/**
 * The three calls the outbox needs.
 *
 * An interface rather than the concrete client, because the resume logic is the part of this
 * app most worth testing and the part hardest to reach through a real socket. `BrainClient`
 * implements it; a test supplies a server that can be told to lose a chunk.
 */
interface UploadApi {
    suspend fun createUpload(body: CreateUploadBody): UploadSession
    suspend fun uploadStatus(uploadId: String): UploadSession
    suspend fun uploadChunk(uploadId: String, offset: Long, chunk: ByteArray, length: Int): UploadSession
}

/**
 * The two calls the command queue needs, for the same reason [UploadApi] exists.
 *
 * Draining is the part of this app hardest to reach through a real socket and most worth being
 * sure of: what happens to a queued decision when the server refuses one of a batch, answers for
 * none of them, or cannot be reached at all. A test supplies a server that does each.
 *
 * `me()` is here because the envelope needs a device id (§10.4) — and because asking for it is
 * what makes the drain's first act a connectivity check.
 */
interface CommandApi {
    suspend fun me(): MeResponse
    suspend fun submitClientCommands(commands: List<CommandEnvelope>): ClientCommandBatchResult
}

// --- Device credentials (spec §7.5) ------------------------------------------------------

/** What the phone sends to redeem a pairing code. The private key has no field here. */
@Serializable
data class EnrollDeviceBody(
    val code: String,
    val name: String,
    val platform: String = "mobile",
    @SerialName("public_key") val publicKey: String,
    @SerialName("key_algorithm") val keyAlgorithm: String = "ecdsa-p256",
)

@Serializable
data class DeviceSession(
    @SerialName("device_id") val deviceId: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("access_token") val accessToken: String,
    /** Seconds. Short by design — the phone mints another whenever it needs one. */
    @SerialName("expires_in") val expiresIn: Long,
)

@Serializable
data class ChallengeBody(@SerialName("device_id") val deviceId: String)

@Serializable
data class Challenge(
    val nonce: String,
    @SerialName("expires_in") val expiresIn: Long,
)

@Serializable
data class DeviceTokenBody(
    @SerialName("device_id") val deviceId: String,
    val nonce: String,
    val signature: String,
)

// --- Attention (spec §5.1) ----------------------------------------------------------------

/**
 * One notification.
 *
 * `interrupt` is the server's decision, not a suggestion. This app posts a system notification
 * for the ones that carry it and files the rest silently in the inbox — the interruption
 * budget lives in one place so that a phone and a laptop cannot disagree about whether 03:00
 * was a reasonable time to buzz.
 */
@Serializable
data class Notification(
    val id: String,
    @SerialName("space_id") val spaceId: String? = null,
    val kind: String,
    val priority: String = "normal",
    val title: String,
    val body: String? = null,
    @SerialName("subject_type") val subjectType: String? = null,
    @SerialName("subject_id") val subjectId: String? = null,
    val interrupt: Boolean = true,
    @SerialName("interrupt_reason") val interruptReason: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("read_at") val readAt: String? = null,
)

@Serializable
data class NotificationList(
    val items: List<Notification> = emptyList(),
    @SerialName("unread_count") val unreadCount: Int = 0,
)

@Serializable
data class MarkNotificationsReadBody(val ids: List<String>? = null)

@Serializable
data class MarkNotificationsReadResult(
    val marked: Int = 0,
    @SerialName("unread_count") val unreadCount: Int = 0,
)

@Serializable
data class AttentionPreferences(
    @SerialName("quiet_from") val quietFrom: String? = null,
    @SerialName("quiet_to") val quietTo: String? = null,
    @SerialName("time_zone") val timeZone: String = "UTC",
    @SerialName("max_interruptions_per_hour") val maxInterruptionsPerHour: Int = 4,
    @SerialName("min_priority") val minPriority: String = "normal",
    @SerialName("urgent_overrides_quiet") val urgentOverridesQuiet: Boolean = true,
)

@Serializable
data class DeviceSummary(
    val id: String,
    val name: String,
    val platform: String,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("revoked_at") val revokedAt: String? = null,
    /** True for the device making the request — the one whose key signed this token. */
    val current: Boolean = false,
)

@Serializable
data class DeviceListResponse(val items: List<DeviceSummary> = emptyList())

/**
 * A search (§12.1). The scope is explicit: the server has no "search everything", so the phone
 * names the spaces it can see. Hybrid by default; the server degrades to lexical, and says so
 * in [SearchResponse.degraded], when its semantic index cannot answer.
 */
@Serializable
data class SearchBody(
    val query: String,
    @SerialName("space_ids") val spaceIds: List<String>,
    val limit: Int = 20,
)

/** The passage that matched, quoted from the note: a result says where it came from. */
@Serializable
data class SearchCitation(
    @SerialName("segment_id") val segmentId: String,
    @SerialName("evidence_id") val evidenceId: String,
    val snippet: String,
)

@Serializable
data class SearchHit(
    @SerialName("evidence_id") val evidenceId: String,
    @SerialName("space_id") val spaceId: String,
    val title: String? = null,
    /** The system derived [title] because the note has none of its own; shown quieter than a person's. */
    @SerialName("title_is_auto") val titleIsAuto: Boolean = false,
    val score: Double = 0.0,
    val citations: List<SearchCitation> = emptyList(),
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("source_type") val sourceType: String? = null,
)

@Serializable
data class SearchResponse(
    val hits: List<SearchHit> = emptyList(),
    /** Why the search was less than asked for (no semantic index, say). Empty when it was not. */
    val degraded: List<String> = emptyList(),
)

/** The server's limit on a text note (`text` in a capture command). */
const val MAX_NOTE_CHARS = 1_000_000

/**
 * What another app shared, as a note to edit before saving.
 *
 * A shared link usually arrives as "Page title\nhttps://…" in the text with nothing in the
 * subject, so the subject is used as the title only when there is one, and the text is kept
 * whole: deciding what to cut is the person's job, in the editor, not this function's.
 * Null when nothing usable was shared.
 */
fun sharedDraft(subject: String?, text: String?): Pair<String, String>? {
    val body = text?.trim().orEmpty()
    if (body.isEmpty()) return null
    val title = subject?.trim()?.split(Regex("\\s+"))?.joinToString(" ").orEmpty()
    return title.take(200) to body
}

/**
 * How what the brain believes hangs together: `GET /v1/graph`.
 *
 * Claims, the notes and files they rest on, and the missions they belong to, as points; what
 * supports, refutes, depends on or contradicts what, as lines. Kinds are kept as strings so a
 * server that learns a new one does not break an older phone: an unknown kind is drawn plainly
 * and named by its wire value.
 */
@Serializable
data class GraphNode(
    val id: String,
    val kind: String,
    val label: String,
    @SerialName("space_id") val spaceId: String,
    /** Claim type, evidence source type, or mission state. */
    val detail: String? = null,
    val at: String? = null,
    /** Claim nodes only: `accepted`, or `proposed`/`tentative` when asked for. */
    @SerialName("review_state") val reviewState: String? = null,
    /** Claim nodes only: a person was asked to look at this claim again (in doubt). */
    @SerialName("needs_review") val needsReview: Boolean = false,
    @SerialName("needs_review_reason") val needsReviewReason: String? = null,
    /** Claim nodes only: an open contradiction joins it to another claim in the graph. */
    val contested: Boolean = false,
)

@Serializable
data class GraphEdge(
    val source: String,
    val target: String,
    val kind: String,
    val detail: String? = null,
)

/** A line seen from one of its ends: [outgoing] when the point being read is the source. */
data class GraphNeighbour(val edge: GraphEdge, val other: GraphNode, val outgoing: Boolean)

@Serializable
data class BeliefGraph(
    val nodes: List<GraphNode> = emptyList(),
    val edges: List<GraphEdge> = emptyList(),
    /** More claims exist than the server sent; the newest were kept. */
    val truncated: Boolean = false,
) {
    /**
     * Everything one line away from [id], as text: the picture is never the only way to read
     * the graph. Lines to points the server did not send are skipped rather than shown blank.
     */
    fun neighbours(id: String): List<GraphNeighbour> {
        val byId = nodes.associateBy { it.id }
        return edges.mapNotNull { edge ->
            when (id) {
                edge.source -> byId[edge.target]?.let { GraphNeighbour(edge, it, outgoing = true) }
                edge.target -> byId[edge.source]?.let { GraphNeighbour(edge, it, outgoing = false) }
                else -> null
            }
        }
    }

    /** The most connected points first, a way in for someone who cannot pick one out by eye. */
    fun mostConnected(max: Int): List<Pair<GraphNode, Int>> {
        val degree = HashMap<String, Int>()
        for (edge in edges) {
            degree[edge.source] = (degree[edge.source] ?: 0) + 1
            degree[edge.target] = (degree[edge.target] ?: 0) + 1
        }
        return nodes.map { it to (degree[it.id] ?: 0) }
            .filter { it.second > 0 }
            // On a tie, the people and projects first, then claims, missions and notes: a person
            // or project that many claims name is the most useful way into the graph.
            .sortedWith(
                compareByDescending<Pair<GraphNode, Int>> { it.second }
                    .thenBy { KIND_ORDER.indexOf(it.first.kind).let { i -> if (i < 0) KIND_ORDER.size else i } }
                    .thenBy { it.first.label },
            )
            .take(max)
    }
}

private val KIND_ORDER = listOf("entity", "claim", "mission", "evidence")

/** What a point is, in words. */
fun graphNodeName(kind: String): String = when (kind) {
    "claim" -> "Claim you accepted"
    "evidence" -> "Note or file it rests on"
    "mission" -> "Mission"
    "entity" -> "Named in your claims"
    else -> kind
}

/** What an entity is, from its `detail`: person, organization, project or place. */
fun entityKindName(detail: String?): String = when (detail) {
    "person" -> "Person"
    "organization" -> "Company or group"
    "project" -> "Project"
    "place" -> "Place"
    else -> detail ?: "Named"
}

/**
 * What a line says, read from the end being looked at. "This note supports X" from the note,
 * "Supports this: the note" from the claim — the same words the web app uses.
 */
fun graphEdgeName(kind: String, outgoing: Boolean): String {
    val name = when (kind) {
        "supports" -> "supports"
        "refutes" -> "counts against"
        "depends_on" -> "rests on"
        "contradicts" -> "contradicts"
        "in_mission" -> "belongs to"
        "mentions" -> if (outgoing) "names" else "named by"
        else -> kind.replace('_', ' ')
    }
    return when {
        outgoing -> name
        // "Named by: <claim>" reads better from the entity than "named by this:".
        kind == "mentions" -> "$name:"
        else -> "$name this:"
    }
}

/**
 * A line in words, with its qualifier when it adds something: `detail` is the support type,
 * dependency type or contradiction status, which for plain support just repeats the kind.
 */
fun graphEdgeCaption(edge: GraphEdge, outgoing: Boolean): String {
    val name = graphEdgeName(edge.kind, outgoing).replaceFirstChar { it.uppercase() }
    val detail = edge.detail?.trim()?.replace('_', ' ')
    return when {
        detail.isNullOrEmpty() || detail == edge.kind.replace('_', ' ') -> name
        name.endsWith(":") -> "${name.dropLast(1)} ($detail):"
        else -> "$name ($detail)"
    }
}

// --- All notes: every live piece of evidence a person captured, spoken or written ---------------

const val NOTE_KIND_AUDIO = "audio"
const val NOTE_KIND_TEXT = "text"

@Serializable
data class NoteClaimCounts(
    val proposed: Int = 0,
    val accepted: Int = 0,
    @SerialName("in_doubt") val inDoubt: Int = 0,
)

@Serializable
data class NoteListItem(
    val id: String,
    @SerialName("space_id") val spaceId: String,
    val kind: String,
    @SerialName("source_type") val sourceType: String? = null,
    val title: String? = null,
    @SerialName("title_is_auto") val titleIsAuto: Boolean = false,
    val preview: String? = null,
    @SerialName("captured_at") val capturedAt: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("ingest_state") val ingestState: String = "available",
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("mission_id") val missionId: String? = null,
    @SerialName("transcript_edited_at") val transcriptEditedAt: String? = null,
    val claims: NoteClaimCounts = NoteClaimCounts(),
)

@Serializable
data class NoteList(
    val items: List<NoteListItem> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    /** Every match of the filters, not just this page. */
    val total: Int = 0,
)

@Serializable
data class NoteSegment(
    val id: String,
    val ordinal: Int = 0,
    val content: String,
    @SerialName("heading_path") val headingPath: List<String>? = null,
    val speaker: String? = null,
)

/** `GET /v1/notes/{id}`: the list item's fields, flat, and the segments. */
@Serializable
data class NoteDetail(
    val id: String,
    @SerialName("space_id") val spaceId: String,
    val kind: String = NOTE_KIND_TEXT,
    val title: String? = null,
    @SerialName("title_is_auto") val titleIsAuto: Boolean = false,
    @SerialName("captured_at") val capturedAt: String,
    @SerialName("ingest_state") val ingestState: String = "available",
    val claims: NoteClaimCounts = NoteClaimCounts(),
    val segments: List<NoteSegment> = emptyList(),
    /** The text of a note not yet processed. Not scanned for secrets: for reading only. */
    @SerialName("unprocessed_text") val unprocessedText: String? = null,
)
