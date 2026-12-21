package com.lagradost.quicknovel.util.translation.ai

/** Keeps automatic failover narrowly scoped to failures that may be key-specific. */
internal object AiKeyRotationPolicy {
    enum class Trigger {
        QUOTA_EXHAUSTED,
        AUTHENTICATION_REJECTED,
        RATE_LIMITED,
        CAPACITY_UNAVAILABLE,
        SERVER_ERROR
    }

    fun shouldRotate(
        automaticRotationEnabled: Boolean,
        provider: String,
        trigger: Trigger,
        hasDifferentAccountFallback: Boolean = false
    ): Boolean {
        if (!automaticRotationEnabled) return false
        if (trigger == Trigger.QUOTA_EXHAUSTED &&
            provider == AiTranslationSettings.PROVIDER_CLOUDFLARE
        ) return hasDifferentAccountFallback // Workers AI daily allowance is account-scoped.
        return trigger == Trigger.QUOTA_EXHAUSTED ||
            trigger == Trigger.AUTHENTICATION_REJECTED
    }

    fun isUnattemptedAccount(candidateAccountId: String, attemptedAccountIds: Set<String>): Boolean {
        return candidateAccountId.isNotBlank() &&
            attemptedAccountIds.none { it.equals(candidateAccountId, ignoreCase = true) }
    }
}
