package com.apple.android.music

/** Errors are retryable at the same page; successful empty/repeated pages terminate. */
internal fun <T> ResultPage<T>.appendPage(next: ResultPage<T>, requireComplete: Boolean = false, key: (T) -> String): ResultPage<T> {
    if (next.failed || (!next.isLive && next.note.isNotBlank() && next.items.isEmpty()))
        return copy(note = next.note.ifBlank { "加载失败，请重试" }, failed = true)
    val combined = (items + next.items).distinctBy(key)
    val expected = if (requireComplete) maxOf(total, next.total) else next.total
    if (requireComplete && combined.size == items.size && expected > combined.size)
        return copy(note = "平台未返回下一页的新歌曲（已取得 ${items.size} / $expected 首），请重试", failed = true)
    val note = if (requireComplete && !next.hasMore && expected > combined.size)
        "平台仅返回 ${combined.size} / $expected 首，可刷新歌单重试" else next.note
    return next.copy(items = combined, note = note, isLive = isLive || next.isLive,
        total = expected, hasMore = next.hasMore && combined.size > items.size, failed = false)
}
