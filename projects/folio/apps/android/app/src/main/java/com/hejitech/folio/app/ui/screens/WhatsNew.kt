package com.hejitech.folio.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

object WhatsNew {
    const val CURRENT_VERSION = "0.3.10"

    data class Item(val title: String, val text: String)
    data class Release(val version: String, val items: List<Item>)

    val releases = listOf(
        Release(
            version = "0.3.10",
            items = listOf(
                Item(
                    "The free plan is changing",
                    "From February 1, 2027, the free plan holds 10 artifacts and 100 saves a month. Every agent, review and sharing feature stays included, and your artifacts are never deleted to make room."
                ),
                Item(
                    "See your saves",
                    "Settings now counts this month's saves: each new version, whether you or an agent made it. Reading, comments, open suggestions and live data don't count."
                )
            )
        ),
        Release(
            version = "0.3.9",
            items = listOf(
                Item(
                    "Easier reading on round watches",
                    "Artifacts on your watch now stay inside a round screen, show a scrollbar while you scroll, and wide tables read as one card per row."
                )
            )
        ),
        Release(
            version = "0.3.8",
            items = listOf(
                Item(
                    "Monthly usage in Settings",
                    "See your storage, monthly web/app and MCP agent requests, and artifact counts right in Settings on web, Android, and your watch."
                ),
                Item(
                    "Automatic retention",
                    "Optionally keep only the most recent N artifacts and N versions per artifact to save space. Favorite artifacts are never deleted or pruned."
                ),
                Item(
                    "Folio on Android & Wear OS",
                    "Browse, search, preview, review suggestions, comment, share into Folio, and read or comment right from your Wear OS watch."
                )
            )
        ),
        Release(
            version = "0.3.7",
            items = listOf(
                Item(
                    "Folio on your watch",
                    "Browse your artifacts, read them in Reader Mode or Full Page, and leave comments right from your wrist."
                )
            )
        ),
        Release(
            version = "0.3.5",
            items = listOf(
                Item(
                    "Tags on artifacts",
                    "Organize artifacts with tags, filter your list or search by tag, and let your agents tag and find artifacts the same way."
                )
            )
        )
    )

    fun shouldShow(seen: String): Boolean = seen.isNotEmpty() && seen != CURRENT_VERSION
}

@Composable
fun WhatsNewDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What's new") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                for (release in WhatsNew.releases) {
                    item(key = "hdr-${release.version}") {
                        Text(
                            text = if (release.version == WhatsNew.CURRENT_VERSION) "Version ${release.version}" else release.version,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items(release.items, key = { "${release.version}-${it.title}" }) { item ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(item.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
