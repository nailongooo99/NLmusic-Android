package com.apple.android.music

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest

/** The update gate is strict on a *verified mismatch*, never on a temporary network failure. */
sealed interface VersionGate {
    data object Checking : VersionGate
    data object Ready : VersionGate
    data class Required(val version: String) : VersionGate
}

data class UpdateChannel(val name: String, val url: String)
data class UpdateRelease(val message: String, val channels: List<UpdateChannel>, val sha256: String?)
/** Metadata, verified download and Android PackageInstaller Session self-update. */
class UpdateManager(private val context: Context) {
    companion object {
        const val VERSION_URL = "https://www.nailong.link/nlmusic/7.3.6-1banbenhao.md"
        const val RELEASE_URL = "https://www.nailong.link/nlmusic/gengxindizhi.json"
        val FOLDER = "${Environment.DIRECTORY_DOWNLOADS}/"
        private const val MAX_APK_BYTES = 500L * 1024 * 1024
    }

    private val prefs = context.getSharedPreferences("nailong_update", Context.MODE_PRIVATE)
    private val currentVersion: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: BuildConfig.VERSION_NAME
    val installedVersion: String get() = currentVersion

    var gate by mutableStateOf<VersionGate>(VersionGate.Checking)
        private set
    var release by mutableStateOf<UpdateRelease?>(null)
        private set
    var status by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var progress by mutableIntStateOf(-1)
        private set
    var downloaded by mutableStateOf<Uri?>(null)
        private set
    private var deferredVersionThisLaunch: String? = null
    private fun skipKey(version: String) = "deferred:$currentVersion:$version"
    fun remainingDeferrals(version: String): Int =
        UpdateDeferralPolicy.remaining(runCatching { prefs.getInt(skipKey(version), 0) }.getOrDefault(0))
    fun defer(version: String) {
        if ((gate as? VersionGate.Required)?.version != version || busy || deferredVersionThisLaunch == version) return
        val remaining = remainingDeferrals(version)
        if (remaining == 0) return
        if (prefs.edit().putInt(skipKey(version), UpdateDeferralPolicy.afterSkip(UpdateDeferralPolicy.MAX - remaining)).commit()) {
            deferredVersionThisLaunch = version
            gate = VersionGate.Ready
        }
    }
    suspend fun check() {
        gate = VersionGate.Checking
        val outcome = withContext(Dispatchers.IO) {
            try {
                val remote = parseVersion(SafeNet.read(VERSION_URL, 8192).toString(Charsets.UTF_8))
                prefs.edit().putString("last_verified_version", remote).apply()
                remote
            } catch (e: Exception) {
                RuntimeLog.error("update", "version check failed", e)
                // Once a newer version is verified, offline reopening must not bypass the gate.
                // A wrong-typed preference saved by an older build must not crash the
                // LaunchedEffect that performs update gating on the first screen.
                runCatching { prefs.getString("last_verified_version", null) }.getOrNull()
            }
        }
        gate = if (outcome != null && outcome != currentVersion && outcome != deferredVersionThisLaunch) VersionGate.Required(outcome)
            else VersionGate.Ready
    }

    suspend fun loadRelease() {
        busy = true
        status = "正在读取更新说明…"
        try {
            val text = withContext(Dispatchers.IO) {
                SafeNet.read(RELEASE_URL, 256 * 1024).toString(Charsets.UTF_8)
            }
            release = parseRelease(text)
            status = "请选择下载渠道"
            val ver = (gate as? VersionGate.Required)?.version.orEmpty()
            if (ver.isNotBlank()) downloaded = withContext(Dispatchers.IO) {
                findExisting(ver, release?.sha256)
            }
        } catch (e: Exception) {
            RuntimeLog.error("update", "release metadata failed", e)
            status = "读取更新配置失败：${e.message?.take(100)}。请检查服务器 JSON 格式。"
        } finally { busy = false }
    }

    suspend fun download(channel: UpdateChannel) {
        val version = (gate as? VersionGate.Required)?.version ?: return
        if (busy) return
        busy = true
        progress = -1
        UpdateInstallStatusReceiver.clear(context)
        downloaded = null
        status = "正在下载：${channel.name}"
        try {
            val uri = withContext(Dispatchers.IO) {
                findExisting(version, release?.sha256) ?: downloadVerified(channel.url, version, release?.sha256) {
                    progress = it
                }
            }
            downloaded = uri
            status = "安装包已保存至手机存储：${FOLDER}。如果安装界面未出现，可以点击下方按钮重新打开。"
        } catch (e: Exception) {
            RuntimeLog.error("update", "APK download failed", e)
            status = "下载失败：${e.message?.take(130) ?: "网络或文件错误"}。可以选择其他渠道重试。"
        } finally { busy = false; progress = -1 }
    }

    /** Requires an explicitly valid semantic-like version, never compares arbitrary HTML. */
    internal fun parseVersion(text: String): String {
        val line = text.removePrefix("\uFEFF").lineSequence()
            .map { it.trim().removePrefix("#").trim() }
            .firstOrNull { it.matches(Regex("(?:版本号[：:= ]*)?[0-9]+(?:\\.[0-9]+){1,3}")) }
            ?: throw IOException("版本号文件没有有效的版本号")
        return line.replace(Regex("^版本号[：:= ]*"), "")
    }

    internal fun parseRelease(text: String): UpdateRelease {
        val array = try { JSONArray(text) } catch (e: JSONException) {
            throw IOException("JSON 无效，更新内容的文字需要使用双引号", e)
        }
        val item = array.optJSONObject(0) ?: throw IOException("更新信息必须是非空 JSON 数组")
        val message = item.optString("新版本更新内容", "").take(4000)
        val list = item.optJSONArray("channels") ?: throw IOException("缺少 channels 列表")
        val channels = (0 until list.length()).mapNotNull { i ->
            val element = list.optJSONObject(i) ?: return@mapNotNull null
            val name = element.optString("name", "").trim().take(80)
            val url = element.optString("url", "").trim()
            if (name.isNotBlank() && SafeNet.validHttps(url))
                UpdateChannel(name, url) else null
        }.distinctBy { it.url }.take(24)
        if (channels.isEmpty()) throw IOException("没有有效的 HTTPS 下载地址")
        val checksum = item.optString("sha256", "").trim().lowercase()
            .takeIf { it.matches(Regex("[a-f0-9]{64}")) }
        if (item.optString("sha256").isNotBlank() && checksum == null &&
            item.optString("sha256") != "可选") throw IOException("sha256 必须是 64 位十六进制字符串")
        return UpdateRelease(message.ifBlank { "新版本已发布，请下载安装。" }, channels, checksum)
    }

    private fun filename(version: String): String =
        "NailongMusic-v${version.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk"

    private fun findExisting(version: String, sha: String?): Uri? {
        val resolver = context.contentResolver
        val cols = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.RELATIVE_PATH)
        resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cols,
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(filename(version), FOLDER), null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0))
                try {
                    if (verifyExistingUri(uri, version, sha)) return uri
                } catch (_: Exception) { /* invalid old download; ignore */ }
            }
        }
        return null
    }

    /** Never offer a stale or renamed file as the expected release. Validate its whole APK. */
    private fun verifyExistingUri(uri: Uri, version: String, sha: String?): Boolean {
        val temp = File.createTempFile("nailong_verify_", ".apk", context.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var bytes = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        bytes += count
                        if (bytes > MAX_APK_BYTES) return false
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            } ?: return false
            if (bytes < 1024) return false
            if (sha != null && digest.digest().joinToString("") { "%02x".format(it) } != sha) return false
            return isValidReleaseApk(temp, version)
        } finally { temp.delete() }
    }

    private fun isValidReleaseApk(apk: File, version: String): Boolean {
        FileInputStream(apk).use { stream ->
            val magic = ByteArray(4)
            if (stream.read(magic) != 4 || !magic.contentEquals(byteArrayOf(0x50, 0x4b, 0x03, 0x04))) return false
        }
        val info = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0) ?: return false
        val installed = context.packageManager.getPackageInfo(context.packageName, 0)
        return info.packageName == context.packageName && info.versionName == version &&
            info.longVersionCode > installed.longVersionCode
    }

    private fun downloadVerified(url: String, version: String, sha: String?, onProgress: (Int) -> Unit): Uri {
        val staging = File.createTempFile("nailong_update_", ".apk", context.cacheDir)
        var conn: HttpURLConnection? = null
        try {
            conn = SafeNet.connect(url)
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            if (total > MAX_APK_BYTES) throw IOException("安装包超过 500 MiB")
            val digest = MessageDigest.getInstance("SHA-256")
            var count = 0L
            conn.inputStream.use { input ->
                staging.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        // User input wins over discretionary update downloading.
                        InteractionNetworkGate.awaitIdleOnWorker()
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        if (count > MAX_APK_BYTES) throw IOException("安装包超过 500 MiB")
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        if (total > 0) onProgress(((count * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            }
            if (count < 1024) throw IOException("下载内容不是有效 APK")
            FileInputStream(staging).use { stream ->
                val magic = ByteArray(4)
                if (stream.read(magic) != 4 || !magic.contentEquals(byteArrayOf(0x50, 0x4b, 0x03, 0x04)))
                    throw IOException("服务器返回的不是 APK 文件")
            }
            if (sha != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (actual != sha) throw IOException("APK SHA-256 校验失败，已拒绝安装")
            }
            if (!isValidReleaseApk(staging, version))
                throw IOException("安装包包名、版本号或版本代码错误；请确认新版 APK 的 versionCode 大于已安装版本")

            // Android 13+ scoped storage: user-visible Downloads, no unsafe root/su attempts.
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename(version))
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.Downloads.RELATIVE_PATH, FOLDER)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("无法创建系统下载文件")
            try {
                resolver.openOutputStream(uri, "w")?.use { output -> staging.inputStream().use { it.copyTo(output) } }
                    ?: throw IOException("无法写入系统下载目录")
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri
        } finally {
            conn?.disconnect()
            staging.delete()
        }
    }

    fun refreshInstallStatus() {
        if (!busy && downloaded != null) UpdateInstallStatusReceiver.message(context).takeIf { it.isNotBlank() }?.let { status = it }
    }

    fun continueInstallConfirmation(): Boolean = UpdateInstallStatusReceiver.confirm(context)

    /** Default path streams a verified content:// APK into a PackageInstaller Session. */
    suspend fun openInstaller(otherApps: Boolean = false): Boolean {
        val uri = downloaded ?: return false
        return try {
            if (!otherApps && !context.packageManager.canRequestPackageInstalls()) {
                status = "请先在系统设置中允许NLmusic安装未知来源应用，返回后点击「立即打开安装包」。"
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                return false
            }
            if (!otherApps) {
                if (busy) return false
                if (UpdateInstallStatusReceiver.hasActiveSession(context)) {
                    status = UpdateInstallStatusReceiver.message(context)
                    UpdateInstallStatusReceiver.confirm(context)
                    return true
                }
                busy = true
                try {
                    UpdateInstallStatusReceiver.clear(context)
                    withContext(Dispatchers.IO) { UpdateInstallSession.submit(context, uri) }
                    status = UpdateInstallStatusReceiver.message(context).ifBlank { "安装会话已提交" }
                    return true
                } finally { busy = false }
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = android.content.ClipData.newUri(context.contentResolver, "NLmusic更新包", uri)
            }
            context.startActivity(if (otherApps) Intent.createChooser(intent, "选择打开安装包的应用").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else intent)
            true
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) {
            status = "安装包位于 ${FOLDER}，无法自动打开：${e.message?.take(90)}；可尝试其他应用打开。"
            false
        }
    }
}

/** Bounded HTTPS transport for official endpoints, with redirect and URL validation.
 * Third-party script and media DNS restrictions are enforced by SourceTransport. */
internal object SafeNet {
    /** The official Nailong API is reached directly even when Android's global VPN/proxy is on.
     * Other providers keep the system's normal routing and proxy behavior. */
    internal fun openConnection(url: String): HttpURLConnection {
        val parsed = URL(url)
        val host = parsed.host.lowercase()
        val connection = if (host == "www.nailong.link" || host == "nailong.link")
            parsed.openConnection(Proxy.NO_PROXY)
        else parsed.openConnection()
        return connection as? HttpURLConnection ?: throw IOException("不支持的网络连接类型")
    }

    fun validHttps(value: String): Boolean = try {
        val uri = Uri.parse(value)
        uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null &&
            uri.port in -1..65535 && value.length < 4096 &&
            !uri.host.orEmpty().equals("localhost", true) &&
            !uri.host.orEmpty().endsWith(".local", true) &&
            !uri.host.orEmpty().matches(Regex("[0-9.]+")) &&
            !uri.host.orEmpty().contains(":")
    } catch (_: Exception) { false }

    /** LX UserApi v2 allows HTTP audio CDNs. Reject local hosts just like HTTPS URLs,
     * but never change a signed HTTP URL into HTTPS (that breaks its CDN signature).
     * This is for music transport only; updates and source scripts remain HTTPS-only. */
    fun normalizeAudio(value: String): String? = SourceUrlPolicy.normalize(value)
    fun validAudio(value: String): Boolean =
        (value.startsWith("http://", true) || value.startsWith("https://", true)) && normalizeAudio(value) != null

    @Volatile internal var protectionEnabled = false
        private set
    internal fun configureProtection(enabled: Boolean) { protectionEnabled = enabled }

    /** Fixed HTTPS endpoints and user-selected proxies retain normal TLS validation.
     * Untrusted source traffic uses SourceTransport's connection-time DNS policy. */
    internal fun requirePublicHost(value: String) {
        if (!validAudio(value)) throw IOException("无效 HTTP/HTTPS 地址")
    }

    fun connect(url: String, connectTimeoutMs: Int = 12_000, readTimeoutMs: Int = 30_000): HttpURLConnection {
        if (!validHttps(url)) throw IOException("仅支持可信 HTTPS 公网地址")
        InteractionNetworkGate.awaitIdleOnWorker()
        var target = url
        repeat(5) {
            requirePublicHost(target)
            val conn = openConnection(target).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "NailongMusic/1.0 (Android)")
            }
            val code = try {
                conn.responseCode
            } catch (error: IOException) {
                conn.disconnect()
                throw error
            }
            if (code !in 301..303 && code !in 307..308) return conn
            try {
                val location = conn.getHeaderField("Location") ?: throw IOException("缺少跳转地址")
                target = URL(URL(target), location).toString()
            } finally {
                conn.disconnect()
            }
            if (!validHttps(target)) throw IOException("不允许非 HTTPS 重定向")
        }
        throw IOException("重定向次数过多")
    }

    fun read(url: String, limit: Int): ByteArray {
        val conn = connect(url)
        return try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val bytes = conn.inputStream.use { InteractionNetworkGate.readLimited(it, limit) }
            if (bytes.size > limit) throw IOException("响应文件过大")
            bytes
        } finally { conn.disconnect() }
    }
}
