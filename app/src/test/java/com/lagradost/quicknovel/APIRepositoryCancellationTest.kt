package com.lagradost.quicknovel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class APIRepositoryCancellationTest {
    private class RateLimitedTestApi : MainAPI() {
        override val name: String = "RateLimitedTest"
        override val mainUrl: String = "https://example.test"
        override val rateLimitTime: Long = 1L

        override suspend fun load(url: String): LoadResponse? =
            StreamResponse(url = url, name = "Test", data = emptyList(), apiName = name)
    }

    @Test
    fun cancellingLoadWaiterDoesNotUnlockAnotherRequest() = runBlocking {
        val api = RateLimitedTestApi()
        val repository = APIRepository(api)
        api.rateLimitMutex.lock()

        val waiter = launch(Dispatchers.IO) { repository.load(api.mainUrl) }
        delay(100)
        waiter.cancelAndJoin()

        assertTrue("A cancelled waiter must not release the active request's mutex.", api.rateLimitMutex.isLocked)
        api.rateLimitMutex.unlock()
    }

    @Test
    fun cancellingLoadResultWaiterDoesNotUnlockAnotherRequest() = runBlocking {
        val api = RateLimitedTestApi()
        val repository = APIRepository(api)
        api.rateLimitMutex.lock()

        val waiter = launch(Dispatchers.IO) { repository.loadResult(api.mainUrl) }
        delay(100)
        waiter.cancelAndJoin()

        assertTrue("A cancelled Result waiter must not release the active request's mutex.", api.rateLimitMutex.isLocked)
        api.rateLimitMutex.unlock()
    }
}
