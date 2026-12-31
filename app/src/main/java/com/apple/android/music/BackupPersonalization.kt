package com.apple.android.music

import android.content.SharedPreferences
import org.json.JSONObject

/** v5 portable user choices. Credentials, provider URLs, Android grants and safety markers are excluded. */
data class PersonalizationBackup(val preferences: Map<String, Any>, val lyricOffsets: Map<String, Any>)

internal object BackupPersonalization {
    private val exact = mapOf(
        "allowPreviewPlayback" to "Boolean",
        "analyticsEnabled" to "Boolean",
        "autoSelectCurrentService" to "Boolean",
        "bluetoothFullLyrics" to "Boolean",
        "lyricPush.protocol" to "String",
        "lyricPush.colorOs" to "Boolean",
        "lyricPush.translation" to "Boolean",
        "lyricPush.romanization" to "Boolean",
        "lyricPush.preferTranslation" to "Boolean",
        "lyricPush.xiaomiIsland" to "Boolean",
        "lyricPush.colorOsLockscreen" to "Boolean",
        "lyricPush.islandSettings" to "String",
        "columns" to "Int",
        "couiBlurEnabled" to "Boolean",
        "customAccent" to "String",
        "defaultSearchAllPlatforms" to "Boolean",
        "lastSearchPlatformKey" to "String",
        "lastSearchAllPlatforms" to "Boolean",
        "desktopLyric.animate" to "Boolean",
        "desktopLyric.color" to "String",
        "desktopLyric.enabled" to "Boolean",
        "desktopLyric.fontSize" to "Int",
        "desktopLyric.horizontal" to "String",
        "desktopLyric.locked" to "Boolean",
        "desktopLyric.maxLines" to "Int",
        "desktopLyric.offsetX" to "Int",
        "desktopLyric.offsetY" to "Int",
        "desktopLyric.opacity" to "Int",
        "desktopLyric.singleLine" to "Boolean",
        "desktopLyric.wrapMode" to "String",
        "desktopLyric.unplayedColor" to "String",
        "desktopLyric.vertical" to "String",
        "desktopLyric.width" to "Int",
        "download.allowLowerQuality" to "Boolean",
        "download.enhanced" to "Boolean",
        "download.lyrics" to "Boolean",
        "download.path" to "String",
        "download.picture" to "Boolean",
        "download.quality" to "String",
        "download.romanization" to "Boolean",
        "download.tags" to "Boolean",
        "download.template" to "String",
        "download.translation" to "Boolean",
        "floatingBarLabelMode" to "String",
        "glassChromaticAberration" to "Boolean",
        "glassClarityLevel" to "Int",
        "homeGrid" to "Boolean",
        "hotSearch" to "Boolean",
        "immersiveChorus" to "Boolean",
        "immersiveHighContrast" to "Boolean",
        "immersiveMotion" to "Boolean",
        "immersivePalette" to "Boolean",
        "immersiveRemaining" to "Boolean",
        "immersiveSeekGlow" to "Boolean",
        "immersiveThreeLines" to "Boolean",
        "keepPlayerScreenOn" to "Boolean",
        "launchAnimation" to "String",
        "liquidGlassEnabled" to "Boolean",
        "listenSaveEnabled" to "Boolean",
        "listenSaveLimitGb" to "Int",
        "lyricRomanization" to "Boolean",
        "lyricSource" to "String",
        "lyricTranslation" to "Boolean",
        "minePlaylistPlatform" to "String",
        "monetEnabled" to "Boolean",
        "monetWallpaper" to "Boolean",
        "musicSource" to "String",
        "pauseOnBluetoothDisconnect" to "Boolean",
        "playbackMode" to "String",
        "playerLyric.animation" to "String",
        "playerLyric.animationColors" to "String",
        "playerLyric.animationIntensity" to "Int",
        "playerLyric.animationSpeed" to "Int",
        "playerLyric.clearBlurWhileBrowsing" to "Boolean",
        "playerLyric.retainMetadataWhenIdle" to "Boolean",
        "playerLyric.coverBackground" to "Boolean",
        "playerLyric.fontSize" to "Int",
        "playerLyric.neverBlur" to "Boolean",
        "playerLyric.playedColor" to "String",
        "playerLyric.publicMetadata" to "Boolean",
        "playerLyric.stageDecoration" to "Boolean",
        "playerLyric.stageSettings" to "String",
        "playerLyric.unplayedColor" to "String",
        "preferHighQuality" to "Boolean",
        "preloadNext" to "Boolean",
        "preloadOnMetered" to "Boolean",
        "quality" to "String",
        "quality.atmos" to "Boolean",
        "quality.cellular" to "String",
        "quality.metered" to "String",
        "quality.other" to "String",
        "quality.wifi" to "String",
        "refreshRateHz" to "Int",
        "rememberProgress" to "Boolean",
        "searchHistory" to "Boolean",
        "simultaneousPlayback" to "Boolean",
        "sourceRunMode" to "String",
        "tapHaptics" to "Boolean",
        "theme" to "String",
        "themeColor" to "String",
        "thirdPartyNetworkProtection" to "Boolean",
        "transitionMode" to "String",
        "uiScalePercent" to "Int",
        "predictiveBack" to "Boolean",
        "conceptPlayer" to "Boolean",
        "transparentBackgroundControls" to "Boolean",
        "uiStyle" to "String"
    )
    private fun preferenceType(key: String): String? = exact[key] ?: when {
        key.startsWith("playlistSort:") && key.length <= 2300 -> "String"
        key.startsWith("brushChoice_") && key.length <= 128 -> "String"
        key.startsWith("mineExpanded_") && key.length <= 128 -> "Boolean"
        else -> null
    }
    fun includesPreference(key: String): Boolean = preferenceType(key) != null
    private fun offsetType(key: String): String? = when {
        key.length > 2300 -> null
        key.startsWith("alias:") || key.startsWith("recording:") -> "String"
        key.startsWith("offset:") || key.matches(Regex("(tx|wy|kg|kw|mg|qs|bili):[^\\s]{1,2048}")) -> "Int"
        else -> null
    }
    private fun valid(key: String, value: Any?, type: String?, offset: Boolean): Any? {
        val checked = when (type) {
            "String" -> (value as? String)?.takeIf { it.length <= 65_536 }
            "Boolean" -> value as? Boolean
            "Int" -> value as? Int
            else -> null
        } ?: return null
        if (!offset) {
            if (key == "desktopLyric.wrapMode") return DesktopLyricWrapPolicy.normalize(checked as? String)
            if (key.startsWith("playlistSort:") && (checked !is String || checked !in PlaylistSort.entries.map { it.name })) return null
            return checked
        }
        if (checked is Int) return checked.takeIf { it in -60_000..60_000 }
        if (key.startsWith("alias:")) return (checked as? String)?.takeIf { it.length in 1..2048 && ':' in it }
        if (key.startsWith("recording:")) return runCatching {
            val t = MusicTrack.fromJson(JSONObject(checked as String))
            require(t.id.length in 1..2048 && t.title.length in 1..2048 && t.artist.length <= 2048 && t.duration >= 0)
            val album = runCatching { JSONObject(t.extra).optString("albumName").take(2048) }.getOrDefault("")
            t.copy(cover = "", playableUri = "", extra = JSONObject().put("albumName", album).toString()).toJson().toString()
        }.getOrNull()
        return null
    }
    private fun collect(values: Map<String, *>, offset: Boolean): Map<String, Any> =
        values.toSortedMap().mapNotNull { (key, value) ->
            valid(key, value, if (offset) offsetType(key) else preferenceType(key), offset)?.let { key to it }
        }.toMap()
    fun capture(preferences: SharedPreferences, offsets: SharedPreferences): PersonalizationBackup =
        PersonalizationBackup(collect(preferences.all, false), collect(offsets.all, true))
    fun encode(data: PersonalizationBackup): JSONObject = JSONObject()
        .put("preferences", JSONObject(collect(data.preferences, false)))
        .put("lyricOffsets", JSONObject(collect(data.lyricOffsets, true)))
    fun decode(json: JSONObject): PersonalizationBackup {
        fun values(name: String, offset: Boolean): Map<String, Any> {
            val obj = json.getJSONObject(name)
            require(obj.length() <= 40_000) { "个性化配置条目过多" }
            return obj.keys().asSequence().associateWith { key ->
                requireNotNull(valid(key, obj.get(key), if (offset) offsetType(key) else preferenceType(key), offset)) {
                    "无效的个性化配置：${key.take(80)}"
                }
            }
        }
        return PersonalizationBackup(values("preferences", false), values("lyricOffsets", true))
    }
    private fun put(editor: SharedPreferences.Editor, key: String, value: Any) {
        when (value) {
            is String -> editor.putString(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
        }
    }
    fun applyPreferences(prefs: SharedPreferences, editor: SharedPreferences.Editor, data: PersonalizationBackup) {
        prefs.all.keys.filter(::includesPreference).forEach { editor.remove(it) }
        collect(data.preferences, false).forEach { (key, value) -> put(editor, key, value) }
    }
    fun restoreOffsets(prefs: SharedPreferences, data: PersonalizationBackup) {
        val editor = prefs.edit()
        prefs.all.keys.filter { offsetType(it) != null }.forEach { editor.remove(it) }
        collect(data.lyricOffsets, true).forEach { (key, value) -> put(editor, key, value) }
        check(editor.commit()) { "歌词时间偏移恢复失败" }
    }
}
