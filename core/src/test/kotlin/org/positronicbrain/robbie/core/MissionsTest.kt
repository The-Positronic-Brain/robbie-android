package org.positronicbrain.robbie.core

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionsTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private fun mission(id: String, state: String, priority: Int? = null, updated: String? = null, loops: Int? = 0) =
        MissionListItem(
            id = id,
            title = "Mission $id",
            state = state,
            priority = priority,
            updatedAt = updated,
            openLoopCountRaw = loops?.let { JsonPrimitive(it.toString()) },
        )

    @Test
    fun `the list decodes counts sent as strings or numbers`() {
        val body = """
            {"items":[
              {"id":"m1","space_id":"s","title":"Meridian launch","objective":"Ship it","state":"review",
               "priority":2,"due_at":null,"created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-02T00:00:00Z",
               "open_loop_count":"3","claims_needing_review":"1"},
              {"id":"m2","title":"Porto office","state":"active","open_loop_count":0}
            ],"next_cursor":null}
        """.trimIndent()
        val list = json.decodeFromString(MissionList.serializer(), body)
        assertEquals(3, list.items[0].openLoopCount)
        assertEquals(1, list.items[0].claimsInDoubt)
        assertEquals(2, list.items[0].priority)
        assertEquals(0, list.items[1].openLoopCount)
        assertNull(list.items[1].claimsInDoubt)
    }

    @Test
    fun `the snapshot decodes with a proposed answer`() {
        val body = """
            {"mission":{"id":"m1","organization_id":"o","space_id":"s","intent_id":null,"title":"Halcyon audit",
              "objective":"Close the audit","definition_of_done":"Signed report","state":"active","state_reason":null,
              "priority":0,"due_at":null,"closed_at":null,"created_by":null,"created_at":"2026-12-01T00:00:00Z",
              "updated_at":"2026-12-01T00:00:00Z","sensitivity":"internal"},
             "version":2,"revision":4,
             "open_loops":[{"id":"l1","question":"Who signs?","loop_type":"waiting_on","blocked_on":"Lucia",
               "due_at":null,"proposed_answer":"Ines signs","proposed_at":"2026-12-02T00:00:00Z"}],
             "recent_decisions":[],"verified_claims":[{"id":"c1","statement":"The report is due Friday","confidence":null}],
             "claims_needing_review":[],"open_contradictions":[],"artifacts":[]}
        """.trimIndent()
        val snapshot = json.decodeFromString(MissionSnapshot.serializer(), body)
        assertEquals("Signed report", snapshot.mission.definitionOfDone)
        // Two different numbers: only the version may go out as `expected_version`.
        assertEquals(2, snapshot.version)
        assertEquals(4, snapshot.revision)
        assertEquals("Ines signs", snapshot.openLoops.single().proposedAnswer)
        assertEquals(OpenQuestionState.PROPOSED, openQuestionState(snapshot.openLoops.single()))
    }

    @Test
    fun `transitions mirror the server's state machine`() {
        assertTrue(canTransitionMission("draft", "active"))
        assertFalse(canTransitionMission("draft", "blocked"))
        assertFalse(canTransitionMission("active", "active"))
        assertTrue(canTransitionMission("done", "active"))
        assertFalse(canTransitionMission("done", "review"))
        assertTrue(transitionNeedsReason("done"))
        assertTrue(transitionNeedsReason("blocked"))
        assertFalse(transitionNeedsReason("review"))
        // Every action offered is one the server accepts, and only the first is primary.
        for (state in MissionStates.ALL) {
            val actions = missionActions(state)
            assertTrue(actions.isNotEmpty())
            actions.forEach { assertTrue("$state -> ${it.toState}", canTransitionMission(state, it.toState)) }
            assertEquals(1, actions.count { it.primary })
            actions.forEach { assertEquals(transitionNeedsReason(it.toState), it.needsReason) }
        }
        assertEquals("Mark done", missionActions("review").first().label)
        assertEquals("Start", missionActions("draft").first().label)
        assertEquals(listOf("active"), missionActions("abandoned").map { it.toState })
        assertTrue(missionActions("active").first { it.toState == "done" }.closes)
    }

    @Test
    fun `missions group by what needs a person first`() {
        val groups = groupMissions(
            listOf(
                mission("a", "active", priority = 0, updated = "2026-12-01"),
                mission("b", "active", priority = 0, updated = "2026-12-03"),
                mission("c", "active", priority = 5, updated = "2026-11-01"),
                mission("d", "done"),
                mission("e", "review"),
                mission("f", "draft"),
                mission("g", "blocked"),
                mission("h", "abandoned"),
            ),
        )
        assertEquals(
            listOf(
                MissionGroupKind.NEEDS_YOU, MissionGroupKind.BLOCKED, MissionGroupKind.ACTIVE,
                MissionGroupKind.DRAFT, MissionGroupKind.CLOSED,
            ),
            groups.map { it.kind },
        )
        assertEquals(listOf("c", "b", "a"), groups.first { it.kind == MissionGroupKind.ACTIVE }.missions.map { it.id })
        assertEquals(setOf("d", "h"), groups.last().missions.map { it.id }.toSet())
        assertTrue(groupMissions(emptyList()).isEmpty())
    }

    @Test
    fun `open question totals are unknown rather than zero when a count is missing`() {
        assertEquals(5, openQuestionTotal(listOf(mission("a", "active", loops = 2), mission("b", "review", loops = 3))))
        // Closed missions do not count, even with loops left open.
        assertEquals(2, openQuestionTotal(listOf(mission("a", "active", loops = 2), mission("b", "done", loops = 9))))
        assertNull(openQuestionTotal(listOf(mission("a", "active", loops = 2), mission("b", "active", loops = null))))
        assertEquals(0, openQuestionTotal(emptyList()))
    }

    @Test
    fun `home counts open questions and missions waiting to close`() {
        val summary = homeSummary(
            emptyList(), emptyList(), emptyList(), emptyList(), 0,
            listOf(mission("a", "active", loops = 2), mission("b", "review", loops = 0)),
        )
        assertEquals(
            listOf(
                AttentionItem(AttentionKind.OPEN_QUESTIONS, 2),
                AttentionItem(AttentionKind.MISSIONS_TO_CLOSE, 1),
            ),
            summary.attention,
        )
        assertEquals("2 open questions", attentionLabel(summary.attention[0]))
        assertEquals("1 mission ready to close", attentionLabel(summary.attention[1]))
    }

    @Test
    fun `open questions are ordered proposals, overdue, then by due date`() {
        val now = Instant.parse("2026-12-21T12:00:00Z")
        fun q(id: String, due: String? = null, proposed: String? = null) =
            OpenQuestion(OpenLoop(id, "Question $id", dueAt = due, proposedAnswer = proposed), "m", "Mission", "s")
        val ordered = orderOpenQuestions(
            listOf(
                q("later", due = "2027-01-10T00:00:00Z"),
                q("none"),
                q("overdue", due = "2026-12-01T00:00:00Z"),
                q("proposed", proposed = "Porto"),
                q("soon", due = "2026-12-24T00:00:00Z"),
            ),
            now,
        )
        assertEquals(listOf("proposed", "overdue", "soon", "later", "none"), ordered.map { it.loop.id })
        assertEquals(OpenQuestionState.OVERDUE, openQuestionState(ordered[1].loop, now))
        assertEquals(OpenQuestionState.OPEN, openQuestionState(OpenLoop("x", "?", proposedAnswer = "  "), now))
    }

    @Test
    fun `answers and dismissals queue as client commands naming their loop`() {
        val answer = openLoopAnswerCommand("s", "l1", "  Ines signs ")
        assertEquals("open_loop.answer", answer.commandType)
        assertEquals("""{"open_loop_id":"l1","answer":"Ines signs"}""", answer.payload)
        assertEquals("l1", answer.decidedOpenLoopId())
        val dismiss = openLoopDismissCommand("s", "l2")
        assertEquals("open_loop.dismiss_answer", dismiss.commandType)
        assertEquals("l2", dismiss.decidedOpenLoopId())
        assertNull(claimRetractCommand("s", "c", "why").decidedOpenLoopId())
    }

    @Test
    fun `the timeline reads as sentences, newest first`() {
        val body = """
            {"items":[
              {"sequence":10,"event_type":"mission.created","aggregate_type":"mission","aggregate_id":"m",
               "actor_id":null,"occurred_at":"2026-12-01T00:00:00Z","payload":{"title":"Porto office"}},
              {"sequence":"12","event_type":"mission.transitioned","aggregate_type":"mission","aggregate_id":"m",
               "actor_id":"u","occurred_at":"2026-12-02T00:00:00Z","payload":{"from":"active","to":"blocked","reason":"Waiting on Mariana"}},
              {"sequence":11,"event_type":"open_loop.created","aggregate_type":"open_loop","aggregate_id":"l",
               "actor_id":"u","occurred_at":"2026-12-01T10:00:00Z","payload":{"loop_type":"risk","mission_id":"m"}},
              {"sequence":13,"event_type":"something.new","aggregate_type":"x","aggregate_id":"x",
               "actor_id":null,"occurred_at":"2026-12-03T00:00:00Z","payload":{}}
            ],"next_cursor":null}
        """.trimIndent()
        val timeline = json.decodeFromString(MissionTimeline.serializer(), body)
        val newest = timelineNewestFirst(timeline.items)
        assertEquals(listOf(13L, 12L, 11L, 10L), newest.map { it.sequence })
        val moved = describeTimeline(newest[1])
        assertEquals("Moved from Active to Blocked", moved.text)
        assertEquals("Waiting on Mariana", moved.detail)
        assertEquals("Risk raised", describeTimeline(newest[2]).text)
        assertEquals("Porto office", describeTimeline(newest[3]).detail)
        assertEquals("something new", describeTimeline(newest[0]).text)
    }

    @Test
    fun `a new mission needs a name and an objective`() {
        assertEquals("Give the mission a name.", missionDraftProblem(" ", "x"))
        assertEquals("Say what the mission is for.", missionDraftProblem("Porto office", ""))
        assertNull(missionDraftProblem("Porto office", "Sign the lease"))
        val body = Json { explicitNulls = false; encodeDefaults = false }.encodeToString(
            CreateMissionBody.serializer(),
            CreateMissionBody("id", "s", "Porto office", "Sign the lease"),
        )
        assertEquals(
            """{"client_command_id":"id","space_id":"s","title":"Porto office","objective":"Sign the lease"}""",
            body,
        )
    }

    @Test
    fun `claim standing follows the server's flags, contested first`() {
        val node = GraphNode("c", "claim", "x", "s", detail = "fact", reviewState = "proposed")
        assertEquals(ClaimStanding.PROPOSED, claimStatus(node, emptySet(), emptySet()).standing)
        assertEquals(
            ClaimStanding.IN_DOUBT,
            claimStatus(node.copy(reviewState = "accepted", needsReview = true), emptySet(), emptySet()).standing,
        )
        assertEquals(
            ClaimStanding.CONTESTED,
            claimStatus(node.copy(reviewState = "accepted", needsReview = true, contested = true), emptySet(), emptySet()).standing,
        )
        assertEquals(ClaimStanding.HELD, claimStatus(node.copy(reviewState = null), emptySet(), emptySet()).standing)
        assertEquals(ClaimStanding.WITHDRAWN, ClaimStatus(ClaimState.RETRACTED, contested = true).standing)
    }

    @Test
    fun `auto titles decode and default to false`() {
        val auto = json.decodeFromString(
            AudioEvidence.serializer(),
            """{"id":"e","space_id":"s","title":"About the Porto lease","title_is_auto":true,"ingest_state":"indexed","created_at":"2026-12-01T00:00:00Z"}""",
        )
        assertTrue(auto.titleIsAuto)
        val plain = json.decodeFromString(
            SearchHit.serializer(),
            """{"evidence_id":"e","space_id":"s","title":"Mine"}""",
        )
        assertFalse(plain.titleIsAuto)
    }
}
