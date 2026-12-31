package com.clockmate.app.render3d

import com.clockmate.app.clock.MechanicAction
import com.clockmate.app.clock.MechanicActorState
import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.DailyPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

class PoseBlender3DTest {

    @Test
    fun all34Activities_blendSmoothlyWithoutSnappingOrNaN() {
        val activities = BuddyActivity.entries
        assertEquals("Expected all 34 BuddyActivity enum entries", 34, activities.size)

        val blender = BuddyPoseBlender()
        var timeSec = 0f

        for ((index, activity) in activities.withIndex()) {
            val state = sampleBuddyState(
                activity = activity,
                animTimeSec = timeSec,
                activityProgress = 0.5f,
                isMoving = index % 4 == 0 && activity != BuddyActivity.SLEEPING_IN_BED &&
                    activity != BuddyActivity.SNOOZED_UNDER_BLANKET,
                walkCyclePhase = (index * 0.37f) % 1f
            )

            val poseBefore = blender.currentPose
            val target = blender.computeTargetPose(
                state = state,
                clockGlanceWeight = 0f,
                tapReactionTimeSec = 0f,
                sleepHourBucket = index
            )
            assertValidPose("Target pose for $activity", target)

            // Single 60fps frame step must blend smoothly, not snap instantaneously
            val afterOneFrame = blender.update(
                dtSec = 1f / 60f,
                state = state,
                clockGlanceWeight = 0f,
                tapReactionTimeSec = 0f,
                sleepHourBucket = index
            )
            assertValidPose("After 1 frame for $activity", afterOneFrame)

            val fullDelta = poseDifference(poseBefore, target)
            if (fullDelta > 0.15f) {
                val stepDelta = poseDifference(poseBefore, afterOneFrame)
                assertTrue(
                    "Activity $activity snapped too abruptly on 16ms frame (step=$stepDelta, full=$fullDelta)",
                    stepDelta < fullDelta * 0.65f
                )
                assertTrue(
                    "Activity $activity made no progress toward target on 16ms frame",
                    stepDelta > 0f
                )
            }

            // Simulate 0.5s of 60fps frames and confirm FK transforms stay finite
            repeat(30) {
                timeSec += 1f / 60f
                val stepState = state.copy(
                    animTimeSec = timeSec,
                    walkCyclePhase = if (state.isMoving) (state.walkCyclePhase + 0.04f) else 0f
                )
                val p = blender.update(
                    dtSec = 1f / 60f,
                    state = stepState,
                    sleepHourBucket = index
                )
                assertValidPose("Streaming pose for $activity", p)
            }

            val bones = SkeletonRig3D.computeWorldBoneTransforms(Mat4Util.identity(), blender.currentPose)
            assertEquals(BoneId.entries.size, bones.size)
            for ((bone, mat) in bones) {
                assertValidMatrix("FK matrix for $activity / $bone", mat)
            }
        }
    }

    @Test
    fun all4SleepPositions_areDistinctValidAndRollOverSmoothly() {
        val blender = BuddyPoseBlender()
        val sleepPoses = mutableMapOf<SleepPosition, HumanoidPose>()

        for (bucket in 0 until SleepPosition.entries.size) {
            val expectedPos = BuddyPoseBlender.resolveSleepPosition(bucket)
            val sleepState = sampleBuddyState(
                activity = BuddyActivity.SLEEPING_IN_BED,
                phase = DailyPhase.SLEEPING,
                wearingPajamas = true,
                animTimeSec = 1.0f
            )
            val target = blender.computeTargetPose(sleepState, sleepHourBucket = bucket)
            assertValidPose("Sleep target $expectedPos", target)
            assertTrue(
                "Duvet should cover Buddy while sleeping in $expectedPos",
                target.duvetPullFraction in 0.65f..0.95f
            )
            sleepPoses[expectedPos] = target
        }

        assertEquals(4, sleepPoses.size)

        // Verify every pair of the 4 sleep positions is clearly distinct
        val list = SleepPosition.entries
        for (i in list.indices) {
            for (j in i + 1 until list.size) {
                val a = sleepPoses.getValue(list[i])
                val b = sleepPoses.getValue(list[j])
                val diff = poseDifference(a, b)
                assertTrue(
                    "Sleep positions ${list[i]} and ${list[j]} must be distinct (diff=$diff)",
                    diff > 0.8f
                )
            }
        }

        // Verify smooth slow (~2.5s) rollover from bucket 0 to bucket 1
        val sleepState = sampleBuddyState(
            activity = BuddyActivity.SLEEPING_IN_BED,
            phase = DailyPhase.SLEEPING,
            wearingPajamas = true,
            animTimeSec = 0f
        )
        // Settle into bucket 0
        repeat(240) {
            blender.update(dtSec = 1f / 60f, state = sleepState, sleepHourBucket = 0)
        }
        val settled0 = blender.currentPose

        // Trigger rollover to bucket 1 and step 0.5s (should be mid-rollover, neither stuck nor snapped)
        repeat(30) {
            blender.update(dtSec = 1f / 60f, state = sleepState, sleepHourBucket = 1)
        }
        val midRollover = blender.currentPose
        assertValidPose("Mid sleep rollover", midRollover)
        val target1 = blender.computeTargetPose(sleepState, sleepHourBucket = 1)

        val distFromStart = poseDifference(settled0, midRollover)
        val distToTarget = poseDifference(midRollover, target1)
        assertTrue("Rollover should have begun moving away from start (dist=$distFromStart)", distFromStart > 0.25f)
        assertTrue("Rollover should still be smoothly gliding at 0.5s (remaining=$distToTarget)", distToTarget > 0.25f)

        // After ~3.5 more seconds, rollover converges cleanly to bucket 1
        repeat(210) {
            blender.update(dtSec = 1f / 60f, state = sleepState, sleepHourBucket = 1)
        }
        val settled1 = blender.currentPose
        assertValidPose("Settled sleep rollover", settled1)
        assertTrue(
            "Rollover should converge near target after 4s (remaining=${poseDifference(settled1, target1)})",
            poseDifference(settled1, target1) < 0.08f
        )

        // Verify SNOOZED_UNDER_BLANKET pulls duvet all the way up
        val snoozedState = sampleBuddyState(
            activity = BuddyActivity.SNOOZED_UNDER_BLANKET,
            phase = DailyPhase.SLEEPING,
            wearingPajamas = true
        )
        repeat(180) {
            blender.update(dtSec = 1f / 60f, state = snoozedState, sleepHourBucket = 0)
        }
        assertTrue("Snoozed duvet should pull near 1.0", blender.currentPose.duvetPullFraction > 0.95f)
    }

    @Test
    fun diegeticClockGlance_tiltsHeadUpward_andTapReactionTurnsHead() {
        val blender = BuddyPoseBlender()
        val deskState = sampleBuddyState(activity = BuddyActivity.TYPING_AT_DESK, animTimeSec = 2f)

        // Settle without glance
        repeat(90) {
            blender.update(dtSec = 1f / 60f, state = deskState, clockGlanceWeight = 0f)
        }
        val baselinePose = blender.currentPose
        val baselineHeadM = SkeletonRig3D.computeWorldBoneTransforms(Mat4Util.identity(), baselinePose)
            .getValue(BoneId.HEAD)
        // Column 2 (indices 8, 9, 10) is the bone's forward +Z axis in world space; index 9 is its Y component
        val baselineForwardY = baselineHeadM[9]

        // Apply diegetic clock glance
        repeat(60) {
            blender.update(dtSec = 1f / 60f, state = deskState, clockGlanceWeight = 1.0f)
        }
        val glancePose = blender.currentPose
        assertValidPose("Glance pose", glancePose)
        assertTrue(
            "Clock glance should set positive upward headLookPitchDeg (was ${glancePose.headLookPitchDeg})",
            glancePose.headLookPitchDeg > 20f
        )
        val glanceHeadM = SkeletonRig3D.computeWorldBoneTransforms(Mat4Util.identity(), glancePose)
            .getValue(BoneId.HEAD)
        val glanceForwardY = glanceHeadM[9]
        assertTrue(
            "FK head forward vector should tilt upward (+Y) during clock glance (baseline=$baselineForwardY, glance=$glanceForwardY)",
            glanceForwardY > baselineForwardY + 0.25f
        )

        // Verify tap-to-interact reaction turns head toward viewer smoothly
        val tapBlender = BuddyPoseBlender()
        repeat(40) {
            tapBlender.update(
                dtSec = 1f / 60f,
                state = deskState,
                clockGlanceWeight = 0f,
                tapReactionTimeSec = 0.65f
            )
        }
        assertValidPose("Tap reaction pose", tapBlender.currentPose)
        assertTrue(
            "Tap reaction should turn head toward viewer (yaw=${tapBlender.currentPose.headLookYawDeg})",
            abs(tapBlender.currentPose.headLookYawDeg) > 10f
        )
    }

    @Test
    fun mechanicPoseBlender_allActionsValid_andTapGlassWaveBringsHandCloseToGlass() {
        val blender = MechanicPoseBlender()

        // Verify every MechanicAction produces valid poses & FK transforms
        for ((idx, action) in MechanicAction.entries.withIndex()) {
            val state = sampleMechanicState(action = action, animTimeSec = idx * 0.4f + 0.2f)
            repeat(20) {
                val pose = blender.update(dtSec = 1f / 60f, state = state, glassWaveTimeSec = 0f)
                assertValidPose("Mechanic pose for $action", pose)
            }
            val bones = SkeletonRig3D.computeWorldBoneTransforms(Mat4Util.identity(), blender.currentPose)
            for ((bone, mat) in bones) {
                assertValidMatrix("Mechanic FK for $action / $bone", mat)
            }
        }

        // Verify stepping back (WALKING_IN) -> dreamy depth (~0.55f)
        val walkingState = sampleMechanicState(action = MechanicAction.WALKING_IN, animTimeSec = 1.0f)
        repeat(60) {
            blender.update(dtSec = 1f / 60f, state = walkingState, glassWaveTimeSec = 0f)
        }
        assertTrue(
            "Walking mechanic should stand back for soft frosted blur (depth=${blender.handDepthFromGlass})",
            blender.handDepthFromGlass > 0.45f
        )

        // Verify ASSEMBLING / ALARM_BANGING presses right against glass (~0.04f)
        val assemblingState = sampleMechanicState(action = MechanicAction.ASSEMBLING, animTimeSec = 1.5f)
        repeat(60) {
            blender.update(dtSec = 1f / 60f, state = assemblingState, glassWaveTimeSec = 0f)
        }
        assertTrue(
            "Assembling mechanic should press bar flush against glass (depth=${blender.handDepthFromGlass})",
            blender.handDepthFromGlass < 0.08f
        )

        // Reset back to walking depth, then trigger Tap-Glass Wave -> hand rises & moves close (< 0.15f)!
        repeat(60) {
            blender.update(dtSec = 1f / 60f, state = walkingState, glassWaveTimeSec = 0f)
        }
        val beforeWaveBones = SkeletonRig3D.computeWorldBoneTransforms(Mat4Util.identity(), blender.currentPose)
        val handYBefore = SkeletonRig3D.getHandWorldMatrix(beforeWaveBones, isRight = true)[13]

        var waveSec = 0f
        repeat(35) {
            waveSec += 1f / 60f
            blender.update(dtSec = 1f / 60f, state = walkingState, glassWaveTimeSec = waveSec)
        }
        assertValidPose("Glass wave pose", blender.currentPose)
        assertTrue(
            "Tap-glass wave must bring mechanic hand close to glass (< 0.15f, was ${blender.handDepthFromGlass})",
            blender.handDepthFromGlass < 0.15f
        )
        val waveBones = SkeletonRig3D.computeWorldBoneTransforms(Mat4Util.identity(), blender.currentPose)
        val handYWave = SkeletonRig3D.getHandWorldMatrix(waveBones, isRight = true)[13]
        assertTrue(
            "Tap-glass wave should raise mechanic's right hand (before=$handYBefore, wave=$handYWave)",
            handYWave > handYBefore + 0.35f
        )
    }

    @Test
    fun skeletonRig3D_neutralStandingHeightMatchesCanonicalMeters() {
        val bones = SkeletonRig3D.computeWorldBoneTransforms(Mat4Util.identity(), HumanoidPose())
        val headPivot = SkeletonRig3D.getBoneWorldPosition(bones, BoneId.HEAD)
        val crownY = headPivot.y + 0.12f + SkeletonRig3D.HEAD_RADIUS_M
        assertEquals(SkeletonRig3D.STANDING_HEIGHT_M, crownY, 0.01f)
    }

    @Test
    fun adv160RideAndWalkBob_matchCanonicalContactClearances() {
        val blender = BuddyPoseBlender()
        val rideState = sampleBuddyState(
            activity = BuddyActivity.RIDING_ADV160_TO_WORK,
            phase = DailyPhase.COMMUTING_TO_WORK,
            wearingHelmet = true,
            animTimeSec = 0f
        )
        val ridePose = blender.computeTargetPose(rideState)
        assertEquals("ADV 160 ride pose must not duplicate vertical road bounce", 0f, ridePose.rootOffset.y, 1e-4f)

        // With rider mounted at bike seat offset (-0.14f, 0.05f, 0f) facing +X (yaw +90deg)
        val riderBase = Mat4Util.trs(Vec3(-0.14f, 0.05f, 0f), Quat.fromEuler(0f, 90f, 0f))
        val bones = SkeletonRig3D.computeWorldBoneTransforms(riderBase, ridePose)
        val lHand = SkeletonRig3D.getHandWorldMatrix(bones, isRight = false)
        val rHand = SkeletonRig3D.getHandWorldMatrix(bones, isRight = true)
        val lHandPos = Vec3(lHand[12], lHand[13], lHand[14])
        val rHandPos = Vec3(rHand[12], rHand[13], rHand[14])
        val lGripDist = (lHandPos - HondaAdv160Mesh3D.LEFT_GRIP_LOCAL).length()
        val rGripDist = (rHandPos - HondaAdv160Mesh3D.RIGHT_GRIP_LOCAL).length()
        assertTrue("Left hand should lock near ADV 160 grip (dist=$lGripDist)", lGripDist < 0.04f)
        assertTrue("Right hand should lock near ADV 160 grip (dist=$rGripDist)", rGripDist < 0.04f)

        // Walk cycle bob must never dip below floor Y = 0
        for (step in 0..20) {
            val walkState = sampleBuddyState(
                activity = BuddyActivity.WALKING_TO_DESK,
                isMoving = true,
                walkCyclePhase = step / 20f
            )
            val walkPose = blender.computeTargetPose(walkState)
            assertTrue("Walk verticalBob must be >= 0 (was ${walkPose.rootOffset.y})", walkPose.rootOffset.y >= 0f)
        }
    }

    private fun sampleBuddyState(
        activity: BuddyActivity,
        phase: DailyPhase = DailyPhase.WORKING,
        animTimeSec: Float = 1.0f,
        activityProgress: Float = 0.5f,
        wearingPajamas: Boolean = false,
        wearingHelmet: Boolean = false,
        holdingCoffee: Boolean = false,
        isMoving: Boolean = false,
        walkCyclePhase: Float = 0f
    ): BuddyRenderState = BuddyRenderState(
        phase = phase,
        activity = activity,
        normalizedX = 0.5f,
        facingRight = true,
        animTimeSec = animTimeSec,
        activityProgress = activityProgress,
        wearingPajamas = wearingPajamas,
        wearingHelmet = wearingHelmet,
        bikeParkedAtHome = true,
        keysHungOnHook = true,
        lampOn = true,
        holdingCoffee = holdingCoffee,
        statusLabel = activity.name,
        isMoving = isMoving,
        walkCyclePhase = walkCyclePhase
    )

    private fun sampleMechanicState(
        action: MechanicAction,
        animTimeSec: Float = 1.0f
    ): MechanicActorState = MechanicActorState(
        isHelper = false,
        action = action,
        targetDigitIndex = 3,
        normalizedX = 0.7f,
        climbProgress = 0.5f,
        ladderVisible = action == MechanicAction.CLIMBING_LADDER,
        ladderX = 0.7f,
        toolboxVisible = true,
        toolboxX = 0.5f,
        carriedSegment = null,
        carriedSegmentProgress = 0f,
        showSparks = false,
        sparkSeed = 0,
        animTimeSec = animTimeSec,
        carryingFoldedLadder = action == MechanicAction.WALKING_IN
    )

    private fun poseDifference(a: HumanoidPose, b: HumanoidPose): Float {
        var total = (a.rootOffset - b.rootOffset).length() * 2f +
            quatAngularDistanceRad(a.rootRot, b.rootRot) +
            abs(a.duvetPullFraction - b.duvetPullFraction) +
            abs(a.headLookPitchDeg - b.headLookPitchDeg) * 0.02f +
            abs(a.headLookYawDeg - b.headLookYawDeg) * 0.02f
        for (bone in BoneId.entries) {
            val qa = a.boneRotations[bone] ?: Quat.IDENTITY
            val qb = b.boneRotations[bone] ?: Quat.IDENTITY
            total += quatAngularDistanceRad(qa, qb)
        }
        return total
    }

    private fun quatAngularDistanceRad(a: Quat, b: Quat): Float {
        val na = a.normalized()
        val nb = b.normalized()
        val dot = abs(na.x * nb.x + na.y * nb.y + na.z * nb.z + na.w * nb.w).coerceIn(0f, 1f)
        return 2f * acos(dot)
    }

    private fun assertValidPose(label: String, pose: HumanoidPose) {
        assertTrue("$label: rootOffset.x finite", pose.rootOffset.x.isFinite())
        assertTrue("$label: rootOffset.y finite", pose.rootOffset.y.isFinite())
        assertTrue("$label: rootOffset.z finite", pose.rootOffset.z.isFinite())
        assertValidQuat("$label: rootRot", pose.rootRot)
        assertTrue("$label: duvetPullFraction finite", pose.duvetPullFraction.isFinite())
        assertTrue("$label: headLookYawDeg finite", pose.headLookYawDeg.isFinite())
        assertTrue("$label: headLookPitchDeg finite", pose.headLookPitchDeg.isFinite())
        for ((bone, q) in pose.boneRotations) {
            assertValidQuat("$label: bone $bone", q)
        }
    }

    private fun assertValidQuat(label: String, q: Quat) {
        assertTrue("$label: x finite", q.x.isFinite())
        assertTrue("$label: y finite", q.y.isFinite())
        assertTrue("$label: z finite", q.z.isFinite())
        assertTrue("$label: w finite", q.w.isFinite())
        val len = sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w)
        assertTrue("$label: unit-length quaternion (len=$len)", len in 0.98f..1.02f)
    }

    private fun assertValidMatrix(label: String, m: FloatArray) {
        assertEquals("$label: 16 elements", 16, m.size)
        for (i in m.indices) {
            assertTrue("$label: element[$i] finite", m[i].isFinite())
        }
    }
}
