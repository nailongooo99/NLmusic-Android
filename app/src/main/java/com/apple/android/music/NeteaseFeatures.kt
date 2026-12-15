package com.apple.android.music

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Account-scoped capability. Cookie and identity token are not Compose state or persisted here. */
internal class NeteaseFeatureOwner(val uid: String, internal val cookie: String, internal val token: Any)

internal enum class NeteaseTaskKind(val title: String, val loadPath: String, val signPath: String) {
    DAILY("日常", "/api/v1/user/info", "/api/point/dailyTask"),
    YUNBEI("云贝", "/api/usertool/task/list/all", "/api/pointmall/user/sign"),
    VIP("会员", "/api/vipnewcenter/app/level/task/list", "/api/vip-center-bff/task/sign"),
    MUSICIAN("音乐人", "/api/nmusician/workbench/mission/cycle/list", "/api/creator/user/access")
}
internal data class NeteaseTaskItem(val id: String, val title: String, val detail: String, val progress: String)
internal data class NeteaseTaskProgress(val summary: String, val items: List<NeteaseTaskItem>, val signedToday: Boolean? = null)

/** Adapted from CurrentMusicX NeteaseTaskRepository and NeteaseCloudSong (GPL-3.0).
 * No fabricated listening, synthetic progress, or reward redemption. */
internal object NeteaseFeatureParser {
    private fun JSONObject.text(vararg names: String): String = names.firstNotNullOfOrNull { name ->
        (opt(name) as? String)?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            ?: (opt(name) as? Number)?.toString()
    }.orEmpty()
    private fun JSONObject.number(vararg names: String): Long? = names.firstNotNullOfOrNull { name ->
        text(name).toLongOrNull()
    }
    internal fun checked(raw: JSONObject, duplicate: Boolean = false): JSONObject {
        val code = raw.optInt("code", Int.MIN_VALUE)
        if (code == 200 || (duplicate && code == -2)) return raw
        throw IOException(when (code) {
            301, 401 -> "网易云登录已过期，请重新登录"
            403 -> "当前账号没有该任务权限"
            406, 429 -> "网易云请求频繁，请稍后重试"
            Int.MIN_VALUE -> "网易云响应格式异常"
            else -> "网易云未确认成功（code=$code）"
        })
    }
    internal fun progress(kind: NeteaseTaskKind, raw: JSONObject): NeteaseTaskProgress {
        checked(raw)
        val root = raw.opt("data").takeUnless { it == null || it == JSONObject.NULL } ?: raw
        val rows = mutableListOf<NeteaseTaskItem>()
        var visited = 0
        fun visit(value: Any?, depth: Int) {
            if (depth > 8 || rows.size >= 100 || visited++ >= 10_000) return
            when (value) {
                is JSONArray -> for (i in 0 until minOf(value.length(), 100)) visit(value.opt(i), depth + 1)
                is JSONObject -> {
                    val title = value.text("taskName", "missionName", "taskTitle").ifBlank {
                        if (listOf("taskId", "missionId", "userMissionId", "missionCode").any(value::has))
                            value.text("name", "action").takeUnless { it.contains("://") }.orEmpty() else ""
                    }
                    if (title.isNotBlank()) {
                        val current = value.number("currentProgress", "currentCount", "progress", "doneCount")
                        val target = value.number("targetCount", "targetProgress", "totalCount", "needCount", "targetWorth")
                        val rate = value.number("progressRate")
                        val progress = value.text("statusDesc", "statusText", "progressDesc", "taskProgressText").ifBlank {
                            when {
                                value.opt("completed") == true -> "已完成"
                                current != null && target != null && current >= 0 && target > 0 -> "$current / $target"
                                rate != null && rate in 0..100 -> "$rate%"
                                else -> "平台未提供明确进度"
                            }
                        }
                        val id = value.text("userTaskId", "userMissionId", "taskId", "missionId", "id")
                            .takeUnless { it.isBlank() || it == "0" } ?: title
                        rows += NeteaseTaskItem(id, title.take(100), value.text("taskDesc", "description", "missionDesc", "taskDescription").take(300), progress.take(100))
                    }
                    val keys = value.keys()
                    while (keys.hasNext() && visited < 10_000 && rows.size < 100) {
                        val child = value.opt(keys.next())
                        if (child is JSONObject || child is JSONArray) visit(child, depth + 1)
                    }
                }
            }
        }
        visit(root, 0)
        val signed = if (kind == NeteaseTaskKind.DAILY) ((root as? JSONObject)?.opt("pcSign") as? Boolean)
            ?: (raw.opt("pcSign") as? Boolean) else null
        val summary = when (kind) {
            NeteaseTaskKind.DAILY -> when (signed) { true -> "今日签到已完成"; false -> "今日尚未签到"; null -> "平台未返回今日签到状态" }
            else -> "${rows.distinctBy { it.id }.size} 项平台任务"
        }
        return NeteaseTaskProgress(summary, rows.distinctBy { it.id }, signed)
    }
    internal fun signResult(raw: JSONObject): String {
        checked(raw, duplicate = true)
        val msg = raw.text("message", "msg")
        if (msg.contains("不支持") || msg.contains("失败")) throw IOException("网易云未确认签到成功")
        if (raw.optInt("code") == -2) return "今日已签到"
        if (raw.opt("data") == false) throw IOException("网易云未确认签到成功，请检查账号资格")
        return if (raw.optJSONObject("data")?.opt("sign") == false) "今日已签到" else "签到成功"
    }
    internal fun cloud(raw: JSONObject, offset: Int, limit: Int): NeteaseCloudPage {
        checked(raw)
        val data = raw.optJSONArray("data") ?: throw IOException("云盘响应格式异常")
        val entries = (0 until data.length()).mapNotNull { i ->
            val row = data.optJSONObject(i) ?: return@mapNotNull null
            val info = row.optJSONObject("simpleSong") ?: row
            val id = info.optLong("id").takeIf { it > 0 } ?: row.optLong("songId").takeIf { it > 0 }
                ?: return@mapNotNull null
            val title = info.text("name").ifBlank { row.text("songName", "fileName") }.ifBlank { "未命名云盘歌曲" }
            val artists = info.optJSONArray("ar") ?: info.optJSONArray("artists")
            val artist = artists?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.text("name")?.takeIf(String::isNotBlank) }.joinToString(" / ") }.orEmpty()
                .ifBlank { row.text("artist") }
            val album = (info.optJSONObject("al") ?: info.optJSONObject("album"))?.text("name").orEmpty().ifBlank { row.text("album") }
            NeteaseCloudEntry(id.toString(), title.take(300), artist.take(300), album.take(300), row.text("fileName").take(300),
                info.optLong("dt", info.optLong("duration")).coerceAtLeast(0))
        }
        if (data.length() > 0 && entries.isEmpty()) throw IOException("云盘歌曲格式异常")
        val next = offset + data.length()
        val count = raw.optInt("count", -1)
        val more = Release33Policy.cloudMore(offset, data.length(), limit, count, raw.opt("hasMore") as? Boolean)
        return NeteaseCloudPage(entries.distinctBy { it.id }, if (count >= 0) maxOf(count, next) else if (!more) next else null, next, more)
    }
}
internal data class NeteaseCloudEntry(val id: String, val title: String, val artist: String, val album: String,
                                     val fileName: String, val durationMs: Long)
internal data class NeteaseCloudPage(val entries: List<NeteaseCloudEntry>, val total: Int?, val nextOffset: Int, val more: Boolean)
internal fun NeteaseAccountSession.cloudPage(offset: Int, limit: Int = 100): NeteaseCloudPage {
    require(offset in 0..100_000 && limit in 1..100)
    return NeteaseFeatureParser.cloud(featureWeb("/api/v1/cloud/get", JSONObject().put("offset", offset.toString()).put("limit", limit.toString())), offset, limit)
}

internal class NeteaseTaskController(private val context: Context, private val vault: MusicAccountVault) {
    private val prefs = context.getSharedPreferences("netease_tasks_v1", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val attempts = mutableMapOf<String, Long>()
    var revision by mutableIntStateOf(0)
        private set
    var busy by mutableStateOf(false)
        private set
    private fun owner(uid: String): NeteaseFeatureOwner = vault.neteaseOwner()?.takeIf { it.uid == uid }
        ?: throw IOException("请先登录并启用网易云账号")
    private fun checkOwner(owner: NeteaseFeatureOwner) {
        if (!vault.ownsNetease(owner)) throw IOException("网易云账号已变化，请重新操作")
    }
    private fun prefix(uid: String, kind: NeteaseTaskKind) = "$uid:${kind.name}:"
    fun automatic(uid: String, kind: NeteaseTaskKind) = prefs.getBoolean(prefix(uid, kind) + "auto", false)
    fun setAutomatic(uid: String, kind: NeteaseTaskKind, enabled: Boolean) {
        owner(uid)
        prefs.edit().putBoolean(prefix(uid, kind) + "auto", enabled).apply()
        revision++
    }
    fun signedToday(uid: String, kind: NeteaseTaskKind) = prefs.getString(prefix(uid, kind) + "day", "") == Release33Policy.signDay(System.currentTimeMillis())
    fun lastResult(uid: String, kind: NeteaseTaskKind) = prefs.getString(prefix(uid, kind) + "result", "").orEmpty()
    suspend fun load(uid: String, kind: NeteaseTaskKind): NeteaseTaskProgress {
        val owner = owner(uid)
        val result = runInterruptible(Dispatchers.IO) {
            val session = NeteaseAccountSession(context, owner.cookie)
            val page = NeteaseFeatureParser.progress(kind, session.featureWeb(kind.loadPath))
            // Balance requests are optional and do not discard task progress.
            val summary = try {
                when (kind) {
                    NeteaseTaskKind.YUNBEI -> NeteaseFeatureParser.checked(session.featureWeb("/api/v1/user/info"))
                        .optJSONObject("userPoint")?.opt("balance")?.let { "可用云贝 $it · ${page.summary}" }
                    NeteaseTaskKind.VIP -> NeteaseFeatureParser.checked(session.featureWeb("/api/vipnewcenter/app/level/growhpoint/basic"))
                        .optJSONObject("data")?.optJSONObject("userLevel")?.let { level ->
                            level.opt("growthPoint")?.let { "${level.optString("levelName")} · 成长值 $it · ${page.summary}" }
                        }
                    else -> null
                }
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
            page.copy(summary = summary ?: page.summary)
        }
        currentCoroutineContext().ensureActive()
        checkOwner(owner)
        return result
    }
    suspend fun sign(uid: String, kind: NeteaseTaskKind, auto: Boolean = false): String = lock.withLock {
        val owner = owner(uid)
        if (auto && (!MusicRuntime.isForeground || !automatic(uid, kind))) return@withLock "已停用自动签到"
        val key = prefix(uid, kind)
        val day = Release33Policy.signDay(System.currentTimeMillis())
        if (signedToday(uid, kind)) return@withLock "今日已签到（本机记录）"
        busy = true
        try {
            val session = runInterruptible(Dispatchers.IO) {
                NeteaseAccountSession(context, owner.cookie).also {
                    if (it.profile().id != owner.uid) throw IOException("网易云账号身份不匹配")
                }
            }
            currentCoroutineContext().ensureActive()
            checkOwner(owner)
            if (auto && (!MusicRuntime.isForeground || !automatic(uid, kind))) return@withLock "已停用自动签到"
            val result = runInterruptible(Dispatchers.IO) {
                // The process-local credential snapshot is volatile; recheck directly before the write.
                if (MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE) != owner.cookie)
                    throw IOException("网易云账号已变化")
                val payload = JSONObject().apply { if (kind == NeteaseTaskKind.DAILY) put("type", 1) }
                NeteaseFeatureParser.signResult(session.featureWeb(kind.signPath, payload))
            }
            currentCoroutineContext().ensureActive()
            checkOwner(owner)
            prefs.edit().putString(key + "day", day).putString(key + "result", "$day · $result").apply()
            result
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            if (vault.ownsNetease(owner)) prefs.edit().putString(key + "result", "$day · 签到未完成，请重试").apply()
            throw error
        } finally { busy = false; revision++ }
    }
    suspend fun whileForeground(uid: String) {
        while (MusicRuntime.isForeground && vault.neteaseOwner()?.uid == uid) {
            for (kind in NeteaseTaskKind.entries) {
                if (!MusicRuntime.isForeground || vault.neteaseOwner()?.uid != uid) return
                if (!automatic(uid, kind) || signedToday(uid, kind)) continue
                val now = android.os.SystemClock.elapsedRealtime()
                val key = prefix(uid, kind) + Release33Policy.signDay(System.currentTimeMillis())
                val last = attempts[key]
                if (last != null && now - last < 30 * 60_000L) continue
                if (attempts.size >= 256) attempts.clear()
                attempts[key] = now
                try { sign(uid, kind, auto = true) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Failure is not marked signed; retry with backoff. */ }
            }
            delay(60_000)
        }
    }
}
