package com.example.p8b_vhdl_backend

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Circuit Graph IR version identification (SRS P8J-IF-01, P8J-STD-03; P8B-FR-01 for a missing or invalid field; P8B-FR-02:
 * a rejected file produces no VHDL). The current format is version 1, written as the mandatory top-level JSON integer
 * `irVersion`. A file without it is rejected, not read as version 1.
 */
class IrVersionTest {

    @TempDir
    lateinit var tmp: File

    private val body = """"entityName":"demo",
        "ports":[{"name":"in_a","direction":"IN","width":1},{"name":"in_b","direction":"IN","width":1},{"name":"out_z","direction":"OUT","width":1}],
        "nodes":[{"id":"node_1","type":"AND"}],
        "edges":[{"id":"e1","sourceNodeId":"PORT:in_a","sourcePort":"out","targetNodeId":"node_1","targetPort":"A","signalName":"in_a"},
                 {"id":"e2","sourceNodeId":"PORT:in_b","sourcePort":"out","targetNodeId":"node_1","targetPort":"B","signalName":"in_b"},
                 {"id":"e3","sourceNodeId":"node_1","sourcePort":"Z","targetNodeId":"PORT:out_z","targetPort":"in","signalName":"out_z"}]"""

    private fun withVersion(json: String?) = if (json == null) "{$body}" else "{\"irVersion\":$json,$body}"

    private fun run(json: String): Pair<SynthesisResult, File> {
        val out = File(tmp, "out_${System.nanoTime()}")
        return VhdlPipelineOrchestrator(out.path).processP8aInput(json) to out
    }

    private fun assertRejected(json: String, rule: String, mentions: String): List<Diagnostic> {
        val (r, out) = run(json)
        assertTrue(r is SynthesisResult.ValidationError, "expected a validation rejection, was $r")
        val d = (r as SynthesisResult.ValidationError).diagnostics
        assertEquals(1, d.size, "only the version is reported, nothing else is read: $d")
        assertEquals(rule, d[0].ruleId)
        assertEquals("irVersion", d[0].elementId)
        assertTrue(d[0].message.contains(mentions), "message should mention '$mentions': ${d[0].message}")
        assertTrue(out.listFiles().isNullOrEmpty(), "a rejected file must produce no VHDL, found ${out.listFiles()?.toList()}")
        return d
    }

    @Test fun `version 1 is accepted and VHDL is generated`() {
        val (r, out) = run(withVersion("1"))
        assertTrue(r is SynthesisResult.Success, "was $r")
        assertTrue(out.listFiles().orEmpty().any { it.name.endsWith(".vhd") })
    }

    @Test fun `a file without irVersion is rejected, not read as version 1`() {
        assertRejected(withVersion(null), IrReader.INPUT_RULE, "missing")
        assertRejected(withVersion(null), IrReader.INPUT_RULE, "not read as version 1")
    }

    @Test fun `a null version is rejected`() = assertRejected(withVersion("null"), IrReader.INPUT_RULE, "null")

    @Test fun `a version that is not a JSON integer is rejected as the wrong type`() {
        for (bad in listOf("\"1\"", "1.0", "1.5", "1e0", "true", "[1]", "{\"v\":1}", "\"\"")) {
            assertRejected(withVersion(bad), IrReader.INPUT_RULE, "must be a JSON integer")
        }
    }

    @Test fun `an integer other than 1 is an unsupported version`() {
        for (v in listOf("0", "2", "-1", "99", "99999999999999999999")) {
            assertRejected(withVersion(v), IrReader.VERSION_RULE, "Unsupported IR version $v")
        }
    }

    @Test fun `the version is checked before anything else, so a bad version hides no other fault and reads no other field`() {
        // No ports, no nodes, no edges and a bad version: only the version is reported.
        val (r, _) = run("""{"irVersion":2}""")
        val d = (r as SynthesisResult.ValidationError).diagnostics
        assertEquals(listOf(IrReader.VERSION_RULE to "irVersion"), d.map { it.ruleId to it.elementId })
        // A missing version with other fields also missing: still only the version.
        val (r2, _) = run("""{}""")
        assertEquals(listOf("irVersion"), (r2 as SynthesisResult.ValidationError).diagnostics.map { it.elementId })
    }

    @Test fun `a version 1 file with another fault is still rejected for that fault`() {
        val (r, out) = run("""{"irVersion":1,"entityName":"demo","ports":[],"nodes":[],"edges":[]}""")
        assertTrue(r is SynthesisResult.ValidationError)
        assertTrue(out.listFiles().isNullOrEmpty())
    }

    @Test fun `the same rules apply to an IR file read from disk`() {
        val file = File(tmp, "unversioned.json").apply { writeText(withVersion(null)) }
        val out = File(tmp, "disk_out")
        val r = VhdlPipelineOrchestrator(out.path).processIrFile(file)
        assertTrue(r is SynthesisResult.ValidationError, "was $r")
        assertEquals("irVersion", (r as SynthesisResult.ValidationError).diagnostics.single().elementId)
        assertTrue(out.listFiles().isNullOrEmpty())
    }

    @Test fun `an unversioned copy of the reference IR is not accepted`() {
        val reference = javaClass.getResource("/p8a_input.json")!!.readText()
        assertTrue(reference.contains("\"irVersion\": 1"), "the active fixture carries its version")
        val unversioned = reference.replace(Regex("\"irVersion\":\\s*1,"), "")
        assertTrue(run(unversioned).first is SynthesisResult.ValidationError)
    }
}
