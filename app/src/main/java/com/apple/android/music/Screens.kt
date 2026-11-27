package com.apple.android.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.os.SystemClock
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.border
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Card as COUICard
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarDefaults
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import io.github.suqi8.coui.kmp.blur.LayerBackdrop as CouiLayerBackdrop
import io.github.suqi8.coui.kmp.basic.IntentSlider
import io.github.suqi8.coui.kmp.basic.IntentSliderPlaybackState
import io.github.suqi8.coui.kmp.basic.IntentSliderSize
import io.github.suqi8.coui.kmp.basic.Icon as COUIIcon
import io.github.suqi8.coui.kmp.basic.IconButton as COUIIconButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Music
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Pause
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.menu.OverlayIconDropdownMenu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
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
    private val slots = Semaphore(4)
    private val requestLocks = Array(32) { Mutex() }
    private val failures = LruCache<String, Long>(500)
    val images = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun clearMemory() {
        images.evictAll()
        failures.evictAll()
    }

    private fun lockFor(key: String) = requestLocks[(key.hashCode() and Int.MAX_VALUE) % requestLocks.size]

    suspend fun coverFor(song: MusicTrack): String = withContext(Dispatchers.IO) {
        val key = "${song.platform.key}:${song.id}"
        lockFor(key).withLock { slots.withPermit { MusicCatalogAdapters.resolveSongCover(song) } }
    }

    suspend fun load(url: String, label: String = ""): Bitmap? {
        if (!url.startsWith("https://") || url.length > 2048) return null
        val context = MusicRuntime.appContext ?: return null
        return withContext(Dispatchers.IO) {
            lockFor(url).withLock {
                images.get(url)?.let {
                    if (label.isNotBlank()) MusicResourceCache.label(context, "artworks", url, label)
                    return@withLock it
                }
                if ((failures.get(url) ?: 0L) > SystemClock.elapsedRealtime()) return@withLock null
                slots.withPermit {
                    val disk = MusicResourceCache.read(context, "artworks", url)
                    val bitmap = disk?.let(::decodeThumbnail) ?: download(context, url, label)
                    if (disk != null && label.isNotBlank()) MusicResourceCache.label(context, "artworks", url, label)
                    if (bitmap != null) images.put(url, bitmap)
                    else failures.put(url, SystemClock.elapsedRealtime() + 5 * 60_000L)
                    bitmap
                }
            }
        }
    }

    private fun decodeThumbnail(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        // Reject abnormal image dimensions before the native decoder allocates pixels.
        if (options.outWidth > 32_768 || options.outHeight > 32_768) return null
        var sample = 1
        while (options.outWidth / sample > 360 || options.outHeight / sample > 360) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return try { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }
        catch (error: OutOfMemoryError) {
            // A thumbnail is optional; release cached references and show the existing fallback.
            images.evictAll()
            android.util.Log.w("NailongMusic", "Artwork decode ran out of memory", error)
            null
        }
    }

    private fun download(context: Context, url: String, label: String): Bitmap? {
        val conn = runCatching { SafeNet.connect(url, connectTimeoutMs = 5_000, readTimeoutMs = 8_000) }
            .getOrNull() ?: return null
        return try {
            if (conn.responseCode !in 200..299 ||
                (conn.contentType?.contains("image", ignoreCase = true) == false)) return null
            val bytes = conn.inputStream.use { InteractionNetworkGate.readLimited(it, 1500000) }
            if (bytes.size > 1500000) return null
            decodeThumbnail(bytes)?.also { MusicResourceCache.write(context, "artworks", url, bytes, label) }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}

@Composable
internal fun rememberArtworkBitmap(url: String, track: MusicTrack? = null, label: String = ""): Bitmap? {
    val context = LocalContext.current.applicationContext
    val localUri = track?.playableUri?.takeIf { it.startsWith("content://") }
    // Expiring streaming URLs are unrelated to cover identity and should never flash a placeholder.
    val bitmap = remember(context, url, track?.platform, track?.id, localUri) {
        mutableStateOf(if (localUri == null) ArtworkCache.images.get(url) else null)
    }
    LaunchedEffect(bitmap) {
        if (bitmap.value != null) return@LaunchedEffect
        bitmap.value = when {
            localUri != null -> withContext(Dispatchers.IO) { LocalArtwork.load(context, localUri) }
            else -> {
                ArtworkCache.load(url, track?.let { "${it.title} · ${it.artist}" } ?: label) ?: track?.let { song ->
                    val alternate = ArtworkCache.coverFor(song.copy(cover = ""))
                    if (alternate.isNotBlank() && alternate != url) ArtworkCache.load(alternate, "${song.title} · ${song.artist}") else null
                }
            }
        }
    }
    return bitmap.value
}

@Composable
internal fun Artwork(
    url: String, platform: Platform, fallback: String,
    modifier: Modifier = Modifier, circular: Boolean = false, track: MusicTrack? = null
) {
    val artworkUrl = remember(url, track?.extra) {
        MusicApi.artworkUrl(url).ifBlank {
            track?.let { song -> runCatching {
                MusicApi.artworkUrl(org.json.JSONObject(song.extra).optString("img"))
            }.getOrDefault("") }.orEmpty()
        }
    }
    val bitmap = rememberArtworkBitmap(artworkUrl, track, fallback)
    val shape = if (circular) CircleShape else RoundedCornerShape(12.dp)
    val colorOs = LocalColorOsFluidStyle.current
    val colorOsPlaceholder = if (colorOs) COUITheme.colorScheme.container8 else Color.Transparent
    val ink = if (!colorOs) remember(platform) {
        val accent = platformAccent(platform)
        Brush.linearGradient(listOf(accent, accent.copy(alpha = .64f), Color(0xFFEBC88B)))
    } else null
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    Box(modifier.clip(shape).then(if (image == null) {
        if (ink != null) Modifier.background(ink) else Modifier.background(colorOsPlaceholder)
    } else Modifier),
        contentAlignment = Alignment.Center) {
        if (image != null) {
            Image(image, contentDescription = fallback,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            if (LocalColorOsFluidStyle.current) {
                COUIIcon(COUIIcons.Music, null, tint = COUITheme.colorScheme.labelSecondary,
                    modifier = Modifier.size(if (circular) 20.dp else 34.dp))
            } else AppIcon(SfSymbol.MusicNote, null, tint = Color.White, size = if (circular) 20.dp else 34.dp)
        }
    }
}

/** Consistent outline/filled hearts without depending on optional SF Pro font assets. */
@Composable
private fun FavoriteButton(song: MusicTrack, user: UserData) {
    val selected = user.isFavorite(song)
    if (LocalColorOsFluidStyle.current) {
        AppIconButton(onClick = { user.addFavorite(song) }) {
            AppIcon(if (selected) "heart.fill" else "heart",
                if (selected) "取消收藏" else "收藏",
                tint = if (selected) Color(0xFFEA394B) else LocalGlassColors.current.content,
                size = 22.dp)
        }
        return
    }
    // CompositionLocal values must be obtained in composition, never inside DrawScope.
    val outlineColor = LocalGlassColors.current.content
    AppIconButton(onClick = { user.addFavorite(song) }) {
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
                    favorite: Boolean = true, onRemove: (() -> Unit)? = null, showAlbum: Boolean = false, searchResult: Boolean = false,
                    allowDownload: Boolean = true) {
    // Match the uploaded Glasmio IosLists grouped row (68dp / 16dp spacing),
    // but render a rich subtitle so the source prefix can really be bold.
    val badge = when {
        song.playableUri.startsWith("content://") -> "本地"
        searchResult -> when (song.platform) {
            Platform.QQ -> "QQ"
            Platform.NETEASE -> "WYY"
            Platform.KUGOU -> "KG"
            Platform.KUWO -> "KW"
            Platform.MIGU -> "MG"
        }
        song.platform == Platform.QQ -> "QQ"
        song.platform == Platform.NETEASE -> "网易云"
        song.platform == Platform.KUGOU -> "酷狗"
        song.platform == Platform.KUWO -> "酷我"
        else -> "咪咕"
    }
    val colors = LocalGlassColors.current
    val rowBackground = if (LocalColorOsFluidStyle.current) {
        val shape = colorOsSurfaceShape(CardDefaults.CornerRadius, COUIRoundCorner.Normal.Weight)
        Modifier.clip(shape).background(COUITheme.colorScheme.card, shape)
    } else appStandaloneRowBackground()
    Row(Modifier.fillMaxWidth().heightIn(min = if (showAlbum) 84.dp else 68.dp)
        .then(rowBackground)
        .clickable { onSong(song) }
        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(song.cover, song.platform, song.title, Modifier.size(48.dp), track = song)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, modifier = Modifier.fillMaxWidth().appTextMarquee(), style = AppTypography.body, color = colors.content,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
            Text(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.content)) {
                    append(badge)
                }
                append("  ")
                if (showAlbum) append("歌手：")
                append(song.artist.ifBlank { "未知歌手" })
            }, modifier = Modifier.fillMaxWidth().appTextMarquee(), style = AppTypography.subheadline, color = colors.secondaryContent,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
            if (showAlbum) Text("专辑：${song.albumName.ifBlank { "未知专辑" }}",
                modifier = Modifier.fillMaxWidth().appTextMarquee(), style = AppTypography.caption1, color = colors.secondaryContent,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
        }
        if (allowDownload && !song.playableUri.startsWith("content://") && !song.playableUri.startsWith("file://")) {
            val context = LocalContext.current
            // Progress updates must not recompose every visible song row.
            val downloading by remember(song.platform, song.id) {
                derivedStateOf { SongDownloads.task(song)?.active == true }
            }
            AppIconButton(onClick = { SongDownloads.start(context, song, user.downloadSettings) },
                enabled = !downloading, size = 44.dp, sampleBackdrop = false) {
                AppIcon(SfSymbol.Download, if (downloading) "下载中 ${song.title}" else "下载 ${song.title}",
                    tint = colors.secondaryContent, size = 21.dp)
            }
        }
        if (onRemove != null) {
            AppIconButton(onClick = onRemove, size = 44.dp) {
                AppIcon("trash", "删除 ${song.title}", tint = colors.secondaryContent, size = 19.dp)
            }
        } else if (favorite) FavoriteButton(song, user)
    }
}

@Composable
fun PlatformSelector(selected: Platform, onSelect: (Platform) -> Unit) {
    if (LocalColorOsFluidStyle.current) {
        val entry = remember(selected, onSelect) {
            DropdownEntry(
                items = Platform.entries.map { platform ->
                    DropdownItem(
                        text = platform.title,
                        selected = platform == selected,
                        onClick = { onSelect(platform) },
                        icon = { modifier -> Artwork(platform.logoUrl, platform, platform.title,
                            modifier.size(24.dp), circular = true) },
                    )
                },
                title = "音乐平台",
            )
        }
        OverlayIconDropdownMenu(entry = entry) {
            Artwork(selected.logoUrl, selected, selected.title, Modifier.size(28.dp), circular = true)
        }
        return
    }
    var menu by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    Box {
        AppIconButton(onClick = { menu = true },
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
    if (LocalColorOsFluidStyle.current) {
        ColorOsChoice(title, value, choices, onSelect)
    } else {
        var open by remember { mutableStateOf(false) }
        var anchor by remember { mutableStateOf<Rect?>(null) }
        AppListRow(title, detail = value, showTopSeparator = showTopSeparator,
            modifier = Modifier.onGloballyPositioned { anchor = it.boundsInWindow() },
            onClick = { open = true },
            trailing = { AppIcon("chevron.up.chevron.down", "展开选项", size = 15.dp,
                tint = LocalGlassColors.current.secondaryContent) })
        if (open) {
            GlasmioCascadingMenu(
                anchorBounds = anchor,
                items = choices.map { choice -> GlasmioCascadingMenuItem(
                    title = choice,
                    icon = {
                        if (choice == value) AppIcon("checkmark", "已选择", size = 17.dp)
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
}

/** Literal implementation of the sample's threshold-driven large-title treatment. */
@Composable
internal fun LargeTitle(title: String, collapse: () -> Float, onBoundsChanged: ((Rect) -> Unit)? = null) {
    if (LocalColorOsFluidStyle.current) {
        Spacer(Modifier.fillMaxWidth().height(0.dp))
        return
    }
    val glyphBounds = if (onBoundsChanged != null) remember(title) { arrayOfNulls<Rect>(1) } else null
    val measureTitle: ((TextLayoutResult) -> Unit)? = glyphBounds?.let { bounds ->
        { layout: TextLayoutResult ->
            if (title.isNotEmpty()) {
                var left = Float.POSITIVE_INFINITY
                var top = Float.POSITIVE_INFINITY
                var right = Float.NEGATIVE_INFINITY
                var bottom = Float.NEGATIVE_INFINITY
                for (index in title.indices) {
                    val glyph = layout.getBoundingBox(index)
                    left = minOf(left, glyph.left); top = minOf(top, glyph.top)
                    right = maxOf(right, glyph.right); bottom = maxOf(bottom, glyph.bottom)
                }
                bounds[0] = Rect(left, top, right, bottom)
            }
        }
    }
    val reportPosition = if (onBoundsChanged != null && glyphBounds != null) Modifier.onGloballyPositioned { coordinates ->
        glyphBounds[0]?.let { bounds ->
            onBoundsChanged(Rect(coordinates.localToRoot(bounds.topLeft),
                coordinates.localToRoot(bounds.bottomRight)))
        }
    } else Modifier
    Text(title, style = AppTypography.largeTitle, fontWeight = FontWeight.Bold,
        onTextLayout = measureTitle,
        modifier = Modifier.fillMaxWidth().then(reportPosition)
            .graphicsLayer {
                val progress = collapse().coerceIn(0f, 1f)
                alpha = 1f - progress
                scaleX = 1f - 0.04f * progress
                scaleY = scaleX
            }
            .offset(y = (-10).dp)
            .padding(horizontal = 4.dp, vertical = 6.dp))
}

@Composable
private fun SectionHeader(title: String, detail: String = "") {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp)) {
        Text(title, style = AppTypography.title2, fontWeight = FontWeight.SemiBold)
        if (detail.isNotBlank()) Text(detail, style = AppTypography.subheadline,
            color = LocalGlassColors.current.secondaryContent)
    }
}

@Composable
internal fun InfoNote(message: String) {
    if (message.isNotBlank()) {
        AppCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(SfSymbol.InfoCircle, null, tint = LocalGlassColors.current.secondaryContent,
                    size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text(message, style = AppTypography.subheadline,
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
    padding: PaddingValues, collapse: () -> Float, onHomeTitleBounds: ((Rect) -> Unit)? = null,
    hideTitle: Boolean = false, homeTitleAlpha: () -> Float = { 1f },
) {
    val colors = LocalGlassColors.current
    val colorOs = LocalColorOsFluidStyle.current
    val ink = if (colorOs) COUITheme.colorScheme.container8
        else colors.secondaryContent.copy(alpha = if (colors.isDark) 0.28f else 0.17f)
    val shape = RoundedCornerShape(if (colorOs) 8.dp else 9.dp)
    LazyColumn(
        modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding,
        userScrollEnabled = false,
        verticalArrangement = Arrangement.spacedBy(if (cards) 12.dp else 9.dp),
    ) {
        if (!colorOs) item(key = "skeleton-title") {
            Box(Modifier.fillMaxWidth().graphicsLayer {
                alpha = if (hideTitle) homeTitleAlpha() else 1f
            }) {
                LargeTitle(title, collapse, onBoundsChanged = onHomeTitleBounds)
            }
        }
        item(key = "skeleton-section") {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).width(116.dp).height(22.dp)
                .clip(shape).background(ink))
        }
        if (cards) {
            items(3, key = { "skeleton-cards-$it" }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(columns.coerceIn(2, 4)) {
                        AppCard(Modifier.weight(1f)) {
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
                AppCard(Modifier.fillMaxWidth()) {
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
    AppAlertDialog(onDismissRequest = onDismiss, title = "清空搜索历史？",
        message = "将永久删除 ${user.searches.size} 条搜索历史记录，且无法恢复。") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppAlertButton(text = "取消", onClick = onDismiss,
                role = GlasmioAlertButtonRole.Cancel, modifier = Modifier.weight(1f))
            AppAlertButton(text = "确认清空", onClick = {
                user.clearSearches()
                onDismiss()
            }, role = GlasmioAlertButtonRole.Destructive, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CollectionCard(card: MusicCollection, onClick: () -> Unit, modifier: Modifier,
                           saved: Boolean, onSave: (MusicCollection) -> Unit) {
    AppCard(modifier = modifier, onClick = onClick) {
        Box(Modifier.fillMaxWidth().padding(5.dp)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Artwork(card.cover, card.platform, card.name, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(card.name, modifier = Modifier.fillMaxWidth(), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, minLines = 2, style = AppTypography.caption1)
                if (card.subtitle.isNotBlank()) {
                    Text(card.subtitle, style = AppTypography.caption2, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = LocalGlassColors.current.secondaryContent)
                }
            }
            AppIconButton(onClick = { onSave(card) },
                modifier = Modifier.align(Alignment.TopEnd).padding(3.dp), size = 34.dp) {
                AppIcon(if (saved) "heart.fill" else "heart", "${if (saved) "取消收藏" else "收藏"}${if (card.kind == CollectionKind.BOARD) "排行榜" else "歌单"}",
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
    state: LazyListState, padding: PaddingValues, collapse: () -> Float, columns: Int,
    daily: ResultPage<MusicTrack>, dailyLoading: Boolean, currentTrack: MusicTrack?, playing: Boolean,
    onDailyPlay: (List<MusicTrack>, Int) -> Unit, onDailyRetry: () -> Unit,
    onHomeTitleBounds: ((Rect) -> Unit)? = null,
    chartPage: Int, onChartPage: (Int) -> Unit,
    featuredPage: Int, onFeaturedPrev: () -> Unit, onFeaturedNext: () -> Unit,
    isSaved: (MusicCollection) -> Boolean, onSave: (MusicCollection) -> Unit,
    onOpen: (MusicCollection) -> Unit, onLists: () -> Unit,
    loadingMoreFeatured: Boolean,
    hideHomeTitle: Boolean = false,
    homeTitleAlpha: () -> Float = { 1f },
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
        item(key = "title") {
            Box(Modifier.fillMaxWidth().graphicsLayer {
                // Crossfade only the last 15% of the launch wordmark's measured flight.
                alpha = if (hideHomeTitle) homeTitleAlpha() else 1f
            }) {
                LargeTitle("Nailong Music", collapse, onBoundsChanged = onHomeTitleBounds)
            }
        }
        item(key = "daily-recommendations") {
            DailyRecommendationHero(daily, dailyLoading, currentTrack, playing, onDailyPlay, onDailyRetry)
        }
        item(key = "board-heading") { SectionHeader("音乐排行榜") }
        if (charts.note.isNotBlank()) item(key = "board-note") { InfoNote(charts.note) }
        collectionGrid("charts-$currentChartPage-$columns", chartCards, columns, isSaved, onSave, onOpen)
        if (charts.items.isNotEmpty()) item(key = "board-pagination") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                AppButton(onClick = { onChartPage(currentChartPage - 1) },
                    enabled = currentChartPage > 1, size = GlasmioButtonSize.Small) { Text("上一页") }
                Text("第 $currentChartPage / $chartPages 页", style = AppTypography.subheadline)
                AppButton(onClick = { onChartPage(currentChartPage + 1) },
                    enabled = currentChartPage < chartPages, size = GlasmioButtonSize.Small) { Text("下一页") }
            }
        }
        item(key = "featured-heading") { SectionHeader("热门歌单") }
        if (featured.note.isNotBlank()) item(key = "featured-note") { InfoNote(featured.note) }
        if (featured.items.isEmpty()) {
            item(key = "featured-empty") {
                AppCard(Modifier.fillMaxWidth(), onClick = onLists) {
                    Text(if (loading) "正在加载热门歌单…" else "歌单不可用，点击前往歌单页",
                        Modifier.padding(20.dp), style = AppTypography.subheadline)
                }
            }
        } else {
            collectionGrid("featured-$currentFeaturedPage-$columns", featuredCards, columns, isSaved, onSave, onOpen)
            item(key = "featured-pagination") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    AppButton(onClick = onFeaturedPrev,
                        enabled = currentFeaturedPage > 1 && !loadingMoreFeatured,
                        size = GlasmioButtonSize.Small) { Text("上一页") }
                    Text("第 $currentFeaturedPage 页", style = AppTypography.subheadline)
                    AppButton(onClick = onFeaturedNext,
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
    val selectedIndex = remember(tracks, selectedId) {
        tracks.indexOfFirst { "${it.platform.key}:${it.id}" == selectedId }.coerceAtLeast(0)
    }
    val selected = tracks.getOrNull(selectedIndex)
    val trackKeys = remember(tracks) { tracks.map { "${it.platform.key}:${it.id}" } }
    val isSelectedPlaying = selected != null && currentTrack?.sameSong(selected) == true && playing
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("每日推荐", style = AppTypography.title2, fontWeight = FontWeight.SemiBold)
                Text("网易云音乐·每日推荐歌单", style = AppTypography.caption1,
                    color = LocalGlassColors.current.secondaryContent)
            }
            AppButton(onClick = { if (tracks.isNotEmpty()) onPlay(tracks, 0) },
                enabled = tracks.isNotEmpty(), size = GlasmioButtonSize.Small) {
                AppIcon(SfSymbol.PlayFilled, "播放全部", size = 15.dp)
                Spacer(Modifier.width(5.dp))
                Text("播放全部")
            }
        }
        when {
            tracks.isNotEmpty() -> {
                key(trackKeys) {
                    RecommendationCoverFlow(tracks, selectedIndex,
                        onSelect = { index -> selectedId = "${tracks[index].platform.key}:${tracks[index].id}" },
                        showRecord = isSelectedPlaying,
                        onPlay = { if (selected != null) onPlay(tracks, selectedIndex) })
                }
                selected?.let { song ->
                    Crossfade(song, animationSpec = tween(220), label = "daily recommendation caption") { shown ->
                        Column(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(shown.title, style = AppTypography.headline, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(shown.artist.ifBlank { "未知歌手" }, style = AppTypography.caption1,
                                color = LocalGlassColors.current.secondaryContent,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (page.note.isNotBlank()) Text(page.note, Modifier.fillMaxWidth().padding(top = 5.dp),
                    style = AppTypography.caption2, color = LocalGlassColors.current.secondaryContent,
                    textAlign = TextAlign.Center)
            }
            loading -> RecommendationLoadingDeck()
            else -> AppGroupedList {
                AppListRow("每日推荐暂不可用", subtitle = page.note.ifBlank { "检查网络后重试" },
                    showTopSeparator = false, onClick = onRetry,
                    trailing = { AppIcon("arrow.clockwise", "重新加载", size = 17.dp) })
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
        Text("正在读取每日推荐…", style = AppTypography.caption1,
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
            .pointerInput(tracks, gestureDistance) {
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
                        }.clickable(role = Role.Button, onClickLabel = "播放推荐歌曲", onClick = onPlay))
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
    state: LazyListState, padding: PaddingValues, collapse: () -> Float, columns: Int,
    isSaved: (MusicCollection) -> Boolean, onSave: (MusicCollection) -> Unit,
    onOpen: (MusicCollection) -> Unit, onLoadMore: () -> Unit, loadingMore: Boolean,
) {
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(key = "title") { LargeTitle("歌单", collapse) }
        item(key = "sort") {
            // Glasmio's original segmented-control API; it scrolls as one capsule.
            AppSegmentedControl(items = platform.availableSorts().map { it to it.label },
                selected = currentSort, onSelected = onSort)
        }
        if (page.note.isNotBlank()) item(key = "note") { InfoNote(page.note) }
        if (loading) item(key = "busy") { Text("正在获取歌单…", style = AppTypography.subheadline) }
        if (page.items.isEmpty() && !loading && page.note.isBlank())
            item(key = "empty") { InfoNote("此筛选暂无歌单") }
        collectionGrid("playlist-${currentSort.name}-${columns}", page.items, columns, isSaved, onSave, onOpen)
        if (page.hasMore) item(key = "playlist-more") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = onLoadMore) {
                Text(if (loadingMore) "正在加载下一页…" else "加载更多歌单")
            }
        }
    }
}

/** The cover is the single artwork source for the detail hero and its softened background. */
@Composable
fun CollectionScreen(
    title: String, page: ResultPage<MusicTrack>,
    state: LazyListState, padding: PaddingValues, collapse: () -> Float,
    onSong: (MusicTrack) -> Unit, user: UserData,
    collection: MusicCollection, onLoadMore: () -> Unit, loadingMore: Boolean,
    onLocalSnapshot: suspend () -> Unit = {}, onLocalChanged: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var localBusy by remember(collection.id) { mutableStateOf(false) }
    var localMessage by remember(collection.id) { mutableStateOf("") }
    var localQuery by remember(collection.id) { mutableStateOf("") }
    var editMode by remember(collection.id) { mutableStateOf(false) }
    var selectedKeys by remember(collection.id) { mutableStateOf<Set<String>>(emptySet()) }
    var destinationDialog by remember(collection.id) { mutableStateOf(false) }
    fun songKey(song: MusicTrack) = "${song.platform.key}:${song.id}"
    fun editLocal(songs: List<MusicTrack>) {
        if (localBusy) return
        scope.launch {
            localBusy = true
            try {
                user.saveLocalPlaylist(collection, songs)
                selectedKeys = emptySet()
                onLocalChanged()
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (e: Exception) { localMessage = "保存失败：${e.message.orEmpty().take(100)}" }
            finally { localBusy = false }
        }
    }
    val coverUrl = collection.cover.ifBlank { page.items.firstOrNull()?.cover.orEmpty() }
    val cover = rememberArtworkBitmap(coverUrl)
    // Same bounded raster blur as FullPlayer; generate it off the UI thread when artwork changes.
    val blurred by produceState<Bitmap?>(null, cover) {
        value = cover?.let { withContext(Dispatchers.Default) { blurArtwork(it) } }
    }
    val pageColor = LocalGlassColors.current.groupedBackground
    Box(Modifier.fillMaxSize()) {
        blurred?.let { background ->
            Image(background.asImageBitmap(), contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = .40f })
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                pageColor.copy(alpha = .35f), pageColor.copy(alpha = .65f),
                pageColor.copy(alpha = .88f), pageColor,
            ))))
        }
        LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
            contentPadding = padding, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            item(key = "detail-title") { LargeTitle(title, collapse) }
            item(key = "detail-cover") {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Artwork(coverUrl, collection.platform, collection.name, Modifier.size(156.dp))
                    if (collection.subtitle.isNotBlank()) Text(collection.subtitle,
                        style = AppTypography.footnote, maxLines = 2,
                        textAlign = TextAlign.Center,
                        color = LocalGlassColors.current.secondaryContent)
                }
            }
            if (localMessage.isNotBlank()) item(key = "local-message") { InfoNote(localMessage) }
            if (!collection.isLocalPlaylist && page.items.isNotEmpty()) item(key = "local-snapshot") {
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy, onClick = {
                    scope.launch {
                        localBusy = true
                        localMessage = "正在读取完整歌单…"
                        try { onLocalSnapshot(); localMessage = "已保存为独立本地歌单" }
                        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (e: Exception) { localMessage = "保存失败：${e.message.orEmpty().take(100)}" }
                        finally { localBusy = false }
                    }
                }) { Text(if (localBusy) "正在保存…" else "导入为本地歌单（仅歌曲信息）") }
            }
            if (collection.isLocalPlaylist) item(key = "local-tools") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(value = localQuery, onValueChange = { localQuery = it }, placeholder = "在歌单内搜索")
                    AppButton(modifier = Modifier.fillMaxWidth(), onClick = { editMode = !editMode; selectedKeys = emptySet() }) {
                        Text(if (editMode) "完成编辑" else "编辑本地歌单")
                    }
                    if (editMode) {
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy, onClick = {
                            editLocal((page.items + user.favorites).distinctBy(::songKey))
                        }) { Text("添加我的收藏") }
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy, onClick = {
                            selectedKeys = if (selectedKeys.size == page.items.size) emptySet() else page.items.map(::songKey).toSet()
                        }) { Text("全选 / 取消全选（已选 ${selectedKeys.size}）") }
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy && selectedKeys.isNotEmpty(),
                            onClick = { editLocal(page.items.filterNot { songKey(it) in selectedKeys }) }) { Text("删除选中歌曲") }
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy && selectedKeys.isNotEmpty() &&
                            user.localPlaylists.any { it.id != collection.id }, onClick = { destinationDialog = true }) { Text("复制选中歌曲到其他本地歌单") }
                    }
                }
            }
            if (page.note.isNotBlank()) item(key = "detail-message") { InfoNote(page.note) }
            val visibleSongs = if (collection.isLocalPlaylist && localQuery.isNotBlank()) page.items.filter {
                it.title.contains(localQuery, true) || it.artist.contains(localQuery, true) || it.albumName.contains(localQuery, true)
            } else page.items
            if (page.items.isNotEmpty()) item(key = "detail-header") { SectionHeader("歌曲列表", "${visibleSongs.size} / ${page.items.size} 首") }
            items(visibleSongs, key = { "${it.platform.key}:${it.id}" }, contentType = { "song" }) { song ->
                if (collection.isLocalPlaylist && editMode) {
                    Column {
                        SongRow(song, user, { selectedKeys = if (songKey(it) in selectedKeys) selectedKeys - songKey(it) else selectedKeys + songKey(it) }, favorite = false, allowDownload = false)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppButton(modifier = Modifier.weight(1f), onClick = {
                                val key = songKey(song)
                                selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
                            }) { Text(if (songKey(song) in selectedKeys) "已选" else "选择") }
                            AppButton(modifier = Modifier.weight(1f), enabled = !localBusy, onClick = {
                                val index = page.items.indexOfFirst { it.sameSong(song) }
                                if (index > 0) editLocal(page.items.toMutableList().apply { add(index - 1, removeAt(index)) })
                            }) { Text("上移") }
                            AppButton(modifier = Modifier.weight(1f), enabled = !localBusy, onClick = {
                                val index = page.items.indexOfFirst { it.sameSong(song) }
                                if (index >= 0 && index < page.items.lastIndex)
                                    editLocal(page.items.toMutableList().apply { add(index + 1, removeAt(index)) })
                            }) { Text("下移") }
                        }
                    }
                } else SongRow(song, user, onSong)
            }
            if (page.hasMore) item(key = "detail-more") {
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = onLoadMore) {
                    Text(if (loadingMore) "正在加载更多歌曲…" else "加载更多歌曲")
                }
            }
        }
    }
    if (destinationDialog) AppAlertDialog(onDismissRequest = { destinationDialog = false }, title = "复制到本地歌单") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            user.localPlaylists.filter { it.id != collection.id }.take(30).forEach { target ->
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy, onClick = {
                    destinationDialog = false
                    scope.launch {
                        localBusy = true
                        try {
                            user.saveLocalPlaylist(target, user.localSongs(target) + page.items.filter { songKey(it) in selectedKeys })
                            selectedKeys = emptySet()
                            localMessage = "已复制歌曲"
                        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (e: Exception) { localMessage = "复制失败：${e.message.orEmpty().take(100)}" }
                        finally { localBusy = false }
                    }
                }) { Text(target.name) }
            }
        }
    }
}

@Composable
fun MineScreen(
    user: UserData, player: AudioPlayer,
    state: LazyListState, padding: PaddingValues, collapse: () -> Float,
    onImport: () -> Unit, onSong: (MusicTrack) -> Unit,
    onOpenPlaylist: (MusicCollection) -> Unit,
    onRefreshPlaylist: (MusicCollection) -> Unit,
) {
    var actionsFor by remember { mutableStateOf<MusicCollection?>(null) }
    var renameFor by remember { mutableStateOf<MusicCollection?>(null) }
    var renameValue by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var localStatus by remember { mutableStateOf("") }
    var createLocal by remember { mutableStateOf(false) }
    var localName by remember { mutableStateOf("") }
    var busyLocal by remember { mutableStateOf(false) }
    fun deletePlaylist(item: MusicCollection) {
        if (!item.isLocalPlaylist) { user.deleteImportedPlaylist(item); return }
        scope.launch {
            try { user.deleteLocalPlaylist(item) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (e: Exception) { localStatus = "删除失败：${e.message.orEmpty().take(80)}" }
        }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item(key = "mine-title") { LargeTitle("我的", collapse) }
        item(key = "local-import") {
            AppButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                AppIcon(SfSymbol.Download, "选择本地音频")
                Spacer(Modifier.width(9.dp))
                Text("导入本地音频（MP3 / FLAC 等）")
            }
        }
        item(key = "create-local-playlist") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { createLocal = true }) { Text("新建本地歌单") }
        }
        if (localStatus.isNotBlank()) item(key = "local-status") { InfoNote(localStatus) }
        item(key = "imported-heading") { SectionHeader("我的歌单", "${user.importedPlaylists.size + user.localPlaylists.size} 个") }
        if (user.importedPlaylists.isEmpty() && user.localPlaylists.isEmpty()) item(key = "imported-empty") {
            InfoNote("收藏歌单或排行榜后，会显示在这里")
        }
        items(user.localPlaylists + user.importedPlaylists, key = { "import:${it.platform.key}:${it.id}:${it.kind}" }) { list ->
            AppListRow(list.name, subtitle = list.subtitle,
                modifier = appStandaloneRowBackground().combinedClickable(
                    interactionSource = null, indication = null,
                    onClick = { onOpenPlaylist(list) }, onLongClick = { actionsFor = list }),
                showTopSeparator = false,
                leading = { Artwork(list.cover, list.platform, list.name, Modifier.size(48.dp)) },
                trailing = {
                    AppIconButton(onClick = { deletePlaylist(list) }, size = 42.dp) {
                        AppIcon("trash", "移除歌单", size = 20.dp)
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
        AppAlertDialog(onDismissRequest = { actionsFor = null }, title = item.name,
            message = "长按歌单可以刷新歌曲内容或重命名。") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!item.isLocalPlaylist) AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    actionsFor = null
                    onRefreshPlaylist(item)
                }) { Text("更新歌单内容") }
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    renameFor = item
                    renameValue = item.name
                    actionsFor = null
                }) { Text("重命名") }
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    deletePlaylist(item)
                    actionsFor = null
                }) { Text("移除") }
            }
        }
    }
    renameFor?.let { item ->
        AppAlertDialog(onDismissRequest = { renameFor = null }, title = "重命名歌单") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(value = renameValue, onValueChange = { renameValue = it.take(80) },
                    placeholder = "输入歌单名称")
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    if (item.isLocalPlaylist) {
                        scope.launch {
                            try { user.saveLocalPlaylist(item.copy(name = renameValue.trim().take(80)), user.localSongs(item)); renameFor = null }
                            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                            catch (e: Exception) { localStatus = "重命名失败：${e.message.orEmpty().take(80)}" }
                        }
                    } else if (user.renameSavedCollection(item, renameValue)) renameFor = null
                }, enabled = renameValue.isNotBlank()) { Text("保存名称") }
            }
        }
    }
    if (createLocal) AppAlertDialog(onDismissRequest = { if (!busyLocal) createLocal = false }, title = "新建本地歌单") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(value = localName, onValueChange = { localName = it.take(80) }, placeholder = "输入名称")
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busyLocal && localName.isNotBlank(), onClick = {
                scope.launch {
                    busyLocal = true
                    try {
                        val item = user.createLocalPlaylist(localName, emptyList(), Platform.NETEASE)
                        createLocal = false; localName = ""; onOpenPlaylist(item)
                    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (e: Exception) { localStatus = "创建失败：${e.message.orEmpty().take(80)}" }
                    finally { busyLocal = false }
                }
            }) { Text("创建") }
        }
    }
}

@Composable
fun SettingsScreen(user: UserData, state: LazyListState, padding: PaddingValues, collapse: () -> Float,
                   onAnnouncement: () -> Unit, onBackup: () -> Unit,
                   onStorage: () -> Unit, onDownloads: () -> Unit, onAbout: () -> Unit, onNetwork: () -> Unit) {
    var picker by remember { mutableStateOf<String?>(null) }
    var scaleDraft by remember { mutableFloatStateOf(100f) }
    var bluetoothWarning by remember { mutableStateOf(false) }
    var clearHistoryConfirmation by remember { mutableStateOf(false) }
    var safeRecoveryMessage by remember { mutableStateOf("") }
    val context = LocalContext.current
    val s = user.settings
    Box(Modifier.fillMaxSize()) {
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { LargeTitle("设置", collapse) }
        item { AppPreferenceGroupTitle("公告") }
        item {
            AppGroupedList {
                AppListRow("公告",
                    showTopSeparator = false, onClick = onAnnouncement,
                    leading = { AppIcon("megaphone", "公告") },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item { AppPreferenceGroupTitle("主题设置") }
        item {
            AppGroupedList {
                GlasmioCascadeChoiceRow("UI样式", s.uiStyle,
                    listOf("iOS液态玻璃", "ColorOS流体"), showTopSeparator = false) {
                    user.updateSettings(user.settings.copy(uiStyle = it))
                }
                GlasmioCascadeChoiceRow("主题颜色", s.theme, listOf("跟随系统", "亮色", "暗色"),
                    showTopSeparator = true) { user.updateSettings(user.settings.copy(theme = it)) }
                GlasmioCascadeChoiceRow("悬浮底栏标签显示方式", s.floatingBarLabelMode,
                    listOf("图标+文本", "仅图标", "仅文本")) {
                    user.updateSettings(user.settings.copy(floatingBarLabelMode = it))
                }
                GlasmioCascadeChoiceRow("歌单／排行榜展示列数", s.columns.toString(), listOf("2", "3", "4")) {
                    user.updateSettings(user.settings.copy(columns = it.toInt()))
                }
                AppListRow("全局界面缩放设置", detail = "${s.uiScalePercent}%",
                    onClick = { scaleDraft = s.uiScalePercent.toFloat(); picker = "scale" })
            }
        }
        item { AppPreferenceGroupTitle("显示与兼容性") }
        item {
            AppGroupedList {
                if (LocalColorOsFluidStyle.current) {
                    val supported = io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported()
                    AppSwitchPreference(title = { Text("COUI模糊效果") },
                        checked = s.couiBlurEnabled && !MusicRuntime.couiCompatibilityFallback &&
                            !MusicRuntime.startupCompatibilityFallback,
                        isEnabled = supported && !MusicRuntime.startupCompatibilityFallback,
                        showTopSeparator = false,
                        onCheckedChange = { enabled ->
                            user.updateSettings(user.settings.copy(couiBlurEnabled = enabled), retryCoui = enabled)
                        })
                    if (MusicRuntime.couiCompatibilityFallback && !MusicRuntime.startupCompatibilityFallback) {
                        InfoNote("检测到 COUI 模糊可能异常退出，已切换原生兼容材质；不会自动重试，需要时请手动开启。")
                    }
                    if (MusicRuntime.startupCompatibilityFallback) {
                        AppListRow("下次启动重新尝试完整视觉效果", onClick = {
                            val store = AndroidGlassStartupStore(context.getSharedPreferences(
                                "nailong_music_v1", Context.MODE_PRIVATE))
                            safeRecoveryMessage = if (AppStartupGuard.allowNextLaunch(store))
                                "已解除首屏保护锁，请完全退出后重新打开。"
                            else "无法写入启动偏好。"
                        })
                    }
                } else {
                AppSwitchPreference(title = { Text("液态玻璃折射（实验性）") },
                    checked = s.liquidGlassEnabled && !MusicRuntime.glassCompatibilityFallback &&
                        !MusicRuntime.startupCompatibilityFallback,
                    isEnabled = !MusicRuntime.startupCompatibilityFallback,
                    showTopSeparator = false,
                    onCheckedChange = {
                        if (!MusicRuntime.startupCompatibilityFallback)
                            user.updateSettings(s.copy(liquidGlassEnabled = it), retryGlass = it)
                    })
                if (s.liquidGlassEnabled && !MusicRuntime.glassCompatibilityFallback &&
                    !MusicRuntime.startupCompatibilityFallback) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("液态玻璃通透性", style = AppTypography.body)
                            Text("${s.glassClarityLevel + 1}/5", style = AppTypography.subheadline,
                                color = LocalGlassColors.current.secondaryContent)
                        }
                        // Glasmio's original liquid slider; only persist one of five detents.
                        AppSlider(value = s.glassClarityLevel.toFloat(), valueRange = 0f..4f,
                            onValueChange = { value ->
                                val level = value.roundToInt().coerceIn(0, 4)
                                if (level != user.settings.glassClarityLevel)
                                    user.updateSettings(user.settings.copy(glassClarityLevel = level))
                            })
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("清晰", style = AppTypography.caption1,
                                color = LocalGlassColors.current.secondaryContent)
                            Text("模糊", style = AppTypography.caption1,
                                color = LocalGlassColors.current.secondaryContent)
                        }
                    }
                }
                if (MusicRuntime.startupCompatibilityFallback) {
                    InfoNote("上次首屏或开屏动画没有完成，已启用稳定启动模式：关闭自定义开屏动画和玻璃采样。不会自动重试，音乐数据不会被清除。")
                    AppListRow("下次启动重新尝试完整视觉效果",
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
                }
                if (safeRecoveryMessage.isNotBlank()) InfoNote(safeRecoveryMessage)
            }
        }
        item { AppPreferenceGroupTitle("播放设置") }
        item {
            AppGroupedList {
                AppSwitchPreference(title = { Text("记住播放进度") },
                    checked = s.rememberProgress, showTopSeparator = false,
                    onCheckedChange = { user.updateSettings(s.copy(rememberProgress = it)) })
                AppSwitchPreference(title = { Text("显示歌词翻译") },
                    description = "歌曲提供翻译时显示",
                    checked = s.lyricTranslation,
                    onCheckedChange = { user.updateSettings(s.copy(lyricTranslation = it)) })
                AppSwitchPreference(title = { Text("显示歌词罗马音") },
                    description = "歌曲提供罗马音时显示",
                    checked = s.lyricRomanization,
                    onCheckedChange = { user.updateSettings(s.copy(lyricRomanization = it)) })
                AppSwitchPreference(title = { Text("显示蓝牙歌词（完整）") },
                    description = "部分蓝牙设备/车机支持滚动歌词元数据；启用前请阅读安全提醒",
                    checked = s.bluetoothFullLyrics,
                    isEnabled = !bluetoothWarning,
                    onCheckedChange = { requested ->
                        if (requested && !s.bluetoothFullLyrics) bluetoothWarning = true
                        else if (!requested) user.updateSettings(user.settings.copy(bluetoothFullLyrics = false))
                    })
                AppSwitchPreference(title = { Text("与其他应用同时播放") },
                    description = "不主动抢占其他应用的音频焦点",
                    checked = s.simultaneousPlayback,
                    onCheckedChange = { user.updateSettings(user.settings.copy(simultaneousPlayback = it)) })
                AppSwitchPreference(title = { Text("蓝牙耳机断连时自动暂停播放") },
                    description = "蓝牙音频设备断开后暂停当前歌曲，切换到其他蓝牙设备时继续播放",
                    checked = s.pauseOnBluetoothDisconnect,
                    onCheckedChange = { user.updateSettings(user.settings.copy(pauseOnBluetoothDisconnect = it)) })
                GlasmioCascadeChoiceRow("歌曲衔接", s.transitionMode.label,
                    SongTransition.entries.map { it.label }) { label ->
                    val mode = SongTransition.entries.first { it.label == label }
                    user.updateSettings(user.settings.copy(transitionMode = mode))
                }
                AppSwitchPreference(title = { Text("预加载下一首") },
                    checked = s.preloadNext,
                    onCheckedChange = { user.updateSettings(user.settings.copy(preloadNext = it)) })
                if (s.preloadNext) {
                    AppSwitchPreference(title = { Text("允许计费网络预加载") },
                        description = "包括移动网络，会额外消耗流量",
                        checked = s.preloadOnMetered,
                        onCheckedChange = { user.updateSettings(user.settings.copy(preloadOnMetered = it)) })
                }
                GlasmioCascadeChoiceRow("优先播放音质", s.quality, listOf("FLAC", "320K", "128K"),
                    showTopSeparator = true) { user.updateSettings(user.settings.copy(quality = it)) }
            }
        }
        item { AppPreferenceGroupTitle("搜索设置") }
        item {
            AppGroupedList {
                AppSwitchPreference(title = { Text("显示热门搜索") },
                    checked = s.hotSearch,
                    showTopSeparator = false,
                    onCheckedChange = { user.updateSettings(s.copy(hotSearch = it)) })
                AppSwitchPreference(title = { Text("显示历史搜索记录") },
                    checked = s.searchHistory,
                    onCheckedChange = { user.updateSettings(s.copy(searchHistory = it)) })
                AppListRow("清空搜索历史", detail = "${user.searches.size} 条",
                    onClick = { clearHistoryConfirmation = true })
            }
        }
        item { AppPreferenceGroupTitle("数据与软件") }
        item {
            AppGroupedList {
                AppListRow("备份管理", subtitle = "歌单、收藏与播放历史", showTopSeparator = false,
                    onClick = onBackup, leading = { AppIcon(SfSymbol.Cloud, null) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow("存储空间管理",
                    onClick = onStorage, leading = { AppIcon("externaldrive", null) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow("下载设置", onClick = onDownloads,
                    leading = { AppIcon(SfSymbol.Download, null) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow("关于软件", detail = "3.1", onClick = onAbout,
                    leading = { AppIcon(SfSymbol.InfoCircle, null) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item {
            AppGroupedList {
                AppListRow("音源与网络", detail = "音源与网络",
                    showTopSeparator = false, onClick = onNetwork,
                    leading = { AppIcon("antenna.radiowaves.left.and.right", "音源与网络") },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
    }
    } // Settings list
    if (clearHistoryConfirmation) ConfirmClearSearchHistory(user) { clearHistoryConfirmation = false }
    if (bluetoothWarning) {
        AppAlertDialog(onDismissRequest = { bluetoothWarning = false },
            title = "开启完整蓝牙歌词前请确认",
            message = "警惕在驾驶途中观看歌词内容，一定要注意安全，避免出现意外事故！") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppButton(onClick = {
                    bluetoothWarning = false
                    user.updateSettings(user.settings.copy(bluetoothFullLyrics = true))
                }, modifier = Modifier.fillMaxWidth()) { Text("我已了解风险，仍要启用") }
                AppButton(onClick = { bluetoothWarning = false }, modifier = Modifier.fillMaxWidth()) {
                    Text("取消")
                }
            }
        }
    }
    if (picker == "scale") {
        AppAlertDialog(onDismissRequest = { picker = null }, title = "全局界面缩放设置",
            message = "调整软件全局的文本、卡片、按钮和列表尺寸；范围 60%—120%。") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("${scaleDraft.roundToInt()}%", style = AppTypography.title2)
                AppSlider(value = ((scaleDraft - 60f) / 60f).coerceIn(0f, 1f),
                    onValueChange = { scaleDraft = (60f + it * 60f).roundToInt().toFloat() })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("60%", style = AppTypography.caption1)
                    Text("120%", style = AppTypography.caption1)
                }
                AppButton(onClick = {
                    user.updateSettings(user.settings.copy(uiScalePercent = scaleDraft.roundToInt().coerceIn(60, 120)))
                    picker = null
                }, modifier = Modifier.fillMaxWidth()) { Text("应用缩放") }
            }
        }
    }
}

@Composable
fun NetworkSettingsScreen(user: UserData, state: LazyListState, padding: PaddingValues, collapse: () -> Float) {
    var sourceDialog by remember { mutableStateOf(false) }
    var inputUrl by remember { mutableStateOf("") }
    var sourceError by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = user.settings
    var refreshGeneration by remember { mutableIntStateOf(0) }
    // Each setting change/refresh owns a new state. A cancelled slow probe must
    // not publish a result for a previous automatic-selection setting.
    var route by remember(settings.autoSelectCurrentService, refreshGeneration) {
        mutableStateOf(CurrentMusicServices.ServiceRoute(
            CurrentMusicServices.selectedServer(context), null))
    }
    var refreshing by remember(settings.autoSelectCurrentService, refreshGeneration) {
        mutableStateOf(true)
    }
    LaunchedEffect(settings.autoSelectCurrentService, refreshGeneration) {
        try {
            route = CurrentMusicServices.measureServiceRoute(
                context.applicationContext, settings.autoSelectCurrentService)
        } finally { refreshing = false }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { LargeTitle("音源与网络", collapse) }
        item { AppPreferenceGroupTitle("音乐音源") }
        item {
            AppGroupedList {
                GlasmioCascadeChoiceRow("音源", settings.musicSource,
                    listOf("Current平台直连", "Nailong平台直连"), showTopSeparator = false) {
                    user.updateSettings(user.settings.copy(musicSource = it))
                }
                InfoNote(if (settings.musicSource == "Current平台直连")
                    "优先请求网易云平台直连音源；歌曲不支持或直连失败时，自动尝试奶龙音源清单中的可用音源。"
                else "使用奶龙服务器下发的音源清单；解析或播放失败时会自动重试其他已配置音源。")
            }
        }
        item { AppPreferenceGroupTitle("歌词来源") }
        item {
            AppGroupedList {
                GlasmioCascadeChoiceRow("歌词来源", settings.lyricSource,
                    listOf("自动择优·逐字优先", "CurrentMusic歌词"), showTopSeparator = false) {
                    user.updateSettings(user.settings.copy(lyricSource = it))
                }
                InfoNote(if (settings.lyricSource == "自动择优·逐字优先")
                    "自动比较平台歌词与 CurrentMusic 歌词，优先采用包含真实逐字时间轴的版本。"
                else "使用 CurrentMusic 服务的歌词；仅当歌曲能匹配网易云编号时可获取。")
            }
        }
        item { AppPreferenceGroupTitle("CurrentMusic 服务") }
        item {
            AppGroupedList {
                AppSwitchPreference(title = { Text("自动选择最优CurrentMusic服务") },
                    description = "按公开服务接口的连接延迟选择可用线路",
                    checked = settings.autoSelectCurrentService,
                    showTopSeparator = false,
                    onCheckedChange = { enabled ->
                        user.updateSettings(user.settings.copy(autoSelectCurrentService = enabled))
                    })
                AppListRow(if (refreshing) "正在测试 CurrentMusic 服务…" else "当前服务线路",
                    onClick = { if (!refreshing) refreshGeneration++ },
                    trailing = { AppIcon("arrow.clockwise", "重新测速", size = 16.dp) })
                // Zero-width break opportunities keep long unspaced URL segments inside
                // the preference group without altering the real connection address.
                val latencyLabel = when {
                    refreshing -> "测速中…"
                    route.latencyMs != null -> "${route.latencyMs} ms"
                    else -> "不可用"
                }
                Text(route.server.removeSuffix("/").chunked(16).joinToString("\u200B") + " · " + latencyLabel,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    style = AppTypography.footnote,
                    softWrap = true, overflow = TextOverflow.Clip,
                    color = LocalGlassColors.current.secondaryContent)
            }
        }
        item { AppPreferenceGroupTitle("自定义音源") }
        item {
            AppGroupedList {
                AppListRow("用户自定义音源接口", detail = "${user.customScriptUrls.size} 条",
                    showTopSeparator = false, onClick = { sourceDialog = true },
                    leading = { AppIcon("curlybraces", "用户自定义音源接口") },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
    }
    if (sourceDialog) {
        AppAlertDialog(onDismissRequest = { sourceDialog = false },
            title = "用户自定义音源",
            message = "可以添加 HTTPS .js 音源。请只使用可信脚本，它们会在受限运行环境中请求音频地址。") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(value = inputUrl, onValueChange = { inputUrl = it },
                    placeholder = "https://example.com/source.js")
                AppButton(onClick = {
                    if (user.addCustomScript(inputUrl.trim())) { inputUrl = ""; sourceError = "" }
                    else sourceError = "地址无效或已存在，仅接受 HTTPS .js 链接"
                }) { Text("添加") }
                if (sourceError.isNotBlank()) InfoNote(sourceError)
                user.customScriptUrls.forEach { url ->
                    AppListRow(url, onClick = { user.deleteCustomScript(url) },
                        trailing = { AppIcon("trash", "删除音源") })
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
    allPlatforms: Boolean = true, onAllPlatforms: (Boolean) -> Unit = {},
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
                Text("搜索", style = AppTypography.title2)
                PlatformSelector(platform, onPlatform)
            }
        }
        item(key = "search-scope") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onAllPlatforms(!allPlatforms) }) {
                Text(if (allPlatforms) "搜索范围：全部平台" else "搜索范围：${platform.title}")
            }
        }
        item(key = "search-types") {
            AppSegmentedControl(items = SearchKind.entries.map { it to it.label },
                selected = kind, onSelected = onKind)
        }
        if (query.isBlank()) {
            val showHot = user.settings.hotSearch
            val showHistory = user.settings.searchHistory
            val hot = if (showHot) hotWords.items.distinct() else emptyList()
            val history = if (showHistory) user.searches.toList() else emptyList()
            if (showHot || showHistory) {
                // Use the existing theme-dispatched typography, rows and buttons in both
                // columns. Lazy rows keep long lists cheap and share one scroll position.
                item(key = "search-overview-header") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (showHot) Column(Modifier.weight(1f)) {
                            Text("平台热搜", style = AppTypography.headline)
                            Text(platform.title, style = AppTypography.caption1,
                                color = LocalGlassColors.current.secondaryContent)
                            if (hotWords.note.isNotBlank()) Text(hotWords.note,
                                style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
                            else if (hot.isEmpty()) Text("暂无平台热搜",
                                style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
                        }
                        if (showHistory) Column(Modifier.weight(1f)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("最近搜索", modifier = Modifier.weight(1f), style = AppTypography.headline)
                                if (history.isNotEmpty()) AppIconButton(
                                    onClick = { clearHistoryConfirmation = true }, size = 32.dp) {
                                    AppIcon("trash", "清空搜索历史", size = 18.dp)
                                }
                            }
                            if (history.isEmpty()) Text("暂无最近搜索",
                                style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
                        }
                    }
                }
                items(count = maxOf(hot.size, history.size), key = { index -> "search-overview:$index" }) { index ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (showHot) Box(Modifier.weight(1f)) {
                            hot.getOrNull(index)?.let { word ->
                                AppListRow(word, modifier = appStandaloneRowBackground(),
                                    showTopSeparator = false, showDisclosure = false,
                                    onClick = { onKeyword(word) })
                            }
                        }
                        if (showHistory) Box(Modifier.weight(1f)) {
                            history.getOrNull(index)?.let { word ->
                                AppListRow(word, modifier = appStandaloneRowBackground(),
                                    showTopSeparator = false, showDisclosure = false,
                                    onClick = { onKeyword(word) })
                            }
                        }
                    }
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
                items(results.items.distinctBy { "${it.platform.key}:${it.id}" }, key = { "song:${it.platform.key}:${it.id}" }, contentType = { "song" }) { track ->
                    SongRow(track, user, onSong, showAlbum = true, searchResult = true)
                }
            } else {
                if (playlists.items.isNotEmpty()) item(key = "playlist-result-title") {
                    SectionHeader("歌单搜索结果", "已加载 ${playlists.items.size} 个 · 第 ${playlists.page} 页")
                }
                items(playlists.items.distinctBy { "${it.platform.key}:${it.id}:${it.kind}" }, key = { "playlist:${it.platform.key}:${it.id}:${it.kind}" }) { collection ->
                    AppListRow(collection.name, subtitle = collection.subtitle.ifBlank { collection.platform.title },
                        modifier = appStandaloneRowBackground(),
                        showTopSeparator = false,
                        leading = { Artwork(collection.cover, collection.platform, collection.name, Modifier.size(48.dp)) },
                        trailing = {
                            AppIconButton(onClick = { onSavePlaylist(collection) }, size = 40.dp) {
                                AppIcon(if (user.isCollectionSaved(collection)) "heart.fill" else "heart",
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
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = onLoadMore) {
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
               backdrop: Backdrop = LocalGlassBackdrop.current,
               collapseProgress: Float = if (compact) 1f else 0f,
               colorOsBackdrop: CouiLayerBackdrop? = null) {
    if (LocalColorOsFluidStyle.current) {
        ColorOsMiniPlayer(player, compact, collapseProgress, onExpand, onPrevious, onNext,
            onArtworkBoundsChanged, hideArtwork, modifier, colorOsBackdrop = colorOsBackdrop)
        return
    }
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
                AppIcon(SfSymbol.MusicNote, "欢迎使用奶龙音乐", size = 18.dp,
                    tint = LocalGlassColors.current.accent)
                Spacer(Modifier.width(9.dp))
                Text("欢迎使用奶龙音乐", style = AppTypography.subheadline,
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
                        Text(song.title, style = if (compact) AppTypography.caption1 else AppTypography.subheadline,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(song.artist.ifBlank { "未知歌手" }, style = if (compact) AppTypography.caption2 else AppTypography.caption1,
                            color = LocalGlassColors.current.secondaryContent,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    AppIconButton(onClick = { player.toggle() },
                        size = if (compact) 34.dp else 44.dp) {
                        AppIcon(if (player.playing) SfSymbol.PauseFilled else SfSymbol.PlayFilled,
                            if (player.playing) "暂停" else "播放", size = if (compact) 18.dp else 20.dp)
                    }
                }
                val trackColor = LocalGlassColors.current.separator
                val progressColor = LocalGlassColors.current.accent
                Canvas(Modifier.fillMaxWidth().padding(top = if (compact) 1.dp else 3.dp)
                    .height(2.dp).clip(Capsule())) {
                    val duration = player.duration
                    val progress = if (duration > 0)
                        (player.position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                    drawRect(trackColor)
                    drawRect(progressColor, size = androidx.compose.ui.geometry.Size(size.width * progress, size.height))
                }
            }
        }
    }
}

@Composable
internal fun ColorOsMiniPlayer(
    player: AudioPlayer,
    compact: Boolean,
    collapseProgress: Float,
    onExpand: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onArtworkBoundsChanged: (Rect?) -> Unit,
    hideArtwork: Boolean,
    modifier: Modifier,
    accessoryOnly: Boolean = false,
    colorOsBackdrop: CouiLayerBackdrop? = null,
) {
    val song = player.track
    val pointerKey = song?.let { "${it.platform.key}:${it.id}" } ?: "welcome"
    val fraction = collapseProgress.coerceIn(0f, 1f)
    var drag by remember(pointerKey) { mutableFloatStateOf(0f) }
    val expandNow by rememberUpdatedState(onExpand)
    val nextNow by rememberUpdatedState(onNext)
    val previousNow by rememberUpdatedState(onPrevious)
    val offset by animateFloatAsState(drag / 6f, animationSpec = spring(), label = "couiPlayerSwipe")
    val navShape = colorOsSurfaceShape(
        FloatingNavigationBarDefaults.Height / 2, COUIRoundCorner.CapsuleWeight)
    val provider = rememberColorOsViewBackdrop(colorOsBackdrop)
    val spec = FloatingNavigationBarDefaults.backdropSpec(COUITheme.colorScheme.isDark)
    val blur = remember(provider, spec, navShape) {
        provider?.materialBackdrop(spec, navShape) ?: Modifier
    }
    val surface = FloatingNavigationBarDefaults.color()
    // FloatingNavigationBarCapsule: shape -> sampled background (or opaque bar color).
    // Swipe transforms apply to the whole surface, including its edge and artwork.
    Box(
        modifier = modifier.graphicsLayer {
            translationX = if (accessoryOnly) 0f else offset
            scaleX = if (accessoryOnly) 1f else 1f + (kotlin.math.abs(offset) / 200f).coerceAtMost(.06f)
        }.pointerInput(pointerKey) {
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
        }.clip(navShape)
            .then(if (provider != null) blur else Modifier.background(surface, navShape))
            .clickable(enabled = song != null, onClick = onExpand),
    ) {
        if (accessoryOnly) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (song == null) {
                    COUIIcon(COUIIcons.Music, "暂无播放音乐", tint = COUITheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp))
                } else {
                    Artwork(song.cover, song.platform, song.title,
                        Modifier.size(36.dp)
                            .onGloballyPositioned { onArtworkBoundsChanged(it.boundsInRoot()) }
                            .graphicsLayer { alpha = if (hideArtwork) 0f else 1f },
                        circular = true, track = song)
                    // A small native COUI play/pause indicator preserves playback state
                    // without putting two overlapping touch targets into the accessory slot.
                    Box(Modifier.align(Alignment.BottomEnd).padding(2.dp).size(24.dp)
                        .clip(CircleShape).background(COUITheme.colorScheme.primary)
                        .clickable { player.toggle() },
                        contentAlignment = Alignment.Center) {
                        COUIIcon(if (player.playing) COUIIcons.Pause else COUIIcons.Play,
                            if (player.playing) "暂停" else "播放",
                            tint = COUITheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp))
                    }
                }
            }
        } else if (song == null) {
            Row(Modifier.fillMaxSize().padding(horizontal = 15.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                COUIIcon(COUIIcons.Music, "欢迎使用奶龙音乐", tint = COUITheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(9.dp))
                Text("欢迎使用奶龙音乐", style = COUITheme.textStyles.bodyM,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = COUITheme.colorScheme.labelPrimary)
            }
        } else {
            Column(Modifier.fillMaxSize().padding(
                horizontal = 12.dp - 4.dp * fraction,
                vertical = 4.dp - 2.dp * fraction),
                verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(song.cover, song.platform, song.title,
                        Modifier.size(43.dp - 13.dp * fraction)
                            .onGloballyPositioned { onArtworkBoundsChanged(it.boundsInRoot()) }
                            .graphicsLayer { alpha = if (hideArtwork) 0f else 1f }, track = song)
                    Spacer(Modifier.width(9.dp - 3.dp * fraction))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = if (compact) COUITheme.textStyles.bodyS else COUITheme.textStyles.bodyM,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = COUITheme.colorScheme.labelPrimary)
                        Text(song.artist.ifBlank { "未知歌手" }, style = COUITheme.textStyles.bodyXS,
                            color = COUITheme.colorScheme.labelSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    COUIIconButton(onClick = { player.toggle() },
                        modifier = Modifier.size(44.dp - 10.dp * fraction),
                        cornerRadius = (44.dp - 10.dp * fraction) / 2,
                        material = LocalCouiBlurEnabled.current, minWidth = 34.dp, minHeight = 34.dp) {
                        COUIIcon(if (player.playing) COUIIcons.Pause else COUIIcons.Play,
                            if (player.playing) "暂停" else "播放",
                            tint = COUITheme.colorScheme.labelPrimary,
                            modifier = Modifier.size(20.dp - 2.dp * fraction))
                    }
                }
                if (!compact) {
                    val duration = player.duration.coerceAtLeast(0)
                    IntentSlider(
                        value = if (duration > 0) (player.position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                        onValueChange = {},
                        modifier = Modifier.fillMaxWidth().height(16.dp),
                        enabled = false,
                        showThumb = false,
                        materialBackdrop = false,
                        playbackState = if (player.playing) IntentSliderPlaybackState.Playing
                            else IntentSliderPlaybackState.Paused,
                        size = IntentSliderSize.Small,
                        horizontalPadding = 2.dp,
                    )
                } else {
                    val progress = if (player.duration > 0)
                        (player.position.toFloat() / player.duration).coerceIn(0f, 1f) else 0f
                    val trackColor = COUITheme.colorScheme.divider
                    val progressColor = COUITheme.colorScheme.primary
                    Canvas(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape)) {
                        drawRect(trackColor)
                        drawRect(progressColor,
                            size = androidx.compose.ui.geometry.Size(size.width * progress, size.height))
                    }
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
    labelMode: String = "图标+文本",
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
                                if (labelMode != "仅文本") AppIcon(symbol, label,
                                    tint = if (selected) colors.accent else colors.content,
                                    size = if (rowHeight < 44.dp) 19.dp else 22.dp)
                                if (labelMode == "仅文本" || (labelMode != "仅图标" && rowHeight >= 44.dp))
                                    Text(label, style = AppTypography.caption2,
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
                if (labelMode == "仅文本") Text("搜索", style = AppTypography.caption1,
                    color = if (selectedKey == "search") colors.accent else colors.content)
                else AppIcon(SfSymbol.Search, "搜索", tint = if (selectedKey == "search") colors.accent else colors.content,
                    size = 22.dp)
            }
        }
    }
}

@Composable
private fun appStandaloneRowBackground(): Modifier =
    if (LocalColorOsFluidStyle.current) Modifier else Modifier.glasmioGroupedListBackground()

/** Overflow-only scrolling. COUI MarqueeText and GlasmioToolbarTitle supply the two timing profiles. */
@Composable
internal fun Modifier.appTextMarquee(): Modifier = if (LocalColorOsFluidStyle.current) {
    basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 0, initialDelayMillis = 1000,
        spacing = MarqueeSpacing(80.dp), velocity = 25.dp)
} else basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 1800, initialDelayMillis = 650)


/** Pride-lee settings/Download port, rendered exclusively with existing Glasmio / COUI controls. */
@Composable
internal fun DownloadSettingsScreen(user: UserData, state: LazyListState, padding: PaddingValues,
                                    collapse: () -> Float) {
    val settings = user.downloadSettings
    var editing by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var issue by remember { mutableStateOf("") }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { LargeTitle("下载设置", collapse) }
        item { AppPreferenceGroupTitle("下载文件") }
        item {
            AppGroupedList {
                AppListRow("下载路径", subtitle = settings.path, showTopSeparator = false,
                    onClick = { editing = "path"; draft = settings.path; issue = "" },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                GlasmioCascadeChoiceRow("默认下载音质", settings.quality.label,
                    DownloadQuality.entries.map { it.label }) { label ->
                    val quality = DownloadQuality.entries.first { it.label == label }
                    user.updateDownloadSettings(user.downloadSettings.copy(quality = quality))
                }
                AppListRow("文件命名格式", subtitle = settings.template,
                    onClick = { editing = "template"; draft = settings.template; issue = "" },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item {
            InfoNote("Android 13 及以上使用系统下载目录（Download）及其子目录。仅下载拥有授权的音频；下载使用当前已配置的 LX 音源和所选音质，音源不支持时不会自动切换音源或降低音质。")
        }
        item { AppPreferenceGroupTitle("附加选项") }
        item {
            AppGroupedList {
                AppSwitchPreference(title = { Text("写入歌曲标签（标题、歌手、专辑）") },
                    checked = settings.writeTags, showTopSeparator = false,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(writeTags = it)) })
                AppSwitchPreference(title = { Text("下载后写入专辑图片（如果可用）") },
                    checked = settings.embedPicture,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedPicture = it)) })
                AppSwitchPreference(title = { Text("下载后写入歌词（如果可用）") },
                    checked = settings.embedLyrics,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedLyrics = it)) })
                AppSwitchPreference(title = { Text("写入歌词翻译") },
                    checked = settings.embedTranslation, isEnabled = settings.embedLyrics,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedTranslation = it)) })
                AppSwitchPreference(title = { Text("写入歌词罗马音") },
                    checked = settings.embedRomanization, isEnabled = settings.embedLyrics,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedRomanization = it)) })
                AppSwitchPreference(title = { Text("写入增强歌词信息") },
                    checked = settings.embedEnhanced, isEnabled = settings.embedLyrics,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedEnhanced = it)) })
            }
        }
        item { InfoNote("部分音频格式不支持某些标签。写入失败会保留原始音频并提示；音质以音源实际提供为准。") }
        item { AppPreferenceGroupTitle("下载任务") }
        item {
            AppGroupedList {
                val tasks = SongDownloads.tasks.entries.toList().asReversed()
                if (tasks.isEmpty()) AppListRow("暂无下载任务", showTopSeparator = false)
                tasks.forEachIndexed { index, (key, task) ->
                    val status = when (task.status) {
                        DownloadStatus.WAITING -> "等待下载"
                        DownloadStatus.RUNNING -> "下载中" +
                            (task.progress?.let { " $it%" } ?: " ${(task.written / 1024)} KB") +
                            (if (task.speed > 0) " · ${task.speed / 1024} KB/s" else "")
                        DownloadStatus.WRITING -> "写入歌曲信息"
                        DownloadStatus.COMPLETED -> "已完成"
                        DownloadStatus.ERROR -> "下载失败"
                        DownloadStatus.CANCELLED -> "已取消"
                    }
                    AppListRow(task.title, subtitle = "${task.quality.label} · $status\n${task.message}",
                        showTopSeparator = index != 0,
                        trailing = {
                            AppIconButton(onClick = { if (task.active) SongDownloads.cancel(key) else SongDownloads.dismiss(key) },
                                size = 36.dp) {
                                AppIcon(if (task.active) "xmark" else "trash",
                                    if (task.active) "取消下载" else "移除任务记录", size = 16.dp)
                            }
                        })
                }
            }
        }
    }
    val field = editing
    if (field != null) {
        val isPath = field == "path"
        AppAlertDialog(onDismissRequest = { editing = null },
            title = if (isPath) "下载路径" else "文件命名格式",
            message = if (isPath) "填写 /storage/emulated/0/Download 或其子目录，不需要全盘文件访问权限。"
                else "支持歌名、歌手、专辑、音源、歌曲ID、音质，或 {name}、{singer}、{album}、{source}、{id}、{quality}。必须包含歌名，不填写扩展名。") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(draft, { draft = it; issue = "" }, Modifier.fillMaxWidth(),
                    placeholder = if (isPath) DownloadRules.DEFAULT_PATH else "歌名-歌手")
                if (isPath) AppButton(onClick = { draft = DownloadRules.DEFAULT_PATH; issue = "" },
                    modifier = Modifier.fillMaxWidth()) { Text("恢复默认路径") }
                else {
                    val presets = listOf("歌名-歌手", "歌名 - 歌手", "歌手 - 歌名", "歌名")
                    Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                        presets.forEach { preset ->
                            AppListRow(preset, onClick = { draft = preset; issue = "" },
                                trailing = { if (draft == preset) AppIcon("checkmark", "已选择", size = 16.dp) })
                        }
                    }
                    if (DownloadRules.validTemplate(draft)) Text("预览：" + DownloadRules.fileBase(draft,
                        "示例歌曲", "示例歌手", "示例专辑", "wy", "123", settings.quality.id) +
                        "." + DownloadRules.extension("", settings.quality.id, ""),
                        style = AppTypography.caption1)
                }
                if (issue.isNotBlank()) Text(issue, color = LocalGlassColors.current.destructive, style = AppTypography.caption1)
                AppButton(onClick = {
                    if (isPath) {
                        val path = DownloadRules.normalizedPath(draft)
                        if (path == null) issue = "路径必须是合法的 Download 目录或子目录"
                        else { user.updateDownloadSettings(user.downloadSettings.copy(path = path)); editing = null }
                    } else {
                        if (!DownloadRules.validTemplate(draft)) issue = "请检查命名格式：必须包含歌名且不能包含非法字符或扩展名"
                        else { user.updateDownloadSettings(user.downloadSettings.copy(template = draft.trim())); editing = null }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("保存") }
                AppButton(onClick = { editing = null }, modifier = Modifier.fillMaxWidth()) { Text("取消") }
            }
        }
    }
}
