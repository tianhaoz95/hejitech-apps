package com.hejitech.kiln.ui

import android.app.role.RoleManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.hejitech.kiln.BuildConfig
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.runtime.ModelSettings
import com.hejitech.kiln.runtime.PhoneModel
import com.hejitech.kiln.runtime.PhoneModelStatus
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
    val phoneStatus by kiln.phoneModel.status.collectAsState()
    val status by kiln.runtime.status.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { resumes++; onPauseOrDispose {} }
    val isHome = remember(resumes) { context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true }
    val dsh = remember { runCatching { java.io.File(kiln.runtime.runtimeDir, "runtime.version").readText().trim() }.getOrDefault("not installed") }
    val apply: (ModelSettings) -> Unit = { n -> s = n; kiln.settings.save(n); kiln.runtime.restart() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(glass).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = K.text, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.weight(1f))
                LiveUse(kiln)
            }
            Text("Settings", color = K.text, fontSize = 38.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp, modifier = Modifier.padding(top = 12.dp))
            Text("Kiln ${BuildConfig.VERSION_NAME} on this phone", color = K.dim, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ModelCard(
                    Icons.Outlined.Bolt, "Quick actions", PhoneModel.LABEL,
                    dot = phoneDot(phoneStatus, s.phoneModel), state = phoneText(phoneStatus, s.phoneModel), modifier = Modifier.weight(1f),
                    onClick = { apply(s.copy(phoneModel = !s.phoneModel)) },
                ) { Switch(s.phoneModel) }
                ModelCard(
                    Icons.Outlined.AutoAwesome, "Main model", if (s.mainReady) s.label else "Not set up",
                    dot = mainDot(status, s.mainReady), state = if (s.provider == "kiln-local") "local" else "DeepSeek", modifier = Modifier.weight(1f),
                    onClick = { sheet = "model" },
                ) { Text(if (s.mainReady) "Change" else "Set up", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }

            Glass(Modifier.padding(top = 14.dp)) {
                Text("Look", color = K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp, top = 12.dp))
                Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeMode.entries.forEach { m -> ThemePreview(m, theme == m.name, Modifier.weight(1f)) { kiln.settings.setTheme(m.name) } }
                }
            }

            Glass(Modifier.padding(top = 14.dp)) {
                ListRow(Icons.Outlined.Home, "Home screen", if (isHome) null else requestHomeRole) {
                    if (isHome) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Kiln ", color = K.dim, fontSize = 13.sp); Icon(Icons.Outlined.Check, null, tint = K.ok, modifier = Modifier.size(15.dp))
                    } else Text("Make Kiln home", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Divider()
                ListRow(Icons.Outlined.GridView, "Edit Home", onEditHome) { Chevron() }
                Divider()
                ListRow(Icons.Outlined.ChatBubbleOutline, "New conversation", { kiln.runtime.newConversation(); restarted = true }) {
                    if (restarted) Text("Started", color = K.dim, fontSize = 13.sp)
                }
                Divider()
                ListRow(Icons.Outlined.Terminal, "Runtime log", { sheet = "log" }) { Chevron() }
            }
            Text("dsh $dsh", style = K.monoSmall.copy(color = K.faint, fontSize = 11.sp), modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }

        when (sheet) {
            "model" -> GlassSheet(onClose = { sheet = null }) { ModelSheet(s) { n -> apply(n); sheet = null } }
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

@Composable
private fun ModelCard(
    icon: ImageVector, kind: String, value: String, dot: Color, state: String, modifier: Modifier,
    onClick: () -> Unit, end: @Composable () -> Unit,
) {
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(glass).clickable(onClick = onClick).padding(14.dp)) {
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

/** A tiny phone screen in the theme's colors; System is half light, half dark. */
@Composable
private fun ThemePreview(m: ThemeMode, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val light = Color(0xFFF4EEE7) to Color.White
    val dark = Color(0xFF17181B) to Color(0xFF2A2C31)
    val (bg, bar) = when (m) {
        ThemeMode.Light -> SolidColor(light.first) to SolidColor(light.second)
        ThemeMode.Dark -> SolidColor(dark.first) to SolidColor(dark.second)
        ThemeMode.System -> Brush.horizontalGradient(0.5f to light.first, 0.5f to dark.first) to Brush.horizontalGradient(0.5f to light.second, 0.5f to dark.second)
    }
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(12.dp)).background(bg)
                .border(2.dp, if (selected) K.ember else Color.Transparent, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.fillMaxWidth(0.55f).height(13.dp).clip(RoundedCornerShape(4.dp)).background(bar))
            Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(4.dp)).background(bar))
            Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(4.dp)).background(bar))
        }
        Text(m.label, color = if (selected) K.text else K.dim, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Glass(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(glass)) { content() }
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
private fun GlassField(label: String, value: String, secret: Boolean = false, placeholder: String = "", onChange: (String) -> Unit) {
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
private fun GlassSheet(onClose: () -> Unit, content: @Composable () -> Unit) {
    var drag by remember { mutableFloatStateOf(0f) }
    val closeAt = with(LocalDensity.current) { 120.dp.toPx() }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().offset { IntOffset(0, drag.roundToInt()) }
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(if (K.palette.dark) Color(0xFF1C1E22) else Color(0xFFFBF8F4))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding().imePadding().padding(horizontal = 18.dp).padding(bottom = 18.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(28.dp).pointerInput(Unit) {
                    detectVerticalDragGestures(onDragEnd = { if (drag > closeAt) onClose(); drag = 0f }, onDragCancel = { drag = 0f }) { _, dy -> drag = (drag + dy).coerceAtLeast(0f) }
                },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(K.dim.copy(alpha = 0.4f))) }
            content()
        }
    }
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
