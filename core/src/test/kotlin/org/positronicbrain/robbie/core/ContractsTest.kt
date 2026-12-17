package org.positronicbrain.robbie.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What actually goes on the wire (spec §20.3).
 *
 * These tests exist because of a real bug: `kind` had a Kotlin default, this client encodes
 * with `encodeDefaults = false`, and a property equal to its default is dropped before it
 * leaves the phone — so every upload declaration went out without the field the server
 * requires. Nothing about the Kotlin looked wrong, and the app compiled.
 *
 * So every required field of every request body is asserted to be *present in the JSON*, not
 * merely set on the object. The two are not the same thing here.
 */
class ContractsTest {

    /** The same configuration `BrainClient` uses. That is the whole point. */
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    @Test
    fun `a claim proposal carries its kind`() {
        val payload = json.encodeToString(
            ProposeClaimBody.serializer(),
            ProposeClaimBody(
                clientCommandId = "cc-1",
                spaceId = "space-1",
                statement = "The client budget is fixed at 50k.",
                claimType = "constraint",
                support = listOf(
                    ClaimSupport(evidenceId = "ev-1", segmentId = "seg-1", excerpt = "fifty thousand"),
                ),
            ),
        )

        assertTrue(payload, payload.contains("\"claim_type\":\"constraint\""))
        assertTrue(payload, payload.contains("\"space_id\":\"space-1\""))
        assertTrue(payload, payload.contains("\"client_command_id\":\"cc-1\""))
        // Both halves of the citation: the recording can be played back, the segment is the
        // span the claim was drawn from.
        assertTrue(payload, payload.contains("\"evidence_id\":\"ev-1\""))
        assertTrue(payload, payload.contains("\"segment_id\":\"seg-1\""))
    }

    @Test
    fun `a claim with no mission omits the field rather than sending null`() {
        val payload = json.encodeToString(
            ProposeClaimBody.serializer(),
            ProposeClaimBody(
                clientCommandId = "cc-2",
                spaceId = "space-1",
                statement = "Anything.",
                claimType = "fact",
            ),
        )
        // The server's schema has `mission_id` optional, not nullable. An explicit null would
        // be a validation failure rather than "no mission".
        assertFalse(payload, payload.contains("mission_id"))
    }

    @Test
    fun `a transcript correction sends only what it was given`() {
        val payload = json.encodeToString(
            CorrectTranscriptBody.serializer(),
            CorrectTranscriptBody(
                clientCommandId = "cc-3",
                segments = listOf(
                    TranscriptPatch(id = "seg-1", content = "Robbie will need the new column"),
                    // Speaker only: the words on this line were never touched and must not move.
                    TranscriptPatch(id = "seg-2", speaker = "speaker_2"),
                    // An empty label is how this client clears a voice — a Kotlin null would be
                    // dropped by `explicitNulls = false` and mean "leave it alone" instead.
                    TranscriptPatch(id = "seg-3", speaker = ""),
                ),
            ),
        )

        val decoded = json.decodeFromString(CorrectTranscriptBody.serializer(), payload)
        assertEquals(3, decoded.segments.size)
        assertEquals("Robbie will need the new column", decoded.segments[0].content)
        assertNull(decoded.segments[1].content)
        assertEquals("speaker_2", decoded.segments[1].speaker)
        assertEquals("", decoded.segments[2].speaker)
    }

    @Test
    fun `a transcript reports which lines a person corrected`() {
        val wire = """
            {
              "id": "ev-1",
              "space_id": "space-1",
              "ingest_state": "segmented",
              "created_at": "2026-09-02T10:00:00Z",
              "transcript_edited_at": "2026-09-02T11:00:00Z",
              "transcript": [
                {"id": "seg-1", "ordinal": 0, "content": "as heard", "start_ms": 0,
                 "end_ms": 1000, "speaker": null, "original_content": null,
                 "original_speaker": null, "edited_at": null},
                {"id": "seg-2", "ordinal": 1, "content": "as fixed", "start_ms": 1000,
                 "end_ms": 2000, "speaker": "speaker_1",
                 "original_content": "as misheard", "original_speaker": null,
                 "edited_at": "2026-09-02T11:00:00Z"}
              ]
            }
        """.trimIndent()

        val detail = json.decodeFromString(AudioEvidenceDetail.serializer(), wire)
        assertFalse(detail.transcript[0].corrected)
        assertTrue(detail.transcript[1].corrected)
        // Kept so the screen can show what the model produced and offer to put it back.
        assertEquals("as misheard", detail.transcript[1].originalContent)
        assertEquals("2026-09-02T11:00:00Z", detail.transcriptEditedAt)
    }

    @Test
    fun `a note from a server that has never heard of corrections still parses`() {
        // The fields added by migration 0019 are absent from an older server's response. A
        // client that crashed on that would make upgrading the two halves an atomic operation.
        val wire = """
            {"id":"ev-1","space_id":"s","ingest_state":"stored","created_at":"2026-09-02T10:00:00Z",
             "transcript":[{"id":"seg-1","ordinal":0,"content":"hello"}]}
        """.trimIndent()

        val detail = json.decodeFromString(AudioEvidenceDetail.serializer(), wire)
        assertNull(detail.transcriptEditedAt)
        assertFalse(detail.transcript[0].corrected)
        assertEquals("hello", detail.transcript[0].content)
    }

    @Test
    fun `an upload declaration still carries every required field`() {
        val payload = json.encodeToString(
            CreateUploadBody.serializer(),
            CreateUploadBody(
                spaceId = "space-1",
                kind = "audio",
                mediaType = "audio/ogg",
                byteSize = 4096,
            ),
        )
        // The regression this whole file exists for.
        assertTrue(payload, payload.contains("\"kind\":\"audio\""))
        assertTrue(payload, payload.contains("\"media_type\":\"audio/ogg\""))
        assertTrue(payload, payload.contains("\"byte_size\":4096"))
    }

    @Test
    fun `a review queue decodes the count the server actually sends`() {
        // Postgres count(*) arrives as a string from node-postgres. Both forms must decode.
        val body = """
            {"items":[
              {"id":"c1","space_id":"s1","mission_id":null,"statement":"Budget is 50k.",
               "claim_type":"constraint","review_state":"proposed","confidence":0.8,
               "source_type":"model","model_id":"qwen3","needs_review_reason":null,
               "needs_review_since":null,"created_at":"2026-12-17T10:00:00Z",
               "support_count":"2"},
              {"id":"c2","space_id":"s1","statement":"Ship on Friday.",
               "review_state":"accepted","needs_review_reason":"A premise was retracted",
               "needs_review_since":"2026-12-17T11:00:00Z","created_at":"2026-12-16T09:00:00Z",
               "support_count":0}
            ],"next_cursor":null}
        """.trimIndent()
        val queue = json.decodeFromString(ReviewQueue.serializer(), body)
        assertEquals(2, queue.items.size)
        assertEquals(2, queue.items[0].supportCount)
        assertFalse(queue.items[0].inDoubt)
        assertEquals(0, queue.items[1].supportCount)
        assertTrue(queue.items[1].inDoubt)
        assertNull(queue.items[1].missionId)
    }

    @Test
    fun `beliefs decode what the server sends, nulls and extra fields included`() {
        // The shape of a real `GET /v1/claims/as-of` response, with the wording replaced.
        val body = """
            {"known_at":"2026-12-17 16:40:01.5-05","valid_at":"2026-12-17 16:40:01.5-05",
             "truncated":true,
             "items":[{"id":"c1","space_id":"s1","mission_id":null,
                       "statement":"The delivery is in March","claim_type":"fact",
                       "confidence":null,"sensitivity":"internal",
                       "accepted_at":"2026-12-17T15:35:46.649Z","retracted_at":null,
                       "superseded_at":null,"valid_from":"2026-12-17T15:35:46.649Z",
                       "valid_to":null}]}
        """.trimIndent()
        val beliefs = json.decodeFromString(Beliefs.serializer(), body)
        assertTrue(beliefs.truncated)
        assertEquals("The delivery is in March", beliefs.items.single().statement)
        assertEquals("2026-12-17T15:35:46.649Z", beliefs.items.single().acceptedAt)
        assertNull(beliefs.items.single().confidence)
    }

    @Test
    fun `withdrawing a belief sends the claim and a reason`() {
        val command = claimRetractCommand("s1", "c1", "  It no longer holds  ")
        assertEquals("claim.retract", command.commandType)
        assertTrue(command.payload.contains("\"claim_id\":\"c1\""))
        assertTrue(command.payload.contains("\"reason\":\"It no longer holds\""))
        assertEquals("c1", command.decidedClaimId())
    }

    @Test
    fun `a cut list misses only older claims when the server says it kept the newest`() {
        val body = """{"items":[],"truncated":true,"order":"newest"}"""
        assertTrue(json.decodeFromString(Beliefs.serializer(), body).missesOnlyOlder)
    }

    @Test
    fun `a cut list from a server that does not say its order is not called the most recent`() {
        // A server from before `order` ignores the parameter, returns the oldest page and says
        // nothing about it. Timestamps are not consulted: equal ones are ordered by id.
        val body = """{"items":[],"truncated":true}"""
        assertFalse(json.decodeFromString(Beliefs.serializer(), body).missesOnlyOlder)
        val oldest = """{"items":[],"truncated":true,"order":"oldest"}"""
        assertFalse(json.decodeFromString(Beliefs.serializer(), oldest).missesOnlyOlder)
    }

    @Test
    fun `an uncut list misses nothing, whatever the server says about order`() {
        assertTrue(json.decodeFromString(Beliefs.serializer(), """{"items":[]}""").missesOnlyOlder)
    }

    @Test
    fun `a search response decodes with its quoted passages`() {
        val body = """
            {"hits":[{"evidence_id":"e1","space_id":"s1","title":"Standup","score":0.8,
              "matched_by":["lexical"],"citations":[{"segment_id":"g1","evidence_id":"e1",
              "start_offset":0,"end_offset":5,"snippet":"ship the release"}],
              "created_at":"2026-12-17T10:00:00Z","source_type":"device"}],
             "searched_space_ids":["s1"],"total_candidates":1,"took_ms":3,
             "degraded":["no semantic index"]}
        """.trimIndent()
        val response = json.decodeFromString(SearchResponse.serializer(), body)
        assertEquals("ship the release", response.hits.single().citations.single().snippet)
        assertEquals(listOf("no semantic index"), response.degraded)
    }

    @Test
    fun `shared text becomes a draft, with the subject as title only when there is one`() {
        assertEquals("" to "Page\nhttps://example.org", sharedDraft(null, "  Page\nhttps://example.org "))
        assertEquals("A long title" to "body", sharedDraft("  A  long\ttitle ", "body"))
        assertNull(sharedDraft("subject only", "   "))
        assertNull(sharedDraft(null, null))
    }
}

/**
 * Which lines a correction actually sends (spec §3.9, §10.2).
 *
 * The rule is small and every part of it is load-bearing, which is the combination that gets
 * something wrong quietly: a request that succeeds while recording a different act than the
 * one the person performed.
 */
class TranscriptDiffTest {

    private fun line(id: String, content: String, speaker: String? = null) =
        TranscriptSegment(id = id, ordinal = 0, content = content, speaker = speaker)

    private val transcript = listOf(
        line("seg-1", "we are moving to postgres eighteen"),
        line("seg-2", "rob easy will need the new column", speaker = "speaker_1"),
    )

    private fun edits(vararg pairs: Pair<String, TranscriptEdit>) = mapOf(*pairs)

    @Test
    fun `only the lines that changed are sent`() {
        val patches = transcriptPatches(
            transcript,
            edits(
                "seg-1" to TranscriptEdit("we are moving to postgres eighteen", ""),
                "seg-2" to TranscriptEdit("Robbie will need the new column", "speaker_1"),
            ),
        )

        assertEquals(1, patches.size)
        assertEquals("seg-2", patches[0].id)
        assertEquals("Robbie will need the new column", patches[0].content)
    }

    @Test
    fun `a line the person never opened is not sent`() {
        // A screen builds a draft for every line so each has a field to type into. Absent from
        // the map and identical to the original must behave the same way.
        assertTrue(transcriptPatches(transcript, edits()).isEmpty())
    }

    @Test
    fun `trailing whitespace is not a correction`() {
        val patches = transcriptPatches(
            transcript,
            edits("seg-1" to TranscriptEdit("  we are moving to postgres eighteen  ", "")),
        )
        assertTrue(patches.isEmpty())
    }

    @Test
    fun `changing only the voice sends the line`() {
        val patches = transcriptPatches(
            transcript,
            edits("seg-2" to TranscriptEdit("rob easy will need the new column", "speaker_2")),
        )
        assertEquals(1, patches.size)
        assertEquals("speaker_2", patches[0].speaker)
        // The words are sent too, unchanged. The server compares rather than assuming, so a
        // line that says only "the speaker moved" and a line that says "both are as follows"
        // reach the same state.
        assertEquals("rob easy will need the new column", patches[0].content)
    }

    @Test
    fun `clearing a voice is a change, and travels as an empty label`() {
        val patches = transcriptPatches(
            transcript,
            edits("seg-2" to TranscriptEdit("rob easy will need the new column", "")),
        )
        assertEquals(1, patches.size)
        // Not null: `explicitNulls = false` would drop a null field entirely, and the server
        // would read the omission as "leave the voice alone".
        assertEquals("", patches[0].speaker)
    }

    @Test
    fun `an emptied line is held back rather than sent`() {
        val edits = edits(
            "seg-1" to TranscriptEdit("   ", ""),
            "seg-2" to TranscriptEdit("Robbie will need the new column", "speaker_1"),
        )

        // The server refuses an empty line and refuses the whole request with it. One blank
        // field must not cost someone every other correction in the same pass.
        val patches = transcriptPatches(transcript, edits)
        assertEquals(1, patches.size)
        assertEquals("seg-2", patches[0].id)
        // And the screen can say which line to fix.
        assertEquals(listOf("seg-1"), emptied(transcript, edits))
    }

    @Test
    fun `nothing is emptied when nothing is blank`() {
        assertTrue(
            emptied(transcript, edits("seg-1" to TranscriptEdit("something", ""))).isEmpty(),
        )
    }
}

