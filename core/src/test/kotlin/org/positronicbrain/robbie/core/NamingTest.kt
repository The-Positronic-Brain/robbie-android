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
import org.junit.Test

class NamingTest {
    @Test
    fun `a name is trimmed, without control characters, and blank means none`() {
        assertEquals("Porto  lease", noteName("  Porto \u0007 lease\n"))
        assertEquals(MAX_NOTE_NAME, noteName("a".repeat(600))!!.length)
        assertNull(noteName(" \n\t "))
    }

    @Test
    fun `renaming sends the name or null, and the probe cannot change anything`() = runTest {
        val sent = mutableListOf<String>()
        val answers = ArrayDeque(
            listOf(
                200 to """{"title":"Porto","title_is_auto":false}""",
                200 to """{"title":null,"title_is_auto":false}""",
                400 to """{"status":400}""",
                404 to """{"status":404}""",
                503 to """{"status":503}""",
            ),
        )
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            sent += "${request.method} ${request.url.encodedPath} $body"
            val (code, answer) = answers.removeFirst()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("")
                .body(answer.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val client = BrainClient("https://brain.invalid", "org", { "token" }, http)

        assertEquals("Porto", client.renameNote("ev-1", "Porto").title)
        client.renameNote("ev-1", null)
        assertEquals(true, client.canRenameNotes())
        assertEquals(false, client.canRenameNotes())
        assertNull(client.canRenameNotes())

        assertEquals("""PATCH /v1/evidence/ev-1 {"title":"Porto"}""", sent[0])
        assertEquals("""PATCH /v1/evidence/ev-1 {"title":null}""", sent[1])
        assertEquals("""PATCH /v1/evidence/00000000-0000-0000-0000-000000000000 {"title":{}}""", sent[2])
    }
}
