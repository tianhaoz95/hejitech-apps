package com.hejitech.roarly.app.ui

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.roarly.app.BuildConfig
import com.hejitech.roarly.app.PaywallReason
import com.hejitech.roarly.core.Cue
import com.hejitech.roarly.core.SoundCatalog
import com.hejitech.roarly.core.StoryEngine
import com.hejitech.roarly.core.StoryMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun ModesHelpSheet(
    currentMode: StoryMode,
    onSelectMode: (StoryMode) -> Unit,
    onPreview: (Cue, Double) -> Unit,
    onDismiss: () -> Unit,
) {
    NightSky {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(RoarlyTheme.Card),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = RoarlyTheme.Ink)
                }
            }

            Text("Bedtime or Playtime?", style = RoarlyTheme.title(28.sp), color = RoarlyTheme.Moon)
            Text(
                "Same sounds, same listening. The difference is how loud it gets and how bold it is.",
                style = RoarlyTheme.body(15.sp),
                color = RoarlyTheme.Ink,
                textAlign = TextAlign.Center,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ModeCompareCard(
                    mode = StoryMode.BEDTIME,
                    selected = currentMode == StoryMode.BEDTIME,
                    onPreview = onPreview,
                    onUse = { onSelectMode(StoryMode.BEDTIME) },
                    modifier = Modifier.weight(1f),
                )
                ModeCompareCard(
                    mode = StoryMode.PLAY,
                    selected = currentMode == StoryMode.PLAY,
                    onPreview = onPreview,
                    onUse = { onSelectMode(StoryMode.PLAY) },
                    modifier = Modifier.weight(1f),
                )
            }

            StoryCard {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("🌙", fontSize = 24.sp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("In both modes", style = RoarlyTheme.label(16.sp), color = RoarlyTheme.Moon)
                        Text(
                            "Say \"good night\" or \"the end\" and the rain, sea and other loops fade away. You can switch modes any time, even mid-story.",
                            style = RoarlyTheme.body(14.sp),
                            color = RoarlyTheme.Ink,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeCompareCard(
    mode: StoryMode,
    selected: Boolean,
    onPreview: (Cue, Double) -> Unit,
    onUse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val engine = remember(mode) { StoryEngine(StoryEngine.Settings(mode = mode)) }
    val lion = remember { SoundCatalog.cue("lion") }
    val rain = remember { SoundCatalog.cue("rain") }
    val shape = RoundedCornerShape(22.dp)

    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) RoarlyTheme.Lantern.copy(alpha = 0.10f) else RoarlyTheme.Card)
            .border(1.dp, if (selected) RoarlyTheme.Lantern else RoarlyTheme.CardStroke, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (mode == StoryMode.BEDTIME) "🌙" else "☀️", fontSize = 32.sp)
            Text(mode.title, style = RoarlyTheme.label(18.sp), color = RoarlyTheme.Moon)
            Text(mode.tagline, style = RoarlyTheme.body(13.sp), color = RoarlyTheme.Ink)
        }

        lion?.let { VolumeMeter("Big sounds", "🦁", engine.volume(it)) }
        rain?.let { VolumeMeter("Loops", "🌧️", engine.volume(it)) }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("When it isn't sure", style = RoarlyTheme.label(13.sp), color = RoarlyTheme.Moon)
            Text(
                if (mode == StoryMode.BEDTIME) "Asks first: a card you tap" else "Plays more on its own",
                style = RoarlyTheme.body(13.sp),
                color = RoarlyTheme.Ink,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Best for", style = RoarlyTheme.label(13.sp), color = RoarlyTheme.Moon)
            Text(
                if (mode == StoryMode.BEDTIME) "Winding down, sleepy ears" else "Daytime, silly voices, loud fun",
                style = RoarlyTheme.body(13.sp),
                color = RoarlyTheme.Ink,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(RoarlyTheme.Lantern)
                .clickable { lion?.let { onPreview(it, engine.volume(it)) } }
                .padding(vertical = 9.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.VolumeUp, contentDescription = null, tint = RoarlyTheme.SkyDeep, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text("Hear it", style = RoarlyTheme.label(14.sp), color = RoarlyTheme.SkyDeep)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(RoarlyTheme.Card)
                .border(1.dp, if (selected) RoarlyTheme.Lantern else RoarlyTheme.CardStroke, CircleShape)
                .clickable(enabled = !selected, onClick = onUse)
                .padding(vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (selected) "Using this" else "Use ${mode.title}",
                style = RoarlyTheme.label(14.sp),
                color = if (selected) RoarlyTheme.Ink else RoarlyTheme.Moon,
            )
        }
    }
}

@Composable
private fun VolumeMeter(title: String, emoji: String, value: Double) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("$emoji $title", style = RoarlyTheme.label(12.sp), color = RoarlyTheme.Moon)
            Text("${(value * 100).roundToInt()}%", style = RoarlyTheme.label(12.sp), color = RoarlyTheme.Ink)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(RoarlyTheme.Card),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(value.toFloat().coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(RoarlyTheme.Lantern),
            )
        }
    }
}

/**
 * Pocket mode: true-black locked screen while Roarly keeps listening.
 * Tap once to reveal a dim moon; hold the moon for 2 seconds to unlock.
 */
@Composable
fun PocketScreen(onUnlock: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hintVisible by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    var hideJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val original = window?.attributes?.screenBrightness ?: -1f
        window?.attributes = window?.attributes?.apply { screenBrightness = 0.01f }
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = original }
        }
    }

    val moonScale by animateFloatAsState(
        targetValue = if (holding) 1.25f else 1f,
        animationSpec = tween(durationMillis = 2_000),
        label = "pocketMoonScale",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(onTap = {
                    hintVisible = true
                    hideJob?.cancel()
                    hideJob = scope.launch {
                        delay(4_000L)
                        hintVisible = false
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(visible = hintVisible, enter = fadeIn(), exit = fadeOut()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text("Still listening", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Ink)
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .clip(CircleShape)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    holding = true
                                    hideJob?.cancel()
                                    val unlockJob = scope.launch {
                                        delay(2_000L)
                                        onUnlock()
                                    }
                                    tryAwaitRelease()
                                    unlockJob.cancel()
                                    holding = false
                                    hideJob = scope.launch {
                                        delay(4_000L)
                                        hintVisible = false
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.NightsStay,
                        contentDescription = "Hold the moon to unlock",
                        tint = RoarlyTheme.Lantern,
                        modifier = Modifier
                            .size(54.dp)
                            .scale(moonScale),
                    )
                }
                Text("Hold the moon to unlock", style = RoarlyTheme.body(14.sp), color = RoarlyTheme.Ink)
            }
        }
    }
}

@Composable
fun PaywallSheet(
    reason: PaywallReason,
    onUnlockLocally: () -> Unit,
    onDismiss: () -> Unit,
) {
    val reasonCue = (reason as? PaywallReason.Sound)?.let { SoundCatalog.cue(it.cueID) }
    val emoji = reasonCue?.emoji ?: when (reason) {
        PaywallReason.CustomWords -> "✍️"
        PaywallReason.Watch -> "⌚"
        PaywallReason.Pocket -> "🌑"
        else -> "📖"
    }
    val headline = reasonCue?.let { "${it.name} is a Pro sound" } ?: when (reason) {
        PaywallReason.CustomWords -> "Your own words are part of Pro"
        PaywallReason.Watch -> "The watch remote is part of Pro"
        PaywallReason.Pocket -> "Pocket mode is part of Pro"
        else -> "Open the whole storybook"
    }

    NightSky {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(RoarlyTheme.Card),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = RoarlyTheme.Ink)
                }
            }

            Text(emoji, fontSize = 60.sp)
            Text(headline, style = RoarlyTheme.title(26.sp), color = RoarlyTheme.Moon, textAlign = TextAlign.Center)
            Text(
                "Roarly is free to use for good. Pro is optional: get it only if you want what it adds.",
                style = RoarlyTheme.body(15.sp),
                color = RoarlyTheme.Ink,
                textAlign = TextAlign.Center,
            )

            PlanCard(
                title = "Free, for good",
                already = true,
                lines = listOf(
                    "${SoundCatalog.freeCues.size} sounds: " + SoundCatalog.freeCues.joinToString(" ") { it.emoji },
                    "As many stories as you like, no time limit",
                    "Listening, Bedtime and Playtime, tap-to-play cards",
                ),
            )

            PlanCard(
                title = "Roarly Pro",
                already = false,
                lines = listOf(
                    "+${SoundCatalog.all.size - SoundCatalog.freeCues.size} more sounds: " + SoundCatalog.all.filter { !it.isFree }.take(14).joinToString(" ") { it.emoji } + " …",
                    "Your own words (\"Mister Whiskers\" plays the cat)",
                    "Pocket mode: a black, locked screen while it listens, so the phone can go face down or in a pocket",
                    "Wear OS watch remote: tap sounds or play them on the watch",
                    "Every sound we add later",
                ),
            )

            if (BuildConfig.DEBUG) {
                LanternButton(text = "Unlock Pro (Debug Preview)", onClick = onUnlockLocally)
            } else {
                Text(
                    "Google Play billing for Roarly Pro is coming soon.",
                    style = RoarlyTheme.body(14.sp),
                    color = RoarlyTheme.Ink,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun PlanCard(title: String, already: Boolean, lines: List<String>) {
    StoryCard(
        backgroundColor = if (already) RoarlyTheme.Card else RoarlyTheme.Lantern.copy(alpha = 0.08f),
        borderColor = if (already) RoarlyTheme.CardStroke else RoarlyTheme.Lantern.copy(alpha = 0.5f),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = RoarlyTheme.label(17.sp), color = RoarlyTheme.Moon)
                if (already) {
                    Text(
                        "You have this",
                        style = RoarlyTheme.label(12.sp),
                        color = RoarlyTheme.Ink,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(RoarlyTheme.Card)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            for (line in lines) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        imageVector = if (already) Icons.Default.Check else Icons.Default.Star,
                        contentDescription = null,
                        tint = if (already) RoarlyTheme.Ink else RoarlyTheme.Lantern,
                        modifier = Modifier
                            .padding(top = 3.dp)
                            .size(14.dp),
                    )
                    Text(line, style = RoarlyTheme.body(14.sp), color = if (already) RoarlyTheme.Ink else RoarlyTheme.Moon)
                }
            }
        }
    }
}

@Composable
fun WhatsNewSheet(onDismiss: () -> Unit) {
    val items = listOf(
        Triple("🦁", "Roarly for Android & Wear OS", "Tell any story out loud and Roarly adds all ${SoundCatalog.all.size} sound effects — animals, weather, doors, trains, places and magic — in English, Spanish and Mandarin."),
        Triple("🌙", "Bedtime & Playtime modes", "Bedtime keeps big sounds soft, asks before surprises, and gently fades out after quiet time. Say \"good night\" or \"the end\" to fade out loops."),
        Triple("⌚", "Wear OS watch remote & speaker", "Tap suggested sounds from your wrist, start or stop listening, or play sounds softly on your watch speaker."),
        Triple("🌑", "Pocket mode", "Turn the screen black and touch-locked while Roarly keeps listening in the background."),
    )
    NightSky {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("What's new", style = RoarlyTheme.title(22.sp), color = RoarlyTheme.Moon)
                TextButton(onClick = onDismiss) {
                    Text("Done", style = RoarlyTheme.label(16.sp), color = RoarlyTheme.Lantern)
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text("Version ${BuildConfig.VERSION_NAME}", style = RoarlyTheme.title(22.sp), color = RoarlyTheme.Moon)
                for ((emoji, title, body) in items) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(emoji, fontSize = 28.sp)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(title, style = RoarlyTheme.label(16.sp), color = RoarlyTheme.Moon)
                            Text(body, style = RoarlyTheme.body(14.sp), color = RoarlyTheme.Ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CreditsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val credits = remember {
        runCatching {
            context.assets.open("Sounds/CREDITS.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("Sounds made for Roarly.")
    }

    NightSky {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Sound credits", style = RoarlyTheme.title(22.sp), color = RoarlyTheme.Moon)
                TextButton(onClick = onDismiss) {
                    Text("Done", style = RoarlyTheme.label(16.sp), color = RoarlyTheme.Lantern)
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Text(credits, style = RoarlyTheme.body(12.sp), color = RoarlyTheme.Ink)
            }
        }
    }
}
