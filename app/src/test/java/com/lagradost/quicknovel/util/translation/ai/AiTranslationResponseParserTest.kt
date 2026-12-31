package com.lagradost.quicknovel.util.translation.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTranslationResponseParserTest {
    @Test
    fun extractsJsonObjectFromMarkdownFenceOrPreamble() {
        val fenced = """```json
{"summary":"chapter summary","glossary":[]}
```"""
        val preamble = """Here is the requested result:
{"summary":"chapter summary","glossary":[]}"""
        assertEquals(
            "chapter summary",
            AiTranslationResponseParser.parseJsonObject(fenced, "Cloudflare").path("summary").asText()
        )
        assertEquals(
            "chapter summary",
            AiTranslationResponseParser.parseJsonObject(preamble, "Cloudflare").path("summary").asText()
        )
    }

    @Test
    fun parsesStandardChatCompletionText() {
        val response = """{"choices":[{"message":{"role":"assistant","content":"translated text"},"finish_reason":"stop"}]}"""
        assertEquals("translated text", AiTranslationResponseParser.parseOpenAiCompatible(response, "Groq"))
    }

    @Test
    fun parsesArrayContentBlocks() {
        val response = """{"choices":[{"message":{"content":[{"type":"text","text":"first"},{"type":"text","text":"second"}]},"finish_reason":"stop"}]}"""
        assertEquals("first\nsecond", AiTranslationResponseParser.parseOpenAiCompatible(response, "Cloudflare"))
    }

    @Test
    fun rejectsTruncatedCompletion() {
        val response = """{"choices":[{"message":{"content":"partial"},"finish_reason":"length"}]}"""
        val error = runCatching { AiTranslationResponseParser.parseOpenAiCompatible(response, "Groq") }.exceptionOrNull()
        assertTrue(error?.message?.contains("output token limit") == true)
    }

    @Test
    fun rejectsFilteredOrToolCallCompletionAsIncompleteTranslation() {
        val filtered = """{"choices":[{"message":{"content":"partial"},"finish_reason":"content_filter"}]}"""
        val toolCall = """{"choices":[{"message":{"content":"partial"},"finish_reason":"tool_calls"}]}"""
        assertTrue(
            runCatching { AiTranslationResponseParser.parseOpenAiCompatible(filtered, "Groq") }
                .exceptionOrNull()?.message?.contains("incomplete output") == true
        )
        assertTrue(
            runCatching { AiTranslationResponseParser.parseOpenAiCompatible(toolCall, "Groq") }
                .exceptionOrNull()?.message?.contains("incomplete output") == true
        )
    }

    @Test
    fun rejectsMissingChoicesAndEmptyText() {
        val missing = runCatching { AiTranslationResponseParser.parseOpenAiCompatible("{}", "Groq") }.exceptionOrNull()
        val empty = runCatching {
            AiTranslationResponseParser.parseOpenAiCompatible(
                """{"choices":[{"message":{"content":""},"finish_reason":"stop"}]}""", "Groq"
            )
        }.exceptionOrNull()
        assertTrue(missing?.message?.contains("no chat completion choices") == true)
        assertTrue(empty?.message?.contains("no text output") == true)
    }
    @Test
    fun parsesCohereNorthSmallTranslateResponse() {
        val response = """{"finish_reason":"COMPLETE","message":{"content":[{"type":"text","text":"first paragraph"},{"type":"text","text":"second paragraph"}]}}"""
        assertEquals("first paragraph\nsecond paragraph", AiTranslationResponseParser.parseCohere(response))
    }

    @Test
    fun rejectsIncompleteCohereResponse() {
        val response = """{"finish_reason":"MAX_TOKENS","message":{"content":[{"type":"text","text":"partial"}]}}"""
        val error = runCatching { AiTranslationResponseParser.parseCohere(response) }.exceptionOrNull()
        assertTrue(error?.message?.contains("output token limit") == true)
    }

    @Test
    fun parsesGeminiInteractionsOutputTextAndModelOutputSteps() {
        val direct = """{"status":"completed","output_text":"direct translation"}"""
        val steps = """{"status":"completed","steps":[{"type":"model_output","content":[{"type":"text","text":"step translation"}]}]}"""
        assertEquals("direct translation", AiTranslationResponseParser.parseGemini(direct))
        assertEquals("step translation", AiTranslationResponseParser.parseGemini(steps))
    }

    @Test
    fun rejectsIncompleteGeminiInteraction() {
        val response = """{"status":"in_progress","output_text":"partial"}"""
        val error = runCatching { AiTranslationResponseParser.parseGemini(response) }.exceptionOrNull()
        assertTrue(error?.message?.contains("incomplete response") == true)
    }

    @Test
    fun mapsSingleChunkResponseToRequestedIdWhenModelReturnsWrongId() {
        val result = AiTranslationResponseParser.parseTranslationBatch(
            """{"translations":[{"id":999,"text":"Recovered translation"}]}""",
            listOf(42)
        )
        assertEquals(mapOf(42 to "Recovered translation"), result)
    }

    @Test
    fun stillRejectsMismatchedIdsForMultiChunkResponses() {
        val error = runCatching {
            AiTranslationResponseParser.parseTranslationBatch(
                """{"translations":[{"id":1,"text":"first"},{"id":99,"text":"second"}]}""",
                listOf(1, 2)
            )
        }.exceptionOrNull()
        assertTrue(error?.message?.contains("do not match the requested batch") == true)
    }
}
