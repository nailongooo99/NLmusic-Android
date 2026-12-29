package com.apple.android.music

import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Compose's root pointer observer bounds the deferral of optional background work.
 * Foreground requests and already-open streams must not wait for touch inactivity.
 * A blocking call is used ONLY by existing background-I/O URLConnection call sites.
 */
internal object InteractionNetworkGate {
    @Volatile private var touching = false
    @Volatile private var lastRelease = 0L
    @Volatile private var scrolling = false
    @Volatile private var animating = false
    private const val QUIET_MS = 180L
    private const val MAX_DEFER_MS = 900L

    fun startTouch() { touching = true }
    fun finishTouch() {
        // Publish the quiet-period deadline before clearing the volatile touch flag.
        lastRelease = SystemClock.uptimeMillis()
        touching = false
    }
    fun setPageScrolling(value: Boolean) {
        if (scrolling && !value) lastRelease = SystemClock.uptimeMillis()
        scrolling = value
    }
    fun setPageAnimating(value: Boolean) {
        if (animating && !value) lastRelease = SystemClock.uptimeMillis()
        animating = value
    }
    fun isBusy(): Boolean = touching || scrolling || animating ||
        SystemClock.uptimeMillis() - lastRelease < QUIET_MS

    suspend fun awaitIdle() {
        val deadline = SystemClock.uptimeMillis() + MAX_DEFER_MS
        while (isBusy() && SystemClock.uptimeMillis() < deadline) delay(32)
    }

    fun awaitIdleOnWorker() {
        if (Looper.myLooper() == Looper.getMainLooper())
            throw IOException("交互期间不允许在界面线程发起网络请求")
        val deadline = SystemClock.uptimeMillis() + MAX_DEFER_MS
        while (isBusy() && SystemClock.uptimeMillis() < deadline) {
            if (Thread.currentThread().isInterrupted) throw IOException("网络任务已取消")
            try { Thread.sleep(32) } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("网络任务已取消", e)
            }
        }
    }

    /** Limit memory and check cancellation between reads; never suspend an open response. */
    @Suppress("UNUSED_PARAMETER")
    fun readLimited(input: InputStream, maximum: Int, deferForInteraction: Boolean = true): ByteArray {
        val output = ByteArrayOutputStream(minOf(maximum, 16384))
        val buf = ByteArray(8192)
        while (output.size() <= maximum) {
            // Never suspend with a network response open. Optional tasks defer before connecting.
            if (Thread.currentThread().isInterrupted) throw IOException("网络任务已取消")
            val n = input.read(buf, 0, minOf(buf.size, maximum + 1 - output.size()))
            if (n < 0) break
            if (n == 0) continue
            output.write(buf, 0, n)
        }
        return output.toByteArray()
    }
}
