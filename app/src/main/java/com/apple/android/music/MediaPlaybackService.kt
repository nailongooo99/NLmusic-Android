package com.apple.android.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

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
        val lines = LyricRepository.cached(track) ?: return ""
        val index = LyricsParser.activeIndex(lines, player.position.toLong())
        val activeLine = lines.getOrNull(index) ?: return ""
        val settings = MusicRuntime.user(applicationContext).settings
        return buildList {
            add(activeLine.text)
            if (settings.lyricRomanization && activeLine.romanization.isNotBlank())
                add(activeLine.romanization)
            if (settings.lyricTranslation && activeLine.translation.isNotBlank())
                add(activeLine.translation)
        }.joinToString(" · ").take(240)
    }

    private fun requestBluetoothLyrics(track: MusicTrack?) {
        if (track == null || !MusicRuntime.user(applicationContext).settings.bluetoothFullLyrics) return
        val trackKey = "${track.platform.key}:${track.id}"
        if (trackKey == requestedLyricTrack) return
        requestedLyricTrack = trackKey
        scope.launch {
            try { LyricRepository.get(applicationContext, track) }
            catch (_: Exception) { /* Missing lyrics do not affect normal media metadata. */ }
            withContext(Dispatchers.Main) {
                if (player.track?.sameSong(track) == true && active === this@MediaPlaybackService)
                    publish()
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
        when (intent?.action) {
            ACTION_TOGGLE -> player.toggle()
            ACTION_NEXT -> player.skip(1)
            ACTION_PREVIOUS -> player.skip(-1)
            ACTION_STOP -> { player.pause(); stopSelf(); return START_NOT_STICKY }
        }
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else startForeground(NOTIFICATION_ID, notification)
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
            art = null
            artRevision++
        }
        val bluetoothEnabled = MusicRuntime.user(applicationContext).settings.bluetoothFullLyrics
        if (!bluetoothEnabled) { requestedLyricTrack = ""; currentBluetoothLine = "" }
        else requestBluetoothLyrics(track)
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
            notificationManager.notify(NOTIFICATION_ID, buildNotification())
        }
        if (coverChanged && track != null) {
            // Use the same LX-based artwork fallback as visible song rows.
            // Download/decode on IO, never block the media-session callback.
            scope.launch {
                val decoded = if (track.playableUri.startsWith("content://")) {
                    LocalArtwork.load(applicationContext, track.playableUri)
                } else {
                    val image = if (track.cover.isNotBlank()) track.cover
                        else MusicCatalogAdapters.resolveSongCover(track)
                    if (image.startsWith("https://")) loadAlbumArt(image) else null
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

    private fun buildNotification(): Notification {
        val current = player.track
        val content = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val style = Notification.MediaStyle().setMediaSession(session.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(current?.title ?: "奶龙音乐")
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

    private fun loadAlbumArt(uri: String): Bitmap? {
        if (!SafeNet.validHttps(uri)) return null
        val connection = (URL(uri).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 5000
            instanceFollowRedirects = false
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { it.readNBytes(800001) }
            if (bytes.size > 800000) return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return null
            var sample = 1
            while (options.outWidth / sample > 400 || options.outHeight / sample > 400) sample *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = sample
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (_: Exception) { null }
        finally { connection.disconnect() }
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
