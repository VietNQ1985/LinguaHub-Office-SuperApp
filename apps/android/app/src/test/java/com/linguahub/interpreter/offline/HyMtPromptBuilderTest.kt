package com.linguahub.interpreter.offline

import com.linguahub.interpreter.model.InterpretationDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyMtPromptBuilderTest {

    @Test
    fun detectsVietnameseDiacriticsAccurately() {
        assertTrue(HyMtPromptBuilder.looksVietnamese("Anh kiểm tra giúp em đơn hàng này nhé."))
        assertTrue(HyMtPromptBuilder.looksVietnamese("Đơn vị tính chưa khớp."))
        assertFalse(HyMtPromptBuilder.looksVietnamese("Please confirm the purchase order."))
        assertFalse(HyMtPromptBuilder.looksVietnamese("Terima kasih banyak."))
    }

    @Test
    fun resolvesTargetLanguagesForAllDirections() {
        assertEquals("English" to "en-US", HyMtPromptBuilder.resolveTargetLanguage(InterpretationDirection.AUTO_VI_EN, "Xin chào", null))
        assertEquals("Vietnamese" to "vi-VN", HyMtPromptBuilder.resolveTargetLanguage(InterpretationDirection.AUTO_VI_EN, "Hello", null))
        assertEquals("English" to "en-US", HyMtPromptBuilder.resolveTargetLanguage(InterpretationDirection.VI_TO_EN, "hello", "vi-VN"))
        assertEquals("Vietnamese" to "vi-VN", HyMtPromptBuilder.resolveTargetLanguage(InterpretationDirection.EN_TO_VI, "test", "en-US"))
        assertEquals("Indonesian" to "id-ID", HyMtPromptBuilder.resolveTargetLanguage(InterpretationDirection.AUTO_VI_ID, "Cảm ơn", "vi-VN"))
        assertEquals("Vietnamese" to "vi-VN", HyMtPromptBuilder.resolveTargetLanguage(InterpretationDirection.ID_TO_VI, "Terima kasih", "id-ID"))
        assertEquals("English" to "en-US", HyMtPromptBuilder.resolveTargetLanguage(InterpretationDirection.AUTO_EN_ID, "Terima kasih banyak untuk hari ini", null))
        assertEquals("Indonesian" to "id-ID", HyMtPromptBuilder.resolveTargetLanguage(InterpretationDirection.AUTO_EN_ID, "Please check this shipment", "en-US"))
    }

    @Test
    fun buildsPromptWithSelectiveErpGlossaryAndStripsSpecialTokens() {
        val withGlossary = HyMtPromptBuilder.buildPrompt("Check PO and UOM", "Vietnamese", businessErpGlossary = true)
        assertTrue(withGlossary.contains("PO -> Đơn đặt hàng"))
        assertTrue(withGlossary.contains("UOM -> Đơn vị tính"))
        assertFalse(withGlossary.contains("COA ->"))
        assertFalse(withGlossary.contains("BOM ->"))
        assertTrue(withGlossary.contains("Translate the following segment into Vietnamese"))

        val casualEnglish = HyMtPromptBuilder.buildPrompt("Hello, this is important from today.", "Vietnamese", businessErpGlossary = true)
        assertFalse(casualEnglish.contains("Reference glossary:"))

        val casualVietnamese = HyMtPromptBuilder.buildPrompt("Hôm nay thời tiết rất đẹp.", "English", businessErpGlossary = true)
        assertFalse(casualVietnamese.contains("Reference glossary:"))

        val plain = HyMtPromptBuilder.buildPrompt("Check PO and UOM", "Vietnamese", businessErpGlossary = false)
        assertFalse(plain.contains("Reference glossary:"))

        val cleaned = HyMtPromptBuilder.stripSpecialTokens("<｜hy_Assistant｜>Xin chào!<｜hy_place▁holder▁no▁2｜>")
        assertEquals("Xin chào!", cleaned)
    }
}
