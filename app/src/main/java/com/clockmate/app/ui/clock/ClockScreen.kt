package com.clockmate.app.ui.clock

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clockmate.app.clock.ClockDigitRenderState
import com.clockmate.app.model.BuddyRenderState
import com.clockmate.app.model.ClockLayout
import com.clockmate.app.model.ClockSettings
import com.clockmate.app.model.ClockThemeMode
import com.clockmate.app.model.DailyPhase
import com.clockmate.app.model.WeatherState
import com.clockmate.app.ui.canvas.SevenSegmentCanvas.computeSplitOuterBezelStroke
import com.clockmate.app.ui.canvas.SevenSegmentCanvas.drawClockMechanicsOverlay
import com.clockmate.app.ui.canvas.SevenSegmentCanvas.drawMatchingSplitPanelFrame
import com.clockmate.app.ui.canvas.SevenSegmentCanvas.drawSplitClockPanel
import com.clockmate.app.ui.canvas.SevenSegmentCanvas.drawUnifiedWallClockPanel
import com.clockmate.app.ui.canvas.computeDioramaPixelSize
import com.clockmate.app.ui.canvas.drawLivingDiorama
import com.clockmate.app.ui.components.LcdTwoOptionSlider
import com.clockmate.app.ui.theme.LcdPalette
import com.clockmate.app.ui.theme.lerpLcdPalette
import com.clockmate.app.ui.theme.resolveLcdPalette
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private fun resolveSceneGroup(phase: DailyPhase): Int = when (phase) {
    DailyPhase.WORKING,
    DailyPhase.SCHEDULED_BREAK -> 0

    DailyPhase.COMMUTING_TO_WORK,
    DailyPhase.MOTORCYCLE_COMMUTE_HOME -> 1

    DailyPhase.SLEEPING,
    DailyPhase.WAKING_UP,
    DailyPhase.MORNING_PREP,
    DailyPhase.ARRIVING_HOME,
    DailyPhase.HOME_EVENING,
    DailyPhase.PRE_BED_ROUTINE,
    DailyPhase.WEEKEND_HOME -> 2
}

/**
 * Primary fullscreen monochrome LCD Clock + Living Diorama screen.
 *
 * At rest, renders ZERO permanent top bars or chrome — 100% pure unobstructed
 * classic tabletop digital clock and autonomous pixel-art diorama. Tapping anywhere
 * reveals a compact monochrome floating top HUD strip that auto-hides after 4 seconds.
 */
@Composable
fun ClockScreen(
    settings: ClockSettings,
    weather: WeatherState,
    currentTime: LocalDateTime,
    secondFloat: Float,
    digitState: ClockDigitRenderState,
    buddyState: BuddyRenderState,
    isAlarmRinging: Boolean,
    isAlarmSnoozed: Boolean,
    isCharging: Boolean,
    isSimulatedTime: Boolean,
    onToggleLayout: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onSnoozeAlarm: () -> Unit,
    onDismissAlarm: () -> Unit,
    onExitSimulation: () -> Unit
) {
    // 1) Tap-to-reveal auto-hiding top HUD state (4-second auto-hide)
    var hudVisible by remember { mutableStateOf(false) }
    var hudInteractionNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(hudVisible, hudInteractionNonce) {
        if (hudVisible) {
            delay(4000L)
            hudVisible = false
        }
    }

    // 2) Temporary 5-second backlight boost triggered via HUD "LIGHT" button
    var backlightActive by remember { mutableStateOf(false) }
    var backlightNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(backlightNonce) {
        if (backlightNonce > 0) {
            backlightActive = true
            delay(5000L)
            backlightActive = false
        }
    }

    val backlightBoost by animateFloatAsState(
        targetValue = if (backlightActive || isAlarmRinging) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (backlightActive || isAlarmRinging) 360 else 950,
            easing = FastOutSlowInEasing
        ),
        label = "lcdBacklightBoost"
    )

    // 3) Smooth unplugged dimming (lifted automatically during backlight boost or alarm ringing)
    val targetDimFactor = when {
        backlightActive || isAlarmRinging -> 1f
        settings.dimWhenUnplugged && !isCharging -> if (settings.themeMode == ClockThemeMode.NIGHT_GLOW) 0.76f else 0.84f
        else -> 1f
    }
    val unpluggedDimFactor by animateFloatAsState(
        targetValue = targetDimFactor,
        animationSpec = tween(durationMillis = 600),
        label = "unpluggedDim"
    )

    // 4) Smooth Day LCD <-> Night Glow palette crossfade
    val targetPalette = resolveLcdPalette(
        mode = settings.themeMode,
        nightTint = settings.nightGlowTint,
        backlightBoost = backlightBoost,
        unpluggedDimFactor = unpluggedDimFactor
    )

    var fromPalette by remember { mutableStateOf(targetPalette) }
    var toPalette by remember { mutableStateOf(targetPalette) }
    val paletteBlend = remember { Animatable(1f) }

    LaunchedEffect(settings.themeMode, settings.nightGlowTint) {
        val currentRendered = lerpLcdPalette(fromPalette, toPalette, paletteBlend.value)
        fromPalette = currentRendered
        toPalette = targetPalette
        paletteBlend.snapTo(0f)
        paletteBlend.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
        )
    }

    // Keep live backlightBoost / dimFactor reflected immediately on top of smooth mode transitions
    val activePalette = if (paletteBlend.value >= 0.995f) {
        targetPalette
    } else {
        lerpLcdPalette(fromPalette, targetPalette, paletteBlend.value)
    }

    // 5) Smooth room transition veil (Office <-> Honda ADV 160 Commute Road <-> Home)
    val currentSceneGroup = resolveSceneGroup(buddyState.phase)
    var previousSceneGroup by remember { mutableIntStateOf(currentSceneGroup) }
    val sceneFade = remember { Animatable(1f) }

    LaunchedEffect(currentSceneGroup) {
        if (currentSceneGroup != previousSceneGroup) {
            sceneFade.snapTo(0f)
            sceneFade.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing)
            )
            previousSceneGroup = currentSceneGroup
        }
    }

    // 6) Subtle OLED Burn-In Protection (±2.dp slow drift over ~4-minute cycle)
    val driftPhase = buddyState.animTimeSec * 0.026f
    val burnInShiftXDp = sin(driftPhase) * 2.0f
    val burnInShiftYDp = cos(driftPhase * 0.73f) * 1.5f

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(activePalette.background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                hudVisible = !hudVisible
                if (hudVisible) hudInteractionNonce++
            }
    ) {
        val aspectRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 1.77f
        val isCompactWidth = maxWidth < 600.dp

        // Fullscreen Canvas: Wall-Mounted Clock + Living Room Diorama + Clock Mechanic Crew
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .offset {
                    IntOffset(
                        x = burnInShiftXDp.dp.toPx().roundToInt(),
                        y = burnInShiftYDp.dp.toPx().roundToInt()
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            if (w <= 16f || h <= 16f) return@Canvas

            // Subtle wall background tint across canvas
            drawRect(color = activePalette.wallTint)

            when (settings.layout) {
                ClockLayout.UNIFIED_LCD -> {
                    // Responsive horizontal margin so ultra-wide phones & 4:3 tablets both look crisp
                    val clockSideMargin = when {
                        aspectRatio > 2.0f -> w * 0.085f
                        aspectRatio > 1.65f -> w * 0.062f
                        else -> w * 0.048f
                    }
                    // Elevated wall-mounted digital clock board (h * 0.028 .. h * 0.520)
                    val clockTopMargin = h * 0.028f
                    val clockBottomY = h * 0.520f
                    val boardRect = Rect(
                        left = clockSideMargin,
                        top = clockTopMargin,
                        right = w - clockSideMargin,
                        bottom = clockBottomY
                    )

                    // Dedicated Wall-Mounted Clock Service Catwalk directly beneath clock housing,
                    // cleanly above stageRect.top = h * 0.568f so Buddy's room below is 100% untouched!
                    val catwalkFloorY = (h * 0.562f).roundToInt().toFloat()

                    // Lower ~43.2% = completely non-overlapping spacious room floor stage
                    val stageRect = Rect(
                        left = 0f,
                        top = h * 0.568f,
                        right = w,
                        bottom = h
                    )

                    // 1) Draw living diorama room (Unified full-panorama mode)
                    drawLivingDiorama(
                        stageRect = stageRect,
                        buddyState = buddyState,
                        weather = weather,
                        palette = activePalette,
                        isUnifiedMode = true,
                        showStatusPill = false,
                        backlightBoost = backlightBoost,
                        animTimeSec = buddyState.animTimeSec,
                        clockBoardRect = boardRect
                    )
                    if (sceneFade.value < 0.995f) {
                        drawRect(
                            color = activePalette.wallTint.copy(alpha = (1f - sceneFade.value) * 0.72f),
                            topLeft = stageRect.topLeft,
                            size = stageRect.size
                        )
                    }

                    // 2) Draw physical wall-mounted 7-segment LCD clock board above catwalk
                    val geometry = drawUnifiedWallClockPanel(
                        boardRect = boardRect,
                        palette = activePalette,
                        currentTime = currentTime,
                        secondFloat = secondFloat,
                        use24Hour = settings.use24HourFormat,
                        alarm = settings.alarm,
                        weather = weather,
                        tempUnit = settings.tempUnit,
                        digitState = digitState,
                        isAlarmRinging = isAlarmRinging,
                        isAlarmSnoozed = isAlarmSnoozed
                    )

                    // 3) Draw full-width Clock Service Catwalk & Clock Mechanic crew reaching UP
                    //    into the wall clock digits with hooked library ladders and true off-screen entry/exit!
                    val catwalkPx = (computeDioramaPixelSize(stageRect, isUnifiedMode = true) * 0.88f)
                        .coerceIn(1.5f, 14.0f)
                    val catwalkClipBounds = Rect(
                        left = 0f,
                        top = 0f,
                        right = w,
                        bottom = (catwalkFloorY + catwalkPx * 6.5f).coerceAtMost(h)
                    )
                    drawClockMechanicsOverlay(
                        geometry = geometry,
                        floorY = catwalkFloorY,
                        px = catwalkPx,
                        palette = activePalette,
                        digitState = digitState,
                        clipBounds = catwalkClipBounds,
                        drawCatwalkDeck = true,
                        hookedToRail = true
                    )
                }

                ClockLayout.ADAPTIVE_SPLIT -> {
                    val outerPadX = (w * 0.022f).coerceAtLeast(8f)
                    val outerPadY = (h * 0.036f).coerceAtLeast(8f)
                    val splitGap = (w * 0.018f).coerceAtLeast(8f)
                    val contentW = (w - outerPadX * 2f - splitGap).coerceAtLeast(40f)

                    // Left ~55%: Classic tabletop LCD clock panel
                    val leftW = contentW * 0.55f
                    val clockPanelRect = Rect(
                        left = outerPadX,
                        top = outerPadY,
                        right = outerPadX + leftW,
                        bottom = h - outerPadY
                    )

                    // Right ~45%: Framed pixel-art living room diorama + minimalist bottom status pill
                    val dioramaRect = Rect(
                        left = clockPanelRect.right + splitGap,
                        top = outerPadY,
                        right = w - outerPadX,
                        bottom = h - outerPadY
                    )

                    // 1) Draw Left Clock Panel
                    val geometry = drawSplitClockPanel(
                        panelRect = clockPanelRect,
                        palette = activePalette,
                        currentTime = currentTime,
                        secondFloat = secondFloat,
                        use24Hour = settings.use24HourFormat,
                        alarm = settings.alarm,
                        weather = weather,
                        tempUnit = settings.tempUnit,
                        digitState = digitState,
                        isAlarmRinging = isAlarmRinging,
                        isAlarmSnoozed = isAlarmSnoozed
                    )

                    // Clock Mechanic works along a compact industrial service rail flush inside the
                    // bottom floor of the Left Clock Panel, strictly clipped to clockPanelRect!
                    val splitMechPx = (min(clockPanelRect.width, clockPanelRect.height) / 110f)
                        .coerceIn(1.5f, 10.0f)
                    val bezelInset = computeSplitOuterBezelStroke(clockPanelRect) * 0.5f
                    val splitClipBounds = Rect(
                        left = clockPanelRect.left + bezelInset,
                        top = clockPanelRect.top + bezelInset,
                        right = clockPanelRect.right - bezelInset,
                        bottom = clockPanelRect.bottom - bezelInset
                    )
                    val splitCatwalkFloorY = (splitClipBounds.bottom - splitMechPx * 2.4f)
                        .roundToInt()
                        .toFloat()
                    drawClockMechanicsOverlay(
                        geometry = geometry,
                        floorY = splitCatwalkFloorY,
                        px = splitMechPx,
                        palette = activePalette,
                        digitState = digitState,
                        clipBounds = splitClipBounds,
                        drawCatwalkDeck = true,
                        hookedToRail = true
                    )

                    // 2) Draw Right Framed Diorama Pane (cozy camera-follow + cutaway architecture)
                    drawLivingDiorama(
                        stageRect = dioramaRect,
                        buddyState = buddyState,
                        weather = weather,
                        palette = activePalette,
                        isUnifiedMode = false,
                        showStatusPill = true,
                        backlightBoost = backlightBoost,
                        animTimeSec = buddyState.animTimeSec
                    )
                    if (sceneFade.value < 0.995f) {
                        drawRect(
                            color = activePalette.wallTint.copy(alpha = (1f - sceneFade.value) * 0.72f),
                            topLeft = dioramaRect.topLeft,
                            size = dioramaRect.size
                        )
                    }
                    // Symmetric outer bezel + 1px recessed inner bevel matching Left Clock Panel
                    drawMatchingSplitPanelFrame(
                        panelRect = dioramaRect,
                        referenceRect = clockPanelRect,
                        palette = activePalette
                    )
                }
            }
        }

        // Tap-to-Reveal Auto-Hiding Top Monochrome LCD Control Strip (zero chrome at rest!)
        AnimatedVisibility(
            visible = hudVisible,
            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(tween(220)),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(tween(280)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp, start = 16.dp, end = 16.dp)
        ) {
            FloatingLcdTopHud(
                palette = activePalette,
                layout = settings.layout,
                themeMode = settings.themeMode,
                isAlarmRinging = isAlarmRinging,
                isAlarmSnoozed = isAlarmSnoozed,
                backlightActive = backlightActive,
                compact = isCompactWidth,
                onToggleLayout = {
                    hudInteractionNonce++
                    onToggleLayout()
                },
                onToggleTheme = {
                    hudInteractionNonce++
                    onToggleTheme()
                },
                onLightOrSnooze = {
                    hudInteractionNonce++
                    if (isAlarmRinging) {
                        onSnoozeAlarm()
                    } else {
                        backlightNonce++
                    }
                },
                onDismissSnoozedAlarm = {
                    hudInteractionNonce++
                    onDismissAlarm()
                },
                onOpenSettings = {
                    hudVisible = false
                    onOpenSettings()
                }
            )
        }

        // Demo Time Scrubber Indicator (ONLY shown when user is actively previewing a simulated time)
        AnimatedVisibility(
            visible = isSimulatedTime && !isAlarmRinging,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, bottom = 10.dp)
        ) {
            val demoTimeStr = String.format(
                Locale.US,
                "%02d:%02d",
                currentTime.hour,
                currentTime.minute
            )
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = activePalette.clockPanelBg.copy(alpha = 0.94f),
                border = BorderStroke(1.2.dp, activePalette.inkPrimary),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onExitSimulation() }
            ) {
                Text(
                    text = "DEMO $demoTimeStr · TAP FOR LIVE",
                    color = activePalette.inkPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // Crisp High-Contrast Monochrome LCD Alarm Ringing Overlay (Large SNOOZE + DISMISS buttons)
        AnimatedVisibility(
            visible = isAlarmRinging,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(tween(240)),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(240)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            AlarmRingingOverlay(
                palette = activePalette,
                snoozeMinutes = settings.alarm.snoozeMinutes,
                onSnooze = onSnoozeAlarm,
                onDismiss = onDismissAlarm
            )
        }
    }
}

@Composable
private fun FloatingLcdTopHud(
    palette: LcdPalette,
    layout: ClockLayout,
    themeMode: ClockThemeMode,
    isAlarmRinging: Boolean,
    isAlarmSnoozed: Boolean,
    backlightActive: Boolean,
    compact: Boolean,
    onToggleLayout: () -> Unit,
    onToggleTheme: () -> Unit,
    onLightOrSnooze: () -> Unit,
    onDismissSnoozedAlarm: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = palette.clockPanelBg.copy(alpha = 0.95f),
        border = BorderStroke(1.5.dp, palette.inkPrimary),
        shadowElevation = if (palette.isNight) 0.dp else 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LcdTwoOptionSlider(
                selectedRight = layout == ClockLayout.UNIFIED_LCD,
                leftLabel = "SPLIT",
                rightLabel = "UNIFIED",
                onSelectRight = { selectUnified ->
                    if (selectUnified != (layout == ClockLayout.UNIFIED_LCD)) {
                        onToggleLayout()
                    }
                },
                palette = palette,
                modifier = Modifier.width(if (compact) 114.dp else 132.dp),
                compact = true
            )

            LcdTwoOptionSlider(
                selectedRight = themeMode == ClockThemeMode.NIGHT_GLOW,
                leftLabel = "DAY",
                rightLabel = "NIGHT",
                onSelectRight = { selectNight ->
                    if (selectNight != (themeMode == ClockThemeMode.NIGHT_GLOW)) {
                        onToggleTheme()
                    }
                },
                palette = palette,
                modifier = Modifier.width(if (compact) 96.dp else 112.dp),
                compact = true
            )

            HudChipButton(
                palette = palette,
                icon = if (isAlarmRinging) Icons.Outlined.Snooze else Icons.Outlined.WbSunny,
                label = if (isAlarmRinging) "SNOOZE" else "LIGHT",
                compact = compact,
                highlighted = backlightActive || isAlarmRinging,
                onClick = onLightOrSnooze
            )

            if (isAlarmSnoozed && !isAlarmRinging) {
                HudChipButton(
                    palette = palette,
                    icon = Icons.Outlined.AlarmOff,
                    label = "STOP",
                    compact = compact,
                    highlighted = true,
                    onClick = onDismissSnoozedAlarm
                )
            }

            HudChipButton(
                palette = palette,
                icon = Icons.Outlined.Settings,
                label = if (compact) "" else "SETTINGS",
                compact = compact,
                highlighted = false,
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun HudChipButton(
    palette: LcdPalette,
    icon: ImageVector,
    label: String,
    compact: Boolean,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val bgColor = if (highlighted) palette.inkPrimary else palette.background
    val fgColor = if (highlighted) palette.background else palette.inkPrimary

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .border(1.dp, palette.borderStroke, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 8.dp else 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label.ifBlank { "Settings" },
            tint = fgColor,
            modifier = Modifier.size(16.dp)
        )
        if (label.isNotBlank()) {
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                color = fgColor,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.8.sp
            )
        }
    }
}

@Composable
private fun AlarmRingingOverlay(
    palette: LcdPalette,
    snoozeMinutes: Int,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "alarmPulse")
    val borderAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alarmBorderAlpha"
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.clockPanelBg.copy(alpha = 0.96f),
        border = BorderStroke(2.dp, palette.inkPrimary.copy(alpha = borderAlpha)),
        shadowElevation = if (palette.isNight) 0.dp else 8.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.NotificationsActive,
                contentDescription = "Alarm ringing",
                tint = palette.inkPrimary,
                modifier = Modifier.size(22.dp)
            )

            // Large tactile SNOOZE button
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.inkPrimary)
                    .clickable(onClick = onSnooze)
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Snooze,
                        contentDescription = null,
                        tint = palette.background,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "SNOOZE ${snoozeMinutes}M",
                        color = palette.background,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        letterSpacing = 1.0.sp
                    )
                }
            }

            // Large tactile DISMISS button
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.background)
                    .border(1.5.dp, palette.inkPrimary, RoundedCornerShape(8.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.AlarmOff,
                        contentDescription = null,
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "DISMISS",
                        color = palette.inkPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        letterSpacing = 1.0.sp
                    )
                }
            }
        }
    }
}
