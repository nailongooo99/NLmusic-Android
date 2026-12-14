package com.apple.android.music

import com.github.mytv.music.ui.player.stage.paintsLatent
import androidx.compose.ui.platform.LocalView

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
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
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.ResolvedTextDirection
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
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.basic.Icon as COUIIcon
import io.github.suqi8.coui.kmp.basic.IntentSlider
import io.github.suqi8.coui.kmp.basic.IntentSliderDefaults
import io.github.suqi8.coui.kmp.basic.IntentSliderPlaybackState
import io.github.suqi8.coui.kmp.basic.IntentSliderSize
import io.github.suqi8.coui.kmp.basic.Slider as COUISlider
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Music
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

private enum class PlayerPane(val label: String, val symbol: String) {
    COVER("封面", "music.note"), LYRICS("歌词", "text.alignleft"),
    QUEUE("播放队列", "music.note.list")
}

private fun timeString(ms: Int): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

internal val LocalLyricInk = compositionLocalOf<Color?> { null }

@Composable
private fun playerTextColor(alpha: Float = 1f): Color {
    val color = LocalLyricInk.current ?: if (LocalColorOsFluidStyle.current)
        COUITheme.colorScheme.labelPrimary else Color.White
    return color.copy(alpha = alpha)
}

/** Background rasterization is one-shot per album, outside the frame loop.
 * 64px separable box blur has a tiny CPU cost and a ~16KiB memory footprint.
 * The resulting bitmap is cached in the dedicated "ui" resource category. */
internal fun blurArtwork(source: Bitmap): Bitmap {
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

internal fun sampledColor(bitmap: Bitmap?, darken: Boolean = true): Color {
    if (bitmap == null || bitmap.isRecycled || bitmap.config == Bitmap.Config.HARDWARE || bitmap.width < 1 || bitmap.height < 1) return Color(0xFF55535D)
    var red = 0; var green = 0; var blue = 0; var count = 0
    for (x in 1..7) for (y in 1..7) {
        val pixel = bitmap.getPixel((bitmap.width - 1) * x / 8, (bitmap.height - 1) * y / 8)
        red += android.graphics.Color.red(pixel); green += android.graphics.Color.green(pixel)
        blue += android.graphics.Color.blue(pixel); count++
    }
    val color = Color(red / count, green / count, blue / count)
    return if (darken) lerp(color, Color(0xFF27262C), .34f) else color
}

/**
 * Same layout elements as the supplied 1.png / 2.png / 3.png, using Glasmio's actual
 * glass buttons, slider, theme and live backdrop source. Player is a sibling overlay:
 * sampled artwork never contains controls that sample it again.
 */
@Composable
fun FullPlayerSheet(player: AudioPlayer, user: UserData, visible: Boolean, onDismiss: () -> Unit,
                    onArtistClick: (MusicTrack) -> Unit = {},
                    artworkTransitionActive: Boolean = false,
                    onArtworkBoundsChanged: (Rect?) -> Unit = {},
                    visibilityState: MutableTransitionState<Boolean> = remember { MutableTransitionState(false) }) {
    val song = player.track?.let(user::withLibraryCover)
    val view = LocalView.current
    DisposableEffect(view, visible, song != null, user.settings.keepPlayerScreenOn, MusicRuntime.isForeground) {
        val keep = visible && song != null && user.settings.keepPlayerScreenOn && MusicRuntime.isForeground
        val previous = view.keepScreenOn
        if (keep) view.keepScreenOn = true
        onDispose { if (keep) view.keepScreenOn = previous }
    }
    val clickBlocker = remember { MutableInteractionSource() }
    visibilityState.targetState = visible && song != null
    AnimatedVisibility(visibleState = visibilityState,
        modifier = Modifier.fillMaxSize().appFrameRate(LocalAppFrameRate.current).zIndex(50f)
            .clickable(interactionSource = clickBlocker, indication = null) { },
        enter = slideInVertically(tween(340)) { it } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(270)) { it } + fadeOut(tween(220))) {
        MusicPageRenderScope(active = visible && MusicRuntime.isForeground, transitioning = !visible && MusicRuntime.isForeground, motionAllowed = !DebugRender.pauseDecoration) {
            if (song != null) FullPlayerContent(player, user, song, onDismiss, onArtistClick,
                artworkTransitionActive, onArtworkBoundsChanged)
        }
    }
}

@Composable
private fun FullPlayerContent(player: AudioPlayer, user: UserData, song: MusicTrack, onDismiss: () -> Unit,
                              onArtistClick: (MusicTrack) -> Unit,
                              artworkTransitionActive: Boolean,
                              onArtworkBoundsChanged: (Rect?) -> Unit) {
    val landscapePlayer = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE && LocalNLFold.current.posture != Posture.Book &&
        LocalNLFold.current.posture != Posture.Tabletop
    var pane by remember(song.platform, song.id, landscapePlayer) {
        mutableStateOf(if (landscapePlayer) PlayerPane.LYRICS else PlayerPane.COVER)
    }
    var pureLyrics by remember(landscapePlayer) { mutableStateOf(false) }
    var desktopDialog by remember { mutableStateOf(false) }
    var sleepDialog by remember { mutableStateOf(false) }
    var lyricSettingsDialog by remember { mutableStateOf(false) }
    var sourceInspector by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val colorOsStyle = LocalColorOsFluidStyle.current
    val tabletop = LocalNLFold.current.posture == Posture.Tabletop
    val appSurface = if (colorOsStyle) COUITheme.colorScheme.backgroundWithCard else LocalGlassColors.current.groupedBackground
    val tabletopLight = appSurface.luminance() > .45f
    val tabletopInk = if (colorOsStyle) COUITheme.colorScheme.labelPrimary else LocalGlassColors.current.content
    val bitmap = rememberArtworkBitmap(song.cover, song)
    val windowSize = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val widthDp = with(density) { windowSize.width.toDp() }
    val heightDp = with(density) { windowSize.height.toDp() }
    val immersive = user.settings.immersivePlayer && !MusicRuntime.startupCompatibilityFallback && pane == PlayerPane.COVER && !landscapePlayer &&
        LocalNLFold.current?.separating != true && widthDp >= 320.dp && heightDp >= 600.dp &&
        widthDp < heightDp && widthDp < 600.dp && density.fontScale <= 1.25f
    val immersivePalette = if (immersive) rememberImmersivePalette(bitmap,
        "${song.platform.key}:${song.id}:${song.cover}", user.settings.immersivePalette) else ImmersiveArtworkPolicy.fallback
    val lightSystemBars = if (immersive) immersivePalette.lightTop else if (tabletop) tabletopLight else colorOsStyle && !COUITheme.colorScheme.isDark
    val dismissNow by rememberUpdatedState(onDismiss)
    BackHandler { if (sourceInspector) sourceInspector = false
        else if (sleepDialog) sleepDialog = false
        else if (desktopDialog) desktopDialog = false
        else if (lyricSettingsDialog) lyricSettingsDialog = false
        else if (pureLyrics) pureLyrics = false
        else if (landscapePlayer && pane == PlayerPane.QUEUE) pane = PlayerPane.LYRICS
        else if (!landscapePlayer && pane != PlayerPane.COVER) pane = PlayerPane.COVER else dismissNow() }
    DisposableEffect(context, lightSystemBars, landscapePlayer, immersive) {
        val activity = context as? ComponentActivity
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val oldStatus = controller?.isAppearanceLightStatusBars
        val oldNav = controller?.isAppearanceLightNavigationBars
        val statusType = androidx.core.view.WindowInsetsCompat.Type.statusBars()
        val wasStatusVisible = activity?.window?.decorView?.let {
            androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(statusType)
        } ?: true
        if (landscapePlayer) controller?.hide(statusType)
        controller?.isAppearanceLightStatusBars = lightSystemBars
        controller?.isAppearanceLightNavigationBars = if (immersive) false else lightSystemBars
        onDispose {
            if (landscapePlayer && wasStatusVisible) controller?.show(statusType)
            if (oldStatus != null) controller?.isAppearanceLightStatusBars = oldStatus
            if (oldNav != null) controller?.isAppearanceLightNavigationBars = oldNav
        }
    }

    // Playback progress is published solely by MediaPlaybackService. Lyric animation
    // runs in the active lyric subtree and never mutates the global player state.
    var lyricRetry by remember(song.id, song.platform) { mutableIntStateOf(0) }
    var lines by remember(song.id, song.platform) { mutableStateOf<List<LyricLine>>(emptyList()) }
    var lyricMessage by remember(song.id, song.platform) { mutableStateOf("正在获取歌词…") }
    val lyricAlternate = user.libraryLyricSource(song)
    LaunchedEffect(song.id, song.platform, user.settings.lyricSource,
        user.settings.playerLyrics.publicMetadata, lyricAlternate, lyricRetry) {
        lines = emptyList()
        lyricMessage = "正在获取歌词…"
        try {
            lines = LyricRepository.get(context.applicationContext, song)
            lyricMessage = if (lines.isEmpty()) "暂无可用歌词" else ""
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { lyricMessage = "歌词加载失败，点击重试" }
    }
    val (renderedLines, renderedNote) = remember(song, player.duration, player.buffering, lines, lyricMessage) {
        previewLyrics(song, player.duration.toLong(), player.buffering, lines, lyricMessage)
    }
    if (immersive) {
        CompositionLocalProvider(LocalLyricInk provides Color.White) {
            ImmersivePlayerScreen(player, user, song, bitmap, immersivePalette, artworkTransitionActive,
                onArtworkBoundsChanged, onDismiss, { onArtistClick(song) }, { pane = PlayerPane.LYRICS },
                { sleepDialog = true }, { sourceInspector = true }, { desktopDialog = true },
                { lyricSettingsDialog = true }, { pane = PlayerPane.LYRICS; pureLyrics = true },
                sourceInspector || desktopDialog || lyricSettingsDialog || sleepDialog,
                queueContent = { QueuePane(player, emptyBackdrop()) },
                lyrics = { modifier ->
                    ImmersiveLyricPreview(player, renderedLines, renderedNote, user.settings.lyricTranslation,
                        user.settings.lyricRomanization, user.settings.immersiveThreeLines,
                        Color.White.copy(alpha = ImmersiveArtworkPolicy.inkAlpha(immersivePalette,
                            if (user.settings.immersiveHighContrast) .8f else .48f,
                            if (user.settings.immersiveHighContrast) 4.5 else 3.0)), { lyricRetry++ },
                        { pane = PlayerPane.LYRICS }, modifier)
                })
        }
        if (sourceInspector) SourceInspectorDialog(song, user) { sourceInspector = false }
        else if (desktopDialog) DesktopLyricsSettingsDialog(user) { desktopDialog = false }
        else if (lyricSettingsDialog) PlayerLyricsSettingsDialog(user) { lyricSettingsDialog = false }
        else if (sleepDialog) SleepTimerDialog(player) { sleepDialog = false }
        return
    }
    val blurred by produceState<Bitmap?>(null, bitmap, song.id, song.platform, song.cover, colorOsStyle) {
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
    // A moving artwork layer would continuously invalidate every sampled glass lens.
    // Keep the artwork and color field static while real-time refraction is enabled.
    val fluidRunning = player.playing && MusicRuntime.isForeground && LocalPageMotionAllowed.current &&
        (colorOsStyle || !appearance.usesRefraction)
    val fluidPhase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(fluidRunning) {
        if (fluidRunning) while (true) {
            delay(100)
            fluidPhase.floatValue = (fluidPhase.floatValue + .014f) % (2f * kotlin.math.PI.toFloat())
        }
    }
    // The upstream effects are authored for a full-window canvas. Measure the
    // actual lyrics rail in root coordinates; do not size a second panel from
    // portrait assumptions. Only the text's safe area is constrained.
    var lyricRail by remember { mutableStateOf<Rect?>(null) }
    val lyricMode = com.github.mytv.music.ui.player.stage.LyricVisualizers.byId(
        user.settings.playerLyrics.animation.upstreamId)
    val lyricDensity = LocalDensity.current
    val useFullStage = LocalNLFold.current?.separating != true && pane == PlayerPane.LYRICS &&
        user.settings.playerLyrics.animation != LyricAnimation.CLASSIC &&
        (renderedLines.isNotEmpty() || (lyricMode.drawsWithoutLyrics && renderedNote.isBlank())) &&
        (lyricRail?.height ?: 0f) >= with(lyricDensity) { lyricMode.minTextHeight.toPx() }
    val railModifier = if (pane == PlayerPane.LYRICS) Modifier.onGloballyPositioned {
        val measured = it.boundsInRoot()
        if (lyricRail != measured) lyricRail = measured
    } else Modifier
    val chrome = remember(base) { brushColorsFor(base) }
    val playerContent: @Composable (Backdrop) -> Unit = { backdrop ->
        CompositionLocalProvider(LocalBrushControlColors provides chrome) {
        Box(Modifier.fillMaxSize()) {
            if (useFullStage) {
                val position = rememberLyricPosition(player, renderedLines, stageFrames = true)
                key(song.platform, song.id, lyricMode.id) {
                    UpstreamLyricStage(player, song, renderedLines, position,
                        user.settings.lyricTranslation, user.settings.lyricRomanization,
                        DebugRender.lyrics(user.settings.playerLyrics), bitmap, base, LocalPageMotionAllowed.current,
                        player::seekTo, Modifier.matchParentSize(), safeBoundsInRoot = lyricRail)
                }
            }
        val fold = LocalNLFold.current
        val foldAnchor = rememberFoldAnchor()
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp).foldAnchor(foldAnchor)) {
            // Capture the BoxWithConstraints receiver before entering Row/Column/Box scopes.
            val availableWidth = maxWidth
            val availableHeight = maxHeight
            val horizontal = availableWidth > availableHeight && availableWidth >= 480.dp
            val small = availableHeight < 620.dp
            val split = rememberFoldSplit(foldAnchor, 96.dp)
            if (split != null && fold.posture == Posture.Book) {
                FoldRow(startWidth = availableWidth / 2, modifier = Modifier.fillMaxSize(), spacing = 16.dp,
                    minPane = 96.dp, start = {
                        BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
                            val side = minOf(maxWidth * .82f, maxHeight * .45f, 320.dp)
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                PlayerHandle(onDismiss)
                                PlayerHeader(song,user,bitmap,expanded=true,coverSize=side,backdrop=backdrop,
                                    onDismiss=onDismiss,modifier=Modifier.fillMaxWidth(),onArtistClick=onArtistClick,
                                    onArtworkBoundsChanged=onArtworkBoundsChanged,hideArtwork=false)
                                PlayerSourceSpeedRow(player, backdrop, user, showFavorite = !(landscapePlayer || horizontal)){sourceInspector=true}
                                PlayerControls(player,backdrop,compact=true)
                                PlayerPaneButtons(pane,{pane=it},{desktopDialog=true},{sleepDialog=true},
                                    player.sleepDeadline>0L,backdrop,compact=true)
                            }
                        }
                    }, end = {
                        PlayerPaneBody(if(pane==PlayerPane.COVER) PlayerPane.LYRICS else pane,player,user,song,
                            renderedLines,renderedNote,{lyricRetry++},backdrop,bitmap,Modifier.fillMaxSize().padding(8.dp),false,
                            classicOnly=true)
                    })
            } else if (split != null && fold.posture == Posture.Tabletop) {
                FoldColumn(modifier=Modifier.fillMaxSize(),top={
                    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                        when(DebugFold.tabletopStyle){
                            "时钟" -> TabletopClock(tabletopInk)
                            "封面" -> PlayerArt(song,bitmap,Modifier.size(minOf(maxWidth*.70f,maxHeight*.88f)),
                                onBoundsChanged=onArtworkBoundsChanged,hidden=false)
                            else -> PlayerPaneBody(PlayerPane.LYRICS,player,user,song,renderedLines,renderedNote,
                                {lyricRetry++},backdrop,bitmap,Modifier.fillMaxSize(),false,classicOnly=true)
                        }
                    }
                },bottom={
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=4.dp),
                        horizontalAlignment=Alignment.CenterHorizontally){
                        PlayerHandle(onDismiss)
                        AppSegmentedControl(items=listOf("歌词","封面","时钟").map{it to it},selected=DebugFold.tabletopStyle,
                            onSelected={DebugFold.tabletopStyle=it})
                        Text(song.title, style = AppTypography.headline, color = playerTextColor(),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(song.artist, song.albumName, song.platform.title).filter(String::isNotBlank).joinToString(" · "),
                            modifier = Modifier.fillMaxWidth().clickable { onArtistClick(song) },
                            style = AppTypography.caption1, color = playerTextColor(.75f),
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        PlayerSourceSpeedRow(player, backdrop, user){sourceInspector=true}
                        PlayerControls(player,backdrop,compact=true)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            AppIconButton(onClick = { desktopDialog = true }, backdrop = backdrop) {
                                AppIcon("desktopcomputer", "桌面歌词", tint = LocalBrushControlColors.current?.content ?: Color.White.copy(alpha = .75f))
                            }
                            AppIconButton(onClick = { lyricSettingsDialog = true }, backdrop = backdrop) {
                                AppIcon("gearshape", "歌词设置", tint = LocalBrushControlColors.current?.content ?: Color.White.copy(alpha = .75f))
                            }
                            AppIconButton(onClick = { sleepDialog = true }, backdrop = backdrop) {
                                AppIcon("timer", "定时关闭", tint = LocalBrushControlColors.current?.content ?: Color.White.copy(alpha = .75f))
                            }
                        }
                    }
                })
            } else if (landscapePlayer || horizontal) {
                if (pureLyrics) {
                    Box(Modifier.fillMaxSize()) {
                        PlayerPaneBody(PlayerPane.LYRICS, player, user, song, renderedLines, renderedNote,
                            { lyricRetry++ }, backdrop, bitmap, Modifier.fillMaxSize().then(railModifier),
                            useFullStage, classicOnly = false)
                        Box(Modifier.align(Alignment.TopEnd)) {
                            PlayerPlainAction("恢复播放控件", "arrow.down.right.and.arrow.up.left",
                                { pureLyrics = false }, 22.dp)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().padding(vertical = 4.dp)) {
                        val metadata: @Composable () -> Unit = {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PlayerPlainAction("返回", "chevron.left", onDismiss, 20.dp)
                                PlayerArt(song, bitmap, Modifier.size(48.dp),
                                    onBoundsChanged = onArtworkBoundsChanged, hidden = artworkTransitionActive)
                                Column(Modifier.weight(1f).clickable { onArtistClick(song) }) {
                                    Text(song.title, color = playerTextColor(), style = AppTypography.headline,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOf(song.artist, song.albumName).filter(String::isNotBlank).joinToString(" · "),
                                        color = playerTextColor(.8f), style = AppTypography.caption1,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        val toolbar: @Composable (Modifier) -> Unit = { modifier ->
                            PlayerSourceSpeedRow(player, backdrop, user, modifier = modifier,
                                showFavorite = false, compactToolbar = true, trailing = {
                                    PlayerPlainAction("睡眠定时", "timer", { sleepDialog = true }, 21.dp)
                                    PlayerPlainAction("桌面歌词", "desktopcomputer", { desktopDialog = true }, 21.dp)
                                    PlayerPlainAction(if (user.isFavorite(song)) "取消收藏" else "收藏",
                                        if (user.isFavorite(song)) "heart.fill" else "heart", { user.addFavorite(song) }, 24.dp)
                                    PlayerPlainAction("歌词设置", "gearshape", { lyricSettingsDialog = true }, 22.dp)
                                    PlayerPlainAction("纯净歌词", "arrow.up.left.and.arrow.down.right",
                                        { pane = PlayerPane.LYRICS; pureLyrics = true }, 22.dp)
                                }) { sourceInspector = true }
                        }
                        // Keep every action reachable on compact landscape/folded windows.
                        // Wide windows use one header; narrower ones wrap the toolbar below
                        // the title, still in the top region and in the same action order.
                        if (availableWidth >= 740.dp && LocalDensity.current.fontScale < 1.3f) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.weight(1f)) { metadata() }
                                toolbar(Modifier.widthIn(max = 450.dp))
                            }
                        } else {
                            metadata()
                            toolbar(Modifier.fillMaxWidth().padding(top = 2.dp))
                        }
                        PlayerPaneBody(if (pane == PlayerPane.QUEUE) pane else PlayerPane.LYRICS,
                            player, user, song, renderedLines, renderedNote, { lyricRetry++ }, backdrop, bitmap,
                            Modifier.weight(1f).fillMaxWidth().then(railModifier), useFullStage, classicOnly = false)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            PlayerPlainAction("上一曲", SfSymbol.BackwardFilled.systemName, { player.skip(-1) }, 25.dp)
                            PlayerPlainAction(if (player.playing) "暂停" else "播放",
                                if (player.playing) SfSymbol.PauseFilled.systemName else SfSymbol.PlayFilled.systemName,
                                player::toggle, 30.dp)
                            PlayerPlainAction("下一曲", SfSymbol.ForwardFilled.systemName, { player.skip(1) }, 25.dp)
                            Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                PlayerSeekControls(player, backdrop, emptyList(), compact = true)
                            }
                            PlayerPlainAction("播放列表", "music.note.list",
                                { pane = if (pane == PlayerPane.QUEUE) PlayerPane.LYRICS else PlayerPane.QUEUE }, 21.dp)
                        }
                    }
                }
            } else if (pureLyrics && pane == PlayerPane.LYRICS) {
                Box(Modifier.fillMaxSize()) {
                    PlayerPaneBody(PlayerPane.LYRICS, player, user, song, renderedLines, renderedNote,
                        { lyricRetry++ }, backdrop, bitmap, Modifier.fillMaxSize().then(railModifier), useFullStage, false)
                    Box(Modifier.align(Alignment.TopEnd)) {
                        PlayerPlainAction("恢复播放控件", "arrow.down.right.and.arrow.up.left", { pureLyrics = false }, 22.dp)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    PlayerHandle(onDismiss)
                    val coverSize = minOf(availableWidth, availableHeight * (if (small) .37f else .45f), 350.dp)
                    PlayerHeader(song, user, bitmap, expanded = pane == PlayerPane.COVER,
                        coverSize = coverSize, backdrop = backdrop, onDismiss = onDismiss,
                        modifier = Modifier.fillMaxWidth(), onArtworkBoundsChanged = onArtworkBoundsChanged,
                        onArtistClick = onArtistClick,
                        hideArtwork = artworkTransitionActive,
                        onLyricSettings = if (pane == PlayerPane.LYRICS) ({ lyricSettingsDialog = true }) else null)
                    PlayerPaneBody(pane, player, user, song, renderedLines, renderedNote,
                        { lyricRetry++ }, backdrop, bitmap,
                            Modifier.weight(1f).fillMaxWidth().then(railModifier), useFullStage,
                            classicOnly = false)
                    PlayerSourceSpeedRow(player, backdrop, user) { sourceInspector = true }
                    PlayerControls(player, backdrop, compact = small)
                    PlayerPaneButtons(pane, { pane = it }, { desktopDialog = true }, { sleepDialog = true },
                            player.sleepDeadline > 0L, backdrop, compact = small)
                    Spacer(Modifier.height(if (small) 8.dp else 20.dp))
                }
            }
        }
        }
        }
    }
    val useArtworkBackground = !tabletop && (pane != PlayerPane.LYRICS || user.settings.playerLyrics.coverBackground)
    val stageOwnBackground = useFullStage && user.settings.playerLyrics.coverBackground &&
        (lyricMode.paintsLatent || !lyricMode.hostBackground)
    val brightCover = remember(bitmap) { bitmap != null && sampledColor(bitmap, darken = false).luminance() >= .42f }
    val lightArtwork = !stageOwnBackground && brightCover
    val artworkInk = if (lightArtwork) Color(0xFF15151B) else Color.White
    val artworkVeil = if (lightArtwork) Color(0xFFF4F3F6) else Color(0xFF15151B)
    if (colorOsStyle) {
        val surface = COUITheme.colorScheme.backgroundWithCard
        Box(Modifier.fillMaxSize().background(surface)) {
            if (useArtworkBackground)
                FluidArtworkBackground(blurred, base, fluidPhase, artworkVeil, .84f)
            CompositionLocalProvider(LocalLyricInk provides if (tabletop) tabletopInk else if (useArtworkBackground) artworkInk else null,
                androidx.compose.material3.LocalContentColor provides if (tabletop) tabletopInk else COUITheme.colorScheme.labelPrimary) {
                playerContent(emptyBackdrop())
            }
        }
        if (sourceInspector) SourceInspectorDialog(song, user) { sourceInspector = false }
        else if (desktopDialog) DesktopLyricsSettingsDialog(user) { desktopDialog = false }
        else if (lyricSettingsDialog) PlayerLyricsSettingsDialog(user) { lyricSettingsDialog = false }
        else if (sleepDialog) SleepTimerDialog(player) { sleepDialog = false }
     } else GlasmioTheme(isDark = if (tabletop) !tabletopLight else !useArtworkBackground || !lightArtwork,
        colors = if (tabletop) LocalGlassColors.current else defaultGlassColors(!useArtworkBackground || !lightArtwork, if (useArtworkBackground) artworkInk else Color.White),
        appearance = appearance) {
        GlasmioBackdropHost(
            modifier = Modifier.fillMaxSize(),
            captureEnabled = appearance.usesBackdrop,
            sampledContent = {
                if (useArtworkBackground)
                    FluidArtworkBackground(blurred, base, fluidPhase, artworkVeil, .84f)
                else Box(Modifier.fillMaxSize().background(if (tabletop) appSurface else Color(0xFF111116)))
            },
            overlayContent = { layerBackdrop ->
                CompositionLocalProvider(LocalLyricInk provides if (tabletop) tabletopInk else if (useArtworkBackground) artworkInk else Color.White,
                    androidx.compose.material3.LocalContentColor provides if (tabletop) tabletopInk else if (useArtworkBackground) artworkInk else Color.White) {
                    playerContent(layerBackdrop)
                }
            },
        )
        if (sourceInspector) SourceInspectorDialog(song, user) { sourceInspector = false }
        else if (desktopDialog) DesktopLyricsSettingsDialog(user) { desktopDialog = false }
        else if (lyricSettingsDialog) PlayerLyricsSettingsDialog(user) { lyricSettingsDialog = false }
        else if (sleepDialog) SleepTimerDialog(player) { sleepDialog = false }
    }
}

/** Coda's slow moving artwork field, adapted to the existing bounded Android bitmap cache.
 *  Rendering is paused with playback/backgrounding; the color veil preserves text contrast. */
@Composable
private fun FluidArtworkBackground(bitmap: Bitmap?, base: Color, phase: State<Float>,
                                   surface: Color, veil: Float) {
    Box(Modifier.fillMaxSize().background(base)) {
        val image = remember(bitmap) { bitmap?.asImageBitmap() }
        if (image != null) Image(image, contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val t = phase.value
                scaleX = 1.18f; scaleY = 1.18f
                translationX = size.width * .045f * kotlin.math.sin(t)
                translationY = size.height * .045f * kotlin.math.cos(t)
                rotationZ = 2f * kotlin.math.sin(t * 2f)
            }, contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            surface.copy(alpha = veil.coerceAtLeast(.78f)), surface.copy(alpha = veil),
            surface.copy(alpha = (veil + .16f).coerceAtMost(.96f))))))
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
        AppIcon("chevron.down", "收起播放器", tint = LocalBrushControlColors.current?.content ?: Color.White.copy(alpha = .75f), size = 21.dp)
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
        else if (LocalColorOsFluidStyle.current) COUIIcon(COUIIcons.Music, song.title,
            tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(40.dp))
        else AppIcon(SfSymbol.MusicNote, song.title, tint = Color.White, size = 40.dp)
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
        val destination = (if (expanded) playerBounds.value else miniBounds.value) ?: start
        // The immersive endpoint is tall; drawing a scaled square would stretch the image.
        val fullEndpoint = if (expanded) destination else start
        if (fullEndpoint.height > fullEndpoint.width * 1.1f) {
            ImmersiveArtworkFlight(song, start, destination, progress.value, expanded)
            return
        }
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
                         onArtworkBoundsChanged: (Rect?) -> Unit = {}, hideArtwork: Boolean = false,
                         onArtistClick: (MusicTrack) -> Unit = {},
                         onLyricSettings: (() -> Unit)? = null) {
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
        val textWidth by animateDpAsState(if (expanded) maxWidth else (maxWidth - (if (onLyricSettings != null) 162.dp else 118.dp)).coerceAtLeast(1.dp),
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
                Text(song.title, style = if (expanded) AppTypography.title2 else AppTypography.headline,
                    color = playerTextColor(), fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = if (expanded) TextAlign.Center else TextAlign.Start)
                Text(listOf(song.artist.ifBlank { "未知歌手" }, album, song.platform.title).filter(String::isNotBlank).joinToString(" · "),
                    style = AppTypography.subheadline, color = playerTextColor(.68f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = if (expanded) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.clickable(enabled = song.artist.isNotBlank()) { onArtistClick(song) })
            }
            androidx.compose.animation.AnimatedVisibility(!expanded,
                modifier = Modifier.align(Alignment.TopEnd)) {
                Row {
                    AppIconButton(onClick = { user.addFavorite(song) }, size = 44.dp, backdrop = backdrop) {
                        AppIcon(if (user.isFavorite(song)) "heart.fill" else "heart",
                            if (user.isFavorite(song)) "取消收藏" else "收藏",
                            modifier = if (user.isFavorite(song)) Modifier.background(Color(0xFFFF4D6D).copy(alpha = .10f), RoundedCornerShape(20.dp)) else Modifier,
                            tint = if (user.isFavorite(song)) Color(0xFFFF4D6D) else Color.White.copy(alpha = .7f))
                    }
                    onLyricSettings?.let { open ->
                        AppIconButton(onClick = open, size = 44.dp, backdrop = backdrop) {
                            AppIcon("gearshape", "歌词设置", tint = LocalBrushControlColors.current?.content ?: Color.White.copy(alpha = .75f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerPaneBody(pane: PlayerPane, player: AudioPlayer, user: UserData, song: MusicTrack,
                           lines: List<LyricLine>, message: String, retry: () -> Unit,
                           backdrop: Backdrop, artwork: Bitmap?, modifier: Modifier = Modifier,
                           advancedHosted: Boolean = false, classicOnly: Boolean = false) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when (pane) {
            PlayerPane.COVER -> PlayerLyricsPreview(player, lines, user.settings.lyricTranslation,
                user.settings.lyricRomanization, message, retry,
                Modifier.fillMaxWidth())
            PlayerPane.LYRICS -> if (!advancedHosted) {
                PlayerFullLyrics(player, lines, user.settings.lyricTranslation,
                    user.settings.lyricRomanization, message, retry, player::seekTo,
                    if (classicOnly) DebugRender.lyrics(user.settings.playerLyrics).selectAnimation(LyricAnimation.CLASSIC)
                    else DebugRender.lyrics(user.settings.playerLyrics), song, artwork, remember(artwork) { sampledColor(artwork) })
            }
            PlayerPane.QUEUE -> QueuePane(player, backdrop)
        }
    }
}

/** The visible lyrics read the player clock without writing global playback state. */
@Composable
private fun rememberLyricPosition(player: AudioPlayer, lines: List<LyricLine>,
                                  stageFrames: Boolean = false): State<Int> {
    val visible = LocalPageRenderActive.current && MusicRuntime.isForeground
    val advancing = visible && player.playing && lines.isNotEmpty()
    val song = player.track
    val position = remember(player, song?.platform, song?.id) { mutableIntStateOf(player.position) }
    val frameAccurate = remember(lines, stageFrames) { stageFrames || lines.any { it.hasTimedWords } }
    LaunchedEffect(player, song?.platform, song?.id, visible, advancing, frameAccurate) {
        if (!visible) return@LaunchedEffect
        var sampledAt = android.os.SystemClock.elapsedRealtime()
        var sample = player.lyricClockAnchor(sampledAt)
        val clock = PlaybackUiClock(sample)
        position.intValue = clock.position(sampledAt)
        if (advancing) {
            while (true) {
                if (frameAccurate) withFrameNanos { } else delay(90L)
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - sampledAt >= 200L || sample.revision != player.lyricClockRevision) {
                    sample = player.lyricClockAnchor(now)
                    clock.synchronize(sample)
                    sampledAt = now
                }
                val value = clock.position(now)
                if (position.intValue != value) position.intValue = value
            }
        } else {
            snapshotFlow { player.position to player.lyricClockRevision }.collect {
                position.intValue = player.positionForLyrics()
            }
        }
    }
    return position
}

@Composable
private fun PlayerLyricsPreview(player: AudioPlayer, lines: List<LyricLine>,
                                translated: Boolean, roman: Boolean, message: String,
                                retry: () -> Unit, modifier: Modifier = Modifier) {
    val position = rememberLyricPosition(player, lines)
    LyricsPreview(lines, position, translated, roman, message, retry, modifier)
}

@Composable
internal fun PlayerFullLyrics(player: AudioPlayer, lines: List<LyricLine>,
                              translated: Boolean, roman: Boolean, message: String,
                              retry: () -> Unit, seek: (Int) -> Unit, appearance: PlayerLyricPreferences,
                              song: MusicTrack, artwork: Bitmap?, coverTone: Color, browseEnabled: Boolean = true,
                              modifier: Modifier = Modifier.fillMaxSize(), safeBoundsInRoot: Rect? = null,
                              stageBoundsInRoot: Rect? = null) {
    val motion = LocalPageMotionAllowed.current
    val position = rememberLyricPosition(player, lines,
        motion && appearance.animation != LyricAnimation.CLASSIC)
    BoxWithConstraints(modifier) {
        val mode = com.github.mytv.music.ui.player.stage.LyricVisualizers.byId(appearance.animation.upstreamId)
        val density = LocalDensity.current
        val safeHeight = safeBoundsInRoot?.let { with(density) { it.height.toDp() } } ?: maxHeight
        if (appearance.animation == LyricAnimation.CLASSIC || safeHeight < mode.minTextHeight ||
            (lines.isEmpty() && (!mode.drawsWithoutLyrics || message.isNotBlank()))) {
            val rail = safeBoundsInRoot
            val outer = stageBoundsInRoot
            if (rail != null && outer != null) {
                val safeWidth = rail.width.coerceIn(0f, outer.width)
                val safeHeightPx = rail.height.coerceIn(0f, outer.height)
                Box(Modifier.offset { IntOffset((rail.left - outer.left).roundToInt(),
                    (rail.top - outer.top).roundToInt()) }
                    .size(with(density) { safeWidth.toDp() }, with(density) { safeHeightPx.toDp() })) {
                    FullLyrics(lines, position, translated, roman, message, retry, seek, appearance, browseEnabled)
                }
            } else FullLyrics(lines, position, translated, roman, message, retry, seek, appearance, browseEnabled)
        } else {
            key(song.platform, song.id, mode.id) {
                UpstreamLyricStage(player, song, lines, position, translated, roman,
                    appearance, artwork, coverTone, motion, seek, Modifier.fillMaxSize(), safeBoundsInRoot = safeBoundsInRoot)
            }
        }
    }
}

private data class KaraokeSlice(val word: Int, val bounds: Rect, val rtl: Boolean, val before: Float)

/** CurrentMusicX-style continuous feather across the cached shaped paragraph. A gap pauses the
 * sweep, overlapping cues use separate edges, and only the moving edge needs a gradient draw. */
private fun Modifier.timedLyricInk(line: LyricLine, position: State<Int>,
                                   textLayout: () -> TextLayoutResult?, ink: Color, motion: Boolean = false,
                                   baseInk: Color = ink.copy(alpha = .4f)): Modifier = drawWithCache {
    val layout = textLayout() ?: return@drawWithCache onDrawWithContent { drawContent() }
    val widths = FloatArray(line.words.size)
    val runs = mutableListOf<KaraokeSlice>()
    var offset = 0
    for ((wordIndex, word) in line.words.withIndex()) {
        val start = offset.coerceAtMost(layout.layoutInput.text.length)
        offset += word.text.length
        val end = offset.coerceAtMost(layout.layoutInput.text.length)
        var cursor = start
        while (cursor < end) {
            val row = layout.getLineForOffset(cursor)
            val rowEnd = layout.getLineEnd(row, visibleEnd = true)
            if (cursor >= rowEnd) { cursor++; continue }
            val rtl = layout.getBidiRunDirection(cursor) == ResolvedTextDirection.Rtl
            var next = cursor + 1
            while (next < end && next < rowEnd && layout.getLineForOffset(next) == row &&
                (layout.getBidiRunDirection(next) == ResolvedTextDirection.Rtl) == rtl) next++
            val bounds = layout.getPathForRange(cursor, next).getBounds()
            if (bounds.width > 0f && bounds.height > 0f) {
                runs += KaraokeSlice(wordIndex, bounds, rtl, widths[wordIndex])
                widths[wordIndex] += bounds.width
            }
            cursor = next
        }
    }
    val em = layout.layoutInput.style.fontSize.toPx()
    val feather = (em * .5f).coerceAtLeast(1f)
    val sweep = TimedLyricSweep(line.words, widths, feather)
    val lit = Path()
    val moving = Path()
    val envelopes = FloatArray(line.words.size)
    val emphasis = FloatArray(line.words.size) { TimedWordMotion.emphasis(line.words[it]) }
    val gradient = listOf(ink, ink.copy(alpha = 0f))
    val base = baseInk
    onDrawWithContent {
        val now = position.value.toLong()
        val edge = sweep.lineEdge(now)
        moving.reset()
        if (motion) {
            for (i in envelopes.indices) envelopes[i] = TimedWordMotion.envelope(now, line.words[i])
            for (run in runs) if (envelopes[run.word] > .001f) moving.addRect(run.bounds)
        }
        if (moving.isEmpty) drawContent()
        else clipPath(moving, ClipOp.Difference) { this@onDrawWithContent.drawContent() }
        lit.reset()
        for (run in runs) {
            val front = sweep.edgeForWord(now, edge, run.word) - run.before
            val bounds = run.bounds
            val lift = envelopes[run.word]
            fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFeather() {
                val x = if (run.rtl) bounds.right - front else bounds.left + front
                val endX = if (run.rtl) x - feather else x + feather
                drawText(layout, brush = Brush.linearGradient(gradient, start = Offset(x, 0f), end = Offset(endX, 0f)))
            }
            if (lift > .001f) {
                // Shape and wrap the entire paragraph once. Each moving run retains its original
                // bidi direction, word timing and reading position inside that paragraph.
                val stretch = 1f + lift * emphasis[run.word]
                withTransform({
                    translate(top = -em * .045f * lift)
                    scale(stretch, stretch, bounds.center)
                }) {
                    clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) {
                        drawText(layout, color = if (front >= bounds.width) ink else base)
                        if (front < bounds.width && front + feather > 0f) drawFeather()
                    }
                }
            } else if (front >= bounds.width) {
                lit.addRect(bounds)
            } else if (front + feather > 0f) {
                clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) { drawFeather() }
            }
        }
        if (!lit.isEmpty) clipPath(lit) { drawText(layout, color = ink) }
    }
}

@Composable
private fun LyricText(line: LyricLine, position: State<Int>?, active: Boolean,
                      size: androidx.compose.ui.unit.TextUnit, align: TextAlign,
                      modifier: Modifier = Modifier, maxLines: Int = 2) {
    val focusScale by animateFloatAsState(if (active) 1.10f else .96f,
        animationSpec = spring(dampingRatio = .76f, stiffness = 360f), label = "lyric-focus-scale")
    val timed = active && position != null && line.hasTimedWords
    val lyricInk = playerTextColor()
    var textLayout by remember(line, maxLines) { mutableStateOf<TextLayoutResult?>(null) }
    val karaoke = if (timed && position != null)
        Modifier.timedLyricInk(line, position, { textLayout }, lyricInk) else Modifier
    Text(line.text, modifier = modifier.graphicsLayer {
        scaleX = focusScale
        scaleY = focusScale
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin.Center
    }.then(karaoke), fontSize = size,
        color = when { timed -> playerTextColor(.4f); active -> playerTextColor()
            else -> playerTextColor(.38f) },
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        textAlign = align, lineHeight = (size.value * 1.3f).sp,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        onTextLayout = if (timed) ({ textLayout = it }) else null)
}

@Composable
private fun LyricsPreview(lines: List<LyricLine>, position: State<Int>, translated: Boolean,
                          roman: Boolean, message: String, retry: () -> Unit,
                          modifier: Modifier = Modifier) {
    if (lines.isEmpty()) {
        Box(modifier.padding(8.dp).clickable { retry() }, contentAlignment = Alignment.Center) {
            Text(message, color = playerTextColor(.65f), style = AppTypography.subheadline,
                textAlign = TextAlign.Center)
        }
        return
    }
    val active by remember(lines, position) {
        derivedStateOf(structuralEqualityPolicy()) { LyricsParser.activeIndex(lines, position.value.toLong()) }
    }
    val center = active.coerceAtLeast(0)
    // A narrow cover-pane must not overflow into the progress slider. Prioritize the
    // active line and one context line; translations/romanization use a bounded viewport.
    Column(modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        val line = lines[center]
        LyricText(line, position, active == center, 16.sp, TextAlign.Center,
            Modifier.fillMaxWidth(), maxLines = 1)
        if (active == center && roman && line.romanization.isNotBlank())
            Text(line.romanization, fontSize = 11.sp, color = playerTextColor(.70f),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (active == center && translated && line.translation.isNotBlank())
            Text(line.translation, fontSize = 11.sp, color = playerTextColor(.70f),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if ((!(roman && line.romanization.isNotBlank()) && !(translated && line.translation.isNotBlank()))) {
            lines.getOrNull(center + 1)?.let { next ->
                LyricText(next, null, false, 13.sp, TextAlign.Center,
                    Modifier.fillMaxWidth().padding(top = 3.dp), maxLines = 1)
            }
        }
    }
}

/** Portrait preview uses the same lyric clock and timed-word renderer as the legacy player. */
@Composable
private fun ImmersiveLyricPreview(player: AudioPlayer, lines: List<LyricLine>, note: String,
                                  translated: Boolean, roman: Boolean, threeLines: Boolean, contextInk: Color,
                                  retry: () -> Unit, openLyrics: () -> Unit, modifier: Modifier) {
    val position = rememberLyricPosition(player, lines)
    if (lines.isEmpty()) {
        Box(modifier.clickable { if (note.contains("失败")) retry() else openLyrics() }, contentAlignment = Alignment.Center) {
            Text(note.ifBlank { "暂无歌词" }, color = Color.White.copy(alpha = .74f), fontSize = 16.sp,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    val active by remember(lines, position) { derivedStateOf { LyricsParser.activeIndex(lines, position.value.toLong()) } }
    val current = lines.getOrNull(active)
    val before = lines.getOrNull(active - 1)
    val after = lines.getOrNull(active + 1)
    val aux = current?.let { line -> listOfNotNull(line.translation.takeIf { translated && it.isNotBlank() },
        line.romanization.takeIf { roman && it.isNotBlank() }) }.orEmpty()
    val fade = LocalPageMotionAllowed.current
    Column(modifier.clickable(onClick = openLyrics), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        if (threeLines) ImmersiveContextLine(if (aux.size >= 2) aux[1] else before?.text.orEmpty(), contextInk,
            Modifier.fillMaxWidth().weight(1f))
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            androidx.compose.animation.Crossfade(targetState = current, animationSpec = tween(if (fade) 175 else 0),
                label = "immersive lyric line") { line ->
                if (line != null) {
                    var layout by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
                    val timed = line == current && line.hasTimedWords
                    Text(line.text, Modifier.fillMaxWidth().then(if (timed) Modifier.timedLyricInk(line, position, { layout }, Color.White, baseInk = contextInk) else Modifier),
                        color = if (timed) contextInk else Color.White, fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, onTextLayout = if (timed) ({ layout = it }) else null)
                } else Text("", fontSize = 17.sp)
            }
        }
        ImmersiveContextLine(aux.firstOrNull() ?: after?.text.orEmpty(), contextInk, Modifier.fillMaxWidth().weight(1f))
    }
}

@Composable
private fun ImmersiveContextLine(value: String, ink: Color, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(value, color = ink, fontSize = 16.sp,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * CurrentMusicX's AppleMusicLyrics / AppleMusicLyricsRail presentation, adapted to the
 * existing LX-derived LyricLine data and Glasmio full-screen player.
 *
 * Preset: 30sp / 65% row spacing / 1.20x wrapped line height / 1.0x motion /
 * glow on at 100% / view blur on at 100%. Only visuals are changed: audio time is
 * sampled from Media3, never scaled by lyric animation speed.
 */
private object AppleLyricsPreset {
    const val lineSpacing = .65f
    const val lineHeight = 1.20f
    const val animationSpeed = 1f
    const val glowIntensity = 1f
    const val blurStrength = 1f
    const val glowEnabled = true
    const val blurEnabled = true
}

@Composable
private fun FullLyrics(lines: List<LyricLine>, position: State<Int>, translated: Boolean,
                       roman: Boolean, message: String, retry: () -> Unit, seek: (Int) -> Unit,
                       appearance: PlayerLyricPreferences, browseEnabled: Boolean = true) {
    val lyricItems = remember(lines) { lines.toList() }
    if (lyricItems.isEmpty()) {
        LyricsPreview(lyricItems, position, translated, roman, message, retry)
        return
    }
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var browsing by remember(lyricItems) { mutableStateOf(false) }
    var touchScroll by remember(lyricItems) { mutableStateOf(false) }
    LaunchedEffect(list, lyricItems) {
        list.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) {
                browsing = true
                touchScroll = true
            }
        }
    }
    val scrolling = list.isScrollInProgress
    LaunchedEffect(dragged, scrolling, touchScroll) {
        if (touchScroll && !dragged && !scrolling) {
            withFrameNanos { }
            if (!list.isScrollInProgress) touchScroll = false
        }
    }
    // Keep the existing manual-scroll motion throttle, not a material/style switch.
    // Playback-driven scrolling does not inherit touch browsing after the gesture ends.
    val pauseLyricMotion = LyricDisplayPolicy.pauseLyricMotion(dragged, scrolling, touchScroll)
    // The first voice in a shared-timestamp group is the rail target; avoid
    // jittering back and forth between simultaneous vocal lines.
    val active by remember(lyricItems, position) {
        derivedStateOf(structuralEqualityPolicy()) {
            LyricsParser.activeIndex(lyricItems, position.value.toLong())
        }
    }
    val readingTarget = remember(lyricItems, active) {
        val activeLine = lyricItems.getOrNull(active)
        if (activeLine == null) 0 else {
            var first = active
            while (first > 0 && lyricItems[first - 1].startMs == activeLine.startMs) first--
            first
        }
    }
    LaunchedEffect(readingTarget, browsing, dragged, lyricItems) {
        if (!browsing && !dragged) {
            if (kotlin.math.abs(readingTarget - list.firstVisibleItemIndex) > 6) list.scrollToItem(readingTarget)
            else list.animateScrollToItem(readingTarget)
        }
    }
    val density = LocalDensity.current
    // Quantize only the blur radius during the short transition to reuse RenderEffects.
    val blurEffects = remember(density) {
        (1..16).map { step ->
            val radius = with(density) { (step * .5f).dp.toPx() }
            BlurEffect(radius, radius, TileMode.Decal)
        }
    }
    val halo = remember(density) {
        val radius = with(density) { (12f * AppleLyricsPreset.glowIntensity).dp.toPx() }
        BlurEffect(radius, radius, TileMode.Decal)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The rail is vertically anchored by actual list layout, including wrapped rows.
        // Recalculating insets on orientation/density changes does not change media time.
        val fontSize = appearance.fontSize
        val centerOffset = maxOf(28.dp, with(density) { (fontSize * .9f).sp.toDp() })
        val centerInset = (maxHeight / 2 - centerOffset).coerceAtLeast(16.dp)
        val rowInset = with(LocalDensity.current) {
            (fontSize * AppleLyricsPreset.lineSpacing / 2f).sp.toDp()
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(),
            userScrollEnabled = browseEnabled, contentPadding = PaddingValues(vertical = centerInset)) {
            items(lyricItems.size, key = { i -> "${lyricItems[i].startMs}:$i" }) { i ->
                val line = lyricItems[i]
                val activeLine = lyricItems.getOrNull(active)
                val groupActive = activeLine != null && line.startMs == activeLine.startMs
                val distance = kotlin.math.abs(i - readingTarget)
                AppleMusicLyricRow(
                    line = line, position = if (groupActive) position else null,
                    active = groupActive, distance = distance, pauseLyricMotion = pauseLyricMotion,
                    browsing = browsing || pauseLyricMotion,
                    translated = translated, roman = roman, blurEffects = blurEffects, halo = halo,
                    appearance = appearance, past = activeLine != null && line.startMs < activeLine.startMs,
                    modifier = Modifier.fillMaxWidth()
                        .clickable {
                            touchScroll = false
                            browsing = false
                            seek(line.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                        }
                        .padding(horizontal = 18.dp, vertical = rowInset),
                )
            }
        }
        if (browsing) {
            AppButton(onClick = {
                // The following effect owns the scroll back to the current lyric.
                touchScroll = false
                browsing = false
            }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
                size = GlasmioButtonSize.Small) { Text("回到当前歌词") }
        }
        // CurrentMusicX uses an interlude cue for long instrumental breaks.
        val activeStart = lyricItems.getOrNull(active)?.startMs
        val nextStart = lyricItems.getOrNull(active + 1)?.startMs
        val instrumental by remember(lyricItems, position, activeStart, nextStart, browsing) { derivedStateOf {
            !browsing && activeStart != null && nextStart != null &&
                nextStart - activeStart >= 7_000L &&
                position.value.toLong() in (activeStart + 1_000L)..(nextStart - 1_000L)
        } }
        if (instrumental && (appearance.animation != LyricAnimation.CLASSIC || appearance.stageDecoration)) Text("•••", modifier = Modifier.align(Alignment.CenterEnd).padding(end = 22.dp),
            color = playerTextColor(.55f), style = AppTypography.headline)
    }
}

/** One stable text layout per lyric; only the active line reads the playback clock. */
@Composable
private fun AppleMusicLyricRow(line: LyricLine, position: State<Int>?, active: Boolean,
                                distance: Int, pauseLyricMotion: Boolean, browsing: Boolean, translated: Boolean, roman: Boolean,
                                blurEffects: List<BlurEffect>, halo: BlurEffect,
                                appearance: PlayerLyricPreferences, past: Boolean,
                                modifier: Modifier = Modifier) {
    val mode = appearance.animation
    val strength = appearance.animationIntensity.coerceIn(0, 100) / 100f
    val motion = LocalPageMotionAllowed.current && !pauseLyricMotion
    fun millis(base: Int): Int = if (motion) (base * 100f /
        appearance.animationSpeed.coerceIn(25, 200) / AppleLyricsPreset.animationSpeed).toInt().coerceAtLeast(1) else 0
    val activeScale = when (mode) {
        LyricAnimation.CLASSIC -> 1.035f
        LyricAnimation.RUSH -> 1f
        LyricAnimation.AMLL -> 1.08f
        LyricAnimation.AURORA -> 1.04f
        LyricAnimation.RINGS -> 1.10f
        LyricAnimation.WAVE -> 1.06f
        LyricAnimation.VINYL -> 1.015f
        LyricAnimation.JUMP -> 1.06f
        LyricAnimation.MISIDE, LyricAnimation.CINERAMA, LyricAnimation.STARDRIFT -> 1.04f
    }
    val focus by animateFloatAsState(if (active && motion) 1f + (activeScale - 1f) * strength else 1f,
        animationSpec = coreTween(millis(280)), label = "lyric-focus")
    val opacity by animateFloatAsState(if (active) 1f else if (distance <= 1) {
        if (mode == LyricAnimation.RUSH || mode == LyricAnimation.VINYL) .65f else .43f
    } else if (mode == LyricAnimation.RUSH) .46f else .27f,
        animationSpec = coreTween(millis(350)), label = "lyric-opacity")
    val blur by animateFloatAsState(
        if (AppleLyricsPreset.blurEnabled && !appearance.neverBlur && !active &&
            mode != LyricAnimation.RUSH && mode != LyricAnimation.VINYL &&
            (!appearance.clearBlurWhileBrowsing || !browsing)) {
            (if (distance <= 1) 3f else 8f) * AppleLyricsPreset.blurStrength * strength
        } else 0f,
        animationSpec = coreTween(millis(320)), label = "lyric-blur")
    val defaultInk = playerTextColor()
    val playedInk = lyricColor(appearance.playedColor, defaultInk)
    val unplayedInk = lyricColor(appearance.unplayedColor, defaultInk)
    val rowInk = if (active || past) playedInk else unplayedInk
    val timedBaseInk = lyricColor(appearance.unplayedColor, defaultInk.copy(alpha = .4f))
    val fontSize = appearance.fontSize
    val secondarySize = (fontSize * (16f / 30f)).coerceAtLeast(1f)
    val shape = TextStyle(fontSize = fontSize.sp,
        lineHeight = (fontSize * AppleLyricsPreset.lineHeight).sp,
        fontWeight = if (mode == LyricAnimation.RUSH) FontWeight.Bold else FontWeight.SemiBold,
        textAlign = if (mode in setOf(LyricAnimation.RINGS, LyricAnimation.WAVE, LyricAnimation.VINYL, LyricAnimation.JUMP))
            TextAlign.Center else TextAlign.Start,
        color = rowInk)
    Column(modifier.graphicsLayer {
        // Explicit user colors are rendered as selected; only automatic ink uses
        // distance-based alpha. Blur remains a separate user preference.
        alpha = if ((if (active || past) appearance.playedColor else appearance.unplayedColor) != "auto") 1f else opacity
        scaleX = focus
        scaleY = focus
        if (mode == LyricAnimation.JUMP && active && motion && appearance.stageDecoration && position != null) {
            val elapsed = (position.value.toLong() - line.startMs).coerceAtLeast(0L)
            val length = 550f * 100f / appearance.animationSpeed.coerceIn(25, 200)
            val progress = (elapsed / length).coerceIn(0f, 1f)
            translationY = -18.dp.toPx() * strength * 4f * progress * (1f - progress)
        }
        // RenderEffect is supported from Android 12, below this application's minSdk 33.
        renderEffect = if (blur > 0.01f) {
            blurEffects.getOrNull((blur * 2f).roundToInt().coerceAtMost(16) - 1)
        } else null
    }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.fillMaxWidth()) {
            if (active && AppleLyricsPreset.glowEnabled && mode != LyricAnimation.RUSH &&
                (mode != LyricAnimation.AMLL || appearance.stageDecoration)) {
                Text(line.text, style = shape.copy(color = playedInk.copy(alpha =
                    (if (line.hasTimedWords) .24f else .46f) * AppleLyricsPreset.glowIntensity)),
                    modifier = Modifier.fillMaxWidth().graphicsLayer { renderEffect = halo })
            }
            AppleMusicTimedInk(line, position, active, !pauseLyricMotion, shape,
                playedInk, timedBaseInk, Modifier.fillMaxWidth())
        }
        if (roman && line.romanization.isNotBlank()) Text(line.romanization,
            color = rowInk.copy(alpha = if (active) .70f else .56f),
            style = shape.copy(fontSize = secondarySize.sp, lineHeight = (secondarySize * 1.25f).sp,
                fontWeight = FontWeight.Normal))
        if (translated && line.translation.isNotBlank()) Text(line.translation,
            color = rowInk.copy(alpha = if (active) .76f else .56f),
            style = shape.copy(fontSize = secondarySize.sp, lineHeight = (secondarySize * 1.25f).sp,
                fontWeight = FontWeight.Normal))
    }
}

@Composable
private fun AppleMusicTimedInk(line: LyricLine, position: State<Int>?, active: Boolean, animateWords: Boolean,
                               shape: TextStyle, playedInk: Color, unplayedInk: Color,
                               modifier: Modifier = Modifier) {
    val timed = active && position != null && line.hasTimedWords
    var textLayout by remember(line, shape.fontSize) { mutableStateOf<TextLayoutResult?>(null) }
    val karaoke = if (timed && position != null)
        Modifier.timedLyricInk(line, position, { textLayout }, playedInk,
            motion = animateWords && android.animation.ValueAnimator.areAnimatorsEnabled(),
            baseInk = unplayedInk) else Modifier
    val drawRate = if (timed) LocalAppFrameRate.current else 0f
    Text(line.text, modifier = modifier.appFrameRate(drawRate).then(karaoke), style = shape.copy(
        color = if (timed) unplayedInk else shape.color),
        onTextLayout = if (timed) ({ textLayout = it }) else null)
}

@Composable
private fun QueuePane(player: AudioPlayer, backdrop: Backdrop) {
    val queue = player.upcoming().toList()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val darkModes = playerTextColor().luminance() >= .5f
        val modeInk = if (darkModes) Color(0xFFF2F2F4) else Color(0xFF232328)
        val modeSecondary = if (darkModes) Color(0xFFE0E0E4) else Color(0xFF414149)
        val modeSurface = if (darkModes) Color(0xFF202024) else Color(0xFFF1F1F4)
        val modeSelected = if (darkModes) Color(0xFF42434B) else Color.White
        val modeColors = LocalGlassColors.current.copy(isDark = darkModes, content = modeInk,
            secondaryContent = modeSecondary, container = modeSurface,
            elevatedBackground = modeSurface, prominentContainer = modeSelected)
        CompositionLocalProvider(LocalGlassColors provides modeColors,
            LocalGlassAppearance provides LocalGlassAppearance.current.copy(
                liquidGlassEnabled = false, reduceTransparency = true),
            LocalPlaybackSegmentColors provides PlaybackSegmentPalette(modeSurface, modeSelected, modeInk, modeSecondary)) {
        AppSegmentedControl(
            items = PlaybackMode.entries.map { it to it.label }, selected = player.mode,
            onSelected = player::setMode, backdrop = backdrop, height = 40.dp, modifier = Modifier.fillMaxWidth(),
            itemContent = { value, selected ->
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    AppIcon(value.symbol, value.label,
                        tint = if (selected) modeInk else modeSecondary, size = 17.dp)
                    Text(when (value) {
                        PlaybackMode.ORDER -> "顺序"
                        PlaybackMode.SHUFFLE -> "随机"
                        PlaybackMode.REPEAT_ALL -> "列表"
                        PlaybackMode.REPEAT_ONE -> "单曲"
                    }, fontSize = 11.sp,
                        color = if (selected) modeInk else modeSecondary)
                }
            })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("继续播放", style = AppTypography.headline, color = playerTextColor(), modifier = Modifier.weight(1f))
            Text("${queue.size} 首", style = AppTypography.caption1, color = playerTextColor(.65f))
        }
        if (queue.isEmpty()) Text("没有后续歌曲", style = AppTypography.subheadline, color = playerTextColor(.65f))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(queue, key = { "${it.platform.key}:${it.id}" }) { song ->
                Row(Modifier.fillMaxWidth().clickable { player.requestTrack(song) }.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Artwork(song.cover, song.platform, song.title, Modifier.size(46.dp), track = song)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = AppTypography.subheadline, color = playerTextColor(),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, style = AppTypography.caption1, color = playerTextColor(.58f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(timeString(song.duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
                        style = AppTypography.caption2, color = playerTextColor(.6f))
                    Spacer(Modifier.width(5.dp))
                    AppIconButton(onClick = { player.removeQueueItem(song) }, size = 44.dp, backdrop = backdrop) {
                        AppIcon("xmark", "从播放列表移除 ${song.title}", tint = LocalBrushControlColors.current?.content ?: Color.White.copy(alpha = .75f), size = 18.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerControls(player: AudioPlayer, backdrop: Backdrop, compact: Boolean) {
    val context = LocalContext.current
    val song = player.track
    var chorusSegments by remember(song?.platform, song?.id) { mutableStateOf(emptyList<ChorusSegment>()) }
    LaunchedEffect(song?.platform, song?.id) {
        chorusSegments = emptyList()
        if (song != null) {
            chorusSegments = withTimeoutOrNull(5_000L) {
                try { CurrentMusicServices.chorus(context.applicationContext, song) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { emptyList() }
            }.orEmpty()
        }
    }
    Column(Modifier.fillMaxWidth()) {
        key(song?.platform, song?.id) { PlayerSeekControls(player, backdrop, chorusSegments) }
        Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            PlayerPlainAction("上一曲", SfSymbol.BackwardFilled.systemName, { player.skip(-1) }, 32.dp)
            PlayerPlainAction(if (player.playing) "暂停" else "播放",
                if (player.playing) SfSymbol.PauseFilled.systemName else SfSymbol.PlayFilled.systemName,
                player::toggle, 35.dp)
            PlayerPlainAction("下一曲", SfSymbol.ForwardFilled.systemName, { player.skip(1) }, 32.dp)
        }
        if (player.buffering || player.message.isNotBlank())
            Text(if (player.buffering) "正在缓冲…" else player.message, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = playerTextColor(.7f), style = AppTypography.caption2)
    }
}

@Composable
private fun PlayerSeekControls(player: AudioPlayer, backdrop: Backdrop, chorusSegments: List<ChorusSegment>, compact: Boolean = false) {
    val duration = player.duration
    var pendingSeek by remember(duration > 0) { mutableStateOf<Float?>(null) }
    val position = pendingSeek?.let { (it * duration).roundToInt() } ?: player.position
    val ratio = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    // Use the same contrast decision as the full-player backdrop, not the global theme.
    // A fixed middle-gray unplayed rail remains distinguishable against either veil.
    val seekInk = Color.White.copy(alpha = .9f)
    val seekTrack = Color(0xFF92929B)
    // Preserve the native slider and add a subtle local veil even over a self-painted stage.
    val seekSurface = LocalBrushControlColors.current?.surface ?: Color(0xFF202024).copy(alpha = .9f)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.fillMaxWidth(if (compact) .84f else 1f)
        .background(seekSurface, RoundedCornerShape(18.dp))) {
        if (LocalColorOsFluidStyle.current) {
            IntentSlider(
                value = ratio,
                onValueChange = { pendingSeek = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = duration > 0,
                showThumb = true,
                materialBackdrop = false,
                playbackState = if (player.playing) IntentSliderPlaybackState.Playing
                    else IntentSliderPlaybackState.Paused,
                size = if (compact) IntentSliderSize.Small else IntentSliderSize.Large,
                colors = IntentSliderDefaults.intentSliderColors(backgroundColor = seekTrack,
                    progressColor = seekInk, secondaryProgressColor = seekTrack,
                    thumbColor = seekInk),
                onValueChangeFinished = {
                    val target = pendingSeek
                    pendingSeek = null
                    if (target != null && duration > 0) player.seekTo((target * duration).roundToInt())
                },
            )
        } else {
            GlasmioSlider(value = ratio, enabled = duration > 0, backdrop = backdrop,
                contrastInk = seekInk,
                onValueChange = { pendingSeek = it },
                onValueChangeFinished = {
                    val target = pendingSeek
                    pendingSeek = null
                    if (target != null && duration > 0) player.seekTo((target * duration).roundToInt())
                },
                onValueChangeCancelled = { pendingSeek = null },
                modifier = Modifier.fillMaxWidth())
        }
        if (chorusSegments.isNotEmpty()) ChorusProgressHighlights(
            chorusSegments, duration.toLong(), ratio, modifier = Modifier.align(Alignment.Center))
    }
    Row(Modifier.fillMaxWidth().padding(top = if (compact) 2.dp else 0.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(timeString(position), style = AppTypography.caption2, color = playerTextColor(.82f),
            maxLines = 1)
        Text(timeString(duration), style = AppTypography.caption2, color = playerTextColor(.82f),
            maxLines = 1)
    }
    }
}

/** Adds CurrentMusicX's timed gold chorus bands over Glasmio's native glass seek control. */
@Composable
private fun ChorusProgressHighlights(segments: List<ChorusSegment>, durationMs: Long,
                                     progress: Float, modifier: Modifier = Modifier) {
    if (durationMs <= 0) return
    val accent = LocalGlassColors.current.accent
    val gold = Color(0xFFFFD166)
    val position = (progress * durationMs).toLong()
    val merged = remember(segments, durationMs) {
        val ranges = mutableListOf<ChorusSegment>()
        for (segment in segments.sortedBy { it.startMs }) {
            if (segment.startMs !in 0L until durationMs || segment.endMs <= segment.startMs) continue
            val end = minOf(durationMs, segment.endMs)
            val previous = ranges.lastOrNull()
            if (previous != null && segment.startMs <= previous.endMs) {
                ranges[ranges.lastIndex] = previous.copy(endMs = maxOf(previous.endMs, end))
            } else {
                ranges += segment.copy(endMs = end)
            }
        }
        ranges.toList()
    }
    val inChorus = merged.any { position >= it.startMs && position < it.endMs }
    val glow by animateFloatAsState(if (inChorus) 1f else 0f,
        animationSpec = coreTween(280, easing = LinearOutSlowInEasing), label = "chorus-progress-color")
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current ==
        androidx.compose.ui.unit.LayoutDirection.Rtl
    Canvas(modifier.fillMaxWidth().height(40.dp)) {
        if (size.width <= 0f) return@Canvas
        val y = size.height / 2f
        val playedUntil = size.width * progress
        val stroke = 3.5.dp.toPx()
        val color = lerp(accent, gold, glow)
        fun x(logical: Float) = if (rtl) size.width - logical else logical
        for (segment in merged) {
            val start = size.width * (segment.startMs.toDouble() / durationMs).toFloat()
            val end = size.width * (segment.endMs.toDouble() / durationMs).toFloat()
            drawLine(gold.copy(alpha = .58f), Offset(x(start), y), Offset(x(end), y), stroke, StrokeCap.Round)
            if (playedUntil > start) {
                drawLine(color, Offset(x(start), y), Offset(x(minOf(playedUntil, end)), y), stroke, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun PlayerPlainAction(label: String, symbol: String, onClick: () -> Unit, size: Dp) {
    val transport = symbol in setOf(SfSymbol.BackwardFilled.systemName, SfSymbol.ForwardFilled.systemName,
        SfSymbol.PlayFilled.systemName, SfSymbol.PauseFilled.systemName)
    val color = when (symbol) {
        "heart.fill" -> Color(0xFFFF4D6D)
        "heart" -> Color.White.copy(alpha = .7f)
        else -> if (transport) Color.White.copy(alpha = .9f)
            else LocalBrushControlColors.current?.content ?: Color.White.copy(alpha = .75f)
    }
    AppIconButton(onClick = onClick, size = 44.dp, sampleBackdrop = false) {
        AppIcon(symbol, label, size = size, tint = color)
    }
}

@Composable
private fun PlayerPaneButtons(pane: PlayerPane, onPane: (PlayerPane) -> Unit,
                              onDesktop: () -> Unit, onSleep: () -> Unit, sleepActive: Boolean,
                              backdrop: Backdrop, compact: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = if (compact) 3.dp else 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        listOf(PlayerPane.LYRICS, PlayerPane.QUEUE).forEach { item ->
            AppIconButton(onClick = { onPane(if (pane == item) PlayerPane.COVER else item) },
                backdrop = backdrop, size = if (compact) 40.dp else 48.dp) {
                AppIcon(item.symbol, item.label,
                    tint = if (pane == item) (if (LocalColorOsFluidStyle.current) COUITheme.colorScheme.primary else Color(0xFFFF4245)) else Color.White.copy(alpha = .75f), size = 24.dp)
            }
        }
        AppIconButton(onClick = onDesktop, backdrop = backdrop, size = if (compact) 40.dp else 48.dp) {
            AppIcon("desktopcomputer", "桌面歌词", tint = LocalBrushControlColors.current?.content ?: Color.White.copy(alpha = .75f), size = 24.dp)
        }
        AppIconButton(onClick = onSleep, backdrop = backdrop, size = if (compact) 40.dp else 48.dp) {
            AppIcon("timer", "睡眠定时", tint = if (sleepActive) LocalGlassColors.current.accent
                else Color.White.copy(alpha = .75f), size = 23.dp)
        }
    }
}

@Composable
private fun SleepTimerDialog(player: AudioPlayer, onClose: () -> Unit) {
    var minutes by remember { mutableIntStateOf(30) }
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(player.sleepDeadline) {
        while (player.sleepDeadline > 0L) {
            now = android.os.SystemClock.elapsedRealtime()
            delay(1_000L)
        }
    }
    val remaining = ((player.sleepDeadline - now).coerceAtLeast(0L) + 999L) / 1000L
    AppAlertDialog(onDismissRequest = onClose, title = "睡眠定时",
        message = if (player.sleepDeadline > 0L)
            "剩余 ${remaining / 60} 分 ${remaining % 60} 秒；到时自动停止播放。"
        else "设置播放时长，时间结束后自动停止播放。") {
        Text("$minutes 分钟", style = AppTypography.headline)
        listOf(listOf(15, 30, 45), listOf(60, 90)).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { value ->
                    AppButton(onClick = { minutes = value }, modifier = Modifier.weight(1f)) {
                        Text(if (minutes == value) "$value 分 ✓" else "$value 分")
                    }
                }
            }
        }
        AppButton(onClick = { player.scheduleSleepTimer(minutes); onClose() },
            modifier = Modifier.fillMaxWidth()) { Text("开启睡眠定时") }
        if (player.sleepDeadline > 0L) AppButton(
            onClick = { player.cancelSleepTimer(); onClose() },
            modifier = Modifier.fillMaxWidth()) { Text("关闭睡眠定时") }
    }
}
