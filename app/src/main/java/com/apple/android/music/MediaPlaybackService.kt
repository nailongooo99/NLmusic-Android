package com.apple.android.music

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.core.app.ServiceCompat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Android framework media session, with no OEM/private APIs or external player dependency.
 * Standard lock-screen/notification/QS controls follow MediaSession metadata and actions.
 * Manufacturer live activities are proprietary: they can consume standard media metadata,
 * but a branded 'dynamic island' cannot be guaranteed on every device.
 */
class MediaPlaybackService : Service() {
    private lateinit var player: AudioPlayer
    private lateinit var session: MediaSession
    private lateinit var notificationManager: NotificationManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handler = Handler(Looper.getMainLooper())
    private var currentCover: String = ""
    private var artworkJob: Job? = null
    private var lyricJob: Job? = null
    private var art: Bitmap? = null
    private var requestedLyricTrack = ""
    private var currentBluetoothLine = ""
    private var artRevision = 0
    private var metadataIdentity = ""
    private var notificationIdentity = ""
    private val progressTicker = object : Runnable {
        override fun run() {
            if (!::player.isInitialized) return
            player.refreshProgress()
            val track = player.track
            val next = if (MusicRuntime.user(applicationContext).settings.bluetoothFullLyrics && track != null)
                bluetoothLine(track) else ""
            if (next != currentBluetoothLine) {
                currentBluetoothLine = next
                publish()
            }
            // Single authoritative progress tick: keep the UI responsive while visible,
            // then reduce work when only the background media session is active.
            handler.postDelayed(this, if (MusicRuntime.isForeground) 350L else 1_200L)
        }
    }

    private fun bluetoothLine(track: MusicTrack): String {
        val settings = MusicRuntime.user(applicationContext).settings
        val lines = LyricRepository.cached(track, settings.lyricSource, settings.playerLyrics.publicMetadata) ?: return ""
        val offset = MusicRuntime.user(applicationContext).lyricOffset(track, player.queueOriginTrack)
        val index = LyricsParser.activeIndex(lines, player.position.toLong() - offset)
        val activeLine = lines.getOrNull(index) ?: return ""
        return buildList {
            add(activeLine.text)
            if (settings.lyricRomanization && activeLine.romanization.isNotBlank())
                add(activeLine.romanization)
            if (settings.lyricTranslation && activeLine.translation.isNotBlank())
                add(activeLine.translation)
        }.joinToString(" · ").take(240)
    }

    private fun requestBluetoothLyrics(track: MusicTrack?) {
        val settings = MusicRuntime.user(applicationContext).settings
        if (track == null || !settings.bluetoothFullLyrics) {
            lyricJob?.cancel()
            requestedLyricTrack = ""
            return
        }
        val trackKey = "${track.platform.key}:${track.id}:${settings.lyricSource}"
        if (trackKey == requestedLyricTrack) return
        requestedLyricTrack = trackKey
        lyricJob?.cancel()
        lyricJob = scope.launch {
            try { LyricRepository.get(applicationContext, track) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* Missing lyrics do not affect normal media metadata. */ }
            withContext(Dispatchers.Main) {
                if (requestedLyricTrack == trackKey && player.track?.sameSong(track) == true &&
                    active === this@MediaPlaybackService) publish()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        player = MusicRuntime.player(this)
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(NotificationChannel(
            CHANNEL, "音乐播放", NotificationManager.IMPORTANCE_LOW).apply {
            description = "锁屏与控制中心音乐播放控制"
            setShowBadge(false)
        })
        session = MediaSession(this, "NailongMusic").apply {
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { player.playCurrent() }
                override fun onPause() { player.pause() }
                override fun onSkipToNext() { player.skip(1) }
                override fun onSkipToPrevious() { player.skip(-1) }
                override fun onSeekTo(pos: Long) { player.seekTo(pos.toInt()) }
                override fun onStop() { player.pause(); stopSelf() }
            }, handler)
            setSessionActivity(PendingIntent.getActivity(this@MediaPlaybackService, 0,
                Intent(this@MediaPlaybackService, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            isActive = true
        }
        active = this
        handler.post(progressTicker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            player.pause()
            stopSelf()
            return START_NOT_STICKY
        }
        // Promote first so background transport commands do not request audio focus
        // before the media foreground service is established (Android 15–17).
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (failure: RuntimeException) {
            RuntimeLog.error("playback.service", "foreground promotion failed", failure)
            android.util.Log.e("NailongPlayback", "Media foreground promotion failed", failure)
            player.pause()
            player.showMessage("无法启动后台播放服务，请返回应用后重试")
            stopSelf(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_TOGGLE -> player.toggle()
            ACTION_NEXT -> player.skip(1)
            ACTION_PREVIOUS -> player.skip(-1)
        }
        publish()
        return START_NOT_STICKY
    }

    fun publish() {
        if (!::session.isInitialized) return
        val track = player.track
        val state = when {
            track == null -> PlaybackState.STATE_STOPPED
            player.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val controls = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(controls)
            .setState(state, player.position.toLong(), if (player.playing) 1f else 0f,
                SystemClock.elapsedRealtime())
            .build())

        val albumArtKey = track?.let { "${it.platform.key}:${it.id}:${it.cover}" }.orEmpty()
        val coverChanged = albumArtKey != currentCover
        if (coverChanged) {
            // Clear old cover before publishing the new track's metadata/notification.
            currentCover = albumArtKey
            artworkJob?.cancel()
            art = null
            artRevision++
        }
        val bluetoothEnabled = MusicRuntime.user(applicationContext).settings.bluetoothFullLyrics
        if (!bluetoothEnabled) currentBluetoothLine = ""
        requestBluetoothLyrics(track)
        val lyricText = if (bluetoothEnabled && track != null) bluetoothLine(track) else ""

        // MediaSession metadata/notification contents do not change with every seek
        // or progress sample. Avoid re-uploading album bitmaps through binder and
        // rebuilding the notification for every slider gesture.
        val metadataKey = listOf(albumArtKey, track?.title.orEmpty(), track?.artist.orEmpty(),
            player.duration.toString(), lyricText, bluetoothEnabled.toString(),
            artRevision.toString()).joinToString("\u0000")
        if (metadataIdentity != metadataKey) {
            metadataIdentity = metadataKey
            session.setMetadata(MediaMetadata.Builder().apply {
                putString(MediaMetadata.METADATA_KEY_TITLE,
                    lyricText.ifBlank { track?.title.orEmpty() })
                putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
                    lyricText.ifBlank { track?.title.orEmpty() })
                putString(MediaMetadata.METADATA_KEY_ALBUM, track?.title.orEmpty())
                putString(MediaMetadata.METADATA_KEY_ARTIST, track?.artist.orEmpty())
                putLong(MediaMetadata.METADATA_KEY_DURATION, player.duration.toLong())
                art?.let { cover ->
                    putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
                    putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, cover)
                }
            }.build())
        }
        val notificationKey = listOf(albumArtKey, track?.title.orEmpty(),
            track?.artist.orEmpty(), player.playing.toString(), artRevision.toString())
            .joinToString("\u0000")
        if (notificationIdentity != notificationKey) {
            notificationIdentity = notificationKey
            updateMediaNotification()
        }
        if (coverChanged && track != null) {
            // Use the same LX-based artwork fallback as visible song rows.
            // Download/decode on IO, never block the media-session callback.
            artworkJob = scope.launch {
                val decoded = if (track.playableUri.startsWith("content://")) {
                    LocalArtwork.load(applicationContext, track.playableUri)
                } else {
                    ArtworkCache.load(track.cover) ?: run {
                        val alternate = ArtworkCache.coverFor(track.copy(cover = ""))
                        if (alternate.isNotBlank() && alternate != track.cover) ArtworkCache.load(alternate) else null
                    }
                }
                withContext(Dispatchers.Main) {
                    if (currentCover == albumArtKey && active === this@MediaPlaybackService) {
                        art = decoded
                        artRevision++
                        publish()
                    }
                }
            }
        }
    }

    // MediaSession notifications are exempt from POST_NOTIFICATIONS on Android 13+.
    // Keep this suppression restricted to the MediaStyle notification with our session token.
    // https://developer.android.com/develop/ui/compose/notifications/notification-permission#exemptions
    @SuppressLint("NotificationPermission")
    private fun updateMediaNotification() {
        notificationManager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val current = player.track
        val content = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val style = Notification.MediaStyle().setMediaSession(session.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_music_notification)
            .setContentTitle(current?.title ?: "NLmusic")
            .setContentText(current?.artist ?: "准备播放")
            .setContentIntent(content)
            .setLargeIcon(art)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setOngoing(player.playing)
            .setStyle(style)
            .addAction(Notification.Action(android.R.drawable.ic_media_previous, "上一曲", actionPendingIntent(ACTION_PREVIOUS, 1)))
            .addAction(Notification.Action(if (player.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (player.playing) "暂停" else "播放", actionPendingIntent(ACTION_TOGGLE, 2)))
            .addAction(Notification.Action(android.R.drawable.ic_media_next, "下一曲", actionPendingIntent(ACTION_NEXT, 3)))
            .build()
    }

    private fun actionPendingIntent(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, MediaPlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    override fun onTaskRemoved(rootIntent: Intent?) {
        ActivityAnalytics.endSession()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacks(progressTicker)
        active = null
        scope.cancel()
        session.isActive = false
        session.release()
        player.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "nailong_music_playback"
        private const val NOTIFICATION_ID = 1203
        private const val ACTION_TOGGLE = "com.apple.android.music.TOGGLE"
        private const val ACTION_NEXT = "com.apple.android.music.NEXT"
        private const val ACTION_PREVIOUS = "com.apple.android.music.PREV"
        private const val ACTION_STOP = "com.apple.android.music.STOP"
        @Volatile private var active: MediaPlaybackService? = null

        fun start(context: Context) {
            if (active != null) { active?.publish(); return }
            runCatching {
                context.applicationContext.startForegroundService(Intent(context,
                    MediaPlaybackService::class.java))
            }
        }
        fun notifyPlayerChanged() { active?.publish() }
    }
}
