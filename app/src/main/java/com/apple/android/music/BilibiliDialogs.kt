package com.apple.android.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun BilibiliAccountDialog(onChanged:()->Unit,onClose:()->Unit) {
    var generation by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf(if(BilibiliProvider.loggedIn) "已登录" else "正在获取官方登录二维码…") }
    var qrImage by remember { mutableStateOf<Bitmap?>(null) }
    var loggedIn by remember { mutableStateOf(BilibiliProvider.loggedIn) }
    var webLogin by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf(emptyList<NeteaseAccountProfile>()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(BilibiliProvider.sessionGeneration) { profiles = BilibiliProvider.savedProfiles() }
    LaunchedEffect(generation,loggedIn,adding,webLogin) {
        if((loggedIn && !adding) || webLogin) return@LaunchedEffect
        qrImage=null;status="正在获取官方登录二维码…"
        try {
            val qr=BilibiliProvider.qr()
            val matrix=QRCodeWriter().encode(qr.url,BarcodeFormat.QR_CODE,320,320)
            qrImage=Bitmap.createBitmap(IntArray(320*320) { i->if(matrix[i%320,i/320]) 0xff000000.toInt() else 0xffffffff.toInt() },
                320,320,Bitmap.Config.ARGB_8888)
            repeat(90) {
                status=BilibiliProvider.poll(qr)
                if(status=="登录成功") {
                    loggedIn=true;adding=false;qrImage=null;onChanged();return@LaunchedEffect
                }
                if(status=="二维码已过期") return@LaunchedEffect
                delay(2000)
            }
            status="二维码已过期"
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { status="登录暂不可用，请刷新重试" }
    }
    if (webLogin) {
        BilibiliWebLoginDialog(onSaved = { webLogin=false; loggedIn=true; adding=false; onChanged() },
            onClose = { webLogin=false })
        return
    }
    AppAlertDialog(onDismissRequest=onClose,title="哔哩哔哩账号",message="扫码或在哔哩哔哩官方登录页使用手机号与密码") {
        Column(Modifier.fillMaxWidth().heightIn(max=500.dp).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
            qrImage?.let { Image(it.asImageBitmap(),"哔哩哔哩登录二维码",Modifier.size(220.dp)) }
            InfoNote(status)
            BilibiliProvider.accountProfile?.let { profile ->
                Artwork(profile.avatar, Platform.BILIBILI, profile.nickname, Modifier.size(56.dp), circular = true)
                Text(profile.nickname.ifBlank { "哔哩哔哩" })
            }
            InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_003ec7471010))
            if (loggedIn && !adding) {
                profiles.filter { it.id != BilibiliProvider.accountProfile?.id }.forEach { profile ->
                    AppButton(modifier=Modifier.fillMaxWidth(), onClick={
                        scope.launch {
                            try { BilibiliProvider.switchAccount(profile.id); status="已切换账号"; onChanged() }
                            catch (c: CancellationException) { throw c }
                            catch (_: Exception) { status="账号验证失败，请重新登录" }
                        }
                    }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_f682cd084851)+profile.nickname) }
                }
                AppButton(modifier=Modifier.fillMaxWidth(),onClick={adding=true; generation++}) { Text(androidx.compose.ui.res.stringResource(R.string.ui_add_account_scan)) }
            }
            AppButton(modifier=Modifier.fillMaxWidth(),onClick={webLogin=true}) { Text(androidx.compose.ui.res.stringResource(R.string.ui_phone_password)) }
            if(loggedIn && !adding) AppButton(modifier=Modifier.fillMaxWidth(),onClick={
                try { BilibiliProvider.logout();loggedIn=false;onChanged();onClose() }
                catch (_: Exception) { status="退出登录失败，请重试" }
            }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_ae03bb23edf4)) }
            else AppButton(modifier=Modifier.fillMaxWidth(),onClick={generation++}) { Text(androidx.compose.ui.res.stringResource(R.string.ui_refresh_qr)) }
            AppButton(modifier=Modifier.fillMaxWidth(),onClick=onClose) { Text(androidx.compose.ui.res.stringResource(R.string.ui_close)) }
        }
    }
}

@Composable
internal fun BilibiliSubtitleDialog(song:MusicTrack,onSelect:()->Unit,onClose:()->Unit) {
    val context=LocalContext.current.applicationContext
    var generation by remember(song.id){mutableIntStateOf(0)}
    var loading by remember(song.id){mutableStateOf(true)}
    var languages by remember(song.id){mutableStateOf(emptyList<BilibiliProvider.Subtitle>())}
    var selected by remember(song.id){mutableStateOf(BilibiliProvider.subtitleChoice(context,song))}
    var failed by remember(song.id){mutableStateOf(false)}
    LaunchedEffect(song.id,generation) {
        loading=true;failed=false;languages=emptyList()
        try { languages=BilibiliProvider.languages(song) }
        catch(e:CancellationException){throw e}
        catch(e:Exception){failed=true}
        finally {loading=false}
    }
    fun choose(code:String) {
        selected=code
        BilibiliProvider.chooseSubtitle(context,song,code)
        onSelect()
        onClose()
    }
    AppAlertDialog(onDismissRequest=onClose,title="视频字幕语言",message="选择当前视频的原生字幕或 AI 字幕") {
        Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(loading) InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_sub_language))
            else if(failed) InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_subtitle_error))
            else if(languages.isEmpty()) InfoNote(androidx.compose.ui.res.stringResource(R.string.localized_bb3cd0b953c1))
            if(!loading && languages.isNotEmpty()) {
                AppButton(modifier=Modifier.fillMaxWidth(),onClick={choose("")}) { Text(androidx.compose.ui.res.stringResource(R.string.localized_db9773faa309)+if(selected.isBlank())" ✓" else "") }
                languages.forEach { item->
                    AppButton(modifier=Modifier.fillMaxWidth(),onClick={choose(item.code)}) {
                        Text(item.label+(if(item.code.startsWith("ai-") && !item.label.contains("AI",true)) " · AI 字幕" else "")+(if(selected==item.code)" ✓" else ""))
                    }
                }
            }
            AppButton(modifier=Modifier.fillMaxWidth(),enabled=!loading,onClick={generation++}) { Text(androidx.compose.ui.res.stringResource(R.string.localized_043d8210793e)) }
            AppButton(modifier=Modifier.fillMaxWidth(),onClick=onClose) { Text(androidx.compose.ui.res.stringResource(R.string.ui_close)) }
        }
    }
}
