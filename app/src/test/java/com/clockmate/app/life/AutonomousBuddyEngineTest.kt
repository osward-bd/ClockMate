package com.clockmate.app.life

import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.DailySchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AutonomousBuddyEngineTest {

    private val engine = AutonomousBuddyEngine()
    private val defaultSchedule = DailySchedule()

    // Wednesday, 2026-04-08 (weekday)
    private fun weekday(hour: Int, minute: Int, second: Int = 0): LocalDateTime =
        LocalDateTime.of(2026, 4, 8, hour, minute, second)

    // Saturday, 2026-04-11
    private fun saturday(hour: Int, minute: Int, second: Int = 0): LocalDateTime =
        LocalDateTime.of(2026, 4, 11, hour, minute, second)

    @Test
    fun adv160CommuteHomeAndArrivingHomeProgression_followsAllActsCleanly() {
        // Riding Honda ADV 160 home: [18:00, 18:27)
        val rideStart = engine.evaluate(weekday(18, 0, 0), defaultSchedule, animTimeSec = 1.0f)
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, rideStart.phase)
        assertEquals(BuddyActivity.RIDING_ADV160_HOME, rideStart.activity)
        assertTrue(rideStart.wearingHelmet)
        assertFalse(rideStart.bikeParkedAtHome)
        assertFalse(rideStart.keysHungOnHook)
        assertFalse(rideStart.facingRight)
        assertTrue(rideStart.normalizedX in 0.45f..0.51f)
        assertEquals("RIDE HOME · ADV160", rideStart.statusLabel)

        val rideLate = engine.evaluate(weekday(18, 26, 30), defaultSchedule, animTimeSec = 12.5f)
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, rideLate.phase)
        assertEquals(BuddyActivity.RIDING_ADV160_HOME, rideLate.activity)
        assertTrue(rideLate.activityProgress > 0.95f)

        // Act 1 of ARRIVING_HOME (first 40% of 180s = 0..72s): Parking ADV 160 at porch
        val parkEarly = engine.evaluate(weekday(18, 27, 10), defaultSchedule, animTimeSec = 20f)
        assertEquals(DailyPhase.ARRIVING_HOME, parkEarly.phase)
        assertEquals(BuddyActivity.PARKING_ADV160, parkEarly.activity)
        assertEquals(AutonomousBuddyEngine.PORCH_BIKE_X, parkEarly.normalizedX, 0.001f)
        assertTrue(parkEarly.wearingHelmet) // Still wearing helmet in first half of parking
        assertTrue(parkEarly.bikeParkedAtHome)
        assertFalse(parkEarly.keysHungOnHook)
        assertEquals("HOME · PARKING ADV160", parkEarly.statusLabel)

        val parkLate = engine.evaluate(weekday(18, 27, 50), defaultSchedule, animTimeSec = 60f)
        assertEquals(BuddyActivity.PARKING_ADV160, parkLate.activity)
        assertFalse(parkLate.wearingHelmet) // Helmet comes off halfway through parking
        assertTrue(parkLate.bikeParkedAtHome)
        assertFalse(parkLate.keysHungOnHook)

        // Act 2 of ARRIVING_HOME (40%..70% = 72..126s): Walking from porch through door
        val entering = engine.evaluate(weekday(18, 28, 40), defaultSchedule, animTimeSec = 100f)
        assertEquals(DailyPhase.ARRIVING_HOME, entering.phase)
        assertEquals(BuddyActivity.ENTERING_HOME_DOOR, entering.activity)
        assertTrue(
            entering.normalizedX >= AutonomousBuddyEngine.PORCH_BIKE_X &&
                entering.normalizedX <= AutonomousBuddyEngine.DOOR_KEY_HOOK_X
        )
        assertTrue(entering.facingRight)
        assertFalse(entering.wearingHelmet)
        assertTrue(entering.bikeParkedAtHome)
        assertFalse(entering.keysHungOnHook)
        assertEquals("HOME · ENTERING", entering.statusLabel)

        // Act 3 of ARRIVING_HOME (70%..100% = 126..180s): Hanging keys on door hook
        val hangingKeys = engine.evaluate(weekday(18, 29, 30), defaultSchedule, animTimeSec = 150f)
        assertEquals(DailyPhase.ARRIVING_HOME, hangingKeys.phase)
        assertEquals(BuddyActivity.HANGING_KEYS, hangingKeys.activity)
        assertEquals(AutonomousBuddyEngine.DOOR_KEY_HOOK_X, hangingKeys.normalizedX, 0.001f)
        assertFalse(hangingKeys.wearingHelmet)
        assertTrue(hangingKeys.bikeParkedAtHome)
        assertTrue(hangingKeys.keysHungOnHook)
        assertEquals("HOME · HANGING KEYS", hangingKeys.statusLabel)
    }

    @Test
    fun preBedRoutineToSleep_changesClothesBrushesTeethGetsIntoBedAndTurnsOffLamp() {
        // Act 1 early (0..40% of 15 min = 22:15..22:21): Changing clothes, still day clothes
        val changingEarly = engine.evaluate(weekday(22, 16, 0), defaultSchedule, animTimeSec = 5f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, changingEarly.phase)
        assertEquals(BuddyActivity.CHANGING_CLOTHES, changingEarly.activity)
        assertEquals(AutonomousBuddyEngine.WARDROBE_X, changingEarly.normalizedX, 0.001f)
        assertFalse(changingEarly.wearingPajamas)
        assertTrue(changingEarly.lampOn)
        assertEquals("HOME · CHANGING CLOTHES", changingEarly.statusLabel)

        // Act 1 late: switches wearingPajamas to true after midpoint
        val changingLate = engine.evaluate(weekday(22, 19, 30), defaultSchedule, animTimeSec = 10f)
        assertEquals(BuddyActivity.CHANGING_CLOTHES, changingLate.activity)
        assertTrue(changingLate.wearingPajamas)
        assertTrue(changingLate.lampOn)

        // Act 2 (40%..80% = 22:21..22:27): Brushing teeth in pajamas
        val brushing = engine.evaluate(weekday(22, 23, 0), defaultSchedule, animTimeSec = 15f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, brushing.phase)
        assertEquals(BuddyActivity.BRUSHING_TEETH, brushing.activity)
        assertTrue(brushing.wearingPajamas)
        assertTrue(brushing.lampOn)
        assertEquals("HOME · BRUSHING TEETH", brushing.statusLabel)

        // Act 3 early (80%..100% = 22:27..22:30): Walking to bed with lamp still on
        val gettingInEarly = engine.evaluate(weekday(22, 28, 0), defaultSchedule, animTimeSec = 20f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, gettingInEarly.phase)
        assertEquals(BuddyActivity.GETTING_INTO_BED, gettingInEarly.activity)
        assertTrue(gettingInEarly.wearingPajamas)
        assertTrue(gettingInEarly.lampOn)

        // Act 3 final moments: reaches bed and lamp clicks off
        val gettingInEnd = engine.evaluate(weekday(22, 29, 50), defaultSchedule, animTimeSec = 25f)
        assertEquals(BuddyActivity.GETTING_INTO_BED, gettingInEnd.activity)
        assertEquals(AutonomousBuddyEngine.BED_X, gettingInEnd.normalizedX, 0.001f)
        assertTrue(gettingInEnd.wearingPajamas)
        assertFalse(gettingInEnd.lampOn)

        // Bedtime 22:30 -> SLEEPING_IN_BED
        val sleeping = engine.evaluate(weekday(22, 30, 0), defaultSchedule, animTimeSec = 30f)
        assertEquals(DailyPhase.SLEEPING, sleeping.phase)
        assertEquals(BuddyActivity.SLEEPING_IN_BED, sleeping.activity)
        assertEquals(AutonomousBuddyEngine.BED_X, sleeping.normalizedX, 0.001f)
        assertTrue(sleeping.wearingPajamas)
        assertFalse(sleeping.lampOn)
        assertTrue(sleeping.bikeParkedAtHome)
        assertTrue(sleeping.keysHungOnHook)
    }

    @Test
    fun workdayOrganicMicroBehaviors_producesTypingMajorityStretchesCoffeeLoopAndPackingUp() {
        val observedCounts = mutableMapOf<BuddyActivity, Int>()
        var sawHoldingCoffee = false
        var totalSamples = 0

        // Sample every 10 seconds across morning and afternoon work sessions (excluding breaks & packing)
        var t = weekday(9, 0, 0)
        val packStart = weekday(17, 58, 0)
        while (t.isBefore(packStart)) {
            val state = engine.evaluate(t, defaultSchedule, animTimeSec = totalSamples.toFloat())
            if (state.phase == DailyPhase.WORKING) {
                observedCounts[state.activity] = (observedCounts[state.activity] ?: 0) + 1
                totalSamples++
                if (state.activity == BuddyActivity.SIPPING_COFFEE && state.holdingCoffee) {
                    sawHoldingCoffee = true
                }
            }
            t = t.plusSeconds(10)
        }

        val typingRatio = (observedCounts[BuddyActivity.TYPING_AT_DESK] ?: 0).toFloat() / totalSamples
        assertTrue("Expected typing to be majority (~68%), was $typingRatio", typingRatio in 0.55f..0.85f)
        assertTrue("Expected STRETCHING_AT_WORK during workday", (observedCounts[BuddyActivity.STRETCHING_AT_WORK] ?: 0) > 0)
        assertTrue("Expected WALKING_TO_COFFEE during workday", (observedCounts[BuddyActivity.WALKING_TO_COFFEE] ?: 0) > 0)
        assertTrue("Expected BREWING_COFFEE during workday", (observedCounts[BuddyActivity.BREWING_COFFEE] ?: 0) > 0)
        assertTrue("Expected SIPPING_COFFEE during workday", (observedCounts[BuddyActivity.SIPPING_COFFEE] ?: 0) > 0)
        assertTrue("Expected WALKING_TO_DESK during workday", (observedCounts[BuddyActivity.WALKING_TO_DESK] ?: 0) > 0)
        assertTrue("Expected holdingCoffee=true while sipping coffee", sawHoldingCoffee)

        // Last 2 minutes before goHomeTime (18:00): PACKING_UP_WORK
        val packing = engine.evaluate(weekday(17, 58, 30), defaultSchedule, animTimeSec = 100f)
        assertEquals(DailyPhase.WORKING, packing.phase)
        assertEquals(BuddyActivity.PACKING_UP_WORK, packing.activity)
    }

    @Test
    fun scheduledBreaksAndMorningCommute_returnExpectedActivities() {
        // Morning commute to work
        val commuteToWork = engine.evaluate(weekday(8, 45, 0), defaultSchedule, animTimeSec = 3f)
        assertEquals(DailyPhase.COMMUTING_TO_WORK, commuteToWork.phase)
        assertEquals(BuddyActivity.RIDING_ADV160_TO_WORK, commuteToWork.activity)
        assertTrue(commuteToWork.wearingHelmet)
        assertTrue(commuteToWork.facingRight)
        assertFalse(commuteToWork.bikeParkedAtHome)

        // Lunch break
        val lunch = engine.evaluate(weekday(12, 30, 0), defaultSchedule, animTimeSec = 4f)
        assertEquals(DailyPhase.SCHEDULED_BREAK, lunch.phase)
        assertEquals(BuddyActivity.BREAK_EATING_LUNCH, lunch.activity)
        assertEquals(AutonomousBuddyEngine.BREAK_TABLE_X, lunch.normalizedX, 0.001f)

        // Afternoon break: sipping coffee then reading
        val breakCoffee = engine.evaluate(weekday(15, 32, 0), defaultSchedule, animTimeSec = 5f)
        assertEquals(DailyPhase.SCHEDULED_BREAK, breakCoffee.phase)
        assertEquals(BuddyActivity.SIPPING_COFFEE, breakCoffee.activity)
        assertTrue(breakCoffee.holdingCoffee)

        val breakRead = engine.evaluate(weekday(15, 40, 0), defaultSchedule, animTimeSec = 6f)
        assertEquals(DailyPhase.SCHEDULED_BREAK, breakRead.phase)
        assertEquals(BuddyActivity.BREAK_READING, breakRead.activity)
        assertFalse(breakRead.holdingCoffee)
    }

    @Test
    fun homeEveningAndWeekendHome_cycleAcrossAllHomeActivitiesWithHomePropsActive() {
        val observedActivities = mutableSetOf<BuddyActivity>()

        // Sample across a relaxed Saturday from 08:00 to 22:00 every 5 minutes
        var t = saturday(8, 0, 0)
        val end = saturday(22, 0, 0)
        while (t.isBefore(end)) {
            val state = engine.evaluate(t, defaultSchedule, animTimeSec = 2f)
            assertEquals(DailyPhase.WEEKEND_HOME, state.phase)
            assertTrue(state.bikeParkedAtHome)
            assertTrue(state.keysHungOnHook)
            assertTrue(state.lampOn)
            assertFalse(state.wearingPajamas)
            observedActivities.add(state.activity)
            t = t.plusMinutes(5)
        }

        assertTrue(observedActivities.contains(BuddyActivity.COOKING_DINNER))
        assertTrue(observedActivities.contains(BuddyActivity.READING_ON_COUCH))
        assertTrue(observedActivities.contains(BuddyActivity.WATCHING_TV_GAMING))
        assertTrue(observedActivities.contains(BuddyActivity.WATERING_PLANT))
    }

    @Test
    fun alarmRingingAndSnoozedStates_renderWakeStretchAndSnoozedUnderBlanket() {
        val ringing = engine.evaluate(
            dateTime = weekday(6, 30, 0),
            schedule = defaultSchedule,
            animTimeSec = 1.5f,
            isAlarmRinging = true,
            isAlarmSnoozed = false
        )
        assertEquals(DailyPhase.WAKING_UP, ringing.phase)
        assertEquals(BuddyActivity.WAKING_UP_STRETCH, ringing.activity)
        assertTrue(ringing.lampOn)
        assertTrue(ringing.wearingPajamas)

        val snoozed = engine.evaluate(
            dateTime = weekday(6, 35, 0),
            schedule = defaultSchedule,
            animTimeSec = 2.5f,
            isAlarmRinging = false,
            isAlarmSnoozed = true
        )
        assertEquals(DailyPhase.SLEEPING, snoozed.phase)
        assertEquals(BuddyActivity.SNOOZED_UNDER_BLANKET, snoozed.activity)
        assertFalse(snoozed.lampOn)
        assertTrue(snoozed.wearingPajamas)
        assertTrue(snoozed.bikeParkedAtHome)
        assertTrue(snoozed.keysHungOnHook)
    }

    @Test
    fun scrubberDeterminismAndBounds_allMinutesOfDayStayValidAndCoherent() {
        val sampleTime = weekday(14, 12, 30)
        val first = engine.evaluate(sampleTime, defaultSchedule, animTimeSec = 42f)
        val second = engine.evaluate(sampleTime, defaultSchedule, animTimeSec = 42f)
        assertEquals(first, second)

        for (minuteOfDay in 0 until DailyScheduleResolver.MINUTES_PER_DAY) {
            val h = minuteOfDay / 60
            val m = minuteOfDay % 60
            val weekdayState = engine.evaluate(weekday(h, m), defaultSchedule, animTimeSec = m.toFloat())
            assertTrue(weekdayState.normalizedX in 0f..1f)
            assertTrue(weekdayState.activityProgress in 0f..1f)
            assertTrue(weekdayState.statusLabel.isNotBlank())

            val weekendState = engine.evaluate(saturday(h, m), defaultSchedule, animTimeSec = m.toFloat())
            assertTrue(weekendState.normalizedX in 0f..1f)
            assertTrue(weekendState.activityProgress in 0f..1f)
            assertTrue(weekendState.statusLabel.isNotBlank())
        }
    }
}
