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

        // :53.0 (t = 0.0) -> WALKING_IN carrying 3 spare bars (entering from right -> facing left)
        val at53 = controller.evaluate(10, 41, 53.0f, true, false, false)
        assertTrue(at53.isTransitionActive)
        assertEquals(MechanicAction.WALKING_IN, at53.primaryMechanic.action)
        assertEquals(3, at53.primaryMechanic.targetDigitIndex)
        assertTrue(at53.primaryMechanic.normalizedX > 1.0f)
        assertFalse(at53.primaryMechanic.facingRight)
        assertTrue(at53.primaryMechanic.bringingSpareBarsIn)
        assertEquals(3, at53.primaryMechanic.bagBarCount)
        assertFalse(at53.primaryMechanic.carryingLoadedBagOut)
        assertNull(at53.helperMechanic)
        assertEquals(SevenSegmentModel.segmentsForChar('1'), at53.litSegmentsPerDigit[3])
        assertEquals(expectedTotalBars, countConservedBars(at53))

        // Sample across work window to verify Reuse + InstallFromBag phases & continuous bar conservation
        val observedActions = mutableSetOf<MechanicAction>()
        var sawTransferCtoE = false
        var sawBagDecrement = false
        for (step in 0..83) {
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

        // :00.0 (t = 7.0, clock now at 10:42) -> CELEBRATING with exact target segments & empty bag
        val at00 = controller.evaluate(10, 42, 0.0f, true, false, false)
        assertTrue(at00.isTransitionActive)
        assertEquals(MechanicAction.CELEBRATING, at00.primaryMechanic.action)
        assertEquals(listOf('1', '0', '4', '2'), at00.displayChars)
        assertEquals(SevenSegmentModel.segmentsForChar('2'), at00.litSegmentsPerDigit[3])
        assertEquals(0, at00.primaryMechanic.bagBarCount)
        assertTrue(at00.detachingSegments.isEmpty())
        assertTrue(at00.attachingSegments.isEmpty())

        // :01.0 (t = 8.0) -> WALKING_OUT with empty bag (exiting right -> facing right)
        val at01 = controller.evaluate(10, 42, 1.0f, true, false, false)
        assertEquals(MechanicAction.WALKING_OUT, at01.primaryMechanic.action)
        assertTrue(at01.primaryMechanic.facingRight)
        assertEquals(0, at01.primaryMechanic.bagBarCount)
        assertFalse(at01.primaryMechanic.carryingLoadedBagOut)

        // :01.5 -> HIDDEN again
        val at015 = controller.evaluate(10, 42, 1.5f, true, false, false)
        assertFalse(at015.isTransitionActive)
        assertEquals(MechanicAction.HIDDEN, at015.primaryMechanic.action)
    }

    @Test
    fun pureReuseTransition_1002To1003_transfersEtoCDirectlyWithZeroBagBars() {
        // 2 -> 3: pure Reuse of (3, E) -> (3, C), 0 bag bars throughout
        val atEntry = controller.evaluate(10, 2, 53.0f, true, false, false)
        assertFalse(atEntry.primaryMechanic.bringingSpareBarsIn)
        assertEquals(0, atEntry.primaryMechanic.bagBarCount)

        var sawTransfer = false
        for (step in 10..69) {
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
        val entry8To9 = controller.evaluate(10, 8, 53.0f, true, false, false)
        assertFalse(entry8To9.primaryMechanic.bringingSpareBarsIn)
        assertEquals(0, entry8To9.primaryMechanic.bagBarCount)

        val actions8To9 = mutableSetOf<MechanicAction>()
        for (step in 0..83) {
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
        for (step in 0..83) {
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
            previewElapsedSec = 8.0f,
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
        for (step in 10..69) {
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
            previewElapsedSec = 7.0f,
            previewFromTime = 10 to 0,
            previewToTime = 10 to 8
        )
        assertEquals(SevenSegmentModel.segmentsForChar('8'), done0To8.litSegmentsPerDigit[3])
        assertEquals(0, done0To8.primaryMechanic.bagBarCount)

        // 10:07 -> 10:08 (7 -> 8: brings 4 spares D, E, F, G)
        val entry7To8 = controller.evaluate(10, 7, 53.0f, true, false, false)
        assertTrue(entry7To8.primaryMechanic.bringingSpareBarsIn)
        assertEquals(4, entry7To8.primaryMechanic.bagBarCount)

        val done7To8 = controller.evaluate(10, 8, 0.0f, true, false, false)
        assertEquals(SevenSegmentModel.segmentsForChar('8'), done7To8.litSegmentsPerDigit[3])
        assertEquals(0, done7To8.primaryMechanic.bagBarCount)
    }

    @Test
    fun multiDigitRollover_1259To0100_12HourMode_conservesAllBarsAndStashes4Surplus() {
        // 12:59 -> 13:00 in 12h displays "12:59" -> " 1:00": 18 lit -> 14 lit (4 surplus stashed by helper!)
        val at53 = controller.evaluate(12, 59, 53.0f, use24Hour = false, isAlarmRinging = false, isAlarmSnoozed = false)
        assertTrue(at53.isTransitionActive)
        assertNotNull(at53.helperMechanic)
        assertTrue(at53.helperMechanic!!.isHelper)
        assertFalse(at53.primaryMechanic.isHelper)
        assertEquals(MechanicAction.WALKING_IN, at53.helperMechanic!!.action)
        assertTrue(at53.helperMechanic!!.normalizedX < 0f)
        assertTrue(at53.helperMechanic!!.facingRight)
        assertTrue(at53.primaryMechanic.normalizedX > 1f)
        assertFalse(at53.primaryMechanic.facingRight)
        assertEquals(0, totalBagBars(at53))
        assertFalse(at53.primaryMechanic.bringingSpareBarsIn)
        assertFalse(at53.helperMechanic!!.bringingSpareBarsIn)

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

        // Exit at :01.0 -> helper wheels loaded cart off-screen left with 4 bars
        val at01 = controller.evaluate(13, 0, 1.0f, use24Hour = false, isAlarmRinging = false, isAlarmSnoozed = false)
        assertEquals(4, totalBagBars(at01))
        assertTrue(at01.helperMechanic!!.carryingLoadedBagOut)
        assertFalse(at01.helperMechanic!!.facingRight)
        assertTrue(at01.primaryMechanic.facingRight)
    }

    @Test
    fun multiDigitRollover_2359To0000_24HourMode_bringsThreeSparesAcrossCrew() {
        // 23:59 -> 00:00 in 24h: 21 lit -> 24 lit (3 spares brought in across crew!)
        val at53 = controller.evaluate(23, 59, 53.0f, use24Hour = true, isAlarmRinging = false, isAlarmSnoozed = false)
        assertTrue(at53.isTransitionActive)
        assertNotNull(at53.helperMechanic)
        assertEquals(3, totalBagBars(at53))
        assertTrue(at53.primaryMechanic.bringingSpareBarsIn)
        assertTrue(at53.helperMechanic!!.bringingSpareBarsIn)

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
        for (step in 0..83) {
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
        }
    }

    @Test
    fun full1440Minutes_both12hAnd24h_exactConservationAndTargetAtRolloverAndExit() {
        val sampleSeconds = floatArrayOf(53.0f, 54.25f, 55.5f, 56.75f, 57.5f, 58.5f, 59.5f)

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

                // 2) Entry (:53.0): crew enters with exact deficit spares in bags
                val entry = controller.evaluate(fromH, fromM, 53.0f, use24Hour, false, false)
                assertEquals(
                    "Entry bag count mismatch at %02d:%02d (24h=$use24Hour)".format(fromH, fromM),
                    plan.neededFromBag.size,
                    totalBagBars(entry)
                )
                val anyBringingIn = entry.primaryMechanic.bringingSpareBarsIn ||
                    (entry.helperMechanic?.bringingSpareBarsIn == true)
                assertEquals(
                    "bringingSpareBarsIn mismatch at %02d:%02d (24h=$use24Hour)".format(fromH, fromM),
                    plan.neededFromBag.isNotEmpty(),
                    anyBringingIn
                )

                // 3) Frame-by-frame conservation across pre-roll timeline
                for (sec in sampleSeconds) {
                    val sample = controller.evaluate(fromH, fromM, sec, use24Hour, false, false)
                    assertEquals(
                        "Mid-transition bar leak at %02d:%02d:%05.2f (24h=$use24Hour)".format(fromH, fromM, sec),
                        expectedUniverseBars,
                        countConservedBars(sample)
                    )
                }

                // 4) Exact target segments & bag count at rollover t = 7.0 (:00.0)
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

                // 5) Exit (:01.0, t = 8.0): bagBarCount matches surplusToBag.size & carryingLoadedBagOut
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
            previewElapsedSec = 8.4f,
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
