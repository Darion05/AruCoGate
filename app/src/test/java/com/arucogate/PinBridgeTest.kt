package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * WireDetect.pinBridges: the short piece joining the A and B branches of one wire (tied inputs, or one output into
 * both pins) is added when the photo shows it, and not when there is only paper between two separate wires.
 * A small grey image is drawn in memory, so no OpenCV is needed.
 */
class PinBridgeTest {

    /** White page with black lines 3 px thick along [lines]. */
    private class Page(val w: Int, val h: Int, lines: List<Segment>) {
        private val px = IntArray(w * h) { 255 }
        init {
            for (l in lines) {
                val n = (hypot(l.x2 - l.x1, l.y2 - l.y1) * 2).toInt().coerceAtLeast(1)
                for (i in 0..n) {
                    val x = l.x1 + (l.x2 - l.x1) * i / n
                    val y = l.y1 + (l.y2 - l.y1) * i / n
                    for (dx in -1..1) for (dy in -1..1) {
                        val xi = (x + dx).toInt(); val yi = (y + dy).toInt()
                        if (xi in 0 until w && yi in 0 until h) px[yi * w + xi] = 0
                    }
                }
            }
        }
        fun reader(): (Float, Float) -> Int = { x, y ->
            val xi = x.toInt(); val yi = y.toInt()
            if (xi < 0 || yi < 0 || xi >= w || yi >= h) -1 else px[yi * w + xi]
        }
    }

    private val nand = Block(Gate.NAND.markerId, 600f, 400f)
    private val jx = nand.p(-2.2f, 0f).x
    private val leadA = Segment(jx, nand.inA.y, nand.inA.x, nand.inA.y)
    private val leadB = Segment(jx, nand.inB.y, nand.inB.x, nand.inB.y)
    private val trunk = Segment(nand.p(-4f, 0f).x, nand.cy, jx, nand.cy)
    private val joint = Segment(jx, nand.inA.y, jx, nand.inB.y)          // 0.6 side: the piece that gets missed

    @Test
    fun joiningPieceInThePhoto_isAdded_whenTheDetectorMissedIt() {
        val page = Page(1000, 800, listOf(leadA, leadB, trunk, joint))
        val added = pinBridges(page.reader(), listOf(leadA, leadB, trunk), listOf(nand.marker), SIDE)

        assertEquals(1, added.size)
        val b = added.single()
        assertTrue("near the joint: $b", abs(b.x1 - jx) < 0.1f * SIDE && abs(b.x2 - jx) < 0.1f * SIDE)

        // With the piece added, the whole wire is one tied input on A and B (no phantom second input)
        val g = extractCircuit(frame(listOf(nand), listOf(leadA, leadB, trunk) + added + outputWire(nand)))
        assertEquals(1, g.ports.count { it.direction == PortDirection.IN })
        assertTrue(g.issues.isEmpty())
    }

    @Test
    fun paperBetweenTwoSeparateWires_addsNothing() {
        val a = Segment(nand.p(-4f, -0.3f).x, nand.inA.y, nand.inA.x, nand.inA.y)
        val b = Segment(nand.p(-4f, 0.3f).x, nand.inB.y, nand.inB.x, nand.inB.y)
        val page = Page(1000, 800, listOf(a, b))
        assertTrue(pinBridges(page.reader(), listOf(a, b), listOf(nand.marker), SIDE).isEmpty())
    }

    @Test
    fun lineExtendedAcrossPaperOntoAnotherWire_isCutBackToItsInk() {
        // A vertical wire stops 0.62 s below a horizontal wire; the line detector reported it running on up to
        // the horizontal wire (sheets C16, C26, C36). The part over paper is cut off; a line with no gap is kept.
        val y0 = 400f
        val top = Segment(200f, y0, 800f, y0)
        val vertical = Segment(500f, y0 + 0.62f * SIDE, 500f, y0 + 4 * SIDE)
        val page = Page(1000, 800, listOf(top, vertical))
        val reported = Segment(500f, y0 + 4 * SIDE, 500f, y0)                  // runs on to the horizontal wire

        val out = trimPaperTails(page.reader(), listOf(reported, top), SIDE)
        val v = out[0]
        assertTrue("cut back near y0 + 0.62 s: $v", abs(minOf(v.y1, v.y2) - (y0 + 0.62f * SIDE)) < 0.12f * SIDE)
        assertEquals(y0 + 4 * SIDE, maxOf(v.y1, v.y2), 0.5f)
        assertEquals(top, out[1])
    }

    @Test
    fun partlyDetectedLine_isExtendedToTheEndsOfItsInk_butNotAcrossPaperOrPastACorner() {
        // Ink: a straight wire from x=100 to x=500 at y=300 that turns down at x=500; a separate wire from x=540 on.
        val wire = Segment(100f, 300f, 500f, 300f)
        val down = Segment(500f, 300f, 500f, 450f)
        val separate = Segment(540f, 300f, 800f, 300f)
        val page = Page(1000, 800, listOf(wire, down, separate))
        val detected = Segment(220f, 300f, 330f, 300f)                     // the detector found only this part

        val out = extendAlongInk(page.reader(), listOf(detected), SIDE).single()
        assertEquals(100f, minOf(out.x1, out.x2), 0.1f * SIDE)            // back to the wire's free end
        assertEquals(500f, maxOf(out.x1, out.x2), 0.1f * SIDE)            // up to the corner, not across the gap
        assertEquals(300f, out.y1, 0.5f)
    }

    @Test
    fun oneInputGate_getsNoJoiningPiece() {
        val not = Block(Gate.NOT.markerId, 600f, 400f)
        val page = Page(1000, 800, listOf(leadA, leadB, joint))
        assertTrue(pinBridges(page.reader(), listOf(leadA, leadB), listOf(not.marker), SIDE).isEmpty())
    }
}
