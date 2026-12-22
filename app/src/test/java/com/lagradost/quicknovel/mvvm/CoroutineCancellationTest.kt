package com.lagradost.quicknovel.mvvm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertSame
import org.junit.Test

class CoroutineCancellationTest {
    @Test
    fun safeApiCallRethrowsCancellationInsteadOfReturningFailure() = runBlocking {
        val expected = CancellationException("cancel test")
        val actual = try {
            safeApiCall<String> { throw expected }
            null
        } catch (error: CancellationException) {
            error
        }
        assertSame(expected, actual)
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
