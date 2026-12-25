package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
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
    @Volatile var lastRateAt: Long = SystemClock.elapsedRealtime(),
    @Volatile var requestedBuffer: Int = LanSyncProtocol.MIN_BUFFER_MS)

internal fun lanPrivateAddress(address: InetAddress): Boolean =
    address.isSiteLocalAddress || address.isLinkLocalAddress ||
        (address.address.size == 16 && (address.address[0].toInt() and 0xfe) == 0xfc)

/** HTTP only serves the standalone landing page and performs the RFC6455 upgrade.
 *  No HTTP audio, Range requests, state polling or guest-supplied media URLs. */
internal class LanRoomSocket(private val context: Context) {
    val peers = ConcurrentHashMap<String, LanPeer>()
    val rejected = ConcurrentHashMap.newKeySet<String>()
    val state = AtomicReference("{}")
    val socket = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(6767)); soTimeout = 1000 }
    private val slots = Semaphore(24)
    private val active = ConcurrentHashMap.newKeySet<Socket>()
    private val connections = ConcurrentHashMap<String, Connection>()
    private val local = LanPcmPlayer { 0.0 }
    @Volatile private var closed = false
    @Volatile private var enabled = false
    @Volatile private var running = false
    private var epoch = 0
    private var seq = 0
    private var rate = 0
    private var channels = 0
    private var nextAt = 0.0
    private var targetDelay = LanSyncProtocol.MIN_BUFFER_MS
    private var lastBufferChange = 0.0
    private var pending = ByteArray(0)
    private var pendingCount = 0
    private var statePublished = ""

    @Synchronized fun setPlayback(share: Boolean, play: Boolean, discontinuity: Boolean) {
        if (enabled != share || running != play || discontinuity) resetAudio()
        enabled = share; running = play
    }

    @Synchronized fun resetAudio() {
        epoch++; seq = 0; nextAt = 0.0; pendingCount = 0
        local.reset(epoch)
        val reset = JSONObject().put("type", "reset").put("epoch", epoch).toString()
        connections.values.forEach { c ->
            c.queue.removeIf { it.opcode == 2 }
            if (c.peer.approved) c.text(reset)
        }
    }

    @Synchronized fun publishState(value: String) {
        if (value == statePublished) return
        statePublished = value; state.set(value)
        val payload = JSONObject(value).put("type", "state").toString()
        connections.values.filter { it.peer.approved }.forEach { it.text(payload) }
    }

    /** Called on the Media3 audio thread; never waits for a socket or AudioTrack. */
    @Synchronized fun capture(input: ByteBuffer, sampleRate: Int, channelCount: Int): Boolean {
        if (closed || !enabled || sampleRate !in 8000..192000 || channelCount !in 1..2) return false
        if (!running) return true
        if (rate != sampleRate || channels != channelCount) {
            resetAudio(); rate = sampleRate; channels = channelCount
        }
        val frameBytes = (rate / 50) * channels * 2
        if (input.remaining() % (channels * 2) != 0) return false
        if (pending.size != frameBytes) { pending = ByteArray(frameBytes); pendingCount = 0 }
        while (input.hasRemaining()) {
            val n = minOf(input.remaining(), frameBytes - pendingCount)
            input.get(pending, pendingCount, n); pendingCount += n
            if (pendingCount != frameBytes) continue
            val now = lanNow()
            val requested = peers.values.filter { it.approved }.maxOfOrNull { it.requestedBuffer }
                ?: LanSyncProtocol.MIN_BUFFER_MS
            // Rebase the common timeline together, not per-device; avoid
            // repeatedly interrupting playback for small RTT variations.
            val adapt = abs(requested - targetDelay) >= 80 && now - lastBufferChange > 5000
            if (nextAt < now + 30 || nextAt > now + 2200 || adapt) {
                if (nextAt != 0.0) resetAudio()
                targetDelay = requested.coerceIn(LanSyncProtocol.MIN_BUFFER_MS, LanSyncProtocol.MAX_BUFFER_MS)
                lastBufferChange = now
                nextAt = now + targetDelay
            }
            val frame = LanSyncProtocol.Frame(epoch, seq++, rate, channels, nextAt, pending.copyOf())
            nextAt += frame.durationMs()
            local.offer(frame)
            val packet = Packet(2, frame.encode())
            connections.values.filter { it.peer.approved }.forEach { it.send(packet) }
            pendingCount = 0
        }
        return true
    }

    fun close() {
        closed = true; enabled = false; local.close()
        runCatching { socket.close() }; active.forEach { runCatching { it.close() } }
        peers.clear(); rejected.clear(); connections.clear()
    }
    fun accept(): Socket? = try { socket.accept().also { it.soTimeout = 8000; it.tcpNoDelay = true } }
        catch (_: java.net.SocketTimeoutException) { null }

    fun approve(peer: LanPeer, accepted: Boolean) {
        val c = connections[peer.token] ?: return
        if (c.peer !== peer) return
        if (accepted) {
            peer.approved = true
            c.text(JSONObject().put("type", "approved").toString())
            c.text(JSONObject(state.get()).put("type", "state").toString())
        } else {
            if (rejected.size < 1024) rejected.add(peer.token)
            c.text("""{"type":"denied"}""")
            peers.remove(peer.token, peer)
            peer.approved = false
        }
    }

    fun handle(client: Socket) {
        if (closed || !lanPrivateAddress(client.inetAddress) || !slots.tryAcquire()) {
            client.close(); return
        }
        active.add(client)
        try { if (!closed) client.use { serve(it) } }
        catch (_: Exception) { /* isolated malformed request/disconnect */ }
        finally { active.remove(client); runCatching { client.close() }; slots.release() }
    }

    private fun line(input: InputStream): String {
        val b = java.io.ByteArrayOutputStream()
        while (b.size() < 8192) {
            val c = input.read()
            if (c < 0) throw EOFException()
            if (c == 10) return b.toString("UTF-8").trimEnd('\r')
            b.write(c)
        }
        throw IOException("HTTP line too long")
    }

    private fun serve(client: Socket) {
        val input = DataInputStream(BufferedInputStream(client.getInputStream()))
        val out = client.getOutputStream()
        val request = line(input).split(' ')
        if (request.size != 3 || request[0] != "GET" || request[2] != "HTTP/1.1") return
        val headers = mutableMapOf<String, String>()
        var complete = false
        var length = 0
        repeat(32) {
            if (!complete) {
                val l = line(input); length += l.length
                if (length > 16384) throw IOException("Header too large")
                if (l.isEmpty()) complete = true else if (':' in l) headers[l.substringBefore(':').lowercase(java.util.Locale.ROOT)] = l.substringAfter(':').trim()
                else throw IOException("Invalid header")
            }
        }
        if (!complete) return
        val url = Uri.parse(request[1])
        if (url.path == "/") {
            val data = context.assets.open("nlmusic_lan_room.html").use { it.readBytes() }
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${data.size}\r\n" +
                "Connection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n" +
                "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self' ws:\r\n\r\n").toByteArray())
            out.write(data); out.flush(); return
        }
        if (url.path != "/ws" || !headers["upgrade"].equals("websocket", true) ||
            headers["connection"]?.split(',')?.none { it.trim().equals("upgrade", true) } != false ||
            headers["sec-websocket-version"] != "13") return
        val key = headers["sec-websocket-key"] ?: return
        if (runCatching { Base64.decode(key, Base64.DEFAULT).size }.getOrDefault(0) != 16) return
        // Web clients may only upgrade from the room's own landing page.
        val origin = headers["origin"]
        if (origin != null && origin != "http://${headers["host"]}") return
        val token = url.getQueryParameter("token").orEmpty()
        if (!token.matches(Regex("[a-f0-9]{32}")) || token in rejected) return
        val address = client.inetAddress.hostAddress.orEmpty()
        val name = url.getQueryParameter("name").orEmpty().take(60).ifBlank { "Guest" }
        val peer = LanPeer(token, address, name)
        if (peers.putIfAbsent(token, peer) != null) return
        val accept = Base64.encodeToString(MessageDigest.getInstance("SHA-1")
            .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII)), Base64.NO_WRAP)
        val c = Connection(client, peer, out)
        connections[token] = c
        try {
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n").toByteArray())
            out.flush()
            c.start(); c.text("""{"type":"waiting"}""")
            while (!closed && !client.isClosed) {
                val packet = readClient(input)
                peer.seen = SystemClock.elapsedRealtime()
                when (packet.opcode) {
                    8 -> break
                    9 -> c.send(Packet(10, packet.data))
                    10 -> Unit
                    1 -> {
                        val msg = JSONObject(String(packet.data, Charsets.UTF_8))
                        when (msg.optString("type")) {
                            "clock" -> {
                                val t2 = lanNow(); val t1 = msg.optDouble("t1")
                                if (t1.isFinite()) c.text(JSONObject().put("type", "clock").put("t1", t1).put("t2", t2).put("t3", lanNow()).toString())
                            }
                            "metrics" -> if (peer.approved) {
                                peer.rtt = msg.optLong("rtt", -1).coerceIn(-1, 1500)
                                peer.drift = msg.optLong("drift", -1).coerceIn(-1, 3000)
                                peer.requestedBuffer = msg.optInt("buffer", 180).coerceIn(180, 800)
                                peer.missed = msg.optLong("dropped", 0).coerceIn(0, Int.MAX_VALUE.toLong())
                            }
                            "leave" -> break
                        }
                    }
                    else -> throw IOException("Unexpected client data")
                }
            }
        } finally {
            c.close(); connections.remove(token, c); peers.remove(token, peer)
        }
    }

    private data class Packet(val opcode: Int, val data: ByteArray)
    private class Connection(val socket: Socket, val peer: LanPeer, val out: OutputStream) {
        val queue = ArrayBlockingQueue<Packet>(128)
        fun start() { Thread({
            try {
                while (!socket.isClosed) {
                    val p = queue.poll(1, java.util.concurrent.TimeUnit.SECONDS) ?: continue
                    writeServer(out, p); peer.bytes.addAndGet(p.data.size.toLong())
                }
            } catch (_: Exception) { close() }
        }, "NLmusic-LAN-peer").apply { isDaemon = true; start() } }
        fun text(s: String) { send(Packet(1, s.toByteArray(Charsets.UTF_8))) }
        fun send(p: Packet) { if (!queue.offer(p)) close() }
        fun close() { runCatching { socket.close() }; queue.clear() }
    }

    companion object {
        private fun readClient(input: DataInputStream): Packet {
            val a = input.readUnsignedByte(); val b = input.readUnsignedByte()
            if (a and 0xf0 != 0x80 || b and 0x80 == 0) throw IOException("Invalid WS frame")
            val op = a and 15
            val n = when (val size = b and 127) { 126 -> input.readUnsignedShort(); 127 -> throw IOException("Oversize"); else -> size }
            if (n > 8192 || (op >= 8 && n > 125)) throw IOException("Oversize")
            val mask = ByteArray(4); input.readFully(mask)
            val data = ByteArray(n); input.readFully(data)
            for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
            return Packet(op, data)
        }
        private fun writeServer(out: OutputStream, p: Packet) {
            out.write(0x80 or p.opcode)
            val n = p.data.size
            if (n < 126) out.write(n) else { out.write(126); out.write(n ushr 8); out.write(n and 255) }
            out.write(p.data); out.flush()
        }
    }
}
