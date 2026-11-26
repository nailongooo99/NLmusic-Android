#!/usr/bin/env python3
"""Offline source contracts + REAL pure Kotlin/JVM transition policy tests (no SDK required).
Run from project root: python3 tests/check_2026_11_23_requests.py.
This does not replace an Android build or real-device audio/graphics profiling.
"""
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'app/src/main/java/com/apple/android/music'
def source(name): return (APP / name).read_text(encoding='utf-8')
settings = source('Screens.kt')
models = source('MusicModels.kt')
player = source('AudioPlayer.kt')
runtime = source('MusicRuntime.kt')
lyrics = source('FullPlayer.kt')
update = source('UpdateManager.kt')
main = source('MainActivity.kt')
cache = source('MusicResourceCache.kt')
net = source('InteractionNetworkGate.kt')
policy = source('NextTrackPolicy.kt')
sourceAdapters = source('MusicCatalogAdapters.kt')
readme = (ROOT / 'README.md').read_text(encoding='utf-8')
checks = {
    'package and Android 13 minimum preserved': 'applicationId = "com.apple.android.music"' in (ROOT / 'app/build.gradle.kts').read_text() and 'minSdk = 33' in (ROOT / 'app/build.gradle.kts').read_text(),
    'v3.0 version configured': 'versionName = "3.0"' in (ROOT / 'app/build.gradle.kts').read_text(),
    'manual update row removed': 'GlasmioListRow("检查更新"' not in settings and 'manualCheck' not in update,
    'announcement title short': 'AppListRow("公告"' in settings and '公告与更新' not in settings,
    'mandatory on-start version gate kept': 'suspend fun check()' in update,
    'Bluetooth default enabled': 'pauseOnBluetoothDisconnect: Boolean = true' in models and 'boolPreference("pauseOnBluetoothDisconnect", true)' in models,
    'Bluetooth corrected title': '蓝牙耳机断连时自动暂停播放' in settings and '蓝牙耳机断联时' not in settings,
    'source/network title short': '音源与网络' in settings,
    'CurrentMusic automatic default': 'autoSelectCurrentService: Boolean = true' in models and 'boolPreference("autoSelectCurrentService", true)' in models,
    'long URL wraps without mutating network endpoint': 'route.server.removeSuffix("/").chunked(16)' in settings and 'softWrap = true' in settings,
    'user transition choices present': 'enum class SongTransition' in models and all(x in models for x in ('NONE("无")','SMART("智能过渡")','CROSSFADE("淡入淡出")')),
    'transition default NONE persisted': 'transitionMode: SongTransition = SongTransition.NONE' in models and 'putString("transitionMode", next.transitionMode.name)' in models,
    'Glasmio native cascade choice': 'GlasmioCascadeChoiceRow("歌曲衔接"' in settings,
    'preload default enabled': 'preloadNext: Boolean = true' in models and 'boolPreference("preloadNext", true)' in models,
    'metered preload defaults disabled': 'preloadOnMetered: Boolean = false' in models and 'boolPreference("preloadOnMetered", false)' in models,
    'metered switch conditional': 'if (s.preloadNext)' in settings and '包括移动网络，会额外消耗流量' in settings,
    'preload uses same Media3 cache': 'MusicResourceCache.prefetch(context, resolved.playableUri, settings.preloadOnMetered)' in player and 'MusicResourceCache.audioCache(context)' in player,
    'background resolver does not replace business session': 'private suspend fun resolveForNextTrack' in runtime and 'onResolveNextTrack =' in runtime,
    'preload cancels on queue/settings change': 'preloadJob?.cancel()' in player and 'fun updateNextTrackSettings()' in player,
    'smart and fade use bounded equal-power mixing': 'NextTrackPolicy.durationMs' in player and 'NextTrackPolicy.gains' in player,
    'incoming player audio-focus controlled': 'requestAudioFocus = false' in player and 'updateAudioFocusPreference()' in player,
    'gesture observer never consumes pointer': 'PointerEventPass.Initial' in main and 'InteractionNetworkGate.startTouch()' in main,
    'suspend discretionary network metadata during touch': 'awaitIdleOnWorker()' in sourceAdapters and 'readLimited' in sourceAdapters,
    'suspend uploads while touching': 'InteractionNetworkGate.awaitIdleOnWorker()' in source('UserApiEngine.kt'),
    'suspend APK bytes while touching': 'InteractionNetworkGate.awaitIdleOnWorker()' in update,
    'suspend media cache prefetch while touching': 'InteractionNetworkGate.awaitIdle()' in cache,
    'preserve uninterrupted primary streaming': 'The active Media3 stream is deliberately' in net,
    'vsync karaoke timeline': 'withFrameNanos' in lyrics and 'player.positionForLyrics()' in lyrics,
    'single cached karaoke text overlay per frame': 'clipPath(lit) { drawText(layout, color = lyricInk) }' in lyrics and 'clipRect(left, bounds.top' not in lyrics,
    'word layout geometry cached in draw phase': 'Modifier.drawWithCache' in lyrics and 'layout.getPathForRange' in lyrics,
    'five liquid clarity levels persisted': 'glassClarityLevel: Int = 0' in models and 'putInt("glassClarityLevel"' in models and 'valueRange = 0f..4f' in settings,
    'liquid clarity conditionally visible': 'if (s.liquidGlassEnabled && !MusicRuntime.glassCompatibilityFallback' in settings,
    'Glasmio shader uses original blur at default': 'blurMultiplier: Float = 1f' in (ROOT/'glasmio-core/src/main/java/io/github/neoruaa/glasmio/core/GlassTokens.kt').read_text() and 'appearance.blurMultiplier.coerceIn(1f, 2.4f)' in (ROOT/'glasmio-glass/src/main/java/io/github/neoruaa/glasmio/glass/GlassSurface.kt').read_text(),
    'fixed user prompt retained': '请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip（https://github.com/NEORUAA/Glasmio 项目源码）、 coui-coui17.zip（ https://github.com/suqi8/coui  项目源码）文件中的样式为准' in readme,
}
for name, passed in checks.items(): print(('PASS' if passed else 'FAIL')+' '+name)
assert all(checks.values()), 'New requested feature source integration failed'

kotlin = shutil.which('kotlinc')
if kotlin:
    with tempfile.TemporaryDirectory(prefix='nailong_policy_test_') as d:
        dir = Path(d)
        for package in ('android/content', 'android/net', 'android/os'):
            (dir/package).mkdir(parents=True)
        (dir/'android/content/Context.kt').write_text('''package android.content
import android.net.ConnectivityManager
import android.os.PowerManager
open class Context {
 val net = ConnectivityManager()
 val power = PowerManager()
 @Suppress("UNCHECKED_CAST")
 fun <T: Any> getSystemService(type: Class<T>): T = when (type) {
  ConnectivityManager::class.java -> net as T
  PowerManager::class.java -> power as T
  else -> error("unknown service")
 }
}
''')
        (dir/'android/net/Network.kt').write_text('''package android.net
class Network
class NetworkCapabilities {
 var internet = true
 fun hasCapability(value: Int) = value == NET_CAPABILITY_INTERNET && internet
 companion object { const val NET_CAPABILITY_INTERNET=12 }
}
class ConnectivityManager {
 var networkAvailable = true
 var isActiveNetworkMetered = false
 var restrictBackgroundStatus = 0
 val activeNetwork: Network? get() = if (networkAvailable) Network() else null
 val capabilities = NetworkCapabilities()
 fun getNetworkCapabilities(network: Network?): NetworkCapabilities? = if (network != null) capabilities else null
 companion object { const val RESTRICT_BACKGROUND_STATUS_ENABLED=3 }
}
''')
        (dir/'android/os/PowerManager.kt').write_text('''package android.os
class PowerManager { var isPowerSaveMode = false }
''')
        (dir/'PolicyTest.kt').write_text('''package com.apple.android.music
import android.content.Context
import android.net.ConnectivityManager
import kotlin.math.abs
enum class SongTransition { NONE, SMART, CROSSFADE }
object MusicRuntime { var isForeground=true }
fun main() {
 val ctx=Context()
 check(NextTrackPolicy.canPreload(ctx, false))
 ctx.net.isActiveNetworkMetered=true
 check(!NextTrackPolicy.canPreload(ctx, false))
 check(NextTrackPolicy.canPreload(ctx, true))
 ctx.net.isActiveNetworkMetered=false
 ctx.power.isPowerSaveMode=true
 check(!NextTrackPolicy.canPreload(ctx, true))
 ctx.power.isPowerSaveMode=false
 ctx.net.capabilities.internet=false
 check(!NextTrackPolicy.canPreload(ctx, true))
 ctx.net.capabilities.internet=true
 ctx.net.networkAvailable=false
 check(!NextTrackPolicy.canPreload(ctx, true))
 ctx.net.networkAvailable=true
 ctx.net.restrictBackgroundStatus=ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
 MusicRuntime.isForeground=false
 check(!NextTrackPolicy.canPreload(ctx, true))
 MusicRuntime.isForeground=true
 check(NextTrackPolicy.canPreload(ctx, true))
 check(NextTrackPolicy.durationMs(SongTransition.NONE,180_000,180_000)==0L)
 check(NextTrackPolicy.durationMs(SongTransition.SMART,180_000,180_000)==5000L)
 check(NextTrackPolicy.durationMs(SongTransition.CROSSFADE,180_000,180_000)==3500L)
 check(NextTrackPolicy.durationMs(SongTransition.SMART,6000,6000)==2000L)
 check(NextTrackPolicy.durationMs(SongTransition.SMART,1000,180_000)==0L)
 val (a,b)=NextTrackPolicy.gains(0f)
 check(abs(a-1f)<.0001f && abs(b)<.0001f)
 val (c,e)=NextTrackPolicy.gains(.5f)
 check(abs(c-e)<.0001f && abs(c*c+e*e-1f)<.001f)
 val (f,g)=NextTrackPolicy.gains(1f)
 check(abs(f)<.0001f && abs(g-1f)<.0001f)
 check(NextTrackPolicy.gains(-2f)==NextTrackPolicy.gains(0f))
 check(NextTrackPolicy.gains(2f)==NextTrackPolicy.gains(1f))
 println("PASS 18 Kotlin/JVM runtime assertions for NextTrackPolicy")
}
''')
        jar = dir/'policy-tests.jar'
        cmd=[kotlin, str(APP/'NextTrackPolicy.kt'),str(dir/'android/content/Context.kt'),
            str(dir/'android/net/Network.kt'),str(dir/'android/os/PowerManager.kt'),
            str(dir/'PolicyTest.kt'),'-include-runtime','-d',str(jar)]
        built=subprocess.run(cmd,capture_output=True,text=True,timeout=100)
        if built.returncode!=0:
            print(built.stderr)
            raise SystemExit('Kotlin/JVM policy compilation failed')
        ran=subprocess.run(['java','-jar',str(jar)],capture_output=True,text=True,timeout=20)
        if ran.returncode!=0:
            print(ran.stderr)
            raise SystemExit('Kotlin/JVM policy test failed')
        print(ran.stdout.strip())
else: print('SKIP Kotlin policy runtime test: kotlinc unavailable')
print(f'PASS {len(checks)} new requested-feature source checks. Android APK and real-device performance remain unverified.')
