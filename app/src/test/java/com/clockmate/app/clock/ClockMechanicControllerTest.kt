package com.clockmate.app.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockMechanicControllerTest {

    private val controller = ClockMechanicController()
    private val diffEngine = SevenSegmentDiffEngine()

    private fun countConservedBars(state: ClockDigitRenderState): Int {
        val lit = state.litSegmentsPerDigit.sumOf { it.size }
        val detaching = state.detachingSegments.size
        val attaching = state.attachingSegments.size
        val carriedPrimary = if (state.primaryMechanic.carriedSegment != null) 1 else 0
        val carriedHelper = if (state.helperMechanic?.carriedSegment != null) 1 else 0
        val bagPrimary = state.primaryMechanic.bagBarCount
        val bagHelper = state.helperMechanic?.bagBarCount ?: 0
        return lit + detaching + attaching + carriedPrimary + carriedHelper + bagPrimary + bagHelper
    }

    private fun totalBagBars(state: ClockDigitRenderState): Int =
        state.primaryMechanic.bagBarCount + (state.helperMechanic?.bagBarCount ?: 0)

    @Test
    fun idleStateBetweenRollovers_hidesMechanicAndShowsExactSegments() {
        val state = controller.evaluate(
            hour24 = 10,
            minute = 41,
            secondFloat = 25.0f,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false
        )

        assertFalse(state.isTransitionActive)
        assertEquals(listOf('1', '0', '4', '1'), state.displayChars)
        assertEquals(MechanicAction.HIDDEN, state.primaryMechanic.action)
        assertFalse(state.primaryMechanic.ladderVisible)
        assertEquals(0, state.primaryMechanic.bagBarCount)
        assertFalse(state.primaryMechanic.bringingSpareBarsIn)
        assertFalse(state.primaryMechanic.carryingLoadedBagOut)
        assertNull(state.helperMechanic)
        assertTrue(state.detachingSegments.isEmpty())
        assertTrue(state.attachingSegments.isEmpty())
        assertEquals(SevenSegmentModel.segmentsForChar('1'), state.litSegmentsPerDigit[3])
    }

    @Test
    fun singleDigitDeficitRollover_1041To1042_bringsThreeSparesAndReusesCtoE() {
        // 1 -> 2: reuses C -> E, brings 3 spares (A, D, G) from off-screen in bag
        val fromLit = SevenSegmentModel.formatClockDigits(10, 41, true)
            .sumOf { SevenSegmentModel.segmentsForChar(it).size }
        val expectedTotalBars = fromLit + 3

        // :52.2 (t = 0.0) -> WALKING_IN from beyond right edge carrying folded ladder + 3 spare bars
        val atEntry = controller.evaluate(10, 41, ClockMechanicController.PRE_ROLL_START_SECOND, true, false, false)
        assertTrue(atEntry.isTransitionActive)
        assertEquals(MechanicAction.WALKING_IN, atEntry.primaryMechanic.action)
        assertEquals(3, atEntry.primaryMechanic.targetDigitIndex)
        assertEquals(1, atEntry.primaryMechanic.edgeTravelMode)
        assertEquals(0f, atEntry.primaryMechanic.edgeTravelFrac, 0.0001f)
        assertTrue(atEntry.primaryMechanic.carryingFoldedLadder)
        assertFalse(atEntry.primaryMechanic.ladderVisible)
        assertFalse(atEntry.primaryMechanic.toolboxVisible)
        assertFalse(atEntry.primaryMechanic.facingRight)
        assertTrue(atEntry.primaryMechanic.bringingSpareBarsIn)
        assertEquals(3, atEntry.primaryMechanic.bagBarCount)
        assertFalse(atEntry.primaryMechanic.carryingLoadedBagOut)
        assertNull(atEntry.helperMechanic)
        assertEquals(SevenSegmentModel.segmentsForChar('1'), atEntry.litSegmentsPerDigit[3])
        assertEquals(expectedTotalBars, countConservedBars(atEntry))

        // Sample across full 9.8s timeline to verify Reuse + InstallFromBag phases, continuous bar conservation,
        // and zero simultaneous ladderVisible && carryingFoldedLadder.
        val observedActions = mutableSetOf<MechanicAction>()
        var sawTransferCtoE = false
        var sawBagDecrement = false
        for (step in 0..97) {
            val t = step * 0.1f
            val s = controller.evaluate(
                hour24 = 10,
                minute = 41,
                secondFloat = 10f,
                use24Hour = true,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = t,
                previewFromTime = 10 to 41,
                previewToTime = 10 to 42
            )
            assertEquals("Bar conservation broken at t=$t", expectedTotalBars, countConservedBars(s))
            assertFalse(
                "Duplicate ladder at t=$t",
                s.primaryMechanic.ladderVisible && s.primaryMechanic.carryingFoldedLadder
            )
            observedActions += s.primaryMechanic.action
            if (s.primaryMechanic.action == MechanicAction.TRANSFERRING_BAR &&
                s.primaryMechanic.carriedSegmentStart == (3 to SegmentId.C) &&
                s.primaryMechanic.carriedSegmentDest == (3 to SegmentId.E)
            ) {
                sawTransferCtoE = true
            }
            if (s.primaryMechanic.action == MechanicAction.FETCHING_FROM_BAG &&
                s.primaryMechanic.bagBarCount < 3
            ) {
                sawBagDecrement = true
            }
        }

        assertTrue(MechanicAction.CLIMBING_LADDER in observedActions)
        assertTrue(MechanicAction.DISASSEMBLING in observedActions)
        assertTrue(MechanicAction.TRANSFERRING_BAR in observedActions)
        assertTrue(MechanicAction.FETCHING_FROM_BAG in observedActions)
        assertTrue(MechanicAction.CARRYING_NEW_BAR in observedActions)
        assertTrue(MechanicAction.ASSEMBLING in observedActions)
        assertTrue(MechanicAction.CELEBRATING in observedActions)
        assertTrue(MechanicAction.WALKING_OUT in observedActions)
        assertTrue("Expected direct C -> E transfer", sawTransferCtoE)
        assertTrue("Expected bag bar count decrement during FETCHING_FROM_BAG", sawBagDecrement)

        // :00.0 (t = 7.8, clock now at 10:42) -> CELEBRATING with exact target segments & empty bag
        val at00 = controller.evaluate(10, 42, 0.0f, true, false, false)
        assertTrue(at00.isTransitionActive)
        assertEquals(MechanicAction.CELEBRATING, at00.primaryMechanic.action)
        assertEquals(0, at00.primaryMechanic.edgeTravelMode)
        assertEquals(1f, at00.primaryMechanic.edgeTravelFrac, 0.0001f)
        assertFalse(at00.primaryMechanic.carryingFoldedLadder)
        assertTrue(at00.primaryMechanic.ladderVisible)
        assertEquals(listOf('1', '0', '4', '2'), at00.displayChars)
        assertEquals(SevenSegmentModel.segmentsForChar('2'), at00.litSegmentsPerDigit[3])
        assertEquals(0, at00.primaryMechanic.bagBarCount)
        assertTrue(at00.detachingSegments.isEmpty())
        assertTrue(at00.attachingSegments.isEmpty())

        // :01.0 (t = 8.8) -> WALKING_OUT toward right edge carrying folded ladder & empty bag
        val at01 = controller.evaluate(10, 42, 1.0f, true, false, false)
        assertEquals(MechanicAction.WALKING_OUT, at01.primaryMechanic.action)
        assertEquals(1, at01.primaryMechanic.edgeTravelMode)
        assertTrue(at01.primaryMechanic.edgeTravelFrac < 1f)
        assertTrue(at01.primaryMechanic.carryingFoldedLadder)
        assertFalse(at01.primaryMechanic.ladderVisible)
        assertFalse(at01.primaryMechanic.toolboxVisible)
        assertTrue(at01.primaryMechanic.facingRight)
        assertEquals(0, at01.primaryMechanic.bagBarCount)
        assertFalse(at01.primaryMechanic.carryingLoadedBagOut)

        // :02.05 -> HIDDEN again
        val at0205 = controller.evaluate(10, 42, 2.05f, true, false, false)
        assertFalse(at0205.isTransitionActive)
        assertEquals(MechanicAction.HIDDEN, at0205.primaryMechanic.action)
    }

    @Test
    fun pureReuseTransition_1002To1003_transfersEtoCDirectlyWithZeroBagBars() {
        // 2 -> 3: pure Reuse of (3, E) -> (3, C), 0 bag bars throughout
        val atEntry = controller.evaluate(10, 2, ClockMechanicController.PRE_ROLL_START_SECOND, true, false, false)
        assertFalse(atEntry.primaryMechanic.bringingSpareBarsIn)
        assertEquals(0, atEntry.primaryMechanic.bagBarCount)

        var sawTransfer = false
        for (step in 15..77) {
            val t = step * 0.1f
            val state = controller.evaluate(
                hour24 = 10,
                minute = 2,
                secondFloat = 10f,
                use24Hour = true,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = t,
                previewFromTime = 10 to 2,
                previewToTime = 10 to 3
            )
            assertEquals(0, state.primaryMechanic.bagBarCount)
            if (state.primaryMechanic.action == MechanicAction.TRANSFERRING_BAR) {
                sawTransfer = true
                assertEquals(3 to SegmentId.E, state.primaryMechanic.carriedSegmentStart)
                assertEquals(3 to SegmentId.C, state.primaryMechanic.carriedSegmentDest)
                assertNotNull(state.primaryMechanic.carriedSegment)
            }
        }
        assertTrue(sawTransfer)

        val at00 = controller.evaluate(10, 3, 0.0f, true, false, false)
        assertEquals(SevenSegmentModel.segmentsForChar('3'), at00.litSegmentsPerDigit[3])
        assertEquals(0, at00.primaryMechanic.bagBarCount)

        val atExit = controller.evaluate(10, 3, 1.0f, true, false, false)
        assertFalse(atExit.primaryMechanic.carryingLoadedBagOut)
        assertEquals(0, atExit.primaryMechanic.bagBarCount)
    }

    @Test
    fun surplusRemovalTransitions_8To9And8To1_stashBarsIntoBagAndCarryLoadedBagOut() {
        // 10:08 -> 10:09: removes E -> stashes 1 bar into bag
        val entry8To9 = controller.evaluate(10, 8, ClockMechanicController.PRE_ROLL_START_SECOND, true, false, false)
        assertFalse(entry8To9.primaryMechanic.bringingSpareBarsIn)
        assertEquals(0, entry8To9.primaryMechanic.bagBarCount)

        val actions8To9 = mutableSetOf<MechanicAction>()
        for (step in 0..97) {
            val t = step * 0.1f
            val state = controller.evaluate(
                hour24 = 10,
                minute = 8,
                secondFloat = 10f,
                use24Hour = true,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = t,
                previewFromTime = 10 to 8,
                previewToTime = 10 to 9
            )
            actions8To9 += state.primaryMechanic.action
        }
        assertTrue(MechanicAction.DISASSEMBLING in actions8To9)
        assertTrue(MechanicAction.CARRYING_OLD_BAR in actions8To9)
        assertTrue(MechanicAction.STASHING_IN_BAG in actions8To9)

        val rollover8To9 = controller.evaluate(10, 9, 0.0f, true, false, false)
        assertEquals(SevenSegmentModel.segmentsForChar('9'), rollover8To9.litSegmentsPerDigit[3])
        assertEquals(1, rollover8To9.primaryMechanic.bagBarCount)

        val exit8To9 = controller.evaluate(10, 9, 1.0f, true, false, false)
        assertEquals(MechanicAction.WALKING_OUT, exit8To9.primaryMechanic.action)
        assertEquals(1, exit8To9.primaryMechanic.bagBarCount)
        assertTrue(exit8To9.primaryMechanic.carryingLoadedBagOut)

        // 10:08 -> 10:01 (preview): removes 5 bars to bag, monotonic bagBarCount 0 -> 5
        var prevBag = 0
        for (step in 0..97) {
            val t = step * 0.1f
            val state = controller.evaluate(
                hour24 = 10,
                minute = 8,
                secondFloat = 10f,
                use24Hour = true,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = t,
                previewFromTime = 10 to 8,
                previewToTime = 10 to 1
            )
            assertTrue("bagBarCount should be monotonically non-decreasing for 8->1", state.primaryMechanic.bagBarCount >= prevBag)
            prevBag = state.primaryMechanic.bagBarCount
        }
        assertEquals(5, prevBag)

        val exit8To1 = controller.evaluate(
            hour24 = 10,
            minute = 8,
            secondFloat = 10f,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false,
            previewElapsedSec = 9.0f,
            previewFromTime = 10 to 8,
            previewToTime = 10 to 1
        )
        assertEquals(5, exit8To1.primaryMechanic.bagBarCount)
        assertTrue(exit8To1.primaryMechanic.carryingLoadedBagOut)
        assertEquals(SevenSegmentModel.segmentsForChar('1'), exit8To1.litSegmentsPerDigit[3])
    }

    @Test
    fun pureDeficitAdditions_0To8And7To8_enterWithExactSparesAndFetchFromBag() {
        // 10:00 -> 10:08 (0 -> 8: brings 1 spare G)
        val entry0To8 = controller.evaluate(
            hour24 = 10,
            minute = 0,
            secondFloat = 10f,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false,
            previewElapsedSec = 0.0f,
            previewFromTime = 10 to 0,
            previewToTime = 10 to 8
        )
        assertTrue(entry0To8.primaryMechanic.bringingSpareBarsIn)
        assertEquals(1, entry0To8.primaryMechanic.bagBarCount)

        val actions0To8 = mutableSetOf<MechanicAction>()
        for (step in 15..77) {
            val state = controller.evaluate(
                hour24 = 10,
                minute = 0,
                secondFloat = 10f,
                use24Hour = true,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = step * 0.1f,
                previewFromTime = 10 to 0,
                previewToTime = 10 to 8
            )
            actions0To8 += state.primaryMechanic.action
            assertTrue("0->8 should never detach any segment", state.detachingSegments.isEmpty())
        }
        assertTrue(MechanicAction.FETCHING_FROM_BAG in actions0To8)
        assertTrue(MechanicAction.CARRYING_NEW_BAR in actions0To8)
        assertTrue(MechanicAction.ASSEMBLING in actions0To8)

        val done0To8 = controller.evaluate(
            hour24 = 10,
            minute = 0,
            secondFloat = 10f,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false,
            previewElapsedSec = ClockMechanicController.CHOREOGRAPHY_ROLLOVER_SEC,
            previewFromTime = 10 to 0,
            previewToTime = 10 to 8
        )
        assertEquals(SevenSegmentModel.segmentsForChar('8'), done0To8.litSegmentsPerDigit[3])
        assertEquals(0, done0To8.primaryMechanic.bagBarCount)

        // 10:07 -> 10:08 (7 -> 8: brings 4 spares D, E, F, G)
        val entry7To8 = controller.evaluate(10, 7, ClockMechanicController.PRE_ROLL_START_SECOND, true, false, false)
        assertTrue(entry7To8.primaryMechanic.bringingSpareBarsIn)
        assertEquals(4, entry7To8.primaryMechanic.bagBarCount)

        val done7To8 = controller.evaluate(10, 8, 0.0f, true, false, false)
        assertEquals(SevenSegmentModel.segmentsForChar('8'), done7To8.litSegmentsPerDigit[3])
        assertEquals(0, done7To8.primaryMechanic.bagBarCount)
    }

    @Test
    fun multiDigitRollover_1259To0100_12HourMode_conservesAllBarsAndStashes4Surplus() {
        // 12:59 -> 13:00 in 12h displays "12:59" -> " 1:00": 18 lit -> 14 lit (4 surplus stashed by helper!)
        val atEntry = controller.evaluate(
            12,
            59,
            ClockMechanicController.PRE_ROLL_START_SECOND,
            use24Hour = false,
            isAlarmRinging = false,
            isAlarmSnoozed = false
        )
        assertTrue(atEntry.isTransitionActive)
        assertNotNull(atEntry.helperMechanic)
        assertTrue(atEntry.helperMechanic!!.isHelper)
        assertFalse(atEntry.primaryMechanic.isHelper)
        assertEquals(MechanicAction.WALKING_IN, atEntry.helperMechanic!!.action)
        assertEquals(-1, atEntry.helperMechanic!!.edgeTravelMode)
        assertEquals(0f, atEntry.helperMechanic!!.edgeTravelFrac, 0.0001f)
        assertTrue(atEntry.helperMechanic!!.carryingFoldedLadder)
        assertFalse(atEntry.helperMechanic!!.ladderVisible)
        assertFalse(atEntry.helperMechanic!!.toolboxVisible)
        assertTrue(atEntry.helperMechanic!!.facingRight)
        assertEquals(1, atEntry.primaryMechanic.edgeTravelMode)
        assertEquals(0f, atEntry.primaryMechanic.edgeTravelFrac, 0.0001f)
        assertTrue(atEntry.primaryMechanic.carryingFoldedLadder)
        assertFalse(atEntry.primaryMechanic.ladderVisible)
        assertFalse(atEntry.primaryMechanic.toolboxVisible)
        assertFalse(atEntry.primaryMechanic.facingRight)
        assertEquals(0, totalBagBars(atEntry))
        assertFalse(atEntry.primaryMechanic.bringingSpareBarsIn)
        assertFalse(atEntry.helperMechanic!!.bringingSpareBarsIn)

        // At rollover 13:00:00.0 (" 1:00"), all 4 digits match target and 4 surplus bars are in bag/cart
        val at00 = controller.evaluate(13, 0, 0.0f, use24Hour = false, isAlarmRinging = false, isAlarmSnoozed = false)
        assertEquals(listOf(' ', '1', '0', '0'), at00.displayChars)
        assertEquals(emptySet<SegmentId>(), at00.litSegmentsPerDigit[0])
        assertEquals(SevenSegmentModel.segmentsForChar('1'), at00.litSegmentsPerDigit[1])
        assertEquals(SevenSegmentModel.segmentsForChar('0'), at00.litSegmentsPerDigit[2])
        assertEquals(SevenSegmentModel.segmentsForChar('0'), at00.litSegmentsPerDigit[3])
        assertEquals(MechanicAction.CELEBRATING, at00.primaryMechanic.action)
        assertEquals(MechanicAction.CELEBRATING, at00.helperMechanic!!.action)
        assertEquals(4, totalBagBars(at00))

        // Exit at :01.0 (t = 8.8) -> helper wheels loaded cart off-screen left with 4 bars
        val at01 = controller.evaluate(13, 0, 1.0f, use24Hour = false, isAlarmRinging = false, isAlarmSnoozed = false)
        assertEquals(4, totalBagBars(at01))
        assertTrue(at01.helperMechanic!!.carryingLoadedBagOut)
        assertEquals(-1, at01.helperMechanic!!.edgeTravelMode)
        assertTrue(at01.helperMechanic!!.carryingFoldedLadder)
        assertFalse(at01.helperMechanic!!.ladderVisible)
        assertFalse(at01.helperMechanic!!.toolboxVisible)
        assertFalse(at01.helperMechanic!!.facingRight)
        assertEquals(1, at01.primaryMechanic.edgeTravelMode)
        assertTrue(at01.primaryMechanic.carryingFoldedLadder)
        assertFalse(at01.primaryMechanic.ladderVisible)
        assertFalse(at01.primaryMechanic.toolboxVisible)
        assertTrue(at01.primaryMechanic.facingRight)
    }

    @Test
    fun multiDigitRollover_2359To0000_24HourMode_bringsThreeSparesAcrossCrew() {
        // 23:59 -> 00:00 in 24h: 21 lit -> 24 lit (3 spares brought in across crew!)
        val atEntry = controller.evaluate(
            23,
            59,
            ClockMechanicController.PRE_ROLL_START_SECOND,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false
        )
        assertTrue(atEntry.isTransitionActive)
        assertNotNull(atEntry.helperMechanic)
        assertEquals(3, totalBagBars(atEntry))
        assertTrue(atEntry.primaryMechanic.bringingSpareBarsIn)
        assertTrue(atEntry.helperMechanic!!.bringingSpareBarsIn)

        val at00 = controller.evaluate(0, 0, 0.0f, use24Hour = true, isAlarmRinging = false, isAlarmSnoozed = false)
        assertEquals(listOf('0', '0', '0', '0'), at00.displayChars)
        for (i in 0..3) {
            assertEquals(SevenSegmentModel.segmentsForChar('0'), at00.litSegmentsPerDigit[i])
        }
        assertEquals(0, totalBagBars(at00))
        assertTrue(at00.detachingSegments.isEmpty())
        assertTrue(at00.attachingSegments.isEmpty())
    }

    @Test
    fun multiDigitRollover_0859To0900_singleCrossSideHelperTaskHasZeroCollision() {
        // 08:59 -> 09:00: helper moves single bar (1, E) -> (2, E); primary reuses on digits 2 & 3.
        val fromLit = SevenSegmentModel.formatClockDigits(8, 59, true)
            .sumOf { SevenSegmentModel.segmentsForChar(it).size }
        for (step in 0..97) {
            val t = step * 0.1f
            val state = controller.evaluate(
                hour24 = 8,
                minute = 59,
                secondFloat = 10f,
                use24Hour = true,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = t,
                previewFromTime = 8 to 59,
                previewToTime = 9 to 0
            )
            assertNotNull(state.helperMechanic)
            assertEquals("Conservation failed at t=$t for 08:59->09:00", fromLit, countConservedBars(state))
            assertFalse(
                "Primary duplicate ladder at t=$t",
                state.primaryMechanic.ladderVisible && state.primaryMechanic.carryingFoldedLadder
            )
            assertFalse(
                "Helper duplicate ladder at t=$t",
                state.helperMechanic!!.ladderVisible && state.helperMechanic!!.carryingFoldedLadder
            )
        }
    }

    @Test
    fun offScreenEntryAndExit_zeroMidWalkPopInAndZeroDuplicateLadderAcrossAllPhases() {
        data class Scenario(
            val label: String,
            val from: Pair<Int, Int>,
            val to: Pair<Int, Int>,
            val use24Hour: Boolean,
            val expectHelper: Boolean
        )

        val scenarios = listOf(
            Scenario("10:41->10:42 (top-ending single)", 10 to 41, 10 to 42, true, false),
            Scenario("10:08->10:09 (floor-ending surplus single)", 10 to 8, 10 to 9, true, false),
            Scenario("12:59->01:00 (12h multi-digit surplus)", 12 to 59, 13 to 0, false, true),
            Scenario("23:59->00:00 (24h multi-digit deficit)", 23 to 59, 0 to 0, true, true)
        )

        fun assertActorOffScreenStart(label: String, actor: MechanicActorState, expectedMode: Int) {
            assertEquals("$label entry edgeTravelMode", expectedMode, actor.edgeTravelMode)
            assertTrue("$label entry edgeTravelMode != 0", actor.edgeTravelMode != 0)
            assertEquals("$label entry edgeTravelFrac", 0f, actor.edgeTravelFrac, 0.0001f)
            assertTrue("$label entry carryingFoldedLadder", actor.carryingFoldedLadder)
            assertFalse("$label entry ladderVisible", actor.ladderVisible)
            assertFalse("$label entry toolboxVisible", actor.toolboxVisible)
        }

        fun assertActorOffScreenEnd(label: String, actor: MechanicActorState, expectedMode: Int) {
            assertEquals("$label exit edgeTravelMode", expectedMode, actor.edgeTravelMode)
            assertTrue("$label exit edgeTravelMode != 0", actor.edgeTravelMode != 0)
            assertTrue(
                "$label exit edgeTravelFrac expected < 0.05f, got ${actor.edgeTravelFrac}",
                actor.edgeTravelFrac in 0f..0.0499f
            )
            assertTrue("$label exit carryingFoldedLadder", actor.carryingFoldedLadder)
            assertFalse("$label exit ladderVisible", actor.ladderVisible)
            assertFalse("$label exit toolboxVisible", actor.toolboxVisible)
        }

        for (sc in scenarios) {
            val transitions = diffEngine.computeTransitions(
                sc.from.first, sc.from.second, sc.to.first, sc.to.second, sc.use24Hour
            )
            val plan = diffEngine.buildConservationPlan(transitions)
            val targetChars = SevenSegmentModel.formatClockDigits(sc.to.first, sc.to.second, sc.use24Hour)
            val targetSegments = targetChars.map { SevenSegmentModel.segmentsForChar(it) }

            // 1) Entry start at t = 0f
            val atStart = controller.evaluate(
                hour24 = sc.from.first,
                minute = sc.from.second,
                secondFloat = 10f,
                use24Hour = sc.use24Hour,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = 0f,
                previewFromTime = sc.from,
                previewToTime = sc.to
            )
            assertActorOffScreenStart("${sc.label} primary", atStart.primaryMechanic, 1)
            if (sc.expectHelper) {
                assertNotNull(atStart.helperMechanic)
                assertActorOffScreenStart("${sc.label} helper", atStart.helperMechanic!!, -1)
            }

            // 2) Mid-entry walk (t = 0.60f): still carrying folded ladder, ZERO mid-walk pop-in!
            val midEntry = controller.evaluate(
                hour24 = sc.from.first,
                minute = sc.from.second,
                secondFloat = 10f,
                use24Hour = sc.use24Hour,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = 0.60f,
                previewFromTime = sc.from,
                previewToTime = sc.to
            )
            assertEquals(1, midEntry.primaryMechanic.edgeTravelMode)
            assertTrue(midEntry.primaryMechanic.edgeTravelFrac in 0.1f..0.9f)
            assertTrue(midEntry.primaryMechanic.carryingFoldedLadder)
            assertFalse(midEntry.primaryMechanic.ladderVisible)
            assertFalse(midEntry.primaryMechanic.toolboxVisible)

            // 3) Setup beat right at target digit (t = 1.30f in 1.20..1.45): arrived, sets down bag & hooks ladder
            val setupBeat = controller.evaluate(
                hour24 = sc.from.first,
                minute = sc.from.second,
                secondFloat = 10f,
                use24Hour = sc.use24Hour,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = 1.30f,
                previewFromTime = sc.from,
                previewToTime = sc.to
            )
            assertEquals(0, setupBeat.primaryMechanic.edgeTravelMode)
            assertEquals(1f, setupBeat.primaryMechanic.edgeTravelFrac, 0.0001f)
            assertFalse(setupBeat.primaryMechanic.carryingFoldedLadder)
            assertTrue(setupBeat.primaryMechanic.ladderVisible)
            assertTrue(setupBeat.primaryMechanic.toolboxVisible)

            // 4) Dense sweep across entire timeline: zero duplicate ladder & valid bounds on every frame
            val totalSteps = (ClockMechanicController.CHOREOGRAPHY_TOTAL_SEC * 50f).toInt()
            for (step in 0 until totalSteps) {
                val t = step * 0.02f
                val state = controller.evaluate(
                    hour24 = sc.from.first,
                    minute = sc.from.second,
                    secondFloat = 10f,
                    use24Hour = sc.use24Hour,
                    isAlarmRinging = false,
                    isAlarmSnoozed = false,
                    previewElapsedSec = t,
                    previewFromTime = sc.from,
                    previewToTime = sc.to
                )
                val actors = listOfNotNull(state.primaryMechanic, state.helperMechanic)
                for (actor in actors) {
                    assertFalse(
                        "${sc.label} duplicate ladder at t=$t (helper=${actor.isHelper})",
                        actor.ladderVisible && actor.carryingFoldedLadder
                    )
                    assertTrue(
                        "${sc.label} edgeTravelFrac out of bounds at t=$t: ${actor.edgeTravelFrac}",
                        actor.edgeTravelFrac in 0f..1f
                    )
                    assertFalse(
                        "${sc.label} simultaneous floor toolbox + carried outgoing bag at t=$t",
                        actor.toolboxVisible && actor.carryingLoadedBagOut
                    )
                    assertFalse(
                        "${sc.label} simultaneous floor toolbox + carried incoming bag at t=$t",
                        actor.toolboxVisible && actor.bringingSpareBarsIn
                    )
                }
            }

            // 5) Exact rollover at t = CHOREOGRAPHY_ROLLOVER_SEC (7.8f)
            val atRollover = controller.evaluate(
                hour24 = sc.from.first,
                minute = sc.from.second,
                secondFloat = 10f,
                use24Hour = sc.use24Hour,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = ClockMechanicController.CHOREOGRAPHY_ROLLOVER_SEC,
                previewFromTime = sc.from,
                previewToTime = sc.to
            )
            assertEquals(targetChars, atRollover.displayChars)
            assertEquals(targetSegments, atRollover.litSegmentsPerDigit)
            assertEquals(plan.surplusToBag.size, totalBagBars(atRollover))
            assertEquals(0, atRollover.primaryMechanic.edgeTravelMode)
            assertEquals(1f, atRollover.primaryMechanic.edgeTravelFrac, 0.0001f)

            // 6) Just before exit finishes at t = CHOREOGRAPHY_TOTAL_SEC - 0.01f
            val nearExitEnd = controller.evaluate(
                hour24 = sc.from.first,
                minute = sc.from.second,
                secondFloat = 10f,
                use24Hour = sc.use24Hour,
                isAlarmRinging = false,
                isAlarmSnoozed = false,
                previewElapsedSec = ClockMechanicController.CHOREOGRAPHY_TOTAL_SEC - 0.01f,
                previewFromTime = sc.from,
                previewToTime = sc.to
            )
            assertEquals(targetChars, nearExitEnd.displayChars)
            assertEquals(targetSegments, nearExitEnd.litSegmentsPerDigit)
            assertEquals(plan.surplusToBag.size, totalBagBars(nearExitEnd))
            assertActorOffScreenEnd("${sc.label} primary", nearExitEnd.primaryMechanic, 1)
            if (sc.expectHelper) {
                assertNotNull(nearExitEnd.helperMechanic)
                assertActorOffScreenEnd("${sc.label} helper", nearExitEnd.helperMechanic!!, -1)
            }
        }
    }

    @Test
    fun full1440Minutes_both12hAnd24h_exactConservationAndTargetAtRolloverAndExit() {
        val sampleSeconds = floatArrayOf(52.2f, 53.0f, 53.5f, 54.5f, 55.8f, 57.0f, 58.2f, 59.5f)

        for (use24Hour in listOf(false, true)) {
            for (minuteOfDay in 0 until 1440) {
                val fromH = minuteOfDay / 60
                val fromM = minuteOfDay % 60
                val (toH, toM) = SevenSegmentModel.advanceOneMinute(fromH, fromM)

                val fromChars = SevenSegmentModel.formatClockDigits(fromH, fromM, use24Hour)
                val toChars = SevenSegmentModel.formatClockDigits(toH, toM, use24Hour)
                val fromLitCount = fromChars.sumOf { SevenSegmentModel.segmentsForChar(it).size }
                val toLitCount = toChars.sumOf { SevenSegmentModel.segmentsForChar(it).size }

                val transitions = diffEngine.computeTransitions(fromH, fromM, toH, toM, use24Hour)
                val plan = diffEngine.buildConservationPlan(transitions)

                // 1) Mathematical conservation law
                assertEquals(
                    "Plan conservation failed at %02d:%02d (24h=$use24Hour)".format(fromH, fromM),
                    toLitCount,
                    fromLitCount + plan.neededFromBag.size - plan.surplusToBag.size
                )

                val expectedUniverseBars = fromLitCount + plan.neededFromBag.size

                // 2) Entry (:52.2, t = 0.0): crew enters off-screen with folded ladder & exact deficit spares
                val entry = controller.evaluate(
                    fromH,
                    fromM,
                    ClockMechanicController.PRE_ROLL_START_SECOND,
                    use24Hour,
                    false,
                    false
                )
                assertEquals(
                    "Entry bag count mismatch at %02d:%02d (24h=$use24Hour)".format(fromH, fromM),
                    plan.neededFromBag.size,
                    totalBagBars(entry)
                )
                assertTrue(entry.primaryMechanic.edgeTravelMode != 0)
                assertEquals(0f, entry.primaryMechanic.edgeTravelFrac, 0.0001f)
                assertTrue(entry.primaryMechanic.carryingFoldedLadder)
                assertFalse(entry.primaryMechanic.ladderVisible)
                assertFalse(entry.primaryMechanic.toolboxVisible)
                val anyBringingIn = entry.primaryMechanic.bringingSpareBarsIn ||
                    (entry.helperMechanic?.bringingSpareBarsIn == true)
                assertEquals(
                    "bringingSpareBarsIn mismatch at %02d:%02d (24h=$use24Hour)".format(fromH, fromM),
                    plan.neededFromBag.isNotEmpty(),
                    anyBringingIn
                )

                // 3) Frame-by-frame conservation & zero duplicate ladder across pre-roll timeline
                for (sec in sampleSeconds) {
                    val sample = controller.evaluate(fromH, fromM, sec, use24Hour, false, false)
                    assertEquals(
                        "Mid-transition bar leak at %02d:%02d:%05.2f (24h=$use24Hour)".format(fromH, fromM, sec),
                        expectedUniverseBars,
                        countConservedBars(sample)
                    )
                    assertFalse(sample.primaryMechanic.ladderVisible && sample.primaryMechanic.carryingFoldedLadder)
                    sample.helperMechanic?.let { helper ->
                        assertFalse(helper.ladderVisible && helper.carryingFoldedLadder)
                    }
                }

                // 4) Exact target segments & bag count at rollover t = 7.8 (:00.0)
                val atRollover = controller.evaluate(toH, toM, 0.0f, use24Hour, false, false)
                assertEquals(toChars, atRollover.displayChars)
                assertEquals(
                    "Target segments mismatch at rollover to %02d:%02d (24h=$use24Hour)".format(toH, toM),
                    toChars.map { SevenSegmentModel.segmentsForChar(it) },
                    atRollover.litSegmentsPerDigit
                )
                assertTrue(atRollover.detachingSegments.isEmpty())
                assertTrue(atRollover.attachingSegments.isEmpty())
                assertEquals(
                    "Rollover bagBarCount mismatch at %02d:%02d (24h=$use24Hour)".format(toH, toM),
                    plan.surplusToBag.size,
                    totalBagBars(atRollover)
                )
                assertEquals(expectedUniverseBars, countConservedBars(atRollover))

                // 5) Exit (:01.0, t = 8.8): bagBarCount matches surplusToBag.size & carryingLoadedBagOut
                val atExit = controller.evaluate(toH, toM, 1.0f, use24Hour, false, false)
                assertEquals(
                    "Exit bagBarCount mismatch at %02d:%02d (24h=$use24Hour)".format(toH, toM),
                    plan.surplusToBag.size,
                    totalBagBars(atExit)
                )
                val anyCarryingOut = atExit.primaryMechanic.carryingLoadedBagOut ||
                    (atExit.helperMechanic?.carryingLoadedBagOut == true)
                assertEquals(
                    "carryingLoadedBagOut mismatch at %02d:%02d (24h=$use24Hour)".format(toH, toM),
                    plan.surplusToBag.isNotEmpty(),
                    anyCarryingOut
                )

                // 6) Exit completion (:01.99, t = 9.79): mechanics completely off-screen carrying folded ladder
                val nearExitEnd = controller.evaluate(
                    toH,
                    toM,
                    ClockMechanicController.POST_ROLL_END_SECOND - 0.01f,
                    use24Hour,
                    false,
                    false
                )
                assertEquals(plan.surplusToBag.size, totalBagBars(nearExitEnd))
                assertTrue(nearExitEnd.primaryMechanic.edgeTravelMode != 0)
                assertTrue(nearExitEnd.primaryMechanic.edgeTravelFrac < 0.05f)
                assertTrue(nearExitEnd.primaryMechanic.carryingFoldedLadder)
                assertFalse(nearExitEnd.primaryMechanic.ladderVisible)
                assertFalse(nearExitEnd.primaryMechanic.toolboxVisible)
            }
        }
    }

    @Test
    fun previewBeyondTotalDuration_settlesToTargetTimeAndHidesMechanic() {
        val settled = controller.evaluate(
            hour24 = 10,
            minute = 41,
            secondFloat = 20f,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false,
            previewElapsedSec = ClockMechanicController.CHOREOGRAPHY_TOTAL_SEC,
            previewFromTime = 10 to 41,
            previewToTime = 10 to 42
        )

        assertFalse(settled.isTransitionActive)
        assertEquals(MechanicAction.HIDDEN, settled.primaryMechanic.action)
        assertEquals(listOf('1', '0', '4', '2'), settled.displayChars)
        assertEquals(SevenSegmentModel.segmentsForChar('2'), settled.litSegmentsPerDigit[3])
    }

    @Test
    fun alarmRingingState_bangsWrenchWithSparks() {
        val state = controller.evaluate(
            hour24 = 6,
            minute = 30,
            secondFloat = 15.2f,
            use24Hour = false,
            isAlarmRinging = true,
            isAlarmSnoozed = false
        )

        assertFalse(state.isTransitionActive)
        assertEquals(MechanicAction.ALARM_BANGING, state.primaryMechanic.action)
        assertTrue(state.primaryMechanic.ladderVisible)
        assertFalse(state.primaryMechanic.carryingFoldedLadder)
        assertTrue(state.primaryMechanic.showSparks)
        assertTrue(state.primaryMechanic.climbProgress > 0.5f)
        assertNull(state.helperMechanic)
    }

    @Test
    fun alarmSnoozedState_leansOnLadderOutsideRollover_butPerformsRolloverAt56s() {
        val snoozedIdle = controller.evaluate(
            hour24 = 6,
            minute = 32,
            secondFloat = 20.0f,
            use24Hour = false,
            isAlarmRinging = false,
            isAlarmSnoozed = true
        )
        assertEquals(MechanicAction.ALARM_SNOOZE_LEAN, snoozedIdle.primaryMechanic.action)
        assertTrue(snoozedIdle.primaryMechanic.ladderVisible)
        assertFalse(snoozedIdle.primaryMechanic.carryingFoldedLadder)
        assertEquals(0f, snoozedIdle.primaryMechanic.climbProgress, 0.001f)
        assertFalse(snoozedIdle.primaryMechanic.showSparks)

        // During minute rollover, mechanic still actively updates the clock digits cleanly
        val snoozedRollover = controller.evaluate(
            hour24 = 6,
            minute = 32,
            secondFloat = 56.0f,
            use24Hour = false,
            isAlarmRinging = false,
            isAlarmSnoozed = true
        )
        assertTrue(snoozedRollover.isTransitionActive)
        assertTrue(snoozedRollover.primaryMechanic.action != MechanicAction.ALARM_SNOOZE_LEAN)
        assertTrue(snoozedRollover.primaryMechanic.action != MechanicAction.HIDDEN)
    }
}
