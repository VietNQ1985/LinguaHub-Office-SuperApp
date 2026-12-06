package com.linguahub.interpreter.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.linguahub.interpreter.model.CaptureMode
import com.linguahub.interpreter.model.EngineMode
import com.linguahub.interpreter.model.InterpretationDirection
import com.linguahub.interpreter.model.InterpreterSettings
import com.linguahub.interpreter.model.LiveVoice

class SecurePrefs(context: Context) {
    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "linguahub_interpreter_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Exception) {
        context.getSharedPreferences("linguahub_interpreter_prefs", Context.MODE_PRIVATE)
    }

    fun load(): InterpreterSettings {
        val engineName = prefs.getString(KEY_ENGINE_MODE, EngineMode.MLKIT_OFFLINE.name)
        val voiceName = prefs.getString(KEY_VOICE, LiveVoice.AOEDE.name)
        val dirName = prefs.getString(KEY_DIRECTION, InterpretationDirection.AUTO_VI_EN.name)
        val capName = prefs.getString(KEY_CAPTURE_MODE, CaptureMode.HANDS_FREE.name)
        return InterpreterSettings(
            engineMode = EngineMode.entries.firstOrNull { it.name == engineName }
                ?: EngineMode.MLKIT_OFFLINE,
            apiKey = prefs.getString(KEY_API_KEY, "").orEmpty(),
            model = prefs.getString(KEY_MODEL, InterpreterSettings.DEFAULT_LIVE_MODEL)
                .orEmpty()
                .ifBlank { InterpreterSettings.DEFAULT_LIVE_MODEL },
            voice = LiveVoice.entries.firstOrNull { it.name == voiceName } ?: LiveVoice.AOEDE,
            direction = InterpretationDirection.entries.firstOrNull { it.name == dirName }
                ?: InterpretationDirection.AUTO_VI_EN,
            captureMode = CaptureMode.entries.firstOrNull { it.name == capName }
                ?: CaptureMode.HANDS_FREE,
            muteMicWhileAiSpeaks = prefs.getBoolean(KEY_MUTE_WHILE_AI, true),
            businessErpGlossary = prefs.getBoolean(KEY_ERP_GLOSSARY, true),
            offlineAutoSpeak = prefs.getBoolean(KEY_OFFLINE_AUTO_SPEAK, true),
        )
    }

    fun save(settings: InterpreterSettings) {
        prefs.edit()
            .putString(KEY_ENGINE_MODE, settings.engineMode.name)
            .putString(KEY_API_KEY, settings.apiKey.trim())
            .putString(KEY_MODEL, settings.model.trim().ifBlank { InterpreterSettings.DEFAULT_LIVE_MODEL })
            .putString(KEY_VOICE, settings.voice.name)
            .putString(KEY_DIRECTION, settings.direction.name)
            .putString(KEY_CAPTURE_MODE, settings.captureMode.name)
            .putBoolean(KEY_MUTE_WHILE_AI, settings.muteMicWhileAiSpeaks)
            .putBoolean(KEY_ERP_GLOSSARY, settings.businessErpGlossary)
            .putBoolean(KEY_OFFLINE_AUTO_SPEAK, settings.offlineAutoSpeak)
            .apply()
    }

    companion object {
        private const val KEY_ENGINE_MODE = "engine_mode"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_MODEL = "gemini_live_model"
        private const val KEY_VOICE = "gemini_live_voice"
        private const val KEY_DIRECTION = "direction"
        private const val KEY_CAPTURE_MODE = "capture_mode"
        private const val KEY_MUTE_WHILE_AI = "mute_mic_while_ai_speaks"
        private const val KEY_ERP_GLOSSARY = "erp_glossary"
        private const val KEY_OFFLINE_AUTO_SPEAK = "offline_auto_speak"
    }
}
