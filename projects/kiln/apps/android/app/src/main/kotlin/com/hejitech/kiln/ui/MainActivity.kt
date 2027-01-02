package com.hejitech.kiln.ui

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

import android.app.role.RoleManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln

/** Where the shell is. Home is the start; the conversation is a sheet over it, not a screen. */
enum class Screen(val title: String) { Home("Home"), Plugins("Plugins"), Activity("Activity"), Settings("Settings"), EditHome("Edit Home") }

/**
 * The only activity, and the home screen: the agent shell. Everything else on Kiln (plugins,
 * presented views, approvals) is drawn inside it.
 */
class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        pendingPermission?.invoke(result.values.all { it }); pendingPermission = null
    }
    private var pendingPermission: ((Boolean) -> Unit)? = null
    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    private val navRequests = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val kiln = Kiln.get(this)
        kiln.permissions.launcher = { perms, done -> pendingPermission = done; permissionLauncher.launch(perms) }
        if (savedInstanceState == null) handleDebugExtras(intent)
        if (savedInstanceState == null) handleVoice(intent)
        if (savedInstanceState == null && intent.hasCategory(Intent.CATEGORY_HOME)) unlockFromHomeGesture()
        val screen = intent.getStringExtra("screen")
        setContent {
            val mode by kiln.settings.theme.collectAsState()
            val mood by kiln.settings.mood.collectAsState()
            KilnTheme(
                mode = ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.System,
                mood = OrigamiMood.of(mood),
                onPalette = ::applyPalette,
            ) {
                Box(Modifier.fillMaxSize()) {
                    Shell(
                        kiln,
                        initial = Screen.entries.firstOrNull { it.name.equals(screen, true) } ?: Screen.Home,
                        initialSheet = screen.equals("agent", true) || intent.action == Intent.ACTION_ASSIST,
                        requestHomeRole = ::requestHomeRole,
                        navigate = navRequests,
                        initialView = screen.takeIf { savedInstanceState == null },
                    )
                    if (covered.value) LockedListening(kiln)
                }
            }
        }
    }

    /** System bars and the window behind the shell follow the palette (Settings → Appearance). */
    private fun applyPalette(p: Palette) {
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = if (p.dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear),
            navigationBarStyle = if (p.dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear),
        )
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(p.bg.toArgb()))
    }

    override fun onResume() {
        super.onResume()
        Kiln.get(this).inFront(true)
        // A default-app role may have changed in Android's settings meanwhile (decision #98).
        Kiln.get(this).powers.refresh()
        // A listener Android wouldn't start from the background starts now Origami is in front.
        Kiln.get(this).wake.let { if (it.status.value is com.hejitech.kiln.wake.WakeStatus.Paused || it.status.value == com.hejitech.kiln.wake.WakeStatus.Off) it.sync() }
    }

    override fun onPause() {
        super.onPause()
        Kiln.get(this).inFront(false)
    }

    /**
     * "Hey Ori" opened Origami (decision #44), or the assist gesture did (Origami as the assistant).
     * Over a locked screen the conversation shows only once unlocked: Origami asks for the unlock at
     * once and keeps listening meanwhile.
     */
    private fun handleVoice(i: Intent) {
        val kiln = Kiln.get(this)
        val assist = i.action == Intent.ACTION_ASSIST || i.action == Intent.ACTION_VOICE_COMMAND
        if (assist) { kiln.wake.assist(); navRequests.tryEmit("agent") }
        if (!assist && !i.getBooleanExtra(com.hejitech.kiln.wake.Wake.EXTRA_WAKE, false)) return
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (km.isKeyguardLocked) {
            setShowWhenLocked(true); setTurnScreenOn(true)
            covered.value = true
            km.requestDismissKeyguard(this, object : android.app.KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { covered.value = false; setShowWhenLocked(false) }
                override fun onDismissCancelled() { covered.value = false; setShowWhenLocked(false); kiln.dictation.cancel(); moveTaskToBack(true) }
                override fun onDismissError() { covered.value = false; setShowWhenLocked(false) }
            })
        }
    }

    /**
     * Swiping up from the bottom edge on Origami's lock screen is the system's Home gesture: it takes
     * the touch from LockActivity and sends Home here. Home can't show over the keyguard, so Android
     * would put its own lock screen up. Bring Origami's lock screen back and let it ask for the unlock
     * (it is the window in front of the keyguard; asked from here, hidden behind it, Android often ignores it).
     */
    private fun unlockFromHomeGesture() {
        val kiln = Kiln.get(this)
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (!kiln.lock.enabled.value || !km.isKeyguardLocked) return
        kiln.lock.show("home gesture", unlock = true)
    }

    /** True while a wake shows Origami over the lock screen, before the unlock: the conversation stays hidden. */
    private val covered = androidx.compose.runtime.mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebugExtras(intent)
        handleVoice(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) unlockFromHomeGesture()
        // A launcher goes back to Home when Home is pressed while it's in front; `screen` picks another.
        val target = intent.getStringExtra("screen") ?: if (intent.hasCategory(Intent.CATEGORY_HOME)) "home" else null
        target?.let { navRequests.tryEmit(it) }
    }

    /**
     * Debug builds only (scripts/ask.sh): `am start -n com.hejitech.kiln/.ui.MainActivity --es provider
     * kiln-local --es localModel qwen3:14b [--es localUrl …] [--ez newConversation true] [--ez phoneModel false] [--es theme Light|Dark|System] [--es prompt64 <base64>]`
     * configures and drives the agent. Prompts are base64: `adb shell am start` splits strings at spaces.
     */
    private fun handleDebugExtras(i: Intent) {
        if (!com.hejitech.kiln.BuildConfig.DEBUG) return
        val kiln = Kiln.get(this)
        var restart: kotlinx.coroutines.Job? = null
        // ask | auto | full: the default permission mode (decision #94), e.g. full for unattended test calls.
        i.getStringExtra("permissionDefault")?.let { kiln.permissionModes.setDefault(com.hejitech.kiln.core.caps.PermissionMode.of(it)) }
        // "server|user|password|caller name": a test calling account (decision #93), e.g. the test PBX.
        i.getStringExtra("sip")?.split('|')?.takeIf { it.size >= 3 }?.let { p ->
            kiln.calls.save(com.hejitech.kiln.broker.CallingAccount(server = p[0], user = p[1], password = p[2], callerName = p.getOrElse(3) { "" }))
        }
        // "name|url": adds a connector (no token) unless one has that URL, then restarts the agent.
        i.getStringExtra("connector")?.split('|', limit = 2)?.takeIf { it.size == 2 }?.let { (n, u) ->
            if (kiln.connectors.list.value.none { it.url == u }) kiln.connectors.add(n, u, "")
            restart = kiln.runtime.restart()
        }
        i.getStringExtra("provider")?.let { provider ->
            val s = kiln.settings.load()
            kiln.settings.save(
                s.copy(
                    provider = provider,
                    localModel = i.getStringExtra("localModel") ?: s.localModel,
                    localUrl = i.getStringExtra("localUrl") ?: s.localUrl,
                    model = i.getStringExtra("model") ?: s.model,
                    phoneModel = if (i.hasExtra("phoneModel")) i.getBooleanExtra("phoneModel", true) else s.phoneModel,
                ),
            )
            restart = kiln.runtime.restart(fresh = i.getBooleanExtra("newConversation", false))
        }
        // Without a provider (no restart), a new conversation still starts: test scripts rely on it.
        if (restart == null && i.getBooleanExtra("newConversation", false)) restart = kiln.runtime.newConversation()
        i.getStringExtra("theme")?.let { kiln.settings.setTheme(it) }
        i.getStringExtra("mood")?.let { kiln.settings.setMood(it) }
        // "Hey Ori" (decision #44): `wakeName` tests a stand-in model's phrase ("jarvis", "-" for Ori);
        // `wake` turns the listener on or off.
        i.getStringExtra("wakeName")?.let { kiln.wake.setDebugName(it.takeIf { n -> n != "-" }) }
        if (i.hasExtra("wake")) i.getBooleanExtra("wake", false).let { on ->
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { kiln.wake.set(kiln.wake.settings.value.copy(enabled = on)) }
        }
        // Shows the lock screen without a keyguard (phones whose screen lock is "None").
        if (i.getBooleanExtra("lockPreview", false)) startActivity(Intent(this, com.hejitech.kiln.lock.LockActivity::class.java).putExtra("preview", true))
        // Passkeys (#104) without WebView: "create" or "get" against webauthn.io, as a browser would ask.
        i.getStringExtra("passkeyTest")?.let { kind -> com.hejitech.kiln.passkeys.PasskeyCheck.run(this, kind) }
        // A picture message's notification, as the carrier's WAP push carries it (the emulator's modem can't send one), #103.
        i.getStringExtra("mmsNotify")?.let { b64 ->
            val pdu = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            kotlin.concurrent.thread { com.hejitech.kiln.messages.Mms.notified(applicationContext, pdu, -1) }
        }
        if (i.getBooleanExtra("lockCompose", false)) kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { kiln.lock.compose("debug") }
        i.getStringExtra("prompt64")?.let { b64 ->
            val p = String(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
            kiln.runtime.whenReady(after = restart) { kiln.runtime.prompt(p) }
        }
    }

    override fun onDestroy() {
        Kiln.get(this).permissions.launcher = null
        super.onDestroy()
    }

    fun requestHomeRole() {
        val rm = getSystemService(RoleManager::class.java)
        if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
            roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME))
        }
    }
}

/** Origami's own views that are plugins it brings (#97, #99), opened by `screen` like the shell's screens. */
val BUNDLED_VIEWS = listOf("calendar", "reminders", "alarms", "browser", "terminal")

@Composable
fun Shell(
    kiln: Kiln, initial: Screen, initialSheet: Boolean, requestHomeRole: () -> Unit,
    navigate: kotlinx.coroutines.flow.Flow<String>,
    initialView: String? = null,
) {
    var screen by rememberSaveable { mutableStateOf(initial) }
    var sheet by rememberSaveable { mutableStateOf(initialSheet) }
    var openPlugin by rememberSaveable { mutableStateOf<String?>(null) }
    var pluginMenu by rememberSaveable { mutableStateOf<String?>(null) }
    var askBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val pending by kiln.approvals.pending.collectAsState()
    val open: (String) -> Unit = { kiln.home.opened(it); openPlugin = it }
    // However a plugin's full view closes (✕, Back, Home), its card under it reloads (#110).
    val lastOpen = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(openPlugin) { lastOpen[0]?.takeIf { it != openPlugin }?.let { kiln.surfaces.refresh(it) }; lastOpen[0] = openPlugin }
    // The calendar's view is a plugin that comes with Origami (decision #96): installed the first time.
    val shellScope = rememberCoroutineScope()
    val openBundled: (String) -> Unit = { id -> shellScope.launch { if (kiln.ensureBundled(id)) open(id) } }
    val openCalendar: () -> Unit = { openBundled("calendar") }
    // Origami's own views that are plugins (#97, #99): `screen` names them too (notifications, Android's clock intents).
    LaunchedEffect(Unit) { initialView?.let { if (it in BUNDLED_VIEWS) openBundled(it) } }
    // Calendar, Alarms and Reminders come installed and on Home (#109).
    // The Terminal plugin (#147) only where Origami Terminal is (the OS edition); a later install brings it.
    LaunchedEffect(Unit) { kiln.preinstallBundled(BUNDLED_VIEWS.filter { it != "terminal" || kiln.terminal.installed }) }

    // The Home button (or a `screen` extra) while Kiln is in front.
    LaunchedEffect(Unit) {
        navigate.collect { t ->
            openPlugin = null
            sheet = t.equals("agent", true)
            screen = Screen.entries.firstOrNull { it.name.equals(t, true) } ?: Screen.Home
            BUNDLED_VIEWS.firstOrNull { it.equals(t, true) }?.let(openBundled)
        }
    }
    // The agent opened a plugin (plugin_open): show it over whatever is on screen.
    LaunchedEffect(Unit) { kiln.runtime.openPluginRequests.collect { kiln.home.opened(it); openPlugin = it } }
    // Always ours (#146): with nothing to close, Back used to fall through to the activity, which
    // finished it, and Android then rebuilt Home from scratch (~300 ms, the live card's WebView again).
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    BackHandler {
        when {
            pluginMenu != null -> pluginMenu = null
            openPlugin != null -> openPlugin = null
            sheet -> sheet = false
            screen != Screen.Home -> screen = Screen.Home
            // On Home, as on any launcher, Back does nothing; opened as an app, it leaves without
            // destroying anything.
            !isHomeApp(activity) -> activity?.moveTaskToBack(true)
        }
    }

    Box(Modifier.fillMaxSize().background(K.bg)) {
        OrigamiScreenFold(targetState = screen, modifier = Modifier.fillMaxSize()) { current ->
            if (current == Screen.Settings) {
                Box(Modifier.fillMaxSize().background(homeBrush).systemBarsPadding()) {
                    Box(Modifier.readable(1160.dp).fillMaxHeight()) {
                        SettingsScreen(kiln, onBack = { screen = Screen.Home }, onEditHome = { screen = Screen.EditHome }, requestHomeRole = requestHomeRole)
                    }
                }
            } else if (current == Screen.Home) {
                Box(Modifier.fillMaxSize().background(homeBrush).systemBarsPadding().imePadding()) {
                    HomeScreen(
                        kiln,
                        onAsk = { sheet = true },
                        onSend = { text -> kiln.runtime.prompt(text); sheet = true },
                        onOpenPlugin = open,
                        onAll = { screen = Screen.Plugins },
                        onActivity = { screen = Screen.Activity },
                        onCalendar = openCalendar,
                        onAlarms = { openBundled("alarms") },
                        onSettings = { screen = Screen.Settings },
                        onEdit = { screen = Screen.EditHome },
                        onAskBounds = { askBounds = it },
                        onPluginMenu = { pluginMenu = it },
                    )
                }
            } else {
                Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                    val width = if (current == Screen.Plugins) 960.dp else 760.dp // Plugins: its grid's own cap, so the title lines up (#125)
                    SystemStrip(kiln, current.title, onBack = { screen = Screen.Home }, width = width)
                    Box(Modifier.readable(width).weight(1f)) {
                        when (current) {
                            Screen.Plugins -> PluginsScreen(kiln, onOpen = open, onMenu = { pluginMenu = it }, onNew = { kiln.runtime.newConversation(); sheet = true })
                            Screen.Activity -> ActivityScreen(kiln)
                            Screen.EditHome -> EditHomeScreen(kiln)
                            Screen.Home, Screen.Settings -> {}
                        }
                    }
                }
            }
        }
        // Kept composed while it animates closed, back into the ask bar (only from Home).
        ConversationSheet(kiln, open = sheet, from = askBounds.takeIf { screen == Screen.Home }, onOpenPlugin = open, onSettings = { sheet = false; screen = Screen.Settings }, onClose = { sheet = false })
        // Both sheets shade the whole edge-to-edge window and keep their panels out of the bars themselves (#57).
        pluginMenu?.let { id -> PluginSheet(kiln, id, onOpen = open, onClose = { pluginMenu = null }) }
        // The page owns the whole screen: its own colour under the system bars (Home and the sheet
        // showed through), and it ends above the keyboard (#76).
        openPlugin?.let { id -> Box(Modifier.fillMaxSize().background(K.bg).systemBarsPadding().imePadding()) { PluginSurface(kiln, id, onClose = { openPlugin = null }) } }
        SheetLayer.Host()
        // Drawn by Kiln above every surface: a plugin can't draw over or imitate it.
        pending.firstOrNull()?.let { ApprovalSheet(it) { choice -> kiln.approvals.answer(it.id, choice) } }
    }
}

/** Over the lock screen after "hey Ori": what is heard, nothing private, until the unlock. */
@Composable
private fun LockedListening(kiln: Kiln) {
    val st by kiln.dictation.state.collectAsState()
    val rec = st as? com.hejitech.kiln.voice.DictationState.Recording
    Box(
        Modifier.fillMaxSize().background(K.bg).systemBarsPadding().padding(28.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            androidx.compose.material3.Text("Listening", color = K.ember, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
            LiveText(rec?.text.orEmpty(), "Say what you need…", 24.sp)
            androidx.compose.foundation.layout.Spacer(Modifier.height(22.dp))
            androidx.compose.material3.Text("Unlock to see the answer", color = K.dim, fontSize = 13.sp)
        }
    }
}

/** Whether Origami is the Home app right now (then Back on Home does nothing). */
private fun isHomeApp(a: android.app.Activity?): Boolean {
    a ?: return false
    val home = a.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
    return home?.activityInfo?.packageName == a.packageName
}
