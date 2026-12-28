package com.clockmate.app.alarm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AlarmStateBus {

    data class AlarmRuntimeState(
        val isRinging: Boolean = false,
        val isSnoozed: Boolean = false,
        val snoozeUntilEpochMs: Long? = null,
        val activeLabel: String = "WAKE UP"
    )

    private val _state = MutableStateFlow(AlarmRuntimeState())
    val state: StateFlow<AlarmRuntimeState> = _state.asStateFlow()

    fun onAlarmStarted(label: String = "WAKE UP") {
        _state.value = AlarmRuntimeState(
            isRinging = true,
            isSnoozed = false,
            snoozeUntilEpochMs = null,
            activeLabel = label.ifBlank { "WAKE UP" }
        )
    }

    fun onSnoozed(untilEpochMs: Long) {
        val currentLabel = _state.value.activeLabel.ifBlank { "WAKE UP" }
        _state.value = AlarmRuntimeState(
            isRinging = false,
            isSnoozed = true,
            snoozeUntilEpochMs = untilEpochMs,
            activeLabel = currentLabel
        )
    }

    fun onDismissed() {
        _state.value = AlarmRuntimeState(
            isRinging = false,
            isSnoozed = false,
            snoozeUntilEpochMs = null,
            activeLabel = "WAKE UP"
        )
    }
}
