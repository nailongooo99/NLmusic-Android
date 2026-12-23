package com.apple.android.music

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** Player/service-owned conflated state: no stale play history queue after a song changes. */
internal object CurrentListeningPublisher {
    private data class Desired(val context: Context, val song: MusicTrack?, val playing: Boolean, val duration: Long, val view: CurrentMusicAccess.View)
    private val changes = Channel<Desired>(Channel.CONFLATED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var previous = ""
    private var deliveredAt = 0L
    init {
        scope.launch {
            for (desired in changes) {
                try {
                    if (!desired.view.ready || desired.view === CurrentMusicAccess.view.value)
                        CurrentMusicAccess.syncListening(desired.context, desired.song, desired.playing, desired.duration)
                }
                catch (c: CancellationException) { throw c }
                catch (_: Exception) { /* no effect on local playback */ }
            }
        }
    }
    // Called exclusively by the player (main looper). Throttle stable state; send edges immediately.
    fun observe(context: Context, song: MusicTrack?, playing: Boolean, duration: Long) {
        val view = CurrentMusicAccess.view.value
        if (view.ready && !view.report) { previous = ""; return }
        val current = "${view.server}:${view.label}:${view.report}:${song?.libraryKey}:$playing"
        val now = SystemClock.elapsedRealtime()
        if (current == previous && now - deliveredAt < 5_000L) return
        previous = current
        deliveredAt = now
        changes.trySend(Desired(context.applicationContext, song, playing, duration, view))
    }
}
