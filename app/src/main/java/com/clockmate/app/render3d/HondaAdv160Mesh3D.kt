package com.clockmate.app.render3d

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * Procedural 3D model of the **Honda ADV 160 — Quartz Brown Metallic** edition.
 *
 * Local coordinate convention (right-handed, 1 unit ≈ 1 meter):
 * - Ground contact at `Y = 0f` (bottom of front & rear dual-sport tires rest cleanly on `Y = 0f`).
 * - Forward direction along `+X` (headlight at `+X`, taillight at `-X`), overall length ~`1.95f`.
 * - Upward along `+Y`, height ~`1.28f` to the top of the tall raked adjustable windscreen.
 * - Lateral along `Z` (`+Z` = rider's right / exhaust side, `-Z` = rider's left / kickstand & CVT side),
 *   handlebar width ~`0.66f`.
 */
object HondaAdv160Mesh3D {

    // -------------------------------------------------------------------------
    // Authentic Honda ADV 160 — Quartz Brown Metallic Colorway & PBR Materials
    // -------------------------------------------------------------------------

    /** Deep warm metallic espresso / quartz bronze-brown main body fairings, nose beak & tail cowl. */
    val QUARTZ_BROWN_METALLIC = Material3D(
        baseColor = Color3.fromHex(0x5E4A3D),
        metallic = 0.68f,
        roughness = 0.28f
    )

    /** Warm satin quartz-bronze upper shoulder highlights & central tank-tunnel trim. */
    val QUARTZ_BROWN_ACCENT = Material3D(
        baseColor = Color3.fromHex(0x7A6252),
        metallic = 0.62f,
        roughness = 0.32f
    )

    /** Volcanic matte-black belly pan, floorboards, fenders, mudguard, exhaust silencer & bars. */
    val VOLCANIC_MATTE_BLACK = Material3D(
        baseColor = Color3.fromHex(0x1E2023),
        metallic = 0.12f,
        roughness = 0.72f
    )

    /** Unmistakable anodized Showa Gold twin rear piggyback sub-tank shock reservoirs. */
    val SHOWA_GOLD_SHOCK = Material3D(
        baseColor = Color3.fromHex(0xD9A83E),
        metallic = 0.85f,
        roughness = 0.22f
    )

    /** Sporty multi-spoke bronze-gunmetal alloy wheels. */
    val BRONZE_GUNMETAL_RIM = Material3D(
        baseColor = Color3.fromHex(0x6D5A44),
        metallic = 0.72f,
        roughness = 0.32f
    )

    /** Chunky dual-sport semi-knobby adventure tire rubber. */
    val TIRE_RUBBER = Material3D(
        baseColor = Color3.fromHex(0x17181A),
        metallic = 0.04f,
        roughness = 0.85f
    )

    /** Tall raked translucent adventure windscreen glass. */
    val ADV_WINDSCREEN_GLASS = Material3D(
        baseColor = Color3.fromHex(0xD8E2E8),
        metallic = 0.2f,
        roughness = 0.12f,
        alpha = 0.38f
    )

    /** Machined gunmetal forks, split rear grab rails, exhaust heat shield & handlebar risers. */
    val GUNMETAL_TRIM = Material3D(
        baseColor = Color3.fromHex(0x4A4E54),
        metallic = 0.65f,
        roughness = 0.35f
    )

    /** Sculpted two-tier stepped adventure seat leather. */
    val SEAT_LEATHER = Material3D(
        baseColor = Color3.fromHex(0x232426),
        metallic = 0.05f,
        roughness = 0.62f
    )

    /** Signature sharp dual-LED eyebrow DRLs & twin headlights (illuminated). */
    val DRL_WHITE_EMISSIVE = Material3D(
        baseColor = Color3.fromHex(0xFFFFFF),
        emissive = Color3.fromHex(0xFFF6E0),
        roughness = 0.1f
    )

    /** Sleek X-pattern LED taillight (illuminated). */
    val TAILLIGHT_RED_EMISSIVE = Material3D(
        baseColor = Color3.fromHex(0xE03024),
        emissive = Color3.fromHex(0xFF3A28),
        roughness = 0.2f
    )

    // Secondary authentic detail materials
    private val HEADLIGHT_OFF_LENS = Material3D(
        baseColor = Color3.fromHex(0xC6D0D6),
        metallic = 0.35f,
        roughness = 0.16f
    )
    private val TAILLIGHT_OFF_LENS = Material3D(
        baseColor = Color3.fromHex(0x6E1814),
        metallic = 0.24f,
        roughness = 0.24f
    )
    private val CHROME_STANCHION = Material3D(
        baseColor = Color3.fromHex(0xD2D9DF),
        metallic = 0.92f,
        roughness = 0.14f
    )
    private val BRAKE_DISC_STEEL = Material3D(
        baseColor = Color3.fromHex(0x9BA2A8),
        metallic = 0.86f,
        roughness = 0.26f
    )
    private val SHOCK_SPRING_BLACK = Material3D(
        baseColor = Color3.fromHex(0x16171A),
        metallic = 0.26f,
        roughness = 0.48f
    )
    private val GOLD_EMBLEM_BADGE = Material3D(
        baseColor = Color3.fromHex(0xD4AF5A),
        metallic = 0.88f,
        roughness = 0.24f
    )
    private val AMBER_INDICATOR = Material3D(
        baseColor = Color3.fromHex(0xE68A1E),
        metallic = 0.18f,
        roughness = 0.24f,
        emissive = Color3.fromHex(0x361802)
    )
    private val DASHBOARD_LCD = Material3D(
        baseColor = Color3.fromHex(0x142632),
        metallic = 0.15f,
        roughness = 0.20f,
        emissive = Color3.fromHex(0x215875)
    )
    private val LICENSE_PLATE = Material3D(
        baseColor = Color3.fromHex(0xEAE8E2),
        metallic = 0.08f,
        roughness = 0.46f
    )

    private val HEADLIGHT_BEAM_OUTER_COLOR = Color3.fromHex(0xFFF3D4)
    private val HEADLIGHT_BEAM_CORE_COLOR = Color3.fromHex(0xFFF9EA)
    private val TAILLIGHT_GLOW_COLOR = Color3.fromHex(0xFF3A28)

    // -------------------------------------------------------------------------
    // Exported Rider & Lighting Anchor Constants (0mm clipping alignment)
    // -------------------------------------------------------------------------

    /** Exact top center of the lower stepped rider seat cushion. */
    val RIDER_SEAT_LOCAL = Vec3(-0.14f, 0.79f, 0f)

    /** Left handlebar grip center (`-Z` side). */
    val LEFT_GRIP_LOCAL = Vec3(0.42f, 1.02f, -0.28f)

    /** Right handlebar grip center (`+Z` side). */
    val RIGHT_GRIP_LOCAL = Vec3(0.42f, 1.02f, 0.28f)

    /** Top height of the flat rider floorboard footwells. */
    const val FOOTBOARD_LOCAL_Y = 0.30f

    /** Emission origin for the twin LED headlights & volumetric road beam. */
    val HEADLIGHT_ORIGIN_LOCAL = Vec3(0.86f, 0.80f, 0f)

    // Wheel center geometry (14" front / 13" rear dual-sport adventure stance)
    private const val FRONT_WHEEL_X = 0.66f
    private const val FRONT_WHEEL_Y = 0.28f
    private const val REAR_WHEEL_X = -0.64f
    private const val REAR_WHEEL_Y = 0.26f

    // -------------------------------------------------------------------------
    // Public Render Entry Point
    // -------------------------------------------------------------------------

    /**
     * Renders the complete sculpted 3D **Honda ADV 160 Quartz Brown Metallic**.
     *
     * Opaque PBR components are rendered first, followed by the translucent raked adventure
     * windscreen, and finally the additive volumetric headlight/taillight glow via [unlitProgram].
     */
    fun draw(
        litProgram: StudioPbrLitProgram,
        unlitProgram: UnlitGlowProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        wheelSpinDeg: Float,
        suspensionBounceY: Float,
        kickstandDown: Boolean,
        headlightOn: Boolean,
        taillightOn: Boolean
    ) {
        val bounce = suspensionBounceY.coerceIn(-0.07f, 0.07f)

        // 1. Unsprung wheels, dual-sport tires, bronze-gunmetal spoke rims & petal brake discs
        drawWheelAssembly(
            litProgram = litProgram,
            meshes = meshes,
            rootMatrix = rootMatrix,
            centerX = FRONT_WHEEL_X,
            centerY = FRONT_WHEEL_Y,
            tireKey = "adv160_front_tire",
            rimKey = "adv160_front_rim",
            tireMajor = 0.205f,
            tireMinor = 0.075f,
            tireWidthScaleZ = 0.78f,
            rimMajor = 0.148f,
            spokeOuterRadius = 0.138f,
            wheelSpinDeg = wheelSpinDeg,
            brakeDiscOnRight = false,
            brakeDiscRadius = 0.112f
        )
        drawWheelAssembly(
            litProgram = litProgram,
            meshes = meshes,
            rootMatrix = rootMatrix,
            centerX = REAR_WHEEL_X,
            centerY = REAR_WHEEL_Y,
            tireKey = "adv160_rear_tire",
            rimKey = "adv160_rear_rim",
            tireMajor = 0.188f,
            tireMinor = 0.072f,
            tireWidthScaleZ = 0.98f,
            rimMajor = 0.134f,
            spokeOuterRadius = 0.124f,
            wheelSpinDeg = wheelSpinDeg,
            brakeDiscOnRight = true,
            brakeDiscRadius = 0.096f
        )

        // 2. Front telescopic forks, lower fender hugger, triple clamps & steering head
        drawFrontForksAndFender(litProgram, meshes, rootMatrix, bounce)

        // 3. Rear drivetrain: swingarm, CVT/airbox housing, Showa Gold twin shocks & upswept exhaust
        drawRearDrivetrainAndShowaShocks(litProgram, meshes, rootMatrix, bounce)
        drawUpsweptExhaust(litProgram, meshes, rootMatrix, bounce)

        // 4. Lower belly pan, floorboard footwells, step-through spine tunnel & lower side rockers
        drawChassisBellyAndFloorboard(litProgram, meshes, rootMatrix, bounce)

        // 5. Sculpted Quartz Brown Metallic front nose cowl, beak, dual-LED headlights & DRLs
        drawFrontNoseAndLighting(litProgram, meshes, rootMatrix, bounce, headlightOn)

        // 6. Angular Quartz Brown Metallic multi-plane side fairings, gold emblems & rear tail cowl
        drawBodyFairingsAndTailCowl(litProgram, meshes, rootMatrix, bounce)

        // 7. Two-tier stepped black seat, split gunmetal grab rails, X-taillight & rear mudguard
        drawSeatGrabRailsAndTail(litProgram, meshes, rootMatrix, bounce, taillightOn)

        // 8. Exposed wide adventure handlebars, risers, grips, levers, LCD cluster & stalk mirrors
        drawHandlebarsAndCockpit(litProgram, meshes, rootMatrix, bounce)

        // 9. Deployable left-side kickstand (deployed to Y = 0f when parked, tucked when riding)
        drawKickstand(litProgram, meshes, rootMatrix, bounce, kickstandDown)

        // 10. Translucent PBR tall raked adjustable adventure windscreen (drawn after opaques)
        drawWindscreen(litProgram, meshes, rootMatrix, bounce)

        // 11. Additive volumetric headlight beam cone & subtle light halos via unlitProgram
        if (headlightOn || taillightOn) {
            drawVolumetricLights(litProgram, unlitProgram, meshes, rootMatrix, bounce, headlightOn, taillightOn)
        }
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 1: Wheels, Tires, Multi-Spoke Bronze-Gunmetal Rims & Brakes
    // -------------------------------------------------------------------------

    private fun drawWheelAssembly(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        centerX: Float,
        centerY: Float,
        tireKey: String,
        rimKey: String,
        tireMajor: Float,
        tireMinor: Float,
        tireWidthScaleZ: Float,
        rimMajor: Float,
        spokeOuterRadius: Float,
        wheelSpinDeg: Float,
        brakeDiscOnRight: Boolean,
        brakeDiscRadius: Float
    ) {
        val tireMesh = meshes.getOrCreate(tireKey) {
            MeshPrimitives.torus(
                majorRadius = tireMajor,
                minorRadius = tireMinor,
                majorSegs = 28,
                minorSegs = 14
            )
        }
        val rimMesh = meshes.getOrCreate(rimKey) {
            MeshPrimitives.torus(
                majorRadius = rimMajor,
                minorRadius = 0.017f,
                majorSegs = 24,
                minorSegs = 10
            )
        }

        // Negative Z roll spins top of tire toward +X (rolling forward)
        val spinQuat = Quat.fromEuler(0f, 0f, -wheelSpinDeg)
        val wheelCenter = Vec3(centerX, centerY, 0f)
        val wheelSpinMatrix = Mat4Util.multiply(rootMatrix, Mat4Util.trs(wheelCenter, spinQuat))

        // Chunky dual-sport tire
        drawPart(
            litProgram = litProgram,
            mesh = tireMesh,
            parent = wheelSpinMatrix,
            pos = Vec3.ZERO,
            scale = Vec3(1f, 1f, tireWidthScaleZ),
            material = TIRE_RUBBER
        )

        // Bronze-gunmetal outer alloy rim hoop
        drawPart(
            litProgram = litProgram,
            mesh = rimMesh,
            parent = wheelSpinMatrix,
            pos = Vec3.ZERO,
            scale = Vec3(1f, 1f, 2.2f),
            material = BRONZE_GUNMETAL_RIM
        )

        // Central rotating hub cylinder (aligned along Z via pitch +90 deg)
        val alignZ = Quat.fromEuler(90f, 0f, 0f)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = wheelSpinMatrix,
            pos = Vec3.ZERO,
            rot = alignZ,
            scale = Vec3(0.088f, 0.095f, 0.088f),
            material = BRONZE_GUNMETAL_RIM
        )

        // 6 pairs of split Y-spokes (authentic ADV 160 sporty alloy wheel geometry)
        val hubRadius = 0.032f
        for (i in 0 until 6) {
            val baseDeg = i * 60f
            val hubRad = Math.toRadians(baseDeg.toDouble())
            val hubPt = Vec3(
                (cos(hubRad) * hubRadius).toFloat(),
                (sin(hubRad) * hubRadius).toFloat(),
                0f
            )
            for (fanSign in -1..1 step 2) {
                val rimRad = Math.toRadians((baseDeg + fanSign * 11.5f).toDouble())
                val rimPt = Vec3(
                    (cos(rimRad) * spokeOuterRadius).toFloat(),
                    (sin(rimRad) * spokeOuterRadius).toFloat(),
                    0f
                )
                drawSegmentBox(
                    litProgram = litProgram,
                    mesh = meshes.unitBeveledBox,
                    parent = wheelSpinMatrix,
                    p0 = hubPt,
                    p1 = rimPt,
                    widthX = 0.014f,
                    widthZ = 0.022f,
                    material = BRONZE_GUNMETAL_RIM
                )
            }
        }

        // Steel wavy brake rotor (left on front wheel, right on rear wheel)
        val discZ = if (brakeDiscOnRight) 0.062f else -0.056f
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = wheelSpinMatrix,
            pos = Vec3(0f, 0f, discZ),
            rot = alignZ,
            scale = Vec3(brakeDiscRadius * 2f, 0.008f, brakeDiscRadius * 2f),
            material = BRAKE_DISC_STEEL
        )
        // Dark inner brake carrier hat
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = wheelSpinMatrix,
            pos = Vec3(0f, 0f, discZ + (if (brakeDiscOnRight) 0.005f else -0.005f)),
            rot = alignZ,
            scale = Vec3(brakeDiscRadius * 1.12f, 0.007f, brakeDiscRadius * 1.12f),
            material = VOLCANIC_MATTE_BLACK
        )

        // Non-rotating axle shaft & brake caliper
        val axleWidth = if (brakeDiscOnRight) 0.22f else 0.19f
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = rootMatrix,
            pos = wheelCenter,
            rot = alignZ,
            scale = Vec3(0.026f, axleWidth, 0.026f),
            material = GUNMETAL_TRIM
        )
        val caliperX = if (brakeDiscOnRight) centerX + 0.055f else centerX - 0.075f
        val caliperY = if (brakeDiscOnRight) centerY + 0.075f else centerY - 0.025f
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(caliperX, caliperY, discZ),
            rot = Quat.fromEuler(0f, 0f, 22f),
            scale = Vec3(0.068f, 0.044f, 0.036f),
            material = GUNMETAL_TRIM
        )
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 2: Front Telescopic Forks, Lower Fender & Triple Clamps
    // -------------------------------------------------------------------------

    private fun drawFrontForksAndFender(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float
    ) {
        val forkOffsetZ = 0.090f
        for (side in -1..1 step 2) {
            val z = side * forkOffsetZ
            val axlePt = Vec3(FRONT_WHEEL_X, FRONT_WHEEL_Y, z)
            val sliderTop = Vec3(0.555f, 0.545f, z)
            val stanchionTop = Vec3(0.435f, 0.865f + bounce, z)

            // Unsprung lower gunmetal telescopic fork slider
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = axlePt,
                p1 = sliderTop,
                radius = 0.023f,
                material = GUNMETAL_TRIM
            )
            // Fork dust-seal collar
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = Vec3(0.562f, 0.525f, z),
                p1 = Vec3(0.548f, 0.560f, z),
                radius = 0.026f,
                material = VOLCANIC_MATTE_BLACK
            )
            // Upper polished chrome fork stanchion telescoping into lower slider
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = Vec3(0.575f, 0.495f, z),
                p1 = stanchionTop,
                radius = 0.016f,
                material = CHROME_STANCHION
            )
        }

        // Lower & upper triple clamps + steering stem (sprung with bounce)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.485f, 0.725f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, 23f),
            scale = Vec3(0.068f, 0.032f, 0.220f),
            material = GUNMETAL_TRIM
        )
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.435f, 0.860f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, 23f),
            scale = Vec3(0.072f, 0.030f, 0.224f),
            material = GUNMETAL_TRIM
        )
        drawSegmentCylinder(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = rootMatrix,
            p0 = Vec3(0.495f, 0.690f + bounce, 0f),
            p1 = Vec3(0.430f, 0.875f + bounce, 0f),
            radius = 0.024f,
            material = VOLCANIC_MATTE_BLACK
        )

        // Unsprung curved Volcanic Matte Black front mudguard hugging the front tire
        // Crown segment directly above front tire
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.655f, 0.585f, 0f),
            rot = Quat.fromEuler(0f, 0f, -6f),
            scale = Vec3(0.240f, 0.024f, 0.148f),
            material = VOLCANIC_MATTE_BLACK
        )
        // Front aerodynamic tip
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.790f, 0.558f, 0f),
            rot = Quat.fromEuler(0f, 0f, -24f),
            scale = Vec3(0.120f, 0.022f, 0.132f),
            material = VOLCANIC_MATTE_BLACK
        )
        // Rear splash skirt curving behind upper front wheel
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.515f, 0.525f, 0f),
            rot = Quat.fromEuler(0f, 0f, 34f),
            scale = Vec3(0.165f, 0.024f, 0.148f),
            material = VOLCANIC_MATTE_BLACK
        )
        // Side fork guard wings on mudguard
        for (side in -1..1 step 2) {
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.595f, 0.515f, side * 0.082f),
                rot = Quat.fromEuler(0f, 0f, 22f),
                scale = Vec3(0.082f, 0.115f, 0.018f),
                material = VOLCANIC_MATTE_BLACK
            )
        }
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 3: Rear Swingarm, CVT Case & Anodized Showa Gold Twin Shocks
    // -------------------------------------------------------------------------

    private fun drawRearDrivetrainAndShowaShocks(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float
    ) {
        // Right-side cast gunmetal rear swingarm (+Z side)
        drawSegmentBox(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            p0 = Vec3(-0.22f, 0.275f, 0.122f),
            p1 = Vec3(REAR_WHEEL_X, REAR_WHEEL_Y, 0.115f),
            widthX = 0.058f,
            widthZ = 0.032f,
            material = GUNMETAL_TRIM
        )

        // Left-side CVT transmission casing (-Z side) + air filter box above
        drawSegmentBox(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            p0 = Vec3(-0.18f, 0.285f, -0.132f),
            p1 = Vec3(REAR_WHEEL_X, REAR_WHEEL_Y, -0.125f),
            widthX = 0.115f,
            widthZ = 0.068f,
            material = VOLCANIC_MATTE_BLACK
        )
        // CVT belt drive front pulley bulge & gunmetal eSP+ accent badge
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = rootMatrix,
            pos = Vec3(-0.25f, 0.285f, -0.155f),
            rot = Quat.fromEuler(90f, 0f, 0f),
            scale = Vec3(0.140f, 0.042f, 0.140f),
            material = GUNMETAL_TRIM
        )
        // Sculpted black airbox mounted cleanly above CVT case
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.43f, 0.435f + bounce * 0.4f, -0.155f),
            rot = Quat.fromEuler(0f, 0f, -12f),
            scale = Vec3(0.32f, 0.115f, 0.095f),
            material = VOLCANIC_MATTE_BLACK
        )
        // Rear inner tire hugger guarding under-seat bay
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.54f, 0.520f + bounce * 0.35f, 0f),
            rot = Quat.fromEuler(0f, 0f, 22f),
            scale = Vec3(0.26f, 0.022f, 0.175f),
            material = VOLCANIC_MATTE_BLACK
        )

        // Unmistakable Left & Right Anodized Showa Gold Twin Rear Piggyback Sub-Tank Shocks
        for (side in -1..1 step 2) {
            val shockZ = side * 0.168f
            val lowerMount = Vec3(-0.605f, 0.305f, shockZ)
            val upperMount = Vec3(-0.465f, 0.655f + bounce, shockZ)
            val axisDir = (upperMount - lowerMount).normalized()
            val shockRot = rotationFromUpTo(axisDir)

            // Chrome central damper rod
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = lowerMount,
                p1 = upperMount,
                radius = 0.011f,
                material = CHROME_STANCHION
            )

            // Anodized Showa Gold upper spring collar & mount cap
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = lowerMount.lerp(upperMount, 0.80f),
                p1 = upperMount,
                radius = 0.028f,
                material = SHOWA_GOLD_SHOCK
            )

            // Anodized Showa Gold lower clevis & preload base collar
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = lowerMount,
                p1 = lowerMount.lerp(upperMount, 0.18f),
                radius = 0.025f,
                material = SHOWA_GOLD_SHOCK
            )

            // Progressive coiled black shock spring rings (7 stacked coils)
            val coilCount = 7
            for (c in 0 until coilCount) {
                val frac = 0.22f + (c.toFloat() / (coilCount - 1).toFloat()) * 0.54f
                val coilPos = lowerMount.lerp(upperMount, frac)
                drawPart(
                    litProgram = litProgram,
                    mesh = meshes.unitCylinder,
                    parent = rootMatrix,
                    pos = coilPos,
                    rot = shockRot,
                    scale = Vec3(0.064f, 0.016f, 0.064f),
                    material = SHOCK_SPRING_BLACK
                )
            }

            // Iconic Anodized Showa Gold Piggyback Sub-Tank Reservoir Canister (rear-parallel)
            val reservoirOffset = Vec3(-0.058f, -0.012f, side * 0.012f)
            val resBottom = lowerMount.lerp(upperMount, 0.10f) + reservoirOffset
            val resTop = lowerMount.lerp(upperMount, 0.56f) + reservoirOffset
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = resBottom,
                p1 = resTop,
                radius = 0.028f,
                material = SHOWA_GOLD_SHOCK
            )
            // Matte-black top & bottom reservoir end-caps
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                pos = resTop,
                rot = shockRot,
                scale = Vec3(0.058f, 0.012f, 0.058f),
                material = VOLCANIC_MATTE_BLACK
            )
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                pos = resBottom,
                rot = shockRot,
                scale = Vec3(0.058f, 0.012f, 0.058f),
                material = VOLCANIC_MATTE_BLACK
            )
            // Gold anodized bridge manifold linking piggyback reservoir to lower shock clevis
            drawSegmentBox(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                p0 = lowerMount.lerp(upperMount, 0.16f),
                p1 = resBottom.lerp(resTop, 0.24f),
                widthX = 0.028f,
                widthZ = 0.024f,
                material = SHOWA_GOLD_SHOCK
            )
        }
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 4: Upswept Matte-Black Exhaust Muffler + Gunmetal Heat Shield
    // -------------------------------------------------------------------------

    private fun drawUpsweptExhaust(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float
    ) {
        val tipMesh = meshes.getOrCreate("adv160_exhaust_tip") {
            MeshPrimitives.cylinder(
                radiusTop = 0.036f,
                radiusBottom = 0.056f,
                height = 1.0f,
                sectors = 16
            )
        }

        val exhaustYShift = bounce * 0.25f

        // Curved exhaust header pipe from engine belly out to right-side muffler inlet
        drawSegmentCylinder(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = rootMatrix,
            p0 = Vec3(-0.08f, 0.215f + exhaustYShift, 0.090f),
            p1 = Vec3(-0.27f, 0.275f + exhaustYShift, 0.195f),
            radius = 0.021f,
            material = GUNMETAL_TRIM
        )

        // Chunky upswept matte-black adventure silencer canister (+Z side)
        val mufflerStart = Vec3(-0.26f, 0.275f + exhaustYShift, 0.212f)
        val mufflerEnd = Vec3(-0.71f, 0.475f + exhaustYShift, 0.220f)
        val mufflerDir = (mufflerEnd - mufflerStart).normalized()
        val mufflerRot = rotationFromUpTo(mufflerDir)
        val mufflerMid = mufflerStart.lerp(mufflerEnd, 0.5f)
        val mufflerLen = (mufflerEnd - mufflerStart).length()

        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = mufflerMid,
            rot = mufflerRot,
            scale = Vec3(0.118f, mufflerLen, 0.088f),
            material = VOLCANIC_MATTE_BLACK
        )

        // Sculpted gunmetal heat shield layered cleanly outboard (zero Z-fighting)
        val shieldPos = mufflerStart.lerp(mufflerEnd, 0.48f) + Vec3(0f, 0.004f, 0.050f)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = shieldPos,
            rot = mufflerRot,
            scale = Vec3(0.096f, mufflerLen * 0.72f, 0.016f),
            material = GUNMETAL_TRIM
        )

        // Tapered adventure muffler end-cap cone + metallic exhaust outlet ring
        val endCapCenter = mufflerEnd + mufflerDir * 0.048f
        drawPart(
            litProgram = litProgram,
            mesh = tipMesh,
            parent = rootMatrix,
            pos = endCapCenter,
            rot = mufflerRot,
            scale = Vec3(1.05f, 0.105f, 0.82f),
            material = VOLCANIC_MATTE_BLACK
        )
        val outletCenter = mufflerEnd + mufflerDir * 0.095f
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = rootMatrix,
            pos = outletCenter,
            rot = mufflerRot,
            scale = Vec3(0.042f, 0.032f, 0.042f),
            material = GUNMETAL_TRIM
        )
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 5: Belly Pan, Floorboard Footwells & Step-Through Spine Tunnel
    // -------------------------------------------------------------------------

    private fun drawChassisBellyAndFloorboard(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float
    ) {
        // Protective matte-black underside belly pan / skid plate
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.06f, 0.225f + bounce, 0f),
            scale = Vec3(0.84f, 0.080f, 0.34f),
            material = VOLCANIC_MATTE_BLACK
        )
        // Front sloped skid guard sweeping up behind front wheel
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.475f, 0.345f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, 54f),
            scale = Vec3(0.28f, 0.065f, 0.28f),
            material = VOLCANIC_MATTE_BLACK
        )

        // Left & right flat rider floorboard footwells (top surface strictly at FOOTBOARD_LOCAL_Y = 0.30f)
        for (side in -1..1 step 2) {
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.08f, FOOTBOARD_LOCAL_Y - 0.025f + bounce, side * 0.145f),
                scale = Vec3(0.56f, 0.050f, 0.155f),
                material = VOLCANIC_MATTE_BLACK
            )
            // Forward-angled highway footrest ramps (signature ADV 160 comfort feature)
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.405f, 0.385f + bounce, side * 0.145f),
                rot = Quat.fromEuler(0f, 0f, 44f),
                scale = Vec3(0.22f, 0.042f, 0.145f),
                material = VOLCANIC_MATTE_BLACK
            )
            // Quartz Brown Metallic lower side rocker skirt framing outer floorboard edge
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.09f, 0.285f + bounce, side * 0.222f),
                rot = Quat.fromEuler(0f, 0f, 4f),
                scale = Vec3(0.64f, 0.072f, 0.032f),
                material = QUARTZ_BROWN_METALLIC
            )
            // Folded rear passenger pillion footpeg
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(-0.24f, 0.345f + bounce, side * 0.215f),
                rot = Quat.fromEuler(0f, 0f, 12f),
                scale = Vec3(0.11f, 0.026f, 0.028f),
                material = GUNMETAL_TRIM
            )
        }

        // Central step-through spine / fuel tank tunnel
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.225f, 0.445f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -10f),
            scale = Vec3(0.46f, 0.270f, 0.165f),
            material = VOLCANIC_MATTE_BLACK
        )
        // Upper sculpted Quartz Brown Accent spine ridge & fuel filler cap
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.230f, 0.585f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -11f),
            scale = Vec3(0.41f, 0.055f, 0.145f),
            material = QUARTZ_BROWN_ACCENT
        )
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = rootMatrix,
            pos = Vec3(0.255f, 0.618f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -11f),
            scale = Vec3(0.072f, 0.014f, 0.072f),
            material = GUNMETAL_TRIM
        )
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 6: Quartz Brown Metallic Front Nose Cowl, Beak & Dual LEDs
    // -------------------------------------------------------------------------

    private fun drawFrontNoseAndLighting(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float,
        headlightOn: Boolean
    ) {
        // Inner dark leg-shield structural column behind front fairing
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.515f, 0.675f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, 22f),
            scale = Vec3(0.24f, 0.44f, 0.29f),
            material = VOLCANIC_MATTE_BLACK
        )

        // Central sloped Quartz Brown Metallic front nose cowl shield
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.685f, 0.840f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, 28f),
            scale = Vec3(0.25f, 0.24f, 0.30f),
            material = QUARTZ_BROWN_METALLIC
        )

        // Forward-jutting adventure upper beak ridge (Quartz Brown Metallic + Matte Black under-lip)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.805f, 0.715f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -18f),
            scale = Vec3(0.23f, 0.052f, 0.22f),
            material = QUARTZ_BROWN_METALLIC
        )
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.775f, 0.665f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -14f),
            scale = Vec3(0.22f, 0.048f, 0.24f),
            material = VOLCANIC_MATTE_BLACK
        )

        // Recessed volcanic matte-black headlight surround grille (high contrast for dual LEDs)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.775f, 0.780f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, 18f),
            scale = Vec3(0.11f, 0.145f, 0.285f),
            material = VOLCANIC_MATTE_BLACK
        )

        // Left & right sculpted angular Quartz Brown Metallic front cheek fairings & accent shoulders
        for (side in -1..1 step 2) {
            // Main forward-swept Quartz Brown Metallic adventure side cowl
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.625f, 0.750f + bounce, side * 0.172f),
                rot = Quat.fromEuler(0f, -side * 16f, 20f),
                scale = Vec3(0.37f, 0.22f, 0.068f),
                material = QUARTZ_BROWN_METALLIC
            )
            // Lower front side winglet fairing sweeping down toward footboard
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.510f, 0.565f + bounce, side * 0.180f),
                rot = Quat.fromEuler(0f, -side * 10f, 26f),
                scale = Vec3(0.24f, 0.27f, 0.056f),
                material = QUARTZ_BROWN_METALLIC
            )
            // Upper faceted Quartz Brown Accent shoulder highlight ridge
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.575f, 0.865f + bounce, side * 0.182f),
                rot = Quat.fromEuler(0f, -side * 18f, 24f),
                scale = Vec3(0.28f, 0.082f, 0.048f),
                material = QUARTZ_BROWN_ACCENT
            )
            // Compact amber front turn-signal accent tucked along upper fairing corner
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.715f, 0.848f + bounce, side * 0.178f),
                rot = Quat.fromEuler(0f, -side * 24f, 22f),
                scale = Vec3(0.068f, 0.022f, 0.024f),
                material = AMBER_INDICATOR
            )
        }

        // Signature Honda ADV 160 Sharp Dual-LED Headlights & Angled Eyebrow DRLs
        val ledMat = if (headlightOn) DRL_WHITE_EMISSIVE else HEADLIGHT_OFF_LENS
        for (side in -1..1 step 2) {
            // Twin main LED headlight projector lenses
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.832f, 0.772f + bounce, side * 0.082f),
                rot = Quat.fromEuler(0f, -side * 22f, 16f),
                scale = Vec3(0.042f, 0.062f, 0.105f),
                material = ledMat
            )
            // Sharp aggressive slanted upper LED eyebrow DRL strip
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.818f, 0.824f + bounce, side * 0.102f),
                rot = Quat.fromEuler(side * 14f, -side * 26f, 22f),
                scale = Vec3(0.036f, 0.020f, 0.128f),
                material = ledMat
            )
        }
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 7: Angular Quartz Brown Metallic Side Fairings & Tail Cowl
    // -------------------------------------------------------------------------

    private fun drawBodyFairingsAndTailCowl(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float
    ) {
        // Solid matte-black under-seat structural body tub (eliminates any hollow gaps)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.31f, 0.575f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -10f),
            scale = Vec3(0.76f, 0.27f, 0.285f),
            material = VOLCANIC_MATTE_BLACK
        )

        // Left & right angular multi-plane Quartz Brown Metallic rear side fairings
        for (side in -1..1 step 2) {
            // Primary swept-up Quartz Brown Metallic side boomerang body panel
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(-0.34f, 0.655f + bounce, side * 0.158f),
                rot = Quat.fromEuler(0f, side * 6f, -15f),
                scale = Vec3(0.74f, 0.205f, 0.068f),
                material = QUARTZ_BROWN_METALLIC
            )

            // Forward lower-mid boomerang transition fairing connecting toward floorboard
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(-0.04f, 0.525f + bounce, side * 0.165f),
                rot = Quat.fromEuler(0f, -side * 8f, -32f),
                scale = Vec3(0.32f, 0.165f, 0.062f),
                material = QUARTZ_BROWN_METALLIC
            )

            // Upper faceted Quartz Brown Accent shoulder highlight strake catching PBR rim light
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(-0.30f, 0.728f + bounce, side * 0.174f),
                rot = Quat.fromEuler(0f, side * 5f, -14f),
                scale = Vec3(0.56f, 0.072f, 0.042f),
                material = QUARTZ_BROWN_ACCENT
            )

            // Signature 3D metallic gold "ADV160" side emblem badge on Quartz Brown Metallic panel
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(-0.29f, 0.688f + bounce, side * 0.197f),
                rot = Quat.fromEuler(0f, side * 5f, -15f),
                scale = Vec3(0.145f, 0.022f, 0.008f),
                material = GOLD_EMBLEM_BADGE
            )
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(-0.405f, 0.716f + bounce, side * 0.196f),
                rot = Quat.fromEuler(0f, side * 5f, -15f),
                scale = Vec3(0.052f, 0.014f, 0.008f),
                material = GOLD_EMBLEM_BADGE
            )
        }

        // Tapered Quartz Brown Metallic rear tail cowl cap wrapping cleanly behind passenger seat
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.69f, 0.775f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -14f),
            scale = Vec3(0.24f, 0.135f, 0.245f),
            material = QUARTZ_BROWN_METALLIC
        )
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 8: Two-Tier Stepped Seat, Grab Rails, X-Taillight & Mudguard
    // -------------------------------------------------------------------------

    private fun drawSeatGrabRailsAndTail(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float,
        taillightOn: Boolean
    ) {
        // Lower stepped rider seat cushion (top strictly at RIDER_SEAT_LOCAL.y = 0.79f)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(RIDER_SEAT_LOCAL.x, RIDER_SEAT_LOCAL.y - 0.045f + bounce, 0f),
            scale = Vec3(0.42f, 0.090f, 0.295f),
            material = SEAT_LEATHER
        )
        // Tapered front seat nose blending smoothly into central spine tunnel
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(0.075f, 0.705f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -34f),
            scale = Vec3(0.14f, 0.080f, 0.215f),
            material = SEAT_LEATHER
        )
        // Stepped lumbar bolster separating rider and passenger tiers
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.360f, 0.805f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -26f),
            scale = Vec3(0.115f, 0.105f, 0.275f),
            material = SEAT_LEATHER
        )
        // Elevated rear passenger (pillion) seat tier
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.545f, 0.835f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -4f),
            scale = Vec3(0.35f, 0.084f, 0.260f),
            material = SEAT_LEATHER
        )

        // Gunmetal split rear passenger grab rails (signature ADV 160 twin split horns)
        for (side in -1..1 step 2) {
            val railZ = side * 0.165f
            val frontPt = Vec3(-0.415f, 0.825f + bounce, railZ)
            val midPt = Vec3(-0.625f, 0.855f + bounce, railZ)
            val rearTip = Vec3(-0.775f, 0.875f + bounce, side * 0.125f)

            drawSegmentBox(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                p0 = frontPt,
                p1 = midPt,
                widthX = 0.028f,
                widthZ = 0.026f,
                material = GUNMETAL_TRIM
            )
            drawSegmentBox(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                p0 = midPt,
                p1 = rearTip,
                widthX = 0.026f,
                widthZ = 0.024f,
                material = GUNMETAL_TRIM
            )
            // Front & rear mounting stanchions tucked solidly into tail cowl
            drawSegmentBox(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                p0 = Vec3(-0.415f, 0.760f + bounce, side * 0.145f),
                p1 = frontPt,
                widthX = 0.026f,
                widthZ = 0.022f,
                material = GUNMETAL_TRIM
            )
            drawSegmentBox(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                p0 = Vec3(-0.625f, 0.785f + bounce, side * 0.135f),
                p1 = midPt,
                widthX = 0.026f,
                widthZ = 0.022f,
                material = GUNMETAL_TRIM
            )
        }

        // Sleek X-Pattern LED Taillight housing & crossed glowing red LED bars
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.798f, 0.775f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -12f),
            scale = Vec3(0.044f, 0.088f, 0.195f),
            material = VOLCANIC_MATTE_BLACK
        )
        val tailMat = if (taillightOn) TAILLIGHT_RED_EMISSIVE else TAILLIGHT_OFF_LENS
        // First diagonal bar of X-pattern
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.822f, 0.775f + bounce, 0f),
            rot = Quat.fromEuler(30f, 0f, -12f),
            scale = Vec3(0.014f, 0.020f, 0.168f),
            material = tailMat
        )
        // Second diagonal bar of X-pattern (offset 4mm in X so zero Z-fighting)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.826f, 0.775f + bounce, 0f),
            rot = Quat.fromEuler(-30f, 0f, -12f),
            scale = Vec3(0.014f, 0.020f, 0.168f),
            material = tailMat
        )
        // Central brake LED core
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.820f, 0.775f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, -12f),
            scale = Vec3(0.016f, 0.036f, 0.056f),
            material = tailMat
        )

        // Rear swept-back license plate mudguard stalk, rear turn signals & license plate
        drawSegmentBox(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            p0 = Vec3(-0.695f, 0.690f + bounce, 0f),
            p1 = Vec3(-0.915f, 0.455f + bounce, 0f),
            widthX = 0.028f,
            widthZ = 0.115f,
            material = VOLCANIC_MATTE_BLACK
        )
        // Rear license plate mounted cleanly on mudguard face
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.885f, 0.515f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, 44f),
            scale = Vec3(0.010f, 0.105f, 0.138f),
            material = LICENSE_PLATE
        )
        // Small red rear reflector under plate
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = Vec3(-0.925f, 0.455f + bounce, 0f),
            rot = Quat.fromEuler(0f, 0f, 44f),
            scale = Vec3(0.012f, 0.022f, 0.068f),
            material = TAILLIGHT_RED_EMISSIVE
        )
        // Compact rear amber turn-signal stalks
        for (side in -1..1 step 2) {
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(-0.830f, 0.585f + bounce, side * 0.095f),
                scale = Vec3(0.028f, 0.022f, 0.052f),
                material = VOLCANIC_MATTE_BLACK
            )
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(-0.842f, 0.585f + bounce, side * 0.108f),
                scale = Vec3(0.014f, 0.018f, 0.032f),
                material = AMBER_INDICATOR
            )
        }
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 9: Exposed Wide Handlebars, Risers, Grips, LCD & Stalk Mirrors
    // -------------------------------------------------------------------------

    private fun drawHandlebarsAndCockpit(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float
    ) {
        val leftGrip = Vec3(LEFT_GRIP_LOCAL.x, LEFT_GRIP_LOCAL.y + bounce, LEFT_GRIP_LOCAL.z)
        val rightGrip = Vec3(RIGHT_GRIP_LOCAL.x, RIGHT_GRIP_LOCAL.y + bounce, RIGHT_GRIP_LOCAL.z)
        val barCenterLeft = Vec3(0.455f, 1.000f + bounce, -0.105f)
        val barCenterRight = Vec3(0.455f, 1.000f + bounce, 0.105f)

        // Twin machined gunmetal handlebar risers from upper triple clamp to tapered bar
        for (side in -1..1 step 2) {
            val z = side * 0.052f
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = Vec3(0.440f, 0.870f + bounce, z),
                p1 = Vec3(0.455f, 0.995f + bounce, z),
                radius = 0.017f,
                material = GUNMETAL_TRIM
            )
            // Top bar-clamp cap
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.455f, 1.012f + bounce, z),
                scale = Vec3(0.044f, 0.022f, 0.030f),
                material = GUNMETAL_TRIM
            )
        }

        // Exposed tapered matte-black adventure handlebar (center bridge + swept wings)
        drawSegmentCylinder(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = rootMatrix,
            p0 = barCenterLeft,
            p1 = barCenterRight,
            radius = 0.015f,
            material = VOLCANIC_MATTE_BLACK
        )
        drawSegmentCylinder(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = rootMatrix,
            p0 = barCenterLeft,
            p1 = leftGrip + Vec3(-0.008f, 0.004f, -0.048f),
            radius = 0.013f,
            material = VOLCANIC_MATTE_BLACK
        )
        drawSegmentCylinder(
            litProgram = litProgram,
            mesh = meshes.unitCylinder,
            parent = rootMatrix,
            p0 = barCenterRight,
            p1 = rightGrip + Vec3(-0.008f, 0.004f, 0.048f),
            radius = 0.013f,
            material = VOLCANIC_MATTE_BLACK
        )

        // Left & right textured rubber grips centered EXACTLY at LEFT_GRIP_LOCAL / RIGHT_GRIP_LOCAL
        for (side in -1..1 step 2) {
            val gripCenter = if (side < 0) leftGrip else rightGrip
            val innerEnd = gripCenter + Vec3(0.008f, -0.004f, -side * 0.055f)
            val outerEnd = gripCenter + Vec3(-0.008f, 0.004f, side * 0.055f)

            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = innerEnd,
                p1 = outerEnd,
                radius = 0.018f,
                material = SEAT_LEATHER
            )
            // Gunmetal bar-end weights (total handlebar width ~0.66f)
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = outerEnd,
                p1 = outerEnd + Vec3(-0.003f, 0.002f, side * 0.022f),
                radius = 0.016f,
                material = GUNMETAL_TRIM
            )
            // Switchgear cube + forward brake lever
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = gripCenter + Vec3(0.014f, -0.006f, -side * 0.072f),
                scale = Vec3(0.046f, 0.046f, 0.044f),
                material = VOLCANIC_MATTE_BLACK
            )
            drawSegmentBox(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                p0 = gripCenter + Vec3(0.040f, -0.006f, -side * 0.056f),
                p1 = gripCenter + Vec3(0.052f, -0.008f, side * 0.036f),
                widthX = 0.010f,
                widthZ = 0.014f,
                material = GUNMETAL_TRIM
            )

            // Dual stalk adventure mirrors rising cleanly above the handlebars
            val stalkBase = Vec3(0.445f, 1.025f + bounce, side * 0.175f)
            val stalkElbow = Vec3(0.460f, 1.125f + bounce, side * 0.215f)
            val mirrorCenter = Vec3(0.468f, 1.178f + bounce, side * 0.285f)

            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = stalkBase,
                p1 = stalkElbow,
                radius = 0.0065f,
                material = VOLCANIC_MATTE_BLACK
            )
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = stalkElbow,
                p1 = mirrorCenter,
                radius = 0.0060f,
                material = VOLCANIC_MATTE_BLACK
            )
            // Angular adventure mirror shell + reflective chrome mirror glass facing rider (-X)
            val mirrorRot = Quat.fromEuler(0f, -side * 18f, 8f)
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = mirrorCenter,
                rot = mirrorRot,
                scale = Vec3(0.024f, 0.068f, 0.112f),
                material = VOLCANIC_MATTE_BLACK
            )
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = mirrorCenter + Vec3(-0.012f, 0f, 0f),
                rot = mirrorRot,
                scale = Vec3(0.006f, 0.056f, 0.098f),
                material = CHROME_STANCHION
            )
        }

        // Negative-LCD digital adventure instrument cluster tucked behind windscreen
        val dashPos = Vec3(0.545f, 0.960f + bounce, 0f)
        val dashRot = Quat.fromEuler(0f, 0f, 34f)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = dashPos,
            rot = dashRot,
            scale = Vec3(0.036f, 0.095f, 0.158f),
            material = VOLCANIC_MATTE_BLACK
        )
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = dashPos + Vec3(-0.016f, 0.008f, 0f),
            rot = dashRot,
            scale = Vec3(0.008f, 0.072f, 0.132f),
            material = DASHBOARD_LCD
        )
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 10: Deployable Side Kickstand (Left -Z Side)
    // -------------------------------------------------------------------------

    private fun drawKickstand(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float,
        kickstandDown: Boolean
    ) {
        val pivot = Vec3(-0.14f, 0.215f + bounce, -0.158f)
        // Frame-welded pivot lug
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = pivot,
            scale = Vec3(0.044f, 0.032f, 0.034f),
            material = GUNMETAL_TRIM
        )

        if (kickstandDown) {
            // Deployed kickstand angling cleanly down & left to rest flat on Y = 0f
            val footTip = Vec3(-0.235f, 0.014f, -0.295f)
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = pivot,
                p1 = footTip,
                radius = 0.011f,
                material = VOLCANIC_MATTE_BLACK
            )
            // Small kick-spur toe tab midway down the leg
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = pivot.lerp(footTip, 0.62f),
                p1 = pivot.lerp(footTip, 0.62f) + Vec3(-0.025f, 0.008f, -0.048f),
                radius = 0.0065f,
                material = VOLCANIC_MATTE_BLACK
            )
            // Flat ground contact footpad resting cleanly at Y = 0f (bottom at Y = 0.002f)
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(-0.238f, 0.008f, -0.298f),
                rot = Quat.fromEuler(0f, 18f, 0f),
                scale = Vec3(0.056f, 0.012f, 0.044f),
                material = VOLCANIC_MATTE_BLACK
            )
        } else {
            // Retracted kickstand tucked horizontally along lower-left frame rail
            val retractedTip = Vec3(-0.385f, 0.205f + bounce, -0.172f)
            drawSegmentCylinder(
                litProgram = litProgram,
                mesh = meshes.unitCylinder,
                parent = rootMatrix,
                p0 = pivot,
                p1 = retractedTip,
                radius = 0.010f,
                material = VOLCANIC_MATTE_BLACK
            )
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = retractedTip,
                scale = Vec3(0.036f, 0.022f, 0.028f),
                material = VOLCANIC_MATTE_BLACK
            )
        }
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 11: Tall Raked Adjustable Adventure Windscreen (Translucent)
    // -------------------------------------------------------------------------

    private fun drawWindscreen(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float
    ) {
        // Opaque gunmetal two-stage adjustable windscreen slider rails behind the glass
        for (side in -1..1 step 2) {
            drawSegmentBox(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                p0 = Vec3(0.675f, 0.895f + bounce, side * 0.092f),
                p1 = Vec3(0.585f, 1.075f + bounce, side * 0.092f),
                widthX = 0.018f,
                widthZ = 0.018f,
                material = GUNMETAL_TRIM
            )
        }

        // Translucent tall raked adventure windscreen (top reaches ~1.28f)
        val screenPos = Vec3(0.588f, 1.095f + bounce, 0f)
        val screenRot = Quat.fromEuler(0f, 0f, 27f)
        drawPart(
            litProgram = litProgram,
            mesh = meshes.unitBeveledBox,
            parent = rootMatrix,
            pos = screenPos,
            rot = screenRot,
            scale = Vec3(0.014f, 0.415f, 0.275f),
            material = ADV_WINDSCREEN_GLASS
        )
        // Gently curved side aerodynamic wing edges on windscreen
        for (side in -1..1 step 2) {
            drawPart(
                litProgram = litProgram,
                mesh = meshes.unitBeveledBox,
                parent = rootMatrix,
                pos = Vec3(0.576f, 1.080f + bounce, side * 0.148f),
                rot = Quat.fromEuler(0f, -side * 24f, 27f),
                scale = Vec3(0.012f, 0.360f, 0.058f),
                material = ADV_WINDSCREEN_GLASS
            )
        }
    }

    // -------------------------------------------------------------------------
    // Sub-Assembly 12: Volumetric Warm-White Headlight Cone & Light Halos
    // -------------------------------------------------------------------------

    private fun drawVolumetricLights(
        litProgram: StudioPbrLitProgram,
        unlitProgram: UnlitGlowProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        bounce: Float,
        headlightOn: Boolean,
        taillightOn: Boolean
    ) {
        unlitProgram.bind(litProgram.boundViewProj)

        if (headlightOn) {
            val coneMesh = meshes.getOrCreate("adv160_headlight_cone") {
                buildOpenVolumetricConeMesh(
                    radiusTop = 0.055f,
                    radiusBottom = 0.62f,
                    height = 1.0f,
                    sectors = 22
                )
            }

            // Narrow tip (+Y of cone) starts at HEADLIGHT_ORIGIN_LOCAL; wide end (-Y) sweeps
            // forward (+X) and gently down (-Y) onto the asphalt road ahead.
            val origin = Vec3(
                HEADLIGHT_ORIGIN_LOCAL.x,
                HEADLIGHT_ORIGIN_LOCAL.y + bounce,
                HEADLIGHT_ORIGIN_LOCAL.z
            )
            // Beam direction vector (forward +X, downward -16.5 deg)
            val beamDir = Vec3(0.9588f, -0.2840f, 0f).normalized()
            // Cone +Y points back toward headlight (-beamDir) so radiusTop sits at lens
            val coneRot = rotationFromUpTo(-beamDir)

            // Outer soft volumetric headlight cone (length 2.65m, flattened vertically, wide across lane)
            val outerLen = 2.65f
            val outerCenter = origin + beamDir * (outerLen * 0.5f)
            val outerModel = Mat4Util.multiply(
                rootMatrix,
                Mat4Util.trs(outerCenter, coneRot, Vec3(0.48f, outerLen, 1.28f))
            )
            unlitProgram.drawMesh(
                mesh = coneMesh,
                modelMatrix = outerModel,
                color = HEADLIGHT_BEAM_OUTER_COLOR,
                alpha = 0.19f,
                softEdge = 0.65f,
                additive = true
            )

            // Tighter brighter inner headlight core cone (length 1.75m)
            val innerLen = 1.75f
            val innerCenter = origin + beamDir * (innerLen * 0.5f)
            val innerModel = Mat4Util.multiply(
                rootMatrix,
                Mat4Util.trs(innerCenter, coneRot, Vec3(0.28f, innerLen, 0.72f))
            )
            unlitProgram.drawMesh(
                mesh = coneMesh,
                modelMatrix = innerModel,
                color = HEADLIGHT_BEAM_CORE_COLOR,
                alpha = 0.16f,
                softEdge = 0.72f,
                additive = true
            )

            // Soft dual-LED lens glow halos right at the twin headlight eyes
            for (side in -1..1 step 2) {
                val haloModel = Mat4Util.multiply(
                    rootMatrix,
                    Mat4Util.trs(
                        pos = Vec3(0.865f, 0.785f + bounce, side * 0.088f),
                        scale = Vec3(0.11f, 0.11f, 0.14f)
                    )
                )
                unlitProgram.drawMesh(
                    mesh = meshes.unitSphere,
                    modelMatrix = haloModel,
                    color = HEADLIGHT_BEAM_CORE_COLOR,
                    alpha = 0.24f,
                    softEdge = 0.75f,
                    additive = true
                )
            }
        }

        if (taillightOn) {
            val tailHaloModel = Mat4Util.multiply(
                rootMatrix,
                Mat4Util.trs(
                    pos = Vec3(-0.845f, 0.775f + bounce, 0f),
                    scale = Vec3(0.12f, 0.14f, 0.22f)
                )
            )
            unlitProgram.drawMesh(
                mesh = meshes.unitSphere,
                modelMatrix = tailHaloModel,
                color = TAILLIGHT_GLOW_COLOR,
                alpha = 0.20f,
                softEdge = 0.75f,
                additive = true
            )
        }
    }

    /**
     * Builds an open-ended (capless) tapered cone along the Y axis (`+height/2` narrow lens tip
     * with `v = 0`, `-height/2` wide far road spread with `v = 1`) so [UnlitGlowProgram]'s
     * `softEdge` shader fades smoothly from the headlight lens out onto the asphalt with zero
     * end-cap artifacts.
     */
    private fun buildOpenVolumetricConeMesh(
        radiusTop: Float,
        radiusBottom: Float,
        height: Float,
        sectors: Int
    ): MeshData {
        val halfH = height * 0.5f
        val safeSectors = sectors.coerceAtLeast(8)
        val vertexCount = (safeSectors + 1) * 2
        val vertices = FloatArray(vertexCount * MeshData.FLOATS_PER_VERTEX)
        val indices = ShortArray(safeSectors * 6)

        val dr = radiusBottom - radiusTop
        val slopeLen = kotlin.math.sqrt((height * height + dr * dr).toDouble())
            .toFloat().coerceAtLeast(1e-6f)
        val radialN = height / slopeLen
        val upN = dr / slopeLen

        var vOut = 0
        for (sec in 0..safeSectors) {
            val u = sec.toFloat() / safeSectors.toFloat()
            val theta = u * 2.0 * kotlin.math.PI
            val c = cos(theta).toFloat()
            val s = sin(theta).toFloat()
            val n = Vec3(c * radialN, upN, s * radialN).normalized()

            // Top ring (+halfH, narrow headlight lens end, v = 0)
            vertices[vOut++] = c * radiusTop
            vertices[vOut++] = halfH
            vertices[vOut++] = s * radiusTop
            vertices[vOut++] = n.x
            vertices[vOut++] = n.y
            vertices[vOut++] = n.z
            vertices[vOut++] = u
            vertices[vOut++] = 0f

            // Bottom ring (-halfH, wide asphalt spread end, v = 1)
            vertices[vOut++] = c * radiusBottom
            vertices[vOut++] = -halfH
            vertices[vOut++] = s * radiusBottom
            vertices[vOut++] = n.x
            vertices[vOut++] = n.y
            vertices[vOut++] = n.z
            vertices[vOut++] = u
            vertices[vOut++] = 1f
        }

        var iOut = 0
        for (sec in 0 until safeSectors) {
            val topA = (sec * 2).toShort()
            val botA = (sec * 2 + 1).toShort()
            val topB = ((sec + 1) * 2).toShort()
            val botB = ((sec + 1) * 2 + 1).toShort()

            indices[iOut++] = topA
            indices[iOut++] = topB
            indices[iOut++] = botB

            indices[iOut++] = topA
            indices[iOut++] = botB
            indices[iOut++] = botA
        }

        return MeshData(vertices, indices)
    }

    // -------------------------------------------------------------------------
    // Geometry & Matrix Helpers
    // -------------------------------------------------------------------------

    private fun drawPart(
        litProgram: StudioPbrLitProgram,
        mesh: GpuMesh,
        parent: FloatArray,
        pos: Vec3,
        rot: Quat = Quat.IDENTITY,
        scale: Vec3 = Vec3.ONE,
        material: Material3D
    ) {
        val local = Mat4Util.trs(pos, rot, scale)
        val model = Mat4Util.multiply(parent, local)
        litProgram.drawMesh(mesh, model, material)
    }

    /**
     * Draws a Y-axis unit cylinder spanning cleanly from [p0] to [p1] with circular [radius].
     */
    private fun drawSegmentCylinder(
        litProgram: StudioPbrLitProgram,
        mesh: GpuMesh,
        parent: FloatArray,
        p0: Vec3,
        p1: Vec3,
        radius: Float,
        material: Material3D
    ) {
        val delta = p1 - p0
        val len = delta.length()
        if (len < 1e-5f) return
        val mid = p0.lerp(p1, 0.5f)
        val rot = rotationFromUpTo(delta / len)
        val dia = radius * 2f
        drawPart(
            litProgram = litProgram,
            mesh = mesh,
            parent = parent,
            pos = mid,
            rot = rot,
            scale = Vec3(dia, len, dia),
            material = material
        )
    }

    /**
     * Draws a Y-axis unit box spanning cleanly from [p0] to [p1] with cross-section `[widthX, widthZ]`.
     */
    private fun drawSegmentBox(
        litProgram: StudioPbrLitProgram,
        mesh: GpuMesh,
        parent: FloatArray,
        p0: Vec3,
        p1: Vec3,
        widthX: Float,
        widthZ: Float,
        material: Material3D
    ) {
        val delta = p1 - p0
        val len = delta.length()
        if (len < 1e-5f) return
        val mid = p0.lerp(p1, 0.5f)
        val rot = rotationFromUpTo(delta / len)
        drawPart(
            litProgram = litProgram,
            mesh = mesh,
            parent = parent,
            pos = mid,
            rot = rot,
            scale = Vec3(widthX, len, widthZ),
            material = material
        )
    }

    /**
     * Computes a unit quaternion rotating `+Y` (`Vec3.UP`) onto unit vector [dir].
     */
    private fun rotationFromUpTo(dir: Vec3): Quat {
        val dot = Vec3.UP.dot(dir).coerceIn(-1f, 1f)
        if (dot > 0.9999f) return Quat.IDENTITY
        if (dot < -0.9999f) return Quat.fromAxisAngle(Vec3(1f, 0f, 0f), 180f)
        val axis = Vec3.UP.cross(dir)
        val angleDeg = Math.toDegrees(acos(dot.toDouble())).toFloat()
        return Quat.fromAxisAngle(axis, angleDeg)
    }
}
