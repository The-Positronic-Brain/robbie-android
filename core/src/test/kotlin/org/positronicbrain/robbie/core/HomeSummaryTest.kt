package org.positronicbrain.robbie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSummaryTest {

    private fun note(id: String, state: String) =
        AudioEvidence(id = id, spaceId = "s", title = "Porto visit", ingestState = state, createdAt = "2026-12-01T10:00:00Z")

    private fun claim(id: String, inDoubt: Boolean = false) = ReviewClaim(
        id = id,
        spaceId = "s",
        statement = "Ines owns the Halcyon rollout",
        reviewState = "proposed",
        needsReviewSince = if (inDoubt) "2026-12-01T10:00:00Z" else null,
        createdAt = "2026-12-01T10:00:00Z",
    )

    private fun queued(id: String, state: String) = OutboxNote(
        id = id, filePath = "/x", mediaType = "audio/mp4", byteSize = 1, contentHash = "h",
        durationMs = 1000, spaceId = "s", title = null, diarize = false,
        recordedAtEpochMs = 0, state = state,
    )

    private fun command(id: String, state: String) = PendingCommand(
        clientCommandId = id, spaceId = "s", commandType = "claim.accept", payload = "{}",
        payloadHash = "h", issuedAtEpochMs = 0, state = state,
    )

    @Test
    fun `an unread review queue is unknown, not clear`() {
        val summary = homeSummary(emptyList(), emptyList(), emptyList(), null, 0, emptyList())
        assertNull(summary.proposals)
        assertFalse(summary.allClear)
        assertEquals("Your notes, and what came of them.", homeHeadline(summary))
    }

    @Test
    fun `an empty review queue with nothing waiting is all clear`() {
        val summary = homeSummary(listOf(note("n", "indexed")), emptyList(), emptyList(), emptyList(), 0, emptyList())
        assertTrue(summary.allClear)
        assertEquals("All caught up.", homeHeadline(summary))
    }

    @Test
    fun `attention is ordered by urgency and skips zeros`() {
        val summary = homeSummary(
            notes = listOf(note("a", "failed"), note("b", "parsed"), note("c", "stored"), note("d", "indexed")),
            queued = listOf(queued("q1", OutboxNote.STATE_PENDING), queued("q2", OutboxNote.STATE_SENT)),
            commands = listOf(command("c1", PendingCommand.STATE_REFUSED), command("c2", PendingCommand.STATE_PENDING)),
            review = listOf(claim("p1"), claim("p2"), claim("d1", inDoubt = true)),
            unread = 0,
            missions = listOf(
                MissionListItem("m1", "Meridian launch", "active"),
                MissionListItem("m2", "Porto office", "blocked"),
            ),
        )
        assertEquals(
            listOf(
                AttentionItem(AttentionKind.IN_DOUBT, 1),
                AttentionItem(AttentionKind.REFUSED, 1),
                AttentionItem(AttentionKind.PROPOSALS, 2),
                AttentionItem(AttentionKind.FAILED_NOTES, 1),
                AttentionItem(AttentionKind.WAITING_TO_SEND, 2),
            ),
            summary.attention,
        )
        assertEquals(2, summary.transcribing)
        assertEquals(2, summary.activeMissions)
        assertEquals(7, summary.attentionTotal)
        assertEquals("7 things need you.", homeHeadline(summary))
    }

    @Test
    fun `labels agree in number`() {
        assertEquals("1 proposal to review", attentionLabel(AttentionItem(AttentionKind.PROPOSALS, 1)))
        assertEquals("3 unread messages", attentionLabel(AttentionItem(AttentionKind.UNREAD, 3)))
        assertEquals("2 claims in doubt", attentionLabel(AttentionItem(AttentionKind.IN_DOUBT, 2)))
        assertEquals(
            "2 things need you.",
            homeHeadline(homeSummary(emptyList(), emptyList(), emptyList(), listOf(claim("a", true), claim("b", true)), 0, emptyList())),
        )
    }

    @Test
    fun `note stages map every server state`() {
        assertEquals(NoteStage.WAITING, noteStage("received"))
        assertEquals(NoteStage.TRANSCRIBING, noteStage("parsed"))
        assertEquals(NoteStage.READY, noteStage("available"))
        assertEquals(NoteStage.FAILED, noteStage("failed"))
        assertEquals(NoteStage.WAITING, noteStage("something-new"))
    }
}
