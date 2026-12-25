package com.hejitech.kiln.mcp

import com.hejitech.kiln.core.mcp.obj
import kotlinx.serialization.json.JsonPrimitive
import com.hejitech.kiln.broker.Approvals
import com.hejitech.kiln.broker.Broker
import com.hejitech.kiln.broker.Choice
import com.hejitech.kiln.broker.Toggle
import com.hejitech.kiln.core.caps.Caller
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.caps.Manifests
import com.hejitech.kiln.core.mcp.McpTool
import com.hejitech.kiln.core.mcp.Schema
import com.hejitech.kiln.core.mcp.ToolResult
import com.hejitech.kiln.core.mcp.str
import com.hejitech.kiln.lock.LockText
import com.hejitech.kiln.core.plugins.PluginException
import com.hejitech.kiln.core.plugins.PluginStore
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/** What the tools need from the running app. */
interface AgentHost {
    fun currentSessionId(): String
    /** Adds a web surface card to the conversation. */
    fun showSurface(title: String, url: String, pluginId: String?)
    /** Opens a plugin full screen. */
    fun openPlugin(id: String)
    /** The person's "Show on Home" answer when installing a plugin. */
    fun showOnHome(id: String, shown: Boolean) {}
    /** Loads a plugin version off screen with mocked capabilities; returns problems found (empty = passed). */
    suspend fun testPlugin(id: String, version: Int): PluginTestResult
}

data class PluginTestResult(val errors: List<String>, val actions: List<String>, val logs: List<String>) {
    fun summary() = buildString {
        if (errors.isEmpty()) append("passed") else append("failed:\n" + errors.joinToString("\n") { "  - $it" })
        if (actions.isNotEmpty()) append("\nactions it called while loading: ${actions.distinct().joinToString()}")
        if (logs.isNotEmpty()) append("\nconsole:\n" + logs.take(20).joinToString("\n") { "  $it" })
    }
}

/**
 * The tools the agent gets through Kiln's MCP server: one per broker action (`phone_*`, same
 * policy and approvals as plugins get, but for the agent), plus the plugin lifecycle and `present`.
 */
class KilnTools(
    private val broker: Broker,
    private val store: PluginStore,
    private val approvals: Approvals,
    private val workspace: File,
    private val presentDir: File,
    private val host: AgentHost,
    private val terminal: com.hejitech.kiln.term.Terminal? = null,
    /** Settings → Terminal is on and Origami Terminal is installed. */
    private val terminalOn: () -> Boolean = { false },
    private val audit: com.hejitech.kiln.broker.Audit? = null,
    private val lock: com.hejitech.kiln.lock.Lock? = null,
    private val call: com.hejitech.kiln.broker.CallAudio? = null,
    private val sip: com.hejitech.kiln.broker.SipPhone? = null,
    /** Puts a plugin that comes with Origami back to its original (decision #96). */
    private val resetBundled: (suspend (String) -> Pair<Boolean, String>)? = null,
) {
    fun all(): List<McpTool> = phoneTools() + pluginTools() + present() + lockTools() + callTools() + (if (terminalOn()) terminalTools() else emptyList())

    /**
     * The lock screen (decision #38): a ranked stack. The on-phone model orders it by itself when
     * things change; these let the main agent see it and set the order, or pin something on top
     * until a time ("keep my flight on the lock screen until I land").
     */
    private fun lockTools(): List<McpTool> {
        val l = lock ?: return emptyList()
        val refs = kotlinx.serialization.json.buildJsonObject {
            put("type", JsonPrimitive("array"))
            put("items", kotlinx.serialization.json.buildJsonObject { put("type", JsonPrimitive("string")) })
        }
        return listOf(
            McpTool(
                "lock_sources",
                "What the lock screen can show right now (locked-safe: no message senders or private details), one ref per line, " +
                    "and the current order. Refs: fact:event, fact:weather, fact:messages, fact:battery, fact:alarm, glance:<plugin id> " +
                    "(a plugin's glance, set with kiln.glance).",
                Schema.obj(props = emptyMap()),
            ) { _ ->
                val src = l.sources()
                val cur = l.layout.value
                ToolResult.ok(LockText.status(src, cur))
            },
            McpTool(
                "lock_compose",
                "Set the order of the lock screen, most important first: the first is drawn big, the next two as cards, the rest as rows. " +
                    "Only refs from lock_sources. Optionally pin refs on top until a time (at most 48 hours). The on-phone model reorders " +
                    "by itself when things change, except while a pin is in force.",
                Schema.obj(listOf("order"), mapOf(
                    "order" to refs,
                    "pin" to refs,
                    "pin_until" to Schema.int("When the pin ends, epoch milliseconds"),
                )),
            ) { a ->
                val now = System.currentTimeMillis()
                val layout = runCatching { com.hejitech.kiln.core.lock.LockLayouts.parse(a, l.sources(now).map { it.ref }.toSet(), now, "agent") }
                    .getOrElse { return@McpTool ToolResult.error(it.message ?: "invalid layout") }
                l.set(layout)
                audit?.record(com.hejitech.kiln.broker.AuditEntry(now, "agent", "lock.compose", "lock screen", "allowed", layout.order.joinToString().take(160)))
                ToolResult.ok("the lock screen now shows: ${layout.order.joinToString()}" + (layout.pinUntil?.let { " (${layout.pinned.joinToString()} pinned on top until ${java.util.Date(it)})" } ?: ""))
            },
        )
    }

    /**
     * The rest of a call the person let the agent hear (decision #91): `phone_call_audio` asks them
     * and starts listening; these read on, turn by turn, without asking again for the same call.
     */
    private fun callTools(): List<McpTool> {
        val c = call ?: return emptyList()
        fun logged(action: String, r: JsonObject): ToolResult {
            val said = (r["said"] as? kotlinx.serialization.json.JsonArray)?.size
            audit?.record(com.hejitech.kiln.broker.AuditEntry(System.currentTimeMillis(), "agent", action, "call.audio",
                if (r["error"] != null) "failed" else "allowed", (if (said != null) "Read $said lines of the call" else "Stopped listening to the call")))
            return r["error"]?.let { ToolResult.error((it as JsonPrimitive).content) } ?: ToolResult.ok(r.toString())
        }
        return listOf(
            McpTool(
                "call_transcript",
                "What was said on the call since you last asked, after phone_call_audio started listening. Waits up to " +
                    "`wait` seconds for the next turn when nothing new has been said. `listening` turns false when the call ends.",
                Schema.obj(props = mapOf("wait" to Schema.int("Seconds to wait for the next turn, 0 to 120 (default 20)"))),
            ) { a -> logged("call.transcript", c.next((a["wait"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 20)) },
            McpTool("call_stop", "Stop listening to the call (it also stops by itself when the call ends).", Schema.obj(props = emptyMap())) { _ ->
                logged("call.stop", c.stop())
            },
        ) + sipTools()
    }

    /**
     * A call Origami holds itself (decision #93): `phone_call_dial` asks the person and dials; these
     * carry the conversation on, for that call only. Each is audited under `call.talk`.
     */
    private fun sipTools(): List<McpTool> {
        val p = sip ?: return emptyList()
        fun logged(action: String, what: String, r: JsonObject): ToolResult {
            audit?.record(com.hejitech.kiln.broker.AuditEntry(System.currentTimeMillis(), "agent", action, "call.talk",
                if (r["error"] != null) "failed" else "allowed", what))
            return r["error"]?.let { ToolResult.error((it as JsonPrimitive).content) } ?: ToolResult.ok(r.toString())
        }
        fun JsonObject.int(k: String, d: Int) = (this[k] as? JsonPrimitive)?.content?.toIntOrNull() ?: d
        fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.content.orEmpty()
        val listen = "listen" to Schema.int("Seconds to wait for them to start answering, 0 to 60 (default 15)")
        return listOf(
            McpTool(
                "call_say",
                "Say something on the call phone_call_dial placed, in Origami's voice, then hear their reply: returns `said`, " +
                    "what they answered (once they've paused). Keep it to one or two short spoken sentences.",
                Schema.obj(listOf("text"), mapOf("text" to Schema.str("What to say, as you'd say it aloud"), listen)),
            ) { a -> logged("call.say", "Said on the call: ${a.text("text").take(120)}", p.say(a.text("text"), a.int("listen", 15).coerceIn(0, 60))) },
            McpTool(
                "call_keys",
                "Press keypad keys on the call (phone menus, extensions), then hear what they say next.",
                Schema.obj(listOf("keys"), mapOf("keys" to Schema.str("Keys to press: 0-9, * and #"), listen)),
            ) { a -> logged("call.keys", "Pressed ${a.text("keys")} on the call", p.keys(a.text("keys"), a.int("listen", 10).coerceIn(0, 60))) },
            McpTool(
                "call_continue",
                "Answer the call worker's question (phone_call_dial returned status needs_you) and let it carry on with the " +
                    "call; returns like phone_call_dial: done with the outcome, or needs_you again. Answer from what the " +
                    "person decided or told you; ask them when you don't know.",
                Schema.obj(listOf("answer"), mapOf("answer" to Schema.str("The person's decision or the detail it asked for, e.g. 'Take Tuesday at 2:30'"))),
            ) { a -> logged("call.continue", "Told the call worker: ${a.text("answer").take(120)}", p.carryOn(a.text("answer"))) },
            McpTool("call_hang_up", "End the call phone_call_dial placed (say goodbye with call_say first).", Schema.obj(props = emptyMap())) { _ ->
                logged("call.hangup", "Hung up the call", p.hangUp())
            },
        )
    }

    private fun pathsSchema(desc: String) = kotlinx.serialization.json.buildJsonObject {
        put("type", JsonPrimitive("array"))
        put("items", kotlinx.serialization.json.buildJsonObject { put("type", JsonPrimitive("string")) })
        put("description", JsonPrimitive(desc))
    }

    private fun JsonObject.paths(): List<String>? = (this["paths"] as? kotlinx.serialization.json.JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }?.takeIf { it.isNotEmpty() }

    private fun log(action: String, ok: Boolean, summary: String) = audit?.record(
        com.hejitech.kiln.broker.AuditEntry(System.currentTimeMillis(), "agent", action, "terminal", if (ok) "allowed" else "failed", summary.take(160)),
    )

    /**
     * The terminal (decision #30): Alpine Linux in Origami Terminal, another app with its own Linux
     * user, so commands can't reach the person's texts, contacts, calls, camera or Origami's files.
     * It has the network. Its `/workspace` is separate: files move with copy_in / copy_out.
     */
    private fun terminalTools(): List<McpTool> {
        val t = terminal ?: return emptyList()
        return listOf(
            McpTool(
                "terminal_run",
                "Run a shell command in your Linux terminal: Alpine Linux (busybox sh, apk) in its own sandbox, working directory " +
                    "/workspace, with network access but no access to the phone's data or hardware (use phone_* tools for those). " +
                    "Install what you need with `apk add` (python3, py3-pip, nodejs, git, …); installs persist. Its /workspace is " +
                    "separate from your own workspace: use terminal_copy_in / terminal_copy_out to move files. Output is cut at 60K characters.",
                Schema.obj(listOf("command"), mapOf(
                    "command" to Schema.str("Shell command, run with sh -c"),
                    "timeout_seconds" to Schema.int("Stop it after this many seconds (default 120, at most 1800)"),
                )),
            ) { a ->
                val cmd = a.str("command") ?: return@McpTool ToolResult.error("missing command")
                val secs = (a["timeout_seconds"]?.jsonPrimitive?.intOrNull ?: 120).coerceIn(1, 1800)
                val r = runCatching { t.run(cmd, secs * 1000L) }.getOrElse { log("terminal.run", false, cmd); return@McpTool ToolResult.error(it.message ?: "terminal failed") }
                log("terminal.run", r.ok && r.value == 0, cmd)
                if (!r.ok) ToolResult.error(r.text) else ToolResult.ok("exit ${r.value}\n${r.text}")
            },
            McpTool(
                "terminal_copy_in",
                "Copy files or folders from your workspace (e.g. plugins/tea-timer) into the terminal's /workspace, same relative paths.",
                Schema.obj(listOf("paths"), mapOf("paths" to pathsSchema("Paths relative to your workspace"))),
            ) { a ->
                val paths = a.paths() ?: return@McpTool ToolResult.error("missing paths")
                val r = runCatching { t.copyIn(workspace, paths) }.getOrElse { return@McpTool ToolResult.error(it.message ?: "copy failed") }
                log("terminal.copy_in", r.ok, paths.joinToString())
                if (r.ok) ToolResult.ok("copied ${r.text} into /workspace") else ToolResult.error(r.text)
            },
            McpTool(
                "terminal_copy_out",
                "Copy files or folders from the terminal's /workspace into your workspace, same relative paths (overwrites).",
                Schema.obj(listOf("paths"), mapOf("paths" to pathsSchema("Paths relative to /workspace"))),
            ) { a ->
                val paths = a.paths() ?: return@McpTool ToolResult.error("missing paths")
                val (r, files) = runCatching { t.copyOut(workspace, paths) }.getOrElse { return@McpTool ToolResult.error(it.message ?: "copy failed") }
                log("terminal.copy_out", r.ok, paths.joinToString())
                if (r.ok) ToolResult.ok("copied ${files.size} files: " + files.take(50).joinToString()) else ToolResult.error(r.text)
            },
            McpTool(
                "terminal_reset",
                "Wipe the terminal (installed packages and /workspace) and start from a fresh Alpine. The person confirms.",
                Schema.obj(props = emptyMap()),
            ) { _ ->
                val ok = approvals.ask("Origami agent", "Reset the terminal?", listOf("Installed packages and the terminal's files are deleted."),
                    listOf(Choice("reset", "Reset", destructive = true), Choice("keep", "Keep", primary = true)))
                if (ok != "reset") return@McpTool ToolResult.error("the person kept the terminal as it is")
                val r = t.reset(); log("terminal.reset", r.ok, "")
                if (r.ok) ToolResult.ok("the terminal is fresh") else ToolResult.error(r.text)
            },
        )
    }

    // Not the Terminal and Browser plugins' own actions (#147): the agent has terminal_* and phone_browser_* for those.
    private fun phoneTools() = broker.available().filter { a ->
        runCatching { com.hejitech.kiln.core.caps.Capabilities.of(a.grant(JsonObject(emptyMap())))?.onlyFor }.getOrNull() == null
    }.map { a ->
        McpTool("phone_" + a.name.replace('.', '_'), a.doc, a.schema) { args ->
            val r = broker.invoke(Caller.Agent(host.currentSessionId()), a.name, args)
            ToolResult.ok(r.toString())
        }
    }

    /** Writes [files] (relative path → text; a JSON value is written as JSON) into the plugin's source folder. */
    /**
     * Installs plugins/<id>/ from the workspace as a new version: snapshot, the off-screen test, the
     * kit check, then the person's approval of its capabilities. The agent's plugin_install and the
     * plugins that come with Origami (decision #96) both go through here. (ok, message).
     */
    /** [preapproved]: Origami's own plugins at first start (decision #109), installed without the sheet. */
    suspend fun installPlugin(id: String, who: String = "Origami agent", showOnHome: Boolean = true, preapproved: Boolean = false): Pair<Boolean, String> {
        val v = try { store.snapshot(pluginSource(id)) } catch (e: PluginException) { return false to (e.message ?: "invalid plugin") }
        val tested = host.testPlugin(id, v.version)
        // Plugins are part of the OS: their colours must follow its theme (decision #45).
        val style = com.hejitech.kiln.core.plugins.PluginStyle.check(
            store.versionDir(id, v.version).walkTopDown().filter { it.isFile && it.extension.lowercase() in setOf("html", "htm", "css") }
                .associate { it.relativeTo(store.versionDir(id, v.version)).path to it.readText() },
        )
        val test = tested.copy(errors = tested.errors + style)
        store.recordTest(id, v.version, test.summary())
        if (test.errors.isNotEmpty()) {
            store.prune(id)
            return false to "version ${v.version} of $id was not installed: the test ${test.summary()}"
        }
        val m = v.manifest
        val old = store.state(id)?.currentVersion
        val newGrants = m.capabilities.filterNot { it in old?.approved.orEmpty() }
        val details = if (m.capabilities.isEmpty()) listOf("Needs no access to your phone or data")
        else m.capabilities.map { (if (it in newGrants && old != null) "New: " else "") + Capabilities.describe(it) }
        val onHome = if (old == null) Toggle("Show on Home", showOnHome) else null
        val answer = if (preapproved) "install" else approvals.ask(
            who = who,
            title = if (old == null) "Install ${m.icon} ${m.name}?" else "Update ${m.icon} ${m.name} to version ${v.version}?",
            details = listOfNotNull(m.description.takeIf { it.isNotBlank() }) + details,
            choices = listOf(Choice("install", if (old == null) "Install" else "Update", primary = true), Choice("no", "Not now", destructive = true)),
            toggle = onHome,
        )
        if (answer != "install") {
            store.prune(id)
            return false to "the person did not approve ${m.name} version ${v.version}"
        }
        onHome?.let { host.showOnHome(id, it.value) }
        store.approve(id, v.version, m.capabilities)
        store.prune(id)
        return true to "installed ${m.name} ($id) version ${v.version}; test ${test.summary()}. Open it with plugin_open."
    }

    /** Copies a plugin's files into plugins/<id>/ in the workspace (replacing what's there). */
    fun putSource(id: String, files: Map<String, ByteArray>) {
        val dir = pluginSource(id)
        dir.deleteRecursively(); dir.mkdirs()
        files.forEach { (path, bytes) -> File(dir, path).also { it.parentFile?.mkdirs() }.writeBytes(bytes) }
    }

    private fun writeSource(id: String, files: JsonObject) {
        if (files.size > 200) throw PluginException("a plugin may have at most 200 files")
        val dir = pluginSource(id)
        files.forEach { (path, value) ->
            if (!SAFE_PATH.matches(path) || path.split('/').any { it == ".." || it == "." }) throw PluginException("bad file path \"$path\"")
            val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: value.toString()
            if (text.length > 4_000_000) throw PluginException("$path is too large")
            File(dir, path).apply { parentFile?.mkdirs() }.writeText(text)
        }
    }

    private fun pluginSource(id: String): File {
        if (!Manifests.ID.matches(id)) throw PluginException("plugin ids are lowercase letters, digits and dashes")
        return File(workspace, "plugins/$id")
    }

    private fun pluginTools() = listOf(
        McpTool(
            "plugin_install",
            "Install or update a plugin from its source folder plugins/<id>/ in the workspace (kiln.json + files; see AGENTS.md). " +
                "Pass `files` ({\"kiln.json\": \"…\", \"index.html\": \"…\"}) to write or replace those files in the folder first, in the same call. " +
                "Origami snapshots it as a new version, loads it off screen to test it (console errors, undeclared capabilities, a failing kiln.selfTest), " +
                "then asks the person to approve its capabilities. Only an approved version runs. Fix what a failed test reports and call this again.",
            Schema.obj(
                listOf("id"),
                mapOf(
                    "id" to Schema.str("The plugin id (its folder name)"),
                    "files" to Schema.any("Optional: files to write into plugins/<id>/ first, as an object of relative path → file text"),
                ),
            ),
        ) { a ->
            val id = a.str("id") ?: return@McpTool ToolResult.error("missing id")
            a.obj("files")?.let { files ->
                try { writeSource(id, files) } catch (e: PluginException) { return@McpTool ToolResult.error(e.message ?: "invalid files") }
            }
            installPlugin(id).let { (ok, text) -> if (ok) ToolResult.ok(text) else ToolResult.error(text) }
        },
        McpTool(
            "plugin_reset",
            "Put a plugin that comes with Origami (\"calendar\") back to its original, as a new version (the person approves it). " +
                "Use when the person asks to undo all their changes to it; plugin_rollback goes back one version.",
            Schema.obj(listOf("id"), mapOf("id" to Schema.str("The plugin id, e.g. calendar"))),
        ) { a ->
            val id = a.str("id") ?: return@McpTool ToolResult.error("missing id")
            val r = resetBundled ?: return@McpTool ToolResult.error("not available")
            r(id).let { (ok, text) -> if (ok) ToolResult.ok(text) else ToolResult.error(text) }
        },
        McpTool(
            "plugin_open",
            "Open an installed plugin full screen for the person (and add it to the conversation).",
            Schema.obj(listOf("id"), mapOf("id" to Schema.str("Plugin id"))),
        ) { a ->
            val id = a.str("id") ?: return@McpTool ToolResult.error("missing id")
            val s = store.state(id)?.takeIf { it.currentVersion != null } ?: return@McpTool ToolResult.error("$id is not installed")
            val v = s.currentVersion!!
            host.showSurface("${v.manifest.icon} ${v.manifest.name}", "https://$id.p.kiln.local/v${v.version}/${v.manifest.entry}", id)
            host.openPlugin(id)
            ToolResult.ok("opened ${v.manifest.name}")
        },
        McpTool(
            "plugin_list",
            "The installed plugins: id, name, current version, approved capabilities, all versions.",
            Schema.obj(props = emptyMap()),
        ) { _ ->
            val list = store.list()
            if (list.isEmpty()) ToolResult.ok("no plugins installed")
            else ToolResult.ok(list.joinToString("\n") { s ->
                val cur = s.currentVersion
                "${s.id}: ${cur?.manifest?.name ?: "(not installed)"} v${s.current ?: "-"} " +
                    "caps=${cur?.approved.orEmpty()} versions=${s.versions.map { it.version }}"
            })
        },
        McpTool(
            "plugin_rollback",
            "Make an earlier approved version of a plugin the current one.",
            Schema.obj(listOf("id", "version"), mapOf("id" to Schema.str("Plugin id"), "version" to Schema.int("Version to run"))),
        ) { a ->
            val id = a.str("id") ?: return@McpTool ToolResult.error("missing id")
            val ver = a["version"]?.jsonPrimitive?.intOrNull ?: return@McpTool ToolResult.error("missing version")
            try { store.rollback(id, ver); ToolResult.ok("$id now runs version $ver") } catch (e: PluginException) { ToolResult.error(e.message ?: "failed") }
        },
        McpTool(
            "plugin_remove",
            "Remove a plugin and all its versions (the person confirms). Its data collections stay.",
            Schema.obj(listOf("id"), mapOf("id" to Schema.str("Plugin id"))),
        ) { a ->
            val id = a.str("id") ?: return@McpTool ToolResult.error("missing id")
            val s = store.state(id) ?: return@McpTool ToolResult.error("$id is not installed")
            val name = s.currentVersion?.manifest?.name ?: id
            val ok = approvals.ask("Origami agent", "Remove $name?", listOf("Its data stays in your data collections."),
                listOf(Choice("remove", "Remove", destructive = true), Choice("keep", "Keep", primary = true)))
            if (ok != "remove") ToolResult.error("the person kept $name") else { store.remove(id); ToolResult.ok("removed $name") }
        },
    )

    private var presented = 0

    private fun present() = listOf(
        McpTool(
            "present",
            "Show the person a one-off view in the conversation: a self-contained HTML document (inline CSS/JS, dark background #0E0F11, " +
                "mobile width) for an answer that reads better as UI: a chart, a comparison, a summary card, a form preview. " +
                "It has no access to the phone or the network. For something the person will come back to, build a plugin instead.",
            Schema.obj(listOf("title", "html"), mapOf("title" to Schema.str("Short title"), "html" to Schema.str("Complete HTML document"))),
        ) { a ->
            val html = a.str("html") ?: return@McpTool ToolResult.error("missing html")
            if (html.length > 500_000) return@McpTool ToolResult.error("keep presented views under 500 KB")
            presentDir.mkdirs()
            val name = "view-${System.currentTimeMillis()}-${++presented}.html"
            File(presentDir, name).writeText(html)
            host.showSurface(a.str("title") ?: "View", "https://present.kiln.local/$name", null)
            ToolResult.ok("shown to the person in the conversation")
        },
    )

    @Suppress("unused")
    private fun JsonObject.has(k: String) = containsKey(k)
}

private val SAFE_PATH = Regex("^[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*$")
