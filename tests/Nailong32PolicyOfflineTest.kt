package com.apple.android.music

import java.net.InetAddress

fun main() {
    fun allowed(ip: String, vpn: Boolean = false) = SourceAddressPolicy.allowed(InetAddress.getByName(ip), vpn)
    for (ip in listOf("0.0.0.0", "127.0.0.1", "10.0.0.1", "172.16.0.1", "192.168.0.1", "169.254.169.254", "100.64.0.1", "198.18.0.1", "198.19.255.255", "224.0.0.1", "192.0.2.1", "198.51.100.1", "203.0.113.1", "::", "::1", "fc00::1", "fe80::1", "ff02::1", "2001:db8::1", "2002::1", "::ffff:127.0.0.1")) {
        check(!allowed(ip)) { "Non-public address accepted: $ip" }
        if (!ip.startsWith("198.18.") && !ip.startsWith("198.19.")) check(!allowed(ip, true)) { "VPN bypassed private address: $ip" }
    }
    for (ip in listOf("8.8.8.8", "1.1.1.1", "2606:4700:4700::1111")) check(allowed(ip))
    check(allowed("198.18.0.1", true)); check(allowed("198.19.255.255", true))
    check(PreviewDurationPolicy.isPreview(29000, 180000))
    check(PreviewDurationPolicy.isPreview(30000, 180000))
    check(PreviewDurationPolicy.isPreview(30999, 180000))
    check(!PreviewDurationPolicy.isPreview(31000, 180000))
    check(!PreviewDurationPolicy.isPreview(28999, 180000))
    check(!PreviewDurationPolicy.isPreview(30000, 30000))
    check(!PreviewDurationPolicy.isPreview(30000, 0))
    check(PreviewDurationPolicy.MAX_OTHER_PLATFORMS == 3)
    println("3.2 address policy and preview duration tests passed")
}
