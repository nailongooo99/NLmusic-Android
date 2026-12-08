package com.apple.android.music

import android.content.Context
import android.content.Intent
import android.os.ResultReceiver
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** Memory-only handoff to the non-exported verification Activity; never a saved Compose state. */
internal class PassportVerificationRequest private constructor(
    val id: String,
    private val url: String,
    private val seedUrls: ArrayList<String>,
    private val cookies: ArrayList<String>,
    private val deadline: Long,
) {
    fun intent(context: Context, settings: Preferences, receiver: ResultReceiver): Intent =
        Intent(context, PassportVerificationActivity::class.java)
            .putExtra("attempt", id)
            .putExtra("url", url)
            .putStringArrayListExtra("cookies", ArrayList(cookies))
            .putStringArrayListExtra("seed_urls", ArrayList(seedUrls))
            .putExtra("deadline_elapsed", deadline)
            .putExtra("verification_receiver", receiver)
            .putExtra("style", settings.uiStyle)
            .putExtra("appearance", settings.theme)
            .putExtra("themeColor", settings.themeColor)
            .putExtra("monet", settings.monetEnabled)
            .putExtra("wallpaper", settings.monetWallpaper)
            .putExtra("accent", settings.customAccent)

    companion object {
        /** Only fields that explicitly identify a hosted page. Coda's decision.url can be
         * a JavaScript SDK resource, so it must not be treated as an HTML login page. */
        fun page(root: JSONObject, data: JSONObject): String? {
            for (objectValue in listOf(data, root)) {
                for (name in listOf("verify_url", "verification_url")) {
                    val raw = objectValue.opt(name)
                    val address = when (raw) {
                        is String -> raw.trim()
                        is JSONObject -> {
                            val host = raw.optString("host").removePrefix("https://")
                            val path = raw.optString("path")
                            if (host.isBlank() || host.any { it in "/@?#" } ||
                                !path.startsWith("/")) continue
                            "https://$host$path"
                        }
                        else -> continue
                    }
                    PassportVerificationPolicy.page(address)?.let { return it }
                }
            }
            return null
        }

        fun create(id: String, url: String, jar: List<Cookie>, deadline: Long): PassportVerificationRequest? {
            val safe = PassportVerificationPolicy.page(url) ?: return null
            if (deadline <= android.os.SystemClock.elapsedRealtime()) return null
            val now = System.currentTimeMillis()
            val entries = linkedMapOf<Triple<String, String, String>, Pair<String, String>>()
            // Preserve each cookie's actual scope. Do not copy account login cookies or
            // widen auth.zijieapi.com cookies to api.qishui.com (or vice versa).
            for (address in listOf(safe, PassportCookieHandoff.POLL_URL).distinct()) {
                val target = address.toHttpUrlOrNull() ?: continue
                for (cookie in jar) {
                    if (!cookie.secure || cookie.expiresAt <= now || !cookie.matches(target) ||
                        PassportCookieHandoff.accountName(cookie.name)) continue
                    val raw = cookie.toString()
                    if (raw.length > 4096) return null
                    entries.putIfAbsent(Triple(cookie.name, cookie.domain, cookie.path), address to raw)
                }
            }
            val seeds = entries.values.toList()
            if (seeds.size > 24 || seeds.sumOf { it.first.length + it.second.length } > 32_000) return null
            return PassportVerificationRequest(id, safe, ArrayList(seeds.map { it.first }),
                ArrayList(seeds.map { it.second }), deadline)
        }
    }
}
