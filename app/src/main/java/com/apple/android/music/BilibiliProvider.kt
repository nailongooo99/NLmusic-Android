// SPDX-License-Identifier: GPL-3.0-only
package com.apple.android.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.io.IOException

internal object BilibiliProvider {
    private const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Mobile Safari/537.36"
    private const val BASE = "https://api.bilibili.com"
    private val bvidPattern = Regex("BV[0-9A-Za-z]{10}")
    private val mixin = intArrayOf(46,47,18,2,53,8,23,32,15,50,10,31,58,3,45,35,27,43,5,49,33,9,42,19,29,28,14,39,12,38,41,13,37,48,7,16,24,55,40,61,26,17,0,1,60,51,30,4,22,25,54,21,56,59,6,63,57,62,11,36,20,34,44,52)
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS).callTimeout(14, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    private fun prefs(context: Context) = context.getSharedPreferences("nlmusic_bili_subtitles", Context.MODE_PRIVATE)
    // Official QR authorization only. Credentials are isolated in Keystore-backed no-backup storage.
    private var storage: BilibiliSessionStorage? = null
    var accountProfile by mutableStateOf<NeteaseAccountProfile?>(null)
        private set
    @Synchronized fun initialize(context: Context) {
        if (storage != null) return
        val saved = BilibiliSessionStorage(context.applicationContext)
        storage = saved
        val document = saved.load() ?: return
        val profile = document.optJSONObject("profile")?.let { NeteaseAccountProfile.fromJson(it) } ?: return
        val cookie = document.optString("cookie")
        val mid = profile.id.toLongOrNull()?.takeIf { it > 0 } ?: return
        if (cookie.isNotBlank()) {
            session = cookie; owner = mid; accountProfile = profile; revision++; sessionGeneration = revision
        }
    }
    @Volatile private var session = ""
    @Volatile private var owner = 0L
    @Volatile private var revision = 0L
    var sessionGeneration by mutableStateOf(0L)
        private set
    @Volatile private var wbiKey = ""
    @Volatile private var wbiTime = 0L
    val loggedIn: Boolean get() = owner > 0 && session.isNotBlank()
    private data class Session(val cookie: String, val mid: Long, val revision: Long)
    @Synchronized private fun snapshot() = Session(session, owner, revision)
    @Synchronized fun logout() {
        storage?.clear()
        session = ""; owner = 0; accountProfile = null; revision++; sessionGeneration = revision; wbiKey = ""; wbiTime = 0
    }
    private fun checkSession(s: Session) { if (snapshot().revision != s.revision) throw IOException("哔哩哔哩账号已切换，请重试") }
    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8").replace("+","%20").replace("*","%2A").replace("%7E","~")
    internal fun signedQuery(values: Map<String,String>, key: String, timestamp: Long): String {
        require(key.length == 32)
        val query = (values + ("wts" to timestamp.toString())).toSortedMap().entries.joinToString("&") {
            enc(it.key) + "=" + enc(it.value.replace(Regex("[!'()*]"), ""))
        }
        val md5 = MessageDigest.getInstance("MD5").digest((query + key).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        return "$query&w_rid=$md5"
    }
    private fun request(url: String, cookie: String = "", range: Boolean = false): okhttp3.Response {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Referer", "https://www.bilibili.com/")
        val host = req.build().url.host
        if (cookie.isNotBlank() && host in setOf("api.bilibili.com", "passport.bilibili.com"))
            req.header("Cookie", cookie)
        if (range) req.header("Range", "bytes=0-0")
        return client.newCall(req.build()).execute()
    }
    private fun root(url: String, cookie: String = ""): JSONObject =
        request(url,cookie).use { r ->
            if (!r.isSuccessful) throw IOException("哔哩哔哩 HTTP ${r.code}")
            JSONObject(r.body?.string() ?: throw IOException("哔哩哔哩响应为空"))
        }
    private fun data(root: JSONObject): JSONObject {
        val code = root.optInt("code", -1)
        if (code != 0) throw IOException(if(code == -101 || code == -111) "请先登录哔哩哔哩" else "哔哩哔哩请求失败 ($code)")
        return root.optJSONObject("data") ?: throw IOException("哔哩哔哩数据为空")
    }
    private fun api(path: String, s: Session = snapshot()) = data(root(BASE+path,s.cookie))
    private fun signed(path: String, params: Map<String,String>, s: Session): JSONObject {
        val now = System.currentTimeMillis()
        var key = wbiKey
        if (key.length != 32 || now-wbiTime !in 0L..1800000L) {
            val img = root(BASE+"/x/web-interface/nav",s.cookie).optJSONObject("data")?.optJSONObject("wbi_img") ?: throw IOException("WBI 暂不可用")
            val raw = listOf("img_url","sub_url").joinToString("") { img.optString(it).substringAfterLast('/').substringBefore('.') }
            require(raw.length >= 64) { "WBI 数据不完整" }
            key = mixin.map { raw[it] }.joinToString("").take(32)
            wbiKey=key; wbiTime=now
        }
        return api("$path?"+signedQuery(params,key,now/1000),s)
    }
    private fun JSONArray?.rows(): List<JSONObject> = if(this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
    private fun secure(raw: String) = when {
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("http://") -> "https://"+raw.removePrefix("http://")
        else -> raw
    }
    private fun clean(raw: String) = android.text.Html.fromHtml(raw,android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
    private fun seconds(raw: String): Long = raw.split(':').fold(0L) { acc, part ->
        (acc.coerceAtMost(86400L)*60+(part.toLongOrNull() ?: 0L)).coerceIn(0,86400L)
    }
    private fun track(row: JSONObject): MusicTrack? {
        val bv = row.optJSONObject("history")?.optString("bvid").orEmpty().ifBlank { row.optString("bvid") }.takeIf(bvidPattern::matches) ?: return null
        val title = clean(row.optString("title")).takeIf(String::isNotBlank) ?: return null
        val author = row.optJSONObject("owner") ?: row.optJSONObject("upper")
        val name = clean(author?.optString("name").orEmpty().ifBlank { row.optString("author").ifBlank { row.optString("author_name") } }).ifBlank { "哔哩哔哩" }
        val metadata = JSONObject().put("bvid",bv)
        val cid = row.optString("cid").takeIf { it.toLongOrNull()?.let { v -> v > 0 } == true }
        if(cid != null) metadata.put("cid",cid)
        val mid = author?.optLong("mid") ?: row.optLong("mid")
        if(mid > 0) metadata.put("artistRefs", JSONArray().put(JSONObject().put("id",mid.toString()).put("name",name)))
        return MusicTrack(bv,title,name,Platform.BILIBILI,
            secure(row.optString("pic").ifBlank { row.optString("cover").ifBlank { row.optString("cover_url") } }),
            duration=seconds(row.optString("duration"))*1000,extra=metadata.toString())
    }
    private fun videoId(song: MusicTrack): String = song.id.substringBefore(':').also { require(bvidPattern.matches(it)) }
    private fun view(bv: String, s: Session) = api("/x/web-interface/view?bvid=$bv",s)
    private fun cid(song: MusicTrack, s: Session): String {
        val explicit = runCatching { JSONObject(song.extra).optString("cid") }.getOrDefault("")
        return explicit.takeIf { it.toLongOrNull()?.let { v -> v > 0 } == true }
            ?: view(videoId(song),s).optString("cid").takeIf { it.toLongOrNull()?.let { v -> v > 0 } == true }
            ?: throw IOException("视频分 P 标识不可用")
    }
    private fun mediaHost(host: String): Boolean = host == "bilivideo.com" || host.endsWith(".bilivideo.com") ||
        host == "bilivideo.cn" || host.endsWith(".bilivideo.cn") || host == "bilibili.com" || host.endsWith(".bilibili.com") || host.endsWith(".hdslb.com") || host.endsWith(".akamaized.net") || host.endsWith(".akamaihd.net")
    private fun mediaAllowed(url: String) = SafeNet.validHttps(url) && runCatching {
        mediaHost(java.net.URI(url).host.orEmpty().lowercase(Locale.ROOT))
    }.getOrDefault(false)
    fun resolve(song: MusicTrack, rejected: Set<String> = emptySet(), quality: String = "highest", exact: Boolean = false, audioOnly: Boolean = false): MusicTrack {
        val s=snapshot()
        val bv=videoId(song); val c=cid(song,s)
        var segmented=false
        val checked=rejected.toMutableSet()
        for((format,qn) in listOf("4048" to 80,"16" to 80,"1" to 80,"0" to 80,"0" to 16)) {
            if(qn==16&&!segmented) continue
            val params=mapOf("bvid" to bv,"cid" to c,"fnval" to format,"qn" to qn.toString(),"fnver" to "0",
                "platform" to if(format=="0") "html5" else "pc")
            val d=try { signed("/x/player/wbi/playurl",params,s) }
                catch (_: IOException) {
                    try { api("/x/player/playurl?"+params.entries.joinToString("&"){enc(it.key)+"="+enc(it.value)},s) }
                    catch (_: IOException) { continue }
                }
            val dash = d.optJSONObject("dash")
            val rows = if (dash != null) {
                val normal = dash.optJSONArray("audio").rows().map { it to BilibiliAudioPolicy.quality(it.optInt("id"), it.optString("codecs"), false, false) }
                val flac = listOfNotNull(dash.optJSONObject("flac")?.optJSONObject("audio")).map { it to "flac" }
                val dolby = dash.optJSONObject("dolby")?.optJSONArray("audio").rows().map { it to "atmos" }
                (normal + flac + dolby).filter { BilibiliAudioPolicy.eligible(it.second, quality, exact) }
                    .sortedWith(compareByDescending<Pair<JSONObject,String>> { it.second == quality }
                        .thenByDescending { BilibiliAudioPolicy.rank(it.second) }.thenByDescending { it.first.optLong("bandwidth") })
            } else {
                val parts=d.optJSONArray("durl").rows()
                if(parts.size>1) segmented=true
                if(!audioOnly && !exact && parts.size==1) parts.map { it to "unknown" } else emptyList()
            }
            val urls=rows.flatMap { (row, actual) ->
                (listOf(row.optString("baseUrl").ifBlank { row.optString("base_url").ifBlank { row.optString("url") } })+
                    (row.optJSONArray("backupUrl") ?: row.optJSONArray("backup_url")).let { array ->
                        if(array==null) emptyList() else (0 until array.length()).map { array.optString(it) }
                    }).map { Triple(secure(it), actual, row.optLong("bandwidth")) }
            }.filter { mediaAllowed(it.first) && it.first !in checked }
            for((url, actual, bandwidth) in urls.take(8)) {
                if (!checked.add(url)) continue
                checkSession(s)
                val accepted=try { request(url,range=true).use { it.isSuccessful && !MediaResponsePolicy.isErrorType(it.header("Content-Type")) } }
                    catch (_: IOException) { false }
                if(accepted) {
                    checkSession(s)
                    val extra=runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject()).put("cid",c)
                        .put("nlmusicActualQuality",actual).put("nlmusicBitrate",bandwidth).put("nlmusicSource","Bilibili")
                    return song.copy(playableUri=url,extra=extra.toString())
                }
            }
        }
        throw IOException("暂无可用的授权视频音轨；请检查网络或登录状态")
    }
    fun mvUrls(song: MusicTrack, height: Int = 720): List<String> {
        val s = snapshot()
        val bv = videoId(song)
        val c = cid(song, s)
        val params = mapOf("bvid" to bv, "cid" to c, "qn" to "80", "fnval" to "16", "fnver" to "0")
        val d = signed("/x/player/wbi/playurl", params, s)
        val rows = d.optJSONObject("dash")?.optJSONArray("video").rows()
            .filter { it.optInt("height", 720) <= height }
            .sortedWith(compareByDescending<JSONObject> { it.optString("codecs").startsWith("avc") }
                .thenByDescending { it.optInt("id") })
        val urls = rows.flatMap { row ->
            listOf(row.optString("baseUrl").ifBlank { row.optString("base_url") }) +
                (row.optJSONArray("backupUrl") ?: row.optJSONArray("backup_url")).let { array ->
                    if (array == null) emptyList() else (0 until array.length()).map { array.optString(it) }
                }
        }.filter(::mediaAllowed).distinct()
        checkSession(s)
        return urls
    }
    fun search(query: String,page: Int): ResultPage<MusicTrack> = safePage(page) {
        val s=snapshot()
        val exact=bvidPattern.find(query.trim())?.value
        if(exact!=null) {
            val rows=if(page==1) listOfNotNull(track(view(exact,s))) else emptyList()
            checkSession(s); return@safePage ResultPage(rows,page=page,total=rows.size)
        }
        val d=signed("/x/web-interface/wbi/search/type",mapOf("search_type" to "video","keyword" to query.take(200),
            "page" to page.toString(),"page_size" to "20","order" to "totalrank"),s)
        val rows=d.optJSONArray("result").rows().mapNotNull(::track).distinctBy { it.id }
        checkSession(s)
        ResultPage(rows,page=page,hasMore=rows.isNotEmpty() && page<d.optInt("numPages"),total=d.optInt("numResults",rows.size))
    }
    private val musicSections=setOf(28,29,30,31,59,193,194,265)
    private val songSections=setOf(28,30,193)
    private val mixedSections=setOf(0,3,130,266,267)
    private val editorial=Regex("综艺|解说|乐评|盘点|吐槽|锐评|reaction|听后感|解析|逐帧|鉴赏|点评|看完|教学|教程|幕后|访谈|采访|花絮|预告|脱口秀|相声|小品|混剪|剪辑|挑战|热搜|爆料|娱乐新闻|音乐ID|唱功分析|歌曲分析|开箱|拆解|背后的故事|一分钟带你|谁能忍住|猜歌|侵权|争议|模仿秀|搞笑|恶搞|整活|一口气看|音乐人反应|复盘|歌手排名|歌曲背后|逐句|为什么|深度解读|看懂|绝了|决赛点评|喜人奇妙夜|快乐大本营|奔跑吧兄弟|王牌对王牌|向往的生活|trailer|introduction film|第[一二三四五六七八九十0-9]+期|^video[_-]",RegexOption.IGNORE_CASE)
    private val performance=Regex("原创曲|原创歌曲|翻唱|演奏|弹唱|演唱会|音乐会|纯音乐|钢琴曲|吉他曲|伴奏|交响曲|完整版音源|官方音源|高音质|无损音质|歌词版|音乐现场|官方MV|巡演|官摄|填词|歌曲合集|现场版|官方完整版|原创】|纯享舞台|\\b(mv|live|cover|remix|instrumental|ost|official audio|music video|lyrics?)\\b",RegexOption.IGNORE_CASE)
    private val songTitle=Regex("《[^》]+》|\\S +[-–—] +\\S")
    private fun musicRows(d:JSONObject,key:String):List<MusicTrack> = d.optJSONArray(key).rows().filter {
        val title=it.optString("title"); val time=seconds(it.optString("duration")); val tid=it.optInt("tid")
        val explicit=performance.containsMatchIn(title)
        time>=60 && title.isNotBlank() && !editorial.containsMatchIn(title) &&
            (if(tid in mixedSections) explicit else tid in musicSections &&
                (explicit || songTitle.containsMatchIn(title) || (tid in songSections && time in 120..600 && title.length<=50)))
    }.sortedByDescending {
        val title=it.optString("title"); val time=seconds(it.optString("duration"))
        (if(performance.containsMatchIn(title)||songTitle.containsMatchIn(title)) 2 else 0)+(if(time in 120..600) 1 else 0)
    }.mapNotNull(::track).distinctBy { it.id }
    private data class Feed(val picks:List<MusicTrack>,val chart:List<MusicTrack>,val fresh:List<MusicTrack>)
    private fun home(page:Int,s:Session):Feed {
        val chart=runCatching { musicRows(api("/x/web-interface/ranking/v2?rid=3&type=all",s),"list") }.getOrDefault(emptyList())
        val fresh=runCatching { musicRows(api("/x/web-interface/newlist?rid=3&pn=$page&ps=30",s),"archives") }.getOrDefault(emptyList())
        val personal=if(s.mid>0) runCatching { musicRows(signed("/x/web-interface/wbi/index/top/feed/rcmd",
            mapOf("ps" to "20","fresh_type" to "4","feed_version" to "V8","homepage_ver" to "1"),s),"item") }.getOrDefault(emptyList()) else emptyList()
        val start=if(chart.isEmpty()) 0 else ((page-1)*5)%chart.size
        val ordered=chart.drop(start)+chart.take(start)
        val picks=diverse(personal.take(6)+ordered.take(5)+fresh+ordered.drop(5),emptySet())
        checkSession(s)
        if(picks.isEmpty()) throw IOException("音乐推荐暂时无法加载")
        return Feed(picks,chart,fresh)
    }
    private fun diverse(rows:List<MusicTrack>,excluded:Set<String>):List<MusicTrack> {
        val seen=excluded.toMutableSet(); val authors=mutableMapOf<String,Int>()
        return rows.filter { seen.add(it.id) }.filter {
            val count=authors.getOrDefault(it.artist,0);authors[it.artist]=count+1;count<2||it.artist.isBlank()
        }.take(10)
    }
    fun baseline():List<MusicCollection> = listOf(
        "chart" to "音乐区热榜","new" to "音乐区新投稿","roam-default" to "漫游 · 默认模式",
        "roam-chart" to "漫游 · 热榜模式","roam-explore" to "漫游 · 探索模式"
    ).map { (id,title)-> MusicCollection(id,title,Platform.BILIBILI,CollectionKind.BOARD) }
    fun charts(): ResultPage<MusicCollection> = try {
        val feed = home(1, snapshot())
        val covers = mapOf("chart" to feed.chart, "new" to feed.fresh,
            "roam-default" to feed.picks, "roam-chart" to feed.chart.drop(1), "roam-explore" to feed.fresh.drop(1))
        ResultPage(baseline().map { item ->
            item.copy(cover = (covers[item.id].orEmpty() + feed.picks + feed.chart + feed.fresh)
                .firstOrNull { SafeNet.validHttps(it.cover) }?.cover.orEmpty())
        }, isLive = true)
    } catch (c: kotlinx.coroutines.CancellationException) { throw c }
    catch (_: Exception) { ResultPage(baseline(), "排行榜封面暂不可用", false, failed=true) }
    fun daily():ResultPage<MusicTrack> = safePage(1) {
        ResultPage(home(1,snapshot()).picks,"哔哩哔哩 · 音乐精选",true)
    }
    fun playlists(page:Int):ResultPage<MusicCollection> = safePage(page) {
        val s=snapshot()
        if(s.mid<=0) return@safePage ResultPage(emptyList(),"登录后显示个人收藏夹；也可导入公开收藏夹 ID",true,page)
        val rows=mutableListOf<MusicCollection>()
        var more=false
        for(path in listOf("created","collected")) {
            val d=api("/x/v3/fav/folder/$path/list?up_mid=${s.mid}&pn=$page&ps=20&platform=web",s)
            val folders=d.optJSONArray("list").rows().mapNotNull {
                val id=it.optLong("id")
                if(id<=0) null else MusicCollection(if(it.optInt("type")==21) "season-$id" else id.toString(),
                    it.optString("title","收藏夹"),Platform.BILIBILI,CollectionKind.PLAYLIST,secure(it.optString("cover")),
                    if(path=="created") "我创建的收藏夹" else "我收藏的歌单")
            }
            rows.addAll(folders)
            more=more || (folders.isNotEmpty() && d.optBoolean("has_more",d.optInt("count")>page*20))
        }
        if(page==1) {
            rows.add(0,MusicCollection("history","观看历史",Platform.BILIBILI,CollectionKind.PLAYLIST))
            rows.add(1,MusicCollection("later","稍后再看",Platform.BILIBILI,CollectionKind.PLAYLIST))
        }
        checkSession(s)
        ResultPage(rows.distinctBy { it.id },page=page,hasMore=more)
    }
    fun searchPlaylists(q:String,page:Int):ResultPage<MusicCollection> = safePage(page) {
        val id=q.trim().toLongOrNull()?.takeIf { it>0 } ?: Regex("[?&]fid=([0-9]+)").find(q)?.groupValues?.get(1)?.toLongOrNull()
        if(id!=null && page==1) {
            val d=api("/x/v3/fav/resource/list?media_id=$id&pn=1&ps=20&platform=web")
            val info=d.optJSONObject("info")?:JSONObject()
            ResultPage(listOf(MusicCollection(id.toString(),info.optString("title","收藏夹 $id"),Platform.BILIBILI,
                CollectionKind.PLAYLIST,secure(info.optString("cover")))),page=page)
        } else {
            val rows=playlists(page)
            rows.copy(items=rows.items.filter { it.name.contains(q,true) },note=if(rows.failed) rows.note else "支持已登录收藏夹名称及公开收藏夹 ID 检索")
        }
    }
    fun tracks(collection:MusicCollection,page:Int):ResultPage<MusicTrack> = safePage(page) {
        val s=snapshot()
        if(collection.id.startsWith("roam-") || collection.id in setOf("chart","new")) {
            val f=home(page,s)
            val rows=when(collection.id) {
                "chart" -> if(page==1) f.chart else emptyList()
                "new" -> f.fresh
                "roam-chart" -> diverse(f.chart+f.picks+f.fresh,emptySet())
                "roam-explore" -> diverse(f.fresh+f.picks+f.chart,emptySet())
                else -> diverse(f.picks+f.fresh+f.chart,emptySet())
            }
            ResultPage(rows,page=page,hasMore=collection.id!="chart" && rows.isNotEmpty() && page<100)
        } else {
            val id=collection.id.removePrefix("season-").toLongOrNull()?.takeIf { it>0 }
            val path=when {
                collection.id=="history" -> "/x/web-interface/history/cursor?ps=30&type=archive"
                collection.id=="later" -> "/x/v2/history/toview"
                collection.id.startsWith("season-") && id!=null -> "/x/space/fav/season/list?season_id=$id&pn=$page&ps=20"
                id!=null -> "/x/v3/fav/resource/list?media_id=$id&pn=$page&ps=20&platform=web"
                else -> throw IOException("收藏夹 ID 无效")
            }
            val singlePage=collection.id in setOf("history","later")
            if(singlePage&&page>1) return@safePage ResultPage(emptyList(),page=page)
            val d=api(path,s)
            val entries=d.optJSONArray("medias")?:d.optJSONArray("archives")?:d.optJSONArray("list")
            val rows=entries.rows().mapNotNull(::track).distinctBy { it.id }
            checkSession(s)
            val total=(d.optJSONObject("info")?:d.optJSONObject("meta"))?.let { it.optInt("media_count",it.optInt("total",rows.size)) }?:rows.size
            ResultPage(rows,page=page,hasMore=!singlePage&&d.optBoolean("has_more",page*20<total)&&rows.isNotEmpty(),total=total)
        }
    }
    private inline fun <T> safePage(page:Int, block:()->ResultPage<T>):ResultPage<T> = try { block() }
        catch(e:kotlinx.coroutines.CancellationException) { throw e }
        catch(e:Exception) { ResultPage(emptyList(),"哔哩哔哩暂不可用：${e.message?.take(100) ?: "请求失败"}",false,page,failed=true) }

    data class Subtitle(val code:String,val label:String,val url:String)
    private fun subtitleTracks(song:MusicTrack,s:Session):List<Subtitle> {
        val bv=videoId(song);val c=cid(song,s)
        val params=mapOf("bvid" to bv,"cid" to c)
        var successful=false
        for(useSigned in listOf(true,false)) {
            val d=try { if(useSigned) signed("/x/player/wbi/v2",params,s) else api("/x/player/v2?bvid=$bv&cid=$c",s) }
                catch(e:kotlinx.coroutines.CancellationException) { throw e }
                catch (_:Exception) { continue }
            successful=true
            val rows=d.optJSONObject("subtitle")?.optJSONArray("subtitles").rows().mapNotNull {
                val lan=it.optString("lan").trim().lowercase(Locale.ROOT)
                val url=secure(it.optString("subtitle_url"))
                val host=runCatching { java.net.URI(url).host.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
                if(lan.isBlank()||!SafeNet.validHttps(url)||!(mediaHost(host)||host=="hdslb.com"||host.endsWith(".hdslb.com"))) null
                else {
                    val ai=lan.startsWith("ai-")||it.optInt("ai_type")==1
                    val code=if(ai&&!lan.startsWith("ai-")) "ai-$lan" else lan
                    Subtitle(code,it.optString("lan_doc").ifBlank { code },url)
                }
            }.distinctBy { it.code }
            checkSession(s)
            if(rows.isNotEmpty()) return rows
        }
        if(!successful) throw IOException("字幕接口暂不可用")
        return emptyList()
    }
    fun subtitleChoice(context:Context,song:MusicTrack):String = prefs(context).getString("language:${song.id}","").orEmpty()
    fun chooseSubtitle(context:Context,song:MusicTrack,code:String) { prefs(context).edit().putString("language:${song.id}",code).apply() }
    suspend fun languages(song:MusicTrack):List<Subtitle> = runInterruptible(Dispatchers.IO) { subtitleTracks(song,snapshot()) }
    fun lyrics(context:Context,song:MusicTrack):List<LyricLine> {
        val s=snapshot();val code=subtitleChoice(context,song)
        val tracks=subtitleTracks(song,s)
        val item=if(code.isNotBlank()) tracks.firstOrNull { it.code==code } else tracks.maxByOrNull {
            (if(it.code.removePrefix("ai-").substringBefore('-')=="zh") 2 else 0)+(if(it.code.startsWith("ai-")) 0 else 1)
        }
        if(item==null) return emptyList()
        // No Cookie sent to the subtitle CDN.
        val rows=root(item.url).optJSONArray("body").rows().mapNotNull {
            val from=it.optDouble("from",Double.NaN);val text=it.optString("content").lineSequence().map(String::trim).filter(String::isNotBlank).joinToString(" ")
            if(!from.isFinite()||from<0||from>86400||text.isBlank()) null
            else LyricLine((from*1000).toLong(),text.take(4096))
        }.sortedBy { it.startMs }
        checkSession(s);return rows
    }
    data class Qr(val url:String,val key:String)
    suspend fun qr():Qr = runInterruptible(Dispatchers.IO) {
        val d=data(root("https://passport.bilibili.com/x/passport-login/web/qrcode/generate"))
        Qr(d.optString("url").also { require(SafeNet.validHttps(it)) },d.optString("qrcode_key").also { require(it.isNotBlank()) })
    }
    suspend fun poll(qr:Qr):String = runInterruptible(Dispatchers.IO) {
        val before=snapshot()
        val d=request("https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key="+enc(qr.key)).use { r ->
            val body=data(JSONObject(r.body?.string()?:throw IOException("登录响应为空")))
            val code=body.optInt("code",-1)
            if(code!=0) return@runInterruptible when(code) {86101->"等待扫码";86090->"已扫码，等待确认";86038->"二维码已过期";else->"登录未完成 ($code)"}
            val cookie=r.headers.values("Set-Cookie").map { it.substringBefore(';') }
                .filter { it.substringBefore('=') in setOf("SESSDATA","bili_jct","DedeUserID","DedeUserID__ckMd5","sid") }.joinToString("; ")
            if(cookie.isBlank()) throw IOException("未收到授权会话")
            cookie
        }
        installVerified(d, before)
        "登录成功"
    }
    suspend fun authorizeWeb(cookie: String) = runInterruptible(Dispatchers.IO) {
        val safe = cookie.split(';').map(String::trim).filter {
            it.substringBefore('=') in setOf("SESSDATA","bili_jct","DedeUserID","DedeUserID__ckMd5","sid")
        }.joinToString("; ")
        require(safe.length in 1..40000 && !safe.contains('\n') && !safe.contains('\r') &&
            safe.split(';').any { it.trim().startsWith("SESSDATA=") && it.substringAfter('=').isNotBlank() })
        installVerified(safe, snapshot())
    }
    suspend fun checkAccount(): String = runInterruptible(Dispatchers.IO) {
        val s = snapshot()
        if (s.mid <= 0) return@runInterruptible "未登录"
        val response = root(BASE + "/x/web-interface/nav", s.cookie)
        checkSession(s)
        val profile = response.optJSONObject("data")
        when {
            response.optInt("code") == -101 || (response.optInt("code") == 0 && profile?.optBoolean("isLogin") == false) -> "登录已过期，请重新授权"
            response.optInt("code") == 0 && profile?.optLong("mid") == s.mid -> "账号有效"
            else -> "验证暂不可用"
        }
    }
    suspend fun savedProfiles() = runInterruptible(Dispatchers.IO) { storage?.profiles().orEmpty() }
    suspend fun switchAccount(id: String) = runInterruptible(Dispatchers.IO) {
        val before = snapshot()
        val cookie = storage?.account(id)?.optString("cookie").orEmpty()
        require(cookie.isNotBlank())
        installVerified(cookie, before, expectedId = id)
    }
    private fun installVerified(d: String, before: Session, expectedId: String? = null) {
        val profile=data(root(BASE+"/x/web-interface/nav",d))
        val mid=profile.optLong("mid")
        require(profile.optBoolean("isLogin") && mid>0 && (expectedId == null || expectedId == mid.toString())) {"账号验证失败"}
        synchronized(this) {
            checkSession(before)
            val verified = NeteaseAccountProfile(mid.toString(), profile.optString("uname"),
                secure(profile.optString("face")).takeIf(SafeNet::validHttps).orEmpty(), -1)
            requireNotNull(storage) { "账号存储尚未初始化" }.save(d, verified)
            session=d;owner=mid;accountProfile=verified;revision++; sessionGeneration = revision;wbiKey="";wbiTime=0
        }
    }
}
