package com.apple.android.music

import java.net.URI

/** Link shapes are taken from LX Music mobile's five songList.js providers.
 * Only recognized public playlist paths are accepted; no arbitrary web fetch/redirect is needed.
 * Numeric IDs require the user to select the matching source (same as LX's source selector).
 */
object PlaylistLinks {
    fun parse(input: String, fallback: Platform): MusicCollection? {
        val pasted = input.trim()
        if (pasted.length !in 1..1200) return null
        // QQ/WeChat share messages may wrap the official HTTPS URL in a caption.
        // Only the extracted URL is parsed; its hostname still has to be allowlisted.
        val raw = Regex("""https://[^\s<>"“”]+""", RegexOption.IGNORE_CASE)
            .find(pasted)?.value?.trimEnd('。', '，', '、', ')', '）', ']', '】') ?: pasted
        val id: String
        val platform: Platform
        if (raw.matches(Regex("[0-9]{1,20}"))) {
            id = raw
            platform = fallback
        } else {
            val link = runCatching { URI(raw) }.getOrNull() ?: return null
            if (!link.scheme.equals("https", true)) return null
            val host = link.host?.lowercase() ?: return null
            platform = when {
                host == "y.qq.com" || host == "i.y.qq.com" -> Platform.QQ
                host == "music.163.com" || host == "y.music.163.com" -> Platform.NETEASE
                host == "www.kugou.com" || host == "m.kugou.com" -> Platform.KUGOU
                host == "www.kuwo.cn" || host == "m.kuwo.cn" -> Platform.KUWO
                host == "music.migu.cn" || host == "m.music.migu.cn" -> Platform.MIGU
                else -> return null
            }
            val target = (link.rawPath.orEmpty() + "?" + link.rawQuery.orEmpty() + "#" + link.rawFragment.orEmpty())
            val patterns = when (platform) {
                // Both /n/ryqq/ and /n/ryqq_v2/ share the same /playlist/<ID> form.
                // LX's secondary rule also recognizes i.y.qq.com share ?id=<ID> links.
                Platform.QQ -> listOf("/playlist/(\\d+)", "[?&]id=(\\d+)")
                Platform.NETEASE -> listOf("[?&]id=(\\d+)", "/playlist/(\\d+)")
                Platform.KUGOU -> listOf("/special/single/(\\d+)\\.html", "/plist/list/(\\d+)",
                    "/songlist/(\\d+)", "/special/single/(\\d+)")
                Platform.KUWO -> listOf("/playlist_detail/(\\d+)", "/playlist/(\\d+)", "[?&]pid=(\\d+)")
                Platform.MIGU -> listOf("/playlist/(\\d+)", "[?&]playlistId=(\\d+)")
            }
            id = patterns.firstNotNullOfOrNull { pattern ->
                Regex(pattern, RegexOption.IGNORE_CASE).find(target)?.groupValues?.get(1)
            } ?: return null
        }
        // Keep links bounded and consistent with the persisted playlist ID schema.
        if (!id.matches(Regex("[0-9]{1,20}"))) return null
        // QQ's JSON numeric disstid must fit JavaScript's exact integer range; never use 0.
        if (platform == Platform.QQ && id.toLongOrNull()?.let {
                it in 1L..9_007_199_254_740_991L
            } != true) return null
        return MusicCollection(id, "已导入 · ${platform.title} $id", platform,
            CollectionKind.PLAYLIST, subtitle = "点击读取该歌单歌曲")
    }
}
