package com.lagradost.quicknovel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderChapterCachePolicyTest {
    @Test
    fun keepsCurrentChapterAndConfiguredPreloadWindow() {
        assertFalse(ReaderChapterCachePolicy.isOutsideWindow(4, 5, 1, 2))
        assertFalse(ReaderChapterCachePolicy.isOutsideWindow(5, 5, 1, 2))
        assertFalse(ReaderChapterCachePolicy.isOutsideWindow(7, 5, 1, 2))
    }

    @Test
    fun evictsOnlyChaptersOutsideConfiguredWindow() {
        assertEquals(
            listOf(2, 3, 8, 9),
            ReaderChapterCachePolicy.indicesOutsideWindow(
                chapterIndices = listOf(2, 3, 4, 5, 6, 7, 8, 9),
                currentIndex = 5,
                preloadBefore = 1,
                preloadAfter = 2,
            )
        )
    }

    @Test
    fun detectsBothSidesOfWindow() {
        assertTrue(ReaderChapterCachePolicy.isOutsideWindow(3, 5, 1, 2))
        assertTrue(ReaderChapterCachePolicy.isOutsideWindow(8, 5, 1, 2))
    }
}
