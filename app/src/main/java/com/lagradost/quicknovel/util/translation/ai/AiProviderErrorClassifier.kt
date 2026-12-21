package com.lagradost.quicknovel.util.translation.ai

/**
 * HTTP 429 is not synonymous with an exhausted API key.
 *
 * Providers also use it for per-minute throttling and temporary inference capacity.
 * Only provider responses that explicitly identify a depleted account/key allowance
 * should cause key failover.
 */
internal object AiProviderErrorClassifier {
    enum class Disposition {
        QUOTA_EXHAUSTED,
        RATE_LIMITED,
        CAPACITY_UNAVAILABLE
    }

    /**
     * Only split a rejected request when the provider identifies a payload/context
     * size problem. Most HTTP 400 responses are permanent request/configuration errors.
     * HTTP 413 is unambiguously a payload-too-large response across providers.
     */
    fun isRequestTooLarge(responseBody: String): Boolean {
        val body = responseBody.lowercase()
        return Regex("""["']?code["']?\\s*:\\s*3006""").containsMatchIn(body) ||
            body.contains("request too large") ||
            body.contains("payload too large") ||
            body.contains("request entity too large") ||
            body.contains("context length") ||
            body.contains("maximum context") ||
            body.contains("too many tokens") ||
            body.contains("input is too long") ||
            body.contains("prompt is too long")
    }

    fun classify429(provider: String, responseBody: String, remainingRequests: String? = null): Disposition {
        val body = responseBody.lowercase()
        return when (provider) {
            AiTranslationSettings.PROVIDER_COHERE -> when {
                body.contains("monthly limit") ||
                    body.contains("per month") && body.contains("trial") ||
                    body.contains("monthly api call") ||
                    body.contains("trial key limit exceeded") ||
                    body.contains("monthly quota") -> Disposition.QUOTA_EXHAUSTED
                else -> Disposition.RATE_LIMITED
            }

            AiTranslationSettings.PROVIDER_CLOUDFLARE -> when {
                Regex("""["']?code["']?\s*:\s*3036""").containsMatchIn(body) ||
                    body.contains("daily free allocation") ||
                    body.contains("quota exhausted") -> Disposition.QUOTA_EXHAUSTED
                Regex("""["']?code["']?\s*:\s*3040""").containsMatchIn(body) ||
                    body.contains("capacity temporarily exceeded") ||
                    body.contains("out of capacity") -> Disposition.CAPACITY_UNAVAILABLE
                else -> Disposition.RATE_LIMITED
            }

            AiTranslationSettings.PROVIDER_GEMINI -> {
                if (containsExhaustedQuotaSignal(body)) Disposition.QUOTA_EXHAUSTED
                else Disposition.RATE_LIMITED
            }

            AiTranslationSettings.PROVIDER_GROQ -> {
                if (remainingRequests?.trim() == "0" || containsDailyQuotaSignal(body)) {
                    Disposition.QUOTA_EXHAUSTED
                } else {
                    Disposition.RATE_LIMITED
                }
            }

            else -> if (containsExhaustedQuotaSignal(body)) {
                Disposition.QUOTA_EXHAUSTED
            } else {
                Disposition.RATE_LIMITED
            }
        }
    }

    private fun containsExhaustedQuotaSignal(body: String): Boolean =
        body.contains("quota_exceeded") ||
            body.contains("quota exceeded") ||
            body.contains("exceeded your current quota") ||
            body.contains("daily free allocation") ||
            body.contains("daily quota") ||
            body.contains("spend cap exceeded") ||
            body.contains("prepay balance is depleted") ||
            body.contains("insufficient_quota")

    private fun containsDailyQuotaSignal(body: String): Boolean =
        containsExhaustedQuotaSignal(body) ||
            body.contains("requests per day") ||
            body.contains("daily request limit") ||
            body.contains("rpd limit")
}
