package com.apple.android.music

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Auto-downloads use the existing authorized download and validation pipeline.
 * The archive owns its own URIs, so pruning cannot remove a manual download. */
internal object ListenSave {
    const val PATH = "/storage/emulated/0/Download/NLmusic/边听边存"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private val inFlight = mutableSetOf<String>()
    private val attempted = mutableMapOf<String, Long>()
    val revision = mutableIntStateOf(0)
    private fun prefs(context: Context) = context.getSharedPreferences("nlmusic_listen_save_v1", Context.MODE_PRIVATE)
    private data class Entry(val key: String, val uri: Uri, val track: MusicTrack, val bytes: Long, val created: Long)
    private fun records(context: Context): List<Entry> = prefs(context).all.mapNotNull { (key, raw) ->
        runCatching {
            val obj = JSONObject(raw as String)
            val uri = Uri.parse(obj.getString("uri"))
            val track = MusicTrack.fromJson(obj.getJSONObject("track"))
            require(uri.scheme == "content" && key == track.libraryKey)
            Entry(key, uri, track, obj.getLong("bytes"), obj.getLong("created"))
        }.getOrNull()
    }
    private fun readable(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize != 0L } == true
    }.getOrDefault(false)
    private fun bytesLimit(gb: Int) = gb.coerceIn(1, 200).toLong() * 1024 * 1024 * 1024

    /** Only committed audio URIs belonging to this archive can be deleted. */
    private fun pruneLocked(context: Context, gb: Int) {
        val entries = records(context).sortedWith(compareBy<Entry> { it.created }.thenBy { it.key })
        var total = entries.sumOf { it.bytes.coerceAtLeast(0L) }
        for (entry in entries) {
            if (total <= bytesLimit(gb)) break
            val deleted = runCatching { context.contentResolver.delete(entry.uri, null, null) > 0 }.getOrDefault(false)
            if (deleted || !readable(context, entry.uri)) {
                prefs(context).edit().remove(entry.key).commit()
                total -= entry.bytes.coerceAtLeast(0L)
            }
        }
    }
    fun onSettingsChanged(context: Context, settings: Preferences) {
        scope.launch {
            lock.withLock { withContext(Dispatchers.IO) { pruneLocked(context, settings.listenSaveLimitGb) } }
            revision.intValue++
        }
    }
    fun onPlaying(context: Context, song: MusicTrack, user: UserData) {
        if (!user.settings.listenSaveEnabled || !SongDownloads.canDownload(song) ||
            PlaybackSources.isPreview(song) || !SafeNet.validAudio(song.playableUri)) return
        val id = song.libraryKey
        val now = android.os.SystemClock.elapsedRealtime()
        if (id in inFlight || (attempted[id]?.let { now - it < 60_000 } == true)) return
        if (inFlight.size >= 2) return
        attempted[id] = now
        if (attempted.size > 256) attempted.entries.removeAll { now - it.value >= 60_000 }
        inFlight.add(id)
        val app = context.applicationContext
        scope.launch {
            try {
                val exists = lock.withLock {
                    withContext(Dispatchers.IO) {
                        records(app).any { it.key == id && readable(app, it.uri) }
                    }
                }
                if (!exists && user.settings.listenSaveEnabled) {
                    val config = user.downloadSettings.copy(path = PATH, writeTags = false,
                        embedPicture = false, embedLyrics = false, embedTranslation = false,
                        embedRomanization = false, embedEnhanced = false)
                    SongDownloads.saveWhileListening(app, song, config)
                    lock.withLock { withContext(Dispatchers.IO) {
                        pruneLocked(app, user.settings.listenSaveLimitGb)
                    } }
                    revision.intValue++
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { RuntimeLog.error("listen.save", "archive download", e) }
            finally { inFlight.remove(id) }
        }
    }
    /** Called on IO, only after the audio has been published and verified. */
    fun remember(context: Context, track: MusicTrack, uri: Uri, bytes: Long) {
        require(uri.scheme == "content" && bytes > 0)
        check(prefs(context).edit().putString(track.libraryKey, JSONObject()
            .put("uri", uri.toString()).put("bytes", bytes)
            .put("created", System.currentTimeMillis())
            .put("track", track.copy(playableUri = "").toJson()).toString()).commit()) { "保存边听边存索引失败" }
    }
    suspend fun all(context: Context): List<MusicTrack> = lock.withLock {
        withContext(Dispatchers.IO) {
            records(context).filter { readable(context, it.uri) }.sortedByDescending { it.created }
                .map { it.track.copy(playableUri = it.uri.toString()) }
        }
    }
}
