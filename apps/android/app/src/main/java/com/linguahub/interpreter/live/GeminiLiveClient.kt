package com.linguahub.interpreter.live

import android.util.Base64
import com.linguahub.interpreter.model.InterpreterSettings
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

class GeminiLiveClient(
    private val onEvent: (LiveServerEvent) -> Unit,
    private val onClosed: (String?) -> Unit,
) {
    private val httpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var setupComplete = false

    fun connect(settings: InterpreterSettings) {
        disconnect()
        val key = settings.apiKey.trim()
        if (key.isBlank()) {
            onEvent(LiveServerEvent.Error("Chưa nhập khóa API Gemini trong Cài đặt."))
            return
        }
        val request = Request.Builder()
            .url(GeminiLiveProtocol.buildWebSocketUrl(key))
            .header("x-goog-api-key", key)
            .build()

        webSocket = httpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(ws: WebSocket, response: Response) {
                    val setupJson = GeminiLiveProtocol.buildSetupMessage(settings)
                    ws.send(setupJson)
                }

                override fun onMessage(ws: WebSocket, text: String) {
                    handlePayload(text)
                }

                override fun onMessage(ws: WebSocket, bytes: ByteString) {
                    handlePayload(bytes.utf8())
                }

                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                    setupComplete = false
                    val code = response?.code
                    val detail = when (code) {
                        401, 403 -> "Khóa API Gemini không hợp lệ hoặc chưa bật quyền ($code)."
                        404 -> "Model Gemini Live không khả dụng (404). Kiểm tra tên model trong Cài đặt."
                        429 -> "Đã chạm hạn mức Gemini API (429). Anh thử lại sau ít phút."
                        else -> t.message ?: "Mất kết nối tới Gemini Live."
                    }
                    onEvent(LiveServerEvent.Error(detail))
                    onClosed(detail)
                }

                override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                    ws.close(1000, null)
                }

                override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                    setupComplete = false
                    onClosed(reason.takeIf { code != 1000 && it.isNotBlank() })
                }
            },
        )
    }

    private fun handlePayload(payload: String) {
        val events = GeminiLiveProtocol.parseServerEvents(payload)
        for (event in events) {
            if (event is LiveServerEvent.SetupComplete) {
                setupComplete = true
            }
            onEvent(event)
        }
    }

    fun sendPcm16k(pcmBytes: ByteArray) {
        val ws = webSocket ?: return
        if (!setupComplete || pcmBytes.isEmpty()) return
        val base64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
        ws.send(GeminiLiveProtocol.buildAudioChunkMessage(base64))
    }

    fun sendAudioStreamEnd() {
        val ws = webSocket ?: return
        if (!setupComplete) return
        ws.send(GeminiLiveProtocol.buildAudioStreamEndMessage())
    }

    fun disconnect() {
        setupComplete = false
        val current = webSocket
        webSocket = null
        current?.close(1000, "User stopped")
    }

    fun fetchLiveModels(apiKey: String): Result<List<String>> {
        val key = apiKey.trim()
        if (key.isBlank()) {
            return Result.failure(IllegalArgumentException("Chưa nhập khóa API Gemini."))
        }
        val request = Request.Builder()
            .url(GeminiLiveProtocol.MODELS_API_URL)
            .header("x-goog-api-key", key)
            .get()
            .build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val code = response.code
                    val msg = when (code) {
                        400, 401, 403 -> "Khóa API không hợp lệ hoặc chưa có quyền ($code)."
                        429 -> "Đã chạm hạn mức API (429)."
                        else -> "Không tải được danh sách model (HTTP $code)."
                    }
                    return Result.failure(IllegalStateException(msg))
                }
                val models = GeminiLiveProtocol.parseLiveModelsResponse(body)
                if (models.isEmpty()) {
                    Result.failure(IllegalStateException("Không tìm thấy model hỗ trợ Gemini Live cho key này."))
                } else {
                    Result.success(models)
                }
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "Lỗi mạng khi tải danh sách model."))
        }
    }
}
