package com.linguahub.interpreter.offline

import com.linguahub.interpreter.model.InterpretationDirection

data class MlKitLanguagePair(
    val sourceCode: String,
    val targetCode: String,
    val targetTtsLocaleTag: String,
)

object MlKitLanguageResolver {
    const val LANG_VI = "vi"
    const val LANG_EN = "en"
    const val LANG_ID = "id"

    val ALL_CORE_LANGUAGES: Set<String> = setOf(LANG_VI, LANG_EN, LANG_ID)

    /**
     * Language packs required on-device for the chosen direction.
     * Note: Google ML Kit pivots VI <-> ID through EN, so EN is included for VI/ID pairs.
     */
    fun requiredLanguages(direction: InterpretationDirection): Set<String> = when (direction) {
        InterpretationDirection.AUTO_VI_EN,
        InterpretationDirection.VI_TO_EN,
        InterpretationDirection.EN_TO_VI,
        -> setOf(LANG_VI, LANG_EN)

        InterpretationDirection.AUTO_VI_ID,
        InterpretationDirection.VI_TO_ID,
        InterpretationDirection.ID_TO_VI,
        -> setOf(LANG_VI, LANG_ID, LANG_EN)

        InterpretationDirection.AUTO_EN_ID,
        -> setOf(LANG_EN, LANG_ID)
    }

    fun resolveLanguagePair(
        direction: InterpretationDirection,
        sourceText: String,
        spokenLocaleTag: String? = null,
    ): MlKitLanguagePair = when (direction) {
        InterpretationDirection.VI_TO_EN -> MlKitLanguagePair(LANG_VI, LANG_EN, "en-US")
        InterpretationDirection.EN_TO_VI -> MlKitLanguagePair(LANG_EN, LANG_VI, "vi-VN")
        InterpretationDirection.VI_TO_ID -> MlKitLanguagePair(LANG_VI, LANG_ID, "id-ID")
        InterpretationDirection.ID_TO_VI -> MlKitLanguagePair(LANG_ID, LANG_VI, "vi-VN")
        InterpretationDirection.AUTO_VI_EN -> {
            val isVi = spokenLocaleTag?.startsWith("vi", ignoreCase = true) == true ||
                (spokenLocaleTag?.startsWith("en", ignoreCase = true) != true &&
                    HyMtPromptBuilder.looksVietnamese(sourceText))
            if (isVi) {
                MlKitLanguagePair(LANG_VI, LANG_EN, "en-US")
            } else {
                MlKitLanguagePair(LANG_EN, LANG_VI, "vi-VN")
            }
        }
        InterpretationDirection.AUTO_VI_ID -> {
            val isVi = spokenLocaleTag?.startsWith("vi", ignoreCase = true) == true ||
                (spokenLocaleTag?.startsWith("id", ignoreCase = true) != true &&
                    HyMtPromptBuilder.looksVietnamese(sourceText))
            if (isVi) {
                MlKitLanguagePair(LANG_VI, LANG_ID, "id-ID")
            } else {
                MlKitLanguagePair(LANG_ID, LANG_VI, "vi-VN")
            }
        }
        InterpretationDirection.AUTO_EN_ID -> {
            val isId = spokenLocaleTag?.startsWith("id", ignoreCase = true) == true ||
                (spokenLocaleTag?.startsWith("en", ignoreCase = true) != true &&
                    HyMtPromptBuilder.looksIndonesian(sourceText))
            if (isId) {
                MlKitLanguagePair(LANG_ID, LANG_EN, "en-US")
            } else {
                MlKitLanguagePair(LANG_EN, LANG_ID, "id-ID")
            }
        }
    }
}
