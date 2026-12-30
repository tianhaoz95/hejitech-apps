package com.hejitech.toddlercam.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class WhatsNewNoteItem(val emoji: String, val title: String, val text: String)
data class WhatsNewRelease(val version: String, val month: String, val notes: List<WhatsNewNoteItem>)

/**
 * The Android app's own release notes: shown once in Parent Hub after an update and anytime
 * from Parent Hub › What's New. Every release puts an entry first and sets CURRENT_VERSION,
 * in step with the iPhone app's WhatsNewView.swift (release.env's release_check refuses a
 * version either one leaves out).
 */
object WhatsNew {
    const val CURRENT_VERSION = "1.2.15"
    private const val SEEN = "whats_new_seen"

    val releases = listOf(
        WhatsNewRelease(
            version = "1.2.15",
            month = "December 2026",
            notes = listOf(
                WhatsNewNoteItem(
                    emoji = "⌚",
                    title = "Watch Remote Polish",
                    text = "The Wear OS watch remote now shows a scrollbar while you scroll its lists, so you always know where you are."
                ),
            ),
        ),
        WhatsNewRelease(
            version = "1.2.14",
            month = "December 2026",
            notes = listOf(
                WhatsNewNoteItem(
                    emoji = "✉️",
                    title = "Parent Feedback Delivery",
                    text = "Feedback sent from the parent area now goes to our new feedback service, so your notes keep reaching us."
                ),
            ),
        ),
        WhatsNewRelease(
            version = "1.2.13",
            month = "November 2026",
            notes = listOf(
                WhatsNewNoteItem(
                    emoji = "✨",
                    title = "What's New in ToddlerCam",
                    text = "See newly added camera features and updates right in Parent Hub, and revisit past releases anytime."
                ),
            )
        ),
        WhatsNewRelease(
            version = "1.2.12",
            month = "November 2026",
            notes = listOf(
                WhatsNewNoteItem(
                    emoji = "☀️",
                    title = "Fresh Sunny Cam Icon",
                    text = "A cheerful, sunny new app icon across Android, Wear OS, iPhone, and Apple Watch."
                ),
            )
        ),
        WhatsNewRelease(
            version = "1.2.11",
            month = "November 2026",
            notes = listOf(
                WhatsNewNoteItem(
                    emoji = "🎬",
                    title = "Video Recording & Dual-Camera Capture",
                    text = "Switch between Photo and Video modes right on the toddler camera, with concurrent dual-camera support on supported devices."
                ),
                WhatsNewNoteItem(
                    emoji = "🖼️",
                    title = "Keepsake Composites",
                    text = "Capture front and back views together into shareable keepsakes saved straight to your gallery."
                ),
            )
        ),
        WhatsNewRelease(
            version = "1.2.10",
            month = "November 2026",
            notes = listOf(
                WhatsNewNoteItem(
                    emoji = "⌚",
                    title = "Android & Wear OS Launch",
                    text = "ToddlerCam arrives on Android and Wear OS with the chunky toddler shutter, magic bubble lock, emoji masks, soundboard, and wrist remote."
                ),
            )
        ),
    )

    private fun prefs(context: Context) = context.getSharedPreferences("toddlercam", Context.MODE_PRIVATE)

    /** True once per version after an update (not on a fresh install). */
    fun shouldShow(context: Context): Boolean {
        val seen = prefs(context).getString(SEEN, null)
        if (seen == null) {
            markSeen(context)
            return false
        }
        return seen != CURRENT_VERSION
    }

    fun markSeen(context: Context) {
        prefs(context).edit().putString(SEEN, CURRENT_VERSION).apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { WhatsNew.markSeen(context) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF1E1E1E),
        contentColor = Color.White,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .testTag("whats-new"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    text = "What's New in ToddlerCam",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
            items(WhatsNew.releases) { release ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF2A2A2A))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "v${release.version} · ${release.month}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFB74D),
                    )
                    for (note in release.notes) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF3E3426)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(note.emoji, fontSize = 18.sp)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = note.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                                Text(
                                    text = note.text,
                                    fontSize = 13.sp,
                                    color = Color(0xFFC4C4CC),
                                    lineHeight = 18.sp,
                                )
                            }
                        }
                    }
                }
            }
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .padding(bottom = 24.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFB74D)),
                ) {
                    Text("Continue", fontWeight = FontWeight.Bold, color = Color(0xFF1E1E1E))
                }
            }
        }
    }
}
