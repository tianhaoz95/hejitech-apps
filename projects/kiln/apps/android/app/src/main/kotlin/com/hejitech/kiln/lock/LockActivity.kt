package com.hejitech.kiln.lock

import android.app.KeyguardManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.WbCloudy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.core.lock.LockItem
import com.hejitech.kiln.core.lock.LockLayouts
import com.hejitech.kiln.core.lock.LockSize
import com.hejitech.kiln.core.lock.LockSource
import com.hejitech.kiln.core.plugins.Glances
import com.hejitech.kiln.ui.K
import com.hejitech.kiln.ui.KilnTheme
import com.hejitech.kiln.ui.MainActivity
import com.hejitech.kiln.ui.Palette
import com.hejitech.kiln.ui.ThemeMode
import com.hejitech.kiln.ui.homeBrush
import com.hejitech.kiln.ui.paper
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Origami's lock screen (decision #38), shown over Android's keyguard: the keyguard stays
 * underneath and keeps the PIN, face unlock and emergency calls; this only draws. Swiping up or
 * tapping the ask bar asks Android to unlock (requestDismissKeyguard) and then goes on into Origami.
 */
class LockActivity : ComponentActivity() {
    companion object {
        /** Ask for the unlock as soon as this is in front (the Home gesture on this screen, see MainActivity). */
        const val EXTRA_UNLOCK = "unlock"
    }

    private var unlockWhenResumed = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_UNLOCK, false)) unlockWhenResumed = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra(EXTRA_UNLOCK, false)) unlockWhenResumed = true
        setShowWhenLocked(true)
        setTurnScreenOn(false)
        val app = application as com.hejitech.kiln.KilnApp
        if (!app.ready) {
            // Before the first unlock after a restart (decision #46): Origami isn't running yet.
            val mode = DirectBoot.theme(this)
            setContent {
                KilnTheme(ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.System, onPalette = ::applyPalette) {
                    BeforeUnlockScreen(onUnlock = { unlock(null) })
                }
            }
            return
        }
        val kiln = Kiln.get(this)
        setContent {
            val mode by kiln.settings.theme.collectAsState()
            val mood by kiln.settings.mood.collectAsState()
            KilnTheme(
                mode = ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.System,
                mood = com.hejitech.kiln.ui.OrigamiMood.of(mood),
                onPalette = ::applyPalette,
            ) {
                LockScreen(kiln, onUnlock = { unlock(null) }, onAsk = { unlock("agent") })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Nothing to cover: the person already unlocked (or there is no keyguard at all).
        // Debug builds: `--ez preview true` keeps it up anyway, to look at it on a phone with no lock.
        val preview = com.hejitech.kiln.BuildConfig.DEBUG && intent.getBooleanExtra("preview", false)
        if (!preview && !getSystemService(KeyguardManager::class.java).isKeyguardLocked) { finish(); return }
        if (unlockWhenResumed) { unlockWhenResumed = false; unlock(null) }
    }

    private fun applyPalette(p: Palette) {
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = if (p.dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear),
            navigationBarStyle = if (p.dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear),
        )
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(p.bg.toArgb()))
    }

    /** Asks Android to unlock (PIN, face, swipe as the person set it), then opens Origami. */
    private var unlocking = false

    private fun unlock(screen: String?) {
        // A second request while the first is open cancels the first, and Android then shows its own lock screen.
        if (unlocking) return
        unlocking = true
        val km = getSystemService(KeyguardManager::class.java)
        val go = {
            // Right after the first unlock the person's storage may still be opening: Home comes up anyway.
            runCatching { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { screen?.let { putExtra("screen", it) } }) }
            finish()
        }
        if (!km.isKeyguardLocked) { go(); return }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { unlocking = false; go() }
            override fun onDismissCancelled() { unlocking = false }
            override fun onDismissError() { unlocking = false }
        })
    }

    // Back does nothing: under this is the keyguard, not an app.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {}
}

private fun iconFor(name: String): ImageVector? = when (name) {
    "cal" -> Icons.Outlined.Event
    "cloud" -> Icons.Outlined.WbCloudy
    "msg" -> Icons.Outlined.ChatBubbleOutline
    "alarm" -> Icons.Outlined.Alarm
    "bolt" -> Icons.Outlined.BatteryStd
    else -> null // a plugin's own icon: an emoji, drawn as text
}

@Composable
fun LockScreen(kiln: Kiln, onUnlock: () -> Unit, onAsk: () -> Unit) {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now.longValue = System.currentTimeMillis(); delay(1000) } }
    val facts by kiln.facts.facts.collectAsState()
    val changes by kiln.store.changes.collectAsState()
    val layout by kiln.lock.layout.collectAsState()
    val titles by kiln.lock.eventTitles.collectAsState()
    // Sources are re-read when facts, glances or settings change; countdowns tick from `now`.
    val sources = remember(facts, changes, titles, now.longValue / 30_000) { kiln.lock.sources(now.longValue) }
    LockLayout(now.longValue, layout, sources, onUnlock, onAsk, footer = null)
}

/** Before the first unlock after a restart: the clock, the next alarm and the battery (decision #46). */
@Composable
fun BeforeUnlockScreen(onUnlock: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now.longValue = System.currentTimeMillis(); delay(1000) } }
    val sources = remember(now.longValue / 30_000) { DirectBoot.sources(context) }
    LockLayout(now.longValue, null, sources, onUnlock, onAsk = onUnlock, footer = "Unlock once to start Origami")
}

@Composable
private fun LockLayout(nowMs: Long, layout: com.hejitech.kiln.core.lock.LockLayout?, sources: List<LockSource>, onUnlock: () -> Unit, onAsk: () -> Unit, footer: String?) {
    val now = remember { mutableLongStateOf(nowMs) }.also { it.longValue = nowMs }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(homeBrush).testTag("lock-screen")
            // The whole swipe counts, not each movement event: a slow swipe moves a few pixels per
            // event and never unlocked. Once per swipe, so Android gets one unlock request.
            .pointerInput(Unit) {
                var total = 0f
                var fired = false
                detectVerticalDragGestures(onDragStart = { total = 0f; fired = false }) { _, drag ->
                    total += drag
                    if (!fired && total < -40.dp.toPx()) { fired = true; onUnlock() }
                }
            },
    ) {
        val wide = maxWidth > 600.dp
        // A wide screen lying down (a tablet in landscape, a phone on its side): the clock on the
        // left, the ranked stack in a column on the right, so the middle isn't left empty.
        val split = wide && maxWidth > maxHeight * 1.15f
        // The clock scales with the screen's height, so a phone on its side still fits.
        val clock = (maxHeight.value * 0.22f).coerceIn(84f, 156f)
        val stack = LockLayouts.stack(layout, sources, now.longValue, wide)
        val hero = stack.items.firstOrNull()
        val cards = stack.items.filter { it.size == LockSize.Card }
        val rows = stack.items.filter { it.size == LockSize.Row }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = if (wide) 48.dp else 14.dp, vertical = 8.dp)) {
            if (split) {
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 40.dp)) {
                        Clock(now.longValue, clock.sp, (clock * 0.18f).coerceIn(16f, 24f).sp)
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            hero?.let { Hero(it.source, now.longValue, HeroScale.Column, Modifier.fillMaxWidth()) }
                            if (cards.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { cards.forEach { Card(it.source, now.longValue, Modifier.weight(1f)) } }
                            if (rows.isNotEmpty()) Rows(rows)
                        }
                    }
                }
            } else {
                Clock(now.longValue, if (wide) 110.sp else 60.sp, if (wide) 18.sp else 15.sp, Modifier.padding(top = 14.dp))
                Spacer(Modifier.weight(1f))
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
                        hero?.let { Hero(it.source, now.longValue, HeroScale.Wide, Modifier.weight(1.2f)) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (cards.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { cards.forEach { Card(it.source, now.longValue, Modifier.weight(1f)) } }
                            if (rows.isNotEmpty()) Rows(rows)
                        }
                    }
                } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    hero?.let { Hero(it.source, now.longValue, HeroScale.Phone, Modifier.fillMaxWidth()) }
                    if (cards.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { cards.forEach { Card(it.source, now.longValue, Modifier.weight(1f)) } }
                    if (rows.isNotEmpty()) Rows(rows)
                }
            }
            Spacer(Modifier.height(if (split) 16.dp else 10.dp))
            AskBar(onAsk, Modifier.align(Alignment.CenterHorizontally).then(if (wide) Modifier.width(if (split) 560.dp else 640.dp) else Modifier.fillMaxWidth()))
            Column(Modifier.fillMaxWidth().clickable(onClick = onUnlock).padding(top = 6.dp, bottom = 4.dp).testTag("lock-unlock"), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.KeyboardArrowUp, null, tint = K.dim, modifier = Modifier.size(18.dp))
                Text(footer?.let { "$it · Swipe up to unlock" } ?: if (stack.more > 0) "${stack.more} more after you unlock · Swipe up to unlock" else "Swipe up to unlock", color = K.dim, fontSize = 12.sp)
            }
        }
    }
}

/** Home's clock (light, tight) and the date under it. */
@Composable
private fun Clock(now: Long, size: TextUnit, dateSize: TextUnit, modifier: Modifier = Modifier) {
    Column(modifier.padding(start = 4.dp)) {
        Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now)).substringBefore(' '),
            color = K.text, fontSize = size, fontWeight = FontWeight.Light, letterSpacing = (-2).sp,
            lineHeight = (size.value * 1.02f).sp, maxLines = 1, modifier = Modifier.testTag("lock-clock"))
        Text(SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date(now)), color = K.dim, fontSize = dateSize)
    }
}

/** How big rank 1's value is drawn: a phone, a wide screen's bottom row, or the column beside the clock. */
private enum class HeroScale(val long: Int, val mid: Int, val short: Int) { Phone(34, 44, 56), Wide(52, 72, 84), Column(36, 46, 58) }

private fun display(s: LockSource, now: Long): String =
    if (s.until != null) Glances.display(com.hejitech.kiln.core.plugins.Glance(s.value, until = s.until, doneText = s.doneText), now) else s.value

@Composable
private fun Label(s: LockSource, size: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val ic = iconFor(s.icon)
        if (ic != null) Icon(ic, null, tint = K.ember, modifier = Modifier.size(15.dp)) else com.hejitech.kiln.ui.PluginGlyph(s.icon, size)
        Text("  ${s.label}", color = K.ember, fontSize = size, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        // Something the framework updates by itself.
        if (s.until != null) Box(Modifier.size(7.dp).clip(CircleShape).background(K.ok))
    }
}

@Composable
private fun Progress(p: Int?) {
    if (p == null) return
    Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(K.line)) {
        Box(Modifier.fillMaxWidth(p.coerceIn(0, 100) / 100f).height(5.dp).clip(CircleShape).background(K.ember))
    }
}

/** Rank 1: the one most important thing. Long values step down in size so they always fit. */
@Composable
private fun Hero(s: LockSource, now: Long, scale: HeroScale, modifier: Modifier) {
    val v = display(s, now)
    val size = when { v.length > 12 -> scale.long; v.length > 7 -> scale.mid; else -> scale.short }.sp
    Column(modifier.paper(16.dp).padding(18.dp).semantics { contentDescription = "${s.label}: $v" }.testTag("lock-hero")) {
        Label(s, 13.sp)
        Text(v, color = if (s.until != null || s.urgent) K.ember else K.text, fontSize = size, fontWeight = FontWeight.Light, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (s.sub.isNotBlank()) Text(s.sub, color = K.dim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Progress(s.progress)
    }
}

/** Ranks 2 and 3: two cards side by side. */
@Composable
private fun Card(s: LockSource, now: Long, modifier: Modifier) {
    val v = display(s, now)
    Column(modifier.paper(16.dp).padding(14.dp).semantics { contentDescription = "${s.label}: $v" }.testTag("lock-card")) {
        Label(s, 13.sp)
        Text(v, color = if (s.until != null) K.ember else K.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (s.sub.isNotBlank()) Text(s.sub, color = K.dim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Progress(s.progress)
    }
}

/** Rank 4 and on: rows on one card. */
@Composable
private fun Rows(items: List<LockItem>) {
    Column(Modifier.fillMaxWidth().paper(16.dp).padding(horizontal = 14.dp, vertical = 4.dp)) {
        items.forEachIndexed { i, it ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(K.line.copy(alpha = 0.6f)))
            Row(Modifier.padding(vertical = 11.dp).semantics { contentDescription = "${it.source.label}: ${it.source.value}" }.testTag("lock-row"), verticalAlignment = Alignment.CenterVertically) {
                val ic = iconFor(it.source.icon)
                if (ic != null) Icon(ic, null, tint = K.dim, modifier = Modifier.size(16.dp)) else com.hejitech.kiln.ui.PluginGlyph(it.source.icon, 14.sp)
                Text("  ${it.source.label}", color = K.dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(it.source.value, color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** Home's ask bar, at rest: tapping it unlocks and opens the conversation. */
@Composable
private fun AskBar(onAsk: () -> Unit, modifier: Modifier) {
    Row(modifier.paper(18.dp).clickable(onClick = onAsk).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp).testTag("lock-ask"), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.AutoAwesome, null, tint = K.ember, modifier = Modifier.size(18.dp))
        Text("  Ask Origami", color = K.dim, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Box(Modifier.size(40.dp).clip(CircleShape).background(K.ember), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Mic, "Ask Origami", tint = K.onEmber, modifier = Modifier.size(20.dp))
        }
    }
}
