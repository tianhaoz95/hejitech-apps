package com.hejitech.folio.wear

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.hejitech.folio.core.model.AccountSettings
import com.hejitech.folio.core.model.ArtifactSummary
import com.hejitech.folio.core.net.BackendConfig
import com.hejitech.folio.core.net.FolioApiClient
import com.hejitech.folio.core.net.FolioApiException
import com.hejitech.folio.core.sync.WatchMessage
import com.hejitech.folio.core.sync.WatchSyncPayload
import com.hejitech.folio.wear.sync.WatchDisplayMode
import com.hejitech.folio.wear.sync.WearSessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class WearUiState(
    val signedIn: Boolean = false,
    val email: String? = null,
    val artifacts: List<ArtifactSummary> = emptyList(),
    val accountSettings: AccountSettings? = null,
    val displayMode: WatchDisplayMode = WatchDisplayMode.READER,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val syncingPhone: Boolean = false,
    val error: String? = null
)

class WearViewModel(application: Application) : AndroidViewModel(application) {
    private val ctx get() = getApplication<Application>()

    var api: FolioApiClient = FolioApiClient(BackendConfig.PRODUCTION, clientName = "Wear OS")
        private set

    private val _state = MutableStateFlow(
        WearUiState(displayMode = WearSessionStore.displayMode(ctx))
    )
    val state: StateFlow<WearUiState> = _state.asStateFlow()

    init {
        val initial = WearSessionStore.load(ctx)
        if (initial != null) {
            applyPayload(initial)
        }
        viewModelScope.launch {
            WearSessionStore.payload.collect { payload ->
                if (payload != null) applyPayload(payload)
            }
        }
        if (!_state.value.signedIn) {
            requestSessionFromPhone()
        }
    }

    private fun applyPayload(payload: WatchSyncPayload) {
        val cfg = payload.backend ?: BackendConfig.PRODUCTION
        if (cfg != api.config) {
            api = FolioApiClient(cfg, clientName = "Wear OS")
        }
        api.onSessionChange = { updated ->
            WearSessionStore.updateSession(ctx, updated, cfg)
        }
        api.restoreSession(payload.session)
        val s = api.currentSession
        val wasSignedIn = _state.value.signedIn
        _state.update {
            it.copy(
                signedIn = s != null,
                email = s?.email,
                artifacts = if (s == null) emptyList() else it.artifacts,
                loaded = if (s == null) false else it.loaded,
                error = if (s == null) null else it.error
            )
        }
        if (s != null && (!wasSignedIn || _state.value.artifacts.isEmpty())) {
            refresh()
            refreshSettings()
        }
    }

    fun refresh() {
        if (!_state.value.signedIn) {
            requestSessionFromPhone()
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val list = api.artifacts().sortedWith(
                    compareByDescending<ArtifactSummary> { it.isFavorite }
                        .thenByDescending { it.updatedInstant }
                )
                _state.update { it.copy(artifacts = list, loading = false, loaded = true, error = null) }
            } catch (e: FolioApiException) {
                if (e.isSignedOut) {
                    api.signOut()
                    _state.update { it.copy(signedIn = false, loading = false, artifacts = emptyList()) }
                } else {
                    _state.update { it.copy(loading = false, error = e.message) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "Failed to load") }
            }
        }
    }

    fun refreshSettings() {
        if (!_state.value.signedIn) return
        viewModelScope.launch {
            runCatching { api.settings() }.onSuccess { s ->
                _state.update { it.copy(accountSettings = s) }
            }
        }
    }

    fun setDisplayMode(mode: WatchDisplayMode) {
        WearSessionStore.setDisplayMode(ctx, mode)
        _state.update { it.copy(displayMode = mode) }
    }

    fun requestSessionFromPhone() {
        viewModelScope.launch {
            _state.update { it.copy(syncingPhone = true) }
            runCatching {
                // First check any persisted DataItem in the Wearable Data Layer.
                val items = Wearable.getDataClient(ctx)
                    .getDataItems(Uri.parse("wear://*${WatchMessage.PATH_SYNC_SESSION}"))
                    .await()
                try {
                    for (item in items) {
                        val bytes = DataMapItem.fromDataItem(item).dataMap.getByteArray(WatchMessage.DATA_KEY_PAYLOAD)
                        if (bytes != null) {
                            WatchSyncPayload.decode(bytes)?.let { WearSessionStore.save(ctx, it) }
                        }
                    }
                } finally {
                    items.release()
                }
                // Then ask any connected phone node to push its latest session.
                val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
                val msgClient = Wearable.getMessageClient(ctx)
                for (node in nodes) {
                    msgClient.sendMessage(node.id, WatchMessage.PATH_REQUEST_SESSION, ByteArray(0)).await()
                }
            }
            _state.update { it.copy(syncingPhone = false) }
        }
    }

    fun debugAutoSignIn(local: Boolean = true) {
        if (!BuildConfig.DEBUG) return
        val cfg = if (local) BackendConfig.LOCAL_DEVICE else BackendConfig.PRODUCTION
        api = FolioApiClient(cfg, clientName = "Wear OS")
        viewModelScope.launch {
            runCatching { api.reviewSignIn("review@example.com", "folio-review-dev") }.onSuccess { session ->
                WearSessionStore.updateSession(ctx, session, cfg)
            }
        }
    }
}
