package com.apple.android.music

import java.net.InetAddress

/** Pure address policy, tested independently of Android and the transport. */
internal object SourceAddressPolicy {
    fun allowed(address: InetAddress, trustedVpnFakeIp: Boolean): Boolean {
        val raw = address.address.map { it.toInt() and 255 }
        val a = raw[0]; val b = raw[1]
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        if (raw.size == 4) {
            if (a == 198 && b in 18..19) return trustedVpnFakeIp
            return !(a == 0 || a == 10 || a == 127 || a == 169 && b == 254 ||
                a == 172 && b in 16..31 || a == 192 && b == 168 || a == 100 && b in 64..127 ||
                a == 192 && b == 0 && raw[2] in listOf(0, 2) || a == 192 && b == 88 && raw[2] == 99 ||
                a == 198 && b == 51 && raw[2] == 100 || a == 203 && b == 0 && raw[2] == 113 || a >= 224)
        }
        // Only global-unicast IPv6; exclude documentation, tunnelling and special-purpose blocks.
        if (raw.size != 16 || a and 0xe0 != 0x20) return false
        if (a == 0x20 && b == 0x02) return false // 6to4
        if (a == 0x20 && b == 0x01 && (raw[2] < 2 || raw[2] == 0x0d && raw[3] == 0xb8)) return false
        if (a == 0x3f && b == 0xff && raw[2] < 16) return false
        return true
    }
}
