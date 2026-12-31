package com.clockmate.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.clockmate.app.model.AlarmConfig
import com.clockmate.app.model.BreakWindow
import com.clockmate.app.model.ClockLayout
import com.clockmate.app.model.ClockSettings
import com.clockmate.app.model.ClockThemeMode
import com.clockmate.app.model.DailySchedule
import com.clockmate.app.model.NightGlowTint
import com.clockmate.app.model.RenderStyle
import com.clockmate.app.model.TempUnit
import com.clockmate.app.model.TimeOfDay
import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.model.WeatherState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.clockMateDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "clockmate_prefs"
)

class SettingsRepository(private val context: Context) {

    private val dataStore: DataStore<Preferences>
        get() = context.applicationContext.clockMateDataStore

    val settingsFlow: Flow<ClockSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> readSettings(prefs) }

    val cachedWeatherFlow: Flow<WeatherState> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> readWeather(prefs) }

    suspend fun updateSettings(transform: (ClockSettings) -> ClockSettings) {
        dataStore.edit { prefs ->
            val current = readSettings(prefs)
            val updated = transform(current)
            writeSettings(prefs, updated)
        }
    }

    suspend fun saveWeather(weather: WeatherState) {
        dataStore.edit { prefs ->
            prefs[Keys.WEATHER_CACHED_CITY] = weather.cityName
            prefs[Keys.WEATHER_CACHED_LAT] = weather.latitude
            prefs[Keys.WEATHER_CACHED_LON] = weather.longitude
            prefs[Keys.WEATHER_CACHED_TEMP_C] = weather.temperatureCelsius
            prefs[Keys.WEATHER_CACHED_CONDITION] = weather.weatherCondition.name
            prefs[Keys.WEATHER_CACHED_IS_DAYLIGHT] = weather.isDaylight
            prefs[Keys.WEATHER_CACHED_UPDATED_MS] = weather.lastUpdatedEpochMs
            prefs[Keys.WEATHER_CACHED_IS_MANUAL] = weather.isManualFallback
            prefs[Keys.WEATHER_CACHED_SUNRISE_MIN] = weather.sunriseMinuteOfDay.coerceIn(0, 1439)
            prefs[Keys.WEATHER_CACHED_SUNSET_MIN] = weather.sunsetMinuteOfDay.coerceIn(0, 1439)
        }
    }

    private fun readSettings(prefs: Preferences): ClockSettings {
        val defaults = ClockSettings()
        val defaultAlarm = defaults.alarm
        val defaultSchedule = defaults.schedule

        val alarm = AlarmConfig(
            enabled = prefs[Keys.ALARM_ENABLED] ?: defaultAlarm.enabled,
            time = TimeOfDay(
                hour = (prefs[Keys.ALARM_HOUR] ?: defaultAlarm.time.hour).coerceIn(0, 23),
                minute = (prefs[Keys.ALARM_MINUTE] ?: defaultAlarm.time.minute).coerceIn(0, 59)
            ),
            snoozeMinutes = (prefs[Keys.ALARM_SNOOZE_MINUTES] ?: defaultAlarm.snoozeMinutes)
                .coerceIn(1, 60),
            vibrate = prefs[Keys.ALARM_VIBRATE] ?: defaultAlarm.vibrate,
            chimeEnabled = prefs[Keys.ALARM_CHIME_ENABLED] ?: defaultAlarm.chimeEnabled
        )

        val lunchBreak = BreakWindow(
            label = prefs[Keys.SCHEDULE_LUNCH_LABEL] ?: defaultSchedule.lunchBreak.label,
            start = TimeOfDay(
                hour = (prefs[Keys.SCHEDULE_LUNCH_START_HOUR]
                    ?: defaultSchedule.lunchBreak.start.hour).coerceIn(0, 23),
                minute = (prefs[Keys.SCHEDULE_LUNCH_START_MINUTE]
                    ?: defaultSchedule.lunchBreak.start.minute).coerceIn(0, 59)
            ),
            end = TimeOfDay(
                hour = (prefs[Keys.SCHEDULE_LUNCH_END_HOUR]
                    ?: defaultSchedule.lunchBreak.end.hour).coerceIn(0, 23),
                minute = (prefs[Keys.SCHEDULE_LUNCH_END_MINUTE]
                    ?: defaultSchedule.lunchBreak.end.minute).coerceIn(0, 59)
            )
        )

        val afternoonBreak = BreakWindow(
            label = prefs[Keys.SCHEDULE_AFTERNOON_LABEL] ?: defaultSchedule.afternoonBreak.label,
            start = TimeOfDay(
                hour = (prefs[Keys.SCHEDULE_AFTERNOON_START_HOUR]
                    ?: defaultSchedule.afternoonBreak.start.hour).coerceIn(0, 23),
                minute = (prefs[Keys.SCHEDULE_AFTERNOON_START_MINUTE]
                    ?: defaultSchedule.afternoonBreak.start.minute).coerceIn(0, 59)
            ),
            end = TimeOfDay(
                hour = (prefs[Keys.SCHEDULE_AFTERNOON_END_HOUR]
                    ?: defaultSchedule.afternoonBreak.end.hour).coerceIn(0, 23),
                minute = (prefs[Keys.SCHEDULE_AFTERNOON_END_MINUTE]
                    ?: defaultSchedule.afternoonBreak.end.minute).coerceIn(0, 59)
            )
        )

        val schedule = DailySchedule(
            wakeTime = TimeOfDay(
                hour = (prefs[Keys.SCHEDULE_WAKE_HOUR] ?: defaultSchedule.wakeTime.hour)
                    .coerceIn(0, 23),
                minute = (prefs[Keys.SCHEDULE_WAKE_MINUTE] ?: defaultSchedule.wakeTime.minute)
                    .coerceIn(0, 59)
            ),
            workStart = TimeOfDay(
                hour = (prefs[Keys.SCHEDULE_WORK_START_HOUR] ?: defaultSchedule.workStart.hour)
                    .coerceIn(0, 23),
                minute = (prefs[Keys.SCHEDULE_WORK_START_MINUTE] ?: defaultSchedule.workStart.minute)
                    .coerceIn(0, 59)
            ),
            lunchBreak = lunchBreak,
            afternoonBreak = afternoonBreak,
            goHomeTime = TimeOfDay(
                hour = (prefs[Keys.SCHEDULE_GO_HOME_HOUR] ?: defaultSchedule.goHomeTime.hour)
                    .coerceIn(0, 23),
                minute = (prefs[Keys.SCHEDULE_GO_HOME_MINUTE] ?: defaultSchedule.goHomeTime.minute)
                    .coerceIn(0, 59)
            ),
            commuteDurationMinutes = (prefs[Keys.SCHEDULE_COMMUTE_DURATION_MINUTES]
                ?: defaultSchedule.commuteDurationMinutes).coerceIn(5, 180),
            bedtime = TimeOfDay(
                hour = (prefs[Keys.SCHEDULE_BEDTIME_HOUR] ?: defaultSchedule.bedtime.hour)
                    .coerceIn(0, 23),
                minute = (prefs[Keys.SCHEDULE_BEDTIME_MINUTE] ?: defaultSchedule.bedtime.minute)
                    .coerceIn(0, 59)
            ),
            weekendRelaxMode = prefs[Keys.SCHEDULE_WEEKEND_RELAX]
                ?: defaultSchedule.weekendRelaxMode
        )

        return ClockSettings(
            layout = parseEnum(prefs[Keys.LAYOUT], defaults.layout),
            themeMode = parseEnum(prefs[Keys.THEME_MODE], defaults.themeMode),
            autoNightGlowAtBedtime = prefs[Keys.AUTO_NIGHT_GLOW_AT_BEDTIME]
                ?: defaults.autoNightGlowAtBedtime,
            nightGlowTint = parseEnum(prefs[Keys.NIGHT_GLOW_TINT], defaults.nightGlowTint),
            use24HourFormat = prefs[Keys.USE_24_HOUR_FORMAT] ?: defaults.use24HourFormat,
            tempUnit = parseEnum(prefs[Keys.TEMP_UNIT], defaults.tempUnit),
            dimWhenUnplugged = prefs[Keys.DIM_WHEN_UNPLUGGED] ?: defaults.dimWhenUnplugged,
            alarm = alarm,
            schedule = schedule,
            weatherCity = prefs[Keys.WEATHER_CITY] ?: defaults.weatherCity,
            weatherLat = prefs[Keys.WEATHER_LAT] ?: defaults.weatherLat,
            weatherLon = prefs[Keys.WEATHER_LON] ?: defaults.weatherLon,
            manualTempCelsius = prefs[Keys.MANUAL_TEMP_CELSIUS] ?: defaults.manualTempCelsius,
            renderStyle = parseEnum(prefs[Keys.RENDER_STYLE], defaults.renderStyle),
            ambientSoundEnabled = prefs[Keys.AMBIENT_SOUND_ENABLED]
                ?: defaults.ambientSoundEnabled,
            ambientSoundVolume = (prefs[Keys.AMBIENT_SOUND_VOLUME] ?: defaults.ambientSoundVolume)
                .let { if (it.isNaN()) defaults.ambientSoundVolume else it.coerceIn(0f, 1f) },
            parallaxEnabled = prefs[Keys.PARALLAX_ENABLED] ?: defaults.parallaxEnabled,
            focusDurationMinutes = (prefs[Keys.FOCUS_DURATION_MINUTES]
                ?: defaults.focusDurationMinutes).coerceIn(1, 180)
        )
    }

    private fun writeSettings(prefs: MutablePreferences, settings: ClockSettings) {
        prefs[Keys.LAYOUT] = settings.layout.name
        prefs[Keys.THEME_MODE] = settings.themeMode.name
        prefs[Keys.AUTO_NIGHT_GLOW_AT_BEDTIME] = settings.autoNightGlowAtBedtime
        prefs[Keys.NIGHT_GLOW_TINT] = settings.nightGlowTint.name
        prefs[Keys.USE_24_HOUR_FORMAT] = settings.use24HourFormat
        prefs[Keys.TEMP_UNIT] = settings.tempUnit.name
        prefs[Keys.DIM_WHEN_UNPLUGGED] = settings.dimWhenUnplugged

        prefs[Keys.ALARM_ENABLED] = settings.alarm.enabled
        prefs[Keys.ALARM_HOUR] = settings.alarm.time.hour.coerceIn(0, 23)
        prefs[Keys.ALARM_MINUTE] = settings.alarm.time.minute.coerceIn(0, 59)
        prefs[Keys.ALARM_SNOOZE_MINUTES] = settings.alarm.snoozeMinutes.coerceIn(1, 60)
        prefs[Keys.ALARM_VIBRATE] = settings.alarm.vibrate
        prefs[Keys.ALARM_CHIME_ENABLED] = settings.alarm.chimeEnabled

        val schedule = settings.schedule
        prefs[Keys.SCHEDULE_WAKE_HOUR] = schedule.wakeTime.hour.coerceIn(0, 23)
        prefs[Keys.SCHEDULE_WAKE_MINUTE] = schedule.wakeTime.minute.coerceIn(0, 59)
        prefs[Keys.SCHEDULE_WORK_START_HOUR] = schedule.workStart.hour.coerceIn(0, 23)
        prefs[Keys.SCHEDULE_WORK_START_MINUTE] = schedule.workStart.minute.coerceIn(0, 59)

        prefs[Keys.SCHEDULE_LUNCH_LABEL] = schedule.lunchBreak.label
        prefs[Keys.SCHEDULE_LUNCH_START_HOUR] = schedule.lunchBreak.start.hour.coerceIn(0, 23)
        prefs[Keys.SCHEDULE_LUNCH_START_MINUTE] = schedule.lunchBreak.start.minute.coerceIn(0, 59)
        prefs[Keys.SCHEDULE_LUNCH_END_HOUR] = schedule.lunchBreak.end.hour.coerceIn(0, 23)
        prefs[Keys.SCHEDULE_LUNCH_END_MINUTE] = schedule.lunchBreak.end.minute.coerceIn(0, 59)

        prefs[Keys.SCHEDULE_AFTERNOON_LABEL] = schedule.afternoonBreak.label
        prefs[Keys.SCHEDULE_AFTERNOON_START_HOUR] =
            schedule.afternoonBreak.start.hour.coerceIn(0, 23)
        prefs[Keys.SCHEDULE_AFTERNOON_START_MINUTE] =
            schedule.afternoonBreak.start.minute.coerceIn(0, 59)
        prefs[Keys.SCHEDULE_AFTERNOON_END_HOUR] = schedule.afternoonBreak.end.hour.coerceIn(0, 23)
        prefs[Keys.SCHEDULE_AFTERNOON_END_MINUTE] =
            schedule.afternoonBreak.end.minute.coerceIn(0, 59)

        prefs[Keys.SCHEDULE_GO_HOME_HOUR] = schedule.goHomeTime.hour.coerceIn(0, 23)
        prefs[Keys.SCHEDULE_GO_HOME_MINUTE] = schedule.goHomeTime.minute.coerceIn(0, 59)
        prefs[Keys.SCHEDULE_COMMUTE_DURATION_MINUTES] =
            schedule.commuteDurationMinutes.coerceIn(5, 180)
        prefs[Keys.SCHEDULE_BEDTIME_HOUR] = schedule.bedtime.hour.coerceIn(0, 23)
        prefs[Keys.SCHEDULE_BEDTIME_MINUTE] = schedule.bedtime.minute.coerceIn(0, 59)
        prefs[Keys.SCHEDULE_WEEKEND_RELAX] = schedule.weekendRelaxMode

        prefs[Keys.WEATHER_CITY] = settings.weatherCity
        prefs[Keys.WEATHER_LAT] = settings.weatherLat
        prefs[Keys.WEATHER_LON] = settings.weatherLon
        prefs[Keys.MANUAL_TEMP_CELSIUS] = settings.manualTempCelsius

        prefs[Keys.RENDER_STYLE] = settings.renderStyle.name
        prefs[Keys.AMBIENT_SOUND_ENABLED] = settings.ambientSoundEnabled
        prefs[Keys.AMBIENT_SOUND_VOLUME] = if (settings.ambientSoundVolume.isNaN()) {
            0.35f
        } else {
            settings.ambientSoundVolume.coerceIn(0f, 1f)
        }
        prefs[Keys.PARALLAX_ENABLED] = settings.parallaxEnabled
        prefs[Keys.FOCUS_DURATION_MINUTES] = settings.focusDurationMinutes.coerceIn(1, 180)
    }

    private fun readWeather(prefs: Preferences): WeatherState {
        val defaults = WeatherState()
        val fallbackCity = prefs[Keys.WEATHER_CITY] ?: defaults.cityName
        val fallbackLat = prefs[Keys.WEATHER_LAT] ?: defaults.latitude
        val fallbackLon = prefs[Keys.WEATHER_LON] ?: defaults.longitude
        val fallbackTemp = prefs[Keys.MANUAL_TEMP_CELSIUS] ?: defaults.temperatureCelsius

        return WeatherState(
            cityName = prefs[Keys.WEATHER_CACHED_CITY] ?: fallbackCity,
            latitude = prefs[Keys.WEATHER_CACHED_LAT] ?: fallbackLat,
            longitude = prefs[Keys.WEATHER_CACHED_LON] ?: fallbackLon,
            temperatureCelsius = prefs[Keys.WEATHER_CACHED_TEMP_C] ?: fallbackTemp,
            weatherCondition = parseEnum(
                prefs[Keys.WEATHER_CACHED_CONDITION],
                defaults.weatherCondition
            ),
            isDaylight = prefs[Keys.WEATHER_CACHED_IS_DAYLIGHT] ?: defaults.isDaylight,
            lastUpdatedEpochMs = prefs[Keys.WEATHER_CACHED_UPDATED_MS]
                ?: defaults.lastUpdatedEpochMs,
            isManualFallback = prefs[Keys.WEATHER_CACHED_IS_MANUAL] ?: (prefs[Keys.WEATHER_CACHED_UPDATED_MS] == null),
            sunriseMinuteOfDay = (prefs[Keys.WEATHER_CACHED_SUNRISE_MIN]
                ?: defaults.sunriseMinuteOfDay).coerceIn(0, 1439),
            sunsetMinuteOfDay = (prefs[Keys.WEATHER_CACHED_SUNSET_MIN]
                ?: defaults.sunsetMinuteOfDay).coerceIn(0, 1439)
        )
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return try {
            enumValueOf<T>(raw)
        } catch (_: IllegalArgumentException) {
            fallback
        }
    }

    private object Keys {
        val LAYOUT = stringPreferencesKey("layout")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AUTO_NIGHT_GLOW_AT_BEDTIME = booleanPreferencesKey("auto_night_glow_at_bedtime")
        val NIGHT_GLOW_TINT = stringPreferencesKey("night_glow_tint")
        val USE_24_HOUR_FORMAT = booleanPreferencesKey("use_24_hour_format")
        val TEMP_UNIT = stringPreferencesKey("temp_unit")
        val DIM_WHEN_UNPLUGGED = booleanPreferencesKey("dim_when_unplugged")

        val ALARM_ENABLED = booleanPreferencesKey("alarm_enabled")
        val ALARM_HOUR = intPreferencesKey("alarm_hour")
        val ALARM_MINUTE = intPreferencesKey("alarm_minute")
        val ALARM_SNOOZE_MINUTES = intPreferencesKey("alarm_snooze_minutes")
        val ALARM_VIBRATE = booleanPreferencesKey("alarm_vibrate")
        val ALARM_CHIME_ENABLED = booleanPreferencesKey("alarm_chime_enabled")

        val SCHEDULE_WAKE_HOUR = intPreferencesKey("schedule_wake_hour")
        val SCHEDULE_WAKE_MINUTE = intPreferencesKey("schedule_wake_minute")
        val SCHEDULE_WORK_START_HOUR = intPreferencesKey("schedule_work_start_hour")
        val SCHEDULE_WORK_START_MINUTE = intPreferencesKey("schedule_work_start_minute")

        val SCHEDULE_LUNCH_LABEL = stringPreferencesKey("schedule_lunch_label")
        val SCHEDULE_LUNCH_START_HOUR = intPreferencesKey("schedule_lunch_start_hour")
        val SCHEDULE_LUNCH_START_MINUTE = intPreferencesKey("schedule_lunch_start_minute")
        val SCHEDULE_LUNCH_END_HOUR = intPreferencesKey("schedule_lunch_end_hour")
        val SCHEDULE_LUNCH_END_MINUTE = intPreferencesKey("schedule_lunch_end_minute")

        val SCHEDULE_AFTERNOON_LABEL = stringPreferencesKey("schedule_afternoon_label")
        val SCHEDULE_AFTERNOON_START_HOUR = intPreferencesKey("schedule_afternoon_start_hour")
        val SCHEDULE_AFTERNOON_START_MINUTE = intPreferencesKey("schedule_afternoon_start_minute")
        val SCHEDULE_AFTERNOON_END_HOUR = intPreferencesKey("schedule_afternoon_end_hour")
        val SCHEDULE_AFTERNOON_END_MINUTE = intPreferencesKey("schedule_afternoon_end_minute")

        val SCHEDULE_GO_HOME_HOUR = intPreferencesKey("schedule_go_home_hour")
        val SCHEDULE_GO_HOME_MINUTE = intPreferencesKey("schedule_go_home_minute")
        val SCHEDULE_COMMUTE_DURATION_MINUTES =
            intPreferencesKey("schedule_commute_duration_minutes")
        val SCHEDULE_BEDTIME_HOUR = intPreferencesKey("schedule_bedtime_hour")
        val SCHEDULE_BEDTIME_MINUTE = intPreferencesKey("schedule_bedtime_minute")
        val SCHEDULE_WEEKEND_RELAX = booleanPreferencesKey("schedule_weekend_relax")

        val WEATHER_CITY = stringPreferencesKey("weather_city")
        val WEATHER_LAT = doublePreferencesKey("weather_lat")
        val WEATHER_LON = doublePreferencesKey("weather_lon")
        val MANUAL_TEMP_CELSIUS = doublePreferencesKey("manual_temp_celsius")

        val RENDER_STYLE = stringPreferencesKey("render_style")
        val AMBIENT_SOUND_ENABLED = booleanPreferencesKey("ambient_sound_enabled")
        val AMBIENT_SOUND_VOLUME = floatPreferencesKey("ambient_sound_volume")
        val PARALLAX_ENABLED = booleanPreferencesKey("parallax_enabled")
        val FOCUS_DURATION_MINUTES = intPreferencesKey("focus_duration_minutes")

        val WEATHER_CACHED_CITY = stringPreferencesKey("weather_cached_city")
        val WEATHER_CACHED_LAT = doublePreferencesKey("weather_cached_lat")
        val WEATHER_CACHED_LON = doublePreferencesKey("weather_cached_lon")
        val WEATHER_CACHED_TEMP_C = doublePreferencesKey("weather_cached_temp_c")
        val WEATHER_CACHED_CONDITION = stringPreferencesKey("weather_cached_condition")
        val WEATHER_CACHED_IS_DAYLIGHT = booleanPreferencesKey("weather_cached_is_daylight")
        val WEATHER_CACHED_UPDATED_MS = longPreferencesKey("weather_cached_updated_ms")
        val WEATHER_CACHED_IS_MANUAL = booleanPreferencesKey("weather_cached_is_manual")
        val WEATHER_CACHED_SUNRISE_MIN = intPreferencesKey("weather_cached_sunrise_min")
        val WEATHER_CACHED_SUNSET_MIN = intPreferencesKey("weather_cached_sunset_min")
    }
}
