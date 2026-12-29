package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CurrentQqConnectionDialog(onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val server = remember { CurrentMusicServices.selectedServer(context) }
    val scope = rememberCoroutineScope()
    var bearer by remember { mutableStateOf("") }
    var session by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    AppAlertDialog(onDismissRequest = { if (!busy) onClose() }, title = stringResource(R.string.current_qq_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InfoNote(stringResource(R.string.current_qq_help))
            Text(CurrentQqSession.connectedServer ?: server)
            if (CurrentQqSession.connectedServer != null) {
                AppButton(onClick = { CurrentQqSession.disconnect(); onClose() }) {
                    Text(stringResource(R.string.current_qq_disconnect))
                }
            } else {
                AppTextField(bearer, { bearer = it }, placeholder = stringResource(R.string.current_qq_bearer),
                    enabled = !busy, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                AppTextField(session, { session = it }, placeholder = stringResource(R.string.current_qq_token),
                    enabled = !busy, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (error) InfoNote(stringResource(R.string.current_qq_failed))
                AppButton(enabled = !busy && bearer.isNotBlank() && session.isNotBlank(), onClick = {
                    busy = true; error = false
                    scope.launch {
                        try {
                            CurrentQqSession.connect(context, server, bearer.trim(), session.trim())
                            bearer = ""; session = ""; onClose()
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { error = true }
                        finally { busy = false }
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (busy) R.string.current_qq_checking else R.string.current_qq_connect))
                }
            }
        }
    }
}
