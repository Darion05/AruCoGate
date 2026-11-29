package com.arucogate.compile

import com.arucogate.Block
import com.arucogate.Gate
import com.arucogate.IssueKind
import com.arucogate.Json
import com.arucogate.Pt
import com.arucogate.SIDE
import com.arucogate.Segment
import com.arucogate.assertIrV1
import com.arucogate.edgeStrings
import com.arucogate.extractCircuit
import com.arucogate.frame
import com.arucogate.inputWire
import com.arucogate.link
import com.arucogate.outputWire
import com.arucogate.toIrJson
import com.arucogate.wire
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * One signal name per electrical net across the P8A / P8B seam (SRS VR-11, P8A-FR-05): P8A writes the IR for synthetic boards,
 * P8B reads it, and the generated VHDL keeps the intended connectivity. Covers a branch to a circuit output, branching to
 * several gates, tied inputs, one gate output on two wires, and contention (which must remain two drivers, VR-05).
 * Synthetic boards only: no camera, no device, no GHDL here.
 */
class NetNamingSeamTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class Result(val ir: String, val edges: List<String>, val outcome: CompileOutcome, val issues: List<IssueKind>)

    private fun run(blocks: List<Block>, segs: List<Segment>): Result {
        val graph = extractCircuit(frame(blocks, segs))
        val ir = toIrJson(graph, "net_demo")
        val root = assertIrV1(ir)   // includes the invariant: one name per source terminal
        return Result(ir, edgeStrings(root), P8bVhdlCompiler(tmp.newFolder()).compile(ir), graph.issues.map { it.kind })
    }

    private fun vhdl(r: Result): String {
        assertTrue("expected Generated, was ${r.outcome}; edges ${r.edges}", r.outcome is CompileOutcome.Generated)
        return (r.outcome as CompileOutcome.Generated).vhdlText
    }

    private val S = SIDE

    @Test fun aBranchToACircuitOutput_sharesTheNetsName_andKeepsItsConnectivity() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val not = Block(Gate.NOT.markerId, 500f + 5 * S, 500f)
        val jx = and.p(2.5f, 0f).x
        val branch = wire(Pt(jx, and.out.y), Pt(jx, and.out.y + 3 * S))
        val r = run(listOf(and, not), inputWire(and, 0) + inputWire(and, 1) + wire(and.out, not.inOnly) + branch + outputWire(not))
        assertTrue(r.edges.toString(), "node_1.Z->PORT:out_z.in@sig_1" in r.edges && "node_1.Z->node_2.A@sig_1" in r.edges)
        val v = vhdl(r)
        assertTrue(v, v.contains("out_z <= sig_1;") && v.contains("A => in_a, B => in_b, Z => sig_1") && v.contains("A => sig_1, Z => out_z1"))
    }

    @Test fun oneOutputBranchingToSeveralGates_sharesOneName() {
        val a = Block(Gate.AND.markerId, 500f, 1000f)
        val b = Block(Gate.OR.markerId, 500f + 8 * S, 700f)    // far enough that the shared elbow does not touch the B input wires
        val c = Block(Gate.NOR.markerId, 500f + 8 * S, 1300f)
        val segs = inputWire(a, 0) + inputWire(a, 1) + link(a, b, 0) + link(a, c, 0) +
            inputWire(b, 1) + inputWire(c, 1) + outputWire(b) + outputWire(c)
        val r = run(listOf(a, b, c), segs)
        val toGates = r.edges.filter { it.startsWith("node_1.Z->node_") }
        assertEquals(r.edges.toString(), 2, toGates.size)
        assertEquals(1, toGates.map { it.substringAfter('@') }.toSet().size)
        assertTrue(vhdl(r).contains("signal sig_1"))
    }

    @Test fun tiedInputs_oneOutputOnBothInputsOfAGate_shareOneName() {
        val a = Block(Gate.AND.markerId, 500f, 1000f)
        val x = Block(Gate.XOR.markerId, 500f + 6 * S, 1000f)
        val segs = inputWire(a, 0) + inputWire(a, 1) + link(a, x, 0) + link(a, x, 1) + outputWire(x)
        val r = run(listOf(a, x), segs)
        assertEquals(listOf("node_1.Z->node_2.A@sig_1", "node_1.Z->node_2.B@sig_1"), r.edges.filter { it.startsWith("node_1.Z") })
        assertTrue(vhdl(r).contains("A => sig_1, B => sig_1"))
    }

    @Test fun aCircuitInputTiedToBothInputsOfAGate_usesTheInputsName() {
        val g = Block(Gate.XOR.markerId, 500f, 500f)
        val tied = wire(g.p(-3f, 0f), Pt(g.p(-2f, 0f).x, g.p(-2f, 0f).y)) +
            wire(Pt(g.p(-2f, 0f).x, g.p(-2f, 0f).y), Pt(g.p(-2f, -0.3f).x, g.p(-2f, -0.3f).y), g.inA) +
            wire(Pt(g.p(-2f, 0f).x, g.p(-2f, 0f).y), Pt(g.p(-2f, 0.3f).x, g.p(-2f, 0.3f).y), g.inB)
        val r = run(listOf(g), tied + outputWire(g))
        val fromInput = r.edges.filter { it.startsWith("PORT:in_a") }
        assertTrue(r.edges.toString(), fromInput.size == 2 && fromInput.all { it.endsWith("@in_a") })
        assertTrue(vhdl(r).contains("A => in_a, B => in_a"))
    }

    @Test fun twoSeparateWiresFromOneGateOutput_areOneNet_withOneName() {
        val a = Block(Gate.AND.markerId, 500f, 700f)
        val not = Block(Gate.NOT.markerId, 500f + 6 * S, 700f)
        // One wire from the output to the NOT; a second, separate wire that leaves the same output pin 0.55 sides lower (more than
        // the 0.5-side link gap, so it is not merged into the first) and ends in open space: a circuit output.
        val second = wire(Pt(a.out.x, a.out.y + 0.55f * S), Pt(a.out.x + 2.5f * S, a.out.y + 0.55f * S))
        val r = run(listOf(a, not), inputWire(a, 0) + inputWire(a, 1) + wire(a.out, not.inOnly) + second + outputWire(not))
        val fromGate1 = r.edges.filter { it.startsWith("node_1.Z") }
        // The case must really occur: the gate output reaches both the NOT and a circuit output, over two wires.
        assertTrue("the second wire must attach, edges: ${r.edges}", fromGate1.size == 2 && fromGate1.any { it.contains("->PORT:") } && fromGate1.any { it.contains("->node_2.A") })
        assertEquals(fromGate1.toString(), setOf("sig_1"), fromGate1.map { it.substringAfter('@') }.toSet())
        assertTrue(vhdl(r).contains("sig_1"))
    }

    @Test fun contentionStaysTwoDriversOnOneSignal_VR05_notANamingFault() {
        val a = Block(Gate.AND.markerId, 500f, 700f)
        val o = Block(Gate.OR.markerId, 500f, 1400f)
        val n = Block(Gate.NOT.markerId, 500f + 6 * S, 1050f)
        val r = run(listOf(a, o, n), inputWire(a, 0) + inputWire(a, 1) + inputWire(o, 0) + inputWire(o, 1) + link(a, n, 0) + link(o, n, 0) + outputWire(n))
        assertTrue(r.issues.toString(), IssueKind.CONTENTION in r.issues)
        val rejected = r.outcome as CompileOutcome.Rejected
        assertTrue(rejected.diagnostics.toString(), rejected.diagnostics.any { it.ruleId == "VR-05" })
        assertTrue(rejected.diagnostics.none { it.ruleId == "VR-11" })
    }
}
