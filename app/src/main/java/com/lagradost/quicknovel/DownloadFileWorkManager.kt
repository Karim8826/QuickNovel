package com.lagradost.quicknovel

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.annotation.WorkerThread
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE
import com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE_PDF
import com.lagradost.quicknovel.BookDownloader2Helper.generateId
import com.lagradost.quicknovel.downloader.BookDownloadListPayload
import com.lagradost.quicknovel.downloader.BookDownloadPackage
import com.lagradost.quicknovel.downloader.BookDownloadPayload
import com.lagradost.quicknovel.downloader.BookDownloader
import com.lagradost.quicknovel.downloader.BookRefreshListPayload
import com.lagradost.quicknovel.downloader.BookState
import com.lagradost.quicknovel.mvvm.launchSafe
import com.lagradost.quicknovel.mvvm.logError
import com.lagradost.quicknovel.ui.common.ImmutableSearchResponse
import com.lagradost.quicknovel.util.cmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.BitSet
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

private const val PENDING_WORK_PREFERENCES = "quicknovel_pending_work"

/**
 * WorkManager Data is deliberately small. The full request is stored durably in app preferences
 * and referenced by a key in WorkManager's own persisted input Data.
 */
internal data class PersistedBookResponse(
    val id: Int,
    val url: String,
    val name: String,
    val apiName: String,
    val author: String?,
    val totalChapters: Int?,
    val timeOfCached: Long,
)

internal data class PersistedBookPackage(
    val kind: String,
    val offset: Int? = null,
    val chapterBits: List<Long>? = null,
    val uri: String? = null,
)

internal data class PersistedBookDownloadPayload(
    val response: PersistedBookResponse,
    val bookPackage: PersistedBookPackage,
)

internal data class PersistedBookDownloadBatch(
    val payloads: List<PersistedBookDownloadPayload>,
)

internal data class PersistedBookmarkRefreshBatch(
    val page: Int,
    val responses: List<PersistedBookResponse>,
)

internal fun ImmutableSearchResponse.toPersistedWorkResponse(): PersistedBookResponse =
    PersistedBookResponse(
        id = id ?: throw IllegalArgumentException("A background download requires a stable book ID."),
        url = url,
        name = name,
        apiName = apiName,
        author = author,
        totalChapters = chapters,
        timeOfCached = timeOfCached,
    )

internal fun PersistedBookResponse.toImmutableSearchResponse(): ImmutableSearchResponse =
    ImmutableSearchResponse(
        name = name,
        apiName = apiName,
        author = author,
        url = url,
        id = id,
        visualTotalChapters = totalChapters,
        timeOfCached = timeOfCached,
        lastChaptersRead = 0,
        chaptersRead = null,
    )

internal fun BookDownloadPackage.toPersistedWorkPackage(): PersistedBookPackage =
    when (this) {
        is BookDownloadPackage.Chapters -> PersistedBookPackage(
            kind = "chapters",
            chapterBits = set.toLongArray().toList(),
        )
        is BookDownloadPackage.Import -> PersistedBookPackage(
            kind = "import",
            uri = uri.toString(),
        )
        is BookDownloadPackage.AfterOffset -> PersistedBookPackage(
            kind = "after_offset",
            offset = offset,
        )
        BookDownloadPackage.Nothing -> PersistedBookPackage(kind = "nothing")
        is BookDownloadPackage.PDF -> throw IllegalArgumentException(
            "PDF document imports must run directly because PDDocument cannot be serialized."
        )
    }

internal fun PersistedBookPackage.toBookDownloadPackage(): BookDownloadPackage =
    when (kind) {
        "chapters" -> BookDownloadPackage.Chapters(
            BitSet.valueOf(chapterBits?.toLongArray() ?: longArrayOf())
        )
        "import" -> BookDownloadPackage.Import(
            Uri.parse(uri ?: throw IllegalArgumentException("Missing import URI."))
        )
        "after_offset" -> BookDownloadPackage.AfterOffset(offset ?: 0)
        "nothing" -> BookDownloadPackage.Nothing
        else -> throw IllegalArgumentException("Unsupported persisted download package: $kind")
    }

internal fun BookDownloadPayload.toPersistedWorkPayload(): PersistedBookDownloadPayload =
    PersistedBookDownloadPayload(
        response = response.toPersistedWorkResponse(),
        bookPackage = bookPackage.toPersistedWorkPackage(),
    )

internal fun PersistedBookDownloadPayload.toBookDownloadPayload(): BookDownloadPayload =
    BookDownloadPayload(
        response = response.toImmutableSearchResponse(),
        bookPackage = bookPackage.toBookDownloadPackage(),
    )

internal fun BookDownloadListPayload.toPersistedWorkBatch(): PersistedBookDownloadBatch =
    PersistedBookDownloadBatch(payloads.map(BookDownloadPayload::toPersistedWorkPayload))

internal fun BookRefreshListPayload.toPersistedWorkBatch(): PersistedBookmarkRefreshBatch =
    PersistedBookmarkRefreshBatch(
        page = page,
        responses = responses.mapNotNull { response ->
            response.id?.let { response.toPersistedWorkResponse() }
        },
    )

private fun pendingWorkPreferences(context: Context) =
    context.getSharedPreferences(PENDING_WORK_PREFERENCES, Context.MODE_PRIVATE)

private fun persistPendingPayload(context: Context, key: String, payload: Any) {
    val json = DataStore.mapper.writeValueAsString(payload)
    val persisted = pendingWorkPreferences(context).edit().putString(key, json).commit()
    check(persisted) { "Unable to persist the background download request." }
}

private inline fun <reified T : Any> readPendingPayload(context: Context, key: String): T? {
    val json = pendingWorkPreferences(context).getString(key, null) ?: return null
    return DataStore.mapper.readValue(json, T::class.java)
}

private fun removePendingPayload(context: Context, key: String) {
    check(pendingWorkPreferences(context).edit().remove(key).commit()) {
        "Unable to remove the completed background download request."
    }
}

// This is needed to keep download workers alive while Android restricts background networking.
class DownloadFileWorkManager(val context: Context, private val workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    companion object {
        const val DATA = "data"
        const val ID = "id"
        const val DOWNLOAD_ID = "download_id"

        const val ID_REFRESH_DOWNLOADS = "REFRESH_DOWNLOADS"
        const val ID_REFRESH_READINGPROGRESS = "REFRESH_READINGPROGRESS"
        const val ID_DOWNLOAD = "ID_DOWNLOAD"

        fun getWorkerManager(context: Context): WorkManager = try {
            WorkManager.getInstance(context.applicationContext)
        } catch (t: Throwable) {
            logError(t)
            val config = androidx.work.Configuration.Builder().build()
            WorkManager.initialize(context.applicationContext, config)
            WorkManager.getInstance(context.applicationContext)
        }

        private fun networkConstraints() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        private fun workInputData(id: String, payloadKey: String, downloadId: Int? = null): Data {
            val builder = Data.Builder()
                .putString(ID, id)
                .putString(DATA, payloadKey)
            downloadId?.let { builder.putInt(DOWNLOAD_ID, it) }
            return builder.build()
        }

        private fun persistAndEnqueue(
            context: Context,
            payloadKey: String,
            payload: Any,
            enqueue: () -> Unit,
        ) {
            val appContext = context.applicationContext
            CoroutineScope(Dispatchers.IO).launchSafe {
                persistPendingPayload(appContext, payloadKey, payload)
                try {
                    enqueue()
                } catch (error: Throwable) {
                    removePendingPayload(appContext, payloadKey)
                    throw error
                }
            }
        }

        fun startDownload(data: BookDownloadPayload, downloadId: Int, context: Context) {
            val payloadKey = "download_$downloadId"
            persistAndEnqueue(context, payloadKey, data.toPersistedWorkPayload()) {
                val requestBuilder = OneTimeWorkRequest.Builder(DownloadFileWorkManager::class.java)
                    .setInputData(workInputData(ID_DOWNLOAD, payloadKey, downloadId))
                if (data.bookPackage !is BookDownloadPackage.Import &&
                    data.bookPackage != BookDownloadPackage.Nothing
                ) {
                    requestBuilder.setConstraints(networkConstraints())
                }
                getWorkerManager(context).enqueueUniqueWork(
                    ID_DOWNLOAD + downloadId,
                    ExistingWorkPolicy.KEEP,
                    requestBuilder.build()
                )
            }
        }

        fun startRefreshDownloads(data: BookDownloadListPayload, context: Context) {
            val payloadKey = "refresh_downloads_${UUID.randomUUID()}"
            persistAndEnqueue(context, payloadKey, data.toPersistedWorkBatch()) {
                val request = OneTimeWorkRequest.Builder(DownloadFileWorkManager::class.java)
                    .setConstraints(networkConstraints())
                    .setInputData(workInputData(ID_REFRESH_DOWNLOADS, payloadKey))
                    .build()
                getWorkerManager(context).enqueue(request)
            }
        }

        fun startRefreshBookmark(data: BookRefreshListPayload, context: Context) {
            val payloadKey = "refresh_bookmarks_${UUID.randomUUID()}"
            persistAndEnqueue(context, payloadKey, data.toPersistedWorkBatch()) {
                val request = OneTimeWorkRequest.Builder(DownloadFileWorkManager::class.java)
                    .setConstraints(networkConstraints())
                    .setInputData(workInputData(ID_REFRESH_READINGPROGRESS, payloadKey))
                    .build()
                getWorkerManager(context).enqueue(request)
            }
        }

        fun download(load: LoadResponse, context: Context) {
            if (load.apiName == IMPORT_SOURCE || load.apiName == IMPORT_SOURCE_PDF) return
            val response = ImmutableSearchResponse.from(load)
            val id = response.id ?: generateId(load, load.apiName)
            startDownload(
                BookDownloadPayload(
                    response = response.copy(id = id),
                    bookPackage = BookDownloadPackage.AfterOffset(0),
                ),
                id,
                context,
            )
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = NotificationHelper.buildForegroundNotification(context)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NotificationHelper.FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NotificationHelper.FOREGROUND_NOTIFICATION_ID, notification)
        }
    }

    /** Without this the worker is stopped after ~10 min and the process is frozen while cached. */
    private suspend fun runInForeground() {
        try {
            setForeground(getForegroundInfo())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            // ForegroundServiceStartNotAllowedException and friends, the download still runs.
            logError(t)
        }
    }

    @WorkerThread
    override suspend fun doWork(): Result {
        val workId = inputData.getString(ID) ?: return Result.failure()
        val payloadKey = inputData.getString(DATA) ?: return Result.failure()

        return try {
            when (workId) {
                ID_DOWNLOAD -> {
                    val payload = readPendingPayload<PersistedBookDownloadPayload>(context, payloadKey)
                        ?: return Result.failure()
                    runInForeground()
                    val decoded = payload.toBookDownloadPayload()
                    withContext(Dispatchers.IO) {
                        BookDownloader.startNewDownloadOrReturn(
                            context = context,
                            response = decoded.response,
                            bookPackage = decoded.bookPackage,
                        )
                    }
                }

                ID_REFRESH_DOWNLOADS -> {
                    val batch = readPendingPayload<PersistedBookDownloadBatch>(context, payloadKey)
                        ?: return Result.failure()
                    runInForeground()
                    withContext(Dispatchers.IO) {
                        batch.payloads.cmap { persisted ->
                            val decoded = persisted.toBookDownloadPayload()
                            BookDownloader.startNewDownloadOrReturn(
                                context = context,
                                response = decoded.response,
                                bookPackage = decoded.bookPackage,
                            )
                        }
                    }
                }

                ID_REFRESH_READINGPROGRESS -> {
                    val batch = readPendingPayload<PersistedBookmarkRefreshBatch>(context, payloadKey)
                        ?: return Result.failure()
                    runInForeground()
                    withContext(Dispatchers.IO) {
                        batch.responses.cmap { persisted ->
                            BookState.updateReadingProgress(
                                response = persisted.toImmutableSearchResponse(),
                                context = context,
                                page = batch.page,
                            )
                        }
                    }
                }

                else -> return Result.failure()
            }

            // Preserve the existing short handoff delay after a batch has finished.
            delay(500.milliseconds)
            removePendingPayload(context, payloadKey)
            Result.success()
        } catch (cancelled: CancellationException) {
            // Keep the durable payload so WorkManager can re-run this request.
            throw cancelled
        } catch (error: Throwable) {
            logError(error)
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                removePendingPayload(context, payloadKey)
                Result.failure()
            }
        }
    }
}
