package com.clockmate.app.life

import com.clockmate.app.model.BreakWindow
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.DailySchedule
import java.time.DayOfWeek
import java.time.LocalDateTime

/**
 * Resolves the active [DailyPhase] strictly from wall-clock time, [DailySchedule],
 * and live alarm states.
 *
 * All time-of-day arithmetic uses circular 24-hour modulo math so both standard
 * midnight-crossing bedtimes (e.g. 22:30 -> 06:30) and post-midnight bedtimes
 * (e.g. 01:00 -> 08:00) resolve cleanly without boundary glitches.
 */
class DailyScheduleResolver {

    fun resolvePhase(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        isAlarmRinging: Boolean = false,
        isAlarmSnoozed: Boolean = false
    ): DailyPhase = Companion.resolvePhase(
        dateTime = dateTime,
        schedule = schedule,
        isAlarmRinging = isAlarmRinging,
        isAlarmSnoozed = isAlarmSnoozed
    )

    companion object {
        const val MINUTES_PER_DAY = 24 * 60
        const val SECONDS_PER_DAY = 24 * 60 * 60
        const val WAKE_WINDOW_MINUTES = 15
        const val PRE_BED_ROUTINE_MINUTES = 15
        const val ARRIVING_HOME_MINUTES = 3
        const val WEEKEND_SLEEP_IN_MINUTES = 60

        fun resolvePhase(
            dateTime: LocalDateTime,
            schedule: DailySchedule,
            isAlarmRinging: Boolean = false,
            isAlarmSnoozed: Boolean = false
        ): DailyPhase {
            if (isAlarmRinging) return DailyPhase.WAKING_UP
            if (isAlarmSnoozed) return DailyPhase.SLEEPING

            val nowMin = dateTime.hour * 60 + dateTime.minute
            val wakeMin = normalizeMinutes(schedule.wakeTime.totalMinutes)
            val bedMin = normalizeMinutes(schedule.bedtime.totalMinutes)

            val awakeDuration = elapsedMinutes(nowMin = bedMin, sinceMin = wakeMin)
            val elapsedFromWake = elapsedMinutes(nowMin = nowMin, sinceMin = wakeMin)

            // Sleep window: [bedtime, wakeTime)
            if (awakeDuration == 0 || elapsedFromWake >= awakeDuration) {
                return DailyPhase.SLEEPING
            }

            val preBedStartOffset = (awakeDuration - PRE_BED_ROUTINE_MINUTES).coerceAtLeast(0)

            // Weekend relaxed home routine
            val isWeekend = schedule.weekendRelaxMode &&
                (dateTime.dayOfWeek == DayOfWeek.SATURDAY || dateTime.dayOfWeek == DayOfWeek.SUNDAY)
            if (isWeekend) {
                val weekendSleepExtension = minOf(WEEKEND_SLEEP_IN_MINUTES, preBedStartOffset)
                return when {
                    elapsedFromWake < weekendSleepExtension -> DailyPhase.SLEEPING
                    elapsedFromWake >= preBedStartOffset -> DailyPhase.PRE_BED_ROUTINE
                    else -> DailyPhase.WEEKEND_HOME
                }
            }

            // Pre-bed routine: [bedtime - 15 min, bedtime)
            if (elapsedFromWake >= preBedStartOffset) {
                return DailyPhase.PRE_BED_ROUTINE
            }

            val commuteMin = effectiveCommuteMinutes(schedule)
            val arrivingMin = effectiveArrivingMinutes(schedule)
            val ridingHomeMin = (commuteMin - arrivingMin).coerceAtLeast(0)

            val workStartMin = normalizeMinutes(schedule.workStart.totalMinutes)
            val goHomeMin = normalizeMinutes(schedule.goHomeTime.totalMinutes)

            val workStartOffset = elapsedMinutes(nowMin = workStartMin, sinceMin = wakeMin)
            val goHomeOffset = elapsedMinutes(nowMin = goHomeMin, sinceMin = wakeMin)

            val wakeEndOffset = minOf(WAKE_WINDOW_MINUTES, workStartOffset)
            val morningCommuteStartOffset = (workStartOffset - commuteMin).coerceAtLeast(wakeEndOffset)
            val rideHomeEndOffset = goHomeOffset + ridingHomeMin
            val arriveHomeEndOffset = goHomeOffset + commuteMin

            return when {
                elapsedFromWake < wakeEndOffset -> DailyPhase.WAKING_UP
                elapsedFromWake < morningCommuteStartOffset -> DailyPhase.MORNING_PREP
                elapsedFromWake < workStartOffset -> DailyPhase.COMMUTING_TO_WORK
                goHomeOffset > workStartOffset && elapsedFromWake < goHomeOffset -> {
                    if (isInBreakWindow(nowMin, schedule.lunchBreak) ||
                        isInBreakWindow(nowMin, schedule.afternoonBreak)
                    ) {
                        DailyPhase.SCHEDULED_BREAK
                    } else {
                        DailyPhase.WORKING
                    }
                }
                elapsedFromWake < rideHomeEndOffset -> DailyPhase.MOTORCYCLE_COMMUTE_HOME
                elapsedFromWake < arriveHomeEndOffset -> DailyPhase.ARRIVING_HOME
                else -> DailyPhase.HOME_EVENING
            }
        }

        fun effectiveCommuteMinutes(schedule: DailySchedule): Int =
            schedule.commuteDurationMinutes.coerceIn(1, 180)

        fun effectiveArrivingMinutes(schedule: DailySchedule): Int =
            minOf(ARRIVING_HOME_MINUTES, effectiveCommuteMinutes(schedule))

        fun effectiveRidingHomeMinutes(schedule: DailySchedule): Int =
            (effectiveCommuteMinutes(schedule) - effectiveArrivingMinutes(schedule)).coerceAtLeast(0)

        fun normalizeMinutes(minutes: Int): Int =
            ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY

        fun elapsedMinutes(nowMin: Int, sinceMin: Int): Int =
            normalizeMinutes(nowMin - sinceMin)

        fun isInCircularRange(minuteOfDay: Int, startMin: Int, endMin: Int): Boolean {
            val m = normalizeMinutes(minuteOfDay)
            val s = normalizeMinutes(startMin)
            val e = normalizeMinutes(endMin)
            if (s == e) return false
            return if (s < e) {
                m in s until e
            } else {
                m >= s || m < e
            }
        }

        fun isInBreakWindow(minuteOfDay: Int, window: BreakWindow): Boolean =
            isInCircularRange(minuteOfDay, window.start.totalMinutes, window.end.totalMinutes)

        fun secondOfDay(dateTime: LocalDateTime): Float =
            dateTime.hour * 3600f +
                dateTime.minute * 60f +
                dateTime.second +
                dateTime.nano / 1_000_000_000f

        fun elapsedSecondsSince(dateTime: LocalDateTime, startMinuteOfDay: Int): Float {
            val nowSec = secondOfDay(dateTime)
            val startSec = normalizeMinutes(startMinuteOfDay) * 60f
            val daySec = SECONDS_PER_DAY.toFloat()
            return ((nowSec - startSec) % daySec + daySec) % daySec
        }

        fun secondsUntil(dateTime: LocalDateTime, targetMinuteOfDay: Int): Float {
            val nowSec = secondOfDay(dateTime)
            val targetSec = normalizeMinutes(targetMinuteOfDay) * 60f
            val daySec = SECONDS_PER_DAY.toFloat()
            return ((targetSec - nowSec) % daySec + daySec) % daySec
        }
    }
}
