package com.hejitech.roarly.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.roarly.app.BuildConfig
import com.hejitech.roarly.app.PaywallReason
import com.hejitech.roarly.app.RoarlyUiState
import com.hejitech.roarly.app.SoundOutput
import com.hejitech.roarly.core.Automation
import com.hejitech.roarly.core.SoundCatalog
import com.hejitech.roarly.core.StoryLanguage

@Composable
fun SettingsScreen(
    state: RoarlyUiState,
    onClose: () -> Unit,
    onSelectLanguage: (StoryLanguage) -> Unit,
    onSelectAutomation: (Automation) -> Unit,
    onSelectOutput: (SoundOutput) -> Unit,
    onSelectSleepMinutes: (Int) -> Unit,
    onToggleShowWords: (Boolean) -> Unit,
    onOpenPaywall: (PaywallReason) -> Unit,
    onOpenWhatsNew: () -> Unit,
) {
    val context = LocalContext.current
    var showCredits by remember { mutableStateOf(false) }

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
                Text("Settings", style = RoarlyTheme.title(22.sp), color = RoarlyTheme.Moon)
                TextButton(onClick = onClose) {
                    Text("Done", style = RoarlyTheme.label(16.sp), color = RoarlyTheme.Lantern)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // Language
                SectionHeader("LANGUAGE")
                StoryCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Story language", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (lang in StoryLanguage.all) {
                                ChoiceChip(
                                    text = lang.title,
                                    selected = state.language == lang,
                                    onClick = { onSelectLanguage(lang) },
                                )
                            }
                        }
                        val others = StoryLanguage.all.filter { it != state.language }.joinToString(" and ") { it.title }
                        Text(
                            "${state.language.hint} Roarly also listens in $others. The app's screens stay in English.",
                            style = RoarlyTheme.body(13.sp),
                            color = RoarlyTheme.Ink,
                        )
                    }
                }

                // Automation
                SectionHeader("HOW MUCH ROARLY DOES BY ITSELF")
                StoryCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (auto in Automation.entries) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                                    .background(if (state.automation == auto) RoarlyTheme.Lantern.copy(alpha = 0.16f) else RoarlyTheme.Card)
                                    .clickable { onSelectAutomation(auto) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    auto.title,
                                    style = RoarlyTheme.label(15.sp),
                                    color = if (state.automation == auto) RoarlyTheme.Lantern else RoarlyTheme.Moon,
                                )
                                if (state.automation == auto) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = RoarlyTheme.Lantern)
                                }
                            }
                        }
                        val footer = when (state.automation) {
                            Automation.AUTO -> "Plays whenever a sound fits; offers a tap only when it really isn't sure."
                            Automation.BALANCED -> "Plays when the story clearly calls for it (\"the lion roared\"); offers a tap when it might."
                            Automation.ASK -> "Plays only the sure ones by itself and offers the rest for you to tap."
                        }
                        Text(footer, style = RoarlyTheme.body(13.sp), color = RoarlyTheme.Ink)
                    }
                }

                // While you tell the story
                SectionHeader("WHILE YOU TELL THE STORY")
                StoryCard {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Play sounds on", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (out in SoundOutput.entries) {
                                    val enabled = out == SoundOutput.PHONE || (state.isWatchConnected && state.isPro)
                                    ChoiceChip(
                                        text = out.title,
                                        selected = state.output == out,
                                        enabled = enabled,
                                        onClick = { onSelectOutput(out) },
                                    )
                                }
                            }
                            val watchHint = when {
                                !state.isWatchConnected -> "Pair a Wear OS watch with Roarly installed to tap sounds from your wrist or play them on the watch speaker."
                                !state.isPro -> "The Wear OS watch remote is part of Roarly Pro."
                                else -> "Open Roarly on your watch to see suggestions there. The watch speaker is quiet: perfect for cuddles."
                            }
                            Text(watchHint, style = RoarlyTheme.body(13.sp), color = RoarlyTheme.Ink)
                        }

                        HorizontalDivider(color = RoarlyTheme.CardStroke)

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Bedtime sleep timer", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (mins in listOf(0, 5, 10, 15, 30)) {
                                    ChoiceChip(
                                        text = if (mins == 0) "Off" else "${mins}m",
                                        selected = state.bedtimeSleepMinutes == mins,
                                        onClick = { onSelectSleepMinutes(mins) },
                                    )
                                }
                            }
                            Text(
                                "In Bedtime mode, Roarly gently fades out and stops listening after quiet time.",
                                style = RoarlyTheme.body(13.sp),
                                color = RoarlyTheme.Ink,
                            )
                        }

                        HorizontalDivider(color = RoarlyTheme.CardStroke)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Show my words", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon)
                            Switch(checked = state.showWords, onCheckedChange = onToggleShowWords)
                        }
                    }
                }

                // Roarly Pro
                SectionHeader("ROARLY PRO")
                StoryCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.isPro) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = RoarlyTheme.Lantern)
                                Text(
                                    "The whole storybook is open. Thank you!",
                                    style = RoarlyTheme.label(15.sp),
                                    color = RoarlyTheme.Lantern,
                                )
                            }
                        } else {
                            Text(
                                "You're on Roarly Free: ${SoundCatalog.freeCues.size} sounds and as many stories as you like, for good. Pro adds the other ${SoundCatalog.all.size - SoundCatalog.freeCues.size} sounds, your own words, Pocket mode and the Wear OS watch remote.",
                                style = RoarlyTheme.body(14.sp),
                                color = RoarlyTheme.Ink,
                            )
                            TextButton(onClick = { onOpenPaywall(PaywallReason.Browse) }) {
                                Text("See what Pro adds", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Lantern)
                            }
                        }
                    }
                }

                // About
                SectionHeader("ABOUT")
                StoryCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SettingsActionRow("What's new", onClick = onOpenWhatsNew)
                        HorizontalDivider(color = RoarlyTheme.CardStroke)
                        SettingsActionRow("Sound credits", onClick = { showCredits = true })
                        HorizontalDivider(color = RoarlyTheme.CardStroke)
                        SettingsActionRow("Privacy policy", onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://tianhaoz95.github.io/hejitech-apps/roarly/privacy.html")))
                        })
                        HorizontalDivider(color = RoarlyTheme.CardStroke)
                        SettingsActionRow("Help & support", onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://tianhaoz95.github.io/hejitech-apps/roarly/support.html")))
                        })
                        HorizontalDivider(color = RoarlyTheme.CardStroke)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Version", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon)
                            Text(BuildConfig.VERSION_NAME, style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Ink)
                        }
                    }
                }

                Text(
                    "Roarly listens only while the lantern is lit. Your words are forgotten when the story ends. No account, no recordings, nothing stored.",
                    style = RoarlyTheme.body(13.sp),
                    color = RoarlyTheme.Ink.copy(alpha = 0.75f),
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }

    if (showCredits) {
        CreditsSheet(onDismiss = { showCredits = false })
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(title, style = RoarlyTheme.label(12.sp), color = RoarlyTheme.Ink, modifier = Modifier.padding(start = 4.dp))
}

@Composable
private fun ChoiceChip(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        style = RoarlyTheme.label(13.sp),
        color = when {
            !enabled -> RoarlyTheme.Ink.copy(alpha = 0.4f)
            selected -> RoarlyTheme.SkyDeep
            else -> RoarlyTheme.Ink
        },
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) RoarlyTheme.Lantern else RoarlyTheme.Card)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun SettingsActionRow(title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon)
        Spacer(Modifier.height(1.dp))
    }
}
