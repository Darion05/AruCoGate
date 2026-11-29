package com.example.p8b_vhdl_backend

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs the real GHDL on the generated VHDL. Skipped (reported as skipped, never as passed) when GHDL is not installed.
 *
 * What it checks: each generated file, on its own in a fresh work library, analyses and elaborates in VHDL-2008 mode
 * with exit code 0 AND without any warning. The warning matters: the earlier component-style output exited 0 while GHDL
 * warned that the gate instance was "not bound", so an exit code alone cannot tell a working design from an empty box.
 * It does not check the truth table (that needs a testbench; whether the course requires one is open, decision G12).
 */
class GhdlGeneratedOutputTest {

    private fun ghdl(): File? =
        (System.getenv("PATH") ?: "").split(File.pathSeparator)
            .flatMap { dir -> listOf("ghdl", "ghdl.exe").map { File(dir, it) } }
            .firstOrNull { it.isFile && it.canExecute() }

    private fun run(vararg command: String): Pair<Int, String> {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start()
        val finished = p.waitFor(60, TimeUnit.SECONDS)
        if (!finished) p.destroyForcibly()
        return (if (finished) p.exitValue() else -1) to p.inputStream.bufferedReader().readText()
    }

    private fun port(n: String, d: String) = """{"name":"$n","direction":"$d","width":1}"""
    private fun node(i: String, t: String) = """{"id":"$i","type":"$t"}"""
    private fun edge(i: String, s: String, sp: String, t: String, tp: String, sig: String) =
        """{"id":"$i","sourceNodeId":"$s","sourcePort":"$sp","targetNodeId":"$t","targetPort":"$tp","signalName":"$sig"}"""

    private fun ir(entity: String, ports: List<String>, nodes: List<String>, edges: List<String>) =
        """{"irVersion": 1, "entityName":"$entity","ports":[${ports.joinToString(",")}],"nodes":[${nodes.joinToString(",")}],"edges":[${edges.joinToString(",")}]}"""

    private val samples = mapOf(
        // convention worked example: one AND output feeds both XOR pins and a circuit output
        "worked_example" to ir(
            "demo", listOf(port("in_a", "IN"), port("in_b", "IN"), port("parity", "OUT"), port("out_z", "OUT")),
            listOf(node("node_1", "AND"), node("node_2", "XOR")),
            listOf(
                edge("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), edge("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
                edge("e3", "node_1", "Z", "node_2", "A", "carry"), edge("e4", "node_1", "Z", "node_2", "B", "carry"),
                edge("e5", "node_2", "Z", "PORT:parity", "in", "parity"), edge("e6", "node_1", "Z", "PORT:out_z", "in", "carry")   // the branch to the circuit output shares the net's name (VR-11)
            )
        ),
        // one gate output feeding two gates
        "fan_out" to ir(
            "fan", listOf(port("a", "IN"), port("b", "IN"), port("y", "OUT"), port("z", "OUT")),
            listOf(node("node_1", "AND"), node("node_2", "NOT"), node("node_3", "NOT")),
            listOf(
                edge("e1", "PORT:a", "out", "node_1", "A", "a"), edge("e2", "PORT:b", "out", "node_1", "B", "b"),
                edge("e3", "node_1", "Z", "node_2", "A", "sig_1"), edge("e4", "node_1", "Z", "node_3", "A", "sig_1"),
                edge("e5", "node_2", "Z", "PORT:y", "in", "y"), edge("e6", "node_3", "Z", "PORT:z", "in", "z")
            )
        ),
        // a circuit input wired straight to a circuit output, and one gate driving two outputs
        "port_to_port_and_two_outputs" to ir(
            "pass", listOf(port("a", "IN"), port("b", "IN"), port("p", "OUT"), port("y", "OUT"), port("z", "OUT")),
            listOf(node("node_1", "NOR")),
            listOf(
                edge("e1", "PORT:a", "out", "node_1", "A", "a"), edge("e2", "PORT:b", "out", "node_1", "B", "b"),
                edge("e3", "node_1", "Z", "PORT:y", "in", "y"), edge("e4", "node_1", "Z", "PORT:z", "in", "y"),   // one net, one name (VR-11)
                edge("e5", "PORT:a", "out", "PORT:p", "in", "a")
            )
        ),
        // a chain using all the remaining gate types
        "chain" to ir(
            "chain_demo", listOf(port("in_a", "IN"), port("in_b", "IN"), port("out_z", "OUT")),
            listOf(node("node_1", "NAND"), node("node_2", "OR"), node("node_3", "XOR")),
            listOf(
                edge("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), edge("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
                edge("e3", "PORT:in_a", "out", "node_2", "A", "in_a"), edge("e4", "node_1", "Z", "node_2", "B", "sig_1"),
                edge("e5", "node_2", "Z", "node_3", "A", "sig_2"), edge("e6", "PORT:in_b", "out", "node_3", "B", "in_b"),
                edge("e7", "node_3", "Z", "PORT:out_z", "in", "out_z")
            )
        )
    )

    @Test
    fun `every generated file analyses and elaborates alone with no warnings`(@TempDir tempDir: File) {
        val ghdl = ghdl()
        assumeTrue(ghdl != null, "GHDL is not installed: this check is skipped, it did not pass")

        for ((name, irText) in samples) {
            val outDir = File(tempDir, name).apply { mkdirs() }
            val result = VhdlPipelineOrchestrator(outDir.absolutePath).processP8aInput(irText)
            assertTrue(result is SynthesisResult.Success, "$name: $result")
            val file = (result as SynthesisResult.Success).generatedVhdlFile
            assertEquals(1, outDir.listFiles()!!.size, "$name: the design must be the only file")

            val work = File(tempDir, "work_$name").apply { mkdirs() }   // fresh library: nothing left over can bind
            val entity = file.nameWithoutExtension
            val (analyseCode, analyseLog) = run(ghdl!!.path, "-a", "--std=08", "--workdir=${work.path}", file.path)
            assertEquals(0, analyseCode, "$name: analysis\n$analyseLog")
            assertFalse(analyseLog.contains("warning", ignoreCase = true), "$name: analysis warned\n$analyseLog")
            val (elabCode, elabLog) = run(ghdl.path, "-e", "--std=08", "--workdir=${work.path}", entity)
            assertEquals(0, elabCode, "$name: elaboration\n$elabLog")
            assertFalse(elabLog.contains("warning", ignoreCase = true), "$name: elaboration warned (for example an unbound instance)\n$elabLog")
        }
    }
}
