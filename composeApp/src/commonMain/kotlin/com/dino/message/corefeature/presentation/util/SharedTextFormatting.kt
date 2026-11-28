@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.dino.message.corefeature.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import kotlin.time.Clock
import kotlin.time.Instant

val LocalRelativeTimeFormatter = staticCompositionLocalOf<(String?) -> String> {
    ::sharedRelativeTime
}

@Composable
fun rememberSharedLayoutDirection(text: String): LayoutDirection = remember(text) {
    val firstLetter = text.firstOrNull { it.isLetter() }
    if (firstLetter != null && (firstLetter in '\u0590'..'\u08ff' ||
            firstLetter in '\ufb1d'..'\ufeff')) LayoutDirection.Rtl else LayoutDirection.Ltr
}

@Composable
fun rememberSharedTextAlign(text: String): TextAlign =
    if (rememberSharedLayoutDirection(text) == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left

@Composable
fun sharedBackIconModifier(): Modifier =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) Modifier.scale(-1f, 1f) else Modifier

internal fun parseSharedServerInstant(value: String?): Instant? {
    val text = value?.trim().orEmpty()
    if (text.isEmpty()) return null
    runCatching { Instant.parse(text) }.getOrNull()?.let { return it }
    val localIso = text.replace(' ', 'T')
    return runCatching { Instant.parse("${localIso}Z") }.getOrNull()
}

private fun sharedRelativeTime(value: String?): String {
    val instant = parseSharedServerInstant(value) ?: return value.orEmpty()
    val seconds = (Clock.System.now() - instant).inWholeSeconds
    val amount = when {
        seconds >= 31_536_000 -> "${seconds / 31_536_000}y"
        seconds >= 2_592_000 -> "${seconds / 2_592_000}mo"
        seconds >= 604_800 -> "${seconds / 604_800}w"
        seconds >= 86_400 -> "${seconds / 86_400}d"
        seconds >= 3_600 -> "${seconds / 3_600}h"
        seconds >= 60 -> "${seconds / 60}m"
        seconds > 0 -> "${seconds}s"
        else -> return "just now"
    }
    return "$amount ago"
}
