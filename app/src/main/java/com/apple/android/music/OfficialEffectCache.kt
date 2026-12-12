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
import okhttp3.HttpUrl.Companion.toHttpUrl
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

    fun verified(file: File, expected: String, limit: Long): Boolean = runCatching {
        if (!file.isFile || file.length() !in 1..limit) return@runCatching false
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(32768)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }.equals(expected, true)
    }.getOrDefault(false)

    private suspend fun download(url: String, target: File, expected: String) {
        val parsed = url.toHttpUrl()
        require(parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty() &&
            (parsed.host == "kugou.com" || parsed.host.endsWith(".kugou.com")))
        val temp = File(target.parentFile, "${target.name}.${System.nanoTime()}.part")
        try {
            http.newCall(Request.Builder().url(parsed).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("官方音效组件 HTTP ${response.code}")
                val body = response.body ?: throw IOException("官方音效资源为空")
                require(body.contentLength() <= LIMIT) { "音效组件过大" }
                var total = 0L
                body.byteStream().use { input ->
                    temp.outputStream().use { out ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer); if (n < 0) break
                            total += n; require(total <= LIMIT)
                            out.write(buffer, 0, n)
                        }
                        out.fd.sync()
                    }
                }
            }
            require(verified(temp, expected, LIMIT)) { "官方音效组件哈希校验失败" }
            require(temp.setReadOnly()) { "无法保护音效组件" }
            check(temp.renameTo(target)) { "无法保存音效组件" }
        } finally { temp.delete() }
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
