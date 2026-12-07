package com.dino.message.reportfeature.presentation.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.composeunstyled.DialogHost
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.ui.dino.DinoButton
import com.dino.message.corefeature.presentation.ui.dino.DinoAlertAction
import com.dino.message.corefeature.presentation.ui.dino.DinoAlertRole
import com.dino.message.corefeature.presentation.ui.dino.DinoSettingsAlert
import com.dino.message.corefeature.presentation.ui.dino.DinoDialog
import com.dino.message.corefeature.presentation.ui.dino.DinoStatus
import com.dino.message.corefeature.presentation.ui.dino.DinoText
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoSettings
import com.dino.message.reportfeature.data.remote.SafetyApi
import com.dino.message.reportfeature.data.remote.TermsStatus
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

data class SafetyTarget(val type: String, val id: String, val username: String, val preview: String? = null)

class SafetyControls(val api: SafetyApi, val policyBaseUrl: String) {
    internal var target by mutableStateOf<SafetyTarget?>(null)
    internal var termsReviewRequest by mutableStateOf(0)

    fun report(target: SafetyTarget) {
        if (canReport(target.username)) this.target = target
    }

    fun canReport(username: String): Boolean =
        username.isNotBlank() && api.username?.let { !it.equals(username, ignoreCase = true) } == true

    fun reviewTerms() { termsReviewRequest++ }

    fun policyUrl(page: String, farsi: Boolean) = "${policyBaseUrl.trimEnd('/')}/$page?lang=${if (farsi) "fa" else "en"}"
}

val LocalSafetyControls = staticCompositionLocalOf<SafetyControls?> { null }

@Composable
fun SafetyReportButton(target: SafetyTarget) {
    val controls = LocalSafetyControls.current ?: return
    if (controls.canReport(target.username)) {
        TextButton(onClick = { controls.report(target) }) {
            Text(stringResource(Res.string.safety_report))
        }
    }
}

@Composable
fun SafetyDialogs(controls: SafetyControls, account: String?, farsi: Boolean) {
    val scope = rememberCoroutineScope()
    val platform = LocalPlatformUiEffect.current
    var terms by remember(account) { mutableStateOf<TermsStatus?>(null) }
    var showTerms by remember(account) { mutableStateOf(false) }
    var termsError by remember(account) { mutableStateOf(false) }
    var accepting by remember(account) { mutableStateOf(false) }
    var settingsReview by remember(account) { mutableStateOf(false) }

    var handledReviewRequest by remember(controls) { mutableStateOf(0) }
    LaunchedEffect(account) { controls.target = null }
    LaunchedEffect(account, controls.termsReviewRequest) {
        if (account == null) return@LaunchedEffect
        val requested = controls.termsReviewRequest != handledReviewRequest
        handledReviewRequest = controls.termsReviewRequest
        val result = controls.api.terms(account)
        if (controls.api.username != account) return@LaunchedEffect
        if (result is Resource.Success) {
            terms = result.data
            if (!result.data.accepted) {
                settingsReview = requested
                showTerms = true
            } else if (requested) platform.openUrl(controls.policyUrl("terms", farsi))
        } else if (requested) {
            platform.openUrl(controls.policyUrl("terms", farsi))
        }
    }

    val currentTerms = terms
    if ((showTerms || settingsReview) && currentTerms != null && account != null) {
        val dismiss = { if (!accepting) showTerms = false }
        val openTerms: () -> Unit = { platform.openUrl(controls.policyUrl("terms", farsi)) }
        val accept: () -> Unit = {
            if (!accepting) {
                accepting = true
                scope.launch {
                    val result = controls.api.terms(account, currentTerms.version)
                    if (controls.api.username == account) {
                        if (result is Resource.Success && result.data.accepted) showTerms = false
                        else {
                            termsError = true
                            val current = controls.api.terms(account)
                            if (current is Resource.Success) terms = current.data
                        }
                    }
                    accepting = false
                }
            }
        }
        if (settingsReview && LocalDinoSettings.current != null) {
            DialogHost(Modifier.fillMaxSize()) {
                DinoSettingsAlert(
                    title = stringResource(Res.string.safety_terms_title),
                    onDismiss = dismiss,
                    visible = showTerms,
                    busy = accepting,
                    actions = listOf(
                        DinoAlertAction(stringResource(Res.string.terms_and_conditions), openTerms, icon = AppIcons.Link),
                        DinoAlertAction(stringResource(Res.string.safety_later), dismiss, DinoAlertRole.Cancel),
                        DinoAlertAction(stringResource(Res.string.safety_terms_accept), accept, busy = accepting),
                    ),
                ) {
                    DinoText(stringResource(Res.string.safety_terms_body))
                    if (termsError) DinoStatus(stringResource(Res.string.safety_request_failed), error = true)
                }
            }
        } else if (showTerms && LocalDinoSettings.current != null) {
            DinoDialog(
                title = stringResource(Res.string.safety_terms_title),
                onDismiss = dismiss,
                busy = accepting,
                actions = {
                    DinoButton(stringResource(Res.string.safety_later), dismiss, enabled = !accepting)
                    DinoButton(stringResource(Res.string.safety_terms_accept), accept, filled = true, busy = accepting)
                },
            ) {
                DinoText(stringResource(Res.string.safety_terms_body))
                DinoButton(stringResource(Res.string.terms_and_conditions), openTerms)
                if (termsError) DinoStatus(stringResource(Res.string.safety_request_failed), error = true)
            }
        } else if (showTerms) {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(stringResource(Res.string.safety_terms_title)) },
                text = {
                    Column {
                        Text(stringResource(Res.string.safety_terms_body))
                        TextButton(onClick = openTerms) { Text(stringResource(Res.string.terms_and_conditions)) }
                        if (termsError) {
                            Text(stringResource(Res.string.safety_request_failed), color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                confirmButton = {
                    TextButton(enabled = !accepting, onClick = accept) { Text(stringResource(Res.string.safety_terms_accept)) }
                },
                dismissButton = {
                    TextButton(enabled = !accepting, onClick = dismiss) { Text(stringResource(Res.string.safety_later)) }
                },
            )
        }
    }

    val target = controls.target
    if (target != null && account != null && controls.canReport(target.username)) {
        SafetyReportDialog(controls, account, target)
    }
}

@Composable
private fun SafetyReportDialog(controls: SafetyControls, account: String, target: SafetyTarget) {
    val scope = rememberCoroutineScope()
    val platform = LocalPlatformUiEffect.current
    var reason by remember(account, target) { mutableStateOf<String?>(null) }
    var note by remember(account, target) { mutableStateOf("") }
    var includeExcerpt by remember(account, target) { mutableStateOf(false) }
    var busy by remember(account, target) { mutableStateOf(false) }
    var error by remember(account, target) { mutableStateOf(false) }
    var confirmBlock by remember(account, target) { mutableStateOf(false) }
    val excerpt = target.preview?.take(1000)?.takeIf { it.isNotBlank() }
    val success = stringResource(Res.string.safety_report_sent)
    val blocked = stringResource(Res.string.safety_user_blocked)

    AlertDialog(
        onDismissRequest = { if (!busy) controls.target = null },
        title = { Text(stringResource(if (confirmBlock) Res.string.block_user else Res.string.safety_report)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (confirmBlock) {
                    Text(stringResource(Res.string.safety_block_confirm, target.username))
                } else {
                    for (option in listOf("spam", "scam", "unethical_content", "violence", "false_information", "copyright", "child_safety")) {
                        Row(
                            Modifier.clickable(enabled = !busy) { reason = option },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = reason == option, onClick = null)
                            Text(reportTypeLabel(option))
                        }
                    }
                    OutlinedTextField(
                        value = note, onValueChange = { note = it.take(255) }, enabled = !busy,
                        label = { Text(stringResource(Res.string.report_post_optional_description)) },
                    )
                    if (excerpt != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(includeExcerpt, { includeExcerpt = it }, enabled = !busy)
                            Text(stringResource(Res.string.safety_include_excerpt))
                        }
                        if (includeExcerpt) {
                            Text(stringResource(Res.string.safety_excerpt_notice))
                            Text(excerpt, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    TextButton(enabled = !busy, onClick = { confirmBlock = true }) {
                        Text(stringResource(Res.string.block_user))
                    }
                }
                if (error) Text(stringResource(Res.string.safety_request_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && (confirmBlock || reason != null), onClick = {
                val blocking = confirmBlock
                val selected = reason
                busy = true
                error = false
                scope.launch {
                    val result = if (blocking) controls.api.block(account, target.username)
                    else controls.api.report(account, target.type, target.id, checkNotNull(selected),
                        note.trim().ifEmpty { null }, excerpt.takeIf { includeExcerpt })
                    if (result is Resource.Success && controls.api.username == account) {
                        platform.showToast(if (blocking) blocked else success)
                        controls.target = null
                    } else error = true
                    busy = false
                }
            }) { Text(stringResource(if (confirmBlock) Res.string.block_user else Res.string.report_post_confirm)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = {
                if (confirmBlock) confirmBlock = false else controls.target = null
            }) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
