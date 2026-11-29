package com.arucogate.compile

import com.arucogate.Block
import com.arucogate.Gate
import com.arucogate.IssueKind
import com.arucogate.Pt
import com.arucogate.SIDE
import com.arucogate.Segment
import com.arucogate.extractCircuit
import com.arucogate.frame
import com.arucogate.fullyWired
import com.arucogate.inputWire
import com.arucogate.link
import com.arucogate.outputWire
import com.arucogate.toIrJson
import com.arucogate.wire
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The P8A to P8B seam on the JVM: synthetic boards (TestBoard) go through P8A's real code
 * (extractCircuit, toIrJson) and the resulting IR text goes through the gateway to the P8B core.
 * No camera, device or GHDL is involved, so this shows that the two sides agree on the IR, not that the
 * generated VHDL is correct or elaborates.
 *
 * Expected outcomes come from the SRS Table 1 rules. Each test first checks what P8A reports, so a change in P8A's
 * geometry cannot silently turn a test into a different scenario.
 */
class IrSeamTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val out by lazy { tmp.newFolder("vhdl") }

    private class Scene(val graphIssues: List<IssueKind>, val outcome: CompileOutcome)

    private fun run(blocks: List<Block>, segs: List<Segment>, entity: String = "seam_circuit"): Scene {
        val graph = extractCircuit(frame(blocks, segs))
        return Scene(graph.issues.map { it.kind }, P8bVhdlCompiler(out).compile(toIrJson(graph, entity)))
    }

    private fun rules(outcome: CompileOutcome): Set<String> =
        (outcome as? CompileOutcome.Rejected)?.diagnostics?.map { it.ruleId }?.toSet().orEmpty()

    private fun vhdlFiles() = out.listFiles()?.filter { it.name.endsWith(".vhd") }.orEmpty()

    // ---- circuits P8A and P8B should both accept ----

    @Test
    fun singleFullyWiredGate_isGenerated_forEverySupportedGateType() {
        for (gate in Gate.values()) {
            val b = Block(gate.markerId, 500f, 500f)
            val scene = run(listOf(b), fullyWired(b))

            assertTrue("${gate.name}: P8A reported ${scene.graphIssues}", scene.graphIssues.isEmpty())
            assertTrue("${gate.name}: expected Generated but was ${scene.outcome}", scene.outcome is CompileOutcome.Generated)
            File(out, "seam_circuit.vhd").delete()
        }
    }

    @Test
    fun andFeedingNot_isGenerated() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val not = Block(Gate.NOT.markerId, 500f + 5 * SIDE, 500f)
        val scene = run(listOf(and, not), inputWire(and, 0) + inputWire(and, 1) + link(and, not, 0) + outputWire(not))

        assertEquals(emptyList<IssueKind>(), scene.graphIssues)
        assertTrue("expected Generated but was ${scene.outcome}", scene.outcome is CompileOutcome.Generated)
    }

    // One gate output feeding two gates: P8A exports two edges from the same output pin on one signal.
    // CD-2 was a duplicate formal association ("z => sig_1, z => sig_1") in that case.
    @Test
    fun gateOutputFeedingTwoGates_isGenerated_withEachFormalAssociatedOnce() {
        val and = Block(Gate.AND.markerId, 400f, 500f)
        val top = Block(Gate.NOT.markerId, 400f + 6 * SIDE, 300f)
        val bottom = Block(Gate.NOT.markerId, 400f + 6 * SIDE + 1f, 700f)
        val jx = and.out.x + 1.5f * SIDE
        val net = wire(and.out, Pt(jx, and.out.y), Pt(jx, top.inOnly.y), top.inOnly) +
            wire(Pt(jx, and.out.y), Pt(jx, bottom.inOnly.y), bottom.inOnly)
        val scene = run(
            listOf(and, top, bottom),
            inputWire(and, 0) + inputWire(and, 1) + net + outputWire(top) + outputWire(bottom)
        )

        assertEquals(emptyList<IssueKind>(), scene.graphIssues)
        assertTrue("expected Generated but was ${scene.outcome}", scene.outcome is CompileOutcome.Generated)
        val vhdl = (scene.outcome as CompileOutcome.Generated).vhdlText
        assertEquals("duplicate formals in:\n$vhdl", emptyList<String>(), duplicateFormals(vhdl))
        // L7: direct entity instances of definitions in the same file, one definition per gate type used.
        assertFalse(vhdl, vhdl.contains("component"))
        assertEquals(vhdl, 3, Regex("entity work\\.seam_circuit_").findAll(vhdl).count())
        assertEquals(vhdl, 1, Regex("entity seam_circuit_and_gate is").findAll(vhdl).count())
        assertEquals(vhdl, 1, Regex("entity seam_circuit_not_gate is").findAll(vhdl).count())
    }

    // ---- circuits P8A exports with a warning and P8B must reject (SRS Table 1) ----

    @Test
    fun unwiredGateInput_p8aWarns_p8bRejectsWithVr04() {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val scene = run(listOf(and), inputWire(and, 0) + outputWire(and))

        assertEquals(listOf(IssueKind.UNWIRED_INPUT), scene.graphIssues)
        assertTrue("expected Rejected but was ${scene.outcome}", scene.outcome is CompileOutcome.Rejected)
        assertTrue("rules: ${rules(scene.outcome)}", "VR-04" in rules(scene.outcome))
        assertEquals(emptyList<File>(), vhdlFiles())
    }

    @Test
    fun unwiredGateOutput_p8aWarns_p8bRejectsWithVr09() {
        val not = Block(Gate.NOT.markerId, 500f, 500f)
        val scene = run(listOf(not), inputWire(not, 0))

        assertEquals(listOf(IssueKind.UNWIRED_OUTPUT), scene.graphIssues)
        assertTrue("expected Rejected but was ${scene.outcome}", scene.outcome is CompileOutcome.Rejected)
        assertTrue("rules: ${rules(scene.outcome)}", "VR-09" in rules(scene.outcome))
        assertEquals(emptyList<File>(), vhdlFiles())
    }

    // Two gate outputs on one wire that also feeds a gate input: P8A keeps both drivers, P8B must reject (VR-05).
    @Test
    fun twoOutputsOnOneSignal_p8aWarns_p8bRejectsWithVr05() {
        val and = Block(Gate.AND.markerId, 400f, 300f)
        val or = Block(Gate.OR.markerId, 400f, 300f + 5 * SIDE)
        val not = Block(Gate.NOT.markerId, 400f + 6 * SIDE, 300f + 2.5f * SIDE)
        val jx = and.out.x + 1.5f * SIDE
        val net = wire(and.out, Pt(jx, and.out.y), Pt(jx, not.inOnly.y), not.inOnly) +
            wire(or.out, Pt(jx, or.out.y), Pt(jx, not.inOnly.y))
        val scene = run(
            listOf(and, or, not),
            inputWire(and, 0) + inputWire(and, 1) + inputWire(or, 0) + inputWire(or, 1) + net + outputWire(not)
        )

        assertEquals(listOf(IssueKind.CONTENTION), scene.graphIssues)
        assertTrue("expected Rejected but was ${scene.outcome}", scene.outcome is CompileOutcome.Rejected)
        assertTrue("rules: ${rules(scene.outcome)}", "VR-05" in rules(scene.outcome))
        assertEquals(emptyList<File>(), vhdlFiles())
    }

    /** Formal names that appear more than once inside one `port map ( ... )`. Fails if there is no port map to look at. */
    private fun duplicateFormals(vhdl: String): List<String> {
        val maps = Regex("port map \\(([^)]*)\\)").findAll(vhdl).toList()
        assertTrue("no port map found, so nothing was checked:\n$vhdl", maps.size >= 3)
        return maps.flatMap { m ->
            val formals = m.groupValues[1].split(',').map { it.substringBefore("=>").trim().lowercase() }
            formals.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
        }
    }
}
