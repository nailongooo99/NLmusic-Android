package com.apple.android.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
        "https://music.migu.cn/");
}

enum class SortType(val label: String) { RECOMMEND("推荐"), HOT("最热"), NEW("最新"), COLLECT("热藏"), RISE("飙升") }
enum class SearchKind(val label: String) { MUSIC("音乐"), PLAYLIST("歌单") }
enum class PlaybackMode(val label: String, val symbol: String) {
    ORDER("顺序播放", "list.number"),
    SHUFFLE("随机播放", "shuffle"),
    REPEAT_ALL("列表循环", "repeat"),
    REPEAT_ONE("单曲循环", "repeat.1")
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
}

enum class CollectionKind { BOARD, PLAYLIST }

data class MusicCollection(
    val id: String,
    val name: String,
    val platform: Platform,
    val kind: CollectionKind,
    val cover: String = "",
    val subtitle: String = ""
) {
    val officialUrl: String get() = when (kind) {
        CollectionKind.BOARD -> when (platform) {
            Platform.QQ -> "https://y.qq.com/n/ryqq/toplist/$id"
            Platform.NETEASE -> "https://music.163.com/#/discover/toplist?id=$id"
            Platform.KUGOU -> "https://www.kugou.com/yy/rank/home/1-$id.html"
            Platform.KUWO -> "https://www.kuwo.cn/rankList"
            Platform.MIGU -> "https://music.migu.cn/v3/music/top/"
        }
        CollectionKind.PLAYLIST -> when (platform) {
            Platform.QQ -> "https://y.qq.com/n/ryqq/playlist/$id"
            Platform.NETEASE -> "https://music.163.com/#/playlist?id=$id"
            Platform.KUGOU -> "https://www.kugou.com/yy/special/single/$id.html"
            Platform.KUWO -> "https://www.kuwo.cn/playlist_detail/$id"
            Platform.MIGU -> "https://music.migu.cn/v3/music/playlist/$id"
        }
    }
}

data class MusicTrack(
    val id: String, val title: String, val artist: String, val platform: Platform,
    val cover: String = "", val playableUri: String = "", val duration: Long = 0L,
    val extra: String = ""
) {
    fun toJson() = JSONObject().put("id", id).put("title", title).put("artist", artist)
        .put("platform", platform.key).put("cover", cover)
        .put("playableUri", playableUri).put("duration", duration).put("extra", extra)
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
    val locked: Boolean = false,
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
)

data class Preferences(
    val theme: String = "跟随系统",
    val columns: Int = 3,
    val liquidGlassEnabled: Boolean = false,
    val launchAnimation: String = "系统简洁",
    val rememberProgress: Boolean = true,
    val simultaneousPlayback: Boolean = true,
    val lyricTranslation: Boolean = true,
    val lyricRomanization: Boolean = true,
    val bluetoothFullLyrics: Boolean = false,
    val desktop: DesktopLyricPreferences = DesktopLyricPreferences(),
    val quality: String = "FLAC",
    val hotSearch: Boolean = true,
    val searchHistory: Boolean = true,
    val uiScalePercent: Int = 100
)

/** Only app-owned preferences and track metadata are saved; cloud scripts never go into UI state. */
class UserData(context: Context) {
    private val appContext = context.applicationContext
    val statistics = ListeningStatistics(appContext)
    private val prefs = context.applicationContext.getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
    private val loadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
        // Previous builds defaulted to a shader-backed custom splash with a zero-radius
        // first-frame bug. Disable it ONCE for new and existing installations. Users can
        // opt back in explicitly from Settings after verifying stable operation.
        if (!boolPreference("launch_animation_safety_v2_migrated", false)) {
            runCatching {
                prefs.edit().putString("launchAnimation", "系统简洁")
                    .putBoolean("launch_animation_safety_v2_migrated", true).commit()
            }
            return "系统简洁" // Remain safe even when preferences are read-only.
        }
        return stringPreference("launchAnimation", "系统简洁")
            .takeIf { it in setOf("Nailong Music", "系统简洁") } ?: "系统简洁"
    }

    var settings by mutableStateOf(
        Preferences(
            theme = stringPreference("theme", "跟随系统"),
            columns = intPreference("columns", 3).coerceIn(2, 4),
            liquidGlassEnabled = safeGlassPreference(),
            launchAnimation = safeLaunchAnimationPreference(),
            rememberProgress = boolPreference("rememberProgress", true),
            simultaneousPlayback = boolPreference("simultaneousPlayback", true),
            lyricTranslation = boolPreference("lyricTranslation", true),
            lyricRomanization = boolPreference("lyricRomanization", true),
            bluetoothFullLyrics = boolPreference("bluetoothFullLyrics", false),
            desktop = DesktopLyricPreferences(
                enabled = boolPreference("desktopLyric.enabled", false),
                locked = boolPreference("desktopLyric.locked", false),
                animate = boolPreference("desktopLyric.animate", true),
                singleLine = boolPreference("desktopLyric.singleLine", false),
                color = stringPreference("desktopLyric.color", "#07C556"),
                fontSize = intPreference("desktopLyric.fontSize", 80).coerceIn(70, 240),
                widthPercent = intPreference("desktopLyric.width", 100).coerceIn(30, 100),
                maxLines = intPreference("desktopLyric.maxLines", 2).coerceIn(1, 5),
                opacityPercent = intPreference("desktopLyric.opacity", 100).coerceIn(10, 100),
                horizontal = stringPreference("desktopLyric.horizontal", "center"),
                vertical = stringPreference("desktopLyric.vertical", "top"),
                offsetX = intPreference("desktopLyric.offsetX", 0),
                offsetY = intPreference("desktopLyric.offsetY", 90),
            ),
            quality = stringPreference("quality", "FLAC"),
            hotSearch = boolPreference("hotSearch", true),
            searchHistory = boolPreference("searchHistory", true),
            uiScalePercent = intPreference("uiScalePercent", 100).coerceIn(60, 120),
        )
    )
        private set
    val favorites = mutableStateListOf<MusicTrack>()
    val recent = mutableStateListOf<MusicTrack>()
    val searches = mutableStateListOf<String>()
    val customScriptUrls = mutableStateListOf<String>()
    val importedPlaylists = mutableStateListOf<MusicCollection>()
    val preferredSources = mutableStateMapOf<String, MusicTrack>()

    init {
        // Large preference JSON is decoded away from the first Compose frame. Publish each
        // collection in one state-list transaction so startup does not recompose per item.
        loadScope.launch {
            val loadedFavorites = loadTracks("favorites")
            val loadedRecent = loadTracks("recent")
            val loadedSearches = loadStrings("searches")
            val loadedSources = loadStrings("userSources")
            val loadedCollections = loadCollections()
            val loadedPreferred = loadPreferredSources()
            withContext(Dispatchers.Main.immediate) {
                favorites.addAll(loadedFavorites)
                recent.addAll(loadedRecent)
                searches.addAll(loadedSearches)
                customScriptUrls.addAll(loadedSources)
                importedPlaylists.addAll(loadedCollections)
                loadedPreferred.forEach { preferredSources[it.originalKey] = it.track }
                dataLoaded = true
            }
        }
    }

    fun updateSettings(next: Preferences, retryGlass: Boolean = false) {
        val previous = settings
        val editor = prefs.edit()
            .putString("theme", next.theme)
            .putInt("columns", next.columns)
            .putBoolean("liquidGlassEnabled", next.liquidGlassEnabled)
            .putString("launchAnimation", next.launchAnimation)
            .putBoolean("rememberProgress", next.rememberProgress)
            .putBoolean("simultaneousPlayback", next.simultaneousPlayback)
            .putBoolean("lyricTranslation", next.lyricTranslation)
            .putBoolean("lyricRomanization", next.lyricRomanization)
            .putBoolean("bluetoothFullLyrics", next.bluetoothFullLyrics)
            .putBoolean("desktopLyric.enabled", next.desktop.enabled)
            .putBoolean("desktopLyric.locked", next.desktop.locked)
            .putBoolean("desktopLyric.animate", next.desktop.animate)
            .putBoolean("desktopLyric.singleLine", next.desktop.singleLine)
            .putString("desktopLyric.color", next.desktop.color)
            .putInt("desktopLyric.fontSize", next.desktop.fontSize.coerceIn(70, 240))
            .putInt("desktopLyric.width", next.desktop.widthPercent.coerceIn(30, 100))
            .putInt("desktopLyric.maxLines", next.desktop.maxLines.coerceIn(1, 5))
            .putInt("desktopLyric.opacity", next.desktop.opacityPercent.coerceIn(10, 100))
            .putString("desktopLyric.horizontal", next.desktop.horizontal)
            .putString("desktopLyric.vertical", next.desktop.vertical)
            .putInt("desktopLyric.offsetX", next.desktop.offsetX)
            .putInt("desktopLyric.offsetY", next.desktop.offsetY)
            .putString("quality", next.quality)
            .putBoolean("hotSearch", next.hotSearch)
            .putBoolean("searchHistory", next.searchHistory)
            .putInt("uiScalePercent", next.uiScalePercent.coerceIn(60, 120))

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
        settings = next
        if (retryingGlass) {
            MusicRuntime.glassCompatibilityFallback = false
            MusicRuntime.glassStartupReady = true
        } else if (!next.liquidGlassEnabled) {
            MusicRuntime.glassStartupReady = false
            MusicRuntime.glassCompatibilityFallback = false
        }
        if (previous.desktop != next.desktop) MusicRuntime.desktopLyrics(appContext).applySettings(next.desktop)
        if (previous.simultaneousPlayback != next.simultaneousPlayback)
            MusicRuntime.onAudioFocusPreferenceChanged()
        if (previous.bluetoothFullLyrics != next.bluetoothFullLyrics)
            MediaPlaybackService.notifyPlayerChanged()
        if (!next.searchHistory) {
            searches.clear()
            saveStrings("searches", searches)
        }
    }

    fun addFavorite(song: MusicTrack) {
        val existing = favorites.indexOfFirst { it.id == song.id && it.platform == song.platform }
        if (existing >= 0) favorites.removeAt(existing) else favorites.add(0, song)
        saveTracks("favorites", favorites)
    }

    fun isFavorite(song: MusicTrack) = favorites.any { it.id == song.id && it.platform == song.platform }

    fun removeFavorite(song: MusicTrack) {
        favorites.removeAll { it.id == song.id && it.platform == song.platform }
        saveTracks("favorites", favorites)
    }

    fun addRecent(song: MusicTrack) {
        recent.removeAll { it.id == song.id && it.platform == song.platform }
        recent.add(0, song)
        while (recent.size > 100) recent.removeAt(recent.lastIndex)
        saveTracks("recent", recent)
    }

    fun removeRecent(song: MusicTrack) {
        recent.removeAll { it.id == song.id && it.platform == song.platform }
        saveTracks("recent", recent)
    }

    fun recordSearch(text: String) {
        val value = text.trim().take(80)
        if (!settings.searchHistory || value.isBlank()) return
        searches.remove(value)
        searches.add(0, value)
        while (searches.size > 30) searches.removeAt(searches.lastIndex)
        saveStrings("searches", searches)
    }

    fun clearSearches() { searches.clear(); saveStrings("searches", searches) }

    fun addCustomScript(url: String): Boolean {
        if (!RemoteSources.isValidJsUrl(url) || customScriptUrls.contains(url)) return false
        customScriptUrls.add(url)
        saveStrings("userSources", customScriptUrls)
        return true
    }
    fun deleteCustomScript(url: String) {
        customScriptUrls.remove(url)
        saveStrings("userSources", customScriptUrls)
    }

    private fun sourceKey(song: MusicTrack) = "${song.platform.key}:${song.id}"

    fun preferredFor(song: MusicTrack): MusicTrack? {
        val stored = preferredSources[sourceKey(song)] ?: return null
        // Original provider metadata often differs in punctuation/spacing. The key already
        // binds this verified alternative to the exact original provider + song ID.
        if (song.playableUri.startsWith("content://") || stored.platform == song.platform) return null
        return stored.copy(playableUri = "")
    }

    /** Successful cross-platform recovery only; this is restorable user data, not evictable cache. */
    fun rememberPreferredSource(original: MusicTrack, alternative: MusicTrack) {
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
            if (!key.matches(Regex("(tx|wy|kg|kw|mg):[^\\s]{1,2048}")) || track.id.isBlank() ||
                track.title.isBlank() || track.artist.isBlank()) null
            else PreferredSourceEntry(key, track.copy(playableUri = ""))
        }
    }.getOrDefault(emptyList())

    private fun persistPreferredSources() {
        val arr = BackupCodec.preferredJson(preferredSources.map { PreferredSourceEntry(it.key, it.value) })
        prefs.edit().putString("preferredSources", arr.toString()).apply()
    }

    fun saveImportedPlaylist(collection: MusicCollection) {
        importedPlaylists.removeAll { it.id == collection.id && it.platform == collection.platform }
        importedPlaylists.add(0, collection)
        persistCollections()
    }

    fun isCollectionSaved(collection: MusicCollection): Boolean = importedPlaylists.any {
        it.id == collection.id && it.platform == collection.platform && it.kind == collection.kind
    }

    fun renameSavedCollection(collection: MusicCollection, name: String): Boolean {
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
        importedPlaylists.removeAll { it.id == collection.id && it.platform == collection.platform }
        persistCollections()
    }

    private fun loadCollections(): List<MusicCollection> = try {
        val arr = JSONArray(prefs.getString("importedPlaylists", "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { index ->
            val j = arr.optJSONObject(index) ?: return@mapNotNull null
            val platform = Platform.entries.firstOrNull { it.key == j.optString("platform") }
                ?: return@mapNotNull null
            val id = j.optString("id").takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,96}")) }
                ?: return@mapNotNull null
            val kind = runCatching { CollectionKind.valueOf(j.optString("kind", CollectionKind.PLAYLIST.name)) }
                .getOrDefault(CollectionKind.PLAYLIST)
            MusicCollection(id, j.optString("name").ifBlank { "已保存歌单 $id" },
                platform, kind, j.optString("cover"), j.optString("subtitle"))
        }
    } catch (_: Exception) { emptyList() }

    private fun persistCollections() {
        val arr = JSONArray()
        importedPlaylists.forEach { collection ->
            arr.put(JSONObject().put("id", collection.id).put("name", collection.name)
                .put("kind", collection.kind.name)
                .put("platform", collection.platform.key).put("cover", collection.cover)
                .put("subtitle", collection.subtitle))
        }
        prefs.edit().putString("importedPlaylists", arr.toString()).apply()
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
        preferredSources.map { PreferredSourceEntry(it.key, it.value) })

    /** Transactional restore: never mutate visible state until the entire file validates and saves. */
    suspend fun restoreBackup(backup: LibraryBackup) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        val safeSearches = if (settings.searchHistory) backup.searches else emptyList()
        val editor = prefs.edit()
            .putString("favorites", BackupCodec.tracksJson(backup.favorites).toString())
            .putString("recent", BackupCodec.tracksJson(backup.recent).toString())
            .putString("importedPlaylists", BackupCodec.collectionsJson(backup.playlists).toString())
            .putString("searches", JSONArray(safeSearches).toString())
        if (backup.preferredIncluded) editor.putString("preferredSources",
            BackupCodec.preferredJson(backup.preferredSources).toString())
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (backup.statsIncluded) statistics.restore(backup.statistics) { editor.commit() }
            else check(editor.commit()) { "保存备份失败，未更新界面" }
        }
        favorites.clear(); favorites.addAll(backup.favorites)
        recent.clear(); recent.addAll(backup.recent)
        importedPlaylists.clear(); importedPlaylists.addAll(backup.playlists)
        searches.clear(); searches.addAll(safeSearches)
        if (backup.preferredIncluded) {
            preferredSources.clear()
            backup.preferredSources.forEach { preferredSources[it.originalKey] = it.track }
        }
    }

    fun savedPosition(uri: String) = if (settings.rememberProgress && uri.isNotBlank() &&
        stringPreference("lastSessionUri", "") == uri) intPreference("lastSessionPosition", 0)
    else 0

    fun saveExitProgress(uri: String, position: Int) {
        val editor = prefs.edit()
        if (settings.rememberProgress && uri.isNotBlank()) editor
            .putString("lastSessionUri", uri).putInt("lastSessionPosition", position.coerceAtLeast(0))
        else editor.remove("lastSessionUri").remove("lastSessionPosition")
        editor.apply()
    }

    fun forgetExitProgress() {
        prefs.edit().remove("lastSessionUri").remove("lastSessionPosition").apply()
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
