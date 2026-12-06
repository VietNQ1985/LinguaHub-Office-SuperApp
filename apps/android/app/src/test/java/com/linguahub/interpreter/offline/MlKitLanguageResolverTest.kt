package com.linguahub.interpreter.offline

import com.linguahub.interpreter.model.InterpretationDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class MlKitLanguageResolverTest {

    @Test
    fun resolvesLanguagePairsForAllDirections() {
        assertEquals(
            MlKitLanguagePair("vi", "en", "en-US"),
            MlKitLanguageResolver.resolveLanguagePair(InterpretationDirection.AUTO_VI_EN, "Xin chào", null),
        )
        assertEquals(
            MlKitLanguagePair("en", "vi", "vi-VN"),
            MlKitLanguageResolver.resolveLanguagePair(InterpretationDirection.AUTO_VI_EN, "Hello", null),
        )
        assertEquals(
            MlKitLanguagePair("vi", "en", "en-US"),
            MlKitLanguageResolver.resolveLanguagePair(InterpretationDirection.VI_TO_EN, "hello", "vi-VN"),
        )
        assertEquals(
            MlKitLanguagePair("en", "vi", "vi-VN"),
            MlKitLanguageResolver.resolveLanguagePair(InterpretationDirection.EN_TO_VI, "test", "en-US"),
        )
        assertEquals(
            MlKitLanguagePair("vi", "id", "id-ID"),
            MlKitLanguageResolver.resolveLanguagePair(InterpretationDirection.AUTO_VI_ID, "Cảm ơn", "vi-VN"),
        )
        assertEquals(
            MlKitLanguagePair("vi", "id", "id-ID"),
            MlKitLanguageResolver.resolveLanguagePair(InterpretationDirection.VI_TO_ID, "Xin chào", null),
        )
        assertEquals(
            MlKitLanguagePair("id", "vi", "vi-VN"),
            MlKitLanguageResolver.resolveLanguagePair(InterpretationDirection.ID_TO_VI, "Terima kasih", "id-ID"),
        )
        assertEquals(
            MlKitLanguagePair("id", "en", "en-US"),
            MlKitLanguageResolver.resolveLanguagePair(
                InterpretationDirection.AUTO_EN_ID,
                "Terima kasih banyak untuk hari ini",
                null,
            ),
        )
        assertEquals(
            MlKitLanguagePair("en", "id", "id-ID"),
            MlKitLanguageResolver.resolveLanguagePair(
                InterpretationDirection.AUTO_EN_ID,
                "Please check this shipment",
                "en-US",
            ),
        )
    }

    @Test
    fun returnsRequiredLanguagesPerDirection() {
        assertEquals(
            setOf("vi", "en"),
            MlKitLanguageResolver.requiredLanguages(InterpretationDirection.AUTO_VI_EN),
        )
        assertEquals(
            setOf("vi", "id", "en"),
            MlKitLanguageResolver.requiredLanguages(InterpretationDirection.AUTO_VI_ID),
        )
        assertEquals(
            setOf("en", "id"),
            MlKitLanguageResolver.requiredLanguages(InterpretationDirection.AUTO_EN_ID),
        )
    }
}
