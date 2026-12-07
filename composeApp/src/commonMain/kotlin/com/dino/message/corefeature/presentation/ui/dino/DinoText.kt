package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

internal enum class DinoTextStyle(val size: Int, val lineHeight: Int, val weight: FontWeight) {
    LargeTitle(34, 41, FontWeight.Bold),
    Title(20, 28, FontWeight.Bold),
    Label(16, 23, FontWeight.Bold),
    Body(16, 24, FontWeight.Normal),
    Detail(14, 21, FontWeight.Normal),
}

@Composable
internal fun dinoTextStyle(style: DinoTextStyle = DinoTextStyle.Body): TextStyle = TextStyle(
    fontFamily = dinoSettings.fontFamily,
    fontSize = style.size.sp,
    fontWeight = style.weight,
    lineHeight = style.lineHeight.sp,
)

@Composable
internal fun DinoText(
    text: String,
    modifier: Modifier = Modifier,
    style: DinoTextStyle = DinoTextStyle.Body,
    color: Color = dinoSettings.text,
) {
    BasicText(text = text, modifier = modifier, style = dinoTextStyle(style).copy(color = color))
}
