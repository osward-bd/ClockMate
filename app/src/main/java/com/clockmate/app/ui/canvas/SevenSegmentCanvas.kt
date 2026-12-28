package com.clockmate.app.ui.canvas

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import com.clockmate.app.clock.ClockDigitRenderState
import com.clockmate.app.clock.MechanicAction
import com.clockmate.app.clock.MechanicActorState
import com.clockmate.app.clock.SegmentId
import com.clockmate.app.clock.SevenSegmentModel
import com.clockmate.app.clock.isHorizontalSegment
import com.clockmate.app.model.AlarmConfig
import com.clockmate.app.model.TempUnit
import com.clockmate.app.model.WeatherState
import com.clockmate.app.ui.theme.LcdPalette
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Computed screen-space geometry of the rendered LCD clock panel so the Clock Mechanic
 * ladders, toolboxes, in-flight beveled bars, sparks, and Night Glow cones align accurately.
 */
data class ClockPanelGeometry(
    val boardRect: Rect,
    val digitsBandLeft: Float,
    val digitsBandRight: Float,
    val digitRects: List<Rect>, // 4 rects: H1, H2, M1, M2
    val alarmRect: Rect,
    val digitThickness: Float = 8f,
    val slantFactor: Float = 0.055f
)

/**
 * Authentic classic matte tabletop LCD 7-segment renderer (beveled hexagonal bars,
 * persistent faint ghost segments, hairline readout dividers, shaded 2-tone wall-mounting
 * brackets, symmetric recessed inner bezels, and single-source conserved 60fps Clock
 * Mechanic bar-transfer rendering).
 */
object SevenSegmentCanvas {

    private data class MainClockMetrics(
        val digitRects: List<Rect>,
        val bandLeft: Float,
        val bandRight: Float,
        val thickness: Float,
        val slantFactor: Float
    )

    private data class SegmentSlotPose(
        val center: Offset,
        val length: Float,
        val angleDeg: Float
    )

    /**
     * Shared crisp outer bezel stroke width used across both Split View panels
     * (Clock Panel and Diorama Pane) so both frames match with exact visual weight.
     */
    fun computeSplitOuterBezelStroke(panelRect: Rect): Float =
        (min(panelRect.width, panelRect.height) / 145f).coerceIn(2.0f, 4.5f)

    // -------------------------------------------------------------------------
    // Unified Living LCD: Upper ~54% Wall-Mounted Physical Digital Clock Board
    // -------------------------------------------------------------------------

    fun DrawScope.drawUnifiedWallClockPanel(
        boardRect: Rect,
        palette: LcdPalette,
        currentTime: LocalDateTime,
        secondFloat: Float,
        use24Hour: Boolean,
        alarm: AlarmConfig,
        weather: WeatherState,
        tempUnit: TempUnit,
        digitState: ClockDigitRenderState,
        isAlarmRinging: Boolean,
        isAlarmSnoozed: Boolean
    ): ClockPanelGeometry {
        val px = (min(boardRect.width, boardRect.height) / 64f).coerceIn(2f, 18f)

        // Subtle drop shadow underneath wall-mounted board
        drawRect(
            color = if (palette.isNight) {
                palette.ambientGlow.copy(alpha = 0.09f)
            } else {
                palette.tone3.copy(alpha = 0.24f)
            },
            topLeft = Offset(
                (boardRect.left + px * 1.2f).roundToInt().toFloat(),
                (boardRect.top + px * 1.6f).roundToInt().toFloat()
            ),
            size = Size(boardRect.width, boardRect.height)
        )

        // Shaded 2-tone wall-mounting brackets protruding neatly on left and right edges
        drawWallMountBrackets(boardRect, px, palette)

        // Physical outer clock frame with crisp stroke + 1px recessed inner bevel
        val outerStroke = (px * 1.15f).coerceIn(2.2f, 5.0f)
        val innerInset = (px * 2.2f).coerceAtLeast(4f)
        val innerStroke = (px * 0.65f).coerceAtLeast(1.2f)
        val innerRect = drawPanelBezel(
            outerRect = boardRect,
            outerStroke = outerStroke,
            innerInset = innerInset,
            innerStroke = innerStroke,
            palette = palette
        )

        // Partition: Left ~68.5% = Giant HH:MM + AM/PM; Right ~31.5% = ALARM / MONTH|DATE / TEMP
        val splitX = (innerRect.left + innerRect.width * 0.685f).roundToInt().toFloat()
        drawLine(
            color = palette.borderStroke,
            start = Offset(splitX, innerRect.top + px * 1.5f),
            end = Offset(splitX, innerRect.bottom - px * 1.5f),
            strokeWidth = (px * 0.65f).coerceAtLeast(1.2f)
        )

        val mainZone = Rect(
            left = innerRect.left + innerRect.width * 0.025f,
            top = innerRect.top + innerRect.height * 0.07f,
            right = splitX - innerRect.width * 0.02f,
            bottom = innerRect.bottom - innerRect.height * 0.07f
        )

        val metrics = drawMainFourDigitClock(
            zone = mainZone,
            palette = palette,
            currentTime = currentTime,
            secondFloat = secondFloat,
            use24Hour = use24Hour,
            digitState = digitState
        )

        // Right Side Stacked LCD Readouts (ALARM, MONTH | DATE, TEMP)
        val sidePadX = innerRect.width * 0.018f
        val sideLeft = splitX + sidePadX
        val sideRight = innerRect.right - sidePadX
        val rowH = innerRect.height / 3f

        // Horizontal hairline dividers
        for (i in 1..2) {
            val y = (innerRect.top + rowH * i).roundToInt().toFloat()
            drawLine(
                color = palette.borderStroke,
                start = Offset(splitX + px * 1.5f, y),
                end = Offset(innerRect.right - px * 1.5f, y),
                strokeWidth = (px * 0.65f).coerceAtLeast(1.2f)
            )
        }

        val alarmRect = Rect(sideLeft, innerRect.top, sideRight, innerRect.top + rowH)
        val dateRect = Rect(sideLeft, innerRect.top + rowH, sideRight, innerRect.top + rowH * 2f)
        val tempRect = Rect(sideLeft, innerRect.top + rowH * 2f, sideRight, innerRect.bottom)

        drawAlarmCell(
            rect = alarmRect,
            palette = palette,
            alarm = alarm,
            use24Hour = use24Hour,
            isRinging = isAlarmRinging,
            isSnoozed = isAlarmSnoozed,
            secondFloat = secondFloat
        )
        drawDateCell(
            rect = dateRect,
            palette = palette,
            currentTime = currentTime
        )
        drawTempCell(
            rect = tempRect,
            palette = palette,
            weather = weather,
            tempUnit = tempUnit
        )

        return ClockPanelGeometry(
            boardRect = boardRect,
            digitsBandLeft = metrics.bandLeft,
            digitsBandRight = metrics.bandRight,
            digitRects = metrics.digitRects,
            alarmRect = alarmRect,
            digitThickness = metrics.thickness,
            slantFactor = metrics.slantFactor
        )
    }

    // -------------------------------------------------------------------------
    // Adaptive Split View: Left ~55% Classic Tabletop Digital LCD Clock Face
    // -------------------------------------------------------------------------

    fun DrawScope.drawSplitClockPanel(
        panelRect: Rect,
        palette: LcdPalette,
        currentTime: LocalDateTime,
        secondFloat: Float,
        use24Hour: Boolean,
        alarm: AlarmConfig,
        weather: WeatherState,
        tempUnit: TempUnit,
        digitState: ClockDigitRenderState,
        isAlarmRinging: Boolean,
        isAlarmSnoozed: Boolean
    ): ClockPanelGeometry {
        val px = (min(panelRect.width, panelRect.height) / 76f).coerceIn(2f, 16f)

        // Outer LCD faceplate matching Split View Diorama Pane outer stroke + 1px recessed bevel
        val outerStroke = computeSplitOuterBezelStroke(panelRect)
        val inset = (px * 2.2f).coerceAtLeast(5f)
        val innerStroke = (px * 0.6f).coerceAtLeast(1.1f)
        val innerRect = drawPanelBezel(
            outerRect = panelRect,
            outerStroke = outerStroke,
            innerInset = inset,
            innerStroke = innerStroke,
            palette = palette
        )

        // Upper ~63%: Giant HH:MM + AM/PM
        val dividerY = (innerRect.top + innerRect.height * 0.63f).roundToInt().toFloat()
        val mainZone = Rect(
            left = innerRect.left + innerRect.width * 0.035f,
            top = innerRect.top + innerRect.height * 0.06f,
            right = innerRect.right - innerRect.width * 0.035f,
            bottom = dividerY - innerRect.height * 0.05f
        )

        val metrics = drawMainFourDigitClock(
            zone = mainZone,
            palette = palette,
            currentTime = currentTime,
            secondFloat = secondFloat,
            use24Hour = use24Hour,
            digitState = digitState
        )

        // Crisp horizontal hairline divider
        drawLine(
            color = palette.borderStroke,
            start = Offset(innerRect.left + px * 2f, dividerY),
            end = Offset(innerRect.right - px * 2f, dividerY),
            strokeWidth = (px * 0.7f).coerceAtLeast(1.2f)
        )

        // Lower ~37%: 3 crisp side-by-side classic tabletop LCD readout cells
        val cellTop = dividerY + px * 1.2f
        val cellBottom = innerRect.bottom - px * 1.2f
        val col1End = (innerRect.left + innerRect.width * 0.36f).roundToInt().toFloat()
        val col2End = (innerRect.left + innerRect.width * 0.69f).roundToInt().toFloat()

        drawLine(
            color = palette.borderStroke,
            start = Offset(col1End, dividerY + px * 2f),
            end = Offset(col1End, innerRect.bottom - px * 2f),
            strokeWidth = (px * 0.65f).coerceAtLeast(1.2f)
        )
        drawLine(
            color = palette.borderStroke,
            start = Offset(col2End, dividerY + px * 2f),
            end = Offset(col2End, innerRect.bottom - px * 2f),
            strokeWidth = (px * 0.65f).coerceAtLeast(1.2f)
        )

        val pad = innerRect.width * 0.018f
        val alarmRect = Rect(innerRect.left + pad, cellTop, col1End - pad, cellBottom)
        val dateRect = Rect(col1End + pad, cellTop, col2End - pad, cellBottom)
        val tempRect = Rect(col2End + pad, cellTop, innerRect.right - pad, cellBottom)

        drawAlarmCell(
            rect = alarmRect,
            palette = palette,
            alarm = alarm,
            use24Hour = use24Hour,
            isRinging = isAlarmRinging,
            isSnoozed = isAlarmSnoozed,
            secondFloat = secondFloat
        )
        drawDateCell(
            rect = dateRect,
            palette = palette,
            currentTime = currentTime
        )
        drawTempCell(
            rect = tempRect,
            palette = palette,
            weather = weather,
            tempUnit = tempUnit
        )

        return ClockPanelGeometry(
            boardRect = panelRect,
            digitsBandLeft = metrics.bandLeft,
            digitsBandRight = metrics.bandRight,
            digitRects = metrics.digitRects,
            alarmRect = alarmRect,
            digitThickness = metrics.thickness,
            slantFactor = metrics.slantFactor
        )
    }

    /**
     * Draws a symmetric outer bezel + 1px recessed inner bevel (`tone0` top/left highlight +
     * `tone3` bottom/right shadow) for the Split View Diorama Pane so both side-by-side panels
     * share identical frame craftsmanship.
     */
    fun DrawScope.drawMatchingSplitPanelFrame(
        panelRect: Rect,
        referenceRect: Rect,
        palette: LcdPalette
    ) {
        val outerStroke = computeSplitOuterBezelStroke(referenceRect)
        drawRect(
            color = palette.tone4,
            topLeft = panelRect.topLeft,
            size = panelRect.size,
            style = Stroke(width = outerStroke)
        )
        drawRecessedInnerBevel(
            rect = panelRect,
            inset = outerStroke * 0.5f + 0.5f,
            palette = palette,
            strokePx = (outerStroke * 0.42f).coerceIn(1f, 2f)
        )
    }

    // -------------------------------------------------------------------------
    // Shared Panel Bezel, 1px Recessed Bevel & Shaded 2-Tone Wall Brackets
    // -------------------------------------------------------------------------

    private fun DrawScope.drawPanelBezel(
        outerRect: Rect,
        outerStroke: Float,
        innerInset: Float,
        innerStroke: Float,
        palette: LcdPalette
    ): Rect {
        // Outer faceplate fill & crisp frame border
        drawRect(
            color = palette.clockPanelBg,
            topLeft = outerRect.topLeft,
            size = outerRect.size
        )
        drawRect(
            color = palette.tone4,
            topLeft = outerRect.topLeft,
            size = outerRect.size,
            style = Stroke(width = outerStroke)
        )

        // Subtle 1px recessed inner bevel inside outer bezel (tone0 top/left + tone3 bottom/right)
        drawRecessedInnerBevel(
            rect = outerRect,
            inset = outerStroke * 0.5f + 0.5f,
            palette = palette,
            strokePx = (outerStroke * 0.42f).coerceIn(1f, 2f)
        )

        // Recessed inner LCD glass pane
        val innerRect = Rect(
            left = (outerRect.left + innerInset).roundToInt().toFloat(),
            top = (outerRect.top + innerInset).roundToInt().toFloat(),
            right = (outerRect.right - innerInset).roundToInt().toFloat(),
            bottom = (outerRect.bottom - innerInset).roundToInt().toFloat()
        )
        if (palette.isNight) {
            drawRect(
                color = palette.ambientGlow.copy(alpha = 0.055f),
                topLeft = innerRect.topLeft,
                size = innerRect.size
            )
        }
        drawRect(
            color = palette.borderStroke,
            topLeft = innerRect.topLeft,
            size = innerRect.size,
            style = Stroke(width = innerStroke)
        )
        // Subtle 1px inner glass bevel
        drawRecessedInnerBevel(
            rect = innerRect,
            inset = innerStroke * 0.5f + 0.5f,
            palette = palette,
            strokePx = 1f,
            alphaScale = 0.75f
        )
        return innerRect
    }

    private fun DrawScope.drawRecessedInnerBevel(
        rect: Rect,
        inset: Float,
        palette: LcdPalette,
        strokePx: Float,
        alphaScale: Float = 1f
    ) {
        val l = (rect.left + inset).roundToInt().toFloat()
        val t = (rect.top + inset).roundToInt().toFloat()
        val r = (rect.right - inset).roundToInt().toFloat()
        val b = (rect.bottom - inset).roundToInt().toFloat()
        if (r <= l + 2f || b <= t + 2f) return

        // In Night Glow, tone0 is obsidian shadow and tone3 carries the warm rim highlight
        val topLeftColor = if (palette.isNight) {
            palette.tone3.copy(alpha = 0.36f * alphaScale)
        } else {
            palette.tone0.copy(alpha = 0.85f * alphaScale)
        }
        val bottomRightColor = if (palette.isNight) {
            palette.tone0.copy(alpha = 0.72f * alphaScale)
        } else {
            palette.tone3.copy(alpha = 0.65f * alphaScale)
        }

        drawLine(color = topLeftColor, start = Offset(l, t), end = Offset(r, t), strokeWidth = strokePx)
        drawLine(color = topLeftColor, start = Offset(l, t), end = Offset(l, b), strokeWidth = strokePx)
        drawLine(color = bottomRightColor, start = Offset(l, b), end = Offset(r, b), strokeWidth = strokePx)
        drawLine(color = bottomRightColor, start = Offset(r, t), end = Offset(r, b), strokeWidth = strokePx)
    }

    private fun DrawScope.drawWallMountBrackets(
        boardRect: Rect,
        px: Float,
        palette: LcdPalette
    ) {
        val bracketW = (px * 3.4f).roundToInt().toFloat().coerceAtLeast(6f)
        val bracketH = (boardRect.height * 0.24f).coerceIn(px * 6f, px * 16f).roundToInt().toFloat()
        val topY = (boardRect.center.y - bracketH * 0.5f).roundToInt().toFloat()
        val strokeW = (px * 0.85f).coerceIn(1.5f, 3.0f)

        val leftRect = Rect(boardRect.left - bracketW, topY, boardRect.left, topY + bracketH)
        val rightRect = Rect(boardRect.right, topY, boardRect.right + bracketW, topY + bracketH)

        val hiBevel = if (palette.isNight) palette.tone3.copy(alpha = 0.38f) else palette.tone0.copy(alpha = 0.78f)
        val loBevel = if (palette.isNight) palette.tone0.copy(alpha = 0.80f) else palette.tone3.copy(alpha = 0.75f)
        val flangeShade = if (palette.isNight) palette.tone0.copy(alpha = 0.55f) else palette.tone3.copy(alpha = 0.55f)
        val boltGlint = if (palette.isNight) palette.lampGlow.copy(alpha = 0.80f) else palette.tone0.copy(alpha = 0.85f)

        for ((isLeft, bRect) in listOf(true to leftRect, false to rightRect)) {
            // Soft cast shadow on wall underneath bracket
            drawRect(
                color = if (palette.isNight) {
                    palette.tone0.copy(alpha = 0.45f)
                } else {
                    palette.tone3.copy(alpha = 0.26f)
                },
                topLeft = Offset(bRect.left + px * 0.5f, bRect.top + px * 1.0f),
                size = bRect.size
            )

            // 2-tone metallic plate fill (tone2 base + highlight top lip + shaded flange)
            drawRect(color = palette.tone2, topLeft = bRect.topLeft, size = bRect.size)

            val flangeW = (bracketW * 0.34f).coerceAtLeast(2f)
            val shadeLeft = if (isLeft) bRect.right - flangeW else bRect.left
            drawRect(
                color = flangeShade,
                topLeft = Offset(shadeLeft, bRect.top),
                size = Size(flangeW, bRect.height)
            )
            // Top bevel highlight strip
            val hlH = (px * 0.7f).coerceIn(1.2f, 2.5f)
            drawRect(
                color = hiBevel,
                topLeft = Offset(bRect.left + strokeW * 0.5f, bRect.top + strokeW * 0.5f),
                size = Size((bRect.width - strokeW).coerceAtLeast(1f), hlH)
            )
            // Bottom underside shadow strip
            drawRect(
                color = loBevel,
                topLeft = Offset(bRect.left + strokeW * 0.5f, bRect.bottom - strokeW * 0.5f - hlH),
                size = Size((bRect.width - strokeW).coerceAtLeast(1f), hlH)
            )

            // Outer silhouette stroke
            drawRect(
                color = palette.tone4,
                topLeft = bRect.topLeft,
                size = bRect.size,
                style = Stroke(width = strokeW)
            )

            // Shaded mounting bolt rivets (top & bottom) with specular top-left glint
            val boltSize = (px * 1.35f).coerceAtLeast(3f)
            val boltX = (bRect.center.x - boltSize * 0.5f).roundToInt().toFloat()
            val topBoltY = (bRect.top + px * 1.4f).roundToInt().toFloat()
            val botBoltY = (bRect.bottom - px * 1.4f - boltSize).roundToInt().toFloat()
            for (by in listOf(topBoltY, botBoltY)) {
                drawRect(
                    color = palette.tone4,
                    topLeft = Offset(boltX, by),
                    size = Size(boltSize, boltSize)
                )
                drawRect(
                    color = boltGlint,
                    topLeft = Offset(boltX, by),
                    size = Size((boltSize * 0.42f).coerceAtLeast(1f), (boltSize * 0.42f).coerceAtLeast(1f))
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Main Giant 4-Digit HH:MM + Blinking Colon + AM/PM Indicator
    // -------------------------------------------------------------------------

    private fun DrawScope.drawMainFourDigitClock(
        zone: Rect,
        palette: LcdPalette,
        currentTime: LocalDateTime,
        secondFloat: Float,
        use24Hour: Boolean,
        digitState: ClockDigitRenderState
    ): MainClockMetrics {
        // Reserve a slim left strip for AM / PM indicator (classic matte LCD placement)
        val amPmStripW = if (use24Hour) zone.width * 0.08f else zone.width * 0.105f
        val digitsZoneLeft = zone.left + amPmStripW
        val digitsZoneW = (zone.right - digitsZoneLeft).coerceAtLeast(10f)

        // Compute balanced digit width & height so 4 digits + colon fit comfortably with zero clipping
        val colonRatio = 0.34f
        val gapRatio = 0.14f
        val totalWidthUnits = 4f + 2f * gapRatio + colonRatio + 0.16f
        val maxDigitWByWidth = digitsZoneW / totalWidthUnits
        val maxDigitHByWidth = maxDigitWByWidth / 0.56f
        val digitH = min(zone.height * 0.92f, maxDigitHByWidth)
        val digitW = digitH * 0.56f
        val gap = digitW * gapRatio
        val colonW = digitW * colonRatio
        val colonPad = digitW * 0.08f

        val actualBandW = 4f * digitW + 2f * gap + colonW + 2f * colonPad
        val startX = digitsZoneLeft + (digitsZoneW - actualBandW) * 0.5f
        val topY = zone.center.y - digitH * 0.5f

        val h1Rect = Rect(startX, topY, startX + digitW, topY + digitH)
        val h2Rect = Rect(h1Rect.right + gap, topY, h1Rect.right + gap + digitW, topY + digitH)
        val colonCenterX = h2Rect.right + colonPad + colonW * 0.5f
        val m1Left = h2Rect.right + colonPad * 2f + colonW
        val m1Rect = Rect(m1Left, topY, m1Left + digitW, topY + digitH)
        val m2Rect = Rect(m1Rect.right + gap, topY, m1Rect.right + gap + digitW, topY + digitH)
        val digitRects = listOf(h1Rect, h2Rect, m1Rect, m2Rect)

        // AM / PM (or 24H) crisp stacked LCD indicator clamped cleanly to variable-width glyph bounds
        val labelPx = (digitH / 38f).coerceIn(1.8f, 14f)
        val amPmCenterX = zone.left + (amPmStripW * 0.45f)
        if (use24Hour) {
            val px24 = min(labelPx, (amPmStripW * 0.82f) / 11f).coerceAtLeast(1.4f)
            val w24 = measurePixelTextWidth("24H", px24)
            drawPixelText(
                text = "24H",
                left = (amPmCenterX - w24 * 0.5f).roundToInt().toFloat(),
                top = (topY + digitH * 0.10f).roundToInt().toFloat(),
                px = px24,
                color = palette.inkSecondary
            )
        } else {
            val isPm = currentTime.hour >= 12
            val amPmPx = min(labelPx * 1.05f, (amPmStripW * 0.82f) / 9f).coerceAtLeast(1.4f)
            val amW = measurePixelTextWidth("AM", amPmPx)
            val pmW = measurePixelTextWidth("PM", amPmPx)
            drawPixelText(
                text = "AM",
                left = (amPmCenterX - amW * 0.5f).roundToInt().toFloat(),
                top = (topY + digitH * 0.12f).roundToInt().toFloat(),
                px = amPmPx,
                color = if (!isPm) palette.inkPrimary else palette.ghostSegment
            )
            drawPixelText(
                text = "PM",
                left = (amPmCenterX - pmW * 0.5f).roundToInt().toFloat(),
                top = (topY + digitH * 0.34f).roundToInt().toFloat(),
                px = amPmPx,
                color = if (isPm) palette.inkPrimary else palette.ghostSegment
            )
        }

        // Draw static ghost + lit 7-segment bars ONLY (detaching/attaching/in-flight bars are
        // drawn by drawClockMechanicsOverlay in exact single-source contact with mechanic hands!)
        val thickness = (digitW * 0.185f).coerceAtLeast(3f)
        val slantFactor = 0.055f
        for (i in 0..3) {
            val rect = digitRects[i]
            val litSet = digitState.litSegmentsPerDigit.getOrElse(i) { emptySet() }
            drawSevenSegmentDigit(
                rect = rect,
                litSegments = litSet,
                thickness = thickness,
                palette = palette,
                slantFactor = slantFactor,
                withNightHalo = palette.isNight
            )
        }

        // Gentle 1Hz blinking LCD colon between HH and MM
        val fracSec = secondFloat - floor(secondFloat)
        val colonAlpha = if (fracSec < 0.55f) 1f else 0.22f
        val dotSize = (thickness * 0.96f).coerceAtLeast(3.5f)
        val slantOffsetTop = digitH * slantFactor * 0.32f
        val slantOffsetBot = -digitH * slantFactor * 0.32f
        val dotTopY = topY + digitH * 0.31f
        val dotBotY = topY + digitH * 0.69f

        // Ghost colon dots always faintly visible
        drawRoundRect(
            color = palette.ghostSegment,
            topLeft = Offset(colonCenterX + slantOffsetTop - dotSize * 0.5f, dotTopY - dotSize * 0.5f),
            size = Size(dotSize, dotSize),
            cornerRadius = CornerRadius(dotSize * 0.18f, dotSize * 0.18f)
        )
        drawRoundRect(
            color = palette.ghostSegment,
            topLeft = Offset(colonCenterX + slantOffsetBot - dotSize * 0.5f, dotBotY - dotSize * 0.5f),
            size = Size(dotSize, dotSize),
            cornerRadius = CornerRadius(dotSize * 0.18f, dotSize * 0.18f)
        )
        // Lit blinking colon dots
        val litColonColor = palette.inkPrimary.copy(alpha = colonAlpha)
        drawRoundRect(
            color = litColonColor,
            topLeft = Offset(colonCenterX + slantOffsetTop - dotSize * 0.5f, dotTopY - dotSize * 0.5f),
            size = Size(dotSize, dotSize),
            cornerRadius = CornerRadius(dotSize * 0.18f, dotSize * 0.18f)
        )
        drawRoundRect(
            color = litColonColor,
            topLeft = Offset(colonCenterX + slantOffsetBot - dotSize * 0.5f, dotBotY - dotSize * 0.5f),
            size = Size(dotSize, dotSize),
            cornerRadius = CornerRadius(dotSize * 0.18f, dotSize * 0.18f)
        )

        return MainClockMetrics(
            digitRects = digitRects,
            bandLeft = h1Rect.left,
            bandRight = m2Rect.right,
            thickness = thickness,
            slantFactor = slantFactor
        )
    }

    // -------------------------------------------------------------------------
    // Secondary LCD Readout Cells: ALARM, MONTH | DATE, TEMP
    // -------------------------------------------------------------------------

    private fun DrawScope.drawAlarmCell(
        rect: Rect,
        palette: LcdPalette,
        alarm: AlarmConfig,
        use24Hour: Boolean,
        isRinging: Boolean,
        isSnoozed: Boolean,
        secondFloat: Float
    ) {
        val labelPx = min(rect.height / 26f, rect.width / 44f).coerceIn(1.5f, 12f)
        val topY = (rect.top + rect.height * 0.12f).roundToInt().toFloat()

        // Header row: "ALARM" (or "SNOOZE") + crisp pixel bell icon
        drawPixelText(
            text = if (isSnoozed) "SNOOZE" else "ALARM",
            left = (rect.left + labelPx).roundToInt().toFloat(),
            top = topY,
            px = labelPx,
            color = if (alarm.enabled || isRinging) palette.inkSecondary else palette.ghostSegment
        )

        val bellShake = if (isRinging) sin(secondFloat * 36f) * labelPx * 0.9f else 0f
        val bellPx = (labelPx * 0.85f).coerceAtLeast(1.2f)
        val bellX = (rect.right - labelPx * 6.5f + bellShake).roundToInt().toFloat()
        val bellY = (topY - labelPx * 0.3f).roundToInt().toFloat()
        val bellColor = when {
            isRinging -> palette.inkPrimary
            alarm.enabled -> palette.inkPrimary
            else -> palette.ghostSegment
        }
        drawTinyBellIcon(bellX, bellY, bellPx, bellColor)

        // Small crisp 7-segment alarm time
        val digitAreaTop = topY + labelPx * 7.2f
        val digitAreaH = (rect.bottom - digitAreaTop - rect.height * 0.10f).coerceAtLeast(8f)
        val (timeChars, period) = if (use24Hour) {
            val formatted = alarm.time.format24h()
            formatted to null
        } else {
            val (t, p) = alarm.time.format12h()
            val padded = if (t.length == 4) " $t" else t // " 6:30" or "12:30"
            padded to p
        }

        val showBlink = !isRinging || ((secondFloat * 4f).toInt() % 2 == 0)
        val dimColor = if (alarm.enabled && showBlink) palette.inkPrimary else palette.inkSecondary.copy(alpha = 0.45f)

        val amPmPx = labelPx * 0.9f
        val periodWidth = if (period != null) measurePixelTextWidth(period, amPmPx) else 0f
        val amPmReserve = if (period != null) periodWidth + labelPx * 2.4f else 0f

        val numRect = Rect(
            left = rect.left + amPmReserve,
            top = digitAreaTop,
            right = rect.right - labelPx,
            bottom = digitAreaTop + digitAreaH
        )
        val actualBounds = drawSmallSevenSegmentString(
            text = timeChars,
            rect = numRect,
            palette = palette,
            litColorOverride = dimColor
        )

        // Anchor AM/PM crisply right beside the rendered alarm digits (top + 8% height)
        if (period != null) {
            val periodX = (actualBounds.left - periodWidth - labelPx * 1.4f)
                .coerceAtLeast(rect.left + labelPx)
                .roundToInt()
                .toFloat()
            val periodY = (actualBounds.top + actualBounds.height * 0.08f).roundToInt().toFloat()
            drawPixelText(
                text = period,
                left = periodX,
                top = periodY,
                px = amPmPx,
                color = if (alarm.enabled) palette.inkSecondary else palette.ghostSegment
            )
        }
    }

    private fun DrawScope.drawDateCell(
        rect: Rect,
        palette: LcdPalette,
        currentTime: LocalDateTime
    ) {
        val labelPx = min(rect.height / 26f, rect.width / 50f).coerceIn(1.4f, 12f)
        val topY = (rect.top + rect.height * 0.12f).roundToInt().toFloat()
        val midX = rect.center.x.roundToInt().toFloat()

        drawPixelText(
            text = "MONTH",
            left = (rect.left + labelPx).roundToInt().toFloat(),
            top = topY,
            px = labelPx,
            color = palette.inkSecondary
        )
        drawPixelText(
            text = "DATE",
            left = (midX + labelPx * 2f).roundToInt().toFloat(),
            top = topY,
            px = labelPx,
            color = palette.inkSecondary
        )

        val digitAreaTop = topY + labelPx * 7.2f
        val digitAreaH = (rect.bottom - digitAreaTop - rect.height * 0.10f).coerceAtLeast(8f)

        val monthStr = String.format(Locale.US, "%02d", currentTime.monthValue)
        val dayStr = String.format(Locale.US, "%02d", currentTime.dayOfMonth)

        val leftRect = Rect(rect.left + labelPx, digitAreaTop, midX - labelPx * 1.5f, digitAreaTop + digitAreaH)
        val rightRect = Rect(midX + labelPx * 1.5f, digitAreaTop, rect.right - labelPx, digitAreaTop + digitAreaH)

        drawSmallSevenSegmentString(monthStr, leftRect, palette)
        // Subtle vertical divider tick between month and date
        drawLine(
            color = palette.borderStroke,
            start = Offset(midX, digitAreaTop + digitAreaH * 0.12f),
            end = Offset(midX, digitAreaTop + digitAreaH * 0.88f),
            strokeWidth = (labelPx * 0.6f).coerceAtLeast(1f)
        )
        drawSmallSevenSegmentString(dayStr, rightRect, palette)
    }

    private fun DrawScope.drawTempCell(
        rect: Rect,
        palette: LcdPalette,
        weather: WeatherState,
        tempUnit: TempUnit
    ) {
        val labelPx = min(rect.height / 26f, rect.width / 44f).coerceIn(1.5f, 12f)
        val topY = (rect.top + rect.height * 0.12f).roundToInt().toFloat()

        drawPixelText(
            text = "TEMP",
            left = (rect.left + labelPx).roundToInt().toFloat(),
            top = topY,
            px = labelPx,
            color = palette.inkSecondary
        )

        val unitText = if (tempUnit == TempUnit.CELSIUS) "°C" else "°F"
        val unitPx = labelPx * 1.1f
        val unitWidth = measurePixelTextWidth(unitText, unitPx)
        val displayVal = weather.displayTemperature(tempUnit)
        val tempStr = String.format(Locale.US, "%.1f", displayVal)

        val digitAreaTop = topY + labelPx * 7.2f
        val digitAreaH = (rect.bottom - digitAreaTop - rect.height * 0.10f).coerceAtLeast(8f)
        val unitReserve = unitWidth + labelPx * 2.4f

        val numRect = Rect(
            left = rect.left + labelPx,
            top = digitAreaTop,
            right = (rect.right - unitReserve).coerceAtLeast(rect.left + 12f),
            bottom = digitAreaTop + digitAreaH
        )
        val actualBounds = drawSmallSevenSegmentString(tempStr, numRect, palette)

        // Anchor °C / °F directly beside the rendered digits' actual top-right bounds
        val unitX = (actualBounds.right + labelPx * 1.4f)
            .coerceAtMost((rect.right - unitWidth - labelPx * 0.4f).coerceAtLeast(actualBounds.right))
            .roundToInt()
            .toFloat()
        val unitY = actualBounds.top.roundToInt().toFloat()
        drawPixelText(
            text = unitText,
            left = unitX,
            top = unitY,
            px = unitPx,
            color = palette.inkPrimary
        )
    }

    private fun DrawScope.drawTinyBellIcon(x: Float, y: Float, px: Float, color: Color) {
        drawPx(x, y, 2, 0, 2, 1, px, color)
        drawPx(x, y, 1, 1, 4, 3, px, color)
        drawPx(x, y, 0, 4, 6, 1, px, color)
        drawPx(x, y, 2, 5, 2, 1, px, color)
    }

    // -------------------------------------------------------------------------
    // Small Secondary 7-Segment String Renderer (returns actual rendered bounds!)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawSmallSevenSegmentString(
        text: String,
        rect: Rect,
        palette: LcdPalette,
        litColorOverride: Color? = null
    ): Rect {
        if (text.isEmpty() || rect.width <= 4f || rect.height <= 4f) return rect

        var units = 0f
        for (i in text.indices) {
            units += when (text[i]) {
                ':', '.' -> 0.32f
                else -> 1.0f
            }
            if (i < text.lastIndex) units += 0.22f
        }

        val maxW = rect.width / units
        val digitH = min(rect.height * 0.94f, maxW / 0.56f)
        val digitW = digitH * 0.56f
        val gap = digitW * 0.22f
        val totalW = units * digitW
        val startX = rect.left + (rect.width - totalW) * 0.5f
        val topY = rect.center.y - digitH * 0.5f
        val thickness = (digitW * 0.19f).coerceAtLeast(1.8f)
        val ink = litColorOverride ?: palette.inkPrimary

        var cursorX = startX
        for (ch in text) {
            when (ch) {
                ':' -> {
                    val cx = cursorX + digitW * 0.16f
                    val d = (thickness * 0.95f).coerceAtLeast(2f)
                    drawRect(ink, Offset(cx - d * 0.5f, topY + digitH * 0.28f), Size(d, d))
                    drawRect(ink, Offset(cx - d * 0.5f, topY + digitH * 0.66f), Size(d, d))
                    cursorX += digitW * 0.32f + gap
                }

                '.' -> {
                    val cx = cursorX + digitW * 0.16f
                    val d = (thickness * 1.05f).coerceAtLeast(2.2f)
                    drawRect(ink, Offset(cx - d * 0.5f, topY + digitH - d), Size(d, d))
                    cursorX += digitW * 0.32f + gap
                }

                else -> {
                    val dRect = Rect(cursorX, topY, cursorX + digitW, topY + digitH)
                    drawSevenSegmentDigit(
                        rect = dRect,
                        litSegments = SevenSegmentModel.segmentsForChar(ch),
                        thickness = thickness,
                        palette = palette,
                        litColorOverride = ink,
                        slantFactor = 0.05f,
                        withNightHalo = false
                    )
                    cursorX += digitW + gap
                }
            }
        }

        return Rect(
            left = startX,
            top = topY,
            right = startX + totalW,
            bottom = topY + digitH
        )
    }

    // -------------------------------------------------------------------------
    // Hexagonal Beveled 7-Segment Geometry
    // -------------------------------------------------------------------------

    fun DrawScope.drawSevenSegmentDigit(
        rect: Rect,
        litSegments: Set<SegmentId>,
        thickness: Float,
        palette: LcdPalette,
        litColorOverride: Color? = null,
        slantFactor: Float = 0.055f,
        withNightHalo: Boolean = false
    ) {
        val litColor = litColorOverride ?: palette.inkPrimary
        val ghostColor = palette.ghostSegment

        // 1) Faint unlit ghost bars (always present, authentic physical LCD glass)
        for (seg in SegmentId.entries) {
            if (seg !in litSegments) {
                val path = buildSegmentPath(rect, seg, thickness, slantFactor)
                drawPath(path = path, color = ghostColor)
            }
        }

        // 2) Subtle outer glow halo in Night Glow mode
        if (withNightHalo && litSegments.isNotEmpty()) {
            val haloColor = palette.ambientGlow.copy(alpha = 0.20f)
            for (seg in litSegments) {
                val path = buildSegmentPath(rect, seg, thickness * 1.24f, slantFactor)
                drawPath(path = path, color = haloColor)
            }
        }

        // 3) Crisp lit hexagonal LCD bars
        for (seg in litSegments) {
            val path = buildSegmentPath(rect, seg, thickness, slantFactor)
            drawPath(path = path, color = litColor)
        }
    }

    /**
     * Computes exact center, bar length, and screen-space rotation angle for a single
     * 7-segment slot inside [rect], matching [buildSegmentPath] so physical bars detach,
     * rotate, carry, and lock in with zero geometric discontinuity.
     */
    private fun computeSegmentSlotPose(
        rect: Rect,
        seg: SegmentId,
        t: Float,
        slantFactor: Float
    ): SegmentSlotPose {
        val gap = (t * 0.16f).coerceAtLeast(1.1f)
        val halfT = t * 0.5f
        val midY = rect.center.y
        val slantDeg = Math.toDegrees(atan(slantFactor.toDouble())).toFloat()

        fun skewX(x: Float, y: Float): Float {
            val normalizedY = (midY - y) / rect.height.coerceAtLeast(1f)
            return x + normalizedY * rect.height * slantFactor
        }

        return when (seg) {
            SegmentId.A -> {
                val x1 = rect.left + halfT + gap
                val x2 = rect.right - halfT - gap
                val y = rect.top + halfT
                SegmentSlotPose(
                    center = Offset(skewX((x1 + x2) * 0.5f, y), y),
                    length = (x2 - x1).coerceAtLeast(t),
                    angleDeg = 0f
                )
            }

            SegmentId.D -> {
                val x1 = rect.left + halfT + gap
                val x2 = rect.right - halfT - gap
                val y = rect.bottom - halfT
                SegmentSlotPose(
                    center = Offset(skewX((x1 + x2) * 0.5f, y), y),
                    length = (x2 - x1).coerceAtLeast(t),
                    angleDeg = 0f
                )
            }

            SegmentId.G -> {
                val x1 = rect.left + halfT + gap
                val x2 = rect.right - halfT - gap
                val y = midY
                SegmentSlotPose(
                    center = Offset(skewX((x1 + x2) * 0.5f, y), y),
                    length = (x2 - x1).coerceAtLeast(t),
                    angleDeg = 0f
                )
            }

            SegmentId.F -> {
                val x = rect.left + halfT
                val y1 = rect.top + halfT + gap
                val y2 = midY - gap
                val cy = (y1 + y2) * 0.5f
                val len = hypot(skewX(x, y2) - skewX(x, y1), y2 - y1).coerceAtLeast(t)
                SegmentSlotPose(
                    center = Offset(skewX(x, cy), cy),
                    length = len,
                    angleDeg = 90f + slantDeg
                )
            }

            SegmentId.E -> {
                val x = rect.left + halfT
                val y1 = midY + gap
                val y2 = rect.bottom - halfT - gap
                val cy = (y1 + y2) * 0.5f
                val len = hypot(skewX(x, y2) - skewX(x, y1), y2 - y1).coerceAtLeast(t)
                SegmentSlotPose(
                    center = Offset(skewX(x, cy), cy),
                    length = len,
                    angleDeg = 90f + slantDeg
                )
            }

            SegmentId.B -> {
                val x = rect.right - halfT
                val y1 = rect.top + halfT + gap
                val y2 = midY - gap
                val cy = (y1 + y2) * 0.5f
                val len = hypot(skewX(x, y2) - skewX(x, y1), y2 - y1).coerceAtLeast(t)
                SegmentSlotPose(
                    center = Offset(skewX(x, cy), cy),
                    length = len,
                    angleDeg = 90f + slantDeg
                )
            }

            SegmentId.C -> {
                val x = rect.right - halfT
                val y1 = midY + gap
                val y2 = rect.bottom - halfT - gap
                val cy = (y1 + y2) * 0.5f
                val len = hypot(skewX(x, y2) - skewX(x, y1), y2 - y1).coerceAtLeast(t)
                SegmentSlotPose(
                    center = Offset(skewX(x, cy), cy),
                    length = len,
                    angleDeg = 90f + slantDeg
                )
            }
        }
    }

    /**
     * Draws a solid beveled hexagonal 7-segment bar centered at [center], rotated by [angleDeg],
     * with subtle machined edge highlight so carried/rotating bars look tangible and continuous.
     */
    private fun DrawScope.drawBeveledSegmentBar(
        center: Offset,
        length: Float,
        thickness: Float,
        angleDeg: Float,
        palette: LcdPalette,
        scale: Float = 1f,
        alpha: Float = 1f
    ) {
        val l = (length * scale).coerceAtLeast(2.5f)
        val t = (thickness * scale).coerceAtLeast(2.0f)
        val halfL = l * 0.5f
        val halfT = t * 0.5f
        val tip = halfT.coerceAtMost(halfL * 0.45f)

        val localPath = Path().apply {
            moveTo(-halfL, 0f)
            lineTo(-halfL + tip, -halfT)
            lineTo(halfL - tip, -halfT)
            lineTo(halfL, 0f)
            lineTo(halfL - tip, halfT)
            lineTo(-halfL + tip, halfT)
            close()
        }

        withTransform({
            translate(left = center.x, top = center.y)
            rotate(degrees = angleDeg, pivot = Offset.Zero)
        }) {
            if (palette.isNight) {
                drawPath(
                    path = localPath,
                    color = palette.ambientGlow.copy(alpha = 0.26f * alpha)
                )
            }
            drawPath(
                path = localPath,
                color = palette.inkPrimary.copy(alpha = alpha)
            )
            // Subtle machined top-edge glint so rotating/carried bars read crisply over sprites
            if (t >= 4f) {
                val glintInset = (tip * 1.15f).coerceAtMost(halfL * 0.7f)
                val glintColor = if (palette.isNight) {
                    palette.lampGlow.copy(alpha = 0.28f * alpha)
                } else {
                    palette.tone0.copy(alpha = 0.30f * alpha)
                }
                drawLine(
                    color = glintColor,
                    start = Offset(-halfL + glintInset, -halfT * 0.45f),
                    end = Offset(halfL - glintInset, -halfT * 0.45f),
                    strokeWidth = (t * 0.14f).coerceIn(1f, 2f)
                )
            }
        }
    }

    /**
     * Constructs a crisp 6-point hexagonal beveled polygon for a single 7-segment bar
     * with classic LCD slant and precision inter-segment miter gaps.
     */
    private fun buildSegmentPath(
        rect: Rect,
        seg: SegmentId,
        t: Float,
        slantFactor: Float
    ): Path {
        val gap = (t * 0.16f).coerceAtLeast(1.1f)
        val halfT = t * 0.5f
        val midY = rect.center.y

        fun skewX(x: Float, y: Float): Float {
            val normalizedY = (midY - y) / rect.height.coerceAtLeast(1f)
            return x + normalizedY * rect.height * slantFactor
        }

        val pts: List<Offset> = when (seg) {
            SegmentId.A -> {
                val x1 = rect.left + halfT + gap
                val x2 = rect.right - halfT - gap
                val y = rect.top + halfT
                listOf(
                    Offset(x1, y),
                    Offset(x1 + halfT, y - halfT),
                    Offset(x2 - halfT, y - halfT),
                    Offset(x2, y),
                    Offset(x2 - halfT, y + halfT),
                    Offset(x1 + halfT, y + halfT)
                )
            }

            SegmentId.D -> {
                val x1 = rect.left + halfT + gap
                val x2 = rect.right - halfT - gap
                val y = rect.bottom - halfT
                listOf(
                    Offset(x1, y),
                    Offset(x1 + halfT, y - halfT),
                    Offset(x2 - halfT, y - halfT),
                    Offset(x2, y),
                    Offset(x2 - halfT, y + halfT),
                    Offset(x1 + halfT, y + halfT)
                )
            }

            SegmentId.G -> {
                val x1 = rect.left + halfT + gap
                val x2 = rect.right - halfT - gap
                val y = midY
                listOf(
                    Offset(x1, y),
                    Offset(x1 + halfT, y - halfT),
                    Offset(x2 - halfT, y - halfT),
                    Offset(x2, y),
                    Offset(x2 - halfT, y + halfT),
                    Offset(x1 + halfT, y + halfT)
                )
            }

            SegmentId.F -> {
                val x = rect.left + halfT
                val y1 = rect.top + halfT + gap
                val y2 = midY - gap
                listOf(
                    Offset(x, y1),
                    Offset(x + halfT, y1 + halfT),
                    Offset(x + halfT, y2 - halfT),
                    Offset(x, y2),
                    Offset(x - halfT, y2 - halfT),
                    Offset(x - halfT, y1 + halfT)
                )
            }

            SegmentId.E -> {
                val x = rect.left + halfT
                val y1 = midY + gap
                val y2 = rect.bottom - halfT - gap
                listOf(
                    Offset(x, y1),
                    Offset(x + halfT, y1 + halfT),
                    Offset(x + halfT, y2 - halfT),
                    Offset(x, y2),
                    Offset(x - halfT, y2 - halfT),
                    Offset(x - halfT, y1 + halfT)
                )
            }

            SegmentId.B -> {
                val x = rect.right - halfT
                val y1 = rect.top + halfT + gap
                val y2 = midY - gap
                listOf(
                    Offset(x, y1),
                    Offset(x + halfT, y1 + halfT),
                    Offset(x + halfT, y2 - halfT),
                    Offset(x, y2),
                    Offset(x - halfT, y2 - halfT),
                    Offset(x - halfT, y1 + halfT)
                )
            }

            SegmentId.C -> {
                val x = rect.right - halfT
                val y1 = midY + gap
                val y2 = rect.bottom - halfT - gap
                listOf(
                    Offset(x, y1),
                    Offset(x + halfT, y1 + halfT),
                    Offset(x + halfT, y2 - halfT),
                    Offset(x, y2),
                    Offset(x - halfT, y2 - halfT),
                    Offset(x - halfT, y1 + halfT)
                )
            }
        }

        return Path().apply {
            val first = pts[0]
            moveTo(skewX(first.x, first.y), first.y)
            for (i in 1 until pts.size) {
                val p = pts[i]
                lineTo(skewX(p.x, p.y), p.y)
            }
            close()
        }
    }

    // -------------------------------------------------------------------------
    // Clock Mechanic & Multi-Digit Helper Crew Overlay (Single-Source Bar Conservation)
    // -------------------------------------------------------------------------

    /**
     * Renders the sleek industrial Clock Service Catwalk & Rail directly beneath the wall-mounted
     * digital clock board (Unified LCD — full screen width gantry with bolted under-brackets,
     * diagonal pixel-grated deck beam, delicate safety rail, and subtle separation shadow onto
     * Buddy's room wall below) OR a matching compact industrial service rail along the bottom
     * inner floor of the Left Clock Panel (Adaptive Split View).
     */
    fun DrawScope.drawClockServiceCatwalk(
        clipBounds: Rect,
        boardRect: Rect,
        catwalkFloorY: Float,
        u: Float,
        palette: LcdPalette
    ) {
        if (u <= 0f || clipBounds.width <= 4f) return

        val deckLeft = clipBounds.left.roundToInt().toFloat()
        val deckRight = clipBounds.right.roundToInt().toFloat()
        val deckW = (deckRight - deckLeft).coerceAtLeast(1f)
        val deckTopY = catwalkFloorY.roundToInt().toFloat()
        val isUnifiedGantry = boardRect.bottom < deckTopY - u * 1.5f

        val beamH = (if (isUnifiedGantry) 2.5f * u else 2.0f * u).roundToInt().toFloat().coerceAtLeast(4f)
        val beamBottomY = deckTopY + beamH
        val flangeH = (u * 0.65f).roundToInt().toFloat().coerceIn(1.5f, 3.5f)
        val topLipHi = if (palette.isNight) palette.tone3.copy(alpha = 0.65f) else palette.tone0.copy(alpha = 0.85f)
        val rivetHi = if (palette.isNight) palette.lampGlow.copy(alpha = 0.72f) else palette.tone0.copy(alpha = 0.85f)

        // 1. Delicate thin industrial safety handrail line behind the mechanic's ankles/knees
        val railH = if (isUnifiedGantry) u * 5.2f else u * 4.0f
        val railY = (deckTopY - railH).roundToInt().toFloat()
        val railStroke = (u * 0.42f).coerceIn(1.0f, 2.0f)
        val railColor = palette.tone3.copy(alpha = if (isUnifiedGantry) 0.52f else 0.38f)
        val stanchionColor = palette.tone3.copy(alpha = if (isUnifiedGantry) 0.42f else 0.30f)

        drawLine(
            color = railColor,
            start = Offset(deckLeft, railY),
            end = Offset(deckRight, railY),
            strokeWidth = railStroke
        )
        // Subtle mid safety wire on Unified gantry
        if (isUnifiedGantry) {
            val midWireY = (deckTopY - railH * 0.5f).roundToInt().toFloat()
            drawLine(
                color = railColor.copy(alpha = railColor.alpha * 0.65f),
                start = Offset(deckLeft, midWireY),
                end = Offset(deckRight, midWireY),
                strokeWidth = (railStroke * 0.75f).coerceAtLeast(1f)
            )
        }
        val postSpacing = (if (isUnifiedGantry) 22f else 24f) * u
        var postX = deckLeft + postSpacing * 0.5f
        while (postX < deckRight - u * 2f) {
            val sx = postX.roundToInt().toFloat()
            drawLine(
                color = stanchionColor,
                start = Offset(sx, railY),
                end = Offset(sx, deckTopY),
                strokeWidth = railStroke
            )
            postX += postSpacing
        }

        // 2. Unified Gantry: tiny steel under-brackets bolted directly beneath the clock board housing
        if (isUnifiedGantry) {
            val bracketTop = boardRect.bottom.roundToInt().toFloat()
            val bracketSpan = (deckTopY - bracketTop).coerceAtLeast(2f)
            val strutW = (u * 1.8f).roundToInt().toFloat().coerceAtLeast(3f)
            val flangeW = (u * 3.8f).roundToInt().toFloat().coerceAtLeast(6f)
            val flangeT = (u * 1.0f).roundToInt().toFloat().coerceAtLeast(2f)
            val anchorFracs = floatArrayOf(0.10f, 0.36f, 0.64f, 0.90f)
            for (frac in anchorFracs) {
                val bx = (boardRect.left + boardRect.width * frac).roundToInt().toFloat()
                // Top mounting plate bolted flush against clock housing bottom
                drawRect(
                    color = palette.tone4,
                    topLeft = Offset(bx - flangeW * 0.5f, bracketTop),
                    size = Size(flangeW, flangeT)
                )
                drawRect(
                    color = rivetHi,
                    topLeft = Offset(bx - flangeW * 0.5f + u * 0.5f, bracketTop + u * 0.2f),
                    size = Size((u * 0.7f).coerceAtLeast(1f), (u * 0.7f).coerceAtLeast(1f))
                )
                // Vertical steel hanger strut descending to catwalk deck
                drawRect(
                    color = palette.tone4,
                    topLeft = Offset(bx - strutW * 0.5f, bracketTop + flangeT),
                    size = Size(strutW, (bracketSpan - flangeT).coerceAtLeast(1f))
                )
                drawRect(
                    color = palette.tone2,
                    topLeft = Offset(bx - strutW * 0.25f, bracketTop + flangeT),
                    size = Size((strutW * 0.45f).coerceAtLeast(1f), (bracketSpan - flangeT).coerceAtLeast(1f))
                )
                // Small triangular gusset collar joining strut to catwalk deck
                drawRect(
                    color = palette.tone4,
                    topLeft = Offset(bx - flangeW * 0.42f, deckTopY - flangeT),
                    size = Size(flangeW * 0.84f, flangeT)
                )
            }
        }

        // 3. Architectural separation cast shadow directly under the catwalk beam onto Buddy's room wall
        if (isUnifiedGantry) {
            val nearShadowH = (u * 1.2f).roundToInt().toFloat().coerceAtLeast(2f)
            val farShadowH = (u * 1.6f).roundToInt().toFloat().coerceAtLeast(2f)
            val nearCol = if (palette.isNight) palette.tone0.copy(alpha = 0.65f) else palette.tone4.copy(alpha = 0.22f)
            val farCol = if (palette.isNight) palette.tone0.copy(alpha = 0.30f) else palette.tone3.copy(alpha = 0.10f)
            drawRect(
                color = nearCol,
                topLeft = Offset(deckLeft, beamBottomY),
                size = Size(deckW, nearShadowH)
            )
            drawRect(
                color = farCol,
                topLeft = Offset(deckLeft, beamBottomY + nearShadowH),
                size = Size(deckW, farShadowH)
            )
        }

        // 4. Main horizontal industrial steel catwalk beam with diagonal pixel-grated deck texture
        drawRect(
            color = palette.tone2,
            topLeft = Offset(deckLeft, deckTopY),
            size = Size(deckW, beamH)
        )

        // Subtle diagonal pixel-grated lattice ticks along steel web core
        val webTopY = deckTopY + flangeH
        val webH = (beamH - flangeH * 2f).coerceAtLeast(1f)
        val cellU = u.coerceAtLeast(1.5f)
        val stepPx = (4f * cellU).roundToInt().toFloat().coerceAtLeast(6f)
        val tickW = (cellU * 0.9f).roundToInt().toFloat().coerceAtLeast(1.5f)
        val tickH = (webH * 0.55f).coerceAtLeast(1f)
        var gx = deckLeft
        while (gx < deckRight) {
            val x0 = gx.roundToInt().toFloat()
            val x1 = (gx + tickW).roundToInt().toFloat()
            drawRect(
                color = palette.tone3,
                topLeft = Offset(x0, webTopY),
                size = Size(tickW, tickH)
            )
            drawRect(
                color = palette.tone3,
                topLeft = Offset(x1, webTopY + (webH - tickH)),
                size = Size(tickW, tickH)
            )
            gx += stepPx
        }

        // Top walking deck flange + specular edge highlight
        drawRect(
            color = palette.tone4,
            topLeft = Offset(deckLeft, deckTopY),
            size = Size(deckW, flangeH)
        )
        drawRect(
            color = topLipHi,
            topLeft = Offset(deckLeft, deckTopY),
            size = Size(deckW, (flangeH * 0.42f).coerceIn(1f, 1.5f))
        )

        // Bottom I-beam flange + subtle rivets every 16u
        drawRect(
            color = palette.tone4,
            topLeft = Offset(deckLeft, beamBottomY - flangeH),
            size = Size(deckW, flangeH)
        )
        val rivetStep = (16f * cellU).roundToInt().toFloat().coerceAtLeast(18f)
        val rivetSize = (cellU * 0.65f).coerceIn(1f, 2f)
        var rx = deckLeft + rivetStep * 0.5f
        while (rx < deckRight - rivetSize) {
            drawRect(
                color = rivetHi.copy(alpha = rivetHi.alpha * 0.72f),
                topLeft = Offset(rx.roundToInt().toFloat(), beamBottomY - flangeH * 0.75f),
                size = Size(rivetSize, rivetSize)
            )
            rx += rivetStep
        }
    }

    /**
     * Renders the optional Clock Service Catwalk & Rail together with the optional multi-digit
     * `helperMechanic` and `primaryMechanic`, their floor toolbags/parts carts (`bagBarCount`),
     * hooked library ladders, and every single-source in-flight beveled 7-segment bar
     * (`DISASSEMBLING`, `TRANSFERRING_BAR`, `CARRYING_OLD_BAR`, `STASHING_IN_BAG`,
     * `FETCHING_FROM_BAG`, `CARRYING_NEW_BAR`, and `ASSEMBLING`) plus wrench sparks and alarm
     * shockwaves — strictly clipped to [clipBounds] for true off-screen entry and exit.
     */
    fun DrawScope.drawClockMechanicsOverlay(
        geometry: ClockPanelGeometry,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        digitState: ClockDigitRenderState,
        clipBounds: Rect = geometry.boardRect,
        drawCatwalkDeck: Boolean = true,
        hookedToRail: Boolean = true
    ) {
        clipRect(
            left = clipBounds.left,
            top = clipBounds.top,
            right = clipBounds.right,
            bottom = clipBounds.bottom
        ) {
            if (drawCatwalkDeck) {
                drawClockServiceCatwalk(
                    clipBounds = clipBounds,
                    boardRect = geometry.boardRect,
                    catwalkFloorY = floorY,
                    u = px,
                    palette = palette
                )
            }

            val handledDetaching = mutableSetOf<Int>()
            val handledAttaching = mutableSetOf<Int>()

            digitState.helperMechanic?.let { helper ->
                if (helper.action != MechanicAction.HIDDEN) {
                    drawSingleMechanicCrew(
                        actor = helper,
                        geometry = geometry,
                        floorY = floorY,
                        u = px,
                        palette = palette,
                        digitState = digitState,
                        clipBounds = clipBounds,
                        hookedToRail = hookedToRail,
                        handledDetaching = handledDetaching,
                        handledAttaching = handledAttaching
                    )
                }
            }

            val primary = digitState.primaryMechanic
            if (primary.action != MechanicAction.HIDDEN) {
                drawSingleMechanicCrew(
                    actor = primary,
                    geometry = geometry,
                    floorY = floorY,
                    u = px,
                    palette = palette,
                    digitState = digitState,
                    clipBounds = clipBounds,
                    hookedToRail = hookedToRail,
                    handledDetaching = handledDetaching,
                    handledAttaching = handledAttaching
                )
            }

            // Defensive single-source safety net: if any detaching/attaching entry was not
            // claimed by an active actor, render it at its slot so a bar can never vanish.
            val thickness = geometry.digitThickness
            val slant = geometry.slantFactor
            for ((digitIdx, pair) in digitState.detachingSegments) {
                if (digitIdx !in handledDetaching && digitIdx in geometry.digitRects.indices) {
                    val rect = geometry.digitRects[digitIdx]
                    val pose = computeSegmentSlotPose(rect, pair.first, thickness, slant)
                    drawBeveledSegmentBar(pose.center, pose.length, thickness, pose.angleDeg, palette)
                }
            }
            for ((digitIdx, pair) in digitState.attachingSegments) {
                if (digitIdx !in handledAttaching && digitIdx in geometry.digitRects.indices) {
                    val rect = geometry.digitRects[digitIdx]
                    val pose = computeSegmentSlotPose(rect, pair.first, thickness, slant)
                    drawBeveledSegmentBar(pose.center, pose.length, thickness, pose.angleDeg, palette)
                }
            }
        }
    }

    private fun DrawScope.drawSingleMechanicCrew(
        actor: MechanicActorState,
        geometry: ClockPanelGeometry,
        floorY: Float,
        u: Float,
        palette: LcdPalette,
        digitState: ClockDigitRenderState,
        clipBounds: Rect,
        hookedToRail: Boolean,
        handledDetaching: MutableSet<Int>,
        handledAttaching: MutableSet<Int>
    ) {
        val bandLeft = geometry.digitsBandLeft
        val bandWidth = (geometry.digitsBandRight - geometry.digitsBandLeft).coerceAtLeast(40f)

        fun mapNormX(nx: Float): Float = bandLeft + nx * bandWidth

        val isAlarmBanging = actor.action == MechanicAction.ALARM_BANGING
        val isSnoozeLean = actor.action == MechanicAction.ALARM_SNOOZE_LEAN

        // Compute ladder top anchor on the clock board (always at least 14u above catwalkFloorY)
        val targetDigitRect = geometry.digitRects.getOrElse(actor.targetDigitIndex) { geometry.digitRects.last() }
        val rawLadderTopY = if (isAlarmBanging) {
            geometry.alarmRect.bottom - geometry.alarmRect.height * 0.25f
        } else {
            targetDigitRect.bottom - targetDigitRect.height * 0.16f
        }
        val ladderTopY = min(rawLadderTopY, floorY - u * 14f)

        val ladderX = if (isAlarmBanging) {
            (geometry.alarmRect.left - u * 4f).coerceAtLeast(geometry.boardRect.left + u * 8f)
        } else {
            mapNormX(actor.ladderX)
        }

        val toolboxX = if (isAlarmBanging) {
            if (ladderX - u * 14f >= geometry.boardRect.left + u * 8f) {
                ladderX - u * 14f
            } else {
                (ladderX + u * 14f).coerceAtMost(geometry.boardRect.right - u * 8f)
            }
        } else {
            mapNormX(actor.toolboxX)
        }

        // 1) Floor toolbag (primary) or rolling parts cart (helper) with exact live bagBarCount!
        if (actor.toolboxVisible) {
            drawMechanicToolbox(
                centerX = toolboxX,
                floorY = floorY,
                u = u,
                isCart = actor.isHelper,
                bagBarCount = actor.bagBarCount,
                palette = palette
            )
        }

        // 2) Pixel-snapped hooked service ladder reaching from catwalk floorY up to the clock digit
        if (actor.ladderVisible) {
            drawMechanicLadder(
                centerX = ladderX,
                bottomY = floorY,
                topY = ladderTopY,
                u = u,
                palette = palette,
                folded = isSnoozeLean,
                hookedToRail = hookedToRail
            )
        }

        // 3) Mechanic actor grounded on catwalk floorY, traversing off-screen boundaries, or climbing
        val offscreenLeftX = clipBounds.left - u * 20f
        val offscreenRightX = clipBounds.right + u * 20f
        val actorX = when {
            isAlarmBanging -> ladderX
            isSnoozeLean -> ladderX + u * 4.5f
            actor.edgeTravelMode != 0 -> {
                val insideX = mapNormX(actor.normalizedX)
                val edgeX = if (actor.edgeTravelMode < 0) offscreenLeftX else offscreenRightX
                lerp(edgeX, insideX, actor.edgeTravelFrac.coerceIn(0f, 1f))
            }
            actor.climbProgress > 0.01f -> ladderX
            else -> mapNormX(actor.normalizedX)
        }
        val topFootY = (ladderTopY + u * 10f).coerceAtMost(floorY)
        val climbSpan = (floorY - topFootY).coerceAtLeast(0f)
        val actorFootY = floorY - actor.climbProgress.coerceIn(0f, 1f) * climbSpan

        drawMechanicActor(
            centerX = actorX,
            feetY = actorFootY,
            u = u,
            actor = actor,
            palette = palette
        )

        // Exact world-space position of the mechanic's holding hands
        val (handDxU, handDyU) = mechanicHandOffsetU(actor)
        val handX = actorX + handDxU * u
        val handY = if (handDyU <= 0f) actorFootY + handDyU * u else actorFootY - handDyU * u
        val handPos = Offset(handX, handY)

        // Open mouth of the floor toolbag (16x12, rim ~8.5u) or rolling cart (20x14, rim ~10.5u)
        val bagMouth = Offset(
            x = toolboxX,
            y = floorY - (if (actor.isHelper) 10.5f else 8.5f) * u
        )

        // 4) Single-Source Physical 7-Segment Bar In-Motion Rendering
        val thickness = geometry.digitThickness
        val slant = geometry.slantFactor
        val carryAngle = if (actor.facingRight) 10f else -10f

        when (actor.action) {
            MechanicAction.DISASSEMBLING -> {
                val digitIdx = actor.carriedSegmentStart?.first ?: actor.targetDigitIndex
                val detachEntry = digitState.detachingSegments[digitIdx]
                if (detachEntry != null) {
                    handledDetaching += digitIdx
                    val digitRect = geometry.digitRects.getOrElse(digitIdx) { targetDigitRect }
                    val seg = detachEntry.first
                    val p = detachEntry.second.coerceIn(0f, 1f)
                    val slotPose = computeSegmentSlotPose(digitRect, seg, thickness, slant)

                    if (p < 0.30f) {
                        // Unscrewing wobble right inside its exact digit socket
                        val wiggle = sin(p * 48f) * thickness * 0.16f
                        val wobbleRot = sin(p * 42f) * 3.5f
                        drawBeveledSegmentBar(
                            center = Offset(slotPose.center.x + wiggle, slotPose.center.y + abs(wiggle) * 0.25f),
                            length = slotPose.length,
                            thickness = thickness,
                            angleDeg = slotPose.angleDeg + wobbleRot,
                            palette = palette
                        )
                    } else {
                        // Pull smoothly out of the digit slot straight into the mechanic's hands!
                        val pull = smoothStep((p - 0.30f) / 0.70f)
                        val pullLift = sin(pull * PI.toFloat()) * thickness * 0.32f
                        val pos = Offset(
                            x = lerp(slotPose.center.x, handPos.x, pull),
                            y = lerp(slotPose.center.y, handPos.y, pull) - pullLift
                        )
                        drawBeveledSegmentBar(
                            center = pos,
                            length = slotPose.length,
                            thickness = thickness,
                            angleDeg = slotPose.angleDeg,
                            palette = palette
                        )
                    }

                    if (actor.showSparks) {
                        drawWrenchSparks(
                            centerX = slotPose.center.x,
                            centerY = slotPose.center.y,
                            u = u,
                            animTimeSec = actor.animTimeSec,
                            seed = actor.sparkSeed,
                            palette = palette
                        )
                    }
                } else if (actor.showSparks) {
                    drawWrenchSparks(
                        centerX = handPos.x,
                        centerY = handPos.y,
                        u = u,
                        animTimeSec = actor.animTimeSec,
                        seed = actor.sparkSeed,
                        palette = palette
                    )
                }
            }

            MechanicAction.TRANSFERRING_BAR -> {
                val carriedSeg = actor.carriedSegment
                if (carriedSeg != null) {
                    val fromPair = actor.carriedSegmentStart
                    val toPair = actor.carriedSegmentDest
                    val fromDigitRect = geometry.digitRects.getOrElse(fromPair?.first ?: actor.targetDigitIndex) { targetDigitRect }
                    val toDigitRect = geometry.digitRects.getOrElse(toPair?.first ?: actor.targetDigitIndex) { targetDigitRect }
                    val fromSeg = fromPair?.second ?: carriedSeg
                    val toSeg = toPair?.second ?: carriedSeg

                    val fromPose = computeSegmentSlotPose(fromDigitRect, fromSeg, thickness, slant)
                    val toPose = computeSegmentSlotPose(toDigitRect, toSeg, thickness, slant)

                    val p = actor.carriedSegmentProgress.coerceIn(0f, 1f)
                    val eased = smoothStep(p)
                    val arcLift = sin(p * PI.toFloat()) * thickness * 0.85f
                    val barCenter = Offset(handPos.x, handPos.y - arcLift)

                    // Smoothly rotate 0° <-> 90° when switching between horizontal (A/D/G) and vertical (B/C/E/F)
                    val needsRotation = isHorizontalSegment(fromSeg) != isHorizontalSegment(toSeg)
                    val angleDeg = if (needsRotation) {
                        lerp(fromPose.angleDeg, toPose.angleDeg, eased)
                    } else {
                        val gentleTilt = sin(p * PI.toFloat()) * (if (actor.facingRight) 8f else -8f)
                        lerp(fromPose.angleDeg, toPose.angleDeg, eased) + gentleTilt
                    }
                    val barLength = lerp(fromPose.length, toPose.length, eased)

                    drawBeveledSegmentBar(
                        center = barCenter,
                        length = barLength,
                        thickness = thickness,
                        angleDeg = angleDeg,
                        palette = palette
                    )
                }
            }

            MechanicAction.CARRYING_OLD_BAR -> {
                val carriedSeg = actor.carriedSegment
                if (carriedSeg != null) {
                    val fromDigitRect = geometry.digitRects.getOrElse(actor.carriedSegmentStart?.first ?: actor.targetDigitIndex) { targetDigitRect }
                    val fromPose = computeSegmentSlotPose(fromDigitRect, carriedSeg, thickness, slant)
                    val p = smoothStep(actor.carriedSegmentProgress.coerceIn(0f, 1f))
                    val angleDeg = lerp(fromPose.angleDeg, carryAngle, p)

                    drawBeveledSegmentBar(
                        center = handPos,
                        length = fromPose.length,
                        thickness = thickness,
                        angleDeg = angleDeg,
                        palette = palette
                    )
                }
            }

            MechanicAction.STASHING_IN_BAG -> {
                val carriedSeg = actor.carriedSegment
                if (carriedSeg != null) {
                    val fromDigitRect = geometry.digitRects.getOrElse(actor.carriedSegmentStart?.first ?: actor.targetDigitIndex) { targetDigitRect }
                    val fromPose = computeSegmentSlotPose(fromDigitRect, carriedSeg, thickness, slant)
                    val p = actor.carriedSegmentProgress.coerceIn(0f, 1f)

                    // 0..0.45: carry bar to toolbag; 0.45..1.0: smoothly lower straight into open bag mouth!
                    val dropStart = 0.45f
                    val (pos, angle, scale) = if (p < dropStart) {
                        Triple(handPos, carryAngle, 1.0f)
                    } else {
                        val dropT = smoothStep((p - dropStart) / (1f - dropStart))
                        val posNow = Offset(
                            x = lerp(handPos.x, bagMouth.x, dropT),
                            y = lerp(handPos.y, bagMouth.y, dropT)
                        )
                        val angleNow = lerp(carryAngle, 84f, dropT)
                        val scaleNow = lerp(1.0f, 0.52f, dropT)
                        Triple(posNow, angleNow, scaleNow)
                    }

                    drawBeveledSegmentBar(
                        center = pos,
                        length = fromPose.length,
                        thickness = thickness,
                        angleDeg = angle,
                        palette = palette,
                        scale = scale
                    )
                }
            }

            MechanicAction.FETCHING_FROM_BAG -> {
                val carriedSeg = actor.carriedSegment
                if (carriedSeg != null) {
                    val destDigitRect = geometry.digitRects.getOrElse(actor.carriedSegmentDest?.first ?: actor.targetDigitIndex) { targetDigitRect }
                    val destPose = computeSegmentSlotPose(destDigitRect, carriedSeg, thickness, slant)
                    val p = actor.carriedSegmentProgress.coerceIn(0f, 1f)

                    // 0..0.45: lift bar cleanly OUT of open bag mouth into mechanic's hands;
                    // 0.45..1.0: hold firmly in hands while stepping to ladder!
                    val liftEnd = 0.45f
                    val (pos, angle, scale) = if (p < liftEnd) {
                        val liftT = smoothStep(p / liftEnd)
                        val posNow = Offset(
                            x = lerp(bagMouth.x, handPos.x, liftT),
                            y = lerp(bagMouth.y, handPos.y, liftT)
                        )
                        val angleNow = lerp(84f, carryAngle, liftT)
                        val scaleNow = lerp(0.52f, 1.0f, liftT)
                        Triple(posNow, angleNow, scaleNow)
                    } else {
                        Triple(handPos, carryAngle, 1.0f)
                    }

                    drawBeveledSegmentBar(
                        center = pos,
                        length = destPose.length,
                        thickness = thickness,
                        angleDeg = angle,
                        palette = palette,
                        scale = scale
                    )
                }
            }

            MechanicAction.CARRYING_NEW_BAR,
            MechanicAction.FETCHING_NEW_BAR -> {
                val carriedSeg = actor.carriedSegment
                if (carriedSeg != null) {
                    val destDigitRect = geometry.digitRects.getOrElse(actor.carriedSegmentDest?.first ?: actor.targetDigitIndex) { targetDigitRect }
                    val destPose = computeSegmentSlotPose(destDigitRect, carriedSeg, thickness, slant)
                    val p = smoothStep(actor.carriedSegmentProgress.coerceIn(0f, 1f))
                    val angleDeg = lerp(carryAngle, destPose.angleDeg, p)

                    drawBeveledSegmentBar(
                        center = handPos,
                        length = destPose.length,
                        thickness = thickness,
                        angleDeg = angleDeg,
                        palette = palette
                    )
                }
            }

            MechanicAction.ASSEMBLING -> {
                val digitIdx = actor.carriedSegmentDest?.first ?: actor.targetDigitIndex
                val attachEntry = digitState.attachingSegments[digitIdx]
                if (attachEntry != null) {
                    handledAttaching += digitIdx
                    val digitRect = geometry.digitRects.getOrElse(digitIdx) { targetDigitRect }
                    val seg = attachEntry.first
                    val p = attachEntry.second.coerceIn(0f, 1f)
                    val destPose = computeSegmentSlotPose(digitRect, seg, thickness, slant)

                    if (p < 0.82f) {
                        val slide = smoothStep(p / 0.82f)
                        val pos = Offset(
                            x = lerp(handPos.x, destPose.center.x, slide),
                            y = lerp(handPos.y, destPose.center.y, slide)
                        )
                        val settleRot = (1f - slide) * (if (actor.facingRight) -8f else 8f)
                        drawBeveledSegmentBar(
                            center = pos,
                            length = destPose.length,
                            thickness = thickness,
                            angleDeg = destPose.angleDeg + settleRot,
                            palette = palette
                        )
                    } else {
                        // Crisp flush lock-in using exact digit segment polygon
                        val flushPath = buildSegmentPath(digitRect, seg, thickness, slant)
                        if (palette.isNight) {
                            drawPath(
                                path = buildSegmentPath(digitRect, seg, thickness * 1.24f, slant),
                                color = palette.ambientGlow.copy(alpha = 0.24f)
                            )
                        }
                        drawPath(path = flushPath, color = palette.inkPrimary)
                    }

                    if (actor.showSparks) {
                        drawWrenchSparks(
                            centerX = destPose.center.x,
                            centerY = destPose.center.y,
                            u = u,
                            animTimeSec = actor.animTimeSec,
                            seed = actor.sparkSeed,
                            palette = palette
                        )
                    }
                } else if (actor.showSparks) {
                    // Brief final lock-in beat (6.95..7.0) after bar is already lit in litSegmentsPerDigit
                    drawWrenchSparks(
                        centerX = handPos.x,
                        centerY = handPos.y,
                        u = u,
                        animTimeSec = actor.animTimeSec,
                        seed = actor.sparkSeed,
                        palette = palette
                    )
                }
            }

            MechanicAction.ALARM_BANGING -> {
                drawAlarmShockwaves(
                    centerX = geometry.alarmRect.center.x,
                    centerY = geometry.alarmRect.center.y,
                    u = u,
                    animTimeSec = actor.animTimeSec,
                    palette = palette
                )
                if (actor.showSparks) {
                    drawWrenchSparks(
                        centerX = handPos.x,
                        centerY = handPos.y,
                        u = u,
                        animTimeSec = actor.animTimeSec,
                        seed = actor.sparkSeed,
                        palette = palette
                    )
                }
            }

            else -> {
                // HIDDEN, WALKING_IN, CLIMBING_LADDER, ALARM_SNOOZE_LEAN, CELEBRATING, WALKING_OUT:
                // Slung bags with spare/stashed bars are rendered directly by drawMechanicActor.
            }
        }
    }

    private fun smoothStep(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun lerp(a: Float, b: Float, f: Float): Float = a + (b - a) * f
}
