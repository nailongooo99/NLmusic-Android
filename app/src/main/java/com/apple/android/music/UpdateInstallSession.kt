package com.apple.android.music

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Called on IO after the downloaded APK passed the existing package/version/hash checks. */
internal object UpdateInstallSession {
    suspend fun submit(context: Context, uri: Uri): Int {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
                if (descriptor.length > 0) setSize(descriptor.length)
            }
        }
        val id = installer.createSession(params)
        var submitted = false
        try {
            installer.openSession(id).use { session ->
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("无法打开安装包")
                input.use { source ->
                    session.openWrite("base.apk", 0L, -1L).use { destination ->
                        val bytes = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = source.read(bytes)
                            if (n < 0) break
                            total += n
                            if (total > 500L * 1024 * 1024) throw IOException("安装包超过大小限制")
                            destination.write(bytes, 0, n)
                        }
                        if (total < 1024) throw IOException("安装包为空或无效")
                        session.fsync(destination)
                    }
                }
                val callback = Intent(context, UpdateInstallStatusReceiver::class.java)
                    .setAction(UpdateInstallStatusReceiver.ACTION)
                val sender = PendingIntent.getBroadcast(context, id, callback,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender
                UpdateInstallStatusReceiver.record(context, "已提交 Android 安装会话，等待系统处理", id)
                session.commit(sender)
                submitted = true
            }
            return id
        } finally {
            if (!submitted) runCatching { installer.abandonSession(id) }
        }
    }
}
