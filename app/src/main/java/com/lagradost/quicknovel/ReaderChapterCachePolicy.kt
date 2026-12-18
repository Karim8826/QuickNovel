package com.lagradost.quicknovel

/**
 * Selects parsed chapter entries that are outside the reader's active preload window.
 * Raw chapter content is stored by the book/file layer and can be parsed again on demand.
 */
internal object ReaderChapterCachePolicy {
    fun isOutsideWindow(
        chapterIndex: Int,
        currentIndex: Int,
        preloadBefore: Int,
        preloadAfter: Int,
    ): Boolean {
        return chapterIndex < currentIndex - preloadBefore ||
            chapterIndex > currentIndex + preloadAfter
    }

    fun indicesOutsideWindow(
        chapterIndices: Iterable<Int>,
        currentIndex: Int,
        preloadBefore: Int,
        preloadAfter: Int,
    ): List<Int> {
        return chapterIndices.filter { index ->
            isOutsideWindow(index, currentIndex, preloadBefore, preloadAfter)
        }
    }
}
