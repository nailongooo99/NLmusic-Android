package com.apple.android.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** CurrentMusicX AMLL: verified NetEase id, one public TTML metadata document. */
internal object AmllMetadata {
    private val client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    suspend fun lyrics(track: MusicTrack): List<LyricLine> = withContext(Dispatchers.IO) {
        if (track.platform != Platform.NETEASE || !track.id.matches(Regex("[0-9]{1,20}")))
            return@withContext emptyList()
        try {
            val request = Request.Builder().url("https://raw.githubusercontent.com/amll-dev/amll-ttml-db/refs/heads/main/ncm-lyrics/${track.id}.ttml")
                .header("Accept", "application/ttml+xml, application/xml, text/xml").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body ?: return@withContext emptyList()
                val source = body.source()
                if (body.contentLength() > 2_097_152L || source.request(2_097_153L)) return@withContext emptyList()
                LyricsParser.parse(source.readUtf8())
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { emptyList() }
    }
}
