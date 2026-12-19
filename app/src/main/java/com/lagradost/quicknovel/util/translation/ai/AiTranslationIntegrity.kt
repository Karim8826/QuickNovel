package com.lagradost.quicknovel.util.translation.ai

/** Pure helpers for translation identity, cache safety and Unicode-safe chunking. */
internal object AiTranslationIntegrity {
    fun hasTranslatableContent(paragraphs: List<String>): Boolean =
        paragraphs.any { it.isNotBlank() }

    fun sourceFingerprint(paragraphs: List<String>): String {
        val canonical = buildString {
            append(paragraphs.size).append('|')
            paragraphs.forEach { append(it.length).append(':').append(it) }
        }
        return java.security.MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun isValidCachedTranslation(source: List<String>, translated: List<String>): Boolean {
        if (source.size != translated.size) return false
        return source.indices.all { index ->
            if (source[index].isBlank()) translated[index] == source[index]
            else translated[index].isNotBlank()
        }
    }

    fun splitParagraph(text: String, maxChars: Int): List<String> {
        require(maxChars > 0)
        if (text.length <= maxChars) return listOf(text)
        val parts = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val remaining = text.codePointCount(start, text.length)
            val take = minOf(maxChars, remaining)
            var end = text.offsetByCodePoints(start, take)
            if (end < text.length) {
                var boundary = -1
                var cursor = end
                val minimum = text.offsetByCodePoints(start, maxOf(1, take / 2))
                while (cursor > minimum) {
                    val cp = text.codePointBefore(cursor)
                    if (Character.isWhitespace(cp)) { boundary = cursor; break }
                    cursor -= Character.charCount(cp)
                }
                if (boundary > start) end = boundary
            }
            if (end <= start) end = text.offsetByCodePoints(start, 1)
            parts.add(text.substring(start, end))
            start = end
        }
        return parts
    }
    /**
     * Detects obvious untranslated CJK runs in a target-language chunk. Short runs are
     * intentionally ignored because names and established terms may remain in Chinese.
     */
    fun containsObviousUntranslatedCjk(text: String): Boolean {
        var run = 0
        for (character in text) {
            val isCjk = character in '\u3400'..'\u4DBF' ||
                character in '\u4E00'..'\u9FFF' ||
                character in '\uF900'..'\uFAFF'
            if (isCjk) {
                run++
                if (run >= 5) return true
            } else {
                run = 0
            }
        }
        return false
    }

}
