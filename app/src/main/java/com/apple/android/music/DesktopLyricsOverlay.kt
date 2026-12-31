package com.apple.android.music

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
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
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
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
    private var overlayRoot: android.widget.FrameLayout? = null
    private var secureSurface: android.view.SurfaceView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var song: MusicTrack? = null
    private var lyricJob: Job? = null
    private var lines: List<LyricLine> = emptyList()
    private var rendered = ""
    private var lastIndex = -2
    private var lyricSelection = ""
    private var prefs = DesktopLyricPreferences()
    private var lastWindowWidth = -1
    private var lastWindowHeight = -1

    private var lastWindowCheck = 0L
    private var lastBackdropSample = 0L
    private var sampledInk: Int? = null
    private var backdropGeneration = 0L

    private fun updateUnplayedInk(widget: DesktopTimedLyricView, now: Long, sample: Boolean) {
        val choice = LyricDisplayPolicy.normalizeColor(prefs.unplayedColor)
        if (choice != "auto") {
            widget.setBaseInk(Color.parseColor(choice), false)
            return
        }
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val canSample = DesktopLyricBackdrop.canSample(widget)
        if (!canSample && sampledInk != null) {
            sampledInk = null
            backdropGeneration++
        }
        widget.setBaseInk(sampledInk ?: LyricDisplayPolicy.fallbackColor(dark), sampledInk == null)
        if (!sample || !canSample || InteractionNetworkGate.isBusy() || now - lastBackdropSample < 900L) return
        lastBackdropSample = now
        val generation = backdropGeneration
        DesktopLyricBackdrop.sample(widget, main, sampledInk) { ink ->
            // A late PixelCopy callback must not recolor a replaced/disabled overlay or
            // overwrite a newly selected explicit black/white setting.
            if (view === widget && generation == backdropGeneration && prefs.unplayedColor == "auto") {
                sampledInk = ink.takeIf { DesktopLyricBackdrop.canSample(widget) }
                updateUnplayedInk(widget, android.os.SystemClock.elapsedRealtime(), sample = false)
            }
        }
    }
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
            val current = MusicRuntime.player(context).track
            if (current != null && selectionKey(current) != lyricSelection) onTrackChanged(current)
            view?.let { widget ->
                val rate = MusicRuntime.user(context).settings.refreshRateHz
                val active = MusicRuntime.player(context).playing
                lp?.let { params ->
                    runCatching {
                        if (applyDesktopWindowFrameRate(params, widget, rate, active))
                            overlayRoot?.let { window.updateViewLayout(it, params) }
                    }
                }
                updateUnplayedInk(widget, now, sample = true)
            }
        }
        val player = MusicRuntime.player(context)
        if (player.track != song) onTrackChanged(player.track)
        val position = player.positionForLyrics()
        render(position)
        drawSecureLyrics()
        if (view == null) return
        if (player.playing && previewLines.getOrNull(lastIndex)?.hasTimedWords == true) {
            Choreographer.getInstance().postFrameCallback(frameTicker)
        } else main.postDelayed(idleTicker, 90L)
    }

    private fun selectionKey(track: MusicTrack): String {
        val user = MusicRuntime.user(context)
        return "${track.libraryKey}:${user.settings.lyricSource}:${user.settings.playerLyrics.publicMetadata}:${user.libraryLyricSource(track)?.libraryKey}"
    }
    fun onTrackChanged(track: MusicTrack?) {
        val selection = track?.let(::selectionKey).orEmpty()
        if (track == song && song != null && lyricSelection == selection &&
            (lines.isNotEmpty() || lyricJob?.isActive == true)) return
        song = track
        lyricSelection = selection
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
        if (prefs.unplayedColor != next.unplayedColor || prefs.offsetX != next.offsetX ||
            prefs.offsetY != next.offsetY || prefs.widthPercent != next.widthPercent ||
            prefs.fontSize != next.fontSize || prefs.maxLines != next.maxLines || prefs.singleLine != next.singleLine ||
            prefs.horizontal != next.horizontal || prefs.vertical != next.vertical) {
            sampledInk = null
            lastBackdropSample = 0L
            backdropGeneration++
        }
        if (prefs.hideOnCapture != next.hideOnCapture && view != null) dismiss()
        prefs = next
        if (!next.enabled || !Settings.canDrawOverlays(context)) { dismiss(); return }
        if (view == null) attach()
        val widget = view ?: return
        val params = lp ?: return
        val density = context.resources.displayMetrics.density
        val bounds = window.currentWindowMetrics.bounds
        if (bounds.width() != lastWindowWidth || bounds.height() != lastWindowHeight) {
            sampledInk = null
            lastBackdropSample = 0L
            backdropGeneration++
        }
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
        runCatching { overlayRoot?.let { window.updateViewLayout(it, params) } }
        updateUnplayedInk(widget, android.os.SystemClock.elapsedRealtime(), sample = false)
        lastIndex = -2
        if (song == null || (lines.isEmpty() && lyricJob?.isActive != true))
            onTrackChanged(MusicRuntime.player(context).track)
        render(MusicRuntime.player(context).positionForLyrics())
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attach() {
        val density = context.resources.displayMetrics.density
        val widget = DesktopTimedLyricView(context).apply {
            // Transparent text-only TYPE_APPLICATION_OVERLAY: no blur or filled background.
            // Automatic contrast uses a tiny local-window sample or a legibility shadow.
            background = null
            setTextColor(LyricDisplayPolicy.fallbackColor((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES))
            setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            setSingleLine(false)
            isClickable = true
            contentDescription = context.getString(R.string.desktop_lyric_accessibility)
        }
        val params = WindowManager.LayoutParams(
            (density * 200).toInt(),
            (density * 80).toInt(),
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
                    sampledInk = null
                    backdropGeneration++
                    lastBackdropSample = android.os.SystemClock.elapsedRealtime()
                    updateUnplayedInk(widget, lastBackdropSample, sample = false)
                    runCatching { overlayRoot?.let { window.updateViewLayout(it, params) } }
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
            val container = android.widget.FrameLayout(context)
            container.addView(widget, android.widget.FrameLayout.LayoutParams(-1, -1))
            // Only the lyric pixels are secure. Never mark the containing window secure.
            if (prefs.hideOnCapture) {
                widget.secureDrawingOnly = true
                val surface = android.view.SurfaceView(context).apply {
                    setZOrderOnTop(true)
                    setSecure(true)
                    holder.setFormat(PixelFormat.TRANSLUCENT)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    holder.addCallback(object : android.view.SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: android.view.SurfaceHolder) { drawSecureLyrics() }
                        override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) { drawSecureLyrics() }
                        override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {}
                    })
                }
                container.addView(surface, android.widget.FrameLayout.LayoutParams(-1, -1))
                secureSurface = surface
            }
            overlayRoot = container
            window.addView(container, params)
            view = widget
            lp = params
            stopTicker()
            main.post(idleTicker)
        } catch (error: Exception) {
            android.util.Log.w("NailongDesktopLyrics", "Overlay permission or OEM restriction", error)
            overlayRoot?.let { runCatching { window.removeViewImmediate(it) } }
            overlayRoot = null; secureSurface = null; view = null; lp = null
        }
    }

    private fun drawSecureLyrics() {
        val widget = view ?: return
        val holder = secureSurface?.holder ?: return
        if (!holder.surface.isValid || widget.width <= 0 || widget.height <= 0) return
        var canvas: Canvas? = null
        try {
            val frame = holder.lockCanvas() ?: return
            canvas = frame
            frame.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            val save = frame.saveLayerAlpha(0f, 0f, widget.width.toFloat(), widget.height.toFloat(),
                (widget.alpha * 255).toInt().coerceIn(0, 255))
            widget.drawSecure(frame)
            frame.restoreToCount(save)
        } catch (error: Exception) {
            android.util.Log.w("NailongDesktopLyrics", "Secure surface unavailable", error)
        } finally {
            canvas?.let { runCatching { holder.unlockCanvasAndPost(it) } }
        }
    }

    private var offsetCacheKey: Triple<String?, String?, Int>? = null
    private var offsetCacheValue = 0
    private var lastPreviewKey: Triple<List<LyricLine>, Int, Boolean>? = null
    private var lastPreviewTrack: MusicTrack? = null
    private var previewLines: List<LyricLine> = emptyList()
    private fun render(rawPosition: Int) {
        val player = MusicRuntime.player(context)
        val user = MusicRuntime.user(context)
        val key = Triple(song?.libraryKey, player.queueOriginTrack?.libraryKey, user.lyricOffsetGeneration)
        if (key != offsetCacheKey) {
            offsetCacheKey = key
            offsetCacheValue = song?.let { user.lyricOffset(it, player.queueOriginTrack) } ?: 0
        }
        val offset = offsetCacheValue
        val position = lyricTimelinePosition(rawPosition.toLong(), offset)
        val widget = view ?: return
        val raw = lines
        val previewKey = Triple(raw, player.duration, player.buffering)
        if (previewKey != lastPreviewKey || song != lastPreviewTrack) {
            lastPreviewKey = previewKey
            lastPreviewTrack = song
            previewLines = song?.let { previewLyrics(it, player.duration.toLong(), player.buffering, raw, "").first }.orEmpty()
            lastIndex = -2
        }
        val lines = previewLines
        val index = LyricsParser.activeIndex(lines, position)
        if (index == lastIndex && rendered.isNotEmpty()) {
            widget.updateClock(position.toLong())
            return
        }
        val line = lines.getOrNull(index)
        // Never fall back to the track title. If the endpoint has no genuine timed
        // lyric, show an honest status rather than pretending the title is karaoke.
        val primary = line?.text?.takeIf { it.isNotBlank() }
            ?: if (lyricJob?.isActive == true) context.getString(R.string.desktop_lyric_loading) else if (lines.isNotEmpty()) context.getString(R.string.desktop_lyric_waiting) else context.getString(R.string.desktop_lyric_unavailable)
        val allowed = if (prefs.singleLine) 1 else prefs.maxLines.coerceIn(1, 5)
        val following = if (allowed > 1 && index >= 0) (1 until allowed).mapNotNull { offset ->
            lines.getOrNull(index + offset)?.takeIf { it.text.isNotBlank() }
        } else emptyList()
        val alternating = line?.text?.isNotBlank() == true &&
            DesktopLyricWrapPolicy.alternating(prefs.wrapMode, allowed)
        val indices = if (alternating) DesktopLyricWrapPolicy.visibleIndices(index, lines.size, allowed, prefs.wrapMode)
            .filter { lines[it].text.isNotBlank() } else emptyList()
        val groups = if (alternating) indices.map { lines[it] }
            else listOfNotNull(line?.takeIf { it.text.isNotBlank() }) + following
        // Keep each translation with its original cue. The active cue can be the lower one.
        val bilingual = line?.text?.isNotBlank() == true && groups.any { it.translation.isNotBlank() }
        val display = if (alternating) alternatingCue(widget, groups, indices.indexOf(index))
            else if (bilingual) translatedCue(widget, groups, allowed)
            else DesktopCue(SpannableStringBuilder((listOf(primary) + following.map { it.text }).joinToString("\n")),
                primary.length, primary.length, allowed, false)
        updateCueLayout(widget, display.rows, display.bilingual)
        val text = display.text.toString()
        val timed = line?.takeIf { it.hasTimedWords && index >= 0 }
        val changedLine = index != lastIndex || text != rendered
        val color = runCatching { Color.parseColor(prefs.color) }.getOrDefault(Color.rgb(7, 197, 86))
        if (changedLine) {
            val previous = lastIndex
            lastIndex = index
            rendered = text
            val string = display.text
            if (timed == null && index >= 0 && line != null && display.primaryLength > 0)
                string.setSpan(ForegroundColorSpan(color), display.primaryStart,
                    display.primaryStart + display.primaryLength, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            widget.animate().cancel()
            widget.alpha = prefs.opacityPercent.coerceIn(10, 100) / 100f
            // Commit the new line immediately, then animate its opacity. No delayed end action
            // can replace a newer line or be repeatedly cancelled by karaoke progress.
            widget.setCue(string, timed, color, display.timedLength, display.primaryStart)
            // Do not fade the entire pair when the highlight changes rows: the next cue
            // must remain readable. The existing jump-mode animation is unchanged.
            if (prefs.animate && !alternating && previous >= 0 && previous != index) {
                widget.alpha *= .45f
                widget.animate().alpha(prefs.opacityPercent.coerceIn(10, 100) / 100f).setDuration(200L).start()
            }
        }
        widget.updateClock(position.toLong())
    }

    private data class DesktopCue(
        val text: SpannableStringBuilder, val primaryLength: Int, val timedLength: Int,
        val rows: Int, val bilingual: Boolean,
        val primaryStart: Int = 0,
    )

    /**
     * Alternating mode lays out complete cue groups, reserving space for the active
     * original and its translation even when the upper preview is very long.
     * The active character range excludes the other cue and every translation.
     */
    private fun alternatingCue(widget: TextView, groups: List<LyricLine>, active: Int): DesktopCue {
        val width = ((lp?.width ?: widget.width) - widget.paddingLeft - widget.paddingRight - 2).coerceAtLeast(1)
        val pad = widget.paddingTop + widget.paddingBottom
        val lineHeight = overlayLineHeight(widget)
        val availableHeight = lastWindowHeight.coerceAtLeast(1)
        val primaryPaint = TextPaint(widget.paint)
        val translationPaint = TextPaint(widget.paint).apply { textSize *= .75f }
        fun clean(value: String) = value.replace('\r', ' ').replace('\n', ' ')
        fun fit(value: String, paint: TextPaint, maxRows: Int): Pair<String, Int> {
            val result = StaticLayout.Builder.obtain(value, 0, value.length, paint, width)
                .setIncludePad(false).setBreakStrategy(widget.breakStrategy)
                .setHyphenationFrequency(widget.hyphenationFrequency)
                .setMaxLines(maxRows.coerceAtLeast(1)).setEllipsize(TextUtils.TruncateAt.END).build()
            val last = result.lineCount - 1
            val end = if (last >= 0 && result.getEllipsisCount(last) > 0)
                result.getLineStart(last) + result.getEllipsisStart(last) else value.length
            return (if (end < value.length) value.take(end) + "…" else value) to result.lineCount.coerceAtLeast(1)
        }
        fun minimum(group: LyricLine) = if (group.translation.isNotBlank()) 2 else 1
        val essential = groups.take(maxOf(2, active + 1)).sumOf { minimum(it) }
        val cap = maxOf((availableHeight * .36f).toInt(), pad + lineHeight * (essential + 1))
            .coerceAtMost(availableHeight)
        // On small windows prioritize original lyrics; translations use remaining rows.
        val budget = ((cap - pad) / lineHeight - 1).coerceAtLeast(minOf(groups.size, 2))
        val essentialTranslations = essential - minOf(groups.size, maxOf(2, active + 1))
        val visibleGroups = groups.take(maxOf(minOf(groups.size, 2), budget - essentialTranslations))
        val text = SpannableStringBuilder()
        var rows = 0
        var primaryStart = 0
        var primaryLength = 0
        var timedLength = 0
        for ((slot, group) in visibleGroups.withIndex()) {
            val remaining = budget - rows
            if (remaining <= 0) break
            // Reserve one row for every remaining original that can fit, then the
            // active translation before spending spare rows on wrapped preview text.
            val futureOriginals = minOf(visibleGroups.lastIndex - slot, (remaining - 1).coerceAtLeast(0))
            val reserveActiveTranslation = if (slot < active && groups[active].translation.isNotBlank() &&
                remaining > futureOriginals + 1) 1 else 0
            val available = (remaining - futureOriginals - reserveActiveTranslation).coerceAtLeast(1)
            val translation = clean(group.translation).trim()
            val translationRows = if (translation.isNotBlank() && available >= 2)
                fit(translation, translationPaint, (available / 2).coerceAtLeast(1)).second else 0
            val original = clean(group.text)
            val (shown, used) = fit(original, primaryPaint, available - translationRows)
            if (text.isNotEmpty()) text.append('\n')
            val start = text.length
            text.append(shown)
            rows += used
            if (slot == active) {
                primaryStart = start
                primaryLength = shown.length
                timedLength = if (shown != original && shown.endsWith("…")) shown.length - 1 else shown.length
            }
            if (translationRows > 0) {
                val (translated, usedTranslation) = fit(translation, translationPaint, translationRows)
                text.append('\n')
                val translationStart = text.length
                text.append(translated)
                text.setSpan(RelativeSizeSpan(.75f), translationStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                rows += usedTranslation
            }
        }
        // Measured rows also size non-bilingual alternating cues, avoiding a clipped lower line.
        return DesktopCue(text, primaryLength, timedLength, rows.coerceAtLeast(1), true, primaryStart)
    }

    private fun overlayLineHeight(widget: TextView): Int {
        val metrics = widget.paint.fontMetricsInt
        return maxOf(1, widget.lineHeight, metrics.bottom - metrics.top)
    }

    /** Count wrapped rows using the same native TextView font and break policy. Ellipsize only
     * when the window cannot fit the whole cue. Single-line mode means one original cue plus
     * its translation, never a translation hidden behind the next lyric. */
    private fun translatedCue(widget: TextView, groups: List<LyricLine>, allowed: Int): DesktopCue {
        val width = ((lp?.width ?: widget.width) - widget.paddingLeft - widget.paddingRight - 2).coerceAtLeast(1)
        val pad = widget.paddingTop + widget.paddingBottom
        val lineHeight = overlayLineHeight(widget)
        val availableHeight = lastWindowHeight.coerceAtLeast(1)
        val firstRows = if (groups.first().translation.isNotBlank()) 2 else 1
        val normalCap = (availableHeight * .36f).toInt()
        val cap = maxOf(normalCap, pad + lineHeight * (firstRows + 1)).coerceAtMost(availableHeight)
        val budget = ((cap - pad) / lineHeight - 1).coerceAtLeast(firstRows)
        val primaryPaint = TextPaint(widget.paint)
        val translationPaint = TextPaint(widget.paint).apply { textSize *= .75f }
        fun clean(value: String) = value.replace('\r', ' ').replace('\n', ' ')
        fun layout(value: String, paint: TextPaint, maxRows: Int = Int.MAX_VALUE): StaticLayout {
            val builder = StaticLayout.Builder.obtain(value, 0, value.length, paint, width)
                .setIncludePad(false)
                .setBreakStrategy(widget.breakStrategy).setHyphenationFrequency(widget.hyphenationFrequency)
            if (maxRows != Int.MAX_VALUE) builder.setMaxLines(maxRows).setEllipsize(TextUtils.TruncateAt.END)
            return builder.build()
        }
        fun fit(value: String, paint: TextPaint, maxRows: Int): Pair<String, Int> {
            val result = layout(value, paint, maxRows)
            val last = result.lineCount - 1
            val end = if (last >= 0 && result.getEllipsisCount(last) > 0)
                result.getLineStart(last) + result.getEllipsisStart(last) else value.length
            return (if (end < value.length) value.take(end) + "…" else value) to result.lineCount.coerceAtLeast(1)
        }

        val text = SpannableStringBuilder()
        var rows = 0
        var primaryLength = 0
        var timedLength = 0
        for ((index, group) in groups.take(allowed).withIndex()) {
            val primary = clean(group.text)
            val translation = clean(group.translation).trim()
            val remaining = budget - rows
            if (remaining < (if (translation.isNotBlank()) 2 else 1)) break
            val translationRows = if (translation.isBlank()) 0 else
                layout(translation, translationPaint, (remaining / 2).coerceAtLeast(1)).lineCount.coerceAtLeast(1)
            val (original, originalRows) = fit(primary, primaryPaint,
                if (prefs.singleLine) 1 else (remaining - translationRows).coerceAtLeast(1))
            if (text.isNotEmpty()) text.append('\n')
            text.append(original)
            rows += originalRows
            if (index == 0) {
                primaryLength = original.length
                // Never paint the separator, ellipsis or the translated text as timed words.
                timedLength = if (original != primary && original.endsWith("…")) original.length - 1 else original.length
            }
            if (translation.isNotBlank()) {
                val (translated, used) = fit(translation, translationPaint,
                    if (prefs.singleLine) 1 else (budget - rows).coerceAtLeast(1))
                text.append('\n')
                val start = text.length
                text.append(translated)
                text.setSpan(RelativeSizeSpan(.75f), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                rows += used
            }
        }
        return DesktopCue(text, primaryLength, timedLength, rows.coerceAtLeast(firstRows), true)
    }

    /** Window geometry changes only with cue/settings, not with the per-frame karaoke clock. */
    private fun updateCueLayout(widget: DesktopTimedLyricView, rows: Int, bilingual: Boolean) {
        val params = lp ?: return
        val density = context.resources.displayMetrics.density
        val availableHeight = lastWindowHeight.coerceAtLeast(1)
        val originalRows = if (prefs.singleLine) 1 else prefs.maxLines.coerceIn(1, 5)
        val originalHeight = (density * (40f + prefs.fontSize * .255f * originalRows)).toInt()
            .coerceAtLeast((76 * density).toInt())
            .coerceAtMost((availableHeight * .36f).toInt().coerceAtLeast(1))
        val needed = if (bilingual) maxOf(originalHeight,
            widget.paddingTop + widget.paddingBottom + overlayLineHeight(widget) * (rows + 1))
            .coerceAtMost(availableHeight) else originalHeight
        val visibleRows = if (bilingual) rows else originalRows
        if (widget.maxLines != visibleRows) widget.maxLines = visibleRows
        if (params.height == needed) return
        params.height = needed
        params.y = params.y.coerceIn(0, (availableHeight - needed).coerceAtLeast(0))
        sampledInk = null
        lastBackdropSample = 0L
        backdropGeneration++
        runCatching { overlayRoot?.let { window.updateViewLayout(it, params) } }
        updateUnplayedInk(widget, android.os.SystemClock.elapsedRealtime(), sample = false)
    }

    private fun dismiss() {
        lyricJob?.cancel()
        stopTicker()
        overlayRoot?.let { runCatching { window.removeViewImmediate(it) } }
        overlayRoot = null
        secureSurface = null
        view = null
        lp = null
        lastWindowWidth = -1
        lastWindowHeight = -1
        lastBackdropSample = 0L
        sampledInk = null
        backdropGeneration++
        rendered = ""
    }
}

/** Native counterpart of the CurrentMusicX continuous half-em sweep. Keep the actual TextView
 * paragraph, bidi runs, and window sizing; only the draw shader changes on a display frame. */
private class DesktopTimedLyricView(context: Context) : TextView(context) {
    private data class Run(val word: Int, val bounds: RectF, val rtl: Boolean, val before: Float)
    private var cue: LyricLine? = null
    private var timedStart = 0
    private var timedEnd = 0
    private var ink = Color.WHITE
    private var clock = 0L
    private var cachedLayout: android.text.Layout? = null
    private var cachedTextSize = 0f
    private var sweep: TimedLyricSweep? = null
    private var runs = emptyList<Run>()
    private val lit = Path()
    private var contrastShadow = false

    /** LX uses independent played/unplayed colors. TextView's base ink covers the
     * unsung portion and following lines; the existing shader paints played words. */
    fun setBaseInk(color: Int, outline: Boolean) {
        if (currentTextColor == color && contrastShadow == outline) return
        contrastShadow = outline
        setTextColor(color)
        val radius = if (outline) 1.6f * resources.displayMetrics.density else 0f
        setShadowLayer(radius, 0f, 0f, if (!outline) Color.TRANSPARENT
            else if (color == Color.BLACK) Color.WHITE else Color.BLACK)
        invalidate()
    }

    fun setCue(textValue: CharSequence, line: LyricLine?, color: Int, primaryLength: Int, primaryStart: Int) {
        cue = line
        timedStart = primaryStart.coerceIn(0, textValue.length)
        timedEnd = timedStart + primaryLength.coerceIn(0, textValue.length - timedStart)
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
        var offset = timedStart
        for ((index, word) in line.words.withIndex()) {
            if (offset >= timedEnd) break
            val end = (offset + word.text.length).coerceAtMost(minOf(timedEnd, paragraph.text.length))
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

    var secureDrawingOnly = false
    private var drawingSecure = false
    fun drawSecure(canvas: Canvas) {
        drawingSecure = true
        try { draw(canvas) } finally { drawingSecure = false }
    }

    override fun onDraw(canvas: Canvas) {
        if (secureDrawingOnly && !drawingSecure) return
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
