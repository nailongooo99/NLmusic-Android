package com.apple.android.music

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.util.UUID

internal data class BackupVersion(val name: String, val uri: Uri) {
    val timestamp: Long get() = BackupVersionPolicy.time(name)
}
internal data class BackupRestoreCandidate(val name: String, val bytes: ByteArray, val backup: LibraryBackup)

/** The caller serializes operations and runs them on IO. Each snapshot is a
 * new document. A power loss may leave a partial document, but never truncates
 * the preceding version. The filename binds the complete payload digest. */
internal class BackupTreeStore(context: Context, val tree: Uri?) {
    private val resolver = context.contentResolver
    private val rootId = tree?.let(DocumentsContract::getTreeDocumentId)
    private val parent = tree?.let { DocumentsContract.buildDocumentUriUsingTree(it, requireNotNull(rootId)) }
    private val downloads = android.provider.MediaStore.Downloads.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val relative = "Download/NLmusic备份/"
    fun hasGrant(): Boolean = tree == null || resolver.persistedUriPermissions.any {
        it.uri == tree && it.isReadPermission && it.isWritePermission
    }
    fun versions(): List<BackupVersion> {
        check(hasGrant()) { "备份目录授权已失效，请重新授权" }
        if (tree == null) {
            val rows = mutableListOf<BackupVersion>()
            val cursor = resolver.query(downloads,
                arrayOf(android.provider.MediaStore.Downloads._ID, android.provider.MediaStore.Downloads.DISPLAY_NAME),
                "${android.provider.MediaStore.Downloads.RELATIVE_PATH} = ? AND ${android.provider.MediaStore.Downloads.IS_PENDING} = 0",
                arrayOf(relative), null) ?: error("无法读取默认备份目录")
            cursor.use {
                while (it.moveToNext()) {
                    val name = it.getString(1) ?: continue
                    if (BackupVersionPolicy.isVersion(name)) rows += BackupVersion(name,
                        android.content.ContentUris.withAppendedId(downloads, it.getLong(0)))
                }
            }
            return rows.sortedWith(compareByDescending<BackupVersion> { it.timestamp }.thenByDescending { it.name })
        }
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, requireNotNull(rootId))
        val result = mutableListOf<BackupVersion>()
        val cursor = resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE), null, null, null) ?: error("无法读取备份目录")
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                val name = it.getString(1) ?: continue
                if (it.getString(2) == Document.MIME_TYPE_DIR || !BackupVersionPolicy.isVersion(name)) continue
                result += BackupVersion(name, DocumentsContract.buildDocumentUriUsingTree(tree, id))
            }
        }
        return result.sortedWith(compareByDescending<BackupVersion> { it.timestamp }.thenByDescending { it.name })
    }
    fun read(version: BackupVersion): BackupRestoreCandidate {
        require(BackupVersionPolicy.isVersion(version.name)) { "备份版本名称无效" }
        val bytes = readBytes(version.uri)
        require(BackupVersionPolicy.matches(version.name, bytes)) {
            "版本文件不完整或已损坏，请选择其他历史版本"
        }
        return BackupRestoreCandidate(version.name, bytes, BackupCodec.decode(bytes.toString(Charsets.UTF_8)))
    }
    private fun readBytes(uri: Uri): ByteArray = resolver.openInputStream(uri)?.use {
        it.readNBytes(BackupCodec.MAX_BYTES + 1)
    }?.also { require(it.size in 1..BackupCodec.MAX_BYTES) { "备份为空或超过 32 MiB" } }
        ?: error("无法读取备份文件")

    fun save(bytes: ByteArray, lineage: String): BackupVersion {
        require(bytes.size in 1..BackupCodec.MAX_BYTES) { "备份为空或超过 32 MiB" }
        val digest = BackupVersionPolicy.sha256(bytes)
        val name = BackupVersionPolicy.name(System.currentTimeMillis(), lineage, digest,
            UUID.randomUUID().toString().replace("-", "").take(8))
        val uri = if (tree == null) resolver.insert(downloads, android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json")
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, relative)
            put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
        }) ?: error("无法创建默认备份文件")
        else DocumentsContract.createDocument(resolver, requireNotNull(parent), "application/json", name)
            ?: error("无法创建备份文件")
        try {
            // SAF providers may not expose a local file descriptor (e.g. cloud).
            // Closing the stream followed by full readback is the commit criterion.
            resolver.openOutputStream(uri, "w")?.use { it.write(bytes); it.flush() }
                ?: error("无法写入备份文件")
            require(BackupVersionPolicy.sha256(readBytes(uri)) == digest) { "备份写入校验失败" }
            if (tree == null) check(resolver.update(uri, android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
            }, null, null) == 1) { "默认备份发布失败" }
            val version = versions().firstOrNull { it.name == name &&
                (if (tree == null) it.uri == uri else DocumentsContract.getDocumentId(it.uri) == DocumentsContract.getDocumentId(uri)) }
                ?: error("文件提供程序未保留备份名称")
            require(BackupVersionPolicy.sha256(readBytes(uri)) == digest) { "备份写入校验失败" }
            return version
        } catch (e: Exception) {
            runCatching { if (tree == null) resolver.delete(uri, null, null) else DocumentsContract.deleteDocument(resolver, uri) }
            throw e
        }
    }

    fun prune(lineage: String, committed: BackupVersion) {
        val listed = versions()
        // Do not prune on a failed write, or if the new version disappeared.
        if (listed.none { it == committed }) return
        val remove = BackupVersionPolicy.prune(listed.map { it.name }, lineage).toSet()
        // At least one *other* verified retained version must exist before any removal.
        val anotherGood = listed.asSequence().filter { it != committed && it.name !in remove &&
            BackupVersionPolicy.lineage(it.name) == lineage }.take(12).any {
            runCatching { read(it); true }.getOrDefault(false)
        }
        if (!anotherGood) return
        for (version in listed) if (version.name in remove && version != committed) {
            runCatching { if (tree == null) resolver.delete(version.uri, null, null) else DocumentsContract.deleteDocument(resolver, version.uri) }
        }
    }

    companion object {
        const val DEFAULT_PATH = "/storage/emulated/0/Download/NLmusic备份/"
        fun importDocument(context: Context, uri: Uri): BackupRestoreCandidate {
            val resolver = context.contentResolver
            val name = runCatching {
                resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull().orEmpty()
            val bytes = resolver.openInputStream(uri)?.use { it.readNBytes(BackupCodec.MAX_BYTES + 1) }
                ?: error("无法读取备份文件")
            require(bytes.size in 1..BackupCodec.MAX_BYTES) { "备份为空或超过 32 MiB" }
            if (BackupVersionPolicy.isVersion(name)) require(BackupVersionPolicy.matches(name, bytes)) {
                "版本文件不完整或已损坏"
            }
            return BackupRestoreCandidate(name.ifBlank { "导入文件" }, bytes, BackupCodec.decode(bytes.toString(Charsets.UTF_8)))
        }
        fun pickerIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/NLmusic备份"))
        }
        fun label(tree: Uri): String {
            val id = DocumentsContract.getTreeDocumentId(tree)
            return if (tree.authority == "com.android.externalstorage.documents" && id.startsWith("primary:"))
                "/storage/emulated/0/" + id.substringAfter(':') else id
        }
    }
}
