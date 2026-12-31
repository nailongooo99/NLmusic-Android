package com.apple.android.music

import com.github.mytv.music.ui.player.stage.paintsLatent
import androidx.compose.ui.platform.LocalView

import android.graphics.Bitmap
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
import androidx.compose.ui.input.pointer.PointerEventPass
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
import io.github.suqi8.coui.kmp.basic.Slider as COUISlider
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Music
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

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
 * The full player is an overlay with a single immersive cover layout and an
 * explicitly navigable lyric pane. The existing media service remains the owner.
 */
@Composable
fun FullPlayerSheet(player: AudioPlayer, user: UserData, visible: Boolean, onDismiss: () -> Unit,
                    onArtistClick: (MusicTrack) -> Unit = {},
                    artworkTransitionActive: Boolean = false,
                    onArtworkBoundsChanged: (Rect?) -> Unit = {},
                    dockBounds: State<Rect?>? = null,
                    onReopen: () -> Unit = {},
                    onExpansionChanged: (Float) -> Unit = {},
                    onBackProgress: (Float) -> Unit = {},
                    tapWave: Boolean = false) {
    val song = player.track?.let(user::withLibraryCover)
    val view = LocalView.current
    DisposableEffect(view, visible, song != null, user.settings.keepPlayerScreenOn, MusicRuntime.isForeground) {
        val keep = visible && song != null && user.settings.keepPlayerScreenOn && MusicRuntime.isForeground
        val previous = view.keepScreenOn
        if (keep) view.keepScreenOn = true
        onDispose { if (keep) view.keepScreenOn = previous }
    }
    // A single expansion timeline is shared by open, interactive Back, cancellation,
    // and close. Interruption starts from the last displayed frame.
    val expansion = remember { Animatable(0f) }
    var drag by remember { mutableFloatStateOf(0f) }
    var viewport by remember { mutableStateOf<Rect?>(null) }
    val effective = (expansion.value * (1f - drag)).coerceIn(0f, 1f)
    val target = visible && song != null
    val present = target || effective > .001f
    val waveOpening = tapWave && effective < .999f && present && android.animation.ValueAnimator.areAnimatorsEnabled() &&
        !MusicRuntime.startupCompatibilityFallback && !MusicRuntime.glassCompatibilityFallback && !MusicRuntime.couiCompatibilityFallback
    val waveAllowed = android.animation.ValueAnimator.areAnimatorsEnabled() && !MusicRuntime.startupCompatibilityFallback
    val wave = brushWaveModifier({ if (waveOpening) effective else 1f },
        { dockBounds?.value?.center?.let { center -> viewport?.topLeft?.let { center - it } ?: center } },
        waveAllowed && !MusicRuntime.glassCompatibilityFallback && !MusicRuntime.couiCompatibilityFallback,
        LocalGlassColors.current.accent)
    val colorOs = LocalColorOsFluidStyle.current
    val expansionChanged by rememberUpdatedState(onExpansionChanged)
    val backChanged by rememberUpdatedState(onBackProgress)
    SideEffect { expansionChanged(effective) }
    LaunchedEffect(target) {
        val start = (expansion.value * (1f - drag)).coerceIn(0f, 1f)
        expansion.snapTo(start)
        drag = 0f
        backChanged(0f)
        val end = if (target) 1f else 0f
        if (tapWave && waveAllowed && !MusicRuntime.glassCompatibilityFallback && !MusicRuntime.couiCompatibilityFallback)
            expansion.animateTo(end, tween(2400, easing = androidx.compose.animation.core.CubicBezierEasing(.22f, .8f, .36f, 1f)))
        else if (waveAllowed)
            expansion.animateTo(end, spring(dampingRatio = 1f, stiffness = 500f))
        else expansion.snapTo(end)
    }
    BackHandler(enabled = !target && present) { /* docking owns Back until it settles */ }
    if (!present || song == null) return
    val clickBlocker = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().appFrameRate(LocalAppFrameRate.current).zIndex(50f)
        .onGloballyPositioned { viewport = it.boundsInRoot() }
        .graphicsLayer {
            val p = effective
            val full = viewport
            val dock = dockBounds?.value
            if (waveOpening) {
                scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f; clip = false
            } else if (full != null && dock != null &&
                PlayerDockPolicy.validRect(full.left, full.top, full.right, full.bottom) &&
                PlayerDockPolicy.validRect(dock.left, dock.top, dock.right, dock.bottom) &&
                PlayerDockPolicy.validLayer(size.width, size.height)) {
                val dockWidth = PlayerDockPolicy.clampDock(dock.width, size.width)
                val dockHeight = PlayerDockPolicy.clampDock(dock.height, size.height)
                val width = dockWidth + (size.width - dockWidth) * p
                val height = dockHeight + (size.height - dockHeight) * p
                scaleX = width / size.width.coerceAtLeast(1f)
                scaleY = height / size.height.coerceAtLeast(1f)
                translationX = (dock.center.x - full.center.x) * (1f - p)
                translationY = (dock.center.y - full.center.y) * (1f - p)
                shape = RoundedCornerShape((if (colorOs) 32.dp else 26.dp) * (1f - p))
                clip = p < .999f
            } else {
                // A layer can have zero size while a previous frame's bounds remain cached.
                scaleX = 1f
                scaleY = 1f
                translationX = 0f
                translationY = if (size.height.isFinite()) size.height.coerceAtLeast(0f) * (1f - p) else 0f
                clip = false
            }
            // Reveal the real dock, not a screenshot of the player at its endpoint.
            alpha = if (waveOpening) 1f else (p / .25f).coerceIn(0f, 1f)
        }.then(if (waveOpening) wave else Modifier).clickable(interactionSource = clickBlocker, indication = null) { }) {
        MusicPageRenderScope(active = target && MusicRuntime.isForeground,
            transitioning = !target && MusicRuntime.isForeground, motionAllowed = !DebugRender.pauseDecoration) {
            CompositionLocalProvider(LocalTransparentBackgroundControls provides false) {
                FullPlayerContent(player, user, song, onDismiss, onArtistClick,
                    artworkTransitionActive, onArtworkBoundsChanged,
                    { progress -> drag = progress; backChanged(progress) }, target)
            }
        }
    }
    // A tap on the shrinking dock reverses the same expansion, instead of
    // constructing another player after the old surface leaves composition.
    val dock = dockBounds?.value
    if (!target && dock != null && PlayerDockPolicy.validRect(dock.left, dock.top, dock.right, dock.bottom)) {
        val density = LocalDensity.current
        val origin = viewport?.takeIf { PlayerDockPolicy.validRect(it.left, it.top, it.right, it.bottom) }?.topLeft ?: Offset.Zero
        Box(Modifier.zIndex(51f)
            .offset { androidx.compose.ui.unit.IntOffset((dock.left - origin.x).toInt(), (dock.top - origin.y).toInt()) }
            .requiredSize(with(density) { dock.width.toDp() }, with(density) { dock.height.toDp() })
            .clickable(onClick = onReopen))
    }
}

@Composable
private fun FullPlayerContent(player: AudioPlayer, user: UserData, song: MusicTrack, onDismiss: () -> Unit,
                              onArtistClick: (MusicTrack) -> Unit,
                              artworkTransitionActive: Boolean,
                              onArtworkBoundsChanged: (Rect?) -> Unit,
                              onBackProgress: (Float) -> Unit, visible: Boolean) {
    // The active pane is independent of the song and window orientation. Auto-next
    // and rotation must not force the user out of the lyrics they are reading.
    var portraitLyrics by remember { mutableStateOf(false) }
    var portraitPure by remember { mutableStateOf(false) }
    val landscapePlayer = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
        LocalNLFold.current.posture != Posture.Book && LocalNLFold.current.posture != Posture.Tabletop
    val showLyrics = (landscapePlayer && !user.settings.conceptPlayer) || portraitLyrics
    val pureLyrics = !landscapePlayer && portraitPure
    var desktopDialog by remember { mutableStateOf(false) }
    var sleepDialog by remember { mutableStateOf(false) }
    var lyricSettingsDialog by remember { mutableStateOf(false) }
    var biliSubtitleDialog by remember(song.id, song.platform) { mutableStateOf(false) }
    var sourceInspector by remember { mutableStateOf(false) }
    var speedDialog by remember { mutableStateOf(false) }
    var effectsDialog by remember { mutableStateOf(false) }
    var queueDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val settings = user.settings
    val bitmap = rememberArtworkBitmap(song.cover, song)
    val palette = rememberImmersivePalette(bitmap, "${song.platform.key}:${song.id}:${song.cover}", settings.immersivePalette)
    val lyricAppearance = DebugRender.lyrics(settings.playerLyrics)
    val colorOsStyle = LocalColorOsFluidStyle.current
    val themeSurface = if (colorOsStyle) COUITheme.colorScheme.backgroundWithCard else LocalGlassColors.current.groupedBackground
    val lyricSurface = if (lyricAppearance.coverBackground) Color(palette.bottom) else themeSurface
    val lyricInk = if (lyricSurface.luminance() > .42f) Color(0xff15151b) else Color.White
    val lyricSecondary = lyricInk.copy(alpha = if (settings.immersiveHighContrast) 1f else .78f)
    val modal = sourceInspector || desktopDialog || lyricSettingsDialog || biliSubtitleDialog || sleepDialog || speedDialog || effectsDialog || queueDialog
    var chromeVisible by remember { mutableStateOf(true) }
    var touchEpoch by remember { mutableIntStateOf(0) }
    var touching by remember(landscapePlayer) { mutableStateOf(false) }
    val accessibility = remember(context) {
        context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    }
    var touchExploration by remember(accessibility) { mutableStateOf(accessibility?.isTouchExplorationEnabled == true) }
    DisposableEffect(accessibility) {
        val listener = android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener {
            touchExploration = it
        }
        accessibility?.addTouchExplorationStateChangeListener(listener)
        onDispose { accessibility?.removeTouchExplorationStateChangeListener(listener) }
    }
    // Landscape uses this lyric/cover layout, not ImmersivePlayerScreen's portrait branch.
    val landscapeAutoHide = landscapePlayer && LocalNLFold.current?.separating != true &&
        !touchExploration && MusicRuntime.isForeground && !artworkTransitionActive
    LaunchedEffect(showLyrics, landscapePlayer, landscapeAutoHide, modal, touchEpoch, touching, touchExploration, visible) {
        chromeVisible = true
        if (visible && showLyrics && !touchExploration && (!landscapePlayer || landscapeAutoHide) && !modal && !touching) {
            delay(3_000)
            chromeVisible = false
        }
    }
    val hideLyricStatus = showLyrics && !chromeVisible && !modal
    val retainMetadata = settings.playerLyrics.retainMetadataWhenIdle && !pureLyrics
    val motion = LocalPageMotionAllowed.current && android.animation.ValueAnimator.areAnimatorsEnabled() &&
        !MusicRuntime.startupCompatibilityFallback && !modal
    val returnToCover = { portraitPure = false; portraitLyrics = false }
    val dismissNow by rememberUpdatedState(onDismiss)
    var backProgress by remember { mutableFloatStateOf(0f) }
    val returnsToCover = showLyrics && (!landscapePlayer || settings.conceptPlayer)
    LaunchedEffect(showLyrics, pureLyrics, visible) {
        if (visible) { backProgress = 0f; onBackProgress(0f) }
    }
    NLBackHandler(enabled = visible, resetOnCommit = false, ownerKey = Triple(song.libraryKey, showLyrics, pureLyrics), onProgress = {
        backProgress = if (modal) 0f else it
        onBackProgress(if (modal || returnsToCover) 0f else it)
    }) {
        when {
            sourceInspector -> sourceInspector = false
            sleepDialog -> sleepDialog = false
            desktopDialog -> desktopDialog = false
            biliSubtitleDialog -> biliSubtitleDialog = false
            lyricSettingsDialog -> lyricSettingsDialog = false
            speedDialog -> speedDialog = false
            effectsDialog -> effectsDialog = false
            queueDialog -> queueDialog = false
            landscapePlayer && !settings.conceptPlayer -> dismissNow()
            pureLyrics -> portraitPure = false
            showLyrics -> returnToCover()
            else -> dismissNow()
        }
    }
    val lightStatus = if (showLyrics) lyricInk.luminance() < .45f else palette.lightTop
    val lightNav = showLyrics && lyricInk.luminance() < .45f
    DisposableEffect(context, lightStatus, lightNav) {
        val activity = context as? ComponentActivity
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val oldStatus = controller?.isAppearanceLightStatusBars
        val oldNav = controller?.isAppearanceLightNavigationBars
        val statusType = androidx.core.view.WindowInsetsCompat.Type.statusBars()
        val wasStatusVisible = activity?.window?.decorView?.let {
            androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(statusType)
        } ?: true
        controller?.isAppearanceLightStatusBars = lightStatus
        controller?.isAppearanceLightNavigationBars = lightNav
        onDispose {
            if (wasStatusVisible) controller?.show(statusType) else controller?.hide(statusType)
            if (oldStatus != null) controller?.isAppearanceLightStatusBars = oldStatus
            if (oldNav != null) controller?.isAppearanceLightNavigationBars = oldNav
        }
    }

    LaunchedEffect(context, hideLyricStatus) {
        val activity = context as? ComponentActivity
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val type = androidx.core.view.WindowInsetsCompat.Type.statusBars()
        if (hideLyricStatus) controller?.hide(type) else controller?.show(type)
    }

    // Both panes share the same loaded lyric data and service-owned clock.
    var lyricRetry by remember(song.id, song.platform) { mutableIntStateOf(0) }
    var lines by remember(song.id, song.platform) { mutableStateOf<List<LyricLine>>(emptyList()) }
    var lyricMessage by remember(song.id, song.platform) { mutableStateOf(if(song.platform==Platform.BILIBILI) "正在获取字幕…" else "正在获取歌词…") }
    val lyricAlternate = user.libraryLyricSource(song)
    LaunchedEffect(song.id, song.platform, settings.lyricSource,
        settings.playerLyrics.publicMetadata, lyricAlternate, lyricRetry) {
        lines = emptyList()
        lyricMessage = if(song.platform==Platform.BILIBILI) "正在获取字幕…" else "正在获取歌词…"
        try {
            lines = LyricRepository.get(context.applicationContext, song)
            lyricMessage = if (lines.isEmpty()) (if(song.platform==Platform.BILIBILI) "暂无字幕" else "暂无可用歌词") else ""
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { lyricMessage = if(song.platform==Platform.BILIBILI) "字幕加载失败，点击重试" else "歌词加载失败，点击重试" }
    }
    val offset = user.lyricOffset(song, player.queueOriginTrack)
    val (renderedLines, renderedNote) = remember(song, player.duration, player.buffering, lines, lyricMessage, offset) {
        val (raw, note) = previewLyrics(song, player.duration.toLong(), player.buffering, lines, lyricMessage)
        shiftedLyrics(raw, offset) to note
    }

    Box(Modifier.fillMaxSize().graphicsLayer {
        val progress = backProgress.coerceIn(0f, 1f)
        scaleX = if (returnsToCover) 1f - progress * .025f else 1f
        scaleY = scaleX
        translationY = if (returnsToCover) size.height * progress * .02f else 0f
    }) {
    if (!showLyrics) {
        CompositionLocalProvider(LocalLyricInk provides Color.White) {
            ImmersivePlayerScreen(player, user, song, bitmap, palette, artworkTransitionActive,
                onArtworkBoundsChanged, onDismiss, { onArtistClick(song) }, { DebugFold.tabletopStyle = "歌词"; portraitLyrics = true },
                { sleepDialog = true }, { sourceInspector = true }, { desktopDialog = true },
                { if(song.platform==Platform.BILIBILI) biliSubtitleDialog=true else lyricSettingsDialog = true }, { portraitLyrics = true; portraitPure = true },
                modal,
                queueContent = { QueuePane(player, emptyBackdrop()) },
                lyrics = { modifier ->
                    ImmersiveLyricPreview(player, renderedLines, renderedNote, settings.lyricTranslation,
                        settings.lyricRomanization, settings.immersiveThreeLines,
                        Color.White.copy(alpha = ImmersiveArtworkPolicy.inkAlpha(palette,
                            if (settings.immersiveHighContrast) .8f else .48f,
                            if (settings.immersiveHighContrast) 4.5 else 3.0)), { lyricRetry++ },
                        { DebugFold.tabletopStyle = "歌词"; portraitLyrics = true }, modifier)
                })
        }
    } else {
        val fold = LocalNLFold.current
        val tabletop = fold.posture == Posture.Tabletop
        val tabletopClock = tabletop && DebugFold.tabletopStyle == "时钟" && !pureLyrics
        val density = LocalDensity.current
        val lyricMode = com.github.mytv.music.ui.player.stage.LyricVisualizers.byId(lyricAppearance.animation.upstreamId)
        var lyricRail by remember { mutableStateOf<Rect?>(null) }
        val useFullStage = fold?.separating != true && fold?.posture != Posture.Tabletop &&
            lyricAppearance.animation != LyricAnimation.CLASSIC &&
            (renderedLines.isNotEmpty() || (lyricMode.drawsWithoutLyrics && renderedNote.isBlank())) &&
            (lyricRail?.height ?: 0f) >= with(density) { lyricMode.minTextHeight.toPx() }
        val stageOwnBackground = useFullStage && lyricAppearance.coverBackground &&
            (lyricMode.paintsLatent || !lyricMode.hostBackground)
        val favoriteSong = player.queueOriginTrack ?: song
        val favorite = user.isFavorite(favoriteSong)
        CompositionLocalProvider(LocalLyricInk provides lyricInk,
            LocalBrushControlColors provides brushColorsFor(lyricSurface),
            androidx.compose.material3.LocalContentColor provides lyricInk) {
            BoxWithConstraints(Modifier.fillMaxSize().background(lyricSurface).pointerInput(song.libraryKey, landscapePlayer) {
                // Initial pass observes touches without consuming seek/scroll/click gestures.
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val down = event.changes.any { it.pressed }
                        // Hidden landscape chrome has its own full-screen wake target. The
                        // wake tap must not also seek a lyric or press a transport button.
                        if (!landscapePlayer || chromeVisible) {
                            if (down || touching) {
                                chromeVisible = true
                                touchEpoch++
                            }
                            touching = down
                        }
                    }
                }
            }) {
                val width = maxWidth
                val height = maxHeight
                val wide = width >= 600.dp || (width > height && width >= 440.dp)
                val split = fold?.separating == true
                if (settings.primaryBackgroundId.isNotBlank() && !stageOwnBackground)
                    PrimaryPageBackground(settings, Modifier.matchParentSize())
                else if (lyricAppearance.coverBackground && !stageOwnBackground)
                    ImmersiveBackdrop(palette, player.playing && MusicRuntime.isForeground && settings.immersiveMotion, motion)
                if (useFullStage) {
                    val position = rememberLyricPosition(player, renderedLines, stageFrames = true)
                    key(song.platform, song.id, lyricMode.id) {
                        UpstreamLyricStage(player, song, renderedLines, position, settings.lyricTranslation,
                            settings.lyricRomanization, lyricAppearance, bitmap, Color(palette.middle),
                            motion, player::seekTo, Modifier.matchParentSize(), safeBoundsInRoot = lyricRail)
                    }
                }
                // A stage that paints its own scene cannot determine the contrast of
                // moving pixels behind the chrome. Protect only the chrome bands.
                val chrome = if (stageOwnBackground) Modifier.background(lyricSurface) else Modifier
                val header: @Composable () -> Unit = {
                    if (chromeVisible || retainMetadata) Column(Modifier.fillMaxWidth().then(chrome)) {
                        if (chromeVisible && landscapePlayer) {
                            ImmersiveActionStrip(slots = if (settings.conceptPlayer) 3 else 2) {
                                ImmersiveAction("chevron.down", "收起播放器", lyricInk, 24.dp,
                                    Modifier.weight(1f), onClick = onDismiss)
                                if (settings.conceptPlayer) ImmersiveAction("music.note", "返回沉浸式封面", lyricInk, 23.dp,
                                    Modifier.weight(1f), onClick = returnToCover)
                                PlayerDownloadAction(favoriteSong, user, tint = lyricInk, modifier = Modifier.weight(1f))
                            }
                        } else if (chromeVisible) ImmersiveActionStrip(slots = 3 + (if (pureLyrics) 0 else 1) + (if (tabletop && !pureLyrics) 1 else 0)) {
                            ImmersiveAction("chevron.down", "收起播放器", lyricInk, 22.dp,
                                Modifier.weight(1f), onClick = onDismiss)
                            ImmersiveAction("music.note", "返回沉浸式封面", lyricInk, 23.dp,
                                Modifier.weight(1f), onClick = returnToCover)
                            ImmersiveAction(if (pureLyrics) "arrow.down.right.and.arrow.up.left" else "arrow.up.left.and.arrow.down.right",
                                if (pureLyrics) "恢复播放控件" else "纯净歌词", lyricInk, 23.dp,
                                Modifier.weight(1f), onClick = { portraitPure = !portraitPure })
                            if (tabletop && !pureLyrics) ImmersiveAction(if (tabletopClock) "text.alignleft" else "clock",
                                if (tabletopClock) "显示歌词" else "折叠屏时钟", lyricInk, 23.dp,
                                Modifier.weight(1f), onClick = {
                                    DebugFold.tabletopStyle = if (tabletopClock) "歌词" else "时钟"
                                })
                            if (!pureLyrics) PlayerDownloadAction(favoriteSong, user, tint = lyricInk, modifier = Modifier.weight(1f))
                        }
                        if (!pureLyrics) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(if (landscapePlayer) 64.dp else 48.dp).onGloballyPositioned { onArtworkBoundsChanged(it.boundsInRoot()) }
                                .graphicsLayer { alpha = if (artworkTransitionActive) 0f else 1f }) {
                                if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                else AppIcon("music.note", null, tint = lyricInk, size = 34.dp)
                            }
                            Column(Modifier.weight(1f).then(if (chromeVisible) Modifier.clickable { onArtistClick(song) } else Modifier)) {
                                Text(song.title, style = AppTypography.headline, color = lyricInk,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.artist, style = AppTypography.caption1, color = lyricSecondary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (song.albumName.isNotBlank()) Text(song.albumName,
                                    style = AppTypography.caption1, color = lyricSecondary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                val shortcutActions: @Composable RowScope.() -> Unit = {
                            ImmersiveAction(if (favorite) "heart.fill" else "heart", if (favorite) "取消收藏" else "收藏",
                                if (favorite) Color(0xffe84c68) else lyricSecondary, 24.dp, Modifier.weight(1f),
                                onClick = { user.addFavorite(favoriteSong) })
                            ImmersiveAction("speedometer", "倍速播放 ${player.playbackSpeed}x", lyricSecondary, 23.dp,
                                Modifier.weight(1f), onClick = { speedDialog = true })
                            ImmersiveAction("timer", if (player.sleepDeadline > 0L) "睡眠定时已开启" else "睡眠定时",
                                if (player.sleepDeadline > 0L) (if (lyricInk.luminance() < .45f) Color(0xff805609) else Color(0xffe9c77d)) else lyricSecondary,
                                23.dp, Modifier.weight(1f), onClick = { sleepDialog = true })
                            ImmersiveAction("waveform", "音效设置", lyricSecondary, 23.dp,
                                Modifier.weight(1f), onClick = { effectsDialog = true })
                            ImmersiveAction("desktopcomputer", "桌面歌词", lyricSecondary, 23.dp, Modifier.weight(1f),
                                onClick = { desktopDialog = true })
                            ImmersiveAction("gearshape", if(song.platform==Platform.BILIBILI) "字幕语言" else "歌词设置", lyricSecondary, 23.dp, Modifier.weight(1f),
                                onClick = { if(song.platform==Platform.BILIBILI) biliSubtitleDialog=true else lyricSettingsDialog = true })
                }
                val controls: @Composable () -> Unit = {
                    if (chromeVisible && !pureLyrics) Column(Modifier.fillMaxWidth().then(chrome)) {
                        ImmersiveActionStrip(slots = 6, content = shortcutActions)
                        ImmersiveSeekControls(player, palette, settings, { sourceInspector = true }, compact = wide || height < 640.dp,
                            foreground = lyricInk)
                        ImmersiveTransport(player, lyricSecondary, lyricInk, compact = wide || height < 640.dp,
                            onQueue = { queueDialog = true })
                    }
                }
                // A compact, full-width landscape header. All actions keep 48dp hit targets;
                // narrower landscape windows can scroll only the shortcut strip, not the lyrics.
                val landscapeHeader: @Composable () -> Unit = {
                    if (chromeVisible || retainMetadata) Row(Modifier.fillMaxWidth().then(chrome),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (chromeVisible) ImmersiveAction("chevron.down", "收起播放器", lyricInk, 24.dp, onClick = onDismiss)
                        Box(Modifier.size(40.dp).onGloballyPositioned { onArtworkBoundsChanged(it.boundsInRoot()) }
                            .graphicsLayer { alpha = if (artworkTransitionActive) 0f else 1f }) {
                            if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            else AppIcon("music.note", null, tint = lyricInk, size = 26.dp)
                        }
                        Column(Modifier.weight(1f).then(if (chromeVisible) Modifier.clickable { onArtistClick(song) } else Modifier)) {
                            Text(song.title, style = AppTypography.headline, color = lyricInk,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, style = AppTypography.caption1, color = lyricSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (song.albumName.isNotBlank()) Text(song.albumName, style = AppTypography.caption1,
                                color = lyricSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // The shortcut rail occupies only the top edge and scrolls on compact windows.
                        if (chromeVisible) Box(Modifier.width(minOf(336.dp, (width - 260.dp).coerceAtLeast(96.dp)))) {
                            ImmersiveActionStrip(slots = 7) {
                                PlayerDownloadAction(favoriteSong, user, tint = lyricInk, modifier = Modifier.weight(1f))
                                shortcutActions(this)
                            }
                        }
                    }
                }
                val landscapeBottom: @Composable () -> Unit = {
                    if (chromeVisible) Row(Modifier.fillMaxWidth().then(chrome),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            ImmersiveSeekControls(player, palette, settings, { sourceInspector = true }, compact = true,
                                foreground = lyricInk)
                        }
                        Box(Modifier.weight(1f)) {
                            ImmersiveTransport(player, lyricSecondary, lyricInk, compact = true, onQueue = { queueDialog = true })
                        }
                    }
                }
                val lyricPanel: @Composable (Modifier) -> Unit = { modifier ->
                    Box(modifier.onGloballyPositioned {
                        val measured = it.boundsInRoot()
                        if (lyricRail != measured) lyricRail = measured
                    }) {
                        if (tabletopClock) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { TabletopClock(lyricInk) }
                        } else if (!useFullStage) PlayerFullLyrics(player, renderedLines, settings.lyricTranslation,
                            settings.lyricRomanization, renderedNote, { lyricRetry++ }, player::seekTo,
                            lyricAppearance, song, bitmap, Color(palette.middle))
                    }
                }
                val controlsPanel: @Composable () -> Unit = {
                    Column(Modifier.fillMaxSize().then(chrome).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()).padding(horizontal = 10.dp),
                        verticalArrangement = Arrangement.Center) {
                        header()
                        controls()
                    }
                }
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    when {
                        !chromeVisible && !retainMetadata && !split && !tabletop -> lyricPanel(Modifier.fillMaxSize().padding(horizontal = 12.dp))
                        !chromeVisible && retainMetadata && !split && !tabletop ->
                            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                                if (landscapePlayer) landscapeHeader() else header()
                                lyricPanel(Modifier.weight(1f).fillMaxWidth())
                            }
                        (split && fold?.vertical == false) || fold?.posture == Posture.Tabletop ->
                            FoldColumn(Modifier.fillMaxSize(), top = { lyricPanel(Modifier.fillMaxSize()) }, bottom = controlsPanel)
                        landscapePlayer && !split -> Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                            landscapeHeader()
                            lyricPanel(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp))
                            landscapeBottom()
                        }
                        split || (wide && !pureLyrics) ->
                            FoldRow(startWidth = width * .45f, modifier = Modifier.fillMaxSize(), minPane = 96.dp,
                                start = controlsPanel, end = { lyricPanel(Modifier.fillMaxSize().padding(horizontal = 8.dp)) })
                        height < 420.dp && !pureLyrics ->
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()).padding(horizontal = 8.dp)) {
                                header()
                                lyricPanel(Modifier.fillMaxWidth().height(180.dp))
                                controls()
                            }
                        else -> Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                            header()
                            lyricPanel(Modifier.weight(1f).fillMaxWidth())
                            controls()
                        }
                    }
                }
                if (stageOwnBackground) {
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(lyricSurface))
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsBottomHeight(WindowInsets.navigationBars).background(lyricSurface))
                }
                if (landscapePlayer && !chromeVisible && !modal) {
                    Box(Modifier.matchParentSize().clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onClickLabel = androidx.compose.ui.res.stringResource(R.string.player_controls_reveal), onClick = {
                            touching = false
                            chromeVisible = true
                            touchEpoch++
                        }))
                }
            }
        }
    }
    } // Predictive gesture visual transform
    if (queueDialog) ImmersiveQueueDialog(onClose = { queueDialog = false }, palette = palette,
        content = { QueuePane(player, emptyBackdrop()) })
    if (sourceInspector) SourceInspectorDialog(song, user) { sourceInspector = false }
    else if (desktopDialog) DesktopLyricsSettingsDialog(user) { desktopDialog = false }
    else if (biliSubtitleDialog) BilibiliSubtitleDialog(song, { lyricRetry++ }) { biliSubtitleDialog=false }
    else if (lyricSettingsDialog) PlayerLyricsSettingsDialog(user, song, player.queueOriginTrack) { lyricSettingsDialog = false }
    else if (sleepDialog) SleepTimerDialog(player) { sleepDialog = false }
    else if (speedDialog) PlaybackSpeedDialog(player) { speedDialog = false }
    else if (effectsDialog) VendorEffectsDialog { effectsDialog = false }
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
        val miniEndpoint = if (expanded) start else destination
        if (maxOf(fullEndpoint.width, fullEndpoint.height) > maxOf(miniEndpoint.width, miniEndpoint.height) * 1.6f) {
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
internal fun ImmersiveLyricPreview(player: AudioPlayer, lines: List<LyricLine>, note: String,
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
        Box(Modifier.fillMaxSize().padding(12.dp).clickable { retry() }, contentAlignment = Alignment.Center) {
            Text(message.ifBlank { "暂无可用歌词" }, color = playerTextColor(.82f),
                style = AppTypography.subheadline, textAlign = TextAlign.Center)
        }
        return
    }
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var browsing by remember(lyricItems) { mutableStateOf(false) }
    var touchScroll by remember(lyricItems) { mutableStateOf(false) }
    var railTouched by remember(lyricItems) { mutableStateOf(false) }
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
    LaunchedEffect(readingTarget, browsing, dragged, railTouched, lyricItems) {
        if (!browsing && !dragged && !railTouched) {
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
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().pointerInput(lyricItems, browseEnabled) {
            if (!browseEnabled) return@pointerInput
            try {
                awaitPointerEventScope {
                    while (true) {
                        railTouched = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                    }
                }
            } finally {
                railTouched = false
            }
        },
            userScrollEnabled = browseEnabled, contentPadding = PaddingValues(vertical = centerInset), flingBehavior = appScrollFlingBehavior()) {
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
                size = GlasmioButtonSize.Small) { Text(androidx.compose.ui.res.stringResource(R.string.localized_fdbca70be239)) }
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
            Text(androidx.compose.ui.res.stringResource(R.string.ui_continue_playing), style = AppTypography.headline, color = playerTextColor(), modifier = Modifier.weight(1f))
            Text("${queue.size} 首", style = AppTypography.caption1, color = playerTextColor(.65f))
        }
        if (queue.isEmpty()) Text(androidx.compose.ui.res.stringResource(R.string.localized_c27806e1c202), style = AppTypography.subheadline, color = playerTextColor(.65f))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp), flingBehavior = appScrollFlingBehavior()) {
            items(queue.distinctBy { it.libraryKey }, key = { it.libraryKey }) { song ->
                val rowState = rememberSongRowState(song, player)
                Row(Modifier.fillMaxWidth().background(if (rowState.current) LocalGlassColors.current.accent.copy(alpha = .18f) else Color.Transparent, RoundedCornerShape(12.dp)).clickable { player.requestTrack(song) }.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Artwork(song.cover, song.platform, song.title, Modifier.size(46.dp), track = song)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = AppTypography.subheadline, color = playerTextColor(),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, style = AppTypography.caption1, color = playerTextColor(.58f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        SongRowStatus(rowState)
                    }
                    Text(timeString(song.duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
                        style = AppTypography.caption2, color = playerTextColor(.6f))
                    Spacer(Modifier.width(5.dp))
                    ImmersiveAction("xmark", "从播放列表移除 ${song.title}", playerTextColor(), 18.dp,
                        onClick = { player.removeQueueItem(song) })
                }
            }
        }
    }
}

@Composable
private fun SleepTimerDialog(player: AudioPlayer, onClose: () -> Unit) {
    var minutesText by remember { mutableStateOf("30") }
    val minutes = minutesText.toIntOrNull()?.takeIf { it in 1..1440 }
    var extend by remember { mutableStateOf(player.sleepExtendToEnd) }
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
            if (player.sleepWaitingForEnd) "正在等待当前歌曲播完" else "剩余 ${remaining / 60} 分 ${remaining % 60} 秒。"
        else "设置播放时长，时间结束后自动停止播放。") {
        AppTextField(minutesText, { minutesText = it.filter(Char::isDigit).take(4) },
            Modifier.fillMaxWidth(), placeholder = "自定义时间（1–1440 分钟）")
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_2c05fd6aeef0)) }, checked = extend,
            onCheckedChange = { extend = it })
        listOf(listOf(15, 30, 45), listOf(60, 90)).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { value ->
                    AppButton(onClick = { minutesText = value.toString() }, modifier = Modifier.weight(1f)) {
                        Text(if (minutes == value) "$value 分 ✓" else "$value 分")
                    }
                }
            }
        }
        AppButton(onClick = { minutes?.let { player.scheduleSleepTimer(it, extend); onClose() } }, enabled = minutes != null,
            modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_1d36692bafdb)) }
        if (player.sleepDeadline > 0L) AppButton(
            onClick = { player.cancelSleepTimer(); onClose() },
            modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_3354fbdfa79a)) }
    }
}
