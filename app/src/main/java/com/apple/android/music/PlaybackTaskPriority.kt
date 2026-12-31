package com.apple.android.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Only one optional resolver/probe may occupy the background lane.
 * Explicit playback cancels optional tasks, including checks waiting on a slot. */
internal object PlaybackTaskPriority {
    private val optional = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()
    private val permit = Semaphore(1)
    fun preempt() {
        optional.toList().forEach { it.cancel(CancellationException("前台播放优先")) }
    }
    suspend fun <T> background(block: suspend () -> T): T = coroutineScope {
        val job = requireNotNull(currentCoroutineContext()[Job])
        optional.add(job)
        try {
            while (MusicRuntime.resolving) delay(100L)
            permit.withPermit {
                while (MusicRuntime.resolving) delay(100L)
                block()
            }
        } finally { optional.remove(job) }
    }
}
