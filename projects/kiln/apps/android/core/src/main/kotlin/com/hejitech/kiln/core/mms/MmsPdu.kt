package com.hejitech.kiln.core.mms

import java.io.ByteArrayOutputStream

/**
 * Picture messages (MMS, decision #103): the few PDUs a messages app reads and writes, in the
 * OMA MMS encapsulation over WSP's binary encoding. Android's MMS service moves the bytes over the
 * carrier's network; this turns them into messages and back.
 *
 *  - M-Notification.ind (the WAP push that says one is waiting) → [Notification]
 *  - M-Retrieve.conf (the downloaded message) → [Message]
 *  - [Message] → M-Send.req; a transaction id → M-NotifyResp.ind ("retrieved")
 */
object MmsPdu {
    data class Part(val contentType: String, val data: ByteArray, val name: String? = null, val charset: Int? = null, val contentId: String? = null) {
        val isText get() = contentType.startsWith("text/plain")
        val isSmil get() = contentType == "application/smil"
        val isImage get() = contentType.startsWith("image/")
        fun text(): String = String(data, charsetOf(charset ?: UTF8))
        override fun equals(other: Any?) = other is Part && contentType == other.contentType && data.contentEquals(other.data) && name == other.name
        override fun hashCode() = contentType.hashCode() * 31 + data.contentHashCode()
    }

    data class Notification(val transactionId: String, val contentLocation: String, val from: String?, val subject: String?, val size: Long?, val expirySeconds: Long?)

    data class Message(
        val from: String?,
        val to: List<String>,
        val cc: List<String> = emptyList(),
        val subject: String? = null,
        val dateSeconds: Long? = null,
        val messageId: String? = null,
        val transactionId: String? = null,
        val parts: List<Part>,
        val contentType: String = MIXED,
    ) {
        /** What it says: its text parts, joined. */
        val text get() = parts.filter { it.isText }.joinToString("\n") { it.text().trim() }.trim()
        val images get() = parts.filter { it.isImage }
    }

    class Malformed(message: String) : Exception(message)

    // Message types (X-Mms-Message-Type values).
    const val SEND_REQ = 0x80
    const val SEND_CONF = 0x81
    const val NOTIFICATION_IND = 0x82
    const val NOTIFYRESP_IND = 0x83
    const val RETRIEVE_CONF = 0x84

    const val UTF8 = 106
    const val MIXED = "application/vnd.wap.multipart.mixed"
    const val RELATED = "application/vnd.wap.multipart.related"

    // MMS header field codes (without the 0x80 bit).
    private const val H_BCC = 0x01; private const val H_CC = 0x02; private const val H_CONTENT_LOCATION = 0x03
    private const val H_CONTENT_TYPE = 0x04; private const val H_DATE = 0x05; private const val H_EXPIRY = 0x08
    private const val H_FROM = 0x09; private const val H_MESSAGE_ID = 0x0B; private const val H_MESSAGE_TYPE = 0x0C
    private const val H_VERSION = 0x0D; private const val H_SIZE = 0x0E; private const val H_STATUS = 0x15
    private const val H_SUBJECT = 0x16; private const val H_TO = 0x17; private const val H_TRANSACTION_ID = 0x18
    private const val H_MESSAGE_CLASS = 0x0A

    /** WSP's well-known content types (assigned numbers) that pictures, text and multiparts use. */
    private val TYPES = mapOf(
        0x00 to "*/*", 0x01 to "text/*", 0x02 to "text/html", 0x03 to "text/plain", 0x06 to "text/x-vcalendar",
        0x07 to "text/x-vcard", 0x1C to "image/*", 0x1D to "image/gif", 0x1E to "image/jpeg", 0x1F to "image/tiff",
        0x20 to "image/png", 0x21 to "image/vnd.wap.wbmp", 0x22 to "application/vnd.wap.multipart.*", 0x23 to MIXED,
        0x26 to "application/vnd.wap.multipart.alternative", 0x33 to RELATED, 0x3E to "application/vnd.wap.mms-message",
    )
    private val TYPE_CODES = TYPES.entries.associate { (k, v) -> v to k }

    // ---- reading ----

    private class Reader(val b: ByteArray, var i: Int = 0, val end: Int = b.size) {
        fun more() = i < end
        fun peek(): Int = if (i < end) b[i].toInt() and 0xFF else throw Malformed("ran out at $i")
        fun byte(): Int = peek().also { i++ }
        fun bytes(n: Int): ByteArray { if (n < 0 || i + n > end) throw Malformed("bad length $n at $i"); return b.copyOfRange(i, i + n).also { i += n } }
        fun uintvar(): Long { var v = 0L; repeat(5) { val x = byte(); v = (v shl 7) or (x and 0x7F).toLong(); if (x and 0x80 == 0) return v }; throw Malformed("uintvar too long") }
        fun valueLength(): Int { val x = byte(); return when { x < 31 -> x; x == 31 -> uintvar().toInt(); else -> throw Malformed("not a length at ${i - 1}") } }
        fun text(): String {
            if (peek() == 0x7F) i++ // a quote before text that starts with a high byte
            val s = i; while (i < end && b[i].toInt() != 0) i++
            val out = String(b, s, i - s, Charsets.UTF_8); if (i < end) i++; return out
        }
        fun longInt(): Long { val n = byte(); if (n > 30) throw Malformed("long-integer of $n bytes"); var v = 0L; repeat(n) { v = (v shl 8) or byte().toLong() }; return v }
        fun integer(): Long = if (peek() >= 0x80) (byte() and 0x7F).toLong() else longInt()
        /** encoded-string-value: plain text, or a length, a charset and text. */
        fun encodedString(): String {
            if (peek() >= 32 || peek() == 0) return text()
            val len = valueLength(); val stop = i + len
            val cs = integer().toInt()
            val raw = Reader(b, i, stop)
            if (raw.more() && raw.peek() == 0x7F) raw.i++
            val s = raw.i; var e = raw.i; while (e < stop && b[e].toInt() != 0) e++
            i = stop
            return String(b, s, e - s, charsetOf(cs))
        }
        /** Skips any value by WSP's generic rules. */
        fun skip() { val x = peek(); when { x < 31 -> { val n = valueLength(); i += n }; x == 31 -> { i++; val n = uintvar().toInt(); i += n }; x < 128 -> text(); else -> i++ } }
    }

    private fun charsetOf(mib: Int) = when (mib) {
        UTF8 -> Charsets.UTF_8; 3 -> Charsets.US_ASCII; 4 -> Charsets.ISO_8859_1
        1015 -> Charsets.UTF_16; 1013 -> Charsets.UTF_16BE; 1014 -> Charsets.UTF_16LE
        else -> Charsets.UTF_8
    }

    /** "+15551234567/TYPE=PLMN" → "+15551234567". */
    fun address(raw: String) = raw.substringBefore("/TYPE=").trim()

    private class ContentType(val type: String, val params: Map<String, String>)

    private fun Reader.contentType(): ContentType {
        val x = peek()
        if (x >= 0x80) { i++; return ContentType(TYPES[x and 0x7F] ?: "application/octet-stream", emptyMap()) }
        if (x >= 32) return ContentType(text().lowercase(), emptyMap())
        val len = valueLength(); val stop = i + len
        val type = if (peek() >= 0x80) TYPES[byte() and 0x7F] ?: "application/octet-stream" else if (peek() >= 32) text().lowercase() else { integer(); "application/octet-stream" }
        val params = HashMap<String, String>()
        while (i < stop) {
            val p = peek()
            if (p >= 0x80) {
                i++
                when (p and 0x7F) {
                    0x01 -> params["charset"] = (if (peek() == 0x80) { i++; UTF8.toLong() } else integer()).toString()
                    0x05, 0x17 -> params["name"] = text()
                    0x06, 0x18 -> params["filename"] = text()
                    0x09, 0x03 -> params["type"] = if (peek() >= 0x80 || peek() < 32) { if (peek() >= 0x80) TYPES[byte() and 0x7F] ?: "" else integer().toString() } else text()
                    0x0A, 0x19 -> params["start"] = text()
                    else -> skip()
                }
            } else if (p >= 32) { val k = text().lowercase(); params[k] = if (i < stop && peek() >= 32) text() else { if (i < stop) skip(); "" } }
            else skip()
        }
        i = stop
        return ContentType(type, params)
    }

    private fun Reader.address(): String? {
        // From: a length, then "address present" (0x80) and the address, or "insert address" (0x81).
        val len = valueLength(); val stop = i + len
        val out = if (peek() == 0x80) { i++; address(encodedString()) } else null
        i = stop
        return out
    }

    private data class Headers(val type: Int, val map: Map<Int, Any>, val multi: Map<Int, List<String>>, val contentType: ContentType?, val bodyAt: Int)

    private fun headers(bytes: ByteArray): Headers {
        val r = Reader(bytes)
        val map = HashMap<Int, Any>(); val multi = HashMap<Int, MutableList<String>>()
        var ct: ContentType? = null
        var type = -1
        while (r.more()) {
            val code = r.byte()
            if (code < 0x80) { r.i--; r.text(); r.skip(); continue } // an application header: name and value
            when (val h = code and 0x7F) {
                H_MESSAGE_TYPE -> type = r.byte()
                H_TRANSACTION_ID, H_CONTENT_LOCATION, H_MESSAGE_ID -> map[h] = r.text()
                H_SUBJECT -> map[h] = r.encodedString()
                H_TO, H_CC, H_BCC -> multi.getOrPut(h) { ArrayList() } += address(r.encodedString())
                H_FROM -> r.address()?.let { map[h] = it }
                H_DATE, H_SIZE -> map[h] = r.longInt()
                H_EXPIRY -> { val len = r.valueLength(); val stop = r.i + len; val token = r.byte(); val v = r.longInt(); map[h] = if (token == 0x81) -v else v; r.i = stop }
                H_CONTENT_TYPE -> { ct = r.contentType(); return Headers(type, map, multi, ct, r.i) }
                else -> r.skip()
            }
        }
        return Headers(type, map, multi, ct, r.i)
    }

    fun type(bytes: ByteArray): Int = headers(bytes).type

    fun notification(bytes: ByteArray): Notification {
        val h = headers(bytes)
        if (h.type != NOTIFICATION_IND) throw Malformed("not a notification (type ${h.type})")
        return Notification(
            h.map[H_TRANSACTION_ID] as? String ?: throw Malformed("no transaction id"),
            h.map[H_CONTENT_LOCATION] as? String ?: throw Malformed("no content location"),
            h.map[H_FROM] as? String, h.map[H_SUBJECT] as? String, h.map[H_SIZE] as? Long,
            (h.map[H_EXPIRY] as? Long),
        )
    }

    fun message(bytes: ByteArray): Message {
        val h = headers(bytes)
        if (h.type != RETRIEVE_CONF && h.type != SEND_REQ) throw Malformed("not a message (type ${h.type})")
        val ct = h.contentType ?: throw Malformed("no content type")
        val parts = if (ct.type.startsWith("application/vnd.wap.multipart")) multipart(bytes, h.bodyAt)
            else listOf(Part(ct.type, bytes.copyOfRange(h.bodyAt, bytes.size), ct.params["name"], ct.params["charset"]?.toIntOrNull()))
        return Message(
            h.map[H_FROM] as? String, h.multi[H_TO].orEmpty(), h.multi[H_CC].orEmpty(), h.map[H_SUBJECT] as? String,
            h.map[H_DATE] as? Long, h.map[H_MESSAGE_ID] as? String, h.map[H_TRANSACTION_ID] as? String, parts, ct.type,
        )
    }

    private fun multipart(bytes: ByteArray, at: Int): List<Part> {
        val r = Reader(bytes, at)
        val n = r.uintvar().toInt()
        return List(n) {
            val hLen = r.uintvar().toInt(); val dLen = r.uintvar().toInt()
            val hStop = r.i + hLen
            val ct = r.contentType()
            var location: String? = null; var cid: String? = null
            while (r.i < hStop) {
                val c = r.peek()
                if (c >= 0x80) {
                    r.i++
                    when (c and 0x7F) {
                        0x0E -> location = r.text()
                        0x40 -> cid = r.text().removePrefix("\"")
                        else -> r.skip()
                    }
                } else { r.text(); if (r.i < hStop) r.skip() }
            }
            r.i = hStop
            Part(ct.type, r.bytes(dLen), ct.params["name"] ?: ct.params["filename"] ?: location, ct.params["charset"]?.toIntOrNull(), cid)
        }
    }

    // ---- writing ----

    private class Writer {
        val o = ByteArrayOutputStream()
        fun byte(x: Int) = o.write(x and 0xFF)
        fun bytes(b: ByteArray) = o.write(b)
        fun text(s: String) { val b = s.toByteArray(Charsets.UTF_8); if (b.isNotEmpty() && (b[0].toInt() and 0xFF) >= 0x80) byte(0x7F); bytes(b); byte(0) }
        fun uintvar(v: Long) {
            val groups = ArrayList<Int>(); var x = v
            do { groups += (x and 0x7F).toInt(); x = x shr 7 } while (x > 0)
            for (k in groups.indices.reversed()) byte(groups[k] or if (k > 0) 0x80 else 0)
        }
        fun valueLength(n: Int) { if (n < 31) byte(n) else { byte(31); uintvar(n.toLong()) } }
        fun longInt(v: Long) { val b = ArrayList<Int>(); var x = v; do { b += (x and 0xFF).toInt(); x = x shr 8 } while (x > 0); byte(b.size); b.reversed().forEach(::byte) }
        /** A length-prefixed value made by [f]. */
        fun sized(f: Writer.() -> Unit) { val w = Writer().apply(f); valueLength(w.o.size()); bytes(w.o.toByteArray()) }
        fun utf8String(s: String) = if (s.all { it.code in 32..126 }) text(s) else sized { byte(0x80 or UTF8); text(s) }
        fun mediaType(t: String) { val c = TYPE_CODES[t]; if (c != null) byte(0x80 or c) else text(t) }
    }

    private fun plmn(n: String) = if (n.contains('@') || n.contains("/TYPE=")) n else "$n/TYPE=PLMN"

    /** M-Send.req: the network fills in the sender. */
    fun sendRequest(to: List<String>, parts: List<Part>, subject: String? = null, transactionId: String = "T" + java.lang.Long.toHexString(System.currentTimeMillis())): ByteArray {
        val w = Writer()
        w.byte(0x80 or H_MESSAGE_TYPE); w.byte(SEND_REQ)
        w.byte(0x80 or H_TRANSACTION_ID); w.text(transactionId)
        w.byte(0x80 or H_VERSION); w.byte(0x92) // 1.2
        w.byte(0x80 or H_DATE); w.longInt(System.currentTimeMillis() / 1000)
        w.byte(0x80 or H_FROM); w.byte(1); w.byte(0x81) // insert-address-token
        to.forEach { w.byte(0x80 or H_TO); w.utf8String(plmn(it)) }
        subject?.takeIf { it.isNotBlank() }?.let { w.byte(0x80 or H_SUBJECT); w.utf8String(it) }
        w.byte(0x80 or H_MESSAGE_CLASS); w.byte(0x80) // personal
        w.byte(0x80 or H_CONTENT_TYPE); w.byte(0x80 or TYPE_CODES.getValue(MIXED))
        w.uintvar(parts.size.toLong())
        parts.forEachIndexed { k, p ->
            val name = p.name ?: if (p.isText) "text$k.txt" else "part$k"
            val head = Writer().apply {
                sized {
                    mediaType(p.contentType)
                    if (p.isText) { byte(0x81); byte(0x80 or (p.charset ?: UTF8)) }
                    byte(0x85); text(name)
                }
                byte(0x8E); text(name)                       // Content-Location
                byte(0xC0); byte(0x22); text("<p$k>")        // Content-ID, a quoted string
            }.o.toByteArray()
            w.uintvar(head.size.toLong()); w.uintvar(p.data.size.toLong()); w.bytes(head); w.bytes(p.data)
        }
        return w.o.toByteArray()
    }

    /** M-NotifyResp.ind: "retrieved", sent after a message is downloaded. */
    fun notifyResponse(transactionId: String, status: Int = 0x81): ByteArray = Writer().apply {
        byte(0x80 or H_MESSAGE_TYPE); byte(NOTIFYRESP_IND)
        byte(0x80 or H_TRANSACTION_ID); text(transactionId)
        byte(0x80 or H_VERSION); byte(0x92)
        byte(0x80 or H_STATUS); byte(status)
    }.o.toByteArray()

    /** M-Notification.ind, as a carrier sends it (for tests and the debug path). */
    fun notificationIndication(transactionId: String, contentLocation: String, from: String, size: Long, subject: String? = null): ByteArray = Writer().apply {
        byte(0x80 or H_MESSAGE_TYPE); byte(NOTIFICATION_IND)
        byte(0x80 or H_TRANSACTION_ID); text(transactionId)
        byte(0x80 or H_VERSION); byte(0x92)
        byte(0x80 or H_FROM); sized { byte(0x80); utf8String(plmn(from)) }
        subject?.let { byte(0x80 or H_SUBJECT); utf8String(it) }
        byte(0x80 or H_MESSAGE_CLASS); byte(0x80)
        byte(0x80 or H_SIZE); longInt(size)
        byte(0x80 or H_EXPIRY); sized { byte(0x81); longInt(7 * 86400) }
        byte(0x80 or H_CONTENT_LOCATION); text(contentLocation)
    }.o.toByteArray()

    /** M-Retrieve.conf, as an MMS centre sends it (for tests and the debug path). */
    fun retrieveConfirmation(from: String, to: List<String>, parts: List<Part>, subject: String? = null, messageId: String = "M1"): ByteArray {
        // Same body as a send request; only the headers before Content-Type differ.
        val send = sendRequest(to, parts, subject)
        val bodyAt = headers(send).bodyAt
        return Writer().apply {
            byte(0x80 or H_MESSAGE_TYPE); byte(RETRIEVE_CONF)
            byte(0x80 or H_MESSAGE_ID); text(messageId)
            byte(0x80 or H_VERSION); byte(0x92)
            byte(0x80 or H_DATE); longInt(System.currentTimeMillis() / 1000)
            byte(0x80 or H_FROM); sized { byte(0x80); utf8String(plmn(from)) }
            to.forEach { byte(0x80 or H_TO); utf8String(plmn(it)) }
            subject?.let { byte(0x80 or H_SUBJECT); utf8String(it) }
            byte(0x80 or H_CONTENT_TYPE); byte(0x80 or TYPE_CODES.getValue(MIXED))
            bytes(send.copyOfRange(bodyAt, send.size))
        }.o.toByteArray()
    }

}
