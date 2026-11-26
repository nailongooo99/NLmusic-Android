package com.apple.android.music

import android.content.Context

// Independent store: never clear the Glasmio crash marker when enabling COUI.
internal fun couiGuardStore(context: Context) = AndroidGlassStartupStore(
    context.applicationContext.getSharedPreferences("nailong_coui_guard_v1", Context.MODE_PRIVATE))

/** Successive interrupted COUI sessions must not turn automatic retries into a fast crash loop. */
internal fun couiRecoveryDelayOnLaunch(context: Context, recovered: Boolean): Long {
    val prefs = context.applicationContext.getSharedPreferences("nailong_coui_guard_v1", Context.MODE_PRIVATE)
    val prior = runCatching { prefs.getInt("coui_recovery_attempts", 0) }.getOrDefault(0).coerceIn(0, 4)
    val attempts = if (recovered) (prior + 1).coerceAtMost(4) else 0
    runCatching { prefs.edit().putInt("coui_recovery_attempts", attempts).apply() }
    return if (attempts == 0) 30_000L else 30_000L * (1L shl (attempts - 1))
}
