package com.lagradost.quicknovel

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.lagradost.quicknovel.providers.AliceSWExportBook
import com.lagradost.quicknovel.providers.AliceSWProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import org.jsoup.Jsoup
import org.jsoup.nodes.Entities
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TreeMap
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Native EPUB export using AliceSW's current API; independent of QuickNovel's chapter downloader. */
class AliceSWExportActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_BOOK_URL = "alicesw_export_book_url"
        const val EXTRA_BOOK_TITLE = "alicesw_export_book_title"
        private const val MAX_CHAPTERS = 10000
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var exportJob: Job? = null
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var cancelButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bookUrl = intent.getStringExtra(EXTRA_BOOK_URL)?.takeIf {
            it.startsWith("https://alicesw5.homes/api/v1/books/")
        }
        if (bookUrl == null) {
            Toast.makeText(this, "Invalid AliceSW book reference", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 24, 28, 24)
            setBackgroundColor(Color.rgb(18, 18, 18))
        }
        val title = TextView(this).apply {
            text = "Export AliceSW EPUB"
            textSize = 21f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        status = TextView(this).apply {
            text = intent.getStringExtra(EXTRA_BOOK_TITLE)?.let { "Preparing $it…" } ?: "Preparing novel…"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, 14, 0, 18)
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        cancelButton = Button(this).apply {
            text = "Cancel"
            setOnClickListener { cancelExport() }
        }
        root.addView(title)
        root.addView(status)
        root.addView(progress, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        root.addView(cancelButton)
        setContentView(root)

        exportJob = scope.launch {
            try {
                val book = withContext(Dispatchers.IO) { AliceSWProvider.loadExportBook(bookUrl) }
                if (book.chapters.size > MAX_CHAPTERS) {
                    error("This novel has ${book.chapters.size} chapters. The safety limit is $MAX_CHAPTERS.")
                }
                progress.visibility = View.VISIBLE
                progress.max = book.chapters.size
                progress.progress = 0
                status.text = "Found ${book.chapters.size} chapters. Downloading chapter text…"

                val epub = writeEpub(book) { completed, total, chapterTitle ->
                    if (completed == 1 || completed == total || completed % maxOf(1, total / 100) == 0) {
                        runOnUiThread {
                            progress.max = total
                            progress.progress = completed
                            status.text = "Downloading $completed / $total\n$chapterTitle"
                        }
                    }
                }
                status.text = "Validating EPUB…"
                withContext(Dispatchers.IO) { validateEpub(epub) }

                val uri = FileProvider.getUriForFile(
                    this@AliceSWExportActivity, "$packageName.provider", epub
                )
                if (!MainActivity.importEpubFile(uri)) {
                    error("QuickNovel could not receive the EPUB. Return to the novel page and retry.")
                }
                status.text = "Imported into QuickNovel."
                Toast.makeText(this@AliceSWExportActivity, "EPUB imported into QuickNovel", Toast.LENGTH_LONG).show()
                finish()
            } catch (cancelled: CancellationException) {
                status.text = "Export cancelled."
                throw cancelled
            } catch (failure: Throwable) {
                status.text = failure.message ?: "EPUB export failed."
                Toast.makeText(this@AliceSWExportActivity, status.text, Toast.LENGTH_LONG).show()
                cancelButton.text = "Close"
                cancelButton.setOnClickListener { finish() }
            }
        }
    }

    private suspend fun writeEpub(
        book: AliceSWExportBook,
        onProgress: (Int, Int, String) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val outputDir = File(cacheDir, "alicesw-epub").apply { mkdirs() }
        outputDir.listFiles()?.filter {
            System.currentTimeMillis() - it.lastModified() > 48L * 60L * 60L * 1000L
        }?.forEach { it.delete() }
        val file = File(outputDir, "${System.currentTimeMillis()}_${safeFilename(book.title)}.epub")
        val uid = UUID.randomUUID().toString()
        val zip = ZipOutputStream(BufferedOutputStream(FileOutputStream(file)))

        try {
            val mime = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mime) }
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mime.size.toLong()
                compressedSize = mime.size.toLong()
                this.crc = crc.value
            })
            zip.write(mime)
            zip.closeEntry()
            zip.writeEntry("META-INF/container.xml", containerXml())
            zip.writeEntry("EPUB/style.css", stylesheet())

            coroutineScope {
                val requests = Channel<Int>(capacity = 4)
                val results = Channel<Pair<Int, Result<String>>>(capacity = 4)
                val producer = launch {
                    try { book.chapters.indices.forEach { requests.send(it) } }
                    finally { requests.close() }
                }
                val workers = List(2) {
                    launch {
                        for (index in requests) {
                            results.send(index to runCatching {
                                fetchWithRetry(book.chapters[index].url)
                            })
                        }
                    }
                }
                val closeResults = launch {
                    workers.joinAll()
                    results.close()
                }

                val waiting = TreeMap<Int, String>()
                var next = 0
                while (next < book.chapters.size) {
                    while (!waiting.containsKey(next)) {
                        val (index, result) = results.receive()
                        waiting[index] = result.getOrElse { throw it }
                    }
                    val chapter = book.chapters[next]
                    zip.writeEntry(
                        "EPUB/chapter_${(next + 1).toString().padStart(5, '0')}.xhtml",
                        chapterXhtml(chapter.title, waiting.remove(next).orEmpty(), book.language)
                    )
                    next++
                    onProgress(next, book.chapters.size, chapter.title)
                }
                producer.join()
                closeResults.join()
            }

            zip.writeEntry("EPUB/nav.xhtml", navigationDocument(book))
            zip.writeEntry("EPUB/toc.ncx", navigationNcx(book, uid))
            zip.writeEntry("EPUB/package.opf", packageDocument(book, uid))
        } catch (failure: Throwable) {
            runCatching { zip.close() }
            file.delete()
            throw failure
        }
        zip.close()
        file
    }

    private suspend fun fetchWithRetry(url: String): String {
        var last: Throwable? = null
        for (attempt in 0..2) {
            try {
                return AliceSWProvider.loadExportChapter(url)
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                last = failure
                val message = failure.message.orEmpty()
                if (message.contains("signed-in", true) ||
                    message.contains("locked or paid", true) ||
                    message.contains("Sign in again", true)
                ) throw failure
                if (attempt < 2) delay(600L * (attempt + 1))
            }
        }
        throw last ?: IllegalStateException("Chapter download failed")
    }

    private fun validateEpub(file: File) {
        if (!file.isFile || file.length() < 100L) error("EPUB file is empty or incomplete")
        ZipFile(file).use { archive ->
            listOf("mimetype", "META-INF/container.xml", "EPUB/package.opf", "EPUB/nav.xhtml", "EPUB/toc.ncx")
                .forEach { if (archive.getEntry(it) == null) error("Invalid EPUB: missing $it") }
            val mime = archive.getInputStream(archive.getEntry("mimetype"))
                .bufferedReader().use { it.readText() }
            if (mime != "application/epub+zip") error("Invalid EPUB mimetype")
            if (!archive.entries().asSequence().any { it.name.startsWith("EPUB/chapter_") }) {
                error("EPUB contains no chapters")
            }
        }
    }

    private fun ZipOutputStream.writeEntry(path: String, content: String) {
        putNextEntry(ZipEntry(path))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun containerXml() = """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="EPUB/package.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""

    private fun stylesheet() = """body{font-family:serif;line-height:1.65;margin:5%;}h1{text-align:center;font-size:1.35em;margin:0 0 1.5em;}p{margin:0 0 1em;text-indent:0;}img{max-width:100%;height:auto;}blockquote{margin:1em 1.5em;}"""

    private fun chapterXhtml(title: String, html: String, language: String): String {
        val document = Jsoup.parseBodyFragment(html)
        document.select("script,style,iframe,form,button,input,textarea,select,noscript,ins,svg,canvas,video,audio").remove()
        document.select("[href], [src], [xlink\\:href]").forEach { element ->
            listOf("href", "src", "xlink:href").forEach { attribute ->
                val value = element.attr(attribute)
                val normalized = value.lowercase(Locale.ROOT).replace(Regex("[\\u0000-\\u0020]+"), "")
                if (normalized.startsWith("javascript:") ||
                    normalized.startsWith("vbscript:") ||
                    normalized.startsWith("file:") ||
                    normalized.startsWith("data:text/html")
                ) element.removeAttr(attribute)
            }
        }
        document.select("*").forEach { element ->
            element.attributes().asList().forEach { attribute ->
                val name = attribute.key.lowercase(Locale.ROOT)
                if (name.startsWith("on") || name.startsWith("data-") ||
                    name.startsWith("aria-") || name.startsWith("x-") ||
                    name.startsWith("v-") || name.startsWith("ng-") ||
                    name.startsWith("@") || name.startsWith(":") ||
                    name == "contenteditable" || name == "srcset" ||
                    name == "srcdoc" || name == "itemscope" ||
                    name == "itemprop" || name == "itemtype" ||
                    name == "itemid" || name == "itemref" || name == "role"
                ) element.removeAttr(attribute.key)
            }
        }
        document.outputSettings()
            .syntax(org.jsoup.nodes.Document.OutputSettings.Syntax.xml)
            .escapeMode(Entities.EscapeMode.xhtml)
            .charset("UTF-8")
            .prettyPrint(false)
        val body = document.body().html()
        return """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$language">
<head><title>${xmlEscape(title)}</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
<body><h1>${xmlEscape(title)}</h1>$body</body></html>"""
    }

    private fun navigationDocument(book: AliceSWExportBook): String {
        val links = book.chapters.mapIndexed { index, chapter ->
            """<li><a href="chapter_${(index + 1).toString().padStart(5, '0')}.xhtml">${xmlEscape(chapter.title)}</a></li>"""
        }.joinToString("")
        return """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="${book.language}">
<head><title>${xmlEscape(book.title)}</title></head>
<body><nav epub:type="toc" id="toc"><h1>Contents</h1><ol>$links</ol></nav></body></html>"""
    }

    private fun navigationNcx(book: AliceSWExportBook, uid: String): String {
        val points = book.chapters.mapIndexed { index, chapter ->
            val order = index + 1
            val href = "chapter_${order.toString().padStart(5, '0')}.xhtml"
            """<navPoint id="navPoint-$order" playOrder="$order"><navLabel><text>${xmlEscape(chapter.title)}</text></navLabel><content src="$href"/></navPoint>"""
        }.joinToString("")
        return """<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
<head><meta name="dtb:uid" content="urn:uuid:$uid"/><meta name="dtb:depth" content="1"/><meta name="dtb:totalPageCount" content="0"/><meta name="dtb:maxPageNumber" content="0"/></head>
<docTitle><text>${xmlEscape(book.title)}</text></docTitle><navMap>$points</navMap></ncx>"""
    }

    private fun packageDocument(book: AliceSWExportBook, uid: String): String {
        val manifest = buildString {
            append("""<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""")
            append("""<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""")
            append("""<item id="css" href="style.css" media-type="text/css"/>""")
            book.chapters.forEachIndexed { index, _ ->
                val name = "chapter_${(index + 1).toString().padStart(5, '0')}"
                append("""<item id="$name" href="$name.xhtml" media-type="application/xhtml+xml"/>""")
            }
        }
        val spine = book.chapters.indices.joinToString("") { index ->
            val name = "chapter_${(index + 1).toString().padStart(5, '0')}"
            """<itemref idref="$name"/>"""
        }
        val description = book.description?.takeIf { it.isNotBlank() }
            ?.let { "<dc:description>${xmlEscape(it)}</dc:description>" }.orEmpty()
        val author = book.author?.takeIf { it.isNotBlank() }
            ?.let { "<dc:creator>${xmlEscape(it)}</dc:creator>" }.orEmpty()
        val modified = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(Date())
        return """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="BookId" xml:lang="${book.language}">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:identifier id="BookId">urn:uuid:$uid</dc:identifier><dc:title>${xmlEscape(book.title)}</dc:title>$author<dc:language>${xmlEscape(book.language)}</dc:language>$description
<meta property="dcterms:modified">$modified</meta>
</metadata><manifest>$manifest</manifest><spine toc="ncx">$spine</spine></package>"""
    }

    private fun xmlEscape(value: String): String = value
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    private fun safeFilename(value: String): String =
        value.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim().take(100).ifBlank { "AliceSW" }

    private fun cancelExport() {
        if (exportJob?.isActive == true) {
            exportJob?.cancel()
            status.text = "Cancelling…"
            cancelButton.isEnabled = false
        } else finish()
    }

    override fun onDestroy() {
        exportJob?.cancel()
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }
}
