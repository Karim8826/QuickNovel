package com.lagradost.quicknovel.util.translation.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTranslationIntegrityTest {
    @Test
    fun chineseSourceParagraphsAreNotTreatedAsEmptyContent() {
        assertTrue(AiTranslationIntegrity.hasTranslatableContent(listOf("这是第一章的内容。")))
    }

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
    fun fullCacheRejectsUntranslatedChineseButAllowsShortProperNames() {
        assertFalse(
            AiTranslationIntegrity.isValidCachedTranslation(
                listOf("Chinese source"), listOf("English translation with 未翻译的句子"), "zh", "en"
            )
        )
        assertTrue(
            AiTranslationIntegrity.isValidCachedTranslation(
                listOf("Chinese source"), listOf("Li Wei and 小龙 entered the room."), "zh", "en"
            )
        )
        assertTrue(
            AiTranslationIntegrity.isValidCachedTranslation(
                listOf("Japanese source"), listOf("这是合法的中文翻译内容。"), "ja", "zh"
            )
        )
    }

    @Test
    fun partialCacheInvalidatesOnlyIncompleteSourceLanguageChunks() {
        val sanitized = AiTranslationIntegrity.sanitizePartialTranslationCache(
            sourceChunks = listOf("first source", "second source", "third source"),
            translatedChunks = listOf("First translated.", "Still untranslated 这段没有翻译", ""),
            sourceLanguage = "zh",
            targetLanguage = "en"
        )
        assertEquals(listOf("First translated.", null, null), sanitized)
    }

    @Test
    fun partialCacheRejectsMismatchedCheckpointShape() {
        assertEquals(
            null,
            AiTranslationIntegrity.sanitizePartialTranslationCache(
                listOf("source one", "source two"),
                listOf("translated"),
                "zh",
                "en"
            )
        )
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

    @Test
    fun untranslatedSourceDetectionHandlesChineseJapaneseKoreanAndAuto() {
        assertTrue(AiTranslationIntegrity.containsObviousUntranslatedSource("This is English 这是没有翻译的句子", "zh"))
        assertTrue(AiTranslationIntegrity.containsObviousUntranslatedSource("English これは翻訳されていない文章です", "ja"))
        assertTrue(AiTranslationIntegrity.containsObviousUntranslatedSource("English 번역되지 않은 문장입니다", "ko"))
        assertTrue(AiTranslationIntegrity.containsObviousUntranslatedSource("Mixed text 这是未翻译的内容", "auto"))
    }

    @Test
    fun untranslatedSourceDetectionRejectsShortCommonChineseFragmentsAndParticles() {
        assertTrue(AiTranslationIntegrity.containsObviousUntranslatedSource("English 但是", "zh"))
        assertTrue(AiTranslationIntegrity.containsObviousUntranslatedSource("English 的", "zh"))
        assertTrue(AiTranslationIntegrity.containsObviousUntranslatedSource("English 未翻译", "zh"))
        assertTrue(AiTranslationIntegrity.containsObviousUntranslatedSource("English 你好", "zh"))
    }

    @Test
    fun untranslatedSourceDetectionAllowsShortNamesAndIgnoresOtherLanguages() {
        assertFalse(AiTranslationIntegrity.containsObviousUntranslatedSource("Li Wei and 小龙", "zh"))
        assertFalse(AiTranslationIntegrity.containsObviousUntranslatedSource("This is English text", "auto"))
        assertFalse(AiTranslationIntegrity.containsObviousUntranslatedSource("これは日本語です", "zh"))
    }

    @Test
    fun untranslatedSourceDetectionDoesNotRejectValidChineseJapaneseTargetScripts() {
        assertFalse(
            AiTranslationIntegrity.containsObviousUntranslatedSource(
                "これは日本語の翻訳文です。漢字も含まれています。",
                "zh",
                "ja"
            )
        )
        assertFalse(
            AiTranslationIntegrity.containsObviousUntranslatedSource(
                "这是合法的中文翻译内容。",
                "ja",
                "zh"
            )
        )
        assertFalse(
            AiTranslationIntegrity.containsObviousUntranslatedSource(
                "日本語の文がここにあります",
                "auto",
                "ja"
            )
        )
    }

    @Test
    fun untranslatedSourceDetectionStillFindsDistinctiveJapaneseKanaInChineseTarget() {
        assertTrue(
            AiTranslationIntegrity.containsObviousUntranslatedSource(
                "English text with untranslated Japanese これはまだ翻訳されていません",
                "ja",
                "zh"
            )
        )
    }
}
