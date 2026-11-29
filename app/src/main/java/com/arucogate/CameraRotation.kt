package com.arucogate

/*
 * Which way to rotate a camera frame so it is upright the way the on-screen preview is upright.
 *
 * PreviewView follows the DISPLAY rotation. CameraX's own imageInfo.rotationDegrees follows the target rotation of the
 * analysis/capture use case, and in CameraController 1.3.0-rc01 that is set from the device's orientation SENSOR
 * (RotationProvider), which is not always the same as the display rotation (for example when the phone is tilted
 * towards a board on a table, or when auto-rotate is off). When they differ, the live overlay was turned 90 degrees
 * against the picture. Using the display rotation for the analysis frame gives the preview and the overlay one source.
 *
 * Plain Kotlin, no Android types, so it is unit-tested on the JVM.
 */

/** android.view.Surface.ROTATION_0..3 as degrees, or null for anything else (for example -1 = unknown). */
fun displayDegrees(surfaceRotation: Int): Int? = when (surfaceRotation) {
    0 -> 0
    1 -> 90
    2 -> 180
    3 -> 270
    else -> null
}

/**
 * Clockwise rotation (0, 90, 180, 270) that makes a BACK-camera buffer upright relative to the display, given the
 * camera's sensor orientation in degrees (CameraCharacteristics.SENSOR_ORIENTATION) and the display rotation as a
 * Surface.ROTATION_* constant. Null if the display rotation is unknown.
 */
fun rotationForDisplay(sensorDegrees: Int, displaySurfaceRotation: Int): Int? =
    displayDegrees(displaySurfaceRotation)?.let { ((sensorDegrees - it) % 360 + 360) % 360 }
