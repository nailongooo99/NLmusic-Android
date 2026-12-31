package com.apple.android.music

import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** Invalidate only transient online state when Android's default route or proxy changes.
 * Never select or bind an underlying network; VPN and proxy policies remain system-owned. */
internal object SourceNetworkEpoch {
    private data class Route(val handle: Long, val proxy: String, val vpn: Boolean)
    private var previous: Route? = null
    private var epoch = 0L
    @Synchronized fun current(): Long {
        val route = runCatching {
            val manager = MusicRuntime.appContext?.getSystemService(ConnectivityManager::class.java)
            val network = manager?.activeNetwork
            Route(network?.networkHandle ?: -1L, manager?.defaultProxy?.toString().orEmpty(),
                network?.let { manager?.getNetworkCapabilities(it) }?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true)
        }.getOrNull() ?: return epoch
        if (route != previous) { previous = route; epoch++ }
        return epoch
    }
}
