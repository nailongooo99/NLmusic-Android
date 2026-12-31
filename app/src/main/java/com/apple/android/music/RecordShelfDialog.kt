package com.apple.android.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

private enum class ShelfPreviewMode(val label: String) {
    ONCE("单次试听"), LOOP("循环试听"), NEXT("自动下一首"), RANDOM("自动随机切换")
}

/** CurrentMusicX native shelf geometry, material, ruler and extraction animation.
 * The dialog uses existing COUI/Glasmio controls and NLmusic's authorized source resolver. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun RecordShelfDialog(songs: List<MusicTrack>, user: UserData, player: AudioPlayer,
    onDismiss: () -> Unit, onPlay: (MusicTrack, List<MusicTrack>, Boolean) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val renderer = remember(context) { RecordShelfView(context) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var optionsOpen by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf(false) }
    var selection by remember { mutableIntStateOf(0) }
    var displayed by remember { mutableStateOf(songs) }
    var mode by rememberSaveable { mutableStateOf(ShelfPreviewMode.ONCE) }
    var full by rememberSaveable { mutableStateOf(false) }
    var previewSong by remember { mutableStateOf<MusicTrack?>(null) }
    var status by remember { mutableStateOf("") }
    var activeEngine by remember { mutableStateOf<ExoPlayer?>(null) }
    var pausedMainKey by remember { mutableStateOf<String?>(null) }
    var pausedGeneration by remember { mutableLongStateOf(-1L) }
    var resumeMain by remember { mutableStateOf(false) }
    var committed by remember { mutableStateOf(false) }
    val filtered = remember(songs, query) {
        songs.filter { query.isBlank() || listOf(it.title, it.artist, it.albumName).any { text ->
            text.contains(query.trim(), ignoreCase = true)
        } }.distinctBy { it.libraryKey }.map(user::withLibraryCover)
    }
    val selected = displayed.getOrNull(selection)
    val running = MusicRuntime.isForeground && !committed
    val canAudition = running && !searching && !optionsOpen
    val selectedBitmap = rememberArtworkBitmap(selected?.cover.orEmpty(), selected, thumbnailPx = 192)
    val palette = rememberImmersivePalette(selectedBitmap, selected?.libraryKey.orEmpty(), true)
    val frameRate = LocalAppFrameRate.current
    val pageMotion = LocalPageMotionAllowed.current
    val titleAlpha by animateFloatAsState(if (picking) .4f else 1f, tween(if (pageMotion) 200 else 0), label = "shelf title")

    fun releasePreview() {
        val engine = activeEngine
        activeEngine = null
        engine?.release()
    }
    fun close() {
        previewSong = null
        releasePreview()
        onDismiss()
    }
    val activate by rememberUpdatedState<(Int) -> Unit>({ index ->
        if (!committed && !replacing) renderer.displayedSongs.getOrNull(index)?.let { song ->
            committed = true
            resumeMain = false
            previewSong = null
            releasePreview()
            onPlay(song, renderer.displayedSongs, false)
        }
    })
    DisposableEffect(renderer) {
        renderer.onSelection = { selection = it }
        renderer.onSongsChanged = { displayed = it }
        renderer.onPickingChanged = { picking = it }
        renderer.onResultsChangingChanged = { replacing = it }
        renderer.onPreview = { index ->
            previewSong = index?.let { renderer.displayedSongs.getOrNull(it) }
            if (index == null) releasePreview()
        }
        renderer.onActivate = { activate(it) }
        onDispose {
            renderer.onPreview = {}
            renderer.onActivate = {}
            renderer.onSongsChanged = {}
            renderer.onSelection = {}
            renderer.onPickingChanged = {}
            renderer.onResultsChangingChanged = {}
            renderer.dispose()
            releasePreview()
            if (resumeMain && MusicRuntime.isForeground && !committed &&
                player.queueGeneration == pausedGeneration &&
                player.queueOriginTrack?.libraryKey == pausedMainKey && !player.playing)
                player.playCurrent()
        }
    }
    SideEffect {
        renderer.setRunning(running)
        renderer.setAuditionEnabled(canAudition)
        renderer.configure(filtered, searching = query.isNotBlank())
    }
    LaunchedEffect(MusicRuntime.isForeground) {
        if (!MusicRuntime.isForeground) {
            resumeMain = false
            previewSong = null
            releasePreview()
        }
    }
    // Do not override a main-player command that happened while auditioning.
    LaunchedEffect(player.playing, player.queueOriginTrack?.libraryKey) {
        if (activeEngine != null && (player.playing || player.queueGeneration != pausedGeneration)) {
            resumeMain = false
            previewSong = null
            releasePreview()
            status = "主播放器已接管播放"
        }
    }
    LaunchedEffect(previewSong?.libraryKey, full, mode, canAudition) {
        val song = previewSong ?: return@LaunchedEffect
        if (!canAudition) return@LaunchedEffect
        val initialQueue = player.queueGeneration
        val mainWasPlaying = player.playing
        var preview: ExoPlayer? = null
        try {
            status = "正在获取授权音源…"
            val (candidate, segments) = withTimeoutOrNull(25_000L) {
                coroutineScope {
                    val chorus = async {
                        if (full || song.platform != Platform.NETEASE || song.playableUri.startsWith("content://")) emptyList()
                        else withTimeoutOrNull(4_000L) {
                            try { CurrentMusicServices.chorus(app, song) }
                            catch (c: CancellationException) { throw c }
                            catch (_: Exception) { emptyList() }
                        }.orEmpty()
                    }
                    val local = PlaybackSources.local(app, song).firstOrNull()?.track
                    val source = local ?: PlaybackSources.online(app, song,
                        listOf(PlaybackNetwork.expected(app, user.settings), "320k", "128k")
                            .filterNot { it == "highest" }.distinct(), emptySet())
                        ?: if (!full && user.settings.allowPreviewPlayback) PlaybackSources.preview(song) else null
                    source to chorus.await()
                }
            } ?: (null to emptyList())
            if (candidate == null || (PlaybackSources.isPreview(candidate) && (full || !user.settings.allowPreviewPlayback))) {
                status = "没有可用的授权音源"
                return@LaunchedEffect
            }
            if (player.queueGeneration != initialQueue || (!mainWasPlaying && player.playing)) {
                resumeMain = false
                status = "主播放器已接管播放"
                return@LaunchedEffect
            }
            if (player.playing) {
                pausedMainKey = player.queueOriginTrack?.libraryKey
                pausedGeneration = player.queueGeneration
                resumeMain = pausedMainKey != null
                player.pause()
                withTimeoutOrNull(600L) { while (player.playing) delay(20L) }
                if (player.playing) { resumeMain = false; status = "主播放器尚未暂停"; return@LaunchedEffect }
            } else if (!resumeMain) pausedGeneration = player.queueGeneration
            val cacheOnly = runCatching { org.json.JSONObject(candidate.extra).optBoolean("nlmusicCachedOnly") }.getOrDefault(false)
            val data = DefaultDataSource.Factory(app, SourceTransport.mediaFactory(10_000, 15_000, candidate.platform))
            val source: androidx.media3.datasource.DataSource.Factory =
                if (cacheOnly) CacheDataSource.Factory().setCache(MusicResourceCache.audioCache(app)) else data
            val engine = ExoPlayer.Builder(app)
                .setMediaSourceFactory(DefaultMediaSourceFactory(source))
                .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                .setHandleAudioBecomingNoisy(true).build()
            preview = engine
            activeEngine = engine
            engine.addListener(object : Player.Listener {
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (!playWhenReady && reason in setOf(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
                            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)) {
                        resumeMain = false
                        previewSong = null
                    }
                }
            })
            engine.repeatMode = if (mode == ShelfPreviewMode.LOOP) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            val item = MediaItem.Builder().setUri(candidate.playableUri)
            val authorizedPreview = PlaybackSources.isPreview(candidate)
            val clip = RecordShelfPreviewPolicy.clip(segments.map { it.startMs to it.endMs }, song.duration)
            if (!full && !authorizedPreview) item.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.start).setEndPositionMs(clip.end).build())
            engine.setMediaItem(item.build())
            engine.prepare()
            engine.play()
            status = when {
                full -> "整首试听"
                authorizedPreview -> "平台授权试听片段"
                clip.chorus -> "高潮片段试听"
                else -> "歌曲片段试听"
            }
            val prepared = withTimeoutOrNull(20_000L) {
                while (isActive && engine.playbackState != Player.STATE_READY &&
                    engine.playbackState != Player.STATE_ENDED && engine.playerError == null) delay(100L)
                engine.playerError == null
            } == true
            if (!prepared) { status = "试听连接失败或超时"; return@LaunchedEffect }
            while (isActive && activeEngine === engine) {
                if (engine.playerError != null) { status = "试听失败"; break }
                if (player.playing || player.queueGeneration != pausedGeneration) {
                    resumeMain = false
                    status = "主播放器已接管播放"
                    break
                }
                if (engine.playbackState == Player.STATE_ENDED) {
                    if (mode in setOf(ShelfPreviewMode.NEXT, ShelfPreviewMode.RANDOM)) {
                        val list = renderer.displayedSongs
                        val current = list.indexOfFirst { it.libraryKey == song.libraryKey }
                        val next = RecordShelfPreviewPolicy.next(current, list.size, mode == ShelfPreviewMode.RANDOM)
                        if (next != null && !renderer.replacingResults) renderer.pick(next)
                        else status = "试听结束"
                    } else status = "试听结束"
                    break
                }
                delay(150L)
            }
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { status = "试听失败，请重试" }
        finally { if (activeEngine === preview) releasePreview() }
    }

    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false,
        dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        ApplyDialogRefreshRate()
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val insets = WindowInsets.safeDrawing
        val top = insets.getTop(density).toFloat()
        val bottom = insets.getBottom(density).toFloat()
        CompositionLocalProvider(LocalBrushControlColors provides brushColorsFor(Color(0xFF102132))) {
            BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF102132)).testTag("playlist_record_shelf")) {
                val width = maxWidth
                val safeWidth = (width - with(density) {
                    (insets.getLeft(density, direction) + insets.getRight(density, direction)).toDp()
                }).coerceAtLeast(1.dp)
                val footerWidth = safeWidth.coerceAtMost(420.dp)
                val footerSize = (footerWidth * .132f).coerceIn(48.dp, 56.dp)
                val footerMargin = 22.dp
                val footerInset = with(density) { (footerSize + footerMargin).toPx() } + bottom
                ImmersiveBackdrop(palette, running && player.playing, pageMotion && running)
                AndroidView(factory = { renderer }, update = {
                    it.topInset = top
                    it.bottomInset = footerInset
                    applyNativeFrameRate(it, frameRate)
                    it.invalidate()
                }, modifier = Modifier.fillMaxSize().testTag("record_shelf_canvas").semantics {
                    contentDescription = "CD 唱片架，滑动浏览歌曲，点击唱片抽出，再次点击播放，底部刻度可快速定位"
                    stateDescription = if (replacing) "正在切换唱片" else selected?.let {
                        "${selection + 1} / ${displayed.size}，${it.title}，${it.artist}"
                    } ?: "没有匹配的歌曲"
                    if (replacing) disabled()
                    onClick("播放当前歌曲") {
                        if (selected != null && !replacing) { activate(selection); true } else false
                    }
                    scrollBy { x, y -> renderer.travel((x - y * .55f) / 70f); true }
                    scrollToIndex { index ->
                        if (!replacing && index in displayed.indices) { renderer.select(index); true } else false
                    }
                    customActions = listOf(
                        CustomAccessibilityAction("上一张唱片") { renderer.travel(-1f); true },
                        CustomAccessibilityAction("下一张唱片") { renderer.travel(1f); true },
                        CustomAccessibilityAction("返回列表") { close(); true }
                    )
                })
                Row(Modifier.align(Alignment.TopCenter)
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(horizontal = width * .04f, vertical = 14.dp),
                    verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShelfCircle("搜索歌曲", "record_shelf_search", { searching = true }) {
                        AppIcon("magnifyingglass", null, tint = Color.White, size = 20.dp)
                    }
                    Column(Modifier.weight(1f).padding(top = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(selected?.title ?: "没有匹配的歌曲", fontSize = 24.sp, lineHeight = 28.sp,
                            fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            modifier = Modifier.graphicsLayer { alpha = titleAlpha }.blur(if (picking) 3.dp else 0.dp)
                                .testTag("record_shelf_title"))
                        Text(selected?.let { listOf(it.artist, it.albumName).filter(String::isNotBlank).joinToString(" · ") }.orEmpty(),
                            Modifier.padding(top = 7.dp).graphicsLayer { alpha = titleAlpha }.blur(if (picking) 3.dp else 0.dp),
                            fontSize = 14.sp, color = Color.White.copy(alpha = .6f), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        if (status.isNotBlank()) Text(status, color = Color.White.copy(alpha = .7f),
                            fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    ShelfCircle("返回歌曲列表", "record_shelf_close", ::close) {
                        ShelfGlyph("collection", Modifier.size(21.dp))
                    }
                }
                Row(Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(bottom = footerMargin).width(footerWidth).padding(horizontal = footerWidth * .05f),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    ShelfCircle(if (selected?.let(user::isFavorite) == true) "取消喜欢" else "喜欢当前歌曲",
                        "record_shelf_save", { selected?.let(user::addFavorite) },
                        enabled = selected != null && !replacing, size = footerSize) {
                        AppIcon(if (selected?.let(user::isFavorite) == true) "heart.fill" else "heart",
                            null, tint = Color(0xFFFF4D6D), size = 24.dp)
                    }
                    RecordShelfPickButton(Modifier.width(footerWidth * .432f).height(footerSize),
                        enabled = displayed.isNotEmpty() && !picking && !replacing, onClick = {
                            val index = RecordShelfPreviewPolicy.next(selection, displayed.size, true) ?: 0
                            renderer.pick(index)
                        }) {
                        ShelfGlyph("shuffle", Modifier.size(23.dp), Color(0xFF0E1420))
                        Text(androidx.compose.ui.res.stringResource(R.string.localized_84aefabdd66a), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0E1420), maxLines = 1)
                    }
                    ShelfCircle("唱片架选项", "record_shelf_options", { optionsOpen = true }, size = footerSize) {
                        ShelfGlyph("sliders", Modifier.size(24.dp))
                    }
                }
            }
        }
    }
    // Direct switches avoid the old cascade popup's competing Dialog/gesture owner.
    if (optionsOpen) AppAlertDialog(onDismissRequest = { optionsOpen = false }, title = "唱片架") {
        AppGroupedList {
            AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_c0ec13ea7fc9)) }, checked = full, onCheckedChange = { full = it },
                description = "关闭后试听高潮或歌曲片段", showTopSeparator = false,
                modifier = Modifier.testTag("record_shelf_preview_full"))
            AppSwitchPreference(title = { Text(if (full) "循环试听整首歌" else "循环试听片段") },
                checked = mode == ShelfPreviewMode.LOOP,
                onCheckedChange = { mode = if (it) ShelfPreviewMode.LOOP else ShelfPreviewMode.ONCE },
                modifier = Modifier.testTag("record_shelf_preview_loop"))
            AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_619d71252e69)) },
                checked = mode in setOf(ShelfPreviewMode.NEXT, ShelfPreviewMode.RANDOM),
                onCheckedChange = { mode = if (it) ShelfPreviewMode.NEXT else ShelfPreviewMode.ONCE },
                modifier = Modifier.testTag("record_shelf_preview_next"))
            AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_e75b24e2a67f)) }, checked = mode == ShelfPreviewMode.RANDOM,
                isEnabled = mode in setOf(ShelfPreviewMode.NEXT, ShelfPreviewMode.RANDOM),
                onCheckedChange = { mode = if (it) ShelfPreviewMode.RANDOM else ShelfPreviewMode.NEXT },
                modifier = Modifier.testTag("record_shelf_preview_random"))
            AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_6947f4dee265), detail = mode.label)
        }
        AppButton(onClick = { optionsOpen = false }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_done)) }
        AppButton(onClick = { optionsOpen = false; close() }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_959e0ed39476)) }
    }
    if (searching) AppAlertDialog(onDismissRequest = { searching = false }, title = "搜索唱片") {
        AppTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("record_shelf_query"), placeholder = "歌名、歌手或专辑")
        Text("${filtered.size} 首歌曲", style = AppTypography.caption1)
        AppButton(onClick = { searching = false }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_b4d9ce81fdf4)) }
        if (query.isNotBlank()) AppButton(onClick = { query = "" }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_b6f00afa6537)) }
    }
}

@Composable
private fun ShelfCircle(label: String, tag: String, onClick: () -> Unit, enabled: Boolean = true,
                        size: Dp = 48.dp, content: @Composable () -> Unit) {
    AppIconButton(onClick = onClick, enabled = enabled, size = size, sampleBackdrop = false,
        modifier = Modifier.testTag(tag).semantics { contentDescription = label }) { content() }
}

/** The four control silhouettes follow the reference, with native actions behind each one. */
@Composable private fun ShelfGlyph(kind: String, modifier: Modifier, color: Color = Color.White, filled: Boolean = false) {
    Canvas(modifier) {
        val u = size.width / 24f
        val stroke = 1.7f * u
        fun line(x: Float, y: Float, xx: Float, yy: Float) =
            drawLine(color, Offset(x * u, y * u), Offset(xx * u, yy * u), stroke, StrokeCap.Round)
        fun path(vararg p: Float, close: Boolean = false) {
            val shape = Path().apply {
                moveTo(p[0] * u, p[1] * u)
                for (i in 2 until p.size step 2) lineTo(p[i] * u, p[i + 1] * u)
                if (close) close()
            }
            drawPath(shape, color, style = Stroke(stroke, cap = StrokeCap.Round))
            if (filled && close) drawPath(shape, color.copy(alpha = .35f))
        }
        when (kind) {
            "bookmark" -> path(6f, 3f, 18f, 3f, 18f, 22f, 12f, 17f, 6f, 22f, close = true)
            "collection" -> {
                path(3f, 8f, 21f, 8f, 21f, 22f, 3f, 22f, close = true)
                line(5f, 5f, 19f, 5f); line(7f, 2f, 17f, 2f)
                line(7f, 8f, 7f, 22f); line(17f, 8f, 17f, 22f)
                for (y in listOf(12f, 17f)) { line(3f, y, 7f, y); line(17f, y, 21f, y) }
            }
            "sliders" -> for ((y, x) in listOf(5f to 15f, 12f to 8f, 19f to 16f)) {
                line(2f, y, x - 2.5f, y); line(x + 2.5f, y, 22f, y)
                drawCircle(color, 2.4f * u, Offset(x * u, y * u), style = Stroke(stroke))
            }
            "shuffle" -> {
                path(2f, 6f, 6f, 6f, 17f, 18f, 22f, 18f)
                path(2f, 18f, 6f, 18f, 17f, 6f, 22f, 6f)
                path(19f, 3f, 22f, 6f, 19f, 9f); path(19f, 15f, 22f, 18f, 19f, 21f)
            }
        }
    }
}
