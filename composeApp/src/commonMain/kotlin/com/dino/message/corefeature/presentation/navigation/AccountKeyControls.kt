package com.dino.message.corefeature.presentation.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.authfeature.presentation.screen.PrivateKeyAlertContent
import com.dino.message.authfeature.presentation.screen.RegisterContent
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.password
import com.dino.message.composeapp.generated.resources.confirm
import com.dino.message.composeapp.generated.resources.dismiss
import com.dino.message.composeapp.generated.resources.error_password_require_letter
import com.dino.message.composeapp.generated.resources.error_password_require_number
import com.dino.message.composeapp.generated.resources.import_key_backup
import com.dino.message.composeapp.generated.resources.paste_key_backup
import com.dino.message.composeapp.generated.resources.private_key_backup_label
import com.dino.message.composeapp.generated.resources.replace_messaging_key
import com.dino.message.composeapp.generated.resources.reset_encryption_key_body
import com.dino.message.composeapp.generated.resources.reset_encryption_key_title
import com.dino.message.composeapp.generated.resources.back_to_register
import com.dino.message.composeapp.generated.resources.private_key_backup_mismatch
import com.dino.message.composeapp.generated.resources.registration_resume_password
import com.dino.message.composeapp.generated.resources.registration_copy_backup_first
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.screen.PrivateKeyResetDialogContent
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AccountKeyControls(
    keys: AccountKeyWorkflow,
    unlocked: AccountKeyRecord?,
    onUnlock: (AccountKeyRecord?) -> Unit,
    onSessionExpired: () -> Unit,
    showReset: Boolean = true,
) {
    var passphrase by remember { mutableStateOf("") }
    var backup by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var staged by remember { mutableStateOf<AccountKeyRecord?>(null) }
    var acknowledged by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(if (unlocked == null) "Messaging key is locked or missing." else "Messaging key is unlocked.") }
    val scope = rememberCoroutineScope()
    val backupMismatch = stringResource(Res.string.private_key_backup_mismatch)
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ShellSessionExpiredException) {
                onSessionExpired()
            } catch (_: AccountKeyBackupMismatchException) {
                status = backupMismatch
            } catch (_: Exception) {
                status = "Could not complete the key operation. Check the backup, passphrase, or connection."
            } finally {
                busy = false
            }
        }
    }
    val canOpen = !busy && (!keys.needsPassphrase || passphrase.length >= 12)
    Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
        Text(status)
        if (unlocked != null) {
            TextButton(onClick = {
                onUnlock(null)
                staged = null
                passphrase = ""
                status = "Messaging key is locked."
            }) { Text("Lock key") }
        } else {
            if (keys.needsPassphrase) SecretField("Vault passphrase (at least 12 characters)", passphrase, { passphrase = it })
            Button(enabled = canOpen, onClick = {
                run {
                    val key = keys.open(passphrase)
                    onUnlock(key)
                    status = if (key == null) "No matching backup found." else "Messaging key is unlocked."
                    if (key != null) passphrase = ""
                }
            }) { Text("Unlock key") }
            BackupImportFields(backup, { backup = it }, canOpen) {
                run {
                    onUnlock(keys.importBackup(passphrase, backup.trim()))
                    backup = ""
                    passphrase = ""
                    status = "Messaging key is unlocked."
                }
            }
            if (showReset) {
                TextButton(enabled = canOpen, onClick = { run { staged = keys.prepareReset(passphrase); acknowledged = false } }) {
                    Text("Prepare a new messaging key")
                }
                staged?.let { record ->
                    Text("Replacing your key may make older encrypted messages unreadable.")
                    BackupAcknowledgment(record.privateKey, acknowledged, { acknowledged = it })
                    SecretField("Account password", password, { password = it })
                    Button(enabled = canOpen && acknowledged && password.isNotEmpty(), onClick = {
                        run {
                            try {
                                onUnlock(keys.replaceKey(passphrase, password))
                                staged = null
                                passphrase = ""
                                status = "Messaging key was replaced."
                            } finally {
                                password = ""
                            }
                        }
                    }) { Text("Replace key") }
                }
            }
        }
    }
}

@Composable
private fun BackupImportFields(
    backup: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    onImport: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    SecretField(
        stringResource(Res.string.private_key_backup_label),
        backup,
        onChange,
        Modifier.fillMaxWidth().testTag("private_key_backup"),
    )
    TextButton(
        enabled = enabled,
        onClick = { clipboard.getText()?.text?.takeIf(String::isNotBlank)?.let(onChange) },
    ) {
        Text(stringResource(Res.string.paste_key_backup))
    }
    Button(enabled = enabled && backup.isNotBlank(), onClick = onImport) {
        Text(stringResource(Res.string.import_key_backup))
    }
}

@Composable
internal fun LoginBackupDialog(
    busy: Boolean,
    error: String?,
    onCancel: () -> Unit,
    onImport: (String) -> Unit,
    onReplace: () -> Unit,
) {
    var backup by remember { mutableStateOf("") }
    var confirmReplacement by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(stringResource(if (confirmReplacement) Res.string.reset_encryption_key_title else Res.string.import_key_backup))
        },
        text = {
            Column {
                if (confirmReplacement) {
                    Text(stringResource(Res.string.reset_encryption_key_body))
                } else {
                    BackupImportFields(backup, { backup = it }, !busy) { onImport(backup) }
                }
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (confirmReplacement) onReplace() else confirmReplacement = true },
                enabled = !busy,
            ) {
                Text(stringResource(if (confirmReplacement) Res.string.confirm else Res.string.replace_messaging_key))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !busy) {
                Text(stringResource(Res.string.dismiss))
            }
        },
    )
}

@Composable
internal fun MobileKeyResetDialog(
    prepare: suspend () -> String,
    replace: suspend (String) -> Unit,
    dismiss: () -> Unit,
    onSessionExpired: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var staged by remember { mutableStateOf<String?>(null) }
    var accepted by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val record = staged
    PrivateKeyResetDialogContent(
        isSubmitting = busy,
        errorMessage = error,
        onDismiss = dismiss,
        confirmEnabled = record == null || (accepted && password.isNotBlank()),
        onConfirmReset = {
            if (!busy) {
                busy = true
                error = null
                scope.launch {
                    try {
                        if (record == null) {
                            staged = prepare()
                        } else {
                            replace(password)
                            dismiss()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: ShellSessionExpiredException) {
                        dismiss()
                        onSessionExpired()
                    } catch (_: Exception) {
                        error = "Could not reset the messaging key. Check your password and connection, then retry."
                    } finally {
                        busy = false
                        password = ""
                    }
                }
            }
        },
        recoveryFields = {
            if (record != null) {
                BackupAcknowledgment(record, accepted, { accepted = it })
                SecretField(
                    stringResource(Res.string.password),
                    password,
                    { password = it },
                    Modifier.fillMaxWidth().testTag("key_reset_password"),
                )
            }
        },
    )
}

@Composable
internal fun MobileRegistrationConfirmation(
    privateKey: String?,
    requiresPassword: Boolean,
    busy: Boolean,
    error: String?,
    onConfirm: (String) -> Unit,
    onBack: () -> Unit,
    onRetryPrivateKey: () -> Unit = {},
) {
    var copied by remember(privateKey) { mutableStateOf(false) }
    var showFullKey by remember(privateKey) { mutableStateOf(false) }
    var password by remember(privateKey) { mutableStateOf("") }
    var localError by remember(privateKey) { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val copyFirst = stringResource(Res.string.registration_copy_backup_first)
    val enterPassword = stringResource(Res.string.registration_resume_password)
    PrivateKeyAlertContent(
        privateKey = privateKey,
        hasCopied = copied,
        showFullKey = showFullKey,
        confirmErrorMessage = localError ?: error,
        isConfirmLoading = busy,
        onRetryPrivateKey = onRetryPrivateKey,
        onBackToRegister = onBack,
        onCopyPrivateKey = {
            clipboard.setText(AnnotatedString(privateKey.orEmpty()))
            copied = true
            localError = null
        },
        onToggleShowFullKey = { showFullKey = !showFullKey },
        onContinue = {
            if (!busy) {
                when {
                    !copied -> localError = copyFirst
                    requiresPassword && password.isEmpty() -> localError = enterPassword
                    else -> {
                        localError = null
                        onConfirm(password)
                        password = ""
                    }
                }
            }
        },
        confirmationFields = {
            if (requiresPassword) {
                SecretField(
                    stringResource(Res.string.password),
                    password,
                    {
                        password = it
                        localError = null
                    },
                    Modifier.fillMaxWidth().testTag("signup_resume_password"),
                )
            }
            if (!privateKey.isNullOrEmpty()) {
                TextButton(onClick = onBack, enabled = !busy, modifier = Modifier.testTag("signup_back")) {
                    Text(stringResource(Res.string.back_to_register))
                }
            }
        },
    )
}

@Composable
internal fun RegistrationControls(
    keys: AccountKeyWorkflow,
    onBack: () -> Unit,
    onSignIn: (String, String) -> Unit,
    mobileAppearance: Boolean,
    currentLanguage: AppLanguage = AppLanguage.English,
    onToggleLanguage: () -> Unit = {},
    initialUsername: String = "",
    initialError: String? = null,
    onRegistrationStarted: ((String, String, AccountKeyRecord) -> Unit)? = null,
    registrationInProgress: Boolean = false,
) {
    var username by remember(initialUsername) { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var staged by remember { mutableStateOf<AccountKeyRecord?>(null) }
    var acknowledged by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember(initialError) { mutableStateOf(initialError.orEmpty()) }
    var referralCode by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val passwordNeedsLetter = stringResource(Res.string.error_password_require_letter)
    val passwordNeedsNumber = stringResource(Res.string.error_password_require_number)
    fun run(action: suspend () -> Unit) {
        if (busy) return
        status = ""
        busy = true
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (rejected: RegistrationStartRejected) {
                status = rejected.reason ?: "The server could not start registration. Try again."
            } catch (_: Exception) {
                status = "Registration could not be completed. Verify the details and retry."
            } finally {
                busy = false
            }
        }
    }

    val record = staged
    if (record == null) {
        RegisterContent(
            username = username,
            password = password,
            referralCode = referralCode,
            registerErrorMessage = status.ifEmpty { null },
            registerLoading = busy || registrationInProgress,
            currentLanguage = if (mobileAppearance) currentLanguage else AppLanguage.English,
            isUsernameFormatValid = { it.matches(Regex("[A-Za-z0-9._-]+")) },
            onUsernameChange = {
                username = it
                status = ""
            },
            onPasswordChange = {
                password = it
                status = ""
            },
            onReferralCodeChange = {
                referralCode = it
                status = ""
            },
            onRegisterClick = {
                if (busy || registrationInProgress) return@RegisterContent
                when {
                    password.none { it in 'A'..'Z' || it in 'a'..'z' } -> status = passwordNeedsLetter
                    password.none { it.isDigit() } -> status = passwordNeedsNumber
                    keys.needsPassphrase && passphrase.length < 12 -> {
                        status = "Use a vault passphrase of at least 12 characters."
                    }
                    else -> run {
                        val account = username.trim()
                        val record = keys.beginRegistration(account, password, passphrase, referralCode.trim().ifBlank { null })
                        if (onRegistrationStarted == null) {
                            staged = record
                        } else {
                            onRegistrationStarted(account, password, record)
                            password = ""
                        }
                    }
                }
            },
            onAlreadyHaveAccountClick = onBack,
            onToggleLanguage = onToggleLanguage,
            showLanguageToggle = mobileAppearance,
            extraFields = {
                if (keys.needsPassphrase) SecretField("Vault passphrase", passphrase, { passphrase = it })
            },
        )
        return
    }
    fun confirmRegistration() {
        if (!acknowledged) {
            status = "Please copy your private key first."
            return
        }
    run {
        when (keys.confirmRegistration(username.trim(), passphrase)) {
            in 200..299, 404, 409 -> onSignIn(username.trim(), password)
            410 -> {
                staged = null
                acknowledged = false
                status = "Registration expired. Start again."
            }
            else -> status = "Registration could not be confirmed. Check the account and try again."
        }
    }
    }

    if (mobileAppearance) {
        var showFullKey by remember(record) { mutableStateOf(false) }
        val clipboard = LocalClipboardManager.current
        PrivateKeyAlertContent(
            privateKey = record.privateKey,
            hasCopied = acknowledged,
            showFullKey = showFullKey,
            confirmErrorMessage = status.ifEmpty { null },
            isConfirmLoading = busy,
            onRetryPrivateKey = {},
            onBackToRegister = onBack,
            onCopyPrivateKey = {
                clipboard.setText(AnnotatedString(record.privateKey))
                acknowledged = true
                status = ""
            },
            onToggleShowFullKey = { showFullKey = !showFullKey },
            onContinue = ::confirmRegistration,
        )
        return
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Confirm registration", style = MaterialTheme.typography.headlineSmall)
            if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.error)
            BackupAcknowledgment(record.privateKey, acknowledged, { acknowledged = it })
            Button(
                modifier = Modifier.fillMaxWidth().testTag("signup_confirm"),
                enabled = !busy && acknowledged && password.isNotEmpty(),
                onClick = ::confirmRegistration,
            ) { Text("Confirm registration") }
            TextButton(onClick = onBack, enabled = !busy) { Text("Back to sign in") }
        }
    }
}

@Composable
private fun SecretField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(value, onChange, modifier = modifier, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation())
}

@Composable
private fun BackupAcknowledgment(privateKey: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val clipboard = LocalClipboardManager.current
    TextButton(onClick = { clipboard.setText(AnnotatedString(privateKey)) }) { Text("Copy private-key backup") }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("backup_acknowledge")
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChecked),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text("I saved the backup somewhere safe.")
    }
}
