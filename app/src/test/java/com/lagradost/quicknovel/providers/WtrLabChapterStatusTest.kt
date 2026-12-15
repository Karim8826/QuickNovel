package com.lagradost.quicknovel.providers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WtrLabChapterStatusTest {
    @Test
    fun actualTranslationModeIsShownBeforeChapterText() {
        val cases = listOf(
            "ai" to "AI",
            "webplus" to "Web+",
            "web" to "Web"
        )

        cases.forEach { (mode, label) ->
            val html = WtrLabProvider.formatChapterHtml(
                paragraphs = listOf("First paragraph", "Second paragraph"),
                usedMode = mode,
                preferredMode = mode,
                showNotice = true
            )

            assertTrue(html.startsWith("<p><small>Translation: $label · WTR-LAB</small></p>"))
            assertTrue(html.indexOf("First paragraph") > html.indexOf("Translation:"))
        }
    }

    @Test
    fun hidesStatusWhenDisabled() {
        val html = WtrLabProvider.formatChapterHtml(
            paragraphs = listOf("First paragraph"),
            usedMode = "ai",
            preferredMode = "ai",
            showNotice = false
        )

        assertFalse(html.contains("Translation:"))
        assertTrue(html.startsWith("<p>First paragraph</p>"))
    }

    @Test
    fun unknownModeIsNeverMisreportedAsWeb() {
        val html = WtrLabProvider.formatChapterHtml(
            paragraphs = listOf("First paragraph"),
            usedMode = null,
            preferredMode = "ai",
            showNotice = true
        )

        assertTrue(html.startsWith("<p><small>Translation: Unknown · WTR-LAB</small></p>"))
    }

    @Test
    fun reportsActualFallbackModeAndOriginalPreference() {
        val html = WtrLabProvider.formatChapterHtml(
            paragraphs = listOf("First paragraph"),
            usedMode = "web",
            preferredMode = "ai",
            showNotice = true
        )

        assertTrue(html.startsWith("<p><small>Translation: Web (fallback from AI) · WTR-LAB</small></p>"))
    }

    @Test
    fun websiteFallbackIsLabeledAsUnverifiedAtChapterStart() {
        val html = WtrLabProvider.formatWebsiteFallbackHtml(
            chapterHtml = "<p>First paragraph</p>",
            showNotice = true
        )

        assertTrue(html.startsWith("<p><small>WTR-LAB · Website fallback (translation mode not verified)</small></p>"))
    }
}
