package com.apple.android.music

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class SourceSlotPoolTest {
    @Test fun isolatedLeasesAndCancelledWaiters() = runBlocking {
        withTimeout(5000L) {
            val pool = SourceSlotPool(listOf("A", "B"))
            val release = CompletableDeferred<Unit>()
            val a = CompletableDeferred<String>()
            val b = CompletableDeferred<String>()
            val first = async { pool.borrow({ it == "A" }) { a.complete(it); release.await() } }
            val second = async { pool.borrow({ it == "B" }) { b.complete(it); release.await() } }
            assertEquals("A", a.await())
            assertEquals("B", b.await())
            val waiting = async { pool.borrow({ false }) { fail("Cancelled waiter obtained a busy slot") } }
            waiting.cancelAndJoin()
            release.complete(Unit)
            first.await(); second.await()
            assertEquals("A", pool.borrow({ it == "A" }) { it })
            assertEquals("B", pool.borrow({ it == "B" }) { it })
        }
    }

    @Test fun successWinsAndLoserIsCancelled() = runBlocking {
        withTimeout(5000L) {
            val entered = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val failed = CompletableDeferred<Unit>()
            val winner = firstSourceResult(listOf("slow", "bad", "good"), attempt = { value ->
                when (value) {
                    "slow" -> try { entered.complete(Unit); awaitCancellation() }
                        finally { cancelled.complete(Unit) }
                    "good" -> { entered.await(); failed.await(); "good" }
                    else -> "bad"
                }
            }, succeeds = { it == "good" }, onFailure = { failed.complete(Unit) })
            assertEquals("good", winner)
            assertTrue(cancelled.isCompleted)
            assertNull(firstSourceResult(listOf(1, 2), { it }, { false }, {}))
        }
    }
    @Test fun freeWorkerStartsNextCandidateWithoutWaitingForSlowSibling() = runBlocking {
        withTimeout(5000L) {
            val permits = kotlinx.coroutines.sync.Semaphore(2)
            val slowStarted = CompletableDeferred<Unit>()
            val slowCancelled = CompletableDeferred<Unit>()
            val result = firstSourceResult(listOf("slow", "failed", "good"), attempt = { value ->
                permits.acquire()
                try {
                    when (value) {
                        "slow" -> try { slowStarted.complete(Unit); awaitCancellation() }
                            finally { slowCancelled.complete(Unit) }
                        "failed" -> { slowStarted.await(); "failed" }
                        else -> "good"
                    }
                } finally { permits.release() }
            }, succeeds = { it == "good" }, onFailure = {})
            assertEquals("good", result)
            assertTrue(slowCancelled.isCompleted)
        }
    }

    @Test fun metadataSearchFallbackUsesEmptyAndErrorBranches() {
        val calls = mutableListOf<String>()
        assertEquals(listOf(1), searchFallback("empty" to { calls.add("empty"); emptyList<Int>() },
            "error" to { calls.add("error"); throw java.io.IOException("bad response") },
            "valid" to { calls.add("valid"); listOf(1) }))
        assertEquals(listOf("empty", "error", "valid"), calls)
        assertTrue(searchFallback("empty" to { emptyList<Int>() }).isEmpty())
        assertTrue(runCatching { searchFallback<Int>("limited" to { throw java.io.IOException("HTTP 429") },
            "unused" to { error("Must stop after rate limit") }) }.exceptionOrNull() is java.io.IOException)
    }
}
