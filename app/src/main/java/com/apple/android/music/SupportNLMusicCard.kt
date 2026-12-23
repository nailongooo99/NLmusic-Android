package com.apple.android.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors

private const val DONATION_QR = "https://www.nailong.link/nlmusic/zsm.png"
private const val DONATION_TEXT = "❤️NLmusic会继续保持简洁、免费。您的捐赠会用于测试设备、应用维护和后续功能适配。捐赠完全自愿，不会影响任何功能使用。感谢您对NLmusic的支持！"

@Composable
internal fun SupportNLMusicCard() {
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Pair<Boolean, android.graphics.Bitmap?>>(true to null, retry) {
        value = true to null
        val image = try {
            kotlinx.coroutines.runInterruptible(kotlinx.coroutines.Dispatchers.IO) {
                val bytes = SafeNet.read(DONATION_QR, 2_000_000)
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) null
                else android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                    android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = if (maxOf(bounds.outWidth, bounds.outHeight) > 2048) 2 else 1
                    })
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { null }
        value = false to image
    }
    AppGroupedList {
        AppListRow("支持我们", leading = { AppIcon("heart", null) }, showTopSeparator = false, showDisclosure = false)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            val narrow = maxWidth < 330.dp || LocalDensity.current.fontScale > 1.25f
            val qr: @Composable () -> Unit = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val image = result.second
                    if (image != null) {
                        Image(image.asImageBitmap(), "NLmusic 官方微信赞赏收款码",
                            Modifier.size(136.dp).background(Color.White, RoundedCornerShape(4.dp)).padding(6.dp),
                            contentScale = ContentScale.Fit)
                        Text("微信收款码", style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent,
                            textAlign = TextAlign.Center)
                    } else {
                        AppButton(onClick = { retry++ }, enabled = !result.first, modifier = Modifier.widthIn(max = 140.dp)) { Text(if (result.first) "加载中…" else "重试加载收款码") }
                    }
                }
            }
            if (narrow) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                qr()
                Text(DONATION_TEXT, style = AppTypography.subheadline, color = LocalGlassColors.current.content)
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                qr()
                Text(DONATION_TEXT, Modifier.weight(1f), style = AppTypography.subheadline, color = LocalGlassColors.current.content)
            }
        }
    }
}
