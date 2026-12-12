package io.github.currencortex.music.core.media

import android.content.Context
import android.os.Build
import android.os.Process
import io.github.currencortex.music.data.effects.NcaeDecoder
import java.io.File
import java.security.MessageDigest

/** Authorized, pinned vendor components from the supplied CurrentMusicX archive.
 * Disk extraction and loading run on an IO worker before the PCM selection is published. */
internal object VendorEffectAssets {
    private val hashes=mapOf(
        "3d_output2.vpf" to "ef9cdd54bea9bee041c3272cde4c942e7cb502e790b68d7b9a83d0ffee2ae52f",
        "3d_spatial_lower.vpf" to "79e94303a5c77e68df52d200893737268539f0df4c96828dc9c15ea0106bd45e",
        "libCore_MNN_JNI.so" to "fec5363885343072c9aaf395a8560b217def8600404fa2ab9c940509215e0bef",
        "libMNN.so" to "be7ad29454cfeecfb30399e32c3f600f963e69c7dd914f0001021fc78435249d",
        "libMNN_Express.so" to "e095c40a22d3dbb83894c74b3735db857e5137079109cab25797864921d4de57",
        "libSAudio.so" to "4e9dce869fa3591d8998469132e303e5f3867a706f82b053c62ba3db947b5d92",
        "libc++_shared.so" to "3e6d529147ffd66bd31fab85c8902b526abd1c06e43554ce64b97519e255e4b3",
        "libeffect0.so" to "648b76c0d1b8ea4590f26674ee5f5ea251e83e199a9e7f46dbb73e153a6a60b4",
        "libneaudioeffects.so" to "3f8e2eec659080cb8e90bbfc672d327a180e4e0b6c051818e38625c5f01fcbd1",
        "libviper4android.so" to "de5f26c7f257bab6e4c525d1eb669a3cfd69a62ae3a036facd54c8bdc44feafc",
        "libvipercreativecore.so" to "97b979d5f810a19cab2cd7b4bbd8fad31adfe359c1341eeffc48ba05059db477",
        "smartae.ncae" to "b4b927b0d494e9e726a7eac3ed0a81777eea3c0543a203879c6bf3898ec20e78",
        "viper_blackdiamond.irs" to "0260934cedd16b2ea95660dbc5f468714783f1a0a48e6d032bc187f8361ac5bd",
        "viper_blackdiamond_headset.irs" to "f914c3adc2143b71428d8fbbc0933e6275205f7bd5aef3c5d1a41243a4dfdd28"
    )
    @Volatile private var context:Context?=null
    @Volatile var runtimeReady=false
        private set
    fun configure(value:Context){context=value.applicationContext}
    private val processSupported by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull()=="arm64-v8a" &&
            runCatching { android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE) == 4096L }.getOrDefault(false)
    }
    fun supported() = processSupported
    private fun verified(target:File,expected:String):Boolean = runCatching {
        if(!target.isFile || target.length() !in 1L..128L*1024*1024)return@runCatching false
        val digest=MessageDigest.getInstance("SHA-256")
        target.inputStream().use{input->
            val buffer=ByteArray(32768)
            var total=0L
            while(true){
                val n=input.read(buffer);if(n<0)break
                total+=n;require(total<=128L*1024*1024)
                digest.update(buffer,0,n)
            }
        }
        digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==expected
    }.getOrDefault(false)

    @Synchronized fun file(name:String):File {
        val owner=checkNotNull(context)
        val expected=checkNotNull(hashes[name])
        val folder=owner.getDir("nlmusic-vendor-fx-v1",Context.MODE_PRIVATE)
        val target=File(folder,name)
        if(verified(target,expected))return target
        val tmp=File(folder,"$name.tmp")
        try{
            if(tmp.exists())check(tmp.delete())
            owner.assets.open("nlmusic-native/$name").use{input->
                tmp.outputStream().use{out->
                    val buffer=ByteArray(32768)
                    var total=0L
                    while(true){
                        val n=input.read(buffer);if(n<0)break
                        total+=n;require(total<=128L*1024*1024)
                        out.write(buffer,0,n)
                    }
                    out.fd.sync()
                }
            }
            check(verified(tmp,expected)){"原生组件校验失败"}
            check(tmp.setReadOnly())
            check(tmp.renameTo(target))
            return target
        }finally{tmp.delete()}
    }
    @Synchronized fun loadRuntime(){
        check(supported()){"原版厂商库仅支持已知的 arm64-v8a / 4KiB 页环境"}
        if(!runtimeReady){System.load(file("libc++_shared.so").absolutePath);runtimeReady=true}
    }
}
internal object NeteaseEngineLibraries {
    @Volatile private var ready=false
    fun configure(context:Context)=VendorEffectAssets.configure(context)
    fun available()=ready
    @Synchronized fun prepare(context:Context){
        if(ready)return
        configure(context);VendorEffectAssets.loadRuntime()
        System.load(VendorEffectAssets.file("libneaudioeffects.so").absolutePath)
        System.loadLibrary("currentmusic_netease_bridge")
        ready=true
    }
    private var smartDefinition: org.json.JSONObject? = null
    @Synchronized fun smartPreset(soundKey: String):NeteaseOriginalPreset {
        require(soundKey.matches(Regex("[0-9]{1,8}")))
        val root = smartDefinition ?: NcaeDecoder.decode(VendorEffectAssets.file("smartae.ncae").readBytes()).let {
            require(it.type == 1 && it.bytes.size <= 256 * 1024)
            org.json.JSONObject(it.bytes.toString(Charsets.UTF_8)).also { parsed -> smartDefinition = parsed }
        }
        val selected = root.optJSONObject(soundKey) ?: root.getJSONObject("0")
        val json = selected.toString()
        NeteasePresetParameters.fromJson(json)
        return NeteaseOriginalPreset(-110L,"网易云智能音效",1,json.toByteArray(Charsets.UTF_8))
    }
}
internal object KugouEngineLibraries {
    @Volatile private var ready=false
    @Volatile private var dtsReady=false
    fun configure(context:Context)=VendorEffectAssets.configure(context)
    fun available()=ready
    fun dtsAvailable()=dtsReady
    @Synchronized fun prepare(context:Context){
        if(ready)return
        configure(context);VendorEffectAssets.loadRuntime()
        for(name in listOf("libeffect0.so","libviper4android.so","libvipercreativecore.so"))
            System.load(VendorEffectAssets.file(name).absolutePath)
        System.loadLibrary("currentmusic_kugou_bridge")
        runCatching{com.kugou.common.player.kugouplayer.ViPERCreativeCore.nativeSetHardwareFtzEnabled(true)}
        ready=true
    }
    // Optional licensed DTS library and tuning resource must be provisioned, never fabricated.
    @Synchronized fun prepareDts(file:File){
        if(!dtsReady){System.load(file.absolutePath);dtsReady=true}
    }
}
