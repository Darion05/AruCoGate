package com.arucogate

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckDetectionTest {

    private fun marker(id: Int, x: Float = 0f, side: Float = 50f) =
        Marker(id, listOf(x, 0f, x + side, 0f, x + side, side, x, side))

    private fun frame(vararg ms: Marker) = FrameMarkers(ms.toList(), 640, 480)

    @Test
    fun noMarkers_isAProblem() {
        assertNotNull(checkDetection(frame()))
    }

    @Test
    fun unknownMarkerId_isNamedInTheMessage() {
        val p = checkDetection(frame(marker(Gate.AND.markerId), marker(17, 60f)))
        assertNotNull(p)
        assertTrue(p!!.message.contains("17"))
    }

    @Test
    fun moreThanEightGates_isAProblem() {
        val nine = (0 until 9).map { marker(Gate.AND.markerId, it * 60f) }.toTypedArray()
        assertNotNull(checkDetection(frame(*nine)))
    }

    @Test
    fun eightKnownGates_isOk() {
        val eight = (0 until 8).map { marker(Gate.values()[it % Gate.values().size].markerId, it * 60f) }
        assertNull(checkDetection(frame(*eight.toTypedArray())))
    }

    // P8A-FR-11 / CC-05 (provisional, CR-01.58): markers must be at least 40 px wide in the analysed image.
    @Test
    fun markerSmallerThan40px_isAProblem_andSaysHowMuch() {
        val p = checkDetection(frame(marker(Gate.AND.markerId), marker(Gate.OR.markerId, 60f, side = 30f)))
        assertNotNull(p)
        assertTrue(p!!.message.contains("30"))
        assertTrue(p.nextAction.contains("40"))
    }

    @Test
    fun markerOf40px_isOk() {
        assertNull(checkDetection(frame(marker(Gate.AND.markerId, side = 40f))))
    }
}
