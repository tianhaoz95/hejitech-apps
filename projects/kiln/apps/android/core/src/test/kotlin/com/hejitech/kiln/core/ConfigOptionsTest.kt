package com.hejitech.kiln.core

import com.hejitech.kiln.core.acp.AcpClient
import com.hejitech.kiln.core.acp.AcpUpdate
import com.hejitech.kiln.core.acp.KilnJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** dsh-acp's `configOptions` (decision #35): grouped model choices and a reasoning effort. */
class ConfigOptionsTest {
    private val sample = """
        [{"id":"model","name":"Model","category":"model","type":"select","currentValue":"[\"deepseek\",\"deepseek-chat\"]",
          "options":[{"group":"deepseek","name":"DeepSeek","options":[
            {"value":"[\"deepseek\",\"deepseek-chat\"]","name":"DeepSeek V3.2"},
            {"value":"[\"deepseek\",\"deepseek-reasoner\"]","name":"DeepSeek V3.2 (thinking)"}]},
            {"group":"kiln-local","name":"kiln-local","options":[{"value":"[\"kiln-local\",\"lfm3-omni\"]","name":"lfm3-omni"}]}]},
         {"id":"reasoning_effort","name":"Reasoning effort","category":"thought_level","type":"select","currentValue":"",
          "options":[{"value":"","name":"Provider default"},{"value":"high","name":"High"}]}]
    """.trimIndent()

    @Test fun parsesGroupedModelsAndEffort() {
        val opts = AcpClient.parseConfigOptions(KilnJson.parseToJsonElement(sample))
        assertEquals(listOf("model", "reasoning_effort"), opts.map { it.id })
        val model = opts[0]
        assertEquals(3, model.choices.size)
        assertEquals("DeepSeek", model.choices[0].group)
        assertEquals("DeepSeek V3.2", model.currentName)
        assertEquals("deepseek-chat", AcpClient.modelLabel(opts))
        assertEquals("Provider default", opts[1].currentName)
    }

    @Test fun configOptionUpdateIsParsed() {
        val u = KilnJson.parseToJsonElement("""{"sessionUpdate":"config_option_update","configOptions":$sample}""").jsonObject
        val parsed = AcpClient.parseUpdate(u)
        assertTrue(parsed is AcpUpdate.ConfigOptions)
        assertEquals(2, (parsed as AcpUpdate.ConfigOptions).options.size)
    }

    @Test fun skipsNonSelectOptionsAndEmpty() {
        val opts = AcpClient.parseConfigOptions(KilnJson.parseToJsonElement("""[{"id":"x","type":"boolean","currentValue":"true"}]"""))
        assertTrue(opts.isEmpty())
        assertTrue(AcpClient.parseConfigOptions(null).isEmpty())
        assertEquals(null, AcpClient.modelLabel(emptyList()))
        assertTrue(JsonObject(emptyMap()).isEmpty())
    }
}
