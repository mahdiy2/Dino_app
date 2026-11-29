package com.dino.message.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

@Composable
internal fun BrowserPushSettings(account: String) {
    val scope = rememberCoroutineScope()
    var status by remember(account) { mutableStateOf("loading") }
    var busy by remember(account) { mutableStateOf(false) }
    var requestFailed by remember(account) { mutableStateOf(false) }

    LaunchedEffect(account) { status = pushResult(account, "status") }
    if (status == "loading" || status == "unavailable") return

    val enabled = status == "enabled"
    Column {
        if (requestFailed || status == "error") Text("Could not update browser notifications. Try again.")
        if (status == "denied") Text("Allow notifications for this site in Chrome to enable them.")
        if (status != "denied") {
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    requestFailed = false
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        val action = when {
                            status == "error" -> "status"
                            enabled -> "disable"
                            else -> "enable"
                        }
                        val result = pushResult(account, action)
                        if (result == "error") requestFailed = true else status = result
                        busy = false
                    }
                },
            ) {
                Text(when {
                    status == "error" -> "Retry notification settings"
                    enabled -> "Turn off browser notifications"
                    else -> "Turn on browser notifications"
                })
            }
        }
    }
}

private suspend fun pushResult(account: String, action: String): String =
    suspendCancellableCoroutine { continuation ->
        manageBrowserPush(account, action) { result ->
            if (continuation.isActive) continuation.resume(result)
        }
    }

@JsFun("""
    (account, action, complete) => {
        const manage = window.secMessageManagePush;
        if (!manage) { complete("unavailable"); return; }
        manage(account, action).then(complete, () => complete("error"));
    }
""")
private external fun manageBrowserPush(account: String, action: String, complete: (String) -> Unit)
