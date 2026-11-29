package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Test

class PinPositionTest {

    private fun assertPt(expectedX: Float, expectedY: Float, p: Pt) {
        assertEquals("x", expectedX, p.x, 1e-4f)
        assertEquals("y", expectedY, p.y, 1e-4f)
    }

    // TL, TR, BR, BL
    private val upright = Marker(Gate.AND.markerId, listOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f))

    @Test
    fun axisAligned_twoInputGate() {
        assertPt(0f, 2.5f, pinPosition(upright, Gate.AND, output = false, pin = 0))  // A
        assertPt(0f, 7.5f, pinPosition(upright, Gate.AND, output = false, pin = 1))  // B
        assertPt(10f, 5f, pinPosition(upright, Gate.AND, output = true, pin = 0))    // Z
    }

    @Test
    fun axisAligned_singleInputGate() {
        assertPt(0f, 5f, pinPosition(upright, Gate.NOT, output = false, pin = 0))
    }

    @Test
    fun followsMarkerRotation() {
        // Same block turned 90° clockwise: its "right" now points down the image.
        val rotated = Marker(Gate.AND.markerId, listOf(10f, 0f, 10f, 10f, 0f, 10f, 0f, 0f))
        assertPt(5f, 10f, pinPosition(rotated, Gate.AND, output = true, pin = 0))     // Z
        assertPt(7.5f, 0f, pinPosition(rotated, Gate.AND, output = false, pin = 0))   // A
    }
}
