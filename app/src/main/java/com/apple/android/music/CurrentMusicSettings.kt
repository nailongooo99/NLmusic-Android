package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The service's own credentials are isolated from the music-platform account vault. */
@Composable
internal fun CurrentMusicSettings() {
    val context = LocalContext.current.applicationContext
    val view by CurrentMusicAccess.view.collectAsState()
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    LaunchedEffect(context) { CurrentMusicAccess.initialize(context) }
    fun action(block: suspend () -> Unit) {
        if (busy) return
        busy = true; notice = ""
        scope.launch {
            try { block() }
            catch (c: CancellationException) { throw c }
            catch (_: Exception) { notice = "Current 服务操作失败，请检查网络或登录状态" }
            finally { busy = false }
        }
    }
    AppGroupedList {
        AppListRow("Current 服务器账号", detail = if (!view.ready) "加载中" else view.label.ifBlank { "未登录" },
            subtitle = "用于授权酷狗概念版音源及听歌状态", showTopSeparator = false,
            onClick = { if (!busy) open = true })
        AppSwitchPreference(title = { Text("Current 酷狗概念版音源") }, checked = view.kugou,
            description = if (view.label.isBlank()) "登录 Current 账号后生效" else "优先尝试服务器已授权音源，失败自动回退",
            isEnabled = view.ready && !busy, onCheckedChange = { next -> action { CurrentMusicAccess.setKugou(context, next) } })
        AppSwitchPreference(title = { Text("多平台正在听歌状态") }, checked = view.report,
            description = "显示在 Current 账号资料中；默认关闭",
            isEnabled = view.ready && view.label.isNotBlank() && !busy,
            onCheckedChange = { next -> if (next) consent = true else action { CurrentMusicAccess.setReporting(context, false) } })
        if (notice.isNotBlank()) InfoNote(notice)
    }
    if (consent) AppAlertDialog(onDismissRequest = { consent = false }, title = "启用听歌状态上报",
        message = "仅在实际播放时，向当前已登录的 Current 服务器发送平台、歌曲标识、歌名、歌手、专辑与时长。本地歌曲仅发送「本地音乐」平台，不发送文件地址或名称。暂停或退出时清除；断网时由服务器租约自动失效。") {
        AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
            consent = false
            action { CurrentMusicAccess.setReporting(context, true) }
        }) { Text("同意并启用") }
        AppButton(modifier = Modifier.fillMaxWidth(), onClick = { consent = false }) { Text("取消") }
    }
    if (open) {
        var server by remember { mutableStateOf(view.server) }
        var username by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        var challenge by remember { mutableStateOf<CurrentMusicAccess.Challenge?>(null) }
        val activeChallenge = challenge
        AppAlertDialog(onDismissRequest = { if (!busy) open = false }, title = "Current 服务器账号") {
            if (view.label.isNotBlank()) {
                InfoNote("${view.label} · ${view.server}")
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                    action { CurrentMusicAccess.logout(context); open = false }
                }) { Text("退出 Current 账号") }
            } else if (activeChallenge != null) {
                InfoNote(activeChallenge.question ?: "请输入双重验证验证码")
                AppTextField(code, { code = it.take(128) }, Modifier.fillMaxWidth(), placeholder = "验证答案",
                    visualTransformation = PasswordVisualTransformation(), enabled = !busy)
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && code.isNotBlank(), onClick = {
                    action { CurrentMusicAccess.verify(context, activeChallenge, code); open = false }
                }) { Text("验证并登录") }
            } else {
                GlasmioCascadeChoiceRow("Current 服务器", server, CurrentMusicAccess.servers, showTopSeparator = false) {
                    if (!busy) server = it
                }
                AppTextField(username, { username = it.take(200) }, Modifier.fillMaxWidth(), placeholder = "Current 用户名", enabled = !busy)
                AppTextField(password, { password = it.take(1024) }, Modifier.fillMaxWidth(), placeholder = "Current 密码", enabled = !busy,
                    visualTransformation = PasswordVisualTransformation())
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && username.isNotBlank() && password.isNotBlank(), onClick = {
                    action {
                        try { challenge = CurrentMusicAccess.login(context, server, username, password) }
                        finally { password = "" }
                        if (challenge == null) open = false
                    }
                }) { Text(if (busy) "正在登录…" else "登录") }
            }
            if (notice.isNotBlank()) InfoNote(notice)
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { open = false }) { Text("关闭") }
        }
    }
}
