package com.lagradost.quicknovel.downloader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiEpubCheckpointValidatorTest {
    @Test
    fun acceptsCompleteChapterCheckpoint() {
        assertTrue(AiEpubCheckpointValidator.isValid("Chapter 1\n<p>Translated text</p>"))
    }

    @Test
    fun rejectsMissingTitleSeparator() {
        assertFalse(AiEpubCheckpointValidator.isValid("Translated text without a title"))
    }

    @Test
    fun rejectsEmptyTitle() {
        assertFalse(AiEpubCheckpointValidator.isValid("\n<p>Translated text</p>"))
    }

    @Test
    fun rejectsEmptyOrWhitespaceBody() {
        assertFalse(AiEpubCheckpointValidator.isValid("Chapter 1\n"))
        assertFalse(AiEpubCheckpointValidator.isValid("Chapter 1\n   \n  "))
    }
    
    @Test
    fun rejectsUntranslatedChineseInCheckpointTitleOrBody() {
        assertFalse(AiEpubCheckpointValidator.isValid("第一章\n<p>Translated body</p>"))
        assertFalse(AiEpubCheckpointValidator.isValid("Chapter 1\n<p>English text 但是 not translated</p>"))
        assertFalse(AiEpubCheckpointValidator.isValid("Chapter 1\n<p>English text 的</p>"))
    }

    @Test
    fun allowsShortProperNamesInEnglishCheckpointBody() {
        assertTrue(AiEpubCheckpointValidator.isValid("Chapter 1\n<p>Li Wei and 小龙 entered.</p>"))
    }

    @Test
    fun recognizesOnlyWellFormedCheckpointFilenames() {
        assertTrue(AiEpubCheckpointValidator.isCheckpointFileName("ai_translated_0.txt"))
        assertTrue(AiEpubCheckpointValidator.isCheckpointFileName("ai_translated_99.txt"))
        assertFalse(AiEpubCheckpointValidator.isCheckpointFileName("ai_translated_bad.txt"))
        assertFalse(AiEpubCheckpointValidator.isCheckpointFileName("poster.jpg"))
    }

    @Test
    fun restoresNonContiguousOriginalChapterIndexes() {
        val indexes = AiEpubCheckpointValidator.chapterIndexes(
            listOf(
                "ai_translated_0.txt",
                "ai_translated_49.txt",
                "ai_translated_50.txt",
                "ai_translated_99.txt",
                "poster.jpg",
                "ai_translated_invalid.txt"
            )
        )
        assertTrue(indexes[0])
        assertTrue(indexes[49])
        assertTrue(indexes[50])
        assertTrue(indexes[99])
        assertFalse(indexes[1])
        assertFalse(indexes[100])
    }

}
