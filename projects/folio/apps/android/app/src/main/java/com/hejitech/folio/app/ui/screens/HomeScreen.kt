package com.hejitech.folio.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hejitech.folio.app.FolioUiState
import com.hejitech.folio.app.FolioViewModel
import com.hejitech.folio.app.HomeSpacing
import com.hejitech.folio.app.SharedPayload
import com.hejitech.folio.app.ui.theme.FolioColors
import com.hejitech.folio.core.model.ArtifactSummary
import com.hejitech.folio.core.model.HomeSections
import com.hejitech.folio.core.model.NewFile
import com.hejitech.folio.core.model.SearchHit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: FolioViewModel,
    state: FolioUiState,
    onOpenArtifact: (String) -> Unit,
    onOpenActivity: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<ArtifactSummary?>(null) }
    var menuArtifact by remember { mutableStateOf<ArtifactSummary?>(null) }

    val sections = remember(state.artifacts) { HomeSections.build(state.artifacts) }
    val allTags = remember(state.artifacts) {
        state.artifacts.flatMap { it.tagList }.distinct().sorted()
    }
    val rowPadding = when (state.spacing) {
        HomeSpacing.COMPACT -> 8.dp
        HomeSpacing.COMFORTABLE -> 12.dp
        HomeSpacing.SPACIOUS -> 16.dp
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Folio", fontWeight = FontWeight.Bold)
                        if (state.isLocalBackend) {
                            Surface(
                                color = FolioColors.Coral.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    "LOCAL",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FolioColors.Coral,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenActivity) {
                        Icon(Icons.Outlined.Notifications, contentDescription = "Activity")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreate = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "New artifact")
            }
        }
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.loadingArtifacts,
            onRefresh = { vm.refreshArtifacts() },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 92.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Search bar
                item(key = "search") {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = { vm.updateSearchQuery(it) },
                        placeholder = { Text("Search artifacts and files…") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { vm.updateSearchQuery("") }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Tag filter strip
                if (allTags.isNotEmpty()) {
                    item(key = "tags") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (tag in allTags) {
                                FilterChip(
                                    selected = state.selectedTag == tag,
                                    onClick = { vm.selectTag(tag) },
                                    label = { Text("#$tag", maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                    }
                }

                // Search results mode
                if (state.searchQuery.isNotBlank()) {
                    if (state.searching) {
                        item(key = "searching") {
                            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    } else {
                        val hits = state.searchHits.orEmpty()
                        if (hits.isEmpty()) {
                            item(key = "no-hits") {
                                Text(
                                    "No matching artifacts.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp)
                                )
                            }
                        } else {
                            items(hits, key = { "hit-${it.artifact.id}" }) { hit ->
                                SearchHitCard(hit = hit, onClick = { onOpenArtifact(hit.artifact.slug) })
                            }
                        }
                    }
                } else {
                    // Error banner
                    state.artifactsError?.let { err ->
                        item(key = "error") {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(err, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { vm.refreshArtifacts() }) { Text("Retry") }
                                }
                            }
                        }
                    }

                    // Stats strip
                    if (state.artifacts.isNotEmpty()) {
                        item(key = "stats") {
                            StatsStrip(
                                toReview = sections.suggestionsToReview,
                                changedToday = sections.changedToday,
                                openComments = sections.openComments
                            )
                        }
                    }

                    // Empty state
                    if (state.artifacts.isEmpty() && !state.loadingArtifacts) {
                        item(key = "empty") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.AutoAwesomeMotion,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text("No artifacts yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Create an artifact here or connect Claude, Gemini, or ChatGPT in Settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(onClick = onOpenSettings) {
                                    Text("Connect an agent")
                                }
                            }
                        }
                    }

                    // Needs Review
                    if (sections.review.isNotEmpty()) {
                        item(key = "hdr-review") {
                            SectionHeader("Needs review", tint = FolioColors.Coral)
                        }
                        items(sections.review, key = { "rev-${it.id}" }) { a ->
                            ArtifactRowCard(
                                artifact = a,
                                verticalPadding = rowPadding,
                                highlightReview = true,
                                onClick = { onOpenArtifact(a.slug) },
                                onLongClick = { menuArtifact = a },
                                onMoreClick = { menuArtifact = a }
                            )
                        }
                    }

                    // Favorites
                    if (sections.favorites.isNotEmpty()) {
                        item(key = "hdr-favs") {
                            SectionHeader("Favorites", tint = FolioColors.MustardInkLight)
                        }
                        item(key = "fav-chips") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                for (fav in sections.favorites) {
                                    AssistChip(
                                        onClick = { onOpenArtifact(fav.slug) },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.Star,
                                                contentDescription = null,
                                                tint = FolioColors.Mustard,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = {
                                            Text(fav.title, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Day groups: Today, This week, Earlier
                    for ((title, group) in sections.dayGroups) {
                        item(key = "hdr-$title") {
                            SectionHeader(title)
                        }
                        items(group, key = { "row-${it.id}" }) { a ->
                            ArtifactRowCard(
                                artifact = a,
                                verticalPadding = rowPadding,
                                highlightReview = false,
                                onClick = { onOpenArtifact(a.slug) },
                                onLongClick = { menuArtifact = a },
                                onMoreClick = { menuArtifact = a }
                            )
                        }
                    }
                }
            }
        }
    }

    // Artifact quick actions sheet
    menuArtifact?.let { artifact ->
        val ctx = LocalContext.current
        ModalBottomSheet(onDismissRequest = { menuArtifact = null }) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    artifact.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                ListItem(
                    headlineContent = { Text(if (artifact.isFavorite) "Remove favorite" else "Favorite") },
                    leadingContent = {
                        Icon(
                            if (artifact.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = null,
                            tint = FolioColors.Mustard
                        )
                    },
                    modifier = Modifier.clickable {
                        vm.toggleFavorite(artifact)
                        menuArtifact = null
                    }
                )
                HorizontalDivider()
                for (action in AgentCopyAction.entries) {
                    if (action == AgentCopyAction.COMMENTS && (artifact.unresolvedComments ?: 0) == 0) continue
                    if (action == AgentCopyAction.SUGGESTIONS && artifact.openSuggestions == 0) continue
                    ListItem(
                        headlineContent = { Text(action.label) },
                        leadingContent = {
                            Icon(
                                if (action.isPrompt) Icons.Outlined.AutoAwesome else Icons.Outlined.ContentCopy,
                                contentDescription = null
                            )
                        },
                        modifier = Modifier.clickable {
                            val text = action.text(artifact.title, artifact.slug, vm.api.webUrl(artifact.slug))
                            copyToClipboard(ctx, action.label, text)
                            vm.flash(action.copiedToast)
                            menuArtifact = null
                        }
                    )
                }
                HorizontalDivider()
                ListItem(
                    headlineContent = {
                        Text(
                            if (artifact.role == com.hejitech.folio.core.model.Role.OWNER) "Delete artifact" else "Leave artifact",
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    leadingContent = {
                        Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    },
                    modifier = Modifier.clickable {
                        confirmDelete = artifact
                        menuArtifact = null
                    }
                )
            }
        }
    }

    // Delete confirmation
    confirmDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete \"${target.title}\"?") },
            text = { Text("This removes the artifact and its history permanently.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteArtifact(target.slug)
                        confirmDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("Cancel") }
            }
        )
    }

    // Create new artifact dialog
    if (showCreate) {
        CreateArtifactDialog(
            onDismiss = { showCreate = false },
            onCreate = { title, desc, body ->
                val html = "<!doctype html><html><head><meta charset='utf-8'><title>$title</title></head><body><h1>$title</h1><p>${body.replace("\n", "<br>")}</p></body></html>"
                vm.createArtifact(title, desc, listOf(NewFile("index.html", content = html))) { slug ->
                    showCreate = false
                    onOpenArtifact(slug)
                }
            }
        )
    }
}

@Composable
private fun StatsStrip(toReview: Int, changedToday: Int, openComments: Int?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StatTile(label = "To review", value = toReview.toString(), accent = if (toReview > 0) FolioColors.Coral else null, modifier = Modifier.weight(1f))
        StatTile(label = "Today", value = changedToday.toString(), accent = null, modifier = Modifier.weight(1f))
        StatTile(label = "Comments", value = (openComments ?: 0).toString(), accent = if ((openComments ?: 0) > 0) FolioColors.MustardInkLight else null, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun StatTile(label: String, value: String, accent: Color?, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = accent ?: MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String, tint: Color? = null) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = tint ?: MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtifactRowCard(
    artifact: ArtifactSummary,
    verticalPadding: androidx.compose.ui.unit.Dp,
    highlightReview: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = if (highlightReview) 2.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = verticalPadding, bottom = verticalPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (artifact.isFavorite) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = "Favorite",
                            tint = FolioColors.Mustard,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = artifact.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "v${artifact.headVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = HomeSections.shortTime(artifact.updatedInstant),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (highlightReview && !artifact.reviewAgent.isNullOrBlank()) {
                        Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = artifact.reviewAgent!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = FolioColors.Coral,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (artifact.openSuggestions > 0) {
                        PillBadge("${artifact.openSuggestions} sug", FolioColors.Coral)
                    }
                    val openC = artifact.unresolvedComments ?: 0
                    if (openC > 0) {
                        PillBadge("$openC cmt", FolioColors.MustardInkLight)
                    }
                }
            }

            IconButton(onClick = onMoreClick) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
            }
        }
    }
}

@Composable
private fun PillBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun SearchHitCard(hit: SearchHit, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(hit.artifact.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (hit.artifact.description.isNotBlank()) {
                Text(
                    hit.artifact.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            for (f in hit.files.take(2)) {
                Text(
                    text = "${f.path}: ${f.excerpt}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CreateArtifactDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, description: String, body: String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New artifact") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Initial note or HTML") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(title.trim(), description.trim(), body) },
                enabled = title.isNotBlank()
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ShareCreateDialog(
    payload: SharedPayload,
    onDismiss: () -> Unit,
    onCreate: (title: String, description: String) -> Unit
) {
    var title by remember(payload) { mutableStateOf(payload.title) }
    var description by remember(payload) { mutableStateOf(payload.description) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share into Folio") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Artifact title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Files: ${payload.files.joinToString { it.path }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(title.trim(), description.trim()) },
                enabled = title.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
