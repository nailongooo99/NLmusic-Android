package com.apple.android.music

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.*
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

internal object RecognitionMerger {
    private val separators = Regex("[\\s\\p{Punct}·・、，。！？：；“”‘’（）《》]+")
    fun merge(netease: List<MusicTrack>, kugou: List<MusicTrack>): List<MusicTrack> {
        val seen = HashSet<String>()
        val out = ArrayList<MusicTrack>(8)
        for (i in 0 until maxOf(netease.size,kugou.size)) for (song in listOfNotNull(netease.getOrNull(i),kugou.getOrNull(i))) {
            val key = song.title.lowercase().replace(separators,"")+"|"+song.artist.lowercase().replace(separators,"")
            if(seen.add(key)) out.add(song)
            if(out.size>=8) return out
        }
        return out
    }
}

internal object SongRecognition {
    data class Result(val songs: List<MusicTrack>,val neteaseAvailable:Boolean,val kugouAvailable:Boolean)
    private val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS).callTimeout(18,TimeUnit.SECONDS).build()
    private fun netease(fingerprint:String):List<MusicTrack> {
        val form=FormBody.Builder().add("sessionId",UUID.randomUUID().toString())
            .add("algorithmCode","shazam_v2").add("duration","3").add("rawdata",fingerprint)
            .add("times","2").add("decrypt","1").build()
        val request=Request.Builder().url("https://interface.music.163.com/api/music/audio/match")
            .header("Origin","chrome-extension://pgphbbekcgpfaekhcbjamjjkegcclhhd")
            .header("User-Agent","Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36").post(form).build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "网易云识曲 HTTP ${response.code}" }
            val source=requireNotNull(response.body).source()
            check(!source.request(2L*1024*1024+1)) { "识曲响应过大" }
            val root=JSONObject(source.readUtf8())
            val results=root.optJSONObject("data")?.optJSONArray("result") ?: return@use emptyList()
            (0 until results.length()).mapNotNull { i ->
                val s=results.optJSONObject(i)?.optJSONObject("song") ?: return@mapNotNull null
                val id=s.optString("id"); val title=s.optString("name")
                if(!id.matches(Regex("[0-9]{1,25}")) || title.isBlank()) return@mapNotNull null
                val artists=s.optJSONArray("artists")
                val artist=(0 until (artists?.length() ?: 0)).mapNotNull { artists?.optJSONObject(it)?.optString("name") }.joinToString("、")
                val album=s.optJSONObject("album")
                MusicTrack(id,title,artist,Platform.NETEASE,MusicApi.artworkUrl(album?.optString("picUrl").orEmpty()),duration=s.optLong("duration"),
                    extra=JSONObject().put("song_id",id).toString())
            }
        }
    }
    private suspend fun <T> channel(name:String,block:suspend ()->T):T? = try { block() }
        catch(c:CancellationException){throw c}
        catch(e:Exception){RuntimeLog.error("recognition",name,e);null}
        catch(e:LinkageError){RuntimeLog.error("recognition",name,e);null}
    suspend fun match(context:Context,recorded:RecordedAudio):Result=coroutineScope {
        val samples=withContext(Dispatchers.Default){AudioResampler.toMono8k(recorded)}
        require(samples.size>=24_000)
        val wy=async {
            channel("netease") {
                val fingerprint=NeteaseFingerprinter(context).fingerprint(samples.copyOfRange(0,24_000))
                withContext(Dispatchers.IO){netease(fingerprint)}
            }
        }
        val kg=async(Dispatchers.IO) {
            channel("kugou") {KugouAccountAdapter.match(context,AudioResampler.toPcm16(samples))}
        }
        val w=wy.await();val k=kg.await()
        Result(RecognitionMerger.merge(w.orEmpty().take(3),k.orEmpty().take(5)),w!=null,k!=null)
    }
}

internal data class RecognitionUi(val phase:String="idle",val progress:Float=0f,val level:Float=0f,
                                 val message:String="",val songs:List<MusicTrack> = emptyList())

@Composable
internal fun RecognitionDialog(player:AudioPlayer,onPlay:(MusicTrack)->Unit,onClose:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val flow=remember { MutableStateFlow(RecognitionUi()) }
    val localState by flow.collectAsState()
    val serviceState by RecognitionCaptureService.state.collectAsState()
    var serviceMode by remember { mutableStateOf(false) }
    var desktopMode by remember { mutableStateOf(false) }
    val state = if (serviceMode) serviceState else localState
    var job by remember { mutableStateOf<Job?>(null) }
    var offset by remember { mutableStateOf("0") }
    fun start(uri:Uri?) {
        if(job?.isActive==true)return
        serviceMode = false
        job=scope.launch {
            val from=offset.toLongOrNull()?.coerceIn(0,86400)?.times(1000) ?: 0L
            try {
                val recorded=if(uri==null){
                    flow.value=RecognitionUi("listening")
                    val previous=player.track
                    val wasPlaying=player.playing
                    if(wasPlaying)player.pause()
                    try { MicRecorder.record(context.applicationContext) { progress,level ->
                        flow.value=RecognitionUi("listening",progress,level)
                    } } finally {
                        if(wasPlaying && player.track==previous && !player.playing)player.playCurrent()
                    }
                } else {
                    flow.value=RecognitionUi("decoding")
                    RecognitionAudioFile.decode(context.applicationContext,uri,from)
                }
                ensureActive()
                flow.value=RecognitionUi("matching")
                val result=SongRecognition.match(context.applicationContext,recorded)
                val note="网易云：${if(result.neteaseAvailable) "已响应" else "不可用"} · 酷狗：${if(result.kugouAvailable) "已响应" else "不可用"}"
                flow.value=RecognitionUi(if(result.songs.isEmpty()) "error" else "done",
                    message=if(result.songs.isEmpty()) "未找到匹配歌曲\n$note" else note,songs=result.songs)
            }catch(c:CancellationException){throw c}
            catch(e:SecurityException){RuntimeLog.error("recognition","permission denied",e);flow.value=RecognitionUi("error",message="麦克风或本地文件访问权限不足，请检查系统授权")}
            catch(e:Exception){RuntimeLog.error("recognition","capture failed",e);flow.value=RecognitionUi("error",message="录音、解码或识别失败，请重试")}
        }
    }
    val mic=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ granted ->
        if(granted)start(null) else flow.value=RecognitionUi("error",message="需要麦克风权限才能录音识曲")
    }
    val file=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ uri -> if(uri!=null) start(uri) }
    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK && result.data != null) {
            serviceMode = true
            RecognitionCaptureService.start(context, result.data)
        } else { serviceMode = false; flow.value = RecognitionUi("error", message = "未授予系统录制权限") }
    }
    var pendingMode by remember { mutableStateOf("") }
    fun launchMode(mode: String) {
        desktopMode = mode == "desktop"
        if (mode == "projection") {
            projection.launch(context.getSystemService(android.media.projection.MediaProjectionManager::class.java).createScreenCaptureIntent())
        } else if (mode == "desktop" && !android.provider.Settings.canDrawOverlays(context)) {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")))
            serviceMode = false
            flow.value = RecognitionUi("error", message = "授权悬浮窗后，请返回并再次点击桌面悬浮窗识曲")
        } else {
            serviceMode = true
            RecognitionCaptureService.start(context, desktop = mode == "desktop")
        }
    }
    val capturePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchMode(pendingMode)
        else { serviceMode = false; flow.value = RecognitionUi("error", message = "需要录音权限") }
    }
    fun selectMode(mode: String) {
        pendingMode = mode
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            launchMode(mode)
        else capturePermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun dismiss(){
        job?.cancel()
        if (serviceMode && !desktopMode && state.phase in setOf("waiting", "listening", "matching"))
            context.stopService(android.content.Intent(context, RecognitionCaptureService::class.java))
        onClose()
    }
    AppAlertDialog(onDismissRequest=::dismiss,title=androidx.compose.ui.res.stringResource(R.string.localized_5e30d1ad8dee)) {
        Column(Modifier.fillMaxWidth().heightIn(max=460.dp).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
            val colors=LocalGlassColors.current
            when(state.phase){
                "waiting" -> InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_c3795fb2d1fb))
                "listening"->{
                    Box(Modifier.size(132.dp),contentAlignment=Alignment.Center){
                        Box(Modifier.size((92+28*state.level).dp).background(colors.accent.copy(alpha=.14f),CircleShape))
                        Box(Modifier.size(82.dp).background(colors.accent,CircleShape),contentAlignment=Alignment.Center){
                            AppIcon("waveform",null,size=36.dp,tint=androidx.compose.ui.graphics.Color.White)
                        }
                    }
                    Text(androidx.compose.ui.res.stringResource(R.string.localized_fbaee7900ba7),style=AppTypography.headline)
                    Text("剩余 ${((1f-state.progress)*12).toInt().coerceAtLeast(0)} 秒")
                }
                "decoding"->Text(androidx.compose.ui.res.stringResource(R.string.ui_recognition_decoding))
                "matching"->{Text(androidx.compose.ui.res.stringResource(R.string.localized_660640f5b06f),style=AppTypography.headline);InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_8cfc230620b2))}
                "done"->{
                    Text("找到 ${state.songs.size} 个结果",style=AppTypography.headline)
                    state.songs.forEach { song ->
                        SongRow(song, MusicRuntime.user(context), { onPlay(it); dismiss() })
                    }
                    InfoNote(state.message)
                }
                "error"->{Text(androidx.compose.ui.res.stringResource(R.string.localized_ae4e46e021c0),style=AppTypography.headline);InfoNote(state.message)}
            }
            if(state.phase in setOf("idle","done","error")){
                AppButton(modifier=Modifier.fillMaxWidth(),onClick={selectMode("mix")}){Text(androidx.compose.ui.res.stringResource(R.string.ui_system_mix))}
                AppButton(modifier=Modifier.fillMaxWidth(),onClick={selectMode("projection")}){Text(androidx.compose.ui.res.stringResource(R.string.ui_record_permission))}
                AppButton(modifier=Modifier.fillMaxWidth(),onClick={selectMode("desktop")}){Text(androidx.compose.ui.res.stringResource(R.string.ui_floating_recognition))}
                InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_df33ae463612))
                AppButton(modifier=Modifier.fillMaxWidth(),onClick={
                    if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)start(null)
                    else mic.launch(Manifest.permission.RECORD_AUDIO)
                }){Text(androidx.compose.ui.res.stringResource(R.string.localized_bfb60b5a84eb))}
                AppTextField(offset,{offset=it.filter(Char::isDigit).take(5)},placeholder="本地片段起点（秒，默认0）")
                AppButton(modifier=Modifier.fillMaxWidth(),onClick={file.launch(arrayOf("audio/*","video/*"))}){Text(androidx.compose.ui.res.stringResource(R.string.localized_fae177d99de2))}
            }
            if (serviceMode && state.phase in setOf("waiting", "listening", "matching")) {
                AppButton(modifier=Modifier.fillMaxWidth(), onClick={
                    context.stopService(android.content.Intent(context, RecognitionCaptureService::class.java))
                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_6efae586a38f)) }
            }
            AppButton(modifier=Modifier.fillMaxWidth(),onClick=::dismiss){Text(androidx.compose.ui.res.stringResource(R.string.ui_close))}
        }
    }
}
