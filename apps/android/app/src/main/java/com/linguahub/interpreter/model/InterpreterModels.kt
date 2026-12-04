package com.linguahub.interpreter.model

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
    val apiKey: String = "",
    val model: String = DEFAULT_LIVE_MODEL,
    val voice: LiveVoice = LiveVoice.AOEDE,
    val direction: InterpretationDirection = InterpretationDirection.AUTO_VI_EN,
    val captureMode: CaptureMode = CaptureMode.HANDS_FREE,
    val muteMicWhileAiSpeaks: Boolean = true,
    val businessErpGlossary: Boolean = true,
) {
    companion object {
        const val DEFAULT_LIVE_MODEL = "gemini-2.5-flash-native-audio-preview-12-2025"
    }
}

enum class ConnectionState(val label: String) {
    DISCONNECTED("Chưa kết nối"),
    CONNECTING("Đang kết nối Gemini Live…"),
    READY("Đang nghe · Sẵn sàng phiên dịch"),
    AI_SPEAKING("Đang phát bản dịch…"),
    ERROR("Lỗi kết nối"),
}

data class TranscriptTurn(
    val id: String,
    val spokenText: String = "",
    val translatedText: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
    val isComplete: Boolean = false,
)
