package com.apple.android.music

import java.net.URI
import java.net.URL
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.net.URLDecoder
import java.io.IOException
import org.json.JSONObject

/** Link shapes are taken from LX Music mobile's five songList.js providers.
 * Only recognized public playlist paths and bounded provider share redirects are accepted.
 * Numeric IDs require the user to select the matching source (same as LX's source selector).
 */
object PlaylistLinks {
    // Match provider-owned domain families, not individual share hosts. The dot
    // boundary matters: i2.y.qq.com is accepted, not fake-y.qq.com or y.qq.com.evil.
    // LX's Migu songList.js also uses h5.nf.migu.cn and c.migu.cn, so use migu.cn
    // rather than just music.migu.cn. Keep NetEase scoped to its music domain.
    private val platformDomains = mapOf(
        "y.qq.com" to Platform.QQ,
        "music.163.com" to Platform.NETEASE,
        "kugou.com" to Platform.KUGOU,
        "kuwo.cn" to Platform.KUWO,
        "migu.cn" to Platform.MIGU,
        "music.douyin.com" to Platform.QISHUI,
        "qishui.com" to Platform.QISHUI,
        "bilibili.com" to Platform.BILIBILI,
    )
    // Existing generic shorteners may redirect to a provider, but their own IDs
    // must never be interpreted as playlist IDs.
    private val redirectOnlyHosts = setOf("url.cn", "163cn.tv", "b23.tv")

    private fun platformForHost(host: String): Platform? =
        platformDomains.entries.firstOrNull { (domain, _) ->
            host == domain || host.endsWith(".$domain")
        }?.value
    private val sharedUrlPattern = Regex("""https?://[^\s<>"“”‘’'()\[\]（）【】]+""", RegexOption.IGNORE_CASE)

    private fun sharedUrls(input: String): List<String> {
        // Clipboard captions/Markdown and HTML can escape the separator. Normalize only
        // those separators, not the host/path or percent-encoded URL components.
        val text = input.trim().replace("\\&", "&").replace("&amp;", "&", ignoreCase = true)
        return sharedUrlPattern.findAll(text)
            .map { it.value.trimEnd('。', '，', '、', ',', ';', '；', '*') }
            .map { upgradeShortShare(it) }
            .distinct().toList()
    }

    internal fun trustedUri(raw: String): URI? {
        if (raw.length !in 1..1200) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()?.removeSuffix(".") ?: return null
        return uri.takeIf {
            it.scheme.equals("https", true) &&
                (platformForHost(host) != null || host in redirectOnlyHosts) &&
                it.userInfo == null && it.port in setOf(-1, 443)
        }
    }

    // The LX Migu share example starts with http://c.migu.cn. Upgrade only
    // recognized short-link hosts; never open a cleartext connection or downgrade TLS.
    private fun upgradeShortShare(raw: String): String {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return raw
        val host = uri.host?.lowercase()?.removeSuffix(".") ?: return raw
        return if (uri.scheme.equals("http", true) && uri.userInfo == null && uri.port == -1 &&
            (host in redirectOnlyHosts || host == "c.migu.cn")) "https://" + raw.substringAfter("://") else raw
    }

    private const val MAX_SHARE_TEXT = 8192
    private val numeric = Regex("[0-9]{1,20}")
    private val token = Regex("[A-Za-z0-9_-]{1,70}")
    private val gcid = Regex("gcid_[A-Za-z0-9_]{1,65}")
    private val mixed = Regex("kg-mix-([A-Za-z0-9_-]{1,70})\\.([A-Za-z0-9_-]{1,70})")
    internal fun isMixedId(id: String) = mixed.matches(id)
    internal fun mixedParts(id: String): Pair<String, String>? = mixed.matchEntire(id)?.let {
        it.groupValues[1] to it.groupValues[2]
    }
    private fun positiveId(value: String?) = value?.takeIf { numeric.matches(it) && it.any { c -> c != '0' } }
    private fun decode(value: String): String? = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()
    private fun queryValues(query: String?): Map<String, String> = buildMap {
        query.orEmpty().split('&').forEach { pair ->
            val key = decode(pair.substringBefore('='))?.lowercase() ?: return@forEach
            val value = decode(pair.substringAfter('=', "")) ?: return@forEach
            // Never reinterpret a nested URL as query parameters or choose a later duplicate.
            if (key !in this) put(key, value)
        }
    }

    // LX getListId / handleParseId: bounded official-host redirects. Kugou's
    // getUserListDetail also accepts the global_collection_id embedded in a share HTML page.
    suspend fun resolve(input: String, fallback: Platform): MusicCollection? = runInterruptible(Dispatchers.IO) {
        parse(input, fallback)?.let { return@runInterruptible it }
        if (input.length !in 1..MAX_SHARE_TEXT) return@runInterruptible null
        val lx = lxInput(input) ?: lxQueueInput(input.trim())
        if ((containsLxLink(input) || lxQueuePrefix.containsMatchIn(input.trim())) && lx == null)
            return@runInterruptible null
        val candidates = if (lx != null) sharedUrls(lx.second).filter {
            trustedUri(it) != null && (platformForHost(trustedUri(it)?.host.orEmpty().lowercase()) == lx.first ||
                trustedUri(it)?.host.orEmpty().lowercase() in redirectOnlyHosts)
        } else sharedUrls(input)
        for (candidate in candidates.filter { trustedUri(it) != null }.take(3)) {
            resolveShare(candidate, lx?.first ?: fallback, lx?.first)?.let {
                if (lx == null || it.platform == lx.first) return@runInterruptible it
            }
        }
        null
    }

    private fun resolveShare(candidate: String, fallback: Platform, expected: Platform? = null): MusicCollection? {
        var target = candidate
        val visited = mutableSetOf<String>()
        repeat(5) { hop ->
            val uri = trustedUri(target) ?: return null
            val host = uri.host.lowercase().removeSuffix(".")
            if (expected != null && host !in redirectOnlyHosts && platformForHost(host) != expected) return null
            if (!visited.add(target)) return null
            parseCandidate(target, fallback)?.let { return it }
            val connection = try {
                InteractionNetworkGate.awaitIdleOnWorker()
                SafeNet.requirePublicHost(target)
                (URL(target).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 11_0 like Mac OS X) AppleWebKit/604.1.38 Mobile/15A372 Safari/604.1")
                }
            } catch (_: IOException) { return null }
            try {
                val code = connection.responseCode
                if (code in setOf(301, 302, 303, 307, 308)) {
                    if (hop == 4) return null
                    val location = connection.getHeaderField("Location") ?: return null
                    target = URL(URL(target), location).toString()
                    // Only a validated destination can be parsed or opened.
                    if (trustedUri(target) == null) return null
                } else {
                    if (code == 200 && platformForHost(host) == Platform.KUGOU &&
                        uri.path.orEmpty().let { it.startsWith("/songlist/") || it.startsWith("/share/") || it.endsWith("/zlist.html") }) {
                        val bytes = connection.inputStream.use { InteractionNetworkGate.readLimited(it, 512 * 1024) }
                        if (bytes.size <= 512 * 1024) {
                            val global = Regex(""""global_collection_id"\s*:\s*"([A-Za-z0-9_-]{1,70})"""")
                                .find(bytes.toString(Charsets.UTF_8))?.groupValues?.get(1)
                            if (global != null) return collection("kg-global-$global", Platform.KUGOU)
                        }
                    }
                    return null
                }
            } catch (_: IOException) { return null }
            finally { connection.disconnect() }
        }
        return null
    }

    private val lxSources = mapOf("wy" to Platform.NETEASE, "tx" to Platform.QQ,
        "kg" to Platform.KUGOU, "kw" to Platform.KUWO, "mg" to Platform.MIGU)
    private val lxPattern = Regex("""lxmusic://[^\s<>"“”‘’'()\[\]（）【】]+""", RegexOption.IGNORE_CASE)
    private fun containsLxLink(input: String) = input.contains("lxmusic://", ignoreCase = true)
    private val lxQueuePrefix = Regex("^(wy|tx|kg|kw|mg)__")
    private fun lxQueueInput(input: String): Pair<Platform, String>? {
        val prefix = lxQueuePrefix.find(input) ?: return null
        val value = input.substring(prefix.value.length)
        if (value.length !in 1..500 || value.any { it.isWhitespace() || it.isISOControl() } ||
            containsLxLink(value) || lxQueuePrefix.containsMatchIn(value)) return null
        return lxSources.getValue(prefix.groupValues[1]) to value
    }

    // LX Mobile supports songlist/play/{source}/{encoded id or URL}/{index}
    // and songlist/play?data={percent-encoded JSON}. Import only; never trigger playback.
    private fun lxInput(input: String): Pair<Platform, String>? {
        if (input.length !in 1..MAX_SHARE_TEXT) return null
        val raw = lxPattern.find(input)?.value?.trimEnd('。', '，', '、', ',', ';', '；', '*')
            ?: return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (!uri.scheme.equals("lxmusic", true) || uri.host != "songlist" ||
            uri.userInfo != null || uri.port != -1 || uri.rawFragment != null) return null
        val parts = uri.rawPath.orEmpty().split('/').drop(1)
        if (parts.firstOrNull() != "play") return null
        fun component(value: String) = decode(value.replace("+", "%2B"))
        val data = queryValues(uri.rawQuery)["data"]
        val source: String
        val value: String
        if (data != null) {
            val obj = runCatching { JSONObject(data) }.getOrNull() ?: return null
            source = obj.opt("source") as? String ?: return null
            val id = obj.opt("id")
            value = when (id) {
                is String -> id.takeIf { it.length in 1..64 }
                is Number -> id.toString().takeIf { it.length in 1..64 && numeric.matches(it) }
                else -> obj.opt("url") as? String
            } ?: return null
        } else {
            if (parts.size !in 3..4) return null
            source = component(parts[1]) ?: return null
            value = component(parts[2]) ?: return null
        }
        val platform = lxSources[source] ?: return null
        if (value.length !in 1..500 || value.any { it.isISOControl() } || containsLxLink(value)) return null
        return platform to value
    }

    fun parse(input: String, fallback: Platform): MusicCollection? {
        val pasted = input.trim()
        if (pasted.length !in 1..MAX_SHARE_TEXT) return null
        if (containsLxLink(pasted)) {
            val (platform, value) = lxInput(pasted) ?: return null
            return parse(value, platform)?.takeIf { it.platform == platform }
        }
        // LX's online queue ID uses source__id, not a new music platform.
        if (lxQueuePrefix.containsMatchIn(pasted)) {
            val (platform, value) = lxQueueInput(pasted) ?: return null
            return parse(value, platform)?.takeIf { it.platform == platform }
        }
        if (numeric.matches(pasted) || (fallback == Platform.KUGOU &&
                (gcid.matches(pasted) || pasted.matches(Regex("id_[0-9]{1,20}")))) ||
            (fallback == Platform.KUWO && pasted.matches(Regex("digest-[58]__[0-9]{1,20}"))))
            return parseCandidate(pasted, fallback)
        return sharedUrls(pasted).firstNotNullOfOrNull { parseCandidate(it, fallback) }
    }

    private fun collection(id: String, platform: Platform): MusicCollection? {
        val valid = positiveId(id) != null || when (platform) {
            Platform.KUGOU -> id.matches(Regex("kg-(?:code-[0-9]{1,20}|global-[A-Za-z0-9_-]{1,70}|chain-[A-Za-z0-9_-]{1,70}|gcid-[A-Za-z0-9_]{1,65})")) || isMixedId(id)
            Platform.KUWO -> id.matches(Regex("kw-bd-[45]-[0-9]{1,20}|digest-[58]__[0-9]{1,20}"))
            else -> false
        }
        if (!valid || (platform == Platform.QQ &&
                id.toLongOrNull()?.let { it in 1L..9_007_199_254_740_991L } != true)) return null
        return MusicCollection(id, "已导入 · ${platform.title} $id", platform,
            CollectionKind.PLAYLIST, subtitle = "点击读取该歌单歌曲")
    }

    private fun parseCandidate(raw: String, fallback: Platform): MusicCollection? {
        if (numeric.matches(raw)) {
            val id = positiveId(raw) ?: return null
            return collection(if (fallback == Platform.KUGOU) "kg-code-$id" else id, fallback)
        }
        if (fallback == Platform.KUGOU && gcid.matches(raw)) return collection("kg-gcid-${raw.removePrefix("gcid_")}", fallback)
        if (fallback == Platform.KUGOU && raw.startsWith("id_"))
            return positiveId(raw.removePrefix("id_"))?.let { collection(it, fallback) }
        if (fallback == Platform.KUWO && raw.matches(Regex("digest-[58]__[0-9]{1,20}")))
            return collection(raw, fallback)
        val link = trustedUri(raw) ?: return null
        val host = link.host?.lowercase()?.removeSuffix(".") ?: return null
        val platform = platformForHost(host) ?: return null
        val path = link.path.orEmpty()
        val fragment = link.rawFragment.orEmpty()
        // NetEase and Migu use SPA hash routes. Don't inspect arbitrary query text for IDs.
        val route = if (fragment.startsWith("/")) decode(fragment.substringBefore('?')).orEmpty() else path
        val params = queryValues(if (fragment.startsWith("/") && '?' in fragment) fragment.substringAfter('?') else link.rawQuery)
        fun number(vararg keys: String) = keys.firstNotNullOfOrNull { positiveId(params[it]) }
        fun pathId(pattern: String) = positiveId(Regex(pattern, RegexOption.IGNORE_CASE).find(route)?.groupValues?.get(1))
        fun hasRoute(vararg parts: String) = parts.any { route.contains(it, ignoreCase = true) }
        val id = when (platform) {
            Platform.QQ -> pathId("/playlist/([0-9]{1,20})(?=/|\\.html(?:/|$)|$)")
                ?: pathId("/playsquare/([0-9]{1,20})\\.html$")
                ?: if (hasRoute("/playlist", "/taoge", "/playsquare", "/share", "/diss")) number("id", "disstid") else null
            Platform.NETEASE -> pathId("/playlist/([0-9]{1,20})(?=/|$)")
                ?: if (hasRoute("/playlist", "/songlist")) number("id") else null
            Platform.KUGOU -> {
                val global = params["global_collection_id"]?.takeIf { token.matches(it) }
                val chain = params["chain"]?.takeIf { token.matches(it) }
                val code = Regex("/songlist/(gcid_[A-Za-z0-9_]{1,65})(?:/|$)").find(route)?.groupValues?.get(1)
                val cid = params["src_cid"]?.takeIf { Regex("[A-Za-z0-9_]{1,65}").matches(it) &&
                    route.trimEnd('/') in setOf("/songlist", "/songlist/$it", "/songlist/gcid_$it") }
                when {
                    global != null && chain != null -> "kg-mix-$global.$chain"
                    global != null -> "kg-global-$global"
                    chain != null -> "kg-chain-$chain"
                    code != null -> "kg-gcid-${code.removePrefix("gcid_")}"
                    else -> pathId("/special/single/([0-9]{1,20})(?:\\.html)?(?:/|$)")
                        ?: pathId("/(?:plist/list|songlist)/([0-9]{1,20})(?:/|$)")
                        ?: Regex("/share/([A-Za-z0-9_-]{1,70})\\.html$").find(route)?.groupValues?.get(1)?.let { "kg-chain-$it" }
                        ?: cid?.let { "kg-gcid-${it.removePrefix("gcid_")}" }
                }
            }
            Platform.KUWO -> if (hasRoute("/bodian/")) {
                val listId = number("playlistid")
                val source = params["source"]
                if (listId != null && source in setOf("4", "5")) "kw-bd-$source-$listId" else null
            } else pathId("/playlist(?:_detail)?/([0-9]{1,20})(?:/|$)")
                ?: if (hasRoute("/playlist", "/playListInfo")) number("pid", "playlistid") else null
            Platform.BILIBILI -> pathId("/list/ml([0-9]{1,20})(?:/|$)") ?: if (hasRoute("/favlist", "/list")) number("fid", "media_id") else null
            Platform.QISHUI -> pathId("/playlist/([0-9]{1,25})(?:/|$)")
                ?: if (hasRoute("/playlist")) number("playlist_id", "id") else null
            Platform.MIGU -> pathId("/playlist/([0-9]{1,20})(?:/|$)")
                ?: if (hasRoute("/playlist")) number("playlistid", "id") else null
        } ?: return null
        return collection(id, platform)
    }
}
