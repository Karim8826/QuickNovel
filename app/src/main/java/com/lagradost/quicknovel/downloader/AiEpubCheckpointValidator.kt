package com.lagradost.quicknovel.downloader

/** Validates the on-disk format used by resumable AI EPUB chapter checkpoints. */
internal object AiEpubCheckpointValidator {
    fun isValid(content: String): Boolean {
        val separator = content.indexOf('\n')
        return separator > 0 && content.substring(separator + 1).isNotBlank()
    }
}
