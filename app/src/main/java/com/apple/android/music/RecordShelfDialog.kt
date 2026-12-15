package com.apple.android.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

private enum class ShelfPreviewMode(val label: String) {
    ONCE("单次试听"), LOOP("循环试听"), NEXT("自动下一首"), RANDOM("自动随机切换")
}

/** CurrentMusicX RecordShelfPreview inspired: one preview engine, one selection,
 * explicit commit to the service, and no main queue changes during preview. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun RecordShelfDialog(songs: List<MusicTrack>, user: UserData, player: AudioPlayer,
    onDismiss: () -> Unit, onPlay: (MusicTrack, List<MusicTrack>, Boolean) -> Unit) {
    val context = LocalContext.current.applicationContext
    val colors = LocalGlassColors.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val filtered = remember(songs, query) {
        songs.filter { query.isBlank() || it.title.contains(query.trim(), true) ||
            it.artist.contains(query.trim(), true) || it.albumName.contains(query.trim(), true) }
            .distinctBy { it.libraryKey }
    }
    val latest by rememberUpdatedState(filtered)
    val pager = rememberPagerState(pageCount = { latest.size })
    val selected = filtered.getOrNull(pager.settledPage)
    var mode by remember { mutableStateOf(ShelfPreviewMode.ONCE) }
    var full by remember { mutableStateOf(false) }
    var audition by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var activeEngine by remember { mutableStateOf<ExoPlayer?>(null) }
    val discRotation = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(audition, activeEngine, selected?.libraryKey) {
        if (audition && activeEngine != null) {
            while (isActive) {
                discRotation.snapTo(0f)
                discRotation.animateTo(360f, androidx.compose.animation.core.tween(6500, easing = androidx.compose.animation.core.LinearEasing))
                delay(16)
            }
        } else discRotation.snapTo(0f)
    }
    var pausedMainKey by remember { mutableStateOf<String?>(null) }
    var committed by remember { mutableStateOf(false) }
    fun releasePreview() {
        val engine = activeEngine
        activeEngine = null
        engine?.release()
    }
    fun close() {
        audition = false
        releasePreview()
        onDismiss()
    }
    DisposableEffect(Unit) {
        onDispose {
            releasePreview()
            if (MusicRuntime.isForeground && !committed && pausedMainKey != null &&
                player.queueOriginTrack?.libraryKey == pausedMainKey && !player.playing)
                player.playCurrent()
        }
    }
    LaunchedEffect(query) {
        audition = false
        if (filtered.isNotEmpty()) pager.scrollToPage(0)
    }
    LaunchedEffect(audition, selected?.libraryKey, full, mode, MusicRuntime.isForeground) {
        if (!MusicRuntime.isForeground) { audition = false; releasePreview(); return@LaunchedEffect }
        if (!audition || selected == null) return@LaunchedEffect
        var preview: ExoPlayer? = null
        try {
            status = "正在获取授权音源…"
            val candidate = withTimeoutOrNull(25_000L) {
                val local = PlaybackSources.local(context, selected).firstOrNull()?.track
                local ?: PlaybackSources.online(context, selected,
                    listOf(PlaybackNetwork.expected(context, user.settings), "320k", "128k").filterNot { it == "highest" }.distinct(),
                    emptySet())
                ?: if (!full && user.settings.allowPreviewPlayback) PlaybackSources.preview(selected) else null
            }
            if (candidate == null || (full && PlaybackSources.isPreview(candidate))) {
                status = "没有可用的授权音源"
                audition = false
                return@LaunchedEffect
            }
            if (player.playing) {
                pausedMainKey = player.queueOriginTrack?.libraryKey
                player.pause()
            }
            val cacheOnly = runCatching { org.json.JSONObject(candidate.extra).optBoolean("nlmusicCachedOnly") }.getOrDefault(false)
            val data = DefaultDataSource.Factory(context, SourceTransport.mediaFactory(10_000, 15_000, candidate.platform))
            val source: androidx.media3.datasource.DataSource.Factory = if (cacheOnly) CacheDataSource.Factory().setCache(MusicResourceCache.audioCache(context)) else data
            val engine = ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(source))
                .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                .setHandleAudioBecomingNoisy(true).build()
            preview = engine
            activeEngine = engine
            engine.repeatMode = if (mode == ShelfPreviewMode.LOOP) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            val item = MediaItem.Builder().setUri(candidate.playableUri)
            if (!full) item.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setEndPositionMs(30_000L).build())
            engine.setMediaItem(item.build())
            engine.prepare()
            engine.play()
            status = if (full) "整首试听" else "试听前 30 秒"
            val prepared = withTimeoutOrNull(20_000L) {
                while (isActive && engine.playbackState != Player.STATE_READY &&
                    engine.playbackState != Player.STATE_ENDED && engine.playerError == null) delay(100L)
                engine.playerError == null
            } == true
            if (!prepared) {
                status = "试听连接失败或超时"
                audition = false
                return@LaunchedEffect
            }
            while (isActive) {
                if (engine.playerError != null) { status = "试听失败"; audition = false; break }
                if (engine.playbackState == Player.STATE_ENDED) {
                    if (latest.size > 1 && mode in setOf(ShelfPreviewMode.NEXT, ShelfPreviewMode.RANDOM)) {
                        val current = pager.currentPage
                        val next = if (mode == ShelfPreviewMode.RANDOM)
                            (current + kotlin.random.Random.nextInt(1, latest.size)) % latest.size
                        else (current + 1) % latest.size
                        pager.animateScrollToPage(next)
                    } else {
                        status = "试听结束"
                        audition = false
                    }
                    break
                }
                delay(150L)
            }
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { status = "试听失败，请重试"; audition = false }
        finally {
            if (activeEngine === preview) releasePreview()
        }
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(colors.groupedBackground).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(onClick = { searching = !searching }, size = 44.dp) {
                        AppIcon("magnifyingglass", "在唱片架搜索")
                    }
                    Text("CD 唱片架", Modifier.weight(1f).padding(horizontal = 8.dp), style = AppTypography.title2)
                    AppIconButton(onClick = ::close, size = 44.dp) { AppIcon("xmark", "关闭唱片架") }
                }
                if (searching) AppTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "搜索歌曲、作者或专辑")
                if (filtered.isEmpty()) InfoNote("没有符合条件的唱片")
                else {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val side = minOf(235.dp, maxWidth * .62f)
                        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().height(side + 32.dp),
                            pageSize = PageSize.Fixed(side), pageSpacing = -side * .12f,
                            contentPadding = PaddingValues(horizontal = ((maxWidth - side) / 2).coerceAtLeast(0.dp)),
                            beyondViewportPageCount = 2, key = { latest.getOrNull(it)?.libraryKey ?: "shelf:$it" }) { index ->
                            val track = latest.getOrNull(index) ?: return@HorizontalPager
                            Box(Modifier.size(side).graphicsLayer {
                                val offset = (index - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(-3f, 3f)
                                rotationY = (-offset * 34f).coerceIn(-62f, 62f)
                                cameraDistance = 15f * density
                                val factor = (1f - abs(offset) * .12f).coerceAtLeast(.65f)
                                scaleX = factor; scaleY = factor
                                alpha = (1f - abs(offset) * .18f).coerceAtLeast(.48f)
                            }.clickable { scope.launch { pager.animateScrollToPage(index) } },
                                contentAlignment = Alignment.Center) {
                                Canvas(Modifier.fillMaxSize(.94f).graphicsLayer { rotationZ = if (index == pager.settledPage && audition) discRotation.value else 0f }) {
                                    val r = size.minDimension / 2
                                    drawCircle(Brush.sweepGradient(listOf(Color(0xFFB1B7C1), Color(0xFF515B6D),
                                        Color(0xFFE8ECF1), Color(0xFF8994A3), Color(0xFFB1B7C1))), r)
                                    repeat(17) { step ->
                                        drawCircle(Color.White.copy(alpha = if (step % 2 == 0) .16f else .07f),
                                            radius = r * (.40f + step * .031f),
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f))
                                    }
                                }
                                Artwork(track.cover, track.platform, track.title, Modifier.fillMaxSize(.58f).clip(CircleShape), track = track)
                                Box(Modifier.size(13.dp).clip(CircleShape).background(colors.groupedBackground))
                            }
                        }
                    }
                    selected?.let { song ->
                        Text(song.title, style = AppTypography.title2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(song.artist + if (song.albumName.isNotBlank()) " · ${song.albumName}" else "",
                            color = colors.secondaryContent, style = AppTypography.subheadline, maxLines = 2)
                        Text("${pager.currentPage + 1} / ${filtered.size}", style = AppTypography.caption1, color = colors.secondaryContent)
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIconButton(onClick = { user.addFavorite(song) }, size = 44.dp) {
                                AppIcon(if (user.isFavorite(song)) "heart.fill" else "heart", "收藏歌曲",
                                    tint = if (user.isFavorite(song)) Color(0xFFEA394B) else colors.content)
                            }
                            AppButton(onClick = {
                                if (audition) { audition = false; releasePreview(); status = "试听已停止" }
                                else audition = true
                            }) { Text(if (audition) "停止试听" else "开始试听") }
                            AppIconButton(onClick = {
                                committed = true; audition = false; releasePreview()
                                filtered.randomOrNull()?.let { onPlay(it, filtered, true) }
                            }, size = 44.dp) { AppIcon("shuffle", "随机播放歌单") }
                        }
                        AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                            committed = true; audition = false; releasePreview(); onPlay(song, filtered, false)
                        }) { Text("播放所选歌曲") }
                    }
                }
                AppPreferenceGroupTitle("试听设置")
                AppGroupedList {
                    AppSwitchPreference(title = { Text("整首试听") }, checked = full,
                        onCheckedChange = { full = it }, showTopSeparator = false)
                    GlasmioCascadeChoiceRow("试听方式", mode.label, ShelfPreviewMode.entries.map { it.label }) { label ->
                        mode = ShelfPreviewMode.entries.first { it.label == label }
                    }
                }
                if (status.isNotBlank()) InfoNote(status)
                InfoNote("试听使用独立播放器，不修改原播放队列。仅使用已有授权音源；切换到正式播放才更新队列。")
            }
        }
    }
}
