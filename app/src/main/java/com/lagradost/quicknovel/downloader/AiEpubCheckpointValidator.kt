package com.lagradost.quicknovel.downloader

import java.util.BitSet

/** Validates the on-disk format used by resumable AI EPUB chapter checkpoints. */
internal object AiEpubCheckpointValidator {
    /** Build the source-index bitset represented by AI checkpoint filenames. */
    fun chapterIndexes(fileNames: Iterable<String>): BitSet = BitSet().apply {
        fileNames.forEach { fileName ->
            val match = Regex("^ai_translated_(\\d+)\\.txt$").matchEntire(fileName)
                ?: return@forEach
            match.groupValues[1].toIntOrNull()?.takeIf { it >= 0 }?.let { set(it) }
        }
    }

    fun isValid(content: String): Boolean {
        val separator = content.indexOf('\n')
        return separator > 0 && content.substring(separator + 1).isNotBlank()
    }
}
