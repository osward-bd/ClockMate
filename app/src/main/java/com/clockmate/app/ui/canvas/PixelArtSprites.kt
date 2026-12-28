package com.clockmate.app.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.clockmate.app.clock.MechanicAction
import com.clockmate.app.clock.MechanicActorState
import com.clockmate.app.model.BuddyActivity
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.model.WeatherState
import com.clockmate.app.ui.theme.LcdPalette
import com.clockmate.app.ui.theme.decorPalette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

// =============================================================================
// 1. Core Edge-Snapped Virtual Pixel Engine, 5-Tone Bitmap & 2x2 Bayer Dither
// =============================================================================

/**
 * Draws an edge-snapped rectangle on the integer virtual pixel grid `(gx, gy, gw, gh)`.
 * Adjacent cells share the exact same rounded pixel edges, preventing sub-pixel seams and bloat.
 */
fun DrawScope.drawPx(
    ox: Float,
    oy: Float,
    gx: Int,
    gy: Int,
    gw: Int,
    gh: Int,
    u: Float,
    color: Color
) {
    if (color.alpha <= 0.001f || gw <= 0 || gh <= 0 || u <= 0f) return
    val l = (ox + gx * u).roundToInt().toFloat()
    val r = (ox + (gx + gw) * u).roundToInt().toFloat()
    val t = (oy + gy * u).roundToInt().toFloat()
    val b = (oy + (gy + gh) * u).roundToInt().toFloat()
    if (r > l && b > t) {
        drawRect(
            color = color,
            topLeft = Offset(l, t),
            size = Size(r - l, b - t)
        )
    }
}

/**
 * Float-grid overload of [drawPx] that still snaps outer edges cleanly to physical pixels.
 */
fun DrawScope.drawPx(
    ox: Float,
    oy: Float,
    gx: Float,
    gy: Float,
    gw: Float,
    gh: Float,
    u: Float,
    color: Color
) {
    if (color.alpha <= 0.001f || gw <= 0f || gh <= 0f || u <= 0f) return
    val l = (ox + gx * u).roundToInt().toFloat()
    val r = (ox + (gx + gw) * u).roundToInt().toFloat().coerceAtLeast(l + 1f)
    val t = (oy + gy * u).roundToInt().toFloat()
    val b = (oy + (gy + gh) * u).roundToInt().toFloat().coerceAtLeast(t + 1f)
    drawRect(
        color = color,
        topLeft = Offset(l, t),
        size = Size(r - l, b - t)
    )
}

/**
 * Renders a 5-tone monochrome pixel-art bitmap onto the virtual pixel grid.
 *
 * Character mapping:
 * - `'0'` -> [LcdPalette.tone0]
 * - `'1'` -> [LcdPalette.tone1]
 * - `'2'` -> [LcdPalette.tone2]
 * - `'3'` -> [LcdPalette.tone3]
 * - `'4'` -> [LcdPalette.tone4]
 * - `'g'` -> [LcdPalette.lampGlow]
 * - `'.'` / `' '` -> transparent (skipped)
 *
 * Merges contiguous horizontal runs of identical characters per row into a single
 * edge-snapped [drawPx] call for smooth 60fps performance on API 21+ devices.
 */
fun DrawScope.drawToneBitmap(
    ox: Float,
    oy: Float,
    rows: Array<String>,
    u: Float,
    palette: LcdPalette,
    flipX: Boolean = false,
    alpha: Float = 1f
) {
    if (rows.isEmpty() || u <= 0f || alpha <= 0.001f) return
    val snappedOx = ox.roundToInt().toFloat()
    val snappedOy = oy.roundToInt().toFloat()

    var maxCols = 0
    for (row in rows) {
        if (row.length > maxCols) maxCols = row.length
    }
    if (maxCols == 0) return

    val a = alpha.coerceIn(0f, 1f)
    val c0 = if (a < 0.999f) palette.tone0.copy(alpha = palette.tone0.alpha * a) else palette.tone0
    val c1 = if (a < 0.999f) palette.tone1.copy(alpha = palette.tone1.alpha * a) else palette.tone1
    val c2 = if (a < 0.999f) palette.tone2.copy(alpha = palette.tone2.alpha * a) else palette.tone2
    val c3 = if (a < 0.999f) palette.tone3.copy(alpha = palette.tone3.alpha * a) else palette.tone3
    val c4 = if (a < 0.999f) palette.tone4.copy(alpha = palette.tone4.alpha * a) else palette.tone4
    val cg = if (a < 0.999f) palette.lampGlow.copy(alpha = palette.lampGlow.alpha * a) else palette.lampGlow

    for (r in rows.indices) {
        val row = rows[r]
        val len = row.length
        var c = 0
        while (c < len) {
            val ch = row[c]
            val color = when (ch) {
                '0' -> c0
                '1' -> c1
                '2' -> c2
                '3' -> c3
                '4' -> c4
                'g' -> cg
                else -> {
                    c++
                    continue
                }
            }
            var runEnd = c + 1
            while (runEnd < len && row[runEnd] == ch) {
                runEnd++
            }
            val runW = runEnd - c
            val gx = if (flipX) maxCols - runEnd else c
            drawPx(snappedOx, snappedOy, gx, r, runW, 1, u, color)
            c = runEnd
        }
    }
}

private fun isToneCharOpaque(ch: Char): Boolean =
    ch == '0' || ch == '1' || ch == '2' || ch == '3' || ch == '4' || ch == 'g'

/**
 * Stamps only the 1u 4-connected outer rim (every empty pixel orthogonally adjacent to an
 * opaque bitmap pixel) using horizontal run merging for 60fps performance. Used by
 * [drawToneBitmapWithHalo] and multi-part character sprites (Buddy & Mechanics) so a
 * composite silhouette receives a single seamless outer halo with zero internal seams.
 */
private fun DrawScope.drawToneBitmapHaloOnly(
    ox: Float,
    oy: Float,
    rows: Array<String>,
    u: Float,
    flipX: Boolean = false,
    haloColor: Color,
    alpha: Float = 1f
) {
    if (rows.isEmpty() || u <= 0f || alpha <= 0.001f) return
    val a = alpha.coerceIn(0f, 1f)
    val col = if (a < 0.999f) haloColor.copy(alpha = haloColor.alpha * a) else haloColor
    if (col.alpha <= 0.001f) return

    val snappedOx = ox.roundToInt().toFloat()
    val snappedOy = oy.roundToInt().toFloat()

    val rowCount = rows.size
    var maxCols = 0
    for (row in rows) {
        if (row.length > maxCols) maxCols = row.length
    }
    if (maxCols == 0) return

    fun isOpaque(r: Int, c: Int): Boolean {
        if (r !in 0 until rowCount) return false
        val row = rows[r]
        if (c !in 0 until row.length) return false
        return isToneCharOpaque(row[c])
    }

    fun isHaloCell(r: Int, c: Int): Boolean {
        if (isOpaque(r, c)) return false
        return isOpaque(r - 1, c) || isOpaque(r + 1, c) || isOpaque(r, c - 1) || isOpaque(r, c + 1)
    }

    for (r in -1..rowCount) {
        var c = -1
        while (c <= maxCols) {
            if (!isHaloCell(r, c)) {
                c++
                continue
            }
            var runEnd = c + 1
            while (runEnd <= maxCols && isHaloCell(r, runEnd)) {
                runEnd++
            }
            val runW = runEnd - c
            val gx = if (flipX) maxCols - runEnd else c
            drawPx(snappedOx, snappedOy, gx, r, runW, 1, u, col)
            c = runEnd
        }
    }
}

/**
 * Renders a crisp 1u 4-connected outer rim halo in [haloColor] (`tone0` paper highlight in
 * Day LCD; `tone0` obsidian cutout in Night Glow) with horizontal run merging, then draws
 * the full 5-tone monochrome pixel-art bitmap sharply on top for figure-ground pop.
 */
fun DrawScope.drawToneBitmapWithHalo(
    ox: Float,
    oy: Float,
    rows: Array<String>,
    u: Float,
    palette: LcdPalette,
    flipX: Boolean = false,
    haloColor: Color = palette.tone0,
    alpha: Float = 1f
) {
    if (rows.isEmpty() || u <= 0f || alpha <= 0.001f) return
    drawToneBitmapHaloOnly(
        ox = ox,
        oy = oy,
        rows = rows,
        u = u,
        flipX = flipX,
        haloColor = haloColor,
        alpha = alpha
    )
    drawToneBitmap(
        ox = ox,
        oy = oy,
        rows = rows,
        u = u,
        palette = palette,
        flipX = flipX,
        alpha = alpha
    )
}

/**
 * Draws a 2x2 ordered Bayer dithered rectangle on the virtual pixel grid.
 * Matrix: `[[0, 2], [3, 1]]` evaluated on `(gx & 1, gy & 1)`:
 * - `level == 1`: 25% coverage (`bayer < 1`)
 * - `level == 2`: 50% checkerboard coverage (`bayer < 2`)
 * - `level == 3`: 75% coverage (`bayer < 3`)
 * - `level >= 4`: solid fill
 */
fun DrawScope.drawBayerDitherRect(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    u: Float,
    color: Color,
    level: Int,
    alpha: Float = 1f
) {
    if (level <= 0 || width <= 0f || height <= 0f || u <= 0f || alpha <= 0.001f) return
    val finalAlpha = (color.alpha * alpha).coerceIn(0f, 1f)
    if (finalAlpha <= 0.001f) return
    val drawColor = if (alpha < 0.999f) color.copy(alpha = finalAlpha) else color

    val ox = left.roundToInt().toFloat()
    val oy = top.roundToInt().toFloat()
    val cols = (width / u).roundToInt().coerceIn(0, 480)
    val rows = (height / u).roundToInt().coerceIn(0, 320)
    if (cols == 0 || rows == 0) return

    if (level >= 4) {
        drawPx(ox, oy, 0, 0, cols, rows, u, drawColor)
        return
    }

    when (level) {
        1 -> {
            // bayer(gx, gy) < 1 -> gy even && gx even
            var gy = 0
            while (gy < rows) {
                var gx = 0
                while (gx < cols) {
                    drawPx(ox, oy, gx, gy, 1, 1, u, drawColor)
                    gx += 2
                }
                gy += 2
            }
        }
        2 -> {
            // bayer(gx, gy) < 2 -> (gx + gy) even (classic 50% checkerboard)
            for (gy in 0 until rows) {
                var gx = gy and 1
                while (gx < cols) {
                    drawPx(ox, oy, gx, gy, 1, 1, u, drawColor)
                    gx += 2
                }
            }
        }
        else -> {
            // level == 3: bayer(gx, gy) < 3 -> even rows are 100% solid, odd rows fill odd gx
            for (gy in 0 until rows) {
                if ((gy and 1) == 0) {
                    drawPx(ox, oy, 0, gy, cols, 1, u, drawColor)
                } else {
                    var gx = 1
                    while (gx < cols) {
                        drawPx(ox, oy, gx, gy, 1, 1, u, drawColor)
                        gx += 2
                    }
                }
            }
        }
    }
}

// =============================================================================
// 2. Variable-Width Crisp 3..5 x 5 Pixel Bitmap Font
// =============================================================================

private val PIXEL_FONT_5H: Map<Char, Array<String>> = mapOf(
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
    'M' to arrayOf("#...#", "##.##", "#.#.#", "#...#", "#...#"),
    'N' to arrayOf("#..#", "##.#", "#.##", "#..#", "#..#"),
    'O' to arrayOf(".#.", "#.#", "#.#", "#.#", ".#."),
    'P' to arrayOf("##.", "#.#", "##.", "#..", "#.."),
    'Q' to arrayOf(".##.", "#..#", "#..#", "#.##", ".###"),
    'R' to arrayOf("##.", "#.#", "##.", "#.#", "#.#"),
    'S' to arrayOf(".##", "#..", ".#.", "..#", "##."),
    'T' to arrayOf("###", ".#.", ".#.", ".#.", ".#."),
    'U' to arrayOf("#.#", "#.#", "#.#", "#.#", "###"),
    'V' to arrayOf("#.#", "#.#", "#.#", "#.#", ".#."),
    'W' to arrayOf("#...#", "#...#", "#.#.#", "##.##", "#...#"),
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
    ':' to arrayOf(".", "#", ".", "#", "."),
    '.' to arrayOf(".", ".", ".", ".", "#"),
    ',' to arrayOf(".", ".", ".", "#", "#"),
    '·' to arrayOf(".", ".", "#", ".", "."),
    '-' to arrayOf("...", "...", "###", "...", "..."),
    '+' to arrayOf("...", ".#.", "###", ".#.", "..."),
    '/' to arrayOf("..#", "..#", ".#.", "#..", "#.."),
    '°' to arrayOf(".#.", "#.#", ".#.", "...", "..."),
    '|' to arrayOf("#", "#", "#", "#", "#"),
    '!' to arrayOf("#", "#", "#", ".", "#"),
    '?' to arrayOf("##.", "..#", ".#.", "...", ".#."),
    '%' to arrayOf("#.#", "..#", ".#.", "#..", "#.#"),
    '\'' to arrayOf("#", "#", ".", ".", "."),
    '(' to arrayOf(".#", "#.", "#.", "#.", ".#"),
    ')' to arrayOf("#.", ".#", ".#", ".#", "#."),
    ' ' to arrayOf("..", "..", "..", "..", "..")
)

private val FALLBACK_SPACE_GLYPH = PIXEL_FONT_5H[' ']!!

fun measurePixelTextWidth(
    text: String,
    px: Float,
    letterSpacing: Float = 1f
): Float {
    if (text.isEmpty() || px <= 0f) return 0f
    val upper = text.uppercase()
    var totalUnits = 0f
    for (i in upper.indices) {
        val glyph = PIXEL_FONT_5H[upper[i]] ?: FALLBACK_SPACE_GLYPH
        totalUnits += glyph[0].length
        if (i < upper.lastIndex) {
            totalUnits += letterSpacing
        }
    }
    return totalUnits * px
}

fun DrawScope.drawPixelText(
    text: String,
    left: Float,
    top: Float,
    px: Float,
    color: Color,
    letterSpacing: Float = 1f
) {
    if (text.isEmpty() || px <= 0f || color.alpha <= 0.001f) return
    val upper = text.uppercase()
    val startX = left.roundToInt().toFloat()
    val startY = top.roundToInt().toFloat()
    var cursorUnits = 0f

    for (i in upper.indices) {
        val glyph = PIXEL_FONT_5H[upper[i]] ?: FALLBACK_SPACE_GLYPH
        val glyphW = glyph[0].length
        for (r in glyph.indices) {
            val row = glyph[r]
            var c = 0
            while (c < row.length) {
                if (row[c] != '#') {
                    c++
                    continue
                }
                var runEnd = c + 1
                while (runEnd < row.length && row[runEnd] == '#') {
                    runEnd++
                }
                drawPx(
                    ox = startX,
                    oy = startY,
                    gx = cursorUnits + c,
                    gy = r.toFloat(),
                    gw = (runEnd - c).toFloat(),
                    gh = 1f,
                    u = px,
                    color = color
                )
                c = runEnd
            }
        }
        cursorUnits += glyphW + letterSpacing
    }
}

// =============================================================================
// 3. Multi-Tone Monochrome Framed Weather Window + Curtains & Sill Succulent
// =============================================================================

private val WINDOW_SILL_SUCCULENT_6X6: Array<String> = arrayOf(
    "..4.4.",
    ".40424",
    "423434",
    "444444",
    ".41234",
    ".44444"
)

private val WINDOW_CRESCENT_MOON_5X5: Array<String> = arrayOf(
    ".444.",
    "440..",
    "44...",
    "440..",
    ".444."
)

private val WINDOW_CLOUD_10X4: Array<String> = arrayOf(
    "..333.....",
    ".3001333..",
    "311111123.",
    ".3222223.."
)

private val WINDOW_STORM_CLOUD_11X4: Array<String> = arrayOf(
    "..4444.....",
    ".42234444..",
    "4322233334.",
    ".44333344.."
)

fun DrawScope.drawWeatherWindow(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    u: Float,
    weather: WeatherState,
    animTimeSec: Float,
    palette: LcdPalette,
    drawCurtains: Boolean = true,
    drawSillPlant: Boolean = true
) {
    if (width <= 0f || height <= 0f || u <= 0f) return
    val ox = left.roundToInt().toFloat()
    val oy = top.roundToInt().toFloat()
    val cols = (width / u).roundToInt().coerceAtLeast(16)
    val rows = (height / u).roundToInt().coerceAtLeast(12)

    val cond = weather.weatherCondition
    val showNightSky = !weather.isDaylight || palette.isNight

    // Outer casing frame (tone4) + beveled inner trim (tone2 / tone0 / tone3)
    drawPx(ox, oy, 0, 0, cols, rows, u, palette.tone4)
    drawPx(ox, oy, 1, 1, cols - 2, rows - 2, u, palette.tone2)
    // Top-left rim highlight and bottom-right bevel shadow
    val bevelHi = if (palette.isNight) palette.tone3 else palette.tone0
    drawPx(ox, oy, 1, 1, cols - 3, 1, u, bevelHi)
    drawPx(ox, oy, 1, 1, 1, rows - 3, u, bevelHi)
    drawPx(ox, oy, 2, rows - 2, cols - 3, 1, u, palette.tone3)
    drawPx(ox, oy, cols - 2, 2, 1, rows - 3, u, palette.tone3)

    val innerL = 2
    val innerT = 2
    val innerW = (cols - 4).coerceAtLeast(8)
    val innerH = (rows - 4).coerceAtLeast(6)

    // Sky backdrop tuned for crisp contrast in both Day LCD and Night Glow
    val skyBase = when {
        palette.isNight -> palette.tone0
        showNightSky -> palette.tone3
        cond == WeatherCondition.THUNDERSTORM -> palette.tone2
        cond == WeatherCondition.OVERCAST || cond == WeatherCondition.RAIN -> palette.tone1
        else -> palette.tone0
    }
    drawPx(ox, oy, innerL, innerT, innerW, innerH, u, skyBase)

    // Subtle atmospheric horizon / night zenith dither
    if (!showNightSky && cond == WeatherCondition.CLEAR) {
        drawBayerDitherRect(
            left = ox + innerL * u,
            top = oy + (innerT + innerH - (innerH / 3)) * u,
            width = innerW * u,
            height = (innerH / 3) * u,
            u = u,
            color = palette.tone1,
            level = 1
        )
    } else if (showNightSky && !palette.isNight) {
        drawBayerDitherRect(
            left = ox + innerL * u,
            top = oy + innerT * u,
            width = innerW * u,
            height = (innerH / 2) * u,
            u = u,
            color = palette.tone4,
            level = 1
        )
    }

    // Thunderstorm lightning sky flash
    val lightningCycle = animTimeSec % 4.8f
    val isLightningFlash = cond == WeatherCondition.THUNDERSTORM &&
        (lightningCycle in 1.15f..1.26f || lightningCycle in 1.33f..1.40f)
    if (isLightningFlash) {
        val flashCol = if (palette.isNight) palette.lampGlow.copy(alpha = 0.35f) else palette.tone0.copy(alpha = 0.72f)
        drawPx(ox, oy, innerL, innerT, innerW, innerH, u, flashCol)
    }

    // Celestial bodies (Sun + diagonal sunbeams OR Crescent Moon + twinkling stars)
    if (!showNightSky) {
        if (cond == WeatherCondition.CLEAR || cond == WeatherCondition.PARTLY_CLOUDY) {
            val sunX = innerL + innerW - 7
            val sunY = innerT + 1
            val sunOutline = palette.tone4
            val sunCore = if (palette.isNight) palette.lampGlow else palette.tone0
            drawPx(ox, oy, sunX + 1, sunY, 3, 1, u, sunOutline)
            drawPx(ox, oy, sunX, sunY + 1, 5, 3, u, sunOutline)
            drawPx(ox, oy, sunX + 1, sunY + 4, 3, 1, u, sunOutline)
            drawPx(ox, oy, sunX + 1, sunY + 1, 3, 3, u, sunCore)

            // Pulsing cardinal + diagonal rays
            val pulse = if (sin(animTimeSec * 2.4f) > 0f) 1 else 0
            drawPx(ox, oy, sunX - 2 - pulse, sunY + 2, 1, 1, u, palette.tone3)
            drawPx(ox, oy, sunX + 2, sunY + 6 + pulse, 1, 1, u, palette.tone3)
            drawPx(ox, oy, sunX - 1 - pulse, sunY + 5, 1, 1, u, palette.tone2)

            if (cond == WeatherCondition.CLEAR) {
                // Crisp diagonal sunbeam strips slanting down-left
                val beamCol = if (palette.isNight) palette.lampGlow.copy(alpha = 0.16f) else palette.tone1
                for (b in 0..2) {
                    val startX = innerL + 2 + b * 4
                    for (step in 0 until innerH) {
                        val gx = startX + (innerH - step) / 2
                        if (gx in innerL until (innerL + innerW)) {
                            drawPx(ox, oy, gx, innerT + step, 1, 1, u, beamCol)
                        }
                    }
                }
            }
        }
    } else {
        // Night sky: Crescent moon + twinkling pixel stars
        val moonBright = if (palette.isNight) palette.lampGlow else palette.tone0
        val moonDim = if (palette.isNight) palette.tone3 else palette.tone1
        if (cond == WeatherCondition.CLEAR || cond == WeatherCondition.PARTLY_CLOUDY) {
            val moonX = innerL + innerW - 7
            val moonY = innerT + 1
            for (r in WINDOW_CRESCENT_MOON_5X5.indices) {
                val row = WINDOW_CRESCENT_MOON_5X5[r]
                for (c in row.indices) {
                    val ch = row[c]
                    if (ch == '4') {
                        drawPx(ox, oy, moonX + c, moonY + r, 1, 1, u, moonBright)
                    } else if (ch == '0') {
                        drawPx(ox, oy, moonX + c, moonY + r, 1, 1, u, moonDim)
                    }
                }
            }
        }
        if (cond != WeatherCondition.OVERCAST && cond != WeatherCondition.THUNDERSTORM) {
            val starSeeds = arrayOf(
                floatArrayOf(0.16f, 0.22f, 0.0f),
                floatArrayOf(0.32f, 0.56f, 1.3f),
                floatArrayOf(0.48f, 0.18f, 2.5f),
                floatArrayOf(0.22f, 0.74f, 3.8f),
                floatArrayOf(0.64f, 0.42f, 4.9f),
                floatArrayOf(0.76f, 0.70f, 5.7f)
            )
            for (s in starSeeds) {
                val tw = sin(animTimeSec * 2.6f + s[2])
                if (tw > -0.35f) {
                    val gx = innerL + (s[0] * (innerW - 2)).roundToInt().coerceIn(0, innerW - 1)
                    val gy = innerT + (s[1] * (innerH - 2)).roundToInt().coerceIn(0, innerH - 1)
                    drawPx(ox, oy, gx, gy, 1, 1, u, if (tw > 0.45f) moonBright else moonDim)
                }
            }
        }
    }

    // Sculpted drifting clouds clipped cleanly to inner window aperture
    if (cond != WeatherCondition.CLEAR) {
        val cloudCount = when (cond) {
            WeatherCondition.PARTLY_CLOUDY -> 1
            WeatherCondition.OVERCAST, WeatherCondition.THUNDERSTORM -> 3
            else -> 2
        }
        val cloudArt = if (cond == WeatherCondition.THUNDERSTORM || cond == WeatherCondition.OVERCAST) {
            WINDOW_STORM_CLOUD_11X4
        } else {
            WINDOW_CLOUD_10X4
        }
        val span = innerW + 12f
        for (i in 0 until cloudCount) {
            val speed = 1.4f + i * 0.45f
            val rawCx = innerL - 6 + ((animTimeSec * speed + i * (span / cloudCount)) % span).toInt()
            val cy = innerT + 1 + (i % 2) * 3
            for (r in cloudArt.indices) {
                val gy = cy + r
                if (gy !in innerT until (innerT + innerH)) continue
                val row = cloudArt[r]
                for (c in row.indices) {
                    val gx = rawCx + c
                    if (gx !in innerL until (innerL + innerW)) continue
                    val col = when (row[c]) {
                        '0' -> if (palette.isNight) palette.tone3 else palette.tone0
                        '1' -> if (palette.isNight) palette.tone2 else palette.tone1
                        '2' -> palette.tone2
                        '3' -> palette.tone3
                        '4' -> palette.tone4
                        else -> continue
                    }
                    drawPx(ox, oy, gx, gy, 1, 1, u, col)
                }
            }
        }
    }

    // Rain / Thunderstorm streaks + jagged lightning bolt
    if (cond == WeatherCondition.RAIN || cond == WeatherCondition.THUNDERSTORM) {
        val drops = if (cond == WeatherCondition.THUNDERSTORM) 16 else 10
        val speed = if (cond == WeatherCondition.THUNDERSTORM) 17f else 11.5f
        val dropCol = if (palette.isNight) palette.tone3 else palette.tone4
        val dropTip = if (palette.isNight) palette.tone4 else palette.tone3
        for (d in 0 until drops) {
            val prog = (animTimeSec * speed + d * 2.13f) % (innerH + 3f)
            val baseCol = innerL + ((d * 5 + 2) % innerW)
            val rawX = baseCol - (prog * 0.35f).toInt()
            val gx = innerL + (((rawX - innerL) % innerW) + innerW) % innerW
            val gy = innerT + prog.toInt()
            if (gy in innerT until (innerT + innerH - 1)) {
                drawPx(ox, oy, gx, gy, 1, 1, u, dropTip)
                drawPx(ox, oy, gx, gy + 1, 1, 1, u, dropCol)
            }
        }
        if (isLightningFlash) {
            val boltCol = if (palette.isNight) palette.lampGlow else palette.tone4
            val lx = innerL + innerW / 2
            drawPx(ox, oy, lx, innerT + 2, 1, 2, u, boltCol)
            drawPx(ox, oy, lx - 1, innerT + 4, 2, 1, u, boltCol)
            drawPx(ox, oy, lx, innerT + 5, 1, 2, u, boltCol)
            drawPx(ox, oy, lx - 1, innerT + 7, 1, 2, u, boltCol)
        }
    }

    // Snow flurries
    if (cond == WeatherCondition.SNOW) {
        val flakeBright = if (palette.isNight) palette.lampGlow else palette.tone0
        val flakeOutline = if (palette.isNight) palette.tone4 else palette.tone3
        for (s in 0 until 12) {
            val fall = (animTimeSec * 3.4f + s * 1.73f) % innerH
            val sway = sin(animTimeSec * 2.3f + s * 1.17f) * 1.8f
            val gx = innerL + (((s * 4 + sway.roundToInt()) % innerW) + innerW) % innerW
            val gy = innerT + fall.toInt()
            if (gy in innerT until (innerT + innerH)) {
                drawPx(ox, oy, gx, gy, 1, 1, u, if (s % 2 == 0) flakeBright else flakeOutline)
            }
        }
    }

    // Architectural cross mullions (tone4 + inner trim shadow)
    val midCol = cols / 2
    val midRow = rows / 2
    drawPx(ox, oy, midCol, 1, 1, rows - 2, u, palette.tone4)
    drawPx(ox, oy, midCol + 1, 2, 1, rows - 4, u, palette.tone2)
    drawPx(ox, oy, 1, midRow, cols - 2, 1, u, palette.tone4)
    drawPx(ox, oy, 2, midRow + 1, cols - 4, 1, u, palette.tone2)

    // Pulled-back 50% Bayer-dithered fabric curtains with tie-backs & curtain rod
    val maxDrapeW = (cols / 4).coerceIn(4, 7)
    if (drawCurtains) {
        // Curtain rod above window with finials
        drawPx(ox, oy, -3, -1, cols + 6, 1, u, palette.tone4)
        drawPx(ox, oy, -2, -1, cols + 4, 1, u, palette.tone3)
        drawPx(ox, oy, -3, -2, 2, 2, u, palette.tone4)
        drawPx(ox, oy, cols + 1, -2, 2, 2, u, palette.tone4)
        drawPx(ox, oy, -2, -2, 1, 1, u, bevelHi)
        drawPx(ox, oy, cols + 1, -2, 1, 1, u, bevelHi)

        val tieRow = (rows * 0.62f).roundToInt().coerceIn(5, rows - 3)
        for (side in 0..1) {
            val isRight = side == 1
            for (r in 0 until rows) {
                val w = when {
                    r < 2 -> maxDrapeW
                    r < tieRow -> {
                        val frac = (r - 1).toFloat() / (tieRow - 1).coerceAtLeast(1)
                        (maxDrapeW - frac * (maxDrapeW - 2.4f)).roundToInt().coerceAtLeast(2)
                    }
                    r == tieRow -> 2
                    else -> {
                        val frac = (r - tieRow).toFloat() / (rows - tieRow).coerceAtLeast(1)
                        (2.4f + frac * (maxDrapeW - 3.0f)).roundToInt().coerceAtLeast(3)
                    }
                }
                val startCol = if (isRight) (cols + 1 - w) else -1
                // Base linen tone2 fill
                drawPx(ox, oy, startCol, r, w, 1, u, palette.tone2)
                // 50% Bayer-dithered fabric weave in tone3
                for (dx in 0 until w) {
                    val gx = startCol + dx
                    if (((gx + r) and 1) == 0) {
                        drawPx(ox, oy, gx, r, 1, 1, u, palette.tone3)
                    }
                }
                // Crisp outer & inner drape fold outline
                val edgeInner = if (isRight) startCol else (startCol + w - 1)
                val edgeOuter = if (isRight) (startCol + w - 1) else startCol
                drawPx(ox, oy, edgeOuter, r, 1, 1, u, palette.tone4)
                drawPx(ox, oy, edgeInner, r, 1, 1, u, palette.tone4)
                if (w >= 4) {
                    val foldHighlight = if (isRight) edgeInner + 1 else edgeInner - 1
                    drawPx(ox, oy, foldHighlight, r, 1, 1, u, bevelHi)
                }
            }
            // Tie-back band & bow accent
            val tieX = if (isRight) cols - 2 else -1
            drawPx(ox, oy, tieX, tieRow, 3, 1, u, palette.tone4)
            drawPx(ox, oy, tieX + 1, tieRow, 1, 1, u, bevelHi)
        }
    }

    // Deep architectural windowsill ledge + under-sill cast shadow
    drawPx(ox, oy, -2, rows, cols + 4, 1, u, palette.tone4)
    drawPx(ox, oy, -1, rows, cols + 2, 1, u, bevelHi)
    drawPx(ox, oy, -2, rows + 1, cols + 4, 1, u, palette.tone2)
    drawPx(ox, oy, -2, rows + 2, cols + 4, 1, u, palette.tone4)
    drawPx(ox, oy, -1, rows + 3, cols + 2, 1, u, palette.tone3.copy(alpha = 0.55f))

    // Cute potted sill succulent sitting flush on sill top (row = rows), clear of curtain hem
    if (drawSillPlant && cols >= 18) {
        val plantX = if (drawCurtains) {
            (midCol + 2).coerceAtMost(cols - maxDrapeW - 6).coerceAtLeast(innerL + 1)
        } else {
            cols - 8
        }
        val plantY = rows - WINDOW_SILL_SUCCULENT_6X6.size
        drawToneBitmap(
            ox = ox + plantX * u,
            oy = oy + plantY * u,
            rows = WINDOW_SILL_SUCCULENT_6X6,
            u = u,
            palette = palette
        )
    }
}

// =============================================================================
// 4. Honda ADV 160 Adventure Scooter (36w x 21h / 36w x 27h with Rider)
// =============================================================================

private val ADV_WHEEL_FRAMES: Array<Array<String>> = arrayOf(
    arrayOf(
        "..44444..",
        ".4321234.",
        "43104.134",
        "420.4.124",
        "421444124",
        "4214.4124",
        "432...234",
        ".4322234.",
        "..44444.."
    ),
    arrayOf(
        "..44444..",
        ".4321234.",
        "431..4134",
        "4204.4124",
        "421.4.124",
        "4214.4124",
        "4324..234",
        ".4322234.",
        "..44444.."
    ),
    arrayOf(
        "..44444..",
        ".4321234.",
        "4314.4134",
        "420.4.124",
        "421.4.124",
        "421.4.124",
        "4324.4234",
        ".4322234.",
        "..44444.."
    ),
    arrayOf(
        "..44444..",
        ".4321234.",
        "4314..134",
        "4204.4124",
        "421.4.124",
        "4214.4124",
        "432..4234",
        ".4322234.",
        "..44444.."
    )
)

// 36w x 21h Honda ADV 160 chassis facing RIGHT (y=0..20, wheels centered at (8,16) & (28,16))
// Signature details: tall raked adventure windscreen (x=24..30, y=0..6),
// exposed handlebar + grip (x=21..24, y=5..6) & mirror (x=21..23, y=3..4),
// sharp dual-LED adventure beak (x=27..35, y=7..10),
// stepped two-tier adventure seat (pillion y=8, lower rider seat x=12..19 y=9),
// dual rear piggyback reservoir shock (x=8..11, y=11..15 with bright '0'/'1' canister!),
// upswept exhaust muffler with '0'/'1' heat shield (x=3..12, y=13..15),
// angular ADV fairing & floorboard shelf (x=14..24, y=15..16).
private val ADV_CHASSIS_HEADLIGHT_ON: Array<String> = arrayOf(
    "........................44..........",
    "........................404.........",
    ".........................4014.......",
    ".....................444..4104......",
    "......................4...41014.....",
    ".....................44444.4114.....",
    ".......................444444444....",
    ".........................42111444...",
    "..4444444444............4212222444..",
    ".41143222234444444444...423322ggg44.",
    "..444333333432222223444442211223344.",
    "....44211111222222222111222222344...",
    ".....42222332222223322223332234.....",
    "...444334404332222222222232244444...",
    "..40143343043342222222223444222244..",
    "...44443441444433333333344.4314.....",
    "......4433344444444444444...434.....",
    ".............4444444444.....44......",
    "....................................",
    "....................................",
    "...................................."
)

private val ADV_CHASSIS_HEADLIGHT_OFF: Array<String> = Array(ADV_CHASSIS_HEADLIGHT_ON.size) { idx ->
    if (idx == 9) {
        ".41143222234444444444...42332200144."
    } else {
        ADV_CHASSIS_HEADLIGHT_ON[idx]
    }
}

// 36w x 26h Full-Scale Recognizable Buddy riding Honda ADV 160 (aligned at oy + (bobU - 9) * u)!
// Clear-Visor Adventure Helmet preserves Buddy's exact full-scale head, hair fringe peeking at brow,
// bright '1' face, iconic '40'/'44' eye + glint, nose profile & calm smile!
// Row 0 == y=-9; Row 9..16 == y=0..7 (upright collared jacket + arm gripping handlebar at x=22..24, y=5..6!);
// Row 17..18 == y=8..9 (hips squarely on lower stepped rider seat!); Row 24..25 == y=15..16 (boots on floorboard!).
private val ADV_RIDER_FRAME_A: Array<String> = arrayOf(
    "..............4444444...............",
    ".............432001244444...........",
    "............433222234401............",
    "............43344111114.............",
    "............43341114014.............",
    "............43411114414.............",
    "............4341111114..............",
    ".............441111314..............",
    "..............4444444...............",
    ".........433..44000044..............",
    "........4224.432200214..............",
    "............4322221114..............",
    "............43222422144.............",
    "............432224222244............",
    "............43222242222444..........",
    "............43322224444414..........",
    ".............44441444...............",
    ".............433222244..............",
    ".............4332222224.............",
    "..............4443222224............",
    "..................432224............",
    "...................43224............",
    "...................43224............",
    "...................43224............",
    "...................444444...........",
    "...................441444..........."
)

// Frame B: subtle 2-frame fluttering collar/scarf behind neck (rows 9..10)
private val ADV_RIDER_FRAME_B: Array<String> = Array(ADV_RIDER_FRAME_A.size) { idx ->
    when (idx) {
        9 -> "........4224..44000044.............."
        10 -> ".........433.432200214.............."
        else -> ADV_RIDER_FRAME_A[idx]
    }
}

fun DrawScope.drawHondaAdv160(
    centerX: Float,
    groundY: Float,
    u: Float,
    facingRight: Boolean,
    wheelSpinRad: Float,
    suspensionBobU: Float,
    withRider: Boolean,
    kickstandDown: Boolean,
    headlightOn: Boolean,
    animTimeSec: Float,
    palette: LcdPalette
) {
    if (u <= 0f) return
    val gridW = 36
    val gridH = 21
    val ox = (centerX - gridW * 0.5f * u).roundToInt().toFloat()
    val oy = (groundY - gridH * u).roundToInt().toFloat()
    val flipX = !facingRight
    val bobU = suspensionBobU.roundToInt()

    // 1. Ground contact shadow directly on groundY
    drawPx(ox, oy, 4, 20, 28, 1, u, palette.tone3.copy(alpha = 0.42f))
    drawBayerDitherRect(
        left = ox + 5 * u,
        top = oy + 20 * u,
        width = 26 * u,
        height = u,
        u = u,
        color = palette.tone4,
        level = 2,
        alpha = 0.25f
    )

    // 2. Bayer-dithered Headlight Cone (pure pixel aesthetic, zero smooth vector triangles!)
    if (headlightOn) {
        val beamLen = 24
        val lampRow = 9 + bobU
        val glowCoreAlpha = if (palette.isNight) 0.34f else 0.20f
        val glowOuterAlpha = if (palette.isNight) 0.16f else 0.10f
        for (step in 0 until beamLen step 2) {
            val spreadTop = (step * 0.16f).roundToInt()
            val spreadBot = (step * 0.44f).roundToInt().coerceAtMost(21 - lampRow)
            val sliceTop = (lampRow - spreadTop).coerceAtLeast(2)
            val sliceH = (lampRow + spreadBot - sliceTop).coerceAtLeast(2)
            val gx = if (facingRight) (34 + step) else (2 - step - 2)
            val fade = 1f - (step.toFloat() / beamLen)
            val level = if (step < beamLen / 2) 2 else 1
            drawBayerDitherRect(
                left = ox + gx * u,
                top = oy + sliceTop * u,
                width = 2 * u,
                height = sliceH * u,
                u = u,
                color = palette.lampGlow,
                level = level,
                alpha = (if (level == 2) glowCoreAlpha else glowOuterAlpha) * (0.4f + 0.6f * fade)
            )
        }
        // Soft headlight road reflection strip
        val poolX = if (facingRight) ox + 36 * u else ox - 20 * u
        drawBayerDitherRect(
            left = poolX,
            top = oy + 20 * u,
            width = 20 * u,
            height = u,
            u = u,
            color = palette.lampGlow,
            level = 2,
            alpha = if (palette.isNight) 0.26f else 0.12f
        )
    }

    // 3. Animated 4-frame 9x9 Block-Tread Pixel Wheels (tangent to groundY at y=20)
    val wheelFrame = ((floor(wheelSpinRad * 2f / PI.toFloat()).toInt()) % 4 + 4) % 4
    val wheelBmp = ADV_WHEEL_FRAMES[wheelFrame]
    val rearWheelX = if (facingRight) 4 else (gridW - 4 - 9)
    val frontWheelX = if (facingRight) 24 else (gridW - 24 - 9)
    drawToneBitmap(ox + rearWheelX * u, oy + 12 * u, wheelBmp, u, palette, flipX = flipX)
    drawToneBitmap(ox + frontWheelX * u, oy + 12 * u, wheelBmp, u, palette, flipX = flipX)

    // 4. Kickstand touching groundY cleanly when parked
    if (kickstandDown) {
        val k1 = if (facingRight) 16 else (gridW - 1 - 16)
        val k2 = if (facingRight) 15 else (gridW - 1 - 15)
        val k3 = if (facingRight) 14 else (gridW - 1 - 14)
        val footX = if (facingRight) 13 else (gridW - 2 - 13)
        drawPx(ox, oy, k1, 16 + bobU, 1, 2, u, palette.tone4)
        drawPx(ox, oy, k2, 18 + bobU, 1, 1, u, palette.tone4)
        drawPx(ox, oy, k3, 19, 1, 1, u, palette.tone4)
        drawPx(ox, oy, footX, 20, 2, 1, u, palette.tone4)
    }

    // 5. Sprung Honda ADV 160 Chassis (moves cleanly with bobU)
    val chassisBmp = if (headlightOn) ADV_CHASSIS_HEADLIGHT_ON else ADV_CHASSIS_HEADLIGHT_OFF
    drawToneBitmap(
        ox = ox,
        oy = oy + bobU * u,
        rows = chassisBmp,
        u = u,
        palette = palette,
        flipX = flipX
    )

    // 6. Optional Full-Scale Recognizable Buddy in Clear-Visor Adventure Helmet (locked to bobU!)
    if (withRider) {
        val riderBmp = if (sin(animTimeSec * 16f) > 0f) ADV_RIDER_FRAME_A else ADV_RIDER_FRAME_B
        drawToneBitmap(
            ox = ox,
            oy = oy + (bobU - 9) * u,
            rows = riderBmp,
            u = u,
            palette = palette,
            flipX = flipX
        )

        // Re-stamp front windscreen edge slightly over near hand for authentic depth
        val shieldX = if (facingRight) 25 else (gridW - 1 - 25)
        drawPx(ox, oy + bobU * u, shieldX, 2, 1, 2, u, palette.tone4)

        // 3-stage pixel exhaust puffs trailing behind upswept muffler tip
        for (pIdx in 0..2) {
            val cycle = (animTimeSec * 3.0f + pIdx * 0.33f) % 1f
            val puffDist = 1 + (cycle * 9f).roundToInt()
            val puffRise = (cycle * 3.2f).roundToInt()
            val puffSize = if (cycle < 0.45f) 1 else 2
            val gxRaw = 2 - puffDist
            val gx = if (facingRight) gxRaw else (gridW - gxRaw - puffSize)
            val gy = 13 + bobU - puffRise
            val pAlpha = ((1f - cycle) * 0.65f).coerceIn(0.08f, 0.65f)
            val pColor = if (pIdx % 2 == 0) palette.tone2 else palette.tone3
            drawPx(ox, oy, gx, gy, puffSize, puffSize, u, pColor.copy(alpha = pAlpha))
        }
    }
}

// =============================================================================
// 5. Autonomous Buddy Sprite (16w x 28h, 6-Frame Walk + Exact Contact Poses)
// =============================================================================

// 16w x 9h Sculpted Rounded Head (open eye, blink, yawn, helmet)
private val BUDDY_HEAD_OPEN: Array<String> = arrayOf(
    ".....444444.....",
    "....43221124....",
    "...4332222344...",
    "...4344111114...",
    "...4341114014...",
    "...4411114414...",
    "....41111114....",
    "....41111314....",
    ".....444444....."
)

private val BUDDY_HEAD_BLINK: Array<String> = arrayOf(
    ".....444444.....",
    "....43221124....",
    "...4332222344...",
    "...4344111114...",
    "...4341111114...",
    "...4411114414...",
    "....41111114....",
    "....41111314....",
    ".....444444....."
)

private val BUDDY_HEAD_YAWN: Array<String> = arrayOf(
    ".....444444.....",
    "....43221124....",
    "...4332222344...",
    "...4344111114...",
    "...4341114414...",
    "...4411111114...",
    "....41114344....",
    "....41114444....",
    ".....444444....."
)

private val BUDDY_HEAD_HELMET: Array<String> = arrayOf(
    "....4444444.....",
    "...432001244444.",
    "..433222234401..",
    "..43344111114...",
    "..43341114014...",
    "..43411114414...",
    "..4341111114....",
    "...441111314....",
    "....4444444....."
)

// 16w x 9h Torso (rows y=9..17)
private val BUDDY_TORSO_DAY: Array<String> = arrayOf(
    "....44000044....",
    "...432200214....",
    "...432222114....",
    "...432222114....",
    "...432222114....",
    "...432222214....",
    "...433222224....",
    "....44441444....",
    "....43322224...."
)

private val BUDDY_TORSO_PAJAMA: Array<String> = arrayOf(
    "....44000044....",
    "...430000004....",
    "...432222114....",
    "...430000004....",
    "...432222114....",
    "...430000004....",
    "...432222114....",
    "....44000044....",
    "....43222224...."
)

// 16w x 10h Standing Legs (rows y=18..27)
private val BUDDY_LEGS_STAND_DAY: Array<String> = arrayOf(
    "....43344224....",
    "....43344214....",
    "....43344214....",
    "....43344214....",
    "....43344214....",
    "....43344214....",
    "....43344224....",
    "....43344224....",
    "....444444444...",
    "....434.44144..."
)

private val BUDDY_LEGS_STAND_PAJAMA: Array<String> = arrayOf(
    "....43344224....",
    "....43044004....",
    "....43344214....",
    "....43044004....",
    "....43344214....",
    "....43044004....",
    "....43344224....",
    "....43044004....",
    "....442442244...",
    "....424.42124..."
)

// 8-Frame Fluid Anatomical Walk Cycle Legs (18w x 11h, drawn at ox - 1u, oy + 17u; row 0 = pelvis bridge y=17,
// row 10 = floor y=27) — unbroken thigh, knee, shin, and shoe pixels on every frame with zero waist gap!
private val BUDDY_WALK_LEGS_8F: Array<Array<String>> = arrayOf(
    // F0: Right heel strike forward (+4u), left toe-off behind (-4u), yBob = 0
    arrayOf(
        ".....43344224.....",
        ".....43344214.....",
        "....4334..4214....",
        "....4334..4214....",
        "...4334....4214...",
        "...4334....4214...",
        "..4334......4224..",
        "..4334......4224..",
        "..4444......4444..",
        "..4344......44144.",
        "...444......4444.."
    ),
    // F1: Right down / weight-accept (+2u flat), left foot lifting (-3u, 1u clear), yBob = -1 (down +1 grid row)
    arrayOf(
        ".....43344224.....",
        ".....43344214.....",
        "....4334.4214.....",
        "....4334..4214....",
        "...4334...4214....",
        "...4334...4214....",
        "..4334....4224....",
        "..4444....4224....",
        "..4334....4224....",
        "..444.....44444...",
        "..........44144..."
    ),
    // F2: Right midstance (0u straight), left knee passing high (0..+1u, 2u clear), yBob = 0
    arrayOf(
        ".....43344224.....",
        "......4334224.....",
        ".......4214334....",
        ".......42144334...",
        ".......4214.4334..",
        ".......42144334...",
        ".......42244334...",
        ".......42244444...",
        ".......4224.434...",
        ".......44444......",
        ".......44144......"
    ),
    // F3: Right push-off (-2u), left shin extending forward (+3u, 1u clear), yBob = +1 (up -1 grid row)
    arrayOf(
        ".....42244334.....",
        ".....42144334.....",
        ".....4214.4334....",
        "....4214..4334....",
        "....4214...4334...",
        "....4224...4334...",
        "...4224.....4334..",
        "...4224.....4334..",
        "...4444.....44444.",
        "...4414.....43344.",
        "....444..........."
    ),
    // F4: Left heel strike forward (+4u, depth-shaded tone3), right toe-off behind (-4u), yBob = 0
    arrayOf(
        ".....42244334.....",
        ".....42144334.....",
        "....4214..4334....",
        "....4214..4334....",
        "...4214....4334...",
        "...4214....4334...",
        "..4224......4334..",
        "..4224......4334..",
        "..4444......4444..",
        "..4414......43344.",
        "...444......4444.."
    ),
    // F5: Left down / weight-accept (+2u flat), right foot lifting (-3u, 1u clear), yBob = -1 (down +1 grid row)
    arrayOf(
        ".....42244334.....",
        ".....42144334.....",
        "....4214.4334.....",
        "....4214..4334....",
        "...4214...4334....",
        "...4214...4334....",
        "..4224....4334....",
        "..4444....4334....",
        "..4414....4334....",
        "..444.....44444...",
        "..........43344..."
    ),
    // F6: Left midstance (0u straight), right knee passing high (0..+1u, 2u clear), yBob = 0
    arrayOf(
        ".....42244334.....",
        "......4224334.....",
        ".......4334214....",
        ".......43344214...",
        ".......4334.4214..",
        ".......43344214...",
        ".......43344224...",
        ".......43344444...",
        ".......4334.4414..",
        ".......44444......",
        ".......43344......"
    ),
    // F7: Left push-off (-2u), right shin extending forward (+3u, 1u clear), yBob = +1 (up -1 grid row)
    arrayOf(
        ".....43344224.....",
        ".....43344214.....",
        ".....4334.4214....",
        "....4334..4214....",
        "....4334...4214...",
        "....4334...4214...",
        "...4334.....4224..",
        "...4334.....4224..",
        "...4444.....44444.",
        "...4334.....44144.",
        "....444..........."
    )
)

// Vertical body bob in downward grid pixels (0 = neutral, +1 = -1u dip, -1 = +1u peak)
private val WALK_BOB_8F = intArrayOf(0, 1, 0, -1, 0, 1, 0, -1)
private val WALK_FAR_ARM_DX_8F = intArrayOf(3, 3, 1, -1, -3, -3, -1, 1)
private val WALK_NEAR_ARM_DX_8F = intArrayOf(-3, -3, -1, 1, 3, 3, 1, -1)

// Retained for 6-frame Clock Mechanic walk bob
private val WALK_BOB_6F = intArrayOf(0, 1, 0, -1, 0, 1)

// Seated Lower Body (16w x 12h drawn at ox, oy + 16u -> hip underside at y=19 == floorY - 9u!)
// Back at x=4..5 (footX - 3.5u), pelvis center at x=8 (footX), knees at y=16 (12u <= 12.5u desk),
// shins down to feet flat on y=27 (0u)!
private val BUDDY_LEGS_SEATED_CHAIR: Array<String> = arrayOf(
    "....432222224...", // y=16 (12u above floor: top of thigh strictly below 12.5u desk underside!)
    "....4322211224..", // y=17 (11u)
    "....4444442124..", // y=18 (10u -> bottom edge at y=19 == exact 9u chair seat top!)
    "..........4214..", // y=19 (9u)
    "..........4214..", // y=20
    "..........4214..", // y=21
    "..........4224..", // y=22
    "..........4224..", // y=23
    "..........4224..", // y=24
    "..........4224..", // y=25
    "..........44444.", // y=26
    "..........44144."  // y=27 (feet resting flush on floorY!)
)

// Relaxed Couch Lower Body (hip underside at y=20 == floorY - 8u couch seat top!)
private val BUDDY_LEGS_SEATED_COUCH: Array<String> = arrayOf(
    "................", // y=16
    "...4322222224...", // y=17 (11u)
    "...43222112224..", // y=18 (10u)
    "...44444442124..", // y=19 (9u -> bottom edge at y=20 == exact 8u couch seat top!)
    "..........4214..", // y=20
    "..........4214..", // y=21
    "..........4224..", // y=22
    "..........4224..", // y=23
    "..........4224..", // y=24
    "..........4224..", // y=25
    "..........44444.", // y=26
    "..........44144."  // y=27
)

// Seated Pajama Lower Body (16w x 12h, hip flush at 9u with cozy pajama stripes & slippers)
private val BUDDY_LEGS_SEATED_PAJAMA: Array<String> = arrayOf(
    "....430000004...",
    "....4322211224..",
    "....4444440004..",
    "..........4214..",
    "..........4004..",
    "..........4214..",
    "..........4004..",
    "..........4224..",
    "..........4004..",
    "..........4224..",
    "..........44244.",
    "..........42124."
)

// Detailed 8x6 Watering Can bitmap (facing RIGHT; spout tip at col 7, row 1!)
private val WATERING_CAN_8X6: Array<String> = arrayOf(
    "......44",
    ".444..40",
    "4144444.",
    "4.40124.",
    ".442234.",
    "..44444."
)

// Cute 5x4 Pixel Coffee Mug (with side handle)
private val COFFEE_MUG_5X4: Array<String> = arrayOf(
    "4004.",
    "40144",
    "4224.",
    "4444."
)

// Open Pixel Book (5x5)
private val OPEN_BOOK_5X5: Array<String> = arrayOf(
    "40404",
    "40404",
    "43434",
    "40404",
    "44444"
)

fun DrawScope.drawBuddySprite(
    footX: Float,
    floorY: Float,
    u: Float,
    state: BuddyRenderState,
    palette: LcdPalette
) {
    if (u <= 0f) return
    val act = state.activity
    // Sleeping / snoozed / climbing-into-bed buddy is drawn integrated with the bed via drawSleepingBuddyInBed;
    // riding buddy is drawn integrated on the scooter via drawHondaAdv160(withRider = true).
    if (act == BuddyActivity.SLEEPING_IN_BED ||
        act == BuddyActivity.SNOOZED_UNDER_BLANKET ||
        act == BuddyActivity.CLIMBING_INTO_BED ||
        act == BuddyActivity.RIDING_ADV160_TO_WORK ||
        act == BuddyActivity.RIDING_ADV160_HOME
    ) {
        return
    }

    val gridW = 16
    val gridH = 28
    val ox = (footX - gridW * 0.5f * u).roundToInt().toFloat()
    val oy = (floorY - gridH * u).roundToInt().toFloat()
    val flipX = !state.facingRight

    fun px(gx: Int, gy: Int, gw: Int, gh: Int, color: Color) {
        val drawX = if (flipX) gridW - gx - gw else gx
        drawPx(ox, oy, drawX, gy, gw, gh, u, color)
    }

    val isBreakSeat = !state.isMoving && (
        act == BuddyActivity.BREAK_EATING_LUNCH ||
            act == BuddyActivity.BREAK_READING ||
            (act == BuddyActivity.SIPPING_COFFEE && state.phase == DailyPhase.SCHEDULED_BREAK)
        )
    val isDeskSeat = !state.isMoving && act == BuddyActivity.TYPING_AT_DESK
    val isBedWakeSeat = !state.isMoving && act == BuddyActivity.WAKING_UP_STRETCH
    val isCouchSeat = !state.isMoving && (
        act == BuddyActivity.READING_ON_COUCH ||
            act == BuddyActivity.WATCHING_TV_GAMING ||
            act == BuddyActivity.EATING_DINNER
        )
    val isSeated = isDeskSeat || isBreakSeat || isBedWakeSeat || isCouchSeat

    val walkFrame = if (state.isMoving) {
        ((floor(state.walkCyclePhase * 8f).toInt() % 8) + 8) % 8
    } else {
        0
    }

    val breatheY = when {
        state.isMoving -> WALK_BOB_8F[walkFrame]
        isCouchSeat -> 2 // 1u lower seat (8u) + cozy lean
        isSeated -> 1    // ergonomic seated height (hip flush on 9u)
        else -> if (sin(state.animTimeSec * 2.2f) > 0.72f) -1 else 0
    }

    val torsoShiftX = when {
        isCouchSeat -> -1 // relaxed lean against couch backrest
        isDeskSeat || isBreakSeat -> 0
        else -> 0
    }

    // Resolve bitmaps & anchored coordinates up front so we can stamp a seamless unified 1u soft
    // background-fade halo around the entire character silhouette with zero stark white sticker rim!
    val legsOx: Float
    val legsOy: Float
    val legsBmp: Array<String>
    when {
        state.isMoving -> {
            legsOx = ox - u
            legsOy = oy + 17 * u
            legsBmp = BUDDY_WALK_LEGS_8F[walkFrame]
        }
        isCouchSeat -> {
            legsOx = ox
            legsOy = oy + 16 * u
            legsBmp = BUDDY_LEGS_SEATED_COUCH
        }
        isSeated -> {
            legsOx = ox
            legsOy = oy + 16 * u
            legsBmp = if (state.wearingPajamas) BUDDY_LEGS_SEATED_PAJAMA else BUDDY_LEGS_SEATED_CHAIR
        }
        else -> {
            legsOx = ox
            legsOy = oy + 18 * u
            legsBmp = if (state.wearingPajamas) BUDDY_LEGS_STAND_PAJAMA else BUDDY_LEGS_STAND_DAY
        }
    }

    val torsoBmp = if (state.wearingPajamas) BUDDY_TORSO_PAJAMA else BUDDY_TORSO_DAY
    val torsoY = if (isSeated) (8 + breatheY) else (9 + breatheY)
    val torsoOx = ox + (if (flipX) -torsoShiftX else torsoShiftX) * u
    val torsoOy = oy + torsoY * u

    val isBlinking = (state.animTimeSec % 4.2f) > 4.02f
    val headBmp = when {
        state.wearingHelmet -> BUDDY_HEAD_HELMET
        act == BuddyActivity.WAKING_UP_STRETCH || act == BuddyActivity.STRETCHING_AT_WORK -> BUDDY_HEAD_YAWN
        isBlinking -> BUDDY_HEAD_BLINK
        else -> BUDDY_HEAD_OPEN
    }
    val headY = torsoY - 9
    val headOy = oy + headY * u

    // Soft translucent room-wall veil: 100% invisible on empty wall, gently fades ONLY touched furniture pixels!
    val haloColor = palette.wallTint.copy(alpha = 0.64f)
    fun pxHalo(gx: Int, gy: Int, gw: Int, gh: Int) {
        px(gx - 1, gy, gw + 2, gh, haloColor)
        px(gx, gy - 1, gw, gh + 2, haloColor)
    }

    // --- 0. SOFT BACKGROUND-FADE 1u SILHOUETTE HALO ---
    if (state.isMoving) {
        val farArmDx = WALK_FAR_ARM_DX_8F[walkFrame]
        pxHalo(6 + farArmDx, 10 + breatheY, 2, 5)
    } else if (!isSeated &&
        act != BuddyActivity.STRETCHING_AT_WORK &&
        act != BuddyActivity.CHANGING_CLOTHES &&
        act != BuddyActivity.MOUNTING_ADV160_HOME &&
        act != BuddyActivity.MOUNTING_ADV160_OFFICE
    ) {
        pxHalo(3, 10 + breatheY, 2, 6)
    }
    drawToneBitmapHaloOnly(legsOx, legsOy, legsBmp, u, flipX = flipX, haloColor = haloColor)
    drawToneBitmapHaloOnly(torsoOx, torsoOy, torsoBmp, u, flipX = flipX, haloColor = haloColor)
    drawToneBitmapHaloOnly(torsoOx, headOy, headBmp, u, flipX = flipX, haloColor = haloColor)

    // --- 0b. CRISP GROUNDED CONTACT SHADOW ELLIPSE/STRIP BENEATH FEET ---
    val contactShadow = if (palette.isNight) {
        palette.tone0.copy(alpha = 0.55f)
    } else {
        palette.tone4.copy(alpha = 0.24f)
    }
    val softEdgeShadow = contactShadow.copy(alpha = contactShadow.alpha * 0.65f)
    when {
        isSeated -> {
            px(9, 27, 6, 1, contactShadow)
            px(10, 28, 4, 1, softEdgeShadow)
        }
        state.isMoving -> {
            // Stepped pixel ellipse spanning stride beneath walking feet
            px(1, 27, 14, 1, contactShadow)
            px(3, 28, 10, 1, softEdgeShadow)
        }
        else -> {
            // Crisp grounded pixel contact ellipse beneath standing boots
            px(2, 27, 12, 1, contactShadow)
            px(4, 28, 8, 1, softEdgeShadow)
        }
    }

    // --- 1. FAR ARM (behind torso, shaded tone3) ---
    if (state.isMoving) {
        // Smooth 8-frame contralateral opposing arm swing (opposite of near leg!)
        val farArmDx = WALK_FAR_ARM_DX_8F[walkFrame]
        px(6 + farArmDx, 10 + breatheY, 2, 5, palette.tone4)
        px(7 + farArmDx, 11 + breatheY, 1, 3, palette.tone3)
    } else if (!isSeated &&
        act != BuddyActivity.STRETCHING_AT_WORK &&
        act != BuddyActivity.CHANGING_CLOTHES &&
        act != BuddyActivity.MOUNTING_ADV160_HOME &&
        act != BuddyActivity.MOUNTING_ADV160_OFFICE
    ) {
        px(3, 10 + breatheY, 2, 6, palette.tone4)
        px(3, 11 + breatheY, 1, 4, palette.tone3)
    }

    // --- 2. LEGS & FEET ---
    drawToneBitmap(
        ox = legsOx,
        oy = legsOy,
        rows = legsBmp,
        u = u,
        palette = palette,
        flipX = flipX
    )

    // --- 3. TORSO ---
    drawToneBitmap(
        ox = torsoOx,
        oy = torsoOy,
        rows = torsoBmp,
        u = u,
        palette = palette,
        flipX = flipX
    )

    // --- 4. HEAD (Blinking eyes, yawn, or clear-visor adventure helmet) ---
    drawToneBitmap(
        ox = torsoOx,
        oy = headOy,
        rows = headBmp,
        u = u,
        palette = palette,
        flipX = flipX
    )

    // --- 5. NEAR ARM & ACTIVITY-SPECIFIC PROPS (exact furniture-contact alignment!) ---
    val sleeveTone = if (state.wearingPajamas) palette.tone0 else palette.tone2
    when {
        state.isMoving -> {
            // Smooth 8-frame contralateral near arm swing (opposing right/left stride!)
            val nearArmDx = WALK_NEAR_ARM_DX_8F[walkFrame]
            if (state.holdingCoffee) {
                // Steady arm holding steaming coffee mug while walking
                px(7, 11 + breatheY, 4, 2, palette.tone4)
                px(8, 11 + breatheY, 2, 1, sleeveTone)
                drawMugWithSteam(ox, oy, gridW, 11, 9 + breatheY, u, flipX, state.animTimeSec, palette, haloColor)
            } else {
                px(7 + nearArmDx, 10 + breatheY, 2, 6, palette.tone4)
                px(7 + nearArmDx, 11 + breatheY, 1, 4, sleeveTone)
                px(7 + nearArmDx, 15 + breatheY, 2, 1, palette.tone1)
            }
        }

        isDeskSeat -> {
            // TYPING_AT_DESK: Forearms rest flush ON desktop (floorY - 14u -> gy = 14)
            // Reaching directly to keyboard at footX + 7u..11u (gx = 15..19)!
            val tapPhase = ((state.animTimeSec * 12f).toInt() and 1) == 0
            val fingerA = if (tapPhase) 13 else 14
            val fingerB = if (tapPhase) 14 else 13
            // Upper arm + elbow + forearm extending forward onto desktop
            px(7, 10 + breatheY, 2, 4, palette.tone4)
            px(7, 11 + breatheY, 1, 3, sleeveTone)
            px(8, 13, 8, 2, palette.tone4)
            px(9, 13, 6, 1, sleeveTone)
            // Alternating typing hands right on keyboard (gx=15..18, gy=13..14 == 14u!)
            px(15, fingerA, 2, 1, palette.tone1)
            px(17, fingerB, 2, 1, palette.tone4)
            px(17, fingerB, 1, 1, palette.tone0)
        }

        act == BuddyActivity.BREAK_EATING_LUNCH -> {
            // Seated on break chair (facing left -> flipped), lifting fork from tabletop (14u) to mouth (21u)
            val liftPhase = sin(state.animTimeSec * 3.2f).coerceIn(0f, 1f)
            val liftU = (liftPhase * 5f).roundToInt()
            val handY = 14 - liftU
            px(7, 11, 2, 4, palette.tone4)
            px(8, handY, 6, 2, palette.tone4)
            px(9, handY, 4, 1, sleeveTone)
            // Fork & bite
            px(13, handY, 3, 1, palette.tone3)
            px(15, handY - 1, 1, 2, palette.tone4)
        }

        act == BuddyActivity.EATING_DINNER -> {
            // Seated comfortably on living sofa facing coffee table, lifting fork from steaming dinner plate to mouth
            val liftPhase = sin(state.animTimeSec * 2.9f).coerceIn(0f, 1f)
            val liftU = (liftPhase * 5f).roundToInt()
            val handY = 14 - liftU
            px(7 + torsoShiftX, 11 + breatheY, 2, 4, palette.tone4)
            px(8 + torsoShiftX, handY, 6, 2, palette.tone4)
            px(9 + torsoShiftX, handY, 4, 1, sleeveTone)
            // Pixel fork & warm dinner bite
            px(13 + torsoShiftX, handY, 3, 1, palette.tone3)
            px(15 + torsoShiftX, handY - 1, 1, 2, palette.tone4)
        }

        act == BuddyActivity.BREAK_READING || act == BuddyActivity.READING_ON_COUCH -> {
            // Holding detailed open pixel book at comfortable reading height (13u..17u)
            val bookY = if (isCouchSeat) 12 else 11
            px(7 + torsoShiftX, 11 + breatheY, 2, 4, palette.tone4)
            px(8 + torsoShiftX, bookY + 2, 5, 2, palette.tone4)
            px(9 + torsoShiftX, bookY + 2, 3, 1, sleeveTone)
            val bookGx = 12 + torsoShiftX
            val drawBookX = if (flipX) gridW - bookGx - 5 else bookGx
            drawToneBitmapWithHalo(
                ox = ox + drawBookX * u,
                oy = oy + bookY * u,
                rows = OPEN_BOOK_5X5,
                u = u,
                palette = palette,
                flipX = flipX,
                haloColor = haloColor
            )
            // Subtle page shimmer
            if ((state.animTimeSec * 1.4f).toInt() % 3 == 0) {
                px(bookGx + 1, bookY + 1, 1, 1, palette.tone2)
            }
        }

        act == BuddyActivity.WATCHING_TV_GAMING -> {
            // Seated on couch facing TV (right), holding 2-frame pixel game controller!
            val thumb = if (((state.animTimeSec * 9f).toInt() and 1) == 0) 0 else -1
            px(7 + torsoShiftX, 11 + breatheY, 2, 4, palette.tone4)
            px(8 + torsoShiftX, 14, 5, 2, palette.tone4)
            px(9 + torsoShiftX, 14, 3, 1, sleeveTone)
            // Gamepad shell + d-pad + animated action button press
            px(12, 13 + thumb, 5, 3, palette.tone4)
            px(13, 14 + thumb, 1, 1, palette.tone0)
            px(15, 14 + thumb, 1, 1, if (thumb == 0) palette.lampGlow else palette.tone1)
        }

        act == BuddyActivity.WAKING_UP_STRETCH || act == BuddyActivity.STRETCHING_AT_WORK -> {
            // Joyful overhead stretch (16w x 31h when standing, seated on bed mattress edge when waking!)
            val reach = if (sin(state.animTimeSec * 3.6f) > 0f) -1 else 0
            val armTop = headY - 3 + reach
            // Both arms raised high overhead
            px(3, armTop, 2, 11, palette.tone4)
            px(3, armTop + 1, 1, 8, sleeveTone)
            px(3, armTop, 2, 1, palette.tone1)
            px(11, armTop, 2, 11, palette.tone4)
            px(12, armTop + 1, 1, 8, sleeveTone)
            px(11, armTop, 2, 1, palette.tone1)
            // Alternating tone0 / tone2 morning/stretch sparkle pixels
            val sp = if (((state.animTimeSec * 5f).toInt() and 1) == 0) 0 else 1
            px(1, armTop - 1 - sp, 1, 1, palette.tone0)
            px(14, armTop - sp, 1, 1, palette.tone2)
            px(8, armTop - 2 + sp, 1, 1, palette.tone4)
        }

        act == BuddyActivity.BREWING_COFFEE -> {
            // Standing facing espresso machine — NO mug in hand (mug sits under espresso spout!)
            val press = if (sin(state.animTimeSec * 3.5f) > 0.5f) -1 else 0
            px(7, 10 + breatheY, 2, 4, palette.tone4)
            px(8, 12 + breatheY + press, 5, 2, palette.tone4)
            px(9, 12 + breatheY + press, 3, 1, sleeveTone)
            px(13, 12 + breatheY + press, 1, 1, palette.tone1)
        }

        act == BuddyActivity.SIPPING_COFFEE -> {
            // Standing OR seated on break chair, lifting steaming mug smoothly to mouth (~22u)
            val sipWave = sin(state.animTimeSec * 2.1f).coerceIn(0f, 1f)
            val liftU = (sipWave * 5f).roundToInt()
            val baseHandY = if (isBreakSeat) 13 else 12
            val handY = baseHandY - liftU
            px(7, 10 + breatheY, 2, 4, palette.tone4)
            px(8, handY, 5, 2, palette.tone4)
            px(9, handY, 3, 1, sleeveTone)
            drawMugWithSteam(ox, oy, gridW, 12, handY - 2, u, flipX, state.animTimeSec, palette, haloColor)
        }

        act == BuddyActivity.COOKING_DINNER -> {
            // Standing facing left toward stove, holding spatula stirring pan at 15u..16u (gy=12..13)
            val stir = if (sin(state.animTimeSec * 7.5f) > 0f) -1 else 0
            px(7, 10 + breatheY, 2, 4, palette.tone4)
            px(8, 12 + breatheY, 6, 2, palette.tone4)
            px(9, 12 + breatheY, 4, 1, sleeveTone)
            // Pixel spatula handle & blade
            px(14, 12 + breatheY + stir, 3, 1, palette.tone4)
            px(16, 11 + breatheY + stir, 2, 2, palette.tone3)
            px(17, 11 + breatheY + stir, 1, 1, palette.tone0)
        }

        act == BuddyActivity.WATERING_PLANT -> {
            // Standing at footX facing right: detailed 8x6 watering can spout tip lands at
            // exact (footX + 8.5u, floorY - 16.5u) -> gx = 16..17, gy = 11..12!
            px(7, 10 + breatheY, 2, 4, palette.tone4)
            px(8, 12 + breatheY, 4, 2, palette.tone4)
            px(9, 12 + breatheY, 2, 1, sleeveTone)
            val canGx = 10
            val canGy = 10
            val drawCanX = if (flipX) gridW - canGx - 8 else canGx
            drawToneBitmapWithHalo(
                ox = ox + drawCanX * u,
                oy = oy + canGy * u,
                rows = WATERING_CAN_8X6,
                u = u,
                palette = palette,
                flipX = flipX,
                haloColor = haloColor
            )

            // Animated water droplets falling straight from spout tip (gx=17, gy=11) onto plant canopy (gy=14..21)!
            for (d in 0..3) {
                val dropP = (state.animTimeSec * 4.2f + d * 0.25f) % 1f
                val dGx = 17 + (dropP * 1.4f).roundToInt() + (if (d % 2 == 0) 0 else -1)
                val dGy = 12 + (dropP * 8.5f).roundToInt()
                val dropCol = if (d % 2 == 0) palette.tone4 else palette.tone3
                px(dGx, dGy, 1, 1, dropCol)
                if (dropP < 0.7f) {
                    px(dGx, dGy - 1, 1, 1, palette.tone1)
                }
            }
        }

        act == BuddyActivity.HANGING_KEYS -> {
            // Arm raises cleanly to exact (footX + 5.6u, floorY - 22u) -> (gx = 13..14, gy = 6)
            // Key fob transfers from hand onto wall hook at activityProgress >= 0.5f!
            val liftFrac = sin(state.activityProgress.coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)
            val handGx = 11 + (liftFrac * 2.5f).roundToInt() // reaches gx = 13..14 (footX + 5.6u!)
            val handGy = 12 - (liftFrac * 6.0f).roundToInt() // reaches gy = 6 (floorY - 22u!)
            // Angled raised arm segments
            px(7, 10 + breatheY, 2, 3, palette.tone4)
            px(9, (10 + handGy) / 2, 2, 3, palette.tone4)
            px(9, (10 + handGy) / 2, 1, 2, sleeveTone)
            px(handGx - 2, handGy, 3, 2, palette.tone4)
            px(handGx, handGy, 1, 2, palette.tone1)

            // Glinting ADV 160 smart key fob held in hand until transfer at 0.5f
            if (state.activityProgress < 0.5f) {
                px(handGx + 1, handGy, 2, 3, palette.tone4)
                px(handGx + 1, handGy + 1, 1, 1, palette.tone0)
                if (((state.animTimeSec * 10f).toInt() and 1) == 0) {
                    px(handGx + 2, handGy - 1, 1, 1, palette.lampGlow)
                }
            }
        }

        act == BuddyActivity.TURNING_OFF_LAMP -> {
            // Standing at BED_X facing left toward nightstand lamp: arm reaches cleanly to switch/pull-cord
            val reachArc = sin(state.activityProgress.coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)
            val reachDx = (reachArc * 5f).roundToInt()
            val handY = 12 + breatheY - (reachArc * 1.5f).roundToInt()
            px(7, 10 + breatheY, 2, 4, palette.tone4)
            px(8, handY, 3 + reachDx, 2, palette.tone4)
            px(9, handY, (1 + reachDx).coerceAtLeast(1), 1, sleeveTone)
            px(10 + reachDx, handY, 2, 2, palette.tone1)
            // Crisp click sparkle right as the bedside lamp toggles OFF (~0.50..0.64)
            if (state.activityProgress in 0.48f..0.64f) {
                px(12 + reachDx, handY - 1, 1, 1, palette.lampGlow)
                px(11 + reachDx, handY + 2, 1, 1, palette.tone4)
            }
        }

        act == BuddyActivity.MOUNTING_ADV160_HOME || act == BuddyActivity.MOUNTING_ADV160_OFFICE -> {
            // Putting on / buckling clear-visor adventure helmet before mounting the ADV 160!
            val fitPhase = (state.activityProgress / 0.45f).coerceIn(0f, 1f)
            val liftU = (sin(fitPhase * PI.toFloat()) * 6f).roundToInt()
            val handY = (11 - liftU).coerceIn(4, 12)
            // Both hands raising to lower & adjust clear-visor helmet onto head
            px(3, handY, 2, 11 - handY + 3, palette.tone4)
            px(3, handY + 1, 1, (10 - handY).coerceAtLeast(1), palette.tone3)
            px(3, handY, 2, 1, palette.tone1)
            px(11, handY, 2, 11 - handY + 3, palette.tone4)
            px(11, handY + 1, 1, (10 - handY).coerceAtLeast(1), sleeveTone)
            px(11, handY, 2, 1, palette.tone1)
        }

        act == BuddyActivity.PARKING_ADV160 || act == BuddyActivity.ARRIVING_OFFICE_PARK -> {
            // Dismounted beside parked ADV 160, relaxing arm / tucking clear-visor helmet under arm
            px(7, 10 + breatheY, 2, 5, palette.tone4)
            px(7, 11 + breatheY, 1, 3, sleeveTone)
            px(8, 14 + breatheY, 3, 2, palette.tone4)
            px(9, 14 + breatheY, 1, 1, palette.tone1)
            if (!state.wearingHelmet) {
                // Helmet tucked neatly under arm after taking it off
                px(10, 12 + breatheY, 4, 4, palette.tone4)
                px(11, 13 + breatheY, 2, 2, palette.tone2)
                px(12, 13 + breatheY, 1, 1, palette.tone0)
            }
        }

        act == BuddyActivity.CHANGING_CLOTHES -> {
            // 4-frame swirling multi-tone pixel puff cloud + sparkles around torso!
            val puffFrame = ((state.animTimeSec * 8f).toInt() % 4 + 4) % 4
            val offsets = arrayOf(
                intArrayOf(1, 10, 12, 12, 5, 16),
                intArrayOf(2, 8, 13, 14, 3, 15),
                intArrayOf(4, 9, 11, 16, 1, 12),
                intArrayOf(1, 13, 12, 9, 7, 16)
            )[puffFrame]
            for (k in 0..2) {
                val cx = offsets[k * 2]
                val cy = offsets[k * 2 + 1]
                px(cx, cy, 4, 3, palette.tone4)
                px(cx + 1, cy + 1, 2, 1, if (k % 2 == 0) palette.tone0 else palette.tone1)
                px(cx, cy + 2, 3, 1, palette.tone2)
            }
            // Sparkle stars
            val spX = if (puffFrame % 2 == 0) 0 else 15
            px(spX, 8 + puffFrame, 1, 1, palette.tone0)
            px(15 - spX, 16 - puffFrame, 1, 1, palette.tone4)
        }

        act == BuddyActivity.BRUSHING_TEETH ||
            (act == BuddyActivity.MORNING_WASH_PREP && state.activityProgress < 0.50f) -> {
            // Standing facing mirror: reciprocating pixel toothbrush at mouth (22u -> gy = 6) + foam bubbles!
            val scrub = if (((state.animTimeSec * 14f).toInt() and 1) == 0) 0 else 1
            px(7, 10 + breatheY, 2, 3, palette.tone4)
            px(9, 7 + breatheY, 2, 4, palette.tone4)
            px(9, 8 + breatheY, 1, 2, sleeveTone)
            // Toothbrush handle & white bristles at mouth (gy=6)
            px(8 + scrub, 6 + breatheY, 4, 1, palette.tone4)
            px(8 + scrub, 6 + breatheY, 1, 1, palette.tone0)
            // Rising pixel foam bubbles
            val bRise = ((state.animTimeSec * 3.5f).toInt() % 4)
            px(12, 6 + breatheY - bRise, 1, 1, palette.tone0)
            px(11 + (bRise and 1), 7 + breatheY - ((bRise + 2) % 4), 1, 1, palette.tone2)
        }

        act == BuddyActivity.MORNING_WASH_PREP && state.activityProgress < 0.86f -> {
            // Making breakfast at the kitchen stove: stirring skillet with pixel spatula (15u..16u)
            val stir = if (sin(state.animTimeSec * 7.5f) > 0f) -1 else 0
            px(7, 10 + breatheY, 2, 4, palette.tone4)
            px(8, 12 + breatheY, 6, 2, palette.tone4)
            px(9, 12 + breatheY, 4, 1, sleeveTone)
            px(14, 12 + breatheY + stir, 3, 1, palette.tone4)
            px(16, 11 + breatheY + stir, 2, 2, palette.tone3)
            px(17, 11 + breatheY + stir, 1, 1, palette.tone0)
        }

        act == BuddyActivity.MORNING_WASH_PREP -> {
            // Grabbing ADV 160 keys from wall hook rack at exact 22u (gy = 6) before commute!
            val grabPhase = ((state.activityProgress - 0.86f) / 0.14f).coerceIn(0f, 1f)
            val liftFrac = sin(grabPhase * PI.toFloat()).coerceIn(0f, 1f)
            val handGx = 11 + (liftFrac * 2.5f).roundToInt()
            val handGy = 12 - (liftFrac * 6.0f).roundToInt()
            px(7, 10 + breatheY, 2, 3, palette.tone4)
            px(9, (10 + handGy) / 2, 2, 3, palette.tone4)
            px(9, (10 + handGy) / 2, 1, 2, sleeveTone)
            px(handGx - 2, handGy, 3, 2, palette.tone4)
            px(handGx, handGy, 1, 2, palette.tone1)
            if (grabPhase >= 0.5f) {
                px(handGx + 1, handGy, 2, 3, palette.tone4)
                px(handGx + 1, handGy + 1, 1, 1, palette.tone0)
            }
        }

        act == BuddyActivity.PACKING_UP_WORK -> {
            // Gentle arm motion tidying work gear
            val reach = if (sin(state.animTimeSec * 4.2f) > 0f) 1 else 0
            px(7, 10 + breatheY, 2, 4, palette.tone4)
            px(8, 12 + breatheY + reach, 4, 2, palette.tone4)
            px(9, 12 + breatheY + reach, 2, 1, sleeveTone)
        }

        act == BuddyActivity.LEAVING_HOME_TO_BIKE ||
            act == BuddyActivity.ENTERING_OFFICE_DOOR ||
            act == BuddyActivity.LEAVING_OFFICE_TO_BIKE ||
            act == BuddyActivity.ENTERING_HOME_DOOR ||
            act == BuddyActivity.WALKING_TO_DESK ||
            act == BuddyActivity.WALKING_TO_COFFEE ||
            act == BuddyActivity.GETTING_INTO_BED -> {
            // Stationary arrival/departure beat at doorway or waypoint
            px(7, 10 + breatheY, 2, 6, palette.tone4)
            px(7, 11 + breatheY, 1, 4, sleeveTone)
            px(7, 15 + breatheY, 2, 1, palette.tone1)
            if (state.holdingCoffee) {
                drawMugWithSteam(ox, oy, gridW, 10, 12 + breatheY, u, flipX, state.animTimeSec, palette, haloColor)
            }
        }

        else -> {
            // Natural relaxed standing idle arm
            px(7, 10 + breatheY, 2, 6, palette.tone4)
            px(7, 11 + breatheY, 1, 4, sleeveTone)
            px(7, 15 + breatheY, 2, 1, palette.tone1)
            if (state.holdingCoffee) {
                drawMugWithSteam(ox, oy, gridW, 10, 12 + breatheY, u, flipX, state.animTimeSec, palette, haloColor)
            }
        }
    }
}

private fun DrawScope.drawMugWithSteam(
    ox: Float,
    oy: Float,
    gridW: Int,
    gx: Int,
    gy: Int,
    u: Float,
    flipX: Boolean,
    animTimeSec: Float,
    palette: LcdPalette,
    haloColor: Color = palette.wallTint.copy(alpha = 0.64f)
) {
    val drawX = if (flipX) gridW - gx - 5 else gx
    drawToneBitmapWithHalo(
        ox = ox + drawX * u,
        oy = oy + gy * u,
        rows = COFFEE_MUG_5X4,
        u = u,
        palette = palette,
        flipX = flipX,
        haloColor = haloColor
    )
    // 3-frame staggered rising pixel steam wisps
    val sFrame = ((animTimeSec * 4.5f).toInt() % 3 + 3) % 3
    val steamCol1 = if (palette.isNight) palette.tone3 else palette.tone2
    val steamCol2 = if (palette.isNight) palette.tone4 else palette.tone3
    val sx1 = if (flipX) gridW - (gx + 1) - 1 else (gx + 1)
    val sx2 = if (flipX) gridW - (gx + 2) - 1 else (gx + 2)
    drawPx(ox, oy, sx1 + (if (sFrame == 1) 1 else 0), gy - 1 - sFrame, 1, 1, u, steamCol2)
    drawPx(ox, oy, sx2 - (if (sFrame == 2) 1 else 0), gy - 2 - ((sFrame + 1) % 3), 1, 1, u, steamCol1)
}

// =============================================================================
// 6. Sleeping Buddy in Bed (Sculpted Head on Pillow + Quilted Blanket + Zzz)
// =============================================================================

// Full-scale 10w x 9h Sculpted Sleeping Buddy Head (facing left on right-side pillow;
// exact same hair crown, fringe, ear, nose, cheek & calm smile proportions as BUDDY_HEAD_OPEN!)
private val SLEEPING_HEAD_10X9: Array<String> = arrayOf(
    "..444444..",
    ".42112234.",
    "4432222334",
    "4111114434",
    "4100111434",
    "4144111144",
    ".41011114.",
    ".41311114.",
    "..444444.."
)

// Open-eyed variant used briefly while Buddy settles onto the pillow during CLIMBING_INTO_BED
private val SLEEPING_HEAD_AWAKE_10X9: Array<String> = arrayOf(
    "..444444..",
    ".42112234.",
    "4432222334",
    "4111114434",
    "4104111434",
    "4144111144",
    ".41011114.",
    ".41311114.",
    "..444444.."
)

/**
 * Draws the sleeping, snoozed-under-blanket, or climbing-into-bed Buddy integrated onto the
 * `22u`-wide home bed centered at [bedCenterX] with mattress top at `floorY - 9u`.
 *
 * Features Buddy's full-scale sculpted head propped prominently on a plump high-contrast pillow
 * (zero harsh white sticker halo!), striped pajama collar & shoulder peeking above a softer-contrast
 * Bayer-dithered quilted blanket (`palette.decorPalette()`), gentle Night Glow moonlight highlight
 * over the pillow & face, and optional [climbingProgress] (`0f..1f`) smoothly pulling the quilt up.
 */
fun DrawScope.drawSleepingBuddyInBed(
    bedCenterX: Float,
    floorY: Float,
    u: Float,
    snoozed: Boolean,
    animTimeSec: Float,
    palette: LcdPalette,
    climbingProgress: Float? = null
) {
    if (u <= 0f) return
    // Coordinate grid: 22u wide centered on bedCenterX (footboard 0..1, mattress 2..18, headboard 19..21),
    // 22u tall above floorY so mattress top (floorY - 9u) == exact gy = 13!
    val ox = (bedCenterX - 11f * u).roundToInt().toFloat()
    val oy = (floorY - 22f * u).roundToInt().toFloat()
    val climbP = climbingProgress?.coerceIn(0f, 1f)
    val isClimbing = climbP != null
    val breathRise = if (!isClimbing && sin(animTimeSec * 1.85f) > 0.25f) 1 else 0

    // 1. Plump High-Contrast Bed Pillow bolstered against headboard (x=12..18, gy=9..13)
    val pillowFill = if (palette.isNight) palette.tone2 else palette.tone0
    val pillowHighlight = if (palette.isNight) palette.tone3 else palette.tone0
    val pillowCrease = if (palette.isNight) palette.tone1 else palette.tone2
    drawPx(ox, oy, 13, 9, 5, 1, u, palette.tone4)
    drawPx(ox, oy, 12, 10, 7, 3, u, palette.tone4)
    drawPx(ox, oy, 13, 10, 5, 2, u, pillowFill)
    drawPx(ox, oy, 14, 10, 3, 1, u, pillowHighlight)
    drawPx(ox, oy, 13, 12, 5, 1, u, pillowCrease)

    // 2. Soft Night Glow Elliptical / Bayer Moonlight Highlight over Pillow & Buddy's Face
    if (palette.isNight) {
        drawBayerDitherRect(
            left = ox + 9f * u,
            top = oy + 4f * u,
            width = 11f * u,
            height = 9f * u,
            u = u,
            color = palette.tone3,
            level = 1,
            alpha = 0.20f
        )
        drawBayerDitherRect(
            left = ox + 10.5f * u,
            top = oy + 5.5f * u,
            width = 8f * u,
            height = 6f * u,
            u = u,
            color = palette.lampGlow,
            level = 2,
            alpha = 0.14f
        )
    }

    // 3. Striped Pajama Collar & Shoulder peeking above the folded blanket cuff (x=7..13, gy=9..13)
    val pjLight = if (palette.isNight) palette.tone3 else palette.tone0
    val pjStripe = palette.tone2
    drawPx(ox, oy, 8, 9, 5, 1, u, palette.tone4)
    drawPx(ox, oy, 7, 10, 6, 3, u, palette.tone4)
    drawPx(ox, oy, 8, 10, 4, 1, u, pjLight)
    drawPx(ox, oy, 8, 11, 4, 1, u, pjStripe)
    drawPx(ox, oy, 8, 12, 4, 1, u, pjLight)
    // Crisp white pajama collar lapel right under Buddy's chin
    drawPx(ox, oy, 11, 9, 2, 2, u, palette.tone4)
    drawPx(ox, oy, 11, 10, 1, 1, u, pjLight)

    // 4. Full-Scale Sculpted Buddy Head resting prominently on the plump pillow (zero harsh white halo!)
    val settleOffsetU = if (isClimbing) {
        val settleP = ((climbP ?: 1f) / 0.30f).coerceIn(0f, 1f)
        ((1f - settleP) * 2f).roundToInt() // gently reclines 2u down onto pillow!
    } else {
        0
    }
    val headRows = if (isClimbing && (climbP ?: 1f) < 0.72f) {
        SLEEPING_HEAD_AWAKE_10X9
    } else {
        SLEEPING_HEAD_10X9
    }
    drawToneBitmap(
        ox = ox + 10f * u,
        oy = oy + (4 - settleOffsetU) * u,
        rows = headRows,
        u = u,
        palette = palette
    )

    // 5. Softer-Contrast Bayer-Dithered Quilted Blanket (palette.decorPalette()) draped over torso
    val quiltPalette = palette.decorPalette()
    val bLeft = 2
    val bRight = when {
        isClimbing -> {
            val pullP = (((climbP ?: 1f) - 0.15f) / 0.85f).coerceIn(0f, 1f)
            val easedPull = pullP * (2f - pullP)
            (5 + (easedPull * 6f).roundToInt()).coerceIn(5, 11)
        }
        snoozed -> 16 // pulled cozily over nose while sculpted hair crown peeks out!
        else -> 11    // tucked cleanly to chest, leaving pajama collar & full head unmistakable!
    }
    val bW = (bRight - bLeft).coerceAtLeast(3)
    val bTop = (if (snoozed) 7 else 8) - breathRise
    val bBottom = 14 // drapes 1u softly over mattress edge at gy=13!
    val bH = bBottom - bTop

    // Rounded blanket outline in receded quiltPalette for clean hierarchy below Buddy's head
    drawPx(ox, oy, bLeft + 1, bTop, bW - 2, 1, u, quiltPalette.tone4)
    drawPx(ox, oy, bLeft, bTop + 1, bW, bH - 1, u, quiltPalette.tone4)
    // Interior quilt fill (tone2) + 50% Bayer-dithered quilted weave (tone3)
    drawPx(ox, oy, bLeft + 1, bTop + 1, bW - 2, bH - 2, u, quiltPalette.tone2)
    drawBayerDitherRect(
        left = ox + (bLeft + 1) * u,
        top = oy + (bTop + 1) * u,
        width = (bW - 2) * u,
        height = (bH - 2) * u,
        u = u,
        color = quiltPalette.tone3,
        level = 2,
        alpha = 0.85f
    )
    // Soft highlight along top ridge of blanket mound
    val ridgeHi = if (palette.isNight) quiltPalette.tone3 else quiltPalette.tone0
    if (bW > 5) {
        drawPx(ox, oy, bLeft + 2, bTop + 1, bW - 5, 1, u, ridgeHi)
    }

    // Crisp folded blanket cuff with peak-contrast tone4 trim
    val cuffX = bRight - 2
    drawPx(ox, oy, cuffX, bTop + 1, 1, bH - 2, u, if (palette.isNight) palette.tone3 else palette.tone0)
    drawPx(ox, oy, cuffX - 1, bTop + 1, 1, bH - 2, u, palette.tone4)

    // While climbing into bed, show Buddy's hand gripping the blanket cuff as he pulls it up!
    if (isClimbing && (climbP ?: 1f) < 0.95f) {
        drawPx(ox, oy, cuffX, bTop + 1, 2, 2, u, palette.tone4)
        drawPx(ox, oy, cuffX + 1, bTop + 1, 1, 1, u, palette.tone1)
    }

    // 6. 3-size floating pixel 'Z' particles drifting gently upward once asleep (or nearly asleep)
    if (!isClimbing || (climbP ?: 0f) >= 0.88f) {
        val zCount = if (snoozed) 2 else 3
        val zOriginX = ox + (if (snoozed) 14.5f else 13.5f) * u
        val zOriginY = oy + 3.0f * u
        val zBaseCol = palette.tone4
        for (i in 0 until zCount) {
            val phase = (animTimeSec * 0.48f + i * (1f / zCount)) % 1f
            val rise = phase * 11f * u
            val drift = sin(phase * PI.toFloat() * 2f + i * 1.4f) * 2.2f * u
            val zAlpha = (sin(phase * PI.toFloat()) * 0.90f).coerceIn(0f, 0.90f)
            if (zAlpha <= 0.04f) continue
            val zPx = when {
                phase < 0.33f -> (u * 0.55f).coerceAtLeast(1f)
                phase < 0.66f -> (u * 0.78f).coerceAtLeast(1.2f)
                else -> (u * 1.0f).coerceAtLeast(1.5f)
            }
            drawPixelText(
                text = "Z",
                left = zOriginX + drift,
                top = zOriginY - rise,
                px = zPx,
                color = zBaseCol.copy(alpha = zAlpha)
            )
        }
    }
}

// =============================================================================
// 7. Clock Mechanic Crew Sprites (Zero Vector Lines, Single-Source Bar Rule!)
// =============================================================================

/**
 * Crisp pixel-snapped service ladder (ZERO vector `drawLine`) with a 1u contrasting `tone0`
 * outer silhouette halo along rails, rungs, hooks, and base wheels so it pops cleanly over
 * dark 7-segment LCD bars.
 *
 * When [hookedToRail] is true and not [folded], renders sleek curved steel library-ladder
 * hooks gripping the clock rail at [topY] and subtle rolling caster wheels on the catwalk
 * at [bottomY].
 */
fun DrawScope.drawMechanicLadder(
    centerX: Float,
    bottomY: Float,
    topY: Float,
    u: Float,
    palette: LcdPalette,
    folded: Boolean = false,
    hookedToRail: Boolean = false
) {
    if (u <= 0f) return
    val cx = centerX.roundToInt().toFloat()
    val by = bottomY.roundToInt().toFloat()
    val ty = topY.roundToInt().toFloat()
    val totalH = ((by - ty) / u).roundToInt().coerceAtLeast(10)
    val railHi = if (palette.isNight) palette.tone3 else palette.tone1
    val hookHi = if (palette.isNight) palette.lampGlow else palette.tone0
    val haloColor = palette.tone0

    if (folded) {
        // Compact folded hooked ladder resting cleanly on the catwalk (used in ALARM_SNOOZE_LEAN)
        val foldH = (totalH * 0.52f).roundToInt().coerceIn(12, 24)
        val oy = by - foldH * u

        // 1. Crisp 1u outer halo pass
        val topTilt = ((foldH - 1) * 2) / foldH.coerceAtLeast(1)
        drawPx(cx, oy, -4 + topTilt, -2, 6, 3, u, haloColor)
        for (row in 0 until foldH) {
            val tilt = ((foldH - 1 - row) * 2) / foldH.coerceAtLeast(1)
            val lx = -3 + tilt
            drawPx(cx, oy, lx - 1, row, 5, 1, u, haloColor)
        }
        drawPx(cx, oy, -4, foldH - 2, 6, 3, u, haloColor)

        // 2. Curved steel top hook clasp
        val hookX = -3 + topTilt
        drawPx(cx, oy, hookX, -1, 3, 1, u, palette.tone4)
        drawPx(cx, oy, hookX + 1, -1, 1, 1, u, hookHi)
        drawPx(cx, oy, hookX + 2, 0, 1, 1, u, palette.tone4)

        // 3. Folded side rails & rungs
        for (row in 0 until foldH) {
            val tilt = ((foldH - 1 - row) * 2) / foldH.coerceAtLeast(1)
            val lx = -3 + tilt
            drawPx(cx, oy, lx, row, 2, 1, u, palette.tone4)
            drawPx(cx, oy, lx + 1, row, 1, 1, u, railHi)
            drawPx(cx, oy, lx + 2, row, 1, 1, u, palette.tone3)
        }
        var r = 3
        while (r < foldH - 1) {
            val tilt = ((foldH - 1 - r) * 2) / foldH.coerceAtLeast(1)
            drawPx(cx, oy, -3 + tilt, r, 4, 1, u, palette.tone4)
            r += 4
        }
        // Compact base rolling foot
        drawPx(cx, oy, -3, foldH - 2, 4, 2, u, palette.tone4)
        drawPx(cx, oy, -2, foldH - 1, 1, 1, u, hookHi)
        return
    }

    val oy = by - totalH * u
    val strutTopRow = (totalH * 0.14f).roundToInt().coerceAtLeast(2)
    val braceRow = (totalH * 0.58f).roundToInt()

    // --- 1. CRISP 1u CONTRASTING HALO PASS ALONG RAILS, RUNGS, HOOKS & BASE WHEELS ---
    if (hookedToRail) {
        // Halo around curved library-ladder top hooks & tie-bar
        drawPx(cx, oy, -5, -4, 5, 5, u, haloColor)
        drawPx(cx, oy, 0, -4, 5, 5, u, haloColor)
        drawPx(cx, oy, -4, -1, 8, 3, u, haloColor)
    } else {
        // Halo around top tool cap & rear A-frame stabilizer strut
        drawPx(cx, oy, -5, -1, 10, 3, u, haloColor)
        for (row in strutTopRow until totalH) {
            val frac = (row - strutTopRow).toFloat() / (totalH - strutTopRow).coerceAtLeast(1)
            val sx = 2 + (frac * 3.2f).roundToInt()
            drawPx(cx, oy, sx - 1, row, 3, 1, u, haloColor)
        }
        drawPx(cx, oy, 1, braceRow - 1, 5, 3, u, haloColor)
    }

    // Halo along left & right side rails (keeping open space between rungs transparent!)
    for (row in 0 until totalH) {
        val frac = row.toFloat() / totalH.coerceAtLeast(1)
        val halfSpan = if (frac < 0.35f) 3 else 4
        val leftX = -halfSpan
        val rightX = halfSpan - 1
        drawPx(cx, oy, leftX - 1, row, 4, 1, u, haloColor)
        drawPx(cx, oy, rightX - 2, row, 4, 1, u, haloColor)
    }
    // Halo along horizontal rungs
    run {
        var r = 4
        val rungLimit = if (hookedToRail) totalH - 3 else totalH - 1
        while (r < rungLimit) {
            val frac = r.toFloat() / totalH.coerceAtLeast(1)
            val halfSpan = if (frac < 0.35f) 3 else 4
            val rungW = halfSpan * 2 - 2
            drawPx(cx, oy, -halfSpan, r - 2, rungW + 2, 4, u, haloColor)
            r += 4
        }
    }
    // Halo around rolling base wheels / feet
    if (hookedToRail) {
        drawPx(cx, oy, -6, totalH - 4, 5, 4, u, haloColor)
        drawPx(cx, oy, 1, totalH - 4, 5, 4, u, haloColor)
    } else {
        drawPx(cx, oy, -6, totalH - 2, 5, 2, u, haloColor)
        drawPx(cx, oy, 1, totalH - 2, 7, 2, u, haloColor)
    }

    // --- 2. FOREGROUND 5-TONE LADDER GEOMETRY ---
    if (!hookedToRail) {
        // Rear A-frame stabilizer strut (shaded tone3, leaning back on right)
        for (row in strutTopRow until totalH) {
            val frac = (row - strutTopRow).toFloat() / (totalH - strutTopRow).coerceAtLeast(1)
            val sx = 2 + (frac * 3.2f).roundToInt()
            drawPx(cx, oy, sx, row, 1, 1, u, palette.tone3)
        }
        // Folding spreader brace bar at ~58% height
        drawPx(cx, oy, 2, braceRow, 3, 1, u, palette.tone3)
    }

    // Main climbing side rails (gently tapering 1u inward toward top)
    val railBottomRow = if (hookedToRail) (totalH - 2).coerceAtLeast(2) else totalH
    for (row in 0 until railBottomRow) {
        val frac = row.toFloat() / totalH.coerceAtLeast(1)
        val halfSpan = if (frac < 0.35f) 3 else 4
        val leftX = -halfSpan
        val rightX = halfSpan - 1
        // Left rail (tone4 + metallic inner highlight)
        drawPx(cx, oy, leftX, row, 2, 1, u, palette.tone4)
        drawPx(cx, oy, leftX + 1, row, 1, 1, u, railHi)
        // Right rail
        drawPx(cx, oy, rightX - 1, row, 2, 1, u, palette.tone4)
        drawPx(cx, oy, rightX - 1, row, 1, 1, u, railHi)
    }

    if (hookedToRail) {
        // Sleek curved steel library-ladder hooks gripping the clock rail at topY!
        // Left hook (arches up from left rail at x=-3..-2 over the rail lip at x=-4)
        drawPx(cx, oy, -3, -2, 2, 2, u, palette.tone4)
        drawPx(cx, oy, -4, -3, 3, 1, u, palette.tone4)
        drawPx(cx, oy, -4, -2, 1, 2, u, palette.tone4)
        drawPx(cx, oy, -3, -2, 1, 1, u, hookHi)
        // Right hook (symmetric arch at x=1..3)
        drawPx(cx, oy, 1, -2, 2, 2, u, palette.tone4)
        drawPx(cx, oy, 1, -3, 3, 1, u, palette.tone4)
        drawPx(cx, oy, 3, -2, 1, 2, u, palette.tone4)
        drawPx(cx, oy, 2, -2, 1, 1, u, hookHi)
        // Top steel tie-bar joining both rail hooks
        drawPx(cx, oy, -3, 0, 6, 1, u, palette.tone4)
        drawPx(cx, oy, -2, 1, 4, 1, u, palette.tone2)
    } else {
        // Top tool cap platform
        drawPx(cx, oy, -4, 0, 8, 1, u, palette.tone4)
        drawPx(cx, oy, -3, 1, 6, 1, u, palette.tone2)
    }

    // Horizontal pixel rungs every 4u with top metallic highlight lip
    var r = 4
    val rungLimit = if (hookedToRail) totalH - 3 else totalH - 1
    while (r < rungLimit) {
        val frac = r.toFloat() / totalH.coerceAtLeast(1)
        val halfSpan = if (frac < 0.35f) 3 else 4
        val rungW = halfSpan * 2 - 2
        drawPx(cx, oy, -halfSpan + 1, r, rungW, 1, u, palette.tone4)
        drawPx(cx, oy, -halfSpan + 2, r - 1, (rungW - 2).coerceAtLeast(1), 1, u, palette.tone2)
        r += 4
    }

    if (hookedToRail) {
        // Subtle rolling caster wheels resting flush on the catwalk at bottomY
        // Left rolling wheel (-5..-3, totalH-3..totalH-1)
        drawPx(cx, oy, -5, totalH - 3, 3, 3, u, palette.tone4)
        drawPx(cx, oy, -4, totalH - 2, 1, 1, u, hookHi)
        drawPx(cx, oy, -5, totalH - 3, 1, 1, u, palette.tone2)
        // Right rolling wheel (2..4, totalH-3..totalH-1)
        drawPx(cx, oy, 2, totalH - 3, 3, 3, u, palette.tone4)
        drawPx(cx, oy, 3, totalH - 2, 1, 1, u, hookHi)
        drawPx(cx, oy, 4, totalH - 3, 1, 1, u, palette.tone2)
    } else {
        // Rubber feet pads flush on bottomY
        drawPx(cx, oy, -5, totalH - 1, 3, 1, u, palette.tone4)
        drawPx(cx, oy, 2, totalH - 1, 3, 1, u, palette.tone4)
        drawPx(cx, oy, 5, totalH - 1, 2, 1, u, palette.tone3)
    }
}

// Primary Mechanic open canvas/steel toolbag foreground (16w x 12h, top rows 0..3 open for protruding bars!)
private val MECHANIC_TOOLBAG_16X12: Array<String> = arrayOf(
    "................",
    "................",
    "................",
    "....44444444....",
    "...4011111104...",
    "..444444444444..",
    ".43222411422234.",
    ".43222444422234.",
    ".43211222211234.",
    ".43322222222334.",
    ".44333333333344.",
    "..444444444444.."
)

// Helper Mechanic rolling parts cart foreground (20w x 14h, top rows 0..3 open for protruding bars!)
private val MECHANIC_PARTS_CART_20X14: Array<String> = arrayOf(
    "44..................",
    ".4..................",
    "..4.................",
    "..4.44444444444444..",
    "..4411111111111114..",
    "...444444444444444..",
    "...432222222222234..",
    "...432111111112234..",
    "...444444444444444..",
    "...433222222222334..",
    "...444444444444444..",
    "....4444......4444..",
    "....4144......4144..",
    ".....44........44..."
)

/**
 * Renders the mechanic's floor toolbag (`16w x 12h`) or helper rolling parts cart (`20w x 14h`).
 * Dynamically renders the exact [bagBarCount] (`0..6`) miniature hexagonal 7-segment bars visibly
 * sticking out of the open bag/cart mouth (`0` bars when `bagBarCount == 0`!).
 */
fun DrawScope.drawMechanicToolbox(
    centerX: Float,
    floorY: Float,
    u: Float,
    isCart: Boolean,
    bagBarCount: Int,
    palette: LcdPalette
) {
    if (u <= 0f) return
    val bars = bagBarCount.coerceIn(0, 6)
    val gridW = if (isCart) 20 else 16
    val gridH = if (isCart) 14 else 12
    val ox = (centerX - gridW * 0.5f * u).roundToInt().toFloat()
    val oy = (floorY - gridH * u).roundToInt().toFloat()
    val bagRows = if (isCart) MECHANIC_PARTS_CART_20X14 else MECHANIC_TOOLBAG_16X12

    // 1. Unified 1u outer halo for protruding bars + bag/cart silhouette
    drawToneBitmapHaloOnly(ox, oy, bagRows, u, haloColor = palette.tone0)

    // Subtle floor contact shadow
    val shadowCol = if (palette.isNight) palette.tone0.copy(alpha = 0.55f) else palette.tone4.copy(alpha = 0.24f)
    drawPx(ox, oy, 2, gridH - 1, gridW - 4, 1, u, shadowCol)

    // Draw exact `bars` miniature hexagonal 7-segment bars sticking cleanly out of open bag/cart mouth!
    if (bars > 0) {
        val mouthStart = if (isCart) 5 else 4
        val mouthSpan = if (isCart) 12 else 8
        val barHighlight = if (palette.isNight) palette.lampGlow else palette.tone0
        for (i in 0 until bars) {
            val slotX = if (bars == 1) {
                mouthStart + mouthSpan / 2 - 1
            } else {
                mouthStart + (i * (mouthSpan - 2)) / (bars - 1)
            }
            val lean = when {
                i % 3 == 0 -> -1
                i % 3 == 2 -> 1
                else -> 0
            }
            val topY = if (i % 2 == 0) 0 else 1
            // Crisp 1u halo around protruding miniature bar
            drawPx(ox, oy, slotX + lean - 2, topY, 4, 4, u, palette.tone0)
            // Tapered miniature hexagonal 7-segment bar silhouette
            drawPx(ox, oy, slotX + lean, topY, 1, 1, u, palette.tone4)
            drawPx(ox, oy, slotX + lean - 1, topY + 1, 2, 2, u, palette.tone4)
            drawPx(ox, oy, slotX + lean, topY + 1, 1, 2, u, barHighlight)
            drawPx(ox, oy, slotX, topY + 3, 2, 2, u, palette.tone4)
            drawPx(ox, oy, slotX, topY + 3, 1, 1, u, palette.tone2)
        }
    }

    // Foreground bag / rolling cart body
    drawToneBitmap(
        ox = ox,
        oy = oy,
        rows = bagRows,
        u = u,
        palette = palette
    )
}

/**
 * Returns the `(dxU, dyFromFeetU)` offset in virtual pixels `u` from `(centerX, feetY)` to the
 * mechanic's holding hands so `SevenSegmentCanvas` attaches carried / in-flight 7-segment bars
 * directly to his hands (Single-Source Bar Rule — zero duplicate or jumping bars!).
 *
 * Usage: `handX = centerX + dxU * u`, `handY = feetY + dyFromFeetU * u` (`dyFromFeetU` is negative).
 */
fun mechanicHandOffsetU(actor: MechanicActorState): Pair<Float, Float> {
    val dir = if (actor.facingRight) 1f else -1f
    return when (actor.action) {
        MechanicAction.STASHING_IN_BAG,
        MechanicAction.FETCHING_FROM_BAG -> (dir * 5.0f) to -9.0f

        MechanicAction.CARRYING_OLD_BAR,
        MechanicAction.CARRYING_NEW_BAR,
        MechanicAction.FETCHING_NEW_BAR -> (dir * 1.0f) to -24.5f

        MechanicAction.TRANSFERRING_BAR -> (dir * 4.5f) to -20.5f

        MechanicAction.DISASSEMBLING,
        MechanicAction.ASSEMBLING,
        MechanicAction.ALARM_BANGING -> (dir * 7.0f) to -16.5f

        MechanicAction.CELEBRATING -> (dir * 3.5f) to -25.5f

        else -> (dir * 4.0f) to -14.0f
    }
}

// --- Mechanic 16w x 26h Multi-Tone Sprite Components ---

// Primary Mechanic peaked cap head (16w x 9h, rows 0..8)
private val MECH_HEAD_PRIMARY: Array<String> = arrayOf(
    "....444444......",
    "...43201234.....",
    "...43333334444..",
    "...4444444444...",
    "...4411114014...",
    "...4411114414...",
    "....41111114....",
    "....41111314....",
    ".....444444....."
)

private val MECH_HEAD_PRIMARY_DROWSY: Array<String> = arrayOf(
    "....444444......",
    "...43201234.....",
    "...43333334444..",
    "...4444444444...",
    "...4411111114...",
    "...4411114414...",
    "....41111114....",
    "....41111314....",
    ".....444444....."
)

// Helper Mechanic striped beanie head (16w x 9h, rows 0..8)
private val MECH_HEAD_HELPER: Array<String> = arrayOf(
    ".....44444......",
    "....4110114.....",
    "...444444444....",
    "...411111114....",
    "...4411114014...",
    "...4411114414...",
    "....41111114....",
    "....41111314....",
    ".....444444....."
)

// Primary Mechanic denim overalls torso (16w x 8h, rows 9..16)
private val MECH_TORSO_PRIMARY: Array<String> = arrayOf(
    "....4122214.....",
    "...431222134....",
    "...430222034....", // brass overall buttons ('0')
    "...432222234....",
    "...432444234....", // bib pocket
    "...432414234....",
    "...433222334....",
    "....4444444....."
)

// Helper Mechanic cross-strap utility vest torso (16w x 8h, rows 9..16)
private val MECH_TORSO_HELPER: Array<String> = arrayOf(
    "....4022204.....",
    "...430222034....",
    "...432020234....",
    "...432202234....",
    "...432020234....",
    "...430222034....",
    "...433222334....",
    "....4444444....."
)

// Standing Mechanic legs (16w x 9h, rows 17..25)
private val MECH_LEGS_STAND: Array<String> = arrayOf(
    "....43344324....",
    "....43344324....",
    "....43344324....",
    "....43344324....",
    "....43344324....",
    "....43344324....",
    "....43344324....",
    "....444444444...",
    "....434.44144..."
)

// 6-Frame Anatomical Walk Cycle for Mechanic (18w x 9h at ox - 1u, oy + 17u)
private val MECH_WALK_LEGS_6F: Array<Array<String>> = arrayOf(
    // F0: Contact R
    arrayOf(
        ".....43344324.....",
        "....4334..4324....",
        "...4334....4324...",
        "...4334.....4324..",
        "..4334......4324..",
        "..4334......4324..",
        "..4444......44444.",
        "..434.......44144.",
        "...44.......4444.."
    ),
    // F1: Down R
    arrayOf(
        ".....43344324.....",
        "....4334.4324.....",
        "...4334...4324....",
        "..4334....4324....",
        "..4334....4324....",
        "..4444....4324....",
        "..434.....4324....",
        "..........44444...",
        "..........44144..."
    ),
    // F2: Passing R (lifted knee +2u clear)
    arrayOf(
        "......4334324.....",
        "......43244334....",
        "......4324.4334...",
        "......4324.4334...",
        "......4324.4444...",
        "......4324.434....",
        "......4324........",
        "......44444.......",
        "......44144......."
    ),
    // F3: Up / Push-off (push-off toe grounded cleanly on floorY row 8!)
    arrayOf(
        ".....43244334.....",
        "....4324..4334....",
        "....4324...4334...",
        "...4324.....4334..",
        "...4324.....4334..",
        "...4324.....44444.",
        "...4444.....43344.",
        "...4414...........",
        "....444..........."
    ),
    // F4: Contact L
    arrayOf(
        ".....43244334.....",
        "....4324..4334....",
        "...4324....4334...",
        "...4324.....4334..",
        "..4324......4334..",
        "..4324......4334..",
        "..4444......44444.",
        "..4414......43344.",
        "...44.......4444.."
    ),
    // F5: Passing L
    arrayOf(
        "......4334324.....",
        "......43344324....",
        "......4334.4324...",
        "......4334.4324...",
        "......4334.4444...",
        "......4334.4414...",
        "......4334........",
        "......44444.......",
        "......43344......."
    )
)

// 4-Frame Ladder Climb Legs (16w x 9h, alternating lifted boots matching rungs!)
private val MECH_CLIMB_LEGS_4F: Array<Array<String>> = arrayOf(
    arrayOf(
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....43344444....",
        "....43344414....",
        "....4334........",
        "....4444........",
        "....434........."
    ),
    arrayOf(
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....44444444....",
        "....434.4414....",
        "................"
    ),
    arrayOf(
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....44444324....",
        "....434.4324....",
        "........4324....",
        "........4444....",
        "........4414...."
    ),
    arrayOf(
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....43344324....",
        "....44444444....",
        "....434.4414....",
        "................"
    )
)

// Crouched Bag Stash / Fetch Legs (16w x 7h at oy + 19u)
private val MECH_LEGS_CROUCH: Array<String> = arrayOf(
    "....43322224....",
    "...4334422224...",
    "...4334..4324...",
    "...4334..4324...",
    "...4334..4324...",
    "...4444..44444..",
    "...434...44144.."
)

// Folded hooked library ladder carried diagonally across mechanic's shoulder (24w x 12h at ox - 4u, oy + 5u)
// Front-right curved steel hook extends ahead of cap; rungs & rolling base wheel trail cleanly behind back.
private val MECH_FOLDED_LADDER_SHOULDER: Array<String> = arrayOf(
    "....................444.",
    "...................41044",
    ".................4444.44",
    "..............4441244...",
    "...........444124434....",
    "........4441244344......",
    ".....4441244344.........",
    "..4441244344............",
    ".41244344...............",
    "444344..................",
    "4044....................",
    ".44....................."
)

/**
 * Draws the `16w x 26h` fine-pixel shaded Clock Mechanic (Primary or Helper) with a crisp 1u
 * contrasting silhouette halo and optional shoulder-carried folded hooked ladder.
 *
 * STRICT SINGLE-SOURCE BAR RULE:
 * Never draws [MechanicActorState.carriedSegment] — `SevenSegmentCanvas` draws all in-flight
 * beveled 7-segment bars anchored via [mechanicHandOffsetU].
 */
fun DrawScope.drawMechanicActor(
    centerX: Float,
    feetY: Float,
    u: Float,
    actor: MechanicActorState,
    palette: LcdPalette
) {
    if (actor.action == MechanicAction.HIDDEN || u <= 0f) return

    val gridW = 16
    val gridH = 26
    val ox = (centerX - gridW * 0.5f * u).roundToInt().toFloat()
    val oy = (feetY - gridH * u).roundToInt().toFloat()
    val flipX = !actor.facingRight

    fun px(gx: Int, gy: Int, gw: Int, gh: Int, color: Color) {
        val drawX = if (flipX) gridW - gx - gw else gx
        drawPx(ox, oy, drawX, gy, gw, gh, u, color)
    }

    val haloColor = palette.clockPanelBg.copy(alpha = 0.70f)
    fun pxHalo(gx: Int, gy: Int, gw: Int, gh: Int) {
        px(gx - 1, gy, gw + 2, gh, haloColor)
        px(gx, gy - 1, gw, gh + 2, haloColor)
    }

    val act = actor.action
    // During stationary setup/pack-up beats (edgeTravelMode == 0 with WALKING_IN/WALKING_OUT),
    // keep the mechanic planted rather than walking in place.
    val isWalking = (act == MechanicAction.WALKING_IN || act == MechanicAction.WALKING_OUT) &&
        actor.climbProgress <= 0.02f &&
        actor.edgeTravelMode != 0
    val isCrouched = act == MechanicAction.STASHING_IN_BAG || act == MechanicAction.FETCHING_FROM_BAG
    val isClimbing = act == MechanicAction.CLIMBING_LADDER ||
        (act == MechanicAction.WALKING_OUT && actor.climbProgress > 0.02f) ||
        ((act == MechanicAction.CARRYING_OLD_BAR || act == MechanicAction.CARRYING_NEW_BAR) &&
            actor.climbProgress > 0.02f && actor.climbProgress < 0.98f)
    val isCarryingAloft = act == MechanicAction.CARRYING_OLD_BAR ||
        act == MechanicAction.CARRYING_NEW_BAR ||
        act == MechanicAction.FETCHING_NEW_BAR
    val isTransferring = act == MechanicAction.TRANSFERRING_BAR
    val isWrenching = act == MechanicAction.DISASSEMBLING ||
        act == MechanicAction.ASSEMBLING ||
        act == MechanicAction.ALARM_BANGING
    val isSnoozeLean = act == MechanicAction.ALARM_SNOOZE_LEAN
    val isCelebrating = act == MechanicAction.CELEBRATING

    // Distance-coupled 6-frame walk cycle (coupled to edgeTravelFrac during off-screen travel so feet never skate)
    val walkPhase = if (actor.edgeTravelMode != 0) {
        actor.edgeTravelFrac * 5.5f
    } else {
        abs(actor.normalizedX) * 7.5f + actor.animTimeSec * 0.15f
    }
    val walkFrame = (floor(walkPhase * 6f).toInt() % 6 + 6) % 6
    val climbFrame = (floor(actor.climbProgress * 8f).toInt() % 4 + 4) % 4

    val bodyBob = when {
        isWalking -> WALK_BOB_6F[walkFrame]
        isCrouched -> 3
        isCelebrating -> if (((actor.animTimeSec * 7f).toInt() and 1) == 0) -1 else 0
        isClimbing -> if (climbFrame % 2 == 0) 0 else -1
        else -> 0
    }

    val showCarriedBag = !actor.toolboxVisible && (
        (act == MechanicAction.WALKING_IN && actor.bringingSpareBarsIn) ||
            (act == MechanicAction.WALKING_OUT && actor.carryingLoadedBagOut)
        )

    // Resolve legs, torso, and head bitmaps up front for a seamless unified 1u outer halo
    val legsOx: Float
    val legsOy: Float
    val legsBmp: Array<String>
    when {
        isCrouched -> {
            legsOx = ox
            legsOy = oy + 19 * u
            legsBmp = MECH_LEGS_CROUCH
        }
        isClimbing -> {
            legsOx = ox
            legsOy = oy + 17 * u
            legsBmp = MECH_CLIMB_LEGS_4F[climbFrame]
        }
        isWalking -> {
            legsOx = ox - u
            legsOy = oy + 17 * u
            legsBmp = MECH_WALK_LEGS_6F[walkFrame]
        }
        else -> {
            legsOx = ox
            legsOy = oy + 17 * u
            legsBmp = MECH_LEGS_STAND
        }
    }
    val torsoBmp = if (actor.isHelper) MECH_TORSO_HELPER else MECH_TORSO_PRIMARY
    val torsoOy = oy + (9 + bodyBob) * u
    val headBmp = when {
        actor.isHelper -> MECH_HEAD_HELPER
        isSnoozeLean -> MECH_HEAD_PRIMARY_DROWSY
        else -> MECH_HEAD_PRIMARY
    }
    val headOy = oy + bodyBob * u

    // --- 0. UNIFIED 1u CONTRASTING SILHOUETTE HALO ---
    if (showCarriedBag) {
        val bagGy = 11 + bodyBob
        pxHalo(0, bagGy, 5, 5)
    }
    when {
        isWalking -> {
            val farDx = when (walkFrame) {
                0 -> 3; 1 -> 4; 2 -> 0; 3 -> -2; 4 -> -3; else -> -1
            }
            pxHalo(6 + farDx, 10 + bodyBob, 2, 5)
        }
        isCarryingAloft -> pxHalo(5, 2 + bodyBob, 2, 9)
        isTransferring -> pxHalo(10, 5 + bodyBob, 2, 6)
        isClimbing -> {
            val climbReach = if (climbFrame == 0 || climbFrame == 1) -2 else 1
            pxHalo(3, 7 + climbReach, 2, 5)
        }
        !isCrouched -> pxHalo(3, 10 + bodyBob, 2, 5)
    }
    drawToneBitmapHaloOnly(legsOx, legsOy, legsBmp, u, flipX = flipX, haloColor = haloColor)
    drawToneBitmapHaloOnly(ox, torsoOy, torsoBmp, u, flipX = flipX, haloColor = haloColor)
    drawToneBitmapHaloOnly(ox, headOy, headBmp, u, flipX = flipX, haloColor = haloColor)

    // --- 1. Slung Toolbag behind mechanic ONLY while floor toolbox is NOT drawn (single-source conservation!) ---
    if (showCarriedBag) {
        val bagBars = actor.bagBarCount.coerceIn(0, 6)
        val bagGx = 0
        val bagGy = 11 + bodyBob
        // Protruding miniature 7-segment bars peeking out of carried satchel!
        val barHi = if (palette.isNight) palette.lampGlow else palette.tone0
        for (b in 0 until bagBars) {
            val bx = bagGx + 1 + (b % 3)
            val by = bagGy - 3 - (b / 3)
            pxHalo(bx, by, 1, 3)
            px(bx, by, 1, 3, palette.tone4)
            px(bx, by + 1, 1, 1, barHi)
        }
        // Slung canvas satchel body & shoulder strap
        px(bagGx, bagGy, 5, 5, palette.tone4)
        px(bagGx + 1, bagGy + 1, 3, 3, palette.tone2)
        px(bagGx + 1, bagGy + 2, 3, 1, palette.tone3)
        px(bagGx + 2, bagGy + 1, 1, 1, palette.tone0)
        // Diagonal satchel strap across shoulder
        px(4, 10 + bodyBob, 2, 2, palette.tone4)
    }

    // --- 2. Grounded catwalk contact shadow when standing/walking ---
    if (actor.climbProgress < 0.05f) {
        val shadowCol = if (palette.isNight) {
            palette.tone0.copy(alpha = 0.55f)
        } else {
            palette.tone4.copy(alpha = 0.24f)
        }
        if (isWalking) {
            px(1, 25, 14, 1, shadowCol)
        } else {
            px(2, 25, 12, 1, shadowCol)
        }
    }

    // --- 3. Far arm (behind torso) ---
    if (isWalking) {
        val farDx = when (walkFrame) {
            0 -> 3; 1 -> 4; 2 -> 0; 3 -> -2; 4 -> -3; else -> -1
        }
        px(6 + farDx, 10 + bodyBob, 2, 5, palette.tone4)
        px(7 + farDx, 11 + bodyBob, 1, 3, palette.tone3)
    } else if (isCarryingAloft) {
        // Far arm reaching up to support overhead carried bar (matches mechanicHandOffsetU y=-24.5 -> gy=1..2)
        px(5, 2 + bodyBob, 2, 9, palette.tone4)
        px(5, 3 + bodyBob, 1, 6, palette.tone3)
    } else if (isTransferring) {
        // Far arm helping hold transferring bar cleanly forward-upward
        px(10, 5 + bodyBob, 2, 6, palette.tone4)
        px(10, 6 + bodyBob, 1, 4, palette.tone3)
    } else if (isClimbing) {
        val climbReach = if (climbFrame == 0 || climbFrame == 1) -2 else 1
        px(3, 7 + climbReach, 2, 5, palette.tone4)
        px(3, 8 + climbReach, 1, 3, palette.tone3)
    } else if (!isCrouched) {
        px(3, 10 + bodyBob, 2, 5, palette.tone4)
        px(3, 11 + bodyBob, 1, 3, palette.tone3)
    }

    // --- 4. Legs ---
    drawToneBitmap(legsOx, legsOy, legsBmp, u, palette, flipX = flipX)
    if (isSnoozeLean) {
        // Relaxed crossed legs leaning against folded ladder
        px(6, 22, 4, 2, palette.tone3)
    }

    // --- 5. Torso (Primary overalls vs Helper utility vest) ---
    drawToneBitmap(ox, torsoOy, torsoBmp, u, palette, flipX = flipX)

    // --- 6. Head + Cap / Striped Beanie ---
    drawToneBitmap(ox, headOy, headBmp, u, palette, flipX = flipX)

    // --- 6b. Shoulder-carried folded hooked ladder while arriving/departing off-screen ---
    if (actor.carryingFoldedLadder) {
        drawToneBitmapWithHalo(
            ox = ox - 4 * u,
            oy = oy + (5 + bodyBob) * u,
            rows = MECH_FOLDED_LADDER_SHOULDER,
            u = u,
            palette = palette,
            flipX = flipX,
            haloColor = haloColor
        )
    }

    // --- 7. Near Arm, Wrench, Sparks & Shockwaves (NO carriedSegment bar drawn here!) ---
    when {
        actor.carryingFoldedLadder -> {
            // Bent near arm & gloved hand steadying the folded hooked ladder resting on his shoulder
            px(7, 11 + bodyBob, 2, 3, palette.tone4)
            px(8, 10 + bodyBob, 3, 2, palette.tone4)
            px(8, 11 + bodyBob, 1, 2, palette.tone2)
            px(9, 10 + bodyBob, 2, 1, palette.tone1)
        }

        isCarryingAloft -> {
            // Both hands reaching cleanly up to mechanicHandOffsetU(actor) == (dir*1, -24.5) -> gx=9, gy=1..2
            px(9, 2 + bodyBob, 2, 9, palette.tone4)
            px(10, 3 + bodyBob, 1, 6, palette.tone2)
            px(8, 1 + bodyBob, 3, 2, palette.tone1)
        }

        isTransferring -> {
            // Arms holding transferring bar cleanly at mechanicHandOffsetU(actor) == (dir*4.5, -20.5) -> gx=12..13, gy=5..6
            px(8, 8 + bodyBob, 3, 3, palette.tone4)
            px(10, 5 + bodyBob, 3, 4, palette.tone4)
            px(11, 6 + bodyBob, 1, 2, palette.tone2)
            px(12, 5 + bodyBob, 2, 2, palette.tone1)
        }

        isCrouched -> {
            // Reaching forward & down directly into floor bag/cart mouth -> mechanicHandOffsetU == (dir*5, -9) -> gx=13, gy=17
            px(8, 13 + bodyBob, 4, 2, palette.tone4)
            px(9, 13 + bodyBob, 2, 1, palette.tone2)
            px(11, 14 + bodyBob, 3, 3, palette.tone4)
            px(12, 16 + bodyBob, 2, 2, palette.tone1)
        }

        isWrenching -> {
            // 3-frame reciprocating wrench swing centered at mechanicHandOffsetU == (dir*7, -16.5) -> gx=15, gy=9..10
            val freq = if (act == MechanicAction.ALARM_BANGING) 18f else 13f
            val wFrame = ((actor.animTimeSec * freq).toInt() % 3 + 3) % 3
            val swingY = when (wFrame) {
                0 -> -2
                1 -> 0
                else -> 2
            }
            val armY = 9 + bodyBob + swingY
            px(8, 10 + bodyBob, 4, 2, palette.tone4)
            px(9, 10 + bodyBob, 2, 1, palette.tone2)
            px(11, armY, 3, 2, palette.tone4)
            px(12, armY, 1, 1, palette.tone1)
            // Chunky 5-tone pixel open-end wrench head
            // (Sparks & alarm shockwaves are rendered solely by SevenSegmentCanvas at exact socket/alarm anchors.)
            px(14, armY - 1, 3, 1, palette.tone4)
            px(15, armY, 2, 1, palette.tone0)
            px(16, armY, 1, 2, palette.tone4)
            px(14, armY + 1, 3, 1, palette.tone4)
        }

        isCelebrating -> {
            // Raised wrench triumphantly overhead + tiny sparkles
            px(10, 2 + bodyBob, 2, 9, palette.tone4)
            px(10, 3 + bodyBob, 1, 6, palette.tone2)
            // Raised pixel wrench
            px(10, -1 + bodyBob, 3, 3, palette.tone4)
            px(11, 0 + bodyBob, 1, 1, palette.tone0)
            // Celebration sparkles
            val sp = if (((actor.animTimeSec * 8f).toInt() and 1) == 0) 0 else 1
            px(7, -1 + bodyBob - sp, 1, 1, palette.tone0)
            px(14, 0 + bodyBob + sp, 1, 1, palette.tone4)
        }

        isSnoozeLean -> {
            // Propped elbow on folded ladder + gentle rising pixel 'z'
            px(2, 10, 3, 4, palette.tone4)
            px(3, 11, 1, 2, palette.tone2)
            px(9, 11, 2, 5, palette.tone4)
            px(9, 12, 1, 3, palette.tone2)
            val zRise = (actor.animTimeSec * 1.5f) % 5f
            drawPixelText(
                text = "Z",
                left = ox + 11f * u,
                top = oy - zRise * u,
                px = (u * 0.72f).coerceAtLeast(1f),
                color = palette.tone3
            )
        }

        isClimbing -> {
            val climbReach = if (climbFrame == 0 || climbFrame == 1) 1 else -2
            px(10, 7 + climbReach, 2, 5, palette.tone4)
            px(11, 8 + climbReach, 1, 3, palette.tone2)
        }

        isWalking -> {
            val nearDx = when (walkFrame) {
                0 -> -2; 1 -> -3; 2 -> 0; 3 -> 2; 4 -> 3; else -> 1
            }
            px(7 + nearDx, 10 + bodyBob, 2, 5, palette.tone4)
            px(7 + nearDx, 11 + bodyBob, 1, 3, palette.tone2)
            px(7 + nearDx, 14 + bodyBob, 2, 1, palette.tone1)
        }

        else -> {
            px(9, 10 + bodyBob, 2, 5, palette.tone4)
            px(10, 11 + bodyBob, 1, 3, palette.tone2)
        }
    }
}

/**
 * 4-frame multi-tone pixel `*`/`+` & flying spark particles (100% pixel-snapped).
 */
fun DrawScope.drawWrenchSparks(
    centerX: Float,
    centerY: Float,
    u: Float,
    animTimeSec: Float,
    seed: Int,
    palette: LcdPalette
) {
    if (u <= 0f) return
    val ox = centerX.roundToInt().toFloat()
    val oy = centerY.roundToInt().toFloat()
    val frame = ((floor(animTimeSec * 14f).toInt() + seed) % 4 + 4) % 4
    val hotCol = if (palette.isNight) palette.lampGlow else palette.tone0
    val midCol = palette.tone2
    val inkCol = palette.tone4

    when (frame) {
        0 -> {
            // Tight hot '+' flash
            drawPx(ox, oy, 0, 0, 1, 1, u, hotCol)
            drawPx(ox, oy, -1, 0, 1, 1, u, inkCol)
            drawPx(ox, oy, 1, 0, 1, 1, u, inkCol)
            drawPx(ox, oy, 0, -1, 1, 1, u, inkCol)
            drawPx(ox, oy, 0, 1, 1, 1, u, inkCol)
        }
        1 -> {
            // Expanding '*' burst
            drawPx(ox, oy, 0, 0, 1, 1, u, hotCol)
            drawPx(ox, oy, -2, -2, 1, 1, u, inkCol)
            drawPx(ox, oy, 2, -2, 1, 1, u, inkCol)
            drawPx(ox, oy, -2, 2, 1, 1, u, inkCol)
            drawPx(ox, oy, 2, 2, 1, 1, u, inkCol)
            drawPx(ox, oy, -1, -1, 1, 1, u, midCol)
            drawPx(ox, oy, 1, 1, 1, 1, u, midCol)
        }
        2 -> {
            // Wide flying embers
            drawPx(ox, oy, -3, -2, 1, 1, u, inkCol)
            drawPx(ox, oy, 3, -3, 1, 1, u, hotCol)
            drawPx(ox, oy, -3, 2, 1, 1, u, midCol)
            drawPx(ox, oy, 3, 2, 1, 1, u, inkCol)
            drawPx(ox, oy, 0, -3, 1, 1, u, inkCol)
            drawPx(ox, oy, 0, 3, 1, 1, u, midCol)
        }
        else -> {
            // Fading outer flecks
            drawPx(ox, oy, -4, -3, 1, 1, u, midCol)
            drawPx(ox, oy, 4, -2, 1, 1, u, midCol)
            drawPx(ox, oy, -2, 4, 1, 1, u, inkCol)
            drawPx(ox, oy, 3, 4, 1, 1, u, midCol)
        }
    }
}

/**
 * Pixel-snapped expanding octagonal shockwaves & comic CLANG burst ticks (ZERO `drawCircle`).
 */
fun DrawScope.drawAlarmShockwaves(
    centerX: Float,
    centerY: Float,
    u: Float,
    animTimeSec: Float,
    palette: LcdPalette
) {
    if (u <= 0f) return
    val ox = centerX.roundToInt().toFloat()
    val oy = centerY.roundToInt().toFloat()
    val pulse = (animTimeSec * 4.5f) % 1f

    for (ring in 0..1) {
        val p = (pulse + ring * 0.5f) % 1f
        val r = (2 + (p * 7.5f).roundToInt()).coerceIn(2, 10)
        val alpha = ((1f - p) * 0.90f).coerceIn(0.08f, 0.90f)
        val col = (if (ring == 0) palette.tone4 else palette.tone3).copy(alpha = alpha)

        // Octagonal pixelated ring built from crisp integer pixel spans
        val edge = (r / 2).coerceAtLeast(1)
        // Top & bottom horizontal arcs
        drawPx(ox, oy, -edge, -r, edge * 2 + 1, 1, u, col)
        drawPx(ox, oy, -edge, r, edge * 2 + 1, 1, u, col)
        // Left & right vertical arcs
        drawPx(ox, oy, -r, -edge, 1, edge * 2 + 1, u, col)
        drawPx(ox, oy, r, -edge, 1, edge * 2 + 1, u, col)
        // Diagonal stepped corner pixels
        for (d in 1 until (r - edge)) {
            val ax = edge + d
            val ay = r - d
            drawPx(ox, oy, -ax, -ay, 1, 1, u, col)
            drawPx(ox, oy, ax, -ay, 1, 1, u, col)
            drawPx(ox, oy, -ax, ay, 1, 1, u, col)
            drawPx(ox, oy, ax, ay, 1, 1, u, col)
        }
    }

    // Crisp radial comic bang ticks
    val tickDist = 4 + ((pulse * 4f).roundToInt())
    val tickCol = if (palette.isNight) palette.lampGlow else palette.tone4
    drawPx(ox, oy, -tickDist, -tickDist, 1, 1, u, tickCol)
    drawPx(ox, oy, tickDist, -tickDist, 1, 1, u, tickCol)
    drawPx(ox, oy, -tickDist, tickDist, 1, 1, u, tickCol)
    drawPx(ox, oy, tickDist, tickDist, 1, 1, u, tickCol)
}
