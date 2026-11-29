package com.arucogate.compile

import com.arucogate.Block
import com.arucogate.Gate
import com.arucogate.IR_VERSION
import com.arucogate.Json
import com.arucogate.assertIrV1
import com.arucogate.extractCircuit
import com.arucogate.frame
import com.arucogate.fullyWired
import com.arucogate.toIrJson
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The IR version across the P8A / P8B seam (SRS P8J-IF-01, P8J-STD-03): P8A writes `irVersion` as the first field, the integer 1;
 * the active reference fixtures carry it; P8B rejects a file without it, and no VHDL is produced for a rejected file.
 */
class IrVersionContractTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun singleGateIr(): String {
        val b = Block(Gate.AND.markerId, 500f, 500f)
        return toIrJson(extractCircuit(frame(listOf(b), fullyWired(b))), "version_circuit")
    }

    @Test fun p8aWritesIrVersion1AsTheFirstField_andAsAnInteger() {
        val text = singleGateIr()
        assertTrue(text, text.startsWith("{\n  \"irVersion\": 1,\n  \"entityName\""))
        assertEquals(1, IR_VERSION)
        val root = assertIrV1(text)
        assertEquals(1.0, (root["irVersion"] as Number).toDouble(), 0.0)
    }

    @Test fun theReferenceFixtureIsVersioned_andTheAppAndHarnessCopiesAgree() {
        val app = javaClass.getResource("/ir/p8b_example_single_and.json")!!.readText()
        assertTrue(app.contains("\"irVersion\": 1,"))
        assertEquals(listOf("irVersion", "entityName", "ports", "nodes", "edges"), (Json.parse(app) as Map<*, *>).keys.toList())
        val harness = File("../p8b-harness/src/test/resources/p8b_example_single_and.json")
        if (harness.isFile) assertEquals(app.replace(Regex("\\s+"), ""), harness.readText().replace(Regex("\\s+"), ""))
    }

    @Test fun p8bRejectsAnUnversionedFile_withTheFieldNamed_andWritesNoVhdl() {
        val out = tmp.newFolder("vhdl")
        val unversioned = singleGateIr().replace("  \"irVersion\": 1,\n", "")
        val outcome = P8bVhdlCompiler(out).compile(unversioned)
        assertTrue("was $outcome", outcome is CompileOutcome.Rejected)
        val d = (outcome as CompileOutcome.Rejected).diagnostics.single()
        assertEquals("P8B-FR-01", d.ruleId)
        assertEquals("irVersion", d.elementId)
        assertTrue(out.listFiles().orEmpty().none { it.name.endsWith(".vhd") })
    }

    @Test fun p8bRejectsAnUnsupportedVersion_withAClearDiagnostic_andWritesNoVhdl() {
        val out = tmp.newFolder("vhdl2")
        val v2 = singleGateIr().replace("\"irVersion\": 1", "\"irVersion\": 2")
        val outcome = P8bVhdlCompiler(out).compile(v2)
        val d = (outcome as CompileOutcome.Rejected).diagnostics.single()
        assertEquals("P8J-IF-01", d.ruleId)
        assertTrue(d.message, d.message.contains("Unsupported IR version 2"))
        assertTrue(out.listFiles().orEmpty().none { it.name.endsWith(".vhd") })
        // the result screen explains it in plain language, with an action
        val e = explain(d)
        assertTrue(e.problem, e.problem.contains("format version") && e.nextAction.contains("Retake the photo"))
    }

    @Test fun aVersionedFileFromP8a_isAccepted() {
        val outcome = P8bVhdlCompiler(tmp.newFolder("vhdl3")).compile(singleGateIr())
        assertTrue("was $outcome", outcome is CompileOutcome.Generated)
    }
}
