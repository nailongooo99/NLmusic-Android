package com.apple.android.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween as coreTween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.core.view.WindowCompat
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

private enum class PlayerPane(val label: String, val symbol: String) {
    COVER("封面", "music.note"), LYRICS("歌词", "text.alignleft"),
    COMMENTS("评论", "bubble.left"), QUEUE("列表", "list.bullet")
}

private fun timeString(ms: Int): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/** Background rasterization is one-shot per album, outside the frame loop.
 * 64px separable box blur has a tiny CPU cost and a ~16KiB memory footprint.
 * The resulting bitmap is cached in the dedicated "ui" resource category. */
private fun blurArtwork(source: Bitmap): Bitmap {
    val small = Bitmap.createScaledBitmap(source, 64, 64, true)
    var pixels = IntArray(64 * 64)
    small.getPixels(pixels, 0, 64, 0, 0, 64, 64)
    val radius = 6
    repeat(3) {
        val temp = IntArray(pixels.size)
        for (y in 0 until 64) for (x in 0 until 64) {
            var r = 0; var g = 0; var b = 0; var count = 0
            for (offset in -radius..radius) {
                val px = pixels[y * 64 + (x + offset).coerceIn(0, 63)]
                r += android.graphics.Color.red(px)
                g += android.graphics.Color.green(px)
                b += android.graphics.Color.blue(px)
                count++
            }
            temp[y * 64 + x] = android.graphics.Color.rgb(r / count, g / count, b / count)
        }
        for (y in 0 until 64) for (x in 0 until 64) {
            var r = 0; var g = 0; var b = 0; var count = 0
            for (offset in -radius..radius) {
                val px = temp[(y + offset).coerceIn(0, 63) * 64 + x]
                r += android.graphics.Color.red(px)
                g += android.graphics.Color.green(px)
                b += android.graphics.Color.blue(px)
                count++
            }
            pixels[y * 64 + x] = android.graphics.Color.rgb(r / count, g / count, b / count)
        }
    }
    return Bitmap.createBitmap(pixels, 64, 64, Bitmap.Config.ARGB_8888)
}

private fun sampledColor(bitmap: Bitmap?): Color {
    if (bitmap == null || bitmap.width < 1 || bitmap.height < 1) return Color(0xFF55535D)
    var red = 0; var green = 0; var blue = 0; var count = 0
    for (x in 1..7) for (y in 1..7) {
        val pixel = bitmap.getPixel((bitmap.width - 1) * x / 8, (bitmap.height - 1) * y / 8)
        red += android.graphics.Color.red(pixel); green += android.graphics.Color.green(pixel)
        blue += android.graphics.Color.blue(pixel); count++
    }
    return lerp(Color(red / count, green / count, blue / count), Color(0xFF27262C), .34f)
}

/**
 * Same layout elements as the supplied 1.png / 2.png / 3.png, using Glasmio's actual
 * glass buttons, slider, theme and live backdrop source. Player is a sibling overlay:
 * sampled artwork never contains controls that sample it again.
 */
@Composable
fun FullPlayerSheet(player: AudioPlayer, user: UserData, visible: Boolean, onDismiss: () -> Unit,
                    artworkTransitionActive: Boolean = false,
                    onArtworkBoundsChanged: (Rect?) -> Unit = {}) {
    val song = player.track
    val clickBlocker = remember { MutableInteractionSource() }
    AnimatedVisibility(visible = visible && song != null,
        modifier = Modifier.fillMaxSize().zIndex(50f)
            .clickable(interactionSource = clickBlocker, indication = null) { },
        enter = slideInVertically(tween(340)) { it } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(270)) { it } + fadeOut(tween(220))) {
        if (song != null) FullPlayerContent(player, user, song, onDismiss,
            artworkTransitionActive, onArtworkBoundsChanged)
    }
}

@Composable
private fun FullPlayerContent(player: AudioPlayer, user: UserData, song: MusicTrack, onDismiss: () -> Unit,
                              artworkTransitionActive: Boolean,
                              onArtworkBoundsChanged: (Rect?) -> Unit) {
    var pane by remember(song.platform, song.id) { mutableStateOf(PlayerPane.COVER) }
    var desktopDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val dismissNow by rememberUpdatedState(onDismiss)
    BackHandler { if (desktopDialog) desktopDialog = false
        else if (pane != PlayerPane.COVER) pane = PlayerPane.COVER else dismissNow() }
    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val oldStatus = controller?.isAppearanceLightStatusBars
        val oldNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (oldStatus != null) controller?.isAppearanceLightStatusBars = oldStatus
            if (oldNav != null) controller?.isAppearanceLightNavigationBars = oldNav
        }
    }

    // Playback progress is published solely by MediaPlaybackService. Lyric animation
    // runs in the active lyric subtree and never mutates the global player state.
    var lyricRetry by remember(song.id, song.platform) { mutableIntStateOf(0) }
    var lines by remember(song.id, song.platform) { mutableStateOf<List<LyricLine>>(emptyList()) }
    var lyricMessage by remember(song.id, song.platform) { mutableStateOf("正在获取歌词…") }
    LaunchedEffect(song.id, song.platform, lyricRetry) {
        lines = emptyList()
        lyricMessage = "正在获取歌词…"
        try {
            lines = LyricRepository.get(context.applicationContext, song)
            lyricMessage = if (lines.isEmpty()) "暂无可用歌词" else ""
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { lyricMessage = "歌词加载失败，点击重试" }
    }
    val bitmap = rememberArtworkBitmap(song.cover, song)
    val blurred by produceState<Bitmap?>(null, bitmap, song.id, song.platform, song.cover) {
        value = null
        if (bitmap != null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val key = "${song.platform.key}:${song.id}:${song.cover}"
            val cached = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                MusicResourceCache.read(context, "ui", key)
            }?.let { data -> BitmapFactory.decodeByteArray(data, 0, data.size) }
            cached ?: blurArtwork(bitmap).also { image ->
                val output = ByteArrayOutputStream()
                if (image.compress(Bitmap.CompressFormat.PNG, 90, output)) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        MusicResourceCache.write(context, "ui", key, output.toByteArray())
                    }
                }
            }
        }
    }
    val base = remember(bitmap) { sampledColor(bitmap) }
    val appearance = LocalGlassAppearance.current
    GlasmioTheme(isDark = true, colors = defaultGlassColors(true, Color.White), appearance = appearance) {
        GlasmioBackdropHost(
            modifier = Modifier.fillMaxSize(),
            sampledContent = {
                Box(Modifier.fillMaxSize().background(base)) {
                    if (blurred != null) Image(blurred!!.asImageBitmap(), null,
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(base.copy(alpha = .72f), Color(0xAA202127), Color(0xDD17181D)))))
                }
            },
            overlayContent = { backdrop ->
                BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp)) {
                    // Capture the BoxWithConstraints receiver before entering Row/Column/Box scopes.
                    val availableWidth = maxWidth
                    val availableHeight = maxHeight
                    val horizontal = availableWidth > availableHeight && availableWidth >= 480.dp
                    val small = availableHeight < 620.dp
                    if (horizontal) {
                        // On short landscape displays use two independently measured columns;
                        // lyrics/comments/queue keep their scroll areas rather than clipping.
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                            Column(Modifier.weight(.92f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                                PlayerHandle(onDismiss)
                                PlayerHeader(song, user, bitmap, expanded = false, coverSize = minOf(82.dp, availableHeight / 3),
                                    backdrop = backdrop, onDismiss = onDismiss, modifier = Modifier.fillMaxWidth(),
                                    onArtworkBoundsChanged = {}, hideArtwork = artworkTransitionActive)
                                Spacer(Modifier.weight(1f))
                                PlayerControls(player, backdrop, compact = true)
                                Spacer(Modifier.height(6.dp))
                                PlayerPaneButtons(pane, { pane = it }, { desktopDialog = true }, backdrop, compact = true)
                            }
                            Column(Modifier.weight(1.08f).fillMaxHeight().padding(vertical = 8.dp)) {
                                if (pane == PlayerPane.COVER) {
                                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        val side = minOf(availableHeight * .54f, availableWidth * .36f, 250.dp)
                                        PlayerArt(song, bitmap, Modifier.size(side),
                                            onBoundsChanged = onArtworkBoundsChanged,
                                            hidden = artworkTransitionActive)
                                    }
                                    PlayerLyricsPreview(player, lines, user.settings.lyricTranslation,
                                        user.settings.lyricRomanization, lyricMessage, { lyricRetry++ }, Modifier.height(76.dp))
                                } else PlayerPaneBody(pane, player, user, song, lines, lyricMessage,
                                    { lyricRetry++ }, backdrop, Modifier.weight(1f).fillMaxWidth())
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                            PlayerHandle(onDismiss)
                            val coverSize = minOf(availableWidth, availableHeight * (if (small) .37f else .45f), 350.dp)
                            PlayerHeader(song, user, bitmap, expanded = pane == PlayerPane.COVER,
                                coverSize = coverSize, backdrop = backdrop, onDismiss = onDismiss,
                                modifier = Modifier.fillMaxWidth(), onArtworkBoundsChanged = onArtworkBoundsChanged,
                                hideArtwork = artworkTransitionActive)
                            PlayerPaneBody(pane, player, user, song, lines, lyricMessage,
                                { lyricRetry++ }, backdrop, Modifier.weight(1f).fillMaxWidth())
                            PlayerControls(player, backdrop, compact = small)
                            PlayerPaneButtons(pane, { pane = it }, { desktopDialog = true }, backdrop, compact = small)
                            Spacer(Modifier.height(if (small) 8.dp else 20.dp))
                        }
                    }
                }
            },
        )
        if (desktopDialog) DesktopLyricsSettingsDialog(user) { desktopDialog = false }
    }
}

@Composable
private fun PlayerHandle(onDismiss: () -> Unit) {
    val callback by rememberUpdatedState(onDismiss)
    Box(Modifier.fillMaxWidth().height(28.dp)
        .pointerInput(Unit) {
            var drag = 0f
            detectVerticalDragGestures(onDragStart = { drag = 0f }, onVerticalDrag = { change, amount ->
                drag += amount
                change.consume()
            }, onDragEnd = { if (drag > 42.dp.toPx()) callback() })
        }.clickable { onDismiss() }, contentAlignment = Alignment.Center) {
        SfIcon("chevron.down", "收起播放器", tint = Color.White.copy(alpha = .72f), size = 21.dp)
    }
}

@Composable
private fun PlayerArt(song: MusicTrack, bitmap: Bitmap?, modifier: Modifier,
                      onBoundsChanged: (Rect?) -> Unit = {}, hidden: Boolean = false) {
    Box(modifier.onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
        .graphicsLayer { alpha = if (hidden) 0f else 1f }
        .clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = .12f)),
        contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap.asImageBitmap(), song.title, Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop)
        else SfIcon(SfSymbol.MusicNote, song.title, tint = Color.White, size = 40.dp)
    }
}

/**
 * One album-art node travels between the mini player and full player. The two laid-out
 * endpoints stay measured but fade only while this overlay is active, so the cover does
 * not pop, duplicate, or force the root screen to recompose during each animation frame.
 */
@Composable
internal fun PlayerArtworkFlight(
    song: MusicTrack?, expanded: Boolean,
    miniBounds: State<Rect?>, playerBounds: State<Rect?>,
    onActiveChanged: (Boolean) -> Unit,
) {
    val songKey = song?.let { "${it.platform.key}:${it.id}" }
    val progress = remember(songKey) { Animatable(0f) }
    var active by remember(songKey) { mutableStateOf(false) }
    var startBounds by remember(songKey) { mutableStateOf<Rect?>(null) }
    var lastExpandedPlayerBounds by remember(songKey) { mutableStateOf<Rect?>(null) }
    var previousExpanded by remember(songKey) { mutableStateOf(expanded) }
    val activeChanged by rememberUpdatedState(onActiveChanged)

    LaunchedEffect(expanded, songKey) {
        if (!expanded || song == null) return@LaunchedEffect
        snapshotFlow { playerBounds.value }.collect { bounds ->
            if (bounds != null) lastExpandedPlayerBounds = bounds
        }
    }

    LaunchedEffect(expanded, songKey) {
        if (song == null || previousExpanded == expanded) return@LaunchedEffect
        previousExpanded = expanded
        val opening = expanded
        val endpoints = withTimeoutOrNull(850L) {
            snapshotFlow {
                if (opening) miniBounds.value to playerBounds.value
                else (lastExpandedPlayerBounds ?: playerBounds.value) to miniBounds.value
            }.first { (from, to) -> from != null && to != null }
        } ?: return@LaunchedEffect
        val from = endpoints.first ?: return@LaunchedEffect
        startBounds = from
        progress.snapTo(0f)
        active = true
        activeChanged(true)
        try {
            progress.animateTo(1f, tween(
                durationMillis = if (opening) 380 else 320,
                easing = LinearOutSlowInEasing,
            ))
        } finally {
            active = false
            activeChanged(false)
            startBounds = null
        }
    }

    val start = startBounds
    if (active && song != null && start != null) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        Box(
            Modifier.offset { IntOffset(start.left.roundToInt(), start.top.roundToInt()) }
                .size(with(density) { start.width.coerceAtLeast(1f).toDp() },
                    with(density) { start.height.coerceAtLeast(1f).toDp() })
                .graphicsLayer {
                    // Read animation and destination state in the layer phase. This keeps
                    // every 60/120Hz frame out of the application's composition pass.
                    val destination = (if (expanded) playerBounds.value else miniBounds.value) ?: start
                    val fraction = progress.value.coerceIn(0f, 1f)
                    // Match CurrentMusicX's element arc: horizontal travel eases out,
                    // while vertical travel and cover growth ease in.
                    val horizontal = 1f - (1f - fraction) * (1f - fraction)
                    val vertical = fraction * fraction
                    val width = start.width + (destination.width - start.width) * vertical
                    val height = start.height + (destination.height - start.height) * vertical
                    val startCenterX = start.left + start.width / 2f
                    val startCenterY = start.top + start.height / 2f
                    val destinationCenterX = destination.left + destination.width / 2f
                    val destinationCenterY = destination.top + destination.height / 2f
                    val centerX = startCenterX + (destinationCenterX - startCenterX) * horizontal
                    val centerY = startCenterY + (destinationCenterY - startCenterY) * vertical
                    scaleX = width / start.width.coerceAtLeast(1f)
                    scaleY = height / start.height.coerceAtLeast(1f)
                    translationX = centerX - (start.left + start.width / 2f)
                    translationY = centerY - (start.top + start.height / 2f)
                    clip = true
                    shape = RoundedCornerShape(14.dp)
                }
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = .12f)),
            contentAlignment = Alignment.Center,
        ) {
            Artwork(song.cover, song.platform, song.title, Modifier.fillMaxSize(), track = song)
        }
    }
}

@Composable
private fun PlayerHeader(song: MusicTrack, user: UserData, bitmap: Bitmap?, expanded: Boolean,
                         coverSize: Dp, backdrop: Backdrop, onDismiss: () -> Unit,
                         modifier: Modifier = Modifier,
                         onArtworkBoundsChanged: (Rect?) -> Unit = {}, hideArtwork: Boolean = false) {
    val dismissNow by rememberUpdatedState(onDismiss)
    BoxWithConstraints(modifier.pointerInput(expanded) {
        var drag = 0f
        detectVerticalDragGestures(onDragStart = { drag = 0f }, onVerticalDrag = { change, amount ->
            drag += amount
            if (drag > 4.dp.toPx()) change.consume()
        }, onDragEnd = { if (drag > 72.dp.toPx()) dismissNow() })
    }) {
        val size by animateDpAsState(if (expanded) coverSize else 52.dp, spring(), label = "cover-size")
        val left by animateDpAsState(if (expanded) (maxWidth - coverSize) / 2 else 0.dp, spring(), label = "cover-x")
        val textLeft by animateDpAsState(if (expanded) 0.dp else 64.dp, spring(), label = "title-x")
        val textTop by animateDpAsState(if (expanded) coverSize + 11.dp else 4.dp, spring(), label = "title-y")
        val textWidth by animateDpAsState(if (expanded) maxWidth else (maxWidth - 118.dp).coerceAtLeast(30.dp),
            spring(), label = "title-width")
        val height by animateDpAsState(if (expanded) coverSize + 75.dp else 68.dp, spring(), label = "header-height")
        val album = song.albumName
        Box(Modifier.fillMaxWidth().height(height.coerceAtLeast(60.dp))) {
            // Artwork and metadata never leave composition when changing panes.
            PlayerArt(song, bitmap, Modifier.offset(x = left).size(size.coerceAtLeast(1.dp)),
                onBoundsChanged = onArtworkBoundsChanged,
                hidden = hideArtwork)
            Column(Modifier.offset(x = textLeft, y = textTop).width(textWidth.coerceAtLeast(1.dp)),
                horizontalAlignment = if (expanded) Alignment.CenterHorizontally else Alignment.Start) {
                Text(song.title, style = if (expanded) IosTypography.title2 else IosTypography.headline,
                    color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = if (expanded) TextAlign.Center else TextAlign.Start)
                Text(listOf(song.artist.ifBlank { "未知歌手" }, album).filter(String::isNotBlank).joinToString(" · "),
                    style = IosTypography.subheadline, color = Color.White.copy(alpha = .68f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = if (expanded) TextAlign.Center else TextAlign.Start)
            }
            androidx.compose.animation.AnimatedVisibility(!expanded,
                modifier = Modifier.align(Alignment.TopEnd)) {
                GlasmioIconButton(onClick = { user.addFavorite(song) }, size = 44.dp, backdrop = backdrop) {
                    SfIcon(if (user.isFavorite(song)) "heart.fill" else "heart",
                        if (user.isFavorite(song)) "取消收藏" else "收藏",
                        tint = if (user.isFavorite(song)) Color(0xFFFF4245) else Color.White)
                }
            }
        }
    }
}

@Composable
private fun PlayerPaneBody(pane: PlayerPane, player: AudioPlayer, user: UserData, song: MusicTrack,
                           lines: List<LyricLine>, message: String, retry: () -> Unit,
                           backdrop: Backdrop, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when (pane) {
            PlayerPane.COVER -> PlayerLyricsPreview(player, lines, user.settings.lyricTranslation,
                user.settings.lyricRomanization, message, retry,
                Modifier.fillMaxWidth())
            PlayerPane.LYRICS -> PlayerFullLyrics(player, lines, user.settings.lyricTranslation,
                user.settings.lyricRomanization, message, retry, player::seekTo)
            PlayerPane.COMMENTS -> CommentPane(song, backdrop)
            PlayerPane.QUEUE -> QueuePane(player, backdrop)
        }
    }
}

/** Only composed while the cover or lyrics pane is on screen. ExoPlayer still
 * publishes global position at 350ms; this local clock interpolates between its
 * anchors, immediately re-anchors on seeks, and stops in the background/on exit.
 * No Activity, queue or navigation composable observes these 90ms updates. */
@Composable
private fun rememberLyricPosition(player: AudioPlayer, lines: List<LyricLine>): State<Int> {
    val published = player.position
    val advancing = player.playing && MusicRuntime.isForeground && lines.isNotEmpty()
    val song = player.track
    val position = remember(player, song?.platform, song?.id) { mutableIntStateOf(published) }
    LaunchedEffect(published, advancing) {
        if (!advancing) position.intValue = published
    }
    LaunchedEffect(player, song?.platform, song?.id, advancing) {
        if (!advancing) return@LaunchedEffect
        var anchorMs = player.position.toLong()
        var anchorAt = SystemClock.elapsedRealtime()
        while (true) {
            val now = SystemClock.elapsedRealtime()
            val synced = player.position.toLong()
            // Fresh global anchor, a seek, or an engine discontinuity.
            if (synced != anchorMs &&
                (kotlin.math.abs(synced - (anchorMs + now - anchorAt)) > 125L ||
                    now - anchorAt >= 260L)) {
                anchorMs = synced
                anchorAt = now
            }
            val limit = player.duration.takeIf { it > 0 }?.toLong() ?: Int.MAX_VALUE.toLong()
            position.intValue = (anchorMs + now - anchorAt).coerceIn(0L, limit).toInt()
            delay(90L)
        }
    }
    return position
}

@Composable
private fun PlayerLyricsPreview(player: AudioPlayer, lines: List<LyricLine>,
                                translated: Boolean, roman: Boolean, message: String,
                                retry: () -> Unit, modifier: Modifier = Modifier) {
    val position = rememberLyricPosition(player, lines)
    LyricsPreview(lines, position.value, translated, roman, message, retry, modifier)
}

@Composable
private fun PlayerFullLyrics(player: AudioPlayer, lines: List<LyricLine>,
                             translated: Boolean, roman: Boolean, message: String,
                             retry: () -> Unit, seek: (Int) -> Unit) {
    val position = rememberLyricPosition(player, lines)
    FullLyrics(lines, position, translated, roman, message, retry, seek)
}

@Composable
private fun LyricText(line: LyricLine, position: Int, active: Boolean, size: androidx.compose.ui.unit.TextUnit,
                      align: TextAlign, modifier: Modifier = Modifier, maxLines: Int = 2) {
    val lineStrength by animateFloatAsState(if (active) 1f else 0f,
        animationSpec = coreTween(durationMillis = 240, easing = LinearOutSlowInEasing), label = "lyric-line-fade")
    val before = Color.White.copy(alpha = .38f + .14f * lineStrength)
    val timed = active && line.hasTimedWords
    // Only the current line computes karaoke spans on a clock tick. Inactive rows
    // receive a constant 0ms position, so their strings/gradients remain memoized.
    val wordProgresses = remember(line, position, timed) {
        if (timed) line.words.map { word ->
            when {
                word.durationMs <= 0L -> if (position.toLong() >= word.startMs) 1f else 0f
                else -> ((position.toLong() - word.startMs).toFloat() / word.durationMs).coerceIn(0f, 1f)
            }
        } else emptyList()
    }
    val rendered = remember(line, position, active, before, wordProgresses) { buildAnnotatedString {
        if (!timed) {
            withStyle(SpanStyle(color = if (active) Color.White else before)) { append(line.text) }
        } else {
            // Karaoke advances smoothly across true provider word intervals, never across
            // synthetic character timings; the gradient preserves surrogate pairs and accents.
            line.words.forEachIndexed { i, word ->
                val p = wordProgresses[i]
                if (p <= 0f) withStyle(SpanStyle(color = before)) { append(word.text) }
                else if (p >= 1f) withStyle(SpanStyle(color = Color.White)) { append(word.text) }
                else {
                    val brush = Brush.horizontalGradient(colorStops = arrayOf(
                        0f to Color.White,
                        p to Color.White,
                        (p + 0.001f).coerceAtMost(1f) to before,
                        1f to before,
                    ))
                    withStyle(SpanStyle(brush = brush)) { append(word.text) }
                }
            }
        }
    } }
    Text(rendered, modifier = modifier, fontSize = size,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        textAlign = align, lineHeight = (size.value * 1.3f).sp,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun LyricsPreview(lines: List<LyricLine>, position: Int, translated: Boolean,
                          roman: Boolean, message: String, retry: () -> Unit,
                          modifier: Modifier = Modifier) {
    if (lines.isEmpty()) {
        Box(modifier.padding(8.dp).clickable { retry() }, contentAlignment = Alignment.Center) {
            Text(message, color = Color.White.copy(alpha = .65f), style = IosTypography.subheadline,
                textAlign = TextAlign.Center)
        }
        return
    }
    val active = LyricsParser.activeIndex(lines, position.toLong())
    val center = active.coerceAtLeast(0)
    // A narrow cover-pane must not overflow into the progress slider. Prioritize the
    // active line and one context line; translations/romanization use a bounded viewport.
    Column(modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        val line = lines[center]
        LyricText(line, position, active == center, 16.sp, TextAlign.Center,
            Modifier.fillMaxWidth(), maxLines = 1)
        if (active == center && roman && line.romanization.isNotBlank())
            Text(line.romanization, fontSize = 11.sp, color = Color.White.copy(alpha = .70f),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (active == center && translated && line.translation.isNotBlank())
            Text(line.translation, fontSize = 11.sp, color = Color.White.copy(alpha = .70f),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if ((!(roman && line.romanization.isNotBlank()) && !(translated && line.translation.isNotBlank()))) {
            lines.getOrNull(center + 1)?.let { next ->
                LyricText(next, 0, false, 13.sp, TextAlign.Center,
                    Modifier.fillMaxWidth().padding(top = 3.dp), maxLines = 1)
            }
        }
    }
}

@Composable
private fun FullLyrics(lines: List<LyricLine>, position: State<Int>, translated: Boolean,
                       roman: Boolean, message: String, retry: () -> Unit, seek: (Int) -> Unit) {
    if (lines.isEmpty()) {
        LyricsPreview(lines, position.value, translated, roman, message, retry)
        return
    }
    val list = rememberLazyListState()
    // Derived state invalidates the list only when the active line changes, not
    // on every 90ms clock tick. Only the active item reads position.value below.
    val active by remember(lines, position) {
        derivedStateOf { LyricsParser.activeIndex(lines, position.value.toLong()) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val centerPadding = (maxHeight / 2 - 25.dp).coerceAtLeast(20.dp)
        LaunchedEffect(active, lines) {
            if (!list.isScrollInProgress && active >= 0) list.animateScrollToItem(active)
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = centerPadding),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            // Different lyric rows may share a timestamp; index keeps Compose keys unique.
            items(lines.size, key = { i -> "${lines[i].startMs}:$i" }) { i ->
                val line = lines[i]
                Column(Modifier.fillMaxWidth().clickable {
                    seek(line.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }.padding(horizontal = 2.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LyricText(line, if (i == active) position.value else 0, i == active,
                        21.sp, TextAlign.Start,
                        Modifier.fillMaxWidth(), maxLines = Int.MAX_VALUE)
                    if (roman && line.romanization.isNotBlank()) Text(line.romanization,
                        color = Color.White.copy(alpha = if (i == active) .76f else .42f),
                        style = IosTypography.subheadline)
                    if (translated && line.translation.isNotBlank()) Text(line.translation,
                        color = Color.White.copy(alpha = if (i == active) .76f else .42f),
                        style = IosTypography.subheadline)
                }
            }
        }
    }
}

@Composable
private fun CommentPane(song: MusicTrack, backdrop: Backdrop) {
    var hot by remember(song.id, song.platform) { mutableStateOf(true) }
    var page by remember(song.id, song.platform, hot) { mutableIntStateOf(1) }
    var cursor by remember(song.id, song.platform, hot) { mutableStateOf<String?>(null) }
    var comments by remember(song.id, song.platform, hot) { mutableStateOf<List<SongComment>>(emptyList()) }
    var total by remember(song.id, song.platform, hot) { mutableIntStateOf(0) }
    var hasMore by remember(song.id, song.platform, hot) { mutableStateOf(false) }
    var loading by remember(song.id, song.platform, hot) { mutableStateOf(true) }
    var error by remember(song.id, song.platform, hot) { mutableStateOf("") }
    var retry by remember(song.id, song.platform, hot) { mutableIntStateOf(0) }
    LaunchedEffect(song.id, song.platform, hot, page, retry) {
        loading = true
        error = ""
        try {
            val data = MusicDetailApi.comments(song, hot, page, if (page == 1) null else cursor)
            comments = ((if (page == 1) emptyList() else comments) + data.items).distinctBy { it.id }
            cursor = data.nextCursor
            total = data.total
            hasMore = data.hasMore
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { error = "评论加载失败，请检查网络或稍后重试" }
        finally { loading = false }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("歌曲评论", style = IosTypography.headline, color = Color.White, modifier = Modifier.weight(1f))
            if (total > 0) Text("$total 条", style = IosTypography.caption1, color = Color.White.copy(alpha = .6f))
        }
        GlasmioSegmentedControl(items = listOf(true to "热门", false to "最新"),
            selected = hot, onSelected = { hot = it }, backdrop = backdrop, modifier = Modifier.fillMaxWidth())
        key(song.id, song.platform, hot) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(comments, key = { it.id }) { comment ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            SfIcon(SfSymbol.PersonFilled, null, size = 18.dp, tint = Color.White.copy(alpha = .66f))
                            Spacer(Modifier.width(8.dp))
                            Text(comment.author, modifier = Modifier.weight(1f), style = IosTypography.subheadline,
                                fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text("♡ ${comment.likes}", style = IosTypography.caption1, color = Color.White.copy(alpha = .6f))
                        }
                        if (comment.time.isNotBlank()) Text(comment.time, style = IosTypography.caption2,
                            color = Color.White.copy(alpha = .5f))
                        Text(comment.text, style = IosTypography.body, color = Color.White, modifier = Modifier.padding(top = 6.dp))
                        if (comment.images.isNotEmpty()) {
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                comment.images.forEach { url ->
                                    val image = rememberArtworkBitmap(url)
                                    if (image != null) Image(image.asImageBitmap(), "评论图片",
                                        Modifier.size(92.dp).clip(RoundedCornerShape(10.dp)),
                                        contentScale = ContentScale.Crop)
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().padding(top = 9.dp).height(1.dp).background(Color.White.copy(alpha = .12f)))
                    }
                }
                if (loading) item { Text("正在加载评论…", color = Color.White.copy(alpha = .65f)) }
                else if (error.isNotBlank()) item {
                    Text(error, color = Color.White.copy(alpha = .75f), modifier = Modifier.clickable { retry++ }.padding(12.dp))
                    GlasmioButton(onClick = { retry++ }) { Text("重试") }
                } else if (comments.isEmpty()) item { Text("暂无评论", color = Color.White.copy(alpha = .65f)) }
                else if (hasMore) item {
                    GlasmioButton(onClick = { page++ }, modifier = Modifier.fillMaxWidth()) { Text("加载更多评论") }
                }
            }
        }
    }
}

@Composable
private fun QueuePane(player: AudioPlayer, backdrop: Backdrop) {
    val queue = player.upcoming()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlasmioSegmentedControl(
            items = PlaybackMode.entries.map { it to it.label }, selected = player.mode,
            onSelected = player::setMode, backdrop = backdrop, height = 40.dp, modifier = Modifier.fillMaxWidth(),
            itemContent = { value, selected ->
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    SfIcon(value.symbol, value.label,
                        tint = if (selected) Color.White else Color.White.copy(alpha = .65f), size = 17.dp)
                    Text(when (value) {
                        PlaybackMode.ORDER -> "顺序"
                        PlaybackMode.SHUFFLE -> "随机"
                        PlaybackMode.REPEAT_ALL -> "列表"
                        PlaybackMode.REPEAT_ONE -> "单曲"
                    }, fontSize = 11.sp,
                        color = if (selected) Color.White else Color.White.copy(alpha = .78f))
                }
            })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("继续播放", style = IosTypography.headline, color = Color.White, modifier = Modifier.weight(1f))
            Text("${queue.size} 首", style = IosTypography.caption1, color = Color.White.copy(alpha = .65f))
        }
        if (queue.isEmpty()) Text("没有后续歌曲", style = IosTypography.subheadline, color = Color.White.copy(alpha = .65f))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(queue, key = { "${it.platform.key}:${it.id}" }) { song ->
                Row(Modifier.fillMaxWidth().clickable { player.requestTrack(song) }.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Artwork(song.cover, song.platform, song.title, Modifier.size(46.dp), track = song)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = IosTypography.subheadline, color = Color.White,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, style = IosTypography.caption1, color = Color.White.copy(alpha = .58f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(timeString(song.duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
                        style = IosTypography.caption2, color = Color.White.copy(alpha = .6f))
                    Spacer(Modifier.width(5.dp))
                    GlasmioIconButton(onClick = { player.removeQueueItem(song) }, size = 44.dp, backdrop = backdrop) {
                        SfIcon("xmark", "从播放列表移除 ${song.title}", tint = Color.White.copy(alpha = .80f), size = 18.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerControls(player: AudioPlayer, backdrop: Backdrop, compact: Boolean) {
    var seeking by remember(player.track?.id, player.track?.platform) { mutableStateOf(false) }
    var seekRatio by remember(player.track?.id, player.track?.platform) { mutableFloatStateOf(0f) }
    val ratio = if (seeking) seekRatio else if (player.duration > 0)
        (player.position.toFloat() / player.duration).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth()) {
        GlasmioSlider(value = ratio, enabled = player.duration > 0, backdrop = backdrop,
            onValueChange = { seeking = true; seekRatio = it; player.seekTo((it * player.duration).toInt()) },
            onValueChangeFinished = { seeking = false },
            modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timeString(if (seeking) (seekRatio * player.duration).toInt() else player.position),
                style = IosTypography.caption2, color = Color.White.copy(alpha = .64f))
            Text(timeString(player.duration), style = IosTypography.caption2, color = Color.White.copy(alpha = .64f))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            PlayerPlainAction("上一曲", SfSymbol.BackwardFilled.systemName, { player.skip(-1) }, 32.dp)
            PlayerPlainAction(if (player.playing) "暂停" else "播放",
                if (player.playing) SfSymbol.PauseFilled.systemName else SfSymbol.PlayFilled.systemName,
                player::toggle, 35.dp)
            PlayerPlainAction("下一曲", SfSymbol.ForwardFilled.systemName, { player.skip(1) }, 32.dp)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            SfIcon("speaker.fill", "低音量", size = 17.dp, tint = Color.White.copy(alpha = .62f))
            GlasmioSlider(value = player.volume, onValueChange = player::changeVolume, backdrop = backdrop,
                modifier = Modifier.weight(1f))
            SfIcon("speaker.wave.2.fill", "高音量", size = 19.dp, tint = Color.White.copy(alpha = .62f))
        }
        if (player.buffering || player.message.isNotBlank())
            Text(if (player.buffering) "正在缓冲…" else player.message, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = Color.White.copy(alpha = .7f), style = IosTypography.caption2)
    }
}

@Composable
private fun PlayerPlainAction(label: String, symbol: String, onClick: () -> Unit, size: Dp) {
    Box(Modifier.size(48.dp).clip(Capsule()).clickable { onClick() }, contentAlignment = Alignment.Center) {
        SfIcon(symbol, label, size = size, tint = Color.White)
    }
}

@Composable
private fun PlayerPaneButtons(pane: PlayerPane, onPane: (PlayerPane) -> Unit,
                              onDesktop: () -> Unit, backdrop: Backdrop, compact: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = if (compact) 3.dp else 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        listOf(PlayerPane.LYRICS, PlayerPane.COMMENTS, PlayerPane.QUEUE).forEach { item ->
            GlasmioIconButton(onClick = { onPane(if (pane == item) PlayerPane.COVER else item) },
                backdrop = backdrop, size = if (compact) 44.dp else 56.dp) {
                if (item == PlayerPane.COMMENTS) Text("评", style = IosTypography.title2,
                    color = if (pane == item) Color(0xFFFF4245) else Color.White.copy(alpha = .86f))
                else SfIcon(item.symbol, item.label,
                    tint = if (pane == item) Color(0xFFFF4245) else Color.White.copy(alpha = .86f), size = 24.dp)
            }
        }
        GlasmioIconButton(onClick = onDesktop, backdrop = backdrop, size = if (compact) 44.dp else 56.dp) {
            Text("词", style = IosTypography.title2, color = Color.White.copy(alpha = .86f))
        }
    }
}
