package com.clockmate.app.dream

import android.content.Intent
import android.service.dreams.DreamService
import android.view.View
import com.clockmate.app.MainActivity

/**
 * Official Android Charging Stand Screen Saver (Daydream / DreamService) for ClockMate.
 *
 * When the device is docked or charging and the system invokes the screen saver, this service
 * hands off cleanly into [MainActivity] so ClockMate's full interactive 3D desk clock appears
 * immediately without visual flicker or stale dream windows.
 */
class ClockMateDreamService : DreamService() {

    private var launchedMainActivity = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()

        isInteractive = true
        isFullscreen = true
        isScreenBright = true

        // Provide a minimal dark matte backdrop during the brief handoff frame so no white flash
        // is ever visible before MainActivity renders (or if activity launch is deferred).
        val backdrop = View(this).apply {
            setBackgroundColor(DREAM_BACKDROP_COLOR)
            setOnClickListener {
                if (!launchMainClockActivity()) {
                    wakeUp()
                }
            }
        }
        setContentView(backdrop)

        if (launchMainClockActivity()) {
            finish()
        }
    }

    override fun onDetachedFromWindow() {
        launchedMainActivity = false
        super.onDetachedFromWindow()
    }

    private fun launchMainClockActivity(): Boolean {
        if (launchedMainActivity) return true
        return try {
            val clockIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(EXTRA_LAUNCHED_FROM_DREAM, true)
            }
            startActivity(clockIntent)
            launchedMainActivity = true
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val EXTRA_LAUNCHED_FROM_DREAM = "com.clockmate.app.extra.LAUNCHED_FROM_DREAM"
        private const val DREAM_BACKDROP_COLOR = 0xFF101318.toInt()
    }
}
