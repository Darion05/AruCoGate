package com.arucogate

import kotlin.math.max

/*
 * Where a point of the (upright) live analysis frame appears on the screen.
 *
 * The preview does not show the whole camera frame: PreviewView shows a centred region of it that has the shape of the
 * view (CameraX's "view port"), and CameraX reports that region for every analysis frame as the image's cropRect, in the
 * coordinates of the camera buffer as it was delivered (not turned upright). The overlay therefore has to map THAT region
 * onto the screen, not the whole frame. The whole-frame mapping that was used before is only right when the frame's field
 * of view happens to equal the preview's.
 *
 * Plain Kotlin, no Android types, so it is unit-tested on the JVM.
 */

/**
 * The same clockwise turn that the frame gets (OpenCV Core.ROTATE_90_CLOCKWISE for 90, ROTATE_180 for 180,
 * ROTATE_90_COUNTERCLOCKWISE for 270), applied to [r], a rectangle in a camera buffer of [bufferWidth] x [bufferHeight].
 * The result is in the turned (upright) frame. A turn that is not 0, 90, 180 or 270 leaves the rectangle as it is.
 */
fun rotateRegion(r: Region, bufferWidth: Int, bufferHeight: Int, rotationDegrees: Int): Region {
    val w = bufferWidth.toFloat()
    val h = bufferHeight.toFloat()
    return when (rotationDegrees) {
        90 -> Region(h - r.bottom, r.left, h - r.top, r.right)
        180 -> Region(w - r.right, h - r.bottom, w - r.left, h - r.top)
        270 -> Region(r.top, w - r.right, r.bottom, w - r.left)
        else -> r
    }
}

/** Screen position = frame position * [scale] + ([dx], [dy]). */
data class ViewMapping(val scale: Float, val dx: Float, val dy: Float) {
    fun x(frameX: Float) = frameX * scale + dx
    fun y(frameY: Float) = frameY * scale + dy
}

/**
 * Maps [region] (the part of the [frameWidth] x [frameHeight] frame that the preview shows; null or empty = the whole
 * frame) onto a view of [viewWidth] x [viewHeight], filling the view and keeping the aspect ratio, centred, like
 * PreviewView's default fill-centre.
 */
fun viewMapping(frameWidth: Int, frameHeight: Int, region: Region?, viewWidth: Float, viewHeight: Float): ViewMapping {
    val r = region?.takeIf { !it.isEmpty } ?: Region(0f, 0f, frameWidth.toFloat(), frameHeight.toFloat())
    val scale = max(viewWidth / r.width, viewHeight / r.height)
    return ViewMapping(scale, viewWidth / 2f - scale * (r.left + r.width / 2f), viewHeight / 2f - scale * (r.top + r.height / 2f))
}
