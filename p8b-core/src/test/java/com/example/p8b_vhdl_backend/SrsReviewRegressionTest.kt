package com.example.p8b_vhdl_backend

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Random

/**
 * Regression tests for the SRS compliance review of main at 35e11b6 (SRS v1.0 Draft 2): VR-03 terminals of circuit ports,
 * name collisions that the generator's self-check used to turn into processing failures (VR-11 / name rules), and the
 * retry of a failed run (P8B-AVL-02). Each test goes through the whole core pipeline, as the app and the harness do.
 */
class SrsReviewRegressionTest {

    @TempDir
    lateinit var tmp: File

    private fun edge(id: String, s: String, sp: String, t: String, tp: String, sig: String) =
        """{"id":"$id","sourceNodeId":"$s","sourcePort":"$sp","targetNodeId":"$t","targetPort":"$tp","signalName":"$sig"}"""

    /** One AND gate: in_a, in_b -> node_1 -> out_z, the IR of the reference example, with the pieces that can be changed. */
    private fun ir(
        entity: String = "demo", inA: String = "in_a", inB: String = "in_b", out: String = "out_z",
        inSource: String = "out", outTarget: String = "in", gateType: String = "AND", firstSourceTerminal: String = inSource
    ) = """{"irVersion": 1, "entityName":"$entity",
        "ports":[{"name":"$inA","direction":"IN","width":1},{"name":"$inB","direction":"IN","width":1},{"name":"$out","direction":"OUT","width":1}],
        "nodes":[{"id":"node_1","type":"$gateType"}],
        "edges":[${edge("e1", "PORT:$inA", firstSourceTerminal, "node_1", "A", inA)},
                 ${edge("e2", "PORT:$inB", inSource, "node_1", "B", inB)},
                 ${edge("e3", "node_1", "Z", "PORT:$out", outTarget, out)}]}"""

    private fun run(json: String, dir: File = File(tmp, "out")) = VhdlPipelineOrchestrator(dir.path).processP8aInput(json)

    private fun rules(r: SynthesisResult) = (r as? SynthesisResult.ValidationError)?.diagnostics.orEmpty()

    // ---- VR-03: terminals of circuit ports (`out` for an input port, `in` for an output port: SDD Appendix A, P8A output and the archived IR spec proposal; to be confirmed under SRS action G9) ----

    @Test fun `the reference circuit is accepted`() {
        assertTrue(run(ir()) is SynthesisResult.Success)
    }

    @Test fun `VR-03 rejects a wrong terminal on a circuit input used as a source`() {
        val d = rules(run(ir(firstSourceTerminal = "banana")))
        assertTrue(d.any { it.ruleId == "VR-03" && it.elementId == "e1" }, "diagnostics: $d")
        assertTrue(d.none { it.elementId == "e2" }, "the other input edge is fine: $d")
    }

    @Test fun `VR-03 rejects a wrong terminal on a circuit output used as a target`() {
        val d = rules(run(ir(outTarget = "A")))
        assertTrue(d.any { it.ruleId == "VR-03" && it.elementId == "e3" }, "diagnostics: $d")
    }

    @Test fun `VR-03 rejects the terminals swapped`() {
        val d = rules(run(ir(inSource = "in", outTarget = "out")))
        assertEquals(setOf("e1", "e2", "e3"), d.filter { it.ruleId == "VR-03" }.map { it.elementId }.toSet())
    }

    @Test fun `the terminal check is case sensitive like the gate pins`() {
        assertTrue(rules(run(ir(inSource = "OUT"))).any { it.ruleId == "VR-03" })
    }

    // ---- name collisions that used to pass validation and fail the generator's self-check ----

    @Test fun `an entity name equal to an input port is a validation error, not a processing failure`() {
        val r = run(ir(entity = "in_a"))
        assertTrue(r is SynthesisResult.ValidationError, "was $r")
        assertTrue(rules(r).any { it.ruleId == "VR-01" && it.message.contains("in_a") && it.message.contains("port") })
    }

    @Test fun `an entity name equal to an output port is a validation error`() {
        assertTrue(run(ir(entity = "out_z")) is SynthesisResult.ValidationError)
    }

    @Test fun `the collision check ignores letter case`() {
        val r = run(ir(entity = "in_a", inA = "In_A"))
        assertTrue(r is SynthesisResult.ValidationError, "was $r")
    }

    @Test fun `a port named like a gate definition that will be written is a validation error`() {
        val r = run(ir(entity = "demo", inB = "demo_and_gate"))
        assertTrue(r is SynthesisResult.ValidationError, "was $r")
        assertTrue(rules(r).any { it.ruleId == "VR-01" && it.message.contains("demo_and_gate") })
    }

    @Test fun `a port named like a gate definition that is not written is fine`() {
        assertTrue(run(ir(entity = "demo", inB = "demo_xor_gate")) is SynthesisResult.Success)
    }

    /**
     * A seeded differential check over circuits with names chosen to collide (case variants, entity names equal to ports,
     * gate IDs equal to signals): whatever the validator accepts, the generator must be able to write. A failure here
     * means an expected invalid input would be reported as a processing failure instead of a validation diagnostic.
     */
    @Test fun `a circuit that passes validation never fails the generator's self-check`() {
        val names = listOf("in_a", "in_b", "out_z", "sig_1", "sig_2", "x", "X", "In_A", "demo", "Demo", "demo_and_gate",
            "demo_or_gate", "demo_not_gate", "node_1", "node_2", "g1", "g2", "g1_2", "out_z1", "OUT_Z")
        val rnd = Random(7)
        var passed = 0
        val failures = ArrayList<String>()
        repeat(6000) {
            fun pick() = names[rnd.nextInt(names.size)]
            val entity = listOf("demo", "in_a", "out_z", "sig_1", "node_1", "g1", "x", "demo_and")[rnd.nextInt(8)]
            val inA = pick(); val inB = pick(); val out1 = pick(); val tapName = pick(); val sig = pick()
            val gate1 = if (rnd.nextBoolean()) "node_1" else pick()
            val gate2 = if (rnd.nextBoolean()) "node_2" else pick()
            val twoGates = rnd.nextBoolean(); val tap = rnd.nextBoolean()
            val ports = StringBuilder("""{"name":"$inA","direction":"IN","width":1},{"name":"$inB","direction":"IN","width":1},{"name":"$out1","direction":"OUT","width":1}""")
            val nodes = StringBuilder("""{"id":"$gate1","type":"AND"}""")
            val edges = arrayListOf(edge("e1", "PORT:$inA", "out", gate1, "A", inA), edge("e2", "PORT:$inB", "out", gate1, "B", inB))
            if (twoGates) {
                nodes.append(""",{"id":"$gate2","type":"NOT"}""")
                edges += edge("e3", gate1, "Z", gate2, "A", sig)
                edges += edge("e4", gate2, "Z", "PORT:$out1", "in", out1)
                if (tap) {
                    ports.append(""",{"name":"$tapName","direction":"OUT","width":1}""")
                    edges += edge("e5", gate1, "Z", "PORT:$tapName", "in", if (rnd.nextBoolean()) tapName else sig)
                }
            } else edges += edge("e3", gate1, "Z", "PORT:$out1", "in", out1)
            val json = """{"irVersion": 1, "entityName":"$entity","ports":[$ports],"nodes":[$nodes],"edges":[${edges.joinToString(",")}]}"""
            val circuit = try { IrReader.read(json) } catch (e: Exception) { return@repeat }
            try { CircuitValidator().validate(circuit) } catch (e: Exception) { return@repeat }
            passed++
            try { VhdlGenerator().generate(circuit, "x") } catch (e: Exception) { failures += "${e.message} :: $json" }
        }
        assertTrue(passed > 1000, "the check must exercise many accepted circuits, only $passed were accepted")
        assertTrue(failures.isEmpty(), "${failures.size} accepted circuits failed the generator, first: ${failures.firstOrNull()}")
    }

    // ---- P8B-AVL-02: a failed run can be repeated on the unchanged IR, and earlier artefacts are left alone ----

    @Test fun `a failed run can be retried on the unchanged IR and earlier files are untouched`() {
        val irFile = File(tmp, "circuit.json").apply { writeText(ir()) }
        val irBefore = irFile.readBytes()
        val outDir = File(tmp, "vhdl")

        val first = VhdlPipelineOrchestrator(outDir.path).processIrFile(irFile) as SynthesisResult.Success
        val firstBytes = first.generatedVhdlFile.readBytes()

        // A run that fails to write: the output location is a regular file, not a folder.
        val notAFolder = File(tmp, "blocked").apply { writeText("in the way") }
        val failed = VhdlPipelineOrchestrator(notAFolder.path).processIrFile(irFile)
        assertTrue(failed is SynthesisResult.Failure, "expected a processing failure, was $failed")
        assertEquals("in the way", notAFolder.readText(), "the failed run must not touch what was in the way")

        // The retry: same IR, a usable location.
        val retry = VhdlPipelineOrchestrator(outDir.path).processIrFile(irFile)
        assertTrue(retry is SynthesisResult.Success, "retry was $retry")
        assertTrue(first.generatedVhdlFile.exists(), "the first artefact still exists")
        assertTrue(firstBytes.contentEquals(first.generatedVhdlFile.readBytes()), "the first artefact is unchanged")
        assertFalse((retry as SynthesisResult.Success).generatedVhdlFile == first.generatedVhdlFile, "the retry must not overwrite the first artefact")
        assertTrue(irBefore.contentEquals(irFile.readBytes()), "the IR file is unchanged")
    }
}
