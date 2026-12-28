package com.clockmate.app.life

import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.DailySchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import kotlin.math.abs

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
    fun waypointConstants_matchV2FloorAnchoredArchitectureAndFixSinkWardrobeOrder() {
        // Office waypoints
        assertEquals(0.215f, AutonomousBuddyEngine.COFFEE_X, 0.0001f)
        assertEquals(0.345f, AutonomousBuddyEngine.DESK_X, 0.0001f)
        assertEquals(0.595f, AutonomousBuddyEngine.STRETCH_X, 0.0001f)
        assertEquals(0.765f, AutonomousBuddyEngine.BREAK_TABLE_X, 0.0001f)
        assertEquals(0.905f, AutonomousBuddyEngine.OFFICE_DOOR_X, 0.0001f)

        // Commute waypoint
        assertEquals(0.48f, AutonomousBuddyEngine.BIKE_RIDE_X, 0.0001f)

        // Home waypoints
        assertEquals(0.182f, AutonomousBuddyEngine.PORCH_BIKE_X, 0.0001f)
        assertEquals(0.282f, AutonomousBuddyEngine.DOOR_KEY_HOOK_X, 0.0001f)
        assertEquals(0.395f, AutonomousBuddyEngine.KITCHEN_STOVE_X, 0.0001f)
        assertEquals(0.490f, AutonomousBuddyEngine.COUCH_TV_X, 0.0001f)
        assertEquals(0.640f, AutonomousBuddyEngine.PLANT_X, 0.0001f)
        assertEquals(0.744f, AutonomousBuddyEngine.WARDROBE_X, 0.0001f)
        assertEquals(0.819f, AutonomousBuddyEngine.BATHROOM_SINK_X, 0.0001f)
        assertEquals(0.908f, AutonomousBuddyEngine.BED_X, 0.0001f)

        // Strict left-to-right ordering in Home (fixes v1 plant/sink X-swap)
        assertTrue(AutonomousBuddyEngine.PORCH_BIKE_X < AutonomousBuddyEngine.DOOR_KEY_HOOK_X)
        assertTrue(AutonomousBuddyEngine.DOOR_KEY_HOOK_X < AutonomousBuddyEngine.KITCHEN_STOVE_X)
        assertTrue(AutonomousBuddyEngine.KITCHEN_STOVE_X < AutonomousBuddyEngine.COUCH_TV_X)
        assertTrue(AutonomousBuddyEngine.COUCH_TV_X < AutonomousBuddyEngine.PLANT_X)
        assertTrue(AutonomousBuddyEngine.PLANT_X < AutonomousBuddyEngine.WARDROBE_X)
        assertTrue(AutonomousBuddyEngine.WARDROBE_X < AutonomousBuddyEngine.BATHROOM_SINK_X)
        assertTrue(AutonomousBuddyEngine.BATHROOM_SINK_X < AutonomousBuddyEngine.BED_X)
    }

    @Test
    fun adv160CommuteHomeAndArrivingHomeProgression_followsAllActsWithZeroSnapBack() {
        // Riding Honda ADV 160 home: [18:00, 18:27)
        val rideStart = engine.evaluate(weekday(18, 0, 0), defaultSchedule, animTimeSec = 1.0f)
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, rideStart.phase)
        assertEquals(BuddyActivity.RIDING_ADV160_HOME, rideStart.activity)
        assertTrue(rideStart.wearingHelmet)
        assertFalse(rideStart.bikeParkedAtHome)
        assertFalse(rideStart.keysHungOnHook)
        assertFalse(rideStart.facingRight)
        assertFalse(rideStart.isMoving)
        assertEquals(0f, rideStart.walkCyclePhase, 0.0001f)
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
        assertFalse(parkEarly.isMoving)
        assertEquals(0f, parkEarly.walkCyclePhase, 0.0001f)
        assertEquals("HOME · PARKING ADV160", parkEarly.statusLabel)

        val parkEnd = engine.evaluate(weekday(18, 28, 11), defaultSchedule, animTimeSec = 71f)
        assertEquals(BuddyActivity.PARKING_ADV160, parkEnd.activity)
        assertFalse(parkEnd.wearingHelmet) // Helmet comes off halfway through parking
        assertEquals(AutonomousBuddyEngine.PORCH_BIKE_X, parkEnd.normalizedX, 0.0001f)
        assertFalse(parkEnd.isMoving)

        // Act 2 start (exact boundary 72s = 18:28:12): Zero snap-back from PARKING_ADV160 dismount X
        val enteringStart = engine.evaluate(weekday(18, 28, 12), defaultSchedule, animTimeSec = 72f)
        assertEquals(BuddyActivity.ENTERING_HOME_DOOR, enteringStart.activity)
        assertEquals(parkEnd.normalizedX, enteringStart.normalizedX, 0.0001f)
        assertTrue(enteringStart.facingRight)
        assertTrue(enteringStart.isMoving)

        // Act 2 mid (40%..70% = 72..126s): Walking from porch through door with distance-coupled phase
        val entering = engine.evaluate(weekday(18, 28, 40), defaultSchedule, animTimeSec = 100f)
        assertEquals(DailyPhase.ARRIVING_HOME, entering.phase)
        assertEquals(BuddyActivity.ENTERING_HOME_DOOR, entering.activity)
        assertTrue(
            entering.normalizedX > AutonomousBuddyEngine.PORCH_BIKE_X &&
                entering.normalizedX < AutonomousBuddyEngine.DOOR_KEY_HOOK_X
        )
        assertTrue(entering.facingRight)
        assertTrue(entering.isMoving)
        val expectedEnterPhase =
            abs(entering.normalizedX - AutonomousBuddyEngine.PORCH_BIKE_X) * 248f / 11f
        assertEquals(expectedEnterPhase, entering.walkCyclePhase, 0.001f)
        assertFalse(entering.wearingHelmet)
        assertTrue(entering.bikeParkedAtHome)
        assertFalse(entering.keysHungOnHook)
        assertEquals("HOME · ENTERING", entering.statusLabel)

        // Act 3 of ARRIVING_HOME (70%..100% = 126..180s): Hanging keys on door hook
        val hangingKeys = engine.evaluate(weekday(18, 29, 30), defaultSchedule, animTimeSec = 150f)
        assertEquals(DailyPhase.ARRIVING_HOME, hangingKeys.phase)
        assertEquals(BuddyActivity.HANGING_KEYS, hangingKeys.activity)
        assertEquals(AutonomousBuddyEngine.DOOR_KEY_HOOK_X, hangingKeys.normalizedX, 0.001f)
        assertTrue(hangingKeys.facingRight)
        assertFalse(hangingKeys.isMoving)
        assertEquals(0f, hangingKeys.walkCyclePhase, 0.0001f)
        assertFalse(hangingKeys.wearingHelmet)
        assertTrue(hangingKeys.bikeParkedAtHome)
        assertTrue(hangingKeys.keysHungOnHook)
        assertEquals("HOME · HANGING KEYS", hangingKeys.statusLabel)
    }

    @Test
    fun preBedRoutineToSleep_changesClothesWalksToSinkBrushesAndStopsMovingAtBed() {
        // Act 1 early (0..40% of 15 min = 22:15..22:21): Changing clothes, still day clothes
        val changingEarly = engine.evaluate(weekday(22, 16, 0), defaultSchedule, animTimeSec = 5f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, changingEarly.phase)
        assertEquals(BuddyActivity.CHANGING_CLOTHES, changingEarly.activity)
        assertEquals(AutonomousBuddyEngine.WARDROBE_X, changingEarly.normalizedX, 0.001f)
        assertFalse(changingEarly.wearingPajamas)
        assertFalse(changingEarly.isMoving)
        assertEquals(0f, changingEarly.walkCyclePhase, 0.0001f)
        assertTrue(changingEarly.lampOn)
        assertEquals("HOME · CHANGING CLOTHES", changingEarly.statusLabel)

        // Act 1 late: switches wearingPajamas to true after midpoint
        val changingLate = engine.evaluate(weekday(22, 19, 30), defaultSchedule, animTimeSec = 10f)
        assertEquals(BuddyActivity.CHANGING_CLOTHES, changingLate.activity)
        assertTrue(changingLate.wearingPajamas)
        assertFalse(changingLate.isMoving)
        assertTrue(changingLate.lampOn)

        // Act 2 early walk (first 12% of 6 min = ~43s -> 22:21:20): Walking right from WARDROBE_X to BATHROOM_SINK_X
        val walkToSink = engine.evaluate(weekday(22, 21, 20), defaultSchedule, animTimeSec = 12f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, walkToSink.phase)
        assertEquals(BuddyActivity.BRUSHING_TEETH, walkToSink.activity)
        assertTrue(walkToSink.isMoving)
        assertTrue(walkToSink.facingRight)
        assertTrue(walkToSink.normalizedX > AutonomousBuddyEngine.WARDROBE_X)
        assertTrue(walkToSink.normalizedX < AutonomousBuddyEngine.BATHROOM_SINK_X)
        assertEquals(
            abs(walkToSink.normalizedX - AutonomousBuddyEngine.WARDROBE_X) * 248f / 11f,
            walkToSink.walkCyclePhase,
            0.001f
        )

        // Act 2 stationary (40%..80% = 22:21..22:27): Brushing teeth at BATHROOM_SINK_X
        val brushing = engine.evaluate(weekday(22, 23, 0), defaultSchedule, animTimeSec = 15f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, brushing.phase)
        assertEquals(BuddyActivity.BRUSHING_TEETH, brushing.activity)
        assertEquals(AutonomousBuddyEngine.BATHROOM_SINK_X, brushing.normalizedX, 0.001f)
        assertFalse(brushing.isMoving)
        assertEquals(0f, brushing.walkCyclePhase, 0.0001f)
        assertTrue(brushing.wearingPajamas)
        assertTrue(brushing.lampOn)
        assertEquals("HOME · BRUSHING TEETH", brushing.statusLabel)

        // Act 3 early (80%..100% = 22:27..22:30, actProgress < 0.75f): Walking right to bed
        val gettingInEarly = engine.evaluate(weekday(22, 28, 0), defaultSchedule, animTimeSec = 20f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, gettingInEarly.phase)
        assertEquals(BuddyActivity.GETTING_INTO_BED, gettingInEarly.activity)
        assertTrue(gettingInEarly.isMoving)
        assertTrue(gettingInEarly.facingRight)
        assertTrue(gettingInEarly.normalizedX > AutonomousBuddyEngine.BATHROOM_SINK_X)
        assertTrue(gettingInEarly.normalizedX < AutonomousBuddyEngine.BED_X)
        assertEquals(
            abs(gettingInEarly.normalizedX - AutonomousBuddyEngine.BATHROOM_SINK_X) * 248f / 11f,
            gettingInEarly.walkCyclePhase,
            0.001f
        )
        assertTrue(gettingInEarly.wearingPajamas)
        assertTrue(gettingInEarly.lampOn)

        // Act 3 final moments (actProgress >= 0.75f): Stationary at BED_X (zero walking in place!) and lamp clicks off
        val gettingInEnd = engine.evaluate(weekday(22, 29, 50), defaultSchedule, animTimeSec = 25f)
        assertEquals(BuddyActivity.GETTING_INTO_BED, gettingInEnd.activity)
        assertEquals(AutonomousBuddyEngine.BED_X, gettingInEnd.normalizedX, 0.001f)
        assertFalse(gettingInEnd.isMoving)
        assertEquals(0f, gettingInEnd.walkCyclePhase, 0.0001f)
        assertFalse(gettingInEnd.facingRight)
        assertTrue(gettingInEnd.wearingPajamas)
        assertFalse(gettingInEnd.lampOn)

        // Bedtime 22:30 -> SLEEPING_IN_BED
        val sleeping = engine.evaluate(weekday(22, 30, 0), defaultSchedule, animTimeSec = 30f)
        assertEquals(DailyPhase.SLEEPING, sleeping.phase)
        assertEquals(BuddyActivity.SLEEPING_IN_BED, sleeping.activity)
        assertEquals(AutonomousBuddyEngine.BED_X, sleeping.normalizedX, 0.001f)
        assertFalse(sleeping.isMoving)
        assertEquals(0f, sleeping.walkCyclePhase, 0.0001f)
        assertTrue(sleeping.wearingPajamas)
        assertFalse(sleeping.lampOn)
        assertTrue(sleeping.bikeParkedAtHome)
        assertTrue(sleeping.keysHungOnHook)
    }

    @Test
    fun workdayOrganicMicroBehaviors_producesTypingMajorityCorrectFacingAndDistanceCoupledWalks() {
        val observedCounts = mutableMapOf<BuddyActivity, Int>()
        var sawHoldingCoffee = false
        var sawBrewing = false
        var sawWalkingToCoffee = false
        var sawWalkingToDesk = false
        var sawStationaryStretch = false
        var totalSamples = 0

        // Sample every 10 seconds across morning and afternoon work sessions (excluding breaks & packing)
        var t = weekday(9, 0, 0)
        val packStart = weekday(17, 58, 0)
        while (t.isBefore(packStart)) {
            val state = engine.evaluate(t, defaultSchedule, animTimeSec = totalSamples.toFloat())
            if (state.phase == DailyPhase.WORKING) {
                observedCounts[state.activity] = (observedCounts[state.activity] ?: 0) + 1
                totalSamples++

                when (state.activity) {
                    BuddyActivity.TYPING_AT_DESK -> {
                        assertEquals(AutonomousBuddyEngine.DESK_X, state.normalizedX, 0.0001f)
                        assertTrue(state.facingRight)
                        assertFalse(state.isMoving)
                        assertEquals(0f, state.walkCyclePhase, 0.0001f)
                    }
                    BuddyActivity.BREWING_COFFEE -> {
                        sawBrewing = true
                        assertEquals(AutonomousBuddyEngine.COFFEE_X, state.normalizedX, 0.0001f)
                        assertFalse(state.facingRight)
                        assertFalse(state.holdingCoffee)
                        assertFalse(state.isMoving)
                        assertEquals(0f, state.walkCyclePhase, 0.0001f)
                    }
                    BuddyActivity.SIPPING_COFFEE -> {
                        assertEquals(AutonomousBuddyEngine.COFFEE_X, state.normalizedX, 0.0001f)
                        assertTrue(state.facingRight)
                        assertTrue(state.holdingCoffee)
                        assertFalse(state.isMoving)
                        assertEquals(0f, state.walkCyclePhase, 0.0001f)
                        sawHoldingCoffee = true
                    }
                    BuddyActivity.WALKING_TO_COFFEE -> {
                        sawWalkingToCoffee = true
                        assertFalse(state.facingRight)
                        assertTrue(state.isMoving)
                        assertEquals(
                            abs(state.normalizedX - AutonomousBuddyEngine.DESK_X) * 248f / 11f,
                            state.walkCyclePhase,
                            0.001f
                        )
                    }
                    BuddyActivity.WALKING_TO_DESK -> {
                        sawWalkingToDesk = true
                        assertTrue(state.isMoving)
                    }
                    BuddyActivity.STRETCHING_AT_WORK -> {
                        assertTrue(state.facingRight)
                        if (!state.isMoving) {
                            sawStationaryStretch = true
                            assertEquals(AutonomousBuddyEngine.STRETCH_X, state.normalizedX, 0.0001f)
                            assertEquals(0f, state.walkCyclePhase, 0.0001f)
                        }
                    }
                    else -> Unit
                }
            }
            t = t.plusSeconds(10)
        }

        val typingRatio = (observedCounts[BuddyActivity.TYPING_AT_DESK] ?: 0).toFloat() / totalSamples
        assertTrue("Expected typing to be majority (~68%), was $typingRatio", typingRatio in 0.55f..0.85f)
        assertTrue("Expected STRETCHING_AT_WORK during workday", sawStationaryStretch)
        assertTrue("Expected WALKING_TO_COFFEE during workday", sawWalkingToCoffee)
        assertTrue("Expected BREWING_COFFEE during workday", sawBrewing)
        assertTrue("Expected SIPPING_COFFEE during workday", sawHoldingCoffee)
        assertTrue("Expected WALKING_TO_DESK during workday", sawWalkingToDesk)

        // Last 2 minutes before goHomeTime (18:00): PACKING_UP_WORK stationary early, walking right late
        val packingEarly = engine.evaluate(weekday(17, 58, 30), defaultSchedule, animTimeSec = 100f)
        assertEquals(DailyPhase.WORKING, packingEarly.phase)
        assertEquals(BuddyActivity.PACKING_UP_WORK, packingEarly.activity)
        assertEquals(AutonomousBuddyEngine.DESK_X, packingEarly.normalizedX, 0.0001f)
        assertFalse(packingEarly.isMoving)
        assertEquals(0f, packingEarly.walkCyclePhase, 0.0001f)

        val packingWalk = engine.evaluate(weekday(17, 59, 40), defaultSchedule, animTimeSec = 170f)
        assertEquals(BuddyActivity.PACKING_UP_WORK, packingWalk.activity)
        assertTrue(packingWalk.isMoving)
        assertTrue(packingWalk.facingRight)
        assertTrue(packingWalk.normalizedX > AutonomousBuddyEngine.DESK_X)
        assertTrue(packingWalk.normalizedX < AutonomousBuddyEngine.OFFICE_DOOR_X)
        assertEquals(
            abs(packingWalk.normalizedX - AutonomousBuddyEngine.DESK_X) * 248f / 11f,
            packingWalk.walkCyclePhase,
            0.001f
        )
    }

    @Test
    fun scheduledBreaksAndMorningCommute_returnExpectedActivitiesAndFacing() {
        // Morning commute to work
        val commuteToWork = engine.evaluate(weekday(8, 45, 0), defaultSchedule, animTimeSec = 3f)
        assertEquals(DailyPhase.COMMUTING_TO_WORK, commuteToWork.phase)
        assertEquals(BuddyActivity.RIDING_ADV160_TO_WORK, commuteToWork.activity)
        assertTrue(commuteToWork.wearingHelmet)
        assertTrue(commuteToWork.facingRight)
        assertFalse(commuteToWork.isMoving)
        assertEquals(0f, commuteToWork.walkCyclePhase, 0.0001f)
        assertFalse(commuteToWork.bikeParkedAtHome)

        // Lunch break: seated on right chair facing left toward bistro table
        val lunch = engine.evaluate(weekday(12, 30, 0), defaultSchedule, animTimeSec = 4f)
        assertEquals(DailyPhase.SCHEDULED_BREAK, lunch.phase)
        assertEquals(BuddyActivity.BREAK_EATING_LUNCH, lunch.activity)
        assertEquals(AutonomousBuddyEngine.BREAK_TABLE_X, lunch.normalizedX, 0.001f)
        assertFalse(lunch.facingRight)
        assertFalse(lunch.isMoving)
        assertEquals(0f, lunch.walkCyclePhase, 0.0001f)

        // Afternoon break: sipping coffee then reading — BOTH face left toward bistro table!
        val breakCoffee = engine.evaluate(weekday(15, 32, 0), defaultSchedule, animTimeSec = 5f)
        assertEquals(DailyPhase.SCHEDULED_BREAK, breakCoffee.phase)
        assertEquals(BuddyActivity.SIPPING_COFFEE, breakCoffee.activity)
        assertEquals(AutonomousBuddyEngine.BREAK_TABLE_X, breakCoffee.normalizedX, 0.001f)
        assertFalse(breakCoffee.facingRight)
        assertFalse(breakCoffee.isMoving)
        assertTrue(breakCoffee.holdingCoffee)

        val breakRead = engine.evaluate(weekday(15, 40, 0), defaultSchedule, animTimeSec = 6f)
        assertEquals(DailyPhase.SCHEDULED_BREAK, breakRead.phase)
        assertEquals(BuddyActivity.BREAK_READING, breakRead.activity)
        assertEquals(AutonomousBuddyEngine.BREAK_TABLE_X, breakRead.normalizedX, 0.001f)
        assertFalse(breakRead.facingRight)
        assertFalse(breakRead.isMoving)
        assertFalse(breakRead.holdingCoffee)
    }

    @Test
    fun homeEveningAndWeekendHome_verifyAllFacingDirectionsAndWalkTransitions() {
        val observedStationary = mutableSetOf<BuddyActivity>()
        var sawTransitionWalk = false

        // Sample across a relaxed Saturday from 08:00 to 22:00 at both transition (+6s) and stationary (+60s) instants
        var t = saturday(8, 0, 0)
        val end = saturday(22, 0, 0)
        while (t.isBefore(end)) {
            val transitionState = engine.evaluate(t.plusSeconds(6), defaultSchedule, animTimeSec = 6f)
            if (transitionState.isMoving) {
                sawTransitionWalk = true
                assertTrue(transitionState.walkCyclePhase > 0f)
            } else {
                assertEquals(0f, transitionState.walkCyclePhase, 0.0001f)
            }

            val settled = engine.evaluate(t.plusSeconds(60), defaultSchedule, animTimeSec = 60f)
            assertEquals(DailyPhase.WEEKEND_HOME, settled.phase)
            assertTrue(settled.bikeParkedAtHome)
            assertTrue(settled.keysHungOnHook)
            assertTrue(settled.lampOn)
            assertFalse(settled.wearingPajamas)
            assertFalse(settled.isMoving)
            assertEquals(0f, settled.walkCyclePhase, 0.0001f)

            when (settled.activity) {
                BuddyActivity.COOKING_DINNER -> {
                    assertEquals(AutonomousBuddyEngine.KITCHEN_STOVE_X, settled.normalizedX, 0.0001f)
                    assertFalse(settled.facingRight)
                }
                BuddyActivity.READING_ON_COUCH -> {
                    assertEquals(AutonomousBuddyEngine.COUCH_TV_X, settled.normalizedX, 0.0001f)
                    assertTrue(settled.facingRight)
                }
                BuddyActivity.WATCHING_TV_GAMING -> {
                    assertEquals(AutonomousBuddyEngine.COUCH_TV_X, settled.normalizedX, 0.0001f)
                    assertTrue(settled.facingRight)
                }
                BuddyActivity.WATERING_PLANT -> {
                    assertEquals(AutonomousBuddyEngine.PLANT_X, settled.normalizedX, 0.0001f)
                    assertTrue(settled.facingRight)
                }
                else -> Unit
            }

            observedStationary.add(settled.activity)
            t = t.plusMinutes(5)
        }

        assertTrue(sawTransitionWalk)
        assertTrue(observedStationary.contains(BuddyActivity.COOKING_DINNER))
        assertTrue(observedStationary.contains(BuddyActivity.READING_ON_COUCH))
        assertTrue(observedStationary.contains(BuddyActivity.WATCHING_TV_GAMING))
        assertTrue(observedStationary.contains(BuddyActivity.WATERING_PLANT))
    }

    @Test
    fun morningPrep_transitionsCleanlyFromSinkToStoveToKeyHook() {
        // Default schedule: wake 6:30, wake window 10m -> prep [6:40, 8:30) = 110 min
        val atSink = engine.evaluate(weekday(7, 0, 0), defaultSchedule, animTimeSec = 10f)
        assertEquals(DailyPhase.MORNING_PREP, atSink.phase)
        assertEquals(AutonomousBuddyEngine.BATHROOM_SINK_X, atSink.normalizedX, 0.001f)
        assertFalse(atSink.isMoving)
        assertEquals(0f, atSink.walkCyclePhase, 0.0001f)

        // ~50% of 110 min = 55 min -> 7:35: walking left from sink to stove
        val walkToStove = engine.evaluate(weekday(7, 35, 0), defaultSchedule, animTimeSec = 20f)
        assertEquals(DailyPhase.MORNING_PREP, walkToStove.phase)
        assertTrue(walkToStove.isMoving)
        assertFalse(walkToStove.facingRight)
        assertTrue(walkToStove.normalizedX < AutonomousBuddyEngine.BATHROOM_SINK_X)
        assertTrue(walkToStove.normalizedX > AutonomousBuddyEngine.KITCHEN_STOVE_X)

        // ~70% of 110 min = 77 min -> 7:57: stationary at stove facing left toward burner
        val atStove = engine.evaluate(weekday(7, 57, 0), defaultSchedule, animTimeSec = 30f)
        assertEquals(AutonomousBuddyEngine.KITCHEN_STOVE_X, atStove.normalizedX, 0.001f)
        assertFalse(atStove.facingRight)
        assertFalse(atStove.isMoving)

        // ~95% of 110 min = 104.5 min -> 8:25: stationary at key hook facing right to grab keys
        val atDoor = engine.evaluate(weekday(8, 25, 0), defaultSchedule, animTimeSec = 40f)
        assertEquals(AutonomousBuddyEngine.DOOR_KEY_HOOK_X, atDoor.normalizedX, 0.001f)
        assertTrue(atDoor.facingRight)
        assertFalse(atDoor.isMoving)
        assertFalse(atDoor.keysHungOnHook)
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
        assertEquals(AutonomousBuddyEngine.BED_X, ringing.normalizedX, 0.0001f)
        assertFalse(ringing.isMoving)
        assertEquals(0f, ringing.walkCyclePhase, 0.0001f)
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
        assertEquals(AutonomousBuddyEngine.BED_X, snoozed.normalizedX, 0.0001f)
        assertFalse(snoozed.isMoving)
        assertEquals(0f, snoozed.walkCyclePhase, 0.0001f)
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
            assertTrue(weekdayState.walkCyclePhase >= 0f)
            if (!weekdayState.isMoving) {
                assertEquals(0f, weekdayState.walkCyclePhase, 0.0001f)
            }

            val weekendState = engine.evaluate(saturday(h, m), defaultSchedule, animTimeSec = m.toFloat())
            assertTrue(weekendState.normalizedX in 0f..1f)
            assertTrue(weekendState.activityProgress in 0f..1f)
            assertTrue(weekendState.statusLabel.isNotBlank())
            assertTrue(weekendState.walkCyclePhase >= 0f)
            if (!weekendState.isMoving) {
                assertEquals(0f, weekendState.walkCyclePhase, 0.0001f)
            }
        }
    }
}
