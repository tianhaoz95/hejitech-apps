package com.hejitech.kiln.broker

import android.content.Context
import com.hejitech.kiln.browser.Browser
import com.hejitech.kiln.core.mcp.Schema
import com.hejitech.kiln.core.mcp.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import java.io.File

/**
 * The browser as broker actions (decision #100): the agent's `phone_browser_*` tools, agent-only.
 * Opening and reading pages is "browser"; clicking and typing on them is "browser.act". Sending a
 * sign-in or payment form, and typing into a password, card or code field, are never the agent's:
 * those come back as an error that says to hand the tab to the person (`browser.handoff`).
 */
class BrowserActions(private val context: Context, private val browser: Browser, private val workspace: File) {
    fun all(): Map<String, Action> = listOf(open(), read(), tabs(), click(), type(), scroll(), back(), screenshot(), handoff(), close())
        .associateBy { it.name }

    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
    private fun host(u: String) = runCatching { java.net.URI(u).host?.removePrefix("www.") }.getOrNull() ?: u.take(60)

    private fun tabJson(t: Browser.TabInfo) = buildJsonObject {
        put("tab", JsonPrimitive(t.id)); put("url", JsonPrimitive(t.url)); put("title", JsonPrimitive(t.title)); put("loading", JsonPrimitive(t.loading))
    }

    private suspend fun <T> guard(f: suspend () -> T): T = try { f() } catch (e: Browser.PageException) {
        if (e.guarded) throw BrokerException(
            "Not for Origami: ${e.message!!.removePrefix("GUARDED: ")}. Hand the tab to the person with phone_browser_handoff, " +
                "saying what they need to do there (sign in, pay, enter the code), then read the page again.",
        )
        throw BrokerException(e.message ?: "the page refused")
    } catch (e: IllegalStateException) { throw BrokerException(e.message ?: "the browser couldn't") } catch (e: IllegalArgumentException) { throw BrokerException(e.message ?: "bad address") }

    private fun open() = Action(
        "browser.open",
        "Open a web page in Origami's browser (the person can watch the same tab and take over): \"url\", or \"query\" to search the web. " +
            "\"newTab\" keeps the current page. \"show\": true brings the browser to the front for the person. Then browser.read to see it.",
        Schema.obj(props = mapOf(
            "url" to Schema.str("Web address (https://… or example.com)"),
            "query" to Schema.str("Words to search the web for"),
            "newTab" to Schema.bool("Open in a new tab"),
            "show" to Schema.bool("Show the browser to the person"),
        )),
        { "browser" },
        { a -> a.str("query")?.takeIf { it.isNotBlank() }?.let { "Search the web for \"${it.take(60)}\"" } ?: "Open ${host(a.str("url").orEmpty())} in the browser" },
    ) { a ->
        val target = a.str("url")?.takeIf { it.isNotBlank() } ?: a.str("query")?.takeIf { it.isNotBlank() }
            ?: throw BrokerException("give \"url\" or \"query\"")
        guard {
            val t = browser.open(target, newTab = a.bool("newTab") == true)
            if (a.bool("show") == true) Browser.show(context)
            browser.agentAt.value = System.currentTimeMillis()
            browser.settle(t)
            tabJson(t.info())
        }
    }

    private fun read() = Action(
        "browser.read",
        "What the page in a tab says now: url, title, its main text, and its interactive elements, each with a \"ref\" " +
            "(e12) to click or type into. Refs change when the page does: read again after acting.",
        Schema.obj(props = mapOf("tab" to Schema.int("Tab (default: the current one)"), "maxChars" to Schema.int("Most text to return (default 12000)"))),
        { "browser" }, { "Read the page in the browser" },
    ) { a -> guard { browser.read(a.int("tab"), (a.int("maxChars") ?: 12_000).coerceIn(500, 60_000)) } }

    private fun tabs() = Action(
        "browser.tabs", "The browser's open tabs.", Schema.obj(props = emptyMap()), { "browser" }, { "See the browser's tabs" },
    ) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { browser.restore() }
        JsonArray(browser.tabs.value.map(::tabJson))
    }

    private fun click() = Action(
        "browser.click", "Click an element on the page by its ref from browser.read (a link, button, checkbox, tab…).",
        Schema.obj(listOf("ref"), mapOf("ref" to Schema.str("Element ref, e.g. e12"), "tab" to Schema.int("Tab (default: current)"))),
        { "browser.act" }, { a -> "Click on a web page (${a.str("ref")})" },
    ) { a -> guard { browser.click(a.int("tab"), a.str("ref") ?: throw BrokerException("missing \"ref\"")) } }

    private fun type() = Action(
        "browser.type",
        "Type into a field on the page by its ref (replacing what's there; a select takes an option's text). \"submit\": true presses Enter. " +
            "Never for passwords, card numbers or codes: those are the person's (phone_browser_handoff).",
        Schema.obj(listOf("ref", "text"), mapOf(
            "ref" to Schema.str("Element ref"), "text" to Schema.str("What to type"),
            "submit" to Schema.bool("Press Enter after"), "tab" to Schema.int("Tab (default: current)"),
        )),
        { "browser.act" }, { a -> "Type \"${a.str("text").orEmpty().take(40)}\" on a web page" },
    ) { a ->
        guard { browser.type(a.int("tab"), a.str("ref") ?: throw BrokerException("missing \"ref\""), a.str("text").orEmpty(), a.bool("submit") == true) }
    }

    private fun scroll() = Action(
        "browser.scroll", "Scroll the page: \"down\", \"up\", \"top\" or \"bottom\".",
        Schema.obj(listOf("direction"), mapOf("direction" to Schema.enum("Where", listOf("down", "up", "top", "bottom")), "tab" to Schema.int("Tab"))),
        { "browser" }, { "Scroll a web page" },
    ) { a -> guard { browser.scroll(a.int("tab"), a.str("direction") ?: "down") } }

    private fun back() = Action(
        "browser.back", "Go back a page.", Schema.obj(props = mapOf("tab" to Schema.int("Tab"))), { "browser" }, { "Go back a page" },
    ) { a -> guard { buildJsonObject { put("wentBack", JsonPrimitive(browser.back(a.int("tab")))) } } }

    private fun screenshot() = Action(
        "browser.screenshot",
        "A picture of what the tab shows, saved in the workspace (its path): read it with your file tool when you can see images.",
        Schema.obj(props = mapOf("tab" to Schema.int("Tab"))), { "browser" }, { "Take a picture of the web page" },
    ) { a ->
        guard {
            val f = browser.screenshot(a.int("tab"))
            buildJsonObject { put("path", JsonPrimitive(f.relativeTo(workspace).path)); put("bytes", JsonPrimitive(f.length())) }
        }
    }

    private fun handoff() = Action(
        "browser.handoff",
        "Hand the browser to the person for what only they should do (sign in, pay, type a code, solve a check, confirm an order): " +
            "it comes to the front with \"ask\" and waits until they tap Done (up to 10 minutes). Then read the page again.",
        Schema.obj(listOf("ask"), mapOf("ask" to Schema.str("What they need to do, briefly"))),
        { "browser" }, { a -> "Ask you to finish something in the browser: ${a.str("ask").orEmpty().take(80)}" },
    ) { a ->
        val done = browser.handoff(a.str("ask")?.take(200) ?: "finish this page", 10 * 60_000L)
        val t = browser.tab(null)?.info()
        buildJsonObject {
            put("done", JsonPrimitive(done))
            put("say", JsonPrimitive(if (done) "They're done." else "They didn't finish within 10 minutes."))
            put("page", t?.let(::tabJson) ?: JsonNull)
        }
    }

    private fun close() = Action(
        "browser.close", "Close a tab.", Schema.obj(listOf("tab"), mapOf("tab" to Schema.int("Tab"))), { "browser" }, { "Close a browser tab" },
    ) { a ->
        val id = a.int("tab") ?: throw BrokerException("missing \"tab\"")
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { browser.close(id) }
        buildJsonObject { put("closed", JsonPrimitive(id)) } as JsonElement
    }
}
