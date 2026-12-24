package com.apple.android.music

import org.json.JSONObject

/** NeriPlayer's visible lyric-mode and per-side character-budget contract.
 * System modifications / network suppression are intentionally not performed. */
data class IslandTextSettings(
    val textMode: Int = 0, val full: Boolean = true, val leftCover: Boolean = false,
    val scrolling: Boolean = true, val rightChars: Int = 7, val leftCoverChars: Int = 6, val leftChars: Int = 8,
    val textColor: Boolean = false, val albumColor: Boolean = true, val customColor: Int = 0xFF3482FF.toInt(),
    val progressColor: Boolean = false, val mediaControls: Boolean = false, val threeButtons: Boolean = false,
    val share: Boolean = true, val shareFormat: Int = 0, val dismissMs: Int = 0, val tapPlayPause: Boolean = false
) {
    fun encode(): String = JSONObject().apply {
        put("text",textMode); put("full",full); put("leftCover",leftCover); put("scroll",scrolling)
        put("right",rightChars); put("leftCoverChars",leftCoverChars); put("left",leftChars)
        put("color",textColor); put("album",albumColor); put("custom",customColor); put("progress",progressColor)
        put("controls",mediaControls); put("three",threeButtons); put("share",share); put("format",shareFormat); put("dismiss",dismissMs); put("tapToggle",tapPlayPause)
    }.toString()
    companion object {
        fun decode(raw: String): IslandTextSettings = runCatching {
            val j = JSONObject(raw)
            IslandTextSettings(j.optInt("text",0).coerceIn(0,2),j.optBoolean("full",true),
                j.optBoolean("leftCover",false),j.optBoolean("scroll",true),j.optInt("right",7).coerceIn(6,14),
                j.optInt("leftCoverChars",6).coerceIn(4,10),j.optInt("left",8).coerceIn(6,14),
                j.optBoolean("color",false),j.optBoolean("album",true),j.optInt("custom",0xFF3482FF.toInt()) or 0xFF000000.toInt(),
                j.optBoolean("progress",false),j.optBoolean("controls",false),j.optBoolean("three",false),
                j.optBoolean("share",true),j.optInt("format",0).coerceIn(0,2),
                j.optInt("dismiss",0).takeIf { it in setOf(0,1000,3000,5000) } ?: 0, j.optBoolean("tapToggle",false))
        }.getOrDefault(IslandTextSettings())
    }
}
