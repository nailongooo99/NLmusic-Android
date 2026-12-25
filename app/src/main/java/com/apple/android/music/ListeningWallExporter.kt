package com.apple.android.music

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** CurrentMusicX ListeningWallTemplates / ListeningWallRenderer's 1125px grid layout. */
internal enum class ListeningWallKind { POSTER, WALLPAPER }

/** Only successfully decoded covers enter either wall; failed or missing images never create tiles. */
internal suspend fun loadListeningWallCovers(tracks: List<MusicTrack>): List<Bitmap> = coroutineScope {
    val slots = Semaphore(2)
    tracks.take(20).map { track -> async(Dispatchers.IO) {
        slots.withPermit { withTimeoutOrNull(15_000L) {
            try {
                val known = track.cover.takeIf { it.startsWith("https://") }
                val cached = known?.let { ArtworkCache.load(it) }
                cached ?: ArtworkCache.coverFor(track).takeIf { it.startsWith("https://") }
                    ?.let { ArtworkCache.load(it) }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        } }
    } }.awaitAll().filterNotNull().take(15)
}

@Composable
internal fun ListeningRecordWall(covers: List<Bitmap>, songCount: Int,
                                 exporting: Boolean, loading: Boolean,
                                 onExport: (ListeningWallKind, ListeningWallLayout) -> Unit) {
    var layout by remember { mutableStateOf(ListeningWallLayout.MOSAIC) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (covers.isNotEmpty()) AppWrappingChoices(
            ListeningWallLayout.entries.map { it to it.label }, layout,
            onSelected = { layout = it }, modifier = Modifier.fillMaxWidth())
        if (covers.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))) {
            val tiles = remember(covers.size, layout) { WallTiles.build(covers.size, layout) }
            val unit = maxWidth / WallTiles.WIDTH
            Box(Modifier.fillMaxWidth().height(unit * WallTiles.height(tiles))) {
                tiles.forEachIndexed { index, tile ->
                    Image(covers[index].asImageBitmap(), contentDescription = "专辑封面",
                        modifier = Modifier.offset(x = unit * tile.x, y = unit * tile.y)
                            .size(unit * tile.side).padding(2.dp).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop)
                }
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                Color(0xCC142831), Color.Transparent, Color(0xDF142831),
            ))))
            Column(Modifier.matchParentSize().padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween) {
                Text(androidx.compose.ui.res.stringResource(R.string.localized_944427c9f0fb), color = Color.White, fontWeight = FontWeight.SemiBold,
                    fontSize = 23.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.Bottom) {
                    Text("${songCount} 首 · 聆听珍藏", color = Color.White, fontSize = 15.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppButton(onClick = { onExport(ListeningWallKind.POSTER, layout) },
                enabled = covers.isNotEmpty() && !exporting && !loading, modifier = Modifier.weight(1f)) {
                Text(if (exporting) "生成中…" else "生成海报")
            }
            AppButton(onClick = { onExport(ListeningWallKind.WALLPAPER, layout) },
                enabled = covers.isNotEmpty() && !exporting && !loading, modifier = Modifier.weight(1f)) {
                Text(if (exporting) "生成中…" else "生成壁纸")
            }
        }
        if (covers.isEmpty()) Text(if (loading) "正在查找可用专辑封面…" else "暂未找到可用专辑封面，听歌记录积累后即可生成唱片墙。",
            style = IosTypography.footnote, color = LocalGlassColors.current.secondaryContent)
    }
}

/** Android 13+ scoped gallery export; no storage permissions or untrusted FileProvider. */
internal object ListeningWallExporter {
    private const val OUTPUT_WIDTH = 1125
    private const val POSTER_HEIGHT = 2106
    private const val WALLPAPER_HEIGHT = 2436

    suspend fun save(context: Context, covers: List<Bitmap>, kind: ListeningWallKind,
                     totalSongs: Int, layout: ListeningWallLayout = ListeningWallLayout.MOSAIC): Uri = withContext(Dispatchers.IO) {
        require(covers.isNotEmpty()) { "暂无可生成的唱片封面" }
        val height = if (kind == ListeningWallKind.POSTER) POSTER_HEIGHT else WALLPAPER_HEIGHT
        coroutineContext.ensureActive()
        val bitmap = Bitmap.createBitmap(OUTPUT_WIDTH, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            drawWall(canvas, covers, height, kind, totalSongs, layout)
            canvas.setBitmap(null)
            coroutineContext.ensureActive()
            val now = System.currentTimeMillis()
            val name = "NLmusic-${if (kind == ListeningWallKind.POSTER) "唱片海报" else "手机壁纸"}-$now.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/奶龙音乐")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) {
                "无法创建相册图片，请检查存储空间"
            }
            try {
                val ok = resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    ?: false
                check(ok) { "无法写入图片" }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                uri
            } catch (failure: Exception) {
                resolver.delete(uri, null, null)
                throw failure
            }
        } finally { bitmap.recycle() }
    }

    private fun drawWall(canvas: Canvas, covers: List<Bitmap>,
                         height: Int, kind: ListeningWallKind, totalSongs: Int, layout: ListeningWallLayout) {
        // Grid and paper typography follow CurrentMusicX's 1125x2106/2436 structure,
        // while the softened ink/ivory colors follow this project's Glasmio look.
        val ink = android.graphics.Color.rgb(30, 58, 66)
        val paper = android.graphics.Color.rgb(246, 242, 231)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawColor(paper)
        paint.color = android.graphics.Color.rgb(228, 234, 228)
        canvas.drawRoundRect(RectF(35f, 35f, 1090f, height - 35f.toFloat()), 45f, 45f, paint)
        val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textSize = 77f
        }
        canvas.drawText("NLmusic · 唱片墙", 82f, 190f, heading)
        heading.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        heading.textSize = 36f
        canvas.drawText("每一首，都留下聆听的痕迹", 82f, 260f, heading)
        val info = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textSize = 32f
        }
        canvas.drawText("${totalSongs} 首珍藏 · ${if (kind == ListeningWallKind.POSTER) "聆听海报" else "手机壁纸"}",
            82f, if (kind == ListeningWallKind.POSTER) 455f else 540f, info)
        val startY = if (kind == ListeningWallKind.POSTER) 565f else 600f
        val count = minOf(covers.size, if (kind == ListeningWallKind.POSTER) 12 else 15)
        val tiles = WallTiles.build(count, layout)
        val gridHeight = WallTiles.height(tiles)
        val scale = minOf(1035f / WallTiles.WIDTH, (height - startY - 125f) / gridHeight)
        val startX = (1125f - WallTiles.WIDTH * scale) / 2f
        tiles.forEachIndexed { index, tile ->
            val gap = 6f
            val square = RectF(startX + tile.x * scale + gap, startY + tile.y * scale + gap,
                startX + (tile.x + tile.side) * scale - gap,
                startY + (tile.y + tile.side) * scale - gap)
            val source = covers[index]
            val side = minOf(source.width, source.height)
            val src = Rect((source.width - side) / 2, (source.height - side) / 2,
                (source.width + side) / 2, (source.height + side) / 2)
            canvas.save()
            val clip = android.graphics.Path().apply {
                addRoundRect(square, 14f, 14f, android.graphics.Path.Direction.CW)
            }
            canvas.clipPath(clip)
            paint.color = android.graphics.Color.WHITE
            canvas.drawBitmap(source, src, square, paint)
            canvas.restore()
        }
        val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textSize = 27f
        }
        canvas.drawText("NAILONG MUSIC  ·  PERSONAL LISTENING WALL", 62f,
            height - 68f, footer)
    }
}
