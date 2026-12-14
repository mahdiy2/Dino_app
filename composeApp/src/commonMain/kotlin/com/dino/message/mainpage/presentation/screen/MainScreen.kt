package com.dino.message.mainpage.presentation.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.corefeature.presentation.util.LocalRelativeTimeFormatter
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.mainpage.presentation.viewmodel.MainScreenViewModel
import com.dino.message.profilefeature.presentation.component.ProfileAvatarMedia
import com.dino.message.threadfeature.presentation.component.NowPlayingTopBarRow
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun MainScreen() {
    val viewModel = rememberStateHolder(MainScreenViewModel::class)
    val listState = rememberLazyListState()
    val header = rememberDinoSettingsHeaderScroll(listState)
    val title = stringResource(Res.string.messages)
    val colors = dinoSettings
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val isLoadingMore by viewModel.isLoadingMore.collectAsState()
    val hasMore by viewModel.hasMore.collectAsState()
    val showAddContact by viewModel.isBottomSheetVisible.collectAsState()
    var showSecurity by rememberSaveable { mutableStateOf(false) }
    var offline by remember { mutableStateOf(!viewModel.isConnected()) }
    val playback = requireNotNull(LocalMediaPlaybackController.current)
    val playbackState by playback.playbackState.collectAsState()
    val hasNowPlaying = !playbackState.currentTrackUrl.isNullOrBlank()
    var playerHeight by remember { mutableIntStateOf(0) }
    val playerInset = with(LocalDensity.current) {
        if (hasNowPlaying) playerHeight.takeIf { it > 0 }?.toDp() ?: 64.dp else 0.dp
    }
    val formatTime = LocalRelativeTimeFormatter.current
    val groups = viewModel.groupList.filterNot { it.isPublicRoom }.distinctBy { it.id }
    val contacts = viewModel.contactList.filterNotNull().distinctBy { it.username }

    LaunchedEffect(viewModel) {
        while (true) {
            offline = !viewModel.isConnected()
            delay(2000)
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= 0 && last >= layout.totalItemsCount - 3 && hasMore && !isLoadingMore
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) viewModel.loadNextPage()
    }

    DinoToolbarScreen(
        title = title,
        onBack = viewModel::navigateUp,
        collapsingTitle = header,
        liquidControls = true,
        captureAlertBackdrop = true,
        compactTitleTag = "chat_list_toolbar_title",
        trailingAction = DinoToolbarAction(
            label = stringResource(Res.string.message_security_info),
            onClick = { showSecurity = true },
        ) { DinoIcon(AppIcons.Info, tint = colors.accent) },
        overlay = { haze ->
            val glass = Modifier.dinoControlGlass(
                haze, LocalDinoBackdropMode.current, colors, LocalDinoGlassRim.current,
            )
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                DinoGlassIconButton(
                    label = stringResource(Res.string.group_create_title),
                    onClick = viewModel::navigateToCreateGroupScreen,
                    glass = glass,
                    liquidPress = true,
                    modifier = Modifier.align(Alignment.BottomEnd),
                ) { DinoIcon(AppIcons.Group, tint = colors.accent) }
            }
        },
    ) { toolbarInset ->
        DinoPullToRefresh(isRefreshing, { viewModel.refresh() }, toolbarInset + playerInset) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = toolbarInset + playerInset + 4.dp, bottom = 80.dp,
                ),
            ) {
                item("title") { DinoCollapsingLargeTitle(title, header, "chat_list_large_title") }
                if (offline || viewModel.isError.value) {
                    item("status") {
                        ChatListStatus(offline) {
                            if (offline) offline = !viewModel.isConnected()
                            else viewModel.refresh()
                        }
                    }
                }
                if (groups.isEmpty() && contacts.isEmpty() && !isRefreshing) {
                    item("empty") { ChatListEmpty() }
                }
                if (groups.isNotEmpty()) item("groups") { DinoSectionTitle(stringResource(Res.string.groups)) }
                itemsIndexed(groups, key = { _, group -> "group:${group.id}" }) { index, group ->
                    DinoGroupedItem(index == 0, index == groups.lastIndex) {
                        DinoRow(
                            title = group.name,
                            subtitle = stringResource(Res.string.group_members_count, group.memberCount),
                            leading = {
                                Box(
                                    Modifier.size(48.dp).background(colors.background, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { DinoIcon(AppIcons.Group, tint = colors.accent) }
                            },
                            trailing = { ChatListUnread(group.hasUnread) },
                            onClick = { viewModel.navigateToGroupChatScreen(group) },
                        )
                    }
                }
                if (contacts.isNotEmpty()) item("contacts") { DinoSectionTitle(stringResource(Res.string.contacts)) }
                itemsIndexed(contacts, key = { _, contact -> "contact:${contact.username}" }) { index, contact ->
                    DinoGroupedItem(index == 0, index == contacts.lastIndex) {
                        DinoRow(
                            title = contact.displayName,
                            subtitle = contact.time.takeIf { it.isNotBlank() }?.let(formatTime),
                            leading = {
                                ProfileAvatarMedia(
                                    modifier = Modifier.size(48.dp).clip(CircleShape),
                                    profileImageUrl = contact.profileImageUrl,
                                    profileImageShape = contact.profileImageShape,
                                    profileVideoUrl = contact.profileVideoUrl,
                                    badge = contact.badge,
                                )
                            },
                            trailing = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    UserBadgeIcon(badge = contact.badge)
                                    ChatListUnread(contact.newMessage)
                                }
                            },
                            onClick = { viewModel.navigateToChatScreen(contact.username) },
                        )
                    }
                }
                if (isLoadingMore) item("loading") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        DinoProgress()
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(top = toolbarInset).onSizeChanged { playerHeight = it.height }) {
                NowPlayingTopBarRow(
                    onOpenPlaylist = viewModel::openPlaylistBottomSheetIfTrackExists,
                    liquidGlass = true,
                )
            }
        }
    }

    DinoSettingsAlert(
        title = stringResource(Res.string.message_privacy_title),
        onDismiss = { showSecurity = false },
        actions = listOf(DinoAlertAction(stringResource(Res.string.got_it), { showSecurity = false })),
        visible = showSecurity,
    ) { DinoText(stringResource(Res.string.message_privacy_body)) }

    if (showAddContact) AddContactSheet(viewModel)
}

@Composable
private fun ChatListUnread(unread: Boolean) {
    if (unread) DinoText(
        stringResource(Res.string.notification_unread),
        style = DinoTextStyle.Detail,
        color = dinoSettings.accent,
    )
}

@Composable
private fun ChatListEmpty() {
    Column(
        Modifier.fillMaxWidth().padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(painterResource(Res.drawable.start_follow), null, Modifier.fillMaxWidth())
        DinoText(stringResource(Res.string.main_no_contacts_title), style = DinoTextStyle.Title)
        DinoText(
            stringResource(Res.string.main_no_contacts_subtitle),
            style = DinoTextStyle.Detail,
            color = dinoSettings.secondary,
        )
    }
}

@Composable
private fun ChatListStatus(offline: Boolean, onRetry: () -> Unit) {
    DinoGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DinoIcon(
                if (offline) AppIcons.WarningAmber else AppIcons.ErrorOutline,
                tint = if (offline) dinoSettings.accent else dinoSettings.danger,
            )
            DinoText(
                stringResource(if (offline) Res.string.no_internet_connection else Res.string.error_message_title),
                style = DinoTextStyle.Title,
            )
            DinoStatus(
                stringResource(if (offline) Res.string.no_internet_connection_dsc else Res.string.error_message_dsc),
                error = true,
            )
            if (offline) {
                DinoText(stringResource(Res.string.troubleshooting), style = DinoTextStyle.Label)
                DinoText(stringResource(Res.string.troubleshooting_step_one))
                DinoText(stringResource(Res.string.troubleshooting_step_two))
                DinoText(stringResource(Res.string.troubleshooting_step_three))
            }
            DinoButton(stringResource(Res.string.retry), onRetry)
        }
    }
}

@Composable
private fun AddContactSheet(viewModel: MainScreenViewModel) {
    val colors = dinoSettings
    val platform = LocalPlatformUiEffect.current
    DinoSettingsSheet(
        stringResource(Res.string.add_contact),
        stringResource(Res.string.close),
        viewModel::hideBottomSheet,
    ) { padding ->
        Column(
            Modifier.fillMaxWidth().padding(padding).imePadding()
                .verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = viewModel.addUserTextField.value,
                onValueChange = viewModel::updateAddUserText,
                modifier = Modifier.fillMaxWidth(),
                label = { DinoText(stringResource(Res.string.username)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                textStyle = dinoTextStyle(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.text,
                    unfocusedTextColor = colors.text,
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.divider,
                    cursorColor = colors.accent,
                ),
            )
            DinoGlassButton(
                label = stringResource(Res.string.add),
                onClick = { viewModel.onAddNewUserBtnClicked(platform) },
                backdrop = null,
                modifier = Modifier.fillMaxWidth(),
                prominent = true,
            )
        }
    }
}
