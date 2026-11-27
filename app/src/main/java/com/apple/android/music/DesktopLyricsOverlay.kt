package com.apple.android.music

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Path
import android.graphics.RectF
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/** Android TYPE_APPLICATION_OVERLAY equivalent of LX desktopLyric; never asks for a broad file permission. */
class DesktopLyricsOverlay(private val context: Context) {
    private val window = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var view: DesktopTimedLyricView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var song: MusicTrack? = null
    private var lyricJob: Job? = null
    private var lines: List<LyricLine> = emptyList()
    private var rendered = ""
    private var lastIndex = -2
    private var prefs = DesktopLyricPreferences()
    private var lastWindowWidth = -1
    private var lastWindowHeight = -1

    private var lastWindowCheck = 0L
    private val frameTicker = Choreographer.FrameCallback { tick() }
    private val idleTicker = Runnable { tick() }

    private fun stopTicker() {
        Choreographer.getInstance().removeFrameCallback(frameTicker)
        main.removeCallbacks(idleTicker)
    }

    private fun tick() {
        if (view == null) return
        val now = android.os.SystemClock.elapsedRealtime()
        // Window metrics are not a frame-rate operation; geometry and cue timing are independent.
        if (now - lastWindowCheck >= 320L) {
            lastWindowCheck = now
            val bounds = window.currentWindowMetrics.bounds
            if (bounds.width() != lastWindowWidth || bounds.height() != lastWindowHeight) applySettings(prefs)
        }
        val player = MusicRuntime.player(context)
        if (player.track != song) onTrackChanged(player.track)
        val position = player.positionForLyrics()
        render(position)
        if (view == null) return
        if (player.playing && lines.getOrNull(lastIndex)?.hasTimedWords == true) {
            Choreographer.getInstance().postFrameCallback(frameTicker)
        } else main.postDelayed(idleTicker, 90L)
    }

    fun onTrackChanged(track: MusicTrack?) {
        if (track?.sameSong(song ?: track) == true && song != null &&
            (lines.isNotEmpty() || lyricJob?.isActive == true)) return
        song = track
        lines = emptyList()
        rendered = ""
        lastIndex = -2
        lyricJob?.cancel()
        lyricJob = if (track != null && prefs.enabled) scope.launch {
            // If the source temporarily fails, do not freeze the overlay on a song
            // title forever. Retry a few times without spinning on network errors.
            for (attempt in 0..2) {
                try {
                    lines = LyricRepository.get(context, track)
                    if (lines.isNotEmpty()) break
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { lines = emptyList() }
                if (attempt < 2) delay(if (attempt == 0) 8_000L else 30_000L)
            }
            lastIndex = -2
        } else null
    }

    fun applySettings(next: DesktopLyricPreferences) {
        prefs = next
        if (!next.enabled || !Settings.canDrawOverlays(context)) { dismiss(); return }
        if (view == null) attach()
        val widget = view ?: return
        val params = lp ?: return
        val density = context.resources.displayMetrics.density
        val bounds = window.currentWindowMetrics.bounds
        lastWindowWidth = bounds.width()
        lastWindowHeight = bounds.height()
        val availableWidth = bounds.width().coerceAtLeast(1)
        val availableHeight = bounds.height().coerceAtLeast(1)
        val w = (availableWidth * next.widthPercent.coerceIn(30, 100) / 100f).toInt()
        params.width = w.coerceAtLeast((160 * density).toInt()).coerceAtMost(availableWidth)
        val visibleRows = if (next.singleLine) 1 else next.maxLines.coerceIn(1, 5)
        val preferredHeight = (density * (40f + next.fontSize * .255f * visibleRows)).toInt()
        val maxHeight = (availableHeight * .36f).toInt().coerceAtLeast(1)
        params.height = preferredHeight.coerceAtLeast((76 * density).toInt())
            .coerceAtMost(maxHeight)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            (if (next.locked) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0)
        // Android 12+ rejects touches passing through an opaque untrusted overlay.
        // An alpha below the system's 0.8 obscuring threshold preserves click-through.
        params.alpha = if (next.locked) .79f else 1f
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.x = next.offsetX.coerceIn(-availableWidth / 2, availableWidth / 2)
        params.y = next.offsetY.coerceIn(0, (availableHeight - params.height).coerceAtLeast(0))
        widget.textSize = (22f * next.fontSize / 100f).coerceIn(14f, 55f)
        widget.alpha = next.opacityPercent.coerceIn(10, 100) / 100f
        widget.maxLines = visibleRows
        widget.gravity = when (next.horizontal) {
            "left" -> Gravity.START
            "right" -> Gravity.END
            else -> Gravity.CENTER_HORIZONTAL
        } or when (next.vertical) {
            "middle" -> Gravity.CENTER_VERTICAL
            "bottom" -> Gravity.BOTTOM
            else -> Gravity.TOP
        }
        widget.setPadding((8 * density).toInt(), (10 * density).toInt(),
            (8 * density).toInt(), (10 * density).toInt())
        runCatching { window.updateViewLayout(widget, params) }
        lastIndex = -2
        if (song == null || (lines.isEmpty() && lyricJob?.isActive != true))
            onTrackChanged(MusicRuntime.player(context).track)
        render(MusicRuntime.player(context).positionForLyrics())
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attach() {
        val density = context.resources.displayMetrics.density
        val widget = DesktopTimedLyricView(context).apply {
            // Transparent text-only TYPE_APPLICATION_OVERLAY: no blur, border,
            // filled background, drop-shadow or recursive glass sampling.
            background = null
            setTextColor(Color.WHITE)
            setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            setSingleLine(false)
            isClickable = true
            contentDescription = "奶龙音乐桌面歌词，未锁定时可拖动"
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        var downX = 0f
        var downY = 0f
        var initialX = 0
        var initialY = 0
        widget.setOnTouchListener { _, event ->
            if (prefs.locked) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    initialX = params.x; initialY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val bounds = window.currentWindowMetrics.bounds
                    params.x = (initialX + event.rawX - downX).toInt()
                        .coerceIn(-bounds.width() / 2, bounds.width() / 2)
                    params.y = (initialY + event.rawY - downY).toInt()
                        .coerceIn(0, (bounds.height() - params.height).coerceAtLeast(0))
                    runCatching { window.updateViewLayout(widget, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val u = MusicRuntime.user(context)
                    u.updateSettings(u.settings.copy(desktop = u.settings.desktop.copy(
                        offsetX = params.x, offsetY = params.y)))
                    true
                }
                else -> false
            }
        }
        try {
            window.addView(widget, params)
            view = widget
            lp = params
            stopTicker()
            main.post(idleTicker)
        } catch (error: Exception) {
            android.util.Log.w("NailongDesktopLyrics", "Overlay permission or OEM restriction", error)
            view = null; lp = null
        }
    }

    private fun render(position: Int) {
        val widget = view ?: return
        val index = LyricsParser.activeIndex(lines, position.toLong())
        if (index == lastIndex && rendered.isNotEmpty()) {
            widget.updateClock(position.toLong())
            return
        }
        val line = lines.getOrNull(index) ?: lines.firstOrNull()
        // Never fall back to the track title. If the endpoint has no genuine timed
        // lyric, show an honest status rather than pretending the title is karaoke.
        val primary = line?.text?.takeIf { it.isNotBlank() }
            ?: if (lyricJob?.isActive == true) "正在加载歌词…" else "暂无可用逐字歌词"
        val allowed = if (prefs.singleLine) 1 else prefs.maxLines.coerceIn(1, 5)
        val following = if (allowed > 1 && index >= 0) (1 until allowed).mapNotNull { offset ->
            lines.getOrNull(index + offset)?.text?.takeIf { it.isNotBlank() }
        } else emptyList()
        val text = (listOf(primary) + following).joinToString("\n")
        val timed = line?.takeIf { it.hasTimedWords && index >= 0 }
        val changedLine = index != lastIndex || text != rendered
        val color = runCatching { Color.parseColor(prefs.color) }.getOrDefault(Color.rgb(7, 197, 86))
        if (changedLine) {
            val previous = lastIndex
            lastIndex = index
            rendered = text
            val string = SpannableStringBuilder(text)
            if (timed == null) string.setSpan(ForegroundColorSpan(color), 0, primary.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            widget.animate().cancel()
            widget.alpha = prefs.opacityPercent.coerceIn(10, 100) / 100f
            // Commit the new line immediately, then animate its opacity. No delayed end action
            // can replace a newer line or be repeatedly cancelled by karaoke progress.
            widget.setCue(string, timed, color)
            if (prefs.animate && previous >= 0 && previous != index) {
                widget.alpha *= .45f
                widget.animate().alpha(prefs.opacityPercent.coerceIn(10, 100) / 100f).setDuration(200L).start()
            }
        }
        widget.updateClock(position.toLong())
    }

    private fun dismiss() {
        lyricJob?.cancel()
        stopTicker()
        view?.let { runCatching { window.removeViewImmediate(it) } }
        view = null
        lp = null
        lastWindowWidth = -1
        lastWindowHeight = -1
        rendered = ""
    }
}

/** Native counterpart of the CurrentMusicX continuous half-em sweep. Keep the actual TextView
 * paragraph, bidi runs, and window sizing; only the draw shader changes on a display frame. */
private class DesktopTimedLyricView(context: Context) : TextView(context) {
    private data class Run(val word: Int, val bounds: RectF, val rtl: Boolean, val before: Float)
    private var cue: LyricLine? = null
    private var ink = Color.WHITE
    private var clock = 0L
    private var cachedLayout: android.text.Layout? = null
    private var cachedTextSize = 0f
    private var sweep: TimedLyricSweep? = null
    private var runs = emptyList<Run>()
    private val lit = Path()

    fun setCue(textValue: CharSequence, line: LyricLine?, color: Int) {
        cue = line
        ink = color
        cachedLayout = null
        text = textValue
    }

    fun updateClock(now: Long) {
        if (clock != now) {
            clock = now
            if (cue != null) postInvalidateOnAnimation()
        }
    }

    private fun prepare(paragraph: android.text.Layout, line: LyricLine) {
        val widths = FloatArray(line.words.size)
        val result = mutableListOf<Run>()
        var offset = 0
        for ((index, word) in line.words.withIndex()) {
            val end = (offset + word.text.length).coerceAtMost(paragraph.text.length)
            var cursor = offset
            while (cursor < end) {
                val row = paragraph.getLineForOffset(cursor)
                if (row >= maxLines) break
                val rowEnd = minOf(end, paragraph.getLineVisibleEnd(row))
                if (cursor >= rowEnd) { cursor++; continue }
                val rtl = paragraph.isRtlCharAt(cursor)
                var next = cursor + 1
                while (next < rowEnd && paragraph.isRtlCharAt(next) == rtl) next++
                val selection = Path()
                paragraph.getSelectionPath(cursor, next, selection)
                val bounds = RectF()
                selection.computeBounds(bounds, true)
                if (bounds.width() > 0f && bounds.height() > 0f) {
                    result += Run(index, bounds, rtl, widths[index])
                    widths[index] += bounds.width()
                }
                cursor = next
            }
            offset = end
        }
        runs = result
        sweep = TimedLyricSweep(line.words, widths, (textSize * .5f).coerceAtLeast(1f))
        cachedLayout = paragraph
        cachedTextSize = textSize
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val line = cue ?: return
        val paragraph = layout ?: return
        if (cachedLayout !== paragraph || cachedTextSize != textSize) prepare(paragraph, line)
        val sweep = sweep ?: return
        val edge = sweep.lineEdge(clock)
        val paint = paragraph.paint
        val originalColor = paint.color
        val originalShader = paint.shader
        val save = canvas.save()
        canvas.clipRect(compoundPaddingLeft.toFloat(), extendedPaddingTop.toFloat(),
            (width - compoundPaddingRight).toFloat(), (height - extendedPaddingBottom).toFloat())
        canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
        try {
            paint.color = Color.WHITE
            lit.reset()
            var hasLit = false
            for (run in runs) {
                val front = sweep.edgeForWord(clock, edge, run.word) - run.before
                if (front >= run.bounds.width()) {
                    lit.addRect(run.bounds, Path.Direction.CW)
                    hasLit = true
                } else if (front + sweep.feather > 0f) {
                    val x = if (run.rtl) run.bounds.right - front else run.bounds.left + front
                    val end = if (run.rtl) x - sweep.feather else x + sweep.feather
                    val layer = canvas.save()
                    canvas.clipRect(run.bounds)
                    paint.shader = LinearGradient(x, 0f, end, 0f, ink, ink and 0x00ffffff, Shader.TileMode.CLAMP)
                    paragraph.draw(canvas)
                    canvas.restoreToCount(layer)
                }
            }
            if (hasLit) {
                paint.shader = null
                paint.color = ink
                canvas.clipPath(lit)
                paragraph.draw(canvas)
            }
        } finally {
            paint.color = originalColor
            paint.shader = originalShader
            canvas.restoreToCount(save)
        }
    }
}
