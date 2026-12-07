package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.ui.dino.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobileSettingsContent(
    farsi: Boolean,
    onBack: () -> Unit,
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
    logoutLoading: Boolean,
    deleteLoading: Boolean,
) {
    DinoSettingsScreen(stringResource(Res.string.settings), onBack) { toolbarInset ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = toolbarInset + 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("preferences") {
                DinoGroup {
                    DinoRow(
                        title = stringResource(Res.string.app_language),
                        modifier = Modifier.testTag("settings_language"),
                        value = stringResource(if (farsi) Res.string.persian_short else Res.string.english_short),
                        leading = { SettingsIcon(AppIcons.Language) },
                        showsChevron = false,
                        onClick = onToggleLanguage,
                    )
                    if (onMediaSubmissions != null) {
                        SettingsDivider()
                        DinoRow(
                            stringResource(Res.string.media_submission_title),
                            modifier = Modifier.testTag("settings_media_submissions"),
                            leading = { SettingsIcon(AppIcons.Image) },
                            onClick = onMediaSubmissions,
                        )
                    }
                }
            }
            item("privacy") {
                DinoGroup(stringResource(Res.string.privacy)) {
                    DinoRow(
                        stringResource(Res.string.block_list),
                        modifier = Modifier.testTag("settings_block_list"),
                        leading = { SettingsIcon(AppIcons.Block) },
                        onClick = onBlockList,
                    )
                    SettingsDivider()
                    DinoRow(
                        stringResource(Res.string.fix_message_encryption),
                        modifier = Modifier.testTag("settings_encryption"),
                        subtitle = stringResource(Res.string.fix_message_encryption_description),
                        leading = {
                            Image(
                                painterResource(Res.drawable.baseline_vpn_key_24), null,
                                Modifier.size(20.dp), colorFilter = ColorFilter.tint(dinoSettings.accent),
                            )
                        },
                        onClick = onFixEncryption,
                    )
                }
            }
            item("legal") {
                DinoGroup(stringResource(Res.string.legal)) {
                    DinoRow(
                        stringResource(Res.string.terms_and_conditions),
                        leading = { SettingsIcon(AppIcons.Forum) },
                        onClick = onTerms,
                    )
                    SettingsDivider()
                    DinoRow(
                        stringResource(Res.string.privacy_policy),
                        leading = { SettingsIcon(AppIcons.Settings) },
                        onClick = onPrivacyPolicy,
                    )
                    if (onWebDeletion != null) {
                        SettingsDivider()
                        DinoRow(
                            stringResource(Res.string.safety_delete_on_web),
                            leading = { SettingsIcon(AppIcons.Link) },
                            onClick = onWebDeletion,
                        )
                    }
                    if (onChildSafety != null) {
                        SettingsDivider()
                        DinoRow(
                            stringResource(Res.string.safety_child_safety),
                            leading = { SettingsIcon(AppIcons.Link) },
                            onClick = onChildSafety,
                        )
                    }
                }
            }
            item("about") {
                DinoGroup {
                    DinoRow(
                        stringResource(Res.string.about_us),
                        modifier = Modifier.testTag("settings_about"),
                        leading = { SettingsIcon(AppIcons.Info) },
                        onClick = onAbout,
                    )
                }
            }
            item("account") {
                DinoGroup(stringResource(Res.string.account)) {
                    DinoRow(
                        stringResource(Res.string.log_out),
                        modifier = Modifier.testTag("settings_logout"),
                        enabled = !logoutLoading && !deleteLoading,
                        busy = logoutLoading,
                        showsChevron = false,
                        onClick = onLogout,
                    )
                    DinoDivider(Modifier.padding(start = 16.dp))
                    DinoRow(
                        stringResource(Res.string.delete_account),
                        modifier = Modifier.testTag("settings_delete_account"),
                        destructive = true,
                        enabled = !logoutLoading && !deleteLoading,
                        onClick = onDelete,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsIcon(icon: ImageVector) {
    DinoIcon(icon, tint = dinoSettings.accent)
}

@Composable
private fun SettingsDivider() {
    DinoDivider(Modifier.padding(start = 48.dp))
}
