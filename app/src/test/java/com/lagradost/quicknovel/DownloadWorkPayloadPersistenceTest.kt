package com.lagradost.quicknovel

import com.lagradost.quicknovel.downloader.BookDownloadPackage
import java.util.BitSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadWorkPayloadPersistenceTest {
    @Test
    fun selectedChapterBitsSurviveWorkPayloadConversion() {
        val selected = BitSet().apply {
            set(0)
            set(3)
            set(129)
        }

        val persisted = BookDownloadPackage.Chapters(selected).toPersistedWorkPackage()
        val restored = persisted.toBookDownloadPackage() as BookDownloadPackage.Chapters

        assertEquals(selected, restored.set)
    }

    @Test
    fun downloadPayloadCanBeSerializedForDurableWorkerInput() {
        val payload = PersistedBookDownloadPayload(
            response = PersistedBookResponse(
                id = 42,
                url = "https://example.test/novel/42",
                name = "Test Novel",
                apiName = "TestApi",
                author = "Test Author",
                totalChapters = 120,
                timeOfCached = 1_700_000_000_000L,
            ),
            bookPackage = BookDownloadPackage.AfterOffset(50).toPersistedWorkPackage(),
        )

        val json = DataStore.mapper.writeValueAsString(payload)
        assertTrue(json.toByteArray(Charsets.UTF_8).size <= 9 * 1024)

        val restored = DataStore.mapper.readValue(json, PersistedBookDownloadPayload::class.java)
        assertEquals(payload, restored)
        assertEquals(BookDownloadPackage.AfterOffset(50), restored.bookPackage.toBookDownloadPackage())
    }
}
