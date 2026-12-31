package com.clockmate.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.clockmate.app.model.AlarmConfig
import com.clockmate.app.model.BreakWindow
import com.clockmate.app.model.ClockLayout
import com.clockmate.app.model.ClockSettings
import com.clockmate.app.model.ClockThemeMode
import com.clockmate.app.model.DailySchedule
import com.clockmate.app.model.FocusTimerState
import com.clockmate.app.model.NightGlowTint
import com.clockmate.app.model.RenderStyle
import com.clockmate.app.model.TempUnit
import com.clockmate.app.model.TimeOfDay
import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.model.WeatherState
import com.clockmate.app.ui.components.LcdSliderSwitch
import com.clockmate.app.ui.components.LcdTwoOptionSlider
import com.clockmate.app.ui.theme.LcdPalette
import com.clockmate.app.ui.theme.resolveLcdPalette
import com.clockmate.app.weather.OpenMeteoClient
import java.util.Locale
import kotlin.math.roundToInt

private data class TimePickerTarget(
    val title: String,
    val initial: TimeOfDay,
    val onConfirm: (TimeOfDay) -> Unit
)

@Composable
fun SettingsScreen(
    settings: ClockSettings,
    effectiveThemeMode: ClockThemeMode,
    weather: WeatherState,
    citySearchResults: List<OpenMeteoClient.CityResult>,
    isSearchingCity: Boolean,
    simulatedMinuteOfDay: Int?,
    simulatedWeather: WeatherCondition?,
    currentLiveMinuteOfDay: Int,
    buddyStatusLabel: String,
    onBack: () -> Unit,
    onPreviewMechanic: (multiDigit: Boolean) -> Unit,
    onTestAlarm: () -> Unit,
    onUpdateAlarm: (AlarmConfig) -> Unit,
    onSetLayout: (ClockLayout) -> Unit,
    onSetThemeMode: (ClockThemeMode) -> Unit,
    onSetAutoNightGlow: (Boolean) -> Unit,
    onSetNightGlowTint: (NightGlowTint) -> Unit,
    onSetUse24HourFormat: (Boolean) -> Unit,
    onSetDimWhenUnplugged: (Boolean) -> Unit,
    onSetTempUnit: (TempUnit) -> Unit,
    onSetManualTempCelsius: (Double) -> Unit,
    onSearchCities: (String) -> Unit,
    onClearCitySearch: () -> Unit,
    onSelectCity: (OpenMeteoClient.CityResult) -> Unit,
    onRefreshWeather: () -> Unit,
    onUpdateSchedule: ((DailySchedule) -> DailySchedule) -> Unit,
    onSetSimulatedMinuteOfDay: (Int?) -> Unit,
    onClearSimulation: () -> Unit,
    onSetSimulatedWeather: (WeatherCondition?) -> Unit,
    onPreviewSimulationOnClock: () -> Unit,
    focusState: FocusTimerState = FocusTimerState(),
    onSetRenderStyle: (RenderStyle) -> Unit = {},
    onSetParallaxEnabled: (Boolean) -> Unit = {},
    onSetAmbientSoundEnabled: (Boolean) -> Unit = {},
    onSetAmbientSoundVolume: (Float) -> Unit = {},
    onSetFocusDurationMinutes: (Int) -> Unit = {},
    onStartOrToggleFocus: () -> Unit = {},
    onResetFocus: () -> Unit = {}
) {
    val palette = remember(effectiveThemeMode, settings.nightGlowTint) {
        resolveLcdPalette(
            mode = effectiveThemeMode,
            nightTint = settings.nightGlowTint,
            backlightBoost = 0f,
            unpluggedDimFactor = 1f
        )
    }

    var activeTimePicker by remember { mutableStateOf<TimePickerTarget?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SettingsTopBar(
                palette = palette,
                onBack = onBack,
                onPreviewMechanic = onPreviewMechanic,
                onTestAlarm = onTestAlarm
            )

            HorizontalDivider(thickness = 1.5.dp, color = palette.borderStroke)

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                val isTwoColumn = maxWidth >= 560.dp
                val scrollState = rememberScrollState()

                Column(
                    modifier = Modifier
                        .widthIn(max = 1120.dp)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (isTwoColumn) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                AlarmCard(
                                    palette = palette,
                                    alarm = settings.alarm,
                                    use24Hour = settings.use24HourFormat,
                                    onUpdateAlarm = onUpdateAlarm,
                                    onPickTime = {
                                        activeTimePicker = TimePickerTarget(
                                            title = "ALARM TIME",
                                            initial = settings.alarm.time,
                                            onConfirm = { picked ->
                                                onUpdateAlarm(settings.alarm.copy(time = picked))
                                            }
                                        )
                                    }
                                )
                                DisplayCard(
                                    palette = palette,
                                    settings = settings,
                                    effectiveThemeMode = effectiveThemeMode,
                                    weather = weather,
                                    onSetRenderStyle = onSetRenderStyle,
                                    onSetParallaxEnabled = onSetParallaxEnabled,
                                    onSetLayout = onSetLayout,
                                    onSetThemeMode = onSetThemeMode,
                                    onSetAutoNightGlow = onSetAutoNightGlow,
                                    onSetNightGlowTint = onSetNightGlowTint,
                                    onSetUse24HourFormat = onSetUse24HourFormat,
                                    onSetDimWhenUnplugged = onSetDimWhenUnplugged
                                )
                                FocusAndAmbienceCard(
                                    palette = palette,
                                    settings = settings,
                                    focusState = focusState,
                                    onSetFocusDurationMinutes = onSetFocusDurationMinutes,
                                    onStartOrToggleFocus = onStartOrToggleFocus,
                                    onResetFocus = onResetFocus,
                                    onSetAmbientSoundEnabled = onSetAmbientSoundEnabled,
                                    onSetAmbientSoundVolume = onSetAmbientSoundVolume
                                )
                                WeatherTempCard(
                                    palette = palette,
                                    settings = settings,
                                    weather = weather,
                                    citySearchResults = citySearchResults,
                                    isSearchingCity = isSearchingCity,
                                    onSetTempUnit = onSetTempUnit,
                                    onSetManualTempCelsius = onSetManualTempCelsius,
                                    onSearchCities = onSearchCities,
                                    onClearCitySearch = onClearCitySearch,
                                    onSelectCity = onSelectCity,
                                    onRefreshWeather = onRefreshWeather
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1.06f),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                DailyScheduleCard(
                                    palette = palette,
                                    schedule = settings.schedule,
                                    use24Hour = settings.use24HourFormat,
                                    onUpdateSchedule = onUpdateSchedule,
                                    onOpenTimePicker = { activeTimePicker = it }
                                )
                                TimeScrubberDemoCard(
                                    palette = palette,
                                    schedule = settings.schedule,
                                    use24Hour = settings.use24HourFormat,
                                    simulatedMinuteOfDay = simulatedMinuteOfDay,
                                    simulatedWeather = simulatedWeather,
                                    currentLiveMinuteOfDay = currentLiveMinuteOfDay,
                                    buddyStatusLabel = buddyStatusLabel,
                                    onSetSimulatedMinuteOfDay = onSetSimulatedMinuteOfDay,
                                    onClearSimulation = onClearSimulation,
                                    onSetSimulatedWeather = onSetSimulatedWeather,
                                    onPreviewSimulationOnClock = onPreviewSimulationOnClock
                                )
                            }
                        }
                    } else {
                        AlarmCard(
                            palette = palette,
                            alarm = settings.alarm,
                            use24Hour = settings.use24HourFormat,
                            onUpdateAlarm = onUpdateAlarm,
                            onPickTime = {
                                activeTimePicker = TimePickerTarget(
                                    title = "ALARM TIME",
                                    initial = settings.alarm.time,
                                    onConfirm = { picked ->
                                        onUpdateAlarm(settings.alarm.copy(time = picked))
                                    }
                                )
                            }
                        )
                        DisplayCard(
                            palette = palette,
                            settings = settings,
                            effectiveThemeMode = effectiveThemeMode,
                            weather = weather,
                            onSetRenderStyle = onSetRenderStyle,
                            onSetParallaxEnabled = onSetParallaxEnabled,
                            onSetLayout = onSetLayout,
                            onSetThemeMode = onSetThemeMode,
                            onSetAutoNightGlow = onSetAutoNightGlow,
                            onSetNightGlowTint = onSetNightGlowTint,
                            onSetUse24HourFormat = onSetUse24HourFormat,
                            onSetDimWhenUnplugged = onSetDimWhenUnplugged
                        )
                        FocusAndAmbienceCard(
                            palette = palette,
                            settings = settings,
                            focusState = focusState,
                            onSetFocusDurationMinutes = onSetFocusDurationMinutes,
                            onStartOrToggleFocus = onStartOrToggleFocus,
                            onResetFocus = onResetFocus,
                            onSetAmbientSoundEnabled = onSetAmbientSoundEnabled,
                            onSetAmbientSoundVolume = onSetAmbientSoundVolume
                        )
                        WeatherTempCard(
                            palette = palette,
                            settings = settings,
                            weather = weather,
                            citySearchResults = citySearchResults,
                            isSearchingCity = isSearchingCity,
                            onSetTempUnit = onSetTempUnit,
                            onSetManualTempCelsius = onSetManualTempCelsius,
                            onSearchCities = onSearchCities,
                            onClearCitySearch = onClearCitySearch,
                            onSelectCity = onSelectCity,
                            onRefreshWeather = onRefreshWeather
                        )
                        DailyScheduleCard(
                            palette = palette,
                            schedule = settings.schedule,
                            use24Hour = settings.use24HourFormat,
                            onUpdateSchedule = onUpdateSchedule,
                            onOpenTimePicker = { activeTimePicker = it }
                        )
                        TimeScrubberDemoCard(
                            palette = palette,
                            schedule = settings.schedule,
                            use24Hour = settings.use24HourFormat,
                            simulatedMinuteOfDay = simulatedMinuteOfDay,
                            simulatedWeather = simulatedWeather,
                            currentLiveMinuteOfDay = currentLiveMinuteOfDay,
                            buddyStatusLabel = buddyStatusLabel,
                            onSetSimulatedMinuteOfDay = onSetSimulatedMinuteOfDay,
                            onClearSimulation = onClearSimulation,
                            onSetSimulatedWeather = onSetSimulatedWeather,
                            onPreviewSimulationOnClock = onPreviewSimulationOnClock
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }

        activeTimePicker?.let { target ->
            LcdTimePickerDialog(
                palette = palette,
                title = target.title,
                initial = target.initial,
                use24Hour = settings.use24HourFormat,
                onDismiss = { activeTimePicker = null },
                onConfirm = { picked ->
                    target.onConfirm(picked)
                    activeTimePicker = null
                }
            )
        }
    }
}

@Composable
private fun SettingsTopBar(
    palette: LcdPalette,
    onBack: () -> Unit,
    onPreviewMechanic: (multiDigit: Boolean) -> Unit,
    onTestAlarm: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.clockPanelBg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.background)
                .border(1.5.dp, palette.borderStroke, RoundedCornerShape(8.dp))
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back to clock",
                tint = palette.inkPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        Text(
            text = "CLOCK & ROUTINE SETTINGS",
            color = palette.inkPrimary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            letterSpacing = 0.8.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TopActionPill(
                palette = palette,
                icon = Icons.Rounded.Build,
                label = "PREVIEW MECHANIC",
                filled = true,
                onClick = { onPreviewMechanic(false) }
            )
            TopActionPill(
                palette = palette,
                icon = Icons.Rounded.Groups,
                label = "2-CREW TEST",
                filled = false,
                onClick = { onPreviewMechanic(true) }
            )
            TopActionPill(
                palette = palette,
                icon = Icons.Rounded.Alarm,
                label = "TEST ALARM",
                filled = false,
                onClick = onTestAlarm
            )
        }
    }
}

@Composable
private fun TopActionPill(
    palette: LcdPalette,
    icon: ImageVector,
    label: String,
    filled: Boolean,
    onClick: () -> Unit
) {
    val bg = if (filled) palette.inkPrimary else palette.background
    val fg = if (filled) palette.background else palette.inkPrimary
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .border(1.5.dp, if (filled) palette.inkPrimary else palette.borderStroke, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            color = fg,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 0.4.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun LcdSectionCard(
    palette: LcdPalette,
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = palette.clockPanelBg,
        border = BorderStroke(1.5.dp, palette.borderStroke)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    color = palette.inkPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.sp,
                    letterSpacing = 1.2.sp
                )
                trailing?.invoke()
            }
            HorizontalDivider(thickness = 1.dp, color = palette.borderStroke)
            content()
        }
    }
}

@Composable
private fun AlarmCard(
    palette: LcdPalette,
    alarm: AlarmConfig,
    use24Hour: Boolean,
    onUpdateAlarm: (AlarmConfig) -> Unit,
    onPickTime: () -> Unit
) {
    LcdSectionCard(
        palette = palette,
        title = "ALARM",
        trailing = {
            LcdSliderSwitch(
                checked = alarm.enabled,
                onCheckedChange = { onUpdateAlarm(alarm.copy(enabled = it)) },
                palette = palette,
                compact = true
            )
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "ALARM TIME",
                    color = palette.inkSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (alarm.enabled) "Daily wake chime armed" else "Alarm muted",
                    color = palette.inkSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LcdSmallStepButton(
                    palette = palette,
                    label = "-5m",
                    onClick = { onUpdateAlarm(alarm.copy(time = alarm.time.shiftMinutes(-5))) }
                )
                LcdTimePill(
                    palette = palette,
                    time = alarm.time,
                    use24Hour = use24Hour,
                    emphasized = alarm.enabled,
                    onClick = onPickTime
                )
                LcdSmallStepButton(
                    palette = palette,
                    label = "+5m",
                    onClick = { onUpdateAlarm(alarm.copy(time = alarm.time.shiftMinutes(5))) }
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "SNOOZE DURATION",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            LcdSegmentedControl(
                palette = palette,
                options = listOf(5 to "5 MIN", 10 to "10 MIN", 15 to "15 MIN"),
                selected = alarm.snoozeMinutes,
                onSelect = { onUpdateAlarm(alarm.copy(snoozeMinutes = it)) }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LcdToggleRow(
                palette = palette,
                label = "Chime",
                checked = alarm.chimeEnabled,
                onCheckedChange = { onUpdateAlarm(alarm.copy(chimeEnabled = it)) },
                compact = true,
                modifier = Modifier.weight(1f)
            )
            LcdToggleRow(
                palette = palette,
                label = "Vibrate",
                checked = alarm.vibrate,
                onCheckedChange = { onUpdateAlarm(alarm.copy(vibrate = it)) },
                compact = true,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DisplayCard(
    palette: LcdPalette,
    settings: ClockSettings,
    effectiveThemeMode: ClockThemeMode,
    weather: WeatherState,
    onSetRenderStyle: (RenderStyle) -> Unit,
    onSetParallaxEnabled: (Boolean) -> Unit,
    onSetLayout: (ClockLayout) -> Unit,
    onSetThemeMode: (ClockThemeMode) -> Unit,
    onSetAutoNightGlow: (Boolean) -> Unit,
    onSetNightGlowTint: (NightGlowTint) -> Unit,
    onSetUse24HourFormat: (Boolean) -> Unit,
    onSetDimWhenUnplugged: (Boolean) -> Unit
) {
    val sunriseTime = TimeOfDay(weather.sunriseMinuteOfDay / 60, weather.sunriseMinuteOfDay % 60)
    val sunsetTime = TimeOfDay(weather.sunsetMinuteOfDay / 60, weather.sunsetMinuteOfDay % 60)
    val sunriseLabel = formatTimeLabel(sunriseTime, settings.use24HourFormat)
    val sunsetLabel = formatTimeLabel(sunsetTime, settings.use24HourFormat)

    LcdSectionCard(palette = palette, title = "DISPLAY") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "VISUAL ENGINE",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            LcdTwoOptionSlider(
                selectedRight = settings.renderStyle == RenderStyle.CLASSIC_2D_LCD,
                leftLabel = "3D MODERN",
                rightLabel = "2D PIXEL",
                onSelectRight = { isClassic2d ->
                    onSetRenderStyle(if (isClassic2d) RenderStyle.CLASSIC_2D_LCD else RenderStyle.MODERN_3D)
                },
                palette = palette,
                modifier = Modifier.fillMaxWidth()
            )
        }

        LcdToggleRow(
            palette = palette,
            label = "3D Parallax Tilt / Drag",
            subtitle = "Subtle gyroscope & touch-drag camera depth",
            checked = settings.parallaxEnabled,
            onCheckedChange = onSetParallaxEnabled
        )

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "LAYOUT",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            LcdTwoOptionSlider(
                selectedRight = settings.layout == ClockLayout.UNIFIED_LCD,
                leftLabel = "SPLIT",
                rightLabel = "UNIFIED",
                onSelectRight = { isUnified ->
                    onSetLayout(if (isUnified) ClockLayout.UNIFIED_LCD else ClockLayout.ADAPTIVE_SPLIT)
                },
                palette = palette,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "THEME",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            LcdTwoOptionSlider(
                selectedRight = effectiveThemeMode == ClockThemeMode.NIGHT_GLOW,
                leftLabel = "DAY",
                rightLabel = "NIGHT",
                onSelectRight = { isNight ->
                    onSetThemeMode(if (isNight) ClockThemeMode.NIGHT_GLOW else ClockThemeMode.DAY_LCD)
                },
                palette = palette,
                modifier = Modifier.fillMaxWidth()
            )
        }

        LcdToggleRow(
            palette = palette,
            label = "Auto Sunrise / Sunset",
            subtitle = "Sunrise $sunriseLabel · Sunset $sunsetLabel",
            checked = settings.autoNightGlowAtBedtime,
            onCheckedChange = onSetAutoNightGlow
        )

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "NIGHT GLOW TINT",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            LcdTwoOptionSlider(
                selectedRight = settings.nightGlowTint == NightGlowTint.RETRO_GREEN,
                leftLabel = "AMBER",
                rightLabel = "GREEN",
                onSelectRight = { isGreen ->
                    onSetNightGlowTint(if (isGreen) NightGlowTint.RETRO_GREEN else NightGlowTint.WARM_AMBER)
                },
                palette = palette,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "CLOCK FORMAT",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            LcdTwoOptionSlider(
                selectedRight = settings.use24HourFormat,
                leftLabel = "12H",
                rightLabel = "24H",
                onSelectRight = onSetUse24HourFormat,
                palette = palette,
                modifier = Modifier.fillMaxWidth()
            )
        }

        LcdToggleRow(
            palette = palette,
            label = "Dim When Unplugged",
            checked = settings.dimWhenUnplugged,
            onCheckedChange = onSetDimWhenUnplugged
        )
    }
}

@Composable
private fun FocusAndAmbienceCard(
    palette: LcdPalette,
    settings: ClockSettings,
    focusState: FocusTimerState,
    onSetFocusDurationMinutes: (Int) -> Unit,
    onStartOrToggleFocus: () -> Unit,
    onResetFocus: () -> Unit,
    onSetAmbientSoundEnabled: (Boolean) -> Unit,
    onSetAmbientSoundVolume: (Float) -> Unit
) {
    val volumePct = (settings.ambientSoundVolume.coerceIn(0f, 1f) * 100f).roundToInt()
    val focusCountdownStr = String.format(
        Locale.US,
        "%02d:%02d",
        (focusState.remainingSeconds.coerceAtLeast(0)) / 60,
        (focusState.remainingSeconds.coerceAtLeast(0)) % 60
    )

    LcdSectionCard(
        palette = palette,
        title = "FOCUS & AMBIENCE",
        trailing = if (focusState.isActive) {
            {
                Text(
                    text = if (focusState.isPaused) "PAUSED $focusCountdownStr" else "ACTIVE $focusCountdownStr",
                    color = palette.inkPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 10.sp,
                    letterSpacing = 0.6.sp
                )
            }
        } else {
            null
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "FOCUS SESSION",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            LcdSegmentedControl(
                palette = palette,
                options = listOf(15 to "15 MIN", 25 to "25 MIN", 45 to "45 MIN"),
                selected = settings.focusDurationMinutes,
                onSelect = onSetFocusDurationMinutes
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val primaryLabel = when {
                    !focusState.isActive -> "START FOCUS"
                    focusState.isPaused -> "RESUME ($focusCountdownStr)"
                    else -> "PAUSE ($focusCountdownStr)"
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.inkPrimary)
                        .clickable(onClick = onStartOrToggleFocus)
                        .padding(vertical = 9.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = primaryLabel,
                        color = palette.background,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.sp,
                        letterSpacing = 0.7.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (focusState.isActive) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.background)
                            .border(1.5.dp, palette.borderStroke, RoundedCornerShape(8.dp))
                            .clickable(onClick = onResetFocus)
                            .padding(vertical = 9.dp, horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "RESET",
                            color = palette.inkPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 0.6.sp
                        )
                    }
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = palette.borderStroke)

        LcdToggleRow(
            palette = palette,
            label = "Ambient Soundscape",
            subtitle = "Procedural room tone, ADV 160 commute & rain",
            checked = settings.ambientSoundEnabled,
            onCheckedChange = onSetAmbientSoundEnabled
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "AMBIENT VOLUME",
                    color = palette.inkSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$volumePct%",
                    color = palette.inkPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Slider(
                value = settings.ambientSoundVolume.coerceIn(0f, 1f),
                onValueChange = onSetAmbientSoundVolume,
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = palette.inkPrimary,
                    activeTrackColor = palette.inkPrimary,
                    inactiveTrackColor = palette.borderStroke
                )
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(palette.background)
                .border(1.dp, palette.borderStroke, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Charging Stand Mode: Enable 'ClockMate 3D Clock' in Android Settings → Display → Screen Saver.",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                lineHeight = 14.sp
            )
        }
    }
}

@Composable
private fun WeatherTempCard(
    palette: LcdPalette,
    settings: ClockSettings,
    weather: WeatherState,
    citySearchResults: List<OpenMeteoClient.CityResult>,
    isSearchingCity: Boolean,
    onSetTempUnit: (TempUnit) -> Unit,
    onSetManualTempCelsius: (Double) -> Unit,
    onSearchCities: (String) -> Unit,
    onClearCitySearch: () -> Unit,
    onSelectCity: (OpenMeteoClient.CityResult) -> Unit,
    onRefreshWeather: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val unitSymbol = if (settings.tempUnit == TempUnit.CELSIUS) "°C" else "°F"
    val liveTempFormatted = String.format(
        Locale.US,
        "%.1f%s",
        weather.displayTemperature(settings.tempUnit),
        unitSymbol
    )
    val manualDisplayTemp = if (settings.tempUnit == TempUnit.CELSIUS) {
        settings.manualTempCelsius
    } else {
        settings.manualTempCelsius * 9.0 / 5.0 + 32.0
    }
    val manualTempFormatted = String.format(Locale.US, "%.1f%s", manualDisplayTemp, unitSymbol)

    LcdSectionCard(
        palette = palette,
        title = "WEATHER TEMP",
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${weather.cityName.uppercase(Locale.US)} · $liveTempFormatted",
                    color = palette.inkSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.background)
                        .border(1.dp, palette.borderStroke, RoundedCornerShape(6.dp))
                        .clickable(onClick = onRefreshWeather),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh weather",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.background)
                    .border(1.5.dp, palette.borderStroke, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = palette.inkSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search city (e.g. Manila, Tokyo)...",
                            color = palette.inkSecondary.copy(alpha = 0.7f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = palette.inkPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(palette.inkPrimary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (query.isNotBlank()) onSearchCities(query.trim())
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = palette.inkSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable {
                                query = ""
                                onClearCitySearch()
                            }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.inkPrimary)
                    .clickable {
                        if (query.isNotBlank()) onSearchCities(query.trim())
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isSearchingCity) "..." else "FIND",
                    color = palette.background,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
        }

        if (citySearchResults.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.background)
                    .border(1.dp, palette.borderStroke, RoundedCornerShape(8.dp))
            ) {
                citySearchResults.forEachIndexed { index, city ->
                    val subtitle = listOfNotNull(city.admin1?.takeIf { it.isNotBlank() }, city.country)
                        .joinToString(", ")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectCity(city)
                                query = ""
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = city.name,
                                color = palette.inkPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            if (subtitle.isNotEmpty()) {
                                Text(
                                    text = subtitle,
                                    color = palette.inkSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            }
                        }
                        Text(
                            text = "SELECT",
                            color = palette.inkPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                    if (index < citySearchResults.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = palette.borderStroke)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(0.85f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "UNIT",
                    color = palette.inkSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                LcdTwoOptionSlider(
                    selectedRight = settings.tempUnit == TempUnit.FAHRENHEIT,
                    leftLabel = "°C",
                    rightLabel = "°F",
                    onSelectRight = { isFahrenheit ->
                        onSetTempUnit(if (isFahrenheit) TempUnit.FAHRENHEIT else TempUnit.CELSIUS)
                    },
                    palette = palette,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column(
                modifier = Modifier.weight(1.15f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "MANUAL FALLBACK",
                    color = palette.inkSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LcdSmallStepButton(
                        palette = palette,
                        label = "-0.5°",
                        onClick = {
                            val next = (settings.manualTempCelsius - 0.5).coerceIn(-30.0, 55.0)
                            onSetManualTempCelsius(next)
                        }
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.background)
                            .border(1.dp, palette.borderStroke, RoundedCornerShape(6.dp))
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = manualTempFormatted,
                            color = palette.inkPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    LcdSmallStepButton(
                        palette = palette,
                        label = "+0.5°",
                        onClick = {
                            val next = (settings.manualTempCelsius + 0.5).coerceIn(-30.0, 55.0)
                            onSetManualTempCelsius(next)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DailyScheduleCard(
    palette: LcdPalette,
    schedule: DailySchedule,
    use24Hour: Boolean,
    onUpdateSchedule: ((DailySchedule) -> DailySchedule) -> Unit,
    onOpenTimePicker: (TimePickerTarget) -> Unit
) {
    LcdSectionCard(palette = palette, title = "DAILY SCHEDULE") {
        ScheduleSingleTimeRow(
            palette = palette,
            label = "Wake & Alarm",
            time = schedule.wakeTime,
            use24Hour = use24Hour,
            onClick = {
                onOpenTimePicker(
                    TimePickerTarget("WAKE & ALARM", schedule.wakeTime) { picked ->
                        onUpdateSchedule { it.copy(wakeTime = picked) }
                    }
                )
            }
        )

        ScheduleSingleTimeRow(
            palette = palette,
            label = "Work Starts",
            time = schedule.workStart,
            use24Hour = use24Hour,
            onClick = {
                onOpenTimePicker(
                    TimePickerTarget("WORK STARTS", schedule.workStart) { picked ->
                        onUpdateSchedule { it.copy(workStart = picked) }
                    }
                )
            }
        )

        ScheduleRangeRow(
            palette = palette,
            label = "Lunch Break",
            window = schedule.lunchBreak,
            use24Hour = use24Hour,
            onPickStart = {
                onOpenTimePicker(
                    TimePickerTarget("LUNCH START", schedule.lunchBreak.start) { picked ->
                        onUpdateSchedule {
                            it.copy(lunchBreak = it.lunchBreak.copy(start = picked))
                        }
                    }
                )
            },
            onPickEnd = {
                onOpenTimePicker(
                    TimePickerTarget("LUNCH END", schedule.lunchBreak.end) { picked ->
                        onUpdateSchedule {
                            it.copy(lunchBreak = it.lunchBreak.copy(end = picked))
                        }
                    }
                )
            }
        )

        ScheduleRangeRow(
            palette = palette,
            label = "Afternoon Break",
            window = schedule.afternoonBreak,
            use24Hour = use24Hour,
            onPickStart = {
                onOpenTimePicker(
                    TimePickerTarget("BREAK START", schedule.afternoonBreak.start) { picked ->
                        onUpdateSchedule {
                            it.copy(afternoonBreak = it.afternoonBreak.copy(start = picked))
                        }
                    }
                )
            },
            onPickEnd = {
                onOpenTimePicker(
                    TimePickerTarget("BREAK END", schedule.afternoonBreak.end) { picked ->
                        onUpdateSchedule {
                            it.copy(afternoonBreak = it.afternoonBreak.copy(end = picked))
                        }
                    }
                )
            }
        )

        ScheduleSingleTimeRow(
            palette = palette,
            label = "Go Home (ADV 160 Ride)",
            time = schedule.goHomeTime,
            use24Hour = use24Hour,
            onClick = {
                onOpenTimePicker(
                    TimePickerTarget("GO HOME · ADV 160", schedule.goHomeTime) { picked ->
                        onUpdateSchedule { it.copy(goHomeTime = picked) }
                    }
                )
            }
        )

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "ADV 160 COMMUTE DURATION",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            LcdSegmentedControl(
                palette = palette,
                options = listOf(15 to "15 MIN", 30 to "30 MIN", 45 to "45 MIN"),
                selected = schedule.commuteDurationMinutes,
                onSelect = { mins ->
                    onUpdateSchedule { it.copy(commuteDurationMinutes = mins) }
                }
            )
        }

        ScheduleSingleTimeRow(
            palette = palette,
            label = "Bedtime / Sleep",
            time = schedule.bedtime,
            use24Hour = use24Hour,
            onClick = {
                onOpenTimePicker(
                    TimePickerTarget("BEDTIME / SLEEP", schedule.bedtime) { picked ->
                        onUpdateSchedule { it.copy(bedtime = picked) }
                    }
                )
            }
        )

        HorizontalDivider(thickness = 1.dp, color = palette.borderStroke)

        LcdToggleRow(
            palette = palette,
            label = "Relaxed Weekend Home Routine (Sat, Sun)",
            checked = schedule.weekendRelaxMode,
            onCheckedChange = { enabled ->
                onUpdateSchedule { it.copy(weekendRelaxMode = enabled) }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimeScrubberDemoCard(
    palette: LcdPalette,
    schedule: DailySchedule,
    use24Hour: Boolean,
    simulatedMinuteOfDay: Int?,
    simulatedWeather: WeatherCondition?,
    currentLiveMinuteOfDay: Int,
    buddyStatusLabel: String,
    onSetSimulatedMinuteOfDay: (Int?) -> Unit,
    onClearSimulation: () -> Unit,
    onSetSimulatedWeather: (WeatherCondition?) -> Unit,
    onPreviewSimulationOnClock: () -> Unit
) {
    val activeMinute = (simulatedMinuteOfDay ?: currentLiveMinuteOfDay).coerceIn(0, 1439)
    val displayTod = TimeOfDay(activeMinute / 60, activeMinute % 60)
    val formattedTime = formatTimeLabel(displayTod, use24Hour)
    val isSimulated = simulatedMinuteOfDay != null

    val quickJumps = remember(schedule) {
        listOf(
            "Work" to wrapMinute(schedule.workStart.totalMinutes + 60),
            "Break" to wrapMinute(schedule.lunchBreak.start.totalMinutes + 15),
            "ADV 160 Ride" to wrapMinute(schedule.goHomeTime.totalMinutes + (schedule.commuteDurationMinutes / 3).coerceAtLeast(3)),
            "Park & Keys" to wrapMinute(schedule.goHomeTime.totalMinutes + (schedule.commuteDurationMinutes - 2).coerceAtLeast(1)),
            "Home" to wrapMinute(schedule.goHomeTime.totalMinutes + schedule.commuteDurationMinutes + 45),
            "Change/Brush" to wrapMinute(schedule.bedtime.totalMinutes - 9),
            "Sleep" to wrapMinute(schedule.bedtime.totalMinutes + 30)
        )
    }

    LcdSectionCard(
        palette = palette,
        title = "24-HOUR TIME SCRUBBER & DEMO",
        trailing = {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isSimulated) palette.inkPrimary else palette.background)
                    .border(1.dp, palette.borderStroke, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (isSimulated) "SIM · $formattedTime" else "LIVE · $formattedTime",
                    color = if (isSimulated) palette.background else palette.inkPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SCENE: $buddyStatusLabel",
                color = palette.inkPrimary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "00:00 → 23:59",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        Slider(
            value = activeMinute.toFloat(),
            onValueChange = { onSetSimulatedMinuteOfDay(it.toInt().coerceIn(0, 1439)) },
            valueRange = 0f..1439f,
            colors = SliderDefaults.colors(
                thumbColor = palette.inkPrimary,
                activeTrackColor = palette.inkPrimary,
                inactiveTrackColor = palette.borderStroke
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            quickJumps.forEach { (label, targetMinute) ->
                val selected = simulatedMinuteOfDay != null &&
                    kotlin.math.abs(simulatedMinuteOfDay - targetMinute) <= 2
                LcdChip(
                    palette = palette,
                    label = label,
                    selected = selected,
                    onClick = { onSetSimulatedMinuteOfDay(targetMinute) }
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "WEATHER WINDOW PREVIEW",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val weatherOptions: List<Pair<WeatherCondition?, String>> = listOf(
                    null to "Live",
                    WeatherCondition.CLEAR to "Clear",
                    WeatherCondition.PARTLY_CLOUDY to "Cloudy",
                    WeatherCondition.RAIN to "Rain",
                    WeatherCondition.THUNDERSTORM to "Storm",
                    WeatherCondition.SNOW to "Snow"
                )
                weatherOptions.forEach { (condition, label) ->
                    LcdChip(
                        palette = palette,
                        label = label,
                        selected = simulatedWeather == condition,
                        onClick = { onSetSimulatedWeather(condition) }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.background)
                    .border(1.5.dp, palette.borderStroke, RoundedCornerShape(8.dp))
                    .clickable(onClick = onClearSimulation)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "LIVE TIME",
                    color = palette.inkPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }

            Row(
                modifier = Modifier
                    .weight(1.3f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.inkPrimary)
                    .clickable {
                        if (simulatedMinuteOfDay == null) {
                            onSetSimulatedMinuteOfDay(activeMinute)
                        }
                        onPreviewSimulationOnClock()
                    }
                    .padding(vertical = 10.dp, horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = palette.background,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "PREVIEW ON CLOCK",
                    color = palette.background,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ScheduleSingleTimeRow(
    palette: LcdPalette,
    label: String,
    time: TimeOfDay,
    use24Hour: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = palette.inkPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        LcdTimePill(
            palette = palette,
            time = time,
            use24Hour = use24Hour,
            emphasized = true,
            onClick = onClick
        )
    }
}

@Composable
private fun ScheduleRangeRow(
    palette: LcdPalette,
    label: String,
    window: BreakWindow,
    use24Hour: Boolean,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = palette.inkPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            LcdTimePill(
                palette = palette,
                time = window.start,
                use24Hour = use24Hour,
                emphasized = true,
                onClick = onPickStart
            )
            Text(
                text = "–",
                color = palette.inkSecondary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            LcdTimePill(
                palette = palette,
                time = window.end,
                use24Hour = use24Hour,
                emphasized = true,
                onClick = onPickEnd
            )
        }
    }
}

@Composable
private fun LcdTimePill(
    palette: LcdPalette,
    time: TimeOfDay,
    use24Hour: Boolean,
    emphasized: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(palette.background)
            .border(
                width = 1.5.dp,
                color = if (emphasized) palette.inkPrimary else palette.borderStroke,
                shape = RoundedCornerShape(6.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = formatTimeLabel(time, use24Hour),
            color = if (emphasized) palette.inkPrimary else palette.inkSecondary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun LcdSmallStepButton(
    palette: LcdPalette,
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(palette.background)
            .border(1.dp, palette.borderStroke, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = palette.inkPrimary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun <T> LcdSegmentedControl(
    palette: LcdPalette,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(palette.background)
            .border(1.5.dp, palette.borderStroke, RoundedCornerShape(8.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isSelected) palette.inkPrimary else palette.background)
                    .clickable { onSelect(value) }
                    .padding(vertical = 7.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (isSelected) palette.background else palette.inkPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LcdToggleRow(
    palette: LcdPalette,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    compact: Boolean = false
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .clickable { onCheckedChange(!checked) }
                .padding(end = 10.dp, top = 2.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                color = palette.inkPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = palette.inkSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        LcdSliderSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            palette = palette,
            compact = compact
        )
    }
}

@Composable
private fun LcdChip(
    palette: LcdPalette,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) palette.inkPrimary else palette.background)
            .border(
                width = 1.dp,
                color = if (selected) palette.inkPrimary else palette.borderStroke,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = if (selected) palette.background else palette.inkPrimary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun LcdTimePickerDialog(
    palette: LcdPalette,
    title: String,
    initial: TimeOfDay,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (TimeOfDay) -> Unit
) {
    var hour by remember { mutableIntStateOf(initial.hour.coerceIn(0, 23)) }
    var minute by remember { mutableIntStateOf(initial.minute.coerceIn(0, 59)) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.clockPanelBg,
            border = BorderStroke(2.dp, palette.inkPrimary)
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp, max = 360.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    color = palette.inkPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    letterSpacing = 1.sp
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.background)
                        .border(1.5.dp, palette.borderStroke, RoundedCornerShape(8.dp))
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = formatTimeLabel(TimeOfDay(hour, minute), use24Hour),
                        color = palette.inkPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        letterSpacing = 2.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "HOUR",
                            color = palette.inkSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            LcdDialogStepButton(palette, "-1") { hour = (hour + 23) % 24 }
                            LcdDialogStepButton(palette, "+1") { hour = (hour + 1) % 24 }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "MINUTE",
                            color = palette.inkSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            LcdDialogStepButton(palette, "-5") { minute = (minute + 55) % 60 }
                            LcdDialogStepButton(palette, "-1") { minute = (minute + 59) % 60 }
                            LcdDialogStepButton(palette, "+1") { minute = (minute + 1) % 60 }
                            LcdDialogStepButton(palette, "+5") { minute = (minute + 5) % 60 }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.background)
                            .border(1.5.dp, palette.borderStroke, RoundedCornerShape(8.dp))
                            .clickable(onClick = onDismiss)
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "CANCEL",
                            color = palette.inkPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.inkPrimary)
                            .clickable { onConfirm(TimeOfDay(hour, minute)) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "SAVE",
                            color = palette.background,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LcdDialogStepButton(
    palette: LcdPalette,
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(palette.background)
            .border(1.dp, palette.borderStroke, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = palette.inkPrimary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )
    }
}

private fun formatTimeLabel(time: TimeOfDay, use24Hour: Boolean): String {
    return if (use24Hour) {
        time.format24h()
    } else {
        val (hm, ampm) = time.format12h()
        "$hm $ampm"
    }
}

private fun TimeOfDay.shiftMinutes(delta: Int): TimeOfDay {
    val wrapped = wrapMinute(totalMinutes + delta)
    return TimeOfDay(wrapped / 60, wrapped % 60)
}

private fun wrapMinute(totalMinutes: Int): Int {
    val mod = totalMinutes % 1440
    return if (mod < 0) mod + 1440 else mod
}
