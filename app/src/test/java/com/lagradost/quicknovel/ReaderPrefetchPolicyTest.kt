package com.lagradost.quicknovel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPrefetchPolicyTest {
    @Test
    fun openingAtFirstChapterPrefetchesFirstThreeChapters() {
        assertEquals(0..2, ReaderPrefetchPolicy.initialRange(0))
    }

    @Test
    fun reachingChapterTwoStartsPrefetchThroughChapterFour() {
        val window = ReaderPrefetchPolicy.range(index = 1, behind = 1, ahead = 2)
        assertTrue(window.contains(3))
    }

    @Test
    fun prefetchWindowsNeverContainNegativeChapterIndexes() {
        assertEquals(0..2, ReaderPrefetchPolicy.range(index = 0, behind = 1, ahead = 2))
    }
}
