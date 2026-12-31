package com.apple.android.music

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collect

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import kotlinx.coroutines.flow.first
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
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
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
import com.itos.coui.progressbar.ProgressBar as KitProgressBar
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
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
    Platform.QISHUI -> Color(0xFF2CCF8A)
    Platform.BILIBILI -> Color(0xFF00AEEC)
}

/** Bounded thumbnail decoding + 24 MiB in-memory cache. No external image/UI library. */
internal object ArtworkCache {
    private val slots = Semaphore(2)
    private val requestLocks = Array(32) { Mutex() }
    private val failures = LruCache<String, Long>(500)
    private data class CoverLookup(val url:String,val expiresAt:Long)
    private val coverLookups = LruCache<String, CoverLookup>(512)
    private val labelTouches = LruCache<String, Long>(512)
    private val coverFallbacks = Semaphore(2)
    private val warmLock = Any()
    private val pending = LinkedHashMap<String, Boolean>()
    private val warmSignal = Channel<Unit>(Channel.CONFLATED)
    private val warmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var warming: String? = null
    private val warmWorker = warmScope.launch(start = CoroutineStart.LAZY) {
        for (signal in warmSignal) {
            while (true) {
                InteractionNetworkGate.awaitIdle()
                val url = synchronized(warmLock) {
                    val next = pending.entries.firstOrNull { it.value } ?: pending.entries.firstOrNull()
                    next?.key?.also { pending.remove(it); warming = it }
                } ?: break
                try {
                    load(url, cacheOnly = true)
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // Optional artwork must never stop the metadata worker.
                } finally {
                    synchronized(warmLock) { warming = null }
                }
            }
        }
    }

    // LX separates image resources from audio. A single idle worker leaves the other
    // download slot available for visible rows; saved playlists jump ahead of discovery pages.
    fun warm(urls: Sequence<String>, priority: Boolean = false) {
        synchronized(warmLock) {
            urls.filter { it.startsWith("https://") && it.length <= 2048 }.distinct().take(320).forEach { url ->
                if (url == warming || images.get(url) != null || images.get(imageKey(url, 192)) != null) return@forEach
                pending[url] = priority || pending[url] == true
                if (pending.size > 320) {
                    val oldest = pending.entries.firstOrNull { !it.value } ?: pending.entries.first()
                    pending.remove(oldest.key)
                }
            }
            if (pending.isEmpty()) return
        }
        warmWorker.start()
        warmSignal.trySend(Unit)
    }

    val images = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun clearMemory() {
        synchronized(warmLock) { pending.clear() }
        images.evictAll()
        failures.evictAll()
        coverLookups.evictAll()
        labelTouches.evictAll()
    }

    private fun lockFor(key: String) = requestLocks[(key.hashCode() and Int.MAX_VALUE) % requestLocks.size]

    suspend fun coverFor(song: MusicTrack): String = withContext(Dispatchers.IO) {
        val key = "${song.platform.key}:${song.id}"
        lockFor(key).withLock { slots.withPermit { MusicCatalogAdapters.resolveSongCover(song) } }
    }

    suspend fun coverForRow(song:MusicTrack, publicMetadata:Boolean):String = withContext(Dispatchers.IO) {
        val key = "${song.platform.key}:${song.id}:$publicMetadata"
        lockFor("cover:$key").withLock {
            val now=SystemClock.elapsedRealtime()
            coverLookups.get(key)?.takeIf { it.expiresAt>now }?.let { return@withLock it.url }
            val found=coverFallbacks.withPermit {
                // Keep network fallback separate from bitmap decoding slots.
                try {
                    if(publicMetadata) CommunityMetadata.cover(song)
                    else MusicCatalogAdapters.resolveSongCover(song.copy(cover=""))
                } catch(c: kotlinx.coroutines.CancellationException) { throw c }
                catch(_:Exception) { "" }
            }
            coverLookups.put(key,CoverLookup(found,SystemClock.elapsedRealtime()+
                if(found.isBlank()) 120_000L else 20*60_000L))
            found
        }
    }

    private fun labelOnce(context:Context,url:String,label:String) {
        if(label.isBlank())return
        val key="$url|$label"
        val now=SystemClock.elapsedRealtime()
        if((labelTouches.get(key)?:Long.MIN_VALUE)>now-60_000L)return
        MusicResourceCache.label(context,"artworks",url,label)
        labelTouches.put(key,now)
    }

    private fun imageKey(url: String, thumbnailPx: Int) = if (thumbnailPx == 360) url else "$thumbnailPx:$url"
    fun cached(url: String, thumbnailPx: Int): Bitmap? = images.get(imageKey(url, thumbnailPx))
        ?: if (thumbnailPx < 360) images.get(url) else null

    suspend fun load(url: String, label: String = "", thumbnailPx: Int = 360): Bitmap? =
        load(url, label, cacheOnly = false, thumbnailPx = thumbnailPx)

    private suspend fun load(url: String, label: String = "", cacheOnly: Boolean, thumbnailPx: Int = 360): Bitmap? {
        if (!url.startsWith("https://") || url.length > 2048) return null
        val context = MusicRuntime.appContext ?: return null
        return withContext(Dispatchers.IO) {
            lockFor(url).withLock {
                cached(url, thumbnailPx)?.let {
                    labelOnce(context, url, label)
                    return@withLock it
                }
                if (cacheOnly && MusicResourceCache.hasArtwork(context, url)) return@withLock null
                if ((failures.get(url) ?: 0L) > SystemClock.elapsedRealtime()) return@withLock null
                slots.withPermit {
                    val disk = MusicResourceCache.read(context, "artworks", url)
                    val bitmap = disk?.let { decodeThumbnail(it, thumbnailPx) } ?: kotlinx.coroutines.runInterruptible { download(context, url, label, thumbnailPx) }
                    if (disk != null) labelOnce(context, url, label)
                    if (bitmap != null && !cacheOnly) images.put(imageKey(url, thumbnailPx), bitmap)
                    if (bitmap == null) failures.put(url, SystemClock.elapsedRealtime() + 5 * 60_000L)
                    bitmap
                }
            }
        }
    }

    private fun decodeThumbnail(bytes: ByteArray, thumbnailPx: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        // Reject abnormal image dimensions before the native decoder allocates pixels.
        if (options.outWidth > 32_768 || options.outHeight > 32_768) return null
        var sample = 1
        while (options.outWidth / sample > thumbnailPx || options.outHeight / sample > thumbnailPx) sample *= 2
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

    private fun download(context: Context, url: String, label: String, thumbnailPx: Int): Bitmap? {
        if (!SafeNet.validHttps(url)) return null
        return try {
            val request = okhttp3.Request.Builder().url(url).build()
            SourceTransport.client(5_000, 8_000, redirects = true).newCall(request).execute().use { response ->
                if (!response.isSuccessful || response.header("Content-Type")?.contains("image", ignoreCase = true) == false) return null
                val bytes = response.body?.byteStream()?.use { InteractionNetworkGate.readLimited(it, 1500000, false) } ?: return null
                if (bytes.size > 1500000) return null
                decodeThumbnail(bytes, thumbnailPx)?.also { MusicResourceCache.write(context, "artworks", url, bytes, label) }
            }
        } catch (_: Exception) { null }
    }
}

@Composable
internal fun rememberArtworkBitmap(url: String, track: MusicTrack? = null, label: String = "", thumbnailPx: Int = 360): Bitmap? {
    val context = LocalContext.current.applicationContext
    val localUri = track?.playableUri?.takeIf { it.startsWith("content://") }
    // Expiring streaming URLs are unrelated to cover identity and should never flash a placeholder.
    val bitmap = remember(context, url, track?.platform, track?.id, localUri, thumbnailPx) {
        mutableStateOf(if (localUri == null) ArtworkCache.cached(url, thumbnailPx) else LocalArtwork.cached(localUri,thumbnailPx))
    }
    val user = remember(context) { MusicRuntime.user(context) }
    val publicMetadata by remember(user) { derivedStateOf { user.settings.playerLyrics.publicMetadata } }
    LaunchedEffect(bitmap, publicMetadata) {
        if (bitmap.value != null) return@LaunchedEffect
        bitmap.value = when {
            localUri != null -> withContext(Dispatchers.IO) {
                val archived = track?.let { ListenSave.assetUri(context, it, "cover") }
                archived?.let { ListenSave.decodeCover(context, it, thumbnailPx) } ?: LocalArtwork.load(context, localUri, thumbnailPx)
            }
            else -> {
                ArtworkCache.load(url, track?.let { "${it.title} · ${it.artist}" } ?: label, thumbnailPx) ?: track?.let { song ->
                    val alternate = ArtworkCache.coverForRow(song, publicMetadata = false)
                    val native = if (alternate.isNotBlank() && alternate != url)
                        ArtworkCache.load(alternate, "${song.title} · ${song.artist}", thumbnailPx) else null
                    native ?: if (publicMetadata) {
                        val fallback = ArtworkCache.coverForRow(song, publicMetadata = true)
                        if (fallback.isNotBlank() && fallback != alternate && fallback != url)
                            ArtworkCache.load(fallback, "${song.title} · ${song.artist}", thumbnailPx)
                        else null
                    } else null
                }
            }
        }
    }
    return bitmap.value
}

@Composable
internal fun rememberArtworkSource(url: String, track: MusicTrack?): String = remember(url, track?.extra) {
    MusicApi.artworkUrl(url).ifBlank {
        track?.let { song -> runCatching {
            MusicApi.artworkUrl(org.json.JSONObject(song.extra).optString("img"))
        }.getOrDefault("") }.orEmpty()
    }
}

@Composable
internal fun Artwork(
    url: String, platform: Platform, fallback: String,
    modifier: Modifier = Modifier, circular: Boolean = false, track: MusicTrack? = null, thumbnailPx: Int = 360,
    edgeToEdge: Boolean = false
) {
    val artworkUrl = rememberArtworkSource(url, track)
    val bitmap = rememberArtworkBitmap(artworkUrl, track, fallback, thumbnailPx)
    val shape = if (edgeToEdge) androidx.compose.ui.graphics.RectangleShape else if (circular) CircleShape else RoundedCornerShape(12.dp)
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
        } else if (platform == Platform.BILIBILI && url.isBlank() && fallback == Platform.BILIBILI.title && track == null) {
            Image(androidx.compose.ui.res.painterResource(R.drawable.nlmusic_platform_bilibili),
                contentDescription = fallback, modifier = Modifier.fillMaxSize(.85f))
        } else if (platform == Platform.QISHUI && url.isBlank() && fallback == Platform.QISHUI.title && track == null) {
            Image(androidx.compose.ui.res.painterResource(R.drawable.nlmusic_platform_soda),
                contentDescription = fallback, modifier = Modifier.fillMaxSize(.78f),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (colorOs) COUITheme.colorScheme.labelPrimary else Color.White))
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
    // A song row is an opaque list cell, not a backdrop source. Its own
    // repeated optical capture is unnecessary; visible chrome stays live.
    AppIconButton(onClick = { user.addFavorite(song) }, sampleBackdrop = false, size = 44.dp) {
        AppIcon(if (selected) "heart.fill" else "heart",
            if (selected) "取消收藏" else "收藏",
            tint = if (selected) Color(0xFFEA394B) else LocalGlassColors.current.content, size = 22.dp)
    }
}

/** One virtualized row = one Glasmio grouped cell; never eagerly compose 300 songs. */
@Composable
internal fun SongRow(song: MusicTrack, user: UserData, onSong: (MusicTrack) -> Unit,
                    favorite: Boolean = true, onRemove: (() -> Unit)? = null, showAlbum: Boolean = false, searchResult: Boolean = false,
                    allowDownload: Boolean = true, onMoveFavorite: (() -> Unit)? = null, shortSource: Boolean = false,
                    lyricQuery: String? = null, sortDetail: String? = null,
                    player: AudioPlayer? = null) {
    val context = LocalContext.current.applicationContext
    val rowPlayer = player ?: remember(context) { MusicRuntime.player(context) }
    // Match the uploaded Glasmio IosLists grouped row (68dp / 16dp spacing),
    // but render a rich subtitle so the source prefix can really be bold.
    val badge = when {
        song.playableUri.startsWith("content://") -> "本地"
        shortSource -> song.platform.shortLabel
        searchResult -> song.platform.shortLabel.uppercase(java.util.Locale.ROOT)
        song.platform == Platform.NETEASE -> "网易云"
        else -> song.platform.title
    }
    val lyricSnippet = if (lyricQuery != null) rememberSearchLyricSnippet(song, lyricQuery) else null
    val displayed by remember(user, song) { derivedStateOf { user.withLibraryCover(song) } }
    val alternate by remember(user, song) { derivedStateOf {
        user.libraryAudioSource(song)?.takeIf { MusicRuntime.verifiedVersionMatch(song, it) }
    } }
    val source = alternate?.let { "$badge → ${if (shortSource) it.platform.shortLabel else it.platform.title}" } ?: badge
    val colors = LocalGlassColors.current
    val feedback = rememberTapFeedback()
    val longPress = rememberLibraryLongPress()
    var quickMenu by remember(song.libraryKey) { mutableStateOf(false) }
    val rowState = rememberSongRowState(song, rowPlayer)
    val rowBackground = if (LocalColorOsFluidStyle.current) {
        val shape = colorOsSurfaceShape(CardDefaults.CornerRadius, COUIRoundCorner.Normal.Weight)
        Modifier.clip(shape).background(if (LocalTransparentBackgroundControls.current) Color.Transparent else COUITheme.colorScheme.card, shape)
    } else appStandaloneRowBackground()
    Row(Modifier.fillMaxWidth().heightIn(min = if (lyricSnippet != null) 140.dp else if (showAlbum) 84.dp else 68.dp)
        .then(rowBackground)
        .then(if (rowState.current) Modifier.background(colors.accent.copy(alpha = .18f), RoundedCornerShape(16.dp)) else Modifier)
        .combinedClickable(onClick = { feedback(); onSong(song) },
            onLongClick = { longPress(); quickMenu = true }, onLongClickLabel = "歌曲快捷操作")
        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        val thumbnailPx = with(LocalDensity.current) { if (48.dp.toPx() <= 192f) 192 else 360 }
        Artwork(displayed.cover, song.platform, song.title, Modifier.size(48.dp), track = displayed, thumbnailPx = thumbnailPx)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, modifier = Modifier.fillMaxWidth(), style = AppTypography.body, color = if (rowState.current) colors.accent else colors.content,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            val artistPrefix = androidx.compose.ui.res.stringResource(R.string.ui_artist_prefix)
            val unknownArtist = androidx.compose.ui.res.stringResource(R.string.ui_unknown_artist)
            val unknownAlbum = androidx.compose.ui.res.stringResource(R.string.ui_unknown_album)
            val subtitle = remember(source, song.artist, showAlbum, colors.content, artistPrefix, unknownArtist) { buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.content)) { append(source) }
                append("  ")
                if (showAlbum) append(artistPrefix)
                append(song.artist.ifBlank { unknownArtist })
            } }
            Text(subtitle, modifier = Modifier.fillMaxWidth(), style = AppTypography.subheadline, color = colors.secondaryContent,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            if (showAlbum) Text(androidx.compose.ui.res.stringResource(R.string.ui_album_prefix, song.albumName.ifBlank { unknownAlbum }),
                modifier = Modifier.fillMaxWidth(), style = AppTypography.caption1, color = colors.secondaryContent,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            SongRowStatus(rowState, sortDetail)
            if (lyricSnippet != null) Text(
                SearchLyricSnippet.highlight("歌词：$lyricSnippet", lyricQuery.orEmpty(), colors.accent),
                modifier = Modifier.fillMaxWidth().padding(top = 3.dp), style = AppTypography.caption1,
                color = colors.secondaryContent, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        if (onMoveFavorite != null) AppIconButton(onClick = onMoveFavorite, size = 44.dp, sampleBackdrop = false) {
            AppIcon(if (user.isFavorite(song)) "heart.fill" else "heart", if (user.isFavorite(song)) "已收藏 ${song.title}" else "收藏 ${song.title}", tint = if (user.isFavorite(song)) Color(0xFFEA394B) else colors.secondaryContent, size = 21.dp)
        }
        if (onRemove != null) {
            AppIconButton(onClick = onRemove, size = 44.dp) {
                AppIcon("trash", "删除 ${song.title}", tint = colors.secondaryContent, size = 19.dp)
            }
        }
        if (favorite && onMoveFavorite == null) AppIconButton(onClick = { user.addFavorite(song) }, size = 44.dp, sampleBackdrop = false) {
            val saved = user.isFavorite(song)
            AppIcon(if (saved) "heart.fill" else "heart", if (saved) "取消收藏 ${song.title}" else "收藏 ${song.title}",
                tint = if (saved) Color(0xFFEA394B) else colors.secondaryContent, size = 21.dp)
        }
        if (allowDownload && SongDownloads.canDownload(song)) AppIconButton(
            onClick = { DownloadConfirmations.song(song, user.downloadSettings) }, size = 44.dp, sampleBackdrop = false) {
            AppIcon("arrow.down.circle", "下载 ${song.title}", tint = colors.secondaryContent, size = 21.dp)
        }
        AppIconButton(onClick = { quickMenu = true }, size = 44.dp, sampleBackdrop = false) {
            AppIcon("ellipsis", "更多 ${song.title}", modifier = Modifier.rotate(90f), tint = colors.secondaryContent, size = 22.dp)
        }
    }
    if (quickMenu) SongQuickActions(song, user, { onSong(song) }, allowDownload) { quickMenu = false }
}

@Composable
fun PlatformSelector(selected: Platform, onSelect: (Platform) -> Unit) {
    val feedback = rememberTapFeedback()
    if (LocalColorOsFluidStyle.current) {
        val entry = remember(selected, onSelect) {
            DropdownEntry(
                items = Platform.entries.map { platform ->
                    DropdownItem(
                        text = platform.title,
                        selected = platform == selected,
                        onClick = { feedback(); onSelect(platform) },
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
                        onClick = { feedback(); onSelect(platform); menu = false }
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
internal fun GlasmioCascadeChoiceRow(
    title: String, value: String, choices: List<String>,
    showTopSeparator: Boolean = true, onSelect: (String) -> Unit,
) {
    val feedback = rememberTapFeedback()
    if (LocalColorOsFluidStyle.current) {
        Box(Modifier.settingSearchAnchor(title)) { ColorOsChoice(title, value, choices, showTopSeparator, onSelect) }
    } else {
        var open by remember { mutableStateOf(false) }
        var anchor by remember { mutableStateOf<Rect?>(null) }
        AppListRow(localizedLabel(title), detail = localizedLabel(value), showTopSeparator = showTopSeparator,
            modifier = Modifier.onGloballyPositioned { anchor = it.boundsInWindow() },
            onClick = { open = true },
            trailing = { AppIcon("chevron.up.chevron.down", androidx.compose.ui.res.stringResource(R.string.localized_22baf5d89ca4), size = 15.dp,
                tint = LocalGlassColors.current.secondaryContent) })
        if (open) {
            GlasmioCascadingMenu(
                anchorBounds = anchor,
                items = choices.map { choice -> GlasmioCascadingMenuItem(
                    title = localizedLabel(choice),
                    icon = {
                        if (choice == value) AppIcon("checkmark", androidx.compose.ui.res.stringResource(R.string.ui_selected), size = 17.dp)
                        else Spacer(Modifier.size(17.dp))
                    },
                    onClick = { feedback(); onSelect(choice); open = false },
                ) },
                title = localizedLabel(title),
                expandedDescription = "选择$title",
                collapsedDescription = "收起${title}选项",
                onDismiss = { open = false },
            )
        }
    }
}

/** COUI grouped dropdown and Glasmio nested menu share the same independent page preferences. */
@Composable
internal fun CollectionDisplayMenu(user: UserData) {
    val feedback = rememberTapFeedback()
    val settings = user.settings
    val columns = settings.columns
    val grid = settings.homeGrid
    fun setColumns(value: Int) { feedback(); user.updateSettings(user.settings.copy(columns = value)) }
    fun setGrid(value: Boolean) { feedback(); user.updateSettings(user.settings.copy(homeGrid = value)) }
    if (LocalColorOsFluidStyle.current) {
        OverlayIconDropdownMenu(entries = buildList {
            add(DropdownEntry(title = "列表样式", items = listOf(false, true).map { value ->
                DropdownItem(text = if (value) "宫格" else "列表", selected = grid == value,
                    onClick = { setGrid(value) }) }))
            if (grid) add(DropdownEntry(title = "展示列数", items = (2..4).map { n ->
                DropdownItem(text = "${n}列", selected = n == columns, onClick = { setColumns(n) }) }))
        }) { AppIcon("square.grid.2x2", androidx.compose.ui.res.stringResource(R.string.localized_7ce72c08ff9c), size = 20.dp) }
        return
    }
    var open by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    Box(Modifier.onGloballyPositioned { anchor = it.boundsInWindow() }) {
        AppToolbarIconButton(onClick = { open = true }) { AppIcon("square.grid.2x2", androidx.compose.ui.res.stringResource(R.string.localized_7ce72c08ff9c), size = 20.dp) }
        if (open) GlasmioCascadingMenu(anchorBounds = anchor, title = "展示设置",
            expandedDescription = "展示设置", collapsedDescription = "关闭展示设置", onDismiss = { open = false },
            items = buildList {
                add(GlasmioCascadingMenuItem(title = "列表样式", subtitle = if (grid) "宫格" else "列表",
                    children = listOf(false, true).map { value -> GlasmioCascadingMenuItem(
                        title = if (value) "宫格" else "列表", systemName = if (grid == value) "checkmark" else null,
                        onClick = { setGrid(value) }) }))
                if (grid) add(GlasmioCascadingMenuItem(title = "展示列数", subtitle = "${columns}列",
                    children = (2..4).map { n -> GlasmioCascadingMenuItem(title = "${n}列",
                        systemName = if (n == columns) "checkmark" else null, onClick = { setColumns(n) }) }))
            })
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
internal fun SectionHeader(title: String, detail: String = "", expanded: Boolean? = null, onToggle: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp)) {
        if (expanded == null || onToggle == null) {
            Text(title, style = AppTypography.title2, fontWeight = FontWeight.SemiBold)
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = AppTypography.title2, fontWeight = FontWeight.SemiBold)
            AppButton(onClick = onToggle, size = GlasmioButtonSize.Small) {
                Text(if (expanded) "收起" else "展开")
                Spacer(Modifier.width(4.dp))
                AppIcon(if (expanded) "chevron.up" else "chevron.down", null, size = 14.dp)
            }
        }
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
        verticalArrangement = Arrangement.spacedBy(if (cards) 12.dp else 9.dp), flingBehavior = appScrollFlingBehavior()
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
private fun CollectionArtwork(card: MusicCollection, modifier: Modifier) {
    val cardShape = if (LocalColorOsFluidStyle.current)
        colorOsSurfaceShape(CardDefaults.CornerRadius, COUIRoundCorner.Normal.Weight)
    else com.kyant.capsule.ContinuousRoundedRectangle(io.github.neoruaa.glasmio.core.LocalGlassDimensions.current.regularCornerRadius)
    Box(modifier.clip(cardShape)) {
        if (card.kind == CollectionKind.BOARD && card.cover.isBlank() &&
            card.platform in setOf(Platform.KUWO, Platform.MIGU)) {
            Box(Modifier.matchParentSize().background(platformAccent(card.platform)), contentAlignment = Alignment.Center) {
                Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AppIcon("chart.bar.xaxis", null, tint = Color.White, size = 24.dp)
                    Text(card.name, color = Color.White, style = AppTypography.headline, maxLines = 2)
                }
            }
        } else Artwork(card.cover, card.platform, card.name, Modifier.matchParentSize(), edgeToEdge = true)
        card.playCount?.takeIf { it >= 0 && card.kind == CollectionKind.PLAYLIST }?.let { count ->
            Text(formatPlayCount(count), modifier = Modifier.align(Alignment.BottomStart)
                .background(Color.Black.copy(alpha = .66f), RoundedCornerShape(topEnd = 6.dp))
                .padding(horizontal = 4.dp, vertical = 2.dp), color = Color.White,
                style = AppTypography.caption2, maxLines = 1)
        }
    }
}

@Composable
private fun CollectionCard(card: MusicCollection, onClick: () -> Unit, modifier: Modifier,
                           saved: Boolean, onSave: (MusicCollection) -> Unit) {
    var quickMenu by remember(card.platform, card.id, card.kind) { mutableStateOf(false) }
    val feedback = rememberTapFeedback()
    val longPress = rememberLibraryLongPress()
    AppCard(modifier = modifier.combinedClickable(onClick = { feedback(); onClick() },
        onLongClick = { longPress(); quickMenu = true }, onLongClickLabel = "歌单快捷操作")) {
        Box(Modifier.fillMaxWidth().padding(5.dp)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                CollectionArtwork(card, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(card.name, modifier = Modifier.fillMaxWidth(), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, minLines = 2, style = AppTypography.caption1)
                if (card.subtitle.isNotBlank()) {
                    Text(card.subtitle, style = AppTypography.caption2, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = LocalGlassColors.current.secondaryContent)
                }
            }
            val cardRadius = if (LocalColorOsFluidStyle.current) CardDefaults.CornerRadius
                else io.github.neoruaa.glasmio.core.LocalGlassDimensions.current.regularCornerRadius
            AppIconButton(onClick = { onSave(card) },
                modifier = Modifier.align(Alignment.TopEnd).padding(3.dp), size = 34.dp,
                cornerRadius = cardRadius.coerceAtMost(17.dp), sampleBackdrop = false) {
                AppIcon(if (saved) "heart.fill" else "heart", "${if (saved) "取消收藏" else "收藏"}${if (card.kind == CollectionKind.BOARD) "排行榜" else "歌单"}",
                    size = 19.dp, tint = if (saved) Color(0xFFEA394B) else LocalGlassColors.current.content)
            }
        }
    }
    if (quickMenu) CollectionQuickActions(card, onClick, saved, { onSave(card) }) { quickMenu = false }
}

private fun LazyListScope.collectionGrid(
    keyPrefix: String, cards: List<MusicCollection>, columns: Int, grid: Boolean,
    isSaved: (MusicCollection) -> Boolean, onSave: (MusicCollection) -> Unit,
    onOpen: (MusicCollection) -> Unit,
) {
    if (!grid) {
        items(cards.size, key = { i -> "$keyPrefix-list-${cards[i].platform.key}-${cards[i].id}-$i" }, contentType = { "collection-list" }) { i ->
            val card = cards[i]
            var quickMenu by remember(card.platform, card.id, card.kind) { mutableStateOf(false) }
            val feedback = rememberTapFeedback()
            val longPress = rememberLibraryLongPress()
            AppCard(Modifier.fillMaxWidth().combinedClickable(onClick = { feedback(); onOpen(card) },
                onLongClick = { longPress(); quickMenu = true }, onLongClickLabel = "歌单快捷操作")) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CollectionArtwork(card, Modifier.size(56.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(card.name, style = AppTypography.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (card.subtitle.isNotBlank()) Text(card.subtitle, style = AppTypography.caption1,
                            color = LocalGlassColors.current.secondaryContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val saved = isSaved(card)
                    AppIconButton(onClick = { onSave(card) }, size = 40.dp, sampleBackdrop = false) {
                        AppIcon(if (saved) "heart.fill" else "heart", if (saved) "取消收藏" else "收藏",
                            tint = if (saved) Color(0xFFEA394B) else LocalGlassColors.current.content, size = 20.dp)
                    }
                }
            }
            if (quickMenu) CollectionQuickActions(card, { onOpen(card) }, isSaved(card), { onSave(card) }) { quickMenu = false }
        }
        return
    }
    val rows = cards.chunked(columns.coerceIn(2, 4))
    items(rows.size, key = { i -> "$keyPrefix-$i" }, contentType = { "collection-grid" }) { i ->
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
    state: LazyListState, padding: PaddingValues, collapse: () -> Float, columns: Int, grid: Boolean,
    daily: ResultPage<MusicTrack>, dailyLoading: Boolean, currentTrack: MusicTrack?, playing: Boolean,
    dailyPlatform: Platform,
    onDailyPlay: (List<MusicTrack>, Int) -> Unit, onDailyRetry: () -> Unit,
    onHomeTitleBounds: ((Rect) -> Unit)? = null,
    chartPage: Int, onChartPage: (Int) -> Unit,
    featuredPage: Int, onFeaturedPrev: () -> Unit, onFeaturedNext: () -> Unit,
    isSaved: (MusicCollection) -> Boolean, onSave: (MusicCollection) -> Unit,
    onOpen: (MusicCollection) -> Unit,
    loadingMoreFeatured: Boolean,
    hideHomeTitle: Boolean = false,
    homeTitleAlpha: () -> Float = { 1f },
    qishuiMode: String = "default",
    onQishuiMode: (String) -> Unit = {},
    qishuiModes: List<QishuiListeningMode> = QISHUI_BASE_MODES,
    qishuiModesNote: String = "",
    catalogPlatform: Platform = dailyPlatform,
    onBiliAccountChanged: () -> Unit = {},
) {
    // Only nine cards of each category enter the Glasmio lazy grid on a page.
    // The next featured API batch is fetched when the next nine are not yet cached.
    val chartPages = ((charts.items.size + 8) / 9).coerceAtLeast(1)
    val currentChartPage = chartPage.coerceIn(1, chartPages)
    val currentFeaturedPage = featuredPage.coerceAtLeast(1)
    val chartCards = remember(charts.items, currentChartPage) { charts.items.drop((currentChartPage - 1) * 9).take(9) }
    val featuredCards = remember(featured.items, currentFeaturedPage) { featured.items.drop((currentFeaturedPage - 1) * 9).take(9) }
    val hasMoreFeatured = featured.items.size > currentFeaturedPage * 9 || featured.hasMore
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(12.dp), flingBehavior = appScrollFlingBehavior()) {
        item(key = "title") {
            Box(Modifier.fillMaxWidth().graphicsLayer {
                // Crossfade only the last 15% of the launch wordmark's measured flight.
                alpha = if (hideHomeTitle) homeTitleAlpha() else 1f
            }) {
                LargeTitle("Nailong Music", collapse, onBoundsChanged = onHomeTitleBounds)
            }
        }
        item(key = "daily-recommendations") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DailyRecommendationHero(daily, dailyLoading, currentTrack, playing, onDailyPlay, onDailyRetry, dailyPlatform)
                HomeUpdatedAt(daily.updatedAt)
            }
        }
        if (catalogPlatform == Platform.QISHUI) {
            item(key = "qishui-scenes-heading") { SectionHeader(androidx.compose.ui.res.stringResource(R.string.ui_audit_d91ffb87fe65)) }
            if (qishuiModesNote.isNotBlank()) item(key = "qishui-scenes-note") { InfoNote(qishuiModesNote) }
            qishuiModes.groupBy { it.group }.entries.forEachIndexed { groupIndex, (group, modes) ->
                if (group.isNotBlank()) item(key = "qishui-group-$groupIndex") { SectionHeader(group) }
                if (grid) {
                    val rows = modes.chunked(columns.coerceIn(2, 4))
                    items(rows.size, key = { "scene-grid-$groupIndex-$it" }) { index ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rows[index].forEach { mode ->
                                AppCard(Modifier.weight(1f), onClick = { onQishuiMode(mode.key) }) {
                                    Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        QishuiSceneArtwork(mode)
                                        Text(mode.title + if (sameQishuiMode(mode.key, qishuiMode)) " · 当前" else "",
                                            style = AppTypography.caption1, maxLines = 2)
                                    }
                                }
                            }
                            repeat(columns.coerceIn(2, 4) - rows[index].size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                } else {
                    items(modes.size, key = { "scene-list-${modes[it].key}" }) { index ->
                        val mode = modes[index]
                        AppCard(Modifier.fillMaxWidth(), onClick = { onQishuiMode(mode.key) }) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(56.dp)) { QishuiSceneArtwork(mode) }
                                Spacer(Modifier.width(12.dp))
                                Text(mode.title + if (sameQishuiMode(mode.key, qishuiMode)) " · 当前" else "", style = AppTypography.body)
                            }
                        }
                    }
                }
            }
            val sceneTitle = qishuiModes.firstOrNull { sameQishuiMode(it.key, qishuiMode) }?.title ?: "场景推荐"
            item(key = "qishui-feed-heading") { SectionHeader(sceneTitle) }
            if (dailyLoading && daily.items.isEmpty()) item(key = "qishui-feed-loading") { LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_e594a0b7985d)) }
            else if (daily.items.isEmpty()) item(key = "qishui-feed-empty") {
                AppGroupedList { AppListRow(daily.note.ifBlank { "暂无场景推荐" }, onClick = onDailyRetry, showTopSeparator = false) }
            }
            else items(daily.items.size, key = { "qishui-feed-${daily.items[it].libraryKey}" }) { index ->
                val song = daily.items[index]
                AppGroupedList {
                    AppListRow(song.title, subtitle = song.artist, onClick = { onDailyPlay(daily.items, index) },
                        leading = { Artwork(song.cover, song.platform, song.title, Modifier.size(46.dp), track = song) },
                        showTopSeparator = false, trailing = {
                            AppIcon(if (currentTrack?.sameSong(song) == true && playing) "pause.fill" else "play.fill",
                                null, size = 18.dp)
                        })
                }
            }
        } else {
        item(key = "board-heading") { Column { SectionHeader(androidx.compose.ui.res.stringResource(R.string.ui_audit_c2c2b02885d5)); HomeUpdatedAt(charts.updatedAt) } }
        if (charts.note.isNotBlank()) item(key = "board-note") { InfoNote(charts.note) }
        collectionGrid("charts-$currentChartPage-$columns", chartCards, columns, grid, isSaved, onSave, onOpen)
        if (charts.items.isNotEmpty()) item(key = "board-pagination") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                AppButton(onClick = { onChartPage(currentChartPage - 1) },
                    enabled = currentChartPage > 1, size = GlasmioButtonSize.Small) { Text(androidx.compose.ui.res.stringResource(R.string.ui_previous_page)) }
                Text("第 $currentChartPage / $chartPages 页", style = AppTypography.subheadline)
                AppButton(onClick = { onChartPage(currentChartPage + 1) },
                    enabled = currentChartPage < chartPages, size = GlasmioButtonSize.Small) { Text(androidx.compose.ui.res.stringResource(R.string.ui_next_page)) }
            }
        }
        item(key = "featured-heading") { Column { SectionHeader(if(catalogPlatform==Platform.BILIBILI) "哔哩哔哩收藏夹" else "热门歌单"); HomeUpdatedAt(featured.updatedAt) } }
        if (featured.note.isNotBlank()) item(key = "featured-note") { InfoNote(featured.note) }
        if (featured.items.isEmpty()) {
            item(key = "featured-empty") {
                AppCard(Modifier.fillMaxWidth()) {
                    Text(if (loading) "正在加载热门歌单…" else "暂无可用热门歌单，可通过搜索查找歌单",
                        Modifier.padding(20.dp), style = AppTypography.subheadline)
                }
            }
        } else {
            collectionGrid("featured-$currentFeaturedPage-$columns", featuredCards, columns, grid, isSaved, onSave, onOpen)
            item(key = "featured-pagination") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    AppButton(onClick = onFeaturedPrev,
                        enabled = currentFeaturedPage > 1 && !loadingMoreFeatured,
                        size = GlasmioButtonSize.Small) { Text(androidx.compose.ui.res.stringResource(R.string.ui_previous_page)) }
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
}

@Composable
private fun DailyRecommendationHero(
    page: ResultPage<MusicTrack>, loading: Boolean, currentTrack: MusicTrack?, playing: Boolean,
    onPlay: (List<MusicTrack>, Int) -> Unit, onRetry: () -> Unit,
    platform: Platform,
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
                Text(androidx.compose.ui.res.stringResource(R.string.localized_b8169ba39af1), style = AppTypography.title2, fontWeight = FontWeight.SemiBold)
                Text("${platform.title} · ${if (platform == Platform.NETEASE || page.note.contains("账号")) "推荐歌单" else "公开榜单推荐"}", style = AppTypography.caption1,
                    color = LocalGlassColors.current.secondaryContent)
            }
            AppButton(onClick = { if (tracks.isNotEmpty()) onPlay(tracks, 0) },
                enabled = tracks.isNotEmpty(), size = GlasmioButtonSize.Small) {
                AppIcon(SfSymbol.PlayFilled, "播放全部", size = 15.dp)
                Spacer(Modifier.width(5.dp))
                Text(androidx.compose.ui.res.stringResource(R.string.ui_play_all))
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
                            val state = rememberSongRowState(shown, MusicRuntime.player(LocalContext.current.applicationContext))
                            songStatusText(state)?.let { Text(it, style = AppTypography.caption1,
                                color = if (state.current) LocalGlassColors.current.accent else LocalGlassColors.current.secondaryContent) }
                        }
                    }
                }
                if (page.note.isNotBlank()) Text(page.note, Modifier.fillMaxWidth().padding(top = 5.dp),
                    style = AppTypography.caption2, color = LocalGlassColors.current.secondaryContent,
                    textAlign = TextAlign.Center)
            }
            loading -> RecommendationLoadingDeck()
            else -> AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_daily_recommendation_unavailable), subtitle = page.note.ifBlank { "检查网络后重试" },
                    showTopSeparator = false, onClick = onRetry,
                    trailing = { AppIcon("arrow.clockwise", androidx.compose.ui.res.stringResource(R.string.ui_reload), size = 17.dp) })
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
        Text(androidx.compose.ui.res.stringResource(R.string.ui_loading_daily), style = AppTypography.caption1,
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
    val renderActive = LocalPageMotionAllowed.current && MusicRuntime.isForeground
    LaunchedEffect(showRecord, tracks.getOrNull(selected)?.id, renderActive) {
        if (!showRecord || !renderActive) return@LaunchedEffect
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

private fun LazyListState.isNearListEnd(remaining: Int): Boolean {
    val layout = layoutInfo
    val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: return false
    return lastVisible >= layout.totalItemsCount - remaining - 1
}

/** The cover is the single artwork source for the detail hero and its softened background. */
@Composable
internal fun CollectionScreen(
    title: String, page: ResultPage<MusicTrack>,
    state: LazyListState, padding: PaddingValues, collapse: () -> Float,
    onSong: (MusicTrack) -> Unit, user: UserData,
    collection: MusicCollection, onLoadMore: () -> Unit, loadingMore: Boolean,
    pageActive: Boolean = true,
    onLocalSnapshot: suspend () -> Unit = {}, onLocalChanged: () -> Unit = {},
    onSortedSong: (MusicTrack, List<MusicTrack>, PlaylistSort, Boolean) -> Unit = { song, _, _, _ -> onSong(song) },
    player: AudioPlayer? = null,
) {
    if (pageActive && page.hasMore && !page.failed && !loadingMore) {
        LaunchedEffect(collection.id, collection.kind, collection.platform, page.page, state) {
            snapshotFlow { state.isNearListEnd(8) }.first { it }
            onLoadMore()
        }
    }
    val scope = rememberCoroutineScope()
    val sortKey = collection.sortPreferenceKey
    var songSort by remember(sortKey) { mutableStateOf(user.playlistSort(sortKey)) }
    var secondSort by remember(sortKey) { mutableStateOf(user.playlistSecondarySort(sortKey)) }
    var localBusy by remember(collection.id) { mutableStateOf(false) }
    var localMessage by remember(collection.id) { mutableStateOf("") }
    var localQuery by remember(collection.id) { mutableStateOf("") }
    var editMode by remember(collection.id) { mutableStateOf(false) }
    var selectedKeys by remember(collection.id) { mutableStateOf<Set<String>>(emptySet()) }
    var destinationDialog by remember(collection.id) { mutableStateOf(false) }
    var reorderDialog by remember(collection.id) { mutableStateOf(false) }
    var shelfDialog by remember(collection.id) { mutableStateOf(false) }
    var batchMode by remember(collection.platform, collection.id) { mutableStateOf(false) }
    var batchKeys by remember(collection.platform, collection.id) { mutableStateOf<Set<String>>(emptySet()) }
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
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val coverUrl = collection.cover.ifBlank { page.items.firstOrNull()?.cover.orEmpty() }
    val cover = rememberArtworkBitmap(coverUrl)
    // Same bounded raster blur as FullPlayer; generate it off the UI thread when artwork changes.
    val blurred by produceState<Bitmap?>(null, cover) {
        value = cover?.let { withContext(Dispatchers.Default) { blurArtwork(it) } }
    }
    val pageColor = LocalGlassColors.current.groupedBackground
    val playCounts by produceState<Map<String,Int>>(emptyMap(), songSort, secondSort, page.items, user.statistics.playCountRevision) {
        if (songSort == PlaylistSort.PLAYS || secondSort == PlaylistSort.PLAYS) value = withContext(Dispatchers.IO) {
            runCatching { user.statistics.records().groupBy { it.key }.mapValues { row -> row.value.sumOf { it.plays } } }.getOrDefault(emptyMap())
        }
    }
    val addedTimes = remember(sortKey,page.items) { user.playlistAddedTimes(sortKey,page.items) }
    val uniqueInitialSongs = remember(page.items) { page.items.distinctBy { it.libraryKey } }
    val visibleSongs by produceState(uniqueInitialSongs, page.items, collection.isLocalPlaylist, localQuery,
        editMode, songSort, secondSort, playCounts, addedTimes) {
        val input = page.items.toList()
        val query = localQuery
        val local = collection.isLocalPlaylist
        val editing = editMode
        val primary = songSort
        val secondary = secondSort
        val plays = playCounts
        val times = addedTimes
        val result = withContext(Dispatchers.Default) {
            val filtered = if (local && query.isNotBlank()) input.filter {
                it.title.contains(query, true) || it.artist.contains(query, true) || it.albumName.contains(query, true)
            } else input
            (if (editing) filtered else sortPlaylist(sortPlaylist(filtered, secondary, plays, times),
                primary, plays, times)).distinctBy { it.libraryKey }
        }
        value = result
    }
    val showAlphabetRail = songSort.alphabetical && !editMode && !batchMode && visibleSongs.isNotEmpty()
    Box(Modifier.fillMaxSize()) {
        if (user.settings.primaryBackgroundId.isBlank()) blurred?.let { background ->
            Image(background.asImageBitmap(), contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = .40f })
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                pageColor.copy(alpha = .35f), pageColor.copy(alpha = .65f),
                pageColor.copy(alpha = .88f), pageColor,
            ))))
        }
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()
            .padding(end = if (showAlphabetRail) 30.dp else 0.dp).consumeWindowInsets(padding),
            contentPadding = padding, verticalArrangement = Arrangement.spacedBy(4.dp), flingBehavior = appScrollFlingBehavior()) {
            item(key = "detail-title") { LargeTitle(title, collapse) }
            if (!landscape) item(key = "detail-cover") {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CollectionArtwork(collection.copy(cover = coverUrl), Modifier.size(156.dp))
                    if (collection.subtitle.isNotBlank()) Text(collection.subtitle,
                        style = AppTypography.footnote, maxLines = 2,
                        textAlign = TextAlign.Center,
                        color = LocalGlassColors.current.secondaryContent)
                }
            }
            if (localMessage.isNotBlank()) item(key = "local-message") { InfoNote(localMessage) }
            if (collection.kind == CollectionKind.PLAYLIST && player != null && visibleSongs.isNotEmpty()) {
                item(key = "record-shelf") {
                    AppGroupedList {
                        AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_b8d70f719b55), subtitle = "浏览、试听与收藏歌单中的唱片",
                            leading = { AppIcon("opticaldisc", null) }, showTopSeparator = false,
                            onClick = { shelfDialog = true })
                    }
                }
            }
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
            if (page.items.any(SongDownloads::canDownload)) item(key = "batch-download-tools") {
                val candidates = remember(page.items) { page.items.filter(SongDownloads::canDownload) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        batchMode = !batchMode
                        batchKeys = emptySet()
                        if (batchMode) editMode = false
                    }) { Text(if (batchMode) "退出批量下载" else "批量下载") }
                    if (batchMode) {
                        AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                            val all = candidates.map(::songKey).toSet()
                            batchKeys = if (all.all { it in batchKeys }) emptySet() else all
                        }) { Text("全选已加载歌曲 / 取消全选（${batchKeys.size}）") }
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = batchKeys.isNotEmpty(),
                            onClick = {
                                DownloadConfirmations.batch(
                                    candidates.filter { songKey(it) in batchKeys }, user.downloadSettings) { count ->
                                    localMessage = "已加入 $count 首下载任务；可在下载设置查看"
                                    batchMode = false
                                    batchKeys = emptySet()
                                }
                            }) { Text("加入待下载列表（${batchKeys.size}）") }
                        if (page.hasMore) InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_00cac249d7d6))
                    }
                }
            }
            if (collection.isLocalPlaylist && !batchMode) item(key = "local-tools") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(value = localQuery, onValueChange = { localQuery = it }, placeholder = "在歌单内搜索")
                    AppButton(modifier = Modifier.fillMaxWidth(), onClick = { editMode = !editMode; selectedKeys = emptySet() }) {
                        Text(if (editMode) "完成编辑" else "编辑本地歌单")
                    }
                    if (editMode) {
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy,
                            onClick = { reorderDialog = true }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_66a27f71556c)) }
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy, onClick = {
                            editLocal((page.items + user.favorites).distinctBy(::songKey))
                        }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_bdb49f284ace)) }
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy, onClick = {
                            selectedKeys = if (selectedKeys.size == page.items.size) emptySet() else page.items.map(::songKey).toSet()
                        }) { Text("全选 / 取消全选（已选 ${selectedKeys.size}）") }
                        val selectedLocal = page.items.filter { songKey(it) in selectedKeys && it.playableUri.startsWith("content://") }
                        if (page.items.any { it.playableUri.startsWith("content://") }) {
                            if (selectedLocal.size > 100) InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_44257d6a6682))
                            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy && selectedLocal.size in 1..100,
                                onClick = {
                                    val added = user.addRecentBatch(selectedLocal)
                                    localMessage = "已添加 $added 首到试听列表（最多保留 100 首）"
                                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_7826865027de)) }
                        }
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy && selectedKeys.isNotEmpty(),
                            onClick = { editLocal(page.items.filterNot { songKey(it) in selectedKeys }) }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_988e38fa7561)) }
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = !localBusy && selectedKeys.isNotEmpty() &&
                            user.localPlaylists.any { it.id != collection.id }, onClick = { destinationDialog = true }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_197f0f516f95)) }
                    }
                }
            }
            if (page.note.isNotBlank()) item(key = "detail-message") { InfoNote(page.note) }
            val playVisible: (MusicTrack) -> Unit = { song ->
                onSortedSong(song, visibleSongs, songSort, localQuery.isBlank())
            }
            item(key = "detail-sort") {
                PlaylistSortChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_4abdef1f2424), songSort.label, PlaylistSort.entries.map { it.label }) {
                    songSort = PlaylistSort.entries.first { sort -> sort.label == it }
                    user.savePlaylistSort(sortKey, songSort)
                }
                PlaylistSortChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_c935e4c0dbfa), secondSort.label, PlaylistSort.entries.map { it.label }) {
                    secondSort=PlaylistSort.entries.first { entry -> entry.label==it }
                    user.savePlaylistSecondarySort(sortKey,secondSort)
                }
                if (songSort != PlaylistSort.DEFAULT && page.hasMore) InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_5a064d2bfb2a))
            }
            if (page.items.isNotEmpty()) item(key = "detail-header") {
                SectionHeader(androidx.compose.ui.res.stringResource(R.string.ui_audit_bddc2e5c320e), "${visibleSongs.size} / ${maxOf(page.items.size, page.total)} 首")
            }
            if (landscape && !editMode && !batchMode && visibleSongs.isNotEmpty()) item(key = "detail-coverflow") {
                LandscapeCoverFlow(visibleSongs, { "${it.platform.key}:${it.id}" }, { it.title }, { it.artist },
                    { item, modifier -> Artwork(item.cover, item.platform, item.title, modifier, track = item) }, playVisible)
            }
            if (!landscape || editMode || batchMode || showAlphabetRail) items(visibleSongs, key = { it.libraryKey }, contentType = { "song" }) { song ->
                if (batchMode) {
                    val key = songKey(song)
                    BatchDownloadRow(song, key in batchKeys) {
                        batchKeys = if (key in batchKeys) batchKeys - key else batchKeys + key
                    }
                } else if (collection.isLocalPlaylist && editMode) {
                    Column {
                        SongRow(song, user, { selectedKeys = if (songKey(it) in selectedKeys) selectedKeys - songKey(it) else selectedKeys + songKey(it) }, favorite = false, allowDownload = false)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppButton(modifier = Modifier.weight(1f), onClick = {
                                val key = songKey(song)
                                selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
                            }) { SelectionIndicator(songKey(song) in selectedKeys) }
                            AppButton(modifier = Modifier.weight(1f), enabled = !localBusy, onClick = {
                                val index = page.items.indexOfFirst { it.sameSong(song) }
                                if (index > 0) editLocal(page.items.toMutableList().apply { add(index - 1, removeAt(index)) })
                            }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_f853a70b1204)) }
                            AppButton(modifier = Modifier.weight(1f), enabled = !localBusy, onClick = {
                                val index = page.items.indexOfFirst { it.sameSong(song) }
                                if (index >= 0 && index < page.items.lastIndex)
                                    editLocal(page.items.toMutableList().apply { add(index + 1, removeAt(index)) })
                            }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_e75e8b4e5c97)) }
                        }
                    }
                } else SongRow(song, user, playVisible, sortDetail = playlistSortDetail(song, songSort, secondSort, playCounts, addedTimes))
            }
            if (page.hasMore) item(key = "detail-more") {
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !loadingMore, onClick = onLoadMore) {
                    Text(if (loadingMore) "正在加载更多歌曲…" else if (page.failed) "重试加载下一页" else "加载更多歌曲")
                }
            }
        }
        if (showAlphabetRail) {
            PlaylistAlphabetRail(visibleSongs, songSort, state, page.hasMore,
                Modifier.align(Alignment.CenterEnd).padding(top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding()).width(28.dp).fillMaxHeight())
        }
    }
    if (reorderDialog) PlaylistReorderDialog(collection, user,
        onDismiss = { reorderDialog = false },
        onSaved = {
            songSort = PlaylistSort.DEFAULT
            user.savePlaylistSort(sortKey, songSort)
            reorderDialog = false
            onLocalChanged()
        })
    if (shelfDialog && player != null) RecordShelfDialog(visibleSongs, user, player,
        onDismiss = { shelfDialog = false },
        onPlay = { song, queue, random ->
            if (random) player.setMode(PlaybackMode.SHUFFLE)
            onSortedSong(song, queue, songSort, false)
            shelfDialog = false
        })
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

/** Adapted from Coda CoverFlowView/PhoneCoverFlow: centered plane, perspective and a faded mirror. */
@Composable
private fun <T> LandscapeCoverFlow(items: List<T>, itemKey: (T) -> String,
                                  title: (T) -> String, subtitle: (T) -> String,
                                  artwork: @Composable (T, Modifier) -> Unit, onOpen: (T) -> Unit) {
    val snapshot = items.distinctBy(itemKey)
    if (snapshot.isEmpty()) return
    val latestItems by rememberUpdatedState(snapshot)
    val pager = rememberPagerState(pageCount = { latestItems.size })
    val scope = rememberCoroutineScope()
    val feedback = rememberTapFeedback()
    val height = LocalConfiguration.current.screenHeightDp.dp
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect { feedback() }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 2.dp || !maxWidth.value.isFinite()) return@BoxWithConstraints
        val side = minOf((height * .36f).coerceIn(88.dp, 220.dp), maxWidth * .55f).coerceAtLeast(1.dp)
        val reflection = side * .42f
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().height(side + reflection + 56.dp),
            pageSize = PageSize.Fixed(side), pageSpacing = -side * .24f,
            contentPadding = PaddingValues(horizontal = ((maxWidth - side) / 2).coerceAtLeast(0.dp)),
            beyondViewportPageCount = 3,
            key = { index -> latestItems.getOrNull(index)?.let(itemKey) ?: "coverflow-unavailable:$index" }) { index ->
            val item = latestItems.getOrNull(index) ?: return@HorizontalPager
            val selected = pager.currentPage == index
            Column(Modifier.width(side).graphicsLayer {
                val offset = (index - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(-4f, 4f)
                val depth = abs(offset)
                rotationY = (-offset * 38f).coerceIn(-65f, 65f)
                cameraDistance = 14f * density
                scaleX = (1f - depth * .055f).coerceAtLeast(.76f)
                scaleY = scaleX
                alpha = (1f - depth * .11f).coerceAtLeast(.45f)
            }.clickable(role = Role.Button, onClickLabel = if (selected) "打开${title(item)}" else "浏览${title(item)}") {
                if (selected) onOpen(item) else scope.launch {
                    val target = latestItems.indexOfFirst { itemKey(it) == itemKey(item) }
                    if (target in 0 until pager.pageCount) pager.animateScrollToPage(target)
                }
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                artwork(item, Modifier.size(side).clip(RoundedCornerShape(3.dp)))
                // Clip the flipped image to the top 42%; apply its alpha mask in a private layer.
                Box(Modifier.width(side).height(reflection).clip(RoundedCornerShape(2.dp))
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .34f), Color.Transparent)),
                            blendMode = BlendMode.DstIn)
                    }, contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.requiredSize(side).graphicsLayer {
                        scaleY = -1f
                        translationY = (size.height - reflection.toPx()) / 2
                    }) { artwork(item, Modifier.fillMaxSize()) }
                }
                if (selected) {
                    Text(title(item), style = AppTypography.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle(item), style = AppTypography.caption1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = LocalGlassColors.current.secondaryContent)
                }
            }
        }
    }
}

@Composable
internal fun MineScreen(
    user: UserData, player: AudioPlayer,
    state: LazyListState, padding: PaddingValues, collapse: () -> Float,
    onImport: () -> Unit, onImportFolder: () -> Unit, folderScanning: Boolean, onSong: (MusicTrack) -> Unit,
    onOpenPlaylist: (MusicCollection) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenListenSave: () -> Unit = {},
    onRefreshPlaylist: (MusicCollection) -> Unit,
    libraryStatus: State<String>, refreshingLibrary: Boolean, onStopLibraryRefresh: () -> Unit,
    remoteLibrary: NeteaseAccountLibrary = NeteaseAccountLibrary(),
    localImportBusy: Boolean = false,
    neteaseCloudAvailable: Boolean = false,
    onOpenNeteaseCloud: () -> Unit = {},
    kugouCloudAvailable: Boolean = false,
    kugouCloudCount: Int? = null,
    onOpenKugouCloud: () -> Unit = {},
) {
    var playlistsExpanded by remember(user) { mutableStateOf(user.mineSectionExpanded("playlists")) }
    var recentExpanded by remember(user) { mutableStateOf(user.mineSectionExpanded("recent")) }
    var favoritesExpanded by remember(user) { mutableStateOf(user.mineSectionExpanded("favorites")) }
    var favoriteBatch by remember(user) { mutableStateOf(false) }
    var favoriteKeys by remember(user) { mutableStateOf<Set<String>>(emptySet()) }
    var actionsFor by remember { mutableStateOf<MusicCollection?>(null) }
    val playlistLongPress = rememberLibraryLongPress()
    var renameFor by remember { mutableStateOf<MusicCollection?>(null) }
    var renameValue by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var localStatus by remember { mutableStateOf("") }
    var localImportChoice by remember { mutableStateOf(false) }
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
    val hasRefreshStatus by remember(libraryStatus) { derivedStateOf { libraryStatus.value.isNotBlank() } }
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val localItems by remember(user) { derivedStateOf { user.localPlaylists + user.importedPlaylists } }
    // The lazy provider retains item count/key lambdas between composition and measurement.
    // Never let those lambdas index the live, mutable library (recent may be rebuilt at 100).
    var recentSort by remember { mutableStateOf(user.playlistSort("mine:recent")) }
    var favoriteSort by remember { mutableStateOf(user.playlistSort("mine:favorites")) }
    var favoriteSecondSort by remember { mutableStateOf(user.playlistSecondarySort("mine:favorites")) }
    val playCounts by produceState<Map<String,Int>>(emptyMap(), recentSort, favoriteSort, favoriteSecondSort, user.recent.toList(), user.favorites.toList(), user.statistics.playCountRevision) {
        if (recentSort == PlaylistSort.PLAYS || favoriteSort == PlaylistSort.PLAYS || favoriteSecondSort == PlaylistSort.PLAYS) value = withContext(Dispatchers.IO) {
            runCatching { user.statistics.records().groupBy { it.key }.mapValues { row -> row.value.sumOf { it.plays } } }.getOrDefault(emptyMap())
        }
    }
    val recentSnapshot = user.recent.toList()
    val recentTimes = user.playlistAddedTimes("mine:recent", recentSnapshot)
    val recentItems = sortPlaylist(recentSnapshot, recentSort, playCounts, recentTimes)
    val favoriteSnapshot=user.favorites.toList()
    val favoriteTimes=remember(favoriteSnapshot) { user.playlistAddedTimes("mine:favorites",favoriteSnapshot) }
    val favoriteItems = sortPlaylist(sortPlaylist(favoriteSnapshot,favoriteSecondSort,playCounts,favoriteTimes), favoriteSort, playCounts,favoriteTimes)
    val libraryItems = remember(landscape, localItems, remoteLibrary.playlists) {
        if (landscape) (localItems + remoteLibrary.playlists).distinctBy { "${it.platform.key}:${it.kind}:${it.id}" }
        else emptyList()
    }
    var remoteExpanded by remember(user) { mutableStateOf(user.mineSectionExpanded("remote", true)) }
    val remoteOptions = listOf("all" to "全部平台",
        Platform.NETEASE.key to Platform.NETEASE.title, Platform.QQ.key to Platform.QQ.title,
        Platform.QISHUI.key to Platform.QISHUI.title, Platform.BILIBILI.key to Platform.BILIBILI.title)
    var remotePlatform by remember(user) { mutableStateOf(user.minePlaylistPlatform()) }
    var remotePicker by remember { mutableStateOf(false) }
    val selectedRemote = remoteOptions.firstOrNull { it.first == remotePlatform } ?: remoteOptions.first()
    val remoteLabel = selectedRemote.second
    val filteredRemote = remember(remoteLibrary.playlists, selectedRemote.first) {
        remoteLibrary.playlists.filter { AccountPlaylistFilter.matches(selectedRemote.first, it.platform.key) }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(7.dp), flingBehavior = appScrollFlingBehavior()) {
        item(key = "mine-title") { LargeTitle(if (landscape) "音乐库" else "我的", collapse) }
        item(key = "mine-downloads") {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_dda549f51f44), subtitle = "已下载歌曲 · 优先本地播放",
                    leading = { AppIcon("arrow.down.circle", null) }, showTopSeparator = false,
                    onClick = onOpenDownloads, trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_d6593f3c54da), subtitle = "自动保存的音乐",
                    leading = { AppIcon("externaldrive", null) },
                    onClick = onOpenListenSave, trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        if (kugouCloudAvailable) item(key = "kugou-cloud-library") {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_28928e9be2d5), subtitle = kugouCloudCount?.let { "$it 首 · 个人云盘" } ?: "个人云盘 · 点击同步",
                    leading = { AppIcon("externaldrive", null) }, showTopSeparator = false, onClick = onOpenKugouCloud)
            }
        }
        if (neteaseCloudAvailable) item(key = "netease-cloud-library") {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_f9731c14985c), subtitle = remoteLibrary.cloudCount?.let { "$it 首 · 个人云盘" } ?: "个人云盘 · 点击同步",
                    leading = { AppIcon("externaldrive", null) }, showTopSeparator = false,
                    onClick = onOpenNeteaseCloud)
            }
        }
        if (landscape) item(key = "landscape-library") {
            if (libraryItems.isEmpty()) InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_be16f7aadb22))
            else LandscapeCoverFlow(libraryItems, { "${it.platform.key}:${it.kind}:${it.id}" }, { it.name },
                { it.subtitle.ifBlank { it.platform.title } },
                { item, modifier -> Artwork(item.cover, item.platform, item.name, modifier) }, onOpenPlaylist)
        }
        item(key = "local-import") {
            AppButton(onClick = { localImportChoice = true },
                enabled = !localImportBusy && !folderScanning && !refreshingLibrary, modifier = Modifier.fillMaxWidth()) {
                AppIcon("tray.and.arrow.down", null)
                Spacer(Modifier.width(9.dp))
                Text(if (folderScanning) "正在扫描本地文件夹…" else "导入本地音频")
            }
        }
        item(key = "create-local-playlist") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { createLocal = true }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_fce1289543d0)) }
        }
        if (hasRefreshStatus || refreshingLibrary) item(key = "library-refresh-status") {
            val status = libraryStatus.value
            if (status.isNotBlank()) InfoNote(status)
            if (refreshingLibrary) AppButton(onClick = onStopLibraryRefresh, modifier = Modifier.fillMaxWidth()) {
                Text(androidx.compose.ui.res.stringResource(R.string.localized_d4708fd98d91))
            }
        }
        if (localStatus.isNotBlank()) item(key = "local-status") { InfoNote(localStatus) }
        if (!landscape) item(key = "imported-heading") { SectionHeader(androidx.compose.ui.res.stringResource(R.string.ui_audit_c2dd14825672), "${user.importedPlaylists.size + user.localPlaylists.size} 个", playlistsExpanded) { playlistsExpanded = !playlistsExpanded; user.saveMineSectionExpanded("playlists", playlistsExpanded) } }
        if (!landscape && playlistsExpanded) {
            if (user.importedPlaylists.isEmpty() && user.localPlaylists.isEmpty()) item(key = "imported-empty") {
                InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_2daf9f9d094c))
            }
            items(localItems.distinctBy { "${it.platform.key}:${it.kind}:${it.id}" }, key = { "import:${it.platform.key}:${it.id}:${it.kind}" }) { list ->
                AppListRow(list.name, subtitle = list.subtitle,
                    modifier = appStandaloneRowBackground().combinedClickable(
                        interactionSource = null, indication = null,
                        onClick = { onOpenPlaylist(list) }, onLongClick = { playlistLongPress(); actionsFor = list }),
                    showTopSeparator = false,
                    leading = { Artwork(list.cover, list.platform, list.name, Modifier.size(48.dp)) },
                    trailing = {
                        AppIconButton(onClick = { deletePlaylist(list) }, size = 42.dp) {
                            AppIcon("trash", androidx.compose.ui.res.stringResource(R.string.localized_02d13b7e5d24), size = 20.dp)
                        }
                    })
            }
        }
        if (remoteLibrary.status.isNotBlank()) item(key = "remote-status") { AccountSyncNote(remoteLibrary.status) }
        item(key = "remote-heading") {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stacked = maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.3f
                    val selector: @Composable () -> Unit = {
                        AppButton(onClick = { remotePicker = true },
                            modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.widthIn(max = maxWidth * .48f),
                            size = GlasmioButtonSize.Small) {
                            Text(remoteLabel, modifier = Modifier.weight(1f, fill = false),
                                textAlign = TextAlign.Center, softWrap = true)
                            AppIcon("chevron.down", androidx.compose.ui.res.stringResource(R.string.localized_62067fcea9b9), size = 14.dp)
                        }
                    }
                    if (stacked) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(androidx.compose.ui.res.stringResource(R.string.localized_9f542e4c696d), style = AppTypography.title2, fontWeight = FontWeight.SemiBold)
                        selector()
                    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(androidx.compose.ui.res.stringResource(R.string.localized_9f542e4c696d), modifier = Modifier.weight(1f),
                            style = AppTypography.title2, fontWeight = FontWeight.SemiBold, softWrap = true)
                        selector()
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${filteredRemote.size} 个歌单", modifier = Modifier.weight(1f),
                        style = AppTypography.subheadline, color = LocalGlassColors.current.secondaryContent)
                    AppButton(onClick = {
                        remoteExpanded = !remoteExpanded
                        user.saveMineSectionExpanded("remote", remoteExpanded)
                    }, size = GlasmioButtonSize.Small) {
                        Text(if (remoteExpanded) "收起" else "展开")
                        AppIcon(if (remoteExpanded) "chevron.up" else "chevron.down", null, size = 14.dp)
                    }
                }
            }
        }
        if (remoteExpanded) {
            if (filteredRemote.isEmpty()) item(key = "remote-empty") {
                InfoNote(if (selectedRemote.first == "all") "暂无账号歌单，请登录并启用音乐平台账号后同步"
                    else "$remoteLabel 暂无账号歌单，请检查账号登录状态及同步结果")
            }
            items(filteredRemote.distinctBy { "${it.platform.key}:${it.kind}:${it.id}" }, key = { "remote:${it.platform.key}:${it.id}:${it.kind}" }) { list ->
                CollectionQuickRow(list.copy(subtitle = list.subtitle.trim().let { caption ->
                    if (caption.split('·').any { it.trim() == list.platform.title }) caption
                    else listOf(caption, list.platform.title).filter { it.isNotBlank() }.joinToString(" · ")
                }), { onOpenPlaylist(list) }, saved = user.isCollectionSaved(list),
                    onSave = { if (user.isCollectionSaved(list)) user.deleteImportedPlaylist(list) else user.saveImportedPlaylist(list) })
            }
        }
        item(key = "favorite-heading") { SectionHeader(androidx.compose.ui.res.stringResource(R.string.localized_9385bfefca58), "${favoriteItems.size} 首", favoritesExpanded) { favoritesExpanded = !favoritesExpanded; user.saveMineSectionExpanded("favorites", favoritesExpanded) } }
        if (favoritesExpanded) {
            item(key = "favorite-secondary-sort") { PlaylistSortChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_c935e4c0dbfa), favoriteSecondSort.label, PlaylistSort.entries.map { it.label }) {
                favoriteSecondSort=PlaylistSort.entries.first { entry -> entry.label==it }
                user.savePlaylistSecondarySort("mine:favorites",favoriteSecondSort)
            } }
            item(key = "favorite-sort") { PlaylistSortChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_4abdef1f2424), favoriteSort.label, PlaylistSort.entries.map { it.label }) {
                favoriteSort = PlaylistSort.entries.first { sort -> sort.label == it }
                user.savePlaylistSort("mine:favorites", favoriteSort)
            } }
            if (favoriteItems.isEmpty()) item(key = "favorite-empty") { InfoNote(androidx.compose.ui.res.stringResource(R.string.localized_0848cc3315bf)) }
            if (favoriteItems.any(SongDownloads::canDownload)) item(key = "favorite-batch") {
                val candidates = remember(favoriteItems) { favoriteItems.filter(SongDownloads::canDownload) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        favoriteBatch = !favoriteBatch; favoriteKeys = emptySet()
                    }) { Text(if (favoriteBatch) "退出批量下载" else "批量下载收藏歌曲") }
                    if (favoriteBatch) {
                        AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                            val all = candidates.map(SongDownloads::key).toSet()
                            favoriteKeys = if (all.all { it in favoriteKeys }) emptySet() else all
                        }) { Text("全选 / 取消全选（${favoriteKeys.size}）") }
                        AppButton(modifier = Modifier.fillMaxWidth(), enabled = favoriteKeys.isNotEmpty(), onClick = {
                            DownloadConfirmations.batch(
                                candidates.filter { SongDownloads.key(it) in favoriteKeys }, user.downloadSettings) {
                                favoriteBatch = false; favoriteKeys = emptySet()
                            }
                        }) { Text("加入待下载列表（${favoriteKeys.size}）") }
                    }
                }
            }
            items(favoriteItems.distinctBy { it.libraryKey }, key = { "fav:${it.platform.key}:${it.id}" }, contentType = { "song" }) { song ->
                if (favoriteBatch) {
                    val key = SongDownloads.key(song)
                    BatchDownloadRow(song, key in favoriteKeys) {
                        favoriteKeys = if (key in favoriteKeys) favoriteKeys - key else favoriteKeys + key
                    }
                } else SongRow(song, user, { player.setQueue(favoriteItems); onSong(it) }, favorite = true, shortSource = true, sortDetail = playlistSortDetail(song, favoriteSort, favoriteSecondSort, playCounts, favoriteTimes))
            }
        }
        item(key = "recent-heading") { SectionHeader(androidx.compose.ui.res.stringResource(R.string.ui_audit_d6cabce99666), "${recentItems.size} 首", recentExpanded) { recentExpanded = !recentExpanded; user.saveMineSectionExpanded("recent", recentExpanded) } }
        if (recentExpanded) {
            item(key = "recent-sort") { PlaylistSortChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_4abdef1f2424), recentSort.label, PlaylistSort.entries.map { it.label }) {
                recentSort = PlaylistSort.entries.first { sort -> sort.label == it }
                user.savePlaylistSort("mine:recent", recentSort)
            } }
            if (recentItems.isEmpty()) item(key = "recent-empty") { InfoNote(androidx.compose.ui.res.stringResource(R.string.localized_5690380387dc)) }
            items(recentItems.distinctBy { it.libraryKey }, key = { "recent:${it.platform.key}:${it.id}" }, contentType = { "song" }) { song ->
                SongRow(song, user, { player.setQueue(recentItems); onSong(it) }, favorite = true, onRemove = { user.removeRecent(song) },
                    onMoveFavorite = { user.moveRecentToFavorites(song) }, shortSource = true, sortDetail = playlistSortDetail(song, recentSort, PlaylistSort.DEFAULT, playCounts, recentTimes))
            }
        }
    }
    if (remotePicker) AppAlertDialog(onDismissRequest = { remotePicker = false }, title = androidx.compose.ui.res.stringResource(R.string.localized_9f542e4c696d)) {
        AppWrappingChoices(remoteOptions, selectedRemote.first, onSelected = {
            remotePlatform = it
            user.saveMinePlaylistPlatform(it)
            remoteExpanded = true
            user.saveMineSectionExpanded("remote", true)
            remotePicker = false
        }, modifier = Modifier.fillMaxWidth())
        AppButton(onClick = { remotePicker = false }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
    }
    actionsFor?.let { item ->
        AppAlertDialog(onDismissRequest = { actionsFor = null }, title = item.name,
            message = "歌单快捷操作") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = { actionsFor = null; onOpenPlaylist(item) }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_open_playlist)) }
                if (!item.isLocalPlaylist) AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    actionsFor = null
                    onRefreshPlaylist(item)
                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_176b4850b966)) }
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    renameFor = item
                    renameValue = item.name
                    actionsFor = null
                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_0d0cbac2eee5)) }
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    deletePlaylist(item)
                    actionsFor = null
                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_6135d4159e89)) }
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
                }, enabled = renameValue.isNotBlank()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_a759dd2529f1)) }
            }
        }
    }
    if (localImportChoice) AppAlertDialog(onDismissRequest = { localImportChoice = false },
        title = "导入本地音频", message = "请选择要导入的音频范围") {
        AppButton(onClick = {
            localImportChoice = false
            if (!localImportBusy && !folderScanning && !refreshingLibrary) onImport()
        }, enabled = !localImportBusy && !folderScanning && !refreshingLibrary, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_8ec294e6510a)) }
        AppButton(onClick = {
            localImportChoice = false
            if (!localImportBusy && !folderScanning && !refreshingLibrary) onImportFolder()
        }, enabled = !localImportBusy && !folderScanning && !refreshingLibrary, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_f567300719f0)) }
        AppButton(onClick = { localImportChoice = false }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
    }
    if (createLocal) AppAlertDialog(onDismissRequest = { if (!busyLocal) createLocal = false }, title = androidx.compose.ui.res.stringResource(R.string.localized_fce1289543d0)) {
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
            }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_cde2cd071d25)) }
        }
    }
}

@Composable
internal fun LibraryDuplicateDialog(duplicates: List<LibraryDuplicate>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val maxListHeight = (LocalConfiguration.current.screenHeightDp * .32f).dp
    AppAlertDialog(onDismissRequest = onDismiss, title = "合并重复歌曲？",
        message = "发现 ${duplicates.size} 组跨平台的同一录音。确认后在收藏、试听和本地歌单中统一使用下列来源，每个列表保留一条。在线歌单仍按原平台内容显示。") {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = maxListHeight),
            verticalArrangement = Arrangement.spacedBy(8.dp), flingBehavior = appScrollFlingBehavior()) {
            items(duplicates) { group ->
                val selected = group.keep
                AppListRow(title = "${selected.song.title} · ${selected.song.artist}",
                    subtitle = "保留 ${selected.playable?.platform?.title ?: selected.song.platform.title} · " +
                        group.tracks.joinToString("、") { it.platform.title },
                    showTopSeparator = false)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(androidx.compose.ui.res.stringResource(R.string.localized_d72d91f375d6)) }
            AppButton(onClick = onConfirm, modifier = Modifier.weight(1f)) { Text(androidx.compose.ui.res.stringResource(R.string.localized_06669a1ab0c7)) }
        }
    }
}

@Composable
internal fun SettingsScreen(user: UserData, state: LazyListState, padding: PaddingValues, collapse: () -> Float,
                   onAnnouncement: () -> Unit, onAccounts: () -> Unit, onBackup: () -> Unit,
                   onStorage: () -> Unit, onDownloads: () -> Unit, onAbout: () -> Unit, onNetwork: () -> Unit,
                   onNetworkUsage: () -> Unit, section: String? = null, onSection: (String) -> Unit = {},
                   accountVault: MusicAccountVault? = null) {
    var picker by remember { mutableStateOf<String?>(null) }
    var scaleDraft by remember { mutableFloatStateOf(90f) }
    var refreshDraft by remember { mutableIntStateOf(0) }
    var bluetoothWarning by remember { mutableStateOf(false) }
    var experimentalStyleWarning by remember { mutableStateOf(false) }
    var desktopLyricsDialog by remember { mutableStateOf(false) }
    var playerLyricsDialog by remember { mutableStateOf(false) }
    var lyricPushDialog by remember { mutableStateOf(false) }
    val searchFocus = LocalSettingSearchFocus.current
    LaunchedEffect(searchFocus) {
        if (section == "playback" && searchFocus?.title in setOf("歌词动画", "时间偏移（仅此歌曲）")) playerLyricsDialog = true
    }
    var clearHistoryConfirmation by remember { mutableStateOf(false) }
    var safeRecoveryMessage by remember { mutableStateOf("") }
    val context = LocalContext.current
    val s = user.settings
    Box(Modifier.fillMaxSize()) {
    CompositionLocalProvider(LocalCompactSettingsRows provides true) {
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(localizedLabel(settingsSectionTitle(section)), collapse) }
        if (section == null) {
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_069c0ecbf898),
                    showTopSeparator = false, onClick = onAnnouncement,
                    leading = { AppIcon("megaphone", androidx.compose.ui.res.stringResource(R.string.localized_069c0ecbf898)) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_eb9bf303554a), subtitle = "网易云音乐、QQ音乐、汽水音乐、哔哩哔哩",
                    showTopSeparator = false, onClick = onAccounts,
                    leading = {
                        val avatar = accountVault?.entryAvatar()
                        val image = rememberArtworkBitmap(avatar?.second?.avatar.orEmpty(), thumbnailPx = 192)
                        if (image != null && avatar != null) Image(image.asImageBitmap(), "账号头像",
                            Modifier.size(32.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                        else AppIcon("person.crop.circle", androidx.compose.ui.res.stringResource(R.string.localized_5ce662ac8d87))
                    },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_8f3cd7fc844c),
                    showTopSeparator = false, onClick = onNetwork,
                    leading = { AppIcon("antenna.radiowaves.left.and.right", androidx.compose.ui.res.stringResource(R.string.localized_8f3cd7fc844c)) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        settingsSections.forEach { entry ->
            item(key = "settings-section:${entry.first}") {
                AppGroupedList {
                    AppListRow(localizedLabel(entry.second), showTopSeparator = false,
                        onClick = { onSection(entry.first) },
                        leading = { AppIcon(settingsSectionIcon(entry.first), null) },
                        trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                }
            }
        }
        item(key = "support-nlmusic") { SupportNLMusicCard() }
        }
        if (section == "theme" || section == "display") {
        item { AppPreferenceGroupTitle(stringResource(R.string.appearance_colors)) }
        item {
            AppGroupedList {
                val experimental = "iOS液态玻璃（试验性）"
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.localized_ff2347ed4de2),
                    if (s.uiStyle == "iOS液态玻璃") experimental else s.uiStyle,
                    listOf(experimental, "ColorOS流体"), showTopSeparator = false) {
                    if (it == experimental) {
                        if (s.uiStyle != "iOS液态玻璃") experimentalStyleWarning = true
                    } else user.updateSettings(user.settings.copy(uiStyle = "ColorOS流体"))
                }
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.localized_3a983954d6e8), s.theme, listOf("跟随系统", "亮色", "暗色"),
                    showTopSeparator = true) { user.updateSettings(user.settings.copy(theme = it)) }
                InterfaceLanguagePreference()
                AppListRow(stringResource(R.string.theme_color_title), detail = if (s.monetEnabled) "Monet" else stringResource(when (s.themeColor) {
                    "奶龙黄" -> R.string.theme_nailong
                    "酷安绿" -> R.string.theme_green
                    "天空蓝" -> R.string.theme_blue
                    "自定义" -> R.string.theme_custom
                    else -> R.string.theme_white
                }),
                    leading = { AppIcon("paintpalette", null) },
                    onClick = { picker = "themeColor" })
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_c3c6107cf5f5)) }
        item { PrimaryBackgroundPreference(user) }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_e19085a2c763)) }
        item {
            AppGroupedList {
                AppSwitchPreference(searchTitle = "预测性返回手势（试验性）", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_7622761b77a7)) }, checked = s.predictiveBack,
                    onCheckedChange = { user.updateSettings(user.settings.copy(predictiveBack = it)) })
                AppSwitchPreference(searchTitle = "点按震动触感反馈", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_56105334d28d)) }, checked = s.tapHaptics,
                    onCheckedChange = { user.updateSettings(user.settings.copy(tapHaptics = it)) })
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_d438ed8e274d), s.floatingBarLabelMode,
                    listOf("图标+文本", "仅图标", "仅文本")) {
                    user.updateSettings(user.settings.copy(floatingBarLabelMode = it))
                }
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_c50367982094), detail = "${s.uiScalePercent}%",
                    leading = { AppIcon("display", null) },
                    onClick = { scaleDraft = s.uiScalePercent.toFloat(); picker = "scale" })
            }
        }
        }
        if (section == "theme" || section == "display") {
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_71ada8e3122b)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_f48164ea8a34), detail = rateLabel(s.refreshRateHz),
                    leading = { AppIcon("speedometer", null) },
                    showTopSeparator = false,
                    onClick = { refreshDraft = s.refreshRateHz; picker = "refreshRate" },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                if (LocalColorOsFluidStyle.current) {
                    val supported = io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported()
                    AppSwitchPreference(searchTitle = "COUI模糊效果", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_4d36acf16156)) },
                        // Reflect the user's requested preference, not a transient GPU fallback.
                        // The user can switch off even while an automatic retry is pending.
                        checked = s.couiBlurEnabled,
                        isEnabled = s.couiBlurEnabled || (supported && !MusicRuntime.startupCompatibilityFallback),
                        showTopSeparator = true,
                        onCheckedChange = { enabled ->
                            user.updateSettings(user.settings.copy(couiBlurEnabled = enabled), retryCoui = enabled)
                        })
                    if (s.couiBlurEnabled && !MusicRuntime.startupCompatibilityFallback) {
                        when {
                            !supported -> InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_f1fa16ef24ee))
                            MusicRuntime.couiRetryBlocked -> {
                                InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_8eb447073bca))
                                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_retry_coui_blur), onClick = {
                                    user.updateSettings(user.settings.copy(couiBlurEnabled = true), retryCoui = true)
                                })
                            }
                            !MusicRuntime.couiBlurReady || MusicRuntime.couiCompatibilityFallback ->
                                InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_d9e4d995f898))
                        }
                    }
                    if (MusicRuntime.startupCompatibilityFallback) {
                        AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_05e884d4603f), onClick = {
                            val store = AndroidGlassStartupStore(context.getSharedPreferences(
                                "nailong_music_v1", Context.MODE_PRIVATE))
                            safeRecoveryMessage = if (AppStartupGuard.allowNextLaunch(store))
                                "已解除首屏保护锁，请完全退出后重新打开。"
                            else "无法写入启动偏好。"
                        })
                    }
                } else {
                AppSwitchPreference(searchTitle = "液态玻璃折射（实验性）", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_59b84f948744)) },
                    checked = s.liquidGlassEnabled && !MusicRuntime.glassCompatibilityFallback &&
                        !MusicRuntime.startupCompatibilityFallback,
                    isEnabled = !MusicRuntime.startupCompatibilityFallback,
                    showTopSeparator = true,
                    onCheckedChange = {
                        if (!MusicRuntime.startupCompatibilityFallback)
                            user.updateSettings(s.copy(liquidGlassEnabled = it), retryGlass = it)
                    })
                AppSwitchPreference(searchTitle = "启用色散", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_330231ada04d)) },
                     description = "关闭后停用色散、边缘反光及折射，使用原生兼容材质。",
                     checked = s.glassChromaticAberration,
                     onCheckedChange = { user.updateSettings(user.settings.copy(glassChromaticAberration = it)) })
                 if (s.liquidGlassEnabled && s.glassChromaticAberration && !MusicRuntime.glassCompatibilityFallback &&
                    !MusicRuntime.startupCompatibilityFallback) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        var clarityDraft by remember(s.glassClarityLevel) { mutableFloatStateOf(s.glassClarityLevel.toFloat()) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(androidx.compose.ui.res.stringResource(R.string.localized_519ace7fb6f4), style = AppTypography.body)
                            Text("${clarityDraft.roundToInt() + 1}/5", style = AppTypography.subheadline,
                                color = LocalGlassColors.current.secondaryContent)
                        }
                        // Glasmio's original liquid slider; only persist one of five detents.
                        AppSlider(value = clarityDraft, valueRange = 0f..4f,
                            onValueChange = { clarityDraft = it },
                            onValueChangeFinished = {
                                val level = clarityDraft.roundToInt().coerceIn(0, 4)
                                if (level != user.settings.glassClarityLevel)
                                    user.updateSettings(user.settings.copy(glassClarityLevel = level))
                            }, onValueChangeCancelled = { clarityDraft = user.settings.glassClarityLevel.toFloat() })
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(androidx.compose.ui.res.stringResource(R.string.localized_fa60eff03e42), style = AppTypography.caption1,
                                color = LocalGlassColors.current.secondaryContent)
                            Text(androidx.compose.ui.res.stringResource(R.string.localized_36bab7a3de7f), style = AppTypography.caption1,
                                color = LocalGlassColors.current.secondaryContent)
                        }
                    }
                }
                if (MusicRuntime.startupCompatibilityFallback) {
                    InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_6244810f12d2))
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_05e884d4603f),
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
                    InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_dd2a86721753))
                }
                if (safeRecoveryMessage.isNotBlank()) InfoNote(safeRecoveryMessage)
            }
        }
        }
        if (section == "xiaomiIsland" || section == "colorOsIsland") {
            item { AppGroupedList { IslandLyricSettings(user, xiaomi = section == "xiaomiIsland") } }
        }
        if (section == "playback") {
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_c8c236b2df53)) }
        item {
            AppGroupedList {
                AppSwitchPreference(searchTitle = "记住播放进度", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_cab2355fdc1a)) },
                    checked = s.rememberProgress, showTopSeparator = false,
                    onCheckedChange = { user.updateSettings(s.copy(rememberProgress = it)) })
                AppSwitchPreference(searchTitle = "启动软件时自动播放", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_7c24c7ed5b26)) },
                    description = "恢复上次歌曲后自动开始播放；默认关闭",
                    checked = s.autoPlayOnLaunch,
                    onCheckedChange = { user.updateSettings(user.settings.copy(autoPlayOnLaunch = it)) })
                AppSwitchPreference(searchTitle = "边听边存", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_d6593f3c54da)) },
                    description = "自动保存有下载权限的完整歌曲，可能额外消耗流量。",
                    checked = s.listenSaveEnabled,
                    onCheckedChange = { user.updateSettings(user.settings.copy(listenSaveEnabled = it)) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_c3e19025714a), detail = "${s.listenSaveLimitGb} GB",
                    subtitle = "超出上限自动删除最早保存的歌曲",
                    onClick = { picker = "listenSaveLimit" })
                AppSwitchPreference(searchTitle = "允许播放试听片段", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_f6b7ed124ddd)) },
                    description = "关闭时仅播放可用完整版本，并尝试匹配其他平台。",
                    checked = s.allowPreviewPlayback,
                    onCheckedChange = { user.updateSettings(user.settings.copy(allowPreviewPlayback = it)) })
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_00e98721a651)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_13c2f86425fa), detail = s.playerLyrics.animation.label,
                    onClick = { playerLyricsDialog = true })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_547bdea07f8d), detail = s.lyricPush.protocol.label, onClick = { lyricPushDialog = true })
                AppListRow(stringResource(R.string.xiaomi_island_experimental), detail = if (s.lyricPush.xiaomiIsland) "已开启" else "已关闭",
                    onClick = { onSection("xiaomiIsland") })
                AppListRow(stringResource(R.string.coloros_island_experimental), detail = if (s.lyricPush.colorOsLockscreen || (s.lyricPush.protocol == LyricPushProtocol.LYRIC_INFO && s.lyricPush.colorOs)) "已开启" else "已关闭",
                    onClick = { onSection("colorOsIsland") })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_67468245f872), detail = if (s.desktop.enabled) "已开启" else "已关闭",
                    onClick = { desktopLyricsDialog = true },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppSwitchPreference(searchTitle = "显示歌词翻译", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_aa7b37bb1a9d)) },
                    description = "歌曲提供翻译时显示",
                    checked = s.lyricTranslation,
                    onCheckedChange = { user.updateSettings(s.copy(lyricTranslation = it)) })
                AppSwitchPreference(searchTitle = "显示歌词罗马音", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_33651f725204)) },
                    description = "歌曲提供罗马音时显示",
                    checked = s.lyricRomanization,
                    onCheckedChange = { user.updateSettings(s.copy(lyricRomanization = it)) })
                AppSwitchPreference(searchTitle = "显示蓝牙歌词（完整）", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_5da65c5b825c)) },
                    description = "部分蓝牙设备/车机支持滚动歌词元数据",
                    checked = s.bluetoothFullLyrics,
                    isEnabled = !bluetoothWarning,
                    onCheckedChange = { requested ->
                        if (requested && !s.bluetoothFullLyrics) bluetoothWarning = true
                        else if (!requested) user.updateSettings(user.settings.copy(bluetoothFullLyrics = false))
                    })
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_82a80286c403)) }
        item {
            AppGroupedList {
                AppSwitchPreference(searchTitle = "与其他应用同时播放", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_4dac3da42780)) },
                    description = "不主动抢占其他应用的音频焦点",
                    checked = s.simultaneousPlayback,
                    onCheckedChange = { user.updateSettings(user.settings.copy(simultaneousPlayback = it)) })
                AppSwitchPreference(searchTitle = "蓝牙耳机断连时自动暂停播放", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_923fef96e649)) },
                    description = "蓝牙音频设备断开后暂停当前歌曲，切换到其他蓝牙设备时继续播放",
                    checked = s.pauseOnBluetoothDisconnect,
                    onCheckedChange = { user.updateSettings(user.settings.copy(pauseOnBluetoothDisconnect = it)) })
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_e6ee09e560c4), s.transitionMode.label,
                    SongTransition.entries.map { it.label }) { label ->
                    val mode = SongTransition.entries.first { it.label == label }
                    user.updateSettings(user.settings.copy(transitionMode = mode))
                }
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_d2598dc08bfe)) }
        item {
            AppGroupedList {
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_519eeb294714), if (s.conceptPlayer) "概念模式" else "经典模式",
                    listOf("概念模式", "经典模式"), showTopSeparator = false) {
                    user.updateSettings(user.settings.copy(conceptPlayer = it == "概念模式"))
                }
                AppSwitchPreference(searchTitle = "封面动态取色", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_10c9eb7d4fd1)) }, checked = s.immersivePalette,
                    onCheckedChange = { user.updateSettings(user.settings.copy(immersivePalette = it)) })
                AppSwitchPreference(searchTitle = "环境流体动画", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_54c57e032046)) }, checked = s.immersiveMotion,
                    onCheckedChange = { user.updateSettings(user.settings.copy(immersiveMotion = it)) })
                AppSwitchPreference(searchTitle = "进度条光束", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_dfce2c3d0c3f)) }, checked = s.immersiveSeekGlow,
                    onCheckedChange = { user.updateSettings(user.settings.copy(immersiveSeekGlow = it)) })
                AppSwitchPreference(searchTitle = "副歌进度标记", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_035197b44c30)) }, checked = s.immersiveChorus,
                    onCheckedChange = { user.updateSettings(user.settings.copy(immersiveChorus = it)) })
                AppSwitchPreference(searchTitle = "三行歌词预览", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_15b8203518be)) }, checked = s.immersiveThreeLines,
                    onCheckedChange = { user.updateSettings(user.settings.copy(immersiveThreeLines = it)) })
                AppSwitchPreference(searchTitle = "显示剩余播放时间", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_d82b6e54ddf7)) }, checked = s.immersiveRemaining,
                    onCheckedChange = { user.updateSettings(user.settings.copy(immersiveRemaining = it)) })
                AppSwitchPreference(searchTitle = "沉浸式高对比度控件", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_57c15a41c730)) }, checked = s.immersiveHighContrast,
                    onCheckedChange = { user.updateSettings(user.settings.copy(immersiveHighContrast = it)) })
                AppSwitchPreference(searchTitle = "位于播放页时屏幕常亮", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_82627227bca7)) },
                    description = "仅在完整播放页显示时阻止自动熄屏",
                    checked = s.keepPlayerScreenOn,
                    onCheckedChange = { user.updateSettings(user.settings.copy(keepPlayerScreenOn = it)) })
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_4dba39866b76)) }
        item {
            AppGroupedList {
                AppSwitchPreference(searchTitle = "预加载下一首", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_879c818506c8)) },
                    checked = s.preloadNext,
                    onCheckedChange = { user.updateSettings(user.settings.copy(preloadNext = it)) })
                if (s.preloadNext || searchFocus?.title == "允许计费网络预加载") {
                    AppSwitchPreference(searchTitle = "允许计费网络预加载", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_270fe2493e14)) },
                        description = "包括移动网络，会额外消耗流量",
                        checked = s.preloadOnMetered,
                        onCheckedChange = { user.updateSettings(user.settings.copy(preloadOnMetered = it)) })
                }

            }
        }
        }
        if (section == "search") {
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_2874151bd36b)) }
        item {
            AppGroupedList {
                AppSwitchPreference(searchTitle = "显示热门搜索", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_1adecc4c29b7)) },
                    checked = s.hotSearch,
                    showTopSeparator = false,
                    onCheckedChange = { user.updateSettings(s.copy(hotSearch = it)) })
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_3ed65480c7a1),
                    if (s.lastSearchAllPlatforms ?: s.defaultSearchAllPlatforms) "全部平台" else "搜索页右上角选择的音乐平台",
                    listOf("搜索页右上角选择的音乐平台", "全部平台"), showTopSeparator = true) {
                    user.updateSettings(user.settings.copy(defaultSearchAllPlatforms = it == "全部平台", lastSearchAllPlatforms = it == "全部平台"))
                }
                AppSwitchPreference(searchTitle = "显示历史搜索记录", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_5d205859b9a2)) },
                    checked = s.searchHistory,
                    onCheckedChange = { user.updateSettings(s.copy(searchHistory = it)) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_02c0ab8fbd15), detail = "${user.searches.size} 条",
                    onClick = { clearHistoryConfirmation = true })
            }
        }
        }
        if (section == "data") {
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_f60059e4e849)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_3244c8e6eee2), subtitle = "歌单、收藏与播放历史", showTopSeparator = false,
                    onClick = onBackup, leading = { AppIcon("externaldrive.badge.icloud", null) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_932af9034f8f),
                    onClick = onStorage, leading = { AppIcon("externaldrive", null) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_148554e08380), subtitle = "Wi-Fi 与移动数据", onClick = onNetworkUsage,
                    leading = { AppIcon("chart.bar.doc.horizontal", null) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_f988df886e7d), onClick = onDownloads,
                    leading = { AppIcon(SfSymbol.Download, null) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_8745995bee00), detail = BuildConfig.VERSION_NAME, onClick = onAbout,
                    leading = { AppIcon(SfSymbol.InfoCircle, null) },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        }
    }
    } // Compact settings rows
    } // Settings list
    if (lyricPushDialog) LyricPushSettingsDialog(user) { lyricPushDialog = false }
    if (playerLyricsDialog) {
        val player = MusicRuntime.player(context)
        PlayerLyricsSettingsDialog(user, player.track, player.queueOriginTrack,
            expandOffsetInitially = searchFocus?.title == "时间偏移（仅此歌曲）") { playerLyricsDialog = false }
    }
    if (desktopLyricsDialog) DesktopLyricsSettingsDialog(user) { desktopLyricsDialog = false }
    if (experimentalStyleWarning) AppAlertDialog(
        onDismissRequest = { experimentalStyleWarning = false }, title = "试验性 UI 样式") {
        Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_89f1499b3c55),
            modifier = Modifier.fillMaxWidth(), style = AppTypography.body,
            color = if (LocalGlassColors.current.isDark) Color(0xFFFF6961) else Color(0xFFC62828),
            fontWeight = FontWeight.SemiBold)
        AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
            experimentalStyleWarning = false
            user.updateSettings(user.settings.copy(uiStyle = "iOS液态玻璃"))
        }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_8294534820a3)) }
        AppButton(modifier = Modifier.fillMaxWidth(), onClick = { experimentalStyleWarning = false }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
    }
    if (clearHistoryConfirmation) ConfirmClearSearchHistory(user) { clearHistoryConfirmation = false }
    if (bluetoothWarning) {
        AppAlertDialog(onDismissRequest = { bluetoothWarning = false },
            title = "开启完整蓝牙歌词前请确认",
            message = "警惕在驾驶途中观看歌词内容，一定要注意安全，避免出现意外事故！") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppButton(onClick = {
                    bluetoothWarning = false
                    user.updateSettings(user.settings.copy(bluetoothFullLyrics = true))
                }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_02e85408d8c1)) }
                AppButton(onClick = { bluetoothWarning = false }, modifier = Modifier.fillMaxWidth()) {
                    Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel))
                }
            }
        }
    }
    if (picker == "listenSaveLimit") {
        var limit by remember { mutableStateOf(s.listenSaveLimitGb.toString()) }
        val parsed = limit.toIntOrNull()?.takeIf { it in 1..200 }
        AppAlertDialog(onDismissRequest = { picker = null }, title = "边听边存存储上限") {
            AppTextField(limit, { limit = it.filter(Char::isDigit).take(3) }, placeholder = "1–200 GB")
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = parsed != null, onClick = {
                parsed?.let { user.updateSettings(user.settings.copy(listenSaveLimitGb = it)) }
                picker = null
            }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_save)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { limit = "20" }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_2912f3fec856)) }
        }
    }
    if (picker == "themeColor") ThemeColorDialog(user) { picker = null }
    if (picker == "refreshRate") {
        AppAlertDialog(onDismissRequest = { picker = null }, title = androidx.compose.ui.res.stringResource(R.string.localized_f48164ea8a34)) {
            RefreshRatePreferenceRow(refreshDraft) { refreshDraft = it }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                user.updateSettings(user.settings.copy(refreshRateHz = refreshDraft))
                picker = null
            }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_747782c51d79)) }
        }
    }
    if (picker == "scale") {
        AppAlertDialog(onDismissRequest = { picker = null }, title = androidx.compose.ui.res.stringResource(R.string.localized_c50367982094),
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
                    user.updateSettings(user.settings.copy(uiScalePercent = 90))
                    scaleDraft = 90f
                    picker = null
                }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_234ba762819a)) }
                AppButton(onClick = {
                    user.updateSettings(user.settings.copy(uiScalePercent = scaleDraft.roundToInt().coerceIn(60, 120)))
                    picker = null
                }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_2617b70da6ca)) }
            }
        }
    }
}

@Composable
fun NetworkSettingsScreen(user: UserData, state: LazyListState, padding: PaddingValues, collapse: () -> Float) {
    var qualityTestOpen by remember { mutableStateOf(false) }
    if (qualityTestOpen) QualityTestDialog { qualityTestOpen = false }
    var sourceDialog by remember { mutableStateOf(false) }
    var inputUrl by remember { mutableStateOf("") }
    var sourceError by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importingScript by remember { mutableStateOf(false) }
    val sourcePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importingScript) {
            importingScript = true
            scope.launch {
                try {
                    sourceError = if (user.importCustomScript(uri)) "已导入本地 LX 音源，播放时验证接口兼容性" else "该音源已存在"
                } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (e: Exception) { sourceError = e.message.orEmpty().ifBlank { "导入失败，请重新选择文件" } }
                finally { importingScript = false }
            }
        }
    }
    val settings = user.settings
    val remote = remember(context.applicationContext) { MusicRuntime.remote(context) }
    val cloudIndex by remote.indexUpdates.collectAsState()
    val cloudLinks = cloudIndex.urls
    var refreshing by remember { mutableStateOf(false) }
    var cloudStatus by remember { mutableStateOf("") }
    val speed = remember { mutableStateMapOf<String, String>() }
    val speedDetails = remember { mutableStateMapOf<String, List<String>>() }
    val choices = AudioQualityPolicy.expected.map(AudioQualityPolicy::label)
    fun selectedQuality(label: String) = AudioQualityPolicy.expected.first { AudioQualityPolicy.label(it) == label }
    fun measure(link: String) {
        if (speed.values.any { it.startsWith("测速中") }) return
        if (MusicRuntime.resolving) { speed[link] = "歌曲解析中，请稍后测速"; return }
        if (!user.sourceEnabled(link)) { speed[link] = "请先启用音源"; return }
        speed[link] = "测速中…"
        speedDetails.remove(link)
        scope.launch {
            val results = linkedMapOf<Platform, String>()
            try {
                MusicRuntime.sources(context).measurePlatforms(link) { platform, result ->
                    results[platform] = result
                    speedDetails[link] = results.entries.map { "${it.key.title} ${it.value}" }
                    speed[link] = "测速中 · ${results.size}/${Platform.entries.size}"
                }
                speed[link] = results.entries.joinToString("\n") { "${it.key.title} ${it.value}" }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                speed.remove(link)
                throw cancel
            } catch (_: Exception) { speed[link] = "音源脚本加载或初始化失败" }
        }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_8f3cd7fc844c), collapse) }
        item { AppGroupedList { AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_d5d5d2b15144), subtitle = "逐平台、逐档测速与音频头核验", showTopSeparator = false, leading = { AppIcon("speedometer", null) }, onClick = { qualityTestOpen = true }) } }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_6826848d93f9)) }
        item {
            AppGroupedList {
                GlasmioCascadeChoiceRow("Wi-Fi", AudioQualityPolicy.label(settings.wifiQuality), choices,
                    showTopSeparator = false) { user.updateSettings(user.settings.copy(wifiQuality = selectedQuality(it))) }
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_2d05ff08f511), AudioQualityPolicy.label(settings.cellularQuality), choices) {
                    user.updateSettings(user.settings.copy(cellularQuality = selectedQuality(it)))
                }
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_d65b7290465f), AudioQualityPolicy.label(settings.meteredQuality), choices) {
                    user.updateSettings(user.settings.copy(meteredQuality = selectedQuality(it)))
                }
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_dea1b876aeb2), AudioQualityPolicy.label(settings.otherQuality), choices) {
                    user.updateSettings(user.settings.copy(otherQuality = selectedQuality(it)))
                }
                AppSwitchPreference(searchTitle = "优先全景声", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_6932716b57d7)) },
                    description = "仅尝试音源真实声明支持的空间音频档位",
                    checked = settings.preferAtmos,
                    onCheckedChange = { user.updateSettings(user.settings.copy(preferAtmos = it)) })
                InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_4c1173e0ff39))
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.ui_cloud_source_heading)) }
        item {
            AppGroupedList {
                AppListRow(if (refreshing) "正在更新云端音源…" else "更新音源清单",
                    showTopSeparator = false, enabled = !refreshing, onClick = {
                        refreshing = true
                        scope.launch {
                            try {
                                val ok = remote.refresh(interactive = true, force = true)
                                if (ok) user.enableCloudSources(remote.sourceUrls)
                                cloudStatus = if (ok) "已更新 ${remote.sourceUrls.size} 条音源" else remote.lastRefreshIssue
                            } finally { refreshing = false }
                        }
                    })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_last_read), detail = if (cloudIndex.lastSuccess > 0)
                    java.text.DateFormat.getDateTimeInstance().format(java.util.Date(cloudIndex.lastSuccess))
                    else "尚未成功读取")
                if (cloudStatus.isNotBlank()) InfoNote(cloudStatus)
                else if (remote.lastRefreshIssue.isNotBlank()) InfoNote(remote.lastRefreshIssue)
                if (cloudLinks.isEmpty()) InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_no_sources))
            }
        }
        items(cloudLinks, key = { "cloud:$it" }) { link ->
            AppGroupedList {
                AppSwitchPreference(title = { Text("服务器音源${cloudLinks.indexOf(link) + 1}") },
                    description = "云端奶龙服务器音源", checked = user.sourceEnabled(link),
                    showTopSeparator = false, onCheckedChange = { user.setSourceEnabled(link, it) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_3adeeec93585), detail = if (speed[link]?.startsWith("测速中") == true) speed[link]!! else "逐平台测试",
                    onClick = { measure(link) })
                (speedDetails[link] ?: speed[link]?.takeUnless { it.startsWith("测速中") }?.lines().orEmpty()).let { result ->
                    result.forEach { line ->
                        Text(line, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
                            style = AppTypography.footnote,
                            color = if (line.contains("失败") || line.contains("无测试歌曲") || line.contains("超时") ||
                                line.contains("不支持") || line.contains("未返回"))
                                Color(0xFFD32F2F) else LocalGlassColors.current.secondaryContent)
                    }
                }
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_f2002bbe3b85)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_425f3be1edc1), detail = "${user.customScriptUrls.size} 条",
                    showTopSeparator = false, onClick = { sourceDialog = true },
                    leading = { AppIcon("curlybraces", "用户自定义音源接口") })
                AppSwitchPreference(searchTitle = "第三方音源网络防护", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_12e7cd36decd)) },
                    description = "限制第三方脚本访问本机与内网",
                    checked = settings.thirdPartyNetworkProtection && user.customScriptUrls.isNotEmpty(),
                    isEnabled = user.dataLoaded && user.customScriptUrls.isNotEmpty(),
                    onCheckedChange = { enabled ->
                        if (user.customScriptUrls.isNotEmpty())
                            user.updateSettings(user.settings.copy(thirdPartyNetworkProtection = enabled))
                    })
            }
        }
        items(user.customScriptUrls.toList(), key = { "custom:$it" }) { link ->
            AppGroupedList {
                AppSwitchPreference(title = { Text(user.customScriptLabel(link)) },
                    description = "自定义音源", checked = user.sourceEnabled(link),
                    showTopSeparator = false, onCheckedChange = { user.setSourceEnabled(link, it) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_3adeeec93585), detail = if (speed[link]?.startsWith("测速中") == true) speed[link]!! else "逐平台测试",
                    onClick = { measure(link) })
                (speedDetails[link] ?: speed[link]?.takeUnless { it.startsWith("测速中") }?.lines().orEmpty()).let { result ->
                    result.forEach { line ->
                        Text(line, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
                            style = AppTypography.footnote,
                            color = if (line.contains("失败") || line.contains("无测试歌曲") || line.contains("超时") ||
                                line.contains("不支持") || line.contains("未返回"))
                                Color(0xFFD32F2F) else LocalGlassColors.current.secondaryContent)
                    }
                }
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_4e1d4a5f34fa), onClick = { user.deleteCustomScript(link) })
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_a0a01cc0db95)) }
        item {
            AppGroupedList {
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.localized_a0a01cc0db95), settings.lyricSource,
                    LyricSourcePolicy.choices,
                    showTopSeparator = false) { user.updateSettings(user.settings.copy(lyricSource = it)) }
            }
        }
    }
    if (sourceDialog) {
        AppAlertDialog(onDismissRequest = { sourceDialog = false },
            title = "用户自定义音源",
            message = "可以添加 HTTPS .js 链接或导入本地 LX .js 音源文件。请只使用可信且有权使用的脚本，它们会在受限运行环境中请求音频地址。") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(value = inputUrl, onValueChange = { inputUrl = it },
                    placeholder = "https://example.com/source.js")
                AppButton(onClick = {
                    if (user.addCustomScript(inputUrl.trim())) { inputUrl = ""; sourceError = "" }
                    else sourceError = "地址无效或已存在，仅接受 HTTPS .js 链接"
                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_7a8a11ead507)) }
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !importingScript,
                    onClick = { sourcePicker.launch(arrayOf("*/*")) }) {
                    Text(if (importingScript) "正在导入…" else "导入本地 .js 音源")
                }
                if (sourceError.isNotBlank()) InfoNote(sourceError)
                user.customScriptUrls.forEach { url ->
                    AppListRow(user.customScriptLabel(url), onClick = { user.deleteCustomScript(url) },
                        trailing = { AppIcon("trash", androidx.compose.ui.res.stringResource(R.string.localized_4e1d4a5f34fa)) })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun SearchOverlay(
    state: LazyListState,
    query: String,
    platform: Platform, onPlatform: (Platform) -> Unit,
    kind: SearchKind, onKind: (SearchKind) -> Unit,
    allPlatforms: Boolean = false, onAllPlatforms: (Boolean) -> Unit = {},
    results: ResultPage<MusicTrack>, playlists: ResultPage<MusicCollection>,
    hotWords: ResultPage<String>, loading: Boolean, loadingMore: Boolean,
    user: UserData, contentPadding: PaddingValues,
    onSong: (MusicTrack) -> Unit, onOpenPlaylist: (MusicCollection) -> Unit,
    onSavePlaylist: (MusicCollection) -> Unit,
    onKeyword: (String) -> Unit, onLoadMore: () -> Unit,
    onOpenFeature: (SettingSearchEntry) -> Unit = {},
    recommended: List<MusicTrack> = emptyList(), landingCharts: List<MusicCollection> = emptyList(),
    onCatalog: (MusicTrack) -> Unit = {},
    playlistScope: String? = null, inPlaylist: Boolean = false, onPlaylistScope: (Boolean) -> Unit = {},
) {
    if (playlistScope != null && inPlaylist) {
        LazyColumn(state=state, modifier=Modifier.fillMaxSize(), contentPadding=contentPadding,
            verticalArrangement=Arrangement.spacedBy(8.dp), flingBehavior = appScrollFlingBehavior()) {
            item { Text(androidx.compose.ui.res.stringResource(R.string.localized_02d61e45fb16), style=AppTypography.title2) }
            item { AppButton(modifier=Modifier.fillMaxWidth(), onClick={onPlaylistScope(false)}) { Text(androidx.compose.ui.res.stringResource(R.string.localized_519898e491b1)) } }
            item { InfoNote(playlistScope+" · "+if(loading) "正在读取歌曲…" else "${results.items.size} 首匹配歌曲") }
            if (results.note.isNotBlank()) item { InfoNote(results.note) }
            items(results.items.distinctBy { it.libraryKey }, key={it.libraryKey}) { SongRow(it,user,onSong) }
        }
        return
    }
    var clearHistoryConfirmation by remember { mutableStateOf(false) }
    val searchContext = androidx.compose.ui.platform.LocalContext.current
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(contentPadding),
        contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(8.dp), flingBehavior = appScrollFlingBehavior()) {
        item(key = "search-heading") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text(androidx.compose.ui.res.stringResource(R.string.nav_search), style = AppTypography.title2)
                PlatformSelector(platform, onPlatform)
            }
        }
        if (playlistScope != null) item { AppButton(modifier=Modifier.fillMaxWidth(),onClick={onPlaylistScope(true)}) { Text(androidx.compose.ui.res.stringResource(R.string.localized_02d61e45fb16)) } }
        item(key = "search-scope") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onAllPlatforms(!allPlatforms) }) {
                Text(if (allPlatforms) "搜索范围：全部平台" else "搜索范围：${platform.title}")
            }
        }
        item(key = "search-types") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), flingBehavior = appScrollFlingBehavior()) {
                items(SearchKind.entries) { filter ->
                    val selected = filter == kind
                    Box(Modifier.clip(CircleShape)
                        .background(if (selected) LocalGlassColors.current.accent else LocalGlassColors.current.container)
                        .clickable { onKind(filter) }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(filter.label, color = if (selected) Color.White else LocalGlassColors.current.content,
                            style = AppTypography.subheadline)
                    }
                }
            }
        }
        if (kind == SearchKind.FEATURES) {
            val matches = searchSettings(query, context = searchContext)
            if (query.isBlank()) item { InfoNote(androidx.compose.ui.res.stringResource(R.string.localized_980d2b3ad76d)) }
            else if (matches.isEmpty()) item { InfoNote(androidx.compose.ui.res.stringResource(R.string.localized_0c62a14332d5)) }
            items(matches, key = { "${it.destination}:${it.title}" }) { entry ->
                AppListRow(localizedLabel(entry.title), modifier = appStandaloneRowBackground(), showTopSeparator = false,
                    subtitle = if (entry.destination.startsWith("settings:"))
                        localizedLabel(settingsSectionTitle(entry.destination.substringAfter(":")))
                        else musicDestination("settings", entry.destination, null).title,
                    onClick = { onOpenFeature(entry) })
            }
        } else if (query.isBlank()) {
            val showHot = user.settings.hotSearch
            val showHistory = user.settings.searchHistory
            val hot = if (showHot) hotWords.items.distinct() else emptyList()
            val history = if (showHistory) user.searches.toList() else emptyList()
            if (showHistory) {
                item(key = "search-history") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(androidx.compose.ui.res.stringResource(R.string.localized_3b5ac9baaaae), Modifier.weight(1f), style = AppTypography.headline)
                            if (history.isNotEmpty()) AppIconButton(
                                onClick = { clearHistoryConfirmation = true }, size = 32.dp) {
                                AppIcon("trash", androidx.compose.ui.res.stringResource(R.string.localized_02c0ab8fbd15), size = 18.dp)
                            }
                        }
                        if (history.isEmpty()) InfoNote(androidx.compose.ui.res.stringResource(R.string.localized_e38a84eb40e0))
                        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            history.forEach { word ->
                                Box(Modifier.clip(CircleShape)
                                    .background(LocalGlassColors.current.container)
                                    .combinedClickable(onClick = { onKeyword(word) },
                                        onLongClick = { user.removeSearch(word) }, onLongClickLabel = "删除搜索记录")
                                    .padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    Text(word, style = AppTypography.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            if (recommended.isNotEmpty()) {
                item(key = "search-recommendations") {
                    SectionHeader(androidx.compose.ui.res.stringResource(R.string.localized_85a913c6a681), "来自当前平台的每日推荐")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = appScrollFlingBehavior()) {
                        items(recommended.take(24).chunked(3)) { group ->
                            Column(Modifier.width(242.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                group.forEach { track ->
                                    SongRow(track, user, onSong, favorite = false, allowDownload = false)
                                }
                            }
                        }
                    }
                }
            }
            if (showHot) item(key = "search-hot") {
                SectionHeader(androidx.compose.ui.res.stringResource(R.string.localized_4da1686a9f7d), platform.title)
                if (hot.isEmpty()) InfoNote(hotWords.note.ifBlank { "暂无平台热搜" })
                else LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = appScrollFlingBehavior()) {
                    items(hot.chunked(6)) { group ->
                        AppGroupedList(Modifier.width(210.dp)) {
                            group.forEach { word ->
                                AppListRow(word, showDisclosure = false, onClick = { onKeyword(word) })
                            }
                        }
                    }
                }
            }
            if (landingCharts.isNotEmpty()) item(key = "search-charts") {
                SectionHeader(androidx.compose.ui.res.stringResource(R.string.localized_dce12ccce691), platform.title)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = appScrollFlingBehavior()) {
                    items(landingCharts.take(30).chunked(3)) { group ->
                        Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            group.forEach { card ->
                                CollectionQuickRow(card, { onOpenPlaylist(card) }, modifier = appStandaloneRowBackground(),
                                    saved = user.isCollectionSaved(card), onSave = { onSavePlaylist(card) })
                            }
                        }
                    }
                }
            }
        } else {
            val page = if (kind.trackResults) results else null
            val listPage = if (kind == SearchKind.PLAYLIST) playlists else null
            if (loading) item(key = "search-busy") { InfoNote(androidx.compose.ui.res.stringResource(R.string.localized_c37059a3d9df)) }
            if (page?.note?.isNotBlank() == true) item(key = "search-note") { InfoNote(page.note) }
            if (listPage?.note?.isNotBlank() == true) item(key = "playlist-note") { InfoNote(listPage.note) }
            if (kind.trackResults) {
                if (results.items.isNotEmpty()) item(key = "search-result-title") {
                    SectionHeader("${kind.label}搜索结果", "已加载 ${results.items.size} 项 · 第 ${results.page} 页")
                }
                items(results.items.distinctBy { "${it.platform.key}:${it.id}" }, key = { "song:${it.platform.key}:${it.id}" }, contentType = { "song" }) { track ->
                    if (kind == SearchKind.ALBUM || kind == SearchKind.ARTIST)
                        AppListRow(track.title, subtitle = track.artist.ifBlank { track.platform.title },
                            modifier = appStandaloneRowBackground(), showTopSeparator = false,
                            leading = { Artwork(track.cover, track.platform, track.title, Modifier.size(48.dp)) },
                            onClick = { onCatalog(track) })
                    else SongRow(track, user, onSong, showAlbum = true, searchResult = true,
                        lyricQuery = query.takeIf { kind == SearchKind.LYRIC })
                }
            } else {
                if (playlists.items.isNotEmpty()) item(key = "playlist-result-title") {
                    SectionHeader(androidx.compose.ui.res.stringResource(R.string.ui_audit_739dee18e6da), "已加载 ${playlists.items.size} 个 · 第 ${playlists.page} 页")
                }
                items(playlists.items.distinctBy { "${it.platform.key}:${it.id}:${it.kind}" }, key = { "playlist:${it.platform.key}:${it.id}:${it.kind}" }) { collection ->
                    CollectionQuickRow(collection, { onOpenPlaylist(collection) },
                        modifier = appStandaloneRowBackground(), saved = user.isCollectionSaved(collection),
                        onSave = { onSavePlaylist(collection) }, trailing = {
                            AppIconButton(onClick = { onSavePlaylist(collection) }, size = 40.dp) {
                                AppIcon(if (user.isCollectionSaved(collection)) "heart.fill" else "heart",
                                    "收藏歌单", size = 18.dp,
                                    tint = if (user.isCollectionSaved(collection)) Color(0xFFEA394B) else LocalGlassColors.current.content)
                            }
                        })
                }
                if (playlists.items.isEmpty() && !loading && playlists.note.isBlank())
                    item(key = "empty-playlist-results") { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_no_matching_playlist)) }
            }
            if (kind.trackResults && results.items.isEmpty() && !loading && results.note.isBlank())
                item(key = "empty-song-results") { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_no_matching_song)) }
            val more = if (kind.trackResults) results.hasMore else playlists.hasMore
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
internal fun SearchQueuedMiniPlayer(player: AudioPlayer, onExpand: () -> Unit,
    onArtworkBoundsChanged: (Rect?) -> Unit, hideArtwork: Boolean, modifier: Modifier,
    backdrop: Backdrop, safeImeMaterial: Boolean, onTapExpand: () -> Unit = onExpand) {
    val promotion = player.searchPromotionTrack
    val next = promotion ?: player.pendingSearchTrack ?: return
    val promoting = promotion != null
    val push = remember(next.libraryKey) { Animatable(0f) }
    LaunchedEffect(next.libraryKey, promoting) {
        if (promoting) push.animateTo(1f, tween(320))
        else push.snapTo(0f)
    }
    val animationDone by remember(push) { derivedStateOf { push.value >= .999f } }
    // Keep the B capsule while the resolver is working. Do not reveal the old A bar
    // again in the gap between clearing the pending slot and Media3 selecting B.
    LaunchedEffect(promotion, animationDone, MusicRuntime.resolving, player.track?.libraryKey) {
        if (promotion != null && animationDone && !MusicRuntime.resolving) {
            kotlinx.coroutines.delay(120L)
            player.finishSearchPromotion(promotion)
        }
    }
    CompositionLocalProvider(LocalGlassAppearance provides if (safeImeMaterial || promoting)
        LocalGlassAppearance.current.copy(liquidGlassEnabled = false, reduceTransparency = true)
        else LocalGlassAppearance.current) {
        BoxWithConstraints(modifier.clipToBounds()) {
            val p = push.value.coerceIn(0f, 1f)
            val gap = 5.dp
            val left = (maxWidth - gap) * .55f
            val right = maxWidth - left - gap
            val travel = left + gap
            Box(Modifier.offset(x = -travel * p).width(left).fillMaxHeight()
                .graphicsLayer { alpha = 1f - push.value.coerceIn(0f, 1f) }) {
                if (promoting) {
                    // Freeze A's identity until it slides away, even if B resolves immediately.
                    val old = player.searchPromotionOrigin
                    QueuedMiniSurface(Modifier.fillMaxSize(), backdrop) {
                        Row(Modifier.fillMaxSize().padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            old?.let { Artwork(it.cover, it.platform, it.title, Modifier.size(40.dp), track = it) }
                            Column(Modifier.weight(1f).padding(start = 7.dp)) {
                                Text(old?.title.orEmpty(), style = AppTypography.headline, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text(old?.artist.orEmpty(), style = AppTypography.caption2, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else MiniPlayer(player, compact = true, onExpand = onExpand, onTapExpand = onTapExpand,
                    onPrevious = { player.skip(-1) }, onNext = { player.skip(1) },
                    onArtworkBoundsChanged = onArtworkBoundsChanged, hideArtwork = hideArtwork,
                    modifier = Modifier.fillMaxSize(), backdrop = backdrop)
            }
            QueuedMiniSurface(Modifier.offset(x = travel * (1f - p))
                .width((right + travel * p).coerceAtLeast(1.dp)).fillMaxHeight(), backdrop) {
                Row(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Artwork(next.cover, next.platform, next.title, Modifier.size(30.dp + 10.dp * p), track = next)
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text(next.title, style = AppTypography.caption1, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (promoting && MusicRuntime.resolving) "正在准备播放…" else if (promoting) next.artist else "待播",
                            style = AppTypography.caption2, color = LocalGlassColors.current.secondaryContent,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!promoting) AppIconButton(onClick = { player.playQueuedSearchNow(animatePromotion = true) }, size = 34.dp) {
                        AppIcon(SfSymbol.PlayFilled, "立即播放", size = 18.dp)
                    }
                }
            }
        }
    }
}

internal val LocalMiniPlayerBounds = androidx.compose.runtime.compositionLocalOf<(Rect) -> Unit> { {} }

@Composable
fun MiniPlayer(player: AudioPlayer, compact: Boolean, onExpand: () -> Unit,
               onPrevious: () -> Unit, onNext: () -> Unit,
               onArtworkBoundsChanged: (Rect?) -> Unit = {}, hideArtwork: Boolean = false,
               modifier: Modifier = Modifier,
               backdrop: Backdrop = LocalGlassBackdrop.current,
               collapseProgress: Float = if (compact) 1f else 0f,
               colorOsBackdrop: CouiLayerBackdrop? = null, onTapExpand: () -> Unit = onExpand) {
    if (LocalColorOsFluidStyle.current) {
        ColorOsMiniPlayer(player, compact, rememberUpdatedState(collapseProgress), onExpand, onPrevious, onNext,
            onArtworkBoundsChanged, hideArtwork, modifier, colorOsBackdrop = colorOsBackdrop, onTapExpand = onTapExpand)
        return
    }
    val reportBounds = LocalMiniPlayerBounds.current
    val song = player.track
    val pointerKey = song?.let { "${it.platform.key}:${it.id}" } ?: "welcome"
    var drag by remember(pointerKey) { mutableFloatStateOf(0f) }
    val expandNow by rememberUpdatedState(onExpand)
    val nextNow by rememberUpdatedState(onNext)
    val previousNow by rememberUpdatedState(onPrevious)
    val gestureScope = rememberCoroutineScope()
    var releaseJob by remember(pointerKey) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun releaseSwipe() {
        releaseJob?.cancel()
        releaseJob = gestureScope.launch {
            androidx.compose.animation.core.animate(drag, 0f, animationSpec = spring()) { value, _ -> drag = value }
        }
    }
    val offset = drag / 6f
    GlassSurface(
        modifier = modifier
            .onGloballyPositioned { reportBounds(it.boundsInRoot()) }
            .graphicsLayer {
                translationX = offset
                scaleX = 1f + (kotlin.math.abs(offset) / 200f).coerceAtMost(.06f)
            }
            .pointerInput(pointerKey) {
                if (song == null) return@pointerInput
                var dx = 0f
                var dy = 0f
                var axis = 0
                detectDragGestures(
                    onDragStart = {
                        releaseJob?.cancel()
                        dx = 0f
                        dy = 0f
                        axis = 0
                        drag = 0f
                    },
                    onDrag = { change, amount ->
                        dx += amount.x
                        dy += amount.y
                        // Lock the axis on the first drag event; update the position on every event.
                        if (axis == 0) {
                            axis = if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) 1 else 2
                        }
                        drag = if (axis == 1) dx.coerceIn(-160f, 160f) else 0f
                        change.consume()
                    },
                    onDragEnd = {
                        val threshold = 52.dp.toPx()
                        if (axis == 2 && dy < -threshold) {
                            expandNow()
                        } else if (axis == 1) {
                            if (dx > threshold) {
                                previousNow()
                            } else if (dx < -threshold) {
                                nextNow()
                            }
                        }
                        releaseSwipe()
                    },
                    onDragCancel = { releaseSwipe() },
                )
            },
        backdrop = backdrop, shape = Capsule(), style = GlassSurfaceStyle.Navigation,
        onClick = { if (song != null) onTapExpand() },
    ) {
        if (song == null) {
            Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 15.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                AppIcon(SfSymbol.MusicNote, "欢迎使用NLmusic", size = 18.dp,
                    tint = LocalGlassColors.current.accent)
                Spacer(Modifier.width(9.dp))
                Text(androidx.compose.ui.res.stringResource(R.string.localized_7c3736400286), style = AppTypography.subheadline,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            // Melox-inspired single-line glass panel: artwork, two-line metadata,
            // and bare transport controls; the existing scroll morph remains in MainActivity.
            Row(Modifier.fillMaxWidth().height(if(compact) 42.dp else 52.dp)
                .padding(start=if(compact) 7.dp else 8.dp,end=if(compact) 4.dp else 7.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Artwork(song.cover,song.platform,song.title,Modifier.size(if(compact) 30.dp else 40.dp)
                    .onGloballyPositioned { onArtworkBoundsChanged(it.boundsInRoot()) }
                    .graphicsLayer { alpha=if(hideArtwork) 0f else 1f },track=song)
                Spacer(Modifier.width(if(compact) 6.dp else 10.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title,style=if(compact) AppTypography.caption1 else AppTypography.subheadline,
                        fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(song.artist.ifBlank { "未知歌手" },style=AppTypography.caption1,
                        color=LocalGlassColors.current.secondaryContent,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                AppIconButton(onClick={player.toggle()},size=if(compact) 34.dp else 44.dp,sampleBackdrop=false) {
                    AppIcon(if(player.playing) SfSymbol.PauseFilled else SfSymbol.PlayFilled,
                        if(player.playing) "暂停" else "播放",size=if(compact) 18.dp else 23.dp)
                }
                if(!compact) AppIconButton(onClick=onNext,size=40.dp,sampleBackdrop=false) {
                    AppIcon("forward.end.fill","下一首",size=22.dp)
                }
            }
        }
    }
}

@Composable
internal fun ColorOsMiniPlayer(
    player: AudioPlayer,
    compact: Boolean,
    collapseProgress: State<Float>,
    onExpand: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onArtworkBoundsChanged: (Rect?) -> Unit,
    hideArtwork: Boolean,
    modifier: Modifier,
    accessoryOnly: Boolean = false,
    colorOsBackdrop: CouiLayerBackdrop? = null,
    onTapExpand: () -> Unit = onExpand,
) {
    val reportBounds = LocalMiniPlayerBounds.current
    val song = player.track
    val pointerKey = song?.let { "${it.platform.key}:${it.id}" } ?: "welcome"
    val fraction = collapseProgress.value.coerceIn(0f, 1f)
    var drag by remember(pointerKey) { mutableFloatStateOf(0f) }
    val expandNow by rememberUpdatedState(onExpand)
    val nextNow by rememberUpdatedState(onNext)
    val previousNow by rememberUpdatedState(onPrevious)
    val gestureScope = rememberCoroutineScope()
    var releaseJob by remember(pointerKey) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun releaseSwipe() {
        releaseJob?.cancel()
        releaseJob = gestureScope.launch {
            androidx.compose.animation.core.animate(drag, 0f, animationSpec = spring()) { value, _ -> drag = value }
        }
    }
    val offset = drag / 6f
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
        modifier = modifier.onGloballyPositioned { reportBounds(it.boundsInRoot()) }.graphicsLayer {
            translationX = if (accessoryOnly) 0f else offset
            scaleX = if (accessoryOnly) 1f else 1f + (kotlin.math.abs(offset) / 200f).coerceAtMost(.06f)
        }.pointerInput(pointerKey) {
            if (song == null) return@pointerInput
            var dx = 0f
            var dy = 0f
            var axis = 0
            detectDragGestures(
                onDragStart = {
                    releaseJob?.cancel()
                    dx = 0f
                    dy = 0f
                    axis = 0
                    drag = 0f
                },
                onDrag = { change, amount ->
                    dx += amount.x
                    dy += amount.y
                    // Lock the axis on the first drag event; update the position on every event.
                    if (axis == 0) {
                        axis = if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) 1 else 2
                    }
                    drag = if (axis == 1) dx.coerceIn(-160f, 160f) else 0f
                    change.consume()
                },
                onDragEnd = {
                    val threshold = 52.dp.toPx()
                    if (axis == 2 && dy < -threshold) {
                        expandNow()
                    } else if (axis == 1) {
                        if (dx > threshold) {
                            previousNow()
                        } else if (dx < -threshold) {
                            nextNow()
                        }
                    }
                    releaseSwipe()
                },
                onDragCancel = { releaseSwipe() },
            )
        }.clip(navShape)
            .then(if (provider != null) blur else Modifier.background(surface, navShape))
            .clickable(enabled = song != null, onClick = onTapExpand),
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
                COUIIcon(COUIIcons.Music, "欢迎使用NLmusic", tint = COUITheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(9.dp))
                Text(androidx.compose.ui.res.stringResource(R.string.localized_7c3736400286), style = COUITheme.textStyles.bodyM,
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
                ColorOsMiniProgress(player, compact)
            }
        }
    }
}

/** Preserve the original native slider, but transport ticks only invalidate this leaf.
 * The compact progress reads its state exclusively during drawing. */
@Composable
private fun ColorOsMiniProgress(player: AudioPlayer, compact: Boolean) {
    if (!compact) {
        val duration = player.duration.coerceAtLeast(0)
        val progress = if (duration > 0) (player.position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        if (!MusicRuntime.startupCompatibilityFallback) {
            KitProgressBar(
                modifier = Modifier.fillMaxWidth().height(16.dp),
                progress = progress,
                playing = player.playing,
                showConicLight = false,
                expandBackgroundOnPress = false,
                thickness = 4.dp,
            )
            return
        }
        IntentSlider(
            value = progress,
            onValueChange = {}, modifier = Modifier.fillMaxWidth().height(16.dp), enabled = false,
            showThumb = false, materialBackdrop = false,
            playbackState = if (player.playing) IntentSliderPlaybackState.Playing else IntentSliderPlaybackState.Paused,
            size = IntentSliderSize.Small, horizontalPadding = 2.dp,
        )
    } else {
        val trackColor = COUITheme.colorScheme.divider
        val progressColor = COUITheme.colorScheme.primary
        Canvas(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape)) {
            val duration = player.duration
            val progress = if (duration > 0) (player.position.toFloat() / duration).coerceIn(0f, 1f) else 0f
            drawRect(trackColor)
            drawRect(progressColor, size = androidx.compose.ui.geometry.Size(size.width * progress, size.height))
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
        Triple("brush", "刷歌", SfSymbol.MusicNoteTv),
        Triple("mine", "我的", SfSymbol.PersonFilled),
        Triple("settings", "设置", SfSymbol.Gearshape),
    )
    BoxWithConstraints(modifier.width(72.dp)) {
        val searchSize = maxHeight.coerceIn(1.dp, 48.dp)
        val rowHeight = ((maxHeight - searchSize - 28.dp) / entries.size).coerceIn(30.dp, 56.dp)
        val selectedIndex = entries.indexOfFirst { it.first == selectedKey }
        val selectedOffset by animateDpAsState(
            targetValue = (rowHeight + 3.dp) * selectedIndex.coerceAtLeast(0),
            animationSpec = spring(), label = "sideSelection")
        Column(Modifier.heightIn(max = maxHeight), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (maxHeight >= 80.dp) 8.dp else 0.dp)) {
            GlassSurface(modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                backdrop = backdrop, shape = Capsule(), style = GlassSurfaceStyle.Navigation,
                material = NavigationGlassMaterial.RegularLarge, sampleBackdrop = true) {
                Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()).padding(vertical = 7.dp, horizontal = 5.dp)) {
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
                if (labelMode == "仅文本") Text(androidx.compose.ui.res.stringResource(R.string.nav_search), style = AppTypography.caption1,
                    color = if (selectedKey == "search") colors.accent else colors.content)
                else AppIcon(SfSymbol.Search, "搜索", tint = if (selectedKey == "search") colors.accent else colors.content,
                    size = 22.dp)
            }
        }
    }
}

@Composable
private fun appStandaloneRowBackground(): Modifier =
    if (LocalTransparentBackgroundControls.current || LocalColorOsFluidStyle.current) Modifier else Modifier.glasmioGroupedListBackground()

/** Overflow-only scrolling. COUI MarqueeText and GlasmioToolbarTitle supply the two timing profiles. */
@Composable
internal fun Modifier.appTextMarquee(): Modifier = if (!LocalPageMotionAllowed.current || !MusicRuntime.isForeground) this
else if (LocalColorOsFluidStyle.current) {
    basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 0, initialDelayMillis = 1000,
        spacing = MarqueeSpacing(80.dp), velocity = 25.dp)
} else basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 1800, initialDelayMillis = 650)


/** Pride-lee settings/Download port, rendered exclusively with existing Glasmio / COUI controls. */
@Composable
private fun BatchDownloadRow(song: MusicTrack, selected: Boolean, onToggle: () -> Unit) {
    val eligible = SongDownloads.canDownload(song)
    val rowState = rememberSongRowState(song, MusicRuntime.player(LocalContext.current.applicationContext))
    AppListRow(song.title, subtitle = listOfNotNull(song.artist, songStatusText(rowState)).joinToString(" · "),
        titleColor = if (rowState.current) LocalGlassColors.current.accent else Color.Unspecified,
        modifier = appStandaloneRowBackground().then(if (rowState.current) Modifier.background(LocalGlassColors.current.accent.copy(alpha = .18f), RoundedCornerShape(16.dp)) else Modifier).semantics {
            stateDescription = if (!eligible) "不可下载" else if (selected) "已选择" else "未选择"
        },
        showTopSeparator = false, showDisclosure = false,
        leading = { Artwork(song.cover, song.platform, song.title, Modifier.size(42.dp), track = song) },
        trailing = {
            AppButton(onClick = onToggle, enabled = eligible, size = GlasmioButtonSize.Small) {
                if (eligible) SelectionIndicator(selected) else Text(androidx.compose.ui.res.stringResource(R.string.localized_bf4ad761840f))
            }
        }, onClick = { if (eligible) onToggle() })
}

@Composable
internal fun DownloadSettingsScreen(user: UserData, state: LazyListState, padding: PaddingValues,
                                    collapse: () -> Float) {
    val settings = user.downloadSettings
    val context = LocalContext.current.applicationContext
    LaunchedEffect(context) { SongDownloads.restore(context) }
    var editing by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var issue by remember { mutableStateOf("") }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_f988df886e7d), collapse) }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_3926d1bb98be)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_84a96891f215), subtitle = settings.path, showTopSeparator = false,
                    onClick = { editing = "path"; draft = settings.path; issue = "" },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                GlasmioCascadeChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_8a9f6ff62653), settings.quality.label,
                    DownloadQuality.entries.map { it.label }) { label ->
                    val quality = DownloadQuality.entries.first { it.label == label }
                    user.updateDownloadSettings(user.downloadSettings.copy(quality = quality))
                }
                AppSwitchPreference(searchTitle = "自动降低下载音质", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_f5d3ad6c8ac5)) },
                    description = "所选音质不可用时，依次尝试更低音质",
                    checked = settings.allowLowerQuality,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(allowLowerQuality = it)) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_8f4258e64b1a), subtitle = settings.template,
                    onClick = { editing = "template"; draft = settings.template; issue = "" },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item {
            InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_884b8c3a8d8b))
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_caeae79bda30)) }
        item {
            AppGroupedList {
                AppSwitchPreference(searchTitle = "写入歌曲标签（标题、歌手、专辑）", title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_46501417ae9d)) },
                    checked = settings.writeTags, showTopSeparator = false,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(writeTags = it)) })
                AppSwitchPreference(searchTitle = "下载后写入专辑图片（如果可用）", title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_7570751f17d7)) },
                    checked = settings.embedPicture,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedPicture = it)) })
                AppSwitchPreference(searchTitle = "下载后写入歌词（如果可用）", title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_8cdc43f39203)) },
                    checked = settings.embedLyrics,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedLyrics = it)) })
                AppSwitchPreference(searchTitle = "写入歌词翻译", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_21a2aa7b1310)) },
                    checked = settings.embedTranslation, isEnabled = settings.embedLyrics,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedTranslation = it)) })
                AppSwitchPreference(searchTitle = "写入歌词罗马音", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_55722a68df91)) },
                    checked = settings.embedRomanization, isEnabled = settings.embedLyrics,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedRomanization = it)) })
                AppSwitchPreference(searchTitle = "写入增强歌词信息", title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_1b64b7920368)) },
                    checked = settings.embedEnhanced, isEnabled = settings.embedLyrics,
                    onCheckedChange = { user.updateDownloadSettings(user.downloadSettings.copy(embedEnhanced = it)) })
            }
        }
        item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_d4482954ec26)) }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_ea215a153743)) }
        item {
            AppGroupedList {
                val tasks = SongDownloads.tasks.entries.toList().asReversed()
                if (tasks.isEmpty()) AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_a760b56a062a), showTopSeparator = false)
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
                        DownloadStatus.INTERRUPTED -> "已中断 · 可重试"
                    }
                    AppListRow(task.title, subtitle = "${task.quality.label} · $status\n${task.message}",
                        showTopSeparator = index != 0,
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (task.status in setOf(DownloadStatus.INTERRUPTED, DownloadStatus.ERROR, DownloadStatus.CANCELLED))
                                    AppIconButton(onClick = { DownloadConfirmations.retry(key) }, size = 36.dp) {
                                        AppIcon("arrow.clockwise", androidx.compose.ui.res.stringResource(R.string.localized_87dd9db3387c), size = 16.dp)
                                    }
                                AppIconButton(onClick = { if (task.active) SongDownloads.cancel(key) else SongDownloads.dismiss(key) },
                                    size = 36.dp) {
                                    AppIcon(if (task.active) "xmark" else "trash",
                                        if (task.active) "取消下载" else "移除任务记录", size = 16.dp)
                                }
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
                    modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_e083670d03d2)) }
                else {
                    val presets = listOf("歌名-歌手", "歌名 - 歌手", "歌手 - 歌名", "歌名")
                    Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior())) {
                        presets.forEach { preset ->
                            AppListRow(preset, onClick = { draft = preset; issue = "" },
                                trailing = { if (draft == preset) AppIcon("checkmark", androidx.compose.ui.res.stringResource(R.string.ui_selected), size = 16.dp) })
                        }
                    }
                    if (DownloadRules.validTemplate(draft)) Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_e628f1c80e48) + DownloadRules.fileBase(draft,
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
                }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_save)) }
                AppButton(onClick = { editing = null }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
            }
        }
    }
}

@Composable
internal fun SelectionIndicator(selected: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        AppIcon(if (selected) "checkmark.circle.fill" else "circle", null, size = 18.dp,
            tint = if (selected) LocalGlassColors.current.accent else LocalGlassColors.current.secondaryContent)
        Text(if (selected) "已选" else "选择")
    }
}

@Composable
private fun HomeUpdatedAt(time: Long) {
    Text(if (time > 0L) "本地更新时间：" + java.text.DateFormat.getDateTimeInstance(
        java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(time)) else "本地更新时间：暂无",
        style = AppTypography.caption2, color = LocalGlassColors.current.secondaryContent)
}
