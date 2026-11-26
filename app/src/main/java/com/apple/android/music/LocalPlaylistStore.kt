package com.apple.android.music

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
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

    @Synchronized fun songs(id: String): List<MusicTrack> =
        readableDatabase.rawQuery("SELECT payload FROM songs WHERE playlist_id=? ORDER BY ordinal", arrayOf(id)).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    runCatching { MusicTrack.fromJson(JSONObject(cursor.getString(0))) }.getOrNull()?.let { add(it) }
                }
            }
        }

    @Synchronized fun save(collection: MusicCollection, tracks: List<MusicTrack>) {
        require(collection.id.matches(Regex("local-[a-f0-9-]{36}")) && collection.kind == CollectionKind.PLAYLIST)
        val db = writableDatabase
        db.beginTransaction()
        try {
            write(db, collection, tracks)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun write(db: SQLiteDatabase, collection: MusicCollection, tracks: List<MusicTrack>) {
        check(db.insertWithOnConflict("playlists", null, ContentValues().apply {
            put("id", collection.id); put("name", collection.name); put("platform", collection.platform.key); put("cover", collection.cover)
        }, SQLiteDatabase.CONFLICT_REPLACE) != -1L) { "本地歌单保存失败" }
        db.delete("songs", "playlist_id=?", arrayOf(collection.id))
        tracks.distinctBy(::key).take(10_000).forEachIndexed { index, song ->
            val stable = if (song.playableUri.startsWith("content://")) song else song.copy(playableUri = "")
            db.insertOrThrow("songs", null, ContentValues().apply {
                put("playlist_id", collection.id); put("ordinal", index); put("song_key", key(song))
                put("payload", stable.toJson().toString())
            })
        }
    }

    @Synchronized fun delete(id: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("songs", "playlist_id=?", arrayOf(id))
            db.delete("playlists", "id=?", arrayOf(id))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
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
    }
}
