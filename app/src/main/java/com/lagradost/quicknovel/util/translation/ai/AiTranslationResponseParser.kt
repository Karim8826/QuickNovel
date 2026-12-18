package com.lagradost.quicknovel.util.translation.ai

import com.lagradost.quicknovel.DataStore

/** Parses OpenAI-compatible chat-completion responses used by Groq and Cloudflare Workers AI. */
internal object AiTranslationResponseParser {
    fun parseOpenAiCompatible(response: String, providerName: String): String {
        val root = try {
            DataStore.mapper.readTree(response)
        } catch (error: Exception) {
            throw IllegalStateException("$providerName returned malformed JSON: ${error.message?.take(160)}")
        }
        val choices = root.path("choices")
        val choice = choices.firstOrNull()
            ?: throw IllegalStateException("$providerName returned no chat completion choices.")
        val finishReason = choice.path("finish_reason").asText("")
        if (finishReason == "length") {
            throw IllegalStateException("$providerName stopped before completing the response (output token limit). Retry with a smaller batch.")
        }
        val content = choice.path("message").path("content")
        if (content.isTextual && content.asText().isNotBlank()) return content.asText()
        if (content.isArray) {
            val text = content.mapNotNull { part ->
                part.path("text").asText("").takeIf { it.isNotBlank() }
            }.joinToString("\n")
            if (text.isNotBlank()) return text
        }
        throw IllegalStateException("$providerName returned no text output.")
    }
}
