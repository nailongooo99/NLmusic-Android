package com.apple.android.music

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper

/** Metered takes precedence over transport (including VPNs over cellular and hotspots).
 * Android cannot reliably distinguish a Mac network from other networks.
 */
internal object PlaybackNetwork {
    enum class Kind { WIFI, CELLULAR, METERED, OTHER, OFFLINE }
    fun kind(context: Context): Kind = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        when {
            caps == null -> Kind.OFFLINE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Kind.CELLULAR
            cm?.isActiveNetworkMetered != false || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> Kind.METERED
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Kind.WIFI
            else -> Kind.OTHER
        }
    } catch (_: Exception) { Kind.METERED }

    fun expected(context: Context, settings: Preferences): String = AudioQualityPolicy.expectedId(
        when (kind(context)) {
            Kind.WIFI -> settings.wifiQuality
            Kind.CELLULAR -> settings.cellularQuality
            Kind.METERED, Kind.OFFLINE -> settings.meteredQuality
            Kind.OTHER -> settings.otherQuality
        }
    )
    fun setExpected(context: Context, settings: Preferences, quality: String): Preferences {
        val value = AudioQualityPolicy.expectedId(quality)
        return when (kind(context)) {
            Kind.WIFI -> settings.copy(wifiQuality = value)
            Kind.CELLULAR -> settings.copy(cellularQuality = value)
            Kind.METERED, Kind.OFFLINE -> settings.copy(meteredQuality = value)
            Kind.OTHER -> settings.copy(otherQuality = value)
        }
    }
    private var registered = false
    fun observe(context: Context, changed: () -> Unit) {
        if (registered) return
        val app = context.applicationContext
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        val handler = Handler(Looper.getMainLooper())
        var last = kind(app)
        val update = Runnable {
            val next = kind(app)
            if (next != last) { last = next; changed() }
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { handler.post(update) }
            override fun onLost(network: Network) { handler.post(update) }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { handler.post(update) }
        }
        try { cm.registerDefaultNetworkCallback(callback); registered = true }
        catch (_: Exception) { /* fresh classification is still used on each request */ }
    }
}
