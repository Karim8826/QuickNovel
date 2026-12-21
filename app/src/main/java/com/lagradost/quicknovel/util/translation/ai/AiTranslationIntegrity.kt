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

    fun isValidCachedTranslation(
        source: List<String>,
        translated: List<String>,
        sourceLanguage: String = "zh",
        targetLanguage: String = "en"
    ): Boolean {
        if (source.size != translated.size) return false
        return source.indices.all { index ->
            if (source[index].isBlank()) translated[index] == source[index]
            else translated[index].isNotBlank() &&
                !containsObviousUntranslatedSource(translated[index], sourceLanguage, targetLanguage)
        }
    }

    /**
     * Keep valid completed checkpoints but invalidate individual chunks that are blank
     * or still contain obvious source-language text. Returning null means the checkpoint
     * file has an incompatible shape and must be discarded entirely.
     */
    fun sanitizePartialTranslationCache(
        sourceChunks: List<String>,
        translatedChunks: List<String?>,
        sourceLanguage: String,
        targetLanguage: String
    ): MutableList<String?>? {
        if (sourceChunks.size != translatedChunks.size) return null
        return translatedChunks.mapIndexed { index, translated ->
            translated?.takeIf {
                it.isNotBlank() &&
                    !containsObviousUntranslatedSource(it, sourceLanguage, targetLanguage)
            }
        }.toMutableList()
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
    fun containsObviousUntranslatedCjk(text: String): Boolean =
        containsObviousUntranslatedSource(text, "zh")

    /**
     * Detect substantial source-script runs left in translated output. "auto" checks
     * the common CJK scripts; language-specific modes avoid treating an unrelated
     * script as a translation failure. Short names and isolated terms are tolerated.
     */
    fun containsObviousUntranslatedSource(text: String, sourceLanguage: String): Boolean =
        containsObviousUntranslatedSource(text, sourceLanguage, "en")

    /**
     * The Han ideographs used by Chinese and Japanese overlap. Never flag a script that
     * is also expected in the requested target language; doing so rejects valid Japanese
     * translations of Chinese novels (and vice versa).
     */
    fun containsObviousUntranslatedSource(
        text: String,
        sourceLanguage: String,
        targetLanguage: String
    ): Boolean {
        val source = sourceLanguage.trim().lowercase()
        val target = targetLanguage.trim().lowercase()
        val sourceAuto = source == "auto"
        val sourceChinese = sourceAuto || source.startsWith("zh") || source.contains("chinese")
        val sourceJapanese = sourceAuto || source.startsWith("ja") || source.contains("japanese")
        val sourceKorean = sourceAuto || source.startsWith("ko") || source.contains("korean")
        val targetChinese = target.startsWith("zh") || target.contains("chinese")
        val targetJapanese = target.startsWith("ja") || target.contains("japanese")
        val targetKorean = target.startsWith("ko") || target.contains("korean")
        val checkHan = (sourceChinese || sourceJapanese) && !targetChinese && !targetJapanese
        val checkKana = sourceJapanese && !targetJapanese
        val checkHangul = sourceKorean && !targetKorean
        if (!checkHan && !checkKana && !checkHangul) return false

        var run = 0
        for (character in text) {
            val code = character.code
            val isHan = code in 0x3400..0x4DBF || code in 0x4E00..0x9FFF ||
                code in 0xF900..0xFAFF
            val isKana = code in 0x3040..0x30FF || code in 0x31F0..0x31FF
            val isHangul = code in 0xAC00..0xD7AF || code in 0x1100..0x11FF ||
                code in 0x3130..0x318F
            val isSourceScript = (checkHan && isHan) || (checkKana && isKana) ||
                (checkHangul && isHangul)
            if (isSourceScript) {
                run++
                if (run >= 5) return true
            } else {
                run = 0
            }
        }
        return false
    }

}
