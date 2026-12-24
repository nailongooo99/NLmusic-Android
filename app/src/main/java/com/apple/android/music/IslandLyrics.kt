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
import androidx.compose.runtime.Composable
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
internal fun IslandLyricSettings(user: UserData) {
    val context = LocalContext.current
    val push = user.settings.lyricPush
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) user.updateSettings(user.settings.copy(lyricPush = user.settings.lyricPush.copy(xiaomiIsland = true)))
    }
    AppSwitchPreference(searchTitle = "小米超级岛歌词", title = { Text("小米超级岛歌词") },
        description = if (IslandDevice.xiaomi) "通过 HyperOS 焦点通知同步当前歌词；请允许通知及系统中的超级岛显示。"
            else "需要支持超级岛的 Xiaomi / Redmi / POCO 固件；本机不支持时不会发布通知。",
        checked = push.xiaomiIsland, onCheckedChange = { enabled ->
            if (enabled && IslandDevice.xiaomi && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else user.updateSettings(user.settings.copy(lyricPush = user.settings.lyricPush.copy(xiaomiIsland = enabled)))
        })
    if (push.xiaomiIsland && IslandDevice.xiaomi) AppListRow("超级岛通知权限", subtitle = "打开系统通知设置；是否显示由系统控制",
        onClick = {
            runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        })
    AppSwitchPreference(searchTitle = "ColorOS锁屏岛歌词", title = { Text("ColorOS锁屏岛歌词") },
        description = if (IslandDevice.colorOs) "由系统媒体会话接收行歌词、逐字时间轴及播放进度；需系统支持第三方锁屏岛。"
            else "兼容支持 lyricInfo 的锁屏服务；其他设备继续使用标准媒体控制。",
        checked = push.colorOsLockscreen || (push.protocol == LyricPushProtocol.LYRIC_INFO && push.colorOs), onCheckedChange = {
            user.updateSettings(user.settings.copy(lyricPush = user.settings.lyricPush.copy(colorOsLockscreen = it, colorOs = it)))
        })
}

/** An optional, independent notification. No root, Shizuku, package spoofing or
 * system configuration mutation; unsupported firmware simply ignores focus extras. */
internal class XiaomiIslandPublisher(private val context: Context) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var lastKey = ""
    private var lastSent = 0L
    private var published = false
    private var retryAfter = 0L
    private var coverSource: Bitmap? = null
    private var coverIcon: Icon? = null
    private val channelId = "nlmusic_xiaomi_island_lyrics"
    private val id = 1204

    @SuppressLint("MissingPermission")
    fun update(prefs: LyricPushPreferences, track: MusicTrack?, doc: PushDocument?,
               state: PlaybackState, artwork: Bitmap?) {
        if (!prefs.xiaomiIsland || !IslandDevice.xiaomi || track == null ||
            state.state != PlaybackState.STATE_PLAYING || doc == null ||
            doc.trackKey != track.libraryKey || !manager.areNotificationsEnabled() ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            clear()
            return
        }
        val position = state.position.coerceAtLeast(0)
        val line = doc.lines.lastOrNull { it.begin <= position && it.end > position } ?: run { clear(); return }
        val text = (if (prefs.preferTranslation) line.translation ?: line.text else line.text)
            ?.replace('\n', ' ')?.replace('\r', ' ')?.take(160)?.takeIf { it.isNotBlank() }
        if (text == null) { clear(); return }
        val progress = if (doc.duration > 0L) (position.toDouble() / doc.duration * 100).toInt().coerceIn(0, 100) else 0
        val key = "${doc.id}:${line.begin}:$text:${progress / 5}:${System.identityHashCode(artwork)}"
        val now = SystemClock.elapsedRealtime()
        if (now < retryAfter || key == lastKey || (lastKey.startsWith("${doc.id}:") && now - lastSent < 800L)) return
        try {
            if (coverSource !== artwork) {
                coverSource = artwork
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
            val focus = FocusNotification.buildV3 {
                business = "lyric_display"
                isShowNotification = true
                enableFloat = false
                updatable = true
                islandFirstFloat = false
                aodTitle = text.take(20)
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
                progressInfo { this.progress = progress }
                island {
                    islandProperty = 1
                    bigIslandArea {
                        imageTextInfoLeft {
                            type = 1
                            picInfo { type = 1; pic = coverKey }
                            textInfo { title = track.title.take(12).ifBlank { "NLmusic" }; narrowFont = false }
                        }
                        textInfo = TextInfo().apply { title = text; narrowFont = false }
                    }
                    smallIslandArea {
                        combinePicInfo {
                            picInfo { type = 1; pic = coverKey }
                            progressInfo { this.progress = progress; colorReach = "#3482FF"; colorUnReach = "#333333" }
                        }
                    }
                }
            }
            val notification = Notification.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_music_notification)
                .setContentTitle(text).setContentText("${track.title} · ${track.artist}")
                .setContentIntent(openMainActivity(context)).setOnlyAlertOnce(true)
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

    fun clear() {
        if (published) runCatching { manager.cancel(id) }
        lastKey = ""; lastSent = 0; published = false; coverSource = null; coverIcon = null
    }
}
