package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.shabnam
import com.dino.message.composeapp.generated.resources.shabnam_bold
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.ui.theme.ErrorDark
import com.dino.message.corefeature.presentation.ui.theme.ErrorLight
import com.dino.message.corefeature.presentation.ui.theme.OnPrimaryDark
import com.dino.message.corefeature.presentation.ui.theme.OnPrimaryLight
import com.dino.message.corefeature.presentation.ui.theme.PrimaryDark
import com.dino.message.corefeature.presentation.ui.theme.PrimaryLight
import org.jetbrains.compose.resources.Font

internal data class DinoSettingsTokens(
    val background: Color,
    val surface: Color,
    val text: Color,
    val secondary: Color,
    val divider: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    val onDanger: Color,
    val fontFamily: FontFamily,
)

internal val LocalDinoSettings = staticCompositionLocalOf<DinoSettingsTokens?> { null }
internal val dinoSettings: DinoSettingsTokens
    @Composable get() = checkNotNull(LocalDinoSettings.current)

@Composable
fun ProvideDinoSettings(
    dark: Boolean,
    language: AppLanguage,
    dynamicColors: ColorScheme? = null,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(dinoSettingsValue(dark, language, dynamicColors = dynamicColors), content = content)
}

@Composable
internal fun dinoSettingsValue(
    dark: Boolean,
    language: AppLanguage,
    enabled: Boolean = true,
    dynamicColors: ColorScheme? = null,
): ProvidedValue<DinoSettingsTokens?> {
    val font = if (enabled && language == AppLanguage.Farsi) {
        FontFamily(
            Font(Res.font.shabnam, FontWeight.Normal),
            Font(Res.font.shabnam_bold, FontWeight.Bold),
        )
    } else FontFamily.Default
    val tokens = remember(dark, font, enabled, dynamicColors) {
        if (enabled) dinoSettingsTokens(dark, font, dynamicColors) else null
    }
    return LocalDinoSettings provides tokens
}

internal fun dinoSettingsTokens(
    dark: Boolean,
    font: FontFamily,
    dynamicColors: ColorScheme? = null,
): DinoSettingsTokens = when {
    dynamicColors != null -> DinoSettingsTokens(
        background = dynamicColors.surface,
        surface = dynamicColors.surfaceContainer,
        text = dynamicColors.onSurface,
        secondary = dynamicColors.onSurfaceVariant,
        divider = dynamicColors.outlineVariant,
        accent = dynamicColors.primary,
        onAccent = dynamicColors.onPrimary,
        danger = dynamicColors.error,
        onDanger = dynamicColors.onError,
        fontFamily = font,
    )
    dark -> DinoSettingsTokens(
        background = Color(0xFF131515), surface = Color(0xFF202322),
        text = Color(0xFFF3F5F4), secondary = Color(0xFFADB8B3),
        divider = Color(0xFF3B4440), accent = PrimaryDark, onAccent = OnPrimaryDark,
        danger = ErrorDark, onDanger = Color(0xFF4F0C0D), fontFamily = font,
    )
    else -> DinoSettingsTokens(
        background = Color(0xFFF4F6F5), surface = Color.White,
        text = Color(0xFF19211D), secondary = Color(0xFF52625A),
        divider = Color(0xFFDCE4DF), accent = PrimaryLight, onAccent = OnPrimaryLight,
        danger = ErrorLight, onDanger = Color.White, fontFamily = font,
    )
}
