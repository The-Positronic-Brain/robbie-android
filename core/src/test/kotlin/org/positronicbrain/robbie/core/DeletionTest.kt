package org.positronicbrain.robbie.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DeletionTest {
    private val porto = Space(id = "s-1", name = "Porto")
    private val personal = Space(id = "s-2", name = "Ines", kind = "personal")

    @Test
    fun `a shared recording says for whom and what else goes`() {
        assertEquals(
            listOf(
                "Its recording and text are erased for good, for everybody in Porto.",
                "2 claims that came only from it are deleted too.",
                "1 claim with other sources stays, marked for you to check.",
                "It is removed from 3 missions.",
            ),
            deletionBody(NOTE_KIND_AUDIO, porto, DeletionPreview(true, 2, 1, 3)),
        )
    }

    @Test
    fun `a personal written note says only what applies`() {
        assertEquals(
            listOf("Its text is erased for good."),
            deletionBody(NOTE_KIND_TEXT, personal, DeletionPreview(canDelete = true)),
        )
        assertEquals(
            listOf(
                "Its text is erased for good.",
                "1 claim that came only from it is deleted too.",
                "2 claims with other sources stay, marked for you to check.",
                "It is removed from 1 mission.",
            ),
            deletionBody(NOTE_KIND_TEXT, personal, DeletionPreview(true, 1, 2, 1)),
        )
    }

    @Test
    fun `words for what has not been sent`() {
        assertEquals("It has not been sent. This recording is erased from this phone.", unsentDeletionBody(NOTE_KIND_AUDIO))
        assertEquals("It has not been sent. This note is erased from this phone.", unsentDeletionBody(NOTE_KIND_TEXT))
    }

    private class Server(private val failWith: Int? = null) : DeletionApi {
        override suspend fun deletionPreview(evidenceId: String) = DeletionPreview()
        override suspend fun deleteEvidence(evidenceId: String): DeletionResult {
            failWith?.let { throw BrainError(ProblemDetails(title = "no", status = it)) }
            return DeletionResult()
        }
    }

    @Test
    fun `already gone counts as deleted and a refusal does not`() = kotlinx.coroutines.test.runTest {
        Server().deleteNote("ev")
        Server(404).deleteNote("ev")
        val refused = runCatching { Server(403).deleteNote("ev") }.exceptionOrNull() as BrainError
        assertEquals("You may read this note but not delete it.", deletionProblem(refused))
        assertEquals(
            "The note was not deleted: the server could not be reached.",
            deletionProblem(java.io.IOException("x")),
        )
    }
}
