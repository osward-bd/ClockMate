package com.clockmate.app.clock

enum class MechanicAction {
    HIDDEN,
    WALKING_IN,
    CLIMBING_LADDER,
    DISASSEMBLING,
    CARRYING_OLD_BAR,
    TRANSFERRING_BAR,
    STASHING_IN_BAG,
    FETCHING_FROM_BAG,
    CARRYING_NEW_BAR,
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
    val animTimeSec: Float,
    val carriedSegmentStart: Pair<Int, SegmentId>? = null,
    val carriedSegmentDest: Pair<Int, SegmentId>? = null,
    val bagBarCount: Int = 0,
    val bringingSpareBarsIn: Boolean = false,
    val carryingLoadedBagOut: Boolean = false,
    val facingRight: Boolean = !isHelper,
    val edgeTravelMode: Int = 0, // -1 = entering from / exiting to LEFT outer edge, +1 = RIGHT outer edge, 0 = inside clock digit band
    val edgeTravelFrac: Float = 1f, // 0f = completely off-screen beyond viewport edge, 1f = arrived at normalizedX inside digit band
    val carryingFoldedLadder: Boolean = false // true while walking in/out carrying folded hooked ladder on shoulder (NEVER simultaneous with ladderVisible!)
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
 * helper crew member) across physically conserved pre-roll segment transfers, toolbag stashing,
 * off-screen spare delivery, live minute rollovers, manual previews, and alarm reactions.
 *
 * Strict Physical Segment Conservation Law:
 * Every 7-segment bar is accounted for on every single frame — mounted in [ClockDigitRenderState.litSegmentsPerDigit],
 * detaching in [ClockDigitRenderState.detachingSegments], held/transferred in [MechanicActorState.carriedSegment],
 * attaching in [ClockDigitRenderState.attachingSegments], or stored in [MechanicActorState.bagBarCount].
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

    private data class ScheduledTask(
        val task: SegmentTask,
        val startAtTop: Boolean,
        val prevX: Float,
        val prevLadderX: Float,
        val prevDigitIndex: Int,
        val bagBarsBefore: Int,
        val startFrac: Float,
        val endFrac: Float
    )

    companion object {
        const val PRE_ROLL_START_SECOND = 52.2f
        const val POST_ROLL_END_SECOND = 2.0f
        const val CHOREOGRAPHY_ROLLOVER_SEC = 7.8f
        const val CHOREOGRAPHY_TOTAL_SEC = 9.8f

        private const val T_WALK_IN_ARRIVE = 1.20f
        private const val T_WALK_IN_END = 1.45f
        private const val T_ROLLOVER = CHOREOGRAPHY_ROLLOVER_SEC
        private const val T_WORK_END = T_ROLLOVER - 0.05f
        private const val T_CELEBRATE_END = T_ROLLOVER + 0.35f
        private const val T_EXIT_CLIMB_DOWN_DUR = 0.32f
        private const val T_EXIT_PACK_UP_DUR = 0.18f
        private const val T_WALK_OUT_END = CHOREOGRAPHY_TOTAL_SEC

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

            // 1. Explicit preview playback takes top priority while within the 9.8s timeline.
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

            // 3. Live minute rollover pre-roll (:52.2..:59.999) and exit wrap-up (:00.0..:02.0).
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

            val plan = SevenSegmentDiffEngine.buildConservationPlan(transitions)
            val (primaryTasks, helperTasks) = assignTasksToCrew(transitions, plan)

            if (primaryTasks.isEmpty()) {
                val displayTime = if (t >= T_ROLLOVER) toTime else fromTime
                return idleState(
                    hour24 = displayTime.first,
                    minute = displayTime.second,
                    use24Hour = use24Hour,
                    animTimeSec = t
                )
            }

            val litSegments = Array<MutableSet<SegmentId>>(4) { idx ->
                SevenSegmentModel.segmentsForChar(fromChars[idx]).toMutableSet()
            }
            val detaching = mutableMapOf<Int, Pair<SegmentId, Float>>()
            val attaching = mutableMapOf<Int, Pair<SegmentId, Float>>()

            val primaryActor = evaluateActorForTasks(
                isHelper = false,
                tasks = primaryTasks,
                t = t,
                litSegments = litSegments,
                detaching = detaching,
                attaching = attaching
            )

            val helperActor = if (helperTasks.isNotEmpty()) {
                evaluateActorForTasks(
                    isHelper = true,
                    tasks = helperTasks,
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

        private fun assignTasksToCrew(
            transitions: List<DigitSegmentTransition>,
            plan: ConservationPlan
        ): Pair<List<SegmentTask>, List<SegmentTask>> {
            val allTasks = plan.toTasks()
            if (transitions.size < 2 || allTasks.size < 2) {
                val allDigits = transitions.map { it.digitIndex }.toSet()
                return orderActorTasks(
                    tasks = allTasks,
                    isHelper = false,
                    ownDigits = allDigits,
                    prioritizeTargetDigit = null
                ) to emptyList()
            }

            val primaryCount = (transitions.size + 1) / 2
            val primaryDigits = transitions.take(primaryCount).map { it.digitIndex }.toSet()
            val helperDigits = transitions.drop(primaryCount).map { it.digitIndex }.toSet()

            val rawPrimary = mutableListOf<SegmentTask>()
            val rawHelper = mutableListOf<SegmentTask>()

            for (transfer in plan.reused) {
                if (transfer.from.digitIndex in primaryDigits) {
                    rawPrimary += SegmentTask.Reuse(transfer)
                } else {
                    rawHelper += SegmentTask.Reuse(transfer)
                }
            }
            for (slot in plan.surplusToBag) {
                if (slot.digitIndex in primaryDigits) {
                    rawPrimary += SegmentTask.RemoveToBag(slot)
                } else {
                    rawHelper += SegmentTask.RemoveToBag(slot)
                }
            }
            for (slot in plan.neededFromBag) {
                if (slot.digitIndex in primaryDigits) {
                    rawPrimary += SegmentTask.InstallFromBag(slot)
                } else {
                    rawHelper += SegmentTask.InstallFromBag(slot)
                }
            }

            if (rawPrimary.isEmpty() && rawHelper.isNotEmpty()) {
                return orderActorTasks(
                    tasks = rawHelper,
                    isHelper = false,
                    ownDigits = primaryDigits + helperDigits,
                    prioritizeTargetDigit = null
                ) to emptyList()
            }

            // If one mechanic has only a single cross-side Reuse targeting a digit on the peer's side
            // (e.g. 08:59 -> 09:00 where helper moves (1,E)->(2,E)), let the peer finish that shared
            // digit first so their ASSEMBLING phases never overlap on the same digit socket.
            val helperSingleCrossTarget = rawHelper.singleOrNull()
                ?.let { it as? SegmentTask.Reuse }
                ?.takeIf { it.transfer.to.digitIndex in primaryDigits }
                ?.transfer?.to?.digitIndex

            val primarySingleCrossTarget = rawPrimary.singleOrNull()
                ?.let { it as? SegmentTask.Reuse }
                ?.takeIf { it.transfer.to.digitIndex in helperDigits }
                ?.transfer?.to?.digitIndex

            val orderedPrimary = orderActorTasks(
                tasks = rawPrimary,
                isHelper = false,
                ownDigits = primaryDigits,
                prioritizeTargetDigit = helperSingleCrossTarget
            )
            val orderedHelper = if (rawHelper.isNotEmpty()) {
                orderActorTasks(
                    tasks = rawHelper,
                    isHelper = true,
                    ownDigits = helperDigits,
                    prioritizeTargetDigit = primarySingleCrossTarget
                )
            } else {
                emptyList()
            }

            return orderedPrimary to orderedHelper
        }

        private fun orderActorTasks(
            tasks: List<SegmentTask>,
            isHelper: Boolean,
            ownDigits: Set<Int>,
            prioritizeTargetDigit: Int?
        ): List<SegmentTask> {
            if (tasks.size <= 1) return tasks

            fun isCrossSideReuse(task: SegmentTask): Boolean =
                task is SegmentTask.Reuse && task.transfer.to.digitIndex !in ownDigits

            fun categoryRank(task: SegmentTask): Int = when {
                prioritizeTargetDigit != null && taskStartDigit(task) == prioritizeTargetDigit -> 0
                isCrossSideReuse(task) -> 1
                task is SegmentTask.Reuse -> 2
                task is SegmentTask.RemoveToBag -> 3
                else -> 4 // InstallFromBag
            }

            return tasks.sortedWith(
                compareBy<SegmentTask>(
                    { categoryRank(it) },
                    {
                        val d = taskStartDigit(it)
                        if (isHelper) d else -d
                    }
                )
            )
        }

        private fun evaluateActorForTasks(
            isHelper: Boolean,
            tasks: List<SegmentTask>,
            t: Float,
            litSegments: Array<MutableSet<SegmentId>>,
            detaching: MutableMap<Int, Pair<SegmentId, Float>>,
            attaching: MutableMap<Int, Pair<SegmentId, Float>>
        ): MechanicActorState {
            val initialBagBars = tasks.count { it is SegmentTask.InstallFromBag }
            val finalBagBars = tasks.count { it is SegmentTask.RemoveToBag }
            val firstDigit = taskStartDigit(tasks.first())
            val firstX = SevenSegmentModel.digitAnchorX(firstDigit)
            val edgeSide = if (isHelper) -1 else 1
            val toolboxBaseX = if (isHelper) {
                (firstX - 0.08f).coerceAtLeast(0.04f)
            } else {
                (firstX + 0.08f).coerceAtMost(0.96f)
            }
            val seedOffset = if (isHelper) 97 else 0

            // Build weighted schedule across [0f, 1f] for the work window [T_WALK_IN_END, T_WORK_END].
            val schedule = buildTaskSchedule(
                tasks = tasks,
                initialBagBars = initialBagBars,
                firstDigit = firstDigit,
                firstX = firstX,
                toolboxBaseX = toolboxBaseX
            )

            // Phase 1: Walk smoothly from completely off-screen beyond the viewport edge carrying
            // folded hooked ladder + toolbag/cart (0.0 .. 1.20), then set down toolbag/cart and
            // hook/unfold ladder in place at the target digit (1.20 .. 1.45).
            if (t < T_WALK_IN_END) {
                val isWalkingFromEdge = t < T_WALK_IN_ARRIVE
                val travelFrac = if (isWalkingFromEdge) {
                    smoothStep((t / T_WALK_IN_ARRIVE).coerceIn(0f, 1f))
                } else {
                    1f
                }
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.WALKING_IN,
                    targetDigitIndex = firstDigit,
                    normalizedX = firstX,
                    climbProgress = 0f,
                    ladderVisible = !isWalkingFromEdge,
                    ladderX = firstX,
                    toolboxVisible = !isWalkingFromEdge,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 0f,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t,
                    carriedSegmentStart = null,
                    carriedSegmentDest = null,
                    bagBarCount = initialBagBars,
                    bringingSpareBarsIn = isWalkingFromEdge && initialBagBars > 0,
                    carryingLoadedBagOut = false,
                    facingRight = isHelper,
                    edgeTravelMode = if (isWalkingFromEdge) edgeSide else 0,
                    edgeTravelFrac = travelFrac,
                    carryingFoldedLadder = isWalkingFromEdge
                )
            }

            // Phase 2: Execute conserved tasks smoothly in sub-phases (1.45 .. 7.75).
            if (t < T_WORK_END) {
                val workFrac = ((t - T_WALK_IN_END) / (T_WORK_END - T_WALK_IN_END)).coerceIn(0f, 0.99999f)
                val activeIdx = schedule.indexOfFirst { workFrac < it.endFrac }
                    .let { if (it < 0) schedule.lastIndex else it }

                // Apply completed earlier tasks to litSegments.
                for (i in 0 until activeIdx) {
                    applyCompletedTask(schedule[i].task, litSegments)
                }

                val active = schedule[activeIdx]
                val span = (active.endFrac - active.startFrac).coerceAtLeast(0.0001f)
                val taskFrac = ((workFrac - active.startFrac) / span).coerceIn(0f, 1f)

                return evaluateActiveTask(
                    isHelper = isHelper,
                    scheduled = active,
                    taskFrac = taskFrac,
                    toolboxBaseX = toolboxBaseX,
                    t = t,
                    seedOffset = seedOffset,
                    litSegments = litSegments,
                    detaching = detaching,
                    attaching = attaching
                )
            }

            // Once t >= T_WORK_END, every task in this actor's queue has completed cleanly.
            for (scheduled in schedule) {
                applyCompletedTask(scheduled.task, litSegments)
            }

            val lastTask = tasks.last()
            val endAtTop = taskEndsAtTop(lastTask)
            val endDigit = taskEndDigit(lastTask)
            val endLadderX = SevenSegmentModel.digitAnchorX(endDigit)
            val endActorX = if (endAtTop) endLadderX else toolboxBaseX
            val endClimb = if (endAtTop) 1f else 0f

            // Brief final lock-in / bag-clasp beat right before :00.0 (7.75 .. 7.80).
            if (t < T_ROLLOVER) {
                return MechanicActorState(
                    isHelper = isHelper,
                    action = if (endAtTop) MechanicAction.ASSEMBLING else MechanicAction.STASHING_IN_BAG,
                    targetDigitIndex = endDigit,
                    normalizedX = endActorX,
                    climbProgress = endClimb,
                    ladderVisible = true,
                    ladderX = endLadderX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 1f,
                    showSparks = endAtTop,
                    sparkSeed = (t * 15f).toInt() + endDigit * 31 + seedOffset,
                    animTimeSec = t,
                    carriedSegmentStart = null,
                    carriedSegmentDest = null,
                    bagBarCount = finalBagBars,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false
                )
            }

            // Phase 3: Brief satisfied nod / celebration at rollover (7.80 .. 8.15).
            if (t < T_CELEBRATE_END) {
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.CELEBRATING,
                    targetDigitIndex = endDigit,
                    normalizedX = endActorX,
                    climbProgress = endClimb,
                    ladderVisible = true,
                    ladderX = endLadderX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 0f,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t,
                    carriedSegmentStart = null,
                    carriedSegmentDest = null,
                    bagBarCount = finalBagBars,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false
                )
            }

            // Phase 4: Climb down (if at top), brief 0.18s pack-up beat (pick up bag/cart & fold
            // ladder onto shoulder), then walk smoothly completely past the outer screen boundary
            // (8.15 .. 9.80).
            val climbDownEnd = if (endAtTop) T_CELEBRATE_END + T_EXIT_CLIMB_DOWN_DUR else T_CELEBRATE_END
            val packUpEnd = climbDownEnd + T_EXIT_PACK_UP_DUR

            val climbProgress: Float
            val ladderVisible: Boolean
            val toolboxVisible: Boolean
            val carryingFoldedLadder: Boolean
            val carryingLoadedBagOut: Boolean
            val edgeTravelMode: Int
            val edgeTravelFrac: Float

            if (t < climbDownEnd) {
                val downFrac = smoothStep(((t - T_CELEBRATE_END) / T_EXIT_CLIMB_DOWN_DUR).coerceIn(0f, 1f))
                climbProgress = 1f - downFrac
                ladderVisible = true
                toolboxVisible = true
                carryingFoldedLadder = false
                carryingLoadedBagOut = false
                edgeTravelMode = 0
                edgeTravelFrac = 1f
            } else if (t < packUpEnd) {
                climbProgress = 0f
                ladderVisible = false
                toolboxVisible = false
                carryingFoldedLadder = true
                carryingLoadedBagOut = finalBagBars > 0
                edgeTravelMode = 0
                edgeTravelFrac = 1f
            } else {
                val walkDur = (T_WALK_OUT_END - packUpEnd).coerceAtLeast(0.0001f)
                val walkFrac = smoothStep(((t - packUpEnd) / walkDur).coerceIn(0f, 1f))
                climbProgress = 0f
                ladderVisible = false
                toolboxVisible = false
                carryingFoldedLadder = true
                carryingLoadedBagOut = finalBagBars > 0
                edgeTravelMode = edgeSide
                edgeTravelFrac = (1f - walkFrac).coerceIn(0f, 1f)
            }

            return MechanicActorState(
                isHelper = isHelper,
                action = MechanicAction.WALKING_OUT,
                targetDigitIndex = endDigit,
                normalizedX = endActorX,
                climbProgress = climbProgress,
                ladderVisible = ladderVisible,
                ladderX = endLadderX,
                toolboxVisible = toolboxVisible,
                toolboxX = toolboxBaseX,
                carriedSegment = null,
                carriedSegmentProgress = 0f,
                showSparks = false,
                sparkSeed = 0,
                animTimeSec = t,
                carriedSegmentStart = null,
                carriedSegmentDest = null,
                bagBarCount = finalBagBars,
                bringingSpareBarsIn = false,
                carryingLoadedBagOut = carryingLoadedBagOut,
                facingRight = !isHelper,
                edgeTravelMode = edgeTravelMode,
                edgeTravelFrac = edgeTravelFrac,
                carryingFoldedLadder = carryingFoldedLadder
            )
        }

        private fun buildTaskSchedule(
            tasks: List<SegmentTask>,
            initialBagBars: Int,
            firstDigit: Int,
            firstX: Float,
            toolboxBaseX: Float
        ): List<ScheduledTask> {
            val weights = FloatArray(tasks.size)
            val startAtTopArr = BooleanArray(tasks.size)
            val prevXArr = FloatArray(tasks.size)
            val prevLadderXArr = FloatArray(tasks.size)
            val prevDigitArr = IntArray(tasks.size)
            val bagBeforeArr = IntArray(tasks.size)

            var atTop = false
            var curX = firstX
            var curLadderX = firstX
            var curDigit = firstDigit
            var curBag = initialBagBars
            var totalWeight = 0f

            for (i in tasks.indices) {
                val task = tasks[i]
                startAtTopArr[i] = atTop
                prevXArr[i] = curX
                prevLadderXArr[i] = curLadderX
                prevDigitArr[i] = curDigit
                bagBeforeArr[i] = curBag

                val w = when (task) {
                    is SegmentTask.Reuse -> if (atTop) 1.0f else 1.15f
                    is SegmentTask.RemoveToBag -> if (atTop) 1.0f else 1.15f
                    is SegmentTask.InstallFromBag -> if (atTop) 1.20f else 1.0f
                }
                weights[i] = w
                totalWeight += w

                when (task) {
                    is SegmentTask.Reuse -> {
                        atTop = true
                        curDigit = task.transfer.to.digitIndex
                        curX = SevenSegmentModel.digitAnchorX(curDigit)
                        curLadderX = curX
                    }

                    is SegmentTask.RemoveToBag -> {
                        atTop = false
                        curDigit = task.slot.digitIndex
                        curX = toolboxBaseX
                        curLadderX = SevenSegmentModel.digitAnchorX(curDigit)
                        curBag += 1
                    }

                    is SegmentTask.InstallFromBag -> {
                        atTop = true
                        curDigit = task.slot.digitIndex
                        curX = SevenSegmentModel.digitAnchorX(curDigit)
                        curLadderX = curX
                        curBag = (curBag - 1).coerceAtLeast(0)
                    }
                }
            }

            val result = ArrayList<ScheduledTask>(tasks.size)
            var accum = 0f
            for (i in tasks.indices) {
                val startFrac = accum / totalWeight
                accum += weights[i]
                val endFrac = if (i == tasks.lastIndex) 1f else accum / totalWeight
                result += ScheduledTask(
                    task = tasks[i],
                    startAtTop = startAtTopArr[i],
                    prevX = prevXArr[i],
                    prevLadderX = prevLadderXArr[i],
                    prevDigitIndex = prevDigitArr[i],
                    bagBarsBefore = bagBeforeArr[i],
                    startFrac = startFrac,
                    endFrac = endFrac
                )
            }
            return result
        }

        private fun evaluateActiveTask(
            isHelper: Boolean,
            scheduled: ScheduledTask,
            taskFrac: Float,
            toolboxBaseX: Float,
            t: Float,
            seedOffset: Int,
            litSegments: Array<MutableSet<SegmentId>>,
            detaching: MutableMap<Int, Pair<SegmentId, Float>>,
            attaching: MutableMap<Int, Pair<SegmentId, Float>>
        ): MechanicActorState = when (val task = scheduled.task) {
            is SegmentTask.Reuse -> evaluateReuseTask(
                isHelper = isHelper,
                scheduled = scheduled,
                transfer = task.transfer,
                taskFrac = taskFrac,
                toolboxBaseX = toolboxBaseX,
                t = t,
                seedOffset = seedOffset,
                litSegments = litSegments,
                detaching = detaching,
                attaching = attaching
            )

            is SegmentTask.RemoveToBag -> evaluateRemoveToBagTask(
                isHelper = isHelper,
                scheduled = scheduled,
                slot = task.slot,
                taskFrac = taskFrac,
                toolboxBaseX = toolboxBaseX,
                t = t,
                seedOffset = seedOffset,
                litSegments = litSegments,
                detaching = detaching
            )

            is SegmentTask.InstallFromBag -> evaluateInstallFromBagTask(
                isHelper = isHelper,
                scheduled = scheduled,
                slot = task.slot,
                taskFrac = taskFrac,
                toolboxBaseX = toolboxBaseX,
                t = t,
                seedOffset = seedOffset,
                attaching = attaching
            )
        }

        private fun evaluateReuseTask(
            isHelper: Boolean,
            scheduled: ScheduledTask,
            transfer: SegmentTransfer,
            taskFrac: Float,
            toolboxBaseX: Float,
            t: Float,
            seedOffset: Int,
            litSegments: Array<MutableSet<SegmentId>>,
            detaching: MutableMap<Int, Pair<SegmentId, Float>>,
            attaching: MutableMap<Int, Pair<SegmentId, Float>>
        ): MechanicActorState {
            val from = transfer.from
            val to = transfer.to
            val fromX = SevenSegmentModel.digitAnchorX(from.digitIndex)
            val toX = SevenSegmentModel.digitAnchorX(to.digitIndex)
            val bagCount = scheduled.bagBarsBefore

            val climbEnd = if (scheduled.startAtTop) 0f else 0.18f
            val detachEnd = if (scheduled.startAtTop) 0.34f else 0.46f
            val transferEnd = if (scheduled.startAtTop) 0.66f else 0.72f

            // Sub-phase 1: Climb up ladder to source digit (only if starting from floor).
            if (taskFrac < climbEnd) {
                val p = smoothStep((taskFrac / climbEnd).coerceIn(0f, 1f))
                val ladderX = lerp(scheduled.prevLadderX, fromX, smoothStep((taskFrac / (climbEnd * 0.4f)).coerceIn(0f, 1f)))
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.CLIMBING_LADDER,
                    targetDigitIndex = from.digitIndex,
                    normalizedX = ladderX,
                    climbProgress = p,
                    ladderVisible = true,
                    ladderX = ladderX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 0f,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t,
                    carriedSegmentStart = null,
                    carriedSegmentDest = null,
                    bagBarCount = bagCount,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false
                )
            }

            // From DISASSEMBLING onward, the bar is detached from its source socket.
            litSegments[from.digitIndex].remove(from.segment)

            // Sub-phase 2: Unscrew / detach source segment.
            if (taskFrac < detachEnd) {
                val detachProg = ((taskFrac - climbEnd) / (detachEnd - climbEnd)).coerceIn(0f, 1f)
                val x = if (scheduled.startAtTop) {
                    val shift = smoothStep((detachProg / 0.22f).coerceIn(0f, 1f))
                    lerp(scheduled.prevX, fromX, shift)
                } else {
                    fromX
                }
                detaching[from.digitIndex] = from.segment to detachProg
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.DISASSEMBLING,
                    targetDigitIndex = from.digitIndex,
                    normalizedX = x,
                    climbProgress = 1f,
                    ladderVisible = true,
                    ladderX = x,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = detachProg,
                    showSparks = true,
                    sparkSeed = (t * 15f).toInt() + from.digitIndex * 31 + seedOffset,
                    animTimeSec = t,
                    carriedSegmentStart = from.toPair(),
                    carriedSegmentDest = to.toPair(),
                    bagBarCount = bagCount,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false
                )
            }

            // Sub-phase 3: Physically carry & rotate that exact bar directly to destination socket!
            if (taskFrac < transferEnd) {
                val transferProg = ((taskFrac - detachEnd) / (transferEnd - detachEnd)).coerceIn(0f, 1f)
                val eased = smoothStep(transferProg)
                val x = lerp(fromX, toX, eased)
                val activeDigit = if (transferProg < 0.5f) from.digitIndex else to.digitIndex
                val activeSeg = if (transferProg < 0.5f) from.segment else to.segment
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.TRANSFERRING_BAR,
                    targetDigitIndex = activeDigit,
                    normalizedX = x,
                    climbProgress = 1f,
                    ladderVisible = true,
                    ladderX = x,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = activeSeg,
                    carriedSegmentProgress = transferProg,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t,
                    carriedSegmentStart = from.toPair(),
                    carriedSegmentDest = to.toPair(),
                    bagBarCount = bagCount,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false,
                    facingRight = if (toX != fromX) toX > fromX else isHelper
                )
            }

            // Sub-phase 4: Bolt the carried bar cleanly into its destination socket.
            val attachProg = ((taskFrac - transferEnd) / (1f - transferEnd)).coerceIn(0f, 1f)
            attaching[to.digitIndex] = to.segment to attachProg
            return MechanicActorState(
                isHelper = isHelper,
                action = MechanicAction.ASSEMBLING,
                targetDigitIndex = to.digitIndex,
                normalizedX = toX,
                climbProgress = 1f,
                ladderVisible = true,
                ladderX = toX,
                toolboxVisible = true,
                toolboxX = toolboxBaseX,
                carriedSegment = null,
                carriedSegmentProgress = attachProg,
                showSparks = true,
                sparkSeed = (t * 15f).toInt() + to.digitIndex * 31 + seedOffset,
                animTimeSec = t,
                carriedSegmentStart = from.toPair(),
                carriedSegmentDest = to.toPair(),
                bagBarCount = bagCount,
                bringingSpareBarsIn = false,
                carryingLoadedBagOut = false
            )
        }

        private fun evaluateRemoveToBagTask(
            isHelper: Boolean,
            scheduled: ScheduledTask,
            slot: SegmentSlot,
            taskFrac: Float,
            toolboxBaseX: Float,
            t: Float,
            seedOffset: Int,
            litSegments: Array<MutableSet<SegmentId>>,
            detaching: MutableMap<Int, Pair<SegmentId, Float>>
        ): MechanicActorState {
            val slotX = SevenSegmentModel.digitAnchorX(slot.digitIndex)
            val bagCount = scheduled.bagBarsBefore

            val climbEnd = if (scheduled.startAtTop) 0f else 0.20f
            val detachEnd = if (scheduled.startAtTop) 0.40f else 0.54f
            val carryDownEnd = if (scheduled.startAtTop) 0.75f else 0.82f

            // Sub-phase 1: Step to ladder & climb up to surplus segment (if starting on floor).
            if (taskFrac < climbEnd) {
                val phase = (taskFrac / climbEnd).coerceIn(0f, 1f)
                val stepPortion = 0.28f
                val climbProgress: Float
                val actorX: Float
                val ladderX: Float
                if (phase < stepPortion) {
                    val sp = smoothStep(phase / stepPortion)
                    climbProgress = 0f
                    actorX = lerp(scheduled.prevX, slotX, sp)
                    ladderX = lerp(scheduled.prevLadderX, slotX, sp)
                } else {
                    val cp = smoothStep((phase - stepPortion) / (1f - stepPortion))
                    climbProgress = cp
                    actorX = slotX
                    ladderX = slotX
                }
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.CLIMBING_LADDER,
                    targetDigitIndex = slot.digitIndex,
                    normalizedX = actorX,
                    climbProgress = climbProgress,
                    ladderVisible = true,
                    ladderX = ladderX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 0f,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t,
                    carriedSegmentStart = null,
                    carriedSegmentDest = null,
                    bagBarCount = bagCount,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false
                )
            }

            // Surplus bar leaves the digit socket once disassembly starts.
            litSegments[slot.digitIndex].remove(slot.segment)

            // Sub-phase 2: Unscrew surplus segment.
            if (taskFrac < detachEnd) {
                val detachProg = ((taskFrac - climbEnd) / (detachEnd - climbEnd)).coerceIn(0f, 1f)
                val x = if (scheduled.startAtTop) {
                    val shift = smoothStep((detachProg / 0.22f).coerceIn(0f, 1f))
                    lerp(scheduled.prevX, slotX, shift)
                } else {
                    slotX
                }
                detaching[slot.digitIndex] = slot.segment to detachProg
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.DISASSEMBLING,
                    targetDigitIndex = slot.digitIndex,
                    normalizedX = x,
                    climbProgress = 1f,
                    ladderVisible = true,
                    ladderX = x,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = detachProg,
                    showSparks = true,
                    sparkSeed = (t * 15f).toInt() + slot.digitIndex * 31 + seedOffset,
                    animTimeSec = t,
                    carriedSegmentStart = slot.toPair(),
                    carriedSegmentDest = null,
                    bagBarCount = bagCount,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false
                )
            }

            // Sub-phase 3: Carry removed bar down the ladder to floor level.
            if (taskFrac < carryDownEnd) {
                val carryProg = ((taskFrac - detachEnd) / (carryDownEnd - detachEnd)).coerceIn(0f, 1f)
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.CARRYING_OLD_BAR,
                    targetDigitIndex = slot.digitIndex,
                    normalizedX = slotX,
                    climbProgress = 1f - smoothStep(carryProg),
                    ladderVisible = true,
                    ladderX = slotX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = slot.segment,
                    carriedSegmentProgress = carryProg,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t,
                    carriedSegmentStart = slot.toPair(),
                    carriedSegmentDest = null,
                    bagBarCount = bagCount,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false
                )
            }

            // Sub-phase 4: Walk to floor toolbag / cart and visibly stash the bar inside (`bagBarCount++`).
            val stashProg = ((taskFrac - carryDownEnd) / (1f - carryDownEnd)).coerceIn(0f, 1f)
            val dropSplit = 0.55f
            val actorX = lerp(slotX, toolboxBaseX, smoothStep((stashProg / dropSplit).coerceIn(0f, 1f)))
            val droppedInBag = stashProg >= dropSplit

            return MechanicActorState(
                isHelper = isHelper,
                action = MechanicAction.STASHING_IN_BAG,
                targetDigitIndex = slot.digitIndex,
                normalizedX = actorX,
                climbProgress = 0f,
                ladderVisible = true,
                ladderX = slotX,
                toolboxVisible = true,
                toolboxX = toolboxBaseX,
                carriedSegment = if (droppedInBag) null else slot.segment,
                carriedSegmentProgress = if (droppedInBag) 1f else (stashProg / dropSplit).coerceIn(0f, 1f),
                showSparks = false,
                sparkSeed = 0,
                animTimeSec = t,
                carriedSegmentStart = if (droppedInBag) null else slot.toPair(),
                carriedSegmentDest = null,
                bagBarCount = if (droppedInBag) bagCount + 1 else bagCount,
                bringingSpareBarsIn = false,
                carryingLoadedBagOut = false,
                facingRight = toolboxBaseX >= slotX
            )
        }

        private fun evaluateInstallFromBagTask(
            isHelper: Boolean,
            scheduled: ScheduledTask,
            slot: SegmentSlot,
            taskFrac: Float,
            toolboxBaseX: Float,
            t: Float,
            seedOffset: Int,
            attaching: MutableMap<Int, Pair<SegmentId, Float>>
        ): MechanicActorState {
            val slotX = SevenSegmentModel.digitAnchorX(slot.digitIndex)
            val bagCount = scheduled.bagBarsBefore

            val climbDownEnd = if (scheduled.startAtTop) 0.20f else 0f
            val fetchEnd = if (scheduled.startAtTop) 0.38f else 0.24f
            val carryUpEnd = if (scheduled.startAtTop) 0.64f else 0.54f

            // Sub-phase 1: Climb down to floor bag first if starting at digit height.
            if (taskFrac < climbDownEnd) {
                val downProg = smoothStep((taskFrac / climbDownEnd).coerceIn(0f, 1f))
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.CLIMBING_LADDER,
                    targetDigitIndex = scheduled.prevDigitIndex,
                    normalizedX = scheduled.prevX,
                    climbProgress = 1f - downProg,
                    ladderVisible = true,
                    ladderX = scheduled.prevLadderX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = null,
                    carriedSegmentProgress = 0f,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t,
                    carriedSegmentStart = null,
                    carriedSegmentDest = null,
                    bagBarCount = bagCount,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false
                )
            }

            // Sub-phase 2: Reach into toolbag / cart and pull out a spare bar (`bagBarCount--`).
            if (taskFrac < fetchEnd) {
                val fetchProg = ((taskFrac - climbDownEnd) / (fetchEnd - climbDownEnd)).coerceIn(0f, 1f)
                val grabSplit = 0.45f
                val grabbed = fetchProg >= grabSplit
                val actorX = if (!grabbed) {
                    lerp(scheduled.prevX, toolboxBaseX, smoothStep((fetchProg / grabSplit).coerceIn(0f, 1f)))
                } else {
                    lerp(toolboxBaseX, slotX, smoothStep(((fetchProg - grabSplit) / (1f - grabSplit)).coerceIn(0f, 1f)))
                }
                val ladderX = lerp(scheduled.prevLadderX, slotX, smoothStep(fetchProg))

                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.FETCHING_FROM_BAG,
                    targetDigitIndex = slot.digitIndex,
                    normalizedX = actorX,
                    climbProgress = 0f,
                    ladderVisible = true,
                    ladderX = ladderX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = if (grabbed) slot.segment else null,
                    carriedSegmentProgress = if (grabbed) {
                        ((fetchProg - grabSplit) / (1f - grabSplit)).coerceIn(0f, 1f)
                    } else {
                        (fetchProg / grabSplit).coerceIn(0f, 1f)
                    },
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t,
                    carriedSegmentStart = null,
                    carriedSegmentDest = slot.toPair(),
                    bagBarCount = if (grabbed) (bagCount - 1).coerceAtLeast(0) else bagCount,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false,
                    facingRight = if (!grabbed) toolboxBaseX >= scheduled.prevX else slotX >= toolboxBaseX
                )
            }

            val remainingBag = (bagCount - 1).coerceAtLeast(0)

            // Sub-phase 3: Climb ladder carrying the spare bar up to the target socket.
            if (taskFrac < carryUpEnd) {
                val carryProg = ((taskFrac - fetchEnd) / (carryUpEnd - fetchEnd)).coerceIn(0f, 1f)
                return MechanicActorState(
                    isHelper = isHelper,
                    action = MechanicAction.CARRYING_NEW_BAR,
                    targetDigitIndex = slot.digitIndex,
                    normalizedX = slotX,
                    climbProgress = smoothStep(carryProg),
                    ladderVisible = true,
                    ladderX = slotX,
                    toolboxVisible = true,
                    toolboxX = toolboxBaseX,
                    carriedSegment = slot.segment,
                    carriedSegmentProgress = carryProg,
                    showSparks = false,
                    sparkSeed = 0,
                    animTimeSec = t,
                    carriedSegmentStart = null,
                    carriedSegmentDest = slot.toPair(),
                    bagBarCount = remainingBag,
                    bringingSpareBarsIn = false,
                    carryingLoadedBagOut = false
                )
            }

            // Sub-phase 4: Bolt the spare bar into its empty socket.
            val attachProg = ((taskFrac - carryUpEnd) / (1f - carryUpEnd)).coerceIn(0f, 1f)
            attaching[slot.digitIndex] = slot.segment to attachProg
            return MechanicActorState(
                isHelper = isHelper,
                action = MechanicAction.ASSEMBLING,
                targetDigitIndex = slot.digitIndex,
                normalizedX = slotX,
                climbProgress = 1f,
                ladderVisible = true,
                ladderX = slotX,
                toolboxVisible = true,
                toolboxX = toolboxBaseX,
                carriedSegment = null,
                carriedSegmentProgress = attachProg,
                showSparks = true,
                sparkSeed = (t * 15f).toInt() + slot.digitIndex * 31 + seedOffset,
                animTimeSec = t,
                carriedSegmentStart = null,
                carriedSegmentDest = slot.toPair(),
                bagBarCount = remainingBag,
                bringingSpareBarsIn = false,
                carryingLoadedBagOut = false
            )
        }

        private fun applyCompletedTask(
            task: SegmentTask,
            litSegments: Array<MutableSet<SegmentId>>
        ) {
            when (task) {
                is SegmentTask.Reuse -> {
                    litSegments[task.transfer.from.digitIndex].remove(task.transfer.from.segment)
                    litSegments[task.transfer.to.digitIndex].add(task.transfer.to.segment)
                }

                is SegmentTask.RemoveToBag -> {
                    litSegments[task.slot.digitIndex].remove(task.slot.segment)
                }

                is SegmentTask.InstallFromBag -> {
                    litSegments[task.slot.digitIndex].add(task.slot.segment)
                }
            }
        }

        private fun taskStartDigit(task: SegmentTask): Int = when (task) {
            is SegmentTask.Reuse -> task.transfer.from.digitIndex
            is SegmentTask.RemoveToBag -> task.slot.digitIndex
            is SegmentTask.InstallFromBag -> task.slot.digitIndex
        }

        private fun taskEndDigit(task: SegmentTask): Int = when (task) {
            is SegmentTask.Reuse -> task.transfer.to.digitIndex
            is SegmentTask.RemoveToBag -> task.slot.digitIndex
            is SegmentTask.InstallFromBag -> task.slot.digitIndex
        }

        private fun taskEndsAtTop(task: SegmentTask): Boolean = when (task) {
            is SegmentTask.Reuse -> true
            is SegmentTask.InstallFromBag -> true
            is SegmentTask.RemoveToBag -> false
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
                    animTimeSec = animTimeSec,
                    edgeTravelMode = 1,
                    edgeTravelFrac = 0f,
                    carryingFoldedLadder = false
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
