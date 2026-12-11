package com.apple.android.music

import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicInteger

fun main() = runBlocking {
    val pool = SourceSlotPool(listOf("A", "B"))
    check(pool.borrow({ it == "B" }) { it } == "B")
    val active = AtomicInteger()
    val peak = AtomicInteger()
    val leases = mutableSetOf<String>()
    coroutineScope {
        repeat(20) {
            launch(Dispatchers.Default) {
                pool.borrow({ false }) { slot ->
                    synchronized(leases) { check(leases.add(slot)) }
                    val count = active.incrementAndGet(); peak.accumulateAndGet(count, ::maxOf)
                    try { delay(15) }
                    finally { active.decrementAndGet(); synchronized(leases) { check(leases.remove(slot)) } }
                }
            }
        }
    }
    check(peak.get() == 2)
    val blocked = CompletableDeferred<Unit>()
    val started = CompletableDeferred<Unit>()
    val busy = launch { pool.borrow({ false }) { started.complete(Unit); blocked.await() } }
    started.await()
    val busy2 = launch { pool.borrow({ false }) { awaitCancellation() } }
    delay(10)
    val cancelled = launch { pool.borrow({ false }) { error("Cancelled waiter ran") } }
    delay(10); cancelled.cancelAndJoin(); busy2.cancelAndJoin(); blocked.complete(Unit); busy.join()
    check(pool.borrow({ it == "A" }) { it } == "A")
    check(pool.borrow({ it == "B" }) { it } == "B")
    val loserCancelled = CompletableDeferred<Unit>()
    val failed = mutableListOf<String>()
    val winner = firstSourceResult(listOf("fail", "slow", "good"), attempt = { name ->
        when(name) {
            "fail" -> { delay(5); "bad" }
            "slow" -> try { awaitCancellation() } finally { loserCancelled.complete(Unit) }
            else -> { delay(30); "valid" }
        }
    }, succeeds = { it == "valid" }, onFailure = { failed.add(it) })
    check(winner == "valid" && failed == listOf("bad") && loserCancelled.isCompleted)
    check(firstSourceResult(listOf(1,2), { it }, { false }, {}) == null)
    val calls = mutableListOf<String>()
    check(searchFallback("empty" to { calls.add("empty"); emptyList<Int>() },
        "error" to { calls.add("error"); throw java.io.IOException("bad JSON") },
        "valid" to { calls.add("valid"); listOf(1) }) == listOf(1))
    check(calls == listOf("empty", "error", "valid"))
    check(searchFallback("empty" to { emptyList<Int>() }).isEmpty())
    check(runCatching { searchFallback<Int>("429" to { throw java.io.IOException("HTTP 429") },
        "unused" to { error("rate limit must stop fallback") }) }.exceptionOrNull() is java.io.IOException)
    check(runCatching { searchFallback<Int>("cancel" to { throw CancellationException("cancelled") },
        "unused" to { error("cancel must stop fallback") }) }.exceptionOrNull() is CancellationException)
    println("PASS metadata fallback on empty/error, true empty, cancellation and HTTP 429 stop")
    println("PASS slot isolation, 20 concurrent leases, peak=2, preferred warm slot, cancelled waiters, loser cancellation and all-failure fallback")
}
