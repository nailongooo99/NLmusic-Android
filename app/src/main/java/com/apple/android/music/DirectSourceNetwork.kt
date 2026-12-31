package com.apple.android.music

import java.net.HttpURLConnection

/** Legacy entry point: honor the device VPN, proxy, DNS and default network.
 * SafeNet retains validation and credential-safe redirect handling at the caller. */
internal object DirectSourceNetwork {
    fun open(url: String): HttpURLConnection = SafeNet.openConnection(url)
}
