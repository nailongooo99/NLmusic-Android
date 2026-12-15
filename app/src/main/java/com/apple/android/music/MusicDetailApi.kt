package com.apple.android.music

import android.content.Context
import android.text.Html
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.InflaterInputStream

data class SongComment(val id: String, val author: String, val text: String, val likes: Long,
                       val time: String = "", val images: List<String> = emptyList())
data class CommentPage(val items: List<SongComment>, val nextCursor: String? = null,
                       val hasMore: Boolean = false, val total: Int = 0)

/** Protocol ports from the uploaded LX src/utils/musicSdk/{tx,wy,kg,kw,mg}/lyric.js and comment.js.
 * Keep metadata on HTTPS, as in the existing MusicCatalogAdapters. Legacy HTTP-only endpoints
 * may fail: show a real error instead of fabricating comments or timestamps.
 */
internal object MusicDetailApi {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun JSONObject.obj(k: String) = optJSONObject(k) ?: JSONObject()
    private fun JSONObject.arr(k: String) = optJSONArray(k) ?: JSONArray()
    private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.text(vararg keys: String): String =
        keys.asSequence().map { optString(it) }
            .firstOrNull { it.isNotBlank() && it != "null" }.orEmpty()
    private fun extra(track: MusicTrack) = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
    private fun json(vararg pairs: Pair<String, Any?>) = JSONObject().apply {
        pairs.forEach { (key, value) -> put(key, value ?: JSONObject.NULL) }
    }
    private fun bytes(url: String, method: String = "GET", body: String? = null,
                      headers: Map<String, String> = emptyMap()) =
        MusicCatalogAdapters.requestBytes(url, method, body, headers)
    private fun request(url: String, method: String = "GET", body: String? = null,
                        headers: Map<String, String> = emptyMap()) =
        JSONObject(bytes(url, method, body, headers).toString(Charsets.UTF_8))
    private fun form(url: String, data: String, headers: Map<String, String> = emptyMap()) =
        request(url, "POST", data, headers + ("Content-Type" to "application/x-www-form-urlencoded; charset=utf-8"))
    private fun fields(vararg pairs: Pair<String, Any>) =
        pairs.joinToString("&") { (key, value) -> "${enc(key)}=${enc(value.toString())}" }
    private fun post(url: String, data: JSONObject, headers: Map<String, String> = emptyMap()) =
        request(url, "POST", data.toString(), headers)
    private val txHeaders = mapOf("Referer" to "https://y.qq.com/", "Origin" to "https://y.qq.com")
    private val wyHeaders = mapOf("Referer" to "https://music.163.com/", "Origin" to "https://music.163.com")
    private val kgHeaders = mapOf("KG-RC" to "1", "KG-THash" to "expand_search_manager.cpp:852736169:451",
        "User-Agent" to "KuGou2012-9020-ExpandSearchManager")
    private val mgHeaders = mapOf("Referer" to "https://app.c.nf.migu.cn/", "channel" to "0146921",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 5.1.1; Nexus 6 Build/LYZ28E)")
    private val kwHeaders = mapOf("User-Agent" to "Dalvik/2.1.0 (Linux; U; Android 9;)")

    fun inflateText(data: ByteArray): String =
        LyricByteDecoder.decode(inflateBytes(data))
    private fun inflateBytes(data: ByteArray): ByteArray =
        InflaterInputStream(ByteArrayInputStream(data)).use {
            val decoded = it.readNBytes(2 * 1024 * 1024 + 1)
            require(decoded.size <= 2 * 1024 * 1024) { "歌词解压大小超过限制" }
            decoded
        }
    private val neteaseEmojis = mapOf(
        "大笑" to "😃", "可爱" to "😊", "憨笑" to "☺️", "色" to "😍", "亲亲" to "😙", "惊恐" to "😱",
        "流泪" to "😭", "亲" to "😚", "呆" to "😳", "哀伤" to "😔", "呲牙" to "😁", "吐舌" to "😝",
        "撇嘴" to "😒", "怒" to "😡", "奸笑" to "😏", "汗" to "😓", "痛苦" to "😖", "惶恐" to "😰",
        "生病" to "😨", "口罩" to "😷", "大哭" to "😂", "晕" to "😵", "发怒" to "👿", "开心" to "😄",
        "鬼脸" to "😜", "皱眉" to "😞", "流感" to "😢", "爱心" to "❤️", "心碎" to "💔", "钟情" to "💘",
        "星星" to "⭐️", "生气" to "💢", "便便" to "💩", "强" to "👍", "弱" to "👎", "拜" to "🙏",
        "嘴唇" to "👄", "狗" to "🐶", "猫" to "🐱", "猪" to "🐷", "兔子" to "🐰", "幽灵" to "👻",
        "圣诞" to "🎅", "外星" to "👽", "钻石" to "💎", "礼物" to "🎁", "蛋糕" to "🎂"
    )
    private val qqEmojis = mapOf(
        "e400825" to "😃", "e400832" to "😊", "e400846" to "😘", "e400847" to "😙", "e400835" to "😍",
        "e400873" to "😳", "e400867" to "😭", "e400837" to "😏", "e400855" to "😡", "e400824" to "😂",
        "e400877" to "😷", "e400132" to "🍉", "e401067" to "☕️", "e400116" to "🌹", "e401236" to "❤️",
        "e400622" to "💔", "e400643" to "💩", "e400420" to "👏", "e400408" to "👍", "e400414" to "👎",
        "e400396" to "👋", "e400562" to "👻", "e400932" to "🙏", "e400198" to "🎉", "e400768" to "🔥"
    )
    private fun cleanText(value: String): String {
        val decoded = Html.fromHtml(value.replace("\\n", "\n"), Html.FROM_HTML_MODE_LEGACY).toString()
        val qq = Regex("\\[em\\](e\\d+)\\[/em\\]").replace(decoded) { qqEmojis[it.groupValues[1]] ?: "" }
        return Regex("\\[([^\\[\\]]+)]").replace(qq) { match ->
            neteaseEmojis[match.groupValues[1]] ?: match.value
        }.replace("\\n", "\n")
    }
    // Html.fromHtml is appropriate for comments, but it *removes* <0,320> LRCX/KRC
    // word-timing tokens. Keep lyric timing intact while decoding escaped XML text.
    private fun cleanLyricText(raw: String): String {
        val entities = mapOf("&amp;" to "&", "&lt;" to "<", "&gt;" to ">",
            "&quot;" to "\"", "&apos;" to "'", "&#39;" to "'")
        val numeric = Regex("""&#(x[0-9a-fA-F]+|[0-9]+);""")
        val decoded = numeric.replace(raw) { result ->
            val value = result.groupValues[1]
            val codePoint = runCatching {
                if (value.startsWith('x', ignoreCase = true)) value.drop(1).toInt(16)
                else value.toInt()
            }.getOrNull()
            if (codePoint != null && Character.isValidCodePoint(codePoint) &&
                codePoint !in 0xD800..0xDFFF) String(Character.toChars(codePoint))
            else result.value
        }
        return entities.entries.fold(decoded) { acc, (entity, value) -> acc.replace(entity, value) }
            .replace("\\n", "\n").replace("\\r", "\r")
    }

    // LX tx/lyric.js removeTag(): all three QRC streams can be XML wrapped, not
    // only the primary stream. Do not treat XML metadata as a timed lyric line.
    private fun unwrapQrc(raw: String): String = if (raw.contains("LyricContent=\"")) {
        raw.substringAfter("LyricContent=\"").substringBefore("\"/>").substringBefore("\">" )
    } else raw

    private fun parsed(raw: String, format: LyricFormat, translation: String = "",
                       romanization: String = ""): List<LyricLine> =
        LyricsParser.romanized(
            LyricsParser.translated(LyricsParser.parse(cleanLyricText(raw), format),
                cleanLyricText(translation)), cleanLyricText(romanization))

    private fun txCall(module: String, method: String, params: JSONObject): JSONObject {
        val root = post("https://u.y.qq.com/cgi-bin/musicu.fcg",
            json("comm" to json("ct" to 19, "cv" to 1859, "uin" to "0"),
                "req" to json("module" to module, "method" to method, "param" to params)), txHeaders)
        check(root.optInt("code", -1) == 0 && root.obj("req").optInt("code", -1) == 0) { "QQ 音乐接口返回错误" }
        return root.obj("req").obj("data")
    }
    private fun qqId(song: MusicTrack): String {
        val id = extra(song).text("songId")
        if (id.isNotBlank() && id.all(Char::isDigit)) return id
        if (song.id.all(Char::isDigit)) return song.id
        return txCall("music.pf_song_detail_svr", "get_song_detail_yqq",
            json("song_type" to 0, "song_mid" to song.id)).obj("track_info").text("id")
            .also { check(it.isNotBlank()) { "缺少 QQ 歌曲编号" } }
    }
    private fun mgInfo(song: MusicTrack): JSONObject {
        val info = extra(song)
        if (info.text("lrcUrl").isNotBlank() || info.text("mrcUrl").isNotBlank()) {
            if (info.text("copyrightId") != song.id) return info
        }
        val result = form("https://c.musicapp.migu.cn/MIGUM2.0/v1.0/content/resourceinfo.do?resourceType=2",
            fields("resourceId" to info.text("copyrightId").ifBlank { song.id }), mgHeaders)
        val body = result.optJSONObject("data") ?: result
        return body.arr("resource").optJSONObject(0) ?: info
    }

    suspend fun lyrics(context: Context, song: MusicTrack): List<LyricLine> = withContext(Dispatchers.IO) {
        if (song.playableUri.startsWith("content://")) return@withContext emptyList()
        when (song.platform) {
            Platform.NETEASE -> {
                val payload = json("id" to song.id, "cp" to false, "tv" to 0, "lv" to 0, "rv" to 0,
                    "kv" to 0, "yv" to 0, "ytv" to 0, "yrv" to 0)
                val root = form("https://interface3.music.163.com/eapi/song/lyric/v1",
                    MusicSignatures.neteaseEapi("/api/song/lyric/v1", payload), wyHeaders)
                check(root.optInt("code", -1) == 200) { "网易云歌词接口返回错误" }
                val yrc = root.obj("yrc").text("lyric")
                val lrc = root.obj("lrc").text("lyric")
                val translation = root.obj("tlyric").text("lyric")
                val roman = root.obj("romalrc").text("lyric")
                    .ifBlank { root.obj("yromalrc").text("lyric") }
                // A short YRC payload is not necessarily the whole song. Merge
                // the regular LRC timeline rather than falling back only if empty.
                val words = parsed(yrc, LyricFormat.YRC, translation, roman)
                LyricsParser.completeWithBase(words, parsed(lrc, LyricFormat.LRC, translation, roman))
            }
            Platform.QQ -> {
                val words = try {
                    val id = qqId(song)
                    val data = txCall("music.musichallSong.PlayLyricInfo", "GetPlayLyricInfo",
                        json("format" to "json", "crypt" to 1, "ct" to 19, "cv" to 1873, "interval" to 0,
                            "lrc_t" to 0, "qrc" to 1, "qrc_t" to 0, "roma" to 1, "roma_t" to 0,
                            "songID" to id.toLong(), "trans" to 1, "trans_t" to 0, "type" to -1))
                    val streams = QrcDecoder.decode(context,
                        listOf(data.text("lyric"), data.text("trans"), data.text("roma")))
                    parsed(unwrapQrc(streams.getOrElse(0) { "" }), LyricFormat.QRC,
                        unwrapQrc(streams.getOrElse(1) { "" }),
                        unwrapQrc(streams.getOrElse(2) { "" }))
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { emptyList() }
                // LX's older plain-LRC endpoint is used as a complete timeline
                // safety net; do not discard a valid QRC result if it is offline.
                val plain = try {
                    val response = request("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?" +
                        fields("songmid" to song.id, "g_tk" to 5381, "format" to "json", "platform" to "yqq",
                            "loginUin" to 0, "hostUin" to 0, "inCharset" to "utf8", "outCharset" to "utf-8"),
                        headers = txHeaders)
                    fun b64(key: String) = runCatching {
                        LyricByteDecoder.decode(Base64.getMimeDecoder().decode(response.text(key)))
                    }.getOrDefault("")
                    parsed(b64("lyric"), LyricFormat.LRC, b64("trans"), b64("roma"))
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { emptyList() }
                LyricsParser.completeWithBase(words, plain)
            }
            Platform.KUGOU -> {
                val hash = extra(song).text("hash").ifBlank { song.id }
                val found = request("https://lyrics.kugou.com/search?" +
                    fields("ver" to 1, "man" to "yes", "client" to "pc", "keyword" to song.title,
                        "hash" to hash, "timelength" to song.duration, "lrctxt" to 1), headers = kgHeaders)
                    .arr("candidates").optJSONObject(0) ?: return@withContext emptyList()
                val fmt = if (found.optInt("krctype") == 1 && found.optInt("contenttype") != 1) "krc" else "lrc"
                val downloaded = request("https://lyrics.kugou.com/download?" +
                    fields("ver" to 1, "client" to "pc", "id" to found.text("id"),
                        "accesskey" to found.text("accesskey"), "fmt" to fmt, "charset" to "utf8"), headers = kgHeaders)
                val content = Base64.getDecoder().decode(downloaded.text("content"))
                if (downloaded.text("fmt") == "krc") {
                    require(content.size > 4) { "KRC 格式错误" }
                    val key = intArrayOf(0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47, 0x51, 0x36, 0x31, 0x2d, 0xce, 0xd2, 0x6e, 0x69)
                    val raw = inflateText(ByteArray(content.size - 4) { i -> (content[i + 4].toInt() xor key[i % key.size]).toByte() })
                    val lines = parsed(raw, LyricFormat.KRC)
                    val translated = runCatching {
                        val lang = Regex("""\[language:([\w=+/]+)]""").find(raw)?.groupValues?.get(1).orEmpty()
                        val contents = JSONObject(Base64.getDecoder().decode(lang).toString(Charsets.UTF_8))
                            .arr("content").objects()
                        fun section(type: Int): JSONArray = contents.firstOrNull { it.optInt("type") == type }
                            ?.arr("lyricContent") ?: JSONArray()
                        val trans = section(1)
                        val roman = section(0)
                        fun stringFor(data: JSONArray, index: Int): String {
                            val arr = data.optJSONArray(index) ?: return ""
                            return (0 until arr.length()).joinToString("") { i ->
                                val value = arr.opt(i)
                                if (value is JSONArray) value.optString(0) else value?.toString().orEmpty()
                            }
                        }
                        lines.mapIndexed { i, line -> line.copy(
                            translation = stringFor(trans, i), romanization = stringFor(roman, i)) }
                    }.getOrDefault(lines)
                    // KRC can contain only a subset of the regular LRC timeline.
                    // The extra request is optional; KRC playback survives its failure.
                    val plain = try {
                        val base = request("https://lyrics.kugou.com/download?" +
                            fields("ver" to 1, "client" to "pc", "id" to found.text("id"),
                                "accesskey" to found.text("accesskey"), "fmt" to "lrc",
                                "charset" to "utf8"), headers = kgHeaders)
                        val baseText = LyricByteDecoder.decode(Base64.getMimeDecoder().decode(base.text("content")))
                        parsed(baseText, LyricFormat.LRC)
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { emptyList() }
                    LyricsParser.completeWithBase(translated, plain)
                } else parsed(LyricByteDecoder.decode(content), LyricFormat.LRC)
            }
            Platform.KUWO -> {
                // LX distinguishes encrypted LRCX and plain compressed LRC.
                fun fetch(enhanced: Boolean): String {
                    val raw = bytes("https://mlyric.kuwo.cn/mobi.s?" +
                        fields("f" to "web", "type" to "lyric", "lrcx" to if (enhanced) 1 else 0,
                            "rid" to song.id.removePrefix("MUSIC_"), "encode" to "utf8"), headers = kwHeaders)
                    val marker = byteArrayOf(13, 10, 13, 10)
                    val split = (0..raw.size - marker.size).firstOrNull { i -> marker.indices.all { raw[i + it] == marker[it] } }
                        ?: error("酷我歌词响应格式错误")
                    check(raw.copyOfRange(0, minOf(10, raw.size)).toString(Charsets.UTF_8).equals("tp=content", true))
                    val compressed = inflateBytes(raw.copyOfRange(split + 4, raw.size))
                    if (!enhanced) return LyricByteDecoder.decode(compressed)
                    val encrypted = Base64.getMimeDecoder().decode(compressed)
                    val key = "yeelion".toByteArray(Charsets.UTF_8)
                    return LyricByteDecoder.decode(ByteArray(encrypted.size) { i ->
                        (encrypted[i].toInt() xor key[i % key.size].toInt()).toByte()
                    })
                }
                val lrc = try { fetch(true) } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { "" }
                val timed = Regex("""<-?\d+,-?\d+(?:,-?\d+)?>""")
                val words = parsed(lrc, LyricFormat.LRCX)
                val base = parsed(timed.replace(lrc, ""), LyricFormat.LRC)
                LyricsParser.completeWithBase(words, base).ifEmpty {
                    parsed(fetch(false), LyricFormat.LRC)
                }
            }
            Platform.QISHUI -> parsed(QishuiProvider.lyrics(song), LyricFormat.LRC)
            Platform.BILIBILI -> BilibiliProvider.lyrics(context, song)
            Platform.MIGU -> {
                val info = mgInfo(song)
                fun text(key: String): String {
                    val raw = info.text(key)
                    if (raw.isBlank()) return ""
                    val url = if (raw.startsWith("http://")) raw.replaceFirst("http://", "https://") else raw
                    return LyricByteDecoder.decode(bytes(url, headers = mgHeaders))
                }
                val trans = runCatching { text("trcUrl") }.getOrDefault("")
                val mrc = runCatching { text("mrcUrl") }.getOrDefault("")
                val decoded = if (mrc.isBlank()) "" else runCatching { decodeMrc(mrc.trim()) }.getOrDefault("")
                val words = parsed(decoded, LyricFormat.MRC, trans)
                val plain = try { parsed(text("lrcUrl"), LyricFormat.LRC, trans) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { emptyList() }
                LyricsParser.completeWithBase(words, plain)
            }
        }
    }

    // LX mg/utils/mrc.js uses signed 64-bit TEA arithmetic and UTF-16LE.
    private fun decodeMrc(hex: String): String {
        if (hex.length < 32) return hex
        require(hex.length <= 524288 && hex.length % 16 == 0 && hex.matches(Regex("[0-9a-fA-F]+")))
        val data = LongArray(hex.length / 16) { java.lang.Long.parseUnsignedLong(hex.substring(it * 16, it * 16 + 16), 16) }
        val keys = longArrayOf(27303562373562475, 18014862372307051, 22799692160172081,
            34058940340699235, 30962724186095721, 27303523720101991, 27303523720101998,
            31244139033526382, 28992395054481524)
        val delta = 2654435769L
        var sum = (6L + 52L / data.size) * delta
        var y = data[0]
        fun mx(z: Long, p: Int, e: Int): Long =
            ((y xor sum) + (z xor keys[(p and 3) xor e])) xor
                (((z shr 5) xor (y shl 2)) + ((y shr 3) xor (z shl 4)))
        while (sum != 0L) {
            val e = ((sum shr 2) and 3L).toInt()
            for (p in data.lastIndex downTo 1) {
                y = data[p] - mx(data[p - 1], p, e)
                data[p] = y
            }
            y = data[0] - mx(data.last(), 0, e)
            data[0] = y
            sum -= delta
        }
        val result = ByteBuffer.allocate(data.size * 8).order(ByteOrder.LITTLE_ENDIAN)
        data.forEach { result.putLong(it) }
        return result.array().toString(Charsets.UTF_16LE).trimEnd('\u0000')
    }

    private fun comment(id: String, user: String, text: String, likes: Long, time: String,
                        images: List<String> = emptyList()): SongComment =
        SongComment(id, cleanText(user).ifBlank { "音乐用户" }, cleanText(text), likes.coerceAtLeast(0), time,
            images.map(MusicApi::artworkUrl).filter(SafeNet::validHttps).distinct().take(6))
    private fun JSONObject.commentImages(): List<String> {
        val keys = listOf("images", "imageList", "picList", "PicList", "pictureList", "image", "pic", "Pic", "mpic", "img")
        val found = mutableListOf<String>()
        fun collect(value: Any?) {
            when (value) {
                is JSONArray -> for (i in 0 until value.length()) collect(value.opt(i))
                is JSONObject -> {
                    val direct = value.text("url", "imageUrl", "picUrl", "src", "pic", "img")
                    if (direct.isNotBlank()) found += direct
                    value.keys().forEach { key -> if (key !in setOf("url", "imageUrl", "picUrl", "src", "pic", "img")) collect(value.opt(key)) }
                }
                is String -> {
                    val decoded = runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
                        .replace("\\/", "/").trim()
                    when {
                        decoded.startsWith("https://", true) || decoded.startsWith("http://", true) || decoded.startsWith("//") -> found += decoded
                        decoded.startsWith("{") -> runCatching { collect(JSONObject(decoded)) }
                        decoded.startsWith("[") -> runCatching { collect(JSONArray(decoded)) }
                    }
                }
            }
        }
        keys.forEach { collect(opt(it)) }
        return found.map { it.replace("\\/", "/").trim() }.distinct().take(6)
    }
    private fun date(value: String): String {
        val n = value.toLongOrNull() ?: return value.take(32)
        if (n <= 0) return ""
        val ms = if (n < 100000000000L) n * 1000 else n
        return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(java.util.Date(ms))
    }

    suspend fun comments(song: MusicTrack, hot: Boolean, page: Int, cursor: String?): CommentPage =
        withContext(Dispatchers.IO) {
            if (song.playableUri.startsWith("content://")) return@withContext CommentPage(emptyList())
            val limit = 20
            var next: String? = null
            var total = 0
            val rows: List<SongComment> = when (song.platform) {
                Platform.NETEASE -> {
                    val id = "R_SO_4_${song.id}"
                    if (hot) {
                        val r = form("https://music.163.com/weapi/v1/resource/hotcomments/${enc(id)}",
                            MusicSignatures.neteaseWeapi(json("rid" to id, "limit" to limit, "offset" to (page - 1) * limit,
                                "beforeTime" to System.currentTimeMillis().toString())), wyHeaders)
                        check(r.optInt("code") == 200)
                        total = r.optInt("total")
                        r.arr("hotComments").objects().map { c -> comment(c.text("commentId"), c.obj("user").text("nickname"),
                            c.text("content"), c.optLong("likedCount"), date(c.text("time")), c.commentImages()) }
                    } else {
                        val r = form("https://music.163.com/weapi/comment/resource/comments/get",
                            MusicSignatures.neteaseWeapi(json("cursor" to (cursor ?: System.currentTimeMillis().toString()),
                                "offset" to 0, "orderType" to 1, "pageNo" to page, "pageSize" to limit,
                                "rid" to id, "threadId" to id)), wyHeaders)
                        check(r.optInt("code") == 200)
                        val d = r.obj("data")
                        next = d.text("cursor").takeIf(String::isNotBlank)
                        total = d.optInt("totalCount")
                        d.arr("comments").objects().map { c -> comment(c.text("commentId"), c.obj("user").text("nickname"),
                            c.text("content"), c.optLong("likedCount"), date(c.text("time")), c.commentImages()) }
                    }
                }
                Platform.QQ -> {
                    val id = qqId(song)
                    if (hot) {
                        val d = txCall("music.globalComment.CommentRead", "GetHotCommentList",
                            json("BizType" to 1, "BizId" to id, "LastCommentSeqNo" to "", "PageSize" to limit,
                                "PageNum" to page - 1, "HotType" to 1, "WithAirborne" to 0, "PicEnable" to 1)).obj("CommentList")
                        total = d.optInt("Total")
                        d.arr("Comments").objects().map { c -> comment(c.text("CmId"), c.text("Nick"), c.text("Content"),
                            c.optLong("PraiseNum"), date(c.text("PubTime")), c.commentImages()) }
                    } else {
                        val r = form("https://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg",
                            fields("uin" to 0, "format" to "json", "cid" to 205360772, "reqtype" to 2, "biztype" to 1,
                                "topid" to id, "cmd" to 8, "needmusiccrit" to 1, "pagenum" to page - 1, "pagesize" to limit), txHeaders)
                        check(r.optInt("code", -1) == 0)
                        val d = r.obj("comment")
                        total = d.optInt("commenttotal")
                        d.arr("commentlist").objects().map { c -> comment(c.text("commentid"), c.text("rootcommentnick").drop(1),
                            c.text("rootcommentcontent"), c.optLong("praisenum"), date(c.text("time")), c.commentImages()) }
                    }
                }
                Platform.KUGOU -> {
                    val hash = extra(song).text("hash").ifBlank { song.id }
                    val params = "dfid=0&mid=16249512204336365674023395779019&clienttime=${System.currentTimeMillis()}&uuid=0&extdata=${enc(hash)}&appid=1005&code=fc4be23b4e972707f36b8a828a93ba8a&schash=${enc(hash)}&clientver=11409&p=$page&clienttoken=&pagesize=$limit&ver=10&kugouid=0"
                    val r = request("https://m.comment.service.kugou.com/r/v1/rank/${if (hot) "topliked" else "newest"}?$params&signature=${MusicSignatures.kugouSignature(params)}")
                    check(r.optInt("err_code", -1) == 0)
                    total = r.optInt("count")
                    r.arr("list").objects().map { c -> comment(c.text("id"), c.text("user_name"), c.text("content"),
                        c.obj("like").optLong("likenum"), date(c.text("addtime")), c.commentImages()) }
                }
                Platform.KUWO -> {
                    val r = request("https://ncomment.kuwo.cn/com.s?" + fields("f" to "web",
                        "type" to if (hot) "get_rec_comment" else "get_comment", "aapiver" to 1,
                        "prod" to "kwplayer_ar_10.5.2.0", "digest" to 15, "sid" to song.id,
                        "start" to (page - 1) * limit, "msgflag" to 1, "count" to limit, "newver" to 3, "uid" to 0), headers = kwHeaders)
                    check(r.optInt("code", -1) == 200)
                    total = r.optInt(if (hot) "hot_comments_counts" else "comments_counts")
                    r.arr(if (hot) "hot_comments" else "comments").objects().map { c ->
                        comment(c.text("id"), c.text("u_name"), c.text("msg"), c.optLong("like_num"), date(c.text("time")), c.commentImages()) }
                }
                Platform.QISHUI, Platform.BILIBILI -> emptyList()
                Platform.MIGU -> {
                    val info = extra(song)
                    val id = if (info.text("copyrightId") == song.id) mgInfo(song).text("songId").ifBlank { song.id } else song.id
                    val url = "https://app.c.nf.migu.cn/MIGUM3.0/user/comment/stack/v1.0?" +
                        fields("pageSize" to limit, "queryType" to if (hot) 2 else 1,
                            "resourceId" to id, "resourceType" to 2,
                            (if (hot) "hotCommentStart" else "commentId") to (if (hot) ((page - 1) * limit).toString() else cursor.orEmpty()))
                    val r = request(url, headers = mgHeaders)
                    check(r.text("code") == "000000")
                    val d = r.obj("data")
                    total = d.optInt(if (hot) "cfgHotCount" else "commentNums")
                    d.arr(if (hot) "hotComments" else "comments").objects().map { c -> comment(c.text("commentId"),
                        c.obj("user").text("nickName"), c.text("commentInfo"), c.obj("opNumItem").optLong("thumbNum"),
                        date(c.text("commentTime")), c.commentImages()) }.also { if (!hot) next = it.lastOrNull()?.id }
                }
            }
            val filtered = rows.filter { it.text.isNotBlank() }.distinctBy { it.id }
            val cursorRequired = !hot && song.platform in listOf(Platform.NETEASE, Platform.MIGU)
            val hasMore = rows.size >= limit && (total <= 0 || page.toLong() * limit < total) &&
                (!cursorRequired || (!next.isNullOrBlank() && next != cursor))
            CommentPage(filtered, next, hasMore, total)
        }
}
