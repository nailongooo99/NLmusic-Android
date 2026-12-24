package com.apple.android.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom

/**
 * Metadata adapters transcribed from the five musicSdk providers in the supplied LX Mobile ZIP.
 * Endpoints are third-party/private and MUST be checked on a real network before release.
 * URLs here are for metadata; a play URL must come from an enabled LX UserApi music source.
 */
internal object MusicCatalogAdapters {
    private const val MAX_RESPONSE = 3 * 1024 * 1024
    private const val DETAIL_PAGE_SIZE = 100
    private val rng = SecureRandom()
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun JSONObject.obj(k: String): JSONObject = optJSONObject(k) ?: JSONObject()
    private fun JSONObject.arr(k: String): JSONArray = optJSONArray(k) ?: JSONArray()
    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.text(vararg keys: String): String {
        for (key in keys) {
            val v = optString(key, "").trim()
            if (v.isNotBlank() && v != "null") return v
        }
        return ""
    }
    private fun JSONObject.displayField(vararg keys: String): String {
        keys.forEach { key ->
            val raw = opt(key) ?: return@forEach
            val value = when (raw) {
                is JSONObject -> raw.text("nickname", "nickName", "nick", "userName", "name", "title")
                is JSONArray -> raw.objects().firstOrNull()?.text("nickname", "nickName", "nick", "userName", "name").orEmpty()
                else -> raw.toString().trim()
            }
            if (value.isBlank() || value == "null") return@forEach
            val nested = Regex("""["](?:nickname|nickName|nick|userName|name)["]\s*:\s*["]([^"]+)["]""")
                .find(value)?.groupValues?.getOrNull(1)
            return nested ?: value.takeUnless { it.startsWith("{") || it.startsWith("[") }.orEmpty()
        }
        return ""
    }
    private fun JSONArray.flattenObjects(): List<JSONObject> = buildList {
        for (i in 0 until length()) {
            when (val value = opt(i)) {
                is JSONObject -> {
                    add(value)
                    value.keys().forEach { key -> (value.opt(key) as? JSONArray)?.let { addAll(it.flattenObjects()) } }
                }
                is JSONArray -> addAll(value.flattenObjects())
            }
        }
    }
    private fun JSONObject.artists(arrayName: String, key: String = "name"): String =
        arr(arrayName).objects().map { it.text(key) }.filter(String::isNotBlank).joinToString("、")

    /** A hard response cap, HTTPS redirect validation, no media playback from metadata domains. */
    internal fun requestBytes(url: String, method: String = "GET", body: String? = null,
                              headers: Map<String, String> = emptyMap(), foregroundPlayback: Boolean = false,
                              directNetwork: Boolean = false): ByteArray {
        if (!foregroundPlayback) InteractionNetworkGate.awaitIdleOnWorker()
        var target = url
        var verb = method
        var payload = body
        var requestHeaders = headers
        val maxAttempts = if (foregroundPlayback) 2 else 5
        repeat(maxAttempts) { attempt ->
            if (!SafeNet.validHttps(target)) throw IOException("元数据接口必须为公网 HTTPS")
            SafeNet.requirePublicHost(target)
            val c = if (directNetwork) DirectSourceNetwork.open(target) else SafeNet.openConnection(target)
            try {
                c.connectTimeout = if (foregroundPlayback) 2500 else 8000
                c.readTimeout = if (foregroundPlayback) 3500 else 12000
                c.requestMethod = verb
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; NailongMusic/1.0)")
                c.setRequestProperty("Accept", "application/json,text/plain,*/*")
                requestHeaders.forEach { (k, v) -> c.setRequestProperty(k, v) }
                payload?.let { text ->
                    c.doOutput = true
                    if (requestHeaders.keys.none { it.equals("content-type", true) })
                        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    val bytes = text.toByteArray(Charsets.UTF_8)
                    c.outputStream.use { destination ->
                        var offset = 0
                        while (offset < bytes.size) {
                            if (!foregroundPlayback) InteractionNetworkGate.awaitIdleOnWorker()
                            val length = minOf(8192, bytes.size - offset)
                            destination.write(bytes, offset, length)
                            offset += length
                        }
                    }
                }
                val code = c.responseCode
                RuntimeLog.event("metadata.http", "method=$verb HTTP=$code foreground=$foregroundPlayback attempt=${attempt + 1}")
                if (code in setOf(301, 302, 303, 307, 308)) {
                    if (attempt == maxAttempts - 1) throw IOException("重定向次数过多")
                    val from = URL(target)
                    val to = URL(from, c.getHeaderField("Location") ?: throw IOException("跳转失败"))
                    if (from.host != to.host || from.port != to.port)
                        requestHeaders = requestHeaders.filterKeys { !it.equals("Cookie", true) && !it.equals("Authorization", true) }
                    if (code in setOf(301, 302, 303) && verb == "POST") { verb = "GET"; payload = null }
                    target = to.toString()
                    return@repeat
                }
                if (code !in 200..299) throw IOException(if (code == 429) "HTTP 429，平台限流，请稍后重试" else "HTTP $code")
                val bytes = c.inputStream.use { InteractionNetworkGate.readLimited(it, MAX_RESPONSE, !foregroundPlayback) }
                if (bytes.size > MAX_RESPONSE) throw IOException("响应体超过大小限制")
                return bytes
            } finally { c.disconnect() }
        }
        throw IOException("接口重定向失败")
    }
    private fun request(url: String, method: String = "GET", body: String? = null,
                        headers: Map<String, String> = emptyMap()): String =
        requestBytes(url, method, body, headers).toString(Charsets.UTF_8)
    private fun json(url: String, headers: Map<String, String> = emptyMap()): JSONObject = JSONObject(request(url, headers = headers))
    private fun postJson(url: String, data: JSONObject, headers: Map<String, String> = emptyMap()): JSONObject =
        JSONObject(request(url, "POST", data.toString(), headers))
    private fun postForm(url: String, form: String, headers: Map<String, String> = emptyMap()): JSONObject =
        JSONObject(request(url, "POST", form,
            mapOf("Content-Type" to "application/x-www-form-urlencoded; charset=utf-8") + headers))

    private fun track(id: String, title: String, artist: String, platform: Platform,
                      image: String, extra: JSONObject = JSONObject(), seconds: Long = 0L): MusicTrack? {
        if (id.isBlank() || title.isBlank()) return null
        extra.put("songmid", extra.optString("songmid", id))
        extra.put("songId", extra.optString("songId", id))
        extra.put("name", title).put("singer", artist).put("source", platform.key).put("img", image)
        if (!extra.has("types")) extra.put("types", JSONArray().put(JSONObject().put("type", "128k")))
        if (!extra.has("_types")) extra.put("_types", JSONObject().put("128k", JSONObject()))
        extra.put("typeUrl", JSONObject())
        return MusicTrack(id, title, artist, platform, MusicApi.artworkUrl(image), duration = seconds * 1000,
            extra = extra.toString())
    }

    private fun quality(extra: JSONObject, quality: String, size: Long = 1L, hash: String = "") {
        if (size <= 0) return
        val list = extra.optJSONArray("types") ?: JSONArray().also { extra.put("types", it) }
        val types = extra.optJSONObject("_types") ?: JSONObject().also { extra.put("_types", it) }
        if (types.has(quality)) return
        val value = JSONObject().put("size", size.toString())
        if (hash.isNotBlank()) value.put("hash", hash)
        list.put(JSONObject().put("type", quality).put("size", size.toString()).apply {
            if (hash.isNotBlank()) put("hash", hash)
        })
        types.put(quality, value)
    }

    internal fun qqTrack(item: JSONObject): MusicTrack? {
        val file = item.obj("file")
        val album = item.obj("album")
        val mid = item.text("mid", "songmid", "songMid")
        val mediaMid = file.text("media_mid", "mediaMid").ifBlank { item.text("strMediaMid", "media_mid", "mediaMid") }
        val albumMid = album.text("mid", "albummid").ifBlank { item.text("albummid", "albumMID", "albumMid") }
        val extra = JSONObject().put("songmid", mid).put("songId", item.text("id", "songid"))
            .put("strMediaMid", mediaMid).put("albumMid", albumMid)
            .put("albumId", albumMid).put("albumName", album.text("name", "title").ifBlank { item.text("albumname", "albumName") })
        extra.put("artistRefs", nativeArtistRefs(item.optJSONArray("singer")))
        extra.put("mvVid", item.obj("mv").text("vid").ifBlank { item.text("mvVid", "mv_vid", "vid") })
        quality(extra, "128k", file.optLong("size_128mp3", item.optLong("size_128mp3")))
        quality(extra, "320k", file.optLong("size_320mp3", item.optLong("size_320mp3")))
        quality(extra, "flac", file.optLong("size_flac", item.optLong("size_flac")))
        quality(extra, "flac24bit", file.optLong("size_hires", item.optLong("size_hires")))
        val cover = if (albumMid.isNotBlank() && albumMid != "空")
            "https://y.gtimg.cn/music/photo_new/T002R300x300M000${albumMid}.jpg"
        else item.arr("singer").optJSONObject(0)?.text("mid")?.takeIf(String::isNotBlank)
            ?.let { "https://y.gtimg.cn/music/photo_new/T001R300x300M000${it}.jpg" }.orEmpty()
        return track(mid.ifBlank { item.text("id", "songid") }, item.text("title", "name", "songname"),
            item.artists("singer"), Platform.QQ, cover, extra, item.optLong("interval"))
    }

    internal fun completeQqMetadata(song: MusicTrack): MusicTrack = completeQqMetadata(song, false)
    internal fun completeQqMetadata(song: MusicTrack, force: Boolean): MusicTrack {
        if (song.platform != Platform.QQ) return song
        val old = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
        val mid = LxProtocol.qqMid(old.optString("songmid")) ?: LxProtocol.qqMid(song.id) ?: return song
        if (!force && old.optString("strMediaMid").isNotBlank() && old.optString("strMediaMid") != "null" &&
            LxProtocol.qqNumericId(old.optString("songId")) != null && (old.optJSONObject("_types")?.length() ?: 0) > 0)
            return song
        val payload = JSONObject().put("comm", JSONObject().put("ct", "19").put("cv", "1859").put("uin", "0"))
            .put("req", JSONObject().put("module", "music.pf_song_detail_svr").put("method", "get_song_detail_yqq")
                .put("param", JSONObject().put("song_type", 0).put("song_mid", mid)))
        val response = JSONObject(requestBytes("https://u.y.qq.com/cgi-bin/musicu.fcg", "POST", payload.toString(),
            mapOf("User-Agent" to "Mozilla/5.0", "Referer" to "https://y.qq.com/"), foregroundPlayback = true).toString(Charsets.UTF_8))
        val req = response.obj("req")
        if (response.optInt("code", -1) != 0 || req.optInt("code", -1) != 0) return song
        val full = qqTrack(req.obj("data").obj("track_info")) ?: return song
        if (full.id != mid) return song
        val fresh = JSONObject(full.extra)
        fresh.keys().forEach { key -> if (!fresh.isNull(key) && fresh.optString(key).isNotBlank()) old.put(key, fresh.opt(key)) }
        return song.copy(cover = song.cover.ifBlank { full.cover }, duration = song.duration.takeIf { it > 0 } ?: full.duration,
            extra = old.toString())
    }

    internal fun wyTrack(item: JSONObject): MusicTrack? {
        val album = if (item.has("al")) item.obj("al") else item.obj("album")
        val artists = if (item.has("ar")) item.artists("ar") else item.artists("artists")
        val id = item.text("id")
        val extra = JSONObject().put("songmid", id).put("albumId", album.text("id"))
            .put("albumName", album.text("name"))
        extra.put("artistRefs", nativeArtistRefs(item.optJSONArray("ar") ?: item.optJSONArray("artists")))
        extra.put("mvId", item.optLong("mv", item.optLong("mvid")))
        quality(extra, "128k", item.obj("l").optLong("size", 1L))
        quality(extra, "320k", item.obj("h").optLong("size"))
        quality(extra, "flac", item.obj("sq").optLong("size"))
        quality(extra, "flac24bit", item.obj("hr").optLong("size"))
        val duration = item.optLong("dt", item.optLong("duration"))
        return track(id, item.text("name"), artists, Platform.NETEASE, album.text("picUrl"), extra,
            duration / 1000)
    }

    /**
     * Public fallback used by the Home recommendation carousel when no signed-in
     * NetEase account is available. CurrentMusicX prefers its authenticated daily feed,
     * then falls back to this platform's new-song recommendation list; keep the same
     * source-first behavior while the Nailong client routes playback through its LX sources.
     */
    fun neteaseDailyRecommendations(cookie: String? = null): List<MusicTrack> {
        val root = if (!cookie.isNullOrBlank()) {
            val payload = JSONObject().put("total", "true").put("limit", "30")
            val form = MusicSignatures.neteaseEapi("/api/v3/discovery/recommend/songs", payload)
            postForm("https://interface3.music.163.com/eapi/v3/discovery/recommend/songs", form,
                mapOf("Cookie" to cookie, "Referer" to "https://music.163.com/"))
        } else json("https://music.163.com/api/personalized/newsong?limit=30")
        val data = root.obj("data")
        val records = when {
            data.arr("dailySongs").length() > 0 -> data.arr("dailySongs").objects()
            root.arr("recommend").length() > 0 -> root.arr("recommend").objects()
            else -> root.arr("result").objects().mapNotNull { it.optJSONObject("song") ?: it }
        }
        val songs = records.mapNotNull(::wyTrack)
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .distinctBy { "${it.platform.key}:${it.id}" }
            .take(30)
        if (songs.isEmpty()) throw IOException("网易云没有返回每日新歌推荐")
        return songs
    }

    internal fun kgTrack(item: JSONObject): MusicTrack? {
        // LX getMusicInfos v3 returns nested audio_info + album_info, unlike
        // flattened song_search_v2 and rank/song records. Never discard these.
        val audio = item.obj("audio_info")
        val album = item.obj("album_info")
        val hash = item.text("hash", "FileHash").ifBlank { audio.text("hash") }
        val audioId = item.text("audio_id", "Audioid", "audioid").ifBlank { audio.text("audio_id") }
        val id = audioId.ifBlank { hash }.ifBlank { item.text("id") }
        val filename = item.text("filename", "FileName")
        val title = item.text("songname", "OriSongName", "SongName", "ori_audio_name")
            .ifBlank { audio.text("name") }
            .ifBlank { filename.substringAfter(" - ", filename) }
        val author = item.artists("authors", "author_name").ifBlank {
            item.text("SingerName", "singername", "author_name", "singer")
                .ifBlank { filename.substringBefore(" - ").takeIf { it != filename }.orEmpty() }
        }
        val albumId = item.text("album_id", "albumid", "AlbumID").ifBlank { album.text("album_id") }
        val extra = JSONObject().put("songmid", id).put("hash", hash)
            .put("audioId", audioId.takeIf { it.isNotBlank() && it.all(Char::isDigit) && it.length < 32 }.orEmpty())
            .put("albumId", albumId).put("albumName", album.text("album_name").ifBlank { item.text("albumname", "album_name", "AlbumName") })
        val refs = nativeArtistRefs(item.optJSONArray("authors"))
        val singerId = item.text("singerid", "singer_id", "SingerId")
        if (refs.length() == 0 && singerId.all(Char::isDigit) && singerId.isNotBlank() && author.isNotBlank() && !Regex("[、,，/＆&;；|]").containsMatchIn(author))
            refs.put(JSONObject().put("id", singerId).put("name", author))
        extra.put("artistRefs", refs)
        extra.put("albumAudioId", item.text("album_audio_id", "albumAudioId", "mixsongid", "MixSongID").ifBlank { audio.text("album_audio_id", "albumAudioId", "mixsongid") })
        extra.put("mvHash", item.text("mvhash", "MVHash", "mv_hash").ifBlank { audio.text("mvhash", "mv_hash") })
        quality(extra, "128k", item.optLong("filesize", item.optLong("FileSize",
            audio.optLong("filesize", 1L))), hash)
        quality(extra, "320k", item.optLong("320filesize", item.optLong("HQFileSize",
            audio.optLong("filesize_320"))), item.text("320hash", "HQFileHash")
                .ifBlank { audio.text("hash_320") })
        quality(extra, "flac", item.optLong("sqfilesize", item.optLong("SQFileSize",
            audio.optLong("filesize_flac"))), item.text("sqhash", "SQFileHash")
                .ifBlank { audio.text("hash_flac") })
        quality(extra, "flac24bit", item.optLong("filesize_high", audio.optLong("filesize_high")),
            item.text("hash_high").ifBlank { audio.text("hash_high") })
        val duration = item.optLong("duration").takeIf { it > 0 }
            ?: audio.optLong("timelength").let { if (it > 1000) it / 1000 else it }
        return track(id, title, author, Platform.KUGOU,
            item.text("imgurl", "Image", "image", "album_img", "cover")
                .ifBlank { album.text("imgurl", "image", "album_pic", "album_img", "cover") },
            extra, duration)
    }

    internal fun kwTrack(item: JSONObject): MusicTrack? {
        val rawId = item.text("MUSICRID", "musicrid", "id", "rid")
        val id = rawId.removePrefix("MUSIC_")
        val title = item.text("SONGNAME", "name", "songname")
        val artist = item.text("ARTIST", "artist", "singer").ifBlank { item.artists("artists") }.replace("&", "、")
        val extra = JSONObject().put("songmid", id).put("albumId", item.text("ALBUMID", "albumId", "albumid"))
            .put("albumName", item.text("ALBUM", "album"))
        val refs = nativeArtistRefs(item.optJSONArray("artists"))
        val artistId = item.text("ARTISTID", "artistid", "artistId")
        if (refs.length() == 0 && artistId.isNotBlank() && artistId.all(Char::isDigit) && artist.isNotBlank() &&
            !Regex("[、,，/＆&;；|]").containsMatchIn(artist))
            refs.put(JSONObject().put("name", artist).put("id", artistId))
        extra.put("artistRefs", refs)
        val infos = item.text("N_MINFO", "n_minfo", "MINFO")
        val qualityInfo = Regex("bitrate:(\\d+),format:\\w+,size:([\\w.]+)")
        qualityInfo.findAll(infos).forEach { m ->
            val type = when (m.groupValues[1]) { "128" -> "128k"; "320" -> "320k";
                "2000" -> "flac"; "4000" -> "flac24bit"; else -> "" }
            if (type.isNotBlank()) quality(extra, type)
        }
        if (item.has("audios")) item.arr("audios").objects().forEach { a ->
            when (a.text("bitrate")) {
                "128" -> quality(extra, "128k")
                "320" -> quality(extra, "320k")
                "2000" -> quality(extra, "flac")
                "4000" -> quality(extra, "flac24bit")
            }
        }
        return track(id, title, artist, Platform.KUWO,
            kuwoArtwork(item.text("albumPic", "pic", "img", "albumpic", "web_albumpic_short")), extra, item.optLong("DURATION", item.optLong("duration")))
    }

    internal fun mgTrack(item: JSONObject): MusicTrack? {
        val id = item.text("songId", "id")
        val album = item.arr("albums").optJSONObject(0) ?: JSONObject()
        val extra = JSONObject().put("songmid", id).put("copyrightId", item.text("copyrightId"))
            .put("albumName", item.text("album").ifBlank { album.text("name") })
            .put("albumId", item.text("albumId").ifBlank { album.text("id") })
            .put("lrcUrl", item.text("lrcUrl")).put("mrcUrl", item.text("mrcUrl")).put("trcUrl", item.text("trcUrl"))
        extra.put("contentId", item.text("contentId"))
        extra.put("nativeSongId", item.text("songId"))
        extra.put("artistRefs", nativeArtistRefs(item.optJSONArray("singerList") ?: item.optJSONArray("artists") ?: item.optJSONArray("singers")))
        val formats = listOf(item.arr("audioFormats"), item.arr("newRateFormats"), item.arr("rateFormats"))
            .firstOrNull { it.length() > 0 } ?: JSONArray()
        val nativeFormats = JSONArray()
        formats.objects().forEach { f ->
            nativeFormats.put(JSONObject().put("contentId", f.text("contentId")).put("resourceType", f.text("resourceType")).put("formatType", f.text("formatType")))
            val qualityName = when (f.text("formatType")) {
                "PQ" -> "128k"; "HQ" -> "320k"; "SQ" -> "flac"; "ZQ", "ZQ24" -> "flac24bit"
                else -> null
            }
            if (qualityName != null) quality(extra, qualityName,
                f.optLong("asize", f.optLong("size", f.optLong("androidSize", 1L))))
        }
        extra.put("nativeFormats", nativeFormats)
        val singers = when {
            item.has("singerList") -> item.artists("singerList")
            item.has("artists") -> item.artists("artists")
            item.has("singers") -> item.artists("singers")
            else -> item.text("singer")
        }
        val image = item.text("img3", "img2", "img1")
            .ifBlank { item.arr("albumImgs").optJSONObject(0)?.optString("img").orEmpty() }
            .let { v -> if (v.startsWith("/") && !v.startsWith("//")) "https://d.musicapp.migu.cn$v" else v }
        return track(id, item.text("songName", "name"), singers, Platform.MIGU, image,
            extra, item.optLong("duration"))
    }

    private fun kuwoArtwork(raw: String): String {
        val value = raw.trim().trim('"').replace("\\/", "/")
        if (value.isBlank() || value == "null") return ""
        val absolute = when {
            value.startsWith("https://", true) || value.startsWith("http://", true) || value.startsWith("//") -> value
            value.startsWith("star/") || value.startsWith("/star/") ->
                "https://img4.kuwo.cn/" + value.trimStart('/')
            value.startsWith("album/") || value.startsWith("/album/") ->
                "https://img4.kuwo.cn/" + value.trimStart('/')
            else -> ""
        }
        return MusicApi.artworkUrl(absolute)
    }

    // LX kg/pic.js and kw/pic.js load artwork separately from song lists.
    // Resolve only a visible row's missing art; cache both hits and failures for
    // 15 minutes so a scrolling list does not trigger repeated network requests.
    private val coverResults = linkedMapOf<String, Pair<Long, String>>()
    fun resolveSongCover(song: MusicTrack): String {
        if (song.cover.isNotBlank()) return song.cover
        if (song.playableUri.startsWith("content://")) return ""
        val key = "${song.platform.key}:${song.id}"
        synchronized(coverResults) {
            val existing = coverResults[key]
            if (existing != null && System.currentTimeMillis() - existing.first < (if (existing.second.isBlank()) 60_000L else 15 * 60_000L))
                return existing.second
        }
        val result = runCatching {
            when (song.platform) {
                Platform.QQ -> {
                    val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
                    val albumMid = extra.optString("albumMid")
                    if (albumMid.isNotBlank())
                        "https://y.gtimg.cn/music/photo_new/T002R300x300M000${albumMid}.jpg"
                    else ""
                }
                Platform.NETEASE -> {
                    val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
                    val albumId = extra.optString("albumId")
                    if (albumId.isBlank() || !albumId.all(Char::isDigit)) ""
                    else {
                        val album = json("https://music.163.com/api/album/${enc(albumId)}")
                        MusicApi.artworkUrl(album.obj("album").text("picUrl", "blurPicUrl"))
                    }
                }
                Platform.KUGOU -> {
                    val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
                    val hash = extra.optString("hash").ifBlank { song.id.takeIf { it.length == 32 }.orEmpty() }
                    if (hash.isBlank()) return@runCatching ""
                    val resource = JSONObject()
                        .put("album_audio_id", song.id.substringBefore('_'))
                        .put("album_id", extra.optString("albumId"))
                        .put("hash", hash).put("id", 0)
                        .put("name", "${song.artist} - ${song.title}.mp3")
                        .put("type", "audio")
                    val body = JSONObject().put("appid", 1001).put("area_code", "1")
                        .put("behavior", "play").put("clientver", "9020")
                        .put("need_hash_offset", 1).put("relate", 1)
                        .put("resource", JSONArray().put(resource))
                        .put("token", "").put("userid", 2626431536L).put("vip", 1)
                    val response = postJson("https://media.store.kugou.com/v1/get_res_privilege", body,
                        mapOf("KG-RC" to "1", "KG-THash" to "expand_search_manager.cpp:852736169:451",
                            "User-Agent" to "KuGou2012-9020-ExpandSearchManager"))
                    val info = response.arr("data").optJSONObject(0)?.obj("info") ?: JSONObject()
                    MusicApi.artworkUrl(info.text("image").replace("{size}", "240"))
                }
                Platform.KUWO -> {
                    val id = song.id.removePrefix("MUSIC_")
                    val url = "https://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=${enc(id)}"
                    val primary = runCatching { kuwoArtwork(request(url)) }.getOrDefault("")
                    primary.ifBlank {
                        val detail = json("https://www.kuwo.cn/api/www/music/musicInfo?mid=${enc(id)}").obj("data")
                        kuwoArtwork(detail.text("pic", "albumPic", "albumpic", "pic120", "web_albumpic_short"))
                    }
                }
                Platform.QISHUI -> QishuiProvider.cover(song)
                Platform.BILIBILI -> song.cover
                Platform.MIGU -> {
                    val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
                    val resourceId = extra.optString("copyrightId").takeUnless { it == "null" }
                        .orEmpty().ifBlank { song.id }
                    val response = postForm(
                        "https://c.musicapp.migu.cn/MIGUM2.0/v1.0/content/resourceinfo.do?resourceType=2",
                        "resourceId=${enc(resourceId)}")
                    val data = response.optJSONObject("data") ?: response
                    val image = data.arr("resource").optJSONObject(0)?.let { item ->
                        item.arr("albumImgs").optJSONObject(0)?.optString("img").orEmpty()
                            .ifBlank { item.text("img3", "img2", "img1") }
                    }.orEmpty()
                    MusicApi.artworkUrl(if (image.startsWith("/") && !image.startsWith("//"))
                        "https://d.musicapp.migu.cn$image" else image)
                }
            }
        }.getOrDefault("")
        synchronized(coverResults) {
            if (coverResults.size > 600) coverResults.clear()
            coverResults[key] = System.currentTimeMillis() to result
        }
        return result
    }

    private const val SEARCH_SIZE = 30

    suspend fun search(platform: Platform, q: String, page: Int): ResultPage<MusicTrack> = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
        if (platform == Platform.QISHUI) return@runInterruptible QishuiProvider.search(q, page)
        if (platform == Platform.BILIBILI) return@runInterruptible BilibiliProvider.search(q, page)
        try {
            val songs = when (platform) {
                Platform.QQ -> qqSearch(q, page)
                Platform.NETEASE -> wySearch(q, page)
                Platform.KUGOU -> kgSearch(q, page)
                Platform.KUWO -> kwSearch(q, page)
                Platform.MIGU -> mgSearch(q, page)
                Platform.QISHUI -> error("汽水搜索使用独立适配器")
                Platform.BILIBILI -> error("哔哩哔哩搜索使用独立适配器")
            }
            ResultPage(songs.distinctBy { it.platform.key + ":" + it.id }, if (songs.isEmpty() && page == 1)
                "${platform.title} 未找到匹配歌曲" else "",
                songs.isNotEmpty(), page, songs.size >= SEARCH_SIZE)
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) {
            ResultPage(emptyList(), "${platform.title} 搜索连接失败：${e.message?.take(100) ?: "网络错误"}", false, page, failed = true)
        }
    }

    internal suspend fun searchCategoryAll(q: String, page: Int, kind: SearchKind): ResultPage<MusicTrack> {
        if (kind == SearchKind.LYRIC) return searchCategory(Platform.NETEASE, q, page, kind).let {
            it.copy(note = listOf(it.note, "当前歌词全文搜索仅支持网易云音乐").filter(String::isNotBlank).joinToString("；"))
        }
        val result = MusicApi.aggregateSearch(page, { searchCategory(it, q, page, kind) }, { "${it.platform.key}:${it.id}" })
        return if (kind == SearchKind.ALBUM || kind == SearchKind.ARTIST)
            result.copy(note = listOf(result.note, "网易云为目录检索；其他支持平台从歌曲元数据提取，汽水暂不支持")
                .filter(String::isNotBlank).joinToString("；"))
        else result
    }

    /** CurrentMusicX NeteaseGateway category mapping; reuse the existing signed catalog request. */
    internal suspend fun searchCategory(platform: Platform, q: String, page: Int, kind: SearchKind): ResultPage<MusicTrack> {
        if (kind == SearchKind.MUSIC) return search(platform, q, page)
        if (kind == SearchKind.LYRIC && platform != Platform.NETEASE)
            return ResultPage(emptyList(), "${platform.title} 暂不支持按歌词搜索；请选择网易云音乐", false, page)
        if (platform != Platform.NETEASE) {
            if (platform == Platform.QISHUI)
                return ResultPage(emptyList(), "汽水音乐暂不支持专辑或作者搜索", false, page)
            val songs = search(platform, q, page)
            val entries = songs.items.flatMap { track ->
                when (kind) {
                    SearchKind.ALBUM -> listOfNotNull(track.albumReference()?.takeIf { it.name.contains(q, true) }?.let {
                        track.copy(id = "album:${it.id}", title = it.name, playableUri = "")
                    })
                    SearchKind.ARTIST -> artistReferences(track).filter { it.name.contains(q, true) }.map {
                        track.copy(id = "artist:${it.id.ifBlank { it.name }}", title = it.name, artist = it.name,
                            playableUri = "", extra = JSONObject().put("artistRefs", JSONArray().put(
                                JSONObject().put("id", it.id).put("name", it.name))).toString())
                    }
                    else -> emptyList()
                }
            }.distinctBy { it.id }
            return songs.copy(items = entries, note = if (songs.failed) songs.note else "由歌曲检索结果提取匹配目录；并非平台完整专辑/作者索引")
        }
        return kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
            try {
                val type = when (kind) {
                    SearchKind.ALBUM -> 10
                    SearchKind.ARTIST -> 100
                    SearchKind.LYRIC -> 1006
                    else -> error("不支持的搜索类型")
                }
                val offset = (page - 1) * SEARCH_SIZE
                val params = JSONObject().put("s", q).put("type", type).put("offset", offset)
                    .put("limit", SEARCH_SIZE).put("total", page == 1)
                val headers = mapOf("Referer" to "https://music.163.com/", "Origin" to "https://music.163.com/",
                    "User-Agent" to "Mozilla/5.0")
                val result = postForm("https://interface.music.163.com/eapi/cloudsearch/pc",
                    MusicSignatures.neteaseEapi("/api/cloudsearch/pc", params), headers)
                if (result.optInt("code", -1) != 200) throw IOException("目录搜索返回 code=${result.optInt("code")}")
                val data = result.obj("result")
                val field = when (kind) {
                    SearchKind.ALBUM -> "album"
                    SearchKind.ARTIST -> "artist"
                    else -> "song"
                }
                val rows = data.arr(field + "s").objects()
                val entries = rows.mapNotNull { row ->
                    when (kind) {
                        SearchKind.LYRIC -> wyTrack(row)?.let { track ->
                            val snippet = SearchLyricSnippet.fromProvider(row, q)
                            if (snippet == null) track else track.copy(extra = JSONObject(track.extra)
                                .put("nlmusicSearchLyric", snippet).toString())
                        }
                        SearchKind.ALBUM -> {
                            val id = row.text("id"); val name = row.text("name")
                            if (id.isBlank() || name.isBlank()) null else MusicTrack(
                                "album:$id", name, row.obj("artist").text("name").ifBlank { row.artists("artists") },
                                platform, row.text("picUrl"), extra = JSONObject().put("albumId", id).put("albumName", name).toString())
                        }
                        SearchKind.ARTIST -> {
                            val id = row.text("id"); val name = row.text("name")
                            if (id.isBlank() || name.isBlank()) null else MusicTrack(
                                "artist:$id", name, name, platform, row.text("picUrl", "img1v1Url"),
                                extra = JSONObject().put("artistRefs", JSONArray().put(JSONObject().put("id", id).put("name", name))).toString())
                        }
                        else -> null
                    }
                }
                val total = data.optInt(field + "Count")
                ResultPage(entries.distinctBy { it.id }, "", true, page,
                    rows.size >= SEARCH_SIZE && (total <= 0 || offset + SEARCH_SIZE < total), total)
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { ResultPage(emptyList(), "平台分类搜索失败，请重试", false, page, failed = true) }
        }
    }

    private fun checkedSongRows(rows: JSONArray?, decoder: (JSONObject) -> MusicTrack?): List<MusicTrack> {
        if (rows == null) throw IOException("接口缺少歌曲列表")
        val tracks = rows.objects().mapNotNull(decoder)
        if (rows.length() > 0 && tracks.isEmpty()) throw IOException("歌曲字段格式无法识别")
        return tracks
    }

    private fun qqSearch(q: String, page: Int): List<MusicTrack> = searchFallback(
        "LX QQ" to { qqDesktopSearch(q, page) },
        "Coda/myMusic QQ" to { qqClientSearch(q, page) },
    )

    private fun qqClientSearch(q: String, page: Int): List<MusicTrack> {
        val root = json("https://c.y.qq.com/soso/fcgi-bin/search_for_qq_cp?format=json&w=${enc(q)}&n=$SEARCH_SIZE&p=$page&t=0",
            mapOf("Referer" to "https://y.qq.com/portal/player.html", "User-Agent" to "Mozilla/5.0"))
        if (root.optInt("code", 0) != 0) throw IOException("QQ 客户端搜索返回 code=${root.optInt("code")}")
        return checkedSongRows(root.obj("data").obj("song").optJSONArray("list"), ::qqTrack)
    }

    private fun qqDesktopSearch(q: String, page: Int): List<MusicTrack> {
        val guid = buildString { repeat(32) { append("0123456789ABCDEF"[rng.nextInt(16)]) } }
        val searchId = guid + rng.nextInt(100_000).toString().padStart(5, '0')
        val request = JSONObject()
            .put("comm", JSONObject().put("_channelid", "0").put("_os_version", "6.2.9200-2")
                .put("ct", "19").put("cv", "2151").put("guid", "1F70E520B2EAA7D25E11760783C53CA9")
                .put("patch", "118").put("psrf_access_token_expiresAt", 0).put("psrf_qqaccess_token", "")
                .put("psrf_qqopenid", "").put("psrf_qqunionid", "").put("tmeAppID", "qqmusic")
                .put("tmeLoginType", 0).put("uin", "0").put("wid", "7223299733393904640"))
            .put("music.search.SearchCgiService", JSONObject()
                .put("module", "music.search.SearchCgiService")
                .put("method", "DoSearchForQQMusicDesktop")
                .put("param", JSONObject().put("grp", 1).put("num_per_page", SEARCH_SIZE)
                    .put("page_num", page).put("query", q).put("remoteplace", "txt.newclient.top")
                    .put("search_type", 0).put("searchid", searchId)))
        val root = postJson("https://u.y.qq.com/cgi-bin/musics.fcg?sign=${MusicSignatures.txSign(request.toString())}", request,
            mapOf("User-Agent" to "QQMusic 14090508(android 12)"))
        val response = root.optJSONObject("music.search.SearchCgiService") ?: root.optJSONObject("req")
            ?: throw IOException("QQ 搜索缺少响应对象")
        if (root.optInt("code", -1) != 0 || response.optInt("code", -1) != 0)
            throw IOException("QQ 搜索返回 code=${root.optInt("code", -1)}/${response.optInt("code", -1)}")
        val data = response.obj("data")
        return checkedSongRows(data.obj("body").obj("song").optJSONArray("list")
            ?: data.obj("song").optJSONArray("list"), ::qqTrack)
    }

    private fun wySearch(q: String, page: Int): List<MusicTrack> {
        val offset = (page - 1) * SEARCH_SIZE
        val lxParams = JSONObject().put("keyword", q).put("needCorrect", "1").put("channel", "typing")
            .put("offset", offset).put("scene", "normal").put("total", page == 1).put("limit", SEARCH_SIZE)
        val cloudParams = JSONObject().put("s", q).put("type", 1).put("offset", offset)
            .put("limit", SEARCH_SIZE).put("total", page == 1)
        val headers = mapOf("Referer" to "https://music.163.com/", "Origin" to "https://music.163.com",
            "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/60.0.3112.90 Safari/537.36")
        fun decode(result: JSONObject): List<MusicTrack> {
            if (result.optInt("code", -1) != 200) throw IOException("网易云搜索返回 code=${result.optInt("code", -1)}")
            val resources = result.obj("data").optJSONArray("resources")
            if (resources != null) return checkedSongRows(resources) { row ->
                wyTrack(row.obj("baseInfo").obj("simpleSongData"))
            }
            return checkedSongRows(result.obj("result").optJSONArray("songs"), ::wyTrack)
        }
        return searchFallback(
            "LX 网易云" to { decode(postForm("https://interface.music.163.com/eapi/batch",
                MusicSignatures.neteaseEapi("/api/search/song/list/page", lxParams), headers)) },
            "Coda 网易云" to { decode(postForm("https://interface.music.163.com/eapi/cloudsearch/pc",
                MusicSignatures.neteaseEapi("/api/cloudsearch/pc", cloudParams), headers)) },
            "myMusic 网易云" to { decode(postForm("https://music.163.com/api/linux/forward",
                MusicSignatures.neteaseLinuxSearch(cloudParams), headers)) },
            "网易云公开搜索" to { decode(json("https://music.163.com/api/search/get?s=${enc(q)}&type=1&offset=$offset&limit=$SEARCH_SIZE", headers)) },
        )
    }

    private fun kgSearch(q: String, page: Int): List<MusicTrack> {
        val root = json("https://songsearch.kugou.com/song_search_v2?keyword=${enc(q)}&page=$page&pagesize=$SEARCH_SIZE&userid=0&clientver=&platform=WebFilter&filter=2&iscorrection=1&privilege_filter=0&area_code=1")
        return root.obj("data").arr("lists").objects().mapNotNull(::kgTrack)
    }

    private fun kwSearch(q: String, page: Int): List<MusicTrack> {
        val root = runCatching {
            json("https://search.kuwo.cn/r.s?client=kt&all=${enc(q)}&pn=${page - 1}&rn=$SEARCH_SIZE&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1&issubtitle=1")
        }.getOrElse {
            json("https://www.kuwo.cn/api/www/search/searchMusicBykeyWord?key=${enc(q)}&pn=$page&rn=$SEARCH_SIZE&httpsStatus=1")
        }
        val rows = root.arr("abslist").objects().ifEmpty { root.obj("data").arr("list").objects() }
        return rows.mapNotNull(::kwTrack)
    }

    private fun mgSearch(q: String, page: Int): List<MusicTrack> {
        val now = System.currentTimeMillis().toString()
        val (deviceId, sign) = MusicSignatures.miguSignature(q, now)
        val switches = "{\"song\":1,\"album\":0,\"singer\":0,\"tagSong\":1,\"mvSong\":0,\"bestShow\":1,\"songlist\":0,\"lyricSong\":0}"
        val root = json("https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=0&isCopyright=1&searchSwitch=${enc(switches)}&pageSize=$SEARCH_SIZE&text=${enc(q)}&pageNo=$page&sort=0&sid=USS",
            mapOf("uiVersion" to "A_music_3.6.1", "deviceId" to deviceId,
                "timestamp" to now, "sign" to sign, "channel" to "0146921"))
        val matrix = root.obj("songResultData").arr("resultList")
        return (0 until matrix.length()).flatMap { i ->
            matrix.optJSONArray(i)?.objects() ?: listOfNotNull(matrix.optJSONObject(i))
        }.mapNotNull(::mgTrack)
    }


    /** LX songList.search mappings: type=1000 on WY, ft=playlist on KW.
     * Dedicated playlist endpoints on TX/KG/MG. Fetch each page on demand.
     */
    suspend fun searchPlaylists(platform: Platform, q: String, page: Int): ResultPage<MusicCollection> =
        kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
            if (platform == Platform.QISHUI) return@runInterruptible QishuiProvider.searchPlaylists(q, page)
            if (platform == Platform.BILIBILI) return@runInterruptible BilibiliProvider.searchPlaylists(q, page)
            val limit = 20
            try {
                val rows: List<JSONObject> = when (platform) {
                    Platform.QQ -> json("https://c.y.qq.com/soso/fcgi-bin/client_music_search_songlist?page_no=${page - 1}&num_per_page=$limit&format=json&query=${enc(q)}&remoteplace=txt.yqq.playlist&inCharset=utf8&outCharset=utf-8")
                        .obj("data").arr("list").objects()
                    Platform.NETEASE -> {
                        val params = JSONObject().put("s", q).put("type", 1000)
                            .put("offset", (page - 1) * limit).put("limit", limit).put("total", page == 1)
                        postForm("https://music.163.com/eapi/cloudsearch/pc",
                            MusicSignatures.neteaseEapi("/api/cloudsearch/pc", params))
                            .obj("result").arr("playlists").objects()
                    }
                    Platform.KUGOU -> json("https://msearchretry.kugou.com/api/v3/search/special?keyword=${enc(q)}&page=$page&pagesize=$limit&showtype=10&filter=0&version=7910&sver=2")
                        .obj("data").arr("info").objects()
                    Platform.KUWO -> json("https://search.kuwo.cn/r.s?all=${enc(q)}&pn=${page - 1}&rn=$limit&rformat=json&encoding=utf8&ver=mbox&vipver=MUSIC_8.7.7.0_BCS37&plat=pc&ft=playlist")
                        .arr("abslist").objects()
                    Platform.QISHUI -> error("汽水歌单搜索使用独立适配器")
                    Platform.BILIBILI -> error("哔哩哔哩收藏夹使用独立适配器")
                    Platform.MIGU -> {
                        val now = System.currentTimeMillis().toString()
                        val (deviceId, sign) = MusicSignatures.miguSignature(q, now)
                        val switches = """{"song":0,"album":0,"singer":0,"tagSong":0,"mvSong":0,"bestShow":0,"songlist":1,"lyricSong":0}"""
                        json("https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=1&isCopyright=1&searchSwitch=${enc(switches)}&pageSize=$limit&text=${enc(q)}&pageNo=$page&sort=0&sid=USS",
                            mapOf("uiVersion" to "A_music_3.6.1", "deviceId" to deviceId,
                                "timestamp" to now, "sign" to sign, "channel" to "0146921"))
                            .obj("songListResultData").arr("result").flattenObjects()
                    }
                }
                val items = rows.mapNotNull { item ->
                    val id = item.text("dissid", "id", "specialid", "playlistid", "resId", "playlistId")
                        .ifBlank { item.obj("basic").text("tid", "dissid", "id", "specialid", "playlistid") }
                    val title = item.text("dissname", "specialname", "title", "name", "txt", "playlistName")
                        .ifBlank { item.obj("basic").text("title", "name") }
                    if (id.isBlank() || title.isBlank()) null else MusicCollection(id, title,
                        platform, CollectionKind.PLAYLIST,
                        MusicApi.artworkUrl(item.text("imgurl", "coverImgUrl", "pic", "img", "cover", "img3")
                            .ifBlank { item.obj("basic").obj("cover").text("medium_url", "default_url") }),
                        item.displayField("nickname", "creator", "userName", "username", "nickName", "txt2")
                            .ifBlank { item.obj("creator").displayField("nickname", "nickName", "name") },
                        item.nonnegativeCount("playCount", "playcount", "play_count", "listenNum", "listennum", "listencnt", "playNum", "playcnt")
                            ?: item.optJSONObject("basic")?.nonnegativeCount("listen_num", "listenNum", "visitnum"))
                }.distinctBy { it.id }
                ResultPage(items, if (items.isEmpty() && page == 1) "未找到匹配的公开歌单，请尝试调整关键词" else "",
                    items.isNotEmpty(), page, rows.size >= limit)
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) {
                ResultPage(emptyList(), "${platform.title} 歌单搜索暂不可用：${e.message?.take(90)}", false, page, failed = true)
            }
        }

    /** LX tipSearch.js adapters; suggestions never replace real search results. */
    suspend fun suggestions(platform: Platform, query: String): List<String> =
        kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
            try {
                val q = enc(query.take(80))
                val values = when (platform) {
                    Platform.QQ -> json("https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?is_xml=0&format=json&key=$q&loginUin=0&hostUin=0&inCharset=utf8&outCharset=utf-8&platform=yqq&needNewCode=0",
                        mapOf("Referer" to "https://y.qq.com/portal/player.html"))
                        .obj("data").obj("song").arr("itemlist").objects().map { it.text("name") }
                    Platform.NETEASE -> postForm("https://music.163.com/weapi/search/suggest/web",
                        MusicSignatures.neteaseWeapi(JSONObject().put("s", query.take(80))))
                        .obj("result").arr("songs").objects().map { it.text("name") }
                    Platform.KUGOU -> {
                        val raw = request("https://searchtip.kugou.com/getSearchTip?MusicTipCount=10&keyword=$q",
                            headers = mapOf("Referer" to "https://www.kugou.com/"))
                        val array = runCatching { JSONArray(raw) }.getOrNull()
                            ?: JSONObject(raw).optJSONArray("data") ?: JSONArray()
                        array.optJSONObject(0)?.arr("RecordDatas")?.objects().orEmpty().map { it.text("HintInfo") }
                    }
                    Platform.KUWO -> json("https://tips.kuwo.cn/t.s?corp=kuwo&newver=3&p2p=1&notrace=0&c=mbox&w=$q&encoding=utf8&rformat=json",
                        mapOf("Referer" to "https://www.kuwo.cn/"))
                        .arr("WORDITEMS").objects().map { it.text("RELWORD") }
                    Platform.QISHUI, Platform.BILIBILI -> emptyList<String>()
                    Platform.MIGU -> json("https://music.migu.cn/v3/api/search/suggest?keyword=$q",
                        mapOf("Referer" to "https://music.migu.cn/v3"))
                        .arr("songs").objects().map { it.text("name") }
                }
                values.filter { it.isNotBlank() && it.length <= 80 }.distinct().take(8)
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { emptyList() }
        }

    /** Adapted from LX hotSearch.js per provider, including encrypted WY request. */
    suspend fun hotWords(platform: Platform): ResultPage<String> = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
        try {
            val words = when (platform) {
                Platform.QQ -> {
                    val body = JSONObject().put("comm", JSONObject().put("ct", "19")
                        .put("cv", "1803").put("tmeAppID", "qqmusic").put("uin", "0"))
                        .put("hotkey", JSONObject().put("module", "tencent_musicsoso_hotkey.HotkeyService")
                            .put("method", "GetHotkeyForQQMusicPC")
                            .put("param", JSONObject().put("search_id", "").put("uin", 0)))
                    postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", body,
                        mapOf("Referer" to "https://y.qq.com/portal/player.html"))
                        .obj("hotkey").obj("data").arr("vec_hotkey").objects().map { it.text("query") }
                }
                Platform.NETEASE -> {
                    val params = JSONObject().put("id", "HOT_SEARCH_SONG#@#")
                    postForm("https://music.163.com/eapi/search/chart/detail",
                        MusicSignatures.neteaseEapi("/api/search/chart/detail", params))
                        .obj("data").arr("itemList").objects().map { it.text("searchWord") }
                }
                Platform.KUGOU -> json("https://gateway.kugou.com/api/v3/search/hot_tab?signature=ee44edb9d7155821412d220bcaf509dd&appid=1005&clientver=10026&plat=0")
                    .obj("data").arr("list").objects().flatMap { it.arr("keywords").objects() }
                    .map { it.text("keyword") }
                Platform.KUWO -> json("https://hotword.kuwo.cn/hotword.s?prod=kwplayer_ar_9.3.0.1&corp=kuwo&newver=2&vipver=9.3.0.1&tabid=1&rformat=json&encoding=utf8")
                    .arr("tagvalue").objects().map { it.text("key") }
                Platform.QISHUI, Platform.BILIBILI -> emptyList<String>()
                Platform.MIGU -> json("https://jadeite.migu.cn/music_search/v3/search/hotword")
                    .obj("data").arr("hotwords").optJSONObject(0)?.arr("hotwordList")?.objects().orEmpty()
                    .filter { it.text("resourceType") == "song" }.map { it.text("word") }
            }.filter(String::isNotBlank).distinct().take(20)
            ResultPage(words, if (words.isEmpty()) "平台暂未返回热搜词" else "", words.isNotEmpty())
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) {
            ResultPage(emptyList(), "${platform.title} 热搜词暂不可用：${e.message?.take(65) ?: "接口变化"}", false, failed = true)
        }
    }

    suspend fun tracks(collection: MusicCollection, page: Int = 1): ResultPage<MusicTrack> = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
        if (collection.platform == Platform.QISHUI) return@runInterruptible QishuiProvider.tracks(collection, page)
        if (collection.platform == Platform.BILIBILI) return@runInterruptible BilibiliProvider.tracks(collection, page)
        val requestedPage = page.coerceIn(1, 100)
        try {
            var total = 0
            val rawSongs = when (collection.platform) {
                Platform.QQ -> qqTracks(collection, requestedPage) { total = it }
                Platform.NETEASE -> wyTracks(collection, requestedPage).let { (items, count) -> total = count; items }
                Platform.KUGOU -> kgTracks(collection, requestedPage) { total = it }
                Platform.KUWO -> kwTracks(collection, requestedPage) { total = it }
                Platform.MIGU -> mgTracks(collection, requestedPage) { total = it }
                Platform.QISHUI -> error("汽水歌单使用独立适配器")
                Platform.BILIBILI -> error("哔哩哔哩收藏夹使用独立适配器")
            }
            val songs = rawSongs.distinctBy { it.id }
            ResultPage(songs, if (songs.isEmpty() && requestedPage == 1) "平台没有返回歌曲；请稍后重试或换一个歌单" else "",
                songs.isNotEmpty(), requestedPage,
                requestedPage < 100 && (if (total > 0) requestedPage * DETAIL_PAGE_SIZE < total else rawSongs.size >= DETAIL_PAGE_SIZE)
                    && !(collection.platform == Platform.MIGU && collection.kind == CollectionKind.BOARD), total)
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) {
            ResultPage(emptyList(), "${collection.platform.title} ${collection.name} 歌曲加载失败：${e.message?.take(100) ?: "接口错误"}", false, requestedPage, failed = true)
        }
    }

    private fun qqTracks(col: MusicCollection, page: Int, onTotal: (Int) -> Unit): List<MusicTrack> {
        val response = if (col.kind == CollectionKind.BOARD) {
            // LX resolves period from the QQ charts landing HTML; fall back to a period-less request.
            val period = runCatching {
                val html = request("https://c.y.qq.com/node/pc/wk_v15/top.html")
                val pattern = Regex("data-tid=\"[^\"]*/${Regex.escape(col.id)}\"\\s+data-date=\"([^\"]+)\"")
                pattern.find(html)?.groupValues?.get(1)
            }.getOrNull()
            val param = JSONObject().put("topid", col.id.toIntOrNull() ?: 4)
                .put("offset", (page - 1) * DETAIL_PAGE_SIZE).put("num", DETAIL_PAGE_SIZE)
            if (!period.isNullOrBlank()) param.put("period", period)
            val req = JSONObject().put("toplist", JSONObject().put("module", "musicToplist.ToplistInfoServer")
                .put("method", "GetDetail").put("param", param))
                .put("comm", JSONObject().put("uin", 0).put("format", "json").put("ct", 20).put("cv", 1859))
            postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", req)
        } else return qqPlaylistTracks(col.id, page) { data, legacy ->
            onTotal(qqPlaylistTotal(data, legacy))
        }
        return response.obj("toplist").obj("data").arr("songInfoList")
            .objects().mapNotNull(::qqTrack)
    }

    private fun qqPlaylistTotal(data: JSONObject, legacy: Boolean): Int {
        val count = data.arr("songlist").length()
        val reported = maxOf(data.optInt("songnum", 0), data.optInt("total_song_num", 0),
            data.obj("dirinfo").optInt("songnum", 0))
        return if (legacy && count != DETAIL_PAGE_SIZE) maxOf(reported, count)
            else if (legacy && reported <= count) 0 else reported
    }

    /**
     * LX Mobile's TX songList.js uses uniform_get_Dissinfo and the legacy qzone endpoint.
     * A newer CgiGetDiss envelope is attempted after them when QQ returns an error or
     * changes the body shape. Never equate HTTP 200 with a successful playlist response.
     */
    internal suspend fun previewPlaylist(collection: MusicCollection): Pair<MusicCollection, ResultPage<MusicTrack>> =
        withContext(Dispatchers.IO) {
            if (collection.platform == Platform.KUGOU) {
                return@withContext try {
                    val canonical = if (collection.id.startsWith("kg-gcid-")) collection.copy(
                        id = "kg-global-${kotlinx.coroutines.runInterruptible(Dispatchers.IO) { kgDecodeGcid("gcid_" + collection.id.removePrefix("kg-gcid-")) }}") else collection
                    val result = tracks(canonical)
                    val info = synchronized(kgPlaylistInfoCache) { kgPlaylistInfoCache[canonical.id]?.second }
                    val metadata = if (info != null) canonical.copy(
                        name = info.text("specialname", "name", "list_title").ifBlank { canonical.name },
                        cover = MusicApi.artworkUrl(info.text("imgurl", "pic", "img_size", "img")).ifBlank { canonical.cover },
                        subtitle = info.text("nickname", "list_create_username", "username").ifBlank { canonical.subtitle }
                    ) else canonical
                    metadata to result
                } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (e: Exception) {
                    collection to ResultPage<MusicTrack>(emptyList(), "酷狗歌单解析失败：${e.message?.take(120) ?: "接口错误"}", false, failed = true)
                }
            }
            if (collection.platform != Platform.QQ) return@withContext collection to tracks(collection)
            var metadata = collection
            try {
                var total = 0
                val raw = kotlinx.coroutines.runInterruptible {
                    qqPlaylistTracks(collection.id, 1) { data, legacy ->
                        total = qqPlaylistTotal(data, legacy)
                        val info = if (legacy) data else data.optJSONObject("dirinfo") ?: JSONObject()
                        val title = info.text(if (legacy) "dissname" else "title")
                        val picture = info.text(if (legacy) "logo" else "picurl")
                        val author = info.text(if (legacy) "nickname" else "host_nick")
                        metadata = collection.copy(
                            name = title.ifBlank { collection.name },
                            cover = MusicApi.artworkUrl(picture).ifBlank { collection.cover },
                            subtitle = author.ifBlank { collection.subtitle }
                        )
                    }
                }
                val songs = raw.distinctBy { it.id }
                metadata to ResultPage(songs, if (songs.isEmpty()) "歌单为空或平台未返回歌曲" else "",
                    songs.isNotEmpty(), 1,
                    if (total > 0) total > DETAIL_PAGE_SIZE else raw.size >= DETAIL_PAGE_SIZE, total)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                collection to ResultPage<MusicTrack>(emptyList(), e.message?.take(200) ?: "歌单读取失败", false)
            }
        }

    private val qqLegacySnapshots = object : LinkedHashMap<Long, Pair<Long, JSONObject>>(12, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Pair<Long, JSONObject>>?): Boolean = size > 12
    }

    private fun qqPlaylistTracks(playlistId: String, page: Int,
        onMetadata: ((JSONObject, Boolean) -> Unit)? = null): List<MusicTrack> {
        val id = playlistId.toLongOrNull()?.takeIf { it in 1L..9_007_199_254_740_991L }
            ?: throw IOException("无效的 QQ 音乐歌单 ID")
        val begin = (page - 1) * DETAIL_PAGE_SIZE
        val headers = mapOf(
            "Origin" to "https://y.qq.com",
            "Referer" to "https://y.qq.com/n/yqq/playsquare/$id.html",
        )
        val comm = JSONObject().put("cv", 4747474).put("ct", 24).put("format", "json")
            .put("inCharset", "utf-8").put("outCharset", "utf-8")
            .put("platform", "yqq.json").put("needNewCode", 1).put("uin", 0)
        val errors = mutableListOf<String>()
        var legacyCount = 0
        fun attempt(name: String, request: () -> List<MusicTrack>?): List<MusicTrack>? = try {
            request().also { if (it == null) errors.add("$name 响应内容无效") }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) {
            errors.add("$name ${e.message.orEmpty().take(55)}")
            null
        }
        fun parseResponse(response: JSONObject, envelope: String): List<MusicTrack>? {
            val songs = qqPlaylistSongs(response, envelope, begin) ?: return null
            val data = if (envelope == "cdlist") response.optJSONArray("cdlist")?.optJSONObject(0)
                else response.optJSONObject(envelope)?.optJSONObject("data")
            if (data != null) {
                if (envelope == "cdlist") legacyCount = data.arr("songlist").length()
                onMetadata?.invoke(data, envelope == "cdlist")
            }
            return songs
        }
        fun legacyRequest(): List<MusicTrack>? = attempt("QQ 旧版接口") {
            val url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg" +
                "?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=$id" +
                "&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8" +
                "&notice=0&platform=yqq.json&needNewCode=0"
            val cached = synchronized(qqLegacySnapshots) {
                qqLegacySnapshots[id]?.takeIf { page > 1 && System.currentTimeMillis() - it.first < 180_000L }?.second
            }
            val response = cached ?: json(url, headers)
            parseResponse(response, "cdlist")?.also {
                synchronized(qqLegacySnapshots) { qqLegacySnapshots[id] = System.currentTimeMillis() to response }
            }
        }
        // LX getListDetail first tries the legacy detail CGI; it falls back to uniform_get_Dissinfo.
        val legacy = legacyRequest()
        // The legacy endpoint occasionally returns only the first 100 rows without
        // its original total. Prefer the paginated LX endpoint at that boundary.
        if (legacy != null && legacy.isNotEmpty() &&
            (page > 1 || legacyCount != DETAIL_PAGE_SIZE)) return legacy
        // LX's music.srfDissInfo.aiDissInfo / uniform_get_Dissinfo.
        val modern = attempt("QQ 歌单接口") {
            val param = JSONObject().put("disstid", id).put("userinfo", 1)
                .put("tag", 1).put("orderlist", 1).put("song_begin", begin)
                .put("song_num", DETAIL_PAGE_SIZE).put("onlysonglist", 0)
                .put("enc_host_uin", "")
            val payload = JSONObject().put("comm", comm)
                .put("req_1", JSONObject().put("module", "music.srfDissInfo.aiDissInfo")
                    .put("method", "uniform_get_Dissinfo").put("param", param))
            parseResponse(postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", payload, headers), "req_1")
        }
        if (modern != null && (page > 1 || modern.isNotEmpty())) return modern
        // Compatible musicu request when the LX uniform method returns a business error.
        val alternate = attempt("QQ 歌单兼容接口") {
            val param = JSONObject().put("disstid", id).put("dirid", 0)
                .put("tag", true).put("userinfo", true).put("orderlist", true)
                .put("song_begin", begin).put("song_num", DETAIL_PAGE_SIZE)
                .put("onlysonglist", false)
            val payload = JSONObject().put("comm", comm)
                .put("req_1", JSONObject().put("module", "music.srfDissInfo.DissInfo")
                    .put("method", "CgiGetDiss").put("param", param))
            parseResponse(postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", payload, headers), "req_1")
        }
        if (alternate != null) return alternate
        if (modern != null) return modern
        if (legacy != null) return legacy
        throw IOException("QQ 音乐未提供该公开歌单的有效数据；可能已设为私密或接口调整（${errors.take(2).joinToString("；")}）")
    }

    /** Return null for an invalid envelope, but an empty list for a genuinely empty playlist. */
    internal fun qqPlaylistSongs(
        response: JSONObject, envelope: String, offset: Int = 0,
    ): List<MusicTrack>? {
        if (response.has("code") && response.optInt("code", -1) != 0) return null
        val data = if (envelope == "cdlist") {
            if (response.optInt("subcode", -1) != 0) return null
            response.optJSONArray("cdlist")?.optJSONObject(0)
        } else {
            val section = response.optJSONObject(envelope) ?: return null
            if (section.optInt("code", -1) != 0) return null
            section.optJSONObject("data")
        } ?: return null
        val songList = data.optJSONArray("songlist") ?: return null
        // Some failed/private requests report a nonzero total but omit songs. In that
        // case try LX's fallback instead of accepting a falsely empty playlist.
        if (songList.length() == 0 && data.optInt("total_song_num", 0) > offset) return null
        if (envelope == "cdlist" && maxOf(data.optInt("songnum", songList.length()),
                data.optInt("total_song_num", 0)) > songList.length()) return null
        val rows = songList.objects().let { if (envelope == "cdlist") it.drop(offset).take(DETAIL_PAGE_SIZE) else it }
        val songs = rows.mapNotNull { row ->
            qqTrack(row.optJSONObject("songInfo") ?: row.optJSONObject("songinfo") ?: row.optJSONObject("musicData") ?: row)
        }
        return songs.takeIf { it.isNotEmpty() || rows.isEmpty() }
    }

    private data class WySnapshot(val data: JSONObject, val expires: Long)
    private val wySnapshots = object : LinkedHashMap<String, WySnapshot>(12, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WySnapshot>?): Boolean = size > 12
    }

    private fun wyTracks(col: MusicCollection, page: Int): Pair<List<MusicTrack>, Int> {
        val count = (page * DETAIL_PAGE_SIZE).coerceAtMost(10_000)
        val data = synchronized(wySnapshots) {
            wySnapshots[col.id]?.takeIf { snapshot ->
                val ids = snapshot.data.arr("trackIds").length()
                page > 1 && snapshot.expires > System.currentTimeMillis() &&
                    ids >= minOf(count, snapshot.data.optInt("trackCount", ids))
            }?.data
        } ?: run {
            val linux = runCatching {
                postForm("https://music.163.com/api/linux/forward", MusicSignatures.neteaseLinuxapi(col.id, count))
            }.getOrElse { JSONObject() }
            fun validPlaylist(root: JSONObject): JSONObject? {
                if (root.has("code") && root.optInt("code", -1) != 200) return null
                return (root.optJSONObject("playlist") ?: root.optJSONObject("result"))?.takeIf {
                    it.optJSONArray("trackIds") != null || it.optJSONArray("tracks") != null
                }
            }
            fun available(data: JSONObject) = maxOf(data.arr("trackIds").length(), data.arr("tracks").length())
            fun enough(data: JSONObject) = available(data) >= minOf(count, data.optInt("trackCount", available(data)))
            val first = validPlaylist(linux)
            // Some responses advertise the full count but contain a truncated ID list.
            // Like LX, prefer the complete ID list, then resolve details in small batches.
            val second = if (first != null && enough(first)) null else runCatching {
                val params = JSONObject().put("id", col.id).put("n", count).put("s", 8)
                validPlaylist(postForm("https://music.163.com/weapi/v3/playlist/detail", MusicSignatures.neteaseWeapi(params)))
            }.getOrNull()
            val third = if (listOfNotNull(first, second).any(::enough)) null else runCatching {
                validPlaylist(json("https://music.163.com/api/playlist/detail?id=${enc(col.id)}"))
            }.getOrNull()
            val result = listOfNotNull(first, second, third).maxWithOrNull(
                compareBy<JSONObject> { enough(it) }.thenBy { available(it) })
                ?: throw IOException("网易云未返回公开歌单详情")
            if (result.length() == 0) throw IOException("网易云未返回公开歌单详情")
            if (result.arr("trackIds").length() > 0) synchronized(wySnapshots) {
                wySnapshots[col.id] = WySnapshot(result, System.currentTimeMillis() + 180_000L)
            }
            result
        }
        val offset = (page - 1) * DETAIL_PAGE_SIZE
        val ids = data.arr("trackIds").objects().map { it.text("id") }.filter(String::isNotBlank)
        val tracks = data.arr("tracks").objects()
        val total = maxOf(ids.size, data.optInt("trackCount", tracks.size), tracks.size)
        val expected = minOf(DETAIL_PAGE_SIZE, (total - offset).coerceAtLeast(0))
        if (ids.isEmpty()) {
            if (tracks.drop(offset).take(DETAIL_PAGE_SIZE).size < expected)
                throw IOException("网易云仅返回部分歌曲且缺少完整 ID，请重试")
            return tracks.drop(offset).take(DETAIL_PAGE_SIZE).mapNotNull(::wyTrack) to total
        }
        val wanted = ids.drop(offset).take(DETAIL_PAGE_SIZE)
        if (wanted.size < expected) throw IOException("网易云歌单 ID 列表不完整，请重试")
        val indexed = tracks.associateBy { it.text("id") }.toMutableMap()
        val missing = wanted.filterNot { it in indexed }
        if (missing.isNotEmpty()) {
            // LX wy/musicDetail.js: request missing song metadata in bounded batches.
            for (batch in missing.chunked(100)) {
                val c = JSONArray().apply { batch.forEach { put(JSONObject().put("id", it)) } }
                val params = JSONObject().put("c", c.toString()).put("ids", JSONArray(batch).toString())
                val result = postForm("https://music.163.com/weapi/v3/song/detail", MusicSignatures.neteaseWeapi(params))
                if (result.optInt("code", -1) != 200) throw IOException("网易云歌曲详情补全失败")
                result.arr("songs").objects().forEach { indexed[it.text("id")] = it }
            }
        }
        if (wanted.isEmpty() && offset < total) throw IOException("网易云歌单 ID 列表不完整，请重试")
        return wanted.mapNotNull { indexed[it]?.let(::wyTrack) } to total
    }

    private fun kgEnrichHashes(hashes: List<String>): List<MusicTrack> {
        val enriched = runCatching {
            val body = JSONObject().put("area_code", "1").put("show_privilege", 1)
                .put("show_album_info", "1").put("appid", 1005).put("clientver", 11451)
                .put("mid", "1").put("dfid", "-").put("clienttime", System.currentTimeMillis())
                .put("key", "OIlwieks28dk2k092lksi2UIkp")
                .put("fields", "album_info,author_name,audio_info,ori_audio_name,base,songname")
            val list = JSONArray()
            hashes.forEach { list.put(JSONObject().put("hash", it)) }
            body.put("data", list)
            postJson("https://gateway.kugou.com/v2/album_audio/audio", body,
                mapOf("KG-THash" to "13a3164", "KG-RC" to "1", "KG-Fake" to "0",
                    "KG-RF" to "00869891", "x-router" to "kmr.service.kugou.com"))
        }.getOrNull()
        val data = enriched?.optJSONObject("data")?.optJSONArray("data") ?: enriched?.optJSONArray("data") ?: JSONArray()
        return (0 until data.length()).mapNotNull { i ->
            val a = data.optJSONArray(i)
            if (a != null) a.optJSONObject(0) else data.optJSONObject(i)
        }.mapNotNull(::kgTrack)
    }

    private fun kgShareRows(rows: List<JSONObject>): List<MusicTrack> {
        val hashes = rows.map { it.text("hash", "FileHash") }.filter(String::isNotBlank).distinct()
        val enriched = if (hashes.isNotEmpty()) kgEnrichHashes(hashes) else emptyList()
        val byHash = enriched.mapNotNull { song ->
            val hash = runCatching { JSONObject(song.extra).text("hash") }.getOrDefault("")
            hash.takeIf(String::isNotBlank)?.lowercase()?.let { it to song }
        }.toMap()
        return rows.mapNotNull { row ->
            byHash[row.text("hash", "FileHash").lowercase()] ?: kgTrack(row)
        }.ifEmpty { enriched }
    }

    private val kgToken = Regex("[A-Za-z0-9_-]{1,70}")
    private val kgMobileHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (iPhone; CPU iPhone OS 11_0 like Mac OS X) AppleWebKit/604.1.38 (KHTML, like Gecko) Version/11.0 Mobile/15A372 Safari/604.1",
        "Referer" to "https://m3ws.kugou.com/share/index.php")
    private val kgGcidCache = object : LinkedHashMap<String, Pair<Long, String>>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, String>>?): Boolean = size > 64
    }
    private val kgPlaylistInfoCache = object : LinkedHashMap<String, Pair<Long, JSONObject>>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, JSONObject>>?): Boolean = size > 24
    }

    // LX kg/songList.js decodeGcid/createHttp: status + data/info envelope.
    private fun kgPayload(root: JSONObject): JSONObject {
        for (key in listOf("errcode", "error_code", "err_code")) {
            if (root.has(key) && root.optInt(key, -1) != 0) throw IOException("酷狗分享接口返回错误 ($key=${root.optInt(key, -1)})")
        }
        return root.optJSONObject("data") ?: if (root.has("list") || root.has("global_collection_id")) root
        else root.optJSONObject("info") ?: root
    }

    internal fun kgDecodedGlobalId(root: JSONObject): String? {
        return try {
            val data = kgPayload(root)
            data.arr("list").optJSONObject(0)?.text("global_collection_id")?.takeIf { kgToken.matches(it) }
        } catch (_: IOException) { null }
    }

    private fun kgDecodeGcid(gcid: String): String {
        require(gcid.matches(Regex("gcid_[A-Za-z0-9_]{1,65}"))) { "酷狗 GCID 无效" }
        synchronized(kgGcidCache) {
            kgGcidCache[gcid]?.takeIf { System.currentTimeMillis() - it.first in 0..600_000L }?.let { return it.second }
        }
        // Exact body bytes must be signed and sent unchanged. Reference: both supplied LX mobile versions.
        val params = "dfid=-&appid=1005&mid=0&clientver=20109&clienttime=640612895&uuid=-"
        val body = JSONObject().put("ret_info", 1).put("data", JSONArray().put(
            JSONObject().put("id", gcid).put("id_type", 2))).toString()
        val signature = MusicSignatures.kugouSignature(params, body = body)
        val root = JSONObject(request("https://t.kugou.com/v1/songlist/batch_decode?$params&signature=$signature", "POST", body,
            mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android 10; HUAWEI HMA-AL00) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/83.0.4103.106 Mobile Safari/537.36",
                "Referer" to "https://m.kugou.com/")))
        val global = kgDecodedGlobalId(root) ?: throw IOException("GCID 转换未返回公开歌单编号")
        synchronized(kgGcidCache) { kgGcidCache[gcid] = System.currentTimeMillis() to global }
        return global
    }

    private fun kgRememberInfo(id: String, info: JSONObject) {
        if (info.length() != 0) synchronized(kgPlaylistInfoCache) { kgPlaylistInfoCache[id] = System.currentTimeMillis() to info }
    }

    // LX getListDetailByGcidChain uses 50 rows per request. Adapt to our 100-row pages
    // without changing the page contract or silently dropping the second half.
    private fun kgMixedTracks(col: MusicCollection, page: Int, onTotal: (Int) -> Unit): List<MusicTrack> {
        val (global, chain) = PlaylistLinks.mixedParts(col.id) ?: throw IOException("酷狗混合分享编号无效")
        val headers = kgMobileHeaders + mapOf("mid" to "1586163263991", "clienttime" to "1586163263991", "dfid" to "-")
        fun fetch(index: Int): JSONObject {
            val params = "srcappid=2919&clientver=20000&clienttime=1789566751657&mid=1789566751657&uuid=1789566751657&dfid=-&listid=15&type=0&pagesize=50&global_collection_id=${enc(global)}&page=$index&share_type=collect&appid=1058&chain=${enc(chain)}"
            return kgPayload(json("https://m3ws.kugou.com/v2/zlist/list?$params&signature=${MusicSignatures.kugouSignature(params, web = true)}", headers))
        }
        val firstPage = (page - 1) * 2 + 1
        val first = fetch(firstPage)
        val info = first.arr("info").optJSONObject(0) ?: throw IOException("酷狗混合歌单未返回信息")
        val count = info.optInt("count", 0)
        onTotal(count)
        val rows = first.obj("list").optJSONArray("info") ?: throw IOException("酷狗混合歌单未返回歌曲")
        val all = rows.objects().toMutableList()
        if (all.isEmpty() && count > (firstPage - 1) * 50) throw IOException("酷狗混合歌单歌曲数据不完整")
        if (count > firstPage * 50 || (count <= 0 && rows.length() >= 50)) {
            val second = fetch(firstPage + 1).obj("list").optJSONArray("info") ?: throw IOException("酷狗歌单分页缺失")
            all.addAll(second.objects())
        }
        kgRememberInfo(col.id, info)
        return kgShareRows(all)
    }

    private fun kgSharedTracks(col: MusicCollection, page: Int, onTotal: (Int) -> Unit): List<MusicTrack> {
        val mobileHeaders = kgMobileHeaders
        if (col.id.startsWith("kg-gcid-")) {
            val global = kgDecodeGcid("gcid_" + col.id.removePrefix("kg-gcid-"))
            return kgSharedTracks(col.copy(id = "kg-global-$global"), page, onTotal)
        }
        if (col.id.startsWith("kg-mix-")) {
            val mixed = PlaylistLinks.mixedParts(col.id) ?: throw IOException("酷狗混合歌单编号无效")
            try { return kgMixedTracks(col, page, onTotal) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) {
                return kgSharedTracks(col.copy(id = "kg-global-${mixed.first}"), page, onTotal)
            }
        }
        if (col.id.startsWith("kg-code-")) {
            val code = col.id.removePrefix("kg-code-")
            val body = JSONObject().put("appid", 1001).put("clientver", 9020)
                .put("mid", "21511157a05844bd085308bc76ef3343").put("clienttime", 640612895)
                .put("key", "36164c4015e704673c588ee202b9ecb8").put("data", code)
            val result = kgPayload(postJson("https://t.kugou.com/command/", body,
                mobileHeaders + mapOf("KG-RC" to "1", "KG-THash" to "network_super_call.cpp:3676261689:379")))
            val info = result.obj("info")
            val global = info.text("global_collection_id")
            if (global.matches(Regex("[A-Za-z0-9_-]{1,70}")))
                return kgSharedTracks(col.copy(id = "kg-global-$global"), page, onTotal)
            val special = info.text("id")
            if (info.optInt("type") == 2 && special.matches(Regex("[0-9]{1,20}")))
                return kgTracks(col.copy(id = special), page, onTotal)
            val list = result.optJSONArray("list") ?: throw IOException("酷狗码没有返回公开歌单数据")
            onTotal(list.length())
            return kgShareRows(list.objects().drop((page - 1) * DETAIL_PAGE_SIZE).take(DETAIL_PAGE_SIZE))
        }
        if (col.id.startsWith("kg-chain-")) {
            val chain = col.id.removePrefix("kg-chain-")
            val result = kgPayload(json("https://m.kugou.com/schain/transfer?pagesize=$DETAIL_PAGE_SIZE&chain=${enc(chain)}&su=1&page=$page", mobileHeaders))
            val global = result.text("global_collection_id")
            if (result.optJSONArray("list") == null && result.obj("list").optJSONArray("info") == null && global.matches(kgToken))
                return kgSharedTracks(col.copy(id = "kg-global-$global"), page, onTotal)
            val rows = result.optJSONArray("list") ?: result.obj("list").optJSONArray("info")
                ?: throw IOException("酷狗分享链未返回歌单数据")
            val info = result.optJSONObject("info") ?: result.arr("info").optJSONObject(0) ?: JSONObject()
            kgRememberInfo(col.id, info)
            onTotal(info.optInt("count", 0))
            return kgShareRows(rows.objects())
        }
        val global = col.id.removePrefix("kg-global-")
        if (!global.matches(Regex("[A-Za-z0-9_-]{1,70}"))) throw IOException("酷狗全局歌单 ID 无效")
        // LX's signed public special-info and song endpoints, HTTPS only.
        val timestamp = System.currentTimeMillis()
        val common = "srcappid=2919&clientver=20000&clienttime=$timestamp&mid=$timestamp&uuid=$timestamp&dfid=-&appid=1058"
        val infoParams = "$common&specialid=0&global_specialid=${enc(global)}&format=json"
        // Metadata failure should not prevent an otherwise readable public playlist.
        val info = synchronized(kgPlaylistInfoCache) {
            kgPlaylistInfoCache[col.id]?.takeIf { System.currentTimeMillis() - it.first in 0..180_000L }?.second
        } ?: try {
            kgPayload(json("https://mobiles.kugou.com/api/v5/special/info_v2?$infoParams&signature=${MusicSignatures.kugouSignature(infoParams, web = true)}",
                mobileHeaders + mapOf("mid" to "$timestamp", "clienttime" to "$timestamp", "dfid" to "-"))).also { kgRememberInfo(col.id, it) }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { JSONObject() }
        onTotal(info.optInt("songcount", 0))
        val songParams = "specialid=0&need_sort=1&module=CloudMusic&clientver=11409&pagesize=$DETAIL_PAGE_SIZE&global_collection_id=${enc(global)}&userid=0&page=$page&type=1&area_code=1&appid=1005"
        val data = kgPayload(json("https://pubsongscdn.tx.kugou.com/v2/get_other_list_file?$songParams&signature=${MusicSignatures.kugouSignature(songParams)}", mobileHeaders))
        val rows = data.optJSONArray("info") ?: data.optJSONArray("list") ?: data.optJSONObject("list")?.optJSONArray("info")
            ?: throw IOException("酷狗全局歌单接口未返回歌曲")
        return kgShareRows(rows.objects())
    }

    private fun kgTracks(col: MusicCollection, page: Int, onTotal: (Int) -> Unit): List<MusicTrack> {
        if (col.kind == CollectionKind.BOARD) {
            // LX's old mobilecdnbj endpoint was HTTP-only in the bundled source.
            // Requesting it via HTTPS causes an expected hostname/certificate mismatch;
            // never disable hostname verification. Use Kugou's HTTPS mobile JSON endpoint.
            val result = json("https://m.kugou.com/rank/info/?rankid=${enc(col.id)}&page=$page&json=true")
            val records = result.obj("songs").arr("list").objects()
                .ifEmpty { result.obj("data").arr("info").objects() }
            if (records.isEmpty()) throw IOException("酷狗 HTTPS 榜单未返回歌曲，请稍后重试")
            return records.mapNotNull(::kgTrack)
        }
        if (col.id.startsWith("kg-")) return kgSharedTracks(col, page, onTotal)
        // LX Music kg/songList.js: read special HTML -> extract hashes -> query audio metadata.
        val source = runCatching {
            val html = request("https://www.kugou.com/yy/special/single/${enc(col.id)}.html")
            val match = Regex("global\\.data\\s*=\\s*(\\[[^;]*]);", RegexOption.DOT_MATCHES_ALL).find(html)
                ?: throw IOException("酷狗歌单没有提供歌曲哈希")
            JSONArray(match.groupValues[1])
        }.getOrNull()
        val raw = source?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
        if (raw.isNotEmpty()) {
            onTotal(raw.size)
            val hashes = raw.drop((page - 1) * DETAIL_PAGE_SIZE).take(DETAIL_PAGE_SIZE)
                .map { it.text("hash") }.filter(String::isNotBlank).distinct()
            if (hashes.isNotEmpty()) {
                val list = kgEnrichHashes(hashes)
                if (list.isNotEmpty()) return list
            }
            // HTML often provides song names and hashes without a second metadata call.
            val subset = raw.drop((page - 1) * DETAIL_PAGE_SIZE).take(DETAIL_PAGE_SIZE).mapNotNull(::kgTrack)
            if (subset.isNotEmpty()) return subset
        }
        // HTTPS fallback to Kugou's mobile special-song metadata endpoint.
        val result = json("https://mobiles.kugou.com/api/v3/special/song?specialid=${enc(col.id)}&page=$page&pagesize=$DETAIL_PAGE_SIZE&version=9108")
        onTotal(result.obj("data").optInt("total", 0))
        return result.obj("data").arr("info").objects().ifEmpty { result.obj("data").arr("songs").objects() }
            .mapNotNull(::kgTrack)
    }

    private fun kwTracks(col: MusicCollection, page: Int, onTotal: (Int) -> Unit): List<MusicTrack> {
        if (col.kind == CollectionKind.BOARD) {
            val req = JSONObject().put("uid", "").put("devId", "").put("sFrom", "kuwo_sdk")
                .put("user_type", "AP").put("carSource", "kwplayercar_ar_6.0.1.0_apk_keluze.apk")
                .put("id", col.id).put("pn", page - 1).put("rn", DETAIL_PAGE_SIZE)
            val raw = request("https://wbd.kuwo.cn/api/bd/bang/bang_info?${MusicSignatures.kuwoParam(req)}")
            val decoded = MusicSignatures.kuwoDecode(raw.trim().removeSurrounding("\""))
            return decoded.obj("data").arr("musiclist").objects().mapNotNull(::kwTrack)
        }
        if (col.id.startsWith("kw-bd-")) {
            val match = Regex("kw-bd-([45])-([0-9]{1,20})").matchEntire(col.id)
                ?: throw IOException("波点歌单 ID 无效")
            val (source, playlistId) = match.destructured
            val requestId = java.util.UUID.randomUUID().toString().replace("-", "")
            val root = json("https://bd-api.kuwo.cn/api/service/playlist/$playlistId/musicList?reqId=$requestId&source=$source&pn=$page&rn=$DETAIL_PAGE_SIZE",
                mapOf("plat" to "h5", "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/86.0 Safari/537.36"))
            if (root.optInt("code", -1) != 200) throw IOException("波点音乐未返回公开歌单")
            val data = root.obj("data")
            onTotal(data.optInt("total", 0))
            return data.arr("list").objects().mapNotNull(::kwTrack)
        }
        var id = col.id.substringAfterLast("__")
        if (col.id.startsWith("digest-5__")) {
            val info = json("https://qukudata.kuwo.cn/q.k?op=query&cont=ninfo&node=${enc(id)}&pn=0&rn=1&fmt=json&src=mbox&level=2")
            id = info.arr("child").optJSONObject(0)?.text("sourceid").orEmpty()
            if (id.isBlank()) throw IOException("酷我 digest-5 歌单未返回实际 ID")
        } else if (col.id.startsWith("digest-13__")) throw IOException("该酷我类型为专辑，暂不支持作为歌单导入")
        val url = "https://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=${enc(id)}&pn=${page - 1}&rn=$DETAIL_PAGE_SIZE&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1"
        fun rows(root: JSONObject): JSONArray? = root.optJSONArray("musiclist") ?: root.obj("data").optJSONArray("musicList")
        val legacy = runCatching { json(url) }.getOrNull()
        val root = legacy?.takeIf { rows(it)?.length()?.let { n -> n > 0 } == true ||
            (page > 1 && rows(it) != null) } ?: json("https://www.kuwo.cn/api/www/playlist/playListInfo?pid=${enc(id)}&pn=$page&rn=$DETAIL_PAGE_SIZE")
        onTotal(root.optInt("total", root.obj("data").optInt("total", 0)))
        return (rows(root) ?: throw IOException("酷我未返回公开歌单歌曲")).objects().mapNotNull(::kwTrack)
    }

    private fun mgTracks(col: MusicCollection, page: Int, onTotal: (Int) -> Unit): List<MusicTrack> {
        val url = if (col.kind == CollectionKind.BOARD)
            "https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/querycontentbyId.do?columnId=${enc(col.id)}&needAll=0&pageNo=$page&pageSize=$DETAIL_PAGE_SIZE"
        else "https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/song/v2.0?pageNo=$page&pageSize=$DETAIL_PAGE_SIZE&playlistId=${enc(col.id)}"
        val root = json(url, mapOf("channel" to "0146921", "Referer" to "https://m.music.migu.cn/"))
        if (col.kind == CollectionKind.PLAYLIST) onTotal(root.obj("data").optInt("totalCount", 0))
        val rows = if (col.kind == CollectionKind.BOARD) root.obj("columnInfo").arr("contents").objects().map { it.obj("objectInfo") }
            else root.obj("data").arr("songList").objects()
        return rows.mapNotNull(::mgTrack)
    }
}
