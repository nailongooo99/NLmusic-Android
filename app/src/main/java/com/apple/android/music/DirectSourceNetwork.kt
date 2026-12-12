package com.apple.android.music

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** Per-request direct routing. Never bind the entire process or disable the user's VPN. */
internal object DirectSourceNetwork {
    fun select(): Network {
        val context = MusicRuntime.appContext ?: throw IOException("直连网络尚未初始化")
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: throw IOException("设备未提供网络服务")
        fun capabilities(network: Network): NetworkCapabilities? = manager.getNetworkCapabilities(network)?.takeIf {
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
        }
        manager.activeNetwork?.let { if (capabilities(it) != null) return it }
        val networks = manager.allNetworks.mapNotNull { network ->
            capabilities(network)?.let { network to it }
        }.sortedByDescending { (_, caps) ->
            (if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) 4 else 0) +
                (if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) 2 else 0)
        }
        return networks.firstOrNull()?.first
            ?: throw IOException("无可用非 VPN 网络；系统 VPN 锁定时不能强制直连")
    }

    fun open(url: String): HttpURLConnection =
        select().openConnection(URL(url), Proxy.NO_PROXY) as? HttpURLConnection
            ?: throw IOException("直连网络不支持此地址")
}
