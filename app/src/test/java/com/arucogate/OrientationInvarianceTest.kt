package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The logical circuit must not change when the board is turned: same gate numbers, same connections, same port names
 * and the same IR text (the IR carries no geometry, so whole strings are compared). Turning means the sheet or the
 * phone is rotated, which turns every marker and every wire in the picture together.
 */
class OrientationInvarianceTest {

    private val base: FrameMarkers = sampleCircuit().let { (blocks, segs) -> frame(blocks, segs) }
    private fun ir(f: FrameMarkers) = toIrJson(extractCircuit(f), "orientation_test")

    @Test fun theSampleCircuitReadsAsExpectedUpright() {
        val g = extractCircuit(base)
        assertTrue("issues: ${g.issues}", g.issues.isEmpty())
        assertEquals(listOf("NOR", "AND", "NOT", "XOR", "NAND"), g.nodes.map { it.gate.name })
        assertEquals(
            listOf("in_a → 1 NOR, pin A", "in_b → 1 NOR, pin B", "in_c → 2 AND, pin B", "in_d → 4 XOR, pin B", "in_e → 5 NAND, pin B",
                "1 NOR → 2 AND, pin A", "2 AND → 3 NOT, pin A", "3 NOT → 4 XOR, pin A", "4 XOR → 5 NAND, pin A", "5 NAND → out_z"),
            g.connectionLines()
        )
    }

    @Test fun rotatingTheBoard_by0_90_180_270_andOtherAngles_givesTheSameIr() {
        val expected = ir(base)
        for (deg in listOf(0.0, 90.0, 180.0, 270.0, 37.0, -20.0, 135.0, 200.0)) {
            assertEquals("rotated by $deg degrees", expected, ir(turned(base, deg)))
        }
    }

    @Test fun gateNumbers_connectionsAndPortNames_areTheSameWhenTurned() {
        val ref = extractCircuit(base)
        for (deg in listOf(90.0, 180.0, 270.0)) {
            val g = extractCircuit(turned(base, deg))
            assertEquals("gates at $deg", ref.nodes.map { it.id to it.gate }, g.nodes.map { it.id to it.gate })
            assertEquals("connections at $deg", ref.connectionLines(), g.connectionLines())
            assertEquals("ports at $deg", ref.ports.map { it.name to it.direction }, g.ports.map { it.name to it.direction })
            assertEquals("signals at $deg", ref.edges.map { it.signalName }, g.edges.map { it.signalName })
        }
    }

    @Test fun theOrderOfTheMarkerAndSegmentListsDoesNotMatter() {
        val expected = ir(base)
        for (deg in listOf(0.0, 90.0, 180.0, 270.0)) {
            val t = turned(base, deg)
            assertEquals("reversed lists at $deg", expected, ir(t.copy(markers = t.markers.reversed(), segments = t.segments.reversed())))
            val rnd = java.util.Random(deg.toLong() + 1)
            repeat(5) {
                assertEquals("shuffled at $deg", expected, ir(t.copy(markers = t.markers.shuffled(rnd), segments = t.segments.shuffled(rnd))))
            }
        }
    }

    @Test fun gateOrder_comesFromTheBoard_notFromTheImageAxes() {
        // The same row of gates, laid out along a diagonal of the picture.
        val row = sampleCircuit().first.map { it.marker }
        for (deg in listOf(0.0, 90.0, 180.0, 270.0, 45.0)) {
            val t = turned(FrameMarkers(row, 4000, 3000), deg)
            assertEquals("order at $deg", listOf("NOR", "AND", "NOT", "XOR", "NAND"), gatesLeftToRight(t.markers).map { it.second.name })
        }
    }

    @Test fun oneBlockSetDownTurned_doesNotChangeTheOrder_whereverItIsInTheList() {
        val blocks = sampleCircuit().first.toMutableList()
        // The NOT block is physically turned 90 degrees on the sheet; its marker turns with it.
        blocks[2] = Block(Gate.NOT.markerId, blocks[2].cx, blocks[2].cy, rotDeg = 90f)
        val markers = blocks.map { it.marker }
        val expected = listOf("NOR", "AND", "NOT", "XOR", "NAND")
        for (deg in listOf(0.0, 90.0, 180.0, 270.0)) {
            val t = turned(FrameMarkers(markers, 4000, 3000), deg).markers
            for (variant in listOf(t, t.reversed(), listOf(t[2]) + t.filterIndexed { i, _ -> i != 2 })) {
                assertEquals("at $deg with the turned block first/last", expected, gatesLeftToRight(variant).map { it.second.name })
            }
        }
    }

    @Test fun twoGatesInTheSameColumn_areOrderedTopToBottomOfTheBoard() {
        val a = Block(Gate.AND.markerId, 1000f, 1000f).marker
        val o = Block(Gate.OR.markerId, 1003f, 1400f).marker   // 3 px to the right, 400 px below
        for (deg in listOf(0.0, 90.0, 180.0, 270.0)) {
            val t = turned(FrameMarkers(listOf(o, a), 4000, 3000), deg).markers
            assertEquals("at $deg", listOf("AND", "OR"), gatesLeftToRight(t).map { it.second.name })
        }
    }
}
