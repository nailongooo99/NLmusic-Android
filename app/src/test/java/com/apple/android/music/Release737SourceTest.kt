package com.apple.android.music

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class Release737SourceTest {
    private fun now() = System.nanoTime() / 1_000_000L

    @Test fun twelveParallelHttpRequestsWaitForSixSlotsAndRelease() = runBlocking {
        withTimeout(5_000L) {
            val scheduler = BoundedHttpScheduler(6, ::now)
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val entered = AtomicInteger()
            val release = CompletableDeferred<Unit>()
            val jobs = List(12) { index -> async {
                scheduler.execute(now() + 3_000L) {
                    val count = active.incrementAndGet()
                    peak.accumulateAndGet(count, ::maxOf)
                    entered.incrementAndGet()
                    try { release.await(); index } finally { active.decrementAndGet() }
                }
            } }
            while (entered.get() < 6) yield()
            assertEquals(6, entered.get())
            release.complete(Unit)
            assertEquals((0..11).toList(), jobs.awaitAll())
            assertEquals(6, peak.get())
            assertEquals(0, active.get())
        }
    }

    @Test fun cancelledAndTimedOutWaitersDoNotLeakPermits() = runBlocking {
        withTimeout(5_000L) {
            val scheduler = BoundedHttpScheduler(1, ::now)
            val entered = CompletableDeferred<Unit>()
            val busy = launch { scheduler.execute(now() + 3_000L) { entered.complete(Unit); awaitCancellation() } }
            entered.await()
            val expired = async { scheduler.execute(now() + 50L) { error("expired request got lease") } }
            val cancelled = launch { scheduler.execute(now() + 3_000L) { error("cancelled request got lease") } }
            cancelled.cancelAndJoin()
            assertNull(expired.await())
            busy.cancelAndJoin()
            assertEquals("ok", scheduler.execute(now() + 500L) { "ok" })
        }
    }

    @Test fun mixedThirteenSourceAttemptsKeepSlowValidCandidate() = runBlocking {
        withTimeout(5_000L) {
            val workers = Semaphore(2)
            val failures = mutableListOf<Int>()
            val winner = firstSourceResult((1..13).toList(), attempt = { i ->
                workers.withPermit {
                    delay(if (i == 13) 250L else 5L)
                    i to (i == 13)
                }
            }, succeeds = { it.second }, onFailure = { failures.add(it.first) })
            assertEquals(13 to true, winner)
            assertEquals(12, failures.size)
        }
    }

    @Test fun previewAndQualityPoliciesRemainExplicit() {
        for (ms in listOf(6_000L, 24_000L, 30_000L, 44_000L)) {
            assertTrue(PreviewDurationPolicy.isPreview(ms, 180_000L))
            assertFalse(PreviewDurationPolicy.isPreview(ms, ms))
        }
        assertFalse(PreviewDurationPolicy.isPreview(24_000, 0))
        assertEquals(3, PreviewDurationPolicy.MAX_OTHER_PLATFORMS)
        assertEquals(listOf("320k"), AudioQualityPolicy.attempts("320k"))
        assertEquals(listOf("flac24bit"), AudioQualityPolicy.attempts("Hi-Res"))
        assertTrue(AudioQualityPolicy.attempts("not-a-tier").isEmpty())
        assertNull(DownloadQuality.fromIdOrNull("not-a-tier"))
        assertEquals(DownloadQuality.HIRES, DownloadQuality.fromIdOrNull("hires"))
        assertEquals("hires", SourceResolutionPolicy.offeredQuality("flac24bit", setOf("hires")))
        assertNull(SourceResolutionPolicy.offeredQuality("flac", setOf("128k")))
    }
}
