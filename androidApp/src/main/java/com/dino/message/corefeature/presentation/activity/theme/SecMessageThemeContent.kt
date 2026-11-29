package com.dino.message.corefeature.presentation.activity.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme.shapes
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.ui.theme.appTypography

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SecMessageThemeContent(
    colorScheme: ColorScheme,
    appLanguage: AppLanguage = AppLanguage.English,
    content: @Composable () -> Unit,
) {
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        typography = appTypography(appLanguage),
        motionScheme = MotionScheme.expressive(),
        shapes = shapes,
        content = content,
    )
}
