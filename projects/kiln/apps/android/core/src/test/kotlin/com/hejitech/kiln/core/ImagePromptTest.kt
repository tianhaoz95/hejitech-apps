package com.hejitech.kiln.core

import com.hejitech.kiln.core.acp.AcpClient
import com.hejitech.kiln.core.acp.AcpImage
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.timeline.Item
import com.hejitech.kiln.core.timeline.Timeline
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class ImagePromptTest {
    @Test fun promptCarriesTextThenImages() {
        val p = AcpClient.promptParams("s1", "what is this?", listOf(AcpImage("image/jpeg", "AAAA")))
        val blocks = p["prompt"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("text", "image"), blocks.map { it["type"]!!.jsonPrimitive.content })
        assertEquals("image/jpeg", blocks[1]["mimeType"]!!.jsonPrimitive.content)
        assertEquals("AAAA", blocks[1]["data"]!!.jsonPrimitive.content)
    }

    @Test fun photoAloneHasNoEmptyTextBlock() {
        val p = AcpClient.promptParams("s1", "", listOf(AcpImage("image/png", "AAAA")))
        assertEquals(listOf("image"), p["prompt"]!!.jsonArray.map { it.jsonObject["type"]!!.jsonPrimitive.content })
        // Text alone is unchanged.
        assertEquals(1, AcpClient.promptParams("s1", "hi", emptyList())["prompt"]!!.jsonArray.size)
    }

    @Test fun imageCapabilityFromInitialize() {
        fun init(s: String) = KilnJson.parseToJsonElement(s).jsonObject
        assertTrue(AcpClient.promptTakesImages(init("""{"agentCapabilities":{"promptCapabilities":{"image":true}}}""")))
        assertFalse(AcpClient.promptTakesImages(init("""{"agentCapabilities":{"promptCapabilities":{"image":false}}}""")))
        assertFalse(AcpClient.promptTakesImages(init("""{"agentCapabilities":{}}""")))
    }

    @Test fun oldConversationsStillLoad() {
        // Saved before photos existed: User has no images field.
        val old = """{"items":[{"type":"com.hejitech.kiln.core.timeline.Item.User","key":"u-1","text":"hi"}],"seq":1}"""
        val t = KilnJson.decodeFromString(Timeline.serializer(), old)
        assertEquals(emptyList<String>(), (t.items.single() as Item.User).images)
        val withPhoto = t.withUser("look", listOf("/data/x.jpg"))
        val again = KilnJson.decodeFromString(Timeline.serializer(), KilnJson.encodeToString(Timeline.serializer(), withPhoto))
        assertEquals(listOf("/data/x.jpg"), (again.items.last() as Item.User).images)
    }
}

class JpegTest {
    private fun seg(marker: Int, body: ByteArray) = byteArrayOf(0xFF.toByte(), marker.toByte(), ((body.size + 2) shr 8).toByte(), (body.size + 2).toByte()) + body

    @org.junit.Test fun dropsProfileAndExifKeepsTheImage() {
        val soi = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
        val jfif = seg(0xE0, "JFIF\u0000\u0001\u0001".toByteArray())
        val icc = seg(0xE2, "ICC_PROFILE\u0000xxxx".toByteArray())
        val exif = seg(0xE1, "Exif\u0000\u0000yy".toByteArray())
        val sof = seg(0xC0, byteArrayOf(8, 0, 2, 0, 3, 3))
        val scan = seg(0xDA, byteArrayOf(1, 2, 3)) + byteArrayOf(9, 9, 0xFF.toByte(), 0xD9.toByte())
        val out = com.hejitech.kiln.core.media.Jpeg.stripMetadata(soi + jfif + icc + exif + sof + scan)
        org.junit.Assert.assertArrayEquals(soi + jfif + sof + scan, out)
    }

    @org.junit.Test fun leavesOtherBytesAlone() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        org.junit.Assert.assertArrayEquals(png, com.hejitech.kiln.core.media.Jpeg.stripMetadata(png))
        val truncated = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE2.toByte(), 0x10, 0x00)
        org.junit.Assert.assertArrayEquals(truncated, com.hejitech.kiln.core.media.Jpeg.stripMetadata(truncated))
    }
}
