package com.apple.android.music

import java.net.URI
import java.net.URL
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    )
    // Existing generic shorteners may redirect to a provider, but their own IDs
    // must never be interpreted as playlist IDs.
    private val redirectOnlyHosts = setOf("url.cn", "163cn.tv")

    private fun platformForHost(host: String): Platform? =
        platformDomains.entries.firstOrNull { (domain, _) ->
            host == domain || host.endsWith(".$domain")
        }?.value
    private val sharedUrlPattern = Regex("""https://[^\s<>"“”‘’'()\[\]（）【】]+""", RegexOption.IGNORE_CASE)

    private fun sharedUrls(input: String): List<String> {
        // Clipboard captions/Markdown and HTML can escape the separator. Normalize only
        // those separators, not the host/path or percent-encoded URL components.
        val text = input.trim().replace("\\&", "&").replace("&amp;", "&", ignoreCase = true)
        return sharedUrlPattern.findAll(text)
            .map { it.value.trimEnd('。', '，', '、', ',', ';', '；', '*') }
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

    // LX getListId -> handleParseId: resolve only known public provider share hosts.
    // No arbitrary links, credentials, HTTP downgrade, or unbounded response reads.
    suspend fun resolve(input: String, fallback: Platform): MusicCollection? = withContext(Dispatchers.IO) {
        parse(input, fallback)?.let { return@withContext it }
        if (input.length !in 1..1200) return@withContext null
        var target = sharedUrls(input).firstOrNull { trustedUri(it) != null }
            ?: return@withContext null
        repeat(4) {
            if (trustedUri(target) == null) return@withContext null
            val connection = runCatching { SafeNet.requirePublicHost(target); (URL(target).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
            } }.getOrNull() ?: return@withContext null
            try {
                if (connection.responseCode !in setOf(301, 302, 303, 307, 308)) return@withContext null
                val location = connection.getHeaderField("Location") ?: return@withContext null
                target = URL(URL(target), location).toString()
                // Validate the actual Location URI before extracting its ID or
                // opening another connection; never scan an untrusted redirect's text.
                if (trustedUri(target) == null) return@withContext null
                parseCandidate(target, fallback)?.let { return@withContext it }
            } catch (_: java.io.IOException) { return@withContext null }
            finally { connection.disconnect() }
        }
        null
    }

    fun parse(input: String, fallback: Platform): MusicCollection? {
        val pasted = input.trim()
        if (pasted.length !in 1..1200) return null
        // LX tx/songList.js getListId uses /playlist/<id> or id=<id>. A direct ID
        // needs no share-page request. Check each URL so a truncated Markdown label
        // does not hide the complete official URL in its link destination.
        if (pasted.matches(Regex("[0-9]{1,20}"))) return parseCandidate(pasted, fallback)
        return sharedUrls(pasted).firstNotNullOfOrNull { parseCandidate(it, fallback) }
    }

    private fun parseCandidate(raw: String, fallback: Platform): MusicCollection? {
        val id: String
        val platform: Platform
        if (raw.matches(Regex("[0-9]{1,20}"))) {
            id = if (fallback == Platform.KUGOU) "kg-code-$raw" else raw
            platform = fallback
        } else {
            val link = trustedUri(raw) ?: return null
            val host = link.host?.lowercase()?.removeSuffix(".") ?: return null
            platform = platformForHost(host) ?: return null
            val target = (link.rawPath.orEmpty() + "?" + link.rawQuery.orEmpty() + "#" + link.rawFragment.orEmpty())
            val special = when (platform) {
                Platform.KUGOU -> {
                    val global = Regex("[?&]global_collection_id=([A-Za-z0-9_-]{1,70})(?=[&#]|$)").find(target)?.groupValues?.get(1)
                    val chain = Regex("[?&]chain=([A-Za-z0-9_-]{1,70})(?=[&#]|$)").find(target)?.groupValues?.get(1)
                    when {
                        global != null -> "kg-global-$global"
                        chain != null -> "kg-chain-$chain"
                        else -> Regex("/share/([A-Za-z0-9_-]{1,70})\\.html(?=[?&#]|$)").find(target)
                            ?.groupValues?.get(1)?.let { "kg-chain-$it" }
                    }
                }
                Platform.KUWO -> if (link.rawPath.orEmpty().contains("/bodian/")) {
                    val listId = Regex("[?&]playlistId=([0-9]{1,20})(?=[&#]|$)").find(target)?.groupValues?.get(1)
                    val source = Regex("[?&]source=([45])(?=[&#]|$)").find(target)?.groupValues?.get(1)
                    if (listId != null && source != null) "kw-bd-${source}-$listId" else null
                } else null
                else -> null
            }
            val patterns = when (platform) {
                // Both /n/ryqq/ and /n/ryqq_v2/ share the same /playlist/<ID> form.
                // LX's secondary rule also recognizes share ?id=<ID> links. Match the
                // complete numeric value, including i2.y.qq.com/n3/.../playlist.html.
                Platform.QQ -> listOf("/playlist/(\\d+)(?=[/?#.]|$)", "/playsquare/(\\d+)\\.html",
                    "[?&](?:id|disstid)=(\\d+)(?=[&#]|$)")
                Platform.NETEASE -> listOf("[?&]id=(\\d+)", "/playlist/(\\d+)")
                Platform.KUGOU -> listOf("/special/single/(\\d+)\\.html", "/plist/list/(\\d+)",
                    "/songlist/(\\d+)", "/special/single/(\\d+)")
                Platform.KUWO -> listOf("/playlist_detail/(\\d+)", "/playlist/(\\d+)", "[?&]pid=(\\d+)")
                // LX mg/songList.js getListDetail recognizes both playlistId and
                // id in a playlist URL, e.g. h5.nf.migu.cn/.../playlist/index.html?id=...
                Platform.MIGU -> listOf("/playlist/(\\d+)", "[?&]playlistId=(\\d+)",
                    "/playlist(?:/index\\.html)?\\?(?:[^#]*&)?id=(\\d+)(?=[&#]|$)")
            }
            id = special ?: patterns.firstNotNullOfOrNull { pattern ->
                Regex(pattern, RegexOption.IGNORE_CASE).find(target)?.groupValues?.get(1)
            } ?: return null
        }
        // Keep links bounded and consistent with the persisted playlist ID schema.
        if (!id.matches(Regex("[0-9]{1,20}")) &&
            !(platform == Platform.KUGOU && id.matches(Regex("kg-(?:code-[0-9]{1,20}|global-[A-Za-z0-9_-]{1,70}|chain-[A-Za-z0-9_-]{1,70})"))) &&
            !(platform == Platform.KUWO && id.matches(Regex("kw-bd-[45]-[0-9]{1,20}")))) return null
        // QQ's JSON numeric disstid must fit JavaScript's exact integer range; never use 0.
        if (platform == Platform.QQ && id.toLongOrNull()?.let {
                it in 1L..9_007_199_254_740_991L
            } != true) return null
        return MusicCollection(id, "已导入 · ${platform.title} $id", platform,
            CollectionKind.PLAYLIST, subtitle = "点击读取该歌单歌曲")
    }
}
