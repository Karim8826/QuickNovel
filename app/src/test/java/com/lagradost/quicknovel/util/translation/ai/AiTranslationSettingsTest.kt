package com.lagradost.quicknovel.util.translation.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    @Test
    fun allFourProvidersHaveExpectedApiModelIdentifiers() {
        assertEquals("gemini-3.5-flash-lite", AiTranslationSettings.DEFAULT_MODEL)
        assertEquals("north-small-translate-1.0", AiTranslationSettings.COHERE_MODEL)
        assertEquals("qwen/qwen3.8-27b", AiTranslationSettings.GROQ_MODEL)
        assertEquals("@cf/zai-org/glm-4.7-flash", AiTranslationSettings.CLOUDFLARE_MODEL)
    }

    @Test
    fun cloudflareAccountStatusGroupsOnlyMatchingKeysCaseInsensitively() {
        val keys = listOf("token-a", "token-b", "token-c")
        val accounts = mapOf(
            "token-a" to "AABB",
            "token-b" to "aabb",
            "token-c" to "CCDD"
        )
        assertEquals(
            listOf("token-a", "token-b"),
            AiTranslationSettings.cloudflareKeysForAccount(keys, accounts, "AaBb")
        )
        assertTrue(
            AiTranslationSettings.cloudflareKeysForAccount(keys, accounts, "").isEmpty()
        )
    }

    @Test
    fun normalizeKeysDoesNotImposeAnArtificialKeyCountLimit() {
        val manyKeys = (1..1000).map { "key-$it" }
        assertEquals(1000, AiTranslationSettings.normalizeKeys(manyKeys).size)
    }

}