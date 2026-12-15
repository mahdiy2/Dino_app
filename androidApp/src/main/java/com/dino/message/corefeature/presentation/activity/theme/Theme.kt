package com.dino.message.corefeature.presentation.activity.theme

import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.ui.dino.DinoBackdropMode
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoBackdropMode
import com.dino.message.corefeature.presentation.ui.dino.ProvideAndroidGlass
import com.dino.message.corefeature.presentation.ui.dino.ProvideDinoSettings
import com.dino.message.corefeature.presentation.ui.theme.secMessageColorScheme

@Composable
fun SecMessageTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    appLanguage: AppLanguage = AppLanguage.English,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val dynamicColors = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) {
            dynamicDarkColorScheme(context = context)
        } else {
            dynamicLightColorScheme(context = context)
        }
    } else null
    val colors = dynamicColors ?: secMessageColorScheme(darkTheme)

    SecMessageThemeContent(
        colorScheme = colors,
        appLanguage = appLanguage,
    ) {
        CompositionLocalProvider(LocalDinoBackdropMode provides rememberDinoBackdropMode()) {
            ProvideAndroidGlass {
                ProvideDinoSettings(darkTheme, appLanguage, dynamicColors = dynamicColors, content = content)
            }
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view)
                .isAppearanceLightStatusBars = !darkTheme
        }
    }
}


@Composable
private fun rememberDinoBackdropMode(): DinoBackdropMode {
    val context = LocalContext.current.applicationContext
    val isLowRam = remember(context) { context.getSystemService(ActivityManager::class.java).isLowRamDevice }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || isLowRam) return DinoBackdropMode.Tinted

    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var batterySaver by remember(power) { mutableStateOf(power.isPowerSaveMode) }
    DisposableEffect(context, power) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                batterySaver = power.isPowerSaveMode
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        batterySaver = power.isPowerSaveMode
        onDispose { context.unregisterReceiver(receiver) }
    }
    return when {
        batterySaver -> DinoBackdropMode.Tinted
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> DinoBackdropMode.Progressive
        else -> DinoBackdropMode.Masked
    }
}
