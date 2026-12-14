package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.dino.message.corefeature.presentation.ui.theme.PrimaryDark
import com.dino.message.corefeature.presentation.ui.theme.PrimaryLight
import kotlin.test.Test
import kotlin.test.assertEquals

class DinoSettingsThemeTest {
    @Test
    fun dynamicPaletteSuppliesAllColorRoles() {
        val palette = lightColorScheme(
            primary = Color(0xFF5941A9),
            onPrimary = Color(0xFFFFFBFF),
            surface = Color(0xFFFFF8FF),
            surfaceContainer = Color(0xFFF3EBFA),
            onSurface = Color(0xFF20182C),
            onSurfaceVariant = Color(0xFF62576D),
            outlineVariant = Color(0xFFCEC1D9),
            error = Color(0xFFAA002D),
            onError = Color(0xFFFFEEEE),
        )
        val font = FontFamily.SansSerif
        val tokens = dinoSettingsTokens(dark = false, font = font, dynamicColors = palette)
        assertEquals(
            DinoSettingsTokens(
                palette.surface, palette.surfaceContainer, palette.onSurface,
                palette.onSurfaceVariant, palette.outlineVariant, palette.primary,
                palette.onPrimary, palette.error, palette.onError, font,
            ),
            tokens,
        )
        val updated = palette.copy(primary = Color(0xFF005AA7))
        assertEquals(updated.primary, dinoSettingsTokens(false, font, updated).accent)
    }

    @Test
    fun defaultPaletteKeepsExistingLightAndDarkColors() {
        val light = dinoSettingsTokens(dark = false, font = FontFamily.Default)
        val dark = dinoSettingsTokens(dark = true, font = FontFamily.Default)
        assertEquals(PrimaryLight, light.accent)
        assertEquals(PrimaryDark, dark.accent)
        assertEquals(Color(0xFFF4F6F5), light.background)
        assertEquals(Color(0xFF131515), dark.background)
        assertEquals(Color.White, light.surface)
        assertEquals(Color(0xFF202322), dark.surface)
    }
}
