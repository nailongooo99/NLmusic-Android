package com.apple.android.music

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.LruCache
import org.json.JSONObject

data class LocalPlaylistSnapshot(val collection: MusicCollection, val songs: List<MusicTrack>)

internal class LocalPlaylistStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "nailong_local_playlists.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE playlists(id TEXT PRIMARY KEY, name TEXT NOT NULL, platform TEXT NOT NULL, cover TEXT NOT NULL)")
        db.execSQL("CREATE TABLE songs(playlist_id TEXT NOT NULL, ordinal INTEGER NOT NULL, song_key TEXT NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(playlist_id,song_key))")
        db.execSQL("CREATE INDEX songs_order ON songs(playlist_id,ordinal)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    private fun key(song: MusicTrack) = "${song.platform.key}:${song.id}"

    // LX keeps decoded user-list metadata available in memory. Bound the cache by the
    // number of tracks so a few large imported snapshots cannot retain unbounded data.
    private val backupChanges = java.util.concurrent.atomic.AtomicLong()
    internal fun backupRevision(): Long = backupChanges.get()
    private val recentSongs = object : LruCache<String, List<MusicTrack>>(12_000) {
        override fun sizeOf(key: String, value: List<MusicTrack>) = value.size.coerceAtLeast(1)
    }

    @Synchronized fun collections(): List<MusicCollection> =
        readableDatabase.rawQuery("SELECT id,name,platform,cover FROM playlists ORDER BY rowid DESC", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val platform = Platform.entries.firstOrNull { it.key == cursor.getString(2) } ?: continue
                    add(MusicCollection(cursor.getString(0), cursor.getString(1), platform, CollectionKind.PLAYLIST,
                        cursor.getString(3), "本地歌单 · 歌曲信息快照"))
                }
            }
        }

    @Synchronized fun songs(id: String): List<MusicTrack> {
        recentSongs.get(id)?.let { return it }
        return readableDatabase.rawQuery("SELECT payload FROM songs WHERE playlist_id=? ORDER BY ordinal", arrayOf(id)).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    runCatching { MusicTrack.fromJson(JSONObject(cursor.getString(0))) }.getOrNull()?.let { add(it) }
                }
            }
        }.also { recentSongs.put(id, it) }
    }

    @Synchronized fun save(collection: MusicCollection, tracks: List<MusicTrack>) {
        require(collection.id.matches(Regex("local-[a-f0-9-]{36}")) && collection.kind == CollectionKind.PLAYLIST)
        val db = writableDatabase
        db.beginTransaction()
        val stored = try {
            write(db, collection, tracks).also { db.setTransactionSuccessful() }
        } finally { db.endTransaction() }
        recentSongs.put(collection.id, stored)
        backupChanges.incrementAndGet()
    }

    private fun write(db: SQLiteDatabase, collection: MusicCollection, tracks: List<MusicTrack>): List<MusicTrack> {
        check(db.insertWithOnConflict("playlists", null, ContentValues().apply {
            put("id", collection.id); put("name", collection.name); put("platform", collection.platform.key); put("cover", collection.cover)
        }, SQLiteDatabase.CONFLICT_REPLACE) != -1L) { "本地歌单保存失败" }
        return writeSongs(db, collection.id, tracks)
    }

    private fun writeSongs(db: SQLiteDatabase, id: String, tracks: List<MusicTrack>): List<MusicTrack> {
        db.delete("songs", "playlist_id=?", arrayOf(id))
        return tracks.asSequence().distinctBy(::key).take(10_000).mapIndexed { index, song ->
            val stable = if (song.playableUri.startsWith("content://")) song else song.copy(playableUri = "")
            db.insertOrThrow("songs", null, ContentValues().apply {
                put("playlist_id", id); put("ordinal", index); put("song_key", key(song))
                put("payload", stable.toJson().toString())
            })
            stable
        }.toList()
    }

    @Synchronized fun mergeDuplicates(snapshots: List<LocalPlaylistSnapshot>,
                                        replacements: Map<String, MusicTrack>): Int {
        var skipped = 0
        val updated = mutableListOf<String>()
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (snapshot in snapshots) {
                if (snapshot.songs.none { it.libraryKey in replacements }) continue
                val id = snapshot.collection.id
                if (songs(id) != snapshot.songs) {
                    skipped++
                    continue
                }
                writeSongs(db, id, snapshot.songs.map { replacements[it.libraryKey] ?: it })
                updated += id
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        updated.forEach { recentSongs.remove(it) }
        if (updated.isNotEmpty()) backupChanges.incrementAndGet()
        return skipped
    }

    @Synchronized fun delete(id: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("songs", "playlist_id=?", arrayOf(id))
            db.delete("playlists", "id=?", arrayOf(id))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        recentSongs.remove(id)
        backupChanges.incrementAndGet()
    }

    @Synchronized fun snapshots(): List<LocalPlaylistSnapshot> =
        collections().map { LocalPlaylistSnapshot(it, songs(it.id)) }

    @Synchronized fun replaceAll(values: List<LocalPlaylistSnapshot>, persistOtherData: () -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("songs", null, null)
            db.delete("playlists", null, null)
            values.forEach { write(db, it.collection, it.songs) }
            persistOtherData()
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        recentSongs.evictAll()
        backupChanges.incrementAndGet()
    }
}
