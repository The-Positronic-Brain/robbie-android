package org.positronicbrain.robbie.core

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovingTest {
    private val own = Space("ines-private", "Ines", "personal", "owner")
    private val porto = Space("porto", "Porto", "project", "editor")
    private val meridian = Space("meridian", "Meridian", "project", "reader")
    private val halcyon = Space("halcyon", "Halcyon", "team", "owner")

    @Test
    fun `a mission may go to any other organization that can be written`() {
        assertEquals(
            listOf("ines-private", "halcyon"),
            moveTargets(listOf(porto, meridian, halcyon, own), "porto").map { it.id }.sortedByDescending { it == own.id },
        )
    }

    @Test
    fun `the words say who will see it, who will not and what stays behind`() {
        assertEquals(
            listOf(
                "Everybody in Halcyon will see it, with its questions and decisions.",
                "People in Porto will no longer see it.",
                "2 notes stay in Porto and leave the mission.",
                "1 claim stays in Porto and leaves the mission.",
                "Links to those notes are not restored if you move it back.",
            ),
            moveWords(porto, halcyon, MissionMovePreview(true, notesUnlinked = 2, claimsUnlinked = 1)),
        )
        assertEquals(
            listOf("Only you will see it, with its questions and decisions."),
            moveWords(null, own, MissionMovePreview(true)).take(1),
        )
        assertEquals(1, moveWords(own, halcyon, MissionMovePreview(true)).size)
    }

    @Test
    fun `anything of this mission still to be sent holds the move`() {
        fun row(command: PendingCommand) = command.copy(accountId = "ines")
        val mine = listOf(
            row(missionTransitionCommand("porto", "m1", "blocked", "rain", 1)),
            row(textCaptureCommand("porto", "Lucia", null, "m1")),
            row(openLoopAnswerCommand("porto", "loop-1", "Mariana")),
        )
        val others = listOf(
            row(missionTransitionCommand("porto", "m2", "blocked", "rain", 1)),
            row(openLoopAnswerCommand("porto", "loop-9", "Mariana")),
            row(textCaptureCommand("porto", "sent", null, "m1")).copy(state = PendingCommand.STATE_SENT),
            textCaptureCommand("porto", "somebody else's", null, "m1").copy(accountId = "lucia"),
        )
        val recording = OutboxNote(
            id = "r1", filePath = "/r1", mediaType = "audio/ogg", byteSize = 1, contentHash = "h", durationMs = 1,
            spaceId = "porto", title = null, diarize = false, recordedAtEpochMs = 1, accountId = "ines", missionId = "m1",
        )
        val recordings = listOf(recording, recording.copy(id = "r2", state = OutboxNote.STATE_SENT))

        assertEquals(4, heldForMission("m1", setOf("loop-1"), mine + others, recordings, "ines"))
        assertEquals(0, heldForMission("m3", emptySet(), mine, recordings, "ines"))
        assertTrue(heldWords(1).startsWith("1 change for this mission is"))
    }

    @Test
    fun `once moved, nothing that stayed behind is still shown on the mission`() {
        val before = MissionSnapshot(
            mission = Mission(id = "m1", spaceId = "porto", title = "Water"),
            version = 3,
            linkedNotes = listOf(),
            entities = listOf(),
            verifiedClaims = listOf(MissionClaim(id = "c1", statement = "Lucia fills it")),
        )

        val after = before.after(MissionMoved("halcyon", 4))

        assertEquals("halcyon" to 4, after.mission.spaceId to after.version)
        assertTrue(after.verifiedClaims.isEmpty())
        assertNull(before.copy(linkedNotes = null).after(MissionMoved("halcyon")).linkedNotes)
    }

    @Test
    fun `the server is asked about a target and told the version seen`() = runTest {
        val sent = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = request.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
            sent += "${request.method} ${request.url.encodedPath}?${request.url.encodedQuery} $body"
            val answer = if (request.method == "GET") {
                """{"can_move":true,"notes_unlinked":2,"claims_unlinked":0,"questions":1}"""
            } else {
                """{"mission_id":"m1","space_id":"halcyon","version":4,"notes_unlinked":2,"claims_unlinked":0}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("")
                .body(answer.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val client = BrainClient("https://brain.invalid", "org", { "token" }, http)

        assertEquals(2, client.missionMove("m1", "halcyon").notesUnlinked)
        assertEquals(4, client.moveMission("m1", "halcyon", 3).version)
        client.missionMove("m1")

        assertEquals("GET /v1/missions/m1/move?to=halcyon ", sent[0])
        assertEquals("""POST /v1/missions/m1/move?null {"to_space_id":"halcyon","expected_version":3}""", sent[1])
        assertEquals("GET /v1/missions/m1/move?null ", sent[2])
    }
}
