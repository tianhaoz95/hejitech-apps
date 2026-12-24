package com.hejitech.kiln.core

import com.hejitech.kiln.core.acp.LiveReply
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveReplyTest {
    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    @Test fun parsesAWritingToolCall() {
        val l = LiveReply.parse(obj("""{"sessionId":"s","attempt":"s:1","end":false,"text":"","reasoningChars":1200,"reasoningTail":"so the plugin","tool":"mcp__kiln__plugin_install","toolChars":12400}"""))
        assertEquals(LiveReply("", 1200, "so the plugin", "mcp__kiln__plugin_install", 12400), l)
    }

    @Test fun endClears() = assertNull(LiveReply.parse(obj("""{"sessionId":"s","end":true,"text":"Done."}""")))

    @Test fun missingFieldsAreEmpty() =
        assertEquals(LiveReply("Hi", 0, "", "", 0), LiveReply.parse(obj("""{"sessionId":"s","text":"Hi"}""")))
}
