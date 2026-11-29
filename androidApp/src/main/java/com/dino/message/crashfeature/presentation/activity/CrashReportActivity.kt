package com.dino.message.crashfeature.presentation.activity

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.dino.message.corefeature.presentation.activity.theme.SecMessageTheme
import com.dino.message.crashfeature.presentation.screen.CrashReportScreen

class CrashReportActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val eventId = intent?.getStringExtra(EXTRA_EVENT_ID)

        setContent {
            SecMessageTheme {
                CrashReportScreen(
                    eventId = eventId,
                    onRestartClick = { restartApp() },
                )
            }
        }
    }

    private fun restartApp() {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        }
        finish()
    }

    companion object {
        const val EXTRA_EVENT_ID = "crash_event_id"
    }
}
