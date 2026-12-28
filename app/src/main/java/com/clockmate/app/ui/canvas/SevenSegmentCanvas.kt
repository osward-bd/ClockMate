package com.clockmate.app.ui.canvas

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.clockmate.app.clock.ClockDigitRenderState
import com.clockmate.app.clock.MechanicAction
import com.clockmate.app.clock.MechanicActorState
import com.clockmate.app.clock.SegmentId
import com.clockmate.app.clock.SevenSegmentModel
import com.clockmate.app.model.AlarmConfig
import com.clockmate.app.model.TempUnit
import com.clockmate.app.model.WeatherState
import com.clockmate.app.ui.canvas.PixelArtSprites.drawMechanicActor
import com.clockmate.app.ui.canvas.PixelArtSprites.drawMechanicLadder
import com.clockmate.app.ui.canvas.PixelArtSprites.drawMechanicToolbox
import com.clockmate.app.ui.canvas.PixelArtSprites.drawPixelText
import com.clockmate.app.ui.canvas.PixelArtSprites.drawPx
import com.clockmate.app.ui.theme.LcdPalette
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * Computed screen-space geometry of the rendered LCD clock panel so the Clock Mechanic
 * ladders, toolboxes, detached bars, and Night Glow light cones align accurately.
 */
data class ClockPanelGeometry(
    val boardRect: Rect,
    val digitsBandLeft: Float,
    val digitsBandRight: Float,
    val digitRects: List<Rect>, // 4 rects: H1, H2, M1, M2
    val alarmRect: Rect
)

/**
 * Authentic classic matte tabletop LCD 7-segment renderer (beveled hexagonal bars,
 * persistent faint ghost segments, hairline readout dividers, physical wall-mounting
 * brackets in Unified mode, and 60fps Clock Mechanic integration).
 */
object SevenSegmentCanvas {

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
                palette.inkPrimary.copy(alpha = 0.14f)
            },
            topLeft = Offset(boardRect.left + px * 1.2f, boardRect.top + px * 1.6f),
            size = Size(boardRect.width, boardRect.height)
        )

        // Wall-mounting brackets protruding neatly on left and right edges
        drawWallMountBrackets(boardRect, px, palette)

        // Physical outer clock frame (double monochrome pixel bezel)
        drawRect(
            color = palette.clockPanelBg,
            topLeft = boardRect.topLeft,
            size = boardRect.size
        )
        drawRect(
            color = palette.inkPrimary,
            topLeft = boardRect.topLeft,
            size = boardRect.size,
            style = Stroke(width = (px * 1.25f).coerceAtLeast(2.2f))
        )

        val innerInset = (px * 2.2f).coerceAtLeast(4f)
        val innerRect = Rect(
            left = boardRect.left + innerInset,
            top = boardRect.top + innerInset,
            right = boardRect.right - innerInset,
            bottom = boardRect.bottom - innerInset
        )
        drawRect(
            color = palette.borderStroke,
            topLeft = innerRect.topLeft,
            size = innerRect.size,
            style = Stroke(width = (px * 0.65f).coerceAtLeast(1.2f))
        )

        // Subtle Night Glow phosphor back-tint inside the LCD glass
        if (palette.isNight) {
            drawRect(
                color = palette.ambientGlow.copy(alpha = 0.055f),
                topLeft = innerRect.topLeft,
                size = innerRect.size
            )
        }

        // Partition: Left ~68.5% = Giant HH:MM + AM/PM; Right ~31.5% = ALARM / MONTH|DATE / TEMP
        val splitX = innerRect.left + innerRect.width * 0.685f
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

        val (digitRects, bandLeft, bandRight) = drawMainFourDigitClock(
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
            val y = innerRect.top + rowH * i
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
            digitsBandLeft = bandLeft,
            digitsBandRight = bandRight,
            digitRects = digitRects,
            alarmRect = alarmRect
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

        // Outer LCD faceplate
        drawRect(
            color = palette.clockPanelBg,
            topLeft = panelRect.topLeft,
            size = panelRect.size
        )
        drawRect(
            color = palette.inkPrimary,
            topLeft = panelRect.topLeft,
            size = panelRect.size,
            style = Stroke(width = (px * 1.2f).coerceAtLeast(2f))
        )

        val inset = (px * 2.4f).coerceAtLeast(5f)
        val innerRect = Rect(
            left = panelRect.left + inset,
            top = panelRect.top + inset,
            right = panelRect.right - inset,
            bottom = panelRect.bottom - inset
        )
        drawRect(
            color = palette.borderStroke,
            topLeft = innerRect.topLeft,
            size = innerRect.size,
            style = Stroke(width = (px * 0.6f).coerceAtLeast(1.1f))
        )

        // Upper ~63%: Giant HH:MM + AM/PM
        val dividerY = innerRect.top + innerRect.height * 0.63f
        val mainZone = Rect(
            left = innerRect.left + innerRect.width * 0.035f,
            top = innerRect.top + innerRect.height * 0.06f,
            right = innerRect.right - innerRect.width * 0.035f,
            bottom = dividerY - innerRect.height * 0.05f
        )

        val (digitRects, bandLeft, bandRight) = drawMainFourDigitClock(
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
        val col1End = innerRect.left + innerRect.width * 0.36f
        val col2End = innerRect.left + innerRect.width * 0.69f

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
            digitsBandLeft = bandLeft,
            digitsBandRight = bandRight,
            digitRects = digitRects,
            alarmRect = alarmRect
        )
    }

    // -------------------------------------------------------------------------
    // Wall-Mounting Brackets (Unified Physical Clock Board)
    // -------------------------------------------------------------------------

    private fun DrawScope.drawWallMountBrackets(
        boardRect: Rect,
        px: Float,
        palette: LcdPalette
    ) {
        val bracketW = px * 3.2f
        val bracketH = (boardRect.height * 0.24f).coerceIn(px * 6f, px * 16f)
        val topY = boardRect.center.y - bracketH * 0.5f

        val leftRect = Rect(boardRect.left - bracketW, topY, boardRect.left, topY + bracketH)
        val rightRect = Rect(boardRect.right, topY, boardRect.right + bracketW, topY + bracketH)

        for (bRect in listOf(leftRect, rightRect)) {
            drawRect(color = palette.wallTint, topLeft = bRect.topLeft, size = bRect.size)
            drawRect(
                color = palette.inkPrimary,
                topLeft = bRect.topLeft,
                size = bRect.size,
                style = Stroke(width = (px * 0.9f).coerceAtLeast(1.6f))
            )
            // Crisp mounting bolt rivets top & bottom
            val cx = bRect.center.x - px * 0.55f
            drawRect(
                color = palette.inkPrimary,
                topLeft = Offset(cx, bRect.top + px * 1.4f),
                size = Size(px * 1.1f, px * 1.1f)
            )
            drawRect(
                color = palette.inkPrimary,
                topLeft = Offset(cx, bRect.bottom - px * 2.5f),
                size = Size(px * 1.1f, px * 1.1f)
            )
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
    ): Triple<List<Rect>, Float, Float> {
        // Reserve a slim left strip for AM / PM indicator (classic matte LCD placement!)
        val amPmStripW = if (use24Hour) zone.width * 0.08f else zone.width * 0.105f
        val digitsZoneLeft = zone.left + amPmStripW
        val digitsZoneW = (zone.right - digitsZoneLeft).coerceAtLeast(10f)

        // Compute balanced digit width & height so 4 digits + colon fit comfortably with zero clipping
        val colonRatio = 0.34f
        val gapRatio = 0.14f
        // Total units = 4 * 1.0 + 2 * gapRatio (H1-H2, M1-M2) + colonRatio + 2 * 0.08 (around colon)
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

        // AM / PM (or 24H) crisp stacked LCD indicator on the left of H1
        val labelPx = (digitH / 38f).coerceIn(1.8f, 14f)
        val amPmX = zone.left + (amPmStripW * 0.45f)
        if (use24Hour) {
            drawPixelText(
                text = "24H",
                x = amPmX,
                y = topY + digitH * 0.10f,
                px = labelPx,
                color = palette.inkSecondary,
                centered = true
            )
        } else {
            val isPm = currentTime.hour >= 12
            drawPixelText(
                text = "AM",
                x = amPmX,
                y = topY + digitH * 0.12f,
                px = labelPx * 1.15f,
                color = if (!isPm) palette.inkPrimary else palette.ghostSegment,
                centered = true
            )
            drawPixelText(
                text = "PM",
                x = amPmX,
                y = topY + digitH * 0.34f,
                px = labelPx * 1.15f,
                color = if (isPm) palette.inkPrimary else palette.ghostSegment,
                centered = true
            )
        }

        // Draw all 4 digits (ghost bars + lit bars + animated detaching/attaching segments!)
        val thickness = (digitW * 0.185f).coerceAtLeast(3f)
        for (i in 0..3) {
            val rect = digitRects[i]
            val litSet = digitState.litSegmentsPerDigit.getOrElse(i) { emptySet() }
            drawSevenSegmentDigit(
                rect = rect,
                litSegments = litSet,
                thickness = thickness,
                palette = palette,
                slantFactor = 0.055f,
                withNightHalo = palette.isNight
            )

            // Detaching segment sliding smoothly out of digit socket toward the mechanic
            digitState.detachingSegments[i]?.let { (seg, progress) ->
                drawAnimatedSegmentBar(
                    digitRect = rect,
                    segment = seg,
                    thickness = thickness,
                    palette = palette,
                    progress = progress,
                    isAttaching = false,
                    slantFactor = 0.055f
                )
            }

            // Attaching segment sliding smoothly into digit socket and locking flush at :00
            digitState.attachingSegments[i]?.let { (seg, progress) ->
                drawAnimatedSegmentBar(
                    digitRect = rect,
                    segment = seg,
                    thickness = thickness,
                    palette = palette,
                    progress = progress,
                    isAttaching = true,
                    slantFactor = 0.055f
                )
            }
        }

        // Gentle 1Hz blinking LCD colon between HH and MM
        val fracSec = secondFloat - kotlin.math.floor(secondFloat)
        val colonAlpha = if (fracSec < 0.55f) 1f else 0.22f
        val dotSize = (thickness * 0.96f).coerceAtLeast(3.5f)
        val slantOffsetTop = digitH * 0.055f * 0.32f
        val slantOffsetBot = -digitH * 0.055f * 0.32f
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

        return Triple(digitRects, h1Rect.left, m2Rect.right)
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
        val topY = rect.top + rect.height * 0.12f

        // Header row: "ALARM" + tiny pixel bell icon
        drawPixelText(
            text = if (isSnoozed) "SNOOZE" else "ALARM",
            x = rect.left + labelPx,
            y = topY,
            px = labelPx,
            color = if (alarm.enabled || isRinging) palette.inkSecondary else palette.ghostSegment
        )

        // Tiny pixel bell icon on top-right
        val bellShake = if (isRinging) sin(secondFloat * 36f) * labelPx * 0.9f else 0f
        val bellX = rect.right - labelPx * 6.5f + bellShake
        val bellColor = when {
            isRinging -> palette.inkPrimary
            alarm.enabled -> palette.inkPrimary
            else -> palette.ghostSegment
        }
        drawTinyBellIcon(bellX, topY - labelPx * 0.3f, labelPx * 0.85f, bellColor)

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

        val amPmReserve = if (period != null) labelPx * 8.5f else 0f
        if (period != null) {
            drawPixelText(
                text = period,
                x = rect.left + labelPx,
                y = digitAreaTop + digitAreaH * 0.25f,
                px = labelPx * 0.9f,
                color = if (alarm.enabled) palette.inkSecondary else palette.ghostSegment
            )
        }

        val numRect = Rect(
            left = rect.left + amPmReserve,
            top = digitAreaTop,
            right = rect.right - labelPx,
            bottom = digitAreaTop + digitAreaH
        )
        drawSmallSevenSegmentString(
            text = timeChars,
            rect = numRect,
            palette = palette,
            litColorOverride = dimColor
        )
    }

    private fun DrawScope.drawDateCell(
        rect: Rect,
        palette: LcdPalette,
        currentTime: LocalDateTime
    ) {
        val labelPx = min(rect.height / 26f, rect.width / 44f).coerceIn(1.5f, 12f)
        val topY = rect.top + rect.height * 0.12f
        val midX = rect.center.x

        drawPixelText("MONTH", rect.left + labelPx, topY, labelPx, palette.inkSecondary)
        drawPixelText("DATE", midX + labelPx * 2f, topY, labelPx, palette.inkSecondary)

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
        val topY = rect.top + rect.height * 0.12f

        drawPixelText("TEMP", rect.left + labelPx, topY, labelPx, palette.inkSecondary)

        val unitText = if (tempUnit == TempUnit.CELSIUS) "°C" else "°F"
        val displayVal = weather.displayTemperature(tempUnit)
        val tempStr = String.format(Locale.US, "%.1f", displayVal)

        val digitAreaTop = topY + labelPx * 7.2f
        val digitAreaH = (rect.bottom - digitAreaTop - rect.height * 0.10f).coerceAtLeast(8f)
        val unitReserve = labelPx * 9.5f

        val numRect = Rect(
            left = rect.left + labelPx,
            top = digitAreaTop,
            right = (rect.right - unitReserve).coerceAtLeast(rect.left + 12f),
            bottom = digitAreaTop + digitAreaH
        )
        drawSmallSevenSegmentString(tempStr, numRect, palette)

        drawPixelText(
            text = unitText,
            x = numRect.right + labelPx * 1.4f,
            y = digitAreaTop + digitAreaH * 0.12f,
            px = labelPx * 1.1f,
            color = palette.inkPrimary
        )
    }

    private fun DrawScope.drawTinyBellIcon(x: Float, y: Float, px: Float, color: Color) {
        drawPx(x, y, px, 2f, 0f, color, 2f, 1f)
        drawPx(x, y, px, 1f, 1f, color, 4f, 3f)
        drawPx(x, y, px, 0f, 4f, color, 6f, 1f)
        drawPx(x, y, px, 2f, 5f, color, 2f, 1f)
    }

    // -------------------------------------------------------------------------
    // Small Secondary 7-Segment String Renderer (supports digits, ':', '.', '-')
    // -------------------------------------------------------------------------

    private fun DrawScope.drawSmallSevenSegmentString(
        text: String,
        rect: Rect,
        palette: LcdPalette,
        litColorOverride: Color? = null
    ) {
        if (text.isEmpty() || rect.width <= 4f || rect.height <= 4f) return

        // Count total horizontal width units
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
        var cursorX = rect.left + (rect.width - totalW) * 0.5f
        val topY = rect.center.y - digitH * 0.5f
        val thickness = (digitW * 0.19f).coerceAtLeast(1.8f)
        val ink = litColorOverride ?: palette.inkPrimary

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
     * Draws an actively detaching or attaching 7-segment bar sliding smoothly between
     * its digit socket and the Clock Mechanic's hands/ladder!
     */
    private fun DrawScope.drawAnimatedSegmentBar(
        digitRect: Rect,
        segment: SegmentId,
        thickness: Float,
        palette: LcdPalette,
        progress: Float,
        isAttaching: Boolean,
        slantFactor: Float
    ) {
        val p = progress.coerceIn(0f, 1f)
        val path = buildSegmentPath(digitRect, segment, thickness, slantFactor)
        val segBounds = path.getBounds()
        val pivot = segBounds.center

        val tx: Float
        val ty: Float
        val rotDeg: Float
        val alpha: Float

        if (!isAttaching) {
            // Detaching: 0..0.32 wrench wiggle/loosen -> 0.32..1.0 slide outward & downward toward mechanic
            if (p < 0.32f) {
                val wiggle = sin(p * 42f) * thickness * 0.22f
                tx = wiggle
                ty = abs(wiggle) * 0.4f
                rotDeg = wiggle * 0.5f
                alpha = 1f
            } else {
                val slide = ((p - 0.32f) / 0.68f).coerceIn(0f, 1f)
                val eased = slide * slide
                tx = eased * digitRect.width * 0.32f
                ty = eased * digitRect.height * 0.52f
                rotDeg = eased * 24f
                alpha = (1f - eased * 0.35f).coerceIn(0.4f, 1f)
            }
        } else {
            // Attaching: 0..0.85 glide smoothly from mechanic's hands into socket -> 0.85..1.0 lock flush!
            if (p < 0.85f) {
                val rem = 1f - (p / 0.85f)
                val eased = rem * rem
                tx = -eased * digitRect.width * 0.28f
                ty = eased * digitRect.height * 0.48f
                rotDeg = -eased * 20f
                alpha = (0.72f + (1f - eased) * 0.28f).coerceIn(0.6f, 1f)
            } else {
                // Crisp flush lock-in pulse
                tx = 0f
                ty = 0f
                rotDeg = 0f
                alpha = 1f
            }
        }

        withTransform({
            translate(left = tx, top = ty)
            rotate(degrees = rotDeg, pivot = pivot)
        }) {
            if (palette.isNight) {
                drawPath(path = path, color = palette.ambientGlow.copy(alpha = 0.26f * alpha))
            }
            drawPath(path = path, color = palette.inkPrimary.copy(alpha = alpha))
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
    // Clock Mechanic & Multi-Digit Helper Crew Overlay
    // -------------------------------------------------------------------------

    /**
     * Renders both the optional multi-digit `helperMechanic` and `primaryMechanic`
     * with their step-ladders reaching UP from `floorY` to the target digit on the
     * wall-mounted clock board (or to the alarm section during `ALARM_BANGING`).
     */
    fun DrawScope.drawClockMechanicsOverlay(
        geometry: ClockPanelGeometry,
        floorY: Float,
        px: Float,
        palette: LcdPalette,
        digitState: ClockDigitRenderState
    ) {
        digitState.helperMechanic?.let { helper ->
            if (helper.action != MechanicAction.HIDDEN) {
                drawSingleMechanicCrew(
                    actor = helper,
                    geometry = geometry,
                    floorY = floorY,
                    px = px,
                    palette = palette
                )
            }
        }
        val primary = digitState.primaryMechanic
        if (primary.action != MechanicAction.HIDDEN) {
            drawSingleMechanicCrew(
                actor = primary,
                geometry = geometry,
                floorY = floorY,
                px = px,
                palette = palette
            )
        }
    }

    private fun DrawScope.drawSingleMechanicCrew(
        actor: MechanicActorState,
        geometry: ClockPanelGeometry,
        floorY: Float,
        px: Float,
        palette: LcdPalette
    ) {
        val bandLeft = geometry.digitsBandLeft
        val bandWidth = (geometry.digitsBandRight - geometry.digitsBandLeft).coerceAtLeast(40f)

        fun mapNormX(nx: Float): Float = bandLeft + nx * bandWidth

        val isAlarmBanging = actor.action == MechanicAction.ALARM_BANGING
        val isSnoozeLean = actor.action == MechanicAction.ALARM_SNOOZE_LEAN

        // Compute ladder top anchor on the clock board
        val targetDigitRect = geometry.digitRects.getOrElse(actor.targetDigitIndex) { geometry.digitRects.last() }
        val ladderTopY = if (isAlarmBanging) {
            geometry.alarmRect.bottom - geometry.alarmRect.height * 0.25f
        } else {
            targetDigitRect.bottom - targetDigitRect.height * 0.16f
        }

        val ladderX = if (isAlarmBanging) {
            (geometry.alarmRect.left - px * 3f).coerceAtLeast(geometry.boardRect.left + px * 8f)
        } else {
            mapNormX(actor.ladderX)
        }

        val toolboxX = if (isAlarmBanging) {
            ladderX - px * 11f
        } else {
            mapNormX(actor.toolboxX)
        }

        // 1) Toolbox or Helper's mini parts cart on the floor
        if (actor.toolboxVisible) {
            drawMechanicToolbox(
                centerX = toolboxX,
                groundY = floorY,
                px = px,
                palette = palette,
                isPartsCart = actor.isHelper
            )
        }

        // 2) Step-ladder reaching from floor up to wall-mounted clock digit (or folded when snoozed)
        if (actor.ladderVisible) {
            drawMechanicLadder(
                ladderX = ladderX,
                bottomY = floorY,
                topY = ladderTopY,
                px = px,
                palette = palette,
                folded = isSnoozeLean
            )
        }

        // 3) Mechanic actor positioned smoothly along floor or climbing ladder
        val actorX = when {
            isAlarmBanging -> ladderX
            isSnoozeLean -> ladderX + px * 3.8f
            actor.climbProgress > 0.01f -> ladderX
            else -> mapNormX(actor.normalizedX)
        }
        val climbSpan = (floorY - (ladderTopY + px * 5.5f)).coerceAtLeast(0f)
        val actorFootY = floorY - actor.climbProgress.coerceIn(0f, 1f) * climbSpan

        drawMechanicActor(
            footX = actorX,
            footY = actorFootY,
            px = px,
            palette = palette,
            action = actor.action,
            isHelper = actor.isHelper,
            carriedSegment = actor.carriedSegment,
            showSparks = actor.showSparks,
            sparkSeed = actor.sparkSeed,
            animTimeSec = actor.animTimeSec
        )
    }
}
