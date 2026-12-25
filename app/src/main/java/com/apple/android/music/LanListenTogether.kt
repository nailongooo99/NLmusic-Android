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
    private var server: ServerSocket? = null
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
    var pairing by mutableStateOf("")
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

    fun host() {
        if (nsd == null || mode.isNotBlank()) return
        stopDiscovery()
        mode = "host"
        pairing = randomHex()
        val secret = pairing
        val epoch = ++generation
        message = "正在创建房间…"
        sampleJob = scope.launch {
            while (isActive) {
                val song = player.queueOriginTrack
                val data = JSONObject()
                if (song != null && !song.playableUri.startsWith("content://")) {
                    data.put("platform", song.platform.key).put("id", song.id.take(256))
                        .put("title", song.title.take(256)).put("artist", song.artist.take(256))
                        .put("position", player.positionForLyrics()).put("duration", player.duration)
                        .put("playing", player.playing && !player.buffering).put("sampledAt", SystemClock.elapsedRealtime())
                }
                sample.set(data.toString())
                delay(200)
            }
        }
        serverJob = scope.launch {
            try {
                val socket = withContext(Dispatchers.IO) { ServerSocket(0).apply { soTimeout = 1000 } }
                if (epoch != generation) { socket.close(); return@launch }
                server = socket
                val listener = object : NsdManager.RegistrationListener {
                    override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                        main.post { if (registration === this) { leave(); message = "房间发布失败 ($code)" } }
                    }
                    override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
                    override fun onServiceRegistered(info: NsdServiceInfo) {
                        main.post { if (registration === this) message = "主控已开启；可关闭此窗口后选歌" }
                    }
                    override fun onServiceUnregistered(info: NsdServiceInfo) {}
                }
                registration = listener
                nsd.registerService(NsdServiceInfo().apply {
                    serviceName = "NLmusic-" + randomHex().take(8)
                    serviceType = LAN_TYPE
                    port = socket.localPort
                }, NsdManager.PROTOCOL_DNS_SD, listener)
                withContext(Dispatchers.IO) {
                    while (isActive && !socket.isClosed) {
                        try {
                            socket.accept().use { peer ->
                                peer.soTimeout = 1500
                                if (!isLanAddress(peer.inetAddress)) return@use
                                val input = DataInputStream(peer.getInputStream())
                                val output = DataOutputStream(peer.getOutputStream())
                                val nonce = randomHex()
                                output.writeUTF(nonce); output.flush()
                                if (!sameSignature(input.readUTF(), lanSignature(secret, "join:$nonce"))) return@use
                                val state = JSONObject(sample.get())
                                val sampledAt = state.optLong("sampledAt", SystemClock.elapsedRealtime())
                                state.remove("sampledAt")
                                if (state.optBoolean("playing")) state.put("position",
                                    (state.optLong("position") + (SystemClock.elapsedRealtime() - sampledAt).coerceIn(0, 1000)).coerceAtLeast(0))
                                val payload = state.toString()
                                output.writeUTF(payload)
                                output.writeUTF(lanSignature(secret, "state:$nonce:$payload"))
                                output.flush()
                            }
                        } catch (_: java.io.IOException) { if (socket.isClosed) break }
                    }
                }
            } catch (c: CancellationException) { throw c }
            catch (_: Exception) { if (epoch == generation) { leave(); message = "创建房间失败，请检查网络权限" } }
        }
    }

    fun join(info: NsdServiceInfo, secret: String) {
        if (nsd == null || mode.isNotBlank() || !secret.matches(Regex("[a-f0-9]{32}"))) return
        stopDiscovery()
        mode = "guest"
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
                        if (address == null || !isLanAddress(address) || info.port !in 1..65535) { leave(); message = "设备地址无效"; return@post }
                        follow(address, info.port, secret, epoch)
                    }
                }
            })
        } catch (_: Exception) { leave(); message = "连接失败，请检查局域网权限" }
    }

    private fun follow(address: InetAddress, port: Int, secret: String, epoch: Int) {
        guestJob = scope.launch {
            var requested = ""
            var requestedAt = 0L
            var failures = 0
            var ownedTrack: MusicTrack? = null
            while (isActive && generation == epoch) {
                try {
                    val (data, rtt) = withContext(Dispatchers.IO) {
                        Socket().use { socket ->
                            socket.connect(InetSocketAddress(address, port), 1500)
                            socket.soTimeout = 1500
                            val input = DataInputStream(socket.getInputStream())
                            val output = DataOutputStream(socket.getOutputStream())
                            val nonce = input.readUTF()
                            require(nonce.matches(Regex("[a-f0-9]{32}")))
                            val start = SystemClock.elapsedRealtime()
                            output.writeUTF(lanSignature(secret, "join:$nonce")); output.flush()
                            val payload = input.readUTF()
                            require(sameSignature(input.readUTF(), lanSignature(secret, "state:$nonce:$payload")))
                            JSONObject(payload) to (SystemClock.elapsedRealtime() - start)
                        }
                    }
                    failures = 0
                    val id = data.optString("id")
                    val platform = Platform.entries.firstOrNull { it.key == data.optString("platform") }
                    if (id.isBlank() || platform == null) {
                        if (ownedTrack?.let { player.queueOriginTrack?.sameSong(it) } == true && player.playing) player.pause()
                        message = "主控暂无可同步的在线歌曲"
                    } else {
                        val key = "${platform.key}:$id"
                        val current = player.queueOriginTrack
                        val playing = data.optBoolean("playing")
                        if (current == null || current.id != id || current.platform != platform) {
                            if (requested != key || SystemClock.elapsedRealtime() - requestedAt > 20000) {
                                requested = key; requestedAt = SystemClock.elapsedRealtime()
                                val found = MusicApi.search(platform, "${data.optString("title")} ${data.optString("artist")}")
                                    .items.firstOrNull { it.id == id && it.platform == platform }
                                if (found != null) {
                                    ownedTrack = found
                                    player.setQueue(listOf(found)); player.requestTrack(found)
                                } else message = "本机未找到同一歌曲，或无可用音源"
                            }
                        } else if (!player.buffering && !MusicRuntime.resolving) {
                            ownedTrack = current
                            val desired = lanExpectedPosition(data.optLong("position"), playing, rtt, player.duration.toLong())
                            val drift = abs(player.positionForLyrics().toLong() - desired)
                            if (drift > 450) player.seekTo(desired)
                            if (playing && !player.playing) player.playCurrent()
                            else if (!playing && player.playing) player.pause()
                            message = "正在同播 · 校准前偏差 ${drift}ms · 网络往返 ${rtt}ms"
                        } else message = "等待本机音源缓冲…"
                    }
                } catch (c: CancellationException) { throw c }
                catch (_: Exception) {
                    failures++
                    message = "同步连接失败 ($failures)，请检查配对码与网络"
                    if (failures >= 3) {
                        if (ownedTrack?.let { player.queueOriginTrack?.sameSong(it) } == true && player.playing) player.pause()
                        leave(); message = "已断开主控，重新发现后可加入"; return@launch
                    }
                }
                delay(1000)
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
        mode = ""; pairing = ""; sample.set("{}"); message = ""
    }
}

@Composable
internal fun LanListenDialog(session: LanListenSession, onClose: () -> Unit) {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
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
            InfoNote("试验性：同一局域网中发现主控，通过配对码加入。每台设备独立解析有权播放的音源；网络、缓冲和音频输出延迟可能造成偏差。")
            if (!allowed()) AppButton(onClick = { permission.launch(LAN_PERMISSION) }) { Text("授权访问局域网") }
            if (session.message.isNotBlank()) InfoNote(session.message)
            if (session.mode == "host") {
                Text("主控配对码")
                androidx.compose.foundation.text.selection.SelectionContainer { Text(session.pairing) }
                AppButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("返回选歌") }
            } else if (session.mode.isBlank()) {
                AppButton(onClick = { session.host() }, enabled = allowed(), modifier = Modifier.fillMaxWidth()) { Text("设为主控设备") }
                AppButton(onClick = { session.stopDiscovery(); session.discover() }, enabled = allowed()) { Text("重新发现设备") }
                if (session.devices.isEmpty()) InfoNote("暂无可加入的主控设备")
                session.devices.forEach { device ->
                    AppListRow(device.serviceName, detail = if (selected?.serviceName == device.serviceName) "已选择" else null,
                        onClick = { selected = device })
                }
                AppTextField(code, { code = it.lowercase().filter { c -> c in "0123456789abcdef" }.take(32) },
                    placeholder = "输入主控的32位配对码", modifier = Modifier.fillMaxWidth())
                AppButton(onClick = { selected?.let { session.join(it, code) } },
                    enabled = allowed() && selected != null && code.length == 32, modifier = Modifier.fillMaxWidth()) { Text("加入同播") }
            }
            if (session.mode.isNotBlank()) AppButton(onClick = { session.leave(); if (allowed()) session.discover() },
                modifier = Modifier.fillMaxWidth()) { Text("退出同播") }
            AppButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("关闭窗口") }
        }
    }
}
