package com.hejitech.kiln.ui

import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Person
import android.app.role.RoleManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.outlined.Cable
import com.hejitech.kiln.connectors.ConnectorStatus
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.hejitech.kiln.BuildConfig
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.runtime.ModelSettings
import com.hejitech.kiln.runtime.PhoneModel
import com.hejitech.kiln.runtime.PhoneModelStatus
import com.hejitech.kiln.runtime.ModelDownloadState
import com.hejitech.kiln.runtime.RuntimeStatus
import kotlin.math.roundToInt

/**
 * Settings in Home's look (shell review 2026-12-22, candidate 06 "Home glass"): the warm gradient
 * and frosted cards, the two models side by side, the theme from three previews, the rest as rows.
 * The main model's fields and the runtime log open as sheets over it.
 */
@Composable
fun SettingsScreen(kiln: Kiln, onBack: () -> Unit, onEditHome: () -> Unit, requestHomeRole: () -> Unit) {
    val context = LocalContext.current
    var s by remember { mutableStateOf(kiln.settings.load()) }
    var sheet by remember { mutableStateOf<String?>(null) } // "model" | "log"
    var restarted by remember { mutableStateOf(false) }
    val theme by kiln.settings.theme.collectAsState()
    val mood by kiln.settings.mood.collectAsState()
    val phoneStatus by kiln.phoneModel.status.collectAsState()
    val status by kiln.runtime.status.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { resumes++; onPauseOrDispose {} }
    val isHome = remember(resumes) { context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true }
    val dsh = remember { runCatching { java.io.File(kiln.runtime.runtimeDir, "runtime.version").readText().trim() }.getOrDefault("not installed") }
    val apply: (ModelSettings) -> Unit = { n -> s = n; kiln.settings.save(n); kiln.runtime.restart() }

    // The cards, as groups: one column on a phone, two side by side from ~760 dp (a tablet in
    // landscape), so nothing a person looks for is below the fold while two-thirds of it is empty.
    val models: @Composable () -> Unit = {
        val dl by kiln.phoneModel.download.state.collectAsState()
        // The image downloads the model on first use (#150): the card offers it, shows progress, or cancels.
        val fetchable = phoneStatus == PhoneModelStatus.Missing && kiln.phoneModel.downloadable
        val missing = phoneStatus == PhoneModelStatus.Missing && !fetchable
        SectionLabel("Models", first = true)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ModelCard(
                Icons.Outlined.Bolt, "Quick actions", PhoneModel.LABEL,
                // A build without the model can't turn it on: the switch shows off and dimmed, not on
                // beside "not in this build" (#132).
                dot = when { missing -> K.faint; fetchable -> if (dl is ModelDownloadState.Failed) K.bad else K.ember; else -> phoneDot(phoneStatus, s.phoneModel) },
                state = when { missing -> "not in this build"; fetchable -> downloadText(dl); else -> phoneText(phoneStatus, s.phoneModel) },
                modifier = Modifier.weight(1f),
                onClick = {
                    when {
                        fetchable -> if (kiln.phoneModel.download.running) kiln.phoneModel.download.cancel() else kiln.phoneModel.download.start()
                        !missing -> apply(s.copy(phoneModel = !s.phoneModel))
                    }
                },
            ) {
                if (fetchable) Text(if (kiln.phoneModel.download.running) "Cancel" else "Download", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                else Box(Modifier.alpha(if (missing) 0.4f else 1f)) { Switch(s.phoneModel && !missing) }
            }
            ModelCard(
                Icons.Outlined.AutoAwesome, "Main model", if (s.mainReady) s.label else "Not set up",
                dot = mainDot(status, s.mainReady), state = if (s.provider != "kiln-local") "DeepSeek" else if (s.cloud) "cloud" else "local", modifier = Modifier.weight(1f),
                onClick = { sheet = "model" },
            ) { Text(if (s.mainReady) "Change" else "Set up", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
    val agent: @Composable () -> Unit = {
        SectionLabel("Agent")
        Glass {
            // What the agent knows about the person and the skills it has come first (#116).
            ListRow(Icons.Outlined.Person, "About you", { sheet = "about" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (kiln.runtime.aboutYou().isBlank()) "Add" else "Set", color = K.dim, fontSize = 13.sp); Chevron()
                }
            }
            Divider()
            val skillCount = remember(sheet) { com.hejitech.kiln.core.skills.Skills.list(kiln.runtime.skillRoots()).size }
            ListRow(Icons.Outlined.School, "Skills", { sheet = "skills" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (skillCount == 0) "None yet" else "$skillCount", color = K.dim, fontSize = 13.sp); Chevron()
                }
            }
            Divider()
            val permDefault by kiln.permissionModes.default.collectAsState()
            ListRow(permDefault.icon(), "Permissions", { sheet = "permissions" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(permDefault.label, color = if (permDefault == com.hejitech.kiln.core.caps.PermissionMode.FULL) K.warn else K.dim, fontSize = 13.sp); Chevron()
                }
            }
            Divider()
            SubagentsRow(s) { apply(s.copy(subagents = !s.subagents)) }
            Divider()
            TerminalRow(s, kiln.terminal.installed) { apply(s.copy(terminal = !s.terminal)) }
            Divider()
            val conns by kiln.connectors.list.collectAsState()
            ListRow(Icons.Outlined.Cable, "Connectors", { sheet = "connectors" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(conns.count { it.enabled }.let { if (it == 0) "Add" else "$it on" }, color = K.dim, fontSize = 13.sp); Chevron()
                }
            }
        }
    }
    // Voice (decision #40): what happens after ✓, each a trade of time for better words.
    val voice: @Composable () -> Unit = {
        SectionLabel("Voice")
        Glass {
            val passes by kiln.dictation.passes.collectAsState()
            VoiceRow(
                "Listen again when you stop",
                "Reads the whole recording once more on the phone. Better words; about a second more for every 10 seconds you spoke.",
                true, passes.fullPass,
            ) { kiln.dictation.setPasses(passes.copy(fullPass = !passes.fullPass)) }
            Divider()
            val canTidy = s.mainReady
            VoiceRow(
                "Tidy with ${if (canTidy) s.label else "the main model"}",
                if (canTidy) "Your main model fixes misheard names and words before you send. Sends the words to it (${if (s.cloud) "in the cloud" else "on your computer"}); adds a round trip."
                else "Set up a main model to fix misheard names and words.",
                canTidy, passes.tidy,
            ) { kiln.dictation.setPasses(passes.copy(tidy = !passes.tidy)) }
            Divider()
            WakeRows(kiln)
        }
    }
    // first: at the top of the tablet's right column, level with "Models" (#124)
    val look: @Composable (first: Boolean) -> Unit = { first ->
        SectionLabel("Look", first = first)
        Glass {
            // Each a small Home in proportion, at most 220 dp wide (a tablet's row would stretch them flat).
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ThemeMode.entries.forEach { m -> ThemePreview(m, theme == m.name, Modifier.weight(1f, fill = false).widthIn(max = 220.dp)) { kiln.settings.setTheme(m.name) } }
            }
            Divider()
            MoodRow(OrigamiMood.of(mood)) { kiln.settings.setMood(it.id) }
            Divider()
            SizeRow()
        }
    }
    val phone: @Composable () -> Unit = {
        // Which of Android's default apps Origami is, then Origami's own phone line (#116).
        SectionLabel("Default apps")
        Glass {
            ListRow(Icons.Outlined.Home, "Home screen", if (isHome) null else requestHomeRole) {
                if (isHome) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Origami ", color = K.dim, fontSize = 13.sp); Icon(Icons.Outlined.Check, null, tint = K.ok, modifier = Modifier.size(15.dp))
                } else Text("Make Origami home", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Divider()
            RoleRows(kiln, resumes)
            val kbOn = remember(resumes) { com.hejitech.kiln.keyboard.KeyboardSetup.isDefault(context) }
            // On the image Origami Keyboard is the only keyboard (decision #55): nothing to choose.
            if (!com.hejitech.kiln.keyboard.KeyboardSetup.onlyKeyboard(context)) {
                ListRow(Icons.Outlined.Keyboard, "Keyboard", { com.hejitech.kiln.keyboard.KeyboardSetup.open(context) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (kbOn) "Origami" else "Choose", color = K.dim, fontSize = 13.sp); Chevron()
                    }
                }
                Divider()
            }
            val calling by kiln.calls.account.collectAsState()
            ListRow(Icons.Outlined.Call, "Calls by Origami", { sheet = "calls" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (calling.ready) calling.user else "Set up", color = K.dim, fontSize = 13.sp); Chevron()
                }
            }
        }
        SectionLabel("Home and lock screen")
        Glass {
            ListRow(Icons.Outlined.GridView, "Edit Home", onEditHome) { Chevron() }
            Divider()
            // The lock screen (decision #38): the ranked stack over Android's own lock.
            val lockOn by kiln.lock.enabled.collectAsState()
            val titles by kiln.lock.eventTitles.collectAsState()
            ListRow(Icons.Outlined.Lock, "Lock screen", { kiln.lock.setEnabled(!lockOn) }) { Switch(lockOn) }
            if (lockOn) {
                Divider()
                ListRow(Icons.Outlined.Event, "Show event titles while locked", { kiln.lock.setEventTitles(!titles) }) { Switch(titles) }
            }
        }
        SectionLabel("Agent runtime")
        Glass {
            ListRow(Icons.Outlined.ChatBubbleOutline, "New conversation", { kiln.runtime.newConversation(); restarted = true }) {
                if (restarted) Text("Started", color = K.dim, fontSize = 13.sp)
            }
            Divider()
            ListRow(Icons.Outlined.Terminal, "Runtime log", { sheet = "log" }) { Chevron() }
        }
    }
    val footer: @Composable () -> Unit = {
        Text("dsh $dsh", style = K.monoSmall.copy(color = K.faint, fontSize = 11.sp), modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 760.dp // the tablet in landscape; MainActivity sets the outer cap
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (wide) 28.dp else 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Wide screens: one centred block at most 1100 dp, so the cards never stretch flat.
                Column(Modifier.widthIn(max = if (wide) 1100.dp else 640.dp).fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).paper(Dp.Infinity).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = K.text, modifier = Modifier.size(19.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        LiveUse(kiln)
                    }
                    Text("Settings", color = K.text, fontSize = 38.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp, modifier = Modifier.padding(top = 12.dp))
                    Text("Origami ${BuildConfig.VERSION_NAME} on this phone", color = K.dim, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))

                    if (wide) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            Column(Modifier.weight(1f)) { models(); agent(); voice() }
                            Column(Modifier.weight(1f)) { look(true); phone() }
                        }
                    } else {
                        models(); agent(); voice(); look(false); phone()
                    }
                    footer()
                }
            }
        }

        when (sheet) {
            "model" -> GlassSheet(onClose = { sheet = null }) { ModelSheet(s) { n -> apply(n); sheet = null } }
            "connectors" -> GlassSheet(onClose = { sheet = null }) { ConnectorsSheet(kiln, onClose = { sheet = null }) { kiln.runtime.restart(); sheet = null } }
            "about" -> GlassSheet(onClose = { sheet = null }) { AboutYouSheet(kiln) { sheet = null } }
            "permissions" -> GlassSheet(onClose = { sheet = null }) {
                Text("Permissions", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("The default for new conversations. Change one conversation's from the input panel.", color = K.dim, fontSize = 13.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 4.dp))
                PermissionChoices(kiln.permissionModes.default.value, null) { kiln.permissionModes.setDefault(it); sheet = null }
            }
            "calls" -> GlassSheet(onClose = { sheet = null }) { CallsSheet(kiln.calls.account.value) { kiln.calls.save(it); sheet = null } }
            "skills" -> GlassSheet(onClose = { sheet = null }) { SkillsSheet(kiln) { sheet = null } }
            "log" -> GlassSheet(onClose = { sheet = null }) {
                Text("Runtime log", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
                Text(
                    kiln.runtime.tail(80) + "\n\n— on-phone model —\n" + kiln.phoneModel.tail(30),
                    style = K.monoSmall.copy(fontSize = 10.sp, color = K.dim),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).clip(RoundedCornerShape(14.dp)).background(K.text.copy(alpha = 0.05f))
                        .verticalScroll(rememberScrollState(Int.MAX_VALUE)).padding(12.dp),
                )
            }
        }
    }
}

/**
 * The other default-app roles (decision #98): phone, messages, assistant. Each row shows whether
 * Origami holds it and, if not, asks Android to make it the default (the assistant: Android's own
 * settings, it has no request sheet). Only roles this device offers (a Wi-Fi tablet has no phone).
 */
@Composable
private fun RoleRows(kiln: Kiln, resumes: Int) {
    val context = LocalContext.current
    val powers by kiln.powers.now.collectAsState()
    LaunchedEffect(resumes) { kiln.powers.refresh() }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { kiln.powers.refresh() }
    val rows = listOf(
        Triple(com.hejitech.kiln.core.platform.Role.DIALER, Icons.Outlined.Call, "Phone"),
        Triple(com.hejitech.kiln.core.platform.Role.SMS, Icons.Outlined.ChatBubbleOutline, "Messages"),
        Triple(com.hejitech.kiln.core.platform.Role.ASSISTANT, Icons.Outlined.AutoAwesome, "Digital assistant"),
    ).filter { it.first in powers.offered }
    rows.forEach { (role, icon, title) ->
        val held = powers.holds(role)
        // Held: the row opens what Origami does there (texts; the dial pad).
        val open: (() -> Unit)? = when {
            !held -> ({ com.hejitech.kiln.platform.PhonePowers.request(context, role)?.let { launcher.launch(it) } })
            role == com.hejitech.kiln.core.platform.Role.SMS -> ({ context.startActivity(android.content.Intent(context, com.hejitech.kiln.messages.MessagesActivity::class.java)) })
            role == com.hejitech.kiln.core.platform.Role.DIALER -> ({ context.startActivity(android.content.Intent(context, com.hejitech.kiln.phone.DialActivity::class.java)) })
            else -> null
        }
        ListRow(icon, title, open) {
            if (held) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Origami ", color = K.dim, fontSize = 13.sp); Icon(Icons.Outlined.Check, null, tint = K.ok, modifier = Modifier.size(15.dp))
            } else Text("Use Origami", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Divider()
    }
}

/** The main model: DeepSeek or your own OpenAI-compatible endpoint, then Save and restart the agent. */
@Composable
private fun ModelSheet(initial: ModelSettings, onSave: (ModelSettings) -> Unit) {
    var s by remember { mutableStateOf(initial) }
    Text("Main model", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    Text("Builds plugins and takes anything the phone model hands off.", color = K.dim, fontSize = 13.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
    Provider("DeepSeek", "Fast, cheap, needs a key", s.provider == "deepseek-official") { s = s.copy(provider = "deepseek-official") }
    Spacer(Modifier.height(8.dp))
    Provider("Your own model", "Ollama or any OpenAI-compatible …/v1", s.provider == "kiln-local") { s = s.copy(provider = "kiln-local") }
    if (s.provider == "deepseek-official") {
        GlassField("DeepSeek API key", s.deepseekKey, secret = true, placeholder = "sk-…") { s = s.copy(deepseekKey = it) }
        GlassField("Model", s.model) { s = s.copy(model = it) }
    } else {
        GlassField("Endpoint", s.localUrl) { s = s.copy(localUrl = it) }
        GlassField("Model", s.localModel) { s = s.copy(localModel = it) }
        GlassField("API key · optional", s.localKey, secret = true, placeholder = "None") { s = s.copy(localKey = it) }
    }
    Text(
        "Save and restart the agent", color = K.onEmber, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.padding(top = 16.dp).fillMaxWidth().clip(CircleShape).background(K.ember).clickable { onSave(s) }.padding(vertical = 13.dp),
    )
    Text("Keys stay on this phone, encrypted.", color = K.faint, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
}

/**
 * The internet calling (SIP) account Origami places its own calls with (decision #93): any
 * provider that gives SIP credentials. The password is the person's to type; it stays encrypted.
 */
@Composable
private fun CallsSheet(initial: com.hejitech.kiln.broker.CallingAccount, onSave: (com.hejitech.kiln.broker.CallingAccount) -> Unit) {
    var a by remember { mutableStateOf(initial) }
    Text("Calls by Origami", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    Text(
        "Origami can call a business for you and hold the conversation: it says it's an AI assistant, and asks you before every call. " +
            "It calls over the internet, with an account from any SIP calling provider.",
        color = K.dim, fontSize = 13.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
    )
    GlassField("Server", a.server, placeholder = "sip.example.com") { a = a.copy(server = it) }
    GlassField("User name", a.user) { a = a.copy(user = it) }
    GlassField("Password", a.password, secret = true) { a = a.copy(password = it) }
    GlassField("Your name · said on calls", a.callerName, placeholder = "\"an AI assistant calling for …\"") { a = a.copy(callerName = it) }
    GlassField("Sign-in name · if different", a.authUser, placeholder = "Same as user name") { a = a.copy(authUser = it) }
    GlassField("Port", a.port.toString()) { v -> v.toIntOrNull()?.let { a = a.copy(port = it.coerceIn(1, 65535)) } }
    Text(
        "Save", color = K.onEmber, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.padding(top = 16.dp).fillMaxWidth().clip(CircleShape).background(K.ember).clickable { onSave(a) }.padding(vertical = 13.dp),
    )
    Text("The password stays on this phone, encrypted.", color = K.faint, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
}

@Composable
private fun ModelCard(
    icon: ImageVector, kind: String, value: String, dot: Color, state: String, modifier: Modifier,
    onClick: () -> Unit, end: @Composable () -> Unit,
) {
    Column(modifier.paper(16.dp).clickable(onClick = onClick).padding(14.dp)) {
        Icon(icon, null, tint = K.ember, modifier = Modifier.size(20.dp))
        Text(kind, color = K.dim, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))
        Text(value, color = K.text, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
            Text(" $state", color = K.dim, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            end()
        }
    }
}

@Composable
private fun MoodRow(active: OrigamiMood, onPick: (OrigamiMood) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text("Mood", color = K.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text("Accent & architectural paper tone across the OS and plugins.", color = K.dim, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.recessed).border(1.dp, K.line, RoundedCornerShape(10.dp)).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            OrigamiMood.entries.forEach { m ->
                val selected = m == active
                val dotColor = when (m) {
                    OrigamiMood.Mono -> Color(0xFFFF4526)
                    OrigamiMood.Cobalt -> Color(0xFF2563EB)
                    OrigamiMood.Jade -> Color(0xFF0F766E)
                }
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) K.panel else Color.Transparent)
                        .then(if (selected) Modifier.border(1.dp, K.line, RoundedCornerShape(7.dp)) else Modifier)
                        .clickable { onPick(m) }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                    Text(
                        " ${m.label}",
                        color = if (selected) K.text else K.dim,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** A tiny phone screen in Origami's Studio Light and Obsidian Dark colors; System splits diagonally. */
@Composable
private fun ThemePreview(m: ThemeMode, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val light = OrigamiTokens.Light.canvas to OrigamiTokens.Light.sheet
    val dark = OrigamiTokens.Dark.canvas to OrigamiTokens.Dark.lifted
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.5f)
                .border(2.dp, if (selected) K.ember else K.line, RoundedCornerShape(14.dp))
                .padding(4.dp).clip(RoundedCornerShape(10.dp)),
        ) {
            when (m) {
                ThemeMode.Light -> MiniHome(light)
                ThemeMode.Dark -> MiniHome(dark)
                // A light Home and a dark one, split on the diagonal.
                ThemeMode.System -> { MiniHome(light); Box(Modifier.fillMaxSize().clip(DiagonalHalf)) { MiniHome(dark) } }
            }
        }
        Text(m.label, color = if (selected) K.text else K.dim, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
    }
}

/** Home in miniature: the clock, two cards, the ask bar with its mic. */
@Composable
private fun MiniHome(colors: Pair<Color, Color>) {
    val (bg, bar) = colors
    Column(Modifier.fillMaxSize().background(bg).padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth(0.38f).height(9.dp).clip(RoundedCornerShape(3.dp)).background(bar))
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(bar))
            Box(Modifier.weight(1.4f).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(bar))
        }
        Row(
            Modifier.fillMaxWidth().height(15.dp).clip(RoundedCornerShape(8.dp)).background(bar).padding(end = 3.dp),
            horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
        ) { Box(Modifier.size(10.dp).clip(CircleShape).background(K.ember)) }
    }
}

/** The lower-right triangle, corner to corner. */
private val DiagonalHalf = androidx.compose.foundation.shape.GenericShape { size, _ ->
    moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close()
}

@Composable
private fun Glass(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().paper(16.dp)) { content() }
}

@Composable
private fun ListRow(icon: ImageVector, title: String, onClick: (() -> Unit)?, end: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = K.ember, modifier = Modifier.size(19.dp))
        Text(title, color = K.text, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 12.dp))
        end()
    }
}

/**
 * Subagents: the agent may hand parts of a task to helper agents (dsh's subagent tools, decision #29).
 * Only with a cloud main model: small local models loop on these tools, so the switch is greyed out.
 */
@Composable
private fun SubagentsRow(s: ModelSettings, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().then(if (s.cloud) Modifier.clickable(onClick = onToggle) else Modifier).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.AccountTree, null, tint = if (s.cloud) K.ember else K.faint, modifier = Modifier.size(19.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 10.dp)) {
            Text("Subagents", color = if (s.cloud) K.text else K.dim, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            Text(
                if (s.cloud) "The agent can hand parts of a task to helper agents that work at the same time. Uses more of your model's tokens."
                else "Needs a cloud main model: small local models get lost in them.",
                color = K.dim, fontSize = 12.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(Modifier.alpha(if (s.cloud) 1f else 0.4f)) { Switch(s.subagentsOn) }
    }
}

/**
 * Terminal: the agent's Alpine Linux in Origami Terminal, a separate app with its own Linux user
 * (decision #30). Greyed out until that app is installed.
 */
@Composable
private fun TerminalRow(s: ModelSettings, installed: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().then(if (installed) Modifier.clickable(onClick = onToggle) else Modifier).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Terminal, null, tint = if (installed) K.ember else K.faint, modifier = Modifier.size(19.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 10.dp)) {
            Text("Terminal", color = if (installed) K.text else K.dim, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            Text(
                if (installed) "Linux for the agent, in its own sandbox app: it can install and run programs, but can't reach your texts, contacts, calls, camera or Origami's files."
                else "Install Origami Terminal, a separate app, to give the agent a Linux terminal.",
                color = K.dim, fontSize = 12.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(Modifier.alpha(if (installed) 1f else 0.4f)) { Switch(installed && s.terminal) }
    }
}

@Composable
private fun VoiceRow(title: String, note: String, available: Boolean, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().then(if (available) Modifier.clickable(onClick = onToggle) else Modifier).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = if (available) K.text else K.dim, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            Text(note, color = K.dim, fontSize = 12.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Box(Modifier.alpha(if (available) 1f else 0.4f)) { Switch(available && on) }
    }
}

/** A group's heading above its card, the same everywhere (the first one sits closer to the title). */
@Composable
private fun SectionLabel(text: String, first: Boolean = false) =
    Text(text, color = K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp,
        modifier = Modifier.padding(start = 6.dp, top = if (first) 10.dp else 22.dp, bottom = 8.dp))

@Composable private fun Divider() = Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(K.line.copy(alpha = 0.5f)))
@Composable private fun Chevron() = Icon(Icons.Outlined.ChevronRight, null, tint = K.faint, modifier = Modifier.size(18.dp))

@Composable
private fun Provider(title: String, sub: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (on) K.ember.copy(alpha = 0.08f) else Color.Transparent)
            .border(1.5.dp, if (on) K.ember else K.line, RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape).border(if (on) 6.dp else 2.dp, if (on) K.ember else K.faint, CircleShape))
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(sub, color = K.dim, fontSize = 12.5.sp)
        }
    }
}

@Composable
internal fun GlassField(label: String, value: String, secret: Boolean = false, placeholder: String = "", onChange: (String) -> Unit) {
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(K.text.copy(alpha = 0.05f)).padding(horizontal = 14.dp, vertical = 9.dp)) {
        Text(label, color = K.dim, fontSize = 11.5.sp)
        Box {
            if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, color = K.faint, fontSize = 15.sp)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(color = K.text, fontSize = 15.sp), cursorBrush = SolidColor(K.ember),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** A sheet over Settings in Home's sheet colors; drag the handle down, tap outside or Back to close. */
@Composable
internal fun GlassSheet(onClose: () -> Unit, content: @Composable () -> Unit) {
    // Drawn by SheetLayer.Host at the shell's root, not here: the screen that opens a sheet may be a
    // centred column inside the system bars, and the shade has to cover the whole screen.
    val entry = remember { SheetLayer.Entry() }
    entry.body = { GlassSheetBody(onClose, content) }
    androidx.compose.runtime.DisposableEffect(entry) {
        SheetLayer.open.add(entry)
        onDispose { SheetLayer.open.remove(entry) }
    }
}

/** Where [GlassSheet]s are drawn: above the shell, under the approval sheet (MainActivity). */
internal object SheetLayer {
    class Entry { var body: @Composable () -> Unit by mutableStateOf({}) }
    val open = androidx.compose.runtime.mutableStateListOf<Entry>()

    @Composable
    fun Host() = open.toList().forEach { e -> androidx.compose.runtime.key(e) { e.body() } }
}

@Composable
private fun GlassSheetBody(onClose: () -> Unit, content: @Composable () -> Unit) {
    var drag by remember { mutableFloatStateOf(0f) }
    val closeAt = with(LocalDensity.current) { 120.dp.toPx() }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(K.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        OrigamiSheetUnfold(Modifier.align(Alignment.BottomCenter)) {
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().offset { IntOffset(0, drag.roundToInt()) }
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(K.overlay)
                    .border(1.dp, K.lineStrong, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .navigationBarsPadding().imePadding().padding(horizontal = 18.dp).padding(bottom = 18.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(28.dp).pointerInput(Unit) {
                        detectVerticalDragGestures(onDragEnd = { if (drag > closeAt) onClose(); drag = 0f }, onDragCancel = { drag = 0f }) { _, dy -> drag = (drag + dy).coerceAtLeast(0f) }
                    },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(K.dim.copy(alpha = 0.35f))) }
                content()
            }
        }
    }
}

private fun downloadText(d: ModelDownloadState) = when (d) {
    is ModelDownloadState.Downloading -> "downloading ${d.percent}%"
    ModelDownloadState.Checking -> "checking"
    is ModelDownloadState.Failed -> "download failed"
    else -> com.hejitech.kiln.core.models.PhoneModelSource.sizeLabel()
}

private fun phoneDot(p: PhoneModelStatus, on: Boolean) = when {
    !on -> K.faint
    p == PhoneModelStatus.Ready -> K.ok
    p is PhoneModelStatus.Failed || p == PhoneModelStatus.Missing -> K.bad
    else -> K.ember
}

private fun phoneText(p: PhoneModelStatus, on: Boolean) = if (!on) "off" else when (p) {
    PhoneModelStatus.Ready -> "ready"
    PhoneModelStatus.Starting -> "loading"
    PhoneModelStatus.Warming -> "warming up"
    PhoneModelStatus.Missing -> "not in this build"
    is PhoneModelStatus.Failed -> "failed"
    PhoneModelStatus.Off -> "starting"
}

private fun mainDot(st: RuntimeStatus, ready: Boolean) = when {
    !ready -> K.faint
    st == RuntimeStatus.Ready || st == RuntimeStatus.Working -> K.ok
    st is RuntimeStatus.Failed -> K.bad
    else -> K.ember
}

/**
 * Connectors: the person's own MCP servers (decision #31). Each is checked when the sheet opens;
 * the agent gets the ones that answer when its next conversation starts (the button restarts it).
 */
@Composable
private fun ConnectorsSheet(kiln: Kiln, onClose: () -> Unit, onRestart: () -> Unit) {
    val list by kiln.connectors.list.collectAsState()
    val status by kiln.connectors.status.collectAsState()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var changed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { list.forEach { c -> launch { kiln.connectors.check(c.id) } } }

    Text("Connectors", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    Text("Your own MCP servers: their tools join the agent's when it starts a conversation.", color = K.dim, fontSize = 13.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
    Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
        list.forEach { c ->
            val st = status[c.id] ?: ConnectorStatus(ConnectorStatus.State.Unknown)
            val (dot, line) = when (st.state) {
                ConnectorStatus.State.Ready -> K.ok to "Ready · ${st.tools} tools" + if (c.oauth != null) " · signed in" else ""
                ConnectorStatus.State.NeedsSignIn -> K.warn to "Needs you to sign in"
                ConnectorStatus.State.Unreachable -> K.bad to "Not answering: ${st.detail}"
                ConnectorStatus.State.Checking -> K.faint to "Checking…"
                ConnectorStatus.State.Unknown -> K.faint to "Not checked"
            }
            Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(K.text.copy(alpha = 0.05f)).padding(horizontal = 14.dp, vertical = 11.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name, color = K.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(c.url, color = K.faint, fontSize = 11.5.sp, maxLines = 1)
                    }
                    Box(Modifier.clickable { kiln.connectors.setEnabled(c.id, !c.enabled); changed = true }) { Switch(c.enabled) }
                }
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                    Text(line, color = K.dim, fontSize = 12.5.sp, maxLines = 2, modifier = Modifier.weight(1f).padding(start = 6.dp))
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    val action: @Composable (String, () -> Unit) -> Unit = { label, go ->
                        Text(label, color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = go).padding(vertical = 4.dp))
                    }
                    if (c.oauth != null) action("Sign out") { kiln.connectors.signOut(c.id); changed = true; scope.launch { kiln.connectors.check(c.id) } }
                    else if (st.state == ConnectorStatus.State.NeedsSignIn) action("Sign in") {
                        message = "Finish signing in in the browser…"
                        scope.launch { message = kiln.connectors.signIn(c.id) ?: "Signed in to ${c.name}."; changed = true }
                    }
                    action("Check") { scope.launch { kiln.connectors.check(c.id) } }
                    action("Remove") { kiln.connectors.remove(c.id); changed = true }
                }
            }
        }
        Text("Add a connector", color = K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
        GlassField("Name", name, placeholder = "Linear") { name = it }
        GlassField("Server URL (Streamable HTTP)", url, placeholder = "https://mcp.example.com/mcp") { url = it }
        GlassField("Token · optional", token, secret = true, placeholder = "None, or sign in after adding") { token = it }
        val valid = url.trim().startsWith("https://") || url.trim().startsWith("http://")
        Text(
            "Add", color = if (valid) K.ember else K.faint, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(CircleShape).background(K.text.copy(alpha = 0.06f))
                .then(if (valid) Modifier.clickable {
                    val c = kiln.connectors.add(name.ifBlank { runCatching { java.net.URL(url.trim()).host }.getOrDefault("") }, url, token)
                    name = ""; url = ""; token = ""; changed = true
                    scope.launch { kiln.connectors.check(c.id) }
                } else Modifier).padding(vertical = 11.dp),
        )
    }
    message?.let { Text(it, color = K.dim, fontSize = 12.5.sp, modifier = Modifier.padding(top = 10.dp)) }
    Text(
        if (changed) "Restart the agent with these" else "Done", color = if (changed) K.onEmber else K.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(CircleShape).background(if (changed) K.ember else K.text.copy(alpha = 0.06f))
            .clickable { if (changed) onRestart() else onClose() }.padding(vertical = 13.dp),
    )
    Text("Tokens stay on this phone, encrypted. The agent sees each tool as mcp__<connector>__<tool>.", color = K.faint, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
}

/** "Hey Ori" (decision #44): the switch, what the listener is doing, and its knobs once it's on. */
@Composable
private fun WakeRows(kiln: Kiln) {
    val w by kiln.wake.settings.collectAsState()
    val status by kiln.wake.status.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val available = kiln.wake.available
    fun set(n: com.hejitech.kiln.wake.WakeSettings) { scope.launch { kiln.wake.set(n) } }
    val state = when (val st = status) {
        com.hejitech.kiln.wake.WakeStatus.Listening -> "Listening now."
        is com.hejitech.kiln.wake.WakeStatus.Paused -> "Paused: ${st.why}."
        is com.hejitech.kiln.wake.WakeStatus.Unavailable -> st.why + "."
        com.hejitech.kiln.wake.WakeStatus.Off -> null
    }
    VoiceRow(
        "Listen for \"hey Ori\"",
        if (!available) "This build doesn't have the \"hey Ori\" model yet."
        else listOfNotNull(
            "Say \"hey Ori\" and what you need; it sends when you stop. Heard only on this device, at some cost in battery.",
            if (w.enabled) state else null,
        ).joinToString(" "),
        available, w.enabled,
    ) { set(w.copy(enabled = !w.enabled)) }
    if (!w.enabled || !available) return
    Divider()
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text("Sensitivity", color = K.text, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            Text("Higher hears you from further away, and wakes by mistake more often.", color = K.dim, fontSize = 12.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Row(Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, K.line, RoundedCornerShape(12.dp))) {
            com.hejitech.kiln.core.wake.WakeSensitivity.entries.forEach { e ->
                val on = w.sensitivity == e
                Text(
                    e.label, color = if (on) K.onEmber else K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.background(if (on) K.ember else Color.Transparent).clickable { set(w.copy(sensitivity = e)) }.padding(horizontal = 11.dp, vertical = 7.dp),
                )
            }
        }
    }
    Divider()
    VoiceRow("While locked", "Also listen on the lock screen. The answer shows once you unlock.", true, w.whileLocked) { set(w.copy(whileLocked = !w.whileLocked)) }
    Divider()
    VoiceRow("Only while charging", "Saves battery: listens only when plugged in, like a tablet on its stand.", true, w.onlyCharging) { set(w.copy(onlyCharging = !w.onlyCharging)) }
    Divider()
    VoiceRow("Double-check the words", "The speech model confirms it heard \"hey Ori\" before waking. Fewer mistakes, a moment slower.", true, w.doubleCheck) { set(w.copy(doubleCheck = !w.doubleCheck)) }
}

/**
 * About you (decision #51): what the agent should always know, dsh's user-global AGENTS.md in its
 * home. dsh reads it with the workspace's AGENTS.md when a conversation starts.
 */
@Composable
private fun AboutYouSheet(kiln: Kiln, onClose: () -> Unit) {
    var text by remember { mutableStateOf(kiln.runtime.aboutYou()) }
    Text("About you", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    Text(
        "What Origami should always know: your name, how you like answers, people and places that matter. New conversations read it.",
        color = K.dim, fontSize = 13.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
    )
    Box(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 340.dp).clip(RoundedCornerShape(14.dp)).background(K.panel).padding(14.dp)) {
        if (text.isEmpty()) Text("I'm Sam. Keep replies short. My partner is Alex; \"home\" means 12 Elm St.", color = K.faint, fontSize = 15.sp)
        androidx.compose.foundation.text.BasicTextField(
            value = text, onValueChange = { text = it },
            textStyle = androidx.compose.ui.text.TextStyle(color = K.text, fontSize = 15.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(K.ember),
            // Fills the box, so a tap anywhere in it starts typing.
            modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp).verticalScroll(rememberScrollState()),
        )
    }
    Text(
        "Save", color = K.onEmber, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(CircleShape).background(K.ember)
            .clickable { kiln.runtime.setAboutYou(text); onClose() }.padding(vertical = 13.dp),
    )
    Text("Stays on this device. Only the main model reads it.", color = K.faint, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
}

/**
 * Skills (decision #51): know-how dsh loads when a task calls for it (its skill tool). The agent
 * writes them when asked to learn something; here the person sees and removes them.
 */
@Composable
private fun SkillsSheet(kiln: Kiln, onClose: () -> Unit) {
    var version by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val skills = remember(version) { com.hejitech.kiln.core.skills.Skills.list(kiln.runtime.skillRoots()) }
    Text("Skills", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    Text(
        "Know-how the agent loads when a task needs it. Ask it to \"learn how I like X\" and it writes one.",
        color = K.dim, fontSize = 13.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
    )
    if (skills.isEmpty()) Text("No skills yet.", color = K.dim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
    Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
        skills.forEach { sk ->
            Row(
                Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(K.panel).padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(sk.name, color = K.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    if (sk.description.isNotEmpty()) Text(sk.description, color = K.dim, fontSize = 12.5.sp, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Text("Remove", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { sk.dir.deleteRecursively(); version++ }.padding(6.dp))
            }
        }
    }
    Text(
        "Done", color = K.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(CircleShape).background(K.panel).clickable(onClick = onClose).padding(vertical = 13.dp),
    )
}

/** Settings → Look → Size: drag to preview the number, let go to apply (the screen re-lays out). */
@Composable
private fun SizeRow() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val applied by UiScale.value.collectAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: applied
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Size", color = K.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text("${Math.round(shown * 100)}%", color = K.dim, fontSize = 15.sp)
            if (applied != 1f) Text("Reset", color = K.ember, fontSize = 15.sp,
                modifier = Modifier.padding(start = 14.dp).clickable { dragging = null; UiScale.set(ctx, 1f) })
        }
        Text("Smaller fits more on each screen.", color = K.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Text("A", color = K.dim, fontSize = 13.sp)
            androidx.compose.material3.Slider(
                value = shown, onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { UiScale.set(ctx, it) }; dragging = null },
                valueRange = UiScale.MIN..UiScale.MAX, steps = 7,
                colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = K.ember, activeTrackColor = K.ember, inactiveTrackColor = K.line,
                    activeTickColor = K.bg.copy(alpha = 0.6f), inactiveTickColor = K.dim.copy(alpha = 0.5f)),
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            Text("A", color = K.dim, fontSize = 19.sp)
        }
    }
}
