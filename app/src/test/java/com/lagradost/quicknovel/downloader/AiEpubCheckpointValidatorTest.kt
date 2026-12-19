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
}
