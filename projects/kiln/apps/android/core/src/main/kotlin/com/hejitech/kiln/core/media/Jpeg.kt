package com.hejitech.kiln.core.media

import java.io.ByteArrayOutputStream

/** JPEG bytes as Origami sends them to the agent. */
object Jpeg {
    /**
     * Drops the metadata segments before the image data: EXIF/XMP (APP1), the ICC profile (APP2),
     * IPTC (APP13) and comments (COM). Android's encoder writes an sRGB ICC profile into every
     * JPEG; dsh treats any profile as something to normalize with sharp, which the phone's
     * runtime doesn't have (runtime/shims/sharp.cjs). The pixels are already sRGB, so nothing
     * visible changes. Bytes that aren't a well-formed JPEG come back unchanged.
     */
    fun stripMetadata(b: ByteArray): ByteArray {
        if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return b
        val out = ByteArrayOutputStream(b.size)
        out.write(b, 0, 2)
        var i = 2
        while (i + 4 <= b.size) {
            if (b[i] != 0xFF.toByte()) return b
            val marker = b[i + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) { out.write(b, i, b.size - i); return out.toByteArray() }
            val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            if (len < 2 || i + 2 + len > b.size) return b
            val drop = marker == 0xE1 || marker == 0xE2 || marker == 0xED || marker == 0xFE
            if (!drop) out.write(b, i, 2 + len)
            i += 2 + len
        }
        return b
    }
}
