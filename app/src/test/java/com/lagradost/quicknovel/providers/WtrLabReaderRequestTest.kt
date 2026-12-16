package com.lagradost.quicknovel.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WtrLabReaderRequestTest {
    @Test
    fun sendsNumericIdentifiersAndBooleanFlagsWithoutExtraFields() {
        val request = WtrLabReaderRequest.create(987654321L, 42L, 123456789L, "webplus")

        assertEquals(setOf("translate", "language", "raw_id", "chapter_no", "chapter_id", "retry", "force_retry"), request.keys)
        assertEquals("webplus", request["translate"])
        assertEquals("en", request["language"])
        assertTrue(request["raw_id"] is Long)
        assertTrue(request["chapter_no"] is Long)
        assertTrue(request["chapter_id"] is Long)
        assertEquals(987654321L, request["raw_id"])
        assertEquals(42L, request["chapter_no"])
        assertEquals(123456789L, request["chapter_id"])
        assertFalse(request["retry"] as Boolean)
        assertFalse(request["force_retry"] as Boolean)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownTranslationModes() {
        WtrLabReaderRequest.create(1L, 1L, 1L, "custom")
    }
}
