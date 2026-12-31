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


    /**
     * Parse one translation per requested chunk. A single-item response can be safely
     * associated with its sole requested ID even if the model invents or changes that ID.
     * Multi-item responses still require valid, unique IDs (or no IDs at all).
     */
    fun parseTranslationBatch(raw: String, expectedIds: List<Int>): Map<Int, String> {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val json = if (cleaned.startsWith("{") || cleaned.startsWith("[")) cleaned else {
            val objectStart = cleaned.indexOf('{')
            val objectEnd = cleaned.lastIndexOf('}')
            val arrayStart = cleaned.indexOf('[')
            val arrayEnd = cleaned.lastIndexOf(']')
            when {
                objectStart >= 0 && objectEnd > objectStart -> cleaned.substring(objectStart, objectEnd + 1)
                arrayStart >= 0 && arrayEnd > arrayStart -> cleaned.substring(arrayStart, arrayEnd + 1)
                else -> throw IllegalStateException("AI provider did not return JSON.")
            }
        }
        val root = try { DataStore.mapper.readTree(json) }
        catch (error: Exception) {
            throw IllegalStateException("AI provider returned malformed translation JSON: ${error.message?.take(180)}")
        }
        val values = if (root.isArray) root else root.path("translations")
        if (!values.isArray) throw IllegalStateException("AI provider returned an invalid translation format.")
        if (values.size() != expectedIds.size) {
            throw IllegalStateException("AI provider returned ${values.size()} translations for ${expectedIds.size} requested chunks. Retry can resume completed chunks.")
        }
        val items = values.toList()
        if (expectedIds.size == 1) {
            val item = items.single()
            val text = if (item.isTextual) item.asText() else item.path("text").asText("")
            return mapOf(expectedIds.single() to text)
        }
        if (items.none { it.has("id") }) {
            return expectedIds.zip(items).associate { (id, item) ->
                id to if (item.isTextual) item.asText() else item.path("text").asText("")
            }
        }
        val result = linkedMapOf<Int, String>()
        items.forEach { item ->
            val node = item.path("id")
            val id = when {
                node.isIntegralNumber -> node.asInt()
                node.isTextual -> node.asText().toIntOrNull() ?: -1
                else -> -1
            }
            val value = item.path("text").asText("")
            if (id < 0 || result.put(id, value) != null) {
                throw IllegalStateException("AI provider returned duplicate or invalid chunk IDs.")
            }
        }
        if (result.keys != expectedIds.toSet()) {
            throw IllegalStateException("AI provider returned chunk IDs that do not match the requested batch.")
        }
        return result
    }

    private fun parseJson(response: String, providerName: String) = try {
        DataStore.mapper.readTree(response)
    } catch (error: Exception) {
        throw IllegalStateException("$providerName returned malformed JSON: ${error.message?.take(160)}")
    }
}
