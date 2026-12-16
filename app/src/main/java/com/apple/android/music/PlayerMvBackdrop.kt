package com.apple.android.music

import android.graphics.Matrix
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

internal data class PlayerMvSource(val platform: Platform, val urls: List<String>, val audioUrl: String? = null, val maxHeight: Int = 720)

/** Resolve only the video's own platform and exact catalog identifier, never title-based guesses. */
internal object PlayerMvResolver {
    fun supported(platform: Platform) = platform in setOf(Platform.NETEASE, Platform.QQ, Platform.KUGOU, Platform.BILIBILI)
    private fun rows(array: JSONArray?) = if (array == null) emptyList() else (0 until array.length()).mapNotNull(array::optJSONObject)
    private fun strings(array: JSONArray?) = if (array == null) emptyList() else (0 until array.length()).map { array.optString(it) }
    private fun objectOf(song: MusicTrack) = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
    private fun trusted(platform: Platform, raw: String): Boolean {
        if (!SafeNet.validHttps(raw) || !SafeNet.validAudio(raw)) return false
        val host = runCatching { raw.toHttpUrl().host }.getOrDefault("")
        val domains = when (platform) {
            Platform.NETEASE -> listOf("music.126.net", "163.com", "127.net", "126.net")
            Platform.QQ -> listOf("qq.com", "gtimg.com", "qqmusic.com", "qpic.cn")
            Platform.KUGOU -> listOf("kugou.com", "kgimg.com", "kugou.net")
            Platform.BILIBILI -> listOf("bilivideo.com", "bilivideo.cn", "bilibili.com", "hdslb.com", "akamaized.net", "akamaihd.net")
            else -> emptyList()
        }
        return domains.any { host == it || host.endsWith(".$it") }
    }
    private fun json(url: String, method: String = "GET", body: String? = null, headers: Map<String,String> = emptyMap()) =
        JSONObject(MusicCatalogAdapters.requestBytes(url, method, body, headers, foregroundPlayback = true).toString(Charsets.UTF_8))

    suspend fun resolve(song: MusicTrack, height: Int = 720): PlayerMvSource? = runInterruptible(Dispatchers.IO) {
        val urls = when (song.platform) {
            Platform.BILIBILI -> BilibiliProvider.mvUrls(song, height)
            Platform.NETEASE -> netease(song,height)
            Platform.QQ -> qq(song)
            Platform.KUGOU -> kugou(song)
            else -> emptyList()
        }.filter { trusted(song.platform, it) }.distinct().take(8)
        urls.takeIf { it.isNotEmpty() }?.let {
            val audio = if(song.platform == Platform.BILIBILI) runCatching {
                BilibiliProvider.resolve(song, audioOnly=true).playableUri
            }.getOrNull() else null
            PlayerMvSource(song.platform,it,audio,height)
        }
    }

    private fun netease(song: MusicTrack, height: Int): List<String> {
        if (!song.id.matches(Regex("[0-9]{1,20}"))) return emptyList()
        val headers = mapOf("Referer" to "https://music.163.com/", "Content-Type" to "application/x-www-form-urlencoded")
        var id = objectOf(song).optLong("mvId")
        if (id <= 0) {
            val body = MusicSignatures.neteaseEapi("/api/v3/song/detail",
                JSONObject().put("c", JSONArray().put(JSONObject().put("id", song.id)).toString()))
            val data = json("https://interface3.music.163.com/eapi/v3/song/detail", "POST", body, headers)
            id = rows(data.optJSONArray("songs")).firstOrNull { it.optString("id") == song.id }?.optLong("mv") ?: 0L
        }
        if (id <= 0) return emptyList()
        val path = "/api/song/enhance/play/mv/url"
        for (resolution in listOf(1080,720,480,240).filter { it <= height }) {
            val data = try {
                json("https://interface3.music.163.com/eapi/song/enhance/play/mv/url", "POST",
                    MusicSignatures.neteaseEapi(path, JSONObject().put("id", id).put("r", resolution)), headers)
            } catch (_: java.io.IOException) { continue }
            val info = data.optJSONObject("data") ?: continue
            val url = info.optString("url")
            if (info.optInt("code", 200) == 200 && trusted(Platform.NETEASE, url)) return listOf(url)
        }
        return emptyList()
    }
    private fun qq(song: MusicTrack): List<String> {
        var vid = objectOf(song).optString("mvVid")
        if (vid.isBlank()) vid = objectOf(MusicCatalogAdapters.completeQqMetadata(song, force = true)).optString("mvVid")
        if (!vid.matches(Regex("[A-Za-z0-9_-]{1,64}"))) return emptyList()
        val candidates = mutableListOf<Pair<Int,String>>()
        for (format in listOf(264,0,265)) {
            val payload = JSONObject().put("comm", JSONObject().put("ct",24).put("cv",0).put("format","json"))
                .put("req", JSONObject().put("module","music.stream.MvUrlProxy").put("method","GetMvUrls")
                    .put("param",JSONObject().put("vids",JSONArray().put(vid)).put("request_type",0)
                        .put("guid",java.util.UUID.randomUUID().toString().replace("-","").take(16))
                        .put("videoformat",0).put("format",format).put("maxFiletype",90).put("dolby",0).put("caps",1).put("testCdn",0)))
            val response = json("https://u.y.qq.com/cgi-bin/musicu.fcg","POST",payload.toString(),
                mapOf("Referer" to "https://y.qq.com/","Content-Type" to "application/json"))
            val req = response.optJSONObject("req") ?: continue
            if (req.optInt("code",-1) != 0) continue
            val video = req.optJSONObject("data")?.optJSONObject(vid) ?: continue
            for (row in rows(video.optJSONArray("mp4"))) {
                if (row.optInt("code", -1) != 0) continue
                strings(row.optJSONArray("freeflow_url")).filter { trusted(Platform.QQ,it) }
                    .forEach { candidates += row.optInt("filetype") to it }
            }
            if (candidates.isNotEmpty()) break
        }
        return candidates.sortedWith(compareBy<Pair<Int,String>> { kotlin.math.abs(it.first - 40) }.thenByDescending { it.first }).map { it.second }
    }
    private fun kugou(song: MusicTrack): List<String> {
        val hash = objectOf(song).optString("mvHash").lowercase(java.util.Locale.ROOT)
        if (!hash.matches(Regex("[0-9a-f]{32}"))) return emptyList()
        val key = java.security.MessageDigest.getInstance("MD5").digest((hash + "kugoumvcloud").toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        val url = "https://trackermv.kugou.com/interface/index?cmd=123&pid=2&ext=mp4&backupdomain=1&hash=$hash&key=$key"
        val data = json(url).optJSONObject("data") ?: return emptyList()
        val item = data.optJSONObject(hash) ?: data.optJSONObject(hash.uppercase(java.util.Locale.ROOT)) ?: return emptyList()
        return listOf(item.optString("downurl")) + strings(item.optJSONArray("backupdownurl"))
    }
}

private fun cropTexture(view: TextureView, video: VideoSize, fit: Boolean) {
    if (view.width <= 0 || view.height <= 0 || video.width <= 0 || video.height <= 0) return
    val ratio = video.width * video.pixelWidthHeightRatio / video.height
    val boxRatio = view.width.toFloat() / view.height
    val scaleX = if (fit) minOf(1f, ratio / boxRatio) else maxOf(1f, ratio / boxRatio)
    val scaleY = if (fit) minOf(1f, boxRatio / ratio) else maxOf(1f, boxRatio / ratio)
    view.setTransform(Matrix().apply { setScale(scaleX, scaleY, view.width / 2f, view.height / 2f) })
}

/** Independent muted video decoder. Music remains the sole audio owner and clock. */
@OptIn(UnstableApi::class)
@Composable
internal fun PlayerMvBackdrop(source: PlayerMvSource, music: AudioPlayer, fit: Boolean,
    onFailure: () -> Unit, modifier: Modifier = Modifier, offsetMs: Long = 0L, originalAudio: Boolean = false, videoPlaying: Boolean = true) {
    val context = LocalContext.current
    val failure by rememberUpdatedState(onFailure)
    var attempt by remember(source) { mutableIntStateOf(0) }
    var size by remember(source) { mutableStateOf(VideoSize.UNKNOWN) }
    var texture by remember { mutableStateOf<TextureView?>(null) }
    val player = remember(source, originalAudio) {
        val selector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !originalAudio).setMaxVideoSize(Int.MAX_VALUE, source.maxHeight).build()
        }
        ExoPlayer.Builder(context).setTrackSelector(selector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(SourceTransport.mediaFactory(10_000, 20_000, source.platform)))
            .build().apply {
                repeatMode = if(originalAudio) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
                volume = if(originalAudio) 1f else 0f
                if(originalAudio) setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT,true)
            }
    }
    val latestAttempt by rememberUpdatedState(attempt)
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) { size = videoSize }
            override fun onPlayerError(error: PlaybackException) {
                if (latestAttempt + 1 < source.urls.size) attempt = latestAttempt + 1 else failure()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.clearVideoSurface(); player.release() }
    }
    LaunchedEffect(player, attempt) {
        val factory = DefaultMediaSourceFactory(SourceTransport.mediaFactory(10_000,20_000,source.platform))
        val video = factory.createMediaSource(MediaItem.fromUri(source.urls[attempt]))
        if(originalAudio && source.audioUrl != null) {
            val audio = factory.createMediaSource(MediaItem.fromUri(source.audioUrl))
            player.setMediaSource(androidx.media3.exoplayer.source.MergingMediaSource(video,audio))
        } else player.setMediaSource(video)
        player.prepare()
        player.seekTo((music.positionForLyrics().toLong()+offsetMs).coerceAtLeast(0L))
    }
    LaunchedEffect(player, music.playing, music.buffering, music.playbackSpeed, MusicRuntime.isForeground, originalAudio, videoPlaying) {
        player.playWhenReady = MusicRuntime.isForeground && if(originalAudio) videoPlaying else music.playing && !music.buffering
        player.playbackParameters = PlaybackParameters(if(originalAudio) 1f else music.playbackSpeed.coerceIn(.25f, 4f))
    }
    LaunchedEffect(player, attempt, offsetMs, originalAudio) {
        if(originalAudio) return@LaunchedEffect
        while (isActive) {
            if (MusicRuntime.isForeground && player.playbackState == Player.STATE_READY) {
                val target = (music.positionForLyrics().toLong()+offsetMs).coerceAtLeast(0L)
                val synced = player.duration.takeIf { it > 0 }?.let { target.coerceAtMost((it-1).coerceAtLeast(0)) } ?: target
                if (abs(player.currentPosition - synced) > 700) player.seekTo(synced)
            }
            delay(400)
        }
    }
    Box(modifier.background(Color.Black)) {
        AndroidView(factory = { ctx -> TextureView(ctx).also { view ->
            texture = view
            player.setVideoTextureView(view)
        } }, update = { view -> cropTexture(view, size, fit) }, modifier = Modifier.fillMaxSize())
        DisposableEffect(texture, size, fit) {
            val view = texture
            val listener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (view != null) cropTexture(view, size, fit)
            }
            view?.addOnLayoutChangeListener(listener)
            if (view != null) cropTexture(view, size, fit)
            onDispose { view?.removeOnLayoutChangeListener(listener) }
        }
    }
}

@Composable
internal fun PlayerMvAction(active: Boolean, loading: Boolean, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    ImmersiveAction(if(loading) "hourglass" else if(active) "xmark" else "play.rectangle", if (loading) "正在加载 MV" else if (active) "关闭 MV" else "播放 MV",
        tint, 24.dp, modifier, onClick = onClick)
}
