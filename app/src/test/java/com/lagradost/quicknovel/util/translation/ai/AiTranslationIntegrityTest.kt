package com.lagradost.quicknovel.util.translation.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTranslationIntegrityTest {
    @Test
    fun emptyAndImageOnlyChapterDoesNotRequireTranslation() {
        assertFalse(AiTranslationIntegrity.hasTranslatableContent(emptyList()))
        assertFalse(AiTranslationIntegrity.hasTranslatableContent(listOf("", "   ", "\n")))
        assertTrue(AiTranslationIntegrity.hasTranslatableContent(listOf("", "text", "")))
    }

    @Test
    fun sourceFingerprintPreservesParagraphBoundaries() {
        assertNotEquals(
            AiTranslationIntegrity.sourceFingerprint(listOf("A\nB")),
            AiTranslationIntegrity.sourceFingerprint(listOf("A", "B"))
        )
    }

    @Test
    fun cachedTranslationMustPreserveCountAndBlankParagraphs() {
        assertTrue(AiTranslationIntegrity.isValidCachedTranslation(listOf("A", "", "B"), listOf("甲", "", "乙")))
        assertFalse(AiTranslationIntegrity.isValidCachedTranslation(listOf("A", "", "B"), listOf("甲", "错", "乙")))
        assertFalse(AiTranslationIntegrity.isValidCachedTranslation(listOf("A", "B"), listOf("甲")))
        assertFalse(AiTranslationIntegrity.isValidCachedTranslation(listOf("A"), listOf("  ")))
    }

    @Test
    fun splitterPreservesEveryCharacterAndSurrogatePair() {
        val source = ("alpha 😀 beta ").repeat(80) + "終"
        val chunks = AiTranslationIntegrity.splitParagraph(source, 31)
        assertEquals(source, chunks.joinToString(""))
        assertTrue(chunks.all { it.codePointCount(0, it.length) <= 31 })
        assertTrue(chunks.none { it.first().isLowSurrogate() || it.last().isHighSurrogate() })
    }

    @Test
    fun splitterHandlesTextWithoutSpaces() {
        val source = "漢字かなカナ".repeat(50)
        assertEquals(source, AiTranslationIntegrity.splitParagraph(source, 17).joinToString(""))
    }
}
