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

    @Test
    fun allFourModelOptionsHaveDistinctProviderAndModelLabels() {
        val providers = listOf(
            AiTranslationSettings.PROVIDER_GEMINI,
            AiTranslationSettings.PROVIDER_COHERE,
            AiTranslationSettings.PROVIDER_GROQ,
            AiTranslationSettings.PROVIDER_CLOUDFLARE
        )
        assertEquals(4, providers.distinct().size)
        assertEquals(4, providers.map(AiTranslationSettings::getProviderDisplayName).distinct().size)
        assertEquals(4, providers.map(AiTranslationSettings::getModelDisplayName).distinct().size)
    }
}