package org.positronicbrain.robbie.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `GET /v1/open-loops`, paged, and `mission.create` / `mission.transition` in the batch. */
class OpenLoopsAndMissionCommandsTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val space = "01930000-0000-7000-8000-0000000000b0"

    // --- The open-loop list ------------------------------------------------------------------

    private val page = """
        {"items":[
          {"id":"l1","space_id":"$space","mission_id":"m1","mission_title":"Halcyon audit",
           "question":"Who signs off?","loop_type":"waiting_on","status":"open","blocked_on":"Lucia",
           "due_at":null,"answer":null,"answered_at":null,
           "proposal":{"is_proposal":true,"answer":"Ines signs","proposed_at":"2026-12-02T00:00:00Z",
                       "proposed_by_agent_id":"a1"},
           "created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-02T00:00:00Z"},
          {"id":"l2","space_id":"$space","mission_id":null,"mission_title":null,
           "question":"Call Mariana about Porto?","loop_type":"question","status":"open","blocked_on":null,
           "due_at":"2026-12-30T00:00:00Z","answer":null,"answered_at":null,"proposal":null,
           "created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z"}
        ],"next_cursor":"c2"}
    """.trimIndent()

    @Test
    fun `the open-loop list decodes with and without a proposal or a mission`() {
        val list = json.decodeFromString(OpenLoopList.serializer(), page)
        assertEquals("c2", list.nextCursor)
        val withMission = list.items[0]
        assertEquals("Halcyon audit", withMission.missionTitle)
        assertEquals("Ines signs", withMission.proposal?.answer)
        assertNull(withMission.answer)
        val loose = list.items[1]
        assertNull(loose.missionId)
        assertNull(loose.missionTitle)
        assertNull(loose.proposal)
    }

    @Test
    fun `a proposal is never read as an answer`() {
        val question = json.decodeFromString(OpenLoopList.serializer(), page).items[0].toOpenQuestion()
        assertEquals("Ines signs", question.loop.proposedAnswer)
        assertEquals(OpenQuestionState.PROPOSED, openQuestionState(question.loop))
        assertEquals("m1", question.missionId)
        assertEquals("Halcyon audit", question.missionTitle)
    }

    @Test
    fun `a loose question has no mission`() {
        val question = json.decodeFromString(OpenLoopList.serializer(), page).items[1].toOpenQuestion()
        assertNull(question.missionId)
        assertNull(question.missionTitle)
        assertEquals(OpenQuestionState.OPEN, openQuestionState(question.loop, java.time.Instant.parse("2026-12-21T00:00:00Z")))
    }

    @Test
    fun `an unknown field or a null cursor still decodes`() {
        val list = json.decodeFromString(
            OpenLoopList.serializer(),
            """{"items":[],"next_cursor":null,"something_new":1}""",
        )
        assertTrue(list.items.isEmpty())
        assertNull(list.nextCursor)
    }

    // --- Pagination --------------------------------------------------------------------------

    @Test
    fun `pages are accumulated in order until there is no cursor`() = runTest {
        val pages = mapOf(
            null to (listOf(1, 2) to "a"),
            "a" to (listOf(3, 4) to "b"),
            "b" to (listOf(5) to null),
        )
        val seen = mutableListOf<String?>()
        val all = collectAllPages<Int> { cursor ->
            seen += cursor
            pages.getValue(cursor)
        }
        assertEquals(listOf(1, 2, 3, 4, 5), all)
        assertEquals(listOf(null, "a", "b"), seen)
    }

    @Test
    fun `a cursor that repeats stops the loop`() = runTest {
        var calls = 0
        val all = collectAllPages<Int> {
            calls += 1
            listOf(calls) to "same"
        }
        assertEquals(2, calls)
        assertEquals(listOf(1, 2), all)
    }

    @Test
    fun `the page limit bounds a server that never ends`() = runTest {
        var calls = 0
        collectAllPages<Int>(maxPages = 3) {
            calls += 1
            listOf(calls) to "c$calls"
        }
        assertEquals(3, calls)
    }

    @Test
    fun `the home counts every open question, not only those on missions`() {
        val summary = homeSummary(
            emptyList(), emptyList(), emptyList(), emptyList(), 0,
            listOf(MissionListItem(id = "m", title = "Halcyon", state = "active", openLoopCountRaw = JsonPrimitive("1"))),
            openQuestionCount = 4,
        )
        assertEquals(4, summary.openQuestions)
        assertEquals(4, summary.attention.single { it.kind == AttentionKind.OPEN_QUESTIONS }.count)
    }

    // --- Queued mission commands -------------------------------------------------------------

    @Test
    fun `a mission create carries only the body fields, trimmed`() {
        val command = missionCreateCommand(space, "  Porto office  ", " Sign the lease ", " Lease filed ", true)
        assertEquals("mission.create", command.commandType)
        val payload = Json.parseToJsonElement(command.payload).jsonObject
        assertEquals(setOf("title", "objective", "definition_of_done"), payload.keys)
        assertEquals("Porto office", payload.getValue("title").jsonPrimitive.content)
        assertEquals("Sign the lease", payload.getValue("objective").jsonPrimitive.content)
        assertEquals(MissionStates.ACTIVE, command.followUpState)
        assertEquals(hashPayload(Json.parseToJsonElement(command.payload)), command.payloadHash)
    }

    @Test
    fun `a refused creation keeps its reason for the mission list and leaves the pending one`() {
        val create = missionCreateCommand(space, "Lucia's move", "Find a flat", "", true)
            .copy(state = PendingCommand.STATE_REFUSED, refusedReason = "Created as a draft; start it.")
        assertTrue(pendingMissions(listOf(create)).isEmpty())
        val refused = refusedMissions(listOf(create)).single()
        assertEquals("Lucia's move", refused.title)
        assertEquals("Created as a draft; start it.", refused.reason)
    }

    @Test
    fun `a replayed create yields the same start follow-up id`() {
        val create = missionCreateCommand(space, "Halcyon", "Ship it", "", true)
        val result = BatchedCommandResult(
            clientCommandId = create.clientCommandId,
            status = "replayed",
            result = buildJsonObject {
                put("missionId", "8d6f1c2e-0000-4000-8000-000000000001")
                put("version", 1)
            },
        )
        val first = missionStartFollowUp(create, result)!!
        val second = missionStartFollowUp(create, result)!!
        assertEquals(first.clientCommandId, second.clientCommandId)
        assertEquals(followUpCommandId(create.clientCommandId), first.clientCommandId)
        assertFalse(first.clientCommandId == create.clientCommandId)
        assertEquals(1, first.expectedVersion)
        val noVersion = result.copy(result = buildJsonObject { put("missionId", "8d6f1c2e-0000-4000-8000-000000000001") })
        assertNull(missionStartFollowUp(create, noVersion))
    }

    @Test
    fun `a draft omits an empty definition of done and has no follow-up`() {
        val command = missionCreateCommand(space, "Meridian", "Plan it", "  ", false)
        val payload = Json.parseToJsonElement(command.payload).jsonObject
        assertFalse("definition_of_done" in payload)
        assertNull(command.followUpState)
    }

    @Test
    fun `a transition names the mission in the payload and the revision in the envelope`() = runTest {
        val command = missionTransitionCommand(space, "m1", "blocked", " waiting on Lucia ", expectedVersion = 4)
        val payload = Json.parseToJsonElement(command.payload).jsonObject
        assertEquals(setOf("mission_id", "to_state", "reason"), payload.keys)
        assertEquals("waiting on Lucia", payload.getValue("reason").jsonPrimitive.content)
        assertEquals(4, command.expectedVersion)

        val dao = FakeDao(command)
        val server = FakeServer()
        CommandSender(dao) { server }.drain()
        assertEquals(4, server.sent.single().expectedVersion)
        val wire = Json { encodeDefaults = false; explicitNulls = false }
            .encodeToString(CommandEnvelope.serializer(), server.sent.single())
        assertTrue(wire.contains("\"expected_version\":4"))
    }

    @Test
    fun `no revision means no expected_version on the wire`() {
        val envelope = CommandEnvelope("c", "d", "2026-12-21T00:00:00Z", space, "mission.create", "h", JsonObject(emptyMap()))
        val wire = Json { encodeDefaults = false; explicitNulls = false }
            .encodeToString(CommandEnvelope.serializer(), envelope)
        assertFalse(wire.contains("expected_version"))
    }

    @Test
    fun `queued missions and moves are read back for the pending state`() {
        val create = missionCreateCommand(space, "Porto office", "Sign the lease", null, true)
        val moveA = missionTransitionCommand(space, "m1", "active", null, 1).copy(issuedAtEpochMs = 10)
        val moveB = missionTransitionCommand(space, "m1", "review", null, 1).copy(issuedAtEpochMs = 20)
        val sent = missionTransitionCommand(space, "m2", "done", "ok", 1).copy(state = PendingCommand.STATE_SENT)
        val all = listOf(create, moveA, moveB, sent)

        val pending = pendingMissions(all).single()
        assertEquals("Porto office", pending.title)
        assertEquals(MissionStates.ACTIVE, pending.willBe)
        // The latest queued move wins; a move already sent is not pending.
        assertEquals(mapOf("m1" to "review"), pendingMissionMoves(all))
        assertTrue(pendingMissions(listOf(create.copy(state = PendingCommand.STATE_SENT))).isEmpty())
    }

    @Test
    fun `create and start writes the start once the server names the mission`() = runTest {
        val create = missionCreateCommand(space, "Porto office", "Sign the lease", null, true)
        val dao = FakeDao(create)
        val server = FakeServer { envelope ->
            val result = when (envelope.commandType) {
                "mission.create" -> buildJsonObject { put("missionId", "m-new"); put("version", 1) }
                else -> null
            }
            BatchedCommandResult(envelope.clientCommandId, "accepted", result = result)
        }

        val total = CommandSender(dao) { server }.drain()

        assertEquals(2, total.sent)
        val move = dao.rows.single { it.commandType == "mission.transition" }
        val payload = Json.parseToJsonElement(move.payload).jsonObject
        assertEquals("m-new", payload.getValue("mission_id").jsonPrimitive.content)
        assertEquals("active", payload.getValue("to_state").jsonPrimitive.content)
        assertEquals(PendingCommand.STATE_SENT, move.state)
    }

    @Test
    fun `a draft create writes no follow-up`() = runTest {
        val dao = FakeDao(missionCreateCommand(space, "Meridian", "Plan it", null, false))
        val server = FakeServer { envelope ->
            BatchedCommandResult(
                envelope.clientCommandId, "accepted",
                result = buildJsonObject { put("missionId", "m-new") },
            )
        }
        CommandSender(dao) { server }.drain()
        assertTrue(dao.rows.none { it.commandType == "mission.transition" })
    }

    @Test
    fun `a conflict on a move is refused with words about the mission changing`() = runTest {
        val move = missionTransitionCommand(space, "m1", "done", "shipped", expectedVersion = 2)
        val dao = FakeDao(move)
        val server = FakeServer { envelope ->
            BatchedCommandResult(
                envelope.clientCommandId, "rejected",
                problem = ProblemDetails(title = "Conflict", status = 409, detail = "version 3"),
            )
        }

        val result = CommandSender(dao) { server }.drain()

        assertEquals(1, result.refused)
        val row = dao.rows.single()
        assertEquals(PendingCommand.STATE_REFUSED, row.state)
        assertTrue(row.refusedReason!!.contains("changed somewhere else"))
    }

    @Test
    fun `a forbidden move says a person must do it`() {
        val reason = refusalReason("mission.transition", ProblemDetails(title = "Forbidden", status = 403, detail = "Agents cannot close."))
        assertTrue(reason.contains("as a person"))
        assertTrue(reason.contains("Agents cannot close."))
        // Other commands keep the server's own words.
        assertEquals("No such claim.", refusalReason("claim.accept", ProblemDetails(title = "Not Found", status = 404, detail = "No such claim.")))
    }

    // --- Fakes -------------------------------------------------------------------------------

    private class FakeDao(vararg initial: PendingCommand) : CommandDao {
        override suspend fun insertRow(command: PendingCommand) = error("insert is overridden")
        override suspend fun insertRowIfAbsent(command: PendingCommand) = error("insert is overridden")
        override suspend fun lastQueueOrder() = error("insert is overridden")
        override suspend fun setDecisionVersion(id: String, version: Int) = Unit
        val rows = initial.toMutableList()
        override suspend fun insert(command: PendingCommand) { rows += command }
        override suspend fun insertIfAbsent(command: PendingCommand) {
            if (rows.none { it.clientCommandId == command.clientCommandId }) rows += command
        }
        override fun watchAll(): Flow<List<PendingCommand>> = flowOf(rows)
        override suspend fun pending(limit: Int): List<PendingCommand> =
            rows.filter { it.state == PendingCommand.STATE_PENDING }.sortedBy { it.issuedAtEpochMs }.take(limit)
        override fun watchPendingCount(): Flow<Int> = flowOf(rows.count { it.state == PendingCommand.STATE_PENDING })
        override suspend fun markSent(id: String) = update(id) { it.copy(state = PendingCommand.STATE_SENT) }
        override suspend fun markRefused(id: String, reason: String) =
            update(id) { it.copy(state = PendingCommand.STATE_REFUSED, refusedReason = reason) }
        override suspend fun markSubmitted(id: String) = Unit
        override suspend fun markDeferred(id: String, error: String) = update(id) { it.copy(lastError = error) }
        override suspend fun refusedReason(id: String): String? = rows.firstOrNull { it.clientCommandId == id }?.refusedReason
        override suspend fun all(): List<PendingCommand> = rows.toList()
        override suspend fun claim(id: String, accountId: String) = Unit
        override suspend fun setSpace(id: String, spaceId: String) = Unit
        override suspend fun setPayload(id: String, payload: String, payloadHash: String) { rows.replaceAll { if (it.clientCommandId == id) it.copy(payload = payload, payloadHash = payloadHash) else it } }
        override suspend fun delete(id: String) { rows.removeAll { it.clientCommandId == id } }
        private fun update(id: String, change: (PendingCommand) -> PendingCommand) {
            val i = rows.indexOfFirst { it.clientCommandId == id }
            if (i >= 0) rows[i] = change(rows[i])
        }
        override suspend fun setEvidence(id: String, evidenceId: String) = Unit
        override suspend fun setListed(id: String) = Unit
    }

    private class FakeServer(
        private val answer: (CommandEnvelope) -> BatchedCommandResult = {
            BatchedCommandResult(it.clientCommandId, "accepted")
        },
    ) : CommandApi {
        var sent: List<CommandEnvelope> = emptyList()
        override suspend fun me(): MeResponse = MeResponse(user = User("u-1", "Alice"), deviceId = "d-1")
        override suspend fun submitClientCommands(commands: List<CommandEnvelope>): ClientCommandBatchResult {
            sent = commands
            return ClientCommandBatchResult(results = commands.map(answer))
        }
    }
}
