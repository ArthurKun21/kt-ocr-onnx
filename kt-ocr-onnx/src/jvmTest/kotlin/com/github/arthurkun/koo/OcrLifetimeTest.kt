package com.github.arthurkun.koo

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(InternalKtOcrONNXApi::class)
class OcrLifetimeTest {
    @Test
    fun concurrentCloseDefersReleaseUntilLastCancellation() = runTest {
        val releases = AtomicInteger()
        val lifetime = OcrLifetime { releases.incrementAndGet() }
        val admitted = List(2) { CompletableDeferred<Unit>() }
        val requests = admitted.map { ready ->
            async(Dispatchers.Default) {
                lifetime.withRequest {
                    ready.complete(Unit)
                    awaitCancellation()
                }
            }
        }
        admitted.awaitAll()
        List(10) { async(Dispatchers.Default) { lifetime.close() } }.awaitAll()
        assertFailsWith<OCRClosedException> { lifetime.withRequest { error("Admitted after close") } }
        requests.first().cancelAndJoin()
        assertEquals(0, releases.get())
        requests.last().cancelAndJoin()
        lifetime.close()
        assertEquals(1, releases.get())
    }
}
