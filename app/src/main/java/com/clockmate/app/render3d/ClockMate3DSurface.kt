package com.clockmate.app.render3d

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clockmate.app.clock.ClockDigitRenderState
import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.ClockSettings
import com.clockmate.app.model.DailySchedule
import com.clockmate.app.model.FocusTimerState
import com.clockmate.app.model.TimeOfDay
import com.clockmate.app.model.WeatherState
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.exp

private val HIGH_MOTION_ACTIVITIES = setOf(
    BuddyActivity.RIDING_ADV160_HOME,
    BuddyActivity.RIDING_ADV160_TO_WORK,
    BuddyActivity.MOUNTING_ADV160_HOME,
    BuddyActivity.MOUNTING_ADV160_OFFICE,
    BuddyActivity.PARKING_ADV160,
    BuddyActivity.ARRIVING_OFFICE_PARK,
    BuddyActivity.CLIMBING_INTO_BED
)

private const val CALM_FRAME_INTERVAL_NANOS = 38_461_538L // ~26 fps during calm idle / sleeping
private const val TAP_REACTION_DURATION_SEC = 1.6f // Matches BuddyPoseBlender.TAP_REACTION_DURATION_SEC
private const val GLASS_WAVE_HIGH_MOTION_SEC = 2.8f
private const val CLOCK_GLANCE_WINDOW_SEC = 12.0f
private const val TILT_MAX_PARALLAX = 0.35f
private const val DRAG_MAX_PARALLAX = 1.0f

internal data class SurfaceRenderSnapshot(
    val settings: ClockSettings,
    val weather: WeatherState,
    val currentTime: LocalDateTime,
    val secondFloat: Float,
    val digitState: ClockDigitRenderState,
    val buddyState: BuddyRenderState,
    val focusState: FocusTimerState,
    val isAlarmRinging: Boolean,
    val isAlarmSnoozed: Boolean,
    val backlightBoost: Float,
    val animTimeSec: Float
)

/**
 * Full-bleed OpenGL ES 2.0 3D Architectural Clock & Living World surface.
 *
 * Drives [WorldScenes3D] and [FrostedClockRenderer3D] with:
 * - Adaptive frame rate (~60fps during motion/transitions/interactions, ~26fps during calm idle/sleep)
 * - Subtle gyroscope / gravity tilt parallax + spring-back touch-drag parallax
 * - Diegetic pre-milestone wall-clock glances & 45-minute nocturnal sleep-position rollover buckets
 * - Tap-to-interact hit testing (Frosted Clock glass wave -> Buddy tap wave -> HUD toggle)
 */
@Composable
fun ClockMate3DSurface(
    settings: ClockSettings,
    weather: WeatherState,
    currentTime: LocalDateTime,
    secondFloat: Float,
    digitState: ClockDigitRenderState,
    buddyState: BuddyRenderState,
    focusState: FocusTimerState,
    isAlarmRinging: Boolean,
    isAlarmSnoozed: Boolean,
    backlightBoost: Float,
    hudVisible: Boolean,
    onToggleHud: () -> Unit,
    onRevealHud: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val snapshot = SurfaceRenderSnapshot(
        settings = settings,
        weather = weather,
        currentTime = currentTime,
        secondFloat = secondFloat,
        digitState = digitState,
        buddyState = buddyState,
        focusState = focusState,
        isAlarmRinging = isAlarmRinging,
        isAlarmSnoozed = isAlarmSnoozed,
        backlightBoost = backlightBoost,
        animTimeSec = buddyState.animTimeSec
    )

    val renderer = remember { ClockMate3DRenderer(snapshot) }
    SideEffect {
        renderer.latestSnapshot = snapshot
    }

    val glSurfaceView = remember(context) {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
    }

    // Track surface dimensions in pixels for normalized tap hit-testing & drag parallax
    var viewWidthPx by remember { mutableIntStateOf(1) }
    var viewHeightPx by remember { mutableIntStateOf(1) }

    // Touch-drag parallax state (springs smoothly back to 0 on release)
    var isDraggingParallax by remember { mutableStateOf(false) }
    var dragParallaxX by remember { mutableFloatStateOf(0f) }
    var dragParallaxY by remember { mutableFloatStateOf(0f) }

    // Sensor tilt parallax state (updated from SensorManager low-pass filter)
    val tiltState = remember { TiltParallaxTracker(context) }

    val latestSettings by rememberUpdatedState(settings)
    val latestHudVisible by rememberUpdatedState(hudVisible)
    val latestOnToggleHud by rememberUpdatedState(onToggleHud)
    val latestOnRevealHud by rememberUpdatedState(onRevealHud)
    val latestBuddyState by rememberUpdatedState(buddyState)
    val latestDigitState by rememberUpdatedState(digitState)
    val latestAlarmRinging by rememberUpdatedState(isAlarmRinging)

    // Lifecycle binding for GLSurfaceView & parallax sensor
    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    glSurfaceView.onResume()
                    if (latestSettings.parallaxEnabled) {
                        tiltState.start()
                    }
                    glSurfaceView.requestRender()
                }

                Lifecycle.Event.ON_PAUSE -> {
                    tiltState.stop()
                    glSurfaceView.onPause()
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            glSurfaceView.onResume()
            if (latestSettings.parallaxEnabled) {
                tiltState.start()
            }
            glSurfaceView.requestRender()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            tiltState.stop()
            glSurfaceView.queueEvent {
                renderer.releaseGlResources()
            }
            glSurfaceView.onPause()
        }
    }

    // React dynamically when user toggles parallaxEnabled in settings
    LaunchedEffect(settings.parallaxEnabled) {
        if (settings.parallaxEnabled) {
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                tiltState.start()
            }
        } else {
            tiltState.stop()
            dragParallaxX = 0f
            dragParallaxY = 0f
            isDraggingParallax = false
            renderer.setParallax(0f, 0f)
        }
    }

    // Adaptive frame pacer (~60fps when high-motion, ~26fps during calm idle/sleeping stretches)
    LaunchedEffect(glSurfaceView) {
        var lastRenderNanos = 0L
        var lastSpringNanos = 0L

        while (true) {
            withFrameNanos { frameNanos ->
                val springDt = if (lastSpringNanos == 0L) {
                    1f / 60f
                } else {
                    ((frameNanos - lastSpringNanos) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                }
                lastSpringNanos = frameNanos

                // Smooth spring-back of touch-drag parallax when finger is released
                if (!isDraggingParallax && (abs(dragParallaxX) > 0.0015f || abs(dragParallaxY) > 0.0015f)) {
                    val decay = exp(-6.8f * springDt)
                    dragParallaxX *= decay
                    dragParallaxY *= decay
                    if (abs(dragParallaxX) <= 0.0015f) dragParallaxX = 0f
                    if (abs(dragParallaxY) <= 0.0015f) dragParallaxY = 0f
                }

                val parallaxEnabled = latestSettings.parallaxEnabled
                if (parallaxEnabled) {
                    val totalX = (tiltState.tiltX + dragParallaxX).coerceIn(-1.2f, 1.2f)
                    val totalY = (tiltState.tiltY + dragParallaxY).coerceIn(-1.2f, 1.2f)
                    renderer.setParallax(totalX, totalY)
                } else {
                    renderer.setParallax(0f, 0f)
                }

                val parallaxActive = parallaxEnabled && (
                    isDraggingParallax ||
                        abs(dragParallaxX) > 0.005f ||
                        abs(dragParallaxY) > 0.005f
                    )
                val tapReactionActive = renderer.isInteractionAnimationActive()
                val buddy = latestBuddyState
                val digits = latestDigitState
                val isHighMotion = buddy.isMoving ||
                    digits.isTransitionActive ||
                    latestAlarmRinging ||
                    buddy.activity in HIGH_MOTION_ACTIVITIES ||
                    parallaxActive ||
                    tapReactionActive ||
                    latestHudVisible

                val minInterval = if (isHighMotion) 0L else CALM_FRAME_INTERVAL_NANOS
                if (lastRenderNanos == 0L || frameNanos - lastRenderNanos >= minInterval) {
                    lastRenderNanos = frameNanos
                    glSurfaceView.requestRender()
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                viewWidthPx = size.width.coerceAtLeast(1)
                viewHeightPx = size.height.coerceAtLeast(1)
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        val nx = (offset.x / viewWidthPx.toFloat()).coerceIn(0f, 1f)
                        val ny = (offset.y / viewHeightPx.toFloat()).coerceIn(0f, 1f)
                        when {
                            renderer.hitTestClockNorm(nx, ny) -> {
                                renderer.triggerGlassWave()
                                glSurfaceView.requestRender()
                                latestOnRevealHud()
                            }

                            renderer.hitTestBuddyNorm(nx, ny) -> {
                                renderer.triggerBuddyTapReaction()
                                glSurfaceView.requestRender()
                            }

                            else -> {
                                latestOnToggleHud()
                            }
                        }
                    }
                )
            }
            .pointerInput(settings.parallaxEnabled) {
                if (!settings.parallaxEnabled) return@pointerInput
                detectDragGestures(
                    onDragStart = {
                        isDraggingParallax = true
                    },
                    onDragEnd = {
                        isDraggingParallax = false
                    },
                    onDragCancel = {
                        isDraggingParallax = false
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val scaleX = (viewWidthPx * 0.42f).coerceAtLeast(120f)
                        val scaleY = (viewHeightPx * 0.42f).coerceAtLeast(120f)
                        dragParallaxX = (dragParallaxX + dragAmount.x / scaleX)
                            .coerceIn(-DRAG_MAX_PARALLAX, DRAG_MAX_PARALLAX)
                        dragParallaxY = (dragParallaxY + dragAmount.y / scaleY)
                            .coerceIn(-DRAG_MAX_PARALLAX, DRAG_MAX_PARALLAX)
                    }
                )
            }
    ) {
        AndroidView(
            factory = { glSurfaceView },
            modifier = Modifier.fillMaxSize()
        )
    }
}

private class ClockMate3DRenderer(
    initialSnapshot: SurfaceRenderSnapshot
) : GLSurfaceView.Renderer {

    @Volatile
    var latestSnapshot: SurfaceRenderSnapshot = initialSnapshot

    @Volatile
    private var parallaxX: Float = 0f

    @Volatile
    private var parallaxY: Float = 0f

    @Volatile
    private var tapReactionRemainingSec: Float = 0f

    @Volatile
    private var glassWaveHighMotionSec: Float = 0f

    @Volatile
    private var lastClockRectNorm: FloatArray = floatArrayOf(0f, 0f, 0f, 0f)

    private val pendingGlassWave = AtomicBoolean(false)

    private val meshes = MeshLibrary()
    private val shaders = ShaderLibrary()
    private val buddyPoseBlender = BuddyPoseBlender()
    private val worldScenes = WorldScenes3D()
    private val frostedClock = FrostedClockRenderer3D()

    private var viewportW: Int = 1
    private var viewportH: Int = 1
    private var lastFrameNanos: Long = 0L

    fun setParallax(x: Float, y: Float) {
        parallaxX = x
        parallaxY = y
    }

    fun triggerGlassWave() {
        pendingGlassWave.set(true)
        glassWaveHighMotionSec = GLASS_WAVE_HIGH_MOTION_SEC
    }

    fun triggerBuddyTapReaction() {
        tapReactionRemainingSec = TAP_REACTION_DURATION_SEC
    }

    fun isInteractionAnimationActive(): Boolean =
        tapReactionRemainingSec > 0.01f || glassWaveHighMotionSec > 0.01f

    fun hitTestClockNorm(normX: Float, normY: Float): Boolean {
        val rect = lastClockRectNorm
        if (rect.size < 4) return false
        val left = rect[0]
        val top = rect[1]
        val right = rect[2]
        val bottom = rect[3]
        if (right <= left || bottom <= top) return false
        return normX in left..right && normY in top..bottom
    }

    fun hitTestBuddyNorm(normX: Float, normY: Float): Boolean {
        return try {
            worldScenes.hitTestBuddyNorm(normX, normY)
        } catch (_: Exception) {
            false
        }
    }

    fun releaseGlResources() {
        frostedClock.release()
        meshes.release()
        shaders.release()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Clean out any stale handles after an EGL context loss
        frostedClock.release()
        meshes.release()
        shaders.release()

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)
        GLES20.glClearColor(0.06f, 0.07f, 0.08f, 1f)

        shaders.warmUp()
        frostedClock.initGl()
        lastFrameNanos = 0L
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewportW, viewportH)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNanos = System.nanoTime()
        val dtSec = if (lastFrameNanos == 0L) {
            1f / 60f
        } else {
            ((nowNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
        }
        lastFrameNanos = nowNanos

        val snap = latestSnapshot

        if (pendingGlassWave.getAndSet(false)) {
            frostedClock.triggerGlassWave()
        }

        val currentTapRemaining = tapReactionRemainingSec
        val tapReactionElapsedSec = if (currentTapRemaining > 0f) {
            val nextRemaining = (currentTapRemaining - dtSec).coerceAtLeast(0f)
            tapReactionRemainingSec = nextRemaining
            (TAP_REACTION_DURATION_SEC - nextRemaining).coerceIn(0f, TAP_REACTION_DURATION_SEC)
        } else {
            0f
        }
        val currentWaveSec = glassWaveHighMotionSec
        if (currentWaveSec > 0f) {
            glassWaveHighMotionSec = (currentWaveSec - dtSec).coerceAtLeast(0f)
        }

        val clockGlanceWeight = computeClockGlanceWeight(
            currentTime = snap.currentTime,
            secondFloat = snap.secondFloat,
            schedule = snap.settings.schedule
        )
        val sleepHourBucket = computeSleepHourBucket(snap.currentTime)

        val buddyPose = buddyPoseBlender.update(
            dtSec = dtSec,
            state = snap.buddyState,
            clockGlanceWeight = clockGlanceWeight,
            tapReactionTimeSec = tapReactionElapsedSec,
            sleepHourBucket = sleepHourBucket
        )
        val sleepPosition = buddyPoseBlender.currentSleepPosition

        GLES20.glViewport(0, 0, viewportW, viewportH)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val cameraOutput = worldScenes.updateAndRender(
            dtSec = dtSec,
            widthPx = viewportW,
            heightPx = viewportH,
            settings = snap.settings,
            weather = snap.weather,
            currentTime = snap.currentTime,
            secondFloat = snap.secondFloat,
            buddyState = snap.buddyState,
            buddyPose = buddyPose,
            sleepPosition = sleepPosition,
            focusState = snap.focusState,
            isAlarmRinging = snap.isAlarmRinging,
            backlightBoost = snap.backlightBoost,
            parallaxX = parallaxX,
            parallaxY = parallaxY,
            animTimeSec = snap.animTimeSec,
            meshes = meshes,
            litProgram = shaders.pbrLit,
            unlitProgram = shaders.unlitGlow
        )

        lastClockRectNorm = cameraOutput.clockScreenRectNorm

        val isSleeping = snap.buddyState.activity == BuddyActivity.SLEEPING_IN_BED ||
            snap.buddyState.activity == BuddyActivity.SNOOZED_UNDER_BLANKET

        frostedClock.render(
            dtSec = dtSec,
            viewportW = viewportW,
            viewportH = viewportH,
            viewProj = cameraOutput.viewProj,
            cameraPos = cameraOutput.cameraPos,
            placement = cameraOutput.clockPlacement,
            settings = snap.settings,
            weather = snap.weather,
            currentTime = snap.currentTime,
            secondFloat = snap.secondFloat,
            digitState = snap.digitState,
            focusState = snap.focusState,
            isAlarmRinging = snap.isAlarmRinging,
            isAlarmSnoozed = snap.isAlarmSnoozed,
            isSleeping = isSleeping,
            backlightBoost = snap.backlightBoost,
            animTimeSec = snap.animTimeSec,
            meshes = meshes,
            shaders = shaders
        )
    }
}

/**
 * Lightweight low-pass filtered gravity/accelerometer tilt parallax tracker.
 * Automatically adapts to current display rotation and slowly recentering baseline
 * so a phone resting upright on a desk stand naturally centers at `(0, 0)`.
 */
private class TiltParallaxTracker(
    private val context: Context
) : SensorEventListener {

    private val sensorManager: SensorManager? =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val sensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var registered = false
    private var hasSample = false
    private var filteredX = 0f
    private var filteredY = 0f
    private var baselineX = 0f
    private var baselineY = 0f

    @Volatile
    var tiltX: Float = 0f
        private set

    @Volatile
    var tiltY: Float = 0f
        private set

    fun start() {
        val mgr = sensorManager ?: return
        val s = sensor ?: return
        if (registered) return
        hasSample = false
        registered = mgr.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        if (!registered) return
        sensorManager?.unregisterListener(this)
        registered = false
        hasSample = false
        tiltX = 0f
        tiltY = 0f
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.values.size < 2) return
        val gx = event.values[0]
        val gy = event.values[1]

        val rotation = currentDisplayRotation()
        val (sx, sy) = when (rotation) {
            Surface.ROTATION_90 -> gy to gx
            Surface.ROTATION_180 -> gx to -gy
            Surface.ROTATION_270 -> -gy to -gx
            else -> -gx to gy
        }

        if (!hasSample) {
            hasSample = true
            filteredX = sx
            filteredY = sy
            baselineX = sx
            baselineY = sy
            tiltX = 0f
            tiltY = 0f
            return
        }

        // Smooth low-pass filter on live gravity + ultra-slow neutral stand drift recentering
        filteredX += (sx - filteredX) * 0.12f
        filteredY += (sy - filteredY) * 0.12f
        baselineX += (filteredX - baselineX) * 0.008f
        baselineY += (filteredY - baselineY) * 0.008f

        val dx = ((filteredX - baselineX) / 4.2f).coerceIn(-TILT_MAX_PARALLAX, TILT_MAX_PARALLAX)
        val dy = ((filteredY - baselineY) / 4.2f).coerceIn(-TILT_MAX_PARALLAX, TILT_MAX_PARALLAX)
        tiltX = dx
        tiltY = dy
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Suppress("DEPRECATION")
    private fun currentDisplayRotation(): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display?.rotation ?: Surface.ROTATION_90
            } else {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                wm?.defaultDisplay?.rotation ?: Surface.ROTATION_90
            }
        } catch (_: Exception) {
            Surface.ROTATION_90
        }
    }
}

/**
 * Smoothly pulses to `1f` for ~12 seconds right before scheduled breaks, `goHomeTime`,
 * and `bedtime` so Buddy naturally glances up at the giant frosted clock on his wall.
 */
internal fun computeClockGlanceWeight(
    currentTime: LocalDateTime,
    secondFloat: Float,
    schedule: DailySchedule
): Float {
    val nowSec = currentTime.hour * 3600f + currentTime.minute * 60f + secondFloat.coerceIn(0f, 59.999f)
    val targets = arrayOf(
        schedule.lunchBreak.start,
        schedule.afternoonBreak.start,
        schedule.goHomeTime,
        schedule.bedtime
    )

    var bestWeight = 0f
    for (target in targets) {
        val w = glancePulseForTarget(nowSec, target)
        if (w > bestWeight) bestWeight = w
    }
    return bestWeight
}

private fun glancePulseForTarget(nowSec: Float, target: TimeOfDay): Float {
    val targetSec = target.totalMinutes * 60f
    var secsUntil = targetSec - nowSec
    if (secsUntil < -43200f) {
        secsUntil += 86400f
    }
    if (secsUntil < 0f || secsUntil > CLOCK_GLANCE_WINDOW_SEC) {
        return 0f
    }
    // Smooth 2.4s ramp-in (12s -> 9.6s), steady look (9.6s -> 2.0s), smooth 2.0s ease-out
    val rampIn = Mat4Util.smoothStep((CLOCK_GLANCE_WINDOW_SEC - secsUntil) / 2.4f)
    val rampOut = Mat4Util.smoothStep(secsUntil / 2.0f)
    return (rampIn * rampOut).coerceIn(0f, 1f)
}

/**
 * Rotates Buddy smoothly between all 4 [SleepPosition] postures roughly every 45 minutes
 * through the night (and updates cleanly when scrubbing night hours in demo mode).
 */
internal fun computeSleepHourBucket(currentTime: LocalDateTime): Int {
    return (currentTime.hour * 60 + currentTime.minute) / 45
}
