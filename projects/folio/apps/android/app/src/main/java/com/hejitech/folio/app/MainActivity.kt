package com.hejitech.folio.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hejitech.folio.app.ui.screens.*
import com.hejitech.folio.app.ui.theme.FolioTheme
import com.hejitech.folio.core.model.NewFile

class MainActivity : ComponentActivity() {
    private val vm: FolioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)

        setContent {
            val state by vm.state.collectAsState()
            val snackbarHostState = remember { SnackbarHostState() }

            LaunchedEffect(state.toast) {
                val msg = state.toast ?: return@LaunchedEffect
                snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                vm.clearToast()
            }

            FolioTheme(mode = state.themeMode) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        when (state.phase) {
                            AppPhase.LAUNCHING -> {
                                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                            }
                            AppPhase.SIGNED_OUT -> {
                                SignInScreen(
                                    state = state,
                                    onGoogleSignIn = { openCustomTab(vm.startGoogleOAuth()) },
                                    onEmailSignIn = { email, password, cb -> vm.signInWithEmail(email, password, cb) },
                                    onToggleLocal = { vm.switchBackend(it) },
                                    onDebugDemoSignIn = { vm.debugAutoSignIn(local = state.isLocalBackend) }
                                )
                            }
                            AppPhase.READY -> {
                                FolioNavGraph(vm = vm, state = state, onOpenBrowser = { openCustomTab(it) })
                            }
                        }

                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }

                    if (state.showWhatsNew) {
                        WhatsNewDialog(onDismiss = { vm.dismissWhatsNew() })
                    }

                    state.pendingShare?.let { payload ->
                        if (state.phase == AppPhase.READY) {
                            ShareCreateDialog(
                                payload = payload,
                                onDismiss = { vm.setPendingShare(null) },
                                onCreate = { title, desc ->
                                    vm.createArtifact(title, desc, payload.files) { slug ->
                                        vm.setPendingShare(null)
                                        vm.queueOpenSlug(slug)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        if (BuildConfig.DEBUG) {
            if (intent.hasExtra("local")) {
                vm.switchBackend(intent.getBooleanExtra("local", false))
            }
            if (intent.getBooleanExtra("autoSignIn", false)) {
                vm.debugAutoSignIn(local = intent.getBooleanExtra("local", true))
            }
        }

        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                when {
                    uri.scheme == "folio" && uri.host == "login-callback" -> vm.handleOAuthCallback(uri)
                    uri.path?.startsWith("/a/") == true -> {
                        val slug = uri.pathSegments.getOrNull(1)
                        if (!slug.isNullOrBlank()) vm.queueOpenSlug(slug)
                    }
                    uri.path?.startsWith("/invite") == true -> {
                        val token = uri.fragment?.takeIf { it.startsWith("fiv_") }
                            ?: uri.getQueryParameter("token")
                        if (!token.isNullOrBlank()) vm.acceptInvite(token)
                    }
                }
            }
            Intent.ACTION_SEND -> extractShare(intent)?.let { vm.setPendingShare(it) }
            Intent.ACTION_SEND_MULTIPLE -> extractShareMultiple(intent)?.let { vm.setPendingShare(it) }
        }
    }

    private fun extractShare(intent: Intent): SharedPayload? {
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        @Suppress("DEPRECATION")
        val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)

        if (stream != null) {
            val file = readUriAsNewFile(stream) ?: return null
            val title = subject.ifBlank { file.path.substringBeforeLast('.') }
            return SharedPayload(title = title.ifBlank { "Shared file" }, description = "", files = listOf(file))
        }
        if (!text.isNullOrBlank()) {
            val isUrl = text.trim().startsWith("http://") || text.trim().startsWith("https://")
            val title = subject.ifBlank { if (isUrl) "Shared link" else text.lines().first().take(48) }
            val html = if (isUrl) {
                "<!doctype html><html><head><meta charset='utf-8'><title>${escapeHtml(title)}</title></head><body><h1>${escapeHtml(title)}</h1><p><a href='${escapeHtml(text.trim())}'>${escapeHtml(text.trim())}</a></p></body></html>"
            } else {
                "<!doctype html><html><head><meta charset='utf-8'><title>${escapeHtml(title)}</title></head><body><h1>${escapeHtml(title)}</h1><p>${escapeHtml(text).replace("\n", "<br>")}</p></body></html>"
            }
            return SharedPayload(title = title, description = "", files = listOf(NewFile("index.html", content = html)))
        }
        return null
    }

    private fun extractShareMultiple(intent: Intent): SharedPayload? {
        @Suppress("DEPRECATION")
        val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        val files = uris.mapNotNull { readUriAsNewFile(it) }
        if (files.isEmpty()) return null
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.ifBlank { null } ?: "Shared files (${files.size})"
        return SharedPayload(title = title, description = "", files = files)
    }

    private fun readUriAsNewFile(uri: Uri): NewFile? = runCatching {
        var name = "shared.bin"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) name = c.getString(idx) ?: name
            }
        }
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val mime = contentResolver.getType(uri).orEmpty()
        if (mime.startsWith("text/") || name.endsWith(".md") || name.endsWith(".html") || name.endsWith(".json")) {
            NewFile(path = name, content = bytes.toString(Charsets.UTF_8))
        } else {
            NewFile(path = name, bytes = bytes)
        }
    }.getOrNull()

    private fun openCustomTab(url: String) {
        CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url))
    }

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

@Composable
private fun FolioNavGraph(
    vm: FolioViewModel,
    state: FolioUiState,
    onOpenBrowser: (String) -> Unit
) {
    val nav = rememberNavController()

    LaunchedEffect(state.pendingOpenSlug) {
        val slug = vm.consumeOpenSlug() ?: return@LaunchedEffect
        nav.navigate("artifact/$slug")
    }

    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                vm = vm,
                state = state,
                onOpenArtifact = { slug -> nav.navigate("artifact/$slug") },
                onOpenActivity = { nav.navigate("activity") },
                onOpenSettings = { nav.navigate("settings") }
            )
        }
        composable(
            route = "artifact/{slug}",
            arguments = listOf(navArgument("slug") { type = NavType.StringType })
        ) { entry ->
            val slug = entry.arguments?.getString("slug") ?: return@composable
            ArtifactScreen(
                slug = slug,
                vm = vm,
                state = state,
                onBack = { nav.popBackStack() },
                onOpenArtifact = { other -> nav.navigate("artifact/$other") },
                onOpenBrowser = onOpenBrowser
            )
        }
        composable("activity") {
            ActivityScreen(
                vm = vm,
                state = state,
                onBack = { nav.popBackStack() },
                onOpenArtifact = { slug -> nav.navigate("artifact/$slug") }
            )
        }
        composable("settings") {
            SettingsScreen(
                vm = vm,
                state = state,
                onBack = { nav.popBackStack() },
                onOpenBrowser = onOpenBrowser
            )
        }
    }
}
