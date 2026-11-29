package com.dino.message.corefeature.presentation.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.dino.message.composeapp.generated.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PhoneMessagingUnavailableBar(onUsePhone: () -> Unit) {
    TextButton(
        onClick = onUsePhone,
        modifier = Modifier.fillMaxWidth()
            .navigationBarsPadding()
            .testTag("encrypted_messaging_use_phone"),
    ) {
        Text(stringResource(Res.string.messaging_use_phone))
    }
}

@Composable
internal fun UsePhoneForMessagingDialog(
    busy: Boolean,
    error: String?,
    needsPassword: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(Res.string.messaging_use_phone_title)) },
        text = {
            Column {
                Text(stringResource(Res.string.messaging_use_phone_body))
                if (needsPassword) {
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        modifier = Modifier.testTag("phone_switch_password"),
                        label = { Text(stringResource(Res.string.password)) },
                        singleLine = true, enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
                error?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(password)
                    password = ""
                },
                enabled = !busy && (!needsPassword || password.isNotEmpty()),
                modifier = Modifier.testTag("phone_switch_confirm"),
            ) { Text(stringResource(Res.string.messaging_use_phone)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.messaging_not_now)) }
        },
    )
}

internal data class PhoneMessagingStatus(val active: Boolean, val expectedKey: String?)

@Composable
internal fun PhoneMessagingSettingsDialog(
    load: suspend () -> PhoneMessagingStatus,
    replace: suspend (String?, String) -> Unit,
    dismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<PhoneMessagingStatus?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val failure = stringResource(Res.string.messaging_setup_failed)
    val changed = stringResource(Res.string.messaging_key_changed)
    suspend fun refresh() {
        try {
            status = load()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = failure
        } finally {
            busy = false
        }
    }
    LaunchedEffect(Unit) { refresh() }
    val current = status
    if (current != null && !current.active) {
        UsePhoneForMessagingDialog(busy, error, current.expectedKey != null, dismiss) { password ->
            busy = true
            error = null
            scope.launch {
                try {
                    replace(current.expectedKey, password)
                    dismiss()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: ActiveMessagingKeyChanged) {
                    status = null
                    error = changed
                    refresh()
                } catch (_: Exception) {
                    error = failure
                } finally {
                    busy = false
                }
            }
        }
    } else {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(Res.string.fix_message_encryption)) },
            text = {
                Text(error ?: stringResource(if (current?.active == true) Res.string.messaging_phone_ready else Res.string.messaging_checking_phone))
            },
            confirmButton = {
                if (error != null && current == null) {
                    TextButton(onClick = {
                        busy = true
                        error = null
                        scope.launch { refresh() }
                    }) { Text(stringResource(Res.string.retry)) }
                } else {
                    TextButton(onClick = dismiss) { Text(stringResource(Res.string.dismiss)) }
                }
            },
        )
    }
}
