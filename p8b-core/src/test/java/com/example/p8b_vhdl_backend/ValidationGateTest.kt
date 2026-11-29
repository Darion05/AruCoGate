package com.example.p8b_vhdl_backend

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * TC-INT-05, "Validation gate before VHDL generation": each input that breaks an input rule (SRS P8B-FR-01, PR-03) or a
 * validation rule (SRS Table 1, VR-01 to VR-11) is a Validation Rejection naming the rule and the element, and no
 * .vhd file is written; a circuit with only warnings is still generated. Run through the real pipeline.
 */
class ValidationGateTest {

    private fun port(n: String, d: String, w: String = "1") = """{"name":"$n","direction":"$d","width":$w}"""
    private fun node(i: String, t: String) = """{"id":"$i","type":"$t"}"""
    private fun edge(i: String, s: String, sp: String, t: String, tp: String, sig: String?) =
        """{"id":"$i","sourceNodeId":"$s","sourcePort":"$sp","targetNodeId":"$t","targetPort":"$tp"${if (sig == null) "" else ""","signalName":"$sig""""}}"""
    private fun ir(entity: String, ports: List<String>, nodes: List<String>, edges: List<String>) =
        """{"irVersion": 1, "entityName":"$entity","ports":[${ports.joinToString(",")}],"nodes":[${nodes.joinToString(",")}],"edges":[${edges.joinToString(",")}]}"""

    private val inA = port("in_a", "IN"); private val inB = port("in_b", "IN"); private val outZ = port("out_z", "OUT")
    private val e1 = edge("e1", "PORT:in_a", "out", "node_1", "A", "in_a")
    private val e2 = edge("e2", "PORT:in_b", "out", "node_1", "B", "in_b")
    private val e3 = edge("e3", "node_1", "Z", "PORT:out_z", "in", "out_z")
    private fun andGate(entity: String = "demo") = ir(entity, listOf(inA, inB, outZ), listOf(node("node_1", "AND")), listOf(e1, e2, e3))

    private fun rejected(dir: File, text: String, rule: String, element: String? = null): List<Diagnostic> {
        val out = File(dir, "out")
        val r = VhdlPipelineOrchestrator(out.path).processP8aInput(text)
        assertTrue(r is SynthesisResult.ValidationError, "expected a Validation Rejection for $rule, got $r")
        val d = (r as SynthesisResult.ValidationError).diagnostics
        assertTrue(d.any { it.ruleId == rule && (element == null || it.elementId == element) && it.message.isNotBlank() },
            "expected $rule on ${element ?: "any element"}, got $d")
        assertTrue(!out.exists() || out.list()!!.isEmpty(), "no .vhd may be written when rejected")
        return d
    }

    @Test
    fun `the reference circuit is accepted`(@TempDir dir: File) {
        val r = VhdlPipelineOrchestrator(dir.path).processP8aInput(andGate())
        assertTrue(r is SynthesisResult.Success, r.toString())
        assertEquals(emptyList<Diagnostic>(), (r as SynthesisResult.Success).warnings)
    }

    @Test
    fun `text that is not valid JSON is rejected with its line and column`(@TempDir dir: File) {
        val d = rejected(dir, "{\n  \"entityName\": \"demo\",\n  \"ports\": [ ,\n}", "P8B-FR-01")
        assertTrue(d.single().message.contains("line 3"), d.single().message)
    }

    @Test
    fun `a missing required field is rejected naming the field`(@TempDir dir: File) {
        rejected(dir, andGate().replace(""""nodes":""", """"gates":"""), "P8B-FR-01", "nodes")
        rejected(dir, andGate().replace(""""direction":"OUT",""", ""), "P8B-FR-01", "ports[2].direction")
    }

    @Test
    fun `a port of width 2 is rejected naming the port`(@TempDir dir: File) {
        val d = rejected(dir, ir("demo", listOf(port("in_a", "IN", "2"), inB, outZ), listOf(node("node_1", "AND")), listOf(e1, e2, e3)), "P8B-FR-01", "in_a")
        assertTrue(d.any { it.message.contains("width 2") })
    }

    @Test
    fun `an empty entity name, port list or node list is rejected`(@TempDir dir: File) {
        rejected(dir, andGate(entity = ""), "P8B-FR-01", "entityName")
        rejected(dir, ir("demo", emptyList(), listOf(node("node_1", "AND")), emptyList()), "P8B-FR-01", "ports")
        rejected(dir, ir("demo", listOf(inA, outZ), emptyList(), emptyList()), "P8B-FR-01", "nodes")
    }

    @Test
    fun `an IR of exactly 1,000,000 bytes is accepted and one byte more is rejected`(@TempDir dir: File) {
        val base = andGate()
        val padded = base.dropLast(1) + "," + "\"pad\":\"" + "x".repeat(1_000_000 - base.length - 9) + "\"}"
        assertEquals(1_000_000, padded.toByteArray(Charsets.UTF_8).size)
        assertTrue(VhdlPipelineOrchestrator(File(dir, "ok").path).processP8aInput(padded) is SynthesisResult.Success)
        val tooBig = padded.dropLast(2) + "x\"}"
        assertEquals(1_000_001, tooBig.toByteArray(Charsets.UTF_8).size)
        val d = rejected(dir, tooBig, "PR-03")
        assertTrue(d.single().message.contains("1000000"))
    }

    @Test
    fun `VR-01 entity name - uppercase, double or trailing underscore, reserved word`(@TempDir dir: File) {
        for (bad in listOf("Demo", "my__adder", "adder_", "entity", "9lives")) rejected(dir, andGate(entity = bad), "VR-01")
    }

    @Test
    fun `VR-02 port names - illegal or reserved, duplicates ignoring case within each list only`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(port("in", "IN"), inB, outZ), listOf(node("node_1", "AND")),
            listOf(edge("e1", "PORT:in", "out", "node_1", "A", "in_x"), e2, e3)), "VR-02", "in")
        rejected(dir, ir("demo", listOf(port("2a", "IN"), inB, outZ), listOf(node("node_1", "AND")), listOf(e2, e3)), "VR-02", "2a")
        rejected(dir, ir("demo", listOf(inA, port("IN_A", "IN"), outZ), listOf(node("node_1", "AND")),
            listOf(e1, edge("e2", "PORT:IN_A", "out", "node_1", "B", "IN_A"), e3)), "VR-02")
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND"), node("NODE_1", "NOT")), listOf(e1, e2, e3)), "VR-02")
        // A port and a gate may share a name: uniqueness is checked within each list (CR-01 item 08).
        val shared = ir("demo", listOf(inA, inB, port("node_1", "OUT")), listOf(node("node_1", "AND")),
            listOf(e1, e2, edge("e3", "node_1", "Z", "PORT:node_1", "in", "node_1")))
        assertTrue(VhdlPipelineOrchestrator(dir.path).processP8aInput(shared) is SynthesisResult.Success)
    }

    @Test
    fun `VR-03 endpoints, terminals, direction and repeated connections`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")),
            listOf(edge("e1", "PORT:nope", "out", "node_1", "A", "in_a"), e2, e3)), "VR-03", "e1")
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")),
            listOf(e1, edge("e2", "PORT:in_b", "out", "node_1", "C", "in_b"), e3)), "VR-03", "e2")
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")),
            listOf(e1, e2, e3, edge("e4", "PORT:out_z", "out", "node_1", "A", "out_z"))), "VR-03", "e4")
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")),
            listOf(e1, e2, e3, edge("e4", "node_1", "Z", "PORT:in_a", "in", "in_a"))), "VR-03", "e4")
        val d = rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")),
            listOf(e1, e2, e3, edge("e4", "PORT:in_b", "out", "node_1", "B", "in_b"))), "VR-03")
        assertTrue(d.any { it.message.contains("'e2', 'e4'") }, d.toString())
    }

    @Test
    fun `VR-03 a direct input-to-output link is valid when the circuit also has a gate`(@TempDir dir: File) {
        val text = ir("demo", listOf(inA, inB, outZ, port("p", "OUT")), listOf(node("node_1", "AND")),
            listOf(e1, e2, e3, edge("e4", "PORT:in_a", "out", "PORT:p", "in", "in_a")))   // the direct link is part of in_a's net: same name (VR-11)
        assertTrue(VhdlPipelineOrchestrator(dir.path).processP8aInput(text) is SynthesisResult.Success)
    }

    @Test
    fun `VR-04 a gate input pin with no connection, counted per pin`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")),
            listOf(e1, edge("e2", "PORT:in_b", "out", "node_1", "A", "in_b"), e3)), "VR-04", "node_1")
    }

    @Test
    fun `VR-05 two distinct sources on one destination or one net, including circuit inputs`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")),
            listOf(e1, e2, e3, edge("e4", "PORT:in_a", "out", "node_1", "B", "in_a"))), "VR-05", "node_1.B")
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "NOT"), node("node_2", "NOT"), node("node_3", "AND")),
            listOf(edge("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), edge("e2", "PORT:in_b", "out", "node_2", "A", "in_b"),
                edge("e3", "node_1", "Z", "node_3", "A", "net_x"), edge("e4", "node_2", "Z", "node_3", "B", "net_x"),
                edge("e5", "node_3", "Z", "PORT:out_z", "in", "out_z"))), "VR-05", "net_x")
    }

    @Test
    fun `VR-05 one source feeding different terminals is valid (fan-out and tied inputs)`(@TempDir dir: File) {
        val text = ir("demo", listOf(inA, outZ), listOf(node("node_1", "AND")),
            listOf(e1, edge("e2", "PORT:in_a", "out", "node_1", "B", "in_a"), e3))
        val r = VhdlPipelineOrchestrator(dir.path).processP8aInput(text)
        assertTrue(r is SynthesisResult.Success, r.toString())
    }

    @Test
    fun `VR-06 an unsupported gate type is a Validation Rejection naming the gate`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "XNOR")), listOf(e1, e2, e3)), "VR-06", "node_1")
    }

    @Test
    fun `VR-07 feedback, directly through the gate itself`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(inA, outZ), listOf(node("node_1", "AND")),
            listOf(e1, edge("e2", "node_1", "Z", "node_1", "B", "loop"), edge("e3", "node_1", "Z", "PORT:out_z", "in", "out_z"))), "VR-07", "node_1")
    }

    @Test
    fun `VR-08 more than eight gates`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(inA, outZ), (1..9).map { node("n$it", "NOT") }, emptyList()), "VR-08")
    }

    @Test
    fun `VR-09 a gate output connected to nothing`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")), listOf(e1, e2)), "VR-09", "node_1")
    }

    @Test
    fun `VR-10 no gate, no circuit input or no circuit output`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(inA, inB), listOf(node("node_1", "AND")), listOf(e1, e2,
            edge("e3", "node_1", "Z", "node_1", "A", "x"))), "VR-10")
        rejected(dir, ir("demo", listOf(outZ), listOf(node("node_1", "NOT")),
            listOf(edge("e3", "node_1", "Z", "PORT:out_z", "in", "out_z"))), "VR-10")
    }

    @Test
    fun `VR-11 signal names - missing, illegal, different within one net, clashing`(@TempDir dir: File) {
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")),
            listOf(e1, e2, edge("e3", "node_1", "Z", "PORT:out_z", "in", null))), "VR-11", "e3")
        rejected(dir, ir("demo", listOf(inA, inB, outZ), listOf(node("node_1", "AND")),
            listOf(e1, e2, edge("e3", "node_1", "Z", "PORT:out_z", "in", "bad name"))), "VR-11", "e3")
        val chain = { a: String, b: String, c: String -> ir("demo", listOf(inA, inB, outZ),
            listOf(node("node_1", "NOT"), node("node_2", "AND")),
            listOf(edge("e1", "PORT:in_a", "out", "node_1", "A", "in_a"),
                edge("e2", "node_1", "Z", "node_2", "A", a), edge("e3", "node_1", "Z", "node_2", "B", b),
                edge("e4", "node_2", "Z", "PORT:out_z", "in", c))) }
        rejected(dir, chain("net_1", "net_2", "out_z"), "VR-11", "node_1.Z")
        rejected(dir, chain("demo", "demo", "out_z"), "VR-11", "demo")
        rejected(dir, chain("in_b", "in_b", "out_z"), "VR-11", "in_b")
        // A net that only feeds one circuit output declares no signal: its single edge may carry any legal name, so this is accepted.
        assertTrue(VhdlPipelineOrchestrator(File(dir, "port_only").path).processP8aInput(chain("net_1", "net_1", "net_9")) is SynthesisResult.Success)
        assertTrue(VhdlPipelineOrchestrator(File(dir, "ok").path).processP8aInput(chain("net_1", "net_1", "out_z")) is SynthesisResult.Success)
    }

    @Test
    fun `a circuit with only warnings is generated and reports an unused input and an undriven output`(@TempDir dir: File) {
        val text = ir("demo", listOf(inA, inB, port("spare", "IN"), outZ, port("unused_out", "OUT")), listOf(node("node_1", "AND")), listOf(e1, e2, e3))
        val r = VhdlPipelineOrchestrator(dir.path).processP8aInput(text)
        assertTrue(r is SynthesisResult.Success, r.toString())
        r as SynthesisResult.Success
        assertEquals(setOf(CircuitValidator.WARNING_UNUSED_INPUT to "spare", CircuitValidator.WARNING_UNDRIVEN_OUTPUT to "unused_out"),
            r.warnings.map { it.ruleId to it.elementId }.toSet())
        assertTrue(r.warnings.all { it.severity == DiagnosticSeverity.WARNING })
        assertTrue(r.generatedVhdlFile.isFile)
    }

    @Test
    fun `a file that is not UTF-8 is rejected`(@TempDir dir: File) {
        val f = File(dir, "bad.json").apply { writeBytes(byteArrayOf(0x7B, 0xFF.toByte(), 0x7D)) }
        val r = VhdlPipelineOrchestrator(File(dir, "out").path).processIrFile(f)
        assertTrue(r is SynthesisResult.ValidationError && r.diagnostics.single().ruleId == "P8B-FR-01", r.toString())
    }
}
