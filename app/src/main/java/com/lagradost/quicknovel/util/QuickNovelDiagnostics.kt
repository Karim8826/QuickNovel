package com.lagradost.quicknovel.util

import android.util.Log

/**
 * Structured diagnostics for failures that are otherwise difficult to reproduce.
 * Never logs exception messages, request headers, tokens, response bodies or novel text.
 */
object QuickNovelDiagnostics {
    private const val TAG = "QuickNovelDiagnostics"

    fun event(operation: String, details: String) {
        Log.i(TAG, "operation=$operation $details")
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
        Log.e(tag, "operation=$operation $details exceptionChain=$causes frames=$frames")
    }

    fun uncaught(threadName: String, error: Throwable) {
        failure(TAG, "uncaught_exception", "thread=$threadName", error)
    }
}
