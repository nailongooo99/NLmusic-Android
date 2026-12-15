package com.apple.android.music

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.net.Uri
import android.view.FrameMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.Window
import android.view.WindowManager
import android.widget.*
import androidx.compose.runtime.*
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

internal object DebugRender {
    var disableMaterial by mutableStateOf(false)
    var pauseDecoration by mutableStateOf(false)
    var uiScale by mutableIntStateOf(0)
    var refresh by mutableIntStateOf(-1)
    var glassClarity by mutableIntStateOf(-1)
    var dispersionPercent by mutableIntStateOf(100)
    var refractionPercent by mutableIntStateOf(100)
    var lyricSpeed by mutableIntStateOf(0)
    var lyricIntensity by mutableIntStateOf(-1)
    fun lyrics(value:PlayerLyricPreferences)=value.copy(
        animationSpeed=lyricSpeed.takeIf{it>0}?:value.animationSpeed,
        animationIntensity=lyricIntensity.takeIf{it>=0}?:value.animationIntensity)
    fun reset(){
        disableMaterial=false;pauseDecoration=false;uiScale=0;refresh=-1;glassClarity=-1
        dispersionPercent=100;refractionPercent=100;lyricSpeed=0;lyricIntensity=-1;DebugFold.simulation=null;DebugFold.position=.5f
    }
}

/** Counts submitted window frames with FrameMetrics. Screen mode Hz and rendered FPS
 * are different measurements. No callback is registered outside an open debug session. */
internal object DeveloperOverlay {
    private var activity=WeakReference<Activity>(null)
    private var view:LinearLayout?=null
    private var manager:WindowManager?=null
    private var params:WindowManager.LayoutParams?=null
    private var thread:HandlerThread?=null
    private var listener:Window.OnFrameMetricsAvailableListener?=null
    private var measuredWindow:Window?=null
    private var status:TextView?=null
    private val main=Handler(Looper.getMainLooper())
    private val frames=AtomicLong()
    private val nanos=AtomicLong()
    private val slow=AtomicLong()
    private val frameBudgetNanos=AtomicLong(16_666_667L)
    private val measureNanos=AtomicLong()
    private val drawNanos=AtomicLong()
    private val gpuNanos=AtomicLong()
    private val peakNanos=AtomicLong()
    private fun resetFramePhases(){
        measureNanos.set(0);drawNanos.set(0);gpuNanos.set(0);peakNanos.set(0)
    }
    private val dropped=AtomicLong()
    private var sampleAt=0L
    private var watermarkHost:android.view.View?=null
    private var watermark:android.graphics.drawable.Drawable?=null
    private val watermarkLayout=android.view.View.OnLayoutChangeListener { v,_,_,_,_,_,_,_,_ ->
        watermark?.setBounds(0,0,v.width,v.height)
    }
    private fun attachWatermark(owner:Activity){
        detachWatermark()
        val host=owner.window.decorView
        val mark=object:android.graphics.drawable.Drawable(){
            private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply{
                textSize=13f*owner.resources.displayMetrics.scaledDensity
                typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
                color=android.graphics.Color.WHITE
                setShadowLayer(1f,0f,0f,0x66000000)
                alpha=65
            }
            override fun draw(canvas:android.graphics.Canvas){
                val w=bounds.width().toFloat();val h=bounds.height().toFloat()
                val edge=kotlin.math.hypot(w.toDouble(),h.toDouble()).toFloat()
                val text="NLmusic测试版·不代表最终品质"
                val step=paint.measureText(text)+40f*owner.resources.displayMetrics.density
                val row=88f*owner.resources.displayMetrics.density
                canvas.save();canvas.rotate(-25f,w/2,h/2)
                var y=-edge;var index=0
                while(y<h+edge){
                    var x=-edge+if(index%2==0)0f else step/2
                    while(x<w+edge){canvas.drawText(text,x,y,paint);x+=step}
                    y+=row;index++
                }
                canvas.restore()
            }
            override fun setAlpha(alpha:Int){paint.alpha=alpha;invalidateSelf()}
            override fun setColorFilter(filter:android.graphics.ColorFilter?){paint.colorFilter=filter;invalidateSelf()}
            @Suppress("DEPRECATION") override fun getOpacity()=android.graphics.PixelFormat.TRANSLUCENT
        }
        watermarkHost=host;watermark=mark
        mark.setBounds(0,0,host.width,host.height);host.overlay.add(mark)
        host.addOnLayoutChangeListener(watermarkLayout)
    }
    private fun detachWatermark(){
        watermarkHost?.let{host->watermark?.let{host.overlay.remove(it)};host.removeOnLayoutChangeListener(watermarkLayout)}
        watermarkHost=null;watermark=null
    }
    private var previousRx=-1L
    private var previousTx=-1L
    private var previousTransport=""
    private fun resetTraffic(){previousRx=-1;previousTx=-1;previousTransport=""}
    private fun traffic(owner:Activity,dt:Long):String{
        val rx=android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())
        val tx=android.net.TrafficStats.getUidTxBytes(android.os.Process.myUid())
        val cm=owner.getSystemService(android.net.ConnectivityManager::class.java)
        val caps=cm?.getNetworkCapabilities(cm.activeNetwork)
        val transport=when{
            caps==null->"离线/未知"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)->"VPN/未知"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)&&!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)->"Wi-Fi"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)&&!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)->"移动数据"
            else->"其他/混合"
        }
        val valid=rx>=0&&tx>=0&&previousRx>=0&&previousTx>=0&&rx>=previousRx&&tx>=previousTx&&transport==previousTransport
        fun size(bytes:Long)=android.text.format.Formatter.formatShortFileSize(owner,bytes)
        val rate=if(valid)"↓ ${size((rx-previousRx)*1000/dt)}/s  ↑ ${size((tx-previousTx)*1000/dt)}/s" else "等待有效采样"
        previousRx=rx;previousTx=tx;previousTransport=transport
        return "当前默认网络：$transport · $rate\nUID 累计：${if(rx>=0)size(rx) else "不可用"} / ${if(tx>=0)size(tx) else "不可用"}\n速率为本应用 UID 合计，非各网络独立计数。"
    }
    private var awaitingPermission=false
    private var minimized=false
    private val update=object:Runnable{
        override fun run(){
            val label=status?:return
            if(minimized){resetTraffic();frames.set(0);nanos.set(0);slow.set(0);dropped.set(0);resetFramePhases();sampleAt=SystemClock.elapsedRealtime();main.postDelayed(this,1000L);return}
            val now=SystemClock.elapsedRealtime()
            val dt=(now-sampleAt).coerceAtLeast(1)
            sampleAt=now
            val count=frames.getAndSet(0);val total=nanos.getAndSet(0)
            val hz=activity.get()?.display?.refreshRate?:0f
            frameBudgetNanos.set(EffectRuntimePolicy.frameBudget(0,hz))
            val actual=DebugFold.actual;val effective=DebugFold.effective
            val avg=if(count>0)total/count/1e6 else 0.0
            val fold=effective?.bounds?.let{"${it.left.roundToInt()},${it.top.roundToInt()}–${it.right.roundToInt()},${it.bottom.roundToInt()}"}?:"无"
            val heap=Runtime.getRuntime().let{(it.totalMemory()-it.freeMemory())/1024/1024}
            val measureMs=measureNanos.getAndSet(0)/1e6/count.coerceAtLeast(1)
            val drawMs=drawNanos.getAndSet(0)/1e6/count.coerceAtLeast(1)
            val gpuMs=gpuNanos.getAndSet(0)/1e6/count.coerceAtLeast(1)
            val peakMs=peakNanos.getAndSet(0)/1e6
            val over=slow.getAndSet(0)
            val lost=dropped.getAndSet(0)
            label.text=buildString{
                appendLine("屏幕模式：${"%.1f".format(hz)} Hz")
                appendLine("窗口实际提交：${"%.1f".format(count*1000.0/dt)} fps")
                appendLine("平均帧耗时：${"%.2f".format(avg)} ms · 超帧预算 $over · 监听丢帧 $lost")
                appendLine("布局 ${"%.2f".format(measureMs)}ms · 绘制 ${"%.2f".format(drawMs)}ms · GPU ${"%.2f".format(gpuMs)}ms")
                appendLine("区间峰值 ${"%.2f".format(peakMs)}ms · 超预算比例 ${if(count>0) "%.1f".format(100.0*over/count) else "0"}%")
                appendLine("真实姿态：${actual.posture} · 当前姿态：${effective.posture}")
                appendLine("折痕窗口坐标：$fold · 遮挡=${effective?.occluding==true}")
                appendLine("Java 堆：${heap} MiB / ${Runtime.getRuntime().maxMemory()/1024/1024} MiB · 音效：${VendorAudioEffects.status}")
                val nativeHeap=android.os.Debug.getNativeHeapAllocatedSize()/1024/1024
                appendLine("Native 堆：${nativeHeap} MiB · 线程：${Thread.activeCount()}")
                appendLine("窗口：${activity.get()?.windowManager?.currentWindowMetrics?.bounds?.let{"${it.width()}×${it.height()}"} ?: "未知"} px")
                appendLine("系统：${android.os.Build.VERSION.SDK_INT} · ABI：${android.os.Build.SUPPORTED_ABIS.joinToString()}")
                val owner=activity.get()
                if(owner!=null){
                    val player=MusicRuntime.player(owner.applicationContext)
                    appendLine(traffic(owner,dt))
                    val track=player.track
                    appendLine("播放：${if(player.playing)"播放中" else if(player.buffering)"缓冲中" else "暂停"} · ${player.playbackSpeed}x")
                    appendLine("歌曲：${track?.title.orEmpty()} / ${track?.artist.orEmpty()} · ${track?.platform?.title.orEmpty()}")
                }
                appendLine("网络：${SourceRouteDiagnostics.snapshot()}")
                append("预判：${NextAddressDiagnostics.snapshot()}")
            }
            RuntimeLog.event("debug.metrics","frames=$count intervalMs=$dt avgFrameMs=$avg refreshHz=$hz overBudget=$over droppedCallbacks=$lost layoutMs=$measureMs drawMs=$drawMs gpuMs=$gpuMs peakMs=$peakMs javaHeapMiB=$heap posture=${effective.posture}")
            main.postDelayed(this,1000L)
        }
    }
    fun request(owner:Activity){
        activity=WeakReference(owner)
        if(view!=null){hide();return}
        if(!Settings.canDrawOverlays(owner)){
            awaitingPermission=true
            try{owner.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:${owner.packageName}")))}
            catch(_:Exception){awaitingPermission=false;Toast.makeText(owner,"系统不允许悬浮窗",Toast.LENGTH_LONG).show()}
            return
        }
        show(owner)
    }
    fun resumed(owner:Activity){
        if(awaitingPermission){
            awaitingPermission=false
            if(Settings.canDrawOverlays(owner))show(owner)
        }
        if(view!=null){activity=WeakReference(owner);runCatching{attachMetrics(owner);attachWatermark(owner)}.onFailure{detachMetrics();detachWatermark()}}
    }
    fun pause(owner:Activity){if(activity.get()===owner){detachMetrics();detachWatermark();resetTraffic()}}
    private fun attachMetrics(owner:Activity){
        detachMetrics()
        val worker=HandlerThread("NLmusic-frame-metrics").apply{start()}
        thread=worker
        val callback=Window.OnFrameMetricsAvailableListener{_,metrics,drop->
            val t=metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if(t>=0){
                frames.incrementAndGet();nanos.addAndGet(t)
                val deadline=metrics.getMetric(FrameMetrics.DEADLINE).takeIf{it>0}?:frameBudgetNanos.get()
                if(t>deadline)slow.incrementAndGet()
                measureNanos.addAndGet(metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION).coerceAtLeast(0))
                drawNanos.addAndGet(metrics.getMetric(FrameMetrics.DRAW_DURATION).coerceAtLeast(0))
                gpuNanos.addAndGet(metrics.getMetric(FrameMetrics.GPU_DURATION).coerceAtLeast(0))
                peakNanos.accumulateAndGet(t){a,b->maxOf(a,b)}
            }
            dropped.addAndGet(drop.toLong())
        }
        listener=callback;measuredWindow=owner.window
        owner.window.addOnFrameMetricsAvailableListener(callback,Handler(worker.looper))
    }
    private fun detachMetrics(){
        val l=listener
        if(l!=null)runCatching{measuredWindow?.removeOnFrameMetricsAvailableListener(l)}
        listener=null;measuredWindow=null
        thread?.quitSafely();thread=null
    }
    private fun show(owner:Activity){
        if(view!=null)return
        val ctx=owner.applicationContext
        val wm=ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        manager=wm
        val density=ctx.resources.displayMetrics.density
        fun dp(n:Int)=(n*density+.5f).toInt()
        val panel=LinearLayout(ctx).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            background=android.graphics.drawable.GradientDrawable().apply{
                setColor(0xee182125.toInt());cornerRadius=dp(18).toFloat()
                setStroke(dp(1),0xff728487.toInt())
            }
        }
        val bounds=wm.currentWindowMetrics.bounds
        val lp=WindowManager.LayoutParams(
            minOf(dp(350),bounds.width()-dp(16)).coerceAtLeast(dp(160)),
            minOf(dp(480),bounds.height()-dp(32)).coerceAtLeast(dp(180)),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.START;x=dp(8);y=dp(56)}
        params=lp
        fun text(value:String,size:Float=13f)=TextView(ctx).apply{this.text=value;textSize=size;setTextColor(android.graphics.Color.WHITE)}
        val title=text("NLmusic · 开发调试（拖动）",16f)
        var dx=0f;var dy=0f;var x=0;var y=0
        title.setOnTouchListener{_,event->
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{dx=event.rawX;dy=event.rawY;x=lp.x;y=lp.y;true}
                MotionEvent.ACTION_MOVE->{
                    val b=wm.currentWindowMetrics.bounds
                    lp.x=(x+event.rawX-dx).toInt().coerceIn(0,(b.width()-lp.width).coerceAtLeast(0))
                    lp.y=(y+event.rawY-dy).toInt().coerceIn(0,(b.height()-dp(48)).coerceAtLeast(0))
                    runCatching{wm.updateViewLayout(panel,lp)};true}
                else->true
            }
        }
        panel.addView(title)
        val sc=ScrollView(ctx)
        val body=LinearLayout(ctx).apply{orientation=LinearLayout.VERTICAL}
        val readout=text("正在测量…");status=readout
        body.addView(readout)
        fun button(label:String,action:()->Unit){body.addView(Button(ctx).apply{text=label;setOnClickListener{action()}})}
        fun toggle(label:String,initial:Boolean,change:(Boolean)->Unit){
            body.addView(Switch(ctx).apply{text=label;setTextColor(android.graphics.Color.WHITE);isChecked=initial;setOnCheckedChangeListener{_,v->change(v)}})
        }
        fun slider(label:String,min:Int,max:Int,initial:Int,change:(Int)->Unit){
            val name=text("$label：$initial");body.addView(name)
            body.addView(SeekBar(ctx).apply{
                this.max=max-min;progress=(initial-min).coerceIn(0,this.max)
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                    override fun onProgressChanged(bar:SeekBar?,p:Int,fromUser:Boolean){if(fromUser){name.text="$label：${p+min}";change(p+min)}}
                    override fun onStartTrackingTouch(bar:SeekBar?){}
                    override fun onStopTrackingTouch(bar:SeekBar?){}
                })
            })
        }
        val user=MusicRuntime.user(ctx)
        var normalX=lp.x;var normalY=lp.y
        val minimize=Button(ctx).apply{text="缩小"}
        fun resizeWindow(small:Boolean){
            minimized=small
            val b=wm.currentWindowMetrics.bounds
            if(small){
                normalX=lp.x;normalY=lp.y
                title.visibility=android.view.View.GONE;sc.visibility=android.view.View.GONE
                minimize.text="调试"
                panel.setPadding(dp(2),dp(2),dp(2),dp(2))
                lp.width=dp(72);lp.height=dp(54)
                lp.x=(b.width()-lp.width-dp(6)).coerceAtLeast(0)
                lp.y=lp.y.coerceIn(0,(b.height()-lp.height).coerceAtLeast(0))
            }else{
                title.visibility=android.view.View.VISIBLE;sc.visibility=android.view.View.VISIBLE
                minimize.text="缩小"
                panel.setPadding(dp(12),dp(8),dp(12),dp(8))
                lp.width=minOf(dp(350),b.width()-dp(16)).coerceAtLeast(dp(160))
                lp.height=minOf(dp(480),b.height()-dp(32)).coerceAtLeast(dp(180))
                lp.x=normalX.coerceIn(0,(b.width()-lp.width).coerceAtLeast(0))
                lp.y=normalY.coerceIn(0,(b.height()-lp.height).coerceAtLeast(0))
                frames.set(0);nanos.set(0);slow.set(0);dropped.set(0);resetFramePhases()
                sampleAt=SystemClock.elapsedRealtime()
            }
            runCatching{wm.updateViewLayout(panel,lp)}
        }
        minimize.setOnClickListener{resizeWindow(!minimized)}
        panel.addView(minimize,LinearLayout.LayoutParams(-1,-2))
        // 调试日志开关在后台执行，避免同步磁盘 IO 阻塞触摸。
        val logSwitch=Switch(ctx).apply{
            text="全局详细运行日志";setTextColor(android.graphics.Color.WHITE)
            isChecked=RuntimeLog.enabledFast()
            setOnCheckedChangeListener{_,enabled->
                isEnabled=false
                kotlin.concurrent.thread(name="NLmusic-debug-log-config"){
                    val ok=runCatching{RuntimeLog.setEnabled(enabled)}.isSuccess
                    main.post{
                        isEnabled=true
                        if(!ok)Toast.makeText(ctx,"日志设置失败，请在设置中重试",Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        body.addView(logSwitch)
        body.addView(text("播放器与音频处理"))
        button("暂停/继续当前歌曲"){
            val player=MusicRuntime.player(ctx)
            if(player.playing)player.pause() else player.playCurrent()
        }
        button("恢复 1× 播放速度"){MusicRuntime.player(ctx).changePlaybackSpeed(1f)}
        button("记录当前歌曲与播放状态"){
            val player=MusicRuntime.player(ctx)
            player.track?.let{RuntimeLog.track("debug.playback",it,"playing=${player.playing} buffering=${player.buffering} speed=${player.playbackSpeed}")}
        }
        button("记录当前设备与渲染诊断"){
            RuntimeLog.event("debug.snapshot","${readout.text}")
            Toast.makeText(ctx,"已请求记录当前诊断（须开启全局日志）",Toast.LENGTH_SHORT).show()
        }
        toggle("暂停玻璃/模糊材质",DebugRender.disableMaterial){DebugRender.disableMaterial=it}
        toggle("暂停装饰动画",DebugRender.pauseDecoration){DebugRender.pauseDecoration=it}
        slider("UI 缩放 %",70,130,DebugRender.uiScale.takeIf{it>0}?:user.settings.uiScalePercent){DebugRender.uiScale=it}
        slider("请求刷新率（0=系统）",0,144,(DebugRender.refresh.takeIf{it>=0}?:user.settings.refreshRateHz).coerceIn(0,144)){DebugRender.refresh=it}
        slider("玻璃清晰度",0,4,DebugRender.glassClarity.takeIf{it>=0}?:user.settings.glassClarityLevel){DebugRender.glassClarity=it}
        slider("液态玻璃色散强度 %",0,150,DebugRender.dispersionPercent){DebugRender.dispersionPercent=it}
        slider("液态玻璃折射强度 %",0,150,DebugRender.refractionPercent){DebugRender.refractionPercent=it}
        body.addView(text("光学调节用于 Glasmio/iOS 自定义镜头；COUI 保留自身材质。"))
        slider("歌词动画速度",25,200,DebugRender.lyricSpeed.takeIf{it>0}?:user.settings.playerLyrics.animationSpeed){DebugRender.lyricSpeed=it}
        slider("歌词动画强度",0,100,DebugRender.lyricIntensity.takeIf{it>=0}?:user.settings.playerLyrics.animationIntensity){DebugRender.lyricIntensity=it}
        body.addView(text("折叠屏模拟（不改变系统实际姿态）"))
        button("使用真实设备"){DebugFold.simulation=null}
        for(p in Posture.entries)button(p.name){DebugFold.simulation=p}
        slider("模拟折痕位置 %",30,70,(DebugFold.position*100).roundToInt()){DebugFold.position=it/100f}
        button("恢复原始渲染参数"){DebugRender.reset()}
        button("关闭调试浮窗"){hide()}
        sc.addView(body);panel.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
        try{
            wm.addView(panel,lp);view=panel
            attachMetrics(owner);attachWatermark(owner);resetTraffic();sampleAt=SystemClock.elapsedRealtime();main.post(update)
        }catch(e:Exception){
            status=null;runCatching{wm.removeView(panel)};view=null;detachMetrics();detachWatermark()
            Toast.makeText(owner,"调试浮窗不可用，请检查系统悬浮窗限制",Toast.LENGTH_LONG).show()
        }
    }
    fun hide(){
        main.removeCallbacks(update);detachMetrics();detachWatermark();resetTraffic()
        view?.let{runCatching{manager?.removeView(it)}}
        view=null;status=null;params=null;manager=null;minimized=false;DebugRender.reset()
    }
}

/** Privacy-preserving actual connection metadata; never print URLs, tokens or headers. */
internal object SourceRouteDiagnostics{
    @Volatile private var detail="尚未建立音源连接"
    fun record(route:String,phase:String,ms:Long=0,code:Int?=null){
        detail="$route / $phase${if(ms>0)" / ${ms}ms" else ""}${if(code!=null)" / HTTP $code" else ""}"
    }
    fun snapshot()=detail
}
internal object NextAddressDiagnostics{
    @Volatile private var detail="等待预判"
    fun record(value:String){detail=value}
    fun snapshot()=detail
}
