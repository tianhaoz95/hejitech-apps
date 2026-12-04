package com.hejitech.folio.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.hejitech.folio.app.FolioUiState
import com.hejitech.folio.app.FolioViewModel
import com.hejitech.folio.app.ui.theme.FolioColors
import com.hejitech.folio.core.model.*
import kotlinx.coroutines.launch

private enum class ArtifactTab(val label: String) {
    PREVIEW("Preview"),
    REVIEW("Review"),
    COMMENTS("Comments"),
    HISTORY("History")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactScreen(
    slug: String,
    vm: FolioViewModel,
    state: FolioUiState,
    onBack: () -> Unit,
    onOpenArtifact: (String) -> Unit,
    onOpenBrowser: (String) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(ArtifactTab.PREVIEW) }
    var detail by remember { mutableStateOf<ArtifactDetail?>(null) }
    var renderUrl by remember { mutableStateOf<String?>(null) }
    var suggestions by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
    var comments by remember { mutableStateOf<List<Comment>>(emptyList()) }
    var showResolved by remember { mutableStateOf(false) }
    var versions by remember { mutableStateOf<List<Version>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    var zoomPercent by remember { mutableIntStateOf(state.defaultZoom) }
    var fitToScreen by remember { mutableStateOf(state.fitDesktop) }

    var showInfoSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showSharingSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var selectedSuggestion by remember { mutableStateOf<Int?>(null) }
    var selectedVersionDiff by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var confirmRestoreVersion by remember { mutableStateOf<Int?>(null) }

    val summary = state.artifacts.firstOrNull { it.slug == slug }

    suspend fun loadAll() {
        loading = true
        error = null
        try {
            val d = vm.api.artifact(slug)
            detail = d
            renderUrl = runCatching { vm.api.renderUrl(slug, version = d.head.number) }.getOrNull()
            suggestions = runCatching { vm.api.suggestions(slug) }.getOrDefault(emptyList())
            comments = runCatching { vm.api.comments(slug, resolved = showResolved) }.getOrDefault(emptyList())
            versions = runCatching { vm.api.versions(slug) }.getOrDefault(emptyList())
        } catch (e: Exception) {
            error = e.message ?: "Failed to load artifact."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(slug) { loadAll() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = detail?.artifact?.title ?: summary?.title ?: slug,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        detail?.let { d ->
                            Text(
                                text = "v${d.head.number} · ${d.head.agent}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (tab == ArtifactTab.PREVIEW) {
                        IconButton(onClick = { zoomPercent = if (zoomPercent >= 150) 85 else zoomPercent + 15 }) {
                            Icon(Icons.Outlined.FormatSize, contentDescription = "Zoom ($zoomPercent%)")
                        }
                    }
                    IconButton(onClick = { showSharingSheet = true }) {
                        Icon(Icons.Outlined.Share, contentDescription = "Sharing")
                    }
                    IconButton(onClick = { showInfoSheet = true }) {
                        Icon(Icons.Outlined.Info, contentDescription = "Info and actions")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == ArtifactTab.PREVIEW,
                    onClick = { tab = ArtifactTab.PREVIEW },
                    icon = { Icon(Icons.Outlined.Visibility, contentDescription = null) },
                    label = { Text("Preview", maxLines = 1, softWrap = false) }
                )
                NavigationBarItem(
                    selected = tab == ArtifactTab.REVIEW,
                    onClick = { tab = ArtifactTab.REVIEW },
                    icon = {
                        val open = detail?.openSuggestions ?: 0
                        BadgedBox(badge = { if (open > 0) Badge { Text("$open") } }) {
                            Icon(Icons.Outlined.FactCheck, contentDescription = null)
                        }
                    },
                    label = { Text("Review", maxLines = 1, softWrap = false) }
                )
                NavigationBarItem(
                    selected = tab == ArtifactTab.COMMENTS,
                    onClick = { tab = ArtifactTab.COMMENTS },
                    icon = {
                        val open = detail?.unresolvedComments ?: 0
                        BadgedBox(badge = { if (open > 0) Badge { Text("$open") } }) {
                            Icon(Icons.Outlined.Forum, contentDescription = null)
                        }
                    },
                    label = { Text("Comments", maxLines = 1, softWrap = false) }
                )
                NavigationBarItem(
                    selected = tab == ArtifactTab.HISTORY,
                    onClick = { tab = ArtifactTab.HISTORY },
                    icon = { Icon(Icons.Outlined.History, contentDescription = null) },
                    label = { Text("History", maxLines = 1, softWrap = false) }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            if (loading && detail == null) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (error != null && detail == null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { scope.launch { loadAll() } }) { Text("Retry") }
                }
            } else {
                when (tab) {
                    ArtifactTab.PREVIEW -> PreviewTab(
                        renderUrl = renderUrl,
                        zoomPercent = zoomPercent,
                        fitToScreen = fitToScreen,
                        onToggleFit = { fitToScreen = !fitToScreen },
                        onOpenExternal = { renderUrl?.let(onOpenBrowser) }
                    )
                    ArtifactTab.REVIEW -> ReviewTab(
                        suggestions = suggestions,
                        canReview = detail?.role?.canReview == true,
                        onSelect = { selectedSuggestion = it.number }
                    )
                    ArtifactTab.COMMENTS -> CommentsTab(
                        comments = comments,
                        showResolved = showResolved,
                        onToggleShowResolved = {
                            showResolved = !showResolved
                            scope.launch {
                                comments = runCatching { vm.api.comments(slug, resolved = showResolved) }.getOrDefault(emptyList())
                            }
                        },
                        onPost = { text, replyTo ->
                            scope.launch {
                                try {
                                    vm.api.comment(slug, bodyText = text, version = detail?.head?.number, replyTo = replyTo)
                                    loadAll()
                                    vm.refreshArtifacts()
                                } catch (e: Exception) {
                                    vm.flash(e.message ?: "Couldn't post comment.")
                                }
                            }
                        },
                        onToggleResolve = { c ->
                            scope.launch {
                                try {
                                    vm.api.resolve(slug, c.id, resolved = !c.resolved)
                                    loadAll()
                                    vm.refreshArtifacts()
                                } catch (e: Exception) {
                                    vm.flash(e.message ?: "Couldn't update comment.")
                                }
                            }
                        }
                    )
                    ArtifactTab.HISTORY -> HistoryTab(
                        versions = versions,
                        canEdit = detail?.role?.canEdit == true,
                        headNumber = detail?.head?.number ?: 1,
                        onDiff = { from, to -> selectedVersionDiff = from to to },
                        onRestore = { confirmRestoreVersion = it }
                    )
                }
            }
        }
    }

    // Suggestion Detail modal
    selectedSuggestion?.let { num ->
        SuggestionDetailSheet(
            slug = slug,
            number = num,
            vm = vm,
            canReview = detail?.role?.canReview == true,
            onDismiss = { selectedSuggestion = null },
            onReviewed = {
                selectedSuggestion = null
                scope.launch {
                    loadAll()
                    vm.refreshArtifacts()
                }
            },
            onOpenPreview = { url -> onOpenBrowser(url) }
        )
    }

    // Version Diff modal
    selectedVersionDiff?.let { (from, to) ->
        VersionDiffSheet(
            slug = slug,
            from = from,
            to = to,
            vm = vm,
            onDismiss = { selectedVersionDiff = null }
        )
    }

    // Restore confirmation
    confirmRestoreVersion?.let { vNum ->
        AlertDialog(
            onDismissRequest = { confirmRestoreVersion = null },
            title = { Text("Restore v$vNum?") },
            text = { Text("This creates a new version with the files from v$vNum.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = vNum
                    confirmRestoreVersion = null
                    scope.launch {
                        try {
                            val nextV = vm.api.restore(slug, target)
                            vm.flash("Restored v$target as v$nextV")
                            loadAll()
                            vm.refreshArtifacts()
                        } catch (e: Exception) {
                            vm.flash(e.message ?: "Couldn't restore version.")
                        }
                    }
                }) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestoreVersion = null }) { Text("Cancel") }
            }
        )
    }

    // Info & actions sheet
    if (showInfoSheet && detail != null) {
        val d = detail!!
        ModalBottomSheet(onDismissRequest = { showInfoSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(d.artifact.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (d.artifact.description.isNotBlank()) {
                    Text(d.artifact.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (d.artifact.tagList.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        d.artifact.tagList.forEach { tag ->
                            SuggestionChip(onClick = {}, label = { Text("#$tag", maxLines = 1, softWrap = false) })
                        }
                    }
                }
                Text(
                    "v${d.head.number} · ${d.head.agent} · ${d.files.size} files",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                if (summary != null) {
                    ListItem(
                        headlineContent = { Text(if (summary.isFavorite) "Remove favorite" else "Favorite") },
                        leadingContent = {
                            Icon(
                                if (summary.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = null,
                                tint = FolioColors.Mustard
                            )
                        },
                        modifier = Modifier.clickable {
                            vm.toggleFavorite(summary)
                            showInfoSheet = false
                        }
                    )
                }
                if (d.role?.canEdit == true) {
                    ListItem(
                        headlineContent = { Text("Rename & tags") },
                        leadingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        modifier = Modifier.clickable {
                            showInfoSheet = false
                            showRenameDialog = true
                        }
                    )
                }
                ListItem(
                    headlineContent = { Text("Fork artifact") },
                    leadingContent = { Icon(Icons.Outlined.CallSplit, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showInfoSheet = false
                        scope.launch {
                            try {
                                val forked = vm.api.fork(slug, d.head.number)
                                vm.refreshArtifacts()
                                vm.flash("Forked artifact")
                                onOpenArtifact(forked.slug)
                            } catch (e: Exception) {
                                vm.flash(e.message ?: "Couldn't fork artifact.")
                            }
                        }
                    }
                )
                ListItem(
                    headlineContent = { Text("Open on web") },
                    leadingContent = { Icon(Icons.Outlined.OpenInBrowser, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showInfoSheet = false
                        onOpenBrowser(vm.api.webUrl(slug))
                    }
                )
                HorizontalDivider()
                Text("Copy for your agent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (action in AgentCopyAction.entries) {
                    if (action == AgentCopyAction.COMMENTS && d.unresolvedComments == 0) continue
                    if (action == AgentCopyAction.SUGGESTIONS && d.openSuggestions == 0) continue
                    ListItem(
                        headlineContent = { Text(action.label) },
                        leadingContent = {
                            Icon(if (action.isPrompt) Icons.Outlined.AutoAwesome else Icons.Outlined.ContentCopy, contentDescription = null)
                        },
                        modifier = Modifier.clickable {
                            copyToClipboard(ctx, action.label, action.text(d.artifact.title, slug, vm.api.webUrl(slug)))
                            vm.flash(action.copiedToast)
                            showInfoSheet = false
                        }
                    )
                }
                if (d.role == Role.OWNER) {
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Delete artifact", color = MaterialTheme.colorScheme.error) },
                        leadingContent = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        modifier = Modifier.clickable {
                            showInfoSheet = false
                            showDeleteConfirm = true
                        }
                    )
                }
            }
        }
    }

    // Rename & tags dialog
    if (showRenameDialog && detail != null) {
        val art = detail!!.artifact
        var title by remember(art) { mutableStateOf(art.title) }
        var desc by remember(art) { mutableStateOf(art.description) }
        var tagsText by remember(art) { mutableStateOf(art.tagList.joinToString(", ")) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Edit artifact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") })
                    OutlinedTextField(value = tagsText, onValueChange = { tagsText = it }, label = { Text("Tags (comma-separated)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val tags = tagsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    showRenameDialog = false
                    scope.launch {
                        try {
                            vm.api.update(slug, title = title.trim(), description = desc.trim(), tags = tags)
                            loadAll()
                            vm.refreshArtifacts()
                            vm.flash("Saved")
                        } catch (e: Exception) {
                            vm.flash(e.message ?: "Couldn't save changes.")
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Sharing sheet
    if (showSharingSheet) {
        SharingSheet(
            slug = slug,
            vm = vm,
            canManage = detail?.role == Role.OWNER,
            onDismiss = { showSharingSheet = false }
        )
    }

    // Delete confirm
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete artifact?") },
            text = { Text("This permanently deletes this artifact and its history.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        vm.deleteArtifact(slug) { onBack() }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PreviewTab(
    renderUrl: String?,
    zoomPercent: Int,
    fitToScreen: Boolean,
    onToggleFit: () -> Unit,
    onOpenExternal: () -> Unit
) {
    if (renderUrl == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    webViewClient = WebViewClient()
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = false
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.useWideViewPort = fitToScreen
                    settings.loadWithOverviewMode = fitToScreen
                    settings.textZoom = zoomPercent
                    loadUrl(renderUrl)
                }
            },
            update = { webView ->
                webView.settings.textZoom = zoomPercent
                webView.settings.useWideViewPort = fitToScreen
                webView.settings.loadWithOverviewMode = fitToScreen
                if (webView.url != renderUrl) {
                    webView.loadUrl(renderUrl)
                }
            }
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalIconButton(onClick = onToggleFit) {
                Icon(
                    if (fitToScreen) Icons.Outlined.FitScreen else Icons.Outlined.ZoomOutMap,
                    contentDescription = "Toggle fit to screen"
                )
            }
            FilledTonalIconButton(onClick = onOpenExternal) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = "Open in browser")
            }
        }
    }
}

@Composable
private fun ReviewTab(
    suggestions: List<Suggestion>,
    canReview: Boolean,
    onSelect: (Suggestion) -> Unit
) {
    if (suggestions.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No suggestions yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(suggestions, key = { it.id }) { s ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(s) }
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("#${s.number} ${s.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        val statusColor = when (s.status) {
                            SuggestionStatus.OPEN -> FolioColors.Coral
                            SuggestionStatus.ACCEPTED -> FolioColors.Green
                            SuggestionStatus.REJECTED -> MaterialTheme.colorScheme.error
                            SuggestionStatus.WITHDRAWN -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(color = statusColor.copy(alpha = 0.14f), shape = RoundedCornerShape(999.dp)) {
                            Text(
                                s.status.name.lowercase(),
                                color = statusColor,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    if (s.rationale.isNotBlank()) {
                        Text(s.rationale, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        "${s.agent} · base v${s.baseVersion} · ${FolioDate.shortRelative(s.createdAt)}" + if (canReview && s.status == SuggestionStatus.OPEN) " · Tap to review" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentsTab(
    comments: List<Comment>,
    showResolved: Boolean,
    onToggleShowResolved: () -> Unit,
    onPost: (String, String?) -> Unit,
    onToggleResolve: (Comment) -> Unit
) {
    var draft by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<Comment?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (comments.isEmpty()) {
                item(key = "empty") {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                        Text("No open comments. Start a thread below.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                items(comments, key = { it.id }) { c ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(c.agent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = FolioColors.Coral)
                                Text(
                                    if (c.resolved) "Resolved" else FolioDate.shortRelative(c.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            c.anchor?.text?.takeIf { it.isNotBlank() }?.let { quote ->
                                Text(
                                    text = "“$quote”",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(c.body, style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { replyTarget = c }) { Text("Reply") }
                                TextButton(onClick = { onToggleResolve(c) }) {
                                    Text(if (c.resolved) "Reopen" else "Resolve")
                                }
                            }
                        }
                    }
                }
            }
            item(key = "toggle-resolved") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(onClick = onToggleShowResolved) {
                        Text(if (showResolved) "Hide resolved" else "Show resolved")
                    }
                }
            }
        }

        Surface(tonalElevation = 3.dp) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                replyTarget?.let { rt ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Replying to ${rt.agent}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(onClick = { replyTarget = null }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Cancel reply", modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Add a comment…") },
                        modifier = Modifier.weight(1f),
                        maxLines = 3
                    )
                    IconButton(
                        onClick = {
                            val text = draft.trim()
                            if (text.isNotEmpty()) {
                                onPost(text, replyTarget?.id)
                                draft = ""
                                replyTarget = null
                            }
                        },
                        enabled = draft.isNotBlank()
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send comment")
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTab(
    versions: List<Version>,
    canEdit: Boolean,
    headNumber: Int,
    onDiff: (Int, Int) -> Unit,
    onRestore: (Int) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(versions, key = { it.number }) { v ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("v${v.number}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(FolioDate.shortRelative(v.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (v.message.isNotBlank()) {
                        Text(v.message, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(v.agent, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (v.number > 1) {
                            TextButton(onClick = { onDiff(v.number - 1, v.number) }) { Text("Diff") }
                        }
                        if (canEdit && v.number != headNumber) {
                            TextButton(onClick = { onRestore(v.number) }) { Text("Restore") }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SuggestionDetailSheet(
    slug: String,
    number: Int,
    vm: FolioViewModel,
    canReview: Boolean,
    onDismiss: () -> Unit,
    onReviewed: () -> Unit,
    onOpenPreview: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<SuggestionDetail?>(null) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(slug, number) {
        detail = runCatching { vm.api.suggestion(slug, number) }.getOrNull()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        val d = detail
        if (d == null) {
            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text("#${d.suggestion.number} ${d.suggestion.title}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (d.suggestion.rationale.isNotBlank()) {
                        Text(d.suggestion.rationale, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = {
                        scope.launch {
                            runCatching { vm.api.renderUrl(slug, suggestion = number) }.onSuccess(onOpenPreview)
                        }
                    }) { Text("Open live preview") }
                }
                items(d.files, key = { it.path }) { fileDiff ->
                    FileDiffCard(fileDiff)
                }
                if (canReview && d.suggestion.status == SuggestionStatus.OPEN) {
                    item {
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text("Note (optional)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        try {
                                            vm.api.review(slug, number, accept = false, note = note)
                                            vm.flash("Suggestion rejected")
                                            onReviewed()
                                        } catch (e: Exception) {
                                            vm.flash(e.message ?: "Review failed.")
                                            busy = false
                                        }
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Reject") }
                            Button(
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        try {
                                            val v = vm.api.review(slug, number, accept = true, note = note)
                                            vm.flash(if (v != null) "Accepted as v$v" else "Suggestion accepted")
                                            onReviewed()
                                        } catch (e: Exception) {
                                            vm.flash(e.message ?: "Review failed.")
                                            busy = false
                                        }
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Accept") }
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VersionDiffSheet(
    slug: String,
    from: Int,
    to: Int,
    vm: FolioViewModel,
    onDismiss: () -> Unit
) {
    var diff by remember { mutableStateOf<VersionDiff?>(null) }
    LaunchedEffect(slug, from, to) {
        diff = runCatching { vm.api.diff(slug, from, to) }.getOrNull()
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val d = diff
        if (d == null) {
            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text("Changes v${d.from} → v${d.to}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(d.files, key = { it.path }) { fileDiff ->
                    FileDiffCard(fileDiff)
                }
            }
        }
    }
}

@Composable
private fun FileDiffCard(diff: FileDiff) {
    val dark = isSystemInDarkTheme()
    val addBg = if (dark) FolioColors.DiffAddBgDark else FolioColors.DiffAddBgLight
    val delBg = if (dark) FolioColors.DiffDelBgDark else FolioColors.DiffDelBgLight

    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(diff.path, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Text("+${diff.added} -${diff.removed}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
            }
            Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                for (hunk in diff.hunks) {
                    for (line in hunk.lines) {
                        val bg = when (line.kind) {
                            DiffLine.Kind.ADD -> addBg
                            DiffLine.Kind.DEL -> delBg
                            DiffLine.Kind.SAME -> Color.Transparent
                        }
                        val prefix = when (line.kind) {
                            DiffLine.Kind.ADD -> "+"
                            DiffLine.Kind.DEL -> "-"
                            DiffLine.Kind.SAME -> " "
                        }
                        Text(
                            text = "$prefix ${line.text}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.background(bg).padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharingSheet(
    slug: String,
    vm: FolioViewModel,
    canManage: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf<Sharing?>(null) }

    LaunchedEffect(slug) {
        sharing = runCatching { vm.api.sharing(slug) }.getOrNull()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        val s = sharing
        if (s == null) {
            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Sharing", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Anyone with the link can view", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (s.visibility == Visibility.LINK) "Link sharing is on" else "Private to members",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = s.visibility == Visibility.LINK,
                        enabled = canManage,
                        onCheckedChange = { on ->
                            scope.launch {
                                try {
                                    vm.api.update(slug, visibility = if (on) Visibility.LINK else Visibility.PRIVATE)
                                    sharing = vm.api.sharing(slug)
                                } catch (e: Exception) {
                                    vm.flash(e.message ?: "Couldn't change visibility.")
                                }
                            }
                        }
                    )
                }

                if (canManage) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                runCatching { vm.api.invite(slug, Role.EDITOR) }.onSuccess { inv ->
                                    copyToClipboard(ctx, "Editor invite", inv.url)
                                    vm.flash("Editor invite link copied")
                                    sharing = vm.api.sharing(slug)
                                }
                            }
                        }) { Text("Copy editor invite") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                runCatching { vm.api.invite(slug, Role.VIEWER) }.onSuccess { inv ->
                                    copyToClipboard(ctx, "Viewer invite", inv.url)
                                    vm.flash("Viewer invite link copied")
                                    sharing = vm.api.sharing(slug)
                                }
                            }
                        }) { Text("Copy viewer invite") }
                    }
                }

                HorizontalDivider()
                Text("Owner: ${s.owner.email ?: s.owner.id}", style = MaterialTheme.typography.bodySmall)
                for (m in s.members) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${m.email ?: m.userId} (${m.role.label})", style = MaterialTheme.typography.bodySmall)
                        if (canManage) {
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { vm.api.removeMember(slug, m.userId) }
                                    sharing = runCatching { vm.api.sharing(slug) }.getOrNull()
                                }
                            }) { Text("Remove") }
                        }
                    }
                }
            }
        }
    }
}
