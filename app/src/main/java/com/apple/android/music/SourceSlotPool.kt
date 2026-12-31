package com.apple.android.music

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Bounded leases: a cancelled waiter cannot lose or duplicate a WebView slot. */
internal class SourceSlotPool<T>(slots: List<T>) {
    private val permits = Semaphore(slots.size)
    private val registry = Mutex()
    private val idle = slots.toMutableList()

    suspend fun <R> borrow(preferred: (T) -> Boolean, use: suspend (T) -> R): R = permits.withPermit {
        val slot = registry.withLock {
            idle.removeAt(idle.indexOfFirst(preferred).takeIf { it >= 0 } ?: 0)
        }
        try { use(slot) }
        finally { withContext(NonCancellable) { registry.withLock { idle.add(slot) } } }
    }
}

/** Select a completed, valid result, not the first response/error. Cancel losing work. */
internal suspend fun <C, R> firstSourceResult(candidates: List<C>, attempt: suspend (C) -> R,
                                               succeeds: (R) -> Boolean,
                                               onFailure: suspend (R) -> Unit,
                                               backupGraceMs: Long = 0L,
                                               onBackup: suspend (R) -> Unit = {}): R? = coroutineScope {
    val tasks = candidates.map { candidate -> async { attempt(candidate) } }.toMutableList()
    try {
        while (tasks.isNotEmpty()) {
            val (task, result) = select<Pair<Deferred<R>, R>> {
                tasks.forEach { current -> current.onAwait { current to it } }
            }
            tasks.remove(task)
            if (succeeds(result)) {
                if (backupGraceMs > 0L && tasks.isNotEmpty()) {
                    withTimeoutOrNull(backupGraceMs) {
                        var retained = 0
                        while (tasks.isNotEmpty() && retained < 2) {
                            val (backupTask, backup) = select<Pair<Deferred<R>, R>> {
                                tasks.forEach { current -> current.onAwait { current to it } }
                            }
                            tasks.remove(backupTask)
                            if (succeeds(backup)) { onBackup(backup); retained++ }
                            else onFailure(backup)
                        }
                    }
                }
                return@coroutineScope result
            }
            onFailure(result)
        }
        null
    } finally { tasks.forEach { it.cancel() } }
}
