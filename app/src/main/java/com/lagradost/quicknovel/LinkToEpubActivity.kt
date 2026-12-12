package com.lagradost.quicknovel

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipFile

/**
 * In-app LinkToEpub hand-off for AliceSW novels.
 *
 * LinkToEpub generates EPUBs as Blob objects. WebView's DownloadListener
 * cannot consume blob: URLs, so this bridge streams the Blob into app cache
 * in small chunks and uses QuickNovel's existing EPUB import pipeline.
 */
class LinkToEpubActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_NOVEL_URL = "linktoepub_novel_url"
        const val EXTRA_BOOK_TITLE = "linktoepub_book_title"
        private const val CONVERTER_URL = "https://linktoepub.com/"
        private const val MAX_EPUB_BYTES = 350L * 1024L * 1024L
        private val ALLOWED_HOSTS = setOf(
            "linktoepub.com",
            "www.linktoepub.com",
            "epub-novel-forge.lovable.app"
        )
    }

    private lateinit var webView: WebView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private val transferLock = Any()
    private var transferFile: File? = null
    private var transferStream: FileOutputStream? = null
    private var expectedBytes = 0L
    private var writtenBytes = 0L
    private var lastReportedPercent = -1

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val novelUrl = intent.getStringExtra(EXTRA_NOVEL_URL)?.takeIf {
            it.startsWith("https://www.alicesw.com/novel/") ||
                it.startsWith("https://alicesw.com/novel/")
        }
        if (novelUrl == null) {
            Toast.makeText(this, "Invalid AliceSW novel link", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val bookTitle = intent.getStringExtra(EXTRA_BOOK_TITLE).orEmpty()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 12, 18, 8)
            setBackgroundColor(Color.rgb(24, 24, 24))
        }
        val heading = TextView(this).apply {
            text = "LinkToEpub"
            textSize = 18f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        status = TextView(this).apply {
            text = if (bookTitle.isBlank()) "Preparing AliceSW novel…" else "Preparing: $bookTitle"
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, 4, 0, 2)
        }
        header.addView(heading)
        header.addView(status)
        root.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = ProgressBar.GONE
        }
        root.addView(progress, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 3
        ))

        webView = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            addJavascriptInterface(EpubBridge(), "QuickNovelEpub")
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (newProgress >= 100) {
                        status.text = "Converter ready. Select chapters, then download EPUB."
                    }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    val pageUrl = url ?: return
                    val host = runCatching { Uri.parse(pageUrl).host?.lowercase(Locale.ROOT) }.getOrNull()
                    if (host == null || host !in ALLOWED_HOSTS) {
                        view?.stopLoading()
                        view?.removeJavascriptInterface("QuickNovelEpub")
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pageUrl))) }
                        finish()
                    }
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return true
                    val scheme = uri.scheme?.lowercase(Locale.ROOT)
                    if (scheme != "https" && scheme != "http") return true
                    val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
                    if (host in ALLOWED_HOSTS) return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    return true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val pageUrl = url ?: return
                    val host = runCatching { Uri.parse(pageUrl).host?.lowercase(Locale.ROOT) }.getOrNull()
                    if (host != null && host in ALLOWED_HOSTS) {
                        injectEpubCapture()
                        prefillAndStart(novelUrl)
                    }
                }
            }
        }
        root.addView(webView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)

        pruneOldTransfers()
        webView.loadUrl(CONVERTER_URL)
    }

    private fun injectEpubCapture() {
        val script = """
            (function () {
              if (window.__quickNovelEpubCaptureInstalled) return;
              window.__quickNovelEpubCaptureInstalled = true;

              async function transfer(blob, filename) {
                try {
                  if (!blob || !window.QuickNovelEpub) throw new Error('EPUB bridge unavailable');
                  const name = (filename || 'AliceSW.epub').split('/').pop();
                  const first = new Uint8Array(await blob.slice(0, 4).arrayBuffer());
                  if (first.length < 4 || first[0] !== 0x50 || first[1] !== 0x4b) {
                    throw new Error('The converter download is not a valid EPUB ZIP file');
                  }
                  QuickNovelEpub.beginEpub(name, blob.type || 'application/epub+zip', blob.size);
                  const chunkSize = 32 * 1024;
                  for (let offset = 0; offset < blob.size; offset += chunkSize) {
                    const bytes = new Uint8Array(await blob.slice(offset, offset + chunkSize).arrayBuffer());
                    let binary = '';
                    for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
                    QuickNovelEpub.appendEpubChunk(btoa(binary));
                  }
                  QuickNovelEpub.finishEpub();
                } catch (error) {
                  QuickNovelEpub.onEpubError(String(error && error.message || error));
                }
              }

              document.addEventListener('click', function (event) {
                const target = event.target;
                const anchor = target && target.closest ? target.closest('a[download]') : null;
                if (!anchor || !/^blob:/i.test(anchor.href || '')) return;
                event.preventDefault();
                event.stopImmediatePropagation();
                fetch(anchor.href).then(response => response.blob())
                  .then(blob => transfer(blob, anchor.download || 'AliceSW.epub'))
                  .catch(error => QuickNovelEpub.onEpubError(String(error)));
              }, true);
            })();
        """.trimIndent()
        webView.evaluateJavascript(script, null)
    }

    private fun prefillAndStart(novelUrl: String) {
        val quotedUrl = org.json.JSONObject.quote(novelUrl)
        val script = """
            (function () {
              const sourceUrl = __KOTLIN_QUOTED_URL__;
              let attempts = 0;
              function fill() {
                const input = document.getElementById('toc-url');
                if (!input) {
                  if (++attempts < 40) setTimeout(fill, 500);
                  return;
                }
                const setter = Object.getOwnPropertyDescriptor(
                  window.HTMLInputElement.prototype, 'value'
                ).set;
                setter.call(input, sourceUrl);
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dispatchEvent(new Event('change', { bubbles: true }));
                const form = input.closest('form');
                if (form) setTimeout(() => form.requestSubmit(), 900);
              }
              fill();
            })();
        """.trimIndent().replace("__KOTLIN_QUOTED_URL__", quotedUrl)
        webView.evaluateJavascript(script, null)
    }

    private inner class EpubBridge {
        @JavascriptInterface
        fun beginEpub(filename: String, mimeType: String, size: Long) {
            synchronized(transferLock) {
                closeTransferLocked()
                if (size <= 0L || size > MAX_EPUB_BYTES) {
                    throw IllegalArgumentException("EPUB is empty or exceeds the 350 MB safety limit")
                }
                val safeName = filename.substringAfterLast('/')
                    .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                    .trim()
                    .take(120)
                    .ifBlank { "AliceSW.epub" }
                    .let { if (it.endsWith(".epub", true)) it else "$it.epub" }
                if (!mimeType.contains("epub", true) &&
                    !mimeType.contains("zip", true) &&
                    !filename.endsWith(".epub", true)
                ) {
                    throw IllegalArgumentException("Converter did not return an EPUB file")
                }
                val directory = File(cacheDir, "linktoepub").apply { mkdirs() }
                transferFile = File(directory, "${System.currentTimeMillis()}_$safeName")
                transferStream = FileOutputStream(transferFile!!)
                expectedBytes = size
                writtenBytes = 0L
                lastReportedPercent = 0
                runOnUiThread {
                    status.text = "Receiving EPUB…"
                    progress.visibility = ProgressBar.VISIBLE
                    progress.progress = 0
                }
            }
        }

        @JavascriptInterface
        fun appendEpubChunk(base64: String) {
            synchronized(transferLock) {
                val stream = transferStream ?: throw IllegalStateException("No EPUB transfer is active")
                val bytes = Base64.decode(base64, Base64.NO_WRAP)
                if (writtenBytes + bytes.size > expectedBytes || writtenBytes + bytes.size > MAX_EPUB_BYTES) {
                    throw IllegalArgumentException("EPUB transfer exceeded its declared size")
                }
                stream.write(bytes)
                writtenBytes += bytes.size
                val percent = ((writtenBytes * 100L) / expectedBytes).toInt().coerceIn(0, 100)
                if (percent != lastReportedPercent) {
                    lastReportedPercent = percent
                    runOnUiThread {
                        progress.progress = percent
                        status.text = "Receiving EPUB… $percent%"
                    }
                }
            }
        }

        @JavascriptInterface
        fun finishEpub() {
            val file: File
            synchronized(transferLock) {
                val stream = transferStream ?: throw IllegalStateException("No EPUB transfer is active")
                stream.flush()
                stream.fd.sync()
                stream.close()
                transferStream = null
                file = transferFile ?: throw IllegalStateException("EPUB file is missing")
                if (writtenBytes != expectedBytes || file.length() < 4L) {
                    throw IllegalStateException("EPUB transfer was incomplete")
                }
                val signature = file.inputStream().use { input ->
                    ByteArray(4).also { input.read(it) }
                }
                if (signature[0] != 0x50.toByte() || signature[1] != 0x4b.toByte()) {
                    throw IllegalArgumentException("Downloaded file is not a valid EPUB archive")
                }
                ZipFile(file).use { archive ->
                    if (archive.getEntry("mimetype") == null ||
                        archive.getEntry("META-INF/container.xml") == null
                    ) {
                        throw IllegalArgumentException("Downloaded ZIP is missing required EPUB structure")
                    }
                }
                transferFile = null
                expectedBytes = 0L
                writtenBytes = 0L
            }

            runOnUiThread {
                status.text = "Importing EPUB into QuickNovel…"
                try {
                    val uri = FileProvider.getUriForFile(
                        this@LinkToEpubActivity,
                        "$packageName.provider",
                        file
                    )
                    if (!MainActivity.importEpubFile(uri)) {
                        status.text = "QuickNovel is no longer available to receive the EPUB. Return to the novel page and retry."
                        Toast.makeText(this@LinkToEpubActivity, status.text, Toast.LENGTH_LONG).show()
                        return@runOnUiThread
                    }
                    Toast.makeText(
                        this@LinkToEpubActivity,
                        "EPUB imported into QuickNovel",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                } catch (error: Exception) {
                    status.text = "Import failed: ${error.message ?: "unknown error"}"
                    Toast.makeText(this@LinkToEpubActivity, status.text, Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun onEpubError(message: String) {
            synchronized(transferLock) { closeTransferLocked() }
            runOnUiThread {
                status.text = "EPUB transfer failed: $message"
                progress.visibility = ProgressBar.GONE
                Toast.makeText(this@LinkToEpubActivity, status.text, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun closeTransferLocked() {
        runCatching { transferStream?.close() }
        transferStream = null
        transferFile?.let { runCatching { it.delete() } }
        transferFile = null
        expectedBytes = 0L
        writtenBytes = 0L
        lastReportedPercent = -1
    }

    private fun pruneOldTransfers() {
        val directory = File(cacheDir, "linktoepub")
        directory.listFiles()?.forEach { file ->
            if (System.currentTimeMillis() - file.lastModified() > 48L * 60L * 60L * 1000L) {
                runCatching { file.delete() }
            }
        }
    }

    @Deprecated("Use the system back dispatcher")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else super.onBackPressed()
    }

    override fun onDestroy() {
        synchronized(transferLock) { closeTransferLocked() }
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.removeJavascriptInterface("QuickNovelEpub")
            webView.destroy()
        }
        super.onDestroy()
    }
}
