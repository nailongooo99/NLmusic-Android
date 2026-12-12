package com.apple.android.music

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** On-demand official assets with the exact pinned MD5s from CurrentMusicX.
 * Never send account cookies to CDN endpoints; never load an unchecked library.
 */
internal object OfficialEffectCache {
    private val lock = Mutex()
    private val http = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS).build()
    const val DTS_LICENSE = "c35f04a6419530c9b727ea7de0d4daa8.lic"
    private const val DTS_MD5 = "c35f04a6419530c9b727ea7de0d4daa8"
    private const val MNN_ARCHIVE_MD5 = "a108d06c3fbaf8d687c9cf64619e0dc0"
    private const val MNN_MD5 = "70dc92cad0405acc252427bb44a08b6b"
    private const val LIMIT = 32L * 1024 * 1024
    const val DTS_ENGINE = "c3ef2115c4229eb4dc8c6b76b55bd7c5.so"
    const val PLUS_MODEL = "09b291e3fc3f929df4bef78096f4b5e0.zip"
    private const val MODEL_LIMIT = 128L * 1024 * 1024
    private const val PRESET_LIMIT = 8L * 1024 * 1024
    private const val PRESET_TTL = 24L * 60 * 60_000
    private const val PRESET_CACHE_BYTES = 64L * 1024 * 1024

    private fun safeUrl(raw: String): okhttp3.HttpUrl? {
        val parsed = raw.toHttpUrlOrNull() ?: return null
        val host = parsed.host
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            !EffectIntegrityPolicy.allowedHost(host)) return null
        // The reference occasionally returns a legacy HTTP CDN URL. Upgrade
        // only its standard port to HTTPS; never send a cleartext request.
        if (parsed.isHttps && parsed.port == 443) return parsed
        if (parsed.scheme == "http" && parsed.port == 80)
            return parsed.newBuilder().scheme("https").port(443).build()
        return null
    }

    private fun sha256(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun digest(file: File, algorithm: String): String {
        val md = MessageDigest.getInstance(algorithm)
        file.inputStream().use { input ->
            val buffer = ByteArray(32768)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    fun verified(file: File, expected: String, limit: Long): Boolean =
        EffectIntegrityPolicy.verify(file,expected,limit)

    private suspend fun openAsset(raw: okhttp3.HttpUrl): okhttp3.Response {
        var url=raw
        repeat(4) { hop ->
            currentCoroutineContext().ensureActive()
            val response=http.newCall(Request.Builder().url(url).build()).execute()
            if(response.code !in setOf(301,302,303,307,308))return response
            val next=response.header("Location")?.let(url::resolve)?.toString()?.let(::safeUrl)
            response.close()
            if(hop==3 || next==null)throw IOException("官方资源重定向不在授权域名清单内")
            url=next
        }
        throw IOException("官方资源重定向次数过多")
    }

    private suspend fun download(url: String, target: File, expected: String?, limit: Long = LIMIT,
                                 validate: ((File) -> Unit)? = null) {
        val parsed = safeUrl(url) ?: throw IOException("官方音效地址不在 HTTPS 域名清单内")
        val temp = File(target.parentFile, "${target.name}.${System.nanoTime()}.part")
        try {
            currentCoroutineContext().ensureActive()
            // No cookies or account headers; every redirect is separately vetted.
            openAsset(parsed).use { response ->
                if (!response.isSuccessful) throw IOException("官方音效组件 HTTP ${response.code}")
                val body = response.body ?: throw IOException("官方音效资源为空")
                require(body.contentLength() <= limit) { "音效组件过大" }
                var total = 0L
                body.byteStream().use { input ->
                    temp.outputStream().use { out ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer); if (n < 0) break
                            total += n; require(total <= limit) { "音效组件超出大小限制" }
                            out.write(buffer, 0, n)
                        }
                        out.fd.sync()
                    }
                }
            }
            require(temp.length() in 1..limit)
            if (expected != null) {
                val algorithm = if (expected.length == 64) "SHA-256" else "MD5"
                require(digest(temp, algorithm).equals(expected, true)) { "官方音效组件哈希校验失败" }
            }
            validate?.invoke(temp)
            currentCoroutineContext().ensureActive()
            require(temp.setReadOnly()) { "无法保护音效组件" }
            // Same filesystem atomic rename. Never discard a valid old file first.
            check(temp.renameTo(target)) { "无法保存音效组件" }
        } finally { temp.delete() }
    }

    suspend fun pinnedComponent(dir: File, session: String, name: String): File = withContext(Dispatchers.IO) {
        lock.withLock {
            val limit = when (name) {
                DTS_ENGINE -> LIMIT
                PLUS_MODEL -> MODEL_LIMIT
                else -> throw IOException("未列入官方组件清单")
            }
            val expected = name.substringBefore('.')
            val target = File(dir, name)
            if (verified(target, expected, limit)) return@withLock target
            val urls = KugouAccountAdapter.effectAssetUrls(session, name)
            for (url in urls) {
                currentCoroutineContext().ensureActive()
                try {
                    download(url, target, expected, limit)
                    RuntimeLog.event("audiofx.cache", "pinned asset verified name=$name")
                    return@withLock target
                } catch (c: CancellationException) { throw c }
                catch (e: Exception) { RuntimeLog.error("audiofx.cache", "pinned download failed name=$name", e) }
            }
            throw IOException("官方组件下载或哈希校验失败")
        }
    }

    /** Catalog data only, never a native library. If the service supplies a digest,
     * check it before publication; otherwise store a local SHA-256 integrity seal.
     * A local seal detects corruption, but is not a publisher signature. */
    suspend fun catalogPreset(dir: File, urls: List<String>, expected: String?, identity: String, validate: (File) -> Unit): File =
        withContext(Dispatchers.IO) {
            lock.withLock {
                require(expected == null || expected.matches(Regex("[a-fA-F0-9]{32}|[a-fA-F0-9]{64}")))
                val cacheDir = File(dir, "catalog-v1").apply { mkdirs() }
                for (raw in urls.distinct()) {
                    val url = safeUrl(raw) ?: continue
                    val key = sha256("${url.host}${url.encodedPath}|$identity|${expected.orEmpty()}")
                    val target = File(cacheDir, "$key.data")
                    val seal = File(cacheDir, "$key.sha256")
                    val valid = runCatching {
                        target.isFile && target.length() in 1..PRESET_LIMIT && seal.isFile &&
                            System.currentTimeMillis() - target.lastModified() in 0..PRESET_TTL &&
                            seal.length() == 64L && digest(target, "SHA-256") == seal.readText() &&
                            (expected == null || digest(target, if (expected.length == 64) "SHA-256" else "MD5").equals(expected, true))
                    }.getOrDefault(false)
                    if (valid && runCatching { validate(target) }.isSuccess) return@withLock target
                    try {
                        download(url.toString(), target, expected, PRESET_LIMIT, validate)
                        val atomic = android.util.AtomicFile(seal)
                        val out = atomic.startWrite()
                        try {
                            out.write(digest(target, "SHA-256").toByteArray(Charsets.UTF_8))
                            atomic.finishWrite(out)
                        } catch (e: Exception) { atomic.failWrite(out); throw e }
                        prunePresets(cacheDir, target)
                        return@withLock target
                    } catch (c: CancellationException) { throw c }
                    catch (e: Exception) { RuntimeLog.error("audiofx.cache", "catalog preset download failed", e) }
                }
                throw IOException("官方音效配置暂不可用")
            }
        }

    private fun prunePresets(dir: File, keep: File) {
        val files = dir.listFiles().orEmpty().filter { it.name.endsWith(".data") }.sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= PRESET_CACHE_BYTES) break
            if (file == keep) continue
            val size = file.length()
            if (file.delete()) {
                total -= size
                File(dir, file.name.removeSuffix(".data") + ".sha256").delete()
            }
        }
    }

    suspend fun dtsLicense(dir: File): File = withContext(Dispatchers.IO) {
        lock.withLock {
            val target = File(dir, DTS_LICENSE)
            if (!verified(target, DTS_MD5, LIMIT))
                download("https://soundbssdlbig.cloud.kugou.com/$DTS_LICENSE", target, DTS_MD5)
            target
        }
    }

    suspend fun mnnLibrary(dir: File): File = withContext(Dispatchers.IO) {
        lock.withLock {
            val target = File(dir, "libMNN_dl.so")
            if (verified(target, MNN_MD5, LIMIT)) return@withLock target
            val archive = File(dir, "mnn-$MNN_ARCHIVE_MD5.zip")
            if (!verified(archive, MNN_ARCHIVE_MD5, LIMIT))
                download("https://webfile.yun.kugou.com/$MNN_ARCHIVE_MD5.zip", archive, MNN_ARCHIVE_MD5)
            val temp = File(dir, "mnn-${System.nanoTime()}.part")
            try {
                ZipInputStream(archive.inputStream()).use { zip ->
                    var entries = 0
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val e = zip.nextEntry ?: break
                        require(++entries <= 128)
                        if (!e.isDirectory && File(e.name).name == target.name) {
                            temp.outputStream().use { out ->
                                val buf = ByteArray(32768); var total = 0L
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = zip.read(buf); if (n < 0) break
                                    total += n; require(total <= LIMIT)
                                    out.write(buf, 0, n)
                                }
                                out.fd.sync()
                            }
                            break
                        }
                        // Bound skipped entries as well, even though archive is pinned.
                        var skipped=0L
                        val scratch=ByteArray(8192)
                        while(true){
                            currentCoroutineContext().ensureActive()
                            val count=zip.read(scratch);if(count<0)break
                            skipped+=count;require(skipped<=LIMIT)
                        }
                        zip.closeEntry()
                    }
                }
                require(verified(temp, MNN_MD5, LIMIT)) { "推理库哈希校验失败" }
                require(temp.setReadOnly())
                check(temp.renameTo(target))
                target
            } finally { temp.delete() }
        }
    }
}
