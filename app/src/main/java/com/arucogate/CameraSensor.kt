package com.arucogate

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager

/**
 * Sensor orientation (0, 90, 180 or 270 degrees) of the first back camera, or null if it cannot be read. It is a
 * constant of the device, so it is read once and any thread may use it. (CameraController.getCameraInfo() is main
 * thread only, so it cannot be called from the analysis thread.) Reading it needs no camera permission.
 */
fun backCameraSensorDegrees(context: Context): Int? = try {
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    manager.cameraIdList
        .map { manager.getCameraCharacteristics(it) }
        .firstOrNull { it.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
        ?.get(CameraCharacteristics.SENSOR_ORIENTATION)
} catch (e: Exception) {
    null
}
