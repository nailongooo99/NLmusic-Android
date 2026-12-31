package com.apple.android.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.github.mytv.music.ui.player.stage.paintsLatent
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import org.json.JSONObject

private enum class BrushSource(val key: String, val label: String) {
    DAILY("daily", "每日推荐"), SAVED("saved", "我的歌单"), FAVORITES("favorites", "我的收藏"), PLATFORM("platform", "平台歌单"), QISHUI("qishui", "汽水推荐")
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
    val accountKey = remember(cookie) { accountScopeKey(cookie) }
    val foreground = MusicRuntime.isForeground
    val scope = rememberCoroutineScope()
    val feedback = rememberTapFeedback()
    val personalizedQishui = effectivePlatform == Platform.QISHUI &&
        source in setOf(BrushSource.DAILY.key, BrushSource.QISHUI.key) && !cookie.isNullOrBlank()
    val feedKey = "${source}:${platform.key}:${chosen?.platform?.key.orEmpty()}:${chosen?.kind}:${chosen?.id.orEmpty()}:${accountKey}:${if (effectivePlatform == Platform.QISHUI && source in setOf(BrushSource.DAILY.key, BrushSource.QISHUI.key)) qishuiMode else ""}"
    val sourceKey = "$feedKey:$refresh"
    val favoritesMode = source == BrushSource.FAVORITES.key
    val favoritesSnapshot = if (favoritesMode) user.favorites.toList().distinctBy { it.libraryKey } else emptyList()
    fun favoritesPage() = ResultPage(favoritesSnapshot,
        if (favoritesSnapshot.isEmpty()) "我的收藏暂无歌曲" else "我的收藏 · ${favoritesSnapshot.size} 首", true,
        total = favoritesSnapshot.size)
    var feed by remember(sourceKey) { mutableStateOf(
        (if (favoritesMode) favoritesPage() else if (refresh == 0) user.brushFeedMemory.feed(feedKey) else null)
            ?: ResultPage<MusicTrack>(emptyList(), "", false)) }
    var loading by remember(sourceKey) { mutableStateOf(feed.items.isEmpty()) }
    var loadingMoreFeed by remember(sourceKey) { mutableStateOf(false) }
    var moreRetry by remember(sourceKey) { mutableIntStateOf(0) }
    val qishuiFeedSession = remember(sourceKey) {
        if (personalizedQishui) (if (refresh == 0) user.brushFeedMemory.session(feedKey) else null)
            ?: QishuiFeedSession(qishuiMode) else null
    }
    LaunchedEffect(sourceKey, pageActive, foreground, favoritesSnapshot) {
        if (favoritesMode) {
            feed = favoritesPage()
            loading = false
            return@LaunchedEffect
        }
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
                    accountCookie = cookie, qishuiMode = qishuiMode)
                BrushSource.SAVED.key, BrushSource.PLATFORM.key -> chosen?.let {
                    MusicApi.tracks(it, force = refresh > 0, priority = true)
                } ?: ResultPage(emptyList(), "请先选择歌单", false)
                BrushSource.QISHUI.key -> MusicApi.dailyRecommendations(Platform.QISHUI, force = refresh > 0, accountCookie = cookie, qishuiMode = qishuiMode)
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
    var verticalMode by remember(feedKey) { mutableStateOf(false) }
    var waveOrigin by remember { mutableStateOf<Offset?>(null) }
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    val transitionAllowed = android.animation.ValueAnimator.areAnimatorsEnabled() && !MusicRuntime.startupCompatibilityFallback
    val waveProgress = animateFloatAsState(if (verticalMode) 1f else 0f,
        animationSpec = tween(if (!transitionAllowed) 0 else if (verticalMode) 360 else 240,
            easing = CubicBezierEasing(.22f, .8f, .36f, 1f)),
        label = "brush radial refraction")
    val listVisible by remember { derivedStateOf { waveProgress.value < .999f } }
    val playerVisible by remember { derivedStateOf { waveProgress.value > 0f } }
    val tracks = remember(feed.items) { feed.items.distinctBy { it.libraryKey } }
    androidx.compose.runtime.key(sourceKey) {
        val restoredIndex = tracks.indexOfFirst { player.queueOriginTrack?.sameSong(it) == true }
            .takeIf { it >= 0 } ?: tracks.indexOfFirst {
                it.libraryKey == user.brushFeedMemory.selected(feedKey)
            }.coerceAtLeast(0)
        val latestTracks by rememberUpdatedState(tracks)
        val pager = rememberPagerState(initialPage = restoredIndex, pageCount = { latestTracks.size.coerceAtLeast(1) })
        val reportPagerMotion by rememberUpdatedState(onPagerMoving)
        LaunchedEffect(pager, pageActive, foreground, verticalMode) {
            if (!pageActive || !foreground || !verticalMode) return@LaunchedEffect
            try {
                snapshotFlow { pager.isScrollInProgress }.collect { reportPagerMotion(it) }
            } finally { reportPagerMotion(false) }
        }
        var expandedBrushLyrics by remember { mutableStateOf(false) }
        NLBackHandler(enabled = verticalMode && pageActive && foreground) {
            if (expandedBrushLyrics) expandedBrushLyrics = false else verticalMode = false
        }
        val brushOrderOwner = remember { Any() }
        DisposableEffect(verticalMode, pageActive, foreground) {
            if (verticalMode && pageActive && foreground) player.enterBrushOrder(brushOrderOwner)
            onDispose { player.leaveBrushOrder(brushOrderOwner) }
        }
        // Only explicit entry enables auto-play on settled vertical swipes.
        LaunchedEffect(pager, verticalMode, pageActive, foreground) {
            if (!verticalMode || !pageActive || !foreground) return@LaunchedEffect
            snapshotFlow {
                Triple(pager.settledPage, pager.isScrollInProgress || pager.layoutInfo.visiblePagesInfo.isEmpty(),
                    latestTracks.getOrNull(pager.settledPage)?.libraryKey)
            }.collect { (index, moving) ->
                    if (!moving) latestTracks.getOrNull(index)?.let { track ->
                        user.brushFeedMemory.select(feedKey, track)
                        if (player.queueOriginTrack?.sameSong(track) != true) {
                            player.setQueue(latestTracks)
                            player.requestTrack(track)
                        }
                    }
                }
        }
        val stageMode = remember(brushAnimation) {
            com.github.mytv.music.ui.player.stage.LyricVisualizers.byId(brushAnimation.upstreamId)
        }
        var stageBounds by remember { mutableStateOf<Rect?>(null) }
        val settledSong = tracks.getOrNull(pager.settledPage)
        var lyricRail by remember(settledSong?.libraryKey, expandedBrushLyrics) { mutableStateOf<Rect?>(null) }
        val fullStage = verticalMode && expandedBrushLyrics && brushAnimation != LyricAnimation.CLASSIC && pageActive && foreground &&
            LocalNLFold.current?.separating != true && !pager.isScrollInProgress &&
            settledSong != null && player.queueOriginTrack?.sameSong(settledSong) == true &&
            (lyricRail?.width ?: 0f) > 0f && (lyricRail?.height ?: 0f) >=
                with(androidx.compose.ui.platform.LocalDensity.current) { stageMode.minTextHeight.toPx() } && stageBounds != null
        val ownBackdrop = fullStage && (stageMode.paintsLatent || !stageMode.hostBackground)
        val pagerScope = rememberCoroutineScope()
        val active = pageActive && foreground
        val nearEnd = tracks.isNotEmpty() && if (verticalMode)
            pager.settledPage >= (tracks.lastIndex - 2).coerceAtLeast(0)
        else (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= (tracks.lastIndex - 2).coerceAtLeast(0)
        LaunchedEffect(nearEnd, tracks.size, moreRetry, active, sourceKey, verticalMode) {
            if (favoritesMode || !active || !nearEnd || !feed.hasMore || loadingMoreFeed) return@LaunchedEffect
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
                val drop = if (verticalMode && qishuiFeedSession != null && !pager.isScrollInProgress && pager.settledPage == pager.currentPage)
                    BrushFeedWindow.dropCount(combined.size, currentIndex) else 0
                val all = combined.drop(drop)
                feed = feed.copy(items = all, page = if (qishuiFeedSession != null) feed.page else added.page,
                    hasMore = added.hasMore && combined.size > previous.size,
                    note = added.note.ifBlank { feed.note })
                if (drop > 0 && all.isNotEmpty()) pager.requestScrollToPage((currentIndex - drop).coerceIn(0, all.lastIndex))
                user.brushFeedMemory.save(feedKey, feed, qishuiFeedSession)
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { feed = feed.copy(note = "推荐分页暂时失败，请重试", hasMore = true) }
            finally { loadingMoreFeed = false }
        }
        Box(Modifier.fillMaxSize().onGloballyPositioned { hostOrigin = it.boundsInRoot().topLeft }) {
            if (listVisible && !pager.isScrollInProgress) {
                Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        AppButton(onClick = { modeDialog = true }, modifier = Modifier.weight(1f), sampleBackdrop = false) {
                            AppIcon("list.bullet", null, size = 18.dp); Spacer(Modifier.width(6.dp)); Text(androidx.compose.ui.res.stringResource(R.string.localized_5bcf711ab8ca))
                        }
                        AppIconButton(onClick = { refresh++ }, sampleBackdrop = false) { AppIcon("arrow.clockwise", androidx.compose.ui.res.stringResource(R.string.localized_a7510bbf3755)) }
                    }
                    if (tracks.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (loading) LoadingNote(androidx.compose.ui.res.stringResource(R.string.localized_a12579bed6d1)) else {
                                    InfoNote(feed.note.ifBlank { "暂无歌曲" })
                                    AppButton(onClick = { refresh++ }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_retry)) }
                                    if (source == BrushSource.QISHUI.key) AppButton(onClick = onOpenAccountSettings) { Text(androidx.compose.ui.res.stringResource(R.string.localized_5ce662ac8d87)) }
                                }
                            }
                        }
                    } else {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state,
                            verticalArrangement = Arrangement.spacedBy(6.dp), flingBehavior = appScrollFlingBehavior()) {
                            items(tracks, key = { it.libraryKey }) { song ->
                                SongRow(song, user, { selected ->
                                    user.brushFeedMemory.select(feedKey, selected)
                                    player.setQueue(latestTracks)
                                    onSong(selected)
                                    latestTracks.indexOfFirst { it.libraryKey == selected.libraryKey }.takeIf { it >= 0 }
                                        ?.let { pager.requestScrollToPage(it) }
                                }, player = player)
                            }
                            if (feed.hasMore || feed.note.isNotBlank()) item {
                                if (loadingMoreFeed) LoadingNote(androidx.compose.ui.res.stringResource(R.string.localized_f34e6d9fbf22))
                                else if (feed.hasMore) AppButton(onClick = { moreRetry++ }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_af90a08fec8e)) }
                                if (feed.note.isNotBlank()) InfoNote(feed.note)
                            }
                        }
                    }
                    AppButton(onClick = {
                        if (!verticalMode && latestTracks.isNotEmpty()) {
                            val current = player.queueOriginTrack
                            val selected = latestTracks.indexOfFirst { current?.sameSong(it) == true }
                                .takeIf { it >= 0 } ?: pager.settledPage.coerceIn(0, latestTracks.lastIndex)
                            // requestScrollToPage is non-suspending even before the pager's first layout.
                            pager.requestScrollToPage(selected)
                            verticalMode = true
                        }
                    }, enabled = tracks.isNotEmpty() && !verticalMode, sampleBackdrop = false,
                        modifier = Modifier.fillMaxWidth().onGloballyPositioned { waveOrigin = it.boundsInRoot().center }) {
                        AppIcon("play.fill", null, size = 20.dp); Spacer(Modifier.width(8.dp)); Text(androidx.compose.ui.res.stringResource(R.string.nav_brush))
                    }
                }
            }
            if (verticalMode || playerVisible) Box(Modifier.fillMaxSize().then(
                brushWaveModifier({ waveProgress.value }, { waveOrigin?.minus(hostOrigin) },
                    transitionAllowed && !MusicRuntime.glassCompatibilityFallback && !MusicRuntime.couiCompatibilityFallback, LocalGlassColors.current.accent)
            )) {
        Box(Modifier.fillMaxSize().onGloballyPositioned {
            val bounds = it.boundsInRoot()
            if (stageBounds != bounds) stageBounds = bounds
        }) {
            val currentSong = tracks.getOrNull(pager.currentPage)?.let(user::withLibraryCover)
            val bitmap = if (currentSong != null) {
                val cover = rememberArtworkSource(currentSong.cover, currentSong)
                rememberArtworkBitmap(cover, currentSong, currentSong.title)
            } else null
            val palette = rememberImmersivePalette(bitmap, currentSong?.libraryKey.orEmpty() + ":" + currentSong?.cover.orEmpty(),
                user.settings.immersivePalette)
            val fallback = brushColorsFor(Color(palette.bottom))
            val chromeInk = Color.White.copy(alpha = if (user.settings.immersiveHighContrast) 1f else .85f)
            val motion = pageActive && foreground && LocalPageMotionAllowed.current &&
                android.animation.ValueAnimator.areAnimatorsEnabled() && !MusicRuntime.startupCompatibilityFallback &&
                !modeDialog && !animationDialog && !pager.isScrollInProgress
            if (!ownBackdrop) ImmersiveBackdrop(palette, player.playing && user.settings.immersiveMotion && motion, motion)
            if (fullStage && settledSong != null) {
                BrushLyrics(player, user, (player.track ?: settledSong).let(user::withLibraryCover), brushAnimation,
                    Color.White, modifier = Modifier.matchParentSize(), safeBoundsInRoot = lyricRail,
                    stageBoundsInRoot = stageBounds, pageArtwork = bitmap)
            }
            Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth().then(if (ownBackdrop) Modifier.background(Color(palette.bottom)) else Modifier),
                    verticalAlignment = Alignment.CenterVertically) {
                    ImmersiveAction("chevron.left", "返回歌曲列表", chromeInk, 22.dp, onClick = { expandedBrushLyrics = false; verticalMode = false })
                    Text(androidx.compose.ui.res.stringResource(R.string.nav_brush), color = chromeInk, style = AppTypography.headline)
                    Spacer(Modifier.weight(1f))
                    ImmersiveAction("gearshape", "刷歌歌词动画设置", chromeInk, 22.dp, onClick = { animationDialog = true })
                    ImmersiveAction("arrow.clockwise", "刷新", chromeInk, 22.dp, onClick = { refresh++ })
                }
                if (tracks.isNotEmpty()) {
                    run {
                        VerticalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f),
                            beyondViewportPageCount = 1, userScrollEnabled = verticalMode,
                            key = { index -> latestTracks.getOrNull(index)?.libraryKey ?: "unavailable:$index" }) { index ->
                            val track = latestTracks.getOrNull(index) ?: return@VerticalPager
                            val displayTrack = user.withLibraryCover(track)
                            val pageSettled = verticalMode && index == pager.settledPage && pageActive && foreground && !pager.isScrollInProgress
                            BrushHero(displayTrack, player, user,
                                showLyrics = pageSettled, expandedLyrics = expandedBrushLyrics,
                                onToggleLyrics = { expandedBrushLyrics = !expandedBrushLyrics },
                                lyricAnimation = brushAnimation,
                                hostedStage = fullStage && index == pager.settledPage,
                                onLyricBoundsChanged = if (expandedBrushLyrics && index == pager.settledPage) ({ bounds: Rect ->
                                    if (lyricRail != bounds) lyricRail = bounds
                                }) else null,
                                playing = player.queueOriginTrack?.sameSong(track) == true && player.playing,
                                onPlay = {
                                    if (player.queueOriginTrack?.sameSong(track) == true) player.toggle()
                                    else {
                                        player.setQueue(latestTracks)
                                        player.requestTrack(track)
                                    }
                                },
                                onFavorite = {
                                    if (user.isFavorite(track)) user.removeFavorite(track) else user.addFavorite(track)
                                },
                                favorite = user.isFavorite(track),
                                canPrevious = pageSettled && index > 0,
                                canNext = pageSettled && index < latestTracks.lastIndex,
                                onPrevious = { if (!pager.isScrollInProgress && pager.settledPage == index && index > 0)
                                    pagerScope.launch { pager.animateScrollToPage((index - 1).coerceAtLeast(0)) } },
                                onNext = { if (!pager.isScrollInProgress && pager.settledPage == index && index < latestTracks.lastIndex)
                                    pagerScope.launch { pager.animateScrollToPage((index + 1).coerceAtMost(latestTracks.lastIndex.coerceAtLeast(0))) } },
                                onArtist = { onOpenArtist(displayTrack) },
                                onAlbum = { displayTrack.albumReference()?.let(onOpenAlbum) })
                        }
                        if (loadingMoreFeed || (nearEnd && feed.hasMore && (qishuiFeedSession != null || chosen != null)) ||
                            feed.note.isNotBlank()) CompositionLocalProvider(LocalBrushControlColors provides fallback) {
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(fallback.surface).padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                if (loadingMoreFeed) Text(androidx.compose.ui.res.stringResource(R.string.localized_f34e6d9fbf22), style = AppTypography.caption2,
                                    color = fallback.content)
                                else if (nearEnd && feed.hasMore && (qishuiFeedSession != null || chosen != null))
                                    AppButton(onClick = { moreRetry++ }, size = GlasmioButtonSize.Small, sampleBackdrop = false) {
                                        Text(androidx.compose.ui.res.stringResource(R.string.localized_b4bd0d98eccb), color = fallback.content)
                                    }
                                if (feed.note.isNotBlank()) Text(feed.note, style = AppTypography.caption2,
                                    color = chromeInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (loading) LoadingNote(androidx.compose.ui.res.stringResource(R.string.localized_a12579bed6d1)) else {
                            InfoNote(feed.note.ifBlank { "暂无歌曲" })
                            AppButton(onClick = { refresh++ }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_retry)) }
                            if (source == BrushSource.QISHUI.key)
                                AppButton(onClick = onOpenAccountSettings) { Text(androidx.compose.ui.res.stringResource(R.string.localized_5ce662ac8d87)) }
                        }
                    }
                }
            }
        }
            }
        }
    }
    if (animationDialog) AppAlertDialog(onDismissRequest = { animationDialog = false }, title = androidx.compose.ui.res.stringResource(R.string.localized_2844ed5281cb),
        fixedHeader = true, headerContent = { AppDoneDialogHeader(androidx.compose.ui.res.stringResource(R.string.localized_2844ed5281cb)) { animationDialog = false } }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppWrappingChoices(LyricAnimation.entries.map { it.name to it.label }, brushAnimation.name,
                onSelected = {
                    brushAnimation = LyricAnimation.fromStored(it)
                    user.saveBrushChoice("animation", brushAnimation.name)
                })
            LyricAnimationPreview(user.settings.playerLyrics.selectAnimation(brushAnimation))
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_c386f2f831a6), style = AppTypography.footnote)
        }
    }
    if (modeDialog) AppAlertDialog(onDismissRequest = { modeDialog = false }, title = androidx.compose.ui.res.stringResource(R.string.localized_74c1caf728a1),
        fixedHeader = true, headerContent = { AppDoneDialogHeader(androidx.compose.ui.res.stringResource(R.string.localized_74c1caf728a1)) { modeDialog = false } }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppWrappingChoices(items = BrushSource.entries.map { it.key to it.label },
                selected = source, onSelected = {
                    if (source != it) { source = it; user.saveBrushChoice("source", it); chooseCollection(null) }
                }, modifier = Modifier.fillMaxWidth())
            if (source == BrushSource.QISHUI.key || (source == BrushSource.DAILY.key && platform == Platform.QISHUI)) {
                if (qishuiModesNote.isNotBlank()) Text(qishuiModesNote, style = AppTypography.subheadline)
                AppWrappingChoices(qishuiModes.map { it.key to it.title },
                    qishuiModes.firstOrNull { sameQishuiMode(it.key, qishuiMode) }?.key ?: qishuiMode, onSelected = {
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
                if (collectionsLoading) LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_platform_playlist))
                else if (availableCollections.items.isEmpty()) InfoNote(availableCollections.note.ifBlank { "暂无歌单" })
            }
            val collections = if (source == BrushSource.SAVED.key)
                (user.localPlaylists.toList() + user.importedPlaylists.toList() + vault.combinedLibrary.playlists)
                    .distinctBy { "${it.platform.key}:${it.kind}:${it.id}" }
                else if (source == BrushSource.PLATFORM.key) availableCollections.items else emptyList()
            if (source == BrushSource.SAVED.key || source == BrushSource.PLATFORM.key) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp), flingBehavior = appScrollFlingBehavior()) {
                    items(collections.distinctBy { "${it.platform.key}:${it.kind}:${it.id}" }, key = { "${it.platform.key}:${it.kind}:${it.id}" }) { item ->
                        AppListRow(item.name, detail = if (chosen == item) "已选择" else item.platform.title,
                            showTopSeparator = false, onClick = { chooseCollection(item); modeDialog = false })
                    }
                }
            }
        }
    }
}

/** Brush pages share the immersive artwork renderer. The existing pager, not
 * an additional player instance or drag listener, owns vertical track changes. */
@Composable
private fun BrushHero(
    song: MusicTrack, player: AudioPlayer, user: UserData,
    showLyrics: Boolean, expandedLyrics: Boolean, onToggleLyrics: () -> Unit,
    lyricAnimation: LyricAnimation, hostedStage: Boolean,
    onLyricBoundsChanged: ((Rect) -> Unit)?,
    playing: Boolean, onPlay: () -> Unit, onFavorite: () -> Unit, favorite: Boolean,
    canPrevious: Boolean, canNext: Boolean, onPrevious: () -> Unit, onNext: () -> Unit,
    onArtist: () -> Unit, onAlbum: () -> Unit,
) {
    val settings = user.settings
    val cover = rememberArtworkSource(song.cover, song)
    val previewBitmap = rememberArtworkBitmap(cover, song, song.title)
    val hd = if (showLyrics && !expandedLyrics) rememberArtworkBitmap(cover, song, song.title, thumbnailPx = 1200) else null
    val palette = rememberImmersivePalette(previewBitmap, song.libraryKey + ":" + cover, settings.immersivePalette)
    val ink = Color.White
    val secondary = ink.copy(alpha = ImmersiveArtworkPolicy.inkAlpha(palette,
        if (settings.immersiveHighContrast) .88f else .72f, if (settings.immersiveHighContrast) 4.5 else 3.0))
    var speedDialog by remember(song.libraryKey) { mutableStateOf(false) }
    var sourceDialog by remember(song.libraryKey) { mutableStateOf(false) }
    val active = showLyrics && player.queueOriginTrack?.sameSong(song) == true
    val motion = showLyrics && LocalPageMotionAllowed.current && !MusicRuntime.startupCompatibilityFallback &&
        android.animation.ValueAnimator.areAnimatorsEnabled() && !speedDialog && !sourceDialog
    val track = (player.track ?: song).let(user::withLibraryCover)
    val metadata: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            Text(song.title, color = ink, fontSize = 23.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist.ifBlank { "未知歌手" }, color = secondary, fontSize = 16.sp,
                modifier = Modifier.clickable(enabled = song.artist.isNotBlank(), onClick = onArtist),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (song.albumName.isNotBlank()) Text(song.albumName, color = secondary, style = AppTypography.caption2,
                modifier = Modifier.clickable(enabled = song.albumReference() != null, onClick = onAlbum),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val transport: @Composable () -> Unit = {
        ImmersiveSeekControls(player, palette, settings, { sourceDialog = true },
            compact = true, displaySong = song, active = showLyrics)
        ImmersiveActionStrip {
            ImmersiveAction(if (favorite) "heart.fill" else "heart", if (favorite) "取消收藏" else "收藏",
                if (favorite) Color(0xffe84c68) else secondary, 24.dp, Modifier.weight(1f), onClick = onFavorite)
            ImmersiveAction("backward.fill", "上一曲", ink, 27.dp, Modifier.weight(1f), enabled = canPrevious, onClick = onPrevious)
            ImmersiveAction(if (playing) "pause.fill" else "play.fill", if (playing) "暂停" else "播放",
                ink, 34.dp, Modifier.weight(1f), onClick = onPlay)
            ImmersiveAction("forward.fill", "下一曲", ink, 27.dp, Modifier.weight(1f), enabled = canNext, onClick = onNext)
            ImmersiveAction("speedometer", "倍速播放 ${player.playbackSpeed}x", secondary, 24.dp,
                Modifier.weight(1f), enabled = active, onClick = { speedDialog = true })
        }
    }
    if (!expandedLyrics) {
        ImmersiveCoverLayout(hd ?: previewBitmap, palette, active && playing && settings.immersiveMotion, motion,
            hidden = false, onArtworkBoundsChanged = {}, identity = song.libraryKey, embedded = true,
            header = { topInk ->
                ImmersiveAction("text.alignleft", "完整歌词", topInk, 23.dp, onClick = onToggleLyrics)
                PlayerDownloadAction(song, user, tint = topInk)
            }) { compact ->
            metadata()
            Box(Modifier.fillMaxWidth().height(if (compact || !settings.immersiveThreeLines) 54.dp else 78.dp),
                contentAlignment = Alignment.Center) {
                if (active) BrushLyrics(player, user, track, lyricAnimation, ink,
                    previewOpen = onToggleLyrics, previewContextInk = secondary, previewThreeLines = !compact && settings.immersiveThreeLines)
                else Text(androidx.compose.ui.res.stringResource(R.string.localized_127c1ad0dff4), color = secondary, style = AppTypography.footnote,
                    modifier = Modifier.clickable(onClick = onToggleLyrics))
            }
            transport()
        }
    } else {
        // Keep the full-stage renderer available on the explicitly opened lyrics pane.
        val anchor = rememberFoldAnchor()
        val hinge = rememberFoldSplit(anchor, 96.dp)
        BoxWithConstraints(Modifier.fillMaxSize().foldAnchor(anchor)) {
            val width = maxWidth
            val height = maxHeight
            if (!hostedStage) ImmersiveBackdrop(palette, active && playing && settings.immersiveMotion, motion)
            val chrome = if (hostedStage) Modifier.background(Color(palette.bottom)) else Modifier
            val header: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().then(chrome), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    ImmersiveAction("music.note", "返回沉浸式封面", ink, 24.dp, onClick = onToggleLyrics)
                    PlayerDownloadAction(song, user, tint = ink)
                }
            }
            val rail: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier.then(if (onLyricBoundsChanged != null)
                    Modifier.onGloballyPositioned { onLyricBoundsChanged(it.boundsInRoot()) } else Modifier),
                    contentAlignment = Alignment.Center) {
                    if (!hostedStage) {
                        if (active) BrushLyrics(player, user, track, lyricAnimation, ink)
                        else Text(androidx.compose.ui.res.stringResource(R.string.localized_127c1ad0dff4), color = secondary, style = AppTypography.footnote)
                    }
                }
            }
            val controls: @Composable () -> Unit = {
                Column(Modifier.fillMaxSize().then(chrome).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()).padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.Center) {
                    header()
                    metadata()
                    transport()
                }
            }
            when {
                hinge?.vertical == false ->
                    FoldColumn(Modifier.fillMaxSize(), top = { rail(Modifier.fillMaxSize()) }, bottom = controls)
                hinge != null || (width > height && width >= 360.dp) || width >= 600.dp ->
                    FoldRow(startWidth = width * .45f, modifier = Modifier.fillMaxSize(), minPane = 96.dp,
                        start = controls, end = { rail(Modifier.fillMaxSize()) })
                height < 340.dp -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()).padding(horizontal = 8.dp)) {
                    header()
                    Box(Modifier.fillMaxWidth().then(chrome)) { metadata() }
                    rail(Modifier.fillMaxWidth().height(160.dp))
                    Column(Modifier.fillMaxWidth().then(chrome)) { transport() }
                }
                else -> Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
                    header()
                    Box(Modifier.fillMaxWidth().then(chrome)) { metadata() }
                    rail(Modifier.fillMaxWidth().weight(1f))
                    Column(Modifier.fillMaxWidth().then(chrome)) { transport() }
                }
            }
        }
    }
    if (speedDialog) PlaybackSpeedDialog(player) { speedDialog = false }
    if (sourceDialog) SourceInspectorDialog(song, user) { sourceDialog = false }
}

@Composable
private fun BrushSongRow(song: MusicTrack, index: Int, onClick: () -> Unit) {
    val state = rememberSongRowState(song, MusicRuntime.player(LocalContext.current.applicationContext))
    Row(Modifier.fillMaxWidth().heightIn(min = 66.dp)
        .clip(RoundedCornerShape(16.dp))
        .background(if (state.current) LocalGlassColors.current.accent.copy(alpha = .18f) else Color.Transparent)
        .clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(index.toString().padStart(2, '0'), modifier = Modifier.width(34.dp),
            style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
        Artwork(song.cover, song.platform, song.title, Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)), track = song)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = AppTypography.subheadline, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${song.artist} · ${song.platform.title}", style = AppTypography.caption1,
                color = LocalGlassColors.current.secondaryContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SongRowStatus(state)
        }
        AppIcon(if (state.current && !state.playing) "pause.circle" else "play.circle", "播放${song.title}", tint = LocalGlassColors.current.secondaryContent, size = 22.dp)
    }
}

@Composable
private fun BrushCollectionRow(collection: MusicCollection, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(16.dp))
        .background(if (LocalTransparentBackgroundControls.current) Color.Transparent else LocalGlassColors.current.groupedBackground).clickable(onClick = onClick)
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
    pageActive: Boolean = true,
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
    var artistTab by remember(seed.platform, ref) { mutableStateOf("songs") }
    var encyclopedia by remember(seed.platform, ref) { mutableStateOf(false) }
    val albumScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val encyclopediaScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    NLBackHandler(enabled = encyclopedia && pageActive) { encyclopedia = false }
    if (encyclopedia) {
        LazyColumn(state = encyclopediaScroll, modifier = Modifier.fillMaxSize(), contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = appScrollFlingBehavior()) {
            item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_2d0329d5d572), collapse) }
            item {
                AppGroupedList {
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_0ff15760960b), onClick = { encyclopedia = false })
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_cfb624b8a25b), detail = artistName)
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_524e757c92fc), detail = profile?.songs?.toString() ?: "未提供")
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_daa7c51c6e69), detail = profile?.albums?.toString() ?: "未提供")
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_4032a00e50c8), detail = profile?.fans?.toString() ?: "未提供")
                    DetailDescription("基本资料", profile?.facts.orEmpty())
                    DetailDescription("歌手介绍", profile?.intro.orEmpty().ifBlank { if (profileFailed) "资料加载失败" else "平台未提供" })
                }
            }
        }
        return
    }
    LazyColumn(state = if (artistTab == "songs") state else albumScroll, modifier = Modifier.fillMaxSize(), contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_cfb624b8a25b), collapse) }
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
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_2d0329d5d572), onClick = { encyclopedia = true }, trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_7a1d48afaf52), subtitle = note, enabled = songs.isNotEmpty(),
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
        item {
            AppWrappingChoices(listOf("songs" to "歌曲", "albums" to "音乐"), artistTab,
                onSelected = { artistTab = it }, modifier = Modifier.fillMaxWidth())
        }
        if (artistTab == "albums") {
            item { SectionHeader(androidx.compose.ui.res.stringResource(R.string.ui_audit_a09ce0bd5b66)) }
            items(displayedAlbums.distinctBy { "${it.platform.key}:${it.id}" }, key = { "album:${it.platform.key}:${it.id}" }) { album ->
                AppGroupedList {
                    AppListRow(album.name, subtitle = album.artist, showTopSeparator = false,
                        leading = { Artwork(album.cover, album.platform, album.name, Modifier.size(44.dp)) }, onClick = { onAlbum(album) })
                }
            }
            if (loadingAlbums) item { LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_album)) }
            if (albumMore && !loadingAlbums) item { AppButton(onClick = { albumPage++ }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_b731aa8c5ab4)) } }
            if (albumsFailed) item { AppButton(onClick = { retry++ }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_retry_album)) } }
        }
        if (artistTab == "songs") {
        item { SectionHeader(androidx.compose.ui.res.stringResource(R.string.localized_e470074a673c)) }
        items(songs.distinctBy { it.libraryKey }, key = { it.libraryKey }) { song ->
            SongRow(song, user, { player.setQueue(songs); onSong(it) }, player = player)
        }
        if (loading) item { LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_tracks)) }
        if (failed || profileFailed || albumsFailed) item { AppButton(onClick = { retry++ }, enabled = !loading && !saving) { Text(androidx.compose.ui.res.stringResource(R.string.ui_retry_details)) } }
        if (more && !loading && !failed) item { AppButton(onClick = { page++ }, enabled = !saving) { Text(androidx.compose.ui.res.stringResource(R.string.localized_27a18de4256b)) } }
        }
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
        verticalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_9e070772b185), collapse) }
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
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_d9bcf3883aa7), enabled = songs.isNotEmpty(), onClick = { player.setQueue(songs); songs.firstOrNull()?.let(onSong) })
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
        if (loading) item { LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_album_details)) }
        if (!loading && result == null) item { AppButton(onClick = { retry++ }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_retry)) } }
        item { SectionHeader(androidx.compose.ui.res.stringResource(R.string.ui_audit_29e2d4d46346)) }
        items(songs.distinctBy { it.libraryKey }, key = { it.libraryKey }) { song ->
            SongRow(song, user, { player.setQueue(songs); onSong(it) }, player = player)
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
