package com.linguahub.interpreter.live

import com.linguahub.interpreter.model.InterpretationDirection
import com.linguahub.interpreter.model.InterpreterSettings
import org.json.JSONArray
import org.json.JSONObject

sealed class LiveServerEvent {
    data object SetupComplete : LiveServerEvent()
    data class AudioChunk(val base64Pcm24k: String) : LiveServerEvent()
    data class InputTranscript(val text: String) : LiveServerEvent()
    data class OutputTranscript(val text: String) : LiveServerEvent()
    data object TurnComplete : LiveServerEvent()
    data object Interrupted : LiveServerEvent()
    data class Error(val message: String) : LiveServerEvent()
    data object Ignored : LiveServerEvent()
}

object GeminiLiveProtocol {
    const val WS_BASE_URL =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    const val MODELS_API_URL =
        "https://generativelanguage.googleapis.com/v1beta/models?pageSize=100"

    fun buildWebSocketUrl(apiKey: String): String =
        "$WS_BASE_URL?key=${apiKey.trim()}"

    fun parseLiveModelsResponse(rawJson: String): List<String> {
        val root = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return emptyList()
        }
        val models = root.optJSONArray("models") ?: return emptyList()
        val liveModels = mutableListOf<String>()
        for (i in 0 until models.length()) {
            val item = models.optJSONObject(i) ?: continue
            val methods = item.optJSONArray("supportedGenerationMethods") ?: continue
            var supportsBidi = false
            for (j in 0 until methods.length()) {
                if (methods.optString(j).equals("bidiGenerateContent", ignoreCase = true)) {
                    supportsBidi = true
                    break
                }
            }
            if (!supportsBidi) continue
            val name = item.optString("name").removePrefix("models/").trim()
            if (name.isNotEmpty()) {
                liveModels.add(name)
            }
        }
        return liveModels.sortedWith(
            compareByDescending<String> { it.contains("native-audio", ignoreCase = true) }
                .thenByDescending { it.contains("2.5-flash", ignoreCase = true) }
                .thenBy { it },
        )
    }

    fun normalizeModelName(model: String): String {
        val trimmed = model.trim().ifEmpty { InterpreterSettings.DEFAULT_LIVE_MODEL }
        return if (trimmed.startsWith("models/")) trimmed else "models/$trimmed"
    }

    fun buildSystemInstruction(
        direction: InterpretationDirection,
        businessErpGlossary: Boolean,
    ): String {
        val directionRule = when (direction) {
            InterpretationDirection.AUTO_VI_EN ->
                "You are a simultaneous bidirectional voice interpreter between Vietnamese and English. " +
                    "When you hear Vietnamese, immediately speak ONLY the natural, accurate English translation. " +
                    "When you hear English, immediately speak ONLY the natural, accurate Vietnamese translation."

            InterpretationDirection.VI_TO_EN ->
                "You are a simultaneous voice interpreter from Vietnamese to English. " +
                    "Immediately speak ONLY the natural, accurate English translation of what the user says in Vietnamese."

            InterpretationDirection.EN_TO_VI ->
                "You are a simultaneous voice interpreter from English to Vietnamese. " +
                    "Immediately speak ONLY the natural, accurate Vietnamese translation of what the user says in English."

            InterpretationDirection.AUTO_VI_ID ->
                "You are a simultaneous bidirectional voice interpreter between Vietnamese and Indonesian (Bahasa Indonesia). " +
                    "When you hear Vietnamese, immediately speak ONLY the natural, accurate Indonesian translation. " +
                    "When you hear Indonesian, immediately speak ONLY the natural, accurate Vietnamese translation."

            InterpretationDirection.VI_TO_ID ->
                "You are a simultaneous voice interpreter from Vietnamese to Indonesian (Bahasa Indonesia). " +
                    "Immediately speak ONLY the natural, accurate Indonesian translation of what the user says in Vietnamese."

            InterpretationDirection.ID_TO_VI ->
                "You are a simultaneous voice interpreter from Indonesian (Bahasa Indonesia) to Vietnamese. " +
                    "Immediately speak ONLY the natural, accurate Vietnamese translation of what the user says in Indonesian."

            InterpretationDirection.AUTO_EN_ID ->
                "You are a simultaneous bidirectional voice interpreter between English and Indonesian (Bahasa Indonesia). " +
                    "When you hear English, immediately speak ONLY the natural, accurate Indonesian translation. " +
                    "When you hear Indonesian, immediately speak ONLY the natural, accurate English translation."
        }

        val strictRules =
            " CRITICAL RULES: Never answer questions, never have a conversation, never add greetings, " +
                "labels, or commentary. Output ONLY the spoken translation, preserving tone, names, numbers, dates, and intent."

        val glossaryHint = if (businessErpGlossary) {
            " Preserve standard office, lab, logistics, and ERP terminology accurately (e.g., PO, invoice, sample ID, COA, TAT, UOM, lead time, quotation)."
        } else {
            ""
        }
        return directionRule + strictRules + glossaryHint
    }

    fun buildSetupMessage(settings: InterpreterSettings): String {
        val systemText = buildSystemInstruction(settings.direction, settings.businessErpGlossary)
        val setup = JSONObject()
            .put("model", normalizeModelName(settings.model))
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", settings.voice.apiName),
                            ),
                        ),
                    ),
            )
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemText)),
                ),
            )
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())

        return JSONObject().put("setup", setup).toString()
    }

    fun buildAudioChunkMessage(base64Pcm16k: String): String {
        val mediaChunk = JSONObject()
            .put("mimeType", "audio/pcm;rate=16000")
            .put("data", base64Pcm16k)
        val realtimeInput = JSONObject()
            .put("mediaChunks", JSONArray().put(mediaChunk))
        return JSONObject().put("realtimeInput", realtimeInput).toString()
    }

    fun buildAudioStreamEndMessage(): String {
        return JSONObject()
            .put("realtimeInput", JSONObject().put("audioStreamEnd", true))
            .toString()
    }

    fun parseServerEvents(rawJson: String): List<LiveServerEvent> {
        val root = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return listOf(LiveServerEvent.Ignored)
        }

        val events = mutableListOf<LiveServerEvent>()

        if (root.has("error")) {
            val errObj = root.optJSONObject("error")
            val msg = errObj?.optString("message").orEmpty()
                .ifBlank { root.optString("error", "Gemini Live trả về lỗi.") }
            events.add(LiveServerEvent.Error(msg))
            return events
        }

        if (root.has("setupComplete")) {
            events.add(LiveServerEvent.SetupComplete)
        }

        val serverContent = root.optJSONObject("serverContent") ?: return events

        if (serverContent.optBoolean("interrupted", false)) {
            events.add(LiveServerEvent.Interrupted)
        }

        serverContent.optJSONObject("inputTranscription")
            ?.optString("text")
            ?.takeIf { it.isNotEmpty() }
            ?.let { events.add(LiveServerEvent.InputTranscript(it)) }

        serverContent.optJSONObject("outputTranscription")
            ?.optString("text")
            ?.takeIf { it.isNotEmpty() }
            ?.let { events.add(LiveServerEvent.OutputTranscript(it)) }

        val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inlineData = part.optJSONObject("inlineData") ?: continue
                val mime = inlineData.optString("mimeType", "")
                val data = inlineData.optString("data", "")
                if (mime.startsWith("audio/pcm") && data.isNotEmpty()) {
                    events.add(LiveServerEvent.AudioChunk(data))
                }
            }
        }

        if (serverContent.optBoolean("turnComplete", false)) {
            events.add(LiveServerEvent.TurnComplete)
        }

        return if (events.isEmpty()) listOf(LiveServerEvent.Ignored) else events
    }
}
