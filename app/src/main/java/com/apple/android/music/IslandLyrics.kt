package com.apple.android.music

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.math.roundToInt
import android.os.Bundle
import androidx.compose.ui.platform.LocalContext
import com.xzakota.hyper.notification.focus.FocusNotification
import com.xzakota.hyper.notification.island.model.TextInfo
import java.util.Locale

internal fun openMainActivity(context: Context): PendingIntent = PendingIntent.getActivity(
    context, 1203, Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
)

internal object IslandDevice {
    private val vendor get() = (Build.MANUFACTURER + " " + Build.BRAND).lowercase(Locale.ROOT)
    val xiaomi get() = listOf("xiaomi", "redmi", "poco").any { vendor.contains(it) }
    val colorOs get() = listOf("oppo", "oneplus", "realme").any { vendor.contains(it) }
}

@Composable
internal fun IslandLyricSettings(user: UserData, xiaomi: Boolean) {
    val context = LocalContext.current
    val push = user.settings.lyricPush
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    fun allowed() = manager.areNotificationsEnabled() && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var channelAllowed by remember { mutableStateOf(manager.getNotificationChannel("nlmusic_xiaomi_island_lyrics")?.importance != NotificationManager.IMPORTANCE_NONE) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = allowed()
                channelAllowed = manager.getNotificationChannel("nlmusic_xiaomi_island_lyrics")?.importance != NotificationManager.IMPORTANCE_NONE
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = allowed() }
    fun update(prefs: LyricPushPreferences) = user.updateSettings(user.settings.copy(lyricPush = prefs))
    fun config(value: IslandTextSettings) = update(user.settings.lyricPush.copy(islandSettings = value))
    val c = push.islandSettings
    if (xiaomi) {
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_300bef0d2f59)) },
            description = "默认开启；只在支持 HyperOS 焦点通知的设备发布。",
            checked = push.xiaomiIsland, onCheckedChange = { enabled ->
                update(user.settings.lyricPush.copy(xiaomiIsland = enabled))
                if (enabled && IslandDevice.xiaomi && !granted) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            })
        AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_2702af3a68f5), subtitle = if (IslandDevice.xiaomi) "小米 / Redmi / POCO · 是否显示由系统固件决定" else "当前设备非小米系，不发布超级岛通知", showDisclosure = false)
        AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_6dfd9883ec6d), subtitle = when { !granted -> "未授权"; !channelAllowed -> "歌词通知渠道已关闭"; else -> "已授权 · 超级岛需系统另外允许" },
            onClick = {
                if (!granted) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
            })
        AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_a48a27b4feff), subtitle = "从系统配置通知显示、锁屏显示以及超级岛权限", onClick = {
            runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        })
        Text(androidx.compose.ui.res.stringResource(R.string.localized_40457dfc0d5d), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = AppTypography.headline)
        AppWrappingChoices(listOf(0 to "原文", 1 to "翻译优先", 2 to "罗马音优先"), c.textMode, { config(c.copy(textMode = it)) }, modifier = Modifier.padding(horizontal = 16.dp))
        Text(androidx.compose.ui.res.stringResource(R.string.localized_8250f9af451f), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = AppTypography.headline)
        AppWrappingChoices(listOf(false to "歌名 + 歌词", true to "双区域完整歌词"), c.full, { config(c.copy(full = it)) }, modifier = Modifier.padding(horizontal = 16.dp))
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_6f193b0b651a)) }, checked = c.leftCover, onCheckedChange = { config(c.copy(leftCover = it)) })
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_fe82361f6afd)) }, checked = c.scrolling, onCheckedChange = { config(c.copy(scrolling = it)) })
        IslandLengthRow("右侧文字长度", c.rightChars, 6..14) { config(c.copy(rightChars = it)) }
        IslandLengthRow("左侧文字长度（有封面）", c.leftCoverChars, 4..10) { config(c.copy(leftCoverChars = it)) }
        IslandLengthRow("左侧文字长度（无封面）", c.leftChars, 6..14) { config(c.copy(leftChars = it)) }
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_c18537ee9b86)) }, checked = c.textColor, onCheckedChange = { config(c.copy(textColor = it)) })
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_659b37bb99b3)) }, checked = c.progressColor, onCheckedChange = { config(c.copy(progressColor = it)) })
        if (c.textColor || c.progressColor) {
            Text(androidx.compose.ui.res.stringResource(R.string.localized_afa47d443488), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = AppTypography.headline)
            AppWrappingChoices(listOf(true to "封面取色", false to "自定义"), c.albumColor, { config(c.copy(albumColor = it)) }, modifier = Modifier.padding(horizontal = 16.dp))
            if (!c.albumColor) {
                var draft by remember(c.customColor) { mutableStateOf(String.format(Locale.ROOT, "#%06X", c.customColor and 0xFFFFFF)) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(draft, { draft = it.take(7) }, modifier = Modifier.weight(1f), placeholder = "#3482FF")
                    AppButton(enabled = Regex("#[0-9a-fA-F]{6}").matches(draft),
                        onClick = { config(c.copy(customColor = (draft.drop(1).toInt(16) or 0xFF000000.toInt()))) }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_63c73c4730f4)) }
                }
                AppWrappingChoices(listOf(0xFF3482FF.toInt() to "蓝色", 0xFF07C556.toInt() to "绿色", 0xFFEA394B.toInt() to "红色", 0xFFF9B04F.toInt() to "橙色", 0xFFB29CF5.toInt() to "紫色"), c.customColor, { config(c.copy(customColor = it)) }, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_7e3d7eceec1c)) }, checked = c.mediaControls, onCheckedChange = { config(c.copy(mediaControls = it)) })
        if (c.mediaControls) AppWrappingChoices(listOf(false to "两键", true to "三键"), c.threeButtons, { config(c.copy(threeButtons = it)) }, modifier = Modifier.padding(horizontal = 16.dp))
        AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_a48a041c8d78), detail = if (c.tapPlayPause) "播放 / 暂停" else "打开 NLmusic", showDisclosure = false)
        AppWrappingChoices(listOf(false to "打开软件", true to "播放 / 暂停"), c.tapPlayPause,
            { config(c.copy(tapPlayPause = it)) }, modifier = Modifier.padding(horizontal = 16.dp))
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_8c1bbe9ed716)) }, checked = c.share, onCheckedChange = { config(c.copy(share = it)) })
        if (c.share) AppWrappingChoices(listOf(0 to "歌词与歌名", 1 to "单行分享", 2 to "歌手与歌名"), c.shareFormat, { config(c.copy(shareFormat = it)) }, modifier = Modifier.padding(horizontal = 16.dp))
        Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_d0a75c5177ec), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = AppTypography.headline)
        AppWrappingChoices(listOf(0 to "立即", 1000 to "1 秒", 3000 to "3 秒", 5000 to "5 秒"), c.dismissMs, { config(c.copy(dismissMs = it)) }, modifier = Modifier.padding(horizontal = 16.dp))
        InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_292d50faf10c))
    } else {
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_3ae95983c9b7)) },
            description = "通过 MediaSession 发送逐行、逐字、翻译及播放进度。",
            checked = push.colorOsLockscreen || (push.protocol == LyricPushProtocol.LYRIC_INFO && push.colorOs),
            onCheckedChange = { update(user.settings.lyricPush.copy(colorOsLockscreen = it, colorOs = it)) })
        AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_2702af3a68f5), subtitle = if (IslandDevice.colorOs) "OPPO / OnePlus / realme · 系统需支持第三方锁屏歌词" else "当前品牌不属于 ColorOS，保留标准媒体会话", showDisclosure = false)
        AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_6dfd9883ec6d), subtitle = if (granted) "已授权" else "未授权 · 点击申请", onClick = {
            if (!granted) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        })
        AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_0407dbdaf0dd), subtitle = "检查锁屏通知、媒体控制和锁屏岛权限", onClick = {
            runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
        })
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_d9abc390f696)) }, checked = push.translation, onCheckedChange = { update(user.settings.lyricPush.copy(translation = it)) })
        AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_b6691a1083d0)) }, checked = push.romanization, onCheckedChange = { update(user.settings.lyricPush.copy(romanization = it)) })
        InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_78e766f3c516))
    }
    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_0a4531376140), onClick = {
        if (xiaomi) update(user.settings.lyricPush.copy(xiaomiIsland = true, islandSettings = IslandTextSettings()))
        else update(user.settings.lyricPush.copy(colorOsLockscreen = false, colorOs = false))
    })
}

@Composable
private fun IslandLengthRow(title: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = AppTypography.body); Text("${draft.roundToInt()} 字", style = AppTypography.caption1)
        }
        AppSlider(value = draft, valueRange = range.first.toFloat()..range.last.toFloat(),
            onValueChange = { draft = it }, onValueChangeFinished = { onChange(draft.roundToInt()) },
            onValueChangeCancelled = { draft = value.toFloat() })
    }
}

/** An optional, independent notification. No root, Shizuku, package spoofing or
 * system configuration mutation; unsupported firmware simply ignores focus extras. */
internal class XiaomiIslandPublisher(private val context: Context) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var lastKey = ""
    private var lastSent = 0L
    private var published = false
    private var retryAfter = 0L
    private var pausedAt = 0L
    private var cachedColor = 0xFF3482FF.toInt()
    private var coverSource: Bitmap? = null
    private var coverIcon: Icon? = null
    private val channelId = "nlmusic_xiaomi_island_lyrics"
    private val id = 1204

    @SuppressLint("MissingPermission")
    fun update(prefs: LyricPushPreferences, track: MusicTrack?, doc: PushDocument?,
               state: PlaybackState, artwork: Bitmap?) {
        if (!prefs.xiaomiIsland || !IslandDevice.xiaomi || track == null ||
            doc == null ||
            doc.trackKey != track.libraryKey || !manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            clear()
            return
        }
        val config = prefs.islandSettings
        val now = SystemClock.elapsedRealtime()
        if (state.state != PlaybackState.STATE_PLAYING) {
            if (pausedAt == 0L) pausedAt = now
            if (lastKey.startsWith("${doc.id}:") && published && now - pausedAt < config.dismissMs) return
            clear(); return
        }
        pausedAt = 0L
        val position = state.position.coerceAtLeast(0)
        val line = doc.lines.lastOrNull { it.begin <= position && it.end > position } ?: run { clear(); return }
        val text = (when (config.textMode) { 1 -> line.islandTranslation ?: line.islandOriginal; 2 -> line.islandRoma ?: line.islandOriginal; else -> line.islandOriginal })
            .replace('\n', ' ').replace('\r', ' ').let { IslandTextPolicy.take(it, 64) }.takeIf { it.isNotBlank() }
        if (text == null) { clear(); return }
        val progress = if (doc.duration > 0L) (position.toDouble() / doc.duration * 100).toInt().coerceIn(0, 100) else 0
        val coverVisible = (!config.full || config.leftCover) && artwork != null
        val leftLimit = if (coverVisible) config.leftCoverChars else config.leftChars
        val totalLimit = if (config.full) leftLimit + config.rightChars else config.rightChars
        val window = IslandTextPolicy.window(text, totalLimit, if (config.scrolling) ((position - line.begin) / 1200).toInt() else 0)
        val leftText = if (config.full) IslandTextPolicy.take(window, leftLimit) else IslandTextPolicy.take(track.title + " · " + track.artist, leftLimit)
        val rightText = if (config.full) IslandTextPolicy.take(window.drop(leftText.length).trimStart(), config.rightChars) else IslandTextPolicy.take(window, config.rightChars)
        val key = "${doc.id}:${line.begin}:$leftText:$rightText:${progress / 5}:${System.identityHashCode(artwork)}:$config"
        if (now < retryAfter || key == lastKey || (lastKey.startsWith("${doc.id}:") && now - lastSent < 800L)) return
        try {
            if (coverSource !== artwork) {
                coverSource = artwork
                cachedColor = runCatching { artwork?.takeUnless { it.isRecycled }?.let { it.getPixel(it.width / 2, it.height / 2) or 0xFF000000.toInt() } }.getOrNull() ?: 0xFF3482FF.toInt()
                coverIcon = artwork?.takeUnless { it.isRecycled }?.let {
                    Icon.createWithBitmap(Bitmap.createScaledBitmap(it, 96, 96, true))
                }
            }
            manager.createNotificationChannel(NotificationChannel(channelId, "小米超级岛歌词",
                NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null); enableVibration(false); setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
            val appIcon = Icon.createWithResource(context, R.drawable.ic_music_notification)
            val accent = if (config.albumColor) cachedColor else config.customColor
            val hexColor = String.format(Locale.ROOT, "#FF%06X", accent and 0xFFFFFF)
            val progressHex = if (config.progressColor) hexColor else "#757575"
            val actionBundle = Bundle()
            val focus = FocusNotification.buildV3 {
                business = "lyric_display"
                isShowNotification = true
                enableFloat = false
                updatable = true
                islandFirstFloat = false
                aodTitle = IslandTextPolicy.take(text, 10)
                val appKey = createPicture("miui.focus.pic_app", appIcon)
                val coverKey = coverIcon?.let { createPicture("miui.focus.pic_island", it) } ?: appKey
                ticker = text
                tickerPic = appKey
                chatInfo {
                    picProfile = coverKey
                    title = text
                    content = "${track.title} · ${track.artist}".take(120)
                    appIconPkg = context.packageName
                }
                if (config.mediaControls) {
                    actions {
                        if (config.threeButtons) addActionInfo {
                            type = 0
                            action = islandAction(actionBundle, "prev", 3610, "com.apple.android.music.PREV", android.R.drawable.ic_media_previous, "上一曲")
                            actionIcon = createPicture("miui.focus.pic_btn_prev", Icon.createWithResource(context, android.R.drawable.ic_media_previous))
                            clickWithCollapse = false
                        }
                        addActionInfo {
                            type = 0
                            action = islandAction(actionBundle, "toggle", 3611, "com.apple.android.music.TOGGLE", android.R.drawable.ic_media_pause, "播放/暂停")
                            actionIcon = createPicture("miui.focus.pic_btn_play_pause", Icon.createWithResource(context, android.R.drawable.ic_media_pause))
                            clickWithCollapse = false
                        }
                        addActionInfo {
                            type = 0
                            action = islandAction(actionBundle, "next", 3612, "com.apple.android.music.NEXT", android.R.drawable.ic_media_next, "下一曲")
                            actionIcon = createPicture("miui.focus.pic_btn_next", Icon.createWithResource(context, android.R.drawable.ic_media_next))
                            clickWithCollapse = false
                        }
                    }
                } else progressInfo { this.progress = progress; colorProgress = progressHex; colorProgressEnd = progressHex }
                island {
                    islandProperty = 1
                    if (config.textColor) highlightColor = hexColor
                    bigIslandArea {
                        imageTextInfoLeft {
                            type = 1
                            if (coverVisible) picInfo { type = 1; pic = coverKey }
                            textInfo { title = leftText.ifBlank { "♪" }; narrowFont = false; showHighlightColor = config.textColor }
                        }
                        textInfo = TextInfo().apply { title = rightText.ifBlank { "♪" }; narrowFont = false; showHighlightColor = config.textColor }
                    }
                    if (config.share) shareData {
                        pic = coverKey; title = track.title; content = text
                        shareContent = when (config.shareFormat) {
                            1 -> "$text · ${track.title}"
                            2 -> "${track.artist} · ${track.title}"
                            else -> "$text\n${track.title} · ${track.artist}"
                        }
                    }
                    smallIslandArea {
                        combinePicInfo {
                            picInfo { type = 1; pic = coverKey }
                            progressInfo { this.progress = progress; colorReach = progressHex; colorUnReach = "#333333" }
                        }
                    }
                }
            }
            if (!actionBundle.isEmpty) focus.putBundle("miui.focus.actions", actionBundle)
            val notification = Notification.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_music_notification)
                .setContentTitle(text).setContentText("${track.title} · ${track.artist}")
                .setContentIntent(if (config.tapPlayPause) PendingIntent.getService(context, 3613,
                    Intent(context, MediaPlaybackService::class.java).setAction("com.apple.android.music.TOGGLE"),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) else openMainActivity(context)).setOnlyAlertOnce(true)
                .setOngoing(true).setLocalOnly(true).setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_TRANSPORT)
                .addExtras(focus).build()
            manager.notify(id, notification)
            lastKey = key
            lastSent = now
            published = true
        } catch (failure: RuntimeException) {
            retryAfter = now + 30_000L
            RuntimeLog.error("lyric.island", "focus notification unavailable", failure)
            clear()
        } catch (failure: LinkageError) {
            retryAfter = now + 30_000L
            RuntimeLog.error("lyric.island", "focus API unavailable", failure)
            clear()
        }
    }

    private fun islandAction(bundle: Bundle, name: String, request: Int, action: String, icon: Int, title: String): String {
        val key = "miui.focus.action_$name"
        val pending = PendingIntent.getService(context, request, Intent(context, MediaPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        bundle.putParcelable(key, Notification.Action.Builder(Icon.createWithResource(context, icon), title, pending).build())
        return key
    }

    fun clear() {
        if (published) runCatching { manager.cancel(id) }
        lastKey = ""; lastSent = 0; published = false; coverSource = null; coverIcon = null
    }
}
