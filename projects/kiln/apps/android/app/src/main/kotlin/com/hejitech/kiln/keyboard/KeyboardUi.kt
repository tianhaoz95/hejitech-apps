package com.hejitech.kiln.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardCapslock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.hejitech.kiln.KilnApp
import com.hejitech.kiln.core.keyboard.EnterAction
import com.hejitech.kiln.core.keyboard.Key
import com.hejitech.kiln.core.keyboard.Layouts
import com.hejitech.kiln.core.keyboard.ShiftState
import com.hejitech.kiln.lock.DirectBoot
import com.hejitech.kiln.ui.K
import com.hejitech.kiln.ui.KilnTheme
import com.hejitech.kiln.ui.RecordingRow
import com.hejitech.kiln.ui.ThemeMode
import com.hejitech.kiln.voice.DictationState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Origami Keyboard's panel: the voice strip, then the keys, on Origami's paper (decision #54). */
@Composable
fun KeyboardUi(kb: OrigamiKeyboard) {
    val app = kb.application as KilnApp
    val mode = if (app.ready) app.kiln.settings.theme.collectAsState().value else DirectBoot.theme(kb)
    KilnTheme(ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.System, scaled = false) {
        // The strip under the keys (Android's back and switch buttons for a keyboard) on the same paper.
        val bg = K.bg
        val dark = K.palette.dark
        androidx.compose.runtime.SideEffect {
            kb.window.window?.let { w ->
                @Suppress("DEPRECATION")
                w.navigationBarColor = bg.toArgb()
                androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = !dark
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().background(K.bg).navigationBarsPadding().testTag("origami-keyboard")) {
            val wide = maxWidth > 700.dp
            if (wide && kb.split) {
                // Split (#149): the halves at the screen's edges, for two thumbs; the middle stays clear.
                val half = (maxWidth * 0.36f).coerceAtMost(420.dp)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(top = 4.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Strip(kb, app, wide = true)
                    Layouts.rows(kb.layer).forEach { row ->
                        val (left, right) = Layouts.split(row)
                        Row(Modifier.fillMaxWidth()) {
                            KeyRow(kb, left, 54.dp, Modifier.width(half), units = 5.5f, side = Side.Left)
                            Spacer(Modifier.weight(1f))
                            KeyRow(kb, right, 54.dp, Modifier.width(half), units = 5.5f, side = Side.Right)
                        }
                    }
                }
            } else {
                // A tablet's full width makes keys too wide to reach; keep a phone-like span, centred.
                Column(
                    Modifier.align(Alignment.TopCenter).widthIn(max = if (wide) 880.dp else maxWidth).fillMaxWidth()
                        .padding(horizontal = 4.dp).padding(top = 4.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 6.dp),
                ) {
                    Strip(kb, app, wide)
                    Layouts.rows(kb.layer).forEach { row -> KeyRow(kb, row, if (wide) 54.dp else 46.dp) }
                }
            }
        }
    }
}

@Composable
private fun Strip(kb: OrigamiKeyboard, app: KilnApp, wide: Boolean) {
    Box(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
        if (kb.listening && app.ready) {
            val state by app.kiln.dictation.state.collectAsState()
            val stage by app.kiln.dictation.stage.collectAsState()
            RecordingRow(
                (state as? DictationState.Recording)?.takeIf { it.owner == "keyboard" }, kb.finishing,
                onCancel = kb::cancelVoice, onDone = kb::finishVoice, stage = stage,
            )
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (kb.voiceAllowed) {
                Row(
                    Modifier.clip(CircleShape).background(K.emberDim).clickable(onClick = kb::startVoice)
                        .padding(horizontal = 14.dp, vertical = 8.dp).testTag("keyboard-voice"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Mic, null, tint = K.ember, modifier = Modifier.size(18.dp))
                    Text("Speak", color = K.ember, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            if (wide) {
                // Split the keys to the screen's edges, or join them again (#149).
                Text(
                    if (kb.split) "Join" else "Split", color = K.dim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).clickable(onClick = kb::toggleSplit)
                        .semantics { contentDescription = if (kb.split) "Join the keyboard" else "Split the keyboard" }
                        .padding(horizontal = 12.dp, vertical = 8.dp).testTag("keyboard-split"),
                )
            }
            Icon(
                Icons.Outlined.KeyboardArrowDown, "Hide keyboard", tint = K.dim,
                modifier = Modifier.clip(CircleShape).clickable(onClick = kb::hide).padding(8.dp).size(22.dp),
            )
        }
    }
}

/** Where a short row's spare room goes: both sides (the whole keyboard), or toward the middle (a split half). */
private enum class Side { Whole, Left, Right }

@Composable
private fun KeyRow(
    kb: OrigamiKeyboard, row: List<Key>, height: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier.fillMaxWidth(), units: Float = 10f, side: Side = Side.Whole,
) {
    val total = row.sumOf { it.width.toDouble() }.toFloat()
    val spare = (units - total).coerceAtLeast(0f)
    Row(modifier.height(height), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        // A short row (asdf…) sits in the middle, as on any keyboard; a split half keeps to its edge.
        when (side) {
            Side.Whole -> if (spare > 0) Spacer(Modifier.weight(spare / 2))
            Side.Right -> if (spare > 0) Spacer(Modifier.weight(spare))
            Side.Left -> {}
        }
        row.forEach { key -> KeyCap(kb, key, Modifier.weight(key.width).fillMaxHeight()) }
        when (side) {
            Side.Whole -> if (spare > 0) Spacer(Modifier.weight(spare / 2))
            Side.Left -> if (spare > 0) Spacer(Modifier.weight(spare))
            Side.Right -> {}
        }
    }
}

@Composable
private fun KeyCap(kb: OrigamiKeyboard, key: Key, modifier: Modifier) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }
    var alternatives by remember { mutableStateOf<List<String>>(emptyList()) }
    val tap = { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    val special = key !is Key.Char && key !is Key.Space
    val accent = key is Key.Enter || (key is Key.Shift && kb.shift != ShiftState.Off)
    val bg = when {
        pressed -> K.emberDim
        accent -> K.ember
        special -> K.panel2
        else -> K.panel
    }
    val fg = if (accent && !pressed) K.onEmber else K.text
    val label = when (key) {
        is Key.Char -> if (kb.layer == com.hejitech.kiln.core.keyboard.Layer.Letters && kb.shift != ShiftState.Off) key.text.uppercase() else key.text
        is Key.ToLayer -> key.label
        is Key.Space -> ""
        is Key.Enter -> kb.enter.label
        else -> ""
    }
    val described = when (key) {
        is Key.Shift -> if (kb.shift == ShiftState.Locked) "Caps lock" else "Shift"
        is Key.Backspace -> "Delete"
        is Key.Space -> "Space"
        is Key.Enter -> if (kb.enter == EnterAction.Newline) "Enter" else kb.enter.label
        else -> label
    }
    Box(
        modifier.clip(RoundedCornerShape(9.dp)).background(bg)
            .semantics { contentDescription = described }
            .pointerInput(key, kb.layer) {
                if (key is Key.Backspace) {
                    // Held: deletes again and again, faster after a moment.
                    detectTapGestures(onPress = {
                        pressed = true; tap(); kb.backspace()
                        val job = scope.launch { delay(400); var n = 0; while (true) { kb.backspace(); n++; delay(if (n > 12) 30 else 60) } }
                        tryAwaitRelease(); job.cancel(); pressed = false
                    })
                } else detectTapGestures(
                    onPress = { pressed = true; tap(); tryAwaitRelease(); pressed = false },
                    onLongPress = {
                        if (key is Key.Char) alternatives = Layouts.alternatives(label)
                    },
                    onTap = {
                        when (key) {
                            is Key.Char -> kb.type(key.text)
                            is Key.Shift -> kb.shiftKey()
                            is Key.ToLayer -> kb.toLayer(key.layer)
                            is Key.Space -> kb.space()
                            is Key.Enter -> kb.enterKey()
                            is Key.Backspace -> {}
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        when (key) {
            is Key.Shift -> Icon(Icons.Outlined.KeyboardCapslock, null, tint = fg, modifier = Modifier.size(20.dp))
            is Key.Backspace -> Icon(Icons.AutoMirrored.Outlined.Backspace, null, tint = fg, modifier = Modifier.size(20.dp))
            is Key.Space -> Box(Modifier.size(width = 48.dp, height = 3.dp).clip(CircleShape).background(K.faint.copy(alpha = 0.5f)))
            else -> Text(
                label, color = fg, fontSize = if (key is Key.Char) 20.sp else 14.sp,
                fontWeight = if (key is Key.Char) FontWeight.Normal else FontWeight.SemiBold,
            )
        }
        if (key is Key.Shift && kb.shift == ShiftState.Locked) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(width = 14.dp, height = 2.dp).background(fg))
        }
        if (alternatives.isNotEmpty()) Popup(alignment = Alignment.TopCenter, offset = androidx.compose.ui.unit.IntOffset(0, -170), onDismissRequest = { alternatives = emptyList() }) {
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(K.panel).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                alternatives.forEach { a ->
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable { kb.typeExact(a); alternatives = emptyList() }, contentAlignment = Alignment.Center) {
                        Text(a, color = K.text, fontSize = 20.sp)
                    }
                }
            }
        }
    }
}
