package com.hejitech.kiln.core

import com.hejitech.kiln.core.acp.AcpClient
import com.hejitech.kiln.core.acp.AcpCommand
import com.hejitech.kiln.core.acp.AcpUpdate
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.timeline.Item
import com.hejitech.kiln.core.timeline.Timeline
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Slash commands over ACP (decision #36): the list, and results shown as notices. */
class CommandsTest {
    private fun update(json: String) = AcpClient.parseUpdate(KilnJson.parseToJsonElement(json).jsonObject)

    @Test fun availableCommandsAreParsed() {
        val u = update("""{"sessionUpdate":"available_commands_update","availableCommands":[
            {"name":"compact","description":"Compact older conversation history","input":null},
            {"name":"plan","description":"Enter or leave plan mode","input":{"hint":"[off|message]"}}]}""")
        assertEquals(
            AcpUpdate.Commands(listOf(AcpCommand("compact", "Compact older conversation history"), AcpCommand("plan", "Enter or leave plan mode", "[off|message]"))),
            u,
        )
    }

    @Test fun commandResultBecomesANotice() {
        val u = update("""{"sessionUpdate":"agent_message_chunk","messageId":"kiln-command-1","content":{"type":"text","text":"Plan mode on. Use /plan off to leave."},"_meta":{"kiln":{"command":"plan","kind":"success"}}}""")
        assertEquals(AcpUpdate.CommandResult("plan", "Plan mode on. Use /plan off to leave.", error = false), u)
        val item = Timeline().apply(u).items.single()
        assertTrue(item is Item.Notice && !item.error && item.text.startsWith("/plan · "))
    }

    @Test fun ordinaryChunksStayAgentText() {
        val u = update("""{"sessionUpdate":"agent_message_chunk","messageId":"m1","content":{"type":"text","text":"hi"}}""")
        assertEquals(AcpUpdate.MessageChunk("m1", "hi"), u)
    }
}
