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

    fun shouldRotate(automaticRotationEnabled: Boolean, trigger: Trigger): Boolean =
        automaticRotationEnabled && (
            trigger == Trigger.QUOTA_EXHAUSTED ||
                trigger == Trigger.AUTHENTICATION_REJECTED
            )
}
