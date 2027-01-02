package com.hejitech.kiln.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import android.webkit.WebView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.broker.Approval
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.caps.Risk
import com.hejitech.kiln.runtime.RuntimeStatus
import com.hejitech.kiln.surface.SurfaceTarget
import kotlinx.coroutines.delay

/** The bar over Plugins, Activity and Settings: back to Home, where you are, the agent's state, live use. */
@Composable
fun SystemStrip(kiln: Kiln, title: String, onBack: () -> Unit, width: androidx.compose.ui.unit.Dp = 760.dp) {
    val status by kiln.runtime.status.collectAsState()
    // Lined up with the screen's content, which wide screens centre (readable()). Back and the
    // title on the screen's own ground (#113); the agent's state only when it isn't simply ready.
    Column(Modifier.fillMaxWidth().background(K.bg)) { Column(Modifier.readable(width)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Back", onClick = onBack), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = K.text, modifier = Modifier.size(22.dp))
            }
            Text(title, color = K.text, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, modifier = Modifier.weight(1f).padding(start = 4.dp))
            if (status != RuntimeStatus.Ready && status != RuntimeStatus.Working) {
                StatusDot(status)
                Text(" " + statusText(status).replaceFirstChar { it.uppercase() }, color = K.dim, fontSize = 13.sp, maxLines = 1)
            }
        }
        LiveUse(kiln, Modifier.padding(start = 16.dp, bottom = 6.dp))
        }
    }
}

/**
 * Live indicators for medium/high-risk capability use in the last 20 seconds (who used what),
 * drawn by Kiln on every screen: Home, the conversation, plugins.
 */
@Composable
fun LiveUse(kiln: Kiln, modifier: Modifier = Modifier) {
    val audit by kiln.audit.entries.collectAsState()
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Ticks only while the newest use is under 20 s old, then once more to drop it (#146).
    LaunchedEffect(audit) {
        while (audit.firstOrNull()?.let { System.currentTimeMillis() - it.at < 20_000 } == true) { delay(1000); now.longValue = System.currentTimeMillis() }
        now.longValue = System.currentTimeMillis()
    }
    val live = audit.takeWhile { now.longValue - it.at < 20_000 }
        .filter { it.outcome.contains("allowed") && (Capabilities.of(it.grant)?.risk ?: Risk.LOW) != Risk.LOW }
        // Origami's own plugins (Calendar, Alarms, Reminders, #109) read their own data all the time
        // from Home's cards: only their high-risk use earns a chip.
        .filterNot { pluginId(it) in BUNDLED_VIEWS && Capabilities.of(it.grant)?.risk != Risk.HIGH }
        .distinctBy { chip(kiln, it) }
        .take(3)
    if (live.isEmpty()) return
    Row(modifier) {
        live.forEach { e ->
            val tint = if (Capabilities.of(e.grant)?.risk == Risk.HIGH) K.bad else K.warn
            Row(
                Modifier.padding(end = 6.dp).clip(CircleShape).background(tint.copy(alpha = 0.10f)).padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(tint))
                Text("  " + chip(kiln, e), color = tint, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

fun statusText(s: RuntimeStatus) = when (s) {
    RuntimeStatus.Stopped -> "stopped"
    is RuntimeStatus.Installing -> "setting up ${s.done * 100 / maxOf(s.total, 1)}%"
    RuntimeStatus.Starting -> "starting…"
    RuntimeStatus.NeedsModel -> "no model set"
    RuntimeStatus.Ready -> "ready"
    RuntimeStatus.Working -> "working"
    is RuntimeStatus.Failed -> "stopped: error"
}

@Composable
fun StatusDot(s: RuntimeStatus) {
    val color = when (s) {
        RuntimeStatus.Ready -> K.ok
        RuntimeStatus.Working, RuntimeStatus.Starting, is RuntimeStatus.Installing -> K.ember
        is RuntimeStatus.Failed -> K.bad
        else -> K.faint
    }
    val busy = s == RuntimeStatus.Working || s == RuntimeStatus.Starting || s is RuntimeStatus.Installing
    // The pulse runs only while busy (#146): an endless transition asks for every frame, even unread.
    val a = if (busy) rememberInfiniteTransition(label = "pulse").animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a") else null
    Box(Modifier.size(9.dp).graphicsLayer { alpha = a?.value ?: 1f }.clip(CircleShape).background(color))
}

/** The system approval sheet: Origami asks the person, unfolding smoothly above every surface. */
@Composable
fun ApprovalSheet(a: Approval, onAnswer: (String?) -> Unit) {
    Box(Modifier.fillMaxSize().background(K.scrim).clickable(enabled = false) {}, contentAlignment = Alignment.BottomCenter) {
        OrigamiSheetUnfold {
            Column(
                Modifier.systemBarsPadding().readable(600.dp).padding(12.dp).clip(RoundedCornerShape(OrigamiTokens.Radii.lg)).background(K.overlay)
                    .border(1.dp, K.lineStrong, RoundedCornerShape(OrigamiTokens.Radii.lg)).padding(20.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(K.signal))
                    Text("ORIGAMI · ${a.who.uppercase()}", color = K.dim, fontFamily = K.mono, fontSize = 11.sp, letterSpacing = 0.8.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text(a.title, color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
                // Details can be long (a plan to approve): they scroll, the choices stay in reach.
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    a.details.forEach { d ->
                        Spacer(Modifier.height(6.dp))
                        Row { Text("·  ", color = K.dim); Text(d, color = K.dim, fontSize = 14.sp) }
                    }
                }
                a.toggle?.let { t ->
                    var on by remember(a.id) { mutableStateOf(t.value) }
                    Row(
                        Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(OrigamiTokens.Radii.md)).background(K.recessed)
                            .border(1.dp, K.line, RoundedCornerShape(OrigamiTokens.Radii.md))
                            .clickable { on = !on; t.value = on }.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(t.label, color = K.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Switch(on)
                    }
                }
                Spacer(Modifier.height(16.dp))
                a.choices.forEach { c ->
                    Text(
                        c.label,
                        color = when { c.primary -> K.onEmber; c.destructive -> K.bad; else -> K.text },
                        fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(OrigamiTokens.Radii.md))
                            .background(if (c.primary) K.ember else K.recessed)
                            .then(if (!c.primary) Modifier.border(1.dp, K.line, RoundedCornerShape(OrigamiTokens.Radii.md)) else Modifier)
                            .clickable { onAnswer(c.id) }.padding(14.dp),
                    )
                }
            }
        }
    }
}

private fun pluginId(e: com.hejitech.kiln.broker.AuditEntry): String? =
    e.caller.takeIf { it.startsWith("plugin:") }?.removePrefix("plugin:")?.substringBefore('@')

/** "Tea timer · Vibrate", "Origami · Location": who, then what, in words (not ids). */
private fun chip(kiln: Kiln, e: com.hejitech.kiln.broker.AuditEntry): String {
    val who = pluginId(e)?.let { id -> kiln.store.state(id)?.currentVersion?.manifest?.name ?: id } ?: "Origami"
    return "$who · ${Capabilities.label(e.grant)}"
}

/** An Origami pill switch with spatial spring thumb physics. */
@Composable
fun Switch(on: Boolean) {
    val thumbOffset by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (on) 19.dp else 2.dp,
        animationSpec = origamiSpatialSpring(),
        label = "ori-switch",
    )
    val trackBg = if (on) K.ember else K.recessed
    val thumbColor = if (on) K.onEmber else K.overlay
    Box(
        Modifier
            .size(width = 42.dp, height = 24.dp)
            .clip(CircleShape)
            .background(trackBg)
            .border(1.dp, if (on) Color.Transparent else K.lineStrong, CircleShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(start = thumbOffset)
                .size(18.dp)
                .clip(CircleShape)
                .background(thumbColor)
                .border(0.5.dp, K.line, CircleShape),
        )
    }
}

/** A web surface embedded in Compose. The WebView lives as long as this composable. */
@Composable
fun SurfaceView(kiln: Kiln, url: String, modifier: Modifier, onClose: () -> Unit = {}) {
    val target = remember(url) { SurfaceTarget.parse(url) }
    if (target == null) { Text("can't show $url", color = K.bad); return }
    val holder = remember(url) { arrayOfNulls<WebView>(1) }
    androidx.compose.runtime.key(url) {
        AndroidView(
            factory = { kiln.surfaces.create(target, onClose).also { holder[0] = it } },
            modifier = modifier,
        )
    }
    DisposableEffect(url) { onDispose { holder[0]?.destroy() } }
}

/** A plugin, full screen, under a native bar that says what it is and what it may use. */
@Composable
fun PluginSurface(kiln: Kiln, id: String, onClose: () -> Unit) {
    val state = remember(id) { kiln.store.state(id) }
    val v = state?.currentVersion
    Column(Modifier.fillMaxSize().background(K.bg).padding(top = 0.dp)) {
        // On the page's own ground, so the bar and the plugin read as one screen (#112). What it may
        // use, in words; the version is in the plugin's menu and Activity, not here.
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).paper(10.dp), contentAlignment = Alignment.Center) { PluginGlyph(v?.manifest?.icon ?: "◻️", 18.sp) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(v?.manifest?.name ?: id, color = K.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    // "Uses alarms", not "Alarms" under a plugin named Alarms (#124).
                    usesLine(v?.approved?.map { com.hejitech.kiln.core.caps.Capabilities.label(it).let { l -> if (l.length > 1 && l[1].isLowerCase()) l.replaceFirstChar { c -> c.lowercase() } else l } }.orEmpty()),
                    color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Close", onClick = onClose), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Close, "Close", tint = K.dim, modifier = Modifier.size(22.dp))
            }
        }
        if (v == null) Text("This plugin isn't installed.", color = K.dim, modifier = Modifier.padding(20.dp))
        else {
            // kiln.expand("new") from the plugin's card opens it here at #new (#110).
            val hash = remember(id) { kiln.expandTo.remove(id)?.let { "#$it" } ?: "" }
            SurfaceView(kiln, "https://$id.p.kiln.local/v${v.version}/${v.manifest.entry}$hash", Modifier.fillMaxSize(), onClose)
        }
    }
}

/** Just enough Markdown for agent replies: **bold**, `code`, fenced code, bullets. */
@Composable
fun MarkdownText(text: String, color: Color = K.text) {
    val blocks = text.split("```")
    Column {
        blocks.forEachIndexed { i, block ->
            if (i % 2 == 1) {
                val code = block.substringAfter('\n', block).trimEnd()
                Text(
                    code, fontFamily = K.mono, fontSize = 12.sp, color = K.text,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(8.dp)).background(K.panel2).padding(10.dp),
                )
            } else if (block.isNotBlank()) {
                Text(inline(block.trim('\n')), color = color, fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
    }
}

private fun inline(s: String): AnnotatedString = buildAnnotatedString {
    val lines = s.lines()
    lines.forEachIndexed { li, raw ->
        val line = if (raw.trimStart().startsWith("- ") || raw.trimStart().startsWith("* ")) "• " + raw.trimStart().drop(2) else raw
        var i = 0
        while (i < line.length) {
            when {
                line.startsWith("**", i) && line.indexOf("**", i + 2) > 0 -> {
                    val end = line.indexOf("**", i + 2)
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line.substring(i + 2, end)) }
                    i = end + 2
                }
                line[i] == '`' && line.indexOf('`', i + 1) > 0 -> {
                    val end = line.indexOf('`', i + 1)
                    withStyle(SpanStyle(fontFamily = K.mono, background = K.panel2, color = K.ember)) { append(line.substring(i + 1, end)) }
                    i = end + 1
                }
                else -> { append(line[i]); i++ }
            }
        }
        if (li < lines.lastIndex) append('\n')
    }
}

/**
 * Wide screens (the tablet): content held to a readable width and centred, instead of lines and
 * switches stretched across the whole screen. On a phone it changes nothing.
 */
fun Modifier.readable(max: androidx.compose.ui.unit.Dp = 760.dp): Modifier =
    this.fillMaxWidth().wrapContentWidth(androidx.compose.ui.Alignment.CenterHorizontally).widthIn(max = max).fillMaxWidth()

/**
 * A plugin bar's line from its capabilities' labels: "Uses reminders, can edit" rather than "Uses
 * reminders · edit reminders" (#131); edits of something it doesn't read are named ("Uses contacts,
 * can edit calendar"), and an edit-only plugin "Can edit calendar".
 */
internal fun usesLine(labels: List<String>): String {
    val all = labels.distinct()
    val edits = all.filter { it.startsWith("edit ") }.map { it.removePrefix("edit ") }
    val uses = all.filterNot { it.startsWith("edit ") }
    return when {
        all.isEmpty() -> "No access to your phone or data"
        uses.isEmpty() -> "Can edit " + edits.joinToString(", ")
        edits.isEmpty() -> "Uses " + uses.joinToString(" · ")
        edits.all { it in uses } && edits.size == uses.size -> "Uses " + uses.joinToString(" · ") + ", can edit"
        else -> "Uses " + uses.joinToString(" · ") + ", can edit " + edits.joinToString(", ")
    }
}

/**
 * Fades what's drawn out at its edges instead of cutting it (#135): fully gone [under] from the
 * bottom (behind a floating bar) and fading over [fade] above that; and over [top] at the top.
 */
internal fun Modifier.fadeBottom(under: androidx.compose.ui.unit.Dp = 0.dp, fade: androidx.compose.ui.unit.Dp, top: androidx.compose.ui.unit.Dp = 0.dp) =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val h = size.height
            if (h <= 0f) return@drawWithContent
            val t = (top.toPx() / h).coerceIn(0f, 0.4f)
            val end = ((h - under.toPx()) / h).coerceIn(t + 0.02f, 1f)
            val start = ((h - under.toPx() - fade.toPx()) / h).coerceIn(t + 0.01f, end - 0.005f)
            drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to (if (t > 0f) Color.Transparent else Color.Black), t to Color.Black, start to Color.Black, end to Color.Transparent, 1f to Color.Transparent,
                ),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }

/**
 * A value read from storage, kept off the UI thread (#145): the first composition reads it at once
 * (so nothing flashes empty), and every later change of [keys] re-reads it in the background,
 * showing the last value meanwhile.
 */
@Composable
internal fun <T> rememberRead(vararg keys: Any?, read: () -> T): T {
    val first = remember { read() }
    val state = androidx.compose.runtime.produceState(first, *keys) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { read() }
    }
    return state.value
}
