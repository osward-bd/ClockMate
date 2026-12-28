package com.clockmate.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import com.clockmate.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appContext = context.applicationContext

        when (action) {
            ACTION_ALARM_TRIGGER -> {
                val vibrate = intent.getBooleanExtra(EXTRA_VIBRATE, true)
                val chimeEnabled = intent.getBooleanExtra(EXTRA_CHIME_ENABLED, true)
                val snoozeMinutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, 10)
                val label = intent.getStringExtra(EXTRA_LABEL) ?: "WAKE UP"

                val serviceIntent = AlarmPlaybackService.createStartIntent(
                    context = appContext,
                    vibrate = vibrate,
                    chimeEnabled = chimeEnabled,
                    snoozeMinutes = snoozeMinutes,
                    label = label
                )

                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        ContextCompat.startForegroundService(appContext, serviceIntent)
                    } else {
                        appContext.startService(serviceIntent)
                    }
                } catch (_: Exception) {
                    // Fallback: still reflect ringing state in-app if foreground launch is restricted.
                    AlarmStateBus.onAlarmStarted(label)
                }
            }

            ACTION_SNOOZE -> {
                AlarmPlaybackService.stop(appContext)
                val snoozeMinutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, 10)
                val vibrate = intent.getBooleanExtra(EXTRA_VIBRATE, true)
                val chimeEnabled = intent.getBooleanExtra(EXTRA_CHIME_ENABLED, true)

                val untilEpochMs = AlarmScheduler(appContext).scheduleSnooze(
                    snoozeMinutes = snoozeMinutes,
                    vibrate = vibrate,
                    chimeEnabled = chimeEnabled
                )
                AlarmStateBus.onSnoozed(untilEpochMs)
            }

            ACTION_DISMISS -> {
                AlarmPlaybackService.stop(appContext)
                AlarmStateBus.onDismissed()

                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val settings = SettingsRepository(appContext).settingsFlow.first()
                        val scheduler = AlarmScheduler(appContext)
                        if (settings.alarm.enabled) {
                            scheduler.scheduleDailyAlarm(settings.alarm)
                        } else {
                            scheduler.cancelAlarm()
                        }
                    } catch (_: Exception) {
                        // Ignore storage errors during broadcast cleanup.
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_ALARM_TRIGGER = "com.clockmate.app.alarm.ACTION_ALARM_TRIGGER"
        const val ACTION_SNOOZE = "com.clockmate.app.alarm.ACTION_SNOOZE"
        const val ACTION_DISMISS = "com.clockmate.app.alarm.ACTION_DISMISS"

        const val EXTRA_VIBRATE = "extra_vibrate"
        const val EXTRA_CHIME_ENABLED = "extra_chime_enabled"
        const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
        const val EXTRA_IS_SNOOZE = "extra_is_snooze"
        const val EXTRA_LABEL = "extra_label"
    }
}
