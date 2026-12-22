package com.lagradost.quicknovel.downloader

import com.lagradost.quicknovel.util.translation.ai.AiTranslationIntegrity
import java.util.BitSet

/** Validates the on-disk format and translation quality of resumable AI EPUB checkpoints. */
internal object AiEpubCheckpointValidator {
    private val checkpointFilePattern = Regex("^ai_translated_(\\d+)\\.txt$")

    fun isCheckpointFileName(fileName: String): Boolean = checkpointFilePattern.matches(fileName)

    /** Build the source-index bitset represented by AI checkpoint filenames. */
    fun chapterIndexes(fileNames: Iterable<String>): BitSet = BitSet().apply {
        fileNames.forEach { fileName ->
            val match = checkpointFilePattern.matchEntire(fileName)
                ?: return@forEach
            match.groupValues[1].toIntOrNull()?.takeIf { it >= 0 }?.let { set(it) }
        }
    }

    fun isValid(content: String): Boolean {
        val separator = content.indexOf('\n')
        if (separator <= 0 || separator >= content.lastIndex) return false
        val title = content.substring(0, separator).trim()
        val body = content.substring(separator + 1)
        return title.isNotBlank() && body.isNotBlank() &&
            !AiTranslationIntegrity.containsObviousUntranslatedCjk(title) &&
            !AiTranslationIntegrity.containsObviousUntranslatedCjk(body)
    }
}
