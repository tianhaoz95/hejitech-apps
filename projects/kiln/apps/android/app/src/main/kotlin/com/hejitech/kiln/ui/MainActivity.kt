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

enum class Tab(val label: String) { Agent("agent"), Plugins("plugins"), Activity("activity"), Settings("settings") }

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
                Shell(kiln, initialTab = Tab.entries.firstOrNull { it.name.equals(screen, true) } ?: Tab.Agent, requestHomeRole = ::requestHomeRole)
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
fun Shell(kiln: Kiln, initialTab: Tab, requestHomeRole: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var openPlugin by rememberSaveable { mutableStateOf<String?>(null) }
    val pending by kiln.approvals.pending.collectAsState()

    LaunchedEffect(Unit) { kiln.runtime.openPluginRequests.collect { openPlugin = it } }
    BackHandler(enabled = openPlugin != null || tab != Tab.Agent) {
        if (openPlugin != null) openPlugin = null else tab = Tab.Agent
    }

    Box(Modifier.fillMaxSize().background(K.bg).systemBarsPadding().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            SystemStrip(kiln, tab, onTab = { tab = it; openPlugin = null })
            when (tab) {
                Tab.Agent -> AgentScreen(kiln, onOpenPlugin = { openPlugin = it }, onSettings = { tab = Tab.Settings })
                Tab.Plugins -> PluginsScreen(kiln, onOpen = { openPlugin = it })
                Tab.Activity -> ActivityScreen(kiln)
                Tab.Settings -> SettingsScreen(kiln, requestHomeRole)
            }
        }
        openPlugin?.let { id -> PluginSurface(kiln, id, onClose = { openPlugin = null }) }
        // Drawn by Kiln above every surface: a plugin can't draw over or imitate it.
        pending.firstOrNull()?.let { ApprovalSheet(it) { choice -> kiln.approvals.answer(it.id, choice) } }
    }
}
