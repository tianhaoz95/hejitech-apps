package com.hejitech.tinytouch.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

class MainActivity : ComponentActivity() {
    private val viewModel: PhoneViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val forceWhatsNew = intent?.getBooleanExtra("showWhatsNew", false) == true
        setContent {
            TinyTouchApp(viewModel, forceWhatsNew = forceWhatsNew)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.checkConnection()
    }
}

@Composable
fun TinyTouchApp(viewModel: PhoneViewModel, forceWhatsNew: Boolean = false) {
    val navController = rememberNavController()
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showWhatsNew by remember { mutableStateOf(forceWhatsNew) }

    LaunchedEffect(Unit) {
        if (!showWhatsNew && WhatsNew.shouldShow(context)) {
            showWhatsNew = true
        }
    }

    NavHost(navController = navController, startDestination = "dashboard") {
        composable("dashboard") {
            DashboardScreen(
                state = state,
                onSelectMode = viewModel::selectMode,
                onSetTimer = viewModel::setTimer,
                onToggleSound = viewModel::setSound,
                onSetVolume = viewModel::setVolumeLevel,
                onToggleVoice = viewModel::setVoice,
                onToggleHaptics = viewModel::setHaptics,
                onToggleLowStim = viewModel::setLowStimulation,
                onSetHoldDuration = viewModel::setLockHoldDuration,
                onTriggerLullaby = viewModel::triggerLullabyNow,
                onSyncNow = viewModel::manualSync,
                onOpenGuide = { navController.navigate("guide") },
                onOpenPreview = { navController.navigate("preview") },
                onOpenWhatsNew = { showWhatsNew = true }
            )
        }
        composable("guide") {
            SafetyGuideScreen(onBack = { navController.popBackStack() })
        }
        composable("preview") {
            GamePreviewScreen(
                lowStimulation = state.lowStimulation,
                voiceEnabled = state.voiceEnabled,
                onBack = { navController.popBackStack() }
            )
        }
    }

    if (showWhatsNew) {
        WhatsNewSheet(onDismiss = {
            WhatsNew.markSeen(context)
            showWhatsNew = false
        })
    }
}
