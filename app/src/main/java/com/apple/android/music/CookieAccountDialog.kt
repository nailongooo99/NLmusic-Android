package com.apple.android.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Explicit import of the user's own credential. Authenticated profile verification is mandatory. */
@Composable
internal fun CookieAccountDialog(provider: MusicAccountProvider, vault: MusicAccountVault,
                                 onSaved: (String) -> Unit, onClose: () -> Unit,
    methodSelector: @Composable () -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    fun close() { if (!busy) { input = ""; onClose() } }
    AppAlertDialog(onDismissRequest = ::close, title = "${provider.title} · Cookie 登录",
        message = "仅导入你本人账号的有效 Cookie。验证成功后由 Android Keystore 加密保存，不写入日志。") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!busy) methodSelector()
            AppTextField(value = input, onValueChange = { if (!busy) input = it.take(40_000) },
                placeholder = when (provider) {
                    MusicAccountProvider.NETEASE -> "MUSIC_U=…"
                    MusicAccountProvider.KUGOU -> "userid=…; token=…"
                    else -> "uin=…; qm_keyst=…"
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            if (status.isNotEmpty()) Text(status, style = AppTypography.footnote)
            AppButton(onClick = {
                if (busy) return@AppButton
                val credential = input.trim()
                if (credential.isBlank() || credential.any { it.isISOControl() }) {
                    status = "请输入单行有效 Cookie"; return@AppButton
                }
                busy = true
                scope.launch {
                    try {
                        val (saved, profile) = withContext(Dispatchers.IO) {
                            when (provider) {
                                MusicAccountProvider.NETEASE -> {
                                    val session = NeteaseAccountSession(context, credential)
                                    val profile = session.profile()
                                    session.authenticatedCookie() to profile
                                }
                                MusicAccountProvider.QQ -> {
                                    val normalized = CookieImportPolicy.qq(credential)
                                    normalized to QQAccountData.profile(normalized)
                                }
                                MusicAccountProvider.KUGOU -> {
                                    val normalized = KugouAccountAdapter.normalize(credential)
                                    normalized to KugouAccountAdapter.profile(normalized)
                                }
                                else -> error("Unsupported provider")
                            }
                        }
                        when (provider) {
                            MusicAccountProvider.NETEASE -> vault.saveNeteaseAccount(saved, profile)
                            MusicAccountProvider.QQ, MusicAccountProvider.KUGOU -> vault.saveAdditionalAccount(provider, saved, profile)
                            else -> error("Unsupported provider")
                        }
                        input = ""
                        onSaved("${provider.title}账号已验证并加密保存")
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) {
                        RuntimeLog.error("account.cookie", "provider=${provider.id} verification or storage failed", error)
                        status = "Cookie 无效、已过期或本机保存失败，请核对后重试"
                    } finally { busy = false }
                }
            }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "验证中…" else "验证并登录") }
            AppButton(onClick = ::close, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
}
