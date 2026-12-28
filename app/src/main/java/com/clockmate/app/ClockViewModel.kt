package com.clockmate.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clockmate.app.alarm.AlarmPlaybackService
import com.clockmate.app.alarm.AlarmScheduler
import com.clockmate.app.alarm.AlarmStateBus
import com.clockmate.app.clock.ClockDigitRenderState
import com.clockmate.app.clock.ClockMechanicController
import com.clockmate.app.data.SettingsRepository
import com.clockmate.app.life.AutonomousBuddyEngine
import com.clockmate.app.life.DailyScheduleResolver
import com.clockmate.app.model.AlarmConfig
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.ClockLayout
import com.clockmate.app.model.ClockSettings
import com.clockmate.app.model.ClockThemeMode
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.DailySchedule
import com.clockmate.app.model.NightGlowTint
import com.clockmate.app.model.TempUnit
import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.model.WeatherState
import com.clockmate.app.weather.OpenMeteoClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs

data class ClockFrameSnapshot(
    val effectiveTime: LocalDateTime,
    val secondFloat: Float,
    val effectiveSettings: ClockSettings,
    val effectiveWeather: WeatherState,
    val digitState: ClockDigitRenderState,
    val buddyState: BuddyRenderState,
    val isSimulatedTime: Boolean,
    val isMechanicPreviewActive: Boolean
)

class ClockViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = SettingsRepository(appContext)
    private val openMeteoClient = OpenMeteoClient()
    private val alarmScheduler = AlarmScheduler(appContext)
    private val mechanicController = ClockMechanicController()
    private val scheduleResolver = DailyScheduleResolver()
    private val buddyEngine = AutonomousBuddyEngine(scheduleResolver)

    private data class MechanicPreviewSession(
        val startedAtWallMs: Long,
        val fromTime: Pair<Int, Int>,
        val toTime: Pair<Int, Int>
    )

    val settings: StateFlow<ClockSettings> = repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ClockSettings()
    )

    private val _simulatedMinuteOfDay = MutableStateFlow<Int?>(null)
    val simulatedMinuteOfDay: StateFlow<Int?> = _simulatedMinuteOfDay.asStateFlow()

    @Volatile
    private var simAnchorEpochMs: Long = 0L

    private val _simulatedWeather = MutableStateFlow<WeatherCondition?>(null)
    val simulatedWeather: StateFlow<WeatherCondition?> = _simulatedWeather.asStateFlow()

    val weather: StateFlow<WeatherState> = combine(
        repository.cachedWeatherFlow,
        settings,
        _simulatedWeather
    ) { cached, currentSettings, simCondition ->
        val matchesSelectedCity = cached.lastUpdatedEpochMs > 0L &&
            !cached.isManualFallback &&
            cached.cityName.equals(currentSettings.weatherCity, ignoreCase = true) &&
            abs(cached.latitude - currentSettings.weatherLat) < 0.15 &&
            abs(cached.longitude - currentSettings.weatherLon) < 0.15

        val base = if (matchesSelectedCity) {
            cached
        } else if (cached.lastUpdatedEpochMs > 0L &&
            !cached.isManualFallback &&
            cached.cityName.equals(currentSettings.weatherCity, ignoreCase = true)
        ) {
            cached
        } else {
            WeatherState(
                cityName = currentSettings.weatherCity,
                latitude = currentSettings.weatherLat,
                longitude = currentSettings.weatherLon,
                temperatureCelsius = currentSettings.manualTempCelsius,
                weatherCondition = cached.weatherCondition,
                isDaylight = cached.isDaylight,
                lastUpdatedEpochMs = 0L,
                isManualFallback = true
            )
        }

        if (simCondition != null) {
            base.copy(weatherCondition = simCondition)
        } else {
            base
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = WeatherState()
    )

    val alarmState: StateFlow<AlarmStateBus.AlarmRuntimeState> = AlarmStateBus.state

    private val _citySearchResults = MutableStateFlow<List<OpenMeteoClient.CityResult>>(emptyList())
    val citySearchResults: StateFlow<List<OpenMeteoClient.CityResult>> =
        _citySearchResults.asStateFlow()

    private val _isSearchingCity = MutableStateFlow(false)
    val isSearchingCity: StateFlow<Boolean> = _isSearchingCity.asStateFlow()

    private val _isCharging = MutableStateFlow(true)
    val isCharging: StateFlow<Boolean> = _isCharging.asStateFlow()

    private val _mechanicPreview = MutableStateFlow<MechanicPreviewSession?>(null)

    /**
     * Tracks the most recently observed sunrise/sunset daylight state so crossing
     * sunrise or sunset automatically clears any manual Day/Night override.
     */
    @Volatile
    private var lastAutoDaylight: Boolean? = null

    /**
     * When [ClockSettings.autoNightGlowAtBedtime] (Auto Day/Night at Sunrise & Sunset) is enabled,
     * a manual Day/Night slide overrides the auto theme until the next sunrise/sunset transition.
     * Stores `(daylightAtOverride, manuallySelectedTheme)`.
     */
    private val _manualThemeOverride = MutableStateFlow<Pair<Boolean, ClockThemeMode>?>(null)

    private var citySearchJob: Job? = null
    private var weatherFetchJob: Job? = null

    init {
        startWeatherRefreshLoop()
        syncInitialAlarmSchedule()
    }

    private fun syncInitialAlarmSchedule() {
        viewModelScope.launch {
            val persisted = repository.settingsFlow.first()
            if (persisted.alarm.enabled) {
                alarmScheduler.scheduleDailyAlarm(persisted.alarm)
            }
        }
    }

    private fun startWeatherRefreshLoop() {
        viewModelScope.launch {
            val initialSettings = repository.settingsFlow.first()
            fetchAndSaveWeather(
                cityName = initialSettings.weatherCity,
                lat = initialSettings.weatherLat,
                lon = initialSettings.weatherLon
            )
            while (isActive) {
                delay(WEATHER_REFRESH_INTERVAL_MS)
                val current = settings.value
                fetchAndSaveWeather(
                    cityName = current.weatherCity,
                    lat = current.weatherLat,
                    lon = current.weatherLon
                )
            }
        }
    }

    private suspend fun fetchAndSaveWeather(cityName: String, lat: Double, lon: Double) {
        val fresh = openMeteoClient.fetchCurrentWeather(
            cityName = cityName,
            latitude = lat,
            longitude = lon
        )
        if (fresh != null) {
            repository.saveWeather(fresh)
        }
    }

    fun evaluateFrame(nowEpochMs: Long, animTimeSec: Float): ClockFrameSnapshot {
        val currentSettings = settings.value
        val currentAlarm = alarmState.value
        val simMinute = _simulatedMinuteOfDay.value

        val effectiveTime: LocalDateTime
        val secondFloat: Float
        val isSimulated = simMinute != null

        if (simMinute == null) {
            val ldt = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(nowEpochMs),
                ZoneId.systemDefault()
            )
            effectiveTime = ldt
            secondFloat = (ldt.second + ldt.nano / 1_000_000_000f).coerceIn(0f, 59.999f)
        } else {
            val elapsedMs = (nowEpochMs - simAnchorEpochMs).coerceAtLeast(0L)
            val elapsedSec = elapsedMs / 1000f
            val baseHour = (simMinute / 60).coerceIn(0, 23)
            val baseMinute = (simMinute % 60).coerceIn(0, 59)
            val baseDateTime = LocalDate.now().atTime(baseHour, baseMinute, SIM_INITIAL_SECOND)
            val wholeSeconds = elapsedSec.toLong()
            effectiveTime = baseDateTime.plusSeconds(wholeSeconds)
            val fractional = elapsedSec - wholeSeconds
            secondFloat = (effectiveTime.second + fractional).coerceIn(0f, 59.999f)
        }

        val buddyState = buddyEngine.evaluate(
            dateTime = effectiveTime,
            schedule = currentSettings.schedule,
            animTimeSec = animTimeSec,
            isAlarmRinging = currentAlarm.isRinging,
            isAlarmSnoozed = currentAlarm.isSnoozed
        )

        val baseWeather = weather.value
        val minuteOfDay = effectiveTime.hour * 60 + effectiveTime.minute
        val isDaylightNow = baseWeather.isDaylightAt(minuteOfDay)

        val resolvedTheme = resolveEffectiveTheme(currentSettings, isDaylightNow)
        val effectiveSettings = if (resolvedTheme != currentSettings.themeMode) {
            currentSettings.copy(themeMode = resolvedTheme)
        } else {
            currentSettings
        }

        val previewSession = _mechanicPreview.value
        var previewElapsedSec: Float? = null
        var previewFrom: Pair<Int, Int>? = null
        var previewTo: Pair<Int, Int>? = null
        if (previewSession != null) {
            val elapsed = ((nowEpochMs - previewSession.startedAtWallMs) / 1000f).coerceAtLeast(0f)
            if (elapsed <= MECHANIC_PREVIEW_DURATION_SEC) {
                previewElapsedSec = elapsed
                previewFrom = previewSession.fromTime
                previewTo = previewSession.toTime
            } else {
                _mechanicPreview.value = null
            }
        }

        val digitState = mechanicController.evaluate(
            hour24 = effectiveTime.hour,
            minute = effectiveTime.minute,
            secondFloat = secondFloat,
            use24Hour = effectiveSettings.use24HourFormat,
            isAlarmRinging = currentAlarm.isRinging,
            isAlarmSnoozed = currentAlarm.isSnoozed,
            previewElapsedSec = previewElapsedSec,
            previewFromTime = previewFrom,
            previewToTime = previewTo
        )

        val effectiveWeather = if (isSimulated) {
            baseWeather.copy(isDaylight = isDaylightNow)
        } else {
            baseWeather
        }

        return ClockFrameSnapshot(
            effectiveTime = effectiveTime,
            secondFloat = secondFloat,
            effectiveSettings = effectiveSettings,
            effectiveWeather = effectiveWeather,
            digitState = digitState,
            buddyState = buddyState,
            isSimulatedTime = isSimulated,
            isMechanicPreviewActive = previewElapsedSec != null
        )
    }

    private fun resolveEffectiveTheme(
        currentSettings: ClockSettings,
        isDaylightNow: Boolean
    ): ClockThemeMode {
        val prevAutoDaylight = lastAutoDaylight
        lastAutoDaylight = isDaylightNow
        if (prevAutoDaylight != null && prevAutoDaylight != isDaylightNow) {
            _manualThemeOverride.value = null
        }

        if (!currentSettings.autoNightGlowAtBedtime) {
            return currentSettings.themeMode
        }
        val override = _manualThemeOverride.value
        if (override != null && override.first == isDaylightNow) {
            return override.second
        }
        return if (isDaylightNow) {
            ClockThemeMode.DAY_LCD
        } else {
            ClockThemeMode.NIGHT_GLOW
        }
    }

    private fun currentDaylightNow(): Boolean {
        lastAutoDaylight?.let { return it }
        val minuteOfDay = _simulatedMinuteOfDay.value ?: run {
            val now = LocalDateTime.now()
            now.hour * 60 + now.minute
        }
        return weather.value.isDaylightAt(minuteOfDay)
    }

    fun triggerMechanicPreview(multiDigit: Boolean = false) {
        val use24h = settings.value.use24HourFormat
        val (fromTime, toTime) = if (multiDigit) {
            if (use24h) {
                (23 to 59) to (0 to 0)
            } else {
                // 12:59 PM -> 01:00 PM (4-digit 2-crew rollover)
                (12 to 59) to (13 to 0)
            }
        } else {
            (10 to 41) to (10 to 42)
        }
        _mechanicPreview.value = MechanicPreviewSession(
            startedAtWallMs = System.currentTimeMillis(),
            fromTime = fromTime,
            toTime = toTime
        )
    }

    fun setSimulatedMinuteOfDay(minuteOfDay: Int?) {
        val normalized = minuteOfDay?.let {
            val mod = it % 1440
            if (mod < 0) mod + 1440 else mod
        }
        simAnchorEpochMs = System.currentTimeMillis()
        _simulatedMinuteOfDay.value = normalized
    }

    fun clearSimulation() {
        _simulatedMinuteOfDay.value = null
        _simulatedWeather.value = null
    }

    fun setSimulatedWeather(condition: WeatherCondition?) {
        _simulatedWeather.value = condition
    }

    fun updateChargingState(charging: Boolean) {
        _isCharging.value = charging
    }

    fun toggleLayout() {
        viewModelScope.launch {
            repository.updateSettings { current ->
                val next = if (current.layout == ClockLayout.UNIFIED_LCD) {
                    ClockLayout.ADAPTIVE_SPLIT
                } else {
                    ClockLayout.UNIFIED_LCD
                }
                current.copy(layout = next)
            }
        }
    }

    fun setLayout(layout: ClockLayout) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(layout = layout) }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun toggleTheme(currentPhase: DailyPhase) {
        val currentSettings = settings.value
        val isDaylightNow = currentDaylightNow()
        val activeTheme = resolveEffectiveTheme(currentSettings, isDaylightNow)
        val nextTheme = if (activeTheme == ClockThemeMode.DAY_LCD) {
            ClockThemeMode.NIGHT_GLOW
        } else {
            ClockThemeMode.DAY_LCD
        }
        if (currentSettings.autoNightGlowAtBedtime) {
            _manualThemeOverride.value = isDaylightNow to nextTheme
        } else {
            _manualThemeOverride.value = null
        }
        viewModelScope.launch {
            repository.updateSettings { it.copy(themeMode = nextTheme) }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun setThemeMode(mode: ClockThemeMode, currentPhase: DailyPhase? = null) {
        val isDaylightNow = currentDaylightNow()
        if (settings.value.autoNightGlowAtBedtime) {
            _manualThemeOverride.value = isDaylightNow to mode
        } else {
            _manualThemeOverride.value = null
        }
        viewModelScope.launch {
            repository.updateSettings { it.copy(themeMode = mode) }
        }
    }

    fun setAutoNightGlowAtBedtime(enabled: Boolean) {
        val currentSettings = settings.value
        val currentEffectiveTheme = resolveEffectiveTheme(currentSettings, currentDaylightNow())
        _manualThemeOverride.value = null
        viewModelScope.launch {
            repository.updateSettings {
                if (enabled) {
                    it.copy(autoNightGlowAtBedtime = true)
                } else {
                    it.copy(
                        autoNightGlowAtBedtime = false,
                        themeMode = currentEffectiveTheme
                    )
                }
            }
        }
    }

    fun setNightGlowTint(tint: NightGlowTint) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(nightGlowTint = tint) }
        }
    }

    fun setUse24HourFormat(use24Hour: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(use24HourFormat = use24Hour) }
        }
    }

    fun setTempUnit(unit: TempUnit) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(tempUnit = unit) }
        }
    }

    fun setDimWhenUnplugged(dim: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(dimWhenUnplugged = dim) }
        }
    }

    fun setManualTempCelsius(tempCelsius: Double) {
        val clamped = tempCelsius.coerceIn(-30.0, 55.0)
        viewModelScope.launch {
            repository.updateSettings { it.copy(manualTempCelsius = clamped) }
        }
    }

    fun updateSchedule(transform: (DailySchedule) -> DailySchedule) {
        viewModelScope.launch {
            repository.updateSettings { current ->
                current.copy(schedule = transform(current.schedule))
            }
        }
    }

    fun updateAlarm(config: AlarmConfig) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(alarm = config) }
            alarmScheduler.scheduleDailyAlarm(config)
        }
    }

    fun snoozeActiveAlarm() {
        val currentAlarmConfig = settings.value.alarm
        AlarmPlaybackService.stop(appContext)
        val untilEpochMs = alarmScheduler.scheduleSnooze(
            snoozeMinutes = currentAlarmConfig.snoozeMinutes,
            vibrate = currentAlarmConfig.vibrate,
            chimeEnabled = currentAlarmConfig.chimeEnabled
        )
        AlarmStateBus.onSnoozed(untilEpochMs)
    }

    fun dismissActiveAlarm() {
        val currentAlarmConfig = settings.value.alarm
        AlarmPlaybackService.stop(appContext)
        AlarmStateBus.onDismissed()
        if (currentAlarmConfig.enabled) {
            alarmScheduler.scheduleDailyAlarm(currentAlarmConfig)
        } else {
            alarmScheduler.cancelAlarm()
        }
    }

    fun testRingAlarm() {
        val currentAlarmConfig = settings.value.alarm
        AlarmPlaybackService.start(
            context = appContext,
            vibrate = currentAlarmConfig.vibrate,
            chimeEnabled = currentAlarmConfig.chimeEnabled,
            snoozeMinutes = currentAlarmConfig.snoozeMinutes,
            label = "TEST ALARM"
        )
    }

    fun searchCities(query: String) {
        val trimmed = query.trim()
        citySearchJob?.cancel()
        if (trimmed.isEmpty()) {
            _citySearchResults.value = emptyList()
            _isSearchingCity.value = false
            return
        }
        citySearchJob = viewModelScope.launch {
            _isSearchingCity.value = true
            try {
                _citySearchResults.value = openMeteoClient.searchCities(trimmed)
            } finally {
                _isSearchingCity.value = false
            }
        }
    }

    fun clearCitySearch() {
        citySearchJob?.cancel()
        _citySearchResults.value = emptyList()
        _isSearchingCity.value = false
    }

    fun selectCity(city: OpenMeteoClient.CityResult) {
        clearCitySearch()
        viewModelScope.launch {
            repository.updateSettings { current ->
                current.copy(
                    weatherCity = city.name,
                    weatherLat = city.latitude,
                    weatherLon = city.longitude
                )
            }
            refreshWeatherNow()
        }
    }

    fun refreshWeatherNow() {
        weatherFetchJob?.cancel()
        weatherFetchJob = viewModelScope.launch {
            val current = settings.value
            fetchAndSaveWeather(
                cityName = current.weatherCity,
                lat = current.weatherLat,
                lon = current.weatherLon
            )
        }
    }

    companion object {
        private const val WEATHER_REFRESH_INTERVAL_MS = 30L * 60L * 1000L
        private const val MECHANIC_PREVIEW_DURATION_SEC = ClockMechanicController.CHOREOGRAPHY_TOTAL_SEC
        private const val SIM_INITIAL_SECOND = 5
    }
}
