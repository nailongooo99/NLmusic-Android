package com.apple.android.music

import java.text.Normalizer
import java.util.Locale

/** Exact title + artist matching only; keep version markers and unknown artists
 * distinct. Cloud events and provider ranks are not additive to local play counts. */
internal object UnifiedListening {
    private fun normalize(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    fun key(title: String, artist: String, fallback: String): String {
        val t = normalize(title)
        val a = normalize(artist)
        return if (t.isBlank() || a.isBlank() || a in setOf("未知歌手", "unknown"))
            "id:$fallback" else "metadata:$t\u001f$a"
    }

    data class Song(val track: MusicTrack, val localPlays: Long, val localMillis: Long,
                    val cloudRecords: Int, val providerCounts: Map<Platform, Int>,
                    val platforms: Set<Platform>, val lastCloudMs: Long, val identity: String)

    fun merge(local: List<ListeningRecord>, remote: NeteaseAccountLibrary,
              known: List<MusicTrack> = emptyList()): List<Song> {
        data class Aggregate(var track: MusicTrack, var localPlays: Long = 0L,
                             var localMillis: Long = 0L, var cloud: Int = 0,
                             var lastCloud: Long = 0L,
                             val counts: MutableMap<Platform, Int> = linkedMapOf(),
                             val platforms: MutableSet<Platform> = linkedSetOf())
        val knownById = known.associateBy { it.libraryKey }
        val bySong = linkedMapOf<String, Aggregate>()
        fun group(track: MusicTrack): Aggregate {
            val enriched = knownById[track.libraryKey]?.takeIf { it.cover.isNotBlank() } ?: track
            val item = bySong.getOrPut(key(track.title, track.artist, track.libraryKey)) { Aggregate(enriched) }
            if (item.track.cover.isBlank() && enriched.cover.isNotBlank()) item.track = enriched
            item.platforms.add(track.platform)
            return item
        }
        local.forEach { row ->
            val platform = Platform.entries.firstOrNull { it.key == row.platform } ?: return@forEach
            val id = row.key.substringAfter(':', "").takeIf { it.isNotBlank() } ?: return@forEach
            if (row.plays <= 0 && row.millis <= 0) return@forEach
            val item = group(MusicTrack(id, row.title, row.artist, platform))
            item.localPlays += row.plays.coerceAtLeast(0).toLong()
            item.localMillis += row.millis.coerceAtLeast(0L)
        }
        remote.history.distinctBy { Triple(it.track.platform, it.track.id, it.playedAtMs) }.forEach { entry ->
            val item = group(entry.track)
            item.cloud++
            item.lastCloud = maxOf(item.lastCloud, entry.playedAtMs)
        }
        // A rank can be an aggregate of the same events already in history. Keep
        // the greatest reported count per provider, never sum overlapping snapshots.
        remote.ranks.forEach { rank ->
            val item = group(rank.track)
            item.counts[rank.track.platform] = maxOf(item.counts[rank.track.platform] ?: 0, rank.count.coerceAtLeast(0))
        }
        return bySong.map { (identity, it) ->
            Song(it.track, it.localPlays, it.localMillis, it.cloud, it.counts.toMap(),
                it.platforms.toSet(), it.lastCloud, identity)
        }.sortedWith(compareByDescending<Song> {
            maxOf(it.localPlays, it.cloudRecords.toLong(), it.providerCounts.values.maxOrNull()?.toLong() ?: 0L)
        }.thenByDescending { it.localMillis }.thenByDescending { it.lastCloudMs }
            .thenBy { it.identity })
    }
}
