package com.apple.android.music

import android.content.Context
import android.media.AudioManager
import android.media.AudioDeviceInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.currencortex.music.core.media.*
import io.github.currencortex.music.data.effects.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.json.JSONObject

internal enum class VendorEffect(val label:String){
    NONE("关闭音效"), VIPER("蝰蛇音效"), BLACK("黑钻蝰蛇"), PLUS("3D 丽音 Plus"),
    DTS("DTS 音效"), LIVE("Livehouse"), VINYL("黑胶音效"), EQ("十段均衡器"),
    NETEASE("网易云智能音效")
}
internal object VendorAudioEffects{
    private data class Grant(val provider:MusicAccountProvider,val session:String,val expires:Long,
                             val privilege:Int,val recheckAt:Long) {
        fun valid() = EffectRuntimePolicy.grantValid(System.currentTimeMillis(),
            android.os.SystemClock.elapsedRealtime(),expires,recheckAt,
            MusicAccountVault.verifiedSession(provider)==session)
    }
    private data class Selection(val choice:VendorEffect,val kg:KugouOriginalPreset?=null,val wy:NeteaseOriginalPreset?=null,val grant:Grant?=null,val smartSongId:String?=null)
    private val emptySelection=Selection(VendorEffect.NONE)
    @Volatile private var selection=emptySelection
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var requestGeneration=0L
    private var smartJob:Job?=null
    private var renewalJob:Job?=null
    private var currentSong:MusicTrack?=null
    private var requestedSmart=false
    private var requestedSmartSession:String?=null
    private val preparationLock=kotlinx.coroutines.sync.Mutex()

    var selected by mutableStateOf(VendorEffect.NONE)
        private set
    var status by mutableStateOf("原始 PCM")
        private set
    private val handler=Handler(Looper.getMainLooper())
    private val revokePending=java.util.concurrent.atomic.AtomicBoolean()
    private fun authorizedSelection():Selection {
        val current=selection
        if(current.grant?.valid()!=false)return current
        if(revokePending.compareAndSet(false,true))handler.post{
            try {
                if(selection===current){
                    selection=emptySelection;selected=VendorEffect.NONE
                    requestedSmart=false;requestedSmartSession=null;renewalJob?.cancel()
                    status="会员权益已失效或账号已切换；已恢复原始 PCM"
                    RuntimeLog.event("audiofx","entitlement revoked")
                }
            } finally {revokePending.set(false)}
        }
        return emptySelection
    }
    fun kugou(platform:Platform):KugouOriginalPreset?=if(platform==Platform.KUGOU||platform==Platform.NETEASE) authorizedSelection().kg else null
    fun netease(platform:Platform,songId:String):NeteaseOriginalPreset? {
        if(platform!=Platform.NETEASE)return null
        val current=authorizedSelection()
        return current.wy.takeIf{EffectRuntimePolicy.smartMatches(current.smartSongId,songId,platform==Platform.NETEASE)}
    }
    private fun verifyGrant(context:Context,provider:MusicAccountProvider,privilege:Int):Grant {
        val session=MusicAccountVault.verifiedSession(provider)?:throw IOException("请先登录对应音乐平台账号")
        val expiry=when(provider){
            MusicAccountProvider.KUGOU->KugouAccountAdapter.effectExpiry(session,privilege)
            MusicAccountProvider.NETEASE->NeteaseAccountSession(context,session).smartEffectExpiry()
            else->throw IOException("音效权益平台不支持")
        }
        return Grant(provider,session,expiry,privilege,
            android.os.SystemClock.elapsedRealtime()+5*60_000L).also{check(it.valid()){"音效权益已失效，请重新登录"}}
    }
    /** Main-thread lifecycle; keep renewal/network work out of audio callbacks. */
    private fun scheduleRenewal(context:Context,expected:Selection){
        renewalJob?.cancel()
        if(expected.grant==null)return
        renewalJob=scope.launch{
            var current=expected
            while(isActive && selection===current){
                val grant=current.grant?:break
                val remain=minOf(grant.expires-System.currentTimeMillis(),
                    grant.recheckAt-android.os.SystemClock.elapsedRealtime())
                delay((remain-30_000L).coerceIn(1000L,240_000L))
                if(selection!==current)break
                try{
                    check(grant.valid()){"音效权益已过期"}
                    val renewed=withContext(Dispatchers.IO){verifyGrant(context,grant.provider,grant.privilege)}
                    if(selection!==current)break
                    check(renewed.session==grant.session && renewed.valid()){"账号已切换"}
                    current=current.copy(grant=renewed)
                    selection=current
                }catch(c:CancellationException){throw c}
                catch(e:Exception){
                    if(selection===current){
                        selection=emptySelection;selected=VendorEffect.NONE
                        requestedSmart=false;requestedSmartSession=null
                        status="会员权益重新核验失败；已恢复原始 PCM"
                        RuntimeLog.error("audiofx.entitlement","renewal failed",e)
                    }
                    break
                }
            }
        }
    }

    fun onTrackChanged(context:Context,song:MusicTrack?){
        val previous=currentSong
        currentSong=song
        if(!requestedSmart)return
        if(previous?.platform==song?.platform && previous?.id==song?.id &&
            (smartJob?.isActive==true || (selection.smartSongId==song?.id && selection.grant?.valid()==true)))return
        smartJob?.cancel()
        renewalJob?.cancel()
        val generation=++requestGeneration
        val owner=requestedSmartSession
        selection=emptySelection
        if(owner==null || MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE)!=owner){
            requestedSmart=false;requestedSmartSession=null;selected=VendorEffect.NONE
            status="网易云账号已切换，请重新启用智能音效";return
        }
        if(song==null||song.platform!=Platform.NETEASE){
            status="智能音效已开启，仅在网易云歌曲播放时匹配";return
        }
        status="正在匹配当前歌曲原版智能音效"
        smartJob=scope.launch{
            try{
                val prepared=withContext(Dispatchers.IO){prepareSmart(context,song,owner)}
                if(!requestedSmart || !EffectRuntimePolicy.currentRequest(generation,requestGeneration,
                    MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE)==owner,
                    currentSong?.platform==song.platform && currentSong?.id==song.id))return@launch
                check(prepared.grant?.valid()==true)
                selection=prepared
                selected=VendorEffect.NETEASE
                status="原版智能音效已匹配，等待 PCM 处理"
                scheduleRenewal(context,prepared)
            }catch(c:CancellationException){throw c}
            catch(e:Exception){
                if(generation==requestGeneration){
                    selection=emptySelection
                    status="智能音效匹配失败；本曲使用原始 PCM"
                    RuntimeLog.error("audiofx.smart","song match failed",e)
                }
            }catch(e:LinkageError){
                if(generation==requestGeneration){
                    selection=emptySelection;requestedSmart=false;requestedSmartSession=null
                    selected=VendorEffect.NONE;status="原版音效引擎不兼容"
                }
            }
        }
    }
    private suspend fun prepareSmart(context:Context,song:MusicTrack,owner:String):Selection =
        preparationLock.withLock {
            val grant=verifyGrant(context,MusicAccountProvider.NETEASE,1)
            check(grant.session==owner && song.platform==Platform.NETEASE)
            val key=NeteaseAccountSession(context,owner).smartEffectKey(song.id)
            currentCoroutineContext().ensureActive()
            NeteaseEngineLibraries.prepare(context)
            val preset=NeteaseEngineLibraries.smartPreset(key)
            check(grant.valid())
            RuntimeLog.event("audiofx.smart","songId=${song.id} category=$key")
            Selection(VendorEffect.NETEASE,wy=preset,grant=grant,smartSongId=song.id)
        }

    fun failed(preset:Any?,message:String){
        if(preset==null)return
        handler.post{
            val current=selection
            if(current.kg===preset||current.wy===preset){
                selection=emptySelection;selected=VendorEffect.NONE
                status="$message；已旁路原始 PCM"
                requestedSmart=false;requestedSmartSession=null;renewalJob?.cancel()
                RuntimeLog.event("audiofx","vendor processor failed")
            }
        }
    }
    @Volatile private var notifiedPreset:Any?=null
    fun processing(preset:Any){
        if (notifiedPreset === preset) return
        notifiedPreset=preset
        handler.post{
            if(selection.kg===preset||selection.wy===preset)status="原版 JNI 正在实时处理 PCM"
        }
    }
    fun supported()=VendorEffectAssets.supported()
    private fun isSpeaker(context:Context):Boolean{
        val manager=context.getSystemService(AudioManager::class.java)
        return manager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.none{
            it.type in setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES,AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_USB_HEADSET)
        } ?: true
    }
    private fun md5(bytes:ByteArray)=MessageDigest.getInstance("MD5").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun bounded(file:File,max:Int):ByteArray{
        require(file.isFile && file.length() in 1..max.toLong()){"缺少原版授权资源：${file.name}"}
        return file.readBytes()
    }
    private fun optionalDir(context:Context)=context.getDir("nlmusic-fx-authorized",Context.MODE_PRIVATE)
    private fun file(context:Context,name:String,expected:String?=null,max:Int=32*1024*1024):File{
        val file=File(optionalDir(context),name)
        require(file.isFile && file.length() in 1..max.toLong()){"缺少原版授权资源：$name"}
        if(expected!=null)require(OfficialEffectCache.verified(file,expected,max.toLong())){"原版组件校验失败：$name"}
        return file
    }
    /** Import from an explicitly selected ZIP. Only declared resource names are accepted.
     * Executable components are pinned to the CurrentMusicX reference hashes. */
    suspend fun importAuthorized(context:Context,uri:Uri)=withContext(Dispatchers.IO){
        require(uri.scheme=="content")
        val dest=optionalDir(context)
        val allowed=mapOf(
            "c3ef2115c4229eb4dc8c6b76b55bd7c5.so" to "c3ef2115c4229eb4dc8c6b76b55bd7c5",
            "c35f04a6419530c9b727ea7de0d4daa8.lic" to "c35f04a6419530c9b727ea7de0d4daa8",
            "libMNN_dl.so" to "70dc92cad0405acc252427bb44a08b6b",
            "09b291e3fc3f929df4bef78096f4b5e0.zip" to "09b291e3fc3f929df4bef78096f4b5e0",
            "livehouse.xml" to null,"livehouse.zip" to null
        )
        val staging=File(dest,"staging-${System.nanoTime()}").apply{mkdirs()}
        try{
            val input=context.contentResolver.openInputStream(uri)?:error("无法读取授权资源")
            var total=0L;var imported=0
            ZipInputStream(input).use{zip->
                var entries=0
                while(true){
                    ensureActive()
                    val entry=zip.nextEntry?:break
                    require(++entries<=128)
                    val name=entry.name
                    if(!entry.isDirectory && name in allowed){
                        val tmp=File(staging,name)
                        require(!tmp.exists())
                        tmp.outputStream().use{out->
                            val buf=ByteArray(32768)
                            while(true){ensureActive();val n=zip.read(buf);if(n<0)break
                                total+=n;require(total<=160L*1024*1024)
                                out.write(buf,0,n)
                            }
                            out.fd.sync()
                        }
                        require(tmp.length() in 1..128L*1024*1024)
                        allowed[name]?.let{require(OfficialEffectCache.verified(tmp,it,128L*1024*1024)){"授权资源校验不符：$name"}}
                        if(name.startsWith("livehouse")) KugouCreativeCoreParser.parseXmlOrZip(bounded(tmp,8*1024*1024))
                        require(tmp.setReadOnly())
                        imported++
                    } else {
                        // Count skipped entries too: do not allow a ZIP bomb in
                        // ignored files to consume arbitrary time or memory.
                        val buf=ByteArray(32768)
                        while(true){ensureActive();val n=zip.read(buf);if(n<0)break
                            total+=n;require(total<=160L*1024*1024)
                        }
                    }
                    zip.closeEntry()
                }
            }
            require(imported>0){"压缩包内未找到受支持的授权资源"}
            for(tmp in staging.listFiles().orEmpty()){
                val target=File(dest,tmp.name)
                if(target.isFile && allowed[tmp.name]?.let{OfficialEffectCache.verified(target,it,128L*1024*1024)}==true)
                    continue
                check(tmp.renameTo(target))
            }
        }finally{staging.deleteRecursively()}
    }
    private fun verifiedModel(root:File):File?=runCatching{
        val manifest=JSONObject(bounded(File(root,"manifest.json"),1024*1024).toString(Charsets.UTF_8))
        require(manifest.optInt("version")>0)
        val files=manifest.getJSONObject("files")
        var first:File?=null
        for(key in files.keys()){
            val target=File(root,key).canonicalFile
            require(target.path.startsWith(root.canonicalPath+File.separator))
            require(OfficialEffectCache.verified(target,files.getString(key),128L*1024*1024))
            if(first==null)first=target
        }
        checkNotNull(first){"原版模型清单为空"}
    }.getOrNull()

    private suspend fun plusModel(context:Context,session:String):File{
        val archiveHash="09b291e3fc3f929df4bef78096f4b5e0"
        val archive=OfficialEffectCache.pinnedComponent(optionalDir(context),session,OfficialEffectCache.PLUS_MODEL)
        val dir=optionalDir(context)
        val root=File(dir,"model-v2")
        // The imported archive is checked on every selection. Reuse extracted
        // model files only when the marker and every manifest hash are valid.
        if(runCatching{File(root,".nlmusic-archive-md5").readText()==archiveHash}.getOrDefault(false))
            verifiedModel(root)?.let{return it}
        val staging=File(dir,"model-staging-${System.nanoTime()}")
        check(staging.mkdirs())
        try{
            ZipInputStream(archive.inputStream()).use{zip->
                var total=0L;var entries=0
                while(true){
                    currentCoroutineContext().ensureActive()
                    val e=zip.nextEntry?:break
                    require(++entries<=256)
                    val target=File(staging,e.name).canonicalFile
                    require(target.path.startsWith(staging.canonicalPath+File.separator))
                    if(e.isDirectory)target.mkdirs()
                    else{
                        target.parentFile?.mkdirs()
                        require(!target.exists())
                        target.outputStream().use{out->
                            val buf=ByteArray(32768)
                            while(true){
                                currentCoroutineContext().ensureActive()
                                val n=zip.read(buf);if(n<0)break
                                total+=n;require(total<=256L*1024*1024);out.write(buf,0,n)
                            }
                            out.fd.sync()
                        }
                    }
                    zip.closeEntry()
                }
            }
            val verified=checkNotNull(verifiedModel(staging)){"原版模型清单校验失败"}
            val relative=verified.relativeTo(staging).path
            File(staging,".nlmusic-archive-md5").writeText(archiveHash)
            // Publish only a complete, verified extraction; retain the old
            // directory until the new one has been installed successfully.
            val retired=File(dir,"model-retired-${System.nanoTime()}")
            val hadOld=root.exists()
            if(hadOld)check(root.renameTo(retired))
            if(!staging.renameTo(root)){
                if(hadOld)check(retired.renameTo(root)){"模型缓存恢复失败"}
                error("模型缓存发布失败")
            }
            if(hadOld)retired.deleteRecursively()
            return File(root,relative)
        }finally{staging.deleteRecursively()}
    }
    suspend fun choose(context:Context,choice:VendorEffect,eq:KugouSoundEffect=KugouSoundEffect.EQ_POP){
        val generation=++requestGeneration
        smartJob?.cancel()
        if(requestedSmart){
            requestedSmart=false;requestedSmartSession=null
            renewalJob?.cancel()
            selection=emptySelection;selected=VendorEffect.NONE
            status="原始 PCM（等待选择新音效）"
        }
        val song=MusicRuntime.player(context).track
        currentSong=song
        val owner=if(choice==VendorEffect.NETEASE) MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE)
            ?:throw IOException("请先登录网易云音乐账号") else null
        val prepared=withContext(Dispatchers.IO){
            if(choice==VendorEffect.NONE)return@withContext Selection(choice)
            check(supported()){"原版组件仅支持已知 ARM64 / 4KiB 页环境"}
            if(choice==VendorEffect.NETEASE){
                val target=song?.takeIf{it.platform==Platform.NETEASE}
                    ?:throw IOException("请先播放一首网易云歌曲")
                return@withContext prepareSmart(context,target,checkNotNull(owner))
            }
            val speaker=isSpeaker(context)
            val effect=when(choice){
                VendorEffect.VIPER->KugouSoundEffect.SPATIAL_3D
                VendorEffect.BLACK->KugouSoundEffect.BLACK_DIAMOND
                VendorEffect.PLUS->KugouSoundEffect.STEREO_3D_PLUS
                VendorEffect.DTS->KugouSoundEffect.DTS_THEATER
                VendorEffect.LIVE->KugouSoundEffect.LIVEHOUSE
                VendorEffect.VINYL->KugouSoundEffect.VINYL_LP
                VendorEffect.EQ->eq
                else->error("unsupported")
            }
            val grant=if(effect.privilege>0)verifyGrant(context,MusicAccountProvider.KUGOU,effect.privilege) else null
            KugouEngineLibraries.prepare(context)
            val original=when(choice){
                VendorEffect.VIPER->{
                    val session=checkNotNull(grant).session
                    val material=try{OfficialKugouPresets.creativeCore(optionalDir(context),session,"3D环绕",effect.privilege)}
                    catch(c:CancellationException){throw c}
                    catch(e:Exception){
                        RuntimeLog.error("audiofx.catalog","3D official configuration unavailable; use reference fallback",e)
                        null
                    }
                    if(material!=null)KugouOriginalPreset(effect.id,effect.displayName,effect.privilege,effect,speaker,
                        creativeCore=material)
                    else KugouOriginalPreset(effect,speaker,
                        KugouVpfParser.parseCommands(VendorEffectAssets.file("3d_spatial_lower.vpf").readBytes(),preferFreestyle=speaker))
                }
                VendorEffect.BLACK->KugouOriginalPreset(effect.id,effect.displayName,effect.privilege,effect,speaker,
                    v4aIrsPath=VendorEffectAssets.file(if(speaker)"viper_blackdiamond.irs" else "viper_blackdiamond_headset.irs").absolutePath)
                VendorEffect.PLUS->KugouOriginalPreset(effect.id,effect.displayName,effect.privilege,effect,speaker,
                    liyinPlusModelPath=plusModel(context,checkNotNull(grant).session).absolutePath,
                    liyinPlusMnnPath=OfficialEffectCache.mnnLibrary(optionalDir(context)).absolutePath,
                    liyinPlusSAudioPath=VendorEffectAssets.file("libSAudio.so").absolutePath)
                VendorEffect.DTS->{
                    val library=OfficialEffectCache.pinnedComponent(optionalDir(context),checkNotNull(grant).session,OfficialEffectCache.DTS_ENGINE)
                    val license=OfficialEffectCache.dtsLicense(optionalDir(context))
                    KugouEngineLibraries.prepareDts(library)
                    KugouOriginalPreset(effect.id,effect.displayName,effect.privilege,effect,speaker,
                        dtsMode=checkNotNull(KugouSoundEffect.dtsModeForCode("C4")),dtsLicense=license.readBytes())
                }
                VendorEffect.LIVE->{
                    val right=checkNotNull(grant)
                    val material=try {
                        OfficialKugouPresets.creativeCore(optionalDir(context),right.session,"Livehouse",effect.privilege)
                    } catch(c:CancellationException){throw c}
                    catch(e:Exception){
                        check(right.valid()){"音效会员权益已失效"}
                        val imported=listOf("livehouse.xml","livehouse.zip").map{File(optionalDir(context),it)}
                            .firstOrNull{it.isFile}?:throw e
                        RuntimeLog.event("audiofx.catalog","using previously imported authorized Livehouse data")
                        KugouCreativeCoreParser.parseXmlOrZip(bounded(imported,8*1024*1024))
                    }
                    KugouOriginalPreset(effect.id,effect.displayName,effect.privilege,effect,speaker,
                        creativeCore=material)
                }
                else->KugouOriginalPreset(effect,speaker)
            }
            Selection(choice,kg=original,grant=grant)
        }
        currentCoroutineContext().ensureActive()
        if(generation!=requestGeneration)throw CancellationException("音效请求已被新请求替代")
        check(prepared.grant?.valid()!=false){"音效权益已失效，请重新选择"}
        if(choice==VendorEffect.NETEASE)check(currentSong?.id==prepared.smartSongId &&
            currentSong?.platform==Platform.NETEASE){"歌曲已切换，请重新选择音效"}
        requestedSmart=choice==VendorEffect.NETEASE
        requestedSmartSession=owner
        selection=prepared;selected=choice
        scheduleRenewal(context,prepared)
        status=if(choice==VendorEffect.NONE)"原始 PCM" else "组件已就绪，等待 PCM 处理回调"
    }
}

@Composable
internal fun VendorEffectsDialog(onClose:()->Unit){
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    var notice by remember{mutableStateOf("")}
    var eq by remember{mutableStateOf(KugouSoundEffect.EQ_POP)}
    fun apply(choice:VendorEffect){
        if(busy)return
        busy=true
        scope.launch{
            try{VendorAudioEffects.choose(context,choice,eq);notice=VendorAudioEffects.status}
            catch(c:CancellationException){throw c}
            catch(e:Exception){notice=e.message?.take(150)?:"原生音效准备失败";RuntimeLog.error("audiofx","prepare failed",e)}
            catch(e:LinkageError){notice="原生库或设备 ABI 不兼容";RuntimeLog.error("audiofx","link failed",e)}
            finally{busy=false}
        }
    }
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null&&!busy){
            busy=true
            scope.launch{
                try{VendorAudioEffects.importAuthorized(context,uri);notice="授权资源已导入，请重新选择音效"}
                catch(c:CancellationException){throw c}
                catch(e:Exception){notice=e.message?.take(150)?:"资源导入失败"}
                finally{busy=false}
            }
        }
    }
    AppAlertDialog(onDismissRequest={if(!busy)onClose()},title="音频音效系统",message="自适应 PCM 音效与原版厂商音效"){
        Column(Modifier.fillMaxWidth().heightIn(max=480.dp).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            AdaptiveAudioControls()
            AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_4de29ecff19d),detail="酷狗 / 网易云")
            InfoNote(VendorAudioEffects.status)
            if(!VendorAudioEffects.supported())InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_5f1cf229ef1d))
            AdaptiveChoiceRows(VendorEffect.entries.toList(), 2, 118) { choice, modifier ->
                AppButton(modifier=modifier,enabled=!busy&&(VendorAudioEffects.supported()||choice==VendorEffect.NONE),
                    onClick={apply(choice)}){
                    Text(choice.label+if(VendorAudioEffects.selected==choice)" ✓" else "")
                }
            }
            AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_51c4f52888cb),detail=eq.displayName)
            AdaptiveChoiceRows(KugouSoundEffect.entries.filter{it.category==KugouEffectCategory.EQUALIZER}, 2, 108) { preset, modifier ->
                AppButton(modifier=modifier,enabled=!busy&&VendorAudioEffects.supported(),onClick={eq=preset;apply(VendorEffect.EQ)}) {
                    Text(preset.displayName+if(eq==preset&&VendorAudioEffects.selected==VendorEffect.EQ)" ✓" else "")
                }
            }
            InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_2687a509ff9f))
            AppButton(modifier=Modifier.fillMaxWidth(),enabled=!busy,onClick={importer.launch(arrayOf("application/zip","application/octet-stream"))}){Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_550b46acf9f2))}
            if(notice.isNotBlank())InfoNote(notice)
            AppButton(modifier=Modifier.fillMaxWidth(),enabled=!busy,onClick=onClose){Text(androidx.compose.ui.res.stringResource(R.string.ui_close))}
        }
    }
}
