package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SignalColors.kt and WireTrace: one colour scheme for the review screen and the debug dump. */
class SignalColorsTest {

    private fun graph(turn: Double = 0.0): CircuitGraph {
        val (blocks, segs) = sampleCircuit()
        return extractCircuit(turned(frame(blocks, segs), turn))
    }

    @Test fun inputsAreBlue_outputsOrange_contentionRed_andEachSignalHasItsOwnColour() {
        val g = graph()
        val colors = SignalColors.signalColors(g)
        assertEquals(listOf("sig_1", "sig_2", "sig_3", "sig_4"), colors.keys.toList())
        assertEquals("every signal has a different colour", 4, colors.values.toSet().size)
        assertEquals(SignalColors.INPUT, SignalColors.of(ConnectionKind.INPUT_PORT, "in_a", colors))
        assertEquals(SignalColors.OUTPUT, SignalColors.of(ConnectionKind.OUTPUT_PORT, "out_z", colors))
        assertEquals(SignalColors.CONFLICT, SignalColors.of(ConnectionKind.CONFLICT, "sig_1", colors))
        assertNotEquals(SignalColors.INPUT, SignalColors.OUTPUT)
    }

    @Test fun moreSignalsThanColours_reuseColoursInOrder() {
        val names = (1..10).map { "sig_$it" }
        val g = CircuitGraph(emptyList(), emptyList(), names.map {
            GraphEdge("e", "node_1", "Z", "node_2", "A", it, Pt(0f, 0f), Pt(1f, 1f), ConnectionKind.GATE_TO_GATE)
        }, emptyList())
        val colors = SignalColors.signalColors(g)
        assertEquals(colors["sig_1"], colors["sig_9"])
        assertEquals(10, colors.size)
    }

    // ---- wire traces: the pieces of each wire with its signal ----

    @Test fun everyDetectedPieceBelongsToExactlyOneTrace() {
        val (blocks, segs) = sampleCircuit()
        val g = extractCircuit(frame(blocks, segs))
        assertEquals(segs.size, g.wires.sumOf { it.segments.size })
        assertEquals(segs.toSet(), g.wires.flatMap { it.segments }.toSet())
    }

    @Test fun traceSignalsAndKindsMatchTheExportedConnections() {
        val g = graph()
        assertEquals(listOf("in_a", "in_b", "in_c", "in_d", "in_e"), g.wires.filter { it.kind == ConnectionKind.INPUT_PORT }.map { it.signal })
        assertEquals(listOf("out_z"), g.wires.filter { it.kind == ConnectionKind.OUTPUT_PORT }.map { it.signal })
        assertEquals(listOf("sig_1", "sig_2", "sig_3", "sig_4"), g.wires.filter { it.kind == ConnectionKind.GATE_TO_GATE }.map { it.signal })
        // every signal named by an edge has a trace of the same name
        assertTrue(g.edges.map { it.signalName }.toSet().all { s -> g.wires.any { it.signal == s } })
    }

    @Test fun theTracesDoNotDependOnHowTheBoardIsTurned() {
        val ref = graph().wires.map { it.signal to it.kind to it.segments.size }
        for (deg in listOf(90.0, 180.0, 270.0, 37.0)) {
            assertEquals("at $deg", ref, graph(deg).wires.map { it.signal to it.kind to it.segments.size })
        }
    }

    @Test fun aNetThatAlsoFeedsACircuitOutput_isDrawnOnceAsItsSignal() {
        // one gate whose output wire goes to the next gate and also has an open end
        val a = Block(Gate.AND.markerId, 500f, 500f)
        val n = Block(Gate.NOT.markerId, 500f + 5 * SIDE, 500f)
        val tapped = wire(a.out, Pt((a.out.x + n.inOnly.x) / 2, a.out.y), n.inOnly) +
            wire(Pt((a.out.x + n.inOnly.x) / 2, a.out.y), Pt((a.out.x + n.inOnly.x) / 2, a.out.y + 4 * SIDE))
        val g = extractCircuit(frame(listOf(a, n), inputWire(a, 0) + inputWire(a, 1) + tapped + outputWire(n)))
        val signals = g.wires.map { it.signal }
        assertEquals("no signal is drawn twice: $signals", signals.size, signals.toSet().size)
    }
}
