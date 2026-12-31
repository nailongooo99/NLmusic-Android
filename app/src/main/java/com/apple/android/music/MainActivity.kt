package com.apple.android.music

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.activity.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.kyant.capsule.ContinuousRoundedRectangle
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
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
import io.github.suqi8.coui.kmp.basic.rememberToolbarSearchState
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop as recordGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberSidebarBackgroundExtensionBackdrop
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    private val rootViewModel by viewModels<NailongRootViewModel>()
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
    }

    override fun onResume() {
        super.onResume()
        runCatching { DeveloperOverlay.resumed(this) }
        CrashReportStore.install(applicationContext)
        CrashReportStore.phase("activity.resume")
        runCatching { DesktopLyricBackdrop.foreground(window) }
            .onFailure { android.util.Log.w("NLmusic", "Window backdrop unavailable", it) }
    }

    override fun onPause() {
        DeveloperOverlay.pause(this)
        runCatching { DesktopLyricBackdrop.background(window) }
        super.onPause()
    }

    override fun onStop() {
        DownloadConfirmations.cancel()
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
            finishCouiSession(applicationContext)
        MusicRuntime.persistExistingPlayerProgress()
        MusicRuntime.onForegroundChanged(applicationContext, false)
        super.onStop()
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            DeveloperOverlay.hide()
            ActivityAnalytics.endSession()
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // MediaSession/notification re-entry must not reset the existing composition.
        RuntimeLog.event("activity.resume", "existing activity reused")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { RuntimeLog.install(applicationContext) }
        runCatching { CrashReportStore.install(applicationContext) }
        CrashReportStore.phase("activity.create")
        // Respect the saved COUI preference, including service-retained UserData.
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
        val couiRecovery = recoverCouiSession(applicationContext)
        val previousCouiFallback = couiRecovery.fallback
        MusicRuntime.couiRetryBlocked = couiRecovery.blocked
        if (couiRecovery.fallback) RuntimeLog.event("render.coui",
            "recovered interrupted=${couiRecovery.interrupted} blocked=${couiRecovery.blocked}")
        val previousGlassFallback = GlassStartupGuard.recoverOnLaunch(glassStore)
        val prefs = getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
        val needsRenderRepair = !prefs.getBoolean("source_refactor_renderer_guard_v1", false)
        if (needsRenderRepair) {
            // Affected installs get a stable non-sampling first run. Persist the lock
            // so a process restart cannot silently re-enable the failing GPU path.
            val couiLocked = couiStore.commit(mapOf(GlassStartupGuard.COMPATIBILITY_LOCK to true))
            val glassLocked = glassStore.commit(mapOf(GlassStartupGuard.COMPATIBILITY_LOCK to true))
            if (couiLocked && glassLocked) prefs.edit().putBoolean("source_refactor_renderer_guard_v1", true).apply()
        }
        MusicRuntime.couiCompatibilityFallback = previousCouiFallback || needsRenderRepair
        MusicRuntime.glassCompatibilityFallback =
            previousGlassFallback || needsRenderRepair || MusicRuntime.startupCompatibilityFallback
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
            FoldWindowHost {
                NailongApplication(rootViewModel, onFirstScreenStable = {
                    if (bootPending && AppStartupGuard.finish(glassStore)) bootPending = false
                })
            }
        }
    }
}

@Composable
private fun NailongApplication(rootViewModel: NailongRootViewModel, onFirstScreenStable: () -> Unit) {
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
    var crashChecked by remember { mutableStateOf(false) }
    var crashReport by remember { mutableStateOf<CrashReportStore.Pending?>(null) }
    LaunchedEffect(Unit) {
        crashReport = withContext(Dispatchers.IO) { runCatching { CrashReportStore.pending(earlyContext.applicationContext) }.getOrNull() }
        crashChecked = true
    }
    if (!crashChecked) {
        Box(Modifier.fillMaxSize().background(earlyBackground), contentAlignment = Alignment.Center) {
            Text("NLmusic", color = earlyForeground, fontSize = 24.sp)
        }
        return
    }
    crashReport?.let { report ->
        CrashReportScreen(report, earlyBackground, earlyForeground, earlySecondary) { crashReport = null }
        return
    }
    var tryCompatibleUi by rememberSaveable { mutableStateOf(false) }
    if (MusicRuntime.startupEmergencyMode && !tryCompatibleUi) {
        Column(Modifier.fillMaxSize().background(earlyBackground)
            .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text(androidx.compose.ui.res.stringResource(R.string.ui_safe_start), color = earlyForeground, fontSize = 24.sp)
            Spacer(Modifier.height(16.dp))
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_9b63f35605a3),
                color = earlyForeground)
            Spacer(Modifier.height(12.dp))
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_ba3a672ee08f),
                color = earlySecondary)
            Spacer(Modifier.height(22.dp))
            Button(onClick = { tryCompatibleUi = true }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_8b7082b185df)) }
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
            Text("NLmusic", color = earlyForeground, fontSize = 24.sp)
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
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_46afa0dc2cf7), color = earlyForeground,
                modifier = Modifier.padding(24.dp))
        }
        return
    }
    val player = remember(context.applicationContext) {
        try { MusicRuntime.player(context.applicationContext) }
        catch (error: Exception) {
            android.util.Log.e("NailongMusic", "Audio player initialization failed", error)
            null
        } catch (error: LinkageError) {
            RuntimeLog.error("startup.player", "Player dependency initialization failed", error)
            null
        }
    }
    if (player == null) {
        Box(Modifier.fillMaxSize().background(earlyBackground),
            contentAlignment = Alignment.Center) {
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_b617c42a3149), color = earlyForeground)
        }
        return
    }
    val entry = remember(rootViewModel, user) {
        try { rootViewModel.initialize(context, user) }
        catch (error: Exception) {
            RuntimeLog.error("startup.entry", "Entry initialization failed", error)
            null
        } catch (error: LinkageError) {
            RuntimeLog.error("startup.entry", "Entry dependency initialization failed", error)
            null
        }
    }
    if (entry == null) {
        Box(Modifier.fillMaxSize().background(earlyBackground).padding(24.dp),
            contentAlignment = Alignment.Center) {
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_1e3d25e4977d), color = earlyForeground)
        }
        return
    }
    val updater = entry.updater
    val announcement = entry.announcement
    // Keep the state holder (not a captured value) in the movable Compose subtree.
    val entryUiState = entry.uiState.collectAsStateWithLifecycle()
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
    var startupTrackRestored by remember(player, user) { mutableStateOf(false) }
    LaunchedEffect(player, user, user.dataLoaded, introCompleted, updater.gate, MusicRuntime.isForeground) {
        // Only restore after the version gate permits playback and the app is foregrounded.
        if (!startupTrackRestored && user.dataLoaded && introCompleted && updater.gate is VersionGate.Ready && MusicRuntime.isForeground) {
            delay(180L)
            InteractionNetworkGate.awaitIdle()
            MusicRuntime.refreshCloudAtStartup(context)
            runCatching { player.restoreLastTrack(user.recent.firstOrNull()) }
            .onFailure { android.util.Log.e("NailongMusic", "Track restore failed", it) }
            startupTrackRestored = true
        }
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
    val liquidGlassEnabled = !DebugRender.disableMaterial && !colorOsStyle && user.settings.liquidGlassEnabled &&
        user.settings.glassChromaticAberration &&
        MusicRuntime.glassStartupReady && !MusicRuntime.glassCompatibilityFallback
    // Load the music/settings shell using the opaque Glasmio material first. Only after
    // the root route exists and frames have passed do we opt into expensive refraction.
    LaunchedEffect(user, updater, user.dataLoaded, updater.gate,
        user.settings.liquidGlassEnabled, user.settings.glassChromaticAberration, user.settings.uiStyle,
        MusicRuntime.glassCompatibilityFallback, introCompleted,
        MusicRuntime.glassStartupReady, MusicRuntime.isForeground) {
        if (!MusicRuntime.glassStartupReady && !MusicRuntime.glassCompatibilityFallback &&
            !colorOsStyle && user.settings.liquidGlassEnabled && user.settings.glassChromaticAberration && MusicRuntime.isForeground &&
            user.dataLoaded && introCompleted && updater.gate is VersionGate.Ready) {
            repeat(2) { withFrameNanos { } }
            delay(5_000)
            InteractionNetworkGate.awaitIdle()
            if (MusicRuntime.isForeground && !colorOsStyle && user.settings.liquidGlassEnabled &&
                user.settings.glassChromaticAberration &&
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

    val couiBlurEnabled = !DebugRender.disableMaterial && colorOsStyle && user.settings.couiBlurEnabled &&
        MusicRuntime.couiBlurReady && !MusicRuntime.couiCompatibilityFallback &&
        !MusicRuntime.startupCompatibilityFallback &&
        io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported()
    // Retry transient compatibility failures while keeping the original shader,
    // startup and durable crash guards. Never override a user's explicit off switch.
    LaunchedEffect(colorOsStyle, user.settings.couiBlurEnabled, user.dataLoaded,
        introCompleted, updater.gate, MusicRuntime.isForeground,
        MusicRuntime.startupCompatibilityFallback, MusicRuntime.couiRetryBlocked,
        MusicRuntime.couiBlurReady, DebugRender.disableMaterial) {
        if (!colorOsStyle || !user.settings.couiBlurEnabled) {
            if (MusicRuntime.couiBlurReady) finishCouiSession(context)
            MusicRuntime.couiBlurReady = false
            return@LaunchedEffect
        }
        fun eligible() = user.dataLoaded && introCompleted && updater.gate is VersionGate.Ready &&
            CouiRecoveryPolicy.eligible(user.settings.couiBlurEnabled,
                user.settings.uiStyle == "ColorOS流体", MusicRuntime.isForeground,
                io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported(),
                !MusicRuntime.startupCompatibilityFallback, MusicRuntime.couiRetryBlocked,
                MusicRuntime.couiBlurReady, DebugRender.disableMaterial)
        if (!eligible()) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        while (eligible()) {
            delay(CouiRecoveryPolicy.RETRY_DELAY_MS)
            if (!eligible()) break
            InteractionNetworkGate.awaitIdle()
            if (!eligible()) break
            if (GlassStartupGuard.arm(couiGuardStore(context))) {
                MusicRuntime.couiCompatibilityFallback = false
                MusicRuntime.couiBlurReady = true
                RuntimeLog.event("render.coui", "guarded material retry enabled")
                break
            }
            // Failed storage writes are transient candidates; retry every five
            // seconds without ever enabling an unprotected shader.
            MusicRuntime.couiCompatibilityFallback = true
            RuntimeLog.event("render.coui", "guard write failed; compatibility material retained")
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
    val uiScale = DebugRender.uiScale.takeIf { it > 0 } ?: user.settings.uiScalePercent
    val scaledDensity = remember(baseDensity, uiScale) {
        Density(baseDensity.density * (uiScale / 100f), baseDensity.fontScale)
    }
    // Observe on the Initial pass so child scrolls/sliders still receive their gestures.
    // No pointer is consumed here; streaming audio and local UI never wait on network.
    val refreshPreference = DebugRender.refresh.takeIf { it >= 0 } ?: user.settings.refreshRateHz
    val refreshStatus = rememberAppRefreshRate(refreshPreference)
    val requestedRate by remember(refreshStatus) { derivedStateOf { refreshStatus.value.requested } }
    val touchGate = Modifier.fillMaxSize().appFrameRate(requestedRate).pointerInput(Unit) {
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
    CompositionLocalProvider(LocalDensity provides scaledDensity, LocalTapHaptics provides user.settings.tapHaptics,
        LocalPredictiveBack provides user.settings.predictiveBack,
        LocalTransparentBackgroundControls provides (user.settings.primaryBackgroundId.isNotBlank() && user.settings.transparentBackgroundControls),
        LocalDisplayRefreshStatus provides refreshStatus,
        LocalAppRefreshPreference provides refreshPreference,
        LocalAppFrameRate provides requestedRate,
        LocalGlasmioPopupFrameRate provides requestedRate) {
        ApplySystemTapFeedbackSetting(user.settings.tapHaptics)
        // Move the same Compose subtree between compatible/glass hosts. Switching
        // material must not recreate the player, page or startup animation state.
        val appContent = remember(user, player, updater, announcement, announcementScope, entryUiState) {
            movableContentOf {
                when (val gate = entryUiState.value.gate.let { if (it == updater.gate) it else updater.gate }) {
                    is VersionGate.Checking -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(androidx.compose.ui.res.stringResource(R.string.ui_checking_version), style = AppTypography.subheadline)
                    }
                    is VersionGate.Required -> UpdateRequiredScreen(updater, gate.version)
                    VersionGate.Ready -> if (entryUiState.value.dataLoaded) MusicRoot(user, player, updater,
                        onFirstScreenReady = { introCompleted = true }, onAnnouncement = {
                            announcement.openManual()
                            announcementScope.launch { announcement.check(force = true) }
                        }) else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(androidx.compose.ui.res.stringResource(R.string.ui_preparing_app), style = AppTypography.subheadline,
                            color = LocalGlassColors.current.secondaryContent)
                    }
                }
                // A malformed announcement/Markdown renderer must not reopen the crash
                // loop in recovery mode; the announcement is still accessible in Settings.
                if (entryUiState.value.gate == VersionGate.Ready && updater.gate == VersionGate.Ready && !MusicRuntime.startupCompatibilityFallback)
                    AnnouncementDialog(announcement)
            }
        }
        if (colorOsStyle) {
            ColorOsFluidTheme(user.settings, couiBlurEnabled) {
                ColorOsRootScaffold(modifier = touchGate) {
                    Box(Modifier.fillMaxSize()) {
                        PrimaryPageBackground(user.settings, Modifier.matchParentSize())
                        appContent()
                    }
                }
            }
        } else {
            val palette = ThemeColors.iosColors(user.settings, isDark)
            GlasmioTheme(
                isDark = isDark,
                colors = palette,
                colorScheme = io.github.neoruaa.glasmio.core.glasmioColorScheme(isDark, palette.accent).copy(
                    background = palette.groupedBackground, surface = palette.elevatedBackground,
                    onBackground = palette.content, onSurface = palette.content),
                appearance = GlassAppearance(
                    liquidGlassEnabled = liquidGlassEnabled,
                    reduceTransparency = !liquidGlassEnabled,
                    chromaticAberration = user.settings.glassChromaticAberration,
                    dispersionMultiplier = DebugRender.dispersionPercent / 100f,
                    refractionMultiplier = DebugRender.refractionPercent / 100f,
                    // Level 0 is the upstream Glasmio look, with unchanged shader parameters.
                    blurMultiplier = 1f + (DebugRender.glassClarity.takeIf { it >= 0 } ?: user.settings.glassClarityLevel).coerceIn(0, 4) * 0.35f,
                ),
            ) {
                val canvasColor = LocalGlassColors.current.groupedBackground
                if (liquidGlassEnabled) {
                    // The outer source is just a uniform theme fill. Use Glasmio's built-in
                    // coordinate-independent canvas source instead of recording a screen-sized
                    // layer of a single color. MusicRoot still captures actual page content
                    // for the floating navigation and search when the page is settled.
                    val drawCanvas: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit =
                        remember(canvasColor) { { drawRect(canvasColor) } }
                    val canvasBackdrop = io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop(drawCanvas)
                    GlasmioBackdropProvider(canvasBackdrop) {
                        Box(touchGate.background(canvasColor)) {
                            PrimaryPageBackground(user.settings, Modifier.matchParentSize())
                            appContent()
                        }
                    }
                } else {
                    // Compatibility fallback is kept inside the iOS-style branch only.
                    GlasmioBackdropProvider(emptyBackdrop()) {
                        Box(touchGate.background(canvasColor)) {
                            PrimaryPageBackground(user.settings, Modifier.matchParentSize())
                            appContent()
                        }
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
    LaunchedEffect(context.applicationContext) {
        // Do not let an optional download history initializer terminate the first screen.
        try { SongDownloads.restore(context.applicationContext) }
        catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { RuntimeLog.error("startup.download", "Download history restore failed", error) }
        catch (error: LinkageError) { RuntimeLog.error("startup.download", "Download dependency unavailable", error) }
    }
    val colorOsStyle = LocalColorOsFluidStyle.current
    val accountVaultState by produceState<MusicAccountVault?>(null, context.applicationContext) {
        value = withContext(Dispatchers.IO) {
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                MusicAccountVault(context.applicationContext)
            }
        }
    }
    val accountVault = accountVaultState ?: run {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(androidx.compose.ui.res.stringResource(R.string.ui_loading_accounts)) }
        return
    }
    var recognitionVisible by remember { mutableStateOf(false) }
    if (recognitionVisible) RecognitionDialog(player,
        onPlay = { MusicRuntime.playOrResolve(context.applicationContext,it) },
        onClose = { recognitionVisible=false })
    val accountSummaries = accountVault.accounts()
    val kugouVip = remember(accountVault) { KugouVipController(context.applicationContext) }
    val kugouOwner = accountSummaries.firstOrNull { it.provider == MusicAccountProvider.KUGOU &&
        it.enabled && it.hasSession }?.neteaseProfile?.id.orEmpty()
    val kugouCookie = if (kugouOwner.isNotBlank()) accountVault.sessionCookie(MusicAccountProvider.KUGOU) else null
    LaunchedEffect(kugouOwner, kugouCookie, MusicRuntime.isForeground) {
        kugouVip.select(kugouOwner)
        if (kugouCookie == null || !MusicRuntime.isForeground) return@LaunchedEffect
        while (true) {
            kugouVip.refresh(kugouOwner, kugouCookie, automatic = true)
            delay(300_000)
        }
    }
    val qqAccountCookie = accountSummaries.firstOrNull {
        it.provider == MusicAccountProvider.QQ && it.enabled && it.neteaseProfile != null
    }?.let { accountVault.sessionCookie(MusicAccountProvider.QQ) }
    val additionalAccountKeys = accountSummaries.filter {
        it.provider in setOf(MusicAccountProvider.QQ, MusicAccountProvider.KUGOU) && it.enabled && it.neteaseProfile != null
    }.map { "${it.provider.id}:${it.neteaseProfile?.id}" }
    val qishuiAccountCookie = accountSummaries.firstOrNull {
        it.provider == MusicAccountProvider.QISHUI && it.enabled && it.neteaseProfile != null
    }?.let { accountVault.sessionCookie(MusicAccountProvider.QISHUI) }
    val neteaseAccountCookie = accountSummaries.firstOrNull {
        it.provider == MusicAccountProvider.NETEASE && it.enabled && it.hasSession
    }?.let { accountVault.sessionCookie(MusicAccountProvider.NETEASE) }
    // Retained Activity handles orientation updates, so portrait/landscape navigation
    // can animate instead of jumping between two newly-created Compose trees.
    val fold = LocalNLFold.current
    val landscape = fold?.separating != true &&
        (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            (fold.posture == Posture.Flat && LocalConfiguration.current.screenWidthDp >= 600))
    var tab by rememberSaveable { mutableStateOf("home") }
    LaunchedEffect(tab) { if (tab !in setOf("home", "brush", "mine", "settings")) tab = "home" }
    var qishuiModes by remember(qishuiAccountCookie) { mutableStateOf(QISHUI_BASE_MODES) }
    var qishuiModesNote by remember(qishuiAccountCookie) { mutableStateOf("") }
    LaunchedEffect(qishuiAccountCookie, MusicRuntime.isForeground, tab) {
        if (!MusicRuntime.isForeground || tab !in setOf("home", "brush")) return@LaunchedEffect
        val cookie = qishuiAccountCookie ?: run { qishuiModesNote = "登录汽水账号后可加载全部场景"; return@LaunchedEffect }
        try {
            val modes = withContext(Dispatchers.IO) { QishuiProvider.listeningModes(cookie) }
            if (MusicAccountVault.qishuiSession() == cookie) {
                qishuiModes = modes
                qishuiModesNote = if (modes.size <= QISHUI_BASE_MODES.size) "汽水暂未返回更多音乐风格与生活场景" else ""
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { qishuiModesNote = "场景列表暂不可用，保留已读取的模式" }
    }
    var platform by remember(user) { mutableStateOf(Platform.entries.firstOrNull { it.key == user.settings.homePlatformKey } ?: Platform.NETEASE) }
    var collection by remember { mutableStateOf<MusicCollection?>(null) }
    var collectionRefreshGeneration by remember { mutableIntStateOf(0) }
    var forceCollectionRefresh by remember { mutableStateOf<MusicCollection?>(null) }
    // Each platform starts on its first REAL LX category, not an unsupported 推荐.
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
    var playerTapWave by remember { mutableStateOf(false) }
    val openMiniByTap: () -> Unit = { playerTapWave = true; playerExpanded = true }
    val openMiniByGesture: () -> Unit = { playerTapWave = false; playerExpanded = true }
    var playerSheetExpansion by remember { mutableFloatStateOf(0f) }
    val miniPlayerBounds = remember { mutableStateOf<Rect?>(null) }
    var secondary by rememberSaveable { mutableStateOf<String?>(null) }
    val brushFullPage = tab == "brush" && collection == null && secondary == null && !searchActive
    var artistAnchor by remember { mutableStateOf<MusicTrack?>(null) }
    var artistReference by remember { mutableStateOf<ArtistReference?>(null) }
    var artistSelection by remember { mutableStateOf<MusicTrack?>(null) }
    var albumAnchor by remember { mutableStateOf<AlbumReference?>(null) }
    var albumReturnToArtist by remember { mutableStateOf(false) }
    val playScope = rememberCoroutineScope()
    val lanSession = remember(context, player) { LanListenSession(context, player, playScope) }
    var lanDialog by remember { mutableStateOf(false) }
    LaunchedEffect(lanSession.requests.size) { if (lanSession.requests.isNotEmpty()) lanDialog = true }
    DisposableEffect(lanSession) { onDispose { lanSession.leave() } }
    val libraryStatus = remember { mutableStateOf("") }
    var libraryScanJob by remember { mutableStateOf<Job?>(null) }
    var duplicateReview by remember { mutableStateOf<LibraryScan?>(null) }
    var mergingLibrary by remember { mutableStateOf(false) }
    var confirmLibraryRefresh by remember { mutableStateOf(false) }
    var folderScanning by remember { mutableStateOf(false) }
    fun refreshLibrary() {
        if (libraryScanJob != null || duplicateReview != null || folderScanning) return
        val previousPreferred = user.preferredSources.toMap()
        libraryScanJob = playScope.launch {
            libraryStatus.value = "正在读取收藏、试听和歌单…"
            try {
                val scan = LibraryRefresh.scan(context.applicationContext, user) { libraryStatus.value = it }
                user.applyLibraryChecks(scan.checks, previousPreferred)
                val switched = scan.checks.count { it.playable?.sameSong(it.song) == false }
                val unverified = scan.checks.count { it.playable == null }
                val covers = scan.checks.count { it.cover.isNotBlank() && it.cover != it.song.cover }
                val borrowedLyrics = scan.checks.count { it.lyrics.alternate != null }
                libraryStatus.value = if (scan.checks.isEmpty() && scan.incompletePlaylists == 0) "没有可检查的歌曲" else
                    "已检查 ${scan.checks.size} 首 · 换源 $switched 首 · 封面已补齐 $covers 首 · 跨平台歌词 $borrowedLyrics 首 · 暂未验证 $unverified 首" +
                        if (scan.incompletePlaylists > 0) " · ${scan.incompletePlaylists} 个在线歌单未读完整" else ""
                duplicateReview = scan.takeIf { it.duplicates.isNotEmpty() }
            } catch (cancel: CancellationException) {
                libraryStatus.value = "已停止检查"
                throw cancel
            } catch (_: Exception) {
                libraryStatus.value = "刷新未完成，请稍后重试"
            } finally {
                libraryScanJob = null
            }
        }
    }
    val onSong: (MusicTrack) -> Unit = { song ->
        MusicRuntime.playOrResolve(context.applicationContext, song)
    }
    var searchQuery by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var submittedSearch by remember { mutableStateOf("") }
    var searchSubmitRevision by remember { mutableIntStateOf(0) }
    var searchKind by remember { mutableStateOf(SearchKind.MUSIC) }
    var inPlaylistSearch by remember { mutableStateOf(false) }
    var searchPlatform by remember(user) { mutableStateOf(Platform.entries.firstOrNull { it.key == user.settings.lastSearchPlatformKey } ?: Platform.NETEASE) }
    var searchAllPlatforms by rememberSaveable { mutableStateOf(user.settings.lastSearchAllPlatforms ?: user.settings.defaultSearchAllPlatforms) }
    fun rememberSearchSelection() {
        user.updateSettings(user.settings.copy(lastSearchPlatformKey = searchPlatform.key, lastSearchAllPlatforms = searchAllPlatforms))
    }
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
            "stats", "backup", "storage", "about", "privacy", "network", "license", "disclaimer", "accounts", "artist" -> secondary!!
            else -> "detail"
        }
        else -> tab
    }
    // Keep the last foreground page attributed while the Activity is stopped.
    // The process-owned reporter survives Compose recomposition and configuration changes.
    LaunchedEffect(user.settings.analyticsEnabled, MusicRuntime.isForeground, analyticsPage, launchOverlayVisible) {
        if (user.settings.analyticsEnabled && MusicRuntime.isForeground && !launchOverlayVisible) {
            delay(180L)
            InteractionNetworkGate.awaitIdle()
            withContext(Dispatchers.IO) { ActivityAnalytics.visit(context.applicationContext, analyticsPage) }
        }
    }

    val homeState = rememberLazyListState()
    val brushState = rememberLazyListState()
    var brushPagerMoving by remember { mutableStateOf(false) }
    val mineState = rememberLazyListState()
    val settingsState = rememberLazyListState()
    var settingSearchFocus by remember { mutableStateOf<SettingSearchFocus?>(null) }
    LaunchedEffect(secondary, tab, searchActive) {
        if (!searchActive && settingSearchFocus?.entry?.destination != secondary) settingSearchFocus = null
    }
    val detailListStates = remember { object : LinkedHashMap<String, androidx.compose.foundation.lazy.LazyListState>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, androidx.compose.foundation.lazy.LazyListState>?): Boolean = size > 32
    } }
    fun listStateFor(key: String): androidx.compose.foundation.lazy.LazyListState =
        detailListStates.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState() }
    fun detailListState(item: MusicCollection): androidx.compose.foundation.lazy.LazyListState =
        listStateFor("${item.platform.key}:${item.kind}:${item.id}")
    val unusedDetailState = rememberLazyListState()
    val detailState = collection?.let(::detailListState) ?: unusedDetailState
    val myDownloadsState = rememberLazyListState()
    val listenSaveState = rememberLazyListState()
    val xiaomiIslandState = rememberLazyListState()
    val colorOsIslandState = rememberLazyListState()
    val backupState = rememberLazyListState()
    val storageState = rememberLazyListState()
    val networkUsageState = rememberLazyListState()
    val statsState = rememberLazyListState()
    var statsRefresh by remember { mutableIntStateOf(0) }
    var networkUsageRefresh by remember { mutableIntStateOf(0) }
    val neteaseProfileId = accountSummaries.firstOrNull { it.provider == MusicAccountProvider.NETEASE }
        ?.neteaseProfile?.id
    // Single caller per provider, fixed start-to-start interval while the app
    // is visible or playing. Android cannot guarantee a 60s wakeup after process death.
    val accountSyncActive = MusicRuntime.isForeground || player.playing
    LaunchedEffect(additionalAccountKeys, accountSyncActive, statsRefresh) {
        if (additionalAccountKeys.isEmpty() || !accountSyncActive) return@LaunchedEffect
        kotlinx.coroutines.coroutineScope {
            for (provider in listOf(MusicAccountProvider.QQ, MusicAccountProvider.KUGOU)) launch {
                while (true) {
                    val started = android.os.SystemClock.elapsedRealtime()
                    try { accountVault.syncAdditionalLibrary(provider) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { }
                    delay((60_000L - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(1_000L))
                }
            }
        }
    }
    val qishuiProfileId = accountSummaries.firstOrNull { it.provider == MusicAccountProvider.QISHUI }
        ?.neteaseProfile?.id
    LaunchedEffect(qishuiAccountCookie != null, qishuiProfileId, accountSyncActive, statsRefresh) {
        if (qishuiAccountCookie == null || !accountSyncActive) return@LaunchedEffect
        while (true) {
            val started = android.os.SystemClock.elapsedRealtime()
            try { accountVault.syncQishuiLibrary() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { }
            delay((60_000L - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(1_000L))
        }
    }
    LaunchedEffect(neteaseAccountCookie != null, neteaseProfileId, accountSyncActive, statsRefresh) {
        if (neteaseAccountCookie == null || !accountSyncActive) return@LaunchedEffect
        while (true) {
            val started = android.os.SystemClock.elapsedRealtime()
            try { accountVault.syncNeteaseLibrary() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { }
            delay((60_000L - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(1_000L))
        }
    }
    val downloadState = rememberLazyListState()
    val aboutState = rememberLazyListState()
    val disclaimerState = rememberLazyListState()
    val licenseState = rememberLazyListState()
    val privacyState = rememberLazyListState()
    val networkState = rememberLazyListState()
    val accountState = rememberLazyListState()
    val neteaseTasksState = rememberLazyListState()
    val neteaseCloudState = rememberLazyListState()
    val kugouCloudState = rememberLazyListState()
    val kugouOwnerId = accountSummaries.firstOrNull { it.provider == MusicAccountProvider.KUGOU && it.enabled && it.hasSession }?.neteaseProfile?.id
    val showKugouCloud = accountVault.cloudVisible(MusicAccountProvider.KUGOU)
    val showNeteaseCloud = accountVault.cloudVisible(MusicAccountProvider.NETEASE)
    val neteaseTasks = remember(accountVault) { NeteaseTaskController(context.applicationContext, accountVault) }
    val neteaseOwnerId = accountSummaries.firstOrNull {
        it.provider == MusicAccountProvider.NETEASE && it.enabled && it.hasSession
    }?.neteaseProfile?.id
    LaunchedEffect(neteaseTasks, neteaseOwnerId, MusicAccountVault.sessionRevision, MusicRuntime.isForeground) {
        if (neteaseOwnerId != null && MusicRuntime.isForeground) neteaseTasks.whileForeground(neteaseOwnerId)
    }
    val artistState = rememberLazyListState()
    val albumState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val showSearchNav = searchActive && !imeVisible
    val activeState = when {
        searchActive -> searchState
        collection != null -> detailState
        secondary == "backup" -> backupState
        secondary == "storage" -> storageState
        secondary == "networkUsage" -> networkUsageState
        secondary == "stats" -> statsState
        secondary == "myDownloads" -> myDownloadsState
        secondary == "listenSave" -> listenSaveState
        secondary == "settings:xiaomiIsland" -> xiaomiIslandState
        secondary == "settings:colorOsIsland" -> colorOsIslandState
        secondary?.startsWith("settings:") == true -> listStateFor(secondary.orEmpty())
        secondary == "downloads" -> downloadState
        secondary == "about" -> aboutState
        secondary == "disclaimer" -> disclaimerState
        secondary == "license" -> licenseState
        secondary == "privacy" -> privacyState
        secondary == "network" -> networkState
        secondary == "accounts" -> accountState
        secondary == "neteaseTasks" -> neteaseTasksState
        secondary == "kugouCloud" -> kugouCloudState
        secondary == "neteaseCloud" -> neteaseCloudState
        secondary == "artist" -> artistState
        secondary == "album" -> albumState
        tab == "home" -> homeState
        tab == "brush" -> brushState
        tab == "mine" -> mineState
        else -> settingsState
    }
    LaunchedEffect(activeState, tab, searchActive) {
        try { snapshotFlow { activeState.isScrollInProgress || (tab == "brush" && !searchActive && brushPagerMoving) }.collect { InteractionNetworkGate.setPageScrolling(it) } }
        finally { InteractionNetworkGate.setPageScrolling(false) }
    }
    val navScroll = rememberAppNavigationScrollState(activeState,
        enabled = !imeVisible && !searchActive, colorOsStyle = colorOsStyle)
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
    val searchGate = remember(searchActive) { PageLoadGate(ready = searchActive) }

    var charts by remember(platform) { mutableStateOf(ResultPage(MusicApi.baselineCharts(platform), "正在更新封面…", false)) }
    var searchCharts by remember(searchPlatform) { mutableStateOf(ResultPage(MusicApi.baselineCharts(searchPlatform))) }
    val searchCookie = when (searchPlatform) {
        Platform.NETEASE -> neteaseAccountCookie
        Platform.QISHUI -> qishuiAccountCookie
        Platform.QQ -> qqAccountCookie
        else -> null
    }
    var searchDaily by remember(searchPlatform, searchCookie) { mutableStateOf(ResultPage<MusicTrack>(emptyList())) }
    val online by OfflineMode.rememberOnline(context)
    val dailyPlatform = platform
    var dailyQishuiMode by remember(user) { mutableStateOf(normalizeQishuiFeedMode(
        user.brushChoice("homeQishuiMode", "default"))) }
    var dailyRefreshGeneration by remember(platform) { mutableIntStateOf(0) }
    val biliSessionGeneration = BilibiliProvider.sessionGeneration

    val dailyCookie = when (dailyPlatform) {
        Platform.NETEASE -> neteaseAccountCookie
        Platform.QISHUI -> qishuiAccountCookie
        Platform.QQ -> qqAccountCookie
        else -> null
    }
    val dailySessionKey = remember(dailyCookie) { accountScopeKey(dailyCookie) }
    val dailyAccountKey = "${dailyPlatform.key}:${dailySessionKey}:${if (dailyPlatform == Platform.QISHUI) dailyQishuiMode else ""}"
    var dailyBusy by remember(dailyAccountKey) { mutableStateOf(true) }
    var dailyLoaded by remember(dailyAccountKey) { mutableStateOf(false) }
    var dailyLoadedAccountKey by remember(dailyAccountKey) { mutableStateOf("") }
    var daily by remember(dailyAccountKey) { mutableStateOf(ResultPage<MusicTrack>(emptyList(), "正在读取每日推荐…", false)) }
    var recentPlaylists by remember(platform) { mutableStateOf(ResultPage<MusicCollection>(emptyList(), "正在加载…", false)) }
    var seenBiliGeneration by remember { mutableLongStateOf(biliSessionGeneration) }
    LaunchedEffect(biliSessionGeneration) {
        if(seenBiliGeneration != biliSessionGeneration) {
            seenBiliGeneration=biliSessionGeneration
            player.invalidateAccountPlayback(Platform.BILIBILI)
            if(collection?.platform == Platform.BILIBILI) collectionRefreshGeneration++
        }
        if (platform == Platform.BILIBILI) {
            dailyRefreshGeneration++
            recentPlaylists = ResultPage(emptyList(), "正在加载收藏夹…", false)
            featuredPage = 1
        }
    }
    LaunchedEffect(biliSessionGeneration, accountSyncActive, statsRefresh) {
        if (!BilibiliProvider.loggedIn) { accountVault.syncBilibiliLibrary(); return@LaunchedEffect }
        if (!accountSyncActive) return@LaunchedEffect
        while (true) {
            val started = android.os.SystemClock.elapsedRealtime()
            try { accountVault.syncBilibiliLibrary() }
            catch (c: CancellationException) { throw c } catch (_: Exception) { }
            delay((60_000L - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(1_000L))
        }
    }
    val retainedDetailTracks = remember { mutableStateMapOf<String, ResultPage<MusicTrack>>() }
    fun detailKey(item: MusicCollection) = "${item.platform.key}:${item.kind}:${item.id}"
    var detailTracks by remember(collection, collectionRefreshGeneration) {
        mutableStateOf(collection?.let { retainedDetailTracks[detailKey(it)] }
            ?: ResultPage<MusicTrack>(emptyList(), "正在加载…", false))
    }
    SideEffect { collection?.let { retainedDetailTracks[detailKey(it)] = detailTracks } }
    var searchResults by remember { mutableStateOf(ResultPage<MusicTrack>(emptyList())) }
    var playlistSearchItems by remember(collection, searchActive, inPlaylistSearch, biliSessionGeneration) { mutableStateOf<ResultPage<MusicTrack>?>(null) }
    LaunchedEffect(collection, searchActive, inPlaylistSearch, online, biliSessionGeneration) {
        val target=collection ?: return@LaunchedEffect
        if(!searchActive || !inPlaylistSearch) return@LaunchedEffect
        val loaded=detailTracks.items.toMutableList()
        var page=detailTracks.page
        var more=detailTracks.hasMore
        try {
            if(loaded.isEmpty() && (online || target.isLocalPlaylist)) {
                val first=MusicApi.tracks(target,1,priority=true)
                loaded.addAll(first.items);page=first.page;more=first.hasMore
            }
            while(more && page<100 && online) {
                val next=MusicApi.tracks(target,page+1,priority=true)
                if(next.failed || next.items.isEmpty()) break
                loaded.addAll(next.items);more=next.hasMore;page++
            }
        } catch(c: kotlinx.coroutines.CancellationException) {throw c}
        catch(_: Exception) {more=true}
        playlistSearchItems=ResultPage(loaded.distinctBy {it.libraryKey},note=if(more) "仅搜索已读取的歌曲" else "")
    }
    var searchPlaylists by remember { mutableStateOf(ResultPage<MusicCollection>(emptyList())) }
    var hotWords by remember { mutableStateOf(ResultPage<String>(emptyList())) }
    var loadingMore by remember { mutableStateOf(false) }
    var searchGeneration by remember { mutableIntStateOf(0) }
    var loadingMoreFeatured by remember(platform) { mutableStateOf(false) }
    var loadingMoreTracks by remember(collection, collectionRefreshGeneration) { mutableStateOf(false) }
    var chartBusy by remember { mutableStateOf(true) }
    var searchBusy by remember { mutableStateOf(false) }

    fun openArtist(song: MusicTrack, ref: ArtistReference) {
        artistAnchor = song
        artistReference = ref
        artistSelection = null
        playerExpanded = false
        collection = null
        secondary = "artist"
        searchReturns.clear()
        searchActive = false
        navScroll.expand()
        playScope.launch { artistState.scrollToItem(0) }
    }
    fun chooseArtist(song: MusicTrack) {
        val refs = artistReferences(song)
        if (refs.size > 1) {
            playerExpanded = false
            artistSelection = song
        } else refs.firstOrNull()?.let { openArtist(song, it) }
    }
    fun openBrushAlbum(album: AlbumReference) {
        albumAnchor = album
        albumReturnToArtist = false
        collection = null
        secondary = "album"
        searchReturns.clear()
        searchActive = false
        navScroll.expand()
        playScope.launch { albumState.scrollToItem(0) }
    }
    val destination = musicDestination(tab, secondary, collection)
    val sceneHistory = remember { MusicSceneStack(destination) }
    SideEffect { sceneHistory.record(destination) }
    // Reuse the existing Glasmio/COUI AnimatedContent; seek it instead of navigating
    // ahead of the user's finger. The real destination is still the single source of truth.
    val pageSeek = remember { SeekableTransitionState(destination) }
    val pageTransition = rememberTransition(pageSeek, label = "ios-page-navigation")
    var previewTarget by remember { mutableStateOf<MusicPageDestination?>(null) }
    var previewGestureActive by remember { mutableStateOf(false) }
    // Keep the same pair of scenes and the same transition spec through the entire
    // gesture AND settlement. Clearing the target at finger-up used to swap specs
    // mid-animation, causing an apparent snap or an incorrect outgoing page.
    LaunchedEffect(destination, previewTarget, previewGestureActive) {
        if (previewGestureActive) return@LaunchedEffect
        val preview = previewTarget
        if (pageSeek.currentState == destination && pageSeek.targetState != destination) {
            val settling = Animatable(pageSeek.fraction)
            coroutineScope {
                val seek = launch {
                    snapshotFlow { settling.value }.collect { pageSeek.seekTo(it.coerceIn(0f, 1f)) }
                }
                settling.animateTo(0f, spring(dampingRatio = 1f, stiffness = 500f))
                seek.cancel()
            }
            pageSeek.snapTo(destination)
        } else if (pageSeek.currentState != destination || pageSeek.targetState != destination) {
            pageSeek.animateTo(destination)
        }
        if (previewTarget == preview) previewTarget = null
    }
    LaunchedEffect(pageTransition, launchOverlayVisible) {
        try { snapshotFlow { pageTransition.isRunning || previewTarget != null || launchOverlayVisible }.collect { InteractionNetworkGate.setPageAnimating(it) } }
        finally { InteractionNetworkGate.setPageAnimating(false) }
    }
    val detailRequestKey = collection?.let {
        "${it.platform.key}:${it.kind}:${it.id}:$collectionRefreshGeneration"
    }.orEmpty()
    val pageRequestKey = when {
        collection != null -> "detail:$detailRequestKey"
        secondary != null -> "secondary:$secondary"
        tab == "home" -> "tab:home:${platform.key}"
        else -> "tab:$tab"
    }
    val pageGate = remember(pageRequestKey) { PageLoadGate(ready = true, contentReady = if (collection != null) detailTracks.items.isNotEmpty() else charts.isLive) }
    val searchRequestGate = remember(searchActive, searchQuery.text, searchKind, searchPlatform, searchAllPlatforms, inPlaylistSearch) {
        PageLoadGate()
    }
    LaunchedEffect(platform, tab, collection, secondary, searchActive, MusicRuntime.isForeground, pageGate, online) {
        if (!online && tab == "home" && collection == null && secondary == null) { pageGate.contentReady=true; chartBusy=false; return@LaunchedEffect }
        if (!online || !MusicRuntime.isForeground || tab != "home" ||
            collection != null || secondary != null || searchActive) return@LaunchedEffect
        val cached = MusicApi.cachedCharts(platform)
        if (cached != null) charts = cached
        pageGate.contentReady = cached != null || charts.isLive
        chartBusy = !pageGate.contentReady
        try {
            snapshotFlow { pageGate.ready }.first { it }
            charts = MusicApi.charts(platform)
            pageGate.contentReady = true
        } finally { chartBusy = false }
    }
    LaunchedEffect(tab, collection, secondary, searchActive, MusicRuntime.isForeground,
        pageGate.ready, dailyRefreshGeneration, dailyAccountKey, online) {
        if (!online || !pageGate.ready || !MusicRuntime.isForeground || tab != "home" ||
            collection != null || secondary != null || searchActive ||
            (dailyLoaded && dailyLoadedAccountKey == dailyAccountKey && dailyRefreshGeneration == 0)) return@LaunchedEffect
        dailyBusy = true
        try {
            daily = MusicApi.dailyRecommendations(dailyPlatform, force = dailyRefreshGeneration > 0,
                accountCookie = dailyCookie, qishuiMode = dailyQishuiMode)
            dailyLoaded = !daily.failed
            dailyLoadedAccountKey = dailyAccountKey
            if (!daily.failed) dailyRefreshGeneration = 0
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
    val featuredSort = if (SortType.RECOMMEND in platform.availableSorts()) SortType.RECOMMEND else SortType.HOT
    LaunchedEffect(platform, tab, collection, secondary, searchActive, MusicRuntime.isForeground,
        featuredVisible, pageGate, biliSessionGeneration, online) {
        if (!online || !MusicRuntime.isForeground || tab != "home" || collection != null || secondary != null ||
            searchActive || !featuredVisible || recentPlaylists.items.isNotEmpty()) return@LaunchedEffect
        MusicApi.cachedPlaylists(platform, featuredSort)?.let { recentPlaylists = it }
        val previous = recentPlaylists
        snapshotFlow { pageGate.ready }.first { it }
        val fresh = MusicApi.playlists(platform, featuredSort, 1)
        if (recentPlaylists === previous) recentPlaylists = fresh
    }
    LaunchedEffect(platform, featuredPage, recentPlaylists, pageGate, MusicRuntime.isForeground, featuredVisible, searchActive) {
        val visible = recentPlaylists
        if (!online || !MusicRuntime.isForeground || tab != "home" || collection != null || secondary != null ||
            searchActive || !featuredVisible || !visible.hasMore || visible.failed ||
            (featuredPage + 1) * 9 < visible.items.size) return@LaunchedEffect
        snapshotFlow { pageGate.ready }.first { it }
        MusicApi.playlists(platform, featuredSort, visible.page + 1)
    }
    LaunchedEffect(collection, collectionRefreshGeneration, MusicRuntime.isForeground, searchActive, pageGate) {
        val selected = collection ?: return@LaunchedEffect
        if (!MusicRuntime.isForeground || searchActive) return@LaunchedEffect
        val priority = selected.isLocalPlaylist || user.isCollectionSaved(selected)
        val cached = if (detailTracks.items.isEmpty()) MusicApi.cachedTracks(selected, priority) else detailTracks
        if (cached != null) detailTracks = cached
        pageGate.contentReady = cached != null
        val force = forceCollectionRefresh == selected
        if (cached != null && !force) return@LaunchedEffect
        if (!selected.isLocalPlaylist) snapshotFlow { pageGate.ready }.first { it }
        detailTracks = try {
            MusicApi.tracks(selected, force = force, priority = priority)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            CrashReportStore.phase("playlist.read.failed")
            detailTracks.copy(note = "歌单读取失败，请稍后重试。", failed = true)
        }
        if (forceCollectionRefresh == selected) forceCollectionRefresh = null
        pageGate.contentReady = true
    }
    LaunchedEffect(searchActive, searchQuery.text, searchKind, searchPlatform, searchAllPlatforms, inPlaylistSearch, collection, playlistSearchItems,
        MusicRuntime.isForeground, searchGate.ready, online, searchSubmitRevision) {
        val generation = ++searchGeneration
        searchResults = ResultPage(emptyList())
        searchPlaylists = ResultPage(emptyList())
        loadingMore = false
        val term = searchQuery.text.trim()
        searchBusy = online && searchActive && searchGate.ready && MusicRuntime.isForeground && term.isNotBlank() && searchKind != SearchKind.FEATURES
        if (inPlaylistSearch && collection != null && searchActive) {
            val loaded=playlistSearchItems
            searchBusy=loaded==null
            val input = loaded?.items.orEmpty()
            val matches = withContext(Dispatchers.Default) { input.filter {
                term.isBlank() || it.title.contains(term,true) || it.artist.contains(term,true) || it.albumName.contains(term,true)
            } }
            if (generation != searchGeneration) return@LaunchedEffect
            searchResults=ResultPage(matches,note=loaded?.note.orEmpty(),total=matches.size)
            searchRequestGate.contentReady=true
            return@LaunchedEffect
        }
        if (searchKind == SearchKind.FEATURES) searchRequestGate.contentReady = true
        if (!searchBusy) { if (!online) searchRequestGate.contentReady=true; return@LaunchedEffect }
        try {
            val requestedKind = searchKind
            val requestedPlatform = searchPlatform
            val requestedAll = searchAllPlatforms
            if (submittedSearch != term) delay(250)
            submittedSearch = ""
            if (requestedKind.trackResults) {
                val result = if (requestedAll) MusicCatalogAdapters.searchCategoryAll(term, 1, requestedKind)
                    else MusicCatalogAdapters.searchCategory(requestedPlatform, term, 1, requestedKind)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (generation == searchGeneration && searchQuery.text.trim() == term) searchResults = result
            } else {
                val result = if (requestedAll) MusicApi.searchAllPlaylists(term)
                    else MusicApi.searchPlaylists(requestedPlatform, term)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (generation == searchGeneration && searchQuery.text.trim() == term) searchPlaylists = result
            }
            searchRequestGate.contentReady = true
        } finally { if (generation == searchGeneration) searchBusy = false }
    }
    LaunchedEffect(searchActive, searchPlatform, user.settings.hotSearch,
        MusicRuntime.isForeground, searchGate.ready) {
        hotWords = ResultPage(emptyList())
        if (searchGate.ready && searchActive && MusicRuntime.isForeground && user.settings.hotSearch)
            hotWords = MusicApi.hotWords(searchPlatform)
    }
    LaunchedEffect(searchActive, searchQuery.text.isBlank(), searchGate.ready, searchCookie, searchPlatform,
        MusicRuntime.isForeground, online) {
        if (inPlaylistSearch || !online || !searchActive || searchQuery.text.isNotBlank() || !searchGate.ready || !MusicRuntime.isForeground) return@LaunchedEffect
        kotlinx.coroutines.coroutineScope {
            launch { searchCharts = MusicApi.charts(searchPlatform) }
            launch { searchDaily = MusicApi.dailyRecommendations(searchPlatform, accountCookie = searchCookie, qishuiMode = dailyQishuiMode) }
        }
    }
    val onSearchMore: () -> Unit = {
        if (!inPlaylistSearch && searchKind != SearchKind.FEATURES && !loadingMore && !searchBusy && searchQuery.text.isNotBlank()) {
            val expectedPlatform = searchPlatform
            val expectedKind = searchKind
            val expectedTerm = searchQuery.text.trim()
            val all = searchAllPlatforms
            val generation = searchGeneration
            loadingMore = true
            playScope.launch {
                try {
                    if (expectedKind.trackResults) {
                        val original = searchResults
                        val nextPage = original.page + 1
                        val next = if (all) MusicCatalogAdapters.searchCategoryAll(expectedTerm, nextPage, expectedKind)
                        else MusicCatalogAdapters.searchCategory(expectedPlatform, expectedTerm, nextPage, expectedKind)
                        if (generation == searchGeneration && all == searchAllPlatforms && searchPlatform == expectedPlatform && searchKind == expectedKind &&
                            searchQuery.text.trim() == expectedTerm && searchResults === original) {
                            searchResults = original.appendPage(next) { "${it.platform.key}:${it.id}" }
                        }
                    } else {
                        val original = searchPlaylists
                        val next = if (all) MusicApi.searchAllPlaylists(expectedTerm, original.page + 1) else MusicApi.searchPlaylists(expectedPlatform, expectedTerm, original.page + 1)
                        if (generation == searchGeneration && all == searchAllPlatforms && searchPlatform == expectedPlatform && searchKind == expectedKind &&
                            searchQuery.text.trim() == expectedTerm && searchPlaylists === original) {
                            searchPlaylists = original.appendPage(next) { "${it.platform.key}:${it.id}:${it.kind}" }
                        }
                    }
                } finally { if (generation == searchGeneration) loadingMore = false }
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
        if (selected != null && forceCollectionRefresh != selected && previous.hasMore && !loadingMoreTracks) {
            val generation = collectionRefreshGeneration
            val priority = user.isCollectionSaved(selected)
            loadingMoreTracks = true
            playScope.launch {
                try {
                    val next = MusicApi.tracks(selected, previous.page + 1, priority = priority)
                    if (collection == selected && collectionRefreshGeneration == generation && detailTracks === previous) {
                        detailTracks = previous.appendPage(next, requireComplete = true) { "${it.platform.key}:${it.id}" }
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

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && !folderScanning) {
            folderScanning = true
            playScope.launch {
                try {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    val songs = scanLocalFolder(context.applicationContext, uri)
                    if (songs.isEmpty()) libraryStatus.value = "所选文件夹没有可导入的音频"
                    else {
                        val localId = "local-00000000-0000-4000-8000-000000000001"
                        val existing = user.localPlaylists.firstOrNull { it.id == localId }
                        val target = existing ?: MusicCollection(localId, "本地音乐", Platform.QQ,
                            CollectionKind.PLAYLIST, subtitle = "本地文件夹 · 离线音频")
                        val previous = existing?.let { user.localSongs(it) }.orEmpty()
                        val merged = withContext(Dispatchers.Default) {
                            (previous.asSequence() + songs.asSequence()).distinctBy { it.playableUri }.toList()
                        }
                        require(merged.size <= 10_000) { "本地音乐歌单最多保存 10000 首，请先整理列表" }
                        user.saveLocalPlaylist(target, merged)
                        libraryStatus.value = "扫描完成 · 新增 ${merged.size - previous.size} 首 · 共 ${merged.size} 首"
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (e: Exception) { libraryStatus.value = "导入失败：${e.message.orEmpty().take(100).ifBlank { "请重新选择并授权" }}" }
                finally { folderScanning = false }
            }
        }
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
            val displayName = name
            playScope.launch {
                val localSong = withContext(Dispatchers.IO) {
                    runCatching { LocalAudioMetadata.readTrack(context, uri, displayName) }
                        .getOrElse { MusicTrack(uri.toString(), displayName.substringBeforeLast("."),
                            "本地音乐", Platform.QQ, playableUri = uri.toString()) }
                }
                player.setQueue(listOf(localSong))
                player.play(localSong)
                tab = "mine"
                collection = null
                secondary = null
                searchReturns.clear()
                searchActive = false
            }
        }
    }
    val backPage: () -> Unit = {
        when {
            (collection != null || secondary == "artist" || secondary == "album" && !albumReturnToArtist) &&
                searchReturns.isNotEmpty() -> {
                val previous = searchReturns.removeAt(searchReturns.lastIndex)
                tab = previous.parent.tab
                secondary = previous.parent.secondary
                collection = previous.parent.collection
                searchPlatform = previous.platform
                searchKind = previous.kind
                searchAllPlatforms = previous.allPlatforms
                searchQuery = previous.query
                searchActive = true
            }
            sceneHistory.parentOf(destination) != null -> {
                val previous = requireNotNull(sceneHistory.parentOf(destination))
                tab = previous.tab
                secondary = previous.secondary
                collection = previous.collection
            }
            collection != null -> collection = null
            secondary == "album" -> secondary = if (albumReturnToArtist) "artist" else null
            secondary != null -> secondary = musicBackSecondary(secondary)
            tab != "home" -> {
                searchReturns.clear()
                tab = "home"
            }
        }
        navScroll.expand()
    }
    // Overlay/IME/dialog handlers take priority. Android 14+ owns system back-to-home
    // when prediction is enabled; Android 13 and disabled prediction keep legacy completion.
    val activity = LocalActivity.current
    val predictiveEnabled = LocalPredictiveBack.current
    val canPopPage = collection != null || secondary != null || tab != "home"
    val returnsToSearch = (collection != null || secondary == "artist" || secondary == "album" && !albumReturnToArtist) &&
        searchReturns.isNotEmpty()
    val parentPage = when {
        returnsToSearch -> searchReturns.lastOrNull()?.parent
        sceneHistory.parentOf(destination) != null -> sceneHistory.parentOf(destination)
        collection != null -> musicDestination(tab, secondary, null)
        secondary == "album" -> musicDestination(tab, if (albumReturnToArtist) "artist" else null, null)
        secondary != null -> musicDestination(tab, musicBackSecondary(secondary), null)
        tab != "home" -> musicDestination("home", null, null)
        else -> null
    }
    var backGestureProgress by remember { mutableFloatStateOf(0f) }
    var backGestureDirection by remember { mutableFloatStateOf(1f) }
    var playerBackGestureProgress by remember { mutableFloatStateOf(0f) }
    val canSeekPage = parentPage != null && previewTarget == null && !pageTransition.isRunning &&
        pageSeek.currentState == destination && pageSeek.targetState == destination
    NLBackHandler(
        enabled = !searchActive && !playerExpanded && !launchOverlayVisible &&
            (canPopPage || (!predictiveEnabled && activity != null)),
        ownerKey = destination.key,
        onProgress = { backGestureProgress = it },
        onEvent = { event ->
            backGestureDirection = if (event.swipeEdge == androidx.activity.BackEventCompat.EDGE_RIGHT) -1f else 1f
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                if (previewTarget == null && canSeekPage) {
                    previewGestureActive = true
                    previewTarget = parentPage
                }
                if (previewGestureActive)
                    previewTarget?.let { pageSeek.seekTo(event.progress.coerceIn(0f, 1f), it) }
            }
        },
        onGestureEnd = { previewGestureActive = false },
    ) {
        if (previewTarget != null && !previewGestureActive) return@NLBackHandler
        if (!canPopPage) activity?.finish()
        else backPage()
    }

    // Idle gating applies only to decorative work. Visible glass samples stay live during scrolling.
    val settledMotionAllowed by rememberPageMotionAllowed(activeState) {
        val search = searchProgress.value
        val compact = navScroll.compactProgress.value
        !MusicRuntime.isForeground || playerExpanded || launchOverlayVisible ||
            pageTransition.isRunning || search in .001f..0.999f || compact in .001f..0.999f ||
            (tab == "brush" && secondary == null && collection == null && !searchActive && brushPagerMoving)
    }
    // Preserve visibility and startup protection; user/theme and GPU safety gates
    // remain in the configured appearance and LocalCouiBlurEnabled.
    val motionAllowed = settledMotionAllowed && !DebugRender.pauseDecoration
    val materialAllowed = MusicRuntime.isForeground && !playerExpanded && !launchOverlayVisible
    val configuredAppearance = LocalGlassAppearance.current
    val liveGlass = !colorOsStyle && configuredAppearance.usesBackdrop
    var scrollCaptureReady by remember(activeState, liveGlass) {
        mutableStateOf(!liveGlass || !activeState.isScrollInProgress)
    }
    LaunchedEffect(activeState, liveGlass) {
        if (!liveGlass) return@LaunchedEffect
        snapshotFlow { activeState.isScrollInProgress || (tab == "brush" && !searchActive && brushPagerMoving) }.collectLatest { scrolling ->
            if (scrolling) scrollCaptureReady = false
            else { delay(160L); scrollCaptureReady = true }
        }
    }
    val glassCaptureAllowed = GlassRenderPolicy.liveCapture(materialAllowed, !DebugRender.disableMaterial) &&
        (!liveGlass || (scrollCaptureReady && !activeState.isScrollInProgress))
    val pageAppearance = remember(configuredAppearance, glassCaptureAllowed) {
        if (glassCaptureAllowed) configuredAppearance else configuredAppearance.copy(
            liquidGlassEnabled = false, reduceTransparency = true, chromaticAberration = false)
    }
    val pageCouiBlur = LocalCouiBlurEnabled.current && materialAllowed && !DebugRender.disableMaterial
    // Only the page itself is recorded. The navigation bar, mini-player and floating search
    // must be sibling overlays, NEVER descendants of their own backdrop source.
    // COUI uses its own blur capture; Glasmio layers exist only for Glasmio mode.
    val backdropLayer = if (!colorOsStyle && configuredAppearance.usesBackdrop) rememberLayerBackdrop() else null
    val searchBackdropLayer = if (!colorOsStyle && configuredAppearance.usesBackdrop) rememberLayerBackdrop() else null
    val backdrop: Backdrop = backdropLayer?.takeIf { glassCaptureAllowed && !searchActive } ?: emptyBackdrop()
    val searchBackdrop: Backdrop = searchBackdropLayer?.takeIf { glassCaptureAllowed && searchActive } ?: emptyBackdrop()
    // Glasmio's sample shares a half-resolution raster between bottom lenses.
    // Retain shared raster objects and their visible consumers across scroll and motion.
    val sharedBottom = if (backdropLayer != null) rememberSharedGlassBackdrop(backdropLayer, backdropLayer) else null
    val sharedSearchBottom = if (searchBackdropLayer != null) rememberSharedGlassBackdrop(searchBackdropLayer, searchBackdropLayer) else null
    val bottomBackdrop = if (glassCaptureAllowed && !searchActive) sharedBottom ?: backdrop else backdrop
    val searchBottomBackdrop = if (glassCaptureAllowed && searchActive) sharedSearchBottom ?: searchBackdrop else searchBackdrop
    val couiLayer = if (colorOsStyle && LocalCouiBlurEnabled.current)
        io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop() else null
    val couiSearchLayer = if (colorOsStyle && LocalCouiBlurEnabled.current)
        io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop() else null
    val couiBackdrop = couiLayer?.takeIf { pageCouiBlur && !searchActive }
    val couiSearchBackdrop = couiSearchLayer?.takeIf { pageCouiBlur && searchActive }
    var pageBounds by remember { mutableStateOf(Rect.Zero) }
    var railBounds by remember { mutableStateOf(Rect.Zero) }
    val reservePx = with(LocalDensity.current) { 86.dp.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val railBackdrop = if (landscape && glassCaptureAllowed && !searchActive && backdropLayer != null) {
        rememberSidebarBackgroundExtensionBackdrop(
            source = rememberRasterizedBackdrop(backdropLayer),
            contentBoundsInWindow = { pageBounds },
            consumerBoundsInWindow = { railBounds },
            isLeftEdge = rtl,
        )
    } else emptyBackdrop()
    val tabs = if (colorOsStyle) emptyList() else listOf(
            GlasmioTabItem("home", stringResource(R.string.nav_home), SfSymbol.House),
            GlasmioTabItem("brush", stringResource(R.string.nav_brush), SfSymbol.MusicNoteTv),
            GlasmioTabItem("mine", stringResource(R.string.nav_mine), SfSymbol.PersonFilled),
            GlasmioTabItem("settings", stringResource(R.string.nav_settings), SfSymbol.Gearshape),
        )
    val navigationFeedback = rememberTapFeedback()
    val selectTab: (String) -> Unit = { key ->
        navigationFeedback()
        if (key == "search") {
            if (!searchActive) {
                searchPlatform = Platform.entries.firstOrNull { it.key == user.settings.lastSearchPlatformKey } ?: Platform.NETEASE
                searchAllPlatforms = user.settings.lastSearchAllPlatforms ?: user.settings.defaultSearchAllPlatforms
                inPlaylistSearch = collection != null
                if (inPlaylistSearch) searchKind = SearchKind.MUSIC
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
    CompositionLocalProvider(
        LocalMiniPlayerBounds provides { bounds -> miniPlayerBounds.value = bounds },
        LocalSongActionNavigation provides SongActionNavigation(::chooseArtist, ::openBrushAlbum),
        LocalGlassAppearance provides pageAppearance,
        LocalCouiBlurEnabled provides pageCouiBlur,
        io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled provides pageCouiBlur,
    ) {
    // Keep the page composed and measured for back navigation/shared artwork. Once
    // the opaque player has completed its entrance, omit underlying display-list replay.
    FoldMainLayout(Modifier.fillMaxSize().graphicsLayer {
        // Only use a small fallback transform if the parent is a search overlay or
        // the current transition cannot safely be sought (e.g. a second rapid Back).
        val progress = 0f // No parent scene means no simulated preview.
        scaleX = 1f - .06f * progress
        scaleY = scaleX
        translationX = size.width * .04f * progress * backGestureDirection
        translationY = size.height * .012f * progress
    }.drawWithContent {
        val covered = playerExpanded && playerSheetExpansion >= .999f && playerBackGestureProgress <= 0f
        if (!covered) drawContent()
    }, secondary = {
        if (!playerExpanded) FoldCompanionPane(player,user,onExpand={playerExpanded=true})
    }, detailNavigation = if (!playerExpanded && !searchActive && (secondary != null || collection != null)) {
        {
            ParallelNavigationPane(tab, secondary, collection, selectTab, onSecondary = { target ->
                collection = null
                searchReturns.clear()
                secondary = target
                navScroll.expand()
            }, onBack = backPage)
        }
    } else null) {
    AppFloatingSearch(
        active = searchActive,
        query = searchQuery,
        onQueryChange = { searchQuery = it; submittedSearch = "" },
        onSearch = { term ->
            val clean = term.trim()
            if (clean.isNotBlank()) {
                searchQuery = TextFieldValue(clean)
                submittedSearch = clean
                searchSubmitRevision++
                user.recordSearch(clean)
            }
        },
        onDismiss = { searchActive = false },
        placeholder = if (inPlaylistSearch && collection != null) "在此歌单内搜索" else "搜索音乐、歌单",
        cancelLabel = "取消",
        transition = searchTransition,
        backdrop = backdrop,
        colorOsBackdrop = couiSearchBackdrop,
        colorOsSearchState = colorOsSearchState,
        colorOsSearchProgress = colorOsSearchProgress,
        colorOsSourceBounds = couiSearchEntryBounds,
        handleBack = !playerExpanded && !launchOverlayVisible,
        sourceBoundsInWindow = searchEntryBounds ?: searchBounds,
        extraBottomSpacing = if (showSearchNav && !landscape) 80.dp else 0.dp,
        results = { padding ->
            MusicPageRenderScope(active = MusicRuntime.isForeground && searchActive && !playerExpanded,
                motionAllowed = motionAllowed) {
            Box(Modifier.fillMaxSize()
                .nestedScroll(navScroll.nestedScrollConnection)
                .then(if (LocalGlassAppearance.current.usesBackdrop && searchActive && searchBackdropLayer != null)
                    Modifier.recordGlassBackdrop(searchBackdropLayer, reuseContent = true).trackBackdropPosition(searchBackdropLayer)
                    else Modifier)
                .padding(bottom = if (landscape && showSearchNav) 76.dp else 0.dp)) {
            PrimaryPageBackground(user.settings, Modifier.matchParentSize())
            if (!searchGate.ready || (searchQuery.text.isNotBlank() &&
                !searchRequestGate.contentReady)) {
                PageSkeleton("搜索", cards = false, columns = user.settings.columns,
                    padding = padding, collapse = { 0f })
            } else SearchOverlay(
                state = searchState,
                query = searchQuery.text,
                platform = searchPlatform,
                onPlatform = { searchPlatform = it; searchAllPlatforms = false; rememberSearchSelection() },
                playlistScope = collection?.name, inPlaylist = inPlaylistSearch,
                onPlaylistScope = { inPlaylistSearch = it; if(it) searchKind=SearchKind.MUSIC },
                allPlatforms = searchAllPlatforms,
                onAllPlatforms = { searchAllPlatforms = it; rememberSearchSelection() },
                kind = searchKind,
                onKind = { searchKind = it },
                results = searchResults,
                playlists = searchPlaylists,
                hotWords = hotWords,
                recommended = searchDaily.items,
                landingCharts = searchCharts.items,
                loading = searchBusy,
                loadingMore = loadingMore,
                user = user,
                contentPadding = padding,
                onCatalog = { hit ->
                    val previous = SearchPlaylistReturn(musicDestination(tab, secondary, collection), searchQuery,
                        searchKind, searchPlatform, searchAllPlatforms)
                    if (searchKind == SearchKind.ALBUM) {
                        hit.albumReference()?.let { openBrushAlbum(it); searchReturns.add(previous) }
                    } else if (searchKind == SearchKind.ARTIST) {
                        artistReferences(hit).firstOrNull()?.let { openArtist(hit, it); searchReturns.add(previous) }
                    }
                },
                onSong = { track ->
                        if (player.playing && player.track?.let { it.platform == track.platform && it.id == track.id } == false) {
                            player.queueSearchNext(track)
                        } else { player.setQueue(searchResults.items); onSong(track) }
                    },
                onOpenPlaylist = {
                    // Keep the underlying detail and search context; Back returns to the
                    // same result list before dismissing search to its original page.
                    searchReturns.add(SearchPlaylistReturn(
                        musicDestination(tab, secondary, collection), searchQuery, searchKind, searchPlatform, searchAllPlatforms))
                    secondary = null
                    collection = it
                    searchActive = false
                    navScroll.expand()
                },
                onSavePlaylist = saveCollection,
                onKeyword = { keyword -> searchQuery = TextFieldValue(keyword); submittedSearch = keyword.trim(); searchSubmitRevision++; user.recordSearch(keyword) },
                onLoadMore = onSearchMore,
                onOpenFeature = { entry ->
                    val destination = entry.destination
                    settingSearchFocus = SettingSearchFocus(entry)
                    searchActive = false
                    collection = null
                    when (destination) {
                        "announcement" -> { tab = "settings"; secondary = null; onAnnouncement() }
                        "myDownloads", "listenSave" -> { tab = "mine"; secondary = destination }
                        else -> { tab = "settings"; secondary = destination }
                    }
                    navScroll.expand()
                }
            )
            }
            }
        },
    ) {
        Box(Modifier.fillMaxSize().then(if (!colorOsStyle) Modifier.nestedScroll(navScroll.nestedScrollConnection) else Modifier)) {
            // The backdrop source stays fixed: only Glasmio pages move inside it.
            // The outgoing page remains composed until its push/pop has completed.
            Box(
                Modifier.matchParentSize().then(
                    if (LocalGlassAppearance.current.usesBackdrop && !searchActive && backdropLayer != null) {
                        Modifier.recordGlassBackdrop(backdropLayer, reuseContent = true).trackBackdropPosition(backdropLayer)
                    } else Modifier
                ).then(if (landscape && LocalGlassAppearance.current.usesBackdrop && !searchActive && backdropLayer != null) Modifier.onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    pageBounds = if (landscape && bounds.width > reservePx)
                        Rect(if (rtl) bounds.left + reservePx else bounds.left, bounds.top,
                            if (rtl) bounds.right else bounds.right - reservePx, bounds.bottom)
                    else bounds
                } else Modifier),
            ) {
                pageTransition.AnimatedContent(
                    modifier = Modifier.matchParentSize().appFrameRate(LocalAppFrameRate.current)
                        .then(if (!colorOsStyle && secondary == null && collection == null && !searchActive && !playerExpanded)
                            Modifier.pointerInput(tab) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = true)
                                    // Only the central content region, not system edges or controls.
                                    if (down.position.y < size.height * .22f || down.position.y > size.height * .78f ||
                                        down.position.x < size.width * .08f || down.position.x > size.width * .92f)
                                        return@awaitEachGesture
                                    var distance = 0f
                                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                                        distance = over
                                        change.consume()
                                    } ?: return@awaitEachGesture
                                    val completed = horizontalDrag(drag.id) { change ->
                                        distance += change.positionChange().x
                                        change.consume()
                                    }
                                    if (completed && kotlin.math.abs(distance) >= 64.dp.toPx()) {
                                        val tabsInOrder = listOf("home", "brush", "mine", "settings")
                                        val index = tabsInOrder.indexOf(tab)
                                        val next = index + if (distance < 0) 1 else -1
                                        tabsInOrder.getOrNull(next)?.let(selectTab)
                                    }
                                }
                            } else Modifier),
                    contentKey = { it.key },
                    transitionSpec = {
                        val forward = targetState.order >= initialState.order
                        val tabSwitch = targetState.secondary == null && initialState.secondary == null &&
                            targetState.collection == null && initialState.collection == null
                        if (previewTarget?.key == targetState.key) {
                            // Glasmio's parallax pop and COUI's directional Back transform:
                            // the parent stays behind the departing page and tracks the system clock.
                            // Keep both scenes alive; their geometry uses the same seek
                            // fraction, not a second independent enter/exit animation.
                            (fadeIn(tween(300, easing = LinearEasing), initialAlpha = 1f) togetherWith
                                fadeOut(tween(300, easing = LinearEasing), targetAlpha = 1f))
                                .apply { targetContentZIndex = -1f }
                        } else if (colorOsStyle && !tabSwitch) {
                            // COUI detail transitions remain unchanged; tab switches use Glasmio motion.
                            fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                        } else (slideInHorizontally(tween(370, easing = FastOutSlowInEasing)) {
                            if (forward) it else -it
                        } + fadeIn(tween(160))) togetherWith
                            (slideOutHorizontally(tween(370, easing = FastOutSlowInEasing)) {
                                if (tabSwitch) { if (forward) -it else it }
                                else if (forward) -it / 3 else it / 3
                            } + fadeOut(tween(210)))
                    },
                ) { screen ->
                    val active = screen.key == destination.key
                    val screenTracks = if (screen.collection != null) {
                        if (active) detailTracks else retainedDetailTracks[detailKey(screen.collection)]
                            ?: ResultPage<MusicTrack>(emptyList(), "正在加载…", false)
                    } else null
                    val screenState = when {
                        screen.collection != null -> detailListState(screen.collection)
                        screen.secondary == "backup" -> backupState
                        screen.secondary == "storage" -> storageState
                        screen.secondary == "networkUsage" -> networkUsageState
                        screen.secondary == "stats" -> statsState
                            screen.secondary == "myDownloads" -> myDownloadsState
                        screen.secondary == "listenSave" -> listenSaveState
                        screen.secondary == "settings:xiaomiIsland" -> xiaomiIslandState
                        screen.secondary == "settings:colorOsIsland" -> colorOsIslandState
                        screen.secondary?.startsWith("settings:") == true -> listStateFor(screen.secondary.orEmpty())
                            screen.secondary == "downloads" -> downloadState
                        screen.secondary == "about" -> aboutState
                        screen.secondary == "disclaimer" -> disclaimerState
                        screen.secondary == "license" -> licenseState
                        screen.secondary == "privacy" -> privacyState
                        screen.secondary == "network" -> networkState
                        screen.secondary == "accounts" -> accountState
                        screen.secondary == "neteaseTasks" -> neteaseTasksState
                        screen.secondary == "kugouCloud" -> kugouCloudState
                        screen.secondary == "neteaseCloud" -> neteaseCloudState
                        screen.secondary == "artist" -> artistState
                        screen.secondary == "album" -> albumState
                        screen.tab == "home" -> homeState
                        screen.tab == "brush" -> brushState
                        screen.tab == "mine" -> mineState
                        else -> settingsState
                    }
                    val focus = settingSearchFocus?.takeIf {
                        active && !searchActive && screen.secondary == it.entry.destination
                    }
                    LocateSetting(screenState, focus)
                    val collapseState = if (colorOsStyle) null else rememberGlasmioHeaderCollapseState(screenState)
                    val edgeState = if (colorOsStyle) null else rememberGlasmioHeaderScrollEdgeState(screenState)
                    val collapse = remember(collapseState) { { collapseState?.value ?: 0f } }
                    val edge = remember(edgeState) { { edgeState?.value ?: 0f } }
                    MusicPageRenderScope(
                        active = active && !searchActive && !playerExpanded && MusicRuntime.isForeground,
                        transitioning = pageTransition.isRunning && !searchActive && !playerExpanded && MusicRuntime.isForeground,
                        motionAllowed = motionAllowed,
                    ) {
                    AppPinnedPage(
                        title = screen.title,
                        sharedCouiBackdrop = couiBackdrop,
                        captureCouiBackdrop = screen.key == destination.key && showMainNavigation && couiBackdrop != null,
                        modifier = Modifier.then(if (colorOsStyle && active && !searchActive) Modifier.nestedScroll(navScroll.nestedScrollConnection) else Modifier).graphicsLayer {
                            val target = previewTarget
                            if (target != null) {
                                val p = pageSeek.fraction.coerceIn(0f, 1f)
                                if (screen.key == target.key) {
                                    scaleX = .94f + .06f * p
                                    scaleY = scaleX
                                    translationX = -size.width * .035f * (1f - p) * backGestureDirection
                                } else {
                                    scaleX = 1f - .12f * p
                                    scaleY = scaleX
                                    translationX = size.width * .27f * p * backGestureDirection
                                    translationY = size.height * .025f * p
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp * p)
                                    clip = p > 0f
                                    alpha = 1f - .2f * p
                                }
                            }
                        },
                        bottomPadding = if (landscape) 100.dp
                            else if (screen.tab == "brush" && screen.collection == null && screen.secondary == null) 88.dp
                            else 172.dp,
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
                                if (!chosen.isLocalPlaylist) {
                                    AppToolbarIconButton(onClick = {
                                        if (forceCollectionRefresh != chosen) refreshCollection(chosen)
                                    }) {
                                        AppIcon(SfSymbol.ArrowClockwise, "刷新歌单", size = 20.dp)
                                    }
                                }
                                AppToolbarIconButton(onClick = { saveCollection(chosen) }) {
                                    AppIcon(if (isSaved) "heart.fill" else "heart",
                                        if (isSaved) "取消收藏" else "收藏到我的歌单",
                                        tint = if (isSaved) androidx.compose.ui.graphics.Color(0xFFEA394B)
                                            else LocalGlassColors.current.content,
                                        size = 20.dp)
                                }
                            } else if (screen.key == destination.key && screen.secondary == "networkUsage") {
                                AppToolbarIconButton(onClick = { networkUsageRefresh++ }) {
                                    AppIcon(SfSymbol.ArrowClockwise, "刷新统计", size = 20.dp)
                                }
                            } else if (screen.key == destination.key && screen.secondary == "stats") {
                                AppToolbarIconButton(onClick = { statsRefresh++ }) {
                                    AppIcon(SfSymbol.ArrowClockwise, "刷新统计", size = 20.dp)
                                }
                            } else if (screen.key == destination.key && screen.collection == null &&
                                screen.secondary == null && screen.tab == "home") {
                                AppToolbarIconButton(onClick = { recognitionVisible = true }) {
                                    AppIcon("waveform.badge.magnifyingglass", androidx.compose.ui.res.stringResource(R.string.localized_5e30d1ad8dee), size = 20.dp)
                                }
                                CollectionDisplayMenu(user)
                                PlatformSelector(platform) {
                                    platform = it
                                    user.updateSettings(user.settings.copy(homePlatformKey = it.key))
                                }
                            } else if (screen.key == destination.key && screen.collection == null &&
                                screen.secondary == null && screen.tab == "mine") {
                                // GlasmioTopBar already owns the optical glass layer: an
                                // additional sampled GlassSurface here can recurse on the
                                // page backdrop and crash GPU drivers when entering 我的.
                                if (colorOsStyle) ColorOsToolbarTextButton(stringResource(R.string.listening_stats)) {
                                    secondary = "stats"; navScroll.expand()
                                } else Row(Modifier.padding(end = 4.dp)
                                    .clickable { secondary = "stats"; navScroll.expand() }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon("chart.bar.xaxis", androidx.compose.ui.res.stringResource(R.string.listening_stats), size = 16.dp)
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(R.string.listening_stats), style = AppTypography.subheadline)
                                }
                                if (colorOsStyle) ColorOsToolbarTextButton(stringResource(R.string.lan_listen)) { lanDialog = true }
                                else AppToolbarIconButton(onClick = { lanDialog = true }) {
                                    AppIcon("antenna.radiowaves.left.and.right", stringResource(R.string.lan_listen))
                                }
                                AppToolbarIconButton(onClick = {
                                    importPlatform = platform; importLink = ""; importError = ""; importDialog = true
                                }) {
                                    AppIcon("square.and.arrow.down.on.square", androidx.compose.ui.res.stringResource(R.string.localized_b0e5f80c8626))
                                }
                                AppToolbarIconButton(onClick = {
                                    if (libraryScanJob == null && duplicateReview == null && !folderScanning) confirmLibraryRefresh = true
                                }) {
                                    AppIcon(SfSymbol.ArrowClockwise, "刷新", size = 20.dp)
                                }
                            }
                        },
                    ) { padding ->
                        PrimaryPageBackground(user.settings, Modifier.matchParentSize())
                        CompositionLocalProvider(LocalSettingSearchFocus provides focus) {
                        val showSkeleton = active && when {
                            screen.collection != null || screen.secondary == null &&
                                screen.tab == "home" -> online && !pageGate.contentReady
                            else -> false
                        }
                        if (showSkeleton) {
                            PageSkeleton(if (screen.tab == "home" && screen.secondary == null) "Nailong Music" else screen.title,
                                cards = screen.collection == null && screen.secondary == null &&
                                    screen.tab == "home",
                                columns = user.settings.columns, padding = padding, collapse = collapse,
                                onHomeTitleBounds = if (screen.tab == "home" && screen.collection == null && screen.secondary == null)
                                    measureLaunchTitle else null,
                                hideTitle = screen.tab == "home" && screen.secondary == null && launchOverlayVisible,
                                homeTitleAlpha = { launchHandoff.floatValue })
                        } else when {
                            screen.collection != null -> CollectionScreen(screen.title, requireNotNull(screenTracks), screenState, padding, collapse,
                                onSong = onSong, user = user, player = player,
                                onSortedSong = { song, sorted, sort, allowMore ->
                                    player.setQueue(sorted)
                                    onSong(song)
                                    if (allowMore) MusicRuntime.completePlaylistQueue(context.applicationContext,
                                        screen.collection, requireNotNull(screenTracks), sort)
                                },
                                collection = screen.collection,
                                onLoadMore = onDetailMore,
                                loadingMore = loadingMoreTracks || forceCollectionRefresh == screen.collection,
                                pageActive = active && pageGate.ready,
                                onLocalChanged = { collectionRefreshGeneration++ },
                                onLocalSnapshot = {
                                    val selected = screen.collection
                                    val initial = detailTracks
                                    val snapshot = withContext(Dispatchers.IO) {
                                        val items = LinkedHashMap<String, MusicTrack>()
                                        var current = initial
                                        var expectedTotal = initial.total
                                        fun append(page: ResultPage<MusicTrack>) {
                                            page.items.forEach { song ->
                                                items.putIfAbsent(song.libraryKey, song)
                                                require(items.size <= 10_000) { "本地歌单最多保存 10000 首，请分批导入" }
                                            }
                                        }
                                        append(current)
                                        while (current.hasMore && current.page < 100) {
                                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                            val next = MusicApi.tracks(selected, current.page + 1)
                                            if (next.failed || (!next.isLive && next.note.isNotBlank()))
                                                error(next.note.ifBlank { "歌单读取不完整，请重试" })
                                            val before = items.size
                                            append(next)
                                            if (next.hasMore && items.size <= before)
                                                error("平台重复返回相同歌曲，未保存不完整歌单")
                                            expectedTotal = maxOf(expectedTotal, next.total)
                                            current = next
                                        }
                                        check(!current.hasMore && (expectedTotal <= 0 || items.size >= expectedTotal)) { "未取得完整歌单，请重试" }
                                        items.values.toList()
                                    }
                                    user.createLocalPlaylist(selected.name, snapshot, selected.platform)
                                })
                            screen.secondary == "backup" -> BackupScreen(user, backupState, padding, collapse)
                            screen.secondary == "storage" -> StorageManagerScreen(storageState, padding, collapse)
                            screen.secondary == "networkUsage" -> NetworkUsageScreen(networkUsageState, padding, collapse, networkUsageRefresh)
                            screen.secondary == "stats" -> ListeningStatisticsScreen(user, statsState, padding, collapse, statsRefresh, accountVault.combinedLibrary)
                            screen.secondary == "myDownloads" -> MyDownloadsScreen(user, player, myDownloadsState, padding, collapse, onSong, pageActive = active && !searchActive && !playerExpanded)
                            screen.secondary == "listenSave" -> MyDownloadsScreen(user, player, listenSaveState, padding, collapse, onSong, listenSave = true)
                            screen.secondary == "downloads" -> DownloadSettingsScreen(user, downloadState, padding, collapse)
                            screen.secondary == "about" -> AboutScreen(aboutState, padding, collapse,
                                onDisclaimer = { secondary = "disclaimer"; navScroll.expand() },
                                onLicense = { secondary = "license"; navScroll.expand() },
                                onPrivacy = { secondary = "privacy"; navScroll.expand() })
                            screen.secondary == "disclaimer" -> DisclaimerScreen(disclaimerState, padding, collapse)
                            screen.secondary == "license" -> LicenseScreen(licenseState, padding, collapse)
                            screen.secondary == "privacy" -> PrivacyScreen(user, privacyState, padding, collapse)
                            screen.secondary == "network" -> NetworkSettingsScreen(user, networkState, padding, collapse)
                            screen.secondary == "accounts" -> AccountSettingsScreen(accountVault, accountState, padding, collapse, kugouVip,
                                onNeteaseTasks = { secondary = "neteaseTasks"; navScroll.expand() })
                            screen.secondary == "neteaseTasks" -> NeteaseTasksScreen(neteaseTasks, neteaseOwnerId,
                                neteaseTasksState, padding, collapse, active && !searchActive && !playerExpanded && MusicRuntime.isForeground)
                            screen.secondary == "kugouCloud" -> KugouCloudScreen(accountVault, kugouOwnerId.takeIf { showKugouCloud },
                                kugouCloudState, padding, collapse, active && !searchActive && !playerExpanded && MusicRuntime.isForeground)
                            screen.secondary == "neteaseCloud" -> NeteaseCloudScreen(accountVault, neteaseOwnerId.takeIf { showNeteaseCloud },
                                neteaseCloudState, padding, collapse, active && !searchActive && !playerExpanded && MusicRuntime.isForeground)
                            screen.secondary == "artist" -> artistAnchor?.let { song ->
                                val ref = artistReference ?: ArtistReference(song.artist)
                                ArtistScreen(song, ref, user, artistState, padding, collapse, player, onSong, onAlbum = {
                                    albumAnchor = it
                                    albumReturnToArtist = true
                                    secondary = "album"
                                    navScroll.expand()
                                    playScope.launch { albumState.scrollToItem(0) }
                                }, pageActive = active && !searchActive && !playerExpanded)
                            } ?: AppGroupedList { AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_artist_unavailable), subtitle = "请从播放页重新打开歌手主页", showTopSeparator = false) }
                            screen.secondary == "album" -> albumAnchor?.let {
                                AlbumScreen(it, user, albumState, padding, collapse, player, onSong)
                            } ?: AppGroupedList { AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_album_unavailable), showTopSeparator = false) }
                            screen.tab == "home" && !online -> OfflineHomeScreen(user, player, padding, onSong)
                            screen.tab == "home" -> HomeScreen(charts, recentPlaylists, chartBusy, homeState,
                                padding, collapse, user.settings.columns, user.settings.homeGrid,
                                daily = daily, dailyLoading = dailyBusy, currentTrack = player.queueOriginTrack,
                                dailyPlatform = dailyPlatform,
                                qishuiModes = qishuiModes, qishuiModesNote = qishuiModesNote,
                                catalogPlatform = platform, qishuiMode = dailyQishuiMode, onQishuiMode = {
                                    dailyQishuiMode = normalizeQishuiFeedMode(it)
                                    dailyRefreshGeneration++
                                    user.saveBrushChoice("homeQishuiMode", dailyQishuiMode)
                                },
                                playing = player.playing,
                                onDailyPlay = { tracks, index ->
                                    tracks.getOrNull(index)?.let { song ->
                                        if (player.track?.sameSong(song) == true) player.toggle()
                                        else { player.setQueue(tracks); player.requestTrack(song) }
                                    }
                                },
                                onDailyRetry = { dailyRefreshGeneration++ },
                                 onBiliAccountChanged = {
                                     // Shared sessionGeneration effect refreshes both account entry points.
                                 },
                                onHomeTitleBounds = measureLaunchTitle,
                                chartPage = chartPage, onChartPage = { chartPage = it },
                                featuredPage = featuredPage,
                                onFeaturedPrev = { if (featuredPage > 1) featuredPage-- },
                                onFeaturedNext = onFeaturedNext, isSaved = user::isCollectionSaved,
                                onSave = saveCollection, onOpen = { collection = it },
                                loadingMoreFeatured = loadingMoreFeatured,
                                hideHomeTitle = launchOverlayVisible,
                                homeTitleAlpha = { launchHandoff.floatValue })
                            screen.tab == "brush" -> BrushScreen(accountVault, user, player, brushState,
                                padding, collapse, onSong, onOpenPlaylist = { collection = it },
                                onOpenAccountSettings = { secondary = "accounts"; navScroll.expand() },
                                 onOpenArtist = ::chooseArtist, onOpenAlbum = ::openBrushAlbum,
                                 pageActive = active && !searchActive && !playerExpanded,
                                 onPagerMoving = { brushPagerMoving = it }, qishuiModes = qishuiModes, qishuiModesNote = qishuiModesNote)
                            screen.tab == "mine" -> MineScreen(user, player, mineState, padding, collapse,
                                onImport = {
                                    if (libraryScanJob == null && duplicateReview == null && !folderScanning)
                                        launcher.launch(arrayOf("audio/*"))
                                },
                                onImportFolder = {
                                    if (libraryScanJob == null && duplicateReview == null && !folderScanning) folderLauncher.launch(null)
                                }, folderScanning = folderScanning,
                                onSong = onSong, onOpenPlaylist = { collection = it },
                                onOpenDownloads = { secondary = "myDownloads"; navScroll.expand() },
                                 onOpenListenSave = { secondary = "listenSave"; navScroll.expand() },
                                onRefreshPlaylist = refreshCollection,
                                libraryStatus = libraryStatus, refreshingLibrary = !mergingLibrary && libraryScanJob?.isActive == true,
                                onStopLibraryRefresh = { libraryScanJob?.cancel() },
                                remoteLibrary = accountVault.combinedLibrary,
                                neteaseCloudAvailable = neteaseOwnerId != null && showNeteaseCloud,
                                kugouCloudAvailable = kugouOwnerId != null && showKugouCloud,
                                kugouCloudCount = accountVault.kugouCloudCount,
                                onOpenKugouCloud = { secondary = "kugouCloud"; navScroll.expand() },
                                onOpenNeteaseCloud = { secondary = "neteaseCloud"; navScroll.expand() },
                                localImportBusy = libraryScanJob != null || duplicateReview != null || folderScanning)
                            else -> SettingsScreen(user, screenState, padding, collapse, accountVault = accountVault,
                                onAnnouncement = onAnnouncement,
                                onBackup = { secondary = "backup"; navScroll.expand() },
                                onStorage = { secondary = "storage"; navScroll.expand() },
                                onNetworkUsage = { secondary = "networkUsage"; navScroll.expand() },
                                onDownloads = { secondary = "downloads"; navScroll.expand() },
                                onAbout = { secondary = "about"; navScroll.expand() },
                                onNetwork = { secondary = "network"; navScroll.expand() },
                                onAccounts = { secondary = "accounts"; navScroll.expand() },
                                section = screen.secondary?.takeIf { it.startsWith("settings:") }?.substringAfter(":"),
                                onSection = { secondary = "settings:$it"; navScroll.expand() })
                        }
                        }
                    }
                    }
                }
            }

            val selected = when(tab) {
                "home" -> "home"; "brush" -> "brush"; "mine" -> "mine"; else -> "settings"
            }
            if (colorOsStyle && !landscape && !showSearchNavigation && brushFullPage) {
                ColorOsFloatingNavigationBar(selected, selectTab, { selectTab("search") }, couiBackdrop,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                    labelMode = user.settings.floatingBarLabelMode, searchState = colorOsSearchState,
                    onSearchBoundsChanged = { couiSearchBounds = it })
            } else if (colorOsStyle && !landscape && !showSearchNavigation) {
                ColorOsBottomChrome(
                    selectedKey = selected, onSelected = selectTab,
                    onSearch = { selectTab("search") }, backdrop = couiBackdrop,
                    player = player, collapseProgress = navScroll.compactProgress,
                    labelMode = user.settings.floatingBarLabelMode,
                    onExpand = openMiniByGesture, onTapExpand = openMiniByTap,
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
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                enter = fadeIn(tween(260)) + slideInVertically(tween(300)) { it / 3 },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(220)) { it / 3 },
            ) {
                CompositionLocalProvider(LocalNavigationTabDisplayMode provides when (user.settings.floatingBarLabelMode) {
                    "仅图标" -> NavigationTabDisplayMode.ICON_ONLY
                    "仅文本" -> NavigationTabDisplayMode.TEXT_ONLY
                    else -> NavigationTabDisplayMode.ICON_AND_TEXT
                }) {
                    MeloxBottomNavigation(
                        items = tabs,
                        trailingItem = GlasmioTabItem("search", stringResource(R.string.nav_search), SfSymbol.Search),
                        selectedKey = selected,
                        onSelected = selectTab,
                        onExpand = navScroll::expand,
                        compactProgress = navScroll.compactProgress,
                        detachTrailingItem = true,
                        onItemBoundsChanged = { key, bounds -> if (key == "search") searchBounds = bounds },
                        backdrop = bottomBackdrop,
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
            if (landscape && showMainNavigation && !searchActive) {
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().zIndex(1f)
                    .safeDrawingPadding().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (colorOsStyle) ColorOsFloatingNavigationBar(selected, selectTab, { selectTab("search") },
                        couiBackdrop, modifier = Modifier.weight(1.15f), labelMode = user.settings.floatingBarLabelMode,
                        searchState = colorOsSearchState, onSearchBoundsChanged = { couiSearchBounds = it })
                    else CompositionLocalProvider(LocalNavigationTabDisplayMode provides NavigationTabDisplayMode.ICON_ONLY) {
                        MeloxBottomNavigation(items = tabs,
                            trailingItem = GlasmioTabItem("search", stringResource(R.string.nav_search), SfSymbol.Search),
                            selectedKey = selected, onSelected = selectTab, onExpand = navScroll::expand,
                            compactProgress = remember { mutableFloatStateOf(0f) }, detachTrailingItem = true,
                            onItemBoundsChanged = { key, bounds -> if (key == "search") searchBounds = bounds },
                            backdrop = bottomBackdrop, modifier = Modifier.weight(1.15f))
                    }
                    MiniPlayer(player, compact = false, onExpand = openMiniByGesture, onTapExpand = openMiniByTap,
                        onPrevious = { player.skip(-1) }, onNext = { player.skip(1) },
                        onArtworkBoundsChanged = { miniArtworkBounds.value = it }, hideArtwork = sharedArtworkFlightActive,
                        modifier = Modifier.weight(1f).then(if (colorOsStyle) Modifier.height(64.dp) else Modifier),
                        backdrop = bottomBackdrop, colorOsBackdrop = couiBackdrop)
                }
            }
            if (!searchActive && !colorOsStyle && !landscape && !brushFullPage) {
                val compactProgress = navScroll.compactProgress
                val compact by remember(landscape, compactProgress) {
                    derivedStateOf(structuralEqualityPolicy()) {
                        !landscape && compactProgress.value >= .55f
                    }
                }
                val navigationInsets = WindowInsets.navigationBars
                MiniPlayer(player, compact, onExpand = openMiniByGesture, onTapExpand = openMiniByTap,
                    onNext = { player.skip(1) }, onPrevious = { player.skip(-1) },
                    onArtworkBoundsChanged = { bounds -> miniArtworkBounds.value = bounds },
                    hideArtwork = sharedArtworkFlightActive,
                    backdrop = bottomBackdrop,
                    colorOsBackdrop = couiBackdrop,
                    collapseProgress = if (compact) 1f else 0f,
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
    LaunchedEffect(searchActive) {
        if (!searchActive) player.finishSearchPromotion()
    }
    if (searchActive && showSearchNavigation) {
        Box(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val keyboardBottom = WindowInsets.ime.getBottom(density)
            val navBottom = WindowInsets.navigationBars.getBottom(density)
            val inset = with(density) { maxOf(keyboardBottom, navBottom).toDp() }
            val compactProgress = navScroll.compactProgress
            val compact by remember(showSearchNav, landscape, compactProgress) {
                derivedStateOf { showSearchNav && !landscape && compactProgress.value >= .55f }
            }
            if (player.pendingSearchTrack != null || player.searchPromotionTrack != null) {
                SearchQueuedMiniPlayer(player, onExpand = openMiniByGesture, onTapExpand = openMiniByTap,
                    onArtworkBoundsChanged = { miniArtworkBounds.value = it },
                    hideArtwork = sharedArtworkFlightActive,
                    modifier = Modifier.align(Alignment.BottomCenter).offset(y = -(inset + if (showSearchNav) 88.dp else 8.dp))
                        .widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp).height(72.dp),
                    backdrop = if (imeVisible) emptyBackdrop() else searchBottomBackdrop,
                    safeImeMaterial = imeVisible)
            } else if (landscape && showSearchNav) {
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .offset(y = -inset).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (colorOsStyle) ColorOsFloatingNavigationBar("search", selectTab, { selectTab("search") },
                        couiSearchBackdrop, modifier = Modifier.weight(1.15f), labelMode = user.settings.floatingBarLabelMode)
                    else CompositionLocalProvider(LocalNavigationTabDisplayMode provides NavigationTabDisplayMode.ICON_ONLY) {
                        MeloxBottomNavigation(items = tabs,
                            trailingItem = GlasmioTabItem("search", stringResource(R.string.nav_search), SfSymbol.Search),
                            selectedKey = "search", onSelected = selectTab, onExpand = navScroll::expand,
                            compactProgress = remember { mutableFloatStateOf(0f) }, detachTrailingItem = true,
                            backdrop = searchBottomBackdrop, modifier = Modifier.weight(1.15f))
                    }
                    MiniPlayer(player, compact = false, onExpand = openMiniByGesture, onTapExpand = openMiniByTap,
                        onPrevious = { player.skip(-1) }, onNext = { player.skip(1) },
                        onArtworkBoundsChanged = { miniArtworkBounds.value = it }, hideArtwork = sharedArtworkFlightActive,
                        modifier = Modifier.weight(1f).then(if (colorOsStyle) Modifier.height(64.dp) else Modifier),
                        backdrop = searchBottomBackdrop, colorOsBackdrop = couiSearchBackdrop)
                }
            } else if (colorOsStyle && showSearchNav && !landscape) {
                ColorOsBottomChrome(
                    selectedKey = "search", onSelected = selectTab,
                    onSearch = { selectTab("search") }, backdrop = couiSearchBackdrop,
                    player = player, collapseProgress = compactProgress,
                    labelMode = user.settings.floatingBarLabelMode,
                    onExpand = openMiniByGesture, onTapExpand = openMiniByTap, onNext = { player.skip(1) },
                    onPrevious = { player.skip(-1) },
                    onArtworkBoundsChanged = { miniArtworkBounds.value = it },
                    hideArtwork = sharedArtworkFlightActive,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .navigationBarsPadding().padding(horizontal = 16.dp),
                )
            } else {
                val controls = 8.dp
                CompositionLocalProvider(LocalGlassAppearance provides if (imeVisible)
                    LocalGlassAppearance.current.copy(liquidGlassEnabled = false, reduceTransparency = true)
                    else LocalGlassAppearance.current) {
                MiniPlayer(
                    player = player, compact = compact,
                    onExpand = openMiniByGesture, onTapExpand = openMiniByTap, onNext = { player.skip(1) },
                    onPrevious = { player.skip(-1) },
                    onArtworkBoundsChanged = { miniArtworkBounds.value = it },
                    hideArtwork = sharedArtworkFlightActive,
                    backdrop = if (imeVisible) emptyBackdrop() else searchBottomBackdrop, colorOsBackdrop = if (imeVisible) null else couiSearchBackdrop,
                    collapseProgress = if (compact) 1f else 0f,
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
            }
            if (showSearchNav && colorOsStyle && (player.pendingSearchTrack != null || player.searchPromotionTrack != null)) {
                ColorOsFloatingNavigationBar("search", selectTab, { selectTab("search") },
                    couiSearchBackdrop, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = 16.dp).navigationBarsPadding(), labelMode = user.settings.floatingBarLabelMode)
            }
            if (showSearchNav && !colorOsStyle && (!landscape || player.pendingSearchTrack != null || player.searchPromotionTrack != null)) {
                CompositionLocalProvider(LocalNavigationTabDisplayMode provides when (user.settings.floatingBarLabelMode) {
                    "仅图标" -> NavigationTabDisplayMode.ICON_ONLY
                    "仅文本" -> NavigationTabDisplayMode.TEXT_ONLY
                    else -> NavigationTabDisplayMode.ICON_AND_TEXT
                }) {
                    MeloxBottomNavigation(
                        items = tabs,
                        trailingItem = GlasmioTabItem("search", stringResource(R.string.nav_search), SfSymbol.Search),
                        selectedKey = "search", onSelected = selectTab,
                        onExpand = navScroll::expand, compactProgress = navScroll.compactProgress,
                        detachTrailingItem = true, backdrop = searchBottomBackdrop,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .glasmioNavigationScrollHint(navScroll.scrollHintProgress).navigationBarsPadding(),
                    )
                }
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // Keep parsing status until successful resolution or replacement by a newer notice.
        val notices = remember { mutableStateListOf<Triple<Long, String, Boolean>>() }
        var noticeSerial by remember { mutableStateOf(0L) }
        fun enqueueNotice(text: String, resolving: Boolean = false) {
            if (text.isBlank()) return
            val persistent = resolving || text == "正在解析音乐音源…" ||
                text.startsWith("音源解析") || text.startsWith("汽水音乐未提供") ||
                text.startsWith("原平台音源暂不可用") ||
                text.startsWith("原平台解析未成功") ||
                text.startsWith("播放初始化失败") || text.startsWith("在线音源：") ||
                text.startsWith("播放地址无效") || text.startsWith("本地文件：")
            // A new event supersedes the current persistent notice instead of queuing behind it.
            if (persistent && notices.lastOrNull()?.second == text) return
            if (persistent || notices.any { it.third }) notices.clear()
            notices.add(Triple(++noticeSerial, text, persistent))
            while (notices.size > 8) notices.removeAt(0)
        }
        LaunchedEffect(MusicRuntime.resolving) {
            if (MusicRuntime.resolving) enqueueNotice("正在解析音乐音源…", true)
        }
        LaunchedEffect(player) { player.statusMessages.collect { text ->
            if (text.isEmpty()) notices.removeAll { it.third }
            else enqueueNotice(text)
        } }
        LaunchedEffect(MusicRuntime.startupCompatibilityFallback) {
            if (MusicRuntime.startupCompatibilityFallback)
                enqueueNotice("检测到上次启动未完成，已关闭开屏特效和液态玻璃；可在设置中手动解除安全保护")
        }
        val glassFallback = !colorOsStyle && MusicRuntime.glassCompatibilityFallback && user.settings.liquidGlassEnabled
        LaunchedEffect(glassFallback) {
            if (glassFallback) enqueueNotice("检测到液态玻璃可能导致异常退出，已自动切换兼容材质；可在设置中重新尝试")
        }
        val currentNotice = notices.firstOrNull()
        val statusMessage = if (MusicRuntime.resolving && currentNotice?.second?.startsWith("正在解析音乐音源") == true) MusicRuntime.resolutionPhase else currentNotice?.second.orEmpty()
        val resolvingNotice = currentNotice?.third == true
        val dismissNotice: () -> Unit = {
            if (notices.firstOrNull()?.first == currentNotice?.first && notices.isNotEmpty()) notices.removeAt(0)
        }
        LaunchedEffect(currentNotice?.first, playerExpanded) {
            if (currentNotice != null && !currentNotice.third && !playerExpanded) {
                delay(if (currentNotice.second.length > 70) 10_000L else 5_000L)
                dismissNotice()
            }
        }
        AnimatedVisibility(
            visible = currentNotice != null && !playerExpanded,
            modifier = Modifier.statusBarsPadding()
                .padding(top = 10.dp, start = 12.dp, end = 12.dp),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it / 3 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { -it / 3 },
        ) {
            if (colorOsStyle) {
                ColorOsStatusBanner(statusMessage, resolvingNotice && MusicRuntime.resolving,
                    backdrop = if (searchActive) couiSearchBackdrop else couiBackdrop,
                    onDismiss = dismissNotice,
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth())
            } else {
                GlassSurface(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                    shape = ContinuousRoundedRectangle(24.dp), style = GlassSurfaceStyle.Navigation,
                    backdrop = if (searchActive) searchBackdrop else backdrop, onClick = { }) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.Top) {
                        AppIcon(if (resolvingNotice) "waveform" else "info.circle", null,
                            tint = LocalGlassColors.current.accent, size = 22.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(statusMessage, modifier = Modifier.weight(1f).heightIn(max = 180.dp)
                            .verticalScroll(key(statusMessage) { rememberScrollState() }, flingBehavior = appScrollFlingBehavior()), style = AppTypography.subheadline,
                            color = LocalGlassColors.current.content)
                        Box(Modifier.size(48.dp).clickable(onClick = dismissNotice),
                            contentAlignment = Alignment.Center) {
                            AppIcon(SfSymbol.Close, "关闭提示", size = 15.dp,
                                tint = LocalGlassColors.current.secondaryContent)
                        }
                    }
                }
            }
        }
    }
    } // Retained page draw boundary
    } // Page material policy must not leak into the independent full player or dialogs.
    FullPlayerSheet(player, user, playerExpanded, onDismiss = { playerExpanded = false },
        onArtistClick = ::chooseArtist,
        dockBounds = miniPlayerBounds,
        tapWave = playerTapWave,
        onReopen = { playerExpanded = true },
        onExpansionChanged = { playerSheetExpansion = it },
        onBackProgress = { playerBackGestureProgress = it },
        artworkTransitionActive = false,
        onArtworkBoundsChanged = { bounds -> playerArtworkBounds.value = bounds })
    if (lanDialog) LanListenDialog(lanSession) { lanDialog = false }
    DownloadConfirmations.Host(user)
    if (user.globalBackup.restoring) {
        AppAlertDialog(onDismissRequest = {}, title = "正在恢复音乐库",
            message = "正在保存数据，请勿强制结束应用。",
            properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false,
                dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
            LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_74a56ecf95ea))
        }
    }
    artistSelection?.let { song ->
        AppAlertDialog(onDismissRequest = { artistSelection = null }, title = "选择歌手") {
            AppGroupedList {
                artistReferences(song).forEachIndexed { index, ref ->
                    AppListRow(ref.name, showTopSeparator = index > 0, onClick = { openArtist(song, ref) })
                }
            }
        }
    }
    // The dock sheet has one expansion clock; do not launch a second artwork animation.
    SideEffect { sharedArtworkFlightActive = false }
    if (tab == "mine" && collection == null && secondary == null && !searchActive && !playerExpanded && !importDialog) {
        duplicateReview?.let { scan ->
            LibraryDuplicateDialog(scan.duplicates, onDismiss = { duplicateReview = null }, onConfirm = {
                duplicateReview = null
                mergingLibrary = true
                libraryScanJob = playScope.launch {
                    try {
                        val skipped = user.mergeLibraryDuplicates(scan)
                        libraryStatus.value = if (skipped == 0) "已合并 ${scan.duplicates.size} 组重复来源"
                            else "已处理重复来源 · $skipped 个列表已变化，保留当前内容"
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { libraryStatus.value = "合并未完成，请重新刷新后重试" }
                    finally { mergingLibrary = false; libraryScanJob = null }
                }
            })
        }
    }
    if (confirmLibraryRefresh) {
        AppAlertDialog(onDismissRequest = { confirmLibraryRefresh = false }, title = "检查并补齐音乐库",
            message = "此功能检测收藏、试听以及本地和在线歌单中的歌曲音源是否有效。失效音源将寻找其他平台的同一录音；缺少封面或歌词时保留有效原音源并补齐资料。发现跨平台重复歌曲时会先询问是否合并。检查可能需要较长时间及网络流量，可随时停止。") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                confirmLibraryRefresh = false
                refreshLibrary()
            }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_3c852b2cfc18)) }
        }
    }
    if (importDialog) {
        AppAlertDialog(onDismissRequest = { if (!importBusy) importDialog = false },
            title = "导入在线歌单",
            message = "支持各平台公开歌单链接、歌单 ID，以及洛雪音乐（LX）的 lxmusic://songlist/play 链接或 wy__123 等在线歌单标识。LX 链接自动识别原平台；纯数字 ID 请手动选择平台。私密或需要额外权限的歌单可能无法导入。") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PlatformSelector(importPlatform) { importPlatform = it }
                AppTextField(value = importLink, onValueChange = { importLink = it },
                    placeholder = "公开歌单链接 / lxmusic://songlist/play/wy/123456")
                if (importError.isNotBlank()) Text(importError, style = AppTypography.subheadline)
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !importBusy, onClick = {
                    val link = importLink
                    val source = importPlatform
                    importBusy = true
                    importError = ""
                    playScope.launch {
                        try {
                            CrashReportStore.phase("playlist.import.resolve")
                            val imported = withContext(Dispatchers.IO) { PlaylistLinks.resolve(link, source) }
                            if (imported == null) {
                                importError = "链接格式不支持或分享链接无法解析，请使用公开歌单直链。"
                            } else {
                                CrashReportStore.phase("playlist.import.preview")
                                val (verified, result) = withContext(Dispatchers.IO) { MusicCatalogAdapters.previewPlaylist(imported) }
                                if (result.items.isEmpty()) {
                                    val reason = result.note.ifBlank { "平台未返回歌曲，未保存歌单。" }
                                    importError = if (imported.platform == Platform.QQ)
                                        "已识别 QQ 音乐歌单 ID：${imported.id}。$reason"
                                    else reason
                                } else {
                                    MusicApi.cacheImportedTracks(verified, result)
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

/** Request readiness is independent of destination animation; content readiness is separate. */
private class PageLoadGate(ready: Boolean = false, contentReady: Boolean = false) {
    var ready by mutableStateOf(ready)
    var contentReady by mutableStateOf(contentReady)
}


/** Center the compact player between the two separated Glasmio controls. */
private fun Modifier.miniPlayerMorph(progress: State<Float>, landscape: Boolean): Modifier = layout { measurable, constraints ->
    val fraction = if (landscape) 0f else progress.value.coerceIn(0f, 1f)
    val total = constraints.maxWidth
    val maxWidth = total.toDp()
    val expanded = (maxWidth - 32.dp).coerceAtLeast(1.dp)
    val compact = (maxWidth - 166.dp).coerceIn(1.dp, 260.dp)
    val width = if (landscape) 330.dp.coerceAtMost((maxWidth - 116.dp).coerceAtLeast(1.dp))
        else expanded + (compact - expanded) * fraction
    val height = 52.dp - 10.dp * fraction
    val child = measurable.measure(Constraints.fixed(
        constraints.constrainWidth(width.roundToPx().coerceAtLeast(1)),
        constraints.constrainHeight(height.roundToPx())))
    val x = (total - child.width) / 2
    layout(total, child.height) { child.placeRelative(x, 0) }
}
