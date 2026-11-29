package com.arucogate

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat

/** Live-preview analyzer. Results are only for the on-screen hint overlay. */
class ArucoAnalyzer(
    /** Developer mode only: also keep the analysed frame (see LiveDebug), for the "Save debug files" button. */
    private val keepSnapshot: Boolean = false,
    /** Sensor orientation of the back camera in degrees (a constant), or null if unknown. */
    private val sensorDegrees: Int? = null,
    /** Display rotation (Surface.ROTATION_*), read on every frame because it can change without a restart; -1 = unknown. */
    private val displayRotation: () -> Int = { -1 },
    private val onResult: (FrameMarkers) -> Unit
) : ImageAnalysis.Analyzer {

    private val scanner = CircuitScanner()

    // Hysteresis for the on-screen hint only (markers and wire pieces are held and smoothed, so they do not blink).
    // The detector itself is unchanged, and the captured still never passes through this.
    private val tracker = LiveOverlayTracker()

    private var lastRotation = -1
    private val frameMs = LongArray(31)   // the last analyze() times, for the median in the debug dump
    private var frameCount = 0

    override fun analyze(image: ImageProxy) {
        val started = System.nanoTime()
        val gray = Mat(image.height, image.width, CvType.CV_8UC1)
        val upright = Mat()
        try {
            val plane = image.planes[0]
            val buf = plane.buffer
            val rowStride = plane.rowStride
            if (rowStride == image.width) {
                val bytes = ByteArray(buf.remaining()); buf.get(bytes)
                gray.put(0, 0, bytes)
            } else {
                val row = ByteArray(image.width)
                for (r in 0 until image.height) {
                    buf.position(r * rowStride); buf.get(row, 0, image.width)
                    gray.put(r, 0, row)
                }
            }

            // Turn the frame upright the way the PREVIEW is upright (display rotation), not by CameraX's
            // imageInfo.rotationDegrees, which follows the device-orientation sensor and can disagree with the display.
            // Fall back to imageInfo.rotationDegrees if the display rotation or the sensor orientation is unknown.
            val display = displayRotation()
            val fromDisplay = sensorDegrees?.let { rotationForDisplay(it, display) }
            val rotation = fromDisplay ?: image.imageInfo.rotationDegrees
            if (rotation != lastRotation) { tracker.reset(); lastRotation = rotation }
            when (rotation) {
                90 -> Core.rotate(gray, upright, Core.ROTATE_90_CLOCKWISE)
                180 -> Core.rotate(gray, upright, Core.ROTATE_180)
                270 -> Core.rotate(gray, upright, Core.ROTATE_90_COUNTERCLOCKWISE)
                else -> gray.copyTo(upright)
            }

            // Camera time in ms (the sensor timestamp is in ns), so holds last the same time whatever the frame rate.
            val nowMs = image.imageInfo.timestamp / 1_000_000L

            val markers = tracker.markers(scanner.detectMarkers(upright), nowMs)
            val raw = scanner.withWires(upright, markers)
            // The part of the frame the preview shows: CameraX's cropRect (in buffer pixels), turned like the frame.
            val crop = image.cropRect
            val region = if (crop.isEmpty) null else rotateRegion(
                Region(crop.left.toFloat(), crop.top.toFloat(), crop.right.toFloat(), crop.bottom.toFloat()), image.width, image.height, rotation
            )
            val result = raw.copy(segments = tracker.segments(raw.segments, markers, nowMs), region = region)
            frameMs[frameCount++ % frameMs.size] = (System.nanoTime() - started) / 1_000_000L
            if (keepSnapshot) {
                // The frame and the result of this one call, together, so the saved picture matches what was drawn.
                val bytes = ByteArray(upright.cols() * upright.rows())
                upright.get(0, 0, bytes)
                val times = frameMs.take(minOf(frameCount, frameMs.size)).sorted()
                val notes = listOf(
                    "rotation: imageInfo.rotationDegrees=${image.imageInfo.rotationDegrees}, display rotation=$display (${displayDegrees(display) ?: "unknown"} deg), " +
                        "sensor orientation=${sensorDegrees ?: "unknown"}, rotation used=$rotation (${if (fromDisplay != null) "from the display" else "fallback: imageInfo"})",
                    "buffer from the camera: ${image.width} x ${image.height}; cropRect (the region CameraX says the preview shows, in buffer pixels): ${image.cropRect.toShortString()}; upright frame: ${upright.cols()} x ${upright.rows()}; region shown by the preview, turned upright: ${region?.let { "[${it.left},${it.top}][${it.right},${it.bottom}]" } ?: "whole frame"}",
                    "analyze() time before this copy: median ${times.getOrNull(times.size / 2) ?: "n/a"} ms over the last ${times.size} frames " +
                        "(the live hold is 300 ms; below about 150 ms per frame it covers 2 or more frames)"
                )
                LiveDebug.latest = LiveSnapshot(upright.cols(), upright.rows(), bytes, result, notes)
            }
            onResult(result)
        } finally {
            gray.release(); upright.release()
            image.close()
        }
    }
}
