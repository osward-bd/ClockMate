package com.clockmate.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.clockmate.app.model.ClockThemeMode
import com.clockmate.app.model.NightGlowTint

@Immutable
data class LcdPalette(
    val background: Color,
    val wallTint: Color,
    val clockPanelBg: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val ghostSegment: Color,
    val borderStroke: Color,
    val floorLine: Color,
    val ambientGlow: Color,
    val isNight: Boolean,
    val tone0: Color = background,
    val tone1: Color = wallTint,
    val tone2: Color = borderStroke,
    val tone3: Color = inkSecondary,
    val tone4: Color = inkPrimary,
    val lampGlow: Color = ambientGlow
)

private val DayBackground = Color(0xFFE6EBE0)
private val DayWallTint = Color(0xFFDCE2D5)
private val DayClockPanelBg = Color(0xFFE0E6DA)
private val DayInkPrimary = Color(0xFF171B17)
private val DayInkSecondary = Color(0xFF485147)
private val DayGhostSegment = Color(0xFFCDD5C4)
private val DayBorderStroke = Color(0xFFB5BFA9)
private val DayFloorLine = Color(0xFF232923)
private val DayAmbientGlow = Color(0xFFF6FAF0)
private val DayDimTarget = Color(0xFFC7CFC0)
private val DayBacklightTarget = Color(0xFFF3F8EC)
private val DayTone0 = Color(0xFFF3F7ED)
private val DayTone1 = Color(0xFFE2E8DA)
private val DayTone2 = Color(0xFFB5C1AC)
private val DayTone3 = Color(0xFF5F6B5D)
private val DayTone4 = Color(0xFF171B17)
private val DayLampGlow = Color(0xFFF8FBF2)

private val AmberBackground = Color(0xFF080A09)
private val AmberWallTint = Color(0xFF0E100E)
private val AmberClockPanelBg = Color(0xFF0C0E0D)
private val AmberClockPanelGlow = Color(0xFF1F1810)
private val AmberInkPrimary = Color(0xFFE4A659)
private val AmberInkBoost = Color(0xFFF5C17A)
private val AmberInkSecondary = Color(0xFF9E7038)
private val AmberGhostSegment = Color(0xFF1C1712)
private val AmberBorderStroke = Color(0xFF332618)
private val AmberFloorLine = Color(0xFF7D582C)
private val AmberAmbientGlow = Color(0xFFE4A659)
private val AmberTone0 = Color(0xFF080A09)
private val AmberTone1 = Color(0xFF16120D)
private val AmberTone2 = Color(0xFF3B2A18)
private val AmberTone3 = Color(0xFF8C6130)
private val AmberTone4 = Color(0xFFDF9F52)
private val AmberLampGlow = Color(0xFFF5C17A)

private val GreenBackground = Color(0xFF070B08)
private val GreenWallTint = Color(0xFF0C120E)
private val GreenClockPanelBg = Color(0xFF0A100C)
private val GreenClockPanelGlow = Color(0xFF122619)
private val GreenInkPrimary = Color(0xFF6EE08A)
private val GreenInkBoost = Color(0xFF9AF0AF)
private val GreenInkSecondary = Color(0xFF3E8C52)
private val GreenGhostSegment = Color(0xFF111E15)
private val GreenBorderStroke = Color(0xFF1D3B26)
private val GreenFloorLine = Color(0xFF2E6E3F)
private val GreenAmbientGlow = Color(0xFF6EE08A)
private val GreenTone0 = Color(0xFF070B08)
private val GreenTone1 = Color(0xFF0E1A12)
private val GreenTone2 = Color(0xFF1D4228)
private val GreenTone3 = Color(0xFF3D8C53)
private val GreenTone4 = Color(0xFF6EE08A)
private val GreenLampGlow = Color(0xFF9AF0AF)

fun resolveLcdPalette(
    mode: ClockThemeMode,
    nightTint: NightGlowTint,
    backlightBoost: Float = 0f,
    unpluggedDimFactor: Float = 1f
): LcdPalette {
    val boost = backlightBoost.coerceIn(0f, 1f)
    val dim = unpluggedDimFactor.coerceIn(0.65f, 1f)

    return when (mode) {
        ClockThemeMode.DAY_LCD -> {
            val dimAmount = (1f - dim) * 0.55f
            val bg = lerp(
                lerp(DayBackground, DayDimTarget, dimAmount),
                DayBacklightTarget,
                boost * 0.35f
            )
            val wall = lerp(
                lerp(DayWallTint, DayDimTarget, dimAmount),
                DayBacklightTarget,
                boost * 0.25f
            )
            val panel = lerp(
                lerp(DayClockPanelBg, DayDimTarget, dimAmount),
                DayBacklightTarget,
                boost * 0.55f
            )
            val ink = lerp(DayInkPrimary, DayInkSecondary, (1f - dim) * 0.25f)
            val secondary = lerp(DayInkSecondary, DayGhostSegment, (1f - dim) * 0.2f)
            val glow = DayAmbientGlow.copy(alpha = (0.18f + 0.42f * boost) * dim)

            val tone0 = lerp(
                lerp(DayTone0, DayDimTarget, dimAmount * 0.65f),
                DayLampGlow,
                boost * 0.35f
            )
            val tone1 = lerp(
                lerp(DayTone1, DayDimTarget, dimAmount),
                DayBacklightTarget,
                boost * 0.30f
            )
            val tone2 = lerp(
                lerp(DayTone2, DayDimTarget, dimAmount * 0.70f),
                DayTone1,
                boost * 0.20f
            )
            val tone3 = lerp(DayTone3, DayTone2, (1f - dim) * 0.22f)
            val tone4 = lerp(DayTone4, DayTone3, (1f - dim) * 0.20f)
            val lamp = lerp(
                lerp(DayLampGlow, DayDimTarget, (1f - dim) * 0.35f),
                Color.White,
                boost * 0.20f
            )

            LcdPalette(
                background = bg,
                wallTint = wall,
                clockPanelBg = panel,
                inkPrimary = ink,
                inkSecondary = secondary,
                ghostSegment = DayGhostSegment,
                borderStroke = DayBorderStroke,
                floorLine = DayFloorLine,
                ambientGlow = glow,
                isNight = false,
                tone0 = tone0,
                tone1 = tone1,
                tone2 = tone2,
                tone3 = tone3,
                tone4 = tone4,
                lampGlow = lamp
            )
        }

        ClockThemeMode.NIGHT_GLOW -> {
            val baseBg: Color
            val baseWall: Color
            val basePanel: Color
            val panelBoostTarget: Color
            val baseInk: Color
            val inkBoostTarget: Color
            val baseSecondary: Color
            val baseGhost: Color
            val baseBorder: Color
            val baseFloor: Color
            val baseGlow: Color
            val baseTone0: Color
            val baseTone1: Color
            val baseTone2: Color
            val baseTone3: Color
            val baseTone4: Color
            val baseLampGlow: Color

            when (nightTint) {
                NightGlowTint.WARM_AMBER -> {
                    baseBg = AmberBackground
                    baseWall = AmberWallTint
                    basePanel = AmberClockPanelBg
                    panelBoostTarget = AmberClockPanelGlow
                    baseInk = AmberInkPrimary
                    inkBoostTarget = AmberInkBoost
                    baseSecondary = AmberInkSecondary
                    baseGhost = AmberGhostSegment
                    baseBorder = AmberBorderStroke
                    baseFloor = AmberFloorLine
                    baseGlow = AmberAmbientGlow
                    baseTone0 = AmberTone0
                    baseTone1 = AmberTone1
                    baseTone2 = AmberTone2
                    baseTone3 = AmberTone3
                    baseTone4 = AmberTone4
                    baseLampGlow = AmberLampGlow
                }

                NightGlowTint.RETRO_GREEN -> {
                    baseBg = GreenBackground
                    baseWall = GreenWallTint
                    basePanel = GreenClockPanelBg
                    panelBoostTarget = GreenClockPanelGlow
                    baseInk = GreenInkPrimary
                    inkBoostTarget = GreenInkBoost
                    baseSecondary = GreenInkSecondary
                    baseGhost = GreenGhostSegment
                    baseBorder = GreenBorderStroke
                    baseFloor = GreenFloorLine
                    baseGlow = GreenAmbientGlow
                    baseTone0 = GreenTone0
                    baseTone1 = GreenTone1
                    baseTone2 = GreenTone2
                    baseTone3 = GreenTone3
                    baseTone4 = GreenTone4
                    baseLampGlow = GreenLampGlow
                }
            }

            // Boost lifts glow/panel/ink slightly; unpluggedDimFactor gently dims towards obsidian
            val panel = lerp(basePanel, panelBoostTarget, boost * 0.85f)
            val boostedInk = lerp(baseInk, inkBoostTarget, boost * 0.45f)
            val boostedSecondary = lerp(baseSecondary, baseInk, boost * 0.25f)

            val ink = lerp(baseBg, boostedInk, dim)
            val secondary = lerp(baseBg, boostedSecondary, dim)
            val floor = lerp(baseBg, baseFloor, dim)
            val border = lerp(baseBg, lerp(baseBorder, baseSecondary, boost * 0.3f), dim)
            val glowAlpha = ((0.22f + 0.58f * boost) * dim).coerceIn(0f, 1f)

            val tone0 = baseTone0
            val tone1 = lerp(baseTone0, lerp(baseTone1, baseTone2, boost * 0.22f), dim)
            val tone2 = lerp(baseTone0, lerp(baseTone2, baseTone3, boost * 0.25f), dim)
            val tone3 = lerp(baseTone0, lerp(baseTone3, baseTone4, boost * 0.28f), dim)
            val tone4 = lerp(baseTone0, lerp(baseTone4, baseLampGlow, boost * 0.45f), dim)
            val lamp = lerp(baseTone0, lerp(baseLampGlow, Color.White, boost * 0.15f), dim)

            LcdPalette(
                background = baseBg,
                wallTint = lerp(baseWall, panelBoostTarget, boost * 0.2f),
                clockPanelBg = panel,
                inkPrimary = ink,
                inkSecondary = secondary,
                ghostSegment = baseGhost,
                borderStroke = border,
                floorLine = floor,
                ambientGlow = baseGlow.copy(alpha = glowAlpha),
                isNight = true,
                tone0 = tone0,
                tone1 = tone1,
                tone2 = tone2,
                tone3 = tone3,
                tone4 = tone4,
                lampGlow = lamp
            )
        }
    }
}

fun lerpLcdPalette(
    from: LcdPalette,
    to: LcdPalette,
    fraction: Float
): LcdPalette {
    val t = fraction.coerceIn(0f, 1f)
    return LcdPalette(
        background = lerp(from.background, to.background, t),
        wallTint = lerp(from.wallTint, to.wallTint, t),
        clockPanelBg = lerp(from.clockPanelBg, to.clockPanelBg, t),
        inkPrimary = lerp(from.inkPrimary, to.inkPrimary, t),
        inkSecondary = lerp(from.inkSecondary, to.inkSecondary, t),
        ghostSegment = lerp(from.ghostSegment, to.ghostSegment, t),
        borderStroke = lerp(from.borderStroke, to.borderStroke, t),
        floorLine = lerp(from.floorLine, to.floorLine, t),
        ambientGlow = lerp(from.ambientGlow, to.ambientGlow, t),
        isNight = if (t < 0.5f) from.isNight else to.isNight,
        tone0 = lerp(from.tone0, to.tone0, t),
        tone1 = lerp(from.tone1, to.tone1, t),
        tone2 = lerp(from.tone2, to.tone2, t),
        tone3 = lerp(from.tone3, to.tone3, t),
        tone4 = lerp(from.tone4, to.tone4, t),
        lampGlow = lerp(from.lampGlow, to.lampGlow, t)
    )
}

/**
 * Returns a softly receded structural palette for static room walls, architecture, and
 * background furniture so peak-contrast active actors (Buddy, Honda ADV 160, Clock Mechanics)
 * and interactive glows pop cleanly with unmistakable 3-layer figure-ground separation.
 */
fun LcdPalette.decorPalette(): LcdPalette = if (!isNight) {
    val mutedTone3 = lerp(tone2, tone3, 0.78f)
    val mutedTone4 = lerp(tone3, tone4, 0.38f)
    copy(
        inkPrimary = mutedTone4,
        inkSecondary = mutedTone3,
        tone3 = mutedTone3,
        tone4 = mutedTone4
    )
} else {
    val mutedTone3 = lerp(tone2, tone3, 0.45f)
    val mutedTone4 = lerp(tone2, tone3, 0.76f)
    copy(
        inkPrimary = mutedTone4,
        inkSecondary = mutedTone3,
        tone3 = mutedTone3,
        tone4 = mutedTone4
    )
}

