package com.apple.android.music

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** One absolute monotonic deadline for wait + execution. The caller bounds admission
 * (pending ledger) and cancels the real socket; this class owns only active leases. */
internal class BoundedHttpScheduler(maxActive: Int, private val now: () -> Long) {
    private val active = Semaphore(maxActive)
    suspend fun <T> execute(deadlineMs: Long, request: suspend () -> T): T? {
        val remaining = deadlineMs - now()
        if (remaining <= 0) return null
        return withTimeoutOrNull(remaining) {
            active.withPermit {
                if (deadlineMs <= now()) null else request()
            }
        }
    }
}
