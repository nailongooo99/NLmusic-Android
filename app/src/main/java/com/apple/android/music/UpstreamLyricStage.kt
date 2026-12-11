package com.apple.android.music

import android.graphics.Bitmap
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.LyricSubline
import com.github.mytv.music.data.Song
import com.github.mytv.music.ui.ParsedLyrics
import com.github.mytv.music.ui.player.stage.*
import com.github.mytv.music.ui.player.stage.stageLine
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.flow.collect

/**
 * Real myMusic renderer, isolated inside the existing NLmusic lyric pane.
 * No second navigation shell, provider session or independent media player.
 */
@Composable
internal fun UpstreamLyricStage(
    player: AudioPlayer, song: MusicTrack, lines: List<LyricLine>, position: State<Int>,
    translated: Boolean, roman: Boolean, prefs: PlayerLyricPreferences,
    artwork: Bitmap?, coverTone: Color, motionAllowed: Boolean, seek: (Int) -> Unit,
    modifier: Modifier = Modifier,
    safeBoundsInRoot: Rect? = null,
) {
    val context = LocalContext.current
    StageDevice.resolve(context)
    val mode = remember(prefs.animation) { LyricVisualizers.byId(prefs.animation.upstreamId) }
    val settings = remember(mode, prefs.stageSettings) {
        SettingValues(mode.settings, prefs.stageSettings[mode.id].orEmpty())
    }
    val stageSong = remember(song.title, song.artist, song.cover) {
        Song(song.title, song.artist, song.cover.takeIf(SafeNet::validHttps).orEmpty())
    }
    val stageLines = remember(lines, translated, roman) {
        val sorted = lines.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
        val mapped = sorted.map { line ->
            com.github.mytv.music.ui.LyricLine(line.startMs, line.text,
                line.words.filter { it.durationMs > 0 }.map {
                    com.github.mytv.music.ui.LyricWord(it.startMs,
                        it.startMs + it.durationMs.coerceAtLeast(1L), it.text)
                },
                if (translated) line.translation else "", if (roman) line.romanization else "")
        }
        // Same-timestamp voices should not shorten each other to 1 ms.
        val next = LongArray(mapped.size) { -1L }
        var boundary = -1L
        for (i in mapped.lastIndex downTo 0) {
            if (i < mapped.lastIndex && mapped[i + 1].timeMs > mapped[i].timeMs)
                boundary = mapped[i + 1].timeMs
            next[i] = boundary
        }
        mapped.mapIndexed { i, line -> stageLine(i, line, next[i].takeIf { it >= 0 }) }
    }
    val clock = remember(song.platform, song.id) { StageClock() }
    val animationTime = remember(song.platform, song.id) { longArrayOf(0L) }
    val currentIndex = remember(stageLines, clock) { derivedStateOf { stageLineIndex(stageLines, clock.ms) } }
    val paused = rememberUpdatedState(!player.playing)
    val reduce = !motionAllowed
    val tv = remember(context) {
        (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType ==
            Configuration.UI_MODE_TYPE_TELEVISION
    }
    val audioWanted = !reduce && (mode.wantsAudio(settings) || (prefs.coverBackground && mode.paintsLatent))
    val audio = remember(mode, song.platform, song.id, audioWanted) { if (audioWanted) StageAudio() else null }
    val feed = remember(player, audio) { audio?.let { StageAudioFeed(player.lyricRhythmAnalyzer, it) } }
    val owner = remember { Any() }
    val capturing = audioWanted && player.playing
    DisposableEffect(player, capturing, owner) {
        player.lyricRhythmAnalyzer.capture(owner, capturing)
        onDispose { player.lyricRhythmAnalyzer.capture(owner, false) }
    }
    LaunchedEffect(clock, position, player.playing, reduce, feed, tv) {
        clock.publish(position.value.toLong(), animationTime[0], 0f)
        if (player.playing && !reduce) {
            var previous = withFrameNanos { it }
            while (true) withFrameNanos { now ->
                if (tv && !com.github.mytv.music.ui.player.TvFrameGate.due(now)) return@withFrameNanos
                val nanos = (now - previous).coerceIn(0L, 100_000_000L)
                previous = now
                animationTime[0] += nanos
                val dt = nanos / 1e9f
                feed?.advance(now, dt)
                clock.publish(position.value.toLong(), animationTime[0], dt)
            }
        } else {
            feed?.clear()
            snapshotFlow { position.value }.collect {
                clock.publish(it.toLong(), animationTime[0], 0f)
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val glass = LocalGlassColors.current
    val palette = remember(artwork, coverTone, prefs.coverBackground) {
        if (!prefs.coverBackground || artwork == null || artwork.isRecycled || artwork.config == Bitmap.Config.HARDWARE || artwork.width < 1 || artwork.height < 1) null
        else listOf(coverTone, Color(artwork.getPixel(artwork.width / 4, artwork.height / 4)),
            Color(artwork.getPixel(artwork.width * 3 / 4, artwork.height / 4)),
            Color(artwork.getPixel(artwork.width / 2, artwork.height * 3 / 4)))
    }
    val defaultInk = LocalLyricInk.current ?: if (prefs.coverBackground) Color.White else glass.content
    val colors = remember(scheme, palette, prefs.coverBackground, defaultInk, prefs.playedColor, prefs.unplayedColor, mode) {
        val original = stageColors(scheme, palette)
        val stageInk = if (prefs.coverBackground && (mode.paintsLatent || !mode.hostBackground)) original.onCoverMuted else defaultInk
        val text = lyricColor(prefs.playedColor, stageInk)
        val dim = lyricColor(prefs.unplayedColor, stageInk.copy(alpha = .58f))
        original.copy(text = text, dim = dim,
            onCoverVibrant = if (prefs.playedColor == "auto") original.onCoverVibrant else text,
            onCoverMuted = if (prefs.playedColor == "auto") original.onCoverMuted else text,
            customText = prefs.playedColor != "auto", customDim = prefs.unplayedColor != "auto")
    }
    val insets = remember { StageInsets() }
    var stageBounds by remember { mutableStateOf<Rect?>(null) }
    SideEffect {
        val outer = stageBounds
        val safe = safeBoundsInRoot
        if (outer != null && safe != null) {
            val left = (safe.left - outer.left).coerceIn(0f, outer.width)
            val right = (safe.right - outer.left).coerceIn(left, outer.width)
            val top = (safe.top - outer.top).coerceIn(0f, outer.height)
            val bottom = (safe.bottom - outer.top).coerceIn(top, outer.height)
            insets.set(top, outer.height - bottom, left, outer.width - right)
        } else insets.set(0f, 0f, 0f, 0f)
    }
    val subline = when {
        translated && roman -> LyricSubline.Both
        roman -> LyricSubline.Romanization
        else -> LyricSubline.Translation
    }
    BoxWithConstraints(modifier.clipToBounds().onGloballyPositioned {
        val measured = it.boundsInRoot()
        if (stageBounds != measured) stageBounds = measured
    }) {
        val display = remember(maxWidth, maxHeight, prefs.fontSize, reduce, tv, mode) {
            StageDisplay(prefs.fontSize.toFloat(), reduce, tv, maxWidth > maxHeight,
                insets, touch = mode.interactive && !tv)
        }
        val currentSeek by rememberUpdatedState(seek)
        val ctx = remember(stageLines, stageSong, mode, settings, clock, currentIndex,
            paused, colors, display, audio, subline) {
            LyricStageContext(stageLines, stageSong, stableHash("${song.platform.key}:${song.id}"),
                clock, currentIndex, paused, colors, display, settings, audio, subline,
                seek = { currentSeek(it.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()) })
        }
        val description = ctx.currentLine?.let { line ->
            listOf(line.text, line.subtitle(subline)).filter(String::isNotBlank).joinToString("，")
        }.orEmpty()
        Box(Modifier.fillMaxSize().semantics { if (description.isNotBlank()) contentDescription = description }) {
            val backdrop = remember(prefs.coverBackground) { StageBackdrop(prefs.coverBackground) { } }
            CompositionLocalProvider(LocalStageBackdrop provides backdrop) {
                if (prefs.coverBackground && mode.paintsLatent) {
                    LatentBackground(stageSong.cover, player.playing, Modifier.matchParentSize(),
                        animate = !reduce, tv = tv, audio = audio)
                } else if (prefs.coverBackground && !mode.hostBackground) {
                    mode.Background(ctx, Modifier.matchParentSize())
                }
                mode.Stage(ctx, Modifier.fillMaxSize())
                if (mode.hostSubtitles && (translated || roman))
                    HostSubtitle(ctx, mode)
            }
        }
    }
}
