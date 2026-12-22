package com.hejitech.roarly.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.QuestionMark
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.roarly.app.RoarlyUiState
import com.hejitech.roarly.core.SoundCatalog
import com.hejitech.roarly.core.StoryMode
import com.hejitech.roarly.core.Suggestion
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoryScreen(
    state: RoarlyUiState,
    onToggleListening: () -> Unit,
    onSelectMode: (StoryMode) -> Unit,
    onOpenModesHelp: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
    onEnterPocket: () -> Unit,
    onTapCue: (String) -> Unit,
    onStopAmbient: (String) -> Unit,
) {
    // Periodic clock for 2.5s last-played emoji pop-up and 9s suggestion countdown bars.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.isListening, state.suggestions.isNotEmpty(), state.lastPlayed) {
        while (state.isListening || state.suggestions.isNotEmpty() || state.lastPlayed != null) {
            nowMs = System.currentTimeMillis()
            delay(150L)
        }
    }

    NightSky {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onOpenLibrary) {
                    Icon(
                        Icons.Default.LibraryMusic,
                        contentDescription = "Sound library",
                        tint = RoarlyTheme.Moon,
                    )
                }
                Text("Roarly", style = RoarlyTheme.title(22.sp), color = RoarlyTheme.Moon)
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = RoarlyTheme.Moon,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                ModePicker(
                    current = state.mode,
                    onSelect = onSelectMode,
                    onHelp = onOpenModesHelp,
                )

                Lantern(
                    state = state,
                    nowMs = nowMs,
                    onClick = onToggleListening,
                )

                if (state.isListening) {
                    PocketPill(isPro = state.isPro, onClick = onEnterPocket)
                }

                state.errorMessage?.let { err ->
                    StoryCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = RoarlyTheme.Ember)
                            Text(err, style = RoarlyTheme.body(15.sp), color = RoarlyTheme.Ember)
                        }
                    }
                }

                if (state.suggestions.isNotEmpty()) {
                    SuggestionRow(
                        suggestions = state.suggestions.take(3),
                        nowMs = nowMs,
                        onTap = onTapCue,
                    )
                }

                if (state.ambients.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("PLAYING NOW", style = RoarlyTheme.label(13.sp), color = RoarlyTheme.Ink)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (id in state.ambients) {
                                val cue = SoundCatalog.cue(id) ?: continue
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(RoarlyTheme.Card)
                                        .clickable { onStopAmbient(id) }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(cue.emoji, fontSize = 16.sp)
                                    Text(cue.name, style = RoarlyTheme.label(14.sp), color = RoarlyTheme.Moon)
                                    Icon(
                                        Icons.Default.Cancel,
                                        contentDescription = "Stop ${cue.name}",
                                        tint = RoarlyTheme.Ink,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.showWords && state.isListening) {
                    StoryCard {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (line in state.finishedLines.takeLast(2)) {
                                Text(line, style = RoarlyTheme.body(15.sp), color = RoarlyTheme.Ink.copy(alpha = 0.65f))
                            }
                            if (state.liveLine.isNotEmpty()) {
                                Text(state.liveLine, style = RoarlyTheme.body(17.sp), color = RoarlyTheme.Moon)
                            } else if (state.finishedLines.isEmpty()) {
                                Text(
                                    "Your words will show here…",
                                    style = RoarlyTheme.body(15.sp),
                                    color = RoarlyTheme.Ink.copy(alpha = 0.5f),
                                )
                            }
                        }
                    }
                }

                if (state.isListening) {
                    if (state.recent.isNotEmpty()) {
                        RecentStrip(
                            recent = state.recent,
                            isPro = state.isPro,
                            onTap = onTapCue,
                        )
                    }
                } else {
                    HintsCard()
                }
            }
        }
    }
}

@Composable
private fun ModePicker(
    current: StoryMode,
    onSelect: (StoryMode) -> Unit,
    onHelp: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (mode in StoryMode.entries) {
                val on = current == mode
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (on) RoarlyTheme.Lantern else RoarlyTheme.Card)
                        .clickable { onSelect(mode) }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (mode == StoryMode.BEDTIME) Icons.Default.NightsStay else Icons.Default.WbSunny,
                        contentDescription = null,
                        tint = if (on) RoarlyTheme.SkyDeep else RoarlyTheme.Ink,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        mode.title,
                        style = RoarlyTheme.label(15.sp),
                        color = if (on) RoarlyTheme.SkyDeep else RoarlyTheme.Ink,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(RoarlyTheme.Card)
                    .clickable(onClick = onHelp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.QuestionMark,
                    contentDescription = "What's the difference between Bedtime and Playtime?",
                    tint = RoarlyTheme.Ink,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Text(current.tagline, style = RoarlyTheme.body(14.sp), color = RoarlyTheme.Ink)
    }
}

@Composable
private fun Lantern(
    state: RoarlyUiState,
    nowMs: Long,
    onClick: () -> Unit,
) {
    val glowScale by animateFloatAsState(
        targetValue = if (state.isListening) 1f + state.level * 0.32f else 0.9f,
        animationSpec = tween(durationMillis = 220),
        label = "lanternGlow",
    )

    val activeCue = state.lastPlayed?.let { lp ->
        if (state.isListening && (nowMs - lp.atMs) < 2_500L) SoundCatalog.cue(lp.cueID) else null
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .size(230.dp)
                .semantics {
                    contentDescription = if (state.isListening) "Stop listening" else "Start listening"
                }
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(230.dp)
                    .scale(glowScale)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                RoarlyTheme.Lantern.copy(alpha = if (state.isListening) 0.55f else 0.18f),
                                Color.Transparent,
                            ),
                        ),
                        CircleShape,
                    ),
            )
            Box(
                modifier = Modifier
                    .size(176.dp)
                    .clip(CircleShape)
                    .background(RoarlyTheme.SkyDeep.copy(alpha = 0.78f))
                    .border(
                        width = 3.dp,
                        color = RoarlyTheme.Lantern.copy(alpha = if (state.isListening) 0.9f else 0.35f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    state.isStarting -> {
                        CircularProgressIndicator(color = RoarlyTheme.Lantern)
                    }
                    activeCue != null -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(activeCue.emoji, fontSize = 72.sp)
                            Text(activeCue.name, style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Lantern)
                        }
                    }
                    state.isListening -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = RoarlyTheme.Lantern,
                                modifier = Modifier.size(50.dp),
                            )
                            Text("Listening", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon.copy(alpha = 0.85f))
                        }
                    }
                    else -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Default.AutoStories,
                                contentDescription = null,
                                tint = RoarlyTheme.Lantern,
                                modifier = Modifier.size(50.dp),
                            )
                            Text("Start a story", style = RoarlyTheme.label(17.sp), color = RoarlyTheme.Moon)
                        }
                    }
                }
            }
        }

        val caption = when {
            state.isStarting -> state.status
            state.isListening && state.mode == StoryMode.BEDTIME -> "Tell your story. Soft sounds will follow along."
            state.isListening -> "Tell your story. Lions roar, rain falls, doors knock."
            else -> "Tap the lantern, then tell any story out loud."
        }
        Text(
            caption,
            style = RoarlyTheme.body(16.sp),
            color = RoarlyTheme.Ink,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PocketPill(isPro: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(RoarlyTheme.Card)
            .border(1.dp, RoarlyTheme.CardStroke, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.Bedtime, contentDescription = null, tint = RoarlyTheme.Moon, modifier = Modifier.size(18.dp))
        Text("Pocket mode", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon)
        if (!isPro) {
            Icon(Icons.Default.Lock, contentDescription = "Pro", tint = RoarlyTheme.Ink, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun SuggestionRow(
    suggestions: List<Suggestion>,
    nowMs: Long,
    onTap: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("TAP TO ADD", style = RoarlyTheme.label(13.sp), color = RoarlyTheme.Ink)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (s in suggestions) {
                val cue = SoundCatalog.cue(s.cueID) ?: continue
                val left = (1f - ((nowMs - s.createdAtMs).toFloat() / 9_000f)).coerceIn(0f, 1f)
                val shape = RoundedCornerShape(20.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(RoarlyTheme.Lantern.copy(alpha = 0.14f))
                        .border(1.dp, RoarlyTheme.Lantern.copy(alpha = 0.5f), shape)
                        .clickable { onTap(cue.id) }
                        .padding(vertical = 14.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(cue.emoji, fontSize = 36.sp)
                    Text(
                        cue.name,
                        style = RoarlyTheme.label(14.sp),
                        color = RoarlyTheme.Moon,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .width(60.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(RoarlyTheme.Card),
                    ) {
                        Box(
                            modifier = Modifier
                                .width((60f * left).dp)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(RoarlyTheme.Lantern.copy(alpha = 0.85f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentStrip(
    recent: List<String>,
    isPro: Boolean,
    onTap: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("AGAIN!", style = RoarlyTheme.label(13.sp), color = RoarlyTheme.Ink)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (id in recent) {
                val cue = SoundCatalog.cue(id) ?: continue
                val unlocked = cue.isFree || isPro
                val shape = RoundedCornerShape(18.dp)
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(shape)
                        .background(RoarlyTheme.Card)
                        .clickable { onTap(id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    ) {
                        Text(cue.emoji, fontSize = 28.sp)
                        Text(
                            cue.name,
                            style = RoarlyTheme.label(11.sp),
                            color = RoarlyTheme.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!unlocked) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = "Locked",
                            tint = RoarlyTheme.Ink,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HintsCard() {
    val lines = listOf(
        "🦁" to "“Suddenly, a lion roared!”",
        "🌧️" to "“And then it started to rain…”",
        "🚪" to "“Knock knock! Who's there?”",
        "🐯" to "“A tiger is chasing you!”",
    )
    StoryCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("TRY SAYING", style = RoarlyTheme.label(13.sp), color = RoarlyTheme.Ink)
            for ((emoji, line) in lines) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(emoji, fontSize = 24.sp)
                    Text(line, style = RoarlyTheme.body(16.sp), color = RoarlyTheme.Moon)
                }
            }
            Text(
                "If the tiger is running away, Roarly stays quiet. When it isn't sure, it offers a sound for you to tap.",
                style = RoarlyTheme.body(14.sp),
                color = RoarlyTheme.Ink.copy(alpha = 0.8f),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
