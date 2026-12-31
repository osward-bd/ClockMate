package com.clockmate.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clockmate.app.ui.clock.ClockScreen
import com.clockmate.app.ui.settings.SettingsScreen
import com.clockmate.app.ui.theme.resolveLcdPalette
import java.time.LocalTime

class MainActivity : ComponentActivity() {

    private val viewModel: ClockViewModel by lazy {
        ViewModelProvider(this)[ClockViewModel::class.java]
    }

    private var batteryReceiverRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateChargingFromIntent(intent)
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // Notification permission is optional; app continues gracefully if declined.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureWindowForDeskClock()
        requestNotificationPermissionIfNeeded()

        setContent {
            ClockMateRoot(viewModel = viewModel)
        }
    }

    override fun onStart() {
        super.onStart()
        registerBatteryReceiver()
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveFullscreen()
        viewModel.onAppForegrounded()
    }

    override fun onPause() {
        viewModel.onAppBackgrounded()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveFullscreen()
        }
    }

    override fun onStop() {
        unregisterBatteryReceiver()
        super.onStop()
    }

    private fun configureWindowForDeskClock() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        applyImmersiveFullscreen()
    }

    private fun applyImmersiveFullscreen() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun registerBatteryReceiver() {
        if (batteryReceiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val stickyIntent = ContextCompat.registerReceiver(
            this,
            batteryReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        batteryReceiverRegistered = true
        updateChargingFromIntent(stickyIntent)
    }

    private fun unregisterBatteryReceiver() {
        if (!batteryReceiverRegistered) return
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: IllegalArgumentException) {
            // Receiver was already unregistered.
        }
        batteryReceiverRegistered = false
    }

    private fun updateChargingFromIntent(intent: Intent?) {
        if (intent == null) return
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
        viewModel.updateChargingState(isCharging)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun ClockMateRoot(viewModel: ClockViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val weather by viewModel.weather.collectAsStateWithLifecycle()
    val alarmState by viewModel.alarmState.collectAsStateWithLifecycle()
    val focusState by viewModel.focusState.collectAsStateWithLifecycle()
    val citySearchResults by viewModel.citySearchResults.collectAsStateWithLifecycle()
    val isSearchingCity by viewModel.isSearchingCity.collectAsStateWithLifecycle()
    val isCharging by viewModel.isCharging.collectAsStateWithLifecycle()
    val simulatedMinuteOfDay by viewModel.simulatedMinuteOfDay.collectAsStateWithLifecycle()
    val simulatedWeather by viewModel.simulatedWeather.collectAsStateWithLifecycle()

    var showSettings by rememberSaveable { mutableStateOf(false) }

    // Continuous 60fps animation clock driving seven-segment mechanic & diorama buddy.
    var animTimeSec by remember { mutableFloatStateOf(0f) }
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        var firstFrameNanos = -1L
        while (true) {
            withFrameNanos { frameNanos ->
                if (firstFrameNanos < 0L) {
                    firstFrameNanos = frameNanos
                }
                animTimeSec = (frameNanos - firstFrameNanos) / 1_000_000_000f
                nowEpochMs = System.currentTimeMillis()
            }
        }
    }

    // Automatically return to the clock display when an alarm begins ringing.
    LaunchedEffect(alarmState.isRinging) {
        if (alarmState.isRinging) {
            showSettings = false
        }
    }

    BackHandler(enabled = showSettings) {
        showSettings = false
    }

    val snapshot = viewModel.evaluateFrame(
        nowEpochMs = nowEpochMs,
        animTimeSec = animTimeSec
    )

    val rootPalette = resolveLcdPalette(
        mode = snapshot.effectiveSettings.themeMode,
        nightTint = snapshot.effectiveSettings.nightGlowTint
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = rootPalette.background
    ) {
        AnimatedContent(
            targetState = showSettings,
            transitionSpec = {
                if (targetState) {
                    (fadeIn(tween(220)) + slideInHorizontally(tween(240)) { it / 10 }) togetherWith
                        (fadeOut(tween(180)) + slideOutHorizontally(tween(220)) { -it / 12 })
                } else {
                    (fadeIn(tween(220)) + slideInHorizontally(tween(240)) { -it / 10 }) togetherWith
                        (fadeOut(tween(180)) + slideOutHorizontally(tween(220)) { it / 12 })
                }
            },
            label = "ClockMateScreenTransition"
        ) { inSettings ->
            if (inSettings) {
                val liveNow = LocalTime.now()
                val currentLiveMinute = liveNow.hour * 60 + liveNow.minute

                SettingsScreen(
                    settings = settings,
                    effectiveThemeMode = snapshot.effectiveSettings.themeMode,
                    weather = weather,
                    citySearchResults = citySearchResults,
                    isSearchingCity = isSearchingCity,
                    simulatedMinuteOfDay = simulatedMinuteOfDay,
                    simulatedWeather = simulatedWeather,
                    currentLiveMinuteOfDay = currentLiveMinute,
                    buddyStatusLabel = snapshot.buddyState.statusLabel,
                    onBack = { showSettings = false },
                    onPreviewMechanic = { multiDigit ->
                        viewModel.triggerMechanicPreview(multiDigit = multiDigit)
                        showSettings = false
                    },
                    onTestAlarm = {
                        viewModel.testRingAlarm()
                        showSettings = false
                    },
                    onUpdateAlarm = { viewModel.updateAlarm(it) },
                    onSetLayout = { viewModel.setLayout(it) },
                    onSetThemeMode = { mode ->
                        viewModel.setThemeMode(mode, currentPhase = snapshot.buddyState.phase)
                    },
                    onSetAutoNightGlow = { viewModel.setAutoNightGlowAtBedtime(it) },
                    onSetNightGlowTint = { viewModel.setNightGlowTint(it) },
                    onSetUse24HourFormat = { viewModel.setUse24HourFormat(it) },
                    onSetDimWhenUnplugged = { viewModel.setDimWhenUnplugged(it) },
                    onSetTempUnit = { viewModel.setTempUnit(it) },
                    onSetManualTempCelsius = { viewModel.setManualTempCelsius(it) },
                    onSearchCities = { viewModel.searchCities(it) },
                    onClearCitySearch = { viewModel.clearCitySearch() },
                    onSelectCity = { viewModel.selectCity(it) },
                    onRefreshWeather = { viewModel.refreshWeatherNow() },
                    onUpdateSchedule = { viewModel.updateSchedule(it) },
                    onSetSimulatedMinuteOfDay = { viewModel.setSimulatedMinuteOfDay(it) },
                    onClearSimulation = { viewModel.clearSimulation() },
                    onSetSimulatedWeather = { viewModel.setSimulatedWeather(it) },
                    onPreviewSimulationOnClock = { showSettings = false },
                    focusState = focusState,
                    onSetRenderStyle = { viewModel.setRenderStyle(it) },
                    onSetParallaxEnabled = { viewModel.setParallaxEnabled(it) },
                    onSetAmbientSoundEnabled = { viewModel.setAmbientSoundEnabled(it) },
                    onSetAmbientSoundVolume = { viewModel.setAmbientSoundVolume(it) },
                    onSetFocusDurationMinutes = { viewModel.setFocusDurationMinutes(it) },
                    onStartOrToggleFocus = { viewModel.togglePauseFocus() },
                    onResetFocus = { viewModel.resetFocusTimer() }
                )
            } else {
                ClockScreen(
                    settings = snapshot.effectiveSettings,
                    weather = snapshot.effectiveWeather,
                    currentTime = snapshot.effectiveTime,
                    secondFloat = snapshot.secondFloat,
                    digitState = snapshot.digitState,
                    buddyState = snapshot.buddyState,
                    isAlarmRinging = alarmState.isRinging,
                    isAlarmSnoozed = alarmState.isSnoozed,
                    isCharging = isCharging,
                    isSimulatedTime = snapshot.isSimulatedTime,
                    onToggleLayout = { viewModel.toggleLayout() },
                    onToggleTheme = { viewModel.toggleTheme(snapshot.buddyState.phase) },
                    onOpenSettings = { showSettings = true },
                    onSnoozeAlarm = { viewModel.snoozeActiveAlarm() },
                    onDismissAlarm = { viewModel.dismissActiveAlarm() },
                    onExitSimulation = { viewModel.clearSimulation() },
                    focusState = focusState,
                    onToggleFocus = { viewModel.togglePauseFocus() },
                    onResetFocus = { viewModel.resetFocusTimer() },
                    onToggleAmbientSound = { viewModel.toggleAmbientSound() }
                )
            }
        }
    }
}
