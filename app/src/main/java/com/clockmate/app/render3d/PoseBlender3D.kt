package com.clockmate.app.render3d

import com.clockmate.app.clock.MechanicAction
import com.clockmate.app.clock.MechanicActorState
import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Stateful 60fps 3D pose blender for Buddy across all 34 [BuddyActivity] states,
 * 4 natural human [SleepPosition] postures, diegetic frosted-clock glances,
 * and tap-to-interact micro-reactions.
 */
class BuddyPoseBlender(
    initialPose: HumanoidPose = HumanoidPose()
) {
    var currentPose: HumanoidPose = initialPose
        private set

    var currentSleepPosition: SleepPosition = SleepPosition.BACK_RELAXED
        private set

    private var lastActivity: BuddyActivity? = null
    private var lastSleepBucket: Int? = null

    /**
     * Advances Buddy's articulated 3D pose smoothly toward the target pose for [state].
     *
     * Uses exponential damping (`Mat4Util.dampFactor`) with Quaternion Slerp on every bone:
     * - Active moves blend crisply (`stiffness ≈ 9.0f`)
     * - Midnight sleep rollovers glide organically over ~2.5s (`stiffness = 1.4f`)
     */
    fun update(
        dtSec: Float,
        state: BuddyRenderState,
        clockGlanceWeight: Float = 0f,
        tapReactionTimeSec: Float = 0f,
        sleepHourBucket: Int = 0
    ): HumanoidPose {
        val safeDt = if (dtSec.isFinite()) dtSec.coerceIn(0f, 0.5f) else 0f
        val sleepPos = resolveSleepPosition(sleepHourBucket)
        currentSleepPosition = sleepPos

        val targetPose = computeTargetPose(
            state = state,
            clockGlanceWeight = clockGlanceWeight,
            tapReactionTimeSec = tapReactionTimeSec,
            sleepHourBucket = sleepHourBucket
        )

        val isSleepActivity = state.activity == BuddyActivity.SLEEPING_IN_BED ||
            state.activity == BuddyActivity.SNOOZED_UNDER_BLANKET
        val wasSleepActivity = lastActivity == BuddyActivity.SLEEPING_IN_BED ||
            lastActivity == BuddyActivity.SNOOZED_UNDER_BLANKET
        val sleepBucketChanged = lastSleepBucket != null && lastSleepBucket != sleepHourBucket

        val stiffness = when {
            isSleepActivity && (wasSleepActivity || sleepBucketChanged) -> SLEEP_ROLLOVER_STIFFNESS
            isSleepActivity -> SLEEP_SETTLE_STIFFNESS
            state.activity == BuddyActivity.CLIMBING_INTO_BED -> CLIMB_BED_STIFFNESS
            state.activity == BuddyActivity.WAKING_UP_STRETCH -> WAKE_STRETCH_STIFFNESS
            else -> ACTIVE_MOVE_STIFFNESS
        }

        val alpha = Mat4Util.dampFactor(stiffness, safeDt)
        currentPose = currentPose.blend(targetPose, alpha)
        lastActivity = state.activity
        lastSleepBucket = sleepHourBucket
        return currentPose
    }

    fun reset(pose: HumanoidPose = HumanoidPose()) {
        currentPose = pose
        lastActivity = null
        lastSleepBucket = null
    }

    /**
     * Pure target pose evaluator for any [BuddyRenderState], [clockGlanceWeight], [tapReactionTimeSec],
     * and [sleepHourBucket].
     */
    fun computeTargetPose(
        state: BuddyRenderState,
        clockGlanceWeight: Float = 0f,
        tapReactionTimeSec: Float = 0f,
        sleepHourBucket: Int = 0
    ): HumanoidPose {
        val basePose = if (state.isMoving) {
            buildWalkPose(state)
        } else {
            buildActivityPose(state, resolveSleepPosition(sleepHourBucket))
        }

        var result = basePose

        // Diegetic Clock Glance: Buddy naturally looks upward toward the giant frosted clock on his wall
        val glanceW = if (clockGlanceWeight.isFinite()) clockGlanceWeight.coerceIn(0f, 1f) else 0f
        if (glanceW > 0.001f && state.activity != BuddyActivity.SLEEPING_IN_BED &&
            state.activity != BuddyActivity.SNOOZED_UNDER_BLANKET
        ) {
            result = result.copy(
                headLookPitchDeg = result.headLookPitchDeg + 28f * glanceW,
                headLookYawDeg = result.headLookYawDeg + 10f * glanceW
            )
        }

        // Tap-to-Interact Micro-Reaction: friendly head turn toward viewer + warm wave/nod
        val tapT = if (tapReactionTimeSec.isFinite()) tapReactionTimeSec.coerceAtLeast(0f) else 0f
        if (tapT > 0.001f && state.activity != BuddyActivity.SLEEPING_IN_BED &&
            state.activity != BuddyActivity.SNOOZED_UNDER_BLANKET
        ) {
            val env = sin(Mat4Util.smoothStep((tapT / TAP_REACTION_DURATION_SEC).coerceIn(0f, 1f)) * PI.toFloat())
            if (env > 0.001f) {
                val nod = sin(tapT * 8.5f) * 8f * env
                val wave = sin(tapT * 11f) * 20f * env
                val viewerYaw = if (state.facingRight) -28f else 28f
                val updatedBones = HashMap(result.boneRotations)
                val canWaveArm = state.activity != BuddyActivity.RIDING_ADV160_TO_WORK &&
                    state.activity != BuddyActivity.RIDING_ADV160_HOME &&
                    !state.holdingCoffee
                if (canWaveArm) {
                    val baseRUpper = updatedBones[BoneId.R_UPPER_ARM] ?: Quat.IDENTITY
                    val baseRFore = updatedBones[BoneId.R_FOREARM] ?: Quat.IDENTITY
                    updatedBones[BoneId.R_UPPER_ARM] = Quat.slerp(
                        baseRUpper,
                        euler(-132f, 0f, -26f + wave * 0.4f),
                        env * 0.85f
                    )
                    updatedBones[BoneId.R_FOREARM] = Quat.slerp(
                        baseRFore,
                        euler(-32f, 0f, -18f + wave),
                        env * 0.85f
                    )
                }
                result = result.copy(
                    boneRotations = updatedBones,
                    headLookYawDeg = result.headLookYawDeg + viewerYaw * env,
                    headLookPitchDeg = result.headLookPitchDeg + 6f * env + nod
                )
            }
        }

        return result
    }

    private fun buildWalkPose(state: BuddyRenderState): HumanoidPose {
        val phase = state.walkCyclePhase * TWO_PI
        val s = sin(phase)
        val c = cos(phase)

        // Realistic stride: hip flexion/extension, knee flexion during swing, subtle double-frequency vertical bob
        val lThighPitch = -30f * s
        val rThighPitch = 30f * s
        val lKneeFlex = 42f * max(0f, c) + 8f * max(0f, -s)
        val rKneeFlex = 42f * max(0f, -c) + 8f * max(0f, s)

        // Contralateral arm swing with relaxed elbow flexion
        val lArmPitch = 24f * s
        val lElbowFlex = -18f - 14f * max(0f, -s)

        val holdCupRight = state.holdingCoffee
        val holdKeysRight = state.activity == BuddyActivity.LEAVING_HOME_TO_BIKE ||
            state.activity == BuddyActivity.LEAVING_OFFICE_TO_BIKE

        val rArmPitch = when {
            holdCupRight -> -38f
            holdKeysRight -> -16f - 12f * s
            else -> -24f * s
        }
        val rElbowFlex = when {
            holdCupRight -> -68f
            holdKeysRight -> -28f
            else -> -18f - 14f * max(0f, s)
        }

        val verticalBob = abs(s) * 0.026f
        val pelvisRoll = s * 3.5f
        val pelvisYaw = -s * 5.5f
        val chestCounterYaw = s * 7.0f

        return HumanoidPose(
            rootOffset = Vec3(0f, verticalBob, 0f),
            rootRot = Quat.IDENTITY,
            boneRotations = mapOf(
                BoneId.PELVIS to euler(2f, pelvisYaw, pelvisRoll),
                BoneId.SPINE to euler(5f, chestCounterYaw * 0.4f, -pelvisRoll * 0.5f),
                BoneId.CHEST to euler(2f, chestCounterYaw * 0.6f, -pelvisRoll * 0.3f),
                BoneId.NECK to euler(-2f, -chestCounterYaw * 0.5f, 0f),
                BoneId.HEAD to euler(-1f, -chestCounterYaw * 0.3f, 0f),
                BoneId.L_UPPER_ARM to euler(lArmPitch, 0f, 5f),
                BoneId.L_FOREARM to euler(lElbowFlex, 0f, 0f),
                BoneId.R_UPPER_ARM to euler(rArmPitch, 0f, -5f),
                BoneId.R_FOREARM to euler(rElbowFlex, 0f, 0f),
                BoneId.L_THIGH to euler(lThighPitch, 0f, 1.5f),
                BoneId.L_SHIN to euler(lKneeFlex, 0f, 0f),
                BoneId.R_THIGH to euler(rThighPitch, 0f, -1.5f),
                BoneId.R_SHIN to euler(rKneeFlex, 0f, 0f)
            )
        )
    }

    private fun buildActivityPose(
        state: BuddyRenderState,
        sleepPosition: SleepPosition
    ): HumanoidPose {
        val t = state.animTimeSec
        val p = state.activityProgress.coerceIn(0f, 1f)
        val breathe = sin(t * 1.9f)

        return when (state.activity) {
            // --- SLEEP & WAKE ---
            BuddyActivity.SLEEPING_IN_BED -> buildSleepPose(sleepPosition, t)

            BuddyActivity.SNOOZED_UNDER_BLANKET -> {
                val slowBreath = sin(t * 1.3f)
                val lieLeft = lieHorizontally(spinDeg = 76f)
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.63f, 0.04f),
                    rootRot = lieLeft,
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(24f + slowBreath * 1.5f, 0f, 0f),
                        BoneId.CHEST to euler(14f + slowBreath * 2.0f, 0f, 0f),
                        BoneId.NECK to euler(12f, 0f, 0f),
                        BoneId.HEAD to euler(14f, -10f, 6f),
                        BoneId.L_UPPER_ARM to euler(-52f, 12f, 14f),
                        BoneId.L_FOREARM to euler(-96f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-48f, -14f, -14f),
                        BoneId.R_FOREARM to euler(-92f, 0f, 0f),
                        BoneId.L_THIGH to euler(-76f, 0f, 4f),
                        BoneId.L_SHIN to euler(88f, 0f, 0f),
                        BoneId.R_THIGH to euler(-72f, 0f, -4f),
                        BoneId.R_SHIN to euler(84f, 0f, 0f)
                    ),
                    duvetPullFraction = 1.0f
                )
            }

            BuddyActivity.WAKING_UP_STRETCH -> {
                // Sitting up on bed edge -> big sleepy overhead stretch -> relaxed ready seat
                val stretchArc = sin(p * PI.toFloat()).coerceIn(0f, 1f)
                val yawn = sin(t * 2.2f) * 4f * stretchArc
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.26f, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(-10f * stretchArc, 0f, 0f),
                        BoneId.CHEST to euler(-8f * stretchArc + breathe * 1.5f, 0f, 0f),
                        BoneId.HEAD to euler(-12f * stretchArc + yawn, sin(t * 0.9f) * 8f, 4f * stretchArc),
                        BoneId.L_UPPER_ARM to euler(-30f - 122f * stretchArc, 0f, 18f + 16f * stretchArc),
                        BoneId.L_FOREARM to euler(-25f - 28f * stretchArc, 0f, -12f * stretchArc),
                        BoneId.R_UPPER_ARM to euler(-30f - 122f * stretchArc, 0f, -18f - 16f * stretchArc),
                        BoneId.R_FOREARM to euler(-25f - 28f * stretchArc, 0f, 12f * stretchArc),
                        BoneId.L_THIGH to euler(-84f, 4f, 3f),
                        BoneId.L_SHIN to euler(84f, 0f, 0f),
                        BoneId.R_THIGH to euler(-84f, -4f, -3f),
                        BoneId.R_SHIN to euler(84f, 0f, 0f)
                    ),
                    duvetPullFraction = (0.35f * (1f - p)).coerceIn(0f, 0.35f)
                )
            }

            // --- MORNING PREP & LEAVING HOME ---
            BuddyActivity.MORNING_WASH_PREP -> {
                val scrub = sin(t * 9.0f)
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.02f, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(12f, 0f, 0f),
                        BoneId.CHEST to euler(8f + breathe * 1.2f, 0f, 0f),
                        BoneId.HEAD to euler(14f, scrub * 4f, 0f),
                        BoneId.L_UPPER_ARM to euler(-28f, 0f, 10f),
                        BoneId.L_FOREARM to euler(-52f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-62f, -12f, -14f),
                        BoneId.R_FOREARM to euler(-88f + scrub * 9f, 0f, 8f),
                        BoneId.L_THIGH to euler(-6f, 0f, 2f),
                        BoneId.L_SHIN to euler(10f, 0f, 0f),
                        BoneId.R_THIGH to euler(-6f, 0f, -2f),
                        BoneId.R_SHIN to euler(10f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.LEAVING_HOME_TO_BIKE,
            BuddyActivity.LEAVING_OFFICE_TO_BIKE -> {
                // Standing at doorway with key fob ready
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(4f, 0f, 0f),
                        BoneId.CHEST to euler(breathe * 1.2f, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-8f, 0f, 6f),
                        BoneId.L_FOREARM to euler(-18f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-34f, 0f, -8f),
                        BoneId.R_FOREARM to euler(-48f, 0f, 0f),
                        BoneId.L_THIGH to euler(-4f, 0f, 2f),
                        BoneId.L_SHIN to euler(6f, 0f, 0f),
                        BoneId.R_THIGH to euler(4f, 0f, -2f),
                        BoneId.R_SHIN to euler(4f, 0f, 0f)
                    )
                )
            }

            // --- HONDA ADV 160 MOUNTING, RIDING & PARKING ---
            BuddyActivity.MOUNTING_ADV160_HOME,
            BuddyActivity.MOUNTING_ADV160_OFFICE -> buildAdv160MountPose(p, t)

            BuddyActivity.RIDING_ADV160_TO_WORK -> buildAdv160RidePose(t, leaningRight = true)

            BuddyActivity.RIDING_ADV160_HOME -> buildAdv160RidePose(t, leaningRight = false)

            BuddyActivity.ARRIVING_OFFICE_PARK,
            BuddyActivity.PARKING_ADV160 -> buildAdv160DismountPose(p, t)

            // --- OFFICE ENTRY & DESK WORK ---
            BuddyActivity.ENTERING_OFFICE_DOOR,
            BuddyActivity.ENTERING_HOME_DOOR -> {
                val push = sin(p * PI.toFloat()).coerceIn(0f, 1f)
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(6f * push, 6f * push, 0f),
                        BoneId.CHEST to euler(breathe * 1.2f, 8f * push, 0f),
                        BoneId.L_UPPER_ARM to euler(-10f, 0f, 6f),
                        BoneId.L_FOREARM to euler(-18f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-24f - 46f * push, 0f, -6f),
                        BoneId.R_FOREARM to euler(-22f - 18f * push, 0f, 0f),
                        BoneId.L_THIGH to euler(-10f * push, 0f, 2f),
                        BoneId.L_SHIN to euler(12f * push, 0f, 0f),
                        BoneId.R_THIGH to euler(8f * push, 0f, -2f),
                        BoneId.R_SHIN to euler(6f * push, 0f, 0f)
                    )
                )
            }

            BuddyActivity.WALKING_TO_DESK,
            BuddyActivity.WALKING_TO_COFFEE -> {
                // Stationary arrival neutral with coffee hold if applicable
                val cup = state.holdingCoffee
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.CHEST to euler(breathe * 1.2f, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-6f, 0f, 6f),
                        BoneId.L_FOREARM to euler(-14f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(if (cup) -38f else -6f, 0f, -6f),
                        BoneId.R_FOREARM to euler(if (cup) -66f else -14f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.TYPING_AT_DESK -> {
                val typeL = sin(t * 11.5f) * 6.5f
                val typeR = sin(t * 11.5f + 2.2f) * 6.5f
                val screenScan = sin(t * 0.85f) * 7f
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.29f, 0f),
                    boneRotations = mapOf(
                        BoneId.PELVIS to euler(0f, 0f, 0f),
                        BoneId.SPINE to euler(10f, 0f, 0f),
                        BoneId.CHEST to euler(5f + breathe * 1.0f, 0f, 0f),
                        BoneId.NECK to euler(4f, screenScan * 0.4f, 0f),
                        BoneId.HEAD to euler(6f, screenScan * 0.6f, 0f),
                        BoneId.L_UPPER_ARM to euler(-38f + typeL * 0.25f, -8f, 10f),
                        BoneId.L_FOREARM to euler(-70f + typeL, 8f, 0f),
                        BoneId.R_UPPER_ARM to euler(-38f + typeR * 0.25f, 8f, -10f),
                        BoneId.R_FOREARM to euler(-70f + typeR, -8f, 0f),
                        BoneId.L_THIGH to euler(-76f, 4f, 2f),
                        BoneId.L_SHIN to euler(76f, 0f, 0f),
                        BoneId.R_THIGH to euler(-76f, -4f, -2f),
                        BoneId.R_SHIN to euler(76f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.STRETCHING_AT_WORK -> {
                val stretchWave = (0.5f + 0.5f * sin(t * 1.25f)).coerceIn(0f, 1f)
                val reach = 0.45f + 0.55f * stretchWave
                HumanoidPose(
                    rootOffset = Vec3(0f, 0.025f * reach, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(-9f * reach, 0f, 0f),
                        BoneId.CHEST to euler(-7f * reach + breathe * 1.5f, 0f, 0f),
                        BoneId.NECK to euler(-6f * reach, 0f, 0f),
                        BoneId.HEAD to euler(-8f * reach, sin(t * 0.7f) * 6f, 0f),
                        BoneId.L_UPPER_ARM to euler(-158f * reach, 0f, 16f + 14f * reach),
                        BoneId.L_FOREARM to euler(-18f * reach, 0f, -14f * reach),
                        BoneId.R_UPPER_ARM to euler(-158f * reach, 0f, -16f - 14f * reach),
                        BoneId.R_FOREARM to euler(-18f * reach, 0f, 14f * reach),
                        BoneId.L_THIGH to euler(3f * reach, 0f, 4f),
                        BoneId.R_THIGH to euler(3f * reach, 0f, -4f)
                    )
                )
            }

            BuddyActivity.BREWING_COFFEE -> {
                val reachCup = Mat4Util.smoothStep(((p - 0.50f) / 0.35f).coerceIn(0f, 1f))
                val weightShift = sin(t * 0.9f) * 3.5f
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.PELVIS to euler(0f, 0f, weightShift),
                        BoneId.SPINE to euler(4f, 0f, -weightShift * 0.6f),
                        BoneId.CHEST to euler(breathe * 1.2f, 0f, 0f),
                        BoneId.HEAD to euler(8f, sin(t * 0.6f) * 5f, 0f),
                        BoneId.L_UPPER_ARM to euler(-14f, 0f, 8f),
                        BoneId.L_FOREARM to euler(-34f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-18f - 34f * reachCup, 0f, -8f),
                        BoneId.R_FOREARM to euler(-26f - 42f * reachCup, 0f, 0f),
                        BoneId.L_THIGH to euler(-3f, 0f, 3f),
                        BoneId.R_THIGH to euler(3f, 0f, -3f)
                    )
                )
            }

            BuddyActivity.SIPPING_COFFEE -> {
                // Smooth periodic sip cycle: hold warm mug at chest -> lift to mouth -> savor -> lower
                val sipCycle = ((t % 4.5f) + 4.5f) % 4.5f
                val sipAmount = when {
                    sipCycle < 1.2f -> Mat4Util.smoothStep(sipCycle / 1.2f)
                    sipCycle < 2.2f -> 1f
                    sipCycle < 3.4f -> 1f - Mat4Util.smoothStep((sipCycle - 2.2f) / 1.2f)
                    else -> 0f
                }
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(-2f * sipAmount, 0f, 0f),
                        BoneId.CHEST to euler(breathe * 1.2f, 0f, 0f),
                        BoneId.HEAD to euler(-7f * sipAmount, sin(t * 0.5f) * 4f, 0f),
                        BoneId.L_UPPER_ARM to euler(-12f, 0f, 8f),
                        BoneId.L_FOREARM to euler(-28f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-36f - 28f * sipAmount, -10f * sipAmount, -8f),
                        BoneId.R_FOREARM to euler(-64f - 42f * sipAmount, 0f, 0f),
                        BoneId.L_THIGH to euler(-2f, 0f, 2f),
                        BoneId.R_THIGH to euler(2f, 0f, -2f)
                    )
                )
            }

            BuddyActivity.BREAK_EATING_LUNCH,
            BuddyActivity.EATING_DINNER -> {
                val biteCycle = ((t % 3.2f) + 3.2f) % 3.2f
                val bite = when {
                    biteCycle < 0.9f -> Mat4Util.smoothStep(biteCycle / 0.9f)
                    biteCycle < 1.5f -> 1f
                    biteCycle < 2.4f -> 1f - Mat4Util.smoothStep((biteCycle - 1.5f) / 0.9f)
                    else -> 0f
                }
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.28f, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(9f, 0f, 0f),
                        BoneId.CHEST to euler(5f + breathe * 1.0f, 0f, 0f),
                        BoneId.HEAD to euler(10f - 4f * bite, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-38f, 10f, 8f),
                        BoneId.L_FOREARM to euler(-74f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-36f - 24f * bite, -10f, -8f),
                        BoneId.R_FOREARM to euler(-68f - 36f * bite, 0f, 0f),
                        BoneId.L_THIGH to euler(-78f, 5f, 3f),
                        BoneId.L_SHIN to euler(78f, 0f, 0f),
                        BoneId.R_THIGH to euler(-78f, -5f, -3f),
                        BoneId.R_SHIN to euler(78f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.BREAK_READING -> {
                val pageTurn = if (((t % 7f) + 7f) % 7f > 6.1f) sin(t * 7f) * 14f else 0f
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.28f, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(6f, 0f, 0f),
                        BoneId.CHEST to euler(4f + breathe * 1.0f, 0f, 0f),
                        BoneId.HEAD to euler(18f, sin(t * 0.7f) * 5f, 0f),
                        BoneId.L_UPPER_ARM to euler(-42f, 14f, 8f),
                        BoneId.L_FOREARM to euler(-74f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-42f, -14f, -8f),
                        BoneId.R_FOREARM to euler(-74f + pageTurn, 0f, 0f),
                        BoneId.L_THIGH to euler(-78f, 5f, 3f),
                        BoneId.L_SHIN to euler(78f, 0f, 0f),
                        BoneId.R_THIGH to euler(-78f, -5f, -3f),
                        BoneId.R_SHIN to euler(78f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.PACKING_UP_WORK -> {
                val packMotion = sin(t * 3.4f)
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.04f, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(16f, packMotion * 6f, 0f),
                        BoneId.CHEST to euler(10f, packMotion * 8f, 0f),
                        BoneId.HEAD to euler(18f, packMotion * 10f, 0f),
                        BoneId.L_UPPER_ARM to euler(-46f + packMotion * 14f, 8f, 10f),
                        BoneId.L_FOREARM to euler(-52f - packMotion * 10f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-48f - packMotion * 14f, -8f, -10f),
                        BoneId.R_FOREARM to euler(-56f + packMotion * 10f, 0f, 0f),
                        BoneId.L_THIGH to euler(-8f, 0f, 3f),
                        BoneId.L_SHIN to euler(12f, 0f, 0f),
                        BoneId.R_THIGH to euler(-8f, 0f, -3f),
                        BoneId.R_SHIN to euler(12f, 0f, 0f)
                    )
                )
            }

            // --- HOME EVENING, DINNER & LOUNGE ---
            BuddyActivity.HANGING_KEYS -> {
                // Smooth reaching right arm up to wall key hook
                val reach = sin(p * PI.toFloat()).coerceIn(0f, 1f)
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(4f * reach, 2f * reach, 0f),
                        BoneId.CHEST to euler(2f * reach + breathe, 2f * reach, 0f),
                        BoneId.HEAD to euler(-6f * reach, 4f * reach, 0f),
                        BoneId.L_UPPER_ARM to euler(-10f, 0f, 6f),
                        BoneId.L_FOREARM to euler(-18f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-26f - 78f * reach, 4f * reach, -4f),
                        BoneId.R_FOREARM to euler(-40f + 18f * reach, 0f, 0f)
                    )
                )
            }

            BuddyActivity.COOKING_DINNER -> {
                val stir = sin(t * 4.8f)
                val stirCos = cos(t * 4.8f)
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(9f, -4f, 0f),
                        BoneId.CHEST to euler(6f + breathe, -4f + stir * 3f, 0f),
                        BoneId.HEAD to euler(16f, -6f, 0f),
                        BoneId.L_UPPER_ARM to euler(-30f, 8f, 10f),
                        BoneId.L_FOREARM to euler(-52f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-48f + stir * 8f, -6f + stirCos * 8f, -12f),
                        BoneId.R_FOREARM to euler(-62f + stirCos * 12f, 0f, stir * 10f),
                        BoneId.L_THIGH to euler(-4f, 0f, 3f),
                        BoneId.L_SHIN to euler(6f, 0f, 0f),
                        BoneId.R_THIGH to euler(-4f, 0f, -3f),
                        BoneId.R_SHIN to euler(6f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.READING_ON_COUCH -> {
                // Cozy reclined sofa reading posture
                val sway = sin(t * 0.6f) * 3f
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.32f, -0.04f),
                    boneRotations = mapOf(
                        BoneId.PELVIS to euler(-14f, 0f, 0f),
                        BoneId.SPINE to euler(-8f, 0f, 0f),
                        BoneId.CHEST to euler(-4f + breathe * 1.2f, 0f, 0f),
                        BoneId.HEAD to euler(22f, sway, 2f),
                        BoneId.L_UPPER_ARM to euler(-38f, 14f, 12f),
                        BoneId.L_FOREARM to euler(-72f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-38f, -14f, -12f),
                        BoneId.R_FOREARM to euler(-72f, 0f, 0f),
                        BoneId.L_THIGH to euler(-64f, 6f, 4f),
                        BoneId.L_SHIN to euler(72f, 0f, 0f),
                        BoneId.R_THIGH to euler(-66f, -6f, -4f),
                        BoneId.R_SHIN to euler(74f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.WATCHING_TV_GAMING -> {
                // Relaxed gaming sofa recline with lively gamepad reactions
                val actionLean = sin(t * 2.1f) * 4.5f
                val wristJitter = sin(t * 14f) * 3.5f
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.31f, -0.02f),
                    boneRotations = mapOf(
                        BoneId.PELVIS to euler(-12f, 0f, 0f),
                        BoneId.SPINE to euler(-4f + actionLean * 0.5f, 0f, actionLean * 0.6f),
                        BoneId.CHEST to euler(breathe + actionLean * 0.4f, 0f, actionLean * 0.4f),
                        BoneId.HEAD to euler(4f, sin(t * 1.3f) * 5f, -actionLean * 0.5f),
                        BoneId.L_UPPER_ARM to euler(-38f, 12f, 12f),
                        BoneId.L_FOREARM to euler(-76f + wristJitter, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-38f, -12f, -12f),
                        BoneId.R_FOREARM to euler(-76f - wristJitter, 0f, 0f),
                        BoneId.L_THIGH to euler(-68f, 7f, 4f),
                        BoneId.L_SHIN to euler(76f, 0f, 0f),
                        BoneId.R_THIGH to euler(-66f, -7f, -4f),
                        BoneId.R_SHIN to euler(74f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.WATERING_PLANT -> {
                val pourTilt = 0.5f + 0.5f * sin(t * 1.8f)
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(12f + 4f * pourTilt, 0f, 0f),
                        BoneId.CHEST to euler(8f + breathe, 0f, 0f),
                        BoneId.HEAD to euler(18f, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-12f, 0f, 10f),
                        BoneId.L_FOREARM to euler(-26f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-52f - 12f * pourTilt, 0f, -10f),
                        BoneId.R_FOREARM to euler(-38f - 16f * pourTilt, 0f, -14f * pourTilt),
                        BoneId.L_THIGH to euler(-6f, 0f, 3f),
                        BoneId.L_SHIN to euler(8f, 0f, 0f),
                        BoneId.R_THIGH to euler(6f, 0f, -3f),
                        BoneId.R_SHIN to euler(6f, 0f, 0f)
                    )
                )
            }

            // --- PRE-BED ROUTINE ---
            BuddyActivity.CHANGING_CLOTHES -> {
                // Smooth arms-up shirt swap around p = 0.5
                val swapPeak = sin(p * PI.toFloat()).coerceIn(0f, 1f)
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(-4f * swapPeak, sin(t * 2.5f) * 6f, 0f),
                        BoneId.CHEST to euler(breathe, 0f, 0f),
                        BoneId.HEAD to euler(-6f * swapPeak, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-24f - 102f * swapPeak, 0f, 14f + 22f * swapPeak),
                        BoneId.L_FOREARM to euler(-36f - 48f * swapPeak, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-24f - 102f * swapPeak, 0f, -14f - 22f * swapPeak),
                        BoneId.R_FOREARM to euler(-36f - 48f * swapPeak, 0f, 0f)
                    )
                )
            }

            BuddyActivity.BRUSHING_TEETH -> {
                val brush = sin(t * 13.5f)
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(10f, 0f, 0f),
                        BoneId.CHEST to euler(6f + breathe, 0f, 0f),
                        BoneId.HEAD to euler(8f, brush * 3f, 3f),
                        BoneId.L_UPPER_ARM to euler(-16f, 0f, 8f),
                        BoneId.L_FOREARM to euler(-34f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-64f, -14f, -16f),
                        BoneId.R_FOREARM to euler(-96f + brush * 8f, brush * 10f, 12f),
                        BoneId.L_THIGH to euler(-4f, 0f, 2f),
                        BoneId.L_SHIN to euler(6f, 0f, 0f),
                        BoneId.R_THIGH to euler(-4f, 0f, -2f),
                        BoneId.R_SHIN to euler(6f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.GETTING_INTO_BED -> {
                // Sitting softly onto the edge of the bed
                val sit = Mat4Util.smoothStep(p)
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.24f * sit, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(6f * sit, 0f, 0f),
                        BoneId.CHEST to euler(breathe, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-16f * sit, 0f, 8f),
                        BoneId.L_FOREARM to euler(-28f * sit, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-16f * sit, 0f, -8f),
                        BoneId.R_FOREARM to euler(-28f * sit, 0f, 0f),
                        BoneId.L_THIGH to euler(-78f * sit, 4f, 2f),
                        BoneId.L_SHIN to euler(78f * sit, 0f, 0f),
                        BoneId.R_THIGH to euler(-78f * sit, -4f, -2f),
                        BoneId.R_SHIN to euler(78f * sit, 0f, 0f)
                    )
                )
            }

            BuddyActivity.TURNING_OFF_LAMP -> {
                // Seated at bedside reaching arm smoothly to click nightstand lamp off at p = 0.55
                val reach = sin(p * PI.toFloat()).coerceIn(0f, 1f)
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.25f, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(8f * reach, 0f, 0f),
                        BoneId.CHEST to euler(6f * reach + breathe, 0f, 0f),
                        BoneId.HEAD to euler(4f, -8f * reach, 0f),
                        BoneId.L_UPPER_ARM to euler(-18f, 0f, 8f),
                        BoneId.L_FOREARM to euler(-30f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-24f - 50f * reach, -8f * reach, -12f * reach),
                        BoneId.R_FOREARM to euler(-30f + 18f * reach, 0f, 0f),
                        BoneId.L_THIGH to euler(-78f, 4f, 2f),
                        BoneId.L_SHIN to euler(78f, 0f, 0f),
                        BoneId.R_THIGH to euler(-78f, -4f, -2f),
                        BoneId.R_SHIN to euler(78f, 0f, 0f)
                    )
                )
            }

            BuddyActivity.CLIMBING_INTO_BED -> {
                // Smooth seated-to-reclined climb onto mattress while pulling duvet smoothly from 0f -> 0.80f
                val climb = Mat4Util.smoothStep(p)
                val sitPose = HumanoidPose(
                    rootOffset = Vec3(0f, -0.25f, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(6f, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-26f, 0f, 10f),
                        BoneId.L_FOREARM to euler(-42f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-26f, 0f, -10f),
                        BoneId.R_FOREARM to euler(-42f, 0f, 0f),
                        BoneId.L_THIGH to euler(-80f, 4f, 2f),
                        BoneId.L_SHIN to euler(80f, 0f, 0f),
                        BoneId.R_THIGH to euler(-80f, -4f, -2f),
                        BoneId.R_SHIN to euler(80f, 0f, 0f)
                    ),
                    duvetPullFraction = 0f
                )
                val settledSleepPose = buildSleepPose(sleepPosition, t)
                sitPose.blend(settledSleepPose, climb).copy(
                    duvetPullFraction = (climb * settledSleepPose.duvetPullFraction).coerceIn(0f, 1f)
                )
            }
        }
    }

    private fun buildAdv160MountPose(progress: Float, animTimeSec: Float): HumanoidPose {
        val ridePose = buildAdv160RidePose(animTimeSec, leaningRight = true)
        return when {
            // Stage 1 (0.00..0.35): Putting on clear-visor adventure helmet
            progress < 0.35f -> {
                val h = sin((progress / 0.35f) * PI.toFloat()).coerceIn(0f, 1f)
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(3f * h, 0f, 0f),
                        BoneId.HEAD to euler(8f * h, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-18f - 94f * h, 14f * h, 18f * h),
                        BoneId.L_FOREARM to euler(-24f - 82f * h, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-18f - 94f * h, -14f * h, -18f * h),
                        BoneId.R_FOREARM to euler(-24f - 82f * h, 0f, 0f)
                    )
                )
            }
            // Stage 2 (0.35..0.68): Swinging right leg cleanly over the ADV 160 center spine tunnel
            progress < 0.68f -> {
                val swingT = ((progress - 0.35f) / 0.33f).coerceIn(0f, 1f)
                val swingArc = sin(swingT * PI.toFloat()).coerceIn(0f, 1f)
                val sitT = Mat4Util.smoothStep(swingT)
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.10f * sitT + 0.04f * swingArc, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(10f, 0f, 8f * swingArc),
                        BoneId.CHEST to euler(6f, 0f, 4f * swingArc),
                        BoneId.L_UPPER_ARM to euler(-48f, 0f, 14f),
                        BoneId.L_FOREARM to euler(-28f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-48f, 0f, -14f),
                        BoneId.R_FOREARM to euler(-28f, 0f, 0f),
                        BoneId.L_THIGH to euler(-16f - 46f * sitT, 0f, 10f),
                        BoneId.L_SHIN to euler(18f + 56f * sitT, 0f, 0f),
                        BoneId.R_THIGH to euler(-62f * swingArc - 62f * sitT * (1f - swingArc), -24f * swingArc, -36f * swingArc - 10f * sitT),
                        BoneId.R_SHIN to euler(52f * swingArc + 74f * sitT * (1f - swingArc), 0f, 0f)
                    )
                )
            }
            // Stage 3 (0.68..1.00): Settling onto stepped seat & gripping wide adventure handlebars
            else -> {
                val settleT = Mat4Util.smoothStep(((progress - 0.68f) / 0.32f).coerceIn(0f, 1f))
                val midMount = HumanoidPose(
                    rootOffset = Vec3(0f, -0.10f, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(10f, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-48f, 0f, 12f),
                        BoneId.L_FOREARM to euler(-28f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-48f, 0f, -12f),
                        BoneId.R_FOREARM to euler(-28f, 0f, 0f),
                        BoneId.L_THIGH to euler(-62f, 6f, 10f),
                        BoneId.L_SHIN to euler(74f, 0f, 0f),
                        BoneId.R_THIGH to euler(-62f, -6f, -10f),
                        BoneId.R_SHIN to euler(74f, 0f, 0f)
                    )
                )
                midMount.blend(ridePose, settleT)
            }
        }
    }

    private fun buildAdv160RidePose(animTimeSec: Float, leaningRight: Boolean): HumanoidPose {
        // Authentic upright adventure-scooter stance aligned with HondaAdv160Mesh3D seat, grips & footboard
        // Suspension bounce is applied cleanly by WorldScenes3D via rider basePos.y (no double bounce!)
        val gentleLean = sin(animTimeSec * 0.9f) * 3.5f + if (leaningRight) 1.5f else -1.5f
        return HumanoidPose(
            rootOffset = Vec3.ZERO,
            rootRot = euler(0f, 0f, gentleLean),
            boneRotations = mapOf(
                BoneId.PELVIS to euler(0f, 0f, 0f),
                BoneId.SPINE to euler(18f, 0f, -gentleLean * 0.35f),
                BoneId.CHEST to euler(10f, 0f, -gentleLean * 0.25f),
                BoneId.NECK to euler(-8f, 0f, 0f),
                BoneId.HEAD to euler(-6f, sin(animTimeSec * 0.55f) * 4f, -gentleLean * 0.3f),
                // Arms angled cleanly forward & slightly out to grip wide ADV 160 handlebars
                BoneId.L_UPPER_ARM to euler(-78f, 0f, 9f),
                BoneId.L_FOREARM to euler(-12f, 0f, 0f),
                BoneId.R_UPPER_ARM to euler(-78f, 0f, -9f),
                BoneId.R_FOREARM to euler(-12f, 0f, 0f),
                // Legs angled naturally forward onto ADV 160 floorboard footwells
                BoneId.L_THIGH to euler(-72f, 3f, 6f),
                BoneId.L_SHIN to euler(72f, 0f, -4f),
                BoneId.R_THIGH to euler(-72f, -3f, -6f),
                BoneId.R_SHIN to euler(72f, 0f, 4f)
            )
        )
    }

    private fun buildAdv160DismountPose(progress: Float, animTimeSec: Float): HumanoidPose {
        val ridePose = buildAdv160RidePose(animTimeSec, leaningRight = false)
        return when {
            // 0.00..0.48: Kickstand down & smooth leg-swing dismount off ADV 160
            progress < 0.48f -> {
                val t = Mat4Util.smoothStep((progress / 0.48f).coerceIn(0f, 1f))
                val standPose = HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.SPINE to euler(4f, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-16f, 0f, 8f),
                        BoneId.L_FOREARM to euler(-24f, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-16f, 0f, -8f),
                        BoneId.R_FOREARM to euler(-24f, 0f, 0f)
                    )
                )
                ridePose.blend(standPose, t)
            }
            // 0.48..1.00: Lifting off adventure helmet & relaxing
            else -> {
                val h = sin(((progress - 0.48f) / 0.52f).coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)
                HumanoidPose(
                    boneRotations = mapOf(
                        BoneId.HEAD to euler(4f * h, 0f, 0f),
                        BoneId.L_UPPER_ARM to euler(-14f - 88f * h, 12f * h, 16f * h),
                        BoneId.L_FOREARM to euler(-20f - 76f * h, 0f, 0f),
                        BoneId.R_UPPER_ARM to euler(-14f - 88f * h, -12f * h, -16f * h),
                        BoneId.R_FOREARM to euler(-20f - 76f * h, 0f, 0f)
                    )
                )
            }
        }
    }

    /**
     * Builds the target pose for each of the 4 distinct, cozy human [SleepPosition] postures
     * with slow organic chest breathing.
     */
    private fun buildSleepPose(position: SleepPosition, animTimeSec: Float): HumanoidPose {
        val slowBreath = sin(animTimeSec * 1.15f)
        return when (position) {
            SleepPosition.BACK_RELAXED -> HumanoidPose(
                rootOffset = Vec3(0f, -0.68f, 0f),
                rootRot = lieHorizontally(spinDeg = 0f),
                boneRotations = mapOf(
                    BoneId.SPINE to euler(2f + slowBreath * 1.2f, 0f, 0f),
                    BoneId.CHEST to euler(1f + slowBreath * 1.8f, 0f, 0f),
                    BoneId.HEAD to euler(6f, 12f, -4f),
                    BoneId.L_UPPER_ARM to euler(-14f, 0f, 18f),
                    BoneId.L_FOREARM to euler(-22f, 0f, -8f),
                    BoneId.R_UPPER_ARM to euler(-22f, -12f, -14f),
                    BoneId.R_FOREARM to euler(-58f, 0f, 10f),
                    BoneId.L_THIGH to euler(-6f, 0f, 6f),
                    BoneId.L_SHIN to euler(12f, 0f, 0f),
                    BoneId.R_THIGH to euler(-8f, 0f, -7f),
                    BoneId.R_SHIN to euler(16f, 0f, 0f)
                ),
                duvetPullFraction = 0.72f
            )

            SleepPosition.SIDE_LEFT_CURLED -> HumanoidPose(
                rootOffset = Vec3(0.03f, -0.63f, 0.02f),
                rootRot = lieHorizontally(spinDeg = 82f),
                boneRotations = mapOf(
                    BoneId.SPINE to euler(18f + slowBreath * 1.4f, 0f, 0f),
                    BoneId.CHEST to euler(10f + slowBreath * 1.8f, 0f, 0f),
                    BoneId.NECK to euler(8f, 0f, 0f),
                    BoneId.HEAD to euler(10f, -12f, 8f),
                    BoneId.L_UPPER_ARM to euler(-46f, 10f, 12f),
                    BoneId.L_FOREARM to euler(-84f, 0f, 0f),
                    BoneId.R_UPPER_ARM to euler(-38f, -16f, -12f),
                    BoneId.R_FOREARM to euler(-76f, 0f, 0f),
                    BoneId.L_THIGH to euler(-68f, 0f, 4f),
                    BoneId.L_SHIN to euler(78f, 0f, 0f),
                    BoneId.R_THIGH to euler(-62f, 0f, -4f),
                    BoneId.R_SHIN to euler(72f, 0f, 0f)
                ),
                duvetPullFraction = 0.80f
            )

            SleepPosition.SIDE_RIGHT_HUGGING -> HumanoidPose(
                rootOffset = Vec3(-0.03f, -0.63f, 0.02f),
                rootRot = lieHorizontally(spinDeg = -80f),
                boneRotations = mapOf(
                    BoneId.SPINE to euler(14f + slowBreath * 1.3f, 0f, 0f),
                    BoneId.CHEST to euler(8f + slowBreath * 1.8f, 0f, 0f),
                    BoneId.NECK to euler(6f, 0f, 0f),
                    BoneId.HEAD to euler(8f, 14f, -8f),
                    BoneId.L_UPPER_ARM to euler(-62f, 16f, 14f),
                    BoneId.L_FOREARM to euler(-56f, 0f, 0f),
                    BoneId.R_UPPER_ARM to euler(-50f, -12f, -14f),
                    BoneId.R_FOREARM to euler(-72f, 0f, 0f),
                    BoneId.L_THIGH to euler(-48f, 0f, 5f),
                    BoneId.L_SHIN to euler(56f, 0f, 0f),
                    BoneId.R_THIGH to euler(-24f, 0f, -4f),
                    BoneId.R_SHIN to euler(32f, 0f, 0f)
                ),
                duvetPullFraction = 0.84f
            )

            SleepPosition.STOMACH_COZY -> HumanoidPose(
                rootOffset = Vec3(0f, -0.68f, 0f),
                rootRot = lieHorizontally(spinDeg = 172f),
                boneRotations = mapOf(
                    BoneId.SPINE to euler(-4f + slowBreath * 1.1f, 0f, 0f),
                    BoneId.CHEST to euler(-2f + slowBreath * 1.5f, 0f, 0f),
                    BoneId.NECK to euler(-4f, 22f, 0f),
                    BoneId.HEAD to euler(-6f, 44f, 8f),
                    BoneId.L_UPPER_ARM to euler(-126f, 14f, 24f),
                    BoneId.L_FOREARM to euler(-74f, 0f, 0f),
                    BoneId.R_UPPER_ARM to euler(-22f, -8f, -18f),
                    BoneId.R_FOREARM to euler(-34f, 0f, 0f),
                    BoneId.L_THIGH to euler(-18f, 14f, 16f),
                    BoneId.L_SHIN to euler(30f, 0f, 0f),
                    BoneId.R_THIGH to euler(4f, 0f, -6f),
                    BoneId.R_SHIN to euler(8f, 0f, 0f)
                ),
                duvetPullFraction = 0.76f
            )
        }
    }

    companion object {
        const val TAP_REACTION_DURATION_SEC = 1.6f

        private const val TWO_PI = (2.0 * PI).toFloat()
        private const val ACTIVE_MOVE_STIFFNESS = 9.0f
        private const val WAKE_STRETCH_STIFFNESS = 5.5f
        private const val CLIMB_BED_STIFFNESS = 4.0f
        private const val SLEEP_SETTLE_STIFFNESS = 2.6f
        private const val SLEEP_ROLLOVER_STIFFNESS = 1.4f

        /**
         * Deterministically maps any integer [sleepHourBucket] to one of the 4 [SleepPosition] postures.
         */
        fun resolveSleepPosition(sleepHourBucket: Int): SleepPosition {
            val count = SleepPosition.entries.size
            val idx = ((sleepHourBucket % count) + count) % count
            return SleepPosition.entries[idx]
        }

        /**
         * Lays the vertical rig horizontally onto the mattress (head toward `-Z`, feet toward `+Z`)
         * while rotating around the character's spine axis by [spinDeg] (`0` = back, `+82` = left side,
         * `-80` = right side, `172` = stomach).
         */
        internal fun lieHorizontally(spinDeg: Float): Quat {
            val layFlat = Quat.fromAxisAngle(Vec3.RIGHT, -90f)
            val spineSpin = Quat.fromAxisAngle(Vec3.UP, spinDeg)
            return (layFlat * spineSpin).normalized()
        }

        internal fun euler(pitchDeg: Float = 0f, yawDeg: Float = 0f, rollDeg: Float = 0f): Quat =
            Quat.fromEuler(pitchDeg, yawDeg, rollDeg)
    }
}

/**
 * Stateful 60fps 3D pose and depth blender for the Maarten Baas Clock Mechanic (and helper crew member)
 * behind the frosted glass.
 *
 * Exposes [handDepthFromGlass] (`0.04f` when pressing a segment bar or knocking on the glass -> razor-crisp
 * shadow; `0.55f` when stepping back -> dreamy soft frosted diffusion!) and supports interactive Tap-Glass Wave!
 */
class MechanicPoseBlender(
    initialPose: HumanoidPose = HumanoidPose()
) {
    var currentPose: HumanoidPose = initialPose
        private set

    /**
     * Normalized distance (meters) from the frosted glass inner plane to the mechanic's working hands.
     * `0.04f` = pressed right against glass (razor-crisp); `0.55f` = stepped back (dreamy soft blur).
     */
    var handDepthFromGlass: Float = STEPPED_BACK_DEPTH
        private set

    /**
     * Distance (meters) from the frosted glass inner plane to the mechanic's torso center.
     */
    var bodyDepthFromGlass: Float = STEPPED_BACK_BODY_DEPTH
        private set

    fun update(
        dtSec: Float,
        state: MechanicActorState,
        glassWaveTimeSec: Float = 0f
    ): HumanoidPose {
        val safeDt = if (dtSec.isFinite()) dtSec.coerceIn(0f, 0.5f) else 0f
        val waveT = if (glassWaveTimeSec.isFinite()) glassWaveTimeSec.coerceAtLeast(0f) else 0f
        val isWaving = waveT > 0.001f

        val targetPose = if (isWaving) {
            buildGlassWavePose(waveT, state.animTimeSec)
        } else {
            buildActionPose(state)
        }

        val targetHandDepth = if (isWaving) {
            WAVE_HAND_DEPTH
        } else {
            targetHandDepthFor(state.action)
        }

        val targetBodyDepth = if (isWaving) {
            WAVE_BODY_DEPTH
        } else {
            targetBodyDepthFor(state.action)
        }

        val poseAlpha = Mat4Util.dampFactor(MECHANIC_POSE_STIFFNESS, safeDt)
        val depthAlpha = Mat4Util.dampFactor(MECHANIC_DEPTH_STIFFNESS, safeDt)

        currentPose = currentPose.blend(targetPose, poseAlpha)
        handDepthFromGlass += (targetHandDepth - handDepthFromGlass) * depthAlpha
        bodyDepthFromGlass += (targetBodyDepth - bodyDepthFromGlass) * depthAlpha

        return currentPose
    }

    fun reset() {
        currentPose = HumanoidPose()
        handDepthFromGlass = STEPPED_BACK_DEPTH
        bodyDepthFromGlass = STEPPED_BACK_BODY_DEPTH
    }

    private fun targetHandDepthFor(action: MechanicAction): Float = when (action) {
        MechanicAction.DISASSEMBLING,
        MechanicAction.ASSEMBLING,
        MechanicAction.ALARM_BANGING -> GLASS_CONTACT_DEPTH
        MechanicAction.ALARM_SNOOZE_LEAN -> 0.08f
        MechanicAction.CLIMBING_LADDER -> 0.24f
        MechanicAction.TRANSFERRING_BAR -> 0.30f
        MechanicAction.STASHING_IN_BAG,
        MechanicAction.FETCHING_FROM_BAG,
        MechanicAction.FETCHING_NEW_BAR -> 0.44f
        MechanicAction.CARRYING_OLD_BAR,
        MechanicAction.CARRYING_NEW_BAR -> 0.48f
        MechanicAction.CELEBRATING,
        MechanicAction.WALKING_IN,
        MechanicAction.WALKING_OUT,
        MechanicAction.HIDDEN -> STEPPED_BACK_DEPTH
    }

    private fun targetBodyDepthFor(action: MechanicAction): Float = when (action) {
        MechanicAction.DISASSEMBLING,
        MechanicAction.ASSEMBLING,
        MechanicAction.ALARM_BANGING -> 0.22f
        MechanicAction.ALARM_SNOOZE_LEAN -> 0.20f
        MechanicAction.CLIMBING_LADDER -> 0.34f
        MechanicAction.TRANSFERRING_BAR -> 0.40f
        MechanicAction.STASHING_IN_BAG,
        MechanicAction.FETCHING_FROM_BAG,
        MechanicAction.FETCHING_NEW_BAR -> 0.50f
        MechanicAction.CARRYING_OLD_BAR,
        MechanicAction.CARRYING_NEW_BAR -> 0.56f
        MechanicAction.CELEBRATING,
        MechanicAction.WALKING_IN,
        MechanicAction.WALKING_OUT,
        MechanicAction.HIDDEN -> STEPPED_BACK_BODY_DEPTH
    }

    private fun buildGlassWavePose(waveTimeSec: Float, animTimeSec: Float): HumanoidPose {
        val waveOsc = sin(waveTimeSec * 9.5f)
        val gentleBreath = sin(animTimeSec * 2.0f)
        return HumanoidPose(
            rootOffset = Vec3(0f, 0.01f, 0.08f),
            boneRotations = mapOf(
                BoneId.SPINE to BuddyPoseBlender.euler(8f, 0f, -4f),
                BoneId.CHEST to BuddyPoseBlender.euler(6f + gentleBreath, 0f, -3f),
                BoneId.HEAD to BuddyPoseBlender.euler(-4f, 0f, 6f + waveOsc * 3f),
                BoneId.L_UPPER_ARM to BuddyPoseBlender.euler(-14f, 0f, 10f),
                BoneId.L_FOREARM to BuddyPoseBlender.euler(-26f, 0f, 0f),
                // Right arm raised high & pressed forward close to frosted glass waving warmly!
                BoneId.R_UPPER_ARM to BuddyPoseBlender.euler(-118f, 12f, -24f + waveOsc * 12f),
                BoneId.R_FOREARM to BuddyPoseBlender.euler(-34f, 0f, -14f + waveOsc * 22f),
                BoneId.L_THIGH to BuddyPoseBlender.euler(-4f, 0f, 3f),
                BoneId.R_THIGH to BuddyPoseBlender.euler(4f, 0f, -3f)
            ),
            headLookPitchDeg = 4f
        )
    }

    private fun buildActionPose(state: MechanicActorState): HumanoidPose {
        val t = state.animTimeSec
        return when (state.action) {
            MechanicAction.HIDDEN -> HumanoidPose()

            MechanicAction.WALKING_IN,
            MechanicAction.WALKING_OUT -> buildMechanicWalkPose(
                animTimeSec = t,
                carryingLadder = state.carryingFoldedLadder,
                carryingBar = state.carriedSegment != null
            )

            MechanicAction.CLIMBING_LADDER -> {
                val climbPhase = (state.climbProgress * 8f + t * 2.5f) * PI.toFloat()
                val s = sin(climbPhase)
                val lHigh = (0.5f + 0.5f * s)
                val rHigh = (0.5f - 0.5f * s)
                HumanoidPose(
                    rootOffset = Vec3(0f, abs(s) * 0.025f, 0.05f),
                    boneRotations = mapOf(
                        BoneId.SPINE to BuddyPoseBlender.euler(12f, 0f, s * 4f),
                        BoneId.CHEST to BuddyPoseBlender.euler(8f, 0f, -s * 3f),
                        BoneId.HEAD to BuddyPoseBlender.euler(-16f, 0f, 0f),
                        BoneId.L_UPPER_ARM to BuddyPoseBlender.euler(-72f - 64f * lHigh, 0f, 12f),
                        BoneId.L_FOREARM to BuddyPoseBlender.euler(-46f + 22f * lHigh, 0f, 0f),
                        BoneId.R_UPPER_ARM to BuddyPoseBlender.euler(-72f - 64f * rHigh, 0f, -12f),
                        BoneId.R_FOREARM to BuddyPoseBlender.euler(-46f + 22f * rHigh, 0f, 0f),
                        BoneId.L_THIGH to eulerClimbLeg(rHigh),
                        BoneId.L_SHIN to BuddyPoseBlender.euler(24f + 62f * rHigh, 0f, 0f),
                        BoneId.R_THIGH to eulerClimbLeg(lHigh),
                        BoneId.R_SHIN to BuddyPoseBlender.euler(24f + 62f * lHigh, 0f, 0f)
                    )
                )
            }

            MechanicAction.DISASSEMBLING -> {
                val wrenchTurn = sin(t * 14f) * 18f
                HumanoidPose(
                    rootOffset = Vec3(0f, 0f, 0.14f),
                    boneRotations = mapOf(
                        BoneId.SPINE to BuddyPoseBlender.euler(14f, 0f, 0f),
                        BoneId.CHEST to BuddyPoseBlender.euler(10f, -8f, 0f),
                        BoneId.HEAD to BuddyPoseBlender.euler(-8f, -6f, 0f),
                        // Left hand steadies bar against frosted glass; right hand works wrench!
                        BoneId.L_UPPER_ARM to BuddyPoseBlender.euler(-96f, -10f, 10f),
                        BoneId.L_FOREARM to BuddyPoseBlender.euler(-26f, 0f, 0f),
                        BoneId.R_UPPER_ARM to BuddyPoseBlender.euler(-102f, 12f, -12f),
                        BoneId.R_FOREARM to BuddyPoseBlender.euler(-38f + wrenchTurn, 0f, wrenchTurn * 0.6f),
                        BoneId.L_THIGH to BuddyPoseBlender.euler(-14f, 0f, 4f),
                        BoneId.L_SHIN to BuddyPoseBlender.euler(18f, 0f, 0f),
                        BoneId.R_THIGH to BuddyPoseBlender.euler(8f, 0f, -4f),
                        BoneId.R_SHIN to BuddyPoseBlender.euler(10f, 0f, 0f)
                    )
                )
            }

            MechanicAction.ASSEMBLING -> {
                val pressPulse = sin(t * 10f) * 5f
                HumanoidPose(
                    rootOffset = Vec3(0f, 0f, 0.16f),
                    boneRotations = mapOf(
                        BoneId.SPINE to BuddyPoseBlender.euler(16f, 0f, 0f),
                        BoneId.CHEST to BuddyPoseBlender.euler(12f, 0f, 0f),
                        BoneId.HEAD to BuddyPoseBlender.euler(-10f, 0f, 0f),
                        // Both hands lean forward pressing the fresh segment bar flush against the frosted glass!
                        BoneId.L_UPPER_ARM to BuddyPoseBlender.euler(-104f + pressPulse, -8f, 10f),
                        BoneId.L_FOREARM to BuddyPoseBlender.euler(-18f - pressPulse, 0f, 0f),
                        BoneId.R_UPPER_ARM to BuddyPoseBlender.euler(-104f - pressPulse, 8f, -10f),
                        BoneId.R_FOREARM to BuddyPoseBlender.euler(-18f + pressPulse, 0f, 0f),
                        BoneId.L_THIGH to BuddyPoseBlender.euler(-16f, 0f, 4f),
                        BoneId.L_SHIN to BuddyPoseBlender.euler(20f, 0f, 0f),
                        BoneId.R_THIGH to BuddyPoseBlender.euler(10f, 0f, -4f),
                        BoneId.R_SHIN to BuddyPoseBlender.euler(12f, 0f, 0f)
                    )
                )
            }

            MechanicAction.TRANSFERRING_BAR -> {
                val sway = sin(t * 6.5f) * 6f
                HumanoidPose(
                    rootOffset = Vec3(0f, abs(sin(t * 6.5f)) * 0.02f, 0.06f),
                    boneRotations = mapOf(
                        BoneId.SPINE to BuddyPoseBlender.euler(8f, sway, 0f),
                        BoneId.CHEST to BuddyPoseBlender.euler(4f, sway * 0.8f, 0f),
                        BoneId.L_UPPER_ARM to BuddyPoseBlender.euler(-62f, -6f, 14f),
                        BoneId.L_FOREARM to BuddyPoseBlender.euler(-68f, 0f, 0f),
                        BoneId.R_UPPER_ARM to BuddyPoseBlender.euler(-62f, 6f, -14f),
                        BoneId.R_FOREARM to BuddyPoseBlender.euler(-68f, 0f, 0f),
                        BoneId.L_THIGH to BuddyPoseBlender.euler(-18f * sin(t * 6.5f), 0f, 3f),
                        BoneId.L_SHIN to BuddyPoseBlender.euler(24f * max(0f, cos(t * 6.5f)), 0f, 0f),
                        BoneId.R_THIGH to BuddyPoseBlender.euler(18f * sin(t * 6.5f), 0f, -3f),
                        BoneId.R_SHIN to BuddyPoseBlender.euler(24f * max(0f, -cos(t * 6.5f)), 0f, 0f)
                    )
                )
            }

            MechanicAction.CARRYING_OLD_BAR,
            MechanicAction.CARRYING_NEW_BAR -> buildMechanicWalkPose(
                animTimeSec = t,
                carryingLadder = false,
                carryingBar = true
            )

            MechanicAction.STASHING_IN_BAG,
            MechanicAction.FETCHING_FROM_BAG,
            MechanicAction.FETCHING_NEW_BAR -> {
                val rummage = sin(t * 8.0f) * 10f
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.06f, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to BuddyPoseBlender.euler(18f, 14f, 6f),
                        BoneId.CHEST to BuddyPoseBlender.euler(10f, 12f, 4f),
                        BoneId.HEAD to eulerLookDownBag(),
                        BoneId.L_UPPER_ARM to BuddyPoseBlender.euler(-32f, 18f, 14f),
                        BoneId.L_FOREARM to BuddyPoseBlender.euler(-54f, 0f, 0f),
                        BoneId.R_UPPER_ARM to BuddyPoseBlender.euler(-44f + rummage * 0.5f, 24f, 10f),
                        BoneId.R_FOREARM to BuddyPoseBlender.euler(-62f + rummage, 0f, 0f),
                        BoneId.L_THIGH to BuddyPoseBlender.euler(-16f, 0f, 4f),
                        BoneId.L_SHIN to BuddyPoseBlender.euler(24f, 0f, 0f),
                        BoneId.R_THIGH to BuddyPoseBlender.euler(-12f, 0f, -4f),
                        BoneId.R_SHIN to BuddyPoseBlender.euler(18f, 0f, 0f)
                    )
                )
            }

            MechanicAction.ALARM_BANGING -> {
                // Energetic alternating knocking directly on the frosted glass!
                val bang = sin(t * 16.5f)
                val lKnock = max(0f, bang)
                val rKnock = max(0f, -bang)
                HumanoidPose(
                    rootOffset = Vec3(0f, 0.02f * abs(bang), 0.17f),
                    boneRotations = mapOf(
                        BoneId.SPINE to BuddyPoseBlender.euler(16f, bang * 6f, 0f),
                        BoneId.CHEST to BuddyPoseBlender.euler(10f, bang * 8f, 0f),
                        BoneId.HEAD to BuddyPoseBlender.euler(-6f, -bang * 4f, 0f),
                        BoneId.L_UPPER_ARM to BuddyPoseBlender.euler(-86f - 28f * lKnock, -10f, 14f),
                        BoneId.L_FOREARM to BuddyPoseBlender.euler(-58f + 36f * lKnock, 0f, 0f),
                        BoneId.R_UPPER_ARM to BuddyPoseBlender.euler(-86f - 28f * rKnock, 10f, -14f),
                        BoneId.R_FOREARM to BuddyPoseBlender.euler(-58f + 36f * rKnock, 0f, 0f),
                        BoneId.L_THIGH to BuddyPoseBlender.euler(-14f, 0f, 4f),
                        BoneId.L_SHIN to BuddyPoseBlender.euler(18f, 0f, 0f),
                        BoneId.R_THIGH to BuddyPoseBlender.euler(10f, 0f, -4f),
                        BoneId.R_SHIN to BuddyPoseBlender.euler(10f, 0f, 0f)
                    )
                )
            }

            MechanicAction.ALARM_SNOOZE_LEAN -> {
                val tapFoot = sin(t * 3.8f) * 6f
                HumanoidPose(
                    rootOffset = Vec3(0f, -0.02f, 0.14f),
                    boneRotations = mapOf(
                        BoneId.SPINE to BuddyPoseBlender.euler(10f, 12f, -8f),
                        BoneId.CHEST to BuddyPoseBlender.euler(6f, 10f, -6f),
                        BoneId.HEAD to BuddyPoseBlender.euler(4f, -14f, 8f),
                        BoneId.L_UPPER_ARM to BuddyPoseBlender.euler(-78f, -12f, 14f),
                        BoneId.L_FOREARM to BuddyPoseBlender.euler(-64f, 0f, 0f),
                        BoneId.R_UPPER_ARM to BuddyPoseBlender.euler(-14f, 0f, -18f),
                        BoneId.R_FOREARM to BuddyPoseBlender.euler(-68f, 0f, 22f),
                        BoneId.L_THIGH to BuddyPoseBlender.euler(-10f, 0f, 6f),
                        BoneId.L_SHIN to BuddyPoseBlender.euler(14f, 0f, 0f),
                        BoneId.R_THIGH to BuddyPoseBlender.euler(4f, 0f, -4f),
                        BoneId.R_SHIN to BuddyPoseBlender.euler(10f + tapFoot, 0f, 0f)
                    )
                )
            }

            MechanicAction.CELEBRATING -> {
                val pump = 0.5f + 0.5f * sin(t * 9.0f)
                HumanoidPose(
                    rootOffset = Vec3(0f, 0.045f * pump, 0f),
                    boneRotations = mapOf(
                        BoneId.SPINE to BuddyPoseBlender.euler(-6f * pump, 0f, 0f),
                        BoneId.CHEST to BuddyPoseBlender.euler(-4f * pump, 0f, 0f),
                        BoneId.HEAD to BuddyPoseBlender.euler(-10f * pump, 0f, 0f),
                        BoneId.L_UPPER_ARM to BuddyPoseBlender.euler(-128f - 24f * pump, 0f, 22f),
                        BoneId.L_FOREARM to BuddyPoseBlender.euler(-42f + 18f * pump, 0f, 0f),
                        BoneId.R_UPPER_ARM to BuddyPoseBlender.euler(-128f - 24f * pump, 0f, -22f),
                        BoneId.R_FOREARM to BuddyPoseBlender.euler(-42f + 18f * pump, 0f, 0f),
                        BoneId.L_THIGH to BuddyPoseBlender.euler(-6f * pump, 0f, 4f),
                        BoneId.R_THIGH to BuddyPoseBlender.euler(-6f * pump, 0f, -4f)
                    )
                )
            }
        }
    }

    private fun buildMechanicWalkPose(
        animTimeSec: Float,
        carryingLadder: Boolean,
        carryingBar: Boolean
    ): HumanoidPose {
        val phase = animTimeSec * 8.2f
        val s = sin(phase)
        val c = cos(phase)
        return HumanoidPose(
            rootOffset = Vec3(0f, abs(s) * 0.03f - 0.01f, 0f),
            boneRotations = mapOf(
                BoneId.PELVIS to BuddyPoseBlender.euler(2f, -s * 5f, s * 3f),
                BoneId.SPINE to BuddyPoseBlender.euler(6f, s * 4f, -s * 2f),
                BoneId.CHEST to BuddyPoseBlender.euler(2f, s * 5f, 0f),
                BoneId.L_UPPER_ARM to when {
                    carryingLadder -> BuddyPoseBlender.euler(-104f, 0f, 18f)
                    carryingBar -> BuddyPoseBlender.euler(-56f, -8f, 12f)
                    else -> BuddyPoseBlender.euler(26f * s, 0f, 6f)
                },
                BoneId.L_FOREARM to when {
                    carryingLadder -> BuddyPoseBlender.euler(-72f, 0f, 0f)
                    carryingBar -> BuddyPoseBlender.euler(-70f, 0f, 0f)
                    else -> BuddyPoseBlender.euler(-20f - 14f * max(0f, -s), 0f, 0f)
                },
                BoneId.R_UPPER_ARM to when {
                    carryingBar -> BuddyPoseBlender.euler(-56f, 8f, -12f)
                    else -> BuddyPoseBlender.euler(-26f * s, 0f, -6f)
                },
                BoneId.R_FOREARM to when {
                    carryingBar -> BuddyPoseBlender.euler(-70f, 0f, 0f)
                    else -> BuddyPoseBlender.euler(-20f - 14f * max(0f, s), 0f, 0f)
                },
                BoneId.L_THIGH to BuddyPoseBlender.euler(-32f * s, 0f, 2f),
                BoneId.L_SHIN to BuddyPoseBlender.euler(44f * max(0f, c) + 6f, 0f, 0f),
                BoneId.R_THIGH to BuddyPoseBlender.euler(32f * s, 0f, -2f),
                BoneId.R_SHIN to BuddyPoseBlender.euler(44f * max(0f, -c) + 6f, 0f, 0f)
            )
        )
    }

    private fun eulerClimbLeg(liftFrac: Float): Quat =
        BuddyPoseBlender.euler(-18f - 58f * liftFrac, 0f, 0f)

    private fun eulerLookDownBag(): Quat =
        BuddyPoseBlender.euler(24f, 22f, 0f)

    companion object {
        const val GLASS_CONTACT_DEPTH = 0.04f
        const val WAVE_HAND_DEPTH = 0.06f
        const val WAVE_BODY_DEPTH = 0.24f
        const val STEPPED_BACK_DEPTH = 0.55f
        const val STEPPED_BACK_BODY_DEPTH = 0.62f

        private const val MECHANIC_POSE_STIFFNESS = 10.5f
        private const val MECHANIC_DEPTH_STIFFNESS = 10.0f
    }
}
