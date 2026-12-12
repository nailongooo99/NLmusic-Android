package com.apple.android.music

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast

/** Explicit non-exported callback; system may request confirmation even for self updates. */
class UpdateInstallStatusReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION = "com.apple.android.music.UPDATE_INSTALL_STATUS"
        private const val PREFS = "nlmusic_install_session_v1"
        @Volatile private var confirmation: Intent? = null
        internal fun record(context: Context, message: String, id: Int) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("message", message).putInt("id", id).apply()
        }
        internal fun message(context: Context): String =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("message", "").orEmpty()
        internal fun hasActiveSession(context: Context): Boolean = runCatching {
            val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("id", -1)
            id >= 0 && context.packageManager.packageInstaller.getSessionInfo(id) != null
        }.getOrDefault(false)
        internal fun clear(context: Context) {
            confirmation = null
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }
        internal fun confirm(context: Context): Boolean {
            val pending = confirmation ?: return false
            return runCatching {
                context.startActivity(Intent(pending).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val text = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                if (confirmation != null) {
                    // The system remains in charge. If background launch is blocked,
                    // the update page offers an explicit confirmation button.
                    if (MusicRuntime.isForeground) confirm(context)
                    "系统要求确认安装，请在更新页点击继续确认"
                } else "系统未返回确认界面，请重新提交安装"
            }
            PackageInstaller.STATUS_SUCCESS -> { confirmation = null; "更新已安装" }
            PackageInstaller.STATUS_FAILURE_BLOCKED -> { confirmation = null; "系统阻止安装，请检查未知应用安装权限" }
            PackageInstaller.STATUS_FAILURE_ABORTED -> { confirmation = null; "安装已取消" }
            PackageInstaller.STATUS_FAILURE_INVALID -> { confirmation = null; "安装包无效" }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> { confirmation = null; "安装包或签名与已安装应用冲突" }
            PackageInstaller.STATUS_FAILURE_STORAGE -> { confirmation = null; "存储空间不足" }
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> { confirmation = null; "系统或设备不兼容" }
            else -> { confirmation = null; "安装失败（状态 $status）" }
        }
        record(context, text, id)
        RuntimeLog.event("update.install", "session=$id status=$status")
        if (status != PackageInstaller.STATUS_SUCCESS) Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
}
