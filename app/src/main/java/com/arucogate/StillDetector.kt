package com.arucogate

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/** A captured still, already rotated upright. Detection coordinates are in this bitmap's pixels. */
class BitmapPhoto(val bitmap: Bitmap) : Photo {
    internal var debugTiming: DebugCaptureTiming? = null
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height
}

/** Runs the same marker + wire pipeline as the live preview, but on the captured still. */
class StillDetector : CircuitDetector {
    private val scanner by lazy { CircuitScanner() }

    @Synchronized
    override fun detect(photo: Photo): Detection {
        val still = photo as BitmapPhoto
        val bitmap = still.bitmap
        val timing = still.debugTiming?.stages
        val rgba = Mat()
        val gray = Mat()
        try {
            timing.measure("still_grayscale") {
                Utils.bitmapToMat(bitmap, rgba)
                Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            }
            // The same two calls as CircuitScanner.scan(); the live analyzer has its own timing.
            val markers = timing.measure("aruco_detection") { scanner.detectMarkers(gray) }
            val frame = timing.measure("wire_detection") { scanner.withWires(gray, markers) }
            // One graph per photo: the overlay, the counts/warnings and the exported IR all use it.
            val graph = timing.measure("pin_association_and_graph") { extractCircuit(frame) }
            val problem = checkDetection(frame) ?: graphProblem(graph)
            return Detection(frame, graph, problem)
        } finally {
            rgba.release(); gray.release()
        }
    }
}
