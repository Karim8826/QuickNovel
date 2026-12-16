package com.lagradost.quicknovel.providers

/**
 * WTR-LAB embeds the current AES key in one of the JavaScript bundles loaded by
 * its chapter page. Keep extraction independent from Android so the format can
 * be regression-tested without network or device dependencies.
 */
internal object WtrLabEncryptionKey {
    private const val MARKER = "TextEncoder().encode(" + '"'
    private const val KEY_LENGTH = 32

    // Current WTR-LAB AES-GCM key, independently corroborated by the maintained
    // lightnovel-crawler WTR-LAB adapter. Prefer this fast path to fetching every
    // Next.js bundle on every encrypted chapter; keep bundle extraction as rotation fallback.
    const val DEFAULT_KEY = "IJAFUUxjM25hyzL2AZrn0wl7cESED6Ru"

    fun extract(script: String): String? {
        val markerIndex = script.indexOf(MARKER)
        if (markerIndex < 0) return null

        val keyStart = markerIndex + MARKER.length
        val keyEnd = keyStart + KEY_LENGTH
        if (keyEnd > script.length) return null

        val key = script.substring(keyStart, keyEnd)
        if (key.any { it == '"' || it == '\\' || it == '\n' || it == '\r' }) return null
        // The reference plugin takes the first 32 characters even if the literal is longer.
        return key
    }
}
