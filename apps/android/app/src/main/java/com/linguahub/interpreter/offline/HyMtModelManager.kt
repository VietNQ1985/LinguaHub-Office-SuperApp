package com.linguahub.interpreter.offline

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class HyMtModelManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun modelFile(): File = File(File(context.filesDir, "hymt"), MODEL_FILENAME)

    fun isModelReady(): Boolean {
        val file = modelFile()
        return file.isFile && HyMtGgufNormalizer.hasGgufHeader(file)
    }

    fun ensureNormalized() {
        val file = modelFile()
        if (file.isFile && HyMtGgufNormalizer.hasGgufHeader(file)) {
            HyMtGgufNormalizer.normalize(file)
        }
    }

    fun downloadModel(onProgress: (Int) -> Unit): Result<File> = runCatching {
        val target = modelFile()
        if (target.isFile && HyMtGgufNormalizer.hasGgufHeader(target)) {
            HyMtGgufNormalizer.normalize(target)
            onProgress(100)
            return@runCatching target
        }

        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "$MODEL_FILENAME.part")
        if (temp.exists()) temp.delete()

        val request = Request.Builder().url(MODEL_URL).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Tải model thất bại (HTTP ${response.code}).")
            }
            val body = response.body ?: error("Không nhận được dữ liệu model.")
            val total = body.contentLength().takeIf { it > 0L } ?: EXPECTED_BYTES
            var downloaded = 0L
            var lastPercent = -1

            body.byteStream().use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 99)
                        if (pct != lastPercent) {
                            lastPercent = pct
                            onProgress(pct)
                        }
                    }
                    output.flush()
                }
            }
        }

        if (!HyMtGgufNormalizer.hasGgufHeader(temp)) {
            temp.delete()
            error("File tải về không phải định dạng GGUF hợp lệ.")
        }

        HyMtGgufNormalizer.normalize(temp)
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.delete()
            error("Không thể lưu file model vào bộ nhớ ứng dụng.")
        }
        onProgress(100)
        target
    }

    fun deleteModel(): Boolean {
        val target = modelFile()
        val part = File(target.parentFile, "$MODEL_FILENAME.part")
        if (part.exists()) part.delete()
        return !target.exists() || target.delete()
    }

    companion object {
        const val MODEL_FILENAME = "Hy-MT1.5-1.8B-1.25bit.gguf"
        const val MODEL_URL =
            "https://huggingface.co/AngelSlim/Hy-MT1.5-1.8B-1.25bit-GGUF/resolve/main/Hy-MT1.5-1.8B-1.25bit.gguf"
        const val MODEL_MEGABYTES = 441
        private const val EXPECTED_BYTES = 461_860_704L
    }
}
