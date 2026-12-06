package com.linguahub.interpreter.offline

import com.linguahub.interpreter.model.InterpretationDirection

object HyMtPromptBuilder {

    private val INDONESIAN_COMMON_WORDS = setOf(
        "saya", "anda", "kamu", "tidak", "bisa", "akan", "sudah", "belum", "dengan",
        "untuk", "dari", "yang", "ini", "itu", "terima", "kasih", "tolong", "maaf",
        "selamat", "pagi", "siang", "sore", "malam", "apa", "kabar", "dimana", "kapan",
        "bagaimana", "silakan", "mohon", "harga", "pesanan", "kirim", "hari", "besok",
    )

    private val HYMT_MARKERS = listOf(
        "<｜hy_begin▁of▁sentence｜>",
        "<｜hy_User｜>",
        "<｜hy_Assistant｜>",
        "<｜hy_place▁holder▁no▁2｜>",
        "<｜hy_place▁holder▁no▁3｜>",
        "<｜hy_place▁holder▁no▁8｜>",
        "<|endoftext|>",
    )

    private const val ERP_GLOSSARY =
        "PO -> Đơn đặt hàng\n" +
            "PR -> Yêu cầu mua hàng\n" +
            "UOM -> Đơn vị tính\n" +
            "COA -> Chứng nhận phân tích\n" +
            "Sample ID -> Mã mẫu\n" +
            "TAT -> Thời gian hoàn thành\n" +
            "QC -> Kiểm soát chất lượng\n" +
            "BOM -> Định mức nguyên vật liệu"

    fun looksVietnamese(text: String): Boolean {
        for (ch in text) {
            if (ch == 'ă' || ch == 'Ă' ||
                ch == 'â' || ch == 'Â' ||
                ch == 'đ' || ch == 'Đ' ||
                ch == 'ê' || ch == 'Ê' ||
                ch == 'ô' || ch == 'Ô' ||
                ch == 'ơ' || ch == 'Ơ' ||
                ch == 'ư' || ch == 'Ư' ||
                ch in '\u1EA0'..'\u1EF9' ||
                ch in "àáãèéìíòóõùúýÀÁÃÈÉÌÍÒÓÕÙÚÝ"
            ) {
                return true
            }
        }
        return false
    }

    fun looksIndonesian(text: String): Boolean {
        val tokens = text.lowercase()
            .split(Regex("[^a-z]+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        val hits = tokens.count { it in INDONESIAN_COMMON_WORDS }
        return hits >= 1 && (hits * 3 >= tokens.size || hits >= 2)
    }

    /**
     * Resolves `(targetLanguageName, ttsLocaleTag)` for HY-MT1.5 translation.
     */
    fun resolveTargetLanguage(
        direction: InterpretationDirection,
        sourceText: String,
        spokenLocaleTag: String? = null,
    ): Pair<String, String> = when (direction) {
        InterpretationDirection.VI_TO_EN -> "English" to "en-US"
        InterpretationDirection.EN_TO_VI -> "Vietnamese" to "vi-VN"
        InterpretationDirection.VI_TO_ID -> "Indonesian" to "id-ID"
        InterpretationDirection.ID_TO_VI -> "Vietnamese" to "vi-VN"
        InterpretationDirection.AUTO_VI_EN -> {
            when {
                spokenLocaleTag?.startsWith("vi", ignoreCase = true) == true -> "English" to "en-US"
                spokenLocaleTag?.startsWith("en", ignoreCase = true) == true -> "Vietnamese" to "vi-VN"
                looksVietnamese(sourceText) -> "English" to "en-US"
                else -> "Vietnamese" to "vi-VN"
            }
        }
        InterpretationDirection.AUTO_VI_ID -> {
            when {
                spokenLocaleTag?.startsWith("vi", ignoreCase = true) == true -> "Indonesian" to "id-ID"
                spokenLocaleTag?.startsWith("id", ignoreCase = true) == true -> "Vietnamese" to "vi-VN"
                looksVietnamese(sourceText) -> "Indonesian" to "id-ID"
                else -> "Vietnamese" to "vi-VN"
            }
        }
        InterpretationDirection.AUTO_EN_ID -> {
            when {
                spokenLocaleTag?.startsWith("id", ignoreCase = true) == true -> "English" to "en-US"
                spokenLocaleTag?.startsWith("en", ignoreCase = true) == true -> "Indonesian" to "id-ID"
                looksIndonesian(sourceText) -> "English" to "en-US"
                else -> "Indonesian" to "id-ID"
            }
        }
    }

    fun buildPrompt(
        sourceText: String,
        targetLanguage: String,
        businessErpGlossary: Boolean,
    ): String {
        val clean = sourceText.trim()
        val glossaryPart = if (businessErpGlossary) {
            "Reference glossary:\n$ERP_GLOSSARY\n\n"
        } else {
            ""
        }
        return "${glossaryPart}Translate the following segment into $targetLanguage, without additional explanation.\n$clean"
    }

    fun stripSpecialTokens(raw: String): String {
        var out = raw
        for (marker in HYMT_MARKERS) {
            if (out.contains(marker)) {
                out = out.replace(marker, "")
            }
        }
        return out.trim()
    }
}
