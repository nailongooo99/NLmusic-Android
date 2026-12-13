package com.apple.android.music

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** Catalog adaptation of myMusic KugouProvider, KuwoProvider, MiguProvider and SodaArtistApi.
 * Do not send spoofed IP headers or downgrade HTTPS to HTTP on endpoint failure. */
internal object ExtendedArtistAlbumCatalog {
    private fun JSONObject.obj(key: String) = optJSONObject(key) ?: JSONObject()
    private fun JSONObject.rows(vararg keys: String): List<JSONObject> {
        val arr = keys.firstNotNullOfOrNull { optJSONArray(it) } ?: error("平台未返回目录数组")
        return (0 until arr.length()).map { arr.optJSONObject(it) ?: error("目录条目格式无效") }
    }
    private fun JSONObject.text(vararg keys: String) = keys.firstNotNullOfOrNull { key ->
        optString(key).takeIf { it.isNotBlank() && it != "null" }
    }.orEmpty()
    private fun clean(value: String) = value.replace(Regex("<[^>]*>"), " ").trim().take(16000)
    private fun image(value: String) = MusicApi.artworkUrl(value.replace("{size}", "240"))
    private fun JSONObject.total(vararg keys: String): Int? = nonnegativeCount(*keys)?.takeIf { it <= Int.MAX_VALUE }?.toInt()
    private fun id(value: String): String = value.also { require(it.matches(Regex("[0-9]{1,25}")) && it.any { c -> c != '0' }) }
    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
    private fun request(url: String, vararg params: Pair<String, Any>): JSONObject {
        val query = params.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v.toString())}" }
        val raw = MusicCatalogAdapters.requestBytes("$url?$query").toString(Charsets.UTF_8)
        // Android JSONTokener accepts the legacy Kuwo single-quoted object syntax.
        // For Kugou tagged metadata, isolate the outer object without changing its strings.
        val begin = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        require(begin >= 0 && end >= begin) { "目录响应不是 JSON" }
        return JSONObject(raw.substring(begin, end + 1))
    }
    private fun kg(path: String, vararg params: Pair<String, Any>) =
        request("https://mobilecdn.kugou.com/api/v3/$path", *params).let { root ->
            require(root.optInt("status", -1) == 1 && root.optInt("errcode", -1) == 0) { "酷狗目录接口暂不可用" }
            root.optJSONObject("data") ?: error("酷狗缺少目录数据")
        }
    private fun kw(vararg params: Pair<String, Any>) =
        request("https://search.kuwo.cn/r.s", *params, "encoding" to "utf8")
    private fun mg(path: String, vararg params: Pair<String, Any>) =
        request(path, *params).also {
            require(it.text("code") in setOf("", "000000")) { "咪咕目录接口暂不可用" }
        }
    private fun facts(obj: JSONObject, vararg fields: Pair<String, String>) = fields.mapNotNull { (label, key) ->
        obj.text(key).takeIf(String::isNotBlank)?.let { "$label：${clean(it)}" }
    }.joinToString("\n")
    private fun pageMore(total: Int?, page: Int, size: Int, count: Int): Boolean {
        require(page >= 1 && count <= size)
        val received = (page - 1L) * size + count
        if (total != null && received < total) {
            require(count == size) { "平台提前结束分页" }
            return true
        }
        return total == null && count == size
    }
    fun supportsArtist(platform: Platform, ref: ArtistReference) = platform in setOf(Platform.KUGOU, Platform.KUWO, Platform.QISHUI) &&
        ref.id.matches(Regex("[0-9]{1,25}")) && ref.id.any { it != '0' }

    suspend fun profile(platform: Platform, ref: ArtistReference): ArtistProfileData? = runInterruptible(Dispatchers.IO) {
        if (!supportsArtist(platform, ref)) return@runInterruptible null
        val identifier = id(ref.id)
        when (platform) {
            Platform.KUGOU -> {
                val info = kg("singer/info", "singerid" to identifier, "with_res_tag" to 1)
                require(info.text("singername").isNotBlank())
                require(info.text("singerid").let { it.isBlank() || it == identifier })
                ArtistProfileData(info.text("singername"), image(info.text("imgurl")),
                    clean(info.text("profile", "intro", "mix_intro")), info.nonnegativeCount("songcount"),
                    info.nonnegativeCount("albumcount"), info.nonnegativeCount("fanscount", "fans_count"),
                    facts(info, "别名" to "alias", "MV 数" to "mvcount"))
            }
            Platform.KUWO -> {
                val info = kw("stype" to "artistinfo", "artistid" to identifier)
                require(info.text("name").isNotBlank())
                require(info.text("id").let { it.isBlank() || it == identifier })
                val rawAvatar = info.text("hts_pic", "pic")
                val avatar = if (rawAvatar.startsWith("http")) rawAvatar
                    else if (rawAvatar.isNotBlank()) "https://img1.kuwo.cn/star/starheads/${rawAvatar.trimStart('/')}" else ""
                ArtistProfileData(info.text("name"), image(avatar),
                    clean(info.text("info", "desc")), info.nonnegativeCount("musicnum"),
                    info.nonnegativeCount("albumnum"), info.nonnegativeCount("fansnum"),
                    facts(info, "性别" to "gender", "生日" to "birthday", "星座" to "constellation",
                        "出生地" to "birthplace", "国家/地区" to "country", "语种" to "language",
                        "身高" to "tall", "体重" to "weight"))
            }
            Platform.QISHUI -> QishuiProvider.artistProfile(identifier)
            else -> null
        }
    }

    /** Only an ID-addressed catalogue can qualify for full-library collection.
     * The supplied Kuwo implementation is a name search, not a complete catalogue. */
    fun completeArtistSongs(platform: Platform, ref: ArtistReference) =
        supportsArtist(platform, ref) && platform in setOf(Platform.KUGOU, Platform.QISHUI)

    suspend fun songs(platform: Platform, ref: ArtistReference, page: Int): ResultPage<MusicTrack> =
        runInterruptible(Dispatchers.IO) {
            require(page in 1..100)
            when (platform) {
                Platform.KUGOU -> {
                    val data = kg("singer/song", "singerid" to id(ref.id), "page" to page, "pagesize" to 100,
                        "sorttype" to 2, "version" to 9108, "identity" to 3, "plat" to 0, "area_code" to 1)
                    val rows = data.rows("info")
                    val songs = rows.map { row -> kgSong(row) ?: error("酷狗曲目缺少必要标识") }
                    val total = data.total("total")
                    ResultPage(songs, page = page, total = total ?: 0, hasMore = pageMore(total, page, 100, rows.size))
                }
                Platform.QISHUI -> QishuiProvider.artistSongs(id(ref.id), page)
                else -> error("当前平台没有按歌手 ID 读取全部曲目的接口")
            }
        }

    suspend fun albums(platform: Platform, ref: ArtistReference, page: Int): ResultPage<AlbumReference> =
        runInterruptible(Dispatchers.IO) {
            require(page in 1..100)
            val identifier = id(ref.id)
            if (platform == Platform.QISHUI) return@runInterruptible QishuiProvider.artistAlbums(identifier, page)
            val size = 50
            val data = when (platform) {
                Platform.KUGOU -> kg("singer/album", "singerid" to identifier, "page" to page, "pagesize" to size, "with_res_tag" to 1)
                Platform.KUWO -> kw("stype" to "albumlist", "artistid" to identifier, "pn" to page - 1, "rn" to size, "sortby" to 1)
                else -> return@runInterruptible ResultPage(emptyList())
            }
            val rows = data.rows(if (platform == Platform.KUGOU) "info" else "albumlist")
            val total = data.total("total")
            val albums = rows.map { row ->
                val albumId = id(row.text("albumid", "id"))
                val name = row.text("albumname", "name")
                require(name.isNotBlank()) { "专辑名称缺失" }
                AlbumReference(albumId, name, platform, image(row.text("imgurl", "hts_img", "img")), row.text("singername", "artist").ifBlank { ref.name })
            }
            ResultPage(albums, page = page, total = total ?: 0, hasMore = pageMore(total, page, size, rows.size))
        }

    private fun kgSong(row: JSONObject): MusicTrack? {
        // Preserve the normal file hash, not the album ID or a different-quality hash.
        val hash = row.text("hash", "FileHash")
        if (hash.matches(Regex("[0-9a-fA-F]{32}")) && row.text("hash", "FileHash").isBlank()) row.put("hash", hash)
        val cover = row.obj("trans_param").text("union_cover")
        if (row.text("imgurl").isBlank() && cover.isNotBlank()) row.put("imgurl", cover)
        return MusicCatalogAdapters.kgTrack(row)
    }
    private fun decorate(song: MusicTrack, album: AlbumReference): MusicTrack {
        val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
        extra.put("albumId", album.id).put("albumName", album.name)
        return song.copy(cover = song.cover.ifBlank { album.cover }, extra = extra.toString())
    }
    private fun albumInfo(ref: AlbumReference, info: JSONObject): AlbumReference {
        require(info.text("albumid", "albumId", "id").let { it.isBlank() || it == ref.id }) { "专辑 ID 不匹配" }
        val name = info.text("albumname", "name", "title")
        require(name.isNotBlank()) { "专辑标题缺失" }
        val cover = info.text("imgurl", "hts_img", "img").ifBlank {
            info.optJSONArray("imgItems")?.optJSONObject(0)?.text("img", "url").orEmpty()
        }
        return ref.copy(name = name, cover = image(cover).ifBlank { ref.cover },
            artist = info.text("singername", "artist", "singer").ifBlank { ref.artist })
    }

    suspend fun album(ref: AlbumReference): AlbumPageData = runInterruptible(Dispatchers.IO) {
        val identifier = id(ref.id)
        if (ref.platform == Platform.QISHUI) return@runInterruptible QishuiProvider.albumDetails(ref)
        val size = 50
        val songs = linkedMapOf<String, MusicTrack>()
        var album = ref
        var description = ""
        var expected: Int? = null
        var complete = false
        for (page in 1..100) {
            val data: JSONObject
            val rows: List<JSONObject>
            when (ref.platform) {
                Platform.KUGOU -> {
                    if (page == 1) {
                        val info = kg("album/info", "albumid" to identifier, "version" to 9108, "area_code" to 1)
                        album = albumInfo(ref, info); description = clean(info.text("intro"))
                        expected = info.total("songcount")
                    }
                    data = kg("album/song", "albumid" to identifier, "page" to page, "pagesize" to size,
                        "version" to 9108, "area_code" to 1)
                    rows = data.rows("info")
                    expected = maxOf(expected ?: 0, data.total("total") ?: 0).takeIf { it > 0 } ?: expected
                }
                Platform.KUWO -> {
                    data = kw("stype" to "albuminfo", "albumid" to identifier, "pn" to page - 1, "rn" to size, "sortby" to 0)
                    if (page == 1) {
                        album = albumInfo(ref, data); description = clean(data.text("info"))
                    }
                    rows = data.rows("musiclist")
                    expected = maxOf(expected ?: 0, data.total("songnum") ?: 0).takeIf { it > 0 } ?: expected
                }
                Platform.MIGU -> {
                    if (page == 1) {
                        val infoRoot = mg("https://c.musicapp.migu.cn/MIGUM2.0/v1.0/content/resourceinfo.do",
                            "needSimple" to "00", "resourceType" to "2003", "resourceId" to identifier)
                        val info = infoRoot.rows("resource").firstOrNull() ?: error("咪咕专辑资料为空")
                        album = albumInfo(ref, info); description = clean(info.text("summary"))
                        expected = info.total("totalCount")
                    }
                    data = mg("https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/queryAlbumSong",
                        "albumId" to identifier, "pageNo" to page, "pageSize" to size).obj("data")
                    rows = data.rows("songList")
                    expected = maxOf(expected ?: 0, data.total("totalCount") ?: 0).takeIf { it > 0 } ?: expected
                }
                else -> error("不支持该专辑平台")
            }
            val before = songs.size
            val mapped = rows.mapNotNull { row ->
                when (ref.platform) {
                    Platform.KUGOU -> kgSong(row)
                    Platform.KUWO -> MusicCatalogAdapters.kwTrack(row)
                    Platform.MIGU -> MusicCatalogAdapters.mgTrack(row)
                    else -> null
                }
            }
            mapped.forEach { song -> songs[ song.libraryKey ] = decorate(song, album) }
            if (mapped.size != rows.size || (rows.isNotEmpty() && before == songs.size)) break
            if (expected?.let { songs.size >= it } ?: (rows.size < size)) {
                complete = true; break
            }
            if (rows.size < size || rows.isEmpty()) break
        }
        AlbumPageData(album, description, songs.values.toList(), complete,
            if (complete) "" else "平台曲目分页不完整；只能保存已加载曲目。")
    }
}
