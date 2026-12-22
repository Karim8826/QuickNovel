package com.lagradost.quicknovel.mvvm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CoroutineCancellationTest {
    @Test
    fun safeApiCallRethrowsCancellationInsteadOfReturningFailure() = runBlocking {
        val expected = CancellationException("cancel test")
        var returnedNormally = false
        val actual = try {
            safeApiCall<String> { throw expected }
            returnedNormally = true
            null
        } catch (error: CancellationException) {
            error
        }
        assertFalse("Cancellation must not be converted into Resource.Failure.", returnedNormally)
        assertTrue("safeApiCall must propagate cancellation across its IO dispatcher.", actual is CancellationException)
    }

    @Test
    fun cancellableRunCatchingRethrowsCancellationInsteadOfWrappingIt() = runBlocking {
        val expected = CancellationException("cancel test")
        val actual = try {
            cancellableRunCatching<String> { throw expected }
            null
        } catch (error: CancellationException) {
            error
        }
        assertSame(expected, actual)
    }
}
