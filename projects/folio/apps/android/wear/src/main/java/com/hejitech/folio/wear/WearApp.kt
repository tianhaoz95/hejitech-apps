package com.hejitech.folio.wear

import android.app.RemoteInput
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.*
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.input.RemoteInputIntentHelper
import com.hejitech.folio.core.model.*
import com.hejitech.folio.core.net.FolioApiException
import com.hejitech.folio.wear.sync.WatchDisplayMode
import kotlinx.coroutines.launch

@Composable
fun WearApp(vm: WearViewModel) {
    val state by vm.state.collectAsState()

    MaterialTheme(
        colors = Colors(
            primary = WatchPalette.Accent,
            secondary = WatchPalette.Coral,
            background = Color.Black,
            surface = WatchPalette.Card,
            onPrimary = Color.Black,
            onBackground = Color.White,
            onSurface = Color.White
        )
    ) {
        if (!state.signedIn) {
            SignedOutWatchScreen(
                syncing = state.syncingPhone,
                onSync = { vm.requestSessionFromPhone() }
            )
        } else {
            val nav = rememberSwipeDismissableNavController()
            SwipeDismissableNavHost(navController = nav, startDestination = "list") {
                composable("list") {
                    ArtifactsListWatchScreen(
                        state = state,
                        onRefresh = { vm.refresh() },
                        onOpenArtifact = { slug -> nav.navigate("artifact/$slug") },
                        onOpenSettings = { nav.navigate("settings") }
                    )
                }
                composable(
                    route = "artifact/{slug}",
                    arguments = listOf(navArgument("slug") { type = NavType.StringType })
                ) { entry ->
                    val slug = entry.arguments?.getString("slug") ?: return@composable
                    val artifact = state.artifacts.firstOrNull { it.slug == slug }
                    if (artifact != null) {
                        ArtifactPagerWatchScreen(artifact = artifact, vm = vm, displayMode = state.displayMode)
                    }
                }
                composable("settings") {
                    WatchSettingsScreen(vm = vm, state = state)
                }
            }
        }
    }
}

@Composable
private fun SignedOutWatchScreen(syncing: Boolean, onSync: () -> Unit) {
    Scaffold(timeText = { TimeText() }) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            FolioWatchMark(size = 38.dp)
            Spacer(modifier = Modifier.height(8.dp))
            Text("Folio", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "Sign in on your phone to sync your artifacts.",
                fontSize = 11.sp,
                color = WatchPalette.SubtleText,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            CompactChip(
                onClick = onSync,
                enabled = !syncing,
                label = { Text(if (syncing) "Syncing…" else "Sync Now") },
                colors = ChipDefaults.primaryChipColors()
            )
        }
    }
}

@Composable
private fun ArtifactsListWatchScreen(
    state: WearUiState,
    onRefresh: () -> Unit,
    onOpenArtifact: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val listState = rememberScalingLazyListState()
    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        if (state.loading && !state.loaded) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            ScalingLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "hdr") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FolioWatchMark(size = 20.dp)
                        Text("Folio", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }

                if (state.error != null && state.artifacts.isEmpty()) {
                    item(key = "err") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(state.error, fontSize = 11.sp, color = WatchPalette.Coral, textAlign = TextAlign.Center)
                            CompactChip(onClick = onRefresh, label = { Text("Try Again") })
                        }
                    }
                } else if (state.artifacts.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "No artifacts yet. Create one on web, phone, or with an AI agent.",
                            fontSize = 11.sp,
                            color = WatchPalette.SubtleText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                } else {
                    items(state.artifacts, key = { it.id }) { artifact ->
                        WatchArtifactCard(artifact = artifact, onClick = { onOpenArtifact(artifact.slug) })
                    }
                }

                item(key = "actions") {
                    // stacked: side by side, the chips ran past a round screen's edge
                    Column(
                        modifier = Modifier.padding(top = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactChip(
                            onClick = onRefresh,
                            icon = { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", modifier = Modifier.size(16.dp)) },
                            label = { Text("Refresh", maxLines = 1) }
                        )
                        CompactChip(
                            onClick = onOpenSettings,
                            icon = { Icon(Icons.Outlined.Settings, contentDescription = "Settings", modifier = Modifier.size(16.dp)) },
                            label = { Text("Settings", maxLines = 1) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchArtifactCard(artifact: ArtifactSummary, onClick: () -> Unit) {
    val openComments = artifact.unresolvedComments ?: 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(WatchPalette.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(WatchPalette.Accent.copy(alpha = 0.22f))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text("v${artifact.headVersion}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = WatchPalette.Accent)
            }
            if (openComments > 0) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(WatchPalette.Coral.copy(alpha = 0.24f))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) {
                    Text("$openComments cmt", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = WatchPalette.Coral)
                }
            } else if (artifact.needsReview) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(WatchPalette.Mustard.copy(alpha = 0.22f))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) {
                    Text("${artifact.openSuggestions} sug", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = WatchPalette.Mustard)
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (artifact.isFavorite) {
                Icon(Icons.Filled.Star, contentDescription = null, tint = WatchPalette.Mustard, modifier = Modifier.size(11.dp))
            }
            Text(
                text = artifact.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        val meta = buildString {
            if (!artifact.reviewAgent.isNullOrBlank()) {
                append(artifact.reviewAgent)
                append(" · ")
            }
            append(FolioDate.shortRelative(artifact.updatedAt))
        }
        Text(meta, fontSize = 10.sp, color = WatchPalette.SubtleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Horizontal 2-page pager: Page 0 (Full Artifact: Reader Mode or Full Page) ⇄ Page 1 (Comments). */
@Composable
private fun ArtifactPagerWatchScreen(
    artifact: ArtifactSummary,
    vm: WearViewModel,
    displayMode: WatchDisplayMode
) {
    val pagerState = rememberPagerState(pageCount = { 2 })

    Scaffold(
        timeText = { TimeText() },
        pageIndicator = {
            HorizontalPageIndicator(
                pageIndicatorState = remember(pagerState) {
                    object : PageIndicatorState {
                        override val pageOffset: Float get() = pagerState.currentPageOffsetFraction
                        override val selectedPage: Int get() = pagerState.currentPage
                        override val pageCount: Int get() = 2
                    }
                }
            )
        }
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            if (page == 0) {
                WatchArtifactContentPage(artifact = artifact, vm = vm, displayMode = displayMode)
            } else {
                WatchArtifactCommentsPage(artifact = artifact, vm = vm)
            }
        }
    }
}

@Composable
private fun WatchArtifactContentPage(
    artifact: ArtifactSummary,
    vm: WearViewModel,
    displayMode: WatchDisplayMode
) {
    var detail by remember { mutableStateOf<ArtifactDetail?>(null) }
    var readerDoc by remember { mutableStateOf<ReaderDocument?>(null) }
    var snapshotBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var zoomed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var snapshotUnavailable by remember { mutableStateOf(false) }

    LaunchedEffect(artifact.slug, artifact.headVersion, displayMode) {
        loading = true
        error = null
        snapshotUnavailable = false
        try {
            if (displayMode == WatchDisplayMode.FULL_PAGE) {
                try {
                    val bytes = vm.api.snapshot(artifact.slug, version = artifact.headVersion)
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null) {
                        snapshotBitmap = bmp.asImageBitmap()
                    } else {
                        snapshotUnavailable = true
                    }
                } catch (e: FolioApiException) {
                    if (e.code == "snapshot_unavailable" || e.status == 404 || e.status == 503) {
                        snapshotUnavailable = true
                    } else {
                        error = e.message
                    }
                }
            } else {
                val d = vm.api.artifact(artifact.slug)
                detail = d
                val entry = ArtifactReader.entryFile(d.files)
                readerDoc = if (entry != null) {
                    val text = vm.api.file(artifact.slug, entry.path, version = d.head.number)
                    ArtifactReader.parse(text, entry.path)
                } else {
                    ReaderDocument(title = d.artifact.title, blocks = emptyList())
                }
            }
        } catch (e: Exception) {
            error = e.message ?: "Couldn't load artifact."
        } finally {
            loading = false
        }
    }

    when {
        loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        error != null -> Box(modifier = Modifier.fillMaxSize().padding(18.dp), contentAlignment = Alignment.Center) {
            Text(error!!, fontSize = 11.sp, color = WatchPalette.Coral, textAlign = TextAlign.Center)
        }
        displayMode == WatchDisplayMode.FULL_PAGE -> {
            val bmp = snapshotBitmap
            if (bmp != null) {
                val vScroll = rememberScrollState()
                Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(vScroll)
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 32.dp, bottom = 40.dp, start = roundInset(), end = roundInset())
                ) {
                    Image(
                        bitmap = bmp,
                        contentDescription = artifact.title,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .width(if (zoomed) 320.dp else 185.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { zoomed = !zoomed }
                    )
                }
                // Wear App Quality: a scrollable view shows its scrollbar
                EdgeFade()
                PositionIndicator(scrollState = vScroll)
                }
            } else {
                Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (snapshotUnavailable) "Full Page preview isn't available from this server. Switch to Reader Mode in Settings."
                        else "Preview unavailable.",
                        fontSize = 11.sp,
                        color = WatchPalette.SubtleText,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        else -> {
            val doc = readerDoc
            // One item per block in a ScalingLazyColumn: items shrink and fade toward the
            // round edges instead of being cut off, with a round-safe side inset and a
            // scrollbar (Wear App Quality: watch shapes, show the scrollbar).
            val listState = rememberScalingLazyListState()
            Box(modifier = Modifier.fillMaxSize()) {
                ScalingLazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    autoCentering = androidx.wear.compose.foundation.lazy.AutoCenteringParams(itemIndex = 0),
                    contentPadding = PaddingValues(horizontal = roundInset(), vertical = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    item(key = "title") {
                        Text(artifact.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                    detail?.let { d ->
                        item(key = "meta") {
                            Text(
                                "v${d.head.number} · ${d.head.agent}",
                                fontSize = 10.sp,
                                color = WatchPalette.Accent,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    if (doc == null || doc.blocks.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                artifact.description.ifBlank { "This artifact has no readable text content." },
                                fontSize = 12.sp,
                                color = WatchPalette.SubtleText,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        items(doc.blocks.size) { i ->
                            Box(modifier = Modifier.fillMaxWidth()) { ReaderBlockItem(doc.blocks[i]) }
                        }
                    }
                }
                EdgeFade()
                PositionIndicator(scalingLazyListState = listState)
            }
        }
    }
}

@Composable
private fun ReaderBlockItem(block: ReaderBlock) {
    when (block) {
        is ReaderBlock.Heading -> Text(
            text = block.text,
            fontSize = if (block.level <= 1) 14.sp else 13.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        is ReaderBlock.Paragraph -> Text(
            text = block.text,
            fontSize = 12.sp,
            color = Color(0xFFE0E0E8)
        )
        is ReaderBlock.ListItem -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("•", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = WatchPalette.Accent)
            Text(block.text, fontSize = 12.sp, color = Color(0xFFE0E0E8))
        }
        is ReaderBlock.Quote -> Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .heightIn(min = 16.dp)
                    .background(WatchPalette.Mustard, RoundedCornerShape(2.dp))
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(block.text, fontSize = 11.sp, fontStyle = FontStyle.Italic, color = Color(0xFFD0D0DC))
        }
        is ReaderBlock.Code -> Text(
            text = block.text,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = Color(0xFFD8D8E4),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(WatchPalette.Card)
                .padding(6.dp)
        )
        // a wide row would split words mid-way on a watch: first cell over the rest
        is ReaderBlock.Row -> if (block.cells.size > 3) Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(7.dp))
                .background(WatchPalette.Card)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Text(block.cells.first(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text(block.cells.drop(1).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 10.sp, color = Color(0xFFD0D0DC))
        } else Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(7.dp))
                .background(WatchPalette.Card)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            block.cells.forEachIndexed { idx, cell ->
                Text(
                    text = cell,
                    modifier = Modifier.weight(if (idx == 0) 1.4f else 1f),
                    fontSize = 10.sp,
                    fontWeight = if (idx == 0) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (idx == 0) Color.White else Color(0xFFD0D0DC)
                )
            }
        }
    }
}

@Composable
private fun WatchArtifactCommentsPage(artifact: ArtifactSummary, vm: WearViewModel) {
    val scope = rememberCoroutineScope()
    var comments by remember { mutableStateOf<List<Comment>>(emptyList()) }
    var showResolved by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var posting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingReplyTo by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        loading = true
        try {
            comments = vm.api.comments(artifact.slug, resolved = showResolved)
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Failed to load comments"
        } finally {
            loading = false
        }
    }

    val remoteInputLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        val text = RemoteInput.getResultsFromIntent(data)?.getCharSequence("comment_text")?.toString()?.trim()
        val replyTo = pendingReplyTo
        pendingReplyTo = null
        if (!text.isNullOrEmpty()) {
            scope.launch {
                posting = true
                try {
                    vm.api.comment(artifact.slug, bodyText = text, version = artifact.headVersion, replyTo = replyTo)
                    load()
                    vm.refresh()
                } catch (e: Exception) {
                    error = e.message ?: "Couldn't post"
                } finally {
                    posting = false
                }
            }
        }
    }

    fun launchInput(prompt: String, replyTo: String?) {
        pendingReplyTo = replyTo
        val remoteInputs = listOf(
            RemoteInput.Builder("comment_text")
                .setLabel(prompt)
                .build()
        )
        val intent: Intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, remoteInputs)
        remoteInputLauncher.launch(intent)
    }

    LaunchedEffect(artifact.slug) { load() }

    if (loading && comments.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val listState = rememberScalingLazyListState()
    Box(modifier = Modifier.fillMaxSize()) {
    ScalingLazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = roundInset(), vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item(key = "add") {
            CompactChip(
                onClick = { launchInput("Add comment", null) },
                enabled = !posting,
                label = { Text("Add Comment…", maxLines = 1) },
                colors = ChipDefaults.primaryChipColors()
            )
        }
        error?.let { err ->
            item(key = "err") {
                Text(err, fontSize = 10.sp, color = WatchPalette.Coral, textAlign = TextAlign.Center)
            }
        }
        if (comments.isEmpty()) {
            item(key = "empty") {
                Text("No open comments", fontSize = 11.sp, color = WatchPalette.SubtleText, modifier = Modifier.padding(vertical = 8.dp))
            }
        } else {
            items(comments, key = { it.id }) { c ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(WatchPalette.Card)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(c.agent, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = WatchPalette.Coral, maxLines = 1)
                        Text(
                            if (c.resolved) "Resolved" else FolioDate.shortRelative(c.createdAt),
                            fontSize = 9.sp,
                            color = WatchPalette.SubtleText
                        )
                    }
                    c.anchor?.text?.takeIf { it.isNotBlank() }?.let { q ->
                        Text("“$q”", fontSize = 10.sp, fontStyle = FontStyle.Italic, color = WatchPalette.Mustard, maxLines = 2)
                    }
                    Text(c.body, fontSize = 12.sp, color = if (c.resolved) WatchPalette.SubtleText else Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CompactChip(
                            onClick = { launchInput("Reply to ${c.agent}", c.id) },
                            enabled = !posting,
                            label = { Text("Reply", fontSize = 10.sp) }
                        )
                        CompactChip(
                            onClick = {
                                scope.launch {
                                    posting = true
                                    try {
                                        vm.api.resolve(artifact.slug, c.id, resolved = !c.resolved)
                                        load()
                                        vm.refresh()
                                    } finally {
                                        posting = false
                                    }
                                }
                            },
                            enabled = !posting,
                            label = { Text(if (c.resolved) "Reopen" else "Resolve", fontSize = 10.sp) }
                        )
                    }
                }
            }
        }
        item(key = "toggle") {
            CompactChip(
                onClick = {
                    showResolved = !showResolved
                    scope.launch { load() }
                },
                label = { Text(if (showResolved) "Hide Resolved" else "Show Resolved", fontSize = 10.sp) }
            )
        }
    }
    EdgeFade()
    PositionIndicator(scalingLazyListState = listState)
    }
}

/** Side inset that keeps text inside a round display: 14.6% of the width on round
 *  watches (the square inscribed in the circle) (the chord near the top and bottom is what Play's "watch shapes" check flags),
 *  a small margin on square ones. */
@Composable
private fun roundInset(): androidx.compose.ui.unit.Dp {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    return if (config.isScreenRound) (config.screenWidthDp * 0.146f).dp else 8.dp
}

@Composable
private fun WatchSettingsScreen(vm: WearViewModel, state: WearUiState) {
    LaunchedEffect(Unit) { vm.refreshSettings() }
    val listState = rememberScalingLazyListState()
    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "title") {
                Text("Settings", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            item(key = "mode-hdr") {
                Text("ARTIFACT VIEW", fontSize = 10.sp, color = WatchPalette.SubtleText)
            }
            for (mode in WatchDisplayMode.entries) {
                item(key = "mode-${mode.key}") {
                    val selected = state.displayMode == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) WatchPalette.CardHighlight else WatchPalette.Card)
                            .clickable { vm.setDisplayMode(mode) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(mode.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(mode.subtitle, fontSize = 10.sp, color = WatchPalette.SubtleText)
                        }
                        if (selected) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = WatchPalette.Accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            state.accountSettings?.usage?.let { usage ->
                item(key = "usage-hdr") {
                    Text("USAGE · MONTHLY", fontSize = 10.sp, color = WatchPalette.SubtleText, modifier = Modifier.padding(top = 4.dp))
                }
                item(key = "usage") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(WatchPalette.Card)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "Storage: ${FolioDate.formatBytes(usage.storageBytes)} / ${FolioDate.formatBytes(usage.storageLimitBytes)}",
                            fontSize = 10.sp
                        )
                        Text(
                            "Requests: ${usage.requests} / ${usage.requestsLimit}",
                            fontSize = 10.sp,
                            color = WatchPalette.SubtleText
                        )
                    }
                }
            }

            item(key = "acct-hdr") {
                Text("ACCOUNT", fontSize = 10.sp, color = WatchPalette.SubtleText, modifier = Modifier.padding(top = 4.dp))
            }
            item(key = "acct") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(WatchPalette.Card)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(WatchPalette.Green))
                        Text("Synced from phone", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    state.email?.let {
                        Text(it, fontSize = 10.sp, color = WatchPalette.SubtleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item(key = "sync-btn") {
                CompactChip(
                    onClick = { vm.requestSessionFromPhone() },
                    enabled = !state.syncingPhone,
                    label = { Text(if (state.syncingPhone) "Syncing…" else "Sync Now") }
                )
            }
        }
    }
}

/** Fades scrolling content into black at the top and bottom, where a round display is
 *  narrowest, so lines there dissolve instead of being cut by the screen edge. Draws only. */
@Composable
private fun EdgeFade() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color.Black, 0.17f to Color.Transparent,
                    0.83f to Color.Transparent, 1f to Color.Black
                )
            )
    )
}
