package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** LX local custom-source import. Copy only the chosen document into private storage.
 * The same restricted LX bridge, network policy and timeouts apply to both source types. */
internal object LocalSourceScripts {
    private const val LIMIT = 1024 * 1024
    private val pattern = Regex("local-lx:([0-9a-f]{64})")
    fun isLocal(value: String) = pattern.matches(value)
    private fun file(context: Context, key: String): File {
        val hash = pattern.matchEntire(key)?.groupValues?.get(1) ?: throw IOException("本地音源编号无效")
        return File(File(context.filesDir, "lx-local-sources"), "$hash.js")
    }
    data class Imported(val key: String, val label: String)
    suspend fun importFile(context: Context, uri: Uri): Imported = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
        require(name.endsWith(".js", ignoreCase = true)) { "请选择 .js 音源文件" }
        val bytes = resolver.openInputStream(uri)?.use { it.readNBytes(LIMIT + 1) }
            ?: throw IOException("无法读取文件")
        require(bytes.isNotEmpty() && bytes.size <= LIMIT) { "音源文件为空或超过 1 MiB" }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it.toInt() and 255)
        }
        val key = "local-lx:$hash"
        val dest = file(context, key)
        dest.parentFile?.mkdirs()
        if (!dest.exists()) {
            val temp = File.createTempFile("import-", ".js", dest.parentFile)
            try {
                temp.writeBytes(bytes)
                if (!temp.renameTo(dest) && !dest.exists()) throw IOException("保存音源失败")
            } finally { temp.delete() }
        }
        Imported(key, scriptInfo(bytes.toString(Charsets.UTF_8)).optString("name").ifBlank { name }.take(120))
    }
    fun read(context: Context, key: String): ByteArray = file(context, key).inputStream().use {
        it.readNBytes(LIMIT + 1).also { data -> require(data.isNotEmpty() && data.size <= LIMIT) }
    }
    fun remove(context: Context, key: String) { if (isLocal(key)) file(context, key).delete() }
    /** LX / Pride script header fields, without executing the selected file at import. */
    fun scriptInfo(script: String): org.json.JSONObject {
        val info = org.json.JSONObject()
        val header = script.trimStart('\uFEFF', ' ', '\r', '\n', '\t')
            .takeIf { it.startsWith("/*") }?.substringBefore("*/").orEmpty().take(8192)
        val fields = setOf("name", "description", "version", "author", "homepage")
        val tag = Regex("(?m)^\\s*\\*?\\s*@([a-zA-Z]+)\\s+([^\\r\\n]+)")
        tag.findAll(header).forEach {
            val field = it.groupValues[1]
            if (field in fields) info.put(field, it.groupValues[2].trim().take(512))
        }
        return info
    }
}
