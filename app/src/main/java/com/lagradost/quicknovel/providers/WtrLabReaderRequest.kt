package com.lagradost.quicknovel.providers

/**
 * Exact request contract used by WTR-LAB's /api/reader/get endpoint.
 * Keep numeric identifiers and Boolean flags typed as such.
 */
internal object WtrLabReaderRequest {
    fun create(rawId: Long, chapterNo: Long, mode: String): Map<String, Any> {
        require(mode in setOf("ai", "webplus", "web")) { "Unsupported WTR-LAB translation mode" }
        return linkedMapOf(
            "translate" to mode,
            "language" to "en",
            "raw_id" to rawId,
            "chapter_no" to chapterNo,
            "retry" to false,
            "force_retry" to false
        )
    }
}
