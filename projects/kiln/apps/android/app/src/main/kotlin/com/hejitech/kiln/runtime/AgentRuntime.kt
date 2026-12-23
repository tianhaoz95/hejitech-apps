package com.hejitech.kiln.runtime

import android.content.Context
import android.util.Log
import com.hejitech.kiln.broker.Approvals
import com.hejitech.kiln.broker.Choice
import com.hejitech.kiln.core.acp.AcpClient
import com.hejitech.kiln.core.acp.AcpUpdate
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
    private val _model = MutableStateFlow<String?>(null)
    val model: StateFlow<String?> = _model.asStateFlow()
    private val _openPlugin = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val openPluginRequests: SharedFlow<String> = _openPlugin.asSharedFlow()

    private var process: Process? = null
    private var acp: AcpClient? = null
    @Volatile private var sessionId: String? = null
    private val lifecycle = Mutex()
    private var promptJob: Job? = null

    override fun currentSessionId(): String = sessionId ?: "none"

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
            _timeline.value = loadConversation(sid) ?: Timeline()
            _status.value = RuntimeStatus.Ready
            return
        }
        try {
            install()
            _status.value = RuntimeStatus.Starting
            prepareWorkspace()
            val p = spawn(model)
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
        _model.value = s.modelLabel
        _timeline.value = loadConversation(s.sessionId) ?: Timeline()
    }

    private fun newPhoneSession() = "$PHONE_SESSION${System.currentTimeMillis()}".also { settings.lastSessionId = it }

    private fun stopLocked() {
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

    fun prompt(text: String) {
        val sid = sessionId ?: return
        _timeline.update { it.withUser(text) }
        save()
        _status.value = RuntimeStatus.Working
        val phoneUp = phone.status.value.let { it == PhoneModelStatus.Ready || it == PhoneModelStatus.Warming }
        val lane = Router.lane(text, phoneModel = phoneUp, mainModel = acp != null, connectors = connectorNames())
        promptJob = scope.launch {
            try {
                if (lane == Lane.Phone) {
                    val t0 = System.currentTimeMillis()
                    when (val r = quick.run(text, ::onUpdate)) {
                        is QuickLane.Outcome.Done -> {
                            quickNotes += "\"$text\" → ${r.summary}"
                            _timeline.update { it.withNotice("on this phone · ${PhoneModel.LABEL} · ${"%.1f".format((System.currentTimeMillis() - t0) / 1000f)} s") }
                            return@launch
                        }
                        is QuickLane.Outcome.HandOff -> if (acp != null) _timeline.update { it.withNotice("→ main model" + r.reason.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()) }
                        is QuickLane.Outcome.Failed -> _timeline.update { it.withNotice(r.message, error = acp == null) }
                    }
                }
                val client = acp
                if (client == null) {
                    _timeline.update { it.withNotice("That needs the main model, which can build plugins: add a DeepSeek API key or a local endpoint in Settings.") }
                    return@launch
                }
                val notes = quickNotes.toList().also { quickNotes.clear() }
                val sent = if (notes.isEmpty()) text else
                    "(Since your last turn, Origami's on-phone model handled: ${notes.joinToString("; ")})\n\n$text"
                val stop = client.prompt(sid, sent)
                if (stop == "max_tokens") _timeline.update { it.withNotice("Stopped: the reply hit the model's length limit.") }
                if (stop == "refusal") _timeline.update { it.withNotice("The model declined to answer.") }
            } catch (t: Throwable) {
                _timeline.update { it.withNotice(t.message ?: "the request failed", error = true) }
            } finally {
                if (_status.value == RuntimeStatus.Working) _status.value = RuntimeStatus.Ready
                save()
            }
        }
    }

    fun cancel() {
        val sid = sessionId ?: return
        if (acp == null) { promptJob?.cancel(); return }
        scope.launch { runCatching { acp?.cancel(sid) } }
    }

    fun newConversation() {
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
        _timeline.update { it.apply(u) }
        if (u is AcpUpdate.ToolCallUpdate && u.status == "completed") save()
    }

    private suspend fun onPermission(req: PermissionRequest): String? {
        val choices = req.options.map { o ->
            Choice(o.id, o.name.ifBlank { o.kind.replace('_', ' ') }, primary = o.kind == "allow_once", destructive = o.kind.startsWith("reject"))
        }
        val details = listOfNotNull(req.input?.toString()?.take(400))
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
        web.destroy()
        PluginTestResult(report.errors.toList(), report.actions.toList(), report.logs.toList())
    }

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

    private fun spawn(model: ModelSettings): Process {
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
        env["HOME"] = File(files, "home").apply { mkdirs() }.absolutePath
        env["DSH_HOME"] = dshHome.absolutePath
        env["TMPDIR"] = context.cacheDir.absolutePath
        env["NODE_ENV"] = "production"
        env.putAll(model.env())
        pb.redirectError(ProcessBuilder.Redirect.appendTo(logFile))
        return pb.start()
    }

    fun tail(lines: Int = 30): String = runCatching { logFile.readLines().takeLast(lines).joinToString("\n") }.getOrDefault("")

    private companion object { const val TAG = "KilnRuntime" }
}

private const val SYSTEM_NODE = "/system/bin/kiln-node"
/** Conversations held only by Kiln (no dsh session): the phone's model alone. */
private const val PHONE_SESSION = "phone-"
