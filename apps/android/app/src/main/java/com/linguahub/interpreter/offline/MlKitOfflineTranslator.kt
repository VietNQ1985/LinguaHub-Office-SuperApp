package com.linguahub.interpreter.offline

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MlKitOfflineTranslator {

    private val remoteModelManager = RemoteModelManager.getInstance()
    private val translators = mutableMapOf<Pair<String, String>, Translator>()
    private val lock = Any()

    suspend fun getDownloadedLanguages(): Set<String> {
        val models = remoteModelManager
            .getDownloadedModels(TranslateRemoteModel::class.java)
            .awaitTask()
        return models.map { it.language }.toSet()
    }

    suspend fun downloadCoreLanguages(
        onProgress: (String) -> Unit,
    ): Result<Set<String>> = runCatching {
        val conditions = DownloadConditions.Builder().build()
        val existing = getDownloadedLanguages()
        val targets = listOf(
            TranslateLanguage.ENGLISH to "Tiếng Anh",
            TranslateLanguage.VIETNAMESE to "Tiếng Việt",
            TranslateLanguage.INDONESIAN to "Tiếng Indo",
        )
        for ((code, label) in targets) {
            if (code in existing) continue
            onProgress("Đang tải gói $label…")
            val model = TranslateRemoteModel.Builder(code).build()
            remoteModelManager.download(model, conditions).awaitTask()
        }
        getDownloadedLanguages()
    }

    suspend fun deleteCoreLanguages(): Result<Unit> = runCatching {
        close()
        val targets = listOf(
            TranslateLanguage.VIETNAMESE,
            TranslateLanguage.INDONESIAN,
            TranslateLanguage.ENGLISH,
        )
        for (code in targets) {
            val model = TranslateRemoteModel.Builder(code).build()
            runCatching {
                remoteModelManager.deleteDownloadedModel(model).awaitTask()
            }
        }
    }

    suspend fun translate(pair: MlKitLanguagePair, sourceText: String): String {
        val clean = sourceText.trim()
        if (clean.isBlank()) return ""
        val src = toMlKitLanguage(pair.sourceCode)
        val dst = toMlKitLanguage(pair.targetCode)
        val translator = synchronized(lock) {
            translators.getOrPut(src to dst) {
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(src)
                    .setTargetLanguage(dst)
                    .build()
                Translation.getClient(options)
            }
        }
        return translator.translate(clean).awaitTask().trim()
    }

    fun close() {
        synchronized(lock) {
            translators.values.forEach { translator ->
                runCatching { translator.close() }
            }
            translators.clear()
        }
    }

    private fun toMlKitLanguage(code: String): String = when (code.lowercase()) {
        MlKitLanguageResolver.LANG_VI -> TranslateLanguage.VIETNAMESE
        MlKitLanguageResolver.LANG_EN -> TranslateLanguage.ENGLISH
        MlKitLanguageResolver.LANG_ID -> TranslateLanguage.INDONESIAN
        else -> TranslateLanguage.fromLanguageTag(code)
            ?: throw IllegalArgumentException("Ngôn ngữ ML Kit chưa được hỗ trợ: $code")
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) {
                cont.resume(result)
            }
        }
        addOnFailureListener { err ->
            if (cont.isActive) {
                cont.resumeWithException(err)
            }
        }
        addOnCanceledListener {
            if (cont.isActive) {
                cont.cancel()
            }
        }
    }
}
