package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal data class SettingSearchEntry(val title: String, val destination: String)
internal val settingSearchEntries = listOf(
    SettingSearchEntry("UI样式", "settings:theme"),
    SettingSearchEntry("明暗外观", "settings:theme"),
    SettingSearchEntry("界面语言", "settings:theme"),
    SettingSearchEntry("主题颜色", "settings:theme"),
    SettingSearchEntry("页面背景", "settings:theme"),
    SettingSearchEntry("点按震动触感反馈", "settings:theme"),
    SettingSearchEntry("预测性返回手势（试验性）", "settings:theme"),
    SettingSearchEntry("小米超级岛歌词（试验性）", "settings:xiaomiIsland"),
    SettingSearchEntry("ColorOS锁屏岛歌词（试验性）", "settings:colorOsIsland"),
    SettingSearchEntry("自定义背景下控件透明", "settings:theme"),
    SettingSearchEntry("悬浮底栏标签显示方式", "settings:theme"),
    SettingSearchEntry("全局界面缩放设置", "settings:theme"),
    SettingSearchEntry("刷新率", "settings:theme"),
    SettingSearchEntry("COUI模糊效果", "settings:theme"),
    SettingSearchEntry("手动重试 COUI 模糊效果", "settings:theme"),
    SettingSearchEntry("下次启动重新尝试完整视觉效果", "settings:theme"),
    SettingSearchEntry("液态玻璃折射（实验性）", "settings:theme"),
    SettingSearchEntry("启用色散", "settings:theme"),
    SettingSearchEntry("记住播放进度", "settings:playback"),
    SettingSearchEntry("启动软件时自动播放", "settings:playback"),
    SettingSearchEntry("允许播放试听片段", "settings:playback"),
    SettingSearchEntry("显示桌面歌词", "settings:playback"),
    SettingSearchEntry("歌词推送", "settings:playback"),
    SettingSearchEntry("显示歌词翻译", "settings:playback"),
    SettingSearchEntry("显示歌词罗马音", "settings:playback"),
    SettingSearchEntry("显示蓝牙歌词（完整）", "settings:playback"),
    SettingSearchEntry("与其他应用同时播放", "settings:playback"),
    SettingSearchEntry("蓝牙耳机断连时自动暂停播放", "settings:playback"),
    SettingSearchEntry("歌曲衔接", "settings:playback"),
    SettingSearchEntry("播放器样式", "settings:playback"),
    SettingSearchEntry("封面动态取色", "settings:playback"),
    SettingSearchEntry("环境流体动画", "settings:playback"),
    SettingSearchEntry("进度条光束", "settings:playback"),
    SettingSearchEntry("副歌进度标记", "settings:playback"),
    SettingSearchEntry("三行歌词预览", "settings:playback"),
    SettingSearchEntry("显示剩余播放时间", "settings:playback"),
    SettingSearchEntry("沉浸式高对比度控件", "settings:playback"),
    SettingSearchEntry("位于播放页时屏幕常亮", "settings:playback"),
    SettingSearchEntry("预加载下一首", "settings:playback"),
    SettingSearchEntry("允许计费网络预加载", "settings:playback"),
    SettingSearchEntry("边听边存", "settings:playback"),
    SettingSearchEntry("边听边存存储上限", "settings:playback"),
    SettingSearchEntry("歌词设置", "settings:playback"),
    SettingSearchEntry("歌词动画", "settings:playback"),
    SettingSearchEntry("时间偏移（仅此歌曲）", "settings:playback"),
    SettingSearchEntry("显示热门搜索", "settings:search"),
    SettingSearchEntry("默认搜索范围", "settings:search"),
    SettingSearchEntry("显示历史搜索记录", "settings:search"),
    SettingSearchEntry("清空搜索历史", "settings:search"),
    SettingSearchEntry("备份管理", "settings:data"),
    SettingSearchEntry("存储空间管理", "settings:data"),
    SettingSearchEntry("网络用量统计", "settings:data"),
    SettingSearchEntry("下载设置", "settings:data"),
    SettingSearchEntry("关于软件", "settings:data"),
    SettingSearchEntry("数据与软件", "settings:data"),
    SettingSearchEntry("Wi-Fi", "network"),
    SettingSearchEntry("蜂窝网络", "network"),
    SettingSearchEntry("计费网络／个人热点", "network"),
    SettingSearchEntry("其他非计费网络", "network"),
    SettingSearchEntry("优先全景声", "network"),
    SettingSearchEntry("最近成功读取时间", "network"),
    SettingSearchEntry("解析测速", "network"),
    SettingSearchEntry("音质检测", "network"),
    SettingSearchEntry("添加或导入自定义音源", "network"),
    SettingSearchEntry("第三方音源网络防护", "network"),
    SettingSearchEntry("删除音源", "network"),
    SettingSearchEntry("歌词来源", "network"),
    SettingSearchEntry("下载路径", "downloads"),
    SettingSearchEntry("默认下载音质", "downloads"),
    SettingSearchEntry("自动降低下载音质", "downloads"),
    SettingSearchEntry("文件命名格式", "downloads"),
    SettingSearchEntry("写入歌曲标签（标题、歌手、专辑）", "downloads"),
    SettingSearchEntry("下载后写入专辑图片（如果可用）", "downloads"),
    SettingSearchEntry("下载后写入歌词（如果可用）", "downloads"),
    SettingSearchEntry("写入歌词翻译", "downloads"),
    SettingSearchEntry("写入歌词罗马音", "downloads"),
    SettingSearchEntry("写入增强歌词信息", "downloads"),
    SettingSearchEntry("暂无下载任务", "downloads"),
    SettingSearchEntry("我的收藏", "backup"),
    SettingSearchEntry("播放历史", "backup"),
    SettingSearchEntry("已导入歌单", "backup"),
    SettingSearchEntry("搜索历史", "backup"),
    SettingSearchEntry("听歌统计", "backup"),
    SettingSearchEntry("跨平台优选音源", "backup"),
    SettingSearchEntry("全局实时备份同步", "backup"),
    SettingSearchEntry("备份目录", "backup"),
    SettingSearchEntry("恢复向导", "backup"),
    SettingSearchEntry("恢复默认备份目录", "backup"),
    SettingSearchEntry("同步状态", "backup"),
    SettingSearchEntry("立即备份", "backup"),
    SettingSearchEntry("历史版本", "backup"),
    SettingSearchEntry("保留当前数据并开始同步", "backup"),
    SettingSearchEntry("继续上次恢复", "backup"),
    SettingSearchEntry("恢复到操作前", "backup"),
    SettingSearchEntry("放弃未完成的恢复", "backup"),
    SettingSearchEntry("导出备份文件", "backup"),
    SettingSearchEntry("导入备份文件", "backup"),
    SettingSearchEntry("软件名称", "about"),
    SettingSearchEntry("软件版本", "about"),
    SettingSearchEntry("系统要求", "about"),
    SettingSearchEntry("开发者", "about"),
    SettingSearchEntry("联系方式", "about"),
    SettingSearchEntry("闪退日志", "about"),
    SettingSearchEntry("全局运行日志", "about"),
    SettingSearchEntry("查看运行日志", "about"),
    SettingSearchEntry("清空历史运行日志", "about"),
    SettingSearchEntry("导出运行日志（TXT）", "about"),
    SettingSearchEntry("开源协议", "about"),
    SettingSearchEntry("免责声明", "about"),
    SettingSearchEntry("隐私政策", "about"),
    SettingSearchEntry("全平台听歌记录", "storage"),
    SettingSearchEntry("有效听过的不同歌曲", "storage"),
    SettingSearchEntry("有效播放次数", "storage"),
    SettingSearchEntry("连续听歌天数", "storage"),
    SettingSearchEntry("还没有有效播放记录", "storage"),
    SettingSearchEntry("暂时没有记录", "storage"),
    SettingSearchEntry("音乐、歌单及素材缓存", "storage"),
    SettingSearchEntry("已播放及预取音频片段", "storage"),
    SettingSearchEntry("音乐封面", "storage"),
    SettingSearchEntry("歌词文件", "storage"),
    SettingSearchEntry("已访问歌单详情", "storage"),
    SettingSearchEntry("临时 UI 素材", "storage"),
    SettingSearchEntry("缓存容量上限", "storage"),
    SettingSearchEntry("刷新使用量", "storage"),
    SettingSearchEntry("清理缓存资源", "storage"),
    SettingSearchEntry("当前账号", "accounts"),
    SettingSearchEntry("汽水天天送会员", "accounts"),
    SettingSearchEntry("汽水播放签名器", "accounts"),
    SettingSearchEntry("同步汽水播放记录", "accounts"),
    SettingSearchEntry("重置登录设备", "accounts"),
    SettingSearchEntry("音乐平台账号", "accounts"),
    SettingSearchEntry("账号设置", "accounts"),
    SettingSearchEntry("网易云音乐", "accounts"),
    SettingSearchEntry("QQ音乐", "accounts"),
    SettingSearchEntry("汽水音乐", "accounts"),
    SettingSearchEntry("网络用量统计", "networkUsage"),
    SettingSearchEntry("流量统计", "networkUsage"),
    SettingSearchEntry("我的下载", "myDownloads"),
    SettingSearchEntry("边听边存文件夹", "listenSave"),
    SettingSearchEntry("公告", "announcement")
)
private fun normalizedSearch(value: String): String =
    value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

private val synonyms = mapOf(
    "UI样式" to "界面 皮肤 coloros ios glass 液态玻璃",
    "明暗外观" to "深色 暗黑 黑夜 夜间 白天 亮色 dark light",
    "主题颜色" to "壁纸 动态取色 莫奈 monet 配色",
    "全局界面缩放设置" to "大小 字体 dpi 缩放",
    "刷新率" to "帧率 高刷 hz fps",
    "COUI模糊效果" to "毛玻璃 高斯模糊 blur",
    "时间偏移（仅此歌曲）" to "歌词延迟 提前 对轴 歌词不同步 offset",
    "歌词动画" to "逐字 卡拉OK 滚动 动效 aml amll",
    "显示桌面歌词" to "悬浮歌词 浮窗 lyric overlay",
    "边听边存" to "自动下载 离线 自动缓存 听歌保存 offline",
    "边听边存存储上限" to "容量 磁盘 空间 限额 自动保存限制",
    "边听边存文件夹" to "自动下载列表 离线歌曲 缓存音乐",
    "备份管理" to "恢复 导入 导出 迁移 重装 backup restore",
    "恢复向导" to "重装 旧备份 恢复目录 文件夹授权 saf",
    "存储空间管理" to "清理 磁盘 内存 缓存 空间 storage",
    "音乐平台账号" to "登录 登陆 账户 account",
    "歌词来源" to "歌词源 lrc lrclib",
    "网络用量统计" to "流量 数据 网络 消耗",
    "默认下载音质" to "码率 比特率 无损 flac 音质",
    "默认搜索范围" to "全网 全平台 搜索引擎",
    "位于播放页时屏幕常亮" to "防熄屏 不息屏 keep awake",
    "允许计费网络预加载" to "移动数据 蜂窝流量 预取",
    "优先全景声" to "杜比 atmos dolby",
    "点按震动触感反馈" to "触觉 振动 haptic",
)
private data class IndexedSetting(val entry: SettingSearchEntry, val text: String, val pinyin: String,
                                  val initials: String, val aliases: List<String>)
private val settingIndex: List<IndexedSetting> by lazy {
    val transliterator = runCatching {
        android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII")
    }.getOrNull()
    settingSearchEntries.map { entry ->
        val title = entry.title
        val aliases = synonyms[title].orEmpty().split(Regex("\\s+")).filter { it.isNotBlank() }
        val group = if (entry.destination.startsWith("settings:")) settingsSectionTitle(entry.destination.substringAfter(":")) else ""
        fun latin(text: String): String = runCatching { transliterator?.transliterate(text) ?: text }.getOrDefault(text)
        val words = latin(title).split(Regex("[^A-Za-z0-9]+")).filter { it.isNotBlank() }
        IndexedSetting(entry, normalizedSearch(title + group), normalizedSearch(latin(title)),
            words.joinToString("") { it.take(1).lowercase(Locale.ROOT) }, aliases.flatMap {
                listOf(normalizedSearch(it), normalizedSearch(latin(it)))
            }.filter { it.isNotBlank() })
    }
}
internal fun searchSettings(query: String, context: android.content.Context? = null): List<SettingSearchEntry> {
    val term = normalizedSearch(query)
    if (term.isBlank()) return emptyList()
    fun score(row: IndexedSetting): Int = when {
        normalizedSearch(row.entry.title) == term || context?.let { normalizedSearch(localizeLabel(it, row.entry.title)) == term } == true -> 100
        context?.let { normalizedSearch(localizeLabel(it, row.entry.title)).contains(term) } == true -> 75
        row.pinyin == term || row.initials == term -> 90
        row.aliases.any { it == term } -> 80
        row.text.contains(term) -> 70
        row.pinyin.contains(term) || row.initials.startsWith(term) -> 60
        row.aliases.any { it.contains(term) } -> 50
        else -> {
            var at = 0
            for (c in row.text) if (at < term.length && term[at] == c) at++
            if (at == term.length) 20 else 0
        }
    }
    return settingIndex.map { it to score(it) }.filter { it.second > 0 }
        .sortedByDescending { it.second }.map { it.first.entry }
}

/** Per-navigation request, not a permanent page selection. Search never toggles a setting. */
internal class SettingSearchFocus(val entry: SettingSearchEntry) {
    val title get() = entry.title
    val rowTitle get() = when (title) {
        "歌词动画", "时间偏移（仅此歌曲）" -> "歌词设置"
        "账号设置" -> "音乐平台账号"
        "允许计费网络预加载" -> "允许计费网络预加载"
        else -> title
    }
    var found by mutableStateOf(false)
    var highlight by mutableStateOf(true)
}
internal val LocalSettingSearchFocus = staticCompositionLocalOf<SettingSearchFocus?> { null }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.settingSearchAnchor(title: String): Modifier {
    val focus = LocalSettingSearchFocus.current ?: return this
    if (title != focus.rowTitle && title != localizedLabel(focus.rowTitle)) return this
    val requester = remember(focus, title) { BringIntoViewRequester() }
    var placed by remember(focus, title) { mutableStateOf(false) }
    LaunchedEffect(focus, placed) {
        if (placed) {
            focus.found = true
            requester.bringIntoView()
        }
    }
    val tint = LocalGlassColors.current.accent.copy(alpha = .13f)
    return this.bringIntoViewRequester(requester).onGloballyPositioned { placed = true }
        .then(if (focus.highlight) Modifier.background(tint) else Modifier)
}

@Composable
internal fun LocateSetting(state: LazyListState, focus: SettingSearchFocus?) {
    LaunchedEffect(state, focus) {
        if (focus == null) return@LaunchedEffect
        val count = withTimeoutOrNull(4_000L) {
            snapshotFlow { state.layoutInfo.totalItemsCount }.first { it > 0 }
        } ?: return@LaunchedEffect
        if (!focus.found) {
            val original = state.firstVisibleItemIndex
            for (index in 0 until count.coerceAtMost(160)) {
                if (focus.found) break
                state.scrollToItem(index)
                // Let both LazyColumn and its grouped children measure before trying the next item.
                withFrameNanos { }; withFrameNanos { }
            }
            if (!focus.found) state.scrollToItem(original.coerceIn(0, count - 1))
        }
        kotlinx.coroutines.delay(4_000)
        focus.highlight = false
    }
}
