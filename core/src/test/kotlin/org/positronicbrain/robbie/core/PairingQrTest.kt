package org.positronicbrain.robbie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CODE = "A1B2C-D3E4F-G5H6J-K7M8N"

private fun payload(server: String = "https%3A%2F%2Frobbie.example.com", code: String = CODE, v: String = "1") =
    "robbie://pair?v=$v&server=$server&code=$code"

class PairingQrTest {
    private fun valid(text: String): PairingQr = (parsePairingQr(text) as PairingScan.Valid).qr

    private fun refused(vararg texts: String) = texts.forEach {
        assertEquals(it, PairingScan.NotRobbie, parsePairingQr(it))
    }

    @Test
    fun readsWhatTheWebShows() {
        val qr = valid(payload())
        assertEquals("https://robbie.example.com", qr.server)
        assertEquals("robbie.example.com", qr.host)
        assertEquals(CODE, qr.code)
        assertTrue(qr.isHttps)
    }

    @Test
    fun readsAddressesWithPortsAndIpHosts() {
        assertEquals("http://192.168.1.20:8095", valid(payload("http%3A%2F%2F192.168.1.20%3A8095")).server)
        assertFalse(valid(payload("http%3A%2F%2F192.168.1.20")).isHttps)
        assertEquals("::1", valid(payload("http%3A%2F%2F%5B%3A%3A1%5D%3A8080")).host)
        assertEquals("https://robbie.example.com", valid(payload("HTTPS%3A%2F%2FRobbie.Example.com")).server)
        // The order of the parameters is not part of the meaning.
        assertNotNull(valid("robbie://pair?code=$CODE&server=https%3A%2F%2Fa.example&v=1"))
    }

    @Test
    fun theCodeNeverShowsInText() {
        assertFalse(valid(payload()).toString().contains("A1B2C"))
        assertFalse(parsePairingQr(payload()).toString().contains("A1B2C"))
    }

    @Test
    fun refusesAnotherSchemeOrHost() = refused(
        payload().replace("robbie://", "https://"),
        payload().replace("robbie://", "ROBBIE://"),
        payload().replace("robbie://", "robbie:"),
        payload().replace("//pair?", "//enroll?"),
        payload().replace("//pair?", "//pair/?"),
        payload().replace("//pair?", "//user@pair?"),
        "https://robbie.example.com",
        "",
    )

    @Test
    fun refusesDuplicatedMissingAndExtraParameters() = refused(
        payload() + "&server=https%3A%2F%2Fevil.example",
        payload() + "&code=$CODE",
        payload() + "&v=1",
        payload() + "&next=1",
        payload() + "&",
        payload() + "#x",
        "robbie://pair?v=1&server=https%3A%2F%2Fa.example",
        "robbie://pair?v=1&code=$CODE",
        "robbie://pair?server=https%3A%2F%2Fa.example&code=$CODE",
        payload().replace("v=1", "%76=1"),
        payload() + "&%73erver=https%3A%2F%2Fevil.example",
    )

    @Test
    fun saysWhenTheCodeIsFromANewerVersion() {
        assertEquals(PairingScan.NewerVersion, parsePairingQr(payload(v = "2")))
        assertEquals(PairingScan.NewerVersion, parsePairingQr("robbie://pair?v=2&something=else"))
        refused(payload(v = ""), payload(v = "one"), payload(v = "%31"))
    }

    @Test
    fun refusesUserInfoPathQueryAndFragment() = refused(
        payload("https%3A%2F%2Fuser%40evil.example"),
        payload("https%3A%2F%2Frobbie.example.com%3A443%40evil.example"),
        payload("https%3A%2F%2Fa.example%2F"),
        payload("https%3A%2F%2Fa.example%2Fv1"),
        payload("https%3A%2F%2Fa.example%3Fx%3D1"),
        payload("https%3A%2F%2Fa.example%23x"),
        payload("https%3A%2F%2Fa.example%5C%40evil.example"),
        payload("ftp%3A%2F%2Fa.example"),
        payload("javascript%3Aalert(1)"),
        payload("a.example"),
        payload(""),
    )

    @Test
    fun refusesHostsAndPortsThatAreNotWhatTheySeem() = refused(
        payload("https%3A%2F%2F2130706433"),
        payload("https%3A%2F%2F0x7f.0.0.1"),
        payload("https%3A%2F%2F127.1"),
        payload("https%3A%2F%2F0177.0.0.1"),
        payload("https%3A%2F%2Fa..example"),
        payload("https%3A%2F%2F-a.example"),
        payload("https%3A%2F%2Fa.example."),
        payload("https%3A%2F%2Fa.example%3A0"),
        payload("https%3A%2F%2Fa.example%3A70000"),
        payload("https%3A%2F%2Fa.example%3A"),
    )

    @Test
    fun refusesEncodedTricks() = refused(
        // Encoded twice: decoding once must not leave something a later layer decodes again.
        payload("https%3A%2F%2Fa.example%252F"),
        payload("https%3A%2F%2Fa.example%00"),
        payload("https%3A%2F%2Fa.example%0A"),
        payload("https%3A%2F%2Fa.example%20"),
        payload("https%3A%2F%2F%D0%B0.example"),
        payload("https%3A%2F%2Fа.example"),
        payload("https%3A%2F%2Fa.example%2"),
        payload("https%3A%2F%2Fa.example%zz"),
        payload() + "\n",
    )

    @Test
    fun refusesACodeOfTheWrongShape() = refused(
        payload(code = ""),
        payload(code = "A1B2C"),
        payload(code = "A1B2C-D3E4F-G5H6J-K7M8NX"),
        payload(code = "I1B2C-D3E4F-G5H6J-K7M8N"),
        payload(code = "A1B2C+D3E4F+G5H6J+K7M8N"),
        payload(code = "A1B2C%2FD3E4F-G5H6J-K7M8N"),
    )

    @Test
    fun refusesOversizedInput() = refused(
        payload("https%3A%2F%2F" + "a".repeat(2000)),
        payload() + "&x=" + "a".repeat(5000),
        payload("https%3A%2F%2F" + List(60) { "abcd" }.joinToString(".")),
    )

    @Test
    fun plainHttpIsRefusedOnlyWhereThePlatformForbidsIt() {
        val never = { _: String -> false }
        assertNotNull(insecureServerProblem("http://192.168.1.20:8080", never))
        assertNotNull(insecureServerProblem(" HTTP://a.example/ ", never))
        assertNull(insecureServerProblem("https://a.example", never))
        assertNull(insecureServerProblem("http://a.example", { true }))
        val asked = mutableListOf<String>()
        insecureServerProblem("http://user@a.example:80/x", { asked.add(it); true })
        insecureServerProblem("http://[::1]:8080", { asked.add(it); true })
        assertEquals(listOf("a.example", "::1"), asked)
    }

    @Test
    fun anAddressTypedWithoutASchemeMeansHttps() {
        assertEquals("https://robbie.example.org", typedServerAddress(" robbie.example.org "))
        assertEquals("https://localhost:8080", typedServerAddress("localhost:8080"))
        assertEquals("http://10.0.2.2:8080", typedServerAddress("http://10.0.2.2:8080"))
        assertEquals("HTTPS://a.example", typedServerAddress("HTTPS://a.example"))
        assertEquals("", typedServerAddress("  "))
    }
}
