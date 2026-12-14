package com.dino.message.corefeature.presentation.navigation

import com.dino.message.corefeature.presentation.ui.dino.DinoGlassButton
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoComposerBackdrop

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.ui.dino.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape

@Composable
internal fun PhoneMessagingUnavailableBar(onUsePhone: () -> Unit, glass: Boolean = false) {
    if (glass) {
        DinoGlassButton(
            label = stringResource(Res.string.messaging_use_phone),
            onClick = onUsePhone,
            backdrop = LocalDinoComposerBackdrop.current,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().testTag("encrypted_messaging_use_phone"),
        )
        return
    }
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
    settingsStyle: Boolean = false,
    onConfirm: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    val submit = {
        onConfirm(password)
        password = ""
    }
    val canSubmit = !busy && (!needsPassword || password.isNotEmpty())
    if (settingsStyle) {
        val title = stringResource(Res.string.messaging_use_phone_title)
        val cancel = stringResource(Res.string.messaging_not_now)
        val confirm = stringResource(Res.string.messaging_use_phone)
        val form: @Composable ColumnScope.() -> Unit = {
            DinoText(stringResource(Res.string.messaging_use_phone_body))
            if (needsPassword) {
                val label = stringResource(Res.string.password)
                val fieldShape = if (LocalSettingsEncryptionAlert.current != null) ContinuousRoundedCornerShape(14.dp)
                    else RoundedCornerShape(14.dp)
                DinoText(label, style = DinoTextStyle.Detail, color = dinoSettings.secondary)
                BasicTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .border(1.dp, dinoSettings.divider, fieldShape).padding(12.dp)
                        .semantics { contentDescription = label }
                        .testTag("phone_switch_password"),
                    textStyle = dinoTextStyle().copy(color = dinoSettings.text),
                    enabled = !busy,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    cursorBrush = SolidColor(dinoSettings.accent),
                )
            }
            error?.let { DinoStatus(it, error = true) }
        }
        val alertVisible = LocalSettingsEncryptionAlert.current
        if (alertVisible != null) {
            DinoSettingsAlert(
                title, onDismiss, visible = alertVisible, busy = busy,
                actions = listOf(
                    DinoAlertAction(cancel, onDismiss, DinoAlertRole.Cancel),
                    DinoAlertAction(
                        confirm, submit, enabled = canSubmit, busy = busy,
                        modifier = Modifier.testTag("phone_switch_confirm"),
                        icon = AppIcons.VpnKey,
                    ),
                ),
                body = form,
            )
        } else {
            DinoDialog(
                title, onDismiss, busy = busy,
                actions = {
                    DinoButton(cancel, onDismiss, enabled = !busy)
                    DinoButton(confirm, submit, Modifier.testTag("phone_switch_confirm"), enabled = canSubmit, filled = true, busy = busy)
                },
                body = form,
            )
        }
        return
    }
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
                onClick = submit,
                enabled = canSubmit,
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
    val settingsStyle = LocalDinoSettings.current != null
    if (current != null && !current.active) {
        UsePhoneForMessagingDialog(busy, error, current.expectedKey != null, dismiss, settingsStyle) { password ->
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
        val retry = error != null && current == null
        val message = error ?: stringResource(
            if (current?.active == true) Res.string.messaging_phone_ready else Res.string.messaging_checking_phone,
        )
        val action: () -> Unit = if (retry) ({
            if (!busy) {
                busy = true
                error = null
                scope.launch { refresh() }
            }
        }) else dismiss
        val actionLabel = stringResource(if (retry) Res.string.retry else Res.string.dismiss)
        if (settingsStyle) {
            val title = stringResource(Res.string.fix_message_encryption)
            val detail: @Composable ColumnScope.() -> Unit = {
                if (busy) DinoProgress()
                if (error != null) DinoStatus(message, error = true) else DinoText(message)
            }
            val alertVisible = LocalSettingsEncryptionAlert.current
            if (alertVisible != null) {
                DinoSettingsAlert(
                    title, dismiss, visible = alertVisible,
                    actions = listOf(DinoAlertAction(
                        actionLabel, action, if (retry) DinoAlertRole.Default else DinoAlertRole.Cancel,
                        icon = if (retry) AppIcons.Refresh else AppIcons.Close,
                    )),
                    body = detail,
                )
            } else {
                DinoDialog(title, dismiss, actions = { DinoButton(actionLabel, action) }, body = detail)
            }
            return
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(Res.string.fix_message_encryption)) },
            text = {
                Text(message)
            },
            confirmButton = {
                TextButton(onClick = action) { Text(actionLabel) }
            },
        )
    }
}
