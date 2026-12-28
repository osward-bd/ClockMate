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
            DailyPhase.HOME_EVENING -> evaluateHomeEvening(dateTime, schedule, animTimeSec)
            DailyPhase.WEEKEND_HOME -> evaluateWeekendHome(dateTime, animTimeSec)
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

        val stoveStartSec = durationSec * 0.45f
        val doorStartSec = durationSec * 0.85f

        val motion = when {
            elapsedSec < stoveStartSec -> WalkMotion(
                x = BATHROOM_SINK_X,
                facingRight = false,
                isMoving = false,
                walkCyclePhase = 0f
            )
            elapsedSec < doorStartSec -> walkForElapsedSec(
                fromX = BATHROOM_SINK_X,
                toX = KITCHEN_STOVE_X,
                elapsedSec = elapsedSec - stoveStartSec,
                stationaryFacingRight = false
            )
            else -> walkForElapsedSec(
                fromX = KITCHEN_STOVE_X,
                toX = DOOR_KEY_HOOK_X,
                elapsedSec = elapsedSec - doorStartSec,
                stationaryFacingRight = true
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

        return when {
            // 0..40s: Brisk walk from front door key hook out to parked ADV 160 on porch
            elapsedSec < MORNING_LEAVE_TO_BIKE_SECONDS -> {
                val actProgress = (elapsedSec / MORNING_LEAVE_TO_BIKE_SECONDS).coerceIn(0f, 1f)
                val motion = walkForElapsedSec(
                    fromX = DOOR_KEY_HOOK_X,
                    toX = PORCH_BIKE_X,
                    elapsedSec = elapsedSec,
                    stationaryFacingRight = false
                )
                BuddyRenderState(
                    phase = DailyPhase.COMMUTING_TO_WORK,
                    activity = BuddyActivity.LEAVING_HOME_TO_BIKE,
                    normalizedX = motion.x.coerceIn(0f, 1f),
                    facingRight = motion.facingRight,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = false,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = false,
                    lampOn = false,
                    holdingCoffee = false,
                    statusLabel = "HOME · LEAVING FOR WORK",
                    isMoving = motion.isMoving,
                    walkCyclePhase = motion.walkCyclePhase
                )
            }

            // 40..90s: Helmet on at 0.35f, mounts ADV 160 & rolls smoothly out of porch at >= 0.65f
            elapsedSec < MORNING_MOUNT_BIKE_END_SECONDS -> {
                val mountDuration = MORNING_MOUNT_BIKE_END_SECONDS - MORNING_LEAVE_TO_BIKE_SECONDS
                val actProgress = ((elapsedSec - MORNING_LEAVE_TO_BIKE_SECONDS) / mountDuration)
                    .coerceIn(0f, 1f)
                BuddyRenderState(
                    phase = DailyPhase.COMMUTING_TO_WORK,
                    activity = BuddyActivity.MOUNTING_ADV160_HOME,
                    normalizedX = PORCH_BIKE_X,
                    facingRight = false,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = false,
                    wearingHelmet = actProgress >= 0.35f,
                    bikeParkedAtHome = actProgress < 0.65f,
                    keysHungOnHook = false,
                    lampOn = false,
                    holdingCoffee = false,
                    statusLabel = "COMMUTE · MOUNTING ADV160",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
            }

            // >= 90s: Open road commute on Honda ADV 160
            else -> {
                val rideDurationSec = (commuteMin * 60f - MORNING_MOUNT_BIKE_END_SECONDS).coerceAtLeast(1f)
                val progress = ((elapsedSec - MORNING_MOUNT_BIKE_END_SECONDS) / rideDurationSec)
                    .coerceIn(0f, 1f)
                val bikeX = (BIKE_RIDE_X + 0.025f * sin(animTimeSec * 0.7f)).coerceIn(0.45f, 0.51f)
                BuddyRenderState(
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
        }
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

        // Final 2 minutes before goHomeTime -> 0..60s packing up at desk, 60..120s brisk walk out to bike
        if (secUntilGoHome > 0f && secUntilGoHome <= PACKING_UP_SECONDS) {
            val elapsedPackSec = (PACKING_UP_SECONDS - secUntilGoHome).coerceIn(0f, PACKING_UP_SECONDS)
            return if (elapsedPackSec < PACKING_AT_DESK_SECONDS) {
                workState(
                    activity = BuddyActivity.PACKING_UP_WORK,
                    normalizedX = DESK_X,
                    facingRight = true,
                    animTimeSec = animTimeSec,
                    activityProgress = (elapsedPackSec / PACKING_AT_DESK_SECONDS).coerceIn(0f, 1f),
                    holdingCoffee = false,
                    statusLabel = "WORK · PACKING UP",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
            } else {
                val leaveSec = elapsedPackSec - PACKING_AT_DESK_SECONDS
                val leaveDuration = PACKING_UP_SECONDS - PACKING_AT_DESK_SECONDS
                val motion = walkForElapsedSec(
                    fromX = DESK_X,
                    toX = OFFICE_DOOR_X,
                    elapsedSec = leaveSec,
                    stationaryFacingRight = true
                )
                workState(
                    activity = BuddyActivity.LEAVING_OFFICE_TO_BIKE,
                    normalizedX = motion.x,
                    facingRight = motion.facingRight,
                    animTimeSec = animTimeSec,
                    activityProgress = (leaveSec / leaveDuration).coerceIn(0f, 1f),
                    holdingCoffee = false,
                    statusLabel = "WORK · LEAVING OFFICE",
                    isMoving = motion.isMoving,
                    walkCyclePhase = motion.walkCyclePhase
                )
            }
        }

        // First 2 minutes after workStart: ADV 160 parks outside office -> enters door -> walks to desk -> types
        val secSinceWorkStart = DailyScheduleResolver.elapsedSecondsSince(
            dateTime = dateTime,
            startMinuteOfDay = schedule.workStart.totalMinutes
        )
        if (secSinceWorkStart < OFFICE_ARRIVAL_SECONDS) {
            return when {
                // 0..45s: ADV 160 rolls in & parks outside office exit; helmet comes off at 0.6f
                secSinceWorkStart < OFFICE_PARK_END_SECONDS -> {
                    val actProgress = (secSinceWorkStart / OFFICE_PARK_END_SECONDS).coerceIn(0f, 1f)
                    workState(
                        activity = BuddyActivity.ARRIVING_OFFICE_PARK,
                        normalizedX = OFFICE_DOOR_X,
                        facingRight = false,
                        animTimeSec = animTimeSec,
                        activityProgress = actProgress,
                        holdingCoffee = false,
                        statusLabel = "WORK · PARKING ADV160",
                        wearingHelmet = actProgress < 0.60f,
                        isMoving = false,
                        walkCyclePhase = 0f
                    )
                }

                // 45..80s: Enters through office door toward entryway
                secSinceWorkStart < OFFICE_ENTER_END_SECONDS -> {
                    val enterSec = secSinceWorkStart - OFFICE_PARK_END_SECONDS
                    val enterDuration = OFFICE_ENTER_END_SECONDS - OFFICE_PARK_END_SECONDS
                    val motion = walkForElapsedSec(
                        fromX = OFFICE_DOOR_X,
                        toX = OFFICE_ENTRY_X,
                        elapsedSec = enterSec,
                        stationaryFacingRight = false
                    )
                    workState(
                        activity = BuddyActivity.ENTERING_OFFICE_DOOR,
                        normalizedX = motion.x,
                        facingRight = motion.facingRight,
                        animTimeSec = animTimeSec,
                        activityProgress = (enterSec / enterDuration).coerceIn(0f, 1f),
                        holdingCoffee = false,
                        statusLabel = "WORK · ENTERING OFFICE",
                        isMoving = motion.isMoving,
                        walkCyclePhase = motion.walkCyclePhase
                    )
                }

                // 80..120s: Brisk WALKING_TO_DESK -> TYPING_AT_DESK
                else -> {
                    val toDeskSec = secSinceWorkStart - OFFICE_ENTER_END_SECONDS
                    val remainingWindow = OFFICE_ARRIVAL_SECONDS - OFFICE_ENTER_END_SECONDS
                    val walkSec = walkDurationSec(OFFICE_ENTRY_X, DESK_X)
                    if (toDeskSec < walkSec) {
                        val rawT = (toDeskSec / walkSec).coerceIn(0f, 1f)
                        val motion = walkBetween(
                            fromX = OFFICE_ENTRY_X,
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
                            statusLabel = "WORK · WALKING TO DESK",
                            isMoving = motion.isMoving,
                            walkCyclePhase = motion.walkCyclePhase
                        )
                    } else {
                        val typingDuration = (remainingWindow - walkSec).coerceAtLeast(1f)
                        workState(
                            activity = BuddyActivity.TYPING_AT_DESK,
                            normalizedX = DESK_X,
                            facingRight = true,
                            animTimeSec = animTimeSec,
                            activityProgress = ((toDeskSec - walkSec) / typingDuration).coerceIn(0f, 1f),
                            holdingCoffee = false,
                            statusLabel = "WORK · TYPING",
                            isMoving = false,
                            walkCyclePhase = 0f
                        )
                    }
                }
            }
        }

        // Deterministic 4-minute organic work blocks (typing majority, brisk stretches & coffee loops)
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

            // Stretch sequence (brisk walk to STRETCH_X, stretch on sunlit open floor, brisk walk back to desk)
            roll < 0.62f -> {
                val walkOutSec = walkDurationSec(DESK_X, STRETCH_X)
                val stretchHoldEndSec = walkOutSec + 22f
                val walkBackSec = walkDurationSec(STRETCH_X, DESK_X)
                val stretchDoneSec = stretchHoldEndSec + walkBackSec

                when {
                    secInBlock < walkOutSec -> {
                        val motion = walkBetween(
                            fromX = DESK_X,
                            toX = STRETCH_X,
                            rawFraction = secInBlock / walkOutSec,
                            stationaryFacingRight = true
                        )
                        workState(
                            activity = BuddyActivity.STRETCHING_AT_WORK,
                            normalizedX = motion.x,
                            facingRight = motion.facingRight,
                            animTimeSec = animTimeSec,
                            activityProgress = (secInBlock / stretchHoldEndSec).coerceIn(0f, 1f),
                            holdingCoffee = false,
                            statusLabel = "WORK · STRETCHING",
                            isMoving = motion.isMoving,
                            walkCyclePhase = motion.walkCyclePhase
                        )
                    }
                    secInBlock < stretchHoldEndSec -> workState(
                        activity = BuddyActivity.STRETCHING_AT_WORK,
                        normalizedX = STRETCH_X,
                        facingRight = true,
                        animTimeSec = animTimeSec,
                        activityProgress = (secInBlock / stretchHoldEndSec).coerceIn(0f, 1f),
                        holdingCoffee = false,
                        statusLabel = "WORK · STRETCHING",
                        isMoving = false,
                        walkCyclePhase = 0f
                    )
                    secInBlock < stretchDoneSec -> {
                        val rawT = ((secInBlock - stretchHoldEndSec) / walkBackSec).coerceIn(0f, 1f)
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
                        activityProgress = ((secInBlock - stretchDoneSec) / (WORK_BLOCK_SECONDS - stretchDoneSec))
                            .coerceIn(0f, 1f),
                        holdingCoffee = false,
                        statusLabel = "WORK · TYPING",
                        isMoving = false,
                        walkCyclePhase = 0f
                    )
                }
            }

            // Full coffee loop: brisk WALKING_TO_COFFEE -> BREWING_COFFEE -> SIPPING_COFFEE -> brisk WALKING_TO_DESK -> TYPING_AT_DESK
            else -> {
                val walkOutSec = walkDurationSec(DESK_X, COFFEE_X)
                val brewEndSec = walkOutSec + 45f
                val sipEndSec = brewEndSec + 60f
                val walkBackSec = walkDurationSec(COFFEE_X, DESK_X)
                val coffeeDoneSec = sipEndSec + walkBackSec

                when {
                    secInBlock < walkOutSec -> {
                        val rawT = (secInBlock / walkOutSec).coerceIn(0f, 1f)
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
                    secInBlock < brewEndSec -> workState(
                        activity = BuddyActivity.BREWING_COFFEE,
                        normalizedX = COFFEE_X,
                        facingRight = false,
                        animTimeSec = animTimeSec,
                        activityProgress = ((secInBlock - walkOutSec) / 45f).coerceIn(0f, 1f),
                        holdingCoffee = false,
                        statusLabel = "WORK · BREWING COFFEE",
                        isMoving = false,
                        walkCyclePhase = 0f
                    )
                    secInBlock < sipEndSec -> workState(
                        activity = BuddyActivity.SIPPING_COFFEE,
                        normalizedX = COFFEE_X,
                        facingRight = true,
                        animTimeSec = animTimeSec,
                        activityProgress = ((secInBlock - brewEndSec) / 60f).coerceIn(0f, 1f),
                        holdingCoffee = true,
                        statusLabel = "WORK · SIPPING COFFEE",
                        isMoving = false,
                        walkCyclePhase = 0f
                    )
                    secInBlock < coffeeDoneSec -> {
                        val rawT = ((secInBlock - sipEndSec) / walkBackSec).coerceIn(0f, 1f)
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
                        activityProgress = ((secInBlock - coffeeDoneSec) / (WORK_BLOCK_SECONDS - coffeeDoneSec))
                            .coerceIn(0f, 1f),
                        holdingCoffee = false,
                        statusLabel = "WORK · TYPING",
                        isMoving = false,
                        walkCyclePhase = 0f
                    )
                }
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
        wearingHelmet: Boolean = false,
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
        wearingHelmet = wearingHelmet,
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
        val totalRideSec = rideMinutes * 60f
        val elapsedSec = DailyScheduleResolver.elapsedSecondsSince(
            dateTime = dateTime,
            startMinuteOfDay = schedule.goHomeTime.totalMinutes
        )

        // First 60s: Helmet on at 0.35f, mounts parked ADV 160 outside office & pulls out onto the road
        if (elapsedSec < EVENING_MOUNT_BIKE_SECONDS) {
            val actProgress = (elapsedSec / EVENING_MOUNT_BIKE_SECONDS).coerceIn(0f, 1f)
            return BuddyRenderState(
                phase = DailyPhase.MOTORCYCLE_COMMUTE_HOME,
                activity = BuddyActivity.MOUNTING_ADV160_OFFICE,
                normalizedX = OFFICE_DOOR_X,
                facingRight = true,
                animTimeSec = animTimeSec,
                activityProgress = actProgress,
                wearingPajamas = false,
                wearingHelmet = actProgress >= 0.35f,
                bikeParkedAtHome = false,
                keysHungOnHook = false,
                lampOn = false,
                holdingCoffee = false,
                statusLabel = "RIDE HOME · MOUNTING ADV160",
                isMoving = false,
                walkCyclePhase = 0f
            )
        }

        val remainingRideSec = (totalRideSec - EVENING_MOUNT_BIKE_SECONDS).coerceAtLeast(1f)
        val progress = ((elapsedSec - EVENING_MOUNT_BIKE_SECONDS) / remainingRideSec).coerceIn(0f, 1f)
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
        val totalSec = arrivingMin * 60f
        val arrivingStartMin = DailyScheduleResolver.normalizeMinutes(
            schedule.goHomeTime.totalMinutes + ridingHomeMin
        )
        val elapsedSec = DailyScheduleResolver.elapsedSecondsSince(dateTime, arrivingStartMin)
        val progress = (elapsedSec / totalSec).coerceIn(0f, 1f)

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

            // Act 2 (40%..70%): Brisk walk from porch dismount X through front door to key hook
            progress < 0.70f -> {
                val actProgress = ((progress - 0.40f) / 0.30f).coerceIn(0f, 1f)
                val actElapsedSec = elapsedSec - totalSec * 0.40f
                val motion = walkForElapsedSec(
                    fromX = PORCH_BIKE_X,
                    toX = DOOR_KEY_HOOK_X,
                    elapsedSec = actElapsedSec,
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

    private fun evaluateHomeEvening(
        dateTime: LocalDateTime,
        schedule: DailySchedule,
        animTimeSec: Float
    ): BuddyRenderState {
        val homeEveningStartMin = DailyScheduleResolver.normalizeMinutes(
            schedule.goHomeTime.totalMinutes + DailyScheduleResolver.effectiveCommuteMinutes(schedule)
        )
        val secSinceHomeEveningStart = DailyScheduleResolver.elapsedSecondsSince(
            dateTime = dateTime,
            startMinuteOfDay = homeEveningStartMin
        )
        val minutesSinceHomeEveningStart = secSinceHomeEveningStart / 60f

        return when {
            // 0..9 min (< 10 min): Cook dinner ONCE, walking briskly from DOOR_KEY_HOOK_X to KITCHEN_STOVE_X
            minutesSinceHomeEveningStart < EVENING_COOK_MINUTES -> {
                val motion = walkForElapsedSec(
                    fromX = DOOR_KEY_HOOK_X,
                    toX = KITCHEN_STOVE_X,
                    elapsedSec = secSinceHomeEveningStart,
                    stationaryFacingRight = false
                )
                homeState(
                    phase = DailyPhase.HOME_EVENING,
                    activity = BuddyActivity.COOKING_DINNER,
                    motion = motion,
                    animTimeSec = animTimeSec,
                    activityProgress = (secSinceHomeEveningStart / (EVENING_COOK_MINUTES * 60f)).coerceIn(0f, 1f),
                    statusLabel = "HOME · COOKING DINNER"
                )
            }

            // 10..19 min (10..<20 min): Eat dinner ONCE at COUCH_TV_X / coffee table
            minutesSinceHomeEveningStart < EVENING_DINNER_END_MINUTES -> {
                val eatElapsedSec = secSinceHomeEveningStart - EVENING_COOK_MINUTES * 60f
                val eatDurationSec = (EVENING_DINNER_END_MINUTES - EVENING_COOK_MINUTES) * 60f
                val motion = walkForElapsedSec(
                    fromX = KITCHEN_STOVE_X,
                    toX = COUCH_TV_X,
                    elapsedSec = eatElapsedSec,
                    stationaryFacingRight = true
                )
                homeState(
                    phase = DailyPhase.HOME_EVENING,
                    activity = BuddyActivity.EATING_DINNER,
                    motion = motion,
                    animTimeSec = animTimeSec,
                    activityProgress = (eatElapsedSec / eatDurationSec).coerceIn(0f, 1f),
                    statusLabel = "HOME · EATING DINNER"
                )
            }

            // >= 20 min: NEVER cook or eat again! Water plant at most ONCE (20..24 min), then strictly relax on couch
            else -> {
                val relaxElapsedSec = secSinceHomeEveningStart - EVENING_DINNER_END_MINUTES * 60f
                val relaxBlockIndex = (relaxElapsedSec / HOME_BLOCK_SECONDS).toInt()
                val secInBlock = relaxElapsedSec - relaxBlockIndex * HOME_BLOCK_SECONDS

                val currentActivity = if (relaxBlockIndex == 0) {
                    BuddyActivity.WATERING_PLANT
                } else {
                    pickEveningRelaxActivity(dateTime.dayOfYear, relaxBlockIndex)
                }
                val prevX = when (relaxBlockIndex) {
                    0 -> COUCH_TV_X
                    1 -> PLANT_X
                    else -> COUCH_TV_X
                }
                val targetX = homeWaypointFor(currentActivity)
                val motion = walkForElapsedSec(
                    fromX = prevX,
                    toX = targetX,
                    elapsedSec = secInBlock,
                    stationaryFacingRight = true
                )
                homeState(
                    phase = DailyPhase.HOME_EVENING,
                    activity = currentActivity,
                    motion = motion,
                    animTimeSec = animTimeSec,
                    activityProgress = (secInBlock / HOME_BLOCK_SECONDS).coerceIn(0f, 1f),
                    statusLabel = homeStatusLabel("HOME", currentActivity)
                )
            }
        }
    }

    private fun evaluateWeekendHome(
        dateTime: LocalDateTime,
        animTimeSec: Float
    ): BuddyRenderState {
        val secOfDay = DailyScheduleResolver.secondOfDay(dateTime)

        // Lunch ONCE: 12:00..12:10 cook, 12:10..12:20 eat
        if (secOfDay >= WEEKEND_LUNCH_START_SEC && secOfDay < WEEKEND_LUNCH_COOK_END_SEC) {
            val prevBlock = ((WEEKEND_LUNCH_START_SEC / HOME_BLOCK_SECONDS).toInt() - 1).coerceAtLeast(0)
            val prevX = homeWaypointFor(weekendRelaxActivityForBlock(dateTime.dayOfYear, prevBlock))
            val elapsed = secOfDay - WEEKEND_LUNCH_START_SEC
            val motion = walkForElapsedSec(prevX, KITCHEN_STOVE_X, elapsed, stationaryFacingRight = false)
            return homeState(
                phase = DailyPhase.WEEKEND_HOME,
                activity = BuddyActivity.COOKING_DINNER,
                motion = motion,
                animTimeSec = animTimeSec,
                activityProgress = (elapsed / MEAL_STEP_SECONDS).coerceIn(0f, 1f),
                statusLabel = "WEEKEND · COOKING LUNCH"
            )
        }
        if (secOfDay >= WEEKEND_LUNCH_COOK_END_SEC && secOfDay < WEEKEND_LUNCH_END_SEC) {
            val elapsed = secOfDay - WEEKEND_LUNCH_COOK_END_SEC
            val motion = walkForElapsedSec(KITCHEN_STOVE_X, COUCH_TV_X, elapsed, stationaryFacingRight = true)
            return homeState(
                phase = DailyPhase.WEEKEND_HOME,
                activity = BuddyActivity.EATING_DINNER,
                motion = motion,
                animTimeSec = animTimeSec,
                activityProgress = (elapsed / MEAL_STEP_SECONDS).coerceIn(0f, 1f),
                statusLabel = "WEEKEND · EATING LUNCH"
            )
        }

        // Dinner ONCE: 18:00..18:10 cook, 18:10..18:20 eat
        if (secOfDay >= WEEKEND_DINNER_START_SEC && secOfDay < WEEKEND_DINNER_COOK_END_SEC) {
            val prevBlock = ((WEEKEND_DINNER_START_SEC / HOME_BLOCK_SECONDS).toInt() - 1).coerceAtLeast(0)
            val prevX = homeWaypointFor(weekendRelaxActivityForBlock(dateTime.dayOfYear, prevBlock))
            val elapsed = secOfDay - WEEKEND_DINNER_START_SEC
            val motion = walkForElapsedSec(prevX, KITCHEN_STOVE_X, elapsed, stationaryFacingRight = false)
            return homeState(
                phase = DailyPhase.WEEKEND_HOME,
                activity = BuddyActivity.COOKING_DINNER,
                motion = motion,
                animTimeSec = animTimeSec,
                activityProgress = (elapsed / MEAL_STEP_SECONDS).coerceIn(0f, 1f),
                statusLabel = "WEEKEND · COOKING DINNER"
            )
        }
        if (secOfDay >= WEEKEND_DINNER_COOK_END_SEC && secOfDay < WEEKEND_DINNER_END_SEC) {
            val elapsed = secOfDay - WEEKEND_DINNER_COOK_END_SEC
            val motion = walkForElapsedSec(KITCHEN_STOVE_X, COUCH_TV_X, elapsed, stationaryFacingRight = true)
            return homeState(
                phase = DailyPhase.WEEKEND_HOME,
                activity = BuddyActivity.EATING_DINNER,
                motion = motion,
                animTimeSec = animTimeSec,
                activityProgress = (elapsed / MEAL_STEP_SECONDS).coerceIn(0f, 1f),
                statusLabel = "WEEKEND · EATING DINNER"
            )
        }

        // All other weekend blocks: strictly relaxing (never cooking or eating!)
        val blockIndex = (secOfDay / HOME_BLOCK_SECONDS).toInt()
        val secInBlock = secOfDay - blockIndex * HOME_BLOCK_SECONDS
        val currentActivity = weekendRelaxActivityForBlock(dateTime.dayOfYear, blockIndex)
        val prevX = when {
            blockIndex == (WEEKEND_LUNCH_END_SEC / HOME_BLOCK_SECONDS).toInt() ||
                blockIndex == (WEEKEND_DINNER_END_SEC / HOME_BLOCK_SECONDS).toInt() -> COUCH_TV_X
            else -> homeWaypointFor(weekendRelaxActivityForBlock(dateTime.dayOfYear, blockIndex - 1))
        }
        val targetX = homeWaypointFor(currentActivity)
        val motion = walkForElapsedSec(
            fromX = prevX,
            toX = targetX,
            elapsedSec = secInBlock,
            stationaryFacingRight = true
        )

        return homeState(
            phase = DailyPhase.WEEKEND_HOME,
            activity = currentActivity,
            motion = motion,
            animTimeSec = animTimeSec,
            activityProgress = (secInBlock / HOME_BLOCK_SECONDS).coerceIn(0f, 1f),
            statusLabel = homeStatusLabel("WEEKEND", currentActivity)
        )
    }

    private fun homeState(
        phase: DailyPhase,
        activity: BuddyActivity,
        motion: WalkMotion,
        animTimeSec: Float,
        activityProgress: Float,
        statusLabel: String
    ): BuddyRenderState = BuddyRenderState(
        phase = phase,
        activity = activity,
        normalizedX = motion.x.coerceIn(0f, 1f),
        facingRight = motion.facingRight,
        animTimeSec = animTimeSec,
        activityProgress = activityProgress.coerceIn(0f, 1f),
        wearingPajamas = false,
        wearingHelmet = false,
        bikeParkedAtHome = true,
        keysHungOnHook = true,
        lampOn = true,
        holdingCoffee = false,
        statusLabel = statusLabel,
        isMoving = motion.isMoving,
        walkCyclePhase = motion.walkCyclePhase
    )

    private fun homeStatusLabel(prefix: String, activity: BuddyActivity): String {
        val suffix = when (activity) {
            BuddyActivity.COOKING_DINNER -> "COOKING"
            BuddyActivity.EATING_DINNER -> "EATING DINNER"
            BuddyActivity.READING_ON_COUCH -> "READING"
            BuddyActivity.WATCHING_TV_GAMING -> "TV & GAMING"
            BuddyActivity.WATERING_PLANT -> "WATERING PLANT"
            else -> "RELAXING"
        }
        return "$prefix · $suffix"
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
            // Act 1 (0..35%): Brisk walk to WARDROBE_X, swaps into pajamas at midpoint
            progress < 0.35f -> {
                val actProgress = (progress / 0.35f).coerceIn(0f, 1f)
                val motion = walkForElapsedSec(
                    fromX = COUCH_TV_X,
                    toX = WARDROBE_X,
                    elapsedSec = elapsedSec,
                    stationaryFacingRight = true
                )
                BuddyRenderState(
                    phase = DailyPhase.PRE_BED_ROUTINE,
                    activity = BuddyActivity.CHANGING_CLOTHES,
                    normalizedX = motion.x.coerceIn(0f, 1f),
                    facingRight = motion.facingRight,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = actProgress >= 0.50f,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = true,
                    lampOn = true,
                    holdingCoffee = false,
                    statusLabel = "HOME · CHANGING CLOTHES",
                    isMoving = motion.isMoving,
                    walkCyclePhase = motion.walkCyclePhase
                )
            }

            // Act 2 (35..70%): Brisk walk from WARDROBE_X to BATHROOM_SINK_X, then brushing teeth in pajamas
            progress < 0.70f -> {
                val actProgress = ((progress - 0.35f) / 0.35f).coerceIn(0f, 1f)
                val actElapsedSec = elapsedSec - totalSec * 0.35f
                val motion = walkForElapsedSec(
                    fromX = WARDROBE_X,
                    toX = BATHROOM_SINK_X,
                    elapsedSec = actElapsedSec,
                    stationaryFacingRight = false
                )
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

            // Act 3 (70..82%): Brisk walk from BATHROOM_SINK_X to BED_X
            progress < 0.82f -> {
                val actProgress = ((progress - 0.70f) / 0.12f).coerceIn(0f, 1f)
                val actElapsedSec = elapsedSec - totalSec * 0.70f
                val motion = walkForElapsedSec(
                    fromX = BATHROOM_SINK_X,
                    toX = BED_X,
                    elapsedSec = actElapsedSec,
                    stationaryFacingRight = false
                )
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
                    lampOn = true,
                    holdingCoffee = false,
                    statusLabel = "HOME · GETTING INTO BED",
                    isMoving = motion.isMoving,
                    walkCyclePhase = motion.walkCyclePhase
                )
            }

            // Act 4 (82..90%): Reaching over to nightstand lamp at BED_X; lamp clicks off at >= 0.55f
            progress < 0.90f -> {
                val actProgress = ((progress - 0.82f) / 0.08f).coerceIn(0f, 1f)
                BuddyRenderState(
                    phase = DailyPhase.PRE_BED_ROUTINE,
                    activity = BuddyActivity.TURNING_OFF_LAMP,
                    normalizedX = BED_X,
                    facingRight = false,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = true,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = true,
                    lampOn = actProgress < 0.55f,
                    holdingCoffee = false,
                    statusLabel = "HOME · TURNING OFF LAMP",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
            }

            // Act 5 (90..100%): Climbing onto mattress & pulling quilted blanket up (0f..1f) into SLEEPING_IN_BED
            else -> {
                val actProgress = ((progress - 0.90f) / 0.10f).coerceIn(0f, 1f)
                BuddyRenderState(
                    phase = DailyPhase.PRE_BED_ROUTINE,
                    activity = BuddyActivity.CLIMBING_INTO_BED,
                    normalizedX = BED_X,
                    facingRight = false,
                    animTimeSec = animTimeSec,
                    activityProgress = actProgress,
                    wearingPajamas = true,
                    wearingHelmet = false,
                    bikeParkedAtHome = true,
                    keysHungOnHook = true,
                    lampOn = false,
                    holdingCoffee = false,
                    statusLabel = "HOME · CLIMBING INTO BED",
                    isMoving = false,
                    walkCyclePhase = 0f
                )
            }
        }
    }

    private fun walkForElapsedSec(
        fromX: Float,
        toX: Float,
        elapsedSec: Float,
        stationaryFacingRight: Boolean = (toX >= fromX)
    ): WalkMotion {
        if (abs(toX - fromX) < WAYPOINT_EPSILON) {
            return WalkMotion(
                x = toX,
                facingRight = stationaryFacingRight,
                isMoving = false,
                walkCyclePhase = 0f
            )
        }
        val duration = walkDurationSec(fromX, toX)
        return walkBetween(
            fromX = fromX,
            toX = toX,
            rawFraction = (elapsedSec / duration).coerceIn(0f, 1f),
            stationaryFacingRight = stationaryFacingRight
        )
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

    private fun pickEveningRelaxActivity(dayOfYear: Int, blockIndex: Int): BuddyActivity {
        val roll = seededUnitFloat(dayOfYear, blockIndex, HOME_SEED_SALT)
        return if (roll < 0.50f) {
            BuddyActivity.READING_ON_COUCH
        } else {
            BuddyActivity.WATCHING_TV_GAMING
        }
    }

    private fun weekendRelaxActivityForBlock(dayOfYear: Int, blockIndex: Int): BuddyActivity {
        if (blockIndex == WEEKEND_WATER_PLANT_BLOCK) {
            return BuddyActivity.WATERING_PLANT
        }
        return pickEveningRelaxActivity(dayOfYear, blockIndex)
    }

    private fun homeWaypointFor(activity: BuddyActivity): Float = when (activity) {
        BuddyActivity.COOKING_DINNER -> KITCHEN_STOVE_X
        BuddyActivity.EATING_DINNER -> COUCH_TV_X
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
        private const val OFFICE_ENTRY_X = 0.785f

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

        // Distance-coupled brisk walk-cycle geometry (248u room span, ~26u/sec, 15.5u per 2-step stride)
        const val WORLD_WIDTH_U = 248f
        const val WALK_SPEED_U_PER_SEC = 26f
        const val WALK_STRIDE_U = 15.5f
        private const val MIN_WALK_DURATION_SEC = 1.2f
        private const val MAX_WALK_DURATION_SEC = 5.2f
        private const val WAYPOINT_EPSILON = 1e-4f

        // Scene-to-scene transition windows
        private const val MORNING_LEAVE_TO_BIKE_SECONDS = 40f
        private const val MORNING_MOUNT_BIKE_END_SECONDS = 90f
        private const val OFFICE_PARK_END_SECONDS = 45f
        private const val OFFICE_ENTER_END_SECONDS = 80f
        private const val OFFICE_ARRIVAL_SECONDS = 120f
        private const val PACKING_AT_DESK_SECONDS = 60f
        private const val PACKING_UP_SECONDS = 120f
        private const val EVENING_MOUNT_BIKE_SECONDS = 60f

        // Home evening once-per-evening dinner schedule
        private const val EVENING_COOK_MINUTES = 10f
        private const val EVENING_DINNER_END_MINUTES = 20f

        // Weekend once-per-meal windows (12:00..12:20 lunch, 18:00..18:20 dinner, 09:00..09:05 plant)
        private const val MEAL_STEP_SECONDS = 600f
        private const val WEEKEND_LUNCH_START_SEC = 12f * 3600f
        private const val WEEKEND_LUNCH_COOK_END_SEC = WEEKEND_LUNCH_START_SEC + MEAL_STEP_SECONDS
        private const val WEEKEND_LUNCH_END_SEC = WEEKEND_LUNCH_COOK_END_SEC + MEAL_STEP_SECONDS
        private const val WEEKEND_DINNER_START_SEC = 18f * 3600f
        private const val WEEKEND_DINNER_COOK_END_SEC = WEEKEND_DINNER_START_SEC + MEAL_STEP_SECONDS
        private const val WEEKEND_DINNER_END_SEC = WEEKEND_DINNER_COOK_END_SEC + MEAL_STEP_SECONDS
        private const val WEEKEND_WATER_PLANT_BLOCK = 108 // 09:00..09:05

        private const val WORK_BLOCK_SECONDS = 240f
        private const val HOME_BLOCK_SECONDS = 300f
        private const val WORK_SEED_SALT = 101
        private const val HOME_SEED_SALT = 202

        fun walkDurationSec(fromX: Float, toX: Float): Float =
            (abs(toX - fromX) * WORLD_WIDTH_U / WALK_SPEED_U_PER_SEC)
                .coerceIn(MIN_WALK_DURATION_SEC, MAX_WALK_DURATION_SEC)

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
