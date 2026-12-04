package com.linguahub.interpreter

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.linguahub.interpreter.ui.InterpreterScreen
import com.linguahub.interpreter.ui.InterpreterViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: InterpreterViewModel by viewModels()

    private val requestMicPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                viewModel.startSession()
            } else {
                // Keep UI explicit when microphone permission is denied.
                viewModel.stopSession()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                val state by viewModel.uiState.collectAsState()
                InterpreterScreen(
                    state = state,
                    onStartRequested = { ensureMicAndStart() },
                    onStop = { viewModel.stopSession() },
                    onPttStart = { viewModel.onPttPressStart() },
                    onPttEnd = { viewModel.onPttPressEnd() },
                    onCycleDirection = { viewModel.cycleDirection() },
                    onToggleFaceToFace = { viewModel.toggleFaceToFace() },
                    onClearTurns = { viewModel.clearTurns() },
                    onOpenSettings = { viewModel.openSettings() },
                    onCloseSettings = { viewModel.closeSettings() },
                    onSaveSettings = { viewModel.updateSettings(it) },
                    onLoadModels = { viewModel.loadLiveModels(it) },
                    onDismissError = { viewModel.clearError() },
                )
            }
        }
    }

    private fun ensureMicAndStart() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.startSession()
        } else {
            requestMicPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onStop() {
        super.onStop()
        // Never keep the microphone open when the app moves to the background.
        viewModel.stopSession()
    }
}
