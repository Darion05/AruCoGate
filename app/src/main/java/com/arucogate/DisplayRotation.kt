package com.arucogate

import android.content.Context
import android.hardware.display.DisplayManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView

/**
 * The current display rotation as Surface.ROTATION_* (0 = upright portrait, 1 = turned counter-clockwise, 2 = upside
 * down, 3 = turned clockwise). It follows the display, so a flip from one landscape to the other, which does not restart
 * the activity, is picked up as well.
 */
@Composable
fun rememberDisplayRotation(): Int {
    val view = LocalView.current
    var rotation by remember { mutableStateOf(view.display?.rotation ?: 0) }
    DisposableEffect(view) {
        val manager = view.context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) { rotation = view.display?.rotation ?: rotation }
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
        }
        manager.registerDisplayListener(listener, null)
        rotation = view.display?.rotation ?: rotation
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    return rotation
}
