package com.hejitech.kiln.runtime

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL

sealed interface PhoneModelStatus {
    data object Off : PhoneModelStatus
    data object Missing : PhoneModelStatus
    /** The server is up and reading the quick lane's prompt and tools into its cache. */
    data object Warming : PhoneModelStatus
    data object Starting : PhoneModelStatus
    data object Ready : PhoneModelStatus
    data class Failed(val message: String) : PhoneModelStatus
}

/**
 * The model bundled with Kiln (LFM3 Omni 2B, runtime/phone-model.lock), served on the phone by
 * llama.cpp's server: `libllama-server.so --model libkilnmodel.so --jinja` on 127.0.0.1, an
 * OpenAI-compatible endpoint. Both ship as native libraries, so Android extracts them at install
 * and the server runs and opens the model in place. As the system (phase 2) the server is the
 * executable `/system/bin/kiln-llama-server`.
 *
 * It answers [QuickLane] requests: phone actions in a second or two, no network. One slot, a
 * small context (the quick lane's prompt is ~2K tokens), and the prompt cache keeps the system
 * prompt and tools read after the warm-up.
 */
class PhoneModel(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val logFile = File(context.filesDir, "logs/phone-model.log")
    private var process: Process? = null
    private var watcher: Job? = null

    private val _status = MutableStateFlow<PhoneModelStatus>(PhoneModelStatus.Off)
    val status: StateFlow<PhoneModelStatus> = _status.asStateFlow()

    @Volatile var baseUrl: String = ""
        private set

    val libDir: String get() = context.applicationInfo.nativeLibraryDir
    val modelFile get() = ModelFiles.file(context, MODEL)
    val bundled get() = modelFile.exists() && serverBinary() != null

    /** The model, downloaded the first time it's needed where this build doesn't carry it (#150). */
    val download = ModelDownload(context) { start(lastWarm) }
    /** True when the server is here but the model isn't, and this edition fetches it itself. */
    val downloadable get() = com.hejitech.kiln.EditionModels.DOWNLOADS && !modelFile.exists() && serverBinary() != null
    @Volatile private var lastWarm: suspend () -> Unit = {}

    /**
     * A request is about to be routed and the model is missing: start the download on an uncounted
     * network, or say how to start it. Returns a line for the conversation, once per process.
     */
    fun firstUse(): String? {
        if (!downloadable || download.running || askedOnce) return null
        askedOnce = true
        return if (download.unmetered()) {
            download.start()
            "Downloading Origami's on-phone model (${com.hejitech.kiln.core.models.PhoneModelSource.sizeLabel()}, once). Quick requests run on the phone, offline, when it's done."
        } else "Origami's on-phone model isn't downloaded yet (${com.hejitech.kiln.core.models.PhoneModelSource.sizeLabel()}). It starts by itself on Wi-Fi, or now from Settings → Quick actions."
    }
    @Volatile private var askedOnce = false

    private fun serverBinary(): File? =
        File(SYSTEM_SERVER).takeIf { it.canExecute() } ?: File(libDir, "libllama-server.so").takeIf { it.exists() }

    /** Starts the server if it isn't running; [warm] runs once it answers (the quick lane's warm-up). */
    fun start(warm: suspend () -> Unit = {}) {
        lastWarm = warm
        scope.launch {
            lock.withLock {
                if (process?.isAlive == true) return@withLock
                val bin = serverBinary()
                if (bin == null || !modelFile.exists()) { _status.value = PhoneModelStatus.Missing; return@withLock }
                _status.value = PhoneModelStatus.Starting
                val port = ServerSocket(0).use { it.localPort }
                baseUrl = "http://127.0.0.1:$port"
                logFile.parentFile?.mkdirs()
                if (logFile.length() > 1_000_000) logFile.delete()
                val cores = Runtime.getRuntime().availableProcessors()
                val cmd = listOf(
                    bin.absolutePath,
                    "--model", modelFile.absolutePath,
                    "--host", "127.0.0.1", "--port", port.toString(),
                    "--no-webui", "--offline", "--jinja",
                    "-c", CONTEXT.toString(), "-np", "1",
                    // Generation is fastest on the big cores; reading the prompt uses them all.
                    "-t", (cores / 2).coerceIn(2, 4).toString(), "-tb", cores.coerceAtMost(8).toString(),
                    "-b", "1024", "-ub", "1024",
                )
                // ggml finds its CPU backends (libggml-cpu-*.so) next to the executable or in the
                // working directory. /system/bin/kiln-llama-server (phase 2) has them in neither.
                val pb = ProcessBuilder(cmd).directory(File(libDir))
                pb.environment()["LD_LIBRARY_PATH"] = libDir
                pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(logFile))
                val p = runCatching { pb.start() }.getOrElse {
                    _status.value = PhoneModelStatus.Failed(it.message ?: "could not start the model server"); return@withLock
                }
                process = p
                watcher = scope.launch {
                    val code = runCatching { p.waitFor() }.getOrNull()
                    if (process === p) {
                        process = null
                        _status.value = PhoneModelStatus.Failed("the model server stopped (exit $code)")
                    }
                }
            }
            // Loading 1.1 GB takes a few seconds; then warm the cache.
            for (i in 0 until 120) {
                if (process?.isAlive != true) return@launch
                if (healthy()) break
                delay(500)
            }
            if (!healthy()) {
                Log.w(TAG, "model server didn't come up: $lastHealthError")
                _status.value = PhoneModelStatus.Failed("the model server didn't come up ($lastHealthError)"); return@launch
            }
            Log.i(TAG, "model server up on $baseUrl, warming")
            _status.value = PhoneModelStatus.Warming
            val t = System.currentTimeMillis()
            runCatching { warm() }.onFailure { Log.w(TAG, "warm-up failed", it) }
            Log.i(TAG, "phone model ready (warm-up ${System.currentTimeMillis() - t} ms)")
            if (process?.isAlive == true) _status.value = PhoneModelStatus.Ready
        }
    }

    fun stop() {
        scope.launch {
            lock.withLock {
                val p = process
                process = null
                watcher?.cancel()
                p?.destroy()
                _status.value = PhoneModelStatus.Off
            }
        }
    }

    private fun healthy(): Boolean = runCatching {
        val c = URL("$baseUrl/health").openConnection() as HttpURLConnection
        c.connectTimeout = 1000; c.readTimeout = 1000
        try { c.responseCode == 200 } finally { c.disconnect() }
    }.onFailure { lastHealthError = it.toString() }.getOrDefault(false)

    @Volatile private var lastHealthError = ""

    /** POSTs an OpenAI chat-completions body; returns the response object. */
    suspend fun chat(body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        if (baseUrl.isEmpty()) error("the on-phone model isn't running")
        val c = URL("$baseUrl/v1/chat/completions").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 5_000
            c.readTimeout = 180_000
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) error("on-phone model: HTTP $code ${text.take(300)}")
            com.hejitech.kiln.core.acp.KilnJson.parseToJsonElement(text) as JsonObject
        } finally { c.disconnect() }
    }

    fun tail(lines: Int = 40): String = runCatching { logFile.readLines().takeLast(lines).joinToString("\n") }.getOrDefault("")

    companion object {
        private const val TAG = "KilnPhoneModel"
        const val MODEL = "libkilnmodel.so"
        const val LABEL = "LFM3 Omni 2B"
        const val CONTEXT = 8192
        private const val SYSTEM_SERVER = "/system/bin/kiln-llama-server"
    }
}
