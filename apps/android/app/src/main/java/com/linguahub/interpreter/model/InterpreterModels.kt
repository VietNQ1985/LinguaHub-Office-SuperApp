package com.linguahub.interpreter.model

enum class EngineMode(val label: String, val shortLabel: String) {
    MLKIT_OFFLINE("Offline Siêu Nhanh (~0.2s · ML Kit)", "Offline Nhanh"),
    HYMT_OFFLINE("Offline AI HY-MT1.5 (1.25-bit · ARM NEON)", "Offline HY-MT"),
    GEMINI_LIVE("Gemini Live (Online · Audio trực tiếp)", "Online Live");

    val isOffline: Boolean
        get() = this != GEMINI_LIVE
}

enum class InterpretationDirection(val label: String, val shortLabel: String) {
    AUTO_VI_EN("Tự động Việt ↔ Anh", "Việt ↔ Anh"),
    VI_TO_EN("Tiếng Việt → Tiếng Anh", "Việt → Anh"),
    EN_TO_VI("Tiếng Anh → Tiếng Việt", "Anh → Việt"),
    AUTO_VI_ID("Tự động Việt ↔ Indo", "Việt ↔ Indo"),
    VI_TO_ID("Tiếng Việt → Tiếng Indo", "Việt → Indo"),
    ID_TO_VI("Tiếng Indo → Tiếng Việt", "Indo → Việt"),
    AUTO_EN_ID("Tự động Anh ↔ Indo", "Anh ↔ Indo"),
}

enum class LiveVoice(val apiName: String, val label: String) {
    AOEDE("Aoede", "Aoede (Nữ · Tự nhiên)"),
    PUCK("Puck", "Puck (Nam · Nhanh nhẹn)"),
    KORE("Kore", "Kore (Nữ · Rõ ràng)"),
    CHARON("Charon", "Charon (Nam · Trầm ấm)"),
    FENRIR("Fenrir", "Fenrir (Nam · Chuyên nghiệp)"),
}

enum class CaptureMode(val label: String) {
    HANDS_FREE("Rảnh tay (Tự nghe)"),
    PUSH_TO_TALK("Giữ để nói"),
}

data class InterpreterSettings(
    val engineMode: EngineMode = EngineMode.MLKIT_OFFLINE,
    val apiKey: String = "",
    val model: String = DEFAULT_LIVE_MODEL,
    val voice: LiveVoice = LiveVoice.AOEDE,
    val direction: InterpretationDirection = InterpretationDirection.AUTO_VI_EN,
    val captureMode: CaptureMode = CaptureMode.HANDS_FREE,
    val muteMicWhileAiSpeaks: Boolean = true,
    val businessErpGlossary: Boolean = true,
    val offlineAutoSpeak: Boolean = true,
) {
    companion object {
        const val DEFAULT_LIVE_MODEL = "gemini-2.5-flash-native-audio-preview-12-2025"
    }
}

enum class ConnectionState(val label: String) {
    DISCONNECTED("Chưa kết nối"),
    CONNECTING("Đang kết nối Gemini Live…"),
    LOADING_MODEL("Đang nạp HY-MT1.5 1.25-bit…"),
    READY("Đang nghe · Sẵn sàng phiên dịch"),
    TRANSLATING("Đang dịch ngoại tuyến…"),
    AI_SPEAKING("Đang phát bản dịch…"),
    ERROR("Lỗi kết nối"),
}

data class TranscriptTurn(
    val id: String,
    val spokenText: String = "",
    val translatedText: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
    val isComplete: Boolean = false,
    val latencyMs: Long? = null,
    val targetLocaleTag: String? = null,
    val engineTag: String? = null,
)
