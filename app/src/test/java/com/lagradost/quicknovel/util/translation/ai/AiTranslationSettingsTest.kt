package com.lagradost.quicknovel.util.translation.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class AiTranslationSettingsTest {
    @Test
    fun normalizeKeysTrimsDropsBlanksAndDeduplicates() {
        assertEquals(
            listOf("first-key", "second-key"),
            AiTranslationSettings.normalizeKeys(listOf(" first-key ", "", "second-key", "first-key", "   "))
        )
    }

    @Test
    fun normalizeKeysPreservesCaseBecauseCredentialsAreCaseSensitive() {
        assertEquals(
            listOf("AbC", "abc"),
            AiTranslationSettings.normalizeKeys(listOf("AbC", "abc"))
        )
    }
}