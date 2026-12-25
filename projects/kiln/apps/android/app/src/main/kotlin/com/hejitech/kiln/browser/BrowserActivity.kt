package com.hejitech.kiln.browser

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.ui.K
import com.hejitech.kiln.ui.KilnTheme
import com.hejitech.kiln.ui.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The browser screen (decision #100): the tabs Origami's agent uses, shown to the person, who can
 * browse with them too. It opens web links (the image's browser), shows "Origami is using this page"
 * while the agent acts, and lets the person take over or finish what the agent asked of them.
 */
class BrowserActivity : ComponentActivity() {
    private val browser get() = Kiln.get(this).browser

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        browser.restore()
        if (savedInstanceState == null) openFrom(intent)
        val kiln = Kiln.get(this)
        setContent {
            val mode by kiln.settings.theme.collectAsState()
            KilnTheme(ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.System) {
                com.hejitech.kiln.ui.ClearSystemBars(this@BrowserActivity)
                BrowserScreen(browser, onClose = { finish() })
            }
        }
    }

    override fun onPause() {
        super.onPause()
        browser.flush()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    private fun openFrom(i: Intent) {
        val u = i.dataString ?: return
        if (i.action == Intent.ACTION_VIEW || i.data != null) {
            if (browser.tabs.value.none { it.url == u }) kotlinx.coroutines.MainScope().launch { runCatching { browser.open(u, newTab = true) } }
        }
    }
}

@Composable
private fun BrowserScreen(browser: Browser, onClose: () -> Unit) {
    val tabs by browser.tabs.collectAsState()
    val currentId by browser.current.collectAsState()
    val tab = browser.tab(currentId)
    val info = tabs.firstOrNull { it.id == tab?.id }
    val agentAt by browser.agentAt.collectAsState()
    val taken by browser.takenOver.collectAsState()
    val ask by browser.handoffAsk.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val agentBusy = !taken && now - agentAt < 8000
    var showTabs by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    BackHandler {
        when {
            showTabs -> showTabs = false
            tab?.web?.canGoBack() == true -> tab.web.goBack()
            else -> onClose()
        }
    }

    Column(Modifier.fillMaxSize().background(K.bg).systemBarsPadding().imePadding()) {
        // The address bar: back, the address (type a new one or words to search), reload, tabs.
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBox(Icons.AutoMirrored.Outlined.ArrowBack, "Back", enabled = tab?.web?.canGoBack() == true) { tab?.web?.goBack() }
            AddressField(info?.url.orEmpty(), Modifier.weight(1f)) { typed ->
                scope.launch { runCatching { browser.open(typed, newTab = tab == null) } }
            }
            if (tab != null) IconBox(Icons.Outlined.Refresh, "Reload", enabled = true) { tab?.web?.reload() }
            Box(
                Modifier.padding(start = 4.dp).size(34.dp).clip(RoundedCornerShape(9.dp)).border(1.5.dp, K.dim, RoundedCornerShape(9.dp))
                    .clickable { showTabs = !showTabs },
                contentAlignment = Alignment.Center,
            ) { Text(tabs.size.toString(), color = K.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
        if (info?.loading == true) LinearProgressIndicator(progress = { info.progress / 100f }, color = K.ember, trackColor = K.panel2, modifier = Modifier.fillMaxWidth().height(2.dp))

        // Who's driving: the agent's work in progress, or what it asked the person to do.
        when {
            ask != null -> Banner("Origami asks you: $ask", "Done") { browser.handBack() }
            agentBusy -> Banner("Origami is using this page", "Take over") { browser.takeOver() }
            taken -> Banner("You have the browser", "Hand back to Origami") { browser.handBack() }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab == null) {
                Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Browser", color = K.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text("Type an address or what to search for. Origami uses these same tabs when it browses for you, and you can watch or take over.",
                        color = K.dim, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 8.dp).widthIn(max = 420.dp))
                }
            } else key(tab.id) {
                AndroidView(
                    factory = { ctx ->
                        (tab.web.parent as? ViewGroup)?.removeView(tab.web)
                        tab.host.baseContext = ctx
                        browser.wake(tab)
                        tab.web.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        tab.web
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                DisposableEffect(tab.id) {
                    onDispose { (tab.web.parent as? ViewGroup)?.removeView(tab.web); browser.offscreen(tab) }
                }
            }
            if (showTabs) TabList(browser, tabs, currentId, onPick = { browser.current.value = it; showTabs = false }, onNew = {
                showTabs = false; scope.launch { runCatching { browser.open("https://duckduckgo.com", newTab = true) } }
            })
        }
    }
}

@Composable
private fun AddressField(url: String, modifier: Modifier, onGo: (String) -> Unit) {
    var text by remember(url) { mutableStateOf(url.removePrefix("https://").removeSuffix("/")) }
    Box(modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp)).background(K.panel2).padding(horizontal = 12.dp, vertical = 9.dp)) {
        if (text.isEmpty()) Text("Search or type an address", color = K.faint, fontSize = 15.sp)
        BasicTextField(
            value = text, onValueChange = { text = it }, singleLine = true,
            textStyle = TextStyle(color = K.text, fontSize = 15.sp), cursorBrush = SolidColor(K.ember),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (text.isNotBlank()) onGo(text) }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun IconBox(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (enabled) K.text else K.faint, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun Banner(text: String, action: String, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(K.ember.copy(alpha = 0.12f)).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(K.ember))
        Text(text, color = K.text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 10.dp))
        Text(action, color = K.ember, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

@Composable
private fun TabList(browser: Browser, tabs: List<Browser.TabInfo>, current: Int?, onPick: (Int) -> Unit, onNew: () -> Unit) {
    Column(Modifier.fillMaxSize().background(K.bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tabs", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconBox(Icons.Outlined.Add, "New tab", onClick = onNew)
        }
        tabs.forEach { t ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (t.id == current) K.ember.copy(alpha = 0.12f) else K.panel2)
                    .clickable { onPick(t.id) }.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(t.title.ifBlank { "New tab" }, color = K.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.url.removePrefix("https://"), color = K.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconBox(Icons.Outlined.Close, "Close tab") { browser.close(t.id) }
            }
        }
        if (tabs.isEmpty()) Text("No tabs open.", color = K.dim, fontSize = 15.sp)
        Spacer(Modifier.width(1.dp))
    }
}
