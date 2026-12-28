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
import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.model.WeatherState
import com.clockmate.app.ui.canvas.PixelArtSprites.drawBedWithOptionalSleeper
import com.clockmate.app.ui.canvas.PixelArtSprites.drawBuddyCharacter
import com.clockmate.app.ui.canvas.PixelArtSprites.drawDitherStrip
import com.clockmate.app.ui.canvas.PixelArtSprites.drawHondaAdv160
import com.clockmate.app.ui.canvas.PixelArtSprites.drawPixelText
import com.clockmate.app.ui.canvas.PixelArtSprites.drawPx
import com.clockmate.app.ui.canvas.PixelArtSprites.drawPxBox
import com.clockmate.app.ui.canvas.PixelArtSprites.drawSkyWindow
import com.clockmate.app.ui.canvas.PixelArtSprites.measurePixelTextWidth
import com.clockmate.app.ui.theme.LcdPalette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

enum class DioramaSceneKind {
    OFFICE,
    ROAD_COMMUTE,
    HOME
}

/**
 * Renders the 60fps procedural monochrome LCD pixel-art living room, office,
 * and Honda ADV 160 motorcycle commute diorama strictly inside [stageRect] with
 * zero overlap into the wall-mounted clock display.
 */
object LivingDioramaCanvas {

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

    /**
     * Computes the exact floor baseline Y inside [stageRect] so the Clock Mechanic
     * ladders and room furniture stand on the exact same floor plane.
     */
    fun computeFloorY(stageRect: Rect, showStatusPill: Boolean): Float {
        val bottomMargin = if (showStatusPill) stageRect.height * 0.16f else stageRect.height * 0.11f
        return stageRect.bottom - bottomMargin
    }

    /**
     * Computes a responsive virtual pixel unit `px` suited for phones, foldables, and tablets.
     */
    fun computeDioramaPixelSize(stageRect: Rect): Float {
        // Keep vertical room proportions rich (~34 virtual pixels tall) while fitting all horizontal props
        val byHeight = stageRect.height / 34f
        val byWidth = stageRect.width / 116f
        return min(byHeight, byWidth).coerceIn(2.0f, 28.0f)
    }

    /**
     * Main entry point for drawing the diorama stage with optional smooth crossfade alpha.
     */
    fun DrawScope.drawLivingDiorama(
        stageRect: Rect,
        palette: LcdPalette,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        animTimeSec: Float,
        sceneKindOverride: DioramaSceneKind? = null,
        sceneAlpha: Float = 1f,
        clockBoardRect: Rect? = null,
        isUnifiedMode: Boolean = true,
        showStatusPill: Boolean = false
    ) {
        val alpha = sceneAlpha.coerceIn(0f, 1f)
        if (alpha <= 0.005f || stageRect.width <= 8f || stageRect.height <= 8f) return

        val effectivePalette = if (alpha >= 0.995f) {
            palette
        } else {
            palette.copy(
                inkPrimary = palette.inkPrimary.copy(alpha = palette.inkPrimary.alpha * alpha),
                inkSecondary = palette.inkSecondary.copy(alpha = palette.inkSecondary.alpha * alpha),
                ghostSegment = palette.ghostSegment.copy(alpha = palette.ghostSegment.alpha * alpha),
                borderStroke = palette.borderStroke.copy(alpha = palette.borderStroke.alpha * alpha),
                floorLine = palette.floorLine.copy(alpha = palette.floorLine.alpha * alpha),
                ambientGlow = palette.ambientGlow.copy(alpha = palette.ambientGlow.alpha * alpha)
            )
        }

        val px = computeDioramaPixelSize(stageRect)
        val floorY = computeFloorY(stageRect, showStatusPill)
        val sceneKind = sceneKindOverride ?: resolveSceneKind(buddyState.phase)

        clipRect(
            left = stageRect.left,
            top = stageRect.top,
            right = stageRect.right,
            bottom = stageRect.bottom
        ) {
            // Optional framed diorama border in Adaptive Split mode
            if (!isUnifiedMode) {
                drawRect(
                    color = palette.wallTint.copy(alpha = alpha),
                    topLeft = stageRect.topLeft,
                    size = stageRect.size
                )
            }

            // Downward Night Glow ambient light cast from wall-mounted clock onto room below!
            if (palette.isNight && clockBoardRect != null && sceneKind != DioramaSceneKind.ROAD_COMMUTE) {
                drawClockDownwardNightGlow(
                    stageRect = stageRect,
                    clockBoardRect = clockBoardRect,
                    floorY = floorY,
                    px = px,
                    palette = effectivePalette
                )
            }

            when (sceneKind) {
                DioramaSceneKind.OFFICE -> drawOfficeScene(
                    stageRect = stageRect,
                    floorY = floorY,
                    px = px,
                    palette = effectivePalette,
                    weather = weather,
                    buddyState = buddyState,
                    animTimeSec = animTimeSec
                )

                DioramaSceneKind.ROAD_COMMUTE -> drawAdv160CommuteScene(
                    stageRect = stageRect,
                    floorY = floorY,
                    px = px,
                    palette = effectivePalette,
                    weather = weather,
                    buddyState = buddyState,
                    animTimeSec = animTimeSec
                )

                DioramaSceneKind.HOME -> drawHomeScene(
                    stageRect = stageRect,
                    floorY = floorY,
                    px = px,
                    palette = effectivePalette,
                    weather = weather,
                    buddyState = buddyState,
                    animTimeSec = animTimeSec
                )
            }

            // Crisp frame outline for Adaptive Split diorama pane
            if (!isUnifiedMode) {
                drawRect(
                    color = effectivePalette.inkPrimary,
                    topLeft = stageRect.topLeft,
                    size = stageRect.size,
                    style = Stroke(width = (px * 1.1f).coerceAtLeast(2f))
                )
            }

            // Minimalist bottom status pill in Adaptive Split View (zero clutter, zero buttons)
            if (showStatusPill && buddyState.statusLabel.isNotBlank()) {
                drawMinimalStatusPill(
                    stageRect = stageRect,
                    label = buddyState.statusLabel,
                    px = px,
                    palette = effectivePalette
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Night Glow Downward Ambient Light Cone (Wall-Mounted Clock -> Room Floor)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawClockDownwardNightGlow(
        stageRect: Rect,
        clockBoardRect: Rect,
        floorY: Float,
        px: Float,
        palette: LcdPalette
    ) {
        val glowLeft = (clockBoardRect.left - stageRect.width * 0.04f).coerceAtLeast(stageRect.left)
        val glowRight = (clockBoardRect.right + stageRect.width * 0.04f).coerceAtMost(stageRect.right)
        val glowHeight = (floorY - stageRect.top).coerceAtLeast(10f)

        val conePath = Path().apply {
            moveTo(clockBoardRect.left + clockBoardRect.width * 0.04f, stageRect.top)
            lineTo(clockBoardRect.right - clockBoardRect.width * 0.04f, stageRect.top)
            lineTo(glowRight, floorY + px * 3f)
            lineTo(glowLeft, floorY + px * 3f)
            close()
        }

        drawPath(
            path = conePath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    palette.ambientGlow.copy(alpha = (palette.ambientGlow.alpha * 0.42f).coerceIn(0f, 0.28f)),
                    palette.ambientGlow.copy(alpha = (palette.ambientGlow.alpha * 0.16f).coerceIn(0f, 0.12f)),
                    Color.Transparent
                ),
                startY = stageRect.top,
                endY = floorY + px * 3f
            )
        )

        // Subtle retro pixel dithered glow band right beneath the wall clock edge
        drawDitherStrip(
            rect = Rect(
                left = clockBoardRect.left + clockBoardRect.width * 0.06f,
                top = stageRect.top,
                right = clockBoardRect.right - clockBoardRect.width * 0.06f,
                bottom = stageRect.top + glowHeight * 0.38f
            ),
            px = px,
            color = palette.ambientGlow.copy(alpha = (palette.ambientGlow.alpha * 0.34f).coerceIn(0f, 0.22f)),
            density = 3
        )
    }

    // -------------------------------------------------------------------------
    // SCENE 1: OFFICE (WORKING & SCHEDULED_BREAK)
    // Waypoints: COFFEE_X=0.20, DESK_X=0.42, STRETCH_X=0.56, BREAK_TABLE_X=0.74, DOOR_X=0.90
    // -------------------------------------------------------------------------

    private fun DrawScope.drawOfficeScene(
        stageRect: Rect,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background

        fun xAt(norm: Float): Float = stageRect.left + stageRect.width * norm

        // Subtle wall baseboard & crisp floor plane
        drawRoomFloorAndBaseboard(stageRect, floorY, px, palette)

        // Real-time Weather & Sky Window on upper office wall (centered around 0.56f, clear of desk/door)
        val winW = (stageRect.width * 0.20f).coerceIn(px * 18f, px * 34f)
        val winH = ((floorY - stageRect.top) * 0.42f).coerceIn(px * 11f, px * 19f)
        val winCenterX = xAt(0.57f)
        val winTop = stageRect.top + (floorY - stageRect.top) * 0.09f
        drawSkyWindow(
            windowRect = Rect(winCenterX - winW * 0.5f, winTop, winCenterX + winW * 0.5f, winTop + winH),
            px = px,
            palette = palette,
            weatherCondition = weather.weatherCondition,
            isDaylight = weather.isDaylight,
            animTimeSec = animTimeSec
        )

        // Small framed pixel calendar/chart on left wall
        val chartX = xAt(0.08f)
        val chartY = winTop + px * 2f
        drawPxBox(chartX, chartY, px, 0f, 0f, 9f, 7f, fill = bg, stroke = sec)
        drawPx(chartX, chartY, px, 1.5f, 1.5f, ink, 6f, 1f)
        drawPx(chartX, chartY, px, 1.5f, 3.5f, sec, 4f, 1f)
        drawPx(chartX, chartY, px, 1.5f, 5.0f, sec, 5.5f, 0.8f)

        // 1) Coffee Station (COFFEE_X = 0.20f)
        drawOfficeCoffeeStation(
            centerX = xAt(0.20f),
            floorY = floorY,
            px = px,
            palette = palette,
            isBrewing = buddyState.activity == BuddyActivity.BREWING_COFFEE,
            animTimeSec = animTimeSec
        )

        // 2) Work Desk & Retro Monitor (DESK_X = 0.42f)
        drawOfficeWorkDesk(
            centerX = xAt(0.42f),
            floorY = floorY,
            px = px,
            palette = palette,
            isTyping = buddyState.activity == BuddyActivity.TYPING_AT_DESK,
            animTimeSec = animTimeSec
        )

        // 3) Break Bistro Table (BREAK_TABLE_X = 0.74f)
        drawOfficeBreakTable(
            centerX = xAt(0.74f),
            floorY = floorY,
            px = px,
            palette = palette,
            hasLunch = buddyState.activity == BuddyActivity.BREAK_EATING_LUNCH
        )

        // 4) Office Door (OFFICE_DOOR_X = 0.90f)
        drawOfficeExitDoor(
            centerX = xAt(0.90f),
            floorY = floorY,
            px = px,
            palette = palette
        )

        // 5) Autonomous Buddy Character
        val buddyX = xAt(buddyState.normalizedX.coerceIn(0.06f, 0.94f))
        drawBuddyCharacter(
            footX = buddyX,
            groundY = floorY,
            px = px,
            palette = palette,
            activity = buddyState.activity,
            facingRight = buddyState.facingRight,
            wearingPajamas = buddyState.wearingPajamas,
            wearingHelmet = buddyState.wearingHelmet,
            holdingCoffee = buddyState.holdingCoffee,
            animTimeSec = animTimeSec,
            activityProgress = buddyState.activityProgress
        )
    }

    private fun DrawScope.drawOfficeCoffeeStation(
        centerX: Float,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        isBrewing: Boolean,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background
        val ox = centerX - 8f * px
        val oy = floorY - 17f * px

        // Counter cabinet
        drawPxBox(ox, oy, px, 0f, 8f, 16f, 9f, fill = bg, stroke = ink)
        drawPx(ox, oy, px, 7.5f, 9f, sec, 1f, 7f) // cabinet doors split
        drawPx(ox, oy, px, 5.5f, 12f, ink, 1f, 1.5f)
        drawPx(ox, oy, px, 9.5f, 12f, ink, 1f, 1.5f)

        // Espresso / Drip Coffee Machine on counter
        drawPxBox(ox, oy, px, 2f, 1f, 7f, 7f, fill = ink, stroke = ink)
        drawPx(ox, oy, px, 3.2f, 3.5f, bg, 4.5f, 3.5f) // brew recess
        // Glowing power LED dot
        val ledColor = if (isBrewing && sin(animTimeSec * 10f) > 0f) palette.ambientGlow else bg
        drawPx(ox, oy, px, 7.4f, 2f, ledColor, 1f, 1f)
        // Carafe/mug inside machine
        drawPx(ox, oy, px, 4.4f, 4.8f, ink, 2.2f, 2.2f)

        // Stacked mugs beside coffee machine
        drawPx(ox, oy, px, 11f, 5.5f, ink, 2.4f, 2.5f)
        drawPx(ox, oy, px, 11.4f, 3.2f, sec, 2.0f, 2.2f)

        // Animated rising brew steam & drip when BREWING_COFFEE
        if (isBrewing) {
            drawPx(ox, oy, px, 5.2f, 3.6f, ink, 0.7f, 1.4f) // coffee stream
            for (s in 0..1) {
                val rise = (animTimeSec * 2.6f + s * 1.4f) % 4f
                val sway = sin(animTimeSec * 4.5f + s) * 0.7f
                drawPx(ox, oy, px, 4.8f + sway, 0.5f - rise, sec.copy(alpha = 0.7f), 0.9f, 1.1f)
            }
        }
    }

    private fun DrawScope.drawOfficeWorkDesk(
        centerX: Float,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        isTyping: Boolean,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background
        val ox = centerX - 10f * px
        val oy = floorY - 17f * px

        // Rolling office chair behind/under desk
        drawPx(ox, oy, px, 1f, 7f, sec, 1.6f, 6.5f) // backrest
        drawPx(ox, oy, px, 1f, 12.2f, sec, 5.2f, 1.4f) // seat
        drawPx(ox, oy, px, 3.0f, 13.6f, sec, 1.2f, 2.5f) // stem
        drawPx(ox, oy, px, 1.5f, 16f, ink, 4.2f, 1f) // casters

        // Desk top & legs
        drawPx(ox, oy, px, 5f, 8.5f, ink, 16f, 1.6f)
        drawPx(ox, oy, px, 6f, 10.1f, ink, 1.5f, 6.9f)
        drawPx(ox, oy, px, 18.5f, 10.1f, ink, 1.5f, 6.9f)
        // Side drawer pedestal
        drawPxBox(ox, oy, px, 14f, 10.1f, 5f, 5.5f, fill = bg, stroke = ink)
        drawPx(ox, oy, px, 15.8f, 12.4f, ink, 1.5f, 0.8f)

        // Retro-modern LCD monitor
        drawPxBox(ox, oy, px, 10.5f, 1.5f, 8.5f, 5.8f, fill = bg, stroke = ink)
        drawPx(ox, oy, px, 14.0f, 7.3f, ink, 1.6f, 1.2f) // stand
        drawPx(ox, oy, px, 12.6f, 8.0f, ink, 4.4f, 0.8f) // base

        // Animated code/terminal lines on screen when typing!
        val scroll = if (isTyping) (animTimeSec * 4f).toInt() % 3 else 0
        for (line in 0..2) {
            val w = 3.2f + ((line + scroll) % 3) * 1.1f
            drawPx(ox, oy, px, 11.7f, 2.7f + line * 1.4f, if (line == 2 && isTyping) ink else sec, w, 0.7f)
        }
        if (isTyping && palette.isNight) {
            drawPx(ox, oy, px, 11.3f, 2.3f, palette.ambientGlow.copy(alpha = 0.14f), 6.9f, 4.2f)
        }

        // Keyboard & tiny desk mug
        drawPx(ox, oy, px, 7.2f, 7.7f, ink, 3.6f, 0.9f)
        drawPx(ox, oy, px, 19.3f, 6.6f, sec, 1.5f, 1.9f)
    }

    private fun DrawScope.drawOfficeBreakTable(
        centerX: Float,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        hasLunch: Boolean
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background
        val ox = centerX - 7f * px
        val oy = floorY - 14f * px

        // Bistro pedestal table
        drawPx(ox, oy, px, 1f, 5.5f, ink, 12f, 1.4f)
        drawPx(ox, oy, px, 6.3f, 6.9f, ink, 1.4f, 6.1f)
        drawPx(ox, oy, px, 4.0f, 13.0f, ink, 6.0f, 1.0f)

        // Small break chair
        drawPx(ox, oy, px, 13.5f, 6.5f, sec, 1.3f, 7.5f)
        drawPx(ox, oy, px, 10.2f, 9.2f, sec, 4.2f, 1.2f)
        drawPx(ox, oy, px, 10.6f, 10.4f, sec, 1.1f, 3.6f)

        // Lunch bento / plate & bottle on table
        if (hasLunch) {
            drawPxBox(ox, oy, px, 3.5f, 3.8f, 4.6f, 1.8f, fill = bg, stroke = ink)
            drawPx(ox, oy, px, 9.2f, 2.8f, ink, 1.6f, 2.8f) // drink cup
        } else {
            // Subtle water bottle / magazine resting on break table
            drawPx(ox, oy, px, 4.0f, 4.5f, sec, 3.5f, 1.0f)
            drawPx(ox, oy, px, 9.0f, 3.2f, sec, 1.4f, 2.3f)
        }
    }

    private fun DrawScope.drawOfficeExitDoor(
        centerX: Float,
        floorY: Float,
        px: Float,
        palette: LcdPalette
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background
        val ox = centerX - 6f * px
        val oy = floorY - 24f * px

        // Door frame & glass pane
        drawPxBox(ox, oy, px, 0f, 3f, 12f, 21f, fill = bg, stroke = ink)
        drawPxBox(ox, oy, px, 2f, 5f, 8f, 8f, fill = palette.wallTint, stroke = sec)
        drawPx(ox, oy, px, 9.2f, 14.5f, ink, 1.6f, 1.0f) // handle

        // Tiny crisp pixel "EXIT" sign above door
        drawPxBox(ox, oy, px, 2f, -1.5f, 8f, 3.6f, fill = ink, stroke = ink)
        drawPixelText(
            text = "EXIT",
            x = ox + 6f * px,
            y = oy - 0.8f * px,
            px = px * 0.45f,
            color = bg,
            centered = true
        )
    }

    // -------------------------------------------------------------------------
    // SCENE 2: 30-MINUTE HONDA ADV 160 MOTORCYCLE COMMUTE ROAD
    // -------------------------------------------------------------------------

    private fun DrawScope.drawAdv160CommuteScene(
        stageRect: Rect,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background

        val roadTopY = floorY - px * 6.5f
        val facingRight = buddyState.facingRight
        // World scrolls opposite to riding direction!
        val scrollSign = if (facingRight) -1f else 1f
        val showEveningLights = !weather.isDaylight ||
            palette.isNight ||
            buddyState.phase == DailyPhase.MOTORCYCLE_COMMUTE_HOME

        // 1) Open Sky & Live Weather Backdrop
        val skyH = (roadTopY - stageRect.top).coerceAtLeast(10f)
        // Celestial sun / moon + stars
        if (!showEveningLights && (weather.weatherCondition == WeatherCondition.CLEAR || weather.weatherCondition == WeatherCondition.PARTLY_CLOUDY)) {
            val sx = stageRect.right - stageRect.width * 0.16f
            val sy = stageRect.top + skyH * 0.22f
            drawCircle(color = ink, radius = px * 2.8f, center = Offset(sx, sy))
            drawCircle(color = sec.copy(alpha = 0.25f), radius = px * 4.5f, center = Offset(sx, sy))
        } else if (showEveningLights && weather.weatherCondition != WeatherCondition.OVERCAST) {
            // Crescent moon + twinkling stars in dusk/night commute sky
            val mx = stageRect.right - stageRect.width * 0.16f
            val my = stageRect.top + skyH * 0.22f
            drawCircle(color = ink, radius = px * 2.4f, center = Offset(mx, my))
            drawCircle(color = palette.wallTint, radius = px * 2.0f, center = Offset(mx + px * 1.1f, my - px * 0.4f))
            for (s in 0..7) {
                val starX = stageRect.left + stageRect.width * (0.08f + s * 0.11f)
                val starY = stageRect.top + skyH * (0.14f + ((s * 37) % 5) * 0.11f)
                if (sin(animTimeSec * 2.6f + s * 1.7f) > -0.25f) {
                    drawRect(sec, Offset(starX, starY), Size(px, px))
                }
            }
        }

        // Slow drifting clouds
        if (weather.weatherCondition != WeatherCondition.CLEAR) {
            val cloudSpan = stageRect.width + px * 24f
            for (c in 0..3) {
                val raw = (c * cloudSpan * 0.27f + animTimeSec * px * 3.5f * scrollSign)
                val cx = stageRect.left - px * 12f + ((raw % cloudSpan) + cloudSpan) % cloudSpan
                val cy = stageRect.top + skyH * (0.12f + (c % 2) * 0.18f)
                drawPx(cx, cy, px, 1f, 0f, sec.copy(alpha = 0.65f), 7f, 1.4f)
                drawPx(cx, cy, px, 0f, 1.2f, sec.copy(alpha = 0.65f), 9f, 1.5f)
            }
        }

        // 2) Parallax Distant City Skyline Silhouette (slow scroll)
        val buildingSpan = px * 18f
        val skylineOffset = ((animTimeSec * px * 7.5f * scrollSign) % buildingSpan + buildingSpan) % buildingSpan
        val buildingHeights = floatArrayOf(11f, 16f, 9f, 19f, 13f, 8f, 15f, 12f)
        val countBuildings = ((stageRect.width / buildingSpan).toInt() + 3)
        for (i in -1..countBuildings) {
            val bx = stageRect.left + i * buildingSpan + skylineOffset
            val idx = ((i % buildingHeights.size) + buildingHeights.size) % buildingHeights.size
            val bh = buildingHeights[idx] * px
            val bw = buildingSpan * 0.78f
            val by = roadTopY - bh
            drawRect(
                color = sec.copy(alpha = if (palette.isNight) 0.28f else 0.24f),
                topLeft = Offset(bx, by),
                size = Size(bw, bh)
            )
            // Tiny lit apartment/office windows on evening/night skyline!
            if (showEveningLights) {
                val rows = (buildingHeights[idx] / 3.2f).toInt().coerceAtLeast(1)
                for (r in 0 until rows) {
                    if ((idx + r) % 2 == 0) {
                        drawRect(
                            color = ink.copy(alpha = 0.55f),
                            topLeft = Offset(bx + px * 2f, by + px * (1.8f + r * 3f)),
                            size = Size(px * 1.4f, px * 1.2f)
                        )
                    }
                    if ((idx + r) % 3 != 0) {
                        drawRect(
                            color = ink.copy(alpha = 0.45f),
                            topLeft = Offset(bx + bw - px * 3.6f, by + px * (1.8f + r * 3f)),
                            size = Size(px * 1.4f, px * 1.2f)
                        )
                    }
                }
            }
        }

        // 3) Mid-ground Passing Streetlights & Trees (medium scroll)
        val propSpacing = px * 42f
        val propOffset = ((animTimeSec * px * 26f * scrollSign) % propSpacing + propSpacing) % propSpacing
        val propCount = (stageRect.width / propSpacing).toInt() + 3
        for (i in -1..propCount) {
            val pxPos = stageRect.left + i * propSpacing + propOffset
            if (i % 2 == 0) {
                // Streetlight pole + overhanging lamp head
                val poleH = (roadTopY - stageRect.top) * 0.72f
                val poleTopY = roadTopY - poleH
                drawRect(ink, Offset(pxPos, poleTopY), Size(px * 1.2f, poleH))
                drawRect(ink, Offset(pxPos - px * 1.5f, poleTopY), Size(px * 5.2f, px * 1.2f))
                if (showEveningLights) {
                    // Warm / retro ambient streetlamp light pool
                    val cone = Path().apply {
                        moveTo(pxPos + px * 2.5f, poleTopY + px * 1.2f)
                        lineTo(pxPos + px * 4.0f, poleTopY + px * 1.2f)
                        lineTo(pxPos + px * 12f, roadTopY + px * 2f)
                        lineTo(pxPos - px * 5f, roadTopY + px * 2f)
                        close()
                    }
                    drawPath(
                        path = cone,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                palette.ambientGlow.copy(alpha = if (palette.isNight) 0.25f else 0.14f),
                                Color.Transparent
                            ),
                            startY = poleTopY,
                            endY = roadTopY + px * 2f
                        )
                    )
                }
            } else {
                // Roadside pixel tree
                drawRect(ink, Offset(pxPos + px * 2.5f, roadTopY - px * 6f), Size(px * 1.8f, px * 6f))
                drawPx(pxPos, roadTopY - px * 13f, px, 1.5f, 0f, sec, 4f, 2f)
                drawPx(pxPos, roadTopY - px * 13f, px, 0f, 2f, ink.copy(alpha = 0.85f), 7f, 4f)
                drawPx(pxPos, roadTopY - px * 13f, px, 1f, 6f, sec, 5f, 1.6f)
            }
        }

        // 4) Foreground Asphalt Road & Fast Scrolling Dashed Center Line
        drawRect(
            color = palette.background,
            topLeft = Offset(stageRect.left, roadTopY),
            size = Size(stageRect.width, stageRect.bottom - roadTopY)
        )
        drawLine(ink, Offset(stageRect.left, roadTopY), Offset(stageRect.right, roadTopY), strokeWidth = px * 1.1f)
        drawLine(sec, Offset(stageRect.left, floorY + px * 1.5f), Offset(stageRect.right, floorY + px * 1.5f), strokeWidth = px * 0.8f)

        val dashSpacing = px * 18f
        val dashW = px * 9.5f
        val dashOffset = ((animTimeSec * px * 58f * scrollSign) % dashSpacing + dashSpacing) % dashSpacing
        val dashY = (roadTopY + floorY) * 0.52f
        val dashCount = (stageRect.width / dashSpacing).toInt() + 3
        for (d in -1..dashCount) {
            drawRect(
                color = sec,
                topLeft = Offset(stageRect.left + d * dashSpacing + dashOffset, dashY),
                size = Size(dashW, px * 1.2f)
            )
        }

        // 5) Signature Honda ADV 160 Adventure Scooter + Helmeted Buddy!
        val bikeCenterX = stageRect.left + stageRect.width * buddyState.normalizedX.coerceIn(0.28f, 0.72f)
        val suspensionBounce = sin(animTimeSec * 15f) * 0.35f + sin(animTimeSec * 29f) * 0.15f
        drawHondaAdv160(
            centerX = bikeCenterX,
            groundY = floorY + px * 0.5f,
            px = px * 1.06f,
            palette = palette,
            facingRight = facingRight,
            wheelSpinRad = animTimeSec * 18f,
            isParked = false,
            headlightOn = showEveningLights,
            suspensionBouncePx = suspensionBounce,
            showRider = true,
            animTimeSec = animTimeSec
        )

        // 6) Foreground Weather Overlays (Rain / Thunderstorm / Snow while riding!)
        if (weather.weatherCondition == WeatherCondition.RAIN || weather.weatherCondition == WeatherCondition.THUNDERSTORM) {
            val streakCount = if (weather.weatherCondition == WeatherCondition.THUNDERSTORM) 22 else 14
            for (r in 0 until streakCount) {
                val p = ((animTimeSec * 2.2f + r * 0.17f) % 1f)
                val rx = stageRect.left + ((r * 73f + animTimeSec * 90f * scrollSign) % stageRect.width + stageRect.width) % stageRect.width
                val ry = stageRect.top + p * (floorY - stageRect.top)
                drawLine(
                    color = ink.copy(alpha = 0.55f),
                    start = Offset(rx, ry),
                    end = Offset(rx + px * 2.2f * scrollSign, ry + px * 3.8f),
                    strokeWidth = (px * 0.55f).coerceAtLeast(1f)
                )
            }
        } else if (weather.weatherCondition == WeatherCondition.SNOW) {
            for (s in 0 until 16) {
                val p = ((animTimeSec * 0.55f + s * 0.21f) % 1f)
                val sx = stageRect.left + ((s * 61f + animTimeSec * 28f * scrollSign) % stageRect.width + stageRect.width) % stageRect.width
                val sy = stageRect.top + p * (floorY - stageRect.top)
                drawRect(ink.copy(alpha = 0.75f), Offset(sx, sy), Size(px * 0.9f, px * 0.9f))
            }
        }
    }

    // -------------------------------------------------------------------------
    // SCENE 3: COZY HOME APARTMENT (ARRIVING, EVENING, WEEKEND, PRE-BED, SLEEP)
    // Waypoints: PORCH_BIKE=0.14, DOOR_KEY=0.26, STOVE=0.38, COUCH_TV=0.54,
    //            PLANT=0.66, WARDROBE=0.74, BED=0.84
    // -------------------------------------------------------------------------

    private fun DrawScope.drawHomeScene(
        stageRect: Rect,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        weather: WeatherState,
        buddyState: BuddyRenderState,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background

        fun xAt(norm: Float): Float = stageRect.left + stageRect.width * norm

        // Floor & baseboard
        drawRoomFloorAndBaseboard(stageRect, floorY, px, palette)

        // Subtle exterior porch divider wall between Porch (0..0.22) and Indoor Apartment (0.22..1.0)
        val porchWallX = xAt(0.225f)
        drawLine(
            color = sec.copy(alpha = 0.65f),
            start = Offset(porchWallX, stageRect.top + px * 2f),
            end = Offset(porchWallX, floorY),
            strokeWidth = (px * 0.9f).coerceAtLeast(1.5f)
        )
        // Porch canopy awning above parked ADV 160
        drawPx(stageRect.left + px * 2f, stageRect.top + px * 2f, px, 0f, 0f, ink, ((porchWallX - stageRect.left) / px - 2f).coerceAtLeast(10f), 1.4f)
        drawPx(stageRect.left + px * 2f, stageRect.top + px * 3.4f, px, 0f, 0f, sec, ((porchWallX - stageRect.left) / px - 2f).coerceAtLeast(10f), 1.0f)

        // Live Real-Time Weather & Sky Window on apartment wall above couch/living zone
        val winW = (stageRect.width * 0.16f).coerceIn(px * 15f, px * 28f)
        val winH = ((floorY - stageRect.top) * 0.36f).coerceIn(px * 10f, px * 17f)
        val winCenterX = xAt(0.55f)
        val winTop = stageRect.top + (floorY - stageRect.top) * 0.08f
        drawSkyWindow(
            windowRect = Rect(winCenterX - winW * 0.5f, winTop, winCenterX + winW * 0.5f, winTop + winH),
            px = px,
            palette = palette,
            weatherCondition = weather.weatherCondition,
            isDaylight = weather.isDaylight,
            animTimeSec = animTimeSec
        )

        // 1) Front Door & Wall Key Hook (DOOR_KEY_HOOK_X = 0.26f)
        drawHomeDoorAndKeyHook(
            doorX = xAt(0.26f),
            floorY = floorY,
            px = px,
            palette = palette,
            doorOpen = buddyState.activity == BuddyActivity.ENTERING_HOME_DOOR,
            keysHung = buddyState.keysHungOnHook,
            animTimeSec = animTimeSec
        )

        // 2) Kitchen Stove & Counter (KITCHEN_STOVE_X = 0.38f)
        drawHomeKitchenStove(
            centerX = xAt(0.38f),
            floorY = floorY,
            px = px,
            palette = palette,
            isCooking = buddyState.activity == BuddyActivity.COOKING_DINNER,
            animTimeSec = animTimeSec
        )

        // 3) Living Room Couch & Retro Pixel TV (COUCH_TV_X = 0.54f)
        drawHomeCouchAndTv(
            centerX = xAt(0.54f),
            floorY = floorY,
            px = px,
            palette = palette,
            tvActive = buddyState.activity == BuddyActivity.WATCHING_TV_GAMING,
            animTimeSec = animTimeSec
        )

        // 4) Potted Plant (PLANT_X = 0.66f)
        drawHomePottedPlant(
            centerX = xAt(0.66f),
            floorY = floorY,
            px = px,
            palette = palette,
            beingWatered = buddyState.activity == BuddyActivity.WATERING_PLANT,
            animTimeSec = animTimeSec
        )

        // 5) Wardrobe & Bathroom Vanity Mirror (WARDROBE_X = 0.74f)
        drawHomeWardrobeAndMirror(
            centerX = xAt(0.74f),
            floorY = floorY,
            px = px,
            palette = palette,
            wardrobeOpen = buddyState.activity == BuddyActivity.CHANGING_CLOTHES
        )

        // 6) Bed & Nightstand Lamp (BED_X = 0.88f visual anchor so bed fits cleanly inside right edge!)
        val bedVisualX = xAt(0.885f)
        val isSleeping = buddyState.activity == BuddyActivity.SLEEPING_IN_BED
        val isSnoozed = buddyState.activity == BuddyActivity.SNOOZED_UNDER_BLANKET
        drawBedWithOptionalSleeper(
            centerX = bedVisualX,
            groundY = floorY,
            px = px * 0.96f,
            palette = palette,
            sleeping = isSleeping,
            snoozed = isSnoozed,
            lampOn = buddyState.lampOn,
            animTimeSec = animTimeSec
        )

        // 7) Signature Honda ADV 160 at the Porch (PORCH_BIKE_X = 0.14f)
        val isParkingNow = buddyState.activity == BuddyActivity.PARKING_ADV160
        if (isParkingNow) {
            val rollP = (buddyState.activityProgress / 0.55f).coerceIn(0f, 1f)
            val easedRoll = 1f - (1f - rollP) * (1f - rollP)
            val bikeX = xAt(0.03f + easedRoll * 0.095f)
            val stopped = rollP >= 0.95f
            drawHondaAdv160(
                centerX = bikeX,
                groundY = floorY,
                px = px * 0.78f,
                palette = palette,
                facingRight = true,
                wheelSpinRad = if (stopped) 0f else rollP * 14f,
                isParked = stopped,
                headlightOn = !stopped,
                suspensionBouncePx = if (stopped) 0f else sin(animTimeSec * 14f) * 0.25f,
                showRider = buddyState.activityProgress < 0.62f,
                animTimeSec = animTimeSec
            )
            // After stepping off the ADV 160 (second half of PARKING_ADV160), draw buddy standing beside bike!
            if (buddyState.activityProgress >= 0.62f) {
                drawBuddyCharacter(
                    footX = bikeX + px * 11f,
                    groundY = floorY,
                    px = px,
                    palette = palette,
                    activity = buddyState.activity,
                    facingRight = true,
                    wearingPajamas = false,
                    wearingHelmet = buddyState.wearingHelmet,
                    holdingCoffee = false,
                    animTimeSec = animTimeSec,
                    activityProgress = buddyState.activityProgress
                )
            }
        } else {
            if (buddyState.bikeParkedAtHome) {
                drawHondaAdv160(
                    centerX = xAt(0.125f),
                    groundY = floorY,
                    px = px * 0.78f,
                    palette = palette,
                    facingRight = true,
                    wheelSpinRad = 0f,
                    isParked = true,
                    headlightOn = false,
                    suspensionBouncePx = 0f,
                    showRider = false,
                    animTimeSec = animTimeSec
                )
            }

            // 8) Autonomous Buddy Character inside the home (skipped if tucked horizontally in bed)
            if (!isSleeping && !isSnoozed) {
                val buddyX = xAt(buddyState.normalizedX.coerceIn(0.08f, 0.92f))
                drawBuddyCharacter(
                    footX = buddyX,
                    groundY = floorY,
                    px = px,
                    palette = palette,
                    activity = buddyState.activity,
                    facingRight = buddyState.facingRight,
                    wearingPajamas = buddyState.wearingPajamas,
                    wearingHelmet = buddyState.wearingHelmet,
                    holdingCoffee = buddyState.holdingCoffee,
                    animTimeSec = animTimeSec,
                    activityProgress = buddyState.activityProgress
                )
            }
        }
    }

    private fun DrawScope.drawHomeDoorAndKeyHook(
        doorX: Float,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        doorOpen: Boolean,
        keysHung: Boolean,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background
        val ox = doorX - 5f * px
        val oy = floorY - 21f * px

        // Apartment Front Door
        drawPxBox(ox, oy, px, 0f, 0f, 10f, 21f, fill = if (doorOpen) ink.copy(alpha = 0.25f) else bg, stroke = ink)
        if (doorOpen) {
            // Door leaf swung open inward
            drawPxBox(ox, oy, px, 6.5f, 1f, 3.2f, 19.5f, fill = bg, stroke = ink)
        } else {
            // Closed paneled front door + knob
            drawPxBox(ox, oy, px, 1.8f, 2.2f, 6.4f, 6.5f, stroke = sec)
            drawPxBox(ox, oy, px, 1.8f, 10.8f, 6.4f, 7.5f, stroke = sec)
            drawPx(ox, oy, px, 7.8f, 10.4f, ink, 1.2f, 1.2f)
        }

        // Wall-Mounted Key Hook Board right beside the door!
        val hookX = ox + 11.2f * px
        val hookY = oy + 8.0f * px
        drawPxBox(hookX, hookY, px, 0f, 0f, 4.2f, 2.5f, fill = bg, stroke = ink)
        drawPx(hookX, hookY, px, 1.6f, 1.4f, ink, 1.0f, 1.2f) // metal hook peg

        if (keysHung) {
            // Hanging Honda ADV 160 smart key fob with subtle pixel glint!
            drawPx(hookX, hookY, px, 1.5f, 2.6f, ink, 1.3f, 2.3f)
            drawPx(hookX, hookY, px, 1.9f, 3.1f, sec, 0.6f, 1.0f)
            if (sin(animTimeSec * 3.5f) > 0.85f) {
                drawPx(hookX, hookY, px, 3.2f, 2.4f, ink, 0.9f, 0.9f)
            }
        }
    }

    private fun DrawScope.drawHomeKitchenStove(
        centerX: Float,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        isCooking: Boolean,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background
        val ox = centerX - 7f * px
        val oy = floorY - 14f * px

        // Stove & oven body
        drawPxBox(ox, oy, px, 0f, 3f, 14f, 11f, fill = bg, stroke = ink)
        // Control knobs
        drawPx(ox, oy, px, 2f, 4.4f, ink, 1.2f, 1.0f)
        drawPx(ox, oy, px, 4.5f, 4.4f, ink, 1.2f, 1.0f)
        drawPx(ox, oy, px, 10.5f, 4.4f, ink, 1.2f, 1.0f)
        // Oven door window
        drawPxBox(ox, oy, px, 2f, 6.6f, 10f, 5.4f, fill = palette.wallTint, stroke = sec)

        // Frying pan / pot on stove top
        drawPx(ox, oy, px, 2.5f, 1.2f, ink, 5.5f, 1.8f)
        drawPx(ox, oy, px, 8.0f, 1.6f, ink, 2.5f, 0.9f) // handle

        if (isCooking) {
            // Burner glow & animated rising dinner steam!
            val glowAlpha = 0.55f + 0.35f * sin(animTimeSec * 12f)
            drawPx(ox, oy, px, 3.0f, 2.8f, palette.ambientGlow.copy(alpha = glowAlpha), 4.5f, 0.8f)
            for (s in 0..2) {
                val rise = (animTimeSec * 2.8f + s * 1.3f) % 5.5f
                val sway = sin(animTimeSec * 5f + s * 2f) * 0.8f
                drawPx(ox, oy, px, 4.2f + s * 1.1f + sway, 0.2f - rise, sec.copy(alpha = 0.72f), 0.9f, 1.2f)
            }
        }
    }

    private fun DrawScope.drawHomeCouchAndTv(
        centerX: Float,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        tvActive: Boolean,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background
        val ox = centerX - 11f * px
        val oy = floorY - 12f * px

        // Cozy cushioned couch (left side of living zone)
        drawPxBox(ox, oy, px, 0f, 3f, 12f, 5f, fill = bg, stroke = ink)   // backrest
        drawPxBox(ox, oy, px, 0f, 7f, 12f, 3.6f, fill = sec.copy(alpha = 0.35f), stroke = ink) // seat cushion
        drawPx(ox, oy, px, 0f, 5f, ink, 1.8f, 6.8f)  // left armrest + leg
        drawPx(ox, oy, px, 10.2f, 5f, ink, 1.8f, 6.8f) // right armrest + leg

        // Low TV Stand & Retro Pixel TV (right side facing couch)
        val tvX = ox + 14.5f * px
        drawPxBox(tvX, oy, px, 0f, 7.5f, 9f, 4.5f, fill = bg, stroke = ink) // console
        drawPxBox(tvX, oy, px, 0.8f, 1.2f, 7.4f, 6.0f, fill = ink, stroke = ink) // TV bezel
        // TV screen
        val screenColor = if (tvActive) {
            if (palette.isNight) palette.ambientGlow.copy(alpha = 0.45f) else bg
        } else {
            palette.wallTint
        }
        drawPx(tvX, oy, px, 1.8f, 2.2f, screenColor, 5.4f, 3.8f)

        if (tvActive) {
            // Animated pixel game/TV scanline action!
            val spriteX = 2.4f + abs(sin(animTimeSec * 3.8f)) * 3.4f
            val spriteY = 3.2f + (if (sin(animTimeSec * 7.5f) > 0f) 0f else 0.9f)
            drawPx(tvX, oy, px, spriteX, spriteY, ink, 1.1f, 1.1f)
            drawPx(tvX, oy, px, 2.2f, 4.8f, sec, 4.6f, 0.6f)
        }
    }

    private fun DrawScope.drawHomePottedPlant(
        centerX: Float,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        beingWatered: Boolean,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val ox = centerX - 4f * px
        val oy = floorY - 12f * px

        val rustle = if (beingWatered) sin(animTimeSec * 12f) * 0.45f else 0f
        // Lush pixel leaves
        drawPx(ox, oy, px, 3.4f, 3.5f, ink, 1.2f, 4.2f) // stem
        drawPx(ox, oy, px, 1.0f + rustle, 2.2f, ink, 2.8f, 2.0f)
        drawPx(ox, oy, px, 4.2f - rustle, 1.4f, ink, 3.0f, 2.2f)
        drawPx(ox, oy, px, 2.4f + rustle * 0.5f, 0.2f, sec, 2.6f, 1.8f)
        drawPx(ox, oy, px, 0.6f, 4.4f, sec, 2.5f, 1.6f)
        drawPx(ox, oy, px, 4.8f, 4.2f, sec, 2.4f, 1.6f)

        // Terracotta pixel pot
        drawPx(ox, oy, px, 1.5f, 7.2f, ink, 5.0f, 1.3f) // pot rim
        drawPx(ox, oy, px, 2.0f, 8.5f, ink, 4.0f, 3.5f) // pot body
        drawPx(ox, oy, px, 2.7f, 9.5f, sec, 2.6f, 1.0f)
    }

    private fun DrawScope.drawHomeWardrobeAndMirror(
        centerX: Float,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        wardrobeOpen: Boolean
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background
        val ox = centerX - 6f * px
        val oy = floorY - 21f * px

        // Tall 2-door pixel wardrobe
        drawPxBox(ox, oy, px, 0f, 0f, 9.5f, 21f, fill = bg, stroke = ink)
        if (wardrobeOpen) {
            drawPx(ox, oy, px, 1.2f, 1.5f, ink.copy(alpha = 0.22f), 7.1f, 18f)
            // Hanger bar & shirts peeking out
            drawPx(ox, oy, px, 1.5f, 4f, ink, 6.5f, 0.8f)
            drawPx(ox, oy, px, 2.2f, 4.8f, sec, 2f, 5f)
            drawPx(ox, oy, px, 5.2f, 4.8f, ink, 2f, 5f)
        } else {
            drawPx(ox, oy, px, 4.6f, 1f, ink, 0.8f, 19f)
            drawPx(ox, oy, px, 3.2f, 10f, ink, 0.9f, 2.2f)
            drawPx(ox, oy, px, 5.8f, 10f, ink, 0.9f, 2.2f)
        }

        // Compact Bathroom Vanity Mirror & Sink right beside wardrobe (for brushing teeth!)
        val sinkX = ox + 10.6f * px
        drawPxBox(sinkX, oy, px, 0f, 4.5f, 5.0f, 6.5f, fill = palette.clockPanelBg, stroke = ink) // mirror
        drawPx(sinkX, oy, px, 1.0f, 5.8f, sec.copy(alpha = 0.45f), 1.0f, 3.0f) // reflection sheen
        drawPxBox(sinkX, oy, px, -0.4f, 12.6f, 5.8f, 2.2f, fill = bg, stroke = ink) // sink basin
        drawPx(sinkX, oy, px, 2.0f, 11.4f, ink, 1.0f, 1.3f) // faucet
        drawPx(sinkX, oy, px, 1.8f, 14.8f, sec, 1.4f, 6.2f) // pedestal pipe
    }

    // -------------------------------------------------------------------------
    // Shared Room Floor & Split-View Minimalist Pixel Status Pill
    // -------------------------------------------------------------------------

    private fun DrawScope.drawRoomFloorAndBaseboard(
        stageRect: Rect,
        floorY: Float,
        px: Float,
        palette: LcdPalette
    ) {
        // Subtle baseboard strip
        drawRect(
            color = palette.borderStroke.copy(alpha = 0.35f),
            topLeft = Offset(stageRect.left, floorY - px * 2.2f),
            size = Size(stageRect.width, px * 2.2f)
        )
        // Floor fill below baseline
        drawRect(
            color = palette.background,
            topLeft = Offset(stageRect.left, floorY),
            size = Size(stageRect.width, (stageRect.bottom - floorY).coerceAtLeast(0f))
        )
        // Crisp monochrome floor horizon line
        drawLine(
            color = palette.floorLine,
            start = Offset(stageRect.left, floorY),
            end = Offset(stageRect.right, floorY),
            strokeWidth = (px * 1.15f).coerceAtLeast(2f)
        )
        // Subtle floor plank tick marks for visual grounding
        val plankStep = px * 16f
        val count = (stageRect.width / plankStep).toInt()
        for (i in 1..count) {
            val x = stageRect.left + i * plankStep
            drawLine(
                color = palette.borderStroke.copy(alpha = 0.45f),
                start = Offset(x, floorY + px * 1.4f),
                end = Offset(x - px * 3f, (floorY + px * 4.5f).coerceAtMost(stageRect.bottom)),
                strokeWidth = (px * 0.55f).coerceAtLeast(1f)
            )
        }
    }

    private fun DrawScope.drawMinimalStatusPill(
        stageRect: Rect,
        label: String,
        px: Float,
        palette: LcdPalette
    ) {
        val textPx = (px * 0.56f).coerceIn(1.8f, 10f)
        val textW = measurePixelTextWidth(label, textPx)
        val textH = 5f * textPx
        val padX = textPx * 4.5f
        val padY = textPx * 2.2f
        val pillW = (textW + padX * 2f).coerceAtMost(stageRect.width - px * 4f)
        val pillH = textH + padY * 2f
        val pillLeft = stageRect.center.x - pillW * 0.5f
        val pillTop = stageRect.bottom - pillH - px * 1.8f

        drawRect(
            color = palette.clockPanelBg,
            topLeft = Offset(pillLeft, pillTop),
            size = Size(pillW, pillH)
        )
        drawRect(
            color = palette.borderStroke,
            topLeft = Offset(pillLeft, pillTop),
            size = Size(pillW, pillH),
            style = Stroke(width = (textPx * 0.7f).coerceAtLeast(1.1f))
        )
        drawPixelText(
            text = label,
            x = stageRect.center.x,
            y = pillTop + padY,
            px = textPx,
            color = palette.inkSecondary,
            centered = true
        )
    }
}
