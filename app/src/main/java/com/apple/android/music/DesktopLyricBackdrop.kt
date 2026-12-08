package com.apple.android.music

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.view.PixelCopy
import android.view.View
import android.view.Window
import java.lang.ref.WeakReference

/** The overlay permission does not grant screen capture. Only sample our own focused
 * Activity's window, never another app, and never store or transmit pixel data. */
internal object DesktopLyricBackdrop {
    private var active = WeakReference<Window>(null)
    private var pending = false
    fun foreground(window: Window) { active = WeakReference(window) }
    fun background(window: Window) { if (active.get() === window) active.clear() }

    private fun focusedWindow(): Window? = active.get()?.takeIf {
        it.decorView.isAttachedToWindow && it.decorView.hasWindowFocus() &&
            (it.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE) == 0
    }
    fun canSample(target: View): Boolean = focusedWindow()?.let {
        target.isAttachedToWindow && target.display?.displayId == it.decorView.display?.displayId
    } == true

    /** One tiny asynchronous sample, at most one outstanding request. Coordinates are
     * translated from overlay screen position into the Activity's window. */
    fun sample(target: View, handler: Handler, previous: Int?, result: (Int?) -> Unit) {
        val source = focusedWindow() ?: return result(null)
        if (!canSample(target) || pending || target.width <= 0 || target.height <= 0) return
        val overlay = IntArray(2).also(target::getLocationOnScreen)
        val origin = IntArray(2).also(source.decorView::getLocationOnScreen)
        val x = overlay[0] - origin[0]; val y = overlay[1] - origin[1]
        val width = target.width; val height = target.height
        val bounds = Rect(x, y, x + width, y + height)
        if (!bounds.intersect(0, 0, source.decorView.width, source.decorView.height)) return result(null)
        val bitmap = Bitmap.createBitmap(16, 12, Bitmap.Config.ARGB_8888)
        pending = true
        try {
            PixelCopy.request(source, bounds, bitmap, { code ->
                pending = false
                val ink = try {
                    if (code == PixelCopy.SUCCESS && focusedWindow() === source && canSample(target)) {
                        val now = IntArray(2).also(target::getLocationOnScreen)
                        if (!now.contentEquals(overlay) || target.width != width || target.height != height) null else {
                            val pixels = IntArray(16 * 12)
                            bitmap.getPixels(pixels, 0, 16, 0, 0, 16, 12)
                            LyricDisplayPolicy.contrastColor(pixels, previous)
                        }
                    } else null
                } catch (_: Exception) { null }
                finally { bitmap.recycle() }
                result(ink)
            }, handler)
        } catch (_: Exception) {
            pending = false
            bitmap.recycle()
            result(null)
        }
    }
}
