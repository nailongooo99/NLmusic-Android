package com.apple.android.music

import java.text.Collator
import java.util.Locale

internal enum class PlaylistSort(val label: String) {
    DEFAULT("默认"), TITLE_ASC("歌名 A-Z"), TITLE_DESC("歌名 Z-A"),
    ARTIST_ASC("歌手名 A-Z"), ARTIST_DESC("歌手名 Z-A"), PLAYS("播放次数（多到少）"), QUALITY("音质（高到低）"),
    ADDED_NEW("收藏时间（最近）"), ADDED_OLD("收藏时间（最早）"), DURATION_LONG("时长（长到短）"), DURATION_SHORT("时长（短到长）");
    val alphabetical: Boolean get() = this in setOf(TITLE_ASC,TITLE_DESC,ARTIST_ASC,ARTIST_DESC)
}
internal fun sortPlaylist(songs: List<MusicTrack>, sort: PlaylistSort, plays: Map<String, Int> = emptyMap(), added: Map<String,Long> = emptyMap()): List<MusicTrack> {
    when(sort) {
        PlaylistSort.DEFAULT -> return songs
        PlaylistSort.ADDED_NEW, PlaylistSort.ADDED_OLD -> {
            // If no epoch is known (legacy, remote snapshots), keep their original order.
            val descending = sort == PlaylistSort.ADDED_NEW
            return songs.sortedWith(compareBy<MusicTrack> { (added[it.libraryKey] ?: 0L) <= 0L }
                .thenComparator { a, b ->
                    val x = added[a.libraryKey]?.takeIf { it > 0 } ?: 0L
                    val y = added[b.libraryKey]?.takeIf { it > 0 } ?: 0L
                    if (descending) y.compareTo(x) else x.compareTo(y)
                })
        }
        PlaylistSort.PLAYS -> return songs.sortedByDescending { plays[it.libraryKey] ?: 0 }
        PlaylistSort.DURATION_LONG -> return songs.sortedByDescending { it.duration.coerceAtLeast(0) }
        PlaylistSort.DURATION_SHORT -> return songs.sortedBy { it.duration.takeIf { d -> d > 0 } ?: Long.MAX_VALUE }
        PlaylistSort.QUALITY -> return songs.sortedByDescending { song ->
            val quality = runCatching { org.json.JSONObject(song.extra).optString("nlmusicActualQuality") }.getOrDefault("")
            val order = listOf("64k","128k","192k","320k","exhigh","flac","flac24bit","atmos","atmos_plus","master")
            order.indexOf(AudioQualityPolicy.normalize(quality))
        }
        else -> Unit
    }
    val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE).apply { strength = Collator.PRIMARY }
    val artist = sort == PlaylistSort.ARTIST_ASC || sort == PlaylistSort.ARTIST_DESC
    val descending = sort == PlaylistSort.TITLE_DESC || sort == PlaylistSort.ARTIST_DESC
    val labels = songs.associate { it.libraryKey to playlistIndexLetter(if (artist) it.artist else it.title) }
    return songs.sortedWith(Comparator { a, b ->
        val x = if (artist) a.artist else a.title
        val y = if (artist) b.artist else b.title
        val lx = labels[a.libraryKey] ?: "#"
        val ly = labels[b.libraryKey] ?: "#"
        val group = when {
            lx == ly -> 0
            lx == "#" -> 1
            ly == "#" -> -1
            descending -> ly.compareTo(lx)
            else -> lx.compareTo(ly)
        }
        if (group != 0) group else if (descending) collator.compare(y, x) else collator.compare(x, y)
    })
}

internal val MusicCollection.sortPreferenceKey: String
    get() = "collection:${platform.key}:${kind.name}:$id"

/** Share the exact value used by the comparator; do not invent dates for migrated records. */
internal fun playlistSortDetail(song: MusicTrack, primary: PlaylistSort, secondary: PlaylistSort,
    plays: Map<String, Int>, added: Map<String, Long>): String? {
    fun detail(sort: PlaylistSort): String? = when (sort) {
        PlaylistSort.PLAYS -> "播放 ${plays[song.libraryKey] ?: 0} 次"
        PlaylistSort.ADDED_NEW, PlaylistSort.ADDED_OLD -> added[song.libraryKey]?.takeIf { it > 0 }?.let {
            "收藏时间 " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(it))
        } ?: "收藏时间未知"
        PlaylistSort.DURATION_LONG, PlaylistSort.DURATION_SHORT -> if (song.duration > 0) {
            val seconds = song.duration / 1000
            "时长 %d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
        } else "时长未知"
        PlaylistSort.QUALITY -> runCatching { org.json.JSONObject(song.extra).optString("nlmusicActualQuality") }
            .getOrDefault("").takeIf { it.isNotBlank() }?.let { "音质 " + AudioQualityPolicy.label(it) } ?: "音质未知"
        else -> null
    }
    return listOfNotNull(detail(primary), detail(secondary)).distinct().joinToString(" · ").ifBlank { null }
}
