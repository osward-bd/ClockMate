package com.clockmate.app.clock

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
 * Computes exact per-segment removals, additions, and unchanged bars between two clock times.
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
    }
}
