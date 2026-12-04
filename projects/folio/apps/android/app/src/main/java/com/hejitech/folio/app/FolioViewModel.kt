package com.hejitech.folio.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hejitech.folio.app.ui.screens.WhatsNew
import com.hejitech.folio.app.wear.WatchSessionBridge
import com.hejitech.folio.core.model.*
import com.hejitech.folio.core.net.BackendConfig
import com.hejitech.folio.core.net.FolioApiClient
import com.hejitech.folio.core.net.FolioApiException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppPhase { LAUNCHING, SIGNED_OUT, READY }

data class SharedPayload(
    val title: String,
    val description: String,
    val files: List<NewFile>
)

data class FolioUiState(
    val phase: AppPhase = AppPhase.LAUNCHING,
    val isLocalBackend: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.DEVICE,
    val spacing: HomeSpacing = HomeSpacing.COMFORTABLE,
    val defaultZoom: Int = 100,
    val fitDesktop: Boolean = true,
    val email: String? = null,
    val busy: Boolean = false,
    val signInError: String? = null,
    val artifacts: List<ArtifactSummary> = emptyList(),
    val loadingArtifacts: Boolean = false,
    val artifactsError: String? = null,
    val searchQuery: String = "",
    val selectedTag: String? = null,
    val searchHits: List<SearchHit>? = null,
    val searching: Boolean = false,
    val activity: List<ActivityEvent> = emptyList(),
    val loadingActivity: Boolean = false,
    val accountSettings: AccountSettings? = null,
    val proStatus: ProStatus? = null,
    val tokens: List<AgentToken> = emptyList(),
    val toast: String? = null,
    val showWhatsNew: Boolean = false,
    val pendingOpenSlug: String? = null,
    val pendingShare: SharedPayload? = null
)

class FolioViewModel(application: Application) : AndroidViewModel(application) {
    private val ctx get() = getApplication<Application>()
    private val sessionStore = SessionStore(ctx)

    var api: FolioApiClient = buildClient()
        private set

    private val _state = MutableStateFlow(
        FolioUiState(
            isLocalBackend = AppPrefs.isLocal(ctx),
            themeMode = AppPrefs.theme(ctx),
            spacing = AppPrefs.spacing(ctx),
            defaultZoom = AppPrefs.defaultZoom(ctx),
            fitDesktop = AppPrefs.fitDesktop(ctx)
        )
    )
    val state: StateFlow<FolioUiState> = _state.asStateFlow()

    init {
        route()
    }

    private fun buildClient(): FolioApiClient {
        val cfg = AppPrefs.config(ctx)
        return FolioApiClient(cfg, clientName = "Android").apply {
            restoreSession(sessionStore.load())
            onSessionChange = { s ->
                sessionStore.save(s)
                viewModelScope.launch {
                    WatchSessionBridge.pushSession(ctx, s, cfg)
                }
            }
        }
    }

    fun route() {
        val s = api.currentSession
        if (s == null) {
            _state.update { it.copy(phase = AppPhase.SIGNED_OUT, email = null, busy = false) }
        } else {
            val seen = AppPrefs.whatsNewSeen(ctx)
            val showNew = WhatsNew.shouldShow(seen)
            if (seen.isEmpty()) AppPrefs.setWhatsNewSeen(ctx, WhatsNew.CURRENT_VERSION)
            _state.update {
                it.copy(
                    phase = AppPhase.READY,
                    email = s.email,
                    busy = false,
                    signInError = null,
                    showWhatsNew = showNew
                )
            }
            viewModelScope.launch {
                WatchSessionBridge.pushSession(ctx, s, api.config)
            }
            refreshArtifacts()
            refreshSettings()
            refreshPro()
        }
    }

    fun switchBackend(local: Boolean) {
        if (!BuildConfig.DEBUG) return
        AppPrefs.setLocal(ctx, local)
        api = buildClient()
        _state.update {
            it.copy(
                isLocalBackend = local,
                artifacts = emptyList(),
                searchHits = null,
                accountSettings = null,
                proStatus = null,
                signInError = null
            )
        }
        route()
    }

    fun startGoogleOAuth(): String {
        val start = api.oauthStart(provider = "google", redirectTo = "folio://login-callback")
        AppPrefs.setPkceVerifier(ctx, start.verifier)
        return start.url
    }

    fun handleOAuthCallback(uri: Uri) {
        val code = uri.getQueryParameter("code") ?: return
        val verifier = AppPrefs.pkceVerifier(ctx) ?: return
        AppPrefs.setPkceVerifier(ctx, null)
        viewModelScope.launch {
            _state.update { it.copy(busy = true, signInError = null) }
            try {
                api.exchangeCode(code, verifier)
                route()
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, signInError = e.message ?: "Sign-in failed.") }
            }
        }
    }

    fun signInWithEmail(email: String, password: String, onDone: (String?) -> Unit = {}) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, signInError = null) }
            try {
                api.reviewSignIn(email.trim(), password)
                route()
                onDone(null)
            } catch (e: Exception) {
                val msg = e.message ?: "Sign-in failed."
                _state.update { it.copy(busy = false, signInError = msg) }
                onDone(msg)
            }
        }
    }

    fun debugAutoSignIn(local: Boolean = true) {
        if (!BuildConfig.DEBUG) return
        if (local && !AppPrefs.isLocal(ctx)) {
            switchBackend(true)
        }
        if (api.currentSession != null) {
            route()
            return
        }
        signInWithEmail("review@example.com", "folio-review-dev")
    }

    fun signOut() {
        api.signOut()
        _state.update {
            it.copy(
                phase = AppPhase.SIGNED_OUT,
                email = null,
                artifacts = emptyList(),
                searchHits = null,
                accountSettings = null,
                proStatus = null,
                tokens = emptyList()
            )
        }
    }

    fun deleteAccountData(onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                api.deleteAccountData()
                signOut()
                flash("Your Folio data has been deleted.")
            } catch (e: Exception) {
                onError(e.message ?: "Couldn't delete account data.")
            }
        }
    }

    // ---- Artifacts & Search ----

    fun refreshArtifacts() {
        viewModelScope.launch {
            _state.update { it.copy(loadingArtifacts = true, artifactsError = null) }
            try {
                val list = api.artifacts(tag = _state.value.selectedTag)
                _state.update { it.copy(artifacts = list, loadingArtifacts = false) }
            } catch (e: FolioApiException) {
                if (e.isSignedOut) {
                    signOut()
                } else {
                    _state.update { it.copy(loadingArtifacts = false, artifactsError = e.message) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(loadingArtifacts = false, artifactsError = e.message ?: "Failed to load artifacts.") }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        if (query.isBlank()) {
            _state.update { it.copy(searchHits = null, searching = false) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(searching = true) }
            try {
                val hits = api.search(query.trim(), tag = _state.value.selectedTag)
                if (_state.value.searchQuery == query) {
                    _state.update { it.copy(searchHits = hits, searching = false) }
                }
            } catch (_: Exception) {
                _state.update { it.copy(searching = false) }
            }
        }
    }

    fun selectTag(tag: String?) {
        _state.update { it.copy(selectedTag = if (it.selectedTag == tag) null else tag) }
        if (_state.value.searchQuery.isNotBlank()) {
            updateSearchQuery(_state.value.searchQuery)
        } else {
            refreshArtifacts()
        }
    }

    fun toggleFavorite(artifact: ArtifactSummary) {
        val next = !artifact.isFavorite
        _state.update { st ->
            st.copy(artifacts = st.artifacts.map { if (it.slug == artifact.slug) it.copy(favorite = next) else it })
        }
        viewModelScope.launch {
            try {
                api.setFavorite(artifact.slug, next)
            } catch (e: Exception) {
                flash(e.message ?: "Couldn't update favorite.")
                refreshArtifacts()
            }
        }
    }

    fun deleteArtifact(slug: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            try {
                api.delete(slug)
                _state.update { st -> st.copy(artifacts = st.artifacts.filterNot { it.slug == slug }) }
                flash("Artifact deleted")
                onDone()
            } catch (e: Exception) {
                flash(e.message ?: "Couldn't delete artifact.")
            }
        }
    }

    fun createArtifact(title: String, description: String, files: List<NewFile>, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val created = api.create(title = title.trim(), description = description.trim(), files = files)
                refreshArtifacts()
                flash("Created \"$title\"")
                onCreated(created.slug)
            } catch (e: Exception) {
                flash(e.message ?: "Couldn't create artifact.")
            }
        }
    }

    // ---- Activity, Settings, Tokens, Pro ----

    fun refreshActivity() {
        viewModelScope.launch {
            _state.update { it.copy(loadingActivity = true) }
            try {
                val list = api.activity()
                _state.update { it.copy(activity = list, loadingActivity = false) }
            } catch (_: Exception) {
                _state.update { it.copy(loadingActivity = false) }
            }
        }
    }

    fun refreshSettings() {
        viewModelScope.launch {
            runCatching { api.settings() }.onSuccess { s ->
                _state.update { it.copy(accountSettings = s) }
            }
        }
    }

    fun saveRetention(maxArtifacts: Int?, maxVersions: Int?) {
        viewModelScope.launch {
            try {
                val updated = api.updateSettings(maxArtifacts, maxVersions)
                _state.update { it.copy(accountSettings = updated) }
                val pruned = updated.pruned
                val note = if (pruned != null && (pruned.artifacts > 0 || pruned.versions > 0)) {
                    "Saved · pruned ${pruned.artifacts} artifacts, ${pruned.versions} versions"
                } else {
                    "Retention settings saved"
                }
                flash(note)
                refreshArtifacts()
            } catch (e: Exception) {
                flash(e.message ?: "Couldn't save retention settings.")
            }
        }
    }

    fun refreshPro() {
        viewModelScope.launch {
            runCatching { api.pro() }.onSuccess { p ->
                _state.update { it.copy(proStatus = p) }
            }
        }
    }

    fun refreshTokens() {
        viewModelScope.launch {
            runCatching { api.tokens() }.onSuccess { list ->
                _state.update { it.copy(tokens = list) }
            }
        }
    }

    fun makeToken(name: String, onCreated: (NewToken) -> Unit) {
        viewModelScope.launch {
            try {
                val tok = api.makeToken(name.trim())
                refreshTokens()
                onCreated(tok)
            } catch (e: Exception) {
                flash(e.message ?: "Couldn't create token.")
            }
        }
    }

    fun revokeToken(id: String) {
        viewModelScope.launch {
            try {
                api.revokeToken(id)
                refreshTokens()
                flash("Token revoked")
            } catch (e: Exception) {
                flash(e.message ?: "Couldn't revoke token.")
            }
        }
    }

    fun acceptInvite(token: String) {
        viewModelScope.launch {
            try {
                val slug = api.acceptInvite(token)
                refreshArtifacts()
                _state.update { it.copy(pendingOpenSlug = slug) }
                flash("Joined artifact")
            } catch (e: Exception) {
                flash(e.message ?: "Couldn't accept invite.")
            }
        }
    }

    // ---- Preferences & UI helpers ----

    fun setThemeMode(mode: AppThemeMode) {
        AppPrefs.setTheme(ctx, mode)
        _state.update { it.copy(themeMode = mode) }
    }

    fun setSpacing(spacing: HomeSpacing) {
        AppPrefs.setSpacing(ctx, spacing)
        _state.update { it.copy(spacing = spacing) }
    }

    fun setDefaultZoom(percent: Int) {
        AppPrefs.setDefaultZoom(ctx, percent)
        _state.update { it.copy(defaultZoom = percent) }
    }

    fun setFitDesktop(fit: Boolean) {
        AppPrefs.setFitDesktop(ctx, fit)
        _state.update { it.copy(fitDesktop = fit) }
    }

    fun dismissWhatsNew() {
        AppPrefs.setWhatsNewSeen(ctx, WhatsNew.CURRENT_VERSION)
        _state.update { it.copy(showWhatsNew = false) }
    }

    fun openWhatsNew() {
        _state.update { it.copy(showWhatsNew = true) }
    }

    fun flash(message: String) {
        _state.update { it.copy(toast = message) }
    }

    fun clearToast() {
        _state.update { it.copy(toast = null) }
    }

    fun queueOpenSlug(slug: String) {
        _state.update { it.copy(pendingOpenSlug = slug) }
    }

    fun consumeOpenSlug(): String? {
        val s = _state.value.pendingOpenSlug
        if (s != null) _state.update { it.copy(pendingOpenSlug = null) }
        return s
    }

    fun setPendingShare(payload: SharedPayload?) {
        _state.update { it.copy(pendingShare = payload) }
    }
}
