package com.hejitech.kiln.core.sip

import java.security.MessageDigest
import java.util.Locale

/**
 * A SIP request or response (RFC 3261), as Origami's SIP client sends and reads them (decision #93).
 * Headers keep their order and repeats; names are matched without case and compact forms (v, f,
 * t, i, m, l, c) are read as their long names.
 */
class SipMessage(val startLine: String, val headers: MutableList<Pair<String, String>> = mutableListOf(), var body: String = "") {
    val isResponse get() = startLine.startsWith("SIP/2.0 ")
    val status get() = if (isResponse) startLine.split(' ')[1].toInt() else 0
    val method get() = if (isResponse) cseqMethod else startLine.substringBefore(' ')
    val cseqMethod get() = header("CSeq")?.trim()?.substringAfter(' ')?.trim().orEmpty()
    val cseq get() = header("CSeq")?.trim()?.substringBefore(' ')?.toIntOrNull() ?: 0

    fun header(name: String): String? = headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
    fun all(name: String): List<String> = headers.filter { it.first.equals(name, ignoreCase = true) }.map { it.second }
    fun add(name: String, value: String) = apply { headers.add(name to value) }

    override fun toString(): String = buildString {
        append(startLine).append("\r\n")
        headers.filter { !it.first.equals("Content-Length", true) }.forEach { (k, v) -> append(k).append(": ").append(v).append("\r\n") }
        append("Content-Length: ").append(body.toByteArray().size).append("\r\n\r\n")
        append(body)
    }

    companion object {
        private val COMPACT = mapOf("v" to "Via", "f" to "From", "t" to "To", "i" to "Call-ID", "m" to "Contact", "l" to "Content-Length", "c" to "Content-Type", "k" to "Supported")

        fun parse(text: String): SipMessage? {
            val split = text.indexOf("\r\n\r\n").let { if (it >= 0) it to 4 else text.indexOf("\n\n") to 2 }
            val head = if (split.first >= 0) text.substring(0, split.first) else text
            val lines = head.split(Regex("\r?\n"))
            if (lines.isEmpty() || lines[0].isBlank()) return null
            val m = SipMessage(lines[0].trim())
            for (raw in lines.drop(1)) {
                if ((raw.startsWith(" ") || raw.startsWith("\t")) && m.headers.isNotEmpty()) { // folded line
                    val (k, v) = m.headers.removeAt(m.headers.size - 1); m.headers.add(k to "$v ${raw.trim()}"); continue
                }
                val i = raw.indexOf(':'); if (i <= 0) continue
                val name = raw.substring(0, i).trim()
                m.headers.add((COMPACT[name.lowercase(Locale.ROOT)] ?: name) to raw.substring(i + 1).trim())
            }
            if (split.first >= 0) m.body = text.substring(split.first + split.second)
            m.header("Content-Length")?.trim()?.toIntOrNull()?.let { n -> if (m.body.toByteArray().size > n) m.body = String(m.body.toByteArray().copyOf(n)) }
            return m
        }

        /** The value of `name=` in a header such as `From: <sip:a@b>;tag=x` or a Digest challenge. */
        fun param(value: String, name: String): String? =
            Regex("""(?:^|[;,\s])${Regex.escape(name)}=("([^"]*)"|[^;,\s]*)""", RegexOption.IGNORE_CASE).find(value)
                ?.let { it.groupValues[2].ifEmpty { it.groupValues[1].trim('"') } }

        /** The URI inside `<…>`, or the value up to its parameters. */
        fun uri(value: String): String = value.substringAfter('<', "").substringBefore('>').ifEmpty { value.substringBefore(';').trim() }
    }
}

/** HTTP Digest as SIP uses it (RFC 2617 / 3261 §22): the Authorization header for a 401 or 407 challenge. */
object SipDigest {
    fun md5(s: String): String = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun answer(challenge: String, method: String, uri: String, user: String, password: String, cnonce: String, nc: Int = 1): String {
        val c = challenge.removePrefix("Digest").trim()
        val realm = SipMessage.param(c, "realm").orEmpty()
        val nonce = SipMessage.param(c, "nonce").orEmpty()
        val opaque = SipMessage.param(c, "opaque")
        val qop = SipMessage.param(c, "qop")?.split(',')?.map { it.trim() }?.firstOrNull { it == "auth" }
        val ha1 = md5("$user:$realm:$password")
        val ha2 = md5("$method:$uri")
        val ncs = "%08x".format(nc)
        val response = if (qop != null) md5("$ha1:$nonce:$ncs:$cnonce:$qop:$ha2") else md5("$ha1:$nonce:$ha2")
        return buildString {
            append("Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$response\", algorithm=MD5")
            if (qop != null) append(", qop=$qop, nc=$ncs, cnonce=\"$cnonce\"")
            if (opaque != null) append(", opaque=\"$opaque\"")
        }
    }
}

/** The one audio stream of a phone call (RFC 4566): G.711 and keypad tones (RFC 4733). */
object Sdp {
    const val PCMU = 0
    const val PCMA = 8

    fun offer(ip: String, port: Int, session: Long): String = listOf(
        "v=0", "o=origami $session $session IN IP4 $ip", "s=Origami", "c=IN IP4 $ip", "t=0 0",
        "m=audio $port RTP/AVP 0 8 101", "a=rtpmap:0 PCMU/8000", "a=rtpmap:8 PCMA/8000",
        "a=rtpmap:101 telephone-event/8000", "a=fmtp:101 0-16", "a=ptime:20", "a=sendrecv",
    ).joinToString("\r\n", postfix = "\r\n")

    data class Media(val ip: String, val port: Int, val codec: Int, val dtmf: Int?)

    /** The other side's address and chosen codec, from its answer (or early media). */
    fun answer(sdp: String): Media? {
        val lines = sdp.lines().map { it.trim() }
        val m = lines.firstOrNull { it.startsWith("m=audio ") } ?: return null
        val parts = m.split(' ')
        val port = parts.getOrNull(1)?.toIntOrNull() ?: return null
        val pts = parts.drop(3).mapNotNull { it.toIntOrNull() }
        val audioAt = lines.indexOf(m)
        val ip = (lines.drop(audioAt).firstOrNull { it.startsWith("c=") } ?: lines.firstOrNull { it.startsWith("c=") })
            ?.substringAfterLast(' ') ?: return null
        val dtmf = lines.firstOrNull { it.startsWith("a=rtpmap:") && it.contains("telephone-event", true) }
            ?.substringAfter("a=rtpmap:")?.substringBefore(' ')?.toIntOrNull()
        val codec = pts.firstOrNull { it == PCMU || it == PCMA } ?: return null
        return Media(ip, port, codec, dtmf)
    }
}
