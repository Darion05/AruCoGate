package com.arucogate

import org.opencv.core.Mat
import org.opencv.objdetect.ArucoDetector
import org.opencv.objdetect.DetectorParameters
import org.opencv.objdetect.Objdetect

/**
 * Stateless marker + wire detection on an upright grayscale image.
 * Not thread-safe: give each thread its own instance.
 */
class CircuitScanner {
    private val detector = ArucoDetector(
        Objdetect.getPredefinedDictionary(Objdetect.DICT_4X4_50),
        DetectorParameters()
    )

    fun detectMarkers(upright: Mat): List<Marker> {
        val ids = Mat()
        val corners = ArrayList<Mat>()
        try {
            detector.detectMarkers(upright, corners, ids)
            return corners.indices.map { i ->
                val c = FloatArray(8)
                corners[i].get(0, 0, c)
                Marker(ids.get(i, 0)[0].toInt(), c.toList())
            }
        } finally {
            ids.release()
            corners.forEach { it.release() }
        }
    }

    // Only keep wire pieces that actually connect to a gate
    fun withWires(upright: Mat, markers: List<Marker>): FrameMarkers {
        val segments = relevantSegments(detectSegments(upright, markers), markers)
        return FrameMarkers(markers, upright.cols(), upright.rows(), segments)
    }

    fun scan(upright: Mat): FrameMarkers = withWires(upright, detectMarkers(upright))
}
