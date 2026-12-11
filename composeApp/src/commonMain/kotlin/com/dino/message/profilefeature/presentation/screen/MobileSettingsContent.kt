package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.profilefeature.presentation.viewmodel.ProfileSettingsUiState
import com.dino.message.corefeature.presentation.ui.dino.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobileSettingsContent(
    state: ProfileSettingsUiState,
    onBack: () -> Unit,
    backHistory: DinoBackHistory?,
    onToggleLanguage: () -> Unit,
    onMediaSubmissions: (() -> Unit)?,
    onBlockList: () -> Unit,
    onFixEncryption: () -> Unit,
    onTerms: () -> Unit,
    onPrivacyPolicy: () -> Unit,
    onWebDeletion: (() -> Unit)?,
    onChildSafety: (() -> Unit)?,
    onAbout: () -> Unit,
    onLogout: () -> Unit,
    onDelete: () -> Unit,
) {
    val title = stringResource(Res.string.settings)
    val list = rememberLazyListState()
    DinoSettingsPage(
        title, list, onBack, backHistory, captureAlertBackdrop = true, glassBackHistory = true,
    ) { toolbarInset, headerScroll ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val minimumContentHeight = maxHeight
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = toolbarInset + 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item("settings-title") { DinoCollapsingLargeTitle(title, headerScroll, testTag = "settings_large_title") }
                item("settings-groups") {
                    // Short lists also need enough scroll range to move the large title out of view.
                    Column(Modifier.heightIn(min = minimumContentHeight), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        DinoGroup() {
                            DinoRow(
                                title = stringResource(Res.string.app_language),
                                modifier = Modifier.testTag("settings_language"),
                                value = stringResource(if (state.language == AppLanguage.Farsi) Res.string.persian_short else Res.string.english_short),
                                leading = { SettingsIcon(Res.drawable.settings_icon_language) },
                                showsChevron = false,
                                onClick = onToggleLanguage,
                            )
                            if (onMediaSubmissions != null) {
                                SettingsDivider()
                                DinoRow(
                                    stringResource(Res.string.media_submission_title),
                                    modifier = Modifier.testTag("settings_media_submissions"),
                                    leading = { SettingsIcon(Res.drawable.settings_icon_photo) },
                                    onClick = onMediaSubmissions,
                                )
                            }
                        }
                        DinoGroup(stringResource(Res.string.privacy)) {
                            DinoRow(
                                stringResource(Res.string.block_list),
                                modifier = Modifier.testTag("settings_block_list"),
                                leading = { DinoIcon(AppIcons.Block, tint = dinoSettings.accent) },
                                onClick = onBlockList,
                            )
                            SettingsDivider()
                            DinoRow(
                                stringResource(Res.string.fix_message_encryption),
                                modifier = Modifier.testTag("settings_encryption"),
                                subtitle = stringResource(Res.string.fix_message_encryption_description),
                                leading = { SettingsIcon(Res.drawable.settings_icon_lock) },
                                onClick = onFixEncryption,
                            )
                        }
                        DinoGroup(stringResource(Res.string.legal)) {
                            DinoRow(
                                stringResource(Res.string.terms_and_conditions),
                                leading = { SettingsIcon(Res.drawable.settings_icon_book) },
                                onClick = onTerms,
                            )
                            SettingsDivider()
                            DinoRow(
                                stringResource(Res.string.privacy_policy),
                                leading = { SettingsIcon(Res.drawable.settings_icon_settings) },
                                onClick = onPrivacyPolicy,
                            )
                            if (onWebDeletion != null) {
                                SettingsDivider()
                                DinoRow(
                                    stringResource(Res.string.safety_delete_on_web),
                                    leading = { DinoIcon(AppIcons.Link, tint = dinoSettings.accent) },
                                    onClick = onWebDeletion,
                                )
                            }
                            if (onChildSafety != null) {
                                SettingsDivider()
                                DinoRow(
                                    stringResource(Res.string.safety_child_safety),
                                    leading = { SettingsIcon(Res.drawable.settings_icon_help) },
                                    onClick = onChildSafety,
                                )
                            }
                        }
                        DinoGroup() {
                            DinoRow(
                                stringResource(Res.string.about_us),
                                modifier = Modifier.testTag("settings_about"),
                                leading = { SettingsIcon(Res.drawable.settings_icon_info) },
                                onClick = onAbout,
                            )
                        }
                        DinoGroup(stringResource(Res.string.account)) {
                            DinoRow(
                                stringResource(Res.string.log_out),
                                modifier = Modifier.testTag("settings_logout"),
                                enabled = !state.accountActionInProgress,
                                busy = state.logoutLoading,
                                showsChevron = false,
                                onClick = onLogout,
                            )
                            DinoDivider(Modifier.padding(start = 16.dp))
                            DinoRow(
                                stringResource(Res.string.delete_account),
                                modifier = Modifier.testTag("settings_delete_account"),
                                destructive = true,
                                enabled = !state.accountActionInProgress,
                                onClick = onDelete,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsIcon(icon: DrawableResource) {
    Image(
        painter = painterResource(icon),
        contentDescription = null,
        modifier = Modifier.size(20.dp),
        colorFilter = ColorFilter.tint(dinoSettings.accent),
    )
}

@Composable
private fun SettingsDivider() {
    DinoDivider(Modifier.padding(start = 48.dp))
}
