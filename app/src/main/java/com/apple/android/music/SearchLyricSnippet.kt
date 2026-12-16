package com.apple.android.music

import android.content.Context
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** CurrentMusicX lyricMatchWindow / searchMatchText, adapted to native NetEase search. */
internal object SearchLyricSnippet {
    private val requests = Semaphore(2)
    private val cache = LruCache<String, List<LyricLine>>(96)
    fun match(raw: String, query: String): String? =
        LyricSearchContext.around(Release32FeaturePolicy.cleanLyric(raw).lineSequence().toList(), query)

    /** Extract only known lyric fields. Never recursively scan title/artist metadata. */
    fun fromProvider(row: JSONObject, query: String): String? {
        fun find(value: Any?, depth: Int): String? {
            if (depth > 3) return null
            return when (value) {
                is String -> match(value, query)
                is JSONArray -> (0 until minOf(value.length(), 40)).firstNotNullOfOrNull { find(value.opt(it), depth + 1) }
                is JSONObject -> listOf("lyricMatch", "lyrics", "lyric", "lyricContent", "matched", "txt", "text", "content", "lrc")
                    .firstNotNullOfOrNull { find(value.opt(it), depth + 1) }
                else -> null
            }
        }
        return listOf("lyricMatch", "lyrics", "lyric", "lyricContent")
            .firstNotNullOfOrNull { find(row.opt(it), 0) }
    }

    fun window(text: String, query: String, limit: Int = 24): String =
        if ('\n' in text) text.lineSequence().take(3).joinToString("\n") {
            if (it.contains(query.trim(), ignoreCase = true)) Release32FeaturePolicy.lyricWindow(it, query, maxOf(limit, 48))
            else Release32FeaturePolicy.lyricWindow(it, "", 96)
        } else Release32FeaturePolicy.lyricWindow(text, query, maxOf(limit, 48))

    fun highlight(text: String, query: String, accent: Color): AnnotatedString {
        val builder = AnnotatedString.Builder(text)
        val word = query.trim()
        if (word.isNotEmpty()) {
            var start = text.indexOf(word, ignoreCase = true)
            while (start >= 0) {
                builder.addStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold), start, start + word.length)
                start = text.indexOf(word, start + word.length, ignoreCase = true)
            }
        }
        return builder.toAnnotatedString()
    }

    fun immediate(song: MusicTrack, query: String): String? = runCatching {
        match(JSONObject(song.extra).optString("nlmusicSearchLyric"), query)
    }.getOrNull()

    suspend fun resolve(context: Context, song: MusicTrack, query: String): String? {
        val provided = immediate(song, query)
        if (provided?.contains('\n') == true) return provided
        if (song.platform != Platform.NETEASE || query.isBlank()) return provided
        val key = song.libraryKey
        val lyrics = cache.get(key) ?: requests.withPermit {
            cache.get(key) ?: try {
                val loaded = withTimeoutOrNull(12_000L) { MusicDetailApi.lyrics(context, song) }
                if (loaded != null) cache.put(key, loaded)
                loaded.orEmpty()
            } catch (c: CancellationException) { throw c }
            catch (_: Exception) { emptyList() }
        }
        return LyricSearchContext.around(lyrics.map { it.text }, query)
            ?: LyricSearchContext.around(lyrics.map { it.translation }, query)
            ?: provided
    }
}

@Composable
internal fun rememberSearchLyricSnippet(song: MusicTrack, query: String?): String? {
    val context = LocalContext.current.applicationContext
    val word = query.orEmpty().trim()
    var snippet by remember(song.libraryKey, song.extra, word) {
        mutableStateOf(SearchLyricSnippet.immediate(song, word))
    }
    LaunchedEffect(song.libraryKey, song.extra, word) {
        if (word.isBlank() || snippet?.contains('\n') == true) return@LaunchedEffect
        // Cancel queued lookups on rapid scrolling or a changed query.
        delay(250)
        snippet = SearchLyricSnippet.resolve(context, song, word)
    }
    return snippet?.let { SearchLyricSnippet.window(it, word) }
}
