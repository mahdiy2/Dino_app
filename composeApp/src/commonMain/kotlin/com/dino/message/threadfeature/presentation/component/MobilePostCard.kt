package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.ui.dino.DinoGroup
import com.dino.message.corefeature.presentation.ui.dino.DinoGroupShape
import com.dino.message.corefeature.presentation.ui.dino.DinoStatus
import com.dino.message.corefeature.presentation.ui.dino.dinoSettings
import com.dino.message.corefeature.presentation.ui.dino.dinoTextStyle
import com.dino.message.corefeature.presentation.util.rememberSharedLayoutDirection
import com.dino.message.corefeature.presentation.util.rememberSharedTextAlign
import com.dino.message.threadfeature.domain.model.Post

@Composable
internal fun MobilePostCard(
    post: Post,
    modifier: Modifier,
    winnerBorder: Color?,
    error: String?,
    header: @Composable () -> Unit,
    media: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    val border = if (winnerBorder == null) Modifier else Modifier.border(1.5.dp, winnerBorder, DinoGroupShape)
    DinoGroup(modifier = modifier.fillMaxWidth().testTag("glass_post_${post.id}").then(border)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            header()
            if (post.text.isNotBlank()) {
                CompositionLocalProvider(LocalLayoutDirection provides rememberSharedLayoutDirection(post.text)) {
                    BasicText(
                        post.text,
                        modifier = Modifier.fillMaxWidth(),
                        style = dinoTextStyle().copy(
                            color = dinoSettings.text,
                            textAlign = rememberSharedTextAlign(post.text),
                        ),
                    )
                }
            }
            media()
            actions()
            if (error != null) DinoStatus(error, error = true)
        }
    }
}
