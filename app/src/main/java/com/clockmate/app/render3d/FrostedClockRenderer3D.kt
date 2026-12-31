package com.clockmate.app.render3d

import android.opengl.GLES20
import android.util.Log
import com.clockmate.app.clock.ClockDigitRenderState
import com.clockmate.app.clock.MechanicAction
import com.clockmate.app.clock.MechanicActorState
import com.clockmate.app.clock.SegmentId
import com.clockmate.app.clock.SevenSegmentModel
import com.clockmate.app.model.ClockSettings
import com.clockmate.app.model.FocusTimerState
import com.clockmate.app.model.NightGlowTint
import com.clockmate.app.model.TempUnit
import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.model.WeatherState
import java.nio.ByteBuffer
import java.time.LocalDateTime
import java.time.Month
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Maarten Baas-inspired 3D Frosted-Glass Architectural Digital Clock renderer for ClockMate v3.0.0.
 *
 * Implements a 3-pass GLES 2.0 (API 21–35 safe) rendering pipeline:
 * 1. **Pass 1 — Offscreen 3D Chamber Silhouette Depth Pass** (`SilhouetteDepthProgram`):
 *    Renders the articulated 3D Clock Mechanic (and optional multi-digit helper), hooked ladder,
 *    toolcart with conserved spare segment bars, and carried 3D hex bars into a `512×256` RGBA8 +
 *    16-bit depth FBO encoding `(mask = 1.0, normalizedDistFromGlass)`.
 * 2. **Pass 2 — 2-Pass Separable Depth-Modulated Gaussian Blur** (`FrostedGlassBlurProgram`):
 *    Applies horizontal + vertical blur whose radius dynamically tightens to razor sharpness when
 *    the mechanic's hands press against the frosted glass (`z ≈ -0.06 m`) and widens into a dreamy
 *    frosted diffusion when he steps back (`z ≈ -0.95 m`).
 * 3. **Pass 3 — 3D World-Space Architectural Clock Composite**:
 *    Draws the smooth-morphing matte-black beveled architectural bezel, the luminous frosted glass
 *    pane (`FrostedGlassCompositeProgram` with animated rain beading & nocturnal sleep-breathing
 *    glow), proud beveled 3D 7-segment `HH:MM` digits (`meshes.hexBar`) with conserved in-flight
 *    bars, alarm glass-knock light ripples, crisp lower sub-readout strip (`AM/PM`, `ALARM`,
 *    `DATE`, `TEMP`), and the integrated Focus / Pomodoro bottom inner-bezel progress rim.
 */
class FrostedClockRenderer3D {

    // Offscreen FBO handles (GLES20 API 21–35 safe)
    private var glInitialized: Boolean = false
    private var fboReady: Boolean = false

    private var silhouetteFbo: Int = 0
    private var silhouetteTex: Int = 0
    private var silhouetteDepthRbo: Int = 0

    private var blurTempFbo: Int = 0
    private var blurTempTex: Int = 0

    private var blurFinalFbo: Int = 0
    private var blurFinalTex: Int = 0

    private var emptySilhouetteTex: Int = 0

    // Articulated 3D pose & depth blenders for primary and optional multi-digit helper mechanic
    private val primaryBlender = MechanicPoseBlender()
    private val helperBlender = MechanicPoseBlender()

    // Smoothly damped yaw angles (degrees) in chamber space (+Z = facing frosted glass)
    private var primaryYawDeg: Float = 0f
    private var helperYawDeg: Float = 0f

    // Thread-safe interactive Tap-Glass Wave state (triggered from UI thread, consumed on GL thread)
    @Volatile
    private var pendingGlassWave: Boolean = false
    private var glassWaveElapsedSec: Float = 0f
    private var glassWaveRemainingSec: Float = 0f

    // Reusable GL state save buffer (zero per-frame allocation)
    private val prevClearColor = FloatArray(4)

    /**
     * Allocates the 3 offscreen `512×256` RGBA8 FBOs (with 16-bit depth renderbuffer on
     * [silhouetteFbo]) and a 1×1 transparent fallback texture. Safe to invoke on EGL context
     * creation or recreation.
     */
    fun initGl() {
        release()

        emptySilhouetteTex = createEmpty1x1Texture()

        val sil = createFboTarget(FBO_WIDTH, FBO_HEIGHT, withDepth = true)
        val tmp = createFboTarget(FBO_WIDTH, FBO_HEIGHT, withDepth = false)
        val fin = createFboTarget(FBO_WIDTH, FBO_HEIGHT, withDepth = false)

        if (sil != null && tmp != null && fin != null) {
            silhouetteFbo = sil.fboId
            silhouetteTex = sil.texId
            silhouetteDepthRbo = sil.depthRboId

            blurTempFbo = tmp.fboId
            blurTempTex = tmp.texId

            blurFinalFbo = fin.fboId
            blurFinalTex = fin.texId

            fboReady = true
        } else {
            Log.w(TAG, "Offscreen FBO allocation incomplete; falling back cleanly without silhouette blur.")
            sil?.release()
            tmp?.release()
            fin?.release()
            fboReady = false
        }

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        glInitialized = true
    }

    /**
     * Triggers the interactive Maarten Baas frosted-glass tap reaction: the mechanic behind the
     * glass leans right up to the frosted pane (`z ≈ -0.06 m`) and waves warmly back at the user.
     */
    fun triggerGlassWave() {
        pendingGlassWave = true
    }

    /**
     * Renders the complete 3-pass frosted-glass architectural clock in 3D world space.
     */
    fun render(
        dtSec: Float,
        viewportW: Int,
        viewportH: Int,
        viewProj: FloatArray,
        cameraPos: Vec3,
        placement: WorldClockPlacement,
        settings: ClockSettings,
        weather: WeatherState,
        currentTime: LocalDateTime,
        secondFloat: Float,
        digitState: ClockDigitRenderState,
        focusState: FocusTimerState,
        isAlarmRinging: Boolean,
        isAlarmSnoozed: Boolean,
        isSleeping: Boolean,
        backlightBoost: Float,
        animTimeSec: Float,
        meshes: MeshLibrary,
        shaders: ShaderLibrary
    ) {
        if (viewportW <= 0 || viewportH <= 0) return
        if (!glInitialized) {
            initGl()
        }

        val safeDt = if (dtSec.isFinite()) dtSec.coerceIn(0f, 0.25f) else 0.016f
        val clockW = placement.width.coerceAtLeast(0.5f)
        val clockH = placement.height.coerceAtLeast(0.35f)
        val layout = computeFaceLayout(clockW, clockH)

        // Advance Tap-Glass Wave timer safely on the GL thread
        if (pendingGlassWave) {
            pendingGlassWave = false
            glassWaveElapsedSec = 0f
            glassWaveRemainingSec = GLASS_WAVE_DURATION_SEC
        }
        val waveActive = glassWaveRemainingSec > 0.001f
        if (waveActive) {
            glassWaveElapsedSec += safeDt
            glassWaveRemainingSec = (glassWaveRemainingSec - safeDt).coerceAtLeast(0f)
        }
        val activeWaveTime = if (waveActive) glassWaveElapsedSec else 0f

        val primaryActive = digitState.primaryMechanic.action != MechanicAction.HIDDEN || waveActive
        val helperActive = digitState.helperMechanic != null &&
            digitState.helperMechanic.action != MechanicAction.HIDDEN

        // ---------------------------------------------------------------------
        // PASS 1 & PASS 2: Offscreen Frosted-Glass Silhouette & 2-Pass Blur FBOs
        // ---------------------------------------------------------------------
        var resolvedSilhouetteTex = emptySilhouetteTex
        if (fboReady && (primaryActive || helperActive)) {
            renderOffscreenSilhouetteAndBlur(
                dtSec = safeDt,
                viewportW = viewportW,
                viewportH = viewportH,
                clockW = clockW,
                clockH = clockH,
                layout = layout,
                digitState = digitState,
                waveActive = waveActive,
                waveElapsedSec = activeWaveTime,
                animTimeSec = animTimeSec,
                meshes = meshes,
                shaders = shaders
            )
            resolvedSilhouetteTex = blurFinalTex
        } else {
            // Keep blenders gently settled when hidden so next entry is smooth
            primaryBlender.update(safeDt, digitState.primaryMechanic, 0f)
            digitState.helperMechanic?.let { helperBlender.update(safeDt, it, 0f) }
        }

        // ---------------------------------------------------------------------
        // PASS 3: 3D World-Space Architectural Bezel, Frosted Glass & 3D Digits
        // ---------------------------------------------------------------------
        val sleepBreath = if (isSleeping) {
            0.86f + 0.14f * sin(animTimeSec * 1.15f)
        } else {
            1f
        }
        val nightFactor = placement.nightFactor.coerceIn(0f, 1f)
        val duskFactor = placement.duskFactor.coerceIn(0f, 1f)
        val boost = backlightBoost.coerceIn(0f, 1.5f)
        val effectiveGlow = (placement.clockGlowIntensity * sleepBreath + boost * 0.55f).coerceIn(0f, 2f)

        val nightAccent = resolveNightAccentColor(settings.nightGlowTint, placement.clockGlowColor)

        // Bind PBR lit & unlit programs with clock-tuned studio environment
        val litEnv = buildClockLightingEnvironment(
            placement = placement,
            nightAccent = nightAccent,
            effectiveGlow = effectiveGlow,
            boost = boost
        )
        shaders.pbrLit.bind(viewProj, cameraPos, litEnv)
        shaders.unlitGlow.bind(viewProj)

        // 3A. Smooth-morphing matte-black architectural bezel & recessed chamber back
        if (placement.bezelAlpha > 0.02f) {
            drawArchitecturalBezel(
                placement = placement,
                clockW = clockW,
                clockH = clockH,
                bezelAlpha = placement.bezelAlpha.coerceIn(0f, 1f),
                nightFactor = nightFactor,
                meshes = meshes,
                litProgram = shaders.pbrLit
            )
        }

        // 3B. Luminous Frosted-Glass Pane compositing blurred Maarten Baas silhouette
        drawFrostedGlassPane(
            viewProj = viewProj,
            placement = placement,
            clockW = clockW,
            clockH = clockH,
            silhouetteTexId = resolvedSilhouetteTex,
            weather = weather,
            nightFactor = nightFactor,
            duskFactor = duskFactor,
            nightAccent = nightAccent,
            sleepBreath = sleepBreath,
            boost = boost,
            animTimeSec = animTimeSec,
            meshes = meshes,
            compositeProgram = shaders.frostedComposite
        )

        // 3C. Alarm Glass-Knock Expanding Light Ripple on frosted glass surface
        if (isAlarmRinging) {
            drawAlarmKnockRipples(
                placement = placement,
                layout = layout,
                digitState = digitState,
                nightAccent = nightAccent,
                animTimeSec = animTimeSec,
                meshes = meshes,
                unlitProgram = shaders.unlitGlow
            )
        }

        // 3D. Proud Beveled 3D 7-Segment HH:MM Digits + Ghost Sockets + In-Flight Bars
        drawMainDigits3D(
            placement = placement,
            layout = layout,
            settings = settings,
            secondFloat = secondFloat,
            digitState = digitState,
            nightFactor = nightFactor,
            duskFactor = duskFactor,
            nightAccent = nightAccent,
            sleepBreath = sleepBreath,
            boost = boost,
            meshes = meshes,
            litProgram = shaders.pbrLit,
            unlitProgram = shaders.unlitGlow
        )

        // 3E. Crisp Sub-Readout Strip (AM/PM, ALARM, MONTH/DATE, TEMP)
        drawSubReadoutStrip(
            placement = placement,
            layout = layout,
            settings = settings,
            weather = weather,
            currentTime = currentTime,
            secondFloat = secondFloat,
            isAlarmRinging = isAlarmRinging,
            isAlarmSnoozed = isAlarmSnoozed,
            nightFactor = nightFactor,
            duskFactor = duskFactor,
            nightAccent = nightAccent,
            sleepBreath = sleepBreath,
            boost = boost,
            meshes = meshes,
            litProgram = shaders.pbrLit,
            unlitProgram = shaders.unlitGlow
        )

        // 3F. Integrated Focus / Pomodoro Bottom Inner Bezel Rim
        if (focusState.isActive) {
            drawFocusBezelRim(
                placement = placement,
                clockW = clockW,
                clockH = clockH,
                focusState = focusState,
                nightAccent = nightAccent,
                animTimeSec = animTimeSec,
                meshes = meshes,
                unlitProgram = shaders.unlitGlow
            )
        }
    }

    /**
     * Releases all FBOs, textures, and depth renderbuffers. Safe to call multiple times.
     */
    fun release() {
        val fbos = intArrayOf(silhouetteFbo, blurTempFbo, blurFinalFbo)
        for (id in fbos) {
            if (id != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(id), 0)
        }
        val texs = intArrayOf(silhouetteTex, blurTempTex, blurFinalTex, emptySilhouetteTex)
        for (id in texs) {
            if (id != 0) GLES20.glDeleteTextures(1, intArrayOf(id), 0)
        }
        if (silhouetteDepthRbo != 0) {
            GLES20.glDeleteRenderbuffers(1, intArrayOf(silhouetteDepthRbo), 0)
        }

        silhouetteFbo = 0
        silhouetteTex = 0
        silhouetteDepthRbo = 0
        blurTempFbo = 0
        blurTempTex = 0
        blurFinalFbo = 0
        blurFinalTex = 0
        emptySilhouetteTex = 0

        fboReady = false
        glInitialized = false
    }

    // =========================================================================
    // PASS 1 & PASS 2: Offscreen Silhouette Depth + 2-Pass Separable Blur
    // =========================================================================

    private fun renderOffscreenSilhouetteAndBlur(
        dtSec: Float,
        viewportW: Int,
        viewportH: Int,
        clockW: Float,
        clockH: Float,
        layout: ClockFaceLayout,
        digitState: ClockDigitRenderState,
        waveActive: Boolean,
        waveElapsedSec: Float,
        animTimeSec: Float,
        meshes: MeshLibrary,
        shaders: ShaderLibrary
    ) {
        val cullWasEnabled = GLES20.glIsEnabled(GLES20.GL_CULL_FACE)
        val depthWasEnabled = GLES20.glIsEnabled(GLES20.GL_DEPTH_TEST)
        val blendWasEnabled = GLES20.glIsEnabled(GLES20.GL_BLEND)
        GLES20.glGetFloatv(GLES20.GL_COLOR_CLEAR_VALUE, prevClearColor, 0)

        val aspect = (clockW / clockH).coerceIn(1.25f, 3.4f)
        val chamberH = CHAMBER_HEIGHT_M
        val chamberW = chamberH * aspect

        // Subtle telephoto perspective looking straight into the frosted chamber (glassZ = 0f):
        // preserves dead-accurate digit X alignment while letting near-glass hands loom slightly larger!
        val fovYDeg = 22f
        val camDist = (chamberH * 0.5f) / tan(Math.toRadians((fovYDeg * 0.5f).toDouble())).toFloat()
        val chamberView = Mat4Util.lookAt(
            eye = Vec3(0f, chamberH * 0.5f, camDist),
            target = Vec3(0f, chamberH * 0.5f, 0f),
            up = Vec3.UP
        )
        val chamberProj = Mat4Util.perspective(
            fovYDeg = fovYDeg,
            aspect = aspect,
            near = 1.0f,
            far = camDist + CHAMBER_DEPTH_M + 2.0f
        )
        val chamberViewProj = Mat4Util.multiply(chamberProj, chamberView)

        // --- PASS 1: Render 3D Mechanic(s), Ladder, Toolbag & Carried Bar into silhouetteFbo ---
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, silhouetteFbo)
        GLES20.glViewport(0, 0, FBO_WIDTH, FBO_HEIGHT)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(true)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val silProgram = shaders.silhouetteDepth
        silProgram.bind(
            viewProj = chamberViewProj,
            glassZ = GLASS_Z,
            chamberDepth = CHAMBER_DEPTH_M
        )

        // Evaluate primary mechanic (or synthetic wave-in mechanic if idle when user taps frosted glass)
        val primaryActor = resolvePrimaryActorForChamber(
            rawActor = digitState.primaryMechanic,
            waveActive = waveActive,
            waveElapsedSec = waveElapsedSec,
            animTimeSec = animTimeSec
        )
        if (primaryActor != null) {
            val isInWaveHold = waveActive && (
                digitState.primaryMechanic.action != MechanicAction.HIDDEN ||
                    (waveElapsedSec >= 0.35f && waveElapsedSec <= GLASS_WAVE_DURATION_SEC - 0.42f)
                )
            val waveParam = if (isInWaveHold) waveElapsedSec else 0f
            val pose = primaryBlender.update(dtSec, primaryActor, waveParam)
            primaryYawDeg = dampYawDeg(
                currentYaw = primaryYawDeg,
                targetYaw = computeTargetMechanicYaw(primaryActor, isInWaveHold),
                dtSec = dtSec
            )
            drawMechanicChamberActor(
                actor = primaryActor,
                pose = pose,
                blender = primaryBlender,
                yawDeg = primaryYawDeg,
                waveActive = isInWaveHold,
                chamberW = chamberW,
                chamberH = chamberH,
                clockW = clockW,
                clockH = clockH,
                layout = layout,
                silProgram = silProgram,
                meshes = meshes
            )
        }

        // Optional multi-digit helper crew member
        val helperActor = digitState.helperMechanic
        if (helperActor != null && helperActor.action != MechanicAction.HIDDEN) {
            val helperPose = helperBlender.update(dtSec, helperActor, 0f)
            helperYawDeg = dampYawDeg(
                currentYaw = helperYawDeg,
                targetYaw = computeTargetMechanicYaw(helperActor, waveActive = false),
                dtSec = dtSec
            )
            drawMechanicChamberActor(
                actor = helperActor,
                pose = helperPose,
                blender = helperBlender,
                yawDeg = helperYawDeg,
                waveActive = false,
                chamberW = chamberW,
                chamberH = chamberH,
                clockW = clockW,
                clockH = clockH,
                layout = layout,
                silProgram = silProgram,
                meshes = meshes
            )
        }

        // --- PASS 2: 2-Pass Separable Depth-Modulated Gaussian Blur ---
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_BLEND)
        if (cullWasEnabled) {
            GLES20.glDisable(GLES20.GL_CULL_FACE)
        }

        // Pass 2H: silhouetteTex -> blurTempFbo
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurTempFbo)
        GLES20.glViewport(0, 0, FBO_WIDTH, FBO_HEIGHT)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        shaders.frostedBlur.drawPass(
            quad = meshes.unitQuadXY,
            sourceTexId = silhouetteTex,
            texelStepX = 1f / FBO_WIDTH.toFloat(),
            texelStepY = 0f,
            radiusScale = 1.0f
        )

        // Pass 2V: blurTempTex -> blurFinalFbo
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurFinalFbo)
        GLES20.glViewport(0, 0, FBO_WIDTH, FBO_HEIGHT)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        shaders.frostedBlur.drawPass(
            quad = meshes.unitQuadXY,
            sourceTexId = blurTempTex,
            texelStepX = 0f,
            texelStepY = 1f / FBO_HEIGHT.toFloat(),
            radiusScale = 1.0f
        )

        // CRITICAL GLES20 SAFETY: Restore default framebuffer, viewport, clear color, and GL state cleanly
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, viewportW, viewportH)
        GLES20.glClearColor(prevClearColor[0], prevClearColor[1], prevClearColor[2], prevClearColor[3])
        GLES20.glDepthMask(true)
        if (depthWasEnabled) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        } else {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        }
        if (cullWasEnabled) {
            GLES20.glEnable(GLES20.GL_CULL_FACE)
        }
        if (blendWasEnabled) {
            GLES20.glEnable(GLES20.GL_BLEND)
        } else {
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun resolvePrimaryActorForChamber(
        rawActor: MechanicActorState,
        waveActive: Boolean,
        waveElapsedSec: Float,
        animTimeSec: Float
    ): MechanicActorState? {
        if (rawActor.action != MechanicAction.HIDDEN) {
            return rawActor
        }
        if (!waveActive) return null

        // Smooth pop-in from the right edge of the frosted glass chamber, wave warmly, then exit!
        val enterDur = 0.45f
        val exitStart = GLASS_WAVE_DURATION_SEC - 0.50f
        val travelFrac = when {
            waveElapsedSec < enterDur -> Mat4Util.smoothStep(waveElapsedSec / enterDur)
            waveElapsedSec > exitStart -> 1f - Mat4Util.smoothStep((waveElapsedSec - exitStart) / 0.50f)
            else -> 1f
        }.coerceIn(0f, 1f)

        return MechanicActorState(
            isHelper = false,
            action = MechanicAction.WALKING_IN,
            targetDigitIndex = 2,
            normalizedX = 0.66f,
            climbProgress = 0f,
            ladderVisible = false,
            ladderX = 0.66f,
            toolboxVisible = false,
            toolboxX = 0.78f,
            carriedSegment = null,
            carriedSegmentProgress = 0f,
            showSparks = false,
            sparkSeed = 0,
            animTimeSec = animTimeSec,
            bagBarCount = 0,
            facingRight = waveElapsedSec > exitStart,
            edgeTravelMode = 1,
            edgeTravelFrac = travelFrac,
            carryingFoldedLadder = false
        )
    }

    private fun drawMechanicChamberActor(
        actor: MechanicActorState,
        pose: HumanoidPose,
        blender: MechanicPoseBlender,
        yawDeg: Float,
        waveActive: Boolean,
        chamberW: Float,
        chamberH: Float,
        clockW: Float,
        clockH: Float,
        layout: ClockFaceLayout,
        silProgram: SilhouetteDepthProgram,
        meshes: MeshLibrary
    ) {
        val chamberScaleX = chamberW / clockW
        val chamberScaleY = chamberH / clockH

        val innerX = normalizedXToChamberX(actor.normalizedX, layout, chamberScaleX)
        val offscreenEdgeX = chamberW * 0.62f + 0.85f
        val actorX = when (actor.edgeTravelMode) {
            -1 -> lerp(-offscreenEdgeX, innerX, actor.edgeTravelFrac.coerceIn(0f, 1f))
            1 -> lerp(offscreenEdgeX, innerX, actor.edgeTravelFrac.coerceIn(0f, 1f))
            else -> innerX
        }

        // Depth from frosted glass (glassZ = 0f, CHAMBER_DEPTH_M = 1.15f):
        // - Walking/stepped-back: torso at z = -1.10m (~15.4px dreamy Maarten Baas frosted blur)
        // - Working (`ASSEMBLING` FK +0.796m): baseZ = -0.82m -> hands land at z = -0.024m (~1.8px crisp!)
        // - Waving: baseZ = -0.58m -> R_hand lands at z = -0.042m (~2.0px crisp!)
        val contactBlend = ((MechanicPoseBlender.STEPPED_BACK_DEPTH - blender.handDepthFromGlass) /
            (MechanicPoseBlender.STEPPED_BACK_DEPTH - MechanicPoseBlender.GLASS_CONTACT_DEPTH))
            .coerceIn(0f, 1f)
        val baseZ = if (waveActive && actor.edgeTravelFrac > 0.7f) {
            lerp(-1.02f, -0.58f, Mat4Util.smoothStep(contactBlend))
        } else {
            lerp(-1.10f, -0.82f, Mat4Util.smoothStep(contactBlend))
        }

        // Vertical position: stands on chamber floor (y = 0.02m) and climbs ladder up to digit band
        val climbLift = actor.climbProgress.coerceIn(0f, 1f) * (chamberH * 0.24f)
        val baseY = 0.02f + climbLift
        val basePos = Vec3(actorX, baseY, baseZ)

        // Draw hooked silhouette ladder & top rail when deployed
        if (actor.ladderVisible) {
            val ladderX = normalizedXToChamberX(actor.ladderX, layout, chamberScaleX)
            drawSilhouetteLadderAndRail(
                silProgram = silProgram,
                meshes = meshes,
                ladderX = ladderX,
                chamberW = chamberW,
                chamberH = chamberH
            )
        }

        // Draw floor toolbag / parts cart showing conserved spare segment bars
        if (actor.toolboxVisible) {
            val boxX = normalizedXToChamberX(actor.toolboxX, layout, chamberScaleX)
            drawSilhouetteToolCart(
                silProgram = silProgram,
                meshes = meshes,
                cartX = boxX,
                bagBarCount = actor.bagBarCount
            )
        }

        // Draw the articulated 3D Clock Mechanic silhouette!
        SkeletonRig3D.drawMechanicSilhouette3D(
            silProgram = silProgram,
            meshes = meshes,
            basePos = basePos,
            yawDeg = yawDeg,
            pose = pose,
            isHelper = actor.isHelper,
            carryingFoldedLadder = actor.carryingFoldedLadder,
            bagBarCount = actor.bagBarCount
        )

        // Draw carried / transferring 3D beveled hex bar right in his hands behind the glass!
        if (actor.carriedSegment != null) {
            drawSilhouetteCarriedBar(
                silProgram = silProgram,
                meshes = meshes,
                actor = actor,
                basePos = basePos,
                yawDeg = yawDeg,
                pose = pose,
                layout = layout,
                chamberH = chamberH,
                chamberScaleX = chamberScaleX,
                chamberScaleY = chamberScaleY
            )
        }
    }

    private fun drawSilhouetteLadderAndRail(
        silProgram: SilhouetteDepthProgram,
        meshes: MeshLibrary,
        ladderX: Float,
        chamberW: Float,
        chamberH: Float
    ) {
        val ladderZ = -0.52f
        val railHalfSpan = 0.17f
        val ladderHeight = chamberH * 0.88f
        val ladderCenterY = ladderHeight * 0.5f + 0.02f
        val tiltRot = Quat.fromEuler(5f, 0f, 0f)

        // Overhead sliding track rail across top of chamber
        silProgram.drawMesh(
            meshes.unitBox,
            Mat4Util.trs(
                pos = Vec3(0f, chamberH - 0.05f, ladderZ - 0.04f),
                scale = Vec3(chamberW * 0.94f, 0.032f, 0.035f)
            )
        )

        // Left & right ladder rails
        for (side in floatArrayOf(-1f, 1f)) {
            silProgram.drawMesh(
                meshes.unitBeveledBox,
                Mat4Util.trs(
                    pos = Vec3(ladderX + side * railHalfSpan, ladderCenterY, ladderZ),
                    rot = tiltRot,
                    scale = Vec3(0.036f, ladderHeight, 0.042f)
                )
            )
            // Top curved hook bracket grasping overhead track
            silProgram.drawMesh(
                meshes.unitBeveledBox,
                Mat4Util.trs(
                    pos = Vec3(ladderX + side * railHalfSpan, ladderHeight + 0.04f, ladderZ - 0.02f),
                    scale = Vec3(0.042f, 0.11f, 0.085f)
                )
            )
        }

        // 7 crisp horizontal ladder rungs
        val rungCount = 7
        for (i in 0 until rungCount) {
            val frac = (i + 0.8f) / (rungCount + 0.5f)
            val rungY = 0.06f + frac * (ladderHeight - 0.12f)
            val rungZ = ladderZ + (frac - 0.5f) * ladderHeight * sin(Math.toRadians(5.0)).toFloat()
            silProgram.drawMesh(
                meshes.unitCylinder,
                Mat4Util.trs(
                    pos = Vec3(ladderX, rungY, rungZ),
                    rot = Quat.fromEuler(0f, 0f, 90f),
                    scale = Vec3(0.026f, railHalfSpan * 2f, 0.026f)
                )
            )
        }
    }

    private fun drawSilhouetteToolCart(
        silProgram: SilhouetteDepthProgram,
        meshes: MeshLibrary,
        cartX: Float,
        bagBarCount: Int
    ) {
        val cartZ = -0.94f
        // Main canvas toolbag / low mechanic cart body
        silProgram.drawMesh(
            meshes.unitBeveledBox,
            Mat4Util.trs(
                pos = Vec3(cartX, 0.18f, cartZ),
                scale = Vec3(0.36f, 0.24f, 0.24f)
            )
        )
        // Curved carry handle arch
        silProgram.drawMesh(
            meshes.unitBeveledBox,
            Mat4Util.trs(
                pos = Vec3(cartX, 0.34f, cartZ),
                scale = Vec3(0.22f, 0.032f, 0.032f)
            )
        )
        // Two little caster wheels
        for (side in floatArrayOf(-0.13f, 0.13f)) {
            silProgram.drawMesh(
                meshes.unitCylinder,
                Mat4Util.trs(
                    pos = Vec3(cartX + side, 0.045f, cartZ),
                    rot = Quat.fromEuler(90f, 0f, 0f),
                    scale = Vec3(0.085f, 0.05f, 0.085f)
                )
            )
        }
        // Spare 7-segment hex bars visibly sticking out of the cart/bag
        val visibleBars = bagBarCount.coerceIn(0, 6)
        for (i in 0 until visibleBars) {
            val xOff = -0.10f + (i % 4) * 0.068f
            val yOff = 0.34f + (i / 4) * 0.04f
            val tilt = 76f + (i - visibleBars * 0.5f) * 6f
            silProgram.drawMesh(
                meshes.hexBar,
                Mat4Util.trs(
                    pos = Vec3(cartX + xOff, yOff, cartZ + 0.02f),
                    rot = Quat.fromEuler(0f, 0f, tilt),
                    scale = Vec3(0.34f, 0.22f, 0.22f)
                )
            )
        }
    }

    private fun drawSilhouetteCarriedBar(
        silProgram: SilhouetteDepthProgram,
        meshes: MeshLibrary,
        actor: MechanicActorState,
        basePos: Vec3,
        yawDeg: Float,
        pose: HumanoidPose,
        layout: ClockFaceLayout,
        chamberH: Float,
        chamberScaleX: Float,
        chamberScaleY: Float
    ) {
        val barLen = layout.horizSegLen * chamberScaleX
        val barThickScale = (layout.segThickness * chamberScaleY) / 0.22f

        val start = actor.carriedSegmentStart
        val dest = actor.carriedSegmentDest
        if (actor.action == MechanicAction.TRANSFERRING_BAR && start != null && dest != null) {
            val p0 = segmentPoseInClockSpace(layout, start.first, start.second)
            val p1 = segmentPoseInClockSpace(layout, dest.first, dest.second)
            val eased = Mat4Util.smoothStep(actor.carriedSegmentProgress.coerceIn(0f, 1f))
            val cx = lerp(p0.cx, p1.cx, eased) * chamberScaleX
            val cy = chamberH * 0.5f + lerp(p0.cy, p1.cy, eased) * chamberScaleY
            val angleDeg = lerp(p0.angleDeg, p1.angleDeg, eased)
            // Carried right near the glass so the moving bar silhouette stays crisp!
            val z = -0.10f - 0.14f * sin(eased * PI.toFloat())
            silProgram.drawMesh(
                meshes.hexBar,
                Mat4Util.trs(
                    pos = Vec3(cx, cy, z),
                    rot = Quat.fromEuler(0f, 0f, angleDeg),
                    scale = Vec3(barLen, barThickScale, 0.35f)
                )
            )
            return
        }

        // Otherwise attach the carried 3D hex bar cleanly between the mechanic's hands
        val baseMatrix = Mat4Util.trs(basePos, Quat.fromEuler(0f, yawDeg, 0f))
        val bones = SkeletonRig3D.computeWorldBoneTransforms(baseMatrix, pose)
        val lHand = SkeletonRig3D.getHandWorldMatrix(bones, isRight = false)
        val rHand = SkeletonRig3D.getHandWorldMatrix(bones, isRight = true)
        val midPos = Vec3(
            (lHand[12] + rHand[12]) * 0.5f,
            (lHand[13] + rHand[13]) * 0.5f,
            (lHand[14] + rHand[14]) * 0.5f + 0.05f
        )
        val isVert = actor.carriedSegment?.let { !isHorizontal(it) } ?: false
        val carryAngle = if (isVert) 72f else 14f
        silProgram.drawMesh(
            meshes.hexBar,
            Mat4Util.trs(
                pos = midPos,
                rot = Quat.fromEuler(0f, yawDeg * 0.3f, carryAngle),
                scale = Vec3(barLen * 0.92f, barThickScale, 0.35f)
            )
        )
    }

    private fun computeTargetMechanicYaw(actor: MechanicActorState, waveActive: Boolean): Float {
        if (waveActive) return 0f
        return when (actor.action) {
            MechanicAction.WALKING_IN,
            MechanicAction.WALKING_OUT,
            MechanicAction.CARRYING_OLD_BAR,
            MechanicAction.CARRYING_NEW_BAR -> if (actor.facingRight) 68f else -68f

            MechanicAction.FETCHING_FROM_BAG,
            MechanicAction.FETCHING_NEW_BAR,
            MechanicAction.STASHING_IN_BAG -> if (actor.facingRight) 42f else -42f

            MechanicAction.ALARM_SNOOZE_LEAN -> -18f
            MechanicAction.DISASSEMBLING -> if (actor.isHelper) 12f else -12f
            MechanicAction.ASSEMBLING,
            MechanicAction.CLIMBING_LADDER,
            MechanicAction.TRANSFERRING_BAR,
            MechanicAction.ALARM_BANGING,
            MechanicAction.CELEBRATING,
            MechanicAction.HIDDEN -> 0f
        }
    }

    private fun dampYawDeg(currentYaw: Float, targetYaw: Float, dtSec: Float): Float {
        val alpha = Mat4Util.dampFactor(11f, dtSec)
        return currentYaw + (targetYaw - currentYaw) * alpha
    }

    // =========================================================================
    // PASS 3A & 3B: Matte-Black Architectural Bezel & Luminous Frosted Glass
    // =========================================================================

    private fun buildClockLightingEnvironment(
        placement: WorldClockPlacement,
        nightAccent: Color3,
        effectiveGlow: Float,
        boost: Float
    ): LightingEnvironment {
        val nf = placement.nightFactor.coerceIn(0f, 1f)
        val df = placement.duskFactor.coerceIn(0f, 1f)

        val daySky = Color3.fromHex(0xF8F5EE)
        val duskSky = Color3.fromHex(0xF2B986)
        val nightSky = Color3.fromHex(0x283244)
        val skyColor = daySky.lerp(duskSky, df).lerp(nightSky, nf)

        val dayGround = Color3.fromHex(0xBFB5A5)
        val nightGround = Color3.fromHex(0x16181D)
        val groundColor = dayGround.lerp(nightGround, nf)

        val sunColor = Color3.fromHex(0xFFF6E8)
            .lerp(Color3.fromHex(0xFFA85C), df)
            .lerp(Color3.fromHex(0x7EA0D4), nf)

        val clockCenterWorld = Mat4Util.transformPoint(placement.modelMatrix, Vec3(0f, 0f, 0.45f))
        val keyLight = PointLight3D(
            position = clockCenterWorld,
            color = nightAccent,
            intensity = (0.35f + 0.85f * nf + 0.45f * boost) * effectiveGlow.coerceAtLeast(0.4f),
            radius = max(placement.width, placement.height) * 2.2f
        )

        return LightingEnvironment(
            skyColor = skyColor,
            groundColor = groundColor,
            sunDir = Vec3(0.35f, 0.78f, 0.52f).normalized(),
            sunColor = sunColor,
            sunIntensity = lerp(0.95f, 0.28f, nf),
            ambientIntensity = lerp(0.68f, 0.34f, nf) + boost * 0.16f,
            pointLights = listOf(keyLight),
            fogDensity = 0f
        )
    }

    private fun drawArchitecturalBezel(
        placement: WorldClockPlacement,
        clockW: Float,
        clockH: Float,
        bezelAlpha: Float,
        nightFactor: Float,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram
    ) {
        val minDim = min(clockW, clockH)
        val frameThick = minDim * 0.052f
        val frameDepth = minDim * 0.088f
        val trimThick = frameThick * 0.22f

        val bezelMat = Material3D(
            baseColor = Color3.fromHex(0x181A1E).lerp(Color3.fromHex(0x101216), nightFactor),
            metallic = 0.24f,
            roughness = 0.42f,
            alpha = bezelAlpha
        )
        val innerLipMat = Material3D(
            baseColor = Color3.fromHex(0x32373F).lerp(Color3.fromHex(0x1F232A), nightFactor),
            metallic = 0.45f,
            roughness = 0.34f,
            alpha = bezelAlpha
        )
        val backChamberMat = Material3D(
            baseColor = Color3.fromHex(0x121418),
            metallic = 0.06f,
            roughness = 0.85f,
            alpha = bezelAlpha
        )

        // Recessed rear chamber housing wall (cleanly proud of MAT_CLOCK_RECESS and behind glass z=0)
        val backZ = -frameDepth * 0.34f
        litProgram.drawMesh(
            meshes.unitBox,
            clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(0f, 0f, backZ),
                scale = Vec3(clockW + frameThick * 0.5f, clockH + frameThick * 0.5f, frameDepth * 0.14f)
            ),
            backChamberMat
        )

        val outerZ = frameDepth * 0.04f
        val halfW = clockW * 0.5f
        val halfH = clockH * 0.5f

        // Top matte-black beveled architectural bar
        litProgram.drawMesh(
            meshes.unitBeveledBox,
            clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(0f, halfH + frameThick * 0.5f, outerZ),
                scale = Vec3(clockW + frameThick * 2f, frameThick, frameDepth)
            ),
            bezelMat
        )
        // Bottom matte-black beveled architectural bar
        litProgram.drawMesh(
            meshes.unitBeveledBox,
            clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(0f, -(halfH + frameThick * 0.5f), outerZ),
                scale = Vec3(clockW + frameThick * 2f, frameThick, frameDepth)
            ),
            bezelMat
        )
        // Left matte-black beveled architectural bar
        litProgram.drawMesh(
            meshes.unitBeveledBox,
            clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(-(halfW + frameThick * 0.5f), 0f, outerZ),
                scale = Vec3(frameThick, clockH, frameDepth)
            ),
            bezelMat
        )
        // Right matte-black beveled architectural bar
        litProgram.drawMesh(
            meshes.unitBeveledBox,
            clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(halfW + frameThick * 0.5f, 0f, outerZ),
                scale = Vec3(frameThick, clockH, frameDepth)
            ),
            bezelMat
        )

        // Crisp recessed metallic inner bezel lip framing the frosted glass (kept behind Focus rim)
        val lipZ = frameDepth * 0.12f
        val lipDepth = frameDepth * 0.14f
        litProgram.drawMesh(
            meshes.unitBox,
            clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(0f, halfH - trimThick * 0.4f, lipZ),
                scale = Vec3(clockW, trimThick, lipDepth)
            ),
            innerLipMat
        )
        litProgram.drawMesh(
            meshes.unitBox,
            clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(0f, -(halfH - trimThick * 0.4f), lipZ),
                scale = Vec3(clockW, trimThick, lipDepth)
            ),
            innerLipMat
        )
    }

    private fun drawFrostedGlassPane(
        viewProj: FloatArray,
        placement: WorldClockPlacement,
        clockW: Float,
        clockH: Float,
        silhouetteTexId: Int,
        weather: WeatherState,
        nightFactor: Float,
        duskFactor: Float,
        nightAccent: Color3,
        sleepBreath: Float,
        boost: Float,
        animTimeSec: Float,
        meshes: MeshLibrary,
        compositeProgram: FrostedGlassCompositeProgram
    ) {
        val dayGlass = Color3.fromHex(0xF2F4EE) // Warm architectural ivory frosted glass
        val duskGlass = Color3.fromHex(0xE8CEAE) // Golden twilight parchment tint
        // Smoked obsidian bedside glass (#141618) gently warmed internally so silhouette reads clearly on OLED!
        val nightBacklightLift = (0.15f * sleepBreath + 0.20f * boost).coerceIn(0f, 0.40f)
        val nightGlassBase = Color3.fromHex(0x141618)
        val nightGlass = Color3(
            (nightGlassBase.r + nightAccent.r * nightBacklightLift).coerceIn(0f, 1f),
            (nightGlassBase.g + nightAccent.g * nightBacklightLift).coerceIn(0f, 1f),
            (nightGlassBase.b + nightAccent.b * nightBacklightLift).coerceIn(0f, 1f)
        )

        var glassTint = dayGlass.lerp(duskGlass, duskFactor * 0.85f).lerp(nightGlass, nightFactor)
        if (placement.isSkyGlassMode) {
            // Subtle atmospheric twilight glass clarity during ADV 160 commute
            val skyGlassTint = Color3.fromHex(0x283244).lerp(Color3.fromHex(0xF2C08C), duskFactor * 0.65f)
            glassTint = glassTint.lerp(skyGlassTint, 0.45f)
        } else if (boost > 0.01f && nightFactor < 0.8f) {
            glassTint = glassTint.lerp(Color3.fromHex(0xFFFDF8), boost * 0.25f)
        }

        // High-contrast silhouette tint: crisp charcoal by day, deep obsidian (#030405) against backlit night glass
        val silColor = Color3.fromHex(0x1C2026)
            .lerp(Color3.fromHex(0x221B17), duskFactor * 0.7f)
            .lerp(Color3.fromHex(0x030405), nightFactor)

        val rainIntensity = if (
            weather.weatherCondition == WeatherCondition.RAIN ||
            weather.weatherCondition == WeatherCondition.THUNDERSTORM
        ) {
            1f
        } else {
            0f
        }

        val glassModel = clockLocalModel(
            placement.modelMatrix,
            pos = Vec3(0f, 0f, 0f),
            scale = Vec3(clockW, clockH, 1f)
        )

        compositeProgram.drawGlass(
            quad = meshes.unitQuadXY,
            viewProj = viewProj,
            modelMatrix = glassModel,
            silhouetteTexId = silhouetteTexId,
            glassTint = glassTint,
            silhouetteColor = silColor,
            glassOpacity = placement.glassOpacity.coerceIn(0.18f, 0.98f),
            rainIntensity = rainIntensity,
            timeSec = animTimeSec
        )
    }

    private fun drawAlarmKnockRipples(
        placement: WorldClockPlacement,
        layout: ClockFaceLayout,
        digitState: ClockDigitRenderState,
        nightAccent: Color3,
        animTimeSec: Float,
        meshes: MeshLibrary,
        unlitProgram: UnlitGlowProgram
    ) {
        val knockX = layout.bandLeft + digitState.primaryMechanic.normalizedX.coerceIn(0.05f, 0.95f) * layout.bandWidth
        val knockY = layout.digitCy + layout.digitH * 0.08f
        val ringColor = nightAccent.lerp(Color3.fromHex(0xFFE09E), 0.5f)

        // Two staggered concentric expanding light rings centered on the mechanic's knocking hand
        for (i in 0 until 2) {
            val rawPhase = (animTimeSec * 1.95f + i * 0.5f)
            val phase = rawPhase - floor(rawPhase)
            val radius = layout.digitH * (0.14f + phase * 0.72f)
            val alpha = (1f - phase) * (1f - phase) * 0.58f
            if (alpha > 0.01f) {
                unlitProgram.drawMesh(
                    mesh = meshes.unitWheelTorus,
                    modelMatrix = clockLocalModel(
                        placement.modelMatrix,
                        pos = Vec3(knockX, knockY, 0.022f),
                        scale = Vec3(radius, radius, 0.012f)
                    ),
                    color = ringColor,
                    alpha = alpha,
                    softEdge = 0f,
                    additive = true
                )
            }
        }
    }

    // =========================================================================
    // PASS 3D: Proud Beveled 3D 7-Segment HH:MM Digits & Conserved Bars
    // =========================================================================

    private fun drawMainDigits3D(
        placement: WorldClockPlacement,
        layout: ClockFaceLayout,
        settings: ClockSettings,
        secondFloat: Float,
        digitState: ClockDigitRenderState,
        nightFactor: Float,
        duskFactor: Float,
        nightAccent: Color3,
        sleepBreath: Float,
        boost: Float,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram,
        unlitProgram: UnlitGlowProgram
    ) {
        val activeMat = buildActiveDigitMaterial(
            placement = placement,
            nightFactor = nightFactor,
            duskFactor = duskFactor,
            nightAccent = nightAccent,
            sleepBreath = sleepBreath,
            boost = boost
        )
        val ghostMat = buildGhostDigitMaterial(
            placement = placement,
            nightFactor = nightFactor,
            nightAccent = nightAccent
        )

        val digitCount = min(4, digitState.litSegmentsPerDigit.size)
        val activeZ = 0.032f
        val ghostZ = 0.016f

        for (digitIdx in 0 until digitCount) {
            val litSet = digitState.litSegmentsPerDigit[digitIdx]
            val detaching = digitState.detachingSegments[digitIdx]
            val attaching = digitState.attachingSegments[digitIdx]

            val showLeadingGhost = digitIdx > 0 || settings.use24HourFormat ||
                litSet.isNotEmpty() || detaching != null || attaching != null

            // Faint unlit ghost sockets behind active segments
            if (showLeadingGhost) {
                for (seg in SegmentId.entries) {
                    if (seg !in litSet && detaching?.first != seg && attaching?.first != seg) {
                        val pose = segmentPoseInClockSpace(layout, digitIdx, seg)
                        drawHexSegmentBar(
                            litProgram = litProgram,
                            meshes = meshes,
                            clockMatrix = placement.modelMatrix,
                            cx = pose.cx,
                            cy = pose.cy,
                            cz = ghostZ,
                            length = pose.length,
                            thickness = layout.segThickness * 0.94f,
                            depth = layout.barDepth * 0.30f,
                            angleDeg = pose.angleDeg,
                            material = ghostMat
                        )
                    }
                }
            }

            // Mounted proud active 3D beveled segments
            for (seg in litSet) {
                val pose = segmentPoseInClockSpace(layout, digitIdx, seg)
                drawHexSegmentBar(
                    litProgram = litProgram,
                    meshes = meshes,
                    clockMatrix = placement.modelMatrix,
                    cx = pose.cx,
                    cy = pose.cy,
                    cz = activeZ,
                    length = pose.length,
                    thickness = layout.segThickness,
                    depth = layout.barDepth,
                    angleDeg = pose.angleDeg,
                    material = activeMat
                )
            }

            // Detaching segment bar being unscrewed & pulled from socket
            if (detaching != null) {
                val (seg, progRaw) = detaching
                val prog = progRaw.coerceIn(0f, 1f)
                val eased = Mat4Util.smoothStep(prog)
                val pose = segmentPoseInClockSpace(layout, digitIdx, seg)
                val wobble = sin(prog * PI.toFloat() * 3f) * (1f - prog) * 3.5f
                val pullTilt = eased * 11f + wobble
                val zOffset = lerp(activeZ, 0.018f, eased)
                val yLift = -eased * layout.segThickness * 0.35f
                drawHexSegmentBar(
                    litProgram = litProgram,
                    meshes = meshes,
                    clockMatrix = placement.modelMatrix,
                    cx = pose.cx,
                    cy = pose.cy + yLift,
                    cz = zOffset,
                    length = pose.length,
                    thickness = layout.segThickness,
                    depth = layout.barDepth,
                    angleDeg = pose.angleDeg + pullTilt,
                    material = activeMat
                )
            }

            // Attaching segment bar being bolted cleanly into its destination socket
            if (attaching != null) {
                val (seg, progRaw) = attaching
                val prog = progRaw.coerceIn(0f, 1f)
                val eased = Mat4Util.smoothStep(prog)
                val pose = segmentPoseInClockSpace(layout, digitIdx, seg)
                val settleTilt = (1f - eased) * -10f
                val zOffset = lerp(0.018f, activeZ, eased)
                val yOffset = (1f - eased) * layout.segThickness * 0.30f
                drawHexSegmentBar(
                    litProgram = litProgram,
                    meshes = meshes,
                    clockMatrix = placement.modelMatrix,
                    cx = pose.cx,
                    cy = pose.cy + yOffset,
                    cz = zOffset,
                    length = pose.length,
                    thickness = layout.segThickness,
                    depth = layout.barDepth,
                    angleDeg = pose.angleDeg + settleTilt,
                    material = activeMat
                )
            }
        }

        // Conserved in-flight transferring 3D bar(s) gliding between sockets across the frosted glass
        drawInFlightTransferBar(
            actor = digitState.primaryMechanic,
            placement = placement,
            layout = layout,
            activeMat = activeMat,
            meshes = meshes,
            litProgram = litProgram
        )
        digitState.helperMechanic?.let { helper ->
            drawInFlightTransferBar(
                actor = helper,
                placement = placement,
                layout = layout,
                activeMat = activeMat,
                meshes = meshes,
                litProgram = litProgram
            )
        }

        // Subtle metallic wrench sparks during bolt detach/attach
        drawWorkSparks(
            actor = digitState.primaryMechanic,
            placement = placement,
            layout = layout,
            nightAccent = nightAccent,
            meshes = meshes,
            unlitProgram = unlitProgram
        )
        digitState.helperMechanic?.let { helper ->
            drawWorkSparks(
                actor = helper,
                placement = placement,
                layout = layout,
                nightAccent = nightAccent,
                meshes = meshes,
                unlitProgram = unlitProgram
            )
        }

        // Smooth blinking HH:MM colon (strict HH:MM only — zero seconds/milliseconds!)
        val secFrac = secondFloat - floor(secondFloat)
        val colonPulse = 0.5f + 0.5f * cos(secFrac * 2f * PI.toFloat())
        val colonWeight = 0.24f + 0.76f * Mat4Util.smoothStep(colonPulse)
        val colonMat = activeMat.copy(
            baseColor = ghostMat.baseColor.lerp(activeMat.baseColor, colonWeight),
            emissive = activeMat.emissive.scaled(colonWeight),
            alpha = lerp(0.32f, 1f, colonWeight)
        )
        val dotSize = layout.segThickness * 0.92f
        val colonSpreadY = layout.halfDigitH * 0.44f
        for (sy in floatArrayOf(-1f, 1f)) {
            litProgram.drawMesh(
                meshes.unitBeveledBox,
                clockLocalModel(
                    placement.modelMatrix,
                    pos = Vec3(0f, layout.digitCy + sy * colonSpreadY, activeZ),
                    scale = Vec3(dotSize, dotSize, layout.barDepth)
                ),
                colonMat
            )
        }
    }

    private fun drawInFlightTransferBar(
        actor: MechanicActorState,
        placement: WorldClockPlacement,
        layout: ClockFaceLayout,
        activeMat: Material3D,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram
    ) {
        if (actor.action != MechanicAction.TRANSFERRING_BAR) return
        val start = actor.carriedSegmentStart ?: return
        val dest = actor.carriedSegmentDest ?: return

        val p0 = segmentPoseInClockSpace(layout, start.first, start.second)
        val p1 = segmentPoseInClockSpace(layout, dest.first, dest.second)
        val eased = Mat4Util.smoothStep(actor.carriedSegmentProgress.coerceIn(0f, 1f))

        val cx = lerp(p0.cx, p1.cx, eased)
        val cy = lerp(p0.cy, p1.cy, eased) + sin(eased * PI.toFloat()) * layout.segThickness * 0.45f
        val angleDeg = lerp(p0.angleDeg, p1.angleDeg, eased)
        val len = lerp(p0.length, p1.length, eased)
        // Gently recessed toward the glass mid-transfer, rising smoothly back to front plane at sockets
        val cz = 0.020f + 0.010f * abs(eased * 2f - 1f)

        drawHexSegmentBar(
            litProgram = litProgram,
            meshes = meshes,
            clockMatrix = placement.modelMatrix,
            cx = cx,
            cy = cy,
            cz = cz,
            length = len,
            thickness = layout.segThickness,
            depth = layout.barDepth,
            angleDeg = angleDeg,
            material = activeMat
        )
    }

    private fun drawWorkSparks(
        actor: MechanicActorState,
        placement: WorldClockPlacement,
        layout: ClockFaceLayout,
        nightAccent: Color3,
        meshes: MeshLibrary,
        unlitProgram: UnlitGlowProgram
    ) {
        if (!actor.showSparks || actor.action == MechanicAction.ALARM_BANGING) return
        val sparkBaseX = layout.bandLeft + actor.normalizedX.coerceIn(0.05f, 0.95f) * layout.bandWidth
        val sparkBaseY = layout.digitCy + layout.digitH * 0.12f
        val sparkColor = nightAccent.lerp(Color3.fromHex(0xFFF0B8), 0.65f)
        val sparkSize = layout.segThickness * 0.28f

        for (i in 0 until 3) {
            val h1 = hashFloat(actor.sparkSeed * 17 + i * 31)
            val h2 = hashFloat(actor.sparkSeed * 29 + i * 53)
            val angle = h1 * 2f * PI.toFloat()
            val dist = (0.4f + h2 * 1.4f) * layout.segThickness
            val sx = sparkBaseX + cos(angle) * dist
            val sy = sparkBaseY + sin(angle) * dist
            unlitProgram.drawMesh(
                mesh = meshes.unitSphere,
                modelMatrix = clockLocalModel(
                    placement.modelMatrix,
                    pos = Vec3(sx, sy, 0.058f),
                    scale = Vec3(sparkSize, sparkSize, sparkSize)
                ),
                color = sparkColor,
                alpha = 0.72f,
                softEdge = 0f,
                additive = true
            )
        }
    }

    // =========================================================================
    // PASS 3E: Crisp Sub-Readout Strip (AM/PM, ALARM, MONTH/DATE, TEMP)
    // =========================================================================

    private fun drawSubReadoutStrip(
        placement: WorldClockPlacement,
        layout: ClockFaceLayout,
        settings: ClockSettings,
        weather: WeatherState,
        currentTime: LocalDateTime,
        secondFloat: Float,
        isAlarmRinging: Boolean,
        isAlarmSnoozed: Boolean,
        nightFactor: Float,
        duskFactor: Float,
        nightAccent: Color3,
        sleepBreath: Float,
        boost: Float,
        meshes: MeshLibrary,
        litProgram: StudioPbrLitProgram,
        unlitProgram: UnlitGlowProgram
    ) {
        val activeMat = buildActiveDigitMaterial(
            placement = placement,
            nightFactor = nightFactor,
            duskFactor = duskFactor,
            nightAccent = nightAccent,
            sleepBreath = sleepBreath,
            boost = boost
        )
        val subtleMat = activeMat.copy(
            baseColor = activeMat.baseColor.scaled(0.82f),
            emissive = activeMat.emissive.scaled(0.75f),
            alpha = 0.86f
        )
        val mutedMat = activeMat.copy(
            baseColor = activeMat.baseColor.scaled(0.55f),
            emissive = activeMat.emissive.scaled(0.28f),
            alpha = 0.44f
        )

        val stripY = layout.subStripCy
        val stripH = layout.subStripH
        val dividerY = layout.subDividerY
        val z = 0.028f
        val barD = layout.barDepth * 0.62f

        // Crisp architectural hairline separating main HH:MM from lower sub-readout strip
        val hairlineColor = Color3.fromHex(0x282E36)
            .lerp(nightAccent.scaled(0.65f), nightFactor)
            .lerp(Color3.fromHex(0xE8E2D6), if (placement.isSkyGlassMode) 0.5f else 0f)
        unlitProgram.drawMesh(
            mesh = meshes.unitBox,
            modelMatrix = clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(0f, dividerY, 0.018f),
                scale = Vec3(layout.bandWidth, max(0.004f, layout.clockH * 0.0055f), 0.004f)
            ),
            color = hairlineColor,
            alpha = 0.28f,
            softEdge = 0f,
            additive = false
        )

        val labelH = stripH * 0.50f
        val labelCharW = labelH * 0.60f
        val labelStroke = labelH * 0.14f

        val miniDigitH = stripH * 0.72f
        val miniDigitW = miniDigitH * 0.52f
        val miniGap = miniDigitW * 0.26f

        // --- 1. Period Badge (AM / PM / 24H) on far left ---
        val periodText = when {
            settings.use24HourFormat -> "24H"
            currentTime.hour < 12 -> "AM"
            else -> "PM"
        }
        val periodX = layout.bandLeft + layout.bandWidth * 0.07f
        drawVectorText(
            litProgram = litProgram,
            meshes = meshes,
            clockMatrix = placement.modelMatrix,
            text = periodText,
            centerX = periodX,
            centerY = stripY,
            cz = z,
            charW = labelCharW * 1.08f,
            charH = labelH * 1.10f,
            strokeW = labelStroke * 1.05f,
            depth = barD,
            material = activeMat
        )

        // --- 2. Alarm Readout (Bell + ALARM / SNZ + HH:MM) ---
        val alarmEnabled = settings.alarm.enabled
        val alarmBlinkOn = !isAlarmRinging || ((secondFloat * 3.5f).toInt() % 2 == 0)
        val alarmMat = when {
            isAlarmRinging && alarmBlinkOn -> activeMat.copy(
                baseColor = Color3.fromHex(0xFFD27D),
                emissive = nightAccent.scaled(1.15f)
            )
            alarmEnabled -> subtleMat
            else -> mutedMat
        }

        val alarmCenterX = layout.bandLeft + layout.bandWidth * 0.34f
        val alarmTimeText = if (settings.use24HourFormat) {
            settings.alarm.time.format24h()
        } else {
            val (tStr, period) = settings.alarm.time.format12h()
            "$tStr${period.first()}"
        }
        val alarmLabel = if (isAlarmSnoozed) "SNZ" else "ALM"
        val alarmLabelW = measureVectorTextWidth(alarmLabel, labelCharW * 0.86f)
        val alarmNumW = measureMiniReadoutWidth(alarmTimeText, miniDigitW, miniGap)
        val bellW = labelH * 0.72f
        val alarmTotalW = bellW + miniGap * 0.8f + alarmLabelW + miniGap * 1.1f + alarmNumW
        var cursorX = alarmCenterX - alarmTotalW * 0.5f

        drawBellIcon(
            litProgram = litProgram,
            meshes = meshes,
            clockMatrix = placement.modelMatrix,
            cx = cursorX + bellW * 0.5f,
            cy = stripY,
            cz = z,
            size = bellW,
            depth = barD,
            material = alarmMat
        )
        cursorX += bellW + miniGap * 0.8f

        drawVectorText(
            litProgram = litProgram,
            meshes = meshes,
            clockMatrix = placement.modelMatrix,
            text = alarmLabel,
            centerX = cursorX + alarmLabelW * 0.5f,
            centerY = stripY,
            cz = z,
            charW = labelCharW * 0.86f,
            charH = labelH * 0.88f,
            strokeW = labelStroke * 0.92f,
            depth = barD,
            material = alarmMat
        )
        cursorX += alarmLabelW + miniGap * 1.1f

        drawMiniReadoutString(
            litProgram = litProgram,
            meshes = meshes,
            clockMatrix = placement.modelMatrix,
            text = alarmTimeText,
            startX = cursorX,
            centerY = stripY,
            cz = z,
            digitW = miniDigitW,
            digitH = miniDigitH,
            gap = miniGap,
            depth = barD,
            material = alarmMat
        )

        // --- 3. Date Readout (MONTH + DAY, e.g. DEC 28) ---
        val monthStr = monthAbbrev(currentTime.month)
        val dayStr = String.format(Locale.US, "%d", currentTime.dayOfMonth)
        val dateCenterX = layout.bandLeft + layout.bandWidth * 0.65f
        val monthW = measureVectorTextWidth(monthStr, labelCharW * 0.94f)
        val dayW = measureMiniReadoutWidth(dayStr, miniDigitW, miniGap)
        val dateTotalW = monthW + miniGap * 1.1f + dayW
        val dateStartX = dateCenterX - dateTotalW * 0.5f

        drawVectorText(
            litProgram = litProgram,
            meshes = meshes,
            clockMatrix = placement.modelMatrix,
            text = monthStr,
            centerX = dateStartX + monthW * 0.5f,
            centerY = stripY,
            cz = z,
            charW = labelCharW * 0.94f,
            charH = labelH * 0.94f,
            strokeW = labelStroke * 0.96f,
            depth = barD,
            material = subtleMat
        )
        drawMiniReadoutString(
            litProgram = litProgram,
            meshes = meshes,
            clockMatrix = placement.modelMatrix,
            text = dayStr,
            startX = dateStartX + monthW + miniGap * 1.1f,
            centerY = stripY,
            cz = z,
            digitW = miniDigitW,
            digitH = miniDigitH,
            gap = miniGap,
            depth = barD,
            material = activeMat
        )

        // --- 4. Temperature Readout (e.g. 23.5°C / 74.3°F) ---
        val tempVal = weather.displayTemperature(settings.tempUnit)
        val tempNumStr = String.format(Locale.US, "%.1f", tempVal)
        val unitChar = if (settings.tempUnit == TempUnit.CELSIUS) "C" else "F"
        val tempCenterX = layout.bandLeft + layout.bandWidth * 0.89f
        val tempNumW = measureMiniReadoutWidth(tempNumStr, miniDigitW, miniGap)
        val degW = miniDigitW * 0.34f
        val unitW = labelCharW * 0.96f
        val tempTotalW = tempNumW + degW + unitW
        val tempStartX = tempCenterX - tempTotalW * 0.5f

        drawMiniReadoutString(
            litProgram = litProgram,
            meshes = meshes,
            clockMatrix = placement.modelMatrix,
            text = tempNumStr,
            startX = tempStartX,
            centerY = stripY,
            cz = z,
            digitW = miniDigitW,
            digitH = miniDigitH,
            gap = miniGap,
            depth = barD,
            material = activeMat
        )
        // Degree symbol dot
        val degDotSize = miniDigitW * 0.24f
        litProgram.drawMesh(
            meshes.unitBeveledBox,
            clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(tempStartX + tempNumW + degW * 0.45f, stripY + miniDigitH * 0.32f, z),
                scale = Vec3(degDotSize, degDotSize, barD)
            ),
            subtleMat
        )
        // Unit letter ('C' or 'F')
        drawVectorText(
            litProgram = litProgram,
            meshes = meshes,
            clockMatrix = placement.modelMatrix,
            text = unitChar,
            centerX = tempStartX + tempNumW + degW + unitW * 0.5f,
            centerY = stripY,
            cz = z,
            charW = unitW,
            charH = labelH * 0.96f,
            strokeW = labelStroke * 0.98f,
            depth = barD,
            material = subtleMat
        )
    }

    // =========================================================================
    // PASS 3F: Integrated Focus / Pomodoro Bottom Inner Bezel Rim
    // =========================================================================

    private fun drawFocusBezelRim(
        placement: WorldClockPlacement,
        clockW: Float,
        clockH: Float,
        focusState: FocusTimerState,
        nightAccent: Color3,
        animTimeSec: Float,
        meshes: MeshLibrary,
        unlitProgram: UnlitGlowProgram
    ) {
        val fullSpan = clockW * 0.94f
        val barH = max(0.014f, min(clockW, clockH) * 0.018f)
        val lipY = -clockH * 0.5f + barH * 1.45f

        val progress = focusState.progress.coerceIn(0f, 1f)
        val pausePulse = if (focusState.isPaused) {
            0.48f + 0.32f * sin(animTimeSec * 3.4f)
        } else {
            1f
        }
        val rimColor = Color3.fromHex(0xF5B461).lerp(nightAccent, 0.35f)

        // Subtle recessed full-width progress track along bottom inner bezel lip (z = 0.038)
        unlitProgram.drawMesh(
            mesh = meshes.unitBox,
            modelMatrix = clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(0f, lipY, 0.038f),
                scale = Vec3(fullSpan, barH * 0.65f, 0.004f)
            ),
            color = rimColor.scaled(0.45f),
            alpha = 0.24f,
            softEdge = 0f,
            additive = false
        )

        val fillW = (fullSpan * progress).coerceAtLeast(barH)
        val leftEdge = -fullSpan * 0.5f
        val fillCx = leftEdge + fillW * 0.5f

        // Soft additive warm-amber glow bloom behind the Focus rim (z = 0.042)
        unlitProgram.drawMesh(
            mesh = meshes.unitQuadXY,
            modelMatrix = clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(fillCx, lipY, 0.042f),
                scale = Vec3(fillW + barH * 1.6f, barH * 3.2f, 1f)
            ),
            color = rimColor,
            alpha = 0.32f * pausePulse,
            softEdge = 0.85f,
            additive = true
        )

        // Crisp glowing warm-amber Focus progress bar filling left-to-right (z = 0.048, d = 0.012)
        unlitProgram.drawMesh(
            mesh = meshes.unitBeveledBox,
            modelMatrix = clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(fillCx, lipY, 0.048f),
                scale = Vec3(fillW, barH, 0.012f)
            ),
            color = rimColor,
            alpha = 0.95f * pausePulse,
            softEdge = 0f,
            additive = false
        )

        // Bright leading bead at the progress tip (z = 0.054)
        val tipX = leftEdge + fillW
        unlitProgram.drawMesh(
            mesh = meshes.unitSphere,
            modelMatrix = clockLocalModel(
                placement.modelMatrix,
                pos = Vec3(tipX, lipY, 0.054f),
                scale = Vec3(barH * 1.45f, barH * 1.45f, barH * 1.45f)
            ),
            color = Color3.fromHex(0xFFE6B5),
            alpha = 0.92f * pausePulse,
            softEdge = 0f,
            additive = true
        )
    }

    // =========================================================================
    // Materials & Geometry Helpers
    // =========================================================================

    private fun resolveNightAccentColor(tint: NightGlowTint, placementGlow: Color3): Color3 {
        val base = when (tint) {
            NightGlowTint.WARM_AMBER -> Color3.fromHex(0xF5B461)
            NightGlowTint.RETRO_GREEN -> Color3.fromHex(0x7AE89A)
        }
        return base.lerp(placementGlow, 0.25f)
    }

    private fun buildActiveDigitMaterial(
        placement: WorldClockPlacement,
        nightFactor: Float,
        duskFactor: Float,
        nightAccent: Color3,
        sleepBreath: Float,
        boost: Float
    ): Material3D {
        // Day: crisp matte architectural charcoal (#1C2024)
        // Dusk -> Night: smoothly transitions to luminous warm amber (#F5B461) / user night tint!
        val dayColor = Color3.fromHex(0x1C2024)
        val duskColor = dayColor.lerp(nightAccent, duskFactor * 0.72f)
        var baseColor = duskColor.lerp(nightAccent, nightFactor)

        var emissiveWeight = (duskFactor * 0.28f + nightFactor * 0.88f) * sleepBreath + boost * 0.42f
        if (placement.isSkyGlassMode) {
            // High-legibility luminous ivory-amber digits against golden/twilight road sky
            val skyDigit = Color3.fromHex(0xFBF5EA).lerp(nightAccent, max(duskFactor * 0.55f, nightFactor))
            baseColor = baseColor.lerp(skyDigit, 0.85f)
            emissiveWeight = max(emissiveWeight, 0.62f)
        }

        val emissive = baseColor.scaled(emissiveWeight.coerceIn(0f, 1.35f))
        return Material3D(
            baseColor = baseColor,
            metallic = lerp(0.14f, 0.06f, nightFactor),
            roughness = lerp(0.42f, 0.26f, nightFactor),
            emissive = emissive,
            alpha = 1f
        )
    }

    private fun buildGhostDigitMaterial(
        placement: WorldClockPlacement,
        nightFactor: Float,
        nightAccent: Color3
    ): Material3D {
        val color = Color3.fromHex(0x282E36).lerp(nightAccent.scaled(0.32f), nightFactor)
        val alpha = when {
            placement.isSkyGlassMode -> 0.055f
            nightFactor > 0.5f -> 0.075f
            else -> 0.095f
        }
        return Material3D(
            baseColor = color,
            metallic = 0.04f,
            roughness = 0.82f,
            emissive = if (nightFactor > 0.4f) nightAccent.scaled(0.05f * nightFactor) else Color3.BLACK,
            alpha = alpha
        )
    }

    private fun drawHexSegmentBar(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        clockMatrix: FloatArray,
        cx: Float,
        cy: Float,
        cz: Float,
        length: Float,
        thickness: Float,
        depth: Float,
        angleDeg: Float,
        material: Material3D
    ) {
        val model = clockLocalModel(
            clockMatrix = clockMatrix,
            pos = Vec3(cx, cy, cz),
            rot = if (abs(angleDeg) > 0.01f) Quat.fromEuler(0f, 0f, angleDeg) else Quat.IDENTITY,
            scale = Vec3(length, thickness / 0.22f, depth / 0.14f)
        )
        litProgram.drawMesh(meshes.hexBar, model, material)
    }

    private fun drawMiniReadoutString(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        clockMatrix: FloatArray,
        text: String,
        startX: Float,
        centerY: Float,
        cz: Float,
        digitW: Float,
        digitH: Float,
        gap: Float,
        depth: Float,
        material: Material3D
    ) {
        val segT = digitW * 0.21f
        val halfW = (digitW - segT) * 0.5f
        val halfH = (digitH - segT) * 0.5f
        val horizLen = (2f * halfW - segT * 0.14f).coerceAtLeast(segT * 0.5f)
        val vertLen = (halfH - segT * 0.14f).coerceAtLeast(segT * 0.5f)

        var x = startX
        for (ch in text) {
            when (ch) {
                ':' -> {
                    val dotW = segT * 0.95f
                    val colX = x + digitW * 0.18f
                    for (sy in floatArrayOf(-1f, 1f)) {
                        litProgram.drawMesh(
                            meshes.unitBeveledBox,
                            clockLocalModel(
                                clockMatrix,
                                pos = Vec3(colX, centerY + sy * halfH * 0.45f, cz),
                                scale = Vec3(dotW, dotW, depth)
                            ),
                            material
                        )
                    }
                    x += digitW * 0.36f + gap * 0.55f
                }

                '.' -> {
                    val dotW = segT * 1.05f
                    val dotX = x + digitW * 0.16f
                    litProgram.drawMesh(
                        meshes.unitBeveledBox,
                        clockLocalModel(
                            clockMatrix,
                            pos = Vec3(dotX, centerY - halfH, cz),
                            scale = Vec3(dotW, dotW, depth)
                        ),
                        material
                    )
                    x += digitW * 0.32f + gap * 0.50f
                }

                'A', 'P' -> {
                    val cw = digitW * 0.78f
                    drawVectorText(
                        litProgram = litProgram,
                        meshes = meshes,
                        clockMatrix = clockMatrix,
                        text = ch.toString(),
                        centerX = x + cw * 0.5f,
                        centerY = centerY,
                        cz = cz,
                        charW = cw,
                        charH = digitH * 0.76f,
                        strokeW = segT * 0.75f,
                        depth = depth,
                        material = material
                    )
                    x += cw + gap * 0.75f
                }

                ' ' -> {
                    x += digitW * 0.55f
                }

                else -> {
                    val cx = x + digitW * 0.5f
                    val segs = SevenSegmentModel.segmentsForChar(ch)
                    for (seg in segs) {
                        val (sx, sy, len, ang) = when (seg) {
                            SegmentId.A -> SegmentPose(cx, centerY + halfH, horizLen, 0f)
                            SegmentId.G -> SegmentPose(cx, centerY, horizLen, 0f)
                            SegmentId.D -> SegmentPose(cx, centerY - halfH, horizLen, 0f)
                            SegmentId.F -> SegmentPose(cx - halfW, centerY + halfH * 0.5f, vertLen, 90f)
                            SegmentId.B -> SegmentPose(cx + halfW, centerY + halfH * 0.5f, vertLen, 90f)
                            SegmentId.E -> SegmentPose(cx - halfW, centerY - halfH * 0.5f, vertLen, 90f)
                            SegmentId.C -> SegmentPose(cx + halfW, centerY - halfH * 0.5f, vertLen, 90f)
                        }
                        drawHexSegmentBar(
                            litProgram = litProgram,
                            meshes = meshes,
                            clockMatrix = clockMatrix,
                            cx = sx,
                            cy = sy,
                            cz = cz,
                            length = len,
                            thickness = segT,
                            depth = depth,
                            angleDeg = ang,
                            material = material
                        )
                    }
                    x += digitW + gap
                }
            }
        }
    }

    private fun measureMiniReadoutWidth(text: String, digitW: Float, gap: Float): Float {
        var total = 0f
        for (i in text.indices) {
            val ch = text[i]
            val isLast = i == text.lastIndex
            total += when (ch) {
                ':' -> digitW * 0.36f + if (isLast) 0f else gap * 0.55f
                '.' -> digitW * 0.32f + if (isLast) 0f else gap * 0.50f
                'A', 'P' -> digitW * 0.78f + if (isLast) 0f else gap * 0.75f
                ' ' -> digitW * 0.55f
                else -> digitW + if (isLast) 0f else gap
            }
        }
        return total
    }

    private fun drawBellIcon(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        clockMatrix: FloatArray,
        cx: Float,
        cy: Float,
        cz: Float,
        size: Float,
        depth: Float,
        material: Material3D
    ) {
        // Minimalist architectural bell dome + flared rim + clapper
        litProgram.drawMesh(
            meshes.unitBeveledBox,
            clockLocalModel(
                clockMatrix,
                pos = Vec3(cx, cy + size * 0.08f, cz),
                scale = Vec3(size * 0.62f, size * 0.58f, depth)
            ),
            material
        )
        litProgram.drawMesh(
            meshes.unitBeveledBox,
            clockLocalModel(
                clockMatrix,
                pos = Vec3(cx, cy - size * 0.22f, cz),
                scale = Vec3(size * 0.90f, size * 0.16f, depth)
            ),
            material
        )
        litProgram.drawMesh(
            meshes.unitSphere,
            clockLocalModel(
                clockMatrix,
                pos = Vec3(cx, cy - size * 0.38f, cz),
                scale = Vec3(size * 0.24f, size * 0.22f, depth)
            ),
            material
        )
    }

    private fun measureVectorTextWidth(text: String, charW: Float): Float {
        if (text.isEmpty()) return 0f
        val spacing = charW * 0.28f
        return text.length * charW + (text.length - 1) * spacing
    }

    /**
     * Renders razor-sharp geometric Swiss/Braun vector typography using 3D beveled strokes so
     * sub-readout labels (`AM`, `PM`, `24H`, `ALM`, `SNZ`, `JAN..DEC`, `C`, `F`) remain crystal
     * clear at every 3D camera distance and perspective angle.
     */
    private fun drawVectorText(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        clockMatrix: FloatArray,
        text: String,
        centerX: Float,
        centerY: Float,
        cz: Float,
        charW: Float,
        charH: Float,
        strokeW: Float,
        depth: Float,
        material: Material3D
    ) {
        if (text.isEmpty()) return
        val spacing = charW * 0.28f
        val totalW = measureVectorTextWidth(text, charW)
        var x0 = centerX - totalW * 0.5f

        for (rawCh in text) {
            val ch = rawCh.uppercaseChar()
            val segs = VECTOR_GLYPHS[ch]
            if (segs != null) {
                val left = x0
                val bottom = centerY - charH * 0.5f
                for (s in segs) {
                    val ax = left + s[0] * charW
                    val ay = bottom + s[1] * charH
                    val bx = left + s[2] * charW
                    val by = bottom + s[3] * charH
                    drawStroke3D(
                        litProgram = litProgram,
                        meshes = meshes,
                        clockMatrix = clockMatrix,
                        ax = ax,
                        ay = ay,
                        bx = bx,
                        by = by,
                        cz = cz,
                        strokeW = strokeW,
                        depth = depth,
                        material = material
                    )
                }
            }
            x0 += charW + spacing
        }
    }

    private fun drawStroke3D(
        litProgram: StudioPbrLitProgram,
        meshes: MeshLibrary,
        clockMatrix: FloatArray,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        cz: Float,
        strokeW: Float,
        depth: Float,
        material: Material3D
    ) {
        val dx = bx - ax
        val dy = by - ay
        val len = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
        if (len < 1e-5f) return
        val angleDeg = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val mx = (ax + bx) * 0.5f
        val my = (ay + by) * 0.5f

        litProgram.drawMesh(
            meshes.unitBox,
            clockLocalModel(
                clockMatrix = clockMatrix,
                pos = Vec3(mx, my, cz),
                rot = Quat.fromEuler(0f, 0f, angleDeg),
                scale = Vec3(len + strokeW * 0.68f, strokeW, depth)
            ),
            material
        )
    }

    // =========================================================================
    // Unified Clock-Face & Chamber Layout Mathematics
    // =========================================================================

    private data class ClockFaceLayout(
        val clockW: Float,
        val clockH: Float,
        val bandLeft: Float,
        val bandWidth: Float,
        val digitCy: Float,
        val digitW: Float,
        val digitH: Float,
        val segThickness: Float,
        val barDepth: Float,
        val halfDigitW: Float,
        val halfDigitH: Float,
        val horizSegLen: Float,
        val vertSegLen: Float,
        val subDividerY: Float,
        val subStripCy: Float,
        val subStripH: Float
    )

    private data class SegmentPose(
        val cx: Float,
        val cy: Float,
        val length: Float,
        val angleDeg: Float
    )

    private fun computeFaceLayout(clockW: Float, clockH: Float): ClockFaceLayout {
        val bandWidth = clockW * 0.88f
        val bandLeft = -bandWidth * 0.5f

        val maxDigitH = clockH * 0.56f
        val maxDigitW = bandWidth * 0.172f
        val digitW = min(maxDigitW, maxDigitH * 0.54f)
        val digitH = min(maxDigitH, digitW / 0.51f)

        val digitCy = clockH * 0.125f
        val segThickness = digitW * 0.21f
        val barDepth = segThickness * 0.34f
        val halfW = (digitW - segThickness) * 0.5f
        val halfH = (digitH - segThickness) * 0.5f
        val horizLen = (2f * halfW - segThickness * 0.14f).coerceAtLeast(segThickness * 0.6f)
        val vertLen = (halfH - segThickness * 0.14f).coerceAtLeast(segThickness * 0.6f)

        val subDividerY = -clockH * 0.205f
        val subStripH = clockH * 0.21f
        val subStripCy = -clockH * 0.335f

        return ClockFaceLayout(
            clockW = clockW,
            clockH = clockH,
            bandLeft = bandLeft,
            bandWidth = bandWidth,
            digitCy = digitCy,
            digitW = digitW,
            digitH = digitH,
            segThickness = segThickness,
            barDepth = barDepth,
            halfDigitW = halfW,
            halfDigitH = halfH,
            horizSegLen = horizLen,
            vertSegLen = vertLen,
            subDividerY = subDividerY,
            subStripCy = subStripCy,
            subStripH = subStripH
        )
    }

    private fun digitCenterXInClockSpace(layout: ClockFaceLayout, digitIndex: Int): Float =
        layout.bandLeft + SevenSegmentModel.digitAnchorX(digitIndex) * layout.bandWidth

    private fun normalizedXToChamberX(
        normalizedX: Float,
        layout: ClockFaceLayout,
        chamberScaleX: Float
    ): Float = (layout.bandLeft + normalizedX * layout.bandWidth) * chamberScaleX

    private fun segmentPoseInClockSpace(
        layout: ClockFaceLayout,
        digitIndex: Int,
        segment: SegmentId
    ): SegmentPose {
        val cx = digitCenterXInClockSpace(layout, digitIndex)
        val cy = layout.digitCy
        val hw = layout.halfDigitW
        val hh = layout.halfDigitH
        return when (segment) {
            SegmentId.A -> SegmentPose(cx, cy + hh, layout.horizSegLen, 0f)
            SegmentId.G -> SegmentPose(cx, cy, layout.horizSegLen, 0f)
            SegmentId.D -> SegmentPose(cx, cy - hh, layout.horizSegLen, 0f)
            SegmentId.F -> SegmentPose(cx - hw, cy + hh * 0.5f, layout.vertSegLen, 90f)
            SegmentId.B -> SegmentPose(cx + hw, cy + hh * 0.5f, layout.vertSegLen, 90f)
            SegmentId.E -> SegmentPose(cx - hw, cy - hh * 0.5f, layout.vertSegLen, 90f)
            SegmentId.C -> SegmentPose(cx + hw, cy - hh * 0.5f, layout.vertSegLen, 90f)
        }
    }

    private fun clockLocalModel(
        clockMatrix: FloatArray,
        pos: Vec3,
        rot: Quat = Quat.IDENTITY,
        scale: Vec3 = Vec3.ONE
    ): FloatArray = Mat4Util.multiply(clockMatrix, Mat4Util.trs(pos, rot, scale))

    // =========================================================================
    // GLES 2.0 FBO & Texture Helpers
    // =========================================================================

    private data class FboTarget(
        val fboId: Int,
        val texId: Int,
        val depthRboId: Int
    ) {
        fun release() {
            if (fboId != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
            if (texId != 0) GLES20.glDeleteTextures(1, intArrayOf(texId), 0)
            if (depthRboId != 0) GLES20.glDeleteRenderbuffers(1, intArrayOf(depthRboId), 0)
        }
    }

    private fun createFboTarget(width: Int, height: Int, withDepth: Boolean): FboTarget? {
        val fboArr = IntArray(1)
        val texArr = IntArray(1)
        GLES20.glGenFramebuffers(1, fboArr, 0)
        GLES20.glGenTextures(1, texArr, 0)
        val fboId = fboArr[0]
        val texId = texArr[0]
        if (fboId == 0 || texId == 0) {
            if (fboId != 0) GLES20.glDeleteFramebuffers(1, fboArr, 0)
            if (texId != 0) GLES20.glDeleteTextures(1, texArr, 0)
            return null
        }

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            width,
            height,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            null
        )

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER,
            GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            texId,
            0
        )

        var depthRboId = 0
        if (withDepth) {
            val rboArr = IntArray(1)
            GLES20.glGenRenderbuffers(1, rboArr, 0)
            depthRboId = rboArr[0]
            if (depthRboId == 0) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                GLES20.glDeleteTextures(1, texArr, 0)
                GLES20.glDeleteFramebuffers(1, fboArr, 0)
                return null
            }
            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, depthRboId)
            GLES20.glRenderbufferStorage(
                GLES20.GL_RENDERBUFFER,
                GLES20.GL_DEPTH_COMPONENT16,
                width,
                height
            )
            GLES20.glFramebufferRenderbuffer(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_DEPTH_ATTACHMENT,
                GLES20.GL_RENDERBUFFER,
                depthRboId
            )
            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0)
        }

        val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)

        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            Log.w(TAG, "Framebuffer incomplete (status=0x${Integer.toHexString(status)})")
            FboTarget(fboId, texId, depthRboId).release()
            return null
        }

        return FboTarget(fboId, texId, depthRboId)
    }

    private fun createEmpty1x1Texture(): Int {
        val texArr = IntArray(1)
        GLES20.glGenTextures(1, texArr, 0)
        val texId = texArr[0]
        if (texId == 0) return 0

        val zeroPixel = ByteBuffer.allocateDirect(4).apply {
            put(byteArrayOf(0, 0, 0, 0))
            position(0)
        }

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            1,
            1,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            zeroPixel
        )
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return texId
    }

    companion object {
        private const val TAG = "FrostedClockRenderer3D"

        private const val FBO_WIDTH = 512
        private const val FBO_HEIGHT = 256

        private const val GLASS_Z = 0f
        private const val CHAMBER_DEPTH_M = 1.15f
        private const val CHAMBER_HEIGHT_M = 2.15f
        private const val GLASS_WAVE_DURATION_SEC = 2.6f

        private fun isHorizontal(seg: SegmentId): Boolean =
            seg == SegmentId.A || seg == SegmentId.G || seg == SegmentId.D

        private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

        private fun hashFloat(seed: Int): Float {
            var n = seed * 374761393 + 668265263
            n = (n xor (n ushr 13)) * 1274126177
            n = n xor (n ushr 16)
            return ((n and 0x7FFFFFFF) % 10000) / 10000f
        }

        private fun monthAbbrev(month: Month): String = when (month) {
            Month.JANUARY -> "JAN"
            Month.FEBRUARY -> "FEB"
            Month.MARCH -> "MAR"
            Month.APRIL -> "APR"
            Month.MAY -> "MAY"
            Month.JUNE -> "JUN"
            Month.JULY -> "JUL"
            Month.AUGUST -> "AUG"
            Month.SEPTEMBER -> "SEP"
            Month.OCTOBER -> "OCT"
            Month.NOVEMBER -> "NOV"
            Month.DECEMBER -> "DEC"
        }

        // Clean architectural stroke glyphs in normalized [0..1] x [0..1] box (y=0 bottom, y=1 top)
        private val VECTOR_GLYPHS: Map<Char, List<FloatArray>> = mapOf(
            'A' to listOf(
                floatArrayOf(0.05f, 0f, 0.50f, 1f),
                floatArrayOf(0.95f, 0f, 0.50f, 1f),
                floatArrayOf(0.22f, 0.36f, 0.78f, 0.36f)
            ),
            'B' to listOf(
                floatArrayOf(0.10f, 0f, 0.10f, 1f),
                floatArrayOf(0.10f, 1f, 0.78f, 1f),
                floatArrayOf(0.78f, 1f, 0.88f, 0.76f),
                floatArrayOf(0.88f, 0.76f, 0.72f, 0.52f),
                floatArrayOf(0.10f, 0.52f, 0.78f, 0.52f),
                floatArrayOf(0.78f, 0.52f, 0.90f, 0.25f),
                floatArrayOf(0.90f, 0.25f, 0.78f, 0f),
                floatArrayOf(0.10f, 0f, 0.78f, 0f)
            ),
            'C' to listOf(
                floatArrayOf(0.90f, 0.84f, 0.72f, 1f),
                floatArrayOf(0.72f, 1f, 0.28f, 1f),
                floatArrayOf(0.28f, 1f, 0.10f, 0.82f),
                floatArrayOf(0.10f, 0.82f, 0.10f, 0.18f),
                floatArrayOf(0.10f, 0.18f, 0.28f, 0f),
                floatArrayOf(0.28f, 0f, 0.72f, 0f),
                floatArrayOf(0.72f, 0f, 0.90f, 0.16f)
            ),
            'D' to listOf(
                floatArrayOf(0.10f, 0f, 0.10f, 1f),
                floatArrayOf(0.10f, 1f, 0.65f, 1f),
                floatArrayOf(0.65f, 1f, 0.90f, 0.75f),
                floatArrayOf(0.90f, 0.75f, 0.90f, 0.25f),
                floatArrayOf(0.90f, 0.25f, 0.65f, 0f),
                floatArrayOf(0.10f, 0f, 0.65f, 0f)
            ),
            'E' to listOf(
                floatArrayOf(0.12f, 0f, 0.12f, 1f),
                floatArrayOf(0.12f, 1f, 0.88f, 1f),
                floatArrayOf(0.12f, 0.52f, 0.76f, 0.52f),
                floatArrayOf(0.12f, 0f, 0.88f, 0f)
            ),
            'F' to listOf(
                floatArrayOf(0.12f, 0f, 0.12f, 1f),
                floatArrayOf(0.12f, 1f, 0.88f, 1f),
                floatArrayOf(0.12f, 0.52f, 0.76f, 0.52f)
            ),
            'G' to listOf(
                floatArrayOf(0.88f, 0.85f, 0.70f, 1f),
                floatArrayOf(0.70f, 1f, 0.26f, 1f),
                floatArrayOf(0.26f, 1f, 0.10f, 0.82f),
                floatArrayOf(0.10f, 0.82f, 0.10f, 0.18f),
                floatArrayOf(0.10f, 0.18f, 0.26f, 0f),
                floatArrayOf(0.26f, 0f, 0.86f, 0f),
                floatArrayOf(0.86f, 0f, 0.86f, 0.46f),
                floatArrayOf(0.52f, 0.46f, 0.86f, 0.46f)
            ),
            'H' to listOf(
                floatArrayOf(0.12f, 0f, 0.12f, 1f),
                floatArrayOf(0.88f, 0f, 0.88f, 1f),
                floatArrayOf(0.12f, 0.52f, 0.88f, 0.52f)
            ),
            'J' to listOf(
                floatArrayOf(0.82f, 1f, 0.82f, 0.22f),
                floatArrayOf(0.82f, 0.22f, 0.62f, 0f),
                floatArrayOf(0.62f, 0f, 0.26f, 0f),
                floatArrayOf(0.26f, 0f, 0.10f, 0.22f)
            ),
            'L' to listOf(
                floatArrayOf(0.14f, 1f, 0.14f, 0f),
                floatArrayOf(0.14f, 0f, 0.88f, 0f)
            ),
            'M' to listOf(
                floatArrayOf(0.08f, 0f, 0.08f, 1f),
                floatArrayOf(0.08f, 1f, 0.50f, 0.34f),
                floatArrayOf(0.92f, 1f, 0.50f, 0.34f),
                floatArrayOf(0.92f, 0f, 0.92f, 1f)
            ),
            'N' to listOf(
                floatArrayOf(0.12f, 0f, 0.12f, 1f),
                floatArrayOf(0.12f, 1f, 0.88f, 0f),
                floatArrayOf(0.88f, 0f, 0.88f, 1f)
            ),
            'O' to listOf(
                floatArrayOf(0.26f, 1f, 0.74f, 1f),
                floatArrayOf(0.74f, 1f, 0.90f, 0.82f),
                floatArrayOf(0.90f, 0.82f, 0.90f, 0.18f),
                floatArrayOf(0.90f, 0.18f, 0.74f, 0f),
                floatArrayOf(0.74f, 0f, 0.26f, 0f),
                floatArrayOf(0.26f, 0f, 0.10f, 0.18f),
                floatArrayOf(0.10f, 0.18f, 0.10f, 0.82f),
                floatArrayOf(0.10f, 0.82f, 0.26f, 1f)
            ),
            'P' to listOf(
                floatArrayOf(0.12f, 0f, 0.12f, 1f),
                floatArrayOf(0.12f, 1f, 0.74f, 1f),
                floatArrayOf(0.74f, 1f, 0.90f, 0.82f),
                floatArrayOf(0.90f, 0.82f, 0.90f, 0.62f),
                floatArrayOf(0.90f, 0.62f, 0.74f, 0.46f),
                floatArrayOf(0.12f, 0.46f, 0.74f, 0.46f)
            ),
            'R' to listOf(
                floatArrayOf(0.12f, 0f, 0.12f, 1f),
                floatArrayOf(0.12f, 1f, 0.74f, 1f),
                floatArrayOf(0.74f, 1f, 0.88f, 0.80f),
                floatArrayOf(0.88f, 0.80f, 0.88f, 0.64f),
                floatArrayOf(0.88f, 0.64f, 0.72f, 0.48f),
                floatArrayOf(0.12f, 0.48f, 0.72f, 0.48f),
                floatArrayOf(0.56f, 0.48f, 0.90f, 0f)
            ),
            'S' to listOf(
                floatArrayOf(0.88f, 0.84f, 0.72f, 1f),
                floatArrayOf(0.72f, 1f, 0.26f, 1f),
                floatArrayOf(0.26f, 1f, 0.10f, 0.82f),
                floatArrayOf(0.10f, 0.82f, 0.10f, 0.66f),
                floatArrayOf(0.10f, 0.66f, 0.28f, 0.52f),
                floatArrayOf(0.28f, 0.52f, 0.72f, 0.50f),
                floatArrayOf(0.72f, 0.50f, 0.90f, 0.34f),
                floatArrayOf(0.90f, 0.34f, 0.90f, 0.16f),
                floatArrayOf(0.90f, 0.16f, 0.72f, 0f),
                floatArrayOf(0.72f, 0f, 0.26f, 0f),
                floatArrayOf(0.26f, 0f, 0.10f, 0.16f)
            ),
            'T' to listOf(
                floatArrayOf(0.06f, 1f, 0.94f, 1f),
                floatArrayOf(0.50f, 1f, 0.50f, 0f)
            ),
            'U' to listOf(
                floatArrayOf(0.12f, 1f, 0.12f, 0.20f),
                floatArrayOf(0.12f, 0.20f, 0.30f, 0f),
                floatArrayOf(0.30f, 0f, 0.70f, 0f),
                floatArrayOf(0.70f, 0f, 0.88f, 0.20f),
                floatArrayOf(0.88f, 0.20f, 0.88f, 1f)
            ),
            'V' to listOf(
                floatArrayOf(0.08f, 1f, 0.50f, 0f),
                floatArrayOf(0.92f, 1f, 0.50f, 0f)
            ),
            'Y' to listOf(
                floatArrayOf(0.08f, 1f, 0.50f, 0.50f),
                floatArrayOf(0.92f, 1f, 0.50f, 0.50f),
                floatArrayOf(0.50f, 0.50f, 0.50f, 0f)
            ),
            'Z' to listOf(
                floatArrayOf(0.10f, 1f, 0.90f, 1f),
                floatArrayOf(0.90f, 1f, 0.10f, 0f),
                floatArrayOf(0.10f, 0f, 0.90f, 0f)
            ),
            '2' to listOf(
                floatArrayOf(0.12f, 0.82f, 0.30f, 1f),
                floatArrayOf(0.30f, 1f, 0.72f, 1f),
                floatArrayOf(0.72f, 1f, 0.88f, 0.82f),
                floatArrayOf(0.88f, 0.82f, 0.88f, 0.62f),
                floatArrayOf(0.88f, 0.62f, 0.12f, 0f),
                floatArrayOf(0.12f, 0f, 0.90f, 0f)
            ),
            '4' to listOf(
                floatArrayOf(0.74f, 0f, 0.74f, 1f),
                floatArrayOf(0.74f, 1f, 0.10f, 0.34f),
                floatArrayOf(0.10f, 0.34f, 0.92f, 0.34f)
            )
        )
    }
}
