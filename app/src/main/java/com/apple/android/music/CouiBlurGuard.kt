package com.apple.android.music

import android.content.Context

private const val INTERRUPTED_COUNT = "coui_consecutive_interrupted_v25"
private fun couiPrefs(context: Context) =
    context.applicationContext.getSharedPreferences("nailong_coui_guard_v1", Context.MODE_PRIVATE)

// Independent store: never clear Glasmio's crash marker when enabling COUI.
internal fun couiGuardStore(context: Context) = AndroidGlassStartupStore(couiPrefs(context))

internal data class CouiRecoveryState(val fallback: Boolean, val blocked: Boolean, val interrupted: Int)

/** Count only a new unfinished session, not an already recovered compatibility lock.
 * The counter and recovery marker must survive process death together. */
internal fun recoverCouiSession(context: Context): CouiRecoveryState = try {
    val prefs = couiPrefs(context)
    val interrupted = prefs.getBoolean(GlassStartupGuard.PENDING, false)
    val locked = prefs.getBoolean(GlassStartupGuard.COMPATIBILITY_LOCK, false)
    val count = CouiRecoveryPolicy.recoveredCount(prefs.getInt(INTERRUPTED_COUNT, 0), interrupted)
    val committed = if (interrupted) prefs.edit().putInt(INTERRUPTED_COUNT, count)
        .putBoolean(GlassStartupGuard.COMPATIBILITY_LOCK, true)
        .remove(GlassStartupGuard.PENDING).commit() else true
    val blocked = CouiRecoveryPolicy.blocked(count, committed)
    CouiRecoveryState(locked || interrupted || blocked, blocked, count)
} catch (_: Exception) {
    // Bad/unwritable guard storage must not permit a driver trial without a durable marker.
    CouiRecoveryState(true, true, CouiRecoveryPolicy.MAX_INTERRUPTED)
}

internal fun resetCouiRecoveryBudget(context: Context): Boolean = runCatching {
    couiPrefs(context).edit().putInt(INTERRUPTED_COUNT, 0).commit()
}.getOrDefault(false)

/** A normal end of an enabled session clears the unfinished marker and retry budget. */
internal fun finishCouiSession(context: Context): Boolean = runCatching {
    couiPrefs(context).edit().remove(GlassStartupGuard.PENDING)
        .remove(INTERRUPTED_COUNT).commit()
}.getOrDefault(false)
