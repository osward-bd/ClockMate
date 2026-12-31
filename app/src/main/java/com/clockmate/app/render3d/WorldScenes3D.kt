package com.clockmate.app.render3d

import android.opengl.GLES20
import com.clockmate.app.life.AutonomousBuddyEngine
import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.ClockLayout
import com.clockmate.app.model.ClockSettings
import com.clockmate.app.model.ClockThemeMode
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.FocusTimerState
import com.clockmate.app.model.NightGlowTint
import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.model.WeatherState
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * World-space placement and optical material parameters for the 3D frosted-glass architectural clock.
 */
data class WorldClockPlacement(
    val modelMatrix: FloatArray,
    val width: Float,
    val height: Float,
    val bezelAlpha: Float,
    val glassOpacity: Float,
    val isSkyGlassMode: Boolean,
    val nightFactor: Float,
    val duskFactor: Float,
    val clockGlowColor: Color3,
    val clockGlowIntensity: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WorldClockPlacement) return false
        return modelMatrix.contentEquals(other.modelMatrix) &&
            width == other.width &&
            height == other.height &&
            bezelAlpha == other.bezelAlpha &&
            glassOpacity == other.glassOpacity &&
            isSkyGlassMode == other.isSkyGlassMode &&
            nightFactor == other.nightFactor &&
            duskFactor == other.duskFactor &&
            clockGlowColor == other.clockGlowColor &&
            clockGlowIntensity == other.clockGlowIntensity
    }

    override fun hashCode(): Int {
        var result = modelMatrix.contentHashCode()
        result = 31 * result + width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + bezelAlpha.hashCode()
        result = 31 * result + glassOpacity.hashCode()
        result = 31 * result + isSkyGlassMode.hashCode()
        result = 31 * result + nightFactor.hashCode()
        result = 31 * result + duskFactor.hashCode()
        result = 31 * result + clockGlowColor.hashCode()
        result = 31 * result + clockGlowIntensity.hashCode()
        return result
    }
}

/**
 * Per-frame 3D camera matrices, clock placement, and normalized screen hit-test rect output
 * from [WorldScenes3D.updateAndRender].
 */
data class WorldCameraOutput(
    val viewMatrix: FloatArray,
    val projMatrix: FloatArray,
    val viewProj: FloatArray,
    val cameraPos: Vec3,
    val clockPlacement: WorldClockPlacement,
    val clockScreenRectNorm: FloatArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WorldCameraOutput) return false
        return viewMatrix.contentEquals(other.viewMatrix) &&
            projMatrix.contentEquals(other.projMatrix) &&
            viewProj.contentEquals(other.viewProj) &&
            cameraPos == other.cameraPos &&
            clockPlacement == other.clockPlacement &&
            clockScreenRectNorm.contentEquals(other.clockScreenRectNorm)
    }

    override fun hashCode(): Int {
        var result = viewMatrix.contentHashCode()
        result = 31 * result + projMatrix.contentHashCode()
        result = 31 * result + viewProj.contentHashCode()
        result = 31 * result + cameraPos.hashCode()
        result = 31 * result + clockPlacement.hashCode()
        result = 31 * result + clockScreenRectNorm.contentHashCode()
        return result
    }
}

/**
 * ClockMate v3.0.0 3D Architectural Worlds, Connected Multi-Room Apartment + Bedroom Suite,
 * Unified Studio Office, Zero-Divider Split Studio, and Endless Procedural Honda ADV 160 Avenue
 * with cinematic 3D camera transitions, continuous solar + 4-point dynamic lighting, and 3D weather.
 */
class WorldScenes3D {

    private enum class WorldKind {
        OFFICE,
        HOME,
        COMMUTE
    }

    private data class SolarSnapshot(
        val daylight: Float,
        val duskFactor: Float,
        val nightFactor: Float,
        val sunDir: Vec3,
        val sunColor: Color3,
        val sunIntensity: Float,
        val skyZenith: Color3,
        val skyHorizon: Color3,
        val groundBounce: Color3,
        val ambientIntensity: Float,
        val fogColor: Color3,
        val clockGlowColor: Color3,
        val clockGlowIntensity: Float
    )

    private data class CameraTargetState(
        val eye: Vec3,
        val target: Vec3,
        val fovYDeg: Float,
        val clockPos: Vec3,
        val clockRot: Quat,
        val clockWidth: Float,
        val clockHeight: Float,
        val bezelAlpha: Float,
        val glassOpacity: Float,
        val isSkyGlassMode: Boolean,
        val clockCameraRelative: Boolean,
        val clockCamOffsetX: Float,
        val clockCamOffsetY: Float,
        val clockCamDist: Float
    )

    private data class BuddyPlacement3D(
        val pos: Vec3,
        val yawDeg: Float,
        val isSleeping: Boolean,
        val isRidingBike: Boolean,
        val bikePos: Vec3,
        val bikeYawDeg: Float,
        val bikeRollDeg: Float,
        val bikeWheelSpinDeg: Float,
        val bikeSuspensionBounceY: Float,
        val bikeKickstandDown: Boolean,
        val bikeHeadlightOn: Boolean,
        val bikeTaillightOn: Boolean
    )

    // Smooth cinematic camera & state damping
    private var initialized: Boolean = false
    private var lastWorldKind: WorldKind? = null
    private var lastLayout: ClockLayout? = null

    private var camEye = Vec3(0f, 2.2f, 8.8f)
    private var camTarget = Vec3(0f, 1.8f, -0.5f)
    private var camFovY = 42f

    private var curClockPos = Vec3(0f, 3.0f, -2.0f)
    private var curClockRot = Quat.IDENTITY
    private var curClockW = 4.9f
    private var curClockH = 2.0f
    private var curBezelAlpha = 1f
    private var curGlassOpacity = 0.92f
    private var curSkyGlassBlend = 0f

    private var smoothDaylight = 1f
    private var smoothDusk = 0f
    private var smoothNight = 0f
    private var smoothLampGlow = 1f
    private var smoothSplitRoomShiftX = 0f

    // Continuous unbounded 64-bit travel distance along endless ADV 160 avenue
    private var worldDistMeters: Double = 0.0
    private var wheelSpinAccumDeg: Float = 0f
    private var lastBuddyWorldPos: Vec3? = null
    private var smoothedBuddyYawDeg: Float = 0f

    // Thread-safe immutable hit-test snapshot published each frame on GL thread, read on UI thread
    private class BuddyHitSnapshot(
        val viewProj: FloatArray,
        val min: Vec3,
        val max: Vec3
    )

    @Volatile
    private var buddyHitSnapshot: BuddyHitSnapshot? = null

    /**
     * Advances 3D world animation, camera damping, solar & dynamic point lighting, renders the
     * complete active 3D scene (world + ADV 160 + Buddy + duvet + volumetric lights + 3D weather),
     * and returns the exact camera matrices and 3D frosted clock placement.
     */
    fun updateAndRender(
        dtSec: Float,
        widthPx: Int,
        heightPx: Int,
        settings: ClockSettings,
        weather: WeatherState,
        currentTime: LocalDateTime,
        secondFloat: Float,
        buddyState: BuddyRenderState,
        buddyPose: HumanoidPose,
        sleepPosition: SleepPosition,
        focusState: FocusTimerState,
        isAlarmRinging: Boolean,
        backlightBoost: Float,
        parallaxX: Float,
        parallaxY: Float,
        animTimeSec: Float,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram,
        unlitProgram: UnlitGlowProgram
    ): WorldCameraOutput {
        val safeDt = if (dtSec.isFinite()) dtSec.coerceIn(0.001f, 0.25f) else 0.016f
        val safeW = max(widthPx, 1)
        val safeH = max(heightPx, 1)
        val aspect = safeW.toFloat() / safeH.toFloat()

        val worldKind = resolveWorldKind(buddyState)
        val isSplit = settings.layout == ClockLayout.ADAPTIVE_SPLIT && worldKind != WorldKind.COMMUTE
        val isRiding = buddyState.activity == BuddyActivity.RIDING_ADV160_TO_WORK ||
            buddyState.activity == BuddyActivity.RIDING_ADV160_HOME
        val isMounting = buddyState.activity == BuddyActivity.MOUNTING_ADV160_HOME ||
            buddyState.activity == BuddyActivity.MOUNTING_ADV160_OFFICE
        val isParking = buddyState.activity == BuddyActivity.PARKING_ADV160 ||
            buddyState.activity == BuddyActivity.ARRIVING_OFFICE_PARK

        // Advance continuous unbounded avenue distance & spinning wheels
        val speedMps = when {
            isRiding -> AVENUE_CRUISE_SPEED_MPS
            isMounting && buddyState.activityProgress > 0.65f -> {
                val ramp = Mat4Util.smoothStep(((buddyState.activityProgress - 0.65f) / 0.35f).coerceIn(0f, 1f))
                ramp * AVENUE_CRUISE_SPEED_MPS * 0.42f
            }
            isParking && buddyState.activityProgress < 0.38f -> {
                val decel = 1f - Mat4Util.smoothStep((buddyState.activityProgress / 0.38f).coerceIn(0f, 1f))
                decel * AVENUE_CRUISE_SPEED_MPS * 0.35f
            }
            else -> 0f
        }
        if (speedMps > 0.01f) {
            worldDistMeters += speedMps.toDouble() * safeDt.toDouble()
            val wheelRadius = 0.27f
            val deltaDeg = ((speedMps * safeDt) / wheelRadius) * (180f / PI.toFloat())
            wheelSpinAccumDeg = (wheelSpinAccumDeg + deltaDeg) % 360000f
        }

        // Compute smooth continuous solar lighting & progressive 30-min dusk commute
        val solar = resolveSolarLighting(
            safeDt = safeDt,
            settings = settings,
            weather = weather,
            currentTime = currentTime,
            secondFloat = secondFloat,
            buddyState = buddyState,
            backlightBoost = backlightBoost,
            isAlarmRinging = isAlarmRinging,
            animTimeSec = animTimeSec
        )

        // Smooth nightstand lamp glow factor so switching off physically dims smoothly over ~0.35s
        val targetLamp = if (buddyState.lampOn) 1f else 0f
        smoothLampGlow = if (!initialized) targetLamp else {
            smoothLampGlow + (targetLamp - smoothLampGlow) * Mat4Util.dampFactor(9.0f, safeDt)
        }

        // Compute Buddy & Honda ADV 160 exact 3D placement (in room-local coordinates before split diorama transform)
        val buddyLocal = computeBuddyAndBikePlacement(
            worldKind = worldKind,
            buddyState = buddyState,
            buddyPose = buddyPose,
            animTimeSec = animTimeSec,
            safeDt = safeDt
        )

        // Compute Split View diorama root transform (35° isometric architectural cutaway on right side / bottom)
        val dioramaShiftTargetX = when (worldKind) {
            WorldKind.HOME -> {
                // Gently shift the connected 3-wing apartment while preserving >= 1.0m clearance from Split Clock!
                (-buddyLocal.pos.x * 0.24f).coerceIn(-0.85f, 0.85f)
            }
            WorldKind.OFFICE -> (-buddyLocal.pos.x * 0.20f).coerceIn(-0.75f, 0.75f)
            WorldKind.COMMUTE -> 0f
        }
        smoothSplitRoomShiftX = if (!initialized) dioramaShiftTargetX else {
            smoothSplitRoomShiftX + (dioramaShiftTargetX - smoothSplitRoomShiftX) * Mat4Util.dampFactor(3.4f, safeDt)
        }

        val splitDioramaMatrix = if (isSplit) {
            buildSplitDioramaMatrix(aspect, worldKind, smoothSplitRoomShiftX)
        } else {
            Mat4Util.identity()
        }

        // Compute target 3D camera + frosted clock placement
        val targetCam = computeCameraAndClockTargets(
            worldKind = worldKind,
            isSplit = isSplit,
            aspect = aspect,
            buddyState = buddyState,
            buddyLocal = buddyLocal,
            animTimeSec = animTimeSec
        )

        // Snap cleanly across disconnected world coordinate-origin switches (Office <-> Home <-> Commute)
        // so the epic 3D camera sweep during Mounting/Parking hands off seamlessly into Avenue origin (0,0,0)!
        val worldOriginSwitch = lastWorldKind != null && lastWorldKind != worldKind
        val layoutChanged = lastLayout != null && lastLayout != settings.layout

        if (!initialized || worldOriginSwitch) {
            camEye = targetCam.eye
            camTarget = targetCam.target
            camFovY = targetCam.fovYDeg
            curClockPos = targetCam.clockPos
            curClockRot = targetCam.clockRot
            curClockW = targetCam.clockWidth
            curClockH = targetCam.clockHeight
            curBezelAlpha = targetCam.bezelAlpha
            curGlassOpacity = targetCam.glassOpacity
            curSkyGlassBlend = if (targetCam.isSkyGlassMode) 1f else 0f
            initialized = true
        } else {
            val isCinematicPan = isMounting || isParking || worldKind == WorldKind.COMMUTE ||
                lastWorldKind == WorldKind.COMMUTE
            val camStiffness = when {
                layoutChanged -> 6.5f
                isCinematicPan -> 3.4f
                else -> 4.2f
            }
            val aCam = Mat4Util.dampFactor(camStiffness, safeDt)
            val aClock = Mat4Util.dampFactor(if (isCinematicPan) 3.8f else 4.8f, safeDt)

            camEye = camEye.lerp(targetCam.eye, aCam)
            camTarget = camTarget.lerp(targetCam.target, aCam)
            camFovY += (targetCam.fovYDeg - camFovY) * aCam

            curClockPos = curClockPos.lerp(targetCam.clockPos, aClock)
            curClockRot = Quat.slerp(curClockRot, targetCam.clockRot, aClock)
            curClockW += (targetCam.clockWidth - curClockW) * aClock
            curClockH += (targetCam.clockHeight - curClockH) * aClock
            curBezelAlpha += (targetCam.bezelAlpha - curBezelAlpha) * aClock
            curGlassOpacity += (targetCam.glassOpacity - curGlassOpacity) * aClock
            val targetSkyFlag = if (targetCam.isSkyGlassMode) 1f else 0f
            curSkyGlassBlend += (targetSkyFlag - curSkyGlassBlend) * aClock
        }
        lastWorldKind = worldKind
        lastLayout = settings.layout

        // Subtle sensor parallax + imperceptible OLED anti-burn-in drift during sleep
        val parallaxAmt = if (settings.parallaxEnabled) 1f else 0f
        val px = parallaxX.coerceIn(-1f, 1f) * parallaxAmt
        val py = parallaxY.coerceIn(-1f, 1f) * parallaxAmt
        val isSleeping = buddyState.phase == DailyPhase.SLEEPING
        val oledDriftX = if (isSleeping) sin(animTimeSec * 0.068f) * 0.085f else 0f
        val oledDriftY = if (isSleeping) cos(animTimeSec * 0.049f) * 0.048f else 0f

        val finalEye = camEye + Vec3(px * 0.36f + oledDriftX, py * 0.22f + oledDriftY, 0f)
        val finalTarget = camTarget + Vec3(px * 0.09f + oledDriftX * 0.7f, py * 0.06f + oledDriftY * 0.7f, 0f)

        val viewMatrix = Mat4Util.lookAt(finalEye, finalTarget, Vec3.UP)
        val projMatrix = Mat4Util.perspective(camFovY, aspect, 0.45f, 120f)
        val viewProj = Mat4Util.multiply(projMatrix, viewMatrix)

        // Compute final clock world matrix (smoothly morphing between wall-recessed and billboarded sky-glass)
        val clockModelMatrix = computeFinalClockModelMatrix(
            finalEye = finalEye,
            finalTarget = finalTarget,
            targetCam = targetCam,
            oledDriftX = oledDriftX,
            oledDriftY = oledDriftY
        )

        val clockWorldCenter = Vec3(clockModelMatrix[12], clockModelMatrix[13], clockModelMatrix[14])

        // Build scene lighting environment with up to 4 dynamic PointLight3Ds
        val lightingEnv = buildLightingEnvironment(
            worldKind = worldKind,
            isSplit = isSplit,
            splitDioramaMatrix = splitDioramaMatrix,
            solar = solar,
            clockWorldCenter = clockWorldCenter,
            buddyState = buddyState,
            buddyLocal = buddyLocal,
            focusState = focusState,
            isAlarmRinging = isAlarmRinging,
            animTimeSec = animTimeSec
        )

        // Setup GLES20 state & clear frame
        GLES20.glViewport(0, 0, safeW, safeH)
        GLES20.glClearColor(solar.skyHorizon.r, solar.skyHorizon.g, solar.skyHorizon.b, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDepthMask(true)

        // 1. Render smooth atmospheric sky backdrop (or continuous studio cyclorama in Split View)
        renderSkyBackdrop(
            isSplit = isSplit,
            worldKind = worldKind,
            solar = solar,
            weather = weather,
            animTimeSec = animTimeSec,
            meshes = meshes,
            unlitProgram = unlitProgram
        )

        // Bind PBR lit & unlit programs with frame camera & lighting
        litProgram.bind(viewProj, finalEye, lightingEnv)
        unlitProgram.bind(viewProj)

        // 2. Render active 3D world
        if (isSplit) {
            renderSingleStudioSplitStage(
                solar = solar,
                clockPos = clockWorldCenter,
                meshes = meshes,
                litProgram = litProgram,
                unlitProgram = unlitProgram
            )
        }

        when (worldKind) {
            WorldKind.OFFICE -> {
                renderOfficeLoftWorld(
                    rootMatrix = splitDioramaMatrix,
                    isSplit = isSplit,
                    solar = solar,
                    weather = weather,
                    buddyState = buddyState,
                    buddyLocal = buddyLocal,
                    focusState = focusState,
                    animTimeSec = animTimeSec,
                    meshes = meshes,
                    litProgram = litProgram,
                    unlitProgram = unlitProgram
                )
            }
            WorldKind.HOME -> {
                renderConnectedApartmentWorld(
                    rootMatrix = splitDioramaMatrix,
                    isSplit = isSplit,
                    solar = solar,
                    weather = weather,
                    buddyState = buddyState,
                    buddyPose = buddyPose,
                    buddyLocal = buddyLocal,
                    sleepPosition = sleepPosition,
                    isAlarmRinging = isAlarmRinging,
                    animTimeSec = animTimeSec,
                    meshes = meshes,
                    litProgram = litProgram,
                    unlitProgram = unlitProgram
                )
            }
            WorldKind.COMMUTE -> {
                renderEndlessAdv160AvenueWorld(
                    solar = solar,
                    weather = weather,
                    buddyState = buddyState,
                    buddyPose = buddyPose,
                    buddyLocal = buddyLocal,
                    sleepPosition = sleepPosition,
                    animTimeSec = animTimeSec,
                    meshes = meshes,
                    litProgram = litProgram,
                    unlitProgram = unlitProgram
                )
            }
        }

        // 3. Render Buddy in Office / Home (in Commute, Buddy is rendered inside renderEndlessAdv160AvenueWorld)
        if (worldKind != WorldKind.COMMUTE) {
            renderBuddyInArchitecturalRoom(
                rootMatrix = splitDioramaMatrix,
                worldKind = worldKind,
                buddyState = buddyState,
                buddyPose = buddyPose,
                buddyLocal = buddyLocal,
                sleepPosition = sleepPosition,
                animTimeSec = animTimeSec,
                meshes = meshes,
                litProgram = litProgram
            )
        }

        // 4. Render 3D volumetric shafts & weather particles (slanted rain streaks / snow)
        renderWorldWeatherParticles(
            worldKind = worldKind,
            isSplit = isSplit,
            splitDioramaMatrix = splitDioramaMatrix,
            weather = weather,
            solar = solar,
            cameraPos = finalEye,
            animTimeSec = animTimeSec,
            meshes = meshes,
            unlitProgram = unlitProgram
        )

        // 5. Update Buddy world bounding box for thread-safe UI hit-testing taps
        updateBuddyHitBounds(
            rootMatrix = if (worldKind == WorldKind.COMMUTE) Mat4Util.identity() else splitDioramaMatrix,
            buddyLocal = buddyLocal,
            viewProj = viewProj
        )

        // 6. Project clock quad corners to normalized Android screen rect [left, top, right, bottom]
        val clockPlacement = WorldClockPlacement(
            modelMatrix = clockModelMatrix,
            width = curClockW,
            height = curClockH,
            bezelAlpha = curBezelAlpha.coerceIn(0f, 1f),
            glassOpacity = curGlassOpacity.coerceIn(0.15f, 0.98f),
            isSkyGlassMode = curSkyGlassBlend > 0.5f,
            nightFactor = solar.nightFactor,
            duskFactor = solar.duskFactor,
            clockGlowColor = solar.clockGlowColor,
            clockGlowIntensity = solar.clockGlowIntensity
        )
        val clockRectNorm = projectClockScreenRectNorm(clockPlacement, viewProj)

        return WorldCameraOutput(
            viewMatrix = viewMatrix,
            projMatrix = projMatrix,
            viewProj = viewProj,
            cameraPos = finalEye,
            clockPlacement = clockPlacement,
            clockScreenRectNorm = clockRectNorm
        )
    }

    /**
     * Projects Buddy's last rendered 3D world bounding box through the last `viewProj` matrix
     * and tests whether normalized touch coordinates `(normX, normY)` (`0f..1f`, top-left origin)
     * fall inside Buddy's screen projection.
     */
    fun hitTestBuddyNorm(normX: Float, normY: Float): Boolean {
        val snap = buddyHitSnapshot ?: return false
        if (!normX.isFinite() || !normY.isFinite()) return false
        val minP = snap.min
        val maxP = snap.max
        var minScreenX = Float.POSITIVE_INFINITY
        var minScreenY = Float.POSITIVE_INFINITY
        var maxScreenX = Float.NEGATIVE_INFINITY
        var maxScreenY = Float.NEGATIVE_INFINITY
        var validCorners = 0

        for (ix in 0..1) {
            val x = if (ix == 0) minP.x else maxP.x
            for (iy in 0..1) {
                val y = if (iy == 0) minP.y else maxP.y
                for (iz in 0..1) {
                    val z = if (iz == 0) minP.z else maxP.z
                    val proj = projectToScreenNorm(Vec3(x, y, z), snap.viewProj) ?: continue
                    validCorners++
                    if (proj.first < minScreenX) minScreenX = proj.first
                    if (proj.first > maxScreenX) maxScreenX = proj.first
                    if (proj.second < minScreenY) minScreenY = proj.second
                    if (proj.second > maxScreenY) maxScreenY = proj.second
                }
            }
        }
        if (validCorners == 0) return false
        // Generous finger-friendly margin around projected Buddy silhouette
        val pad = 0.025f
        return normX in (minScreenX - pad)..(maxScreenX + pad) &&
            normY in (minScreenY - pad)..(maxScreenY + pad)
    }

    // =========================================================================
    // 1. World Mode & Solar / Dusk / Night Lighting Resolution
    // =========================================================================

    private fun resolveWorldKind(buddyState: BuddyRenderState): WorldKind = when (buddyState.activity) {
        BuddyActivity.RIDING_ADV160_TO_WORK,
        BuddyActivity.RIDING_ADV160_HOME -> WorldKind.COMMUTE

        BuddyActivity.ARRIVING_OFFICE_PARK,
        BuddyActivity.ENTERING_OFFICE_DOOR,
        BuddyActivity.WALKING_TO_DESK,
        BuddyActivity.TYPING_AT_DESK,
        BuddyActivity.STRETCHING_AT_WORK,
        BuddyActivity.WALKING_TO_COFFEE,
        BuddyActivity.BREWING_COFFEE,
        BuddyActivity.SIPPING_COFFEE,
        BuddyActivity.BREAK_EATING_LUNCH,
        BuddyActivity.BREAK_READING,
        BuddyActivity.PACKING_UP_WORK,
        BuddyActivity.LEAVING_OFFICE_TO_BIKE,
        BuddyActivity.MOUNTING_ADV160_OFFICE -> WorldKind.OFFICE

        else -> WorldKind.HOME
    }

    private fun resolveSolarLighting(
        safeDt: Float,
        settings: ClockSettings,
        weather: WeatherState,
        currentTime: LocalDateTime,
        secondFloat: Float,
        buddyState: BuddyRenderState,
        backlightBoost: Float,
        isAlarmRinging: Boolean,
        animTimeSec: Float
    ): SolarSnapshot {
        val minuteOfDay = currentTime.hour * 60f + currentTime.minute + (secondFloat / 60f)
        val sunrise = weather.sunriseMinuteOfDay.coerceIn(240, 540).toFloat()
        val sunset = weather.sunsetMinuteOfDay.coerceIn(960, 1260).toFloat()

        // Smooth continuous natural solar cycle
        val dawnRamp = Mat4Util.smoothStep(((minuteOfDay - (sunrise - 35f)) / 70f).coerceIn(0f, 1f))
        val duskDrop = 1f - Mat4Util.smoothStep(((minuteOfDay - (sunset - 40f)) / 80f).coerceIn(0f, 1f))
        var targetDaylight = (dawnRamp * duskDrop).coerceIn(0f, 1f)

        val distFromSunset = abs(minuteOfDay - sunset)
        val distFromSunrise = abs(minuteOfDay - sunrise)
        var targetDusk = max(
            1f - Mat4Util.smoothStep((distFromSunset / 52f).coerceIn(0f, 1f)),
            (1f - Mat4Util.smoothStep((distFromSunrise / 36f).coerceIn(0f, 1f))) * 0.65f
        ).coerceIn(0f, 1f)

        var targetNight = (1f - targetDaylight - targetDusk * 0.55f).coerceIn(0f, 1f)

        // Progressive 30-Minute Golden-Hour Dusk Commute (golden sunset -> twilight amber/indigo!)
        val isEveningCommute = buddyState.phase == DailyPhase.MOTORCYCLE_COMMUTE_HOME ||
            buddyState.activity == BuddyActivity.RIDING_ADV160_HOME ||
            buddyState.activity == BuddyActivity.MOUNTING_ADV160_OFFICE
        if (isEveningCommute) {
            val p = when (buddyState.activity) {
                BuddyActivity.MOUNTING_ADV160_OFFICE -> buddyState.activityProgress * 0.12f
                else -> buddyState.activityProgress.coerceIn(0f, 1f)
            }
            // Start of 30m: radiant warm golden sunset; Mid: amber-violet dusk; End: deep twilight indigo
            targetDaylight = (0.48f * (1f - Mat4Util.smoothStep((p / 0.72f).coerceIn(0f, 1f)))).coerceIn(0.03f, 0.55f)
            targetDusk = (0.94f - 0.44f * Mat4Util.smoothStep(((p - 0.42f) / 0.58f).coerceIn(0f, 1f))).coerceIn(0.45f, 1f)
            targetNight = (0.12f + 0.68f * Mat4Util.smoothStep(p)).coerceIn(0.12f, 0.84f)
        } else if (buddyState.activity == BuddyActivity.RIDING_ADV160_TO_WORK) {
            // Crisp golden morning commute light
            targetDaylight = max(targetDaylight, 0.78f)
            targetDusk = max(targetDusk, 0.24f)
            targetNight = min(targetNight, 0.08f)
        }

        // Respect explicit NIGHT_GLOW theme mode and sleeping phase serenity
        if (settings.themeMode == ClockThemeMode.NIGHT_GLOW) {
            if (isEveningCommute) {
                targetNight = max(targetNight, 0.72f)
                targetDusk = max(targetDusk, 0.52f)
                targetDaylight = min(targetDaylight, 0.10f)
            } else {
                targetNight = 0.98f
                targetDaylight = 0.02f
                targetDusk = 0.08f
            }
        } else if (buddyState.phase == DailyPhase.SLEEPING) {
            targetNight = max(targetNight, 0.92f)
            targetDaylight = min(targetDaylight, 0.04f)
            targetDusk = min(targetDusk, 0.08f)
        }

        // Storm / overcast softens sunlight subtly
        val stormDim = when (weather.weatherCondition) {
            WeatherCondition.THUNDERSTORM -> 0.58f
            WeatherCondition.RAIN -> 0.72f
            WeatherCondition.OVERCAST -> 0.82f
            WeatherCondition.SNOW -> 0.86f
            else -> 1f
        }

        val a = if (!initialized) 1f else Mat4Util.dampFactor(3.0f, safeDt)
        smoothDaylight += (targetDaylight - smoothDaylight) * a
        smoothDusk += (targetDusk - smoothDusk) * a
        smoothNight += (targetNight - smoothNight) * a

        val d = smoothDaylight.coerceIn(0f, 1f)
        val u = smoothDusk.coerceIn(0f, 1f)
        val n = smoothNight.coerceIn(0f, 1f)

        // Sky colors: Warm Scandinavian Daylight -> Rich Golden-Hour Amber/Indigo -> Deep Bedside Night
        val dayZenith = Color3.fromHex(0x6D9BC3).lerp(Color3.fromHex(0x758594), 1f - stormDim)
        val dayHorizon = Color3.fromHex(0xDDE7EE).lerp(Color3.fromHex(0xB4BDC5), 1f - stormDim)
        val duskZenith = Color3.fromHex(0x2D335B)
        val duskHorizon = Color3.fromHex(0xEC8D53)
        val nightZenith = Color3.fromHex(0x0B0F1A)
        val nightHorizon = Color3.fromHex(0x181E2E)

        val skyZenith = dayZenith.lerp(nightZenith, n).lerp(duskZenith, u * 0.78f)
        val skyHorizon = dayHorizon.lerp(nightHorizon, n).lerp(duskHorizon, u * 0.85f)
        val groundBounce = Color3.fromHex(0xA69682)
            .lerp(Color3.fromHex(0x171A20), n)
            .lerp(Color3.fromHex(0x6B4B3B), u * 0.55f)

        // Sun / moon directional vector
        val sunElev = (0.14f + 0.62f * d - 0.08f * u).coerceIn(0.10f, 0.82f)
        val sunDir = if (n > 0.65f && u < 0.35f) {
            Vec3(0.55f, 0.62f, 0.38f).normalized() // Cool moonlight angle through bedroom/office windows
        } else {
            Vec3(-0.42f + 0.85f * u, sunElev, 0.45f).normalized()
        }

        val sunColor = Color3.fromHex(0xFFF6E6)
            .lerp(Color3.fromHex(0xFFA056), u * 0.85f)
            .lerp(Color3.fromHex(0x95B4DE), (n * (1f - u * 0.6f)).coerceIn(0f, 1f))

        val sunIntensity = ((0.96f * d + 0.52f * u) * stormDim + 0.24f * n).coerceIn(0.18f, 1.05f)
        val ambientIntensity = (0.58f * d + 0.38f * u + 0.24f * n).coerceIn(0.22f, 0.66f)

        // Clock emissive glow color & breathing intensity
        val nightClockColor = when (settings.nightGlowTint) {
            NightGlowTint.WARM_AMBER -> Color3.fromHex(0xF5B461)
            NightGlowTint.RETRO_GREEN -> Color3.fromHex(0x7AE09B)
        }
        val dayClockColor = Color3.fromHex(0xF5F1E6)
        val duskClockColor = Color3.fromHex(0xF8BD72)
        val clockGlowColor = dayClockColor
            .lerp(duskClockColor, u * 0.8f)
            .lerp(nightClockColor, n)

        val sleepBreath = if (buddyState.phase == DailyPhase.SLEEPING) {
            0.86f + 0.14f * sin(animTimeSec * 1.15f)
        } else {
            1f
        }
        val alarmPulse = if (isAlarmRinging) 0.22f * (0.5f + 0.5f * sin(animTimeSec * 9f)) else 0f
        val clockGlowIntensity = ((0.46f * d + 0.78f * u + 0.72f * n) * sleepBreath +
            backlightBoost.coerceIn(0f, 1f) * 0.55f + alarmPulse).coerceIn(0.25f, 1.45f)

        return SolarSnapshot(
            daylight = d,
            duskFactor = u,
            nightFactor = n,
            sunDir = sunDir,
            sunColor = sunColor,
            sunIntensity = sunIntensity,
            skyZenith = skyZenith,
            skyHorizon = skyHorizon,
            groundBounce = groundBounce,
            ambientIntensity = ambientIntensity,
            fogColor = skyHorizon.lerp(skyZenith, 0.25f),
            clockGlowColor = clockGlowColor,
            clockGlowIntensity = clockGlowIntensity
        )
    }

    // =========================================================================
    // 2. Buddy & Honda ADV 160 Exact 3D Coordinate Mapping
    // =========================================================================

    private fun computeBuddyAndBikePlacement(
        worldKind: WorldKind,
        buddyState: BuddyRenderState,
        buddyPose: HumanoidPose,
        animTimeSec: Float,
        safeDt: Float
    ): BuddyPlacement3D {
        val p = buddyState.activityProgress.coerceIn(0f, 1f)

        when (worldKind) {
            WorldKind.COMMUTE -> {
                val isEvening = buddyState.activity == BuddyActivity.RIDING_ADV160_HOME
                val bounce = sin(animTimeSec * 9.5f) * 0.012f + sin(animTimeSec * 4.2f) * 0.008f
                val swayZ = sin(animTimeSec * 0.75f) * 0.18f
                val leanDeg = sin(animTimeSec * 0.9f) * 3.5f + if (isEvening) -1.2f else 1.2f
                val bikePos = Vec3(0f, 0f, AVENUE_BIKE_LANE_Z + swayZ)
                // Bike faces +X (yaw = 0); Buddy faces +X -> yawDeg = +90°
                // SkeletonRig3D PELVIS_BASE_Y = 0.81f + 0.05f -> pelvis bottom rests at exact 0.790m = RIDER_SEAT_LOCAL.y!
                val seatLocal = HondaAdv160Mesh3D.RIDER_SEAT_LOCAL
                val buddyPos = Vec3(
                    bikePos.x + seatLocal.x,
                    0.05f + bounce,
                    bikePos.z + seatLocal.z
                )
                return BuddyPlacement3D(
                    pos = buddyPos,
                    yawDeg = 90f,
                    isSleeping = false,
                    isRidingBike = true,
                    bikePos = bikePos,
                    bikeYawDeg = 0f,
                    bikeRollDeg = leanDeg,
                    bikeWheelSpinDeg = wheelSpinAccumDeg,
                    bikeSuspensionBounceY = bounce,
                    bikeKickstandDown = false,
                    bikeHeadlightOn = true,
                    bikeTaillightOn = true
                )
            }

            WorldKind.OFFICE -> {
                val parkedBikePos = Vec3(OFFICE_BIKE_PARK_X, 0f, OFFICE_BIKE_PARK_Z)
                val bikeYaw = 0f // Parked along curb facing +X (ready to roll onto street)

                when (buddyState.activity) {
                    BuddyActivity.MOUNTING_ADV160_OFFICE -> {
                        val rollFrac = Mat4Util.smoothStep(((p - 0.65f) / 0.35f).coerceIn(0f, 1f))
                        val bikePos = parkedBikePos + Vec3(rollFrac * 2.4f, 0f, rollFrac * 0.25f)
                        val seatBlend = Mat4Util.smoothStep(((p - 0.35f) / 0.35f).coerceIn(0f, 1f))
                        val standPos = parkedBikePos + Vec3(-0.18f, 0f, 0.58f)
                        val seatPos = bikePos + Vec3(HondaAdv160Mesh3D.RIDER_SEAT_LOCAL.x, 0.05f, 0f)
                        val pos = standPos.lerp(seatPos, seatBlend)
                        val yaw = lerpAngleDeg(165f, 90f, seatBlend)
                        val bounce = if (rollFrac > 0.01f) sin(animTimeSec * 9.5f) * 0.01f * rollFrac else 0f
                        return BuddyPlacement3D(
                            pos = pos,
                            yawDeg = yaw,
                            isSleeping = false,
                            isRidingBike = seatBlend > 0.6f,
                            bikePos = bikePos,
                            bikeYawDeg = bikeYaw,
                            bikeRollDeg = 0f,
                            bikeWheelSpinDeg = wheelSpinAccumDeg,
                            bikeSuspensionBounceY = bounce,
                            bikeKickstandDown = p < 0.62f,
                            bikeHeadlightOn = p >= 0.42f,
                            bikeTaillightOn = p >= 0.42f
                        )
                    }

                    BuddyActivity.ARRIVING_OFFICE_PARK -> {
                        // Roll cleanly onto the outdoor office curb from the street (+X side), staying 100% outside x=4.85 glass wall!
                        val rollIn = 1f - Mat4Util.smoothStep((p / 0.36f).coerceIn(0f, 1f))
                        val bikePos = parkedBikePos + Vec3(rollIn * 2.4f, 0f, rollIn * 0.25f)
                        val dismountT = Mat4Util.smoothStep(((p - 0.20f) / 0.34f).coerceIn(0f, 1f))
                        val seatPos = bikePos + Vec3(HondaAdv160Mesh3D.RIDER_SEAT_LOCAL.x, 0.05f, 0f)
                        val standPos = parkedBikePos + Vec3(-0.22f, 0f, 0.56f)
                        val pos = seatPos.lerp(standPos, dismountT)
                        val yaw = lerpAngleDeg(90f, -90f, dismountT)
                        return BuddyPlacement3D(
                            pos = pos,
                            yawDeg = yaw,
                            isSleeping = false,
                            isRidingBike = dismountT < 0.4f,
                            bikePos = bikePos,
                            bikeYawDeg = bikeYaw,
                            bikeRollDeg = 0f,
                            bikeWheelSpinDeg = -wheelSpinAccumDeg,
                            bikeSuspensionBounceY = 0f,
                            bikeKickstandDown = p >= 0.32f,
                            bikeHeadlightOn = p < 0.44f,
                            bikeTaillightOn = p < 0.44f
                        )
                    }

                    else -> {
                        val x = mapOfficeNormX(buddyState.normalizedX)
                        val z = when {
                            buddyState.isMoving -> 0.28f
                            buddyState.activity == BuddyActivity.TYPING_AT_DESK -> OFFICE_DESK_CHAIR_Z
                            buddyState.activity == BuddyActivity.PACKING_UP_WORK -> OFFICE_DESK_CHAIR_Z + 0.14f
                            buddyState.activity == BuddyActivity.BREWING_COFFEE ||
                                buddyState.activity == BuddyActivity.SIPPING_COFFEE -> -0.92f
                            buddyState.activity == BuddyActivity.BREAK_EATING_LUNCH ||
                                buddyState.activity == BuddyActivity.BREAK_READING -> -0.42f
                            buddyState.activity == BuddyActivity.ENTERING_OFFICE_DOOR ||
                                buddyState.activity == BuddyActivity.LEAVING_OFFICE_TO_BIKE -> -0.15f
                            else -> 0.22f
                        }
                        val pos = Vec3(x, 0f, z)
                        val targetYaw = when {
                            buddyState.isMoving -> if (buddyState.facingRight) 90f else -90f
                            buddyState.activity == BuddyActivity.TYPING_AT_DESK -> 176f
                            buddyState.activity == BuddyActivity.PACKING_UP_WORK -> 172f
                            buddyState.activity == BuddyActivity.BREWING_COFFEE -> 180f
                            buddyState.activity == BuddyActivity.SIPPING_COFFEE -> 24f
                            buddyState.activity == BuddyActivity.BREAK_EATING_LUNCH ||
                                buddyState.activity == BuddyActivity.BREAK_READING -> 155f
                            buddyState.activity == BuddyActivity.STRETCHING_AT_WORK -> 10f
                            else -> if (buddyState.facingRight) 85f else -85f
                        }
                        val yaw = dampBuddyYaw(pos, targetYaw, safeDt)
                        return BuddyPlacement3D(
                            pos = pos,
                            yawDeg = yaw,
                            isSleeping = false,
                            isRidingBike = false,
                            bikePos = parkedBikePos,
                            bikeYawDeg = bikeYaw,
                            bikeRollDeg = 0f,
                            bikeWheelSpinDeg = 0f,
                            bikeSuspensionBounceY = 0f,
                            bikeKickstandDown = true,
                            bikeHeadlightOn = false,
                            bikeTaillightOn = false
                        )
                    }
                }
            }

            WorldKind.HOME -> {
                val parkedBikePos = Vec3(HOME_PORCH_BIKE_X, 0f, HOME_PORCH_BIKE_Z)
                // Parked on porch facing -X (angled slightly out toward driveway)
                val parkedBikeYaw = 180f

                when (buddyState.activity) {
                    BuddyActivity.MOUNTING_ADV160_HOME -> {
                        val rollFrac = Mat4Util.smoothStep(((p - 0.65f) / 0.35f).coerceIn(0f, 1f))
                        val bikePos = parkedBikePos + Vec3(-rollFrac * 2.5f, 0f, rollFrac * 0.45f)
                        val seatBlend = Mat4Util.smoothStep(((p - 0.35f) / 0.35f).coerceIn(0f, 1f))
                        val standPos = parkedBikePos + Vec3(0.18f, 0f, 0.58f)
                        // When bikeYaw = 180°, bike local +X maps to world -X, so RIDER_SEAT_LOCAL.x (-0.14) maps to +0.14
                        val seatPos = bikePos + Vec3(-HondaAdv160Mesh3D.RIDER_SEAT_LOCAL.x, 0.05f, 0f)
                        val pos = standPos.lerp(seatPos, seatBlend)
                        val yaw = lerpAngleDeg(-155f, -90f, seatBlend)
                        val bounce = if (rollFrac > 0.01f) sin(animTimeSec * 9.5f) * 0.01f * rollFrac else 0f
                        return BuddyPlacement3D(
                            pos = pos,
                            yawDeg = yaw,
                            isSleeping = false,
                            isRidingBike = seatBlend > 0.6f,
                            bikePos = bikePos,
                            bikeYawDeg = parkedBikeYaw,
                            bikeRollDeg = 0f,
                            bikeWheelSpinDeg = wheelSpinAccumDeg,
                            bikeSuspensionBounceY = bounce,
                            bikeKickstandDown = p < 0.62f,
                            bikeHeadlightOn = p >= 0.42f,
                            bikeTaillightOn = p >= 0.42f
                        )
                    }

                    BuddyActivity.PARKING_ADV160 -> {
                        val rollIn = 1f - Mat4Util.smoothStep((p / 0.36f).coerceIn(0f, 1f))
                        val bikePos = parkedBikePos + Vec3(-rollIn * 2.3f, 0f, rollIn * 0.35f)
                        val dismountT = Mat4Util.smoothStep(((p - 0.22f) / 0.34f).coerceIn(0f, 1f))
                        val seatPos = bikePos + Vec3(-HondaAdv160Mesh3D.RIDER_SEAT_LOCAL.x, 0.05f, 0f)
                        val standPos = parkedBikePos + Vec3(0.32f, 0f, 0.55f)
                        val pos = seatPos.lerp(standPos, dismountT)
                        val yaw = lerpAngleDeg(-90f, 90f, dismountT)
                        return BuddyPlacement3D(
                            pos = pos,
                            yawDeg = yaw,
                            isSleeping = false,
                            isRidingBike = dismountT < 0.4f,
                            bikePos = bikePos,
                            bikeYawDeg = parkedBikeYaw,
                            bikeRollDeg = 0f,
                            bikeWheelSpinDeg = -wheelSpinAccumDeg,
                            bikeSuspensionBounceY = 0f,
                            bikeKickstandDown = p >= 0.34f,
                            bikeHeadlightOn = p < 0.45f,
                            bikeTaillightOn = p < 0.45f
                        )
                    }

                    BuddyActivity.SLEEPING_IN_BED,
                    BuddyActivity.SNOOZED_UNDER_BLANKET -> {
                        // Head rests cleanly on pillow at z ≈ -1.20, torso on mattress top (0.48m), feet toward +Z
                        val pos = Vec3(BED_CENTER_X, BED_MATTRESS_TOP_Y - 0.03f, BED_CENTER_Z + 0.14f)
                        smoothedBuddyYawDeg = 0f
                        lastBuddyWorldPos = pos
                        return BuddyPlacement3D(
                            pos = pos,
                            yawDeg = 0f,
                            isSleeping = true,
                            isRidingBike = false,
                            bikePos = parkedBikePos,
                            bikeYawDeg = parkedBikeYaw,
                            bikeRollDeg = 0f,
                            bikeWheelSpinDeg = 0f,
                            bikeSuspensionBounceY = 0f,
                            bikeKickstandDown = true,
                            bikeHeadlightOn = false,
                            bikeTaillightOn = false
                        )
                    }

                    BuddyActivity.CLIMBING_INTO_BED -> {
                        val climb = Mat4Util.smoothStep(p)
                        val sitPos = Vec3(BED_LEFT_EDGE_X, 0f, BED_CENTER_Z - 0.31f)
                        val liePos = Vec3(BED_CENTER_X, BED_MATTRESS_TOP_Y - 0.03f, BED_CENTER_Z + 0.14f)
                        val pos = sitPos.lerp(liePos, climb)
                        val yaw = lerpAngleDeg(-90f, 0f, climb)
                        smoothedBuddyYawDeg = yaw
                        lastBuddyWorldPos = pos
                        return BuddyPlacement3D(
                            pos = pos,
                            yawDeg = yaw,
                            isSleeping = climb > 0.72f,
                            isRidingBike = false,
                            bikePos = parkedBikePos,
                            bikeYawDeg = parkedBikeYaw,
                            bikeRollDeg = 0f,
                            bikeWheelSpinDeg = 0f,
                            bikeSuspensionBounceY = 0f,
                            bikeKickstandDown = true,
                            bikeHeadlightOn = false,
                            bikeTaillightOn = false
                        )
                    }

                    BuddyActivity.WAKING_UP_STRETCH,
                    BuddyActivity.GETTING_INTO_BED,
                    BuddyActivity.TURNING_OFF_LAMP -> {
                        // Seated on upper bedside edge aligned with nightstand lamp (Z = -0.96f)
                        val pos = Vec3(BED_LEFT_EDGE_X, 0f, BED_CENTER_Z - 0.31f)
                        val targetYaw = if (buddyState.activity == BuddyActivity.TURNING_OFF_LAMP) -122f else -28f
                        val yaw = dampBuddyYaw(pos, targetYaw, safeDt)
                        return BuddyPlacement3D(
                            pos = pos,
                            yawDeg = yaw,
                            isSleeping = false,
                            isRidingBike = false,
                            bikePos = parkedBikePos,
                            bikeYawDeg = parkedBikeYaw,
                            bikeRollDeg = 0f,
                            bikeWheelSpinDeg = 0f,
                            bikeSuspensionBounceY = 0f,
                            bikeKickstandDown = true,
                            bikeHeadlightOn = false,
                            bikeTaillightOn = false
                        )
                    }

                    else -> {
                        val baseX = mapHomeNormX(buddyState.normalizedX)
                        val x = if (!buddyState.isMoving && buddyState.activity == BuddyActivity.HANGING_KEYS) {
                            HOME_KEY_HOOK_X - 0.13f
                        } else {
                            baseX
                        }
                        val z = when {
                            buddyState.isMoving -> 0.25f
                            buddyState.activity == BuddyActivity.COOKING_DINNER -> -1.08f
                            buddyState.activity == BuddyActivity.HANGING_KEYS -> -1.52f
                            buddyState.activity == BuddyActivity.EATING_DINNER ||
                                buddyState.activity == BuddyActivity.READING_ON_COUCH ||
                                buddyState.activity == BuddyActivity.WATCHING_TV_GAMING -> HOME_SOFA_SEAT_Z
                            buddyState.activity == BuddyActivity.WATERING_PLANT -> -0.68f
                            buddyState.activity == BuddyActivity.CHANGING_CLOTHES -> -0.82f
                            buddyState.activity == BuddyActivity.BRUSHING_TEETH ||
                                buddyState.activity == BuddyActivity.MORNING_WASH_PREP -> -1.05f
                            buddyState.activity == BuddyActivity.LEAVING_HOME_TO_BIKE ||
                                buddyState.activity == BuddyActivity.ENTERING_HOME_DOOR -> 0.20f
                            else -> 0.15f
                        }
                        val pos = Vec3(x, 0f, z)
                        val targetYaw = when {
                            buddyState.isMoving -> if (buddyState.facingRight) 90f else -90f
                            buddyState.activity == BuddyActivity.COOKING_DINNER -> 180f
                            buddyState.activity == BuddyActivity.HANGING_KEYS -> 182f
                            buddyState.activity == BuddyActivity.EATING_DINNER ||
                                buddyState.activity == BuddyActivity.READING_ON_COUCH ||
                                buddyState.activity == BuddyActivity.WATCHING_TV_GAMING -> 0f // Seated on sofa facing coffee table/TV (+Z)
                            buddyState.activity == BuddyActivity.WATERING_PLANT -> 150f
                            buddyState.activity == BuddyActivity.CHANGING_CLOTHES -> 20f
                            buddyState.activity == BuddyActivity.BRUSHING_TEETH -> 180f
                            buddyState.activity == BuddyActivity.MORNING_WASH_PREP -> {
                                if (x < -1.0f) 180f else if (x > 2.2f) 180f else 0f
                            }
                            else -> if (buddyState.facingRight) 90f else -90f
                        }
                        val yaw = dampBuddyYaw(pos, targetYaw, safeDt)
                        return BuddyPlacement3D(
                            pos = pos,
                            yawDeg = yaw,
                            isSleeping = false,
                            isRidingBike = false,
                            bikePos = parkedBikePos,
                            bikeYawDeg = parkedBikeYaw,
                            bikeRollDeg = 0f,
                            bikeWheelSpinDeg = 0f,
                            bikeSuspensionBounceY = 0f,
                            bikeKickstandDown = true,
                            bikeHeadlightOn = false,
                            bikeTaillightOn = false
                        )
                    }
                }
            }
        }
    }

    private fun dampBuddyYaw(pos: Vec3, targetYaw: Float, safeDt: Float): Float {
        val prev = lastBuddyWorldPos
        lastBuddyWorldPos = pos
        if (prev == null) {
            smoothedBuddyYawDeg = targetYaw
            return targetYaw
        }
        val a = Mat4Util.dampFactor(10f, safeDt)
        smoothedBuddyYawDeg = lerpAngleDeg(smoothedBuddyYawDeg, targetYaw, a)
        return smoothedBuddyYawDeg
    }

    private fun mapOfficeNormX(normX: Float): Float {
        // Piecewise monotonic map matching AutonomousBuddyEngine Office anchors
        return piecewiseLerp(
            x = normX,
            xs = floatArrayOf(
                AutonomousBuddyEngine.COFFEE_X,
                AutonomousBuddyEngine.DESK_X,
                AutonomousBuddyEngine.STRETCH_X,
                AutonomousBuddyEngine.BREAK_TABLE_X,
                AutonomousBuddyEngine.OFFICE_DOOR_X
            ),
            ys = floatArrayOf(
                OFFICE_ESPRESSO_X,
                OFFICE_DESK_X,
                OFFICE_STRETCH_X,
                OFFICE_BREAK_X,
                OFFICE_DOOR_WORLD_X
            )
        )
    }

    private fun mapHomeNormX(normX: Float): Float {
        // Piecewise monotonic map matching AutonomousBuddyEngine Connected Apartment anchors
        // Porch (-6.8..-4.2) -> Living & Kitchen (-4.2..+2.0) -> Archway (+2.0) -> Bedroom Suite (+2.0..+6.8)
        return piecewiseLerp(
            x = normX,
            xs = floatArrayOf(
                AutonomousBuddyEngine.PORCH_BIKE_X,
                AutonomousBuddyEngine.DOOR_KEY_HOOK_X,
                AutonomousBuddyEngine.KITCHEN_STOVE_X,
                AutonomousBuddyEngine.COUCH_TV_X,
                AutonomousBuddyEngine.PLANT_X,
                AutonomousBuddyEngine.WARDROBE_X,
                AutonomousBuddyEngine.BATHROOM_SINK_X,
                AutonomousBuddyEngine.BED_X
            ),
            ys = floatArrayOf(
                HOME_PORCH_BIKE_X + 0.45f,
                HOME_KEY_HOOK_X,
                HOME_KITCHEN_X,
                HOME_SOFA_X,
                HOME_PLANT_X,
                BEDROOM_WARDROBE_X,
                BEDROOM_VANITY_X,
                BED_LEFT_EDGE_X
            )
        )
    }

    // =========================================================================
    // 3. Cinematic 3D Camera & Clock Placement Controller
    // =========================================================================

    private fun buildSplitDioramaMatrix(
        aspect: Float,
        worldKind: WorldKind,
        roomShiftX: Float
    ): FloatArray {
        val isWide = aspect >= 1.12f
        val scale = when {
            isWide && worldKind == WorldKind.HOME -> 0.47f
            isWide -> 0.55f
            worldKind == WorldKind.HOME -> 0.44f
            else -> 0.52f
        }
        val basePos = if (isWide) {
            Vec3(3.40f, 0.02f, -0.55f)
        } else {
            Vec3(0f, -0.05f, 0.20f)
        }
        val isoRot = Quat.fromEuler(0f, -28f, 0f)
        val rootM = Mat4Util.trs(basePos, isoRot, Vec3(scale, scale, scale))
        return Mat4Util.multiply(rootM, Mat4Util.translate(roomShiftX, 0f, 0f))
    }

    private fun computeCameraAndClockTargets(
        worldKind: WorldKind,
        isSplit: Boolean,
        aspect: Float,
        buddyState: BuddyRenderState,
        buddyLocal: BuddyPlacement3D,
        animTimeSec: Float
    ): CameraTargetState {
        val p = buddyState.activityProgress.coerceIn(0f, 1f)

        // --- A. EPIC 3D ENDLESS HONDA ADV 160 AVENUE COMMUTE ---
        if (worldKind == WorldKind.COMMUTE) {
            val isWide = aspect >= 1.12f
            val breatheX = sin(animTimeSec * 0.45f) * 0.16f
            val breatheY = cos(animTimeSec * 0.35f) * 0.05f
            val bikePos = buddyLocal.bikePos
            // Heroic low 3/4 rear-side tracking camera showcasing Quartz Brown Metallic ADV 160 & wet road!
            val eye = if (isWide) {
                Vec3(bikePos.x - 3.35f + breatheX, 1.48f + breatheY, bikePos.z + 2.85f)
            } else {
                Vec3(bikePos.x - 3.85f + breatheX, 1.72f + breatheY, bikePos.z + 3.55f)
            }
            val target = Vec3(bikePos.x + 2.15f, 1.05f, bikePos.z - 0.55f)
            val fov = if (isWide) 50f else 56f
            val skyClockW = if (isWide) 2.35f else 2.15f
            val skyClockH = if (isWide) 0.98f else 0.90f
            return CameraTargetState(
                eye = eye,
                target = target,
                fovYDeg = fov,
                clockPos = Vec3(0f, 3.4f, -3f),
                clockRot = Quat.IDENTITY,
                clockWidth = skyClockW,
                clockHeight = skyClockH,
                bezelAlpha = 0.12f,
                glassOpacity = 0.36f,
                isSkyGlassMode = true,
                clockCameraRelative = true,
                clockCamOffsetX = if (isWide) -1.10f else 0f,
                clockCamOffsetY = if (isWide) 1.48f else 1.62f,
                clockCamDist = 5.4f
            )
        }

        // --- B. ZERO-DIVIDER SINGLE-STUDIO SPLIT VIEW ---
        if (isSplit) {
            val isWide = aspect >= 1.12f
            if (isWide) {
                // Single continuous studio floor: Beveled 3D frosted clock left (-4.55), 35° cutaway right (+3.40), >=1.0m gap!
                val neededHalfW = 7.85f
                val fov = 38f
                val distZ = computeSafeCameraDistZ(neededHalfW, fov, aspect, minDist = 11.8f)
                return CameraTargetState(
                    eye = Vec3(-0.20f, 4.15f, distZ),
                    target = Vec3(-0.20f, 1.70f, -0.35f),
                    fovYDeg = fov,
                    clockPos = Vec3(-4.55f, 2.25f, 0.45f),
                    clockRot = Quat.fromEuler(-4f, 11f, 0f),
                    clockWidth = 4.85f,
                    clockHeight = 2.05f,
                    bezelAlpha = 1f,
                    glassOpacity = 0.92f,
                    isSkyGlassMode = false,
                    clockCameraRelative = false,
                    clockCamOffsetX = 0f,
                    clockCamOffsetY = 0f,
                    clockCamDist = 5f
                )
            } else {
                // Portrait single-studio vertical stack: clock floating upper-center, 35° cutaway on floor below
                val neededHalfW = 3.25f
                val fov = 44f
                val distZ = computeSafeCameraDistZ(neededHalfW, fov, aspect, minDist = 10.6f)
                return CameraTargetState(
                    eye = Vec3(0f, 4.6f, distZ),
                    target = Vec3(0f, 2.25f, -0.2f),
                    fovYDeg = fov,
                    clockPos = Vec3(0f, 4.35f, 0.25f),
                    clockRot = Quat.fromEuler(-6f, 0f, 0f),
                    clockWidth = 4.65f,
                    clockHeight = 1.95f,
                    bezelAlpha = 1f,
                    glassOpacity = 0.92f,
                    isSkyGlassMode = false,
                    clockCameraRelative = false,
                    clockCamOffsetX = 0f,
                    clockCamOffsetY = 0f,
                    clockCamDist = 5f
                )
            }
        }

        // --- C. EPIC 3D PANNING TRANSITION (MOUNTING / PARKING HONDA ADV 160) ---
        if (buddyState.activity == BuddyActivity.MOUNTING_ADV160_HOME ||
            buddyState.activity == BuddyActivity.MOUNTING_ADV160_OFFICE ||
            buddyState.activity == BuddyActivity.PARKING_ADV160 ||
            buddyState.activity == BuddyActivity.ARRIVING_OFFICE_PARK
        ) {
            val isMount = buddyState.activity == BuddyActivity.MOUNTING_ADV160_HOME ||
                buddyState.activity == BuddyActivity.MOUNTING_ADV160_OFFICE
            val isHomeSide = buddyState.activity == BuddyActivity.MOUNTING_ADV160_HOME ||
                buddyState.activity == BuddyActivity.PARKING_ADV160
            // 0 = room architectural view, 1 = heroic low 3/4 ADV 160 tracking angle!
            val epicPan = if (isMount) {
                Mat4Util.smoothStep(((p - 0.12f) / 0.84f).coerceIn(0f, 1f))
            } else {
                1f - Mat4Util.smoothStep(((p - 0.10f) / 0.82f).coerceIn(0f, 1f))
            }
            val bikePos = buddyLocal.bikePos
            val dirSign = if (isHomeSide) -1f else 1f // Home bike rolls -X, Office bike rolls +X

            val roomEyeX = if (isHomeSide) -3.10f else 2.25f
            val roomEye = Vec3(roomEyeX, 2.35f, computeSafeCameraDistZ(4.55f, 40f, aspect, 8.20f))
            val roomTarget = Vec3(roomEyeX, 1.92f, -0.6f)

            // Keep hero camera cleanly in front of the x=-4.20 / x=+4.85 glass walls with zero wall clipping!
            val heroEye = Vec3(
                bikePos.x - dirSign * 2.95f,
                1.48f,
                bikePos.z + (if (isHomeSide) 3.15f else 3.55f)
            )
            val heroTarget = Vec3(
                bikePos.x + dirSign * 1.45f,
                1.02f,
                bikePos.z - 0.35f
            )

            // Keep wall clock on its clean unobstructed architectural wall position before detaching to sky-glass
            val wallClockPos = if (isHomeSide) Vec3(-0.95f, 3.22f, -2.00f) else Vec3(0f, 3.16f, -2.00f)
            val wallClockW = if (isHomeSide) 4.85f else 5.00f
            val wallClockH = if (isHomeSide) 1.98f else 2.04f
            val skyW = if (aspect >= 1.12f) 2.35f else 2.15f
            val skyH = if (aspect >= 1.12f) 0.98f else 0.90f
            return CameraTargetState(
                eye = roomEye.lerp(heroEye, epicPan),
                target = roomTarget.lerp(heroTarget, epicPan),
                fovYDeg = 40f + 10f * epicPan,
                clockPos = wallClockPos,
                clockRot = Quat.IDENTITY,
                clockWidth = wallClockW + (skyW - wallClockW) * epicPan,
                clockHeight = wallClockH + (skyH - wallClockH) * epicPan,
                bezelAlpha = 1f + (0.12f - 1f) * epicPan,
                glassOpacity = 0.92f + (0.36f - 0.92f) * epicPan,
                isSkyGlassMode = epicPan > 0.55f,
                clockCameraRelative = epicPan > 0.55f,
                clockCamOffsetX = if (aspect >= 1.12f) -1.10f else 0f,
                clockCamOffsetY = if (aspect >= 1.12f) 1.48f else 1.62f,
                clockCamDist = 5.4f
            )
        }

        // --- D. UNIFIED 3D ARCHITECTURAL STUDIO OFFICE ---
        if (worldKind == WorldKind.OFFICE) {
            val focusX = (buddyLocal.pos.x * 0.28f).coerceIn(-1.1f, 1.4f)
            val fov = 40f
            val distZ = computeSafeCameraDistZ(4.25f, fov, aspect, minDist = 7.85f)
            return CameraTargetState(
                eye = Vec3(focusX, 2.25f, distZ),
                target = Vec3(focusX * 0.85f, 1.92f, -0.85f),
                fovYDeg = fov,
                // Recessed right into the upper limestone plaster wall cleanly between beams, shelves & wall art!
                clockPos = Vec3(0f, 3.16f, -2.00f),
                clockRot = Quat.IDENTITY,
                clockWidth = 5.00f,
                clockHeight = 2.04f,
                bezelAlpha = 1f,
                glassOpacity = 0.92f,
                isSkyGlassMode = false,
                clockCameraRelative = false,
                clockCamOffsetX = 0f,
                clockCamOffsetY = 0f,
                clockCamDist = 5f
            )
        }

        // --- E. UNIFIED FULL CONNECTED MULTI-ROOM 3D APARTMENT (PORCH -> LIVING -> BEDROOM SUITE) ---
        val isBedroomFocus = buddyState.phase == DailyPhase.SLEEPING ||
            buddyState.phase == DailyPhase.WAKING_UP ||
            buddyState.phase == DailyPhase.PRE_BED_ROUTINE ||
            buddyLocal.pos.x > 1.85f
        val isPorchFocus = buddyState.phase == DailyPhase.ARRIVING_HOME ||
            buddyState.activity == BuddyActivity.LEAVING_HOME_TO_BIKE ||
            buddyLocal.pos.x < -3.8f

        val roomTargetX = when {
            isBedroomFocus -> {
                // Smoothly center on Bedroom Suite (Wardrobe -> Vanity -> Oak Bed Headboard)
                buddyLocal.pos.x.coerceIn(3.85f, 4.75f)
            }
            isPorchFocus -> {
                // Frame Porch, Parked ADV 160, Entry Door & unobstructed Living Wall Clock cleanly!
                -3.10f
            }
            else -> {
                // Frame Living Room, Kitchenette, Sofa & open archway glimpsing Bedroom!
                buddyLocal.pos.x.coerceIn(-2.05f, 0.35f)
            }
        }

        val clockWallX = if (isBedroomFocus) 4.45f else -0.95f
        val clockW = if (isBedroomFocus) 4.20f else 4.85f
        val clockH = if (isBedroomFocus) 1.76f else 1.98f

        val fov = 40f
        val halfSpanW = when {
            isPorchFocus -> 4.55f
            isBedroomFocus -> 3.85f
            else -> 4.20f
        }
        val minDist = if (isPorchFocus) 8.20f else 7.75f
        val distZ = computeSafeCameraDistZ(halfSpanW, fov, aspect, minDist = minDist)
        val camY = if (buddyState.phase == DailyPhase.SLEEPING) 2.15f else 2.28f

        return CameraTargetState(
            eye = Vec3(roomTargetX, camY, distZ),
            target = Vec3(roomTargetX, 1.88f, -0.85f),
            fovYDeg = fov,
            clockPos = Vec3(clockWallX, 3.22f, -2.00f),
            clockRot = Quat.IDENTITY,
            clockWidth = clockW,
            clockHeight = clockH,
            bezelAlpha = 1f,
            glassOpacity = 0.92f,
            isSkyGlassMode = false,
            clockCameraRelative = false,
            clockCamOffsetX = 0f,
            clockCamOffsetY = 0f,
            clockCamDist = 5f
        )
    }

    private fun computeSafeCameraDistZ(
        requiredHalfWidth: Float,
        fovYDeg: Float,
        aspect: Float,
        minDist: Float
    ): Float {
        val halfFovYRad = Math.toRadians(fovYDeg.toDouble()) * 0.5
        val tanHalfY = tan(halfFovYRad).toFloat().coerceAtLeast(0.1f)
        val tanHalfX = (tanHalfY * aspect.coerceIn(0.42f, 2.8f)).coerceAtLeast(0.12f)
        val dist = (requiredHalfWidth / tanHalfX) + 1.15f
        return max(dist, minDist)
    }

    private fun computeFinalClockModelMatrix(
        finalEye: Vec3,
        finalTarget: Vec3,
        targetCam: CameraTargetState,
        oledDriftX: Float,
        oledDriftY: Float
    ): FloatArray {
        val wallMatrix = Mat4Util.trs(
            pos = curClockPos + Vec3(oledDriftX * 0.5f, oledDriftY * 0.5f, 0f),
            rot = curClockRot
        )

        if (curSkyGlassBlend < 0.01f && !targetCam.clockCameraRelative) {
            return wallMatrix
        }

        // Camera-relative billboarded sky-glass placement in upper-left twilight sky
        val forward = (finalTarget - finalEye).normalized()
        val right = forward.cross(Vec3.UP).normalized()
        val up = right.cross(forward).normalized()
        val skyPos = finalEye +
            forward * targetCam.clockCamDist +
            right * targetCam.clockCamOffsetX +
            up * targetCam.clockCamOffsetY

        // Build rotation matrix whose +Z points back toward camera (-forward), +X = right, +Y = up
        val back = -forward
        val skyBillboardRot = floatArrayOf(
            right.x, right.y, right.z, 0f,
            up.x, up.y, up.z, 0f,
            back.x, back.y, back.z, 0f,
            skyPos.x, skyPos.y, skyPos.z, 1f
        )

        if (curSkyGlassBlend >= 0.99f) {
            return skyBillboardRot
        }

        // Smooth blend during epic mounting/parking transition
        val blendPos = (curClockPos + Vec3(oledDriftX * 0.5f, oledDriftY * 0.5f, 0f))
            .lerp(skyPos, curSkyGlassBlend)
        val skyYawDeg = Math.toDegrees(atan2(back.x.toDouble(), back.z.toDouble())).toFloat()
        val skyQuat = Quat.fromEuler(0f, skyYawDeg, 0f)
        val blendRot = Quat.slerp(curClockRot, skyQuat, curSkyGlassBlend)
        return Mat4Util.trs(blendPos, blendRot)
    }

    // =========================================================================
    // 4. Dynamic 4-Point Lighting Environment per World
    // =========================================================================

    private fun buildLightingEnvironment(
        worldKind: WorldKind,
        isSplit: Boolean,
        splitDioramaMatrix: FloatArray,
        solar: SolarSnapshot,
        clockWorldCenter: Vec3,
        buddyState: BuddyRenderState,
        buddyLocal: BuddyPlacement3D,
        focusState: FocusTimerState,
        isAlarmRinging: Boolean,
        animTimeSec: Float
    ): LightingEnvironment {
        val lights = ArrayList<PointLight3D>(4)
        fun xform(local: Vec3): Vec3 =
            if (isSplit) Mat4Util.transformPoint(splitDioramaMatrix, local) else local

        when (worldKind) {
            WorldKind.OFFICE -> {
                // 1. Recessed wall clock glow casting warm light onto timber rafters & desk
                lights.add(
                    PointLight3D(
                        position = clockWorldCenter + Vec3(0f, -0.15f, 0.85f),
                        color = solar.clockGlowColor,
                        intensity = 0.75f * solar.clockGlowIntensity,
                        radius = 7.5f
                    )
                )
                // 2. Articulated banker desk lamp (warmer & brighter during active Focus timer!)
                val focusBoost = if (focusState.isActive && !focusState.isPaused) 0.28f else 0f
                lights.add(
                    PointLight3D(
                        position = xform(Vec3(OFFICE_DESK_X + 0.62f, 1.32f, -0.88f)),
                        color = Color3.fromHex(0xFFD08A),
                        intensity = 0.85f + 0.45f * solar.nightFactor + focusBoost,
                        radius = 4.6f
                    )
                )
                // 3. Espresso bar pendant lamp
                lights.add(
                    PointLight3D(
                        position = xform(Vec3(OFFICE_ESPRESSO_X, 2.38f, -1.25f)),
                        color = Color3.fromHex(0xFFBE76),
                        intensity = 0.72f + 0.35f * solar.nightFactor,
                        radius = 4.8f
                    )
                )
                // 4. Sunlight bounce from tall left architectural windows (or ADV 160 headlight when mounting)
                if (buddyLocal.bikeHeadlightOn) {
                    lights.add(
                        PointLight3D(
                            position = xform(buddyLocal.bikePos + Vec3(1.4f, 0.72f, 0f)),
                            color = Color3.fromHex(0xFFF4D6),
                            intensity = 1.65f,
                            radius = 6.5f
                        )
                    )
                } else {
                    lights.add(
                        PointLight3D(
                            position = xform(Vec3(-4.2f, 2.1f, 0.1f)),
                            color = solar.sunColor,
                            intensity = 0.75f * solar.daylight + 0.35f * solar.duskFactor + 0.18f * solar.nightFactor,
                            radius = 6.5f
                        )
                    )
                }
            }

            WorldKind.HOME -> {
                // 1. Recessed wall clock glow (or floating studio clock glow in Split View)
                val alarmPulse = if (isAlarmRinging) 0.35f * (0.5f + 0.5f * sin(animTimeSec * 9f)) else 0f
                lights.add(
                    PointLight3D(
                        position = clockWorldCenter + Vec3(0f, -0.15f, 0.90f),
                        color = solar.clockGlowColor,
                        intensity = (0.72f * solar.clockGlowIntensity + alarmPulse),
                        radius = 8.2f
                    )
                )
                // 2. Warm living room floor lamp (dims quietly when Buddy is asleep!)
                val livingLampInt = if (buddyState.phase == DailyPhase.SLEEPING) {
                    0.10f
                } else {
                    0.82f + 0.38f * solar.nightFactor + 0.25f * solar.duskFactor
                }
                lights.add(
                    PointLight3D(
                        position = xform(Vec3(HOME_SOFA_X - 1.32f, 1.82f, -1.05f)),
                        color = Color3.fromHex(0xFFCA80),
                        intensity = livingLampInt,
                        radius = 6.2f
                    )
                )
                // 3. Porch hanging lantern glowing warmly over the parked Honda ADV 160 (or headlight flare)
                if (buddyLocal.bikeHeadlightOn) {
                    lights.add(
                        PointLight3D(
                            position = xform(buddyLocal.bikePos + Vec3(-1.35f, 0.72f, 0f)),
                            color = Color3.fromHex(0xFFF3D4),
                            intensity = 1.65f,
                            radius = 6.8f
                        )
                    )
                } else {
                    lights.add(
                        PointLight3D(
                            position = xform(Vec3(HOME_PORCH_BIKE_X + 0.3f, 2.55f, -0.35f)),
                            color = Color3.fromHex(0xFFBF74),
                            intensity = 0.58f + 0.52f * solar.nightFactor + 0.32f * solar.duskFactor,
                            radius = 5.6f
                        )
                    )
                }
                // 4. Nightstand shaded lamp (physically shuts off when !buddyState.lampOn -> transitions to cool moonlight fill!)
                if (smoothLampGlow > 0.04f) {
                    lights.add(
                        PointLight3D(
                            position = xform(Vec3(BEDROOM_NIGHTSTAND_X, 1.18f, -1.18f)),
                            color = Color3.fromHex(0xFFC980),
                            intensity = (1.18f + alarmPulse) * smoothLampGlow,
                            radius = 5.4f
                        )
                    )
                } else {
                    // Serene cool moonlight pool streaming through tall modern bedroom window onto pillow & duvet!
                    lights.add(
                        PointLight3D(
                            position = xform(Vec3(BED_CENTER_X + 0.65f, 1.95f, -0.85f)),
                            color = Color3.fromHex(0x9BC0EA),
                            intensity = 0.62f + 0.25f * solar.nightFactor,
                            radius = 6.0f
                        )
                    )
                }
            }

            WorldKind.COMMUTE -> {
                val bikePos = buddyLocal.bikePos
                // 1. ADV 160 Dual-LED Headlight pool sweeping across shimmering wet/dry road ahead!
                lights.add(
                    PointLight3D(
                        position = Vec3(bikePos.x + 2.85f, 0.72f, bikePos.z),
                        color = Color3.fromHex(0xFFF3D4),
                        intensity = 1.95f + 0.45f * solar.nightFactor,
                        radius = 12.5f
                    )
                )
                // 2 & 3. Two nearest passing warm streetlamps gliding smoothly from +26m through -6m matching exact fixture parity
                val baseChunk = floor((worldDistMeters - 6.0) / AVENUE_CHUNK_LEN).toLong() + 1L
                val lamp1Idx = baseChunk
                val lamp2Idx = baseChunk + 1L
                val lamp1X = (lamp1Idx.toDouble() * AVENUE_CHUNK_LEN - worldDistMeters).toFloat()
                val lamp2X = (lamp2Idx.toDouble() * AVENUE_CHUNK_LEN - worldDistMeters).toFloat()
                val lamp1Z = if ((lamp1Idx and 1L) == 0L) -3.27f else 2.57f
                val lamp2Z = if ((lamp2Idx and 1L) == 0L) -3.27f else 2.57f
                val lampIntensity = (0.45f + 0.95f * solar.duskFactor + 1.15f * solar.nightFactor).coerceAtMost(1.85f)
                lights.add(
                    PointLight3D(
                        position = Vec3(lamp1X, 4.75f, lamp1Z),
                        color = Color3.fromHex(0xFFBD6E),
                        intensity = lampIntensity,
                        radius = 14.0f
                    )
                )
                lights.add(
                    PointLight3D(
                        position = Vec3(lamp2X, 4.75f, lamp2Z),
                        color = Color3.fromHex(0xFFB866),
                        intensity = lampIntensity * 0.94f,
                        radius = 14.0f
                    )
                )
                // 4. Warm golden-hour twilight rim bounce illuminating Quartz Brown Metallic fairings!
                lights.add(
                    PointLight3D(
                        position = Vec3(bikePos.x - 1.2f, 2.35f, bikePos.z + 2.6f),
                        color = Color3.fromHex(0xFFA866).lerp(Color3.fromHex(0x6D86B8), solar.nightFactor * 0.5f),
                        intensity = 0.65f + 0.45f * solar.duskFactor,
                        radius = 8.5f
                    )
                )
            }
        }

        val fogDensity = when {
            worldKind == WorldKind.COMMUTE -> 0.0145f
            isSplit -> 0.011f
            else -> 0.005f
        }

        return LightingEnvironment(
            skyColor = solar.skyZenith.lerp(solar.skyHorizon, 0.45f),
            groundColor = solar.groundBounce,
            sunDir = solar.sunDir,
            sunColor = solar.sunColor,
            sunIntensity = solar.sunIntensity,
            ambientIntensity = solar.ambientIntensity,
            pointLights = lights,
            fogColor = solar.fogColor,
            fogDensity = fogDensity,
            roadScrollX = if (worldKind == WorldKind.COMMUTE) (worldDistMeters % 2048.0).toFloat() else 0f
        )
    }

    // =========================================================================
    // 5. Sky Backdrop (Smooth Horizon Gradient + Sun/Moon + Stars + Clouds)
    // =========================================================================

    private fun renderSkyBackdrop(
        isSplit: Boolean,
        worldKind: WorldKind,
        solar: SolarSnapshot,
        weather: WeatherState,
        animTimeSec: Float,
        meshes: MeshLibrary,
        unlitProgram: UnlitGlowProgram
    ) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)

        val identity = Mat4Util.identity()
        unlitProgram.bind(identity)

        val topColor = if (isSplit) {
            Color3.fromHex(0xD8D1C6).lerp(Color3.fromHex(0x111318), solar.nightFactor)
                .lerp(Color3.fromHex(0x3D3748), solar.duskFactor * 0.45f)
        } else {
            solar.skyZenith
        }
        val midColor = if (isSplit) {
            Color3.fromHex(0xE2DCD2).lerp(Color3.fromHex(0x171A21), solar.nightFactor)
                .lerp(Color3.fromHex(0x5B4A4E), solar.duskFactor * 0.45f)
        } else {
            solar.skyZenith.lerp(solar.skyHorizon, 0.52f)
        }
        val botColor = if (isSplit) {
            Color3.fromHex(0xCFC7BB).lerp(Color3.fromHex(0x0E1015), solar.nightFactor)
                .lerp(Color3.fromHex(0x473C3E), solar.duskFactor * 0.35f)
        } else {
            solar.skyHorizon
        }

        // Smooth 10-band vertical atmospheric sky gradient in NDC space
        val bands = 10
        val bandH = 2.04f / bands.toFloat()
        for (i in 0 until bands) {
            val f = i.toFloat() / (bands - 1).toFloat()
            val c = if (f < 0.5f) {
                botColor.lerp(midColor, f * 2f)
            } else {
                midColor.lerp(topColor, (f - 0.5f) * 2f)
            }
            val yCenter = -1.0f + (i + 0.5f) * bandH
            val m = Mat4Util.trs(Vec3(0f, yCenter, 0f), Quat.IDENTITY, Vec3(2.04f, bandH * 1.06f, 1f))
            unlitProgram.drawMesh(meshes.unitQuadXY, m, c, alpha = 1f)
        }

        if (!isSplit) {
            // Golden sunset sun glow disc during dusk / commute
            if (solar.duskFactor > 0.15f) {
                val sunX = if (worldKind == WorldKind.COMMUTE) 0.44f else -0.58f
                val sunY = 0.08f + 0.22f * solar.daylight
                val haloM = Mat4Util.trs(Vec3(sunX, sunY, 0f), Quat.IDENTITY, Vec3(0.75f, 0.75f, 1f))
                unlitProgram.drawMesh(
                    meshes.unitQuadXY,
                    haloM,
                    Color3.fromHex(0xFF9F52),
                    alpha = (solar.duskFactor * 0.42f).coerceIn(0f, 0.45f),
                    softEdge = 1f,
                    additive = true
                )
                val coreM = Mat4Util.trs(Vec3(sunX, sunY, 0f), Quat.IDENTITY, Vec3(0.24f, 0.24f, 1f))
                unlitProgram.drawMesh(
                    meshes.unitQuadXY,
                    coreM,
                    Color3.fromHex(0xFFE5A8),
                    alpha = (solar.duskFactor * 0.65f).coerceIn(0f, 0.7f),
                    softEdge = 1f,
                    additive = true
                )
            }

            // Crisp glowing crescent/full moon + twinkling stars at night & deep twilight
            if (solar.nightFactor > 0.25f) {
                val starAlphaBase = ((solar.nightFactor - 0.25f) / 0.75f).coerceIn(0f, 1f)
                val moonX = if (worldKind == WorldKind.COMMUTE) 0.62f else 0.66f
                val moonY = 0.66f
                val moonHalo = Mat4Util.trs(Vec3(moonX, moonY, 0f), Quat.IDENTITY, Vec3(0.32f, 0.32f, 1f))
                unlitProgram.drawMesh(
                    meshes.unitQuadXY,
                    moonHalo,
                    Color3.fromHex(0xB8D2F5),
                    alpha = 0.25f * starAlphaBase,
                    softEdge = 1f,
                    additive = true
                )
                val moonDisc = Mat4Util.trs(Vec3(moonX, moonY, 0f), Quat.IDENTITY, Vec3(0.085f, 0.115f, 1f))
                unlitProgram.drawMesh(
                    meshes.unitQuadXY,
                    moonDisc,
                    Color3.fromHex(0xEEF4FF),
                    alpha = 0.88f * starAlphaBase,
                    softEdge = 0.7f
                )

                val starCount = 26
                for (s in 0 until starCount) {
                    val sx = -0.94f + chunkHash(s.toLong(), 19L) * 1.88f
                    val sy = 0.15f + chunkHash(s.toLong(), 37L) * 0.80f
                    val twinkle = 0.45f + 0.55f * sin(animTimeSec * (1.6f + chunkHash(s.toLong(), 53L) * 2.5f) + s)
                    val sz = 0.008f + 0.007f * chunkHash(s.toLong(), 71L)
                    val sm = Mat4Util.trs(Vec3(sx, sy, 0f), Quat.IDENTITY, Vec3(sz, sz * 1.4f, 1f))
                    unlitProgram.drawMesh(
                        meshes.unitQuadXY,
                        sm,
                        Color3.fromHex(0xE8F0FF),
                        alpha = starAlphaBase * twinkle * 0.78f,
                        softEdge = 0.8f,
                        additive = true
                    )
                }
            }

            // Soft drifting clouds during commute / outdoor sky
            if (worldKind == WorldKind.COMMUTE && weather.weatherCondition != WeatherCondition.CLEAR) {
                val cloudColor = Color3.fromHex(0xE6E8EC)
                    .lerp(Color3.fromHex(0xD88760), solar.duskFactor * 0.75f)
                    .lerp(Color3.fromHex(0x283042), solar.nightFactor * 0.85f)
                for (c in 0 until 6) {
                    val cx = (((chunkHash(c.toLong(), 109L) * 2.4f - animTimeSec * (0.014f + c * 0.002f)) % 2.4f) + 2.4f) % 2.4f - 1.2f
                    val cy = 0.34f + chunkHash(c.toLong(), 127L) * 0.42f
                    val cw = 0.38f + chunkHash(c.toLong(), 149L) * 0.35f
                    val ch = 0.10f + chunkHash(c.toLong(), 163L) * 0.08f
                    val cm = Mat4Util.trs(Vec3(cx, cy, 0f), Quat.IDENTITY, Vec3(cw, ch, 1f))
                    unlitProgram.drawMesh(meshes.unitQuadXY, cm, cloudColor, alpha = 0.36f, softEdge = 1f)
                }
            }
        }

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(true)
    }

    // =========================================================================
    // 6. Zero-Divider Single-Studio Split Stage
    // =========================================================================

    private fun renderSingleStudioSplitStage(
        solar: SolarSnapshot,
        clockPos: Vec3,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram,
        unlitProgram: UnlitGlowProgram
    ) {
        // ONE continuous architectural studio floor (warm stone day / obsidian matte night) — ZERO divider line!
        val floorColor = Color3.fromHex(0xCFC6B8)
            .lerp(Color3.fromHex(0x181B21), solar.nightFactor)
            .lerp(Color3.fromHex(0x493D3C), solar.duskFactor * 0.35f)
        val studioFloorMat = Material3D(
            baseColor = floorColor,
            metallic = 0.04f,
            roughness = 0.72f,
            patternMode = 2,
            patternScale = 0.9f
        )
        drawBox(litProgram, meshes.unitPlane, Mat4Util.identity(), Vec3(0f, -0.02f, -1.0f), Vec3(36f, 1f, 26f), studioFloorMat)

        // Soft warm contact glow pool cast onto the shared studio floor beneath the floating 3D frosted clock
        val glowPoolM = Mat4Util.trs(
            pos = Vec3(clockPos.x, 0.01f, clockPos.z + 0.15f),
            rot = Quat.fromEuler(-90f, 0f, 0f),
            scale = Vec3(6.2f, 2.8f, 1f)
        )
        unlitProgram.drawMesh(
            meshes.unitQuadXY,
            glowPoolM,
            solar.clockGlowColor,
            alpha = (0.18f + 0.24f * solar.nightFactor) * solar.clockGlowIntensity.coerceAtMost(1.2f),
            softEdge = 1f,
            additive = true
        )
    }

    // =========================================================================
    // 7. Unified 3D Studio Office Loft (and Split 35° Isometric Cutaway)
    // =========================================================================

    private fun renderOfficeLoftWorld(
        rootMatrix: FloatArray,
        isSplit: Boolean,
        solar: SolarSnapshot,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        buddyLocal: BuddyPlacement3D,
        focusState: FocusTimerState,
        animTimeSec: Float,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram,
        unlitProgram: UnlitGlowProgram
    ) {
        val limestoneMat = limestoneWallMaterial(solar)
        val oakFloorMat = oakWoodMaterial(solar, roughness = 0.56f, scale = 1.6f)
        val oakMat = oakWoodMaterial(solar, roughness = 0.50f, scale = 2.6f)
        val walnutMat = walnutWoodMaterial(solar)
        val steelMat = brushedSteelMaterial()

        // --- Architectural Shell: Warm Oak Floor, Limestone Back & Left Window Walls ---
        // Floor slab (interior loft -5.4..+4.8)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-0.3f, -0.09f, 0.1f), Vec3(10.6f, 0.18f, 4.8f), oakFloorMat)
        // Baseboard skirting along back wall
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(-0.3f, 0.08f, -2.08f), Vec3(10.4f, 0.16f, 0.06f), walnutMat)

        // Back limestone plaster wall (height 4.65m clearing recessed clock & ceiling rafters)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-0.3f, 2.30f, -2.24f), Vec3(10.6f, 4.65f, 0.24f), limestoneMat)

        // Recessed shadow-gap trim behind wall-mounted clock (Unified Mode, cleanly clearing backChamber!)
        if (!isSplit && curSkyGlassBlend < 0.35f) {
            drawBox(
                litProgram, meshes.unitBox, rootMatrix,
                Vec3(0f, 3.16f, -2.105f),
                Vec3(curClockW + 0.22f, curClockH + 0.22f, 0.03f),
                MAT_CLOCK_RECESS
            )
        }

        // 6 Spaced Architectural Oak Ceiling Timber Beams (y = 4.46m cleanly above recessed clock!)
        val beamXs = floatArrayOf(-4.2f, -2.5f, -0.8f, 0.9f, 2.6f, 4.3f)
        for (bx in beamXs) {
            drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(bx, 4.46f, -0.15f), Vec3(0.24f, 0.26f, 4.4f), oakMat)
        }
        // Upper beam header rail along back wall
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-0.3f, 4.46f, -2.06f), Vec3(10.6f, 0.22f, 0.20f), oakMat)

        // --- Tall Left Architectural Windows (x = -5.45f) with live sky, clouds, rain & sun shafts ---
        // Lower sill wall & upper header
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-5.48f, 0.28f, 0.1f), Vec3(0.22f, 0.56f, 4.6f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-5.48f, 4.24f, 0.1f), Vec3(0.22f, 0.58f, 4.6f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-5.48f, 2.28f, -2.02f), Vec3(0.22f, 4.55f, 0.42f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-5.48f, 2.28f, 2.15f), Vec3(0.22f, 4.55f, 0.35f), limestoneMat)
        // Dark brushed-steel architectural mullions
        for (mz in floatArrayOf(-1.72f, -0.45f, 0.82f, 1.92f)) {
            drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(-5.42f, 2.22f, mz), Vec3(0.08f, 3.38f, 0.06f), steelMat)
        }
        for (my in floatArrayOf(0.58f, 1.92f, 3.15f, 3.90f)) {
            drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(-5.42f, my, 0.10f), Vec3(0.08f, 0.055f, 3.66f), steelMat)
        }
        // Live window sky backdrop pane just outside window + drifting 3D clouds
        val winSkyColor = solar.skyHorizon.lerp(solar.skyZenith, 0.35f)
        val winSkyM = Mat4Util.multiply(
            rootMatrix,
            Mat4Util.trs(Vec3(-5.78f, 2.22f, 0.10f), Quat.fromEuler(0f, 90f, 0f), Vec3(3.62f, 3.32f, 1f))
        )
        unlitProgram.drawMesh(meshes.unitQuadXY, winSkyM, winSkyColor, alpha = 0.96f)
        // Drifting 3D clouds visible through the tall left architectural windows
        val cloudTint = Color3.fromHex(0xF6F3EC)
            .lerp(Color3.fromHex(0xF0A068), solar.duskFactor * 0.7f)
            .lerp(Color3.fromHex(0x2A3244), solar.nightFactor * 0.85f)
        for (ci in 0 until 3) {
            val cz = (((ci * 1.35f + animTimeSec * (0.14f + ci * 0.03f)) % 3.4f) - 1.7f)
            val cy = 2.65f + (ci % 2) * 0.45f
            val cm = Mat4Util.multiply(
                rootMatrix,
                Mat4Util.trs(Vec3(-5.68f, cy, cz), Quat.fromEuler(0f, 90f, 0f), Vec3(0.95f, 0.34f, 1f))
            )
            unlitProgram.drawMesh(meshes.unitQuadXY, cm, cloudTint, alpha = 0.52f, softEdge = 1f)
        }
        // Warm diagonal window sun shaft onto oak floor during daylight/dusk
        if (solar.daylight > 0.2f || solar.duskFactor > 0.25f) {
            val shaftAlpha = (0.12f * solar.daylight + 0.16f * solar.duskFactor).coerceIn(0f, 0.20f)
            val shaftM = Mat4Util.multiply(
                rootMatrix,
                Mat4Util.trs(Vec3(-3.85f, 1.55f, 0.15f), Quat.fromEuler(0f, 0f, -34f), Vec3(3.2f, 2.7f, 1f))
            )
            unlitProgram.drawMesh(meshes.unitQuadXY, shaftM, solar.sunColor, alpha = shaftAlpha, softEdge = 1f, additive = true)
        }

        // --- Lush Potted 3D Monstera by Left Window ---
        drawPottedMonstera(litProgram, meshes, rootMatrix, Vec3(-4.58f, 0f, -1.35f), scale = 1.05f, animTimeSec = animTimeSec)

        // --- Walnut Espresso Bar + Stainless Espresso Machine + Floating Oak Shelves ---
        val espX = OFFICE_ESPRESSO_X
        // Counter base & oak top
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(espX, 0.46f, -1.68f), Vec3(1.88f, 0.92f, 0.66f), walnutMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(espX, 0.94f, -1.66f), Vec3(1.94f, 0.06f, 0.72f), oakMat)
        // Brushed stainless-steel commercial espresso machine
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(espX - 0.12f, 1.21f, -1.72f), Vec3(0.58f, 0.48f, 0.44f), MAT_STAINLESS)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(espX - 0.12f, 1.47f, -1.72f), Vec3(0.54f, 0.05f, 0.40f), steelMat)
        // Grouphead & portafilter
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(espX - 0.12f, 1.18f, -1.46f), Vec3(0.11f, 0.08f, 0.11f), MAT_STAINLESS)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(espX - 0.12f, 1.00f, -1.48f), Vec3(0.46f, 0.04f, 0.16f), steelMat)
        // Ceramic espresso mugs lined on top & counter
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(espX + 0.48f, 1.03f, -1.58f), Vec3(0.09f, 0.11f, 0.09f), MAT_CERAMIC_IVORY)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(espX + 0.66f, 1.03f, -1.66f), Vec3(0.09f, 0.11f, 0.09f), MAT_TERRACOTTA)
        // Floating oak shelves shifted cleanly left of the recessed Office wall clock (X <= -2.80m!)
        val shelfX = espX - 0.35f
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(shelfX, 1.78f, -1.96f), Vec3(1.30f, 0.05f, 0.28f), oakMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(shelfX, 2.18f, -1.96f), Vec3(1.15f, 0.05f, 0.28f), oakMat)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(shelfX - 0.36f, 1.90f, -1.94f), Vec3(0.12f, 0.18f, 0.12f), MAT_TERRACOTTA)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(shelfX + 0.28f, 1.89f, -1.94f), Vec3(0.10f, 0.15f, 0.10f), MAT_CERAMIC_IVORY)
        // Hanging warm brass pendant light
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(espX, 3.48f, -1.45f), Vec3(0.015f, 1.85f, 0.015f), steelMat)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(espX, 2.52f, -1.45f), Vec3(0.28f, 0.18f, 0.28f), MAT_BRASS)
        drawSphere(litProgram, meshes.unitSphere, rootMatrix, Vec3(espX, 2.40f, -1.45f), Vec3(0.13f, 0.13f, 0.13f), MAT_WARM_BULB_ON)

        // --- Centered Oak Work Desk + Glowing Monitor + Articulated Banker Lamp + Ergonomic Chair ---
        val deskX = OFFICE_DESK_X
        val deskZ = -1.02f
        // Warm woven under-desk rug
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(deskX + 0.4f, 0.01f, -0.35f), Vec3(3.4f, 0.02f, 2.3f), MAT_WOOL_RUG)
        // Oak desktop (top at Y = 0.74m, matching Buddy typing hands!)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(deskX, 0.715f, deskZ), Vec3(1.92f, 0.055f, 0.84f), oakMat)
        // Brushed steel A-frame desk legs
        for (sx in floatArrayOf(-0.84f, 0.84f)) {
            for (sz in floatArrayOf(-0.32f, 0.32f)) {
                drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(deskX + sx, 0.35f, deskZ + sz), Vec3(0.055f, 0.70f, 0.055f), steelMat)
            }
            drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(deskX + sx, 0.14f, deskZ), Vec3(0.045f, 0.045f, 0.66f), steelMat)
        }
        // Sleek widescreen monitor + stand + subtle glowing screen
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(deskX, 0.76f, deskZ - 0.24f), Vec3(0.24f, 0.025f, 0.18f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(deskX, 0.94f, deskZ - 0.26f), Vec3(0.06f, 0.36f, 0.04f), steelMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(deskX, 1.13f, deskZ - 0.21f), Vec3(0.86f, 0.46f, 0.045f), steelMat)
        val screenGlow = if (focusState.isActive) Color3.fromHex(0x6494B8) else Color3.fromHex(0x4E7A9C)
        drawBox(
            litProgram, meshes.unitBox, rootMatrix, Vec3(deskX, 1.13f, deskZ - 0.174f), Vec3(0.80f, 0.40f, 0.01f),
            Material3D(baseColor = Color3.fromHex(0x1C2836), emissive = screenGlow.scaled(0.75f), roughness = 0.18f)
        )
        // Low-profile keyboard & mouse pad on desk
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(deskX - 0.05f, 0.755f, deskZ + 0.16f), Vec3(0.42f, 0.02f, 0.15f), steelMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(deskX + 0.30f, 0.755f, deskZ + 0.16f), Vec3(0.09f, 0.02f, 0.12f), MAT_CERAMIC_IVORY)
        // Articulated brass banker desk lamp on right corner of desk
        val lampBase = Vec3(deskX + 0.68f, 0.76f, deskZ - 0.14f)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, lampBase, Vec3(0.16f, 0.035f, 0.16f), MAT_BRASS)
        drawSegment(litProgram, meshes.unitCylinder, rootMatrix, lampBase, lampBase + Vec3(0.08f, 0.34f, 0f), 0.016f, MAT_BRASS)
        drawSegment(litProgram, meshes.unitCylinder, rootMatrix, lampBase + Vec3(0.08f, 0.34f, 0f), lampBase + Vec3(-0.08f, 0.52f, 0.08f), 0.015f, MAT_BRASS)
        drawBox(
            litProgram, meshes.unitBeveledBox, rootMatrix,
            lampBase + Vec3(-0.12f, 0.50f, 0.10f), Vec3(0.24f, 0.09f, 0.14f),
            Material3D(baseColor = Color3.fromHex(0x2F6B4E), metallic = 0.12f, roughness = 0.28f, emissive = Color3.fromHex(0x2A5E3E))
        )
        drawSphere(litProgram, meshes.unitSphere, rootMatrix, lampBase + Vec3(-0.12f, 0.44f, 0.10f), Vec3(0.08f, 0.06f, 0.08f), MAT_WARM_BULB_ON)

        // Ergonomic 3D Desk Chair (seat cushion top at EXACT Y = 0.44m matching Buddy TYPING_AT_DESK!)
        val chairPos = Vec3(deskX, 0f, OFFICE_DESK_CHAIR_Z)
        drawErgonomicChair(litProgram, meshes, rootMatrix, chairPos, facingNegZ = true)

        // --- Cozy Break Nook (right-mid loft) ---
        val brkX = OFFICE_BREAK_X
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(brkX, 0.72f, -1.05f), Vec3(0.95f, 0.05f, 0.95f), walnutMat)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(brkX, 0.36f, -1.05f), Vec3(0.10f, 0.72f, 0.10f), steelMat)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(brkX, 0.02f, -1.05f), Vec3(0.52f, 0.03f, 0.52f), steelMat)
        // Minimalist break chair
        drawMinimalChair(litProgram, meshes, rootMatrix, Vec3(brkX, 0f, -0.42f), oakMat, MAT_WOOL_SOFA)
        // Framed architectural wall art shifted cleanly right of the recessed Office wall clock (X >= +2.97m!)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(brkX + 0.45f, 1.95f, -2.09f), Vec3(0.86f, 1.06f, 0.045f), walnutMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(brkX + 0.45f, 1.95f, -2.052f), Vec3(0.74f, 0.94f, 0.015f), MAT_CANVAS_ART)

        // --- Glass Exit Door (x = +4.85f) + Outdoor Sidewalk Curb & Parked Quartz Brown Metallic Honda ADV 160 ---
        // Right glass partition wall with steel mullions & open doorway
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(4.85f, 2.30f, -1.55f), Vec3(0.14f, 4.60f, 1.1f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(4.85f, 3.55f, 0.45f), Vec3(0.14f, 2.10f, 2.95f), limestoneMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(4.85f, 1.25f, -0.96f), Vec3(0.08f, 2.50f, 0.08f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(4.85f, 1.25f, 0.65f), Vec3(0.08f, 2.50f, 0.08f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(4.85f, 2.48f, -0.15f), Vec3(0.08f, 0.08f, 1.66f), steelMat)
        // Translucent architectural glass exit door panel
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(4.85f, 1.24f, -0.15f), Vec3(0.03f, 2.40f, 1.52f), MAT_ARCH_GLASS)

        // Outdoor concrete curb + asphalt street outside Office where Honda ADV 160 parks
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(6.8f, -0.09f, 0.1f), Vec3(4.2f, 0.18f, 5.2f), MAT_CONCRETE_CURB)
        if (!isSplit) {
            // Extend asphalt street right past the office curb so mounting transition rolls seamlessly onto the road!
            val isWet = weather.weatherCondition == WeatherCondition.RAIN || weather.weatherCondition == WeatherCondition.THUNDERSTORM
            val roadMat = asphaltRoadMaterial(isWet)
            drawBox(litProgram, meshes.unitPlane, rootMatrix, Vec3(14.5f, -0.01f, 0.4f), Vec3(20f, 1f, 9f), roadMat)
        }
        // Outdoor bollard light beside curb
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(5.32f, 0.42f, -1.35f), Vec3(0.11f, 0.84f, 0.11f), steelMat)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(5.32f, 0.86f, -1.35f), Vec3(0.10f, 0.10f, 0.10f), MAT_WARM_BULB_ON)

        // Parked (or mounting/arriving) Quartz Brown Metallic Honda ADV 160!
        val bikeMatrix = Mat4Util.multiply(
            rootMatrix,
            Mat4Util.trs(
                pos = buddyLocal.bikePos,
                rot = Quat.fromEuler(buddyLocal.bikeRollDeg, buddyLocal.bikeYawDeg, 0f)
            )
        )
        HondaAdv160Mesh3D.draw(
            litProgram = litProgram,
            unlitProgram = unlitProgram,
            meshes = meshes,
            rootMatrix = bikeMatrix,
            wheelSpinDeg = buddyLocal.bikeWheelSpinDeg,
            suspensionBounceY = buddyLocal.bikeSuspensionBounceY,
            kickstandDown = buddyLocal.bikeKickstandDown,
            headlightOn = buddyLocal.bikeHeadlightOn,
            taillightOn = buddyLocal.bikeTaillightOn
        )
    }

    // =========================================================================
    // 8. Full Connected Multi-Room 3D Apartment + Porch + Bedroom Suite!
    //    Porch (-6.8..-4.2) -> Living/Kitchen (-4.2..+2.0) -> Archway (+2.0) -> Bedroom Suite (+2.0..+6.8)
    // =========================================================================

    private fun renderConnectedApartmentWorld(
        rootMatrix: FloatArray,
        isSplit: Boolean,
        solar: SolarSnapshot,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        buddyPose: HumanoidPose,
        buddyLocal: BuddyPlacement3D,
        sleepPosition: SleepPosition,
        isAlarmRinging: Boolean,
        animTimeSec: Float,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram,
        unlitProgram: UnlitGlowProgram
    ) {
        val limestoneMat = limestoneWallMaterial(solar)
        val oakFloorMat = oakWoodMaterial(solar, roughness = 0.56f, scale = 1.6f)
        val oakMat = oakWoodMaterial(solar, roughness = 0.50f, scale = 2.5f)
        val walnutMat = walnutWoodMaterial(solar)
        val steelMat = brushedSteelMaterial()

        // --- A. EXTERIOR PORCH (x = -7.0 .. -4.20, cleanly butted to Interior at x = -4.20 with zero overlap!) ---
        // Stone porch deck (stepped slightly down at y = -0.105f for natural exterior threshold & zero Z-fighting)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-5.60f, -0.105f, 0.1f), Vec3(2.80f, 0.18f, 4.8f), MAT_CONCRETE_CURB)
        // Porch rear exterior limestone wall & wood-slat architectural overhang
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-5.60f, 2.30f, -2.24f), Vec3(2.80f, 4.65f, 0.24f), limestoneMat)
        for (slat in 0 until 6) {
            val sz = -1.95f + slat * 0.62f
            drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-5.60f, 3.65f, sz), Vec3(2.80f, 0.08f, 0.24f), oakMat)
        }
        // Porch timber support post
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-6.75f, 1.82f, 1.85f), Vec3(0.16f, 3.64f, 0.16f), walnutMat)
        // Hanging glowing porch lantern above the parked Honda ADV 160
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(-5.25f, 3.22f, -0.35f), Vec3(0.018f, 0.85f, 0.018f), steelMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-5.25f, 2.75f, -0.35f), Vec3(0.24f, 0.30f, 0.24f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(-5.25f, 2.74f, -0.35f), Vec3(0.17f, 0.22f, 0.17f), MAT_WARM_BULB_ON)
        // Woven welcome mat outside glass sliding entry door
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-4.58f, 0.015f, 0.22f), Vec3(0.66f, 0.025f, 1.05f), MAT_WELCOME_MAT)

        // Extend outdoor driveway/avenue past porch (-X) so morning mounting rolls smoothly onto road!
        if (!isSplit) {
            val isWet = weather.weatherCondition == WeatherCondition.RAIN || weather.weatherCondition == WeatherCondition.THUNDERSTORM
            drawBox(litProgram, meshes.unitPlane, rootMatrix, Vec3(-15.5f, -0.01f, 0.4f), Vec3(18f, 1f, 9f), asphaltRoadMaterial(isWet))
        }

        // Glass sliding entry door divider between Porch (x = -4.2) and Living Room
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-4.20f, 2.30f, -1.62f), Vec3(0.16f, 4.60f, 1.15f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(-4.20f, 3.55f, 0.55f), Vec3(0.16f, 2.08f, 3.25f), limestoneMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(-4.20f, 1.24f, -1.02f), Vec3(0.08f, 2.48f, 0.08f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(-4.20f, 1.24f, 0.72f), Vec3(0.08f, 2.48f, 0.08f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(-4.20f, 2.46f, -0.15f), Vec3(0.08f, 0.08f, 1.78f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(-4.20f, 1.24f, -0.15f), Vec3(0.03f, 2.38f, 1.66f), MAT_ARCH_GLASS)

        // Parked (or mounting/parking) Quartz Brown Metallic Honda ADV 160 on Porch!
        if (buddyState.bikeParkedAtHome ||
            buddyState.activity == BuddyActivity.MOUNTING_ADV160_HOME ||
            buddyState.activity == BuddyActivity.PARKING_ADV160
        ) {
            val bikeMatrix = Mat4Util.multiply(
                rootMatrix,
                Mat4Util.trs(
                    pos = buddyLocal.bikePos,
                    rot = Quat.fromEuler(buddyLocal.bikeRollDeg, buddyLocal.bikeYawDeg, 0f)
                )
            )
            HondaAdv160Mesh3D.draw(
                litProgram = litProgram,
                unlitProgram = unlitProgram,
                meshes = meshes,
                rootMatrix = bikeMatrix,
                wheelSpinDeg = buddyLocal.bikeWheelSpinDeg,
                suspensionBounceY = buddyLocal.bikeSuspensionBounceY,
                kickstandDown = buddyLocal.bikeKickstandDown,
                headlightOn = buddyLocal.bikeHeadlightOn,
                taillightOn = buddyLocal.bikeTaillightOn
            )
        }

        // --- B. CONTINUOUS INTERIOR OAK FLOOR & BACK PLASTER WALL (Living + Bedroom Suite: x = -4.20 .. +6.85) ---
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(1.325f, -0.09f, 0.1f), Vec3(11.05f, 0.18f, 4.8f), oakFloorMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(1.325f, 2.30f, -2.24f), Vec3(11.05f, 4.65f, 0.24f), limestoneMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(1.325f, 0.08f, -2.08f), Vec3(11.00f, 0.16f, 0.06f), walnutMat)
        // Exposed warm oak ceiling beams spanning Living + Bedroom Suite (y = 4.46m cleanly clearing clocks!)
        for (bx in floatArrayOf(-3.4f, -1.6f, 0.2f, 2.0f, 3.8f, 5.6f)) {
            drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(bx, 4.46f, -0.15f), Vec3(0.22f, 0.24f, 4.4f), oakMat)
        }

        // --- C. LIVING ROOM & KITCHENETTE (x = -4.2 .. +2.0) ---
        // 1. Wall Key Hook Rack by front entry door (with glinting ADV 160 smart key fob when hung!)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(HOME_KEY_HOOK_X, 1.48f, -2.09f), Vec3(0.46f, 0.18f, 0.04f), walnutMat)
        for (hx in floatArrayOf(-0.14f, 0f, 0.14f)) {
            drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(HOME_KEY_HOOK_X + hx, 1.46f, -2.04f), Vec3(0.025f, 0.06f, 0.025f), MAT_BRASS)
        }
        if (buddyState.keysHungOnHook) {
            drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(HOME_KEY_HOOK_X, 1.38f, -2.03f), Vec3(0.055f, 0.095f, 0.025f), steelMat)
            drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(HOME_KEY_HOOK_X, 1.44f, -2.03f), Vec3(0.032f, 0.014f, 0.032f), MAT_BRASS)
        }

        // 2. Kitchenette Counter, Stove, Tiled Backsplash, Hanging Cabinets & Glowing Kettle/Skillet
        val kitX = HOME_KITCHEN_X
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(kitX, 0.45f, -1.72f), Vec3(1.88f, 0.90f, 0.66f), walnutMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(kitX, 0.925f, -1.70f), Vec3(1.94f, 0.055f, 0.72f), MAT_STONE_COUNTER)
        // Subtle tiled backsplash strip (top 1.53m)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(kitX, 1.24f, -2.08f), Vec3(1.90f, 0.58f, 0.03f), MAT_BACKSPLASH)
        // Hanging minimalist oak upper cabinets (top = 1.98m cleanly clearing Living wall clock bottom!)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(kitX, 1.76f, -1.90f), Vec3(1.88f, 0.44f, 0.36f), oakMat)
        // Stovetop cooktop + burner glow + copper skillet & whistling kettle
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(kitX - 0.12f, 0.962f, -1.68f), Vec3(0.66f, 0.02f, 0.46f), steelMat)
        val isCooking = buddyState.activity == BuddyActivity.COOKING_DINNER ||
            buddyState.activity == BuddyActivity.MORNING_WASH_PREP
        val burnerMat = if (isCooking) {
            Material3D(baseColor = Color3.fromHex(0xE85828), emissive = Color3.fromHex(0xFF6B2A), roughness = 0.2f)
        } else {
            Material3D(baseColor = Color3.fromHex(0x282B30), roughness = 0.5f)
        }
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(kitX - 0.24f, 0.975f, -1.68f), Vec3(0.20f, 0.01f, 0.20f), burnerMat)
        // Skillet + handle
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(kitX - 0.24f, 1.005f, -1.68f), Vec3(0.24f, 0.045f, 0.24f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(kitX - 0.04f, 1.02f, -1.56f), Vec3(0.22f, 0.022f, 0.035f), walnutMat)
        // Kettle
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(kitX + 0.36f, 1.05f, -1.70f), Vec3(0.18f, 0.19f, 0.18f), MAT_TERRACOTTA)
        if (isCooking) {
            drawRisingSteam(unlitProgram, meshes, rootMatrix, Vec3(kitX - 0.24f, 1.12f, -1.68f), animTimeSec)
        }

        // 3. Living Room: Woven Rug, Plush 3D Wool Sofa + Throw Pillows, Floor Lamp, Coffee Table & Walnut TV Console
        val sofaX = HOME_SOFA_X
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(sofaX, 0.012f, 0.15f), Vec3(2.85f, 0.024f, 2.35f), MAT_WOOL_RUG)
        // Plush wool sofa facing +Z (seat cushion top at EXACT Y = 0.41m matching Buddy READING_ON_COUCH/WATCHING_TV!)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(sofaX, 0.20f, HOME_SOFA_SEAT_Z - 0.06f), Vec3(2.10f, 0.34f, 0.86f), MAT_WOOL_SOFA)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(sofaX, 0.365f, HOME_SOFA_SEAT_Z - 0.02f), Vec3(1.88f, 0.10f, 0.78f), MAT_WOOL_SOFA)
        // Sofa backrest & rounded armrests
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(sofaX, 0.66f, HOME_SOFA_SEAT_Z - 0.42f), Vec3(2.10f, 0.56f, 0.22f), MAT_WOOL_SOFA)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(sofaX - 0.96f, 0.50f, HOME_SOFA_SEAT_Z - 0.05f), Vec3(0.20f, 0.36f, 0.86f), MAT_WOOL_SOFA)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(sofaX + 0.96f, 0.50f, HOME_SOFA_SEAT_Z - 0.05f), Vec3(0.20f, 0.36f, 0.86f), MAT_WOOL_SOFA)
        // Warm accent throw pillows
        drawBox(
            litProgram, meshes.unitBeveledBox, rootMatrix,
            Vec3(sofaX - 0.68f, 0.56f, HOME_SOFA_SEAT_Z - 0.22f), Vec3(0.32f, 0.32f, 0.14f),
            MAT_TERRACOTTA, Quat.fromEuler(-12f, 16f, 8f)
        )
        drawBox(
            litProgram, meshes.unitBeveledBox, rootMatrix,
            Vec3(sofaX + 0.68f, 0.56f, HOME_SOFA_SEAT_Z - 0.22f), Vec3(0.32f, 0.32f, 0.14f),
            MAT_SAGE_FABRIC, Quat.fromEuler(-12f, -18f, -6f)
        )
        // Glowing arched brass floor lamp beside sofa
        val flX = sofaX - 1.32f
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(flX, 0.03f, -1.05f), Vec3(0.32f, 0.05f, 0.32f), MAT_BRASS)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(flX, 0.92f, -1.05f), Vec3(0.032f, 1.78f, 0.032f), MAT_BRASS)
        val floorLampOn = buddyState.phase != DailyPhase.SLEEPING
        val shadeMat = if (floorLampOn) MAT_LAMP_SHADE_ON else MAT_LAMP_SHADE_OFF
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(flX, 1.84f, -1.05f), Vec3(0.36f, 0.28f, 0.36f), shadeMat)

        // Low oak coffee table in front of sofa (with steaming dinner plate during EATING_DINNER!)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(sofaX, 0.34f, 0.42f), Vec3(1.18f, 0.055f, 0.58f), oakMat)
        for (lx in floatArrayOf(-0.48f, 0.48f)) {
            for (lz in floatArrayOf(-0.20f, 0.20f)) {
                drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(sofaX + lx, 0.17f, 0.42f + lz), Vec3(0.045f, 0.34f, 0.045f), walnutMat)
            }
        }
        if (buddyState.activity == BuddyActivity.EATING_DINNER) {
            drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(sofaX, 0.385f, 0.40f), Vec3(0.28f, 0.025f, 0.28f), MAT_CERAMIC_IVORY)
            drawSphere(litProgram, meshes.unitSphere, rootMatrix, Vec3(sofaX, 0.415f, 0.40f), Vec3(0.18f, 0.06f, 0.18f), MAT_TERRACOTTA)
            drawRisingSteam(unlitProgram, meshes, rootMatrix, Vec3(sofaX, 0.48f, 0.40f), animTimeSec)
        }

        // Low Walnut TV Console & glowing TV screen (positioned slightly off-axis front-right so it never blocks Buddy!)
        val tvX = sofaX + 0.15f
        val tvZ = 1.48f
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(tvX, 0.22f, tvZ), Vec3(1.38f, 0.38f, 0.34f), walnutMat)
        val tvGlowColor = if (buddyState.activity == BuddyActivity.WATCHING_TV_GAMING) {
            Color3.fromHex(0x5288CC).lerp(Color3.fromHex(0x78C2A4), 0.5f + 0.5f * sin(animTimeSec * 2.2f))
        } else {
            Color3.fromHex(0x161A20)
        }
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(tvX, 0.64f, tvZ), Vec3(1.06f, 0.48f, 0.05f), steelMat)
        drawBox(
            litProgram, meshes.unitBox, rootMatrix, Vec3(tvX, 0.64f, tvZ - 0.028f), Vec3(0.98f, 0.42f, 0.01f),
            Material3D(
                baseColor = Color3.fromHex(0x182230),
                emissive = if (buddyState.activity == BuddyActivity.WATCHING_TV_GAMING) tvGlowColor.scaled(0.85f) else Color3.BLACK,
                roughness = 0.2f
            )
        )

        // Lush Potted 3D Monstera standing just left of the open Bedroom Archway
        drawPottedMonstera(litProgram, meshes, rootMatrix, Vec3(HOME_PLANT_X, 0f, -1.32f), scale = 1.0f, animTimeSec = animTimeSec)

        // --- D. OPEN ARCHITECTURAL PLASTER ARCHWAY (x = +2.0f) CONNECTING LIVING -> BEDROOM SUITE! ---
        // Rear jamb pillar, subtle front stub & tall upper lintel beam — wide seamless walk-through corridor!
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(2.00f, 2.25f, -1.78f), Vec3(0.24f, 4.45f, 0.72f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(2.00f, 3.55f, 0.12f), Vec3(0.24f, 1.85f, 3.95f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(2.00f, 2.66f, 0.12f), Vec3(0.28f, 0.10f, 3.25f), oakMat)

        // --- E. CONNECTED BEDROOM SUITE (x = +2.0 .. +6.85) ---
        // 1. Paneled Oak Wardrobe (x = +2.85, top = 2.04m cleanly clearing Bedroom clock bottom!)
        val wX = BEDROOM_WARDROBE_X
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(wX, 1.02f, -1.68f), Vec3(1.06f, 2.04f, 0.62f), oakMat)
        // Double paneled wardrobe doors + brass vertical pulls
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(wX - 0.25f, 1.02f, -1.35f), Vec3(0.47f, 1.92f, 0.04f), oakMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(wX + 0.25f, 1.02f, -1.35f), Vec3(0.47f, 1.92f, 0.04f), oakMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(wX - 0.05f, 1.08f, -1.32f), Vec3(0.022f, 0.24f, 0.028f), MAT_BRASS)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(wX + 0.05f, 1.08f, -1.32f), Vec3(0.022f, 0.24f, 0.028f), MAT_BRASS)

        // 2. Bedroom Vanity Sink & Glowing Backlit Mirror (x = +3.85)
        val vX = BEDROOM_VANITY_X
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(vX, 0.44f, -1.72f), Vec3(0.78f, 0.88f, 0.56f), walnutMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(vX, 0.90f, -1.70f), Vec3(0.82f, 0.055f, 0.60f), MAT_STONE_COUNTER)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(vX, 0.95f, -1.66f), Vec3(0.38f, 0.09f, 0.30f), MAT_CERAMIC_IVORY)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(vX, 1.03f, -1.86f), Vec3(0.032f, 0.20f, 0.032f), MAT_BRASS)
        // Glowing round/capsule vanity mirror on back wall (top = 1.97m cleanly clearing Bedroom clock!)
        val mirrorGlow = if (buddyState.activity == BuddyActivity.BRUSHING_TEETH ||
            buddyState.activity == BuddyActivity.MORNING_WASH_PREP
        ) 0.55f else 0.14f
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(vX, 1.58f, -2.09f), Vec3(0.64f, 0.78f, 0.04f), MAT_BRASS)
        drawBox(
            litProgram, meshes.unitBox, rootMatrix, Vec3(vX, 1.58f, -2.054f), Vec3(0.56f, 0.70f, 0.015f),
            Material3D(
                baseColor = Color3.fromHex(0xC6D4E0),
                metallic = 0.72f,
                roughness = 0.12f,
                emissive = Color3.fromHex(0xFFE6C2).scaled(mirrorGlow)
            )
        )

        // 3. Oak Nightstand + Shaded Bedside Lamp (x = 4.49, width 0.42m clearing both Vanity & Bed Frame!)
        val nsX = BEDROOM_NIGHTSTAND_X
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(nsX, 0.27f, -1.48f), Vec3(0.42f, 0.54f, 0.48f), oakMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(nsX, 0.38f, -1.23f), Vec3(0.14f, 0.025f, 0.025f), MAT_BRASS)
        // Ceramic lamp base + linen shade whose emissive glow tracks smoothLampGlow (0 when switched off!)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(nsX, 0.64f, -1.48f), Vec3(0.15f, 0.22f, 0.15f), MAT_CERAMIC_IVORY)
        val nightShadeMat = Material3D(
            baseColor = Color3.fromHex(0xEDE4D4).lerp(Color3.fromHex(0x6E6A64), 1f - smoothLampGlow),
            roughness = 0.82f,
            emissive = Color3.fromHex(0xFFBE68).scaled(0.95f * smoothLampGlow)
        )
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, Vec3(nsX, 0.88f, -1.48f), Vec3(0.28f, 0.24f, 0.28f), nightShadeMat)

        // 4. Solid Oak Bed with Slatted Headboard, Crisp Mattress & Plump Bright Pillows (centered at BED_CENTER_X = +5.55)
        val bedX = BED_CENTER_X
        val bedZ = BED_CENTER_Z
        // Cozy bedroom woven rug under bed
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(bedX - 0.15f, 0.012f, bedZ + 0.15f), Vec3(2.55f, 0.024f, 2.45f), MAT_BED_RUG)
        // Oak bed platform frame & legs
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(bedX, 0.24f, bedZ), Vec3(1.56f, 0.18f, 2.08f), oakMat)
        for (lx in floatArrayOf(-0.68f, 0.68f)) {
            for (lz in floatArrayOf(-0.92f, 0.92f)) {
                drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(bedX + lx, 0.10f, bedZ + lz), Vec3(0.09f, 0.20f, 0.09f), oakMat)
            }
        }
        // Slatted architectural oak headboard against back wall
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(bedX, 0.82f, bedZ - 1.00f), Vec3(1.60f, 1.08f, 0.08f), oakMat)
        for (s in -3..3) {
            drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(bedX + s * 0.20f, 0.88f, bedZ - 0.95f), Vec3(0.09f, 0.84f, 0.03f), walnutMat)
        }
        // Thick crisp white/linen mattress (top surface at EXACT Y = BED_MATTRESS_TOP_Y = 0.48m!)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(bedX, 0.39f, bedZ + 0.02f), Vec3(1.48f, 0.18f, 1.98f), MAT_MATTRESS)
        // Plump bright pillows resting against headboard (z ≈ -1.24, top at Y ≈ 0.57m)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(bedX - 0.34f, 0.53f, bedZ - 0.66f), Vec3(0.62f, 0.14f, 0.40f), MAT_PILLOW, Quat.fromEuler(10f, 4f, 0f))
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(bedX + 0.34f, 0.53f, bedZ - 0.66f), Vec3(0.62f, 0.14f, 0.40f), MAT_PILLOW, Quat.fromEuler(10f, -4f, 0f))

        // Note: Sculpted Billowing 3D Duvet (meshes.duvet) is drawn RIGHT AFTER Buddy in renderBuddyInArchitecturalRoom
        // when Buddy is in bed (or right here when Buddy is awake) so it cleanly drapes OVER Buddy's torso!
        if (!isBuddyUnderDuvet(buddyState)) {
            drawSculptedBedDuvet(
                litProgram = litProgram,
                meshes = meshes,
                rootMatrix = rootMatrix,
                duvetPullFraction = buddyPose.duvetPullFraction,
                animTimeSec = animTimeSec,
                isSleeping = false
            )
        }

        // Recessed shadow-gap behind the Home wall clock (tracks Living/Bedroom clock size & clears backChamber cleanly!)
        if (!isSplit && curSkyGlassBlend < 0.35f) {
            drawBox(
                litProgram, meshes.unitBox, rootMatrix,
                Vec3(curClockPos.x, curClockPos.y, -2.105f),
                Vec3(curClockW + 0.22f, curClockH + 0.22f, 0.03f),
                MAT_CLOCK_RECESS
            )
        }

        // 5. Tall Modern Moonlit Bedroom Window on Right Exterior Wall (x = +6.82f)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(6.85f, 0.35f, 0.1f), Vec3(0.22f, 0.70f, 4.6f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(6.85f, 4.10f, 0.1f), Vec3(0.22f, 0.70f, 4.6f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(6.85f, 2.25f, -1.85f), Vec3(0.22f, 4.4f, 0.72f), limestoneMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, Vec3(6.85f, 2.25f, 1.85f), Vec3(0.22f, 4.4f, 0.75f), limestoneMat)
        // Modern thin dark steel window frame & mullions
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(6.78f, 2.22f, -1.46f), Vec3(0.08f, 3.08f, 0.06f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(6.78f, 2.22f, 0.0f), Vec3(0.08f, 3.08f, 0.05f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(6.78f, 2.22f, 1.44f), Vec3(0.08f, 3.08f, 0.06f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(6.78f, 0.72f, 0f), Vec3(0.08f, 0.06f, 2.94f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(6.78f, 2.15f, 0f), Vec3(0.08f, 0.05f, 2.94f), steelMat)
        drawBox(litProgram, meshes.unitBox, rootMatrix, Vec3(6.78f, 3.74f, 0f), Vec3(0.08f, 0.06f, 2.94f), steelMat)

        // Moonlit / sunlit exterior sky pane right outside bedroom window
        val bedWinSky = solar.skyZenith.lerp(solar.skyHorizon, 0.45f)
        val bedWinSkyM = Mat4Util.multiply(
            rootMatrix,
            Mat4Util.trs(Vec3(7.10f, 2.22f, 0f), Quat.fromEuler(0f, -90f, 0f), Vec3(2.90f, 3.04f, 1f))
        )
        unlitProgram.drawMesh(meshes.unitQuadXY, bedWinSkyM, bedWinSky, alpha = 0.96f)

        // Diagonal translucent moonlight beam (or morning sun shaft!) streaming onto Buddy's pillow & hardwood floor!
        val beamColor = if (solar.nightFactor > 0.45f) Color3.fromHex(0x8EB8EE) else solar.sunColor
        val beamAlpha = if (solar.nightFactor > 0.45f) {
            0.14f + 0.08f * solar.nightFactor
        } else {
            0.10f * solar.daylight + 0.14f * solar.duskFactor
        }
        if (beamAlpha > 0.03f) {
            val moonBeamM = Mat4Util.multiply(
                rootMatrix,
                Mat4Util.trs(Vec3(5.82f, 1.55f, -0.58f), Quat.fromEuler(0f, 0f, 36f), Vec3(2.45f, 3.10f, 1f))
            )
            unlitProgram.drawMesh(
                meshes.unitQuadXY,
                moonBeamM,
                beamColor,
                alpha = beamAlpha.coerceIn(0f, 0.24f),
                softEdge = 1f,
                additive = true
            )
            // Soft illuminated floor moonlight patch beside bed
            val floorPatchM = Mat4Util.multiply(
                rootMatrix,
                Mat4Util.trs(Vec3(5.45f, 0.015f, -0.15f), Quat.fromEuler(-90f, 0f, 0f), Vec3(1.85f, 1.95f, 1f))
            )
            unlitProgram.drawMesh(
                meshes.unitQuadXY,
                floorPatchM,
                beamColor,
                alpha = (beamAlpha * 0.72f).coerceIn(0f, 0.16f),
                softEdge = 1f,
                additive = true
            )
        }
    }

    private fun isBuddyUnderDuvet(buddyState: BuddyRenderState): Boolean =
        buddyState.activity == BuddyActivity.SLEEPING_IN_BED ||
            buddyState.activity == BuddyActivity.SNOOZED_UNDER_BLANKET ||
            buddyState.activity == BuddyActivity.CLIMBING_INTO_BED

    private fun drawSculptedBedDuvet(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        duvetPullFraction: Float,
        animTimeSec: Float,
        isSleeping: Boolean
    ) {
        val pull = duvetPullFraction.coerceIn(0f, 1f)
        // Unmade/folded neatly at foot of bed (pull = 0) -> billowed snugly over Buddy's feet & torso up to pajama collar (leaving head 100% visible!)
        val duvetLenZ = 0.58f + pull * 0.96f
        val duvetFootZ = BED_CENTER_Z + 1.02f
        val duvetCenterZ = duvetFootZ - duvetLenZ * 0.5f
        val breathPuff = if (isSleeping) 1.0f + 0.07f * sin(animTimeSec * 1.15f) else 1.0f
        val duvetHeightScale = (0.85f + pull * 1.45f) * breathPuff
        val duvetBaseY = BED_MATTRESS_TOP_Y + 0.01f

        val duvetM = Mat4Util.multiply(
            rootMatrix,
            Mat4Util.trs(
                pos = Vec3(BED_CENTER_X, duvetBaseY, duvetCenterZ),
                rot = Quat.IDENTITY,
                scale = Vec3(1.52f, duvetHeightScale, duvetLenZ)
            )
        )
        litProgram.drawMesh(meshes.duvet, duvetM, MAT_COZY_QUILT)

        // Crisp folded cream duvet top cuff accent just beneath Buddy's chin/collar
        val cuffZ = duvetFootZ - duvetLenZ + 0.08f
        drawBox(
            litProgram, meshes.unitBeveledBox, rootMatrix,
            Vec3(BED_CENTER_X, duvetBaseY + 0.12f + pull * 0.18f, cuffZ),
            Vec3(1.42f, 0.08f, 0.16f),
            MAT_QUILT_CUFF
        )
    }

    private fun renderBuddyInArchitecturalRoom(
        rootMatrix: FloatArray,
        worldKind: WorldKind,
        buddyState: BuddyRenderState,
        buddyPose: HumanoidPose,
        buddyLocal: BuddyPlacement3D,
        sleepPosition: SleepPosition,
        animTimeSec: Float,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram
    ) {
        // Compute world transform for Buddy: apply split diorama transform if in Split View
        if (rootMatrix.contentEquals(Mat4Util.identity())) {
            SkeletonRig3D.drawBuddy3D(
                litProgram = litProgram,
                meshes = meshes,
                basePos = buddyLocal.pos,
                yawDeg = buddyLocal.yawDeg,
                pose = buddyPose,
                state = buddyState,
                isSleeping = buddyLocal.isSleeping,
                sleepPosition = sleepPosition,
                animTimeSec = animTimeSec
            )
        } else {
            // In Split View, transform Buddy's root cleanly into the isometric diorama frame
            val worldPos = Mat4Util.transformPoint(rootMatrix, buddyLocal.pos)
            // Extract diorama uniform scale & yaw (-28 deg) from rootMatrix
            val sx = Vec3(rootMatrix[0], rootMatrix[1], rootMatrix[2]).length()
            val dioramaYaw = Math.toDegrees(atan2(-rootMatrix[2].toDouble(), rootMatrix[0].toDouble())).toFloat()
            drawBuddyScaledInDiorama(
                litProgram = litProgram,
                meshes = meshes,
                worldPos = worldPos,
                yawDeg = buddyLocal.yawDeg + dioramaYaw,
                scale = sx,
                pose = buddyPose,
                state = buddyState,
                isSleeping = buddyLocal.isSleeping,
                animTimeSec = animTimeSec
            )
        }

        // Draw billowing 3D duvet OVER Buddy's torso when sleeping / climbing into bed!
        if (worldKind == WorldKind.HOME && isBuddyUnderDuvet(buddyState)) {
            drawSculptedBedDuvet(
                litProgram = litProgram,
                meshes = meshes,
                rootMatrix = rootMatrix,
                duvetPullFraction = buddyPose.duvetPullFraction,
                animTimeSec = animTimeSec,
                isSleeping = buddyLocal.isSleeping
            )
        }
    }

    /**
     * Renders Buddy cleanly at diorama scale inside the 35° isometric Split View cutaway by
     * evaluating [SkeletonRig3D.computeWorldBoneTransforms] with a scaled root matrix.
     */
    private fun drawBuddyScaledInDiorama(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        worldPos: Vec3,
        yawDeg: Float,
        scale: Float,
        pose: HumanoidPose,
        state: BuddyRenderState,
        isSleeping: Boolean,
        animTimeSec: Float
    ) {
        val scaledBase = Mat4Util.trs(worldPos, Quat.fromEuler(0f, yawDeg, 0f), Vec3(scale, scale, scale))
        val bones = SkeletonRig3D.computeWorldBoneTransforms(scaledBase, pose)

        val topMat = if (state.wearingPajamas) MAT_BUDDY_PAJAMAS else MAT_BUDDY_SWEATER
        val bottomMat = if (state.wearingPajamas) MAT_BUDDY_PAJAMAS else MAT_BUDDY_DENIM
        val shoeMat = if (state.wearingPajamas) MAT_BUDDY_SLIPPER else MAT_BUDDY_SNEAKER

        val pelvisM = bones.getValue(BoneId.PELVIS)
        val spineM = bones.getValue(BoneId.SPINE)
        val chestM = bones.getValue(BoneId.CHEST)
        val neckM = bones.getValue(BoneId.NECK)
        val headM = bones.getValue(BoneId.HEAD)

        drawBox(litProgram, meshes.unitBeveledBox, pelvisM, Vec3(0f, 0.01f, 0f), Vec3(0.31f, 0.16f, 0.21f), bottomMat)
        drawBox(litProgram, meshes.unitCapsule, spineM, Vec3(0f, 0.09f, 0f), Vec3(0.30f, 0.15f, 0.22f), topMat)
        drawBox(litProgram, meshes.unitCapsule, chestM, Vec3(0f, 0.09f, 0f), Vec3(0.35f, 0.17f, 0.24f), topMat)
        drawCylinder(litProgram, meshes.unitCylinder, neckM, Vec3(0f, 0.03f, 0f), Vec3(0.105f, 0.09f, 0.105f), MAT_BUDDY_SKIN)
        // Head, expressive eyes / sleeping eyelids & hair / clear-visor helmet
        drawSphere(litProgram, meshes.unitSphere, headM, Vec3(0f, 0.12f, 0f), Vec3(0.34f, 0.34f, 0.34f), MAT_BUDDY_SKIN)
        val blinkPhase = ((animTimeSec % 4.3f) + 4.3f) % 4.3f
        val eyesClosed = isSleeping || (blinkPhase > 4.16f)
        for (ex in floatArrayOf(-0.056f, 0.056f)) {
            if (eyesClosed) {
                drawBox(litProgram, meshes.unitBox, headM, Vec3(ex, 0.135f, 0.155f), Vec3(0.042f, 0.011f, 0.018f), MAT_BUDDY_HAIR)
            } else {
                drawSphere(litProgram, meshes.unitSphere, headM, Vec3(ex, 0.138f, 0.152f), Vec3(0.036f, 0.040f, 0.028f), MAT_BUDDY_HAIR)
            }
        }
        if (state.wearingHelmet) {
            drawSphere(litProgram, meshes.unitSphere, headM, Vec3(0f, 0.150f, -0.025f), Vec3(0.41f, 0.39f, 0.38f), MAT_BUDDY_HELMET)
            drawBox(litProgram, meshes.unitBeveledBox, headM, Vec3(0f, 0.135f, 0.172f), Vec3(0.28f, 0.14f, 0.04f), MAT_ARCH_GLASS)
        } else {
            drawSphere(litProgram, meshes.unitSphere, headM, Vec3(0f, 0.175f, -0.025f), Vec3(0.36f, 0.27f, 0.36f), MAT_BUDDY_HAIR)
        }
        // Arms & legs
        for (pair in arrayOf(
            BoneId.L_UPPER_ARM to BoneId.L_FOREARM,
            BoneId.R_UPPER_ARM to BoneId.R_FOREARM
        )) {
            val uM = bones.getValue(pair.first)
            val fM = bones.getValue(pair.second)
            drawBox(litProgram, meshes.unitCapsule, uM, Vec3(0f, -0.125f, 0f), Vec3(0.115f, 0.14f, 0.115f), topMat)
            drawBox(litProgram, meshes.unitCapsule, fM, Vec3(0f, -0.115f, 0f), Vec3(0.10f, 0.13f, 0.10f), topMat)
            drawSphere(litProgram, meshes.unitSphere, fM, Vec3(0f, -0.25f, 0f), Vec3(0.095f, 0.095f, 0.095f), MAT_BUDDY_SKIN)
        }
        for (pair in arrayOf(
            BoneId.L_THIGH to BoneId.L_SHIN,
            BoneId.R_THIGH to BoneId.R_SHIN
        )) {
            val tM = bones.getValue(pair.first)
            val sM = bones.getValue(pair.second)
            drawBox(litProgram, meshes.unitCapsule, tM, Vec3(0f, -0.185f, 0f), Vec3(0.14f, 0.20f, 0.14f), bottomMat)
            drawBox(litProgram, meshes.unitCapsule, sM, Vec3(0f, -0.175f, 0f), Vec3(0.12f, 0.19f, 0.12f), bottomMat)
            drawBox(litProgram, meshes.unitBeveledBox, sM, Vec3(0f, -0.378f, 0.045f), Vec3(0.125f, 0.085f, 0.22f), shoeMat)
        }
    }

    // =========================================================================
    // 9. Endless Unbounded 3D Hash-Seeded Procedural Honda ADV 160 Avenue!
    // =========================================================================

    private fun renderEndlessAdv160AvenueWorld(
        solar: SolarSnapshot,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        buddyPose: HumanoidPose,
        buddyLocal: BuddyPlacement3D,
        sleepPosition: SleepPosition,
        animTimeSec: Float,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram,
        unlitProgram: UnlitGlowProgram
    ) {
        val isWet = weather.weatherCondition == WeatherCondition.RAIN ||
            weather.weatherCondition == WeatherCondition.THUNDERSTORM
        val roadMat = asphaltRoadMaterial(isWet)
        val sidewalkMat = MAT_CONCRETE_CURB
        val dashMat = Material3D(
            baseColor = Color3.fromHex(0xE8DEC8),
            roughness = if (isWet) 0.18f else 0.55f,
            emissive = Color3.fromHex(0x3A3428).scaled(solar.nightFactor * 0.4f)
        )
        val steelMat = brushedSteelMaterial()
        val lampGlowFactor = (0.28f + 0.72f * solar.duskFactor + 0.95f * solar.nightFactor).coerceIn(0.25f, 1.35f)
        val streetBulbMat = Material3D(
            baseColor = Color3.fromHex(0xFFF3D4),
            emissive = Color3.fromHex(0xFFBE66).scaled(lampGlowFactor),
            roughness = 0.15f
        )

        val curChunk = floor(worldDistMeters / AVENUE_CHUNK_LEN).toLong()
        val identity = Mat4Util.identity()

        // Continuous multi-lane 3D asphalt road & wide urban sidewalks spanning visible corridor
        drawBox(litProgram, meshes.unitPlane, identity, Vec3(45f, 0f, -0.4f), Vec3(175f, 1f, 8.2f), roadMat)
        drawBox(litProgram, meshes.unitBeveledBox, identity, Vec3(45f, 0.08f, -5.8f), Vec3(175f, 0.18f, 2.8f), sidewalkMat)
        drawBox(litProgram, meshes.unitBeveledBox, identity, Vec3(45f, 0.08f, 5.2f), Vec3(175f, 0.18f, 3.0f), sidewalkMat)

        // Endless hash-seeded procedural chunks (ZERO looping, infinite deterministic urban variety!)
        for (offset in -2L..11L) {
            val chunkIdx = curChunk + offset
            val chunkX = (chunkIdx.toDouble() * AVENUE_CHUNK_LEN - worldDistMeters).toFloat()

            // Center dashed road markings
            for (d in 0 until 2) {
                val dx = chunkX + d * 8.0f
                drawBox(litProgram, meshes.unitBox, identity, Vec3(dx, 0.022f, -0.4f), Vec3(3.4f, 0.012f, 0.16f), dashMat)
            }

            // Streetlamp alternating on far/near boulevard curbs with glowing fixture + wet halo
            val lampZ = if ((chunkIdx and 1L) == 0L) -4.65f else 3.95f
            val armDir = if (lampZ < 0f) 1f else -1f
            drawCylinder(litProgram, meshes.unitCylinder, identity, Vec3(chunkX, 2.6f, lampZ), Vec3(0.11f, 5.2f, 0.11f), steelMat)
            drawBox(litProgram, meshes.unitBeveledBox, identity, Vec3(chunkX, 5.15f, lampZ + armDir * 0.72f), Vec3(0.10f, 0.09f, 1.50f), steelMat)
            drawBox(litProgram, meshes.unitBeveledBox, identity, Vec3(chunkX, 5.06f, lampZ + armDir * 1.38f), Vec3(0.42f, 0.08f, 0.24f), streetBulbMat)

            // Soft additive streetlamp halo & shimmering wet reflection streak on asphalt!
            if (solar.duskFactor > 0.2f || solar.nightFactor > 0.2f) {
                val haloAlpha = (0.26f * solar.duskFactor + 0.34f * solar.nightFactor).coerceAtMost(0.42f)
                val lampHaloM = Mat4Util.trs(
                    Vec3(chunkX, 4.95f, lampZ + armDir * 1.38f),
                    Quat.IDENTITY,
                    Vec3(1.65f, 1.65f, 1f)
                )
                unlitProgram.drawMesh(meshes.unitQuadXY, lampHaloM, Color3.fromHex(0xFFBE68), alpha = haloAlpha, softEdge = 1f, additive = true)
                if (isWet) {
                    val reflM = Mat4Util.trs(
                        Vec3(chunkX, 0.032f, lampZ + armDir * 1.65f),
                        Quat.fromEuler(-90f, 0f, 0f),
                        Vec3(3.6f, 1.25f, 1f)
                    )
                    unlitProgram.drawMesh(meshes.unitQuadXY, reflM, Color3.fromHex(0xFFB55C), alpha = haloAlpha * 0.85f, softEdge = 1f, additive = true)
                }
            }

            // Swaying 3D boulevard trees
            val hasTreeFar = chunkHash(chunkIdx, 11L) > 0.22f
            if (hasTreeFar) {
                val tx = chunkX + 4.5f + chunkHash(chunkIdx, 13L) * 4.5f
                drawBoulevardTree(litProgram, meshes, identity, Vec3(tx, 0.16f, -5.2f), animTimeSec, chunkIdx)
            }
            val hasTreeNear = chunkHash(chunkIdx, 17L) > 0.58f && offset >= 1L
            if (hasTreeNear) {
                val tx = chunkX + 6.0f + chunkHash(chunkIdx, 23L) * 4.0f
                drawBoulevardTree(litProgram, meshes, identity, Vec3(tx, 0.16f, 4.65f), animTimeSec, chunkIdx + 77L)
            }

            // Far-side architectural buildings (rich variety: limestone apartments, glowing cafés, modern glass towers!)
            drawProceduralAvenueBuilding(
                litProgram = litProgram,
                meshes = meshes,
                chunkIdx = chunkIdx,
                chunkX = chunkX,
                zSide = -10.8f,
                solar = solar
            )

            // Distant receding city skyline towers behind the avenue (-Z horizon)
            val skyTall = 14f + chunkHash(chunkIdx, 211L) * 24f
            val skyW = 7f + chunkHash(chunkIdx, 223L) * 7f
            val skyZ = -26f - chunkHash(chunkIdx, 229L) * 14f
            val skylineMat = Material3D(
                baseColor = Color3.fromHex(0x525B6B)
                    .lerp(Color3.fromHex(0x363148), solar.duskFactor * 0.7f)
                    .lerp(Color3.fromHex(0x161B29), solar.nightFactor * 0.85f),
                roughness = 0.75f
            )
            drawBox(litProgram, meshes.unitBox, identity, Vec3(chunkX + 5f, skyTall * 0.5f, skyZ), Vec3(skyW, skyTall, 6f), skylineMat)

            // Occasional dramatic overhead pedestrian / metro bridge spanning the avenue (kept high above sky-glass!)
            if (offset >= 1L && chunkHash(chunkIdx, 77L) > 0.84f) {
                val brX = chunkX + 8.0f
                drawBox(litProgram, meshes.unitBeveledBox, identity, Vec3(brX, 6.45f, -0.4f), Vec3(3.2f, 0.85f, 12.6f), MAT_CONCRETE_CURB)
                drawBox(litProgram, meshes.unitBeveledBox, identity, Vec3(brX, 7.18f, -0.4f), Vec3(3.35f, 0.45f, 12.6f), steelMat)
                drawBox(litProgram, meshes.unitBeveledBox, identity, Vec3(brX, 3.2f, -6.4f), Vec3(1.1f, 6.4f, 0.9f), MAT_CONCRETE_CURB)
                drawBox(litProgram, meshes.unitBeveledBox, identity, Vec3(brX, 3.2f, 5.6f), Vec3(1.1f, 6.4f, 0.9f), MAT_CONCRETE_CURB)
            }
        }

        // Passing distant 3D cars in oncoming far lane (-Z = -2.25f) with glowing headlights & red taillights!
        for (carIdx in 0 until 3) {
            val cycleLen = 135.0
            val phaseOffset = carIdx * 45.0
            val carWorldPos = (worldDistMeters * 1.65 + phaseOffset) % cycleLen
            val carX = (92.0 - carWorldPos).toFloat()
            val carZ = -2.25f
            drawPassing3DCar(litProgram, meshes, identity, Vec3(carX, 0f, carZ), carIdx, solar)
        }

        // --- Hero Vehicle: Quartz Brown Metallic Honda ADV 160 + Rider Buddy Locked to RIDER_SEAT_LOCAL! ---
        val bikeMatrix = Mat4Util.trs(
            pos = buddyLocal.bikePos,
            rot = Quat.fromEuler(buddyLocal.bikeRollDeg, buddyLocal.bikeYawDeg, 0f)
        )
        HondaAdv160Mesh3D.draw(
            litProgram = litProgram,
            unlitProgram = unlitProgram,
            meshes = meshes,
            rootMatrix = bikeMatrix,
            wheelSpinDeg = buddyLocal.bikeWheelSpinDeg,
            suspensionBounceY = buddyLocal.bikeSuspensionBounceY,
            kickstandDown = false,
            headlightOn = true,
            taillightOn = true
        )

        SkeletonRig3D.drawBuddy3D(
            litProgram = litProgram,
            meshes = meshes,
            basePos = buddyLocal.pos,
            yawDeg = buddyLocal.yawDeg,
            pose = buddyPose,
            state = buddyState,
            isSleeping = false,
            sleepPosition = sleepPosition,
            animTimeSec = animTimeSec
        )
    }

    private fun drawProceduralAvenueBuilding(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        chunkIdx: Long,
        chunkX: Float,
        zSide: Float,
        solar: SolarSnapshot
    ) {
        val identity = Mat4Util.identity()
        val styleRoll = chunkHash(chunkIdx, 31L)
        val width = 11.2f + chunkHash(chunkIdx, 41L) * 3.8f
        val depth = 6.2f + chunkHash(chunkIdx, 43L) * 2.4f
        val height = when {
            styleRoll < 0.36f -> 7.5f + chunkHash(chunkIdx, 47L) * 5.0f   // Warm limestone apartment + ground café
            styleRoll < 0.70f -> 9.5f + chunkHash(chunkIdx, 47L) * 6.5f   // Muted terracotta / warm brick mid-rise
            else -> 13.5f + chunkHash(chunkIdx, 47L) * 9.5f               // Modern glass & dark steel office tower
        }

        val facadeBase = when {
            styleRoll < 0.36f -> Color3.fromHex(0xD2C8BA)
            styleRoll < 0.70f -> Color3.fromHex(0xA67864)
            else -> Color3.fromHex(0x3D4652)
        }.lerp(Color3.fromHex(0x282D38), solar.nightFactor * 0.65f)

        val facadeMat = Material3D(
            baseColor = facadeBase,
            metallic = if (styleRoll >= 0.70f) 0.42f else 0.04f,
            roughness = if (styleRoll >= 0.70f) 0.28f else 0.76f,
            patternMode = if (styleRoll < 0.70f) 2 else 0,
            patternScale = 0.8f
        )

        val cx = chunkX + 7.5f
        val frontZ = zSide + depth * 0.5f

        // Main building mass
        drawBox(litProgram, meshes.unitBeveledBox, identity, Vec3(cx, height * 0.5f, zSide), Vec3(width, height, depth), facadeMat)

        // Glowing ground-floor neighborhood café with awning on residential/mixed blocks!
        val hasCafe = styleRoll < 0.68f
        val windowGlowStrength = (0.35f + 0.75f * solar.duskFactor + 0.95f * solar.nightFactor).coerceAtMost(1.25f)
        if (hasCafe) {
            val cafeWindowMat = Material3D(
                baseColor = Color3.fromHex(0xFFE0A8),
                emissive = Color3.fromHex(0xFFB55C).scaled(windowGlowStrength * 0.85f),
                roughness = 0.18f
            )
            drawBox(litProgram, meshes.unitBox, identity, Vec3(cx, 1.55f, frontZ + 0.04f), Vec3(width * 0.72f, 2.35f, 0.08f), cafeWindowMat)
            // Angled café awning
            val awningColor = if (chunkHash(chunkIdx, 59L) > 0.5f) Color3.fromHex(0x9C553E) else Color3.fromHex(0x4C6856)
            drawBox(
                litProgram, meshes.unitBeveledBox, identity,
                Vec3(cx, 2.95f, frontZ + 0.55f), Vec3(width * 0.78f, 0.14f, 1.15f),
                Material3D(baseColor = awningColor, roughness = 0.75f),
                Quat.fromEuler(18f, 0f, 0f)
            )
        }

        // Upper story glowing warm architectural windows
        val floors = ((height - 3.6f) / 2.6f).toInt().coerceIn(1, 5)
        val cols = 3
        for (fl in 0 until floors) {
            val wy = 4.3f + fl * 2.55f
            for (co in 0 until cols) {
                val litRoll = chunkHash(chunkIdx * 31L + fl * 7L + co, 89L)
                val isLit = litRoll > (0.58f - 0.36f * solar.nightFactor - 0.22f * solar.duskFactor)
                val wx = cx + (co - 1) * (width * 0.26f)
                val winMat = if (isLit) {
                    Material3D(
                        baseColor = Color3.fromHex(0xFFE4B0),
                        emissive = Color3.fromHex(0xFFBC68).scaled(windowGlowStrength * 0.72f),
                        roughness = 0.16f
                    )
                } else {
                    Material3D(
                        baseColor = Color3.fromHex(0x283240),
                        metallic = 0.45f,
                        roughness = 0.18f
                    )
                }
                drawBox(litProgram, meshes.unitBox, identity, Vec3(wx, wy, frontZ + 0.04f), Vec3(1.55f, 1.35f, 0.06f), winMat)
            }
        }
    }

    private fun drawBoulevardTree(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        basePos: Vec3,
        animTimeSec: Float,
        seed: Long
    ) {
        val swayDeg = sin(animTimeSec * 1.4f + chunkHash(seed, 3L) * 6.28f) * 2.8f
        val scale = 0.85f + chunkHash(seed, 7L) * 0.42f
        val trunkH = 1.85f * scale
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, basePos + Vec3(0f, trunkH * 0.5f, 0f), Vec3(0.22f * scale, trunkH, 0.22f * scale), MAT_WALNUT_BASE)
        val canopyRot = Quat.fromEuler(0f, 0f, swayDeg)
        val canopyM = Mat4Util.multiply(rootMatrix, Mat4Util.trs(basePos + Vec3(0f, trunkH + 0.75f * scale, 0f), canopyRot))
        drawSphere(litProgram, meshes.unitSphere, canopyM, Vec3.ZERO, Vec3(2.05f * scale, 1.85f * scale, 1.95f * scale), MAT_SAGE_LEAF)
        drawSphere(litProgram, meshes.unitSphere, canopyM, Vec3(0.55f * scale, 0.42f * scale, 0.25f * scale), Vec3(1.35f * scale, 1.25f * scale, 1.30f * scale), MAT_SAGE_LEAF_LIGHT)
    }

    private fun drawPassing3DCar(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        pos: Vec3,
        carIdx: Int,
        solar: SolarSnapshot
    ) {
        val bodyColors = arrayOf(
            Color3.fromHex(0x8C96A0),
            Color3.fromHex(0x3B4654),
            Color3.fromHex(0xB8A99A)
        )
        val bodyMat = Material3D(baseColor = bodyColors[carIdx % bodyColors.size], metallic = 0.52f, roughness = 0.28f)
        // Car moves toward -X (headlights at -X, taillights at +X)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, pos + Vec3(0f, 0.52f, 0f), Vec3(3.85f, 0.68f, 1.65f), bodyMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, pos + Vec3(0.18f, 1.04f, 0f), Vec3(2.15f, 0.56f, 1.46f), bodyMat)
        // Wheels
        val wheelRot = Quat.fromEuler(90f, 0f, 0f)
        for (wx in floatArrayOf(-1.22f, 1.22f)) {
            for (wz in floatArrayOf(-0.82f, 0.82f)) {
                drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, pos + Vec3(wx, 0.30f, wz), Vec3(0.60f, 0.22f, 0.60f), HondaAdv160Mesh3D.TIRE_RUBBER, wheelRot)
            }
        }
        // Glowing white headlights (-X) & glowing red taillights (+X)
        val headEmissive = Color3.fromHex(0xFFF4D4).scaled(0.55f + 0.75f * solar.nightFactor + 0.45f * solar.duskFactor)
        val tailEmissive = Color3.fromHex(0xFF3424).scaled(0.65f + 0.65f * solar.nightFactor + 0.45f * solar.duskFactor)
        val headMat = Material3D(baseColor = Color3.WHITE, emissive = headEmissive, roughness = 0.12f)
        val tailMat = Material3D(baseColor = Color3.fromHex(0xE02A20), emissive = tailEmissive, roughness = 0.15f)
        for (lz in floatArrayOf(-0.56f, 0.56f)) {
            drawBox(litProgram, meshes.unitBox, rootMatrix, pos + Vec3(-1.94f, 0.54f, lz), Vec3(0.06f, 0.16f, 0.28f), headMat)
            drawBox(litProgram, meshes.unitBox, rootMatrix, pos + Vec3(1.94f, 0.56f, lz), Vec3(0.06f, 0.16f, 0.30f), tailMat)
        }
    }

    // =========================================================================
    // 10. 3D Weather Particles (Slanted Rain Streaks & Snowflakes)
    // =========================================================================

    private fun renderWorldWeatherParticles(
        worldKind: WorldKind,
        isSplit: Boolean,
        splitDioramaMatrix: FloatArray,
        weather: WeatherState,
        solar: SolarSnapshot,
        cameraPos: Vec3,
        animTimeSec: Float,
        meshes: MeshLibrary,
        unlitProgram: UnlitGlowProgram
    ) {
        val isRain = weather.weatherCondition == WeatherCondition.RAIN ||
            weather.weatherCondition == WeatherCondition.THUNDERSTORM
        val isSnow = weather.weatherCondition == WeatherCondition.SNOW
        if (!isRain && !isSnow) return

        val particleColor = if (isSnow) {
            Color3.fromHex(0xF2F6FC)
        } else {
            Color3.fromHex(0xD4E2F0).lerp(Color3.fromHex(0xF2C28E), solar.duskFactor * 0.45f)
        }
        val count = if (weather.weatherCondition == WeatherCondition.THUNDERSTORM) 64 else 44
        val windSlantDeg = if (worldKind == WorldKind.COMMUTE) 24f else 13f

        for (i in 0 until count) {
            val h1 = chunkHash(i.toLong(), 307L)
            val h2 = chunkHash(i.toLong(), 311L)
            val h3 = chunkHash(i.toLong(), 313L)
            val speed = if (isSnow) (1.1f + h3 * 0.9f) else (9.5f + h3 * 4.5f)
            val fallY = (((h2 * 6.5f - animTimeSec * speed) % 6.5f) + 6.5f) % 6.5f

            val pos = when {
                worldKind == WorldKind.COMMUTE -> {
                    val px = -4.5f + h1 * 18.0f
                    val pz = -3.8f + h3 * 8.2f
                    Vec3(px, fallY, pz)
                }
                worldKind == WorldKind.OFFICE -> {
                    // Visible outside tall left architectural windows & outdoor bike curb!
                    val isLeftWin = (i % 2) == 0
                    val localPos = if (isLeftWin) {
                        Vec3(-5.62f, 0.5f + (fallY % 3.5f), -1.7f + h1 * 3.5f)
                    } else {
                        Vec3(5.2f + h1 * 3.5f, fallY * 0.75f, -1.6f + h3 * 3.2f)
                    }
                    if (isSplit) Mat4Util.transformPoint(splitDioramaMatrix, localPos) else localPos
                }
                else -> {
                    // Visible outside Porch (over parked ADV 160) & outside tall Bedroom window!
                    val isPorch = (i % 2) == 0
                    val localPos = if (isPorch) {
                        Vec3(-7.4f + h1 * 3.0f, fallY * 0.75f, -1.6f + h3 * 3.4f)
                    } else {
                        Vec3(7.02f, 0.5f + (fallY % 3.4f), -1.4f + h1 * 2.8f)
                    }
                    if (isSplit) Mat4Util.transformPoint(splitDioramaMatrix, localPos) else localPos
                }
            }

            if (isSnow) {
                val flutterX = sin(animTimeSec * 2.1f + i) * 0.14f
                val sz = 0.042f + h3 * 0.032f
                val m = Mat4Util.trs(pos + Vec3(flutterX, 0f, 0f), Quat.IDENTITY, Vec3(sz, sz, 1f))
                unlitProgram.drawMesh(meshes.unitQuadXY, m, particleColor, alpha = 0.78f, softEdge = 0.9f)
            } else {
                // Slanted 3D rain streak
                val streakLen = if (worldKind == WorldKind.COMMUTE) 0.58f else 0.42f
                val m = Mat4Util.trs(pos, Quat.fromEuler(0f, 0f, windSlantDeg), Vec3(0.018f, streakLen, 1f))
                unlitProgram.drawMesh(meshes.unitQuadXY, m, particleColor, alpha = 0.44f, softEdge = 0.6f, additive = true)
            }
        }
    }

    // =========================================================================
    // 11. Reusable Architectural Furniture & Organic Greenery Helpers
    // =========================================================================

    private fun drawPottedMonstera(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        basePos: Vec3,
        scale: Float,
        animTimeSec: Float
    ) {
        // Terracotta pot & dark potting soil
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, basePos + Vec3(0f, 0.22f * scale, 0f), Vec3(0.42f * scale, 0.44f * scale, 0.42f * scale), MAT_TERRACOTTA)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, basePos + Vec3(0f, 0.44f * scale, 0f), Vec3(0.46f * scale, 0.06f * scale, 0.46f * scale), MAT_TERRACOTTA)
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, basePos + Vec3(0f, 0.42f * scale, 0f), Vec3(0.36f * scale, 0.04f * scale, 0.36f * scale), MAT_SOIL)

        // Lush layered 3D sage-green monstera fronds gently swaying
        val leafCount = 7
        for (i in 0 until leafCount) {
            val angleDeg = i * (360f / leafCount) + 18f
            val rad = Math.toRadians(angleDeg.toDouble())
            val tilt = 28f + (i % 3) * 14f + sin(animTimeSec * 1.1f + i) * 2.2f
            val stemH = (0.56f + (i % 3) * 0.16f) * scale
            val tip = basePos + Vec3(
                (cos(rad) * 0.30f * scale).toFloat(),
                0.42f * scale + stemH,
                (sin(rad) * 0.30f * scale).toFloat()
            )
            drawSegment(litProgram, meshes.unitCylinder, rootMatrix, basePos + Vec3(0f, 0.42f * scale, 0f), tip, 0.016f * scale, MAT_SAGE_LEAF)
            val leafRot = Quat.fromEuler(tilt, -angleDeg + 90f, 0f)
            val leafMat = if ((i % 2) == 0) MAT_SAGE_LEAF else MAT_SAGE_LEAF_LIGHT
            drawBox(litProgram, meshes.unitSphere, rootMatrix, tip, Vec3(0.32f * scale, 0.055f * scale, 0.44f * scale), leafMat, leafRot)
        }
    }

    private fun drawErgonomicChair(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        pos: Vec3,
        facingNegZ: Boolean
    ) {
        val steelMat = brushedSteelMaterial()
        val backZSign = if (facingNegZ) 1f else -1f
        // Central pneumatic column & 5-star caster base
        drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, pos + Vec3(0f, 0.21f, 0f), Vec3(0.065f, 0.38f, 0.065f), steelMat)
        for (i in 0 until 5) {
            val ang = i * 72f
            val r = Math.toRadians(ang.toDouble())
            val tip = pos + Vec3((cos(r) * 0.28f).toFloat(), 0.04f, (sin(r) * 0.28f).toFloat())
            drawSegment(litProgram, meshes.unitCylinder, rootMatrix, pos + Vec3(0f, 0.08f, 0f), tip, 0.022f, steelMat)
        }
        // Sculpted seat cushion (top at EXACT Y = 0.44m!)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, pos + Vec3(0f, 0.41f, 0f), Vec3(0.50f, 0.06f, 0.48f), MAT_CHAIR_FABRIC)
        // Curved backrest & armrests
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, pos + Vec3(0f, 0.78f, backZSign * 0.22f), Vec3(0.46f, 0.56f, 0.07f), MAT_CHAIR_FABRIC)
        for (sx in floatArrayOf(-0.26f, 0.26f)) {
            drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, pos + Vec3(sx, 0.58f, 0.02f), Vec3(0.05f, 0.04f, 0.32f), steelMat)
            drawBox(litProgram, meshes.unitBox, rootMatrix, pos + Vec3(sx, 0.49f, backZSign * 0.08f), Vec3(0.035f, 0.18f, 0.035f), steelMat)
        }
    }

    private fun drawMinimalChair(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        pos: Vec3,
        woodMat: Material3D,
        cushionMat: Material3D
    ) {
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, pos + Vec3(0f, 0.42f, 0f), Vec3(0.44f, 0.05f, 0.44f), cushionMat)
        drawBox(litProgram, meshes.unitBeveledBox, rootMatrix, pos + Vec3(0f, 0.70f, 0.20f), Vec3(0.44f, 0.26f, 0.05f), woodMat)
        for (lx in floatArrayOf(-0.18f, 0.18f)) {
            for (lz in floatArrayOf(-0.18f, 0.18f)) {
                val h = if (lz > 0f) 0.78f else 0.42f
                drawCylinder(litProgram, meshes.unitCylinder, rootMatrix, pos + Vec3(lx, h * 0.5f, lz), Vec3(0.038f, h, 0.038f), woodMat)
            }
        }
    }

    private fun drawRisingSteam(
        unlitProgram: UnlitGlowProgram,
        meshes: MeshLibrary,
        rootMatrix: FloatArray,
        origin: Vec3,
        animTimeSec: Float
    ) {
        for (i in 0 until 3) {
            val phase = (((animTimeSec * 0.55f + i * 0.33f) % 1f) + 1f) % 1f
            val y = origin.y + phase * 0.38f
            val x = origin.x + sin(animTimeSec * 2.4f + i * 2.1f) * 0.045f
            val sz = 0.09f + phase * 0.14f
            val alpha = sin(phase * PI.toFloat()).coerceIn(0f, 1f) * 0.28f
            val m = Mat4Util.multiply(rootMatrix, Mat4Util.trs(Vec3(x, y, origin.z), Quat.IDENTITY, Vec3(sz, sz * 1.2f, 1f)))
            unlitProgram.drawMesh(meshes.unitQuadXY, m, Color3.fromHex(0xF6F4EE), alpha = alpha, softEdge = 1f)
        }
    }

    // =========================================================================
    // 12. Projection, Hit-Testing & Low-Level Draw Helpers
    // =========================================================================

    private fun updateBuddyHitBounds(
        rootMatrix: FloatArray,
        buddyLocal: BuddyPlacement3D,
        viewProj: FloatArray
    ) {
        val localMin = if (buddyLocal.isSleeping) {
            Vec3(buddyLocal.pos.x - 0.55f, buddyLocal.pos.y - 0.10f, buddyLocal.pos.z - 0.85f)
        } else {
            Vec3(buddyLocal.pos.x - 0.42f, buddyLocal.pos.y, buddyLocal.pos.z - 0.42f)
        }
        val localMax = if (buddyLocal.isSleeping) {
            Vec3(buddyLocal.pos.x + 0.55f, buddyLocal.pos.y + 0.55f, buddyLocal.pos.z + 0.75f)
        } else {
            Vec3(buddyLocal.pos.x + 0.42f, buddyLocal.pos.y + 1.72f, buddyLocal.pos.z + 0.42f)
        }

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        for (ix in 0..1) {
            val x = if (ix == 0) localMin.x else localMax.x
            for (iy in 0..1) {
                val y = if (iy == 0) localMin.y else localMax.y
                for (iz in 0..1) {
                    val z = if (iz == 0) localMin.z else localMax.z
                    val w = Mat4Util.transformPoint(rootMatrix, Vec3(x, y, z))
                    if (w.x < minX) minX = w.x
                    if (w.x > maxX) maxX = w.x
                    if (w.y < minY) minY = w.y
                    if (w.y > maxY) maxY = w.y
                    if (w.z < minZ) minZ = w.z
                    if (w.z > maxZ) maxZ = w.z
                }
            }
        }
        buddyHitSnapshot = BuddyHitSnapshot(
            viewProj = viewProj.copyOf(),
            min = Vec3(minX, minY, minZ),
            max = Vec3(maxX, maxY, maxZ)
        )
    }

    private fun projectClockScreenRectNorm(
        placement: WorldClockPlacement,
        viewProj: FloatArray
    ): FloatArray {
        val hw = placement.width * 0.5f
        val hh = placement.height * 0.5f
        val corners = arrayOf(
            Vec3(-hw, -hh, 0f),
            Vec3(hw, -hh, 0f),
            Vec3(hw, hh, 0f),
            Vec3(-hw, hh, 0f)
        )
        var minX = 1f
        var minY = 1f
        var maxX = 0f
        var maxY = 0f
        var valid = 0
        for (c in corners) {
            val worldC = Mat4Util.transformPoint(placement.modelMatrix, c)
            val s = projectToScreenNorm(worldC, viewProj) ?: continue
            valid++
            if (s.first < minX) minX = s.first
            if (s.first > maxX) maxX = s.first
            if (s.second < minY) minY = s.second
            if (s.second > maxY) maxY = s.second
        }
        if (valid == 0) return floatArrayOf(0f, 0f, 0f, 0f)
        return floatArrayOf(
            minX.coerceIn(0f, 1f),
            minY.coerceIn(0f, 1f),
            maxX.coerceIn(0f, 1f),
            maxY.coerceIn(0f, 1f)
        )
    }

    private fun projectToScreenNorm(worldPos: Vec3, viewProj: FloatArray): Pair<Float, Float>? {
        val cx = viewProj[0] * worldPos.x + viewProj[4] * worldPos.y + viewProj[8] * worldPos.z + viewProj[12]
        val cy = viewProj[1] * worldPos.x + viewProj[5] * worldPos.y + viewProj[9] * worldPos.z + viewProj[13]
        val cw = viewProj[3] * worldPos.x + viewProj[7] * worldPos.y + viewProj[11] * worldPos.z + viewProj[15]
        if (cw <= 0.02f || !cw.isFinite()) return null
        val ndcX = cx / cw
        val ndcY = cy / cw
        val normX = (ndcX + 1f) * 0.5f
        val normY = (1f - ndcY) * 0.5f
        return normX to normY
    }

    private fun drawBox(
        litProgram: StudioPbrLitProgram,
        mesh: GpuMesh,
        parent: FloatArray,
        pos: Vec3,
        scale: Vec3,
        material: Material3D,
        rot: Quat = Quat.IDENTITY
    ) {
        val m = Mat4Util.multiply(parent, Mat4Util.trs(pos, rot, scale))
        litProgram.drawMesh(mesh, m, material)
    }

    private fun drawCylinder(
        litProgram: StudioPbrLitProgram,
        mesh: GpuMesh,
        parent: FloatArray,
        pos: Vec3,
        scale: Vec3,
        material: Material3D,
        rot: Quat = Quat.IDENTITY
    ) {
        val m = Mat4Util.multiply(parent, Mat4Util.trs(pos, rot, scale))
        litProgram.drawMesh(mesh, m, material)
    }

    private fun drawSphere(
        litProgram: StudioPbrLitProgram,
        mesh: GpuMesh,
        parent: FloatArray,
        pos: Vec3,
        scale: Vec3,
        material: Material3D,
        rot: Quat = Quat.IDENTITY
    ) {
        val m = Mat4Util.multiply(parent, Mat4Util.trs(pos, rot, scale))
        litProgram.drawMesh(mesh, m, material)
    }

    private fun drawSegment(
        litProgram: StudioPbrLitProgram,
        cylinderMesh: GpuMesh,
        parent: FloatArray,
        p0: Vec3,
        p1: Vec3,
        radius: Float,
        material: Material3D
    ) {
        val delta = p1 - p0
        val len = delta.length()
        if (len < 1e-4f) return
        val dir = delta / len
        val rot = rotationFromUpTo(dir)
        val mid = p0.lerp(p1, 0.5f)
        val m = Mat4Util.multiply(parent, Mat4Util.trs(mid, rot, Vec3(radius * 2f, len, radius * 2f)))
        litProgram.drawMesh(cylinderMesh, m, material)
    }

    private fun rotationFromUpTo(targetDir: Vec3): Quat {
        val d = targetDir.normalized()
        val dot = Vec3.UP.dot(d).coerceIn(-1f, 1f)
        if (dot > 0.9999f) return Quat.IDENTITY
        if (dot < -0.9999f) return Quat.fromAxisAngle(Vec3.RIGHT, 180f)
        val axis = Vec3.UP.cross(d).normalized()
        val angleDeg = Math.toDegrees(kotlin.math.acos(dot.toDouble())).toFloat()
        return Quat.fromAxisAngle(axis, angleDeg)
    }

    private fun piecewiseLerp(x: Float, xs: FloatArray, ys: FloatArray): Float {
        if (x <= xs.first()) return ys.first()
        if (x >= xs.last()) return ys.last()
        for (i in 0 until xs.size - 1) {
            val x0 = xs[i]
            val x1 = xs[i + 1]
            if (x in x0..x1) {
                val frac = ((x - x0) / max(x1 - x0, 1e-5f)).coerceIn(0f, 1f)
                return ys[i] + (ys[i + 1] - ys[i]) * frac
            }
        }
        return ys.last()
    }

    private fun lerpAngleDeg(from: Float, to: Float, t: Float): Float {
        var diff = ((to - from + 540f) % 360f) - 180f
        if (diff < -180f) diff += 360f
        return from + diff * t.coerceIn(0f, 1f)
    }

    private fun chunkHash(idx: Long, seed: Long): Float {
        var x = (idx * -7046029254386353131L) xor (seed * -4658895280553007687L)
        x = (x xor (x ushr 30)) * -4658895280553007687L
        x = (x xor (x ushr 27)) * -7723592293110705685L
        x = x xor (x ushr 31)
        val bits24 = (x ushr 40).toInt() and 0xFFFFFF
        return bits24 / 16777216f
    }

    // =========================================================================
    // 13. Warm Architectural Minimalism Material Palette
    // =========================================================================

    private fun limestoneWallMaterial(solar: SolarSnapshot): Material3D = Material3D(
        baseColor = Color3.fromHex(0xDDD6CA).lerp(Color3.fromHex(0x24272D), solar.nightFactor * 0.85f),
        metallic = 0.0f,
        roughness = 0.86f,
        patternMode = 2,
        patternScale = 1.6f
    )

    private fun oakWoodMaterial(solar: SolarSnapshot, roughness: Float, scale: Float): Material3D = Material3D(
        baseColor = Color3.fromHex(0xB99166).lerp(Color3.fromHex(0x6D563E), solar.nightFactor * 0.35f),
        metallic = 0.02f,
        roughness = roughness,
        patternMode = 1,
        patternScale = scale
    )

    private fun walnutWoodMaterial(solar: SolarSnapshot): Material3D = Material3D(
        baseColor = Color3.fromHex(0x6B4E37).lerp(Color3.fromHex(0x423022), solar.nightFactor * 0.30f),
        metallic = 0.04f,
        roughness = 0.54f,
        patternMode = 1,
        patternScale = 2.8f
    )

    private fun brushedSteelMaterial(): Material3D = MAT_BRUSHED_STEEL

    private fun asphaltRoadMaterial(isWet: Boolean): Material3D = Material3D(
        baseColor = if (isWet) Color3.fromHex(0x202328) else Color3.fromHex(0x2C3036),
        metallic = if (isWet) 0.24f else 0.04f,
        roughness = if (isWet) 0.14f else 0.78f,
        patternMode = 4,
        patternScale = 0.45f
    )

    companion object {
        // Office Loft 3D Coordinates (meters)
        private const val OFFICE_ESPRESSO_X = -3.10f
        private const val OFFICE_DESK_X = -0.35f
        private const val OFFICE_DESK_CHAIR_Z = -0.42f
        private const val OFFICE_STRETCH_X = 1.45f
        private const val OFFICE_BREAK_X = 2.95f
        private const val OFFICE_DOOR_WORLD_X = 4.45f
        private const val OFFICE_BIKE_PARK_X = 6.15f
        private const val OFFICE_BIKE_PARK_Z = 0.10f

        // Connected Multi-Room Apartment 3D Coordinates (meters)
        // Porch (-6.8..-4.2) -> Living/Kitchen (-4.2..+2.0) -> Archway (+2.0) -> Bedroom Suite (+2.0..+6.8)
        private const val HOME_PORCH_BIKE_X = -5.55f
        private const val HOME_PORCH_BIKE_Z = 0.12f
        private const val HOME_KEY_HOOK_X = -3.55f
        private const val HOME_KITCHEN_X = -2.25f
        private const val HOME_SOFA_X = -0.15f
        private const val HOME_SOFA_SEAT_Z = -0.68f
        private const val HOME_PLANT_X = 1.32f
        private const val BEDROOM_WARDROBE_X = 2.85f
        private const val BEDROOM_VANITY_X = 3.85f
        private const val BEDROOM_NIGHTSTAND_X = 4.49f
        private const val BED_LEFT_EDGE_X = 4.88f
        private const val BED_CENTER_X = 5.55f
        private const val BED_CENTER_Z = -0.65f
        private const val BED_MATTRESS_TOP_Y = 0.48f

        // Endless ADV 160 Avenue Constants
        private const val AVENUE_CHUNK_LEN = 16.0
        private const val AVENUE_CRUISE_SPEED_MPS = 13.8f
        private const val AVENUE_BIKE_LANE_Z = 0.65f

        // Static Architectural Materials
        private val MAT_BRUSHED_STEEL = Material3D(
            baseColor = Color3.fromHex(0x2B2E33),
            metallic = 0.72f,
            roughness = 0.34f
        )
        private val MAT_STAINLESS = Material3D(
            baseColor = Color3.fromHex(0xC2C8CE),
            metallic = 0.88f,
            roughness = 0.20f
        )
        private val MAT_BRASS = Material3D(
            baseColor = Color3.fromHex(0xCFA856),
            metallic = 0.82f,
            roughness = 0.26f
        )
        private val MAT_WALNUT_BASE = Material3D(
            baseColor = Color3.fromHex(0x6B4E37),
            roughness = 0.68f,
            patternMode = 1,
            patternScale = 2.4f
        )
        private val MAT_SAGE_LEAF = Material3D(
            baseColor = Color3.fromHex(0x5E7856),
            roughness = 0.72f
        )
        private val MAT_SAGE_LEAF_LIGHT = Material3D(
            baseColor = Color3.fromHex(0x728E68),
            roughness = 0.68f
        )
        private val MAT_TERRACOTTA = Material3D(
            baseColor = Color3.fromHex(0xB06A4B),
            roughness = 0.78f,
            patternMode = 2,
            patternScale = 4f
        )
        private val MAT_SOIL = Material3D(
            baseColor = Color3.fromHex(0x362920),
            roughness = 0.94f
        )
        private val MAT_CERAMIC_IVORY = Material3D(
            baseColor = Color3.fromHex(0xEDE6DA),
            roughness = 0.26f
        )
        private val MAT_WOOL_SOFA = Material3D(
            baseColor = Color3.fromHex(0xBFA992),
            roughness = 0.86f,
            patternMode = 3,
            patternScale = 6f
        )
        private val MAT_WOOL_RUG = Material3D(
            baseColor = Color3.fromHex(0xC8BFA8),
            roughness = 0.90f,
            patternMode = 3,
            patternScale = 8f
        )
        private val MAT_BED_RUG = Material3D(
            baseColor = Color3.fromHex(0xA89F92),
            roughness = 0.90f,
            patternMode = 3,
            patternScale = 7f
        )
        private val MAT_COZY_QUILT = Material3D(
            baseColor = Color3.fromHex(0x6E7782),
            roughness = 0.84f,
            patternMode = 3,
            patternScale = 6f
        )
        private val MAT_QUILT_CUFF = Material3D(
            baseColor = Color3.fromHex(0xA89B8C),
            roughness = 0.84f,
            patternMode = 3,
            patternScale = 5f
        )
        private val MAT_MATTRESS = Material3D(
            baseColor = Color3.fromHex(0xECE7DE),
            roughness = 0.84f,
            patternMode = 3,
            patternScale = 5f
        )
        private val MAT_PILLOW = Material3D(
            baseColor = Color3.fromHex(0xF6F2EA),
            roughness = 0.82f,
            patternMode = 3,
            patternScale = 4f
        )
        private val MAT_CHAIR_FABRIC = Material3D(
            baseColor = Color3.fromHex(0x454A52),
            roughness = 0.80f,
            patternMode = 3,
            patternScale = 6f
        )
        private val MAT_SAGE_FABRIC = Material3D(
            baseColor = Color3.fromHex(0x738A74),
            roughness = 0.84f,
            patternMode = 3,
            patternScale = 5f
        )
        private val MAT_CONCRETE_CURB = Material3D(
            baseColor = Color3.fromHex(0xA8A39A),
            roughness = 0.86f,
            patternMode = 2,
            patternScale = 1.8f
        )
        private val MAT_STONE_COUNTER = Material3D(
            baseColor = Color3.fromHex(0xDED8CE),
            roughness = 0.34f,
            patternMode = 2,
            patternScale = 3.2f
        )
        private val MAT_BACKSPLASH = Material3D(
            baseColor = Color3.fromHex(0xE8E3D9),
            roughness = 0.38f,
            patternMode = 2,
            patternScale = 6f
        )
        private val MAT_WELCOME_MAT = Material3D(
            baseColor = Color3.fromHex(0x9C7C58),
            roughness = 0.94f,
            patternMode = 3,
            patternScale = 10f
        )
        private val MAT_CANVAS_ART = Material3D(
            baseColor = Color3.fromHex(0xE4D8C6),
            roughness = 0.86f,
            patternMode = 2,
            patternScale = 4f
        )
        private val MAT_CLOCK_RECESS = Material3D(
            baseColor = Color3.fromHex(0x16181C),
            roughness = 0.72f
        )
        private val MAT_ARCH_GLASS = Material3D(
            baseColor = Color3.fromHex(0xD4E2EC),
            metallic = 0.18f,
            roughness = 0.12f,
            alpha = 0.24f
        )
        private val MAT_WARM_BULB_ON = Material3D(
            baseColor = Color3.fromHex(0xFFF6E0),
            emissive = Color3.fromHex(0xFFC874),
            roughness = 0.15f
        )
        private val MAT_LAMP_SHADE_ON = Material3D(
            baseColor = Color3.fromHex(0xF0E6D4),
            emissive = Color3.fromHex(0xFFBE68).scaled(0.75f),
            roughness = 0.84f
        )
        private val MAT_LAMP_SHADE_OFF = Material3D(
            baseColor = Color3.fromHex(0x78746D),
            roughness = 0.86f
        )

        // Diorama-scaled Buddy materials (matching SkeletonRig3D palette)
        private val MAT_BUDDY_SKIN = Material3D(baseColor = Color3.fromHex(0xE8C2A2), roughness = 0.56f)
        private val MAT_BUDDY_HAIR = Material3D(baseColor = Color3.fromHex(0x2E241E), roughness = 0.68f)
        private val MAT_BUDDY_HELMET = Material3D(baseColor = Color3.fromHex(0x2A2D30), metallic = 0.22f, roughness = 0.40f)
        private val MAT_BUDDY_SWEATER = Material3D(baseColor = Color3.fromHex(0xD4C9B8), roughness = 0.78f, patternMode = 3, patternScale = 6f)
        private val MAT_BUDDY_DENIM = Material3D(baseColor = Color3.fromHex(0x3B4654), roughness = 0.80f, patternMode = 3, patternScale = 5f)
        private val MAT_BUDDY_SNEAKER = Material3D(baseColor = Color3.fromHex(0xA47B56), roughness = 0.62f)
        private val MAT_BUDDY_PAJAMAS = Material3D(baseColor = Color3.fromHex(0x6E8299), roughness = 0.82f, patternMode = 5, patternScale = 10f)
        private val MAT_BUDDY_SLIPPER = Material3D(baseColor = Color3.fromHex(0xC8B8A2), roughness = 0.86f)
    }
}
