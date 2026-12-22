package com.hejitech.roarly.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Watch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import com.hejitech.roarly.core.SoundCatalog
import com.hejitech.roarly.core.WatchLink

private val LanternColor = Color(0xFFFFC757)
private val NightTop = Color(0xFF141438)
private val NightBottom = Color(0xFF08081C)
private val MoonColor = Color(0xFFEDE8D9)
private val InkColor = Color(0xFFB3B3D9)
private val CardColor = Color.White.copy(alpha = 0.12f)

class WearMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchBridge.init(applicationContext)
        if (BuildConfig.DEBUG && intent?.getBooleanExtra("demoState", false) == true) {
            WatchBridge.applyDemoState()
        }

        setContent {
            MaterialTheme {
                val state by WatchBridge.state.collectAsState()
                val reachable by WatchBridge.reachable.collectAsState()

                LaunchedEffect(Unit) {
                    if (!(BuildConfig.DEBUG && intent?.getBooleanExtra("demoState", false) == true)) {
                        WatchBridge.hello()
                    }
                }

                WatchRootScreen(
                    state = state,
                    reachable = reachable,
                    onToggleListening = { WatchBridge.toggleListening() },
                    onTapCue = { WatchBridge.tap(it) },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!(BuildConfig.DEBUG && intent?.getBooleanExtra("demoState", false) == true)) {
            WatchBridge.hello()
        }
    }
}

@Composable
private fun WatchRootScreen(
    state: WatchLink.State,
    reachable: Boolean,
    onToggleListening: () -> Unit,
    onTapCue: (String) -> Unit,
) {
    val listState = rememberScalingLazyListState()

    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(NightTop, NightBottom))),
        ) {
            ScalingLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 28.dp, bottom = 36.dp, start = 10.dp, end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "title") {
                    Text(
                        "Roarly",
                        color = MoonColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                if (!state.isPro && state.listening) {
                    item(key = "pro-notice") {
                        Text(
                            "The watch remote is part of Roarly Pro. Open it on your phone.",
                            color = InkColor,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }

                item(key = "listen") {
                    Chip(
                        onClick = onToggleListening,
                        enabled = reachable,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ChipDefaults.chipColors(
                            backgroundColor = if (state.listening) LanternColor else CardColor,
                            contentColor = if (state.listening) NightBottom else MoonColor,
                            disabledBackgroundColor = CardColor.copy(alpha = 0.5f),
                            disabledContentColor = InkColor.copy(alpha = 0.6f),
                        ),
                        icon = {
                            Icon(
                                imageVector = if (state.listening) Icons.Default.GraphicEq else Icons.Default.AutoStories,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                        },
                        label = {
                            Text(
                                text = if (state.listening) "Listening · stop" else "Start a story",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }

                if (!reachable) {
                    item(key = "open-phone") {
                        Text(
                            "Open Roarly on your phone",
                            color = InkColor,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                if (state.isPro) {
                    if (state.suggestions.isNotEmpty()) {
                        item(key = "sec-suggest") { SectionLabel("Tap to add") }
                        items(state.suggestions, key = { "sug-$it" }) { id ->
                            CueChip(cueID = id, highlighted = true, trailingClose = false, onClick = { onTapCue(id) })
                        }
                    }

                    if (state.ambients.isNotEmpty()) {
                        item(key = "sec-ambient") { SectionLabel("Playing now") }
                        items(state.ambients, key = { "amb-$it" }) { id ->
                            CueChip(cueID = id, highlighted = false, trailingClose = true, onClick = { onTapCue(id) })
                        }
                    }

                    if (state.recent.isNotEmpty()) {
                        item(key = "sec-recent") { SectionLabel("Again") }
                        val rows = state.recent.take(6).chunked(3)
                        items(rows.size, key = { "rec-row-$it" }) { idx ->
                            val row = rows[idx]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            ) {
                                for (id in row) {
                                    val cue = SoundCatalog.cue(id) ?: continue
                                    Button(
                                        onClick = { onTapCue(id) },
                                        modifier = Modifier.size(46.dp),
                                        colors = ButtonDefaults.buttonColors(backgroundColor = CardColor),
                                    ) {
                                        Text(cue.emoji, fontSize = 20.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                if (state.soundsOnWatch) {
                    item(key = "on-watch") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Icon(Icons.Default.Watch, contentDescription = null, tint = InkColor, modifier = Modifier.size(14.dp))
                            Text("Sounds play on this watch", color = InkColor, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = LanternColor,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, start = 6.dp),
    )
}

@Composable
private fun CueChip(
    cueID: String,
    highlighted: Boolean,
    trailingClose: Boolean,
    onClick: () -> Unit,
) {
    val cue = SoundCatalog.cue(cueID) ?: return
    Chip(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = ChipDefaults.chipColors(
            backgroundColor = if (highlighted) LanternColor else CardColor,
            contentColor = if (highlighted) NightBottom else MoonColor,
        ),
        label = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(cue.emoji, fontSize = 18.sp)
                Spacer(Modifier.size(8.dp))
                Text(
                    cue.name,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (trailingClose) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Stop ${cue.name}",
                        tint = InkColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        },
    )
}
