package com.apple.android.music

import java.io.IOException

// Only metadata requests are integrated. No third-party login credentials, playback
// entitlement overrides, or invented tracks. Empty/invalid responses are distinct.
internal fun <T> searchFallback(vararg endpoints: Pair<String, () -> List<T>>): List<T> {
    val errors = mutableListOf<String>()
    for ((name, fetch) in endpoints) {
        if (Thread.currentThread().isInterrupted) throw kotlinx.coroutines.CancellationException("搜索已取消")
        try {
            val tracks = fetch()
            RuntimeLog.event("search.endpoint", "endpoint=$name records=${tracks.size}")
            if (tracks.isNotEmpty()) return tracks
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (error: Exception) {
            if (Thread.currentThread().isInterrupted) throw kotlinx.coroutines.CancellationException("搜索已取消")
            // Respect explicit rate limiting rather than multiplying requests.
            RuntimeLog.error("search.endpoint", "endpoint=$name rateLimited=${error.message.orEmpty().contains("HTTP 429")}", error)
            if (error.message.orEmpty().contains("HTTP 429")) throw error
            errors.add("$name: ${SourceResolutionPolicy.safeDiagnostic(error.message)}")
        }
    }
    if (errors.isNotEmpty()) throw IOException(errors.joinToString("；").take(250))
    return emptyList()
}

