package com.clockmate.app.clock

import kotlin.math.abs

/**
 * Segment-level diff for a single changing clock digit slot (`0 = H1, 1 = H2, 2 = M1, 3 = M2`).
 */
data class DigitSegmentTransition(
    val digitIndex: Int, // 0=H1, 1=H2, 2=M1, 3=M2
    val fromChar: Char,
    val toChar: Char,
    val segmentsToRemove: List<SegmentId>,
    val segmentsToAdd: List<SegmentId>,
    val unchangedSegments: Set<SegmentId>
)

/**
 * Identifies one physical 7-segment bar socket on the 4-digit clock face.
 */
data class SegmentSlot(
    val digitIndex: Int, // 0=H1, 1=H2, 2=M1, 3=M2
    val segment: SegmentId
) {
    fun toPair(): Pair<Int, SegmentId> = digitIndex to segment
}

/**
 * Describes one physical 7-segment bar detached from [from] and carried directly to [to]
 * without ever popping out of existence or duplicating.
 */
data class SegmentTransfer(
    val from: SegmentSlot,
    val to: SegmentSlot
) {
    val isSameDigit: Boolean get() = from.digitIndex == to.digitIndex
    val needsRotation: Boolean get() = isHorizontalSegment(from.segment) != isHorizontalSegment(to.segment)
}

/**
 * A physically conserved segment operation executed by a clock mechanic.
 */
sealed interface SegmentTask {
    /** Detach [transfer.from] and physically carry/rotate/install that exact bar at [transfer.to]. */
    data class Reuse(val transfer: SegmentTransfer) : SegmentTask

    /** Detach surplus bar [slot], carry it down the ladder, and stash it in the floor toolbag/cart. */
    data class RemoveToBag(val slot: SegmentSlot) : SegmentTask

    /** Pull a spare bar brought in from off-screen out of the toolbag/cart and install it at [slot]. */
    data class InstallFromBag(val slot: SegmentSlot) : SegmentTask
}

/**
 * Complete physical 7-segment bar conservation plan across all changing digits of a transition.
 *
 * Strict physical conservation invariants:
 * - Every removed bar is either moved in [reused] or stashed in [surplusToBag].
 * - Every added bar is either supplied by [reused] or brought in via [neededFromBag].
 * - [surplusToBag] and [neededFromBag] are mutually exclusive (at least one is empty).
 * - `fromLitCount + neededFromBag.size - surplusToBag.size == toLitCount`.
 */
data class ConservationPlan(
    val reused: List<SegmentTransfer>,
    val surplusToBag: List<SegmentSlot>,
    val neededFromBag: List<SegmentSlot>
) {
    /** Exact number of spare bars the crew must bring in from off-screen. */
    val initialBagBars: Int get() = neededFromBag.size

    /** Exact number of removed surplus bars the crew carries off-screen in their bags/carts. */
    val finalBagBars: Int get() = surplusToBag.size

    fun toTasks(): List<SegmentTask> = buildList(reused.size + surplusToBag.size + neededFromBag.size) {
        reused.forEach { add(SegmentTask.Reuse(it)) }
        surplusToBag.forEach { add(SegmentTask.RemoveToBag(it)) }
        neededFromBag.forEach { add(SegmentTask.InstallFromBag(it)) }
    }
}

/**
 * Returns `true` for horizontal 7-segment bars (`A`, `D`, `G`) and `false` for vertical bars
 * (`B`, `C`, `E`, `F`).
 */
fun isHorizontalSegment(segment: SegmentId): Boolean =
    segment == SegmentId.A || segment == SegmentId.D || segment == SegmentId.G

/**
 * Computes exact per-segment removals, additions, unchanged bars, and physically conserved
 * segment transfer/bag plans between two clock times.
 */
class SevenSegmentDiffEngine {

    /**
     * Returns a list of [DigitSegmentTransition]s for every digit position whose rendered character
     * changes from `(fromHour24, fromMinute)` to `(toHour24, toMinute)`.
     *
     * Entries are ordered rightmost-first (`3` down to `0`) so index 0 of the returned list is
     * always the primary changing minute digit.
     */
    fun computeTransitions(
        fromHour24: Int,
        fromMinute: Int,
        toHour24: Int,
        toMinute: Int,
        use24Hour: Boolean
    ): List<DigitSegmentTransition> = Companion.computeTransitions(
        fromHour24 = fromHour24,
        fromMinute = fromMinute,
        toHour24 = toHour24,
        toMinute = toMinute,
        use24Hour = use24Hour
    )

    /**
     * Builds a strictly conserved [ConservationPlan] pairing removed and needed segments
     * (same-digit pairs first, preferring matching orientation, then nearest cross-digit pairs),
     * with any net surplus stashed in [ConservationPlan.surplusToBag] and any net deficit
     * brought from off-screen in [ConservationPlan.neededFromBag].
     */
    fun buildConservationPlan(transitions: List<DigitSegmentTransition>): ConservationPlan =
        Companion.buildConservationPlan(transitions)

    companion object {

        fun computeTransitions(
            fromHour24: Int,
            fromMinute: Int,
            toHour24: Int,
            toMinute: Int,
            use24Hour: Boolean
        ): List<DigitSegmentTransition> {
            val fromChars = SevenSegmentModel.formatClockDigits(fromHour24, fromMinute, use24Hour)
            val toChars = SevenSegmentModel.formatClockDigits(toHour24, toMinute, use24Hour)

            val transitions = mutableListOf<DigitSegmentTransition>()
            for (digitIndex in 3 downTo 0) {
                val fromChar = fromChars[digitIndex]
                val toChar = toChars[digitIndex]
                if (fromChar != toChar) {
                    transitions += computeCharTransition(digitIndex, fromChar, toChar)
                }
            }
            return transitions
        }

        fun computeCharTransition(
            digitIndex: Int,
            fromChar: Char,
            toChar: Char
        ): DigitSegmentTransition {
            val fromSegments = SevenSegmentModel.segmentsForChar(fromChar)
            val toSegments = SevenSegmentModel.segmentsForChar(toChar)

            val toRemove = SegmentId.entries.filter { it in fromSegments && it !in toSegments }
            val toAdd = SegmentId.entries.filter { it in toSegments && it !in fromSegments }
            val unchanged = fromSegments.intersect(toSegments)

            return DigitSegmentTransition(
                digitIndex = digitIndex,
                fromChar = fromChar,
                toChar = toChar,
                segmentsToRemove = toRemove,
                segmentsToAdd = toAdd,
                unchangedSegments = unchanged
            )
        }

        fun buildConservationPlan(transitions: List<DigitSegmentTransition>): ConservationPlan {
            if (transitions.isEmpty()) {
                return ConservationPlan(
                    reused = emptyList(),
                    surplusToBag = emptyList(),
                    neededFromBag = emptyList()
                )
            }

            val reused = mutableListOf<SegmentTransfer>()
            val leftoverRemovals = mutableListOf<SegmentSlot>()
            val leftoverAdditions = mutableListOf<SegmentSlot>()

            // 1) Prioritize same-digit pairs first (matching orientation before 90-degree rotation).
            for (tr in transitions) {
                val remPool = tr.segmentsToRemove.mapTo(mutableListOf()) { SegmentSlot(tr.digitIndex, it) }
                val addPool = tr.segmentsToAdd.mapTo(mutableListOf()) { SegmentSlot(tr.digitIndex, it) }

                // Pass 1a: Same digit + same orientation (H->H or V->V)
                var rIdx = 0
                while (rIdx < remPool.size) {
                    val remSlot = remPool[rIdx]
                    val remHoriz = isHorizontalSegment(remSlot.segment)
                    val matchIdx = addPool.indexOfFirst { isHorizontalSegment(it.segment) == remHoriz }
                    if (matchIdx >= 0) {
                        val addSlot = addPool.removeAt(matchIdx)
                        remPool.removeAt(rIdx)
                        reused += SegmentTransfer(from = remSlot, to = addSlot)
                    } else {
                        rIdx++
                    }
                }

                // Pass 1b: Same digit + cross orientation (H<->V with smooth rotation)
                while (remPool.isNotEmpty() && addPool.isNotEmpty()) {
                    val remSlot = remPool.removeAt(0)
                    val addSlot = addPool.removeAt(0)
                    reused += SegmentTransfer(from = remSlot, to = addSlot)
                }

                leftoverRemovals += remPool
                leftoverAdditions += addPool
            }

            // 2) Pair remaining removals and additions across digits (nearest digit first, same orientation tie-break).
            while (leftoverRemovals.isNotEmpty() && leftoverAdditions.isNotEmpty()) {
                var bestR = 0
                var bestA = 0
                var bestCost = Int.MAX_VALUE

                for (rIdx in leftoverRemovals.indices) {
                    val remSlot = leftoverRemovals[rIdx]
                    val remHoriz = isHorizontalSegment(remSlot.segment)
                    for (aIdx in leftoverAdditions.indices) {
                        val addSlot = leftoverAdditions[aIdx]
                        val distCost = abs(remSlot.digitIndex - addSlot.digitIndex) * 2
                        val orientCost = if (remHoriz == isHorizontalSegment(addSlot.segment)) 0 else 1
                        val cost = distCost + orientCost
                        if (cost < bestCost) {
                            bestCost = cost
                            bestR = rIdx
                            bestA = aIdx
                        }
                    }
                }

                val remSlot = leftoverRemovals.removeAt(bestR)
                val addSlot = leftoverAdditions.removeAt(bestA)
                reused += SegmentTransfer(from = remSlot, to = addSlot)
            }

            // 3) Any unmatched surplus goes into the toolbag; any unmatched deficit is brought in from off-screen.
            return ConservationPlan(
                reused = reused,
                surplusToBag = leftoverRemovals.toList(),
                neededFromBag = leftoverAdditions.toList()
            )
        }
    }
}
