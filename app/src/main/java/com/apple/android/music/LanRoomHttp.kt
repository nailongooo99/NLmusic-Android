package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

internal data class LanPeer(val token: String, val address: String, val name: String,
    @Volatile var approved: Boolean = false, @Volatile var seen: Long = SystemClock.elapsedRealtime(),
    @Volatile var rtt: Long = -1, @Volatile var drift: Long = -1,
    @Volatile var missed: Long = 0, @Volatile var received: Long = 0,
    @Volatile var sequence: Long = -1, @Volatile var aligned: Long = 0,
    @Volatile var measured: Long = 0, val bytes: AtomicLong = AtomicLong(),
    @Volatile var rate: Long = 0, @Volatile var lastBytes: Long = 0,
    @Volatile var lastRateAt: Long = SystemClock.elapsedRealtime())

internal data class LanMedia(val key: String, val uri: String, val platform: Platform)
internal fun lanPrivateAddress(address: InetAddress): Boolean =
    address.isSiteLocalAddress || address.isLinkLocalAddress ||
        (address.address.size == 16 && (address.address[0].toInt() and 0xfe) == 0xfc)

internal class LanRoomHttp(private val context: Context) {
    val peers = ConcurrentHashMap<String, LanPeer>()
    val rejected = ConcurrentHashMap.newKeySet<String>()
    val state = AtomicReference("{}")
    val media = AtomicReference<LanMedia?>(null)
    val socket = ServerSocket().apply { reuseAddress = true; bind(java.net.InetSocketAddress(6767)); soTimeout = 1000 }
    private val slots = Semaphore(24)
    private val active = ConcurrentHashMap.newKeySet<Socket>()
    @Volatile private var closed = false

    fun close() {
        closed = true
        runCatching { socket.close() }
        active.forEach { runCatching { it.close() } }
        peers.clear(); rejected.clear()
    }

    fun accept(): Socket? = try { socket.accept().also { it.soTimeout = 5000; it.tcpNoDelay = true } }
        catch (_: java.net.SocketTimeoutException) { null }

    fun handle(client: Socket) {
        if (closed || !lanPrivateAddress(client.inetAddress) || !slots.tryAcquire()) {
            client.close(); return
        }
        active.add(client)
        try {
            if (closed) return
            client.use { serve(it) }
        } catch (_: Exception) {
            // A disconnect or malformed request must not stop the host.
        } finally { active.remove(client); runCatching { client.close() }; slots.release() }
    }

    private fun line(input: InputStream): String {
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() < 8192) {
            val c = input.read()
            if (c < 0) throw java.io.EOFException()
            if (c == 10) return bytes.toString("UTF-8").trimEnd('\r')
            bytes.write(c)
        }
        throw java.io.IOException("HTTP line too long")
    }

    private fun headers(out: OutputStream, code: Int, type: String, size: Long, extra: String = "") {
        val reason = when (code) { 200 -> "OK"; 206 -> "Partial Content"; 403 -> "Forbidden"
            404 -> "Not Found"; 416 -> "Range Not Satisfiable"; 429 -> "Too Many Requests"; else -> "Unavailable" }
        out.write(("HTTP/1.1 $code $reason\r\nContent-Type: $type\r\n" +
            (if (size >= 0) "Content-Length: $size\r\n" else "") +
            "Connection: close\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\n" +
            "X-Content-Type-Options: nosniff\r\n$extra\r\n").toByteArray())
    }
    private fun reply(out: OutputStream, code: Int, content: String, type: String = "application/json; charset=utf-8") {
        val b = content.toByteArray(Charsets.UTF_8)
        headers(out, code, type, b.size.toLong()); out.write(b); out.flush()
    }

    private fun serve(client: Socket) {
        val input = BufferedInputStream(client.getInputStream())
        val out = client.getOutputStream()
        val request = line(input).split(' ')
        if (request.size != 3 || request[0] !in listOf("GET", "HEAD") || !request[1].startsWith("/")) return
        val h = mutableMapOf<String, String>()
        var complete = false
        repeat(32) {
            if (!complete) {
                val l = line(input)
                if (l.isEmpty()) complete = true else h[l.substringBefore(':').lowercase(java.util.Locale.ROOT)] = l.substringAfter(':').trim()
            }
        }
        if (!complete) return
        val url = Uri.parse(request[1])
        val address = client.inetAddress.hostAddress.orEmpty()
        val now = SystemClock.elapsedRealtime()
        if (url.path == "/") {
            reply(out, 200, context.assets.open("nlmusic_lan_room.html").bufferedReader().use { it.readText() }, "text/html; charset=utf-8"); return
        }
        val token = url.getQueryParameter("token").orEmpty()
        if (!token.matches(Regex("[a-f0-9]{32}"))) { reply(out, 403, "{}"); return }
        if (url.path == "/join") {
            if (token in rejected) { reply(out, 200, "{\"denied\":true}"); return }
            if (peers.size >= 24 && !peers.containsKey(token)) { reply(out, 429, "{}"); return }
            val name = url.getQueryParameter("name").orEmpty().take(60).ifBlank { "Guest" }
            val peer = peers.computeIfAbsent(token) { LanPeer(token, address, name) }
            if (peer.address != address) { reply(out, 403, "{}"); return }
            peer.seen = now
            reply(out, 200, JSONObject().put("approved", peer.approved).toString()); return
        }
        val peer = peers[token]
        if (peer == null || peer.address != address || !peer.approved) { reply(out, 403, "{}"); return }
        peer.seen = now
        when (url.path) {
            "/state" -> {
                peer.rtt = url.getQueryParameter("rtt")?.toLongOrNull()?.coerceIn(-1, 60000) ?: -1
                peer.drift = url.getQueryParameter("drift")?.toLongOrNull()?.coerceIn(-1, 60000) ?: -1
                val seq = url.getQueryParameter("seq")?.toLongOrNull() ?: -1
                if (seq >= 0 && seq > peer.sequence) {
                    if (peer.sequence >= 0) peer.missed += (seq - peer.sequence - 1).coerceIn(0, 10000)
                    peer.received++; peer.sequence = seq
                    if (peer.drift >= 0) { peer.measured++; if (peer.drift <= 150) peer.aligned++ }
                }
                val data = JSONObject(state.get())
                val sampled = data.optLong("sampledAt", now)
                data.remove("sampledAt")
                if (data.optBoolean("playing")) data.put("position", data.optLong("position") +
                    ((now - sampled).coerceIn(0, 1500) * data.optDouble("speed", 1.0)).toLong())
                reply(out, 200, data.toString())
            }
            "/audio" -> {
                val current = media.get()
                if (current == null || current.key != url.getQueryParameter("key")) { reply(out, 404, "{}"); return }
                if (current.uri.startsWith("content://")) local(out, peer, current, h["range"], request[0] == "HEAD")
                else remote(out, peer, current, h["range"], request[0] == "HEAD")
            }
            "/leave" -> { peers.remove(token, peer); reply(out, 200, "{}") }
            else -> reply(out, 404, "{}")
        }
    }

    private fun transfer(input: InputStream, out: OutputStream, peer: LanPeer, current: LanMedia, limit: Long) {
        val buffer = ByteArray(64 * 1024)
        var remaining = limit
        while (!closed && peers[peer.token] === peer && peer.approved && media.get() == current && remaining != 0L) {
            val count = input.read(buffer, 0, if (remaining < 0) buffer.size else minOf(remaining, buffer.size.toLong()).toInt())
            if (count <= 0) break
            out.write(buffer, 0, count)
            peer.bytes.addAndGet(count.toLong())
            if (remaining > 0) remaining -= count
        }
        out.flush()
    }

    private fun local(out: OutputStream, peer: LanPeer, current: LanMedia, range: String?, head: Boolean) {
        val uri = Uri.parse(current.uri)
        val resolver = context.contentResolver
        resolver.openAssetFileDescriptor(uri, "r")?.use { fd ->
            val size = fd.length
            val bounds = if (range == null) null else lanByteRange(range, size)
            if (range != null && bounds == null) {
                headers(out, 416, "text/plain", 0, if (size >= 0) "Content-Range: bytes */$size\r\n" else ""); return
            }
            val start = bounds?.first ?: 0L
            val count = bounds?.let { it.last - it.first + 1 } ?: size
            val type = resolver.getType(uri)?.takeIf { it.startsWith("audio/") } ?: "application/octet-stream"
            fd.createInputStream().use { stream ->
                var skipped = 0L
                while (skipped < start) {
                    val n = stream.skip(start - skipped)
                    if (n > 0) skipped += n else if (stream.read() < 0) return else skipped++
                }
                headers(out, if (bounds == null) 200 else 206, type, count,
                    (if (size >= 0) "Accept-Ranges: bytes\r\n" else "") +
                    (bounds?.let { "Content-Range: bytes ${it.first}-${it.last}/$size\r\n" } ?: ""))
                if (!head) transfer(stream, out, peer, current, count)
            }
        } ?: reply(out, 404, "{}")
    }

    private fun remote(out: OutputStream, peer: LanPeer, current: LanMedia, range: String?, head: Boolean) {
        // Only the currently playing, public source is eligible. No client-supplied URLs,
        // platform cookies or Authorization headers are forwarded.
        if (!SafeNet.validAudio(current.uri) || current.uri.contains(".m3u8", true)) { reply(out, 404, "{}"); return }
        val builder = okhttp3.Request.Builder().url(current.uri)
            .header("User-Agent", SourceTransport.MEDIA_USER_AGENT).header("Accept-Encoding", "identity")
        if (range != null) {
            if (!range.matches(Regex("bytes=[0-9]*-[0-9]*"))) { reply(out, 416, "{}"); return }
            builder.header("Range", range)
        }
        val host = Uri.parse(current.uri).host.orEmpty()
        MediaResponsePolicy.referer(current.platform, host)?.let { builder.header("Referer", it) }
        if (head) builder.head()
        SourceTransport.client(5000, 10000, redirects = true).newCall(builder.build()).execute().use { response ->
            val body = response.body
            val type = response.header("Content-Type").orEmpty().substringBefore(';').trim()
            if (response.code !in listOf(200, 206) || body == null ||
                !(type.startsWith("audio/") || type == "application/octet-stream")) {
                reply(out, 404, "{}"); return
            }
            val size = response.header("Content-Length")?.toLongOrNull() ?: -1L
            val contentRange = response.header("Content-Range")?.takeIf { it.matches(Regex("bytes [0-9]+-[0-9]+/[0-9]+")) }
            if (response.code == 206 && contentRange == null) { reply(out, 416, "{}"); return }
            headers(out, response.code, type, size,
                if (contentRange != null) "Content-Range: $contentRange\r\nAccept-Ranges: bytes\r\n" else "")
            if (!head) body.byteStream().use { transfer(it, out, peer, current, size) }
        }
    }
}

internal fun lanByteRange(header: String, size: Long): LongRange? {
    if (size <= 0) return null
    val m = Regex("bytes=([0-9]*)-([0-9]*)").matchEntire(header) ?: return null
    val a = m.groupValues[1]; val b = m.groupValues[2]
    if (a.isEmpty()) {
        val suffix = b.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return (size - suffix.coerceAtMost(size))..(size - 1)
    }
    val start = a.toLongOrNull()?.takeIf { it in 0 until size } ?: return null
    val end = if (b.isEmpty()) size - 1 else b.toLongOrNull()?.coerceAtMost(size - 1) ?: return null
    return if (end >= start) start..end else null
}
