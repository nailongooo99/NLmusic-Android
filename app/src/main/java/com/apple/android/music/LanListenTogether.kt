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

private const val LAN_TYPE = "_nlmusic-v2._tcp."
private const val LAN_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
private fun randomHex(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }
    .joinToString("") { "%02x".format(it.toInt() and 255) }

private fun isLanAddress(address: InetAddress): Boolean = lanPrivateAddress(address)

@Suppress("DEPRECATION")
internal class LanListenSession(context: Context, private val player: AudioPlayer, private val scope: CoroutineScope) {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private var multicast: WifiManager.MulticastLock? = null
    private val main = Handler(Looper.getMainLooper())
    private val sample = AtomicReference("{}")
    private var server: LanRoomSocket? = null
    private val app = context.applicationContext
    val requests = mutableStateListOf<LanPeer>()
    val members = mutableStateListOf<String>()
    var webUrl by mutableStateOf("")
        private set
    private var guestSocket: okhttp3.WebSocket? = null
    private var guestPcm: LanPcmPlayer? = null
    private var guestClient: okhttp3.OkHttpClient? = null
    private var guestFocus: android.media.AudioFocusRequest? = null
    private var noisyReceiver: android.content.BroadcastReceiver? = null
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
                main.post { if (discovery === this) { message = app.getString(R.string.lan_discovery_failed, code); stopDiscovery() } }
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
        room.approve(peer, accepted)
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
                val room = withContext(Dispatchers.IO) { LanRoomSocket(app) }
                if (epoch != generation) { room.close(); return@launch }
                server = room; LanPcmBridge.room = room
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
                        main.post { if (registration === this) { leave(); message = app.getString(R.string.lan_registration_failed, code) } }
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
                    var lastKey = ""
                    var lastPosition = 0
                    var lastSample = lanNow()
                    while (isActive && generation == epoch) {
                        val song = player.track
                        val uri = song?.playableUri.orEmpty()
                        // Capture decoded PCM only; do not open another media URL or
                        // export platform credentials. Preview and non-1x playback stay local.
                        val eligible = song != null && uri.isNotBlank() &&
                            !PlaybackSources.isPreview(song) && player.playbackSpeed == 1f
                        val key = if (eligible && song != null) song.libraryKey else ""
                        val pos = player.positionForLyrics()
                        val stamp = lanNow()
                        val discontinuity = lastKey != key || kotlin.math.abs(pos - lastPosition) > (stamp - lastSample + 350)
                        val running = eligible && player.playing && !player.buffering
                        room.setPlayback(eligible, running, discontinuity)
                        val data = JSONObject()
                        if (eligible && song != null) {
                            data.put("key", key).put("platform", song.platform.key)
                                .put("id", song.id.take(256)).put("title", song.title.take(256)).put("artist", song.artist.take(256))
                                .put("position", pos).put("duration", player.duration)
                                .put("playing", running).put("sampledAt", stamp)
                        }
                        room.publishState(data.toString())
                        lastKey = key; lastPosition = pos; lastSample = stamp
                        val now = SystemClock.elapsedRealtime()
                        room.peers.values.forEach { peer ->
                            if (now - peer.seen > 30000) room.approve(peer, false)
                            else if (now - peer.lastRateAt >= 1000) {
                                val bytes = peer.bytes.get()
                                peer.rate = (bytes - peer.lastBytes) * 1000 / (now - peer.lastRateAt)
                                peer.lastBytes = bytes; peer.lastRateAt = now
                            }
                        }
                        val waiting = room.peers.values.filterNot { it.approved }.sortedBy { it.token }
                        if (requests.map { it.token } != waiting.map { it.token }) { requests.clear(); requests.addAll(waiting) }
                        val rows = room.peers.values.filter { it.approved }.sortedBy { it.token }.map {
                            "${it.name} (${it.address})\nRTT ${it.rtt} ms · ${it.drift} ms · ${it.rate / 1024} KiB/s · Buffer ${it.requestedBuffer} ms · Drop ${it.missed}"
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
        player.onLanGuestStop = { leave() }
        message = "正在连接主控…"
        val epoch = ++generation
        try {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) {
                    main.post { if (generation == epoch) { leave(); message = app.getString(R.string.lan_resolution_failed, code) } }
                }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val address = info.host
                    main.post {
                        if (generation != epoch) return@post
                        if (address == null || !isLanAddress(address) || info.port != 6767) { leave(); message = "设备地址无效"; return@post }
                        val host = address.hostAddress.orEmpty().substringBefore('%')
                        follow("ws://${if (host.contains(':')) "[$host]" else host}:6767", epoch)
                    }
                }
            })
        } catch (_: Exception) { leave(); message = "连接失败，请检查局域网权限" }
    }

    private fun follow(base: String, epoch: Int) {
        val token = randomHex()
        val clock = LanSyncProtocol.Clock()
        val pcm = LanPcmPlayer { clock.offset() }
        guestPcm = pcm
        val client = okhttp3.OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
            .followRedirects(false).followSslRedirects(false)
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .pingInterval(3, java.util.concurrent.TimeUnit.SECONDS).build()
        guestClient = client
        val url = android.net.Uri.parse("$base/ws").buildUpon()
            .appendQueryParameter("token", token)
            .appendQueryParameter("name", "${Build.MANUFACTURER} ${Build.MODEL}").build().toString()
        val request = okhttp3.Request.Builder().url(url).build()
        val approved = java.util.concurrent.atomic.AtomicBoolean(false)
        val audioReady = java.util.concurrent.atomic.AtomicBoolean(false)
        fun fail(text: String) {
            main.post { if (generation == epoch) { leave(); message = text } }
        }
        guestSocket = client.newWebSocket(request, object : okhttp3.WebSocketListener() {
            override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                val t4 = lanNow()
                val data = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (data.optString("type")) {
                    "clock" -> clock.add(data.optDouble("t1"), data.optDouble("t2"), data.optDouble("t3"), t4)
                    "approved" -> {
                        approved.set(true)
                        main.post { if (generation == epoch) {
                            if (!player.lanStartPcmService()) { leave(); message = "无法启动同播播放服务" }
                            else if (!requestGuestAudioFocus()) { leave(); message = "无法取得音频焦点" }
                            else { audioReady.set(true); message = "已加入同播" }
                        } }
                    }
                    "waiting" -> main.post { if (generation == epoch) message = "等待主控确认申请…" }
                    "denied" -> fail("主控拒绝了加入申请")
                    "reset" -> pcm.reset(data.optInt("epoch"))
                    "state" -> if (approved.get()) main.post {
                        if (generation != epoch) return@post
                        val platform = Platform.entries.firstOrNull { it.key == data.optString("platform") }
                        val track = if (platform != null && data.optString("key").isNotBlank())
                            MusicTrack(data.optString("id"), data.optString("title"), data.optString("artist"), platform,
                                duration = data.optLong("duration")) else null
                        player.lanPcmState(track, data.optLong("position").coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
                            data.optBoolean("playing") && clock.ready())
                    }
                }
            }
            override fun onMessage(webSocket: okhttp3.WebSocket, bytes: okio.ByteString) {
                if (!approved.get() || !audioReady.get() || !clock.ready()) return
                runCatching { LanSyncProtocol.Frame.decode(bytes.toByteArray()) }.getOrNull()?.let(pcm::offer)
            }
            override fun onClosing(webSocket: okhttp3.WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null); fail("已断开主控")
            }
            override fun onFailure(webSocket: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) {
                fail("同步连接失败")
            }
            override fun onClosed(webSocket: okhttp3.WebSocket, code: Int, reason: String) { fail("已断开主控") }
        })
        guestJob = scope.launch {
            while (isActive && generation == epoch) {
                guestSocket?.send(JSONObject().put("type", "clock").put("t1", lanNow()).toString())
                if (approved.get() && clock.ready()) {
                    guestSocket?.send(JSONObject().put("type", "metrics").put("rtt", clock.rtt().toLong())
                        .put("drift", pcm.driftMs).put("buffer", clock.bufferMs()).put("dropped", pcm.dropped).toString())
                    message = app.getString(R.string.lan_sync_status, clock.rtt().toLong(), pcm.driftMs)
                }
                delay(if (clock.ready()) 1000 else 150)
            }
        }
    }

    private fun requestGuestAudioFocus(): Boolean {
        val manager = app.getSystemService(android.media.AudioManager::class.java) ?: return false
        val focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener({ change ->
                if (change < 0 && mode == "guest") { leave(); message = "音频焦点已丢失" }
            }, main).build()
        if (manager.requestAudioFocus(focus) != android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        guestFocus = focus
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: android.content.Intent?) {
                if (intent?.action == android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY && mode == "guest") leave()
            }
        }
        return runCatching {
            app.registerReceiver(receiver, android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                Context.RECEIVER_NOT_EXPORTED)
            noisyReceiver = receiver; true
        }.getOrDefault(false)
    }

    fun leave() {
        generation++
        stopDiscovery()
        val listener = registration
        registration = null
        if (listener != null) runCatching { nsd?.unregisterService(listener) }
        if (LanPcmBridge.room === server) LanPcmBridge.room = null
        runCatching { server?.close() }
        server = null
        serverJob?.cancel(); serverJob = null
        sampleJob?.cancel(); sampleJob = null
        guestJob?.cancel(); guestJob = null
        guestSocket?.close(1000, "leave"); guestSocket = null
        guestPcm?.close(); guestPcm = null
        guestClient?.dispatcher?.executorService?.shutdown(); guestClient?.connectionPool?.evictAll(); guestClient = null
        guestFocus?.let { app.getSystemService(android.media.AudioManager::class.java)?.abandonAudioFocusRequest(it) }
        guestFocus = null
        noisyReceiver?.let { runCatching { app.unregisterReceiver(it) } }; noisyReceiver = null
        if (mode == "guest") { player.onLanGuestStop = null; player.endLanGuest() }
        webUrl = ""; requests.clear(); members.clear()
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
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InfoNote(stringResource(R.string.lan_note))
            if (!allowed()) AppButton(onClick = { permission.launch(LAN_PERMISSION) }) { Text(stringResource(R.string.lan_permission)) }
            if (session.message.isNotBlank()) InfoNote(localizedLabel(session.message))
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
                    Text(stringResource(R.string.lan_join_request, peer.name, peer.address))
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
