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

    private data class GlossaryEntry(
        val line: String,
        val acronymRegex: Regex? = null,
        val phrases: List<String> = emptyList(),
    )

    private val ERP_GLOSSARY_ENTRIES = listOf(
        GlossaryEntry(
            line = "PO -> Đơn đặt hàng",
            acronymRegex = Regex("""\bpo\b""", RegexOption.IGNORE_CASE),
            phrases = listOf("purchase order", "đơn đặt hàng"),
        ),
        GlossaryEntry(
            line = "PR -> Yêu cầu mua hàng",
            acronymRegex = Regex("""\bpr\b""", RegexOption.IGNORE_CASE),
            phrases = listOf("purchase requisition", "yêu cầu mua hàng"),
        ),
        GlossaryEntry(
            line = "UOM -> Đơn vị tính",
            acronymRegex = Regex("""\buom\b""", RegexOption.IGNORE_CASE),
            phrases = listOf("unit of measure", "đơn vị tính"),
        ),
        GlossaryEntry(
            line = "COA -> Chứng nhận phân tích",
            acronymRegex = Regex("""\bcoa\b""", RegexOption.IGNORE_CASE),
            phrases = listOf("certificate of analysis", "chứng nhận phân tích"),
        ),
        GlossaryEntry(
            line = "Sample ID -> Mã mẫu",
            phrases = listOf("sample id", "mã mẫu"),
        ),
        GlossaryEntry(
            line = "TAT -> Thời gian hoàn thành",
            acronymRegex = Regex("""\btat\b""", RegexOption.IGNORE_CASE),
            phrases = listOf("turnaround time", "thời gian hoàn thành"),
        ),
        GlossaryEntry(
            line = "QC -> Kiểm soát chất lượng",
            acronymRegex = Regex("""\bqc\b""", RegexOption.IGNORE_CASE),
            phrases = listOf("quality control", "kiểm soát chất lượng"),
        ),
        GlossaryEntry(
            line = "BOM -> Định mức nguyên vật liệu",
            acronymRegex = Regex("""\bbom\b""", RegexOption.IGNORE_CASE),
            phrases = listOf("bill of materials", "định mức nguyên vật liệu"),
        ),
    )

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
        val matchedGlossary = if (businessErpGlossary) {
            ERP_GLOSSARY_ENTRIES.filter { entry ->
                (entry.acronymRegex?.containsMatchIn(clean) == true) ||
                    entry.phrases.any { phrase -> clean.contains(phrase, ignoreCase = true) }
            }
        } else {
            emptyList()
        }
        val glossaryPart = if (matchedGlossary.isNotEmpty()) {
            "Reference glossary:\n${matchedGlossary.joinToString("\n") { it.line }}\n\n"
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
