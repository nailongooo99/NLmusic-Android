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
        PlaylistSort.ADDED_NEW -> return songs.sortedByDescending { added[it.libraryKey] ?: 0L }
        PlaylistSort.ADDED_OLD -> return songs.sortedBy { added[it.libraryKey] ?: 0L }
        PlaylistSort.PLAYS -> return songs.sortedByDescending { plays[it.libraryKey] ?: 0 }
        PlaylistSort.DURATION_LONG -> return songs.sortedByDescending { it.duration }
        PlaylistSort.DURATION_SHORT -> return songs.sortedBy { it.duration }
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
