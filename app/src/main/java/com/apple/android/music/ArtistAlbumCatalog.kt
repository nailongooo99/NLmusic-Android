package com.apple.android.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject

internal data class ArtistReference(val name: String, val id: String = "")
internal data class AlbumReference(val id: String, val name: String, val platform: Platform,
    val cover: String = "", val artist: String = "")
internal data class ArtistProfileData(val name: String, val cover: String = "", val intro: String = "",
    val songs: Long? = null, val albums: Long? = null, val fans: Long? = null, val facts: String = "")
internal data class AlbumPageData(val album: AlbumReference, val intro: String, val songs: List<MusicTrack>,
    val complete: Boolean, val note: String = "")

internal fun artistReferences(song: MusicTrack): List<ArtistReference> {
    val refs = runCatching { JSONObject(song.extra).optJSONArray("artistRefs") }.getOrNull()
    val structured = refs.objectsList().mapNotNull { item ->
        item.optString("name").takeIf(String::isNotBlank)?.let { ArtistReference(it, item.optString("id")) }
    }.distinctBy { it.name }
    if (structured.isNotEmpty()) return structured
    return song.artist.split(Regex("[、,，/＆&;；|]+")).map(String::trim)
        .filter(String::isNotBlank).distinct().map { ArtistReference(it) }
}
internal fun MusicTrack.albumReference(): AlbumReference? {
    val data = runCatching { JSONObject(extra) }.getOrDefault(JSONObject())
    val id = data.optString("albumId").takeIf { it.isNotBlank() && it != "null" } ?: return null
    val name = albumName.takeIf(String::isNotBlank) ?: return null
    return AlbumReference(id, name, platform, cover, artist)
}
private fun JSONArray?.objectsList(): List<JSONObject> = if (this == null) emptyList() else
    (0 until length()).mapNotNull { optJSONObject(it) }
private fun JSONObject.obj(key: String) = optJSONObject(key) ?: JSONObject()
private fun JSONObject.rows(key: String) = optJSONArray(key).objectsList()
private fun String.cleanDetail() = replace(Regex("<[^>]*>"), " ").trim().take(16000)

/** Catalog-only adaptation of myMusic's ArtistAlbum models and public NetEase/QQ
 * detail endpoints. Other platforms use existing search results, never fabricated totals. */
internal object ArtistAlbumCatalog {
    fun supportsArtist(platform: Platform, ref: ArtistReference): Boolean = when (platform) {
        Platform.NETEASE -> ref.id.matches(Regex("[0-9]{1,20}"))
        Platform.QQ -> ref.id.matches(Regex("[a-zA-Z0-9]{1,40}"))
        else -> ExtendedArtistAlbumCatalog.supportsArtist(platform, ref)
    }
    fun completeArtistSongs(platform: Platform, ref: ArtistReference): Boolean = when (platform) {
        Platform.NETEASE, Platform.QQ -> supportsArtist(platform, ref)
        else -> ExtendedArtistAlbumCatalog.completeArtistSongs(platform, ref)
    }
    private fun netease(path: String): JSONObject = MusicApi.get("https://music.163.com$path").also {
        require(it.optInt("code", -1) == 200) { "网易云资料接口未返回成功状态" }
    }
    private fun weapi(path: String, params: JSONObject): JSONObject = JSONObject(MusicCatalogAdapters.requestBytes(
        "https://music.163.com$path", "POST", MusicSignatures.neteaseWeapi(params),
        mapOf("Content-Type" to "application/x-www-form-urlencoded", "Referer" to "https://music.163.com/")
    ).toString(Charsets.UTF_8)).also { require(it.optInt("code", -1) == 200) { "网易云资料暂不可用" } }
    private fun qqCall(vararg calls: Pair<String, JSONObject>): JSONObject {
        val payload = JSONObject().put("comm", JSONObject().put("ct", 24).put("cv", 0))
        calls.forEach { (key, value) -> payload.put(key, value) }
        return JSONObject(MusicCatalogAdapters.requestBytes("https://u.y.qq.com/cgi-bin/musicu.fcg", "POST", payload.toString(),
            mapOf("Referer" to "https://y.qq.com/", "Content-Type" to "application/json")).toString(Charsets.UTF_8))
    }
    private fun call(module: String, method: String, params: JSONObject) = JSONObject().put("module", module).put("method", method).put("param", params)
    private fun data(response: JSONObject, key: String): JSONObject = response.obj(key).let {
        require(it.optInt("code", -1) == 0) { "QQ音乐资料暂不可用" }; it.obj("data")
    }
    private fun qqSingerSongs(id: String, offset: Int, limit: Int) = call("musichall.song_list_server", "GetSingerSongList",
        JSONObject().put("singerMid", id).put("order", 1).put("begin", offset).put("num", limit))
    private fun qqSingerAlbums(id: String, offset: Int, limit: Int) = call("music.musichallAlbum.AlbumListServer", "GetAlbumList",
        JSONObject().put("singerMid", id).put("order", 0).put("begin", offset).put("num", limit).put("songNumTag", 1).put("singerID", 0))
    private fun qqCover(id: String) = "https://y.gtimg.cn/music/photo_new/T002R300x300M000$id.jpg"
    private fun qqRows(root: JSONObject) = root.rows("songList").mapNotNull { MusicCatalogAdapters.qqTrack(it.obj("songInfo")) }
    suspend fun profile(platform: Platform, ref: ArtistReference): ArtistProfileData? {
        if (platform !in setOf(Platform.NETEASE, Platform.QQ))
            return ExtendedArtistAlbumCatalog.profile(platform, ref)
        return runInterruptible(Dispatchers.IO) {
        if (!supportsArtist(platform, ref)) return@runInterruptible null
        when (platform) {
            Platform.NETEASE -> {
                val artist = netease("/api/v1/artist/${ref.id}").obj("artist")
                require(artist.optString("name").isNotBlank())
                val fans = runCatching { netease("/api/artist/follow/count/get?id=${ref.id}").obj("data").nonnegativeCount("fansCnt") }.getOrNull()
                val facts = runCatching { netease("/api/artist/head/info/get?id=${ref.id}").obj("data").obj("identify").optString("imageDesc") }.getOrDefault("")
                ArtistProfileData(artist.optString("name"), artist.optString("picUrl").ifBlank { artist.optString("img1v1Url") },
                    artist.optString("briefDesc").cleanDetail(), artist.nonnegativeCount("musicSize"), artist.nonnegativeCount("albumSize"), fans, facts)
            }
            Platform.QQ -> {
                val root = qqCall("detail" to call("music.musichallSinger.SingerInfoInter", "GetSingerDetail",
                    JSONObject().put("singer_mids", JSONArray().put(ref.id)).put("ex_singer", 1).put("wiki_singer", 1).put("pic", 1)),
                    "songs" to qqSingerSongs(ref.id, 0, 1), "albums" to qqSingerAlbums(ref.id, 0, 1),
                    "fans" to call("Concern.ConcernSystemServer", "cgi_qry_concern_num", JSONObject().put("vec_userinfo", JSONArray().put(JSONObject().put("usertype", 1).put("userid", ref.id))).put("opertype", 6).put("encrypt_singerid", 1)))
                val singer = data(root, "detail").rows("singerList").firstOrNull() ?: error("歌手资料为空")
                val basic = singer.obj("basicInfo"); val ex = singer.obj("exInfo")
                val fans = root.obj("fans").obj("data").obj("mapSingerNum").obj(ref.id).nonnegativeCount("userFansnum")
                ArtistProfileData(basic.optString("name").ifBlank { ref.name }, "https://y.gtimg.cn/music/photo_new/T001R500x500M000${ref.id}.jpg",
                    ex.optString("desc").cleanDetail(), root.obj("songs").obj("data").nonnegativeCount("totalNum"),
                    root.obj("albums").obj("data").nonnegativeCount("total"), fans,
                    listOf(ex.optString("foreignName"), ex.optString("birthday")).filter(String::isNotBlank).joinToString(" · "))
            }
            else -> null
        }
        }
    }
    suspend fun songs(platform: Platform, ref: ArtistReference, page: Int): ResultPage<MusicTrack> {
        if (!completeArtistSongs(platform, ref)) {
            val result = MusicApi.search(platform, ref.name, page)
            return result.copy(items = result.items.filter { song -> artistReferences(song).any { it.name.equals(ref.name, true) } })
        }
        if (platform !in setOf(Platform.NETEASE, Platform.QQ)) return ExtendedArtistAlbumCatalog.songs(platform, ref, page)
        return runInterruptible(Dispatchers.IO) {
            val offset = (page - 1) * 100
            when (platform) {
                Platform.NETEASE -> {
                    val response = weapi("/weapi/v1/artist/songs", JSONObject().put("id", ref.id).put("limit", 100).put("offset", offset).put("csrf_token", ""))
                    val rows = response.rows("songs"); val songs = rows.mapNotNull(MusicCatalogAdapters::wyTrack)
                    require(rows.size == songs.size) { "歌手曲目数据不完整" }
                    ResultPage(songs, page = page, hasMore = response.optBoolean("more"), total = response.optInt("total"))
                }
                Platform.QQ -> {
                    val response = data(qqCall("singer" to qqSingerSongs(ref.id, offset, 100)), "singer")
                    val songs = qqRows(response); val total = response.optInt("totalNum")
                    require(songs.size == response.rows("songList").size) { "歌手曲目数据不完整" }
                    ResultPage(songs, page = page, hasMore = if (total > 0) offset + songs.size < total else songs.size == 100, total = total)
                }
                else -> error("不支持该歌手资料接口")
            }
        }
    }
    suspend fun albums(platform: Platform, ref: ArtistReference, page: Int): ResultPage<AlbumReference> {
        if (platform !in setOf(Platform.NETEASE, Platform.QQ))
            return if (supportsArtist(platform, ref)) ExtendedArtistAlbumCatalog.albums(platform, ref, page) else ResultPage(emptyList())
        return runInterruptible(Dispatchers.IO) {
        if (!supportsArtist(platform, ref)) return@runInterruptible ResultPage(emptyList())
        val offset = (page - 1) * 50
        val root = if (platform == Platform.NETEASE) netease("/api/artist/albums/${ref.id}?offset=$offset&limit=50&total=true")
            else data(qqCall("albums" to qqSingerAlbums(ref.id, offset, 50)), "albums")
        val rows = root.rows(if (platform == Platform.NETEASE) "hotAlbums" else "albumList")
        val items = rows.mapNotNull { item ->
            val id = item.optString(if (platform == Platform.NETEASE) "id" else "albumMid"); val name = item.optString(if (platform == Platform.NETEASE) "name" else "albumName")
            if (id.isBlank() || name.isBlank()) null else AlbumReference(id, name, platform,
                if (platform == Platform.NETEASE) item.optString("picUrl") else qqCover(id), ref.name)
        }
        val total = if (platform == Platform.NETEASE) root.obj("artist").optInt("albumSize") else root.optInt("total")
        ResultPage(items, page = page, hasMore = if (platform == Platform.NETEASE) root.optBoolean("more") else if (total > 0) offset + rows.size < total else rows.size == 50, total = total)
    }
    }
    suspend fun album(ref: AlbumReference): AlbumPageData {
        if (ref.platform in setOf(Platform.KUGOU, Platform.KUWO, Platform.MIGU, Platform.QISHUI) && ref.id.matches(Regex("[0-9]{1,25}")))
            return ExtendedArtistAlbumCatalog.album(ref)
        if (ref.platform == Platform.NETEASE && ref.id.matches(Regex("[0-9]{1,20}"))) return runInterruptible(Dispatchers.IO) {
            val root = weapi("/weapi/v1/album/${ref.id}", JSONObject().put("csrf_token", "")); val info = root.obj("album")
            require(info.optString("id") == ref.id) { "专辑 ID 不匹配" }
            val songs = root.rows("songs").mapNotNull(MusicCatalogAdapters::wyTrack)
            val complete = songs.size == root.rows("songs").size && songs.size >= info.optInt("size", songs.size)
            AlbumPageData(ref.copy(name = info.optString("name").ifBlank { ref.name }, cover = info.optString("picUrl").ifBlank { ref.cover }),
                info.optString("description").ifBlank { info.optString("briefDesc") }.cleanDetail(), songs, complete)
        }
        if (ref.platform == Platform.QQ && ref.id.matches(Regex("[a-zA-Z0-9]{1,40}"))) return runInterruptible(Dispatchers.IO) {
            val root = data(qqCall("album" to call("music.musichallAlbum.AlbumInfoServer", "GetAlbumDetail", JSONObject().put("albumMid", ref.id))), "album"); val info = root.obj("basicInfo")
            require(info.optString("albumMid", ref.id) == ref.id && info.optString("albumName").isNotBlank()) { "专辑资料不匹配" }
            val songs = linkedMapOf<String, MusicTrack>(); var complete = false
            for (page in 0 until 100) {
                val result = data(qqCall("album" to call("music.musichallAlbum.AlbumSongList", "GetAlbumSongList", JSONObject().put("albumMid", ref.id).put("begin", page * 100).put("num", 100).put("order", 2))), "album")
                val rows = result.rows("songList"); val items = qqRows(result); val total = result.optInt("totalNum")
                val before = songs.size; items.forEach { songs[it.libraryKey] = it }
                if (items.size != rows.size) break
                if (total > 0 && songs.size >= total || total == 0 && rows.size < 100) { complete = true; break }
                if (songs.size == before) break
            }
            AlbumPageData(ref.copy(name = info.optString("albumName"), cover = qqCover(ref.id)), info.optString("desc").cleanDetail(), songs.values.toList(), complete)
        }
        val found = MusicApi.search(ref.platform, "${ref.name} ${ref.artist}", 1).items.filter { it.albumReference()?.id == ref.id }
        return AlbumPageData(ref, "", found, false, "当前平台专辑详情接口尚未接入，仅显示专辑 ID 一致的搜索曲目。")
    }
}
