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
    private fun weekday(hour: Int, minute: Int, second: Int = 0, nanos: Int = 0): LocalDateTime =
        LocalDateTime.of(2026, 4, 8, hour, minute, second, nanos)

    // Saturday, 2026-04-11
    private fun saturday(hour: Int, minute: Int, second: Int = 0, nanos: Int = 0): LocalDateTime =
        LocalDateTime.of(2026, 4, 11, hour, minute, second, nanos)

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
    fun briskWalkDuration_scalesNaturallyByDistanceWithinBounds() {
        assertEquals(15.5f, AutonomousBuddyEngine.WALK_STRIDE_U, 0.0001f)
        assertEquals(26f, AutonomousBuddyEngine.WALK_SPEED_U_PER_SEC, 0.0001f)

        val deskToCoffee = AutonomousBuddyEngine.walkDurationSec(
            AutonomousBuddyEngine.DESK_X,
            AutonomousBuddyEngine.COFFEE_X
        )
        assertEquals(0.130f * 248f / 26f, deskToCoffee, 0.001f)
        assertTrue(deskToCoffee in 1.2f..2.0f)

        val sinkToStove = AutonomousBuddyEngine.walkDurationSec(
            AutonomousBuddyEngine.BATHROOM_SINK_X,
            AutonomousBuddyEngine.KITCHEN_STOVE_X
        )
        assertTrue("Cross-room walk should be brisk (~4s), was $sinkToStove", sinkToStove in 3.5f..4.6f)

        val deskToDoor = AutonomousBuddyEngine.walkDurationSec(
            AutonomousBuddyEngine.DESK_X,
            AutonomousBuddyEngine.OFFICE_DOOR_X
        )
        assertEquals(5.2f, deskToDoor, 0.001f)

        val shortHop = AutonomousBuddyEngine.walkDurationSec(
            AutonomousBuddyEngine.WARDROBE_X,
            AutonomousBuddyEngine.BATHROOM_SINK_X
        )
        assertEquals(1.2f, shortHop, 0.001f)
    }

    @Test
    fun morningCommuteAndOfficeArrival_progressSmoothlyThroughAllContinuousTransitions() {
        // 08:30:00..08:30:40 -> LEAVING_HOME_TO_BIKE (brisk walk from DOOR_KEY_HOOK_X to PORCH_BIKE_X)
        val leaveMid = engine.evaluate(weekday(8, 30, 0, nanos = 600_000_000), defaultSchedule, animTimeSec = 0.6f)
        assertEquals(DailyPhase.COMMUTING_TO_WORK, leaveMid.phase)
        assertEquals(BuddyActivity.LEAVING_HOME_TO_BIKE, leaveMid.activity)
        assertTrue(leaveMid.isMoving)
        assertFalse(leaveMid.facingRight)
        assertTrue(leaveMid.normalizedX < AutonomousBuddyEngine.DOOR_KEY_HOOK_X)
        assertTrue(leaveMid.normalizedX > AutonomousBuddyEngine.PORCH_BIKE_X)
        assertEquals(
            abs(leaveMid.normalizedX - AutonomousBuddyEngine.DOOR_KEY_HOOK_X) * 248f / 15.5f,
            leaveMid.walkCyclePhase,
            0.001f
        )
        assertTrue(leaveMid.bikeParkedAtHome)
        assertFalse(leaveMid.keysHungOnHook)
        assertFalse(leaveMid.wearingHelmet)

        val leaveSettled = engine.evaluate(weekday(8, 30, 15), defaultSchedule, animTimeSec = 15f)
        assertEquals(BuddyActivity.LEAVING_HOME_TO_BIKE, leaveSettled.activity)
        assertEquals(AutonomousBuddyEngine.PORCH_BIKE_X, leaveSettled.normalizedX, 0.0001f)
        assertFalse(leaveSettled.isMoving)
        assertEquals(0f, leaveSettled.walkCyclePhase, 0.0001f)

        // 08:30:40..08:31:30 -> MOUNTING_ADV160_HOME (helmet on at >= 0.35f, rolls out at >= 0.65f)
        val mountEarly = engine.evaluate(weekday(8, 30, 50), defaultSchedule, animTimeSec = 50f)
        assertEquals(DailyPhase.COMMUTING_TO_WORK, mountEarly.phase)
        assertEquals(BuddyActivity.MOUNTING_ADV160_HOME, mountEarly.activity)
        assertEquals(AutonomousBuddyEngine.PORCH_BIKE_X, mountEarly.normalizedX, 0.0001f)
        assertFalse(mountEarly.wearingHelmet) // progress 0.20 < 0.35
        assertTrue(mountEarly.bikeParkedAtHome)
        assertFalse(mountEarly.isMoving)

        val mountHelmetOn = engine.evaluate(weekday(8, 31, 5), defaultSchedule, animTimeSec = 65f)
        assertEquals(BuddyActivity.MOUNTING_ADV160_HOME, mountHelmetOn.activity)
        assertTrue(mountHelmetOn.wearingHelmet) // progress 0.50 >= 0.35
        assertTrue(mountHelmetOn.bikeParkedAtHome) // progress 0.50 < 0.65

        val mountRollingOut = engine.evaluate(weekday(8, 31, 20), defaultSchedule, animTimeSec = 80f)
        assertEquals(BuddyActivity.MOUNTING_ADV160_HOME, mountRollingOut.activity)
        assertTrue(mountRollingOut.wearingHelmet)
        assertFalse(mountRollingOut.bikeParkedAtHome) // progress 0.80 >= 0.65

        // >= 08:31:30 -> RIDING_ADV160_TO_WORK (open road commute)
        val ridingToWork = engine.evaluate(weekday(8, 45, 0), defaultSchedule, animTimeSec = 900f)
        assertEquals(DailyPhase.COMMUTING_TO_WORK, ridingToWork.phase)
        assertEquals(BuddyActivity.RIDING_ADV160_TO_WORK, ridingToWork.activity)
        assertTrue(ridingToWork.wearingHelmet)
        assertTrue(ridingToWork.facingRight)
        assertFalse(ridingToWork.bikeParkedAtHome)

        // 09:00:00..09:00:45 -> ARRIVING_OFFICE_PARK (helmet comes off at 0.6f)
        val officeParkHelmetOn = engine.evaluate(weekday(9, 0, 15), defaultSchedule, animTimeSec = 15f)
        assertEquals(DailyPhase.WORKING, officeParkHelmetOn.phase)
        assertEquals(BuddyActivity.ARRIVING_OFFICE_PARK, officeParkHelmetOn.activity)
        assertEquals(AutonomousBuddyEngine.OFFICE_DOOR_X, officeParkHelmetOn.normalizedX, 0.0001f)
        assertTrue(officeParkHelmetOn.wearingHelmet) // 15/45 = 0.33 < 0.60
        assertFalse(officeParkHelmetOn.isMoving)

        val officeParkHelmetOff = engine.evaluate(weekday(9, 0, 35), defaultSchedule, animTimeSec = 35f)
        assertEquals(BuddyActivity.ARRIVING_OFFICE_PARK, officeParkHelmetOff.activity)
        assertFalse(officeParkHelmetOff.wearingHelmet) // 35/45 = 0.78 >= 0.60

        // 09:00:45..09:01:20 -> ENTERING_OFFICE_DOOR (brisk walk through door)
        val enteringOffice = engine.evaluate(weekday(9, 0, 45, nanos = 600_000_000), defaultSchedule, animTimeSec = 45.6f)
        assertEquals(DailyPhase.WORKING, enteringOffice.phase)
        assertEquals(BuddyActivity.ENTERING_OFFICE_DOOR, enteringOffice.activity)
        assertTrue(enteringOffice.isMoving)
        assertFalse(enteringOffice.facingRight)
        assertTrue(enteringOffice.normalizedX < AutonomousBuddyEngine.OFFICE_DOOR_X)
        assertFalse(enteringOffice.wearingHelmet)

        // 09:01:20..09:02:00 -> WALKING_TO_DESK briskly (~4.2s) then TYPING_AT_DESK
        val walkingToDesk = engine.evaluate(weekday(9, 1, 22), defaultSchedule, animTimeSec = 82f)
        assertEquals(DailyPhase.WORKING, walkingToDesk.phase)
        assertEquals(BuddyActivity.WALKING_TO_DESK, walkingToDesk.activity)
        assertTrue(walkingToDesk.isMoving)
        assertFalse(walkingToDesk.facingRight)

        val arrivedTyping = engine.evaluate(weekday(9, 1, 30), defaultSchedule, animTimeSec = 90f)
        assertEquals(DailyPhase.WORKING, arrivedTyping.phase)
        assertEquals(BuddyActivity.TYPING_AT_DESK, arrivedTyping.activity)
        assertEquals(AutonomousBuddyEngine.DESK_X, arrivedTyping.normalizedX, 0.0001f)
        assertTrue(arrivedTyping.facingRight)
        assertFalse(arrivedTyping.isMoving)
    }

    @Test
    fun officeDepartureAdv160CommuteHomeAndArrivingHome_followsAllActsWithZeroSnapBack() {
        // 17:58:00..17:59:00 -> PACKING_UP_WORK at DESK_X
        val packingEarly = engine.evaluate(weekday(17, 58, 30), defaultSchedule, animTimeSec = 100f)
        assertEquals(DailyPhase.WORKING, packingEarly.phase)
        assertEquals(BuddyActivity.PACKING_UP_WORK, packingEarly.activity)
        assertEquals(AutonomousBuddyEngine.DESK_X, packingEarly.normalizedX, 0.0001f)
        assertFalse(packingEarly.isMoving)
        assertEquals(0f, packingEarly.walkCyclePhase, 0.0001f)

        // 17:59:00..18:00:00 -> LEAVING_OFFICE_TO_BIKE (brisk ~5.2s walk from DESK_X to OFFICE_DOOR_X)
        val leavingMid = engine.evaluate(weekday(17, 59, 2), defaultSchedule, animTimeSec = 122f)
        assertEquals(DailyPhase.WORKING, leavingMid.phase)
        assertEquals(BuddyActivity.LEAVING_OFFICE_TO_BIKE, leavingMid.activity)
        assertTrue(leavingMid.isMoving)
        assertTrue(leavingMid.facingRight)
        assertTrue(leavingMid.normalizedX > AutonomousBuddyEngine.DESK_X)
        assertTrue(leavingMid.normalizedX < AutonomousBuddyEngine.OFFICE_DOOR_X)
        assertEquals(
            abs(leavingMid.normalizedX - AutonomousBuddyEngine.DESK_X) * 248f / 15.5f,
            leavingMid.walkCyclePhase,
            0.001f
        )

        val leavingAtDoor = engine.evaluate(weekday(17, 59, 10), defaultSchedule, animTimeSec = 130f)
        assertEquals(BuddyActivity.LEAVING_OFFICE_TO_BIKE, leavingAtDoor.activity)
        assertEquals(AutonomousBuddyEngine.OFFICE_DOOR_X, leavingAtDoor.normalizedX, 0.0001f)
        assertFalse(leavingAtDoor.isMoving)

        // 18:00:00..18:01:00 -> MOUNTING_ADV160_OFFICE (helmet on at >= 0.35f)
        val mountOfficeEarly = engine.evaluate(weekday(18, 0, 10), defaultSchedule, animTimeSec = 10f)
        assertEquals(DailyPhase.MOTORCYCLE_COMMUTE_HOME, mountOfficeEarly.phase)
        assertEquals(BuddyActivity.MOUNTING_ADV160_OFFICE, mountOfficeEarly.activity)
        assertEquals(AutonomousBuddyEngine.OFFICE_DOOR_X, mountOfficeEarly.normalizedX, 0.0001f)
        assertTrue(mountOfficeEarly.facingRight)
        assertFalse(mountOfficeEarly.wearingHelmet) // 10/60 = 0.167 < 0.35
        assertFalse(mountOfficeEarly.isMoving)

        val mountOfficeHelmet = engine.evaluate(weekday(18, 0, 30), defaultSchedule, animTimeSec = 30f)
        assertEquals(BuddyActivity.MOUNTING_ADV160_OFFICE, mountOfficeHelmet.activity)
        assertTrue(mountOfficeHelmet.wearingHelmet) // 30/60 = 0.50 >= 0.35

        // Riding Honda ADV 160 home: [18:01, 18:27)
        val rideStart = engine.evaluate(weekday(18, 1, 0), defaultSchedule, animTimeSec = 1.0f)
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
        assertTrue(parkEarly.wearingHelmet)
        assertTrue(parkEarly.bikeParkedAtHome)
        assertFalse(parkEarly.keysHungOnHook)
        assertFalse(parkEarly.isMoving)
        assertEquals("HOME · PARKING ADV160", parkEarly.statusLabel)

        val parkEnd = engine.evaluate(weekday(18, 28, 11), defaultSchedule, animTimeSec = 71f)
        assertEquals(BuddyActivity.PARKING_ADV160, parkEnd.activity)
        assertFalse(parkEnd.wearingHelmet)
        assertEquals(AutonomousBuddyEngine.PORCH_BIKE_X, parkEnd.normalizedX, 0.0001f)
        assertFalse(parkEnd.isMoving)

        // Act 2 start (72s = 18:28:12): Zero snap-back from PARKING_ADV160 dismount X
        val enteringStart = engine.evaluate(weekday(18, 28, 12), defaultSchedule, animTimeSec = 72f)
        assertEquals(BuddyActivity.ENTERING_HOME_DOOR, enteringStart.activity)
        assertEquals(parkEnd.normalizedX, enteringStart.normalizedX, 0.0001f)
        assertTrue(enteringStart.facingRight)
        assertTrue(enteringStart.isMoving)

        // Act 2 brisk mid-walk (0.6s into 1.2s walk = 18:28:12.6): Distance-coupled 15.5u stride
        val enteringMid = engine.evaluate(weekday(18, 28, 12, nanos = 600_000_000), defaultSchedule, animTimeSec = 72.6f)
        assertEquals(DailyPhase.ARRIVING_HOME, enteringMid.phase)
        assertEquals(BuddyActivity.ENTERING_HOME_DOOR, enteringMid.activity)
        assertTrue(
            enteringMid.normalizedX > AutonomousBuddyEngine.PORCH_BIKE_X &&
                enteringMid.normalizedX < AutonomousBuddyEngine.DOOR_KEY_HOOK_X
        )
        assertTrue(enteringMid.facingRight)
        assertTrue(enteringMid.isMoving)
        assertEquals(
            abs(enteringMid.normalizedX - AutonomousBuddyEngine.PORCH_BIKE_X) * 248f / 15.5f,
            enteringMid.walkCyclePhase,
            0.001f
        )
        assertFalse(enteringMid.wearingHelmet)
        assertTrue(enteringMid.bikeParkedAtHome)
        assertFalse(enteringMid.keysHungOnHook)

        // Act 2 settled briskly after 1.2s (18:28:15): arrived cleanly at DOOR_KEY_HOOK_X
        val enteringSettled = engine.evaluate(weekday(18, 28, 15), defaultSchedule, animTimeSec = 75f)
        assertEquals(BuddyActivity.ENTERING_HOME_DOOR, enteringSettled.activity)
        assertEquals(AutonomousBuddyEngine.DOOR_KEY_HOOK_X, enteringSettled.normalizedX, 0.0001f)
        assertFalse(enteringSettled.isMoving)

        // Act 3 of ARRIVING_HOME (70%..100% = 126..180s): Hanging keys on door hook
        val hangingKeys = engine.evaluate(weekday(18, 29, 30), defaultSchedule, animTimeSec = 150f)
        assertEquals(DailyPhase.ARRIVING_HOME, hangingKeys.phase)
        assertEquals(BuddyActivity.HANGING_KEYS, hangingKeys.activity)
        assertEquals(AutonomousBuddyEngine.DOOR_KEY_HOOK_X, hangingKeys.normalizedX, 0.001f)
        assertTrue(hangingKeys.facingRight)
        assertFalse(hangingKeys.isMoving)
        assertTrue(hangingKeys.keysHungOnHook)
        assertEquals("HOME · HANGING KEYS", hangingKeys.statusLabel)
    }

    @Test
    fun homeEvening_cooksAndEatsDinnerOnlyOnceAndNeverRepeatsLater() {
        // 18:30:00..18:40:00 (0..9 min): COOKING_DINNER ONCE, walking briskly from DOOR_KEY_HOOK_X
        val walkToStove = engine.evaluate(weekday(18, 30, 0, nanos = 600_000_000), defaultSchedule, animTimeSec = 0.6f)
        assertEquals(DailyPhase.HOME_EVENING, walkToStove.phase)
        assertEquals(BuddyActivity.COOKING_DINNER, walkToStove.activity)
        assertTrue(walkToStove.isMoving)
        assertTrue(walkToStove.facingRight)
        assertTrue(walkToStove.normalizedX > AutonomousBuddyEngine.DOOR_KEY_HOOK_X)
        assertTrue(walkToStove.normalizedX < AutonomousBuddyEngine.KITCHEN_STOVE_X)

        val cookingSettled = engine.evaluate(weekday(18, 35, 0), defaultSchedule, animTimeSec = 300f)
        assertEquals(DailyPhase.HOME_EVENING, cookingSettled.phase)
        assertEquals(BuddyActivity.COOKING_DINNER, cookingSettled.activity)
        assertEquals(AutonomousBuddyEngine.KITCHEN_STOVE_X, cookingSettled.normalizedX, 0.0001f)
        assertFalse(cookingSettled.facingRight)
        assertFalse(cookingSettled.isMoving)

        // 18:40:00..18:50:00 (10..19 min): EATING_DINNER ONCE at COUCH_TV_X, walking briskly from stove
        val walkToDinner = engine.evaluate(weekday(18, 40, 0, nanos = 600_000_000), defaultSchedule, animTimeSec = 600.6f)
        assertEquals(BuddyActivity.EATING_DINNER, walkToDinner.activity)
        assertTrue(walkToDinner.isMoving)
        assertTrue(walkToDinner.facingRight)

        val eatingSettled = engine.evaluate(weekday(18, 45, 0), defaultSchedule, animTimeSec = 900f)
        assertEquals(DailyPhase.HOME_EVENING, eatingSettled.phase)
        assertEquals(BuddyActivity.EATING_DINNER, eatingSettled.activity)
        assertEquals(AutonomousBuddyEngine.COUCH_TV_X, eatingSettled.normalizedX, 0.0001f)
        assertTrue(eatingSettled.facingRight)
        assertFalse(eatingSettled.isMoving)

        // 18:50:00..18:55:00 (20..24 min): WATERING_PLANT allowed ONCE
        val watering = engine.evaluate(weekday(18, 52, 0), defaultSchedule, animTimeSec = 1320f)
        assertEquals(DailyPhase.HOME_EVENING, watering.phase)
        assertEquals(BuddyActivity.WATERING_PLANT, watering.activity)
        assertEquals(AutonomousBuddyEngine.PLANT_X, watering.normalizedX, 0.0001f)
        assertTrue(watering.facingRight)
        assertFalse(watering.isMoving)

        // 18:55:00..22:15:00 (entire rest of evening): NEVER COOKING_DINNER, EATING_DINNER, or repeated WATERING_PLANT!
        val relaxActivities = mutableSetOf<BuddyActivity>()
        var t = weekday(18, 55, 0)
        val preBedStart = weekday(22, 15, 0)
        while (t.isBefore(preBedStart)) {
            val state = engine.evaluate(t, defaultSchedule, animTimeSec = 60f)
            assertEquals(DailyPhase.HOME_EVENING, state.phase)
            assertFalse(
                "COOKING_DINNER must NEVER repeat after first 10 min of HOME_EVENING (at $t)",
                state.activity == BuddyActivity.COOKING_DINNER
            )
            assertFalse(
                "EATING_DINNER must NEVER repeat after first 20 min of HOME_EVENING (at $t)",
                state.activity == BuddyActivity.EATING_DINNER
            )
            assertFalse(
                "WATERING_PLANT must occur at most ONCE in HOME_EVENING (at $t)",
                state.activity == BuddyActivity.WATERING_PLANT
            )
            relaxActivities.add(state.activity)
            t = t.plusMinutes(1)
        }
        assertEquals(
            setOf(BuddyActivity.READING_ON_COUCH, BuddyActivity.WATCHING_TV_GAMING),
            relaxActivities
        )
    }

    @Test
    fun preBedRoutineToSleep_walksBrisklyTurnsOffLampAndClimbsIntoBed() {
        // Act 1 (0..35% = 22:15:00..22:20:15): Brisk walk COUCH_TV_X -> WARDROBE_X, then changing clothes
        val walkToWardrobe = engine.evaluate(weekday(22, 15, 1), defaultSchedule, animTimeSec = 1f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, walkToWardrobe.phase)
        assertEquals(BuddyActivity.CHANGING_CLOTHES, walkToWardrobe.activity)
        assertTrue(walkToWardrobe.isMoving)
        assertTrue(walkToWardrobe.facingRight)
        assertTrue(walkToWardrobe.normalizedX > AutonomousBuddyEngine.COUCH_TV_X)
        assertTrue(walkToWardrobe.normalizedX < AutonomousBuddyEngine.WARDROBE_X)

        val changingEarly = engine.evaluate(weekday(22, 16, 0), defaultSchedule, animTimeSec = 60f)
        assertEquals(BuddyActivity.CHANGING_CLOTHES, changingEarly.activity)
        assertEquals(AutonomousBuddyEngine.WARDROBE_X, changingEarly.normalizedX, 0.001f)
        assertFalse(changingEarly.wearingPajamas)
        assertFalse(changingEarly.isMoving)
        assertTrue(changingEarly.lampOn)

        val changingLate = engine.evaluate(weekday(22, 19, 0), defaultSchedule, animTimeSec = 240f)
        assertEquals(BuddyActivity.CHANGING_CLOTHES, changingLate.activity)
        assertTrue(changingLate.wearingPajamas)
        assertFalse(changingLate.isMoving)
        assertTrue(changingLate.lampOn)

        // Act 2 (35..70% = 22:20:15..22:25:30): Brisk walk WARDROBE_X -> BATHROOM_SINK_X, then brushing teeth
        val walkToSink = engine.evaluate(weekday(22, 20, 15, nanos = 600_000_000), defaultSchedule, animTimeSec = 315.6f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, walkToSink.phase)
        assertEquals(BuddyActivity.BRUSHING_TEETH, walkToSink.activity)
        assertTrue(walkToSink.isMoving)
        assertTrue(walkToSink.facingRight)
        assertTrue(walkToSink.normalizedX > AutonomousBuddyEngine.WARDROBE_X)
        assertTrue(walkToSink.normalizedX < AutonomousBuddyEngine.BATHROOM_SINK_X)
        assertEquals(
            abs(walkToSink.normalizedX - AutonomousBuddyEngine.WARDROBE_X) * 248f / 15.5f,
            walkToSink.walkCyclePhase,
            0.001f
        )

        val brushing = engine.evaluate(weekday(22, 23, 0), defaultSchedule, animTimeSec = 480f)
        assertEquals(BuddyActivity.BRUSHING_TEETH, brushing.activity)
        assertEquals(AutonomousBuddyEngine.BATHROOM_SINK_X, brushing.normalizedX, 0.001f)
        assertFalse(brushing.isMoving)
        assertTrue(brushing.wearingPajamas)
        assertTrue(brushing.lampOn)

        // Act 3 (70..82% = 22:25:30..22:27:18): Brisk walk BATHROOM_SINK_X -> BED_X
        val walkToBed = engine.evaluate(weekday(22, 25, 30, nanos = 600_000_000), defaultSchedule, animTimeSec = 630.6f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, walkToBed.phase)
        assertEquals(BuddyActivity.GETTING_INTO_BED, walkToBed.activity)
        assertTrue(walkToBed.isMoving)
        assertTrue(walkToBed.facingRight)
        assertTrue(walkToBed.normalizedX > AutonomousBuddyEngine.BATHROOM_SINK_X)
        assertTrue(walkToBed.normalizedX < AutonomousBuddyEngine.BED_X)
        assertEquals(
            abs(walkToBed.normalizedX - AutonomousBuddyEngine.BATHROOM_SINK_X) * 248f / 15.5f,
            walkToBed.walkCyclePhase,
            0.001f
        )
        assertTrue(walkToBed.wearingPajamas)
        assertTrue(walkToBed.lampOn)

        val atBedEdge = engine.evaluate(weekday(22, 26, 30), defaultSchedule, animTimeSec = 690f)
        assertEquals(BuddyActivity.GETTING_INTO_BED, atBedEdge.activity)
        assertEquals(AutonomousBuddyEngine.BED_X, atBedEdge.normalizedX, 0.001f)
        assertFalse(atBedEdge.isMoving)
        assertTrue(atBedEdge.lampOn)

        // Act 4 (82..90% = 22:27:18..22:28:30): TURNING_OFF_LAMP (lampOn clicks false at >= 0.55f)
        val lampBeforeClick = engine.evaluate(weekday(22, 27, 36), defaultSchedule, animTimeSec = 756f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, lampBeforeClick.phase)
        assertEquals(BuddyActivity.TURNING_OFF_LAMP, lampBeforeClick.activity)
        assertEquals(AutonomousBuddyEngine.BED_X, lampBeforeClick.normalizedX, 0.001f)
        assertFalse(lampBeforeClick.isMoving)
        assertTrue(lampBeforeClick.wearingPajamas)
        assertTrue(lampBeforeClick.lampOn) // progress 0.25 < 0.55

        val lampAfterClick = engine.evaluate(weekday(22, 28, 12), defaultSchedule, animTimeSec = 792f)
        assertEquals(BuddyActivity.TURNING_OFF_LAMP, lampAfterClick.activity)
        assertEquals(AutonomousBuddyEngine.BED_X, lampAfterClick.normalizedX, 0.001f)
        assertFalse(lampAfterClick.lampOn) // progress 0.75 >= 0.55

        // Act 5 (90..100% = 22:28:30..22:30:00): CLIMBING_INTO_BED (lampOn = false, blanket pulls up 0f..1f)
        val climbingEarly = engine.evaluate(weekday(22, 28, 45), defaultSchedule, animTimeSec = 825f)
        assertEquals(DailyPhase.PRE_BED_ROUTINE, climbingEarly.phase)
        assertEquals(BuddyActivity.CLIMBING_INTO_BED, climbingEarly.activity)
        assertEquals(AutonomousBuddyEngine.BED_X, climbingEarly.normalizedX, 0.001f)
        assertFalse(climbingEarly.isMoving)
        assertFalse(climbingEarly.lampOn)
        assertTrue(climbingEarly.wearingPajamas)
        assertTrue(climbingEarly.activityProgress in 0.1f..0.3f)

        val climbingLate = engine.evaluate(weekday(22, 29, 51), defaultSchedule, animTimeSec = 891f)
        assertEquals(BuddyActivity.CLIMBING_INTO_BED, climbingLate.activity)
        assertTrue(climbingLate.activityProgress >= 0.85f)
        assertFalse(climbingLate.lampOn)

        // Bedtime 22:30 -> SLEEPING_IN_BED
        val sleeping = engine.evaluate(weekday(22, 30, 0), defaultSchedule, animTimeSec = 900f)
        assertEquals(DailyPhase.SLEEPING, sleeping.phase)
        assertEquals(BuddyActivity.SLEEPING_IN_BED, sleeping.activity)
        assertEquals(AutonomousBuddyEngine.BED_X, sleeping.normalizedX, 0.001f)
        assertFalse(sleeping.isMoving)
        assertTrue(sleeping.wearingPajamas)
        assertFalse(sleeping.lampOn)
    }

    @Test
    fun workdayOrganicMicroBehaviors_producesTypingMajorityAndBriskDistanceCoupledWalks() {
        val observedCounts = mutableMapOf<BuddyActivity, Int>()
        var sawHoldingCoffee = false
        var sawBrewing = false
        var sawWalkingToCoffee = false
        var sawWalkingToDesk = false
        var sawStationaryStretch = false
        var totalSamples = 0

        // Sample every 1 second across morning and afternoon work sessions (after 2-min arrival, before 2-min departure)
        var t = weekday(9, 2, 0)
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
                    }
                    BuddyActivity.SIPPING_COFFEE -> {
                        assertEquals(AutonomousBuddyEngine.COFFEE_X, state.normalizedX, 0.0001f)
                        assertTrue(state.facingRight)
                        assertTrue(state.holdingCoffee)
                        assertFalse(state.isMoving)
                        sawHoldingCoffee = true
                    }
                    BuddyActivity.WALKING_TO_COFFEE -> {
                        sawWalkingToCoffee = true
                        assertFalse(state.facingRight)
                        assertTrue(state.isMoving)
                        assertEquals(
                            abs(state.normalizedX - AutonomousBuddyEngine.DESK_X) * 248f / 15.5f,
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
                        }
                    }
                    else -> Unit
                }
            }
            t = t.plusSeconds(1)
        }

        val typingRatio = (observedCounts[BuddyActivity.TYPING_AT_DESK] ?: 0).toFloat() / totalSamples
        assertTrue("Expected typing to be majority, was $typingRatio", typingRatio in 0.60f..0.88f)
        assertTrue("Expected STRETCHING_AT_WORK during workday", sawStationaryStretch)
        assertTrue("Expected WALKING_TO_COFFEE during workday", sawWalkingToCoffee)
        assertTrue("Expected BREWING_COFFEE during workday", sawBrewing)
        assertTrue("Expected SIPPING_COFFEE during workday", sawHoldingCoffee)
        assertTrue("Expected WALKING_TO_DESK during workday", sawWalkingToDesk)
    }

    @Test
    fun scheduledBreaks_returnExpectedActivitiesAndFacing() {
        val lunch = engine.evaluate(weekday(12, 30, 0), defaultSchedule, animTimeSec = 4f)
        assertEquals(DailyPhase.SCHEDULED_BREAK, lunch.phase)
        assertEquals(BuddyActivity.BREAK_EATING_LUNCH, lunch.activity)
        assertEquals(AutonomousBuddyEngine.BREAK_TABLE_X, lunch.normalizedX, 0.001f)
        assertFalse(lunch.facingRight)
        assertFalse(lunch.isMoving)

        val breakCoffee = engine.evaluate(weekday(15, 32, 0), defaultSchedule, animTimeSec = 5f)
        assertEquals(DailyPhase.SCHEDULED_BREAK, breakCoffee.phase)
        assertEquals(BuddyActivity.SIPPING_COFFEE, breakCoffee.activity)
        assertEquals(AutonomousBuddyEngine.BREAK_TABLE_X, breakCoffee.normalizedX, 0.001f)
        assertFalse(breakCoffee.facingRight)
        assertTrue(breakCoffee.holdingCoffee)

        val breakRead = engine.evaluate(weekday(15, 40, 0), defaultSchedule, animTimeSec = 6f)
        assertEquals(DailyPhase.SCHEDULED_BREAK, breakRead.phase)
        assertEquals(BuddyActivity.BREAK_READING, breakRead.activity)
        assertEquals(AutonomousBuddyEngine.BREAK_TABLE_X, breakRead.normalizedX, 0.001f)
        assertFalse(breakRead.facingRight)
        assertFalse(breakRead.holdingCoffee)
    }

    @Test
    fun weekendHome_cooksAndEatsOnlyAtLunchAndDinnerAndVerifiesBriskWalks() {
        val observedStationary = mutableSetOf<BuddyActivity>()
        var sawTransitionWalk = false

        var t = saturday(8, 0, 0)
        val end = saturday(22, 0, 0)
        while (t.isBefore(end)) {
            val transitionState = engine.evaluate(t.plusNanos(600_000_000), defaultSchedule, animTimeSec = 0.6f)
            if (transitionState.isMoving) {
                sawTransitionWalk = true
                assertTrue(transitionState.walkCyclePhase > 0f)
            } else {
                assertEquals(0f, transitionState.walkCyclePhase, 0.0001f)
            }

            val settled = engine.evaluate(t.plusSeconds(30), defaultSchedule, animTimeSec = 30f)
            assertEquals(DailyPhase.WEEKEND_HOME, settled.phase)
            assertTrue(settled.bikeParkedAtHome)
            assertTrue(settled.keysHungOnHook)
            assertTrue(settled.lampOn)
            assertFalse(settled.wearingPajamas)
            assertFalse(settled.isMoving)

            val minuteOfDay = t.hour * 60 + t.minute
            val inLunchCook = minuteOfDay in (12 * 60) until (12 * 60 + 10)
            val inLunchEat = minuteOfDay in (12 * 60 + 10) until (12 * 60 + 20)
            val inDinnerCook = minuteOfDay in (18 * 60) until (18 * 60 + 10)
            val inDinnerEat = minuteOfDay in (18 * 60 + 10) until (18 * 60 + 20)

            when {
                inLunchCook || inDinnerCook -> {
                    assertEquals(BuddyActivity.COOKING_DINNER, settled.activity)
                    assertEquals(AutonomousBuddyEngine.KITCHEN_STOVE_X, settled.normalizedX, 0.0001f)
                    assertFalse(settled.facingRight)
                }
                inLunchEat || inDinnerEat -> {
                    assertEquals(BuddyActivity.EATING_DINNER, settled.activity)
                    assertEquals(AutonomousBuddyEngine.COUCH_TV_X, settled.normalizedX, 0.0001f)
                    assertTrue(settled.facingRight)
                }
                else -> {
                    assertFalse("Must not cook outside lunch/dinner on weekend (at $t)", settled.activity == BuddyActivity.COOKING_DINNER)
                    assertFalse("Must not eat outside lunch/dinner on weekend (at $t)", settled.activity == BuddyActivity.EATING_DINNER)
                }
            }

            observedStationary.add(settled.activity)
            t = t.plusMinutes(5)
        }

        assertTrue(sawTransitionWalk)
        assertTrue(observedStationary.contains(BuddyActivity.COOKING_DINNER))
        assertTrue(observedStationary.contains(BuddyActivity.EATING_DINNER))
        assertTrue(observedStationary.contains(BuddyActivity.READING_ON_COUCH))
        assertTrue(observedStationary.contains(BuddyActivity.WATCHING_TV_GAMING))
        assertTrue(observedStationary.contains(BuddyActivity.WATERING_PLANT))
    }

    @Test
    fun morningPrep_transitionsBrisklyFromSinkToStoveToKeyHook() {
        // Default schedule: wake 6:30, wake window 15m -> prep [6:45, 8:30) = 105 min (6300s)
        // stoveStart = 0.45 * 6300 = 2835s -> 7:32:15 (walk ~4.04s to stove)
        // doorStart = 0.85 * 6300 = 5355s -> 8:14:15 (walk ~1.2s to key hook)
        val atSink = engine.evaluate(weekday(7, 0, 0), defaultSchedule, animTimeSec = 10f)
        assertEquals(DailyPhase.MORNING_PREP, atSink.phase)
        assertEquals(AutonomousBuddyEngine.BATHROOM_SINK_X, atSink.normalizedX, 0.001f)
        assertFalse(atSink.isMoving)

        val walkToStove = engine.evaluate(weekday(7, 32, 17), defaultSchedule, animTimeSec = 20f)
        assertEquals(DailyPhase.MORNING_PREP, walkToStove.phase)
        assertTrue(walkToStove.isMoving)
        assertFalse(walkToStove.facingRight)
        assertTrue(walkToStove.normalizedX < AutonomousBuddyEngine.BATHROOM_SINK_X)
        assertTrue(walkToStove.normalizedX > AutonomousBuddyEngine.KITCHEN_STOVE_X)
        assertEquals(
            abs(walkToStove.normalizedX - AutonomousBuddyEngine.BATHROOM_SINK_X) * 248f / 15.5f,
            walkToStove.walkCyclePhase,
            0.001f
        )

        val atStove = engine.evaluate(weekday(7, 32, 25), defaultSchedule, animTimeSec = 30f)
        assertEquals(AutonomousBuddyEngine.KITCHEN_STOVE_X, atStove.normalizedX, 0.001f)
        assertFalse(atStove.facingRight)
        assertFalse(atStove.isMoving)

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
