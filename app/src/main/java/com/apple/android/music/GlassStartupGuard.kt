package com.apple.android.music

/**
 * A previous unfinished glass session is evidence of an abnormal process exit, not proof
 * of a GPU fault. Keep the subsequent launch on Glasmio's non-sampling material until the
 * user explicitly retries. Never retry automatically from the recovery screen.
 *
 * The flag remains armed for the whole visible glass session, not merely a short delay
 * after the first Compose frame. Native GPU crashes bypass Java exception handlers.
 */
internal object GlassStartupGuard {
    const val PENDING = "glass_trial_incomplete" // Existing installs already use this key.
    const val COMPATIBILITY_LOCK = "glass_compatibility_lock"

    interface Store {
        @Throws(Exception::class)
        fun getBoolean(key: String, default: Boolean): Boolean
        /** All changes must be committed to disk before the GPU path is enabled. */
        fun commit(changes: Map<String, Boolean?>): Boolean
    }

    /** Return true if the entire next launch must stay on the opaque material. */
    fun recoverOnLaunch(store: Store): Boolean = try {
        val locked = store.getBoolean(COMPATIBILITY_LOCK, false)
        val unfinished = store.getBoolean(PENDING, false)
        if (unfinished) {
            // Persist the lock *before* the next Compose frame. A failed write still
            // causes a safe launch, and the old pending flag remains for later retries.
            store.commit(mapOf(COMPATIBILITY_LOCK to true, PENDING to null))
        }
        locked || unfinished
    } catch (_: Exception) {
        // A corrupted preference value must not silently enable experimental rendering.
        true
    }

    fun arm(store: Store): Boolean = runCatching {
        store.commit(mapOf(PENDING to true, COMPATIBILITY_LOCK to null))
    }.getOrDefault(false)

    fun finishNormalSession(store: Store): Boolean = runCatching {
        store.commit(mapOf(PENDING to null))
    }.getOrDefault(false)
}

