package com.arucogate

import kotlin.math.abs
import kotlin.math.atan2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** boardFrame: the circuit's own direction, from all the markers (GateLibrary.kt). */
class BoardFrameTest {

    private fun angleOf(f: BoardFrame) = Math.toDegrees(atan2(f.ry.toDouble(), f.rx.toDouble()))
    private fun close(expected: Double, actual: Double, tol: Double = 0.5) {
        val d = ((actual - expected) % 360 + 540) % 360 - 180
        assertTrue("expected $expected deg, was $actual", abs(d) <= tol)
    }
    private fun row(n: Int, rot: Float = 0f) = (0 until n).map { Block(it % 6, 500f + it * 400f, 500f, rot).marker }

    @Test fun uprightMarkers_giveTheImageAxes() = close(0.0, angleOf(boardFrame(row(4))))

    @Test fun theFrameFollowsTheMarkers_atEveryQuarterTurn() {
        for (deg in listOf(0f, 90f, 180f, 270f, 30f, -75f)) close(deg.toDouble(), angleOf(boardFrame(row(5, deg))))
    }

    @Test fun oneOddMarkerIsOutvoted_whereverItIsInTheList() {
        val good = row(6)
        val odd = Block(2, 900f, 900f, rotDeg = 90f).marker
        for (list in listOf(listOf(odd) + good, good + odd, good.take(3) + odd + good.drop(3))) {
            close(0.0, angleOf(boardFrame(list)))
        }
    }

    @Test fun slightlyDifferentMarkerAngles_areAveraged() {
        val ms = listOf(Block(0, 0f, 0f, 0f), Block(1, 400f, 0f, 4f), Block(2, 800f, 0f, -4f), Block(3, 1200f, 0f, 2f)).map { it.marker }
        close(0.5, angleOf(boardFrame(ms)), tol = 1.0)
    }

    @Test fun aPerfectTie_isBrokenByTheLowestMarkerId_notByPosition() {
        val a = Block(Gate.AND.markerId, 500f, 500f, 0f).marker          // id 0, pointing right
        val b = Block(Gate.XOR.markerId, 900f, 500f, 180f).marker         // id 5, pointing the opposite way
        for (deg in listOf(0.0, 90.0, 180.0, 270.0)) {
            val t = turned(FrameMarkers(listOf(a, b), 4000, 3000), deg, 700f, 500f).markers
            close(deg, angleOf(boardFrame(t)))
            close(deg, angleOf(boardFrame(t.reversed())))
        }
    }

    @Test fun noGateMarkers_fallBackToTheImageAxes() {
        close(0.0, angleOf(boardFrame(emptyList())))
        close(0.0, angleOf(boardFrame(listOf(Marker(40, listOf(0f, 0f, 0f, 10f, 10f, 10f, 10f, 0f))))))   // id 40 is not a gate
    }

    @Test fun alongAndAcross_measureInTheBoardFrame() {
        val f = BoardFrame(0f, -1f)   // the board's "right" points up the picture
        assertEquals(5f, f.along(0f, -5f), 1e-4f)
        assertEquals(3f, f.across(3f, 0f), 1e-4f)   // "down" then points to the right of the picture
    }
}
