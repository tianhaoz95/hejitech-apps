package com.hejitech.kiln

import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import android.app.Application
import android.app.NotificationManager
import com.hejitech.kiln.ui.MainActivity
import android.content.pm.PackageManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.hejitech.kiln.broker.AndroidPermissions
import com.hejitech.kiln.broker.Approvals
import com.hejitech.kiln.broker.Audit
import com.hejitech.kiln.broker.Broker
import com.hejitech.kiln.broker.PhoneActions
import com.hejitech.kiln.core.data.DataStore
import com.hejitech.kiln.core.mcp.McpServer
import com.hejitech.kiln.core.plugins.PluginStore
import com.hejitech.kiln.mcp.KilnTools
import com.hejitech.kiln.mcp.McpHttpServer
import com.hejitech.kiln.runtime.AgentRuntime
import com.hejitech.kiln.runtime.AgentService
import com.hejitech.kiln.runtime.SettingsStore
import com.hejitech.kiln.surface.Surfaces
import java.io.File

/** The app's one object graph: created with the process, alive as long as it is. */
class Kiln(val app: Context) {
    private val files = app.filesDir
    val settings = SettingsStore(app)
    val approvals = Approvals()
    val audit = Audit(File(files, "audit.json"))
    val permissions = AndroidPermissions(app)
    val data = DataStore(File(files, "data"))
    val store = PluginStore(File(files, "plugins"))
    val mediaDir = File(files, "workspace/media")
    val presentDir = File(files, "present")
    val home = com.hejitech.kiln.home.HomeSettings(app)
    val facts = com.hejitech.kiln.home.PhoneFacts(app, home, audit)
    // Call audio (decision #91) hears through dictation's speech model, which is made just below: the
    // lambda only reaches it when the action runs.
    private val callAudio = com.hejitech.kiln.broker.CallAudio(app, permissions) { dictation.hear(it) }
    /** Calls Origami holds itself, over the person's internet calling account (decision #93). */
    /** Origami's calendar (#96): its own local one and any synced ones, in Android's calendar store. */
    val calendar = com.hejitech.kiln.calendar.OrigamiCalendar(app).also { c ->
        // Home's day card follows the calendar as soon as anything changes it (the agent, the screen, a sync).
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            c.changes.drop(1).debounce(500).collect { facts.refresh() }
        }
    }
    val calls = com.hejitech.kiln.broker.SipPhone(app, settings, callAudio) { phoneModel.baseUrl }.also { c ->
        c.onSaid = { text ->
            audit.record(com.hejitech.kiln.broker.AuditEntry(System.currentTimeMillis(), "agent", "call.say", "call.talk", "allowed", "Said on the call: ${text.take(120)}"))
        }
    }
    /** Ask, Auto review or Full access: the default and each conversation's own (decision #94). */
    val permissionModes = com.hejitech.kiln.broker.PermissionModes(app)
    private val reviewer = com.hejitech.kiln.broker.AutoReviewer({ settings.load() }, { phoneModel.baseUrl }) { sid ->
        if (sid == runtime.currentSessionId()) runtime.timeline.value.items.filterIsInstance<com.hejitech.kiln.core.timeline.Item.User>().map { it.text } else emptyList()
    }
    /** What this phone lets Origami do: its default-app roles and the image's grants (decision #98). */
    val powers = com.hejitech.kiln.platform.PhonePowers(app)
    /** What was on screen when the assistant was invoked, for the conversation's next message (decision #98). */
    val assistHandoff = kotlinx.coroutines.flow.MutableStateFlow<com.hejitech.kiln.assist.AssistHandoff?>(null)
    /** Origami's browser (decision #100): tabs the agent and the person share. */
    val browser = com.hejitech.kiln.browser.Browser(app, File(files, "workspace/attachments"))
    val broker = Broker(PhoneActions(app, permissions, data, mediaDir, calendar) { powers.now.value }.all() + com.hejitech.kiln.broker.ClockActions(app).all() +
        com.hejitech.kiln.broker.BrowserActions(app, browser, File(files, "workspace")).all() +
        com.hejitech.kiln.broker.OwnPluginActions(app, browser, { terminal }, { settings.load().terminal && terminal.installed }).all() + ("call.audio" to callAudio.action()) + ("call.dial" to calls.action()),
        approvals, audit, permissionModes, reviewer) { powers.now.value.unavailable(it) }

    val phoneModel = com.hejitech.kiln.runtime.PhoneModel(app)
    val readAloud = com.hejitech.kiln.voice.ReadAloud(app)
    val dictation = com.hejitech.kiln.voice.Dictation(app, permissions) { settings.load() }
    /** The person's own MCP servers, handed to dsh with Origami's (decision #31). */
    val connectors = com.hejitech.kiln.connectors.Connectors(app, settings)
    val runtime: AgentRuntime = AgentRuntime(app, settings, approvals, { mcpHttp }, { surfaces }, phoneModel, { tools.all() }, { connectors.forSession() },
        { connectors.list.value.filter { it.enabled }.flatMap { listOf(it.name, it.id) } })

    /** The person's interactive shell, which the Terminal plugin shows (decision #148). */
    val shell by lazy { com.hejitech.kiln.term.Shell { terminal } }
    val surfaces = Surfaces(app, store, broker, presentDir, mediaDir, shell) { plugin, text -> runtime.requestFromPlugin(plugin, text) }
    /** Where kiln.expand asked a plugin's full view to open (#110): read once by PluginSurface. */
    val expandTo = java.util.concurrent.ConcurrentHashMap<String, String>()
    init { surfaces.onExpand = { id, hash -> if (hash.isNotEmpty()) expandTo[id] = hash; runtime.openPlugin(id) } }

    /** Origami Terminal, the agent's Linux (another app, its own Linux user; decision #30). */
    val terminal = com.hejitech.kiln.term.Terminal(app)

    /** Origami's lock screen: the ranked stack the agent orders (decision #38). */
    /** "Hey Ori" (decision #44): off until the person turns it on in Settings → Voice. */
    val wake = com.hejitech.kiln.wake.Wake(app, dictation, permissions)
    val lock = com.hejitech.kiln.lock.Lock(app, facts, store, phoneModel, { runtime.warmQuickLane() }, files)

    private val tools = KilnTools(broker, store, approvals, runtime.workspace, presentDir, runtime,
        terminal, { settings.load().terminal && terminal.installed }, audit, lock, callAudio, calls,
        resetBundled = { resetBundled(it) })

    /**
     * Plugins that come with Origami (decision #96: the calendar's view): assets/bundled/<id>/.
     * The first time one is needed it is copied into the workspace and installed like any plugin
     * (the test, then the person approves its capabilities), so the person and the agent can
     * change it; `plugin_reset` puts the original back as a new version.
     */
    suspend fun ensureBundled(id: String): Boolean {
        if (store.state(id)?.currentVersion != null) return true
        val (ok, text) = resetBundled(id)
        if (!ok) {
            android.util.Log.w("KilnPlugins", "bundled $id: $text")
            if (!text.contains("did not approve")) android.widget.Toast.makeText(app, "Couldn't set up $id: ${text.take(140)}", android.widget.Toast.LENGTH_LONG).show()
        }
        return ok
    }

    suspend fun resetBundled(id: String): Pair<Boolean, String> {
        val files = bundledFiles(id) ?: return false to "$id is not one of the plugins that come with Origami"
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tools.putSource(id, files) }
        return tools.installPlugin(id, who = "Origami", showOnHome = false)
    }

    /**
     * Calendar, Alarms and Reminders come installed and on Home (decision #109): the first time
     * Origami starts, each one not installed yet goes in without the approval sheet (they're
     * Origami's own, reaching only Origami's own data). Once per plugin: one the person removes
     * stays removed, and a plugin added to Origami later is installed at the next start.
     */
    suspend fun preinstallBundled(ids: List<String>) {
        val prefs = app.getSharedPreferences("plugins", android.content.Context.MODE_PRIVATE)
        val done = prefs.getStringSet("preinstalled", emptySet())!!.toMutableSet()
        for (id in ids) {
            if (id in done) { updateBundled(id, prefs); continue }
            val ok = store.state(id)?.currentVersion != null || run {
                val files = bundledFiles(id) ?: return@run false
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tools.putSource(id, files) }
                val (ok, text) = tools.installPlugin(id, who = "Origami", showOnHome = true, preapproved = true)
                if (!ok) android.util.Log.w("KilnPlugins", "preinstall $id: $text")
                if (ok) prefs.edit().putString("bundled.$id", "${store.state(id)?.currentVersion?.version ?: 1}:${bundledHash(files)}").apply()
                ok
            }
            if (ok) { done += id; prefs.edit().putStringSet("preinstalled", done.toSet()).apply() }
            updateBundled(id, prefs)
        }
    }

    /**
     * A built-in plugin nobody has changed follows the app (#110): when this build's files differ
     * from the ones it was installed from, it is installed again from them. One the person or the
     * agent changed (a newer version than Origami installed) is theirs and is left alone.
     * `bundled.<id>` = "<version>:<hash>" of the last install from the app; none yet means v1 was.
     */
    private suspend fun updateBundled(id: String, prefs: android.content.SharedPreferences) {
        val current = store.state(id)?.currentVersion ?: return
        val files = bundledFiles(id) ?: return
        val hash = bundledHash(files)
        val (version, last) = prefs.getString("bundled.$id", null)?.split(':', limit = 2)?.let { it[0].toIntOrNull() to it.getOrNull(1) } ?: (1 to null)
        if (current.version != version || last == hash) return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tools.putSource(id, files) }
        val (ok, text) = tools.installPlugin(id, who = "Origami", preapproved = true)
        if (!ok) { android.util.Log.w("KilnPlugins", "update $id: $text"); return }
        val now = store.state(id)?.currentVersion?.version ?: return
        prefs.edit().putString("bundled.$id", "$now:$hash").apply()
    }

    private fun bundledHash(files: Map<String, ByteArray>): String = java.security.MessageDigest.getInstance("SHA-256").run {
        files.toSortedMap().forEach { (n, b) -> update(n.toByteArray()); update(0); update(b) }
        digest().joinToString("") { "%02x".format(it) }
    }

    private fun bundledFiles(id: String): Map<String, ByteArray>? {
        val out = sortedMapOf<String, ByteArray>()
        // Folders too (the Terminal's vendor/ xterm.js, #148): an asset folder lists its entries, a file none.
        fun walk(rel: String) {
            val path = if (rel.isEmpty()) "bundled/$id" else "bundled/$id/$rel"
            val names = runCatching { app.assets.list(path) }.getOrNull().orEmpty()
            if (names.isEmpty() && rel.isNotEmpty()) out[rel] = app.assets.open(path).use { it.readBytes() }
            else names.forEach { walk(if (rel.isEmpty()) it else "$rel/$it") }
        }
        walk("")
        return out.takeIf { it.isNotEmpty() }
    }

    val mcpHttp: McpHttpServer = McpHttpServer(
        McpServer(
            name = "kiln",
            version = BuildConfig.VERSION_NAME,
            instructions = "The phone you run on: phone_* tools reach its hardware and the person's data through Origami's capability broker; " +
                "plugin_* build and run plugins (the phone's apps); present shows one-off UI. Read AGENTS.md in the workspace.",
        ) { tools.all() },
    ).also {
        it.start()
        // Debug builds: where the MCP server listens, for scripts/test_device.sh (adb forward + run-as).
        if (BuildConfig.DEBUG) File(files, "debug-mcp.json").writeText("""{"port":${it.port},"token":"${it.token}"}""")
    }

    init {
        PhoneActions.ensureChannels(app)
        lock.start()
        wake.sync()
        // A question for the person while Kiln isn't on screen. As the system (phase 2) Kiln brings
        // its sheet up over whatever is showing; as an app it can only post a notification.
        approvals.onAsk = { a ->
            if (app.checkSelfPermission("android.permission.START_ACTIVITIES_FROM_BACKGROUND") == PackageManager.PERMISSION_GRANTED) {
                runCatching { app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            // In front, the sheet is the question: a heads-up over it would only repeat it (#73).
            if (!front) askNotification(a)
        }
        // Answered in Origami (or withdrawn): the notification goes too, or shows the next question.
        approvals.onSettled = { left ->
            if (left.isEmpty()) app.getSystemService(NotificationManager::class.java).cancel(ASK_NOTIFICATION)
            else askNotification(left.first())
        }
    }

    @Volatile private var front = false

    /** MainActivity resumed or paused. Leaving with a question open posts its notification. */
    fun inFront(on: Boolean) {
        front = on
        if (!on) approvals.pending.value.firstOrNull()?.let { askNotification(it) }
        else app.getSystemService(NotificationManager::class.java).cancel(ASK_NOTIFICATION)
    }

    private fun askNotification(a: com.hejitech.kiln.broker.Approval) {
        app.getSystemService(NotificationManager::class.java).notify(
                ASK_NOTIFICATION,
                NotificationCompat.Builder(app, PhoneActions.CHANNEL_ASK)
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle("${a.who} needs you")
                    .setContentText(a.title)
                    .setContentIntent(PhoneActions.openKiln(app))
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build(),
            )
    }

    companion object {
        private const val ASK_NOTIFICATION = 20_000

        fun get(context: Context): Kiln = (context.applicationContext as KilnApp).kiln
    }
}

class KilnApp : Application() {
    private lateinit var started: Kiln

    /**
     * Origami. Right after the first unlock Android may open Home before USER_UNLOCKED reaches
     * us, so the first one to ask starts it, once the person's storage is open.
     */
    val kiln: Kiln
        get() {
            if (!ready) {
                check(com.hejitech.kiln.lock.DirectBoot.unlocked(this)) { "Origami can't start before the first unlock" }
                start()
            }
            return started
        }

    /** False before the first unlock after a restart: only the lock screen runs (decision #46). */
    val ready: Boolean get() = ::started.isInitialized

    override fun onCreate() {
        super.onCreate()
        finishDeviceSetup()
        com.hejitech.kiln.keyboard.KeyboardSetup.makeDefaultOnce(this)
        if (!com.hejitech.kiln.lock.DirectBoot.unlocked(this)) {
            // The person's storage is still closed: start for real once they unlock.
            registerReceiver(object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, i: Intent) {
                    unregisterReceiver(this)
                    if (!ready) start()
                }
            }, android.content.IntentFilter(Intent.ACTION_USER_UNLOCKED))
            if (com.hejitech.kiln.lock.DirectBoot.lockEnabled(this)) {
                runCatching {
                    startActivity(Intent(this, com.hejitech.kiln.lock.LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
                }
            }
            return
        }
        start()
    }

    private fun start() {
        if (ready) return
        started = Kiln(this)
        val kiln = started
        runCatching { startForegroundService(Intent(this, AgentService::class.java)) }
        kiln.runtime.start()
        // The Play edition's models come in asset packs after install (decision #98): when one lands,
        // start the on-phone model (a no-op on the os edition, whose models are always there).
        EditionModels.fetch(this) {
            if (kiln.phoneModel.bundled) kiln.phoneModel.start { kiln.runtime.warmQuickLane() }
        }
        // What the lock screen needs before the next first unlock, kept where it can be read then.
        // The shade and Settings in Origami's colours, and its Light/Dark for the whole OS (#49).
        com.hejitech.kiln.home.SystemLook.applyPalette(this)
        kotlinx.coroutines.MainScope().launch {
            kiln.settings.theme.collect {
                com.hejitech.kiln.lock.DirectBoot.mirror(this@KilnApp, theme = it)
                com.hejitech.kiln.home.SystemLook.applyMode(this@KilnApp, it)
            }
        }
        com.hejitech.kiln.lock.DirectBoot.mirror(this, lock = kiln.lock.enabled.value)
    }
}

/**
 * Phase 2: Origami is the device's setup (decision #43). The images carry no setup wizard (Google's
 * GSI ships the emulator's, which also turned the lock screen off), so on first boot Origami marks
 * the device provisioned and the user's setup complete. Until then Android keeps tasks out of
 * recents and the taskbar stays in its setup state. Needs WRITE_SECURE_SETTINGS, which only the
 * system image grants; on a phone (phase 1) it does nothing.
 */
private fun android.content.Context.finishDeviceSetup() {
    if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0) return
    if (checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
    runCatching {
        val r = contentResolver
        if (android.provider.Settings.Global.getInt(r, android.provider.Settings.Global.DEVICE_PROVISIONED, 0) != 1) {
            android.provider.Settings.Global.putInt(r, android.provider.Settings.Global.DEVICE_PROVISIONED, 1)
        }
        if (android.provider.Settings.Secure.getInt(r, "user_setup_complete", 0) != 1) {
            android.provider.Settings.Secure.putInt(r, "user_setup_complete", 1)
        }
    }.onFailure { android.util.Log.w("Kiln", "couldn't finish device setup", it) }
}
