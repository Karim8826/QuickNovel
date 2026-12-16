package com.lagradost.quicknovel.providers

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.Assert.assertEquals
import org.junit.Test

class WtrLabContentParsingTest {
    private val mapper = ObjectMapper()

    @Test
    fun readsInlineBodyFromRootLevelResponse() {
        val response = mapper.readTree("""{"body":["First paragraph","Second paragraph"]}""")
        assertEquals("First paragraph\n\nSecond paragraph", WtrLabProvider.bodyFrom(response))
    }

    @Test
    fun readsBodyFromNestedContentResponse() {
        val response = mapper.readTree("""{"data":{"data":{"body":["Paragraph one","Paragraph two"]}}}""")
        assertEquals("Paragraph one\n\nParagraph two", WtrLabProvider.bodyFrom(response.path("data").path("data")))
    }

    @Test
    fun resolvesGlossaryPlaceholdersUsingZeroBasedTermIndexes() {
        val payload = mapper.readTree(
            """{"glossary_data":{"terms":[[["Alice"],"爱丽丝"],[["Dragon King"],"龙王"]]}}"""
        )
        assertEquals(
            "Alice meets Dragon King.",
            WtrLabProvider.resolveGlossaryPlaceholders("※0⛬ meets ※1〓.", payload)
        )
    }

    @Test
    fun leavesUnknownGlossaryPlaceholdersUntouched() {
        val payload = mapper.readTree("""{"glossary_data":{"terms":[[["Alice"],"爱丽丝"]]}}""")
        assertEquals(
            "Alice meets ※8⛬.",
            WtrLabProvider.resolveGlossaryPlaceholders("※0⛬ meets ※8⛬.", payload)
        )
    }
}
