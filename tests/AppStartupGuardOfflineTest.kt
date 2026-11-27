package com.apple.android.music

private class MemoryBootStore : GlassStartupGuard.Store {
    val values = mutableMapOf<String, Boolean>()
    var failWrite = false
    var failRead = false
    override fun getBoolean(key: String, default: Boolean): Boolean {
        if (failRead) throw IllegalStateException("Corrupted preferences")
        return values[key] ?: default
    }
    override fun commit(changes: Map<String, Boolean?>): Boolean {
        if (failWrite) return false
        changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
        return true
    }
}

private var cases = 0
private fun verify(name: String, condition: Boolean) {
    check(condition) { "FAIL $name" }
    cases++
    println("PASS $name")
}

fun main() {
    val clean = MemoryBootStore()
    verify("fresh install has no interrupted boot", !AppStartupGuard.recoverOnLaunch(clean))
    verify("first boot is durably armed", AppStartupGuard.begin(clean) && clean.values[AppStartupGuard.PENDING] == true)
    verify("regular first-screen completion clears pending flag", AppStartupGuard.finish(clean) &&
        clean.values[AppStartupGuard.PENDING] == null)
    verify("clean restart remains available", !AppStartupGuard.recoverOnLaunch(clean))

    val interrupted = MemoryBootStore()
    verify("interrupted boot can arm", AppStartupGuard.begin(interrupted))
    verify("next launch detects an interrupted boot", AppStartupGuard.recoverOnLaunch(interrupted))
    verify("recovery writes sticky safe-mode lock", interrupted.values[AppStartupGuard.SAFE_MODE_LOCK] == true &&
        interrupted.values[AppStartupGuard.PENDING] == null)
    verify("safe-mode boot can safely finish", AppStartupGuard.begin(interrupted) &&
        AppStartupGuard.finish(interrupted))
    verify("safe mode remains sticky after a normal exit", AppStartupGuard.recoverOnLaunch(interrupted))
    verify("manual override unlocks the NEXT launch", AppStartupGuard.allowNextLaunch(interrupted) &&
        !AppStartupGuard.recoverOnLaunch(interrupted))

    val recurring = MemoryBootStore()
    AppStartupGuard.begin(recurring)
    verify("first interrupted startup enters basic safe mode", AppStartupGuard.recoverOnLaunch(recurring) &&
        !AppStartupGuard.isEmergency(recurring))
    AppStartupGuard.begin(recurring)
    verify("second interruption escalates to manual emergency recovery", AppStartupGuard.recoverOnLaunch(recurring) &&
        AppStartupGuard.isEmergency(recurring))
    verify("emergency screen stays enabled on clean safe restarts", AppStartupGuard.begin(recurring) &&
        AppStartupGuard.finish(recurring) && AppStartupGuard.isEmergency(recurring))
    verify("manual unlock clears emergency and safety locks", AppStartupGuard.allowNextLaunch(recurring) &&
        !AppStartupGuard.recoverOnLaunch(recurring) && !AppStartupGuard.isEmergency(recurring))

    val repair = MemoryBootStore().apply {
        values[AppStartupGuard.EMERGENCY_LOCK] = true
        values[AppStartupGuard.SAFE_MODE_LOCK] = true
    }
    verify("ICU repair permits one safe retry", AppStartupGuard.prepareDownloadIcuRepair(repair) &&
        !AppStartupGuard.isEmergency(repair) && AppStartupGuard.recoverOnLaunch(repair))
    AppStartupGuard.begin(repair)
    verify("a new interrupted repair boot still escalates", AppStartupGuard.recoverOnLaunch(repair) &&
        AppStartupGuard.isEmergency(repair))
    verify("repair marker never retries twice", !AppStartupGuard.prepareDownloadIcuRepair(repair))
    val failedRepair = MemoryBootStore().apply {
        values[AppStartupGuard.EMERGENCY_LOCK] = true
        failWrite = true
    }
    verify("failed repair marker write keeps emergency mode", !AppStartupGuard.prepareDownloadIcuRepair(failedRepair) &&
        AppStartupGuard.isEmergency(failedRepair))

    val failed = MemoryBootStore().apply { failWrite = true }
    verify("without durable protection the first boot is not armed", !AppStartupGuard.begin(failed))
    val unsafeCommit = MemoryBootStore().apply {
        values[AppStartupGuard.PENDING] = true
        failWrite = true
    }
    verify("recovery remains safe even when storing lock fails", AppStartupGuard.recoverOnLaunch(unsafeCommit))
    verify("failed lock commit preserves pending evidence", unsafeCommit.values[AppStartupGuard.PENDING] == true)
    val broken = MemoryBootStore().apply { failRead = true }
    verify("corrupted preferences force compatible mode", AppStartupGuard.recoverOnLaunch(broken))

    verify("unmeasured startup width cannot create a shader", LaunchAnimationMath.gradientRadius(0, 200) == null)
    verify("unmeasured startup height cannot create a shader", LaunchAnimationMath.gradientRadius(200, 0) == null)
    verify("negative or empty dimensions cannot create a shader", LaunchAnimationMath.gradientRadius(-1, 5) == null)
    verify("normal portrait has a positive finite radius", LaunchAnimationMath.gradientRadius(1080, 2400) == 1560f)
    verify("huge dimensions never return infinite shader radius", LaunchAnimationMath.gradientRadius(Int.MAX_VALUE, 1)?.isFinite() == true)
    verify("invalid title dimensions use stable scale", LaunchAnimationMath.targetScale(0f, 20f, 200f, 20f) == 1f)
    verify("nonfinite title dimensions use stable scale", LaunchAnimationMath.targetScale(Float.NaN, 10f, 200f, 20f) == 1f)
    verify("target title fit is clamped", LaunchAnimationMath.targetScale(2f, 4f, 200f, 100f) == .18f)
    verify("wide title fit is clamped at 1.4x", LaunchAnimationMath.targetScale(400f, 300f, 100f, 100f) == 1.4f)
    println("$cases startup and animation geometry assertions passed")
}
