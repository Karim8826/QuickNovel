package com.lagradost.quicknovel.downloader

import android.content.Context
import android.graphics.Bitmap
import androidx.core.util.AtomicFile
import com.lagradost.quicknovel.BaseApplication.Companion.setKey
import com.lagradost.quicknovel.DOWNLOAD_OFFSET
import com.lagradost.quicknovel.DOWNLOAD_TOTAL
import com.lagradost.quicknovel.QuickBook
import com.lagradost.quicknovel.BookDownloader2Helper
import com.lagradost.quicknovel.ui.common.ImmutableSearchResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.ag2s.epublib.domain.MediaTypes
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.epub.EpubWriter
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

    /** Escape text nodes using XML's built-in entities only (not HTML-only named entities). */
    private fun escapeXmlText(value: String): String = buildString(value.length) {
        value.forEach { character ->
            when {
                character == '&' -> append("&amp;")
                character == '<' -> append("&lt;")
                character == '>' -> append("&gt;")
                character == '\u0000' || (character < ' ' && character != '\t' && character != '\n' && character != '\r') -> Unit
                else -> append(character)
            }
        }
    }

    /** Commit a complete file only after its bytes have been written and synced. */
    private inline fun writeAtomically(file: File, write: (FileOutputStream) -> Unit) {
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        try {
            output = atomicFile.startWrite()
            write(output)
            atomicFile.finishWrite(output)
            output = null
        } catch (error: Throwable) {
            output?.let { stream -> runCatching { atomicFile.failWrite(stream) } }
            throw error
        }
    }

    suspend fun saveTranslatedChapter(
        context: Context,
        book: QuickBook,
        chapterIndex: Int,
        translatedParagraphs: List<String>,
        poster: Bitmap?,
    ) = withContext(Dispatchers.IO) {
        require(chapterIndex >= 0) { "Invalid chapter index" }
        require(translatedParagraphs.any { it.isNotBlank() }) { "Empty translated chapter" }
        val sourceUrl = book.data.meta.sourceUrl?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("The source URL is unavailable for this streamed book.")

        val id = book.id
        bookLocks.getOrPut(id) { Mutex() }.withLock {
            // Coordinate with the native delete path so it cannot remove this directory
            // while a translated chapter or replacement EPUB is being committed.
            BookFiles.readDeleteFileLock.withLock {
            val files = BookFileHandle(
                apiName = book.data.meta.apiName,
                author = book.data.meta.author,
                name = book.data.meta.name,
                fileDir = context.filesDir,
                cacheDir = context.cacheDir,
            )
            check(files.id == id) { "Streamed book ID does not match its persistent download path." }
            val directory = files.directoryFile()
            check(directory.exists() || directory.mkdirs()) { "Unable to create translated book directory." }

            val title = book.data.data.getOrNull(chapterIndex)?.name
                ?.replace('\n', ' ')?.replace('\r', ' ')?.trim()
                ?.takeIf { it.isNotBlank() } ?: "Chapter ${chapterIndex + 1}"
            val body = translatedParagraphs
                .filter { it.isNotBlank() }
                .joinToString("\n") { paragraph ->
                    "<p>${escapeXmlText(paragraph)}</p>"
                }
            check(body.isNotBlank()) { "The translated chapter contains no readable text." }

            val chapterFile = File(directory, "ai_translated_${chapterIndex}.txt")
            writeAtomically(chapterFile) { output ->
                output.write("$title\n$body".toByteArray(Charsets.UTF_8))
                output.flush()
            }

            val posterFile = files.posterFile()
            if (poster != null && (!posterFile.exists() || posterFile.length() == 0L)) {
                // A cover is optional; a failed image encode must not discard valid chapter text.
                runCatching {
                    writeAtomically(posterFile) { output ->
                        check(poster.compress(Bitmap.CompressFormat.JPEG, 88, output)) {
                            "Unable to encode the streamed book cover."
                        }
                        output.flush()
                    }
                }.onFailure {
                    if (posterFile.exists() && posterFile.length() == 0L) posterFile.delete()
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

            val savedChapters = translatedFiles.map { (index, file) ->
                val text = file.readText(Charsets.UTF_8)
                val split = text.indexOf('\n')
                check(split > 0 && split < text.lastIndex) {
                    "Saved translated chapter $index is incomplete."
                }
                val chapterTitle = text.substring(0, split)
                val html = text.substring(split + 1)
                check(html.isNotBlank()) { "Saved translated chapter $index is empty." }
                Triple(index, chapterTitle, html)
            }

            val epub = BookReader.newBook(response, 0)
            val cover = files.posterFile()
            if (cover.exists() && cover.length() > 0L) {
                epub.coverImage = Resource(
                    BookDownloader2Helper.getSafeByteArray(cover.readBytes()),
                    cover.name
                )
            }
            epub.addResource(BookReader.getGeneralCSStyleForEPUBs())
            savedChapters.forEach { (index, chapterTitle, html) ->
                // packageAsXHtml inserts the title as raw XML text; escape it first.
                val safeTitle = escapeXmlText(chapterTitle)
                val resource = Resource(
                    "ai_chapter_$index",
                    BookReader.packageAsXHtml(safeTitle, html).toByteArray(Charsets.UTF_8),
                    "ai_chapter_$index.xhtml",
                    MediaTypes.XHTML,
                )
                epub.addSection(chapterTitle, resource)
            }
            check(epub.spine.spineReferences.size == savedChapters.size) {
                "The translated EPUB is missing one or more saved chapters."
            }

            val localEpub = File(files.directoryFile(), "ai_${files.localEpubFile().name}")
            writeAtomically(localEpub) { output ->
                EpubWriter().write(epub, output)
                output.flush()
            }

            val now = System.currentTimeMillis()
            // BookState.setup restores the chapter total from this key, not from DownloadData.
            setKey(DOWNLOAD_TOTAL, id.toString(), book.data.data.size)
            setKey(DOWNLOAD_OFFSET, id.toString(), 0)
            BookFiles.updatePersistentData(
                response = response,
                id = id,
                timeOfChapterDownloaded = now,
                timeOfCached = now,
            )
            ImmutableSearchResponse.setEpubSize(id, savedChapters.size)
            BookState.setup(context).join()
            BookState.updateState(id, notify = false) {
                copy(
                    visualTotalChapters = book.data.data.size,
                    epubSize = savedChapters.size,
                    timeOfCached = now,
                    timeOfChapterDownloaded = now,
                )
            }
            }
        }
    }
}
