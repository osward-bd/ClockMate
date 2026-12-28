package com.clockmate.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.clockmate.app.model.AlarmConfig
import com.clockmate.app.model.TimeOfDay
import java.util.Calendar

class AlarmScheduler(private val context: Context) {

    private val appContext: Context = context.applicationContext
    private val alarmManager: AlarmManager? =
        appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    fun scheduleDailyAlarm(config: AlarmConfig): Long? {
        if (!config.enabled) {
            cancelAlarm()
            return null
        }

        val triggerAtMs = computeNextTriggerEpochMs(config.time)
        val pendingIntent = buildAlarmPendingIntent(
            requestCode = REQUEST_CODE_MAIN_ALARM,
            vibrate = config.vibrate,
            chimeEnabled = config.chimeEnabled,
            snoozeMinutes = config.snoozeMinutes,
            isSnooze = false,
            label = "WAKE UP"
        )
        scheduleExactSafe(triggerAtMs, pendingIntent)
        return triggerAtMs
    }

    fun scheduleSnooze(
        snoozeMinutes: Int,
        vibrate: Boolean,
        chimeEnabled: Boolean
    ): Long {
        val safeMinutes = snoozeMinutes.coerceIn(1, 60)
        val triggerAtMs = System.currentTimeMillis() + safeMinutes * 60_000L
        val pendingIntent = buildAlarmPendingIntent(
            requestCode = REQUEST_CODE_SNOOZE_ALARM,
            vibrate = vibrate,
            chimeEnabled = chimeEnabled,
            snoozeMinutes = safeMinutes,
            isSnooze = true,
            label = "SNOOZE ALARM"
        )
        scheduleExactSafe(triggerAtMs, pendingIntent)
        return triggerAtMs
    }

    fun cancelAlarm() {
        cancelRequest(REQUEST_CODE_MAIN_ALARM)
        cancelRequest(REQUEST_CODE_SNOOZE_ALARM)
    }

    private fun cancelRequest(requestCode: Int) {
        val intent = Intent(appContext, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_ALARM_TRIGGER
        }
        val flags = PendingIntent.FLAG_NO_CREATE or immutableFlag()
        val existing = PendingIntent.getBroadcast(appContext, requestCode, intent, flags)
        if (existing != null) {
            alarmManager?.cancel(existing)
            existing.cancel()
        }
    }

    private fun scheduleExactSafe(triggerAtMs: Long, operation: PendingIntent) {
        val manager = alarmManager ?: return
        val canUseExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.canScheduleExactAlarms()
        } else {
            true
        }

        if (canUseExact) {
            try {
                val showIntent = buildShowAlarmPendingIntent()
                val info = AlarmManager.AlarmClockInfo(triggerAtMs, showIntent)
                manager.setAlarmClock(info, operation)
                return
            } catch (_: SecurityException) {
                // Fall through to safe inexact / idle-aware fallback below.
            } catch (_: Exception) {
                // Fall through to safe fallback below.
            }
        }

        scheduleFallback(manager, triggerAtMs, operation)
    }

    private fun scheduleFallback(
        manager: AlarmManager,
        triggerAtMs: Long,
        operation: PendingIntent
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
            } else {
                manager.setExact(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
            }
        } catch (_: SecurityException) {
            manager.set(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
        } catch (_: Exception) {
            try {
                manager.set(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
            } catch (_: Exception) {
                // Prevent crashes on heavily restricted OEM alarm managers.
            }
        }
    }

    private fun buildAlarmPendingIntent(
        requestCode: Int,
        vibrate: Boolean,
        chimeEnabled: Boolean,
        snoozeMinutes: Int,
        isSnooze: Boolean,
        label: String
    ): PendingIntent {
        val intent = Intent(appContext, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_ALARM_TRIGGER
            putExtra(AlarmReceiver.EXTRA_VIBRATE, vibrate)
            putExtra(AlarmReceiver.EXTRA_CHIME_ENABLED, chimeEnabled)
            putExtra(AlarmReceiver.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(AlarmReceiver.EXTRA_IS_SNOOZE, isSnooze)
            putExtra(AlarmReceiver.EXTRA_LABEL, label)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag()
        )
    }

    private fun buildShowAlarmPendingIntent(): PendingIntent {
        val launchIntent = Intent().apply {
            setClassName(appContext, MAIN_ACTIVITY_CLASS)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            REQUEST_CODE_SHOW_ALARM,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag()
        )
    }

    private fun computeNextTriggerEpochMs(time: TimeOfDay, nowMs: Long = System.currentTimeMillis()): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, time.hour.coerceIn(0, 23))
            set(Calendar.MINUTE, time.minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (calendar.timeInMillis <= nowMs) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar.timeInMillis
    }

    private fun immutableFlag(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE
        } else {
            0
        }
    }

    companion object {
        private const val REQUEST_CODE_MAIN_ALARM = 1001
        private const val REQUEST_CODE_SNOOZE_ALARM = 1002
        private const val REQUEST_CODE_SHOW_ALARM = 1003
        private const val MAIN_ACTIVITY_CLASS = "com.clockmate.app.MainActivity"
    }
}
