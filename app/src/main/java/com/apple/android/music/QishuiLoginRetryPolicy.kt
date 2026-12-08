package com.apple.android.music

/** Coda's bounded retry policy. Never turns a platform rejection into successful authorization. */
internal object QishuiLoginRetryPolicy {
    fun canRetry(error: Int, observedScan: Boolean, previousRetries: Int): Boolean =
        previousRetries in 0..2 && (error == 7 || error == 1049 && observedScan)
}
