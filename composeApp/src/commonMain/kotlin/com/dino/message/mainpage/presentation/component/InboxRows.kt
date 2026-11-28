package com.dino.message.mainpage.presentation.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import com.dino.message.groupfeature.domain.model.Group
import com.dino.message.mainpage.domain.model.MessageList

fun LazyListScope.inboxGroups(groups: List<Group>, onGroupClick: (Group) -> Unit) {
    items(groups.distinctBy { it.id }, key = { "group:${it.id}" }) { group ->
        GroupListItem(
            groupName = group.name,
            memberCount = group.memberCount,
            newMessage = group.hasUnread,
            modifier = Modifier.fillMaxWidth(),
        ) { onGroupClick(group) }
    }
}

fun LazyListScope.inboxContacts(
    contacts: List<MessageList>,
    formatTime: ((String) -> String)? = null,
    onContactClick: (MessageList) -> Unit,
) {
    items(contacts.distinctBy { it.username }, key = { "contact:${it.username}" }) { contact ->
        MessageListItems(
            displayName = contact.displayName,
            badge = contact.badge,
            time = contact.time,
            newMessage = contact.newMessage,
            profileImageUrl = contact.profileImageUrl,
            profileImageShape = contact.profileImageShape,
            profileVideoUrl = contact.profileVideoUrl,
            formatTime = formatTime,
            modifier = Modifier.fillMaxWidth(),
        ) { onContactClick(contact) }
    }
}
