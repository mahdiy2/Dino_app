package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composeunstyled.DialogPanel
import com.composeunstyled.Scrim
import com.composeunstyled.UnstyledDialog

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DinoDialog(
    title: String,
    onDismiss: () -> Unit,
    busy: Boolean = false,
    scrollBody: Boolean = true,
    actions: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val colors = dinoSettings
    UnstyledDialog(
        visible = true,
        onDismissRequest = { if (!busy) onDismiss() },
        overlay = { Scrim(scrimColor = Color.Black.copy(alpha = 0.36f)) },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp),
            contentAlignment = Alignment.Center) {
            DialogPanel(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(max = maxHeight)
                    .clip(RoundedCornerShape(18.dp)).background(colors.surface),
                enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.98f),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DinoText(title, Modifier.semantics { heading() }, DinoTextStyle.Title)
                    Column(
                        Modifier.weight(1f, fill = false)
                            .then(if (scrollBody) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = body,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) { actions() }
                }
            }
        }
    }
}
