package com.apple.android.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioCard
import kotlinx.coroutines.launch

/** Dedicated mandatory update surface: no music pages/actions are composed behind the gate. */
@Composable
fun UpdateRequiredScreen(manager: UpdateManager, version: String) {
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(manager) {
        while (true) {
            manager.refreshInstallStatus()
            kotlinx.coroutines.delay(1000L)
        }
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior())
            .padding(horizontal = 28.dp, vertical = 46.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("NLmusic", style = AppTypography.largeTitle)
        Spacer(Modifier.height(12.dp))
        Text("发现新版本 $version", style = AppTypography.title2)
        Spacer(Modifier.height(14.dp))
        Text(if (manager.remainingDeferrals(version) > 0) "可延迟更新，剩余 ${manager.remainingDeferrals(version)} 次。安装过程由 Android 系统确认。" else "延迟次数已用完，当前版本需要更新后继续使用。",
            style = AppTypography.subheadline)
        Spacer(Modifier.height(22.dp))
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(androidx.compose.ui.res.stringResource(R.string.localized_0ff983ee831d), style = AppTypography.headline)
                Text(manager.release?.message ?: "点击下方按钮获取新版更新内容。", style = AppTypography.body)
            }
        }
        Spacer(Modifier.height(16.dp))
        if (manager.release == null) {
            AppButton(onClick = { scope.launch { manager.loadRelease() } },
                modifier = Modifier.fillMaxWidth(), enabled = !manager.busy) {
                Text(androidx.compose.ui.res.stringResource(R.string.localized_dcc24c4f71b7))
            }
        } else {
            manager.release?.channels?.forEach { channel ->
                AppButton(onClick = {
                    scope.launch {
                        manager.download(channel)
                        if (manager.downloaded != null) manager.openInstaller()
                    }
                }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), enabled = !manager.busy) {
                    Text("下载：${channel.name}")
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (manager.busy && manager.progress >= 0) {
            Text("下载进度：${manager.progress}%", style = AppTypography.subheadline)
        }
        if (manager.status.isNotBlank()) {
            Text(manager.status, style = AppTypography.subheadline,
                modifier = Modifier.padding(top = 12.dp))
        }
        if (manager.downloaded != null) {
            Spacer(Modifier.height(22.dp))
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_02a781633066),
                style = AppTypography.caption1)
            Spacer(Modifier.height(12.dp))
            AppButton(onClick = { scope.launch { manager.openInstaller() } }, modifier = Modifier.fillMaxWidth(), enabled = !manager.busy) {
                Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_38d9881602cb))
            }
            if (manager.status.contains("系统要求确认安装")) {
                Spacer(Modifier.height(8.dp))
                AppButton(onClick = { if (!manager.continueInstallConfirmation()) scope.launch { manager.openInstaller(otherApps = true) } },
                    modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_8e6bfe413387)) }
            }
            Spacer(Modifier.height(8.dp))
            AppButton(onClick = { scope.launch { manager.openInstaller(otherApps = true) } },
                modifier = Modifier.fillMaxWidth()) {
                Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_697fbbb91c4f))
            }
        }
        if (manager.remainingDeferrals(version) > 0) {
            AppButton(onClick = { manager.defer(version) }, modifier = Modifier.fillMaxWidth(),
                enabled = !manager.busy) { Text("延迟更新（剩余 ${manager.remainingDeferrals(version)} 次）") }
        }
        Spacer(Modifier.height(18.dp))
    }
}
