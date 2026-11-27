package com.apple.android.music

/**
 * An interrupted first-screen session is handled independently of the liquid-glass guard.
 *
 * The guard is armed synchronously in Activity.onCreate, *before* any Compose content is
 * installed, so failures in the splash animation, first composition, player construction or
 * the first glass frame can be recognized on the next cold start. Once the real first screen
 * has finished its intro and drawn additional frames, the marker is removed. A normal
 * background transition also removes it, avoiding false positives from system process kills.
 *
 * A safe-mode lock is sticky: the user must explicitly choose to try full effects again.
 */
internal object AppStartupGuard {
    const val PENDING = "app_startup_incomplete_v2"
    const val SAFE_MODE_LOCK = "app_startup_safe_mode_v2"
    const val EMERGENCY_LOCK = "app_startup_emergency_v2"
    const val DOWNLOAD_ICU_REPAIR = "app_startup_download_icu_repair_v1"

    /**
     * This update fixes a reproducible startup initializer exception. Allow one
     * automatic *opaque* retry for devices stuck at the old emergency screen.
     * Persist the one-time marker before permitting the retry; subsequent
     * interrupted safe boots still escalate normally.
     */
    fun prepareDownloadIcuRepair(store: GlassStartupGuard.Store): Boolean = try {
        if (store.getBoolean(DOWNLOAD_ICU_REPAIR, false)) false
        else if (store.getBoolean(EMERGENCY_LOCK, false)) {
            store.commit(mapOf(DOWNLOAD_ICU_REPAIR to true, SAFE_MODE_LOCK to true,
                EMERGENCY_LOCK to null))
        } else {
            store.commit(mapOf(DOWNLOAD_ICU_REPAIR to true))
            false
        }
    } catch (_: Exception) { false }


    fun recoverOnLaunch(store: GlassStartupGuard.Store): Boolean = try {
        val locked = store.getBoolean(SAFE_MODE_LOCK, false)
        val emergency = store.getBoolean(EMERGENCY_LOCK, false)
        val interrupted = store.getBoolean(PENDING, false)
        if (interrupted) {
            // If an earlier SAFE boot also failed, show a simple diagnostic screen before
            // loading any of the application's UI (not even its opaque Glasmio host).
            // Keep the original pending evidence if the synchronous commit fails.
            store.commit(mapOf(
                SAFE_MODE_LOCK to true,
                EMERGENCY_LOCK to if (locked || emergency) true else null,
                PENDING to null,
            ))
        }
        locked || emergency || interrupted
    } catch (_: Exception) {
        // If preferences are malformed/inaccessible, do not try the fragile visual path.
        true
    }

    fun isEmergency(store: GlassStartupGuard.Store): Boolean = runCatching {
        store.getBoolean(EMERGENCY_LOCK, false)
    }.getOrDefault(true)

    fun begin(store: GlassStartupGuard.Store): Boolean = runCatching {
        store.commit(mapOf(PENDING to true))
    }.getOrDefault(false)

    fun finish(store: GlassStartupGuard.Store): Boolean = runCatching {
        store.commit(mapOf(PENDING to null))
    }.getOrDefault(false)

    /** Clears the lock for the *next* launch, never enables unsafe rendering in this session. */
    fun allowNextLaunch(store: GlassStartupGuard.Store): Boolean = runCatching {
        store.commit(mapOf(SAFE_MODE_LOCK to null, EMERGENCY_LOCK to null, PENDING to null))
    }.getOrDefault(false)
}
