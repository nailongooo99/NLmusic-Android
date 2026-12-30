package com.apple.android.music

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.security.SecureRandom
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Qishui provider adapter. Reference behavior: Coda QishuiMusicAPI.swift;
 * qishui-api qishuiClient.js; libresoda docs/QR-LOGIN.md (2026-11).
 *
 * Provider requests remain on HTTPS. An explicitly consented signer may sign
 * selected playback/reporting requests; protected media is never decrypted.
 */
internal object QishuiProvider {
    private const val PC = "https://api.qishui.com"
    private const val APP = "https://beta-luna.douyin.com"
    private val sessionNames = setOf("sessionid", "sessionid_ss")
    private val profileNames = setOf("sessionid", "sessionid_ss", "sid_guard", "sid_tt",
        "uid_tt", "uid_tt_ss", "ssid_ucp_v1", "ssid_ucp_v1_ss", "session_tlb_tag",
        "odin_tt", "passport_csrf_token", "passport_csrf_token_default")
    private val baseQuery = mapOf("aid" to "386088")
    private val unsignedTrackCooldown = java.util.concurrent.atomic.AtomicLong(0L)
    private const val TRACK_COOLDOWN_MS = 10 * 60_000L
    private val passport = baseQuery + mapOf("passport_jssdk_version" to "2.4.13",
        "passport_jssdk_type" to "normal", "is_from_ttaccountsdk" to "1")
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS).build()

    internal fun reportingEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences("qishui_play_report_v1", Context.MODE_PRIVATE)
            .getBoolean("enabled", true)

    internal fun setReportingEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences("qishui_play_report_v1", Context.MODE_PRIVATE)
            .edit().putBoolean("enabled", enabled).apply()
    }

    internal fun reportingDevice(context: Context): Pair<String, String>? {
        val active = MusicAccountVault.qishuiSession()?.let { MusicAccountVault.signerFor(it) }
        if (active != null) return active.deviceId to active.deviceId
        return localReportingDevice(context)
    }

    internal fun localReportingDevice(context: Context): Pair<String, String>? {
        val prefs = context.applicationContext.getSharedPreferences("qishui_qr_device_v1", Context.MODE_PRIVATE)
        val did = prefs.getString("device_id", null) ?: return null
        val iid = prefs.getString("install_id", null) ?: return null
        return if (did.matches(Regex("[1-9][0-9]{15}")) &&
            iid.matches(Regex("[1-9][0-9]{14}"))) did to iid else null
    }

    internal fun reportBusiness(path: String, payload: JSONObject, cookie: String,
                                device: Pair<String, String>) {
        require(path in setOf("/luna/pc/action", "/luna/pc/me/recently-played-media"))
        request(path, mapOf("device_id" to device.first, "iid" to device.second,
            "install_id" to device.second), payload = payload, cookie = cookie)
    }

    internal fun reportTelemetry(payload: JSONObject) {
        val text = payload.toString()
        val md5 = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it.toInt() and 0xff) }
        val request = Request.Builder().url("https://mcs.zijieapi.com/v1/json")
            .header("X-SS-STUB", md5)
            .post(text.toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("汽水播放埋点 HTTP ${response.code}")
        }
    }

    internal fun resetLoginDevice(context: Context): Boolean =
        context.applicationContext.getSharedPreferences("qishui_qr_device_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()

    private fun JSONObject.text(vararg keys: String): String = keys.firstNotNullOfOrNull { key ->
        optString(key).takeIf { it.isNotBlank() && it != "null" }
    }.orEmpty()
    private fun JSONObject.flag(key: String): Boolean = text(key).lowercase() in setOf("true", "1")
    private fun JSONObject.obj(key: String): JSONObject? = optJSONObject(key)
    private fun JSONObject.rows(key: String): List<JSONObject> =
        optJSONArray(key)?.let { array -> (0 until array.length()).mapNotNull(array::optJSONObject) }.orEmpty()
    private fun body(root: JSONObject) = root.obj("data") ?: root
    private fun fail(message: String): Nothing = throw AccountLoginError(message)

    private fun request(path: String, query: Map<String, String> = emptyMap(),
                        payload: JSONObject? = null, cookie: String? = null,
                        app: Boolean = false, form: Map<String, String>? = null,
                        transport: OkHttpClient = client,
                        extraHeaders: Map<String, String> = emptyMap(),
                        businessCheck: Boolean = true, useSigner: Boolean = true): JSONObject {
        require(path.startsWith("/") && !path.contains("..") && !path.contains('?'))
        // The final business request always targets the original provider HTTPS origin.
        require(!app || cookie.isNullOrBlank())
        val signer = if (useSigner && !app && form == null && QishuiAuthorizedSigner.eligible(path, payload, cookie))
            MusicAccountVault.signerFor(cookie.orEmpty()) else null
        val signingQuery = signer?.let(QishuiAuthorizedSigner::businessQuery).orEmpty()
        val url = ((if (app) APP else PC) + path).toHttpUrl().newBuilder().apply {
            (baseQuery + query + signingQuery).forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        val builder = Request.Builder().url(url).header("Accept", "application/json")
            .header("User-Agent", "Mozilla/5.0 NailongMusic/3.4")
        extraHeaders.forEach { (name, value) -> builder.header(name, value) }
        if (!cookie.isNullOrBlank()) {
            require(cookie.length <= 40_000 && !cookie.contains('\r') && !cookie.contains('\n'))
            builder.header("Cookie", cookie)
        }
        val exactBody = payload?.toString()
        if (signer != null) {
            builder.header("User-Agent", QishuiAuthorizedSigner.PC_USER_AGENT)
                .header("x-luna-background-type", "foreground")
                .header("x-luna-is-background-req", "0")
                .header("x-luna-is-local-user", if (path == "/luna/pc/track_v2") "0" else "1")
            if (exactBody != null) builder.header("Content-Type", "application/json; charset=utf-8")
                .header("X-SS-STUB", QishuiAuthorizedSigner.bodyHash(exactBody))
        }
        when {
            form != null -> builder.post(FormBody.Builder().apply {
                form.forEach { (key, value) -> add(key, value) }
            }.build())
            exactBody != null -> builder.post(exactBody.toRequestBody(
                (if (signer != null) "application/json; charset=utf-8" else "application/json").toMediaType()))
            else -> builder.get()
        }
        val original = builder.build()
        val outgoing = if (signer != null)
            QishuiAuthorizedSigner.sign(original, exactBody.orEmpty(), signer) else original
        if (signer != null && MusicAccountVault.signerFor(cookie.orEmpty()) !== signer)
            fail("汽水签名授权已变化")
        val requestTransport = if (signer != null)
            transport.newBuilder().retryOnConnectionFailure(false).build() else transport
        return requestTransport.newCall(outgoing).execute().use { response ->
            RuntimeLog.event("qishui.http", "path=$path http=${response.code} signed=${signer != null}")
            if (!response.isSuccessful) fail("汽水接口 HTTP ${response.code}")
            val source = response.body?.source() ?: fail("汽水接口返回空响应")
            if (source.request(2L * 1024 * 1024 + 1)) fail("汽水接口响应过大")
            val raw = source.readUtf8().removePrefix("\uFEFF").trim()
            if (raw.isEmpty()) {
                if (path == "/luna/pc/track_v2" && signer == null) {
                    unsignedTrackCooldown.set(android.os.SystemClock.elapsedRealtime() + TRACK_COOLDOWN_MS)
                    RuntimeLog.event("qishui.play", "unsigned track_v2 empty response; cooldown=${TRACK_COOLDOWN_MS}ms")
                }
                fail("汽水接口 HTTP ${response.code} 返回空响应；请检查账号及接口授权")
            }
            if (!raw.startsWith("{")) fail("汽水接口 HTTP ${response.code} 未返回 JSON；请检查接口授权")
            val data = try { JSONObject(raw) } catch (_: org.json.JSONException) {
                fail("汽水接口 HTTP ${response.code} 返回无效 JSON")
            }
            if (businessCheck && data.has("status_code") && data.optInt("status_code", -1) != 0) {
                val code = data.optInt("status_code", -1)
                RuntimeLog.event("qishui.http", "path=$path businessStatus=$code")
                fail(when (code) {
                    1000003 -> "汽水平台返回未登录（1000003），请在账号设置检查会话"
                    1000005 -> "汽水接口拒绝本次请求（1000005）；登录成功不代表该接口已授权。请检查现有签名授权或稍后重试"
                    else -> "汽水平台拒绝请求（$code），请检查登录及接口授权"
                })
            }
            if (path == "/luna/pc/track_v2" && signer == null) unsignedTrackCooldown.set(0L)
            data
        }
    }

    private fun image(value: Any?, depth: Int = 0): String {
        if (depth > 5) return ""
        val raw = when (value) {
            is String -> value
            is JSONObject -> {
                val uri = value.text("uri")
                val template = value.text("template_prefix")
                val urls = value.optJSONArray("urls") ?: value.optJSONArray("url_list")
                val url = urls?.let { array -> (0 until array.length()).asSequence().map { array.optString(it) }
                    .firstOrNull { it.isNotBlank() && it != "null" } }.orEmpty()
                when {
                    uri.isNotBlank() && template.isNotBlank() && !uri.contains("://") ->
                        "https://p3-luna.douyinpic.com/img/$uri~$template-resize:960:960.png"
                    url.isNotBlank() && url.endsWith("/") && !url.contains(uri) -> url + uri
                    url.isNotBlank() -> url
                    else -> value.text("url", "uri")
                }
            }
            is JSONArray -> (0 until value.length()).asSequence().map { image(value.opt(it), depth + 1) }
                .firstOrNull(String::isNotBlank).orEmpty()
            else -> ""
        }
        return MusicApi.artworkUrl(raw)
    }
    private fun entityTrack(resource: JSONObject): JSONObject? {
        val entity = resource.obj("entity") ?: resource
        return entity.obj("track_wrapper")?.obj("track") ?: entity.obj("track")
            ?: entity.takeIf { it.text("id").isNotBlank() && it.has("name") && (it.has("artists") || it.has("album")) }
    }
    internal fun track(resource: JSONObject): MusicTrack? {
        val item = entityTrack(resource) ?: return null
        val id = item.text("id").takeIf { it.matches(Regex("[0-9]{1,25}")) } ?: return null
        val title = item.text("name").ifBlank { return null }
        val album = item.obj("album")
        val artist = item.rows("artists").map {
            it.text("name", "simple_display_name").ifBlank { it.obj("user_info")?.text("nickname").orEmpty() }
        }.filter(String::isNotBlank).joinToString(" / ")
        val entity = resource.obj("entity") ?: resource
        val wrapper = entity.obj("track_wrapper")
        val cover = listOf(album?.opt("url_cover"), album?.opt("cover_url"), item.opt("url_cover"),
            item.opt("cover_url"), wrapper?.opt("url_cover"), wrapper?.opt("cover_url"),
            resource.obj("style")?.opt("cover_url_list"))
            .asSequence().map { image(it) }.firstOrNull(String::isNotBlank).orEmpty()
        return MusicTrack(id, title, artist, Platform.QISHUI, cover,
            duration = item.optLong("duration", item.optLong("duration_ms")).coerceAtLeast(0),
            extra = JSONObject().put("artistRefs", nativeArtistRefs(item.optJSONArray("artists")))
                .put("albumName", album?.text("name").orEmpty())
                .put("albumId", album?.text("id").orEmpty())
                 .put("qishuiVip", item.flag("is_vip") || item.flag("vip") || item.flag("vip_required") ||
                     item.obj("label_info")?.flag("is_vip") == true).toString())
    }
    private fun playlist(resource: JSONObject, kind: CollectionKind = CollectionKind.PLAYLIST): MusicCollection? {
        val entity = resource.obj("entity") ?: resource
        val item = entity.obj("playlist") ?: entity
        val id = item.text("id").takeIf { it.matches(Regex("[0-9]{1,25}")) } ?: return null
        val title = item.text("public_title", "title", "name").ifBlank { return null }
        return MusicCollection(id, title, Platform.QISHUI, kind,
            image(item.opt("url_cover") ?: item.opt("cover_url")),
            item.text("count_tracks", "track_count").takeIf(String::isNotBlank)?.let { "$it 首" }.orEmpty(),
            item.nonnegativeCount("play_count") ?: item.optJSONObject("stats")?.nonnegativeCount("count_played"))
    }
    fun baselineCharts(): List<MusicCollection> =
        listOf("7036274230471712007" to "热歌榜", "7060812597884869927" to "新歌榜",
            "7061475546400005410" to "欧美榜", "7415959718721494311" to "音乐人歌曲榜")
            .mapIndexed { index, (id, name) ->
                val cover = listOf("discover-mix-tophits", "discover-mix-newcharts", "discover-mix-ushits").getOrNull(index)
                    ?.let { "https://p3-luna.douyinpic.com/img/tos-cn-i-b829550vbb/$it~tplv-b829550vbb-resize:960:960.png" }.orEmpty()
                MusicCollection(id, name, Platform.QISHUI, CollectionKind.BOARD, cover = cover)
            }

    private fun <T> cursorPage(page: Int, fetch: (String) -> JSONObject, rows: (JSONObject) -> List<T>): ResultPage<T> {
        var cursor = ""
        val seen = mutableSetOf<String>()
        val requested = page.coerceIn(1, 20)
        for (index in 1..requested) {
            if (!seen.add(cursor)) fail("汽水接口返回重复分页游标")
            val data = body(fetch(cursor))
            val next = data.text("next_cursor", "cursor")
            val more = data.flag("has_more") && next.isNotBlank() && next != cursor
            if (index == requested) {
                val items = rows(data)
                return ResultPage(items, if (items.isEmpty()) "汽水音乐暂未返回数据" else "",
                    true, requested, more && requested < 20, data.optInt("total_num"))
            }
            if (!more) return ResultPage(emptyList(), "已到最后一页", true, requested, false)
            cursor = next
        }
        return ResultPage(emptyList(), "分页结束", true, requested)
    }
    private inline fun <T> result(page: Int = 1, block: () -> ResultPage<T>): ResultPage<T> =
        try { block() }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) { ResultPage(emptyList(), "汽水音乐：${e.message.orEmpty().take(90)}",
            false, page, failed = true) }

    private fun searchPage(kind: String, keyword: String, cursor: String): JSONObject {
        val cookie = MusicAccountVault.qishuiSession()
        val root = body(request("/luna/pc/search/$kind", mapOf("q" to keyword, "cursor" to cursor, "count" to "20"), cookie = cookie))
        if (MusicAccountVault.qishuiSession() != cookie) fail("汽水账号已变化，请重新搜索")
        val groups = root.rows("result_groups")
        val first = groups.firstOrNull { it.flag("has_more") } ?: groups.firstOrNull()
        if (groups.isEmpty()) {
            if (root.has("result_groups") || root.has("results") || root.has("tracks") || root.has("playlists")) return root
            fail("汽水搜索接口未返回结果结构，请检查账号及已配置的签名授权")
        }
        return JSONObject().put("results", JSONArray(groups.flatMap { it.rows("data") }))
            .put("has_more", first?.takeIf { it.has("has_more") }?.flag("has_more") ?: root.flag("has_more"))
            .put("next_cursor", first?.text("next_cursor").orEmpty().ifBlank { root.text("next_cursor", "cursor") })
    }
    fun search(keyword: String, page: Int): ResultPage<MusicTrack> = result(page) {
        cursorPage(page, { cursor -> searchPage("track", keyword, cursor) }) { data ->
            (data.rows("results") + data.rows("tracks")).mapNotNull(::track).distinctBy { it.id }
        }
    }
    fun searchPlaylists(keyword: String, page: Int): ResultPage<MusicCollection> = result(page) {
        cursorPage(page, { cursor -> searchPage("playlist", keyword, cursor) }) { data ->
            (data.rows("results") + data.rows("playlists")).mapNotNull { playlist(it) }.distinctBy { it.id }
        }
    }
    fun tracks(collection: MusicCollection, page: Int, cookie: String? = null): ResultPage<MusicTrack> = result(page) {
        require(collection.id.matches(Regex("[0-9]{1,25}")))
        cursorPage(page, { cursor ->
            request("/luna/pc/playlist/detail", mapOf("playlist_id" to collection.id,
                "cursor" to cursor, "count" to "50"), cookie = cookie)
        }) { data -> (data.rows("media_resources") + data.rows("tracks")).mapNotNull(::track).distinctBy { it.id } }
    }

    /** Metadata-only endpoints from the authorized myMusic SodaArtistApi reference.
     * The caller must observe the same verified account before and after a request. */
    private fun artistAlbumRequest(path: String, query: Map<String, String> = emptyMap(),
                                   cookie: String?): JSONObject {
        check(MusicAccountVault.qishuiSession() == cookie) { "汽水账号已变化" }
        val response = body(request(path, query, cookie = cookie))
        check(MusicAccountVault.qishuiSession() == cookie) { "汽水账号已变化" }
        return response
    }

    private fun detailRows(data: JSONObject, vararg keys: String): List<JSONObject> {
        val values = keys.firstNotNullOfOrNull { data.optJSONArray(it) } ?: fail("汽水未返回目录列表")
        return (0 until values.length()).map { values.optJSONObject(it) ?: fail("汽水目录条目格式错误") }
    }

    internal fun artistProfile(id: String): ArtistProfileData {
        require(id.matches(Regex("[0-9]{1,25}")))
        val cookie = MusicAccountVault.qishuiSession()
        val data = artistAlbumRequest("/luna/pc/artists/$id", cookie = cookie)
        val info = data.obj("artist_info") ?: data.obj("artist") ?: fail("汽水未返回歌手资料")
        check(info.text("id", "artist_id").let { it.isBlank() || it == id })
        val name = info.text("name", "public_name")
        check(name.isNotBlank())
        val facts = listOf("别名" to info.text("alias", "english_name"), "地区" to info.text("region"),
            "生日" to info.text("birthday"), "星座" to info.text("constellations"))
            .filter { it.second.isNotBlank() }.joinToString("\n") { "${it.first}：${it.second}" }
        return ArtistProfileData(name, image(info.opt("url_avatar") ?: info.opt("url_cover") ?: info.opt("avatar")),
            info.text("description", "brief", "desc").take(16000),
            info.nonnegativeCount("count_tracks", "track_count", "track_cnt", "tracks_count"),
            info.nonnegativeCount("count_albums", "album_count", "album_cnt", "albums_count"),
            info.nonnegativeCount("count_fans", "fans_count", "count_collected", "fans"), facts)
    }

    /** Fail rather than treating a capped or broken cursor as the end of the entire catalogue.
     * Some responses use numeric offsets, others return an opaque next_cursor. */
    private fun <T> artistAlbumPage(path: String, page: Int, keys: Array<String>,
                                    convert: (JSONObject) -> T?): ResultPage<T> {
        require(page in 1..100)
        val cookie = MusicAccountVault.qishuiSession()
        var cursor = ""
        val seen = mutableSetOf<String>()
        val count = 50
        var previous = 0L
        for (i in 1..page) {
            check(seen.add(cursor)) { "汽水分页游标重复" }
            val data = artistAlbumRequest(path, mapOf("cursor" to cursor, "count" to count.toString()), cookie)
            val rows = detailRows(data, *keys)
            val items = rows.map { convert(it) ?: fail("汽水目录条目缺少必要标识") }
            val total = data.nonnegativeCount("total_num", "total", "total_count", "count_tracks", "count_albums")
                ?.takeIf { it <= Int.MAX_VALUE }?.toInt()
            val next = data.text("next_cursor", "cursor")
            check(data.has("has_more") || total != null || next.isNotBlank()) { "汽水未提供分页完整性信息" }
            previous += rows.size
            val more = when {
                data.has("has_more") -> data.flag("has_more")
                total != null -> previous < total
                next.isNotBlank() && next != cursor -> true
                else -> rows.size == count
            }
            if (!more && total != null) check(previous >= total) { "汽水分页提前结束" }
            val nextCursor = next.takeIf { it.isNotBlank() && it != cursor } ?: previous.toString()
            if (more) check(rows.isNotEmpty() && nextCursor !in seen) { "汽水分页无法继续" }
            if (i == page) return ResultPage(items, page = page, hasMore = more, total = total ?: 0)
            if (!more) return ResultPage(emptyList(), page = page, total = total ?: previous.toInt())
            cursor = nextCursor
        }
        error("汽水分页异常")
    }

    internal fun artistSongs(id: String, page: Int): ResultPage<MusicTrack> {
        require(id.matches(Regex("[0-9]{1,25}")))
        return artistAlbumPage("/luna/pc/artists/$id/tracks", page, arrayOf("tracks", "hot_tracks", "items"), ::track)
    }

    internal fun artistAlbums(id: String, page: Int): ResultPage<AlbumReference> {
        require(id.matches(Regex("[0-9]{1,25}")))
        return artistAlbumPage("/luna/pc/artists/$id/albums", page, arrayOf("albums", "items")) { entry ->
            val albumId = entry.text("id").takeIf { it.matches(Regex("[0-9]{1,25}")) }
            val name = entry.text("name")
            if (albumId == null || name.isBlank()) null else AlbumReference(albumId, name, Platform.QISHUI,
                image(entry.opt("url_cover") ?: entry.opt("cover")),
                entry.rows("artists").joinToString(" / ") { it.text("name") })
        }
    }

    internal fun albumDetails(ref: AlbumReference): AlbumPageData {
        require(ref.id.matches(Regex("[0-9]{1,25}")))
        val cookie = MusicAccountVault.qishuiSession()
        val data = artistAlbumRequest("/luna/pc/albums/${ref.id}", cookie = cookie)
        val info = data.obj("album_info") ?: data.obj("album") ?: data.obj("artist_info") ?: data.obj("artist")
            ?: fail("汽水未返回专辑资料")
        check(info.text("id").let { it.isBlank() || it == ref.id }) { "汽水专辑标识不匹配" }
        val name = info.text("name")
        check(name.isNotBlank())
        val album = ref.copy(name = name, cover = image(info.opt("url_cover")).ifBlank { ref.cover },
            artist = info.rows("artists").map { it.text("name") }.filter(String::isNotBlank).joinToString(" / ").ifBlank { ref.artist })
        val description = info.text("description", "desc").ifBlank {
            info.optJSONArray("pclines")?.let { array -> (0 until array.length()).joinToString("\n") { array.optString(it) } }.orEmpty()
        }.take(16000)
        val rows = detailRows(data, "tracks", "hot_tracks", "items")
        val songs = rows.mapNotNull(::track).distinctBy { it.libraryKey }.map { song ->
            val extra = JSONObject(song.extra).put("albumId", ref.id).put("albumName", album.name)
            song.copy(cover = song.cover.ifBlank { album.cover }, extra = extra.toString())
        }
        val total = info.nonnegativeCount("count_tracks", "track_count", "track_cnt")
        val complete = songs.size == rows.size && !data.flag("has_more") &&
            total != null && songs.size.toLong() >= total
        return AlbumPageData(album, description, songs, complete,
            if (complete) "" else "汽水未返回完整专辑曲目；只能保存已加载曲目。")
    }

    fun recommendedPlaylists(page: Int): ResultPage<MusicCollection> = result(page) {
        if (page > 1) return@result ResultPage(emptyList(), "已到最后一页", true, page)
        val data = body(request("/luna/discover/mix", payload = JSONObject().put("count", 30), app = true))
        val items = (data.rows("playlists") + data.rows("media_resources") +
            data.rows("groups").flatMap { it.rows("data") + it.rows("resources") }).mapNotNull { playlist(it) }.distinctBy { it.id }
        if (items.isEmpty()) return@result ResultPage(baselineCharts(), "推荐暂不可用，显示已知公开榜单", false)
        ResultPage(items, isLive = true)
    }
    /** Coda listeningScenes: signed mode list, not a hard-coded guess at server scenes. */
    fun listeningModes(cookie: String): List<QishuiListeningMode> {
        check(MusicAccountVault.qishuiSession() == cookie) { "汽水账号授权已变化" }
        CrashReportStore.phase("qishui.scenes")
        val data = body(request("/luna/pc/feed/mode", payload = JSONObject(), cookie = cookie))
        check(MusicAccountVault.qishuiSession() == cookie) { "汽水账号授权已变化" }
        if (!data.has("feed_mode_block")) fail("汽水未返回场景列表")
        val seen = QISHUI_BASE_MODES.map { it.modeName }.toMutableSet()
        val scenes = data.rows("feed_mode_block").flatMap { it.rows("feed_mode") }.mapNotNull { entry ->
            val entity = entry.obj("entity") ?: return@mapNotNull null
            val scene = entity.obj("feed_scene_mode") ?: return@mapNotNull null
            val mode = scene.text("sub_queue_type")
            val title = entry.text("text")
            val key = QishuiScenePolicy.key(scene.optLong("scene_mode_id", -1L), mode) ?: return@mapNotNull null
            if (title.isBlank() || !seen.add(mode)) return@mapNotNull null
            val cover = listOf(entry, entity, scene).asSequence().flatMap { row ->
                sequenceOf("image", "cover", "icon", "background", "image_url").map { image(row.opt(it)) }
            }.firstOrNull(String::isNotBlank).orEmpty()
            QishuiListeningMode(key, title, cover, mode)
        }
        return QISHUI_BASE_MODES + scenes
    }

    /**
     * Coda's feed/song-tab session semantics: request counters increase within a
     * session; later pages are not mislabeled as first launch. Do not invent
     * played_media or retry a rejected authorization request.
     */
    suspend fun continueFeed(cookie: String, session: QishuiFeedSession,
                             excluded: Set<String> = emptySet(), target: Int = 24,
                             maxRequests: Int = 4): ResultPage<MusicTrack> = session.mutex.withLock {
        val seen = (session.seen + excluded).toMutableSet()
        val result = mutableListOf<MusicTrack>()
        val label = QISHUI_FEED_MODES.firstOrNull { it.first == session.mode }?.second ?: "场景推荐"
        var failure = ""
        for (attempt in 0 until maxRequests.coerceIn(1, 4)) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!session.hasMore || result.size >= target || MusicAccountVault.qishuiSession() != cookie) break
            val first = session.requests == 0
            val payload = JSONObject().put("played_media", JSONArray())
                .put("did_first_use_time", session.startedAt)
                .put("is_first_request", first).put("is_did_first_request", first)
                .put("feed_counts", JSONObject().put("mix_session_count", session.requests + 1))
            val sceneId = QishuiScenePolicy.id(session.mode)
            if (sceneId != null) payload.put("feed_preference", JSONObject().put("scene_mode_id", sceneId))
            else if (session.mode != "default") payload.put("feed_preference",
                JSONObject().put("preference_mode", session.mode))
            try {
                CrashReportStore.phase("qishui.feed.request")
                val data = body(request("/luna/pc/feed/song-tab", payload = payload, cookie = cookie))
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (MusicAccountVault.qishuiSession() != cookie) return@withLock ResultPage(
                    emptyList(), "汽水账号已变化，请重新加载", false, failed = true)
                val rawItems = data.rows("items")
                if (!data.has("items")) fail("汽水推荐未返回歌曲列表")
                session.requests++
                session.hasMore = if (data.has("has_more")) data.flag("has_more") else true
                val batch = rawItems.mapNotNull(::track)
                result.addAll(batch.filter { seen.add(it.id) })
                RuntimeLog.event("brush.feed", "batch=${session.requests} raw=${rawItems.size} valid=${batch.size} accumulated=${result.size} hasMore=${session.hasMore}")
                if (!session.hasMore) break
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) {
                RuntimeLog.error("brush.feed", "batch failed", error)
                failure = SourceResolutionPolicy.safeDiagnostic(error.message)
                break
            }
        }
        val note = if (result.isNotEmpty()) "汽水音乐 · $label · 账号推荐" else
            failure.ifBlank { "汽水账号推荐暂未返回新的歌曲" }
        session.seen.addAll(result.map { it.id })
        while (session.seen.size > 512) session.seen.remove(session.seen.first())
        ResultPage(result, if (failure.isNotBlank() && result.isNotEmpty()) "$note；后续批次：$failure" else note,
            result.isNotEmpty(), hasMore = session.hasMore,
            failed = result.isEmpty() && failure.isNotBlank())
    }

    suspend fun daily(cookie: String? = null, mode: String = "default"): ResultPage<MusicTrack> {
        if (!cookie.isNullOrBlank()) {
            // A failed personalized feed must not silently switch to a public
            // chart or imply that the previously verified account was logged out.
            return continueFeed(cookie, QishuiFeedSession(mode))
        }
        val result = tracks(baselineCharts()[1], 1, null)
        return result.copy(note = listOf("汽水音乐 · 公开新歌榜（未启用账号个性化推荐）", result.note)
            .filter(String::isNotBlank).joinToString("；"))
    }

    internal fun welfareInfo(cookie: String): QishuiWelfareStatus {
        check(MusicAccountVault.qishuiSession() == cookie) { "汽水账号授权已变化" }
        val response = body(request("/luna/commerce/v2/commerce_info",
            payload = JSONObject().put("includes", JSONArray(listOf("treasure", "play_entitlements", "activity_free_vip", "membership"))),
            cookie = cookie, transport = client.newBuilder().retryOnConnectionFailure(false).build()))
        check(MusicAccountVault.qishuiSession() == cookie) { "汽水账号授权已变化" }
        return QishuiWelfareStatus.parse(response)
    }

    internal fun claimWelfare(cookie: String): String {
        // Re-read current server eligibility before the one user-authorized write.
        check(welfareInfo(cookie).canClaim) { "平台未返回有效领取资格" }
        check(MusicAccountVault.qishuiSession() == cookie) { "汽水账号授权已变化" }
        val response = body(request("/luna/commerce/v2/apply_free_vip", payload = JSONObject(),
            cookie = cookie, transport = client.newBuilder().retryOnConnectionFailure(false).build()))
        return when (response.optInt("apply_status", -1)) {
            0 -> "平台确认领取成功，请刷新状态"
            3 -> "平台显示已经领取"
            13 -> "平台显示活动已结束"
            else -> "平台未确认领取成功，请使用官方客户端查看"
        }
    }

    fun cover(song: MusicTrack): String = body(seo(song)).obj("seo_track")?.let(::track)?.cover.orEmpty()
    private fun seo(song: MusicTrack): JSONObject {
        require(song.id.matches(Regex("[0-9]{1,25}")))
        return request("/luna/h5/seo_track", mapOf("track_id" to song.id, "device_platform" to "web"), app = true)
    }
    fun lyrics(song: MusicTrack): String = body(seo(song)).obj("lyric")?.text("content").orEmpty()
    private fun authorizedMediaUrl(value: String): Boolean {
        val parsed = runCatching { value.toHttpUrl() }.getOrNull() ?: return false
        val allowed = listOf("douyin.com", "qishui.com", "douyinvod.com", "bytecdn.cn",
            "bytecdntp.com", "bytedance.com", "bytedance.net", "byted.org", "snssdk.com", "bytevcloud.com")
        return parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty() &&
            allowed.any { parsed.host == it || parsed.host.endsWith(".$it") } && SafeNet.validAudio(value)
    }

    private fun markStream(song: MusicTrack, url: String, kind: String): MusicTrack {
        val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
        extra.put("qishuiStreamKind", kind)
        if (kind == "entitled-clear") {
            extra.remove("nlmusicPreview")
            extra.remove("qishuiPreviewStartMs")
            extra.remove("qishuiPreviewLengthMs")
        }
        return song.copy(playableUri = url, extra = extra.toString())
    }

    /** CurrentMusicX uses a per-track check-update lookup for mobile QR accounts.
     * Here use only NLmusic's verified existing same-origin web session. The
     * request identifies the actual requested track and playback operation, not
     * a fabricated recommendation queue or a different application's identity.
     */
    private fun checkedAccountTrack(song: MusicTrack, cookie: String, quality: String): MusicTrack? {
        if (MusicAccountVault.qishuiSession() != cookie) return null
        val payload = JSONObject().put("scene", 1).put("media_list", JSONArray().put(
            JSONObject().put("id", song.id).put("type", "track")))
        val response = body(request("/luna/check-update", payload = payload, cookie = cookie,
            useSigner = false, transport = client.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()))
        if (MusicAccountVault.qishuiSession() != cookie) return null
        val rows = response.rows("media_result").take(30)
        for (row in rows) {
            if (row.text("type").let { it.isNotBlank() && it != "track" }) continue
            val entity = row.obj("entity")
            val media = row.obj("media")
            val item = entity?.obj("track_wrapper")?.obj("track") ?: entity?.obj("track")
                ?: row.obj("track") ?: media?.obj("track_entity") ?: media?.obj("track")
                ?: entity?.obj("media")?.obj("track_entity") ?: row.obj("track_entity")
                ?: media?.takeIf { it.text("id") == song.id } ?: row
            if (item.text("id", "track_id") != song.id) continue
            val context = item.obj("check_context")
                ?: runCatching { JSONObject(item.text("check_context")) }.getOrNull()
                ?: row.obj("check_context")
            // Unlike a public catalog hit, require a positive server account
            // acknowledgement before trusting this alternate lookup.
            val uid = context?.text("user_id").orEmpty()
            if (uid.isBlank() || uid == "0" || uid == "null") {
                RuntimeLog.event("qishui.play", "check-update: account not acknowledged")
                return null
            }
            val result = selectEntitled(song, JSONObject().put("track", item), quality)
            RuntimeLog.event("qishui.play", "check-update: account acknowledged fullClear=${result != null}")
            return result
        }
        RuntimeLog.event("qishui.play", "check-update: matching track absent")
        return null
    }

    /**
     * Try a real account-authorized track_v2 request. Accept only clear media
     * returned by the service with a full playable range and matching duration.
     * No application-signature fabrication or decryption of protected streams.
     */
    fun entitledStream(song: MusicTrack, cookie: String, quality: String): MusicTrack? {
        require(song.id.matches(Regex("[0-9]{1,25}")))
        if (MusicAccountVault.qishuiSession() != cookie) return null
        val hasSigner = MusicAccountVault.signerFor(cookie) != null
        RuntimeLog.event("qishui.play", "authorized lookup signer=$hasSigner quality=$quality")
        val vipHint = runCatching { JSONObject(song.extra).optBoolean("qishuiVip") }.getOrDefault(false)
        val webReady = android.os.SystemClock.elapsedRealtime() >= unsignedTrackCooldown.get()
        val routes = buildList {
            if (hasSigner && (vipHint || !webReady)) add(true)
            if (webReady) add(false)
            if (hasSigner && true !in this) add(true)
        }
        for (signed in routes) {
            if (MusicAccountVault.qishuiSession() != cookie) return null
            val result = try {
                val response = body(request("/luna/pc/track_v2",
                    payload = JSONObject().put("track_id", song.id).put("media_type", "track")
                        .put("queue_type", "favorite_track_playlist").put("scene_name", "library"),
                    cookie = cookie, useSigner = signed))
                selectEntitled(song, response, quality).also {
                    if (it == null) RuntimeLog.event("qishui.play", "no verified full clear grant signed=$signed")
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
              catch (e: Exception) {
                  RuntimeLog.event("qishui.play", "authorized route failed signed=$signed type=${e.javaClass.simpleName}")
                  // An explicit login/entitlement rejection is not a reason to try other credentials.
                  if (e is AccountLoginError && (e.message.orEmpty().contains("1000003") ||
                          ((signed || !hasSigner) && e.message.orEmpty().contains("1000005")) || e.message.orEmpty().contains("HTTP 401") ||
                          e.message.orEmpty().contains("HTTP 403"))) return null
                  null
              }
            if (result != null && MusicAccountVault.qishuiSession() == cookie) {
                RuntimeLog.event("qishui.play", "authorized clear stream signed=$signed")
                return result
            }
        }
        if (!hasSigner) {
            val checked = try { checkedAccountTrack(song, cookie, quality) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (e: Exception) {
                RuntimeLog.event("qishui.play", "check-update failed type=${e.javaClass.simpleName}")
                // An explicit login/access rejection must not become a different
                // identity or recommendation request.
                if (e is AccountLoginError && listOf("1000003", "1000005", "HTTP 401", "HTTP 403")
                        .any { e.message.orEmpty().contains(it) }) return null
                null
            }
            if (MusicAccountVault.qishuiSession() != cookie) return null
            if (checked != null) return checked
        }
        return null
    }

    private fun selectEntitled(song: MusicTrack, data: JSONObject, quality: String): MusicTrack? {
        val seo = data.obj("seo_track")
        val entity = data.obj("entity")
        val wrapper = data.obj("track_wrapper") ?: entity?.obj("track_wrapper")
        val media = data.obj("media")
        // CurrentMusicX handles these nested response shapes as well as top-level tracks.
        val metadata = data.obj("track") ?: seo?.obj("track") ?: wrapper?.obj("track")
            ?: entity?.obj("track") ?: media?.obj("track_entity") ?: media?.obj("track")
            ?: data.obj("track_entity") ?: data.takeIf { it.text("id", "track_id") == song.id }
            ?: return null
        if (metadata.text("id", "track_id") != song.id) return null
        val full = metadata.optLong("duration", metadata.optLong("duration_ms"))
        if (full <= 0) return null
        val range = metadata.obj("playable_range") ?: data.obj("playable_range")
        if (range != null && (range.optLong("start") != 0L ||
                (range.optLong("duration") in 1L until (full - 1000L).coerceAtLeast(1L)))) return null
        val player = data.obj("track_player") ?: seo?.obj("track_player") ?: wrapper?.obj("track_player")
            ?: metadata.obj("track_player") ?: metadata.obj("player_info") ?: return null
        if (player.flag("is_preview") || player.flag("preview_only")) return null
        fun expired(node: JSONObject): Boolean {
            val expiry = node.optLong("expire_at").let { if (it > 10_000_000_000L) it / 1000 else it }
            return expiry in 1L..(System.currentTimeMillis() / 1000L)
        }
        fun isProtected(node: JSONObject): Boolean {
            val encryption = node.obj("encrypt_info") ?: node.obj("EncryptInfo") ?: node.obj("encryptInfo")
            return node.text("play_auth", "PlayAuth", "spade_a", "encrypt_key").isNotBlank() ||
                (encryption != null && encryption.length() > 0) ||
                node.flag("encrypted") || node.flag("is_encrypted") || node.flag("Encrypt") || node.flag("encrypt") ||
                node.text("drm_type").let { it.isNotBlank() && it.lowercase() !in setOf("0", "none") }
        }
        if (expired(player) || isProtected(player)) return null
        val fullVariant = player.obj("full")
        if (fullVariant != null && (expired(fullVariant) || isProtected(fullVariant) ||
                fullVariant.flag("is_preview") || fullVariant.flag("preview_only"))) return null
        val grant = fullVariant?.obj("video_model_info") ?: player.obj("video_model_info") ?: player
        if (expired(grant) || isProtected(grant) || grant.flag("is_preview") || grant.flag("preview_only")) return null
        // Explicit full grant comes from the verified track_v2 response; generic models still
        // need a duration check. Never traverse preview variants or encrypted media grants.
        val explicitFull = player.obj("full")?.obj("video_model_info") != null
        val candidates = mutableListOf<QishuiDirectQuality.Candidate>()
        fun collect(node: Any?, inheritedDuration: Long, depth: Int) {
            if (depth > 10 || candidates.size >= 50) return
            when (node) {
                is JSONArray -> for (index in 0 until minOf(node.length(), 100)) collect(node.opt(index), inheritedDuration, depth + 1)
                is JSONObject -> {
                    if (isProtected(node) || expired(node) || node.flag("is_preview") || node.flag("preview_only")) return
                    val meta = node.obj("video_meta") ?: node
                    val ms = node.optLong("duration_ms", meta.optLong("duration_ms"))
                    val rawDuration = node.optDouble("video_duration", node.optDouble("duration", node.optDouble("Duration", 0.0)))
                    val duration = when {
                        ms > 0 -> ms
                        rawDuration > 1000 -> rawDuration.toLong()
                        rawDuration > 0 -> (rawDuration * 1000).toLong()
                        else -> inheritedDuration
                    }
                    val format = meta.text("format", "Format", "codec_type", "Codec", "vtype").lowercase()
                    val label = meta.text("quality", "Quality").ifBlank { node.text("quality", "Quality") }
                    val rate = meta.optLong("bitrate", meta.optLong("Bitrate")).let { if (it in 1..2000) it * 1000L else it }
                    val audio = !format.startsWith("h26") && format !in setOf("avc", "hevc", "av1", "vp9") &&
                        node.optInt("width", meta.optInt("width")) == 0
                    if (duration >= full - 1000 && audio) {
                        listOf(node.text("main_url", "main_play_url", "MainPlayUrl", "MainUrl"),
                            node.text("backup_url", "BackupPlayUrl")).filter { authorizedMediaUrl(it) }.forEach { url ->
                            candidates += QishuiDirectQuality.Candidate(url, QishuiDirectQuality.tier(label, format, rate), rate)
                        }
                    }
                    node.keys().asSequence().filterNot { it.contains("preview", ignoreCase = true) }.forEach { key ->
                        collect(node.opt(key), duration, depth + 1)
                    }
                }
            }
        }
        val model = when (val value = grant.opt("video_model")) {
            is JSONObject, is JSONArray -> value
            is String -> runCatching { JSONObject(value) }.getOrNull()
            else -> null
        }
        // Compare track/preview/model VID as in CurrentMusicX. A preview model is
        // never promoted merely because a stale catalog item says the song is full.
        val previewVid = metadata.obj("preview")?.text("vid").orEmpty()
            .ifBlank { metadata.obj("audition_info")?.text("vid").orEmpty() }
        val trackVid = metadata.text("vid")
        val modelVid = (model as? JSONObject)?.text("video_id", "vid").orEmpty()
        if (QishuiClearGrantPolicy.isPreviewModel(modelVid, previewVid, trackVid)) return null
        val inherited = if (explicitFull) full else 0L
        collect(model, inherited, 0)
        val infoUrl = grant.text("url_player_info")
        val requested = QishuiDirectQuality.requested(quality)
        // The upstream player-info grant can expose higher clear quality tiers. No Cookie is
        // ever attached to this CDN request; redirects are disabled and responses bounded.
        if (explicitFull && candidates.none { it.tier == requested } && authorizedMediaUrl(infoUrl)) {
            val info = try {
                client.newCall(Request.Builder().url(infoUrl).header("Accept", "application/json").build()).execute().use { response ->
                    if (!response.isSuccessful) null else {
                        val source = response.body?.source()
                        if (source == null || source.request(2L * 1024 * 1024 + 1)) null else JSONObject(source.readUtf8())
                    }
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
              catch (_: Exception) { null }
            collect(info, inherited, 0)
        }
        val choice = QishuiDirectQuality.select(candidates.distinctBy { it.url }, quality) ?: return null
        val selected = markStream(song, choice.url, "entitled-clear")
        val extra = JSONObject(selected.extra).put("qishuiGrantedTier", choice.tier)
            .put("qishuiGrantedBitrate", choice.bitrate)
        return selected.copy(extra = extra.toString())
    }

    fun stream(song: MusicTrack, cookie: String?, quality: String): MusicTrack? {
        if (!cookie.isNullOrBlank()) {
            val authorized = try { entitledStream(song, cookie, quality) }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (_: Exception) { null }
            if (authorized != null) return authorized
        }
        return publicPreview(song)
    }

    /** Provider public H5 media only. Encrypted media and restricted full tracks are not altered. */
    fun publicPreview(song: MusicTrack): MusicTrack? {
        val data = body(seo(song))
        val player = data.obj("track_player") ?: data.obj("seo_track")?.obj("track_player") ?: return null
        if (player.text("play_auth", "PlayAuth", "spade_a").isNotBlank() ||
            player.obj("encrypt_info")?.length()?.let { it > 0 } == true) return null
        val model = player.obj("video_model") ?: runCatching { JSONObject(player.text("video_model")) }.getOrNull()
            ?: return null
        val candidates = model.rows("video_list")
        val item = candidates.firstOrNull { candidate ->
            candidate.text("spade_a", "play_auth", "PlayAuth", "encrypt_key", "drm_type")
                .let { it.isBlank() || it == "0" || it == "none" } &&
                candidate.obj("encrypt_info")?.length()?.let { it == 0 } != false &&
                candidate.obj("EncryptInfo")?.length()?.let { it == 0 } != false &&
                !candidate.flag("encrypted") && !candidate.flag("is_encrypted")
        } ?: return null
        val url = item.text("main_url", "backup_url")
        val parsed = runCatching { url.toHttpUrl() }.getOrNull() ?: return null
        val allowed = listOf("douyin.com", "qishui.com", "douyinvod.com", "bytecdn.cn",
            "bytecdntp.com", "bytedance.com", "byted.org", "snssdk.com")
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            allowed.none { parsed.host == it || parsed.host.endsWith(".$it") } ||
            !SafeNet.validAudio(url)) return null
        val metadata = data.obj("seo_track")?.let(::entityTrack) ?: data.obj("track") ?: entityTrack(data)
        val range = metadata?.obj("playable_range") ?: player.obj("playable_range")
        val start = range?.optLong("start", -1L) ?: -1L
        val length = range?.optLong("duration", 0L) ?: 0L
        val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
        extra.remove("qishuiPreviewStartMs"); extra.remove("qishuiPreviewLengthMs")
        if (start >= 0L && length > 0L && song.duration > 0L && start <= song.duration - length + 1000L) {
            extra.put("qishuiPreviewStartMs", start).put("qishuiPreviewLengthMs", length)
        }
        return markStream(song.copy(extra = extra.toString()), url, "public-preview")
    }

    fun profile(cookie: String): NeteaseAccountProfile {
        require(sessionNames.any { name -> cookie.split(';').any { it.trim().startsWith("$name=") && it.substringAfter('=').isNotBlank() } })
        val data = body(request("/luna/pc/me", cookie = cookie))
        val info = data.obj("my_info") ?: data.obj("user") ?: data
        val id = info.text("id").ifBlank { fail("未能验证汽水账号") }
        val vip = when (info.text("is_vip").lowercase()) {
            "1", "true" -> 1
            "0", "false" -> 0
            else -> -1
        }
        val membershipKey = when (info.text("vip_stage").lowercase(java.util.Locale.ROOT)) {
            "svip" -> "svip"
            "vip" -> "vip"
            "free_vip", "incentive_vip" -> "member"
            "free", "unknown_vip" -> "none"
            else -> when (vip) { 1 -> "member-unspecified"; 0 -> "none"; else -> "" }
        }
        // CurrentMusicX: blank on failure, do not turn missing data into an inferred tier.
        val maxQuality = try {
            val entitlement = body(request("/luna/commerce/v2/commerce_info",
                payload = JSONObject().put("includes", JSONArray(listOf("membership", "benefit_base"))),
                cookie = cookie))
            QishuiBenefitQuality.label(entitlement.obj("benefit_base")?.obj("quality")?.optInt("max_level", 0) ?: 0)
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { "" }
        return NeteaseAccountProfile(id, info.text("nickname", "name"),
            image(info.opt("medium_avatar_url") ?: info.opt("avatar_url") ?: info.opt("url_avatar")), vip,
            if (vip == 1) "汽水音乐会员（平台未返回等级）" else if (vip == 0) "普通账号" else "", maxQuality = maxQuality, qualityMembershipKey = membershipKey)
    }
    fun userPlaylists(cookie: String): List<MusicCollection> {
        val all = mutableListOf<MusicCollection>()
        val seen = mutableSetOf<String>()
        var cursor = ""
        repeat(40) {
            if (!seen.add(cursor)) fail("汽水歌单游标重复")
            val data = body(request("/luna/pc/me/playlist",
                mapOf("cursor" to cursor, "count" to "50"), cookie = cookie))
            if (!data.has("playlists")) fail("汽水账号歌单格式异常")
            all += data.rows("playlists").mapNotNull { playlist(it) }
            if (!data.flag("has_more")) return all.distinctBy { it.id }
            cursor = data.text("next_cursor").ifBlank { fail("汽水歌单缺少分页游标") }
        }
        fail("汽水歌单同步超过上限")
    }
    fun recent(cookie: String): List<NeteaseRecentPlay> {
        val all = mutableListOf<NeteaseRecentPlay>()
        val seen = mutableSetOf<String>()
        var cursor = ""
        repeat(10) {
            if (!seen.add(cursor)) fail("汽水历史游标重复")
            val data = body(request("/luna/pc/me/recently-played-media",
                mapOf("cursor" to cursor, "count" to "50", "media_type" to "track", "scene" to ""), cookie = cookie))
            if (!data.has("media") && data.flag("has_more")) fail("汽水收听记录格式异常")
            all += data.rows("media").mapNotNull { row ->
                val item = track(row) ?: return@mapNotNull null
                val raw = row.optLong("play_start_timestamp")
                val timestamp = if (raw in 1..10_000_000_000L) raw * 1000 else raw
                if (timestamp <= 0) null else NeteaseRecentPlay(item, timestamp)
            }
            if (!data.flag("has_more") || all.size >= 100)
                return all.distinctBy { "${it.track.id}:${it.playedAtMs}" }.sortedByDescending { it.playedAtMs }.take(100)
            cursor = data.text("next_cursor").ifBlank { fail("汽水历史缺少分页游标") }
        }
        return all.distinctBy { "${it.track.id}:${it.playedAtMs}" }.take(100)
    }

    /** Host-scoped, per-attempt cookie jar; never uses the global WebView CookieManager. */
    class Login(context: Context, private val trace: QishuiLoginTrace =
        QishuiLoginTrace(SystemClock.elapsedRealtime())) {
        private fun event(stage: QishuiLoginTrace.Stage, code: Int = 0,
                          status: QishuiLoginTrace.Status = QishuiLoginTrace.Status.NONE) =
            trace.add(stage, SystemClock.elapsedRealtime(), code, status)

        private fun passportError(root: JSONObject, data: JSONObject): Int {
            // Missing fields are permitted by the existing protocol; malformed
            // present fields must never be interpreted as an explicit success.
            val fields = listOf(data to "error_code", root to "error_code", root to "status_code")
            var malformed = false
            for ((objectValue, key) in fields) {
                if (!objectValue.has(key) || objectValue.isNull(key)) continue
                val code = QishuiLoginTrace.errorCode(objectValue.opt(key))
                if (code == null) malformed = true
                else if (code != 0) return code
            }
            if (malformed) {
                event(QishuiLoginTrace.Stage.INVALID_RESPONSE)
                fail("汽水平台响应中的错误码格式异常")
            }
            return 0
        }
        private val gate = PassportAttemptGate()
        private val jar = mutableListOf<Cookie>()
        private val browserPollCookies = linkedMapOf<String, String>()
        // newBuilder normally shares dispatcher/pool; isolate them so closing a
        // QR attempt cannot cancel another provider's music or profile requests.
        private val transport = client.newBuilder()
            .dispatcher(okhttp3.Dispatcher()).connectionPool(okhttp3.ConnectionPool())
            .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                synchronized(jar) {
                    if (gate.isClosed()) return
                    cookies.forEach { cookie ->
                        jar.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                        if (cookie.expiresAt > System.currentTimeMillis()) jar += cookie
                        // Subsequent native Set-Cookie wins for the same poll endpoint.
                        if (cookie.matches(PassportCookieHandoff.POLL_URL.toHttpUrl()))
                            browserPollCookies.remove(cookie.name)
                    }
                }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(jar) {
                if (gate.isClosed()) emptyList()
                else {
                    val native = jar.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
                    if (!PassportCookieHandoff.pollTarget(url.scheme, url.host, url.port, url.encodedPath) ||
                        browserPollCookies.isEmpty()) native
                    else native.filterNot { it.name in browserPollCookies } +
                        browserPollCookies.map { (name, value) ->
                            Cookie.Builder().name(name).value(value).hostOnlyDomain(url.host)
                                .path(url.encodedPath).secure().build()
                        }
                }
            }
        }).build()
        private val device = context.applicationContext.getSharedPreferences("qishui_qr_device_v1", Context.MODE_PRIVATE)
        private fun identifier(key: String, count: Int): String = synchronized(device) {
            device.getString(key, null)?.takeIf {
                it.length == count && it.first() in '1'..'9' && it.all { c -> c in '0'..'9' }
            }
                ?: SecureRandom().let { random ->
                    (1 + random.nextInt(9)).toString() + (1 until count).joinToString("") { random.nextInt(10).toString() }
                }.also { device.edit().putString(key, it).apply() }
        }
        private val deviceId = identifier("device_id", 16)
        private val installId = identifier("install_id", 15)
        // Match libresoda's per-attempt Passport context. It must remain paired
        // with this attempt's cookie jar for both creation and polling.
        private val portrait = UUID.randomUUID().toString() + ".login"
        private val msToken = android.util.Base64.encodeToString(ByteArray(88).also { SecureRandom().nextBytes(it) },
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP)
        init {
            // Match the reference gateway's per-attempt msToken seed; never use the global cookie jar.
            synchronized(jar) {
                listOf("xmst", "xmsty").forEach { name ->
                    jar += Cookie.Builder().name(name).value(msToken)
                        .hostOnlyDomain("api.qishui.com").path("/").secure().build()
                }
            }
        }
        private val identity = passport + mapOf("device_id" to deviceId, "did" to deviceId,
            "install_id" to installId, "iid" to installId, "language" to "zh",
            "account_sdk_source" to "web", "p_js_v" to "2.4.13", "p_js_t" to "pro",
            "p_zt" to "3.3.5", "p_ver" to "1.0.29", "request_host" to "app%3A%2F%2Fresources",
            "p_bd" to "1.0.0.41", "is_new_login" to "1", "is_from_iesaccountsaas" to "1",
            "device_platform" to "PC", "version_code" to "3.5.2", "account_sdk_source_info" to "00",
            "msToken" to msToken)

        private fun passportRequest(path: String, query: Map<String, String> = emptyMap(),
                                    form: Map<String, String>? = null): JSONObject {
            val traceId = ByteArray(4).also { SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val headers = mutableMapOf("Accept" to "application/json, text/javascript",
                "User-Agent" to "LunaPC/3.0.0(290101097)",
                "x-tt-passport-verify-portrait" to portrait, "x-tt-passport-trace-id" to traceId)
            if (form != null) {
                val encoded = FormBody.Builder().apply { form.forEach { (key, value) -> add(key, value) } }.build()
                val buffer = okio.Buffer()
                encoded.writeTo(buffer)
                headers["x-ss-stub"] = MessageDigest.getInstance("MD5").digest(buffer.readByteArray())
                    .joinToString("") { "%02X".format(it.toInt() and 0xff) }
            }
            return request(path, identity + query + ("biz_trace_id" to traceId), form = form,
                transport = transport, extraHeaders = headers, businessCheck = false)
        }
        private var token = ""
        private var frontier = "false"
        private var deadline = 0L
        private var lastPoll = 0L
        private var scanObserved = false
        private var transientFailures = 0
        private var nextPollAt = 0L
        private var processingSince = -1L
        private val responseSession = linkedMapOf<String, String>()
        private var verificationParams = emptyMap<String, String>()
        private var resendVerification = false

        /** Preserve only bounded server-issued parameters; never replace QR/session identity fields. */
        private fun challengeParams(data: JSONObject, root: JSONObject): Map<String, String> {
            val value = data.opt("biz_params") ?: data.obj("decision")?.opt("biz_params")
                ?: root.opt("biz_params") ?: return emptyMap()
            val reserved = (identity.keys + setOf("token", "is_frontier", "next", "need_logo",
                "need_short_url", "is_new_login", "biz_trace_id", "isResend")).map { it.lowercase() }.toSet()
            val obj = when (value) {
                is JSONObject -> value
                is String -> if (value.length <= 8192)
                    runCatching { JSONObject(value) }.getOrNull() else null
                else -> null
            }
            val fields = if (obj != null) obj.keys().asSequence().mapNotNull { key ->
                val item = obj.opt(key)
                if (item == null || item == JSONObject.NULL) null else key to item.toString()
            }.take(33).toList() else if (value is String && value.length <= 8192) {
                value.split('&', limit = 33).mapNotNull { item ->
                    if ('=' !in item) null else item.substringBefore('=') to item.substringAfter('=')
                }
            } else emptyList()
            if (fields.size > 32 || fields.sumOf { it.first.length + it.second.length } > 8192) return emptyMap()
            return fields.filter { (key, item) ->
                key.matches(Regex("[A-Za-z0-9_.-]{1,80}")) && key.lowercase() !in reserved &&
                    item.length <= 4096 && item.none { it.isISOControl() }
            }.toMap()
        }

        fun create(): Bitmap {
            check(!gate.isClosed()) { "登录会话已关闭" }
            scanObserved = false
            transientFailures = 0
            nextPollAt = 0L
            processingSince = -1L
            lastPoll = 0L
            responseSession.clear()
            verificationParams = emptyMap()
            resendVerification = false
            event(QishuiLoginTrace.Stage.QR_REQUEST)
            val root = passportRequest("/passport/web/get_qrcode/",
                mapOf("next" to PC, "need_logo" to "false", "need_short_url" to "false", "is_new_login" to "1"))
            val data = body(root)
            val error = passportError(root, data)
            event(QishuiLoginTrace.Stage.QR_RESPONSE, error)
            if (error != 0) {
                event(QishuiLoginTrace.Stage.REJECTED, error)
                fail("汽水二维码请求未获批准（$error）")
            }
            token = data.text("token").ifBlank { fail("汽水音乐未返回扫码令牌") }
            frontier = data.text("is_frontier").takeIf { it == "true" || it == "false" } ?: "false"
            // The newer libresoda QR-LOGIN document uses the server's original index URL;
            // never manufacture or log the scan token.
            val scan = data.text("qrcode_index_url")
            val url = runCatching { scan.toHttpUrl() }.getOrNull() ?: fail("汽水二维码内容无效")
            if (!url.isHttps || url.host != "bff-pc.qishui.com" || url.username.isNotEmpty() || url.password.isNotEmpty())
                fail("汽水二维码地址未通过安全检查")
            val ttl = data.optLong("expire_time", 180)
            val seconds = (if (ttl > 1_000_000_000L) ttl - System.currentTimeMillis() / 1000
                else if (ttl > 0L) ttl else 180L).coerceIn(1L, 600L)
            val now = SystemClock.elapsedRealtime()
            deadline = now + seconds * 1000
            check(gate.start(deadline, now)) { "二维码会话已失效，请重新扫码" }
            event(QishuiLoginTrace.Stage.QR_READY)
            val matrix = QRCodeWriter().encode(scan, BarcodeFormat.QR_CODE, 320, 320)
            return Bitmap.createBitmap(IntArray(320 * 320) { index ->
                if (matrix[index % 320, index / 320]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }, 320, 320, Bitmap.Config.ARGB_8888)
        }
        sealed interface State {
            data object Waiting : State
            data object Scanned : State
            data object Expired : State
            data object Processing : State
            data object Deferred : State
            data object RateLimited : State
            class Rejected(val code: Int, val observedScan: Boolean) : State
            class Verify(val code: Int, val request: PassportVerificationRequest?) : State
            class Confirmed(val cookie: String, val profile: NeteaseAccountProfile) : State
        }
        fun poll(): State {
            if (token.isBlank() || !gate.canPoll(SystemClock.elapsedRealtime())) return State.Expired
            if (SystemClock.elapsedRealtime() < nextPollAt ||
                SystemClock.elapsedRealtime() - lastPoll < 2500L) return State.Deferred
            lastPoll = SystemClock.elapsedRealtime()
            val resend = resendVerification
            val root = passportRequest("/passport/web/check_qrconnect/",
                query = if (resend) mapOf("isResend" to "true") else emptyMap(),
                form = mapOf("token" to token, "is_frontier" to frontier, "need_logo" to "false",
                    "need_short_url" to "false", "is_new_login" to "1", "next" to PC) +
                    if (resend) verificationParams else emptyMap())
            resendVerification = false
            verificationParams = emptyMap()
            val data = body(root)
            val status = data.text("status", "qr_status").ifBlank { root.text("status", "qr_status") }.lowercase()
            val error = passportError(root, data)
            event(QishuiLoginTrace.Stage.POLL_RESPONSE, error, QishuiLoginTrace.status(status))
            if (!gate.canPoll(SystemClock.elapsedRealtime())) return State.Expired
            val offeredPage = if (error == 2046 || error == 1049)
                PassportVerificationRequest.page(root, data) else null
            // myMusic's direct Passport gateway enters the SDK only on error 2046.
            // A hosted verification page remains a supported fallback.
            if (error == 2046 || (error == 1049 && offeredPage != null)) {
                val id = gate.beginVerification(SystemClock.elapsedRealtime(), error == 2046)
                    ?: fail("汽水仍要求额外安全验证或会话已过期，请使用官方授权入口重新扫码")
                val seeds = synchronized(jar) { jar.toList() }
                val general = identity + ("biz_trace_id" to ByteArray(4)
                    .also { SecureRandom().nextBytes(it) }
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) })
                val request = (if (error == 2046)
                    PassportVerificationRequest.createSdk(id, root, data, general, seeds, deadline)
                    else null) ?: offeredPage?.let {
                    PassportVerificationRequest.create(id, it, seeds, deadline)
                }
                if (request != null) verificationParams = challengeParams(data, root)
                event(if (request == null) QishuiLoginTrace.Stage.VERIFICATION_UNAVAILABLE
                    else QishuiLoginTrace.Stage.VERIFICATION_READY, error)
                return State.Verify(error, request)
            }
            if (error in setOf(2, 10001) || status in setOf("expired", "expire", "cancelled", "canceled", "timeout", "-1")) return State.Expired
            // Coda QishuiMusicAPI: 1049 is transient only after a scan was observed.
            scanObserved = scanObserved || status in setOf("1", "2", "scanned", "scaned", "3", "confirmed", "success", "confirm")
            // Only accept session fields from a successful platform response.
            if (error != 0) {
                if (QishuiLoginRetryPolicy.canRetry(error, scanObserved, transientFailures)) {
                    transientFailures++
                    nextPollAt = SystemClock.elapsedRealtime() + 5000L
                    return if (error == 7) State.RateLimited else processing()
                }
                event(QishuiLoginTrace.Stage.REJECTED, error)
                android.util.Log.w("NailongLogin", "Qishui rejected: code=$error scanObserved=$scanObserved")
                return State.Rejected(error, scanObserved)
            }
            // Only consume server-issued cookie material after a zero error response.
            // Never infer successful login from a cookie alone: explicit confirmation and profile remain mandatory.
            fun acceptCookie(name: String, value: String) {
                if (name in profileNames && value.isNotBlank() && value.length <= 4096 &&
                    value.none { it == '\r' || it == '\n' || it == ';' || it.isISOControl() })
                    responseSession[name] = value
            }
            listOf(data, root).forEach { container ->
                listOf("session_cookie", "cookie").forEach { key ->
                    container.text(key).split(';').forEach { pair ->
                        acceptCookie(pair.substringBefore('=').trim(), pair.substringAfter('=', "").trim())
                    }
                }
                listOf(container, container.obj("auth")).filterNotNull().forEach { source ->
                    listOf("sessionid", "session_id").forEach { key ->
                        acceptCookie("sessionid", source.text(key))
                    }
                }
            }
            transientFailures = 0
            nextPollAt = 0L
            if (status in setOf("new", "unscanned", "0", "waiting") && !scanObserved) {
                processingSince = -1L
                return State.Waiting
            }
            if (status in setOf("1", "2", "scanned", "scaned")) {
                if (processingSince < 0L) return State.Scanned
                return processing()
            }
            if (status !in setOf("3", "confirmed", "success", "confirm") && !data.flag("logged_in"))
                return processing()

            event(QishuiLoginTrace.Stage.CONFIRMATION_REPORTED)
            // The service may supply a short, provider-owned completion redirect.
            val redirect = runCatching { data.text("redirect_url").toHttpUrl() }.getOrNull()
            if (redirect != null && redirect.isHttps && redirect.username.isEmpty() && redirect.password.isEmpty() &&
                redirect.host in setOf("api.qishui.com", "bff-pc.qishui.com")) {
                transport.newCall(Request.Builder().url(redirect).get().build()).execute().use { }
            }
            val providerCookies = synchronized(jar) {
                jar.filter { it.domain == "qishui.com" || it.domain == "api.qishui.com" }
                    .filter { it.name in profileNames && it.expiresAt > System.currentTimeMillis() }
                    .associate { it.name to it.value }
            } + responseSession
            if (sessionNames.none { !providerCookies[it].isNullOrBlank() }) {
                event(QishuiLoginTrace.Stage.SESSION_NOT_ISSUED)
                return processing()
            }
            val cookie = providerCookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
            // A QR status alone is not proof that the account can be used.
            event(QishuiLoginTrace.Stage.PROFILE_CHECK)
            val profile = profile(cookie)
            event(QishuiLoginTrace.Stage.PROFILE_OK)
            if (!gate.canPoll(SystemClock.elapsedRealtime())) return State.Expired
            return State.Confirmed(cookie, profile)
        }

        // A completed scan must not remain stuck indefinitely waiting for a session.
        private fun processing(): State {
            val now = SystemClock.elapsedRealtime()
            if (processingSince < 0L) processingSince = now
            if (LoginAttemptLimits.processingExpired(processingSince, now))
                fail("汽水平台长时间未签发有效会话，请在官方 App 检查授权状态后刷新二维码")
            return State.Processing
        }

        /** Only the original attempt may consume the hosted page's non-account state.
         * A subsequent server confirmation and authenticated profile remain mandatory. */
        fun resumeAfterVerification(id: String, pollCookies: String): Boolean {
            if (!gate.resume(id, SystemClock.elapsedRealtime())) return false
            synchronized(jar) {
                if (gate.isClosed()) return false
                browserPollCookies.clear()
                browserPollCookies.putAll(PassportCookieHandoff.parse(pollCookies))
            }
            processingSince = -1L
            transientFailures = 0
            nextPollAt = 0L
            lastPoll = 0L
            resendVerification = true
            event(QishuiLoginTrace.Stage.VERIFICATION_RETURN)
            android.util.Log.i("NailongLogin", "Hosted verification returned to original QR attempt")
            return true
        }

        fun remainingVerificationMillis(): Long =
            (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)

        fun close() {
            gate.close()
            transport.dispatcher.cancelAll()
            transport.connectionPool.evictAll()
            synchronized(jar) { jar.clear(); browserPollCookies.clear() }
            responseSession.clear()
            verificationParams = emptyMap()
            resendVerification = false
            token = ""
        }
    }
}
