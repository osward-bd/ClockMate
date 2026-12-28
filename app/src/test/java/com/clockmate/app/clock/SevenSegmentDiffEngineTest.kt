package com.clockmate.app.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SevenSegmentDiffEngineTest {

    private val engine = SevenSegmentDiffEngine()

    @Test
    fun formatClockDigits_12hAnd24hEdgeCases() {
        assertEquals(listOf(' ', '6', '3', '0'), SevenSegmentModel.formatClockDigits(6, 30, use24Hour = false))
        assertEquals(listOf('1', '2', '0', '5'), SevenSegmentModel.formatClockDigits(0, 5, use24Hour = false))
        assertEquals(listOf('1', '2', '5', '9'), SevenSegmentModel.formatClockDigits(12, 59, use24Hour = false))
        assertEquals(listOf(' ', '1', '0', '0'), SevenSegmentModel.formatClockDigits(13, 0, use24Hour = false))
        assertEquals(listOf('0', '6', '3', '0'), SevenSegmentModel.formatClockDigits(6, 30, use24Hour = true))
        assertEquals(listOf('0', '0', '0', '0'), SevenSegmentModel.formatClockDigits(0, 0, use24Hour = true))
        assertEquals(listOf('2', '3', '5', '9'), SevenSegmentModel.formatClockDigits(23, 59, use24Hour = true))
    }

    @Test
    fun segmentsForChar_supportsDigitsBlankDashAndLetters() {
        assertEquals(emptySet<SegmentId>(), SevenSegmentModel.segmentsForChar(' '))
        assertEquals(setOf(SegmentId.G), SevenSegmentModel.segmentsForChar('-'))
        assertEquals(setOf(SegmentId.A, SegmentId.D, SegmentId.E, SegmentId.F), SevenSegmentModel.segmentsForChar('C'))
        assertEquals(setOf(SegmentId.A, SegmentId.E, SegmentId.F, SegmentId.G), SevenSegmentModel.segmentsForChar('F'))
        assertEquals(
            setOf(SegmentId.A, SegmentId.D, SegmentId.E, SegmentId.F, SegmentId.G),
            SevenSegmentModel.segmentsForChar('E')
        )
        assertEquals(SegmentId.entries.toSet(), SevenSegmentModel.segmentsForChar('8'))
    }

    @Test
    fun digitAnchorX_increasesLeftToRightWithinBounds() {
        val anchors = (0..3).map { SevenSegmentModel.digitAnchorX(it) }
        assertTrue(anchors.all { it in 0f..1f })
        assertTrue(anchors[0] < anchors[1] && anchors[1] < anchors[2] && anchors[2] < anchors[3])
    }

    @Test
    fun singleDigitTransition_1041To1042() {
        val transitions = engine.computeTransitions(10, 41, 10, 42, use24Hour = true)
        assertEquals(1, transitions.size)

        val t = transitions.single()
        assertEquals(3, t.digitIndex)
        assertEquals('1', t.fromChar)
        assertEquals('2', t.toChar)
        assertEquals(listOf(SegmentId.C), t.segmentsToRemove)
        assertEquals(listOf(SegmentId.A, SegmentId.D, SegmentId.E, SegmentId.G), t.segmentsToAdd)
        assertEquals(setOf(SegmentId.B), t.unchangedSegments)
    }

    @Test
    fun multiDigitTransition_1059To1100() {
        val transitions = engine.computeTransitions(10, 59, 11, 0, use24Hour = true)
        assertEquals(3, transitions.size)
        assertEquals(listOf(3, 2, 1), transitions.map { it.digitIndex })

        val byIndex = transitions.associateBy { it.digitIndex }

        val m2 = byIndex.getValue(3) // 9 -> 0
        assertEquals(listOf(SegmentId.G), m2.segmentsToRemove)
        assertEquals(listOf(SegmentId.E), m2.segmentsToAdd)
        assertEquals(
            setOf(SegmentId.A, SegmentId.B, SegmentId.C, SegmentId.D, SegmentId.F),
            m2.unchangedSegments
        )

        val m1 = byIndex.getValue(2) // 5 -> 0
        assertEquals(listOf(SegmentId.G), m1.segmentsToRemove)
        assertEquals(listOf(SegmentId.B, SegmentId.E), m1.segmentsToAdd)
        assertEquals(setOf(SegmentId.A, SegmentId.C, SegmentId.D, SegmentId.F), m1.unchangedSegments)

        val h2 = byIndex.getValue(1) // 0 -> 1
        assertEquals(listOf(SegmentId.A, SegmentId.D, SegmentId.E, SegmentId.F), h2.segmentsToRemove)
        assertTrue(h2.segmentsToAdd.isEmpty())
        assertEquals(setOf(SegmentId.B, SegmentId.C), h2.unchangedSegments)
    }

    @Test
    fun multiDigitTransition_1259To0100_12HourMode() {
        val transitions = engine.computeTransitions(12, 59, 13, 0, use24Hour = false)
        assertEquals(4, transitions.size)
        assertEquals(listOf(3, 2, 1, 0), transitions.map { it.digitIndex })

        val byIndex = transitions.associateBy { it.digitIndex }

        val h1 = byIndex.getValue(0) // '1' -> ' '
        assertEquals('1', h1.fromChar)
        assertEquals(' ', h1.toChar)
        assertEquals(listOf(SegmentId.B, SegmentId.C), h1.segmentsToRemove)
        assertTrue(h1.segmentsToAdd.isEmpty())
        assertTrue(h1.unchangedSegments.isEmpty())

        val h2 = byIndex.getValue(1) // '2' -> '1'
        assertEquals(listOf(SegmentId.A, SegmentId.D, SegmentId.E, SegmentId.G), h2.segmentsToRemove)
        assertEquals(listOf(SegmentId.C), h2.segmentsToAdd)
        assertEquals(setOf(SegmentId.B), h2.unchangedSegments)
    }

    @Test
    fun multiDigitTransition_2359To0000_24HourMode() {
        val transitions = engine.computeTransitions(23, 59, 0, 0, use24Hour = true)
        assertEquals(4, transitions.size)

        val byIndex = transitions.associateBy { it.digitIndex }

        // Verify exact reconstruction invariant for every changing digit:
        // unchanged + remove == fromSegments, unchanged + add == toSegments
        for (t in transitions) {
            val fromSegs = SevenSegmentModel.segmentsForChar(t.fromChar)
            val toSegs = SevenSegmentModel.segmentsForChar(t.toChar)
            assertEquals(fromSegs, t.unchangedSegments + t.segmentsToRemove)
            assertEquals(toSegs, t.unchangedSegments + t.segmentsToAdd)
            assertTrue(t.segmentsToRemove.intersect(t.segmentsToAdd.toSet()).isEmpty())
        }

        // H1: '2' -> '0'
        assertEquals(listOf(SegmentId.G), byIndex.getValue(0).segmentsToRemove)
        assertEquals(listOf(SegmentId.C, SegmentId.F), byIndex.getValue(0).segmentsToAdd)

        // H2: '3' -> '0'
        assertEquals(listOf(SegmentId.G), byIndex.getValue(1).segmentsToRemove)
        assertEquals(listOf(SegmentId.E, SegmentId.F), byIndex.getValue(1).segmentsToAdd)
    }

    @Test
    fun zeroRemovalTransitions_1To7And0To8() {
        val oneToSeven = SevenSegmentDiffEngine.computeCharTransition(3, '1', '7')
        assertTrue(oneToSeven.segmentsToRemove.isEmpty())
        assertEquals(listOf(SegmentId.A), oneToSeven.segmentsToAdd)
        assertEquals(setOf(SegmentId.B, SegmentId.C), oneToSeven.unchangedSegments)

        val zeroToEight = SevenSegmentDiffEngine.computeCharTransition(3, '0', '8')
        assertTrue(zeroToEight.segmentsToRemove.isEmpty())
        assertEquals(listOf(SegmentId.G), zeroToEight.segmentsToAdd)
        assertEquals(
            setOf(SegmentId.A, SegmentId.B, SegmentId.C, SegmentId.D, SegmentId.E, SegmentId.F),
            zeroToEight.unchangedSegments
        )
    }

    @Test
    fun identicalTimesProduceNoTransitions() {
        val transitions = SevenSegmentDiffEngine.computeTransitions(14, 25, 14, 25, use24Hour = true)
        assertTrue(transitions.isEmpty())
    }
}
