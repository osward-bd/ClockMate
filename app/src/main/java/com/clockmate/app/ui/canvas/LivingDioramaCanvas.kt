package com.clockmate.app.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.model.WeatherState
import com.clockmate.app.ui.theme.*
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class DioramaSceneKind {
    OFFICE,
    ROAD_COMMUTE,
    HOME
}

/**
 * Top-level convenience entry points forwarding to [LivingDioramaCanvas] so callers
 * can import either `LivingDioramaCanvas.drawLivingDiorama` or top-level `drawLivingDiorama`.
 */
fun computeFloorY(stageRect: Rect, showStatusPill: Boolean): Float =
    LivingDioramaCanvas.computeFloorY(stageRect, showStatusPill)

fun computeDioramaPixelSize(stageRect: Rect, isUnifiedMode: Boolean = true): Float =
    LivingDioramaCanvas.computeDioramaPixelSize(stageRect, isUnifiedMode)

fun DrawScope.drawLivingDiorama(
    stageRect: Rect,
    buddyState: BuddyRenderState,
    weather: WeatherState,
    palette: LcdPalette,
    isUnifiedMode: Boolean = true,
    showStatusPill: Boolean = false,
    backlightBoost: Float = 0f,
    animTimeSec: Float = buddyState.animTimeSec,
    sceneKindOverride: DioramaSceneKind? = null,
    sceneAlpha: Float = 1f,
    clockBoardRect: Rect? = null
) = with(LivingDioramaCanvas) {
    drawLivingDiorama(
        stageRect = stageRect,
        buddyState = buddyState,
        weather = weather,
        palette = palette,
        isUnifiedMode = isUnifiedMode,
        showStatusPill = showStatusPill,
        backlightBoost = backlightBoost,
        animTimeSec = animTimeSec,
        sceneKindOverride = sceneKindOverride,
        sceneAlpha = sceneAlpha,
        clockBoardRect = clockBoardRect
    )
}

/**
 * Renders the 60fps procedural 5-tone monochrome LCD pixel-art living room, cozy office,
 * exterior architectural cutaway (in Adaptive Split View), and Honda ADV 160 motorcycle commute
 * diorama strictly inside [stageRect].
 *
 * 100% floor-anchored (`ROOM_CEILING_U = 58f`): every wall feature, window, shelf, lamp, door,
 * and piece of furniture is positioned upward from [floorY] in integer virtual pixel units `u`,
 * eliminating tall-pane void distortion on 4:3 tablets and locking Buddy cleanly to every prop.
 */
object LivingDioramaCanvas {

    const val ROOM_CEILING_U = 58f
    const val CEILING_SLAB_TOP_U = 62f
    const val WORLD_WIDTH_U = 248f

    private data class DioramaCamera(
        val u: Float,
        val floorY: Float,
        val ceilingY: Float,
        val slabTopY: Float,
        val roomTopY: Float,
        val worldLeftPx: Float,
        val worldWidthPx: Float
    ) {
        fun xAt(norm: Float): Float = (worldLeftPx + worldWidthPx * norm).roundToInt().toFloat()
        fun yUp(elevU: Float): Float = (floorY - elevU * u).roundToInt().toFloat()
    }

    // -------------------------------------------------------------------------
    // Public Scene Resolution, Floor Datum & Virtual Pixel Scale
    // -------------------------------------------------------------------------

    fun resolveSceneKind(phase: DailyPhase): DioramaSceneKind = when (phase) {
        DailyPhase.WORKING,
        DailyPhase.SCHEDULED_BREAK -> DioramaSceneKind.OFFICE

        DailyPhase.COMMUTING_TO_WORK,
        DailyPhase.MOTORCYCLE_COMMUTE_HOME -> DioramaSceneKind.ROAD_COMMUTE

        DailyPhase.SLEEPING,
        DailyPhase.WAKING_UP,
        DailyPhase.MORNING_PREP,
        DailyPhase.ARRIVING_HOME,
        DailyPhase.HOME_EVENING,
        DailyPhase.PRE_BED_ROUTINE,
        DailyPhase.WEEKEND_HOME -> DioramaSceneKind.HOME
    }

    fun resolveSceneKind(phase: DailyPhase, activity: BuddyActivity): DioramaSceneKind = when (activity) {
        BuddyActivity.LEAVING_HOME_TO_BIKE,
        BuddyActivity.MOUNTING_ADV160_HOME,
        BuddyActivity.EATING_DINNER,
        BuddyActivity.TURNING_OFF_LAMP,
        BuddyActivity.CLIMBING_INTO_BED -> DioramaSceneKind.HOME

        BuddyActivity.ARRIVING_OFFICE_PARK,
        BuddyActivity.ENTERING_OFFICE_DOOR,
        BuddyActivity.LEAVING_OFFICE_TO_BIKE,
        BuddyActivity.MOUNTING_ADV160_OFFICE -> DioramaSceneKind.OFFICE

        BuddyActivity.RIDING_ADV160_TO_WORK,
        BuddyActivity.RIDING_ADV160_HOME -> DioramaSceneKind.ROAD_COMMUTE

        else -> resolveSceneKind(phase)
    }

    /**
     * Computes the exact snapped floor baseline Y inside [stageRect] so room furniture,
     * Buddy, and the Clock Mechanic ladders all stand on the exact same floor plane.
     */
    fun computeFloorY(stageRect: Rect, showStatusPill: Boolean): Float {
        val isUnified = !showStatusPill
        val u = computeDioramaPixelSize(stageRect, isUnifiedMode = isUnified)
        val floorApronPx = if (showStatusPill) {
            (18f * u).coerceIn(stageRect.height * 0.13f, stageRect.height * 0.20f)
        } else {
            (10f * u).coerceIn(stageRect.height * 0.12f, stageRect.height * 0.17f)
        }
        return (stageRect.bottom - floorApronPx).roundToInt().toFloat()
    }

    /**
     * Computes the crisp virtual pixel unit `u` (~2x finer than v1, 28u standing Buddy):
     * - Unified LCD: full 248u room panorama.
     * - Adaptive Split View: cozy close-up camera viewport sized by aspect ratio.
     */
    fun computeDioramaPixelSize(stageRect: Rect, isUnifiedMode: Boolean = true): Float {
        if (isUnifiedMode) {
            val byHeight = stageRect.height / 68f
            val byWidth = stageRect.width / WORLD_WIDTH_U
            return min(byHeight, byWidth).coerceIn(1.5f, 16.0f)
        }
        val aspect = stageRect.width / stageRect.height.coerceAtLeast(1f)
        val targetVisibleU = when {
            aspect < 0.72f -> 94f   // 4:3 tablets -> crisp close-up studio view
            aspect < 0.90f -> 104f  // 16:10 tablets & 16:9 phones
            aspect < 1.15f -> 118f  // 20:9 phones
            else -> 148f
        }
        return min(stageRect.width / targetVisibleU, stageRect.height / 76f).coerceIn(1.5f, 16.0f)
    }

    /**
     * Main entry point for drawing the living diorama stage.
     */
    fun DrawScope.drawLivingDiorama(
        stageRect: Rect,
        buddyState: BuddyRenderState,
        weather: WeatherState,
        palette: LcdPalette,
        isUnifiedMode: Boolean = true,
        showStatusPill: Boolean = false,
        backlightBoost: Float = 0f,
        animTimeSec: Float = buddyState.animTimeSec,
        sceneKindOverride: DioramaSceneKind? = null,
        sceneAlpha: Float = 1f,
        clockBoardRect: Rect? = null
    ) {
        val alpha = sceneAlpha.coerceIn(0f, 1f)
        if (alpha <= 0.005f || stageRect.width <= 8f || stageRect.height <= 8f) return

        val effectivePalette = scalePaletteAlpha(palette, alpha)
        val sceneKind = sceneKindOverride ?: resolveSceneKind(buddyState.phase, buddyState.activity)
        val camera = buildCamera(
            stageRect = stageRect,
            buddyState = buddyState,
            sceneKind = sceneKind,
            isUnifiedMode = isUnifiedMode,
            showStatusPill = showStatusPill
        )

        val isSleepingQuiet = effectivePalette.isNight &&
            !buddyState.lampOn &&
            (buddyState.activity == BuddyActivity.SLEEPING_IN_BED ||
                buddyState.activity == BuddyActivity.SNOOZED_UNDER_BLANKET)

        val roomPalette = if (isSleepingQuiet && sceneKind == DioramaSceneKind.HOME) {
            attenuateForSleep(effectivePalette, 0.25f)
        } else {
            effectivePalette
        }
        val buddyPalette = if (isSleepingQuiet && sceneKind == DioramaSceneKind.HOME) {
            attenuateForSleep(effectivePalette, 0.12f)
        } else {
            effectivePalette
        }

        clipRect(
            left = stageRect.left,
            top = stageRect.top,
            right = stageRect.right,
            bottom = stageRect.bottom
        ) {
            when (sceneKind) {
                DioramaSceneKind.OFFICE -> drawOfficeScene(
                    stageRect = stageRect,
                    camera = camera,
                    roomPalette = roomPalette,
                    buddyPalette = buddyPalette,
                    weather = weather,
                    buddyState = buddyState,
                    isUnifiedMode = isUnifiedMode,
                    backlightBoost = backlightBoost,
                    animTimeSec = animTimeSec
                )

                DioramaSceneKind.ROAD_COMMUTE -> drawAdv160CommuteScene(
                    stageRect = stageRect,
                    camera = camera,
                    palette = effectivePalette,
                    weather = weather,
                    buddyState = buddyState,
                    animTimeSec = animTimeSec
                )

                DioramaSceneKind.HOME -> drawHomeScene(
                    stageRect = stageRect,
                    camera = camera,
                    roomPalette = roomPalette,
                    buddyPalette = buddyPalette,
                    weather = weather,
                    buddyState = buddyState,
                    isUnifiedMode = isUnifiedMode,
                    backlightBoost = backlightBoost,
                    animTimeSec = animTimeSec
                )
            }

            // Downward Night Glow ambient cone cast from the wall-mounted clock onto the room below
            if (isUnifiedMode && effectivePalette.isNight && sceneKind != DioramaSceneKind.ROAD_COMMUTE) {
                drawClockDownwardNightGlow(
                    stageRect = stageRect,
                    clockBoardRect = clockBoardRect,
                    camera = camera,
                    palette = effectivePalette,
                    backlightBoost = backlightBoost
                )
            }

            // Crisp integer-snapped minimalist status pill inside the wooden floorboard apron
            if (showStatusPill && buddyState.statusLabel.isNotBlank()) {
                drawMinimalStatusPill(
                    stageRect = stageRect,
                    floorY = camera.floorY,
                    label = buddyState.statusLabel,
                    u = camera.u,
                    palette = effectivePalette
                )
            }
        }
    }

    private fun buildCamera(
        stageRect: Rect,
        buddyState: BuddyRenderState,
        sceneKind: DioramaSceneKind,
        isUnifiedMode: Boolean,
        showStatusPill: Boolean
    ): DioramaCamera {
        val u = computeDioramaPixelSize(stageRect, isUnifiedMode = isUnifiedMode)
        val floorY = computeFloorY(stageRect, showStatusPill = showStatusPill)
        val ceilingY = (floorY - ROOM_CEILING_U * u).roundToInt().toFloat()
        val slabTopY = (floorY - CEILING_SLAB_TOP_U * u).roundToInt().toFloat()
        val roomTopY = if (isUnifiedMode) min(stageRect.top, ceilingY) else ceilingY

        if (isUnifiedMode || sceneKind == DioramaSceneKind.ROAD_COMMUTE) {
            return DioramaCamera(
                u = u,
                floorY = floorY,
                ceilingY = ceilingY,
                slabTopY = slabTopY,
                roomTopY = roomTopY,
                worldLeftPx = stageRect.left.roundToInt().toFloat(),
                worldWidthPx = stageRect.width
            )
        }

        val worldWidthPx = max(stageRect.width, WORLD_WIDTH_U * u)
        val maxScroll = (worldWidthPx - stageRect.width).coerceAtLeast(0f)
        val focusNormX = when (buddyState.activity) {
            BuddyActivity.SLEEPING_IN_BED,
            BuddyActivity.SNOOZED_UNDER_BLANKET,
            BuddyActivity.TURNING_OFF_LAMP,
            BuddyActivity.CLIMBING_INTO_BED -> 0.91f
            BuddyActivity.PARKING_ADV160,
            BuddyActivity.MOUNTING_ADV160_HOME -> 0.135f
            BuddyActivity.ARRIVING_OFFICE_PARK,
            BuddyActivity.MOUNTING_ADV160_OFFICE -> 0.93f
            else -> buddyState.normalizedX.coerceIn(0f, 1f)
        }
        val cameraScrollPx = (focusNormX * worldWidthPx - stageRect.width * 0.5f)
            .coerceIn(0f, maxScroll)
        val worldLeftPx = (stageRect.left - cameraScrollPx).roundToInt().toFloat()

        return DioramaCamera(
            u = u,
            floorY = floorY,
            ceilingY = ceilingY,
            slabTopY = slabTopY,
            roomTopY = roomTopY,
            worldLeftPx = worldLeftPx,
            worldWidthPx = worldWidthPx
        )
    }

    // -------------------------------------------------------------------------
    // Palette Helpers
    // -------------------------------------------------------------------------

    private fun scalePaletteAlpha(palette: LcdPalette, alpha: Float): LcdPalette {
        if (alpha >= 0.995f) return palette
        return palette.copy(
            background = palette.background.copy(alpha = palette.background.alpha * alpha),
            wallTint = palette.wallTint.copy(alpha = palette.wallTint.alpha * alpha),
            clockPanelBg = palette.clockPanelBg.copy(alpha = palette.clockPanelBg.alpha * alpha),
            inkPrimary = palette.inkPrimary.copy(alpha = palette.inkPrimary.alpha * alpha),
            inkSecondary = palette.inkSecondary.copy(alpha = palette.inkSecondary.alpha * alpha),
            ghostSegment = palette.ghostSegment.copy(alpha = palette.ghostSegment.alpha * alpha),
            borderStroke = palette.borderStroke.copy(alpha = palette.borderStroke.alpha * alpha),
            floorLine = palette.floorLine.copy(alpha = palette.floorLine.alpha * alpha),
            ambientGlow = palette.ambientGlow.copy(alpha = palette.ambientGlow.alpha * alpha),
            tone0 = palette.tone0.copy(alpha = palette.tone0.alpha * alpha),
            tone1 = palette.tone1.copy(alpha = palette.tone1.alpha * alpha),
            tone2 = palette.tone2.copy(alpha = palette.tone2.alpha * alpha),
            tone3 = palette.tone3.copy(alpha = palette.tone3.alpha * alpha),
            tone4 = palette.tone4.copy(alpha = palette.tone4.alpha * alpha),
            lampGlow = palette.lampGlow.copy(alpha = palette.lampGlow.alpha * alpha)
        )
    }

    private fun attenuateForSleep(palette: LcdPalette, fraction: Float): LcdPalette {
        val base = palette.tone0
        return palette.copy(
            tone1 = lerp(palette.tone1, base, fraction),
            tone2 = lerp(palette.tone2, base, fraction),
            tone3 = lerp(palette.tone3, base, fraction),
            tone4 = lerp(palette.tone4, base, fraction * 0.85f),
            inkPrimary = lerp(palette.inkPrimary, base, fraction * 0.85f),
            inkSecondary = lerp(palette.inkSecondary, base, fraction),
            floorLine = lerp(palette.floorLine, base, fraction)
        )
    }

    // -------------------------------------------------------------------------
    // Crisp Snapped Primitives & Architectural Helpers
    // -------------------------------------------------------------------------

    private fun rimHi(palette: LcdPalette): Color =
        if (palette.isNight) palette.tone3 else palette.tone0

    private fun DrawScope.drawBox(
        ox: Float,
        oy: Float,
        gx: Int,
        gy: Int,
        gw: Int,
        gh: Int,
        u: Float,
        fill: Color? = null,
        stroke: Color? = null
    ) {
        if (gw <= 0 || gh <= 0) return
        if (fill != null && fill.alpha > 0.001f) {
            drawPx(ox, oy, gx, gy, gw, gh, u, fill)
        }
        if (stroke != null && stroke.alpha > 0.001f) {
            drawPx(ox, oy, gx, gy, gw, 1, u, stroke)
            if (gh > 1) drawPx(ox, oy, gx, gy + gh - 1, gw, 1, u, stroke)
            if (gh > 2) {
                drawPx(ox, oy, gx, gy + 1, 1, gh - 2, u, stroke)
                if (gw > 1) drawPx(ox, oy, gx + gw - 1, gy + 1, 1, gh - 2, u, stroke)
            }
        }
    }

    private fun DrawScope.drawInteriorBackdrop(
        leftPx: Float,
        rightPx: Float,
        stageRect: Rect,
        camera: DioramaCamera,
        palette: LcdPalette,
        isUnifiedMode: Boolean
    ) {
        val u = camera.u
        val floorY = camera.floorY
        val wallTopY = camera.roomTopY
        val spanW = (rightPx - leftPx).coerceAtLeast(0f)
        if (spanW <= 0f) return

        // 1) Base plaster wall fill
        drawRect(
            color = palette.tone1,
            topLeft = Offset(leftPx, wallTopY),
            size = Size(spanW, (floorY - wallTopY).coerceAtLeast(0f))
        )

        // Subtle tactile plaster micro-speckle (25% Bayer dither bands)
        val upperTop = max(wallTopY, camera.yUp(55f))
        val midWallY = camera.yUp(32f)
        val railTopY = camera.yUp(16f)
        if (midWallY > upperTop) {
            drawBayerDitherRect(
                left = leftPx,
                top = upperTop,
                width = spanW,
                height = midWallY - upperTop,
                u = u,
                color = palette.tone0,
                level = 1,
                alpha = if (palette.isNight) 0.14f else 0.34f
            )
        }
        if (railTopY > midWallY) {
            drawBayerDitherRect(
                left = leftPx,
                top = midWallY,
                width = spanW,
                height = railTopY - midWallY,
                u = u,
                color = palette.tone2,
                level = 1,
                alpha = if (palette.isNight) 0.14f else 0.18f
            )
        }

        // 2) Beadboard wainscoting (3u..15u) + beveled chair rail (14u..16u)
        val wainTopY = camera.yUp(15f)
        val baseTopY = camera.yUp(3f)
        drawRect(
            color = palette.tone2.copy(alpha = if (palette.isNight) 0.34f else 0.38f),
            topLeft = Offset(leftPx, wainTopY),
            size = Size(spanW, (baseTopY - wainTopY).coerceAtLeast(0f))
        )

        // Vertical beadboard grooves every 4u snapped cleanly to grid
        val grooveStepPx = 4f * u
        val startCol = ((max(leftPx, stageRect.left - grooveStepPx) - leftPx) / grooveStepPx).toInt().coerceAtLeast(0)
        val endCol = ((min(rightPx, stageRect.right + grooveStepPx) - leftPx) / grooveStepPx).toInt()
        val grooveColor = palette.tone3.copy(alpha = if (palette.isNight) 0.32f else 0.28f)
        for (c in startCol..endCol) {
            val gx = leftPx + c * grooveStepPx
            if (gx >= leftPx && gx + u <= rightPx) {
                drawPx(gx, wainTopY, 0, 1, 1, 11, u, grooveColor)
            }
        }

        // Chair rail molding (14u..16u)
        val railHighlight = if (palette.isNight) palette.tone3.copy(alpha = 0.7f) else palette.tone0
        drawRect(railHighlight, Offset(leftPx, camera.yUp(16f)), Size(spanW, u))
        drawRect(palette.tone2, Offset(leftPx, camera.yUp(15f)), Size(spanW, u))
        drawRect(
            palette.tone3.copy(alpha = 0.55f),
            Offset(leftPx, camera.yUp(14f)),
            Size(spanW, u)
        )

        // 3) Baseboard molding (0u..3u)
        drawRect(palette.tone3, Offset(leftPx, camera.yUp(3f)), Size(spanW, u))
        drawRect(palette.tone2, Offset(leftPx, camera.yUp(2f)), Size(spanW, 2f * u))

        // 4) Unified Catwalk Recess Shadow / Split-View 4u Timber Ceiling Slab (58u..62u)
        if (isUnifiedMode) {
            val topShadowY = stageRect.top.roundToInt().toFloat()
            val shadowLineH = max(1f, u)
            drawRect(
                color = palette.tone3.copy(alpha = if (palette.isNight) 0.30f else 0.20f),
                topLeft = Offset(leftPx, topShadowY),
                size = Size(spanW, shadowLineH)
            )
            drawBayerDitherRect(
                left = leftPx,
                top = topShadowY + shadowLineH,
                width = spanW,
                height = 2f * u,
                u = u,
                color = palette.tone3,
                level = 1,
                alpha = if (palette.isNight) 0.18f else 0.14f
            )
        } else {
            val slabTopY = camera.slabTopY
            // 4u solid architectural ceiling slab separating interior from exterior roof/sky
            drawRect(palette.tone4, Offset(leftPx, slabTopY), Size(spanW, u))
            drawRect(palette.tone2, Offset(leftPx, slabTopY + u), Size(spanW, 2f * u))
            drawRect(palette.tone3, Offset(leftPx, slabTopY + 3f * u), Size(spanW, u))
            drawRect(palette.tone4, Offset(leftPx, camera.ceilingY), Size(spanW, u))
            // Exposed timber joist end blocks along the slab every 14u
            val joistStep = 14f * u
            val jStart = ((max(leftPx, stageRect.left - joistStep) - leftPx) / joistStep).toInt().coerceAtLeast(0)
            val jEnd = ((min(rightPx, stageRect.right + joistStep) - leftPx) / joistStep).toInt()
            for (j in jStart..jEnd) {
                val jx = (leftPx + j * joistStep).roundToInt().toFloat()
                if (jx + 3f * u <= rightPx) {
                    drawPx(jx, slabTopY, 0, 1, 3, 2, u, palette.tone3)
                    drawPx(jx, slabTopY, 0, 1, 1, 2, u, palette.tone4)
                }
            }
        }
    }

    private fun DrawScope.drawWoodenFloorboards(
        leftPx: Float,
        rightPx: Float,
        stageRect: Rect,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val floorY = camera.floorY
        val spanW = (rightPx - leftPx).coerceAtLeast(0f)
        val apronH = (stageRect.bottom - floorY).coerceAtLeast(0f)
        if (spanW <= 0f || apronH <= 0f) return

        // Base plank surface
        drawRect(palette.tone1, Offset(leftPx, floorY), Size(spanW, apronH))

        // Alternating 3u horizontal plank courses with subtle 25% Bayer wood-grain & staggered joints
        val plankH = (3f * u).coerceAtLeast(2f)
        val rows = (apronH / plankH).toInt() + 1
        val seamColor = palette.tone3.copy(alpha = if (palette.isNight) 0.42f else 0.34f)
        val jointStepPx = 16f * u

        for (r in 0 until rows) {
            val py = (floorY + r * plankH).roundToInt().toFloat()
            if (py >= stageRect.bottom) break
            val bandH = min(plankH, stageRect.bottom - py)
            if (r % 2 == 1) {
                drawBayerDitherRect(
                    left = leftPx,
                    top = py,
                    width = spanW,
                    height = bandH,
                    u = u,
                    color = palette.tone2,
                    level = 1,
                    alpha = if (palette.isNight) 0.45f else 0.55f
                )
            }
            if (r > 0) {
                drawRect(seamColor, Offset(leftPx, py), Size(spanW, max(1f, u * 0.55f)))
            }
            val rowOffset = if (r % 2 == 0) 0f else jointStepPx * 0.5f
            val jStart = ((max(leftPx, stageRect.left - jointStepPx) - leftPx) / jointStepPx).toInt() - 1
            val jEnd = ((min(rightPx, stageRect.right + jointStepPx) - leftPx) / jointStepPx).toInt() + 1
            for (j in jStart..jEnd) {
                val jx = (leftPx + j * jointStepPx + rowOffset).roundToInt().toFloat()
                if (jx > leftPx + u && jx < rightPx - u) {
                    drawRect(seamColor, Offset(jx, py), Size(max(1f, u * 0.65f), bandH))
                }
            }
        }

        // Crisp 1u deep-ink floor horizon line
        drawRect(palette.tone4, Offset(leftPx, floorY), Size(spanW, max(1.5f, u)))
    }

    private fun DrawScope.drawWovenAreaRug(
        leftPx: Float,
        rightPx: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val rugL = leftPx.roundToInt().toFloat()
        val rugW = (rightPx - rugL).roundToInt().toFloat()
        if (rugW < 8f * u) return
        val topY = (camera.floorY - u).roundToInt().toFloat()
        val rugH = (3f * u).roundToInt().toFloat()

        // Base rug body & crisp border
        drawRect(palette.tone1, Offset(rugL, topY), Size(rugW, rugH))
        drawBayerDitherRect(
            left = rugL + u,
            top = topY,
            width = (rugW - 2f * u).coerceAtLeast(0f),
            height = rugH,
            u = u,
            color = palette.tone2,
            level = 2,
            alpha = 0.85f
        )
        drawRect(palette.tone3, Offset(rugL, topY), Size(rugW, max(1f, u * 0.8f)))
        drawRect(palette.tone4, Offset(rugL, topY + rugH - max(1f, u * 0.8f)), Size(rugW, max(1f, u * 0.8f)))

        // Tiny woven diamond accents along center strip
        val stepPx = 6f * u
        val count = ((rugW - 4f * u) / stepPx).toInt().coerceAtLeast(1)
        for (i in 0 until count) {
            val dx = (rugL + 3f * u + i * stepPx).roundToInt().toFloat()
            drawPx(dx, topY, 0, 1, 2, 1, u, palette.tone3)
        }

        // Fringe ticks on left & right ends
        drawPx(rugL, topY, -1, 0, 1, 1, u, palette.tone4)
        drawPx(rugL, topY, -1, 2, 1, 1, u, palette.tone4)
        drawPx(rugL + rugW, topY, 0, 0, 1, 1, u, palette.tone4)
        drawPx(rugL + rugW, topY, 0, 2, 1, 1, u, palette.tone4)
    }

    private fun DrawScope.drawLampGlowCone(
        apexX: Float,
        apexY: Float,
        topHalfW: Float,
        bottomHalfW: Float,
        bottomY: Float,
        u: Float,
        palette: LcdPalette,
        intensity: Float = 1f
    ) {
        if (bottomY <= apexY + 2f || intensity <= 0.01f) return
        val coreAlpha = ((if (palette.isNight) 0.24f else 0.11f) * intensity).coerceIn(0f, 0.36f)
        val haloAlpha = ((if (palette.isNight) 0.13f else 0.06f) * intensity).coerceIn(0f, 0.22f)

        // Subtle stepped horizontal Bayer-dithered cone strips (zero jaggedness, authentic retro LCD glow)
        val totalH = bottomY - apexY
        val bands = (totalH / (2f * u)).toInt().coerceIn(3, 28)
        val bandH = totalH / bands
        for (b in 0 until bands) {
            val t = (b + 0.5f) / bands
            val y = (apexY + b * bandH).roundToInt().toFloat()
            val halfW = topHalfW + (bottomHalfW - topHalfW) * t
            val falloff = 1f - t * 0.72f
            // Outer 25% Bayer halo
            drawBayerDitherRect(
                left = (apexX - halfW).roundToInt().toFloat(),
                top = y,
                width = (halfW * 2f).roundToInt().toFloat(),
                height = bandH + 0.5f,
                u = u,
                color = palette.lampGlow,
                level = 1,
                alpha = haloAlpha * falloff
            )
            // Inner 50% Bayer core
            val coreHalfW = halfW * 0.58f
            drawBayerDitherRect(
                left = (apexX - coreHalfW).roundToInt().toFloat(),
                top = y,
                width = (coreHalfW * 2f).roundToInt().toFloat(),
                height = bandH + 0.5f,
                u = u,
                color = palette.lampGlow,
                level = 2,
                alpha = coreAlpha * falloff
            )
        }
    }

    // -------------------------------------------------------------------------
    // Wall-Mounted Clock Downward Night Glow (Unified LCD Mode)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawClockDownwardNightGlow(
        stageRect: Rect,
        clockBoardRect: Rect?,
        camera: DioramaCamera,
        palette: LcdPalette,
        backlightBoost: Float
    ) {
        val boardL = clockBoardRect?.left ?: (stageRect.left + stageRect.width * 0.055f)
        val boardR = clockBoardRect?.right ?: (stageRect.right - stageRect.width * 0.055f)
        val boardW = (boardR - boardL).coerceAtLeast(20f)
        val glowLeft = (boardL - stageRect.width * 0.03f).coerceAtLeast(stageRect.left)
        val glowRight = (boardR + stageRect.width * 0.03f).coerceAtMost(stageRect.right)
        val boost = 1f + backlightBoost.coerceIn(0f, 1f) * 0.45f
        val coneBottom = (camera.floorY + camera.u * 2f).coerceAtMost(stageRect.bottom)

        val conePath = Path().apply {
            moveTo(boardL + boardW * 0.03f, stageRect.top)
            lineTo(boardR - boardW * 0.03f, stageRect.top)
            lineTo(glowRight, coneBottom)
            lineTo(glowLeft, coneBottom)
            close()
        }

        val topAlpha = (palette.ambientGlow.alpha * 0.34f * boost).coerceIn(0f, 0.28f)
        val midAlpha = (palette.ambientGlow.alpha * 0.13f * boost).coerceIn(0f, 0.13f)
        drawPath(
            path = conePath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    palette.ambientGlow.copy(alpha = topAlpha),
                    palette.ambientGlow.copy(alpha = midAlpha),
                    Color.Transparent
                ),
                startY = stageRect.top,
                endY = coneBottom
            )
        )

        // Retro 2-step Bayer dithered glow band directly beneath the wall clock edge
        val glowH = (camera.floorY - stageRect.top).coerceAtLeast(10f)
        drawBayerDitherRect(
            left = boardL + boardW * 0.05f,
            top = stageRect.top,
            width = boardW * 0.90f,
            height = glowH * 0.18f,
            u = camera.u,
            color = palette.ambientGlow,
            level = 2,
            alpha = (0.16f * boost).coerceIn(0f, 0.24f)
        )
        drawBayerDitherRect(
            left = boardL + boardW * 0.03f,
            top = stageRect.top + glowH * 0.18f,
            width = boardW * 0.94f,
            height = glowH * 0.22f,
            u = camera.u,
            color = palette.ambientGlow,
            level = 1,
            alpha = (0.11f * boost).coerceIn(0f, 0.18f)
        )
    }

    // -------------------------------------------------------------------------
    // Split-View Exterior Architectural Cutaway Above Ceiling (62u..stageRect.top)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawExteriorSkyBackdrop(
        stageRect: Rect,
        skyBottomY: Float,
        u: Float,
        weather: WeatherState,
        palette: LcdPalette,
        animTimeSec: Float
    ) {
        val skyH = (skyBottomY - stageRect.top).coerceAtLeast(0f)
        if (skyH <= 2f) return

        val showNightSky = !weather.isDaylight || palette.isNight
        val dayPaletteNightSky = showNightSky && !palette.isNight
        val skyFill = when {
            dayPaletteNightSky -> palette.tone3
            showNightSky -> palette.tone0
            weather.weatherCondition == WeatherCondition.OVERCAST ||
                weather.weatherCondition == WeatherCondition.RAIN ||
                weather.weatherCondition == WeatherCondition.THUNDERSTORM -> palette.tone1
            else -> palette.tone0
        }
        drawRect(skyFill, Offset(stageRect.left, stageRect.top), Size(stageRect.width, skyH))

        // Subtle atmospheric horizon band near roof line
        val hazeH = min(skyH * 0.35f, 16f * u)
        val hazeColor = when {
            dayPaletteNightSky -> palette.tone4
            showNightSky -> palette.tone1
            else -> palette.tone2
        }
        val hazeAlpha = when {
            dayPaletteNightSky -> 0.32f
            showNightSky -> 0.55f
            else -> 0.25f
        }
        drawBayerDitherRect(
            left = stageRect.left,
            top = skyBottomY - hazeH,
            width = stageRect.width,
            height = hazeH,
            u = u,
            color = hazeColor,
            level = 1,
            alpha = hazeAlpha
        )

        // Thunderstorm lightning flash
        val lightningCycle = (animTimeSec % 4.6f)
        val isFlash = weather.weatherCondition == WeatherCondition.THUNDERSTORM &&
            (lightningCycle in 1.20f..1.30f || lightningCycle in 1.37f..1.44f)
        if (isFlash) {
            drawRect(
                color = palette.lampGlow.copy(alpha = 0.24f),
                topLeft = Offset(stageRect.left, stageRect.top),
                size = Size(stageRect.width, skyH)
            )
        }

        // Pixel-art Sun or Crescent Moon + Twinkling Stars (zero vector primitives!)
        val celestialX = (stageRect.right - max(14f * u, stageRect.width * 0.18f)).roundToInt().toFloat()
        val celestialY = (stageRect.top + min(skyH * 0.20f, 10f * u)).roundToInt().toFloat()
        if (!showNightSky) {
            if (weather.weatherCondition == WeatherCondition.CLEAR ||
                weather.weatherCondition == WeatherCondition.PARTLY_CLOUDY
            ) {
                val sunBmp = arrayOf(
                    "....3....",
                    ".2.343.2.",
                    "..34143..",
                    ".3410143.",
                    "341000143",
                    ".3410143.",
                    "..34143..",
                    ".2.343.2.",
                    "....3...."
                )
                drawToneBitmap(celestialX, celestialY, sunBmp, u, palette)
                if (sin(animTimeSec * 2.2f) > 0f) {
                    drawPx(celestialX, celestialY, 4, -2, 1, 1, u, palette.tone3)
                    drawPx(celestialX, celestialY, 4, 10, 1, 1, u, palette.tone3)
                    drawPx(celestialX, celestialY, -2, 4, 1, 1, u, palette.tone3)
                    drawPx(celestialX, celestialY, 10, 4, 1, 1, u, palette.tone3)
                }
            }
        } else {
            if (weather.weatherCondition == WeatherCondition.CLEAR ||
                weather.weatherCondition == WeatherCondition.PARTLY_CLOUDY
            ) {
                val moonBmp = if (dayPaletteNightSky) {
                    // Bright paper crescent moon on dark tone3 Day-LCD night sky (matches drawWeatherWindow!)
                    arrayOf(
                        "..100..",
                        ".100...",
                        "100....",
                        "100....",
                        "100....",
                        ".100...",
                        "..100.."
                    )
                } else {
                    arrayOf(
                        "..344..",
                        ".34g...",
                        "34g....",
                        "34g....",
                        "34g....",
                        ".34g...",
                        "..344.."
                    )
                }
                drawToneBitmap(celestialX, celestialY, moonBmp, u, palette)
            }
            if (weather.weatherCondition != WeatherCondition.OVERCAST &&
                weather.weatherCondition != WeatherCondition.THUNDERSTORM
            ) {
                val brightStar = if (dayPaletteNightSky) palette.tone0 else palette.tone4
                val dimStar = if (dayPaletteNightSky) palette.tone1 else palette.tone3
                val crossStar = if (dayPaletteNightSky) palette.tone2 else palette.tone2
                for (s in 0..10) {
                    val sx = (stageRect.left + stageRect.width * ((s * 0.091f + 0.05f) % 0.90f)).roundToInt().toFloat()
                    val sy = (stageRect.top + skyH * (0.08f + ((s * 29) % 7) * 0.085f)).roundToInt().toFloat()
                    val twinkle = sin(animTimeSec * 2.4f + s * 1.9f)
                    if (twinkle > -0.25f) {
                        val c = if (twinkle > 0.55f) brightStar else dimStar
                        drawPx(sx, sy, 0, 0, 1, 1, u, c)
                        if (twinkle > 0.78f && s % 3 == 0) {
                            drawPx(sx, sy, -1, 0, 3, 1, u, crossStar)
                            drawPx(sx, sy, 0, -1, 1, 3, u, crossStar)
                        }
                    }
                }
            }
        }

        // Sculpted multi-tone drifting clouds (polarity-aware for Day LCD, Day-at-Night & Night Glow!)
        if (weather.weatherCondition != WeatherCondition.CLEAR) {
            val isStorm = weather.weatherCondition == WeatherCondition.OVERCAST ||
                weather.weatherCondition == WeatherCondition.THUNDERSTORM
            val activeCloudBmp = when {
                palette.isNight && isStorm -> arrayOf(
                    "....2222......",
                    "..22333322....",
                    ".23332233322..",
                    "1222222222221.",
                    "1111111111111.",
                    ".00000000000.."
                )
                palette.isNight -> arrayOf(
                    "....3333......",
                    "..33444433....",
                    ".34443344433..",
                    "2333333333332.",
                    "1222222222221.",
                    ".11111111111.."
                )
                dayPaletteNightSky -> arrayOf(
                    "....1111......",
                    "..11000011....",
                    ".10001100011..",
                    "2222222222222.",
                    "4222222222224.",
                    ".44444444444.."
                )
                isStorm -> arrayOf(
                    "....2222......",
                    "..22111122....",
                    ".21112211122..",
                    "3222222222223.",
                    "4333333333334.",
                    ".44444444444.."
                )
                else -> arrayOf(
                    "....1111......",
                    "..11000011....",
                    ".10001100011..",
                    "2111111111112.",
                    "3222222222223.",
                    ".33333333333.."
                )
            }
            val cloudCount = if (isStorm) 4 else 2
            val span = stageRect.width + 20f * u
            for (c in 0 until cloudCount) {
                val speed = (1.4f + c * 0.45f) * u
                val raw = (c * span / cloudCount + animTimeSec * speed)
                val cx = (stageRect.left - 14f * u + ((raw % span) + span) % span).roundToInt().toFloat()
                val cy = (stageRect.top + min(skyH * (0.14f + (c % 2) * 0.22f), 22f * u)).roundToInt().toFloat()
                drawToneBitmap(cx, cy, activeCloudBmp, u, palette, alpha = 0.88f)
            }
        }

        // Exterior Rain / Thunderstorm / Snow streaks
        if (weather.weatherCondition == WeatherCondition.RAIN ||
            weather.weatherCondition == WeatherCondition.THUNDERSTORM
        ) {
            val drops = if (weather.weatherCondition == WeatherCondition.THUNDERSTORM) 18 else 12
            val speed = if (weather.weatherCondition == WeatherCondition.THUNDERSTORM) 2.2f else 1.5f
            val dropTop = if (dayPaletteNightSky) palette.tone1 else palette.tone3
            val dropBot = if (dayPaletteNightSky) palette.tone0.copy(alpha = 0.78f) else palette.tone4.copy(alpha = 0.7f)
            for (d in 0 until drops) {
                val p = (animTimeSec * speed + d * 0.19f) % 1f
                val rx = (stageRect.left + ((d * 47f * u - p * 12f * u) % stageRect.width + stageRect.width) % stageRect.width).roundToInt().toFloat()
                val ry = (stageRect.top + p * skyH).roundToInt().toFloat()
                drawPx(rx, ry, 0, 0, 1, 2, u, dropTop)
                drawPx(rx, ry, -1, 2, 1, 2, u, dropBot)
            }
            if (isFlash) {
                val lx = (stageRect.left + stageRect.width * 0.42f).roundToInt().toFloat()
                val ly = (stageRect.top + skyH * 0.25f).roundToInt().toFloat()
                drawPx(lx, ly, 0, 0, 1, 3, u, palette.lampGlow)
                drawPx(lx, ly, -1, 3, 2, 1, u, palette.lampGlow)
                drawPx(lx, ly, 0, 4, 1, 3, u, palette.lampGlow)
                drawPx(lx, ly, -1, 7, 1, 3, u, palette.lampGlow)
            }
        } else if (weather.weatherCondition == WeatherCondition.SNOW) {
            val flakeA = if (dayPaletteNightSky) palette.tone0 else palette.tone4
            val flakeB = if (dayPaletteNightSky) palette.tone1 else palette.tone3
            for (s in 0 until 14) {
                val p = (animTimeSec * 0.35f + s * 0.23f) % 1f
                val sway = sin(animTimeSec * 2.0f + s * 1.4f) * 2.5f * u
                val sx = (stageRect.left + ((s * 39f * u + sway) % stageRect.width + stageRect.width) % stageRect.width).roundToInt().toFloat()
                val sy = (stageRect.top + p * skyH).roundToInt().toFloat()
                drawPx(sx, sy, 0, 0, 1, 1, u, if (s % 2 == 0) flakeA else flakeB)
            }
        }
    }

    private fun DrawScope.drawHomeExteriorCutaway(
        stageRect: Rect,
        camera: DioramaCamera,
        weather: WeatherState,
        palette: LcdPalette,
        isAwake: Boolean,
        isCooking: Boolean,
        animTimeSec: Float
    ) {
        val u = camera.u
        val slabTopY = camera.slabTopY
        if (stageRect.top >= slabTopY - 2f * u) return

        // 1) Live weather sky extending cleanly down to ceilingY (sealing the 58u..62u outdoor porch band!)
        drawExteriorSkyBackdrop(stageRect, camera.ceilingY, u, weather, palette, animTimeSec)

        // 2) Distant treeline silhouette behind porch / house ends (62u..72u)
        val treeColor = palette.tone2.copy(alpha = 0.65f)
        val treeShadow = palette.tone3.copy(alpha = 0.45f)
        val porchWallX = camera.xAt(0.212f)
        for (i in 0..4) {
            val tx = (camera.worldLeftPx + i * 11f * u).roundToInt().toFloat()
            if (tx < porchWallX) {
                val th = 6 + (i % 3) * 2
                drawPx(tx, slabTopY, 1, -th, 6, th, u, treeColor)
                drawPx(tx, slabTopY, 2, -th - 2, 4, 2, u, treeColor)
                drawPx(tx, slabTopY, 0, -th + 2, 8, th - 2, u, treeShadow)
            }
        }

        // 3) Brick Chimney (above kitchenette ~0.384f, rising 62u..94u) + rising smoke puffs when awake
        val chimneyX = (camera.xAt(0.384f) - 4f * u).roundToInt().toFloat()
        val chimneyH = 30
        drawBox(chimneyX, slabTopY, 0, -chimneyH, 8, chimneyH, u, fill = palette.tone2, stroke = palette.tone4)
        // Running-bond brick courses
        for (row in 1 until chimneyH step 2) {
            drawPx(chimneyX, slabTopY, 1, -row, 6, 1, u, palette.tone3.copy(alpha = 0.55f))
            val bx = if ((row / 2) % 2 == 0) 3 else 5
            drawPx(chimneyX, slabTopY, bx, -row - 1, 1, 1, u, palette.tone3)
        }
        // Flared chimney cap
        drawBox(chimneyX, slabTopY, -1, -chimneyH - 2, 10, 3, u, fill = palette.tone3, stroke = palette.tone4)

        if (isAwake) {
            val puffCount = if (isCooking) 4 else 3
            for (p in 0 until puffCount) {
                val cycle = (animTimeSec * 0.42f + p * (1f / puffCount)) % 1f
                val riseU = (cycle * 16f).roundToInt()
                val driftU = (sin(cycle * 5.2f + p) * 2.2f + cycle * 4.5f).roundToInt()
                val puffW = 2 + (cycle * 3f).roundToInt()
                val puffH = 2 + (cycle * 2f).roundToInt()
                val pAlpha = (1f - cycle) * (if (isCooking) 0.72f else 0.48f)
                drawPx(
                    chimneyX,
                    slabTopY,
                    3 + driftU,
                    -chimneyH - 4 - riseU,
                    puffW,
                    puffH,
                    u,
                    palette.tone2.copy(alpha = pAlpha)
                )
            }
        }

        // 4) Pitched Shingled Gable Roof over indoor apartment (0.19f .. 1.00f, 62u..88u)
        val roofLeftPx = (camera.xAt(0.195f)).roundToInt().toFloat()
        val roofRightPx = (camera.worldLeftPx + camera.worldWidthPx + 4f * u).roundToInt().toFloat()
        val roofWUnits = ((roofRightPx - roofLeftPx) / u).roundToInt().coerceAtLeast(24)
        val roofRiseU = 26 // rises cleanly from 62u up to 88u!

        for (row in 0 until roofRiseU) {
            val inset = (row * 1.15f).roundToInt().coerceAtMost(roofWUnits / 2 - 4)
            val span = (roofWUnits - inset * 2).coerceAtLeast(8)
            val fillTone = when {
                row >= roofRiseU - 2 -> palette.tone4
                row % 3 == 0 -> palette.tone3
                else -> palette.tone2
            }
            drawPx(roofLeftPx, slabTopY, inset, -row - 1, span, 1, u, fillTone)
            // Crisp sloped roof eaves edge
            drawPx(roofLeftPx, slabTopY, inset, -row - 1, 2, 1, u, palette.tone4)
            drawPx(roofLeftPx, slabTopY, inset + span - 2, -row - 1, 2, 1, u, palette.tone4)
            // Shingle scallop ticks on alternating courses
            if (row % 3 == 1 && row < roofRiseU - 2) {
                val stagger = (row / 3 % 2) * 3
                var c = inset + 3 + stagger
                while (c < inset + span - 3) {
                    drawPx(roofLeftPx, slabTopY, c, -row - 1, 1, 1, u, palette.tone4.copy(alpha = 0.65f))
                    c += 6
                }
            }
        }
        // Decorative eaves fascia board right above ceiling slab
        drawPx(roofLeftPx, slabTopY, -2, -2, roofWUnits + 4, 2, u, palette.tone3)
        drawPx(roofLeftPx, slabTopY, -2, -1, roofWUnits + 4, 1, u, palette.tone4)

        // 5) Round Attic Gable Window centered over living zone (~0.56f)
        val atticCenterX = (camera.xAt(0.56f) - 5f * u).roundToInt().toFloat()
        val atticY = (slabTopY - 17f * u).roundToInt().toFloat()
        val atticWin = if (isAwake && palette.isNight) {
            arrayOf(
                "...4444...",
                "..422224..",
                ".42gg4g24.",
                "42ggg4gg24",
                "4244444424",
                "42ggg4gg24",
                ".42gg4g24.",
                "..422224..",
                "...4444..."
            )
        } else {
            arrayOf(
                "...4444...",
                "..422224..",
                ".42014124.",
                "4201141124",
                "4244444424",
                "4211141124",
                ".42114124.",
                "..422224..",
                "...4444..."
            )
        }
        drawToneBitmap(atticCenterX, atticY, atticWin, u, palette)
    }

    private fun DrawScope.drawOfficeExteriorCutaway(
        stageRect: Rect,
        camera: DioramaCamera,
        weather: WeatherState,
        palette: LcdPalette,
        animTimeSec: Float
    ) {
        val u = camera.u
        val slabTopY = camera.slabTopY
        if (stageRect.top >= slabTopY - 2f * u) return

        val showNightLights = !weather.isDaylight || palette.isNight

        // 1) Live weather sky above ceiling slab
        drawExteriorSkyBackdrop(stageRect, slabTopY, u, weather, palette, animTimeSec)

        // 2) Distant Monochrome City Skyline Silhouette (62u..88u)
        val bSpan = 16
        val heights = intArrayOf(15, 22, 12, 26, 18, 11, 24, 16, 20, 13, 25, 17, 14, 21, 16, 19)
        val totalCols = ((camera.worldWidthPx / u) / bSpan).toInt() + 2
        for (i in 0 until totalCols) {
            val bx = (camera.worldLeftPx + i * bSpan * u).roundToInt().toFloat()
            val bh = heights[i % heights.size]
            val bw = bSpan - 2
            drawPx(bx, slabTopY, 0, -bh, bw, bh, u, palette.tone2.copy(alpha = 0.62f))
            drawPx(bx, slabTopY, 0, -bh, bw, 1, u, palette.tone3.copy(alpha = 0.55f))
            // Rooftop spire on tall towers
            if (bh >= 24) {
                drawPx(bx, slabTopY, bw / 2, -bh - 4, 1, 4, u, palette.tone3.copy(alpha = 0.65f))
            }
            // Tiny lit office windows at dusk/night
            if (showNightLights) {
                var wy = 3
                while (wy < bh - 3) {
                    if ((i + wy) % 2 == 0) {
                        drawPx(bx, slabTopY, 2, -bh + wy, 2, 1, u, palette.tone3.copy(alpha = 0.72f))
                    }
                    if ((i + wy) % 3 != 0) {
                        drawPx(bx, slabTopY, bw - 4, -bh + wy, 2, 1, u, palette.lampGlow.copy(alpha = 0.55f))
                    }
                    wy += 3
                }
            }
        }
        // Subtle 25% Bayer mist softening the city base
        drawBayerDitherRect(
            left = stageRect.left,
            top = slabTopY - 9f * u,
            width = stageRect.width,
            height = 5f * u,
            u = u,
            color = palette.tone1,
            level = 1,
            alpha = 0.55f
        )

        // 3) Studio Rooftop Parapet Wall (62u..67u)
        val paraL = camera.worldLeftPx
        val paraW = camera.worldWidthPx
        drawRect(palette.tone2, Offset(paraL, slabTopY - 4f * u), Size(paraW, 4f * u))
        drawRect(palette.tone4, Offset(paraL, slabTopY - 5f * u), Size(paraW, u))
        drawRect(palette.tone3, Offset(paraL, slabTopY - 4f * u), Size(paraW, u))
        // Parapet recessed concrete panels every 18u
        val pStep = 18f * u
        val pCount = (paraW / pStep).toInt() + 1
        for (i in 0..pCount) {
            val px = (paraL + i * pStep).roundToInt().toFloat()
            drawBox(px, slabTopY, 2, -3, 14, 2, u, fill = palette.tone1.copy(alpha = 0.45f), stroke = palette.tone3)
        }

        val roofDeckY = (slabTopY - 5f * u).roundToInt().toFloat()

        // 4) Angled Glass Studio Skylight (above center window 0.48f..0.68f, 67u..75u)
        val skyWinL = camera.xAt(0.49f)
        val skyWinW = 44
        for (row in 0 until 8) {
            val inset = row
            val span = (skyWinW - inset * 2).coerceAtLeast(10)
            drawPx(skyWinL, roofDeckY, inset, -row - 1, span, 1, u, if (showNightLights) palette.tone2 else palette.tone0)
            drawPx(skyWinL, roofDeckY, inset, -row - 1, 1, 1, u, palette.tone4)
            drawPx(skyWinL, roofDeckY, inset + span - 1, -row - 1, 1, 1, u, palette.tone4)
        }
        drawPx(skyWinL, roofDeckY, 8, -8, skyWinW - 16, 1, u, palette.tone4)
        // Skylight iron mullions & diagonal glass sheen
        for (m in listOf(14, 22, 30)) {
            drawPx(skyWinL, roofDeckY, m, -7, 1, 7, u, palette.tone4)
        }
        drawPx(skyWinL, roofDeckY, 10, -5, 2, 1, u, palette.tone1)
        drawPx(skyWinL, roofDeckY, 11, -4, 2, 1, u, palette.tone1)
        drawPx(skyWinL, roofDeckY, 25, -6, 2, 1, u, if (showNightLights) palette.lampGlow.copy(alpha = 0.55f) else palette.tone1)

        // 5) Compact Rooftop AC Unit (left ~0.22f, 67u..73u)
        val acX = (camera.xAt(0.22f) - 7f * u).roundToInt().toFloat()
        drawBox(acX, roofDeckY, 0, -6, 14, 6, u, fill = palette.tone2, stroke = palette.tone4)
        drawBox(acX, roofDeckY, 2, -5, 5, 4, u, fill = palette.tone3, stroke = palette.tone4)
        // Spinning fan cross inside AC grille
        val fanTick = ((animTimeSec * 8f).toInt() % 2 == 0)
        drawPx(acX, roofDeckY, 4, -4, 1, 2, u, if (fanTick) palette.tone1 else palette.tone4)
        drawPx(acX, roofDeckY, 3, -3, 3, 1, u, if (fanTick) palette.tone4 else palette.tone1)
        // Louvered exhaust slats
        drawPx(acX, roofDeckY, 9, -4, 3, 1, u, palette.tone4)
        drawPx(acX, roofDeckY, 9, -2, 3, 1, u, palette.tone4)

        // 6) Rooftop Planter Box & Shrubs (right ~0.78f, 67u..75u)
        val planX = (camera.xAt(0.78f) - 7f * u).roundToInt().toFloat()
        drawBox(planX, roofDeckY, 0, -4, 14, 4, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(planX, roofDeckY, 1, -3, 12, 1, u, palette.tone2)
        val shrubBmp = arrayOf(
            "..124..124..",
            ".1223412234.",
            "123334233342",
            "433434334344"
        )
        drawToneBitmap(planX + u, roofDeckY - 8f * u, shrubBmp, u, palette)
    }

    // -------------------------------------------------------------------------
    // SCENE 1: COZY OFFICE INTERIOR (WORKING & SCHEDULED_BREAK)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawOfficeScene(
        stageRect: Rect,
        camera: DioramaCamera,
        roomPalette: LcdPalette,
        buddyPalette: LcdPalette,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        isUnifiedMode: Boolean,
        backlightBoost: Float,
        animTimeSec: Float
    ) {
        val u = camera.u
        val floorY = camera.floorY
        val worldL = camera.worldLeftPx
        val worldR = worldL + camera.worldWidthPx
        val officeExteriorWallX = camera.xAt(0.872f)
        val outdoorLeftX = (officeExteriorWallX + 2f * u).roundToInt().toFloat()
        val bgPalette = roomPalette.decorPalette()

        // 0) Exterior Architectural Cutaway in Adaptive Split View (above 62u slab)
        if (!isUnifiedMode) {
            drawOfficeExteriorCutaway(stageRect, camera, weather, bgPalette, animTimeSec)
        }

        // 1) Room Walls, Beadboard Wainscoting, Ceiling Slab, Floorboards & Compact Outdoor Office Curb Apron
        drawInteriorBackdrop(worldL, officeExteriorWallX, stageRect, camera, bgPalette, isUnifiedMode)
        drawWoodenFloorboards(worldL, officeExteriorWallX, stageRect, camera, bgPalette)
        drawOfficeOutdoorCurbApron(outdoorLeftX, worldR, stageRect, camera, bgPalette, isUnifiedMode)
        drawOfficeExteriorDividerWall(officeExteriorWallX, camera, bgPalette, isUnifiedMode)

        val chairX = camera.xAt(0.345f)
        val deskLeftX = (chairX + 5f * u).roundToInt().toFloat()
        val deskCenterX = (deskLeftX + 14f * u).roundToInt().toFloat()
        drawWovenAreaRug(
            leftPx = chairX - 10f * u,
            rightPx = deskLeftX + 31f * u,
            camera = camera,
            palette = bgPalette
        )

        // 2) Wall Decor, Corkboard, Shelves, Eye-Level Window & Exit Door
        // Left Framed Wall Art (0.055f, 24u..36u)
        drawOfficeWallArt(camera.xAt(0.055f), camera, bgPalette)

        // Coffee Bar Upper Wall Shelf (29u..38u) & Mug Rail (25u..29u)
        // Anchored 17u left of COFFEE_X (0.215f -> ~0.146f at 248u) so Buddy always stands cleanly beside the spout!
        val coffeeBarX = (camera.xAt(0.215f) - 17f * u).roundToInt().toFloat()
        drawOfficeCoffeeWallShelf(coffeeBarX, camera, bgPalette)

        // Corkboard above Work Desk (27u..38u)
        drawOfficeCorkboard(deskCenterX, camera, bgPalette)

        // Eye-Level Framed Office Window (0.585f, 16u..38u) with open stretch floor underneath!
        val winCenterX = camera.xAt(0.585f)
        drawWeatherWindow(
            left = (winCenterX - 18f * u).roundToInt().toFloat(),
            top = camera.yUp(38f),
            width = (36f * u).roundToInt().toFloat(),
            height = (22f * u).roundToInt().toFloat(),
            u = u,
            weather = weather,
            animTimeSec = animTimeSec,
            palette = bgPalette,
            drawCurtains = true,
            drawSillPlant = true
        )

        // Break Area Anchors (locked in u relative to BREAK_TABLE_X = 0.765f!)
        val rightBreakChairX = camera.xAt(0.765f)
        val bistroTableX = (rightBreakChairX - 11f * u).roundToInt().toFloat()
        val leftBreakChairX = (bistroTableX - 11f * u).roundToInt().toFloat()

        // Floating Wooden Bookshelf + Hanging Ivy above Break Table (30u..40u)
        drawOfficeBookshelfWithIvy(bistroTableX, camera, bgPalette)

        // Paneled Office Exit Door (0.830f, 0u..36u + EXIT plaque 37u..42u, swings open on entry/exit!)
        val officeDoorOpen = buddyState.activity == BuddyActivity.ENTERING_OFFICE_DOOR ||
            buddyState.activity == BuddyActivity.LEAVING_OFFICE_TO_BIKE
        drawOfficeExitDoor(camera.xAt(0.830f), camera, bgPalette, doorOpen = officeDoorOpen)

        // 3) Back Furniture Layer (drawn BEHIND Buddy in receded bgPalette!)
        val isBrewing = buddyState.activity == BuddyActivity.BREWING_COFFEE && !buddyState.isMoving
        drawOfficeCoffeeBarCabinet(coffeeBarX, camera, bgPalette, roomPalette, isBrewing, animTimeSec)

        val isTyping = buddyState.activity == BuddyActivity.TYPING_AT_DESK && !buddyState.isMoving
        drawOfficeWorkDeskBack(deskLeftX, camera, bgPalette, roomPalette, isTyping, animTimeSec)
        drawOfficeWorkChairBack(chairX, camera, bgPalette)

        // Floor Monstera Plant (0.505f, guaranteed clear of desk right edge)
        val monsteraX = max(camera.xAt(0.505f), deskLeftX + 33f * u).roundToInt().toFloat()
        drawFloorMonsteraPlant(monsteraX, camera, bgPalette, rustleShiftU = 0)

        // Break Bistro Table & Cushioned Chairs (Back layer)
        val hasLunch = buddyState.activity == BuddyActivity.BREAK_EATING_LUNCH
        drawOfficeBreakChairsAndTableBack(
            leftChairX = leftBreakChairX,
            tableX = bistroTableX,
            rightChairX = rightBreakChairX,
            camera = camera,
            palette = bgPalette,
            hasLunch = hasLunch
        )

        // 4) Office Curb Honda ADV 160 & Autonomous Buddy Character (full peak-contrast palette!)
        val isArrivingPark = buddyState.activity == BuddyActivity.ARRIVING_OFFICE_PARK
        val isMountingOffice = buddyState.activity == BuddyActivity.MOUNTING_ADV160_OFFICE
        val parkedOfficeBikeX = camera.xAt(0.945f)

        when {
            isArrivingPark -> {
                val rollP = (buddyState.activityProgress / 0.55f).coerceIn(0f, 1f)
                val easedRoll = 1f - (1f - rollP) * (1f - rollP)
                val bikeX = camera.xAt(1.07f - easedRoll * 0.125f)
                val stopped = rollP >= 0.95f
                val stillOnBike = buddyState.activityProgress < 0.60f
                drawHondaAdv160(
                    centerX = bikeX,
                    groundY = floorY,
                    u = u,
                    facingRight = false,
                    wheelSpinRad = if (stopped) 0f else rollP * 14f,
                    suspensionBobU = if (stopped) 0f else sin(animTimeSec * 14f) * 0.35f,
                    withRider = stillOnBike,
                    kickstandDown = stopped,
                    headlightOn = !stopped,
                    animTimeSec = animTimeSec,
                    palette = buddyPalette
                )
                if (!stillOnBike) {
                    drawBuddySprite(
                        footX = camera.xAt(buddyState.normalizedX.coerceIn(0.05f, 0.96f)),
                        floorY = floorY,
                        u = u,
                        state = buddyState,
                        palette = buddyPalette
                    )
                }
            }

            isMountingOffice -> {
                val mounted = buddyState.activityProgress >= 0.45f
                val rollOutP = ((buddyState.activityProgress - 0.65f) / 0.35f).coerceIn(0f, 1f)
                val easedOut = rollOutP * rollOutP
                val bikeX = camera.xAt(0.945f + easedOut * 0.18f)
                drawHondaAdv160(
                    centerX = bikeX,
                    groundY = floorY,
                    u = u,
                    facingRight = mounted,
                    wheelSpinRad = rollOutP * 16f,
                    suspensionBobU = when {
                        rollOutP > 0.01f -> sin(animTimeSec * 16f) * 0.38f
                        mounted -> sin(animTimeSec * 10f) * 0.12f
                        else -> 0f
                    },
                    withRider = mounted,
                    kickstandDown = !mounted,
                    headlightOn = mounted,
                    animTimeSec = animTimeSec,
                    palette = buddyPalette
                )
                if (!mounted) {
                    drawBuddySprite(
                        footX = camera.xAt(buddyState.normalizedX.coerceIn(0.05f, 0.96f)),
                        floorY = floorY,
                        u = u,
                        state = buddyState,
                        palette = buddyPalette
                    )
                }
            }

            else -> {
                // ADV 160 visibly parked outside the office exit door throughout the workday!
                drawHondaAdv160(
                    centerX = parkedOfficeBikeX,
                    groundY = floorY,
                    u = u,
                    facingRight = false,
                    wheelSpinRad = 0f,
                    suspensionBobU = 0f,
                    withRider = false,
                    kickstandDown = true,
                    headlightOn = false,
                    animTimeSec = animTimeSec,
                    palette = buddyPalette
                )
                val buddyX = camera.xAt(buddyState.normalizedX.coerceIn(0.05f, 0.96f))
                drawBuddySprite(
                    footX = buddyX,
                    floorY = floorY,
                    u = u,
                    state = buddyState,
                    palette = buddyPalette
                )
            }
        }

        // 5) Foreground Overlap Layer (Chair near armrest & desk front lip IN FRONT of seated Buddy!)
        if (isTyping) {
            drawOfficeWorkChairForegroundArm(chairX, camera, bgPalette)
            drawOfficeWorkDeskForeground(deskLeftX, camera, bgPalette, isTyping = true)
        }
        val seatedAtBreak = !buddyState.isMoving && (
            buddyState.activity == BuddyActivity.BREAK_EATING_LUNCH ||
                buddyState.activity == BuddyActivity.BREAK_READING ||
                (buddyState.phase == DailyPhase.SCHEDULED_BREAK &&
                    buddyState.activity == BuddyActivity.SIPPING_COFFEE)
            )
        if (seatedAtBreak) {
            drawOfficeBreakChairForegroundArm(rightBreakChairX, camera, bgPalette)
        }

        // 6) Hanging Pendant Lamps (47u..58u) & Emissive Bayer-Dithered Lamp Cones (full contrast glow!)
        val lampIntensity = 1f + backlightBoost.coerceIn(0f, 1f) * 0.35f
        val pendantCeilY = if (isUnifiedMode) stageRect.top.roundToInt().toFloat() else camera.roomTopY
        drawHangingPendantLamp(coffeeBarX, pendantCeilY, camera, bgPalette, roomPalette, isOn = true, intensity = lampIntensity)
        drawHangingPendantLamp(bistroTableX, pendantCeilY, camera, bgPalette, roomPalette, isOn = true, intensity = lampIntensity)
        // Banker desk lamp angled light pool onto keyboard & desk mug
        drawLampGlowCone(
            apexX = (deskLeftX + 21f * u).roundToInt().toFloat(),
            apexY = camera.yUp(23f),
            topHalfW = 2f * u,
            bottomHalfW = 11f * u,
            bottomY = camera.yUp(13f),
            u = u,
            palette = roomPalette,
            intensity = if (isTyping) lampIntensity * 1.15f else lampIntensity * 0.85f
        )
    }

    private fun DrawScope.drawOfficeWallArt(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (centerX - 7f * u).roundToInt().toFloat()
        val oy = camera.yUp(36f)
        // Outer wooden frame (14w x 12h)
        drawBox(ox, oy, 0, 0, 14, 12, u, fill = palette.tone0, stroke = palette.tone4)
        drawBox(ox, oy, 1, 1, 12, 10, u, fill = palette.tone1, stroke = palette.tone2)
        // Minimalist mountain & sun monochrome print
        val artBmp = arrayOf(
            ".......22.",
            "......202.",
            ".......22.",
            "...3......",
            "..323..3..",
            ".32223323.",
            "3222222223",
            "4333333334"
        )
        drawToneBitmap(ox + 2f * u, oy + 2f * u, artBmp, u, palette)
    }

    private fun DrawScope.drawOfficeCoffeeWallShelf(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (centerX - 11f * u).roundToInt().toFloat()

        // Upper wooden shelf (29u..38u)
        val shelfY = camera.yUp(31f)
        drawPx(ox, shelfY, 0, 0, 22, 1, u, rimHi(palette))
        drawPx(ox, shelfY, 0, 1, 22, 1, u, palette.tone3)
        drawPx(ox, shelfY, 0, 2, 22, 1, u, palette.tone4)
        // Shelf brackets
        drawPx(ox, shelfY, 3, 3, 2, 2, u, palette.tone4)
        drawPx(ox, shelfY, 17, 3, 2, 2, u, palette.tone4)
        // Coffee tins & jars on shelf (31u..37u)
        drawBox(ox, shelfY, 2, -6, 4, 6, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, shelfY, 3, -4, 2, 1, u, palette.tone0)
        drawBox(ox, shelfY, 7, -5, 4, 5, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(ox, shelfY, 8, -3, 2, 1, u, palette.tone1)
        // Mini French press
        drawBox(ox, shelfY, 12, -5, 3, 5, u, fill = palette.tone0, stroke = palette.tone4)
        drawPx(ox, shelfY, 13, -7, 1, 2, u, palette.tone4)
        // Tiny trailing mini vine on right edge of shelf
        val miniVine = arrayOf(
            ".424.",
            "42324",
            ".434.",
            "..32.",
            "...4."
        )
        drawToneBitmap(ox + 16f * u, shelfY - 3f * u, miniVine, u, palette)

        // Wall-mounted wooden mug rail (25u..29u) with 3 hanging ceramic mugs
        val railY = camera.yUp(28f)
        drawPx(ox, railY, 2, 0, 18, 1, u, palette.tone3)
        drawPx(ox, railY, 2, 1, 18, 1, u, palette.tone4)
        for (i in 0..2) {
            val mx = 4 + i * 5
            drawPx(ox, railY, mx + 1, 2, 1, 1, u, palette.tone4) // hook
            drawBox(ox, railY, mx, 3, 3, 3, u, fill = if (i == 1) palette.tone0 else palette.tone2, stroke = palette.tone4)
            drawPx(ox, railY, mx + 3, 4, 1, 1, u, palette.tone4) // mug handle
        }
    }

    private fun DrawScope.drawOfficeCoffeeBarCabinet(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        activePalette: LcdPalette,
        isBrewing: Boolean,
        animTimeSec: Float
    ) {
        val u = camera.u
        val ox = (centerX - 13f * u).roundToInt().toFloat()
        val counterTopY = camera.yUp(14f)

        // Floor contact shadow
        drawPx(ox, camera.floorY, 1, 0, 24, 1, u, palette.tone3.copy(alpha = 0.55f))

        // Counter Cabinet (26w x 14h, 0u..14u)
        drawBox(ox, counterTopY, 0, 0, 26, 14, u, fill = palette.tone2, stroke = palette.tone4)
        // Beveled countertop overhang (13u..14u)
        drawPx(ox, counterTopY, -1, 0, 28, 1, u, rimHi(palette))
        drawPx(ox, counterTopY, -1, 1, 28, 1, u, palette.tone4)
        drawPx(ox, counterTopY, 1, 2, 24, 1, u, palette.tone3) // underside overhang shadow
        // Recessed twin cabinet doors
        drawBox(ox, counterTopY, 2, 3, 10, 9, u, fill = palette.tone1, stroke = palette.tone3)
        drawBox(ox, counterTopY, 14, 3, 10, 9, u, fill = palette.tone1, stroke = palette.tone3)
        drawPx(ox, counterTopY, 10, 6, 1, 3, u, palette.tone4) // left handle
        drawPx(ox, counterTopY, 15, 6, 1, 3, u, palette.tone4) // right handle

        // Left counter props: coffee canister + glass pastry jar
        drawBox(ox, counterTopY, 2, -5, 4, 5, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(ox, counterTopY, 3, -6, 2, 1, u, palette.tone4)
        drawBox(ox, counterTopY, 7, -4, 4, 4, u, fill = palette.tone0, stroke = palette.tone4)
        drawPx(ox, counterTopY, 8, -3, 1, 2, u, palette.tone2) // glass sheen

        // Detailed Espresso Machine on right half of counter (facing Buddy at COFFEE_X = 0.215f!)
        val emX = (ox + 13f * u).roundToInt().toFloat()
        val emTopY = camera.yUp(23f)
        drawBox(emX, emTopY, 0, 0, 11, 9, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(emX, emTopY, 1, 1, 9, 2, u, palette.tone2) // upper boiler trim
        drawPx(emX, emTopY, 2, 1, 2, 2, u, palette.tone0) // pressure gauge dial
        // Blinking power LED (full peak-contrast highlight!)
        val ledOn = isBrewing && sin(animTimeSec * 9f) > -0.2f
        drawPx(emX, emTopY, 8, 1, 1, 1, u, if (ledOn) activePalette.lampGlow else palette.tone0)
        // Brew recess (open on right-center)
        drawPx(emX, emTopY, 3, 3, 6, 5, u, palette.tone1)
        drawPx(emX, emTopY, 5, 3, 2, 1, u, palette.tone4) // group head spout
        drawPx(emX, emTopY, 2, 8, 8, 1, u, palette.tone4) // drip tray grate

        if (isBrewing) {
            // Ceramic mug resting directly under spout on drip tray + live espresso pour + steam!
            drawBox(emX, emTopY, 4, 5, 4, 3, u, fill = activePalette.tone0, stroke = activePalette.tone4)
            drawPx(emX, emTopY, 8, 6, 1, 1, u, activePalette.tone4) // mug handle
            drawPx(emX, emTopY, 5, 4, 1, 2, u, activePalette.tone4) // rich dark coffee stream
            for (s in 0..1) {
                val rise = ((animTimeSec * 3.2f + s * 2.5f) % 5f).roundToInt()
                val sway = if (sin(animTimeSec * 5f + s * 2f) > 0f) 1 else 0
                drawPx(emX, emTopY, 5 + sway, -1 - rise, 1, 2, u, activePalette.tone3.copy(alpha = 0.78f))
            }
        } else {
            // Two neatly stacked mugs beside machine
            drawBox(emX, emTopY, 5, 6, 3, 2, u, fill = palette.tone0, stroke = palette.tone4)
            drawBox(emX, emTopY, 5, 4, 3, 2, u, fill = palette.tone2, stroke = palette.tone4)
        }
    }

    private fun DrawScope.drawOfficeCorkboard(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (centerX - 11f * u).roundToInt().toFloat()
        val oy = camera.yUp(38f)

        // Wooden corkboard frame (22w x 11h, 27u..38u)
        drawBox(ox, oy, 0, 0, 22, 11, u, fill = palette.tone1, stroke = palette.tone4)
        drawBox(ox, oy, 1, 1, 20, 9, u, fill = palette.tone1, stroke = palette.tone3)
        drawBayerDitherRect(
            left = ox + 2f * u,
            top = oy + 2f * u,
            width = 18f * u,
            height = 7f * u,
            u = u,
            color = palette.tone2,
            level = 2,
            alpha = 0.75f
        )
        // Pinned sticky notes + mini grid calendar
        drawBox(ox, oy, 3, 2, 4, 4, u, fill = palette.tone0, stroke = palette.tone3)
        drawPx(ox, oy, 4, 2, 1, 1, u, palette.tone4) // pin dot
        drawBox(ox, oy, 8, 4, 4, 4, u, fill = palette.tone0, stroke = palette.tone3)
        drawPx(ox, oy, 10, 4, 1, 1, u, palette.tone4) // pin dot
        // Tiny wall calendar card
        drawBox(ox, oy, 14, 2, 5, 6, u, fill = palette.tone0, stroke = palette.tone4)
        drawPx(ox, oy, 14, 2, 5, 2, u, palette.tone3)
        drawPx(ox, oy, 15, 5, 1, 1, u, palette.tone4)
        drawPx(ox, oy, 17, 5, 1, 1, u, palette.tone4)
        drawPx(ox, oy, 15, 6, 3, 1, u, palette.tone2)
    }

    private fun DrawScope.drawOfficeWorkChairBack(
        chairX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = chairX.roundToInt().toFloat()
        val floorY = camera.floorY

        // 5-star caster base on floor (0u..2u)
        drawPx(ox, floorY, -5, -1, 2, 1, u, palette.tone4)
        drawPx(ox, floorY, 3, -1, 2, 1, u, palette.tone4)
        drawPx(ox, floorY, -4, -2, 8, 1, u, palette.tone3)
        // Pneumatic gas lift stem (2u..7u)
        drawPx(ox, floorY, -1, -7, 2, 5, u, palette.tone4)
        drawPx(ox, floorY, 0, -7, 1, 5, u, palette.tone3)
        // Cushioned Seat (exact top at 9u: -9..-7)
        drawBox(ox, floorY, -5, -9, 9, 2, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, floorY, -4, -9, 7, 1, u, palette.tone1)
        // Ergonomic Cushioned Backrest (9u..21u, inner face at -4u flush with seated Buddy!)
        drawBox(ox, floorY, -6, -21, 3, 12, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, floorY, -5, -20, 1, 10, u, palette.tone3)
        drawPx(ox, floorY, -4, -19, 1, 8, u, palette.tone1)
    }

    private fun DrawScope.drawOfficeWorkChairForegroundArm(
        chairX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = chairX.roundToInt().toFloat()
        val floorY = camera.floorY
        // Near curved armrest drawn IN FRONT of Buddy's hip/torso for physical seating depth
        drawPx(ox, floorY, -3, -13, 5, 1, u, palette.tone4)
        drawPx(ox, floorY, -2, -12, 4, 1, u, palette.tone2)
        drawPx(ox, floorY, -1, -11, 1, 3, u, palette.tone4)
    }

    private fun DrawScope.drawOfficeWorkDeskBack(
        deskLeftX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        activePalette: LcdPalette,
        isTyping: Boolean,
        animTimeSec: Float
    ) {
        val u = camera.u
        val ox = deskLeftX.roundToInt().toFloat()
        val floorY = camera.floorY
        val deskTopY = camera.yUp(14f)

        // Floor contact shadow under pedestal
        drawPx(ox, floorY, 16, 0, 11, 1, u, palette.tone3.copy(alpha = 0.55f))

        // Slender back-left leg (drawn behind Buddy's knees!)
        drawPx(ox, floorY, 1, -13, 2, 13, u, palette.tone3)
        drawPx(ox, floorY, 1, -13, 1, 13, u, palette.tone4)

        // Right 3-Drawer Wooden Pedestal (17u..27u, 0u..13u)
        drawBox(ox, floorY, 16, -13, 11, 13, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, floorY, 17, -12, 9, 1, u, palette.tone3) // shadow under desktop overhang
        for (d in 0..2) {
            val dy = -11 + d * 4
            drawBox(ox, floorY, 17, dy, 9, 3, u, fill = palette.tone1, stroke = palette.tone3)
            drawPx(ox, floorY, 20, dy + 1, 3, 1, u, palette.tone4) // drawer pull
        }

        // Desk Tabletop (exact top surface at 14u, underside at 12.5u..13u so knees fit under!)
        drawPx(ox, deskTopY, 0, 0, 28, 1, u, rimHi(palette))
        drawPx(ox, deskTopY, 0, 1, 28, 1, u, palette.tone4)

        // Widescreen Retro-Modern Monitor (14u..25u)
        drawPx(ox, deskTopY, 12, -1, 6, 1, u, palette.tone4) // base
        drawPx(ox, deskTopY, 14, -3, 2, 2, u, palette.tone3) // neck
        drawBox(ox, deskTopY, 9, -11, 12, 8, u, fill = palette.tone4, stroke = palette.tone4) // thick bezel
        val screenPalette = if (isTyping) activePalette else palette
        val screenBg = if (isTyping && screenPalette.isNight) screenPalette.tone1 else screenPalette.tone0
        drawPx(ox, deskTopY, 10, -10, 10, 6, u, screenBg)
        // Animated code/terminal lines on screen
        val scroll = if (isTyping) (animTimeSec * 4.5f).toInt() % 4 else 0
        for (line in 0..2) {
            val lw = 3 + ((line + scroll) % 4) * 2
            val lineColor = if (isTyping && line == 2) screenPalette.tone4 else screenPalette.tone3
            drawPx(ox, deskTopY, 11, -9 + line * 2, lw.coerceAtMost(8), 1, u, lineColor)
        }
        if (isTyping) {
            // Blinking cursor & subtle monitor sheen in full peak-contrast activePalette!
            if (sin(animTimeSec * 8f) > 0f) {
                drawPx(ox, deskTopY, 18, -5, 1, 1, u, activePalette.lampGlow)
            }
            if (activePalette.isNight) {
                drawBayerDitherRect(
                    left = ox + 10f * u,
                    top = deskTopY - 10f * u,
                    width = 10f * u,
                    height = 6f * u,
                    u = u,
                    color = activePalette.lampGlow,
                    level = 1,
                    alpha = 0.25f
                )
            }
        }

        // Mechanical Keyboard directly at chairX + 7u..13u (deskLeftX + 2u..8u) flush on 14u + tiny mouse!
        drawPx(ox, deskTopY, 2, -1, 6, 1, u, palette.tone4)
        drawPx(ox, deskTopY, 3, -1, 4, 1, u, palette.tone2)
        drawPx(ox, deskTopY, 9, -1, 2, 1, u, palette.tone4) // compact pixel mouse
        drawPx(ox, deskTopY, 9, -1, 1, 1, u, palette.tone2)

        // Persistent cozy desk mug resting right of monitor base (clear of typing arms & keyboard!)
        drawBox(ox, deskTopY, 20, -2, 2, 2, u, fill = rimHi(palette), stroke = palette.tone4)
        drawPx(ox, deskTopY, 22, -2, 1, 1, u, palette.tone4) // mug handle

        // Articulated Banker / Architect Desk Lamp (22u..27u, height 14u..26u)
        drawPx(ox, deskTopY, 23, -1, 4, 1, u, palette.tone4) // base
        drawPx(ox, deskTopY, 25, -6, 1, 5, u, palette.tone4) // lower arm
        drawPx(ox, deskTopY, 24, -10, 1, 4, u, palette.tone4) // upper arm
        drawPx(ox, deskTopY, 22, -11, 3, 1, u, palette.tone4) // top elbow
        drawPx(ox, deskTopY, 20, -10, 4, 2, u, palette.tone4) // domed shade
        drawPx(ox, deskTopY, 21, -10, 2, 1, u, palette.tone2) // shade highlight
        drawPx(ox, deskTopY, 21, -8, 2, 1, u, activePalette.lampGlow) // glowing bulb
    }

    private fun DrawScope.drawOfficeWorkDeskForeground(
        deskLeftX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        @Suppress("UNUSED_PARAMETER") isTyping: Boolean
    ) {
        val u = camera.u
        val ox = deskLeftX.roundToInt().toFloat()
        val deskTopY = camera.yUp(14f)
        // Draw ONLY the underside/front apron (gy = 1, 13u..12u) so Buddy's knees stay tucked
        // cleanly under the desk while typing forearms & fingers remain crisply ON TOP of 14u!
        drawPx(ox, deskTopY, 0, 1, 9, 1, u, palette.tone4)
    }

    private fun DrawScope.drawFloorMonsteraPlant(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        rustleShiftU: Int
    ) {
        val u = camera.u
        val ox = (centerX - 6f * u).roundToInt().toFloat()
        val floorY = camera.floorY

        // Floor contact shadow
        drawPx(ox, floorY, 2, 0, 8, 1, u, palette.tone3.copy(alpha = 0.55f))

        // Multi-tone lush fenestrated monstera leaves (7u..21u)
        val leavesBmp = arrayOf(
            "....44..44..",
            "...41244214.",
            ".44223443224",
            "412243443424",
            "423344214334",
            ".4334222344.",
            "..44323334..",
            "44.433434.44",
            "412434434214",
            "42334.4.3324",
            ".434..4..434",
            "..4..444..4.",
            ".....434....",
            ".....434...."
        )
        drawToneBitmap(
            ox = (ox + rustleShiftU * u).roundToInt().toFloat(),
            oy = camera.yUp(21f),
            rows = leavesBmp,
            u = u,
            palette = palette
        )

        // Ribbed Ceramic Pot (0u..7u, 8u wide)
        val potY = camera.yUp(7f)
        drawBox(ox, potY, 2, 0, 8, 2, u, fill = palette.tone1, stroke = palette.tone4) // rim
        drawPx(ox, potY, 3, 0, 3, 1, u, palette.tone0) // top rim glint
        drawBox(ox, potY, 3, 2, 6, 5, u, fill = palette.tone2, stroke = palette.tone4)
        drawBayerDitherRect(ox + 5f * u, potY + 2f * u, 3f * u, 4f * u, u, palette.tone3, level = 2, alpha = 0.8f)
    }

    private fun DrawScope.drawOfficeBookshelfWithIvy(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (centerX - 12f * u).roundToInt().toFloat()
        val shelfY = camera.yUp(32f)

        // Wooden plank (24w x 2h) & wall brackets
        drawPx(ox, shelfY, 0, 0, 24, 1, u, rimHi(palette))
        drawPx(ox, shelfY, 0, 1, 24, 1, u, palette.tone4)
        drawPx(ox, shelfY, 3, 2, 2, 2, u, palette.tone4)
        drawPx(ox, shelfY, 19, 2, 2, 2, u, palette.tone4)

        // Upright & leaned multi-tone books (32u..40u)
        drawBox(ox, shelfY, 2, -7, 3, 7, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(ox, shelfY, 3, -5, 1, 3, u, palette.tone1)
        drawBox(ox, shelfY, 5, -6, 2, 6, u, fill = palette.tone2, stroke = palette.tone4)
        drawBox(ox, shelfY, 7, -8, 3, 8, u, fill = palette.tone1, stroke = palette.tone4)
        drawPx(ox, shelfY, 8, -6, 1, 2, u, palette.tone4)
        // Stacked horizontal books
        drawBox(ox, shelfY, 11, -2, 6, 2, u, fill = palette.tone2, stroke = palette.tone4)
        drawBox(ox, shelfY, 12, -4, 5, 2, u, fill = palette.tone0, stroke = palette.tone4)
        // Small potted ivy on right end cascading 7u below shelf!
        drawBox(ox, shelfY, 18, -3, 4, 3, u, fill = palette.tone2, stroke = palette.tone4)
        val ivyBmp = arrayOf(
            ".4214.",
            "423244",
            ".43234",
            "..4234",
            "...434",
            "..424.",
            "...4..",
            "....4."
        )
        drawToneBitmap(ox + 18f * u, shelfY - 4f * u, ivyBmp, u, palette)
    }

    private fun DrawScope.drawOfficeBreakChairsAndTableBack(
        leftChairX: Float,
        tableX: Float,
        rightChairX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        hasLunch: Boolean
    ) {
        val u = camera.u
        val floorY = camera.floorY

        // Left Cushioned Bistro Chair (facing right)
        val lox = leftChairX.roundToInt().toFloat()
        drawPx(lox, floorY, -4, -19, 2, 19, u, palette.tone4)
        drawPx(lox, floorY, -3, -18, 1, 9, u, palette.tone2)
        drawBox(lox, floorY, -4, -9, 8, 2, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(lox, floorY, 2, -7, 2, 7, u, palette.tone4)

        // Café Bistro Pedestal Table (tableX - 7u .. tableX + 7u, top at exact 14u)
        val tox = (tableX - 7f * u).roundToInt().toFloat()
        val topY = camera.yUp(14f)
        drawPx(tox, floorY, 3, 0, 8, 1, u, palette.tone3.copy(alpha = 0.55f)) // shadow
        drawPx(tox, floorY, 3, -2, 8, 2, u, palette.tone4) // splayed base
        drawPx(tox, floorY, 4, -2, 6, 1, u, palette.tone3)
        drawPx(tox, floorY, 6, -12, 2, 10, u, palette.tone4) // turned pedestal
        drawPx(tox, floorY, 6, -12, 1, 10, u, palette.tone2)
        drawPx(tox, topY, 0, 0, 14, 1, u, rimHi(palette)) // tabletop highlight
        drawPx(tox, topY, 0, 1, 14, 1, u, palette.tone4) // tabletop edge

        // Bud vase with leafy sprig in center
        drawBox(tox, topY, 5, -3, 2, 3, u, fill = palette.tone1, stroke = palette.tone4)
        drawPx(tox, topY, 6, -5, 1, 2, u, palette.tone4)
        drawPx(tox, topY, 5, -6, 2, 1, u, palette.tone3)

        if (hasLunch) {
            // Bento lunch box & drink cup on right side (toward seated Buddy)
            drawBox(tox, topY, 8, -2, 4, 2, u, fill = palette.tone0, stroke = palette.tone4)
            drawPx(tox, topY, 9, -2, 2, 1, u, palette.tone2)
            drawBox(tox, topY, 2, -3, 2, 3, u, fill = palette.tone0, stroke = palette.tone4)
        } else {
            // Small book / saucer resting on table
            drawPx(tox, topY, 8, -1, 4, 1, u, palette.tone3)
            drawPx(tox, topY, 9, -2, 3, 1, u, palette.tone0)
        }

        // Right Cushioned Bistro Chair (facing LEFT toward table; Buddy sits at rightChairX!)
        val rox = rightChairX.roundToInt().toFloat()
        drawPx(rox, floorY, 3, -19, 2, 19, u, palette.tone4) // backrest + rear leg
        drawPx(rox, floorY, 3, -18, 1, 9, u, palette.tone2)  // backrest cushion highlight
        drawBox(rox, floorY, -4, -9, 8, 2, u, fill = palette.tone2, stroke = palette.tone4) // seat top exact 9u!
        drawPx(rox, floorY, -3, -9, 6, 1, u, palette.tone1)
        drawPx(rox, floorY, -3, -7, 2, 7, u, palette.tone4) // front leg
    }

    private fun DrawScope.drawOfficeBreakChairForegroundArm(
        rightChairX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val rox = rightChairX.roundToInt().toFloat()
        val floorY = camera.floorY
        drawPx(rox, floorY, -1, -13, 5, 1, u, palette.tone4)
        drawPx(rox, floorY, 0, -12, 3, 1, u, palette.tone2)
        drawPx(rox, floorY, 0, -11, 1, 3, u, palette.tone4)
    }

    private fun DrawScope.drawOfficeExitDoor(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        doorOpen: Boolean = false
    ) {
        val u = camera.u
        val ox = (centerX - 8f * u).roundToInt().toFloat()
        val topY = camera.yUp(36f)

        // Outer door casing (16w x 36h, 0u..36u)
        drawBox(ox, topY, 0, 0, 16, 36, u, fill = if (doorOpen) palette.tone0 else palette.tone2, stroke = palette.tone4)
        if (doorOpen) {
            // Open office exit doorway depth + door leaf swung cleanly inward on left
            drawBayerDitherRect(ox + 7f * u, topY + u, 8f * u, 34f * u, u, palette.tone2, level = 1, alpha = 0.45f)
            drawBox(ox, topY, 1, 1, 6, 35, u, fill = palette.tone1, stroke = palette.tone4)
            drawBox(ox, topY, 2, 3, 4, 14, u, fill = palette.tone0, stroke = palette.tone4)
            drawBox(ox, topY, 2, 20, 4, 13, u, fill = palette.tone2, stroke = palette.tone3)
        } else {
            drawBox(ox, topY, 1, 1, 14, 35, u, fill = palette.tone1, stroke = palette.tone3)
            // Frosted upper glass pane (18u..33u) with diagonal sheen
            drawBox(ox, topY, 3, 3, 10, 15, u, fill = palette.tone0, stroke = palette.tone4)
            drawPx(ox, topY, 5, 5, 2, 1, u, palette.tone2)
            drawPx(ox, topY, 6, 6, 2, 1, u, palette.tone2)
            drawPx(ox, topY, 7, 7, 2, 1, u, palette.tone2)
            drawPx(ox, topY, 9, 12, 2, 1, u, palette.tone2)
            // Recessed lower wood panel (3u..15u)
            drawBox(ox, topY, 3, 21, 10, 12, u, fill = palette.tone2, stroke = palette.tone3)
            drawPx(ox, topY, 4, 22, 8, 1, u, palette.tone3.copy(alpha = 0.6f))
            // Lever handle at 16u
            drawPx(ox, topY, 11, 19, 3, 2, u, palette.tone4)
            drawPx(ox, topY, 12, 19, 1, 1, u, if (palette.isNight) palette.lampGlow else palette.tone0)
        }

        // Dark EXIT plaque above door (37u..42u)
        val plaqueY = camera.yUp(42f)
        drawBox(ox, plaqueY, 1, 0, 14, 5, u, fill = palette.tone4, stroke = palette.tone4)
        val textPx = (u * 0.56f).coerceIn(1.1f, 7.5f)
        val textW = measurePixelTextWidth("EXIT", textPx)
        drawPixelText(
            text = "EXIT",
            left = (centerX - textW * 0.5f).roundToInt().toFloat(),
            top = (plaqueY + (5f * u - 5f * textPx) * 0.5f).roundToInt().toFloat(),
            px = textPx,
            color = palette.tone0
        )
    }

    private fun DrawScope.drawOfficeOutdoorCurbApron(
        leftPx: Float,
        rightPx: Float,
        stageRect: Rect,
        camera: DioramaCamera,
        palette: LcdPalette,
        isUnifiedMode: Boolean
    ) {
        val u = camera.u
        val floorY = camera.floorY
        val curbW = (rightPx - leftPx).coerceAtLeast(0f)
        if (curbW <= 0f) return

        // Exterior facade backdrop behind the office bike parking apron
        val topY = camera.roomTopY
        drawRect(palette.tone0, Offset(leftPx, topY), Size(curbW, (floorY - topY).coerceAtLeast(0f)))
        drawBayerDitherRect(
            left = leftPx,
            top = topY,
            width = curbW,
            height = (floorY - topY).coerceAtLeast(0f),
            u = u,
            color = palette.tone1,
            level = 2,
            alpha = 0.65f
        )
        // Subtle architectural concrete cladding courses
        val maxElevU = ((floorY - topY) / u).coerceAtLeast(ROOM_CEILING_U)
        var elev = 6f
        while (elev < maxElevU) {
            drawRect(palette.tone2.copy(alpha = 0.36f), Offset(leftPx, camera.yUp(elev)), Size(curbW, max(1f, u * 0.6f)))
            elev += 6f
        }
        // Compact steel entrance canopy overhead (36u..40u)
        val curbCols = (curbW / u).roundToInt().coerceAtLeast(6)
        drawPx(leftPx, camera.yUp(40f), 0, 0, curbCols, 1, u, palette.tone4)
        drawPx(leftPx, camera.yUp(39f), 0, 0, curbCols, 2, u, palette.tone3)
        drawPx(leftPx, camera.yUp(37f), 0, 0, curbCols, 1, u, palette.tone4)

        // Subtle catwalk recess shadow in Unified mode
        if (isUnifiedMode) {
            val topShadowY = stageRect.top.roundToInt().toFloat()
            val shadowLineH = max(1f, u)
            drawRect(
                color = palette.tone3.copy(alpha = if (palette.isNight) 0.30f else 0.20f),
                topLeft = Offset(leftPx, topShadowY),
                size = Size(curbW, shadowLineH)
            )
        }

        // Reflective parking bollard & compact "P" bike bay sign near exterior wall
        drawPx(leftPx, floorY, 2, -6, 2, 6, u, palette.tone4)
        drawPx(leftPx, floorY, 2, -5, 2, 1, u, rimHi(palette))
        drawPx(leftPx, camera.yUp(26f), 4, 0, 5, 5, u, palette.tone4)
        drawPx(leftPx, camera.yUp(25f), 5, 0, 3, 3, u, palette.tone0)
        drawPx(leftPx, camera.yUp(25f), 6, 0, 1, 3, u, palette.tone4)

        // Concrete sidewalk & curb apron below floorY
        val apronH = (stageRect.bottom - floorY).coerceAtLeast(0f)
        drawRect(palette.tone2, Offset(leftPx - 2f * u, floorY), Size(curbW + 2f * u, apronH))
        drawBayerDitherRect(leftPx, floorY, curbW, apronH, u, palette.tone3, level = 1, alpha = 0.38f)
        // Painted bike parking stall border tick
        drawPx(leftPx, floorY, 3, 2, (curbCols - 5).coerceAtLeast(6), 1, u, rimHi(palette))
        drawRect(palette.tone4, Offset(leftPx - 2f * u, floorY), Size(curbW + 2f * u, max(1.5f, u)))
    }

    private fun DrawScope.drawOfficeExteriorDividerWall(
        wallX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        isUnifiedMode: Boolean
    ) {
        val u = camera.u
        val topY = if (isUnifiedMode) camera.roomTopY else camera.slabTopY
        val hU = ((camera.floorY - topY) / u).roundToInt().coerceAtLeast(ROOM_CEILING_U.roundToInt())
        drawPx(wallX, topY, 0, 0, 2, hU, u, palette.tone3)
        drawPx(wallX, topY, 0, 0, 1, hU, u, palette.tone4)
        drawPx(wallX, topY, 1, 0, 1, hU, u, palette.tone4)
    }

    private fun DrawScope.drawHangingPendantLamp(
        centerX: Float,
        ceilY: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        activePalette: LcdPalette,
        isOn: Boolean,
        intensity: Float
    ) {
        val u = camera.u
        val ox = centerX.roundToInt().toFloat()
        val shadeTopY = camera.yUp(51f)

        // Ceiling canopy & cord hanging cleanly down from ceilY
        val cordH = ((shadeTopY - ceilY) / u).roundToInt().coerceAtLeast(1)
        drawPx(ox, ceilY, -2, 0, 4, 1, u, palette.tone4)
        drawPx(ox, ceilY, 0, 1, 1, cordH, u, palette.tone4)

        // Conical monochrome pendant shade (47u..51u)
        drawPx(ox, shadeTopY, -1, 0, 3, 1, u, palette.tone4)
        drawPx(ox, shadeTopY, -3, 1, 7, 1, u, palette.tone4)
        drawPx(ox, shadeTopY, -2, 1, 3, 1, u, palette.tone2) // rim specular
        drawPx(ox, shadeTopY, -4, 2, 9, 2, u, palette.tone4)
        drawPx(ox, shadeTopY, -3, 2, 3, 1, u, palette.tone3)
        // Glowing bulb core
        drawPx(ox, shadeTopY, -1, 4, 3, 1, u, if (isOn) activePalette.lampGlow else palette.tone2)

        if (isOn) {
            drawLampGlowCone(
                apexX = ox + u * 0.5f,
                apexY = shadeTopY + 5f * u,
                topHalfW = 4f * u,
                bottomHalfW = 16f * u,
                bottomY = camera.yUp(26f),
                u = u,
                palette = activePalette,
                intensity = intensity
            )
        }
    }

    // -------------------------------------------------------------------------
    // SCENE 2: COZY HOME APARTMENT + OUTDOOR PORCH
    // -------------------------------------------------------------------------

    private fun DrawScope.drawHomeScene(
        stageRect: Rect,
        camera: DioramaCamera,
        roomPalette: LcdPalette,
        buddyPalette: LcdPalette,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        isUnifiedMode: Boolean,
        backlightBoost: Float,
        animTimeSec: Float
    ) {
        val u = camera.u
        val floorY = camera.floorY
        val worldL = camera.worldLeftPx
        val worldR = worldL + camera.worldWidthPx
        val porchWallX = camera.xAt(0.212f)
        val indoorLeftX = (porchWallX + 3f * u).roundToInt().toFloat()
        val bgPalette = roomPalette.decorPalette()

        val isSleeping = buddyState.activity == BuddyActivity.SLEEPING_IN_BED
        val isSnoozed = buddyState.activity == BuddyActivity.SNOOZED_UNDER_BLANKET
        val isClimbingBed = buddyState.activity == BuddyActivity.CLIMBING_INTO_BED
        val isAwake = !isSleeping && !isSnoozed && !isClimbingBed
        val isCooking = !buddyState.isMoving && (
            buddyState.activity == BuddyActivity.COOKING_DINNER ||
                (buddyState.activity == BuddyActivity.MORNING_WASH_PREP &&
                    buddyState.activityProgress in 0.55f..0.82f)
            )
        val isEatingDinner = buddyState.activity == BuddyActivity.EATING_DINNER && !buddyState.isMoving
        val isWatchingTv = buddyState.activity == BuddyActivity.WATCHING_TV_GAMING && !buddyState.isMoving
        val isWatering = buddyState.activity == BuddyActivity.WATERING_PLANT && !buddyState.isMoving
        val isChanging = buddyState.activity == BuddyActivity.CHANGING_CLOTHES && !buddyState.isMoving

        // 0) Exterior Cutaway Roof, Attic Window, Brick Chimney & Weather Sky (Split View only!)
        if (!isUnifiedMode) {
            drawHomeExteriorCutaway(
                stageRect = stageRect,
                camera = camera,
                weather = weather,
                palette = bgPalette,
                isAwake = isAwake,
                isCooking = isCooking,
                animTimeSec = animTimeSec
            )
        }

        // 1) Outdoor Porch (0.00..0.212f) + Indoor Apartment Walls & Floorboards (0.212f..1.00f)
        drawHomePorchBackdropAndAwning(worldL, porchWallX, stageRect, camera, bgPalette, isUnifiedMode)
        drawInteriorBackdrop(indoorLeftX, worldR, stageRect, camera, bgPalette, isUnifiedMode)
        drawWoodenFloorboards(indoorLeftX, worldR, stageRect, camera, bgPalette)

        // Exterior Clapboard Divider Wall separating Porch from Indoor Apartment (joins roomTopY / slabTopY seamlessly!)
        drawHomePorchDividerWall(porchWallX, camera, bgPalette, isUnifiedMode)

        // Living Area Geometric Rug + Bedside Rug
        val sofaX = camera.xAt(0.490f)
        val coffeeTableX = (sofaX + 16f * u).roundToInt().toFloat()
        val tvConsoleX = (sofaX + 29f * u).roundToInt().toFloat()
        drawWovenAreaRug(
            leftPx = sofaX - 11f * u,
            rightPx = tvConsoleX + 9f * u,
            camera = camera,
            palette = bgPalette
        )
        drawWovenAreaRug(
            leftPx = camera.xAt(0.855f),
            rightPx = camera.xAt(0.960f),
            camera = camera,
            palette = bgPalette
        )

        // 2) Wall Features, Doors, Windows, Backsplash & Shelving
        // Front Door (0.254f, 0u..36u, swings open cleanly when entering OR leaving home!)
        val doorOpen = buddyState.activity == BuddyActivity.ENTERING_HOME_DOOR ||
            buddyState.activity == BuddyActivity.LEAVING_HOME_TO_BIKE
        drawHomeFrontDoor(camera.xAt(0.254f), indoorLeftX, camera, bgPalette, doorOpen)

        // Wall Key Hook Rack locked at DOOR_KEY_HOOK_X + 5.6u so Buddy's raised hand hits peg (22u)!
        val keyRackX = (camera.xAt(0.282f) + 5.6f * u).roundToInt().toFloat()
        val showKeysOnPeg = buddyState.keysHungOnHook &&
            (buddyState.activity != BuddyActivity.HANGING_KEYS || buddyState.activityProgress >= 0.5f)
        drawHomeKeyHookRack(keyRackX, camera, bgPalette, roomPalette, showKeysOnPeg, animTimeSec)

        // Kitchenette Subway-Tile Backsplash, Utensil Rail & Upper Shelf (locked 3u left of KITCHEN_STOVE_X = 0.395f)
        val kitchenX = (camera.xAt(0.395f) - 3f * u).roundToInt().toFloat()
        drawHomeKitchenWall(kitchenX, camera, bgPalette)

        // Framed Botanical Wall Art left of Living Window
        drawHomeWallArt(camera.xAt(0.455f), camera, bgPalette)

        // Apartment Living Window (0.540f, 18u..38u)
        val livingWinX = camera.xAt(0.540f)
        drawWeatherWindow(
            left = (livingWinX - 14f * u).roundToInt().toFloat(),
            top = camera.yUp(38f),
            width = (28f * u).roundToInt().toFloat(),
            height = (20f * u).roundToInt().toFloat(),
            u = u,
            weather = weather,
            animTimeSec = animTimeSec,
            palette = bgPalette,
            drawCurtains = true,
            drawSillPlant = true
        )

        // Bathroom Framed Mirror (0.819f, 17u..29u) aligned to Buddy's face
        val sinkX = camera.xAt(0.819f)
        drawHomeBathroomMirror(sinkX, camera, bgPalette)

        // Cozy Bed & Nightstand locked in u to BED_X (0.908f) so wake-up seating always hits mattress edge!
        val bedX = (camera.xAt(0.908f) + 8f * u).coerceAtMost(worldR - 12f * u).roundToInt().toFloat()
        val nightstandX = (bedX - 16f * u).roundToInt().toFloat()

        // Bedroom Window (0.928f, 21u..38u, clears headboard 20u & lamp 19u!)
        val bedWinX = (bedX - 3f * u).roundToInt().toFloat()
        drawWeatherWindow(
            left = (bedWinX - 10f * u).roundToInt().toFloat(),
            top = camera.yUp(38f),
            width = (20f * u).roundToInt().toFloat(),
            height = (17f * u).roundToInt().toFloat(),
            u = u,
            weather = weather,
            animTimeSec = animTimeSec,
            palette = bgPalette,
            drawCurtains = true,
            drawSillPlant = false
        )

        // 3) Back Furniture Layer (drawn BEHIND Buddy in receded bgPalette!)
        drawHomeKitchenCounterAndStove(kitchenX, camera, bgPalette, roomPalette, isCooking, animTimeSec)
        drawHomeSofaBack(sofaX, camera, bgPalette)
        drawHomeCoffeeTable(
            centerX = coffeeTableX,
            camera = camera,
            palette = bgPalette,
            activePalette = roomPalette,
            hasDinner = isEatingDinner,
            animTimeSec = animTimeSec
        )
        drawHomeRetroTvConsole(tvConsoleX, camera, bgPalette, roomPalette, isWatchingTv, animTimeSec)

        // Potted Floor Plant locked at PLANT_X + 8.5u so watering-can spout pours right onto foliage!
        val plantX = (camera.xAt(0.640f) + 8.5f * u).roundToInt().toFloat()
        val plantRustle = if (isWatering && sin(animTimeSec * 12f) > 0.25f) 1 else 0
        drawFloorMonsteraPlant(plantX, camera, bgPalette, rustleShiftU = plantRustle)

        // Paneled Wooden Wardrobe (0.744f, 0u..35u)
        drawHomeWardrobe(camera.xAt(0.744f), camera, bgPalette, isOpen = isChanging)

        // Bathroom Vanity Sink (0.819f, 0u..14u)
        drawHomeBathroomVanitySink(sinkX, camera, bgPalette)

        // Nightstand & Pleated Lamp (~0.876f)
        drawHomeNightstandAndLamp(nightstandX, camera, bgPalette, roomPalette, lampOn = buddyState.lampOn)

        // Cozy Wooden Bed Frame, Slatted Headboard, Mattress & Pillow (~0.942f)
        drawHomeBedFrame(bedX, camera, bgPalette, drawFoldedBlanket = isAwake)

        // 4) Signature Honda ADV 160 on Porch & Autonomous Buddy Character (full peak-contrast palette!)
        val isParking = buddyState.activity == BuddyActivity.PARKING_ADV160
        val isMountingHome = buddyState.activity == BuddyActivity.MOUNTING_ADV160_HOME
        when {
            isParking -> {
                val rollP = (buddyState.activityProgress / 0.55f).coerceIn(0f, 1f)
                val easedRoll = 1f - (1f - rollP) * (1f - rollP)
                val bikeX = camera.xAt(0.025f + easedRoll * 0.083f)
                val stopped = rollP >= 0.95f
                val stillOnBike = buddyState.activityProgress < 0.62f
                drawHondaAdv160(
                    centerX = bikeX,
                    groundY = floorY,
                    u = u,
                    facingRight = true,
                    wheelSpinRad = if (stopped) 0f else rollP * 14f,
                    suspensionBobU = if (stopped) 0f else sin(animTimeSec * 14f) * 0.35f,
                    withRider = stillOnBike,
                    kickstandDown = stopped,
                    headlightOn = !stopped,
                    animTimeSec = animTimeSec,
                    palette = buddyPalette
                )
                // After stepping off, Buddy stands at exact PORCH_BIKE_X (0.182f) -> zero snap-back!
                if (!stillOnBike) {
                    drawBuddySprite(
                        footX = camera.xAt(buddyState.normalizedX.coerceIn(0.05f, 0.95f)),
                        floorY = floorY,
                        u = u,
                        state = buddyState,
                        palette = buddyPalette
                    )
                }
            }

            isMountingHome -> {
                val mounted = buddyState.activityProgress >= 0.45f
                val rollOutP = ((buddyState.activityProgress - 0.65f) / 0.35f).coerceIn(0f, 1f)
                val easedOut = rollOutP * rollOutP
                val bikeX = camera.xAt(0.108f - easedOut * 0.22f)
                drawHondaAdv160(
                    centerX = bikeX,
                    groundY = floorY,
                    u = u,
                    facingRight = !mounted,
                    wheelSpinRad = rollOutP * 16f,
                    suspensionBobU = when {
                        rollOutP > 0.01f -> sin(animTimeSec * 16f) * 0.38f
                        mounted -> sin(animTimeSec * 10f) * 0.12f
                        else -> 0f
                    },
                    withRider = mounted,
                    kickstandDown = !mounted,
                    headlightOn = mounted,
                    animTimeSec = animTimeSec,
                    palette = buddyPalette
                )
                if (!mounted) {
                    drawBuddySprite(
                        footX = camera.xAt(buddyState.normalizedX.coerceIn(0.05f, 0.95f)),
                        floorY = floorY,
                        u = u,
                        state = buddyState,
                        palette = buddyPalette
                    )
                }
            }

            else -> {
                if (buddyState.bikeParkedAtHome) {
                    drawHondaAdv160(
                        centerX = camera.xAt(0.108f),
                        groundY = floorY,
                        u = u,
                        facingRight = true,
                        wheelSpinRad = 0f,
                        suspensionBobU = 0f,
                        withRider = false,
                        kickstandDown = true,
                        headlightOn = false,
                        animTimeSec = animTimeSec,
                        palette = buddyPalette
                    )
                }

                when {
                    isSleeping || isSnoozed -> {
                        drawSleepingBuddyInBed(
                            bedCenterX = bedX,
                            floorY = floorY,
                            u = u,
                            snoozed = isSnoozed,
                            animTimeSec = animTimeSec,
                            palette = buddyPalette
                        )
                    }
                    isClimbingBed -> {
                        drawSleepingBuddyInBed(
                            bedCenterX = bedX,
                            floorY = floorY,
                            u = u,
                            snoozed = false,
                            animTimeSec = animTimeSec,
                            palette = buddyPalette,
                            climbingProgress = buddyState.activityProgress
                        )
                    }
                    else -> {
                        // During WAKING_UP_STRETCH, seat Buddy cleanly on the mattress at bedX + 1u
                        // so hips rest flush on 9u mattress with shins clear of footboard & nightstand!
                        val buddyFootX = if (buddyState.activity == BuddyActivity.WAKING_UP_STRETCH && !buddyState.isMoving) {
                            (bedX + 1f * u).roundToInt().toFloat()
                        } else {
                            camera.xAt(buddyState.normalizedX.coerceIn(0.05f, 0.95f))
                        }
                        drawBuddySprite(
                            footX = buddyFootX,
                            floorY = floorY,
                            u = u,
                            state = buddyState,
                            palette = buddyPalette
                        )
                    }
                }
            }
        }

        // 5) Foreground Overlap Layer (Porch Post flush at 0u..2u & Sofa Front Cushion / Throw Trim)
        drawPx(worldL, camera.yUp(37f), 0, 0, 2, 37, u, paletteToneForPost(bgPalette))
        drawPx(worldL, camera.yUp(37f), 0, 0, 1, 37, u, bgPalette.tone4)
        drawPx(worldL, camera.yUp(37f), 1, 0, 1, 37, u, bgPalette.tone4)

        val seatedOnSofa = !buddyState.isMoving &&
            (buddyState.activity == BuddyActivity.READING_ON_COUCH ||
                buddyState.activity == BuddyActivity.WATCHING_TV_GAMING ||
                buddyState.activity == BuddyActivity.EATING_DINNER)
        if (seatedOnSofa) {
            drawHomeSofaForegroundArm(sofaX, camera, bgPalette)
        }

        // 6) Emissive Bayer-Dithered Lighting & Night Sleep Moonlight Beam (full peak contrast!)
        val lampIntensity = 1f + backlightBoost.coerceIn(0f, 1f) * 0.35f
        val porchLanternOn = isAwake && (
            !weather.isDaylight ||
                roomPalette.isNight ||
                buddyState.phase == DailyPhase.ARRIVING_HOME ||
                isMountingHome
            )
        drawHomePorchLantern(
            centerX = camera.xAt(0.125f),
            camera = camera,
            palette = bgPalette,
            activePalette = roomPalette,
            isOn = porchLanternOn,
            intensity = lampIntensity
        )

        if (buddyState.lampOn) {
            drawLampGlowCone(
                apexX = nightstandX,
                apexY = camera.yUp(14f),
                topHalfW = 4f * u,
                bottomHalfW = 16f * u,
                bottomY = floorY,
                u = u,
                palette = roomPalette,
                intensity = lampIntensity
            )
        }

        if (isWatchingTv) {
            // Subtle Bayer-dithered TV screen glow bouncing left across coffee table toward sofa
            val bounceLeft = (tvConsoleX - 24f * u).roundToInt().toFloat()
            drawBayerDitherRect(
                left = bounceLeft,
                top = camera.yUp(16f),
                width = 18f * u,
                height = 16f * u,
                u = u,
                color = roomPalette.lampGlow,
                level = 1,
                alpha = if (roomPalette.isNight) 0.16f else 0.08f
            )
        }

        // Quiet diagonal 25% Bayer-dithered Moonlight Beam when asleep or climbing into bed in Night Glow!
        if (roomPalette.isNight && !buddyState.lampOn && (isSleeping || isSnoozed || isClimbingBed) &&
            weather.weatherCondition != WeatherCondition.THUNDERSTORM
        ) {
            drawBedroomMoonlightBeam(bedWinX, camera, roomPalette)
        }
    }

    private fun paletteToneForPost(palette: LcdPalette): Color = palette.tone3

    private fun DrawScope.drawHomePorchBackdropAndAwning(
        worldL: Float,
        porchWallX: Float,
        stageRect: Rect,
        camera: DioramaCamera,
        palette: LcdPalette,
        isUnifiedMode: Boolean
    ) {
        val u = camera.u
        val floorY = camera.floorY
        val porchW = (porchWallX - worldL).coerceAtLeast(0f)
        if (porchW <= 0f) return

        // Exterior porch wall (muted horizontal clapboard siding extending cleanly to roomTopY)
        drawRect(palette.tone0, Offset(worldL, camera.roomTopY), Size(porchW, (floorY - camera.roomTopY).coerceAtLeast(0f)))
        drawBayerDitherRect(
            left = worldL,
            top = camera.roomTopY,
            width = porchW,
            height = (floorY - camera.roomTopY).coerceAtLeast(0f),
            u = u,
            color = palette.tone1,
            level = 2,
            alpha = 0.72f
        )
        // Subtle exterior clapboard lap lines every 4u
        val maxLapU = ((floorY - camera.roomTopY) / u).coerceAtLeast(ROOM_CEILING_U)
        var elev = 4f
        while (elev < maxLapU) {
            drawRect(palette.tone2.copy(alpha = 0.42f), Offset(worldL, camera.yUp(elev)), Size(porchW, max(1f, u * 0.6f)))
            elev += 4f
        }

        // Subtle catwalk recess shadow seamlessly continuing across porch top in Unified mode
        if (isUnifiedMode) {
            val topShadowY = stageRect.top.roundToInt().toFloat()
            val shadowLineH = max(1f, u)
            drawRect(
                color = palette.tone3.copy(alpha = if (palette.isNight) 0.30f else 0.20f),
                topLeft = Offset(worldL, topShadowY),
                size = Size(porchW, shadowLineH)
            )
            drawBayerDitherRect(
                left = worldL,
                top = topShadowY + shadowLineH,
                width = porchW,
                height = 2f * u,
                u = u,
                color = palette.tone3,
                level = 1,
                alpha = if (palette.isNight) 0.18f else 0.14f
            )
        }

        // Concrete / Stone Porch Paving Slab below floorY
        val apronH = (stageRect.bottom - floorY).coerceAtLeast(0f)
        drawRect(palette.tone2, Offset(worldL, floorY), Size(porchW + 3f * u, apronH))
        drawBayerDitherRect(worldL, floorY, porchW, apronH, u, palette.tone3, level = 1, alpha = 0.35f)
        // Flagstone slab joints every 10u
        val slabStep = 10f * u
        var sx = worldL + slabStep
        while (sx < porchWallX) {
            drawRect(palette.tone3.copy(alpha = 0.55f), Offset(sx.roundToInt().toFloat(), floorY), Size(max(1f, u * 0.7f), apronH))
            sx += slabStep
        }
        drawRect(palette.tone4, Offset(worldL, floorY), Size(porchW + 3f * u, max(1.5f, u)))

        // Sloped Wood-Slat Porch Awning (36u..42u)
        val porchCols = (porchW / u).roundToInt().coerceAtLeast(10)
        for (row in 0 until 6) {
            val inset = ((5 - row) * 0.8f).roundToInt()
            val span = (porchCols - inset).coerceAtLeast(6)
            val c = when (row) {
                0, 5 -> palette.tone4
                1 -> palette.tone2
                else -> palette.tone3
            }
            drawPx(worldL, camera.yUp(42f), inset, row, span, 1, u, c)
        }
        // Scalloped underside awning trim
        for (c in 1 until porchCols step 3) {
            drawPx(worldL, camera.yUp(36f), c, 0, 2, 1, u, palette.tone4)
        }

        // Compact Wooden Barrel Planter tucked flush beside left porch post (2u..7u -> 1.8u clear of ADV 160!)
        val barX = (worldL + 2f * u).roundToInt().toFloat()
        drawBox(barX, camera.yUp(6f), 0, 0, 5, 6, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(barX, camera.yUp(6f), 0, 2, 5, 1, u, palette.tone4) // iron barrel hoop
        drawPx(barX, camera.yUp(6f), 0, 4, 5, 1, u, palette.tone4)
        val bushBmp = arrayOf(
            ".4214",
            "42324",
            "43234",
            ".434."
        )
        drawToneBitmap(barX, camera.yUp(10f), bushBmp, u, palette)

        // Woven Welcome Mat at door threshold (6u wide, cleanly clear of ADV 160 front tire!)
        val matX = (porchWallX - 7f * u).roundToInt().toFloat()
        drawBox(matX, camera.yUp(1f), 0, 0, 6, 2, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(matX, camera.yUp(1f), 1, 0, 4, 1, u, palette.tone3)
    }

    private fun DrawScope.drawHomePorchDividerWall(
        porchWallX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        isUnifiedMode: Boolean
    ) {
        val u = camera.u
        // In Unified LCD extend up to roomTopY (flush with stageRect.top on 4:3 tablets);
        // in Split View extend up to slabTopY (62u) to join the roof fascia with zero seam!
        val topY = if (isUnifiedMode) camera.roomTopY else camera.slabTopY
        val hU = ((camera.floorY - topY) / u).roundToInt().coerceAtLeast(ROOM_CEILING_U.roundToInt())
        drawPx(porchWallX, topY, 0, 0, 3, hU, u, palette.tone2)
        drawPx(porchWallX, topY, 0, 0, 1, hU, u, palette.tone4)
        drawPx(porchWallX, topY, 2, 0, 1, hU, u, palette.tone4)
        // Clapboard siding notches on exterior left face
        for (r in 2 until hU step 3) {
            drawPx(porchWallX, topY, 1, r, 1, 1, u, palette.tone3)
        }
    }

    private fun DrawScope.drawHomePorchLantern(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        activePalette: LcdPalette,
        isOn: Boolean,
        intensity: Float
    ) {
        val u = camera.u
        val ox = centerX.roundToInt().toFloat()
        val topY = camera.yUp(36f)

        // Hanging wrought-iron chain from awning (36u down to 33u)
        drawPx(ox, topY, 0, 0, 1, 3, u, palette.tone4)
        // Lantern cap & wrought-iron cage (27u..33u)
        drawPx(ox, topY, -2, 3, 5, 1, u, palette.tone4)
        drawBox(ox, topY, -2, 4, 5, 5, u, fill = if (isOn) activePalette.lampGlow else palette.tone1, stroke = palette.tone4)
        drawPx(ox, topY, 0, 4, 1, 5, u, palette.tone4) // center muntin bar
        drawPx(ox, topY, -1, 9, 3, 1, u, palette.tone4) // finial

        if (isOn) {
            drawLampGlowCone(
                apexX = ox + u * 0.5f,
                apexY = topY + 9f * u,
                topHalfW = 4f * u,
                bottomHalfW = 16f * u,
                bottomY = camera.floorY,
                u = u,
                palette = activePalette,
                intensity = intensity * 0.9f
            )
        }
    }

    private fun DrawScope.drawHomeFrontDoor(
        centerX: Float,
        indoorLeftX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        doorOpen: Boolean
    ) {
        val u = camera.u
        // 16u wide starting cleanly clear of divider wall and key rack!
        val ox = max(indoorLeftX + u * 0.5f, centerX - 8f * u).roundToInt().toFloat()
        val topY = camera.yUp(36f)

        // Outer door frame (16w x 36h)
        drawBox(ox, topY, 0, 0, 16, 36, u, fill = if (doorOpen) palette.tone0 else palette.tone2, stroke = palette.tone4)
        if (doorOpen) {
            // Subtle open doorway depth + door leaf swung inward on right
            drawBayerDitherRect(ox + u, topY + u, 8f * u, 34f * u, u, palette.tone2, level = 1, alpha = 0.45f)
            drawBox(ox, topY, 9, 1, 6, 35, u, fill = palette.tone1, stroke = palette.tone4)
            drawBox(ox, topY, 10, 4, 4, 12, u, fill = palette.tone2, stroke = palette.tone3)
            drawBox(ox, topY, 10, 19, 4, 12, u, fill = palette.tone2, stroke = palette.tone3)
        } else {
            drawBox(ox, topY, 1, 1, 14, 35, u, fill = palette.tone1, stroke = palette.tone3)
            // Beveled upper & lower wood panels
            drawBox(ox, topY, 3, 4, 10, 11, u, fill = palette.tone2, stroke = palette.tone3)
            drawPx(ox, topY, 4, 5, 8, 1, u, palette.tone3.copy(alpha = 0.65f))
            drawBox(ox, topY, 3, 19, 10, 13, u, fill = palette.tone2, stroke = palette.tone3)
            drawPx(ox, topY, 4, 20, 8, 1, u, palette.tone3.copy(alpha = 0.65f))
            // Peephole at 27u
            drawPx(ox, topY, 7, 9, 1, 1, u, palette.tone4)
            // Brass-style knob at 16u with Night-safe specular glint
            drawPx(ox, topY, 12, 19, 2, 2, u, palette.tone4)
            drawPx(ox, topY, 12, 19, 1, 1, u, if (palette.isNight) palette.lampGlow else palette.tone0)
        }
        // Inside doormat strip
        drawPx(ox, camera.floorY, 2, -1, 12, 1, u, palette.tone3)
    }

    private fun DrawScope.drawHomeKeyHookRack(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        activePalette: LcdPalette,
        keysHung: Boolean,
        animTimeSec: Float
    ) {
        val u = camera.u
        val ox = (centerX - 3f * u).roundToInt().toFloat()
        val topY = camera.yUp(25f)

        // Framed wooden wall key-hook rack (19u..25u, 7u wide; peg at exact 22u!)
        drawBox(ox, topY, 0, 0, 7, 6, u, fill = palette.tone2, stroke = palette.tone4)
        // Flush top shelf ledge (0..7, zero overlap with front door trim!) + postcard
        drawPx(ox, topY, 0, 0, 7, 1, u, palette.tone3)
        drawPx(ox, topY, 1, -2, 3, 2, u, palette.tone0)
        drawPx(ox, topY, 1, -2, 3, 1, u, palette.tone3)
        // 3 metal hook pegs at exact 22u (gy = 3 from 25u!)
        drawPx(ox, topY, 1, 3, 1, 1, u, palette.tone4)
        drawPx(ox, topY, 3, 3, 1, 1, u, palette.tone4) // center peg == (centerX, floorY - 22u)
        drawPx(ox, topY, 5, 3, 1, 1, u, palette.tone4)

        if (keysHung) {
            // Glinting Honda ADV 160 smart key fob hanging from exact center peg (full peak contrast!)
            drawPx(ox, topY, 3, 4, 1, 1, u, activePalette.tone3) // key ring
            drawPx(ox, topY, 2, 5, 3, 3, u, activePalette.tone4) // smart fob body
            drawPx(ox, topY, 3, 6, 1, 1, u, activePalette.tone0) // button highlight
            if (sin(animTimeSec * 3.5f) > 0.82f) {
                drawPx(ox, topY, 5, 5, 1, 1, u, activePalette.lampGlow)
            }
        }
    }

    private fun DrawScope.drawHomeKitchenWall(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (centerX - 12f * u).roundToInt().toFloat()
        val tileTopY = camera.yUp(28f)

        // Subway-tile backsplash (14u..28u, 25u wide, 4u x 2u running-bond tiles)
        drawPx(ox, tileTopY, 0, 0, 25, 14, u, palette.tone1)
        val grout = palette.tone2.copy(alpha = 0.65f)
        for (r in 0..14 step 2) {
            drawPx(ox, tileTopY, 0, r, 25, 1, u, grout)
            if (r < 14) {
                val stagger = if ((r / 2) % 2 == 0) 0 else 2
                var c = stagger
                while (c < 25) {
                    drawPx(ox, tileTopY, c, r + 1, 1, 1, u, grout)
                    c += 4
                }
            }
        }

        // Hanging Utensil Rail (22u..27u) with ladle, spatula & small skillet
        val railY = camera.yUp(26f)
        drawPx(ox, railY, 2, 0, 21, 1, u, palette.tone4)
        // Ladle
        drawPx(ox, railY, 5, 1, 1, 3, u, palette.tone4)
        drawPx(ox, railY, 4, 4, 2, 1, u, palette.tone3)
        // Spatula
        drawPx(ox, railY, 11, 1, 1, 3, u, palette.tone4)
        drawPx(ox, railY, 10, 4, 3, 2, u, palette.tone3)
        // Small hanging skillet
        drawPx(ox, railY, 17, 1, 1, 2, u, palette.tone4)
        drawBox(ox, railY, 16, 3, 3, 3, u, fill = palette.tone3, stroke = palette.tone4)

        // Upper Wooden Kitchen Shelf (28u..39u) with stacked plates, spice jars & bowl
        val shelfY = camera.yUp(30f)
        drawPx(ox, shelfY, 0, 0, 25, 1, u, rimHi(palette))
        drawPx(ox, shelfY, 0, 1, 25, 1, u, palette.tone4)
        drawPx(ox, shelfY, 3, 2, 2, 2, u, palette.tone4)
        drawPx(ox, shelfY, 20, 2, 2, 2, u, palette.tone4)
        // Stacked plates
        drawPx(ox, shelfY, 2, -1, 5, 1, u, palette.tone4)
        drawPx(ox, shelfY, 2, -2, 5, 1, u, rimHi(palette))
        drawPx(ox, shelfY, 3, -3, 4, 1, u, palette.tone4)
        drawPx(ox, shelfY, 3, -4, 4, 1, u, rimHi(palette))
        // Spice & tea jars with specular pixel
        drawBox(ox, shelfY, 9, -5, 3, 5, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, shelfY, 10, -4, 1, 1, u, rimHi(palette))
        drawBox(ox, shelfY, 13, -4, 3, 4, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(ox, shelfY, 14, -3, 1, 1, u, rimHi(palette))
        // Ceramic bowl
        drawBox(ox, shelfY, 18, -3, 5, 3, u, fill = palette.tone1, stroke = palette.tone4)
    }

    private fun DrawScope.drawHomeKitchenCounterAndStove(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        activePalette: LcdPalette,
        isCooking: Boolean,
        animTimeSec: Float
    ) {
        val u = camera.u
        val ox = (centerX - 12f * u).roundToInt().toFloat()
        val topY = camera.yUp(14f)

        // Floor contact shadow
        drawPx(ox, camera.floorY, 1, 0, 23, 1, u, palette.tone3.copy(alpha = 0.55f))

        // Left Half: Stove & Oven (0..13u, directly in front of Buddy at KITCHEN_STOVE_X facing left!)
        drawBox(ox, topY, 0, 0, 14, 14, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, topY, 0, 0, 14, 1, u, palette.tone4) // cooktop grate bar
        // 3 burner knobs
        drawPx(ox, topY, 2, 2, 2, 1, u, palette.tone4)
        drawPx(ox, topY, 6, 2, 2, 1, u, palette.tone4)
        drawPx(ox, topY, 10, 2, 2, 1, u, palette.tone4)
        // Recessed oven door window (soft warm lampGlow inside when cooking!)
        val ovenFill = if (isCooking) activePalette.lampGlow.copy(alpha = 0.45f) else palette.tone1
        drawBox(ox, topY, 2, 4, 10, 7, u, fill = ovenFill, stroke = palette.tone4)
        drawPx(ox, topY, 3, 5, 8, 1, u, palette.tone3) // oven handle bar

        // Right Half: Lower Kitchen Prep Counter & Cabinet (14..25u)
        drawBox(ox, topY, 14, 0, 11, 14, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, topY, 14, 0, 12, 1, u, rimHi(palette))
        drawPx(ox, topY, 14, 1, 12, 1, u, palette.tone4)
        drawBox(ox, topY, 16, 3, 7, 9, u, fill = palette.tone1, stroke = palette.tone3)
        drawPx(ox, topY, 17, 6, 1, 3, u, palette.tone4)

        // Whistling Stovetop Kettle (left burner)
        drawBox(ox, topY, 1, -3, 4, 3, u, fill = palette.tone1, stroke = palette.tone4)
        drawPx(ox, topY, 2, -4, 2, 1, u, palette.tone4) // handle
        drawPx(ox, topY, 0, -2, 1, 1, u, palette.tone4) // spout

        // Frying Skillet (right burner, reachable by Buddy's spatula at 15u..16u!)
        drawPx(ox, topY, 6, -2, 6, 2, u, palette.tone4)
        drawPx(ox, topY, 7, -2, 4, 1, u, palette.tone2)
        drawPx(ox, topY, 12, -2, 3, 1, u, palette.tone4) // skillet handle

        if (isCooking) {
            val flicker = sin(animTimeSec * 14f) > 0f
            drawPx(ox, topY, 7, 0, 4, 1, u, if (flicker) activePalette.lampGlow else activePalette.tone3)
            for (s in 0..2) {
                val rise = ((animTimeSec * 3.0f + s * 2.1f) % 6f).roundToInt()
                val sway = if (sin(animTimeSec * 4.5f + s * 2f) > 0f) 1 else 0
                drawPx(ox, topY, 7 + s + sway, -3 - rise, 1, 2, u, activePalette.tone3.copy(alpha = 0.78f))
            }
        }
    }

    private fun DrawScope.drawHomeWallArt(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (centerX - 4f * u).roundToInt().toFloat()
        val oy = camera.yUp(35f)
        drawBox(ox, oy, 0, 0, 8, 9, u, fill = palette.tone0, stroke = palette.tone4)
        val leafArt = arrayOf(
            "..34..",
            ".3234.",
            ".2423.",
            "..43..",
            "..4...",
            ".44..."
        )
        drawToneBitmap(ox + u, oy + 2f * u, leafArt, u, palette)
    }

    private fun DrawScope.drawHomeSofaBack(
        sofaX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (sofaX - 10f * u).roundToInt().toFloat()
        val floorY = camera.floorY

        // Floor contact shadow & short tapered wooden legs (0u..3u)
        drawPx(ox, floorY, 1, 0, 18, 1, u, palette.tone3.copy(alpha = 0.55f))
        drawPx(ox, floorY, 2, -3, 2, 3, u, palette.tone4)
        drawPx(ox, floorY, 16, -3, 2, 3, u, palette.tone4)

        // Tufted Cushioned Backrest (8u..17u) with 50% Bayer fabric upholstery weave
        drawBox(ox, floorY, 1, -17, 18, 10, u, fill = palette.tone2, stroke = palette.tone4)
        drawBayerDitherRect(
            left = ox + 2f * u,
            top = floorY - 16f * u,
            width = 16f * u,
            height = 8f * u,
            u = u,
            color = palette.tone3,
            level = 2,
            alpha = 0.60f
        )
        // Button tufts
        drawPx(ox, floorY, 6, -13, 1, 1, u, palette.tone4)
        drawPx(ox, floorY, 13, -13, 1, 1, u, palette.tone4)
        drawPx(ox, floorY, 2, -16, 16, 1, u, palette.tone1) // top fabric highlight

        // Two contrasting plump throw pillows tucked against left & right armrests
        drawBox(ox, floorY, 2, -13, 4, 5, u, fill = if (palette.isNight) palette.tone1 else palette.tone0, stroke = palette.tone4)
        drawPx(ox, floorY, 3, -11, 2, 1, u, palette.tone2)
        drawBox(ox, floorY, 13, -12, 4, 4, u, fill = palette.tone1, stroke = palette.tone4)
        drawPx(ox, floorY, 14, -10, 2, 1, u, palette.tone3)

        // Plush Seat Cushion (exact seat top at 8u: -8..-3!)
        drawBox(ox, floorY, 1, -8, 18, 5, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, floorY, 2, -8, 16, 1, u, palette.tone1)
        drawPx(ox, floorY, 10, -7, 1, 3, u, palette.tone3) // center cushion seam

        // Far Left & Far Right Rolled Armrests (0u..13u)
        drawBox(ox, floorY, 0, -13, 3, 10, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(ox, floorY, 1, -12, 1, 8, u, palette.tone2)
        drawBox(ox, floorY, 17, -12, 3, 9, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(ox, floorY, 18, -11, 1, 7, u, palette.tone2)
    }

    private fun DrawScope.drawHomeSofaForegroundArm(
        sofaX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (sofaX - 10f * u).roundToInt().toFloat()
        val floorY = camera.floorY
        // Draped cozy throw blanket corner & lower seat lip trimmed cleanly before Buddy's front shins!
        drawBox(ox, floorY, 0, -12, 3, 7, u, fill = palette.tone1, stroke = palette.tone4)
        drawPx(ox, floorY, 1, -10, 1, 4, u, palette.tone3)
        drawPx(ox, floorY, 2, -6, 9, 2, u, palette.tone3.copy(alpha = 0.55f))
    }

    private fun DrawScope.drawHomeCoffeeTable(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        activePalette: LcdPalette = palette,
        hasDinner: Boolean = false,
        animTimeSec: Float = 0f
    ) {
        val u = camera.u
        val ox = (centerX - 4f * u).roundToInt().toFloat()
        val floorY = camera.floorY

        drawPx(ox, floorY, 1, 0, 7, 1, u, palette.tone3.copy(alpha = 0.5f))
        // Splayed legs & lower shelf (0u..6u)
        drawPx(ox, floorY, 1, -5, 1, 5, u, palette.tone4)
        drawPx(ox, floorY, 7, -5, 1, 5, u, palette.tone4)
        drawPx(ox, floorY, 2, -2, 5, 1, u, palette.tone3)
        // Tabletop at 6u
        drawPx(ox, floorY, 0, -6, 9, 1, u, rimHi(palette))
        drawPx(ox, floorY, 0, -5, 9, 1, u, palette.tone4)

        if (hasDinner) {
            // Warm steaming dinner plate (left, closest to seated Buddy on sofa) + drink cup (right)
            drawPx(ox, floorY, 0, -7, 6, 1, u, activePalette.tone4)
            drawPx(ox, floorY, 1, -7, 4, 1, u, rimHi(activePalette))
            drawPx(ox, floorY, 1, -8, 4, 1, u, activePalette.tone3)
            drawPx(ox, floorY, 2, -9, 2, 1, u, activePalette.tone2)
            // Drink tumbler beside plate
            drawBox(ox, floorY, 6, -9, 3, 3, u, fill = rimHi(activePalette), stroke = activePalette.tone4)
            // Rising pixel steam wisps above warm dinner plate
            for (s in 0..1) {
                val rise = ((animTimeSec * 2.8f + s * 2.0f) % 4f).roundToInt()
                val sway = if (sin(animTimeSec * 4.5f + s * 2f) > 0f) 1 else 0
                drawPx(ox, floorY, 2 + s + sway, -10 - rise, 1, 1, u, activePalette.tone3.copy(alpha = 0.78f))
            }
        } else {
            // Tiny stacked book & coaster mug
            drawPx(ox, floorY, 1, -7, 4, 1, u, palette.tone3)
            drawPx(ox, floorY, 6, -8, 2, 2, u, palette.tone4)
            drawPx(ox, floorY, 6, -8, 1, 1, u, rimHi(palette))
        }
    }

    private fun DrawScope.drawHomeRetroTvConsole(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        activePalette: LcdPalette,
        tvActive: Boolean,
        animTimeSec: Float
    ) {
        val u = camera.u
        val ox = (centerX - 7f * u).roundToInt().toFloat()
        val floorY = camera.floorY
        val consoleTopY = camera.yUp(11f)

        // Floor shadow & slatted wooden media console (0u..11u, 14u wide)
        drawPx(ox, floorY, 1, 0, 12, 1, u, palette.tone3.copy(alpha = 0.55f))
        drawPx(ox, floorY, 1, -2, 2, 2, u, palette.tone4)
        drawPx(ox, floorY, 11, -2, 2, 2, u, palette.tone4)
        drawBox(ox, consoleTopY, 0, 0, 14, 9, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, consoleTopY, 1, 0, 12, 1, u, rimHi(palette))
        // Slatted cabinet doors
        for (c in 2..11 step 2) {
            drawPx(ox, consoleTopY, c, 2, 1, 6, u, palette.tone3)
        }
        drawPx(ox, consoleTopY, 7, 1, 1, 7, u, palette.tone4)

        // Retro Woodgrain CRT TV (11u..21u, 12u wide)
        val tvTopY = camera.yUp(21f)
        drawBox(ox, tvTopY, 1, 0, 12, 10, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(ox, tvTopY, 2, 1, 10, 1, u, palette.tone2)
        // Bunny-ear V antenna (21u..25u)
        drawPx(ox, tvTopY, 6, -1, 2, 1, u, palette.tone4)
        drawPx(ox, tvTopY, 5, -2, 1, 1, u, palette.tone4)
        drawPx(ox, tvTopY, 4, -3, 1, 1, u, palette.tone4)
        drawPx(ox, tvTopY, 3, -4, 1, 1, u, palette.tone3)
        drawPx(ox, tvTopY, 8, -2, 1, 1, u, palette.tone4)
        drawPx(ox, tvTopY, 9, -3, 1, 1, u, palette.tone4)
        drawPx(ox, tvTopY, 10, -4, 1, 1, u, palette.tone3)

        // CRT Screen (left 7u) + Speaker grille & rotary dials (right 3u)
        val screenColor = when {
            tvActive && activePalette.isNight -> activePalette.lampGlow.copy(alpha = 0.55f)
            tvActive -> activePalette.tone0
            else -> palette.tone1
        }
        drawBox(ox, tvTopY, 2, 2, 7, 6, u, fill = screenColor, stroke = palette.tone4)
        // Rotary dials & speaker grille on right bezel
        drawPx(ox, tvTopY, 10, 2, 1, 1, u, rimHi(palette))
        drawPx(ox, tvTopY, 10, 4, 1, 1, u, rimHi(palette))
        drawPx(ox, tvTopY, 10, 6, 2, 1, u, palette.tone4)
        drawPx(ox, tvTopY, 10, 8, 2, 1, u, palette.tone4)

        if (tvActive) {
            // Animated retro pixel game action on screen (full peak-contrast activePalette!)
            val heroX = 3 + (abs(sin(animTimeSec * 3.2f)) * 4f).roundToInt()
            val heroY = if (sin(animTimeSec * 7.5f) > 0.2f) 4 else 5
            drawPx(ox, tvTopY, heroX, heroY, 1, 1, u, activePalette.tone4)
            drawPx(ox, tvTopY, 3, 6, 5, 1, u, activePalette.tone3)
        } else {
            // Subtle off-screen glass glint
            drawPx(ox, tvTopY, 3, 3, 2, 1, u, palette.tone2)
        }
    }

    private fun DrawScope.drawHomeWardrobe(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        isOpen: Boolean
    ) {
        val u = camera.u
        val ox = (centerX - 8f * u).roundToInt().toFloat()
        val topY = camera.yUp(35f)

        drawPx(ox, camera.floorY, 1, 0, 14, 1, u, palette.tone3.copy(alpha = 0.55f))
        // Crown molding (33u..35u)
        drawPx(ox, topY, -1, 0, 18, 1, u, palette.tone4)
        drawPx(ox, topY, 0, 1, 16, 1, u, palette.tone3)
        // Main wardrobe body (16w x 33h, 0u..33u)
        drawBox(ox, topY, 0, 2, 16, 33, u, fill = palette.tone2, stroke = palette.tone4)

        // Bottom drawer (1u..6u)
        drawBox(ox, topY, 2, 28, 12, 5, u, fill = palette.tone1, stroke = palette.tone3)
        drawPx(ox, topY, 5, 30, 2, 1, u, palette.tone4)
        drawPx(ox, topY, 9, 30, 2, 1, u, palette.tone4)

        if (isOpen) {
            // Recessed open interior with clothing rod & multi-tone hanging shirts/pajamas!
            drawBox(ox, topY, 2, 4, 12, 23, u, fill = palette.tone0, stroke = palette.tone4)
            drawBayerDitherRect(ox + 3f * u, topY + 5f * u, 10f * u, 21f * u, u, palette.tone3, level = 1, alpha = 0.45f)
            drawPx(ox, topY, 3, 7, 10, 1, u, palette.tone4) // hanger rod
            // Hanging clothes
            drawBox(ox, topY, 3, 8, 3, 10, u, fill = palette.tone2, stroke = palette.tone4)
            drawBox(ox, topY, 6, 8, 3, 11, u, fill = palette.tone3, stroke = palette.tone4)
            drawBox(ox, topY, 9, 8, 4, 9, u, fill = palette.tone1, stroke = palette.tone4)
            drawPx(ox, topY, 10, 10, 2, 1, u, palette.tone3) // pajama stripe peeking out!
            drawPx(ox, topY, 10, 13, 2, 1, u, palette.tone3)
        } else {
            // Twin closed recessed wooden doors + vertical handles
            drawBox(ox, topY, 2, 4, 6, 23, u, fill = palette.tone1, stroke = palette.tone3)
            drawBox(ox, topY, 8, 4, 6, 23, u, fill = palette.tone1, stroke = palette.tone3)
            drawPx(ox, topY, 8, 3, 1, 24, u, palette.tone4) // door center seam
            drawPx(ox, topY, 6, 14, 1, 3, u, palette.tone4)
            drawPx(ox, topY, 10, 14, 1, 3, u, palette.tone4)
        }
    }

    private fun DrawScope.drawHomeBathroomMirror(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (centerX - 5f * u).roundToInt().toFloat()
        val topY = camera.yUp(29f)

        // Beveled wood-framed bathroom mirror (17u..29u, 10w x 12h)
        drawBox(ox, topY, 0, 0, 10, 12, u, fill = palette.tone2, stroke = palette.tone4)
        drawBox(ox, topY, 1, 1, 8, 10, u, fill = if (palette.isNight) palette.tone1 else palette.tone0, stroke = palette.tone3)
        // Night-safe diagonal glass reflection streaks
        val streakCol = if (palette.isNight) palette.tone2 else palette.tone1
        drawPx(ox, topY, 2, 3, 2, 1, u, streakCol)
        drawPx(ox, topY, 3, 4, 2, 1, u, streakCol)
        drawPx(ox, topY, 4, 5, 2, 1, u, streakCol)
        drawPx(ox, topY, 6, 8, 2, 1, u, if (palette.isNight) palette.tone3 else palette.tone2)
    }

    private fun DrawScope.drawHomeBathroomVanitySink(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val ox = (centerX - 6f * u).roundToInt().toFloat()
        val topY = camera.yUp(14f)

        drawPx(ox, camera.floorY, 1, 0, 10, 1, u, palette.tone3.copy(alpha = 0.55f))
        // Vanity cabinet (0u..13u, 12w)
        drawBox(ox, topY, 0, 1, 12, 13, u, fill = palette.tone2, stroke = palette.tone4)
        drawBox(ox, topY, 2, 3, 4, 8, u, fill = palette.tone1, stroke = palette.tone3)
        drawBox(ox, topY, 6, 3, 4, 8, u, fill = palette.tone1, stroke = palette.tone3)
        drawPx(ox, topY, 5, 6, 1, 2, u, palette.tone4)
        drawPx(ox, topY, 7, 6, 1, 2, u, palette.tone4)
        // Porcelain basin rim (13u..14u)
        drawPx(ox, topY, -1, 0, 14, 1, u, rimHi(palette))
        drawPx(ox, topY, -1, 1, 14, 1, u, palette.tone4)
        // Gooseneck faucet (14u..17u)
        drawPx(ox, topY, 6, -3, 1, 3, u, palette.tone4)
        drawPx(ox, topY, 4, -3, 2, 1, u, palette.tone4)
        drawPx(ox, topY, 4, -2, 1, 1, u, palette.tone3)
        // Toothbrush cup (14u..16u)
        drawBox(ox, topY, 9, -2, 2, 2, u, fill = rimHi(palette), stroke = palette.tone4)
        drawPx(ox, topY, 10, -3, 1, 1, u, palette.tone3)
    }

    private fun DrawScope.drawHomeNightstandAndLamp(
        centerX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        activePalette: LcdPalette,
        lampOn: Boolean
    ) {
        val u = camera.u
        val ox = (centerX - 4f * u).roundToInt().toFloat()
        val topY = camera.yUp(11f)

        drawPx(ox, camera.floorY, 1, 0, 6, 1, u, palette.tone3.copy(alpha = 0.55f))
        // 2-drawer wooden nightstand (0u..11u, 8w)
        drawBox(ox, topY, 0, 0, 8, 11, u, fill = palette.tone2, stroke = palette.tone4)
        drawPx(ox, topY, -1, 0, 10, 1, u, rimHi(palette))
        drawPx(ox, topY, -1, 1, 10, 1, u, palette.tone4)
        drawBox(ox, topY, 1, 2, 6, 4, u, fill = palette.tone1, stroke = palette.tone3)
        drawPx(ox, topY, 3, 4, 2, 1, u, palette.tone4)
        drawBox(ox, topY, 1, 6, 6, 4, u, fill = palette.tone1, stroke = palette.tone3)
        drawPx(ox, topY, 3, 8, 2, 1, u, palette.tone4)

        // Tiny bedside book resting on left corner
        drawPx(ox, topY, 0, -1, 3, 1, u, palette.tone3)

        // Ceramic Base (11u..14u) + Flared Pleated Lampshade (14u..19u)
        drawPx(ox, topY, 3, -1, 3, 1, u, palette.tone4)
        drawPx(ox, topY, 4, -3, 1, 2, u, palette.tone3)
        val shadeFill = if (lampOn) activePalette.lampGlow else palette.tone2
        val pleatColor = if (lampOn) activePalette.tone2 else palette.tone3
        drawPx(ox, topY, 2, -8, 5, 1, u, palette.tone4)
        drawPx(ox, topY, 1, -7, 7, 4, u, shadeFill)
        drawBox(ox, topY, 1, -7, 7, 4, u, fill = null, stroke = palette.tone4)
        // Pleat ribs
        drawPx(ox, topY, 3, -6, 1, 2, u, pleatColor)
        drawPx(ox, topY, 5, -6, 1, 2, u, pleatColor)
    }

    private fun DrawScope.drawHomeBedFrame(
        bedCenterX: Float,
        camera: DioramaCamera,
        palette: LcdPalette,
        drawFoldedBlanket: Boolean
    ) {
        val u = camera.u
        val ox = (bedCenterX - 11f * u).roundToInt().toFloat()
        val floorY = camera.floorY

        // Floor contact shadow under bed
        drawPx(ox, floorY, 1, 0, 20, 1, u, palette.tone3.copy(alpha = 0.55f))

        // Low Wooden Footboard on LEFT (0u..12u)
        drawBox(ox, floorY, 0, -12, 2, 12, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(ox, floorY, 0, -13, 2, 1, u, palette.tone4)

        // Slatted Wooden Headboard on RIGHT against wall (0u..20u)
        drawBox(ox, floorY, 19, -20, 3, 20, u, fill = palette.tone3, stroke = palette.tone4)
        drawPx(ox, floorY, 20, -19, 1, 10, u, palette.tone2)
        drawPx(ox, floorY, 19, -21, 3, 1, u, palette.tone4)

        // Wooden Bed Side Rail (3u..6u) + Legs
        drawBox(ox, floorY, 1, -6, 19, 3, u, fill = palette.tone3, stroke = palette.tone4)

        // Plush Mattress (exact mattress top at 9u: -9..-6!) — Night-safe soft linen fill
        val linenFill = if (palette.isNight) palette.tone1 else palette.tone0
        drawBox(ox, floorY, 2, -9, 17, 3, u, fill = linenFill, stroke = palette.tone4)
        drawPx(ox, floorY, 3, -8, 15, 1, u, if (palette.isNight) palette.tone2 else palette.tone1)

        // Plump Pillow on right side (9u..12u)
        drawBox(ox, floorY, 13, -12, 6, 3, u, fill = linenFill, stroke = palette.tone4)
        drawPx(ox, floorY, 14, -11, 4, 1, u, palette.tone2)

        if (drawFoldedBlanket) {
            // Neatly folded Bayer-dithered quilted blanket at foot of bed when Buddy is awake
            drawBox(ox, floorY, 2, -11, 10, 4, u, fill = palette.tone2, stroke = palette.tone4)
            drawBayerDitherRect(
                left = ox + 3f * u,
                top = floorY - 10f * u,
                width = 8f * u,
                height = 2f * u,
                u = u,
                color = palette.tone3,
                level = 2,
                alpha = 0.8f
            )
            // Turn-down crisp cuff edge (matches drawSleepingBuddyInBed polarity!)
            drawPx(ox, floorY, 11, -11, 1, 4, u, rimHi(palette))
        }
    }

    private fun DrawScope.drawBedroomMoonlightBeam(
        bedWinX: Float,
        camera: DioramaCamera,
        palette: LcdPalette
    ) {
        val u = camera.u
        val winBottomY = camera.yUp(21f)
        val totalH = (camera.floorY - winBottomY).coerceAtLeast(4f * u)
        val steps = (totalH / (2f * u)).toInt().coerceIn(4, 18)
        val stepH = totalH / steps
        for (i in 0 until steps) {
            val t = i.toFloat() / steps
            val left = (bedWinX - 9f * u - t * 14f * u).roundToInt().toFloat()
            val width = (16f * u + t * 4f * u).roundToInt().toFloat()
            val top = (winBottomY + i * stepH).roundToInt().toFloat()
            drawBayerDitherRect(
                left = left,
                top = top,
                width = width,
                height = stepH + 0.5f,
                u = u,
                color = palette.tone3,
                level = 1,
                alpha = 0.16f * (1f - t * 0.45f)
            )
        }
    }

    // -------------------------------------------------------------------------
    // SCENE 3: ENDLESS PROCEDURAL HONDA ADV 160 MOTORCYCLE COMMUTE (4-Layer)
    // -------------------------------------------------------------------------

    private val COMMUTE_OAK_TALL_BMP = arrayOf(
        ".....444444.....",
        "...4411222344...",
        "..411222233334..",
        ".41222333334334.",
        "4122333343333434",
        "4223334333433334",
        ".43333334333344.",
        "..44333333344...",
        "....44433444....",
        "......4344......",
        "......434.......",
        "......434.......",
        "......434.......",
        "......444.......",
        ".....44344......"
    )

    private val COMMUTE_OAK_MED_BMP = arrayOf(
        "....4444....",
        "..44122344..",
        ".4122233334.",
        "412233334334",
        "423333433334",
        ".4333433344.",
        "..4433344...",
        ".....44.....",
        ".....43.....",
        ".....43.....",
        ".....44.....",
        "....4444...."
    )

    private val COMMUTE_SEDAN_BMP = arrayOf(
        ".....44444444.......",
        "....4114011444......",
        "...411140111424.....",
        ".44444444444444444..",
        "4211111111111111124.",
        "42222222222222222244",
        "4334443333334443334.",
        "...414......414.....",
        "...444......444....."
    )

    private val COMMUTE_HATCH_BMP = arrayOf(
        "....444444444.......",
        "...41140111444......",
        "..4111401111424.....",
        ".4444444444444444...",
        "421111111111111124..",
        "4222222222222222244.",
        "433444333334443334..",
        "...414.....414......",
        "...444.....444......"
    )

    private val COMMUTE_SHRUB_BMP = arrayOf(
        "..444..44...",
        ".412344124..",
        "41223332334.",
        "43334333434."
    )

    private fun chunkHash(index: Int, seed: Int): Int {
        var h = index * 374761393 + seed * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return h xor (h ushr 16)
    }

    private fun chunkRoll(index: Int, seed: Int, bound: Int): Int {
        if (bound <= 1) return 0
        return (chunkHash(index, seed) and 0x7FFFFFFF) % bound
    }

    /**
     * Deterministic mid-roadside prop selector (`0..9`) that prevents consecutive chunks
     * from repeating the exact same roadside landmark, keeping the drive organically varied.
     */
    private fun resolveMidRoadsidePropType(chunkIdx: Int, seed: Int): Int {
        val raw = chunkRoll(chunkIdx, seed, 10)
        val prevRaw = chunkRoll(chunkIdx - 1, seed, 10)
        return if (raw == prevRaw) {
            (raw + 1 + chunkRoll(chunkIdx, seed + 17, 5)) % 10
        } else {
            raw
        }
    }

    private fun DrawScope.drawAdv160CommuteScene(
        stageRect: Rect,
        camera: DioramaCamera,
        palette: LcdPalette,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        animTimeSec: Float
    ) {
        val u = camera.u
        val floorY = camera.floorY
        val curbTopY = camera.yUp(12f)
        val roadTopY = camera.yUp(10f)
        val facingRight = buddyState.facingRight
        val travelSign = if (facingRight) 1.0 else -1.0
        val scrollSign = if (facingRight) -1f else 1f
        val roadSpeedU = 62.0
        val worldDistU = animTimeSec.toDouble() * roadSpeedU
        val routeSeed = if (facingRight) 0 else 7919
        val viewportWUnits = (stageRect.width / u).toDouble()

        val bgPalette = palette.decorPalette()
        val showEveningLights = !weather.isDaylight ||
            palette.isNight ||
            buddyState.phase == DailyPhase.MOTORCYCLE_COMMUTE_HOME

        // 0) 5-Tone Open Sky + Live Weather Backdrop (receded bgPalette)
        drawExteriorSkyBackdrop(
            stageRect = stageRect,
            skyBottomY = curbTopY,
            u = u,
            weather = weather,
            palette = bgPalette,
            animTimeSec = animTimeSec
        )

        // 1) LAYER 1: Endless Far Horizon (0.14x parallax, chunkW = 52u)
        drawCommuteFarHorizonLayer(
            stageRect = stageRect,
            curbTopY = curbTopY,
            u = u,
            worldDistU = worldDistU,
            travelSign = travelSign,
            viewportWUnits = viewportWUnits,
            routeSeed = routeSeed,
            bgPalette = bgPalette,
            activePalette = palette,
            showEveningLights = showEveningLights,
            animTimeSec = animTimeSec
        )

        // 25% Bayer atmospheric mist softly separating Far Horizon from Mid Roadside
        drawBayerDitherRect(
            left = stageRect.left,
            top = curbTopY - 7f * u,
            width = stageRect.width,
            height = 7f * u,
            u = u,
            color = bgPalette.tone1,
            level = 1,
            alpha = 0.50f
        )

        // 2) LAYER 2: Endless Mid Roadside Neighborhood & Nature (0.55x parallax, chunkW = 42u)
        drawCommuteMidRoadsideLayer(
            stageRect = stageRect,
            curbTopY = curbTopY,
            u = u,
            worldDistU = worldDistU,
            travelSign = travelSign,
            viewportWUnits = viewportWUnits,
            routeSeed = routeSeed,
            bgPalette = bgPalette,
            activePalette = palette,
            showEveningLights = showEveningLights,
            animTimeSec = animTimeSec
        )

        // 3) LAYER 3: Endless Near Curb Props & Streetlights (0.92x parallax, chunkW = 46u, ±9u jitter)
        drawCommuteNearCurbLayer(
            stageRect = stageRect,
            curbTopY = curbTopY,
            roadTopY = roadTopY,
            u = u,
            worldDistU = worldDistU,
            travelSign = travelSign,
            viewportWUnits = viewportWUnits,
            routeSeed = routeSeed,
            bgPalette = bgPalette,
            activePalette = palette,
            showEveningLights = showEveningLights
        )

        // 4) LAYER 4: Endless Asphalt Road, Sidewalk Curb, Crosswalks & Pavement Details (1.0x speed)
        drawCommuteAsphaltAndCurbLayer(
            stageRect = stageRect,
            camera = camera,
            curbTopY = curbTopY,
            roadTopY = roadTopY,
            floorY = floorY,
            u = u,
            worldDistU = worldDistU,
            travelSign = travelSign,
            viewportWUnits = viewportWUnits,
            routeSeed = routeSeed,
            bgPalette = bgPalette
        )

        // 5) HERO FOREGROUND: Honda ADV 160 Adventure Scooter + Helmeted Buddy (full peak-contrast palette!)
        val bikeCenterX = (stageRect.left + stageRect.width * buddyState.normalizedX.coerceIn(0.32f, 0.68f))
            .roundToInt()
            .toFloat()
        val suspensionBobU = sin(animTimeSec * 15f) * 0.45f + sin(animTimeSec * 29f) * 0.18f
        drawHondaAdv160(
            centerX = bikeCenterX,
            groundY = floorY + u,
            u = u,
            facingRight = facingRight,
            wheelSpinRad = animTimeSec * 18f,
            suspensionBobU = suspensionBobU,
            withRider = true,
            kickstandDown = false,
            headlightOn = showEveningLights,
            animTimeSec = animTimeSec,
            palette = palette
        )

        // 6) Foreground Pixel-Snapped Precipitation Over Road
        if (weather.weatherCondition == WeatherCondition.RAIN ||
            weather.weatherCondition == WeatherCondition.THUNDERSTORM
        ) {
            val count = if (weather.weatherCondition == WeatherCondition.THUNDERSTORM) 22 else 14
            for (r in 0 until count) {
                val p = (animTimeSec * 2.1f + r * 0.17f) % 1f
                val rx = (stageRect.left + ((r * 59f * u + animTimeSec * 84f * scrollSign) % stageRect.width + stageRect.width) % stageRect.width)
                    .roundToInt().toFloat()
                val ry = (stageRect.top + p * (floorY - stageRect.top)).roundToInt().toFloat()
                val dx = if (scrollSign < 0f) -1 else 1
                drawPx(rx, ry, 0, 0, 1, 2, u, palette.tone4.copy(alpha = 0.62f))
                drawPx(rx, ry, dx, 2, 1, 2, u, palette.tone3.copy(alpha = 0.55f))
            }
        } else if (weather.weatherCondition == WeatherCondition.SNOW) {
            for (s in 0 until 16) {
                val p = (animTimeSec * 0.55f + s * 0.21f) % 1f
                val sx = (stageRect.left + ((s * 53f * u + animTimeSec * 28f * scrollSign) % stageRect.width + stageRect.width) % stageRect.width)
                    .roundToInt().toFloat()
                val sy = (stageRect.top + p * (floorY - stageRect.top)).roundToInt().toFloat()
                drawPx(sx, sy, 0, 0, 1, 1, u, palette.tone4.copy(alpha = 0.75f))
            }
        }
    }

    // -------------------------------------------------------------------------
    // Commute Layer 1: Endless Far Horizon (0.14x parallax, chunkW = 52u)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawCommuteFarHorizonLayer(
        stageRect: Rect,
        curbTopY: Float,
        u: Float,
        worldDistU: Double,
        travelSign: Double,
        viewportWUnits: Double,
        routeSeed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean,
        animTimeSec: Float
    ) {
        val parallax = 0.14
        val chunkW = 52.0
        val camLeftU = travelSign * worldDistU * parallax
        val firstChunk = floor(camLeftU / chunkW).toInt() - 1
        val lastChunk = floor((camLeftU + viewportWUnits) / chunkW).toInt() + 1
        val seed = 11 + routeSeed

        for (chunkIdx in firstChunk..lastChunk) {
            val ox = (stageRect.left + ((chunkIdx.toDouble() * chunkW - camLeftU) * u).toFloat())
                .roundToInt().toFloat()
            when (chunkRoll(chunkIdx, seed, 10)) {
                0, 1, 2 -> drawFarSkyscraperCluster(
                    ox = ox,
                    baseY = curbTopY,
                    u = u,
                    chunkIdx = chunkIdx,
                    seed = seed,
                    bgPalette = bgPalette,
                    activePalette = activePalette,
                    showEveningLights = showEveningLights,
                    animTimeSec = animTimeSec
                )

                3, 4 -> drawFarMidriseCondos(
                    ox = ox,
                    baseY = curbTopY,
                    u = u,
                    chunkIdx = chunkIdx,
                    seed = seed,
                    bgPalette = bgPalette,
                    activePalette = activePalette,
                    showEveningLights = showEveningLights
                )

                5, 6 -> drawFarRollingMountain(
                    ox = ox,
                    baseY = curbTopY,
                    u = u,
                    chunkIdx = chunkIdx,
                    seed = seed,
                    bgPalette = bgPalette
                )

                7, 8 -> {
                    if (chunkRoll(chunkIdx, seed + 5, 2) == 0) {
                        drawFarSuspensionBridge(
                            ox = ox,
                            baseY = curbTopY,
                            u = u,
                            chunkIdx = chunkIdx,
                            seed = seed,
                            bgPalette = bgPalette,
                            activePalette = activePalette,
                            showEveningLights = showEveningLights,
                            animTimeSec = animTimeSec
                        )
                    } else {
                        drawFarRadioCellTower(
                            ox = ox,
                            baseY = curbTopY,
                            u = u,
                            chunkIdx = chunkIdx,
                            seed = seed,
                            bgPalette = bgPalette,
                            activePalette = activePalette,
                            showEveningLights = showEveningLights,
                            animTimeSec = animTimeSec
                        )
                    }
                }

                else -> {
                    // Open sky horizon breather with a gentle low treeline rim
                    val ridgeH = 3 + chunkRoll(chunkIdx, seed + 23, 4)
                    drawPx(ox, curbTopY, 2, -ridgeH, 46, ridgeH, u, bgPalette.tone2.copy(alpha = 0.36f))
                    drawPx(ox, curbTopY, 8, -ridgeH - 1, 20, 1, u, bgPalette.tone2.copy(alpha = 0.28f))
                }
            }
        }
    }

    private fun DrawScope.drawFarSkyscraperCluster(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean,
        animTimeSec: Float
    ) {
        val count = 2 + chunkRoll(chunkIdx, seed + 3, 2)
        val bodyFill = bgPalette.tone2.copy(alpha = 0.58f)
        val crownFill = bgPalette.tone3.copy(alpha = 0.56f)
        val shadowRib = bgPalette.tone3.copy(alpha = 0.34f)
        var cursorX = 1 + chunkRoll(chunkIdx, seed + 7, 4)

        for (t in 0 until count) {
            val subSeed = seed + 31 * (t + 1)
            val tw = 12 + chunkRoll(chunkIdx, subSeed, 7)
            val th = 22 + chunkRoll(chunkIdx, subSeed + 3, 23) // 22u..44u
            drawPx(ox, baseY, cursorX, -th, tw, th, u, bodyFill)
            drawPx(ox, baseY, cursorX, -th, tw, 1, u, crownFill)
            // Vertical glass rib shading on right third
            drawPx(ox, baseY, cursorX + tw - 3, -th + 1, 3, th - 1, u, shadowRib)

            // Stepped crown & optional spire antenna
            val crownStyle = chunkRoll(chunkIdx, subSeed + 5, 3)
            if (crownStyle == 0 && tw >= 14) {
                val cw = tw - 6
                drawPx(ox, baseY, cursorX + 3, -th - 3, cw, 3, u, bodyFill)
                drawPx(ox, baseY, cursorX + 3, -th - 3, cw, 1, u, crownFill)
                val spireH = 4 + chunkRoll(chunkIdx, subSeed + 9, 5)
                val spireX = cursorX + tw / 2
                drawPx(ox, baseY, spireX, -th - 3 - spireH, 1, spireH, u, crownFill)
                if (showEveningLights && sin(animTimeSec * 3.1f + chunkIdx + t * 2f) > 0.15f) {
                    drawPx(ox, baseY, spireX, -th - 4 - spireH, 1, 1, u, activePalette.lampGlow)
                }
            } else if (crownStyle == 1) {
                // Slanted architectural roofline
                drawPx(ox, baseY, cursorX + 2, -th - 2, tw - 4, 2, u, crownFill)
            }

            // Hash-varied lit office windows at dusk/night
            if (showEveningLights) {
                var wy = 3
                while (wy < th - 4) {
                    var wx = 2
                    while (wx < tw - 3) {
                        val winRoll = chunkRoll(chunkIdx * 17 + wy * 5 + wx, subSeed + 13, 6)
                        if (winRoll == 0) {
                            drawPx(ox, baseY, cursorX + wx, -th + wy, 2, 1, u, activePalette.lampGlow.copy(alpha = 0.72f))
                        } else if (winRoll == 1) {
                            drawPx(ox, baseY, cursorX + wx, -th + wy, 2, 1, u, bgPalette.tone3.copy(alpha = 0.65f))
                        }
                        wx += 4
                    }
                    wy += 3
                }
            }
            cursorX += tw - 2 + chunkRoll(chunkIdx, subSeed + 19, 4)
        }
    }

    private fun DrawScope.drawFarMidriseCondos(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean
    ) {
        val blockCount = 2 + chunkRoll(chunkIdx, seed + 41, 2)
        val bodyFill = bgPalette.tone2.copy(alpha = 0.54f)
        val trimFill = bgPalette.tone3.copy(alpha = 0.52f)
        var cursorX = 2

        for (b in 0 until blockCount) {
            val subSeed = seed + 47 * (b + 1)
            val bw = 13 + chunkRoll(chunkIdx, subSeed, 7)
            val bh = 14 + chunkRoll(chunkIdx, subSeed + 3, 13) // 14u..26u
            drawPx(ox, baseY, cursorX, -bh, bw, bh, u, bodyFill)
            drawPx(ox, baseY, cursorX, -bh, bw, 1, u, trimFill)

            // Rooftop water tank or stair penthouse
            if (chunkRoll(chunkIdx, subSeed + 7, 2) == 0) {
                drawPx(ox, baseY, cursorX + 3, -bh - 3, 4, 2, u, trimFill)
                drawPx(ox, baseY, cursorX + 3, -bh - 1, 1, 1, u, trimFill)
                drawPx(ox, baseY, cursorX + 6, -bh - 1, 1, 1, u, trimFill)
            } else {
                drawPx(ox, baseY, cursorX + bw - 6, -bh - 2, 4, 2, u, bodyFill)
            }

            // Horizontal floor bands + scattered warm evening windows
            var wy = 3
            while (wy < bh - 3) {
                drawPx(ox, baseY, cursorX + 1, -bh + wy + 1, bw - 2, 1, u, bgPalette.tone3.copy(alpha = 0.22f))
                if (showEveningLights) {
                    var wx = 2
                    while (wx < bw - 3) {
                        val r = chunkRoll(chunkIdx * 13 + wy * 7 + wx, subSeed + 11, 5)
                        if (r == 0) {
                            drawPx(ox, baseY, cursorX + wx, -bh + wy, 2, 1, u, activePalette.lampGlow.copy(alpha = 0.65f))
                        } else if (r == 1) {
                            drawPx(ox, baseY, cursorX + wx, -bh + wy, 2, 1, u, bgPalette.tone3.copy(alpha = 0.55f))
                        }
                        wx += 4
                    }
                }
                wy += 3
            }
            cursorX += bw + 1 + chunkRoll(chunkIdx, subSeed + 15, 3)
        }
    }

    private fun DrawScope.drawFarRollingMountain(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette
    ) {
        val peakH = 12 + chunkRoll(chunkIdx, seed + 61, 11) // 12u..22u
        val peakCenter = 20 + chunkRoll(chunkIdx, seed + 67, 15)
        val halfSpan = 26 + chunkRoll(chunkIdx, seed + 71, 8)
        val hillFill = bgPalette.tone2.copy(alpha = 0.48f)
        val ridgeHi = bgPalette.tone3.copy(alpha = 0.52f)

        // Stepped triangular/parabolic pixel mountain silhouette
        for (row in 0 until peakH) {
            val t = row.toFloat() / peakH.toFloat()
            val spanHalf = ((1f - t * t * 0.85f) * halfSpan).roundToInt().coerceAtLeast(2)
            val leftGx = peakCenter - spanHalf
            val widthGx = spanHalf * 2
            drawPx(ox, baseY, leftGx, -row - 1, widthGx, 1, u, hillFill)
            // Crisp sun/moonward ridge edge highlight
            drawPx(ox, baseY, leftGx, -row - 1, 2, 1, u, ridgeHi)
        }

        // Secondary overlapping foothill shoulder for organic depth
        val subPeakH = (peakH * 0.58f).roundToInt().coerceAtLeast(7)
        val subCenter = if (peakCenter > 26) peakCenter - 16 else peakCenter + 16
        val subHalf = 16
        for (row in 0 until subPeakH) {
            val t = row.toFloat() / subPeakH.toFloat()
            val wHalf = ((1f - t * 0.9f) * subHalf).roundToInt().coerceAtLeast(2)
            drawPx(ox, baseY, subCenter - wHalf, -row - 1, wHalf * 2, 1, u, bgPalette.tone2.copy(alpha = 0.60f))
        }
    }

    private fun DrawScope.drawFarSuspensionBridge(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean,
        animTimeSec: Float
    ) {
        val steel = bgPalette.tone3.copy(alpha = 0.62f)
        val cable = bgPalette.tone2.copy(alpha = 0.65f)
        val towerH = 26 + chunkRoll(chunkIdx, seed + 79, 7)
        val deckElev = 11
        val leftTowerX = 8
        val rightTowerX = 42

        // Twin tapered bridge pylons + crossbeams
        for (tx in intArrayOf(leftTowerX, rightTowerX)) {
            drawPx(ox, baseY, tx, -towerH, 2, towerH, u, steel)
            drawPx(ox, baseY, tx - 1, -deckElev, 4, deckElev, u, steel)
            drawPx(ox, baseY, tx - 1, -towerH + 3, 4, 1, u, steel)
            drawPx(ox, baseY, tx - 1, -towerH + 9, 4, 1, u, steel)
            if (showEveningLights) {
                drawPx(ox, baseY, tx, -towerH - 1, 1, 1, u, activePalette.lampGlow.copy(alpha = 0.8f))
            }
        }

        // Horizontal bridge deck girder spanning the full chunk
        drawPx(ox, baseY, -4, -deckElev, 60, 2, u, steel)
        drawPx(ox, baseY, -4, -deckElev - 1, 60, 1, u, cable)

        // Parabolic main suspension cables + vertical suspender ticks
        val span = (rightTowerX - leftTowerX).toFloat()
        for (gx in leftTowerX..rightTowerX step 2) {
            val t = (gx - leftTowerX) / span
            val sag = 4f * t * (1f - t) * (towerH - deckElev - 3)
            val cy = (-towerH + 2 + sag).roundToInt()
            drawPx(ox, baseY, gx, cy, 2, 1, u, steel)
            if (gx % 4 == 0 && cy < -deckElev - 1) {
                drawPx(ox, baseY, gx, cy + 1, 1, -deckElev - 1 - cy, u, cable)
            }
        }
        // Backstay approach cables outside towers
        for (s in 1..6) {
            val drop = (s * (towerH - deckElev) / 6f).roundToInt()
            drawPx(ox, baseY, leftTowerX - s * 2, -towerH + 2 + drop, 2, 1, u, cable)
            drawPx(ox, baseY, rightTowerX + s * 2, -towerH + 2 + drop, 2, 1, u, cable)
        }

        // Distant gliding traffic pinprick light on bridge deck at night
        if (showEveningLights) {
            val carPos = (((animTimeSec * 7f + chunkIdx * 13f) % 52f) + 52f) % 52f
            drawPx(ox, baseY, carPos.roundToInt(), -deckElev - 1, 2, 1, u, activePalette.lampGlow)
        }
    }

    private fun DrawScope.drawFarRadioCellTower(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean,
        animTimeSec: Float
    ) {
        val steel = bgPalette.tone3.copy(alpha = 0.65f)
        val hillFill = bgPalette.tone2.copy(alpha = 0.50f)
        val cx = 22 + chunkRoll(chunkIdx, seed + 83, 10)
        val towerH = 30 + chunkRoll(chunkIdx, seed + 89, 10) // 30u..39u

        // Low distant hillock beneath tower
        for (r in 0 until 6) {
            val hw = 14 - r * 2
            drawPx(ox, baseY, cx - hw, -r - 1, hw * 2, 1, u, hillFill)
        }

        // Tapered lattice A-frame steel legs & cross-braces
        val topY = -towerH
        for (step in 0 until (towerH - 5) step 2) {
            val t = step.toFloat() / (towerH - 5).toFloat()
            val halfW = (1f + (1f - t) * 4.5f).roundToInt()
            val gy = -6 - step
            drawPx(ox, baseY, cx - halfW, gy, 1, 2, u, steel)
            drawPx(ox, baseY, cx + halfW, gy, 1, 2, u, steel)
            if (step % 6 == 0) {
                drawPx(ox, baseY, cx - halfW, gy, halfW * 2 + 1, 1, u, steel)
            }
        }
        // Spire tip & microwave dish drums
        drawPx(ox, baseY, cx, topY - 4, 1, 6, u, steel)
        drawPx(ox, baseY, cx - 3, topY + 4, 2, 2, u, steel)
        drawPx(ox, baseY, cx + 2, topY + 7, 2, 2, u, steel)
        if (showEveningLights && sin(animTimeSec * 2.8f + chunkIdx * 1.7f) > 0f) {
            drawPx(ox, baseY, cx, topY - 5, 1, 1, u, activePalette.lampGlow)
        }
    }

    // -------------------------------------------------------------------------
    // Commute Layer 2: Endless Mid Roadside (0.55x parallax, chunkW = 42u)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawCommuteMidRoadsideLayer(
        stageRect: Rect,
        curbTopY: Float,
        u: Float,
        worldDistU: Double,
        travelSign: Double,
        viewportWUnits: Double,
        routeSeed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean,
        animTimeSec: Float
    ) {
        val parallax = 0.55
        val chunkW = 42.0
        val camLeftU = travelSign * worldDistU * parallax
        val firstChunk = floor(camLeftU / chunkW).toInt() - 1
        val lastChunk = floor((camLeftU + viewportWUnits) / chunkW).toInt() + 1
        val seed = 29 + routeSeed

        // Pass 1: Continuous sagging catenary pixel power lines linking nearby utility poles
        val wireColor = bgPalette.tone3.copy(alpha = 0.55f)
        for (chunkIdx in (firstChunk - 4)..lastChunk) {
            if (resolveMidRoadsidePropType(chunkIdx, seed) != 7) continue
            val jitterA = chunkRoll(chunkIdx, seed + 2, 9) - 4
            val poleWorldA = chunkIdx.toDouble() * chunkW + 20.0 + jitterA
            // Find next utility pole within 1..4 chunks to connect smoothly
            var nextPoleChunk: Int? = null
            for (d in 1..4) {
                if (resolveMidRoadsidePropType(chunkIdx + d, seed) == 7) {
                    nextPoleChunk = chunkIdx + d
                    break
                }
            }
            if (nextPoleChunk != null) {
                val jitterB = chunkRoll(nextPoleChunk, seed + 2, 9) - 4
                val poleWorldB = nextPoleChunk.toDouble() * chunkW + 20.0 + jitterB
                val ax = stageRect.left + ((poleWorldA - camLeftU) * u).toFloat()
                val bx = stageRect.left + ((poleWorldB - camLeftU) * u).toFloat()
                if (bx >= stageRect.left - 8f * u && ax <= stageRect.right + 8f * u) {
                    drawSaggingPixelWire(ax, curbTopY - 29f * u, bx, curbTopY - 29f * u, sagU = 3.5f, u = u, color = wireColor)
                    drawSaggingPixelWire(ax, curbTopY - 26f * u, bx, curbTopY - 26f * u, sagU = 4.5f, u = u, color = wireColor)
                }
            }
        }

        // Pass 2: Varied roadside landmarks, buildings, trees & neighborhood props
        for (chunkIdx in firstChunk..lastChunk) {
            val jitterU = chunkRoll(chunkIdx, seed + 2, 9) - 4
            val ox = (stageRect.left + ((chunkIdx.toDouble() * chunkW + jitterU - camLeftU) * u).toFloat())
                .roundToInt().toFloat()

            when (resolveMidRoadsidePropType(chunkIdx, seed)) {
                0 -> drawRoadsideCafeStorefront(ox, curbTopY, u, chunkIdx, seed, bgPalette, activePalette, showEveningLights)
                1 -> drawRoadsideTownhouse(ox, curbTopY, u, chunkIdx, seed, bgPalette, activePalette, showEveningLights)
                2 -> drawRoadsideBusStop(ox, curbTopY, u, bgPalette, activePalette, showEveningLights)
                3 -> drawRoadsideOakTreeCluster(ox, curbTopY, u, chunkIdx, seed, bgPalette)
                4 -> drawRoadsidePalmTree(ox, curbTopY, u, chunkIdx, seed, bgPalette, animTimeSec)
                5 -> drawRoadsideBillboardOrGantry(ox, curbTopY, u, chunkIdx, seed, bgPalette, activePalette, showEveningLights)
                6 -> drawRoadsideFenceOrGardenWall(ox, curbTopY, u, chunkIdx, seed, bgPalette)
                7 -> drawRoadsideUtilityPole(ox, curbTopY, u, bgPalette)
                8 -> drawRoadsideParkedCar(ox, curbTopY, u, chunkIdx, seed, bgPalette)
                else -> drawRoadsideParkStretch(ox, curbTopY, u, chunkIdx, seed, bgPalette)
            }
        }
    }

    private fun DrawScope.drawSaggingPixelWire(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        sagU: Float,
        u: Float,
        color: Color
    ) {
        val spanPx = (x2 - x1).coerceAtLeast(1f)
        val steps = (spanPx / (4f * u)).toInt().coerceIn(8, 28)
        for (s in 0 until steps) {
            val t0 = s.toFloat() / steps
            val t1 = (s + 1).toFloat() / steps
            val tm = (t0 + t1) * 0.5f
            val sx0 = (x1 + spanPx * t0).roundToInt().toFloat()
            val sx1 = (x1 + spanPx * t1).roundToInt().toFloat()
            val sagPx = (4f * tm * (1f - tm) * sagU * u).roundToInt().toFloat()
            val sy = (y1 + (y2 - y1) * tm + sagPx).roundToInt().toFloat()
            drawRect(
                color = color,
                topLeft = Offset(sx0, sy),
                size = Size((sx1 - sx0).coerceAtLeast(1f), max(1f, u * 0.7f))
            )
        }
    }

    private fun DrawScope.drawRoadsideCafeStorefront(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean
    ) {
        val bh = 22 + chunkRoll(chunkIdx, seed + 5, 4) // 22u..25u
        val bw = 26
        val sx = 7 // centered inside 42u chunk

        // Main building facade
        drawBox(ox, baseY, sx, -bh, bw, bh, u, fill = bgPalette.tone1, stroke = bgPalette.tone4)
        drawPx(ox, baseY, sx - 1, -bh, bw + 2, 2, u, bgPalette.tone3) // cornice trim
        drawPx(ox, baseY, sx - 1, -bh, bw + 2, 1, u, bgPalette.tone4)

        // Rooftop signboard ("CAFE", "MART", or "24H")
        val signLabel = when (chunkRoll(chunkIdx, seed + 11, 3)) {
            0 -> "CAFE"
            1 -> "MART"
            else -> "24H"
        }
        drawBox(ox, baseY, sx + 4, -bh - 6, 18, 6, u, fill = if (showEveningLights) activePalette.tone0 else bgPalette.tone2, stroke = bgPalette.tone4)
        val textPx = (u * 0.58f).coerceIn(1.0f, 6.0f)
        val textW = measurePixelTextWidth(signLabel, textPx)
        drawPixelText(
            text = signLabel,
            left = (ox + (sx + 13) * u - textW * 0.5f).roundToInt().toFloat(),
            top = (baseY - (bh + 3) * u - 2.5f * textPx).roundToInt().toFloat(),
            px = textPx,
            color = if (showEveningLights) activePalette.tone4 else bgPalette.tone4
        )

        // Striped Pixel Awning across front (12u..16u)
        val awningTop = -15
        drawBox(ox, baseY, sx - 1, awningTop, bw + 2, 4, u, fill = bgPalette.tone2, stroke = bgPalette.tone4)
        for (stripe in 0 until bw step 4) {
            drawPx(ox, baseY, sx + stripe, awningTop + 1, 2, 3, u, bgPalette.tone3)
            drawPx(ox, baseY, sx + stripe + 2, awningTop + 1, 2, 3, u, bgPalette.tone0)
        }
        // Scalloped awning drip edge
        for (c in 0 until bw step 2) {
            drawPx(ox, baseY, sx + c, awningTop + 4, 1, 1, u, bgPalette.tone4)
        }

        // Glowing wide storefront display window (left) + entry door (right)
        val winFill = if (showEveningLights) {
            if (activePalette.isNight) activePalette.lampGlow.copy(alpha = 0.62f) else activePalette.lampGlow
        } else {
            bgPalette.tone0
        }
        drawBox(ox, baseY, sx + 2, -10, 13, 8, u, fill = winFill, stroke = bgPalette.tone4)
        // Interior display jars / counter silhouette inside window
        drawPx(ox, baseY, sx + 4, -5, 9, 2, u, bgPalette.tone3.copy(alpha = 0.55f))
        drawPx(ox, baseY, sx + 5, -7, 2, 2, u, bgPalette.tone4.copy(alpha = 0.45f))
        drawPx(ox, baseY, sx + 9, -7, 2, 2, u, bgPalette.tone4.copy(alpha = 0.45f))

        // Side entry door
        drawBox(ox, baseY, sx + 17, -11, 7, 11, u, fill = bgPalette.tone2, stroke = bgPalette.tone4)
        drawBox(ox, baseY, sx + 18, -10, 5, 5, u, fill = winFill, stroke = bgPalette.tone3)
        drawPx(ox, baseY, sx + 22, -4, 1, 2, u, bgPalette.tone4)
    }

    private fun DrawScope.drawRoadsideTownhouse(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean
    ) {
        val stories = 2 + chunkRoll(chunkIdx, seed + 13, 2) // 2 or 3 stories
        val bh = if (stories == 3) 34 else 27
        val bw = 24
        val sx = 8

        drawBox(ox, baseY, sx, -bh, bw, bh, u, fill = bgPalette.tone1, stroke = bgPalette.tone4)
        // Stepped roof parapet / eaves
        drawPx(ox, baseY, sx - 1, -bh - 1, bw + 2, 2, u, bgPalette.tone3)
        drawPx(ox, baseY, sx - 1, -bh - 1, bw + 2, 1, u, bgPalette.tone4)

        // Ground floor doorway + planter + small window
        drawBox(ox, baseY, sx + 2, -10, 6, 10, u, fill = bgPalette.tone3, stroke = bgPalette.tone4)
        drawPx(ox, baseY, sx + 6, -5, 1, 1, u, bgPalette.tone0)
        drawBox(ox, baseY, sx + 11, -9, 10, 6, u, fill = bgPalette.tone2, stroke = bgPalette.tone4)

        // Upper story windows + 2nd-floor balcony railing
        val floorOffsets = if (stories == 3) intArrayOf(-20, -30) else intArrayOf(-21)
        for ((idx, fy) in floorOffsets.withIndex()) {
            for (w in 0..1) {
                val wx = sx + 3 + w * 11
                val lit = showEveningLights && chunkRoll(chunkIdx * 7 + idx * 3 + w, seed + 19, 3) != 0
                val wFill = when {
                    lit && activePalette.isNight -> activePalette.lampGlow.copy(alpha = 0.60f)
                    lit -> activePalette.lampGlow
                    else -> bgPalette.tone2
                }
                drawBox(ox, baseY, wx, fy, 7, 7, u, fill = wFill, stroke = bgPalette.tone4)
                drawPx(ox, baseY, wx + 3, fy + 1, 1, 5, u, bgPalette.tone4)
                drawPx(ox, baseY, wx + 1, fy + 3, 5, 1, u, bgPalette.tone4)
            }
        }

        // 2nd-floor wrought-iron balcony railing across middle band
        val balY = -14
        drawPx(ox, baseY, sx + 1, balY, bw - 2, 1, u, bgPalette.tone4)
        drawPx(ox, baseY, sx + 1, balY + 3, bw - 2, 1, u, bgPalette.tone4)
        for (r in 2 until bw - 2 step 3) {
            drawPx(ox, baseY, sx + r, balY + 1, 1, 2, u, bgPalette.tone3)
        }
        // Wall-mounted AC unit tucked beside balcony
        drawBox(ox, baseY, sx + bw - 6, -12, 4, 3, u, fill = bgPalette.tone2, stroke = bgPalette.tone4)
    }

    private fun DrawScope.drawRoadsideBusStop(
        ox: Float,
        baseY: Float,
        u: Float,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean
    ) {
        val sx = 8
        // Sloped cantilever roof canopy (14u..16u)
        drawPx(ox, baseY, sx, -16, 20, 2, u, bgPalette.tone4)
        drawPx(ox, baseY, sx + 1, -15, 18, 1, u, bgPalette.tone2)
        // Twin steel pillars & back glass transit panel
        drawPx(ox, baseY, sx + 2, -14, 2, 14, u, bgPalette.tone4)
        drawPx(ox, baseY, sx + 16, -14, 2, 14, u, bgPalette.tone4)
        drawBox(ox, baseY, sx + 4, -13, 12, 10, u, fill = bgPalette.tone0.copy(alpha = 0.55f), stroke = bgPalette.tone3)
        // Illuminated route map box inside shelter
        val mapFill = if (showEveningLights) activePalette.lampGlow.copy(alpha = 0.52f) else bgPalette.tone1
        drawBox(ox, baseY, sx + 6, -11, 6, 5, u, fill = mapFill, stroke = bgPalette.tone4)
        drawPx(ox, baseY, sx + 7, -9, 4, 1, u, bgPalette.tone3)
        // Slatted wooden waiting bench
        drawPx(ox, baseY, sx + 5, -5, 10, 2, u, bgPalette.tone3)
        drawPx(ox, baseY, sx + 5, -5, 10, 1, u, bgPalette.tone4)
        drawPx(ox, baseY, sx + 6, -3, 1, 3, u, bgPalette.tone4)
        drawPx(ox, baseY, sx + 13, -3, 1, 3, u, bgPalette.tone4)
        // Tall lollipop bus stop sign beside shelter
        drawPx(ox, baseY, sx + 22, -17, 1, 17, u, bgPalette.tone4)
        drawBox(ox, baseY, sx + 20, -20, 5, 4, u, fill = bgPalette.tone2, stroke = bgPalette.tone4)
        drawPx(ox, baseY, sx + 21, -19, 3, 1, u, bgPalette.tone4)
    }

    private fun DrawScope.drawRoadsideOakTreeCluster(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette
    ) {
        val flipMain = chunkRoll(chunkIdx, seed + 23, 2) == 0
        val mainHeightBoost = chunkRoll(chunkIdx, seed + 25, 4) // 0..3u extra trunk lift -> 15u..22u total!
        // Ground shadow strip
        drawPx(ox, baseY, 5, -1, 28, 1, u, bgPalette.tone3.copy(alpha = 0.35f))
        // Secondary overlapping mid oak tree
        val secX = if (flipMain) 20 else 5
        drawToneBitmap(ox + secX * u, baseY - 12f * u, COMMUTE_OAK_MED_BMP, u, bgPalette, flipX = !flipMain)
        // Main tall lush oak/acacia tree
        val mainX = if (flipMain) 7 else 16
        if (mainHeightBoost > 0) {
            drawPx(ox, baseY, mainX + 6, -mainHeightBoost - 2, 3, mainHeightBoost + 2, u, bgPalette.tone4)
            drawPx(ox, baseY, mainX + 7, -mainHeightBoost - 2, 1, mainHeightBoost + 2, u, bgPalette.tone3)
        }
        drawToneBitmap(
            ox = ox + mainX * u,
            oy = baseY - (15 + mainHeightBoost) * u,
            rows = COMMUTE_OAK_TALL_BMP,
            u = u,
            palette = bgPalette,
            flipX = flipMain
        )
    }

    private fun DrawScope.drawRoadsidePalmTree(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette,
        animTimeSec: Float
    ) {
        val leanDir = if (chunkRoll(chunkIdx, seed + 31, 2) == 0) 1 else -1
        val trunkH = 22 + chunkRoll(chunkIdx, seed + 33, 7) // 22u..28u
        val baseGx = 18
        val swayU = (sin(animTimeSec * 2.2f + chunkIdx * 1.3f) * 1.15f).roundToInt()

        // Curved ringed palm trunk rising smoothly from curb
        var topGx = baseGx
        for (h in 0 until trunkH) {
            val t = h.toFloat() / trunkH.toFloat()
            val curve = (t * t * 4.5f * leanDir).roundToInt()
            val gx = baseGx + curve
            topGx = gx
            val w = if (h < 5) 3 else 2
            val col = if (h % 3 == 0) bgPalette.tone3 else bgPalette.tone4
            drawPx(ox, baseY, gx, -h - 1, w, 1, u, col)
            if (w >= 2 && h % 3 != 0) {
                drawPx(ox, baseY, gx, -h - 1, 1, 1, u, bgPalette.tone2)
            }
        }

        // Coconut cluster tucked under frond crown
        val crownY = -trunkH
        drawPx(ox, baseY, topGx - 1, crownY + 1, 2, 2, u, bgPalette.tone4)
        drawPx(ox, baseY, topGx + 1, crownY + 1, 2, 2, u, bgPalette.tone3)

        // 6 arching feathered palm fronds with gentle breeze sway
        val frondSpec = arrayOf(
            intArrayOf(-8 + swayU, -2, -1), // upper-left
            intArrayOf(-10 + swayU, 2, 1),  // lower-left droop
            intArrayOf(-5 + swayU, -5, -1), // crown-left
            intArrayOf(5 + swayU, -5, 1),   // crown-right
            intArrayOf(9 + swayU, -2, 1),   // upper-right
            intArrayOf(11 + swayU, 2, 1)    // lower-right droop
        )
        for (spec in frondSpec) {
            val endDx = spec[0]
            val endDy = spec[1]
            val steps = 5
            for (s in 1..steps) {
                val frac = s.toFloat() / steps
                val fx = topGx + (endDx * frac).roundToInt()
                val arch = (-2.2f * frac * (1f - frac) * 4f).roundToInt()
                val fy = crownY + (endDy * frac).roundToInt() + arch
                val col = if (s <= 2) bgPalette.tone4 else bgPalette.tone3
                drawPx(ox, baseY, fx, fy, 2, 1, u, col)
                // Feathered leaflet tips hanging below rib
                if (s >= 2) {
                    drawPx(ox, baseY, fx, fy + 1, 1, 1, u, bgPalette.tone2)
                }
            }
        }

        // Optional low tropical bush at trunk base
        drawToneBitmap(ox + (baseGx - 6) * u, baseY - 4f * u, COMMUTE_SHRUB_BMP, u, bgPalette)
    }

    private fun DrawScope.drawRoadsideBillboardOrGantry(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean
    ) {
        val isGantry = chunkRoll(chunkIdx, seed + 41, 2) == 0
        if (isGantry) {
            // Overhead Truss Highway Gantry Sign (28u wide, 28u tall)
            val sx = 6
            drawPx(ox, baseY, sx, -28, 2, 28, u, bgPalette.tone4)
            drawPx(ox, baseY, sx + 26, -28, 2, 28, u, bgPalette.tone4)
            // Cross-truss horizontal beam
            drawPx(ox, baseY, sx, -26, 28, 1, u, bgPalette.tone4)
            drawPx(ox, baseY, sx, -23, 28, 1, u, bgPalette.tone4)
            for (t in 2 until 26 step 4) {
                drawPx(ox, baseY, sx + t, -25, 1, 2, u, bgPalette.tone3)
            }
            // Framed highway directional sign panel
            drawBox(ox, baseY, sx + 5, -31, 18, 9, u, fill = bgPalette.tone2, stroke = bgPalette.tone4)
            drawPx(ox, baseY, sx + 7, -29, 10, 1, u, bgPalette.tone0)
            drawPx(ox, baseY, sx + 7, -27, 7, 1, u, bgPalette.tone1)
            // Crisp downward lane arrow
            drawPx(ox, baseY, sx + 19, -29, 1, 4, u, bgPalette.tone0)
            drawPx(ox, baseY, sx + 18, -26, 3, 1, u, bgPalette.tone0)
        } else {
            // Twin-Post Roadside Billboard (28u wide, 26u tall) with top floodlights
            val sx = 6
            drawPx(ox, baseY, sx + 4, -14, 2, 14, u, bgPalette.tone4)
            drawPx(ox, baseY, sx + 22, -14, 2, 14, u, bgPalette.tone4)
            val panelFill = if (showEveningLights && activePalette.isNight) bgPalette.tone1 else bgPalette.tone0
            drawBox(ox, baseY, sx, -26, 28, 13, u, fill = panelFill, stroke = bgPalette.tone4)
            drawBox(ox, baseY, sx + 1, -25, 26, 11, u, fill = null, stroke = bgPalette.tone2)
            // Bold monochrome graphic bars & emblem on billboard face
            drawPx(ox, baseY, sx + 3, -22, 6, 6, u, bgPalette.tone3)
            drawPx(ox, baseY, sx + 4, -21, 4, 4, u, bgPalette.tone1)
            drawPx(ox, baseY, sx + 11, -22, 13, 2, u, bgPalette.tone4)
            drawPx(ox, baseY, sx + 11, -19, 10, 1, u, bgPalette.tone3)
            drawPx(ox, baseY, sx + 11, -17, 7, 1, u, bgPalette.tone2)
            // Twin top floodlights
            drawPx(ox, baseY, sx + 7, -28, 3, 2, u, bgPalette.tone4)
            drawPx(ox, baseY, sx + 18, -28, 3, 2, u, bgPalette.tone4)
            if (showEveningLights) {
                drawPx(ox, baseY, sx + 8, -26, 1, 1, u, activePalette.lampGlow)
                drawPx(ox, baseY, sx + 19, -26, 1, 1, u, activePalette.lampGlow)
            }
        }
    }

    private fun DrawScope.drawRoadsideFenceOrGardenWall(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette
    ) {
        val sx = 4
        val width = 32
        // Lush bushes peeking cleanly OVER the wall/fence (drawn behind!)
        drawToneBitmap(ox + (sx + 3) * u, baseY - 12f * u, COMMUTE_SHRUB_BMP, u, bgPalette)
        drawToneBitmap(ox + (sx + 16) * u, baseY - 11f * u, COMMUTE_SHRUB_BMP, u, bgPalette, flipX = true)

        if (chunkRoll(chunkIdx, seed + 47, 2) == 0) {
            // Wooden Picket Fence (8u tall)
            drawPx(ox, baseY, sx, -6, width, 1, u, bgPalette.tone3)
            drawPx(ox, baseY, sx, -3, width, 1, u, bgPalette.tone3)
            var px = sx
            while (px < sx + width) {
                drawPx(ox, baseY, px, -8, 2, 8, u, bgPalette.tone1)
                drawPx(ox, baseY, px, -8, 1, 8, u, bgPalette.tone4)
                drawPx(ox, baseY, px + 1, -9, 1, 1, u, bgPalette.tone4) // pointed picket tip
                px += 3
            }
        } else {
            // Concrete Garden Wall with capped pillars
            drawBox(ox, baseY, sx, -8, width, 8, u, fill = bgPalette.tone2, stroke = bgPalette.tone4)
            drawPx(ox, baseY, sx + 1, -7, width - 2, 1, u, bgPalette.tone1)
            // Capped corner pillars
            drawBox(ox, baseY, sx - 1, -10, 4, 10, u, fill = bgPalette.tone3, stroke = bgPalette.tone4)
            drawBox(ox, baseY, sx + width - 3, -10, 4, 10, u, fill = bgPalette.tone3, stroke = bgPalette.tone4)
        }
    }

    private fun DrawScope.drawRoadsideUtilityPole(
        ox: Float,
        baseY: Float,
        u: Float,
        bgPalette: LcdPalette
    ) {
        val px = 19
        // Concrete/timber pole (32u tall)
        drawPx(ox, baseY, px, -32, 2, 32, u, bgPalette.tone4)
        drawPx(ox, baseY, px, -32, 1, 32, u, bgPalette.tone3)
        // Upper & lower horizontal crossbars + ceramic insulators
        drawPx(ox, baseY, px - 5, -29, 12, 1, u, bgPalette.tone4)
        drawPx(ox, baseY, px - 4, -30, 1, 1, u, bgPalette.tone2)
        drawPx(ox, baseY, px + 5, -30, 1, 1, u, bgPalette.tone2)
        drawPx(ox, baseY, px - 4, -26, 10, 1, u, bgPalette.tone4)
        // Cylindrical transformer drum mounted below crossbar
        drawBox(ox, baseY, px + 2, -24, 4, 5, u, fill = bgPalette.tone3, stroke = bgPalette.tone4)
        drawPx(ox, baseY, px + 3, -23, 1, 3, u, bgPalette.tone2)
    }

    private fun DrawScope.drawRoadsideParkedCar(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette
    ) {
        val isHatch = chunkRoll(chunkIdx, seed + 53, 2) == 0
        val flip = chunkRoll(chunkIdx, seed + 57, 2) == 0
        // Optional low shrub behind car
        drawToneBitmap(ox + 22f * u, baseY - 4f * u, COMMUTE_SHRUB_BMP, u, bgPalette)
        // Ground contact shadow
        drawPx(ox, baseY, 10, -1, 18, 1, u, bgPalette.tone3.copy(alpha = 0.45f))
        val bmp = if (isHatch) COMMUTE_HATCH_BMP else COMMUTE_SEDAN_BMP
        drawToneBitmap(ox + 9f * u, baseY - 9f * u, bmp, u, bgPalette, flipX = flip)
    }

    private fun DrawScope.drawRoadsideParkStretch(
        ox: Float,
        baseY: Float,
        u: Float,
        chunkIdx: Int,
        seed: Int,
        bgPalette: LcdPalette
    ) {
        // Low grassy verge mound
        drawPx(ox, baseY, 3, -2, 34, 2, u, bgPalette.tone2.copy(alpha = 0.65f))
        drawPx(ox, baseY, 6, -3, 24, 1, u, bgPalette.tone2.copy(alpha = 0.45f))
        // Two multi-tone low shrubs
        drawToneBitmap(ox + 5f * u, baseY - 5f * u, COMMUTE_SHRUB_BMP, u, bgPalette)
        drawToneBitmap(ox + 25f * u, baseY - 5f * u, COMMUTE_SHRUB_BMP, u, bgPalette, flipX = true)
        // Optional wooden park bench in center
        if (chunkRoll(chunkIdx, seed + 61, 2) == 0) {
            drawPx(ox, baseY, 16, -6, 9, 1, u, bgPalette.tone4)
            drawPx(ox, baseY, 16, -4, 9, 1, u, bgPalette.tone3)
            drawPx(ox, baseY, 17, -5, 1, 5, u, bgPalette.tone4)
            drawPx(ox, baseY, 23, -5, 1, 5, u, bgPalette.tone4)
        }
    }

    // -------------------------------------------------------------------------
    // Commute Layer 3: Endless Near Curb & Streetlights (0.92x, chunkW = 46u)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawCommuteNearCurbLayer(
        stageRect: Rect,
        curbTopY: Float,
        roadTopY: Float,
        u: Float,
        worldDistU: Double,
        travelSign: Double,
        viewportWUnits: Double,
        routeSeed: Int,
        bgPalette: LcdPalette,
        activePalette: LcdPalette,
        showEveningLights: Boolean
    ) {
        val parallax = 0.92
        val chunkW = 46.0
        val camLeftU = travelSign * worldDistU * parallax
        val firstChunk = floor(camLeftU / chunkW).toInt() - 1
        val lastChunk = floor((camLeftU + viewportWUnits) / chunkW).toInt() + 1
        val seed = 53 + routeSeed

        for (chunkIdx in firstChunk..lastChunk) {
            val jitterU = chunkRoll(chunkIdx, seed + 6, 19) - 9 // ±9u hash jitter!
            val pxPos = (stageRect.left + ((chunkIdx.toDouble() * chunkW + 22.0 + jitterU - camLeftU) * u).toFloat())
                .roundToInt().toFloat()

            val roll = chunkRoll(chunkIdx, seed, 100)
            // Keep rhythmic streetlight cadence while organically mixing signs, planters & hydrants
            val isLampSlot = (roll < 56) || ((chunkIdx and 1) == 0 && roll < 76)
            when {
                isLampSlot && chunkRoll(chunkIdx, seed + 13, 2) == 0 -> {
                    // Modern Curved Cobra-Head Highway Lamp (42u tall)
                    val lampTopY = (curbTopY - 42f * u).roundToInt().toFloat()
                    drawPx(pxPos, curbTopY, -1, -2, 4, 2, u, bgPalette.tone4)
                    drawPx(pxPos, lampTopY, 0, 2, 2, 38, u, bgPalette.tone4)
                    drawPx(pxPos, lampTopY, 0, 2, 1, 38, u, bgPalette.tone3)
                    // Sweeping gooseneck arm + cobra head luminaire
                    drawPx(pxPos, lampTopY, 1, 1, 3, 1, u, bgPalette.tone4)
                    drawPx(pxPos, lampTopY, 3, 0, 6, 1, u, bgPalette.tone4)
                    drawPx(pxPos, lampTopY, 7, 1, 5, 1, u, bgPalette.tone4)
                    drawPx(pxPos, lampTopY, 8, 2, 3, 1, u, if (showEveningLights) activePalette.lampGlow else bgPalette.tone1)
                    if (showEveningLights) {
                        drawLampGlowCone(
                            apexX = pxPos + 9.5f * u,
                            apexY = lampTopY + 3f * u,
                            topHalfW = 2.5f * u,
                            bottomHalfW = 15f * u,
                            bottomY = roadTopY + 7f * u,
                            u = u,
                            palette = activePalette,
                            intensity = if (activePalette.isNight) 1.05f else 0.72f
                        )
                    }
                }

                isLampSlot -> {
                    // Vintage Cast-Iron Streetlamp (38u tall)
                    val lampTopY = (curbTopY - 38f * u).roundToInt().toFloat()
                    drawPx(pxPos, curbTopY, -2, -3, 5, 3, u, bgPalette.tone4)
                    drawPx(pxPos, curbTopY, -1, -4, 3, 1, u, bgPalette.tone3)
                    drawPx(pxPos, lampTopY, 0, 3, 2, 31, u, bgPalette.tone4)
                    drawPx(pxPos, lampTopY, 0, 3, 1, 31, u, bgPalette.tone3)
                    // Scrolled bracket + hexagonal lantern head
                    drawPx(pxPos, lampTopY, 1, 2, 5, 1, u, bgPalette.tone4)
                    drawPx(pxPos, lampTopY, 2, 3, 2, 1, u, bgPalette.tone3)
                    drawPx(pxPos, lampTopY, 4, 0, 5, 1, u, bgPalette.tone4)
                    drawBox(
                        pxPos, lampTopY, 5, 1, 3, 3, u,
                        fill = if (showEveningLights) activePalette.lampGlow else bgPalette.tone1,
                        stroke = bgPalette.tone4
                    )
                    if (showEveningLights) {
                        drawLampGlowCone(
                            apexX = pxPos + 6.5f * u,
                            apexY = lampTopY + 4f * u,
                            topHalfW = 2f * u,
                            bottomHalfW = 13.5f * u,
                            bottomY = roadTopY + 6f * u,
                            u = u,
                            palette = activePalette,
                            intensity = if (activePalette.isNight) 1.0f else 0.68f
                        )
                    }
                }

                roll < 78 -> {
                    // Kilometer / Traffic Sign (15u tall)
                    drawPx(pxPos, curbTopY, 0, -14, 1, 14, u, bgPalette.tone4)
                    if (chunkRoll(chunkIdx, seed + 19, 2) == 0) {
                        // Diamond warning sign
                        drawPx(pxPos, curbTopY, 0, -18, 1, 1, u, bgPalette.tone4)
                        drawPx(pxPos, curbTopY, -1, -17, 3, 1, u, bgPalette.tone4)
                        drawPx(pxPos, curbTopY, -2, -16, 5, 1, u, bgPalette.tone4)
                        drawPx(pxPos, curbTopY, -1, -16, 3, 1, u, bgPalette.tone0)
                        drawPx(pxPos, curbTopY, -1, -15, 3, 1, u, bgPalette.tone4)
                        drawPx(pxPos, curbTopY, 0, -14, 1, 1, u, bgPalette.tone4)
                    } else {
                        // Rectangular kilometer marker sign
                        drawBox(pxPos, curbTopY, -3, -17, 7, 5, u, fill = bgPalette.tone1, stroke = bgPalette.tone4)
                        drawPx(pxPos, curbTopY, -2, -15, 5, 1, u, bgPalette.tone4)
                    }
                }

                roll < 89 -> {
                    // Curb-side Concrete Planter & Trimmed Shrub
                    drawBox(pxPos, curbTopY, -5, -4, 10, 4, u, fill = bgPalette.tone2, stroke = bgPalette.tone4)
                    drawPx(pxPos, curbTopY, -4, -3, 8, 1, u, bgPalette.tone1)
                    drawToneBitmap(pxPos - 5f * u, curbTopY - 8f * u, COMMUTE_SHRUB_BMP, u, bgPalette)
                }

                roll < 96 -> {
                    // Fire Hydrant + Street Bollards
                    drawBox(pxPos, curbTopY, -2, -6, 4, 6, u, fill = bgPalette.tone3, stroke = bgPalette.tone4)
                    drawPx(pxPos, curbTopY, -3, -4, 6, 1, u, bgPalette.tone4) // side nozzles
                    drawPx(pxPos, curbTopY, -1, -7, 2, 1, u, bgPalette.tone4) // dome cap
                    // Pair of reflective street bollards nearby
                    drawPx(pxPos, curbTopY, 6, -5, 2, 5, u, bgPalette.tone4)
                    drawPx(pxPos, curbTopY, 6, -4, 2, 1, u, bgPalette.tone0)
                    drawPx(pxPos, curbTopY, -8, -5, 2, 5, u, bgPalette.tone4)
                    drawPx(pxPos, curbTopY, -8, -4, 2, 1, u, bgPalette.tone0)
                }

                else -> Unit // Occasional open curb breather
            }
        }
    }

    // -------------------------------------------------------------------------
    // Commute Layer 4: Endless Asphalt Road & Curb (1.0x speed)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawCommuteAsphaltAndCurbLayer(
        stageRect: Rect,
        camera: DioramaCamera,
        curbTopY: Float,
        roadTopY: Float,
        floorY: Float,
        u: Float,
        worldDistU: Double,
        travelSign: Double,
        viewportWUnits: Double,
        routeSeed: Int,
        bgPalette: LcdPalette
    ) {
        val camLeftU = travelSign * worldDistU
        val seed = 71 + routeSeed

        // Paved Sidewalk Curb (10u..12u)
        drawRect(bgPalette.tone2, Offset(stageRect.left, curbTopY), Size(stageRect.width, 2f * u))
        drawRect(bgPalette.tone4, Offset(stageRect.left, curbTopY), Size(stageRect.width, max(1f, u * 0.7f)))

        val curbChunkW = 14.0
        val firstCurb = floor(camLeftU / curbChunkW).toInt() - 1
        val lastCurb = floor((camLeftU + viewportWUnits) / curbChunkW).toInt() + 1
        for (c in firstCurb..lastCurb) {
            val cx = (stageRect.left + ((c.toDouble() * curbChunkW - camLeftU) * u).toFloat())
                .roundToInt().toFloat()
            drawRect(bgPalette.tone3, Offset(cx, curbTopY), Size(max(1f, u * 0.7f), 2f * u))
            // Occasional curb storm-drain grate
            if (chunkRoll(c, seed + 2, 7) == 0) {
                drawPx(cx, roadTopY, 3, -1, 5, 1, u, bgPalette.tone4)
            }
        }

        // Asphalt Roadbed
        val roadH = (stageRect.bottom - roadTopY).coerceAtLeast(0f)
        drawRect(bgPalette.tone1, Offset(stageRect.left, roadTopY), Size(stageRect.width, roadH))
        drawBayerDitherRect(
            left = stageRect.left,
            top = roadTopY + u,
            width = stageRect.width,
            height = roadH,
            u = u,
            color = bgPalette.tone2,
            level = 1,
            alpha = 0.35f
        )
        drawRect(bgPalette.tone4, Offset(stageRect.left, roadTopY), Size(stageRect.width, max(1.5f, u)))
        drawRect(bgPalette.tone3, Offset(stageRect.left, floorY + 3f * u), Size(stageRect.width, max(1f, u * 0.8f)))

        // Endless Center Dashed Lane Markings + Hash-Seeded Pedestrian Crosswalks (chunkW = 24u)
        val dashChunkW = 24.0
        val dashW = 11f * u
        val dashY = camera.yUp(4f)
        val firstDash = floor(camLeftU / dashChunkW).toInt() - 1
        val lastDash = floor((camLeftU + viewportWUnits) / dashChunkW).toInt() + 1
        for (d in firstDash..lastDash) {
            val dx = (stageRect.left + ((d.toDouble() * dashChunkW - camLeftU) * u).toFloat())
                .roundToInt().toFloat()
            if (chunkRoll(d, seed + 12, 19) == 0) {
                // Zebra pedestrian crosswalk strips cleanly replacing center dash
                for (stripe in 0..4) {
                    val sy = (roadTopY + (1.5f + stripe * 2.2f) * u).roundToInt().toFloat()
                    if (sy < floorY + 2f * u) {
                        drawRect(bgPalette.tone3.copy(alpha = 0.72f), Offset(dx + 2f * u, sy), Size(9f * u, max(1.2f, u)))
                    }
                }
            } else {
                drawRect(bgPalette.tone3, Offset(dx, dashY), Size(dashW, max(1.5f, u)))
            }
        }

        // Hash-Seeded Occasional Cast-Iron Manhole Covers & Pavement Flecks/Cracks (chunkW = 30u)
        val detailChunkW = 30.0
        val firstDetail = floor(camLeftU / detailChunkW).toInt() - 1
        val lastDetail = floor((camLeftU + viewportWUnits) / detailChunkW).toInt() + 1
        for (k in firstDetail..lastDetail) {
            val kx = (stageRect.left + ((k.toDouble() * detailChunkW - camLeftU) * u).toFloat())
                .roundToInt().toFloat()
            if (chunkRoll(k, seed + 18, 7) == 0) {
                val mx = 8 + chunkRoll(k, seed + 21, 12)
                val my = if (chunkRoll(k, seed + 23, 2) == 0) 2 else 7
                drawPx(kx, roadTopY, mx + 1, my, 4, 2, u, bgPalette.tone3)
                drawPx(kx, roadTopY, mx, my, 1, 2, u, bgPalette.tone4)
                drawPx(kx, roadTopY, mx + 5, my, 1, 2, u, bgPalette.tone4)
                drawPx(kx, roadTopY, mx + 2, my, 2, 1, u, bgPalette.tone2)
            }
            // Subtle tactile pavement flecks & tar cracks streaming beneath tires
            for (f in 0..2) {
                val fx = 2 + chunkRoll(k * 7 + f, seed + 29, 26)
                val fy = 1 + chunkRoll(k * 11 + f, seed + 31, 10)
                val fw = 1 + chunkRoll(k * 13 + f, seed + 37, 3)
                val fCol = if (f == 0) bgPalette.tone3.copy(alpha = 0.42f) else bgPalette.tone2.copy(alpha = 0.55f)
                drawPx(kx, roadTopY, fx, fy, fw, 1, u, fCol)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Minimalist Integer-Snapped Status Pill
    // -------------------------------------------------------------------------

    private fun DrawScope.drawMinimalStatusPill(
        stageRect: Rect,
        floorY: Float,
        label: String,
        u: Float,
        palette: LcdPalette
    ) {
        val apronH = (stageRect.bottom - floorY).coerceAtLeast(12f)
        val textPx = (u * 0.42f).coerceIn(1.5f, 5.5f).roundToInt().coerceAtLeast(1).toFloat()
        val textW = measurePixelTextWidth(label, textPx)
        val textH = 5f * textPx
        val padX = (textPx * 4f).roundToInt().toFloat()
        val padY = (textPx * 2.4f).roundToInt().toFloat()
        val maxPillW = (stageRect.width - 8f * u).coerceAtLeast(textW + 8f)
        val pillW = (textW + padX * 2f).coerceAtMost(maxPillW).roundToInt().toFloat()
        val pillH = (textH + padY * 2f).coerceAtMost((apronH - 4f).coerceAtLeast(textH + 4f)).roundToInt().toFloat()

        val pillLeft = (stageRect.center.x - pillW * 0.5f).roundToInt().toFloat()
        val pillTop = (floorY + (apronH - pillH) * 0.52f).roundToInt().toFloat()
        val borderW = max(1.5f, (textPx * 0.65f).roundToInt().toFloat())

        // Crisp pill background + subtle top bevel + ink border
        drawRect(
            color = if (palette.isNight) palette.tone1 else palette.tone0,
            topLeft = Offset(pillLeft, pillTop),
            size = Size(pillW, pillH)
        )
        drawRect(
            color = if (palette.isNight) palette.tone2 else palette.tone1,
            topLeft = Offset(pillLeft + borderW, pillTop + borderW),
            size = Size((pillW - borderW * 2f).coerceAtLeast(1f), 1.5f)
        )
        drawRect(
            color = palette.tone3,
            topLeft = Offset(pillLeft, pillTop),
            size = Size(pillW, pillH),
            style = Stroke(width = borderW)
        )

        val textLeft = (pillLeft + (pillW - textW) * 0.5f).roundToInt().toFloat()
        val textTop = (pillTop + (pillH - textH) * 0.5f).roundToInt().toFloat()
        drawPixelText(
            text = label,
            left = textLeft,
            top = textTop,
            px = textPx,
            color = palette.tone4
        )
    }
}
