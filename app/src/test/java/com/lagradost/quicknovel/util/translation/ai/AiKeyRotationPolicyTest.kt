package com.lagradost.quicknovel.util.translation.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiKeyRotationPolicyTest {
    @Test
    fun manualModeNeverRotatesForAnyFailure() {
        AiKeyRotationPolicy.Trigger.values().forEach { trigger ->
            assertFalse(AiKeyRotationPolicy.shouldRotate(false, trigger))
        }
    }

    @Test
    fun automaticModeRotatesOnlyForQuotaOrAuthenticationFailures() {
        assertTrue(AiKeyRotationPolicy.shouldRotate(true, AiKeyRotationPolicy.Trigger.QUOTA_EXHAUSTED))
        assertTrue(AiKeyRotationPolicy.shouldRotate(true, AiKeyRotationPolicy.Trigger.AUTHENTICATION_REJECTED))
        assertFalse(AiKeyRotationPolicy.shouldRotate(true, AiKeyRotationPolicy.Trigger.RATE_LIMITED))
        assertFalse(AiKeyRotationPolicy.shouldRotate(true, AiKeyRotationPolicy.Trigger.CAPACITY_UNAVAILABLE))
        assertFalse(AiKeyRotationPolicy.shouldRotate(true, AiKeyRotationPolicy.Trigger.SERVER_ERROR))
    }
}
