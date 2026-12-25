package com.hejitech.kiln.broker

import android.content.Context
import com.hejitech.kiln.browser.Browser
import com.hejitech.kiln.core.mcp.Schema
import com.hejitech.kiln.core.mcp.str
import com.hejitech.kiln.term.Terminal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull

/**
 * What Origami's own Terminal and Browser plugins call (#147), so the person can use the terminal
 * and the browser the agent uses, sharing its /workspace, installs and tabs. Their capabilities
 * (`terminal`, `browser.tabs`) are only those plugins' and never the agent's: it has its own
 * `terminal_*` and `phone_browser_*` tools, so these aren't offered to it as phone tools. (Their names
 * must not be the agent's: `browser.tabs` and `browser.close` are BrowserActions'.)
 */
class OwnPluginActions(
    private val context: Context,
    private val browser: Browser,
    private val terminal: () -> Terminal,
    private val terminalOn: () -> Boolean,
) {
    fun all(): Map<String, Action> = listOf(terminalStatus(), terminalOpen(), terminalRun(), browserTabs(), browserShow(), browserClose()).associateBy { it.name }

    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
    private fun host(u: String) = runCatching { java.net.URI(u).host?.removePrefix("www.") }.getOrNull() ?: u.take(60)

    // --- terminal ---

    /** Why the terminal can't be used here, or null. */
    private fun terminalMissing(): String? = when {
        !terminal().installed -> "Origami Terminal isn't on this phone (it comes with Origami's OS edition)"
        !terminalOn() -> "the terminal is off: turn it on in Settings → Terminal"
        else -> null
    }

    private fun terminalStatus() = Action(
        "terminal.status", "Whether the terminal can be used, and why not.",
        Schema.obj(props = emptyMap()), { "terminal" }, { "Check the terminal" },
    ) {
        val why = terminalMissing()
        buildJsonObject { put("available", JsonPrimitive(why == null)); why?.let { put("reason", JsonPrimitive(it)) } }
    }

    /**
     * The Terminal plugin's live shell (decision #148). This checks and logs the opening; Surfaces
     * then attaches the page to [com.hejitech.kiln.term.Shell] and streams it.
     */
    private fun terminalOpen() = Action(
        "terminal.open", "Open the person's interactive shell (a real terminal: vim, top, ssh) at rows x cols.",
        Schema.obj(props = mapOf("rows" to Schema.int("Rows"), "cols" to Schema.int("Columns"))),
        { "terminal" }, { "Open your terminal" },
    ) {
        terminalMissing()?.let { throw BrokerException(it) }
        JsonPrimitive(true)
    }

    private fun terminalRun() = Action(
        "terminal.run",
        "Run a shell command in the terminal (Alpine Linux, sh -c) from \"cwd\" (default /workspace). Returns its exit code, " +
            "output (stdout and stderr, cut at 60K characters) and the directory it ended in.",
        Schema.obj(listOf("command"), mapOf(
            "command" to Schema.str("Shell command"),
            "cwd" to Schema.str("Directory to run it in (absolute)"),
            "timeoutSeconds" to Schema.int("Stop it after this many seconds (default 300, at most 1800)"),
        )),
        { "terminal" },
        { a -> "Run `${a.str("command").orEmpty().take(60)}` in the terminal" },
    ) { a ->
        val cmd = a.str("command")?.takeIf { it.isNotBlank() } ?: throw BrokerException("give \"command\"")
        terminalMissing()?.let { throw BrokerException(it) }
        val cwd = a.str("cwd")?.takeIf { it.startsWith("/") && '\n' !in it } ?: "/workspace"
        val secs = (a.int("timeoutSeconds") ?: 300).coerceIn(1, 1800)
        val r = runCatching { terminal().run(TerminalScript.wrap(cmd, cwd), secs * 1000L) }
            .getOrElse { throw BrokerException(it.message ?: "the terminal didn't answer") }
        if (!r.ok) throw BrokerException(r.text)
        val (output, end) = TerminalScript.split(r.text)
        buildJsonObject {
            put("exit", JsonPrimitive(r.value)); put("output", JsonPrimitive(output)); put("cwd", JsonPrimitive(end ?: cwd))
        }
    }

    // --- browser ---

    private fun browserTabs() = Action(
        "browser.list", "The browser's open tabs (shared with the agent): id, address, title, and which is current.",
        Schema.obj(props = emptyMap()), { "browser.tabs" }, { "See the browser's tabs" },
    ) {
        withContext(Dispatchers.Main) { browser.restore() }
        val cur = browser.current.value
        JsonArray(browser.tabs.value.map { t ->
            buildJsonObject {
                put("tab", JsonPrimitive(t.id)); put("url", JsonPrimitive(t.url)); put("title", JsonPrimitive(t.title))
                put("host", JsonPrimitive(host(t.url))); put("current", JsonPrimitive(t.id == cur)); put("loading", JsonPrimitive(t.loading))
            }
        })
    }

    private fun browserShow() = Action(
        "browser.show",
        "Show the browser screen: with \"url\" (an address, or words to search for) it opens there first, in a new tab if " +
            "\"newTab\"; with \"tab\" it switches to that tab.",
        Schema.obj(props = mapOf(
            "url" to Schema.str("Address or words to search"),
            "newTab" to Schema.bool("Open in a new tab"),
            "tab" to Schema.int("Tab id from browser.list"),
        )),
        { "browser.tabs" },
        { a -> a.str("url")?.takeIf { it.isNotBlank() }?.let { "Open ${host(Browser.toUrl(it))} in the browser" } ?: "Show the browser" },
    ) { a ->
        val url = a.str("url")?.takeIf { it.isNotBlank() }
        val tab = a.int("tab")
        withContext(Dispatchers.Main) {
            browser.restore()
            when {
                url != null -> runCatching { browser.open(url, newTab = a.bool("newTab") == true) }
                    .getOrElse { throw BrokerException(it.message ?: "bad address") }
                tab != null -> { if (browser.tab(tab)?.id != tab) throw BrokerException("no tab $tab"); browser.current.value = tab }
            }
            Browser.show(context)
        }
        JsonPrimitive(true)
    }

    private fun browserClose() = Action(
        "browser.closeTab", "Close a tab (by id from browser.list).",
        Schema.obj(listOf("tab"), mapOf("tab" to Schema.int("Tab id"))), { "browser.tabs" }, { "Close a browser tab" },
    ) { a ->
        val id = a.int("tab") ?: throw BrokerException("give \"tab\"")
        withContext(Dispatchers.Main) { browser.restore(); browser.close(id) }
        JsonPrimitive(true)
    }
}

/** A person's command, run so the directory it ends in comes back with its output (#147). */
object TerminalScript {
    private const val MARK = '\u001e'

    fun wrap(command: String, cwd: String): String =
        "cd ${quote(cwd)} 2>/dev/null || cd /workspace\n$command\n__kiln_e=\$?\nprintf '\\n\\036%s' \"\$(pwd)\"\nexit \$__kiln_e"

    /** Output without the trailer, and the directory, when the command didn't exit first. */
    fun split(text: String): Pair<String, String?> {
        val i = text.lastIndexOf(MARK)
        if (i < 0) return text to null
        val dir = text.substring(i + 1).trim().takeIf { it.startsWith("/") }
        return text.substring(0, i).removeSuffix("\n") to dir
    }

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
