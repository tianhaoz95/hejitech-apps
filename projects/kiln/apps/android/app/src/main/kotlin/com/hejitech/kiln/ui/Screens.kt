package com.hejitech.kiln.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.BuildConfig
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.plugins.PluginState
import com.hejitech.kiln.runtime.ModelSettings
import com.hejitech.kiln.runtime.PhoneModel
import com.hejitech.kiln.runtime.PhoneModelStatus
import java.text.DateFormat
import java.util.Date

/** The plugins the agent built: Kiln's answer to an app drawer. */
@Composable
fun PluginsScreen(kiln: Kiln, onOpen: (String) -> Unit) {
    var refresh by remember { mutableIntStateOf(0) }
    val plugins = remember(refresh) { kiln.store.list().filter { it.currentVersion != null } }
    var details by remember { mutableStateOf<PluginState?>(null) }
    if (plugins.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Nothing built yet", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Ask the agent for something you'll come back to (a timer, a list, a tracker) and it lands here.", color = K.dim, modifier = Modifier.padding(top = 6.dp))
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(3), contentPadding = PaddingValues(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(plugins, key = { it.id }) { p ->
                val m = p.currentVersion!!.manifest
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp)).clickable { onOpen(p.id) }.padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(K.panel).border(1.dp, K.line, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                        Text(m.icon, fontSize = 34.sp)
                    }
                    Text(m.name, color = K.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                    Text("details", style = K.monoSmall.copy(fontSize = 10.sp), modifier = Modifier.clickable { details = p }.padding(2.dp))
                }
            }
        }
        details?.let { p ->
            PluginDetails(p, onClose = { details = null }, onRollback = { v -> kiln.store.rollback(p.id, v); details = null; refresh++ },
                onRemove = { kiln.store.remove(p.id); kiln.home.forget(p.id); details = null; refresh++ })
        }
    }
}

@Composable
private fun PluginDetails(p: PluginState, onClose: () -> Unit, onRollback: (Int) -> Unit, onRemove: () -> Unit) {
    val cur = p.currentVersion!!
    Box(Modifier.fillMaxSize().background(K.scrim).clickable(onClick = onClose), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(18.dp)).background(K.panel).clickable(enabled = false) {}.padding(18.dp)) {
            Text("${cur.manifest.icon}  ${cur.manifest.name}", color = K.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            if (cur.manifest.description.isNotBlank()) Text(cur.manifest.description, color = K.dim, modifier = Modifier.padding(top = 4.dp))
            Text("CAN", style = K.monoSmall, modifier = Modifier.padding(top = 14.dp))
            if (cur.approved.isEmpty()) Text("Nothing: no access to your phone or data", color = K.text, fontSize = 14.sp)
            cur.approved.forEach { Text("· " + Capabilities.describe(it), color = K.text, fontSize = 14.sp) }
            Text("VERSIONS", style = K.monoSmall, modifier = Modifier.padding(top = 14.dp))
            p.versions.sortedByDescending { it.version }.forEach { v ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "v${v.version}  " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(v.createdAt)),
                        color = if (v.version == p.current) K.ember else K.text, fontFamily = K.mono, fontSize = 13.sp, modifier = Modifier.weight(1f),
                    )
                    when {
                        v.version == p.current -> Text("running", style = K.monoSmall)
                        v.approved.isNotEmpty() || v.manifest.capabilities.isEmpty() -> Text("run this", color = K.ember, fontFamily = K.mono, fontSize = 12.sp, modifier = Modifier.clickable { onRollback(v.version) })
                        else -> Text("not approved", style = K.monoSmall)
                    }
                }
            }
            Text("Remove", color = K.bad, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp).clickable(onClick = onRemove))
        }
    }
}

/** Everything the broker did, newest first: who, what, and whether it was allowed. */
@Composable
fun ActivityScreen(kiln: Kiln) {
    val entries by kiln.audit.entries.collectAsState()
    if (entries.isEmpty()) {
        Text("Nothing yet. Every use of the phone's hardware and your data shows up here.", color = K.dim, modifier = Modifier.padding(24.dp))
        return
    }
    val fmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(entries.take(300)) { e ->
            val color = when {
                e.outcome == "denied" || e.outcome == "asked-denied" -> K.bad
                e.outcome == "failed" -> K.warn
                else -> K.ok
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.panel).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmt.format(Date(e.at)), style = K.monoSmall)
                    Spacer(Modifier.width(8.dp))
                    Text(e.caller, color = K.text, fontFamily = K.mono, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(e.outcome, color = color, fontFamily = K.mono, fontSize = 11.sp)
                }
                Text(e.summary, color = K.text, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                Text(e.grant, style = K.monoSmall)
            }
        }
    }
}

@Composable
fun SettingsScreen(kiln: Kiln, requestHomeRole: () -> Unit) {
    var s by remember { mutableStateOf(kiln.settings.load()) }
    var saved by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    val theme by kiln.settings.theme.collectAsState()
    val phoneStatus by kiln.phoneModel.status.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Section("APPEARANCE")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m -> Choice(m.label, theme == m.name) { kiln.settings.setTheme(m.name) } }
        }

        Section("ON THIS PHONE")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Quick actions on the phone's own model", color = K.text, fontSize = 15.sp)
                Text(
                    "${PhoneModel.LABEL}, bundled with Kiln. Torch, alarms, messages, battery and other phone actions in a second or two, " +
                        "offline. Building plugins goes to the main model below.",
                    color = K.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Choice(if (s.phoneModel) "On" else "Off", s.phoneModel) { s = s.copy(phoneModel = !s.phoneModel); saved = false }
        }
        Text(phoneStatusText(phoneStatus), style = K.monoSmall, modifier = Modifier.padding(top = 6.dp))

        Section("MAIN MODEL")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("DeepSeek", s.provider == "deepseek-official") { s = s.copy(provider = "deepseek-official"); saved = false }
            Choice("Local / OpenAI-compatible", s.provider == "kiln-local") { s = s.copy(provider = "kiln-local"); saved = false }
        }
        if (s.provider == "deepseek-official") {
            Field("DeepSeek API key", s.deepseekKey, secret = true) { s = s.copy(deepseekKey = it); saved = false }
            Field("Model", s.model) { s = s.copy(model = it); saved = false }
        } else {
            Field("Endpoint (…/v1)", s.localUrl) { s = s.copy(localUrl = it); saved = false }
            Field("Model", s.localModel) { s = s.copy(localModel = it); saved = false }
            Field("API key (optional)", s.localKey, secret = true) { s = s.copy(localKey = it); saved = false }
        }
        Button(if (saved) "Saved · agent restarting" else "Save and restart the agent") {
            kiln.settings.save(s); saved = true; kiln.runtime.restart()
        }

        Section("PHONE")
        Button("Make Kiln the home screen", primary = false, onClick = requestHomeRole)
        Button("New conversation", primary = false) { kiln.runtime.newConversation() }

        Section("RUNTIME")
        Text(
            "Kiln ${BuildConfig.VERSION_NAME} · dsh ${runCatching { java.io.File(kiln.runtime.runtimeDir, "runtime.version").readText().trim() }.getOrDefault("not installed")}",
            style = K.monoSmall,
        )
        Button(if (showLog) "Hide log" else "Show runtime log", primary = false) { showLog = !showLog }
        if (showLog) Text(kiln.runtime.tail(60) + "\n\n— on-phone model —\n" + kiln.phoneModel.tail(20), fontFamily = K.mono, fontSize = 10.sp, color = K.dim, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(K.panel).padding(8.dp))
        Spacer(Modifier.height(40.dp))
    }
}

private fun phoneStatusText(st: PhoneModelStatus) = when (st) {
    PhoneModelStatus.Off -> "off"
    PhoneModelStatus.Missing -> "not in this build (runtime/scripts/build_runtime.sh bundles it)"
    PhoneModelStatus.Starting -> "loading the model…"
    PhoneModelStatus.Warming -> "reading its tools into memory…"
    PhoneModelStatus.Ready -> "ready"
    is PhoneModelStatus.Failed -> "failed: ${st.message}"
}

@Composable private fun Section(t: String) = Text(t, style = K.monoSmall, modifier = Modifier.padding(top = 22.dp, bottom = 8.dp))

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) = Text(
    label, color = if (selected) K.onEmber else K.text, fontSize = 13.sp,
    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (selected) K.ember else K.panel2).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
)

@Composable
private fun Field(label: String, value: String, secret: Boolean = false, onChange: (String) -> Unit) {
    Text(label, color = K.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = TextStyle(color = K.text, fontSize = 15.sp, fontFamily = K.mono), cursorBrush = SolidColor(K.ember),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.panel).border(1.dp, K.line, RoundedCornerShape(10.dp)).padding(12.dp),
    )
}

@Composable
private fun Button(label: String, primary: Boolean = true, onClick: () -> Unit) = Text(
    label, color = if (primary) K.onEmber else K.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
    modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).background(if (primary) K.ember else K.panel2).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp),
)

@Suppress("unused") private val keepModelSettings = ModelSettings::class
