package com.clockmate.app.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.clockmate.app.clock.MechanicAction
import com.clockmate.app.clock.SegmentId
import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.ui.theme.LcdPalette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Procedural pixel-art sprite library for ClockMate's monochrome LCD diorama,
 * Honda ADV 160 adventure scooter, autonomous buddy poses, weather window,
 * room furniture, and Clock Mechanic crew.
 */
object PixelArtSprites {

    // -------------------------------------------------------------------------
    // Core Pixel Grid Helpers
    // -------------------------------------------------------------------------

    fun DrawScope.drawPx(
        originX: Float,
        originY: Float,
        px: Float,
        gx: Float,
        gy: Float,
        color: Color,
        w: Float = 1f,
        h: Float = 1f
    ) {
        if (color.alpha <= 0.001f) return
        drawRect(
            color = color,
            topLeft = Offset(originX + gx * px, originY + gy * px),
            size = Size(w * px + 0.35f, h * px + 0.35f)
        )
    }

    fun DrawScope.drawPxBox(
        originX: Float,
        originY: Float,
        px: Float,
        gx: Float,
        gy: Float,
        gw: Float,
        gh: Float,
        fill: Color? = null,
        stroke: Color? = null
    ) {
        if (fill != null && fill.alpha > 0.001f) {
            drawPx(originX, originY, px, gx, gy, fill, gw, gh)
        }
        if (stroke != null && stroke.alpha > 0.001f) {
            drawPx(originX, originY, px, gx, gy, stroke, gw, 1f)
            drawPx(originX, originY, px, gx, gy + gh - 1f, stroke, gw, 1f)
            drawPx(originX, originY, px, gx, gy, stroke, 1f, gh)
            drawPx(originX, originY, px, gx + gw - 1f, gy, stroke, 1f, gh)
        }
    }

    /**
     * Renders a crisp ASCII pixel-art bitmap onto the virtual pixel grid.
     * Characters:
     *  '#' -> primary ink
     *  '.' -> secondary ink
     *  'o' -> cutout / background fill
     *  'g' -> ghost / highlight tint
     *  ' ' -> transparent
     */
    fun DrawScope.drawPixelBitmap(
        originX: Float,
        originY: Float,
        px: Float,
        rows: Array<String>,
        primary: Color,
        secondary: Color,
        cutout: Color = Color.Transparent,
        ghost: Color = Color.Transparent,
        flipX: Boolean = false
    ) {
        if (rows.isEmpty()) return
        val cols = rows.maxOf { it.length }
        for (r in rows.indices) {
            val row = rows[r]
            for (c in row.indices) {
                val ch = row[c]
                val color = when (ch) {
                    '#' -> primary
                    '.' -> secondary
                    'o' -> cutout
                    'g' -> ghost
                    else -> continue
                }
                if (color.alpha <= 0.001f) continue
                val drawCol = if (flipX) (cols - 1 - c) else c
                drawRect(
                    color = color,
                    topLeft = Offset(originX + drawCol * px, originY + r * px),
                    size = Size(px + 0.35f, px + 0.35f)
                )
            }
        }
    }

    /**
     * Subtle Bayer-style checkerboard pixel dithering used for Night Glow
     * ambient light falloff, headlight beams, and sunbeams.
     */
    fun DrawScope.drawDitherStrip(
        rect: Rect,
        px: Float,
        color: Color,
        density: Int = 2 // 2 = 50% checkerboard, 3 = sparser, 4 = light mist
    ) {
        if (color.alpha <= 0.001f || px <= 0.5f) return
        val step = (px * 1.4f).coerceAtLeast(2.2f)
        val cols = (rect.width / step).toInt().coerceIn(0, 260)
        val rows = (rect.height / step).toInt().coerceIn(0, 120)
        for (r in 0 until rows) {
            val py = rect.top + r * step
            val rowFade = 1f - (r.toFloat() / rows.coerceAtLeast(1))
            val cAlpha = color.alpha * (0.25f + 0.75f * rowFade)
            if (cAlpha <= 0.008f) continue
            val colColor = color.copy(alpha = cAlpha)
            for (c in 0 until cols) {
                val hit = when (density) {
                    2 -> (r + c) % 2 == 0
                    3 -> (r % 2 == 0 && c % 2 == 0) || (r % 2 == 1 && (c + 1) % 3 == 0)
                    else -> (r % 2 == 0) && ((c + (r / 2)) % 3 == 0)
                }
                if (hit) {
                    drawRect(
                        color = colColor,
                        topLeft = Offset(rect.left + c * step, py),
                        size = Size(step * 0.65f, step * 0.65f)
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Crisp 3x5 Pixel Bitmap Font (for authentic monochrome LCD labels)
    // -------------------------------------------------------------------------

    private val PIXEL_FONT_3X5: Map<Char, Array<String>> = mapOf(
        'A' to arrayOf(".#.", "#.#", "###", "#.#", "#.#"),
        'B' to arrayOf("##.", "#.#", "##.", "#.#", "##."),
        'C' to arrayOf(".##", "#..", "#..", "#..", ".##"),
        'D' to arrayOf("##.", "#.#", "#.#", "#.#", "##."),
        'E' to arrayOf("###", "#..", "##.", "#..", "###"),
        'F' to arrayOf("###", "#..", "##.", "#..", "#.."),
        'G' to arrayOf(".##", "#..", "#.#", "#.#", ".##"),
        'H' to arrayOf("#.#", "#.#", "###", "#.#", "#.#"),
        'I' to arrayOf("###", ".#.", ".#.", ".#.", "###"),
        'J' to arrayOf("..#", "..#", "..#", "#.#", ".#."),
        'K' to arrayOf("#.#", "#.#", "##.", "#.#", "#.#"),
        'L' to arrayOf("#..", "#..", "#..", "#..", "###"),
        'M' to arrayOf("#.#", "###", "###", "#.#", "#.#"),
        'N' to arrayOf("###", "#.#", "#.#", "#.#", "#.#"),
        'O' to arrayOf(".#.", "#.#", "#.#", "#.#", ".#."),
        'P' to arrayOf("##.", "#.#", "##.", "#..", "#.."),
        'Q' to arrayOf(".#.", "#.#", "#.#", ".##", "..#"),
        'R' to arrayOf("##.", "#.#", "##.", "#.#", "#.#"),
        'S' to arrayOf(".##", "#..", ".#.", "..#", "##."),
        'T' to arrayOf("###", ".#.", ".#.", ".#.", ".#."),
        'U' to arrayOf("#.#", "#.#", "#.#", "#.#", "###"),
        'V' to arrayOf("#.#", "#.#", "#.#", "#.#", ".#."),
        'W' to arrayOf("#.#", "#.#", "###", "###", "#.#"),
        'X' to arrayOf("#.#", "#.#", ".#.", "#.#", "#.#"),
        'Y' to arrayOf("#.#", "#.#", ".#.", ".#.", ".#."),
        'Z' to arrayOf("###", "..#", ".#.", "#..", "###"),
        '0' to arrayOf("###", "#.#", "#.#", "#.#", "###"),
        '1' to arrayOf(".#.", "##.", ".#.", ".#.", "###"),
        '2' to arrayOf("###", "..#", "###", "#..", "###"),
        '3' to arrayOf("###", "..#", ".##", "..#", "###"),
        '4' to arrayOf("#.#", "#.#", "###", "..#", "..#"),
        '5' to arrayOf("###", "#..", "###", "..#", "###"),
        '6' to arrayOf("###", "#..", "###", "#.#", "###"),
        '7' to arrayOf("###", "..#", "..#", ".#.", ".#."),
        '8' to arrayOf("###", "#.#", "###", "#.#", "###"),
        '9' to arrayOf("###", "#.#", "###", "..#", "###"),
        ':' to arrayOf("...", ".#.", "...", ".#.", "..."),
        '.' to arrayOf("...", "...", "...", "...", ".#."),
        '·' to arrayOf("...", "...", ".#.", "...", "..."),
        '-' to arrayOf("...", "...", "###", "...", "..."),
        '/' to arrayOf("..#", "..#", ".#.", "#..", "#.."),
        '°' to arrayOf(".#.", "#.#", ".#.", "...", "..."),
        '|' to arrayOf(".#.", ".#.", ".#.", ".#.", ".#."),
        ' ' to arrayOf("...", "...", "...", "...", "...")
    )

    fun measurePixelTextWidth(text: String, px: Float): Float {
        if (text.isEmpty()) return 0f
        return (text.length * 4 - 1) * px
    }

    fun DrawScope.drawPixelText(
        text: String,
        x: Float,
        y: Float,
        px: Float,
        color: Color,
        centered: Boolean = false
    ) {
        if (text.isEmpty() || color.alpha <= 0.001f) return
        val upper = text.uppercase()
        val totalW = measurePixelTextWidth(upper, px)
        val startX = if (centered) x - totalW * 0.5f else x
        var cursorX = startX
        for (ch in upper) {
            val glyph = PIXEL_FONT_3X5[ch] ?: PIXEL_FONT_3X5[' ']!!
            for (r in glyph.indices) {
                val row = glyph[r]
                for (c in row.indices) {
                    if (row[c] == '#') {
                        drawRect(
                            color = color,
                            topLeft = Offset(cursorX + c * px, y + r * px),
                            size = Size(px + 0.3f, px + 0.3f)
                        )
                    }
                }
            }
            cursorX += 4f * px
        }
    }

    // -------------------------------------------------------------------------
    // Real-Time Weather & Sky Window
    // -------------------------------------------------------------------------

    fun DrawScope.drawSkyWindow(
        windowRect: Rect,
        px: Float,
        palette: LcdPalette,
        weatherCondition: WeatherCondition,
        isDaylight: Boolean,
        animTimeSec: Float
    ) {
        val cols = (windowRect.width / px).toInt().coerceAtLeast(16)
        val rows = (windowRect.height / px).toInt().coerceAtLeast(10)
        val ox = windowRect.left
        val oy = windowRect.top

        val showNightSky = !isDaylight || palette.isNight
        val skyFill = if (showNightSky) {
            palette.background.copy(alpha = 0.92f)
        } else {
            palette.clockPanelBg
        }

        // Window pane interior
        drawPxBox(ox, oy, px, 0f, 0f, cols.toFloat(), rows.toFloat(), fill = skyFill, stroke = palette.inkPrimary)
        // Inner trim
        drawPxBox(ox, oy, px, 1f, 1f, (cols - 2).toFloat(), (rows - 2).toFloat(), stroke = palette.borderStroke)

        val innerL = 2
        val innerT = 2
        val innerW = (cols - 4).coerceAtLeast(8)
        val innerH = (rows - 4).coerceAtLeast(6)

        // Subtle thunderstorm flash pulse
        val lightningCycle = (animTimeSec % 4.6f)
        val isLightningFlash = weatherCondition == WeatherCondition.THUNDERSTORM &&
            (lightningCycle in 1.20f..1.32f || lightningCycle in 1.38f..1.45f)
        if (isLightningFlash) {
            drawPx(
                ox, oy, px,
                innerL.toFloat(), innerT.toFloat(),
                palette.inkPrimary.copy(alpha = 0.22f),
                innerW.toFloat(), innerH.toFloat()
            )
        }

        // Celestial body: Sun or Crescent Moon + Twinkling Stars
        if (!showNightSky) {
            if (weatherCondition == WeatherCondition.CLEAR || weatherCondition == WeatherCondition.PARTLY_CLOUDY) {
                val sunX = innerL + innerW - 6
                val sunY = innerT + 1
                // Crisp pixel sun disc
                drawPx(ox, oy, px, sunX + 1f, sunY.toFloat(), palette.inkPrimary, 2f, 1f)
                drawPx(ox, oy, px, sunX.toFloat(), sunY + 1f, palette.inkPrimary, 4f, 2f)
                drawPx(ox, oy, px, sunX + 1f, sunY + 3f, palette.inkPrimary, 2f, 1f)
                // Pulsing sun rays
                val rayPulse = if (sin(animTimeSec * 2.2f) > 0f) 1f else 0f
                drawPx(ox, oy, px, sunX - 2f - rayPulse, sunY + 1.5f, palette.inkSecondary, 1f, 1f)
                drawPx(ox, oy, px, sunX + 5f + rayPulse, sunY + 1.5f, palette.inkSecondary, 1f, 1f)
                drawPx(ox, oy, px, sunX + 1.5f, sunY + 5f + rayPulse, palette.inkSecondary, 1f, 1f)

                if (weatherCondition == WeatherCondition.CLEAR) {
                    // Diagonal sunbeams slanting across glass
                    val beamColor = palette.inkSecondary.copy(alpha = 0.22f)
                    for (b in 0..2) {
                        val bx = innerL + 2 + b * 4
                        for (step in 0 until innerH) {
                            val gx = bx + (innerH - step) / 2
                            if (gx in innerL until (innerL + innerW)) {
                                drawPx(ox, oy, px, gx.toFloat(), (innerT + step).toFloat(), beamColor, 1f, 1f)
                            }
                        }
                    }
                }
            }
        } else {
            // Crescent moon (visible on CLEAR or PARTLY_CLOUDY nights)
            if (weatherCondition == WeatherCondition.CLEAR || weatherCondition == WeatherCondition.PARTLY_CLOUDY) {
                val moonX = innerL + innerW - 6
                val moonY = innerT + 1
                val moon = arrayOf(
                    ".##.",
                    "##..",
                    "##..",
                    ".##."
                )
                drawPixelBitmap(
                    ox + moonX * px,
                    oy + moonY * px,
                    px,
                    moon,
                    primary = palette.inkPrimary,
                    secondary = Color.Transparent
                )
            }
            // Twinkling stars
            if (weatherCondition != WeatherCondition.OVERCAST && weatherCondition != WeatherCondition.THUNDERSTORM) {
                val stars = listOf(
                    Triple(0.16f, 0.24f, 0.0f),
                    Triple(0.34f, 0.56f, 1.4f),
                    Triple(0.52f, 0.20f, 2.7f),
                    Triple(0.24f, 0.72f, 4.1f),
                    Triple(0.66f, 0.45f, 5.2f)
                )
                for ((sx, sy, phase) in stars) {
                    val twinkle = sin(animTimeSec * 2.8f + phase)
                    if (twinkle > -0.35f) {
                        val gx = innerL + (sx * (innerW - 2)).toInt()
                        val gy = innerT + (sy * (innerH - 2)).toInt()
                        val col = if (twinkle > 0.45f) palette.inkPrimary else palette.inkSecondary
                        drawPx(ox, oy, px, gx.toFloat(), gy.toFloat(), col, 1f, 1f)
                    }
                }
            }
        }

        // Drifting Clouds
        if (weatherCondition != WeatherCondition.CLEAR) {
            val cloudCount = when (weatherCondition) {
                WeatherCondition.PARTLY_CLOUDY -> 1
                WeatherCondition.OVERCAST, WeatherCondition.THUNDERSTORM -> 3
                else -> 2
            }
            val cloudColor = if (weatherCondition == WeatherCondition.THUNDERSTORM || weatherCondition == WeatherCondition.OVERCAST) {
                palette.inkPrimary.copy(alpha = 0.78f)
            } else {
                palette.inkSecondary
            }
            for (i in 0 until cloudCount) {
                val speed = 1.6f + i * 0.5f
                val span = innerW + 10f
                val cx = innerL - 4f + ((animTimeSec * speed + i * (span / cloudCount)) % span)
                val cy = innerT + 1f + (i % 2) * 2f
                for (dx in 0..6) {
                    val gx = cx.toInt() + dx
                    if (gx in innerL until (innerL + innerW)) {
                        drawPx(ox, oy, px, gx.toFloat(), cy + 1f, cloudColor, 1f, 1f)
                        if (dx in 1..5) {
                            drawPx(ox, oy, px, gx.toFloat(), cy, cloudColor, 1f, 1f)
                        }
                    }
                }
            }
        }

        // Rain / Thunderstorm Streaks + Lightning Bolt
        if (weatherCondition == WeatherCondition.RAIN || weatherCondition == WeatherCondition.THUNDERSTORM) {
            val drops = if (weatherCondition == WeatherCondition.THUNDERSTORM) 14 else 9
            val speed = if (weatherCondition == WeatherCondition.THUNDERSTORM) 16f else 11f
            for (d in 0 until drops) {
                val progress = ((animTimeSec * speed + d * 2.37f) % (innerH + 3f))
                val baseCol = innerL + ((d * 5 + 1) % innerW)
                val gx = baseCol - (progress * 0.35f).toInt()
                val gy = innerT + progress.toInt()
                val wrappedX = innerL + (((gx - innerL) % innerW) + innerW) % innerW
                if (gy in innerT until (innerT + innerH - 1)) {
                    drawPx(ox, oy, px, wrappedX.toFloat(), gy.toFloat(), palette.inkPrimary, 1f, 2f)
                }
            }
            if (isLightningFlash) {
                val lx = innerL + innerW / 2
                drawPx(ox, oy, px, lx.toFloat(), (innerT + 2).toFloat(), palette.inkPrimary, 1f, 2f)
                drawPx(ox, oy, px, (lx - 1).toFloat(), (innerT + 4).toFloat(), palette.inkPrimary, 2f, 1f)
                drawPx(ox, oy, px, lx.toFloat(), (innerT + 5).toFloat(), palette.inkPrimary, 1f, 2f)
                drawPx(ox, oy, px, (lx - 1).toFloat(), (innerT + 7).toFloat(), palette.inkPrimary, 1f, 2f)
            }
        }

        // Gently Falling Snow Flurries
        if (weatherCondition == WeatherCondition.SNOW) {
            for (s in 0 until 10) {
                val fall = ((animTimeSec * 3.8f + s * 1.9f) % innerH)
                val sway = sin(animTimeSec * 2.5f + s * 1.3f) * 1.5f
                val gx = innerL + (((s * 4 + sway.toInt()) % innerW) + innerW) % innerW
                val gy = innerT + fall.toInt()
                if (gy in innerT until (innerT + innerH)) {
                    drawPx(ox, oy, px, gx.toFloat(), gy.toFloat(), palette.inkPrimary, 1f, 1f)
                }
            }
        }

        // Window Mullions (crossbar) & Sill
        val midCol = cols / 2
        val midRow = rows / 2
        drawPx(ox, oy, px, midCol.toFloat(), 1f, palette.inkPrimary, 1f, (rows - 2).toFloat())
        drawPx(ox, oy, px, 1f, midRow.toFloat(), palette.inkPrimary, (cols - 2).toFloat(), 1f)
        // Extended windowsill ledge
        drawPx(ox, oy, px, -1f, rows.toFloat(), palette.inkPrimary, (cols + 2).toFloat(), 1f)
        drawPx(ox, oy, px, 0f, (rows + 1).toFloat(), palette.inkSecondary, cols.toFloat(), 1f)
    }

    // -------------------------------------------------------------------------
    // Signature Honda ADV 160 Adventure Scooter Pixel Art
    // -------------------------------------------------------------------------

    /**
     * Draws ClockMate's signature Honda ADV 160 adventure scooter:
     * - Tall angled adventure windscreen
     * - Sharp dual-LED adventure front beak / nose cowl
     * - Exposed handlebars + risers + compact mirrors
     * - Stepped adventure side fairing panels & floorboard
     * - Two-tier stepped adventure seat + rear grab rail
     * - Twin rear piggyback reservoir shocks
     * - Upswept sporty exhaust muffler
     * - Block-tread adventure tires with animated spinning spokes
     * - Optional deployable kickstand + headlight beam cone
     *
     * Anchor: (centerX, groundY) is the bottom center of the tires on the ground.
     */
    fun DrawScope.drawHondaAdv160(
        centerX: Float,
        groundY: Float,
        px: Float,
        palette: LcdPalette,
        facingRight: Boolean,
        wheelSpinRad: Float,
        isParked: Boolean,
        headlightOn: Boolean,
        suspensionBouncePx: Float = 0f,
        showRider: Boolean = false,
        animTimeSec: Float = 0f
    ) {
        // Virtual grid: 42 cols wide x 24 rows tall (facing RIGHT by default, flipped cleanly for LEFT)
        val gridW = 42f
        val gridH = 24f
        val ox = centerX - (gridW * 0.5f) * px
        val oy = groundY - gridH * px

        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background

        fun p(gx: Float, gy: Float, color: Color, w: Float = 1f, h: Float = 1f) {
            val drawX = if (facingRight) gx else (gridW - gx - w)
            drawPx(ox, oy, px, drawX, gy, color, w, h)
        }

        // Ground shadow beneath scooter
        p(4f, 23.2f, sec.copy(alpha = 0.45f), 34f, 1f)

        // Headlight beam cone when riding in dusk/evening/night
        if (headlightOn) {
            val beamSign = if (facingRight) 1f else -1f
            val lampX = if (facingRight) ox + 37f * px else ox + 5f * px
            val lampY = oy + (10f + suspensionBouncePx) * px
            val beamLen = 28f * px
            val beamPath = Path().apply {
                moveTo(lampX, lampY)
                lineTo(lampX + beamSign * beamLen, lampY - 5f * px)
                lineTo(lampX + beamSign * beamLen, lampY + 12f * px)
                close()
            }
            drawPath(
                path = beamPath,
                brush = Brush.horizontalGradient(
                    colors = if (facingRight) {
                        listOf(
                            palette.ambientGlow.copy(alpha = if (palette.isNight) 0.42f else 0.20f),
                            Color.Transparent
                        )
                    } else {
                        listOf(
                            Color.Transparent,
                            palette.ambientGlow.copy(alpha = if (palette.isNight) 0.42f else 0.20f)
                        )
                    },
                    startX = if (facingRight) lampX else lampX - beamLen,
                    endX = if (facingRight) lampX + beamLen else lampX
                )
            )
        }

        // Wheels (stationary on groundY; body bounces slightly above)
        drawAdvWheel(ox, oy, px, gridW, 9f, 19f, radiusG = 4.2f, facingRight, wheelSpinRad, ink, sec, bg)
        drawAdvWheel(ox, oy, px, gridW, 33f, 19f, radiusG = 4.5f, facingRight, wheelSpinRad, ink, sec, bg)

        // Kickstand when parked
        if (isParked) {
            p(16f, 19f, ink, 1f, 2f)
            p(15f, 21f, ink, 1f, 2f)
            p(14f, 23f, ink, 2f, 1f)
        }

        val b = suspensionBouncePx // vertical bounce offset for chassis/bodywork

        // --- REAR SWINGARM, TWIN PIGGYBACK SHOCKS & UPSWEPT EXHAUST ---
        // Rear mudguard & tail tidy
        p(3f, 12f + b, ink, 4f, 1f)
        p(2f, 13f + b, sec, 2f, 1f)
        // Twin rear piggyback reservoir shock (distinctive ADV 160 golden/secondary canister!)
        p(10f, 13f + b, sec, 1.4f, 5f)
        p(11.6f, 13.5f + b, ink, 1f, 2.2f) // piggyback canister
        p(10f, 14f + b, ink, 1.4f, 0.7f)
        p(10f, 15.5f + b, ink, 1.4f, 0.7f)
        p(10f, 17f + b, ink, 1.4f, 0.7f)

        // Upswept sporty adventure exhaust muffler
        p(12f, 18.5f + b, sec, 4f, 1.5f)
        p(7f, 16.5f + b, ink, 6f, 2.2f)
        p(5f, 15.5f + b, ink, 4f, 2f)
        p(8f, 17.2f + b, bg, 3f, 0.8f) // heat shield cut

        // --- STEPPED SIDE FAIRING & FLOORBOARD TUNNEL ---
        // Lower floorboard & center backbone tunnel
        p(14f, 17f + b, ink, 14f, 2.2f)
        p(16f, 15f + b, ink, 10f, 2.2f)
        p(18f, 16f + b, sec, 6f, 1f) // side footwell groove
        // Angular mid-body ADV side fairing panels
        p(7f, 11f + b, ink, 11f, 3.5f)
        p(9f, 12f + b, sec, 8f, 1.2f) // angular ADV graphic stripe
        p(16f, 12.5f + b, ink, 11f, 2.8f)
        p(23f, 10f + b, ink, 9f, 6.5f)
        p(25f, 12f + b, sec, 6f, 1.2f) // sharp side fairing vent
        p(27f, 14f + b, bg, 2f, 1f)    // front aero cutout

        // --- STEPPED TWO-TIER ADVENTURE SEAT & REAR GRAB RAIL ---
        // Rear grab rail
        p(4f, 10.2f + b, sec, 5f, 1f)
        // Raised pillion tier
        p(7f, 9.8f + b, ink, 7f, 1.8f)
        // Lower stepped rider tier
        p(13f, 10.8f + b, ink, 9f, 2f)
        p(14f, 10.6f + b, sec, 7f, 0.7f)

        // --- FRONT TELESCOPIC FORK & HIGH FRONT FENDER ---
        p(30f, 13f + b, sec, 2f, 3f)
        p(31.5f, 16f + b, sec, 1.6f, 3.2f)
        p(30f, 14f + b, ink, 6f, 1.2f) // front adventure fender

        // --- SHARP DUAL-LED ADVENTURE FRONT BEAK / NOSE COWL ---
        p(28f, 8.5f + b, ink, 8f, 3.5f)
        p(34f, 9.5f + b, ink, 4.5f, 2f) // aggressive front beak point
        // Dual-LED DRL / Headlight brow
        p(34.5f, 10f + b, if (headlightOn) palette.ambientGlow else bg, 2.8f, 1f)
        p(32.5f, 9.2f + b, sec, 2.2f, 0.8f)

        // --- EXPOSED ADVENTURE HANDLEBARS, RISERS & MIRROR ---
        p(27f, 6.8f + b, ink, 1.6f, 2.5f) // bar riser
        p(25.5f, 6.2f + b, ink, 4.2f, 1.1f) // wide handlebar + grips
        p(26.2f, 4.6f + b, sec, 0.9f, 1.8f) // mirror stalk
        p(25f, 3.8f + b, ink, 2.5f, 1.2f)   // rearview mirror

        // --- TALL ANGLED HONDA ADV 160 ADVENTURE WINDSCREEN ---
        // Signature tall raked windscreen extending cleanly above the front cowl!
        p(30f, 7.5f + b, ink, 1.5f, 1.5f) // windscreen bracket
        p(30.8f, 5.5f + b, sec, 1.4f, 2.5f)
        p(31.8f, 3.5f + b, sec, 1.3f, 2.5f)
        p(32.6f, 2.0f + b, ink, 1.2f, 2.0f) // top edge of windscreen
        p(30.2f, 4.5f + b, ink.copy(alpha = 0.35f), 1.6f, 3.5f) // tinted shield sheen

        // --- OPTIONAL RIDER SEATED ON HONDA ADV 160 ---
        if (showRider) {
            val leanBob = sin(animTimeSec * 12f) * 0.25f
            val rb = b + leanBob
            // Full-face adventure helmet with peak & visor glint
            p(18f, 0.2f + rb, ink, 6f, 5.2f)
            p(22.5f, 0.6f + rb, ink, 2.5f, 1f) // helmet adventure peak
            p(21.5f, 1.8f + rb, bg, 2.6f, 1.8f) // visor shield
            p(22.5f, 2.1f + rb, sec, 1f, 0.8f)  // visor glint

            // Jacket / torso leaning naturally forward toward handlebars
            p(16.5f, 5.2f + rb, ink, 5.5f, 5.8f)
            p(18f, 6.2f + rb, sec, 2f, 3.5f) // jacket stripe/backpack strap
            // Tiny scarf/jacket flutter behind neck
            val flutter = if (sin(animTimeSec * 18f) > 0f) 0f else 0.7f
            p(13.5f, 5.8f + rb + flutter, sec, 3f, 1.1f)

            // Arms reaching forward gripping ADV handlebars
            p(21.5f, 6.2f + rb, ink, 4.5f, 1.6f)
            p(25.2f, 6.0f + rb, ink, 1.5f, 1.5f) // gloved hand on grip

            // Seated rider leg resting on ADV 160 floorboard
            p(18.5f, 10.6f + rb, ink, 4.5f, 2.4f) // thigh
            p(22f, 12.6f + rb, ink, 2.4f, 4.2f)   // shin
            p(23.5f, 16.0f + rb, ink, 3.2f, 1.4f) // boot on footwell

            // Animated exhaust puffs trailing behind upswept muffler!
            for (puff in 0..2) {
                val pCycle = ((animTimeSec * 3.2f + puff * 0.33f) % 1f)
                val puffX = 3f - pCycle * 10f
                val puffY = 14.8f + b - pCycle * 2.5f
                val puffAlpha = (1f - pCycle) * 0.55f
                val puffSize = 1.2f + pCycle * 1.4f
                p(puffX, puffY, sec.copy(alpha = puffAlpha), puffSize, puffSize * 0.75f)
            }
        }
    }

    private fun DrawScope.drawAdvWheel(
        ox: Float,
        oy: Float,
        px: Float,
        gridW: Float,
        cxG: Float,
        cyG: Float,
        radiusG: Float,
        facingRight: Boolean,
        spinRad: Float,
        ink: Color,
        sec: Color,
        bg: Color
    ) {
        val realCxG = if (facingRight) cxG else (gridW - cxG)
        val cx = ox + realCxG * px
        val cy = oy + cyG * px
        val r = radiusG * px

        // Outer chunky block-tread tire
        drawCircle(color = ink, radius = r, center = Offset(cx, cy))
        // Rim interior cutout
        drawCircle(color = bg, radius = r * 0.58f, center = Offset(cx, cy))
        // Inner rim ring
        drawCircle(color = sec, radius = r * 0.56f, center = Offset(cx, cy), style = Stroke(width = px * 0.85f))

        // Animated spinning adventure spokes (3 crossing spokes)
        val dir = if (facingRight) 1f else -1f
        for (s in 0 until 3) {
            val angle = spinRad * dir + s * (PI.toFloat() / 3f)
            val dx = cos(angle) * r * 0.52f
            val dy = sin(angle) * r * 0.52f
            drawLine(
                color = ink,
                start = Offset(cx - dx, cy - dy),
                end = Offset(cx + dx, cy + dy),
                strokeWidth = (px * 0.7f).coerceAtLeast(1.2f)
            )
        }
        // Center hub
        drawCircle(color = ink, radius = px * 1.0f, center = Offset(cx, cy))
    }

    // -------------------------------------------------------------------------
    // Autonomous Buddy Character Sprite (60fps animated)
    // -------------------------------------------------------------------------

    /**
     * Draws the expressive monochrome LCD pixel-art buddy grounded at (footX, groundY).
     */
    fun DrawScope.drawBuddyCharacter(
        footX: Float,
        groundY: Float,
        px: Float,
        palette: LcdPalette,
        activity: BuddyActivity,
        facingRight: Boolean,
        wearingPajamas: Boolean,
        wearingHelmet: Boolean,
        holdingCoffee: Boolean,
        animTimeSec: Float,
        activityProgress: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background

        // Special horizontal sleeping / snoozed pose is drawn integrated with the bed in LivingDioramaCanvas
        if (activity == BuddyActivity.SLEEPING_IN_BED || activity == BuddyActivity.SNOOZED_UNDER_BLANKET) {
            return
        }

        val gridW = 14f
        val gridH = 20f
        val ox = footX - (gridW * 0.5f) * px
        val oy = groundY - gridH * px

        fun p(gx: Float, gy: Float, color: Color, w: Float = 1f, h: Float = 1f) {
            val dx = if (facingRight) gx else (gridW - gx - w)
            drawPx(ox, oy, px, dx, gy, color, w, h)
        }

        val isWalking = activity == BuddyActivity.WALKING_TO_DESK ||
            activity == BuddyActivity.WALKING_TO_COFFEE ||
            activity == BuddyActivity.ENTERING_HOME_DOOR ||
            activity == BuddyActivity.GETTING_INTO_BED

        val isSeated = activity == BuddyActivity.TYPING_AT_DESK ||
            activity == BuddyActivity.BREAK_EATING_LUNCH ||
            activity == BuddyActivity.BREAK_READING ||
            activity == BuddyActivity.READING_ON_COUCH ||
            activity == BuddyActivity.WATCHING_TV_GAMING ||
            activity == BuddyActivity.WAKING_UP_STRETCH

        val breatheY = if (isWalking) {
            abs(sin(animTimeSec * 8.5f)) * -0.6f
        } else {
            if (sin(animTimeSec * 2.4f) > 0.65f) -0.45f else 0f
        }
        val seatDrop = if (isSeated) 2.5f else 0f
        val yOff = breatheY + seatDrop

        // Subtle floor shadow
        p(3.5f, 19.3f, sec.copy(alpha = 0.4f), 7f, 0.9f)

        // --- LEGS & FEET ---
        if (isSeated) {
            // Seated thighs + dangling shins
            p(5f, 14.5f + yOff, ink, 5.5f, 2f)
            p(8.5f, 16.0f + yOff, ink, 2f, 2.6f)
            p(8.5f, 18.2f + yOff, sec, 2.8f, 1.0f)
        } else if (isWalking) {
            val stride = sin(animTimeSec * 9.5f) * 2.1f
            // Back leg
            p(5.2f - stride * 0.65f, 14f + breatheY * 0.4f, sec, 2f, 4.8f)
            p(5.0f - stride * 0.65f, 18.6f, sec, 2.8f, 1.2f)
            // Front leg
            p(6.8f + stride * 0.65f, 14f + breatheY * 0.4f, ink, 2f, 4.8f)
            p(6.8f + stride * 0.65f, 18.6f, ink, 3.0f, 1.2f)
        } else {
            // Standing legs
            p(4.6f, 14.2f, ink, 2.0f, 4.8f)
            p(7.4f, 14.2f, ink, 2.0f, 4.8f)
            // Shoes / cozy slippers
            val shoeColor = if (wearingPajamas) sec else ink
            p(4.4f, 18.7f, shoeColor, 2.5f, 1.1f)
            p(7.3f, 18.7f, shoeColor, 2.8f, 1.1f)
        }

        // --- TORSO (Day Clothes vs Striped Pajamas) ---
        p(4.2f, 8.2f + yOff, ink, 5.6f, 6.2f)
        if (wearingPajamas) {
            // Cute horizontal pajama stripes
            p(4.5f, 9.4f + yOff, bg, 5.0f, 0.8f)
            p(4.5f, 11.2f + yOff, bg, 5.0f, 0.8f)
            p(4.5f, 13.0f + yOff, bg, 5.0f, 0.8f)
        } else {
            // Crisp day shirt collar & subtle center detail
            p(6.3f, 8.4f + yOff, bg, 1.6f, 1.4f)
            p(6.7f, 9.8f + yOff, sec, 0.9f, 3.2f)
        }

        // --- HEAD (Hair / Blinking Eyes / Optional Helmet) ---
        if (wearingHelmet) {
            // Full-face adventure helmet
            p(3.6f, 2.0f + yOff, ink, 6.8f, 6.0f)
            p(8.2f, 3.5f + yOff, bg, 2.3f, 2.1f) // visor
            p(8.9f, 3.8f + yOff, sec, 1f, 0.9f)  // visor reflection
            p(8.6f, 2.2f + yOff, ink, 2.5f, 0.9f) // helmet peak
        } else {
            // Rounded pixel head with fluffy tuft of hair
            p(4.2f, 2.5f + yOff, ink, 5.6f, 1.6f) // hair crown
            p(3.8f, 3.3f + yOff, ink, 1.2f, 2.4f) // back hair
            p(4.6f, 3.8f + yOff, bg, 4.9f, 4.1f)  // face fill
            // Head outline
            p(4.2f, 7.6f + yOff, ink, 5.6f, 0.7f)
            p(9.4f, 3.6f + yOff, ink, 0.7f, 4.3f)
            p(4.2f, 3.6f + yOff, ink, 0.7f, 4.3f)

            // Blinking eyes every ~4.2 seconds
            val isBlinking = (animTimeSec % 4.2f) > 4.02f
            if (isBlinking || activity == BuddyActivity.WAKING_UP_STRETCH) {
                p(7.2f, 5.4f + yOff, ink, 1.4f, 0.6f)
            } else {
                p(7.5f, 4.8f + yOff, ink, 1.0f, 1.3f)
            }
            // Tiny expression mouth
            if (activity == BuddyActivity.WAKING_UP_STRETCH) {
                p(7.6f, 6.5f + yOff, ink, 1.1f, 1.0f) // cute yawn
            } else {
                p(7.7f, 6.6f + yOff, sec, 1.0f, 0.6f)
            }
        }

        // --- ARMS & ACTIVITY-SPECIFIC PROPS ---
        when (activity) {
            BuddyActivity.STRETCHING_AT_WORK, BuddyActivity.WAKING_UP_STRETCH -> {
                // Both arms stretched joyfully high overhead!
                val reach = sin(animTimeSec * 3.8f) * 0.6f
                p(2.5f, 3.2f + yOff + reach, ink, 1.7f, 5.6f)
                p(9.8f, 3.2f + yOff + reach, ink, 1.7f, 5.6f)
                // Little pixel stretch sparkles above hands
                val sp = if (sin(animTimeSec * 6f) > 0f) 0f else 0.8f
                p(1.5f, 1.2f + yOff - sp, sec, 1f, 1f)
                p(11.5f, 1.2f + yOff - sp, sec, 1f, 1f)
                p(6.5f, 0.2f + yOff - sp, sec, 1f, 1f)
            }

            BuddyActivity.TYPING_AT_DESK -> {
                // Alternating left/right hands tapping rapidly at keyboard
                val tapA = if (sin(animTimeSec * 22f) > 0f) -0.7f else 0f
                val tapB = if (sin(animTimeSec * 22f + PI.toFloat()) > 0f) -0.7f else 0f
                p(9.2f, 10.0f + yOff, ink, 3.2f, 1.4f)
                p(11.6f, 10.6f + yOff + tapA, ink, 1.4f, 1.2f)
                p(8.5f, 10.8f + yOff + tapB, sec, 2.8f, 1.2f)
            }

            BuddyActivity.HANGING_KEYS -> {
                // Arm reaching upward to the wall key hook with glinting key fob!
                val lift = sin(activityProgress * PI.toFloat()).coerceIn(0f, 1f) * 3.5f
                p(9.4f, 8.8f + yOff - lift, ink, 3.4f, 1.5f)
                p(12.2f, 8.4f + yOff - lift, ink, 1.4f, 2.0f) // key fob
                if (sin(animTimeSec * 12f) > 0f) {
                    p(13.2f, 7.2f + yOff - lift, sec, 1f, 1f) // glint
                }
            }

            BuddyActivity.COOKING_DINNER -> {
                // Arm stirring/flipping pan with spatula
                val stir = sin(animTimeSec * 8f) * 1.1f
                p(9.2f, 9.6f + yOff, ink, 3.4f, 1.4f)
                p(12.0f, 8.8f + yOff + stir * 0.5f, sec, 2.2f, 0.9f)
            }

            BuddyActivity.WATERING_PLANT -> {
                // Holding a pixel watering can tilted over the plant with falling droplets!
                p(9.0f, 9.6f + yOff, ink, 3.2f, 1.4f)
                // Watering can body & spout
                p(11.2f, 9.0f + yOff, ink, 3.4f, 2.5f)
                p(14.2f, 8.4f + yOff, ink, 2.0f, 1.0f)
                // Animated falling water droplets
                for (d in 0..2) {
                    val dropP = ((animTimeSec * 4.5f + d * 0.33f) % 1f)
                    val dx = 16.0f + dropP * 1.4f
                    val dy = 9.5f + yOff + dropP * 6.5f
                    p(dx, dy, sec, 0.9f, 1.1f)
                }
            }

            BuddyActivity.BRUSHING_TEETH, BuddyActivity.MORNING_WASH_PREP -> {
                // Arm reciprocating rapidly at mouth with toothbrush & tiny foam bubbles!
                val scrub = sin(animTimeSec * 16f) * 1.1f
                p(8.8f, 6.4f + yOff + scrub * 0.3f, ink, 2.5f, 1.3f)
                p(7.8f + scrub * 0.5f, 6.2f + yOff, sec, 2.6f, 0.8f) // toothbrush
                // Foam bubble
                val bRise = (animTimeSec * 2.5f) % 2.4f
                p(9.6f, 6.2f + yOff - bRise, sec.copy(alpha = 0.7f), 1.0f, 1.0f)
            }

            BuddyActivity.CHANGING_CLOTHES -> {
                // Stylized pixel clothes-change puff cloud swirling around torso!
                val puffSpin = animTimeSec * 7f
                for (i in 0..5) {
                    val ang = puffSpin + i * (PI.toFloat() / 3f)
                    val cx = 7f + cos(ang) * 4.6f
                    val cy = 10.5f + yOff + sin(ang) * 3.8f
                    p(cx - 1.2f, cy - 1.2f, if (i % 2 == 0) sec else ink.copy(alpha = 0.75f), 2.4f, 2.2f)
                }
                // Little sparkle stars around puff
                if (sin(animTimeSec * 11f) > 0f) {
                    p(1.2f, 6.5f + yOff, ink, 1f, 1f)
                    p(12.2f, 12.0f + yOff, ink, 1f, 1f)
                }
            }

            BuddyActivity.READING_ON_COUCH, BuddyActivity.BREAK_READING -> {
                // Holding an open pixel book
                p(8.8f, 10.2f + yOff, ink, 2.6f, 1.4f)
                p(10.8f, 9.0f + yOff, ink, 2.6f, 3.0f)
                p(11.3f, 9.5f + yOff, bg, 1.6f, 2.0f)
            }

            BuddyActivity.WATCHING_TV_GAMING -> {
                // Holding a tiny game controller with animated thumb presses!
                val thumb = if (sin(animTimeSec * 14f) > 0f) -0.5f else 0f
                p(8.8f, 10.4f + yOff, ink, 2.8f, 1.4f)
                p(11.0f, 10.0f + yOff + thumb, ink, 2.6f, 1.6f)
                p(11.5f, 10.4f + yOff + thumb, bg, 0.7f, 0.7f)
            }

            BuddyActivity.BREAK_EATING_LUNCH -> {
                // Lifting fork/chopsticks periodically to mouth
                val eatWave = sin(animTimeSec * 3.6f).coerceIn(0f, 1f)
                p(8.8f, 10.2f + yOff - eatWave * 2.8f, ink, 2.8f, 1.4f)
                p(11.2f, 9.8f + yOff - eatWave * 2.8f, sec, 1.8f, 0.8f)
            }

            BuddyActivity.SIPPING_COFFEE, BuddyActivity.BREWING_COFFEE -> {
                // Holding steaming coffee mug, lifting periodically for a sip
                val sipLift = if (activity == BuddyActivity.SIPPING_COFFEE) {
                    (sin(animTimeSec * 2.2f).coerceIn(0f, 1f)) * 2.6f
                } else 0f
                p(9.0f, 9.6f + yOff - sipLift, ink, 2.6f, 1.4f)
                drawCoffeeMug(ox, oy, px, gridW, facingRight, 11.2f, 8.6f + yOff - sipLift, ink, sec, bg, animTimeSec)
            }

            else -> {
                // Natural idle or walking arm swing (+ coffee mug if holdingCoffee)
                val swing = if (isWalking) sin(animTimeSec * 9.5f) * 1.6f else 0f
                p(2.8f - swing * 0.4f, 8.8f + yOff, sec, 1.5f, 4.4f)
                p(9.6f + swing * 0.4f, 8.8f + yOff, ink, 1.6f, 4.4f)
                if (holdingCoffee) {
                    drawCoffeeMug(ox, oy, px, gridW, facingRight, 10.8f + swing * 0.4f, 11.6f + yOff, ink, sec, bg, animTimeSec)
                }
            }
        }
    }

    private fun DrawScope.drawCoffeeMug(
        ox: Float,
        oy: Float,
        px: Float,
        gridW: Float,
        facingRight: Boolean,
        gx: Float,
        gy: Float,
        ink: Color,
        sec: Color,
        bg: Color,
        animTimeSec: Float
    ) {
        fun p(x: Float, y: Float, c: Color, w: Float = 1f, h: Float = 1f) {
            val dx = if (facingRight) x else (gridW - x - w)
            drawPx(ox, oy, px, dx, y, c, w, h)
        }
        p(gx, gy, ink, 2.2f, 2.4f)
        p(gx + 0.5f, gy + 0.5f, bg, 1.2f, 0.8f)
        p(gx + 2.1f, gy + 0.5f, ink, 0.8f, 1.4f) // handle
        // Rising pixel steam
        val sRise = (animTimeSec * 2.4f) % 2.5f
        val sWiggle = sin(animTimeSec * 5f) * 0.5f
        p(gx + 0.8f + sWiggle, gy - 1.2f - sRise, sec.copy(alpha = 0.65f), 0.8f, 1.0f)
    }

    // -------------------------------------------------------------------------
    // Clock Mechanic Crew: Ladder, Toolbox, Parts Cart, Mechanic & Sparks
    // -------------------------------------------------------------------------

    fun DrawScope.drawMechanicLadder(
        ladderX: Float,
        bottomY: Float,
        topY: Float,
        px: Float,
        palette: LcdPalette,
        folded: Boolean = false
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val height = (bottomY - topY).coerceAtLeast(px * 6f)

        if (folded) {
            // Compact folded ladder resting against the wall/floor (used in ALARM_SNOOZE_LEAN)
            val lH = (height * 0.48f).coerceAtLeast(px * 12f)
            val lTop = bottomY - lH
            drawLine(ink, Offset(ladderX - px * 2.2f, bottomY), Offset(ladderX, lTop), strokeWidth = px * 1.1f)
            drawLine(sec, Offset(ladderX + px * 1.2f, bottomY), Offset(ladderX + px * 0.4f, lTop), strokeWidth = px * 0.9f)
            val rungs = (lH / (px * 3.2f)).toInt().coerceIn(3, 8)
            for (r in 1 until rungs) {
                val ry = bottomY - r * (lH / rungs)
                drawLine(ink, Offset(ladderX - px * 2.0f, ry), Offset(ladderX + px * 0.8f, ry), strokeWidth = px * 0.7f)
            }
            return
        }

        val halfW = px * 3.1f
        // Main A-frame climbing rails
        drawLine(ink, Offset(ladderX - halfW, bottomY), Offset(ladderX - halfW * 0.72f, topY), strokeWidth = px * 1.15f)
        drawLine(ink, Offset(ladderX + halfW, bottomY), Offset(ladderX + halfW * 0.72f, topY), strokeWidth = px * 1.15f)
        // Subtle rear stabilizer strut
        drawLine(
            sec.copy(alpha = 0.72f),
            Offset(ladderX + halfW * 1.65f, bottomY),
            Offset(ladderX + halfW * 0.68f, topY + px * 2f),
            strokeWidth = px * 0.85f
        )

        // Crisp horizontal pixel rungs
        val rungSpacing = (px * 3.4f).coerceAtLeast(5f)
        val count = (height / rungSpacing).toInt().coerceIn(4, 28)
        for (i in 1 until count) {
            val frac = i.toFloat() / count
            val ry = bottomY - frac * height
            val hw = halfW * (1f - 0.28f * frac)
            drawLine(
                color = ink,
                start = Offset(ladderX - hw, ry),
                end = Offset(ladderX + hw, ry),
                strokeWidth = (px * 0.8f).coerceAtLeast(1.3f)
            )
        }
    }

    fun DrawScope.drawMechanicToolbox(
        centerX: Float,
        groundY: Float,
        px: Float,
        palette: LcdPalette,
        isPartsCart: Boolean = false
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background

        if (isPartsCart) {
            // Helper mechanic's compact rolling mini parts cart with spare 7-segment bars!
            val ox = centerX - 6f * px
            val oy = groundY - 8f * px
            drawPx(ox, oy, px, 1f, 2f, ink, 10f, 4.5f)
            drawPx(ox, oy, px, 2f, 3f, bg, 8f, 2.5f)
            // Spare tiny segment bars poking out of the cart!
            drawPx(ox, oy, px, 3f, 0.8f, ink, 4.5f, 1.2f)
            drawPx(ox, oy, px, 8.2f, 0.4f, sec, 1.3f, 2.6f)
            // Push handle
            drawPx(ox, oy, px, 0f, 0.5f, ink, 1.2f, 4.5f)
            // Cart wheels
            drawPx(ox, oy, px, 2f, 6.5f, ink, 2f, 1.6f)
            drawPx(ox, oy, px, 8f, 6.5f, ink, 2f, 1.6f)
        } else {
            // Primary mechanic's classic steel pixel toolbox
            val ox = centerX - 5f * px
            val oy = groundY - 6f * px
            drawPx(ox, oy, px, 3f, 0f, ink, 4f, 1f) // handle top
            drawPx(ox, oy, px, 3f, 1f, ink, 1f, 1f)
            drawPx(ox, oy, px, 6f, 1f, ink, 1f, 1f)
            drawPx(ox, oy, px, 0.5f, 2f, ink, 9f, 4f) // box body
            drawPx(ox, oy, px, 1.5f, 3.2f, sec, 7f, 0.9f) // lid seam
            drawPx(ox, oy, px, 4.3f, 3.0f, bg, 1.4f, 1.2f) // latch clasp
        }
    }

    fun DrawScope.drawMechanicActor(
        footX: Float,
        footY: Float,
        px: Float,
        palette: LcdPalette,
        action: MechanicAction,
        isHelper: Boolean,
        carriedSegment: SegmentId?,
        showSparks: Boolean,
        sparkSeed: Int,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background

        val gridW = 14f
        val gridH = 18f
        val ox = footX - (gridW * 0.5f) * px
        val oy = footY - gridH * px
        val facingRight = !isHelper // Primary enters from right / works facing left or right cleanly

        fun p(gx: Float, gy: Float, color: Color, w: Float = 1f, h: Float = 1f) {
            val dx = if (facingRight) gx else (gridW - gx - w)
            drawPx(ox, oy, px, dx, gy, color, w, h)
        }

        val isClimbing = action == MechanicAction.CLIMBING_LADDER
        val isWalking = action == MechanicAction.WALKING_IN || action == MechanicAction.WALKING_OUT
        val isWrenching = action == MechanicAction.DISASSEMBLING ||
            action == MechanicAction.ASSEMBLING ||
            action == MechanicAction.ALARM_BANGING
        val isSnoozeLean = action == MechanicAction.ALARM_SNOOZE_LEAN

        val bob = when {
            isWalking -> abs(sin(animTimeSec * 10f)) * -0.6f
            isClimbing -> sin(animTimeSec * 12f) * 0.5f
            else -> 0f
        }

        // Legs
        if (isClimbing) {
            val step = sin(animTimeSec * 12f) * 1.4f
            p(4.4f, 12.6f + step * 0.5f, ink, 2.0f, 4.8f)
            p(7.6f, 12.6f - step * 0.5f, sec, 2.0f, 4.8f)
        } else if (isWalking) {
            val stride = sin(animTimeSec * 11f) * 1.9f
            p(4.8f - stride * 0.6f, 12.8f, sec, 2.0f, 4.8f)
            p(7.2f + stride * 0.6f, 12.8f, ink, 2.0f, 4.8f)
        } else if (isSnoozeLean) {
            // Crossed relaxed legs leaning on folded ladder
            p(4.6f, 12.8f, ink, 2.0f, 5.0f)
            p(6.8f, 13.0f, sec, 2.4f, 4.8f)
        } else {
            p(4.6f, 12.8f, ink, 2.0f, 5.0f)
            p(7.4f, 12.8f, ink, 2.0f, 5.0f)
        }

        // Mechanic Overalls / Utility Vest
        p(4.0f, 7.2f + bob, ink, 6.0f, 5.8f)
        if (isHelper) {
            // Helper utility vest cross-strap
            p(4.6f, 7.6f + bob, bg, 1.0f, 4.8f)
            p(8.4f, 7.6f + bob, bg, 1.0f, 4.8f)
        } else {
            // Primary mechanic overalls pocket & straps
            p(5.2f, 7.4f + bob, bg, 3.6f, 1.4f)
            p(5.6f, 10.2f + bob, sec, 2.8f, 1.5f)
        }

        // Head + Mechanic Cap / Hard Hat
        p(4.4f, 3.4f + bob, bg, 5.2f, 3.8f)
        p(4.0f, 3.4f + bob, ink, 0.8f, 4.0f)
        p(9.2f, 3.4f + bob, ink, 0.8f, 4.0f)
        p(4.0f, 6.8f + bob, ink, 6.0f, 0.7f)
        // Eyes
        if (isSnoozeLean) {
            p(6.8f, 5.0f + bob, ink, 1.6f, 0.6f) // drowsy closed eye
        } else {
            p(7.3f, 4.6f + bob, ink, 1.0f, 1.2f)
        }

        // Distinct headwear
        if (isHelper) {
            // Striped mechanic beanie
            p(4.0f, 1.6f + bob, ink, 6.0f, 2.0f)
            p(4.6f, 2.2f + bob, bg, 4.8f, 0.7f)
        } else {
            // Classic peaked mechanic cap / hard hat with brim
            p(3.8f, 1.5f + bob, ink, 6.2f, 2.1f)
            p(8.2f, 2.7f + bob, ink, 3.2f, 0.9f) // forward visor brim
        }

        // Arms, Wrench, Carried Segment & Sparks
        when {
            carriedSegment != null -> {
                // Holding a 7-segment bar aloft with both arms!
                p(2.8f, 4.2f + bob, ink, 1.6f, 4.0f)
                p(9.6f, 4.2f + bob, ink, 1.6f, 4.0f)
                val horiz = carriedSegment == SegmentId.A || carriedSegment == SegmentId.D || carriedSegment == SegmentId.G
                if (horiz) {
                    p(2.0f, 2.4f + bob, ink, 10.0f, 1.8f)
                    p(3.2f, 2.8f + bob, sec, 7.6f, 0.7f)
                } else {
                    p(9.6f, 0.2f + bob, ink, 2.0f, 8.2f)
                    p(10.2f, 1.2f + bob, sec, 0.8f, 6.2f)
                }
            }

            isWrenching -> {
                val freq = if (action == MechanicAction.ALARM_BANGING) 22f else 15f
                val swing = sin(animTimeSec * freq)
                val armY = 6.2f + bob - swing * 2.4f
                p(9.2f, armY, ink, 3.4f, 1.4f)
                // Chunky pixel wrench head at tip of arm
                p(12.2f, armY - 1.2f, ink, 2.4f, 1.0f)
                p(13.6f, armY - 0.5f, ink, 1.2f, 2.2f)
                p(12.2f, armY + 0.9f, ink, 2.4f, 1.0f)

                if (showSparks) {
                    val sparkX = if (facingRight) ox + 14.5f * px else ox - 0.5f * px
                    val sparkY = oy + armY * px
                    drawWrenchSparks(sparkX, sparkY, px, palette, sparkSeed, animTimeSec)
                }
                if (action == MechanicAction.ALARM_BANGING) {
                    val waveX = if (facingRight) ox + 15.5f * px else ox - 1.5f * px
                    val waveY = oy + (armY - 0.5f) * px
                    drawAlarmShockwaves(waveX, waveY, px, palette, animTimeSec)
                }
            }

            action == MechanicAction.CELEBRATING -> {
                // Raising wrench triumphantly!
                val pump = abs(sin(animTimeSec * 9f)) * 1.6f
                p(9.6f, 3.0f + bob - pump, ink, 1.6f, 5.2f)
                p(9.2f, 1.2f + bob - pump, ink, 2.6f, 1.8f) // raised wrench
                p(2.6f, 7.8f + bob, sec, 1.5f, 3.8f)
            }

            isSnoozeLean -> {
                // Propped elbow on folded ladder + gentle floating 'z'
                p(2.2f, 7.6f, ink, 2.2f, 3.2f)
                p(9.8f, 8.2f, sec, 1.5f, 3.8f)
                val zRise = (animTimeSec * 1.4f) % 4f
                drawPixelText("z", ox + 9.5f * px, oy - zRise * px, px * 0.7f, sec)
            }

            isClimbing -> {
                val reach = sin(animTimeSec * 12f) * 1.5f
                p(2.6f, 6.2f + reach, ink, 1.6f, 4.0f)
                p(9.8f, 6.2f - reach, ink, 1.6f, 4.0f)
            }

            else -> {
                p(2.6f, 7.8f + bob, sec, 1.6f, 4.2f)
                p(9.8f, 7.8f + bob, ink, 1.6f, 4.2f)
            }
        }
    }

    fun DrawScope.drawWrenchSparks(
        x: Float,
        y: Float,
        px: Float,
        palette: LcdPalette,
        seed: Int,
        animTimeSec: Float
    ) {
        val burst = ((animTimeSec * 9f + seed * 0.37f) % 1f)
        val spread = (1.5f + burst * 4.5f) * px
        val alpha = (1f - burst * 0.75f).coerceIn(0.2f, 1f)
        val c1 = palette.inkPrimary.copy(alpha = alpha)
        val c2 = palette.inkSecondary.copy(alpha = alpha)

        // Crisp flickering pixel sparks (*, /, \, +)
        val angles = floatArrayOf(-2.4f, -1.2f, -0.3f, 0.7f, 1.8f)
        for (i in angles.indices) {
            val a = angles[i] + ((seed + i) % 3) * 0.18f
            val sx = x + cos(a) * spread * (0.7f + (i % 2) * 0.45f)
            val sy = y + sin(a) * spread * (0.7f + (i % 2) * 0.45f)
            drawRect(
                color = if (i % 2 == 0) c1 else c2,
                topLeft = Offset(sx, sy),
                size = Size(px * 1.15f, px * 1.15f)
            )
        }
    }

    fun DrawScope.drawAlarmShockwaves(
        x: Float,
        y: Float,
        px: Float,
        palette: LcdPalette,
        animTimeSec: Float
    ) {
        val pulse = (animTimeSec * 4.5f) % 1f
        for (ring in 0..1) {
            val p = (pulse + ring * 0.5f) % 1f
            val r = (2.5f + p * 7.5f) * px
            val alpha = (1f - p).coerceIn(0f, 1f)
            drawCircle(
                color = palette.inkPrimary.copy(alpha = alpha * 0.85f),
                radius = r,
                center = Offset(x, y),
                style = Stroke(width = px * 0.9f)
            )
        }
    }

    // -------------------------------------------------------------------------
    // Floating Sleep Zzz Particles
    // -------------------------------------------------------------------------

    fun DrawScope.drawFloatingZzz(
        originX: Float,
        originY: Float,
        px: Float,
        palette: LcdPalette,
        animTimeSec: Float,
        snoozed: Boolean = false
    ) {
        val count = if (snoozed) 2 else 3
        for (i in 0 until count) {
            val phase = ((animTimeSec * 0.55f + i * (1f / count)) % 1f)
            val rise = phase * 14f * px
            val drift = sin(phase * PI.toFloat() * 2f + i) * 2.5f * px
            val alpha = sin(phase * PI.toFloat()).coerceIn(0f, 1f)
            val scale = px * (0.65f + phase * 0.42f)
            drawPixelText(
                text = "Z",
                x = originX + drift,
                y = originY - rise,
                px = scale,
                color = palette.inkPrimary.copy(alpha = alpha * 0.88f)
            )
        }
    }

    // -------------------------------------------------------------------------
    // Cozy Bed & Nightstand Lamp (Home & Sleeping)
    // -------------------------------------------------------------------------

    fun DrawScope.drawBedWithOptionalSleeper(
        centerX: Float,
        groundY: Float,
        px: Float,
        palette: LcdPalette,
        sleeping: Boolean,
        snoozed: Boolean,
        lampOn: Boolean,
        animTimeSec: Float
    ) {
        val ink = palette.inkPrimary
        val sec = palette.inkSecondary
        val bg = palette.background

        val ox = centerX - 14f * px
        val oy = groundY - 14f * px

        // Nightstand & Table Lamp to the left of bed
        drawPxBox(ox, oy, px, -7f, 7f, 6f, 7f, fill = bg, stroke = ink)
        drawPx(ox, oy, px, -6f, 10f, sec, 4f, 0.9f) // drawer line
        drawPx(ox, oy, px, -4.4f, 8.6f, ink, 1f, 0.8f) // handle
        // Lamp stem & shade
        drawPx(ox, oy, px, -4.5f, 4f, ink, 1.2f, 3f)
        drawPx(ox, oy, px, -6.5f, 1.5f, ink, 5.2f, 2.6f)
        if (lampOn) {
            drawPx(ox, oy, px, -5.8f, 2.1f, palette.ambientGlow.copy(alpha = 0.85f), 3.8f, 1.4f)
            // Soft downward lamp cone in night mode
            if (palette.isNight) {
                val conePath = Path().apply {
                    moveTo(ox - 6.5f * px, oy + 4.1f * px)
                    lineTo(ox - 1.3f * px, oy + 4.1f * px)
                    lineTo(ox + 2.5f * px, groundY)
                    lineTo(ox - 10.5f * px, groundY)
                    close()
                }
                drawPath(
                    path = conePath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            palette.ambientGlow.copy(alpha = 0.28f),
                            Color.Transparent
                        ),
                        startY = oy + 4f * px,
                        endY = groundY
                    )
                )
            }
        }

        // Bed frame & headboard (right side against wall)
        drawPx(ox, oy, px, 23f, 2f, ink, 2.2f, 12f) // headboard
        drawPx(ox, oy, px, 1f, 8f, ink, 1.8f, 6f)   // footboard
        drawPx(ox, oy, px, 1f, 11f, ink, 24f, 2.0f) // frame rail

        // Mattress & Pillow
        drawPxBox(ox, oy, px, 2.8f, 8.2f, 20.2f, 3.0f, fill = bg, stroke = ink)
        drawPxBox(ox, oy, px, 17.8f, 6.2f, 5.0f, 2.4f, fill = bg, stroke = ink) // pillow

        if (sleeping || snoozed) {
            val breathe = if (sin(animTimeSec * 1.9f) > 0.3f) -0.4f else 0f
            // Tucked blanket mound over sleeping buddy
            drawPx(ox, oy, px, 3.5f, 6.0f + breathe, ink, 13.5f, 3.6f - breathe)
            drawPx(ox, oy, px, 4.5f, 7.0f + breathe, sec, 11.5f, 0.9f) // blanket stripe
            drawPx(ox, oy, px, 4.5f, 8.6f + breathe, sec, 11.5f, 0.8f)

            if (snoozed) {
                // Pulled blanket all the way up over head!
                drawPx(ox, oy, px, 15.5f, 5.2f + breathe, ink, 5.2f, 3.6f)
                drawPx(ox, oy, px, 16.5f, 6.2f + breathe, sec, 3.2f, 0.9f)
            } else {
                // Peaceful sleeping buddy head resting on pillow
                drawPx(ox, oy, px, 17.5f, 4.6f, ink, 4.2f, 2.8f)
                drawPx(ox, oy, px, 17.9f, 5.4f, bg, 2.8f, 1.8f) // face
                drawPx(ox, oy, px, 18.6f, 6.1f, ink, 1.2f, 0.5f) // closed peaceful eye
            }

            // Floating Zzz particles
            drawFloatingZzz(
                originX = ox + 18.5f * px,
                originY = oy + 2.5f * px,
                px = px,
                palette = palette,
                animTimeSec = animTimeSec,
                snoozed = snoozed
            )
        } else {
            // Neatly folded blanket when buddy is awake
            drawPx(ox, oy, px, 3.2f, 7.2f, sec, 10.5f, 2.2f)
            drawPx(ox, oy, px, 3.2f, 7.2f, ink, 10.5f, 0.8f)
        }
    }
}
