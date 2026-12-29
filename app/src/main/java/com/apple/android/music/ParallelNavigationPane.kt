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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("NLmusic", style = AppTypography.title2, color = LocalGlassColors.current.content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        AppGroupedList {
            AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_2bab713fde4e), showTopSeparator = false, systemName = "chevron.backward", onClick = onBack)
            AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_9e3af30a80b7), detail = collection?.name ?: musicDestination(tab, secondary, null).title)
        }
        if (links.isNotEmpty()) AppGroupedList {
            links.forEachIndexed { i, (key, title) ->
                AppListRow(title, showTopSeparator = i > 0,
                    detail = if (secondary == key) "当前" else null, onClick = { onSecondary(key) })
            }
        }
    }
}
