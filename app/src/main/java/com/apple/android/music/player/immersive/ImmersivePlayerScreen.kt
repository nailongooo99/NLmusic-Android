package com.apple.android.music

import com.apple.android.music.appScrollFlingBehavior
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One cover layout for phone, compact window, tablet, landscape and separating hinges.
 *  The same mask and palette are used in every branch. Embedded feeds retain their own swipe owner.
 */
@Composable
internal fun ImmersiveCoverLayout(
    bitmap: Bitmap?, palette: ImmersiveArtworkPolicy.Palette, running: Boolean, motion: Boolean,
    hidden: Boolean, onArtworkBoundsChanged: (Rect?) -> Unit,
    identity: String, onDismiss: (() -> Unit)? = null, onLyrics: (() -> Unit)? = null,
    embedded: Boolean = false, modifier: Modifier = Modifier,
    concept: Boolean = false, conceptTrack: MusicTrack? = null,
    header: @Composable (Color) -> Unit, content: @Composable (Boolean) -> Unit,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    val openLyrics by rememberUpdatedState(onLyrics)
    val topInk = if (palette.lightTop) Color(0xff18212b) else Color.White
    val dragOffset = remember(identity) { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    var rebound by remember { mutableStateOf<Job?>(null) }
    val reboundNow by rememberUpdatedState {
        rebound?.cancel()
        if (motion) rebound = scope.launch {
            Animatable(dragOffset.floatValue).animateTo(0f, tween(220)) { dragOffset.floatValue = value }
        } else dragOffset.floatValue = 0f
    }
    val fold = LocalNLFold.current
    val anchor = rememberFoldAnchor()
    val hinge = rememberFoldSplit(anchor, 96.dp)
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize().foldAnchor(anchor).graphicsLayer { translationY = dragOffset.floatValue }) {
        val width = maxWidth
        val height = maxHeight
        val split = if (embedded) hinge != null else fold?.separating == true
        val layout = ImmersiveInteractionPolicy.layout(width.value, height.value, density.fontScale,
            embedded, split, fold?.vertical != false)
        val compact = height < (if (embedded) 360.dp else 640.dp) || density.fontScale > 1.25f
        val inset = when {
            width < 300.dp -> 4.dp
            width < 360.dp -> 12.dp
            else -> 28.dp
        }
        ImmersiveBackdrop(palette, running, motion)
        val artPanel: @Composable (Dp, Dp, Boolean) -> Unit = { artHeight, fadeEnd, gestures ->
            Box(Modifier.fillMaxWidth().height(artHeight)) {
                    ImmersiveArtwork(bitmap, artHeight, fadeEnd, hidden, onArtworkBoundsChanged, motion = motion, conceptMotion = concept && running)
                    if (concept && conceptTrack != null) {
                        ConceptMotionCover(conceptTrack, palette, enabled = motion && !hidden && MusicRuntime.isForeground,
                            running = running, fadeFraction = fadeEnd.value / artHeight.value.coerceAtLeast(1f),
                            modifier = Modifier.matchParentSize())
                    }
                    Box(Modifier.fillMaxWidth().height(minOf(120.dp, artHeight)).background(Brush.verticalGradient(listOf(
                        (if (palette.lightTop) Color.White else Color.Black).copy(alpha = .25f), Color.Transparent))))
                if (gestures && !embedded) Box(Modifier.fillMaxWidth().height(fadeEnd.coerceAtMost(artHeight))
                    .pointerInput(identity) {
                        var dx = 0f
                        var dy = 0f
                        var direction = 0
                        detectDragGestures(onDragStart = { rebound?.cancel(); dx = 0f; dy = 0f; direction = 0 },
                            onDragCancel = { reboundNow() }, onDragEnd = {
                                if (direction == 2 && dy > minOf(128.dp.toPx(), size.height * .28f)) {
                                    dismiss?.invoke()
                                    reboundNow()
                                } else {
                                    reboundNow()
                                    if (direction == 1 && abs(dx) > 64.dp.toPx()) openLyrics?.invoke()
                                }
                            }) { change, drag ->
                            dx += drag.x; dy += drag.y
                            if (direction == 0 && maxOf(abs(dx), abs(dy)) > 12.dp.toPx())
                                direction = if (abs(dx) > abs(dy)) 1 else 2
                            if (direction == 2 && dismiss != null) dragOffset.floatValue = dy.coerceAtLeast(0f) * .85f
                            if (direction != 0) change.consume()
                        }
                    })
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .then(if (embedded) Modifier else Modifier.statusBarsPadding()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)))
                    .padding(horizontal = minOf(inset, 16.dp)),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    header(topInk)
                }
            }
        }
        val controlPanel: @Composable () -> Unit = {
            BoxWithConstraints(Modifier.fillMaxSize()
                .then(if (embedded) Modifier else Modifier.safeDrawingPadding())) {
                val small = maxHeight < 540.dp || density.fontScale > 1.25f
                val panelInset = if (maxWidth < 300.dp) 4.dp else if (maxWidth < 360.dp) 12.dp else 24.dp
                Column(Modifier.align(Alignment.Center).widthIn(max = 600.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()).padding(horizontal = panelInset, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    content(small)
                }
            }
        }
        val splitArtwork: @Composable () -> Unit = {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                artPanel(maxHeight, maxHeight, true)
            }
        }
        when {
            layout == ImmersiveInteractionPolicy.Layout.STACKED_ART -> FoldColumn(
                modifier = Modifier.fillMaxSize(), top = splitArtwork, bottom = controlPanel)
            layout == ImmersiveInteractionPolicy.Layout.SIDE_BY_SIDE -> FoldRow(startWidth = width * .46f, modifier = Modifier.fillMaxSize(),
                minPane = 96.dp, start = splitArtwork, end = controlPanel)
            layout == ImmersiveInteractionPolicy.Layout.SCROLLING_ART -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior())) {
                val h = minOf(width * 1.1f, height * .42f).coerceAtLeast(128.dp)
                artPanel(h, h, false)
                Column(Modifier.fillMaxWidth().then(if (embedded) Modifier else Modifier.navigationBarsPadding()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)))
                    .padding(horizontal = inset, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    content(true)
                }
            }
            else -> {
                val artHeight = if (concept) height else minOf(width * 1.55f, height * .78f)
                var boundary by remember(width, height) { mutableStateOf(height * .55f) }
                val fadeEnd = minOf(if (concept) boundary + height * .14f else boundary, artHeight).coerceAtLeast(1.dp)
                artPanel(artHeight, fadeEnd, true)
                Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 600.dp).fillMaxWidth()
                    .onGloballyPositioned {
                        val y = with(density) { it.positionInParent().y.toDp() }.coerceAtLeast(1.dp)
                        if (boundary != y) boundary = y
                    }.then(if (embedded) Modifier else Modifier.navigationBarsPadding()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)))
                    .padding(horizontal = inset),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    content(compact)
                }
            }
        }
    }
}

@Composable
internal fun ImmersivePlayerScreen(
    player: AudioPlayer, user: UserData, song: MusicTrack, previewBitmap: Bitmap?,
    palette: ImmersiveArtworkPolicy.Palette,
    artworkTransitionActive: Boolean, onArtworkBoundsChanged: (Rect?) -> Unit,
    onDismiss: () -> Unit, onArtist: () -> Unit, onLyrics: () -> Unit,
    onSleep: () -> Unit, onSource: () -> Unit, onDesktop: () -> Unit,
    onLyricSettings: () -> Unit, onPureLyrics: () -> Unit,
    parentModal: Boolean, queueContent: @Composable () -> Unit,
    lyrics: @Composable (Modifier) -> Unit,
) {
    val settings = user.settings
    var more by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(false) }
    var effects by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(false) }
    var titleInfo by remember(song.platform, song.id) { mutableStateOf(false) }
    val modal = more || speed || effects || queue || titleInfo || parentModal
    val motion = LocalPageMotionAllowed.current && android.animation.ValueAnimator.areAnimatorsEnabled() &&
        !MusicRuntime.startupCompatibilityFallback && !modal
    val secondaryText = remember(palette, settings.immersiveHighContrast) {
        Color.White.copy(alpha = ImmersiveArtworkPolicy.inkAlpha(palette, if (settings.immersiveHighContrast) .88f else .72f, 4.5))
    }
    val controlTint = remember(palette, settings.immersiveHighContrast) {
        Color.White.copy(alpha = ImmersiveArtworkPolicy.inkAlpha(palette, if (settings.immersiveHighContrast) .90f else .68f,
            if (settings.immersiveHighContrast) 4.5 else 3.0))
    }
    val widthPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
    val hd = rememberArtworkBitmap(song.cover, song, thumbnailPx = if (widthPx > 1200) 1600 else 1200)
    val favoriteSong = player.queueOriginTrack ?: song
    val favorite = user.isFavorite(favoriteSong)
    ImmersiveCoverLayout(hd ?: previewBitmap, palette,
        player.playing && MusicRuntime.isForeground && settings.immersiveMotion && !artworkTransitionActive,
        motion, artworkTransitionActive, onArtworkBoundsChanged,
        identity = "${song.platform.key}:${song.id}", onDismiss = onDismiss, onLyrics = onLyrics, concept = settings.conceptPlayer, conceptTrack = song,
        header = { topInk ->
            ImmersiveAction("chevron.down", "收起播放器", topInk, 24.dp, onClick = onDismiss)
            PlayerDownloadAction(favoriteSong, user, tint = topInk)
        }) { compact ->
        Column(Modifier.fillMaxWidth()) {
            Text(song.title.ifBlank { "未知歌曲" }, Modifier.fillMaxWidth().clickable { titleInfo = true },
                color = Color.White, fontSize = if (compact) 23.sp else 27.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist.ifBlank { "未知歌手" }, Modifier.fillMaxWidth().heightIn(min = 26.dp).clickable(onClick = onArtist),
                color = secondaryText, fontSize = if (compact) 16.sp else 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(4.dp))
        lyrics(Modifier.fillMaxWidth().height(if (settings.immersiveThreeLines) 78.dp else 54.dp))
        ImmersiveActionStrip {
            ImmersiveAction(if (favorite) "heart.fill" else "heart", if (favorite) "取消收藏" else "收藏",
                if (favorite) Color(0xffff6b83) else controlTint, 24.dp, Modifier.weight(1f),
                onClick = { user.addFavorite(favoriteSong) })
            ImmersiveAction("speedometer", "倍速播放 ${player.playbackSpeed}x", controlTint, 24.dp, Modifier.weight(1f),
                onClick = { speed = true })
            ImmersiveAction("timer", if (player.sleepDeadline > 0L) "睡眠定时已开启" else "睡眠定时",
                if (player.sleepDeadline > 0L) Color(0xffe9c77d) else controlTint, 24.dp, Modifier.weight(1f), onClick = onSleep)
            ImmersiveAction("waveform", "音效设置", controlTint, 24.dp, Modifier.weight(1f),
                onClick = { effects = true })
            ImmersiveAction("ellipsis", "更多操作", controlTint, 24.dp, Modifier.weight(1f), onClick = { more = true })
        }
        ImmersiveSeekControls(player, palette, settings, onSource, compact = compact)
        ImmersiveTransport(player, controlTint, Color.White, compact, onQueue = { queue = true })
        val current = player.track
        val attribution = if (current?.playableUri?.startsWith("content://") == true) "本地音乐" else (current?.platform ?: song.platform).title
        Text(if (player.buffering) "正在缓冲…" else player.message.ifBlank { attribution },
            color = secondaryText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(vertical = 3.dp))
    }
    if (queue) ImmersiveQueueDialog(onClose = { queue = false }, palette = palette, content = queueContent)
    if (speed) PlaybackSpeedDialog(player) { speed = false }
    if (effects) VendorEffectsDialog { effects = false }
    if (titleInfo) AppAlertDialog(onDismissRequest = { titleInfo = false }, title = song.title,
        message = listOf(song.artist, song.albumName, song.platform.title).filter { it.isNotBlank() }.joinToString(" · ")) {
        AppButton(onClick = { titleInfo = false }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_done)) }
    }
    if (more) AppAlertDialog(onDismissRequest = { more = false }, title = "更多播放选项") {
        // Source and lyric settings only. Speed and download live exclusively on the main surface.
        AppButton(onClick = { more = false; onDesktop() }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_desktop_lyrics)) }
        AppButton(onClick = { more = false; onLyricSettings() }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_13c2f86425fa)) }
    }
}

/** Equal-width actions in normal windows, horizontally scrollable in unusually narrow fold panes. */
@Composable
internal fun ImmersiveActionStrip(slots: Int = 5, content: @Composable RowScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minimum = 48.dp * slots
        if (maxWidth >= minimum) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = content)
        else {
            // A minimum layout width preserves five 48dp touch targets instead of overlapping them.
            Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).width(minimum),
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}

@Composable
internal fun ImmersiveTransport(player: AudioPlayer, secondary: Color, primary: Color,
                                compact: Boolean = false, onQueue: () -> Unit) {
    val context = LocalContext.current
    ImmersiveActionStrip {
        ImmersiveAction(player.mode.symbol, "${player.mode.label}，点击切换", secondary, 24.dp, Modifier.weight(1f),
            onClick = {
                val modes = PlaybackMode.entries
                val next = modes[(player.mode.ordinal + 1) % modes.size]
                player.setMode(next)
                Toast.makeText(context, next.label, Toast.LENGTH_SHORT).show()
            })
        ImmersiveAction("backward.fill", "上一曲", primary, 30.dp, Modifier.weight(1f), onClick = { player.skip(-1) })
        ImmersiveAction(if (player.playing) "pause.fill" else "play.fill", if (player.playing) "暂停" else "播放",
            primary, if (compact) 34.dp else 39.dp, Modifier.weight(1f), slot = if (compact) 52.dp else 64.dp, onClick = player::toggle)
        ImmersiveAction("forward.fill", "下一曲", primary, 30.dp, Modifier.weight(1f), onClick = { player.skip(1) })
        ImmersiveAction("music.note.list", "播放队列", secondary, 24.dp, Modifier.weight(1f), onClick = onQueue)
    }
}

/** Native COUI/Glasmio glyph selection; only a transparent hit target, no button container. */
@Composable
internal fun ImmersiveAction(symbol: String, label: String, tint: Color, iconSize: Dp, modifier: Modifier = Modifier,
                             slot: Dp = 48.dp, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .92f else 1f,
        tween(if (LocalPageMotionAllowed.current && android.animation.ValueAnimator.areAnimatorsEnabled()) 120 else 0), label = "player tap")
    val feedback = rememberTapFeedback()
    Box(modifier.height(slot).widthIn(min = 48.dp).clickable(interactionSource = source, indication = null,
        enabled = enabled, role = Role.Button, onClick = { feedback(); onClick() }), contentAlignment = Alignment.Center) {
        AppIcon(symbol, label, modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
            tint = if (enabled) tint else tint.copy(alpha = .38f), size = iconSize)
    }
}
