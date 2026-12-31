package com.clockmate.app.model

import java.util.Locale

enum class ClockLayout {
    UNIFIED_LCD,
    ADAPTIVE_SPLIT
}

enum class ClockThemeMode {
    DAY_LCD,
    NIGHT_GLOW
}

enum class NightGlowTint {
    WARM_AMBER,
    RETRO_GREEN
}

enum class TempUnit {
    CELSIUS,
    FAHRENHEIT
}

enum class WeatherCondition {
    CLEAR,
    PARTLY_CLOUDY,
    OVERCAST,
    RAIN,
    THUNDERSTORM,
    SNOW
}

data class TimeOfDay(
    val hour: Int,
    val minute: Int
) {
    val totalMinutes: Int
        get() = hour * 60 + minute

    fun format24h(): String {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return String.format(Locale.US, "%02d:%02d", h, m)
    }

    fun format12h(): Pair<String, String> {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val period = if (h < 12) "AM" else "PM"
        val displayHour = when {
            h == 0 -> 12
            h > 12 -> h - 12
            else -> h
        }
        return String.format(Locale.US, "%d:%02d", displayHour, m) to period
    }
}

data class BreakWindow(
    val label: String,
    val start: TimeOfDay,
    val end: TimeOfDay
)

data class DailySchedule(
    val wakeTime: TimeOfDay = TimeOfDay(6, 30),
    val workStart: TimeOfDay = TimeOfDay(9, 0),
    val lunchBreak: BreakWindow = BreakWindow("Lunch", TimeOfDay(12, 0), TimeOfDay(13, 0)),
    val afternoonBreak: BreakWindow = BreakWindow("Break", TimeOfDay(15, 30), TimeOfDay(15, 45)),
    val goHomeTime: TimeOfDay = TimeOfDay(18, 0),
    val commuteDurationMinutes: Int = 30,
    val bedtime: TimeOfDay = TimeOfDay(22, 30),
    val weekendRelaxMode: Boolean = true
)

data class AlarmConfig(
    val enabled: Boolean = true,
    val time: TimeOfDay = TimeOfDay(6, 30),
    val snoozeMinutes: Int = 10,
    val vibrate: Boolean = true,
    val chimeEnabled: Boolean = true
)

data class WeatherState(
    val cityName: String = "Manila",
    val latitude: Double = 14.5995,
    val longitude: Double = 120.9842,
    val temperatureCelsius: Double = 23.5,
    val weatherCondition: WeatherCondition = WeatherCondition.CLEAR,
    val isDaylight: Boolean = true,
    val lastUpdatedEpochMs: Long = 0L,
    val isManualFallback: Boolean = false,
    val sunriseMinuteOfDay: Int = 360,
    val sunsetMinuteOfDay: Int = 1080
) {
    fun displayTemperature(unit: TempUnit): Double = when (unit) {
        TempUnit.CELSIUS -> temperatureCelsius
        TempUnit.FAHRENHEIT -> temperatureCelsius * 9.0 / 5.0 + 32.0
    }

    fun isDaylightAt(minuteOfDay: Int): Boolean {
        val m = ((minuteOfDay % 1440) + 1440) % 1440
        val rise = sunriseMinuteOfDay.coerceIn(0, 1439)
        val set = sunsetMinuteOfDay.coerceIn(0, 1439)
        return if (rise < set) {
            m in rise until set
        } else if (rise > set) {
            m >= rise || m < set
        } else {
            isDaylight
        }
    }
}

enum class RenderStyle {
    MODERN_3D,
    CLASSIC_2D_LCD
}

data class FocusTimerState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val durationMinutes: Int = 25,
    val remainingSeconds: Int = 0
) {
    val progress: Float
        get() = if (durationMinutes <= 0) {
            0f
        } else {
            (1f - remainingSeconds.toFloat() / (durationMinutes * 60f)).coerceIn(0f, 1f)
        }
}

data class ClockSettings(
    val layout: ClockLayout = ClockLayout.UNIFIED_LCD,
    val themeMode: ClockThemeMode = ClockThemeMode.DAY_LCD,
    val autoNightGlowAtBedtime: Boolean = true,
    val nightGlowTint: NightGlowTint = NightGlowTint.WARM_AMBER,
    val use24HourFormat: Boolean = false,
    val tempUnit: TempUnit = TempUnit.CELSIUS,
    val dimWhenUnplugged: Boolean = true,
    val alarm: AlarmConfig = AlarmConfig(),
    val schedule: DailySchedule = DailySchedule(),
    val weatherCity: String = "Manila",
    val weatherLat: Double = 14.5995,
    val weatherLon: Double = 120.9842,
    val manualTempCelsius: Double = 23.5,
    val renderStyle: RenderStyle = RenderStyle.MODERN_3D,
    val ambientSoundEnabled: Boolean = false,
    val ambientSoundVolume: Float = 0.35f,
    val parallaxEnabled: Boolean = true,
    val focusDurationMinutes: Int = 25
)

enum class DailyPhase {
    SLEEPING,
    WAKING_UP,
    MORNING_PREP,
    COMMUTING_TO_WORK,
    WORKING,
    SCHEDULED_BREAK,
    MOTORCYCLE_COMMUTE_HOME,
    ARRIVING_HOME,
    HOME_EVENING,
    PRE_BED_ROUTINE,
    WEEKEND_HOME
}

enum class BuddyActivity {
    SLEEPING_IN_BED,
    SNOOZED_UNDER_BLANKET,
    WAKING_UP_STRETCH,
    MORNING_WASH_PREP,
    LEAVING_HOME_TO_BIKE,
    MOUNTING_ADV160_HOME,
    RIDING_ADV160_TO_WORK,
    ARRIVING_OFFICE_PARK,
    ENTERING_OFFICE_DOOR,
    WALKING_TO_DESK,
    TYPING_AT_DESK,
    STRETCHING_AT_WORK,
    WALKING_TO_COFFEE,
    BREWING_COFFEE,
    SIPPING_COFFEE,
    BREAK_EATING_LUNCH,
    BREAK_READING,
    PACKING_UP_WORK,
    LEAVING_OFFICE_TO_BIKE,
    MOUNTING_ADV160_OFFICE,
    RIDING_ADV160_HOME,
    PARKING_ADV160,
    ENTERING_HOME_DOOR,
    HANGING_KEYS,
    COOKING_DINNER,
    EATING_DINNER,
    READING_ON_COUCH,
    WATCHING_TV_GAMING,
    WATERING_PLANT,
    CHANGING_CLOTHES,
    BRUSHING_TEETH,
    GETTING_INTO_BED,
    TURNING_OFF_LAMP,
    CLIMBING_INTO_BED
}

data class BuddyRenderState(
    val phase: DailyPhase,
    val activity: BuddyActivity,
    val normalizedX: Float,
    val facingRight: Boolean,
    val animTimeSec: Float,
    val activityProgress: Float,
    val wearingPajamas: Boolean,
    val wearingHelmet: Boolean,
    val bikeParkedAtHome: Boolean,
    val keysHungOnHook: Boolean,
    val lampOn: Boolean,
    val holdingCoffee: Boolean,
    val statusLabel: String,
    val isMoving: Boolean = false,
    val walkCyclePhase: Float = 0f
)
