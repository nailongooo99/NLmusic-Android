package com.apple.android.music

/** Errors are retryable at the same page; successful empty/repeated pages terminate. */
internal fun <T> ResultPage<T>.appendPage(next: ResultPage<T>, key: (T) -> String): ResultPage<T> {
    if (next.failed || (!next.isLive && next.note.isNotBlank() && next.items.isEmpty()))
        return copy(note = next.note.ifBlank { "加载失败，请重试" }, failed = true)
    val combined = (items + next.items).distinctBy(key)
    return next.copy(items = combined, note = next.note, isLive = isLive || next.isLive,
        hasMore = next.hasMore && combined.size > items.size, failed = false)
}
