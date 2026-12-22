package org.positronicbrain.robbie.core

import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Claims and the corrected notes they were made from (ADR 0028). */
class ClaimsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun claim(extra: String = "") = json.decodeFromString<ReviewClaim>(
        """{"id":"c1","space_id":"s1","statement":"Ines moves to Porto","review_state":"proposed",
           "created_at":"2026-01-01T00:00:00Z","support_count":"1"$extra}""",
    )

    private val corrected = claim(
        ""","version":3,"source_corrected":true,"source_corrected_at":"2026-01-02T00:00:00Z",
           "version_required":true,"replaces":[{"claim_id":"c0","statement":"Ines moves"}],
           "correction_of":{"claim_id":"c9","statement":"Ines stays"}""",
    )

    private fun PendingCommand.field(name: String) =
        Json.parseToJsonElement(payload).jsonObject[name]?.jsonPrimitive?.content

    @Test
    fun `the new fields are read, and an older server sends none`() {
        assertEquals(3, corrected.version)
        assertTrue(corrected.sourceCorrected)
        assertTrue(corrected.versionRequired)
        assertEquals("c0", corrected.replaces.single().claimId)
        assertEquals("c9", corrected.correctionOf?.claimId)

        val old = claim()
        assertNull(old.version)
        assertFalse(old.sourceCorrected)
        assertNull(old.correctionOf)
        assertTrue(old.replaces.isEmpty())
    }

    @Test
    fun `an accept names the version the person saw`() {
        assertEquals(3, corrected.acceptCommand().expectedVersion)
        assertEquals(0, claim(""","version":0""").acceptCommand().expectedVersion)
        assertNull(claim().acceptCommand().expectedVersion)
    }

    @Test
    fun `the old claim is replaced only when the person says so`() {
        assertNull(corrected.acceptCommand().field("replaces_claim_id"))
        assertNull(corrected.acceptCommand().replacedClaimId())
        val replacing = corrected.acceptCommand(replaceOld = true)
        assertEquals("c9", replacing.replacedClaimId())
        assertEquals("c1", replacing.decidedClaimId())
        assertNull(claim().acceptCommand(replaceOld = true).replacedClaimId())
    }

    @Test
    fun `a conflict is explained, whether or not the queued accept named a version`() {
        val conflict = ProblemDetails(type = "https://x/problems/version-conflict", status = 409)
        assertTrue(refusalReason("claim.accept", conflict).startsWith("The note was corrected"))
        assertTrue(refusalReason("claim.accept", conflict, versionSent = true).startsWith("This claim changed"))
        val other = ProblemDetails(type = "https://x/problems/idempotency-key-reused", status = 409, detail = "d")
        assertEquals("d", refusalReason("claim.accept", other))
    }

    @Test
    fun `a corrected source is put in words for what it happened to`() {
        assertNull(sourceCorrectedNotice(sourceCorrected = false, accepted = false))
        assertTrue(sourceCorrectedNotice(true, accepted = false)!!.endsWith("proposed."))
        assertTrue(sourceCorrectedNotice(true, accepted = true)!!.endsWith("accepted."))
    }

    @Test
    fun `notes are asked for while there are more`() = runBlocking {
        val answers = ArrayDeque(
            listOf(RereadCorrectedResult(notes = 100, more = true), RereadCorrectedResult(notes = 2, doubted = 1)),
        )
        val run = rereadWhileMore { answers.removeFirst() }
        assertEquals(102, run.notes)
        assertFalse(run.more)
        assertEquals("102 notes queued to be read again. 1 accepted claim needs a second look.", run.summary())
    }

    @Test
    fun `a server that always says more is not asked for ever`() = runBlocking {
        var calls = 0
        val run = rereadWhileMore(maxCalls = 5) {
            calls += 1
            RereadCorrectedResult(more = true)
        }
        assertEquals(5, calls)
        assertTrue(run.summary().endsWith("There are more; run it again."))
    }

    @Test
    fun `what was queued before a failure is still counted`() = runBlocking {
        var calls = 0
        val run = rereadWhileMore {
            if (++calls == 2) throw IOException("offline")
            RereadCorrectedResult(notes = 4, more = true)
        }
        assertEquals(4, run.notes)
        assertTrue(run.summary().startsWith("4 notes queued"))
        assertTrue(run.summary().contains("stopped before finishing: offline"))
    }

    @Test
    fun `a late answer about one note never reaches the screen of another`() {
        val requests = RequestGuard()
        val first = requests.next()
        assertTrue(requests.isCurrent(first))
        val second = requests.next()
        assertFalse(requests.isCurrent(first))
        assertTrue(requests.isCurrent(second))
        // Leaving the screen is a newer request too.
        requests.next()
        assertFalse(requests.isCurrent(second))
    }

    private val superseded = ProblemDetails(
        status = 400,
        detail = "A 'superseded' claim cannot be accepted. Propose a new claim instead",
    )

    @Test
    fun `a replaced proposal is explained and named by its words`() {
        val reason = refusalReason("claim.accept", superseded, versionSent = true)
        assertEquals(PROPOSAL_REPLACED, reason)
        val refused = claim().acceptCommand().copy(state = PendingCommand.STATE_REFUSED, refusedReason = reason)
        assertEquals(RefusedAccept("Ines moves to Porto", PROPOSAL_REPLACED), refusedAccept(refused, emptyList()))

        val newer = json.decodeFromString<ReviewClaim>(
            """{"id":"c2","space_id":"s1","statement":"Ines stays","review_state":"proposed",
               "created_at":"2026-01-01T00:00:00Z","replaces":[{"claim_id":"c1","statement":"Ines moves to Porto"}]}""",
        )
        assertEquals(NEWER_PROPOSAL_WAITING, refusedAccept(refused, listOf(newer)).reason)
        // Queued by an older build, which kept no words: the newer one still names it.
        assertEquals("Ines moves to Porto", refusedAccept(refused.copy(subject = null), listOf(newer)).title)
        assertEquals("A claim you accepted", refusedAccept(refused.copy(subject = null), null).title)
    }

    @Test
    fun `a refusal counts as an answer about claims, a waiting command does not`() {
        val waiting = claim().acceptCommand()
        assertTrue(claimAnswers(listOf(waiting)).isEmpty())
        val refused = waiting.copy(state = PendingCommand.STATE_REFUSED)
        assertEquals(setOf(waiting.clientCommandId), claimAnswers(listOf(refused)))
    }

    @Test
    fun `a note being processed is asked about with growing waits and then left`() = runBlocking {
        val waited = mutableListOf<Long>()
        var asked = 0
        askAgain(pause = { waited += it }) { asked += 1; Asked.NOT_YET }
        assertEquals(PROCESSING_WAITS_MS, waited)
        assertEquals(4, asked)

        waited.clear()
        askAgain(pause = { waited += it }) { Asked.DONE }
        assertEquals(listOf(5_000L), waited)
    }

    @Test
    fun `a busy server has not answered, a refusal has`() {
        fun failed(status: Int) = askedWithout(BrainError(ProblemDetails(title = "no", status = status)))
        listOf(0, 408, 429, 500, 503).forEach { assertEquals(Asked.UNREACHED, failed(it)) }
        listOf(400, 403, 404).forEach { assertEquals(Asked.NOT_YET, failed(it)) }
        assertEquals(Asked.UNREACHED, askedWithout(java.io.IOException("reset")))
    }

    @Test
    fun `questions that never reached the server use up no waits, and are bounded`() = runBlocking {
        val waited = mutableListOf<Long>()
        val answers = ArrayDeque(List(6) { Asked.UNREACHED } + listOf(Asked.NOT_YET, Asked.DONE))
        askAgain(pause = { waited += it }) { answers.removeFirst() }
        assertTrue(answers.isEmpty())
        assertEquals(listOf(5_000L) + List(6) { 40_000L } + listOf(10_000L), waited)

        var asked = 0
        askAgain(pause = {}) { asked += 1; Asked.UNREACHED }
        assertEquals(UNREACHED_TRIES, asked)
    }
}
