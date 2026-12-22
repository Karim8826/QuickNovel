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
     * Detect untranslated source-script text in target-language output. Chinese two-character
     * names are tolerated, but common short Chinese fragments and standalone particles are not.
     * Japanese/Korean output uses a shorter run threshold because those scripts are distinctive.
     */
    fun containsObviousUntranslatedCjk(text: String): Boolean =
        containsObviousUntranslatedSource(text, "zh")

    fun containsObviousUntranslatedSource(text: String, sourceLanguage: String): Boolean =
        containsObviousUntranslatedSource(text, sourceLanguage, "en")

    private val commonChineseFragments = setOf(
        "但是", "因为", "所以", "如果", "然后", "不过", "只是", "已经", "什么", "怎么",
        "没有", "不是", "可以", "应该", "他们", "我们", "你们", "大家", "一个", "一下",
        "真的", "现在", "这里", "那里", "时候", "事情", "声音", "说道", "问道", "笑道",
        "心中", "眼中", "脸上", "身上", "手中", "看着", "听到", "发现", "感觉", "知道",
        "想到", "开始", "继续", "突然", "终于", "立刻", "马上", "仍然", "似乎", "仿佛",
        "当然", "其实", "虽然", "而且", "于是", "原来", "之后", "之前", "再次", "可能",
        "完全", "根本", "甚至", "只好", "好像", "看见", "听见", "起来", "下去", "过去",
        "回来", "走进", "走出", "说话", "答道", "摇头", "点头", "沉默", "安静", "身边",
        "面前", "后面", "前面", "周围", "今天", "明天", "昨天", "为什么", "你好", "谢谢",
        "再见", "对不起", "没事", "好吧", "好的", "小心"
    )

    private val commonChineseParticles = setOf(
        "的", "了", "是", "不", "在", "我", "你", "他", "她", "它", "就", "也", "都",
        "而", "又", "和", "吗", "呢", "吧", "啊", "哦", "这", "那", "有", "为", "对",
        "与", "很", "还", "从", "把", "被", "让", "给", "去", "来", "上", "下", "中",
        "第", "章", "卷", "回", "篇"
    )

    private fun isHan(code: Int): Boolean =
        code in 0x3400..0x4DBF || code in 0x4E00..0x9FFF ||
            code in 0xF900..0xFAFF || code in 0x20000..0x2FA1F ||
            code in 0x30000..0x323AF

    private fun isKana(code: Int): Boolean =
        code in 0x3040..0x30FF || code in 0x31F0..0x31FF ||
            code in 0x1B000..0x1B16F

    private fun isHangul(code: Int): Boolean =
        code in 0xAC00..0xD7AF || code in 0x1100..0x11FF ||
            code in 0x3130..0x318F || code in 0xA960..0xA97F ||
            code in 0xD7B0..0xD7FF

    private fun containsStandaloneChineseParticle(text: String): Boolean =
        text.indices.any { index ->
            if (text[index].toString() !in commonChineseParticles) return@any false
            val beforeIsHan = index > 0 && isHan(text.codePointBefore(index))
            val afterIndex = index + 1
            val afterIsHan = afterIndex < text.length && isHan(text.codePointAt(afterIndex))
            !beforeIsHan && !afterIsHan
        }

    /**
     * The Han ideographs used by Chinese and Japanese overlap. When the declared source is
     * Chinese-only, a contiguous Han+Kana run is treated as Japanese rather than Chinese.
     * "auto" checks every common CJK script.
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
        val sourceChineseOnly = sourceChinese && !sourceJapanese && !sourceAuto
        val containsKana = text.any { isKana(it.code) }

        if (sourceChinese && !targetChinese && !targetJapanese &&
            !(sourceChineseOnly && containsKana) &&
            (commonChineseFragments.any(text::contains) || containsStandaloneChineseParticle(text))
        ) return true

        val checkHan = (sourceChinese || sourceJapanese) && !targetChinese && !targetJapanese &&
            !(sourceChineseOnly && containsKana)
        val checkKana = sourceJapanese && !targetJapanese
        val checkHangul = sourceKorean && !targetKorean
        if (!checkHan && !checkKana && !checkHangul) return false

        val minimumRun = if (sourceJapanese || sourceAuto || checkKana || checkHangul) 2 else 3
        var run = 0
        var offset = 0
        while (offset < text.length) {
            val code = text.codePointAt(offset)
            val isSourceScript = (checkHan && isHan(code)) ||
                (checkKana && isKana(code)) ||
                (checkHangul && isHangul(code))
            if (isSourceScript) {
                run++
                if (run >= minimumRun) return true
            } else {
                run = 0
            }
            offset += Character.charCount(code)
        }
        return false
    }
}
