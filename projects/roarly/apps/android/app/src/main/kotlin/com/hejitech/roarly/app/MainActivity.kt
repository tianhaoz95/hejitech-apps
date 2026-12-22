package com.hejitech.roarly.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.hejitech.roarly.app.ui.LibraryScreen
import com.hejitech.roarly.app.ui.ModesHelpSheet
import com.hejitech.roarly.app.ui.OnboardingScreen
import com.hejitech.roarly.app.ui.PaywallSheet
import com.hejitech.roarly.app.ui.PocketScreen
import com.hejitech.roarly.app.ui.RoarlyAppTheme
import com.hejitech.roarly.app.ui.SettingsScreen
import com.hejitech.roarly.app.ui.StoryScreen
import com.hejitech.roarly.app.ui.WhatsNewSheet
import com.hejitech.roarly.core.StoryMode

class MainActivity : ComponentActivity() {
    private val viewModel: RoarlyViewModel by viewModels()
    private var pendingStartAfterPermission = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission()
        if (pendingStartAfterPermission) {
            pendingStartAfterPermission = false
            viewModel.start(hasMicPermission = micGranted)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        applyLaunchExtras(intent)

        setContent {
            RoarlyAppTheme {
                val state by viewModel.ui.collectAsState()

                LaunchedEffect(state.isListening) {
                    if (state.isListening) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                when {
                    !state.onboarded -> {
                        OnboardingScreen(
                            onFinish = {
                                requestAudioPermissions()
                                viewModel.completeOnboarding()
                            },
                        )
                    }
                    state.pocketMode -> {
                        PocketScreen(onUnlock = { viewModel.exitPocket() })
                    }
                    state.paywallReason != null -> {
                        PaywallSheet(
                            reason = state.paywallReason!!,
                            onUnlockLocally = { viewModel.unlockProLocally() },
                            onDismiss = { viewModel.closePaywall() },
                        )
                    }
                    state.showWhatsNew -> {
                        WhatsNewSheet(onDismiss = { viewModel.setShowWhatsNew(false) })
                    }
                    state.showModesHelp -> {
                        ModesHelpSheet(
                            currentMode = state.mode,
                            onSelectMode = { viewModel.setMode(it) },
                            onPreview = { cue, vol -> viewModel.previewSound(cue, vol) },
                            onDismiss = { viewModel.setShowModesHelp(false) },
                        )
                    }
                    state.showLibrary -> {
                        LibraryScreen(
                            state = state,
                            onClose = { viewModel.setShowLibrary(false) },
                            onPreview = { cue -> viewModel.previewSound(cue, 0.8) },
                            onOpenPaywall = { viewModel.openPaywall(it) },
                            onToggleMuted = { viewModel.toggleMuted(it) },
                            onSaveCustomWords = { id, words -> viewModel.setCustomWords(id, words) },
                        )
                    }
                    state.showSettings -> {
                        SettingsScreen(
                            state = state,
                            onClose = { viewModel.setShowSettings(false) },
                            onSelectLanguage = { viewModel.setLanguage(it) },
                            onSelectAutomation = { viewModel.setAutomation(it) },
                            onSelectOutput = { viewModel.setOutput(it) },
                            onSelectSleepMinutes = { viewModel.setBedtimeSleepMinutes(it) },
                            onToggleShowWords = { viewModel.setShowWords(it) },
                            onOpenPaywall = { viewModel.openPaywall(it) },
                            onOpenWhatsNew = { viewModel.setShowWhatsNew(true) },
                        )
                    }
                    else -> {
                        StoryScreen(
                            state = state,
                            onToggleListening = { handleToggleListening() },
                            onSelectMode = { viewModel.setMode(it) },
                            onOpenModesHelp = { viewModel.setShowModesHelp(true) },
                            onOpenLibrary = { viewModel.setShowLibrary(true) },
                            onOpenSettings = { viewModel.setShowSettings(true) },
                            onEnterPocket = { viewModel.enterPocket() },
                            onTapCue = { viewModel.tap(it) },
                            onStopAmbient = { viewModel.stopAmbient(it) },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyLaunchExtras(intent)
    }

    private fun handleToggleListening() {
        if (viewModel.ui.value.isListening || viewModel.ui.value.isStarting) {
            viewModel.stop()
            return
        }
        if (hasMicPermission()) {
            viewModel.start(hasMicPermission = true)
        } else {
            pendingStartAfterPermission = true
            requestAudioPermissions()
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestAudioPermissions() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun applyLaunchExtras(intent: Intent?) {
        if (!BuildConfig.DEBUG || intent == null) return
        if (intent.getBooleanExtra("skipOnboarding", false)) viewModel.completeOnboarding()
        if (intent.getBooleanExtra("proUnlocked", false)) viewModel.unlockProLocally()
        when (intent.getStringExtra("mode")) {
            "play" -> viewModel.setMode(StoryMode.PLAY)
            "bedtime" -> viewModel.setMode(StoryMode.BEDTIME)
        }
        if (intent.getBooleanExtra("demoStory", false)) viewModel.startDemoStory()
        when (intent.getStringExtra("screen")) {
            "library" -> {
                viewModel.completeOnboarding()
                viewModel.setShowLibrary(true)
            }
            "settings" -> {
                viewModel.completeOnboarding()
                viewModel.setShowSettings(true)
            }
            "modesHelp" -> {
                viewModel.completeOnboarding()
                viewModel.setShowModesHelp(true)
            }
            "pocket" -> {
                viewModel.completeOnboarding()
                viewModel.unlockProLocally()
                viewModel.startDemoStory()
                viewModel.enterPocket()
            }
        }
    }
}
