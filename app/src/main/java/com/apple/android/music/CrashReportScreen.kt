package com.apple.android.music

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

/** Shader-free emergency UI: no account, player, or glass initialization required. */
@Composable
internal fun CrashReportScreen(report: CrashReportStore.Pending, background: Color, foreground: Color,
                               secondary: Color, onContinue: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("No output stream")
                    output.bufferedWriter(Charsets.UTF_8).use { it.write(report.text) }
                }
                status = "日志已导出"
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { status = "日志导出失败，请重试" }
        }
    }
    Column(Modifier.fillMaxSize().background(background).safeDrawingPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_bc8a5f258aab), fontSize = 24.sp, color = foreground)
        Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_fd765e40d277), color = secondary)
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior())) {
            SelectionContainer { Text(report.text, color = foreground, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
        }
        if (status.isNotBlank()) Text(status, color = foreground)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { save.launch("NLmusic-crash-${report.timestamp}.txt") }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_b8f32d284848)) }
            Button(onClick = { scope.launch {
                withContext(Dispatchers.IO) { CrashReportStore.acknowledge(context, report) }
                onContinue()
            } }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_7d8d7ebcfe76)) }
        }
    }
}
