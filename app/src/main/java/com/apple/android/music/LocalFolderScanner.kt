package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** CurrentMusicX LocalFolderScanner: traverse only the user-granted SAF tree. */
internal suspend fun scanLocalFolder(context: Context, tree: Uri): List<MusicTrack> = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val root = DocumentsContract.getTreeDocumentId(tree)
    val pending = ArrayDeque<String>().apply { add(root) }
    val seen = mutableSetOf(root)
    val songs = mutableListOf<MusicTrack>()
    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
    val extensions = setOf("mp3", "flac", "aac", "m4a", "ogg", "opus", "wav", "aiff", "aif", "ape", "amr")
    while (pending.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, pending.removeFirst())
        val documents = resolver.query(children, columns, null, null, null)?.use { cursor ->
            val rows = mutableListOf<Triple<String, String, String>>()
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val id = cursor.getString(0) ?: continue
                rows += Triple(id, cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty())
            }
            check(!cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING, false)) { "文件夹仍在加载，请重试" }
            rows
        } ?: error("无法读取所选文件夹")
        // Close the provider cursor before asking the metadata reader to open each file.
        val lyricSiblings = documents.filter { (_, name, _) -> name.endsWith(".lrc", ignoreCase = true) }
            .associateBy { (_, name, _) -> name.lowercase(java.util.Locale.ROOT) }
        for ((id, name, mime) in documents) {
            currentCoroutineContext().ensureActive()
            if (!seen.add(id)) continue
            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                pending.add(id)
                continue
            }
            if (!mime.startsWith("audio/") && name.substringAfterLast('.', "").lowercase() !in extensions) continue
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            val sibling = lyricSiblings[(name.substringBeforeLast('.') + ".lrc").lowercase(java.util.Locale.ROOT)]
                ?.let { (siblingId, _, _) -> DocumentsContract.buildDocumentUriUsingTree(tree, siblingId) }
            require(songs.size < 10_000) { "本地音乐歌单最多保存 10000 首，请分批选择文件夹" }
            songs += LocalAudioMetadata.readTrack(context, uri, name, sibling)
        }
    }
    songs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
}
