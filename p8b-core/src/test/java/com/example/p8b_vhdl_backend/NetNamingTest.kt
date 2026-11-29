package com.example.p8b_vhdl_backend

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * One signal name per electrical net (SRS VR-11: "All edges belonging to the same electrical net shall share that name"),
 * including a branch that feeds a circuit output port (SRS P8A-FR-05: a gate output may feed both another gate and a circuit
 * output). A net is every edge from one source terminal: a circuit input, or a gate's output Z. Two different sources that
 * share a name are VR-05 (two drivers), not VR-11. A rejected circuit produces no VHDL.
 */
class NetNamingTest {

    @TempDir
    lateinit var tmp: File

    private fun e(id: String, s: String, sp: String, t: String, tp: String, sig: String) =
        """{"id":"$id","sourceNodeId":"$s","sourcePort":"$sp","targetNodeId":"$t","targetPort":"$tp","signalName":"$sig"}"""
    private fun p(name: String, dir: String) = """{"name":"$name","direction":"$dir","width":1}"""
    private fun n(id: String, type: String) = """{"id":"$id","type":"$type"}"""
    private fun ir(ports: List<String>, nodes: List<String>, edges: List<String>, entity: String = "demo") =
        """{"irVersion":1,"entityName":"$entity","ports":[${ports.joinToString(",")}],"nodes":[${nodes.joinToString(",")}],"edges":[${edges.joinToString(",")}]}"""

    private fun run(json: String): Pair<SynthesisResult, File> {
        val out = File(tmp, "o${System.nanoTime()}")
        return VhdlPipelineOrchestrator(out.path).processP8aInput(json) to out
    }
    private fun accepted(json: String): String {
        val (r, _) = run(json)
        assertTrue(r is SynthesisResult.Success, "expected Success, was $r")
        return (r as SynthesisResult.Success).vhdlCode
    }
    private fun rejected(json: String, rule: String, element: String? = null): List<Diagnostic> {
        val (r, out) = run(json)
        assertTrue(r is SynthesisResult.ValidationError, "expected a validation rejection, was $r")
        val d = (r as SynthesisResult.ValidationError).diagnostics
        assertTrue(d.any { it.ruleId == rule && (element == null || it.elementId == element) }, "expected $rule on $element in $d")
        assertTrue(out.listFiles().isNullOrEmpty(), "a rejected circuit must produce no VHDL")
        return d
    }

    private val ins = listOf(p("in_a", "IN"), p("in_b", "IN"))

    /** AND(in_a, in_b) -> node_1.Z feeds NOT (node_2) and also the circuit output out_z1; NOT feeds out_z. [tapName] is the name on the edge to out_z1. */
    private fun tap(gateEdgeName: String = "sig_1", tapName: String = "sig_1") = ir(
        ins + listOf(p("out_z", "OUT"), p("out_z1", "OUT")),
        listOf(n("node_1", "AND"), n("node_2", "NOT")),
        listOf(e("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), e("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
            e("e3", "node_1", "Z", "node_2", "A", gateEdgeName), e("e4", "node_2", "Z", "PORT:out_z", "in", "out_z"),
            e("e5", "node_1", "Z", "PORT:out_z1", "in", tapName))
    )

    // ---- output tap ----

    @Test fun `a branch feeding a circuit output shares the net's name and is accepted`() {
        val vhdl = accepted(tap())
        assertTrue(vhdl.contains("signal sig_1 : STD_LOGIC;") && vhdl.contains("out_z1 <= sig_1;"), vhdl)
    }

    @Test fun `a branch feeding a circuit output that carries the port's name instead is rejected as VR-11`() {
        val d = rejected(tap(tapName = "out_z1"), "VR-11", "node_1.Z")
        assertTrue(d.first { it.ruleId == "VR-11" }.message.contains("circuit output"), d.toString())
    }

    @Test fun `a branch feeding a circuit output with a third name is rejected as VR-11`() {
        rejected(tap(tapName = "something_else"), "VR-11", "node_1.Z")
    }

    // ---- branching, tied inputs, fan-out ----

    private fun branching(secondLoadName: String) = ir(
        ins + listOf(p("out_z", "OUT")),
        listOf(n("node_1", "AND"), n("node_2", "NOT"), n("node_3", "NOT"), n("node_4", "OR")),
        listOf(e("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), e("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
            e("e3", "node_1", "Z", "node_2", "A", "sig_1"), e("e4", "node_1", "Z", "node_3", "A", secondLoadName),
            e("e5", "node_2", "Z", "node_4", "A", "sig_2"), e("e6", "node_3", "Z", "node_4", "B", "sig_3"),
            e("e7", "node_4", "Z", "PORT:out_z", "in", "out_z"))
    )

    @Test fun `one output branching to several gates shares one name`() {
        val vhdl = accepted(branching("sig_1"))
        assertEquals(1, Regex("signal sig_1 ").findAll(vhdl).count())
    }

    @Test fun `a branch to a gate with a different name is rejected as VR-11`() = rejected(branching("sig_9"), "VR-11", "node_1.Z").let { }

    private fun tied(bName: String) = ir(
        ins + listOf(p("out_z", "OUT")),
        listOf(n("node_1", "AND"), n("node_2", "XOR")),
        listOf(e("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), e("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
            e("e3", "node_1", "Z", "node_2", "A", "sig_1"), e("e4", "node_1", "Z", "node_2", "B", bName),
            e("e5", "node_2", "Z", "PORT:out_z", "in", "out_z"))
    )

    @Test fun `tied inputs (one output on both inputs of a gate) share one name`() {
        val vhdl = accepted(tied("sig_1"))
        assertTrue(vhdl.contains("A => sig_1, B => sig_1"), vhdl)
    }

    @Test fun `tied inputs with different names are rejected as VR-11`() = rejected(tied("sig_2"), "VR-11", "node_1.Z").let { }

    @Test fun `one circuit input fanning out to several gates must use one name`() {
        fun fan(bName: String): String = ir(listOf(p("in_a", "IN"), p("out_z", "OUT")),
            listOf(n("node_1", "NOT"), n("node_2", "NOT"), n("node_3", "AND")),
            listOf(e("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), e("e2", "PORT:in_a", "out", "node_2", "A", bName),
                e("e3", "node_1", "Z", "node_3", "A", "sig_1"), e("e4", "node_2", "Z", "node_3", "B", "sig_2"),
                e("e5", "node_3", "Z", "PORT:out_z", "in", "out_z")))
        accepted(fan("in_a"))
        rejected(fan("in_x"), "VR-11", "PORT:in_a")
    }

    // ---- a gate feeding only circuit outputs ----

    private fun twoOutputs(secondName: String) = ir(
        ins + listOf(p("out_z", "OUT"), p("out_z1", "OUT")),
        listOf(n("node_1", "AND")),
        listOf(e("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), e("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
            e("e3", "node_1", "Z", "PORT:out_z", "in", "out_z"), e("e4", "node_1", "Z", "PORT:out_z1", "in", secondName))
    )

    @Test fun `one gate output feeding two circuit outputs shares one name`() {
        val vhdl = accepted(twoOutputs("out_z"))
        assertTrue(vhdl.contains("out_z1 <= out_z;") || vhdl.contains("out_z <= out_z1;"), vhdl)
    }

    @Test fun `one gate output feeding two circuit outputs with different names is rejected as VR-11`() {
        rejected(twoOutputs("out_z1"), "VR-11", "node_1.Z")
    }

    // ---- the simplest circuit and two drivers ----

    @Test fun `a gate that feeds only one circuit output keeps the port's name`() {
        accepted(ir(ins + listOf(p("out_z", "OUT")), listOf(n("node_1", "AND")),
            listOf(e("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), e("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
                e("e3", "node_1", "Z", "PORT:out_z", "in", "out_z"))))
    }

    @Test fun `two different sources that share a name are VR-05 (two drivers), not VR-11`() {
        val json = ir(ins + listOf(p("out_z", "OUT")), listOf(n("node_1", "AND"), n("node_2", "OR"), n("node_3", "NOT")),
            listOf(e("e1", "PORT:in_a", "out", "node_1", "A", "in_a"), e("e2", "PORT:in_b", "out", "node_1", "B", "in_b"),
                e("e3", "PORT:in_a", "out", "node_2", "A", "in_a"), e("e4", "PORT:in_b", "out", "node_2", "B", "in_b"),
                e("e5", "node_1", "Z", "node_3", "A", "sig_1"), e("e6", "node_2", "Z", "node_3", "A", "sig_1"),
                e("e7", "node_3", "Z", "PORT:out_z", "in", "out_z")))
        val d = rejected(json, "VR-05")
        assertTrue(d.none { it.ruleId == "VR-11" }, "no VR-11 for two sources: $d")
    }
}
