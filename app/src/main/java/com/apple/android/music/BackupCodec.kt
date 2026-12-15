package com.apple.android.music

import org.json.JSONArray
import org.json.JSONObject

data class PreferredSourceEntry(val originalKey: String, val track: MusicTrack)

data class LibraryBackup(
    val favorites: List<MusicTrack>, val recent: List<MusicTrack>,
    val playlists: List<MusicCollection>, val searches: List<String>,
    val statistics: List<ListeningRecord> = emptyList(), val statsIncluded: Boolean = false,
    val preferredSources: List<PreferredSourceEntry> = emptyList(),
    val preferredIncluded: Boolean = false,
    val localPlaylists: List<LocalPlaylistSnapshot> = emptyList(), val localIncluded: Boolean = false,
    val personalization: PersonalizationBackup? = null,
)

/** LX's typed list export/import concept, using Nailong's existing native data model.
 * This format intentionally does not claim compatibility with LX's .lxmc backup files.
 */
internal object BackupCodec {
    const val MAX_BYTES = 32 * 1024 * 1024
    private const val TYPE = "nailong.music.library"
    private const val VERSION = 5
    private fun portable(song: MusicTrack): MusicTrack {
        // Local content:// grants belong to the original installation; never replay remote URLs
        // saved by another device. Preserve the SAF URI so the same installation can reuse its grant.
        val uri = song.playableUri.takeIf { it.startsWith("content://") }.orEmpty()
        val metadata = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
        // Only LX metadata used for future resolution, not typeUrl or arbitrary script credentials.
        val allowed = listOf("songmid", "songId", "strMediaMid", "albumMid", "albumId", "albumName",
            "hash", "audioId", "copyrightId", "name", "singer", "source", "types", "_types",
            "interval", "lrcUrl", "mrcUrl", "trcUrl", "img", "artistRefs", "contentId", "resourceType", "formatType", "albumAudioId")
        val clean = JSONObject()
        allowed.forEach { key -> if (metadata.has(key)) clean.put(key, metadata.get(key)) }
        return song.copy(playableUri = uri, extra = clean.toString())
    }

    fun tracksJson(tracks: List<MusicTrack>): JSONArray =
        JSONArray().apply { tracks.forEach { put(portable(it).toJson()) } }

    fun preferredJson(sources: List<PreferredSourceEntry>): JSONArray = JSONArray().apply {
        sources.take(2000).forEach { entry ->
            put(JSONObject().put("originalKey", entry.originalKey).put("track", portable(entry.track).toJson()))
        }
    }

    fun collectionsJson(collections: List<MusicCollection>): JSONArray = JSONArray().apply {
        collections.forEach { put(JSONObject().put("id", it.id).put("name", it.name)
            .put("kind", it.kind.name)
            .put("platform", it.platform.key).put("cover", it.cover).put("subtitle", it.subtitle).put("playCount", it.playCount ?: JSONObject.NULL)) }
    }

    fun encode(favorites: List<MusicTrack>, recent: List<MusicTrack>,
               playlists: List<MusicCollection>, searches: List<String>,
               statistics: List<ListeningRecord> = emptyList(),
               preferredSources: List<PreferredSourceEntry> = emptyList(), localPlaylists: List<LocalPlaylistSnapshot> = emptyList(),
                personalization: PersonalizationBackup? = null): String =
        JSONObject().put("type", TYPE).put("version", VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("favorites", tracksJson(favorites)).put("recent", tracksJson(recent))
            .put("playlists", collectionsJson(playlists)).put("searches", JSONArray(searches))
            .put("preferredSources", preferredJson(preferredSources))
            .put("localPlaylists", JSONArray().apply { localPlaylists.forEach { snapshot ->
                put(JSONObject().put("collection", collectionsJson(listOf(snapshot.collection)).getJSONObject(0))
                    .put("tracks", tracksJson(snapshot.songs)))
            } })
            .put("statistics", JSONArray().apply { statistics.forEach { r ->
                put(JSONObject().put("day", r.day).put("hour", r.hour)
                    .put("key", r.key).put("title", r.title).put("artist", r.artist)
                    .put("platform", r.platform).put("millis", r.millis).put("plays", r.plays))
            } }).apply { personalization?.let { put("personalization", BackupPersonalization.encode(it)) } }.toString()

    fun decode(text: String): LibraryBackup {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "备份文件过大" }
        val root = JSONObject(text.removePrefix("\uFEFF"))
        val version = root.getInt("version")
        require(root.getString("type") == TYPE && version in 1..VERSION) { "不支持的备份格式或版本" }
        fun list(key: String, max: Int): JSONArray = root.getJSONArray(key).also {
            require(it.length() <= max) { "$key 超出数量限制" }
        }
        fun platform(j: JSONObject): Platform = Platform.entries.firstOrNull {
            it.key == j.getString("platform")
        } ?: error("未知音乐平台")
        fun tracks(key: String, max: Int): List<MusicTrack> {
            val arr = list(key, max)
            return (0 until arr.length()).map { i ->
                val j = arr.getJSONObject(i)
                platform(j)
                val song = MusicTrack.fromJson(j)
                require(song.id.isNotBlank() && song.id.length <= 2048 &&
                    song.title.isNotBlank() && song.title.length <= 2048 && song.extra.length <= 65536) {
                    "歌曲数据无效"
                }
                require(song.duration >= 0) { "歌曲时长无效" }
                portable(song)
            }.distinctBy { it.platform.key + ":" + it.id }
        }
        val playlists = list("playlists", 10000)
        val collections = (0 until playlists.length()).map { i ->
            val j = playlists.getJSONObject(i)
            val id = j.getString("id")
            require(id.matches(Regex("[a-zA-Z0-9_-]{1,96}")) ||
                (platform(j) == Platform.KUGOU && PlaylistLinks.isMixedId(id))) { "歌单编号无效" }
            val name = j.getString("name")
            require(name.isNotBlank() && name.length <= 2048) { "歌单名称无效" }
            val kind = runCatching { CollectionKind.valueOf(j.optString("kind", CollectionKind.PLAYLIST.name)) }
                .getOrDefault(CollectionKind.PLAYLIST)
            MusicCollection(id, name, platform(j), kind,
                j.optString("cover"), j.optString("subtitle"), j.nonnegativeCount("playCount"))
        }.distinctBy { it.platform.key + ":" + it.id + ":" + it.kind }
        val searches = list("searches", 30)
        val words = (0 until searches.length()).map {
            searches.getString(it).also { word -> require(word.isNotBlank() && word.length <= 80) }
        }.distinct()
        val stats = if (version >= 2) {
            val arr = list("statistics", 120000)
            (0 until arr.length()).map { index ->
                val j = arr.getJSONObject(index)
                val date = j.getString("day")
                require(runCatching { java.time.LocalDate.parse(date) }.isSuccess) { "统计日期不正确" }
                val hour = j.getInt("hour")
                val duration = j.getLong("millis")
                val plays = j.getInt("plays")
                val key = j.getString("key")
                val platformKey = j.getString("platform")
                require(hour in 0..23 && duration in 0..86_400_000L && plays in 0..100_000 &&
                    key.length in 1..256 && Platform.entries.any { it.key == platformKey } &&
                    j.getString("title").length <= 200 && j.getString("artist").length <= 200) {
                    "听歌统计内容无效"
                }
                ListeningRecord(date, hour, key, j.getString("title"), j.getString("artist"),
                    platformKey, duration, plays)
            }.distinctBy { "${it.day}:${it.hour}:${it.key}" }
        } else emptyList()
        val preferred = if (version >= 3) {
            val arr = list("preferredSources", 2000)
            (0 until arr.length()).map { index ->
                val obj = arr.getJSONObject(index)
                val key = obj.getString("originalKey")
                require(key.matches(Regex("(tx|wy|kg|kw|mg|qs):[^\\s]{1,2048}"))) { "偏好音源歌曲编号无效" }
                val value = obj.getJSONObject("track")
                platform(value)
                val track = portable(MusicTrack.fromJson(value))
                require(track.id.isNotBlank() && track.title.length in 1..200 &&
                    track.artist.length in 1..200 && track.extra.length <= 65536) { "偏好音源数据无效" }
                require(!key.startsWith(track.platform.key + ":")) { "不能将同一平台登记为跨平台优选" }
                PreferredSourceEntry(key, track)
            }.distinctBy { it.originalKey }
        } else emptyList()
        val local = if (version >= 4) {
            val arr = list("localPlaylists", 200)
            var totalTracks = 0
            (0 until arr.length()).map { index ->
                val entry = arr.getJSONObject(index)
                val meta = entry.getJSONObject("collection")
                val id = meta.getString("id")
                require(id.matches(Regex("local-[a-f0-9-]{36}"))) { "本地歌单 ID 无效" }
                val name = meta.getString("name")
                require(name.length in 1..80)
                val collection = MusicCollection(id, name, platform(meta), CollectionKind.PLAYLIST,
                    meta.optString("cover"), "本地歌单 · 歌曲信息快照")
                val rows = entry.getJSONArray("tracks")
                require(rows.length() <= 10_000)
                totalTracks += rows.length()
                require(totalTracks <= 50_000) { "本地歌单歌曲过多" }
                val songs = (0 until rows.length()).map { n ->
                    val value = rows.getJSONObject(n)
                    platform(value)
                    val song = MusicTrack.fromJson(value)
                    require(song.id.length in 1..2048 && song.title.length in 1..2048 &&
                        song.extra.length <= 65536 && song.duration >= 0)
                    portable(song)
                }.distinctBy { "${it.platform.key}:${it.id}" }
                LocalPlaylistSnapshot(collection, songs)
            }.also { require(it.map { x -> x.collection.id }.distinct().size == it.size) }
        } else emptyList()
        val personalization = if (version >= 5 && root.has("personalization"))
            BackupPersonalization.decode(root.getJSONObject("personalization")) else null
        return LibraryBackup(tracks("favorites", 10000), tracks("recent", 100), collections, words,
             stats, version >= 2, preferred, version >= 3, local, version >= 4, personalization)
    }
}
