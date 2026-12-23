package com.hejitech.kiln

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
    val broker = Broker(PhoneActions(app, permissions, data, mediaDir).all(), approvals, audit)

    val phoneModel = com.hejitech.kiln.runtime.PhoneModel(app)
    val dictation = com.hejitech.kiln.voice.Dictation(app, permissions)
    /** The person's own MCP servers, handed to dsh with Origami's (decision #31). */
    val connectors = com.hejitech.kiln.connectors.Connectors(app, settings)
    val runtime: AgentRuntime = AgentRuntime(app, settings, approvals, { mcpHttp }, { surfaces }, phoneModel, { tools.all() }, { connectors.forSession() },
        { connectors.list.value.filter { it.enabled }.flatMap { listOf(it.name, it.id) } })

    val surfaces = Surfaces(app, store, broker, presentDir, mediaDir) { plugin, text -> runtime.requestFromPlugin(plugin, text) }

    /** Origami Terminal, the agent's Linux (another app, its own Linux user; decision #30). */
    val terminal = com.hejitech.kiln.term.Terminal(app)

    private val tools = KilnTools(broker, store, approvals, runtime.workspace, presentDir, runtime,
        terminal, { settings.load().terminal && terminal.installed }, audit)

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
        // A question for the person while Kiln isn't on screen. As the system (phase 2) Kiln brings
        // its sheet up over whatever is showing; as an app it can only post a notification.
        approvals.onAsk = { a ->
            if (app.checkSelfPermission("android.permission.START_ACTIVITIES_FROM_BACKGROUND") == PackageManager.PERMISSION_GRANTED) {
                runCatching { app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            app.getSystemService(NotificationManager::class.java).notify(
                20_000,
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
    }

    companion object {
        fun get(context: Context): Kiln = (context.applicationContext as KilnApp).kiln
    }
}

class KilnApp : Application() {
    lateinit var kiln: Kiln
        private set

    override fun onCreate() {
        super.onCreate()
        kiln = Kiln(this)
        runCatching { startForegroundService(Intent(this, AgentService::class.java)) }
        kiln.runtime.start()
    }
}
