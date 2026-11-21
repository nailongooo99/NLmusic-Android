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
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.isSystemInDarkTheme
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberSidebarBackgroundExtensionBackdrop
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        MusicRuntime.onForegroundChanged(applicationContext, true)
    }

    override fun onStop() {
        MusicRuntime.player(applicationContext).persistExitProgress()
        MusicRuntime.onForegroundChanged(applicationContext, false)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A renderer/driver failure cannot reliably be caught by a Kotlin try/catch.
        // If enabling experimental glass interrupted the previous launch, recover to the
        // opaque Glasmio material *before* Compose creates any hardware render layers.
        runCatching {
            getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE).let { prefs ->
                if (prefs.getBoolean("liquidGlassEnabled", true)) {
                    val now = System.currentTimeMillis()
                    val interrupted = prefs.getBoolean("glass_trial_incomplete", false)
                    val firstAttempt = prefs.getLong("glass_retry_started_at", 0L)
                        .takeIf { it > 0L } ?: now
                    if (interrupted && now - firstAttempt >= GLASS_RETRY_TIMEOUT_MS) {
                        MusicRuntime.glassCompatibilityFallback = true
                        MusicRuntime.glassRetryTimedOut = true
                        prefs.edit().remove("glass_trial_incomplete").remove("glass_retry_started_at").commit()
                        android.util.Log.w("NailongMusic", "Liquid Glass retry timed out")
                    } else if (interrupted) {
                        // First come up on Glasmio's compatibility material, then retry
                        // within the same 15-second window that survives process restarts.
                        MusicRuntime.glassCompatibilityFallback = true
                        prefs.edit().remove("glass_trial_incomplete")
                            .putLong("glass_retry_started_at", firstAttempt).commit()
                        android.util.Log.w("NailongMusic", "Retrying Liquid Glass after compatibility startup")
                    } else {
                        // Protect every glass-enabled cold start, not just first opt-in.
                        prefs.edit().putBoolean("glass_trial_incomplete", true)
                            .putLong("glass_retry_started_at", firstAttempt).commit()
                    }
                }
            }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        setContent { NailongApplication() }
    }
}

@Composable
private fun NailongApplication() {
    val context = LocalContext.current
    val user = remember(context.applicationContext) { MusicRuntime.user(context.applicationContext) }
    val player = remember(context.applicationContext) { MusicRuntime.player(context.applicationContext) }
    val remote = remember(context.applicationContext) { MusicRuntime.remote(context.applicationContext) }
    val updater = remember(context.applicationContext) { UpdateManager(context.applicationContext) }
    val announcement = remember(context.applicationContext) { AnnouncementRepository(context.applicationContext) }
    val announcementScope = rememberCoroutineScope()
    LaunchedEffect(announcement) { announcement.check() }
    LaunchedEffect(updater) { updater.check() }

    // Playback lives in the application-scoped runtime; activity recreation must not stop music.
    LaunchedEffect(player) {
        while (true) { player.refreshProgress(); delay(950) }
    }
    LaunchedEffect(player, user) { player.restoreLastTrack(user.recent.firstOrNull()) }
    LaunchedEffect(user) { MusicRuntime.desktopLyrics(context.applicationContext).applySettings(user.settings.desktop) }

    val liquidGlassEnabled = user.settings.liquidGlassEnabled &&
        !MusicRuntime.glassCompatibilityFallback
    LaunchedEffect(user, user.settings.liquidGlassEnabled,
        MusicRuntime.glassCompatibilityFallback, MusicRuntime.glassRetryTimedOut) {
        if (user.settings.liquidGlassEnabled && !MusicRuntime.glassRetryTimedOut) {
            if (MusicRuntime.glassCompatibilityFallback) {
                delay(900)
                val prefs = context.getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
                val started = prefs.getLong("glass_retry_started_at", System.currentTimeMillis())
                if (System.currentTimeMillis() - started < GLASS_RETRY_TIMEOUT_MS) {
                    // Persist before enabling the GPU path, so another interrupted attempt
                    // resumes on compatibility material and keeps the original deadline.
                    prefs.edit().putBoolean("glass_trial_incomplete", true).commit()
                    MusicRuntime.glassCompatibilityFallback = false
                } else {
                    MusicRuntime.glassCompatibilityFallback = true
                    MusicRuntime.glassRetryTimedOut = true
                    prefs.edit().remove("glass_trial_incomplete").remove("glass_retry_started_at").commit()
                }
            } else {
                // A rendered stable frame is our best platform-neutral signal of success.
                withFrameNanos { }
                delay(1800)
                if (!MusicRuntime.glassCompatibilityFallback) user.acknowledgeGlassTrial()
            }
        }
    }

    val systemDark = isSystemInDarkTheme()
    val isDark = when (user.settings.theme) {
        "亮色" -> false
        "暗色" -> true
        else -> systemDark
    }
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, user.settings.uiScalePercent) {
        Density(baseDensity.density * (user.settings.uiScalePercent / 100f), baseDensity.fontScale)
    }
    CompositionLocalProvider(LocalDensity provides scaledDensity) {
    GlasmioTheme(
        isDark = isDark,
        appearance = GlassAppearance(
            liquidGlassEnabled = liquidGlassEnabled,
            reduceTransparency = !liquidGlassEnabled,
        ),
    ) {
        val canvasColor = LocalGlassColors.current.groupedBackground
        GlasmioBackdropHost(
            // Glasmio can avoid repeated sampling when the source is a uniform fill.
            sampledColor = canvasColor,
            modifier = Modifier.fillMaxSize(),
            overlayContent = {
                when (val gate = updater.gate) {
                    is VersionGate.Checking -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("正在检测奶龙音乐版本…", style = IosTypography.subheadline)
                    }
                    is VersionGate.Required -> UpdateRequiredScreen(updater, gate.version)
                    VersionGate.Ready -> MusicRoot(user, player, onAnnouncement = {
                        announcement.openManual()
                        announcementScope.launch { announcement.check(force = true) }
                    })
                }
                if (updater.gate == VersionGate.Ready) AnnouncementDialog(announcement)
            },
        )
    }
    }
}

/** Keep Glasmio's original navigation/search motion while isolating every glass sample layer. */
@Composable
private fun MusicRoot(user: UserData, player: AudioPlayer,
                      onAnnouncement: () -> Unit) {
    val context = LocalContext.current
    // Retained Activity handles orientation updates, so portrait/landscape navigation
    // can animate instead of jumping between two newly-created Compose trees.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var tab by rememberSaveable { mutableStateOf("home") }
    var platform by remember { mutableStateOf(Platform.NETEASE) }
    var collection by remember { mutableStateOf<MusicCollection?>(null) }
    var collectionRefreshGeneration by remember { mutableIntStateOf(0) }
    // Each platform starts on its first REAL LX category, not an unsupported 推荐.
    var sort by remember(platform) { mutableStateOf(platform.availableSorts().first()) }
    var chartPage by remember(platform) { mutableIntStateOf(1) }
    var featuredPage by remember(platform) { mutableIntStateOf(1) }
    var importDialog by remember { mutableStateOf(false) }
    var importLink by remember { mutableStateOf("") }
    var importPlatform by remember { mutableStateOf(Platform.NETEASE) }
    var importError by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    var playerExpanded by rememberSaveable { mutableStateOf(false) }
    var secondary by rememberSaveable { mutableStateOf<String?>(null) }
    val playScope = rememberCoroutineScope()
    val onSong: (MusicTrack) -> Unit = { song ->
        MusicRuntime.playOrResolve(context.applicationContext, song)
    }
    var searchQuery by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var searchKind by remember { mutableStateOf(SearchKind.MUSIC) }
    var searchBounds by remember { mutableStateOf<Rect?>(null) }

    val homeState = rememberLazyListState()
    val playlistState = rememberLazyListState()
    val mineState = rememberLazyListState()
    val settingsState = rememberLazyListState()
    val detailState = rememberLazyListState()
    val backupState = rememberLazyListState()
    val storageState = rememberLazyListState()
    val statsState = rememberLazyListState()
    val aboutState = rememberLazyListState()
    val disclaimerState = rememberLazyListState()
    val licenseState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val showSearchNav = searchActive && !imeVisible
    val activeState = when {
        searchActive -> searchState
        collection != null -> detailState
        secondary == "backup" -> backupState
        secondary == "storage" -> storageState
        secondary == "stats" -> statsState
        secondary == "about" -> aboutState
        secondary == "disclaimer" -> disclaimerState
        secondary == "license" -> licenseState
        tab == "home" -> homeState
        tab == "playlists" -> playlistState
        tab == "mine" -> mineState
        else -> settingsState
    }
    val navScroll = rememberGlasmioNavigationScrollState(activeState,
        enabled = !imeVisible)
    val searchTransition = rememberGlasmioSearchTransition(searchActive)
    val searchMorph = searchTransition.progressState.value.coerceIn(0f, 1f)
    val searchGate = remember(searchActive) { PageLoadGate() }
    LaunchedEffect(searchGate, searchActive) {
        if (!searchActive) return@LaunchedEffect
        // Respect Glasmio's search morph before exposing expensive search results.
        snapshotFlow { searchTransition.progressState.value }.first { it >= .999f }
        withFrameNanos { }
        withFrameNanos { }
        searchGate.ready = true
    }

    var charts by remember { mutableStateOf(ResultPage(MusicApi.baselineCharts(Platform.NETEASE), "正在更新封面…", false)) }
    var playlists by remember { mutableStateOf(ResultPage<MusicCollection>(emptyList(), "正在加载…", false)) }
    var recentPlaylists by remember { mutableStateOf(ResultPage<MusicCollection>(emptyList(), "正在加载…", false)) }
    var detailTracks by remember { mutableStateOf(ResultPage<MusicTrack>(emptyList(), "正在加载…", false)) }
    var searchResults by remember { mutableStateOf(ResultPage<MusicTrack>(emptyList())) }
    var searchPlaylists by remember { mutableStateOf(ResultPage<MusicCollection>(emptyList())) }
    var hotWords by remember { mutableStateOf(ResultPage<String>(emptyList())) }
    var loadingMore by remember { mutableStateOf(false) }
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
    val searchRequestGate = remember(searchActive, searchQuery.text, searchKind, platform) {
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
            detailTracks = MusicApi.tracks(selected)
            pageGate.contentReady = true
        } finally { detailBusy = false }
    }
    LaunchedEffect(searchActive, searchQuery.text, searchKind, platform,
        MusicRuntime.isForeground, searchGate.ready) {
        searchResults = ResultPage(emptyList())
        searchPlaylists = ResultPage(emptyList())
        loadingMore = false
        val term = searchQuery.text.trim()
        searchBusy = searchActive && searchGate.ready && MusicRuntime.isForeground && term.isNotBlank()
        if (!searchBusy) return@LaunchedEffect
        try {
            delay(480)
            if (searchKind == SearchKind.MUSIC) searchResults = MusicApi.search(platform, term)
            else searchPlaylists = MusicApi.searchPlaylists(platform, term)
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
            loadingMore = true
            playScope.launch {
                try {
                    if (expectedKind == SearchKind.MUSIC) {
                        val original = searchResults
                        val next = MusicApi.search(expectedPlatform, expectedTerm, original.page + 1)
                        if (platform == expectedPlatform && searchKind == expectedKind &&
                            searchQuery.text.trim() == expectedTerm) {
                            searchResults = next.copy(items = (original.items + next.items)
                                .distinctBy { "${it.platform.key}:${it.id}" },
                                note = next.note, isLive = next.isLive)
                        }
                    } else {
                        val original = searchPlaylists
                        val next = MusicApi.searchPlaylists(expectedPlatform, expectedTerm, original.page + 1)
                        if (platform == expectedPlatform && searchKind == expectedKind &&
                            searchQuery.text.trim() == expectedTerm) {
                            searchPlaylists = next.copy(items = (original.items + next.items)
                                .distinctBy { "${it.platform.key}:${it.id}" }, note = next.note)
                        }
                    }
                } finally { loadingMore = false }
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
                    if (platform == expectedPlatform && sort == expectedSort) {
                        playlists = next.copy(items = (previous.items + next.items)
                            .distinctBy { "${it.platform.key}:${it.id}:${it.kind}" })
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
                        if (platform == expectedPlatform && featuredPage == requested - 1) {
                            val combined = (previous.items + next.items).distinctBy {
                                "${it.platform.key}:${it.id}:${it.kind}"
                            }
                            // A changed upstream page that repeats all its cards must not
                            // leave the next button requesting the same content forever.
                            recentPlaylists = next.copy(items = combined,
                                hasMore = next.hasMore && combined.size > previous.items.size)
                            if (combined.size > (requested - 1) * 9) featuredPage = requested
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
                    if (collection == selected) {
                        detailTracks = next.copy(items = (previous.items + next.items)
                            .distinctBy { "${it.platform.key}:${it.id}" },
                            note = next.note.ifBlank { previous.note },
                            isLive = previous.isLive || next.isLive)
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
        }
    }
    val backPage: () -> Unit = {
        if (collection != null) collection = null
        else secondary = if (secondary == "disclaimer" || secondary == "license") "about" else null
        navScroll.expand()
    }
    BackHandler(enabled = (collection != null || secondary != null) && !searchActive && !playerExpanded,
        onBack = backPage)

    // Only the page itself is recorded. The navigation bar, mini-player and floating search
    // must be sibling overlays, NEVER descendants of their own backdrop source.
    val backdrop = rememberLayerBackdrop()
    val searchBackdrop = rememberLayerBackdrop()
    var pageBounds by remember { mutableStateOf(Rect.Zero) }
    var railBounds by remember { mutableStateOf(Rect.Zero) }
    val reservePx = with(LocalDensity.current) { 86.dp.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val railBackdrop = rememberSidebarBackgroundExtensionBackdrop(
        source = rememberRasterizedBackdrop(backdrop),
        contentBoundsInWindow = { pageBounds },
        consumerBoundsInWindow = { railBounds },
        isLeftEdge = rtl,
    )
    val tabs = listOf(
        GlasmioTabItem("home", "首页", SfSymbol.House),
        GlasmioTabItem("playlists", "歌单", SfSymbol.MusicNoteList),
        GlasmioTabItem("mine", "我的", SfSymbol.Heart),
        GlasmioTabItem("settings", "设置", SfSymbol.Gearshape),
    )
    val selectTab: (String) -> Unit = { key ->
        if (key == "search") searchActive = true
        else {
            collection = null
            secondary = null
            searchActive = false
            tab = key
            navScroll.expand()
        }
    }
    GlasmioFloatingSearch(
        active = searchActive,
        query = searchQuery,
        onQueryChange = { searchQuery = it },
        onSearch = { user.recordSearch(it) },
        onDismiss = { searchActive = false },
        placeholder = "搜索音乐、歌单",
        cancelLabel = "取消",
        transition = searchTransition,
        backdrop = backdrop,
        handleBack = true,
        sourceBoundsInWindow = searchBounds,
        extraBottomSpacing = if (showSearchNav && !landscape) 80.dp else 0.dp,
        results = { padding ->
            Box(Modifier.fillMaxSize()
                .nestedScroll(navScroll.nestedScrollConnection)
                .then(if (LocalGlassAppearance.current.usesBackdrop)
                    Modifier.glassBackdropSource(searchBackdrop).trackBackdropPosition(searchBackdrop)
                    else Modifier)
                .padding(end = if (landscape && showSearchNav) 86.dp else 0.dp)) {
            if (!searchGate.ready || (searchQuery.text.isNotBlank() &&
                !searchRequestGate.contentReady)) {
                PageSkeleton("搜索", cards = false, columns = user.settings.columns,
                    padding = padding, collapse = 0f)
            } else SearchOverlay(
                state = searchState,
                query = searchQuery.text,
                platform = platform,
                onPlatform = { platform = it },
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
                onOpenPlaylist = { secondary = null; collection = it; searchActive = false; navScroll.expand() },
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
                    if (LocalGlassAppearance.current.usesBackdrop) {
                        Modifier.glassBackdropSource(backdrop).trackBackdropPosition(backdrop)
                    } else Modifier
                ).onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    pageBounds = if (landscape && bounds.width > reservePx)
                        Rect(if (rtl) bounds.left + reservePx else bounds.left, bounds.top,
                            if (rtl) bounds.right else bounds.right - reservePx, bounds.bottom)
                    else bounds
                },
            ) {
                pageTransition.AnimatedContent(
                    modifier = Modifier.matchParentSize(),
                    contentKey = { it.key },
                    transitionSpec = {
                        val forward = targetState.order >= initialState.order
                        (slideInHorizontally(tween(370, easing = FastOutSlowInEasing)) {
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
                        screen.secondary == "about" -> aboutState
                        screen.secondary == "disclaimer" -> disclaimerState
                        screen.secondary == "license" -> licenseState
                        screen.tab == "home" -> homeState
                        screen.tab == "playlists" -> playlistState
                        screen.tab == "mine" -> mineState
                        else -> settingsState
                    }
                    val collapse = rememberGlasmioHeaderCollapse(screenState)
                    val edge = rememberGlasmioHeaderScrollEdge(screenState)
                    GlasmioPinnedPage(
                        title = screen.title,
                        modifier = Modifier.padding(end = if (landscape) 86.dp else 0.dp),
                        bottomPadding = if (landscape) {
                            100.dp
                        } else 172.dp,
                        topBarBlurProgress = edge,
                        collapseProgress = collapse,
                        onNavigateBack = if (screen.key == destination.key &&
                            (screen.collection != null || screen.secondary != null)) backPage else null,
                        actions = {
                            if (screen.key == destination.key && screen.collection == null &&
                                screen.secondary == null && screen.tab in setOf("home", "playlists")) {
                                PlatformSelector(platform) {
                                    platform = it
                                }
                            } else if (screen.key == destination.key && screen.collection == null &&
                                screen.secondary == null && screen.tab == "mine") {
                                // GlasmioTopBar already owns the optical glass layer: an
                                // additional sampled GlassSurface here can recurse on the
                                // page backdrop and crash GPU drivers when entering 我的.
                                Row(Modifier.padding(end = 4.dp)
                                    .clickable { secondary = "stats"; navScroll.expand() }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        SfIcon("chart.bar.xaxis", "听歌统计", size = 16.dp)
                                        Spacer(Modifier.width(5.dp))
                                        Text("听歌统计", style = IosTypography.subheadline)
                                }
                                GlasmioIconButton(onClick = {
                                    importPlatform = platform; importLink = ""; importError = ""; importDialog = true
                                }) {
                                    SfIcon(SfSymbol.MusicNoteSquareStackFilled, "导入在线歌单")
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
                            PageSkeleton(screen.title,
                                cards = screen.collection == null && screen.secondary == null &&
                                    screen.tab in setOf("home", "playlists"),
                                columns = user.settings.columns, padding = padding, collapse = collapse)
                        } else when {
                            screen.collection != null -> CollectionScreen(screen.title, detailTracks, detailState, padding, collapse,
                                onSong = { song -> player.setQueue(detailTracks.items); onSong(song) }, user = user,
                                saved = user.isCollectionSaved(screen.collection), onSave = saveCollection,
                                collection = screen.collection,
                                onLoadMore = onDetailMore, loadingMore = loadingMoreTracks)
                            screen.secondary == "backup" -> BackupScreen(user, backupState, padding, collapse)
                            screen.secondary == "storage" -> StorageManagerScreen(storageState, padding, collapse)
                            screen.secondary == "stats" -> ListeningStatisticsScreen(user, statsState, padding, collapse)
                            screen.secondary == "about" -> AboutScreen(aboutState, padding, collapse,
                                onDisclaimer = { secondary = "disclaimer"; navScroll.expand() },
                                onLicense = { secondary = "license"; navScroll.expand() })
                            screen.secondary == "disclaimer" -> DisclaimerScreen(disclaimerState, padding, collapse)
                            screen.secondary == "license" -> LicenseScreen(licenseState, padding, collapse)
                            screen.tab == "home" -> HomeScreen(charts, recentPlaylists, chartBusy, homeState,
                                padding, collapse, user.settings.columns,
                                chartPage = chartPage, onChartPage = { chartPage = it },
                                featuredPage = featuredPage,
                                onFeaturedPrev = { if (featuredPage > 1) featuredPage-- },
                                onFeaturedNext = onFeaturedNext, isSaved = user::isCollectionSaved,
                                onSave = saveCollection, onOpen = { collection = it },
                                onLists = { tab = "playlists" }, loadingMoreFeatured = loadingMoreFeatured)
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
                                onAbout = { secondary = "about"; navScroll.expand() })
                        }
                    }
                }
            }

            val selected = when(tab) {
                "home" -> "home"; "playlists" -> "playlists"; "mine" -> "mine"; else -> "settings"
            }
            AnimatedVisibility(
                visible = !landscape && searchMorph < 1f,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .glasmioNavigationScrollHint(navScroll.scrollHintProgress)
                    .navigationBarsPadding(),
                enter = fadeIn(tween(260)) + slideInVertically(tween(300)) { it / 3 },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(220)) { it / 3 },
            ) {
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
                    modifier = Modifier.fillMaxWidth().graphicsLayer {
                        alpha = 1f - searchMorph
                        scaleX = 1f - .08f * searchMorph
                        scaleY = scaleX
                    },
                )
            }
            AnimatedVisibility(
                visible = landscape && searchMorph < 1f,
                modifier = Modifier.align(Alignment.CenterEnd)
                    .safeDrawingPadding()
                    .padding(end = 8.dp),
                enter = fadeIn(tween(270)) + slideInHorizontally(tween(340)) { it },
                exit = fadeOut(tween(180)) + slideOutHorizontally(tween(260)) { it },
            ) {
                GlasmioLandscapeNavigationRail(
                    selectedKey = selected,
                    onSelected = selectTab,
                    backdrop = railBackdrop,
                    onSearchBoundsChanged = { searchBounds = it },
                    modifier = Modifier.onGloballyPositioned { railBounds = it.boundsInWindow() },
                )
            }
            if (!searchActive) {
                // Native Glasmio glass in both positions: no square, artwork-only state.
                val fraction = navScroll.compactProgress.value.coerceIn(0f, 1f)
                val compact = !landscape && fraction >= .55f
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    // The native Glasmio navigation morphs from 62dp to 48dp. Its compact
                    // controls occupy the two ends; the 48dp player rests *between* them,
                    // at exactly the same vertical center (8dp + 62dp / 2 = 39dp).
                    val expandedWidth = (maxWidth - 40.dp).coerceAtLeast(112.dp)
                    val compactWidth = (maxWidth - 172.dp).coerceIn(112.dp, 260.dp)
                    val width = if (landscape) 330.dp.coerceAtMost(maxWidth - 116.dp)
                        else expandedWidth + (compactWidth - expandedWidth) * fraction
                    val height = if (landscape) 72.dp else 72.dp - 24.dp * fraction
                    val bottom = if (landscape) 8.dp else 88.dp - 73.dp * fraction
                    MiniPlayer(player, compact, onExpand = { playerExpanded = true },
                        onNext = { player.skip(1) }, onPrevious = { player.skip(-1) },
                        backdrop = backdrop,
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .width(width).height(height)
                            .offset(x = if (landscape) (-40).dp else 0.dp,
                                y = -(bottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())))
                }
            }
            val statusMessage = when {
                MusicRuntime.glassRetryTimedOut -> "液态玻璃折射启动超时，尝试重启软件试试"
                MusicRuntime.resolving -> "正在解析音乐音源…"
                player.message.isNotBlank() -> player.message
                else -> ""
            }
            var dismissedBubble by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(statusMessage) { if (statusMessage.isBlank()) dismissedBubble = null }
            AnimatedVisibility(
                visible = statusMessage.isNotBlank() && statusMessage != dismissedBubble && !playerExpanded,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding()
                    .padding(top = 12.dp, start = 20.dp, end = 20.dp),
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it / 3 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { -it / 3 },
            ) {
                GlassSurface(modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                    shape = Capsule(), style = GlassSurfaceStyle.Navigation,
                    backdrop = backdrop, onClick = { }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        SfIcon(if (MusicRuntime.resolving) "waveform" else "info.circle", null,
                            tint = LocalGlassColors.current.accent, size = 18.dp)
                        Spacer(Modifier.width(9.dp))
                        Text(statusMessage, modifier = Modifier.weight(1f), style = IosTypography.caption1,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = LocalGlassColors.current.content)
                        Box(Modifier.size(30.dp).clickable { dismissedBubble = statusMessage },
                            contentAlignment = Alignment.Center) {
                            SfIcon(SfSymbol.Close, "关闭提示", size = 15.dp,
                                tint = LocalGlassColors.current.secondaryContent)
                        }
                    }
                }
            }
        }
    }
    // Search has its own live sample source; keep the navigation above it when the IME closes.
    if (showSearchNav && searchMorph > .97f) {
        Box(Modifier.fillMaxSize()) {
            if (landscape) {
                GlasmioLandscapeNavigationRail("search", selectTab, searchBackdrop, {},
                    Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(end = 8.dp))
            } else {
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
    FullPlayerSheet(player, user, playerExpanded, onDismiss = { playerExpanded = false })
    if (importDialog) {
        GlasmioAlertDialog(onDismissRequest = { importDialog = false },
            title = "导入在线歌单",
            message = "请在下方粘贴歌单链接，并确保歌来来源于已选择的平台一致。其中，酷狗源歌单不支持用歌单ID或概念版链接打开，但支持用普通版链接或酷狗码打开。汽水音乐歌单暂不支持直接导入，可手动下载网易云音乐APP，将其转为网易云音乐歌单后导入。如遇无法打开的歌单链接，欢迎反馈。") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PlatformSelector(importPlatform) { importPlatform = it }
                GlasmioTextField(value = importLink, onValueChange = { importLink = it },
                    placeholder = "https://music.163.com/#/playlist?id=123456")
                if (importError.isNotBlank()) Text(importError, style = IosTypography.subheadline)
                GlasmioButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    val imported = PlaylistLinks.parse(importLink, importPlatform)
                    if (imported == null) importError = "链接格式不支持。请输入 QQ／网易云／酷狗／酷我／咪咕的公开歌单直链或数字 ID。"
                    else {
                        user.saveImportedPlaylist(imported)
                        importDialog = false
                        collection = null
                        secondary = null
                        tab = "mine"
                    }
                }) { Text("保存到我的歌单") }
            }
        }
    }
}

/** Observable gate: request work stays parked until the incoming Glasmio page is settled. */
private class PageLoadGate {
    var ready by mutableStateOf(false)
    var contentReady by mutableStateOf(false)
}

private const val GLASS_RETRY_TIMEOUT_MS = 15_000L
