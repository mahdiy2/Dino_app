package com.dino.message.mainpage.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.resource.asComposeString
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder

@Composable
fun InboxScreen(onBack: () -> Unit) {
    val holder = rememberStateHolder(InboxStateHolder::class)
    val state by holder.state.collectAsState()
    LaunchedEffect(holder) { holder.refresh() }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
        item {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Messages", style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = holder::refresh, enabled = !state.loading) { Text("Refresh") }
            if (state.loading) CircularProgressIndicator()
        }
        item {
            Text("Private conversations", style = MaterialTheme.typography.titleMedium)
            state.contactError?.let { Text(it.asComposeString(), color = MaterialTheme.colorScheme.error) }
            if (!state.loading && state.contactError == null && state.contacts.isEmpty()) {
                Text("No contacts")
            }
        }
        items(state.contacts, key = { "contact-${it.username}" }) { contact ->
            ListItem(
                headlineContent = { Text(contact.name.orEmpty().ifBlank { contact.username }) },
                supportingContent = { Text("@${contact.username}") },
                modifier = Modifier.fillMaxWidth().clickable {
                    holder.open(AppRoute.Chat(contact.username, contact.name, contact.badge, contact.profileImageUrl,
                        contact.profileImageShape, contact.profileVideoUrl))
                },
            )
        }
        if (state.nextPage != null) {
            item { TextButton(onClick = holder::loadMore, enabled = !state.loading) { Text("Load more") } }
        }
        item {
            Text("Groups", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { holder.open(AppRoute.CreateGroup) }) { Text("Create group") }
            state.groupError?.let { Text(it.asComposeString(), color = MaterialTheme.colorScheme.error) }
            if (!state.loading && state.groupError == null && state.groups.isEmpty()) Text("No groups")
        }
        items(state.groups, key = { "group-${it.id}" }) { group ->
            ListItem(
                headlineContent = { Text(group.name) },
                supportingContent = { Text("${group.memberCount} members") },
                trailingContent = {
                    TextButton(onClick = { holder.open(AppRoute.GroupMembers(group.id, group.name)) }) {
                        Text("Members")
                    }
                },
                modifier = Modifier.fillMaxWidth().clickable {
                    holder.open(AppRoute.GroupChat(group.id, group.name, group.isPublicRoom))
                },
            )
        }
    }
}
