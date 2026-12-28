package com.clockmate.app.life

import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.DailySchedule
import java.time.LocalDateTime
import kotlin.math.sin

/**
 * Computes deterministic, smoothly interpolated [BuddyRenderState] snapshots from
 * wall-clock (or scrubbed) time, [DailySchedule], animation clock, and alarm state.
 *
 * Uses stateless time-bucketed seeded hashing so real-time 60fps playback glides
 * organically while dragging the 24-Hour Time Scrubber jumps immediately to coherent
 * poses and positions with zero stuck state.
 */
class AutonomousBuddyEngine(
    private val scheduleResolver: DailyScheduleResolver = DailyScheduleResolver()
) {

    fun evaluate(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float,
        isAlarmRinging: Boolean = false,
        isAlarmSnoozed: Boolean = false
    ): BuddyRenderState {
        val phase = scheduleResolver.resolvePhase(
            dateTime = dateTime,
            schedule = schedule,
            isAlarmRinging = isAlarmRinging,
            isAlarmSnoozed = isAlarmSnoozed
        )

        return when (phase) {
            DailyPhase.SLEEPING -> evaluateSleeping(dateTime, schedule, animTimeSec, isAlarmSnoozed)
            DailyPhase.WAKING_UP -> evaluateWakingUp(dateTime, schedule, animTimeSec, isAlarmRinging)
            DailyPhase.MORNING_PREP -> evaluateMorningPrep(dateTime, schedule, animTimeSec)
            DailyPhase.COMMUTING_TO_WORK -> evaluateCommutingToWork(dateTime, schedule, animTimeSec)
            DailyPhase.WORKING -> evaluateWorking(dateTime, schedule, animTimeSec)
            DailyPhase.SCHEDULED_BREAK -> evaluateScheduledBreak(dateTime, schedule, animTimeSec)
            DailyPhase.MOTORCYCLE_COMMUTE_HOME -> evaluateMotorcycleCommuteHome(dateTime, schedule, animTimeSec)
            DailyPhase.ARRIVING_HOME -> evaluateArrivingHome(dateTime, schedule, animTimeSec)
            DailyPhase.HOME_EVENING -> evaluateHomeRelax(dateTime, animTimeSec, phase)
            DailyPhase.WEEKEND_HOME -> evaluateHomeRelax(dateTime, animTimeSec, phase)
            DailyPhase.PRE_BED_ROUTINE -> evaluatePreBedRoutine(dateTime, schedule, animTimeSec)
        }
    }

    private fun evaluateSleeping(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float,
        isAlarmSnoozed: Boolean
    ): BuddyRenderState {
        val bedMin = DailyScheduleResolver.normalizeMinutes(schedule.bedtime.totalMinutes)
        val isWeekend = schedule.weekendRelaxMode &&
            (dateTime.dayOfWeek == java.time.DayOfWeek.SATURDAY ||
                dateTime.dayOfWeek == java.time.DayOfWeek.SUNDAY)
        val wakeMin = DailyScheduleResolver.normalizeMinutes(
            schedule.wakeTime.totalMinutes +
                if (isWeekend) DailyScheduleResolver.WEEKEND_SLEEP_IN_MINUTES else 0
        )
        val sleepMinutes = DailyScheduleResolver.elapsedMinutes(nowMin = wakeMin, sinceMin = bedMin)
            .let { if (it == 0) DailyScheduleResolver.MINUTES_PER_DAY else it }
        val progress = if (isAlarmSnoozed) {
            ((animTimeSec % 4f) + 4f) % 4f / 4f
        } else {
            val elapsed = DailyScheduleResolver.elapsedSecondsSince(dateTime, bedMin)
            (elapsed / (sleepMinutes * 60f)).coerceIn(0f, 1f)
        }

        return BuddyRenderState(
            phase = DailyPhase.SLEEPING,
            activity = if (isAlarmSnoozed) {
                BuddyActivity.SNOOZED_UNDER_BLANKET
            } else {
                BuddyActivity.SLEEPING_IN_BED
            },
            normalizedX = BED_X,
            facingRight = false,
            animTimeSec = animTimeSec,
            activityProgress = progress,
            wearingPajamas = true,
            wearingHelmet = false,
            bikeParkedAtHome = true,
            keysHungOnHook = true,
            lampOn = false,
            holdingCoffee = false,
            statusLabel = if (isAlarmSnoozed) "SLEEP · SNOOZED" else "SLEEP · RESTING"
        )
    }

    private fun evaluateWakingUp(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float,
        isAlarmRinging: Boolean
    ): BuddyRenderState {
        val wakeMin = DailyScheduleResolver.normalizeMinutes(schedule.wakeTime.totalMinutes)
        val windowSec = DailyScheduleResolver.WAKE_WINDOW_MINUTES * 60f
        val elapsedSec = DailyScheduleResolver.elapsedSecondsSince(dateTime, wakeMin)
        val progress = if (isAlarmRinging && elapsedSec > windowSec) {
            (((animTimeSec % 3f) + 3f) % 3f) / 3f
        } else {
            (elapsedSec / windowSec).coerceIn(0f, 1f)
        }

        val x = if (isAlarmRinging) {
            BED_X
        } else {
            lerp(BED_X, BED_X - 0.04f, smoothstep(progress))
        }

        return BuddyRenderState(
            phase = DailyPhase.WAKING_UP,
            activity = BuddyActivity.WAKING_UP_STRETCH,
            normalizedX = x.coerceIn(0f, 1f),
            facingRight = false,
            animTimeSec = animTimeSec,
            activityProgress = progress,
            wearingPajamas = true,
            wearingHelmet = false,
            bikeParkedAtHome = true,
            keysHungOnHook = true,
            lampOn = true,
            holdingCoffee = false,
            statusLabel = if (isAlarmRinging) "ALARM · WAKE UP!" else "HOME · WAKING UP"
        )
    }

    private fun evaluateMorningPrep(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float
    ): BuddyRenderState {
        val wakeMin = DailyScheduleResolver.normalizeMinutes(schedule.wakeTime.totalMinutes)
        val prepStartMin = DailyScheduleResolver.normalizeMinutes(
            wakeMin + DailyScheduleResolver.WAKE_WINDOW_MINUTES
        )
        val commuteMin = DailyScheduleResolver.effectiveCommuteMinutes(schedule)
        val prepEndMin = DailyScheduleResolver.normalizeMinutes(
            schedule.workStart.totalMinutes - commuteMin
        )
        val durationSec = DailyScheduleResolver.elapsedMinutes(prepEndMin, prepStartMin)
            .coerceAtLeast(1) * 60f
        val elapsedSec = DailyScheduleResolver.elapsedSecondsSince(dateTime, prepStartMin)
        val progress = (elapsedSec / durationSec).coerceIn(0f, 1f)

        val (x, facingRight) = when {
            progress < 0.45f -> BATHROOM_SINK_X to false
            progress < 0.55f -> {
                val t = smoothstep(((progress - 0.45f) / 0.10f).coerceIn(0f, 1f))
                lerp(BATHROOM_SINK_X, KITCHEN_STOVE_X, t) to false
            }
            progress < 0.85f -> KITCHEN_STOVE_X to true
            else -> {
                val t = smoothstep(((progress - 0.85f) / 0.15f).coerceIn(0f, 1f))
                lerp(KITCHEN_STOVE_X, DOOR_KEY_HOOK_X, t) to false
            }
        }

        return BuddyRenderState(
            phase = DailyPhase.MORNING_PREP,
            activity = BuddyActivity.MORNING_WASH_PREP,
            normalizedX = x.coerceIn(0f, 1f),
            facingRight = facingRight,
            animTimeSec = animTimeSec,
            activityProgress = progress,
            wearingPajamas = false,
            wearingHelmet = false,
            bikeParkedAtHome = true,
            keysHungOnHook = progress < 0.92f,
            lampOn = true,
            holdingCoffee = false,
            statusLabel = "HOME · MORNING PREP"
        )
    }

    private fun evaluateCommutingToWork(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float
    ): BuddyRenderState {
        val commuteMin = DailyScheduleResolver.effectiveCommuteMinutes(schedule)
        val startMin = DailyScheduleResolver.normalizeMinutes(
            schedule.workStart.totalMinutes - commuteMin
        )
        val elapsedSec = DailyScheduleResolver.elapsedSecondsSince(dateTime, startMin)
        val progress = (elapsedSec / (commuteMin * 60f)).coerceIn(0f, 1f)
        val bikeX = (BIKE_RIDE_X + 0.03f * sin(animTimeSec * 0.7f)).coerceIn(0.45f, 0.51f)

        return BuddyRenderState(
            phase = DailyPhase.COMMUTING_TO_WORK,
            activity = BuddyActivity.RIDING_ADV160_TO_WORK,
            normalizedX = bikeX,
            facingRight = true,
            animTimeSec = animTimeSec,
            activityProgress = progress,
            wearingPajamas = false,
            wearingHelmet = true,
            bikeParkedAtHome = false,
            keysHungOnHook = false,
            lampOn = false,
            holdingCoffee = false,
            statusLabel = "COMMUTE · ADV160"
        )
    }

    private fun evaluateWorking(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float
    ): BuddyRenderState {
        val secUntilGoHome = DailyScheduleResolver.secondsUntil(
            dateTime = dateTime,
            targetMinuteOfDay = schedule.goHomeTime.totalMinutes
        )

        // Final 2 minutes before goHomeTime -> packing up desk & heading toward door
        if (secUntilGoHome > 0f && secUntilGoHome <= PACKING_UP_SECONDS) {
            val packProgress = (1f - secUntilGoHome / PACKING_UP_SECONDS).coerceIn(0f, 1f)
            val x = if (packProgress < 0.65f) {
                DESK_X
            } else {
                val walkT = smoothstep(((packProgress - 0.65f) / 0.35f).coerceIn(0f, 1f))
                lerp(DESK_X, OFFICE_DOOR_X, walkT)
            }
            return BuddyRenderState(
                phase = DailyPhase.WORKING,
                activity = BuddyActivity.PACKING_UP_WORK,
                normalizedX = x.coerceIn(0f, 1f),
                facingRight = true,
                animTimeSec = animTimeSec,
                activityProgress = packProgress,
                wearingPajamas = false,
                wearingHelmet = false,
                bikeParkedAtHome = false,
                keysHungOnHook = false,
                lampOn = false,
                holdingCoffee = false,
                statusLabel = "WORK · PACKING UP"
            )
        }

        // Deterministic 4-minute organic work blocks (~68% typing overall, with random stretches & coffee loops)
        val secOfDay = DailyScheduleResolver.secondOfDay(dateTime)
        val blockIndex = (secOfDay / WORK_BLOCK_SECONDS).toInt()
        val secInBlock = secOfDay - blockIndex * WORK_BLOCK_SECONDS
        val roll = seededUnitFloat(
            seed1 = dateTime.dayOfYear,
            seed2 = blockIndex,
            salt = WORK_SEED_SALT
        )

        return when {
            // Pure focused desk typing block
            roll < 0.30f -> workState(
                activity = BuddyActivity.TYPING_AT_DESK,
                normalizedX = DESK_X,
                facingRight = true,
                animTimeSec = animTimeSec,
                activityProgress = (secInBlock / WORK_BLOCK_SECONDS).coerceIn(0f, 1f),
                holdingCoffee = false,
                statusLabel = "WORK · TYPING"
            )

            // Stretch sequence (~28s stretch near STRETCH_X, then return to desk)
            roll < 0.62f -> when {
                secInBlock < 28f -> {
                    val stepT = smoothstep((secInBlock / 3f).coerceIn(0f, 1f))
                    workState(
                        activity = BuddyActivity.STRETCHING_AT_WORK,
                        normalizedX = lerp(DESK_X, STRETCH_X, stepT),
                        facingRight = true,
                        animTimeSec = animTimeSec,
                        activityProgress = (secInBlock / 28f).coerceIn(0f, 1f),
                        holdingCoffee = false,
                        statusLabel = "WORK · STRETCHING"
                    )
                }
                secInBlock < 34f -> {
                    val walkT = smoothstep(((secInBlock - 28f) / 6f).coerceIn(0f, 1f))
                    workState(
                        activity = BuddyActivity.WALKING_TO_DESK,
                        normalizedX = lerp(STRETCH_X, DESK_X, walkT),
                        facingRight = false,
                        animTimeSec = animTimeSec,
                        activityProgress = walkT,
                        holdingCoffee = false,
                        statusLabel = "WORK · BACK TO DESK"
                    )
                }
                else -> workState(
                    activity = BuddyActivity.TYPING_AT_DESK,
                    normalizedX = DESK_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = ((secInBlock - 34f) / (WORK_BLOCK_SECONDS - 34f)).coerceIn(0f, 1f),
                    holdingCoffee = false,
                    statusLabel = "WORK · TYPING"
                )
            }

            // Full coffee loop: WALKING_TO_COFFEE -> BREWING_COFFEE -> SIPPING_COFFEE -> WALKING_TO_DESK -> TYPING_AT_DESK
            else -> when {
                secInBlock < 16f -> {
                    val walkT = smoothstep((secInBlock / 16f).coerceIn(0f, 1f))
                    workState(
                        activity = BuddyActivity.WALKING_TO_COFFEE,
                        normalizedX = lerp(DESK_X, COFFEE_X, walkT),
                        facingRight = false,
                        animTimeSec = animTimeSec,
                        activityProgress = walkT,
                        holdingCoffee = false,
                        statusLabel = "WORK · COFFEE WALK"
                    )
                }
                secInBlock < 64f -> workState(
                    activity = BuddyActivity.BREWING_COFFEE,
                    normalizedX = COFFEE_X,
                    facingRight = false,
                    animTimeSec = animTimeSec,
                    activityProgress = ((secInBlock - 16f) / 48f).coerceIn(0f, 1f),
                    holdingCoffee = false,
                    statusLabel = "WORK · BREWING COFFEE"
                )
                secInBlock < 128f -> workState(
                    activity = BuddyActivity.SIPPING_COFFEE,
                    normalizedX = COFFEE_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = ((secInBlock - 64f) / 64f).coerceIn(0f, 1f),
                    holdingCoffee = true,
                    statusLabel = "WORK · SIPPING COFFEE"
                )
                secInBlock < 144f -> {
                    val walkT = smoothstep(((secInBlock - 128f) / 16f).coerceIn(0f, 1f))
                    workState(
                        activity = BuddyActivity.WALKING_TO_DESK,
                        normalizedX = lerp(COFFEE_X, DESK_X, walkT),
                        facingRight = true,
                        animTimeSec = animTimeSec,
                        activityProgress = walkT,
                        holdingCoffee = true,
                        statusLabel = "WORK · BACK TO DESK"
                    )
                }
                else -> workState(
                    activity = BuddyActivity.TYPING_AT_DESK,
                    normalizedX = DESK_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = ((secInBlock - 144f) / (WORK_BLOCK_SECONDS - 144f)).coerceIn(0f, 1f),
                    holdingCoffee = false,
                    statusLabel = "WORK · TYPING"
                )
            }
        }
    }

    private fun workState(
        activity: BuddyActivity,
        normalizedX: Float,
        facingRight: Boolean,
        animTimeSec: Float,
        activityProgress: Float,
        holdingCoffee: Boolean,
        statusLabel: String
    ): BuddyRenderState = BuddyRenderState(
        phase = DailyPhase.WORKING,
        activity = activity,
        normalizedX = normalizedX.coerceIn(0f, 1f),
        facingRight = facingRight,
        animTimeSec = animTimeSec,
        activityProgress = activityProgress.coerceIn(0f, 1f),
        wearingPajamas = false,
        wearingHelmet = false,
        bikeParkedAtHome = false,
        keysHungOnHook = false,
        lampOn = false,
        holdingCoffee = holdingCoffee,
        statusLabel = statusLabel
    )

    private fun evaluateScheduledBreak(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float
    ): BuddyRenderState {
        val nowMin = dateTime.hour * 60 + dateTime.minute
        val isLunch = DailyScheduleResolver.isInBreakWindow(nowMin, schedule.lunchBreak)
        val activeBreak = if (isLunch) schedule.lunchBreak else schedule.afternoonBreak

        val durationSec = DailyScheduleResolver.elapsedMinutes(
            nowMin = activeBreak.end.totalMinutes,
            sinceMin = activeBreak.start.totalMinutes
        ).coerceAtLeast(1) * 60f
        val elapsedSec = DailyScheduleResolver.elapsedSecondsSince(
            dateTime = dateTime,
            startMinuteOfDay = activeBreak.start.totalMinutes
        )
        val progress = (elapsedSec / durationSec).coerceIn(0f, 1f)

        return if (isLunch) {
            BuddyRenderState(
                phase = DailyPhase.SCHEDULED_BREAK,
                activity = BuddyActivity.BREAK_EATING_LUNCH,
                normalizedX = BREAK_TABLE_X,
                facingRight = false,
                animTimeSec = animTimeSec,
                activityProgress = progress,
                wearingPajamas = false,
                wearingHelmet = false,
                bikeParkedAtHome = false,
                keysHungOnHook = false,
                lampOn = false,
                holdingCoffee = false,
                statusLabel = "BREAK · LUNCH"
            )
        } else {
            val sippingPhase = progress < 0.45f
            BuddyRenderState(
                phase = DailyPhase.SCHEDULED_BREAK,
                activity = if (sippingPhase) BuddyActivity.SIPPING_COFFEE else BuddyActivity.BREAK_READING,
                normalizedX = BREAK_TABLE_X,
                facingRight = !sippingPhase,
                animTimeSec = animTimeSec,
                activityProgress = if (sippingPhase) {
                    (progress / 0.45f).coerceIn(0f, 1f)
                } else {
                    ((progress - 0.45f) / 0.55f).coerceIn(0f, 1f)
                },
                wearingPajamas = false,
                wearingHelmet = false,
                bikeParkedAtHome = false,
                keysHungOnHook = false,
                lampOn = false,
                holdingCoffee = sippingPhase,
                statusLabel = if (sippingPhase) "BREAK · COFFEE" else "BREAK · READING"
            )
        }
    }

    private fun evaluateMotorcycleCommuteHome(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float
    ): BuddyRenderState {
        val rideMinutes = DailyScheduleResolver.effectiveRidingHomeMinutes(schedule).coerceAtLeast(1)
        val elapsedSec = DailyScheduleResolver.elapsedSecondsSince(
            dateTime = dateTime,
            startMinuteOfDay = schedule.goHomeTime.totalMinutes
        )
        val progress = (elapsedSec / (rideMinutes * 60f)).coerceIn(0f, 1f)
        val bikeX = (BIKE_RIDE_X + 0.03f * sin(animTimeSec * 0.75f)).coerceIn(0.45f, 0.51f)

        return BuddyRenderState(
            phase = DailyPhase.MOTORCYCLE_COMMUTE_HOME,
            activity = BuddyActivity.RIDING_ADV160_HOME,
            normalizedX = bikeX,
            facingRight = false,
            animTimeSec = animTimeSec,
            activityProgress = progress,
            wearingPajamas = false,
            wearingHelmet = true,
            bikeParkedAtHome = false,
            keysHungOnHook = false,
            lampOn = false,
            holdingCoffee = false,
            statusLabel = "RIDE HOME · ADV160"
        )
    }

    private fun evaluateArrivingHome(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float
    ): BuddyRenderState {
        val ridingHomeMin = DailyScheduleResolver.effectiveRidingHomeMinutes(schedule)
        val arrivingMin = DailyScheduleResolver.effectiveArrivingMinutes(schedule).coerceAtLeast(1)
        val arrivingStartMin = DailyScheduleResolver.normalizeMinutes(
            schedule.goHomeTime.totalMinutes + ridingHomeMin
        )
        val elapsedSec = DailyScheduleResolver.elapsedSecondsSince(dateTime, arrivingStartMin)
        val progress = (elapsedSec / (arrivingMin * 60f)).coerceIn(0f, 1f)

        return when {
            // Act 1 (0%..40%): Parking Honda ADV 160 on home porch; helmet comes off halfway
            progress < 0.40f -> {
                val actProgress = (progress / 0.40f).coerceIn(0f, 1f)
                BuddyRenderState(
                    phase = DailyPhase.ARRIVING_HOME,
                    activity = BuddyActivity.PARKING_ADV160,
                    normalizedX = PORCH_BIKE_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = false,
                    wearingHelmet = actProgress < 0.50f,
                    bikeParkedAtHome = true,
                    keysHungOnHook = false,
                    lampOn = true,
                    holdingCoffee = false,
                    statusLabel = "HOME · PARKING ADV160"
                )
            }

            // Act 2 (40%..70%): Walking from porch through home door
            progress < 0.70f -> {
                val actProgress = ((progress - 0.40f) / 0.30f).coerceIn(0f, 1f)
                val x = lerp(PORCH_BIKE_X, DOOR_KEY_HOOK_X, smoothstep(actProgress))
                BuddyRenderState(
                    phase = DailyPhase.ARRIVING_HOME,
                    activity = BuddyActivity.ENTERING_HOME_DOOR,
                    normalizedX = x.coerceIn(0f, 1f),
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = false,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = false,
                    lampOn = true,
                    holdingCoffee = false,
                    statusLabel = "HOME · ENTERING"
                )
            }

            // Act 3 (70%..100%): Hanging ADV 160 key fob on door key hook
            else -> {
                val actProgress = ((progress - 0.70f) / 0.30f).coerceIn(0f, 1f)
                BuddyRenderState(
                    phase = DailyPhase.ARRIVING_HOME,
                    activity = BuddyActivity.HANGING_KEYS,
                    normalizedX = DOOR_KEY_HOOK_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = false,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = true,
                    lampOn = true,
                    holdingCoffee = false,
                    statusLabel = "HOME · HANGING KEYS"
                )
            }
        }
    }

    private fun evaluateHomeRelax(
        dateTime: LocalDateTime,
        animTimeSec: Float,
        phase: DailyPhase
    ): BuddyRenderState {
        val secOfDay = DailyScheduleResolver.secondOfDay(dateTime)
        val blockIndex = (secOfDay / HOME_BLOCK_SECONDS).toInt()
        val secInBlock = secOfDay - blockIndex * HOME_BLOCK_SECONDS

        val currentActivity = pickHomeActivity(dateTime.dayOfYear, blockIndex)
        val previousActivity = pickHomeActivity(dateTime.dayOfYear, blockIndex - 1)

        val prevX = homeWaypointFor(previousActivity)
        val targetX = homeWaypointFor(currentActivity)

        val (x, facingRight) = if (secInBlock < HOME_WALK_TRANSITION_SECONDS && prevX != targetX) {
            val walkT = smoothstep((secInBlock / HOME_WALK_TRANSITION_SECONDS).coerceIn(0f, 1f))
            lerp(prevX, targetX, walkT) to (targetX >= prevX)
        } else {
            val defaultFacing = when (currentActivity) {
                BuddyActivity.COOKING_DINNER -> false
                BuddyActivity.WATERING_PLANT -> true
                BuddyActivity.READING_ON_COUCH -> true
                BuddyActivity.WATCHING_TV_GAMING -> false
                else -> true
            }
            targetX to defaultFacing
        }

        val prefix = if (phase == DailyPhase.WEEKEND_HOME) "WEEKEND" else "HOME"
        val labelSuffix = when (currentActivity) {
            BuddyActivity.COOKING_DINNER -> "COOKING"
            BuddyActivity.READING_ON_COUCH -> "READING"
            BuddyActivity.WATCHING_TV_GAMING -> "TV & GAMING"
            BuddyActivity.WATERING_PLANT -> "WATERING PLANT"
            else -> "RELAXING"
        }

        return BuddyRenderState(
            phase = phase,
            activity = currentActivity,
            normalizedX = x.coerceIn(0f, 1f),
            facingRight = facingRight,
            animTimeSec = animTimeSec,
            activityProgress = (secInBlock / HOME_BLOCK_SECONDS).coerceIn(0f, 1f),
            wearingPajamas = false,
            wearingHelmet = false,
            bikeParkedAtHome = true,
            keysHungOnHook = true,
            lampOn = true,
            holdingCoffee = false,
            statusLabel = "$prefix · $labelSuffix"
        )
    }

    private fun evaluatePreBedRoutine(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float
    ): BuddyRenderState {
        val preBedStartMin = DailyScheduleResolver.normalizeMinutes(
            schedule.bedtime.totalMinutes - DailyScheduleResolver.PRE_BED_ROUTINE_MINUTES
        )
        val totalSec = DailyScheduleResolver.PRE_BED_ROUTINE_MINUTES * 60f
        val elapsedSec = DailyScheduleResolver.elapsedSecondsSince(dateTime, preBedStartMin)
        val progress = (elapsedSec / totalSec).coerceIn(0f, 1f)

        return when {
            // Act 1 (0%..40%): Changing into pajamas at wardrobe
            progress < 0.40f -> {
                val actProgress = (progress / 0.40f).coerceIn(0f, 1f)
                BuddyRenderState(
                    phase = DailyPhase.PRE_BED_ROUTINE,
                    activity = BuddyActivity.CHANGING_CLOTHES,
                    normalizedX = WARDROBE_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = actProgress >= 0.50f,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = true,
                    lampOn = true,
                    holdingCoffee = false,
                    statusLabel = "HOME · CHANGING CLOTHES"
                )
            }

            // Act 2 (40%..80%): Brushing teeth in pajamas
            progress < 0.80f -> {
                val actProgress = ((progress - 0.40f) / 0.40f).coerceIn(0f, 1f)
                val x = if (actProgress < 0.12f) {
                    val walkT = smoothstep((actProgress / 0.12f).coerceIn(0f, 1f))
                    lerp(WARDROBE_X, BATHROOM_SINK_X, walkT)
                } else {
                    BATHROOM_SINK_X
                }
                BuddyRenderState(
                    phase = DailyPhase.PRE_BED_ROUTINE,
                    activity = BuddyActivity.BRUSHING_TEETH,
                    normalizedX = x.coerceIn(0f, 1f),
                    facingRight = false,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = true,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = true,
                    lampOn = true,
                    holdingCoffee = false,
                    statusLabel = "HOME · BRUSHING TEETH"
                )
            }

            // Act 3 (80%..100%): Walking to bed, getting under covers, lamp clicks off at end
            else -> {
                val actProgress = ((progress - 0.80f) / 0.20f).coerceIn(0f, 1f)
                val walkT = smoothstep((actProgress / 0.75f).coerceIn(0f, 1f))
                val x = lerp(BATHROOM_SINK_X, BED_X, walkT)
                BuddyRenderState(
                    phase = DailyPhase.PRE_BED_ROUTINE,
                    activity = BuddyActivity.GETTING_INTO_BED,
                    normalizedX = x.coerceIn(0f, 1f),
                    facingRight = actProgress < 0.75f,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = true,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = true,
                    lampOn = actProgress < 0.85f,
                    holdingCoffee = false,
                    statusLabel = "HOME · GETTING INTO BED"
                )
            }
        }
    }

    private fun pickHomeActivity(dayOfYear: Int, blockIndex: Int): BuddyActivity {
        val roll = seededUnitFloat(dayOfYear, blockIndex, HOME_SEED_SALT)
        return when {
            roll < 0.25f -> BuddyActivity.COOKING_DINNER
            roll < 0.50f -> BuddyActivity.READING_ON_COUCH
            roll < 0.75f -> BuddyActivity.WATCHING_TV_GAMING
            else -> BuddyActivity.WATERING_PLANT
        }
    }

    private fun homeWaypointFor(activity: BuddyActivity): Float = when (activity) {
        BuddyActivity.COOKING_DINNER -> KITCHEN_STOVE_X
        BuddyActivity.READING_ON_COUCH -> COUCH_TV_X
        BuddyActivity.WATCHING_TV_GAMING -> COUCH_TV_X
        BuddyActivity.WATERING_PLANT -> PLANT_X
        else -> COUCH_TV_X
    }

    private fun seededUnitFloat(seed1: Int, seed2: Int, salt: Int): Float {
        var x = (seed1.toLong() * -7046029254386353131L) xor
            (seed2.toLong() * -4658895280553007687L) xor
            (salt.toLong() * -7723592293110705685L)
        x = (x xor (x ushr 30)) * -4658895280553007687L
        x = (x xor (x ushr 27)) * -7723592293110705685L
        x = x xor (x ushr 31)
        val positive24 = (x ushr 40).toInt() and 0xFFFFFF
        return positive24 / 16777216f
    }

    private fun lerp(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction

    private fun smoothstep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    companion object {
        // Office waypoints
        const val COFFEE_X = 0.20f
        const val DESK_X = 0.42f
        const val STRETCH_X = 0.56f
        const val BREAK_TABLE_X = 0.74f
        const val OFFICE_DOOR_X = 0.90f

        // Commute road waypoint
        const val BIKE_RIDE_X = 0.48f

        // Home / Apartment waypoints
        const val PORCH_BIKE_X = 0.14f
        const val DOOR_KEY_HOOK_X = 0.26f
        const val KITCHEN_STOVE_X = 0.38f
        const val COUCH_TV_X = 0.54f
        const val PLANT_X = 0.66f
        const val BATHROOM_SINK_X = 0.68f
        const val WARDROBE_X = 0.74f
        const val BED_X = 0.84f

        private const val WORK_BLOCK_SECONDS = 240f
        private const val PACKING_UP_SECONDS = 120f
        private const val HOME_BLOCK_SECONDS = 300f
        private const val HOME_WALK_TRANSITION_SECONDS = 12f
        private const val WORK_SEED_SALT = 101
        private const val HOME_SEED_SALT = 202

        private val defaultInstance = AutonomousBuddyEngine()

        fun evaluate(
            dateTime: LocalDateTime,
            schedule: DailySchedule,
            animTimeSec: Float,
            isAlarmRinging: Boolean = false,
            isAlarmSnoozed: Boolean = false
        ): BuddyRenderState = defaultInstance.evaluate(
            dateTime = dateTime,
            schedule = schedule,
            animTimeSec = animTimeSec,
            isAlarmRinging = isAlarmRinging,
            isAlarmSnoozed = isAlarmSnoozed
        )
    }
}
