package com.linguahub.interpreter.live

import com.linguahub.interpreter.model.InterpretationDirection
import com.linguahub.interpreter.model.InterpreterSettings
import com.linguahub.interpreter.model.LiveVoice
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLiveProtocolTest {

    @Test
    fun buildsValidSetupPayloadWithAudioAndTranscriptions() {
        val settings = InterpreterSettings(
            apiKey = "test-key",
            model = "gemini-2.5-flash-native-audio-preview-12-2025",
            voice = LiveVoice.PUCK,
            direction = InterpretationDirection.AUTO_VI_EN,
            businessErpGlossary = true,
        )
        val raw = GeminiLiveProtocol.buildSetupMessage(settings)
        val root = JSONObject(raw)
        val setup = root.getJSONObject("setup")

        assertEquals(
            "models/gemini-2.5-flash-native-audio-preview-12-2025",
            setup.getString("model"),
        )
        val genConfig = setup.getJSONObject("generationConfig")
        assertEquals("AUDIO", genConfig.getJSONArray("responseModalities").getString(0))
        assertEquals(
            "Puck",
            genConfig.getJSONObject("speechConfig")
                .getJSONObject("voiceConfig")
                .getJSONObject("prebuiltVoiceConfig")
                .getString("voiceName"),
        )
        assertTrue(setup.has("inputAudioTranscription"))
        assertTrue(setup.has("outputAudioTranscription"))
        val instruction = setup.getJSONObject("systemInstruction")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertTrue(instruction.contains("Vietnamese"))
        assertTrue(instruction.contains("English"))
        assertTrue(instruction.contains("ERP"))
    }

    @Test
    fun buildsPcm16kChunkAndStreamEndMessages() {
        val chunkJson = JSONObject(GeminiLiveProtocol.buildAudioChunkMessage("AAAA"))
        val media = chunkJson.getJSONObject("realtimeInput")
            .getJSONArray("mediaChunks")
            .getJSONObject(0)
        assertEquals("audio/pcm;rate=16000", media.getString("mimeType"))
        assertEquals("AAAA", media.getString("data"))

        val endJson = JSONObject(GeminiLiveProtocol.buildAudioStreamEndMessage())
        assertTrue(endJson.getJSONObject("realtimeInput").getBoolean("audioStreamEnd"))
    }

    @Test
    fun parsesSetupCompleteAudioTranscriptsAndInterruption() {
        assertEquals(
            listOf(LiveServerEvent.SetupComplete),
            GeminiLiveProtocol.parseServerEvents("""{"setupComplete":{}}"""),
        )

        val payload = """
            {
              "serverContent": {
                "inputTranscription": {"text": "Xin chào"},
                "outputTranscription": {"text": "Hello"},
                "modelTurn": {
                  "parts": [
                    {"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": "BBBB"}}
                  ]
                },
                "turnComplete": true
              }
            }
        """.trimIndent()
        val events = GeminiLiveProtocol.parseServerEvents(payload)
        assertEquals(4, events.size)
        assertEquals(LiveServerEvent.InputTranscript("Xin chào"), events[0])
        assertEquals(LiveServerEvent.OutputTranscript("Hello"), events[1])
        assertEquals(LiveServerEvent.AudioChunk("BBBB"), events[2])
        assertEquals(LiveServerEvent.TurnComplete, events[3])

        val interrupted = GeminiLiveProtocol.parseServerEvents("""{"serverContent":{"interrupted":true}}""")
        assertEquals(listOf(LiveServerEvent.Interrupted), interrupted)
    }

    @Test
    fun parsesErrorEventGracefully() {
        val events = GeminiLiveProtocol.parseServerEvents("""{"error":{"message":"Quota exceeded"}}""")
        assertEquals(listOf(LiveServerEvent.Error("Quota exceeded")), events)
    }

    @Test
    fun buildsIndonesianDirectionInstructions() {
        val viId = GeminiLiveProtocol.buildSystemInstruction(
            direction = InterpretationDirection.AUTO_VI_ID,
            businessErpGlossary = false,
        )
        assertTrue(viId.contains("Vietnamese"))
        assertTrue(viId.contains("Indonesian"))

        val enId = GeminiLiveProtocol.buildSystemInstruction(
            direction = InterpretationDirection.AUTO_EN_ID,
            businessErpGlossary = true,
        )
        assertTrue(enId.contains("English"))
        assertTrue(enId.contains("Bahasa Indonesia"))
        assertTrue(enId.contains("ERP"))
    }

    @Test
    fun parsesAndPrioritizesBidiLiveModels() {
        val raw = """
            {
              "models": [
                {
                  "name": "models/gemini-2.5-pro",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.0-flash-live-001",
                  "supportedGenerationMethods": ["bidiGenerateContent"]
                },
                {
                  "name": "models/gemini-2.5-flash-native-audio-preview-12-2025",
                  "supportedGenerationMethods": ["generateContent", "bidiGenerateContent"]
                }
              ]
            }
        """.trimIndent()
        val parsed = GeminiLiveProtocol.parseLiveModelsResponse(raw)
        assertEquals(
            listOf(
                "gemini-2.5-flash-native-audio-preview-12-2025",
                "gemini-2.0-flash-live-001",
            ),
            parsed,
        )
    }
}
