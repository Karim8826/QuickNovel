package com.lagradost.quicknovel.downloader

import android.content.Context
import android.graphics.Bitmap
import androidx.core.util.AtomicFile
import com.lagradost.quicknovel.BaseApplication.Companion.setKey
import com.lagradost.quicknovel.BookDownloader2Helper
import com.lagradost.quicknovel.BookDownloader2Helper.AI_IMPORT_SOURCE
import com.lagradost.quicknovel.DOWNLOAD_OFFSET
import com.lagradost.quicknovel.DOWNLOAD_TOTAL
import com.lagradost.quicknovel.QuickBook
import com.lagradost.quicknovel.providers.AliceSWExportBook
import com.lagradost.quicknovel.util.translation.ai.AiTranslationIntegrity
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
import java.util.BitSet
import java.util.concurrent.ConcurrentHashMap

/** Separate AI EPUB identity; native AliceSW downloads are never overwritten. */
object AiTranslationEpubManager {
    private val bookLocks = ConcurrentHashMap<Int, Mutex>()
    private val translatedChapterFilePattern = Regex("^ai_translated_(\\d+)\\.txt$")

    private data class SavedChapter(val index: Int, val title: String, val html: String)

    private fun files(context: Context, name: String, author: String?) = BookFileHandle(
        apiName = AI_IMPORT_SOURCE,
        author = author,
        name = name,
        fileDir = context.filesDir,
        cacheDir = context.cacheDir
    )

    /** Copy checkpoints written by the previous version from the AliceSW cache into the
     * dedicated AI EPUB identity. The original native download files are left untouched. */
    private fun migrateLegacyChapters(
        context: Context,
        name: String,
        author: String?,
        target: BookFileHandle
    ) {
        val legacy = BookFileHandle(
            apiName = "AliceSW",
            author = author,
            name = name,
            fileDir = context.filesDir,
            cacheDir = context.cacheDir
        )
        val legacyDirectory = legacy.directoryFile()
        if (!legacyDirectory.isDirectory) return
        val targetDirectory = target.directoryFile()
        check(targetDirectory.exists() || targetDirectory.mkdirs()) {
            "Unable to create the AI EPUB directory."
        }
        // Migration is performed from hasTranslatedChapter(), which runs once per
        // selected chapter. Without a durable marker this would repeatedly scan and
        // reread every legacy checkpoint, producing quadratic I/O for large books.
        val migrationMarker = File(targetDirectory, ".ai_epub_legacy_migration_complete")
        if (migrationMarker.isFile) return
        legacyDirectory.listFiles()?.forEach { source ->
            if (!Regex("^ai_translated_(\\d+)\\.txt$").matches(source.name)) return@forEach
            val sourceContent = runCatching { source.readText(Charsets.UTF_8) }.getOrNull()
                ?: return@forEach
            if (!AiEpubCheckpointValidator.isValid(sourceContent)) return@forEach

            val destination = File(targetDirectory, source.name)
            if (destination.exists() && !runCatching {
                    AiEpubCheckpointValidator.isValid(destination.readText(Charsets.UTF_8))
                }.getOrDefault(false)
            ) {
                // A previous interrupted non-atomic migration may have left a truncated file.
                destination.delete()
            }
            if (!destination.exists()) {
                writeAtomically(destination) { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                    output.flush()
                }
                check(AiEpubCheckpointValidator.isValid(destination.readText(Charsets.UTF_8))) {
                    "A legacy AI chapter checkpoint failed validation after migration."
                }
            }
        }
        val oldPoster = legacy.posterFile()
        val newPoster = target.posterFile()
        if (newPoster.exists() && newPoster.length() <= 0L) newPoster.delete()
        if (oldPoster.isFile && oldPoster.length() > 0L && !newPoster.exists()) {
            writeAtomically(newPoster) { output ->
                oldPoster.inputStream().use { input -> input.copyTo(output) }
                output.flush()
            }
        }
        // Write the marker last: if any copy fails, the next worker run retries
        // migration instead of treating a partially copied legacy directory as done.
        writeAtomically(migrationMarker) { output ->
            output.write("complete".toByteArray(Charsets.UTF_8))
            output.flush()
        }
    }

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

    private suspend fun saveChapterFile(
        context: Context,
        name: String,
        author: String?,
        chapterIndex: Int,
        chapterTitle: String,
        translatedParagraphs: List<String>,
        poster: Bitmap? = null
    ) = withContext(Dispatchers.IO) {
        require(chapterIndex >= 0) { "Invalid chapter index" }
        require(translatedParagraphs.any { it.isNotBlank() }) { "Empty translated chapter" }
        val handle = files(context, name, author)
        bookLocks.getOrPut(handle.id) { Mutex() }.withLock {
            BookFiles.readDeleteFileLock.withLock {
                val directory = handle.directoryFile()
                check(directory.exists() || directory.mkdirs()) { "Unable to create AI EPUB directory." }
                migrateLegacyChapters(context, name, author, handle)
                val safeTitle = chapterTitle.replace('\n', ' ').replace('\r', ' ').trim()
                    .ifBlank { "Chapter ${chapterIndex + 1}" }
                check(!AiTranslationIntegrity.containsObviousUntranslatedCjk(safeTitle)) {
                    "The translated chapter title still contains untranslated Chinese text."
                }
                check(translatedParagraphs.none { AiTranslationIntegrity.containsObviousUntranslatedCjk(it) }) {
                    "The translated chapter still contains untranslated Chinese text."
                }
                val body = translatedParagraphs.filter { it.isNotBlank() }
                    .joinToString("\n") { "<p>${escapeXmlText(it)}</p>" }
                check(body.isNotBlank()) { "The translated chapter contains no readable text." }
                val chapterFile = File(directory, "ai_translated_${chapterIndex}.txt")
                writeAtomically(chapterFile) { output ->
                    output.write("$safeTitle\n$body".toByteArray(Charsets.UTF_8))
                    output.flush()
                }
                val posterFile = handle.posterFile()
                if (poster != null && (!posterFile.exists() || posterFile.length() == 0L)) {
                    runCatching {
                        writeAtomically(posterFile) { output ->
                            check(poster.compress(Bitmap.CompressFormat.JPEG, 88, output)) {
                                "Unable to encode the AI EPUB cover."
                            }
                            output.flush()
                        }
                    }.onFailure {
                        if (posterFile.exists() && posterFile.length() == 0L) posterFile.delete()
                    }
                }
            }
        }
    }

    /** Existing reader path: persist the chapter and immediately refresh its AI EPUB. */
    suspend fun saveTranslatedChapter(
        context: Context,
        book: QuickBook,
        chapterIndex: Int,
        translatedParagraphs: List<String>,
        poster: Bitmap?,
    ) {
        require(book.data.meta.apiName == "AliceSW") {
            "AI EPUB downloads are only supported for AliceSW novels."
        }
        val sourceUrl = book.data.meta.sourceUrl?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("The source URL is unavailable for this streamed book.")
        val title = book.data.data.getOrNull(chapterIndex)?.name
            ?.replace('\n', ' ')?.replace('\r', ' ')?.trim()
            ?.takeIf { it.isNotBlank() } ?: "Chapter ${chapterIndex + 1}"
        saveChapterFile(
            context, book.data.meta.name, book.data.meta.author,
            chapterIndex, title, translatedParagraphs, poster
        )
        finalizeAiEpub(
            context, book.data.meta.name, book.data.meta.author,
            sourceUrl, book.data.poster, null, book.data.data.size
        )
    }

    /** Save the public AliceSW cover independently so retries with all chapters checkpointed retain it. */
    suspend fun saveExportCover(
        context: Context,
        book: AliceSWExportBook,
        poster: Bitmap
    ) = withContext(Dispatchers.IO) {
        val handle = files(context, book.title, book.author)
        bookLocks.getOrPut(handle.id) { Mutex() }.withLock {
            BookFiles.readDeleteFileLock.withLock {
                val directory = handle.directoryFile()
                check(directory.exists() || directory.mkdirs()) { "Unable to create AI EPUB directory." }
                migrateLegacyChapters(context, book.title, book.author, handle)
                val coverFile = handle.posterFile()
                if (!coverFile.isFile || coverFile.length() <= 0L) {
                    writeAtomically(coverFile) { output ->
                        check(poster.compress(Bitmap.CompressFormat.JPEG, 88, output)) {
                            "Unable to encode the AliceSW cover image."
                        }
                        output.flush()
                    }
                }
            }
        }
    }

    suspend fun hasExportCover(context: Context, book: AliceSWExportBook): Boolean =
        withContext(Dispatchers.IO) {
            val handle = files(context, book.title, book.author)
            bookLocks.getOrPut(handle.id) { Mutex() }.withLock {
                BookFiles.readDeleteFileLock.withLock {
                    migrateLegacyChapters(context, book.title, book.author, handle)
                    handle.posterFile().let { it.isFile && it.length() > 0L }
                }
            }
        }

    /** Batch worker checkpoint: save text now, build the EPUB once the selected range is complete. */
    suspend fun saveExportTranslatedChapter(
        context: Context,
        book: AliceSWExportBook,
        sourceUrl: String,
        chapterIndex: Int,
        chapterTitle: String,
        translatedParagraphs: List<String>
    ) {
        saveChapterFile(
            context, book.title, book.author,
            chapterIndex, chapterTitle, translatedParagraphs
        )
    }

    suspend fun hasTranslatedChapter(
        context: Context,
        book: AliceSWExportBook,
        chapterIndex: Int
    ): Boolean = withContext(Dispatchers.IO) {
        val handle = files(context, book.title, book.author)
        bookLocks.getOrPut(handle.id) { Mutex() }.withLock {
            BookFiles.readDeleteFileLock.withLock {
                migrateLegacyChapters(context, book.title, book.author, handle)
                val chapter = File(handle.directoryFile(), "ai_translated_${chapterIndex}.txt")
                if (!chapter.isFile || chapter.length() <= 0L) return@withLock false
                runCatching {
                    AiEpubCheckpointValidator.isValid(chapter.readText(Charsets.UTF_8))
                }.getOrDefault(false)
            }
        }
    }

    /** True when at least one valid translated chapter checkpoint exists for this book. */
    suspend fun hasAnyTranslatedChapter(context: Context, book: AliceSWExportBook): Boolean =
        withContext(Dispatchers.IO) {
            val handle = files(context, book.title, book.author)
            bookLocks.getOrPut(handle.id) { Mutex() }.withLock {
                BookFiles.readDeleteFileLock.withLock {
                    migrateLegacyChapters(context, book.title, book.author, handle)
                    handle.directoryFile().listFiles()?.any { file ->
                        file.isFile &&
                            translatedChapterFilePattern.matches(file.name) &&
                            runCatching {
                                AiEpubCheckpointValidator.isValid(file.readText(Charsets.UTF_8))
                            }.getOrDefault(false)
                    } == true
                }
            }
        }

    suspend fun finalizeExport(context: Context, book: AliceSWExportBook, sourceUrl: String) {
        finalizeAiEpub(
            context, book.title, book.author, sourceUrl, book.posterUrl,
            book.description, book.chapters.size
        )
    }

    private suspend fun finalizeAiEpub(
        context: Context,
        name: String,
        author: String?,
        sourceUrl: String,
        posterUrl: String?,
        description: String?,
        totalSourceChapters: Int? = null
    ) = withContext(Dispatchers.IO) {
        val handle = files(context, name, author)
        bookLocks.getOrPut(handle.id) { Mutex() }.withLock {
            BookFiles.readDeleteFileLock.withLock {
                migrateLegacyChapters(context, name, author, handle)
                val translatedFiles = handle.directoryFile().listFiles()
                    ?.mapNotNull { file ->
                        val match = translatedChapterFilePattern.matchEntire(file.name)
                            ?: return@mapNotNull null
                        val index = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                            ?: return@mapNotNull null
                        if (!AiEpubCheckpointValidator.isValid(text)) return@mapNotNull null
                        Triple(index, file, text)
                    }
                    ?.sortedBy { it.first }
                    .orEmpty()
                check(translatedFiles.isNotEmpty()) { "No valid translated chapters have been saved yet." }
                val savedChapters = translatedFiles.map { (index, _, text) ->
                    val split = text.indexOf('\n')
                    check(split > 0 && split < text.lastIndex) { "Saved translated chapter ${index + 1} is incomplete." }
                    val chapterTitle = text.substring(0, split)
                    val html = text.substring(split + 1)
                    check(html.isNotBlank()) { "Saved translated chapter ${index + 1} is empty." }
                    SavedChapter(index, chapterTitle, html)
                }
                // The EPUB contains every valid saved checkpoint, in original AliceSW order.
                // Keep source chapter positions separate from the number of EPUB sections.
                val sourceChapterCount = maxOf(
                    totalSourceChapters ?: 0,
                    (savedChapters.maxOfOrNull { it.index } ?: -1) + 1
                )
                val savedChapterCount = savedChapters.size
                val now = System.currentTimeMillis()
                val response = ImmutableSearchResponse(
                    name = name,
                    apiName = AI_IMPORT_SOURCE,
                    author = author,
                    url = sourceUrl,
                    posterUrl = posterUrl,
                    synopsis = description,
                    id = handle.id,
                    visualTotalChapters = sourceChapterCount,
                    timeOfCached = now,
                    timeOfChapterDownloaded = now,
                    lastChaptersRead = 0,
                    chaptersRead = null
                )
                val epub = BookReader.newBook(response, 0)
                val cover = handle.posterFile()
                if (cover.exists() && cover.length() > 0L) {
                    epub.coverImage = Resource(
                        BookDownloader2Helper.getSafeByteArray(cover.readBytes()),
                        cover.name
                    )
                }
                epub.addResource(BookReader.getGeneralCSStyleForEPUBs())
                savedChapters.forEach { chapter ->
                    val safeTitle = escapeXmlText(chapter.title)
                    val resource = Resource(
                        "ai_chapter_${chapter.index}",
                        BookReader.packageAsXHtml(safeTitle, chapter.html).toByteArray(Charsets.UTF_8),
                        "ai_chapter_${chapter.index}.xhtml",
                        MediaTypes.XHTML
                    )
                    epub.addSection(chapter.title, resource)
                }
                check(epub.spine.spineReferences.size == savedChapters.size) {
                    "The AI EPUB is missing one or more saved chapters."
                }
                writeAtomically(handle.localEpubFile()) { output ->
                    EpubWriter().write(epub, output)
                    output.flush()
                }

                // Preserve source positions for custom exports such as chapters 51-100.
                val downloaded = BitSet().apply { savedChapters.forEach { set(it.index) } }
                setKey(DOWNLOAD_TOTAL, handle.id.toString(), sourceChapterCount)
                setKey(DOWNLOAD_OFFSET, handle.id.toString(), 0)
                BookFiles.updatePersistentData(response, handle.id, now, now)
                ImmutableSearchResponse.setEpubSize(handle.id, savedChapters.size)
                BookState.setup(context).join()
                BookState.updateState(handle.id, notify = false) {
                    copy(
                        visualTotalChapters = sourceChapterCount,
                        epubSize = savedChapterCount,
                        timeOfCached = now,
                        timeOfChapterDownloaded = now,
                        downloadState = downloadState?.copy(
                            downloadedChapters = downloaded,
                            pendingChapters = BitSet(),
                            downloadStatus = BookDownloadStatus.Done,
                            error = null,
                            chapterProgress = null,
                            estimateDownloadTime = null,
                            downloadOffset = 0
                        )
                    )
                }
            }
        }
    }
}
