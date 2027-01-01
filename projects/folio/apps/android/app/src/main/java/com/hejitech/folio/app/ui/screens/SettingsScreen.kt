package com.hejitech.folio.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hejitech.folio.app.*
import com.hejitech.folio.app.ui.theme.FolioColors
import com.hejitech.folio.core.model.FolioDate
import com.hejitech.folio.core.model.NewToken

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: FolioViewModel,
    state: FolioUiState,
    onBack: () -> Unit,
    onOpenBrowser: (String) -> Unit
) {
    val ctx = LocalContext.current
    var showConnectSheet by remember { mutableStateOf(false) }
    var showTokensSheet by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val retention = state.accountSettings?.retention
    var limitArtifacts by remember(retention) { mutableStateOf(retention?.maxArtifacts != null) }
    var maxArtifactsText by remember(retention) { mutableStateOf((retention?.maxArtifacts ?: 25).toString()) }
    var limitVersions by remember(retention) { mutableStateOf(retention?.maxVersions != null) }
    var maxVersionsText by remember(retention) { mutableStateOf((retention?.maxVersions ?: 20).toString()) }

    LaunchedEffect(Unit) {
        vm.refreshSettings()
        vm.refreshPro()
        vm.refreshTokens()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Usage
            state.accountSettings?.usage?.let { usage ->
                item(key = "usage") {
                    SettingsCard(title = "Monthly usage (${usage.period})") {
                        UsageMeter(
                            label = "Storage",
                            detail = "${FolioDate.formatBytes(usage.storageBytes)} / ${FolioDate.formatBytes(usage.storageLimitBytes)}",
                            ratio = usage.storageRatio
                        )
                        UsageMeter(
                            label = "Requests (app ${usage.apiRequests} · MCP ${usage.mcpRequests})",
                            detail = "${usage.requests} / ${usage.requestsLimit}",
                            ratio = usage.requestsRatio
                        )
                        UsageMeter(
                            label = "Artifacts (${usage.favoriteArtifacts} favorites)",
                            detail = "${usage.artifacts} / ${usage.artifactsLimit}",
                            ratio = usage.artifactsRatio
                        )
                        usage.saves?.let { saves ->
                            UsageMeter(
                                label = "Saves (live data doesn't count)",
                                detail = usage.savesLimit?.let { "$saves / $it" } ?: "$saves",
                                ratio = usage.savesRatio
                            )
                        }
                        usage.limitsStart?.let { start ->
                            Text(
                                "The free plan's limits start ${FolioDate.longDay(start)}. None of your artifacts will be deleted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Retention
            item(key = "retention") {
                SettingsCard(title = "Automatic retention") {
                  if (state.accountSettings?.retentionLocked == true) {
                    Text(
                        "The free plan keeps the latest versions of each artifact and removes older ones automatically. Your artifacts are never deleted to make room.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Keep most recent artifacts: ${retention?.maxArtifacts ?: "all"}", style = MaterialTheme.typography.bodyMedium)
                    Text("Keep versions per artifact: ${retention?.maxVersions ?: "all"}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Folio Pro lets you change these or keep everything.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                  } else {
                    Text(
                        "Optionally keep only the most recent artifacts and versions. Favorites count toward the artifact limit but are never deleted; their old versions are trimmed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Limit kept artifacts", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = limitArtifacts, onCheckedChange = { limitArtifacts = it })
                    }
                    if (limitArtifacts) {
                        OutlinedTextField(
                            value = maxArtifactsText,
                            onValueChange = { maxArtifactsText = it.filter(Char::isDigit) },
                            label = { Text("Max artifacts") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Limit versions per artifact", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = limitVersions, onCheckedChange = { limitVersions = it })
                    }
                    if (limitVersions) {
                        OutlinedTextField(
                            value = maxVersionsText,
                            onValueChange = { maxVersionsText = it.filter(Char::isDigit) },
                            label = { Text("Max versions") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Button(
                        onClick = {
                            vm.saveRetention(
                                maxArtifacts = if (limitArtifacts) maxArtifactsText.toIntOrNull()?.coerceAtLeast(1) else null,
                                maxVersions = if (limitVersions) maxVersionsText.toIntOrNull()?.coerceAtLeast(1) else null
                            )
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Save retention") }
                  }
                }
            }

            // Folio Pro
            item(key = "pro") {
                val pro = state.proStatus
                SettingsCard(title = "Plan") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (pro?.pro == true) "Folio Pro (${pro.plan ?: "active"})" else "Folio Free",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (pro?.pro == true) "Up to 1,000 artifacts, no fixed limit on saves, 25 MB versions, and webhooks."
                                else "Up to 10 artifacts and 100 saves a month, with every agent, suggestion, comment and share. Limits may change to keep Folio reliable as agents change.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Appearance & Preview
            item(key = "appearance") {
                SettingsCard(title = "Appearance & preview") {
                    Text("Theme", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (mode in AppThemeMode.entries) {
                            FilterChip(
                                selected = state.themeMode == mode,
                                onClick = { vm.setThemeMode(mode) },
                                label = { Text(mode.label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    Text("Home spacing", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (sp in HomeSpacing.entries) {
                            FilterChip(
                                selected = state.spacing == sp,
                                onClick = { vm.setSpacing(sp) },
                                label = { Text(sp.label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Fit desktop pages to screen", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = state.fitDesktop, onCheckedChange = { vm.setFitDesktop(it) })
                    }
                }
            }

            // Agents
            item(key = "agents") {
                SettingsCard(title = "Agents") {
                    ListItem(
                        headlineContent = { Text("Connect an agent") },
                        supportingContent = { Text("Claude, Gemini CLI, ChatGPT, Codex") },
                        leadingContent = { Icon(Icons.Outlined.Hub, contentDescription = null) },
                        modifier = Modifier.clickable { showConnectSheet = true }
                    )
                    ListItem(
                        headlineContent = { Text("Agent tokens") },
                        supportingContent = { Text("${state.tokens.size} active tokens") },
                        leadingContent = { Icon(Icons.Outlined.Key, contentDescription = null) },
                        modifier = Modifier.clickable { showTokensSheet = true }
                    )
                }
            }

            // About & Debug
            item(key = "about") {
                SettingsCard(title = "About") {
                    ListItem(
                        headlineContent = { Text("What's new") },
                        supportingContent = { Text("Version ${BuildConfig.VERSION_NAME}") },
                        leadingContent = { Icon(Icons.Outlined.NewReleases, contentDescription = null) },
                        modifier = Modifier.clickable { vm.openWhatsNew() }
                    )
                    if (BuildConfig.DEBUG) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Use local stack (127.0.0.1:8801)", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = state.isLocalBackend, onCheckedChange = { vm.switchBackend(it) })
                        }
                    }
                }
            }

            // Account
            item(key = "account") {
                SettingsCard(title = "Account") {
                    state.email?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { confirmSignOut = true }) { Text("Sign out") }
                        TextButton(
                            onClick = { confirmDelete = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text("Delete my Folio data") }
                    }
                }
            }
        }
    }

    if (showConnectSheet) {
        val mcpUrl = vm.api.config.mcpUrl
        ModalBottomSheet(onDismissRequest = { showConnectSheet = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Connect an agent", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Add Folio's MCP endpoint in Claude, Claude Code, Gemini CLI, ChatGPT, or Codex:", style = MaterialTheme.typography.bodySmall)
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(mcpUrl, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            copyToClipboard(ctx, "MCP URL", mcpUrl)
                            vm.flash("MCP URL copied")
                        }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy MCP URL")
                        }
                    }
                }
                val claudeCmd = "claude mcp add --transport http folio $mcpUrl"
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(claudeCmd, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            copyToClipboard(ctx, "Claude Code command", claudeCmd)
                            vm.flash("Command copied")
                        }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy command")
                        }
                    }
                }
            }
        }
    }

    if (showTokensSheet) {
        var newName by remember { mutableStateOf("") }
        var createdToken by remember { mutableStateOf<NewToken?>(null) }
        ModalBottomSheet(onDismissRequest = { showTokensSheet = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Agent tokens", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Token name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            vm.makeToken(newName) { tok ->
                                createdToken = tok
                                newName = ""
                            }
                        },
                        enabled = newName.isNotBlank()
                    ) { Text("Make") }
                }
                createdToken?.let { tok ->
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(tok.token, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                copyToClipboard(ctx, "Agent token", tok.token)
                                vm.flash("Token copied")
                            }) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy token") }
                        }
                    }
                }
                HorizontalDivider()
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(state.tokens, key = { it.id }) { t ->
                        ListItem(
                            headlineContent = { Text(t.name) },
                            supportingContent = { Text("Created ${FolioDate.shortRelative(t.createdAt)}") },
                            trailingContent = {
                                TextButton(
                                    onClick = { vm.revokeToken(t.id) },
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                ) { Text("Revoke") }
                            }
                        )
                    }
                }
            }
        }
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out of Folio?") },
            confirmButton = {
                TextButton(
                    onClick = { confirmSignOut = false; vm.signOut() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all Folio data?") },
            text = { Text("This permanently removes your artifacts, memberships, and tokens. Your shared HEJI sign-in stays.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        vm.deleteAccountData { vm.flash(it) }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                title.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun UsageMeter(label: String, detail: String, ratio: Float) {
    val tint = when {
        ratio >= 0.95f -> MaterialTheme.colorScheme.error
        ratio >= 0.8f -> FolioColors.Coral
        else -> MaterialTheme.colorScheme.primary
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(
            progress = { ratio },
            color = tint,
            modifier = Modifier.fillMaxWidth().height(6.dp)
        )
    }
}
