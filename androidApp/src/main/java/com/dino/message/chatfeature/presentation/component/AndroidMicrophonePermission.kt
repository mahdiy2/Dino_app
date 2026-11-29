package com.dino.message.chatfeature.presentation.component

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

@Composable
internal fun rememberAndroidMicrophonePermission(): MicrophonePermission {
    val context = LocalContext.current
    val pending = remember { arrayOfNulls<(Boolean) -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val callback = pending[0]
        pending[0] = null
        callback?.invoke(granted)
    }
    return remember(context, launcher) {
        MicrophonePermission { result ->
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                result(true)
            } else {
                check(pending[0] == null) { "A microphone permission request is already active" }
                pending[0] = result
                launcher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}
