package com.lagradost.quicknovel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lagradost.quicknovel.downloader.AiTranslationEpubManager
import com.lagradost.quicknovel.providers.AliceSWProvider
import com.lagradost.quicknovel.util.QuickNovelDiagnostics
import com.lagradost.quicknovel.util.translation.ai.AiTranslationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import java.security.MessageDigest

/** Persistent, resumable batch translation. Chapter checkpoints survive worker/process restarts. */
class AliceSWAiExportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_BOOK_URL = "alice_sw_book_url"
        const val KEY_START = "alice_sw_start_index"
        const val KEY_END = "alice_sw_end_exclusive"
        const val WORK_TAG = "alicesw-ai-epub"
        private const val CHANNEL_ID = "alicesw_ai_epub"
        private const val MAX_COVER_BYTES = 15 * 1024 * 1024

        private fun stableBookKey(bookUrl: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(bookUrl.toByteArray(Charsets.UTF_8))
                .take(12)
                .joinToString("") { byte -> "%02x".format(byte) }

        /** One active export per novel prevents overlapping ranges from translating the same chapter twice. */
        fun uniqueWorkName(bookUrl: String): String = "alicesw-ai-epub-${stableBookKey(bookUrl)}"

        /** WorkInfo exposes tags/progress/output, not the original request input Data. */
        fun bookWorkTag(bookUrl: String): String = "alicesw-ai-book-${stableBookKey(bookUrl)}"
        private fun startWorkTag(startIndex: Int) = "alicesw-ai-start-$startIndex"
        private fun endWorkTag(endExclusive: Int) = "alicesw-ai-end-$endExclusive"

        private fun controlFile(context: Context, workId: String): java.io.File =
            java.io.File(context.filesDir, "ai_epub_control_" + workId.replace("-", "") + ".txt")

        fun setControl(context: Context, workId: String, command: String) {
            require(command == "run" || command == "pause" || command == "stop")
            controlFile(context.applicationContext, workId).writeText(command)
        }

        private fun getControl(context: Context, workId: String): String =
            runCatching { controlFile(context, workId).readText().trim() }.getOrDefault("run")

        fun enqueue(context: Context, bookUrl: String, startIndex: Int, endExclusive: Int) {
            val request = OneTimeWorkRequestBuilder<AliceSWAiExportWorker>()
                .setInputData(
                    Data.Builder()
                        .putString(KEY_BOOK_URL, bookUrl)
                        .putInt(KEY_START, startIndex)
                        .putInt(KEY_END, endExclusive)
                        .build()
                )
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(WORK_TAG)
                .addTag(bookWorkTag(bookUrl))
                .addTag(startWorkTag(startIndex))
                .addTag(endWorkTag(endExclusive))
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(
                    uniqueWorkName(bookUrl),
                    ExistingWorkPolicy.KEEP,
                    request
                )
        }
    }

    private val notificationId = abs(id.hashCode()).coerceAtLeast(1)
    private val terminalNotificationId = notificationId xor 0x40000000
    private val notifications by lazy {
        applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override suspend fun doWork(): Result {
        val bookUrl = inputData.getString(KEY_BOOK_URL) ?: return Result.failure()
        val startIndex = inputData.getInt(KEY_START, 0).coerceAtLeast(0)
        val endExclusive = inputData.getInt(KEY_END, -1)

        return try {
            updateForeground("AliceSW", "Loading the chapter list", 0, 1)
            val book = AliceSWProvider.loadExportBook(bookUrl)
            val end = if (endExclusive < 0) book.chapters.size else endExclusive.coerceAtMost(book.chapters.size)
            val start = startIndex.coerceAtMost(book.chapters.size)
            if (start >= end) throw IllegalArgumentException("The selected chapter range is empty.")
            val selected = start until end
            val bookId = Regex("/books/(\\d+)").find(bookUrl)?.groupValues?.get(1) ?: stableBookKey(bookUrl)
            val translator = AiTranslationManager(applicationContext)
            updateForeground(book.title, "Preparing ${selected.count()} chapters", 0, selected.count())

            var completed = 0
            setProgress(
                Data.Builder()
                    .putInt("completed", 0)
                    .putInt("total", selected.count())
                    .putInt("current_chapter", selected.first + 1)
                    .putInt("translation_part", 0)
                    .putInt("translation_parts", 0)
                    .putString("stage", "translating")
                    .build()
            )
            var stoppedByUser = false
            for (index in selected) {
                coroutineContext.ensureActive()
                if (!awaitUserPermission(bookUrl, book.title, completed, selected.count(), index + 1)) {
                    stoppedByUser = true
                    break
                }
                val chapter = book.chapters[index]
                if (!AiTranslationEpubManager.hasTranslatedChapter(applicationContext, book, index)) {
                    setProgress(Data.Builder().putInt("completed", completed).putInt("total", selected.count()).putInt("current_chapter", index + 1).putString("stage", "fetching").build())
                    val html = fetchChapterWithRetry(chapter.url)
                    val paragraphs = AliceSWProvider.extractExportChapterParagraphs(html)
                    if (paragraphs.isEmpty()) throw IllegalStateException("Chapter ${index + 1} contained no readable paragraphs.")
                    val translated = translator.translate(
                        paragraphs = paragraphs,
                        from = book.language.ifBlank { "zh" },
                        to = "en",
                        novelId = "alicesw-$bookId",
                        chapterIndex = index,
                        progress = { part, total ->
                            // WorkManager replaces progress Data on every update; always publish
                            // the complete aggregate state so the UI never loses chapter totals.
                            setProgress(
                                Data.Builder()
                                    .putInt("completed", completed)
                                    .putInt("total", selected.count())
                                    .putInt("current_chapter", index + 1)
                                    .putInt("translation_part", part.coerceAtLeast(0))
                                    .putInt("translation_parts", total.coerceAtLeast(0))
                                    .putString("stage", "translating")
                                    .build()
                            )
                        }
                    )
                    if (translated.size != paragraphs.size ||
                        paragraphs.indices.any { paragraphs[it].isNotBlank() && translated[it].isBlank() }
                    ) {
                        throw IllegalStateException("AI translation returned incomplete paragraphs for chapter ${index + 1}. Retry this export.")
                    }
                    setProgress(Data.Builder().putInt("completed", completed).putInt("total", selected.count()).putInt("current_chapter", index + 1).putString("stage", "saving").build())
                    AiTranslationEpubManager.saveExportTranslatedChapter(
                        context = applicationContext,
                        book = book,
                        sourceUrl = bookUrl,
                        chapterIndex = index,
                        chapterTitle = chapter.title,
                        translatedParagraphs = translated
                    )
                }
                completed++
                updateForeground(
                    book.title,
                    "Saved chapter ${index + 1} of ${book.chapters.size}",
                    completed,
                    selected.count()
                )
                setProgress(
                    Data.Builder()
                        .putInt("completed", completed)
                        .putInt("total", selected.count())
                        .putInt("current_chapter", index + 1)
                        .putInt("translation_part", 0)
                        .putInt("translation_parts", 0)
                        .putString("stage", "saving")
                        .build()
                )
            }

            if (stoppedByUser && completed == 0 &&
                !AiTranslationEpubManager.hasAnyTranslatedChapter(applicationContext, book)
            ) {
                setProgress(
                    Data.Builder()
                        .putInt("completed", 0)
                        .putInt("total", selected.count())
                        .putInt("current_chapter", 0)
                        .putString("stage", "stopped_empty")
                        .build()
                )
                postTerminalNotification(
                    title = "AI EPUB export stopped",
                    message = applicationContext.getString(R.string.ai_export_stopped_no_chapters_notification, book.title)
                )
                QuickNovelDiagnostics.event(
                    "alice_sw_ai_epub_stopped_empty",
                    "book=${book.title} selectedChapters=${selected.count()}"
                )
                return Result.success(
                    Data.Builder()
                        .putBoolean("stopped_by_user", true)
                        .putBoolean("partial_epub_saved", false)
                        .build()
                )
            }

            setProgress(Data.Builder().putInt("completed", completed).putInt("total", selected.count()).putInt("current_chapter", 0).putString("stage", "cover").build())
            if (!AiTranslationEpubManager.hasExportCover(applicationContext, book)) {
                book.posterUrl?.let { coverUrl ->
                    try {
                        val cover = fetchCover(coverUrl)
                        if (cover != null) {
                            try {
                                AiTranslationEpubManager.saveExportCover(applicationContext, book, cover)
                            } finally {
                                cover.recycle()
                            }
                        } else {
                            QuickNovelDiagnostics.event("alice_sw_ai_epub_cover_unavailable", "book=${book.title}")
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (coverError: Exception) {
                        QuickNovelDiagnostics.failure(
                            "QuickNovelAI",
                            "alice_sw_ai_epub_cover_failed",
                            "book=${book.title}",
                            coverError
                        )
                        // A missing cover must not invalidate otherwise complete chapter translations.
                    }
                }
            }

            setProgress(Data.Builder().putInt("completed", completed).putInt("total", selected.count()).putInt("current_chapter", 0).putString("stage", "building_epub").build())
            AiTranslationEpubManager.finalizeExport(applicationContext, book, bookUrl)
            postTerminalNotification(
                title = if (stoppedByUser) "Partial AI EPUB saved" else "AI EPUB ready",
                message = if (stoppedByUser) {
                    "${book.title}: saved a partial EPUB with $completed of ${selected.count()} selected chapters."
                } else {
                    "${book.title} is ready for offline reading."
                }
            )
            QuickNovelDiagnostics.event(
                if (stoppedByUser) "alice_sw_ai_epub_stopped_partial" else "alice_sw_ai_epub_complete",
                "book=" + book.title + " selectedChapters=" + selected.count() + " completed=" + completed
            )
            setProgress(
                Data.Builder().putInt("completed", completed).putInt("total", selected.count())
                    .putString("stage", if (stoppedByUser) "stopped" else "complete").build()
            )
            Result.success(
                Data.Builder()
                    .putBoolean("stopped_by_user", stoppedByUser)
                    .putBoolean("partial_epub_saved", stoppedByUser)
                    .build()
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            QuickNovelDiagnostics.failure(
                tag = "QuickNovelAI",
                operation = "alice_sw_ai_epub_failed",
                details = "attempt=$runAttemptCount",
                error = error
            )
            val message = error.message.orEmpty()
            val permanent = listOf(
                "sign in", "signed-in", "locked or paid", "unlock", "add an api key",
                "no usable api keys", "invalid key", "quota exhausted", "access denied",
                "selected api key", "invalid alicesw book", "selected chapter range is empty", "denied chapter"
            ).any { message.contains(it, ignoreCase = true) }
            if (permanent || runAttemptCount >= 5) {
                postTerminalNotification(
                    title = "AI EPUB export failed",
                    message = message.ifBlank { "The export could not be completed." }.take(180)
                )
                Result.failure(Data.Builder().putString("error", message).build())
            } else {
                Result.retry()
            }
        }
    }

    /** WorkManager has no native pause primitive, so use a persisted cooperative command. */
    private suspend fun awaitUserPermission(
        bookUrl: String,
        title: String,
        completed: Int,
        total: Int,
        chapter: Int
    ): Boolean {
        var wasPaused = false
        while (true) {
            coroutineContext.ensureActive()
            when (getControl(applicationContext, id.toString())) {
                "stop" -> return false
                "pause" -> {
                    if (!wasPaused) {
                        wasPaused = true
                        setProgress(
                            Data.Builder().putInt("completed", completed).putInt("total", total)
                                .putInt("current_chapter", chapter).putString("stage", "paused").build()
                        )
                        updateForeground(title, "Paused at chapter " + chapter, completed, total)
                    }
                    delay(500)
                }
                else -> {
                    if (wasPaused) {
                        setProgress(
                            Data.Builder().putInt("completed", completed).putInt("total", total)
                                .putInt("current_chapter", chapter).putString("stage", "fetching").build()
                        )
                    }
                    return true
                }
            }
        }
    }

    private suspend fun fetchChapterWithRetry(url: String): String {
        var last: Throwable? = null
        repeat(3) { attempt ->
            try {
                return AliceSWProvider.loadExportChapter(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                last = error
                val message = error.message.orEmpty()
                if (listOf("sign in", "signed-in", "locked or paid", "unlock").any {
                    message.contains(it, ignoreCase = true)
                }) throw error
                if (attempt < 2) delay(700L * (attempt + 1))
            }
        }
        throw last ?: IllegalStateException("AliceSW chapter fetch failed.")
    }

    /** Download and downsample the public AliceSW cover; cover failures never fail chapter export. */
    private suspend fun fetchCover(url: String): Bitmap? = withContext(Dispatchers.IO) {
        val parsed = URL(url)
        require(parsed.protocol.equals("https", ignoreCase = true)) {
            "AliceSW cover URL must use HTTPS."
        }
        val connection = parsed.openConnection() as? HttpURLConnection
            ?: throw IllegalStateException("Unsupported AliceSW cover connection.")
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"
            )
            connection.setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            connection.connect()
            require(connection.url.protocol.equals("https", ignoreCase = true)) {
                "AliceSW cover redirected to an insecure URL."
            }
            if (connection.responseCode !in 200..299) return@withContext null
            val declaredLength = connection.contentLength.toLong()
            if (declaredLength > MAX_COVER_BYTES) {
                throw IllegalStateException("AliceSW cover image is too large.")
            }
            val bytes = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_COVER_BYTES) {
                        throw IllegalStateException("AliceSW cover image exceeded the size limit.")
                    }
                    bytes.write(buffer, 0, count)
                }
            }
            val image = bytes.toByteArray()
            if (image.isEmpty()) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(image, 0, image.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            var sample = 1
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 2400) {
                sample *= 2
            }
            BitmapFactory.decodeByteArray(
                image,
                0,
                image.size,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun postTerminalNotification(title: String, message: String) {
        runCatching {
            val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_baseline_menu_book_24)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setOngoing(false)
                .setProgress(0, 0, false)
                .build()
            notifications.notify(terminalNotificationId, notification)
        }.onFailure { error ->
            QuickNovelDiagnostics.failure(
                "QuickNovelAI",
                "alice_sw_ai_epub_notification_failed",
                "title=$title",
                error
            )
        }
    }

    private suspend fun updateForeground(title: String, status: String, progress: Int, total: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "AI EPUB translation", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_baseline_menu_book_24)
            .setContentTitle("AI EPUB: $title")
            .setContentText(status)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(total.coerceAtLeast(1), progress.coerceIn(0, total.coerceAtLeast(1)), false)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
            )
            .build()
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
        setForeground(info)
    }
}
