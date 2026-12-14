package com.apple.android.music

import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import io.github.suqi8.coui.kmp.theme.COUITheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.github.mytv.music.ui.player.stage.paintsLatent
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import org.json.JSONObject

private enum class BrushSource(val key: String, val label: String) {
    DAILY("daily", "每日推荐"), SAVED("saved", "我的歌单"), PLATFORM("platform", "平台歌单"), QISHUI("qishui", "汽水推荐")
}

@Composable
internal fun BrushScreen(
    vault: MusicAccountVault,
    user: UserData,
    player: AudioPlayer,
    state: LazyListState,
    padding: PaddingValues,
    collapse: () -> Float,
    onSong: (MusicTrack) -> Unit,
    onOpenPlaylist: (MusicCollection) -> Unit,
    onOpenAccountSettings: () -> Unit,
    onOpenArtist: (MusicTrack) -> Unit,
    onOpenAlbum: (AlbumReference) -> Unit,
    pageActive: Boolean = true,
    onPagerMoving: (Boolean) -> Unit = {},
    qishuiModes: List<QishuiListeningMode> = QISHUI_BASE_MODES,
    qishuiModesNote: String = "",
) {
    var source by remember(user) { mutableStateOf(user.brushChoice("source", "daily")
        .takeIf { value -> BrushSource.entries.any { it.key == value } } ?: "daily") }
    var coverStyle by remember(user) { mutableStateOf(user.brushChoice("style", "blur")
        .takeIf { it in setOf("blur", "cover") } ?: "blur") }
    var platform by remember(user) { mutableStateOf(Platform.entries.firstOrNull {
        it.key == user.brushChoice("platform", Platform.NETEASE.key)
    } ?: Platform.NETEASE) }
    var chosen by remember(user) { mutableStateOf(user.brushCollection()) }
    var sort by remember(user, platform) { mutableStateOf(platform.availableSorts().firstOrNull {
        it.name == user.brushChoice("sort_${platform.key}", "")
    } ?: platform.availableSorts().firstOrNull() ?: SortType.HOT) }
    var brushAnimation by remember(user) { mutableStateOf(LyricAnimation.fromStored(
        user.brushChoice("animation", LyricAnimation.WAVE.name))) }
    var animationDialog by remember { mutableStateOf(false) }
    var qishuiMode by remember(user) { mutableStateOf(normalizeQishuiFeedMode(
        user.brushChoice("qishuiMode", "default"))) }
    fun chooseCollection(item: MusicCollection?) { chosen = item; user.saveBrushCollection(item) }
    var availableCollections by remember(platform, sort) { mutableStateOf(ResultPage<MusicCollection>(emptyList(), "", false)) }
    var collectionsLoading by remember { mutableStateOf(false) }
    var modeDialog by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val effectivePlatform = if (source == BrushSource.QISHUI.key) Platform.QISHUI
        else if (source in setOf(BrushSource.SAVED.key, BrushSource.PLATFORM.key)) chosen?.platform ?: platform else platform
    val cookie = when {
        effectivePlatform == Platform.QISHUI -> MusicAccountVault.qishuiSession()
        effectivePlatform == Platform.NETEASE -> vault.sessionCookie(MusicAccountProvider.NETEASE)
        effectivePlatform == Platform.QQ -> vault.accounts().firstOrNull {
            it.provider == MusicAccountProvider.QQ && it.enabled && it.neteaseProfile != null
        }?.let { vault.sessionCookie(MusicAccountProvider.QQ) }
        else -> null
    }
    val accountKey = cookie?.hashCode() ?: 0
    val foreground = MusicRuntime.isForeground
    val scope = rememberCoroutineScope()
    val feedback = rememberTapFeedback()
    val personalizedQishui = effectivePlatform == Platform.QISHUI &&
        source in setOf(BrushSource.DAILY.key, BrushSource.QISHUI.key) && !cookie.isNullOrBlank()
    val feedKey = "${source}:${platform.key}:${chosen?.platform?.key.orEmpty()}:${chosen?.kind}:${chosen?.id.orEmpty()}:${accountKey}:${if (personalizedQishui) qishuiMode else ""}"
    val sourceKey = "$feedKey:$refresh"
    var feed by remember(sourceKey) { mutableStateOf(
        (if (refresh == 0) user.brushFeedMemory.feed(feedKey) else null)
            ?: ResultPage<MusicTrack>(emptyList(), "", false)) }
    var loading by remember(sourceKey) { mutableStateOf(feed.items.isEmpty()) }
    var loadingMoreFeed by remember(sourceKey) { mutableStateOf(false) }
    var moreRetry by remember(sourceKey) { mutableIntStateOf(0) }
    val qishuiFeedSession = remember(sourceKey) {
        if (personalizedQishui) (if (refresh == 0) user.brushFeedMemory.session(feedKey) else null)
            ?: QishuiFeedSession(qishuiMode) else null
    }
    LaunchedEffect(sourceKey, pageActive, foreground) {
        if (!pageActive || !foreground) return@LaunchedEffect
        if (feed.items.isNotEmpty()) { loading = false; return@LaunchedEffect }
        if (refresh == 0) user.brushFeedMemory.feed(feedKey)?.let {
            feed = it
            loading = false
            return@LaunchedEffect
        }
        loading = true
        feed = ResultPage(emptyList(), "", false)
        try {
            val loaded = if (qishuiFeedSession != null && cookie != null) {
                withContext(Dispatchers.IO) { QishuiProvider.continueFeed(cookie, qishuiFeedSession) }
            } else when (source) {
                BrushSource.DAILY.key -> MusicApi.dailyRecommendations(platform, force = refresh > 0,
                    accountCookie = cookie)
                BrushSource.SAVED.key, BrushSource.PLATFORM.key -> chosen?.let {
                    MusicApi.tracks(it, force = refresh > 0, priority = true)
                } ?: ResultPage(emptyList(), "请先选择歌单", false)
                BrushSource.QISHUI.key -> MusicApi.dailyRecommendations(Platform.QISHUI, force = refresh > 0, accountCookie = cookie)
                else -> ResultPage(emptyList(), "请选择刷歌来源", false)
            }
            // A missing artwork is not a missing song; use the same bounded cover fallback
            // as the library instead of silently deleting a playable recommendation.
            val usable = loaded
            val previous = if (refresh == 0) user.brushFeedMemory.feed(feedKey) else null
            feed = if (usable.items.isEmpty() && previous != null) previous.copy(
                note = "显示同一账号上次推荐；${usable.note}") else usable
            user.brushFeedMemory.save(feedKey, feed, qishuiFeedSession)
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { feed = ResultPage(emptyList(), "推荐加载失败，请重试", false, failed = true) }
        finally { loading = false }
    }
    LaunchedEffect(modeDialog, source, platform, sort, foreground) {
        if (modeDialog && source == BrushSource.PLATFORM.key && foreground) {
            collectionsLoading = true
            try { availableCollections = MusicApi.playlists(platform, sort, 1) }
            finally { collectionsLoading = false }
        }
    }
    val tracks = feed.items
    val brushOwner = remember { Any() }
    DisposableEffect(player, brushOwner, pageActive, foreground, tracks.isNotEmpty()) {
        if (pageActive && foreground && tracks.isNotEmpty()) player.enterBrushOrder(brushOwner)
        onDispose { player.leaveBrushOrder(brushOwner) }
    }
    androidx.compose.runtime.key(sourceKey, tracks.firstOrNull()?.libraryKey) {
        val restoredIndex = tracks.indexOfFirst { player.queueOriginTrack?.sameSong(it) == true }
            .takeIf { it >= 0 } ?: tracks.indexOfFirst {
                it.libraryKey == user.brushFeedMemory.selected(feedKey)
            }.coerceAtLeast(0)
        val latestTracks by rememberUpdatedState(tracks)
        val pager = rememberPagerState(initialPage = restoredIndex, pageCount = { latestTracks.size.coerceAtLeast(1) })
        val reportPagerMotion by rememberUpdatedState(onPagerMoving)
        LaunchedEffect(pager, pageActive, foreground) {
            if (!pageActive || !foreground) return@LaunchedEffect
            try {
                snapshotFlow { pager.isScrollInProgress }.collect { reportPagerMotion(it) }
            } finally { reportPagerMotion(false) }
        }
        val immersive = coverStyle == "blur" && tracks.isNotEmpty()
        val stageMode = remember(brushAnimation) {
            com.github.mytv.music.ui.player.stage.LyricVisualizers.byId(brushAnimation.upstreamId)
        }
        var stageBounds by remember { mutableStateOf<Rect?>(null) }
        val settledSong = tracks.getOrNull(pager.settledPage)
        var lyricRail by remember(settledSong?.libraryKey) { mutableStateOf<Rect?>(null) }
        val fullStage = brushAnimation != LyricAnimation.CLASSIC && pageActive && foreground &&
            !pager.isScrollInProgress && settledSong != null && player.queueOriginTrack?.sameSong(settledSong) == true &&
            (lyricRail?.width ?: 0f) > 0f && (lyricRail?.height ?: 0f) > 0f && stageBounds != null
        val ownBackdrop = fullStage && (stageMode.paintsLatent || !stageMode.hostBackground)
        val stageBackdropActive = immersive || fullStage
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned {
            val bounds = it.boundsInRoot()
            if (stageBounds != bounds) stageBounds = bounds
        }) {
            val currentSong = tracks.getOrNull(pager.currentPage)?.let(user::withLibraryCover)
            // The artwork loader already tries native metadata and the optional public
            // metadata fallback, and caches both positive and negative lookups.
            val bitmap = if (stageBackdropActive && currentSong != null) {
                val cover = rememberArtworkSource(currentSong.cover, currentSong)
                rememberArtworkBitmap(cover, currentSong, currentSong.title, thumbnailPx = 720)
            } else null
            val themeSurface = if (LocalColorOsFluidStyle.current) COUITheme.colorScheme.backgroundWithCard
                else LocalGlassColors.current.groupedBackground
            val themeDark = themeSurface.luminance() < .45f
            val fallback = brushThemeColors(themeDark)
            val widthPx = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() }
            val heightPx = with(androidx.compose.ui.platform.LocalDensity.current) { maxHeight.toPx() }
            // Key the initial result to the cover as well as the dimensions. Never show a
            // previous track's sampled palette while the new cover is being decoded.
            val artworkColors = androidx.compose.runtime.key(bitmap, widthPx, heightPx, fallback, ownBackdrop) {
                val result by produceState(BrushArtworkColors(fallback, fallback), bitmap, widthPx, heightPx) {
                    if (bitmap != null && !ownBackdrop) value = withContext(Dispatchers.Default) {
                        sampleBrushArtwork(bitmap, widthPx, heightPx, themeDark)
                    }
                }
                result
            }
            // Coda DetailArtworkBackground: cover fills the page, while controls keep safe insets.
            if (stageBackdropActive) BrushImmersiveBackdrop(bitmap, user.settings.brushBlurStrength, themeDark, themeSurface)
            if (fullStage && settledSong != null) {
                BrushLyrics(player, user, (player.track ?: settledSong).let(user::withLibraryCover), brushAnimation,
                    fallback.content, modifier = Modifier.matchParentSize(), safeBoundsInRoot = lyricRail,
                    stageBoundsInRoot = stageBounds, pageArtwork = bitmap)
            }
            Column(Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalBrushControlColors provides artworkColors.top) {
                        AppButton(size = GlasmioButtonSize.Small, sampleBackdrop = false,
                            onClick = { modeDialog = true }) { Text("模式选择", color = artworkColors.top.content) }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (source == BrushSource.DAILY.key) "${platform.title} · 每日推荐"
                        else chosen?.name ?: BrushSource.entries.firstOrNull { it.key == source }?.label.orEmpty(),
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .background(artworkColors.top.surface).padding(horizontal = 8.dp, vertical = 5.dp),
                        style = AppTypography.caption1, color = artworkColors.top.content,
                        textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    CompositionLocalProvider(LocalBrushControlColors provides artworkColors.top) {
                        AppIconButton(onClick = { animationDialog = true }, size = 40.dp, sampleBackdrop = false) {
                            AppIcon("gearshape", "刷歌歌词动画设置", tint = artworkColors.top.content)
                        }
                        AppIconButton(onClick = { refresh++ }, size = 40.dp, sampleBackdrop = false) {
                            AppIcon("arrow.clockwise", "刷新", tint = artworkColors.top.content)
                        }
                    }
                }
                if (tracks.isNotEmpty()) {
                    run {
                        val active by rememberUpdatedState(pageActive && foreground)
                        // Do not reset the queue on each swipe: doing so discards the already
                        // resolved/preloaded next track in AudioPlayer.
                        val currentTracks by rememberUpdatedState(tracks)
                        LaunchedEffect(pager, active) {
                            if (!active) return@LaunchedEffect
                            if (player.queue.map { "${it.platform.key}:${it.id}" } !=
                                tracks.map { "${it.platform.key}:${it.id}" }) player.setQueue(tracks)
                            val existingIndex = tracks.indexOfFirst { player.queueOriginTrack?.sameSong(it) == true }
                            if (existingIndex >= 0 && existingIndex != pager.settledPage)
                                pager.scrollToPage(existingIndex)
                            var first = true
                            snapshotFlow { pager.settledPage }.collect { index ->
                                val track = currentTracks.getOrNull(index) ?: return@collect
                                if (!first) feedback()
                                first = false
                                user.brushFeedMemory.select(feedKey, track)
                                if (player.queueOriginTrack?.sameSong(track) != true) player.requestTrack(track)
                            }
                        }
                        // Auto-next from the media player should advance the pager, rather than
                        // leaving a stale card selected and restarting it when re-entering.
                        val playingTrack = player.track // observe actual Media3 promotion, including crossfade
                        val playingKey = player.queueOriginTrack?.libraryKey
                        LaunchedEffect(playingTrack?.libraryKey, playingKey, active) {
                            if (!active || pager.isScrollInProgress) return@LaunchedEffect
                            val index = latestTracks.indexOfFirst { it.libraryKey == playingKey }
                            if (index >= 0 && index != pager.settledPage) pager.animateScrollToPage(index)
                        }
                        val nearEnd = pager.settledPage >= (tracks.lastIndex - 2).coerceAtLeast(0)
                        LaunchedEffect(nearEnd, tracks.size, moreRetry, active, sourceKey) {
                            if (!active || !nearEnd || !feed.hasMore || loadingMoreFeed) return@LaunchedEffect
                            if (qishuiFeedSession == null && chosen == null) return@LaunchedEffect
                            loadingMoreFeed = true
                            CrashReportStore.phase("brush.feed.page")
                            try {
                                val previous = feed.items
                                val added = if (qishuiFeedSession != null && cookie != null) withContext(Dispatchers.IO) {
                                    QishuiProvider.continueFeed(cookie, qishuiFeedSession,
                                        previous.map { it.id }.toSet(), target = 12, maxRequests = 3)
                                } else chosen?.let { MusicApi.tracks(it, page = feed.page + 1, priority = true) }
                                    ?: return@LaunchedEffect
                                if (qishuiFeedSession != null && MusicAccountVault.qishuiSession() != cookie) return@LaunchedEffect
                                if (added.failed || !added.isLive) {
                                    feed = feed.copy(note = added.note.ifBlank { "推荐分页暂时失败，请重试" })
                                    return@LaunchedEffect
                                }
                                val combined = (previous + added.items).distinctBy { it.libraryKey }
                                val selected = player.queueOriginTrack?.libraryKey ?: latestTracks.getOrNull(pager.settledPage)?.libraryKey
                                val currentIndex = combined.indexOfFirst { it.libraryKey == selected }
                                val drop = if (qishuiFeedSession != null && !pager.isScrollInProgress)
                                    BrushFeedWindow.dropCount(combined.size, currentIndex) else 0
                                val all = combined.drop(drop)
                                feed = feed.copy(items = all, page = if (qishuiFeedSession != null) feed.page else added.page,
                                    hasMore = added.hasMore && combined.size > previous.size,
                                    note = added.note.ifBlank { feed.note })
                                user.brushFeedMemory.save(feedKey, feed, qishuiFeedSession)
                                if (player.queue.map { it.libraryKey } == previous.map { it.libraryKey }) {
                                    if (drop > 0) player.setQueue(all) else player.extendQueue(added.items)
                                }
                            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                            catch (_: Exception) { feed = feed.copy(note = "推荐分页暂时失败，请重试", hasMore = true) }
                            finally { loadingMoreFeed = false }
                        }
                        VerticalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f),
                            beyondViewportPageCount = 1,
                            key = { index -> latestTracks.getOrNull(index)?.libraryKey ?: "unavailable:$index" }) { index ->
                            val track = latestTracks.getOrNull(index) ?: return@VerticalPager
                            val displayTrack = user.withLibraryCover(track)
                            BrushHero(displayTrack, coverStyle, player, user,
                                showLyrics = index == pager.settledPage && pageActive && foreground && !pager.isScrollInProgress,
                                lyricAnimation = brushAnimation,
                                hostedStage = fullStage && index == pager.settledPage,
                                onLyricBoundsChanged = if (index == pager.settledPage) ({ bounds: Rect ->
                                    if (lyricRail != bounds) lyricRail = bounds
                                }) else null,
                                playing = player.queueOriginTrack?.sameSong(track) == true && player.playing,
                                onPlay = {
                                    if (player.queueOriginTrack?.sameSong(track) == true) player.toggle()
                                    else player.requestTrack(track)
                                },
                                onNext = {
                                    if (index < tracks.lastIndex) scope.launch { pager.animateScrollToPage(index + 1) }
                                },
                                onFavorite = {
                                    if (user.isFavorite(track)) user.removeFavorite(track) else user.addFavorite(track)
                                },
                                favorite = user.isFavorite(track), controlColors = artworkColors.bottom,
                                lyricInk = fallback.content, onArtist = { onOpenArtist(displayTrack) },
                                onAlbum = { displayTrack.albumReference()?.let(onOpenAlbum) })
                        }
                        CompositionLocalProvider(LocalBrushControlColors provides artworkColors.bottom) {
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(artworkColors.bottom.surface).padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${pager.currentPage + 1} / ${tracks.size} · 上下滑动切歌",
                                    style = AppTypography.caption2, textAlign = TextAlign.Center,
                                    color = artworkColors.bottom.content)
                                if (loadingMoreFeed) Text("正在获取更多推荐…", style = AppTypography.caption2,
                                    color = artworkColors.bottom.content)
                                else if (nearEnd && feed.hasMore && (qishuiFeedSession != null || chosen != null))
                                    AppButton(onClick = { moreRetry++ }, size = GlasmioButtonSize.Small, sampleBackdrop = false) {
                                        Text("加载更多推荐", color = artworkColors.bottom.content)
                                    }
                                if (feed.note.isNotBlank()) Text(feed.note, style = AppTypography.caption2,
                                    color = artworkColors.bottom.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (loading) LoadingNote("正在获取推荐…") else {
                            InfoNote(feed.note.ifBlank { "暂无歌曲" })
                            AppButton(onClick = { refresh++ }) { Text("重试") }
                            if (source == BrushSource.QISHUI.key)
                                AppButton(onClick = onOpenAccountSettings) { Text("账号设置") }
                        }
                    }
                }
            }
        }
    }
    if (animationDialog) AppAlertDialog(onDismissRequest = { animationDialog = false }, title = "刷歌歌词动画",
        fixedHeader = true, headerContent = { AppDoneDialogHeader("刷歌歌词动画") { animationDialog = false } }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppWrappingChoices(LyricAnimation.entries.map { it.name to it.label }, brushAnimation.name,
                onSelected = {
                    brushAnimation = LyricAnimation.fromStored(it)
                    user.saveBrushChoice("animation", brushAnimation.name)
                })
            Text("字号、歌词颜色和翻译设置沿用播放页；刷歌动画单独保存。", style = AppTypography.footnote)
        }
    }
    if (modeDialog) AppAlertDialog(onDismissRequest = { modeDialog = false }, title = "刷歌模式",
        fixedHeader = true, headerContent = { AppDoneDialogHeader("刷歌模式") { modeDialog = false } }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppWrappingChoices(items = BrushSource.entries.map { it.key to it.label },
                selected = source, onSelected = {
                    if (source != it) { source = it; user.saveBrushChoice("source", it); chooseCollection(null) }
                }, modifier = Modifier.fillMaxWidth())
            AppWrappingChoices(items = listOf("blur" to "沉浸模糊", "cover" to "封面卡片"),
                selected = coverStyle, onSelected = { coverStyle = it; user.saveBrushChoice("style", it) }, modifier = Modifier.fillMaxWidth())
            if (coverStyle == "blur") {
                var strength by remember { mutableFloatStateOf(user.settings.brushBlurStrength.toFloat()) }
                Text("模糊强度 · ${strength.toInt()}%", style = AppTypography.subheadline)
                AppSlider(value = strength, valueRange = 0f..100f, onValueChange = { strength = it },
                    onValueChangeFinished = {
                        user.updateSettings(user.settings.copy(brushBlurStrength = strength.toInt()))
                    })
                AppButton(onClick = { user.updateSettings(user.settings.copy(brushBlurStrength = strength.toInt())) },
                    modifier = Modifier.fillMaxWidth()) { Text("应用模糊强度", textAlign = TextAlign.Center) }
                AppButton(onClick = {
                    strength = 3f
                    user.updateSettings(user.settings.copy(brushBlurStrength = 3))
                }, modifier = Modifier.fillMaxWidth()) { Text("恢复默认模糊强度（3%）", textAlign = TextAlign.Center) }
            }
            if (source == BrushSource.QISHUI.key || (source == BrushSource.DAILY.key && platform == Platform.QISHUI)) {
                if (qishuiModesNote.isNotBlank()) Text(qishuiModesNote, style = AppTypography.subheadline)
                AppWrappingChoices(qishuiModes.map { it.key to it.title }, qishuiMode, onSelected = {
                    qishuiMode = normalizeQishuiFeedMode(it)
                    user.saveBrushChoice("qishuiMode", qishuiMode)
                }, modifier = Modifier.fillMaxWidth())
            }
            if (source == BrushSource.DAILY.key || source == BrushSource.PLATFORM.key)
                PlatformSelector(platform) {
                    if (platform != it) { platform = it; user.saveBrushChoice("platform", it.key); chooseCollection(null) }
                }
            if (source == BrushSource.PLATFORM.key) {
                AppWrappingChoices(items = platform.availableSorts().map { it to it.label }, selected = sort,
                    onSelected = { sort = it; user.saveBrushChoice("sort_${platform.key}", it.name); chooseCollection(null) }, modifier = Modifier.fillMaxWidth())
                if (collectionsLoading) LoadingNote("正在读取平台歌单…")
                else if (availableCollections.items.isEmpty()) InfoNote(availableCollections.note.ifBlank { "暂无歌单" })
            }
            val collections = if (source == BrushSource.SAVED.key)
                (user.localPlaylists.toList() + user.importedPlaylists.toList() + vault.combinedLibrary.playlists)
                    .distinctBy { "${it.platform.key}:${it.kind}:${it.id}" }
                else if (source == BrushSource.PLATFORM.key) availableCollections.items else emptyList()
            if (source == BrushSource.SAVED.key || source == BrushSource.PLATFORM.key) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
                    items(collections, key = { "${it.platform.key}:${it.kind}:${it.id}" }) { item ->
                        AppListRow(item.name, detail = if (chosen == item) "已选择" else item.platform.title,
                            showTopSeparator = false, onClick = { chooseCollection(item); modeDialog = false })
                    }
                }
            }
        }
    }
}

@Composable
private fun BrushImmersiveBackdrop(bitmap: android.graphics.Bitmap?, blurStrength: Int, dark: Boolean, surface: Color) {
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) {
        (blurStrength.coerceIn(0, 100) * .4f).dp.toPx()
    }
    Box(Modifier.fillMaxSize().background(surface)) {
        val image = remember(bitmap) { bitmap?.asImageBitmap() }
        if (image != null) Image(image, contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                renderEffect = if (radius > 0f) BlurEffect(radius, radius, TileMode.Clamp) else null
            }, contentScale = ContentScale.Crop)
        val veil = if (dark) Color.Black else Color.White
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to veil.copy(alpha = .72f), .35f to veil.copy(alpha = .82f),
            .65f to veil.copy(alpha = .86f), 1f to veil.copy(alpha = .94f))))
    }
}

@Composable
private fun BrushHero(
    song: MusicTrack,
    style: String,
    player: AudioPlayer,
    user: UserData,
    showLyrics: Boolean,
    lyricAnimation: LyricAnimation,
    hostedStage: Boolean,
    onLyricBoundsChanged: ((Rect) -> Unit)?,
    playing: Boolean,
    onPlay: () -> Unit,
    onNext: () -> Unit,
    onFavorite: () -> Unit,
    favorite: Boolean,
    controlColors: BrushControlColors,
    lyricInk: Color,
    onArtist: () -> Unit,
    onAlbum: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()
        .then(if (style == "blur" || hostedStage) Modifier else Modifier.clip(RoundedCornerShape(26.dp))
            .background(LocalGlassColors.current.groupedBackground))) {
        val width = maxWidth
        val height = maxHeight
        val ink = lyricInk
        val compact = height < 300.dp
        Column(Modifier.fillMaxSize().padding(horizontal = if (compact) 12.dp else 20.dp,
            vertical = if (compact) 4.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(controlColors.surface)
                .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (style == "cover" || compact) {
                    val size = minOf(width * .22f, height * .20f, 86.dp).coerceAtLeast(32.dp)
                    Artwork(song.cover, song.platform, song.title,
                        Modifier.size(size).clip(RoundedCornerShape(12.dp)), track = song)
                }
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = AppTypography.headline, color = controlColors.content,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (song.artist.isNotBlank()) Text(song.artist, style = AppTypography.caption1,
                        modifier = Modifier.clickable(role = Role.Button, onClick = onArtist).padding(vertical = 3.dp),
                        color = controlColors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (song.albumName.isNotBlank()) Text(song.albumName, style = AppTypography.caption2,
                        modifier = if (song.albumReference() != null) Modifier.clickable(role = Role.Button, onClick = onAlbum)
                            .padding(vertical = 3.dp) else Modifier,
                        color = controlColors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f).then(if (onLyricBoundsChanged != null)
                Modifier.onGloballyPositioned { onLyricBoundsChanged(it.boundsInRoot()) } else Modifier),
                contentAlignment = Alignment.Center) {
                if (hostedStage) {
                    // Full-screen stage is drawn once below the pager; keep this safe rail empty.
                } else if (showLyrics && player.queueOriginTrack?.sameSong(song) == true) {
                    BrushLyrics(player, user, (player.track ?: song).let(user::withLibraryCover), lyricAnimation, ink)
                } else Text("歌词将在播放后显示", color = ink.copy(alpha = .75f),
                    style = AppTypography.footnote)
            }
            BrushSeekBar(song, player, controlColors, enabled = showLyrics)
            BrushControls(playing, favorite, onPlay, onNext, onFavorite, controlColors)
        }
    }
}

@Composable
private fun BrushControls(playing: Boolean, favorite: Boolean, onPlay: () -> Unit, onNext: () -> Unit,
                          onFavorite: () -> Unit, colors: BrushControlColors) {
    CompositionLocalProvider(LocalBrushControlColors provides colors) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            AppIconButton(onClick = onFavorite, size = 48.dp, sampleBackdrop = false) {
                AppIcon(if (favorite) "heart.fill" else "heart", "收藏歌曲",
                    modifier = if (favorite) Modifier.background(colors.favorite.copy(alpha = .10f), RoundedCornerShape(20.dp)) else Modifier,
                    tint = if (favorite) colors.favorite else Color.White.copy(alpha = .7f), size = 21.dp)
            }
            AppButton(onClick = onPlay, modifier = Modifier.weight(1f, fill = false),
                emphasis = GlassEmphasis.Prominent, size = GlasmioButtonSize.Large,
                sampleBackdrop = false) {
                AppIcon(if (playing) SfSymbol.PauseFilled else SfSymbol.PlayFilled,
                    if (playing) "暂停" else "播放", tint = Color.White.copy(alpha = .9f), size = 18.dp)
                Spacer(Modifier.width(7.dp))
                Text(if (playing) "暂停" else "播放", modifier = Modifier.weight(1f, fill = false),
                    color = colors.content, softWrap = true, textAlign = TextAlign.Center)
            }
            AppIconButton(onClick = onNext, size = 48.dp, sampleBackdrop = false) {
                AppIcon("forward.end.fill", "下一首", tint = Color.White.copy(alpha = .9f), size = 20.dp)
            }
        }
    }
}

@Composable
private fun BrushSongRow(song: MusicTrack, index: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(66.dp).clickable(onClick = onClick)
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(index.toString().padStart(2, '0'), modifier = Modifier.width(34.dp),
            style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
        Artwork(song.cover, song.platform, song.title, Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)), track = song)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = AppTypography.subheadline, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${song.artist} · ${song.platform.title}", style = AppTypography.caption1,
                color = LocalGlassColors.current.secondaryContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AppIcon("play.circle", "播放${song.title}", tint = LocalGlassColors.current.secondaryContent, size = 22.dp)
    }
}

@Composable
private fun BrushCollectionRow(collection: MusicCollection, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(16.dp))
        .background(LocalGlassColors.current.groupedBackground).clickable(onClick = onClick)
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(collection.cover, collection.platform, collection.name,
            Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(collection.name, style = AppTypography.subheadline, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${collection.platform.title} · ${if (collection.isLocalPlaylist) "本地歌单" else "平台歌单"}",
                style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
        }
        AppIcon("chevron.right", null, size = 15.dp, tint = LocalGlassColors.current.secondaryContent)
    }
}

@Composable
internal fun LoadingNote(label: String) {
    Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp)); Text(label, style = AppTypography.caption1)
    }
}

@Composable
internal fun ArtistScreen(
    seed: MusicTrack, ref: ArtistReference, user: UserData,
    state: LazyListState, padding: PaddingValues, collapse: () -> Float,
    player: AudioPlayer, onSong: (MusicTrack) -> Unit, onAlbum: (AlbumReference) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val native = ArtistAlbumCatalog.supportsArtist(seed.platform, ref)
    val completeCatalog = ArtistAlbumCatalog.completeArtistSongs(seed.platform, ref)
    var profile by remember(seed.platform, ref) { mutableStateOf<ArtistProfileData?>(null) }
    var songs by remember(seed.platform, ref) { mutableStateOf(emptyList<MusicTrack>()) }
    var albums by remember(seed.platform, ref) { mutableStateOf(emptyList<AlbumReference>()) }
    var page by remember(seed.platform, ref) { mutableIntStateOf(1) }
    var albumPage by remember(seed.platform, ref) { mutableIntStateOf(1) }
    var more by remember(seed.platform, ref) { mutableStateOf(true) }
    var albumMore by remember(seed.platform, ref) { mutableStateOf(false) }
    var loading by remember(seed.platform, ref) { mutableStateOf(true) }
    var loadingAlbums by remember(seed.platform, ref) { mutableStateOf(false) }
    var saving by remember(seed.platform, ref) { mutableStateOf(false) }
    var note by remember(seed.platform, ref) { mutableStateOf("") }
    var failed by remember(seed.platform, ref) { mutableStateOf(false) }
    var retry by remember(seed.platform, ref) { mutableIntStateOf(0) }
    var profileFailed by remember(seed.platform, ref) { mutableStateOf(false) }
    var albumsFailed by remember(seed.platform, ref) { mutableStateOf(false) }
    LaunchedEffect(seed.platform, ref, retry) {
        try { profile = ArtistAlbumCatalog.profile(seed.platform, ref); profileFailed = false }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { profileFailed = true }
    }
    LaunchedEffect(seed.platform, ref, page, retry) {
        loading = true; failed = false
        try {
            val result = ArtistAlbumCatalog.songs(seed.platform, ref, page)
            if (result.failed || !result.isLive) { failed = true; note = result.note.ifBlank { "曲目接口暂不可用" } }
            else {
                val before = songs.size
                songs = ((if (page == 1) emptyList() else songs) + result.items).distinctBy { it.libraryKey }
                more = result.hasMore
                failed = page > 1 && songs.size == before && result.hasMore
                note = if (completeCatalog) "${songs.size} 首已加载" else "按歌手名称匹配的搜索结果 · 非完整曲库"
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { failed = true; note = "读取歌手作品失败，请重试" }
        finally { loading = false }
    }
    LaunchedEffect(seed.platform, ref, albumPage, retry) {
        if (native) {
            loadingAlbums = true
            try {
                val result = ArtistAlbumCatalog.albums(seed.platform, ref, albumPage)
                albums = ((if (albumPage == 1) emptyList() else albums) + result.items).distinctBy { it.id }
                albumMore = result.hasMore; albumsFailed = result.failed
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { albumsFailed = true }
            finally { loadingAlbums = false }
        }
    }
    val displayedAlbums = (albums + songs.mapNotNull { it.albumReference() } + listOfNotNull(seed.albumReference()))
        .distinctBy { it.id }
    val artistName = profile?.name ?: ref.name
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { LargeTitle("歌手", collapse) }
        item {
            AppGroupedList {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(profile?.cover?.ifBlank { seed.cover } ?: seed.cover, seed.platform, artistName,
                        Modifier.size(68.dp).clip(RoundedCornerShape(18.dp)), circular = true)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(artistName, style = AppTypography.title2, fontWeight = FontWeight.Bold)
                        Text(seed.platform.title, style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
                    }
                }
                AppListRow("歌曲数", detail = profile?.songs?.toString() ?: "未提供", showTopSeparator = false)
                AppListRow("专辑数", detail = profile?.albums?.toString() ?: "未提供")
                AppListRow("粉丝数", detail = profile?.fans?.toString() ?: "未提供")
                DetailDescription("基本资料", profile?.facts.orEmpty())
                DetailDescription("歌手介绍", profile?.intro.orEmpty().ifBlank { if (profileFailed) "资料加载失败" else "平台未提供" })
                AppListRow("播放已加载歌曲", subtitle = note, enabled = songs.isNotEmpty(),
                    onClick = { player.setQueue(songs); songs.firstOrNull()?.let(onSong) })
                AppListRow(if (completeCatalog) "收藏全部歌曲到我的歌单" else "收藏已加载歌曲到我的歌单",
                    subtitle = if (saving) "正在读取及保存，请勿重复操作" else if (completeCatalog) "读取完整分页后保存" else "仅保存当前已匹配曲目",
                    enabled = !loading && !saving && songs.isNotEmpty() && !failed,
                    onClick = {
                        saving = true
                        scope.launch {
                            try {
                                val all = linkedMapOf<String, MusicTrack>()
                                if (completeCatalog) {
                                    var finished = false
                                    var expectedTotal = profile?.songs ?: 0L
                                    for (index in 1..100) {
                                        val result = ArtistAlbumCatalog.songs(seed.platform, ref, index)
                                        require(!result.failed && result.isLive) { "分页失败" }
                                        val before = all.size
                                        result.items.forEach { all[it.libraryKey] = it }
                                        expectedTotal = maxOf(expectedTotal, result.total.toLong())
                                        require(all.size <= 10_000) { "曲库超过收藏上限" }
                                        if (!result.hasMore) {
                                            require(all.size.toLong() >= expectedTotal) { "曲目未取全" }
                                            finished = true; break
                                        }
                                        require(all.size > before && all.size < 10_000) { "曲目分页重复或超出上限" }
                                    }
                                    require(finished) { "未读取完整歌手曲库" }
                                } else songs.forEach { all[it.libraryKey] = it }
                                require(all.isNotEmpty())
                                user.createLocalPlaylist("$artistName · 歌曲", all.values.toList(), seed.platform)
                                note = "已保存 ${all.size} 首到我的歌单"
                            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                            catch (_: Exception) { note = "收藏失败：未能完整读取或保存曲目，请重试" }
                            finally { saving = false }
                        }
                    })
            }
        }
        if (displayedAlbums.isNotEmpty() || native) {
            item { SectionHeader("已收录专辑") }
            items(displayedAlbums, key = { "album:${it.platform.key}:${it.id}" }) { album ->
                AppGroupedList {
                    AppListRow(album.name, subtitle = album.artist, showTopSeparator = false,
                        leading = { Artwork(album.cover, album.platform, album.name, Modifier.size(44.dp)) }, onClick = { onAlbum(album) })
                }
            }
            if (loadingAlbums) item { LoadingNote("正在读取专辑…") }
            if (albumMore && !loadingAlbums) item { AppButton(onClick = { albumPage++ }) { Text("加载更多专辑") } }
        }
        item { SectionHeader("歌曲") }
        items(songs, key = { it.libraryKey }) { song ->
            BrushSongRow(song, songs.indexOf(song) + 1, onClick = { player.setQueue(songs); onSong(song) })
        }
        if (loading) item { LoadingNote("正在读取歌曲…") }
        if (failed || profileFailed || albumsFailed) item { AppButton(onClick = { retry++ }, enabled = !loading && !saving) { Text("重试读取资料") } }
        if (more && !loading && !failed) item { AppButton(onClick = { page++ }, enabled = !saving) { Text("加载更多歌曲") } }
    }
}

@Composable
internal fun AlbumScreen(ref: AlbumReference, user: UserData, state: LazyListState, padding: PaddingValues,
                         collapse: () -> Float, player: AudioPlayer, onSong: (MusicTrack) -> Unit) {
    var result by remember(ref) { mutableStateOf<AlbumPageData?>(null) }
    var loading by remember(ref) { mutableStateOf(true) }
    var note by remember(ref) { mutableStateOf("") }
    var retry by remember(ref) { mutableIntStateOf(0) }
    var saving by remember(ref) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(ref, retry) {
        loading = true
        try { result = ArtistAlbumCatalog.album(ref); note = result?.note.orEmpty() }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { note = "专辑详情暂不可用，请重试" }
        finally { loading = false }
    }
    val album = result?.album ?: ref
    val songs = result?.songs.orEmpty()
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { LargeTitle("专辑", collapse) }
        item {
            AppGroupedList {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(album.cover, album.platform, album.name, Modifier.size(88.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(album.name, style = AppTypography.title2, fontWeight = FontWeight.Bold)
                        Text(listOf(album.artist, album.platform.title, "${songs.size} 首已加载").filter(String::isNotBlank).joinToString(" · "), style = AppTypography.caption1)
                    }
                }
                DetailDescription("专辑介绍", result?.intro.orEmpty())
                AppListRow("播放专辑曲目", enabled = songs.isNotEmpty(), onClick = { player.setQueue(songs); songs.firstOrNull()?.let(onSong) })
                AppListRow(if (result?.complete == true) "收藏整个专辑到我的歌单" else "收藏已加载曲目到我的歌单",
                    subtitle = if (saving) "正在保存" else note.ifBlank { "保存为本地歌曲信息快照" }, enabled = !loading && !saving && songs.isNotEmpty(),
                    onClick = { saving = true; scope.launch {
                        try { user.createLocalPlaylist("${album.name} · 专辑", songs, album.platform); note = "已收藏 ${songs.size} 首" }
                        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (_: Exception) { note = "保存失败，请重试" }
                        finally { saving = false }
                    } })
            }
        }
        if (loading) item { LoadingNote("正在读取专辑详情…") }
        if (!loading && result == null) item { AppButton(onClick = { retry++ }) { Text("重试") } }
        item { SectionHeader("专辑曲目") }
        items(songs, key = { it.libraryKey }) { song ->
            BrushSongRow(song, songs.indexOf(song) + 1) { player.setQueue(songs); onSong(song) }
        }
    }
}

@Composable
private fun DetailDescription(title: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = AppTypography.body, fontWeight = FontWeight.SemiBold,
            color = LocalGlassColors.current.content)
        Text(value.ifBlank { "平台未提供" }, style = AppTypography.subheadline,
            color = LocalGlassColors.current.secondaryContent, softWrap = true)
    }
}
