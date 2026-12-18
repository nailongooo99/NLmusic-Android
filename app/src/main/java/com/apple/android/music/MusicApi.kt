package com.apple.android.music

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class ResultPage<T>(
    val items: List<T>, val note: String = "", val isLive: Boolean = true,
    val page: Int = 1, val hasMore: Boolean = false, val total: Int = 0,
    val failed: Boolean = false, val updatedAt: Long = 0L
)

/** Metadata requests follow LX source adapters. Unofficial upstream endpoints may change without notice. */
object MusicApi {
    private fun <T> ResultPage<T>.stampFetched(): ResultPage<T> =
        if (isLive && !failed && items.isNotEmpty() && updatedAt == 0L) copy(updatedAt = System.currentTimeMillis()) else this
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private const val LIST_TTL = 3 * 60 * 1000L
    private const val DAILY_CACHE_MS = 10 * 60 * 1000L
    private val dailyMutex = Mutex()
    private data class DailyCache(val savedAt: Long, val accountKey: String, val page: ResultPage<MusicTrack>)
    @Volatile private var cachedDaily: DailyCache? = null
    @Volatile private var dailyGeneration = 0L


    /** Maximum 2 MiB JSON, 8s connect / 10s read, HTTPS only. No permissive TLS or user tokens. */
    internal fun get(url: String): JSONObject {
        return JSONObject(MusicCatalogAdapters.requestBytes(url).toString(Charsets.UTF_8))
    }

    /**
     * Load the NetEase new-song feed with one in-flight request and a bounded stale cache.
     * The network adapter and JSON mapping run off the UI thread; a failed refresh can still
     * render the most recently decoded songs instead of blanking the home section.
     */
    suspend fun dailyRecommendations(force: Boolean = false, accountCookie: String? = null): ResultPage<MusicTrack> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        // Only a one-way hash identifies the in-memory cache bucket; the session cookie
        // is never stored in catalog cache files or included in a cache label.
        val accountKey = accountScopeKey(accountCookie)
        val generationAtStart = dailyGeneration
        cachedDaily?.takeIf { !force && it.accountKey == accountKey && now - it.savedAt < DAILY_CACHE_MS }
            ?.let { return@withContext it.page }
        dailyMutex.withLock {
            val refreshedAt = System.currentTimeMillis()
            // A refresh that completed while this caller waited already satisfies it,
            // including callers that independently requested a forced refresh.
            if (dailyGeneration != generationAtStart)
                cachedDaily?.takeIf { it.accountKey == accountKey }?.let { return@withLock it.page }
            cachedDaily?.takeIf { !force && it.accountKey == accountKey && refreshedAt - it.savedAt < DAILY_CACHE_MS }
                ?.let { return@withLock it.page }
            val stale = cachedDaily?.takeIf { it.accountKey == accountKey }?.page
            try {
                // The capped metadata response is small; keep its blocking HTTPS read on
                // IO and decode/map it away from Compose's main thread.
                val tracks = withTimeout(15_000L) { MusicCatalogAdapters.neteaseDailyRecommendations(accountCookie) }
                val result = ResultPage(tracks, isLive = true, updatedAt = System.currentTimeMillis())
                cachedDaily = DailyCache(System.currentTimeMillis(), accountKey, result)
                dailyGeneration++
                result
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (stale != null && stale.items.isNotEmpty()) {
                    stale.copy(note = "网络更新失败，暂时显示上次加载的每日推荐")
                } else {
                    ResultPage(emptyList(), "每日推荐暂不可用：${error.message.orEmpty().take(90)}", false)
                }
            }
        }
    }

    /** Public new-song charts are explicitly distinguished from private daily recommendations. */
    suspend fun dailyRecommendations(platform: Platform, force: Boolean = false,
                                     accountCookie: String? = null, qishuiMode: String = "default"): ResultPage<MusicTrack> {
        if (platform == Platform.NETEASE) return dailyRecommendations(force, accountCookie)
        if (platform == Platform.QISHUI) return withContext(Dispatchers.IO) { QishuiProvider.daily(accountCookie, qishuiMode).stampFetched() }
        if (platform == Platform.BILIBILI) return kotlinx.coroutines.runInterruptible(Dispatchers.IO) { BilibiliProvider.daily().stampFetched() }
        if (platform == Platform.QQ && !accountCookie.isNullOrBlank()) {
            val tracks = try { withContext(Dispatchers.IO) { QQAccountData.daily(accountCookie) } }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (_: Exception) { emptyList() }
            if (tracks.isNotEmpty()) return ResultPage(tracks, "QQ音乐 · 账号每日推荐", true, updatedAt = System.currentTimeMillis())
        }
        val chart = baselineCharts(platform).firstOrNull { it.name.contains("新歌") }
            ?: baselineCharts(platform).firstOrNull()
            ?: return ResultPage(emptyList(), "该平台暂无推荐接口", false)
        val result = tracks(chart, force = force).stampFetched()
        return result.copy(note = listOf("${platform.title} · ${chart.name}（公开榜单，非账号个性化推荐）",
            result.note).filter { it.isNotBlank() }.joinToString("；"))
    }

    private fun JSONObject.obj(k: String) = optJSONObject(k) ?: JSONObject()
    private fun JSONObject.arr(k: String) = optJSONArray(k) ?: JSONArray()
    private fun JSONArray.objects() = (0 until length()).mapNotNull(::optJSONObject)
    private fun JSONObject.string(vararg keys: String): String {
        keys.forEach { k ->
            val value = optString(k, "").trim()
            if (value.isNotEmpty() && value != "null") return value
        }
        return ""
    }

    /** Core lists copied as ID/name metadata from reference/lx-music-mobile/src/utils/musicSdk/(platform)/leaderboard.js. */
    fun baselineCharts(p: Platform): List<MusicCollection> {
        val data = when (p) {
            Platform.QQ -> listOf("4" to "流行指数榜", "26" to "热歌榜", "27" to "新歌榜",
                "62" to "飙升榜", "58" to "说唱榜", "5" to "内地榜")
            Platform.NETEASE -> listOf("19723756" to "飙升榜", "3779629" to "新歌榜",
                "2884035" to "原创榜", "3778678" to "热歌榜",
                "991319590" to "说唱榜", "71384707" to "古典榜")
            Platform.KUGOU -> listOf("8888" to "TOP500", "6666" to "飙升榜",
                "59703" to "蜂鸟流行音乐榜", "52144" to "抖音热歌榜",
                "23784" to "网络榜", "33164" to "纯音乐榜")
            Platform.KUWO -> listOf("93" to "飙升榜", "17" to "新歌榜",
                "16" to "热歌榜", "158" to "抖音热歌榜",
                "145" to "会员榜", "26" to "怀旧榜")
            Platform.QISHUI -> return QishuiProvider.baselineCharts()
            Platform.BILIBILI -> return BilibiliProvider.baseline()
            Platform.MIGU -> listOf("27553319" to "新歌榜", "27186466" to "热歌榜",
                "27553408" to "原创榜", "75959118" to "音乐风向榜",
                "76557036" to "彩铃分贝榜", "76557745" to "会员臻爱榜")
        }
        return data.map { (id, name) -> MusicCollection(id, name, p, CollectionKind.BOARD) }
    }

    private fun rankRecords(root: JSONObject): List<JSONObject> {
        val records = mutableListOf<JSONObject>()
        fun visit(value: Any?, depth: Int) {
            if (depth > 12) return
            when (value) {
                is JSONObject -> {
                    records.add(value)
                    val keys = value.keys()
                    while (keys.hasNext()) visit(value.opt(keys.next()), depth + 1)
                }
                is JSONArray -> for (i in 0 until value.length()) visit(value.opt(i), depth + 1)
            }
        }
        visit(root, 0)
        return records
    }

    private fun chartKey(p: Platform) = when (p) {
        Platform.BILIBILI -> "boards:bili:v2"
        Platform.KUWO, Platform.MIGU -> "boards:${p.key}:v2"
        else -> "boards:${p.key}"
    }
    private fun playlistKey(p: Platform, sort: SortType, page: Int) =
        "lists:${p.key}:${sort.name}:$page"

    internal suspend fun cachedCharts(p: Platform) = cachedCollections(chartKey(p))
    internal suspend fun cachedPlaylists(p: Platform, sort: SortType) =
        if (p != Platform.BILIBILI && sort in p.availableSorts()) cachedCollections(playlistKey(p, sort, 1)) else null

    suspend fun charts(p: Platform): ResultPage<MusicCollection> =
        collectionPage(chartKey(p), "${p.title} · 排行榜") { fetchCharts(p) }

    private fun fetchCharts(p: Platform): ResultPage<MusicCollection> {
        val baseline = baselineCharts(p)
        if (p == Platform.QISHUI) return ResultPage(baseline, "汽水公开榜单", true)
        if (p == Platform.BILIBILI) return BilibiliProvider.charts()
        return try {
            val (url, itemsPath) = when (p) {
                Platform.QQ -> "https://c.y.qq.com/v8/fcg-bin/fcg_myqq_toplist.fcg?g_tk=1928093487&inCharset=utf-8&outCharset=utf-8&notice=0&format=json&uin=0&needNewCode=1&platform=h5" to "qq"
                Platform.NETEASE -> "https://music.163.com/api/toplist/detail" to "wy"
                Platform.KUGOU -> "https://m.kugou.com/rank/list?json=true" to "kg"
                Platform.KUWO -> "https://qukudata.kuwo.cn/q.k?op=query&cont=tree&node=2&pn=0&rn=1000&fmt=json&level=2" to "kw"
                Platform.MIGU -> "https://app.c.nf.migu.cn/pc/bmw/rank/rank-index/v1.0" to "mg"
                Platform.QISHUI -> error("汽水榜单使用独立适配器")
                Platform.BILIBILI -> error("哔哩哔哩榜单使用独立适配器")
            }
            val root = if (p == Platform.MIGU) JSONObject(MusicCatalogAdapters.requestBytes(url,
                headers = mapOf("Referer" to "https://app.c.nf.migu.cn/", "channel" to "0146921",
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 5.1.1) AppleWebKit/537.36 Chrome/59.0 Mobile Safari/537.36")).toString(Charsets.UTF_8))
                else get(url)
            val records: List<JSONObject> = when (itemsPath) {
                "qq" -> root.obj("data").arr("topList").objects()
                "wy" -> root.arr("list").objects()
                "kg" -> root.obj("rank").arr("list").objects()
                "kw", "mg" -> rankRecords(root)
                else -> emptyList()
            }
            // LX providers do not all call the identifier `id` or the image `pic`.
            val liveCharts = records.mapNotNull { entry ->
                val param = entry.obj("displayLogId").obj("param")
                val id = if (p == Platform.KUWO) entry.string("sourceid", "sourceId")
                    else if (p == Platform.MIGU) param.string("rankId").ifBlank { entry.string("rankId", "columnId") }
                    else entry.string("id", "rankid", "sourceid", "resId", "columnId", "topId")
                val name = param.string("rankName").ifBlank { entry.string("title", "name", "rankname", "rankName", "topTitle", "columnTitle", "title_h5") }
                if (id.isBlank() || name.isBlank()) return@mapNotNull null
                val cover = entry.string("picUrl", "coverImgUrl", "imgurl", "imgUrl", "pic",
                    "imageUrl", "img", "frontPicUrl", "cover", "cover_url", "picurl", "image", "img1", "img2", "rankPic", "bigPic", "smallPic")
                MusicCollection(id, name, p, CollectionKind.BOARD, artworkUrl(cover))
            }.groupBy { it.id }.values.map { group -> group.firstOrNull { it.cover.isNotBlank() } ?: group.first() }
            val known = liveCharts.mapTo(mutableSetOf()) { it.id }
            val updated = (liveCharts + baseline.filterNot { it.id in known }).distinctBy { it.id }
            ResultPage(updated,
                if (updated.any { it.cover.isNotBlank() }) "" else "暂未获取官方榜单封面，已使用本地榜单样式",
                liveCharts.isNotEmpty())
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) {
            ResultPage(baseline, "在线榜单封面更新失败，已显示 LX 榜单名称（${e.message?.take(64) ?: "网络错误"}）", false)
        }
    }

    /** It is preferable to show an honest unsupported-filter state than to relabel unrelated playlists. */
    suspend fun playlists(p: Platform, sort: SortType, page: Int = 1): ResultPage<MusicCollection> {
        val requested = page.coerceIn(1, 100)
        if (sort !in p.availableSorts()) return unsupported(p, sort)
        if (p == Platform.BILIBILI) return kotlinx.coroutines.runInterruptible(Dispatchers.IO) { BilibiliProvider.playlists(requested).stampFetched() }
        return collectionPage(playlistKey(p, sort, requested), "${p.title} · ${sort.label} · 第 $requested 页",
            preferCached = requested > 1) {
            try {
                when (p) {
                    Platform.QQ -> qqPlaylists(sort, requested)
                    Platform.NETEASE -> neteasePlaylists(sort, requested)
                    Platform.KUGOU -> kugouPlaylists(sort, requested)
                    Platform.KUWO -> kuwoPlaylists(sort, requested)
                    Platform.MIGU -> miguPlaylists(sort, requested)
                    Platform.QISHUI -> QishuiProvider.recommendedPlaylists(requested)
                    Platform.BILIBILI -> error("哔哩哔哩收藏夹使用独立适配器")
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (e: Exception) {
                ResultPage(emptyList(), "${p.title} 歌单暂不可用：${e.message?.take(100) ?: "请求失败"}",
                    false, requested, failed = true)
            }
        }
    }

    private fun qqPlaylists(sort: SortType, page: Int): ResultPage<MusicCollection> {
        if (sort !in setOf(SortType.RECOMMEND, SortType.HOT, SortType.NEW))
            return unsupported(Platform.QQ, sort)
        val playlist = JSONObject().put("module", if (sort == SortType.RECOMMEND)
            "music.playlist.PlaylistSquare" else "playlist.PlayListCategoryServer")
            .put("method", if (sort == SortType.RECOMMEND) "GetRecommendWhole" else "get_category_content")
            .put("param", if (sort == SortType.RECOMMEND)
                JSONObject().put("IsReqFeed", true).put("FeedReq", JSONObject().put("From", (page - 1) * 36).put("Size", 36))
                else JSONObject().put("titleid", if (sort == SortType.HOT) 3 else 2)
                    .put("caller", "0").put("category_id", if (sort == SortType.HOT) 3 else 2)
                    .put("size", 36).put("page", page - 1).put("use_page", 1))
        val data = JSONObject().put("comm", JSONObject().put("cv", 1602).put("ct", 20))
            .put("playlist", playlist)
        val root = get("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&platform=wk_v15.json&data=${enc(data.toString())}")
        val content = root.obj("playlist").obj("data")
        val results = if (sort == SortType.RECOMMEND) {
            content.obj("FeedRsp").arr("List").objects().mapNotNull { item ->
                val basic = item.obj("Playlist").obj("basic")
                collectionOf(basic.string("tid"), basic.string("title"),
                    Platform.QQ, basic.obj("cover").string("medium_url", "default_url"),
                    basic.obj("creator").string("nick"), basic.nonnegativeCount("listen_num", "listenNum", "listennum", "visitnum")
                        ?: item.nonnegativeCount("listen_num", "listenNum", "listennum", "visitnum"))
            }
        } else {
            content.obj("content").arr("v_item").objects().mapNotNull { item ->
                val basic = item.obj("basic")
                collectionOf(basic.string("tid"), basic.string("title"),
                    Platform.QQ, basic.obj("cover").string("medium_url", "default_url"),
                    basic.obj("creator").string("nick"), basic.nonnegativeCount("listen_num", "listenNum", "listennum", "visitnum")
                        ?: item.nonnegativeCount("listen_num", "listenNum", "listennum", "visitnum"))
            }
        }
        return fromCards(results, page, 36)
    }

    private fun neteasePlaylists(sort: SortType, page: Int): ResultPage<MusicCollection> {
        if (sort !in setOf(SortType.HOT, SortType.NEW)) return unsupported(Platform.NETEASE, sort)
        val order = if (sort == SortType.NEW) "new" else "hot"
        // May stop working: upstream LX uses an authenticated encrypted weapi equivalent.
        val params = JSONObject().put("cat", "全部").put("order", order).put("limit", 30)
            .put("offset", (page - 1) * 30).put("total", true)
        val root = JSONObject(MusicCatalogAdapters.requestBytes(
            "https://music.163.com/weapi/playlist/list", "POST",
            MusicSignatures.neteaseWeapi(params),
            mapOf("Content-Type" to "application/x-www-form-urlencoded; charset=utf-8",
                "Referer" to "https://music.163.com/")).toString(Charsets.UTF_8))
        val results = root.arr("playlists").objects().mapNotNull { item ->
            collectionOf(item.string("id"), item.string("name"), Platform.NETEASE,
                item.string("coverImgUrl"), item.obj("creator").string("nickname"), item.nonnegativeCount("playCount"))
        }
        return fromCards(results, page, 30, root.optInt("total"))
    }

    private fun kugouPlaylists(sort: SortType, page: Int): ResultPage<MusicCollection> {
        val sortId = when (sort) {
            SortType.RECOMMEND -> "5"; SortType.HOT -> "6"; SortType.NEW -> "7"
            SortType.COLLECT -> "3"; SortType.RISE -> "8"
        }
        // LX's old `www2.kugou.kugou.com` cannot pass hostname verification.
        // Query known HTTPS Kugou mobile domains, never bypass TLS validation.
        val endpoints = listOf(
            "https://m.kugou.com/plist/index?json=true&page=$page&pagesize=30",
            // The original LX HTTP mobilecdnbj host has a certificate/hostname mismatch
            // on HTTPS. Use the alternate mobile host and its category/special contract,
            // rather than bypassing TLS verification or retrying the broken hostname.
            "https://mobiles.kugou.com/api/v3/category/special?withsong=1&sort=$sortId&plat=0&ugc=1&page=$page&categoryid=0&pagesize=30&version=9108",
        )
        var failure = "接口没有返回歌单"
        for ((index, endpoint) in endpoints.withIndex()) {
            if (index == 0 && sort != SortType.RECOMMEND) continue // do not relabel recommendations as hot/new
            val loaded = runCatching { get(endpoint) }
            if (loaded.isFailure) { failure = loaded.exceptionOrNull()?.message.orEmpty(); continue }
            val root = loaded.getOrThrow()
            val records = when {
                root.obj("plist").obj("list").arr("info").length() > 0 ->
                    root.obj("plist").obj("list").arr("info").objects()
                root.obj("data").arr("info").length() > 0 -> root.obj("data").arr("info").objects()
                else -> root.obj("data").arr("special").objects()
            }
            val items = records.mapNotNull { item ->
                collectionOf(item.string("specialid", "global_specialid", "id"),
                    item.string("specialname", "name"), Platform.KUGOU,
                    item.string("imgurl", "img", "cover"), item.string("nickname", "username"), item.nonnegativeCount("playcount", "play_count", "playTimes"))
            }
            if (items.isNotEmpty()) return fromCards(items, page, 30,
                root.obj("data").optInt("total", root.obj("plist").obj("list").optInt("total")))
        }
        return ResultPage(emptyList(), "酷狗${sort.label}歌单暂不可用：$failure（已拒绝证书域名不匹配的旧接口）", false)
    }

    private fun kuwoPlaylists(sort: SortType, page: Int): ResultPage<MusicCollection> {
        if (sort !in setOf(SortType.NEW, SortType.HOT)) return unsupported(Platform.KUWO, sort)
        val order = if (sort == SortType.HOT) "hot" else "new"
        val root = get("https://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?loginUid=0&loginSid=0&appUid=76039576&pn=$page&rn=36&order=$order")
        val result = root.obj("data").arr("data").objects().mapNotNull { item ->
            collectionOf(item.string("id"), item.string("name"), Platform.KUWO,
                item.string("img"), item.string("uname"), item.nonnegativeCount("listencnt", "playcnt", "playnum"))
        }
        return fromCards(result, page, 36, root.obj("data").optInt("total"))
    }

    private fun miguPlaylists(sort: SortType, page: Int): ResultPage<MusicCollection> {
        if (sort != SortType.RECOMMEND) return unsupported(Platform.MIGU, sort)
        val root = get("https://app.c.nf.migu.cn/pc/bmw/page-data/playlist-square-recommend/v1.0?templateVersion=2&pageNo=$page")
        val collected = mutableListOf<MusicCollection>()
        fun walk(arr: JSONArray) {
            arr.objects().forEach { item ->
                if (item.optString("resType") == "2021") {
                    collectionOf(item.string("resId"), item.string("txt"), Platform.MIGU,
                        item.string("img"), item.string("txt2"), item.nonnegativeCount("playNum", "play_count"))?.let(collected::add)
                }
                item.optJSONArray("contents")?.let(::walk)
            }
        }
        val data = root.obj("data")
        walk(data.arr("contents"))
        return fromCards(collected, page, 36, data.optInt("totalCount"))
    }

    private fun unsupported(p: Platform, s: SortType): ResultPage<MusicCollection> =
        ResultPage(emptyList(), "${p.title} 当前接口未提供「${s.label}」独立筛选，未使用其他分类冒充", false)

    private fun collectionOf(id: String, name: String, p: Platform, pic: String, subtitle: String, playCount: Long? = null): MusicCollection? =
        if (id.isBlank() || name.isBlank()) null else
            MusicCollection(id, name, p, CollectionKind.PLAYLIST, artworkUrl(pic), subtitle, playCount)
    private fun fromCards(items: List<MusicCollection>, page: Int = 1, limit: Int = 36,
                          total: Int = 0): ResultPage<MusicCollection> =
        ResultPage(items.distinctBy { it.id },
            if (items.isEmpty()) "接口返回空列表；可能需要登录或平台已升级 API" else "",
            items.isNotEmpty(), page, items.size >= limit && (total <= 0 || page * limit < total), total)

    /** Display results in app, paging with LX's per-provider page/offset conventions. */
    suspend fun search(platform: Platform, keywords: String, page: Int = 1): ResultPage<MusicTrack> =
        if (keywords.isBlank()) ResultPage(emptyList()) else
            MusicCatalogAdapters.search(platform, keywords, page.coerceIn(1, 100)).also {
                RuntimeLog.event("search", "platform=${platform.key} page=$page records=${it.items.size} failed=${it.failed}")
            }

    suspend fun searchPlaylists(platform: Platform, keywords: String, page: Int = 1): ResultPage<MusicCollection> =
        if (keywords.isBlank()) ResultPage(emptyList()) else
            MusicCatalogAdapters.searchPlaylists(platform, keywords, page.coerceIn(1, 100))

    // Keep the source identity on every item. Do not merge different recordings by title alone.
    internal suspend fun <T> aggregateSearch(page: Int, fetch: suspend (Platform) -> ResultPage<T>,
                                             key: (T) -> String): ResultPage<T> = coroutineScope {
        val results = Platform.entries.map { platform -> async { fetch(platform) } }.awaitAll()
        val successful = results.filterNot { it.failed }
        val items = successful.flatMap { it.items }.distinctBy(key)
        val failures = results.count { it.failed }
        ResultPage(items, if (failures > 0) "$failures 个平台暂不可用，可切换单平台重试" else "",
            successful.isNotEmpty(), page, page < 100 && successful.any { it.hasMore },
            successful.sumOf { it.total }, failures == results.size)
    }
    suspend fun searchAll(keywords: String, page: Int = 1): ResultPage<MusicTrack> =
        aggregateSearch(page, { search(it, keywords, page) }, { "${it.platform.key}:${it.id}" })
    suspend fun searchAllPlaylists(keywords: String, page: Int = 1): ResultPage<MusicCollection> =
        aggregateSearch(page, { searchPlaylists(it, keywords, page) }, { "${it.platform.key}:${it.id}:${it.kind}" })

    suspend fun hotWords(platform: Platform): ResultPage<String> = MusicCatalogAdapters.hotWords(platform)

    /** Canonicalize provider image placeholders without allowing insecure image downloads. */
    internal fun artworkUrl(raw: String): String {
        val value = raw.trim().replace("{size}", "240").replace("\\/", "/")
        val url = when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            else -> value
        }
        return if (url.startsWith("https://") && url.length <= 2048) url else ""
    }

    // CurrentMusicX SessionReadCache per-key request coalescing and LX metadata-only persistence.
    private val catalogLocks = Array(32) { Mutex() }

    private fun catalogLock(key: String) = catalogLocks[(key.hashCode() and Int.MAX_VALUE) % catalogLocks.size]
    private fun trackPrefix(collection: MusicCollection) =
        "playlist-v2:${collection.platform.key}:${collection.kind}:${collection.id}:"

    private fun <T> readPage(context: Context, key: String, decode: (JSONObject) -> T):
        Pair<Long, ResultPage<T>>? = runCatching {
        val bytes = MusicResourceCache.read(context, "catalog", key) ?: return null
        val json = JSONObject(bytes.toString(Charsets.UTF_8))
        val array = json.getJSONArray("items")
        val items = array.objects().map(decode)
        if (items.size != array.length()) return null
        json.getLong("savedAt") to ResultPage(items, json.optString("note"), true,
            json.getInt("page"), json.optBoolean("hasMore"), json.optInt("total"), updatedAt = json.getLong("savedAt"))
    }.getOrNull()

    private fun writePage(context: Context, key: String, label: String, page: ResultPage<*>, items: JSONArray): Boolean {
        val json = JSONObject().put("savedAt", page.updatedAt.takeIf { it > 0 } ?: System.currentTimeMillis())
            .put("note", page.note).put("page", page.page)
            .put("hasMore", page.hasMore).put("total", page.total).put("items", items)
        return MusicResourceCache.write(context, "catalog", key, json.toString().toByteArray(Charsets.UTF_8), label)
    }

    private fun decodeCollection(json: JSONObject): MusicCollection = MusicCollection(
        json.getString("id"), json.getString("name"), Platform.entries.first { it.key == json.getString("platform") },
        CollectionKind.valueOf(json.getString("kind")), json.optString("cover"), json.optString("subtitle"), json.nonnegativeCount("playCount")
    )

    private suspend fun cachedCollections(key: String): ResultPage<MusicCollection>? = withContext(Dispatchers.IO) {
        val context = MusicRuntime.appContext ?: return@withContext null
        readPage(context, key, ::decodeCollection)?.second?.also {
            ArtworkCache.warm(it.items.asSequence().map(MusicCollection::cover))
        }
    }

    private suspend fun collectionPage(key: String, label: String, preferCached: Boolean = false, fetch: () -> ResultPage<MusicCollection>):
        ResultPage<MusicCollection> = withContext(Dispatchers.IO) {
        val context = MusicRuntime.appContext
        if (context == null) return@withContext kotlinx.coroutines.runInterruptible { fetch() }
        catalogLock(key).withLock {
            val cached = readPage(context, key, ::decodeCollection)
            val result = if (cached != null && (preferCached || isFresh(cached.first, LIST_TTL))) cached.second
            else {
                val fresh = kotlinx.coroutines.runInterruptible { fetch() }
                if (fresh.isLive && !fresh.failed && fresh.items.isNotEmpty()) {
                    val stamped = fresh.copy(updatedAt = System.currentTimeMillis())
                    writePage(context, key, label, stamped, BackupCodec.collectionsJson(stamped.items))
                    stamped
                } else cached?.second?.copy(note = "在线更新失败，显示上次缓存的列表") ?: fresh
            }
            ArtworkCache.warm(result.items.asSequence().map(MusicCollection::cover))
            result
        }
    }

    private fun warmTracks(collection: MusicCollection, page: ResultPage<MusicTrack>, priority: Boolean) {
        ArtworkCache.warm(sequenceOf(collection.cover) + page.items.asSequence().map(MusicTrack::cover), priority)
    }

    internal suspend fun cachedTracks(collection: MusicCollection, priority: Boolean): ResultPage<MusicTrack>? {
        if(collection.platform==Platform.BILIBILI && !collection.isLocalPlaylist) return null
        val context = MusicRuntime.appContext ?: return null
        return withContext(Dispatchers.IO) {
            val page = if (collection.isLocalPlaylist) localTracks(context, collection, 1)
                else readTrackPage(context, trackPrefix(collection) + "1")
            page?.also { warmTracks(collection, it, priority) }
        }
    }

    private suspend fun localTracks(context: Context, collection: MusicCollection, page: Int): ResultPage<MusicTrack> {
        val songs = try { MusicRuntime.user(context).localSongs(collection) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) {
            return ResultPage(emptyList(), "本地歌单读取失败：${e.message.orEmpty().take(80)}", false, page, failed = true)
        }
        return ResultPage(if (page == 1) songs else emptyList(), page = page, total = songs.size)
    }

    /** Reuse the already verified first page when importing, including the canonical provider ID. */
    internal suspend fun cacheImportedTracks(collection: MusicCollection, result: ResultPage<MusicTrack>) {
        val context = MusicRuntime.appContext ?: return
        if (!result.isLive || result.failed || result.page != 1 || result.items.isEmpty()) return
        val prefix = trackPrefix(collection)
        withContext(Dispatchers.IO) {
            catalogLock(prefix).withLock {
                if (writeTracks(context, collection, prefix + "1", result)) {
                    MusicResourceCache.invalidateCatalog(context, prefix, keepPage = 1)
                }
            }
            warmTracks(collection, result, priority = true)
        }
    }

    private fun writeTracks(context: Context, collection: MusicCollection, key: String, result: ResultPage<MusicTrack>): Boolean =
        writePage(context, key, "${collection.name} · ${collection.platform.title} · 第 ${result.page} 页",
            result, JSONArray().apply { result.items.forEach { put(it.copy(playableUri = "").toJson()) } })

    private fun readTrackPage(context: Context, key: String): ResultPage<MusicTrack>? =
        readPage(context, key) { MusicTrack.fromJson(it).copy(playableUri = "") }?.second

    /** Playlist and chart detail from LX-compatible provider metadata adapters. */
    suspend fun tracks(collection: MusicCollection, page: Int = 1, force: Boolean = false,
                       priority: Boolean = false): ResultPage<MusicTrack> {
        val context = MusicRuntime.appContext
        if (collection.isLocalPlaylist) {
            if (context == null) return ResultPage(emptyList(), "本地歌单尚未初始化", false, failed = true)
            return localTracks(context, collection, page).also { warmTracks(collection, it, priority = true) }
        }
        val requested = page.coerceIn(1, 100)
        CrashReportStore.phase("playlist.tracks.${collection.platform.key}")
        // Legacy private bookmarks must never fall through to public catalog requests.
        if (collection.platform == Platform.KUGOU && collection.id.startsWith("kg-account-"))
            return ResultPage(emptyList(), "旧酷狗账号歌单已停止同步；普通酷狗歌单仍可使用", false, requested, failed = true)
        if (collection.platform == Platform.BILIBILI) return kotlinx.coroutines.runInterruptible(Dispatchers.IO) { BilibiliProvider.tracks(collection, requested) }
        if (collection.platform == Platform.QISHUI) return withContext(Dispatchers.IO) {
            QishuiProvider.tracks(collection, requested, MusicAccountVault.qishuiSession())
        }
        if (context == null) return MusicCatalogAdapters.tracks(collection, requested)
        val prefix = trackPrefix(collection)
        val key = "$prefix$requested"
        return withContext(Dispatchers.IO) {
            catalogLock(prefix).withLock {
                val cached = readTrackPage(context, key)
                if (!force && cached != null) {
                    warmTracks(collection, cached, priority)
                    return@withLock cached
                }
                val result = MusicCatalogAdapters.tracks(collection, requested)
                if (result.isLive && !result.failed && result.items.isNotEmpty()) {
                    // A successful explicit refresh replaces the old page sequence.
                    val stored = writeTracks(context, collection, key, result)
                    if (requested == 1 && force) {
                        if (stored) MusicResourceCache.invalidateCatalog(context, prefix, keepPage = 1)
                        else if (cached != null) return@withLock cached.copy(note = "未能保存更新，显示上次缓存的歌曲")
                    }
                    warmTracks(collection, result, priority)
                    result
                } else if (cached != null && (result.failed || !result.isLive)) {
                    cached.copy(note = "在线更新失败，显示上次缓存的歌曲")
                } else result
            }
        }
    }

    private fun isFresh(savedAt: Long, ttl: Long) = System.currentTimeMillis() - savedAt in 0..ttl
}
