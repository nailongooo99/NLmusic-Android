package com.apple.android.music

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec

/** Main-thread UI requests only. Keep the worker's retry, authorization and I/O paths unchanged. */
internal object DownloadConfirmations {
    private data class Request(
        val title: String, val message: String, val accountRevision: Long,
        val execute: (android.content.Context) -> Unit
    )
    private var pending by mutableStateOf<Request?>(null)

    private fun ask(title: String, message: String, execute: (android.content.Context) -> Unit) {
        if (pending != null || !MusicRuntime.isForeground) return
        pending = Request(title, message, MusicAccountVault.sessionRevision, execute)
    }

    fun song(song: MusicTrack, settings: DownloadPreferences) {
        if (!SongDownloads.canDownload(song) || SongDownloads.task(song)?.active == true) return
        val captured = settings.copy()
        ask("确认下载歌曲", "${song.title} · ${song.artist.ifBlank { "未知歌手" }}\n下载音质：${captured.quality.label}\n确认后才会创建下载任务。") { context ->
            SongDownloads.start(context, song, captured)
        }
    }

    fun batch(songs: List<MusicTrack>, settings: DownloadPreferences, onConfirmed: (Int) -> Unit) {
        val selected = songs.distinctBy(SongDownloads::key).filter {
            SongDownloads.canDownload(it) && SongDownloads.task(it)?.active != true &&
                SongDownloads.task(it)?.status != DownloadStatus.COMPLETED
        }
        if (selected.isEmpty()) return
        val captured = settings.copy()
        ask("确认批量下载", "将下载 ${selected.size} 首歌曲。\n下载音质：${captured.quality.label}\n实际加入数量以任务状态为准。") { context ->
            onConfirmed(SongDownloads.startBatch(context, selected, captured))
        }
    }

    fun retry(id: String) {
        val task = SongDownloads.tasks[id] ?: return
        if (task.status !in setOf(DownloadStatus.INTERRUPTED, DownloadStatus.ERROR, DownloadStatus.CANCELLED)) return
        ask("确认重试下载", "${task.title}\n下载音质：${task.quality.label}\n将重新获取已授权音源。") { context ->
            SongDownloads.retry(context, id)
        }
    }

    fun cancel() { pending = null }

    @Composable
    fun Host(user: UserData) {
        val request = pending ?: return
        val context = LocalContext.current.applicationContext
        AppAlertDialog(onDismissRequest = {
            if (pending === request) cancel()
        }, title = request.title, message = request.message,
            buttons = listOf(
                GlasmioAlertButtonSpec("取消", { if (pending === request) cancel() }, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec("确认下载", {
                    // Consume before starting a task; repeated taps cannot execute twice.
                    if (pending === request) {
                        cancel()
                        if (request.accountRevision != MusicAccountVault.sessionRevision ||
                            !MusicRuntime.isForeground || user.backupRestoring || user.globalBackup.restoring) {
                            Toast.makeText(context, "当前账号或应用状态已变化，请重新确认下载", Toast.LENGTH_SHORT).show()
                        } else request.execute(context)
                    }
                })
            ))
    }
}
