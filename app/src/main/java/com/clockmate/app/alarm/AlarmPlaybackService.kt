package com.clockmate.app.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin

class AlarmPlaybackService : Service() {

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val beepRunning = AtomicBoolean(false)
    private var beepThread: Thread? = null
    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val vibrate = intent?.getBooleanExtra(AlarmReceiver.EXTRA_VIBRATE, true) ?: true
        val chimeEnabled = intent?.getBooleanExtra(AlarmReceiver.EXTRA_CHIME_ENABLED, true) ?: true
        val snoozeMinutes = intent?.getIntExtra(AlarmReceiver.EXTRA_SNOOZE_MINUTES, 10) ?: 10
        val label = intent?.getStringExtra(AlarmReceiver.EXTRA_LABEL)?.ifBlank { "WAKE UP" }
            ?: "WAKE UP"

        createNotificationChannelIfNeeded()
        val notification = buildAlarmNotification(
            label = label,
            snoozeMinutes = snoozeMinutes,
            vibrate = vibrate,
            chimeEnabled = chimeEnabled
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        acquireWakeLock()
        AlarmStateBus.onAlarmStarted(label)

        stopAudioAndVibration()
        if (chimeEnabled) {
            startAlarmChime()
        }
        if (vibrate) {
            startVibration()
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopAudioAndVibration()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun createNotificationChannelIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "ClockMate Alarm",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Active alarm notifications for ClockMate"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(false)
            setSound(null, null)
            setBypassDnd(true)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildAlarmNotification(
        label: String,
        snoozeMinutes: Int,
        vibrate: Boolean,
        chimeEnabled: Boolean
    ): Notification {
        val fullScreenIntent = Intent().apply {
            setClassName(applicationContext, MAIN_ACTIVITY_CLASS)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_FULL_SCREEN,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag()
        )

        val snoozeIntent = Intent(this, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_SNOOZE
            putExtra(AlarmReceiver.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(AlarmReceiver.EXTRA_VIBRATE, vibrate)
            putExtra(AlarmReceiver.EXTRA_CHIME_ENABLED, chimeEnabled)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            this,
            REQUEST_CODE_SNOOZE_ACTION,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag()
        )

        val dismissIntent = Intent(this, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_DISMISS
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            this,
            REQUEST_CODE_DISMISS_ACTION,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag()
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("ClockMate Alarm")
            .setContentText(label)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .addAction(0, "SNOOZE (${snoozeMinutes}m)", snoozePendingIntent)
            .addAction(0, "DISMISS", dismissPendingIntent)
            .build()
    }

    private fun startAlarmChime() {
        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

        if (alarmUri != null) {
            try {
                val player = MediaPlayer().apply {
                    setAudioAttributes(alarmAudioAttributes())
                    setDataSource(this@AlarmPlaybackService, alarmUri)
                    isLooping = true
                    prepare()
                    start()
                }
                mediaPlayer = player
                return
            } catch (_: Exception) {
                releaseMediaPlayer()
            }
        }

        startRetroDigitalBeepFallback()
    }

    private fun startRetroDigitalBeepFallback() {
        stopRetroDigitalBeepFallback()
        beepRunning.set(true)

        val thread = Thread({
            val sampleRate = 22_050
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return@Thread

            val patternSamples = synthesizeRetroLcdBeepCycle(sampleRate)
            val bufferBytes = maxOf(minBuf, patternSamples.size * 2)

            var track: AudioTrack? = null
            try {
                val audioFormat = AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                track = AudioTrack(
                    alarmAudioAttributes(),
                    audioFormat,
                    bufferBytes,
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
                )

                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    track.release()
                    return@Thread
                }

                activeAudioTrack = track
                track.play()

                while (beepRunning.get() && !Thread.currentThread().isInterrupted) {
                    val written = track.write(patternSamples, 0, patternSamples.size)
                    if (written < 0) break
                }
            } catch (_: Exception) {
                // Gracefully stop fallback beep if audio device becomes unavailable.
            } finally {
                activeAudioTrack = null
                try {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                } catch (_: Exception) {
                    // Ignore stop state exceptions.
                }
                try {
                    track?.release()
                } catch (_: Exception) {
                    // Ignore release exceptions.
                }
            }
        }, "ClockMate-RetroAlarmBeep")

        beepThread = thread
        thread.start()
    }

    /**
     * Generates one 1.0s classic LCD digital watch alarm cycle:
     * four crisp 75ms dual-harmonic (880Hz + 1760Hz) pulses separated by 55ms gaps,
     * followed by a 480ms rest.
     */
    private fun synthesizeRetroLcdBeepCycle(sampleRate: Int): ShortArray {
        val totalSamples = sampleRate // 1.0 second cycle
        val pcm = ShortArray(totalSamples)
        val pulseMs = 75
        val gapMs = 55
        val strideMs = pulseMs + gapMs
        val pulseSamples = (sampleRate * pulseMs) / 1000
        val fadeSamples = (sampleRate * 5) / 1000

        for (pulseIndex in 0 until 4) {
            val startSample = (sampleRate * (pulseIndex * strideMs)) / 1000
            for (i in 0 until pulseSamples) {
                val idx = startSample + i
                if (idx >= totalSamples) break
                val t = i.toDouble() / sampleRate.toDouble()
                val fundamental = sin(2.0 * PI * 880.0 * t)
                val overtone = 0.45 * sin(2.0 * PI * 1760.0 * t)
                val env = when {
                    i < fadeSamples -> i.toDouble() / fadeSamples.toDouble()
                    i > pulseSamples - fadeSamples ->
                        (pulseSamples - i).toDouble() / fadeSamples.toDouble()
                    else -> 1.0
                }
                val sample = ((fundamental + overtone) * 0.55 * env * Short.MAX_VALUE)
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                pcm[idx] = sample.toShort()
            }
        }
        return pcm
    }

    private fun startVibration() {
        val resolvedVibrator = resolveVibrator() ?: return
        if (!resolvedVibrator.hasVibrator()) return
        vibrator = resolvedVibrator

        val pattern = longArrayOf(0L, 450L, 250L, 450L, 800L)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                resolvedVibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                resolvedVibrator.vibrate(pattern, 0)
            }
        } catch (_: Exception) {
            // Ignore OEM vibration restrictions.
        }
    }

    private fun resolveVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun stopAudioAndVibration() {
        releaseMediaPlayer()
        stopRetroDigitalBeepFallback()
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
            // Ignore cancel errors.
        }
        vibrator = null
    }

    private fun releaseMediaPlayer() {
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            try {
                if (player.isPlaying) {
                    player.stop()
                }
            } catch (_: Exception) {
                // Ignore state errors.
            }
            try {
                player.release()
            } catch (_: Exception) {
                // Ignore release errors.
            }
        }
    }

    private fun stopRetroDigitalBeepFallback() {
        beepRunning.set(false)
        try {
            activeAudioTrack?.pause()
            activeAudioTrack?.flush()
            activeAudioTrack?.stop()
        } catch (_: Exception) {
            // Ignore state errors during shutdown.
        }
        beepThread?.interrupt()
        beepThread = null
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (wakeLock?.isHeld == true) return
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "ClockMate:AlarmPlaybackWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (_: Exception) {
            // Wake lock is best-effort.
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
            // Ignore release errors.
        }
        wakeLock = null
    }

    private fun alarmAudioAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }

    private fun immutableFlag(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE
        } else {
            0
        }
    }

    companion object {
        const val CHANNEL_ID = "clockmate_alarm_channel"
        const val NOTIFICATION_ID = 4201
        const val ACTION_START = "com.clockmate.app.alarm.SERVICE_START"
        const val ACTION_STOP = "com.clockmate.app.alarm.SERVICE_STOP"

        private const val REQUEST_CODE_FULL_SCREEN = 2001
        private const val REQUEST_CODE_SNOOZE_ACTION = 2002
        private const val REQUEST_CODE_DISMISS_ACTION = 2003
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1_000L
        private const val MAIN_ACTIVITY_CLASS = "com.clockmate.app.MainActivity"

        fun createStartIntent(
            context: Context,
            vibrate: Boolean = true,
            chimeEnabled: Boolean = true,
            snoozeMinutes: Int = 10,
            label: String = "WAKE UP"
        ): Intent {
            return Intent(context.applicationContext, AlarmPlaybackService::class.java).apply {
                action = ACTION_START
                putExtra(AlarmReceiver.EXTRA_VIBRATE, vibrate)
                putExtra(AlarmReceiver.EXTRA_CHIME_ENABLED, chimeEnabled)
                putExtra(AlarmReceiver.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                putExtra(AlarmReceiver.EXTRA_LABEL, label)
            }
        }

        fun start(
            context: Context,
            vibrate: Boolean = true,
            chimeEnabled: Boolean = true,
            snoozeMinutes: Int = 10,
            label: String = "WAKE UP"
        ) {
            val appContext = context.applicationContext
            val intent = createStartIntent(appContext, vibrate, chimeEnabled, snoozeMinutes, label)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(appContext, intent)
                } else {
                    appContext.startService(intent)
                }
            } catch (_: Exception) {
                AlarmStateBus.onAlarmStarted(label)
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            appContext.stopService(Intent(appContext, AlarmPlaybackService::class.java))
        }
    }
}
