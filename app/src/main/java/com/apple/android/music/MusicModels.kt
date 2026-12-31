package com.apple.android.music

import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Models are deliberately independent from Glasmio: LX supplies metadata conventions, Glasmio supplies UI. */
enum class Platform(val key: String, val title: String, val logoUrl: String, val homepage: String) {
    QQ("tx", "QQ音乐",
        "https://is1-ssl.mzstatic.com/image/thumb/Purple221/v4/5f/5f/76/5f5f760a-636c-36e6-a54a-82ea09d6ac93/AppIcon-0-1x_U007emarketing-0-5-0-0-sRGB-85-220-0.png/0x0ss-85.png",
        "https://y.qq.com/"),
    NETEASE("wy", "网易云音乐",
        "https://is1-ssl.mzstatic.com/image/thumb/Purple211/v4/3b/61/5c/3b615c14-943f-257e-7c0d-3556cdc4c627/163Music.png/1200x630bb.png",
        "https://music.163.com/"),
    KUGOU("kg", "酷狗音乐",
        "https://img.onlinedown.net/download/202311/095911-655abd6fd8306.png",
        "https://www.kugou.com/"),
    KUWO("kw", "酷我音乐",
        "https://pic.j9p.com/up/2023-1/2023111946228355.png",
        "https://www.kuwo.cn/"),
    MIGU("mg", "咪咕音乐",
        "https://app-center.cdn.bcebos.com/appcenter/sts/pcfile/1627791583/68381a3d88067f17dc369c8ac271c32a.png",
        "https://music.migu.cn/"),
    QISHUI("qs", "汽水音乐", "", "https://music.douyin.com/"),
    BILIBILI("bili", "哔哩哔哩", "", "https://www.bilibili.com/");
}

internal val Platform.shortLabel: String get() = when (this) {
    Platform.QQ -> "qq"
    Platform.NETEASE -> "wyy"
    Platform.KUGOU -> "kg"
    Platform.KUWO -> "kw"
    Platform.MIGU -> "mg"
    Platform.QISHUI -> "qs"
    Platform.BILIBILI -> "bili"
}

enum class SortType(val label: String) { RECOMMEND("推荐"), HOT("最热"), NEW("最新"), COLLECT("热藏"), RISE("飙升") }
enum class SearchKind(val label: String) {
    MUSIC("歌曲"), ALBUM("专辑"), ARTIST("作者"), LYRIC("歌词"), PLAYLIST("歌单"), FEATURES("软件功能");
    internal val trackResults get() = this != PLAYLIST && this != FEATURES
}
enum class PlaybackMode(val label: String, val symbol: String) {
    ORDER("顺序", "list.number"),
    SHUFFLE("随机", "shuffle"),
    REPEAT_ALL("列表", "repeat"),
    REPEAT_ONE("单曲", "repeat.1")
}
internal fun MusicTrack.sameSong(other: MusicTrack): Boolean = id == other.id && platform == other.platform
internal val MusicTrack.albumName: String
    get() = runCatching { JSONObject(extra).optString("albumName") }.getOrDefault("").takeUnless { it == "null" }.orEmpty()


/** Match LX provider sort capabilities instead of displaying non-existent categories. */
fun Platform.availableSorts(): List<SortType> = when (this) {
    Platform.QQ -> listOf(SortType.RECOMMEND, SortType.HOT, SortType.NEW)
    Platform.NETEASE -> listOf(SortType.HOT, SortType.NEW)
    Platform.KUGOU -> SortType.entries
    Platform.KUWO -> listOf(SortType.HOT, SortType.NEW)
    Platform.MIGU -> listOf(SortType.RECOMMEND)
    Platform.QISHUI -> listOf(SortType.RECOMMEND)
    Platform.BILIBILI -> listOf(SortType.RECOMMEND)
}

/** CurrentMusicX transition choices; OFF never starts a second decoder. */
enum class SongTransition(val label: String) {
    NONE("无"), SMART("智能过渡"), CROSSFADE("淡入淡出")
}

enum class CollectionKind { BOARD, PLAYLIST }

data class MusicCollection(
    val id: String,
    val name: String,
    val platform: Platform,
    val kind: CollectionKind,
    val cover: String = "",
    val subtitle: String = "",
    val playCount: Long? = null,
) {
    val isLocalPlaylist: Boolean get() = id.startsWith("local-") && kind == CollectionKind.PLAYLIST
    val officialUrl: String get() = if (isLocalPlaylist) "" else when (kind) {
        CollectionKind.BOARD -> when (platform) {
            Platform.QQ -> "https://y.qq.com/n/ryqq/toplist/$id"
            Platform.NETEASE -> "https://music.163.com/#/discover/toplist?id=$id"
            Platform.KUGOU -> "https://www.kugou.com/yy/rank/home/1-$id.html"
            Platform.KUWO -> "https://www.kuwo.cn/rankList"
            Platform.MIGU -> "https://music.migu.cn/v3/music/top/"
            Platform.QISHUI -> "https://music.douyin.com/playlist/$id"
            Platform.BILIBILI -> if (kind == CollectionKind.BOARD) "https://www.bilibili.com/v/music/" else "https://www.bilibili.com/list/ml$id"
        }
        CollectionKind.PLAYLIST -> when (platform) {
            Platform.QQ -> "https://y.qq.com/n/ryqq/playlist/$id"
            Platform.NETEASE -> "https://music.163.com/#/playlist?id=$id"
            Platform.KUGOU -> when {
                id.startsWith("kg-gcid-") -> "https://m.kugou.com/songlist/gcid_${id.removePrefix("kg-gcid-")}/"
                id.startsWith("kg-mix-") -> PlaylistLinks.mixedParts(id)?.let { (global, chain) ->
                    "https://m3ws.kugou.com/share/index.php?global_collection_id=$global&chain=$chain"
                }.orEmpty()
                id.startsWith("kg-chain-") -> "https://m.kugou.com/share/?chain=${id.removePrefix("kg-chain-")}"
                id.startsWith("kg-global-") -> "https://m3ws.kugou.com/share/index.php?global_collection_id=${id.removePrefix("kg-global-")}"
                id.startsWith("kg-account-") -> ""
                id.startsWith("kg-code-") -> "https://www.kugou.com/"
                else -> "https://www.kugou.com/yy/special/single/$id.html"
            }
            Platform.KUWO -> if (id.startsWith("kw-bd-")) {
                val parts = id.removePrefix("kw-bd-").split('-', limit = 2)
                "https://h5app.kuwo.cn/m/bodian/collection.html?source=${parts.first()}&playlistId=${parts.last()}"
            } else "https://www.kuwo.cn/playlist_detail/${id.substringAfterLast("__")}"
            Platform.MIGU -> "https://music.migu.cn/v3/music/playlist/$id"
            Platform.QISHUI -> "https://music.douyin.com/playlist/$id"
            Platform.BILIBILI -> if (kind == CollectionKind.BOARD) "https://www.bilibili.com/v/music/" else "https://www.bilibili.com/list/ml$id"
        }
    }
}

data class MusicTrack(
    val id: String, val title: String, val artist: String, val platform: Platform,
    val cover: String = "", val playableUri: String = "", val duration: Long = 0L,
    val extra: String = ""
) {
    fun toJson(): JSONObject {
        val stable = PlaybackRecoveryFiles.stable(this)
        return JSONObject().put("id", stable.id).put("title", stable.title).put("artist", stable.artist)
            .put("platform", stable.platform.key).put("cover", stable.cover)
            .put("playableUri", if (stable.platform in setOf(Platform.QISHUI, Platform.BILIBILI) && !stable.playableUri.startsWith("content://")) "" else stable.playableUri)
            .put("duration", stable.duration).put("extra", stable.extra)
    }
    companion object {
        fun fromJson(j: JSONObject): MusicTrack = MusicTrack(
            id = j.optString("id"), title = j.optString("title"),
            artist = j.optString("artist"), platform = Platform.entries.firstOrNull {
                it.key == j.optString("platform")
            } ?: Platform.QQ, cover = j.optString("cover"),
            playableUri = j.optString("playableUri"),
            duration = j.optLong("duration"), extra = j.optString("extra")
        )
    }
}

/** User-facing defaults follow the uploaded LX desktop lyrics settings, with requested sizes. */
data class DesktopLyricPreferences(
    val enabled: Boolean = false,
    val locked: Boolean = true,
    val animate: Boolean = true,
    val singleLine: Boolean = false,
    val color: String = "#07C556",
    val fontSize: Int = 80,
    val widthPercent: Int = 100,
    val maxLines: Int = 2,
    val opacityPercent: Int = 100,
    val horizontal: String = "center",
    val vertical: String = "top",
    val offsetX: Int = 0,
    val offsetY: Int = 90,
    val unplayedColor: String = "auto",
    val wrapMode: String = DesktopLyricWrapPolicy.JUMP,
    val hideOnCapture: Boolean = false,
)

/** Full-screen lyric appearance; "auto" retains the existing theme-native ink. */
data class PlayerLyricPreferences(
    val fontSize: Int = 30,
    val playedColor: String = "auto",
    val unplayedColor: String = "auto",
    val clearBlurWhileBrowsing: Boolean = true,
    val retainMetadataWhenIdle: Boolean = true,
    val neverBlur: Boolean = false,
    val animation: LyricAnimation = LyricAnimation.WAVE,
    val animationSpeed: Int = 100,
    val animationIntensity: Int = 80,
    val coverBackground: Boolean = true,
    val stageDecoration: Boolean = true,
    val publicMetadata: Boolean = true,
    val stageSettings: Map<String, Map<String, String>> = emptyMap(),
    val animationColors: Map<String, Map<String, String>> = emptyMap(),
) {
    /** The two legacy color fields mirror the selected mode. On upgrade only the
     * selected animation inherits the old values; other modes retain original auto ink. */
    private fun storedColors() = LyricStageSettingsCodec.bounded(animationColors +
        (animation.upstreamId to mapOf(
            "played" to LyricDisplayPolicy.normalizeColor(playedColor),
            "unplayed" to LyricDisplayPolicy.normalizeColor(unplayedColor))))
    internal fun selectAnimation(next: LyricAnimation): PlayerLyricPreferences {
        if (next == animation) return this
        val colors = storedColors()
        val target = colors[next.upstreamId].orEmpty()
        return copy(animation = next, animationColors = colors,
            playedColor = LyricDisplayPolicy.normalizeColor(target["played"] ?: "auto"),
            unplayedColor = LyricDisplayPolicy.normalizeColor(target["unplayed"] ?: "auto"))
    }
    internal fun normalized() = copy(
        animationColors = storedColors(),
        stageSettings = LyricStageSettingsCodec.bounded(stageSettings),
        animationSpeed = animationSpeed.coerceIn(25, 200),
        animationIntensity = animationIntensity.coerceIn(0, 100),
        fontSize = LyricDisplayPolicy.normalizePlayerFontSize(fontSize),
        playedColor = LyricDisplayPolicy.normalizeColor(playedColor),
        unplayedColor = LyricDisplayPolicy.normalizeColor(unplayedColor),
    )
}

data class Preferences(
    val theme: String = "跟随系统",
    val themeColor: String = "默认白色",
    val monetEnabled: Boolean = false,
    val monetWallpaper: Boolean = true,
    val customAccent: String = "#0088FF",
    val homePlatformKey: String = "wy",
    val primaryBackgroundId: String = "",
    val primaryBackgroundBlur: Int = 30,
    val transparentBackgroundControls: Boolean = true,
    val predictiveBack: Boolean = false,
    val uiStyle: String = "ColorOS流体",
    val columns: Int = 3,
    val homeGrid: Boolean = true,
    val thirdPartyNetworkProtection: Boolean = false,
    val tapHaptics: Boolean = true,
    val floatingBarLabelMode: String = "图标+文本",
    val liquidGlassEnabled: Boolean = false,
    val glassChromaticAberration: Boolean = true,
    val couiBlurEnabled: Boolean = false,
    val analyticsEnabled: Boolean = true,
    val glassClarityLevel: Int = 0, // 0 = original, clearest Glasmio optics; 4 = most frosted
    val launchAnimation: String = "Nailong Music",
    val musicSource: String = "Current平台直连",
    val lyricSource: String = "自动择优·逐字优先",
    val autoSelectCurrentService: Boolean = true,
    val pauseOnBluetoothDisconnect: Boolean = true,
    val transitionMode: SongTransition = SongTransition.SMART,
    val conceptPlayer: Boolean = true,
    val preloadNext: Boolean = true,
    val keepPlayerScreenOn: Boolean = true,
    val immersivePalette: Boolean = true,
    val immersiveMotion: Boolean = true,
    val immersiveSeekGlow: Boolean = true,
    val immersiveChorus: Boolean = true,
    val immersiveThreeLines: Boolean = true,
    val immersiveRemaining: Boolean = true,
    val immersiveHighContrast: Boolean = true,
    val preloadOnMetered: Boolean = false,
    val rememberProgress: Boolean = false,
    val autoPlayOnLaunch: Boolean = false,
    val listenSaveEnabled: Boolean = true,
    val listenSaveLimitGb: Int = 20,
    val allowPreviewPlayback: Boolean = false,
    val simultaneousPlayback: Boolean = true,
    val lyricTranslation: Boolean = true,
    val lyricRomanization: Boolean = true,
    val bluetoothFullLyrics: Boolean = false,
    val lyricPush: LyricPushPreferences = LyricPushPreferences(),
    val desktop: DesktopLyricPreferences = DesktopLyricPreferences(),
    val quality: String = "FLAC", // legacy preference retained for backup migration
    val wifiQuality: String = "flac",
    val cellularQuality: String = "320k",
    val meteredQuality: String = "128k",
    val otherQuality: String = "flac",
    val preferAtmos: Boolean = false,
    val hotSearch: Boolean = false,
    val defaultSearchAllPlatforms: Boolean = false,
    val lastSearchPlatformKey: String = Platform.NETEASE.key,
    val lastSearchAllPlatforms: Boolean? = null,
    val sourceRunMode: SourceRunMode = SourceRunMode.CLOUD_FIRST,
    val preferHighQuality: Boolean = true,
    val searchHistory: Boolean = true,
    val uiScalePercent: Int = 90,
    val refreshRateHz: Int = LyricDisplayPolicy.MAXIMUM_RATE, // -1: highest supported same-resolution mode; 0: system.
    val playerLyrics: PlayerLyricPreferences = PlayerLyricPreferences(),
)

/** Only app-owned preferences and track metadata are saved; cloud scripts never go into UI state. */
class UserData(context: Context) {
    private val appContext = context.applicationContext
    val statistics by lazy { ListeningStatistics(appContext) }
    internal val globalBackup by lazy { GlobalBackupSync(appContext, this) }
    internal var backupRestoring by mutableStateOf(false)
        private set
    private val libraryMutationMutex = Mutex()
    private fun libraryMutationAllowed(): Boolean = !backupRestoring && !globalBackup.restoring
    private val prefs = context.applicationContext.getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
    internal fun playlistSort(key: String): PlaylistSort = runCatching {
        PlaylistSort.valueOf(prefs.getString("playlistSort:$key", null) ?: PlaylistSort.DEFAULT.name)
    }.getOrDefault(PlaylistSort.DEFAULT)
    internal fun playlistAddedTimes(key: String, songs: List<MusicTrack>): Map<String, Long> =
        songs.mapIndexed { index, song -> song.libraryKey to prefs.getLong("added:$key:${song.libraryKey}", -index.toLong()) }.toMap()
    internal fun playlistSecondarySort(key: String): PlaylistSort = playlistSort("$key:secondary")
    internal fun savePlaylistSecondarySort(key: String, sort: PlaylistSort) = savePlaylistSort("$key:secondary",sort)
    internal fun savePlaylistSort(key: String, sort: PlaylistSort) {
        prefs.edit().putString("playlistSort:$key", sort.name).apply()
        globalBackup.markDirty()
    }
    private val lyricOffsetPrefs = appContext.getSharedPreferences("nlmusic_lyric_offsets_v1", Context.MODE_PRIVATE)
    private var lyricOffsetRevision by mutableIntStateOf(0)
    internal val lyricOffsetGeneration: Int get() = lyricOffsetRevision
    private fun verifiedRecording(a: MusicTrack, b: MusicTrack): Boolean =
        a.sameSong(b) || (a.duration > 0 && b.duration > 0 &&
            kotlin.math.abs(a.duration - b.duration) <= 1500L && MusicRuntime.verifiedVersionMatch(a, b))
    // A known ID (including the resolved playback ID) wins over fuzzy metadata.
    // An alias is useful only if its target actually contains a saved value.
    // origin is AudioPlayer.queueOriginTrack, the stable queue slot chosen by the user;
    // the resolver may change the playable provider/metadata underneath that slot.
    // Matching unrelated tracks in the store still requires verifiedRecording.
    private fun recordingOffsetKey(song: MusicTrack, origin: MusicTrack?, values: Map<String, *>): String {
        val source = origin ?: song
        fun hasValue(key: String) = LyricOffsetLookup.hasValue(values, key)
        LyricOffsetLookup.exactKey(values, song.libraryKey, source.libraryKey)?.let { return it }
        val matches = values.mapNotNull { (key, raw) ->
            if (!key.startsWith("recording:") || raw !is String) return@mapNotNull null
            val id = key.removePrefix("recording:")
            if (!hasValue(id)) return@mapNotNull null
            val stored = runCatching { MusicTrack.fromJson(JSONObject(raw)) }.getOrNull() ?: return@mapNotNull null
            id.takeIf { verifiedRecording(stored, source) || verifiedRecording(stored, song) }
        }.distinct()
        return matches.singleOrNull() ?: source.libraryKey
    }
    private var lastOffsetLookup: Triple<MusicTrack, MusicTrack?, Int>? = null
    private var lastOffsetValue = 0
    internal fun lyricOffset(song: MusicTrack, origin: MusicTrack? = null): Int {
        val lookup = Triple(song, origin, lyricOffsetRevision)
        if (lastOffsetLookup == lookup) return lastOffsetValue
        val values = lyricOffsetPrefs.all
        val key = recordingOffsetKey(song, origin, values)
        val value = LyricOffsetLookup.value(values, key, song.libraryKey)
        lastOffsetValue = value
        lastOffsetLookup = lookup
        return value
    }
    internal suspend fun setLyricOffset(song: MusicTrack, ms: Int, origin: MusicTrack? = null): Boolean =
        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main.immediate) {
        if (!libraryMutationAllowed()) return@withContext false
        val saved = libraryMutationMutex.withLock {
            if (!libraryMutationAllowed()) return@withLock false
            val value = ms.coerceIn(-60000, 60000)
            val source = origin ?: song
            val key = recordingOffsetKey(song, source, lyricOffsetPrefs.all)
            // Store only identity fields needed to match a recording, never URLs/tokens.
            val album = runCatching { JSONObject(source.extra).optString("albumName") }.getOrDefault("")
            withContext(Dispatchers.IO) {
                val previous = lyricOffsetPrefs.all
                val changed = setOf("recording:$key", "alias:${source.libraryKey}",
                    "alias:${song.libraryKey}", "offset:$key")
                val committed = lyricOffsetPrefs.edit()
                    .putString("recording:$key", source.copy(playableUri = "", cover = "",
                        extra = JSONObject().put("albumName", album).toString()).toJson().toString())
                    .putString("alias:${source.libraryKey}", key)
                    .putString("alias:${song.libraryKey}", key)
                    .putInt("offset:$key", value)
                    .commit()
                if (!committed) {
                    // SharedPreferences updates its in-memory map even when the disk write
                    // fails. Restore the prior memory values before invalidating the UI.
                    val rollback = lyricOffsetPrefs.edit()
                    changed.forEach { name ->
                        when (val prior = previous[name]) {
                            is Int -> rollback.putInt(name, prior)
                            is String -> rollback.putString(name, prior)
                            else -> rollback.remove(name)
                        }
                    }
                    rollback.commit()
                }
                committed
            }
        }
        // SharedPreferences may update memory even on disk failure; always invalidate.
        lyricOffsetRevision++
        if (saved) globalBackup.markDirty()
        MediaPlaybackService.notifyPlayerChanged()
        saved
    }
    private val loadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Download settings are unrelated to the first screen. Delay filename validation
    // and the entire DownloadRules object until the download page/button actually needs it.
    private fun readDownloadSettings() = DownloadPreferences(
            path = DownloadRules.normalizedPath(stringPreference("download.path", DownloadRules.DEFAULT_PATH)) ?: DownloadRules.DEFAULT_PATH,
            quality = DownloadQuality.fromId(stringPreference("download.quality", "320k")),
            template = stringPreference("download.template", "歌名-歌手").takeIf(DownloadRules::validTemplate) ?: "歌名-歌手",
            writeTags = boolPreference("download.tags", true),
            embedPicture = boolPreference("download.picture", true),
            embedLyrics = boolPreference("download.lyrics", true),
            embedTranslation = boolPreference("download.translation", true),
            embedRomanization = boolPreference("download.romanization", true),
            embedEnhanced = boolPreference("download.enhanced", true),
            allowLowerQuality = boolPreference("download.allowLowerQuality", true),
        )
    private val downloadSettingsState by lazy { mutableStateOf(readDownloadSettings()) }
    internal val downloadSettings: DownloadPreferences get() = downloadSettingsState.value

    internal fun updateDownloadSettings(next: DownloadPreferences) {
        val path = requireNotNull(DownloadRules.normalizedPath(next.path))
        require(DownloadRules.validTemplate(next.template))
        val saved = next.copy(path = path)
        prefs.edit().putString("download.path", saved.path)
            .putString("download.quality", saved.quality.id)
            .putString("download.template", saved.template)
            .putBoolean("download.tags", saved.writeTags)
            .putBoolean("download.picture", saved.embedPicture)
            .putBoolean("download.lyrics", saved.embedLyrics)
            .putBoolean("download.translation", saved.embedTranslation)
            .putBoolean("download.romanization", saved.embedRomanization)
            .putBoolean("download.enhanced", saved.embedEnhanced)
            .putBoolean("download.allowLowerQuality", saved.allowLowerQuality).apply()
        downloadSettingsState.value = saved
    }
    private val localStore by lazy { LocalPlaylistStore(appContext) }
    val localPlaylists = mutableStateListOf<MusicCollection>()
    var dataLoaded by mutableStateOf(false)
        private set

    // An older build or corrupted preferences file may contain unexpected value types;
    // never let that prevent the user from reaching the main screen.
    private fun stringPreference(key: String, fallback: String): String =
        runCatching { prefs.getString(key, fallback) ?: fallback }.getOrDefault(fallback)

    private fun intPreference(key: String, fallback: Int): Int =
        runCatching { prefs.getInt(key, fallback) }.getOrDefault(fallback)

    private fun boolPreference(key: String, fallback: Boolean): Boolean =
        runCatching { prefs.getBoolean(key, fallback) }.getOrDefault(fallback)

    private fun safeUiStylePreference(): String {
        val current = stringPreference("uiStyle", "ColorOS流体")
        val migrated = boolPreference("experimental_ios_style_migrated_v24", false)
        val next = UiStyleMigrationPolicy.resolve(current, migrated)
        if (!migrated) {
            // Commit migration and marker together; never overwrite a later opt-in.
            runCatching { prefs.edit().putString("uiStyle", next)
                .putBoolean("experimental_ios_style_migrated_v24", true).commit() }
        }
        return next
    }

    private fun safeGlassPreference(): Boolean {
        // An app that has repeatedly crashed during startup must not automatically enter
        // the experimental shader path on the very next clean install or upgrade.
        // One-time migration is deliberately non-destructive to music data and may be
        // overridden later from Settings after the device has started successfully.
        if (!boolPreference("glass_safety_v2_migrated", false)) {
            runCatching {
                prefs.edit().putBoolean("liquidGlassEnabled", false)
                    .putBoolean("glass_safety_v2_migrated", true).commit()
            }
            return false
        }
        return boolPreference("liquidGlassEnabled", false)
    }

    private fun safeLaunchAnimationPreference(): String {
        // The splash style is fixed by product design; migrate older user selections once.
        runCatching {
            if (!boolPreference("launch_animation_nailong_v1_migrated", false)) {
                prefs.edit().putString("launchAnimation", "Nailong Music")
                    .putBoolean("launch_animation_nailong_v1_migrated", true).commit()
            }
        }
        return "Nailong Music"
    }

    private fun readSettings() = Preferences(
            theme = stringPreference("theme", "跟随系统"),
            themeColor = stringPreference("themeColor", "默认白色").takeIf { it in ThemeColors.presets } ?: "默认白色",
            monetEnabled = boolPreference("monetEnabled", false),
            monetWallpaper = boolPreference("monetWallpaper", true),
            customAccent = ThemeColors.normalize(stringPreference("customAccent", "#0088FF")),
            homePlatformKey = stringPreference("homePlatformKey", Platform.NETEASE.key),
            primaryBackgroundId = stringPreference("primaryBackgroundId", ""),
            primaryBackgroundBlur = intPreference("primaryBackgroundBlur", 30).coerceIn(0, 100),
            transparentBackgroundControls = boolPreference("transparentBackgroundControls", true),
            predictiveBack = boolPreference("predictiveBack", false),
            uiStyle = safeUiStylePreference()
                .takeIf { it in setOf("iOS液态玻璃", "ColorOS流体") } ?: "ColorOS流体",
            columns = intPreference("columns", 3).coerceIn(2, 4),
            homeGrid = boolPreference("homeGrid", true),
            thirdPartyNetworkProtection = boolPreference("thirdPartyNetworkProtection", false),
            tapHaptics = boolPreference("tapHaptics", true),
            floatingBarLabelMode = stringPreference("floatingBarLabelMode", "图标+文本")
                .takeIf { it in setOf("图标+文本", "仅图标", "仅文本") } ?: "图标+文本",
            liquidGlassEnabled = safeGlassPreference(),
            glassChromaticAberration = boolPreference("glassChromaticAberration", true),
            couiBlurEnabled = boolPreference("couiBlurEnabled", false),
            analyticsEnabled = boolPreference("analyticsEnabled", true),
            glassClarityLevel = intPreference("glassClarityLevel", 0).coerceIn(0, 4),
            launchAnimation = safeLaunchAnimationPreference(),
            musicSource = "Current平台直连"
                .takeIf { it in setOf("Current平台直连", "Nailong平台直连") } ?: "Current平台直连",
            lyricSource = LyricSourcePolicy.normalize(stringPreference("lyricSource", LyricSourcePolicy.AUTO)),
            autoSelectCurrentService = true,
            pauseOnBluetoothDisconnect = boolPreference("pauseOnBluetoothDisconnect", true),
            transitionMode = SongTransition.entries.firstOrNull {
                it.name == stringPreference("transitionMode", SongTransition.SMART.name)
            } ?: SongTransition.SMART,
            conceptPlayer = boolPreference("conceptPlayer", true),
            preloadNext = boolPreference("preloadNext", true),
            keepPlayerScreenOn = boolPreference("keepPlayerScreenOn", true),
            immersivePalette = boolPreference("immersivePalette", true),
            immersiveMotion = boolPreference("immersiveMotion", true),
            immersiveSeekGlow = boolPreference("immersiveSeekGlow", true),
            immersiveChorus = boolPreference("immersiveChorus", true),
            immersiveThreeLines = boolPreference("immersiveThreeLines", true),
            immersiveRemaining = boolPreference("immersiveRemaining", true),
            immersiveHighContrast = boolPreference("immersiveHighContrast", true),
            preloadOnMetered = boolPreference("preloadOnMetered", false),
            rememberProgress = boolPreference("rememberProgress", false),
            autoPlayOnLaunch = boolPreference("autoPlayOnLaunch", false),
            listenSaveEnabled = boolPreference("listenSaveEnabled", true),
            listenSaveLimitGb = intPreference("listenSaveLimitGb", 20).coerceIn(1, 200),
            allowPreviewPlayback = boolPreference("allowPreviewPlayback", false),
            simultaneousPlayback = boolPreference("simultaneousPlayback", true),
            lyricTranslation = boolPreference("lyricTranslation", true),
            lyricRomanization = boolPreference("lyricRomanization", true),
            playerLyrics = PlayerLyricPreferences(
                fontSize = intPreference("playerLyric.fontSize", 30),
                playedColor = stringPreference("playerLyric.playedColor", "auto"),
                unplayedColor = stringPreference("playerLyric.unplayedColor", "auto"),
                clearBlurWhileBrowsing = boolPreference("playerLyric.clearBlurWhileBrowsing", true),
                retainMetadataWhenIdle = boolPreference("playerLyric.retainMetadataWhenIdle", true),
                neverBlur = boolPreference("playerLyric.neverBlur", false),
                animation = LyricAnimation.fromStored(stringPreference("playerLyric.animation", "WAVE")),
                animationSpeed = intPreference("playerLyric.animationSpeed", 100),
                animationIntensity = intPreference("playerLyric.animationIntensity", 80),
                coverBackground = boolPreference("playerLyric.coverBackground", true),
                stageDecoration = boolPreference("playerLyric.stageDecoration", true),
                publicMetadata = boolPreference("playerLyric.publicMetadata", true),
                stageSettings = LyricStageSettingsCodec.decode(stringPreference("playerLyric.stageSettings", "{}")),
                animationColors = LyricStageSettingsCodec.decode(stringPreference("playerLyric.animationColors", "{}")),
            ).normalized(),
            bluetoothFullLyrics = boolPreference("bluetoothFullLyrics", false),
            lyricPush = LyricPushPreferences(
                protocol = LyricPushProtocol.fromStored(stringPreference("lyricPush.protocol", "LYRIC_INFO")),
                colorOs = boolPreference("lyricPush.colorOs", true),
                translation = boolPreference("lyricPush.translation", true),
                romanization = boolPreference("lyricPush.romanization", false),
                preferTranslation = boolPreference("lyricPush.preferTranslation", false),
                xiaomiIsland = boolPreference("lyricPush.xiaomiIsland", true),
                colorOsLockscreen = boolPreference("lyricPush.colorOsLockscreen", false),
                islandSettings = IslandTextSettings.decode(stringPreference("lyricPush.islandSettings", ""))),

            desktop = DesktopLyricPreferences(
                enabled = boolPreference("desktopLyric.enabled", false),
                locked = boolPreference("desktopLyric.locked", true),
                hideOnCapture = boolPreference("desktopLyric.hideOnCapture", false),
                animate = boolPreference("desktopLyric.animate", true),
                singleLine = boolPreference("desktopLyric.singleLine", false),
                wrapMode = DesktopLyricWrapPolicy.normalize(stringPreference("desktopLyric.wrapMode", DesktopLyricWrapPolicy.JUMP)),
                color = stringPreference("desktopLyric.color", "#07C556"),
                fontSize = intPreference("desktopLyric.fontSize", 80).coerceIn(70, 240),
                widthPercent = intPreference("desktopLyric.width", 100).coerceIn(30, 100),
                maxLines = intPreference("desktopLyric.maxLines", 2).coerceIn(1, 5),
                opacityPercent = intPreference("desktopLyric.opacity", 100).coerceIn(10, 100),
                horizontal = stringPreference("desktopLyric.horizontal", "center"),
                vertical = stringPreference("desktopLyric.vertical", "top"),
                offsetX = intPreference("desktopLyric.offsetX", 0),
                offsetY = intPreference("desktopLyric.offsetY", 90),
                unplayedColor = LyricDisplayPolicy.normalizeColor(stringPreference("desktopLyric.unplayedColor", "auto")),
            ),
            quality = stringPreference("quality", "FLAC"),
            wifiQuality = AudioQualityPolicy.expectedId(stringPreference("quality.wifi", stringPreference("quality", "FLAC"))),
            cellularQuality = AudioQualityPolicy.expectedId(stringPreference("quality.cellular", "320k")),
            meteredQuality = AudioQualityPolicy.expectedId(stringPreference("quality.metered", "128k")),
            otherQuality = AudioQualityPolicy.expectedId(stringPreference("quality.other", stringPreference("quality", "FLAC"))),
            preferAtmos = boolPreference("quality.atmos", false),
            hotSearch = boolPreference("hotSearch", false),
        defaultSearchAllPlatforms = boolPreference("defaultSearchAllPlatforms", false),
        lastSearchPlatformKey = prefs.getString("lastSearchPlatformKey", Platform.NETEASE.key) ?: Platform.NETEASE.key,
        lastSearchAllPlatforms = if (prefs.contains("lastSearchAllPlatforms")) boolPreference("lastSearchAllPlatforms", false) else null,
        sourceRunMode = SourceRunMode.CLOUD_FIRST,
         preferHighQuality = boolPreference("preferHighQuality", true),
            searchHistory = boolPreference("searchHistory", true),
            uiScalePercent = intPreference("uiScalePercent", 90).coerceIn(60, 120),
            refreshRateHz = LyricDisplayPolicy.normalizeRate(intPreference("refreshRateHz", LyricDisplayPolicy.MAXIMUM_RATE)),
        )
    var settings by mutableStateOf(readSettings())
        private set
    val favorites = mutableStateListOf<MusicTrack>()
    // One snapshot-derived index covers every mutation path (restore, merge, toggle, import).
    private val favoriteKeys by derivedStateOf { favorites.mapTo(HashSet()) { it.platform to it.id } }
    val recent = mutableStateListOf<MusicTrack>()
    val searches = mutableStateListOf<String>()
    val customScriptUrls = mutableStateListOf<String>()
    internal var disabledSourceUrls by mutableStateOf<Set<String>>(
        runCatching { prefs.getStringSet("sources.disabled", emptySet())?.toSet().orEmpty() }.getOrDefault(emptySet()))
        private set
    internal fun sourceEnabled(url: String): Boolean = url !in disabledSourceUrls
    internal fun setSourceEnabled(url: String, enabled: Boolean) {
        disabledSourceUrls = if (enabled) disabledSourceUrls - url else disabledSourceUrls + url
        prefs.edit().putStringSet("sources.disabled", disabledSourceUrls).apply()
        MusicRuntime.onSourceRunPolicyChanged()
    }
    internal fun enableCloudSources(urls: Collection<String>) {
        val next = disabledSourceUrls - urls.toSet()
        if (next == disabledSourceUrls) return
        disabledSourceUrls = next
        prefs.edit().putStringSet("sources.disabled", next).apply()
        MusicRuntime.onSourceRunPolicyChanged()
    }
    val hasCustomAudioSources: Boolean get() = customScriptUrls.any(::sourceEnabled)
    val allowsCloudAudioSources: Boolean get() = true
    val importedPlaylists = mutableStateListOf<MusicCollection>()
    private data class SavedCollectionKey(val platform: Platform, val kind: CollectionKind, val id: String)
    private val savedCollectionKeys by derivedStateOf {
        importedPlaylists.mapTo(HashSet()) { SavedCollectionKey(it.platform, it.kind, it.id) }
    }
    val preferredSources = mutableStateMapOf<String, MusicTrack>()
    private var libraryMetadata by mutableStateOf<Map<String, LibraryMetadata>>(emptyMap())

    init {
        SafeNet.configureProtection(settings.thirdPartyNetworkProtection)
        // Large preference JSON is decoded away from the first Compose frame. Publish each
        // collection in one state-list transaction so startup does not recompose per item.
        loadScope.launch {
            val loadedFavorites = loadTracks("favorites")
            val loadedRecent = loadTracks("recent")
            val loadedSearches = loadStrings("searches")
            val loadedSources = loadStrings("userSources")
            val loadedCollections = loadCollections()
            val loadedLocal = runCatching { localStore.collections() }.getOrDefault(emptyList())
            val loadedPreferred = loadPreferredSources()
            val loadedMetadata = loadLibraryMetadata()
            withContext(Dispatchers.Main.immediate) {
                favorites.addAll(loadedFavorites)
                recent.addAll(loadedRecent)
                searches.addAll(loadedSearches)
                customScriptUrls.addAll(loadedSources)
                if (customScriptUrls.isEmpty() && settings.thirdPartyNetworkProtection)
                    updateSettings(settings.copy(thirdPartyNetworkProtection = false))
                SafeNet.configureProtection(settings.thirdPartyNetworkProtection && customScriptUrls.isNotEmpty())
                importedPlaylists.addAll(loadedCollections)
                localPlaylists.addAll(loadedLocal)
                loadedPreferred.forEach { preferredSources[it.originalKey] = it.track }
                libraryMetadata = loadedMetadata
                dataLoaded = true
                globalBackup.start()
                ListenSave.start(appContext, this@UserData)
            }
        }
    }

    fun updateSettings(next: Preferences, retryGlass: Boolean = false, retryCoui: Boolean = false) {
        val previous = settings
        val editor = prefs.edit()
            .putString("theme", next.theme)
            .putString("themeColor", next.themeColor)
            .putBoolean("monetEnabled", next.monetEnabled)
            .putBoolean("monetWallpaper", next.monetWallpaper)
            .putString("customAccent", ThemeColors.normalize(next.customAccent))
            .putString("homePlatformKey", next.homePlatformKey)
            .putString("primaryBackgroundId", next.primaryBackgroundId)
            .putInt("primaryBackgroundBlur", next.primaryBackgroundBlur)
            .putBoolean("transparentBackgroundControls", next.transparentBackgroundControls)
            .putBoolean("predictiveBack", next.predictiveBack)
            .remove("brushBlurStrength")
            .putString("uiStyle", next.uiStyle.takeIf { it in setOf("iOS液态玻璃", "ColorOS流体") } ?: "ColorOS流体")
            .putInt("columns", next.columns)
            .putBoolean("homeGrid", next.homeGrid)
            .putBoolean("thirdPartyNetworkProtection", next.thirdPartyNetworkProtection && (customScriptUrls.isNotEmpty() || !dataLoaded))
            .putBoolean("tapHaptics", next.tapHaptics)
            .putString("floatingBarLabelMode", next.floatingBarLabelMode
                .takeIf { it in setOf("图标+文本", "仅图标", "仅文本") } ?: "图标+文本")
            .putBoolean("liquidGlassEnabled", next.liquidGlassEnabled)
            .putBoolean("glassChromaticAberration", next.glassChromaticAberration)
            .putBoolean("couiBlurEnabled", next.couiBlurEnabled)
            .putBoolean("analyticsEnabled", next.analyticsEnabled)
            .putInt("glassClarityLevel", next.glassClarityLevel.coerceIn(0, 4))
            .putString("launchAnimation", "Nailong Music")
            .putString("musicSource", next.musicSource.takeIf { it in setOf("Current平台直连", "Nailong平台直连") } ?: "Current平台直连")
            .putString("lyricSource", LyricSourcePolicy.normalize(next.lyricSource))
            .putBoolean("autoSelectCurrentService", next.autoSelectCurrentService)
            .putBoolean("pauseOnBluetoothDisconnect", next.pauseOnBluetoothDisconnect)
            .putString("transitionMode", next.transitionMode.name)
            .putBoolean("conceptPlayer", next.conceptPlayer)
            .putBoolean("preloadNext", next.preloadNext)
            .putBoolean("keepPlayerScreenOn", next.keepPlayerScreenOn)
            .remove("immersivePlayer")
            .putBoolean("immersivePalette", next.immersivePalette)
            .putBoolean("immersiveMotion", next.immersiveMotion)
            .putBoolean("immersiveSeekGlow", next.immersiveSeekGlow)
            .putBoolean("immersiveChorus", next.immersiveChorus)
            .putBoolean("immersiveThreeLines", next.immersiveThreeLines)
            .putBoolean("immersiveRemaining", next.immersiveRemaining)
            .putBoolean("immersiveHighContrast", next.immersiveHighContrast)
            .putBoolean("preloadOnMetered", next.preloadOnMetered)
            .putBoolean("rememberProgress", next.rememberProgress)
            .putBoolean("autoPlayOnLaunch", next.autoPlayOnLaunch)
            .putBoolean("listenSaveEnabled", next.listenSaveEnabled)
            .putInt("listenSaveLimitGb", next.listenSaveLimitGb.coerceIn(1, 200))
            .putBoolean("allowPreviewPlayback", next.allowPreviewPlayback)
            .putBoolean("simultaneousPlayback", next.simultaneousPlayback)
            .putBoolean("lyricTranslation", next.lyricTranslation)
            .putBoolean("lyricRomanization", next.lyricRomanization)
            .putInt("playerLyric.fontSize", LyricDisplayPolicy.normalizePlayerFontSize(next.playerLyrics.fontSize))
            .putString("playerLyric.playedColor", LyricDisplayPolicy.normalizeColor(next.playerLyrics.playedColor))
            .putString("playerLyric.unplayedColor", LyricDisplayPolicy.normalizeColor(next.playerLyrics.unplayedColor))
            .putBoolean("playerLyric.clearBlurWhileBrowsing", next.playerLyrics.clearBlurWhileBrowsing)
            .putBoolean("playerLyric.retainMetadataWhenIdle", next.playerLyrics.retainMetadataWhenIdle)
            .putBoolean("playerLyric.neverBlur", next.playerLyrics.neverBlur)
            .putString("playerLyric.animation", next.playerLyrics.animation.name)
            .putInt("playerLyric.animationSpeed", next.playerLyrics.animationSpeed.coerceIn(25, 200))
            .putInt("playerLyric.animationIntensity", next.playerLyrics.animationIntensity.coerceIn(0, 100))
            .putBoolean("playerLyric.coverBackground", next.playerLyrics.coverBackground)
            .putBoolean("playerLyric.stageDecoration", next.playerLyrics.stageDecoration)
            .putBoolean("playerLyric.publicMetadata", next.playerLyrics.publicMetadata)
            .putString("playerLyric.stageSettings", LyricStageSettingsCodec.encode(next.playerLyrics.stageSettings))
            .putString("playerLyric.animationColors", LyricStageSettingsCodec.encode(next.playerLyrics.normalized().animationColors))
            .putBoolean("bluetoothFullLyrics", next.bluetoothFullLyrics)
            .putString("lyricPush.protocol", next.lyricPush.protocol.name)
            .putBoolean("lyricPush.colorOs", next.lyricPush.colorOs)
            .putBoolean("lyricPush.translation", next.lyricPush.translation)
            .putBoolean("lyricPush.romanization", next.lyricPush.romanization)
            .putBoolean("lyricPush.preferTranslation", next.lyricPush.preferTranslation)
            .putBoolean("lyricPush.xiaomiIsland", next.lyricPush.xiaomiIsland)
            .putBoolean("lyricPush.colorOsLockscreen", next.lyricPush.colorOsLockscreen)
            .putString("lyricPush.islandSettings", next.lyricPush.islandSettings.encode())
            .putBoolean("desktopLyric.enabled", next.desktop.enabled)
            .putBoolean("desktopLyric.locked", next.desktop.locked)
            .putBoolean("desktopLyric.hideOnCapture", next.desktop.hideOnCapture)
            .putBoolean("desktopLyric.animate", next.desktop.animate)
            .putBoolean("desktopLyric.singleLine", next.desktop.singleLine)
            .putString("desktopLyric.wrapMode", DesktopLyricWrapPolicy.normalize(next.desktop.wrapMode))
            .putString("desktopLyric.color", next.desktop.color)
            .putString("desktopLyric.unplayedColor", LyricDisplayPolicy.normalizeColor(next.desktop.unplayedColor))
            .putInt("desktopLyric.fontSize", next.desktop.fontSize.coerceIn(70, 240))
            .putInt("desktopLyric.width", next.desktop.widthPercent.coerceIn(30, 100))
            .putInt("desktopLyric.maxLines", next.desktop.maxLines.coerceIn(1, 5))
            .putInt("desktopLyric.opacity", next.desktop.opacityPercent.coerceIn(10, 100))
            .putString("desktopLyric.horizontal", next.desktop.horizontal)
            .putString("desktopLyric.vertical", next.desktop.vertical)
            .putInt("desktopLyric.offsetX", next.desktop.offsetX)
            .putInt("desktopLyric.offsetY", next.desktop.offsetY)
            .putString("quality", next.quality)
            .putString("quality.wifi", next.wifiQuality)
            .putString("quality.cellular", next.cellularQuality)
            .putString("quality.metered", next.meteredQuality)
            .putString("quality.other", next.otherQuality)
            .putBoolean("quality.atmos", next.preferAtmos)
            .putBoolean("hotSearch", next.hotSearch)
            .putBoolean("defaultSearchAllPlatforms", next.defaultSearchAllPlatforms)
            .putString("lastSearchPlatformKey", next.lastSearchPlatformKey)
            .apply { if (next.lastSearchAllPlatforms != null) putBoolean("lastSearchAllPlatforms", next.lastSearchAllPlatforms) else remove("lastSearchAllPlatforms") }
            .putString("sourceRunMode", next.sourceRunMode.name)
            .putBoolean("preferHighQuality", next.preferHighQuality)
            .putBoolean("searchHistory", next.searchHistory)
            .putInt("uiScalePercent", next.uiScalePercent.coerceIn(60, 120))
            .putInt("refreshRateHz", LyricDisplayPolicy.normalizeRate(next.refreshRateHz))

        // The switch can read OFF while the saved preference is still ON in safe mode.
        // Manual re-enable must therefore arm the same durable guard even when the
        // preference value itself does not change. Never enable glass if commit fails.
        val retryingGlass = next.liquidGlassEnabled &&
            (!settings.liquidGlassEnabled || retryGlass)
        if (retryingGlass) {
            editor.putBoolean(GlassStartupGuard.PENDING, true)
                .remove(GlassStartupGuard.COMPATIBILITY_LOCK)
                .remove("glass_retry_started_at")
            if (!runCatching { editor.commit() }.getOrDefault(false)) {
                MusicRuntime.glassCompatibilityFallback = true
                return
            }
        } else {
            if (!next.liquidGlassEnabled) editor.remove(GlassStartupGuard.PENDING)
                .remove(GlassStartupGuard.COMPATIBILITY_LOCK).remove("glass_retry_started_at")
            editor.apply()
        }
        settings = next.copy(thirdPartyNetworkProtection = next.thirdPartyNetworkProtection && (customScriptUrls.isNotEmpty() || !dataLoaded),
            refreshRateHz = LyricDisplayPolicy.normalizeRate(next.refreshRateHz),
            playerLyrics = next.playerLyrics.normalized(),
            desktop = next.desktop.copy(unplayedColor = LyricDisplayPolicy.normalizeColor(next.desktop.unplayedColor),
                wrapMode = DesktopLyricWrapPolicy.normalize(next.desktop.wrapMode)))
        if (previous.listenSaveLimitGb != settings.listenSaveLimitGb ||
            previous.listenSaveEnabled != settings.listenSaveEnabled) ListenSave.onSettingsChanged(appContext, settings)
        SafeNet.configureProtection(settings.thirdPartyNetworkProtection)
        if (previous.rememberProgress && !settings.rememberProgress) forgetExitProgress()
        if (!next.couiBlurEnabled) {
            MusicRuntime.couiBlurReady = false
            GlassStartupGuard.finishNormalSession(couiGuardStore(appContext))
        } else if (retryCoui && !MusicRuntime.startupCompatibilityFallback) {
            // A deliberate retry resets the persistent circuit breaker. A shader
            // still cannot start until MainActivity durably arms a new session.
            MusicRuntime.couiRetryBlocked = !resetCouiRecoveryBudget(appContext)
            MusicRuntime.couiCompatibilityFallback =
                MusicRuntime.couiRetryBlocked || !MusicRuntime.couiBlurReady
        }
        if (previous.analyticsEnabled != next.analyticsEnabled && !next.analyticsEnabled)
            ActivityAnalytics.disable(appContext)
        if (previous.autoSelectCurrentService != next.autoSelectCurrentService && next.autoSelectCurrentService)
            MusicRuntime.preselectCurrentService(appContext)
        if (retryingGlass) {
            MusicRuntime.glassCompatibilityFallback = false
            MusicRuntime.glassStartupReady = true
        } else if (!next.liquidGlassEnabled) {
            MusicRuntime.glassStartupReady = false
            MusicRuntime.glassCompatibilityFallback = false
        }
        if (previous.desktop != settings.desktop) MusicRuntime.desktopLyrics(appContext).applySettings(settings.desktop)
        if (previous.simultaneousPlayback != next.simultaneousPlayback)
            MusicRuntime.onAudioFocusPreferenceChanged()
        if (previous.pauseOnBluetoothDisconnect != next.pauseOnBluetoothDisconnect)
            MusicRuntime.onBluetoothDisconnectPreferenceChanged()
        if (previous.sourceRunMode != next.sourceRunMode || previous.preferHighQuality != next.preferHighQuality)
            MusicRuntime.onSourceRunPolicyChanged()
        else if (previous.allowPreviewPlayback != next.allowPreviewPlayback || previous.transitionMode != next.transitionMode || previous.preloadNext != next.preloadNext ||
            previous.preloadOnMetered != next.preloadOnMetered || previous.quality != next.quality ||
            previous.musicSource != next.musicSource || previous.wifiQuality != next.wifiQuality ||
             previous.cellularQuality != next.cellularQuality || previous.meteredQuality != next.meteredQuality ||
             previous.otherQuality != next.otherQuality || previous.preferAtmos != next.preferAtmos)
            MusicRuntime.onNextTrackSettingsChanged()
        if (previous.allowPreviewPlayback != next.allowPreviewPlayback) MusicRuntime.onPreviewPreferenceChanged()
        if (previous.lyricPush != next.lyricPush || previous.bluetoothFullLyrics != next.bluetoothFullLyrics || previous.lyricSource != next.lyricSource ||
            previous.playerLyrics.publicMetadata != next.playerLyrics.publicMetadata)
            MediaPlaybackService.notifyPlayerChanged()
        if (!next.searchHistory) {
            searches.clear()
            saveStrings("searches", searches)
        }
    }

    fun addFavorite(song: MusicTrack) {
        if (!libraryMutationAllowed()) return
        val existing = favorites.indexOfFirst { it.id == song.id && it.platform == song.platform }
        if (existing >= 0) {
            favorites.removeAt(existing)
            prefs.edit().remove("added:mine:favorites:${song.libraryKey}").apply()
        } else {
            favorites.add(0, PlaybackRecoveryFiles.stable(song))
            prefs.edit().putLong("added:mine:favorites:${song.libraryKey}",System.currentTimeMillis()).apply()
        }
        saveTracks("favorites", favorites)
    }

    fun isFavorite(song: MusicTrack) = (song.platform to song.id) in favoriteKeys

    /** 收藏 is idempotent here: preserve the audition history and original ordering. */
    fun moveRecentToFavorites(song: MusicTrack) {
        if (!libraryMutationAllowed() || isFavorite(song)) return
        addFavorite(song)
    }

    fun removeFavorite(song: MusicTrack) {
        if (!libraryMutationAllowed()) return
        favorites.removeAll { it.id == song.id && it.platform == song.platform }
        prefs.edit().remove("added:mine:favorites:${song.libraryKey}").apply()
        saveTracks("favorites", favorites)
    }

    fun addRecent(song: MusicTrack) { addRecentBatch(listOf(song)) }

    /** Batch edit is atomic from the user's perspective, reusing the existing recent list limit. */
    fun addRecentBatch(songs: List<MusicTrack>): Int {
        if (!libraryMutationAllowed()) return 0
        val selected = songs.map(PlaybackRecoveryFiles::stable).distinctBy { it.libraryKey }.take(100)
        if (selected.isEmpty()) return 0
        val keys = selected.map { it.libraryKey }.toSet()
        val merged = (selected + recent.filterNot { it.libraryKey in keys }).take(100)
        val now = System.currentTimeMillis()
        val editor = prefs.edit()
        selected.forEach { editor.putLong("added:mine:recent:${it.libraryKey}", now) }
        val remaining = merged.map { it.libraryKey }.toSet()
        recent.filterNot { it.libraryKey in remaining }.forEach { editor.remove("added:mine:recent:${it.libraryKey}") }
        editor.apply()
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            recent.clear()
            recent.addAll(merged)
        }
        saveTracks("recent", recent)
        return selected.size
    }

    fun removeRecent(song: MusicTrack) {
        if (!libraryMutationAllowed()) return
        recent.removeAll { it.id == song.id && it.platform == song.platform }
        prefs.edit().remove("added:mine:recent:${song.libraryKey}").apply()
        saveTracks("recent", recent)
    }

    fun recordSearch(text: String) {
        if (!libraryMutationAllowed()) return
        val value = text.trim().take(80)
        if (!settings.searchHistory || value.isBlank()) return
        searches.remove(value)
        searches.add(0, value)
        while (searches.size > 30) searches.removeAt(searches.lastIndex)
        saveStrings("searches", searches)
    }

    fun removeSearch(text: String) {
        if (!libraryMutationAllowed()) return
        if (searches.remove(text)) saveStrings("searches", searches)
    }

    fun clearSearches() {
        if (!libraryMutationAllowed()) return
        searches.clear(); saveStrings("searches", searches)
    }

    fun addCustomScript(url: String): Boolean {
        if (!RemoteSources.isValidJsUrl(url) || customScriptUrls.contains(url)) return false
        customScriptUrls.add(url)
        saveStrings("userSources", customScriptUrls)
        MusicRuntime.onSourceRunPolicyChanged()
        return true
    }
    suspend fun importCustomScript(uri: android.net.Uri): Boolean {
        val imported = LocalSourceScripts.importFile(appContext, uri)
        val key = imported.key
        if (key in customScriptUrls) return false
        customScriptUrls.add(key)
        prefs.edit().putString("userSourceLabel.$key", imported.label).apply()
        saveStrings("userSources", customScriptUrls)
        MusicRuntime.onSourceRunPolicyChanged()
        return true
    }
    fun customScriptLabel(key: String): String = if (LocalSourceScripts.isLocal(key))
        "本地 · " + stringPreference("userSourceLabel.$key", key.takeLast(10) + ".js") else key
    fun deleteCustomScript(url: String) {
        customScriptUrls.remove(url)
        saveStrings("userSources", customScriptUrls)
        MusicRuntime.onSourceRunPolicyChanged()
        if (LocalSourceScripts.isLocal(url)) {
            LocalSourceScripts.remove(appContext, url)
            prefs.edit().remove("userSourceLabel.$url").apply()
        }
        if (customScriptUrls.isEmpty() && settings.thirdPartyNetworkProtection)
            updateSettings(settings.copy(thirdPartyNetworkProtection = false))
    }

    private fun sourceKey(song: MusicTrack) = song.libraryKey

    fun preferredFor(song: MusicTrack): MusicTrack? {
        val key = sourceKey(song)
        val stored = preferredSources[key] ?: libraryMetadata[key]?.audioSource ?: return null
        // Original provider metadata often differs in punctuation/spacing. The key already
        // binds this verified alternative to the exact original provider + song ID.
        if (song.playableUri.startsWith("content://") || stored.platform == song.platform) return null
        return stored.copy(playableUri = "")
    }

    /** Successful cross-platform recovery only; this is restorable user data, not evictable cache. */
    fun rememberPreferredSource(original: MusicTrack, alternative: MusicTrack) {
        if (!libraryMutationAllowed()) return
        if (original.platform == alternative.platform || original.id.isBlank() ||
            alternative.id.isBlank()) return
        val key = sourceKey(original)
        preferredSources[key] = alternative.copy(playableUri = "")
        while (preferredSources.size > 2000) preferredSources.remove(preferredSources.keys.first())
        persistPreferredSources()
    }

    private fun loadPreferredSources(): List<PreferredSourceEntry> = runCatching {
        val arr = JSONArray(stringPreference("preferredSources", "[]"))
        (0 until minOf(arr.length(), 2000)).mapNotNull { index ->
            val item = arr.optJSONObject(index) ?: return@mapNotNull null
            val key = item.optString("originalKey")
            val track = item.optJSONObject("track")?.let(MusicTrack::fromJson) ?: return@mapNotNull null
            if (!key.matches(Regex("(tx|wy|kg|kw|mg|qs):[^\\s]{1,2048}")) || track.id.isBlank() ||
                track.title.isBlank() || track.artist.isBlank()) null
            else PreferredSourceEntry(key, track.copy(playableUri = ""))
        }
    }.getOrDefault(emptyList())

    private fun persistPreferredSources() {
        val arr = BackupCodec.preferredJson(preferredSources.map { PreferredSourceEntry(it.key, it.value) })
        prefs.edit().putString("preferredSources", arr.toString()).apply()
    }

    internal fun withLibraryCover(song: MusicTrack): MusicTrack {
        val cover = libraryMetadata[sourceKey(song)]?.cover.orEmpty()
        return if (cover.isEmpty() || cover == song.cover) song else song.copy(cover = cover)
    }

    internal fun libraryLyricSource(song: MusicTrack): MusicTrack? =
        libraryMetadata[sourceKey(song)]?.lyricSource

    internal fun libraryAudioSource(song: MusicTrack): MusicTrack? =
        libraryMetadata[sourceKey(song)]?.audioSource?.let { preferredFor(song) }

    private fun loadLibraryMetadata(): Map<String, LibraryMetadata> = runCatching {
        val root = JSONObject(stringPreference("libraryMetadata", "{}"))
        root.keys().asSequence().mapNotNull { key ->
            val entry = root.optJSONObject(key) ?: return@mapNotNull null
            key to LibraryMetadata(entry.optString("cover").takeIf(SafeNet::validHttps).orEmpty(),
                entry.optJSONObject("lyrics")?.let(MusicTrack::fromJson)?.copy(playableUri = ""),
                entry.optJSONObject("audio")?.let(MusicTrack::fromJson)?.copy(playableUri = ""))
        }.toMap()
    }.getOrDefault(emptyMap())

    internal suspend fun applyLibraryChecks(checks: List<LibraryTrackCheck>, previousPreferred: Map<String, MusicTrack>) = libraryMutationMutex.withLock {
        if (checks.isEmpty() || !libraryMutationAllowed()) return@withLock
        val existing = libraryMetadata
        val (repaired, payload) = withContext(Dispatchers.Default) {
            val updated = existing.toMutableMap()
            for (check in checks) {
                val key = check.song.libraryKey
                val previous = updated[key]
                val cover = check.cover.ifBlank { previous?.cover.orEmpty() }
                val lyricSource = if (check.lyrics.lines.isNotEmpty()) check.lyrics.alternate else previous?.lyricSource
                val audioSource = if (check.playable == null) previous?.audioSource
                    else check.playable.takeUnless { it.sameSong(check.song) }?.copy(playableUri = "")
                if (cover.isEmpty() && lyricSource == null && audioSource == null) updated.remove(key)
                else updated[key] = LibraryMetadata(cover, lyricSource, audioSource)
            }
            updated to JSONObject().apply {
                for ((key, repair) in updated) put(key, JSONObject().apply {
                    put("cover", repair.cover)
                    repair.lyricSource?.let { put("lyrics", it.copy(playableUri = "").toJson()) }
                    repair.audioSource?.let { put("audio", it.toJson()) }
                })
            }.toString()
        }
        val rechecked = checks.asSequence().filter { it.playable != null }.map { it.song.libraryKey }.toSet()
        val remainingPreferred = preferredSources.filter { (key, value) ->
            key !in rechecked || previousPreferred[key] != value
        }
        val editor = prefs.edit().putString("libraryMetadata", payload)
        if (remainingPreferred.size != preferredSources.size) {
            editor.putString("preferredSources", BackupCodec.preferredJson(remainingPreferred.map {
                PreferredSourceEntry(it.key, it.value)
            }).toString())
            preferredSources.keys.retainAll(remainingPreferred.keys)
        }
        editor.apply()
        libraryMetadata = repaired
    }

    internal suspend fun localPlaylistSnapshots(): List<LocalPlaylistSnapshot> =
        withContext(Dispatchers.IO) { localStore.snapshots() }

    /** Compare each affected list with the scan snapshot before applying an approved merge. */
    internal suspend fun mergeLibraryDuplicates(scan: LibraryScan): Int = libraryMutationMutex.withLock {
        check(libraryMutationAllowed()) { "音乐库正在恢复" }
        val replacements = buildMap {
            for (group in scan.duplicates) {
                val checked = group.keep
                val source = requireNotNull(checked.playable)
                val original = source.takeUnless { it.sameSong(checked.song) } ?: checked.song
                val keep = withLibraryCover(original).copy(playableUri = "",
                    cover = checked.cover.ifBlank { original.cover })
                group.tracks.filterNot { it.sameSong(keep) }.forEach { put(it.libraryKey, keep) }
            }
        }
        var skipped = withContext(Dispatchers.IO) { localStore.mergeDuplicates(scan.local, replacements) }
        val editor = prefs.edit()
        fun merge(key: String, list: androidx.compose.runtime.snapshots.SnapshotStateList<MusicTrack>,
                  expected: List<MusicTrack>) {
            if (expected.none { it.libraryKey in replacements }) return
            if (list.toList() != expected) {
                skipped++
                return
            }
            val songs = expected.map { replacements[it.libraryKey] ?: it }.distinctBy { it.libraryKey }
            editor.putString(key, JSONArray().apply { songs.forEach { put(it.toJson()) } }.toString())
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                list.clear()
                list.addAll(songs)
            }
        }
        merge("favorites", favorites, scan.favorites)
        merge("recent", recent, scan.recent)
        editor.apply()
        skipped
    }

    internal suspend fun localSongs(collection: MusicCollection): List<MusicTrack> =
        withContext(Dispatchers.IO) { localStore.songs(collection.id) }

    internal suspend fun createLocalPlaylist(name: String, songs: List<MusicTrack>, platform: Platform): MusicCollection {
        val collection = MusicCollection("local-${java.util.UUID.randomUUID()}", name.trim().take(80).ifBlank { "本地歌单" },
            platform, CollectionKind.PLAYLIST, songs.firstOrNull()?.cover.orEmpty(), "本地歌单 · 歌曲信息快照")
        saveLocalPlaylist(collection, songs)
        return collection
    }

    internal suspend fun saveLocalPlaylist(collection: MusicCollection, songs: List<MusicTrack>): Unit = libraryMutationMutex.withLock {
        check(libraryMutationAllowed()) { "音乐库正在恢复" }
        withContext(Dispatchers.IO) {
            require(songs.size <= 10_000) { "本地歌单最多保存 10000 首，请分批导入" }
            val oldKeys=localStore.songs(collection.id).map { it.libraryKey }.toSet()
            localStore.save(collection, songs)
            val editor=prefs.edit()
            val now=System.currentTimeMillis()
            val newKeys=songs.map { it.libraryKey }.toSet()
            (oldKeys-newKeys).forEach { editor.remove("added:${collection.sortPreferenceKey}:$it") }
            (newKeys-oldKeys).forEach { editor.putLong("added:${collection.sortPreferenceKey}:$it",now) }
            editor.apply()
            // Bulk import is metadata-only: visible rows load remaining artwork lazily.
            ArtworkCache.warm(sequenceOf(collection.cover) + songs.asSequence().take(32).map(MusicTrack::cover), priority = true)
        }
        val index = localPlaylists.indexOfFirst { it.id == collection.id }
        if (index < 0) localPlaylists.add(0, collection) else localPlaylists[index] = collection
    }

    internal suspend fun appendToLocalPlaylist(collection: MusicCollection, song: MusicTrack): Boolean = libraryMutationMutex.withLock {
        check(libraryMutationAllowed()) { "音乐库正在恢复" }
        check(localPlaylists.any { it.id == collection.id }) { "歌单已删除" }
        withContext(Dispatchers.IO) {
            val existing = localStore.songs(collection.id)
            if (existing.any { it.sameSong(song) }) return@withContext false
            require(existing.size < 10_000) { "歌单已达上限" }
            val stable = PlaybackRecoveryFiles.stable(song)
            val clean = if (stable.playableUri.startsWith("content://") || stable.playableUri.startsWith("file://")) stable else stable.copy(playableUri = "")
            localStore.save(collection, existing + clean)
            prefs.edit().putLong("added:${collection.sortPreferenceKey}:${song.libraryKey}", System.currentTimeMillis()).apply()
            true
        }.also { if (it) globalBackup.markDirty() }
    }

    internal suspend fun deleteLocalPlaylist(collection: MusicCollection): Unit = libraryMutationMutex.withLock {
        check(libraryMutationAllowed()) { "音乐库正在恢复" }
        withContext(Dispatchers.IO) { localStore.delete(collection.id) }
        localPlaylists.removeAll { it.id == collection.id }
        Unit
    }

    fun saveImportedPlaylist(collection: MusicCollection) {
        if (!libraryMutationAllowed()) return
        importedPlaylists.removeAll { it.id == collection.id && it.platform == collection.platform && it.kind == collection.kind }
        importedPlaylists.add(0, collection)
        persistCollections()
        ArtworkCache.warm(sequenceOf(collection.cover), priority = true)
    }

    fun isCollectionSaved(collection: MusicCollection): Boolean = SavedCollectionKey(collection.platform, collection.kind, collection.id) in savedCollectionKeys

    fun renameSavedCollection(collection: MusicCollection, name: String): Boolean {
        if (!libraryMutationAllowed()) return false
        val clean = name.trim().take(80)
        if (clean.isBlank()) return false
        val index = importedPlaylists.indexOfFirst {
            it.id == collection.id && it.platform == collection.platform && it.kind == collection.kind
        }
        if (index < 0) return false
        importedPlaylists[index] = importedPlaylists[index].copy(name = clean)
        persistCollections()
        return true
    }

    fun deleteImportedPlaylist(collection: MusicCollection) {
        if (!libraryMutationAllowed()) return
        importedPlaylists.removeAll { it.id == collection.id && it.platform == collection.platform && it.kind == collection.kind }
        persistCollections()
    }

    private fun loadCollections(): List<MusicCollection> = try {
        val arr = JSONArray(prefs.getString("importedPlaylists", "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { index ->
            val j = arr.optJSONObject(index) ?: return@mapNotNull null
            val platform = Platform.entries.firstOrNull { it.key == j.optString("platform") }
                ?: return@mapNotNull null
            val id = j.optString("id").takeIf {
                it.matches(Regex("[a-zA-Z0-9_-]{1,96}")) || (platform == Platform.KUGOU && PlaylistLinks.isMixedId(it))
            }
                ?: return@mapNotNull null
            val kind = runCatching { CollectionKind.valueOf(j.optString("kind", CollectionKind.PLAYLIST.name)) }
                .getOrDefault(CollectionKind.PLAYLIST)
            MusicCollection(id, j.optString("name").ifBlank { "已保存歌单 $id" },
                platform, kind, j.optString("cover"), j.optString("subtitle"), j.nonnegativeCount("playCount"))
        }
    } catch (_: Exception) { emptyList() }

    private fun persistCollections() {
        val arr = JSONArray()
        importedPlaylists.forEach { collection ->
            arr.put(JSONObject().put("id", collection.id).put("name", collection.name)
                .put("kind", collection.kind.name)
                .put("platform", collection.platform.key).put("cover", collection.cover)
                .put("subtitle", collection.subtitle).put("playCount", collection.playCount ?: JSONObject.NULL))
        }
        prefs.edit().putString("importedPlaylists", arr.toString()).apply()
    }

    // These are page choices, not ephemeral Compose saved-state entries. They survive
    // removal from navigation composition and process recreation.
    internal fun minePlaylistPlatform(): String =
        stringPreference("minePlaylistPlatform", "all").takeIf {
            it == "all" || Platform.entries.any { p -> p.key == it }
        } ?: "all"
    internal fun saveMinePlaylistPlatform(value: String) {
        prefs.edit().putString("minePlaylistPlatform", value).apply()
    }
    internal fun brushChoice(key: String, default: String): String =
        stringPreference("brushChoice_$key", default)
    internal fun saveBrushChoice(key: String, value: String) {
        prefs.edit().putString("brushChoice_$key", value).apply()
    }
    internal fun brushCollection(): MusicCollection? = runCatching {
        val data = JSONObject(brushChoice("collection", ""))
        val platform = Platform.entries.first { it.key == data.getString("platform") }
        MusicCollection(data.getString("id"), data.getString("name"), platform,
            CollectionKind.valueOf(data.getString("kind")), data.optString("cover"),
            data.optString("subtitle"), data.nonnegativeCount("playCount")).takeIf { it.id.isNotBlank() }
    }.getOrNull()
    internal fun saveBrushCollection(item: MusicCollection?) {
        saveBrushChoice("collection", item?.let {
            JSONObject().put("id", it.id).put("name", it.name)
                .put("platform", it.platform.key).put("kind", it.kind.name)
                .put("cover", it.cover).put("subtitle", it.subtitle).put("playCount", it.playCount ?: JSONObject.NULL).toString()
        }.orEmpty())
    }
    // Only memory, never store account credentials or private recommendation lists on disk.
    internal val brushFeedMemory = BrushFeedMemory()

    internal fun mineSectionExpanded(section: String, default: Boolean = false): Boolean =
        boolPreference("mineExpanded_$section", default)

    internal fun saveMineSectionExpanded(section: String, expanded: Boolean) {
        prefs.edit().putBoolean("mineExpanded_$section", expanded).apply()
    }

    fun playMode(): PlaybackMode = PlaybackMode.entries.firstOrNull {
        it.name == stringPreference("playbackMode", "ORDER")
    } ?: PlaybackMode.ORDER

    fun savePlayMode(mode: PlaybackMode) {
        prefs.edit().putString("playbackMode", mode.name).apply()
    }

    // LX Backup/actions.ts: export app-owned lists as a typed, versioned JSON document.
    // Temporary streaming URLs, script URLs, device permissions and credentials are excluded.
    fun exportBackup(): String = BackupCodec.encode(favorites.toList(), recent.toList(),
        importedPlaylists.toList(), searches.toList(), statistics.records(),
        preferredSources.map { PreferredSourceEntry(it.key, it.value) }, localStore.snapshots(),
        BackupPersonalization.capture(prefs, lyricOffsetPrefs))

    internal fun backupRevision(): Long = localStore.backupRevision()

    internal suspend fun exportGlobalBackup(): String = libraryMutationMutex.withLock {
        // Compose state is read only from its owning dispatcher. SQLite and JSON
        // work stay off-main, and no account or transient media URLs are exported.
        val lists = withContext(Dispatchers.Main.immediate) {
            LibraryBackup(favorites.toList(), recent.toList(), importedPlaylists.toList(), searches.toList(),
                preferredSources = preferredSources.map { PreferredSourceEntry(it.key, it.value) }.sortedBy { it.originalKey })
        }
        withContext(Dispatchers.IO) {
            BackupCodec.encode(lists.favorites, lists.recent, lists.playlists, lists.searches,
                statistics.backupRecords(), lists.preferredSources, localStore.snapshots(),
                BackupPersonalization.capture(prefs, lyricOffsetPrefs))
        }
    }

    /** Transactional restore: never mutate visible state until the entire file validates and saves. */
    suspend fun restoreBackup(backup: LibraryBackup) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main.immediate) {
        libraryMutationMutex.withLock {
            check(dataLoaded && !backupRestoring) { "音乐库正在加载或恢复" }
            backupRestoring = true
            try {
                val restoreHistory = backup.personalization?.preferences?.get("searchHistory") as? Boolean
                val safeSearches = if (restoreHistory ?: settings.searchHistory) backup.searches else emptyList()
                withContext(Dispatchers.IO) {
                    val editor = prefs.edit()
                        .putString("favorites", BackupCodec.tracksJson(backup.favorites).toString())
                        .putString("recent", BackupCodec.tracksJson(backup.recent).toString())
                        .putString("importedPlaylists", BackupCodec.collectionsJson(backup.playlists).toString())
                        .putString("searches", JSONArray(safeSearches).toString())
                    if (backup.preferredIncluded) editor.putString("preferredSources",
                        BackupCodec.preferredJson(backup.preferredSources).toString())
                    backup.personalization?.let { BackupPersonalization.applyPreferences(prefs, editor, it) }
                    fun persist() {
                        if (backup.statsIncluded) statistics.restore(backup.statistics) { editor.commit() }
                        else check(editor.commit()) { "保存备份失败，未更新界面" }
                    }
                    if (backup.localIncluded) localStore.replaceAll(backup.localPlaylists) { persist() } else persist()
                    backup.personalization?.let { BackupPersonalization.restoreOffsets(lyricOffsetPrefs, it) }
                }
                if (backup.personalization != null) {
                    // Reapply validated settings through the existing runtime hooks and compatibility guards.
                    updateSettings(readSettings())
                    downloadSettingsState.value = readDownloadSettings()
                    lyricOffsetRevision++
                    MusicRuntime.player(appContext).setMode(playMode())
                }
                androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                    favorites.clear(); favorites.addAll(backup.favorites)
                    recent.clear(); recent.addAll(backup.recent)
                    importedPlaylists.clear(); importedPlaylists.addAll(backup.playlists)
                    if (backup.localIncluded) {
                        localPlaylists.clear()
                        localPlaylists.addAll(backup.localPlaylists.map { it.collection })
                    }
                    searches.clear(); searches.addAll(safeSearches)
                    if (backup.preferredIncluded) {
                        preferredSources.clear()
                        backup.preferredSources.forEach { preferredSources[it.originalKey] = it.track }
                    }
                }
            } finally {
                backupRestoring = false
                globalBackup.markDirty()
            }
        }
    }

    internal fun savedPosition(song: MusicTrack): Int {
        if (!settings.rememberProgress) return 0
        val key = sourceKey(song)
        return if (stringPreference("lastSessionTrack", "") == key ||
            (stringPreference("lastSessionTrack", "").isEmpty() &&
                song.playableUri.isNotBlank() && stringPreference("lastSessionUri", "") == song.playableUri))
            intPreference("lastSessionPosition", 0) else 0
    }

    internal fun saveExitProgress(song: MusicTrack?, position: Int) {
        val editor = prefs.edit().remove("lastSessionUri")
        if (settings.rememberProgress && song != null) editor
            .putString("lastSessionTrack", sourceKey(song)).putInt("lastSessionPosition", position.coerceAtLeast(0))
        else editor.remove("lastSessionTrack").remove("lastSessionPosition")
        editor.apply()
    }

    // [PERF-P0-3] Called only from AudioPlayer's debounced IO worker (or its final teardown
    // flush), never from a media callback on the main thread. The full-field format is kept
    // so restoreLastTrack() can rebuild every queued song, including per-source metadata.
    internal fun savePlaybackQueue(items: List<MusicTrack>, current: MusicTrack?,
                                   history: List<MusicTrack>, pending: List<MusicTrack>) {
        fun stable(song: MusicTrack) = if (song.playableUri.startsWith("content://")) song else song.copy(playableUri = "")
        fun array(songs: List<MusicTrack>) = JSONArray().apply { songs.take(10_000).forEach { put(stable(it).toJson()) } }
        prefs.edit().putString("sessionQueue", array(items).toString())
            .putString("sessionQueueCurrent", current?.let { stable(it).toJson().toString() }.orEmpty())
            .putString("sessionShuffleHistory", array(history.takeLast(500)).toString())
            .putString("sessionShufflePending", array(pending).toString()).apply()
    }

    internal fun restoredQueue() = loadTracks("sessionQueue")
    internal fun restoredShuffleHistory() = loadTracks("sessionShuffleHistory")
    internal fun restoredShufflePending() = loadTracks("sessionShufflePending")
    internal fun restoredQueueCurrent(): MusicTrack? = runCatching {
        MusicTrack.fromJson(JSONObject(stringPreference("sessionQueueCurrent", "")))
    }.getOrNull()

    fun forgetExitProgress() {
        prefs.edit().remove("lastSessionUri").remove("lastSessionTrack").remove("lastSessionPosition").apply()
    }
    private fun loadTracks(key: String): List<MusicTrack> = try {
        val arr = JSONArray(prefs.getString(key, "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(MusicTrack::fromJson) }
    } catch (_: Exception) { emptyList() }

    private fun loadStrings(key: String): List<String> = try {
        val arr = JSONArray(prefs.getString(key, "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
    } catch (_: Exception) { emptyList() }

    private fun saveTracks(key: String, tracks: List<MusicTrack>) {
        val arr = JSONArray()
        tracks.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(key, arr.toString()).apply()
    }
    private fun saveStrings(key: String, items: List<String>) {
        val arr = JSONArray()
        items.forEach(arr::put)
        prefs.edit().putString(key, arr.toString()).apply()
    }
}
