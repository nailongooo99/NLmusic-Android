package com.apple.android.music
/** Offline helper only; never packaged into the Android app. */
internal object RuntimeLog {
    fun event(area: String, detail: String) = Unit
    fun error(area: String, detail: String, error: Throwable) = Unit
}
