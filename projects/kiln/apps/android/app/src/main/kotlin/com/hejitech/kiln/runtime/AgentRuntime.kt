package com.hejitech.kiln.runtime

import android.content.Context
import android.util.Log
import com.hejitech.kiln.broker.Approvals
import com.hejitech.kiln.broker.Choice
import com.hejitech.kiln.core.acp.AcpClient
import com.hejitech.kiln.core.acp.AcpCommand
import com.hejitech.kiln.core.acp.AcpImage
import com.hejitech.kiln.core.acp.AcpUpdate
import com.hejitech.kiln.core.acp.ConfigOption
import com.hejitech.kiln.core.acp.HttpMcpServer
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.acp.PermissionRequest
import com.hejitech.kiln.core.mcp.McpTool
import com.hejitech.kiln.core.route.Lane
import com.hejitech.kiln.core.route.Router
import com.hejitech.kiln.core.timeline.Timeline
import com.hejitech.kiln.mcp.AgentHost
import com.hejitech.kiln.mcp.McpHttpServer
import com.hejitech.kiln.mcp.PluginTestResult
import com.hejitech.kiln.surface.SurfaceTarget
import com.hejitech.kiln.surface.Surfaces
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.zip.ZipInputStream

sealed interface RuntimeStatus {
    data object Stopped : RuntimeStatus
    data class Installing(val done: Int, val total: Int) : RuntimeStatus
    data object Starting : RuntimeStatus
    /** No model configured yet: the person must add a DeepSeek key or a local endpoint. */
    data object NeedsModel : RuntimeStatus
    data object Ready : RuntimeStatus
    data object Working : RuntimeStatus
    data class Failed(val message: String, val log: String) : RuntimeStatus
}

/**
 * The agent runtime: DeepSeek Harness running in a node process on the phone, driven over ACP.
 *
 * - **Install**: unpacks `assets/runtime.zip` (dsh for android-arm64, Kiln's preload and profile)
 *   into `files/runtime/` whenever its version changes. `libnode.so` (Termux's Node 24 build) and
 *   its libraries are extracted by Android itself into the app's native library folder, the only
 *   place an app may execute code from.
 * - **Run**: `libnode.so … dsh/lib/bin.js --profile kiln` with the workspace as its cwd; stdout
 *   is ACP, stderr goes to `files/logs/runtime.log`.
 * - **Tools**: each session mounts Kiln's MCP server (`kiln`: the phone, plugins, `present`).
 * - **Conversation**: the [timeline] is Kiln's own record (ACP resume doesn't replay history),
 *   saved per session in `files/conversations/`.
 */
/** One saved conversation, as History lists it. */
data class ConversationInfo(val id: String, val title: String, val updated: Long, val onPhoneOnly: Boolean, val preview: String? = null)

class AgentRuntime(
    private val context: Context,
    private val settings: SettingsStore,
    private val approvals: Approvals,
    private val mcp: () -> McpHttpServer,
    private val surfaces: () -> Surfaces,
    /** The model bundled on the phone and the tools its quick lane may use (Kiln's MCP tools). */
    val phone: PhoneModel,
    quickTools: () -> List<McpTool>,
    /** The person's connectors that answered just now (remote MCP servers, decision #31). */
    private val connectors: suspend () -> List<HttpMcpServer> = { emptyList() },
    /** Their names, so a request that names one goes to the main agent (the quick lane can't use them). */
    private val connectorNames: () -> Collection<String> = { emptyList() },
) : AgentHost {
    private val quick = QuickLane(phone, quickTools)

    /** Reads the quick lane's prompt back into the on-phone model's cache (the lock screen's composer evicts it). */
    suspend fun warmQuickLane() = quick.warm()
    /** What the quick lane did since the main agent's last turn; told to it on that turn. */
    private val quickNotes = mutableListOf<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val files = context.filesDir
    val runtimeDir = File(files, "runtime")
    val workspace = File(files, "workspace")
    private val dshHome = File(files, "dsh-home")
    private val logFile = File(files, "logs/runtime.log")
    private val convDir = File(files, "conversations")

    private val _status = MutableStateFlow<RuntimeStatus>(RuntimeStatus.Stopped)
    val status: StateFlow<RuntimeStatus> = _status.asStateFlow()
    private val _timeline = MutableStateFlow(Timeline())
    val timeline: StateFlow<Timeline> = _timeline.asStateFlow()
    private val _live = MutableStateFlow<com.hejitech.kiln.core.acp.LiveReply?>(null)
    /** The reply being written (decision #60): drawn after the timeline until the real message lands. */
    val live: StateFlow<com.hejitech.kiln.core.acp.LiveReply?> = _live.asStateFlow()
    private val _model = MutableStateFlow<String?>(null)
    val model: StateFlow<String?> = _model.asStateFlow()
    private val _options = MutableStateFlow<List<ConfigOption>>(emptyList())
    /** The conversation's model and reasoning effort, as dsh offers them (decision #35); empty without dsh. */
    val options: StateFlow<List<ConfigOption>> = _options.asStateFlow()
    private val _commands = MutableStateFlow<List<AcpCommand>>(emptyList())
    /** The slash commands this conversation runs (dsh's, through Kiln's dsh-acp patch, decision #36). */
    val commands: StateFlow<List<AcpCommand>> = _commands.asStateFlow()
    private val _seesImages = MutableStateFlow(false)
    /** The main model takes photos (dsh said so in `initialize`): the conversation offers to attach them. */
    val seesImages: StateFlow<Boolean> = _seesImages.asStateFlow()
    private val _openPlugin = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val openPluginRequests: SharedFlow<String> = _openPlugin.asSharedFlow()

    private var process: Process? = null
    /** The local server's models and whether each sees images (photo button follows the chosen one). */
    @Volatile private var localModels: Map<String, Boolean> = emptyMap()
    @Volatile private var initialSeesImages = false
    private var acp: AcpClient? = null
    @Volatile private var sessionId: String? = null
    private val lifecycle = Mutex()
    private var promptJob: Job? = null

    override fun currentSessionId(): String = sessionId ?: "none"

    /** Earlier conversations (History): Origami's saved timelines, newest first (decision #51). */
    private val _conversations = MutableStateFlow<List<ConversationInfo>>(emptyList())
    val conversations: StateFlow<List<ConversationInfo>> = _conversations.asStateFlow()

    fun start() {
        scope.launch { lifecycle.withLock { startLocked() } }
    }

    /** Stops and starts the runtime (after a settings change); [fresh] opens a new conversation. */
    fun restart(fresh: Boolean = false): Job {
        return scope.launch {
            lifecycle.withLock {
                stopLocked()
                if (fresh) settings.lastSessionId = null
                startLocked()
            }
        }
    }

    private suspend fun startLocked() {
        if (process?.isAlive == true) return
        val model = settings.load()
        if (model.phoneModel) phone.start(warm = quick::warm) else phone.stop()
        if (!model.ready) { _status.value = RuntimeStatus.NeedsModel; return }
        if (!model.mainReady) {
            // Only the phone's model: no dsh, the quick lane answers everything it can.
            val sid = settings.lastSessionId?.takeIf { it.startsWith(PHONE_SESSION) } ?: newPhoneSession()
            sessionId = sid
            _model.value = "${PhoneModel.LABEL} · on this phone"
            _options.value = emptyList()
            _timeline.value = loadConversation(sid) ?: Timeline()
            _status.value = RuntimeStatus.Ready
            return
        }
        try {
            install()
            _status.value = RuntimeStatus.Starting
            prepareWorkspace()
            val vision = model.provider == "kiln-local" && withContext(Dispatchers.IO) { Vision.local(model.localUrl, model.localModel) }
            // Every local model, so the conversation can switch between them without a restart.
            localModels = if (model.provider == "kiln-local" || model.localUrl.isNotBlank())
                withContext(Dispatchers.IO) { Vision.localModels(model.localUrl) }.toMap() else emptyMap()
            val p = spawn(model, vision, localModels)
            process = p
            val client = AcpClient(
                p.inputStream, p.outputStream, scope,
                onUpdate = { sid, u -> if (sid == sessionId) onUpdate(u) },
                onPermission = ::onPermission,
                onClosed = { err -> scope.launch { onProcessGone(p, err) } },
            )
            acp = client
            client.start()
            client.initialize()
            initialSeesImages = client.imagePrompts
            _seesImages.value = client.imagePrompts
            openSession(client, resume = settings.lastSessionId)
            _status.value = RuntimeStatus.Ready
        } catch (t: Throwable) {
            Log.e(TAG, "start failed", t)
            _status.value = RuntimeStatus.Failed(t.message ?: t.toString(), tail())
            stopLocked()
        }
    }

    private suspend fun openSession(client: AcpClient, resume: String?) {
        val servers = listOf(HttpMcpServer("kiln", mcp().url, mapOf("Authorization" to "Bearer ${mcp().token}"))) +
            runCatching { connectors() }.onFailure { Log.w(TAG, "connectors", it) }.getOrDefault(emptyList())
        val s = resume?.let { id -> runCatching { client.resumeSession(id, workspace.absolutePath, servers) }.getOrNull() }
            ?: client.newSession(workspace.absolutePath, servers)
        sessionId = s.sessionId
        settings.lastSessionId = s.sessionId
        setOptions(s.options)
        _commands.value = client.commands[s.sessionId].orEmpty()
        _timeline.value = loadConversation(s.sessionId) ?: Timeline()
    }

    private fun newPhoneSession() = "$PHONE_SESSION${System.currentTimeMillis()}".also { settings.lastSessionId = it }

    private fun stopLocked() {
        _seesImages.value = false
        _options.value = emptyList()
        _commands.value = emptyList()
        acp?.close(); acp = null
        process?.destroy(); process = null
        if (_status.value !is RuntimeStatus.Failed && _status.value !is RuntimeStatus.NeedsModel) _status.value = RuntimeStatus.Stopped
    }

    private fun onProcessGone(p: Process, err: Throwable?) {
        if (process !== p) return
        process = null; acp = null
        val code = runCatching { p.exitValue() }.getOrNull()
        _status.value = RuntimeStatus.Failed("The agent runtime stopped (exit ${code ?: "?"}${err?.let { ": ${it.message}" } ?: ""})", tail())
    }

    // --- conversation ---

    /** A line in the conversation from Origami itself (not the agent). */
    fun notice(text: String, error: Boolean = false) { _timeline.update { it.withNotice(text, error = error) } }

    /** Sends [text] and any [photos] (JPEGs from [Photos.prepare]); photos always go to the main model. */
    fun prompt(text: String, photos: List<File> = emptyList(), attached: List<Attachment> = emptyList()) {
        val sid = sessionId ?: return
        val docs = attached.filter { it !is Attachment.Photo }
        val afterBuild = _timeline.value.lastTurnBuilt()
        _timeline.update { it.withUser(text, photos.map { it.absolutePath }, docs.map { it.label }) }
        save()
        _status.value = RuntimeStatus.Working
        if (settings.load().phoneModel && phone.status.value == PhoneModelStatus.Missing) phone.firstUse()?.let { notice(it) }
        val phoneUp = phone.status.value.let { it == PhoneModelStatus.Ready || it == PhoneModelStatus.Warming }
        val lane = if (photos.isNotEmpty() || docs.isNotEmpty() || isCommand(text)) Lane.Main
            else Router.lane(text, phoneModel = phoneUp, mainModel = acp != null, connectors = connectorNames(), plugins = pluginNames(), afterBuild = afterBuild)
        promptJob = scope.launch {
            try {
                if (lane == Lane.Phone) {
                    val t0 = System.currentTimeMillis()
                    when (val r = quick.run(text, ::onUpdate, pluginTitles())) {
                        is QuickLane.Outcome.Done -> {
                            quickNotes += "\"$text\" → ${r.summary}"
                            _timeline.update { it.withNotice(if (r.byModel) "on this phone · ${PhoneModel.LABEL} · ${"%.1f".format((System.currentTimeMillis() - t0) / 1000f)} s" else "on this phone") }
                            return@launch
                        }
                        is QuickLane.Outcome.HandOff -> if (acp != null) _timeline.update { it.withNotice("→ main model" + r.reason.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()) }
                        is QuickLane.Outcome.Failed -> _timeline.update { it.withNotice(r.message, error = acp == null) }
                    }
                }
                val client = acp
                if (client == null) {
                    // On the image's first use the quick lane's model may still be on its way (#150).
                    val waiting = phone.status.value == PhoneModelStatus.Missing && phone.download.running
                    _timeline.update { it.withNotice(if (waiting) "Ask again once the on-phone model is downloaded, or add a main model (a DeepSeek API key or a local endpoint) in Settings." else "That needs the main model, which can build plugins: add a DeepSeek API key or a local endpoint in Settings.") }
                    return@launch
                }
                // A command must stay the first thing in the prompt: the quick lane's notes wait for the next turn.
                val command = isCommand(text)
                val notes = if (command) emptyList() else quickNotes.toList().also { quickNotes.clear() }
                val withFiles = listOf(text, Attachments.note(docs)).filter { it.isNotBlank() }.joinToString("\n\n")
                val sent = if (notes.isEmpty()) withFiles else
                    "(Since your last turn, Origami's on-phone model handled: ${notes.joinToString("; ")})\n\n$withFiles"
                val images = withContext(Dispatchers.IO) { photos.map { AcpImage("image/jpeg", Photos.base64(it)) } }
                val from = _timeline.value.items.size
                var stop = client.prompt(sid, sent, images)
                // A local model can plan the next step in its thinking and stop there, at the start
                // or after a tool call (decisions #58, #64). Ask it to go on, at most twice per
                // request, then say so rather than sit at "ready".
                var nudges = 0
                var since = from
                while (stop == "end_turn" && !command && _timeline.value.endedInThought(since)) {
                    if (nudges == 2) {
                        _timeline.update { it.withNotice("The model stopped without answering. Try again, or pick another model.", error = true) }
                        break
                    }
                    nudges++
                    _timeline.update { it.withNotice("The model stopped after thinking; asking it to go on.") }
                    since = _timeline.value.items.size
                    stop = client.prompt(sid, NUDGE, emptyList())
                }
                if (stop == "max_tokens") _timeline.update { it.withNotice("Stopped: the reply hit the model's length limit.") }
                if (stop == "refusal") _timeline.update { it.withNotice("The model declined to answer.") }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                _timeline.update { it.withNotice(com.hejitech.kiln.core.acp.TurnError.explain(t.message, _model.value, modelPlace()), error = true) }
            } finally {
                if (_status.value == RuntimeStatus.Working) _status.value = RuntimeStatus.Ready
                _live.value = null
                save()
            }
        }
    }

    /** `/name …` where dsh runs `name`: always the main agent (the quick lane knows no commands). */
    private fun isCommand(text: String): Boolean {
        val name = Regex("^/([a-z][a-z0-9_-]*)(?=\\s|$)").find(text)?.groupValues?.get(1) ?: return false
        return _commands.value.any { it.name == name }
    }

    fun cancel() {
        val sid = sessionId ?: return
        if (acp == null) { promptJob?.cancel(); return }
        scope.launch { runCatching { acp?.cancel(sid) } }
    }

    /** Reopens a saved conversation: the agent resumes its dsh session, Origami its own record. */
    fun openConversation(id: String) {
        if (id == sessionId) return
        scope.launch {
            lifecycle.withLock {
                quick.reset(); quickNotes.clear()
                val client = acp
                if (id.startsWith(PHONE_SESSION) || client == null) {
                    // On-phone-model conversations have no dsh session: the record comes back, and
                    // the main agent (if there is one) starts a new session under it.
                    if (client != null) sessionId?.let { client.closeSession(it) }
                    sessionId = id; settings.lastSessionId = id
                    _timeline.value = loadConversation(id) ?: Timeline()
                    if (client != null) {
                        _timeline.update { it.withNotice("This conversation was with the on-phone model only; the main agent starts fresh from here.") }
                        val t = _timeline.value
                        openSession(client, resume = null)
                        _timeline.value = t
                        File(convDir, "$id.json").delete()
                        save()
                    }
                    refreshConversations()
                    return@withLock
                }
                sessionId?.let { client.closeSession(it) }
                openSession(client, resume = id)
                if (sessionId != id) _timeline.update { it.withNotice("That conversation couldn't be reopened with the agent, so this is a new one.") }
                refreshConversations()
            }
        }
    }

    fun deleteConversation(id: String) {
        if (id == sessionId) return
        File(convDir, "$id.json").delete()
        refreshConversations()
    }

    fun refreshConversations() {
        scope.launch(Dispatchers.IO) {
            _conversations.value = (convDir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
                .sortedByDescending { it.lastModified() }
                .mapNotNull { f ->
                    val id = f.name.removeSuffix(".json")
                    val t = loadConversation(id) ?: return@mapNotNull null
                    if (t.items.none { it is com.hejitech.kiln.core.timeline.Item.User }) return@mapNotNull null
                    ConversationInfo(id, t.title(), f.lastModified(), id.startsWith(PHONE_SESSION), t.preview())
                }
        }
    }

    /** "About you" (Settings): the person's own instructions, dsh's user-global AGENTS.md in its home. */
    private val aboutYouFile get() = File(dshHome, "AGENTS.md")
    fun aboutYou(): String = runCatching { aboutYouFile.readText() }.getOrDefault("")
    fun setAboutYou(text: String) {
        runCatching { if (text.isBlank()) aboutYouFile.delete() else { dshHome.mkdirs(); aboutYouFile.writeText(text.trim() + "\n") } }
    }

    /** Where dsh looks for skills on the phone (Settings → Skills lists and removes them). */
    fun skillRoots(): List<File> = listOf(File(dshHome, "skills"), File(workspace, ".dsh/skills"), File(workspace, ".agents/skills"))

    fun newConversation(): kotlinx.coroutines.Job =
        scope.launch {
            lifecycle.withLock {
                quick.reset(); quickNotes.clear()
                val client = acp
                if (client == null) {
                    if (sessionId?.startsWith(PHONE_SESSION) == true) { sessionId = newPhoneSession(); _timeline.value = Timeline() }
                    return@withLock
                }
                sessionId?.let { client.closeSession(it) }
                settings.lastSessionId = null
                openSession(client, resume = null)
            }
        }

    /**
     * Changes this conversation's model or reasoning effort ([configId] `model` | `reasoning_effort`)
     * through dsh: it applies from the next model step, is kept with the session, and needs no restart.
     */
    fun setOption(configId: String, value: String) {
        val sid = sessionId ?: return
        val client = acp ?: return
        scope.launch {
            try {
                val before = _options.value.firstOrNull { it.id == configId }
                setOptions(client.setConfigOption(sid, configId, value))
                val after = _options.value.firstOrNull { it.id == configId }
                if (after != null && after.current != before?.current) {
                    _timeline.update { it.withNotice("${after.name.lowercase()} → ${after.currentName ?: after.current}") }
                    save()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "set $configId", t)
                _timeline.update { it.withNotice("Couldn't change the ${configId.replace('_', ' ')}: ${t.message}", error = true) }
            }
        }
    }

    private fun setOptions(options: List<ConfigOption>) {
        _options.value = options
        _model.value = com.hejitech.kiln.core.acp.AcpClient.modelLabel(options)
        // The photo button follows the chosen model: dsh's `promptCapabilities.image` is only read
        // once, at initialize, for the model the runtime started with.
        val current = options.firstOrNull { it.id == "model" }?.current ?: return
        val route = runCatching { KilnJson.parseToJsonElement(current).jsonArray.map { it.jsonPrimitive.content } }.getOrNull() ?: return
        _seesImages.value = if (route.firstOrNull() == "kiln-local") localModels[route.last()] ?: initialSeesImages else false
    }

    /** Runs [block] once the runtime is ready (used by debug launch extras). */
    fun whenReady(after: Job? = null, block: () -> Unit) {
        scope.launch {
            kotlinx.coroutines.withTimeoutOrNull(180_000) {
                after?.join()
                status.first { it == RuntimeStatus.Ready }
            } ?: return@launch
            block()
        }
    }

    /** A plugin's kiln.agent(text): shown in the conversation as coming from the plugin. */
    fun requestFromPlugin(pluginName: String, text: String) = prompt("[$pluginName] $text")

    private fun onUpdate(u: AcpUpdate) {
        if (u is AcpUpdate.ConfigOptions) { setOptions(u.options); return }
        if (u is AcpUpdate.Commands) { _commands.value = u.commands; return }
        if (u is AcpUpdate.Live) { _live.value = u.live; return }
        _timeline.update { it.apply(u) }
        if (u is AcpUpdate.ToolCallUpdate && u.status == "completed") save()
    }

    private suspend fun onPermission(req: PermissionRequest): String? {
        val choices = req.options.map { o ->
            Choice(o.id, o.name.ifBlank { o.kind.replace('_', ' ') }, primary = o.kind == "allow_once", destructive = o.kind.startsWith("reject"))
        }
        // A question's detail (the plan /plan asks to approve, decision #36) is shown as text, at length.
        val detail = ((req.input as? JsonObject)?.get("detail") as? JsonPrimitive)?.content
        val details = listOfNotNull(detail?.take(4000) ?: req.input?.toString()?.take(400))
        return approvals.ask("Origami agent", req.title, details, choices)
    }

    override fun showSurface(title: String, url: String, pluginId: String?) {
        _timeline.update { it.withSurface(title, url, pluginId) }
        save()
    }

    override fun openPlugin(id: String) { _openPlugin.tryEmit(id) }

    override fun showOnHome(id: String, shown: Boolean) {
        val home = com.hejitech.kiln.Kiln.get(context).home
        home.setShown(id, shown)
        if (shown) home.opened(id)
    }

    override suspend fun testPlugin(id: String, version: Int): PluginTestResult = withContext(Dispatchers.Main) {
        val store = com.hejitech.kiln.Kiln.get(context).store
        val entry = store.state(id)?.versions?.firstOrNull { it.version == version }?.manifest?.entry ?: "index.html"
        val report = Surfaces.Report()
        val web = surfaces().create(SurfaceTarget.Plugin(id, version, entry, testMode = true), report = report)
        web.layout(0, 0, 1080, 2200)
        delay(2500)
        web.evaluateJavascript(
            "(async () => { if (typeof window.kilnSelfTest === 'function') { try { await window.kilnSelfTest(); KilnNative.log('info', 'kilnSelfTest passed') } " +
                "catch (e) { KilnNative.log('error', 'kilnSelfTest failed: ' + (e && e.message || e)) } } })()",
            null,
        )
        delay(2000)
        web.evaluateJavascript(SCREEN_CHECK, null)
        delay(5000)
        web.destroy()
        PluginTestResult(report.errors.toList(), report.actions.toList(), report.logs.toList())
    }

    /** Every installed plugin's name and id, for the router (decision #62). */
    /** Where the main model runs, for error messages: "DeepSeek", or the local server's host:port. */
    private fun modelPlace(): String? = runCatching {
        val m = settings.load()
        if (m.provider == "kiln-local") java.net.URI(m.localUrl).let { u -> u.host + if (u.port > 0) ":${u.port}" else "" }
        else if (m.provider.startsWith("deepseek")) "DeepSeek" else null
    }.getOrNull()

    private fun pluginTitles(): Map<String, String> = runCatching {
        com.hejitech.kiln.Kiln.get(context).store.list().associate { it.id to (it.currentVersion?.manifest?.name ?: it.id) }
    }.getOrDefault(emptyMap())

    private fun pluginNames(): List<String> = runCatching {
        com.hejitech.kiln.Kiln.get(context).store.list().flatMap { listOfNotNull(it.id, it.currentVersion?.manifest?.name) }
    }.getOrDefault(emptyList())

    // --- persistence ---

    private fun save() {
        val sid = sessionId ?: return
        val t = _timeline.value
        scope.launch(Dispatchers.IO) {
            runCatching {
                convDir.mkdirs()
                val tmp = File(convDir, "$sid.json.tmp")
                tmp.writeText(KilnJson.encodeToString(Timeline.serializer(), t))
                tmp.renameTo(File(convDir, "$sid.json"))
            }
        }
    }

    private fun loadConversation(sid: String): Timeline? = runCatching {
        KilnJson.decodeFromString(Timeline.serializer(), File(convDir, "$sid.json").readText())
    }.getOrNull()

    // --- install and spawn ---

    private suspend fun install() = withContext(Dispatchers.IO) {
        val want = context.assets.open("runtime.version").bufferedReader().readText().trim()
        val have = File(runtimeDir, "runtime.version").takeIf { it.exists() }?.readText()?.trim()
        if (want == have) return@withContext
        runtimeDir.deleteRecursively()
        val staging = File(files, "runtime.staging").apply { deleteRecursively(); mkdirs() }
        // Count entries first so the shell can show progress.
        val total = ZipInputStream(context.assets.open("runtime.zip")).use { z -> generateSequence { z.nextEntry }.count() }
        var done = 0
        ZipInputStream(context.assets.open("runtime.zip").buffered(1 shl 16)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val out = File(staging, e.name)
                if (!out.canonicalPath.startsWith(staging.canonicalPath + File.separator)) error("bad zip entry ${e.name}")
                if (e.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { z.copyTo(it, 1 shl 16) }
                }
                if (++done % 250 == 0) _status.value = RuntimeStatus.Installing(done, total)
            }
        }
        if (!staging.renameTo(runtimeDir)) error("could not move the runtime into place")
    }

    private fun prepareWorkspace() {
        workspace.mkdirs()
        File(workspace, "plugins").mkdirs()
        File(workspace, "AGENTS.md").writeText(context.assets.open("agents.md").bufferedReader().readText())
        val profile = File(dshHome, "profiles/kiln").apply { mkdirs() }
        for (name in listOf("package.json", "cordis.patch.yml")) {
            File(runtimeDir, "home/profiles/kiln/$name").copyTo(File(profile, name), overwrite = true)
        }
        logFile.parentFile?.mkdirs()
        if (logFile.length() > 2_000_000) logFile.renameTo(File(logFile.parentFile, "runtime.log.1"))
    }

    private fun spawn(model: ModelSettings, vision: Boolean, locals: Map<String, Boolean>): Process {
        val libDir = context.applicationInfo.nativeLibraryDir
        // As the system (phase 2, aosp/) node is an executable system binary; as an app it ships
        // in the APK's native libraries. Either way its libraries are in libDir.
        val node = File(SYSTEM_NODE).takeIf { it.canExecute() } ?: File(libDir, "libnode.so")
        if (!node.exists()) error("libnode.so is missing from the app (build the runtime first)")
        val cmd = listOf(
            node.absolutePath,
            "--use-bundled-ca",           // Termux's Node looks for CA certificates in Termux's prefix
            "--expose-internals",         // stands in for dsh's require-builtin addon (runtime/shims)
            "--max-old-space-size=1024",
            "--import", File(runtimeDir, "kiln-preload.mjs").toURI().toString(),
            File(runtimeDir, "node_modules/@deepseek-ai/dsh/lib/bin.js").absolutePath,
            "--profile", "kiln",
        )
        val pb = ProcessBuilder(cmd).directory(workspace)
        val env = pb.environment()
        env["LD_LIBRARY_PATH"] = libDir
        // dsh's grep and glob run ripgrep (decision #63): /system/bin/kiln-rg on the image, else the APK's.
        (File(SYSTEM_RG).takeIf { it.canExecute() } ?: File(libDir, "librg.so").takeIf { it.exists() })?.let { env["KILN_RG"] = it.absolutePath }
        env["HOME"] = File(files, "home").apply { mkdirs() }.absolutePath
        env["DSH_HOME"] = dshHome.absolutePath
        env["TMPDIR"] = context.cacheDir.absolutePath
        env["NODE_ENV"] = "production"
        env.putAll(model.env())
        env["KILN_LOCAL_VISION"] = if (vision) "1" else "0"
        env["KILN_LOCAL_MODELS"] = KilnJson.encodeToString(
            kotlinx.serialization.json.JsonArray.serializer(),
            kotlinx.serialization.json.JsonArray(locals.map { (id, sees) ->
                JsonObject(mapOf("id" to JsonPrimitive(id), "vision" to JsonPrimitive(sees)))
            }),
        )
        pb.redirectError(ProcessBuilder.Redirect.appendTo(logFile))
        return pb.start()
    }

    fun tail(lines: Int = 30): String = runCatching { logFile.readLines().takeLast(lines).joinToString("\n") }.getOrDefault("")

    private companion object {
        const val TAG = "KilnRuntime"
        /** Sent, unseen, when a turn ended with only a thought (#58). */
        const val NUDGE = "(Origami: your last turn ended after thinking, with no reply and no tool call. " +
            "Carry out your plan now with your tools, or answer in words. If a call would be long, " +
            "write each file with the write tool first, then call plugin_install with only the id.)"
    }
}

private const val SYSTEM_NODE = "/system/bin/kiln-node"
private const val SYSTEM_RG = "/system/bin/kiln-rg"
/** Conversations held only by Kiln (no dsh session): the phone's model alone. */
private const val PHONE_SESSION = "phone-"

/**
 * The install test's screen check (decision #61): what a broken plugin shows the person. The page
 * as loaded, then after tapping each of its first controls once (not ones that delete or reset),
 * must not read NaN, undefined, [object Object] or Invalid Date. Each finding fails the install
 * with the words around it, so the agent can find the bug.
 */
private val SCREEN_CHECK = """
    (async () => {
      const BAD = /(^|[^A-Za-z])(NaN|undefined|\[object Object\]|Invalid Date)(?![A-Za-z])/;
      const seen = new Set();
      const look = (when) => {
        const t = (document.body && document.body.innerText || '').replace(/\s+/g, ' ');
        const m = BAD.exec(t); if (!m) return true;
        const at = m.index + m[1].length, near = t.slice(Math.max(0, at - 40), at + m[2].length + 40).trim();
        const key = when + m[2]; if (seen.has(key)) return false; seen.add(key);
        KilnNative.log('error', 'the page shows "' + m[2] + '" ' + when + ': "…' + near + '…"');
        return false;
      };
      // A checkbox's own value is "on": name it by its label, or the text of the row it sits in.
      const name = (el) => ((el.getAttribute('aria-label') || (el.tagName === 'INPUT'
          ? ((el.closest('label') || {}).innerText || (el.parentElement || {}).innerText || el.type)
          : (el.innerText || el.value || el.tagName))) + '').replace(/\s+/g, ' ').trim().slice(0, 40);
      if (!look('when it opens')) return;
      const risky = /delete|remove|reset|clear|erase|forget|sign out|log out/i;
      const controls = [...document.querySelectorAll('button, input[type=checkbox], input[type=radio], [role=button], [role=switch], [role=checkbox]')]
        .filter(el => !el.disabled && !risky.test(name(el))).slice(0, 8);
      for (const el of controls) {
        const label = name(el);
        try { el.click(); } catch (e) { KilnNative.log('error', 'tapping "' + label + '" threw: ' + (e && e.message || e)); continue; }
        await new Promise(r => setTimeout(r, 400));
        if (!look('after tapping "' + label + '"')) return;
      }
    })()
""".trimIndent()
