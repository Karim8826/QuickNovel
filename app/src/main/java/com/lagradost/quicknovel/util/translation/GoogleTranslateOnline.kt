package com.lagradost.quicknovel.util.translation

import android.net.Uri
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.lagradost.nicehttp.Requests
import com.lagradost.nicehttp.ResponseParser
import com.lagradost.nicehttp.ignoreAllSSLErrors
import com.lagradost.quicknovel.mvvm.logError
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

class GoogleTranslateOnline {
    companion object {
        private val USER_AGENTS = listOf(
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
        )
        private var userAgentIndex = 0

        private val mapper: ObjectMapper = jacksonObjectMapper().configure(
            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false
        )

        var app2: Requests = initApp2(USER_AGENTS[0])
            private set

        private fun initApp2(userAgent: String): Requests {
            return Requests(
                OkHttpClient.Builder()
                    .readTimeout(30L, TimeUnit.SECONDS)
                    .connectTimeout(15L, TimeUnit.SECONDS)
                    .build(),
                responseParser = object : ResponseParser {
                    override fun <T : Any> parse(text: String, kClass: KClass<T>): T =
                        mapper.readValue(text, kClass.java)

                    override fun <T : Any> parseSafe(text: String, kClass: KClass<T>): T? =
                        runCatching { mapper.readValue(text, kClass.java) }.getOrNull()

                    override fun writeValueAsString(obj: Any): String =
                        mapper.writeValueAsString(obj)
                }
            ).apply {
                defaultHeaders = mapOf(
                    "user-agent" to userAgent,
                    "accept" to "application/json,text/plain,*/*",
                    "accept-language" to "en-US,en;q=0.9"
                )
            }
        }

        fun rotateUserAgent() {
            userAgentIndex = (userAgentIndex + 1) % USER_AGENTS.size
            app2 = initApp2(USER_AGENTS[userAgentIndex])
        }

        private const val SINGLE_URL = "https://translate.googleapis.com/translate_a/single?client=gtx&sl="
        // Google currently serves a lighter JSON shape from /t. Keep it as a
        // separate fallback because /single can return an HTML robot-check page.
        private const val FALLBACK_URL = "https://translate.googleapis.com/translate_a/t?client=dict-chrome-ex&sl="
        private const val PARAGRAPH_DELIMITER = "\n\n\n\nFDHJEJHGYRSTJFDGLKDFGJREWY\n\n\n\n"
        private val paragraphsSeparatorRegex = Regex("\\n?FDHJEJHGYRSTJFDGLKDFGJREWY\\n?")
        private const val MAX_CHARS_PER_CHUNK = 1800

        suspend fun onlineTranslate(
            textList: List<String>,
            from: String,
            to: String,
            progress: suspend (Int, Int) -> Unit
        ): List<String> {
            if (textList.isEmpty()) return emptyList()

            val translated = Array(textList.size) { "" }
            val fragments = mutableListOf<Pair<String, Int>>()
            textList.forEachIndexed { index, value ->
                if (!TranslationsUtils.isTranslatable(value, false)) translated[index] = value
                else fragments.add(TranslationsUtils.sanitize(value) to index)
            }

            val chunks = chunkByLimit(fragments)
            chunks.forEachIndexed { index, chunk ->
                if (index > 0) delay(1.seconds)
                progress(index + 1, chunks.size)
                val joined = chunk.joinToString(PARAGRAPH_DELIMITER) { it.first }
                val batchResult = translateChunk(joined, from, to)
                val parts = batchResult.split(paragraphsSeparatorRegex)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }

                if (parts.size == chunk.size) {
                    chunk.forEachIndexed { partIndex, item -> translated[item.second] = parts[partIndex] }
                } else {
                    // A separator can be altered by a translation engine. Recover each
                    // paragraph independently rather than silently pairing wrong text.
                    chunk.forEach { item ->
                        translated[item.second] = translateChunk(item.first, from, to)
                    }
                }
            }
            return translated.toList()
        }

        private fun extractTranslation(node: JsonNode?): String? {
            if (node == null || node.isNull) return null
            if (node.isTextual) return node.asText().takeIf { it.isNotBlank() }
            if (node.isObject) {
                for (field in listOf("translatedText", "translation", "translated")) {
                    node.get(field)?.asText()?.takeIf { it.isNotBlank() }?.let { return it }
                }
                return null
            }
            if (node.isArray) {
                // Both /single and /t put the translated sentence first, but use
                // different levels of nesting. Follow the first branch only.
                for (child in node) {
                    val result = extractTranslation(child)
                    if (!result.isNullOrBlank()) return result
                }
            }
            return null
        }

        private fun parseTranslation(body: String): String {
            val trimmed = body.trim()
            if (trimmed.startsWith("<") || trimmed.startsWith("<!DOCTYPE", true)) {
                throw IllegalStateException("Google Translate returned an HTML block page instead of JSON")
            }
            val root = mapper.readTree(trimmed)
            return extractTranslation(root)
                ?: throw IllegalStateException("Google Translate returned JSON without translated text")
        }

        private suspend fun translateChunk(text: String, from: String, to: String): String {
            val encoded = Uri.encode(text)
            val failures = mutableListOf<Throwable>()

            val endpoints = listOf(
                "$SINGLE_URL$from&tl=$to&dt=t&q=$encoded",
                "$FALLBACK_URL$from&tl=$to&q=$encoded"
            )

            for ((index, url) in endpoints.withIndex()) {
                try {
                    val response = app2.get(url = url)
                    return parseTranslation(response.text)
                } catch (error: Throwable) {
                    logError(error)
                    failures.add(error)
                    if (index == 0) {
                        // Rotate once for the alternate endpoint; changing the user
                        // agent is not treated as a substitute for endpoint fallback.
                        rotateUserAgent()
                    }
                }
            }

            throw IllegalStateException(
                "Translation service rejected both supported Google endpoints. " +
                    "The response was not valid translation JSON.",
                failures.lastOrNull()
            )
        }

        private fun chunkByLimit(fragments: List<Pair<String, Int>>): List<List<Pair<String, Int>>> {
            if (fragments.isEmpty()) return emptyList()
            val result = mutableListOf<List<Pair<String, Int>>>()
            var current = mutableListOf<Pair<String, Int>>()
            var encodedLength = 0
            for (item in fragments) {
                val length = Uri.encode(item.first + PARAGRAPH_DELIMITER).length
                if (current.isNotEmpty() && encodedLength + length > MAX_CHARS_PER_CHUNK) {
                    result.add(current)
                    current = mutableListOf()
                    encodedLength = 0
                }
                current.add(item)
                encodedLength += length
            }
            if (current.isNotEmpty()) result.add(current)
            return result
        }
    }
}
