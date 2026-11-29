package com.arucogate

import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** OverlayMapping.kt: where the live analysis frame lands on the screen. */
class OverlayMappingTest {

    private fun near(expected: Float, actual: Float, tol: Float = 0.01f) = assertTrue("expected $expected, was $actual", abs(expected - actual) <= tol)

    // ---- rotateRegion: the same turn the frame gets, checked on a 4 x 2 pixel buffer and a one-pixel-wide rectangle ----

    private val r = Region(1f, 0f, 2f, 1f)   // the pixel at column 1, row 0 of a 4-wide, 2-high buffer

    @Test fun rotate90Clockwise_movesTheTopRowToTheRightColumn() {
        // Core.ROTATE_90_CLOCKWISE: the 4 x 2 buffer becomes 2 x 4; pixel (x, y) goes to (h - 1 - y, x) = (1, 1)
        assertEquals(Region(1f, 1f, 2f, 2f), rotateRegion(r, 4, 2, 90))
    }

    @Test fun rotate180_putsThePixelOppositeCorner() {
        // pixel (x, y) goes to (w - 1 - x, h - 1 - y) = (2, 1)
        assertEquals(Region(2f, 1f, 3f, 2f), rotateRegion(r, 4, 2, 180))
    }

    @Test fun rotate270_isCounterClockwise() {
        // Core.ROTATE_90_COUNTERCLOCKWISE: pixel (x, y) goes to (y, w - 1 - x) = (0, 2)
        assertEquals(Region(0f, 2f, 1f, 3f), rotateRegion(r, 4, 2, 270))
    }

    @Test fun rotatingTwiceBy90_isRotatingBy180_andFourTimesIsTheIdentity() {
        val region = Region(100f, 40f, 700f, 500f)
        val once = rotateRegion(region, 800, 600, 90)
        val twice = rotateRegion(once, 600, 800, 90)
        assertEquals(rotateRegion(region, 800, 600, 180), twice)
        val four = rotateRegion(rotateRegion(twice, 800, 600, 90), 600, 800, 90)
        assertEquals(region, four)
    }

    @Test fun noRotation_leavesTheRegionAlone() = assertEquals(r, rotateRegion(r, 4, 2, 0))

    // ---- viewMapping ----

    @Test fun withoutARegion_itIsTheWholeFrameFillCentreMappingUsedBefore() {
        val m = viewMapping(480, 640, null, 1080f, 2274f)
        val oldScale = max(1080f / 480f, 2274f / 640f)
        near(oldScale, m.scale, 1e-4f)
        near((1080f - 480f * oldScale) / 2f, m.dx, 1e-3f)
        near((2274f - 640f * oldScale) / 2f, m.dy, 1e-3f)
    }

    @Test fun theCentreOfTheRegion_landsOnTheCentreOfTheView() {
        val m = viewMapping(1000, 1000, Region(100f, 300f, 400f, 900f), 1080f, 2274f)
        near(540f, m.x(250f)); near(1137f, m.y(600f))
    }

    @Test fun aRegionWithTheShapeOfTheView_fillsTheViewExactly() {
        val m = viewMapping(1000, 1000, Region(200f, 0f, 700f, 1000f), 500f, 1000f)
        near(0f, m.x(200f)); near(500f, m.x(700f)); near(0f, m.y(0f)); near(1000f, m.y(1000f))
    }

    @Test fun anEmptyRegion_fallsBackToTheWholeFrame() {
        assertEquals(viewMapping(640, 480, null, 800f, 600f), viewMapping(640, 480, Region(5f, 5f, 5f, 9f), 800f, 600f))
    }

    // ---- the real device numbers (debug dump 20261126_170936, SM-G991U, portrait, display rotation 0, sensor 90) ----
    // The still's crop rect was [504,794][3528,2230] in the 4032 x 3024 camera buffer. The live frame was a 1088 x 1088
    // buffer. The 1:1 stream covers the full short side (3024) and the middle 3024 of the long side, so the same
    // viewport is [0,286][1088,802] in that buffer (scale 1088/3024). The analysis crop rect itself was not recorded in
    // that dump, so this is a prediction that the next dump's "region" line should confirm.
    // NOTE: in this particular case the old whole-frame mapping gives the same positions (the region fills the frame's
    // height), so this test shows the numbers are consistent with the still, not that the old mapping was wrong here.

    @Test fun liveMarkerPositions_agreeWithTheStill_inFractionsOfTheScreen() {
        val bufferRegion = Region(0f, 794f * 1088f / 3024f, 1088f, 2230f * 1088f / 3024f)
        val upright = rotateRegion(bufferRegion, 1088, 1088, 90)
        val viewW = 973f * 1.1099f   // any view with the still's shape (973 x 2048)
        val viewH = 2048f * 1.1099f
        val m = viewMapping(1088, 1088, upright, viewW, viewH)
        // NOR: live frame centre (495.8, 63.8); still centre (401.0, 126.5) in the 973 x 2048 still.
        // XOR: live (493.5, 483.0); still (397.3, 912.5).
        near(401.0f / 973f, m.x(495.8f) / viewW, 0.02f); near(126.5f / 2048f, m.y(63.8f) / viewH, 0.02f)
        near(397.3f / 973f, m.x(493.5f) / viewW, 0.02f); near(912.5f / 2048f, m.y(483.0f) / viewH, 0.02f)
    }

    @Test fun whenTheRegionIsSmallerThanTheFrame_theWholeFrameMappingWouldBeWrong() {
        // A 4:3 frame whose preview region is only its middle half, view 1000 x 1000: the region fills the view, so the
        // frame centre is the view centre and a point on the region's left edge is at x = 0. The whole-frame mapping
        // would put that edge at a negative position and show only part of the frame.
        val m = viewMapping(1200, 900, Region(300f, 150f, 900f, 750f), 1000f, 1000f)
        near(0f, m.x(300f)); near(1000f, m.x(900f)); near(0f, m.y(150f)); near(1000f, m.y(750f))
        val whole = viewMapping(1200, 900, null, 1000f, 1000f)
        assertTrue("the old mapping puts the region's left edge at ${whole.x(300f)}", abs(whole.x(300f)) > 50f)
    }

    @Test fun landscape_aWideRegionOfAFourByThreeFrame_isMappedWithoutBeingStretched() {
        // 1280 x 960 buffer, display rotation 90 (no turn), view 2274 x 1080: the preview shows a centred 1280 x 608 band.
        val region = Region(0f, 176f, 1280f, 784f)
        val m = viewMapping(1280, 960, region, 2274f, 1080f)
        near(0f, m.x(0f)); near(2274f, m.x(1280f), 0.5f); near(0f, m.y(176f), 0.5f); near(1080f, m.y(784f), 0.5f)
    }
}
