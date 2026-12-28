package com.clockmate.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clockmate.app.ui.theme.LcdPalette
import kotlin.math.roundToInt

/**
 * Tactile monochrome LCD horizontal sliding switch (OFF <-> ON).
 * Supports both smooth horizontal drag gestures (snapping at 0.5f on release)
 * and tap-to-toggle.
 */
@Composable
fun LcdSliderSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    palette: LcdPalette,
    modifier: Modifier = Modifier,
    offLabel: String = "OFF",
    onLabel: String = "ON",
    compact: Boolean = false
) {
    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)

    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(if (checked) 1f else 0f) }
    var innerWidthPx by remember { mutableFloatStateOf(1f) }

    val targetProgress = if (isDragging) dragProgress else if (checked) 1f else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (isDragging) {
            snap()
        } else {
            spring(
                dampingRatio = 0.78f,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "LcdSliderSwitchProgress"
    )
    val progress = if (isDragging) dragProgress else animatedProgress

    val trackHeight = if (compact) 26.dp else 30.dp
    val defaultWidth = if (compact) 78.dp else 94.dp
    val cornerRadius = if (compact) 6.dp else 7.dp
    val thumbCornerRadius = if (compact) 4.dp else 5.dp
    val trackPadding = 2.5.dp
    val labelFontSize = if (compact) 9.sp else 10.sp

    val trackBg = lerp(palette.tone1, palette.tone2, progress * 0.65f)
    val trackBorder = lerp(palette.tone3, palette.tone4, 0.35f + progress * 0.65f)
    val leftTextColor = lerp(palette.tone0, palette.tone3, progress)
    val rightTextColor = lerp(palette.tone3, palette.tone0, progress)

    Box(
        modifier = modifier
            .width(defaultWidth)
            .height(trackHeight)
            .clip(RoundedCornerShape(cornerRadius))
            .background(trackBg)
            .border(1.5.dp, trackBorder, RoundedCornerShape(cornerRadius))
            .semantics {
                role = Role.Switch
                stateDescription = if (checked) onLabel else offLabel
            }
            .pointerInput(Unit) {
                detectTapGestures {
                    currentOnCheckedChange(!currentChecked)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        dragProgress = if (currentChecked) 1f else 0f
                    },
                    onDragEnd = {
                        val nextChecked = dragProgress >= 0.5f
                        isDragging = false
                        if (nextChecked != currentChecked) {
                            currentOnCheckedChange(nextChecked)
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val travelPx = (innerWidthPx * 0.5f).coerceAtLeast(1f)
                        dragProgress = (dragProgress + dragAmount / travelPx).coerceIn(0f, 1f)
                    }
                )
            }
            .padding(trackPadding)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { innerWidthPx = it.width.toFloat().coerceAtLeast(1f) }
        ) {
            val halfWidth = maxWidth / 2f
            val travelPx = (constraints.maxWidth / 2f).coerceAtLeast(0f)

            // Sliding solid LCD thumb with subtle inverted grip ticks.
            Box(
                modifier = Modifier
                    .offset { IntOffset((travelPx * progress).roundToInt(), 0) }
                    .width(halfWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(thumbCornerRadius))
                    .background(palette.tone4)
                    .padding(horizontal = if (compact) 3.dp else 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ThumbGripTick(color = palette.tone0.copy(alpha = 0.45f), compact = compact)
                    ThumbGripTick(color = palette.tone0.copy(alpha = 0.45f), compact = compact)
                }
            }

            // Static dual-half labels that crossfade cleanly as the thumb slides behind them.
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = offLabel,
                        color = leftTextColor,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = labelFontSize,
                        letterSpacing = 0.4.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = onLabel,
                        color = rightTextColor,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = labelFontSize,
                        letterSpacing = 0.4.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Tactile monochrome LCD 2-way horizontal sliding pill switch
 * (e.g. SPLIT <-> UNIFIED, DAY <-> NIGHT, AMBER <-> GREEN, 12H <-> 24H, °C <-> °F).
 * Supports both smooth horizontal drag gestures (snapping at 0.5f on release)
 * and tap selection on either side.
 */
@Composable
fun LcdTwoOptionSlider(
    selectedRight: Boolean,
    leftLabel: String,
    rightLabel: String,
    onSelectRight: (Boolean) -> Unit,
    palette: LcdPalette,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val currentSelectedRight by rememberUpdatedState(selectedRight)
    val currentOnSelectRight by rememberUpdatedState(onSelectRight)

    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(if (selectedRight) 1f else 0f) }
    var innerWidthPx by remember { mutableFloatStateOf(1f) }

    val targetProgress = if (isDragging) dragProgress else if (selectedRight) 1f else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (isDragging) {
            snap()
        } else {
            spring(
                dampingRatio = 0.78f,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "LcdTwoOptionSliderProgress"
    )
    val progress = if (isDragging) dragProgress else animatedProgress

    val trackHeight = if (compact) 28.dp else 34.dp
    val defaultWidth = if (compact) 132.dp else 172.dp
    val cornerRadius = if (compact) 7.dp else 8.dp
    val thumbCornerRadius = if (compact) 4.5.dp else 5.5.dp
    val trackPadding = if (compact) 2.5.dp else 3.dp
    val labelFontSize = if (compact) 9.5.sp else 11.sp

    val trackBg = palette.tone1
    val trackBorder = lerp(palette.tone2, palette.tone4, 0.55f)
    val leftTextColor = lerp(palette.tone0, palette.tone3, progress)
    val rightTextColor = lerp(palette.tone3, palette.tone0, progress)

    Box(
        modifier = modifier
            .width(defaultWidth)
            .height(trackHeight)
            .clip(RoundedCornerShape(cornerRadius))
            .background(trackBg)
            .border(1.5.dp, trackBorder, RoundedCornerShape(cornerRadius))
            .semantics {
                role = Role.Switch
                stateDescription = if (selectedRight) rightLabel else leftLabel
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val tappedRight = offset.x >= size.width / 2f
                    val nextRight = if (compact && tappedRight == currentSelectedRight) {
                        !currentSelectedRight
                    } else {
                        tappedRight
                    }
                    if (nextRight != currentSelectedRight) {
                        currentOnSelectRight(nextRight)
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        dragProgress = if (currentSelectedRight) 1f else 0f
                    },
                    onDragEnd = {
                        val nextRight = dragProgress >= 0.5f
                        isDragging = false
                        if (nextRight != currentSelectedRight) {
                            currentOnSelectRight(nextRight)
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val travelPx = (innerWidthPx * 0.5f).coerceAtLeast(1f)
                        dragProgress = (dragProgress + dragAmount / travelPx).coerceIn(0f, 1f)
                    }
                )
            }
            .padding(trackPadding)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { innerWidthPx = it.width.toFloat().coerceAtLeast(1f) }
        ) {
            val halfWidth = maxWidth / 2f
            val travelPx = (constraints.maxWidth / 2f).coerceAtLeast(0f)

            // Sliding active thumb with subtle tactile grip ticks on both edges.
            Box(
                modifier = Modifier
                    .offset { IntOffset((travelPx * progress).roundToInt(), 0) }
                    .width(halfWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(thumbCornerRadius))
                    .background(palette.tone4)
                    .padding(horizontal = if (compact) 3.dp else 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ThumbGripTick(color = palette.tone0.copy(alpha = 0.4f), compact = compact)
                    ThumbGripTick(color = palette.tone0.copy(alpha = 0.4f), compact = compact)
                }
            }

            // Left and right option labels crossfading smoothly with the sliding thumb.
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = if (compact) 6.dp else 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = leftLabel,
                        color = leftTextColor,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = labelFontSize,
                        letterSpacing = 0.3.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = if (compact) 6.dp else 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = rightLabel,
                        color = rightTextColor,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = labelFontSize,
                        letterSpacing = 0.3.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ThumbGripTick(
    color: Color,
    compact: Boolean
) {
    Box(
        modifier = Modifier
            .width(1.5.dp)
            .height(if (compact) 8.dp else 10.dp)
            .clip(RoundedCornerShape(1.dp))
            .background(color)
    )
}
