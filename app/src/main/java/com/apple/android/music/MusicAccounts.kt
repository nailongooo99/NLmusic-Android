package com.apple.android.music

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Credentials stay isolated by provider and are encrypted with a device Keystore key. */
internal enum class MusicAccountProvider(val id: String, val title: String) {
    NETEASE("netease", "网易云音乐"),
    QQ("qq", "QQ音乐"),
    KUGOU("kugou", "酷狗音乐"),
    QISHUI("qishui", "汽水音乐"),
}

internal data class MusicAccountSummary(
    val provider: MusicAccountProvider,
    val enabled: Boolean,
    val hasSession: Boolean,
    val accountLabel: String,
    val neteaseProfile: NeteaseAccountProfile? = null,
)

/** Identity-only class: do not expose credentials through toString or logs. */
internal class QishuiReportAccount(val cookie: String, val userId: String)

/** Never exposes cookies through Compose state, saved state, or data-class toString(). */
internal class MusicAccountVault(private val context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("music_accounts_secure_v1", Context.MODE_PRIVATE)
    private val alias = "com.apple.android.music.account-cookie.v1"
    private var activeKeyAlias = prefs.getString("key_alias", alias) ?: alias
    private var unreadablePayload: String? = null
    private var unreadableAlias: String? = null
    private val records = mutableMapOf<MusicAccountProvider, Record>()
    // Inactive credentials are never published to provider clients. They are encrypted
    // in the same atomic document as the active records, keyed by provider and verified ID.
    private val inactive = mutableMapOf<Pair<MusicAccountProvider, String>, Record>()
    private val inactiveState = mutableStateMapOf<MusicAccountProvider, List<NeteaseAccountProfile>>()
    private val maxAccountsPerProvider = 20
    internal fun savedAccounts(provider: MusicAccountProvider): List<NeteaseAccountProfile> =
        inactiveState[provider].orEmpty()
    private var signerConfig: QishuiSignerConfig? = null
    private var signerActive by mutableStateOf(false)
    private class Record(val cookie: String, val enabled: Boolean, val label: String,
                         val profile: NeteaseAccountProfile? = null) {
        fun withEnabled(value: Boolean) = Record(cookie, value, label, profile)
    }
    var neteaseLibrary by mutableStateOf(NeteaseAccountLibrary())
        private set
    var qishuiLibrary by mutableStateOf(NeteaseAccountLibrary())
        private set
    private val additionalLibraries = mutableStateMapOf<MusicAccountProvider, NeteaseAccountLibrary>()
    private var biliLibrary by mutableStateOf(NeteaseAccountLibrary())
    private var biliOwner = ""
    private var cloudRevision by mutableIntStateOf(0)
    private var biliSyncRevision by mutableIntStateOf(0)
    fun biliHistoryEnabled(): Boolean {
        biliSyncRevision
        val id = BilibiliProvider.accountProfile?.id ?: return false
        return prefs.getBoolean("bili_history:$id", true)
    }
    fun setBiliHistoryEnabled(enabled: Boolean) {
        val id = BilibiliProvider.accountProfile?.id ?: return
        prefs.edit().putBoolean("bili_history:$id", enabled).apply()
        if (!enabled) biliLibrary = biliLibrary.copy(history = emptyList())
        biliSyncRevision++
    }
    fun cloudVisible(provider: MusicAccountProvider): Boolean {
        cloudRevision // observe changes without exposing a credential
        val id = state[provider]?.neteaseProfile?.id ?: return false
        return state[provider]?.enabled == true && prefs.getBoolean("show_cloud:${provider.id}:$id", true)
    }
    fun setCloudVisible(provider: MusicAccountProvider, value: Boolean) {
        val id = records[provider]?.profile?.id ?: return
        prefs.edit().putBoolean("show_cloud:${provider.id}:$id", value).apply()
        cloudRevision++
    }
    val kugouCloudCount: Int? get() = additionalLibraries[MusicAccountProvider.KUGOU]?.cloudCount
    internal fun kugouOwner(): NeteaseFeatureOwner? {
        val record = records[MusicAccountProvider.KUGOU]?.takeIf { it.enabled } ?: return null
        val id = record.profile?.id ?: return null
        return NeteaseFeatureOwner(id, record.cookie, record)
    }
    internal fun ownsKugou(owner: NeteaseFeatureOwner): Boolean = records[MusicAccountProvider.KUGOU] === owner.token

    val combinedLibrary: NeteaseAccountLibrary by derivedStateOf {
            val snapshots = listOf(MusicAccountProvider.NETEASE to neteaseLibrary,
                MusicAccountProvider.QISHUI to qishuiLibrary) + additionalLibraries.entries.map { it.key to it.value }
            NeteaseAccountLibrary(
                (snapshots.flatMap { it.second.playlists } + biliLibrary.playlists).distinctBy { "${it.platform.key}:${it.id}" },
                (snapshots.flatMap { it.second.history } + biliLibrary.history).distinctBy {
                    "${it.track.platform.key}:${it.track.id}:${it.playedAtMs}"
                }.sortedByDescending { it.playedAtMs },
                snapshots.mapNotNull { (provider, library) ->
                    library.status.takeIf(String::isNotBlank)?.let { "${provider.title}：$it" }
                }.plus(biliLibrary.status.takeIf { it.isNotBlank() }?.let { if (it.startsWith("哔哩哔哩")) it else "哔哩哔哩：$it" }.orEmpty()).filter { it.isNotBlank() }.joinToString("\n"),
                snapshots.flatMap { it.second.ranks }, neteaseLibrary.cloudCount)
        }
    companion object {
        // Only the process-local verified credential snapshot is visible to the Qishui catalog.
        // Never expose it in a data class, log, UI state, backup, or external source script.
        @Volatile private var qishuiReportAccount: QishuiReportAccount? = null
        internal fun reportAccount(): QishuiReportAccount? = qishuiReportAccount
        @Volatile private var activeQishuiCookie: String? = null
        @Volatile private var activeSigner: QishuiSignerSession? = null
        internal fun signerFor(cookie: String): QishuiSignerSession? =
            activeSigner?.takeIf { it.cookie == cookie && activeQishuiCookie == cookie }
        @Volatile private var additionalCredentials: Map<MusicAccountProvider, String> = emptyMap()
        @Volatile internal var sessionRevision: Long = 0L
            private set
        internal fun qishuiSession(): String? = activeQishuiCookie
        internal fun verifiedSession(provider: MusicAccountProvider): String? =
            if (provider == MusicAccountProvider.QISHUI) activeQishuiCookie else additionalCredentials[provider]
    }
    private val state = mutableStateMapOf<MusicAccountProvider, MusicAccountSummary>()

    init {
        // Remove only the retired scanner's local device preferences. Other
        // provider accounts and the shared public KuGou music catalog are untouched.
        runCatching { context.applicationContext.deleteSharedPreferences("kugou_qr_device_v1") }
        load()
        BilibiliProvider.initialize(context.applicationContext)
    }

    private val avatarPrefs = context.applicationContext.getSharedPreferences("account_avatar_display", Context.MODE_PRIVATE)
    var avatarChoice by mutableStateOf(avatarPrefs.getString("platform", "auto") ?: "auto")
        private set
    fun selectAvatar(key: String) {
        if (key !in setOf("auto", "wy", "tx", "qs", "bili")) return
        avatarPrefs.edit().putString("platform", key).apply()
        avatarChoice = key
    }
    fun avatarProfiles(): List<Pair<Platform, NeteaseAccountProfile>> {
        val ordered = listOf(MusicAccountProvider.NETEASE to Platform.NETEASE,
            MusicAccountProvider.QQ to Platform.QQ, MusicAccountProvider.QISHUI to Platform.QISHUI)
        return ordered.mapNotNull { (provider, platform) ->
            state[provider]?.takeIf { it.hasSession && it.enabled }?.neteaseProfile
                ?.takeIf { SafeNet.validHttps(it.avatar) }?.let { platform to it }
        } + listOfNotNull(BilibiliProvider.accountProfile?.takeIf { BilibiliProvider.loggedIn && SafeNet.validHttps(it.avatar) }
            ?.let { Platform.BILIBILI to it })
    }
    fun entryAvatar(): Pair<Platform, NeteaseAccountProfile>? {
        val available = avatarProfiles()
        return available.firstOrNull { it.first.key == avatarChoice } ?: available.firstOrNull()
    }

    fun accounts(): List<MusicAccountSummary> = MusicAccountProvider.entries.map { provider ->
        state[provider] ?: MusicAccountSummary(provider, false, false, "未登录")
    }

    /** Only verified accounts can be archived/switchable. Re-login to the same ID
     * replaces its credential instead of creating a duplicate. */
    private fun installRecord(provider: MusicAccountProvider, next: Record,
        nextSigner: QishuiSignerConfig? = signerConfig) {
        val id = next.profile?.id?.takeIf { it.isNotBlank() && it != "0" }
            ?: throw AccountLoginError("平台未返回有效账号标识")
        val previous = records[provider]
        val oldInactive = inactive.toMap()
        val oldSigner = signerConfig
        val previousId = previous?.profile?.id
        try {
            val planned = AccountArchivePolicy.plan(inactive, provider, previous, previousId,
                id, maxAccountsPerProvider)
            inactive.clear(); inactive.putAll(planned)
            records[provider] = next
            signerConfig = nextSigner
            persist()
        } catch (error: Exception) {
            inactive.clear(); inactive.putAll(oldInactive)
            if (previous == null) records.remove(provider) else records[provider] = previous
            signerConfig = oldSigner
            publish()
            throw error
        }
        if (previousId != id) {
            clearLibrary(provider)
            MusicRuntime.onAccountSessionChanged(provider)
        }
    }

    private fun clearLibrary(provider: MusicAccountProvider) {
        when (provider) {
            MusicAccountProvider.NETEASE -> neteaseLibrary = NeteaseAccountLibrary()
            MusicAccountProvider.QISHUI -> qishuiLibrary = NeteaseAccountLibrary()
            else -> additionalLibraries.remove(provider)
        }
    }

    fun switchAccount(provider: MusicAccountProvider, id: String) {
        val saved = inactive[provider to id] ?: return
        // Signer/reporting consent is never inherited across users.
        installRecord(provider, saved.withEnabled(true),
            if (provider == MusicAccountProvider.QISHUI) null else signerConfig)
    }

    fun removeSavedAccount(provider: MusicAccountProvider, id: String) {
        val key = provider to id
        val previous = inactive.remove(key) ?: return
        try { persist() } catch (error: Exception) {
            inactive[key] = previous
            publish()
            throw error
        }
    }

    /** Capture a verified, enabled account, never expose its cookie in a UI data class. */
    internal fun neteaseOwner(): NeteaseFeatureOwner? {
        val record = records[MusicAccountProvider.NETEASE]?.takeIf { it.enabled } ?: return null
        val uid = record.profile?.id?.takeIf { it.matches(Regex("[1-9][0-9]{0,19}")) } ?: return null
        return NeteaseFeatureOwner(uid, record.cookie, record)
    }
    internal fun ownsNetease(owner: NeteaseFeatureOwner): Boolean =
        records[MusicAccountProvider.NETEASE] === owner.token

    fun isEnabled(provider: MusicAccountProvider): Boolean = records[provider]?.enabled == true
    fun sessionCookie(provider: MusicAccountProvider): String? =
        records[provider]?.takeIf { it.enabled }?.cookie

    fun setEnabled(provider: MusicAccountProvider, enabled: Boolean) {
        val existing = records[provider] ?: return
        if (existing.enabled == enabled) return
        records[provider] = existing.withEnabled(enabled)
        try { persist() } catch (error: Exception) {
            records[provider] = existing
            publish()
            throw error
        }
        if (!enabled) clearLibrary(provider)
        MusicRuntime.onAccountSessionChanged(provider)
    }

    fun remove(provider: MusicAccountProvider) {
        val previous = records.remove(provider)
        val previousSigner = signerConfig
        if (provider == MusicAccountProvider.QISHUI) signerConfig = null
        try { persist() } catch (error: Exception) {
            if (previous != null) records[provider] = previous
            signerConfig = previousSigner
            publish()
            throw error
        }
        clearLibrary(provider)
        MusicRuntime.onAccountSessionChanged(provider)
    }

    fun signerEndpoint(): String = signerConfig?.endpoint ?: QishuiSignerConfig.PUBLIC_ENDPOINT
    fun signerEnabled(): Boolean = signerActive
    fun signerHasToken(): Boolean = signerConfig != null
    fun signerHasBundledToken(endpoint: String): Boolean =
        QishuiSignerConfig.normalizeEndpoint(endpoint)?.let {
            QishuiSignerConfig.bundledPublicToken(it).isNotEmpty()
        } ?: false

    fun configureQishuiSigner(endpoint: String, tokenInput: String) {
        val record = records[MusicAccountProvider.QISHUI]?.takeIf { it.enabled && it.profile != null }
            ?: throw AccountLoginError("请先登录并启用汽水账号")
        val owner = record.profile?.id?.takeIf { it.isNotBlank() }
            ?: throw AccountLoginError("汽水账号尚未验证")
        val url = QishuiSignerConfig.normalizeEndpoint(endpoint)
            ?: throw AccountLoginError("签名地址无效：请使用公共服务原地址或 HTTPS 自建服务")
        val previous = signerConfig
        val token = tokenInput.trim().ifBlank {
            previous?.takeIf { it.endpoint == url && it.ownerId == owner }?.token
                ?: QishuiSignerConfig.bundledPublicToken(url)
        }
        if (!QishuiSignerConfig.validToken(token))
            throw AccountLoginError("请输入你本人获授权的签名服务 Token")
        val device = QishuiProvider.localReportingDevice(context)?.first
            ?: throw AccountLoginError("缺少本机汽水设备身份，请重新扫码")
        if (!QishuiSignerConfig.validDevice(device)) throw AccountLoginError("设备标识无效，请重新扫码")
        signerConfig = QishuiSignerConfig(url, token, owner, device)
        try { persist() } catch (error: Exception) {
            signerConfig = previous
            publish()
            throw error
        }
    }

    fun disableQishuiSigner() {
        val previous = signerConfig
        signerConfig = null
        try { persist() } catch (error: Exception) {
            signerConfig = previous
            publish()
            throw error
        }
    }

    fun clearHistorySnapshot(provider: MusicAccountProvider) {
        when (provider) {
            MusicAccountProvider.NETEASE -> neteaseLibrary = neteaseLibrary.copy(history = emptyList())
            MusicAccountProvider.QISHUI -> qishuiLibrary = qishuiLibrary.copy(history = emptyList())
            else -> additionalLibraries[provider]?.let { additionalLibraries[provider] = it.copy(history = emptyList(), ranks = emptyList()) }
        }
    }
    fun qishuiReportingEnabled(): Boolean = QishuiProvider.reportingEnabled(context)
    fun setQishuiReportingEnabled(enabled: Boolean) = QishuiProvider.setReportingEnabled(context, enabled)

    fun resetQishuiLoginDevice(): Boolean {
        // A device reset is global to this provider; never silently invalidate saved users.
        if (savedAccounts(MusicAccountProvider.QISHUI).isNotEmpty())
            throw AccountLoginError("请先删除其他已保存的汽水账号，再重置登录设备")
        remove(MusicAccountProvider.QISHUI)
        return QishuiProvider.resetLoginDevice(context)
    }

    fun saveNeteaseAccount(cookie: String, profile: NeteaseAccountProfile) {
        require(cookie.split(';').any { it.trim().startsWith("MUSIC_U=") && it.substringAfter('=').isNotBlank() })
        require(cookie.length <= 40_000 && !cookie.contains('\n') && !cookie.contains('\r'))
        val provider = MusicAccountProvider.NETEASE
        installRecord(provider, Record(cookie, true, profile.nickname.ifBlank { "已验证账号" }, profile))
    }

    /** Sync metadata and history separately; a failed history call must not erase playlists.
     * A response for a removed or replaced account is always discarded. */
    suspend fun syncNeteaseLibrary() {
        val provider = MusicAccountProvider.NETEASE
        val previous = records[provider]?.takeIf { it.enabled } ?: return
        RuntimeLog.event("account.sync", "platform=wy validation started")
        val session = NeteaseAccountSession(context, previous.cookie)
        val profile = try { withContext(Dispatchers.IO) { session.profile() } }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                RuntimeLog.error("account.sync", "platform=wy validation failed", error)
                if (records[provider] === previous) neteaseLibrary = NeteaseAccountLibrary(
                    status = "网易云账号验证失败，请重新登录")
                return
            }
        val lists = try { withContext(Dispatchers.IO) { session.playlists(profile) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        val history = if (!PlatformPlaybackReporter.enabled(context, provider)) emptyList() else try { withContext(Dispatchers.IO) { session.recent() } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        val showCloud = cloudVisible(provider)
        val cloudCount = if (showCloud && previous.profile?.id == profile.id) try {
            withContext(Dispatchers.IO) { session.cloudPage(0, 1).total }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null } else null
        currentCoroutineContext().ensureActive()
        if (records[provider] !== previous || !previous.enabled) return
        if (previous.profile != null && previous.profile.id != profile.id) {
            neteaseLibrary = NeteaseAccountLibrary(status = "账号身份变化，请重新登录")
            return
        }
        val cookie = session.authenticatedCookie()
        if (previous.profile != profile || previous.cookie != cookie) saveNeteaseAccount(cookie, profile)
        RuntimeLog.event("account.sync", "platform=wy playlists=${lists?.size ?: -1} history=${history?.size ?: -1}")
        val old = neteaseLibrary
        neteaseLibrary = NeteaseAccountLibrary(lists ?: old.playlists, if (PlatformPlaybackReporter.enabled(context, provider)) history ?: old.history else emptyList(),
            if (lists == null || history == null || (showCloud && cloudCount == null)) "部分账号数据同步失败，保留上次已验证的数据" else "账号数据已同步",
            cloudCount = if (cloudVisible(provider)) cloudCount ?: old.cloudCount else null)
        if (lists != null && history != null && (!showCloud || cloudCount != null)) markSync(provider)
    }

    fun saveQishuiAccount(cookie: String, profile: NeteaseAccountProfile,
                          enableDefaultSigner: Boolean? = null) {
        require(cookie.length <= 40_000 && !cookie.contains('\r') && !cookie.contains('\n'))
        require(cookie.split(';').any { pair ->
            pair.trim().substringBefore('=') in setOf("sessionid", "sessionid_ss") &&
                pair.substringAfter('=', "").isNotBlank()
        })
        val provider = MusicAccountProvider.QISHUI
        val previousSigner = signerConfig
        // The account holder's affirmative login choice covers the default signer;
        // never silently enable it for accounts saved by earlier versions.
        val matching = previousSigner?.takeIf { it.ownerId == profile.id }
        val nextSigner = when (enableDefaultSigner) {
            false -> null
            null -> matching
            true -> matching ?: runCatching {
                val device = QishuiProvider.localReportingDevice(context)?.first
                    ?: throw IllegalStateException("missing local device")
                val bundled = QishuiSignerConfig.bundledPublicToken(QishuiSignerConfig.PUBLIC_ENDPOINT)
                check(QishuiSignerConfig.validToken(bundled) && QishuiSignerConfig.validDevice(device))
                QishuiSignerConfig(QishuiSignerConfig.PUBLIC_ENDPOINT, bundled, profile.id, device)
            }.onFailure { RuntimeLog.error("account.qishui", "optional signer configuration failed", it) }.getOrNull()
        }
        val known = records[provider]?.profile
        val merged = qishuiProfileWithKnownQuality(profile, known)
        installRecord(provider, Record(cookie, true, merged.nickname.ifBlank { "已验证账号" }, merged), nextSigner)
    }

    private fun qishuiProfileWithKnownQuality(profile: NeteaseAccountProfile, known: NeteaseAccountProfile?) =
        profile.copy(maxQuality = QishuiBenefitQuality.retain(profile.maxQuality,
            known?.maxQuality.orEmpty(), known?.id == profile.id,
            profile.qualityMembershipKey.isNotEmpty() && profile.qualityMembershipKey == known?.qualityMembershipKey))

    suspend fun syncQishuiLibrary() {
        val provider = MusicAccountProvider.QISHUI
        val previous = records[provider]?.takeIf { it.enabled && it.profile != null } ?: return
        RuntimeLog.event("account.sync", "platform=qs validation started")
        val profile = try { withContext(Dispatchers.IO) { QishuiProvider.profile(previous.cookie) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                RuntimeLog.error("account.sync", "platform=qs validation failed", error)
                if (records[provider] === previous) qishuiLibrary = qishuiLibrary.copy(
                    status = "账号验证暂不可用，保留已验证会话，请检查网络后重试")
                return
            }
        val lists = try { withContext(Dispatchers.IO) { QishuiProvider.userPlaylists(previous.cookie) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        val history = if (!qishuiReportingEnabled()) emptyList() else try { withContext(Dispatchers.IO) { QishuiProvider.recent(previous.cookie) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        currentCoroutineContext().ensureActive()
        if (records[provider] !== previous || !previous.enabled) return
        if (profile.id != previous.profile?.id) {
            qishuiLibrary = NeteaseAccountLibrary(status = "账号身份变化，请重新扫码")
            return
        }
        if (qishuiProfileWithKnownQuality(profile, previous.profile) != previous.profile) saveQishuiAccount(previous.cookie, profile)
        RuntimeLog.event("account.sync", "platform=qs playlists=${lists?.size ?: -1} history=${history?.size ?: -1}")
        qishuiLibrary = NeteaseAccountLibrary(lists ?: qishuiLibrary.playlists,
            if (qishuiReportingEnabled()) history ?: qishuiLibrary.history else emptyList(),
            if (lists == null || history == null) "部分数据同步失败，保留已验证快照" else "账号数据已同步")
        if(lists != null && history != null) markSync(provider)
    }

    fun saveAdditionalAccount(provider: MusicAccountProvider, credential: String, profile: NeteaseAccountProfile) {
        require(provider in setOf(MusicAccountProvider.QQ, MusicAccountProvider.KUGOU))
        require(credential.length <= 40_000 && !credential.contains('\n') && !credential.contains('\r'))
        require(profile.id.isNotBlank() && profile.id != "0")
        installRecord(provider, Record(credential, true, profile.nickname.ifBlank { "已验证账号" }, profile))
    }

    suspend fun syncAdditionalLibrary(provider: MusicAccountProvider) {
        if (provider == MusicAccountProvider.KUGOU) {
            val owner = kugouOwner() ?: return
            val old = additionalLibraries[provider] ?: NeteaseAccountLibrary()
            val enabled = PlatformPlaybackReporter.enabled(context, provider)
            val history = if (enabled) try { withContext(Dispatchers.IO) { KugouAccountAdapter.recent(owner.cookie) } }
                catch (c: CancellationException) { throw c } catch (_: Exception) { null } else emptyList()
            val showCloud = cloudVisible(provider)
            val cloud = if (showCloud) try { withContext(Dispatchers.IO) { KugouAccountAdapter.cloudPage(owner.cookie, 1, 1).total } }
                catch (c: CancellationException) { throw c } catch (_: Exception) { null } else null
            currentCoroutineContext().ensureActive()
            if (!ownsKugou(owner)) return
            additionalLibraries[provider] = old.copy(history = if (PlatformPlaybackReporter.enabled(context, provider)) history ?: old.history else emptyList(),
                cloudCount = if (cloudVisible(provider)) cloud ?: old.cloudCount else null,
                status = if ((enabled && history == null) || (showCloud && cloud == null)) "部分账号数据同步失败，保留已验证快照" else "账号数据已同步")
            if ((!enabled || history != null) && (!showCloud || cloud != null)) markSync(provider)
            return
        }
        if (provider != MusicAccountProvider.QQ) return
        val previous = records[provider]?.takeIf { it.enabled && it.profile != null } ?: return
        RuntimeLog.event("account.sync", "platform=tx validation started")
        val oldProfile = previous.profile ?: return
        val profile = try {
            withContext(Dispatchers.IO) { QQAccountData.profile(previous.cookie) }
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            RuntimeLog.error("account.sync", "platform=tx validation failed", error)
            if (records[provider] === previous) {
                additionalLibraries[provider] = (additionalLibraries[provider] ?: NeteaseAccountLibrary())
                    .copy(status = "账号验证暂不可用，请检查网络或重新扫码")
            }
            return
        }
        val lists = try {
            withContext(Dispatchers.IO) { QQAccountData.playlists(previous.cookie) }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
        val ranks = if (!PlatformPlaybackReporter.enabled(context, provider)) emptyList() else try {
            withContext(Dispatchers.IO) { QQAccountData.ranks(previous.cookie) }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
        currentCoroutineContext().ensureActive()
        if (records[provider] !== previous || profile.id != oldProfile.id) return
        if (profile != oldProfile) saveAdditionalAccount(provider, previous.cookie, profile)
        RuntimeLog.event("account.sync", "platform=tx playlists=${lists?.size ?: -1} ranks=${ranks?.size ?: -1}")
        val old = additionalLibraries[provider] ?: NeteaseAccountLibrary()
        additionalLibraries[provider] = NeteaseAccountLibrary(
            lists ?: old.playlists, old.history,
            if (lists == null || ranks == null) "部分账号数据同步失败，保留已验证快照" else "账号数据已同步",
            if (PlatformPlaybackReporter.enabled(context, provider)) ranks ?: old.ranks else emptyList())
        if(lists != null && ranks != null) markSync(provider)
    }

    suspend fun syncBilibiliLibrary() {
        val owner = BilibiliProvider.accountProfile?.id.orEmpty()
        val generation = BilibiliProvider.sessionGeneration
        if (biliOwner != owner) { biliLibrary = NeteaseAccountLibrary(); biliOwner = owner }
        if (owner.isBlank()) return
        val result = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
            val rows=mutableListOf<MusicCollection>()
            var failed=false
            for(page in 1..50) {
                val next=BilibiliProvider.playlists(page)
                if(next.failed) {failed=true;break}
                rows.addAll(next.items)
                if(!next.hasMore) break
            }
            ResultPage(rows.distinctBy {it.id},failed=failed)
        }
        val history = if (!biliHistoryEnabled()) emptyList() else try {
            kotlinx.coroutines.runInterruptible(Dispatchers.IO) { BilibiliProvider.recentHistory() }
        } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
        if (generation != BilibiliProvider.sessionGeneration) return
        val retainedHistory = if (biliHistoryEnabled()) history ?: biliLibrary.history else emptyList()
        biliLibrary = if (result.failed) biliLibrary.copy(history = retainedHistory, status="哔哩哔哩歌单同步失败，可在账号设置重试")
            else NeteaseAccountLibrary(playlists=result.items, history = retainedHistory, status=if (history == null) "观看历史同步失败，保留上次快照" else "哔哩哔哩账号数据已同步")

    }

    suspend fun checkAllAccounts(): String {
        val messages = mutableListOf<String>()
        for (provider in MusicAccountProvider.entries) {
            val record = records[provider] ?: continue
            val message = try {
                val profile = withContext(Dispatchers.IO) {
                    when (provider) {
                        MusicAccountProvider.NETEASE -> NeteaseAccountSession(context, record.cookie).profile()
                        MusicAccountProvider.QISHUI -> QishuiProvider.profile(record.cookie)
                        MusicAccountProvider.QQ -> QQAccountData.profile(record.cookie)
                        MusicAccountProvider.KUGOU -> KugouAccountAdapter.profile(record.cookie)
                    }
                }
                if (records[provider] !== record) "账号已切换"
                else if (record.profile?.id == profile.id) "账号有效" else "身份不一致，请重新登录"
            } catch (c: CancellationException) { throw c }
            catch (_: Exception) { "验证失败（网络或登录过期），请重试" }
            messages += provider.title+"："+message
        }
        if (BilibiliProvider.loggedIn) messages += "哔哩哔哩："+try { BilibiliProvider.checkAccount() }
            catch (c: CancellationException) { throw c } catch (_: Exception) { "暂无法验证" }
        return messages.joinToString("\n").ifBlank { "暂无已保存账号" }
    }

    fun lastSync(provider: MusicAccountProvider): String {
        val time=prefs.getLong("last_sync:"+provider.id+":"+(records[provider]?.profile?.id ?: ""),0L)
        return if(time>0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(time)) else "尚无成功同步记录"
    }
    private fun markSync(provider:MusicAccountProvider) {
        val id=records[provider]?.profile?.id ?: return
        prefs.edit().putLong("last_sync:"+provider.id+":"+id,System.currentTimeMillis()).apply()
    }
    suspend fun retryAllSync() {
        syncNeteaseLibrary()
        syncQishuiLibrary()
        syncAdditionalLibrary(MusicAccountProvider.QQ)
        syncAdditionalLibrary(MusicAccountProvider.KUGOU)
        syncBilibiliLibrary()
    }

    private fun key(name: String, create: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(name, null) as? SecretKey)?.let { return it }
        // Never create a replacement key merely to decrypt old ciphertext.
        if (!create || keyStore.containsAlias(name))
            throw java.security.InvalidKeyException("账号加密密钥不可用")
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(name,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(128)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    private fun encrypt(name: String, plaintext: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(name, create = true))
        val iv = cipher.iv
        check(iv.size == 12) { "Keystore 返回了不支持的 GCM IV" }
        return Base64.encodeToString(iv + cipher.doFinal(plaintext), Base64.NO_WRAP)
    }

    private fun newKeyAlias(): String = "$alias.v2.${java.util.UUID.randomUUID()}"

    private fun load() {
        val encoded = runCatching { prefs.getString("payload", null) }.getOrNull()
        if (encoded == null) { publish(); return }
        var retiredProvider = false
        runCatching {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            require(packed.size > 12)
            val iv = packed.copyOfRange(0, 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(activeKeyAlias, create = false), GCMParameterSpec(128, iv))
            val json = JSONObject(String(cipher.doFinal(packed.copyOfRange(12, packed.size)), Charsets.UTF_8))
            json.optJSONObject("qishui_signer")?.let { saved ->
                val url = QishuiSignerConfig.normalizeEndpoint(saved.optString("endpoint"))
                val token = saved.optString("token")
                val owner = saved.optString("owner")
                val device = saved.optString("device")
                if (url != null && QishuiSignerConfig.validToken(token) && owner.isNotBlank() &&
                    QishuiSignerConfig.validDevice(device))
                    signerConfig = QishuiSignerConfig(url, token, owner, device)
            }
            val list = json.optJSONArray("accounts") ?: JSONArray()
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                if (item.optString("provider") == "kuwo") { retiredProvider = true; continue }
                val provider = MusicAccountProvider.entries.firstOrNull { it.id == item.optString("provider") } ?: continue
                val cookie = item.optString("cookie").takeIf { it.isNotBlank() && it.length <= 40_000 } ?: continue
                val profile = item.optJSONObject("profile")?.let({ NeteaseAccountProfile.fromJson(it) })
                records[provider] = Record(cookie, item.optBoolean("enabled"),
                    profile?.nickname?.ifBlank { "已验证账号" } ?: "已保存登录态，待验证", profile)
            }
            val saved = json.optJSONArray("inactive_accounts") ?: JSONArray()
            for (index in 0 until minOf(saved.length(), maxAccountsPerProvider * MusicAccountProvider.entries.size)) {
                val item = saved.optJSONObject(index) ?: continue
                val provider = MusicAccountProvider.entries.firstOrNull { it.id == item.optString("provider") } ?: continue
                val cookie = item.optString("cookie").takeIf { it.isNotBlank() && it.length <= 40_000 } ?: continue
                val profile = item.optJSONObject("profile")?.let { NeteaseAccountProfile.fromJson(it) } ?: continue
                if (profile.id.isBlank() || profile.id == "0" || records[provider]?.profile?.id == profile.id) continue
                if (inactive.keys.count { it.first == provider } >= maxAccountsPerProvider) continue
                inactive[provider to profile.id] = Record(cookie, false, profile.nickname, profile)
            }
        }.onFailure { error ->
            records.clear()
            inactive.clear()
            signerConfig = null
            // A restore to another device, a transient provider error, or invalidated
            // key must not silently erase all previously saved platform accounts.
            unreadablePayload = encoded
            unreadableAlias = activeKeyAlias
            RuntimeLog.error("account.vault", "encrypted payload could not be opened; retained", error)
        }
        if (retiredProvider) runCatching { persist() }
        publish()
    }

    private fun persist() {
        val list = JSONArray().apply {
            records.forEach { (provider, record) -> put(JSONObject()
                .put("provider", provider.id).put("cookie", record.cookie).put("enabled", record.enabled)
                .put("profile", record.profile?.json())) }
        }
        val saved = JSONArray().apply {
            inactive.forEach { (identity, record) -> put(JSONObject()
                .put("provider", identity.first.id).put("cookie", record.cookie)
                .put("profile", record.profile?.json())) }
        }
        val document = JSONObject().put("accounts", list).put("inactive_accounts", saved)
        signerConfig?.let {
            document.put("qishui_signer", JSONObject().put("endpoint", it.endpoint)
                .put("token", it.token).put("owner", it.ownerId).put("device", it.deviceId))
        }
        val bytes = document.toString().toByteArray(Charsets.UTF_8)
        var targetAlias = if (unreadablePayload != null) newKeyAlias() else activeKeyAlias
        val packed = try {
            try { encrypt(targetAlias, bytes) }
            catch (error: Exception) {
                if (error !is java.security.GeneralSecurityException &&
                    error !is java.security.ProviderException) throw error
                RuntimeLog.error("account.vault", "Keystore encrypt failed; retry with new AES-GCM key", error)
                targetAlias = newKeyAlias()
                encrypt(targetAlias, bytes)
            }
        } finally { bytes.fill(0) }
        val editor = prefs.edit().putString("payload", packed).putString("key_alias", targetAlias)
        // Save at most one encrypted recovery snapshot. Never delete the old key.
        // A user may still need to re-authenticate if the old key is permanently lost.
        unreadablePayload?.let {
            editor.putString("recovery_payload", it).putString("recovery_key_alias", unreadableAlias)
        }
        if (!editor.commit()) throw IOException("无法安全保存音乐平台登录态")
        activeKeyAlias = targetAlias
        unreadablePayload = null
        unreadableAlias = null
        publish()
        RuntimeLog.event("account.vault", "encrypted save committed; providers=${records.size}")
    }

    private fun publish() {
        val previousQishui = activeQishuiCookie
        val previousAdditional = additionalCredentials
        activeQishuiCookie = records[MusicAccountProvider.QISHUI]?.takeIf {
            it.enabled && it.profile != null
        }?.cookie
        val qishui = records[MusicAccountProvider.QISHUI]?.takeIf { it.enabled && it.profile != null }
        val old = qishuiReportAccount
        qishuiReportAccount = qishui?.let {
            val id = it.profile?.id.orEmpty()
            if (old != null && old.cookie == it.cookie && old.userId == id) old
            else QishuiReportAccount(it.cookie, id)
        }
        val configured = signerConfig
        val priorSigner = activeSigner
        activeSigner = if (configured != null && qishui != null && qishui.profile?.id == configured.ownerId) {
            if (priorSigner != null && priorSigner.cookie == qishui.cookie && priorSigner.config === configured) priorSigner
            else QishuiSignerSession(qishui.cookie, configured)
        } else null
        signerActive = activeSigner != null
        additionalCredentials = records.filter { (provider, record) ->
            provider in setOf(MusicAccountProvider.QQ, MusicAccountProvider.KUGOU, MusicAccountProvider.NETEASE) &&
                record.enabled && record.profile != null
        }.mapValues { it.value.cookie }
        if (previousQishui != activeQishuiCookie || previousAdditional != additionalCredentials)
            sessionRevision++
        state.clear()
        MusicAccountProvider.entries.forEach { provider ->
            inactiveState[provider] = inactive.entries.asSequence()
                .filter { it.key.first == provider }.mapNotNull { it.value.profile }.toList()
            val saved = records[provider]
            state[provider] = MusicAccountSummary(provider, saved?.enabled == true,
                saved != null, saved?.label ?: "未登录", saved?.profile)
        }
    }
}

@Composable
internal fun AccountSettingsScreen(
    vault: MusicAccountVault,
    state: LazyListState,
    padding: androidx.compose.foundation.layout.PaddingValues,
    collapse: () -> Float,
    kugouVip: KugouVipController,
    onNeteaseTasks: () -> Unit,
) {
    var loginProvider by remember { mutableStateOf<MusicAccountProvider?>(null) }
    var loginMethod by remember { mutableStateOf("扫码") }
    var removeSaved by remember { mutableStateOf<Pair<MusicAccountProvider, NeteaseAccountProfile>?>(null) }
    var qishuiSignerChoice by remember { mutableStateOf<Boolean?>(null) }
    var kugouVipOwner by remember { mutableStateOf<String?>(null) }
    var showWelfare by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var removeProvider by remember { mutableStateOf<MusicAccountProvider?>(null) }
    var confirmDeviceReset by remember { mutableStateOf(false) }
    var qishuiReportEnabled by remember(vault) { mutableStateOf(vault.qishuiReportingEnabled()) }
    var confirmReporting by remember { mutableStateOf(false) }
    val reportContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var reportRevision by remember { mutableIntStateOf(0) }
    var confirmPlatformReport by remember { mutableStateOf<MusicAccountProvider?>(null) }
    var showSignerInfo by remember { mutableStateOf(false) }
    var signerEndpoint by remember { mutableStateOf(vault.signerEndpoint()) }
    var signerToken by remember { mutableStateOf("") }
    var signerError by remember { mutableStateOf("") }
    val accountScope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val accounts = vault.accounts()
    var biliDialog by remember { mutableStateOf(false) }
    val biliProfile = BilibiliProvider.accountProfile
    var biliValidity by remember { mutableStateOf("") }
    LaunchedEffect(BilibiliProvider.sessionGeneration, MusicRuntime.isForeground) {
        if(!MusicRuntime.isForeground || !BilibiliProvider.loggedIn) { biliValidity=""; return@LaunchedEffect }
        while(kotlinx.coroutines.currentCoroutineContext().isActive) {
            biliValidity=try { BilibiliProvider.checkAccount() }
            catch(c:CancellationException){throw c} catch(_:Exception){"验证暂不可用"}
            delay(300_000)
        }
    }
    var avatarPicker by remember { mutableStateOf(false) }
    val avatarOptions = listOf("auto" to "自动（网易云 > QQ > 汽水 > 哔哩哔哩）") +
        vault.avatarProfiles().map { it.first.key to it.first.title }
    if (avatarPicker) AppAlertDialog(onDismissRequest = { avatarPicker = false }, title = "设置入口头像") {
        AppWrappingChoices(avatarOptions, avatarOptions.firstOrNull { it.first == vault.avatarChoice }?.first ?: "auto",
            onSelected = { vault.selectAvatar(it); avatarPicker = false }, modifier = Modifier.fillMaxWidth())
    }
    Box(Modifier.fillMaxSize()) {
    androidx.compose.runtime.CompositionLocalProvider(LocalCompactSettingsRows provides true) {
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_5ce662ac8d87), collapse) }
        if (vault.combinedLibrary.status.isNotBlank()) item(key = "account-sync-status") { AccountSyncNote(vault.combinedLibrary.status) }
        item(key="check-all-accounts") {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_check_all_accounts), subtitle=if(checking) "正在验证…" else "向各平台核验当前登录态",
                    enabled=!checking, onClick={
                        checking=true
                        accountScope.launch { try { notice=vault.checkAllAccounts() } finally { checking=false } }
                    })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_retry_playlist_sync), enabled=!checking, onClick={
                    checking=true
                    accountScope.launch {
                        try { vault.retryAllSync(); notice=vault.combinedLibrary.status.ifBlank { "暂无已启用账号" } }
                        finally { checking=false }
                    }
                })
            }
        }
        item(key = "account-avatar-choice") {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_set_entry_avatar), subtitle = "指定已登录账号，退出后自动回退", showTopSeparator = false,
                    detail = vault.entryAvatar()?.first?.title ?: "默认图标",
                    onClick = { avatarPicker = true }, trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        items(accounts, key = { it.provider.id }) { account ->
            val profile = account.neteaseProfile
            val accountPlatform = when (account.provider) {
                MusicAccountProvider.NETEASE -> Platform.NETEASE
                MusicAccountProvider.QISHUI -> Platform.QISHUI
                MusicAccountProvider.QQ -> Platform.QQ
                MusicAccountProvider.KUGOU -> Platform.KUGOU
            }
            val liveKugou = kugouVip.state.takeIf { account.provider == MusicAccountProvider.KUGOU &&
                account.enabled && it.owner == profile?.id && it.refreshed > 0 }
            val qualityHint = if (account.provider == MusicAccountProvider.QISHUI && !profile?.maxQuality.isNullOrBlank())
                " · " + androidx.compose.ui.res.stringResource(R.string.qishui_known_max_quality,
                    localizedLabel(AudioQualityPolicy.label(profile!!.maxQuality))) else ""
            val accountInfo = profile?.let {
                "${it.nickname} · " + (liveKugou?.let { live -> live.membership + if (live.expiry != "未返回" && live.expiry.isNotBlank()) " · 到期 ${live.expiry}" else "" } ?: membershipDisplay(it, account.provider.title)) + qualityHint
            } ?: if (account.hasSession) "已保存登录态，待验证" else "尚未登录"
            AppGroupedList {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    val stacked = maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.2f
                    val info: @Composable () -> Unit = {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (profile != null) Artwork(profile.avatar, accountPlatform, profile.nickname, Modifier.size(44.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(account.provider.title, style = AppTypography.body,
                                    color = LocalGlassColors.current.content, softWrap = true)
                                Text(accountInfo, style = AppTypography.subheadline,
                                    color = LocalGlassColors.current.secondaryContent, softWrap = true)
                            }
                        }
                    }
                    val login: @Composable () -> Unit = {
                        AppButton(size = GlasmioButtonSize.Small,
                            modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.widthIn(max = maxWidth * .38f),
                            onClick = {
                                if (account.provider == MusicAccountProvider.QISHUI) qishuiSignerChoice = null
                                loginMethod = "扫码"
                                loginProvider = account.provider
                            }) {
                            Text(if (account.hasSession) "添加账号" else "登录账号",
                                textAlign = TextAlign.Center, softWrap = true)
                        }
                    }
                    if (stacked) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        info()
                        login()
                    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { info() }
                        login()
                    }
                }
                AppSwitchPreference(title = { Text("启用${account.provider.title}账号", softWrap = true) },
                    checked = account.enabled, isEnabled = account.hasSession,
                    onCheckedChange = { vault.setEnabled(account.provider, it) })
                if (account.provider in setOf(MusicAccountProvider.NETEASE, MusicAccountProvider.QQ, MusicAccountProvider.KUGOU)) {
                    val reportEnabled = remember(account.provider, profile?.id, reportRevision) {
                        PlatformPlaybackReporter.enabled(reportContext, account.provider)
                    }
                    AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_3edcb7ddb313)) },
                        description = "默认开启；每 60 秒同步平台记录，实际收听才会上报，可随时关闭",
                        checked = reportEnabled, isEnabled = account.hasSession && account.enabled,
                        onCheckedChange = { checked ->
                            if (checked) confirmPlatformReport = account.provider
                            else { PlatformPlaybackReporter.setEnabled(reportContext, account.provider, false); vault.clearHistorySnapshot(account.provider); reportRevision++ }
                        })
                }
                if (profile != null) AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_last_sync), subtitle=vault.lastSync(account.provider), showDisclosure=false)
                if (profile != null && account.provider in setOf(MusicAccountProvider.NETEASE, MusicAccountProvider.KUGOU)) {
                    AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_cloud_visible)) },
                        description = "仅展示此账号的个人云盘文件",
                        checked = vault.cloudVisible(account.provider), isEnabled = account.enabled,
                        onCheckedChange = { vault.setCloudVisible(account.provider, it) })
                }
                if (profile != null) AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_1bb1e785ad5a),
                    subtitle = "${profile.nickname} · ID 尾号 ${profile.id.takeLast(4)}",
                    detail = if (account.enabled) "使用中" else "已停用", showDisclosure = false)
                for (saved in vault.savedAccounts(account.provider)) {
                    AppListRow(saved.nickname.ifBlank { account.provider.title },
                        subtitle = "已保存账号 · ID 尾号 ${saved.id.takeLast(4)}",
                        leading = { Artwork(saved.avatar, accountPlatform, saved.nickname, Modifier.size(36.dp)) },
                        onClick = {
                            notice = try {
                                vault.switchAccount(account.provider, saved.id)
                                qishuiReportEnabled = vault.qishuiReportingEnabled()
                                "已切换${account.provider.title}账号"
                            } catch (_: Exception) { "账号切换失败，请重试" }
                        },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(androidx.compose.ui.res.stringResource(R.string.localized_eff514b8b83f), style = AppTypography.caption1)
                                AppIconButton(onClick = { removeSaved = account.provider to saved },
                                    size = 40.dp, sampleBackdrop = false) { AppIcon("trash", androidx.compose.ui.res.stringResource(R.string.localized_67d4f4c650ef), size = 18.dp) }
                            }
                        }, showDisclosure = false)
                }
                if (account.provider == MusicAccountProvider.KUGOU && profile != null && account.enabled) {
                    val vip = kugouVip.state.takeIf { it.owner == profile.id }
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_daily_vip),
                        subtitle = vip?.let { "${it.membership.ifBlank { "待核验" }} · ${it.status}" } ?: "查询会员、签到及领取记录",
                        onClick = { kugouVipOwner = profile.id })
                }
                if (account.provider == MusicAccountProvider.NETEASE) {
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_81a7c7739157), subtitle = "日常、云贝、会员、音乐人签到及任务进度",
                        enabled = account.hasSession && account.enabled && profile != null,
                        onClick = onNeteaseTasks)
                }
                if (account.provider == MusicAccountProvider.QISHUI) {
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_9edb58a7ff3d), subtitle = "查看平台活动状态及领取资格",
                        onClick = { showWelfare = true })
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_29673febfa8f), subtitle = if (vault.signerEnabled() && account.enabled)
                        "已启用 · " + (if (vault.signerEndpoint() == QishuiSignerConfig.PUBLIC_ENDPOINT)
                            "SodaM 公共签名服务" else "自定义签名服务")
                        else "默认 SodaM 公共签名服务 · 点击启用",
                        onClick = {
                            signerEndpoint = vault.signerEndpoint()
                            signerToken = ""
                            signerError = ""
                            showSignerInfo = true
                        })
                    AppSwitchPreference(searchTitle = "同步汽水播放记录", title = { Text(androidx.compose.ui.res.stringResource(R.string.ui_qishui_history), softWrap = true) },
                        checked = qishuiReportEnabled, isEnabled = account.hasSession && account.enabled,
                        onCheckedChange = { enabled ->
                            if (enabled) confirmReporting = true
                            else { vault.setQishuiReportingEnabled(false); vault.clearHistorySnapshot(MusicAccountProvider.QISHUI); qishuiReportEnabled = false }
                        })
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_reset_device), subtitle = "仅清除本机汽水登录态与设备标识，下次扫码重新生成",
                        onClick = { confirmDeviceReset = true })
                }
                if (account.hasSession) {
                    AppListRow("退出${account.provider.title}", subtitle = "删除本机加密保存的登录态",
                        onClick = { removeProvider = account.provider })
                }
            }
        }
        item(key = "bilibili-account") {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_cfc3d445066f), subtitle = biliProfile?.let { "${it.nickname} · ${membershipDisplay(it, "哔哩哔哩")}" } ?: "尚未登录", showTopSeparator = false,
                    leading = { if (biliProfile != null) Artwork(biliProfile.avatar, Platform.BILIBILI,
                        biliProfile.nickname, Modifier.size(44.dp), circular = true)
                        else AppIcon("person.crop.circle", null) },
                    detail = if (BilibiliProvider.loggedIn) biliValidity.ifBlank { "已登录" } else "登录", onClick = { biliDialog = true })
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_3edcb7ddb313)) },
                    description = "每 60 秒读取已登录账号的观看历史",
                    checked = vault.biliHistoryEnabled(), isEnabled = BilibiliProvider.loggedIn,
                    onCheckedChange = { vault.setBiliHistoryEnabled(it) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_manage_bili), subtitle = "扫码、手机号密码登录、多账号管理",
                    onClick = { biliDialog = true })
            }
        }
    }
    } // Compact settings geometry
    val banner = notice.ifBlank { vault.combinedLibrary.status }
    var dismissedBanner by remember { mutableStateOf("") }
    LaunchedEffect(banner) {
        dismissedBanner = ""
        if (banner.isNotBlank() && !banner.lineSequence().any(::isAccountSyncFailure)) { delay(6000); dismissedBanner = banner }
    }
    if (banner.isNotBlank() && banner != dismissedBanner) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding(), start = 12.dp, end = 12.dp)) {
            if (LocalColorOsFluidStyle.current) ColorOsStatusBanner(banner, checking,
                onDismiss = { dismissedBanner = banner }, modifier = Modifier.fillMaxWidth())
            else androidx.compose.runtime.CompositionLocalProvider(LocalTransparentBackgroundControls provides false) {
                AppCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
                        AccountSyncLines(banner, Modifier.weight(1f))
                        AppIconButton(onClick = { dismissedBanner = banner }) { AppIcon("xmark", androidx.compose.ui.res.stringResource(R.string.localized_d301bc125833)) }
                    }
                }
            }
        }
    }
    }
    if (biliDialog) BilibiliAccountDialog(onChanged = { notice = if (BilibiliProvider.loggedIn)
        "哔哩哔哩账号已登录" else "哔哩哔哩账号已退出" }, onClose = { biliDialog = false })
    removeSaved?.let { (provider, profile) ->
        AppAlertDialog(onDismissRequest = { removeSaved = null }, title = androidx.compose.ui.res.stringResource(R.string.localized_67d4f4c650ef),
            message = "仅删除 ${profile.nickname} 的本机登录态，不影响当前活动账号。") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                notice = try { vault.removeSavedAccount(provider, profile.id); "已删除保存的账号" }
                    catch (_: Exception) { "删除失败，请重试" }
                removeSaved = null
            }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_confirm_delete)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { removeSaved = null }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
    kugouVipOwner?.let { owner ->
        if (accounts.any { it.provider == MusicAccountProvider.KUGOU && it.enabled && it.neteaseProfile?.id == owner })
            KugouVipWelfareDialog(kugouVip, owner) { kugouVipOwner = null }
        else LaunchedEffect(owner) { kugouVipOwner = null }
    }
    if (showWelfare) QishuiWelfareDialog { showWelfare = false }
    if (showSignerInfo) {
        AppAlertDialog(onDismissRequest = { signerToken = ""; showSignerInfo = false }, title = "汽水播放签名器",
            message = "默认地址为 SodaM 公共签名服务，可更换为 HTTPS 自建服务。签名服务会接收本次请求的汽水账号 Cookie、歌曲标识及设备标识；公共服务使用明文 HTTP，网络第三方也可能读取这些信息。仅在你已获服务授权且同意此风险时启用。") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(value = signerEndpoint, onValueChange = { signerEndpoint = it.take(2048) },
                    placeholder = "SodaM 签名地址")
                AppTextField(value = signerToken, onValueChange = { signerToken = it.take(2048) },
                    placeholder = when {
                        vault.signerHasBundledToken(signerEndpoint) -> "默认 Token 已内置，留空即可"
                        vault.signerHasToken() -> "Token（留空保留当前授权）"
                        else -> "本人获授权的 Token"
                    },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password))
                if (signerError.isNotBlank()) Text(signerError, style = AppTypography.subheadline)
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    try {
                        vault.configureQishuiSigner(signerEndpoint, signerToken)
                        signerToken = ""
                        showSignerInfo = false
                        notice = "已保存签名服务授权，播放时生效"
                    } catch (error: AccountLoginError) { signerError = error.message.orEmpty() }
                    catch (_: Exception) { signerError = "无法保存签名配置，请重试" }
                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_f1bff7d64d8e)) }
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    try {
                        vault.disableQishuiSigner()
                        signerToken = ""
                        showSignerInfo = false
                        notice = "已关闭汽水播放签名器"
                    } catch (_: Exception) { signerError = "无法保存关闭状态，请重试" }
                }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_71c2417cd089)) }
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    signerToken = ""; showSignerInfo = false
                }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
            }
        }
    }
    confirmPlatformReport?.let { provider ->
        AppAlertDialog(onDismissRequest = { confirmPlatformReport = null }, title = "同步${provider.title}播放记录",
            message = "同意后向该平台发送歌曲标识、账号标识及实际收听时长。平台统计接口可能调整，不保证推荐或听歌排行入账。可随时关闭。") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                PlatformPlaybackReporter.setEnabled(reportContext, provider, true)
                reportRevision++
                confirmPlatformReport = null
            }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_f1bff7d64d8e)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { confirmPlatformReport = null }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
    if (confirmReporting) {
        AppAlertDialog(onDismissRequest = { confirmReporting = false }, title = "同步汽水播放记录",
            message = "启用后，仅在已验证汽水账号实际播放汽水音频时，向汽水官方接口发送歌曲标识、设备标识、进度、收听时长和最近播放记录。关闭后停止后续上报。") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                vault.setQishuiReportingEnabled(true)
                qishuiReportEnabled = true
                confirmReporting = false
            }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_f1bff7d64d8e)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { confirmReporting = false }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
    if (confirmDeviceReset) {
        AppAlertDialog(onDismissRequest = { confirmDeviceReset = false }, title = "重置登录设备",
            message = "将退出本机汽水账号，并清除本机汽水设备标识。其他音乐平台及本地歌单不会受到影响。") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                notice = try {
                    if (vault.resetQishuiLoginDevice()) "汽水登录设备已重置，请重新扫码"
                    else "汽水账号已退出，但设备标识清除失败，请重试"
                } catch (_: Exception) { "重置失败，请重试" }
                confirmDeviceReset = false
            }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_confirm_reset)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { confirmDeviceReset = false }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
    removeProvider?.let { provider ->
        AppAlertDialog(onDismissRequest = { removeProvider = null }, title = "退出${provider.title}",
            message = "确认删除本机加密保存的登录态？之后需要重新扫码登录。") {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                try { vault.remove(provider); removeProvider = null }
                catch (_: Exception) { notice = "删除登录态失败，请重试"; removeProvider = null }
            }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_confirm_delete)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { removeProvider = null }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
    loginProvider?.let { provider ->
        val selector: @Composable () -> Unit = {
            AccountLoginMethodSelector(provider, loginMethod) { loginMethod = it }
        }
        val saved: (String) -> Unit = {
            notice = it
            loginProvider = null
            qishuiReportEnabled = vault.qishuiReportingEnabled()
        }
        val closed: () -> Unit = { loginProvider = null }
        if (loginMethod == "Cookie" && provider != MusicAccountProvider.QISHUI) {
            CookieAccountDialog(provider, vault, onSaved = saved, onClose = closed, methodSelector = selector)
        } else if (loginMethod in setOf("短信", "密码") &&
            provider in setOf(MusicAccountProvider.QQ, MusicAccountProvider.KUGOU)) {
            androidx.compose.runtime.key(provider, loginMethod) {
                PhoneCredentialDialog(provider, vault, loginMethod == "密码",
                    onSaved = saved, onClose = closed, methodSelector = selector)
            }
        } else if (provider == MusicAccountProvider.NETEASE) NeteaseQRLoginDialog(vault,
            onSaved = saved, onClose = closed, methodSelector = selector)
        else if (provider == MusicAccountProvider.QISHUI) {
            val choice = qishuiSignerChoice
            if (choice == null) {
                AppAlertDialog(onDismissRequest = { loginProvider = null },
                    title = "汽水音乐 · 扫码登录",
                    message = "默认使用已内置的 SodaM 公共签名服务，无需填写 Token。启用后会向签名服务传输本次业务请求及汽水 Cookie；该公共服务为明文 HTTP。可随时在账号设置关闭。") {
                    AppButton(modifier = Modifier.fillMaxWidth(), onClick = { qishuiSignerChoice = true }) {
                        Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_6d1c093ca6d1))
                    }
                    AppButton(modifier = Modifier.fillMaxWidth(), onClick = { qishuiSignerChoice = false }) {
                        Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_e801aba7e15f))
                    }
                    AppButton(modifier = Modifier.fillMaxWidth(), onClick = { loginProvider = null }) {
                        Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel))
                    }
                }
            } else QishuiQRLoginDialog(vault, enableDefaultSigner = choice,
                onSaved = { saved(it); qishuiSignerChoice = null },
                onClose = { loginProvider = null; qishuiSignerChoice = null })
        }
        else if (provider == MusicAccountProvider.QQ || provider == MusicAccountProvider.KUGOU)
            AdditionalNativeQRDialog(provider, vault, onSaved = saved,
                onClose = closed, methodSelector = selector)

    }
}

@Composable
private fun AccountLoginMethodSelector(provider: MusicAccountProvider, selected: String,
    onSelected: (String) -> Unit) {
    val choices = when (provider) {
        MusicAccountProvider.NETEASE -> listOf("扫码", "Cookie")
        MusicAccountProvider.QQ -> listOf("扫码", "短信", "Cookie")
        MusicAccountProvider.KUGOU -> listOf("扫码", "短信", "密码", "Cookie")
        MusicAccountProvider.QISHUI -> listOf("扫码")
    }
    if (choices.size > 1) AppSegmentedControl(choices.map { it to it },
        selected = selected, onSelected = onSelected, height = 40.dp)
}

@Composable
private fun NeteaseQRLoginDialog(vault: MusicAccountVault, onSaved: (String) -> Unit, onClose: () -> Unit,
    methodSelector: @Composable () -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    var generation by remember { mutableIntStateOf(0) }
    var image by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var status by remember { mutableStateOf("正在获取二维码…") }
    LaunchedEffect(generation) {
        image = null
        status = "正在获取二维码…"
        try {
            val session = NeteaseAccountSession(context)
            val (key, bitmap) = withContext(Dispatchers.IO) { session.qrKey().let { it to session.qrBitmap(it) } }
            image = bitmap
            status = "请使用网易云音乐 App 扫码"
            val deadline = android.os.SystemClock.elapsedRealtime() + 180_000L
            var failures = 0
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                snapshotFlow { MusicRuntime.isForeground }.first { it }
                if (android.os.SystemClock.elapsedRealtime() >= deadline) break
                delay(1_500)
                if (!MusicRuntime.isForeground) continue
                val code = try { withContext(Dispatchers.IO) { session.poll(key) } }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) {
                        if (++failures >= 3) throw IOException("网络连接中断，请刷新二维码")
                        status = "连接暂时中断，正在重试…"
                        continue
                    }
                failures = 0
                when (code) {
                    800 -> { status = "二维码已过期，请刷新"; return@LaunchedEffect }
                    801 -> status = "等待扫码"
                    802 -> status = "已扫码，请在手机上确认登录"
                    803 -> {
                        status = "正在验证账号…"
                        val (profile, cookie) = withContext(Dispatchers.IO) {
                            session.profile() to session.authenticatedCookie()
                        }
                        currentCoroutineContext().ensureActive()
                        vault.saveNeteaseAccount(cookie, profile)
                        onSaved("网易云账号已验证并加密保存在本机")
                        return@LaunchedEffect
                    }
                    else -> throw IOException("平台返回未知登录状态，请刷新二维码")
                }
            }
            status = "二维码已过期，请刷新"
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { status = "二维码获取或账号验证失败，请检查网络后重试" }
    }
    AppAlertDialog(onDismissRequest = onClose, title = "网易云音乐扫码登录") {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            methodSelector()
            image?.let { Image(it.asImageBitmap(), "使用网易云音乐 App 扫描的登录二维码", Modifier.size(210.dp)) }
            Text(status, style = AppTypography.subheadline)
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { generation++ }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_refresh_qr)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
}


/** Directly renders the server-issued QR in the app's existing Glasmio / COUI dialog.
 * Security challenges remain user-controlled and never become a fabricated successful login. */
@Composable
private fun QishuiQRLoginDialog(vault: MusicAccountVault, enableDefaultSigner: Boolean,
                                onSaved: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val settings = MusicRuntime.user(context).settings
    var generation by remember { mutableIntStateOf(0) }
    var diagnostic by remember { mutableStateOf("") }
    var image by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var status by remember { mutableStateOf("正在获取二维码…") }
    var challenge by remember { mutableStateOf<PassportVerificationRequest?>(null) }
    var requestedId by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<PassportVerificationReturn?>(null) }
    val verificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { reply ->
        val id = requestedId
        requestedId = null
        if (id != null && challenge?.id == id) {
            val matching = reply.resultCode == android.app.Activity.RESULT_OK &&
                reply.data?.getStringExtra("attempt") == id
            // Successful return state arrives via the attempt-bound ResultReceiver.
            // Do not race it by replacing it with an empty ActivityResult.
            if (!matching && result?.id != id)
                result = PassportVerificationReturn(id, false)
        }
    }
    fun launchVerification(request: PassportVerificationRequest) {
        if (requestedId != null || challenge?.id != request.id || result?.id == request.id) return
        requestedId = request.id
        val receiver = object : android.os.ResultReceiver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onReceiveResult(code: Int, data: android.os.Bundle?) {
                if (challenge?.id != request.id || result?.id == request.id ||
                    code != android.app.Activity.RESULT_OK ||
                    data?.getString("attempt") != request.id) return
                result = PassportVerificationReturn(request.id, true,
                    PassportCookieHandoff.sanitized(data?.getString("poll_cookies")))
            }
        }
        try { verificationLauncher.launch(request.intent(context, settings, receiver)) }
        catch (_: Exception) {
            requestedId = null
            result = PassportVerificationReturn(request.id, false)
        }
    }
    LaunchedEffect(challenge?.id) {
        val request = challenge
        if (request?.usesSdk == true) launchVerification(request)
    }
    LaunchedEffect(generation) {
        image = null
        challenge = null
        requestedId = null
        result = null
        status = "正在获取汽水二维码…"
        diagnostic = ""
        val trace = QishuiLoginTrace(android.os.SystemClock.elapsedRealtime())
        fun record(stage: QishuiLoginTrace.Stage) {
            trace.add(stage, android.os.SystemClock.elapsedRealtime())
        }
        var activeSession: QishuiProvider.Login? = null
        try {
            val session = QishuiProvider.Login(context.applicationContext, trace)
            activeSession = session
            image = withContext(Dispatchers.IO) { session.create() }
            status = "请使用已登录的汽水音乐 App 扫码，并确认汽水音乐授权"
            var backoff = 2500L
            var failures = 0
            while (true) {
                val remaining = session.remainingVerificationMillis()
                if (remaining <= 0L || kotlinx.coroutines.withTimeoutOrNull(remaining) {
                        snapshotFlow { MusicRuntime.isForeground }.first { it }
                    } != true) {
                    record(QishuiLoginTrace.Stage.EXPIRED)
                    status = "二维码或原会话已过期，请刷新"
                    return@LaunchedEffect
                }
                delay(minOf(backoff, session.remainingVerificationMillis()))
                if (!MusicRuntime.isForeground) continue
                val phase = try { withContext(Dispatchers.IO) { session.poll() } }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (error: AccountLoginError) { throw error }
                    catch (error: Exception) {
                        if (error !is java.net.SocketTimeoutException && error !is java.net.ConnectException &&
                            error !is java.net.UnknownHostException) throw error
                        record(QishuiLoginTrace.Stage.NETWORK_FAILURE)
                        if (++failures >= 3) throw AccountLoginError("汽水登录网络连接失败（已停止重试）")
                        status = "平台连接暂时中断，正在重试…"
                        backoff = 5000
                        continue
                    }
                failures = 0
                backoff = 2500
                when (phase) {
                    QishuiProvider.Login.State.Waiting -> status = "等待扫码"
                    QishuiProvider.Login.State.Scanned -> status = "已扫码，请在抖音 App 完成本次授权确认"
                    QishuiProvider.Login.State.Processing -> status = "正在等待平台签发会话…（扫码确认不等于平台已签发会话）"
                    is QishuiProvider.Login.State.Rejected -> {
                        status = if (phase.code == 1049)
                            if (phase.observedScan)
                                "平台已报告扫码状态，但本次登录未获批准（1049）。尚未取得有效登录会话；可复制诊断记录排查失败阶段。"
                            else "平台返回 1049，尚未报告可确认的扫码状态。本次会话已停止；可复制诊断记录。"
                        else "平台未批准登录（${phase.code}），本次会话已停止。"
                        image = null
                        return@LaunchedEffect
                    }
                    QishuiProvider.Login.State.Deferred -> Unit
                    QishuiProvider.Login.State.RateLimited -> {
                        status = "平台暂时限流，稍后重试…"; backoff = 5000
                    }
                    QishuiProvider.Login.State.Expired -> {
                        record(QishuiLoginTrace.Stage.EXPIRED)
                        status = "二维码或原会话已过期，请刷新"; return@LaunchedEffect
                    }
                    is QishuiProvider.Login.State.Verify -> {
                        val request = phase.request
                        if (request == null) {
                            status = "本次请求未能继续官方验证（${phase.code}）：没有可安全打开的验证页面，或会话已失效。可复制诊断记录。"
                            return@LaunchedEffect
                        }
                        status = "需要完成平台安全验证。本次扫码会话将保留至平台规定的过期时间。"
                        challenge = request
                        val returned = kotlinx.coroutines.withTimeoutOrNull(session.remainingVerificationMillis()) {
                            snapshotFlow { result }.first { it?.id == request.id }
                        }
                        challenge = null
                        result = null
                        if (returned == null) {
                            record(QishuiLoginTrace.Stage.EXPIRED)
                            status = "原扫码会话已过期，请刷新二维码"
                            return@LaunchedEffect
                        }
                        if (!returned.approved) {
                            record(QishuiLoginTrace.Stage.CANCELLED)
                            status = "已取消官方验证，请刷新二维码"
                            return@LaunchedEffect
                        }
                        if (!withContext(Dispatchers.IO) { session.resumeAfterVerification(request.id, returned.pollCookies) }) {
                            record(QishuiLoginTrace.Stage.EXPIRED)
                            status = "原扫码会话已过期，请刷新二维码"
                            return@LaunchedEffect
                        }
                        status = "已返回，正在检查平台确认结果…"
                        // Resume the same session. Browser success alone never saves an account.
                    }
                    is QishuiProvider.Login.State.Confirmed -> {
                        currentCoroutineContext().ensureActive()
                        record(QishuiLoginTrace.Stage.LOCAL_SAVE_STARTED)
                        try {
                            vault.saveQishuiAccount(phase.cookie, phase.profile, enableDefaultSigner)
                        } catch (error: Exception) {
                            val code = when (error) {
                                is java.security.GeneralSecurityException, is java.security.ProviderException -> 1
                                is IllegalArgumentException -> 2
                                is IllegalStateException -> 3
                                is java.io.IOException -> 4
                                else -> 9
                            }
                            trace.add(QishuiLoginTrace.Stage.LOCAL_SAVE_FAILED,
                                android.os.SystemClock.elapsedRealtime(), code, QishuiLoginTrace.Status.NONE)
                            RuntimeLog.error("account.qishui", "verified account local save failed code=$code", error)
                            status = "汽水账号已通过平台验证，但本机安全保存失败（$code）。请检查设备锁屏与系统存储状态，复制诊断记录后重试。"
                            return@LaunchedEffect
                        }
                        if (enableDefaultSigner && !vault.signerEnabled())
                            record(QishuiLoginTrace.Stage.SIGNER_DEFERRED)
                        record(QishuiLoginTrace.Stage.SAVED)
                        onSaved(when {
                            enableDefaultSigner && vault.signerEnabled() -> "汽水账号已验证，SodaM 签名器已启用"
                            enableDefaultSigner -> "汽水账号已保存；签名器配置暂不可用，可在账号设置重新启用"
                            else -> "汽水音乐账号已验证并加密保存在本机"
                        })
                        return@LaunchedEffect
                    }
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: AccountLoginError) { status = error.message.orEmpty() }
        catch (_: java.net.SocketTimeoutException) {
            record(QishuiLoginTrace.Stage.NETWORK_FAILURE)
            status = "汽水登录请求超时，请检查网络后重试"
        }
        catch (error: Exception) {
            // Never log response bodies, credentials, URLs, or exception messages.
            record(QishuiLoginTrace.Stage.LOCAL_FAILURE)
            RuntimeLog.error("account.qishui", "QR flow local failure", error)
            android.util.Log.w("NailongLogin", "Qishui login failed: " + error.javaClass.simpleName)
            status = "汽水登录响应或账号验证异常，可复制诊断记录定位失败阶段"
        }
        finally {
            if (currentCoroutineContext().isActive) {
                challenge = null
                result = null
                requestedId = null
                // This attempt has ended; do not leave a stale, scannable QR on screen.
                image = null
                trace.finish(android.os.SystemClock.elapsedRealtime())
                diagnostic = trace.summary()
            }
            withContext(NonCancellable + Dispatchers.IO) {
                try { activeSession?.close() }
                catch (error: Exception) {
                    android.util.Log.w("NailongLogin", "Qishui cleanup failed: " + error.javaClass.simpleName)
                }
            }
        }
    }
    AppAlertDialog(onDismissRequest = onClose, title = "汽水音乐扫码登录") {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            image?.let { Image(it.asImageBitmap(), "汽水音乐登录二维码", Modifier.size(210.dp)) }
            Text(status, style = AppTypography.subheadline)
            challenge?.let { request ->
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = requestedId == null,
                    onClick = { launchVerification(request) }) {
                    Text(if (request.usesSdk) "打开汽水安全验证" else "在独立页面完成官方验证")
                }
            }
            if (diagnostic.isNotBlank()) {
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("汽水登录诊断", diagnostic))
                        android.widget.Toast.makeText(context, "已复制脱敏诊断", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_8d9293d78b74), softWrap = true) }
            }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = requestedId == null,
                onClick = { generation++ }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_refresh_qr)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
}


@Composable
private fun AdditionalNativeQRDialog(provider: MusicAccountProvider, vault: MusicAccountVault,
                                     onSaved: (String) -> Unit, onClose: () -> Unit,
                                     methodSelector: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    var generation by remember { mutableIntStateOf(0) }
    var image by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var status by remember { mutableStateOf("正在获取二维码…") }
    var consentNeeded by remember { mutableStateOf(false) }
    var approved by remember { mutableStateOf(false) }
    var channel by remember(provider) { mutableStateOf("QQ") }
    LaunchedEffect(provider, generation, channel) {
        image = null; approved = false; consentNeeded = false
        status = "正在获取${provider.title}二维码…"
        var active: NativeAccountQr? = null
        try {
            val session: NativeAccountQr = when (provider) {
                MusicAccountProvider.QQ -> when (channel) {
                    "微信" -> QQWechatQr()
                    "QQ音乐" -> QQMusicAppQr()
                    else -> QQNativeQr()
                }
                MusicAccountProvider.KUGOU -> KugouNativeQr(context.applicationContext)
                else -> throw IOException("平台原生扫码尚未接入")
            }
            active = session
            image = withContext(Dispatchers.IO) { session.create() }
            status = if (provider == MusicAccountProvider.QQ) "请使用 $channel 扫码并确认"
                else "请使用官方 App 扫码并确认"
            while (true) {
                snapshotFlow { MusicRuntime.isForeground }.first { it }
                delay(3000)
                if (!MusicRuntime.isForeground) continue
                val phase = withContext(Dispatchers.IO) { session.poll() }
                when (phase) {
                    NativeAccountQr.Scan.Waiting -> status = "等待扫码"
                    NativeAccountQr.Scan.Scanned -> status = "已扫码，请确认登录"
                    NativeAccountQr.Scan.Expired -> { status = "二维码已过期，请刷新"; return@LaunchedEffect }
                    NativeAccountQr.Scan.Consent -> {
                        consentNeeded = true
                        status = "请确认继续 QQ 音乐账号授权"
                        val consent = kotlinx.coroutines.withTimeoutOrNull(session.remainingConsentMillis()) {
                            snapshotFlow { approved }.first { it }
                        }
                        consentNeeded = false
                        if (consent != true || session.remainingConsentMillis() <= 0L) {
                            status = "本次 QQ 音乐授权已过期，请刷新二维码"
                            return@LaunchedEffect
                        }
                        status = "正在验证 QQ 音乐账号…"
                        val authorized = withContext(Dispatchers.IO) { session.authorize() }
                        if (authorized !is NativeAccountQr.Scan.Success) {
                            status = "授权未完成，请重新扫码"; return@LaunchedEffect
                        }
                        currentCoroutineContext().ensureActive()
                        vault.saveAdditionalAccount(provider, authorized.credential, authorized.profile)
                        onSaved("${provider.title}账号已验证并加密保存")
                        return@LaunchedEffect
                    }
                    is NativeAccountQr.Scan.Success -> {
                        currentCoroutineContext().ensureActive()
                        vault.saveAdditionalAccount(provider, phase.credential, phase.profile)
                        onSaved("${provider.title}账号已验证并加密保存")
                        return@LaunchedEffect
                    }
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: AccountLoginError) { status = error.message.orEmpty() }
        catch (_: java.net.SocketTimeoutException) { status = "平台连接超时，请检查网络或切换扫码方式" }
        catch (_: Exception) {
            status = "${provider.title}登录响应或账号验证异常，请刷新二维码或切换扫码方式"
        }
        finally {
            if (currentCoroutineContext().isActive) consentNeeded = false
            withContext(NonCancellable + Dispatchers.IO) {
                try { active?.close() }
                catch (error: Exception) {
                    android.util.Log.w("NailongLogin", "Account cleanup failed: " + error.javaClass.simpleName)
                }
            }
        }
    }
    AppAlertDialog(onDismissRequest = onClose, title = "${provider.title}扫码登录") {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            methodSelector()
            if (provider == MusicAccountProvider.QQ) {
                AppSegmentedControl(items = listOf("QQ", "微信", "QQ音乐").map { it to it },
                    selected = channel, onSelected = { channel = it })
            }
            image?.let { Image(it.asImageBitmap(), "${provider.title}官方登录二维码", Modifier.size(210.dp)) }
            Text(status, style = AppTypography.subheadline)
            if (consentNeeded) {
                InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_cef48c129a8f))
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !approved, onClick = { approved = true }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_052af12a2e97)) }
            }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { generation++ }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_refresh_qr)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
}

private fun membershipDisplay(profile: NeteaseAccountProfile, platform: String): String {
    val expiry = profile.membershipExpiresAt
    val label = when {
        expiry > 0 && expiry <= System.currentTimeMillis() -> "已到期，待重新核验"
        profile.membership.isNotBlank() -> profile.membership
        profile.vipType > 0 -> "$platform 会员（等级未返回，类型码 ${profile.vipType}）"
        profile.vipType == 0 -> "普通账号"
        else -> "会员状态待核验"
    }
    return label + if (expiry > 0) " · 到期 " + java.text.DateFormat.getDateInstance().format(java.util.Date(expiry)) else ""
}
