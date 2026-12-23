package org.positronicbrain.robbie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoicesTest {
    private fun line(id: String, speaker: String?, content: String = "words of $id") =
        TranscriptSegment(id = id, ordinal = 0, content = content, speaker = speaker)

    private val talk = listOf(
        line("a", "speaker_2", "Short."),
        line("b", "speaker_1", "We move to Porto in May."),
        line("c", null),
        line("d", "speaker_2", "Meridian signs on Friday."),
        line("e", "Ines", "Fine."),
    )

    @Test
    fun `only a diarizer label is renamed for display`() {
        assertEquals("Voice 1", voiceLabel("speaker_1"))
        assertEquals("Voice 10", voiceLabel("speaker_10"))
        assertEquals("Ines", voiceLabel("Ines"))
        assertEquals("speaker_1b", voiceLabel("speaker_1b"))
        assertEquals("the speaker_1", voiceLabel("the speaker_1"))
    }

    @Test
    fun `whole words in a statement are shown as voices`() {
        assertEquals("Voice 1 asked Voice 12.", voicesShown("speaker_1 asked speaker_12."))
        assertEquals("my_speaker_1 and speaker_1x", voicesShown("my_speaker_1 and speaker_1x"))
    }

    @Test
    fun `a statement says which voices have no name`() {
        assertNull(unnamedNotice("Ines signs on Friday."))
        assertEquals("Voice 1 has no name yet.", unnamedNotice("speaker_1 signs. Voice 1 agrees."))
        assertEquals("Voice 2 and Voice 1 have no name yet.", unnamedNotice("Voice 2 asks speaker_1."))
        assertEquals(
            "Voice 1, Voice 2 and Voice 3 have no name yet.",
            unnamedNotice("speaker_1, speaker_2 and speaker_3 met."),
        )
        assertNull(unnamedNotice("Invoice 1 is due."))
    }

    @Test
    fun `lines are grouped by voice in order of first appearance, with the longest line`() {
        val voices = voicesOf(talk)
        assertEquals(listOf("speaker_2", "speaker_1", "Ines"), voices.map { it.label })
        assertEquals("d", voices[0].longest.id)
        assertEquals(listOf("a", "d"), voices[0].lines.map { it.id })
        assertEquals(true, hasUnnamedVoice(talk))
        assertEquals(false, hasUnnamedVoice(listOf(line("e", "Ines"), line("c", null))))
    }

    @Test
    fun `naming sends every line of a changed voice, without content`() {
        val patches = namingPatches(talk, mapOf("speaker_2" to "  Lucia ", "speaker_1" to "", "Ines" to "Ines"))
        assertEquals(
            listOf(listOf(TranscriptPatch("a", speaker = "Lucia"), TranscriptPatch("d", speaker = "Lucia"))),
            patches,
        )
        assertEquals(emptyList<List<TranscriptPatch>>(), namingPatches(talk, mapOf("Ines" to "")))
    }

    @Test
    fun `two voices may get one name, cut to a hundred characters`() {
        val long = "M".repeat(120)
        val patches = namingPatches(talk, mapOf("speaker_2" to long, "speaker_1" to long)).single()
        assertEquals(listOf("a", "b", "d"), patches.map { it.id })
        assertEquals(setOf("M".repeat(100)), patches.map { it.speaker }.toSet())
    }

    @Test
    fun `a typed Voice N means that voice of the note`() {
        val labels = listOf("speaker_1", "speaker_2")
        assertEquals("speaker_2", typedVoice("Voice 2", labels))
        assertEquals("Voice 7", typedVoice("Voice 7", labels))
        assertEquals("Voice ", typedVoice("Voice ", labels))
        assertEquals(listOf("b"), namingPatches(talk, mapOf("speaker_1" to "Voice 2")).single().map { it.id })
        assertEquals(emptyList<List<TranscriptPatch>>(), namingPatches(talk, mapOf("speaker_1" to "Voice 1")))
    }

    @Test
    fun `long recordings go in batches of 500`() {
        val lines = (1..1201).map { line("l$it", if (it % 2 == 0) "speaker_1" else "speaker_2") }
        val patches = namingPatches(lines, mapOf("speaker_1" to "Ines", "speaker_2" to "Lucia"))
        assertEquals(listOf(500, 500, 201), patches.map { it.size })
        assertEquals(1201, patches.flatten().map { it.id }.toSet().size)
    }

    private fun queued(patches: List<TranscriptPatch>, note: String = "n1") =
        transcriptCorrectionCommand("porto", note, patches)

    @Test
    fun `naming again while the first is still queued keeps both`() {
        val first = queued(namingPatches(talk, mapOf("speaker_2" to "Lucia")).single())
        val seen = withQueued(talk, "n1", listOf(first))
        assertEquals("Lucia", seen.first().speaker)
        val second = queued(namingPatches(seen, mapOf("speaker_1" to "Mariana", "Lucia" to "Ines")).single())
        val after = withQueued(talk, "n1", listOf(first, second))
        assertEquals(listOf("Ines", "Mariana", null, "Ines", "Ines"), after.map { it.speaker })
        assertEquals("speaker_2", after.first().originalSpeaker)
        assertEquals("Short.", after.first().content)
    }

    @Test
    fun `only waiting corrections of this note are laid over it`() {
        val other = queued(listOf(TranscriptPatch("a", speaker = "Lucia")), note = "n2")
        val refused = queued(listOf(TranscriptPatch("a", speaker = "Lucia"))).copy(state = PendingCommand.STATE_REFUSED)
        val sent = queued(listOf(TranscriptPatch("a", speaker = "Lucia"))).copy(state = PendingCommand.STATE_SENT)
        assertEquals(talk, withQueued(talk, "n1", listOf(other, refused, sent)))
    }

    @Test
    fun `claim points of a graph are shown with voices, others as they are`() {
        val graph = BeliefGraph(
            nodes = listOf(
                GraphNode(id = "c", kind = "claim", label = "speaker_1 signs", spaceId = "porto"),
                GraphNode(id = "e", kind = "evidence", label = "speaker_1.ogg", spaceId = "porto"),
            ),
        )
        assertEquals(listOf("Voice 1 signs", "speaker_1.ogg"), graph.voicesShown().nodes.map { it.label })
    }

    @Test
    fun `a proposal may say which note it came from`() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        fun read(extra: String) = json.decodeFromString(
            ReviewClaim.serializer(),
            """{"id":"c","space_id":"porto","statement":"x","review_state":"proposed","created_at":"2026-12-22T00:00:00Z"$extra}""",
        ).evidenceId
        assertEquals("n1", read(",\"evidence_id\":\"n1\""))
        assertNull(read(""","evidence_id":null"""))
        assertNull(read(""))
    }
}
