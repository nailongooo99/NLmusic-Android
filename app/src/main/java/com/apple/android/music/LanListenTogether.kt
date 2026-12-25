package com.apple.android.music

import android.content.Context
import android.net.wifi.WifiManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.ServerSocket
import java.net.Socket
import java.net.InetSocketAddress
import java.net.InetAddress
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

private const val LAN_TYPE = "_nlmusic._tcp."
private const val LAN_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
private fun randomHex(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }
    .joinToString("") { "%02x".format(it.toInt() and 255) }

internal fun lanSignature(secret: String, message: String): String =
    Mac.getInstance("HmacSHA256").apply {
        init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    }.doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

private fun isLanAddress(address: InetAddress): Boolean =
    address.isSiteLocalAddress || address.isLinkLocalAddress ||
        (address.address.size == 16 && (address.address[0].toInt() and 0xfe) == 0xfc)

private fun sameSignature(a: String, b: String): Boolean =
    MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

internal fun lanExpectedPosition(position: Long, playing: Boolean, roundTripMs: Long,
    duration: Long): Int = (position.coerceIn(0, Int.MAX_VALUE.toLong()) + if (playing) roundTripMs.coerceIn(0, 3000) / 2 else 0L)
    .coerceAtMost(if (duration > 0L) duration else Int.MAX_VALUE.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

@Suppress("DEPRECATION")
internal class LanListenSession(context: Context, private val player: AudioPlayer, private val scope: CoroutineScope) {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private var multicast: WifiManager.MulticastLock? = null
    private val main = Handler(Looper.getMainLooper())
    private val sample = AtomicReference("{}")
    private var server: LanRoomHttp? = null
    private val app = context.applicationContext
    val requests = mutableStateListOf<LanPeer>()
    val members = mutableStateListOf<String>()
    var webUrl by mutableStateOf("")
        private set
    private var guestEndpoint = ""
    private var guestToken = ""
    private var serverJob: Job? = null
    private var sampleJob: Job? = null
    private var guestJob: Job? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var generation = 0
    val devices = mutableStateListOf<NsdServiceInfo>()
    var mode by mutableStateOf("")
        private set
    var message by mutableStateOf("")
        private set


    fun discover() {
        if (nsd == null || discovery != null || mode.isNotBlank()) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) {
                main.post { if (discovery === this) { message = "设备发现失败 ($code)"; stopDiscovery() } }
            }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                main.post {
                    if (discovery === this && devices.none { it.serviceName == service.serviceName }) devices.add(service)
                }
            }
            override fun onServiceLost(service: NsdServiceInfo) {
                main.post { if (discovery === this) devices.removeAll { it.serviceName == service.serviceName } }
            }
        }
        discovery = listener
        try {
            multicast = wifi?.createMulticastLock("NLmusic-LAN-discovery")?.apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) { multicast = null }
        try { nsd.discoverServices(LAN_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
        catch (_: Exception) { message = "无法发现局域网设备，请检查网络及权限"; stopDiscovery() }
    }

    fun stopDiscovery() {
        val listener = discovery ?: return
        discovery = null
        runCatching { multicast?.let { if (it.isHeld) it.release() } }; multicast = null
        runCatching { nsd?.stopServiceDiscovery(listener) }
        devices.clear()
    }

    fun approve(peer: LanPeer, accepted: Boolean) {
        val room = server ?: return
        if (room.peers[peer.token] !== peer) return
        if (accepted) peer.approved = true else {
            if (room.rejected.size < 1024) room.rejected.add(peer.token)
            room.peers.remove(peer.token, peer)
        }
        requests.remove(peer)
    }

    fun host() {
        if (nsd == null || mode.isNotBlank()) return
        stopDiscovery()
        mode = "host"
        val epoch = ++generation
        message = "正在创建房间…"
        serverJob = scope.launch {
            try {
                val room = withContext(Dispatchers.IO) { LanRoomHttp(app) }
                if (epoch != generation) { room.close(); return@launch }
                server = room
                val address = withContext(Dispatchers.IO) {
                    val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
                    cm?.allNetworks?.asSequence()?.filter { network ->
                        val caps = cm.getNetworkCapabilities(network)
                        caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true ||
                            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) == true
                    }?.mapNotNull { cm.getLinkProperties(it) }
                        ?.flatMap { it.linkAddresses.asSequence() }?.map { it.address }
                        ?.firstOrNull { it is java.net.Inet4Address && lanPrivateAddress(it) }?.hostAddress.orEmpty()
                }
                webUrl = if (address.isBlank()) "" else "http://$address:6767/"
                val listener = object : NsdManager.RegistrationListener {
                    override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                        main.post { if (registration === this) { leave(); message = "房间发布失败 ($code)" } }
                    }
                    override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
                    override fun onServiceRegistered(info: NsdServiceInfo) {
                        main.post { if (registration === this) message = "主控已开启；新设备需确认加入" }
                    }
                    override fun onServiceUnregistered(info: NsdServiceInfo) {}
                }
                registration = listener
                nsd.registerService(NsdServiceInfo().apply {
                    serviceName = "NLmusic-" + randomHex().take(8)
                    serviceType = LAN_TYPE
                    port = 6767
                }, NsdManager.PROTOCOL_DNS_SD, listener)
                sampleJob = scope.launch {
                    var lastMedia: LanMedia? = null
                    while (isActive && generation == epoch) {
                        val song = player.track
                        val uri = song?.playableUri.orEmpty()
                        val eligible = song != null && (uri.startsWith("content://") ||
                            (SafeNet.validAudio(uri) && !PlaybackSources.isPreview(song) && !uri.contains(".m3u8", true)))
                        val data = JSONObject()
                        if (eligible && song != null) {
                            val previous = lastMedia
                            val media = if (previous != null && previous.uri == uri && previous.platform == song.platform) previous
                                else LanMedia(randomHex(), uri, song.platform)
                            lastMedia = media; room.media.set(media)
                            data.put("key", media.key).put("platform", song.platform.key)
                                .put("id", song.id.take(256)).put("title", song.title.take(256)).put("artist", song.artist.take(256))
                                .put("position", player.positionForLyrics()).put("duration", player.duration)
                                .put("speed", player.playbackSpeed.toDouble())
                                .put("playing", player.playing && !player.buffering).put("sampledAt", SystemClock.elapsedRealtime())
                        } else { lastMedia = null; room.media.set(null) }
                        room.state.set(data.toString())
                        val now = SystemClock.elapsedRealtime()
                        room.peers.values.forEach { peer ->
                            if (now - peer.seen > 30000) room.peers.remove(peer.token, peer)
                            else if (now - peer.lastRateAt >= 1000) {
                                val bytes = peer.bytes.get()
                                peer.rate = (bytes - peer.lastBytes) * 1000 / (now - peer.lastRateAt)
                                peer.lastBytes = bytes; peer.lastRateAt = now
                            }
                        }
                        val waiting = room.peers.values.filterNot { it.approved }.sortedBy { it.token }
                        if (requests.map { it.token } != waiting.map { it.token }) { requests.clear(); requests.addAll(waiting) }
                        val rows = room.peers.values.filter { it.approved }.sortedBy { it.token }.map {
                            val loss = if (it.received + it.missed == 0L) "—" else "${it.missed * 100 / (it.received + it.missed)}%"
                            val sync = if (it.measured == 0L) "—" else "${it.aligned * 100 / it.measured}%"
                            "${it.name} (${it.address})\nRTT ${it.rtt} ms · 偏差 ${it.drift} ms · ${it.rate / 1024} KiB/s · 状态请求缺失 $loss · 150ms 内对齐率 $sync"
                        }
                        if (members.toList() != rows) { members.clear(); members.addAll(rows) }
                        delay(100)
                    }
                }
                withContext(Dispatchers.IO) {
                    while (isActive && !room.socket.isClosed) {
                        val peer = room.accept() ?: continue
                        launch { room.handle(peer) }
                    }
                }
            } catch (c: CancellationException) { throw c }
            catch (_: Exception) { if (epoch == generation) { leave(); message = "创建房间失败，请检查网络权限或 6767 端口" } }
        }
    }

    fun join(info: NsdServiceInfo) {
        if (nsd == null || mode.isNotBlank()) return
        stopDiscovery()
        mode = "guest"
        player.beginLanGuest()
        message = "正在连接主控…"
        val epoch = ++generation
        try {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) {
                    main.post { if (generation == epoch) { leave(); message = "无法解析房间 ($code)" } }
                }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val address = info.host
                    main.post {
                        if (generation != epoch) return@post
                        if (address == null || !isLanAddress(address) || info.port != 6767) { leave(); message = "设备地址无效"; return@post }
                        val host = address.hostAddress.orEmpty().substringBefore('%')
                        follow("http://${if (host.contains(':')) "[$host]" else host}:6767", epoch)
                    }
                }
            })
        } catch (_: Exception) { leave(); message = "连接失败，请检查局域网权限" }
    }

    private fun endpoint(base: String, path: String, token: String, extra: Map<String, String> = emptyMap()): String =
        android.net.Uri.parse("$base/$path").buildUpon().appendQueryParameter("token", token).apply {
            extra.forEach { (k, v) -> appendQueryParameter(k, v) }
        }.build().toString()

    private suspend fun json(url: String): JSONObject = withContext(Dispatchers.IO) {
        val connection = java.net.URL(url).openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection
        try {
            connection.connectTimeout = 1800; connection.readTimeout = 1800
            connection.instanceFollowRedirects = false
            require(connection.responseCode == 200)
            val bytes = connection.inputStream.use { InteractionNetworkGate.readLimited(it, 16384, false) }
            require(bytes.size <= 16384)
            JSONObject(String(bytes, Charsets.UTF_8))
        } finally { connection.disconnect() }
    }

    private fun follow(base: String, epoch: Int) {
        val token = randomHex()
        guestEndpoint = base; guestToken = token
        guestJob = scope.launch {
            var approved = false
            var key = ""
            var failures = 0
            var seq = 0L; var rtt = -1L; var drift = -1L
            while (isActive && generation == epoch) {
                try {
                    if (!approved) {
                        val response = json(endpoint(base, "join", token, mapOf("name" to "${Build.MANUFACTURER} ${Build.MODEL}")))
                        if (response.optBoolean("denied")) { leave(); message = "主控拒绝了加入申请"; return@launch }
                        approved = response.optBoolean("approved")
                        message = if (approved) "已加入同播" else "等待主控确认申请…"
                        if (!approved) { delay(500); continue }
                    }
                    val start = SystemClock.elapsedRealtime()
                    val data = json(endpoint(base, "state", token, mapOf("seq" to (seq++).toString(), "rtt" to rtt.toString(), "drift" to drift.toString())))
                    rtt = SystemClock.elapsedRealtime() - start
                    failures = 0
                    val newKey = data.optString("key")
                    val platform = Platform.entries.firstOrNull { it.key == data.optString("platform") }
                    if (newKey.isBlank() || platform == null) {
                        player.lanPause(); message = "主控暂无可共享的音频"; key = ""
                    } else {
                        val playing = data.optBoolean("playing")
                        val speed = data.optDouble("speed", 1.0).coerceIn(.5, 2.0)
                        val desired = lanExpectedPosition(data.optLong("position"), playing, (rtt * speed).toLong(), data.optLong("duration"))
                        if (key != newKey || player.lanNeedsReload()) {
                            val track = MusicTrack(data.optString("id"), data.optString("title"), data.optString("artist"), platform,
                                duration = data.optLong("duration"), playableUri = endpoint(base, "audio", token, mapOf("key" to newKey)))
                            if (player.lanLoad(track, desired, playing)) key = newKey
                        } else if (!player.buffering) {
                            val delta = desired - player.positionForLyrics()
                            drift = abs(delta.toLong())
                            player.lanCorrect(desired, delta, playing, speed.toFloat())
                            message = "正在同播 · 偏差 ${drift}ms · RTT ${rtt}ms"
                        }
                    }
                } catch (c: CancellationException) { throw c }
                catch (_: Exception) {
                    player.lanPause(); failures++
                    message = "同步连接失败 ($failures)"
                    if (failures >= 5) { leave(); message = "已断开主控"; return@launch }
                }
                delay(300)
            }
        }
    }

    fun leave() {
        generation++
        stopDiscovery()
        val listener = registration
        registration = null
        if (listener != null) runCatching { nsd?.unregisterService(listener) }
        runCatching { server?.close() }
        server = null
        serverJob?.cancel(); serverJob = null
        sampleJob?.cancel(); sampleJob = null
        guestJob?.cancel(); guestJob = null
        if (mode == "guest") {
            player.endLanGuest()
            val base = guestEndpoint; val token = guestToken
            if (base.isNotBlank() && token.isNotBlank()) scope.launch { runCatching { json(endpoint(base, "leave", token)) } }
        }
        guestEndpoint = ""; guestToken = ""; webUrl = ""; requests.clear(); members.clear()
        mode = ""; sample.set("{}"); message = ""
    }
}

@Composable
internal fun LanListenDialog(session: LanListenSession, onClose: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf<NsdServiceInfo?>(null) }
    var permissionGranted by remember { mutableStateOf(Build.VERSION.SDK_INT < 37 ||
        context.checkSelfPermission(LAN_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    fun allowed(): Boolean = permissionGranted
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        if (granted) session.discover()
    }
    DisposableEffect(session) {
        if (allowed()) session.discover()
        onDispose { session.stopDiscovery() }
    }
    AppAlertDialog(onDismissRequest = onClose, title = stringResource(R.string.lan_listen), fixedHeader = true) {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InfoNote(stringResource(R.string.lan_note))
            if (!allowed()) AppButton(onClick = { permission.launch(LAN_PERMISSION) }) { Text(stringResource(R.string.lan_permission)) }
            if (session.message.isNotBlank()) InfoNote(session.message)
            if (session.mode == "host") {
                if (session.webUrl.isNotBlank()) {
                    Text(stringResource(R.string.lan_scan_qr))
                    val bitmap = remember(session.webUrl) {
                        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(session.webUrl, com.google.zxing.BarcodeFormat.QR_CODE, 320, 320)
                        android.graphics.Bitmap.createBitmap(320, 320, android.graphics.Bitmap.Config.ARGB_8888).apply {
                            for (y in 0 until 320) for (x in 0 until 320) setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                        }
                    }
                    Image(bitmap.asImageBitmap(), stringResource(R.string.lan_scan_qr), Modifier.size(180.dp))
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(session.webUrl) }
                }
                session.requests.forEach { peer ->
                    Text("${peer.name} (${peer.address}) 请求加入")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppButton(onClick = { session.approve(peer, true) }) { Text(stringResource(R.string.lan_approve)) }
                        AppButton(onClick = { session.approve(peer, false) }) { Text(stringResource(R.string.lan_reject)) }
                    }
                }
                Text(stringResource(R.string.lan_members, session.members.size))
                session.members.forEach { InfoNote(it) }
                InfoNote(stringResource(R.string.lan_metrics_note))
                AppButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.lan_back)) }
            } else if (session.mode.isBlank()) {
                AppButton(onClick = { session.host() }, enabled = allowed(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.lan_host)) }
                AppButton(onClick = { session.stopDiscovery(); session.discover() }, enabled = allowed()) { Text(stringResource(R.string.lan_discover)) }
                if (session.devices.isEmpty()) InfoNote(stringResource(R.string.lan_no_host))
                session.devices.forEach { device ->
                    AppListRow(device.serviceName, detail = if (selected?.serviceName == device.serviceName) stringResource(R.string.ui_selected) else null,
                        onClick = { selected = device })
                }
                AppButton(onClick = { selected?.let { session.join(it) } },
                    enabled = allowed() && selected != null, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.lan_join)) }
            }
            if (session.mode.isNotBlank()) AppButton(onClick = { session.leave(); if (allowed()) session.discover() },
                modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.lan_leave)) }
            AppButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.lan_close)) }
        }
    }
}
