package com.hejitech.kiln.surface

import com.hejitech.kiln.R
import androidx.compose.ui.graphics.toArgb

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.hejitech.kiln.broker.Broker
import com.hejitech.kiln.core.caps.Caller
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.plugins.PluginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale

/**
 * What a web surface is showing: a plugin version, or one-off UI the agent presented.
 * Every surface has its own origin (`https://<id>.p.kiln.local`, `https://present.kiln.local`), so
 * plugins never share storage or cookies.
 */
sealed interface SurfaceTarget {
    val url: String

    /** [suffix]: the query and #hash it was asked for ("?surface=card", "#new"), kept so the page sees them. */
    data class Plugin(val id: String, val version: Int, val entry: String, val testMode: Boolean = false, val suffix: String = "") : SurfaceTarget {
        override val url get() = "https://$id.p.kiln.local/v$version/$entry$suffix"
    }

    data class Presented(val file: String) : SurfaceTarget {
        override val url get() = "https://present.kiln.local/$file"
    }

    companion object {
        /** Parses a URL stored in the timeline back into a target. */
        fun parse(url: String): SurfaceTarget? {
            val u = Uri.parse(url)
            val host = u.host ?: return null
            return when {
                host == "present.kiln.local" -> Presented(u.lastPathSegment ?: return null)
                host.endsWith(".p.kiln.local") -> {
                    val segs = u.pathSegments
                    val v = segs.firstOrNull()?.removePrefix("v")?.toIntOrNull() ?: return null
                    // The query (surface=card|inline) and the #hash (kiln.expand) reach the page (#110).
                    val suffix = (u.encodedQuery?.let { "?$it" } ?: "") + (u.encodedFragment?.let { "#$it" } ?: "")
                    Plugin(host.removeSuffix(".p.kiln.local"), v, segs.drop(1).joinToString("/"), suffix = suffix)
                }
                else -> null
            }
        }
    }
}

/** Builds web surfaces. Serves Kiln's own files, blocks every other network request. */
class Surfaces(
    private val context: Context,
    private val store: PluginStore,
    private val broker: Broker,
    private val presentDir: File,
    private val mediaDir: File,
    /** The person's interactive shell, for the Terminal plugin (decision #148). */
    private val shell: com.hejitech.kiln.term.Shell,
    /** A plugin asked the agent for something (kiln.agent). */
    private val onAgentRequest: (pluginName: String, text: String) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** kiln.expand(hash) from a card or an inline view: open the plugin full screen at #hash. */
    var onExpand: (id: String, hash: String) -> Unit = { _, _ -> }
    private val lastGlance = HashMap<String, Long>()
    private val bridgeJs by lazy { context.assets.open("kiln.js").readBytes().decodeToString() }

    /** Every surface on screen, so a theme switch reaches them in place (decision #45). */
    private val live = java.util.Collections.newSetFromMap(java.util.WeakHashMap<WebView, Boolean>())

    /**
     * A plugin's full view closed (#110): its card on Home and any inline copy were under it the
     * whole time and never saw the page hide, so tell them it came back (visibilitychange), the
     * event plugins already reload on.
     */
    fun refresh(id: String) {
        val origin = "https://$id.p.kiln.local/"
        live.toList().filter { it.url?.startsWith(origin) == true }
            .forEach { it.evaluateJavascript("document.dispatchEvent(new Event('visibilitychange'))", null) }
    }

    init {
        // The person switched Light/Dark or Mood: every plugin follows at once, without a reload.
        scope.launch {
            androidx.compose.runtime.snapshotFlow { com.hejitech.kiln.ui.K.palette }.collect { p ->
                val t = if (p.dark) "dark" else "light"
                val accent = String.format(Locale.ROOT, "#%06x", p.ember.toArgb() and 0xFFFFFF)
                val bg = String.format(Locale.ROOT, "#%06x", p.bg.toArgb() and 0xFFFFFF)
                val onAcc = String.format(Locale.ROOT, "#%06x", p.onEmber.toArgb() and 0xFFFFFF)
                val js = "document.documentElement.style.setProperty('--o-accent','$accent');" +
                    "document.documentElement.style.setProperty('--o-brand','$accent');" +
                    "document.documentElement.style.setProperty('--o-on-accent','$onAcc');" +
                    "if(document.documentElement.dataset.surface!=='card')document.documentElement.style.setProperty('--o-bg','$bg');" +
                    "window.__kilnTheme && window.__kilnTheme('$t');"
                live.toList().forEach { it.evaluateJavascript(js, null) }
            }
        }
    }

    /** For tests: what a surface reported (console errors, actions it used, denials). */
    class Report {
        val errors = mutableListOf<String>()
        val actions = mutableListOf<String>()
        val logs = mutableListOf<String>()
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun create(target: SurfaceTarget, onClose: () -> Unit = {}, report: Report? = null): WebView {
        val caller: Caller = when (target) {
            is SurfaceTarget.Plugin -> {
                val state = store.state(target.id)
                val v = state?.versions?.firstOrNull { it.version == target.version }
                val grants = if (target.testMode) v?.manifest?.capabilities.orEmpty() else v?.approved.orEmpty()
                Caller.Plugin(target.id, v?.manifest?.name ?: target.id, target.version, grants.toSet())
            }
            is SurfaceTarget.Presented -> Caller.Plugin("present", "Presented view", 0, emptySet())
        }
        // A page's prefers-color-scheme follows the theme of the WebView's context: match Kiln's.
        val dark = com.hejitech.kiln.ui.K.palette.dark
        val web = WebView(android.view.ContextThemeWrapper(context, if (dark) R.style.Theme_Kiln_WebDark else R.style.Theme_Kiln_WebLight))
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = true
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            // Settings → Look → Size reaches plugin pages as their text size.
            textZoom = Math.round(com.hejitech.kiln.ui.UiScale.load(context) * 100)
        }
        web.setBackgroundColor((if ("surface=card" in target.url) com.hejitech.kiln.ui.K.panel else com.hejitech.kiln.ui.K.bg).toArgb())
        web.addJavascriptInterface(Bridge(web, target, caller, onClose, report), "KilnNative")
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                val line = "${m.messageLevel().name.lowercase(Locale.ROOT)}: ${m.message()} (${m.sourceId().substringAfterLast('/')}:${m.lineNumber()})"
                report?.logs?.add(line)
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) report?.errors?.add(line)
                return true
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse = serve(req.url, target)
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                // Navigation stays inside the surface's own origin.
                return Uri.parse(target.url).host != req.url.host
            }
        }
        web.loadUrl(target.url)
        live.add(web)
        return web
    }

    private fun serve(url: Uri, target: SurfaceTarget): WebResourceResponse {
        val host = url.host ?: return deny()
        val path = url.path.orEmpty().trimStart('/')
        if (path.contains("..")) return deny()
        if (path.startsWith("media/")) return file(File(mediaDir, path.removePrefix("media/")), url)
        // The plugin kit: Origami's own stylesheet, the same for every plugin (decision #45).
        if (host == "kit.kiln.local") return kit(path)
        return when {
            target is SurfaceTarget.Presented && host == "present.kiln.local" -> file(File(presentDir, path), url)
            target is SurfaceTarget.Plugin && host == "${target.id}.p.kiln.local" -> {
                val v = path.substringBefore('/').removePrefix("v").toIntOrNull() ?: return deny()
                file(File(store.versionDir(target.id, v), path.substringAfter('/')), url)
            }
            else -> deny()
        }
    }

    private fun file(f: File, url: Uri): WebResourceResponse {
        if (!f.isFile) return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        val ext = f.extension.lowercase(Locale.ROOT)
        val mime = MIME[ext] ?: "application/octet-stream"
        var bytes = f.readBytes()
        if (ext == "html" || ext == "htm") bytes = inject(bytes.decodeToString(), url).toByteArray()
        return WebResourceResponse(mime, "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(bytes))
    }

    /** Puts the content security policy and the bridge first in every page. */
    private fun inject(html: String, url: Uri): String {
        val origin = "https://${url.host}"
        val csp = "default-src $origin https://*.kiln.local 'unsafe-inline' 'unsafe-eval' data: blob:; connect-src $origin; form-action 'none'"
        val dark = com.hejitech.kiln.ui.K.palette.dark
        val pluginId = url.host.orEmpty().removeSuffix(".p.kiln.local").takeIf { url.host.orEmpty().endsWith(".p.kiln.local") }
        // Where it's drawn: "card" on Home (small, on paper), else a full page or the conversation.
        val surface = url.getQueryParameter("surface")?.takeIf { it in setOf("card", "page", "inline") } ?: "page"
        val theme = "<script>document.documentElement.dataset.theme='${if (dark) "dark" else "light"}';document.documentElement.dataset.surface='$surface'</script>" +
            "<style>${themeCss(pluginId)}</style><link rel=\"stylesheet\" href=\"https://kit.kiln.local/origami.css\">"
        val head = "<meta http-equiv=\"Content-Security-Policy\" content=\"$csp\">$theme<script>$bridgeJs</script>"
        val i = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
        return if (i != null) html.substring(0, i.range.last + 1) + head + html.substring(i.range.last + 1)
        else "<!doctype html><head>$head</head>$html"
    }

    private fun kit(path: String): WebResourceResponse {
        if (!Regex("[a-z0-9-]+\\.(css|js|svg)").matches(path)) return deny()
        val bytes = runCatching { context.assets.open("kit/$path").readBytes() }.getOrNull()
            ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        return WebResourceResponse(MIME[path.substringAfterLast('.')], "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(bytes))
    }

    /** The kit's colours, from @kiln/design-system's active palette (Light/Dark + Mood): one source for both. */
    private fun themeCss(pluginId: String?): String {
        fun hex(c: androidx.compose.ui.graphics.Color): String {
            val a = c.toArgb(); val rgb = String.format(Locale.ROOT, "%06x", a and 0xFFFFFF); val alpha = (a ushr 24) and 0xFF
            return if (alpha == 0xFF) "#$rgb" else "#$rgb" + String.format(Locale.ROOT, "%02x", alpha)
        }
        val mood = com.hejitech.kiln.ui.K.mood
        val lightPal = com.hejitech.kiln.ui.Palette.of(dark = false, mood = mood)
        val darkPal = com.hejitech.kiln.ui.Palette.of(dark = true, mood = mood)
        val tint = hex(pluginId?.let { com.hejitech.kiln.ui.pluginTint(it) } ?: darkPal.ember)
        fun vars(p: com.hejitech.kiln.ui.Palette) =
            "--o-bg:${hex(p.bg)};--o-paper:${hex(p.panel)};--o-paper-2:${hex(p.panel2)};--o-line:${hex(p.line)};" +
                "--o-text:${hex(p.text)};--o-dim:${hex(p.dim)};--o-faint:${hex(p.faint)};" +
                "--o-accent:${hex(p.ember)};--o-brand:${hex(p.ember)};--o-accent-soft:${hex(p.emberDim)};--o-on-accent:${hex(p.onEmber)};" +
                "--o-ok:${hex(p.ok)};--o-bad:${hex(p.bad)};--o-warn:${hex(p.warn)};--o-fold:${hex(p.foldShade)};--o-tint:$tint;"
        val light = vars(lightPal)
        val dark = vars(darkPal)
        fun card(p: com.hejitech.kiln.ui.Palette) = "--o-bg:${hex(p.panel)};--o-paper:${hex(p.bg)};--o-paper-2:${hex(p.panel2)};"
        return ":root,:root[data-theme=light]{$light}:root[data-theme=dark]{$dark}" +
            ":root[data-surface=card],:root[data-surface=card][data-theme=light]{${card(lightPal)}}" +
            ":root[data-surface=card][data-theme=dark]{${card(darkPal)}}"
    }

    private fun deny() = WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private inner class Bridge(
        private val web: WebView,
        private val target: SurfaceTarget,
        private val caller: Caller,
        private val onClose: () -> Unit,
        private val report: Report?,
    ) {
        @JavascriptInterface
        fun info(): String = buildJsonObject {
            val p = caller as Caller.Plugin
            put("id", p.id); put("name", p.name); put("version", p.version)
            if ((target as? SurfaceTarget.Plugin)?.testMode == true) put("test", true)
            putJsonArray("capabilities") { p.grants.forEach { add(JsonPrimitive(it)) } }
        }.toString()

        @JavascriptInterface
        fun call(id: Int, action: String, argsJson: String) {
            scope.launch {
                val args = runCatching { com.hejitech.kiln.core.acp.KilnJson.parseToJsonElement(argsJson) as JsonObject }.getOrDefault(JsonObject(emptyMap()))
                if (target is SurfaceTarget.Plugin && target.testMode) {
                    // Tests exercise the plugin without touching the phone: check grants, return nothing.
                    report?.actions?.add(action)
                    val action0 = broker.actions().firstOrNull { it.name == action }
                    val grant = action0?.let { runCatching { it.grant(args) }.getOrNull() }
                    val p = caller as Caller.Plugin
                    if (action0 == null) report?.errors?.add("called unknown action $action")
                    else if (grant == null || Capabilities.of(grant) == null || grant !in p.grants) report?.errors?.add("used $action ($grant) without declaring it in kiln.json")
                    settle(id, true, TEST_RESULTS[action] ?: "null")
                    return@launch
                }
                if (action == "terminal.open") { openShell(id, args); return@launch }
                runCatching { broker.invoke(caller, action, args) }
                    .onSuccess { settle(id, true, it.toString()) }
                    .onFailure { settle(id, false, JsonPrimitive(it.message ?: "failed").toString()) }
            }
        }

        /**
         * The Terminal plugin's live shell (decision #148). Opening is a broker call (the `terminal`
         * capability, only that plugin's; logged once); then the shell's output streams into the page,
         * batched per frame, and the person's keys come back through [termWrite], neither logged per key.
         */
        private var viewer: ShellViewer? = null

        private suspend fun openShell(id: Int, args: JsonObject) {
            runCatching {
                broker.invoke(caller, "terminal.open", args)
                val rows = (args["rows"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 24
                val cols = (args["cols"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 80
                val v = viewer ?: ShellViewer(web).also { viewer = it }
                val recent = kotlinx.coroutines.withContext(Dispatchers.IO) { shell.attach(v, rows, cols) }
                buildJsonObject { put("recent", android.util.Base64.encodeToString(recent, android.util.Base64.NO_WRAP)) }
            }.onSuccess { settle(id, true, it.toString()) }
                .onFailure { settle(id, false, JsonPrimitive(it.message ?: "failed").toString()) }
        }

        @JavascriptInterface
        fun termWrite(text: String) { if (viewer != null) shell.write(text.toByteArray()) }

        @JavascriptInterface
        fun termResize(rows: Int, cols: Int) { if (viewer != null) shell.resize(rows.coerceIn(2, 500), cols.coerceIn(2, 500)) }

        private fun settle(id: Int, ok: Boolean, json: String) {
            web.evaluateJavascript("window.__kilnSettle($id, $ok, ${JsonPrimitive(json)})", null)
        }

        @JavascriptInterface
        fun agent(text: String) {
            if (target is SurfaceTarget.Plugin && target.testMode) { report?.actions?.add("agent"); return }
            scope.launch { onAgentRequest((caller as Caller.Plugin).name, text.take(2000)) }
        }

        /** kiln.glance(): returns "" or the problem, which kiln.js throws in the page. */
        @JavascriptInterface
        fun glance(json: String): String {
            val p = caller as Caller.Plugin
            if (target !is SurfaceTarget.Plugin) return "kiln.glance is for installed plugins"
            val now = System.currentTimeMillis()
            val g = try { com.hejitech.kiln.core.plugins.Glances.parse(json.take(4000), now) } catch (e: IllegalArgumentException) {
                report?.errors?.add(e.message ?: "bad glance"); return e.message ?: "bad glance"
            }
            if (target.testMode) { report?.actions?.add("glance"); return "" }
            synchronized(lastGlance) {
                if (now - (lastGlance[p.id] ?: 0) < 2000) return "kiln.glance: at most once every 2 seconds"
                lastGlance[p.id] = now
            }
            runCatching { store.setGlance(p.id, g) }.onFailure { return it.message ?: "failed" }
            return ""
        }

        @JavascriptInterface
        fun close() { scope.launch { onClose() } }

        @JavascriptInterface
        fun expand(hash: String) {
            val t = target as? SurfaceTarget.Plugin ?: return
            if (t.testMode) return
            val h = hash.removePrefix("#").take(200).filter { it.isLetterOrDigit() || it in "-_=&." }
            scope.launch { onExpand(t.id, h) }
        }

        @JavascriptInterface
        fun log(level: String, message: String) {
            val line = "$level: $message"
            report?.logs?.add(line)
            if (level == "error") report?.errors?.add(line)
        }
    }

    /** Streams the shell into one page: output gathered and handed over once a frame (#148). */
    private inner class ShellViewer(private val web: WebView) : com.hejitech.kiln.term.Shell.Viewer {
        private val pending = java.io.ByteArrayOutputStream()
        private var scheduled = false
        private val main = android.os.Handler(android.os.Looper.getMainLooper())

        init {
            web.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: android.view.View) {}
                override fun onViewDetachedFromWindow(v: android.view.View) { shell.detach(this@ShellViewer) }
            })
        }

        override fun output(bytes: ByteArray) {
            synchronized(pending) {
                pending.write(bytes)
                if (scheduled) return
                scheduled = true
            }
            main.postDelayed({
                val chunk = synchronized(pending) { scheduled = false; pending.toByteArray().also { pending.reset() } }
                val b64 = android.util.Base64.encodeToString(chunk, android.util.Base64.NO_WRAP)
                web.evaluateJavascript("window.__kilnTerm && window.__kilnTerm.output('$b64')", null)
            }, 12)
        }

        override fun ended() { main.post { web.evaluateJavascript("window.__kilnTerm && window.__kilnTerm.ended()", null) } }
    }

    companion object {
        /** Plausible empty answers for test runs, so plugin code that reads results doesn't trip on null. */
        val TEST_RESULTS = mapOf(
            "data.list" to "{}",
            "alarm.list" to """[{"id":1,"time":"07:00","label":"Wake up","days":["mon","tue","wed","thu","fri"],"repeat":"Weekdays","date":null,"enabled":true,"next":"2026-01-02T07:00","nextSpoken":"7:00 AM tomorrow","snoozed":false,"by":"person"}]""",
            "alarm.change" to """{"alarm":{"id":1,"time":"07:30","label":"Wake up","days":[],"repeat":"Once","date":null,"enabled":true,"next":"2026-01-02T07:30","nextSpoken":"7:30 AM tomorrow","snoozed":false,"by":"person"},"say":"It rings 7:30 AM tomorrow."}""",
            "alarm.cancel" to """{"cancelled":1}""",
            "alarm.stop" to """{"stopped":1,"snoozed":false}""",
            "reminders.list" to """{"reminders":[{"id":1,"title":"Buy milk","notes":"","due":"2026-01-01","dueSpoken":"today","hasTime":false,"overdue":false,"repeat":null,"list":"Reminders","flagged":false,"done":false,"by":"person"}],"lists":["Reminders"],"say":""}""",
            "reminders.add" to """{"added":{"id":2,"title":"Test","notes":"","due":null,"dueSpoken":null,"hasTime":false,"overdue":false,"repeat":null,"list":"Reminders","flagged":false,"done":false,"by":"person"},"say":"Added."}""",
            "reminders.change" to """{"changed":{"id":1,"title":"Buy milk","notes":"","due":"2026-01-02","dueSpoken":"tomorrow","hasTime":false,"overdue":false,"repeat":null,"list":"Reminders","flagged":false,"done":false,"by":"person"},"say":"Changed."}""",
            "reminders.complete" to """{"reminder":{"id":1,"title":"Buy milk","notes":"","due":"2026-01-01","dueSpoken":"today","hasTime":false,"overdue":false,"repeat":null,"list":"Reminders","flagged":false,"done":true,"by":"person"},"say":"Done."}""",
            "reminders.remove" to """{"removed":{"id":1,"title":"Buy milk"}}""",
            "reminders.clearDone" to """{"cleared":0}""",
            "contacts.search" to "[]",
            "calendar.events" to """{"events":[{"id":1,"title":"Dentist","day":"Thursday, January 1","start":"10:00 AM","end":"10:30 AM","when":"2026-01-01T10:00","until":"2026-01-01T10:30","allDay":false,"minutes":30,"location":"","notes":"","calendar":"Origami","calendarId":1,"color":"#d9573b"}],"from":"Thursday, January 1","days":1,"say":""}""",
            "calendar.calendars" to """{"calendars":[{"id":1,"name":"Origami","account":"On this device only","local":true,"writable":true,"default":true,"color":"#d9573b"}]}""",
            "calendar.add" to """{"added":{"id":2,"title":"Test","when":"2026-01-01T09:00","minutes":60,"spoken":"Thursday, January 1 at 9:00 AM","location":"","calendar":"Origami"},"say":"Added Test."}""",
            "calendar.change" to """{"changed":{"id":1,"title":"Dentist","when":"2026-01-01T11:00","minutes":30,"spoken":"Thursday, January 1 at 11:00 AM","location":"","calendar":"Origami"},"was":"","say":"Moved."}""",
            "calendar.remove" to """{"removed":{"id":1,"title":"Dentist","when":"2026-01-01T10:00","minutes":30,"spoken":"","location":"","calendar":"Origami"},"say":"Removed."}""",
            "volume" to """{"stream":"media","level":50,"was":50,"say":"The media volume is at 50%."}""",
            "brightness" to """{"level":50,"was":50,"auto":false,"say":"The brightness is at 50%."}""",
            "wifi" to """{"on":true,"say":"Wi-Fi is on."}""",
            "sms.read" to "[]",
            "device.status" to """{"batteryPercent":80,"charging":false,"network":"wifi","time":"9:00 AM, Thursday, January 1","localTime":"2026-01-01T09:00","timeZone":"UTC","model":"test","android":"16"}""",
            "location.get" to """{"latitude":0,"longitude":0,"accuracyMeters":10,"at":"2026-01-01T09:00:00Z"}""",
            "camera.photo" to """{"path":"","url":"","bytes":0}""",
            "net.fetch" to """{"status":200,"contentType":"application/json","body":"{}"}""",
            "terminal.status" to """{"available":true}""",
            "terminal.run" to """{"exit":0,"output":"","cwd":"/workspace"}""",
            "terminal.open" to """{"recent":""}""",
            "browser.list" to """[{"tab":1,"url":"https://example.com/","title":"Example Domain","host":"example.com","current":true,"loading":false}]""",
            "browser.show" to "true",
            "browser.closeTab" to "true",
            "sensors.read" to """{"sensor":"light","values":[0]}""",
            "alarm.set" to """{"id":2,"ringsAt":"2026-01-02T07:00","alarm":{"id":2,"time":"07:00","label":"","days":[],"repeat":"Once","date":null,"enabled":true,"next":"2026-01-02T07:00","nextSpoken":"7:00 AM tomorrow","snoozed":false,"by":"person"},"say":"Alarm set."}""",
            "notify" to """{"id":1}""",
            "clipboard.read" to """{"text":""}""",
            "call.audio" to """{"heard":"both","seconds":12.0,"ended":"call ended","transcript":[{"at":"0:00","text":"Hello?"}]}""",
        )

        val MIME = mapOf(
            "html" to "text/html", "htm" to "text/html", "js" to "text/javascript", "mjs" to "text/javascript",
            "css" to "text/css", "json" to "application/json", "svg" to "image/svg+xml", "png" to "image/png",
            "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "webp" to "image/webp", "gif" to "image/gif",
            "woff2" to "font/woff2", "txt" to "text/plain", "mp3" to "audio/mpeg", "wav" to "audio/wav",
        )
    }
}
