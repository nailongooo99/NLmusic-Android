package com.apple.android.music

import org.json.JSONObject

/** Each renderer retains its own independent settings. Unknown keys are bounded on read
 * and then checked against the renderer schema when displayed; legacy preferences remain valid. */
internal object LyricStageSettingsCodec {
    private val validModes = LyricAnimation.entries.map { it.upstreamId }.toSet()
    fun bounded(raw: Map<String, Map<String, String>>): Map<String, Map<String, String>> =
        raw.filterKeys { it in validModes }.mapValues { (_, settings) ->
            settings.entries.asSequence().filter { (key, value) ->
                key.matches(Regex("[A-Za-z0-9_.-]{1,80}")) && value.length <= 128
            }.take(96).associate { it.key to it.value }
        }.filterValues { it.isNotEmpty() }

    fun decode(raw: String): Map<String, Map<String, String>> = runCatching {
        require(raw.length <= 64 * 1024)
        val root = JSONObject(raw)
        bounded(root.keys().asSequence().take(32).mapNotNull { mode ->
            val obj = root.optJSONObject(mode) ?: return@mapNotNull null
            mode to obj.keys().asSequence().take(96).mapNotNull { key ->
                (obj.opt(key) as? String)?.let { key to it }
            }.toMap()
        }.toMap())
    }.getOrDefault(emptyMap())

    fun encode(raw: Map<String, Map<String, String>>): String = JSONObject().apply {
        bounded(raw).forEach { (mode, values) -> put(mode, JSONObject(values)) }
    }.toString()
}
