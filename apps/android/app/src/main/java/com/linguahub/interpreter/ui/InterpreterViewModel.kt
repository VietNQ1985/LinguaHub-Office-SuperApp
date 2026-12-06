package com.linguahub.interpreter.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.linguahub.interpreter.BuildConfig
import com.linguahub.interpreter.audio.AudioEngine
import com.linguahub.interpreter.data.SecurePrefs
import com.linguahub.interpreter.live.GeminiLiveClient
import com.linguahub.interpreter.live.LiveServerEvent
import com.linguahub.interpreter.model.CaptureMode
import com.linguahub.interpreter.model.ConnectionState
import com.linguahub.interpreter.model.EngineMode
import com.linguahub.interpreter.model.InterpretationDirection
import com.linguahub.interpreter.model.InterpreterSettings
import com.linguahub.interpreter.model.TranscriptTurn
import com.linguahub.interpreter.offline.HyMtModelManager
import com.linguahub.interpreter.offline.HyMtNative
import com.linguahub.interpreter.offline.HyMtPromptBuilder
import com.linguahub.interpreter.offline.MlKitLanguageResolver
import com.linguahub.interpreter.offline.MlKitOfflineTranslator
import com.linguahub.interpreter.offline.OfflineSpeechController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    val offlineModelReady: Boolean = false,
    val offlineNativeAvailable: Boolean = false,
    val offlineDownloading: Boolean = false,
    val offlineDownloadProgress: Int = 0,
    val offlineModelLoaded: Boolean = false,
    val offlineListeningLocale: String? = null,
    val offlineStatusNote: String? = null,
    val mlKitDownloadedLanguages: Set<String> = emptySet(),
    val mlKitDownloading: Boolean = false,
    val mlKitStatusNote: String? = null,
) {
    val mlKitReadyForDirection: Boolean
        get() = mlKitDownloadedLanguages.containsAll(
            MlKitLanguageResolver.requiredLanguages(settings.direction),
        )

    val activeOfflineReady: Boolean
        get() = when (settings.engineMode) {
            EngineMode.MLKIT_OFFLINE -> mlKitReadyForDirection
            EngineMode.HYMT_OFFLINE -> offlineModelReady && offlineNativeAvailable
            EngineMode.GEMINI_LIVE -> false
        }
}

class InterpreterViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = SecurePrefs(application)
    private val modelManager = HyMtModelManager(application)
    private val mlKitTranslator = MlKitOfflineTranslator()
    private val speechController = OfflineSpeechController(application)
    private val offlineMutex = Mutex()
    private var offlineJob: Job? = null

    private val _uiState = MutableStateFlow(
        InterpreterUiState(
            settings = prefs.load(),
            offlineModelReady = modelManager.isModelReady(),
            offlineNativeAvailable = BuildConfig.HYMT_NATIVE_ENABLED && HyMtNative.isLibraryLoaded(),
        ),
    )
    val uiState: StateFlow<InterpreterUiState> = _uiState.asStateFlow()

    init {
        refreshMlKitModels()
    }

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
        if (currentSettings.engineMode.isOffline) {
            val defaultLocale = defaultOfflineLocale(currentSettings.direction)
            startOfflineVoiceTurn(defaultLocale)
            return
        }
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
        stopOfflineVoiceTurn()
        _uiState.update {
            it.copy(
                isSessionActive = false,
                isPttPressed = false,
                micLevel = 0f,
                offlineListeningLocale = null,
                connectionState = ConnectionState.DISCONNECTED,
            )
        }
    }

    fun setEngineMode(mode: EngineMode) {
        if (_uiState.value.settings.engineMode == mode) return
        stopSession()
        val next = _uiState.value.settings.copy(engineMode = mode)
        prefs.save(next)
        _uiState.update {
            it.copy(
                settings = next,
                errorMessage = null,
                offlineModelReady = modelManager.isModelReady(),
            )
        }
        if (mode == EngineMode.MLKIT_OFFLINE) {
            refreshMlKitModels()
        }
    }

    fun refreshMlKitModels() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { mlKitTranslator.getDownloadedLanguages() }
                .onSuccess { langs ->
                    _uiState.update { it.copy(mlKitDownloadedLanguages = langs) }
                }
        }
    }

    fun downloadMlKitModels() {
        if (_uiState.value.mlKitDownloading) return
        _uiState.update {
            it.copy(
                mlKitDownloading = true,
                mlKitStatusNote = "Đang tải gói ngôn ngữ Offline Nhanh (Việt / Anh / Indo)…",
                errorMessage = null,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val res = mlKitTranslator.downloadCoreLanguages { step ->
                _uiState.update { it.copy(mlKitStatusNote = step) }
            }
            res.onSuccess { langs ->
                _uiState.update {
                    it.copy(
                        mlKitDownloading = false,
                        mlKitDownloadedLanguages = langs,
                        mlKitStatusNote = "Đã sẵn sàng Offline Nhanh (Việt · Anh · Indo).",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        mlKitDownloading = false,
                        mlKitStatusNote = null,
                        errorMessage = err.message ?: "Chưa tải được gói ngôn ngữ ML Kit.",
                    )
                }
                refreshMlKitModels()
            }
        }
    }

    fun deleteMlKitModels() {
        stopOfflineVoiceTurn()
        viewModelScope.launch(Dispatchers.IO) {
            mlKitTranslator.deleteCoreLanguages()
            val langs = runCatching { mlKitTranslator.getDownloadedLanguages() }.getOrDefault(emptySet())
            _uiState.update {
                it.copy(
                    mlKitDownloadedLanguages = langs,
                    mlKitStatusNote = "Đã xóa gói ngôn ngữ ML Kit khỏi máy.",
                )
            }
        }
    }

    fun runMlKitBenchmark() {
        if (_uiState.value.mlKitDownloading) return
        if (!_uiState.value.mlKitDownloadedLanguages.containsAll(setOf(MlKitLanguageResolver.LANG_EN, MlKitLanguageResolver.LANG_VI))) {
            _uiState.update {
                it.copy(errorMessage = "Cần tải gói Offline Nhanh (Anh + Việt) trước khi đo tốc độ.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    connectionState = ConnectionState.TRANSLATING,
                    mlKitStatusNote = "Đang thử dịch ML Kit Offline…",
                    errorMessage = null,
                )
            }
            val sample = "Please confirm the purchase order quantity and unit of measure before 3 PM."
            val pair = MlKitLanguageResolver.resolveLanguagePair(
                direction = InterpretationDirection.EN_TO_VI,
                sourceText = sample,
                spokenLocaleTag = "en-US",
            )
            val result = withContext(Dispatchers.IO) {
                val t0 = SystemClock.elapsedRealtime()
                val text = runCatching { mlKitTranslator.translate(pair, sample) }
                val elapsed = SystemClock.elapsedRealtime() - t0
                text to elapsed
            }
            result.first.onSuccess { translated ->
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.DISCONNECTED,
                        mlKitStatusNote = "Đo tốc độ (${result.second} ms): $translated",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.ERROR,
                        mlKitStatusNote = null,
                        errorMessage = err.message ?: "Chưa chạy được thử nghiệm ML Kit.",
                    )
                }
            }
        }
    }

    fun downloadOfflineModel() {
        if (_uiState.value.offlineDownloading) return
        _uiState.update {
            it.copy(
                offlineDownloading = true,
                offlineDownloadProgress = 0,
                offlineStatusNote = "Đang tải HY-MT1.5 1.25-bit (~${HyMtModelManager.MODEL_MEGABYTES} MB)…",
                errorMessage = null,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val res = modelManager.downloadModel { pct ->
                _uiState.update { it.copy(offlineDownloadProgress = pct) }
            }
            res.onSuccess {
                _uiState.update {
                    it.copy(
                        offlineDownloading = false,
                        offlineDownloadProgress = 100,
                        offlineModelReady = true,
                        offlineStatusNote = "Đã tải & chuẩn hóa model HY-MT1.5 1.25-bit sẵn sàng ngoại tuyến.",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        offlineDownloading = false,
                        offlineModelReady = modelManager.isModelReady(),
                        offlineStatusNote = null,
                        errorMessage = err.message ?: "Chưa tải được model ngoại tuyến.",
                    )
                }
            }
        }
    }

    fun deleteOfflineModel() {
        stopOfflineVoiceTurn()
        viewModelScope.launch(Dispatchers.IO) {
            offlineMutex.withLock {
                HyMtNative.unload()
                modelManager.deleteModel()
            }
            _uiState.update {
                it.copy(
                    offlineModelReady = false,
                    offlineModelLoaded = false,
                    offlineDownloadProgress = 0,
                    offlineStatusNote = "Đã xóa model HY-MT1.5 1.25-bit khỏi máy.",
                )
            }
        }
    }

    fun runOfflineBenchmark() {
        if (_uiState.value.offlineDownloading) return
        viewModelScope.launch {
            val loaded = ensureOfflineModelLoaded()
            if (!loaded) return@launch

            _uiState.update {
                it.copy(
                    connectionState = ConnectionState.TRANSLATING,
                    offlineStatusNote = "Đang chạy thử dịch đo tốc độ ARM NEON…",
                    errorMessage = null,
                )
            }
            val sample = "Please confirm the purchase order quantity and unit of measure before 3 PM."
            val prompt = HyMtPromptBuilder.buildPrompt(
                sourceText = sample,
                targetLanguage = "Vietnamese",
                businessErpGlossary = _uiState.value.settings.businessErpGlossary,
            )
            val result = withContext(Dispatchers.IO) {
                offlineMutex.withLock {
                    val t0 = SystemClock.elapsedRealtime()
                    val text = runCatching {
                        HyMtNative.translate(prompt, maxTokens = 160) { _ -> }
                    }
                    val elapsed = SystemClock.elapsedRealtime() - t0
                    text to elapsed
                }
            }
            result.first.onSuccess { translated ->
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.DISCONNECTED,
                        offlineStatusNote = "Đo tốc độ (${result.second} ms): $translated",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.ERROR,
                        offlineStatusNote = null,
                        errorMessage = err.message ?: "Chưa chạy được thử nghiệm ngoại tuyến.",
                    )
                }
            }
        }
    }

    fun startOfflineVoiceTurn(spokenLocaleTag: String) {
        if (_uiState.value.offlineListeningLocale == spokenLocaleTag) {
            speechController.stopListening()
            return
        }
        offlineJob?.cancel()
        HyMtNative.cancel()
        speechController.stopSpeaking()

        val activeMode = _uiState.value.settings.engineMode
        if (activeMode == EngineMode.MLKIT_OFFLINE) {
            if (!_uiState.value.mlKitReadyForDirection) {
                _uiState.update {
                    it.copy(
                        errorMessage = "Chưa tải gói ngôn ngữ Offline Nhanh (~60 MB). Bấm nút Tải gói ở trên hoặc trong Cài đặt.",
                    )
                }
                return
            }
        } else {
            if (!_uiState.value.offlineModelReady) {
                _uiState.update {
                    it.copy(
                        errorMessage = "Chưa có model HY-MT1.5 1.25-bit trên máy. Bấm Tải model (~441 MB) để dùng chế độ HY-MT.",
                    )
                }
                return
            }
            if (!_uiState.value.offlineNativeAvailable) {
                _uiState.update {
                    it.copy(
                        errorMessage = "Bản APK này chưa kèm thư viện native ARM64 NEON (libhymt_jni.so). Hãy dùng bản APK build từ GitHub Actions CI.",
                    )
                }
                return
            }
        }

        offlineJob = viewModelScope.launch {
            if (activeMode == EngineMode.HYMT_OFFLINE && !ensureOfflineModelLoaded()) {
                return@launch
            }

            val turnId = UUID.randomUUID().toString()
            _uiState.update { state ->
                val list = (state.turns + TranscriptTurn(id = turnId)).takeLast(60)
                state.copy(
                    turns = list,
                    isSessionActive = true,
                    offlineListeningLocale = spokenLocaleTag,
                    connectionState = ConnectionState.READY,
                    errorMessage = null,
                )
            }

            speechController.startListening(
                localeTag = spokenLocaleTag,
                preferOffline = true,
                onPartial = { partial ->
                    updateTurn(turnId) { it.copy(spokenText = partial) }
                },
                onFinal = { finalText ->
                    _uiState.update { it.copy(offlineListeningLocale = null, micLevel = 0f) }
                    updateTurn(turnId) { it.copy(spokenText = finalText) }
                    offlineJob = viewModelScope.launch {
                        dispatchOfflineTranslation(turnId, finalText, spokenLocaleTag)
                    }
                },
                onRms = { level ->
                    _uiState.update { it.copy(micLevel = level) }
                },
                onError = { errMsg ->
                    _uiState.update { state ->
                        val cleanedTurns = state.turns.filterNot { it.id == turnId && it.spokenText.isBlank() }
                        state.copy(
                            turns = cleanedTurns,
                            isSessionActive = false,
                            offlineListeningLocale = null,
                            micLevel = 0f,
                            connectionState = ConnectionState.DISCONNECTED,
                            errorMessage = errMsg,
                        )
                    }
                },
            )
        }
    }

    fun stopOfflineVoiceTurn() {
        offlineJob?.cancel()
        offlineJob = null
        HyMtNative.cancel()
        speechController.cancelListening()
        speechController.stopSpeaking()
        _uiState.update {
            it.copy(
                isSessionActive = false,
                offlineListeningLocale = null,
                micLevel = 0f,
                connectionState = ConnectionState.DISCONNECTED,
            )
        }
    }

    fun translateOfflineText(rawText: String, spokenLocaleTag: String? = null) {
        val text = rawText.trim()
        if (text.isBlank()) return
        offlineJob?.cancel()
        HyMtNative.cancel()
        speechController.stopSpeaking()

        val activeMode = _uiState.value.settings.engineMode
        if (activeMode == EngineMode.MLKIT_OFFLINE && !_uiState.value.mlKitReadyForDirection) {
            _uiState.update {
                it.copy(errorMessage = "Chưa tải gói ngôn ngữ Offline Nhanh (~60 MB). Bấm Tải gói để dịch ngay.")
            }
            return
        }

        offlineJob = viewModelScope.launch {
            if (activeMode == EngineMode.HYMT_OFFLINE && !ensureOfflineModelLoaded()) {
                return@launch
            }
            val turnId = UUID.randomUUID().toString()
            _uiState.update { state ->
                state.copy(
                    turns = (state.turns + TranscriptTurn(id = turnId, spokenText = text)).takeLast(60),
                    isSessionActive = true,
                    errorMessage = null,
                )
            }
            dispatchOfflineTranslation(turnId, text, spokenLocaleTag)
        }
    }

    fun speakTurn(text: String, localeTag: String) {
        speechController.speak(text, localeTag)
    }

    private suspend fun ensureOfflineModelLoaded(): Boolean {
        if (_uiState.value.offlineModelLoaded) return true
        if (!modelManager.isModelReady()) {
            _uiState.update {
                it.copy(
                    offlineModelReady = false,
                    errorMessage = "Chưa tải model HY-MT1.5 1.25-bit (~441 MB).",
                )
            }
            return false
        }
        if (!_uiState.value.offlineNativeAvailable) {
            _uiState.update {
                it.copy(
                    errorMessage = "Bản APK chưa có native kernel ARM64 NEON (libhymt_jni.so).",
                )
            }
            return false
        }
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.LOADING_MODEL,
                errorMessage = null,
            )
        }
        val ok = withContext(Dispatchers.IO) {
            offlineMutex.withLock {
                val nativeLibDir = getApplication<Application>().applicationInfo.nativeLibraryDir
                HyMtNative.init(nativeLibDir)
                modelManager.ensureNormalized()
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                HyMtNative.loadModel(modelManager.modelFile().absolutePath, threads)
            }
        }
        _uiState.update {
            it.copy(
                offlineModelLoaded = ok,
                connectionState = if (ok) ConnectionState.DISCONNECTED else ConnectionState.ERROR,
                errorMessage = if (ok) null else "Không nạp được model HY-MT1.5 1.25-bit vào bộ nhớ.",
            )
        }
        return ok
    }

    private suspend fun dispatchOfflineTranslation(
        turnId: String,
        sourceText: String,
        spokenLocaleTag: String?,
    ) {
        if (_uiState.value.settings.engineMode == EngineMode.MLKIT_OFFLINE) {
            runMlKitTranslation(turnId, sourceText, spokenLocaleTag)
        } else {
            runOfflineTranslation(turnId, sourceText, spokenLocaleTag)
        }
    }

    private suspend fun runMlKitTranslation(
        turnId: String,
        sourceText: String,
        spokenLocaleTag: String?,
    ) {
        val currentSettings = _uiState.value.settings
        val pair = MlKitLanguageResolver.resolveLanguagePair(
            direction = currentSettings.direction,
            sourceText = sourceText,
            spokenLocaleTag = spokenLocaleTag,
        )

        _uiState.update {
            it.copy(
                isSessionActive = true,
                connectionState = ConnectionState.TRANSLATING,
                errorMessage = null,
            )
        }

        val outcome = withContext(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            val translated = runCatching { mlKitTranslator.translate(pair, sourceText) }
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            translated to elapsed
        }

        outcome.first.onSuccess { finalTranslated ->
            updateTurn(turnId) {
                it.copy(
                    translatedText = finalTranslated,
                    isComplete = true,
                    latencyMs = outcome.second,
                    targetLocaleTag = pair.targetTtsLocaleTag,
                    engineTag = EngineMode.MLKIT_OFFLINE.shortLabel,
                )
            }
            if (currentSettings.offlineAutoSpeak && finalTranslated.isNotBlank()) {
                _uiState.update { it.copy(connectionState = ConnectionState.AI_SPEAKING) }
                speechController.speak(finalTranslated, pair.targetTtsLocaleTag) {
                    _uiState.update {
                        it.copy(
                            isSessionActive = false,
                            connectionState = ConnectionState.DISCONNECTED,
                        )
                    }
                }
            } else {
                _uiState.update {
                    it.copy(
                        isSessionActive = false,
                        connectionState = ConnectionState.DISCONNECTED,
                    )
                }
            }
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    isSessionActive = false,
                    connectionState = ConnectionState.ERROR,
                    errorMessage = err.message ?: "Dịch Offline Nhanh chưa thành công.",
                )
            }
        }
    }

    private suspend fun runOfflineTranslation(
        turnId: String,
        sourceText: String,
        spokenLocaleTag: String?,
    ) {
        val currentSettings = _uiState.value.settings
        val (targetLang, ttsLocaleTag) = HyMtPromptBuilder.resolveTargetLanguage(
            direction = currentSettings.direction,
            sourceText = sourceText,
            spokenLocaleTag = spokenLocaleTag,
        )
        val prompt = HyMtPromptBuilder.buildPrompt(
            sourceText = sourceText,
            targetLanguage = targetLang,
            businessErpGlossary = currentSettings.businessErpGlossary,
        )

        _uiState.update {
            it.copy(
                isSessionActive = true,
                connectionState = ConnectionState.TRANSLATING,
                errorMessage = null,
            )
        }

        val outcome = withContext(Dispatchers.IO) {
            offlineMutex.withLock {
                val startedAt = SystemClock.elapsedRealtime()
                val streamBuf = StringBuilder()
                val translated = runCatching {
                    HyMtNative.translate(prompt, maxTokens = 256) { piece ->
                        streamBuf.append(piece)
                        val partial = HyMtPromptBuilder.stripSpecialTokens(streamBuf.toString())
                        updateTurn(turnId) { it.copy(translatedText = partial) }
                    }
                }
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                translated to elapsed
            }
        }

        outcome.first.onSuccess { finalTranslated ->
            updateTurn(turnId) {
                it.copy(
                    translatedText = finalTranslated,
                    isComplete = true,
                    latencyMs = outcome.second,
                    targetLocaleTag = ttsLocaleTag,
                    engineTag = EngineMode.HYMT_OFFLINE.shortLabel,
                )
            }
            if (currentSettings.offlineAutoSpeak && finalTranslated.isNotBlank()) {
                _uiState.update { it.copy(connectionState = ConnectionState.AI_SPEAKING) }
                speechController.speak(finalTranslated, ttsLocaleTag) {
                    _uiState.update {
                        it.copy(
                            isSessionActive = false,
                            connectionState = ConnectionState.DISCONNECTED,
                        )
                    }
                }
            } else {
                _uiState.update {
                    it.copy(
                        isSessionActive = false,
                        connectionState = ConnectionState.DISCONNECTED,
                    )
                }
            }
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    isSessionActive = false,
                    connectionState = ConnectionState.ERROR,
                    errorMessage = err.message ?: "Dịch ngoại tuyến chưa thành công.",
                )
            }
        }
    }

    private fun updateTurn(turnId: String, transform: (TranscriptTurn) -> TranscriptTurn) {
        _uiState.update { state ->
            val list = state.turns.toMutableList()
            val idx = list.indexOfFirst { it.id == turnId }
            if (idx >= 0) {
                list[idx] = transform(list[idx])
            }
            state.copy(turns = list)
        }
    }

    private fun defaultOfflineLocale(direction: InterpretationDirection): String = when (direction) {
        InterpretationDirection.EN_TO_VI,
        InterpretationDirection.AUTO_EN_ID,
        -> "en-US"
        InterpretationDirection.ID_TO_VI -> "id-ID"
        else -> "vi-VN"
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
        _uiState.update {
            it.copy(
                showSettings = true,
                offlineModelReady = modelManager.isModelReady(),
            )
        }
        refreshMlKitModels()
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
        val wasOnlineActive = _uiState.value.isSessionActive &&
            _uiState.value.settings.engineMode == EngineMode.GEMINI_LIVE
        if (_uiState.value.settings.engineMode != next.engineMode) {
            stopSession()
        }
        _uiState.update { it.copy(settings = next, errorMessage = null) }
        if (wasOnlineActive && next.engineMode == EngineMode.GEMINI_LIVE) {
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
        speechController.release()
        mlKitTranslator.close()
        HyMtNative.unload()
    }
}
