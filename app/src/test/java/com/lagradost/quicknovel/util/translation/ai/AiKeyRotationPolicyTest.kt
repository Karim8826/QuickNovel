package com.lagradost.quicknovel.util.translation.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiKeyRotationPolicyTest {
    @Test
    fun manualModeNeverRotatesForAnyFailure() {
        AiKeyRotationPolicy.Trigger.values().forEach { trigger ->
            assertFalse(AiKeyRotationPolicy.shouldRotate(false, AiTranslationSettings.PROVIDER_GEMINI, trigger))
        }
    }

    @Test
    fun automaticModeRotatesOnlyForQuotaOrAuthenticationFailures() {
        assertTrue(AiKeyRotationPolicy.shouldRotate(true, AiTranslationSettings.PROVIDER_GEMINI, AiKeyRotationPolicy.Trigger.QUOTA_EXHAUSTED))
        assertTrue(AiKeyRotationPolicy.shouldRotate(true, AiTranslationSettings.PROVIDER_GEMINI, AiKeyRotationPolicy.Trigger.AUTHENTICATION_REJECTED))
        assertFalse(AiKeyRotationPolicy.shouldRotate(true, AiTranslationSettings.PROVIDER_GEMINI, AiKeyRotationPolicy.Trigger.RATE_LIMITED))
        assertFalse(AiKeyRotationPolicy.shouldRotate(true, AiTranslationSettings.PROVIDER_GEMINI, AiKeyRotationPolicy.Trigger.CAPACITY_UNAVAILABLE))
        assertFalse(AiKeyRotationPolicy.shouldRotate(true, AiTranslationSettings.PROVIDER_GEMINI, AiKeyRotationPolicy.Trigger.SERVER_ERROR))
    }

    @Test
    fun cloudflareQuotaDoesNotRotateWithinTheSameAccount() {
        assertFalse(
            AiKeyRotationPolicy.shouldRotate(
                true,
                AiTranslationSettings.PROVIDER_CLOUDFLARE,
                AiKeyRotationPolicy.Trigger.QUOTA_EXHAUSTED
            )
        )
    }

    @Test
    fun cloudflareQuotaCanRotateToAKeyFromAnotherAccount() {
        assertTrue(
            AiKeyRotationPolicy.shouldRotate(
                true,
                AiTranslationSettings.PROVIDER_CLOUDFLARE,
                AiKeyRotationPolicy.Trigger.QUOTA_EXHAUSTED,
                hasDifferentAccountFallback = true
            )
        )
    }

    @Test
    fun cloudflareFallbackDoesNotRetryAnAccountAlreadyAttemptedThroughAnotherToken() {
        assertFalse(AiKeyRotationPolicy.isUnattemptedAccount("AABB", setOf("aabb")))
        assertTrue(AiKeyRotationPolicy.isUnattemptedAccount("CCDD", setOf("aabb")))
        assertFalse(AiKeyRotationPolicy.isUnattemptedAccount("", setOf("aabb")))
    }

    @Test
    fun cloudflareAuthenticationFailureCanRotateWithinTheSameAccount() {
        assertTrue(
            AiKeyRotationPolicy.shouldRotate(
                true,
                AiTranslationSettings.PROVIDER_CLOUDFLARE,
                AiKeyRotationPolicy.Trigger.AUTHENTICATION_REJECTED
            )
        )
    }
}
