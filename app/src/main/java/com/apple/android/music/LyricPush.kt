package com.apple.android.music

import android.content.Context
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hchen.superlyricapi.SuperLyric
import com.hchen.superlyricapi.model.Line
import com.hchen.superlyricapi.model.Lyric
import com.hchen.superlyricapi.model.Word
import io.github.proify.lyricon.provider.ConnectionListener
import io.github.proify.lyricon.provider.LyriconFactory
import io.github.proify.lyricon.provider.LyriconProvider
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.lyric.model.LyricWord as SDKWord
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

/** One consumer protocol at a time; Android MediaSession remains the playback clock. */
enum class LyricPushProtocol(val label: String) {
    NONE("关闭"), LYRICON("Lyricon 词幕"), SUPER_LYRIC("SuperLyric"), LYRIC_INFO("LyricInfo");
    companion object {
        fun fromStored(value: String): LyricPushProtocol = entries.firstOrNull { it.name == value }
            ?: LYRIC_INFO
    }
}
data class LyricPushPreferences(
    val protocol: LyricPushProtocol = LyricPushProtocol.LYRIC_INFO,
    val colorOs: Boolean = true,
    val translation: Boolean = true,
    val romanization: Boolean = false,
    val preferTranslation: Boolean = false,
    val xiaomiIsland: Boolean = true,
    val colorOsLockscreen: Boolean = false,
    val islandSettings: IslandTextSettings = IslandTextSettings()
) {
    val needsLyrics: Boolean get() = protocol != LyricPushProtocol.NONE || xiaomiIsland || colorOsLockscreen
}

internal data class PushWord(val text: String, val begin: Long, val end: Long)
internal data class PushLine(val text: String, val begin: Long, val end: Long,
    val translation: String?, val roma: String?, val words: List<PushWord>,
    val islandOriginal: String = text, val islandTranslation: String? = translation, val islandRoma: String? = roma)
internal data class PushDocument(val id: String, val title: String, val artist: String,
    val album: String, val duration: Long, val lines: List<PushLine>, val songId: String, val trackKey: String, val generation: Long)

/** Convert the exact selected repository result, applying the saved offset once.
 * Nonnegative, monotone timestamps; malformed word lanes fall back to line timing.
 */
internal object LyricPushDocument {
    fun build(song: MusicTrack, duration: Long, raw: List<LyricLine>, offset: Int,
              prefs: LyricPushPreferences, id: String, generation: Long = 0L): PushDocument? {
        if (song.title.isBlank() || raw.isEmpty()) return null
        val safeRaw = raw.filter { it.startMs in 0L..86_400_000L }.map { line ->
            if (line.words.any { it.startMs !in 0L..86_400_000L || it.durationMs !in 0L..86_400_000L })
                line.copy(words = emptyList()) else line
        }
        val adjusted = shiftedLyrics(safeRaw, offset).filter { it.text.isNotBlank() }.sortedBy { it.startMs }
        // The last line before zero is the only one that can be active at zero.
        // Avoid publishing multiple clamped timestamps for already elapsed lines.
        val lines = listOfNotNull(adjusted.lastOrNull { it.startMs < 0L }?.takeIf {
            adjusted.none { line -> line.startMs == 0L }
        }) + adjusted.filter { it.startMs >= 0L }
        // Bound all three transports, including parcelable SDK documents. Reject an
        // oversized song rather than sending a partial document with false timings.
        if (lines.size > 1600 || lines.sumOf { line ->
                line.text.length.toLong() + line.translation.length + line.romanization.length +
                    line.words.sumOf { it.text.length.toLong() + 32 }
            } > 110_000L) return null
        val maxTime = duration.takeIf { it > 0 } ?: 86_400_000L
        val output = lines.mapIndexedNotNull { index, line ->
            if (line.startMs > maxTime) return@mapIndexedNotNull null
            val begin = line.startMs.coerceIn(0L, maxTime)
            val next = lines.getOrNull(index + 1)?.startMs ?: (begin + 5_000L)
            val end = maxOf(next, begin + 1, line.words.lastOrNull()?.let {
                it.startMs + it.durationMs.coerceAtLeast(0)
            } ?: begin).coerceIn(begin, maxTime)
            val translation = line.translation.takeIf { prefs.translation && it.isNotBlank() }
            val roma = line.romanization.takeIf { prefs.romanization && it.isNotBlank() }
            val translated = prefs.preferTranslation && translation != null
            val words = if (!translated && line.hasTimedWords && line.words.size <= 512 &&
                line.words.zipWithNext().all { (a, b) -> a.startMs <= b.startMs } &&
                line.words.all { it.durationMs >= 0L && it.startMs <= end }) {
                line.words.map {
                    val start = it.startMs.coerceIn(begin, end)
                    PushWord(it.text, start, (it.startMs + it.durationMs).coerceIn(start, end))
                }
            } else emptyList()
            PushLine(if (translated) translation!! else line.text, begin, end,
                if (translated) null else translation, roma, words,
                islandOriginal = line.text, islandTranslation = line.translation.takeIf(String::isNotBlank),
                islandRoma = line.romanization.takeIf(String::isNotBlank))
        }
        if (output.isEmpty()) return null
        val album = runCatching { JSONObject(song.extra).optString("albumName") }.getOrDefault("")
        return PushDocument(id, song.title, song.artist, album, duration.coerceAtLeast(0), output, song.id, song.libraryKey, generation)
    }
    private fun time(ms: Long): String = String.format(Locale.ROOT, "%02d:%02d.%03d",
        ms / 60_000, ms / 1_000 % 60, ms % 1_000)
    private fun clean(text: String) = text.replace('\n', ' ').replace('\r', ' ')
    private fun lane(doc: PushDocument, content: (PushLine) -> String?): String =
        doc.lines.mapNotNull { line -> content(line)?.takeIf { it.isNotBlank() }?.let {
            "[${time(line.begin)}]${clean(it)}"
        } }.joinToString("\n")
    fun lrc(doc: PushDocument): String = lane(doc) { it.text }
    fun info(doc: PushDocument, colorOs: Boolean): String {
        val plain = lrc(doc)
        val raw = doc.lines.joinToString("\n") { line ->
            "[${time(line.begin)}]" + if (line.words.isNotEmpty())
                line.words.joinToString("") { "<${time(it.begin)}>${clean(it.text)}" } +
                    "<${time(line.words.last().end)}>"
            else "<${time(line.begin)}>${clean(line.text)}<${time(line.end)}>"
        }
        val translation = lane(doc) { it.translation }
        val roma = lane(doc) { it.roma }
        return JSONObject().apply {
            put("songName", doc.title); put("artist", doc.artist); put("songId", doc.songId)
            if (doc.album.isNotBlank()) put("album", doc.album)
            put("lyric", plain)
            if (doc.lines.any { it.words.isNotEmpty() }) put("rawLyric", raw)
            if (translation.isNotBlank()) put(if (colorOs) "translationLyric" else "translation", translation)
            if (roma.isNotBlank()) {
                put("roma", roma)
                if (colorOs) put("romaLyric", roma)
            }
            if (colorOs) {
                put("lyricType", 0); put("noLyric", false)
                put("provider", "com.apple.android.music")
                put("source", "nlmusic-oplus-lyrics")
                put("trackKey", doc.trackKey)
                put("sessionGeneration", doc.generation)
            }
        }.toString()
    }
}

/** One service-owned adapter. SuperLyric Binder work stays off the main thread;
 * Lyricon reconnection republishes the latest document, not yesterday's song.
 */
internal class ExternalLyricPublisher(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var protocol = LyricPushProtocol.NONE
    private var provider: LyriconProvider? = null
    private var connected = false
    private var document: PushDocument? = null
    private var playback: PlaybackState? = null
    private var options = LyricPushPreferences()
    private var deliveredId: String? = null
    private var variant = 0L
    private var lastRetry = -60_000L
    private var lastPlaying = false
    private var superLastAttempt = -30_000L
    @Volatile private var superGeneration = 0L
    private var closed = false
    private fun safely(block: () -> Unit) { try { block() } catch (_: Exception) {} catch (_: LinkageError) {} }
    private fun clearSuper() {
        if (Build.VERSION.SDK_INT < 33) return
        worker.execute { safely { SuperLyric.publisher().clear() } }
    }
    private fun stopLyricon() {
        val old = provider
        provider = null; connected = false; deliveredId = null
        safely { old?.player?.setSong(Song()) }
        safely { old?.unregister() }
        safely { old?.destroy() }
    }
    private fun startLyricon() {
        if (provider != null || closed) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastRetry < 30_000) return
        lastRetry = now
        try {
            val instance = LyriconFactory.createProvider(context).apply { autoSync = true }
            provider = instance
            instance.service.addConnectionListener(object : ConnectionListener {
                override fun onConnected(provider: LyriconProvider) = ready(provider)
                override fun onReconnected(provider: LyriconProvider) = ready(provider)
                override fun onDisconnected(provider: LyriconProvider) = lost(provider)
                override fun onConnectTimeout(provider: LyriconProvider) = lost(provider)
            })
            instance.register()
        } catch (_: Exception) { stopLyricon() } catch (_: LinkageError) { stopLyricon() }
    }
    private fun ready(owner: LyriconProvider) {
        handler.post {
            if (!closed && provider === owner && protocol == LyricPushProtocol.LYRICON) {
                connected = true; deliveredId = null; flushLyricon()
            }
        }
    }
    private fun lost(owner: LyriconProvider) {
        handler.post {
            if (!closed && provider === owner) {
                connected = false; deliveredId = null
                // Re-register only after a bounded interval; let the SDK reconnect first.
                handler.postDelayed({
                    if (!closed && protocol == LyricPushProtocol.LYRICON && provider === owner && !connected) {
                        stopLyricon(); startLyricon()
                    }
                }, 30_000)
            }
        }
    }
    private fun flushLyricon() {
        val p = provider ?: return
        if (!connected) return
        safely {
            val doc = document
            p.player.setDisplayTranslation(options.translation && !options.preferTranslation)
            p.player.setDisplayRoma(options.romanization)
            val id = doc?.id.orEmpty()
            if (deliveredId != id) {
                val song = if (doc == null) Song() else Song(
                    id = "${doc.id}#${++variant}", name = doc.title, artist = doc.artist, duration = doc.duration,
                    lyrics = doc.lines.map { line ->
                        RichLyricLine(begin = line.begin, end = line.end, text = line.text,
                            translation = line.translation, roma = line.roma,
                            words = line.words.map { SDKWord(text = it.text, begin = it.begin, end = it.end) })
                    })
                if (p.player.setSong(song)) deliveredId = id
            }
            playback?.let { p.player.setPlaybackState(it) }
        }
    }
    fun update(prefs: LyricPushPreferences, doc: PushDocument?, state: PlaybackState) {
        if (closed) return
        val changed = protocol != prefs.protocol
        val docChanged = document?.id != doc?.id || options != prefs
        if (changed) {
            if (protocol == LyricPushProtocol.SUPER_LYRIC) { superGeneration++; clearSuper() }
            if (protocol == LyricPushProtocol.LYRICON) stopLyricon()
            protocol = prefs.protocol
            deliveredId = null
            lastRetry = -60_000
        }
        options = prefs; document = doc; playback = state
        val playing = state.state == PlaybackState.STATE_PLAYING
        if (protocol == LyricPushProtocol.LYRICON) {
            startLyricon()
            if (changed || docChanged || playing && !lastPlaying) deliveredId = null
            flushLyricon()
        }
        val now = SystemClock.elapsedRealtime()
        if (protocol == LyricPushProtocol.SUPER_LYRIC && (changed || docChanged ||
                (doc != null && now - superLastAttempt >= 60_000L))) {
            superLastAttempt = now
            val generation = ++superGeneration
            if (doc == null) clearSuper()
            else worker.execute {
                if (generation != superGeneration) return@execute
                safely {
                    val lyric = Lyric(doc.id, doc.title, doc.artist, doc.album, doc.duration,
                        doc.lines.map { line ->
                            Line(line.text, line.begin, line.end, line.words.takeIf { it.isNotEmpty() }?.map {
                                Word(it.text, it.begin, it.end)
                            }, line.translation, line.roma)
                        })
                    if (generation == superGeneration) SuperLyric.publisher().publish(lyric)
                }
            }
        }
        lastPlaying = playing
    }
    fun close() {
        closed = true
        handler.removeCallbacksAndMessages(null)
        superGeneration++
        if (protocol == LyricPushProtocol.SUPER_LYRIC) clearSuper()
        stopLyricon()
        worker.shutdown()
    }
}

@Composable
internal fun LyricPushSettingsDialog(user: UserData, onClose: () -> Unit) {
    val p = user.settings.lyricPush
    fun update(next: LyricPushPreferences) { user.updateSettings(user.settings.copy(lyricPush = next)) }
    AppAlertDialog(onDismissRequest = onClose, title = androidx.compose.ui.res.stringResource(R.string.localized_547bdea07f8d), fixedHeader = true) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppWrappingChoices(items = LyricPushProtocol.entries.map { it.name to it.label },
                selected = p.protocol.name, onSelected = { update(p.copy(protocol = LyricPushProtocol.fromStored(it))) })
            InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_d980eab47f9f))
            AppGroupedList {
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_e5c7e28beaaf)) }, checked = p.colorOs,
                    isEnabled = p.protocol == LyricPushProtocol.LYRIC_INFO, showTopSeparator = false,
                    description = "适配支持 Bridge 协议的设备；其他设备仍可读取标准 LyricInfo",
                    onCheckedChange = { update(p.copy(colorOs = it)) })
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_ff07bd42279f)) }, checked = p.translation,
                    onCheckedChange = { update(p.copy(translation = it)) })
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_efb1c09baf81)) }, checked = p.romanization,
                    onCheckedChange = { update(p.copy(romanization = it)) })
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_982e064f50f4)) }, checked = p.preferTranslation,
                    isEnabled = p.translation, description = "有翻译时用翻译作为主歌词，无翻译时保留原文",
                    onCheckedChange = { update(p.copy(preferTranslation = it)) })
            }
            AppButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_done)) }
        }
    }
}
