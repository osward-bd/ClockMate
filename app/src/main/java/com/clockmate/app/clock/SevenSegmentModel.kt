package com.clockmate.app.clock

/**
 * Standard seven-segment display bar identifiers:
 * ```
 *   AAA
 *  F   B
 *  F   B
 *   GGG
 *  E   C
 *  E   C
 *   DDD
 * ```
 */
enum class SegmentId {
    A, // top
    B, // top-right
    C, // bottom-right
    D, // bottom
    E, // bottom-left
    F, // top-left
    G  // middle
}

/**
 * Pure seven-segment digit model providing segment masks, 4-digit clock formatting,
 * and normalized horizontal anchor positions across the wall-mounted clock face.
 */
object SevenSegmentModel {

    private val charSegmentMap: Map<Char, Set<SegmentId>> = mapOf(
        '0' to setOf(SegmentId.A, SegmentId.B, SegmentId.C, SegmentId.D, SegmentId.E, SegmentId.F),
        '1' to setOf(SegmentId.B, SegmentId.C),
        '2' to setOf(SegmentId.A, SegmentId.B, SegmentId.D, SegmentId.E, SegmentId.G),
        '3' to setOf(SegmentId.A, SegmentId.B, SegmentId.C, SegmentId.D, SegmentId.G),
        '4' to setOf(SegmentId.B, SegmentId.C, SegmentId.F, SegmentId.G),
        '5' to setOf(SegmentId.A, SegmentId.C, SegmentId.D, SegmentId.F, SegmentId.G),
        '6' to setOf(SegmentId.A, SegmentId.C, SegmentId.D, SegmentId.E, SegmentId.F, SegmentId.G),
        '7' to setOf(SegmentId.A, SegmentId.B, SegmentId.C),
        '8' to setOf(
            SegmentId.A,
            SegmentId.B,
            SegmentId.C,
            SegmentId.D,
            SegmentId.E,
            SegmentId.F,
            SegmentId.G
        ),
        '9' to setOf(SegmentId.A, SegmentId.B, SegmentId.C, SegmentId.D, SegmentId.F, SegmentId.G),
        ' ' to emptySet(),
        '-' to setOf(SegmentId.G),
        'C' to setOf(SegmentId.A, SegmentId.D, SegmentId.E, SegmentId.F),
        'F' to setOf(SegmentId.A, SegmentId.E, SegmentId.F, SegmentId.G),
        'E' to setOf(SegmentId.A, SegmentId.D, SegmentId.E, SegmentId.F, SegmentId.G)
    )

    /**
     * Returns the set of lit [SegmentId] bars for [c].
     * Supports digits `'0'..'9'`, blank `' '`, `'-'`, `'C'`, `'F'`, and `'E'`.
     */
    fun segmentsForChar(c: Char): Set<SegmentId> {
        return charSegmentMap[c] ?: charSegmentMap[c.uppercaseChar()] ?: emptySet()
    }

    /**
     * Formats [hour24] (0..23) and [minute] (0..59) into exactly 4 characters `[H1, H2, M1, M2]`.
     * In 12-hour mode, leading hour zeros are represented as a blank space `' '`,
     * e.g. `6:30 -> [' ', '6', '3', '0']` and `0:05 -> ['1', '2', '0', '5']`.
     */
    fun formatClockDigits(hour24: Int, minute: Int, use24Hour: Boolean): List<Char> {
        val normHour = ((hour24 % 24) + 24) % 24
        val normMinute = ((minute % 60) + 60) % 60

        val h1: Char
        val h2: Char
        if (use24Hour) {
            h1 = '0' + (normHour / 10)
            h2 = '0' + (normHour % 10)
        } else {
            val hour12 = when (val mod = normHour % 12) {
                0 -> 12
                else -> mod
            }
            h1 = if (hour12 >= 10) ('0' + (hour12 / 10)) else ' '
            h2 = '0' + (hour12 % 10)
        }

        val m1 = '0' + (normMinute / 10)
        val m2 = '0' + (normMinute % 10)
        return listOf(h1, h2, m1, m2)
    }

    /**
     * Returns the normalized X coordinate (`0f..1f`) of the center of the specified digit slot
     * across the 4-digit clock width (`0 = H1, 1 = H2, 2 = M1, 3 = M2`).
     */
    fun digitAnchorX(digitIndex: Int): Float = when (digitIndex.coerceIn(0, 3)) {
        0 -> 0.14f
        1 -> 0.36f
        2 -> 0.64f
        else -> 0.86f
    }

    /**
     * Advances `(hour24, minute)` by exactly one minute, wrapping cleanly across midnight.
     */
    fun advanceOneMinute(hour24: Int, minute: Int): Pair<Int, Int> {
        val normHour = ((hour24 % 24) + 24) % 24
        val normMinute = ((minute % 60) + 60) % 60
        val nextTotal = (normHour * 60 + normMinute + 1) % (24 * 60)
        return (nextTotal / 60) to (nextTotal % 60)
    }

    /**
     * Steps `(hour24, minute)` backward by exactly one minute, wrapping cleanly across midnight.
     */
    fun subtractOneMinute(hour24: Int, minute: Int): Pair<Int, Int> {
        val normHour = ((hour24 % 24) + 24) % 24
        val normMinute = ((minute % 60) + 60) % 60
        val prevTotal = (normHour * 60 + normMinute - 1 + 24 * 60) % (24 * 60)
        return (prevTotal / 60) to (prevTotal % 60)
    }
}
