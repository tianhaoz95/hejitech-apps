package com.hejitech.kiln.core.sip

/** RTP packets (RFC 3550) as a phone call needs them: 20 ms of G.711, or a keypad tone event. */
object Rtp {
    const val FRAME = 160 // 20 ms at 8 kHz

    data class Packet(val payloadType: Int, val marker: Boolean, val seq: Int, val timestamp: Long, val ssrc: Long, val payload: ByteArray)

    fun build(p: Packet): ByteArray {
        val b = ByteArray(12 + p.payload.size)
        b[0] = 0x80.toByte()
        b[1] = ((if (p.marker) 0x80 else 0) or (p.payloadType and 0x7f)).toByte()
        b[2] = (p.seq shr 8).toByte(); b[3] = p.seq.toByte()
        for (i in 0..3) b[4 + i] = (p.timestamp shr (24 - 8 * i)).toByte()
        for (i in 0..3) b[8 + i] = (p.ssrc shr (24 - 8 * i)).toByte()
        p.payload.copyInto(b, 12)
        return b
    }

    fun parse(b: ByteArray, len: Int = b.size): Packet? {
        if (len < 12 || (b[0].toInt() and 0xc0) != 0x80) return null
        val cc = b[0].toInt() and 0x0f
        var off = 12 + 4 * cc
        if ((b[0].toInt() and 0x10) != 0 && len >= off + 4) off += 4 + 4 * (((b[off + 2].toInt() and 0xff) shl 8) or (b[off + 3].toInt() and 0xff))
        var end = len
        if ((b[0].toInt() and 0x20) != 0) end -= b[len - 1].toInt() and 0xff
        if (off > end) return null
        fun u32(i: Int) = ((b[i].toLong() and 0xff) shl 24) or ((b[i + 1].toLong() and 0xff) shl 16) or ((b[i + 2].toLong() and 0xff) shl 8) or (b[i + 3].toLong() and 0xff)
        return Packet(b[1].toInt() and 0x7f, (b[1].toInt() and 0x80) != 0, ((b[2].toInt() and 0xff) shl 8) or (b[3].toInt() and 0xff), u32(4), u32(8), b.copyOfRange(off, end))
    }

    /** A keypad tone's event payload (RFC 4733): the key, end flag, volume and duration in samples. */
    fun dtmfPayload(digit: Char, end: Boolean, duration: Int): ByteArray {
        val event = when (digit) { in '0'..'9' -> digit - '0'; '*' -> 10; '#' -> 11; in 'A'..'D' -> 12 + (digit - 'A'); else -> -1 }
        require(event >= 0) { "not a keypad key: $digit" }
        return byteArrayOf(event.toByte(), ((if (end) 0x80 else 0) or 10).toByte(), (duration shr 8).toByte(), duration.toByte())
    }
}

/** G.711 µ-law and A-law, the phone network's codecs, and the resampling between them and Origami's audio. */
object G711 {
    fun ulaw(sample: Float): Byte {
        var pcm = (sample.coerceIn(-1f, 1f) * 32767).toInt()
        val sign = if (pcm < 0) { pcm = -pcm; 0x80 } else 0
        pcm = minOf(pcm + 0x84, 32635 + 0x84)
        var exp = 7
        var mask = 0x4000
        while (exp > 0 && (pcm and mask) == 0) { exp--; mask = mask shr 1 }
        val mant = (pcm shr (exp + 3)) and 0x0f
        return (sign or (exp shl 4) or mant).inv().toByte()
    }

    fun unulaw(b: Byte): Float {
        val u = b.toInt().inv() and 0xff
        val t = (((u and 0x0f) shl 3) + 0x84) shl ((u and 0x70) shr 4)
        return (if (u and 0x80 != 0) 0x84 - t else t - 0x84) / 32768f
    }

    fun alaw(sample: Float): Byte {
        var pcm = (sample.coerceIn(-1f, 1f) * 32767).toInt() shr 3
        val sign = if (pcm >= 0) 0xd5 else { pcm = -pcm - 1; 0x55 }
        val seg = intArrayOf(0x1f, 0x3f, 0x7f, 0xff, 0x1ff, 0x3ff, 0x7ff, 0xfff).indexOfFirst { pcm <= it }.let { if (it < 0) 8 else it }
        val v = if (seg >= 8) 0x7f else ((seg shl 4) or ((if (seg < 2) pcm shr 1 else pcm shr seg) and 0x0f))
        return (v xor sign).toByte()
    }

    fun unalaw(b: Byte): Float {
        val a = (b.toInt() and 0xff) xor 0x55
        val seg = (a and 0x70) shr 4
        var t = (a and 0x0f) shl 4
        t = when (seg) { 0 -> t + 8; 1 -> t + 0x108; else -> (t + 0x108) shl (seg - 1) }
        return (if (a and 0x80 != 0) t else -t) / 32768f
    }

    fun encode(codec: Int, pcm: FloatArray): ByteArray = ByteArray(pcm.size) { if (codec == Sdp.PCMA) alaw(pcm[it]) else ulaw(pcm[it]) }
    fun decode(codec: Int, b: ByteArray): FloatArray = FloatArray(b.size) { if (codec == Sdp.PCMA) unalaw(b[it]) else unulaw(b[it]) }

    /** Linear resampling, averaging over the step when going down (enough for speech on a phone line). */
    fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || x.isEmpty()) return x
        val n = (x.size.toLong() * to / from).toInt()
        val step = from.toDouble() / to
        return FloatArray(n) { i ->
            val pos = i * step
            if (step > 1) {
                val a = pos.toInt(); val b = minOf(x.size, (pos + step).toInt().coerceAtLeast(a + 1))
                var s = 0f; for (k in a until b) s += x[k]; s / (b - a)
            } else {
                val a = pos.toInt(); val f = (pos - a).toFloat()
                x[a] * (1 - f) + x[minOf(a + 1, x.size - 1)] * f
            }
        }
    }
}
