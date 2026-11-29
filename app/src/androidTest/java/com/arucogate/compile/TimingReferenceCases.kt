package com.arucogate.compile

import com.example.p8b_vhdl_backend.SynthesisResult
import com.example.p8b_vhdl_backend.VhdlPipelineOrchestrator
import java.io.File
import java.util.Locale

/*
 * Benchmark for SRS PR-05 (validation time) and PR-06 (VHDL generation and saving time), open decision G6.
 *
 * Plain Kotlin with no Android code, so the cases and the measuring can be checked on a desktop JVM; the instrumented
 * wrapper TimingBenchmarkTest runs them on the phone, where PR-05/06 are measured (SRS section 3.2).
 *
 * The case set is a PROPOSAL for the G6 reference set; the Group P8 managers confirm it (SRS section 4.3.2, G6).
 * This code measures; it does not decide or check any time limit.
 */

/** One reference case. [expectedRule] is null for a valid circuit, else the rule its Validation Rejection must name. */
internal class TimingCase(val id: String, val description: String, val ir: String, val expectedRule: String?)

internal object TimingReferenceCases {

    private fun port(name: String, dir: String, width: Int = 1) = """{"name":"$name","direction":"$dir","width":$width}"""
    private fun node(id: String, type: String) = """{"id":"$id","type":"$type"}"""
    private fun edge(id: String, src: String, srcPort: String, dst: String, dstPort: String, signal: String) =
        """{"id":"$id","sourceNodeId":"$src","sourcePort":"$srcPort","targetNodeId":"$dst","targetPort":"$dstPort","signalName":"$signal"}"""
    private fun ir(entity: String, ports: List<String>, nodes: List<String>, edges: List<String>) =
        """{"irVersion": 1, "entityName":"$entity","ports":[${ports.joinToString(",")}],"nodes":[${nodes.joinToString(",")}],"edges":[${edges.joinToString(",")}]}"""

    private fun fromPort(id: String, port: String, gate: String, pin: String) = edge(id, "PORT:$port", "out", gate, pin, port)
    private fun toOut(id: String, gate: String, port: String = "out_z") = edge(id, gate, "Z", "PORT:$port", "in", port)
    private fun net(id: String, from: String, gate: String, pin: String, signal: String) = edge(id, from, "Z", gate, pin, signal)

    /** One gate wired to its inputs and to out_z (the TC-INT-01 single-gate circuits). */
    private fun single(type: String, entity: String = "ref_${type.lowercase(Locale.ROOT)}"): String =
        if (type == "NOT") ir(entity, listOf(port("in_a", "IN"), port("out_z", "OUT")), listOf(node("node_1", type)),
            listOf(fromPort("e1", "in_a", "node_1", "A"), toOut("e2", "node_1")))
        else ir(entity, listOf(port("in_a", "IN"), port("in_b", "IN"), port("out_z", "OUT")), listOf(node("node_1", type)),
            listOf(fromPort("e1", "in_a", "node_1", "A"), fromPort("e2", "in_b", "node_1", "B"), toOut("e3", "node_1")))

    /** A chain of [count] NOT gates from in_a to out_z. */
    private fun notChain(count: Int, entity: String) = ir(entity, listOf(port("in_a", "IN"), port("out_z", "OUT")),
        (1..count).map { node("node_$it", "NOT") },
        listOf(fromPort("e0", "in_a", "node_1", "A")) +
            (1 until count).map { net("e$it", "node_$it", "node_${it + 1}", "A", "net_$it") } +
            toOut("e$count", "node_$count"))

    private val and = single("AND", "ref_size")

    /** [base] padded with an extra (ignored) field to exactly [bytes] bytes of UTF-8. */
    private fun padded(base: String, bytes: Int): String {
        val text = base.dropLast(1) + ",\"pad\":\"" + "x".repeat(bytes - base.length - 9) + "\"}"
        check(text.toByteArray(Charsets.UTF_8).size == bytes)
        return text
    }

    val all: List<TimingCase> = listOf(
        // ---- valid circuits: PR-05 and PR-06 ----
        TimingCase("v01", "AND, one gate (TC-INT-01)", single("AND"), null),
        TimingCase("v02", "OR, one gate (TC-INT-01)", single("OR"), null),
        TimingCase("v03", "NOT, one gate (TC-INT-01)", single("NOT"), null),
        TimingCase("v04", "NAND, one gate (TC-INT-01)", single("NAND"), null),
        TimingCase("v05", "NOR, one gate (TC-INT-01)", single("NOR"), null),
        TimingCase("v06", "XOR, one gate (TC-INT-01)", single("XOR"), null),
        TimingCase("v07", "Chain of two gates, AND then NOT (TC-INT-01)", ir("ref_chain",
            listOf(port("in_a", "IN"), port("in_b", "IN"), port("out_z", "OUT")),
            listOf(node("node_1", "AND"), node("node_2", "NOT")),
            listOf(fromPort("e1", "in_a", "node_1", "A"), fromPort("e2", "in_b", "node_1", "B"),
                net("e3", "node_1", "node_2", "A", "net_1"), toOut("e4", "node_2"))), null),
        TimingCase("v08", "Eight gates, all six types, inputs fanned out (TC-INT-01; VR-08 maximum)", ir("ref_eight",
            listOf("in_a", "in_b", "in_c", "in_d").map { port(it, "IN") } + port("out_z", "OUT"),
            listOf(node("node_1", "AND"), node("node_2", "OR"), node("node_3", "NAND"), node("node_4", "NOR"),
                node("node_5", "XOR"), node("node_6", "AND"), node("node_7", "OR"), node("node_8", "NOT")),
            listOf(fromPort("e1", "in_a", "node_1", "A"), fromPort("e2", "in_b", "node_1", "B"),
                fromPort("e3", "in_c", "node_2", "A"), fromPort("e4", "in_d", "node_2", "B"),
                fromPort("e5", "in_a", "node_3", "A"), fromPort("e6", "in_c", "node_3", "B"),
                fromPort("e7", "in_b", "node_4", "A"), fromPort("e8", "in_d", "node_4", "B"),
                net("e9", "node_1", "node_5", "A", "net_1"), net("e10", "node_2", "node_5", "B", "net_2"),
                net("e11", "node_3", "node_6", "A", "net_3"), net("e12", "node_4", "node_6", "B", "net_4"),
                net("e13", "node_5", "node_7", "A", "net_5"), net("e14", "node_6", "node_7", "B", "net_6"),
                net("e15", "node_7", "node_8", "A", "net_7"), toOut("e16", "node_8"))), null),
        TimingCase("v09", "Four gates with fan-out (same circuit as p8b-core/src/test/resources/p8a_input.json)", ir("fanout_test",
            listOf(port("in_a", "IN"), port("in_b", "IN"), port("out_z", "OUT")),
            listOf(node("and_1", "AND"), node("or_1", "OR"), node("nor_1", "NOR"), node("and_2", "AND")),
            listOf(fromPort("e1", "in_a", "and_1", "A"), fromPort("e2", "in_b", "and_1", "B"),
                net("e3", "and_1", "or_1", "A", "sig_and1"), net("e4", "and_1", "or_1", "B", "sig_and1"),
                net("e5", "and_1", "nor_1", "A", "sig_and1"), net("e6", "and_1", "nor_1", "B", "sig_and1"),
                net("e7", "or_1", "and_2", "A", "sig_or"), net("e8", "nor_1", "and_2", "B", "sig_nor"),
                toOut("e9", "and_2"))), null),
        TimingCase("v10", "One AND gate in a file of exactly 1,000,000 bytes (PR-03 largest accepted)", padded(and, 1_000_000), null),

        // ---- rejected inputs: PR-05 only (TC-INT-05 kinds) ----
        TimingCase("r01", "Not valid JSON", "{\n  \"entityName\": \"demo\",\n  \"ports\": [ ,\n}", "P8B-FR-01"),
        TimingCase("r02", "Required field missing (nodes)", and.replace("\"nodes\":", "\"gates\":"), "P8B-FR-01"),
        TimingCase("r03", "Port of width 2", and.replace("\"width\":1", "\"width\":2"), "P8B-FR-01"),
        TimingCase("r04", "Unsupported gate type XNOR", and.replace("\"AND\"", "\"XNOR\""), "VR-06"),
        TimingCase("r05", "Nine gates", notChain(9, "ref_nine"), "VR-08"),
        TimingCase("r06", "Combinational loop", ir("ref_loop", listOf(port("in_a", "IN"), port("out_z", "OUT")),
            listOf(node("node_1", "AND"), node("node_2", "NOT")),
            listOf(fromPort("e1", "in_a", "node_1", "A"), net("e2", "node_2", "node_1", "B", "net_2"),
                net("e3", "node_1", "node_2", "A", "net_1"), toOut("e4", "node_2"))), "VR-07"),
        TimingCase("r07", "Gate input with two drivers", ir("ref_two_drivers",
            listOf(port("in_a", "IN"), port("in_b", "IN"), port("out_z", "OUT")), listOf(node("node_1", "AND")),
            listOf(fromPort("e1", "in_a", "node_1", "A"), fromPort("e2", "in_b", "node_1", "B"),
                fromPort("e3", "in_a", "node_1", "B"), toOut("e4", "node_1"))), "VR-05"),
        TimingCase("r08", "Gate input B not connected", ir("ref_unwired",
            listOf(port("in_a", "IN"), port("out_z", "OUT")), listOf(node("node_1", "AND")),
            listOf(fromPort("e1", "in_a", "node_1", "A"), toOut("e2", "node_1"))), "VR-04"),
        TimingCase("r09", "File of 1,000,001 bytes (PR-03 one byte over)", padded(and, 1_000_001), "PR-03"),
        TimingCase("r10", "Entity name is the reserved word 'entity'", single("AND", "entity"), "VR-01"),
    )
}

/** Times of one case over all runs, in nanoseconds; [generationNs] is empty for a rejected case. */
internal class CaseTiming(val case: TimingCase, val validationNs: List<Long>, val generationNs: List<Long>)

/**
 * Runs [case] [runs] times through the P8B pipeline the app uses (VhdlPipelineOrchestrator.processP8aInput), each run
 * saving into its own new, empty folder under [workRoot], which is deleted afterwards. Throws if an outcome differs
 * from what the case expects, so a wrong case cannot be timed by mistake.
 */
internal fun measureCase(case: TimingCase, workRoot: File, runs: Int): CaseTiming {
    val validation = mutableListOf<Long>()
    val generation = mutableListOf<Long>()
    repeat(runs) { i ->
        val dir = File(workRoot, "${case.id}_$i")
        var v = -1L
        var g = -1L
        val result = VhdlPipelineOrchestrator(dir.path) { stage, nanos ->
            when (stage) {
                VhdlPipelineOrchestrator.Stage.VALIDATION -> v = nanos
                VhdlPipelineOrchestrator.Stage.GENERATION_AND_SAVE -> g = nanos
            }
        }.processP8aInput(case.ir)
        dir.deleteRecursively()
        val ok = when (val rule = case.expectedRule) {
            null -> result is SynthesisResult.Success
            else -> result is SynthesisResult.ValidationError && result.diagnostics.any { it.ruleId == rule }
        }
        check(ok) { "Case ${case.id} (${case.description}) expected ${case.expectedRule ?: "Success"} but got $result" }
        check(v >= 0) { "Case ${case.id}: no validation time reported" }
        validation += v
        if (case.expectedRule == null) {
            check(g >= 0) { "Case ${case.id}: no generation time reported" }
            generation += g
        }
    }
    return CaseTiming(case, validation, generation)
}

private fun ms(nanos: Long) = String.format(Locale.ROOT, "%.3f", nanos / 1e6)

private fun median(xs: List<Long>): Long {
    val s = xs.sorted()
    return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
}

/**
 * The smallest time that at least 95% of the cases meet, judging each case by its worst run: the k-th smallest of
 * the per-case worst times, k = ceil(0.95 x number of cases). This mirrors the wording of PR-05/06 ("at least 95% of
 * the reference test cases"); it is a measurement, not the agreed limit.
 */
private fun ninetyFivePercentOfCases(worst: List<Long>): Pair<Int, Long> {
    val k = (95 * worst.size + 99) / 100
    return k to worst.sorted()[k - 1]
}

/** Plain-text report: conditions, a per-case table, the 95%-of-cases figures, and every run as CSV. */
internal fun timingReport(results: List<CaseTiming>, conditions: List<String>): String = buildString {
    appendLine("G6 timing benchmark for SRS PR-05 (validation) and PR-06 (generation and saving).")
    appendLine("Measurements only: the reference set is proposed and no time limit is decided here.")
    appendLine()
    appendLine("Conditions:")
    conditions.forEach { appendLine("  $it") }
    appendLine()
    appendLine("Per case, in milliseconds (first run / median / worst run):")
    appendLine("case | expected | validation | generation and save | description")
    for (r in results) {
        val gen = if (r.generationNs.isEmpty()) "-" else
            "${ms(r.generationNs.first())} / ${ms(median(r.generationNs))} / ${ms(r.generationNs.max())}"
        appendLine("${r.case.id} | ${r.case.expectedRule ?: "Success"} | " +
            "${ms(r.validationNs.first())} / ${ms(median(r.validationNs))} / ${ms(r.validationNs.max())} | $gen | ${r.case.description}")
    }
    appendLine()
    val (k5, t5) = ninetyFivePercentOfCases(results.map { it.validationNs.max() })
    appendLine("PR-05, validation, all ${results.size} cases: at least 95% of cases means $k5 of ${results.size}; " +
        "$k5 cases finished every run within ${ms(t5)} ms; slowest case worst run ${ms(results.maxOf { it.validationNs.max() })} ms.")
    val valid = results.filter { it.generationNs.isNotEmpty() }
    val (k6, t6) = ninetyFivePercentOfCases(valid.map { it.generationNs.max() })
    appendLine("PR-06, generation and save, ${valid.size} valid cases: at least 95% of cases means $k6 of ${valid.size}; " +
        "$k6 cases finished every run within ${ms(t6)} ms; slowest case worst run ${ms(valid.maxOf { it.generationNs.max() })} ms.")
    appendLine()
    appendLine("CSV:")
    appendLine("case,expected,run,validation_ns,generation_and_save_ns")
    for (r in results) r.validationNs.forEachIndexed { i, v ->
        appendLine("${r.case.id},${r.case.expectedRule ?: "Success"},${i + 1},$v,${r.generationNs.getOrNull(i) ?: ""}")
    }
}
