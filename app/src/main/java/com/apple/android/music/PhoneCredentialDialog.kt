package com.apple.android.music

import android.os.SystemClock
import androidx.compose.foundation.layout.*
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A process-wide provider cooldown prevents reopening the dialog from auto-resending SMS. */
private object SmsCooldown {
    private val deadlines = mutableMapOf<MusicAccountProvider, Long>()
    fun until(provider: MusicAccountProvider): Long = deadlines[provider] ?: 0L
    fun start(provider: MusicAccountProvider) {
        deadlines[provider] = SystemClock.elapsedRealtime() + 60_000L
    }
}

@Composable
internal fun PhoneCredentialDialog(provider: MusicAccountProvider, vault: MusicAccountVault,
                                   passwordMode: Boolean, onSaved: (String) -> Unit, onClose: () -> Unit,
    methodSelector: @Composable () -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var sentPhone by remember { mutableStateOf("") }
    var choices by remember { mutableStateOf(emptyList<KugouCredentialLogin.Option>()) }
    var clock by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(provider) {
        while (true) { clock = SystemClock.elapsedRealtime(); delay(1000) }
    }
    val remaining = ((SmsCooldown.until(provider) - clock + 999L) / 1000L).coerceAtLeast(0L)
    fun close() {
        if (!busy) { secret = ""; account = ""; choices = emptyList(); sentPhone = ""; onClose() }
    }
    fun login(selectedId: Long? = null) {
        if (busy) return
        val entered = account.trim()
        val input = secret
        if ((!passwordMode && (!entered.matches(Regex("[0-9]{11}")) || !input.matches(Regex("[0-9]{4,8}")))) ||
            (passwordMode && (entered.isBlank() || input.isBlank()))) {
            status = "请填写完整有效的登录信息"
            return
        }
        if (!passwordMode && sentPhone != entered) { status = "请先为当前手机号获取验证码"; return }
        busy = true
        status = "正在向平台验证…"
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (provider == MusicAccountProvider.QQ)
                        KugouCredentialLogin.Result.Success(QQPhoneLogin.login(entered, input))
                    else KugouCredentialLogin.login(context, entered, input, passwordMode, selectedId)
                }
                when (result) {
                    is KugouCredentialLogin.Result.Success -> {
                        vault.saveAdditionalAccount(provider, result.login.credential, result.login.profile)
                        account = ""; secret = ""; sentPhone = ""; choices = emptyList()
                        onSaved("${provider.title}账号已验证并加密保存")
                    }
                    is KugouCredentialLogin.Result.Choose -> {
                        choices = result.accounts
                        status = "请选择此手机号绑定的账号"
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: AccountLoginError) {
                status = error.message ?: "平台验证失败，请重试或扫码"
                choices = emptyList()
                secret = ""
            } catch (_: Exception) {
                status = "平台验证或本机保存失败，请稍后重试或改用扫码登录"
                choices = emptyList()
                secret = ""
            } finally { busy = false }
        }
    }
    AppAlertDialog(onDismissRequest = ::close,
        title = "${provider.title} · ${if (passwordMode) "账号密码" else "手机号验证码"}登录",
        message = "仅用于本人账号。信息直连对应平台，密码和验证码不落盘；仅保存通过账号资料验证的加密登录态。") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!busy) methodSelector()
            AppTextField(value = account, onValueChange = {
                if (!busy) {
                    account = if (passwordMode) it.take(128) else it.filter { ch -> ch in '0'..'9' }.take(11)
                    secret = ""; sentPhone = ""; choices = emptyList()
                }
            }, placeholder = if (passwordMode) "手机号 / 酷狗账号" else "中国大陆手机号",
                keyboardOptions = KeyboardOptions(keyboardType = if (passwordMode) KeyboardType.Text else KeyboardType.Phone))
            if (!passwordMode) AppButton(onClick = {
                if (busy || SystemClock.elapsedRealtime() < SmsCooldown.until(provider)) return@AppButton
                val phone = account.trim()
                if (!phone.matches(Regex("[0-9]{11}"))) { status = "请输入有效手机号"; return@AppButton }
                SmsCooldown.start(provider)
                clock = SystemClock.elapsedRealtime()
                sentPhone = ""; secret = ""; choices = emptyList()
                busy = true; status = "正在请求短信验证码…"
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            if (provider == MusicAccountProvider.QQ) QQPhoneLogin.send(phone)
                            else KugouCredentialLogin.send(context, phone)
                        }
                        sentPhone = phone
                        secret = ""; choices = emptyList()
                        status = "平台已接受发送请求，请查收短信"
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: AccountLoginError) { status = error.message ?: "发送失败" }
                    catch (_: Exception) { status = "验证码请求失败，请稍后重试或使用扫码登录" }
                    finally { busy = false }
                }
            }, enabled = !busy && remaining == 0L, modifier = Modifier.fillMaxWidth()) {
                Text(if (remaining > 0L) "${remaining} 秒后可重发" else "获取验证码")
            }
            AppTextField(value = secret, onValueChange = {
                if (!busy) {
                    secret = if (passwordMode) it.take(256) else it.filter { ch -> ch in '0'..'9' }.take(8)
                    choices = emptyList()
                }
            }, placeholder = if (passwordMode) "密码" else "短信验证码",
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = if (passwordMode) KeyboardType.Password else KeyboardType.NumberPassword))
            if (status.isNotBlank()) Text(status, style = AppTypography.footnote)
            if (choices.isNotEmpty()) {
                for (option in choices) AppButton(onClick = { login(option.id) },
                    enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(option.name) }
            } else AppButton(onClick = { login() }, enabled = !busy,
                modifier = Modifier.fillMaxWidth()) { Text(if (busy) "处理中…" else "验证并登录") }
            AppButton(onClick = ::close, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
}
