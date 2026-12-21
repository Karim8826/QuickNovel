package com.lagradost.quicknovel.util.translation.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class AiProviderErrorClassifierTest {

    @Test
    fun onlyExplicitRequestSizeErrorsAreEligibleForBatchSplitting() {
        assertEquals(true, AiProviderErrorClassifier.isRequestTooLarge("""{"error":{"code":3006}}"""))
        assertEquals(true, AiProviderErrorClassifier.isRequestTooLarge("""{"message":"Request payload too large"}"""))
        assertEquals(true, AiProviderErrorClassifier.isRequestTooLarge("""{"message":"maximum context length exceeded"}"""))
        assertEquals(false, AiProviderErrorClassifier.isRequestTooLarge("""{"message":"Invalid model parameter"}"""))
        assertEquals(false, AiProviderErrorClassifier.isRequestTooLarge("""{"message":"Unauthorized"}"""))
    }

    @Test
    fun cohere429IsTemporaryRateLimitNotExhaustedKey() {
        assertEquals(
            AiProviderErrorClassifier.Disposition.RATE_LIMITED,
            AiProviderErrorClassifier.classify429(
                AiTranslationSettings.PROVIDER_COHERE,
                """{"message":"You are past the per minute request limit"}"""
            )
        )
    }

    @Test
    fun cohereMonthlyTrialExhaustionIsDifferentFromPerMinuteThrottling() {
        assertEquals(
            AiProviderErrorClassifier.Disposition.QUOTA_EXHAUSTED,
            AiProviderErrorClassifier.classify429(
                AiTranslationSettings.PROVIDER_COHERE,
                """{"message":"Trial key monthly limit exceeded"}"""
            )
        )
        assertEquals(
            AiProviderErrorClassifier.Disposition.RATE_LIMITED,
            AiProviderErrorClassifier.classify429(
                AiTranslationSettings.PROVIDER_COHERE,
                """{"message":"You are past the per minute request limit"}"""
            )
        )
    }

    @Test
    fun cloudflareDailyFreeAllocationIsExhaustedButCapacityIsTemporary() {
        assertEquals(
            AiProviderErrorClassifier.Disposition.QUOTA_EXHAUSTED,
            AiProviderErrorClassifier.classify429(
                AiTranslationSettings.PROVIDER_CLOUDFLARE,
                """{"errors":[{"code":3036,"message":"You have used up your daily free allocation"}]}"""
            )
        )
        assertEquals(
            AiProviderErrorClassifier.Disposition.CAPACITY_UNAVAILABLE,
            AiProviderErrorClassifier.classify429(
                AiTranslationSettings.PROVIDER_CLOUDFLARE,
                """{"errors":[{"code":3040,"message":"Capacity temporarily exceeded"}]}"""
            )
        )
    }

    @Test
    fun geminiOnlyExplicitQuotaErrorsMarkKeyExhausted() {
        assertEquals(
            AiProviderErrorClassifier.Disposition.QUOTA_EXHAUSTED,
            AiProviderErrorClassifier.classify429(
                AiTranslationSettings.PROVIDER_GEMINI,
                """{"error":{"status":"RESOURCE_EXHAUSTED","message":"You exceeded your current quota"}}"""
            )
        )
        assertEquals(
            AiProviderErrorClassifier.Disposition.RATE_LIMITED,
            AiProviderErrorClassifier.classify429(
                AiTranslationSettings.PROVIDER_GEMINI,
                """{"error":{"status":"RESOURCE_EXHAUSTED","message":"Too many requests, retry later"}}"""
            )
        )
    }

    @Test
    fun groqUsesDailyRemainingRequestsHeaderToDetectExhaustion() {
        assertEquals(
            AiProviderErrorClassifier.Disposition.QUOTA_EXHAUSTED,
            AiProviderErrorClassifier.classify429(
                AiTranslationSettings.PROVIDER_GROQ,
                """{"error":{"message":"Rate limit reached"}}""",
                "0"
            )
        )
        assertEquals(
            AiProviderErrorClassifier.Disposition.RATE_LIMITED,
            AiProviderErrorClassifier.classify429(
                AiTranslationSettings.PROVIDER_GROQ,
                """{"error":{"message":"Rate limit reached"}}""",
                "25"
            )
        )
    }
}
