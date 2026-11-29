package com.arucogate

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The live-preview label position (crash of 26 Nov 2026 on the SM-G991U: a marker near or past the right edge of the
 * cropped preview gave a negative text width, "maxWidth(-178) must be >= than minWidth(0)"). The label must always
 * start inside the canvas, so no negative width can arise.
 */
class LabelPositionTest {

    @Test
    fun aLabelInsideTheCanvasIsNotMoved() {
        assertEquals(Offset(100f, 200f), labelPosition(Offset(100f, 200f), 80f, 30f, 1080f, 1920f))
    }

    @Test
    fun aMarkerPastTheRightOrBottomEdgeKeepsItsLabelInside() {
        assertEquals(Offset(1000f, 1890f), labelPosition(Offset(1258f, 2500f), 80f, 30f, 1080f, 1920f))
    }

    @Test
    fun aMarkerPastTheLeftOrTopEdgeKeepsItsLabelInside() {
        assertEquals(Offset(0f, 0f), labelPosition(Offset(-40f, -15f), 80f, 30f, 1080f, 1920f))
    }

    @Test
    fun aLabelWiderThanTheCanvasStartsAtZero() {
        assertEquals(Offset(0f, 0f), labelPosition(Offset(50f, 50f), 2000f, 3000f, 1080f, 1920f))
    }
}
