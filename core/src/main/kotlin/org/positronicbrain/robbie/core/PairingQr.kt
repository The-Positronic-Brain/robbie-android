package org.positronicbrain.robbie.core

/*
 * The pairing QR the web app shows:
 * robbie://pair?v=1&server=<percent-encoded origin>&code=<percent-encoded code>
 *
 * Anyone can print a QR code, so everything here is refused unless it is exactly that shape.
 * Nothing in it is acted on until the person has read the server's address and confirmed.
 */

/** Not a data class: [code] is a secret and must not end up in a log through `toString`. */
class PairingQr(
    /** An http(s) origin, lower-cased: scheme, host and optional port, nothing else. */
    val server: String,
    val host: String,
    val code: String,
) {
    val isHttps: Boolean get() = server.startsWith("https://")

    override fun toString(): String = "PairingQr(server=$server, code=hidden)"
}

sealed interface PairingScan {
    data class Valid(val qr: PairingQr) : PairingScan

    /** A Robbie pairing code of a version this app does not know. */
    data object NewerVersion : PairingScan

    data object NotRobbie : PairingScan
}

private const val PREFIX = "robbie://pair?"
private const val MAX_PAYLOAD = 1024
private val PARAMETERS = setOf("v", "server", "code")
private val ORIGIN = Regex("""(?i)(https?)://(\[[0-9a-f:.]+]|[a-z0-9.-]+)(?::([0-9]{1,5}))?""")
private val CODE = Regex("""(?i)[0-9A-HJKMNP-TV-Z]{5}(?:-?[0-9A-HJKMNP-TV-Z]{5}){3}""")
private val LABEL = Regex("""[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?""")
private val OCTET = Regex("""25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9]""")

fun parsePairingQr(text: String): PairingScan {
    if (text.length > MAX_PAYLOAD || !text.startsWith(PREFIX)) return PairingScan.NotRobbie
    if (text.any { it !in '!'..'~' || it == '#' }) return PairingScan.NotRobbie

    val values = HashMap<String, String>()
    for (part in text.substring(PREFIX.length).split('&')) {
        val name = part.substringBefore('=', missingDelimiterValue = "")
        // Names are compared as written, so an encoded spelling of one is not a second way in.
        if (values.put(name, part.substringAfter('=')) != null) return PairingScan.NotRobbie
    }
    val version = values["v"] ?: return PairingScan.NotRobbie
    if (version != "1") {
        val number = version.isNotEmpty() && version.all { it in '0'..'9' }
        return if (number) PairingScan.NewerVersion else PairingScan.NotRobbie
    }
    if (values.keys != PARAMETERS) return PairingScan.NotRobbie

    val server = decode(values.getValue("server")) ?: return PairingScan.NotRobbie
    val code = decode(values.getValue("code")) ?: return PairingScan.NotRobbie
    if (!CODE.matches(code)) return PairingScan.NotRobbie
    val origin = ORIGIN.matchEntire(server) ?: return PairingScan.NotRobbie
    val (scheme, rawHost, port) = origin.destructured
    val host = rawHost.lowercase()
    if (!validHost(host)) return PairingScan.NotRobbie
    if (port.isNotEmpty() && port.toInt() !in 1..65535) return PairingScan.NotRobbie

    val normalized = "${scheme.lowercase()}://$host" + if (port.isEmpty()) "" else ":${port.toInt()}"
    return PairingScan.Valid(PairingQr(normalized, host.removeSurrounding("[", "]"), code))
}

/** Percent-decoding, once. Null on a broken escape or anything that is not plain ASCII after it. */
private fun decode(value: String): String? {
    val out = StringBuilder(value.length)
    var i = 0
    while (i < value.length) {
        val c = value[i]
        if (c == '%') {
            if (i + 2 >= value.length) return null
            val high = Character.digit(value[i + 1], 16)
            val low = Character.digit(value[i + 2], 16)
            if (high < 0 || low < 0) return null
            val decoded = (high * 16 + low).toChar()
            // A second layer of encoding, spaces and control characters have no business here.
            if (decoded !in '!'..'~' || decoded == '%') return null
            out.append(decoded)
            i += 3
        } else {
            out.append(c)
            i++
        }
    }
    return out.toString()
}

private fun validHost(host: String): Boolean {
    // IPv6: the characters are already restricted; OkHttp refuses a malformed one on use.
    if (host.startsWith("[")) return ':' in host
    if (host.length > 253) return false
    val labels = host.split('.')
    if (!labels.all { LABEL.matches(it) }) return false
    // A numeric host must be an ordinary dotted quad: 2130706433 or 0x7f.1 would be shown as
    // one thing and reached as another.
    val last = labels.last()
    val numeric = last.all { it in '0'..'9' } || last.startsWith("0x")
    return !numeric || (labels.size == 4 && labels.all { OCTET.matches(it) })
}

/**
 * Why [address] cannot be used by this build, or null. [cleartextAllowed] is the platform's own
 * network security policy: release builds refuse plain http.
 */
fun insecureServerProblem(address: String, cleartextAllowed: (host: String) -> Boolean): String? {
    val trimmed = address.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true)) return null
    val authority = trimmed.substring("http://".length).substringBefore('/').substringAfterLast('@')
    val host = if (authority.startsWith("[")) {
        authority.substring(1).substringBefore(']')
    } else {
        authority.substringBefore(':')
    }
    if (cleartextAllowed(host)) return null
    return "This app only connects over https, and this address starts with http. " +
        "Ask whoever runs the server for its https address."
}

/** An address as a person types it: without a scheme it means https. */
fun typedServerAddress(typed: String): String {
    val address = typed.trim()
    return if (address.isEmpty() || "://" in address) address else "https://$address"
}
