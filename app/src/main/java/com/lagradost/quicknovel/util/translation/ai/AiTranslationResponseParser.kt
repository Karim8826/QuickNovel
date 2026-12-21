package com.lagradost.quicknovel.util.translation.ai

import com.lagradost.quicknovel.DataStore

/** Parses the distinct response envelopes used by all supported AI model APIs. */
internal object AiTranslationResponseParser {
    fun parseJsonObject(response: String, providerName: String): com.fasterxml.jackson.databind.JsonNode {
        val cleaned = response.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val json = if (cleaned.startsWith("{")) cleaned else {
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start < 0 || end <= start) {
                throw IllegalStateException("$providerName returned no JSON object.")
            }
            cleaned.substring(start, end + 1)
        }
        val root = parseJson(json, providerName)
        if (!root.isObject) throw IllegalStateException("$providerName returned a non-object JSON response.")
        return root
    }

    fun parseCohere(response: String): String {
        val root = parseJson(response, "Cohere")
        val finishReason = root.path("finish_reason").asText("")
        if (finishReason != "COMPLETE") {
            throw IllegalStateException(
                if (finishReason == "MAX_TOKENS") "Cohere stopped before completing the response (output token limit). Retry with a smaller batch."
                else "Cohere returned an incomplete response${finishReason.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""}."
            )
        }
        val content = root.path("message").path("content")
        if (content.isArray) {
            val text = content.mapNotNull { it.path("text").asText("").takeIf { value -> value.isNotBlank() } }
                .joinToString("\n")
            if (text.isNotBlank()) return text
        }
        throw IllegalStateException("Cohere returned no text content.")
    }

    fun parseGemini(response: String): String {
        val root = parseJson(response, "Gemini")
        val status = root.path("status").asText("")
        if (status.isNotBlank() && status != "completed") {
            throw IllegalStateException("Gemini returned an incomplete response ($status). Retry this batch.")
        }
        val direct = root.path("output_text").asText("")
        if (direct.isNotBlank()) return direct
        val output = StringBuilder()
        val steps = root.path("steps")
        if (steps.isArray) steps.forEach { step ->
            if (step.path("type").asText() == "model_output") {
                val content = step.path("content")
                if (content.isArray) content.forEach { part ->
                    if (part.path("type").asText() == "text") output.append(part.path("text").asText(""))
                }
            }
        }
        if (output.isNotBlank()) return output.toString()
        throw IllegalStateException("Gemini returned no text output.")
    }

    fun parseOpenAiCompatible(response: String, providerName: String): String {
        val root = parseJson(response, providerName)
        val choices = root.path("choices")
        val choice = choices.firstOrNull()
            ?: throw IllegalStateException("$providerName returned no chat completion choices.")
        val finishReason = choice.path("finish_reason").asText("")
        if (finishReason == "length") {
            throw IllegalStateException("$providerName stopped before completing the response (output token limit). Retry with a smaller batch.")
        }
        if (finishReason in setOf("content_filter", "tool_calls", "function_call")) {
            throw IllegalStateException("$providerName stopped with incomplete output ($finishReason). Retry with a smaller batch.")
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

    private fun parseJson(response: String, providerName: String) = try {
        DataStore.mapper.readTree(response)
    } catch (error: Exception) {
        throw IllegalStateException("$providerName returned malformed JSON: ${error.message?.take(160)}")
    }
}
