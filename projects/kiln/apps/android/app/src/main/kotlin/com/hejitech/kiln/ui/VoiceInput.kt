package com.hejitech.kiln.ui

import android.widget.Toast
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.voice.DictationState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Voice inside an input panel (decision #27, review 2026-12-22-kiln-voice, winner 07 "Live in the
 * box"): the mic turns the panel itself into the recorder, ✕ · wave · timer · ✓, and the words type
 * themselves into it as they're spoken. ✓ leaves them in the field to fix or send; ✕ drops them.
 * Each panel ([owner]: "home", "conversation") keeps its own draft; only one listens at a time.
 */
class VoiceDraft(
    private val kiln: Kiln,
    val owner: String,
    private val scope: CoroutineScope,
    private val input: MutableState<TextFieldValue>,
    private val dictation: State<DictationState>,
    private val stageState: State<String?>,
) {
    var value: TextFieldValue
        get() = input.value
        set(v) { input.value = v }

    /** True while the words just heard are being flushed after ✓. */
    var finishing by mutableStateOf(false)
        private set

    /** What the passes after ✓ are doing ("Listening again…", "Tidying…"), while [finishing]. */
    val stage: String? get() = stageState.value

    /** This panel's live recording, if it is the one listening. */
    val recording: DictationState.Recording? get() = (dictation.value as? DictationState.Recording)?.takeIf { it.owner == owner }

    val listening get() = recording != null

    fun start() = kiln.dictation.start(owner)

    fun cancel() = kiln.dictation.cancel()

    /**
     * ✓: shows what was heard at once, then the final words once the last of the audio is read;
     * [then] gets them (a hands-free request sends itself).
     */
    fun done(then: ((String) -> Unit)? = null) {
        val before = value.text
        val live = recording?.text.orEmpty()
        put(join(before, live))
        finishing = true
        scope.launch {
            val heard = kiln.dictation.finish()
            put(join(before, heard.ifBlank { live }))
            finishing = false
            then?.invoke(value.text)
        }
    }

    fun clear() = put("")

    private fun put(text: String) { value = TextFieldValue(text, TextRange(text.length)) }

    private fun join(a: String, b: String) = listOf(a.trimEnd(), b.trim()).filter { it.isNotEmpty() }.joinToString(" ")
}

@Composable
fun rememberVoiceDraft(kiln: Kiln, owner: String): VoiceDraft {
    val scope = rememberCoroutineScope()
    val field = rememberSaveable(owner, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val state = kiln.dictation.state.collectAsState()
    val stage = kiln.dictation.stage.collectAsState()
    val draft = remember(owner) { VoiceDraft(kiln, owner, scope, field, state, stage) }
    val context = LocalContext.current
    val failed = state.value as? DictationState.Failed
    LaunchedEffect(failed) {
        if (failed != null && failed.owner == owner) {
            Toast.makeText(context, failed.message, Toast.LENGTH_SHORT).show()
            kiln.dictation.dismiss()
        }
    }
    // A panel that goes away while it listens (the sheet closed, another screen) stops listening.
    DisposableEffect(owner) {
        onDispose { if ((kiln.dictation.state.value as? DictationState.Recording)?.owner == owner) kiln.dictation.cancel() }
    }
    return draft
}

/** The words so far, with a blinking ember cursor; [placeholder] until the first word. */
@Composable
fun LiveText(text: String, placeholder: String, fontSize: TextUnit, modifier: Modifier = Modifier) {
    val blink by rememberInfiniteTransition(label = "cursor").animateFloat(
        1f, 0f, infiniteRepeatable(tween(530), RepeatMode.Reverse), label = "cursor",
    )
    Text(
        buildAnnotatedString {
            if (text.isEmpty()) withStyle(SpanStyle(color = K.faint)) { append(placeholder) } else withStyle(SpanStyle(color = K.text)) { append(text) }
            withStyle(SpanStyle(color = K.ember.copy(alpha = if (blink > 0.5f) 1f else 0f))) { append(" ▍") }
        },
        fontSize = fontSize, lineHeight = fontSize * 1.38f, modifier = modifier,
    )
}

/** ✕ · the wave · m:ss · ✓, the bottom row of a panel that is listening. */
@Composable
fun RecordingRow(rec: DictationState.Recording?, finishing: Boolean, onCancel: () -> Unit, onDone: () -> Unit, stage: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VoiceButton(Icons.Outlined.Close, "Stop listening and discard", K.panel2, K.dim, onClick = onCancel)
        if (finishing && stage != null) {
            // After ✓: the passes that make the words better (decision #40).
            Text(stage, color = K.ember, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 4.dp).testTag("voice-stage"))
        } else {
            Wave(rec?.levels.orEmpty(), Modifier.weight(1f).height(30.dp))
            val s = (rec?.elapsedMs ?: 0) / 1000
            Text("%d:%02d".format(s / 60, s % 60), color = K.dim, fontFamily = K.mono, fontSize = 12.5.sp)
        }
        VoiceButton(Icons.Outlined.Check, "Done", K.ember, K.onEmber, enabled = !finishing, onClick = onDone)
    }
}

@Composable
fun VoiceButton(icon: ImageVector, label: String, bg: Color, tint: Color, enabled: Boolean = true, size: Int = 38, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(if (enabled) bg else bg.copy(alpha = 0.45f)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = tint, modifier = Modifier.size((size * 0.47f).dp)) }
}

/** Bars of the mic level, newest on the right; quiet stretches are short ticks. */
@Composable
fun Wave(levels: List<Float>, modifier: Modifier = Modifier) {
    val color = K.ember
    Canvas(modifier) {
        val bar = 3.dp.toPx()
        val step = bar + 2.5.dp.toPx()
        val n = (size.width / step).toInt().coerceAtLeast(1)
        val shown = levels.takeLast(n)
        val pad = n - shown.size
        for (i in 0 until n) {
            val level = if (i < pad) 0.06f else shown[i - pad]
            val h = (level * size.height).coerceAtLeast(bar)
            drawRoundRect(
                color.copy(alpha = if (i < pad) 0.35f else 0.9f),
                topLeft = Offset(i * step, (size.height - h) / 2),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}
