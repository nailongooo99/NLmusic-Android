package com.apple.android.music

import org.json.JSONArray
import org.json.JSONObject

/** Bounded metadata decoding. Never builds a URL from a hash or follows third-party links. */
internal object KugouMvMetadata {
    private val hashPattern = Regex("[A-Fa-f0-9]{32}")
    private val flatQualities = listOf("ld" to "流畅", "sd" to "标清", "hd" to "高清", "qhd" to "超清", "fhd" to "蓝光")
    private val hashKeys = setOf("hash", "videohash", "video_hash", "filehash", "file_hash", "mvhash", "mv_hash")
    private val qualityKeys = setOf("sv", "resolution", "resolutions", "qualities", "quality", "video", "videos",
        "list", "info", "data", "items", "files", "formats", "mv", "mvs", "h264", "h265", "mkv", "sd", "hd", "sq", "ld", "rq", "qhd", "fhd",
        "240p", "360p", "480p", "540p", "720p", "1080p", "2160p", "4k", "2k")
    fun qualities(raw: Any?, expectedId: String): List<Pair<String, String>> {
        val result = linkedMapOf<String, Pair<String, String>>()
        var visited = 0
        fun add(hash: String, label: String) {
            if (hash.matches(hashPattern)) result.putIfAbsent(hash.lowercase(java.util.Locale.ROOT),
                label.ifBlank { "默认清晰度" }.take(40) to hash)
        }
        fun walk(value: Any?, hint: String, depth: Int) {
            if (depth > 7 || visited++ >= 600) return
            when (value) {
                is JSONArray -> for (i in 0 until minOf(value.length(), 100)) walk(value.opt(i), hint, depth + 1)
                is JSONObject -> {
                    val id = value.kgField("video_id", "videoid", "videoId", "mv_id", "mvid", "mvId", "id")
                    if (expectedId.isNotBlank() && id.isNotBlank() && id != expectedId) return
                    val label = value.kgField("quality", "definition", "level", "name", "remark", "resolution")
                        .takeUnless { it.startsWith("{") || it.startsWith("[") }.orEmpty()
                        .ifBlank { value.kgField("width").takeIf { it.isNotBlank() }?.let { "$it × ${value.kgField("height")}" }.orEmpty() }
                        .ifBlank { hint }
                    // MD3Music MvDetail: flat H.264 quality fields, low to high.
                    for ((prefix, name) in flatQualities) add(value.optString("${prefix}_hash"), if (hint in setOf("H.264", "H.265", "MKV")) "$name · $hint" else name)
                    val keys = value.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val lower = k.lowercase(java.util.Locale.ROOT)
                        val child = value.opt(k)
                        when {
                            lower in hashKeys && child is String -> add(child, label)
                            lower in qualityKeys || (expectedId.isNotBlank() && k == expectedId) -> {
                                val nextHint = when (lower) {
                                    "h264" -> "H.264"; "h265" -> "H.265"; "mkv" -> "MKV"
                                    in setOf("sd","hd","sq","ld","rq","qhd","fhd","240p","360p","480p","540p","720p","1080p","2160p","4k","2k") -> k
                                    else -> label
                                }
                                if (child is String && child.matches(hashPattern)) add(child, nextHint)
                                else walk(child, nextHint, depth + 1)
                            }
                        }
                    }
                }
            }
        }
        walk(raw, "", 0)
        return result.values.toList()
    }

    fun rows(raw: Any?): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        val wrappers = setOf("data", "info", "list", "items", "mv", "mvs", "video", "videos", "mv_list", "video_list")
        var visited = 0
        fun walk(value: Any?, depth: Int) {
            if (depth > 6 || visited++ >= 400 || result.size >= 100) return
            when (value) {
                is JSONArray -> for (i in 0 until minOf(value.length(), 100)) walk(value.opt(i), depth + 1)
                is JSONObject -> {
                    val id = value.kgField("video_id", "videoid", "videoId", "mv_id", "mvid", "mvId", "id")
                    val hash = value.kgField("mvhash", "mvHash", "mv_hash", "video_hash", "videoHash", "videohash", "hash")
                    if (id.isNotBlank() || hash.matches(hashPattern)) result += value
                    else {
                        for (key in wrappers) walk(value.opt(key), depth + 1)
                        // Audio-MV responses may key rows by album_audio_id.
                        val keys = value.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            if (key.matches(Regex("[0-9]{1,20}"))) walk(value.opt(key), depth + 1)
                        }
                    }
                }
            }
        }
        walk(raw, 0)
        return result.distinctBy { it.kgField("video_id", "videoid", "videoId", "mv_id", "mvid", "mvId", "mvhash", "mvHash", "mv_hash", "video_hash", "videoHash", "videohash", "hash") }
    }

    fun playbackUrls(entry: JSONObject): List<String> {
        val result = mutableListOf<String>()
        for (key in listOf("downurl", "url", "play_url", "playurl", "backupdownurl", "backup_url")) {
            when (val raw = entry.opt(key)) {
                is String -> result += raw
                is JSONArray -> for (i in 0 until minOf(raw.length(), 20)) {
                    val value = raw.opt(i)
                    if (value is String) result += value
                }
            }
        }
        return result.map(String::trim).filter(String::isNotBlank).distinct()
    }
}
