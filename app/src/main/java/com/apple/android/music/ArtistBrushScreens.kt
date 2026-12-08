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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
    pageActive: Boolean = true,
    onPagerMoving: (Boolean) -> Unit = {},
) {
    var source by rememberSaveable { mutableStateOf(BrushSource.DAILY.key) }
    var coverStyle by rememberSaveable { mutableStateOf("blur") }
    var platform by rememberSaveable { mutableStateOf(Platform.NETEASE) }
    var chosen by remember { mutableStateOf<MusicCollection?>(null) }
    var sort by rememberSaveable(platform) { mutableStateOf(platform.availableSorts().firstOrNull() ?: SortType.HOT) }
    var availableCollections by remember(platform, sort) { mutableStateOf(ResultPage<MusicCollection>(emptyList(), "", false)) }
    var collectionsLoading by remember { mutableStateOf(false) }
    var modeDialog by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var feed by remember { mutableStateOf(ResultPage<MusicTrack>(emptyList(), "", false)) }
    var loading by remember { mutableStateOf(true) }
    val cookie = when {
        source == BrushSource.QISHUI.key || platform == Platform.QISHUI -> MusicAccountVault.qishuiSession()
        platform == Platform.NETEASE -> vault.sessionCookie(MusicAccountProvider.NETEASE)
        platform == Platform.QQ -> vault.accounts().firstOrNull {
            it.provider == MusicAccountProvider.QQ && it.enabled && it.neteaseProfile != null
        }?.let { vault.sessionCookie(MusicAccountProvider.QQ) }
        else -> null
    }
    val accountKey = cookie?.hashCode() ?: 0
    val foreground = MusicRuntime.isForeground
    val scope = rememberCoroutineScope()
    val feedback = rememberTapFeedback()
    val sourceKey = "${source}:${platform.key}:${chosen?.id.orEmpty()}:${refresh}:${accountKey}"
    LaunchedEffect(sourceKey, pageActive, foreground) {
        if (!pageActive || !foreground) return@LaunchedEffect
        loading = true
        feed = ResultPage(emptyList(), "", false)
        try {
            feed = when (source) {
                BrushSource.DAILY.key -> MusicApi.dailyRecommendations(platform, force = refresh > 0,
                    accountCookie = cookie)
                BrushSource.SAVED.key, BrushSource.PLATFORM.key -> chosen?.let {
                    MusicApi.tracks(it, force = refresh > 0, priority = true)
                } ?: ResultPage(emptyList(), "请先选择歌单", false)
                BrushSource.QISHUI.key -> MusicApi.dailyRecommendations(Platform.QISHUI, force = refresh > 0, accountCookie = cookie)
                else -> ResultPage(emptyList(), "请选择刷歌来源", false)
            }
        } finally { loading = false }
    }
    LaunchedEffect(modeDialog, source, platform, sort, foreground) {
        if (modeDialog && source == BrushSource.PLATFORM.key && foreground) {
            collectionsLoading = true
            try { availableCollections = MusicApi.playlists(platform, sort, 1) }
            finally { collectionsLoading = false }
        }
    }
    val tracks = feed.items
    androidx.compose.runtime.key(sourceKey, tracks.map { "${it.platform.key}:${it.id}" }) {
        val pager = rememberPagerState(pageCount = { tracks.size.coerceAtLeast(1) })
        val reportPagerMotion by rememberUpdatedState(onPagerMoving)
        LaunchedEffect(pager, pageActive, foreground) {
            if (!pageActive || !foreground) return@LaunchedEffect
            try {
                snapshotFlow { pager.isScrollInProgress }.collect { reportPagerMotion(it) }
            } finally { reportPagerMotion(false) }
        }
        val immersive = coverStyle == "blur" && tracks.isNotEmpty()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val currentSong = tracks.getOrNull(pager.currentPage)
            val bitmap = if (immersive && currentSong != null) {
                val cover = rememberArtworkSource(currentSong.cover, currentSong)
                rememberArtworkBitmap(cover, currentSong, currentSong.title, thumbnailPx = 720)
            } else null
            val fallback = brushColorsFor(if (immersive) Color(0xFF171516) else LocalGlassColors.current.groupedBackground)
            val widthPx = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() }
            val heightPx = with(androidx.compose.ui.platform.LocalDensity.current) { maxHeight.toPx() }
            // Key the initial result to the cover as well as the dimensions. Never show a
            // previous track's sampled palette while the new cover is being decoded.
            val artworkColors = androidx.compose.runtime.key(bitmap, widthPx, heightPx, fallback) {
                val result by produceState(BrushArtworkColors(fallback, fallback), bitmap, widthPx, heightPx) {
                    if (bitmap != null) value = withContext(Dispatchers.Default) {
                        sampleBrushArtwork(bitmap, widthPx, heightPx)
                    }
                }
                result
            }
            // Coda DetailArtworkBackground: cover fills the page, while controls keep safe insets.
            if (immersive) BrushImmersiveBackdrop(bitmap, user.settings.brushBlurStrength)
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
                        modifier = Modifier.weight(1f), style = AppTypography.caption1,
                        color = if (immersive) artworkColors.top.surface else LocalGlassColors.current.secondaryContent,
                        textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    CompositionLocalProvider(LocalBrushControlColors provides artworkColors.top) {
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
                        LaunchedEffect(pager, active) {
                            if (!active) return@LaunchedEffect
                            if (player.queue.map { "${it.platform.key}:${it.id}" } !=
                                tracks.map { "${it.platform.key}:${it.id}" }) player.setQueue(tracks)
                            var first = true
                            snapshotFlow { pager.settledPage }.collect { index ->
                                val track = tracks.getOrNull(index) ?: return@collect
                                if (!first) feedback()
                                first = false
                                if (player.track?.sameSong(track) != true) player.requestTrack(track)
                            }
                        }
                        VerticalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f),
                            beyondViewportPageCount = 1,
                            key = { index -> "${tracks[index].platform.key}:${tracks[index].id}" }) { index ->
                            val track = tracks[index]
                            BrushHero(track, coverStyle,
                                playing = player.track?.sameSong(track) == true && player.playing,
                                onPlay = {
                                    if (player.track?.sameSong(track) == true) player.toggle()
                                    else player.requestTrack(track)
                                },
                                onNext = {
                                    if (index < tracks.lastIndex) scope.launch { pager.animateScrollToPage(index + 1) }
                                },
                                onFavorite = {
                                    if (user.isFavorite(track)) user.removeFavorite(track) else user.addFavorite(track)
                                },
                                favorite = user.isFavorite(track), controlColors = artworkColors.bottom)
                        }
                        Text("${pager.currentPage + 1} / ${tracks.size} · 上下滑动切歌",
                            Modifier.fillMaxWidth().padding(bottom = 4.dp), style = AppTypography.caption2,
                            textAlign = TextAlign.Center, color = if (immersive) Color.White.copy(alpha = .85f)
                            else LocalGlassColors.current.secondaryContent)
                        if (feed.note.isNotBlank()) Text(feed.note, style = AppTypography.caption2,
                            color = if (immersive) Color.White.copy(alpha = .85f) else LocalGlassColors.current.secondaryContent, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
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
    if (modeDialog) AppAlertDialog(onDismissRequest = { modeDialog = false }, title = "刷歌模式") {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppWrappingChoices(items = BrushSource.entries.map { it.key to it.label },
                selected = source, onSelected = { source = it; chosen = null }, modifier = Modifier.fillMaxWidth())
            AppWrappingChoices(items = listOf("blur" to "沉浸模糊", "cover" to "封面卡片"),
                selected = coverStyle, onSelected = { coverStyle = it }, modifier = Modifier.fillMaxWidth())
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
            if (source == BrushSource.DAILY.key || source == BrushSource.PLATFORM.key)
                PlatformSelector(platform) { platform = it; chosen = null }
            if (source == BrushSource.PLATFORM.key) {
                AppWrappingChoices(items = platform.availableSorts().map { it to it.label }, selected = sort,
                    onSelected = { sort = it; chosen = null }, modifier = Modifier.fillMaxWidth())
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
                            showTopSeparator = false, onClick = { chosen = item; modeDialog = false })
                    }
                }
            }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { modeDialog = false }) { Text("完成") }
        }
    }
}

@Composable
private fun BrushImmersiveBackdrop(bitmap: android.graphics.Bitmap?, blurStrength: Int) {
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) {
        (blurStrength.coerceIn(0, 100) * .4f).dp.toPx()
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF171516))) {
        val image = remember(bitmap) { bitmap?.asImageBitmap() }
        if (image != null) Image(image, contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                renderEffect = if (radius > 0f) BlurEffect(radius, radius, TileMode.Clamp) else null
            }, contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color(0x65000000), .35f to Color(0x08000000),
            .65f to Color(0x55000000), 1f to Color(0xE9000000))))
    }
}

@Composable
private fun BrushHero(
    song: MusicTrack,
    style: String,
    playing: Boolean,
    onPlay: () -> Unit,
    onNext: () -> Unit,
    onFavorite: () -> Unit,
    favorite: Boolean,
    controlColors: BrushControlColors,
) {
    BoxWithConstraints(Modifier.fillMaxSize()
        .then(if (style == "blur") Modifier else Modifier.clip(RoundedCornerShape(26.dp))
            .background(LocalGlassColors.current.groupedBackground))) {
        val width = maxWidth
        val height = maxHeight
        if (style == "blur") {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("正在刷歌", style = AppTypography.caption1, color = Color.White.copy(alpha = .72f))
                Spacer(Modifier.height(10.dp))
                Text(song.title, style = AppTypography.title2, fontWeight = FontWeight.Bold,
                    color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(song.artist, style = AppTypography.subheadline, color = Color.White.copy(alpha = .78f),
                    textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(24.dp))
                BrushControls(playing, favorite, onPlay, onNext, onFavorite, controlColors)
            }
        } else {
            Column(Modifier.fillMaxSize().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                val size = minOf((width - 40.dp).coerceAtLeast(64.dp), (height - 170.dp).coerceAtLeast(64.dp), 320.dp)
                Artwork(song.cover, song.platform, song.title,
                    Modifier.size(size).clip(RoundedCornerShape(22.dp)), track = song)
                Spacer(Modifier.height(18.dp))
                Text(song.title, style = AppTypography.title2, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, style = AppTypography.subheadline,
                    color = LocalGlassColors.current.secondaryContent,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(14.dp))
                BrushControls(playing, favorite, onPlay, onNext, onFavorite, controlColors)
            }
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
                    tint = if (favorite) colors.favorite else colors.content, size = 21.dp)
            }
            AppButton(onClick = onPlay, modifier = Modifier.weight(1f, fill = false),
                emphasis = GlassEmphasis.Prominent, size = GlasmioButtonSize.Large,
                sampleBackdrop = false) {
                AppIcon(if (playing) SfSymbol.PauseFilled else SfSymbol.PlayFilled,
                    if (playing) "暂停" else "播放", tint = colors.content, size = 18.dp)
                Spacer(Modifier.width(7.dp))
                Text(if (playing) "暂停" else "播放", modifier = Modifier.weight(1f, fill = false),
                    color = colors.content, softWrap = true, textAlign = TextAlign.Center)
            }
            AppIconButton(onClick = onNext, size = 48.dp, sampleBackdrop = false) {
                AppIcon("forward.end.fill", "下一首", tint = colors.content, size = 20.dp)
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
    seed: MusicTrack,
    state: LazyListState,
    padding: PaddingValues,
    collapse: () -> Float,
    player: AudioPlayer,
    onSong: (MusicTrack) -> Unit,
) {
    val artist = seed.artist.trim().ifBlank { "未知歌手" }
    var page by rememberSaveable(seed.platform, seed.id, artist) { mutableIntStateOf(1) }
    var songs by remember(seed.platform, seed.id, artist) { mutableStateOf(listOf(seed)) }
    var hasMore by remember(seed.platform, seed.id, artist) { mutableStateOf(true) }
    var loading by remember(seed.platform, seed.id, artist) { mutableStateOf(false) }
    var note by remember(seed.platform, seed.id, artist) { mutableStateOf("正在读取歌手作品…") }
    var retry by remember { mutableIntStateOf(0) }
    val albums = remember(songs) { songs.map { it.albumName }.filter(String::isNotBlank).distinct().take(8) }

    LaunchedEffect(seed.platform, seed.id, artist, page, retry) {
        if (loading) return@LaunchedEffect
        loading = true
        try {
            val result = MusicApi.search(seed.platform, artist, page)
            val normalized = artist.lowercase().filter(Char::isLetterOrDigit)
            val matches = result.items.filter { candidate ->
                val names = candidate.artist.split(Regex("[、,，/＆&;；|]+"))
                    .map { it.trim().lowercase().filter(Char::isLetterOrDigit) }
                normalized.isBlank() || candidate.artist.contains(artist, ignoreCase = true) ||
                    names.any { it == normalized || it.contains(normalized) || normalized.contains(it) }
            }
            songs = (songs + matches).distinctBy { "${it.platform.key}:${it.id}" }
            hasMore = result.hasMore && page < 100
            note = when {
                result.failed && songs.size == 1 -> result.note.ifBlank { "暂时无法读取歌手作品" }
                matches.isEmpty() && songs.size == 1 -> "平台搜索暂未返回其他歌曲，可查看原歌曲及其专辑信息"
                else -> "${songs.size} 首已加载 · ${seed.platform.title}"
            }
        } catch (error: Exception) {
            note = "读取歌手作品失败：${error.message.orEmpty().take(90)}"
        } finally { loading = false }
    }

    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { LargeTitle("歌手", collapse) }
        item {
            AppGroupedList {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(seed.cover, seed.platform, artist, Modifier.size(68.dp).clip(RoundedCornerShape(18.dp)), track = seed)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(artist, style = AppTypography.title2, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${seed.platform.title} · ${songs.size} 首已加载", style = AppTypography.caption1,
                            color = LocalGlassColors.current.secondaryContent)
                    }
                }
                AppListRow("播放已加载歌曲", subtitle = note, showTopSeparator = false,
                    onClick = { player.setQueue(songs); onSong(songs.first()) },
                    trailing = { AppIcon("play.fill", "播放", size = 17.dp) })
            }
        }
        item {
            AppGroupedList {
                AppListRow("歌手资料", subtitle = "来源：${seed.platform.title} · 专辑：${albums.size} 张", showTopSeparator = false)
                if (albums.isNotEmpty()) AppListRow("已收录专辑", subtitle = albums.joinToString("、"))
                AppListRow("来源歌曲", subtitle = "《${seed.title}》${seed.albumName.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()}")
            }
        }
        item { Text("歌曲", style = AppTypography.headline, fontWeight = FontWeight.SemiBold) }
        items(songs, key = { "${it.platform.key}:${it.id}" }) { song ->
            BrushSongRow(song, songs.indexOf(song) + 1, onClick = {
                player.setQueue(songs); onSong(song)
            })
        }
        if (loading) item { LoadingNote("正在读取第 ${page + 1} 页…") }
        if (hasMore && !loading) item {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { page++ }) { Text("加载更多歌曲") }
        }
        if (!hasMore && !loading && songs.size <= 1) item {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { retry++ }) { Text("重试读取") }
        }
    }
}
