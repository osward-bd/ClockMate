package com.clockmate.app.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val plan = engine.buildConservationPlan(transitions)
        assertTrue(plan.reused.isEmpty())
        assertTrue(plan.surplusToBag.isEmpty())
        assertTrue(plan.neededFromBag.isEmpty())
    }

    // -------------------------------------------------------------------------
    // Physical Segment Conservation Plan Tests
    // -------------------------------------------------------------------------

    @Test
    fun conservationPlan_pureReuseAndSingleDeltaDigits() {
        // 2 -> 3: remove E (vertical), add C (vertical) -> 1 same-digit, same-orientation reuse
        val plan2To3 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '2', '3'))
        )
        assertEquals(1, plan2To3.reused.size)
        assertEquals(SegmentSlot(3, SegmentId.E), plan2To3.reused[0].from)
        assertEquals(SegmentSlot(3, SegmentId.C), plan2To3.reused[0].to)
        assertTrue(plan2To3.reused[0].isSameDigit)
        assertFalse(plan2To3.reused[0].needsRotation)
        assertTrue(plan2To3.surplusToBag.isEmpty())
        assertTrue(plan2To3.neededFromBag.isEmpty())

        // 5 -> 6: 0 removes, 1 add (E) -> 1 needed from bag
        val plan5To6 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '5', '6'))
        )
        assertTrue(plan5To6.reused.isEmpty())
        assertTrue(plan5To6.surplusToBag.isEmpty())
        assertEquals(listOf(SegmentSlot(3, SegmentId.E)), plan5To6.neededFromBag)

        // 6 -> 5: 1 remove (E), 0 adds -> 1 surplus to bag
        val plan6To5 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '6', '5'))
        )
        assertTrue(plan6To5.reused.isEmpty())
        assertEquals(listOf(SegmentSlot(3, SegmentId.E)), plan6To5.surplusToBag)
        assertTrue(plan6To5.neededFromBag.isEmpty())

        // 3 -> 4: remove [A, D], add [F] -> 1 reused (horizontal->vertical rotation) + 1 surplus to bag
        val plan3To4 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '3', '4'))
        )
        assertEquals(1, plan3To4.reused.size)
        assertTrue(plan3To4.reused[0].isSameDigit)
        assertTrue(plan3To4.reused[0].needsRotation)
        assertEquals(1, plan3To4.surplusToBag.size)
        assertTrue(plan3To4.neededFromBag.isEmpty())
    }

    @Test
    fun conservationPlan_surplusRemovalToBag_8To1_8To9_9To7() {
        // 8 -> 1: removes [A, D, E, F, G] -> 5 removed to bag
        val plan8To1 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '8', '1'))
        )
        assertTrue(plan8To1.reused.isEmpty())
        assertEquals(5, plan8To1.surplusToBag.size)
        assertEquals(5, plan8To1.finalBagBars)
        assertEquals(0, plan8To1.initialBagBars)
        assertTrue(plan8To1.neededFromBag.isEmpty())

        // 8 -> 9: removes [E] -> 1 removed to bag
        val plan8To9 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '8', '9'))
        )
        assertTrue(plan8To9.reused.isEmpty())
        assertEquals(listOf(SegmentSlot(3, SegmentId.E)), plan8To9.surplusToBag)
        assertTrue(plan8To9.neededFromBag.isEmpty())

        // 9 -> 7: removes [D, F, G] -> 3 removed to bag
        val plan9To7 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '9', '7'))
        )
        assertTrue(plan9To7.reused.isEmpty())
        assertEquals(3, plan9To7.surplusToBag.size)
        assertTrue(plan9To7.neededFromBag.isEmpty())
    }

    @Test
    fun conservationPlan_deficitAdditionFromBag_1To8_0To8_7To8_1To2() {
        // 1 -> 8: adds [A, D, E, F, G] -> 5 brought from bag
        val plan1To8 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '1', '8'))
        )
        assertTrue(plan1To8.reused.isEmpty())
        assertTrue(plan1To8.surplusToBag.isEmpty())
        assertEquals(5, plan1To8.neededFromBag.size)
        assertEquals(5, plan1To8.initialBagBars)

        // 0 -> 8: adds [G] -> 1 brought from bag
        val plan0To8 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '0', '8'))
        )
        assertTrue(plan0To8.reused.isEmpty())
        assertTrue(plan0To8.surplusToBag.isEmpty())
        assertEquals(listOf(SegmentSlot(3, SegmentId.G)), plan0To8.neededFromBag)

        // 7 -> 8: adds [D, E, F, G] -> 4 brought from bag
        val plan7To8 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '7', '8'))
        )
        assertTrue(plan7To8.reused.isEmpty())
        assertTrue(plan7To8.surplusToBag.isEmpty())
        assertEquals(4, plan7To8.neededFromBag.size)

        // 1 -> 2: removes [C], adds [A, D, E, G] -> reuses C->E (same vertical orientation!), brings 3 from bag
        val plan1To2 = engine.buildConservationPlan(
            listOf(SevenSegmentDiffEngine.computeCharTransition(3, '1', '2'))
        )
        assertEquals(1, plan1To2.reused.size)
        assertEquals(SegmentSlot(3, SegmentId.C), plan1To2.reused[0].from)
        assertEquals(SegmentSlot(3, SegmentId.E), plan1To2.reused[0].to)
        assertFalse(plan1To2.reused[0].needsRotation)
        assertTrue(plan1To2.surplusToBag.isEmpty())
        assertEquals(3, plan1To2.neededFromBag.size)
    }

    @Test
    fun conservationPlan_multiDigitRollovers_1259_0959_2359() {
        // 12:59 -> 13:00 in 12h ("12:59" -> " 1:00"):
        // Total lit: 2+5+5+6 = 18 -> 0+2+6+6 = 14 (net -4 => 4 surplus to bag, 0 needed, 4 reused)
        val t1259 = engine.computeTransitions(12, 59, 13, 0, use24Hour = false)
        val p1259 = engine.buildConservationPlan(t1259)
        assertEquals(4, p1259.reused.size)
        assertEquals(4, p1259.surplusToBag.size)
        assertEquals(0, p1259.neededFromBag.size)
        assertTrue(p1259.reused.any { !it.isSameDigit && it.to.digitIndex == 2 })

        // 09:59 -> 10:00 in 24h ("09:59" -> "10:00"):
        // Total lit: 6+6+5+6 = 23 -> 2+6+6+6 = 20 (net -3 => 3 surplus to bag, 0 needed, 4 reused)
        val t0959_24 = engine.computeTransitions(9, 59, 10, 0, use24Hour = true)
        val p0959_24 = engine.buildConservationPlan(t0959_24)
        assertEquals(4, p0959_24.reused.size)
        assertEquals(3, p0959_24.surplusToBag.size)
        assertEquals(0, p0959_24.neededFromBag.size)
        assertTrue(p0959_24.reused.any { it.from.digitIndex == 0 && it.to.digitIndex == 2 })

        // 09:59 -> 10:00 in 12h (" 9:59" -> "10:00"):
        // Total lit: 0+6+5+6 = 17 -> 2+6+6+6 = 20 (net +3 => 0 surplus, 3 needed from bag, 3 reused)
        val t0959_12 = engine.computeTransitions(9, 59, 10, 0, use24Hour = false)
        val p0959_12 = engine.buildConservationPlan(t0959_12)
        assertEquals(3, p0959_12.reused.size)
        assertEquals(0, p0959_12.surplusToBag.size)
        assertEquals(3, p0959_12.neededFromBag.size)

        // 23:59 -> 00:00 in 24h ("23:59" -> "00:00"):
        // Total lit: 5+5+5+6 = 21 -> 6+6+6+6 = 24 (net +3 => 0 surplus, 3 needed from bag, 4 reused)
        val t2359 = engine.computeTransitions(23, 59, 0, 0, use24Hour = true)
        val p2359 = engine.buildConservationPlan(t2359)
        assertEquals(4, p2359.reused.size)
        assertEquals(0, p2359.surplusToBag.size)
        assertEquals(3, p2359.neededFromBag.size)
    }

    @Test
    fun conservationPlan_full1440Minutes_both12hAnd24h_strictBarConservationInvariant() {
        for (use24Hour in listOf(false, true)) {
            for (minuteOfDay in 0 until 1440) {
                val fromH = minuteOfDay / 60
                val fromM = minuteOfDay % 60
                val (toH, toM) = SevenSegmentModel.advanceOneMinute(fromH, fromM)

                val fromChars = SevenSegmentModel.formatClockDigits(fromH, fromM, use24Hour)
                val toChars = SevenSegmentModel.formatClockDigits(toH, toM, use24Hour)
                val fromLitCount = fromChars.sumOf { SevenSegmentModel.segmentsForChar(it).size }
                val toLitCount = toChars.sumOf { SevenSegmentModel.segmentsForChar(it).size }

                val transitions = engine.computeTransitions(fromH, fromM, toH, toM, use24Hour)
                val plan = engine.buildConservationPlan(transitions)

                // Exact global bar conservation law:
                assertEquals(
                    "Conservation mismatch at %02d:%02d (24h=$use24Hour)".format(fromH, fromM),
                    toLitCount,
                    fromLitCount + plan.neededFromBag.size - plan.surplusToBag.size
                )

                // Mutual exclusivity: never bring spares AND stash surplus in the same transition
                assertTrue(
                    "Both surplus and needed non-empty at %02d:%02d".format(fromH, fromM),
                    plan.surplusToBag.isEmpty() || plan.neededFromBag.isEmpty()
                )

                // Exact partition of all removed and added slots
                val allRemoved = transitions.flatMap { tr ->
                    tr.segmentsToRemove.map { SegmentSlot(tr.digitIndex, it) }
                }.toSet()
                val allAdded = transitions.flatMap { tr ->
                    tr.segmentsToAdd.map { SegmentSlot(tr.digitIndex, it) }
                }.toSet()

                val accountedRemoved = (plan.reused.map { it.from } + plan.surplusToBag).toSet()
                val accountedAdded = (plan.reused.map { it.to } + plan.neededFromBag).toSet()

                assertEquals(allRemoved, accountedRemoved)
                assertEquals(allAdded, accountedAdded)
                assertEquals(allRemoved.size, plan.reused.size + plan.surplusToBag.size)
                assertEquals(allAdded.size, plan.reused.size + plan.neededFromBag.size)
            }
        }
    }
}
