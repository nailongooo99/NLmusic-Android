package com.apple.android.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.Backdrop
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.tanh

private fun platformAccent(p: Platform): Color = when (p) {
    Platform.QQ -> Color(0xFF4CBF9A)
    Platform.NETEASE -> Color(0xFFDF5067)
    Platform.KUGOU -> Color(0xFF3F96D7)
    Platform.KUWO -> Color(0xFFEFAC45)
    Platform.MIGU -> Color(0xFFDF4C8B)
}

/** Bounded thumbnail decoding + 24 MiB in-memory cache. No external image/UI library. */
internal object ArtworkCache {
    fun clearMemory() { images.evictAll() }
    private val slots = Semaphore(4) // Image requests cannot monopolize Dispatchers.IO.
    private val failures = mutableMapOf<String, Long>()
    val images = object: LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    suspend fun coverFor(song: MusicTrack): String = slots.withPermit {
        MusicCatalogAdapters.resolveSongCover(song)
    }
    suspend fun load(url: String): Bitmap? = slots.withPermit {
        if (!url.startsWith("https://") || url.length > 2048) return@withPermit null
        synchronized(images) { images.get(url)?.let { return@withPermit it } }
        val context = MusicRuntime.appContext ?: return@withPermit null
        val disk = withContext(Dispatchers.IO) { MusicResourceCache.read(context, "artworks", url) }
        if (disk != null) {
            // Reuse the same bounded decode path as a downloaded cover; a tiny JPEG
            // may still advertise a 6000x6000 bitmap, especially from external CDNs.
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(disk, 0, disk.size, options)
            var sample = 1
            while (options.outWidth / sample > 360 || options.outHeight / sample > 360) sample *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = sample
            val saved = if (options.outWidth > 0 && options.outHeight > 0)
                BitmapFactory.decodeByteArray(disk, 0, disk.size, options) else null
            if (saved != null) {
                synchronized(images) { images.put(url, saved) }
                return@withPermit saved
            }
        }
        synchronized(failures) {
            if (System.currentTimeMillis() < (failures[url] ?: 0L)) return@withPermit null
        }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000; readTimeout = 8000; instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299 ||
                (conn.contentType?.contains("image", ignoreCase = true) == false)) return@withPermit null
            val bytes = conn.inputStream.use { it.readNBytes(1500001) }
            if (bytes.size > 1500000) return@withPermit null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return@withPermit null
            var sample = 1
            while (options.outWidth / sample > 360 || options.outHeight / sample > 360) sample *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = sample
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also {
                synchronized(images) { images.put(url, it) }
                MusicResourceCache.write(context, "artworks", url, bytes)
            }
        } catch (_: Exception) { null }
        finally {
            conn.disconnect()
            // A source that repeatedly returns HTML / 403 must not retry on every scroll.
            synchronized(failures) {
                if (images.get(url) == null) {
                    if (failures.size > 500) failures.clear()
                    failures[url] = System.currentTimeMillis() + 5 * 60_000L
                }
            }
        }
    }
}

@Composable
internal fun rememberArtworkBitmap(url: String, track: MusicTrack? = null): Bitmap? {
    val resolvedUrl by produceState(url, url, track?.id, track?.platform) {
        value = url
        value = if (url.isBlank() && track != null) withContext(Dispatchers.IO) {
            ArtworkCache.coverFor(track)
        } else url
    }
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, resolvedUrl, track?.id, track?.platform, track?.playableUri) {
        value = null
        value = withContext(Dispatchers.IO) {
            when {
                track?.playableUri?.startsWith("content://") == true ->
                    LocalArtwork.load(context.applicationContext, track.playableUri)
                resolvedUrl.isNotBlank() -> ArtworkCache.load(resolvedUrl) ?: track?.let { song ->
                    // When the platform returned a stale cover, try LX's album metadata
                    // route once before displaying the original Glasmio fallback.
                    val alternate = ArtworkCache.coverFor(song.copy(cover = ""))
                    if (alternate.isNotBlank() && alternate != resolvedUrl)
                        ArtworkCache.load(alternate) else null
                }
                else -> null
            }
        }
    }
    return bitmap
}

@Composable
internal fun Artwork(
    url: String, platform: Platform, fallback: String,
    modifier: Modifier = Modifier, circular: Boolean = false, track: MusicTrack? = null
) {
    val bitmap = rememberArtworkBitmap(url, track)
    val shape = if (circular) CircleShape else RoundedCornerShape(12.dp)
    Box(modifier.clip(shape).background(Brush.linearGradient(
        listOf(platformAccent(platform), platformAccent(platform).copy(alpha = 0.64f), Color(0xFFEBC88B))
    )), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(bitmap!!.asImageBitmap(), contentDescription = fallback,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            SfIcon(SfSymbol.MusicNote, null, tint = Color.White, size = if (circular) 20.dp else 34.dp)
        }
    }
}

/** Consistent outline/filled hearts without depending on optional SF Pro font assets. */
@Composable
private fun FavoriteButton(song: MusicTrack, user: UserData) {
    val selected = user.isFavorite(song)
    // CompositionLocal values must be obtained in composition, never inside DrawScope.
    val outlineColor = LocalGlassColors.current.content
    GlasmioIconButton(onClick = { user.addFavorite(song) }) {
        Canvas(Modifier.size(22.dp)) {
            val sx = size.width / 24f
            val sy = size.height / 24f
            val p = Path().apply {
                moveTo(12f * sx, 21f * sy)
                cubicTo(10f*sx, 19.6f*sy, 2f*sx, 13.7f*sy, 2f*sx, 8.5f*sy)
                cubicTo(2f*sx, 2.2f*sy, 9.5f*sx, 1f*sy, 12f*sx, 5.6f*sy)
                cubicTo(14.5f*sx, 1f*sy, 22f*sx, 2.2f*sy, 22f*sx, 8.5f*sy)
                cubicTo(22f*sx, 13.7f*sy, 14f*sx, 19.6f*sy, 12f*sx, 21f*sy)
                close()
            }
            val color = if (selected) Color(0xFFEA394B) else outlineColor
            if (selected) drawPath(p, color)
            else drawPath(p, color, style = Stroke(width = 1.9.dp.toPx(),
                cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** One virtualized row = one Glasmio grouped cell; never eagerly compose 300 songs. */
@Composable
private fun SongRow(song: MusicTrack, user: UserData, onSong: (MusicTrack) -> Unit,
                    favorite: Boolean = true, onRemove: (() -> Unit)? = null) {
    // Match the uploaded Glasmio IosLists grouped row (68dp / 16dp spacing),
    // but render a rich subtitle so the source prefix can really be bold.
    val badge = when {
        song.playableUri.startsWith("content://") -> "本地"
        song.platform == Platform.QQ -> "QQ"
        song.platform == Platform.NETEASE -> "网易云"
        song.platform == Platform.KUGOU -> "酷狗"
        song.platform == Platform.KUWO -> "酷我"
        else -> "咪咕"
    }
    val colors = LocalGlassColors.current
    Row(Modifier.fillMaxWidth().height(68.dp)
        .glasmioGroupedListBackground()
        .clickable { onSong(song) }
        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(song.cover, song.platform, song.title, Modifier.size(48.dp), track = song)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = IosTypography.body, color = colors.content,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.content)) {
                    append(badge)
                }
                append("  ")
                append(song.artist.ifBlank { "未知歌手" })
            }, style = IosTypography.subheadline, color = colors.secondaryContent,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onRemove != null) {
            GlasmioIconButton(onClick = onRemove, size = 44.dp) {
                SfIcon("trash", "删除 ${song.title}", tint = colors.secondaryContent, size = 19.dp)
            }
        } else if (favorite) FavoriteButton(song, user)
    }
}

@Composable
fun PlatformSelector(selected: Platform, onSelect: (Platform) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    Box {
        GlasmioIconButton(onClick = { menu = true },
            modifier = Modifier.onGloballyPositioned { anchor = it.boundsInWindow() }) {
            Artwork(selected.logoUrl, selected, selected.title, Modifier.size(28.dp), circular = true)
        }
        if (menu) {
            GlasmioCascadingMenu(
                anchorBounds = anchor,
                items = Platform.entries.map { platform ->
                    GlasmioCascadingMenuItem(
                        title = platform.title,
                        icon = { Artwork(platform.logoUrl, platform, platform.title,
                            Modifier.size(24.dp), circular = true) },
                        onClick = { onSelect(platform); menu = false }
                    )
                },
                title = "音乐平台",
                expandedDescription = "选择平台来源",
                collapsedDescription = "收起平台菜单",
                onDismiss = { menu = false },
            )
        }
    }
}

@Composable
private fun GlasmioCascadeChoiceRow(
    title: String, value: String, choices: List<String>,
    showTopSeparator: Boolean = true, onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    GlasmioListRow(title, detail = value, showTopSeparator = showTopSeparator,
        modifier = Modifier.onGloballyPositioned { anchor = it.boundsInWindow() },
        onClick = { open = true },
        trailing = { SfIcon("chevron.up.chevron.down", "展开选项", size = 15.dp,
            tint = LocalGlassColors.current.secondaryContent) })
    if (open) {
        GlasmioCascadingMenu(
            anchorBounds = anchor,
            items = choices.map { choice -> GlasmioCascadingMenuItem(
                title = choice,
                icon = {
                    if (choice == value) SfIcon("checkmark", "已选择", size = 17.dp)
                    else Spacer(Modifier.size(17.dp))
                },
                onClick = { onSelect(choice); open = false },
            ) },
            title = title,
            expandedDescription = "选择$title",
            collapsedDescription = "收起${title}选项",
            onDismiss = { open = false },
        )
    }
}

/** Literal implementation of the sample's threshold-driven large-title treatment. */
@Composable
internal fun LargeTitle(title: String, collapse: Float, onBoundsChanged: ((Rect) -> Unit)? = null) {
    // Blurring a scrolling title creates an off-screen GPU layer every frame.
    // The original effect remains available when experimental glass is opted in.
    val blurEffect = if (LocalGlassAppearance.current.usesRefraction) Modifier.blur(6.dp * collapse)
        else Modifier
    var textLayout by remember(title) { mutableStateOf<TextLayoutResult?>(null) }
    Text(title, style = IosTypography.largeTitle, fontWeight = FontWeight.Bold,
        onTextLayout = { textLayout = it },
        modifier = Modifier.fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                val layout = textLayout
                if (onBoundsChanged != null && layout != null && title.isNotEmpty()) {
                    var left = Float.POSITIVE_INFINITY
                    var top = Float.POSITIVE_INFINITY
                    var right = Float.NEGATIVE_INFINITY
                    var bottom = Float.NEGATIVE_INFINITY
                    for (index in title.indices) {
                        val glyph = layout.getBoundingBox(index)
                        left = minOf(left, glyph.left); top = minOf(top, glyph.top)
                        right = maxOf(right, glyph.right); bottom = maxOf(bottom, glyph.bottom)
                    }
                    onBoundsChanged(Rect(coordinates.localToRoot(Offset(left, top)),
                        coordinates.localToRoot(Offset(right, bottom))))
                }
            }
            .graphicsLayer {
                alpha = 1f - collapse
                scaleX = 1f - 0.04f * collapse
                scaleY = scaleX
            }.then(blurEffect)
            .offset(y = (-10).dp)
            .padding(horizontal = 4.dp, vertical = 6.dp))
}

@Composable
private fun SectionHeader(title: String, detail: String = "") {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp)) {
        Text(title, style = IosTypography.title2, fontWeight = FontWeight.SemiBold)
        if (detail.isNotBlank()) Text(detail, style = IosTypography.subheadline,
            color = LocalGlassColors.current.secondaryContent)
    }
}

@Composable
private fun InfoNote(message: String) {
    if (message.isNotBlank()) {
        GlasmioCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                SfIcon(SfSymbol.InfoCircle, null, tint = LocalGlassColors.current.secondaryContent,
                    size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text(message, style = IosTypography.subheadline,
                    color = LocalGlassColors.current.secondaryContent)
            }
        }
    }
}

/**
 * First-frame-only content shell. Its materials, corner radii and layout cells use the
 * bundled Glasmio theme rather than an unrelated loading UI. Static placeholders avoid
 * running shimmer or cover decodes while the page transition is settling.
 */
@Composable
internal fun PageSkeleton(
    title: String, cards: Boolean, columns: Int,
    padding: PaddingValues, collapse: Float, onHomeTitleBounds: ((Rect) -> Unit)? = null,
) {
    val colors = LocalGlassColors.current
    val ink = colors.secondaryContent.copy(alpha = if (colors.isDark) 0.28f else 0.17f)
    val shape = RoundedCornerShape(9.dp)
    LazyColumn(
        modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding,
        userScrollEnabled = false,
        verticalArrangement = Arrangement.spacedBy(if (cards) 12.dp else 9.dp),
    ) {
        item(key = "skeleton-title") { LargeTitle(title, collapse, onBoundsChanged = if (title == "首页") onHomeTitleBounds else null) }
        item(key = "skeleton-section") {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).width(116.dp).height(22.dp)
                .clip(shape).background(ink))
        }
        if (cards) {
            items(3, key = { "skeleton-cards-$it" }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(columns.coerceIn(2, 4)) {
                        GlasmioCard(Modifier.weight(1f)) {
                            Column(Modifier.fillMaxWidth().padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(ink))
                                Box(Modifier.fillMaxWidth(.85f).height(12.dp).clip(shape).background(ink))
                                Box(Modifier.fillMaxWidth(.55f).height(12.dp).clip(shape).background(ink))
                            }
                        }
                    }
                }
            }
        } else {
            items(6, key = { "skeleton-row-$it" }) {
                GlasmioCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().height(68.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).clip(shape).background(ink))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Box(Modifier.fillMaxWidth(.72f).height(15.dp).clip(shape).background(ink))
                            Box(Modifier.fillMaxWidth(.45f).height(11.dp).clip(shape).background(ink))
                        }
                    }
                }
            }
        }
    }
}

/** The settings entry and search-page trash icon share one destructive confirmation. */
@Composable
private fun ConfirmClearSearchHistory(user: UserData, onDismiss: () -> Unit) {
    GlasmioAlertDialog(onDismissRequest = onDismiss, title = "清空搜索历史？",
        message = "将永久删除 ${user.searches.size} 条搜索历史记录，且无法恢复。") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlasmioAlertButton(text = "取消", onClick = onDismiss,
                role = GlasmioAlertButtonRole.Cancel, modifier = Modifier.weight(1f))
            GlasmioAlertButton(text = "确认清空", onClick = {
                user.clearSearches()
                onDismiss()
            }, role = GlasmioAlertButtonRole.Destructive, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CollectionCard(card: MusicCollection, onClick: () -> Unit, modifier: Modifier,
                           saved: Boolean, onSave: (MusicCollection) -> Unit) {
    GlasmioCard(modifier = modifier, onClick = onClick) {
        Box(Modifier.fillMaxWidth().padding(5.dp)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Artwork(card.cover, card.platform, card.name, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(card.name, modifier = Modifier.fillMaxWidth(), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, minLines = 2, style = IosTypography.caption1)
                if (card.subtitle.isNotBlank()) {
                    Text(card.subtitle, style = IosTypography.caption2, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = LocalGlassColors.current.secondaryContent)
                }
            }
            GlasmioIconButton(onClick = { onSave(card) },
                modifier = Modifier.align(Alignment.TopEnd).padding(3.dp), size = 34.dp) {
                SfIcon(if (saved) "heart.fill" else "heart", "${if (saved) "取消收藏" else "收藏"}${if (card.kind == CollectionKind.BOARD) "排行榜" else "歌单"}",
                    size = 19.dp, tint = if (saved) Color(0xFFEA394B) else LocalGlassColors.current.content)
            }
        }
    }
}

private fun LazyListScope.collectionGrid(
    keyPrefix: String, cards: List<MusicCollection>, columns: Int,
    isSaved: (MusicCollection) -> Boolean, onSave: (MusicCollection) -> Unit,
    onOpen: (MusicCollection) -> Unit,
) {
    val rows = cards.chunked(columns.coerceIn(2, 4))
    items(rows.size, key = { i -> "$keyPrefix-$i" }) { i ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            rows[i].forEach { card ->
                CollectionCard(card, { onOpen(card) }, Modifier.weight(1f), isSaved(card), onSave)
            }
            repeat(columns.coerceIn(2, 4) - rows[i].size) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun HomeScreen(
    charts: ResultPage<MusicCollection>, featured: ResultPage<MusicCollection>, loading: Boolean,
    state: LazyListState, padding: PaddingValues, collapse: Float, columns: Int,
    daily: ResultPage<MusicTrack>, dailyLoading: Boolean, currentTrack: MusicTrack?, playing: Boolean,
    onDailyPlay: (List<MusicTrack>, Int) -> Unit, onDailyRetry: () -> Unit,
    onHomeTitleBounds: ((Rect) -> Unit)? = null,
    chartPage: Int, onChartPage: (Int) -> Unit,
    featuredPage: Int, onFeaturedPrev: () -> Unit, onFeaturedNext: () -> Unit,
    isSaved: (MusicCollection) -> Boolean, onSave: (MusicCollection) -> Unit,
    onOpen: (MusicCollection) -> Unit, onLists: () -> Unit,
    loadingMoreFeatured: Boolean,
) {
    // Only nine cards of each category enter the Glasmio lazy grid on a page.
    // The next featured API batch is fetched when the next nine are not yet cached.
    val chartPages = ((charts.items.size + 8) / 9).coerceAtLeast(1)
    val currentChartPage = chartPage.coerceIn(1, chartPages)
    val currentFeaturedPage = featuredPage.coerceAtLeast(1)
    val chartCards = charts.items.drop((currentChartPage - 1) * 9).take(9)
    val featuredCards = featured.items.drop((currentFeaturedPage - 1) * 9).take(9)
    val hasMoreFeatured = featured.items.size > currentFeaturedPage * 9 || featured.hasMore
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "title") { LargeTitle("首页", collapse, onBoundsChanged = onHomeTitleBounds) }
        item(key = "daily-recommendations") {
            DailyRecommendationHero(daily, dailyLoading, currentTrack, playing, onDailyPlay, onDailyRetry)
        }
        item(key = "board-heading") { SectionHeader("音乐排行榜") }
        if (charts.note.isNotBlank()) item(key = "board-note") { InfoNote(charts.note) }
        collectionGrid("charts-$currentChartPage-$columns", chartCards, columns, isSaved, onSave, onOpen)
        if (charts.items.isNotEmpty()) item(key = "board-pagination") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                GlasmioButton(onClick = { onChartPage(currentChartPage - 1) },
                    enabled = currentChartPage > 1, size = GlasmioButtonSize.Small) { Text("上一页") }
                Text("第 $currentChartPage / $chartPages 页", style = IosTypography.subheadline)
                GlasmioButton(onClick = { onChartPage(currentChartPage + 1) },
                    enabled = currentChartPage < chartPages, size = GlasmioButtonSize.Small) { Text("下一页") }
            }
        }
        item(key = "featured-heading") { SectionHeader("热门歌单") }
        if (featured.note.isNotBlank()) item(key = "featured-note") { InfoNote(featured.note) }
        if (featured.items.isEmpty()) {
            item(key = "featured-empty") {
                GlasmioCard(Modifier.fillMaxWidth(), onClick = onLists) {
                    Text(if (loading) "正在加载热门歌单…" else "歌单不可用，点击前往歌单页",
                        Modifier.padding(20.dp), style = IosTypography.subheadline)
                }
            }
        } else {
            collectionGrid("featured-$currentFeaturedPage-$columns", featuredCards, columns, isSaved, onSave, onOpen)
            item(key = "featured-pagination") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    GlasmioButton(onClick = onFeaturedPrev,
                        enabled = currentFeaturedPage > 1 && !loadingMoreFeatured,
                        size = GlasmioButtonSize.Small) { Text("上一页") }
                    Text("第 $currentFeaturedPage 页", style = IosTypography.subheadline)
                    GlasmioButton(onClick = onFeaturedNext,
                        enabled = hasMoreFeatured && !loadingMoreFeatured,
                        size = GlasmioButtonSize.Small) {
                        Text(if (loadingMoreFeatured) "加载中…" else "下一页")
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyRecommendationHero(
    page: ResultPage<MusicTrack>, loading: Boolean, currentTrack: MusicTrack?, playing: Boolean,
    onPlay: (List<MusicTrack>, Int) -> Unit, onRetry: () -> Unit,
) {
    val tracks = page.items
    var selectedId by remember { mutableStateOf<String?>(null) }
    val selectedIndex = tracks.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 } ?: 0
    val selected = tracks.getOrNull(selectedIndex)
    LaunchedEffect(selected?.platform, selected?.id) { selectedId = selected?.let { "${it.platform.key}:${it.id}" } }
    val isSelectedPlaying = selected != null && currentTrack?.sameSong(selected) == true && playing
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("每日推荐", style = IosTypography.title2, fontWeight = FontWeight.SemiBold)
                Text("网易云新歌 · 可用奶龙音乐音源播放", style = IosTypography.caption1,
                    color = LocalGlassColors.current.secondaryContent)
            }
            GlasmioButton(onClick = { if (tracks.isNotEmpty()) onPlay(tracks, 0) },
                enabled = tracks.isNotEmpty(), size = GlasmioButtonSize.Small) {
                SfIcon(SfSymbol.PlayFilled, "播放全部", size = 15.dp)
                Spacer(Modifier.width(5.dp))
                Text("播放全部")
            }
        }
        when {
            tracks.isNotEmpty() -> {
                key(tracks.map { "${it.platform.key}:${it.id}" }) {
                    RecommendationCoverFlow(tracks, selectedIndex,
                        onSelect = { index -> selectedId = "${tracks[index].platform.key}:${tracks[index].id}" },
                        showRecord = isSelectedPlaying,
                        onPlay = { if (selected != null) onPlay(tracks, selectedIndex) })
                }
                selected?.let { song ->
                    Crossfade(song, animationSpec = tween(220), label = "daily recommendation caption") { shown ->
                        Column(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(shown.title, style = IosTypography.headline, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(shown.artist.ifBlank { "未知歌手" }, style = IosTypography.caption1,
                                color = LocalGlassColors.current.secondaryContent,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (page.note.isNotBlank()) Text(page.note, Modifier.fillMaxWidth().padding(top = 5.dp),
                    style = IosTypography.caption2, color = LocalGlassColors.current.secondaryContent,
                    textAlign = TextAlign.Center)
            }
            loading -> RecommendationLoadingDeck()
            else -> GlasmioGroupedList {
                GlasmioListRow("每日推荐暂不可用", subtitle = page.note.ifBlank { "检查网络后重试" },
                    showTopSeparator = false, onClick = onRetry,
                    trailing = { SfIcon("arrow.clockwise", "重新加载", size = 17.dp) })
            }
        }
    }
}

@Composable
private fun RecommendationLoadingDeck() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val coverSize = (maxWidth / 2.38f).coerceIn(128.dp, 184.dp)
            Row(Modifier.fillMaxWidth().height(coverSize + 34.dp), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                repeat(3) { index ->
                    Box(Modifier.size(coverSize * if (index == 1) 1f else .78f)
                        .offset(x = ((index - 1) * 52).dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LocalGlassColors.current.separator.copy(alpha = .48f)))
                }
            }
        }
        Text("正在读取每日推荐…", style = IosTypography.caption1,
            color = LocalGlassColors.current.secondaryContent)
    }
}

@Composable
private fun RecommendationCoverFlow(
    tracks: List<MusicTrack>, selected: Int, onSelect: (Int) -> Unit,
    showRecord: Boolean, onPlay: () -> Unit,
) {
    val select by rememberUpdatedState(onSelect)
    val scope = rememberCoroutineScope()
    var targetPosition by remember { mutableFloatStateOf(selected.toFloat()) }
    val position = remember { Animatable(selected.toFloat()) }
    var release by remember { mutableIntStateOf(0) }
    var releaseVelocity by remember { mutableStateOf<Float?>(null) }
    var dragPosition by remember { mutableFloatStateOf(selected.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    val renderedPosition = remember { derivedStateOf { if (dragging) dragPosition else position.value } }
    val foreground = remember { derivedStateOf { renderedPosition.value.roundToInt() } }

    LaunchedEffect(selected, release) {
        val from = Math.floorMod(targetPosition.roundToInt(), tracks.size)
        val difference = selected - from
        val delta = when {
            difference > tracks.size / 2 -> difference - tracks.size
            difference < -tracks.size / 2 -> difference + tracks.size
            else -> difference
        }
        targetPosition += delta
        if (!dragging) {
            val velocity = releaseVelocity ?: position.velocity
            releaseVelocity = null
            position.animateTo(targetPosition,
                spring(dampingRatio = .94f, stiffness = 135f, visibilityThreshold = .001f),
                initialVelocity = velocity)
        }
    }
    val recordReveal by animateFloatAsState(if (showRecord) 1f else 0f,
        spring(dampingRatio = .94f, stiffness = 115f), label = "daily vinyl reveal")
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(showRecord, tracks.getOrNull(selected)?.id, MusicRuntime.isForeground) {
        if (!showRecord || !MusicRuntime.isForeground) return@LaunchedEffect
        while (true) {
            rotation.animateTo(rotation.value + 360f, tween(6_000, easing = LinearEasing))
            if (rotation.value > 720f) rotation.snapTo(rotation.value % 360f)
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().semantics {
        stateDescription = "第 ${selected + 1} 首，共 ${tracks.size} 首"
        customActions = listOf(
            CustomAccessibilityAction("上一首推荐") {
                if (tracks.size > 1) { onSelect(Math.floorMod(selected - 1, tracks.size)); true } else false
            },
            CustomAccessibilityAction("下一首推荐") {
                if (tracks.size > 1) { onSelect((selected + 1) % tracks.size); true } else false
            })
    }, contentAlignment = Alignment.Center) {
        val coverSize = (maxWidth / 2.38f).coerceIn(128.dp, 184.dp)
        val gestureDistance = coverSize * .65f
        val stage = Modifier.fillMaxWidth().height(coverSize + 34.dp)
            .pointerInput(tracks.map { "${it.platform.key}:${it.id}" }, gestureDistance) {
                var start = 0f
                var pulled = 0f
                var nearest = selected
                val velocityTracker = VelocityTracker()
                fun finish(cancelled: Boolean) {
                    val released = dragPosition
                    val velocity = if (cancelled || tracks.size <= 1) 0f else
                        -velocityTracker.calculateVelocity().x / gestureDistance.toPx()
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        position.snapTo(released)
                        targetPosition = released.roundToInt().toFloat()
                        if (!cancelled) {
                            targetPosition = (released + velocity * .12f)
                                .coerceIn(released - 1f, released + 1f).roundToInt().toFloat()
                            select(Math.floorMod(targetPosition.roundToInt(), tracks.size))
                        }
                        releaseVelocity = velocity
                        dragging = false
                        release++
                    }
                }
                detectHorizontalDragGestures(
                    onDragStart = {
                        start = renderedPosition.value; pulled = 0f; dragPosition = start; dragging = true
                        nearest = start.roundToInt(); velocityTracker.resetTracking()
                        scope.launch(start = CoroutineStart.UNDISPATCHED) { position.stop() }
                    },
                    onDragCancel = { finish(true) }, onDragEnd = { finish(false) },
                ) { change, amount ->
                    change.consume()
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    pulled += amount
                    if (tracks.size > 1) {
                        dragPosition = start - pulled / gestureDistance.toPx()
                        val next = dragPosition.roundToInt()
                        if (next != nearest) {
                            nearest = next
                            select(Math.floorMod(next, tracks.size))
                        }
                    }
                }
            }
        Box(stage, contentAlignment = Alignment.Center) {
            val visible = minOf(tracks.size, 7)
            val center = foreground.value
            for (slot in center - (visible - 1) / 2..center + visible / 2) key(slot) {
                val index = Math.floorMod(slot, tracks.size)
                Box(Modifier.size(coverSize).zIndex(10f - abs(slot - center)).graphicsLayer {
                    val relative = slot - renderedPosition.value
                    val depth = abs(relative)
                    val scale = exp(-depth * .20f)
                    translationX = tanh(relative * .70f) * coverSize.toPx() * .98f
                    translationY = (1f - scale) * coverSize.toPx() * .40f
                    scaleX = scale; scaleY = scale
                    rotationZ = tanh(relative * .55f) * 12f
                    alpha = (1f - (depth - 1f).coerceAtLeast(0f) * .14f).coerceIn(.35f, 1f)
                }) {
                    if (index == selected) RecordArtwork(tracks[index], Modifier.size(coverSize * .9f)
                        .align(Alignment.Center).graphicsLayer {
                            translationX = coverSize.toPx() * .52f * recordReveal
                            rotationZ = rotation.value
                        })
                    Artwork(tracks[index].cover, tracks[index].platform, tracks[index].title,
                        Modifier.fillMaxSize().clip(RoundedCornerShape(13.dp))
                            .clickable(role = Role.Button,
                                onClickLabel = if (index == selected) "播放推荐歌曲" else "浏览${tracks[index].title}") {
                                if (index == selected) onPlay() else onSelect(index)
                            }, track = tracks[index])
                }
            }
        }
    }
}

@Composable
private fun RecordArtwork(track: MusicTrack, modifier: Modifier = Modifier) {
    val accent = LocalGlassColors.current.accent
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2
            // Do not create a zero-radius RadialGradientShader during a measure transition.
            if (radius <= 0f || !radius.isFinite()) return@Canvas
            drawCircle(Brush.radialGradient(listOf(Color(0xFF3B3D41), Color(0xFF131416), Color(0xFF282A2E)), radius = radius))
            for (ring in 0..11) drawCircle(Color.White.copy(alpha = if (ring % 3 == 0) .13f else .045f),
                radius * (.44f + ring * .042f), style = Stroke(.8.dp.toPx()))
            drawArc(Color.White.copy(alpha = .16f), 210f, 48f, false,
                topLeft = Offset(radius * .16f, radius * .16f), size = size * .84f, style = Stroke(2.dp.toPx()))
            drawCircle(accent, radius * .26f)
            drawCircle(Color(0xFF101113), radius * .055f)
        }
        Artwork(track.cover, track.platform, track.title,
            Modifier.fillMaxSize(.27f), circular = true, track = track)
    }
}

@Composable
fun PlaylistScreen(
    platform: Platform, page: ResultPage<MusicCollection>, loading: Boolean,
    currentSort: SortType, onSort: (SortType) -> Unit,
    state: LazyListState, padding: PaddingValues, collapse: Float, columns: Int,
    isSaved: (MusicCollection) -> Boolean, onSave: (MusicCollection) -> Unit,
    onOpen: (MusicCollection) -> Unit, onLoadMore: () -> Unit, loadingMore: Boolean,
) {
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(key = "title") { LargeTitle("歌单", collapse) }
        item(key = "sort") {
            // Glasmio's original segmented-control API; it scrolls as one capsule.
            GlasmioSegmentedControl(items = platform.availableSorts().map { it to it.label },
                selected = currentSort, onSelected = onSort)
        }
        if (page.note.isNotBlank()) item(key = "note") { InfoNote(page.note) }
        if (loading) item(key = "busy") { Text("正在获取歌单…", style = IosTypography.subheadline) }
        if (page.items.isEmpty() && !loading && page.note.isBlank())
            item(key = "empty") { InfoNote("此筛选暂无歌单") }
        collectionGrid("playlist-${currentSort.name}-${columns}", page.items, columns, isSaved, onSave, onOpen)
        if (page.hasMore) item(key = "playlist-more") {
            GlasmioButton(modifier = Modifier.fillMaxWidth(), onClick = onLoadMore) {
                Text(if (loadingMore) "正在加载下一页…" else "加载更多歌单")
            }
        }
    }
}

@Composable
fun CollectionScreen(
    title: String, page: ResultPage<MusicTrack>,
    state: LazyListState, padding: PaddingValues, collapse: Float,
    onSong: (MusicTrack) -> Unit, user: UserData,
    saved: Boolean, onSave: (MusicCollection) -> Unit, collection: MusicCollection,
    onLoadMore: () -> Unit, loadingMore: Boolean,
) {
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item(key = "detail-title") { LargeTitle(title, collapse) }
        item(key = "detail-actions") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GlasmioIconButton(onClick = { onSave(collection) }, size = 44.dp) {
                    SfIcon(if (saved) "heart.fill" else "heart",
                        if (saved) "取消收藏" else "收藏到我的歌单", size = 20.dp,
                        tint = if (saved) Color(0xFFEA394B) else LocalGlassColors.current.content)
                }
            }
        }
        if (page.note.isNotBlank()) item(key = "detail-message") { InfoNote(page.note) }
        if (page.items.isNotEmpty()) item(key = "detail-header") { SectionHeader("歌曲列表", "${page.items.size} 首") }
        items(page.items, key = { "${it.platform.key}:${it.id}" }, contentType = { "song" }) { song ->
            SongRow(song, user, onSong)
        }
        if (page.hasMore) item(key = "detail-more") {
            GlasmioButton(modifier = Modifier.fillMaxWidth(), onClick = onLoadMore) {
                Text(if (loadingMore) "正在加载更多歌曲…" else "加载更多歌曲")
            }
        }
    }
}

@Composable
fun MineScreen(
    user: UserData, player: AudioPlayer,
    state: LazyListState, padding: PaddingValues, collapse: Float,
    onImport: () -> Unit, onSong: (MusicTrack) -> Unit,
    onOpenPlaylist: (MusicCollection) -> Unit,
    onRefreshPlaylist: (MusicCollection) -> Unit,
) {
    var actionsFor by remember { mutableStateOf<MusicCollection?>(null) }
    var renameFor by remember { mutableStateOf<MusicCollection?>(null) }
    var renameValue by remember { mutableStateOf("") }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item(key = "mine-title") { LargeTitle("我的", collapse) }
        item(key = "local-import") {
            GlasmioButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                SfIcon(SfSymbol.Download, "选择本地音频")
                Spacer(Modifier.width(9.dp))
                Text("导入本地音频（MP3 / FLAC 等）")
            }
        }
        item(key = "imported-heading") { SectionHeader("我的歌单", "${user.importedPlaylists.size} 个") }
        if (user.importedPlaylists.isEmpty()) item(key = "imported-empty") {
            InfoNote("收藏歌单或排行榜后，会显示在这里")
        }
        items(user.importedPlaylists, key = { "import:${it.platform.key}:${it.id}" }) { list ->
            GlasmioListRow(list.name, subtitle = list.subtitle,
                modifier = Modifier.glasmioGroupedListBackground().combinedClickable(
                    interactionSource = null, indication = null,
                    onClick = { onOpenPlaylist(list) }, onLongClick = { actionsFor = list }),
                showTopSeparator = false,
                leading = { Artwork(list.cover, list.platform, list.name, Modifier.size(48.dp)) },
                trailing = {
                    GlasmioIconButton(onClick = { user.deleteImportedPlaylist(list) }, size = 42.dp) {
                        SfIcon("trash", "移除歌单", size = 20.dp)
                    }
                })
        }
        item(key = "recent-heading") { SectionHeader("试听列表", "${user.recent.size} 首") }
        if (user.recent.isEmpty()) item(key = "recent-empty") { InfoNote("暂无试听记录") }
        items(user.recent, key = { "recent:${it.platform.key}:${it.id}" }, contentType = { "song" }) { song ->
            SongRow(song, user, onSong, favorite = false, onRemove = { user.removeRecent(song) })
        }
        item(key = "favorite-heading") { SectionHeader("我的收藏", "${user.favorites.size} 首") }
        if (user.favorites.isEmpty()) item(key = "favorite-empty") { InfoNote("暂无收藏歌曲") }
        items(user.favorites, key = { "fav:${it.platform.key}:${it.id}" }, contentType = { "song" }) { song ->
            SongRow(song, user, onSong, favorite = false, onRemove = { user.removeFavorite(song) })
        }
    }
    actionsFor?.let { item ->
        GlasmioAlertDialog(onDismissRequest = { actionsFor = null }, title = item.name,
            message = "长按歌单可以刷新歌曲内容或重命名。") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlasmioButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    actionsFor = null
                    onRefreshPlaylist(item)
                }) { Text("更新歌单内容") }
                GlasmioButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    renameFor = item
                    renameValue = item.name
                    actionsFor = null
                }) { Text("重命名") }
                GlasmioButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    user.deleteImportedPlaylist(item)
                    actionsFor = null
                }) { Text("移除") }
            }
        }
    }
    renameFor?.let { item ->
        GlasmioAlertDialog(onDismissRequest = { renameFor = null }, title = "重命名歌单") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlasmioTextField(value = renameValue, onValueChange = { renameValue = it.take(80) },
                    placeholder = "输入歌单名称")
                GlasmioButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    if (user.renameSavedCollection(item, renameValue)) renameFor = null
                }, enabled = renameValue.isNotBlank()) { Text("保存名称") }
            }
        }
    }
}

@Composable
fun SettingsScreen(user: UserData, state: LazyListState, padding: PaddingValues, collapse: Float,
                   onAnnouncement: () -> Unit, onBackup: () -> Unit,
                   onStorage: () -> Unit, onAbout: () -> Unit) {
    var picker by remember { mutableStateOf<String?>(null) }
    var sourceDialog by remember { mutableStateOf(false) }
    var inputUrl by remember { mutableStateOf("") }
    var sourceError by remember { mutableStateOf("") }
    var scaleDraft by remember { mutableFloatStateOf(100f) }
    var bluetoothWarning by remember { mutableStateOf(false) }
    var clearHistoryConfirmation by remember { mutableStateOf(false) }
    var safeRecoveryMessage by remember { mutableStateOf("") }
    val context = LocalContext.current
    val s = user.settings
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { LargeTitle("设置", collapse) }
        item { GlasmioPreferenceGroupTitle("公告") }
        item {
            GlasmioGroupedList {
                GlasmioListRow("公告",
                    showTopSeparator = false, onClick = onAnnouncement,
                    leading = { SfIcon("megaphone", "公告") },
                    trailing = { SfIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item { GlasmioPreferenceGroupTitle("主题设置") }
        item {
            GlasmioGroupedList {
                GlasmioCascadeChoiceRow("主题颜色", s.theme, listOf("跟随系统", "亮色", "暗色"),
                    showTopSeparator = false) { user.updateSettings(user.settings.copy(theme = it)) }
                GlasmioCascadeChoiceRow("歌单／排行榜展示列数", s.columns.toString(), listOf("2", "3", "4")) {
                    user.updateSettings(user.settings.copy(columns = it.toInt()))
                }
                GlasmioListRow("全局界面缩放设置", detail = "${s.uiScalePercent}%",
                    onClick = { scaleDraft = s.uiScalePercent.toFloat(); picker = "scale" })
            }
        }
        item { GlasmioPreferenceGroupTitle("显示与兼容性") }
        item {
            GlasmioGroupedList {
                GlasmioSwitchPreference(title = { Text("液态玻璃折射（实验性）") },
                    checked = s.liquidGlassEnabled && !MusicRuntime.glassCompatibilityFallback &&
                        !MusicRuntime.startupCompatibilityFallback,
                    isEnabled = !MusicRuntime.startupCompatibilityFallback,
                    showTopSeparator = false,
                    onCheckedChange = {
                        if (!MusicRuntime.startupCompatibilityFallback)
                            user.updateSettings(s.copy(liquidGlassEnabled = it), retryGlass = it)
                    })
                if (MusicRuntime.startupCompatibilityFallback) {
                    InfoNote("上次首屏或开屏动画没有完成，已启用稳定启动模式：关闭自定义开屏动画和玻璃采样。不会自动重试，音乐数据不会被清除。")
                    GlasmioListRow("下次启动重新尝试完整视觉效果",
                        detail = "确认运行稳定后手动恢复，不会立即启动动画",
                        onClick = {
                            val store = AndroidGlassStartupStore(context.getSharedPreferences(
                                "nailong_music_v1", Context.MODE_PRIVATE))
                            safeRecoveryMessage = if (AppStartupGuard.allowNextLaunch(store))
                                "已解除首屏保护锁。完全退出并重新打开应用后生效；可先保持系统简洁开屏。"
                            else "无法写入启动偏好，仍保持安全模式，请检查设备存储。"
                        })
                }
                if (MusicRuntime.glassCompatibilityFallback && !MusicRuntime.startupCompatibilityFallback && s.liquidGlassEnabled)
                    InfoNote("检测到上次液态玻璃运行可能异常退出，已自动切换 Glasmio 兼容材质，不会自动反复重试。需要时可通过上方开关手动重新开启。")
                if (safeRecoveryMessage.isNotBlank()) InfoNote(safeRecoveryMessage)
            }
        }
        item { GlasmioPreferenceGroupTitle("播放设置") }
        item {
            GlasmioGroupedList {
                GlasmioSwitchPreference(title = { Text("记住播放进度") },
                    checked = s.rememberProgress, showTopSeparator = false,
                    onCheckedChange = { user.updateSettings(s.copy(rememberProgress = it)) })
                GlasmioSwitchPreference(title = { Text("显示歌词翻译") },
                    description = "歌曲提供翻译时显示",
                    checked = s.lyricTranslation,
                    onCheckedChange = { user.updateSettings(s.copy(lyricTranslation = it)) })
                GlasmioSwitchPreference(title = { Text("显示歌词罗马音") },
                    description = "歌曲提供罗马音时显示（默认启用）",
                    checked = s.lyricRomanization,
                    onCheckedChange = { user.updateSettings(s.copy(lyricRomanization = it)) })
                GlasmioSwitchPreference(title = { Text("显示蓝牙歌词（完整）") },
                    description = "部分蓝牙设备/车机支持滚动歌词元数据；启用前请阅读安全提醒",
                    checked = s.bluetoothFullLyrics,
                    isEnabled = !bluetoothWarning,
                    onCheckedChange = { requested ->
                        if (requested && !s.bluetoothFullLyrics) bluetoothWarning = true
                        else if (!requested) user.updateSettings(user.settings.copy(bluetoothFullLyrics = false))
                    })
                GlasmioSwitchPreference(title = { Text("与其他应用同时播放") },
                    description = "默认启用；不主动抢占其他应用的音频焦点",
                    checked = s.simultaneousPlayback,
                    onCheckedChange = { user.updateSettings(user.settings.copy(simultaneousPlayback = it)) })
                GlasmioCascadeChoiceRow("优先播放音质", s.quality, listOf("FLAC", "320K", "128K"),
                    showTopSeparator = true) { user.updateSettings(user.settings.copy(quality = it)) }
            }
        }
        item { GlasmioPreferenceGroupTitle("启动动画") }
        item {
            GlasmioGroupedList {
                GlasmioCascadeChoiceRow("开屏动画效果", s.launchAnimation,
                    listOf("Nailong Music", "系统简洁"), showTopSeparator = false) {
                    user.updateSettings(user.settings.copy(launchAnimation = it))
                }
            }
        }
        item { GlasmioPreferenceGroupTitle("搜索设置") }
        item {
            GlasmioGroupedList {
                GlasmioSwitchPreference(title = { Text("显示热门搜索") },
                    checked = s.hotSearch,
                    showTopSeparator = false,
                    onCheckedChange = { user.updateSettings(s.copy(hotSearch = it)) })
                GlasmioSwitchPreference(title = { Text("显示历史搜索记录") },
                    checked = s.searchHistory,
                    onCheckedChange = { user.updateSettings(s.copy(searchHistory = it)) })
                GlasmioListRow("清空搜索历史", detail = "${user.searches.size} 条",
                    onClick = { clearHistoryConfirmation = true })
            }
        }
        item { GlasmioPreferenceGroupTitle("数据与软件") }
        item {
            GlasmioGroupedList {
                GlasmioListRow("备份管理", subtitle = "歌单、收藏与播放历史", showTopSeparator = false,
                    onClick = onBackup, leading = { SfIcon(SfSymbol.Cloud, null) },
                    trailing = { SfIcon("chevron.right", null, size = 14.dp) })
                GlasmioListRow("存储空间管理",
                    onClick = onStorage, leading = { SfIcon("externaldrive", null) },
                    trailing = { SfIcon("chevron.right", null, size = 14.dp) })
                GlasmioListRow("关于软件", detail = "1.0", onClick = onAbout,
                    leading = { SfIcon(SfSymbol.InfoCircle, null) },
                    trailing = { SfIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item { GlasmioPreferenceGroupTitle("音源管理") }
        item {
            GlasmioGroupedList {
                GlasmioListRow("用户自定义音源接口", detail = "${user.customScriptUrls.size} 条",
                    showTopSeparator = false, onClick = { sourceDialog = true })
            }
        }
    }
    if (clearHistoryConfirmation) ConfirmClearSearchHistory(user) { clearHistoryConfirmation = false }
    if (bluetoothWarning) {
        GlasmioAlertDialog(onDismissRequest = { bluetoothWarning = false },
            title = "开启完整蓝牙歌词前请确认",
            message = "警惕在驾驶途中观看歌词内容，一定要注意安全，避免出现意外事故！") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlasmioButton(onClick = {
                    bluetoothWarning = false
                    user.updateSettings(user.settings.copy(bluetoothFullLyrics = true))
                }, modifier = Modifier.fillMaxWidth()) { Text("我已了解风险，仍要启用") }
                GlasmioButton(onClick = { bluetoothWarning = false }, modifier = Modifier.fillMaxWidth()) {
                    Text("取消")
                }
            }
        }
    }
    if (picker == "scale") {
        GlasmioAlertDialog(onDismissRequest = { picker = null }, title = "全局界面缩放设置",
            message = "调整 Glasmio 的文本、卡片、按钮和列表尺寸；范围 60%—120%。") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("${scaleDraft.roundToInt()}%", style = IosTypography.title2)
                GlasmioSlider(value = ((scaleDraft - 60f) / 60f).coerceIn(0f, 1f),
                    onValueChange = { scaleDraft = (60f + it * 60f).roundToInt().toFloat() })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("60%", style = IosTypography.caption1)
                    Text("120%", style = IosTypography.caption1)
                }
                GlasmioButton(onClick = {
                    user.updateSettings(user.settings.copy(uiScalePercent = scaleDraft.roundToInt().coerceIn(60, 120)))
                    picker = null
                }, modifier = Modifier.fillMaxWidth()) { Text("应用缩放") }
            }
        }
    }
    if (sourceDialog) {
        GlasmioAlertDialog(onDismissRequest = { sourceDialog = false },
            title = "用户自定义音源",
            message = "可以添加 HTTPS .js 音源。请只使用可信脚本，它们会在受限运行环境中请求音频地址。") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlasmioTextField(value = inputUrl, onValueChange = { inputUrl = it },
                    placeholder = "https://example.com/source.js")
                GlasmioButton(onClick = {
                    if (user.addCustomScript(inputUrl.trim())) { inputUrl = ""; sourceError = "" }
                    else sourceError = "地址无效或已存在，仅接受 HTTPS .js 链接"
                }) { Text("添加") }
                if (sourceError.isNotBlank()) InfoNote(sourceError)
                user.customScriptUrls.forEach { url ->
                    GlasmioListRow(url, onClick = { user.deleteCustomScript(url) },
                        trailing = { SfIcon("trash", "删除音源") })
                }
            }
        }
    }
}

@Composable
fun SearchOverlay(
    state: LazyListState,
    query: String,
    platform: Platform, onPlatform: (Platform) -> Unit,
    kind: SearchKind, onKind: (SearchKind) -> Unit,
    results: ResultPage<MusicTrack>, playlists: ResultPage<MusicCollection>,
    hotWords: ResultPage<String>, loading: Boolean, loadingMore: Boolean,
    user: UserData, contentPadding: PaddingValues,
    onSong: (MusicTrack) -> Unit, onOpenPlaylist: (MusicCollection) -> Unit,
    onSavePlaylist: (MusicCollection) -> Unit,
    onKeyword: (String) -> Unit, onLoadMore: () -> Unit,
) {
    var clearHistoryConfirmation by remember { mutableStateOf(false) }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(contentPadding),
        contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "search-heading") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("搜索", style = IosTypography.title2)
                PlatformSelector(platform, onPlatform)
            }
        }
        item(key = "search-types") {
            GlasmioSegmentedControl(items = SearchKind.entries.map { it to it.label },
                selected = kind, onSelected = onKind)
        }
        if (query.isBlank()) {
            if (user.settings.hotSearch) {
                item(key = "hot-title") { SectionHeader("平台热搜", platform.title) }
                if (hotWords.note.isNotBlank()) item(key = "hot-note") { InfoNote(hotWords.note) }
                items(hotWords.items, key = { "hot:$it" }) { word ->
                    GlasmioListRow(word,
                        modifier = Modifier.glasmioGroupedListBackground(),
                        showTopSeparator = false, onClick = { onKeyword(word) })
                }
            }
            if (user.settings.searchHistory && user.searches.isNotEmpty()) {
                item(key = "history-title") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("最近搜索", style = IosTypography.headline)
                        GlasmioIconButton(onClick = { clearHistoryConfirmation = true }) {
                            SfIcon("trash", "清空搜索历史", size = 18.dp)
                        }
                    }
                }
                items(user.searches, key = { "history:$it" }) { word ->
                    GlasmioListRow(word,
                        modifier = Modifier.glasmioGroupedListBackground(),
                        showTopSeparator = false, onClick = { onKeyword(word) })
                }
            }
        } else {
            val page = if (kind == SearchKind.MUSIC) results else null
            val listPage = if (kind == SearchKind.PLAYLIST) playlists else null
            if (loading) item(key = "search-busy") { InfoNote("正在搜索…") }
            if (page?.note?.isNotBlank() == true) item(key = "search-note") { InfoNote(page.note) }
            if (listPage?.note?.isNotBlank() == true) item(key = "playlist-note") { InfoNote(listPage.note) }
            if (kind == SearchKind.MUSIC) {
                if (results.items.isNotEmpty()) item(key = "search-result-title") {
                    SectionHeader("歌曲搜索结果", "已加载 ${results.items.size} 首 · 第 ${results.page} 页")
                }
                items(results.items, key = { "song:${it.platform.key}:${it.id}" }, contentType = { "song" }) { track ->
                    SongRow(track, user, onSong)
                }
            } else {
                if (playlists.items.isNotEmpty()) item(key = "playlist-result-title") {
                    SectionHeader("歌单搜索结果", "已加载 ${playlists.items.size} 个 · 第 ${playlists.page} 页")
                }
                items(playlists.items, key = { "playlist:${it.platform.key}:${it.id}" }) { collection ->
                    GlasmioListRow(collection.name, subtitle = collection.subtitle.ifBlank { collection.platform.title },
                        modifier = Modifier.glasmioGroupedListBackground(),
                        showTopSeparator = false,
                        leading = { Artwork(collection.cover, collection.platform, collection.name, Modifier.size(48.dp)) },
                        trailing = {
                            GlasmioIconButton(onClick = { onSavePlaylist(collection) }, size = 40.dp) {
                                SfIcon(if (user.isCollectionSaved(collection)) "heart.fill" else "heart",
                                    "收藏歌单", size = 18.dp,
                                    tint = if (user.isCollectionSaved(collection)) Color(0xFFEA394B) else LocalGlassColors.current.content)
                            }
                        },
                        onClick = { onOpenPlaylist(collection) })
                }
                if (playlists.items.isEmpty() && !loading && playlists.note.isBlank())
                    item(key = "empty-playlist-results") { InfoNote("没有找到匹配歌单，请检查关键词或切换平台") }
            }
            if (kind == SearchKind.MUSIC && results.items.isEmpty() && !loading && results.note.isBlank())
                item(key = "empty-song-results") { InfoNote("没有找到匹配歌曲，请检查关键词或切换平台") }
            val more = if (kind == SearchKind.MUSIC) results.hasMore else playlists.hasMore
            if (more) item(key = "load-more") {
                GlasmioButton(modifier = Modifier.fillMaxWidth(), onClick = onLoadMore) {
                    Text(if (loadingMore) "正在加载下一页…" else "加载更多结果")
                }
            }
        }
    }
    if (clearHistoryConfirmation) ConfirmClearSearchHistory(user) { clearHistoryConfirmation = false }
}

/** Glasmio's actual Navigation glass surface, sharing the scrollable page backdrop. */
@Composable
fun MiniPlayer(player: AudioPlayer, compact: Boolean, onExpand: () -> Unit,
               onPrevious: () -> Unit, onNext: () -> Unit,
               onArtworkBoundsChanged: (Rect?) -> Unit = {}, hideArtwork: Boolean = false,
               modifier: Modifier = Modifier,
               backdrop: Backdrop = LocalGlassBackdrop.current) {
    val song = player.track
    val pointerKey = song?.let { "${it.platform.key}:${it.id}" } ?: "welcome"
    var drag by remember(pointerKey) { mutableFloatStateOf(0f) }
    val expandNow by rememberUpdatedState(onExpand)
    val nextNow by rememberUpdatedState(onNext)
    val previousNow by rememberUpdatedState(onPrevious)
    val offset by animateFloatAsState(drag / 6f, animationSpec = spring(), label = "liquidSwipe")
    GlassSurface(
        modifier = modifier
            .graphicsLayer {
                translationX = offset
                scaleX = 1f + (kotlin.math.abs(offset) / 200f).coerceAtMost(.06f)
            }
            .pointerInput(pointerKey) {
                if (song == null) return@pointerInput
                var dx = 0f
                var dy = 0f
                detectDragGestures(onDragStart = { dx = 0f; dy = 0f; drag = 0f },
                    onDrag = { change, amount ->
                        dx += amount.x
                        dy += amount.y
                        drag = if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) dx.coerceIn(-160f, 160f) else 0f
                        change.consume()
                    }, onDragEnd = {
                        val threshold = 52.dp.toPx()
                        if (dy < -threshold && kotlin.math.abs(dy) > kotlin.math.abs(dx)) expandNow()
                        else if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                            if (dx > threshold) previousNow() else if (dx < -threshold) nextNow()
                        }
                        drag = 0f
                    }, onDragCancel = { drag = 0f })
            },
        backdrop = backdrop, shape = Capsule(), style = GlassSurfaceStyle.Navigation,
        onClick = { if (song != null) onExpand() },
    ) {
        if (song == null) {
            Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 15.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                SfIcon(SfSymbol.MusicNote, "欢迎使用奶龙音乐", size = 18.dp,
                    tint = LocalGlassColors.current.accent)
                Spacer(Modifier.width(9.dp))
                Text("欢迎使用奶龙音乐", style = IosTypography.subheadline,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            // The compact position remains a long glass capsule with the exact same content.
            Column(Modifier.fillMaxWidth().padding(
                horizontal = if (compact) 8.dp else 12.dp,
                vertical = if (compact) 2.dp else 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(song.cover, song.platform, song.title,
                        Modifier.size(if (compact) 30.dp else 43.dp)
                            .onGloballyPositioned { onArtworkBoundsChanged(it.boundsInRoot()) }
                            .graphicsLayer { alpha = if (hideArtwork) 0f else 1f }, track = song)
                    Spacer(Modifier.width(if (compact) 6.dp else 9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = if (compact) IosTypography.caption1 else IosTypography.subheadline,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(song.artist.ifBlank { "未知歌手" }, style = if (compact) IosTypography.caption2 else IosTypography.caption1,
                            color = LocalGlassColors.current.secondaryContent,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    GlasmioIconButton(onClick = { player.toggle() },
                        size = if (compact) 34.dp else 44.dp) {
                        SfIcon(if (player.playing) SfSymbol.PauseFilled else SfSymbol.PlayFilled,
                            if (player.playing) "暂停" else "播放", size = if (compact) 18.dp else 20.dp)
                    }
                }
                val progress = if (player.duration > 0)
                    (player.position.toFloat() / player.duration).coerceIn(0f, 1f) else 0f
                Box(Modifier.fillMaxWidth().padding(top = if (compact) 1.dp else 3.dp).height(2.dp)
                    .clip(Capsule()).background(LocalGlassColors.current.separator)) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight()
                        .background(LocalGlassColors.current.accent))
                }
            }
        }
    }
}

/** Upstream Glasmio navigation material with a live reflected page edge, reflowed vertically. */
@Composable
fun GlasmioLandscapeNavigationRail(
    selectedKey: String, onSelected: (String) -> Unit,
    backdrop: Backdrop,
    onSearchBoundsChanged: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalGlassColors.current
    val entries = listOf(
        Triple("home", "首页", SfSymbol.House),
        Triple("playlists", "歌单", SfSymbol.MusicNoteList),
        Triple("mine", "我的", SfSymbol.Heart),
        Triple("settings", "设置", SfSymbol.Gearshape),
    )
    BoxWithConstraints(modifier.width(72.dp)) {
        val rowHeight = ((maxHeight - 82.dp) / 4).coerceIn(30.dp, 56.dp)
        val searchSize = rowHeight.coerceIn(36.dp, 52.dp)
        val selectedIndex = entries.indexOfFirst { it.first == selectedKey }
        val selectedOffset by animateDpAsState(
            targetValue = (rowHeight + 3.dp) * selectedIndex.coerceAtLeast(0),
            animationSpec = spring(), label = "sideSelection")
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassSurface(modifier = Modifier.fillMaxWidth(),
                backdrop = backdrop, shape = Capsule(), style = GlassSurfaceStyle.Navigation,
                material = NavigationGlassMaterial.RegularLarge, sampleBackdrop = true) {
                Box(Modifier.fillMaxWidth().padding(vertical = 7.dp, horizontal = 5.dp)) {
                    if (selectedIndex >= 0) Box(Modifier.fillMaxWidth().offset(y = selectedOffset)
                        .height(rowHeight).clip(Capsule()).background(colors.accent.copy(alpha = .19f)))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        entries.forEach { (key, label, symbol) ->
                            val selected = key == selectedKey
                            Column(Modifier.fillMaxWidth().height(rowHeight).clip(Capsule())
                                .clickable { onSelected(key) },
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                SfIcon(symbol, label, tint = if (selected) colors.accent else colors.content,
                                    size = if (rowHeight < 44.dp) 19.dp else 22.dp)
                                if (rowHeight >= 44.dp) Text(label, style = IosTypography.caption2,
                                    color = if (selected) colors.accent else colors.secondaryContent, maxLines = 1)
                            }
                        }
                    }
                }
            }
            GlassSurface(modifier = Modifier.size(searchSize).onGloballyPositioned {
                onSearchBoundsChanged(it.boundsInWindow())
            }, backdrop = backdrop, shape = Capsule(), style = GlassSurfaceStyle.Navigation,
                material = NavigationGlassMaterial.RegularLarge, sampleBackdrop = true,
                onClick = { onSelected("search") }) {
                SfIcon(SfSymbol.Search, "搜索", tint = if (selectedKey == "search") colors.accent else colors.content,
                    size = 22.dp)
            }
        }
    }
}
