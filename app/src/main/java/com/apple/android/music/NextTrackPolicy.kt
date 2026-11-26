package com.apple.android.music

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Based on CurrentMusicX's preloading network guard and equal-power transition fallback. */
internal object NextTrackPolicy {
    fun canPreload(context: Context, allowMetered: Boolean): Boolean = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return@runCatching false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return@runCatching false
        if (!allowMetered && manager.isActiveNetworkMetered) return@runCatching false
        val power = context.getSystemService(PowerManager::class.java)
        if (power?.isPowerSaveMode == true) return@runCatching false
        if (manager.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED &&
            !MusicRuntime.isForeground) return@runCatching false
        true
    }.getOrDefault(false)

    /** CurrentMusicX uses 5s for smart mode when PCM energy probes are unavailable. */
    fun durationMs(mode: SongTransition, outgoingMs: Long, incomingMs: Long): Long {
        if (mode == SongTransition.NONE || outgoingMs < 2000 || incomingMs < 2000) return 0
        val base = if (mode == SongTransition.SMART) 5000L else 3500L
        return minOf(base, outgoingMs / 3, incomingMs / 3).coerceAtLeast(250L)
    }

    /** Same equal-power trigonometric envelope as CurrentMusicX (both endpoints smooth). */
    fun gains(fraction: Float): Pair<Float, Float> {
        val p = fraction.coerceIn(0f, 1f).toDouble()
        return cos(p * PI / 2).toFloat() to sin(p * PI / 2).toFloat()
    }
}
