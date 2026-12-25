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
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import android.util.AtomicFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors

private const val DONATION_QR = "https://www.nailong.link/nlmusic/zsm.png"
private const val DONATION_TEXT = "❤️NLmusic会继续保持简洁、免费。您的捐赠会用于测试设备、应用维护和后续功能适配。捐赠完全自愿，不会影响任何功能使用。感谢您对NLmusic的支持！"

@Composable
internal fun SupportNLMusicCard() {
    val context = LocalContext.current.applicationContext
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState(DonationQrResult(true, null, false), context, retry) {
        // Keep the last valid, app-private image on disk across launches and offline use.
        val cached = runInterruptible(Dispatchers.IO) { DonationQrCache.load(context) }
        value = DonationQrResult(true, cached ?: value.bitmap, true)
        var lastRefresh = 0L
        var previousNetwork: DonationNetwork? = null
        var failures = 0
        while (isActive) {
            val network = DonationQrCache.network(context)
            val now = android.os.SystemClock.elapsedRealtime()
            val waitMs = if (failures == 0) 60_000L else (2_000L shl failures.coerceAtMost(4))
            if (network != null && (network != previousNetwork || lastRefresh == 0L || now - lastRefresh >= waitMs)) {
                value = value.copy(loading = true)
                val latest = try {
                    runInterruptible(Dispatchers.IO) { DonationQrCache.refresh(context) }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
                lastRefresh = android.os.SystemClock.elapsedRealtime()
                if (latest != null) { failures = 0; value = DonationQrResult(false, latest, false) }
                else { failures++; value = value.copy(loading = false, cached = true) }
            } else if (network == null) value = value.copy(loading = false, cached = true)
            previousNetwork = network
            delay(1_000)
        }
    }
    AppGroupedList {
        AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_02ccd4a93f7b), leading = { AppIcon("heart", null) }, showTopSeparator = false, showDisclosure = false)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            val narrow = maxWidth < 330.dp || LocalDensity.current.fontScale > 1.25f
            val qr: @Composable () -> Unit = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val image = result.bitmap
                    if (image != null) {
                        Image(image.asImageBitmap(), "NLmusic 官方微信赞赏收款码",
                            Modifier.size(136.dp).background(Color.White, RoundedCornerShape(4.dp)).padding(6.dp),
                            contentScale = ContentScale.Fit)
                        Text(if (result.loading) "微信收款码 · 正在刷新" else if (result.cached) "微信收款码 · 缓存" else "微信收款码", style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent,
                            textAlign = TextAlign.Center)
                    } else {
                        AppButton(onClick = { retry++ }, enabled = !result.loading, modifier = Modifier.widthIn(max = 140.dp)) { Text(if (result.loading) "加载中…" else "重试加载收款码") }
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

/** Never replace the known-good payment image with a failed/oversized HTTP response.
 * Restrict requests to the exact first-party HTTPS URL, without following redirects.
 */
private data class DonationQrResult(val loading: Boolean, val bitmap: Bitmap?, val cached: Boolean)
internal data class DonationNetwork(val network: Network, val validated: Boolean)
internal object DonationQrCache {
    private const val MAX_BYTES = 2_000_000
    private fun file(context: Context) = AtomicFile(File(context.filesDir, "nlmusic_donation_qr.png"))
    fun network(context: Context): DonationNetwork? = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return@runCatching null
        val caps = manager.getNetworkCapabilities(network) ?: return@runCatching null
        // Some regional OEM builds cannot reach Android's validation probe despite
        // having working HTTPS. Always try an internet-capable route; validation
        // changes also immediately wake the refresh loop.
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) null
        else DonationNetwork(network, caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
    }.getOrNull()
    private fun decode(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = if (maxOf(bounds.outWidth, bounds.outHeight) > 2048) 2 else 1
        })
    }
    @Synchronized fun load(context: Context): Bitmap? = runCatching {
        val cache = file(context)
        if (cache.baseFile.length() > MAX_BYTES) null
        else decode(cache.openRead().use { InteractionNetworkGate.readLimited(it, MAX_BYTES, deferForInteraction = false) })
    }.getOrNull()
    @Synchronized fun refresh(context: Context): Bitmap? {
        val connection = SafeNet.openConnection(DONATION_QR).apply {
            connectTimeout = 8_000
            readTimeout = 12_000
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
        }
        val bytes = try {
            if (connection.responseCode != 200) return null
            connection.inputStream.use { InteractionNetworkGate.readLimited(it, MAX_BYTES, deferForInteraction = false) }
        } finally { connection.disconnect() }
        return storeValidated(file(context), bytes)
    }
    // Kept injectable so instrumentation can test a scratch file, never a real payment code.
    @Synchronized internal fun storeValidated(cache: AtomicFile, bytes: ByteArray): Bitmap? {
        val bitmap = decode(bytes) ?: return null
        val output = cache.startWrite()
        try { output.write(bytes); cache.finishWrite(output) }
        catch (error: Exception) { cache.failWrite(output); throw error }
        return bitmap
    }
}
