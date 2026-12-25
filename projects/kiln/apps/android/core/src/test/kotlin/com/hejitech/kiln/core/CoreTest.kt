package com.hejitech.kiln.core

import com.hejitech.kiln.core.acp.AcpClient
import com.hejitech.kiln.core.acp.AcpUpdate
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.caps.Caller
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.caps.Decision
import com.hejitech.kiln.core.caps.Manifests
import com.hejitech.kiln.core.caps.Policy
import com.hejitech.kiln.core.data.DataStore
import com.hejitech.kiln.core.mcp.McpServer
import com.hejitech.kiln.core.mcp.McpTool
import com.hejitech.kiln.core.mcp.Schema
import com.hejitech.kiln.core.mcp.ToolResult
import com.hejitech.kiln.core.mcp.str
import com.hejitech.kiln.core.plugins.Glances
import com.hejitech.kiln.core.plugins.PluginException
import com.hejitech.kiln.core.plugins.PluginStore
import com.hejitech.kiln.core.timeline.Item
import com.hejitech.kiln.core.timeline.Timeline
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CoreTest {
    private fun obj(s: String) = KilnJson.parseToJsonElement(s).jsonObject

    // --- ACP update parsing, with frames captured from dsh 0.3.0-rc.4 on the phone ---

    @Test fun parsesRealDshUpdates() {
        val chunk = AcpClient.parseUpdate(obj("""{"sessionUpdate":"agent_message_chunk","messageId":"m1","content":{"type":"text","text":"Done"}}"""))
        assertEquals(AcpUpdate.MessageChunk("m1", "Done"), chunk)
        val call = AcpClient.parseUpdate(obj("""{"sessionUpdate":"tool_call","toolCallId":"call_1","title":"write","kind":"other","status":"in_progress","rawInput":{"file_path":"hello.txt"}}"""))
        assertTrue(call is AcpUpdate.ToolCall && call.title == "write" && call.status == "in_progress")
        val upd = AcpClient.parseUpdate(obj("""{"sessionUpdate":"tool_call_update","toolCallId":"call_1","status":"completed","content":[{"type":"content","content":{"type":"text","text":"<path>/w/hello.txt</path>"}}]}"""))
        assertEquals(AcpUpdate.ToolCallUpdate("call_1", "completed", "<path>/w/hello.txt</path>", null), upd)
        val usage = AcpClient.parseUpdate(obj("""{"sessionUpdate":"usage_update","used":6725,"size":32768}"""))
        assertEquals(AcpUpdate.Usage(6725, 32768), usage)
    }

    @Test fun parsesPermissionRequests() {
        val p = AcpClient.parsePermission(obj("""{"sessionId":"s","toolCall":{"toolCallId":"c","title":"write"},"options":[{"optionId":"allow","name":"Allow","kind":"allow_once"},{"optionId":"reject","name":"Reject","kind":"reject_once"}]}"""))
        assertEquals("write", p.title)
        assertEquals(listOf("allow", "reject"), p.options.map { it.id })
    }

    // --- Timeline ---

    @Test fun timelineFoldsChunksAndToolCards() {
        var t = Timeline().withUser("make a timer")
        t = t.apply(AcpUpdate.ThoughtChunk("m1", "Think"))
        t = t.apply(AcpUpdate.ThoughtChunk("m1", "ing"))
        t = t.apply(AcpUpdate.ToolCall("c1", "write", "other", "in_progress", JsonPrimitive("x")))
        t = t.apply(AcpUpdate.ToolCallUpdate("c1", "completed", "ok", null))
        t = t.apply(AcpUpdate.MessageChunk("m2", "Built "))
        t = t.apply(AcpUpdate.MessageChunk("m2", "it."))
        assertEquals(4, t.items.size)
        assertEquals("Thinking", (t.items[1] as Item.Thought).text)
        val tool = t.items[2] as Item.Tool
        assertEquals("completed", tool.status); assertEquals("ok", tool.output)
        assertEquals("Built it.", (t.items[3] as Item.Agent).text)
        assertEquals(t.items.size, t.items.map { it.key }.toSet().size)
    }

    @Test fun chunksWithoutIdsGetUniqueKeys() {
        var t = Timeline()
        t = t.apply(AcpUpdate.MessageChunk(null, "a"))
        t = t.withUser("next")
        t = t.apply(AcpUpdate.MessageChunk(null, "b"))
        assertEquals(t.items.size, t.items.map { it.key }.toSet().size)
    }

    @Test fun timelineSurvivesJson() {
        val t = Timeline().withUser("hi").withSurface("Timer", "https://kiln.local/p/timer/", "timer")
        val back = KilnJson.decodeFromString(Timeline.serializer(), KilnJson.encodeToString(Timeline.serializer(), t))
        assertEquals(t.items, back.items)
    }

    // --- Capabilities and policy ---

    @Test fun capabilityScopes() {
        assertTrue(Capabilities.of("data:groceries") != null)
        assertNull(Capabilities.of("data"))
        assertNull(Capabilities.of("data:Bad Name"))
        assertTrue(Capabilities.of("net:api.open-meteo.com") != null)
        assertNull(Capabilities.of("net:localhost"))
        assertNull(Capabilities.of("location:precise"))
        assertNull(Capabilities.of("root"))
        assertEquals("Read and change your data in groceries", Capabilities.describe("data:groceries"))
    }

    @Test fun policyTable() {
        val agent = Caller.Agent("s")
        assertEquals(Decision.ALLOW, Policy.decide(agent, "vibrate"))
        assertEquals(Decision.ASK, Policy.decide(agent, "location"))
        assertEquals(Decision.ALLOW, Policy.decide(agent, "location", setOf("location")))
        assertEquals(Decision.ASK, Policy.decide(agent, "sms.send", setOf("sms.send")))
        val plugin = Caller.Plugin("p", "P", 1, setOf("location", "sms.send", "data:groceries"))
        assertEquals(Decision.ALLOW, Policy.decide(plugin, "location"))
        assertEquals(Decision.ASK, Policy.decide(plugin, "sms.send"))
        assertEquals(Decision.DENY, Policy.decide(plugin, "contacts"))
        assertEquals(Decision.DENY, Policy.decide(plugin, "data:secrets"))
        assertEquals(Decision.ALLOW, Policy.decide(plugin, "data:groceries"))
        assertEquals(Decision.DENY, Policy.decide(plugin, "nonsense"))
        assertFalse(Policy.rememberable("phone.call"))
    }

    @Test fun manifestValidation() {
        val good = Manifests.parse("""{"id":"tip-calc","name":"Tips","capabilities":["vibrate","data:tips"]}""", setOf("index.html"))
        assertTrue(good.problems.toString(), good.ok)
        val bad = Manifests.parse("""{"id":"Tip Calc","name":"","entry":"../x.html","capabilities":["root","vibrate","vibrate"]}""", setOf("index.html"))
        assertFalse(bad.ok)
        assertTrue(bad.problems.size >= 4)
        assertFalse(Manifests.parse("""{"id":"x1","name":"X"}""", emptySet()).ok) // entry missing
        assertFalse(Manifests.parse("not json", emptySet()).ok)
    }

    // --- Plugin store ---

    private fun tmp(): File = Files.createTempDirectory("kiln").toFile()

    private fun writePlugin(ws: File, id: String, manifest: String, html: String = "<h1>hi</h1>"): File =
        File(ws, id).apply { mkdirs(); File(this, "kiln.json").writeText(manifest); File(this, "index.html").writeText(html) }

    @Test fun storeVersionsApproveRollback() {
        val ws = tmp(); val store = PluginStore(File(tmp(), "plugins"))
        val src = writePlugin(ws, "timer", """{"id":"timer","name":"Timer","capabilities":["vibrate","alarm"]}""")
        val v1 = store.snapshot(src)
        assertEquals(1, v1.version)
        assertNull(store.state("timer")!!.current) // not running until approved
        store.approve("timer", 1, listOf("vibrate", "alarm"))
        assertEquals(1, store.state("timer")!!.current)
        File(src, "index.html").writeText("<h1>v2</h1>")
        val v2 = store.snapshot(src)
        assertEquals(2, v2.version)
        assertEquals(1, store.state("timer")!!.current) // v2 waits for approval
        // The running copy is a snapshot: editing the workspace doesn't change it.
        assertEquals("<h1>hi</h1>", File(store.versionDir("timer", 1), "index.html").readText())
        store.approve("timer", 2, listOf("vibrate", "alarm"))
        store.rollback("timer", 1)
        assertEquals(1, store.state("timer")!!.current)
        try { store.approve("timer", 2, listOf("contacts")); fail() } catch (_: PluginException) {}
    }

    @Test fun glanceIsPlainShortText() {
        val now = 1_000_000L
        val g = Glances.parse("""{"value":"4 to buy\nnow","text":"since\u0007 Saturday","rows":["Oat milk","Lemons"],"progress":62}""", now)!!
        assertEquals("4 to buy now", g.value) // line breaks and control characters become spaces
        assertEquals("since Saturday", g.text)
        assertEquals(listOf("Oat milk", "Lemons"), g.rows)
        assertEquals(62, g.progress)
        assertEquals(16, Glances.parse("""{"value":"${"x".repeat(40)}"}""", now)!!.value.length)
        assertNull(Glances.parse("null", now)) // cleared
        assertNull(Glances.parse("""{"value":"  "}""", now))
        for (bad in listOf("""{"value":"a","rows":["1","2","3","4"]}""", """{"value":"a","progress":140}""", """{"value":"a","html":"<b>"}""",
            """{"value":"a","until":${now + 8L * 24 * 3600 * 1000}}""", "[1]")) {
            try { Glances.parse(bad, now); fail(bad) } catch (_: IllegalArgumentException) {}
        }
    }

    @Test fun glanceCountsDown() {
        val now = 1_000_000L
        val g = Glances.parse("""{"value":"4:00","until":${now + 240_000},"doneText":"Tea ready"}""", now)!!
        assertEquals("4:00", Glances.display(g, now))
        assertEquals("3:12", Glances.display(g, now + 48_000))
        assertEquals("Tea ready", Glances.display(g, now + 240_000))
        assertEquals("2 h 0 min", Glances.display(Glances.parse("""{"value":"x","until":${now + 7_200_000}}""", now)!!, now))
    }

    @Test fun storeKeepsGlances() {
        val ws = tmp(); val store = PluginStore(File(tmp(), "plugins"))
        store.snapshot(writePlugin(ws, "list", """{"id":"list","name":"List"}"""))
        val before = store.changes.value
        store.setGlance("list", Glances.parse("""{"value":"4 to buy"}""", 1))
        assertEquals("4 to buy", store.glance("list")!!.value)
        assertTrue(store.changes.value > before)
        store.setGlance("list", null)
        assertNull(store.glance("list"))
        try { store.setGlance("nope", null); fail() } catch (_: PluginException) {}
    }

    @Test fun storeRejectsBadPlugins() {
        val ws = tmp(); val store = PluginStore(File(tmp(), "plugins"))
        val src = writePlugin(ws, "other-name", """{"id":"timer","name":"Timer"}""")
        try { store.snapshot(src); fail() } catch (e: PluginException) { assertTrue(e.message!!.contains("folder name")) }
        val src2 = writePlugin(ws, "spy", """{"id":"spy","name":"Spy","capabilities":["keylogger"]}""")
        try { store.snapshot(src2); fail() } catch (e: PluginException) { assertTrue(e.message!!.contains("unknown capability")) }
    }

    // --- Data store ---

    @Test fun dataStore() {
        val d = DataStore(tmp())
        d.put("groceries", "milk", JsonPrimitive(2))
        assertEquals(JsonPrimitive(2), d.get("groceries", "milk"))
        assertEquals(listOf("groceries"), d.collections())
        assertTrue(d.delete("groceries", "milk"))
        assertTrue(d.list("groceries").isEmpty())
        try { d.put("../etc", "k", JsonPrimitive(1)); fail() } catch (_: IllegalArgumentException) {}
    }

    // --- MCP server protocol ---

    @Test fun mcpServerLifecycle() = runBlocking {
        val tool = McpTool("echo", "Echo", Schema.obj(listOf("text"), mapOf("text" to Schema.str("t")))) { a -> ToolResult.ok(a.str("text") ?: "") }
        val s = McpServer("kiln", "0.1.0", "phone tools") { listOf(tool) }
        val init = obj(s.handle("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{}}}""")!!)
        assertEquals("2025-06-18", init["result"]!!.jsonObject["protocolVersion"]!!.jsonPrimitive.content)
        assertNull(s.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        val list = obj(s.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")!!)
        assertEquals("echo", list["result"]!!.jsonObject["tools"]!!.jsonArray[0].jsonObject["name"]!!.jsonPrimitive.content)
        val call = obj(s.handle("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"echo","arguments":{"text":"hi"}}}""")!!)
        val r = call["result"]!!.jsonObject
        assertEquals("hi", r["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertFalse(r["isError"]!!.jsonPrimitive.boolean)
        val unknown = obj(s.handle("""{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"nope"}}""")!!)
        assertTrue(unknown.containsKey("error"))
    }

    @org.junit.Test
    fun quietSourcesNeverLeadTheLockScreen() {
        val quiet = com.hejitech.kiln.core.lock.LockSource("glance:alarms", "a", "Alarms", "Off", "No alarms", quiet = true)
        val battery = com.hejitech.kiln.core.lock.LockSource("fact:battery", "b", "Battery", "80%")
        val layout = com.hejitech.kiln.core.lock.LockLayout(listOf("glance:alarms", "fact:battery"), by = "model", at = 0)
        val stack = com.hejitech.kiln.core.lock.LockLayouts.stack(layout, listOf(quiet, battery), 0, wide = true)
        org.junit.Assert.assertEquals(listOf("fact:battery", "glance:alarms"), stack.items.map { it.source.ref })
        org.junit.Assert.assertEquals(com.hejitech.kiln.core.lock.LockSize.Row, stack.items[1].size)
        org.junit.Assert.assertTrue(com.hejitech.kiln.core.plugins.Glances.parse("""{"value":"Free","quiet":true}""", 0)!!.quiet)
    }

    @org.junit.Test
    fun aResponseNeverOvertakesTheUpdatesBeforeIt() = kotlinx.coroutines.runBlocking {
        val seen = java.util.Collections.synchronizedList(mutableListOf<String>())
        val toPeer = java.io.PipedOutputStream(); val fromUs = java.io.PipedInputStream(toPeer)
        val peerOut = java.io.PipedOutputStream(); val ourIn = java.io.PipedInputStream(peerOut)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val rpc = com.hejitech.kiln.core.acp.JsonRpcConnection(ourIn, toPeer, scope, { _, _ -> kotlinx.serialization.json.JsonNull }, { _, p ->
            kotlinx.coroutines.delay(20); seen += p["n"].toString()
        })
        rpc.start()
        val peer = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val line = java.io.BufferedReader(java.io.InputStreamReader(fromUs)).readLine()
            val id = com.hejitech.kiln.core.acp.KilnJson.parseToJsonElement(line).jsonObject["id"]
            val out = StringBuilder()
            for (n in 1..5) out.append("""{"jsonrpc":"2.0","method":"session/update","params":{"n":$n}}""").append('\n')
            out.append("""{"jsonrpc":"2.0","id":$id,"result":{}}""").append('\n')
            peerOut.write(out.toString().toByteArray()); peerOut.flush()
        }
        rpc.request("session/prompt", kotlinx.serialization.json.JsonObject(emptyMap()))
        org.junit.Assert.assertEquals(listOf("1", "2", "3", "4", "5"), seen.toList())
        peer.cancel(); scope.cancel()
    }
}
