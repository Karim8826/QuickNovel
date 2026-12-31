package com.lagradost.quicknovel.providers

import org.junit.Assert.assertEquals
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.Assert.assertTrue
import org.junit.Test

class AliceSWReaderExtractionTest {
    @Test
    fun authenticatedWebsiteFallbackInjectsSavedAccessTokenBeforeReload() {
        val script = AliceSWProvider.websiteAuthBootstrapScript("header.payload.signature")
        assertTrue(script.contains("localStorage.setItem"))
        assertTrue(script.contains("header.payload.signature"))
        assertTrue(script.contains("window.location.reload()"))
        assertEquals("", AliceSWProvider.websiteAuthBootstrapScript(null))
    }

    @Test
    fun guestPreviewLimitIsRecognizedExplicitly() {
        assertTrue(AliceSWProvider.isGuestLoginRequired(401, "GUEST_LOGIN_REQUIRED"))
        assertTrue(!AliceSWProvider.isGuestLoginRequired(401, "INVALID_TOKEN"))
        assertTrue(!AliceSWProvider.isGuestLoginRequired(403, "CHAPTER_LOCKED"))
    }

    @Test
    fun extractsParagraphsFromClientRenderedChapterContainer() {
        val html = """
            <html><body>
              <header><p>Navigation text that must not be included in the chapter.</p></header>
              <main>
                <div class="chapter-content">
                  <p>First chapter paragraph with enough text to be meaningful.</p>
                  <div data-line="2"><span>Second chapter paragraph rendered as a line block.</span></div>
                </div>
              </main>
              <footer><p>Footer text that must not be included.</p></footer>
            </body></html>
        """.trimIndent()

        val result = AliceSWProvider.extractWebsiteChapterContent(html)

        assertTrue(result.contains("First chapter paragraph"))
        assertTrue(result.contains("Second chapter paragraph"))
        assertTrue(!result.contains("Navigation text"))
        assertTrue(!result.contains("Footer text"))
    }

    @Test
    fun supportsArticleParagraphMarkupWhenNoNamedChapterContainerExists() {
        val html = """
            <html><body>
              <article>
                <p>Article paragraph one with meaningful chapter content.</p>
                <p>Article paragraph two with more meaningful chapter content.</p>
              </article>
            </body></html>
        """.trimIndent()

        val result = AliceSWProvider.extractWebsiteChapterContent(html)

        assertEquals(2, Regex("<p").findAll(result).count())
        assertTrue(result.contains("Article paragraph two"))
    }

    @Test
    fun detectsExplicitSignInAndUnlockGates() {
        assertTrue(AliceSWProvider.isWebsiteAccessGate("Please log in to read this chapter."))
        assertTrue(AliceSWProvider.isWebsiteAccessGate("请登录后阅读本章"))
        assertTrue(!AliceSWProvider.isWebsiteAccessGate("The hero entered the palace."))
    }

    @Test(expected = com.lagradost.quicknovel.ErrorLoadingException::class)
    fun rejectsAnAppShellWithoutChapterText() {
        AliceSWProvider.extractWebsiteChapterContent(
            "<html><body><main><div id=\"__next\"></div></main></body></html>"
        )
    }
    @Test
    fun authenticated401UsesWebsiteFallbackWithCurrentSession() {
        assertTrue(AliceSWProvider.shouldTryWebsiteFallback(401, true, true, false, false))
    }

    @Test
    fun unauthenticated401RemainsAGuestLoginError() {
        assertTrue(!AliceSWProvider.shouldTryWebsiteFallback(401, false, true, false, false))
    }

    @Test
    fun authenticatedCannotReadResponseUsesWebsiteFallback() {
        assertTrue(AliceSWProvider.shouldTryWebsiteFallback(200, true, false, true, false))
    }

    @Test
    fun emptySuccessfulApiResponseUsesWebsiteFallback() {
        assertTrue(AliceSWProvider.shouldTryWebsiteFallback(200, false, false, false, false))
    }

    @Test
    fun readerTicketForbiddenResponseUsesWebsiteFallback() {
        assertTrue(AliceSWProvider.shouldTryWebsiteFallback(403, false, false, false, false))
    }
    @Test
    fun aiEpubExtractionUsesChapterContainerAndExcludesPageChrome() {
        val html = """
            <html><body>
              <header><p>Navigation must never be translated as novel content.</p></header>
              <main><div class="chapter-content">
                <p>First actual chapter paragraph with meaningful content.</p>
                <div data-line="2">Second actual chapter paragraph with meaningful content.</div>
              </div></main>
              <footer><p>Footer recommendation must never be translated.</p></footer>
            </body></html>
        """.trimIndent()
        val result = AliceSWProvider.extractExportChapterParagraphs(html)
        assertEquals(2, result.size)
        assertTrue(result.any { it.contains("First actual chapter") })
        assertTrue(result.any { it.contains("Second actual chapter") })
        assertTrue(result.none { it.contains("Navigation") || it.contains("Footer") })
    }

    @Test(expected = com.lagradost.quicknovel.ErrorLoadingException::class)
    fun aiEpubExtractionRejectsApplicationShellWithoutChapterText() {
        AliceSWProvider.extractExportChapterParagraphs("<html><body><main><div id='__next'></div></main></body></html>")
    }

    @Test
    fun currentCatalogueResponseSupportsWrappedBooksAndKeepsChineseTitleWhenTranslationFails() {
        val payload = ObjectMapper().readTree(
            """{"data":{"items":[{"id":123,"book_no":830887,"title":"中文书名"}]}}"""
        )
        val books = AliceSWProvider.run { payload.listFromResponse() }
        assertEquals(1, books.size)
        assertEquals("123", AliceSWProvider.bookId(books.first()))
        assertEquals("830887", AliceSWProvider.bookNumber(books.first()))
        assertEquals("中文书名", AliceSWProvider.catalogueTitle(books.first(), emptyMap()))
    }

    @Test
    fun currentCatalogueSupportsNestedBookSearchResults() {
        val payload = ObjectMapper().readTree(
            """{"data":{"items":[{"book_id":321,"book":{"id":321,"book_no":98765,"title":"Nested title"}}]}}"""
        )
        val item = AliceSWProvider.run { payload.listFromResponse() }.single()
        assertEquals("321", AliceSWProvider.bookId(item))
        assertEquals("98765", AliceSWProvider.bookNumber(item))
        assertEquals("Nested title", AliceSWProvider.catalogueTitle(item, emptyMap()))
    }

    @Test
    fun publicBookUrlUsesCurrentBooksRouteAndBookNumber() {
        assertEquals(
            "https://alicesw5.homes/books/830887",
            AliceSWProvider.publicBookUrl("https://alicesw5.homes/api/v1/books/123?website_book_no=830887")
        )
        assertEquals(
            "https://alicesw5.homes/books/830887",
            AliceSWProvider.publicBookUrl("https://alicesw5.homes/books/830887")
        )
    }
}
