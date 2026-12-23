package com.hejitech.kiln.ui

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
    private var onSpeech: ((String) -> Unit)? = null
    private val speechLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { onSpeech?.invoke(it) }
        onSpeech = null
    }

    /** The ask bar's mic: Android's own speech input, then the words go to the agent. */
    private fun listen(onText: (String) -> Unit) {
        onSpeech = onText
        runCatching {
            speechLauncher.launch(
                Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Ask or build anything"),
            )
        }.onFailure { onSpeech = null }
    }

    private val navRequests = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val kiln = Kiln.get(this)
        kiln.permissions.launcher = { perms, done -> pendingPermission = done; permissionLauncher.launch(perms) }
        if (savedInstanceState == null) handleDebugExtras(intent)
        val screen = intent.getStringExtra("screen")
        setContent {
            val mode by kiln.settings.theme.collectAsState()
            KilnTheme(ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.System, onPalette = ::applyPalette) {
                Shell(
                    kiln,
                    initial = Screen.entries.firstOrNull { it.name.equals(screen, true) } ?: Screen.Home,
                    initialSheet = screen.equals("agent", true),
                    requestHomeRole = ::requestHomeRole,
                    listen = ::listen,
                    navigate = navRequests,
                )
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebugExtras(intent)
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
        i.getStringExtra("theme")?.let { kiln.settings.setTheme(it) }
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

@Composable
fun Shell(
    kiln: Kiln, initial: Screen, initialSheet: Boolean, requestHomeRole: () -> Unit, listen: ((String) -> Unit) -> Unit,
    navigate: kotlinx.coroutines.flow.Flow<String>,
) {
    var screen by rememberSaveable { mutableStateOf(initial) }
    var sheet by rememberSaveable { mutableStateOf(initialSheet) }
    var openPlugin by rememberSaveable { mutableStateOf<String?>(null) }
    val pending by kiln.approvals.pending.collectAsState()
    val open: (String) -> Unit = { kiln.home.opened(it); openPlugin = it }

    // The Home button (or a `screen` extra) while Kiln is in front.
    LaunchedEffect(Unit) {
        navigate.collect { t ->
            openPlugin = null
            sheet = t.equals("agent", true)
            screen = Screen.entries.firstOrNull { it.name.equals(t, true) } ?: Screen.Home
        }
    }
    // The agent opened a plugin (plugin_open): show it over whatever is on screen.
    LaunchedEffect(Unit) { kiln.runtime.openPluginRequests.collect { kiln.home.opened(it); openPlugin = it } }
    BackHandler(enabled = openPlugin != null || sheet || screen != Screen.Home) {
        when {
            openPlugin != null -> openPlugin = null
            sheet -> sheet = false
            screen == Screen.EditHome -> screen = Screen.Home
            else -> screen = Screen.Home
        }
    }

    Box(Modifier.fillMaxSize().background(K.bg)) {
        if (screen == Screen.Settings) {
            Box(Modifier.fillMaxSize().background(homeBrush).systemBarsPadding()) {
                SettingsScreen(kiln, onBack = { screen = Screen.Home }, onEditHome = { screen = Screen.EditHome }, requestHomeRole = requestHomeRole)
            }
        } else if (screen == Screen.Home) {
            Box(Modifier.fillMaxSize().background(homeBrush).systemBarsPadding()) {
                HomeScreen(
                    kiln,
                    onAsk = { sheet = true },
                    onMic = { listen { text -> kiln.runtime.prompt(text); sheet = true } },
                    onOpenPlugin = open,
                    onAll = { screen = Screen.Plugins },
                    onActivity = { screen = Screen.Activity },
                    onSettings = { screen = Screen.Settings },
                    onEdit = { screen = Screen.EditHome },
                )
            }
        } else {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                SystemStrip(kiln, screen.title, onBack = { screen = Screen.Home })
                when (screen) {
                    Screen.Plugins -> PluginsScreen(kiln, onOpen = open)
                    Screen.Activity -> ActivityScreen(kiln)
                    Screen.EditHome -> EditHomeScreen(kiln)
                    Screen.Home, Screen.Settings -> {}
                }
            }
        }
        if (sheet) ConversationSheet(kiln, onOpenPlugin = open, onSettings = { sheet = false; screen = Screen.Settings }, onClose = { sheet = false })
        openPlugin?.let { id -> Box(Modifier.fillMaxSize().systemBarsPadding()) { PluginSurface(kiln, id, onClose = { openPlugin = null }) } }
        // Drawn by Kiln above every surface: a plugin can't draw over or imitate it.
        pending.firstOrNull()?.let { Box(Modifier.fillMaxSize().systemBarsPadding()) { ApprovalSheet(it) { choice -> kiln.approvals.answer(it.id, choice) } } }
    }
}
