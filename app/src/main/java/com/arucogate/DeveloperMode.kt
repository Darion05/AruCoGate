package com.arucogate

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Hidden developer mode: shows the "Save debug files" and "Save timing report" controls and allows the diagnostic
 * capture behind them. Off by default, in debug and release builds alike.
 *
 * It is held in memory only: no preference, file or saved state, so it is off again whenever the application process
 * restarts. The hold gesture on the information icon only keeps clutter and accidental use away; it is not security.
 */
class DeveloperMode {
    /** Compose state, so the screens that read it recompose when the mode is toggled. */
    var enabled by mutableStateOf(false)
        private set

    /** Flips the mode and returns the new value. */
    fun toggle(): Boolean {
        enabled = !enabled
        return enabled
    }

    companion object {
        /** The one instance for the running process. Tests create their own instances. */
        val instance = DeveloperMode()

        /** How long the information icon must be held, without a break, to toggle the mode. */
        const val HOLD_MS = 5_000L

        fun toastText(enabled: Boolean) = if (enabled) "Developer mode enabled" else "Developer mode disabled"
    }
}

/**
 * Decides what one press on the information icon means. The touch code reports three events and acts on the answers:
 *  - [released] before [holdElapsed]: a normal tap (returns true), so the icon's usual action runs;
 *  - [holdElapsed] while still pressed: toggles the mode once, and the release that follows is not a tap;
 *  - [cancelled] (finger dragged off or the touch taken away): nothing happens.
 * A press that has already toggled ignores any further [holdElapsed], so holding on does not toggle again.
 */
class DeveloperHold(private val mode: DeveloperMode) {
    private var pressed = false
    private var toggled = false

    fun pressed() {
        pressed = true
        toggled = false
    }

    /** The 5 seconds have passed with the icon still held. Returns the new mode if it was toggled, or null. */
    fun holdElapsed(): Boolean? {
        if (!pressed || toggled) return null
        toggled = true
        return mode.toggle()
    }

    /** The icon was released. True when this was a normal tap. */
    fun released(): Boolean {
        val tap = pressed && !toggled
        pressed = false
        toggled = false
        return tap
    }

    fun cancelled() {
        pressed = false
        toggled = false
    }
}
