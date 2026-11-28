package com.dino.message.threadfeature.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.presentation.platform.LocalPlatformMediaRenderer
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.threadfeature.presentation.component.StoryImageEditor
import com.dino.message.threadfeature.presentation.viewmodel.StoriesStateHolder

@Composable
internal fun StoriesScreen(
    initialStoryId: Long?,
    username: String,
    picker: UploadMediaPicker,
    goBack: () -> Unit,
) {
    val stories = rememberStateHolder(StoriesStateHolder::class, initialStoryId)
    val pickStory = {
        picker.pick(setOf(UploadMediaCategory.Image, UploadMediaCategory.Video), stories::picked)
    }
    LaunchedEffect(stories) {
        if (initialStoryId == null) stories.refresh() else stories.show(initialStoryId)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = goBack, enabled = !stories.uploading) { Text("Back") }
        stories.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (stories.busy) {
            val progress = stories.uploadProgress
            if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
        val bundle = stories.bundle
        val draft = stories.draft
        when {
            bundle != null -> {
                val story = bundle.story
                val index = bundle.user_stories.indexOfFirst { it.story_id == story.story_id }
                Text("@${bundle.owner.username}", style = MaterialTheme.typography.titleLarge)
                val mediaModifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).aspectRatio(1f)
                if (story.media_type.equals("video", ignoreCase = true)) {
                    var failed by remember(story.story_id) { mutableStateOf(false) }
                    LocalPlatformMediaRenderer.current.video(
                        story.media_url, mediaModifier, false, {}, {}, { failed = true },
                    )
                    if (failed) Text("This video could not be played.", color = MaterialTheme.colorScheme.error)
                } else {
                    SharedPlatformImage(story.media_url, "Story by @${bundle.owner.username}", mediaModifier)
                }
                Row {
                    TextButton(
                        onClick = { stories.show(bundle.user_stories[index - 1].story_id) },
                        enabled = !stories.busy && index > 0,
                    ) { Text("Previous") }
                    TextButton(
                        onClick = { stories.show(bundle.user_stories[index + 1].story_id) },
                        enabled = !stories.busy && index in 0 until bundle.user_stories.lastIndex,
                    ) { Text("Next") }
                    TextButton(onClick = stories::closeStory, enabled = !stories.busy) { Text("All stories") }
                }
                if (bundle.owner.username == username) {
                    TextButton(onClick = stories::deleteStory, enabled = !stories.busy) { Text("Delete story") }
                } else {
                    TextButton(onClick = stories::toggleLike, enabled = !stories.busy) {
                        Text(if (story.viewer_liked) "Unlike (${story.like_count})" else "Like (${story.like_count})")
                    }
                    OutlinedTextField(stories.reply, { stories.reply = it }, label = { Text("Reply") })
                    Button(onClick = stories::sendReply, enabled = !stories.busy && stories.reply.isNotBlank()) {
                        Text("Send reply")
                    }
                }
            }
            draft != null -> {
                Text(draft.fileName, style = MaterialTheme.typography.titleMedium)
                val imageEdits = stories.imageEdits
                if (imageEdits != null) {
                    StoryImageEditor(draft.file, imageEdits, enabled = !stories.busy)
                } else {
                    Text("Video stories are published as selected. Use the Android editor for crop, drawing, or text.")
                }
                OutlinedTextField(
                    stories.mentions, { stories.mentions = it }, enabled = !stories.busy,
                    label = { Text("Mention usernames") },
                    supportingText = { Text("Separate usernames with commas.") },
                )
                Row {
                    if (stories.uploading) {
                        TextButton(onClick = stories::cancelUpload) { Text("Cancel upload") }
                    } else {
                        Button(onClick = stories::publish, enabled = !stories.busy) { Text("Publish story") }
                        TextButton(onClick = pickStory, enabled = !stories.busy) { Text("Replace media") }
                        TextButton(onClick = stories::discard, enabled = !stories.busy) { Text("Discard") }
                    }
                }
            }
            else -> {
                Text("Stories", style = MaterialTheme.typography.titleLarge)
                Button(
                    onClick = pickStory,
                    enabled = !stories.busy,
                ) { Text("New story") }
                stories.feed.forEach { item ->
                    val firstId = item.story_ids.firstOrNull() ?: return@forEach
                    TextButton(onClick = { stories.show(firstId) }, enabled = !stories.busy) {
                        Text(item.name?.takeIf { it.isNotBlank() } ?: "@${item.username}")
                    }
                }
                TextButton(onClick = stories::refresh, enabled = !stories.busy) { Text("Refresh stories") }
            }
        }
    }
}
