package com.apple.android.music

import org.json.JSONObject

internal fun previewLyrics(song: MusicTrack, actualDuration: Long, buffering: Boolean,
                           lines: List<LyricLine>, originalNote: String): Pair<List<LyricLine>, String> {
    if (song.platform != Platform.QISHUI) return lines to originalNote
    val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
    val preview = extra.optString("qishuiStreamKind") == "public-preview" ||
        PreviewDurationPolicy.isPreview(actualDuration, song.duration)
    if (!preview) return lines to originalNote
    if (buffering) return emptyList<LyricLine>() to "正在确认试听片段时间轴…"
    val mapped = PreviewLyricsPolicy.clip(lines, extra.optLong("qishuiPreviewStartMs", -1),
        extra.optLong("qishuiPreviewLengthMs", 0), actualDuration)
    return mapped to if (mapped.isEmpty()) "试听片段 · 暂无可验证的同步歌词" else ""
}
