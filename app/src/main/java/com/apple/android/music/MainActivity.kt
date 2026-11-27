package com.apple.android.music

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.isSystemInDarkTheme
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.basic.rememberToolbarSearchState
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberSidebarBackgroundExtensionBackdrop
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    private val glassStore by lazy(LazyThreadSafetyMode.NONE) {
        AndroidGlassStartupStore(getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE))
    }
    private var bootPending = false
    private val couiStore by lazy { couiGuardStore(applicationContext) }

    override fun onStart() {
        super.onStart()
        MusicRuntime.onForegroundChanged(applicationContext, true)
        // Returning from the background can trigger more GPU work; arm the guard again
        // before the first foreground frame if glass was already active.
        if (MusicRuntime.glassStartupReady && !MusicRuntime.glassCompatibilityFallback &&
            !GlassStartupGuard.arm(glassStore)) {
            MusicRuntime.glassStartupReady = false
            MusicRuntime.glassCompatibilityFallback = true
            android.util.Log.w("NailongMusic", "Cannot protect glass resume; using compatibility material")
        }
        // Do not construct Media3/SQLite/player before the first safe Compose frame.
        if (MusicRuntime.couiBlurReady && !MusicRuntime.couiCompatibilityFallback &&
            !GlassStartupGuard.arm(couiStore)) {
            MusicRuntime.couiBlurReady = false
            MusicRuntime.couiCompatibilityFallback = true
        }
        MusicRuntime.syncExistingPlayerVolume()
    }

    override fun onStop() {
        // A normal Activity background/rotation is not a startup crash. Native crashes
        // skip onStop, so they leave the pending marker for the next cold launch.
        if (bootPending) {
            AppStartupGuard.finish(glassStore)
            bootPending = false
        }
        // Normal backgrounding is not a rendering failure. A fatal native/driver crash
        // kills the process without calling this lifecycle method, leaving PENDING set.
        if (MusicRuntime.glassStartupReady && !MusicRuntime.glassCompatibilityFallback) {
            GlassStartupGuard.finishNormalSession(glassStore)
        }
        if (MusicRuntime.couiBlurReady)
            GlassStartupGuard.finishNormalSession(couiStore)
        MusicRuntime.persistExistingPlayerProgress()
        MusicRuntime.onForegroundChanged(applicationContext, false)
        super.onStop()
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) ActivityAnalytics.endSession()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A fresh launch restores COUI's opt-in; background/resume and rotation do not.
        MusicRuntime.restoreCouiBlurForLaunch(applicationContext, freshActivity = savedInstanceState == null)
        // Independent boot marker: catches interrupted intro/first-screen composition,
        // including cases that never reached the original glass guard.
        MusicRuntime.startupCompatibilityFallback = AppStartupGuard.recoverOnLaunch(glassStore)
        if (AppStartupGuard.prepareDownloadIcuRepair(glassStore))
            MusicRuntime.startupCompatibilityFallback = true
        MusicRuntime.startupEmergencyMode = AppStartupGuard.isEmergency(glassStore)
        bootPending = AppStartupGuard.begin(glassStore)
        if (!bootPending) MusicRuntime.startupCompatibilityFallback = true
        MusicRuntime.glassStartupReady = false
        MusicRuntime.couiBlurReady = false
        MusicRuntime.couiCompatibilityFallback = GlassStartupGuard.recoverOnLaunch(couiStore)
        MusicRuntime.glassCompatibilityFallback =
            GlassStartupGuard.recoverOnLaunch(glassStore) || MusicRuntime.startupCompatibilityFallback
        if (MusicRuntime.startupCompatibilityFallback) {
            android.util.Log.w("NailongMusic", "Interrupted first screen detected; simple startup and opaque material selected")
        } else if (MusicRuntime.glassCompatibilityFallback) {
            android.util.Log.w("NailongMusic", "Recovered an incomplete glass session: compatible material active")
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        setContent {
            NailongApplication(onFirstScreenStable = {
                if (bootPending && AppStartupGuard.finish(glassStore)) bootPending = false
            })
        }
    }
}

@Composable
private fun NailongApplication(onFirstScreenStable: () -> Unit) {
    val earlyContext = LocalContext.current
    val earlyTheme = remember(earlyContext.applicationContext) {
        runCatching {
            earlyContext.getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
                .getString("theme", "跟随系统")
        }.getOrNull()
    }
    val earlyColorOs = remember(earlyContext.applicationContext) {
        runCatching {
            earlyContext.getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
                .getString("uiStyle", "ColorOS流体") != "iOS液态玻璃"
        }.getOrDefault(true)
    }
    val earlyDark = when (earlyTheme) {
        "亮色" -> false
        "暗色" -> true
        else -> isSystemInDarkTheme()
    }
    // Deliberately shader-free startup frame: use the same neutral contrast as COUI.
    val earlyBackground = if (!earlyColorOs) Color(0xFFF8F7F2)
        else if (earlyDark) Color(0xFF000000) else Color(0xFFF0F1F2)
    val earlyForeground = if (!earlyColorOs) Color(0xFF263C42)
        else if (earlyDark) Color(0xE6FFFFFF) else Color(0xE6000000)
    val earlySecondary = if (!earlyColorOs) Color(0xFF526168)
        else if (earlyDark) Color(0x99FFFFFF) else Color(0x99000000)
    // Two interrupted cold starts, including one in safe mode, require a user-controlled
    // recovery attempt. This screen does NOT initialize Media3, Glasmio, or shaders.
    var tryCompatibleUi by rememberSaveable { mutableStateOf(false) }
    if (MusicRuntime.startupEmergencyMode && !tryCompatibleUi) {
        Column(Modifier.fillMaxSize().background(earlyBackground)
            .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text("奶龙音乐 · 安全启动", color = earlyForeground, fontSize = 24.sp)
            Spacer(Modifier.height(16.dp))
            Text("检测到连续启动中断。已关闭自定义开屏动画和液态玻璃。为避免反复闪退，暂不自动加载复杂界面。",
                color = earlyForeground)
            Spacer(Modifier.height(12.dp))
            Text("建议使用 adb logcat 导出闪退原因；不会清除歌单、收藏或音源设置。",
                color = earlySecondary)
            Spacer(Modifier.height(22.dp))
            Button(onClick = { tryCompatibleUi = true }) { Text("尝试进入兼容界面") }
        }
        return
    }
    // Render one completely plain frame before initializing any player or Glasmio tree.
    // In particular, the first frame must not touch custom animation/shader code.
    var plainFrameShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withFrameNanos { }; plainFrameShown = true }
    if (!plainFrameShown) {
        Box(Modifier.fillMaxSize().background(earlyBackground),
            contentAlignment = Alignment.Center) {
            Text("奶龙音乐", color = earlyForeground, fontSize = 24.sp)
        }
        return
    }
    val context = LocalContext.current
    val user = remember(context.applicationContext) {
        try { MusicRuntime.user(context.applicationContext) }
        catch (error: Exception) {
            android.util.Log.e("NailongMusic", "UserData initialization failed", error)
            null
        } catch (error: LinkageError) {
            android.util.Log.e("NailongMusic", "UserData class initialization failed", error)
            null
        }
    }
    if (user == null) {
        Box(Modifier.fillMaxSize().background(earlyBackground), contentAlignment = Alignment.Center) {
            Text("本地设置初始化异常，请导出 Logcat 日志排查。音乐数据未被清除。", color = earlyForeground,
                modifier = Modifier.padding(24.dp))
        }
        return
    }
    val player = remember(context.applicationContext) {
        try { MusicRuntime.player(context.applicationContext) }
        catch (error: Exception) {
            android.util.Log.e("NailongMusic", "Audio player initialization failed", error)
            null
        }
    }
    if (player == null) {
        Box(Modifier.fillMaxSize().background(earlyBackground),
            contentAlignment = Alignment.Center) {
            Text("播放器初始化异常，请导出 Logcat 日志排查。", color = earlyForeground)
        }
        return
    }
    val updater = remember(context.applicationContext) { UpdateManager(context.applicationContext) }
    val announcement = remember(context.applicationContext) { AnnouncementRepository(context.applicationContext) }
    val announcementScope = rememberCoroutineScope()
    var introCompleted by remember { mutableStateOf(false) }
    val completeBoot by rememberUpdatedState(onFirstScreenStable)
    // Clear the startup marker only after the route has composed, the optional intro
    // has finished, and extra frames have passed. A flash-crash leaves it armed.
    LaunchedEffect(updater.gate, user.dataLoaded, introCompleted, MusicRuntime.isForeground) {
        val contentIsReady = when (updater.gate) {
            is VersionGate.Required -> true
            VersionGate.Ready -> user.dataLoaded && introCompleted
            VersionGate.Checking -> false
        }
        if (contentIsReady && MusicRuntime.isForeground) {
            repeat(2) { withFrameNanos { } }
            delay(600)
            if (MusicRuntime.isForeground) completeBoot()
        }
    }
    // Version validation keeps its original priority. Defer nonessential probes and
    // announcement traffic until the actual first screen has finished drawing.
    LaunchedEffect(updater) { updater.check() }
    var startupProbeStarted by remember { mutableStateOf(false) }
    var startupAnnouncementChecked by remember { mutableStateOf(false) }
    LaunchedEffect(user, introCompleted, updater.gate, MusicRuntime.isForeground) {
        if (!startupProbeStarted && introCompleted && updater.gate is VersionGate.Ready && MusicRuntime.isForeground) {
            delay(2_000L)
            InteractionNetworkGate.awaitIdle()
            startupProbeStarted = true
            MusicRuntime.preselectCurrentService(context.applicationContext)
        }
    }
    LaunchedEffect(announcement, introCompleted, updater.gate, MusicRuntime.isForeground) {
        if (!startupAnnouncementChecked && introCompleted && updater.gate is VersionGate.Ready &&
            MusicRuntime.isForeground && !MusicRuntime.startupCompatibilityFallback) {
            delay(1_000L)
            InteractionNetworkGate.awaitIdle()
            announcement.check()
            startupAnnouncementChecked = true
        }
    }

    // MediaPlaybackService is the sole progress publisher, including in the background.
    // Activity recomposition must never launch an independent media polling loop.
    LaunchedEffect(player, user, user.dataLoaded) {
        // Avoid reading an empty list before UserData has restored previous sessions.
        if (user.dataLoaded) runCatching { player.restoreLastTrack(user.recent.firstOrNull()) }
            .onFailure { android.util.Log.e("NailongMusic", "Track restore failed", it) }
    }
    LaunchedEffect(user, user.settings.desktop, introCompleted) {
        // A disabled overlay does not need its own window/handler at cold startup.
        // Settings changes already apply the off transition via UserData.updateSettings.
        if (!introCompleted || !user.settings.desktop.enabled) return@LaunchedEffect
        // OEM overlay restrictions must not kill the whole music application at boot.
        runCatching {
            MusicRuntime.desktopLyrics(context.applicationContext).applySettings(user.settings.desktop)
        }.onFailure { android.util.Log.w("NailongMusic", "Desktop lyrics unavailable", it) }
    }

    val colorOsStyle = user.settings.uiStyle == "ColorOS流体"
    val liquidGlassEnabled = !colorOsStyle && user.settings.liquidGlassEnabled &&
        MusicRuntime.glassStartupReady && !MusicRuntime.glassCompatibilityFallback
    // Load the music/settings shell using the opaque Glasmio material first. Only after
    // the root route exists and frames have passed do we opt into expensive refraction.
    LaunchedEffect(user, updater, user.dataLoaded, updater.gate,
        user.settings.liquidGlassEnabled, user.settings.uiStyle, MusicRuntime.glassCompatibilityFallback, introCompleted,
        MusicRuntime.glassStartupReady, MusicRuntime.isForeground) {
        if (!MusicRuntime.glassStartupReady && !MusicRuntime.glassCompatibilityFallback &&
            !colorOsStyle && user.settings.liquidGlassEnabled && MusicRuntime.isForeground &&
            user.dataLoaded && introCompleted && updater.gate is VersionGate.Ready) {
            repeat(2) { withFrameNanos { } }
            delay(5_000)
            InteractionNetworkGate.awaitIdle()
            if (MusicRuntime.isForeground && !colorOsStyle && user.settings.liquidGlassEnabled &&
                !MusicRuntime.glassCompatibilityFallback && !MusicRuntime.glassStartupReady) {
                val prefs = context.getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
                if (GlassStartupGuard.arm(AndroidGlassStartupStore(prefs))) {
                    MusicRuntime.glassStartupReady = true
                } else {
                    // Without a durable crash marker we must not activate the GPU path.
                    MusicRuntime.glassCompatibilityFallback = true
                    android.util.Log.w("NailongMusic", "Unable to persist glass start guard")
                }
            }
        }
    }

    val couiBlurEnabled = colorOsStyle && user.settings.couiBlurEnabled &&
        MusicRuntime.couiBlurReady && !MusicRuntime.couiCompatibilityFallback &&
        !MusicRuntime.startupCompatibilityFallback &&
        io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported()
    // COUI's sample gates material blur on runtime shader support. A prior
    // interrupted GPU session stays on the native opaque COUI material until the
    // user explicitly retries; never clear a recovered lock on a timer.
    LaunchedEffect(colorOsStyle, user.settings.couiBlurEnabled, user.dataLoaded,
        introCompleted, updater.gate, MusicRuntime.isForeground,
        MusicRuntime.startupCompatibilityFallback, MusicRuntime.couiCompatibilityFallback) {
        if (!colorOsStyle || !user.settings.couiBlurEnabled) {
            if (MusicRuntime.couiBlurReady) GlassStartupGuard.finishNormalSession(couiGuardStore(context))
            MusicRuntime.couiBlurReady = false
        } else if (!MusicRuntime.couiBlurReady && !MusicRuntime.couiCompatibilityFallback &&
            !MusicRuntime.startupCompatibilityFallback && user.dataLoaded && introCompleted &&
            MusicRuntime.isForeground && updater.gate is VersionGate.Ready &&
            io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported()) {
            repeat(2) { withFrameNanos { } }
            delay(5_000L)
            InteractionNetworkGate.awaitIdle()
            if (MusicRuntime.isForeground && user.settings.couiBlurEnabled &&
                user.settings.uiStyle == "ColorOS流体" && !MusicRuntime.startupCompatibilityFallback &&
                !MusicRuntime.couiCompatibilityFallback && !MusicRuntime.couiBlurReady) {
                if (GlassStartupGuard.arm(couiGuardStore(context))) {
                    MusicRuntime.couiBlurReady = true
                } else {
                    MusicRuntime.couiCompatibilityFallback = true
                    android.util.Log.w("NailongMusic", "Unable to persist COUI blur start guard")
                }
            }
        }
    }

    val systemDark = isSystemInDarkTheme()
    val isDark = when (user.settings.theme) {
        "亮色" -> false
        "暗色" -> true
        else -> systemDark
    }
    DisposableEffect(context, colorOsStyle, isDark) {
        val window = (context as? ComponentActivity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val oldStatus = controller?.isAppearanceLightStatusBars
        val oldNavigation = controller?.isAppearanceLightNavigationBars
        if (colorOsStyle) {
            controller?.isAppearanceLightStatusBars = !isDark
            controller?.isAppearanceLightNavigationBars = !isDark
        }
        onDispose {
            if (oldStatus != null) controller?.isAppearanceLightStatusBars = oldStatus
            if (oldNavigation != null) controller?.isAppearanceLightNavigationBars = oldNavigation
        }
    }
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, user.settings.uiScalePercent) {
        Density(baseDensity.density * (user.settings.uiScalePercent / 100f), baseDensity.fontScale)
    }
    // Observe on the Initial pass so child scrolls/sliders still receive their gestures.
    // No pointer is consumed here; streaming audio and local UI never wait on network.
    val touchGate = Modifier.fillMaxSize().pointerInput(Unit) {
        try {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                InteractionNetworkGate.startTouch()
                try {
                    // A local variable inside a do block is not visible to its condition.
                    while (true) {
                        if (awaitPointerEvent(PointerEventPass.Initial).changes.none { it.pressed }) break
                    }
                } finally { InteractionNetworkGate.finishTouch() }
            }
        } finally { InteractionNetworkGate.finishTouch() }
    }
    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        // Move the same Compose subtree between compatible/glass hosts. Switching
        // material must not recreate the player, page or startup animation state.
        val appContent = remember(user, player, updater, announcement, announcementScope) {
            movableContentOf {
                when (val gate = updater.gate) {
                    is VersionGate.Checking -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("正在检测奶龙音乐版本…", style = AppTypography.subheadline)
                    }
                    is VersionGate.Required -> UpdateRequiredScreen(updater, gate.version)
                    VersionGate.Ready -> if (user.dataLoaded) MusicRoot(user, player, updater,
                        onFirstScreenReady = { introCompleted = true }, onAnnouncement = {
                            announcement.openManual()
                            announcementScope.launch { announcement.check(force = true) }
                        }) else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("正在准备奶龙音乐…", style = AppTypography.subheadline,
                            color = LocalGlassColors.current.secondaryContent)
                    }
                }
                // A malformed announcement/Markdown renderer must not reopen the crash
                // loop in recovery mode; the announcement is still accessible in Settings.
                if (updater.gate == VersionGate.Ready && !MusicRuntime.startupCompatibilityFallback)
                    AnnouncementDialog(announcement)
            }
        }
        if (colorOsStyle) {
            ColorOsFluidTheme(user.settings.theme, couiBlurEnabled) {
                ColorOsRootScaffold(modifier = touchGate) { appContent() }
            }
        } else {
            GlasmioTheme(
                isDark = isDark,
                appearance = GlassAppearance(
                    liquidGlassEnabled = liquidGlassEnabled,
                    reduceTransparency = !liquidGlassEnabled,
                    // Level 0 is the upstream Glasmio look, with unchanged shader parameters.
                    blurMultiplier = 1f + user.settings.glassClarityLevel.coerceIn(0, 4) * 0.35f,
                ),
            ) {
                val canvasColor = LocalGlassColors.current.groupedBackground
                if (liquidGlassEnabled) {
                    GlasmioBackdropHost(sampledColor = canvasColor, modifier = touchGate,
                        overlayContent = { appContent() })
                } else {
                    // Compatibility fallback is kept inside the iOS-style branch only.
                    GlasmioBackdropProvider(emptyBackdrop()) {
                        Box(touchGate.background(canvasColor)) { appContent() }
                    }
                }
            }
        }
    }
}

/** Keep Glasmio's original navigation/search motion while isolating every glass sample layer. */
private data class SearchPlaylistReturn(
    val parent: MusicPageDestination,
    val query: TextFieldValue,
    val kind: SearchKind,
    val platform: Platform,
    val allPlatforms: Boolean,
)

@Composable
private fun MusicRoot(user: UserData, player: AudioPlayer, updater: UpdateManager,
                      onFirstScreenReady: () -> Unit,
                      onAnnouncement: () -> Unit) {
    val context = LocalContext.current
    val colorOsStyle = LocalColorOsFluidStyle.current
    // Retained Activity handles orientation updates, so portrait/landscape navigation
    // can animate instead of jumping between two newly-created Compose trees.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var tab by rememberSaveable { mutableStateOf("home") }
    var platform by remember { mutableStateOf(Platform.NETEASE) }
    var collection by remember { mutableStateOf<MusicCollection?>(null) }
    var collectionRefreshGeneration by remember { mutableIntStateOf(0) }
    var forceCollectionRefresh by remember { mutableStateOf<MusicCollection?>(null) }
    // Each platform starts on its first REAL LX category, not an unsupported 推荐.
    var sort by remember(platform) { mutableStateOf(platform.availableSorts().first()) }
    var chartPage by remember(platform) { mutableIntStateOf(1) }
    var featuredPage by remember(platform) { mutableIntStateOf(1) }
    var importDialog by remember { mutableStateOf(false) }
    var importLink by remember { mutableStateOf("") }
    var importPlatform by remember { mutableStateOf(Platform.NETEASE) }
    var importError by remember { mutableStateOf("") }
    var importBusy by remember { mutableStateOf(false) }
    var searchActive by remember { mutableStateOf(false) }
    val searchReturns = remember { mutableStateListOf<SearchPlaylistReturn>() }
    var playerExpanded by rememberSaveable { mutableStateOf(false) }
    var secondary by rememberSaveable { mutableStateOf<String?>(null) }
    val playScope = rememberCoroutineScope()
    val onSong: (MusicTrack) -> Unit = { song ->
        MusicRuntime.playOrResolve(context.applicationContext, song)
    }
    var searchQuery by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var searchKind by remember { mutableStateOf(SearchKind.MUSIC) }
    var searchAllPlatforms by rememberSaveable { mutableStateOf(true) }
    var searchBounds by remember { mutableStateOf<Rect?>(null) }
    var searchEntryBounds by remember { mutableStateOf<Rect?>(null) }
    var couiSearchBounds by remember { mutableStateOf<Rect?>(null) }
    var couiSearchEntryBounds by remember { mutableStateOf<Rect?>(null) }
    var launchPlayed by rememberSaveable { mutableStateOf(false) }
    val launchAnimationAtStartup = remember { user.settings.launchAnimation }
    val useCustomLaunch = launchAnimationAtStartup == "Nailong Music" &&
        !MusicRuntime.startupCompatibilityFallback && (colorOsStyle || !MusicRuntime.glassCompatibilityFallback)
    val launchOverlayVisible = useCustomLaunch && !launchPlayed
    val currentOnFirstScreenReady by rememberUpdatedState(onFirstScreenReady)
    LaunchedEffect(useCustomLaunch, launchPlayed) {
        if (!useCustomLaunch || launchPlayed) currentOnFirstScreenReady()
    }
    var launchTitleBounds by remember { mutableStateOf<Rect?>(null) }
    val launchHandoff = remember { mutableFloatStateOf(0f) }
    // Keep measuring until landing: a one-time prelayout anchor can move once lazy
    // content and insets settle, which caused the final-frame title teleport.
    val measureLaunchTitle: ((Rect) -> Unit)? = if (launchOverlayVisible) {
        { bounds -> if (bounds != launchTitleBounds) launchTitleBounds = bounds }
    } else null
    // Keep rapidly changing layout bounds in holders so the full application tree does
    // not recompose as the navigation bar and player artwork animate.
    val miniArtworkBounds = remember { mutableStateOf<Rect?>(null) }
    val playerArtworkBounds = remember { mutableStateOf<Rect?>(null) }
    var sharedArtworkFlightActive by remember { mutableStateOf(false) }

    val analyticsPage = when {
        playerExpanded -> "player"
        searchActive -> "search"
        collection != null -> "collection"
        secondary != null -> when (secondary) {
            "stats", "backup", "storage", "about", "privacy", "network", "license", "disclaimer" -> secondary!!
            else -> "detail"
        }
        else -> tab
    }
    // Keep the last foreground page attributed while the Activity is stopped.
    // The process-owned reporter survives Compose recomposition and configuration changes.
    LaunchedEffect(user.settings.analyticsEnabled, MusicRuntime.isForeground, analyticsPage, launchOverlayVisible) {
        if (user.settings.analyticsEnabled && MusicRuntime.isForeground && !launchOverlayVisible)
            ActivityAnalytics.visit(context.applicationContext, analyticsPage)
    }

    val homeState = rememberLazyListState()
    val playlistState = rememberLazyListState()
    val mineState = rememberLazyListState()
    val settingsState = rememberLazyListState()
    val detailState = rememberLazyListState()
    val backupState = rememberLazyListState()
    val storageState = rememberLazyListState()
    val statsState = rememberLazyListState()
    var statsRefresh by remember { mutableIntStateOf(0) }
    val downloadState = rememberLazyListState()
    val aboutState = rememberLazyListState()
    val disclaimerState = rememberLazyListState()
    val licenseState = rememberLazyListState()
    val privacyState = rememberLazyListState()
    val networkState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val showSearchNav = searchActive && !imeVisible
    val activeState = when {
        searchActive -> searchState
        collection != null -> detailState
        secondary == "backup" -> backupState
        secondary == "storage" -> storageState
        secondary == "stats" -> statsState
        secondary == "downloads" -> downloadState
        secondary == "about" -> aboutState
        secondary == "disclaimer" -> disclaimerState
        secondary == "license" -> licenseState
        secondary == "privacy" -> privacyState
        secondary == "network" -> networkState
        tab == "home" -> homeState
        tab == "playlists" -> playlistState
        tab == "mine" -> mineState
        else -> settingsState
    }
    val navScroll = rememberAppNavigationScrollState(activeState,
        enabled = !imeVisible, colorOsStyle = colorOsStyle)
    val searchTransition = if (!colorOsStyle) rememberGlasmioSearchTransition(searchActive) else null
    val colorOsSearchState = if (colorOsStyle) rememberToolbarSearchState() else null
    val colorOsSearchProgress = if (colorOsStyle) animateFloatAsState(
        targetValue = if (searchActive) 1f else 0f,
        animationSpec = spring(dampingRatio = .8f,
            stiffness = (2f * kotlin.math.PI.toFloat() / (if (searchActive) .55f else .50f)).let { it * it },
            visibilityThreshold = .001f),
        label = "COUIBottomSearchLift",
    ) else rememberUpdatedState(0f)
    val searchProgress = searchTransition?.progressState ?: colorOsSearchProgress
    val showMainNavigation by remember(searchProgress) { derivedStateOf(structuralEqualityPolicy()) { searchProgress.value < 1f } }
    val showSearchNavigation by remember(searchProgress) { derivedStateOf(structuralEqualityPolicy()) { searchProgress.value > .97f } }
    val searchGate = remember(searchActive) { PageLoadGate() }
    LaunchedEffect(searchGate, searchActive, colorOsStyle) {
        if (!searchActive) return@LaunchedEffect
        // Respect Glasmio's search morph before exposing expensive search results.
        snapshotFlow { searchProgress.value }.first { it >= .999f }
        withFrameNanos { }
        withFrameNanos { }
        searchGate.ready = true
    }

    var charts by remember { mutableStateOf(ResultPage(MusicApi.baselineCharts(Platform.NETEASE), "正在更新封面…", false)) }
    var daily by remember { mutableStateOf(ResultPage<MusicTrack>(emptyList(), "正在读取每日推荐…", false)) }
    var dailyBusy by remember { mutableStateOf(true) }
    var dailyLoaded by remember { mutableStateOf(false) }
    var dailyRefreshGeneration by remember { mutableIntStateOf(0) }
    var playlists by remember { mutableStateOf(ResultPage<MusicCollection>(emptyList(), "正在加载…", false)) }
    var recentPlaylists by remember { mutableStateOf(ResultPage<MusicCollection>(emptyList(), "正在加载…", false)) }
    var detailTracks by remember { mutableStateOf(ResultPage<MusicTrack>(emptyList(), "正在加载…", false)) }
    var searchResults by remember { mutableStateOf(ResultPage<MusicTrack>(emptyList())) }
    var searchPlaylists by remember { mutableStateOf(ResultPage<MusicCollection>(emptyList())) }
    var hotWords by remember { mutableStateOf(ResultPage<String>(emptyList())) }
    var loadingMore by remember { mutableStateOf(false) }
    var searchGeneration by remember { mutableIntStateOf(0) }
    var loadingMorePlaylists by remember { mutableStateOf(false) }
    var loadingMoreFeatured by remember { mutableStateOf(false) }
    var loadingMoreTracks by remember { mutableStateOf(false) }
    var chartBusy by remember { mutableStateOf(true) }
    var listsBusy by remember { mutableStateOf(true) }
    var searchBusy by remember { mutableStateOf(false) }
    var detailBusy by remember { mutableStateOf(false) }

    val destination = musicDestination(tab, secondary, collection)
    val pageTransition = updateTransition(targetState = destination, label = "ios-page-navigation")
    val detailRequestKey = collection?.let {
        "${it.platform.key}:${it.kind}:${it.id}:$collectionRefreshGeneration"
    }.orEmpty()
    val pageRequestKey = when {
        collection != null -> "detail:$detailRequestKey"
        secondary != null -> "secondary:$secondary"
        tab == "home" -> "tab:home:${platform.key}"
        tab == "playlists" -> "tab:playlists:${platform.key}:${sort.name}"
        else -> "tab:$tab"
    }
    val pageGate = remember(pageRequestKey) { PageLoadGate() }
    val searchRequestGate = remember(searchActive, searchQuery.text, searchKind, platform, searchAllPlatforms) {
        PageLoadGate()
    }
    LaunchedEffect(pageGate, pageTransition.currentState, pageTransition.targetState,
        pageTransition.isRunning) {
        // One new page gets a real, rendered skeleton *throughout* the iOS slide.
        // Data requests begin only once motion has finished and two UI frames passed.
        if (pageTransition.isRunning || pageTransition.currentState.key != destination.key ||
            pageTransition.targetState.key != destination.key) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (!pageTransition.isRunning && pageTransition.currentState.key == destination.key &&
            pageTransition.targetState.key == destination.key) pageGate.ready = true
    }

    LaunchedEffect(platform, tab, collection, secondary, searchActive,
        MusicRuntime.isForeground, pageGate.ready) {
        if (!pageGate.ready || !MusicRuntime.isForeground || tab != "home" ||
            collection != null || secondary != null || searchActive) return@LaunchedEffect
        chartBusy = true
        charts = ResultPage(MusicApi.baselineCharts(platform), "正在更新榜单封面…", false)
        try {
            charts = MusicApi.charts(platform)
            pageGate.contentReady = true
        } finally { chartBusy = false }
    }
    LaunchedEffect(tab, collection, secondary, searchActive, MusicRuntime.isForeground,
        pageGate.ready, dailyRefreshGeneration) {
        if (!pageGate.ready || !MusicRuntime.isForeground || tab != "home" ||
            collection != null || secondary != null || searchActive ||
            (dailyLoaded && dailyRefreshGeneration == 0)) return@LaunchedEffect
        dailyBusy = true
        try {
            daily = MusicApi.dailyRecommendations(force = dailyRefreshGeneration > 0)
            dailyLoaded = true
        } finally { dailyBusy = false }
    }
    // The home page displays charts first; never fetch the offscreen featured section
    // until its LazyColumn header actually enters the viewport.
    val featuredVisible by remember(homeState) { derivedStateOf {
        homeState.layoutInfo.visibleItemsInfo.any { item ->
            item.key == "featured-heading" || item.key == "featured-empty" ||
                item.key.toString().startsWith("featured-")
        }
    } }
    var featuredLoadedKey by remember { mutableStateOf("") }
    LaunchedEffect(platform) {
        recentPlaylists = ResultPage(emptyList(), "正在加载…", false)
        featuredLoadedKey = ""
    }
    LaunchedEffect(platform, tab, collection, secondary, searchActive, MusicRuntime.isForeground,
        featuredVisible, pageGate.ready) {
        if (!pageGate.ready || !MusicRuntime.isForeground || tab != "home" ||
            collection != null || secondary != null || searchActive ||
            !featuredVisible || featuredLoadedKey == platform.key) return@LaunchedEffect
        val featuredSort = if (SortType.RECOMMEND in platform.availableSorts()) SortType.RECOMMEND
            else SortType.HOT
        recentPlaylists = MusicApi.playlists(platform, featuredSort, 1)
        featuredLoadedKey = platform.key
    }
    LaunchedEffect(platform, sort, tab, collection, secondary, searchActive,
        MusicRuntime.isForeground, pageGate.ready) {
        if (!pageGate.ready || !MusicRuntime.isForeground || tab != "playlists" ||
            collection != null || secondary != null || searchActive) return@LaunchedEffect
        listsBusy = true
        playlists = ResultPage(emptyList(), "正在加载…", false)
        try {
            playlists = MusicApi.playlists(platform, sort, 1)
            pageGate.contentReady = true
        } finally { listsBusy = false }
    }
    LaunchedEffect(collection, collectionRefreshGeneration, MusicRuntime.isForeground,
        searchActive, pageGate.ready) {
        val selected = collection ?: return@LaunchedEffect
        if (!pageGate.ready || !MusicRuntime.isForeground || searchActive) return@LaunchedEffect
        detailBusy = true
        detailTracks = ResultPage(emptyList(), "正在加载歌曲…", false)
        try {
            detailTracks = MusicApi.tracks(selected, force = forceCollectionRefresh == selected)
            if (forceCollectionRefresh == selected) forceCollectionRefresh = null
            pageGate.contentReady = true
        } finally { detailBusy = false }
    }
    LaunchedEffect(searchActive, searchQuery.text, searchKind, platform, searchAllPlatforms,
        MusicRuntime.isForeground, searchGate.ready) {
        searchGeneration++
        searchResults = ResultPage(emptyList())
        searchPlaylists = ResultPage(emptyList())
        loadingMore = false
        val term = searchQuery.text.trim()
        searchBusy = searchActive && searchGate.ready && MusicRuntime.isForeground && term.isNotBlank()
        if (!searchBusy) return@LaunchedEffect
        try {
            delay(480)
            if (searchKind == SearchKind.MUSIC) searchResults = if (searchAllPlatforms)
                MusicApi.searchAll(term) else MusicApi.search(platform, term)
            else searchPlaylists = if (searchAllPlatforms) MusicApi.searchAllPlaylists(term)
                else MusicApi.searchPlaylists(platform, term)
            searchRequestGate.contentReady = true
        } finally { searchBusy = false }
    }
    LaunchedEffect(searchActive, platform, user.settings.hotSearch,
        MusicRuntime.isForeground, searchGate.ready) {
        hotWords = ResultPage(emptyList())
        if (searchGate.ready && searchActive && MusicRuntime.isForeground && user.settings.hotSearch)
            hotWords = MusicApi.hotWords(platform)
    }
    val onSearchMore: () -> Unit = {
        if (!loadingMore && !searchBusy && searchQuery.text.isNotBlank()) {
            val expectedPlatform = platform
            val expectedKind = searchKind
            val expectedTerm = searchQuery.text.trim()
            val all = searchAllPlatforms
            val generation = searchGeneration
            loadingMore = true
            playScope.launch {
                try {
                    if (expectedKind == SearchKind.MUSIC) {
                        val original = searchResults
                        val next = if (all) MusicApi.searchAll(expectedTerm, original.page + 1) else MusicApi.search(expectedPlatform, expectedTerm, original.page + 1)
                        if (generation == searchGeneration && all == searchAllPlatforms && platform == expectedPlatform && searchKind == expectedKind &&
                            searchQuery.text.trim() == expectedTerm && searchResults === original) {
                            searchResults = original.appendPage(next) { "${it.platform.key}:${it.id}" }
                        }
                    } else {
                        val original = searchPlaylists
                        val next = if (all) MusicApi.searchAllPlaylists(expectedTerm, original.page + 1) else MusicApi.searchPlaylists(expectedPlatform, expectedTerm, original.page + 1)
                        if (generation == searchGeneration && all == searchAllPlatforms && platform == expectedPlatform && searchKind == expectedKind &&
                            searchQuery.text.trim() == expectedTerm && searchPlaylists === original) {
                            searchPlaylists = original.appendPage(next) { "${it.platform.key}:${it.id}:${it.kind}" }
                        }
                    }
                } finally { if (generation == searchGeneration) loadingMore = false }
            }
        }
    }
    val onPlaylistMore: () -> Unit = {
        if (!loadingMorePlaylists && !listsBusy && playlists.hasMore) {
            val expectedPlatform = platform
            val expectedSort = sort
            val previous = playlists
            loadingMorePlaylists = true
            playScope.launch {
                try {
                    val next = MusicApi.playlists(expectedPlatform, expectedSort, previous.page + 1)
                    if (platform == expectedPlatform && sort == expectedSort && playlists === previous) {
                        playlists = previous.appendPage(next) { "${it.platform.key}:${it.id}:${it.kind}" }
                    }
                } finally { loadingMorePlaylists = false }
            }
        }
    }
    val onFeaturedNext: () -> Unit = {
        val requested = featuredPage + 1
        val requiredCount = requested * 9
        if (!loadingMoreFeatured) {
            if (recentPlaylists.items.size >= requiredCount ||
                (!recentPlaylists.hasMore && recentPlaylists.items.size > (requested - 1) * 9)) {
                featuredPage = requested
            } else if (recentPlaylists.hasMore) {
                val expectedPlatform = platform
                val featuredSort = platform.availableSorts().first()
                val previous = recentPlaylists
                loadingMoreFeatured = true
                playScope.launch {
                    try {
                        val next = MusicApi.playlists(expectedPlatform, featuredSort, previous.page + 1)
                        if (platform == expectedPlatform && featuredPage == requested - 1 && recentPlaylists === previous) {
                            recentPlaylists = previous.appendPage(next) { "${it.platform.key}:${it.id}:${it.kind}" }
                            if (recentPlaylists.items.size > (requested - 1) * 9) featuredPage = requested
                        }
                    } finally { loadingMoreFeatured = false }
                }
            }
        }
    }

    val onDetailMore: () -> Unit = {
        val selected = collection
        val previous = detailTracks
        if (selected != null && previous.hasMore && !loadingMoreTracks) {
            loadingMoreTracks = true
            playScope.launch {
                try {
                    val next = MusicApi.tracks(selected, previous.page + 1)
                    if (collection == selected && detailTracks === previous) {
                        detailTracks = previous.appendPage(next) { "${it.platform.key}:${it.id}" }
                    }
                } finally { loadingMoreTracks = false }
            }
        }
    }
    val saveCollection: (MusicCollection) -> Unit = { item ->
        if (user.isCollectionSaved(item)) user.deleteImportedPlaylist(item)
        else user.saveImportedPlaylist(item)
    }
    val refreshCollection: (MusicCollection) -> Unit = { item ->
        collection = item
        forceCollectionRefresh = item
        collectionRefreshGeneration++
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            var name = uri.lastPathSegment ?: "本地音频"
            runCatching {
                context.contentResolver.query(uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) name = cursor.getString(0) ?: name
                }
            }
            val localSong = MusicTrack(uri.toString(), name.substringBeforeLast("."),
                "本地音乐", Platform.QQ, playableUri = uri.toString())
            player.setQueue(listOf(localSong))
            player.play(localSong)
            tab = "mine"
            collection = null
            secondary = null
            searchReturns.clear()
            searchActive = false
        }
    }
    val backPage: () -> Unit = {
        when {
            collection != null && searchReturns.isNotEmpty() -> {
                val previous = searchReturns.removeAt(searchReturns.lastIndex)
                tab = previous.parent.tab
                secondary = previous.parent.secondary
                collection = previous.parent.collection
                platform = previous.platform
                searchKind = previous.kind
                searchAllPlatforms = previous.allPlatforms
                searchQuery = previous.query
                searchActive = true
            }
            collection != null -> collection = null
            secondary != null -> secondary = if (secondary in setOf("disclaimer", "license", "privacy"))
                "about" else null
            tab != "home" -> {
                searchReturns.clear()
                tab = "home"
            }
        }
        navScroll.expand()
    }
    // Overlay/IME/dialog handlers take priority. Finish only from the actual Home
    // root, so opening the app again begins a new session even on Android 12+.
    val activity = LocalActivity.current
    BackHandler(enabled = !searchActive && !playerExpanded &&
        (collection != null || secondary != null || tab != "home" || activity != null)) {
        if (collection == null && secondary == null && tab == "home") activity?.finish()
        else backPage()
    }

    // Only the page itself is recorded. The navigation bar, mini-player and floating search
    // must be sibling overlays, NEVER descendants of their own backdrop source.
    // COUI uses its own blur capture; Glasmio layers exist only for Glasmio mode.
    val backdropLayer = if (colorOsStyle) null else rememberLayerBackdrop()
    val searchBackdropLayer = if (colorOsStyle) null else rememberLayerBackdrop()
    val backdrop: Backdrop = backdropLayer ?: emptyBackdrop()
    val searchBackdrop: Backdrop = searchBackdropLayer ?: emptyBackdrop()
    val couiBackdrop = if (colorOsStyle && LocalCouiBlurEnabled.current)
        io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop() else null
    val couiSearchBackdrop = if (colorOsStyle && searchActive && LocalCouiBlurEnabled.current)
        io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop() else null
    var pageBounds by remember { mutableStateOf(Rect.Zero) }
    var railBounds by remember { mutableStateOf(Rect.Zero) }
    val reservePx = with(LocalDensity.current) { 86.dp.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val railBackdrop = if (landscape && LocalGlassAppearance.current.usesBackdrop && backdropLayer != null) {
        rememberSidebarBackgroundExtensionBackdrop(
            source = rememberRasterizedBackdrop(backdropLayer),
            contentBoundsInWindow = { pageBounds },
            consumerBoundsInWindow = { railBounds },
            isLeftEdge = rtl,
        )
    } else emptyBackdrop()
    val tabs = if (colorOsStyle) emptyList() else listOf(
        GlasmioTabItem("home", "首页", SfSymbol.House),
        GlasmioTabItem("playlists", "歌单", SfSymbol.MusicNoteList),
        GlasmioTabItem("mine", "我的", SfSymbol.Heart),
        GlasmioTabItem("settings", "设置", SfSymbol.Gearshape),
    )
    val selectTab: (String) -> Unit = { key ->
        if (key == "search") {
            if (!searchActive) {
                searchAllPlatforms = true
                searchEntryBounds = searchBounds
                couiSearchEntryBounds = couiSearchBounds
                navScroll.expand()
            }
            searchActive = true
        }
        else {
            collection = null
            secondary = null
            searchReturns.clear()
            searchActive = false
            tab = key
            navScroll.expand()
        }
    }
    AppFloatingSearch(
        active = searchActive,
        query = searchQuery,
        onQueryChange = { searchQuery = it },
        onSearch = { user.recordSearch(it) },
        onDismiss = { searchActive = false },
        placeholder = "搜索音乐、歌单",
        cancelLabel = "取消",
        transition = searchTransition,
        backdrop = backdrop,
        colorOsBackdrop = couiSearchBackdrop,
        colorOsSearchState = colorOsSearchState,
        colorOsSearchProgress = colorOsSearchProgress,
        colorOsSourceBounds = couiSearchEntryBounds,
        handleBack = true,
        sourceBoundsInWindow = searchEntryBounds ?: searchBounds,
        extraBottomSpacing = if (showSearchNav && !landscape) 80.dp else 0.dp,
        results = { padding ->
            Box(Modifier.fillMaxSize()
                .nestedScroll(navScroll.nestedScrollConnection)
                .then(if (LocalGlassAppearance.current.usesBackdrop && searchBackdropLayer != null)
                    Modifier.glassBackdropSource(searchBackdropLayer).trackBackdropPosition(searchBackdropLayer)
                    else Modifier)
                .padding(end = if (landscape && showSearchNav) 86.dp else 0.dp)) {
            if (!searchGate.ready || (searchQuery.text.isNotBlank() &&
                !searchRequestGate.contentReady)) {
                PageSkeleton("搜索", cards = false, columns = user.settings.columns,
                    padding = padding, collapse = { 0f })
            } else SearchOverlay(
                state = searchState,
                query = searchQuery.text,
                platform = platform,
                onPlatform = { platform = it; searchAllPlatforms = false },
                allPlatforms = searchAllPlatforms,
                onAllPlatforms = { searchAllPlatforms = it },
                kind = searchKind,
                onKind = { searchKind = it },
                results = searchResults,
                playlists = searchPlaylists,
                hotWords = hotWords,
                loading = searchBusy,
                loadingMore = loadingMore,
                user = user,
                contentPadding = padding,
                onSong = { track -> player.setQueue(searchResults.items); onSong(track) },
                onOpenPlaylist = {
                    // Keep the underlying detail and search context; Back returns to the
                    // same result list before dismissing search to its original page.
                    searchReturns.add(SearchPlaylistReturn(
                        musicDestination(tab, secondary, collection), searchQuery, searchKind, platform, searchAllPlatforms))
                    secondary = null
                    collection = it
                    searchActive = false
                    navScroll.expand()
                },
                onSavePlaylist = saveCollection,
                onKeyword = { keyword -> searchQuery = TextFieldValue(keyword); user.recordSearch(keyword) },
                onLoadMore = onSearchMore
            )
            }
        },
    ) {
        Box(Modifier.fillMaxSize().nestedScroll(navScroll.nestedScrollConnection)) {
            // The backdrop source stays fixed: only Glasmio pages move inside it.
            // The outgoing page remains composed until its push/pop has completed.
            Box(
                Modifier.matchParentSize().then(
                    if (LocalGlassAppearance.current.usesBackdrop && backdropLayer != null) {
                        Modifier.glassBackdropSource(backdropLayer).trackBackdropPosition(backdropLayer)
                    } else Modifier
                ).then(if (colorOsStyle && couiBackdrop != null)
                    Modifier.layerBackdrop(couiBackdrop) else Modifier
                ).then(if (landscape && LocalGlassAppearance.current.usesBackdrop && backdropLayer != null) Modifier.onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    pageBounds = if (landscape && bounds.width > reservePx)
                        Rect(if (rtl) bounds.left + reservePx else bounds.left, bounds.top,
                            if (rtl) bounds.right else bounds.right - reservePx, bounds.bottom)
                    else bounds
                } else Modifier),
            ) {
                pageTransition.AnimatedContent(
                    modifier = Modifier.matchParentSize(),
                    contentKey = { it.key },
                    transitionSpec = {
                        val forward = targetState.order >= initialState.order
                        if (colorOsStyle) {
                            // COUI content transition: avoid translating a backdrop capture with an iOS push.
                            fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                        } else (slideInHorizontally(tween(370, easing = FastOutSlowInEasing)) {
                            if (forward) it else -it
                        } + fadeIn(tween(160))) togetherWith
                            (slideOutHorizontally(tween(370, easing = FastOutSlowInEasing)) {
                                if (forward) -it / 3 else it / 3
                            } + fadeOut(tween(210)))
                    },
                ) { screen ->
                    val screenState = when {
                        screen.collection != null -> detailState
                        screen.secondary == "backup" -> backupState
                        screen.secondary == "storage" -> storageState
                        screen.secondary == "stats" -> statsState
                            screen.secondary == "downloads" -> downloadState
                        screen.secondary == "about" -> aboutState
                        screen.secondary == "disclaimer" -> disclaimerState
                        screen.secondary == "license" -> licenseState
                        screen.secondary == "privacy" -> privacyState
                        screen.secondary == "network" -> networkState
                        screen.tab == "home" -> homeState
                        screen.tab == "playlists" -> playlistState
                        screen.tab == "mine" -> mineState
                        else -> settingsState
                    }
                    val collapseState = if (colorOsStyle) null else rememberGlasmioHeaderCollapseState(screenState)
                    val edgeState = if (colorOsStyle) null else rememberGlasmioHeaderScrollEdgeState(screenState)
                    val collapse = remember(collapseState) { { collapseState?.value ?: 0f } }
                    val edge = remember(edgeState) { { edgeState?.value ?: 0f } }
                    AppPinnedPage(
                        title = screen.title,
                        modifier = Modifier.padding(end = if (landscape) 86.dp else 0.dp),
                        bottomPadding = if (landscape) {
                            100.dp
                        } else 172.dp,
                        topBarBlurProgressProvider = edge,
                        collapseProgressProvider = collapse,
                        onLargeTitleBoundsChanged = if (colorOsStyle && screen.key == destination.key &&
                            screen.tab == "home" && screen.collection == null && screen.secondary == null)
                            measureLaunchTitle else null,
                        largeTitleAlpha = {
                            if (colorOsStyle && screen.tab == "home" && screen.collection == null &&
                                screen.secondary == null && launchOverlayVisible) launchHandoff.floatValue else 1f
                        },
                        onNavigateBack = if (screen.key == destination.key &&
                            (screen.collection != null || screen.secondary != null)) backPage else null,
                        actions = {
                            if (screen.key == destination.key && screen.collection != null) {
                                val chosen = screen.collection
                                val isSaved = user.isCollectionSaved(chosen)
                                AppToolbarIconButton(onClick = { saveCollection(chosen) }) {
                                    AppIcon(if (isSaved) "heart.fill" else "heart",
                                        if (isSaved) "取消收藏" else "收藏到我的歌单",
                                        tint = if (isSaved) androidx.compose.ui.graphics.Color(0xFFEA394B)
                                            else LocalGlassColors.current.content,
                                        size = 20.dp)
                                }
                            } else if (screen.key == destination.key && screen.secondary == "stats") {
                                AppToolbarIconButton(onClick = { statsRefresh++ }) {
                                    AppIcon(SfSymbol.ArrowClockwise, "刷新统计", size = 20.dp)
                                }
                            } else if (screen.key == destination.key && screen.collection == null &&
                                screen.secondary == null && screen.tab in setOf("home", "playlists")) {
                                PlatformSelector(platform) {
                                    platform = it
                                }
                            } else if (screen.key == destination.key && screen.collection == null &&
                                screen.secondary == null && screen.tab == "mine") {
                                // GlasmioTopBar already owns the optical glass layer: an
                                // additional sampled GlassSurface here can recurse on the
                                // page backdrop and crash GPU drivers when entering 我的.
                                if (colorOsStyle) ColorOsToolbarTextButton("听歌统计") {
                                    secondary = "stats"; navScroll.expand()
                                } else Row(Modifier.padding(end = 4.dp)
                                    .clickable { secondary = "stats"; navScroll.expand() }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon("chart.bar.xaxis", "听歌统计", size = 16.dp)
                                    Spacer(Modifier.width(5.dp))
                                    Text("听歌统计", style = AppTypography.subheadline)
                                }
                                AppToolbarIconButton(onClick = {
                                    importPlatform = platform; importLink = ""; importError = ""; importDialog = true
                                }) {
                                    AppIcon("square.and.arrow.down", "导入在线歌单")
                                }
                            }
                        },
                    ) { padding ->
                        val showSkeleton = screen.key == destination.key && (
                            !pageGate.ready || when {
                                screen.collection != null -> !pageGate.contentReady || detailBusy
                                screen.secondary != null -> false
                                screen.tab == "home" -> !pageGate.contentReady || chartBusy
                                screen.tab == "playlists" -> !pageGate.contentReady || listsBusy
                                else -> false
                            }
                        )
                        if (showSkeleton) {
                            PageSkeleton(if (screen.tab == "home" && screen.secondary == null) "Nailong Music" else screen.title,
                                cards = screen.collection == null && screen.secondary == null &&
                                    screen.tab in setOf("home", "playlists"),
                                columns = user.settings.columns, padding = padding, collapse = collapse,
                                onHomeTitleBounds = if (screen.tab == "home" && screen.collection == null && screen.secondary == null)
                                    measureLaunchTitle else null,
                                hideTitle = screen.tab == "home" && screen.secondary == null && launchOverlayVisible,
                                homeTitleAlpha = { launchHandoff.floatValue })
                        } else when {
                            screen.collection != null -> CollectionScreen(screen.title, detailTracks, detailState, padding, collapse,
                                onSong = { song ->
                                    player.setQueue(detailTracks.items)
                                    onSong(song)
                                    MusicRuntime.completePlaylistQueue(context.applicationContext, screen.collection, detailTracks)
                                }, user = user,
                                collection = screen.collection,
                                onLoadMore = onDetailMore, loadingMore = loadingMoreTracks,
                                onLocalChanged = { collectionRefreshGeneration++ },
                                onLocalSnapshot = {
                                    val selected = screen.collection
                                    var current = detailTracks
                                    while (current.hasMore && current.page < 100) {
                                        val next = MusicApi.tracks(selected, current.page + 1)
                                        if (next.failed || (!next.isLive && next.note.isNotBlank()))
                                            error(next.note.ifBlank { "歌单读取不完整，请重试" })
                                        val merged = current.appendPage(next) { "${it.platform.key}:${it.id}" }
                                        if (next.hasMore && merged.items.size <= current.items.size)
                                            error("平台重复返回相同歌曲，未保存不完整歌单")
                                        current = merged
                                    }
                                    check(!current.hasMore && (current.total <= 0 || current.items.size >= current.total)) { "未取得完整歌单，请重试" }
                                    user.createLocalPlaylist(selected.name, current.items, selected.platform)
                                })
                            screen.secondary == "backup" -> BackupScreen(user, backupState, padding, collapse)
                            screen.secondary == "storage" -> StorageManagerScreen(storageState, padding, collapse)
                            screen.secondary == "stats" -> ListeningStatisticsScreen(user, statsState, padding, collapse, statsRefresh)
                            screen.secondary == "downloads" -> DownloadSettingsScreen(user, downloadState, padding, collapse)
                            screen.secondary == "about" -> AboutScreen(aboutState, padding, collapse,
                                onDisclaimer = { secondary = "disclaimer"; navScroll.expand() },
                                onLicense = { secondary = "license"; navScroll.expand() },
                                onPrivacy = { secondary = "privacy"; navScroll.expand() })
                            screen.secondary == "disclaimer" -> DisclaimerScreen(disclaimerState, padding, collapse)
                            screen.secondary == "license" -> LicenseScreen(licenseState, padding, collapse)
                            screen.secondary == "privacy" -> PrivacyScreen(user, privacyState, padding, collapse)
                            screen.secondary == "network" -> NetworkSettingsScreen(user, networkState, padding, collapse)
                            screen.tab == "home" -> HomeScreen(charts, recentPlaylists, chartBusy, homeState,
                                padding, collapse, user.settings.columns,
                                daily = daily, dailyLoading = dailyBusy, currentTrack = player.track,
                                playing = player.playing,
                                onDailyPlay = { tracks, index ->
                                    tracks.getOrNull(index)?.let { song ->
                                        if (player.track?.sameSong(song) == true) player.toggle()
                                        else { player.setQueue(tracks); player.requestTrack(song) }
                                    }
                                },
                                onDailyRetry = { dailyRefreshGeneration++ },
                                onHomeTitleBounds = measureLaunchTitle,
                                chartPage = chartPage, onChartPage = { chartPage = it },
                                featuredPage = featuredPage,
                                onFeaturedPrev = { if (featuredPage > 1) featuredPage-- },
                                onFeaturedNext = onFeaturedNext, isSaved = user::isCollectionSaved,
                                onSave = saveCollection, onOpen = { collection = it },
                                onLists = { tab = "playlists" }, loadingMoreFeatured = loadingMoreFeatured,
                                hideHomeTitle = launchOverlayVisible,
                                homeTitleAlpha = { launchHandoff.floatValue })
                            screen.tab == "playlists" -> PlaylistScreen(platform, playlists, listsBusy, sort, { sort = it },
                                playlistState, padding, collapse, user.settings.columns,
                                isSaved = user::isCollectionSaved, onSave = saveCollection,
                                onOpen = { collection = it }, onLoadMore = onPlaylistMore,
                                loadingMore = loadingMorePlaylists)
                            screen.tab == "mine" -> MineScreen(user, player, mineState, padding, collapse,
                                onImport = { launcher.launch(arrayOf("audio/*")) },
                                onSong = { song ->
                                    player.setQueue((user.recent + user.favorites)
                                        .distinctBy { "${it.platform.key}:${it.id}" })
                                    onSong(song)
                                }, onOpenPlaylist = { collection = it }, onRefreshPlaylist = refreshCollection)
                            else -> SettingsScreen(user, settingsState, padding, collapse,
                                onAnnouncement = onAnnouncement,
                                onBackup = { secondary = "backup"; navScroll.expand() },
                                onStorage = { secondary = "storage"; navScroll.expand() },
                                onDownloads = { secondary = "downloads"; navScroll.expand() },
                                onAbout = { secondary = "about"; navScroll.expand() },
                                onNetwork = { secondary = "network"; navScroll.expand() })
                        }
                    }
                }
            }

            val selected = when(tab) {
                "home" -> "home"; "playlists" -> "playlists"; "mine" -> "mine"; else -> "settings"
            }
            if (colorOsStyle && !landscape && !showSearchNavigation) {
                ColorOsBottomChrome(
                    selectedKey = selected, onSelected = selectTab,
                    onSearch = { selectTab("search") }, backdrop = couiBackdrop,
                    player = player, collapseProgress = navScroll.compactProgress.value,
                    labelMode = user.settings.floatingBarLabelMode,
                    onExpand = { playerExpanded = true },
                    onNext = { player.skip(1) }, onPrevious = { player.skip(-1) },
                    onArtworkBoundsChanged = { miniArtworkBounds.value = it },
                    hideArtwork = sharedArtworkFlightActive,
                    searchState = colorOsSearchState,
                    onSearchBoundsChanged = { if (!searchActive) couiSearchBounds = it },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .navigationBarsPadding().padding(horizontal = 16.dp),
                )
            }
            if (!colorOsStyle) AnimatedVisibility(
                visible = !landscape && showMainNavigation,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .zIndex(1f)
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                enter = fadeIn(tween(260)) + slideInVertically(tween(300)) { it / 3 },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(220)) { it / 3 },
            ) {
                CompositionLocalProvider(LocalNavigationTabDisplayMode provides when (user.settings.floatingBarLabelMode) {
                    "仅图标" -> NavigationTabDisplayMode.ICON_ONLY
                    "仅文本" -> NavigationTabDisplayMode.TEXT_ONLY
                    else -> NavigationTabDisplayMode.ICON_AND_TEXT
                }) {
                    GlasmioNavigationBarWithTrailingItem(
                        items = tabs,
                        trailingItem = GlasmioTabItem("search", "搜索", SfSymbol.Search),
                        selectedKey = selected,
                        onSelected = selectTab,
                        onExpand = navScroll::expand,
                        compactProgress = navScroll.compactProgress,
                        detachTrailingItem = true,
                        onItemBoundsChanged = { key, bounds -> if (key == "search") searchBounds = bounds },
                        backdrop = backdrop,
                        modifier = Modifier.fillMaxWidth()
                            .glasmioNavigationScrollHint(navScroll.scrollHintProgress).graphicsLayer {
                            val searchMorph = searchProgress.value.coerceIn(0f, 1f)
                            alpha = 1f - searchMorph
                            scaleX = 1f - .08f * searchMorph
                            scaleY = scaleX
                        },
                    )
                }
            }
            AnimatedVisibility(
                visible = landscape && showMainNavigation,
                modifier = Modifier.align(Alignment.CenterEnd)
                    .zIndex(1f)
                    .safeDrawingPadding()
                    .padding(end = 8.dp),
                enter = fadeIn(tween(270)) + slideInHorizontally(tween(340)) { it },
                exit = fadeOut(tween(180)) + slideOutHorizontally(tween(260)) { it },
            ) {
                if (colorOsStyle) ColorOsNavigationRail(
                    selectedKey = selected,
                    onSelected = selectTab,
                    onSearch = { selectTab("search") },
                    modifier = Modifier,
                    labelMode = user.settings.floatingBarLabelMode,
                    searchState = colorOsSearchState,
                    onSearchBoundsChanged = { if (!searchActive) couiSearchBounds = it },
                ) else GlasmioLandscapeNavigationRail(
                    selectedKey = selected,
                    onSelected = selectTab,
                    backdrop = railBackdrop,
                    onSearchBoundsChanged = { searchBounds = it },
                    modifier = Modifier.onGloballyPositioned { railBounds = it.boundsInWindow() },
                    labelMode = user.settings.floatingBarLabelMode,
                )
            }
            if (!searchActive && (!colorOsStyle || landscape)) {
                val compactProgress = navScroll.compactProgress
                val compact by remember(landscape, compactProgress) {
                    derivedStateOf(structuralEqualityPolicy()) {
                        !landscape && compactProgress.value >= .55f
                    }
                }
                val navigationInsets = WindowInsets.navigationBars
                MiniPlayer(player, compact, onExpand = { playerExpanded = true },
                    onNext = { player.skip(1) }, onPrevious = { player.skip(-1) },
                    onArtworkBoundsChanged = { bounds -> miniArtworkBounds.value = bounds },
                    hideArtwork = sharedArtworkFlightActive,
                    backdrop = backdrop,
                    colorOsBackdrop = couiBackdrop,
                    collapseProgress = compactProgress.value,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .offset {
                            val fraction = compactProgress.value.coerceIn(0f, 1f)
                            val bottom = if (landscape) 8.dp else 88.dp - 73.dp * ((fraction - .72f) / .28f).coerceIn(0f, 1f)
                            IntOffset(if (landscape) (-40).dp.roundToPx() else 0,
                                -bottom.roundToPx() - navigationInsets.getBottom(this))
                        }
                        .miniPlayerMorph(compactProgress, landscape))
            }

        }
    }
    // The player and navigation are siblings of the search results backdrop.
    // Reserve the player above the input in Glasmio, or above COUI's bottom nav.
    if (searchActive && showSearchNavigation) {
        Box(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val keyboardBottom = WindowInsets.ime.getBottom(density)
            val navBottom = WindowInsets.navigationBars.getBottom(density)
            val inset = with(density) { maxOf(keyboardBottom, navBottom).toDp() }
            val compactProgress = navScroll.compactProgress
            val compact = showSearchNav && !landscape && compactProgress.value >= .55f
            if (colorOsStyle && showSearchNav && !landscape) {
                ColorOsBottomChrome(
                    selectedKey = "search", onSelected = selectTab,
                    onSearch = { selectTab("search") }, backdrop = couiSearchBackdrop,
                    player = player, collapseProgress = compactProgress.value,
                    labelMode = user.settings.floatingBarLabelMode,
                    onExpand = { playerExpanded = true }, onNext = { player.skip(1) },
                    onPrevious = { player.skip(-1) },
                    onArtworkBoundsChanged = { miniArtworkBounds.value = it },
                    hideArtwork = sharedArtworkFlightActive,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .navigationBarsPadding().padding(horizontal = 16.dp),
                )
            } else {
                val controls = if (colorOsStyle) 8.dp else 68.dp
                MiniPlayer(
                    player = player, compact = compact,
                    onExpand = { playerExpanded = true }, onNext = { player.skip(1) },
                    onPrevious = { player.skip(-1) },
                    onArtworkBoundsChanged = { miniArtworkBounds.value = it },
                    hideArtwork = sharedArtworkFlightActive,
                    backdrop = searchBackdrop, colorOsBackdrop = couiSearchBackdrop,
                    collapseProgress = if (compact) compactProgress.value else 0f,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .padding(end = if (landscape && showSearchNav) 86.dp else 0.dp)
                        .then(if (showSearchNav && !landscape) Modifier.offset {
                            val fraction = compactProgress.value.coerceIn(0f, 1f)
                            IntOffset(0, -(inset + 88.dp - 73.dp * ((fraction - .72f) / .28f).coerceIn(0f, 1f)).roundToPx())
                        }.miniPlayerMorph(compactProgress, false) else Modifier
                            .offset(y = -(inset + controls))
                            .widthIn(max = if (landscape) 330.dp else 440.dp)
                            .fillMaxWidth().padding(horizontal = 20.dp).height(72.dp)),
                )
            }
            if (showSearchNav && landscape) {
                if (colorOsStyle) ColorOsNavigationRail("search", selectTab,
                    onSearch = { selectTab("search") },
                    modifier = Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(end = 8.dp),
                    labelMode = user.settings.floatingBarLabelMode)
                else GlasmioLandscapeNavigationRail("search", selectTab, searchBackdrop, {},
                    Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(end = 8.dp),
                    labelMode = user.settings.floatingBarLabelMode)
            } else if (showSearchNav && !colorOsStyle) {
                CompositionLocalProvider(LocalNavigationTabDisplayMode provides when (user.settings.floatingBarLabelMode) {
                    "仅图标" -> NavigationTabDisplayMode.ICON_ONLY
                    "仅文本" -> NavigationTabDisplayMode.TEXT_ONLY
                    else -> NavigationTabDisplayMode.ICON_AND_TEXT
                }) {
                    GlasmioNavigationBarWithTrailingItem(
                        items = tabs,
                        trailingItem = GlasmioTabItem("search", "搜索", SfSymbol.Search),
                        selectedKey = "search", onSelected = selectTab,
                        onExpand = navScroll::expand, compactProgress = navScroll.compactProgress,
                        detachTrailingItem = true, backdrop = searchBackdrop,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .glasmioNavigationScrollHint(navScroll.scrollHintProgress).navigationBarsPadding(),
                    )
                }
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val statusMessage = when {
            MusicRuntime.resolving -> "正在解析音乐音源…"
            player.message.isNotBlank() -> player.message
            MusicRuntime.startupCompatibilityFallback -> "检测到上次启动未完成，已关闭开屏特效和液态玻璃；可在设置中手动解除安全保护"
            !colorOsStyle && MusicRuntime.glassCompatibilityFallback && user.settings.liquidGlassEnabled ->
                "检测到液态玻璃可能导致异常退出，已自动切换兼容材质；可在设置中重新尝试"
            else -> ""
        }
        var dismissedBubble by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(statusMessage) { dismissedBubble = null }
        LaunchedEffect(statusMessage, playerExpanded) {
            if (statusMessage.isNotBlank() && !playerExpanded) {
                delay(3500L)
                dismissedBubble = statusMessage
            }
        }
        AnimatedVisibility(
            visible = statusMessage.isNotBlank() && statusMessage != dismissedBubble && !playerExpanded,
            modifier = Modifier.statusBarsPadding()
                .padding(top = 12.dp, start = 20.dp, end = 20.dp),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it / 3 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { -it / 3 },
        ) {
            if (colorOsStyle) {
                ColorOsStatusBanner(statusMessage, MusicRuntime.resolving,
                    backdrop = if (searchActive) couiSearchBackdrop else couiBackdrop,
                    onDismiss = { dismissedBubble = statusMessage },
                    modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth())
            } else {
                GlassSurface(modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                    shape = Capsule(), style = GlassSurfaceStyle.Navigation,
                    backdrop = if (searchActive) searchBackdrop else backdrop, onClick = { }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(if (MusicRuntime.resolving) "waveform" else "info.circle", null,
                            tint = LocalGlassColors.current.accent, size = 18.dp)
                        Spacer(Modifier.width(9.dp))
                        Text(statusMessage, modifier = Modifier.weight(1f), style = AppTypography.caption1,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = LocalGlassColors.current.content)
                        Box(Modifier.size(30.dp).clickable { dismissedBubble = statusMessage },
                            contentAlignment = Alignment.Center) {
                            AppIcon(SfSymbol.Close, "关闭提示", size = 15.dp,
                                tint = LocalGlassColors.current.secondaryContent)
                        }
                    }
                }
            }
        }
    }
    FullPlayerSheet(player, user, playerExpanded, onDismiss = { playerExpanded = false },
        artworkTransitionActive = sharedArtworkFlightActive,
        onArtworkBoundsChanged = { bounds -> playerArtworkBounds.value = bounds })
    PlayerArtworkFlight(player.track, playerExpanded, miniArtworkBounds, playerArtworkBounds,
        onActiveChanged = { sharedArtworkFlightActive = it })
    if (importDialog) {
        AppAlertDialog(onDismissRequest = { if (!importBusy) importDialog = false },
            title = "导入在线歌单",
            message = "请在下方粘贴歌单链接，并确保歌来来源于已选择的平台一致。其中，酷狗源歌单不支持用歌单ID或概念版链接打开，但支持用普通版链接或酷狗码打开。汽水音乐歌单暂不支持直接导入，可手动下载网易云音乐APP，将其转为网易云音乐歌单后导入。如遇无法打开的歌单链接，欢迎反馈。") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PlatformSelector(importPlatform) { importPlatform = it }
                AppTextField(value = importLink, onValueChange = { importLink = it },
                    placeholder = "https://music.163.com/#/playlist?id=123456")
                if (importError.isNotBlank()) Text(importError, style = AppTypography.subheadline)
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !importBusy, onClick = {
                    val link = importLink
                    val source = importPlatform
                    importBusy = true
                    importError = ""
                    playScope.launch {
                        try {
                            val imported = PlaylistLinks.resolve(link, source)
                            if (imported == null) {
                                importError = "链接格式不支持或分享链接无法解析，请使用公开歌单直链。"
                            } else {
                                val (verified, result) = MusicCatalogAdapters.previewPlaylist(imported)
                                if (result.items.isEmpty()) {
                                    val reason = result.note.ifBlank { "平台未返回歌曲，未保存歌单。" }
                                    importError = if (imported.platform == Platform.QQ)
                                        "已识别 QQ 音乐歌单 ID：${imported.id}。$reason"
                                    else reason
                                } else {
                                    user.saveImportedPlaylist(verified)
                                    importDialog = false
                                    collection = null
                                    secondary = null
                                    searchReturns.clear()
                                    searchActive = false
                                    tab = "mine"
                                }
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            importError = "导入失败，请检查网络或歌单权限后重试。"
                        } finally { importBusy = false }
                    }
                }) { Text(if (importBusy) "正在验证歌单…" else "保存到我的歌单") }
            }
        }
    }
    NailongLaunchAnimation(
        enabled = useCustomLaunch && !launchPlayed,
        targetBounds = launchTitleBounds,
        onFlightHandoff = { launchHandoff.floatValue = it },
        onFinished = { launchPlayed = true },
    )
}

/** Observable gate: request work stays parked until the incoming Glasmio page is settled. */
private class PageLoadGate {
    var ready by mutableStateOf(false)
    var contentReady by mutableStateOf(false)
}


/** Center the compact player between the two separated Glasmio controls. */
private fun Modifier.miniPlayerMorph(progress: State<Float>, landscape: Boolean): Modifier = layout { measurable, constraints ->
    val fraction = if (landscape) 0f else progress.value.coerceIn(0f, 1f)
    val total = constraints.maxWidth
    val maxWidth = total.toDp()
    val expanded = (maxWidth - 40.dp).coerceAtLeast(1.dp)
    val compact = (maxWidth - 166.dp).coerceIn(1.dp, 260.dp)
    val width = if (landscape) 330.dp.coerceAtMost((maxWidth - 116.dp).coerceAtLeast(1.dp))
        else expanded + (compact - expanded) * fraction
    val height = 72.dp - 24.dp * fraction
    val child = measurable.measure(Constraints.fixed(
        constraints.constrainWidth(width.roundToPx().coerceAtLeast(1)),
        constraints.constrainHeight(height.roundToPx())))
    val x = (total - child.width) / 2
    layout(total, child.height) { child.placeRelative(x, 0) }
}
