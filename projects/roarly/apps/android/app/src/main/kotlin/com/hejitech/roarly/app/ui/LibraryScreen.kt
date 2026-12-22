package com.hejitech.roarly.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.roarly.app.PaywallReason
import com.hejitech.roarly.app.RoarlyUiState
import com.hejitech.roarly.core.Cue
import com.hejitech.roarly.core.CueCategory
import com.hejitech.roarly.core.CueKind
import com.hejitech.roarly.core.SoundCatalog

private enum class LibraryFilter(val title: String) {
    ALL("All"),
    LOOPS("Loops"),
    CUSTOM("Custom words"),
    MUTED("Muted"),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    state: RoarlyUiState,
    onClose: () -> Unit,
    onPreview: (Cue) -> Unit,
    onOpenPaywall: (PaywallReason) -> Unit,
    onToggleMuted: (Cue) -> Unit,
    onSaveCustomWords: (String, List<String>) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var editingCue by remember { mutableStateOf<Cue?>(null) }

    val query = search.trim().lowercase()
    val lexicon = state.language.lexicon

    val filteredByCategory = remember(query, filter, state.customWords, state.disabledCueIDs, state.language) {
        CueCategory.entries.mapNotNull { cat ->
            val cues = SoundCatalog.all.filter { cue ->
                if (cue.category != cat) return@filter false
                when (filter) {
                    LibraryFilter.ALL -> true
                    LibraryFilter.LOOPS -> cue.kind == CueKind.AMBIENT
                    LibraryFilter.CUSTOM -> (state.customWords[cue.id] ?: emptyList()).isNotEmpty()
                    LibraryFilter.MUTED -> cue.id in state.disabledCueIDs
                } && (query.isEmpty() || matchesQuery(cue, query, lexicon, state.customWords[cue.id].orEmpty()))
            }
            if (cues.isEmpty()) null else cat to cues
        }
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
                Text("Sounds", style = RoarlyTheme.title(22.sp), color = RoarlyTheme.Moon)
                TextButton(onClick = onClose) {
                    Text("Done", style = RoarlyTheme.label(16.sp), color = RoarlyTheme.Lantern)
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search ${SoundCatalog.all.size} sounds or words", color = RoarlyTheme.Ink) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = RoarlyTheme.Ink) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear", tint = RoarlyTheme.Ink)
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = RoarlyTheme.Lantern,
                    unfocusedBorderColor = RoarlyTheme.CardStroke,
                    focusedContainerColor = RoarlyTheme.Card,
                    unfocusedContainerColor = RoarlyTheme.Card,
                    focusedTextColor = RoarlyTheme.Moon,
                    unfocusedTextColor = RoarlyTheme.Moon,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (f in LibraryFilter.entries) {
                    val on = filter == f
                    val badge = when (f) {
                        LibraryFilter.MUTED -> state.disabledCueIDs.size.takeIf { it > 0 }?.toString()
                        LibraryFilter.CUSTOM -> state.customWords.size.takeIf { it > 0 }?.toString()
                        else -> null
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (on) RoarlyTheme.Lantern else RoarlyTheme.Card)
                            .clickable { filter = f }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            f.title,
                            style = RoarlyTheme.label(14.sp),
                            color = if (on) RoarlyTheme.SkyDeep else RoarlyTheme.Ink,
                            maxLines = 1,
                            softWrap = false,
                        )
                        if (badge != null) {
                            Text(
                                badge,
                                style = RoarlyTheme.label(11.sp),
                                color = if (on) RoarlyTheme.SkyDeep else RoarlyTheme.Lantern,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background((if (on) RoarlyTheme.SkyDeep else RoarlyTheme.Lantern).copy(alpha = 0.2f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (!state.isPro && query.isEmpty() && filter == LibraryFilter.ALL) {
                    item(key = "pro-banner") {
                        StoryCard(modifier = Modifier.clickable { onOpenPaywall(PaywallReason.Browse) }) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Default.LockOpen, contentDescription = null, tint = RoarlyTheme.Lantern, modifier = Modifier.size(28.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "${SoundCatalog.freeCues.size} of ${SoundCatalog.all.size} sounds are open",
                                        style = RoarlyTheme.label(16.sp),
                                        color = RoarlyTheme.Moon,
                                    )
                                    Text(
                                        "Open the whole storybook to hear them all.",
                                        style = RoarlyTheme.body(14.sp),
                                        color = RoarlyTheme.Ink,
                                    )
                                }
                            }
                        }
                    }
                }

                if (filteredByCategory.isEmpty()) {
                    item(key = "empty") {
                        StoryCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("No sounds match", style = RoarlyTheme.label(16.sp), color = RoarlyTheme.Moon)
                                val hint = when (filter) {
                                    LibraryFilter.CUSTOM -> "Hold any sound to add your own trigger words, like a pet or toy's name."
                                    LibraryFilter.MUTED -> "Hold any sound to mute it so it won't trigger during stories."
                                    else -> "Try searching by animal, place, or the sound word it makes."
                                }
                                Text(hint, style = RoarlyTheme.body(14.sp), color = RoarlyTheme.Ink, textAlign = TextAlign.Center)
                            }
                        }
                    }
                } else {
                    for ((category, cues) in filteredByCategory) {
                        item(key = "header-${category.name}") {
                            Text(category.title, style = RoarlyTheme.title(20.sp), color = RoarlyTheme.Moon)
                        }
                        val rows = cues.chunked(3)
                        items(rows.size, key = { idx -> "${category.name}-$idx" }) { idx ->
                            val rowCues = rows[idx]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                for (cue in rowCues) {
                                    SoundTile(
                                        cue = cue,
                                        unlocked = cue.isFree || state.isPro,
                                        muted = cue.id in state.disabledCueIDs,
                                        hasCustomWords = !state.customWords[cue.id].isNullOrEmpty(),
                                        isPro = state.isPro,
                                        onTap = {
                                            if (cue.isFree || state.isPro) onPreview(cue) else onOpenPaywall(PaywallReason.Sound(cue.id))
                                        },
                                        onEditWords = {
                                            if (state.isPro) editingCue = cue else onOpenPaywall(PaywallReason.CustomWords)
                                        },
                                        onToggleMuted = { onToggleMuted(cue) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(3 - rowCues.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                item(key = "footer") {
                    Text(
                        "Tap a sound to hear it. Hold one to add your own words or mute it during stories.",
                        style = RoarlyTheme.body(14.sp),
                        color = RoarlyTheme.Ink,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )
                }
            }
        }
    }

    editingCue?.let { cue ->
        CustomWordsDialog(
            cue = cue,
            existingTriggers = state.language.lexicon.words(cue).triggers.take(5),
            initialWords = state.customWords[cue.id].orEmpty(),
            isMuted = cue.id in state.disabledCueIDs,
            onToggleMuted = { onToggleMuted(cue) },
            onSave = { words ->
                onSaveCustomWords(cue.id, words)
                editingCue = null
            },
            onDismiss = { editingCue = null },
        )
    }
}

private fun matchesQuery(
    cue: Cue,
    query: String,
    lexicon: com.hejitech.roarly.core.Lexicon,
    customWords: List<String>,
): Boolean {
    if (cue.name.lowercase().contains(query) || cue.id.lowercase().contains(query) || cue.emoji.contains(query)) return true
    val words = lexicon.words(cue)
    if (words.triggers.any { it.lowercase().contains(query) }) return true
    if (words.soundWords.any { it.lowercase().contains(query) }) return true
    if (customWords.any { it.lowercase().contains(query) }) return true
    return false
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SoundTile(
    cue: Cue,
    unlocked: Boolean,
    muted: Boolean,
    hasCustomWords: Boolean,
    isPro: Boolean,
    onTap: () -> Unit,
    onEditWords: () -> Unit,
    onToggleMuted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(shape)
                .background(RoarlyTheme.Card)
                .border(1.dp, RoarlyTheme.CardStroke, shape)
                .combinedClickable(
                    onClick = onTap,
                    onLongClick = { if (unlocked) menuExpanded = true },
                )
                .padding(horizontal = 6.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    cue.emoji,
                    fontSize = 32.sp,
                    modifier = Modifier.alpha(if (unlocked && !muted) 1f else 0.4f),
                )
                Text(
                    cue.name,
                    style = RoarlyTheme.label(12.sp),
                    color = if (unlocked && !muted) RoarlyTheme.Moon else RoarlyTheme.Ink.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (muted) {
                    Text("muted", style = RoarlyTheme.label(10.sp), color = RoarlyTheme.Ember.copy(alpha = 0.85f))
                } else if (cue.kind == CueKind.AMBIENT) {
                    Text("loops", style = RoarlyTheme.label(10.sp), color = RoarlyTheme.Lantern.copy(alpha = 0.8f))
                }
            }

            if (!unlocked) {
                Icon(
                    Icons.Default.Lock,
                    contentDescription = "Locked",
                    tint = RoarlyTheme.Ink,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(13.dp),
                )
            } else if (muted) {
                Icon(
                    Icons.Default.VolumeOff,
                    contentDescription = "Muted",
                    tint = RoarlyTheme.Ember,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(13.dp),
                )
            } else if (hasCustomWords) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Custom words",
                    tint = RoarlyTheme.Lantern,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(13.dp),
                )
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("Play") },
                onClick = {
                    menuExpanded = false
                    onTap()
                },
            )
            DropdownMenuItem(
                text = { Text(if (isPro) "Your words for it…" else "Your words for it… (Pro)") },
                onClick = {
                    menuExpanded = false
                    onEditWords()
                },
            )
            DropdownMenuItem(
                text = { Text(if (muted) "Unmute in stories" else "Mute in stories") },
                onClick = {
                    menuExpanded = false
                    onToggleMuted()
                },
            )
        }
    }
}

@Composable
private fun CustomWordsDialog(
    cue: Cue,
    existingTriggers: List<String>,
    initialWords: List<String>,
    isMuted: Boolean,
    onToggleMuted: () -> Unit,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var words by remember { mutableStateOf(initialWords) }
    var draft by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${cue.emoji} ${cue.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Roarly already listens for: ${existingTriggers.joinToString(", ")}.",
                    style = RoarlyTheme.body(14.sp),
                    color = RoarlyTheme.Ink,
                )
                for (w in words) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(w, style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon)
                        IconButton(onClick = { words = words.filter { it != w } }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove $w", tint = RoarlyTheme.Ink)
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("e.g. Mister Whiskers") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            val w = draft.trim().lowercase()
                            if (w.isNotEmpty() && w !in words) {
                                words = words + w
                                draft = ""
                            }
                        },
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add word", tint = RoarlyTheme.Lantern)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Mute in stories", style = RoarlyTheme.label(15.sp), color = RoarlyTheme.Moon)
                    Switch(checked = isMuted, onCheckedChange = { onToggleMuted() })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(words) }) {
                Text("Save", color = RoarlyTheme.Lantern)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = RoarlyTheme.Ink)
            }
        },
    )
}
