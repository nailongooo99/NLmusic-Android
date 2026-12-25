package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*

internal fun isAccountSyncFailure(message: String): Boolean =
    listOf("失败", "身份变化", "身份不一致", "暂无法验证", "过期", "暂不可用", "异常").any { message.contains(it) }

@Composable
internal fun AccountSyncLines(message: String, modifier: Modifier = Modifier,
    normalColor: Color = LocalGlassColors.current.content) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        message.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            Text(line, style = AppTypography.subheadline,
                color = if (isAccountSyncFailure(line)) Color(0xFFE5484D) else normalColor)
        }
    }
}

@Composable
internal fun AccountSyncNote(message: String) {
    if (message.isNotBlank()) AppCard(Modifier.fillMaxWidth()) {
        AccountSyncLines(message, Modifier.fillMaxWidth().padding(13.dp))
    }
}
