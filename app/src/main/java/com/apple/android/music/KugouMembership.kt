package com.apple.android.music

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Business-line semantics from kgka and md3Music, including overlapping
 * promotional and paid rights. An absent expiry is not an indefinite grant. */
internal object KugouMembership {
    private val china = ZoneId.of("Asia/Shanghai")
    data class Right(val label: String, val active: Boolean, val expiryMs: Long?)
    data class Result(val label: String, val expires: Long?, val rights: List<Right>, val vipType: Int)
    fun expiry(value: String): Long? {
        val raw = value.trim()
        raw.toLongOrNull()?.let {
            return if (it in 1..9_999_999_999L) it * 1000 else it.takeIf { n -> n in 10_000_000_000L..253_402_300_799_999L }
        }
        return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(raw.replace(' ', 'T')).atZone(china).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDate.parse(raw).plusDays(1).atStartOfDay(china).toInstant().toEpochMilli() - 1 }.getOrNull()
    }
    fun format(value: Long?): String = value?.let {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(china).format(Instant.ofEpochMilli(it))
    } ?: "未返回"
    private fun JSONObject.flag(key: String) = optInt(key, 0) == 1 || optBoolean(key, false)
    fun parse(d: JSONObject, now: Long = System.currentTimeMillis()): Result {
        val entries = d.optJSONArray("busi_vip") ?: d.optJSONArray("busiVip")
        val rights = (0 until minOf(entries?.length() ?: 0, 1000)).mapNotNull { i ->
            val row = entries?.optJSONObject(i) ?: return@mapNotNull null
            val product = row.optString("product_type", row.optString("productType"))
            val business = row.optString("busi_type", row.optString("busiType"))
            val name = when {
                business == "concept" -> "概念版 VIP"
                product == "svip" -> "豪华 VIP"
                product == "tvip" -> "畅听 VIP"
                else -> "业务线 VIP"
            }
            val end = expiry(row.optString("vip_end_time", row.optString("vipEndTime")))
            Right(name, (row.flag("is_vip") || row.flag("isVip")) && (end == null || end > now), end)
        }.groupBy { it.label }.values.map { list ->
            val active = list.filter { it.active }
            (active.ifEmpty { list }).maxByOrNull { it.expiryMs ?: Long.MIN_VALUE }!!
        }
        val primary = listOf("豪华 VIP", "概念版 VIP", "畅听 VIP", "业务线 VIP")
            .firstNotNullOfOrNull { name -> rights.firstOrNull { it.label == name && it.active } }
        if (primary != null) return Result(primary.label, primary.expiryMs, rights,
            if (primary.label == "豪华 VIP") 6 else 1)
        val fallback = expiry(d.optString("vip_end_time", d.optString("m_end_time")))
        val known = d.has("is_vip") || d.has("m_is_vip") || d.has("isVip") || entries != null
        val active = (d.flag("is_vip") || d.flag("m_is_vip") || d.flag("isVip")) &&
            (fallback == null || fallback > now)
        return Result(if (active) "酷狗 VIP" else if (known) "暂未开通 VIP" else "会员状态待核验",
            fallback.takeIf { active }, rights, if (active) 1 else if (known) 0 else -1)
    }
}
