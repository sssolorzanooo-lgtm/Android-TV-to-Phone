package com.example

import android.content.Context
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.ConnectionState
import com.example.ui.screens.MainTvMirrorScreen
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.TVMirrorTheme
import com.example.ui.viewmodel.TvMirrorViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            TVMirrorTheme {
                val viewModel: TvMirrorViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val lifecycleOwner = LocalLifecycleOwner.current
                val context = LocalContext.current

                // Keep screen on only while actively mirroring or connecting; clear on pause/disconnect so device can sleep
                val keepScreenOn = uiState.connectionState == ConnectionState.CONNECTED_STREAMING ||
                    uiState.connectionState == ConnectionState.CONNECTING ||
                    uiState.connectionState == ConnectionState.AUTHENTICATING ||
                    uiState.connectionState == ConnectionState.SCANNING
                LaunchedEffect(keepScreenOn) {
                    if (keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                // Pause stream when leaving app or turning screen off, and reconnect automatically when returning
                DisposableEffect(lifecycleOwner, viewModel) {
                    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_STOP -> {
                                val isChangingConfigs = (context as? ComponentActivity)?.isChangingConfigurations == true
                                if (!isChangingConfigs) {
                                    viewModel.onAppBackgrounded(isScreenOff = powerManager?.isInteractive == false)
                                }
                            }
                            Lifecycle.Event.ON_START,
                            Lifecycle.Event.ON_RESUME -> {
                                if (powerManager?.isInteractive != false) {
                                    viewModel.onAppForegrounded()
                                }
                            }
                            else -> {}
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                // Back gesture handling
                BackHandler(enabled = uiState.isFullscreen || uiState.isSettingsOpen || uiState.isGuideOpen) {
                    when {
                        uiState.isFullscreen -> viewModel.toggleFullscreen()
                        uiState.isSettingsOpen -> viewModel.setSettingsOpen(false)
                        uiState.isGuideOpen -> viewModel.setGuideOpen(false)
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = DarkBackground
                ) {
                    MainTvMirrorScreen(viewModel = viewModel)
                }
            }
        }
    }
}
