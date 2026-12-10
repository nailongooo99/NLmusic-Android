package com.apple.android.music

/** A bounded process-local snapshot prevents re-entering the brush page from
 * replacing the queue or restarting an already selected track. Main-thread only. */
internal class BrushFeedMemory {
    private data class Entry(val result: ResultPage<MusicTrack>, val selected: String?,
                             val session: QishuiFeedSession?)
    private val entries = LinkedHashMap<String, Entry>(8, .75f, true)
    fun feed(key: String): ResultPage<MusicTrack>? = entries[key]?.result
    fun selected(key: String): String? = entries[key]?.selected
    fun session(key: String): QishuiFeedSession? = entries[key]?.session
    fun save(key: String, result: ResultPage<MusicTrack>, session: QishuiFeedSession? = entries[key]?.session) {
        if (result.items.isEmpty()) return
        entries[key] = Entry(result, entries[key]?.selected, session)
        while (entries.size > 6) entries.remove(entries.keys.first())
    }
    fun select(key: String, track: MusicTrack) {
        entries[key]?.let { entries[key] = it.copy(selected = track.libraryKey) }
    }
    fun clear() = entries.clear()
}
