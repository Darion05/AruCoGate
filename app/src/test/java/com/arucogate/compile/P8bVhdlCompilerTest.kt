package com.arucogate.compile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The gateway to the P8B core ([P8bVhdlCompiler]) on hand-written Circuit Graph IR text.
 * Expected results come from the SRS (v1.0 Draft 2: P8B-FR-01, P8B-FR-02 / Table 1, P8B-UR-02) and the SDD section 6.3.
 * A test that asserts the SRS and fails is @Ignore'd with the defect ID, never rewritten to match P8B. The three tests
 * that were @Ignore'd for CD-8 (VR-06), the syntax-error line (P8B-FR-01) and CD-3 (VR-10) run again since P8B was
 * brought up to the SRS on 26 Nov 2026; their assertions are unchanged.
 * P8A's real output going through the gateway is tested in [IrSeamTest].
 */
class P8bVhdlCompilerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val out by lazy { tmp.newFolder("vhdl") }

    private fun compile(ir: String) = P8bVhdlCompiler(out).compile(ir)

    private fun filesIn(dir: File) = dir.listFiles()?.map { it.name }?.sorted().orEmpty()

    /** P8A's own reference IR for a single AND gate (the file the IR contract rule names). */
    private fun reference() = javaClass.getResource("/ir/p8b_example_single_and.json")!!.readText()

    // ---- accepted circuit ----

    @Test
    fun validSingleAnd_isGenerated_andTheFileIsWrittenInTheGivenFolder() {
        val outcome = compile(reference())

        assertTrue("expected Generated but was $outcome", outcome is CompileOutcome.Generated)
        outcome as CompileOutcome.Generated
        assertTrue(outcome.file.isFile)
        assertEquals(out.canonicalFile, outcome.file.parentFile.canonicalFile)
        assertTrue(outcome.vhdlText.contains("entity p8a_test_circuit is"))
        assertEquals(outcome.vhdlText, outcome.file.readText())
        // The design is one self-contained file (HDL convention rule 2) and each gate is a direct entity instance (L7).
        assertEquals(listOf("p8a_test_circuit.vhd"), filesIn(out))
        assertFalse(outcome.vhdlText, outcome.vhdlText.contains("component"))
        assertTrue(outcome.vhdlText, outcome.vhdlText.contains("entity work.p8a_test_circuit_and_gate"))
    }

    @Test
    fun observerReportsPipelineStagesAndOmitsGenerationForRejectedIr() {
        val compiler = P8bVhdlCompiler(out)
        val stages = mutableListOf<CompileStage>()
        val observe: (CompileStage, Long) -> Unit = { stage, nanos ->
            assertTrue(nanos >= 0)
            stages += stage
        }

        assertTrue(compiler.compile(reference(), observe) is CompileOutcome.Generated)
        assertEquals(listOf(CompileStage.PARSE_AND_VALIDATE, CompileStage.GENERATE_AND_SAVE), stages)

        stages.clear()
        assertTrue(compiler.compile("not JSON", observe) is CompileOutcome.Rejected)
        assertEquals(listOf(CompileStage.PARSE_AND_VALIDATE), stages)
    }

    // ---- rejected circuits (SRS Table 1) ----

    @Test
    fun floatingGateInput_isRejectedWithVr04_andNoVhdlIsWritten() {
        val ir = """
            {"irVersion": 1, "entityName":"floating_test",
             "ports":[{"name":"in_a","direction":"IN","width":1},{"name":"out_z","direction":"OUT","width":1}],
             "nodes":[{"id":"node_1","type":"AND"}],
             "edges":[
               {"id":"edge_1","sourceNodeId":"PORT:in_a","sourcePort":"out","targetNodeId":"node_1","targetPort":"A","signalName":"in_a"},
               {"id":"edge_2","sourceNodeId":"node_1","sourcePort":"Z","targetNodeId":"PORT:out_z","targetPort":"in","signalName":"out_z"}]}
        """.trimIndent()

        val outcome = compile(ir)

        assertTrue("expected Rejected but was $outcome", outcome is CompileOutcome.Rejected)
        val d = (outcome as CompileOutcome.Rejected).diagnostics
        assertTrue(d.any { it.ruleId == "VR-04" && it.elementId == "node_1" && it.severity == CompileSeverity.ERROR })
        assertTrue(d.all { it.message.isNotBlank() })
        assertEquals(emptyList<String>(), filesIn(out).filter { it.endsWith(".vhd") })
    }

    // ---- input that is not an IR file (SRS P8B-FR-01, P8B-UR-02: never an uncaught crash) ----

    @Test
    fun textThatIsNotJson_neverGeneratesVhdl_neverThrows_andWritesNothing() {
        val outcome = compile("{ this is not json")

        assertNotEquals(CompileOutcome.Generated::class, outcome::class)
        assertTrue(outcome is CompileOutcome.Error || outcome is CompileOutcome.Rejected)
        assertEquals(emptyList<String>(), filesIn(out))
    }

    @Test
    fun unsupportedGateType_isRejectedWithVr06() {
        val outcome = compile(reference().replace("\"AND\"", "\"XNOR\""))

        assertTrue("expected Rejected but was $outcome", outcome is CompileOutcome.Rejected)
        assertTrue((outcome as CompileOutcome.Rejected).diagnostics.any { it.ruleId == "VR-06" })
    }

    @Test
    fun syntaxError_reportsTheLine() {
        val outcome = compile("{\n  \"entityName\": \"x\",\n  oops\n}")

        val message = when (outcome) {
            is CompileOutcome.Rejected -> outcome.diagnostics.joinToString(" ") { it.message }
            is CompileOutcome.Error -> outcome.message
            else -> ""
        }
        assertTrue("no line number in: $message", Regex("line\\s*3|:3\\b").containsMatchIn(message))
    }

    @Test
    fun circuitWithNoGatesAndNoPorts_isRejectedWithVr10() {
        val outcome = compile("""{"irVersion": 1, "entityName":"empty_test","ports":[],"nodes":[],"edges":[]}""")

        assertTrue("expected Rejected but was $outcome", outcome is CompileOutcome.Rejected)
        assertTrue((outcome as CompileOutcome.Rejected).diagnostics.any { it.ruleId == "VR-10" })
    }

    // ---- storage failure (SRS P8B-FR-06) ----

    @Test
    fun outputFolderThatIsARegularFile_isAnError_namingThePath_andLeavesTheFileAlone() {
        val notAFolder = tmp.newFile("not_a_folder.txt").apply { writeText("keep me") }

        val outcome = P8bVhdlCompiler(notAFolder).compile(reference())

        assertTrue("expected Error but was $outcome", outcome is CompileOutcome.Error)
        assertTrue((outcome as CompileOutcome.Error).message.contains(notAFolder.path))
        assertEquals("keep me", notAFolder.readText())
    }

    // ---- GHDL is never run, and nothing else in the folder is deleted ----

    @Test
    fun otherVhdlFilesInTheOutputFolder_areNotDeleted() {
        // The former GHDL runner deleted every other .vhd file in its folder (CD-11). The core no longer runs GHDL and
        // never overwrites or deletes files, so a pre-existing design must survive.
        val other = File(out, "other_design.vhd").apply { writeText("-- someone else's design\n") }

        val outcome = compile(reference())

        assertTrue(outcome is CompileOutcome.Generated)
        assertTrue("other .vhd file was deleted", other.isFile)
        assertEquals("-- someone else's design\n", other.readText())
        assertFalse(filesIn(out).isEmpty())
    }

    // ---- numbered names (SRS P8B-FR-04, P8J-SEC-03) and warnings (note under SRS Table 1) ----

    @Test
    fun sameCircuitTwice_isSavedUnderTheNextNumberedName_andTheFirstFileIsKept() {
        val first = compile(reference()) as CompileOutcome.Generated
        val firstText = first.file.readText()
        val second = compile(reference()) as CompileOutcome.Generated

        assertEquals("p8a_test_circuit.vhd", first.file.name)
        assertEquals("p8a_test_circuit_2.vhd", second.file.name)
        assertEquals(firstText, first.file.readText())
        assertTrue(second.vhdlText.contains("entity p8a_test_circuit is"))
    }

    @Test
    fun unusedInput_isAWarning_andVhdlIsStillGenerated() {
        val ir = reference().replace(
            "{ \"name\": \"in_b\", \"direction\": \"IN\", \"width\": 1 },",
            "{ \"name\": \"in_b\", \"direction\": \"IN\", \"width\": 1 }, { \"name\": \"spare\", \"direction\": \"IN\", \"width\": 1 },"
        )
        assertTrue("fixture layout changed", ir.contains("spare"))

        val outcome = compile(ir)

        assertTrue("expected Generated but was $outcome", outcome is CompileOutcome.Generated)
        val w = (outcome as CompileOutcome.Generated).warnings
        assertEquals(listOf("spare"), w.map { it.elementId })
        assertTrue(w.all { it.severity == CompileSeverity.WARNING })
    }

    @Test
    fun everyRuleHasAPlainExplanationAndANextAction() {
        val rules = listOf("P8B-FR-01", "PR-03") + (1..11).map { "VR-%02d".format(it) } + listOf("WARN-UNUSED-INPUT", "WARN-UNDRIVEN-OUTPUT", "X-99")
        for (r in rules) {
            val e = explain(CompileDiagnostic(CompileSeverity.ERROR, r, "node_1", "technical text"))
            assertTrue(r, e.problem.isNotBlank() && e.nextAction.isNotBlank())
            assertFalse(r, e.problem.contains("technical text"))
        }
        assertTrue(explain(CompileDiagnostic(CompileSeverity.ERROR, "VR-04", "node_1", "")).problem.contains("node_1"))
    }
}
