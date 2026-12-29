package com.apple.android.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt

/** Based on CurrentMusicX CustomBackgroundStore: local copy, bounded decode, atomic replace. */
private object PrimaryBackgroundStore {
    private val idPattern = Regex("[a-f0-9-]{36}")
    private fun file(context: Context, id: String): File? =
        id.takeIf(idPattern::matches)?.let { File(context.filesDir, "primary-background-$it.jpg") }

    suspend fun import(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            require(w > 0 && h > 0) { "图片尺寸无效" }
            val scale = minOf(1.0, 1600.0 / maxOf(w, h))
            decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val id = UUID.randomUUID().toString()
        val target = AtomicFile(checkNotNull(file(context, id)))
        try {
            val stream = target.startWrite()
            try {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)) throw IOException("无法保存图片")
                target.finishWrite(stream)
            } catch (e: Throwable) {
                target.failWrite(stream)
                throw e
            }
        } finally { bitmap.recycle() }
        id
    }

    suspend fun read(context: Context, id: String): Bitmap? = withContext(Dispatchers.IO) {
        file(context, id)?.takeIf(File::isFile)?.let { android.graphics.BitmapFactory.decodeFile(it.absolutePath) }
    }
    suspend fun remove(context: Context, id: String) = withContext(Dispatchers.IO) {
        file(context, id)?.delete()
        Unit
    }
}

@Composable
internal fun PrimaryPageBackground(settings: Preferences, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val id = settings.primaryBackgroundId
    val bitmap by produceState<Bitmap?>(null, context, id) {
        value = null
        if (id.isNotBlank()) {
            try { value = PrimaryBackgroundStore.read(context, id) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { value = null }
        }
    }
    val image = bitmap
    if (id.isNotBlank() && image != null) {
        Box(modifier.clip(RoundedCornerShape(0.dp))) {
            Image(image.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().blur((settings.primaryBackgroundBlur.coerceIn(0, 100) * .36f).dp))
            // A fixed semantic scrim keeps body text legible on both supported appearances.
            Box(Modifier.matchParentSize().background(LocalGlassColors.current.groupedBackground.copy(alpha = if (settings.transparentBackgroundControls) .55f else .40f)))
        }
    }
}

@Composable
internal fun PrimaryBackgroundPreference(user: UserData) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val settings = user.settings
    var blurDraft by remember(settings.primaryBackgroundId, settings.primaryBackgroundBlur) { mutableFloatStateOf(settings.primaryBackgroundBlur.toFloat()) }
    var previewBlur by remember(settings.primaryBackgroundId, settings.primaryBackgroundBlur) { mutableIntStateOf(settings.primaryBackgroundBlur) }
    LaunchedEffect(settings.primaryBackgroundId, settings.primaryBackgroundBlur) {
        snapshotFlow { blurDraft.roundToInt() }.collectLatest { level ->
            // Do not rebuild RenderEffect on every pointer sample; the label remains live.
            delay(90L)
            previewBlur = level
        }
    }
    var importing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            message = ""
            scope.launch {
                try {
                    val previous = user.settings.primaryBackgroundId
                    val id = PrimaryBackgroundStore.import(context, uri)
                    user.updateSettings(user.settings.copy(primaryBackgroundId = id))
                    PrimaryBackgroundStore.remove(context, previous)
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { message = "无法读取图片，请尝试其他图片" }
                finally { importing = false }
            }
        }
    }
    AppGroupedList {
        AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_c3c6107cf5f5), subtitle = "应用页面统一背景", showTopSeparator = false,
            leading = { AppIcon("photo", null) }, detail = if (settings.primaryBackgroundId.isBlank()) "默认" else "自定义",
            onClick = { if (!importing) picker.launch(arrayOf("image/*")) })
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(16.dp))
                .background(LocalGlassColors.current.groupedBackground)) {
                PrimaryPageBackground(settings.copy(primaryBackgroundBlur = previewBlur), Modifier.matchParentSize())
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(androidx.compose.ui.res.stringResource(R.string.localized_e8bd157d8b8e), style = AppTypography.headline)
                    Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(LocalGlassColors.current.container.copy(alpha = .85f)))
                    Box(Modifier.fillMaxWidth(.65f).height(24.dp).clip(RoundedCornerShape(10.dp))
                        .background(LocalGlassColors.current.container.copy(alpha = .85f)))
                }
            }
            AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_custom_bg_transparent)) },
                checked = settings.transparentBackgroundControls,
                onCheckedChange = { user.updateSettings(user.settings.copy(transparentBackgroundControls = it)) })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(androidx.compose.ui.res.stringResource(R.string.localized_1aafab281170), style = AppTypography.body)
                Text("${blurDraft.roundToInt()}%", style = AppTypography.subheadline)
            }
            // Normalized range avoids the COUI track's intrinsic measurement overflow.
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                AppSlider(value = blurDraft / 100f, modifier = Modifier.fillMaxWidth(), valueRange = 0f..1f,
                    onValueChange = { blurDraft = (it * 100f).coerceIn(0f, 100f) },
                    onValueChangeFinished = {
                        val committed = blurDraft.roundToInt()
                        previewBlur = committed
                        if (committed != user.settings.primaryBackgroundBlur)
                            user.updateSettings(user.settings.copy(primaryBackgroundBlur = committed))
                    }, onValueChangeCancelled = {
                        blurDraft = user.settings.primaryBackgroundBlur.toFloat()
                        previewBlur = user.settings.primaryBackgroundBlur
                    })
            }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !importing, onClick = {
                val old = user.settings.primaryBackgroundId
                user.updateSettings(user.settings.copy(primaryBackgroundId = "", primaryBackgroundBlur = 30))
                scope.launch { PrimaryBackgroundStore.remove(context, old) }
            }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_a8afbf3fdf71)) }
            if (importing) InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_image))
            if (message.isNotBlank()) InfoNote(message)
        }
    }
}
