package com.lagradost.quicknovel

/**
 * Reader chapter windows. The initial window includes the current chapter and two chapters
 * ahead; scrolling keeps the configured look-behind/look-ahead window.
 */
internal object ReaderPrefetchPolicy {
    private const val INITIAL_BEHIND = 1
    private const val INITIAL_AHEAD = 2

    fun initialRange(index: Int): IntRange = range(index, INITIAL_BEHIND, INITIAL_AHEAD)

    fun range(index: Int, behind: Int, ahead: Int): IntRange {
        val first = (index - behind).coerceAtLeast(0)
        val last = (index + ahead).coerceAtLeast(first)
        return first..last
    }
}
