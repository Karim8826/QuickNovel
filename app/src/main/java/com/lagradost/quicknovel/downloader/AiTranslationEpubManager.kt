package com.lagradost.quicknovel.downloader

import android.content.Context
import android.graphics.Bitmap
import com.lagradost.quicknovel.QuickBook
import com.lagradost.quicknovel.BookDownloader2
import com.lagradost.quicknovel.BookDownloader2Helper
import com.lagradost.quicknovel.ui.common.ImmutableSearchResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.ag2s.epublib.domain.MediaTypes
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.epub.EpubWriter
import org.jsoup.nodes.TextNode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Persists completed AI-translated stream chapters and maintains an EPUB in the same
 * app-private location used by the native downloader. It deliberately does not enqueue
 * a source download or overwrite the original streamed chapter cache.
 */
object AiTranslationEpubManager {
    private val bookLocks = ConcurrentHashMap<Int, Mutex>()

    suspend fun saveTranslatedChapter(
        context: Context,
        book: QuickBook,
        chapterIndex: Int,
        translatedParagraphs: List<String>,
        poster: Bitmap?,
    ) = withContext(Dispatchers.IO) {
        require(chapterIndex >= 0) { "Invalid chapter index" }
        require(translatedParagraphs.isNotEmpty()) { "Empty translated chapter" }
        val sourceUrl = book.data.meta.sourceUrl?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("The source URL is unavailable for this streamed book.")

        val id = book.id
        bookLocks.getOrPut(id) { Mutex() }.withLock {
            val files = BookFileHandle(
                apiName = book.data.meta.apiName,
                author = book.data.meta.author,
                name = book.data.meta.name,
                fileDir = context.filesDir,
                cacheDir = context.cacheDir,
            )
            val directory = files.directoryFile()
            check(directory.exists() || directory.mkdirs()) { "Unable to create translated book directory." }

            val title = book.data.data.getOrNull(chapterIndex)?.name
                ?.replace('\n', ' ')?.replace('\r', ' ')?.trim()
                ?.takeIf { it.isNotBlank() } ?: "Chapter ${chapterIndex + 1}"
            val body = translatedParagraphs
                .filter { it.isNotBlank() }
                .joinToString("\n") { paragraph ->
                    "<p>${TextNode(paragraph).outerHtml()}</p>"
                }
            check(body.isNotBlank()) { "The translated chapter contains no readable text." }

            val chapterFile = File(directory, "ai_translated_${chapterIndex}.txt")
            val chapterTemp = File(directory, "ai_translated_${chapterIndex}.tmp")
            chapterTemp.writeText("$title\n$body", Charsets.UTF_8)
            if (chapterFile.exists() && !chapterFile.delete()) {
                chapterTemp.delete()
                throw IllegalStateException("Unable to replace the previous translated chapter.")
            }
            if (!chapterTemp.renameTo(chapterFile)) {
                chapterTemp.delete()
                throw IllegalStateException("Unable to persist the translated chapter.")
            }

            if (poster != null && !files.posterFile().exists()) {
                FileOutputStream(files.posterFile()).use { output ->
                    poster.compress(Bitmap.CompressFormat.JPEG, 88, output)
                    output.flush()
                }
            }

            val response = ImmutableSearchResponse(
                name = book.data.meta.name,
                apiName = book.data.meta.apiName,
                author = book.data.meta.author,
                url = sourceUrl,
                posterUrl = book.data.poster,
                id = id,
                visualTotalChapters = book.data.data.size,
                timeOfCached = System.currentTimeMillis(),
                lastChaptersRead = 0,
                chaptersRead = null,
            )

            val translatedFiles = directory.listFiles()
                ?.mapNotNull { file ->
                    val match = Regex("^ai_translated_(\\d+)\\.txt$").matchEntire(file.name)
                        ?: return@mapNotNull null
                    match.groupValues[1].toIntOrNull()?.let { it to file }
                }
                ?.sortedBy { it.first }
                .orEmpty()
            check(translatedFiles.isNotEmpty()) { "No translated chapters were saved." }

            val epub = BookReader.newBook(response, 0)
            poster?.let {
                val cover = files.posterFile()
                if (cover.exists()) {
                    epub.coverImage = Resource(BookDownloader2Helper.getSafeByteArray(cover.readBytes()), cover.name)
                }
            }
            epub.addResource(BookReader.getGeneralCSStyleForEPUBs())
            translatedFiles.forEach { (index, file) ->
                val text = file.readText(Charsets.UTF_8)
                val split = text.indexOf('\n')
                if (split <= 0 || split == text.lastIndex) return@forEach
                val chapterTitle = text.substring(0, split)
                val html = text.substring(split + 1)
                val resource = Resource(
                    "ai_chapter_$index",
                    BookReader.packageAsXHtml(chapterTitle, html).toByteArray(Charsets.UTF_8),
                    "ai_chapter_$index.xhtml",
                    MediaTypes.XHTML,
                )
                epub.addSection(chapterTitle, resource)
            }
            check(epub.spine.spineReferences.isNotEmpty()) { "The translated EPUB has no chapters." }

            val localEpub = files.localEpubFile()
            val temporaryEpub = File(directory, "${BookDownloader2.LOCAL_EPUB}.tmp")
            try {
                FileOutputStream(temporaryEpub).use { output ->
                    EpubWriter().write(epub, output)
                    output.flush()
                    output.fd.sync()
                }
                if (localEpub.exists() && !localEpub.delete()) {
                    throw IllegalStateException("Unable to replace the previous translated EPUB.")
                }
                if (!temporaryEpub.renameTo(localEpub)) {
                    throw IllegalStateException("Unable to finalize the translated EPUB.")
                }
            } finally {
                if (temporaryEpub.exists()) temporaryEpub.delete()
            }

            val now = System.currentTimeMillis()
            BookFiles.updatePersistentData(
                response = response,
                id = id,
                timeOfChapterDownloaded = now,
                timeOfCached = now,
            )
            ImmutableSearchResponse.setEpubSize(id, translatedFiles.size)
            BookState.setup(context).join()
            BookState.updateState(id, notify = false) {
                copy(
                    epubSize = translatedFiles.size,
                    timeOfCached = now,
                    timeOfChapterDownloaded = now,
                )
            }
        }
    }
}
