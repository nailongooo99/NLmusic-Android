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

    @Test fun dancinReturnedUrlIsNotPlaybackSuccessAndBackupSurvives() = runBlocking {
        withTimeout(5000L) {
            data class Candidate(val id: String, val resolved: Boolean, val mediaReady: Boolean)
            val rejected = mutableListOf<String>()
            val backups = mutableListOf<String>()
            val failed = CompletableDeferred<Unit>()
            val winner = firstSourceResult(listOf("bad-cdn", "valid", "backup", "slow"), attempt = { id ->
                when (id) {
                    "bad-cdn" -> Candidate(id, true, false)
                    "valid" -> { failed.await(); Candidate(id, true, true) }
                    "backup" -> { failed.await(); kotlinx.coroutines.delay(30); Candidate(id, true, true) }
                    else -> awaitCancellation()
                }
            }, succeeds = { it.resolved && it.mediaReady }, onFailure = {
                rejected.add(it.id); failed.complete(Unit)
            }, backupGraceMs = 750L, onBackup = { backups.add(it.id) })
            assertEquals("valid", winner?.id)
            assertEquals(listOf("bad-cdn"), rejected)
            assertEquals(listOf("backup"), backups)
        }
    }

    @Test fun successiveSelectionsDoNotRetainRejectedUrls() {
        val old = PlaybackRecoverySession("tx:1")
        assertTrue(old.rejectFailedStream("https://test.invalid/old", 1200))
        assertFalse(old.rejectFailedStream("https://test.invalid/old", 1200))
        assertTrue("https://test.invalid/old" in old.rejectedUrls)
        val next = PlaybackRecoverySession("tx:2")
        assertTrue(next.rejectedUrls.isEmpty())
        assertEquals(0, next.resumePositionMs)
    }

    @Test fun lossyArchiveIsNeverPromotedToLossless() {
        val mp3 = byteArrayOf(0xff.toByte(), 0xfb.toByte(), 0x90.toByte(), 0)
        val evidence = AudioHeader.inspect(mp3, 3_200_000L, 200_000L)
        assertEquals("MP3", evidence.format)
        assertEquals("128k", evidence.actual)
        assertFalse(evidence.actual == "flac" || evidence.actual == "flac24bit")
        assertNull(AudioHeader.inspect(byteArrayOf(1, 2, 3, 4), 20L, 200_000L).actual)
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
