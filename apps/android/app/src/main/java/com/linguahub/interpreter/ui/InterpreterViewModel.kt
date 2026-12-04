package com.linguahub.interpreter.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.linguahub.interpreter.audio.AudioEngine
import com.linguahub.interpreter.data.SecurePrefs
import com.linguahub.interpreter.live.GeminiLiveClient
import com.linguahub.interpreter.live.LiveServerEvent
import com.linguahub.interpreter.model.CaptureMode
import com.linguahub.interpreter.model.ConnectionState
import com.linguahub.interpreter.model.InterpretationDirection
import com.linguahub.interpreter.model.InterpreterSettings
import com.linguahub.interpreter.model.TranscriptTurn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class InterpreterUiState(
    val settings: InterpreterSettings = InterpreterSettings(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val isSessionActive: Boolean = false,
    val isPttPressed: Boolean = false,
    val micLevel: Float = 0f,
    val turns: List<TranscriptTurn> = emptyList(),
    val faceToFaceMode: Boolean = false,
    val showSettings: Boolean = false,
    val errorMessage: String? = null,
    val availableModels: List<String> = emptyList(),
    val isLoadingModels: Boolean = false,
    val modelsStatus: String? = null,
)

class InterpreterViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = SecurePrefs(application)
    private val _uiState = MutableStateFlow(InterpreterUiState(settings = prefs.load()))
    val uiState: StateFlow<InterpreterUiState> = _uiState.asStateFlow()

    private val audioEngine: AudioEngine = AudioEngine(
        scope = viewModelScope,
        onPcmChunk = { chunk -> liveClient.sendPcm16k(chunk) },
        onMicLevel = { level -> _uiState.update { it.copy(micLevel = level) } },
    )

    private val liveClient: GeminiLiveClient = GeminiLiveClient(
        onEvent = ::handleLiveEvent,
        onClosed = { reason ->
            viewModelScope.launch(Dispatchers.Main) {
                audioEngine.releaseAll()
                _uiState.update {
                    it.copy(
                        isSessionActive = false,
                        isPttPressed = false,
                        micLevel = 0f,
                        connectionState = if (reason != null) ConnectionState.ERROR else ConnectionState.DISCONNECTED,
                        errorMessage = reason ?: it.errorMessage,
                    )
                }
            }
        },
    )

    fun startSession() {
        val currentSettings = _uiState.value.settings
        if (currentSettings.apiKey.isBlank()) {
            _uiState.update {
                it.copy(
                    showSettings = true,
                    errorMessage = "Anh nhập khóa API Gemini trong Cài đặt trước khi bắt đầu phiên dịch.",
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                isSessionActive = true,
                connectionState = ConnectionState.CONNECTING,
                errorMessage = null,
            )
        }
        audioEngine.startPlayback()
        liveClient.connect(currentSettings)
    }

    fun stopSession() {
        liveClient.disconnect()
        audioEngine.releaseAll()
        _uiState.update {
            it.copy(
                isSessionActive = false,
                isPttPressed = false,
                micLevel = 0f,
                connectionState = ConnectionState.DISCONNECTED,
            )
        }
    }

    fun onPttPressStart() {
        val state = _uiState.value
        if (!state.isSessionActive || state.connectionState == ConnectionState.CONNECTING) return
        audioEngine.flushPlayback()
        audioEngine.micMuted = false
        try {
            audioEngine.startCapture()
            _uiState.update { it.copy(isPttPressed = true, connectionState = ConnectionState.READY) }
        } catch (e: Exception) {
            _uiState.update { it.copy(errorMessage = e.message ?: "Không mở được micro.") }
        }
    }

    fun onPttPressEnd() {
        if (!_uiState.value.isPttPressed) return
        audioEngine.stopCapture()
        liveClient.sendAudioStreamEnd()
        _uiState.update { it.copy(isPttPressed = false) }
    }

    fun cycleDirection() {
        val all = InterpretationDirection.entries
        val current = _uiState.value.settings.direction
        val next = all[(all.indexOf(current) + 1) % all.size]
        updateSettings(_uiState.value.settings.copy(direction = next))
    }

    fun toggleFaceToFace() {
        _uiState.update { it.copy(faceToFaceMode = !it.faceToFaceMode) }
    }

    fun openSettings() {
        _uiState.update { it.copy(showSettings = true) }
        val key = _uiState.value.settings.apiKey.trim()
        if (key.isNotBlank() && _uiState.value.availableModels.isEmpty()) {
            loadLiveModels(key)
        }
    }

    fun loadLiveModels(apiKey: String) {
        val key = apiKey.trim()
        if (key.isBlank()) {
            _uiState.update {
                it.copy(
                    isLoadingModels = false,
                    availableModels = emptyList(),
                    modelsStatus = "Nhập khóa API Gemini để tự động tải danh sách model.",
                )
            }
            return
        }
        _uiState.update { it.copy(isLoadingModels = true, modelsStatus = "Đang tải danh sách model từ Gemini…") }
        viewModelScope.launch(Dispatchers.IO) {
            val result = liveClient.fetchLiveModels(key)
            result.onSuccess { models ->
                _uiState.update {
                    it.copy(
                        isLoadingModels = false,
                        availableModels = models,
                        modelsStatus = "Đã tải ${models.size} model hỗ trợ Gemini Live.",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingModels = false,
                        modelsStatus = err.message ?: "Không tải được danh sách model.",
                    )
                }
            }
        }
    }

    fun closeSettings() {
        _uiState.update { it.copy(showSettings = false) }
    }

    fun clearTurns() {
        _uiState.update { it.copy(turns = emptyList()) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun updateSettings(next: InterpreterSettings) {
        prefs.save(next)
        val wasActive = _uiState.value.isSessionActive
        _uiState.update { it.copy(settings = next, errorMessage = null) }
        if (wasActive) {
            // Reconnect immediately so new direction/voice/model takes effect.
            stopSession()
            startSession()
        }
    }

    private fun handleLiveEvent(event: LiveServerEvent) {
        when (event) {
            is LiveServerEvent.SetupComplete -> {
                viewModelScope.launch(Dispatchers.Main) {
                    val state = _uiState.value
                    _uiState.update { it.copy(connectionState = ConnectionState.READY, errorMessage = null) }
                    if (state.settings.captureMode == CaptureMode.HANDS_FREE) {
                        audioEngine.micMuted = false
                        try {
                            audioEngine.startCapture()
                        } catch (e: Exception) {
                            _uiState.update { it.copy(errorMessage = e.message ?: "Không mở được micro.") }
                            stopSession()
                        }
                    }
                }
            }

            is LiveServerEvent.AudioChunk -> {
                if (_uiState.value.settings.muteMicWhileAiSpeaks &&
                    _uiState.value.settings.captureMode == CaptureMode.HANDS_FREE
                ) {
                    audioEngine.micMuted = true
                }
                audioEngine.playBase64Pcm24k(event.base64Pcm24k)
                _uiState.update {
                    if (it.connectionState == ConnectionState.AI_SPEAKING) it
                    else it.copy(connectionState = ConnectionState.AI_SPEAKING)
                }
            }

            is LiveServerEvent.InputTranscript -> {
                _uiState.update { state ->
                    val list = state.turns.toMutableList()
                    val last = list.lastOrNull()
                    if (last != null && !last.isComplete && last.translatedText.isEmpty()) {
                        list[list.lastIndex] = last.copy(spokenText = (last.spokenText + event.text).trimStart())
                    } else {
                        list.add(TranscriptTurn(id = UUID.randomUUID().toString(), spokenText = event.text.trimStart()))
                    }
                    state.copy(turns = list.takeLast(60))
                }
            }

            is LiveServerEvent.OutputTranscript -> {
                _uiState.update { state ->
                    val list = state.turns.toMutableList()
                    val last = list.lastOrNull()
                    if (last != null && !last.isComplete) {
                        list[list.lastIndex] = last.copy(translatedText = (last.translatedText + event.text).trimStart())
                    } else {
                        list.add(TranscriptTurn(id = UUID.randomUUID().toString(), translatedText = event.text.trimStart()))
                    }
                    state.copy(turns = list.takeLast(60))
                }
            }

            is LiveServerEvent.TurnComplete -> {
                audioEngine.micMuted = false
                _uiState.update { state ->
                    val list = state.turns.toMutableList()
                    val last = list.lastOrNull()
                    if (last != null && !last.isComplete) {
                        list[list.lastIndex] = last.copy(isComplete = true)
                    }
                    state.copy(
                        turns = list,
                        connectionState = if (state.isSessionActive) ConnectionState.READY else ConnectionState.DISCONNECTED,
                    )
                }
            }

            is LiveServerEvent.Interrupted -> {
                audioEngine.flushPlayback()
                audioEngine.micMuted = false
                _uiState.update {
                    it.copy(connectionState = if (it.isSessionActive) ConnectionState.READY else ConnectionState.DISCONNECTED)
                }
            }

            is LiveServerEvent.Error -> {
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.ERROR,
                        errorMessage = event.message,
                    )
                }
            }

            LiveServerEvent.Ignored -> Unit
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopSession()
    }
}
