package com.clockmate.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.clockmate.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = SettingsRepository(appContext).settingsFlow.first()
                if (settings.alarm.enabled) {
                    AlarmScheduler(appContext).scheduleDailyAlarm(settings.alarm)
                }
            } catch (_: Exception) {
                // Avoid crashing boot broadcast on transient storage issues.
            } finally {
                pendingResult.finish()
            }
        }
    }
}
