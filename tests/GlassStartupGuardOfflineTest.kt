package com.apple.android.music

/** JVM-only: tests the same transition policy used by MainActivity, without an Android SDK. */
private class MemoryGlassStore(
    val flags: MutableMap<String, Boolean> = mutableMapOf(),
    var failWrites: Boolean = false,
    var failReads: Boolean = false,
) : GlassStartupGuard.Store {
    override fun getBoolean(key: String, default: Boolean): Boolean {
        if (failReads) throw ClassCastException("Corrupt shared preference")
        return flags[key] ?: default
    }
    override fun commit(changes: Map<String, Boolean?>): Boolean {
        if (failWrites) return false
        changes.forEach { (key, value) -> if (value == null) flags.remove(key) else flags[key] = value }
        return true
    }
}

fun main() {
    val p = GlassStartupGuard.PENDING
    val lock = GlassStartupGuard.COMPATIBILITY_LOCK
    var count = 0
    fun verify(condition: Boolean, label: String) {
        check(condition) { label }
        println("PASS: $label")
        count++
    }

    val normal = MemoryGlassStore()
    verify(!GlassStartupGuard.recoverOnLaunch(normal), "first launch has no recovery lock")
    verify(GlassStartupGuard.arm(normal) && normal.flags[p] == true,
        "enable requires a durable pending marker")
    verify(GlassStartupGuard.finishNormalSession(normal) && p !in normal.flags,
        "normal backgrounding completes a session")
    verify(!GlassStartupGuard.recoverOnLaunch(normal), "successful session may use glass next time")
    verify(GlassStartupGuard.arm(normal), "resuming foreground rearms glass")
    verify(GlassStartupGuard.recoverOnLaunch(normal) && normal.flags[lock] == true && p !in normal.flags,
        "unclean driver/process exit locks subsequent launch")
    verify(GlassStartupGuard.recoverOnLaunch(normal) && lock in normal.flags,
        "recovery lock persists across repeated restarts; no timed retry")
    verify(GlassStartupGuard.arm(normal) && normal.flags[lock] == null && normal.flags[p] == true,
        "explicit manual retry clears lock only after arming marker")
    verify(GlassStartupGuard.recoverOnLaunch(normal), "a failed manual retry re-enters safe mode")

    val legacy = MemoryGlassStore(mutableMapOf(p to true))
    verify(GlassStartupGuard.recoverOnLaunch(legacy) && legacy.flags[lock] == true,
        "old-version incomplete trial migrates to persistent safe mode")

    val noWrites = MemoryGlassStore(failWrites = true)
    verify(!GlassStartupGuard.arm(noWrites), "write failure blocks unprotected glass startup")
    val pendingNotSaved = MemoryGlassStore(mutableMapOf(p to true), failWrites = true)
    verify(GlassStartupGuard.recoverOnLaunch(pendingNotSaved) && pendingNotSaved.flags[p] == true,
        "failed lock write still chooses safe mode and retains pending evidence")
    val damaged = MemoryGlassStore(failReads = true)
    verify(GlassStartupGuard.recoverOnLaunch(damaged), "corrupt flag type chooses safe mode")
    verify(!GlassStartupGuard.finishNormalSession(pendingNotSaved) && pendingNotSaved.flags[p] == true,
        "failed cleanup never loses pending marker")
    println("$count startup guard invariants passed")
}
