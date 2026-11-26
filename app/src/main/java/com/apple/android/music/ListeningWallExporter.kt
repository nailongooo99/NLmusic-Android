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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** CurrentMusicX ListeningWallTemplates / ListeningWallRenderer's 1125px grid layout. */
internal enum class ListeningWallKind { POSTER, WALLPAPER }

@Composable
internal fun ListeningRecordWall(tracks: List<MusicTrack>, songCount: Int,
                                 exporting: Boolean, onExport: (ListeningWallKind) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(3) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        repeat(3) { column ->
                            val track = tracks.getOrNull((row * 3 + column) % tracks.size.coerceAtLeast(1))
                            if (track != null) Artwork(track.cover, track.platform, track.title,
                                modifier = Modifier.weight(1f).aspectRatio(1f), track = track)
                            else Box(Modifier.weight(1f).aspectRatio(1f)
                                .background(LocalGlassColors.current.separator.copy(alpha = .30f)))
                        }
                    }
                }
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                Color(0xCC142831), Color.Transparent, Color(0xDF142831),
            ))))
            Column(Modifier.matchParentSize().padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween) {
                Text("我的唱片墙", color = Color.White, fontWeight = FontWeight.SemiBold,
                    fontSize = 23.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.Bottom) {
                    Text("${songCount} 首 · 聆听珍藏", color = Color.White, fontSize = 15.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppButton(onClick = { onExport(ListeningWallKind.POSTER) },
                enabled = tracks.isNotEmpty() && !exporting, modifier = Modifier.weight(1f)) {
                Text(if (exporting) "生成中…" else "生成海报")
            }
            AppButton(onClick = { onExport(ListeningWallKind.WALLPAPER) },
                enabled = tracks.isNotEmpty() && !exporting, modifier = Modifier.weight(1f)) {
                Text(if (exporting) "生成中…" else "生成壁纸")
            }
        }
        if (tracks.isEmpty()) Text("听歌记录积累后，就能用真实专辑封面生成唱片墙。",
            style = IosTypography.footnote, color = LocalGlassColors.current.secondaryContent)
    }
}

/** Android 13+ scoped gallery export; no storage permissions or untrusted FileProvider. */
internal object ListeningWallExporter {
    private const val OUTPUT_WIDTH = 1125
    private const val POSTER_HEIGHT = 2106
    private const val WALLPAPER_HEIGHT = 2436

    suspend fun save(context: Context, tracks: List<MusicTrack>, kind: ListeningWallKind,
                     totalSongs: Int): Uri = withContext(Dispatchers.IO) {
        require(tracks.isNotEmpty()) { "暂无可生成的唱片封面" }
        val height = if (kind == ListeningWallKind.POSTER) POSTER_HEIGHT else WALLPAPER_HEIGHT
        // Only one PNG is held at once, and bounded 360px covers use existing LRU/disk cache.
        val covers = tracks.take(20).mapNotNull { track ->
            coroutineContext.ensureActive()
            val url = track.cover.takeIf { it.startsWith("https://") }
                ?: runCatching { ArtworkCache.coverFor(track) }.getOrNull()
            url?.let { ArtworkCache.load(it) }
        }
        coroutineContext.ensureActive()
        val bitmap = Bitmap.createBitmap(OUTPUT_WIDTH, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            drawWall(canvas, covers, tracks, height, kind, totalSongs)
            canvas.setBitmap(null)
            coroutineContext.ensureActive()
            val now = System.currentTimeMillis()
            val name = "奶龙音乐-${if (kind == ListeningWallKind.POSTER) "唱片海报" else "手机壁纸"}-$now.png"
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

    private fun drawWall(canvas: Canvas, covers: List<Bitmap>, tracks: List<MusicTrack>,
                         height: Int, kind: ListeningWallKind, totalSongs: Int) {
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
        canvas.drawText("奶龙音乐 · 唱片墙", 82f, 190f, heading)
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
        val count = if (kind == ListeningWallKind.POSTER) 12 else 15
        val tile = 337f
        val gap = 12f
        repeat(count) { index ->
            val col = index % 3
            val row = index / 3
            val x = 45f + col * (tile + gap)
            val y = startY + row * (tile + gap)
            val square = RectF(x, y, x + tile, y + tile)
            paint.color = android.graphics.Color.rgb(205, 218, 211)
            canvas.drawRoundRect(square, 14f, 14f, paint)
            if (covers.isNotEmpty()) {
                val source = covers[index % covers.size]
                val side = minOf(source.width, source.height)
                val src = Rect((source.width - side) / 2, (source.height - side) / 2,
                    (source.width + side) / 2, (source.height + side) / 2)
                canvas.save()
                val clip = android.graphics.Path().apply { addRoundRect(square, 14f, 14f,
                    android.graphics.Path.Direction.CW) }
                canvas.clipPath(clip)
                paint.color = android.graphics.Color.WHITE
                canvas.drawBitmap(source, src, square, paint)
                canvas.restore()
            } else {
                val item = tracks[index % tracks.size]
                info.textSize = 27f
                canvas.drawText(item.title.take(12), x + 15f, y + tile / 2, info)
            }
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
