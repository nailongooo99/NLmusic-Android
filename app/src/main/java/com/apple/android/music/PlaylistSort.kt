package com.apple.android.music

import java.text.Collator
import java.util.Locale

internal enum class PlaylistSort(val label: String) {
    DEFAULT("默认"), TITLE_ASC("歌名 A-Z"), TITLE_DESC("歌名 Z-A"),
    ARTIST_ASC("歌手名 A-Z"), ARTIST_DESC("歌手名 Z-A")
}
internal fun sortPlaylist(songs: List<MusicTrack>, sort: PlaylistSort): List<MusicTrack> {
    if (sort == PlaylistSort.DEFAULT) return songs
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
