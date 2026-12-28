package com.clockmate.app.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockMechanicControllerTest {

    private val controller = ClockMechanicController()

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
        assertNull(state.helperMechanic)
        assertTrue(state.detachingSegments.isEmpty())
        assertTrue(state.attachingSegments.isEmpty())
        assertEquals(SevenSegmentModel.segmentsForChar('1'), state.litSegmentsPerDigit[3])
    }

    @Test
    fun singleDigitPreRollTimeline_1041To1042() {
        // :53.0 -> WALKING_IN starts from right side
        val at53 = controller.evaluate(10, 41, 53.0f, true, false, false)
        assertTrue(at53.isTransitionActive)
        assertEquals(MechanicAction.WALKING_IN, at53.primaryMechanic.action)
        assertEquals(3, at53.primaryMechanic.targetDigitIndex)
        assertTrue(at53.primaryMechanic.normalizedX > 1.0f)
        assertNull(at53.helperMechanic)
        assertEquals(SevenSegmentModel.segmentsForChar('1'), at53.litSegmentsPerDigit[3])

        // :54.5 (t = 1.5s) -> CLIMBING_LADDER
        val at545 = controller.evaluate(10, 41, 54.5f, true, false, false)
        assertEquals(MechanicAction.CLIMBING_LADDER, at545.primaryMechanic.action)
        assertTrue(at545.primaryMechanic.ladderVisible)
        assertTrue(at545.primaryMechanic.climbProgress in 0.1f..0.95f)

        // :56.0 (t = 3.0s) -> DISASSEMBLING segment C from '1' -> '2'
        val at56 = controller.evaluate(10, 41, 56.0f, true, false, false)
        assertEquals(MechanicAction.DISASSEMBLING, at56.primaryMechanic.action)
        assertTrue(at56.primaryMechanic.showSparks)
        val detach = at56.detachingSegments[3]
        assertNotNull(detach)
        assertEquals(SegmentId.C, detach!!.first)
        assertTrue(detach.second in 0f..1f)
        assertFalse(SegmentId.C in at56.litSegmentsPerDigit[3])
        assertTrue(SegmentId.B in at56.litSegmentsPerDigit[3])

        // :59.5 (t = 6.5s) -> ASSEMBLING remaining segments for '2'
        val at595 = controller.evaluate(10, 41, 59.5f, true, false, false)
        assertEquals(MechanicAction.ASSEMBLING, at595.primaryMechanic.action)
        assertTrue(at595.primaryMechanic.showSparks)
        val attach = at595.attachingSegments[3]
        assertNotNull(attach)
        assertTrue(attach!!.first in listOf(SegmentId.A, SegmentId.D, SegmentId.E, SegmentId.G))

        // :00.0 (t = 7.0s, clock now at 10:42) -> CELEBRATING with exact target segments lit
        val at00 = controller.evaluate(10, 42, 0.0f, true, false, false)
        assertTrue(at00.isTransitionActive)
        assertEquals(MechanicAction.CELEBRATING, at00.primaryMechanic.action)
        assertEquals(listOf('1', '0', '4', '2'), at00.displayChars)
        assertEquals(SevenSegmentModel.segmentsForChar('2'), at00.litSegmentsPerDigit[3])
        assertTrue(at00.detachingSegments.isEmpty())
        assertTrue(at00.attachingSegments.isEmpty())

        // :01.0 (t = 8.0s) -> WALKING_OUT
        val at01 = controller.evaluate(10, 42, 1.0f, true, false, false)
        assertTrue(at01.isTransitionActive)
        assertEquals(MechanicAction.WALKING_OUT, at01.primaryMechanic.action)
        assertEquals(SevenSegmentModel.segmentsForChar('2'), at01.litSegmentsPerDigit[3])

        // :01.5 -> HIDDEN again
        val at015 = controller.evaluate(10, 42, 1.5f, true, false, false)
        assertFalse(at015.isTransitionActive)
        assertEquals(MechanicAction.HIDDEN, at015.primaryMechanic.action)
    }

    @Test
    fun multiDigitRollover_1259To0100_spawnsHelperFromLeftAndCompletesExactTarget() {
        // 12:59 -> 13:00 in 12-hour mode displays "12:59" -> " 1:00"
        val at53 = controller.evaluate(12, 59, 53.0f, use24Hour = false, isAlarmRinging = false, isAlarmSnoozed = false)
        assertTrue(at53.isTransitionActive)
        assertNotNull(at53.helperMechanic)
        assertTrue(at53.helperMechanic!!.isHelper)
        assertFalse(at53.primaryMechanic.isHelper)
        assertEquals(MechanicAction.WALKING_IN, at53.helperMechanic!!.action)
        assertTrue(at53.helperMechanic!!.normalizedX < 0f)
        assertTrue(at53.primaryMechanic.normalizedX > 1f)

        // Mid disassembly (:56.0) both crew members are working on their respective sides
        val at56 = controller.evaluate(12, 59, 56.0f, use24Hour = false, isAlarmRinging = false, isAlarmSnoozed = false)
        assertNotNull(at56.helperMechanic)
        assertTrue(at56.primaryMechanic.targetDigitIndex in listOf(2, 3))
        assertTrue(at56.helperMechanic!!.targetDigitIndex in listOf(0, 1))

        // At rollover 13:00:00.0 (12h -> " 1:00"), all 4 digits must match exact target segments
        val at00 = controller.evaluate(13, 0, 0.0f, use24Hour = false, isAlarmRinging = false, isAlarmSnoozed = false)
        assertEquals(listOf(' ', '1', '0', '0'), at00.displayChars)
        assertEquals(emptySet<SegmentId>(), at00.litSegmentsPerDigit[0])
        assertEquals(SevenSegmentModel.segmentsForChar('1'), at00.litSegmentsPerDigit[1])
        assertEquals(SevenSegmentModel.segmentsForChar('0'), at00.litSegmentsPerDigit[2])
        assertEquals(SevenSegmentModel.segmentsForChar('0'), at00.litSegmentsPerDigit[3])
        assertEquals(MechanicAction.CELEBRATING, at00.primaryMechanic.action)
        assertEquals(MechanicAction.CELEBRATING, at00.helperMechanic!!.action)
    }

    @Test
    fun multiDigitRollover_2359To0000_24HourMode() {
        val at56 = controller.evaluate(23, 59, 56.0f, use24Hour = true, isAlarmRinging = false, isAlarmSnoozed = false)
        assertTrue(at56.isTransitionActive)
        assertNotNull(at56.helperMechanic)

        val at00 = controller.evaluate(0, 0, 0.0f, use24Hour = true, isAlarmRinging = false, isAlarmSnoozed = false)
        assertEquals(listOf('0', '0', '0', '0'), at00.displayChars)
        for (i in 0..3) {
            assertEquals(SevenSegmentModel.segmentsForChar('0'), at00.litSegmentsPerDigit[i])
        }
        assertTrue(at00.detachingSegments.isEmpty())
        assertTrue(at00.attachingSegments.isEmpty())
    }

    @Test
    fun zeroRemovalTransitions_1To7And0To8_doNotGlitchDuringDisassembly() {
        // Preview 10:01 -> 10:07 ('1' -> '7' has 0 removals, 1 addition A)
        val disassemble1To7 = controller.evaluate(
            hour24 = 10,
            minute = 1,
            secondFloat = 10f,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false,
            previewElapsedSec = 3.0f,
            previewFromTime = 10 to 1,
            previewToTime = 10 to 7
        )
        assertTrue(disassemble1To7.isTransitionActive)
        assertEquals(MechanicAction.DISASSEMBLING, disassemble1To7.primaryMechanic.action)
        assertTrue(disassemble1To7.detachingSegments.isEmpty())
        assertEquals(SevenSegmentModel.segmentsForChar('1'), disassemble1To7.litSegmentsPerDigit[3])

        val assemble1To7 = controller.evaluate(
            hour24 = 10,
            minute = 1,
            secondFloat = 10f,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false,
            previewElapsedSec = 5.5f,
            previewFromTime = 10 to 1,
            previewToTime = 10 to 7
        )
        assertEquals(MechanicAction.ASSEMBLING, assemble1To7.primaryMechanic.action)
        assertEquals(SegmentId.A, assemble1To7.attachingSegments[3]?.first)

        val done1To7 = controller.evaluate(
            hour24 = 10,
            minute = 1,
            secondFloat = 10f,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false,
            previewElapsedSec = 7.0f,
            previewFromTime = 10 to 1,
            previewToTime = 10 to 7
        )
        assertEquals(SevenSegmentModel.segmentsForChar('7'), done1To7.litSegmentsPerDigit[3])

        // Preview 10:00 -> 10:08 ('0' -> '8' has 0 removals, 1 addition G)
        val disassemble0To8 = controller.evaluate(
            hour24 = 10,
            minute = 0,
            secondFloat = 10f,
            use24Hour = true,
            isAlarmRinging = false,
            isAlarmSnoozed = false,
            previewElapsedSec = 3.0f,
            previewFromTime = 10 to 0,
            previewToTime = 10 to 8
        )
        assertTrue(disassemble0To8.detachingSegments.isEmpty())
        assertEquals(SevenSegmentModel.segmentsForChar('0'), disassemble0To8.litSegmentsPerDigit[3])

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

        // During minute rollover, mechanic still updates the clock digits cleanly
        val snoozedRollover = controller.evaluate(
            hour24 = 6,
            minute = 32,
            secondFloat = 56.0f,
            use24Hour = false,
            isAlarmRinging = false,
            isAlarmSnoozed = true
        )
        assertTrue(snoozedRollover.isTransitionActive)
        assertEquals(MechanicAction.DISASSEMBLING, snoozedRollover.primaryMechanic.action)
    }
}
