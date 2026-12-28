package com.clockmate.app.life

import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.DailySchedule
import java.time.LocalDateTime
import kotlin.math.abs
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

    private data class WalkMotion(
        val x: Float,
        val facingRight: Boolean,
        val isMoving: Boolean,
        val walkCyclePhase: Float
    )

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
            statusLabel = if (isAlarmSnoozed) "SLEEP · SNOOZED" else "SLEEP · RESTING",
            isMoving = false,
            walkCyclePhase = 0f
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

        // Stay seated cleanly on the mattress wake edge (BED_X) without sliding into the nightstand.
        return BuddyRenderState(
            phase = DailyPhase.WAKING_UP,
            activity = BuddyActivity.WAKING_UP_STRETCH,
            normalizedX = BED_X,
            facingRight = false,
            animTimeSec = animTimeSec,
            activityProgress = progress,
            wearingPajamas = true,
            wearingHelmet = false,
            bikeParkedAtHome = true,
            keysHungOnHook = true,
            lampOn = true,
            holdingCoffee = false,
            statusLabel = if (isAlarmRinging) "ALARM · WAKE UP!" else "HOME · WAKING UP",
            isMoving = false,
            walkCyclePhase = 0f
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

        val motion = when {
            progress < 0.45f -> WalkMotion(
                x = BATHROOM_SINK_X,
                facingRight = false,
                isMoving = false,
                walkCyclePhase = 0f
            )
            progress < 0.55f -> walkBetween(
                fromX = BATHROOM_SINK_X,
                toX = KITCHEN_STOVE_X,
                rawFraction = (progress - 0.45f) / 0.10f,
                stationaryFacingRight = false
            )
            progress < 0.82f -> WalkMotion(
                x = KITCHEN_STOVE_X,
                facingRight = false,
                isMoving = false,
                walkCyclePhase = 0f
            )
            progress < 0.92f -> walkBetween(
                fromX = KITCHEN_STOVE_X,
                toX = DOOR_KEY_HOOK_X,
                rawFraction = (progress - 0.82f) / 0.10f,
                stationaryFacingRight = true
            )
            else -> WalkMotion(
                x = DOOR_KEY_HOOK_X,
                facingRight = true,
                isMoving = false,
                walkCyclePhase = 0f
            )
        }

        return BuddyRenderState(
            phase = DailyPhase.MORNING_PREP,
            activity = BuddyActivity.MORNING_WASH_PREP,
            normalizedX = motion.x.coerceIn(0f, 1f),
            facingRight = motion.facingRight,
            animTimeSec = animTimeSec,
            activityProgress = progress,
            wearingPajamas = false,
            wearingHelmet = false,
            bikeParkedAtHome = true,
            keysHungOnHook = progress < 0.92f,
            lampOn = true,
            holdingCoffee = false,
            statusLabel = "HOME · MORNING PREP",
            isMoving = motion.isMoving,
            walkCyclePhase = motion.walkCyclePhase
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
        val bikeX = (BIKE_RIDE_X + 0.025f * sin(animTimeSec * 0.7f)).coerceIn(0.45f, 0.51f)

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
            statusLabel = "COMMUTE · ADV160",
            isMoving = false,
            walkCyclePhase = 0f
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
            val motion = if (packProgress < 0.65f) {
                WalkMotion(
                    x = DESK_X,
                    facingRight = true,
                    isMoving = false,
                    walkCyclePhase = 0f
                )
            } else {
                walkBetween(
                    fromX = DESK_X,
                    toX = OFFICE_DOOR_X,
                    rawFraction = (packProgress - 0.65f) / 0.35f,
                    stationaryFacingRight = true
                )
            }
            return BuddyRenderState(
                phase = DailyPhase.WORKING,
                activity = BuddyActivity.PACKING_UP_WORK,
                normalizedX = motion.x.coerceIn(0f, 1f),
                facingRight = motion.facingRight,
                animTimeSec = animTimeSec,
                activityProgress = packProgress,
                wearingPajamas = false,
                wearingHelmet = false,
                bikeParkedAtHome = false,
                keysHungOnHook = false,
                lampOn = false,
                holdingCoffee = false,
                statusLabel = "WORK · PACKING UP",
                isMoving = motion.isMoving,
                walkCyclePhase = motion.walkCyclePhase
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
                statusLabel = "WORK · TYPING",
                isMoving = false,
                walkCyclePhase = 0f
            )

            // Stretch sequence (walk to STRETCH_X, stretch on sunlit open floor, walk back to desk)
            roll < 0.62f -> when {
                secInBlock < 6f -> {
                    val motion = walkBetween(
                        fromX = DESK_X,
                        toX = STRETCH_X,
                        rawFraction = secInBlock / 6f,
                        stationaryFacingRight = true
                    )
                    workState(
                        activity = BuddyActivity.STRETCHING_AT_WORK,
                        normalizedX = motion.x,
                        facingRight = motion.facingRight,
                        animTimeSec = animTimeSec,
                        activityProgress = (secInBlock / 28f).coerceIn(0f, 1f),
                        holdingCoffee = false,
                        statusLabel = "WORK · STRETCHING",
                        isMoving = motion.isMoving,
                        walkCyclePhase = motion.walkCyclePhase
                    )
                }
                secInBlock < 28f -> workState(
                    activity = BuddyActivity.STRETCHING_AT_WORK,
                    normalizedX = STRETCH_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = (secInBlock / 28f).coerceIn(0f, 1f),
                    holdingCoffee = false,
                    statusLabel = "WORK · STRETCHING",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
                secInBlock < 34f -> {
                    val rawT = ((secInBlock - 28f) / 6f).coerceIn(0f, 1f)
                    val motion = walkBetween(
                        fromX = STRETCH_X,
                        toX = DESK_X,
                        rawFraction = rawT,
                        stationaryFacingRight = true
                    )
                    workState(
                        activity = BuddyActivity.WALKING_TO_DESK,
                        normalizedX = motion.x,
                        facingRight = motion.facingRight,
                        animTimeSec = animTimeSec,
                        activityProgress = smoothstep(rawT),
                        holdingCoffee = false,
                        statusLabel = "WORK · BACK TO DESK",
                        isMoving = motion.isMoving,
                        walkCyclePhase = motion.walkCyclePhase
                    )
                }
                else -> workState(
                    activity = BuddyActivity.TYPING_AT_DESK,
                    normalizedX = DESK_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = ((secInBlock - 34f) / (WORK_BLOCK_SECONDS - 34f)).coerceIn(0f, 1f),
                    holdingCoffee = false,
                    statusLabel = "WORK · TYPING",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
            }

            // Full coffee loop: WALKING_TO_COFFEE -> BREWING_COFFEE -> SIPPING_COFFEE -> WALKING_TO_DESK -> TYPING_AT_DESK
            else -> when {
                secInBlock < 16f -> {
                    val rawT = (secInBlock / 16f).coerceIn(0f, 1f)
                    val motion = walkBetween(
                        fromX = DESK_X,
                        toX = COFFEE_X,
                        rawFraction = rawT,
                        stationaryFacingRight = false
                    )
                    workState(
                        activity = BuddyActivity.WALKING_TO_COFFEE,
                        normalizedX = motion.x,
                        facingRight = motion.facingRight,
                        animTimeSec = animTimeSec,
                        activityProgress = smoothstep(rawT),
                        holdingCoffee = false,
                        statusLabel = "WORK · COFFEE WALK",
                        isMoving = motion.isMoving,
                        walkCyclePhase = motion.walkCyclePhase
                    )
                }
                secInBlock < 64f -> workState(
                    activity = BuddyActivity.BREWING_COFFEE,
                    normalizedX = COFFEE_X,
                    facingRight = false,
                    animTimeSec = animTimeSec,
                    activityProgress = ((secInBlock - 16f) / 48f).coerceIn(0f, 1f),
                    holdingCoffee = false,
                    statusLabel = "WORK · BREWING COFFEE",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
                secInBlock < 128f -> workState(
                    activity = BuddyActivity.SIPPING_COFFEE,
                    normalizedX = COFFEE_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = ((secInBlock - 64f) / 64f).coerceIn(0f, 1f),
                    holdingCoffee = true,
                    statusLabel = "WORK · SIPPING COFFEE",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
                secInBlock < 144f -> {
                    val rawT = ((secInBlock - 128f) / 16f).coerceIn(0f, 1f)
                    val motion = walkBetween(
                        fromX = COFFEE_X,
                        toX = DESK_X,
                        rawFraction = rawT,
                        stationaryFacingRight = true
                    )
                    workState(
                        activity = BuddyActivity.WALKING_TO_DESK,
                        normalizedX = motion.x,
                        facingRight = motion.facingRight,
                        animTimeSec = animTimeSec,
                        activityProgress = smoothstep(rawT),
                        holdingCoffee = true,
                        statusLabel = "WORK · BACK TO DESK",
                        isMoving = motion.isMoving,
                        walkCyclePhase = motion.walkCyclePhase
                    )
                }
                else -> workState(
                    activity = BuddyActivity.TYPING_AT_DESK,
                    normalizedX = DESK_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = ((secInBlock - 144f) / (WORK_BLOCK_SECONDS - 144f)).coerceIn(0f, 1f),
                    holdingCoffee = false,
                    statusLabel = "WORK · TYPING",
                    isMoving = false,
                    walkCyclePhase = 0f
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
        statusLabel: String,
        isMoving: Boolean = false,
        walkCyclePhase: Float = 0f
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
        statusLabel = statusLabel,
        isMoving = isMoving,
        walkCyclePhase = walkCyclePhase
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
                statusLabel = "BREAK · LUNCH",
                isMoving = false,
                walkCyclePhase = 0f
            )
        } else {
            val sippingPhase = progress < 0.45f
            BuddyRenderState(
                phase = DailyPhase.SCHEDULED_BREAK,
                activity = if (sippingPhase) BuddyActivity.SIPPING_COFFEE else BuddyActivity.BREAK_READING,
                normalizedX = BREAK_TABLE_X,
                facingRight = false,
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
                statusLabel = if (sippingPhase) "BREAK · COFFEE" else "BREAK · READING",
                isMoving = false,
                walkCyclePhase = 0f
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
        val bikeX = (BIKE_RIDE_X + 0.025f * sin(animTimeSec * 0.75f)).coerceIn(0.45f, 0.51f)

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
            statusLabel = "RIDE HOME · ADV160",
            isMoving = false,
            walkCyclePhase = 0f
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
                    statusLabel = "HOME · PARKING ADV160",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
            }

            // Act 2 (40%..70%): Walking cleanly from porch dismount X through front door to key hook
            progress < 0.70f -> {
                val actProgress = ((progress - 0.40f) / 0.30f).coerceIn(0f, 1f)
                val motion = walkBetween(
                    fromX = PORCH_BIKE_X,
                    toX = DOOR_KEY_HOOK_X,
                    rawFraction = actProgress,
                    stationaryFacingRight = true
                )
                BuddyRenderState(
                    phase = DailyPhase.ARRIVING_HOME,
                    activity = BuddyActivity.ENTERING_HOME_DOOR,
                    normalizedX = motion.x.coerceIn(0f, 1f),
                    facingRight = motion.facingRight,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = false,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = false,
                    lampOn = true,
                    holdingCoffee = false,
                    statusLabel = "HOME · ENTERING",
                    isMoving = motion.isMoving,
                    walkCyclePhase = motion.walkCyclePhase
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
                    statusLabel = "HOME · HANGING KEYS",
                    isMoving = false,
                    walkCyclePhase = 0f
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
        val defaultFacing = when (currentActivity) {
            BuddyActivity.COOKING_DINNER -> false
            BuddyActivity.WATERING_PLANT -> true
            BuddyActivity.READING_ON_COUCH -> true
            BuddyActivity.WATCHING_TV_GAMING -> true
            else -> true
        }

        val motion = if (secInBlock < HOME_WALK_TRANSITION_SECONDS && abs(targetX - prevX) >= WAYPOINT_EPSILON) {
            walkBetween(
                fromX = prevX,
                toX = targetX,
                rawFraction = secInBlock / HOME_WALK_TRANSITION_SECONDS,
                stationaryFacingRight = defaultFacing
            )
        } else {
            WalkMotion(
                x = targetX,
                facingRight = defaultFacing,
                isMoving = false,
                walkCyclePhase = 0f
            )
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
            normalizedX = motion.x.coerceIn(0f, 1f),
            facingRight = motion.facingRight,
            animTimeSec = animTimeSec,
            activityProgress = (secInBlock / HOME_BLOCK_SECONDS).coerceIn(0f, 1f),
            wearingPajamas = false,
            wearingHelmet = false,
            bikeParkedAtHome = true,
            keysHungOnHook = true,
            lampOn = true,
            holdingCoffee = false,
            statusLabel = "$prefix · $labelSuffix",
            isMoving = motion.isMoving,
            walkCyclePhase = motion.walkCyclePhase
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
                    statusLabel = "HOME · CHANGING CLOTHES",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
            }

            // Act 2 (40%..80%): Walking from wardrobe to bathroom sink, then brushing teeth in pajamas
            progress < 0.80f -> {
                val actProgress = ((progress - 0.40f) / 0.40f).coerceIn(0f, 1f)
                val motion = if (actProgress < 0.12f) {
                    walkBetween(
                        fromX = WARDROBE_X,
                        toX = BATHROOM_SINK_X,
                        rawFraction = actProgress / 0.12f,
                        stationaryFacingRight = false
                    )
                } else {
                    WalkMotion(
                        x = BATHROOM_SINK_X,
                        facingRight = false,
                        isMoving = false,
                        walkCyclePhase = 0f
                    )
                }
                BuddyRenderState(
                    phase = DailyPhase.PRE_BED_ROUTINE,
                    activity = BuddyActivity.BRUSHING_TEETH,
                    normalizedX = motion.x.coerceIn(0f, 1f),
                    facingRight = motion.facingRight,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = true,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = true,
                    lampOn = true,
                    holdingCoffee = false,
                    statusLabel = "HOME · BRUSHING TEETH",
                    isMoving = motion.isMoving,
                    walkCyclePhase = motion.walkCyclePhase
                )
            }

            // Act 3 (80%..100%): Walking smoothly to bed, stopping at BED_X, lamp clicks off at end
            else -> {
                val actProgress = ((progress - 0.80f) / 0.20f).coerceIn(0f, 1f)
                val motion = if (actProgress < 0.75f) {
                    walkBetween(
                        fromX = BATHROOM_SINK_X,
                        toX = BED_X,
                        rawFraction = actProgress / 0.75f,
                        stationaryFacingRight = false
                    )
                } else {
                    WalkMotion(
                        x = BED_X,
                        facingRight = false,
                        isMoving = false,
                        walkCyclePhase = 0f
                    )
                }
                BuddyRenderState(
                    phase = DailyPhase.PRE_BED_ROUTINE,
                    activity = BuddyActivity.GETTING_INTO_BED,
                    normalizedX = motion.x.coerceIn(0f, 1f),
                    facingRight = motion.facingRight,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = true,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = true,
                    lampOn = actProgress < 0.85f,
                    holdingCoffee = false,
                    statusLabel = "HOME · GETTING INTO BED",
                    isMoving = motion.isMoving,
                    walkCyclePhase = motion.walkCyclePhase
                )
            }
        }
    }

    private fun walkBetween(
        fromX: Float,
        toX: Float,
        rawFraction: Float,
        stationaryFacingRight: Boolean = (toX >= fromX)
    ): WalkMotion {
        val clamped = rawFraction.coerceIn(0f, 1f)
        if (abs(toX - fromX) < WAYPOINT_EPSILON || clamped >= 1f) {
            return WalkMotion(
                x = toX,
                facingRight = stationaryFacingRight,
                isMoving = false,
                walkCyclePhase = 0f
            )
        }
        val currentX = lerp(fromX, toX, smoothstep(clamped))
        return WalkMotion(
            x = currentX,
            facingRight = toX >= fromX,
            isMoving = true,
            walkCyclePhase = walkPhaseForDistance(fromX, currentX)
        )
    }

    private fun walkPhaseForDistance(fromX: Float, currentX: Float): Float =
        abs(currentX - fromX) * WORLD_WIDTH_U / WALK_STRIDE_U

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
        // Office waypoints (shared with LivingDioramaCanvas v2 floor-anchored layout)
        const val COFFEE_X = 0.215f
        const val DESK_X = 0.345f
        const val STRETCH_X = 0.595f
        const val BREAK_TABLE_X = 0.765f
        const val OFFICE_DOOR_X = 0.905f

        // Commute road waypoint
        const val BIKE_RIDE_X = 0.48f

        // Home / Apartment waypoints (shared with LivingDioramaCanvas v2 floor-anchored layout)
        const val PORCH_BIKE_X = 0.182f
        const val DOOR_KEY_HOOK_X = 0.282f
        const val KITCHEN_STOVE_X = 0.395f
        const val COUCH_TV_X = 0.490f
        const val PLANT_X = 0.640f
        const val WARDROBE_X = 0.744f
        const val BATHROOM_SINK_X = 0.819f
        const val BED_X = 0.908f

        // Distance-coupled walk-cycle geometry (248u room span, 11u per full 2-step stride)
        const val WORLD_WIDTH_U = 248f
        const val WALK_STRIDE_U = 11f
        private const val WAYPOINT_EPSILON = 1e-4f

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
