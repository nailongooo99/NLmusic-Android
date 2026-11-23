package com.apple.android.music

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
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
import kotlin.math.floor

/** Android TYPE_APPLICATION_OVERLAY equivalent of LX desktopLyric; never asks for a broad file permission. */
class DesktopLyricsOverlay(private val context: Context) {
    private val window = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var view: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var song: MusicTrack? = null
    private var lyricJob: Job? = null
    private var lines: List<LyricLine> = emptyList()
    private var rendered = ""
    private var lastIndex = -2
    private var lastHighlight = -2
    private var prefs = DesktopLyricPreferences()
    private var lastWindowWidth = -1
    private var lastWindowHeight = -1

    private val ticker = object : Runnable {
        override fun run() {
            if (view == null) return
            // Multi-window resizing, display rotation and foldable posture changes
            // may happen while the player is backgrounded. Clamp the overlay to
            // its current display instead of keeping obsolete LayoutParams.
            val bounds = window.currentWindowMetrics.bounds
            if (bounds.width() != lastWindowWidth || bounds.height() != lastWindowHeight) {
                applySettings(prefs)
            }
            val player = MusicRuntime.player(context)
            if (player.track != song) onTrackChanged(player.track)
            // Read the live engine clock locally; never publish global Compose state.
            render(player.positionForLyrics())
            main.postDelayed(this, 320L)
        }
    }

    fun onTrackChanged(track: MusicTrack?) {
        if (track?.sameSong(song ?: track) == true && song != null &&
            (lines.isNotEmpty() || lyricJob?.isActive == true)) return
        song = track
        lines = emptyList()
        rendered = ""
        lastIndex = -2
        lastHighlight = -2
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
        lastHighlight = -2
        if (song == null || (lines.isEmpty() && lyricJob?.isActive != true))
            onTrackChanged(MusicRuntime.player(context).track)
        render(MusicRuntime.player(context).position)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attach() {
        val density = context.resources.displayMetrics.density
        val widget = TextView(context).apply {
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
            main.removeCallbacks(ticker)
            main.post(ticker)
        } catch (error: Exception) {
            android.util.Log.w("NailongDesktopLyrics", "Overlay permission or OEM restriction", error)
            view = null; lp = null
        }
    }

    private fun render(position: Int) {
        val widget = view ?: return
        val index = LyricsParser.activeIndex(lines, position.toLong())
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
        val timed = line?.words?.takeIf { line.hasTimedWords }
        var highlighted = 0
        if (timed != null && index >= 0) {
            for (word in timed) {
                val fraction = when {
                    position.toLong() < word.startMs -> 0f
                    word.durationMs <= 0 -> 1f
                    else -> ((position.toLong() - word.startMs).toFloat() / word.durationMs).coerceIn(0f, 1f)
                }
                val codepoints = word.text.codePointCount(0, word.text.length)
                highlighted += word.text.offsetByCodePoints(0, floor(codepoints * fraction).toInt())
                if (fraction < 1f) break
            }
        }
        if (text == rendered && index == lastIndex && highlighted == lastHighlight) return
        val changedLine = index != lastIndex
        lastIndex = index
        lastHighlight = highlighted
        rendered = text
        val color = runCatching { Color.parseColor(prefs.color) }.getOrDefault(Color.rgb(7, 197, 86))
        val string = SpannableStringBuilder(text)
        if (timed == null) {
            string.setSpan(ForegroundColorSpan(color), 0, primary.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else {
            string.setSpan(ForegroundColorSpan(Color.WHITE), 0, primary.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (highlighted > 0) string.setSpan(ForegroundColorSpan(color), 0,
                highlighted.coerceAtMost(primary.length), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (following.isNotEmpty()) string.setSpan(ForegroundColorSpan(Color.WHITE), primary.length,
            string.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (prefs.animate && changedLine && widget.text.isNotEmpty()) {
            widget.animate().cancel()
            widget.animate().alpha(0.45f).setDuration(75L).withEndAction {
                widget.text = string
                widget.animate().alpha(prefs.opacityPercent / 100f).setDuration(125L).start()
            }.start()
        } else {
            widget.animate().cancel()
            widget.text = string
        }
    }

    private fun dismiss() {
        lyricJob?.cancel()
        main.removeCallbacks(ticker)
        view?.let { runCatching { window.removeViewImmediate(it) } }
        view = null
        lp = null
        lastWindowWidth = -1
        lastWindowHeight = -1
        rendered = ""
    }
}
