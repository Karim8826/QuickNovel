package com.lagradost.quicknovel.providers

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WtrLabSearchPaginationTest {
    @Test
    fun buildsNumberedNovelFinderPagesUsingCurrentQueryParameter() {
        assertEquals(
            "https://wtr-lab.com/en/novel-finder?text=Naruto+Shippuden&page=2",
            WtrLabProvider.searchPageUrl("Naruto Shippuden", 2)
        )
    }

    @Test
    fun prefersLazyLoadedCoverOverPlaceholderSrc() {
        val image = Jsoup.parse(
            """<img src="/placeholder.svg" data-src="https://cdn.example/cover.jpg">"""
        ).selectFirst("img")
        assertEquals(
            "https://cdn.example/cover.jpg",
            WtrLabProvider.imageUrlFromElement(image)
        )
    }

    @Test
    fun ignoresDataUriPlaceholderWhenNoRealCoverExists() {
        val image = Jsoup.parse("""<img src="data:image/gif;base64,AAAA">""")
            .selectFirst("img")
        assertNull(WtrLabProvider.imageUrlFromElement(image))
    }
}
