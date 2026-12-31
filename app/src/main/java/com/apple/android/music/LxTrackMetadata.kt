package com.apple.android.music

import org.json.JSONObject

/** Validate identifiers without manufacturing a provider's media ID or signature. */
internal object LxTrackMetadata {
    enum class State { COMPLETE, ENRICHED, PARTIAL, MISSING_ID, COMPLETION_FAILED }
    private fun JSONObject.value(key: String) = optString(key).takeIf { it.isNotBlank() && !it.equals("null", true) }
    fun assess(track: MusicTrack): State {
        val fields = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
        val id = track.id.takeIf { it.isNotBlank() && !it.equals("null", true) }
        val mid = fields.value("songmid")
        val hasId = when (track.platform) {
            Platform.QQ -> LxProtocol.qqMid(mid.orEmpty()) != null || LxProtocol.qqMid(id.orEmpty()) != null ||
                LxProtocol.qqNumericId(fields.value("songId").orEmpty()) != null || LxProtocol.qqNumericId(id.orEmpty()) != null
            Platform.KUGOU -> fields.value("hash") != null || fields.value("audioId") != null
            Platform.KUWO -> (mid ?: id)?.removePrefix("MUSIC_")?.let { it.isNotBlank() && it.all(Char::isDigit) } == true
            Platform.MIGU -> fields.value("nativeSongId") != null || mid != null || id != null
            else -> mid != null || id != null
        }
        if (!hasId) return State.MISSING_ID
        val complete = when (track.platform) {
            Platform.QQ -> (LxProtocol.qqMid(mid.orEmpty()) ?: LxProtocol.qqMid(id.orEmpty())) != null &&
                LxProtocol.qqNumericId(fields.value("songId").orEmpty()) != null && fields.value("strMediaMid") != null &&
                (fields.optJSONObject("_types")?.length() ?: 0) > 0
            Platform.KUGOU -> fields.value("hash") != null && fields.value("audioId") != null
            Platform.MIGU -> fields.value("copyrightId") != null && fields.value("contentId") != null
            else -> true
        }
        return if (complete) State.COMPLETE else State.PARTIAL
    }
}
