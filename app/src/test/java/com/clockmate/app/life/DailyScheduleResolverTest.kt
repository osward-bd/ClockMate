package com.clockmate.app.life

import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.DailySchedule
import com.clockmate.app.model.TimeOfDay
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class DailyScheduleResolverTest {

    private val resolver = DailyScheduleResolver()
    private val defaultSchedule = DailySchedule()

    // Wednesday, 2026-04-08 (weekday)
    private fun weekday(hour: Int, minute: Int, second: Int = 0): LocalDateTime =
        LocalDateTime.of(2026, 4, 8, hour, minute, second)

    // Saturday, 2026-04-11
    private fun saturday(hour: Int, minute: Int): LocalDateTime =
        LocalDateTime.of(2026, 4, 11, hour, minute, 0)

    // Sunday, 2026-04-12
    private fun sunday(hour: Int, minute: Int): LocalDateTime =
        LocalDateTime.of(2026, 4, 12, hour, minute, 0)

    @Test
    fun weekdayDefaultSchedule_resolvesAllPhasesAndBoundaries() {
        // Sleep window: [22:30, 06:30)
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(weekday(22, 30), defaultSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(weekday(23, 59), defaultSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(weekday(0, 0), defaultSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(weekday(3, 15), defaultSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(weekday(6, 29), defaultSchedule))

        // Wake window: [06:30, 06:45)
        assertEquals(DailyPhase.WAKING_UP, resolver.resolvePhase(weekday(6, 30), defaultSchedule))
        assertEquals(DailyPhase.WAKING_UP, resolver.resolvePhase(weekday(6, 44), defaultSchedule))

        // Morning prep: [06:45, 08:30)
        assertEquals(DailyPhase.MORNING_PREP, resolver.resolvePhase(weekday(6, 45), defaultSchedule))
        assertEquals(DailyPhase.MORNING_PREP, resolver.resolvePhase(weekday(7, 30), defaultSchedule))
        assertEquals(DailyPhase.MORNING_PREP, resolver.resolvePhase(weekday(8, 29), defaultSchedule))

        // Morning commute: [08:30, 09:00)
        assertEquals(DailyPhase.COMMUTING_TO_WORK, resolver.resolvePhase(weekday(8, 30), defaultSchedule))
        assertEquals(DailyPhase.COMMUTING_TO_WORK, resolver.resolvePhase(weekday(8, 59), defaultSchedule))

        // Working & scheduled breaks: [09:00, 18:00)
        assertEquals(DailyPhase.WORKING, resolver.resolvePhase(weekday(9, 0), defaultSchedule))
        assertEquals(DailyPhase.WORKING, resolver.resolvePhase(weekday(11, 59), defaultSchedule))
        assertEquals(DailyPhase.SCHEDULED_BREAK, resolver.resolvePhase(weekday(12, 0), defaultSchedule))
        assertEquals(DailyPhase.SCHEDULED_BREAK, resolver.resolvePhase(weekday(12, 59), defaultSchedule))
        assertEquals(DailyPhase.WORKING, resolver.resolvePhase(weekday(13, 0), defaultSchedule))
        assertEquals(DailyPhase.WORKING, resolver.resolvePhase(weekday(15, 29), defaultSchedule))
        assertEquals(DailyPhase.SCHEDULED_BREAK, resolver.resolvePhase(weekday(15, 30), defaultSchedule))
        assertEquals(DailyPhase.SCHEDULED_BREAK, resolver.resolvePhase(weekday(15, 44), defaultSchedule))
        assertEquals(DailyPhase.WORKING, resolver.resolvePhase(weekday(15, 45), defaultSchedule))
        assertEquals(DailyPhase.WORKING, resolver.resolvePhase(weekday(17, 59), defaultSchedule))

        // 30-min Honda ADV 160 ride home: [18:00, 18:27) riding, [18:27, 18:30) arriving home
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, resolver.resolvePhase(weekday(18, 0), defaultSchedule))
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, resolver.resolvePhase(weekday(18, 15), defaultSchedule))
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, resolver.resolvePhase(weekday(18, 26), defaultSchedule))
        assertEquals(DailyPhase.ARRIVING_HOME, resolver.resolvePhase(weekday(18, 27), defaultSchedule))
        assertEquals(DailyPhase.ARRIVING_HOME, resolver.resolvePhase(weekday(18, 29), defaultSchedule))

        // Home evening: [18:30, 22:15)
        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(18, 30), defaultSchedule))
        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(20, 0), defaultSchedule))
        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(22, 14), defaultSchedule))

        // Pre-bed routine: [22:15, 22:30)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, resolver.resolvePhase(weekday(22, 15), defaultSchedule))
        assertEquals(DailyPhase.PRE_BED_ROUTINE, resolver.resolvePhase(weekday(22, 29), defaultSchedule))
    }

    @Test
    fun postMidnightBedtime_handlesLateNightEveningPreBedAndSleepCleanly() {
        val nightOwlSchedule = defaultSchedule.copy(
            wakeTime = TimeOfDay(8, 0),
            workStart = TimeOfDay(10, 0),
            goHomeTime = TimeOfDay(19, 0),
            commuteDurationMinutes = 30,
            bedtime = TimeOfDay(1, 0)
        )

        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(19, 30), nightOwlSchedule))
        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(23, 59), nightOwlSchedule))
        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(0, 0), nightOwlSchedule))
        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(0, 44), nightOwlSchedule))
        assertEquals(DailyPhase.PRE_BED_ROUTINE, resolver.resolvePhase(weekday(0, 45), nightOwlSchedule))
        assertEquals(DailyPhase.PRE_BED_ROUTINE, resolver.resolvePhase(weekday(0, 59), nightOwlSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(weekday(1, 0), nightOwlSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(weekday(7, 59), nightOwlSchedule))
        assertEquals(DailyPhase.WAKING_UP, resolver.resolvePhase(weekday(8, 0), nightOwlSchedule))
    }

    @Test
    fun preBedCrossingMidnight_resolvesCleanly() {
        val midnightBedSchedule = defaultSchedule.copy(
            wakeTime = TimeOfDay(7, 30),
            bedtime = TimeOfDay(0, 5)
        )

        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(23, 49), midnightBedSchedule))
        assertEquals(DailyPhase.PRE_BED_ROUTINE, resolver.resolvePhase(weekday(23, 50), midnightBedSchedule))
        assertEquals(DailyPhase.PRE_BED_ROUTINE, resolver.resolvePhase(weekday(0, 0), midnightBedSchedule))
        assertEquals(DailyPhase.PRE_BED_ROUTINE, resolver.resolvePhase(weekday(0, 4), midnightBedSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(weekday(0, 5), midnightBedSchedule))
    }

    @Test
    fun customCommuteDuration_splitsRidingAndFinalThreeMinuteArrival() {
        val commute45 = defaultSchedule.copy(commuteDurationMinutes = 45)
        assertEquals(DailyPhase.COMMUTING_TO_WORK, resolver.resolvePhase(weekday(8, 15), commute45))
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, resolver.resolvePhase(weekday(18, 0), commute45))
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, resolver.resolvePhase(weekday(18, 41), commute45))
        assertEquals(DailyPhase.ARRIVING_HOME, resolver.resolvePhase(weekday(18, 42), commute45))
        assertEquals(DailyPhase.ARRIVING_HOME, resolver.resolvePhase(weekday(18, 44), commute45))
        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(18, 45), commute45))

        val commute15 = defaultSchedule.copy(commuteDurationMinutes = 15)
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, resolver.resolvePhase(weekday(18, 11), commute15))
        assertEquals(DailyPhase.ARRIVING_HOME, resolver.resolvePhase(weekday(18, 12), commute15))
        assertEquals(DailyPhase.HOME_EVENING, resolver.resolvePhase(weekday(18, 15), commute15))
    }

    @Test
    fun weekendRelaxMode_sleepsInOneHourThenWeekendHomeUntilPreBed() {
        // Saturday
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(saturday(6, 30), defaultSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(saturday(7, 29), defaultSchedule))
        assertEquals(DailyPhase.WEEKEND_HOME, resolver.resolvePhase(saturday(7, 30), defaultSchedule))
        assertEquals(DailyPhase.WEEKEND_HOME, resolver.resolvePhase(saturday(10, 0), defaultSchedule))
        assertEquals(DailyPhase.WEEKEND_HOME, resolver.resolvePhase(saturday(12, 30), defaultSchedule))
        assertEquals(DailyPhase.WEEKEND_HOME, resolver.resolvePhase(saturday(18, 15), defaultSchedule))
        assertEquals(DailyPhase.WEEKEND_HOME, resolver.resolvePhase(saturday(22, 14), defaultSchedule))
        assertEquals(DailyPhase.PRE_BED_ROUTINE, resolver.resolvePhase(saturday(22, 15), defaultSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(saturday(22, 30), defaultSchedule))

        // Sunday with post-midnight bedtime (01:00 -> 08:00, sleeps until 09:00)
        val lateSchedule = defaultSchedule.copy(
            wakeTime = TimeOfDay(8, 0),
            bedtime = TimeOfDay(1, 0),
            weekendRelaxMode = true
        )
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(sunday(1, 0), lateSchedule))
        assertEquals(DailyPhase.SLEEPING, resolver.resolvePhase(sunday(8, 59), lateSchedule))
        assertEquals(DailyPhase.WEEKEND_HOME, resolver.resolvePhase(sunday(9, 0), lateSchedule))
        assertEquals(DailyPhase.WEEKEND_HOME, resolver.resolvePhase(sunday(0, 30), lateSchedule))
        assertEquals(DailyPhase.PRE_BED_ROUTINE, resolver.resolvePhase(sunday(0, 45), lateSchedule))
    }

    @Test
    fun weekendRelaxModeDisabled_followsStandardWeekdaySchedule() {
        val strictSchedule = defaultSchedule.copy(weekendRelaxMode = false)

        assertEquals(DailyPhase.WAKING_UP, resolver.resolvePhase(saturday(6, 35), strictSchedule))
        assertEquals(DailyPhase.WORKING, resolver.resolvePhase(saturday(10, 0), strictSchedule))
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, resolver.resolvePhase(saturday(18, 10), strictSchedule))
    }

    @Test
    fun alarmStates_overrideNormalSchedule() {
        // Alarm ringing forces WAKING_UP even during night or weekend
        assertEquals(
            DailyPhase.WAKING_UP,
            DailyScheduleResolver.resolvePhase(
                dateTime = weekday(3, 0),
                schedule = defaultSchedule,
                isAlarmRinging = true,
                isAlarmSnoozed = false
            )
        )
        assertEquals(
            DailyPhase.WAKING_UP,
            DailyScheduleResolver.resolvePhase(
                dateTime = saturday(14, 0),
                schedule = defaultSchedule,
                isAlarmRinging = true,
                isAlarmSnoozed = true
            )
        )

        // Alarm snoozed forces SLEEPING
        assertEquals(
            DailyPhase.SLEEPING,
            DailyScheduleResolver.resolvePhase(
                dateTime = weekday(6, 40),
                schedule = defaultSchedule,
                isAlarmRinging = false,
                isAlarmSnoozed = true
            )
        )
    }
}
