package com.hejitech.kiln.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.net.URLEncoder
import kotlin.coroutines.resume

/**
 * Origami's browser (decision #100): tabs the agent and the person share. One engine for now,
 * Android's WebView, behind the few things Origami needs from any engine (open, read, act, picture);
 * GeckoView or Servo could take its place without changing the tools or the screen.
 *
 * The agent never browses out of sight: [BrowserActivity] shows the same tab live, says when Origami
 * is using it, and lets the person take over at any moment. Sending a sign-in or payment form and
 * typing into a password, card or code field are refused to the agent (page.js): it hands the tab to
 * the person instead ([handoff]).
 */
class Browser(private val app: Context, private val shots: File) {
    data class TabInfo(val id: Int, val url: String, val title: String, val loading: Boolean, val progress: Int)

    /** A tab: its WebView lives as long as the tab, moving between the screen and off-screen. */
    inner class Tab(val id: Int) {
        val host = MutableContextWrapper(app)
        @SuppressLint("SetJavaScriptEnabled")
        val web: WebView = WebView(host).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.setSupportMultipleWindows(false)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            // Like Chrome: cookies kept (sign-ins last), third-party ones too (sign-in buttons and
            // single sign-on that live in another site's frame need them).
            // Debug builds: pages can be inspected over adb (chrome://inspect, DevTools protocol).
            if (com.hejitech.kiln.BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            // Passkeys (#101): WebView takes WebAuthn to Credential Manager as a browser would, for any site.
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
                WebSettingsCompat.setWebAuthenticationSupport(settings, WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER)
                Log.i("KilnBrowser", "passkeys: support ${WebSettingsCompat.getWebAuthenticationSupport(settings)}")
            } else Log.i("KilnBrowser", "passkeys: this WebView has no WebAuthn support")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    if (u.scheme == "http" || u.scheme == "https") return false
                    // tel:, mailto:, intent: and the like leave the browser only when the person tapped them.
                    if (request.hasGesture() && !agentDriving()) runCatching {
                        app.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    return true
                }
                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    this@Tab.url = url
                    if (this@Tab.loaded.isCompleted) this@Tab.loaded = CompletableDeferred()
                    update()
                }
                override fun onPageFinished(view: WebView, url: String) {
                    this@Tab.url = view.url ?: url; this@Tab.title = view.title.orEmpty()
                    this@Tab.loaded.complete(Unit); update()
                    CookieManager.getInstance().flush()
                }
                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { this@Tab.url = url; update() }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) { this@Tab.progress = newProgress; update() }
                override fun onReceivedTitle(view: WebView, title: String?) { this@Tab.title = title.orEmpty(); update() }
                // Camera, microphone and the like: no site gets them (Origami's broker is the way to those).
                override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
            }
        }
        var loaded = CompletableDeferred<Unit>()
        var progress = 0
        // Kept from the WebView's callbacks (main thread), so any thread can read them.
        @Volatile var url = ""
        @Volatile var title = ""
        /** A tab brought back from the last run: its page loads the first time it's used. */
        var pending: String? = null

        fun info() = TabInfo(id, url, title, progress in 1..99, progress)
    }

    private val all = linkedMapOf<Int, Tab>()
    private var nextId = 1
    private val _tabs = MutableStateFlow<List<TabInfo>>(emptyList())
    val tabs: StateFlow<List<TabInfo>> = _tabs
    val current = MutableStateFlow<Int?>(null)

    /** When the agent last acted (ms): the screen says "Origami is using this page" for a while after. */
    val agentAt = MutableStateFlow(0L)
    /** The person took the browser over: the agent's actions wait for it back. */
    val takenOver = MutableStateFlow(false)
    /** What the agent asked the person to do in the browser, while it waits ([handoff]). */
    val handoffAsk = MutableStateFlow<String?>(null)
    private var handoffDone: CompletableDeferred<Unit>? = null

    fun agentDriving() = System.currentTimeMillis() - agentAt.value < 4000

    private fun update() { _tabs.value = all.values.map { it.info() }; save() }

    fun tab(id: Int?): Tab? = all[id ?: current.value ?: -1] ?: all.values.lastOrNull()

    // ---- tabs last across restarts, like Chrome's (sign-ins live in the cookie store) ----

    private val saved = File(app.filesDir, "browser-tabs.json")
    private val io = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private var lastSaved = ""
    private var restored = false

    private fun save() {
        if (!restored) return
        val list = all.values.filter { it.url.startsWith("http") }
        val json = kotlinx.serialization.json.buildJsonObject {
            put("current", JsonPrimitive(list.indexOfFirst { it.id == current.value }))
            put("tabs", kotlinx.serialization.json.JsonArray(list.map { t ->
                kotlinx.serialization.json.buildJsonObject { put("url", JsonPrimitive(t.url)); put("title", JsonPrimitive(t.title)) }
            }))
        }.toString()
        if (json == lastSaved) return
        lastSaved = json
        io.launch { runCatching { saved.writeText(json) } }
    }

    /** Brings back the last run's tabs (main thread), without loading them until they're used. */
    fun restore() {
        if (restored) return
        restored = true
        runCatching {
            val o = Json.parseToJsonElement(saved.readText()).jsonObject
            val list = (o["tabs"] as? kotlinx.serialization.json.JsonArray).orEmpty()
            list.forEach { e ->
                val u = (e.jsonObject["url"] as? JsonPrimitive)?.content ?: return@forEach
                val t = Tab(nextId++)
                t.url = u; t.title = (e.jsonObject["title"] as? JsonPrimitive)?.content.orEmpty(); t.pending = u
                all[t.id] = t
            }
            val i = (o["current"] as? JsonPrimitive)?.content?.toIntOrNull() ?: -1
            current.value = all.values.elementAtOrNull(i)?.id ?: all.keys.lastOrNull()
        }
        lastSaved = ""
        update()
    }

    /** Loads a restored tab's page the first time it's shown or used. */
    fun wake(t: Tab) {
        val u = t.pending ?: return
        t.pending = null
        t.loaded = CompletableDeferred()
        t.web.loadUrl(u)
    }

    /** The tab the agent means, restored and loading. */
    private suspend fun use(id: Int?): Tab = withContext(Dispatchers.Main) {
        restore()
        (tab(id) ?: throw IllegalStateException("no tab open: open a page first")).also { wake(it) }
    }

    /** Writes cookies to disk now (the screen going away, the app pausing). */
    fun flush() { CookieManager.getInstance().flush() }

    // ---- the person and the agent alike ----

    suspend fun open(target: String, newTab: Boolean = false): Tab = withContext(Dispatchers.Main) {
        restore()
        val url = toUrl(target)
        val t = if (newTab || all.isEmpty()) Tab(nextId++).also { all[it.id] = it; offscreen(it) } else tab(null)!!
        current.value = t.id
        t.pending = null
        t.loaded = CompletableDeferred()
        t.url = url
        t.web.loadUrl(url)
        update()
        t
    }

    fun close(id: Int) {
        val t = all.remove(id) ?: return
        (t.web.parent as? ViewGroup)?.removeView(t.web)
        t.web.destroy()
        if (current.value == id) current.value = all.keys.lastOrNull()
        update()
    }

    // ---- the agent ----

    private fun checkTurn() {
        if (takenOver.value) throw IllegalStateException("the person has taken over the browser: wait until they hand it back, or ask them")
        agentAt.value = System.currentTimeMillis()
    }

    /** Waits for the page to finish loading (at most [ms]), then a moment for scripts to draw. */
    suspend fun settle(t: Tab, ms: Long = 15_000) {
        withTimeoutOrNull(ms) { t.loaded.await() }
        delay(500)
    }

    private suspend fun js(t: Tab, script: String): String = withContext(Dispatchers.Main) {
        if (t.web.width == 0) offscreen(t)
        val page = app.assets.open("browser/page.js").bufferedReader().use { it.readText() }
        suspendCancellableCoroutine { c ->
            t.web.evaluateJavascript("$page\n$script") { c.resume(it ?: "null") }
        }
    }

    /** Runs one of page.js's functions: its result, or an error (GUARDED: a form that is the person's). */
    private suspend fun call(t: Tab, fn: String, vararg args: JsonElement): JsonElement {
        val raw = js(t, "window.__origami.$fn(${args.joinToString(",")})")
        // evaluateJavascript gives the returned string JSON-encoded once more.
        val inner = runCatching { Json.decodeFromString<String>(raw) }.getOrNull()
            ?: throw IllegalStateException("the page didn't answer (it may still be loading)")
        val o = Json.parseToJsonElement(inner).jsonObject
        o["error"]?.let { throw PageException((it as JsonPrimitive).content) }
        return o["ok"]!!
    }

    class PageException(message: String) : Exception(message) { val guarded get() = message.orEmpty().startsWith("GUARDED") }

    suspend fun read(id: Int?, maxText: Int): JsonObject {
        checkTurn()
        val t = use(id)
        settle(t, 8_000)
        return call(t, "read", JsonPrimitive(maxText)).jsonObject
    }

    suspend fun click(id: Int?, ref: String): JsonElement {
        checkTurn()
        val t = use(id)
        val r = call(t, "click", JsonPrimitive(ref))
        delay(300)
        settle(t, 10_000)
        return r
    }

    suspend fun type(id: Int?, ref: String, text: String, submit: Boolean): JsonElement {
        checkTurn()
        val t = use(id)
        val r = call(t, "type", JsonPrimitive(ref), JsonPrimitive(text), JsonPrimitive(submit))
        if (submit) { delay(300); settle(t, 10_000) }
        return r
    }

    suspend fun scroll(id: Int?, dir: String): JsonElement {
        checkTurn()
        val t = use(id)
        return call(t, "scroll", JsonPrimitive(dir))
    }

    suspend fun back(id: Int?): Boolean {
        checkTurn()
        val t = use(id)
        val went = withContext(Dispatchers.Main) { t.web.canGoBack().also { if (it) { t.loaded = CompletableDeferred(); t.web.goBack() } } }
        if (went) settle(t, 10_000)
        return went
    }

    /** A picture of what the tab shows now, as a JPEG in the workspace (for a model that sees images). */
    suspend fun screenshot(id: Int?): File {
        checkTurn()
        val t = use(id)
        return withContext(Dispatchers.Main) {
            if (t.web.width == 0) offscreen(t)
            val bm = Bitmap.createBitmap(t.web.width, t.web.height, Bitmap.Config.ARGB_8888)
            t.web.draw(Canvas(bm))
            shots.mkdirs()
            val f = File(shots, "browser-${System.currentTimeMillis()}.jpg")
            withContext(Dispatchers.IO) { f.outputStream().use { bm.compress(Bitmap.CompressFormat.JPEG, 80, it) } }
            bm.recycle()
            f
        }
    }

    /**
     * Shows the browser to the person with what Origami needs them to do (sign in, pay, solve a
     * check), and waits until they tap Done or hand it back (at most [timeoutMs]).
     */
    suspend fun handoff(ask: String, timeoutMs: Long): Boolean {
        val done = CompletableDeferred<Unit>()
        handoffDone = done
        handoffAsk.value = ask
        takenOver.value = true
        withContext(Dispatchers.Main) { show(app) }
        val ok = withTimeoutOrNull(timeoutMs) { done.await() } != null
        handoffAsk.value = null
        takenOver.value = false
        return ok
    }

    /** The person is done with what Origami asked, or hands the browser back. */
    fun handBack() {
        takenOver.value = false
        handoffDone?.complete(Unit)
        handoffDone = null
    }

    fun takeOver() { takenOver.value = true }

    /** Off the screen, a tab still has a phone-sized page, so it lays out and scripts see real sizes. */
    fun offscreen(t: Tab) {
        if (t.web.parent != null) return
        t.host.baseContext = app
        val dm = app.resources.displayMetrics
        val w = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(720)
        val h = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1280)
        t.web.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        t.web.layout(0, 0, w, h)
    }

    companion object {
        private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
        private val HOSTISH = Regex("^[^\\s/]+\\.[a-zA-Z]{2,}(?::\\d+)?(/.*)?$")

        /** An address, a bare host ("example.com/x") or words to search for. */
        fun toUrl(s: String): String {
            val t = s.trim()
            if (t.startsWith("http://") || t.startsWith("https://")) return t
            if (SCHEME.containsMatchIn(t) && !t.contains(' ')) throw IllegalArgumentException("only web addresses (http, https) open in the browser")
            if (HOSTISH.matches(t)) return "https://$t"
            return "https://duckduckgo.com/?q=" + URLEncoder.encode(t, "UTF-8")
        }

        /** Brings the browser screen to the front. */
        fun show(context: Context, url: String? = null) {
            val i = Intent(context, BrowserActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (url != null) i.data = Uri.parse(url)
            runCatching { context.startActivity(i) }.onFailure { Log.w("KilnBrowser", "couldn't show the browser", it) }
        }
    }
}
