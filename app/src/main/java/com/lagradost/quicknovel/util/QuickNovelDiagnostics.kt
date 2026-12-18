package com.lagradost.quicknovel.util

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Structured diagnostics for failures that are otherwise difficult to reproduce.
 * Never logs exception messages, request headers, tokens, response bodies or novel text.
 * A small app-private rolling file survives process restarts so crash details can be exported.
 */
object QuickNovelDiagnostics {
    private const val TAG = "QuickNovelDiagnostics"
    private const val FILE_NAME = "quicknovel_diagnostics.log"
    private const val MAX_FILE_BYTES = 512 * 1024L
    private const val TRIM_TO_BYTES = 256 * 1024L
    private val lock = Any()
    @Volatile private var logFile: File? = null

    fun initialize(context: Context) {
        logFile = File(context.applicationContext.filesDir, FILE_NAME)
        event("diagnostics_initialized", "version=${android.os.Build.VERSION.SDK_INT}")
    }

    fun event(operation: String, details: String) {
        val line = "level=INFO operation=$operation $details"
        Log.i(TAG, line)
        persist(line)
    }

    fun failure(
        tag: String,
        operation: String,
        details: String,
        error: Throwable
    ) {
        val causes = generateSequence(error) { it.cause }
            .take(6)
            .joinToString(" -> ") { it.javaClass.name }
        val frames = generateSequence(error) { it.cause }
            .take(3)
            .flatMap { it.stackTrace.asSequence().take(8) }
            .joinToString(" | ") { it.toString() }
        val line = "level=ERROR tag=$tag operation=$operation $details exceptionChain=$causes frames=$frames"
        Log.e(tag, line)
        persist(line)
    }

    fun uncaught(threadName: String, error: Throwable) {
        failure(TAG, "uncaught_exception", "thread=$threadName", error)
    }

    fun readPersistentLog(): String = synchronized(lock) {
        runCatching { logFile?.takeIf { it.exists() }?.readText(Charsets.UTF_8).orEmpty() }
            .getOrDefault("")
    }

    private fun persist(message: String) {
        val file = logFile ?: return
        val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date())
        synchronized(lock) {
            try {
                file.parentFile?.mkdirs()
                if (file.exists() && file.length() > MAX_FILE_BYTES) {
                    val tail = file.readBytes().takeLast(TRIM_TO_BYTES.toInt()).toByteArray()
                    file.writeBytes(tail)
                }
                file.appendText("$timestamp $message\n", Charsets.UTF_8)
            } catch (_: IOException) {
                // Diagnostics must never crash or interrupt the reader.
            } catch (_: SecurityException) {
                // Diagnostics must never crash or interrupt the reader.
            }
        }
    }
}
