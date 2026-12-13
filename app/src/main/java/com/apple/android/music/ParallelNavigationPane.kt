package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors

/** A navigation-only pane: do not duplicate a live Home/Brush/Settings composition
 * or start a second network request simply because a device changes posture. */
@Composable
internal fun ParallelNavigationPane(tab: String, secondary: String?, collection: MusicCollection?,
                                   onTab: (String) -> Unit, onSecondary: (String) -> Unit,
                                   onBack: () -> Unit) {
    val links = when (tab) {
        "settings" -> listOf("accounts" to "账号设置", "network" to "音源设置", "downloads" to "下载设置",
            "storage" to "存储空间管理", "backup" to "备份管理", "networkUsage" to "网络用量统计",
            "about" to "关于软件", "disclaimer" to "免责声明", "license" to "开源协议", "privacy" to "隐私政策")
        "mine" -> listOf("stats" to "听歌统计", "downloads" to "下载设置", "backup" to "备份管理")
        else -> emptyList()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("平行视窗", style = AppTypography.title2, color = LocalGlassColors.current.content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        AppGroupedList {
            AppListRow("返回上一级", showTopSeparator = false, systemName = "chevron.backward", onClick = onBack)
            AppListRow("当前页面", detail = collection?.name ?: musicDestination(tab, secondary, null).title)
        }
        if (links.isNotEmpty()) AppGroupedList {
            links.forEachIndexed { i, (key, title) ->
                AppListRow(title, showTopSeparator = i > 0,
                    detail = if (secondary == key) "当前" else null, onClick = { onSecondary(key) })
            }
        }
        AppGroupedList {
            listOf("home" to "首页", "brush" to "刷歌", "mine" to "我的", "settings" to "设置").forEachIndexed { i, (key, title) ->
                AppListRow(title, showTopSeparator = i > 0, detail = if (tab == key) "当前" else null,
                    onClick = { onTab(key) })
            }
        }
    }
}
