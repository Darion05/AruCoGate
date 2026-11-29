package com.arucogate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Graph extraction (Netlist.kt extractCircuit) and Circuit Graph IR v1 serialisation (toIrJson).
 * Every test checks the logical circuit - node IDs, gate types, terminals, ports, edges,
 * signals and issues - and that the JSON is valid IR v1 (assertIrV1), not only that JSON was produced.
 */
class CircuitGraphTest {

    private val gap = 7 * SIDE   // independent blocks: free wire ends stay out of each other's reach

    private fun build(blocks: List<Block>, segs: List<Segment>, name: String = "test_circuit"): Pair<CircuitGraph, Map<String, Any?>> {
        val g = extractCircuit(frame(blocks, segs))
        return g to assertIrV1(toIrJson(g, name))
    }

    private fun kinds(g: CircuitGraph) = g.issues.map { it.kind }

    // ---- 1. single gate, all inputs connected: identical to P8B's reference example ----

    @Test
    fun singleAnd_allConnected_matchesP8bReferenceExample() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val (g, root) = build(listOf(and), fullyWired(and), "p8a_test_circuit")

        val expected = Json.parse(javaClass.getResource("/ir/p8b_example_single_and.json")!!.readText())
        assertEquals(expected, root)
        assertTrue(g.issues.isEmpty())
    }

    @Test
    fun connectionLines_listEveryEdgeInPlainText_withGateNumbersAndPins() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val not = Block(Gate.NOT.markerId, 500f + 5 * SIDE, 500f)
        val (g, _) = build(listOf(and, not), inputWire(and, 0) + inputWire(and, 1) + link(and, not, 0) + outputWire(not))
        assertEquals(
            listOf("in_a → 1 AND, pin A", "in_b → 1 AND, pin B", "1 AND → 2 NOT, pin A", "2 NOT → out_z"),
            g.connectionLines()
        )
        assertEquals(3, gateNumber("node_3"))
    }

    // ---- 2. multiple connected gates ----

    @Test
    fun andIntoNot_isOneInternalSignal() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val not = Block(Gate.NOT.markerId, 500f + 5 * SIDE, 500f)
        val segs = inputWire(and, 0) + inputWire(and, 1) + link(and, not, 0) + outputWire(not)
        val (g, root) = build(listOf(and, not), segs)

        assertEquals(listOf("AND", "NOT"), g.nodes.map { it.gate.name })
        assertEquals(listOf("in_a:IN", "in_b:IN", "out_z:OUT"), portStrings(root))
        assertEquals(
            listOf(
                "PORT:in_a.out->node_1.A@in_a",
                "PORT:in_b.out->node_1.B@in_b",
                "node_1.Z->node_2.A@sig_1",
                "node_2.Z->PORT:out_z.in@out_z"
            ),
            edgeStrings(root)
        )
        assertTrue(g.issues.isEmpty())
    }

    @Test
    fun threeGateTree_signalsNumberedInWireOrder() {
        // (in_a AND in_b) -> OR.A ; (in_c NAND in_d) -> OR.B ; OR -> out_z
        val and = Block(Gate.AND.markerId, 400f, 300f)
        val nand = Block(Gate.NAND.markerId, 400f, 300f + 4 * SIDE)
        val or = Block(Gate.OR.markerId, 400f + 6 * SIDE, 300f + 2 * SIDE)
        val segs = fullyWired(and).dropLast(1) + fullyWired(nand).dropLast(1) +
            link(and, or, 0) + link(nand, or, 1) + outputWire(or)
        val (g, root) = build(listOf(and, nand, or), segs)

        // nodes are numbered left to right; AND and NAND share x, so detection order breaks the tie
        assertEquals(setOf("AND", "NAND"), g.nodes.take(2).map { it.gate.name }.toSet())
        assertEquals("OR", g.nodes[2].gate.name)
        val e = edgeStrings(root)
        assertEquals(4, e.count { it.startsWith("PORT:in_") })
        assertEquals(2, e.count { it.contains("->node_3.") })
        assertEquals(setOf("sig_1", "sig_2"), e.filter { it.contains("->node_3.") }.map { it.substringAfter('@') }.toSet())
        assertEquals(listOf("node_3.Z->PORT:out_z.in@out_z"), e.filter { it.contains("PORT:out") })
        assertTrue(g.issues.isEmpty())
    }

    // ---- 3. multiple primary inputs (including one wire fanning out) ----

    @Test
    fun twoGates_fourPrimaryInputs_orderedByGateThenPin() {
        val g1 = Block(Gate.OR.markerId, 500f, 500f)
        val g2 = Block(Gate.XOR.markerId, 500f + gap, 500f)
        val (_, root) = build(listOf(g1, g2), fullyWired(g1) + fullyWired(g2))

        assertEquals(listOf("in_a:IN", "in_b:IN", "in_c:IN", "in_d:IN", "out_z:OUT", "out_z1:OUT"), portStrings(root))
        val e = edgeStrings(root)
        assertTrue("PORT:in_a.out->node_1.A@in_a" in e)
        assertTrue("PORT:in_b.out->node_1.B@in_b" in e)
        assertTrue("PORT:in_c.out->node_2.A@in_c" in e)
        assertTrue("PORT:in_d.out->node_2.B@in_d" in e)
    }

    @Test
    fun oneInputWireFansOutToTwoGates_isOnePortWithTwoEdges() {
        val top = Block(Gate.AND.markerId, 600f, 400f)
        val bottom = Block(Gate.OR.markerId, 600f, 400f + 4 * SIDE)
        val jx = top.inB.x - SIDE           // junction column left of both blocks
        val trunk = wire(Pt(jx - 2.5f * SIDE, 400f + 2 * SIDE), Pt(jx, 400f + 2 * SIDE))
        val branchTop = wire(Pt(jx, 400f + 2 * SIDE), Pt(jx, top.inB.y), top.inB)
        val branchBottom = wire(Pt(jx, 400f + 2 * SIDE), Pt(jx, bottom.inA.y), bottom.inA)
        val segs = trunk + branchTop + branchBottom + inputWire(top, 0) + inputWire(bottom, 1) +
            outputWire(top) + outputWire(bottom)
        val (g, root) = build(listOf(top, bottom), segs)

        val e = edgeStrings(root)
        val shared = e.filter { it.contains("->node_1.B") || it.contains("->node_2.A") }
        assertEquals(2, shared.size)
        assertEquals("both branches come from the same port", 1, shared.map { it.substringBefore(".out") }.toSet().size)
        assertEquals(3, portStrings(root).count { it.endsWith(":IN") })
        assertTrue(g.issues.isEmpty())
    }

    // ---- 3b. one wire into both inputs of one gate (SRS 1.3.1.8: tied inputs are supported) ----

    @Test
    fun tiedInputs_oneWireIntoBothPins_isOnePortFeedingAAndB() {
        val nand = Block(Gate.NAND.markerId, 600f, 600f)
        val jx = nand.p(-1.6f, 0f).x
        val trunk = wire(nand.p(-3.5f, 0f), Pt(jx, nand.cy))
        val split = wire(Pt(jx, nand.inA.y), Pt(jx, nand.inB.y))
        val toA = wire(Pt(jx, nand.inA.y), nand.inA)
        val toB = wire(Pt(jx, nand.inB.y), nand.inB)
        val (g, root) = build(listOf(nand), trunk + split + toA + toB + outputWire(nand))

        assertEquals(listOf("in_a:IN", "out_z:OUT"), portStrings(root))
        assertEquals(
            listOf("PORT:in_a.out->node_1.A@in_a", "PORT:in_a.out->node_1.B@in_a", "node_1.Z->PORT:out_z.in@out_z"),
            edgeStrings(root)
        )
        assertTrue(g.issues.isEmpty())
    }

    @Test
    fun oneOutputIntoBothPinsOfTheNextGate_isOneSignalOnAAndB() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val nor = Block(Gate.NOR.markerId, 500f + 5 * SIDE, 500f)
        val jx = nor.p(-1.6f, 0f).x
        val net = wire(and.out, Pt(jx, and.out.y)) + wire(Pt(jx, nor.inA.y), Pt(jx, nor.inB.y)) +
            wire(Pt(jx, nor.inA.y), nor.inA) + wire(Pt(jx, nor.inB.y), nor.inB)
        val (g, root) = build(listOf(and, nor), inputWire(and, 0) + inputWire(and, 1) + net + outputWire(nor))

        val e = edgeStrings(root)
        assertTrue("node_1.Z->node_2.A@sig_1" in e)
        assertTrue("node_1.Z->node_2.B@sig_1" in e)
        assertEquals(listOf("in_a:IN", "in_b:IN", "out_z:OUT"), portStrings(root))
        assertTrue(g.issues.isEmpty())
    }

    // ---- 3c. one gate output feeding another gate and a circuit output (SRS 1.3.1.8) ----

    @Test
    fun gateOutputToAGateAndAnOpenEnd_isAlsoACircuitOutput() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val not = Block(Gate.NOT.markerId, 500f + 5 * SIDE, 500f)
        val jx = and.p(2.5f, 0f).x
        val branch = wire(Pt(jx, and.out.y), Pt(jx, and.out.y + 3 * SIDE))   // ends in open space: a circuit output
        val segs = inputWire(and, 0) + inputWire(and, 1) + wire(and.out, not.inOnly) + branch + outputWire(not)
        val (g, root) = build(listOf(and, not), segs)

        assertEquals(listOf("in_a:IN", "in_b:IN", "out_z:OUT", "out_z1:OUT"), portStrings(root))
        assertEquals(
            listOf(
                "PORT:in_a.out->node_1.A@in_a",
                "PORT:in_b.out->node_1.B@in_b",
                "node_1.Z->node_2.A@sig_1",
                "node_1.Z->PORT:out_z.in@sig_1",   // the branch to the circuit output shares the net's name (SRS VR-11)
                "node_2.Z->PORT:out_z1.in@out_z1"
            ),
            edgeStrings(root)
        )
        assertTrue(g.issues.isEmpty())
    }

    @Test
    fun gateToGateWireWithAGapAtItsCorner_getsNoOutputPort() {
        // A bent link whose pieces stop 0.4 s short of the corner (below LINK_GAP, so still one wire):
        // the gap is not an open end, so no circuit output is added.
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val not = Block(Gate.NOT.markerId, 500f + 5 * SIDE, 500f + 3 * SIDE)
        val mx = (and.out.x + not.inOnly.x) / 2
        val link = wire(and.out, Pt(mx, and.out.y)) + wire(Pt(mx, and.out.y + 0.4f * SIDE), Pt(mx, not.inOnly.y)) +
            wire(Pt(mx, not.inOnly.y), not.inOnly)
        val (g, root) = build(listOf(and, not), inputWire(and, 0) + inputWire(and, 1) + link + outputWire(not))

        assertEquals(listOf("in_a:IN", "in_b:IN", "out_z:OUT"), portStrings(root))
        assertTrue("node_1.Z->node_2.A@sig_1" in edgeStrings(root))
        assertTrue(g.issues.isEmpty())
    }

    // ---- 4. multiple primary outputs ----

    @Test
    fun twoOutputs_namedOutZThenOutZ1ByGateOrder() {
        val g1 = Block(Gate.NAND.markerId, 500f, 500f)
        val g2 = Block(Gate.NOR.markerId, 500f + gap, 500f)
        val (_, root) = build(listOf(g2, g1), fullyWired(g1) + fullyWired(g2))   // listed out of order

        val e = edgeStrings(root)
        assertTrue("node_1.Z->PORT:out_z.in@out_z" in e)
        assertTrue("node_2.Z->PORT:out_z1.in@out_z1" in e)
        assertEquals(listOf("NAND", "NOR"), (root["nodes"] as List<*>).map { (it as Map<*, *>)["type"] })
    }

    // ---- 5. unwired gate input (L2): no invented port, reported, exported floating ----

    @Test
    fun unwiredInput_isNotTurnedIntoAPort_andIsReported() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val (g, root) = build(listOf(and), inputWire(and, 0) + outputWire(and))

        assertEquals(listOf("in_a:IN", "out_z:OUT"), portStrings(root))
        assertEquals(listOf("PORT:in_a.out->node_1.A@in_a", "node_1.Z->PORT:out_z.in@out_z"), edgeStrings(root))
        assertEquals(listOf(IssueKind.UNWIRED_INPUT), kinds(g))
        assertTrue(g.issues[0].message.startsWith("Input B of node_1 (AND)"))
        assertTrue(g.blockingIssues.isEmpty())
        assertEquals(1, g.warnings.size)
    }

    @Test
    fun unwiredOutput_getsNoInventedPort_andIsReported() {
        val not = Block(Gate.NOT.markerId, 500f, 500f)
        val (g, root) = build(listOf(not), inputWire(not, 0))

        assertEquals(listOf("in_a:IN"), portStrings(root))
        assertEquals(listOf(IssueKind.UNWIRED_OUTPUT), kinds(g))
    }

    // ---- 6. two gate outputs on one signal (L1): preserved for P8B VR-05 ----

    @Test
    fun contention_withLoad_isExportedOnOneSignalWithoutInventedPorts() {
        val and = Block(Gate.AND.markerId, 400f, 300f)
        val or = Block(Gate.OR.markerId, 400f, 300f + 5 * SIDE)
        val not = Block(Gate.NOT.markerId, 400f + 6 * SIDE, 300f + 2.5f * SIDE)
        val jx = and.out.x + 1.5f * SIDE
        val net = wire(and.out, Pt(jx, and.out.y), Pt(jx, not.inOnly.y), not.inOnly) +
            wire(or.out, Pt(jx, or.out.y), Pt(jx, not.inOnly.y))
        val segs = inputWire(and, 0) + inputWire(and, 1) + inputWire(or, 0) + inputWire(or, 1) + net + outputWire(not)
        val (g, root) = build(listOf(and, or, not), segs)

        val drivers = edgeStrings(root).filter { it.endsWith("->node_3.A@sig_1") }
        assertEquals(listOf("node_1.Z->node_3.A@sig_1", "node_2.Z->node_3.A@sig_1"), drivers)
        // old behaviour invented out_z/out_z1 for node_1 and node_2; now only NOT's real output exists
        assertEquals(listOf("out_z:OUT"), portStrings(root).filter { it.endsWith(":OUT") })
        assertEquals(listOf(IssueKind.CONTENTION), kinds(g))
        assertEquals(listOf("node_1", "node_2"), g.issues[0].nodeIds)
        assertTrue(g.edges.filter { it.signalName == "sig_1" }.all { it.kind == ConnectionKind.CONFLICT })
        assertTrue(g.blockingIssues.isEmpty())
    }

    @Test
    fun contention_outputsOnly_blocksApproval_andInventsNothing() {
        val a = Block(Gate.AND.markerId, 400f, 300f)
        val b = Block(Gate.OR.markerId, 400f, 300f + 4 * SIDE)
        val jx = a.out.x + 1.5f * SIDE
        val net = wire(a.out, Pt(jx, a.out.y), Pt(jx, b.out.y), b.out)
        val segs = inputWire(a, 0) + inputWire(a, 1) + inputWire(b, 0) + inputWire(b, 1) + net
        val (g, root) = build(listOf(a, b), segs)

        assertEquals(listOf(IssueKind.CONTENTION_NO_LOAD), kinds(g))
        assertEquals(1, g.blockingIssues.size)
        assertNotNull(graphProblem(g))
        assertTrue(portStrings(root).none { it.endsWith(":OUT") })
        assertTrue(edgeStrings(root).none { it.contains(".Z->") })
    }

    // ---- 7. disconnected gates ----

    @Test
    fun disconnectedGates_haveNoPortsOrEdges_andEveryPinIsReported() {
        val a = Block(Gate.AND.markerId, 500f, 500f)
        val n = Block(Gate.NOT.markerId, 500f + gap, 500f)
        val (g, root) = build(listOf(a, n), emptyList())

        assertTrue(portStrings(root).isEmpty())
        assertTrue(edgeStrings(root).isEmpty())
        assertEquals(listOf("node_1", "node_2"), g.nodes.map { it.id })
        assertEquals(3, kinds(g).count { it == IssueKind.UNWIRED_INPUT })
        assertEquals(2, kinds(g).count { it == IssueKind.UNWIRED_OUTPUT })
    }

    // ---- 8. several segments joined into one connection ----

    @Test
    fun brokenAndBentWire_isJoinedIntoOneConnection() {
        val and = Block(Gate.AND.markerId, 600f, 600f)
        val gapPx = 0.3f * SIDE   // below LINK_GAP (0.5 s): pieces belong to one wire
        val y = and.inA.y
        val pieces = listOf(
            Segment(and.inA.x - 4 * SIDE, y - 2 * SIDE, and.inA.x - 4 * SIDE, y),        // vertical lead-in
            Segment(and.inA.x - 4 * SIDE + gapPx, y, and.inA.x - 2 * SIDE, y),
            Segment(and.inA.x - 2 * SIDE + gapPx, y, and.inA.x - SIDE, y),
            Segment(and.inA.x - SIDE + gapPx, y, and.inA.x, y)
        )
        val (g, root) = build(listOf(and), pieces + inputWire(and, 1) + outputWire(and))

        assertEquals(listOf("in_a:IN", "in_b:IN", "out_z:OUT"), portStrings(root))
        assertEquals(1, edgeStrings(root).count { it.endsWith("->node_1.A@in_a") })
        assertTrue(g.issues.isEmpty())
    }

    @Test
    fun cornerOfTheBWireBelowTheParallelAWire_staysASeparateWire() {
        // Two gates feed pins A and B of a third. The B wire turns its corner below the straight A wire (pins A
        // and B are 0.6 s apart; on an image the detected corner ends up about 0.45 s from the A line, within
        // LINK_GAP). The corner already joins its own pieces, so it is not bridged to the A wire: two
        // signals, no contention (seen as contention on layout sheets C16, C26, C36).
        val g1 = Block(Gate.AND.markerId, 500f, 500f - 2 * SIDE)
        val g2 = Block(Gate.OR.markerId, 500f, 500f + 3 * SIDE)
        val g3 = Block(Gate.NAND.markerId, 500f + 6 * SIDE, 500f)
        val cx = g3.p(-2.5f, 0f).x
        val aWire = wire(g1.out, Pt(g1.p(1.5f, 0f).x, g1.out.y), Pt(g1.p(1.5f, 0f).x, g3.inA.y), g3.inA)
        // the detected vertical overshoots the corner by 0.15 s, so its end is 0.45 s from the A line
        val bWire = wire(g2.out, Pt(cx, g2.out.y), Pt(cx, g3.inB.y - 0.15f * SIDE)) + wire(Pt(cx, g3.inB.y), g3.inB)
        val segs = inputWire(g1, 0) + inputWire(g1, 1) + inputWire(g2, 0) + inputWire(g2, 1) + aWire + bWire + outputWire(g3)
        val (g, root) = build(listOf(g1, g2, g3), segs)

        val e = edgeStrings(root)
        assertTrue(e.toString(), "node_1.Z->node_3.A@sig_1" in e || "node_1.Z->node_3.A@sig_2" in e)
        assertTrue(e.toString(), e.any { it.startsWith("node_2.Z->node_3.B@") })
        assertTrue(g.issues.toString(), g.issues.isEmpty())
    }

    @Test
    fun wireEndsAtPinsAAndB_areNotBridgedToEachOther() {
        // Two separate input wires come in from above and below and end at pins A and B. With line width and a
        // slight slant the detected ends can be 0.45 s apart (within LINK_GAP; pins are 0.6 s apart). An end at a
        // pin joins nothing across a gap: two inputs, no unwired pin (seen on sheets C20, C37, C39).
        val and = Block(Gate.AND.markerId, 600f, 600f)
        val a = wire(and.p(-2.5f, -3f), and.p(-2.5f, -0.225f), and.p(-0.85f, -0.225f))
        val b = wire(and.p(-2.0f, 3f), and.p(-2.0f, 0.225f), and.p(-0.85f, 0.225f))
        val (g, root) = build(listOf(and), a + b + outputWire(and))

        assertEquals(listOf("in_a:IN", "in_b:IN", "out_z:OUT"), portStrings(root))
        assertTrue(g.issues.isEmpty())
    }

    @Test
    fun branchStoppingShortOfItsWire_stillJoins() {
        // A hand-drawn branch that stops 0.45 s short of the wire it joins (a dangling end, within LINK_GAP)
        val top = Block(Gate.AND.markerId, 600f, 400f)
        val bottom = Block(Gate.OR.markerId, 600f, 400f + 4 * SIDE)
        val jx = top.inB.x - SIDE
        val trunk = wire(Pt(jx - 2.5f * SIDE, 400f + 2 * SIDE), Pt(jx, 400f + 2 * SIDE), Pt(jx, top.inB.y), top.inB)
        val branch = wire(Pt(jx - 0.45f * SIDE, bottom.inA.y), bottom.inA)       // stops short of the trunk's vertical
        val stub = wire(Pt(jx, 400f + 2 * SIDE), Pt(jx, bottom.inA.y - 0.45f * SIDE))
        val segs = trunk + stub + branch + inputWire(top, 0) + inputWire(bottom, 1) + outputWire(top) + outputWire(bottom)
        val (g, root) = build(listOf(top, bottom), segs)

        assertEquals(3, portStrings(root).count { it.endsWith(":IN") })
        assertTrue(g.issues.isEmpty())
    }

    // ---- 9. head-on attachment ----

    @Test
    fun wirePassingAlongsideABlock_doesNotConnect() {
        val and = Block(Gate.AND.markerId, 600f, 600f)
        val passing = wire(and.p(-0.85f, -3f), and.p(-0.85f, 3f))   // runs past the input side
        val (g, root) = build(listOf(and), passing + outputWire(and))

        assertTrue(portStrings(root).none { it.endsWith(":IN") })
        assertEquals(2, kinds(g).count { it == IssueKind.UNWIRED_INPUT })
    }

    @Test
    fun wireArrivingAtASteepAngle_doesNotConnect_butHeadOnDoes() {
        val and = Block(Gate.AND.markerId, 600f, 600f)
        // ends at the A pin, but comes almost straight down: ~70 degrees off the line to the centre
        val steep = wire(and.p(-1.3f, -2.5f), and.inA)
        val (g1, _) = build(listOf(and), steep + inputWire(and, 1) + outputWire(and))
        assertEquals(listOf(IssueKind.UNWIRED_INPUT), kinds(g1))

        val (g2, _) = build(listOf(and), fullyWired(and))
        assertTrue(g2.issues.isEmpty())
    }

    @Test
    fun rotatedBlock_pinsFollowMarkerAxes() {
        for (rot in listOf(0f, 37f, 90f, 180f, 270f)) {
            val and = Block(Gate.AND.markerId, 800f, 800f, rotDeg = rot)
            val (g, root) = build(listOf(and), fullyWired(and))
            assertEquals("rot=$rot", listOf("in_a:IN", "in_b:IN", "out_z:OUT"), portStrings(root))
            assertTrue("rot=$rot A", "PORT:in_a.out->node_1.A@in_a" in edgeStrings(root))
            assertTrue("rot=$rot B", "PORT:in_b.out->node_1.B@in_b" in edgeStrings(root))
            assertTrue("rot=$rot", g.issues.isEmpty())
        }
    }

    // ---- 10. incorrect / ambiguous connections ----

    @Test
    fun twoSeparateWiresIntoOnePin_areBothKept_andReported() {
        val and = Block(Gate.AND.markerId, 600f, 600f)
        val fromLeft = wire(and.p(-3f, -0.3f), and.inA)
        val fromAbove = wire(and.p(-0.3f, -3f), and.p(-0.3f, -0.9f))   // head-on, upper half -> pin A
        val (g, root) = build(listOf(and), fromLeft + fromAbove + inputWire(and, 1) + outputWire(and))

        assertEquals(2, edgeStrings(root).count { it.contains("->node_1.A@") })
        assertEquals(listOf(IssueKind.MULTIPLE_DRIVERS), kinds(g))
    }

    @Test
    fun abWiresAtProvisionalTemplateSpacing_mergeButAreNowReported() {
        // BlockTemplate places A/B at y = -/+0.25 s, i.e. 0.5 s apart = LINK_GAP. Parallel wires that
        // close are grouped as one wire, so one pin loses its wire. Previously the fallback hid this
        // by inventing a port; now it is reported as an unwired input.
        val and = Block(Gate.AND.markerId, 600f, 600f)
        val a = wire(and.p(-3f, -0.25f), and.p(-0.85f, -0.25f))
        val b = wire(and.p(-3f, 0.25f), and.p(-0.85f, 0.25f))
        val (g, root) = build(listOf(and), a + b + outputWire(and))
        assertEquals(1, portStrings(root).count { it.endsWith(":IN") })
        assertEquals(listOf(IssueKind.UNWIRED_INPUT), kinds(g))
    }

    @Test
    fun strayWireTouchingNoGate_isIgnored() {
        val and = Block(Gate.AND.markerId, 600f, 600f)
        val stray = wire(Pt(2000f, 2000f), Pt(2400f, 2000f))
        val (g, root) = build(listOf(and), fullyWired(and) + stray)
        assertEquals(3, edgeStrings(root).size)
        assertTrue(g.issues.isEmpty())
    }

    // ---- 11. each supported gate type; XNOR is not supported ----

    @Test
    fun everyApprovedGateType_singleFullyWired() {
        assertEquals(listOf("AND", "OR", "NOT", "NAND", "NOR", "XOR"), Gate.values().map { it.name })
        for (gate in Gate.values()) {
            val b = Block(gate.markerId, 500f, 500f)
            val (g, root) = build(listOf(b), fullyWired(b))
            assertEquals(gate.name, g.nodes.single().gate.name)
            assertEquals(gate.name, gate.inputs, portStrings(root).count { it.endsWith(":IN") })
            assertEquals(gate.name, gate.inputs + 1, edgeStrings(root).size)
            assertTrue(gate.name, g.issues.isEmpty())
        }
    }

    @Test
    fun marker6_formerXnor_isNotAGate_andIsRejected() {
        assertNull(Gate.fromMarkerId(6))
        val x = Block(6, 500f, 500f)
        val f = FrameMarkers(listOf(x.marker), 1000, 1000, emptyList())
        assertTrue(extractCircuit(f).nodes.isEmpty())
        assertTrue(checkDetection(f)!!.message.contains("6"))
    }

    // ---- 12. boundary: eight gates ----

    @Test
    fun eightGates_numberedLeftToRight_allPortsAndEdges() {
        val types = listOf(Gate.XOR, Gate.AND, Gate.NOT, Gate.OR, Gate.NAND, Gate.NOR, Gate.AND, Gate.NOT)
        val blocks = types.mapIndexed { i, t -> Block(t.markerId, 400f + i * gap, 500f) }
        val (g, root) = build(blocks.shuffled(java.util.Random(7)), blocks.flatMap { fullyWired(it) })

        assertEquals((1..8).map { "node_$it" }, g.nodes.map { it.id })
        assertEquals(types.map { it.name }, g.nodes.map { it.gate.name })
        val inputs = types.sumOf { it.inputs }
        assertEquals(inputs, portStrings(root).count { it.endsWith(":IN") })
        assertEquals(listOf("out_z", "out_z1", "out_z2", "out_z3", "out_z4", "out_z5", "out_z6", "out_z7"),
            portStrings(root).filter { it.endsWith(":OUT") }.map { it.substringBefore(':') })
        assertEquals(inputs + 8, edgeStrings(root).size)
        assertTrue(g.issues.isEmpty())
        assertNull(checkDetection(frame(blocks, emptyList())))
    }

    @Test
    fun nineGates_areRejectedBeforeAnyGraphIsExported() {
        val blocks = (0 until 9).map { Block(Gate.AND.markerId, 400f + it * gap, 500f) }
        assertNotNull(checkDetection(frame(blocks, emptyList())))
    }

    // ---- review/export consistency: one graph feeds both ----

    @Test
    fun reviewCountsEqualExportedIr() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val not = Block(Gate.NOT.markerId, 500f + 5 * SIDE, 500f)
        val f = frame(listOf(and, not), inputWire(and, 0) + link(and, not, 0))   // B unwired, NOT output unwired
        val g = extractCircuit(f)
        val d = Detection(f, g)
        val root = assertIrV1(toIrJson(d.graph, "x"))

        assertEquals(d.nodeCount, (root["nodes"] as List<*>).size)
        assertEquals(d.portCount, (root["ports"] as List<*>).size)
        assertEquals(d.edgeCount, (root["edges"] as List<*>).size)
        assertEquals(g.edges.map { it.id }, (root["edges"] as List<*>).map { (it as Map<*, *>)["id"] })
        assertEquals(listOf(IssueKind.UNWIRED_INPUT, IssueKind.UNWIRED_OUTPUT), kinds(g))
    }

    @Test
    fun noGates_givesEmptyGraph() {
        val (g, root) = build(emptyList(), emptyList())
        assertTrue(g.nodes.isEmpty() && g.edges.isEmpty() && g.ports.isEmpty() && g.issues.isEmpty())
        assertTrue((root["nodes"] as List<*>).isEmpty())
    }

    @Test
    fun entityNameIsEscaped() {
        val root = Json.parse(toIrJson(CircuitGraph.EMPTY, "a\"b\\c")) as Map<*, *>
        assertEquals("a\"b\\c", root["entityName"])
    }
}
