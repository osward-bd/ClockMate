package com.clockmate.app.render3d

import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import kotlin.math.PI
import kotlin.math.sin

/**
 * Four natural human sleeping postures that Buddy cycles through slowly across the night.
 */
enum class SleepPosition {
    SIDE_LEFT_CURLED,
    BACK_RELAXED,
    SIDE_RIGHT_HUGGING,
    STOMACH_COZY
}

/**
 * Articulated hierarchical skeleton bones for both Buddy and the Clock Mechanic.
 */
enum class BoneId {
    PELVIS,
    SPINE,
    CHEST,
    NECK,
    HEAD,
    L_UPPER_ARM,
    L_FOREARM,
    R_UPPER_ARM,
    R_FOREARM,
    L_THIGH,
    L_SHIN,
    R_THIGH,
    R_SHIN
}

/**
 * Full articulated pose for a 3D stylized humanoid character.
 *
 * Coordinate convention (character local space):
 * - `+Y` = up
 * - `+Z` = forward (facing direction at `yawDeg = 0`)
 * - `+X` = character's left (`-X` = character's right)
 * - `headLookPitchDeg > 0` = tilting head UPWARD (e.g. glancing up at the frosted clock)
 * - `headLookYawDeg > 0` = turning head toward character's left (`+X`)
 */
data class HumanoidPose(
    val rootOffset: Vec3 = Vec3.ZERO,
    val rootRot: Quat = Quat.IDENTITY,
    val boneRotations: Map<BoneId, Quat> = emptyMap(),
    val duvetPullFraction: Float = 0f,
    val headLookYawDeg: Float = 0f,
    val headLookPitchDeg: Float = 0f
) {
    /**
     * Smoothly interpolates every bone via shortest-path Quaternion Slerp and root translation via Vec3 Lerp.
     */
    fun blend(to: HumanoidPose, alpha: Float): HumanoidPose {
        val t = if (alpha.isFinite()) alpha.coerceIn(0f, 1f) else 0f
        if (t <= 0f) return this
        if (t >= 1f) return to

        val blendedBones = HashMap<BoneId, Quat>(BoneId.entries.size)
        for (bone in BoneId.entries) {
            val qa = boneRotations[bone] ?: Quat.IDENTITY
            val qb = to.boneRotations[bone] ?: Quat.IDENTITY
            blendedBones[bone] = Quat.slerp(qa, qb, t)
        }

        return HumanoidPose(
            rootOffset = rootOffset.lerp(to.rootOffset, t),
            rootRot = Quat.slerp(rootRot, to.rootRot, t),
            boneRotations = blendedBones,
            duvetPullFraction = duvetPullFraction + (to.duvetPullFraction - duvetPullFraction) * t,
            headLookYawDeg = headLookYawDeg + (to.headLookYawDeg - headLookYawDeg) * t,
            headLookPitchDeg = headLookPitchDeg + (to.headLookPitchDeg - headLookPitchDeg) * t
        )
    }
}

/**
 * Smooth rounded stylized architectural 3D humanoid rig (`1.68 m` standing height, `0.17 m` head radius).
 *
 * Provides Forward Kinematics evaluation, expressive Buddy rendering (casual knit sweater / striped pajamas,
 * clear-visor adventure helmet, sleeping eyelids, held 3D props), and Maarten Baas Clock Mechanic silhouette
 * rendering behind the frosted glass.
 */
object SkeletonRig3D {

    // Canonical toy-architectural proportions (1.0 unit ≈ 1.0 meter)
    const val STANDING_HEIGHT_M = 1.68f
    const val HEAD_RADIUS_M = 0.17f
    const val PELVIS_BASE_Y = 0.81f

    // Bone local offsets relative to parent bone
    private val SPINE_OFFSET = Vec3(0f, 0.10f, 0f)
    private val CHEST_OFFSET = Vec3(0f, 0.20f, 0f)
    private val NECK_OFFSET = Vec3(0f, 0.22f, 0f)
    private val HEAD_OFFSET = Vec3(0f, 0.06f, 0f)
    private val HEAD_CENTER_LOCAL = Vec3(0f, 0.12f, 0f) // 0.81 + 0.10 + 0.20 + 0.22 + 0.06 + 0.12 + 0.17 = 1.68f

    private val L_SHOULDER_OFFSET = Vec3(0.205f, 0.16f, 0f)
    private val R_SHOULDER_OFFSET = Vec3(-0.205f, 0.16f, 0f)
    private const val UPPER_ARM_LEN = 0.25f
    private const val FOREARM_LEN = 0.23f

    private val L_HIP_OFFSET = Vec3(0.11f, -0.02f, 0f)
    private val R_HIP_OFFSET = Vec3(-0.11f, -0.02f, 0f)
    private const val THIGH_LEN = 0.37f
    private const val SHIN_LEN = 0.35f

    // Stylized Buddy architectural materials
    private val MAT_SKIN = Material3D(
        baseColor = Color3.fromHex(0xE8C2A2),
        metallic = 0.02f,
        roughness = 0.56f
    )
    private val MAT_CHEEK_BLUSH = Material3D(
        baseColor = Color3.fromHex(0xDE9E88),
        metallic = 0.0f,
        roughness = 0.65f
    )
    private val MAT_HAIR = Material3D(
        baseColor = Color3.fromHex(0x2E241E),
        metallic = 0.04f,
        roughness = 0.68f
    )
    private val MAT_EYE = Material3D(
        baseColor = Color3.fromHex(0x1A1816),
        metallic = 0.08f,
        roughness = 0.14f
    )
    private val MAT_EYE_GLINT = Material3D(
        baseColor = Color3.fromHex(0xFFFFFF),
        emissive = Color3.fromHex(0xDDDDDD),
        roughness = 0.10f
    )
    private val MAT_SMILE = Material3D(
        baseColor = Color3.fromHex(0x6E483C),
        roughness = 0.60f
    )
    private val MAT_SWEATER = Material3D(
        baseColor = Color3.fromHex(0xD4C9B8),
        metallic = 0.0f,
        roughness = 0.78f,
        patternMode = 3,
        patternScale = 6f
    )
    private val MAT_SWEATER_TRIM = Material3D(
        baseColor = Color3.fromHex(0xC2B6A4),
        metallic = 0.0f,
        roughness = 0.80f
    )
    private val MAT_DENIM = Material3D(
        baseColor = Color3.fromHex(0x3B4654),
        metallic = 0.02f,
        roughness = 0.80f,
        patternMode = 3,
        patternScale = 5f
    )
    private val MAT_SNEAKER = Material3D(
        baseColor = Color3.fromHex(0xA47B56),
        metallic = 0.04f,
        roughness = 0.62f
    )
    private val MAT_SNEAKER_SOLE = Material3D(
        baseColor = Color3.fromHex(0xECE6DC),
        roughness = 0.72f
    )
    private val MAT_PAJAMAS = Material3D(
        baseColor = Color3.fromHex(0x6E8299),
        metallic = 0.0f,
        roughness = 0.82f,
        patternMode = 5,
        patternScale = 10f
    )
    private val MAT_SLIPPER = Material3D(
        baseColor = Color3.fromHex(0xC8B8A2),
        roughness = 0.86f
    )

    // Clear-Visor Adventure Helmet materials
    private val MAT_HELMET_SHELL = Material3D(
        baseColor = Color3.fromHex(0x2A2D30),
        metallic = 0.22f,
        roughness = 0.40f
    )
    private val MAT_HELMET_TRIM = Material3D(
        baseColor = Color3.fromHex(0x1E2023),
        metallic = 0.14f,
        roughness = 0.52f
    )
    private val MAT_HELMET_BOLT = Material3D(
        baseColor = Color3.fromHex(0x9BA2AA),
        metallic = 0.82f,
        roughness = 0.25f
    )
    private val MAT_HELMET_VISOR = Material3D(
        baseColor = Color3.fromHex(0xD8E8F2),
        metallic = 0.18f,
        roughness = 0.10f,
        alpha = 0.22f
    )

    // Held 3D prop materials
    private val MAT_MUG_CERAMIC = Material3D(
        baseColor = Color3.fromHex(0xEFE8DC),
        metallic = 0.05f,
        roughness = 0.26f
    )
    private val MAT_COFFEE_DARK = Material3D(
        baseColor = Color3.fromHex(0x382318),
        roughness = 0.20f
    )
    private val MAT_STEAM = Material3D(
        baseColor = Color3.fromHex(0xF6F4F0),
        emissive = Color3.fromHex(0x403E3A),
        roughness = 0.90f,
        alpha = 0.36f
    )
    private val MAT_BOOK_COVER = Material3D(
        baseColor = Color3.fromHex(0x7A5444),
        roughness = 0.70f
    )
    private val MAT_BOOK_PAGES = Material3D(
        baseColor = Color3.fromHex(0xF4EFE4),
        roughness = 0.82f
    )
    private val MAT_GAMEPAD = Material3D(
        baseColor = Color3.fromHex(0x282B30),
        metallic = 0.15f,
        roughness = 0.44f
    )
    private val MAT_GAMEPAD_GLOW = Material3D(
        baseColor = Color3.fromHex(0x64B8FF),
        emissive = Color3.fromHex(0x3E8CD6),
        roughness = 0.20f
    )
    private val MAT_WOOD_HANDLE = Material3D(
        baseColor = Color3.fromHex(0x9E7248),
        roughness = 0.65f,
        patternMode = 1
    )
    private val MAT_STEEL = Material3D(
        baseColor = Color3.fromHex(0xB8C0C8),
        metallic = 0.82f,
        roughness = 0.24f
    )
    private val MAT_WATERING_CAN = Material3D(
        baseColor = Color3.fromHex(0x6A846B),
        metallic = 0.24f,
        roughness = 0.44f
    )
    private val MAT_TOOTHBRUSH = Material3D(
        baseColor = Color3.fromHex(0x4C8FA6),
        roughness = 0.36f
    )
    private val MAT_BRISTLES = Material3D(
        baseColor = Color3.fromHex(0xF5F6F8),
        roughness = 0.78f
    )
    private val MAT_KEY_FOB = Material3D(
        baseColor = Color3.fromHex(0x22252A),
        metallic = 0.20f,
        roughness = 0.38f
    )
    private val MAT_BRASS = Material3D(
        baseColor = Color3.fromHex(0xC8A44E),
        metallic = 0.84f,
        roughness = 0.26f
    )

    /**
     * Evaluates Forward Kinematics for all 13 bones from [baseMatrix] and [pose].
     *
     * Each returned matrix is a 16-float column-major OpenGL world transform positioned at that bone's pivot.
     */
    fun computeWorldBoneTransforms(
        baseMatrix: FloatArray,
        pose: HumanoidPose
    ): Map<BoneId, FloatArray> {
        val result = HashMap<BoneId, FloatArray>(BoneId.entries.size)

        fun rotOf(bone: BoneId): Quat = pose.boneRotations[bone] ?: Quat.IDENTITY

        // Root / Pelvis
        val rootLocal = Mat4Util.trs(
            pos = Vec3(pose.rootOffset.x, PELVIS_BASE_Y + pose.rootOffset.y, pose.rootOffset.z),
            rot = (pose.rootRot * rotOf(BoneId.PELVIS)).normalized()
        )
        val pelvisWorld = Mat4Util.multiply(baseMatrix, rootLocal)
        result[BoneId.PELVIS] = pelvisWorld

        // Spine -> Chest
        val spineWorld = childTransform(pelvisWorld, SPINE_OFFSET, rotOf(BoneId.SPINE))
        result[BoneId.SPINE] = spineWorld

        val chestWorld = childTransform(spineWorld, CHEST_OFFSET, rotOf(BoneId.CHEST))
        result[BoneId.CHEST] = chestWorld

        // Neck & Head with organic split of look yaw/pitch (positive headLookPitchDeg = look UP)
        val neckLookRot = Quat.fromEuler(
            pitchDeg = -pose.headLookPitchDeg * 0.35f,
            yawDeg = pose.headLookYawDeg * 0.35f,
            rollDeg = 0f
        )
        val neckWorld = childTransform(chestWorld, NECK_OFFSET, (rotOf(BoneId.NECK) * neckLookRot).normalized())
        result[BoneId.NECK] = neckWorld

        val headLookRot = Quat.fromEuler(
            pitchDeg = -pose.headLookPitchDeg * 0.65f,
            yawDeg = pose.headLookYawDeg * 0.65f,
            rollDeg = 0f
        )
        val headWorld = childTransform(neckWorld, HEAD_OFFSET, (rotOf(BoneId.HEAD) * headLookRot).normalized())
        result[BoneId.HEAD] = headWorld

        // Left & Right Arms (hang downward along -Y from shoulders)
        val lUpperArmWorld = childTransform(chestWorld, L_SHOULDER_OFFSET, rotOf(BoneId.L_UPPER_ARM))
        result[BoneId.L_UPPER_ARM] = lUpperArmWorld

        val lForearmWorld = childTransform(lUpperArmWorld, Vec3(0f, -UPPER_ARM_LEN, 0f), rotOf(BoneId.L_FOREARM))
        result[BoneId.L_FOREARM] = lForearmWorld

        val rUpperArmWorld = childTransform(chestWorld, R_SHOULDER_OFFSET, rotOf(BoneId.R_UPPER_ARM))
        result[BoneId.R_UPPER_ARM] = rUpperArmWorld

        val rForearmWorld = childTransform(rUpperArmWorld, Vec3(0f, -UPPER_ARM_LEN, 0f), rotOf(BoneId.R_FOREARM))
        result[BoneId.R_FOREARM] = rForearmWorld

        // Left & Right Legs (hang downward along -Y from hips)
        val lThighWorld = childTransform(pelvisWorld, L_HIP_OFFSET, rotOf(BoneId.L_THIGH))
        result[BoneId.L_THIGH] = lThighWorld

        val lShinWorld = childTransform(lThighWorld, Vec3(0f, -THIGH_LEN, 0f), rotOf(BoneId.L_SHIN))
        result[BoneId.L_SHIN] = lShinWorld

        val rThighWorld = childTransform(pelvisWorld, R_HIP_OFFSET, rotOf(BoneId.R_THIGH))
        result[BoneId.R_THIGH] = rThighWorld

        val rShinWorld = childTransform(rThighWorld, Vec3(0f, -THIGH_LEN, 0f), rotOf(BoneId.R_SHIN))
        result[BoneId.R_SHIN] = rShinWorld

        return result
    }

    /**
     * Returns the world transform matrix at the center of the left or right hand palm.
     */
    fun getHandWorldMatrix(
        boneTransforms: Map<BoneId, FloatArray>,
        isRight: Boolean
    ): FloatArray {
        val forearm = boneTransforms[if (isRight) BoneId.R_FOREARM else BoneId.L_FOREARM]
            ?: Mat4Util.identity()
        return Mat4Util.multiply(forearm, Mat4Util.translate(0f, -FOREARM_LEN - 0.035f, 0.015f))
    }

    /**
     * Extracts world-space translation (column 3) of a bone transform.
     */
    fun getBoneWorldPosition(
        boneTransforms: Map<BoneId, FloatArray>,
        bone: BoneId
    ): Vec3 {
        val m = boneTransforms[bone] ?: return Vec3.ZERO
        return Vec3(m[12], m[13], m[14])
    }

    /**
     * Renders stylized architectural 3D Buddy with full FK articulation, clothing/pajamas,
     * expressive face, optional clear-visor adventure helmet, and activity-driven held 3D props.
     */
    fun drawBuddy3D(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        basePos: Vec3,
        yawDeg: Float,
        pose: HumanoidPose,
        state: BuddyRenderState,
        isSleeping: Boolean = false,
        sleepPosition: SleepPosition = SleepPosition.BACK_RELAXED,
        animTimeSec: Float = state.animTimeSec
    ) {
        val baseMatrix = Mat4Util.trs(
            pos = basePos,
            rot = Quat.fromEuler(0f, yawDeg, 0f)
        )
        val bones = computeWorldBoneTransforms(baseMatrix, pose)

        val topMat = if (state.wearingPajamas) MAT_PAJAMAS else MAT_SWEATER
        val bottomMat = if (state.wearingPajamas) MAT_PAJAMAS else MAT_DENIM
        val shoeMat = if (state.wearingPajamas) MAT_SLIPPER else MAT_SNEAKER
        val trimMat = if (state.wearingPajamas) MAT_PAJAMAS else MAT_SWEATER_TRIM

        val pelvisM = bones.getValue(BoneId.PELVIS)
        val spineM = bones.getValue(BoneId.SPINE)
        val chestM = bones.getValue(BoneId.CHEST)
        val neckM = bones.getValue(BoneId.NECK)
        val headM = bones.getValue(BoneId.HEAD)

        // --- Pelvis / Hips ---
        drawPart(litProgram, meshes.unitBeveledBox, pelvisM, Vec3(0f, 0.01f, 0f), Vec3(0.31f, 0.16f, 0.21f), bottomMat)

        // --- Spine & Chest (rounded architectural torso with cozy sweater hem & collar) ---
        drawPart(litProgram, meshes.unitCapsule, spineM, Vec3(0f, 0.09f, 0f), Vec3(0.30f, 0.15f, 0.22f), topMat)
        drawPart(litProgram, meshes.unitBeveledBox, spineM, Vec3(0f, 0.01f, 0f), Vec3(0.33f, 0.055f, 0.235f), trimMat)
        drawPart(litProgram, meshes.unitCapsule, chestM, Vec3(0f, 0.09f, 0f), Vec3(0.35f, 0.17f, 0.24f), topMat)
        // Soft rounded shoulder caps
        drawPart(litProgram, meshes.unitSphere, chestM, L_SHOULDER_OFFSET, Vec3(0.145f, 0.145f, 0.145f), topMat)
        drawPart(litProgram, meshes.unitSphere, chestM, R_SHOULDER_OFFSET, Vec3(0.145f, 0.145f, 0.145f), topMat)
        // Collar ring
        drawPart(litProgram, meshes.unitCylinder, chestM, Vec3(0f, 0.215f, 0f), Vec3(0.155f, 0.045f, 0.155f), trimMat)

        // --- Neck ---
        drawPart(litProgram, meshes.unitCylinder, neckM, Vec3(0f, 0.03f, 0f), Vec3(0.105f, 0.09f, 0.105f), MAT_SKIN)

        // --- Head, Hair, Face & Optional Clear-Visor Adventure Helmet ---
        drawBuddyHead(
            litProgram = litProgram,
            meshes = meshes,
            headM = headM,
            wearingHelmet = state.wearingHelmet,
            isSleeping = isSleeping,
            sleepPosition = sleepPosition,
            animTimeSec = animTimeSec
        )

        // --- Arms & Hands ---
        drawArm(
            litProgram = litProgram,
            meshes = meshes,
            upperM = bones.getValue(BoneId.L_UPPER_ARM),
            forearmM = bones.getValue(BoneId.L_FOREARM),
            sleeveMat = topMat,
            cuffMat = trimMat
        )
        drawArm(
            litProgram = litProgram,
            meshes = meshes,
            upperM = bones.getValue(BoneId.R_UPPER_ARM),
            forearmM = bones.getValue(BoneId.R_FOREARM),
            sleeveMat = topMat,
            cuffMat = trimMat
        )

        // --- Legs & Sneakers/Slippers ---
        drawLeg(
            litProgram = litProgram,
            meshes = meshes,
            thighM = bones.getValue(BoneId.L_THIGH),
            shinM = bones.getValue(BoneId.L_SHIN),
            trouserMat = bottomMat,
            shoeMat = shoeMat,
            wearingPajamas = state.wearingPajamas
        )
        drawLeg(
            litProgram = litProgram,
            meshes = meshes,
            thighM = bones.getValue(BoneId.R_THIGH),
            shinM = bones.getValue(BoneId.R_SHIN),
            trouserMat = bottomMat,
            shoeMat = shoeMat,
            wearingPajamas = state.wearingPajamas
        )

        // --- Held 3D Props attached to hand world transforms ---
        drawHeldBuddyProps(
            litProgram = litProgram,
            meshes = meshes,
            bones = bones,
            state = state,
            animTimeSec = animTimeSec
        )
    }

    private fun drawBuddyHead(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        headM: FloatArray,
        wearingHelmet: Boolean,
        isSleeping: Boolean,
        sleepPosition: SleepPosition,
        animTimeSec: Float
    ) {
        val headCenterM = Mat4Util.multiply(headM, Mat4Util.translate(HEAD_CENTER_LOCAL.x, HEAD_CENTER_LOCAL.y, HEAD_CENTER_LOCAL.z))
        val d = HEAD_RADIUS_M * 2f

        // Smooth stylized spherical cranium (slightly ovoid vertically for warm toy-architectural appeal)
        drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3.ZERO, Vec3(d * 0.98f, d * 1.02f, d * 0.98f), MAT_SKIN)

        // Ears (partially tucked when wearing helmet)
        if (!wearingHelmet) {
            drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(HEAD_RADIUS_M * 0.94f, -0.01f, -0.01f), Vec3(0.055f, 0.075f, 0.05f), MAT_SKIN)
            drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(-HEAD_RADIUS_M * 0.94f, -0.01f, -0.01f), Vec3(0.055f, 0.075f, 0.05f), MAT_SKIN)
        }

        // Subtle warm rounded nose
        drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(0f, -0.015f, HEAD_RADIUS_M * 0.95f), Vec3(0.036f, 0.032f, 0.036f), MAT_SKIN)

        // Soft cheek warmth
        drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(0.078f, -0.038f, HEAD_RADIUS_M * 0.80f), Vec3(0.042f, 0.024f, 0.020f), MAT_CHEEK_BLUSH)
        drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(-0.078f, -0.038f, HEAD_RADIUS_M * 0.80f), Vec3(0.042f, 0.024f, 0.020f), MAT_CHEEK_BLUSH)

        // Expressive eyes (or closed curved eyelids during sleep / natural blink)
        val blinkCycle = ((animTimeSec % 4.3f) + 4.3f) % 4.3f
        val isBlinking = !isSleeping && blinkCycle in 4.14f..4.26f
        val eyesClosed = isSleeping || isBlinking

        if (eyesClosed) {
            // Peaceful closed curved dark eyelids
            val lidRotL = Quat.fromEuler(0f, 12f, -8f)
            val lidRotR = Quat.fromEuler(0f, -12f, 8f)
            drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(0.056f, 0.014f, HEAD_RADIUS_M * 0.90f), Vec3(0.042f, 0.011f, 0.014f), MAT_EYE, lidRotL)
            drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(-0.056f, 0.014f, HEAD_RADIUS_M * 0.90f), Vec3(0.042f, 0.011f, 0.014f), MAT_EYE, lidRotR)
        } else {
            // Crisp dark expressive eyes with tiny specular catchlights
            drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(0.056f, 0.018f, HEAD_RADIUS_M * 0.88f), Vec3(0.036f, 0.042f, 0.024f), MAT_EYE)
            drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(-0.056f, 0.018f, HEAD_RADIUS_M * 0.88f), Vec3(0.036f, 0.042f, 0.024f), MAT_EYE)
            drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(0.064f, 0.028f, HEAD_RADIUS_M * 0.95f), Vec3(0.011f, 0.011f, 0.008f), MAT_EYE_GLINT)
            drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(-0.048f, 0.028f, HEAD_RADIUS_M * 0.95f), Vec3(0.011f, 0.011f, 0.008f), MAT_EYE_GLINT)
        }

        // Subtle eyebrows
        val browY = if (isSleeping) 0.052f else 0.058f
        drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(0.056f, browY, HEAD_RADIUS_M * 0.88f), Vec3(0.046f, 0.010f, 0.012f), MAT_HAIR, Quat.fromEuler(0f, 10f, 4f))
        drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(-0.056f, browY, HEAD_RADIUS_M * 0.88f), Vec3(0.046f, 0.010f, 0.012f), MAT_HAIR, Quat.fromEuler(0f, -10f, -4f))

        // Calm friendly smile curve (soft serene resting curve when sleeping)
        val smileWidth = if (isSleeping && sleepPosition == SleepPosition.STOMACH_COZY) 0.028f else 0.040f
        drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(0f, -0.064f, HEAD_RADIUS_M * 0.87f), Vec3(smileWidth, 0.009f, 0.012f), MAT_SMILE)
        if (!isSleeping) {
            drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(0.024f, -0.058f, HEAD_RADIUS_M * 0.85f), Vec3(0.018f, 0.008f, 0.011f), MAT_SMILE, Quat.fromEuler(0f, 18f, 22f))
            drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(-0.024f, -0.058f, HEAD_RADIUS_M * 0.85f), Vec3(0.018f, 0.008f, 0.011f), MAT_SMILE, Quat.fromEuler(0f, -18f, -22f))
        }

        // Sculpted dark-espresso 3D hair mass + expressive front fringe tufts (always visible!)
        drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(0f, 0.042f, -0.025f), Vec3(d * 1.05f, d * 0.96f, d * 1.02f), MAT_HAIR)
        drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(0f, -0.015f, -0.068f), Vec3(d * 0.96f, d * 0.86f, d * 0.84f), MAT_HAIR)
        // Side hair sweeps
        drawPart(litProgram, meshes.unitCapsule, headCenterM, Vec3(0.135f, 0.030f, 0.015f), Vec3(0.085f, 0.095f, 0.115f), MAT_HAIR, Quat.fromEuler(8f, 0f, -14f))
        drawPart(litProgram, meshes.unitCapsule, headCenterM, Vec3(-0.135f, 0.030f, 0.015f), Vec3(0.085f, 0.095f, 0.115f), MAT_HAIR, Quat.fromEuler(8f, 0f, 14f))
        // Front fringe tufts framing the forehead clearly (visible even underneath clear-visor helmet!)
        drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(-0.042f, 0.105f, 0.125f), Vec3(0.115f, 0.072f, 0.082f), MAT_HAIR, Quat.fromEuler(16f, -10f, 14f))
        drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(0.048f, 0.108f, 0.118f), Vec3(0.105f, 0.066f, 0.078f), MAT_HAIR, Quat.fromEuler(14f, 12f, -12f))
        drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(0.005f, 0.118f, 0.122f), Vec3(0.092f, 0.058f, 0.072f), MAT_HAIR, Quat.fromEuler(20f, 0f, 4f))

        // Clear-Visor Adventure Helmet (matte charcoal shell + adventure peak brim + translucent visor)
        if (wearingHelmet) {
            // Outer crown & rear shell sitting neatly over the hair mass without obscuring the face
            drawPart(litProgram, meshes.unitSphere, headCenterM, Vec3(0f, 0.052f, -0.022f), Vec3(d * 1.24f, d * 1.12f, d * 1.24f), MAT_HELMET_SHELL)
            // Rear lower shell hugging nape
            drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(0f, -0.030f, -0.105f), Vec3(d * 1.12f, 0.18f, 0.17f), MAT_HELMET_SHELL)
            // Left & right cheek guards leaving front face wide open
            drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(0.178f, -0.045f, 0.012f), Vec3(0.052f, 0.165f, 0.21f), MAT_HELMET_SHELL)
            drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(-0.178f, -0.045f, 0.012f), Vec3(0.052f, 0.165f, 0.21f), MAT_HELMET_SHELL)
            // Low open adventure chin bar below the smile so smile stays 100% visible
            drawPart(litProgram, meshes.unitBeveledBox, headCenterM, Vec3(0f, -0.125f, 0.135f), Vec3(0.27f, 0.052f, 0.12f), MAT_HELMET_TRIM)
            // Signature dual-sport adventure peak brim angled overhead
            drawPart(
                litProgram,
                meshes.unitBeveledBox,
                headCenterM,
                Vec3(0f, 0.188f, 0.135f),
                Vec3(0.29f, 0.024f, 0.22f),
                MAT_HELMET_TRIM,
                Quat.fromEuler(-12f, 0f, 0f)
            )
            // Metallic visor pivot bolts on sides
            drawPart(litProgram, meshes.unitCylinder, headCenterM, Vec3(0.206f, 0.035f, 0.035f), Vec3(0.034f, 0.018f, 0.034f), MAT_HELMET_BOLT, Quat.fromEuler(0f, 0f, 90f))
            drawPart(litProgram, meshes.unitCylinder, headCenterM, Vec3(-0.206f, 0.035f, 0.035f), Vec3(0.034f, 0.018f, 0.034f), MAT_HELMET_BOLT, Quat.fromEuler(0f, 0f, 90f))
            // Translucent clear visor shield curving in front of face
            drawPart(
                litProgram,
                meshes.unitBeveledBox,
                headCenterM,
                Vec3(0f, 0.018f, 0.195f),
                Vec3(0.32f, 0.165f, 0.016f),
                MAT_HELMET_VISOR,
                Quat.fromEuler(6f, 0f, 0f)
            )
        }
    }

    private fun drawArm(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        upperM: FloatArray,
        forearmM: FloatArray,
        sleeveMat: Material3D,
        cuffMat: Material3D
    ) {
        // Upper arm capsule centered halfway down -Y
        drawPart(litProgram, meshes.unitCapsule, upperM, Vec3(0f, -UPPER_ARM_LEN * 0.5f, 0f), Vec3(0.115f, UPPER_ARM_LEN * 0.56f, 0.115f), sleeveMat)
        // Smooth elbow joint sphere
        drawPart(litProgram, meshes.unitSphere, forearmM, Vec3.ZERO, Vec3(0.105f, 0.105f, 0.105f), sleeveMat)
        // Forearm capsule
        drawPart(litProgram, meshes.unitCapsule, forearmM, Vec3(0f, -FOREARM_LEN * 0.48f, 0f), Vec3(0.102f, FOREARM_LEN * 0.54f, 0.102f), sleeveMat)
        // Sleeve cuff
        drawPart(litProgram, meshes.unitCylinder, forearmM, Vec3(0f, -FOREARM_LEN + 0.015f, 0f), Vec3(0.106f, 0.032f, 0.106f), cuffMat)
        // Rounded stylized hand
        drawPart(litProgram, meshes.unitSphere, forearmM, Vec3(0f, -FOREARM_LEN - 0.032f, 0.008f), Vec3(0.088f, 0.095f, 0.078f), MAT_SKIN)
    }

    private fun drawLeg(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        thighM: FloatArray,
        shinM: FloatArray,
        trouserMat: Material3D,
        shoeMat: Material3D,
        wearingPajamas: Boolean
    ) {
        // Thigh capsule
        drawPart(litProgram, meshes.unitCapsule, thighM, Vec3(0f, -THIGH_LEN * 0.5f, 0f), Vec3(0.145f, THIGH_LEN * 0.55f, 0.145f), trouserMat)
        // Knee cap blend
        drawPart(litProgram, meshes.unitSphere, shinM, Vec3.ZERO, Vec3(0.128f, 0.128f, 0.128f), trouserMat)
        // Shin capsule
        drawPart(litProgram, meshes.unitCapsule, shinM, Vec3(0f, -SHIN_LEN * 0.48f, 0f), Vec3(0.122f, SHIN_LEN * 0.54f, 0.122f), trouserMat)
        // Stylized sneaker or cozy pajama slipper at ankle (reaches Y = 0f when standing)
        drawPart(litProgram, meshes.unitBeveledBox, shinM, Vec3(0f, -SHIN_LEN - 0.030f, 0.042f), Vec3(0.118f, 0.068f, 0.215f), shoeMat)
        if (!wearingPajamas) {
            drawPart(litProgram, meshes.unitBeveledBox, shinM, Vec3(0f, -SHIN_LEN - 0.058f, 0.044f), Vec3(0.124f, 0.024f, 0.224f), MAT_SNEAKER_SOLE)
        }
    }

    private fun drawHeldBuddyProps(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        bones: Map<BoneId, FloatArray>,
        state: BuddyRenderState,
        animTimeSec: Float
    ) {
        val rightHandM = getHandWorldMatrix(bones, isRight = true)
        val leftHandM = getHandWorldMatrix(bones, isRight = false)

        // Steaming ceramic coffee mug
        if (state.holdingCoffee || state.activity == BuddyActivity.SIPPING_COFFEE) {
            drawCoffeeMug(litProgram, meshes, rightHandM, animTimeSec)
            return
        }

        when (state.activity) {
            BuddyActivity.BREWING_COFFEE -> {
                if (state.activityProgress > 0.55f) {
                    drawCoffeeMug(litProgram, meshes, rightHandM, animTimeSec)
                }
            }
            BuddyActivity.READING_ON_COUCH,
            BuddyActivity.BREAK_READING -> {
                // Open book held cleanly across hands
                val bookM = Mat4Util.multiply(
                    leftHandM,
                    Mat4Util.trs(Vec3(-0.08f, 0.02f, 0.09f), Quat.fromEuler(-28f, 0f, 0f))
                )
                drawPart(litProgram, meshes.unitBeveledBox, bookM, Vec3(0.068f, 0f, 0f), Vec3(0.135f, 0.016f, 0.19f), MAT_BOOK_COVER, Quat.fromEuler(0f, 0f, 16f))
                drawPart(litProgram, meshes.unitBeveledBox, bookM, Vec3(-0.068f, 0f, 0f), Vec3(0.135f, 0.016f, 0.19f), MAT_BOOK_COVER, Quat.fromEuler(0f, 0f, -16f))
                drawPart(litProgram, meshes.unitBeveledBox, bookM, Vec3(0.062f, 0.010f, 0f), Vec3(0.122f, 0.014f, 0.176f), MAT_BOOK_PAGES, Quat.fromEuler(0f, 0f, 16f))
                drawPart(litProgram, meshes.unitBeveledBox, bookM, Vec3(-0.062f, 0.010f, 0f), Vec3(0.122f, 0.014f, 0.176f), MAT_BOOK_PAGES, Quat.fromEuler(0f, 0f, -16f))
            }
            BuddyActivity.WATCHING_TV_GAMING -> {
                // Ergonomic game controller between both hands
                val padM = Mat4Util.multiply(
                    rightHandM,
                    Mat4Util.trs(Vec3(0.08f, 0.01f, 0.06f), Quat.fromEuler(-20f, 0f, 0f))
                )
                drawPart(litProgram, meshes.unitBeveledBox, padM, Vec3.ZERO, Vec3(0.17f, 0.038f, 0.095f), MAT_GAMEPAD)
                drawPart(litProgram, meshes.unitSphere, padM, Vec3(0.07f, -0.01f, -0.03f), Vec3(0.055f, 0.045f, 0.08f), MAT_GAMEPAD)
                drawPart(litProgram, meshes.unitSphere, padM, Vec3(-0.07f, -0.01f, -0.03f), Vec3(0.055f, 0.045f, 0.08f), MAT_GAMEPAD)
                drawPart(litProgram, meshes.unitBeveledBox, padM, Vec3(0f, 0.022f, 0.022f), Vec3(0.045f, 0.008f, 0.012f), MAT_GAMEPAD_GLOW)
            }
            BuddyActivity.COOKING_DINNER -> {
                if (!state.isMoving) {
                    // Wooden-handled stainless steel spatula in right hand
                    drawPart(litProgram, meshes.unitCylinder, rightHandM, Vec3(0f, 0f, 0.11f), Vec3(0.022f, 0.18f, 0.022f), MAT_WOOD_HANDLE, Quat.fromEuler(90f, 0f, 0f))
                    drawPart(litProgram, meshes.unitBeveledBox, rightHandM, Vec3(0f, 0f, 0.24f), Vec3(0.072f, 0.010f, 0.095f), MAT_STEEL)
                }
            }
            BuddyActivity.EATING_DINNER,
            BuddyActivity.BREAK_EATING_LUNCH -> {
                if (!state.isMoving) {
                    // Warm ceramic meal bowl in left hand + spoon/fork in right hand
                    drawPart(litProgram, meshes.unitCylinder, leftHandM, Vec3(0f, 0.03f, 0.06f), Vec3(0.15f, 0.065f, 0.15f), MAT_MUG_CERAMIC)
                    drawPart(litProgram, meshes.unitCylinder, rightHandM, Vec3(0f, 0.01f, 0.08f), Vec3(0.014f, 0.16f, 0.014f), MAT_STEEL, Quat.fromEuler(82f, 0f, 0f))
                }
            }
            BuddyActivity.WATERING_PLANT -> {
                if (!state.isMoving) {
                    // Sage-green watering can with tilted pouring spout
                    drawPart(litProgram, meshes.unitCylinder, rightHandM, Vec3(0f, -0.04f, 0.08f), Vec3(0.135f, 0.145f, 0.135f), MAT_WATERING_CAN)
                    drawPart(litProgram, meshes.unitCylinder, rightHandM, Vec3(0f, -0.01f, 0.21f), Vec3(0.026f, 0.18f, 0.026f), MAT_WATERING_CAN, Quat.fromEuler(62f, 0f, 0f))
                    drawPart(litProgram, meshes.unitSphere, rightHandM, Vec3(0f, 0.04f, 0.29f), Vec3(0.048f, 0.048f, 0.048f), MAT_BRASS)
                }
            }
            BuddyActivity.BRUSHING_TEETH,
            BuddyActivity.MORNING_WASH_PREP -> {
                if (!state.isMoving && (state.activity == BuddyActivity.BRUSHING_TEETH || state.activityProgress < 0.42f)) {
                    // Toothbrush held neatly in right hand
                    drawPart(litProgram, meshes.unitBeveledBox, rightHandM, Vec3(0f, 0.01f, 0.075f), Vec3(0.016f, 0.014f, 0.155f), MAT_TOOTHBRUSH)
                    drawPart(litProgram, meshes.unitBeveledBox, rightHandM, Vec3(0f, 0.022f, 0.14f), Vec3(0.018f, 0.016f, 0.032f), MAT_BRISTLES)
                }
            }
            BuddyActivity.HANGING_KEYS,
            BuddyActivity.LEAVING_HOME_TO_BIKE,
            BuddyActivity.LEAVING_OFFICE_TO_BIKE -> {
                // Honda ADV 160 smart key fob + brass key ring in right hand
                drawPart(litProgram, meshes.unitBeveledBox, rightHandM, Vec3(0f, -0.02f, 0.045f), Vec3(0.034f, 0.056f, 0.018f), MAT_KEY_FOB)
                drawPart(litProgram, meshes.unitCylinder, rightHandM, Vec3(0f, 0.022f, 0.045f), Vec3(0.024f, 0.008f, 0.024f), MAT_BRASS, Quat.fromEuler(90f, 0f, 0f))
            }
            else -> Unit
        }
    }

    private fun drawCoffeeMug(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        handM: FloatArray,
        animTimeSec: Float
    ) {
        val mugM = Mat4Util.multiply(handM, Mat4Util.translate(0f, 0.01f, 0.065f))
        drawPart(litProgram, meshes.unitCylinder, mugM, Vec3.ZERO, Vec3(0.088f, 0.105f, 0.088f), MAT_MUG_CERAMIC)
        drawPart(litProgram, meshes.unitCylinder, mugM, Vec3(0f, 0.046f, 0f), Vec3(0.074f, 0.014f, 0.074f), MAT_COFFEE_DARK)
        // Side handle
        drawPart(litProgram, meshes.unitBeveledBox, mugM, Vec3(0f, 0f, -0.052f), Vec3(0.016f, 0.058f, 0.032f), MAT_MUG_CERAMIC)
        // Rising soft translucent steam wisps
        val p1 = ((animTimeSec * 0.75f) % 1f + 1f) % 1f
        val p2 = (((animTimeSec * 0.75f) + 0.5f) % 1f + 1f) % 1f
        val sway1 = sin(animTimeSec * 2.8f) * 0.016f
        val sway2 = sin(animTimeSec * 2.8f + PI.toFloat()) * 0.016f
        drawPart(litProgram, meshes.unitSphere, mugM, Vec3(sway1, 0.08f + p1 * 0.13f, 0f), Vec3(0.034f, 0.042f, 0.034f), MAT_STEAM)
        drawPart(litProgram, meshes.unitSphere, mugM, Vec3(sway2, 0.08f + p2 * 0.13f, 0.01f), Vec3(0.028f, 0.036f, 0.028f), MAT_STEAM)
    }

    /**
     * Renders the 3D Clock Mechanic (with peaked mechanic cap or helper beanie, satchel toolbag,
     * optional shoulder-carried folded ladder, and wrench) into [SilhouetteDepthProgram] behind
     * the frosted glass so Maarten Baas depth-modulated blur sharpens hands pressed against the glass.
     */
    fun drawMechanicSilhouette3D(
        silProgram: SilhouetteDepthProgram,
        meshes: MeshLibrary,
        basePos: Vec3,
        yawDeg: Float,
        pose: HumanoidPose,
        isHelper: Boolean,
        carryingFoldedLadder: Boolean,
        bagBarCount: Int
    ) {
        val baseMatrix = Mat4Util.trs(
            pos = basePos,
            rot = Quat.fromEuler(0f, yawDeg, 0f)
        )
        val bones = computeWorldBoneTransforms(baseMatrix, pose)

        val pelvisM = bones.getValue(BoneId.PELVIS)
        val spineM = bones.getValue(BoneId.SPINE)
        val chestM = bones.getValue(BoneId.CHEST)
        val neckM = bones.getValue(BoneId.NECK)
        val headM = bones.getValue(BoneId.HEAD)

        // Torso & overalls silhouette
        drawSilPart(silProgram, meshes.unitBeveledBox, pelvisM, Vec3(0f, 0.01f, 0f), Vec3(0.32f, 0.17f, 0.22f))
        drawSilPart(silProgram, meshes.unitCapsule, spineM, Vec3(0f, 0.09f, 0f), Vec3(0.32f, 0.16f, 0.23f))
        drawSilPart(silProgram, meshes.unitCapsule, chestM, Vec3(0f, 0.09f, 0f), Vec3(0.36f, 0.18f, 0.25f))
        drawSilPart(silProgram, meshes.unitSphere, chestM, L_SHOULDER_OFFSET, Vec3(0.15f, 0.15f, 0.15f))
        drawSilPart(silProgram, meshes.unitSphere, chestM, R_SHOULDER_OFFSET, Vec3(0.15f, 0.15f, 0.15f))
        drawSilPart(silProgram, meshes.unitCylinder, neckM, Vec3(0f, 0.03f, 0f), Vec3(0.11f, 0.09f, 0.11f))

        // Head + unmistakable Mechanic Peaked Cap (or Helper Beanie with pom!)
        val headCenterM = Mat4Util.multiply(headM, Mat4Util.translate(HEAD_CENTER_LOCAL.x, HEAD_CENTER_LOCAL.y, HEAD_CENTER_LOCAL.z))
        val d = HEAD_RADIUS_M * 2f
        drawSilPart(silProgram, meshes.unitSphere, headCenterM, Vec3.ZERO, Vec3(d * 0.98f, d * 1.02f, d * 0.98f))
        if (isHelper) {
            // Cozy knit helper beanie + rounded pom on top
            drawSilPart(silProgram, meshes.unitSphere, headCenterM, Vec3(0f, 0.075f, -0.01f), Vec3(d * 1.06f, d * 0.85f, d * 1.06f))
            drawSilPart(silProgram, meshes.unitSphere, headCenterM, Vec3(0f, 0.215f, -0.01f), Vec3(0.085f, 0.085f, 0.085f))
        } else {
            // Classic peaked mechanic work cap with crisp forward bill
            drawSilPart(silProgram, meshes.unitCylinder, headCenterM, Vec3(0f, 0.11f, -0.01f), Vec3(d * 1.06f, 0.11f, d * 1.08f))
            drawSilPart(silProgram, meshes.unitBeveledBox, headCenterM, Vec3(0f, 0.085f, 0.175f), Vec3(0.24f, 0.024f, 0.18f), Quat.fromEuler(8f, 0f, 0f))
        }

        // Cross-body mechanic toolbag / satchel hanging off left hip (bulges visibly when carrying spare bars!)
        val bagScaleBoost = 1f + (bagBarCount.coerceIn(0, 6) * 0.055f)
        drawSilPart(
            silProgram,
            meshes.unitBeveledBox,
            pelvisM,
            Vec3(0.21f, -0.03f, -0.02f),
            Vec3(0.11f * bagScaleBoost, 0.22f * bagScaleBoost, 0.24f * bagScaleBoost),
            Quat.fromEuler(0f, 0f, -10f)
        )
        // Spare 7-segment bars peeking out of the satchel top when bagBarCount > 0
        val peekCount = bagBarCount.coerceIn(0, 3)
        for (i in 0 until peekCount) {
            drawSilPart(
                silProgram,
                meshes.hexBar,
                pelvisM,
                Vec3(0.22f, 0.11f + i * 0.03f, -0.04f + i * 0.04f),
                Vec3(0.28f, 0.18f, 0.18f),
                Quat.fromEuler(0f, 0f, 74f + i * 6f)
            )
        }

        // Optional shoulder-carried folded hooked ladder
        if (carryingFoldedLadder) {
            drawSilPart(
                silProgram,
                meshes.unitBeveledBox,
                chestM,
                Vec3(0.23f, 0.18f, 0.02f),
                Vec3(0.085f, 0.12f, 1.38f),
                Quat.fromEuler(-12f, 4f, 0f)
            )
            // Hooked ladder top bracket
            drawSilPart(
                silProgram,
                meshes.unitBeveledBox,
                chestM,
                Vec3(0.23f, 0.26f, 0.68f),
                Vec3(0.09f, 0.14f, 0.06f),
                Quat.fromEuler(-12f, 4f, 0f)
            )
        }

        // Arms & Hands
        for ((upperId, foreId) in listOf(BoneId.L_UPPER_ARM to BoneId.L_FOREARM, BoneId.R_UPPER_ARM to BoneId.R_FOREARM)) {
            val uM = bones.getValue(upperId)
            val fM = bones.getValue(foreId)
            drawSilPart(silProgram, meshes.unitCapsule, uM, Vec3(0f, -UPPER_ARM_LEN * 0.5f, 0f), Vec3(0.12f, UPPER_ARM_LEN * 0.56f, 0.12f))
            drawSilPart(silProgram, meshes.unitSphere, fM, Vec3.ZERO, Vec3(0.11f, 0.11f, 0.11f))
            drawSilPart(silProgram, meshes.unitCapsule, fM, Vec3(0f, -FOREARM_LEN * 0.48f, 0f), Vec3(0.108f, FOREARM_LEN * 0.54f, 0.108f))
            drawSilPart(silProgram, meshes.unitSphere, fM, Vec3(0f, -FOREARM_LEN - 0.032f, 0.01f), Vec3(0.095f, 0.10f, 0.085f))
        }

        // Wrench clipped/held at right hand when not carrying ladder
        if (!carryingFoldedLadder) {
            val rightHandM = getHandWorldMatrix(bones, isRight = true)
            drawSilPart(silProgram, meshes.unitBeveledBox, rightHandM, Vec3(0f, -0.01f, 0.09f), Vec3(0.028f, 0.024f, 0.21f))
            drawSilPart(silProgram, meshes.unitBeveledBox, rightHandM, Vec3(0f, -0.01f, 0.19f), Vec3(0.068f, 0.026f, 0.052f))
        }

        // Legs & Work Boots
        for ((thighId, shinId) in listOf(BoneId.L_THIGH to BoneId.L_SHIN, BoneId.R_THIGH to BoneId.R_SHIN)) {
            val tM = bones.getValue(thighId)
            val sM = bones.getValue(shinId)
            drawSilPart(silProgram, meshes.unitCapsule, tM, Vec3(0f, -THIGH_LEN * 0.5f, 0f), Vec3(0.15f, THIGH_LEN * 0.55f, 0.15f))
            drawSilPart(silProgram, meshes.unitSphere, sM, Vec3.ZERO, Vec3(0.132f, 0.132f, 0.132f))
            drawSilPart(silProgram, meshes.unitCapsule, sM, Vec3(0f, -SHIN_LEN * 0.48f, 0f), Vec3(0.128f, SHIN_LEN * 0.54f, 0.128f))
            drawSilPart(silProgram, meshes.unitBeveledBox, sM, Vec3(0f, -SHIN_LEN - 0.032f, 0.044f), Vec3(0.13f, 0.078f, 0.225f))
        }
    }

    private fun childTransform(parentWorld: FloatArray, offset: Vec3, localRot: Quat): FloatArray {
        return Mat4Util.multiply(parentWorld, Mat4Util.trs(offset, localRot))
    }

    private fun drawPart(
        litProgram: StudioPbrLitProgram,
        mesh: GpuMesh,
        boneWorld: FloatArray,
        localPos: Vec3,
        localScale: Vec3,
        material: Material3D,
        localRot: Quat = Quat.IDENTITY
    ) {
        val model = Mat4Util.multiply(boneWorld, Mat4Util.trs(localPos, localRot, localScale))
        litProgram.drawMesh(mesh, model, material)
    }

    private fun drawSilPart(
        silProgram: SilhouetteDepthProgram,
        mesh: GpuMesh,
        boneWorld: FloatArray,
        localPos: Vec3,
        localScale: Vec3,
        localRot: Quat = Quat.IDENTITY
    ) {
        val model = Mat4Util.multiply(boneWorld, Mat4Util.trs(localPos, localRot, localScale))
        silProgram.drawMesh(mesh, model)
    }
}
