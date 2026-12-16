package com.lagradost.quicknovel.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WtrLabEncryptionKeyTest {
    @Test
    fun exposesTheCurrentSiteKeyAsTheFastPath() {
        assertEquals("IJAFUUxjM25hyzL2AZrn0wl7cESED6Ru", WtrLabEncryptionKey.DEFAULT_KEY)
    }

    @Test
    fun extractsThe32CharacterKeyFromTheWebsiteBundle() {
        val key = "12345678901234567890123456789012"
        val script = """(()=>{const k=TextEncoder().encode("$key");return k;})()"""

        assertEquals(key, WtrLabEncryptionKey.extract(script))
    }

    @Test
    fun ignoresScriptsWithoutTheKeyMarker() {
        assertNull(WtrLabEncryptionKey.extract("const key = 'not-the-runtime-key';"))
    }

    @Test
    fun rejectsTruncatedKeysButUsesFirst32CharactersOfLongerLiterals() {
        assertNull(WtrLabEncryptionKey.extract("""TextEncoder().encode("short")"""))
        assertEquals(
            "12345678901234567890123456789012",
            WtrLabEncryptionKey.extract("""TextEncoder().encode("12345678901234567890123456789012-extra")""")
        )
    }
}
