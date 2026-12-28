package com.clockmate.app.clock

enum class MechanicAction {
    HIDDEN,
    WALKING_IN,
    CLIMBING_LADDER,
    DISASSEMBLING,
    CARRYING_OLD_BAR,
    FETCHING_NEW_BAR,
    ASSEMBLING,
    ALARM_BANGING,
    ALARM_SNOOZE_LEAN,
    CELEBRATING,
    WALKING_OUT
}

data class MechanicActorState(
    val isHelper: Boolean,
    val action: MechanicAction,
    val targetDigitIndex: Int, // 0..3
    val normalizedX: Float,    // 0f..1f across the 4-digit clock width
    val climbProgress: Float,  // 0f (floor) .. 1f (at digit height)
    val ladderVisible: Boolean,
    val ladderX: Float,
    val toolboxVisible: Boolean,
    val toolboxX: Float,
    val carriedSegment: SegmentId?,
    val carriedSegmentProgress: Float, // 0f..1f
    val showSparks: Boolean,
    val sparkSeed: Int,
    val animTimeSec: Float
)

data class ClockDigitRenderState(
    val displayChars: List<Char>, // 4 chars: H1, H2, M1, M2 (space ' ' for blank leading 12h zero)
    val litSegmentsPerDigit: List<Set<SegmentId>>,
    val detachingSegments: Map<Int, Pair<SegmentId, Float>>, // digitIdx -> (seg, progress 0..1)
    val attachingSegments: Map<Int, Pair<SegmentId, Float>>, // digitIdx -> (seg, progress 0..1)
    val primaryMechanic: MechanicActorState,
    val helperMechanic: MechanicActorState?, // active on multi-digit rollovers (e.g. 12:59 -> 01:00)
    val isTransitionActive: Boolean
)

/**
 * Pure, stateless choreography controller driving the Clock Mechanic (and optional multi-digit
 * helper crew member) across pre-roll segment disassembly/assembly, live minute rollovers,
 * manual previews, and alarm ringing/snooze reactions.
 */
class ClockMechanicController {

    fun evaluate(
        hour24: Int,
        minute: Int,
        secondFloat: Float,
        use24Hour: Boolean,
        isAlarmRinging: Boolean,
        isAlarmSnoozed: Boolean,
        previewElapsedSec: Float? = null,
        previewFromTime: Pair<Int, Int>? = null,
        previewToTime: Pair<Int, Int>? = null
    ): ClockDigitRenderState = Companion.evaluate(
        hour24 = hour24,
        minute = minute,
        secondFloat = secondFloat,
        use24Hour = use24Hour,
        isAlarmRinging = isAlarmRinging,
        isAlarmSnoozed = isAlarmSnoozed,
        previewElapsedSec = previewElapsedSec,
        previewFromTime = previewFromTime,
        previewToTime = previewToTime
    )

    companion object {
        const val PRE_ROLL_START_SECOND = 53.0f
        const val POST_ROLL_END_SECOND = 1.4f
        const val CHOREOGRAPHY_ROLLOVER_SEC = 7.0f
        const val CHOREOGRAPHY_TOTAL_SEC = 8.4f

        private const val T_WALK_IN_END = 1.1f
        private const val T_CLIMB_END = 1.8f
        private const val T_DISASSEMBLE_END = 4.2f
        private const val T_ASSEMBLE_END = 6.95f
        private const val T_ROLLOVER = 7.0f
        private const val T_CELEBRATE_END = 7.5f
        private const val T_WALK_OUT_END = 8.4f

        private const val DETACH_ACTIVE_FRACTION = 0.72f
        private const val FETCH_PREFIX_FRACTION = 0.15f

        fun evaluate(
            hour24: Int,
            minute: Int,
            secondFloat: Float,
            use24Hour: Boolean,
            isAlarmRinging: Boolean,
            isAlarmSnoozed: Boolean,
            previewElapsedSec: Float? = null,
            previewFromTime: Pair<Int, Int>? = null,
            previewToTime: Pair<Int, Int>? = null
        ): ClockDigitRenderState {
            val sec = secondFloat.coerceIn(0f, 59.999f)

            // 1. Explicit preview playback takes top priority while within the 8.4s timeline.
            if (previewElapsedSec != null) {
                val fromPair = previewFromTime ?: (hour24 to minute)
                val toPair = previewToTime ?: SevenSegmentModel.advanceOneMinute(
                    fromPair.first,
                    fromPair.second
                )
                return if (previewElapsedSec >= 0f && previewElapsedSec < CHOREOGRAPHY_TOTAL_SEC) {
                    evaluateTransitionTimeline(
                        fromTime = fromPair,
                        toTime = toPair,
                        timelineSec = previewElapsedSec,
                        use24Hour = use24Hour
                    )
                } else {
                    idleState(
                        hour24 = toPair.first,
                        minute = toPair.second,
                        use24Hour = use24Hour,
                        animTimeSec = previewElapsedSec.coerceAtLeast(0f)
                    )
                }
            }

            // 2. Active alarm ringing overrides idle/pre-roll with frantic wrench banging.
            if (isAlarmRinging) {
                val chars = SevenSegmentModel.formatClockDigits(hour24, minute, use24Hour)
                return ClockDigitRenderState(
                    displayChars = chars,
                    litSegmentsPerDigit = chars.map { SevenSegmentModel.segmentsForChar(it) },
                    detachingSegments = emptyMap(),
                    attachingSegments = emptyMap(),
                    primaryMechanic = MechanicActorState(
                        isHelper = false,
                        action = MechanicAction.ALARM_BANGING,
                        targetDigitIndex = 3,
                        normalizedX = 0.94f,
                        climbProgress = 0.85f,
                        ladderVisible = true,
                        ladderX = 0.94f,
                        toolboxVisible = true,
                        toolboxX = 0.84f,
                        carriedSegment = null,
                        carriedSegmentProgress = 0f,
                        showSparks = true,
                        sparkSeed = (sec * 15f).toInt(),
                        animTimeSec = sec
                    ),
                    helperMechanic = null,
                    isTransitionActive = false
                )
            }

            // 3. Live minute rollover pre-roll (:53.0..:59.999) and exit wrap-up (:00.0..:01.4).
            if (sec >= PRE_ROLL_START_SECOND) {
                val fromPair = hour24 to minute
                val toPair = SevenSegmentModel.advanceOneMinute(hour24, minute)
                val timelineSec = (sec - PRE_ROLL_START_SECOND).coerceIn(0f, CHOREOGRAPHY_ROLLOVER_SEC)
                return evaluateTransitionTimeline(
                    fromTime = fromPair,
                    toTime = toPair,
                    timelineSec = timelineSec,
                    use24Hour = use24Hour
                )
            }

            if (sec < POST_ROLL_END_SECOND) {
                val fromPair = SevenSegmentModel.subtractOneMinute(hour24, minute)
                val toPair = hour24 to minute
                val timelineSec = (CHOREOGRAPHY_ROLLOVER_SEC + sec).coerceIn(
                    CHOREOGRAPHY_ROLLOVER_SEC,
                    CHOREOGRAPHY_TOTAL_SEC
                )
                return evaluateTransitionTimeline(
                    fromTime = fromPair,
                    toTime = toPair,
                    timelineSec = timelineSec,
                    use24Hour = use24Hour
                )
            }

            // 4. Snoozed alarm (outside rollover): mechanic leans lazily on the folded ladder.
            if (isAlarmSnoozed) {
                val chars = SevenSegmentModel.formatClockDigits(hour24, minute, use24Hour)
                return ClockDigitRenderState(
                    displayChars = chars,
                    litSegmentsPerDigit = chars.map { SevenSegmentModel.segmentsForChar(it) },
                    detachingSegments = emptyMap(),
                    attachingSegments = emptyMap(),
                    primaryMechanic = MechanicActorState(
                        isHelper = false,
                        action = MechanicAction.ALARM_SNOOZE_LEAN,
                        targetDigitIndex = 3,
                        normalizedX = 0.88f,
                        climbProgress = 0f,
                        ladderVisible = true,
                        ladderX = 0.92f,
                        toolboxVisible = true,
                        toolboxX = 0.78f,
                        carriedSegment = null,
                        carriedSegmentProgress = 0f,
                        showSparks = false,
                        sparkSeed = 0,
                        animTimeSec = sec
                    ),
                    helperMechanic = null,
                    isTransitionActive = false
                )
            }

            // 5. Rest state: crisp unobstructed LCD clock, mechanic hidden off-screen.
            return idleState(
                hour24 = hour24,
                minute = minute,
                use24Hour = use24Hour,
                animTimeSec = sec
            )
        }

        private fun evaluateTransitionTimeline(
            fromTime: Pair<Int, Int>,
            toTime: Pair<Int, Int>,
            timelineSec: Float,
            use24Hour: Boolean
        ): ClockDigitRenderState {
            val t = timelineSec.coerceIn(0f, CHOREOGRAPHY_TOTAL_SEC)
            val fromChars = SevenSegmentModel.formatClockDigits(fromTime.first, fromTime.second, use24Hour)
            val toChars = SevenSegmentModel.formatClockDigits(toTime.first, toTime.second, use24Hour)
            val transitions = SevenSegmentDiffEngine.computeTransitions(
                fromHour24 = fromTime.first,
                fromMinute = fromTime.second,
                toHour24 = toTime.first,
                toMinute = toTime.second,
                use24Hour = use24Hour
            )

            if (transitions.isEmpty() || t >= CHOREOGRAPHY_TOTAL_SEC) {
                val displayTime = if (t >= T_ROLLOVER) toTime else fromTime
                return idleState(
                    hour24 = displayTime.first,
                    minute = displayTime.second,
                    use24Hour = use24Hour,
                    animTimeSec = t
                )
            }

            // Partition changing digits across the primary mechanic (right) and optional helper (left).
            val primaryAssigned: List<DigitSegmentTransition>
            val helperAssigned: List<DigitSegmentTransition>
            if (transitions.size >= 2) {
                val primaryCount = (transitions.size + 1) / 2
                primaryAssigned = transitions.take(primaryCount) // rightmost-first, e.g. [3] or [3, 2]
                // Reverse helper list so helper starts on the leftmost changing digit after entering from left.
                helperAssigned = transitions.drop(primaryCount).reversed() // e.g. [2], [1], or [0, 1]
            } else {
                primaryAssigned = transitions
                helperAssigned = emptyList()
            }

            val litSegments = Array<MutableSet<SegmentId>>(4) { idx ->
                SevenSegmentModel.segmentsForChar(fromChars[idx]).toMutableSet()
            }
            val detaching = mutableMapOf<Int, Pair<SegmentId, Float>>()
            val attaching = mutableMapOf<Int, Pair<SegmentId, Float>>()

            val primaryActor = evaluateActorForAssignedDigits(
                isHelper = false,
                assigned = primaryAssigned,
                t = t,
                litSegments = litSegments,
                detaching = detaching,
                attaching = attaching
            )

            val helperActor = if (helperAssigned.isNotEmpty()) {
                evaluateActorForAssignedDigits(
                    isHelper = true,
                    assigned = helperAssigned,
                    t = t,
                    litSegments = litSegments,
                    detaching = detaching,
                    attaching = attaching
                )
            } else {
                null
            }

            val displayChars = if (t >= T_ROLLOVER) toChars else fromChars
            return ClockDigitRenderState(
                displayChars = displayChars,
                litSegmentsPerDigit = litSegments.map { it.toSet() },
                detachingSegments = detaching.toMap(),
                attachingSegments = attaching.toMap(),
                primaryMechanic = primaryActor,
                helperMechanic = helperActor,
                isTransitionActive = true
            )
        }

        private fun evaluateActorForAssignedDigits(
            isHelper: Boolean,
            assigned: List<DigitSegmentTransition>,
            t: Float,
            litSegments: Array<MutableSet<SegmentId>>,
            detaching: MutableMap<Int, Pair<SegmentId, Float>>,
            attaching: MutableMap<Int, Pair<SegmentId, Float>>
        ): MechanicActorState {
            val firstTransition = assigned.first()
            val firstDigit = firstTransition.digitIndex
            val firstX = SevenSegmentModel.digitAnchorX(firstDigit)
            val entryX = if (isHelper) -0.08f else 1.08f
            val exitX = if (isHelper) -0.10f else 1.10f
            val toolboxBaseX = if (isHelper) {
                (firstX - 0.08f).coerceAtLeast(0.04f)
            } else {
                (firstX + 0.08f).coerceAtMost(0.96f)
            }
            val seedOffset = if (isHelper) 97 else 0

            // Phase 1: Walking in from off-screen and unfolding toolbox + ladder (0.0 .. 1.1)
            if (t < T_WALK_IN_END) {
                val p = smoothStep(t / T_WALK_IN_END)
                val x = lerp(entryX, firstX, p)
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.WALKING_IN,
                    targetDigitIndex = firstDigit,
                    normalizedX = x,
                    climbProgress = 0f,
                    ladderVisible = t >= 0.65f,
                    ladderX = firstX,
                    toolboxVisible = t >= 0.45f,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 0f,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t
                )
            }

            // Phase 2: Climbing the unfolded step-ladder to digit height (1.1 .. 1.8)
            if (t < T_CLIMB_END) {
                val p = smoothStep((t - T_WALK_IN_END) / (T_CLIMB_END - T_WALK_IN_END))
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.CLIMBING_LADDER,
                    targetDigitIndex = firstDigit,
                    normalizedX = firstX,
                    climbProgress = p,
                    ladderVisible = true,
                    ladderX = firstX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 0f,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t
                )
            }

            // Phase 3: Disassembling segmentsToRemove across assigned digits (1.8 .. 4.2)
            if (t < T_DISASSEMBLE_END) {
                val phaseFrac = ((t - T_CLIMB_END) / (T_DISASSEMBLE_END - T_CLIMB_END)).coerceIn(0f, 0.9999f)
                val slotCount = assigned.size
                val slotScaled = phaseFrac * slotCount
                val activeSlot = slotScaled.toInt().coerceIn(0, slotCount - 1)
                val slotFrac = (slotScaled - activeSlot).coerceIn(0f, 1f)

                // Digits in earlier slots have already finished disassembly.
                for (i in 0 until activeSlot) {
                    val done = assigned[i]
                    litSegments[done.digitIndex] = done.unchangedSegments.toMutableSet()
                }

                val current = assigned[activeSlot]
                val targetX = SevenSegmentModel.digitAnchorX(current.digitIndex)
                val prevX = if (activeSlot > 0) {
                    SevenSegmentModel.digitAnchorX(assigned[activeSlot - 1].digitIndex)
                } else {
                    targetX
                }
                val shiftFrac = if (activeSlot > 0) smoothStep((slotFrac / 0.14f).coerceIn(0f, 1f)) else 1f
                val currentX = lerp(prevX, targetX, shiftFrac)

                val removals = current.segmentsToRemove
                if (removals.isEmpty()) {
                    // Nothing to remove (e.g. 1 -> 7, 0 -> 8): mechanic inspects sockets cleanly.
                    litSegments[current.digitIndex] = current.unchangedSegments.toMutableSet()
                    return MechanicActorState(
                        isHelper = isHelper,
                        action = MechanicAction.DISASSEMBLING,
                        targetDigitIndex = current.digitIndex,
                        normalizedX = currentX,
                        climbProgress = 1f,
                        ladderVisible = true,
                        ladderX = currentX,
                        toolboxVisible = true,
                        toolboxX = toolboxBaseX,
                        carriedSegment = null,
                        carriedSegmentProgress = 0f,
                        showSparks = false,
                        sparkSeed = 0,
                        animTimeSec = t
                    )
                }

                val segScaled = slotFrac * removals.size
                val segIdx = segScaled.toInt().coerceIn(0, removals.size - 1)
                val segFrac = (segScaled - segIdx).coerceIn(0f, 1f)
                val activeSeg = removals[segIdx]

                // Keep unchanged segments plus removals that have not been touched yet.
                val remaining = current.unchangedSegments.toMutableSet()
                for (rIdx in (segIdx + 1) until removals.size) {
                    remaining += removals[rIdx]
                }
                litSegments[current.digitIndex] = remaining

                val action: MechanicAction
                val showSparks: Boolean
                val carriedProgress: Float
                if (segFrac <= DETACH_ACTIVE_FRACTION) {
                    val detachProg = (segFrac / DETACH_ACTIVE_FRACTION).coerceIn(0f, 1f)
                    detaching[current.digitIndex] = activeSeg to detachProg
                    action = MechanicAction.DISASSEMBLING
                    showSparks = true
                    carriedProgress = detachProg
                } else {
                    val carryProg = ((segFrac - DETACH_ACTIVE_FRACTION) / (1f - DETACH_ACTIVE_FRACTION))
                        .coerceIn(0f, 1f)
                    action = MechanicAction.CARRYING_OLD_BAR
                    showSparks = false
                    carriedProgress = carryProg
                }

                return MechanicActorState(
                    isHelper = isHelper,
                    action = action,
                    targetDigitIndex = current.digitIndex,
                    normalizedX = currentX,
                    climbProgress = 1f,
                    ladderVisible = true,
                    ladderX = currentX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = activeSeg,
                    carriedSegmentProgress = carriedProgress,
                    showSparks = showSparks,
                    sparkSeed = (t * 15f).toInt() + current.digitIndex * 31 + seedOffset,
                    animTimeSec = t
                )
            }

            // All removals are complete once t >= T_DISASSEMBLE_END.
            // Assemble in reverse order so the mechanic starts at the digit they just finished
            // disassembling and returns to firstDigit right before celebrating & exiting.
            val assembleOrder = assigned.reversed()

            // Phase 4: Fetching and assembling segmentsToAdd (4.2 .. 6.95)
            if (t < T_ASSEMBLE_END) {
                val phaseFrac = ((t - T_DISASSEMBLE_END) / (T_ASSEMBLE_END - T_DISASSEMBLE_END))
                    .coerceIn(0f, 0.9999f)
                val slotCount = assembleOrder.size
                val slotScaled = phaseFrac * slotCount
                val activeSlot = slotScaled.toInt().coerceIn(0, slotCount - 1)
                val slotFrac = (slotScaled - activeSlot).coerceIn(0f, 1f)

                for (i in 0 until slotCount) {
                    val tr = assembleOrder[i]
                    if (i < activeSlot) {
                        litSegments[tr.digitIndex] = SevenSegmentModel.segmentsForChar(tr.toChar).toMutableSet()
                    } else if (i > activeSlot) {
                        litSegments[tr.digitIndex] = tr.unchangedSegments.toMutableSet()
                    }
                }

                val current = assembleOrder[activeSlot]
                val targetX = SevenSegmentModel.digitAnchorX(current.digitIndex)
                val prevX = if (activeSlot > 0) {
                    SevenSegmentModel.digitAnchorX(assembleOrder[activeSlot - 1].digitIndex)
                } else {
                    targetX
                }
                val shiftFrac = if (activeSlot > 0) smoothStep((slotFrac / 0.14f).coerceIn(0f, 1f)) else 1f
                val currentX = lerp(prevX, targetX, shiftFrac)

                val additions = current.segmentsToAdd
                if (additions.isEmpty()) {
                    // Nothing to add (e.g. '1' -> ' ' on 12:59 -> 01:00): polish & inspect cleanly.
                    litSegments[current.digitIndex] = current.unchangedSegments.toMutableSet()
                    return MechanicActorState(
                        isHelper = isHelper,
                        action = MechanicAction.ASSEMBLING,
                        targetDigitIndex = current.digitIndex,
                        normalizedX = currentX,
                        climbProgress = 1f,
                        ladderVisible = true,
                        ladderX = currentX,
                        toolboxVisible = true,
                        toolboxX = toolboxBaseX,
                        carriedSegment = null,
                        carriedSegmentProgress = 0f,
                        showSparks = false,
                        sparkSeed = 0,
                        animTimeSec = t
                    )
                }

                val segScaled = slotFrac * additions.size
                val segIdx = segScaled.toInt().coerceIn(0, additions.size - 1)
                val segFrac = (segScaled - segIdx).coerceIn(0f, 1f)
                val activeSeg = additions[segIdx]

                // Unchanged segments plus all additions already snapped into place before activeSeg.
                val assembled = current.unchangedSegments.toMutableSet()
                for (aIdx in 0 until segIdx) {
                    assembled += additions[aIdx]
                }
                litSegments[current.digitIndex] = assembled

                val action: MechanicAction
                val showSparks: Boolean
                val carriedProgress: Float
                if (segFrac < FETCH_PREFIX_FRACTION) {
                    val fetchProg = (segFrac / FETCH_PREFIX_FRACTION).coerceIn(0f, 1f)
                    action = MechanicAction.FETCHING_NEW_BAR
                    showSparks = false
                    carriedProgress = fetchProg
                } else {
                    val attachProg = ((segFrac - FETCH_PREFIX_FRACTION) / (1f - FETCH_PREFIX_FRACTION))
                        .coerceIn(0f, 1f)
                    attaching[current.digitIndex] = activeSeg to attachProg
                    action = MechanicAction.ASSEMBLING
                    showSparks = true
                    carriedProgress = attachProg
                }

                return MechanicActorState(
                    isHelper = isHelper,
                    action = action,
                    targetDigitIndex = current.digitIndex,
                    normalizedX = currentX,
                    climbProgress = 1f,
                    ladderVisible = true,
                    ladderX = currentX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = activeSeg,
                    carriedSegmentProgress = carriedProgress,
                    showSparks = showSparks,
                    sparkSeed = (t * 15f).toInt() + current.digitIndex * 31 + seedOffset,
                    animTimeSec = t
                )
            }

            // From t >= 6.95f onward, every assigned digit has all target segments snapped flush in place.
            for (tr in assigned) {
                litSegments[tr.digitIndex] = SevenSegmentModel.segmentsForChar(tr.toChar).toMutableSet()
            }

            // Brief final wrench lock-in right before :00.0 (6.95 .. 7.0)
            if (t < T_ROLLOVER) {
                val hadAdditions = assigned.any { it.segmentsToAdd.isNotEmpty() }
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.ASSEMBLING,
                    targetDigitIndex = firstDigit,
                    normalizedX = firstX,
                    climbProgress = 1f,
                    ladderVisible = true,
                    ladderX = firstX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 1f,
                    showSparks = hadAdditions,
                    sparkSeed = (t * 15f).toInt() + firstDigit * 31 + seedOffset,
                    animTimeSec = t
                )
            }

            // Phase 5: Brief celebration / wipe-brow on the ladder at rollover (7.0 .. 7.5)
            if (t < T_CELEBRATE_END) {
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.CELEBRATING,
                    targetDigitIndex = firstDigit,
                    normalizedX = firstX,
                    climbProgress = 1f,
                    ladderVisible = true,
                    ladderX = firstX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 0f,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t
                )
            }

            // Phase 6: Climbing down and walking smoothly off-screen (7.5 .. 8.4)
            val climbDownEnd = 7.85f
            val climbProgress: Float
            val currentX: Float
            val ladderVisible: Boolean
            val toolboxVisible: Boolean
            if (t < climbDownEnd) {
                val downFrac = smoothStep((t - T_CELEBRATE_END) / (climbDownEnd - T_CELEBRATE_END))
                climbProgress = 1f - downFrac
                currentX = firstX
                ladderVisible = true
                toolboxVisible = true
            } else {
                val walkFrac = smoothStep((t - climbDownEnd) / (T_WALK_OUT_END - climbDownEnd))
                climbProgress = 0f
                currentX = lerp(firstX, exitX, walkFrac)
                ladderVisible = t < 7.95f
                toolboxVisible = t < 8.0f
            }

            return MechanicActorState(
                isHelper = isHelper,
                action = MechanicAction.WALKING_OUT,
                targetDigitIndex = firstDigit,
                normalizedX = currentX,
                climbProgress = climbProgress,
                ladderVisible = ladderVisible,
                ladderX = firstX,
                toolboxVisible = toolboxVisible,
                toolboxX = toolboxBaseX,
                carriedSegment = null,
                carriedSegmentProgress = 0f,
                showSparks = false,
                sparkSeed = 0,
                animTimeSec = t
            )
        }

        private fun idleState(
            hour24: Int,
            minute: Int,
            use24Hour: Boolean,
            animTimeSec: Float
        ): ClockDigitRenderState {
            val chars = SevenSegmentModel.formatClockDigits(hour24, minute, use24Hour)
            return ClockDigitRenderState(
                displayChars = chars,
                litSegmentsPerDigit = chars.map { SevenSegmentModel.segmentsForChar(it) },
                detachingSegments = emptyMap(),
                attachingSegments = emptyMap(),
                primaryMechanic = MechanicActorState(
                    isHelper = false,
                    action = MechanicAction.HIDDEN,
                    targetDigitIndex = 3,
                    normalizedX = 1.12f,
                    climbProgress = 0f,
                    ladderVisible = false,
                    ladderX = 1.12f,
                    toolboxVisible = false,
                    toolboxX = 1.12f,
                    carriedSegment = null,
                    carriedSegmentProgress = 0f,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = animTimeSec
                ),
                helperMechanic = null,
                isTransitionActive = false
            )
        }

        private fun smoothStep(x: Float): Float {
            val c = x.coerceIn(0f, 1f)
            return c * c * (3f - 2f * c)
        }

        private fun lerp(a: Float, b: Float, f: Float): Float = a + (b - a) * f
    }
}
