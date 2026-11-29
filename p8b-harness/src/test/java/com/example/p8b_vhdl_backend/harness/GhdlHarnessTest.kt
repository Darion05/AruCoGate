package com.example.p8b_vhdl_backend.harness

import com.example.p8b_vhdl_backend.SynthesisResult
import com.example.p8b_vhdl_backend.VhdlPipelineOrchestrator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * The desktop GHDL harness against TC-INT-08 (SRS P8B-FR-05, P8B-FR-06, PR-07, P8B-PLT-04, P8B-IF-03, P8B-DAT-02,
 * P8J-SEC-03). Tests marked "real GHDL" are skipped, not passed, when `ghdl` is not on the PATH.
 */
class GhdlHarnessTest {

    private val knownGood = """
        library IEEE;
        use IEEE.STD_LOGIC_1164.ALL;

        entity dummy_test is
            Port ( in_a : in STD_LOGIC; out_z : out STD_LOGIC );
        end entity dummy_test;

        architecture structural of dummy_test is
        begin
            out_z <= in_a;
        end architecture structural;
    """.trimIndent() + "\n"

    private fun realGhdl(): String? =
        System.getenv("PATH").orEmpty().split(File.pathSeparator)
            .flatMap { listOf(File(it, "ghdl"), File(it, "ghdl.exe")) }.firstOrNull { it.canExecute() }?.path

    private fun standIn(mode: String, millis: Long = 0): List<String> {
        val java = File(System.getProperty("java.home"), "bin/java").path
        return listOf(java, "-cp", System.getProperty("java.class.path"), "com.example.p8b_vhdl_backend.harness.StandInGhdlKt", mode, "$millis")
    }

    private fun harness(dir: File, ghdl: List<String>, limit: Long = GhdlHarness.DEFAULT_TIME_LIMIT_MILLIS) =
        GhdlHarness(ghdl, File(dir, "records"), File(dir, "work"), limit)

    // Kept from the former GhdlExecutorTest: a missing file is a failure that says so.
    @Test
    fun `a file that does not exist is a failed check that says so`(@TempDir dir: File) {
        val r = harness(dir, listOf("ghdl")).verify(File(dir, "non_existent.vhd"))
        assertFalse(r.passed)
        assertTrue(r.diagnostic.contains("does not exist"), r.diagnostic)
        assertTrue(r.recordFile.isFile)
    }

    // Kept from the former GhdlExecutorTest: a valid file is handled without crashing, with or without GHDL.
    @Test
    fun `a valid file is handled without crashing`(@TempDir dir: File) {
        val f = File(dir, "dummy_test.vhd").apply { writeText(knownGood) }
        val r = harness(dir, listOf(realGhdl() ?: "ghdl")).verify(f)
        assertNotNull(r)
        assertTrue(r.recordFile.isFile)
    }

    @Test
    fun `(d) a GHDL path that does not exist is a failed check naming the missing executable`(@TempDir dir: File) {
        val f = File(dir, "dummy_test.vhd").apply { writeText(knownGood) }
        val r = harness(dir, listOf(File(dir, "no-such-ghdl").path)).verify(f)
        assertFalse(r.passed)
        assertTrue(r.diagnostic.contains("not found"), r.diagnostic)
        assertTrue(r.recordFile.readText().contains("Result:           FAIL"))
    }

    @Test
    fun `(e) GHDL that never finishes is stopped at the limit and recorded as a timeout`(@TempDir dir: File) {
        val f = File(dir, "dummy_test.vhd").apply { writeText(knownGood) }
        val r = harness(dir, standIn("hang"), limit = 3000).verify(f)
        assertFalse(r.passed)
        assertTrue(r.diagnostic.startsWith("Timeout"), r.diagnostic)
        assertEquals(1, r.steps.size)
        assertTrue(r.steps.single().timedOut)
        assertTrue(r.elapsedMillis < 3000 + 4000, "stopped near the limit, took ${r.elapsedMillis} ms")
    }

    @Test
    fun `(f) elaboration only gets the time analysis left over`(@TempDir dir: File) {
        val f = File(dir, "dummy_test.vhd").apply { writeText(knownGood) }
        val limit = 4000L
        val t0 = System.nanoTime()
        val r = harness(dir, standIn("slow-analysis", 2000), limit).verify(f)
        val budgetMillis = (System.nanoTime() - t0) / 1_000_000
        assertFalse(r.passed)
        assertEquals(2, r.steps.size, "analysis finished, elaboration started")
        assertEquals(0, r.steps[0].exitCode)
        assertTrue(r.steps[1].timedOut)
        // One budget for both steps: if elaboration had a fresh 4 s, the run would take about 2 + 4 s plus start-up.
        assertTrue(budgetMillis < limit + 3500, "analysis + elaboration took $budgetMillis ms against a $limit ms budget")
    }

    @Test
    fun `a repeated run writes a new record and leaves the first unchanged`(@TempDir dir: File) {
        val f = File(dir, "dummy_test.vhd").apply { writeText(knownGood) }
        val h = harness(dir, listOf(File(dir, "no-such-ghdl").path))
        val first = h.verify(f)
        val firstText = first.recordFile.readText()
        val second = h.verify(f)
        assertNotEquals(first.recordFile, second.recordFile)
        assertEquals(firstText, first.recordFile.readText())
        assertEquals(2, File(dir, "records").listFiles()!!.size)
    }

    @Test
    fun `the harness never deletes or changes other files next to the checked file`(@TempDir dir: File) {
        val src = File(dir, "src").apply { mkdirs() }
        val f = File(src, "dummy_test.vhd").apply { writeText(knownGood) }
        val other = File(src, "other_2.vhd").apply { writeText("-- keep me\n") }
        harness(dir, listOf(realGhdl() ?: "ghdl")).verify(f)
        assertEquals("-- keep me\n", other.readText())
        assertEquals(knownGood, f.readText())
        assertEquals(setOf("dummy_test.vhd", "other_2.vhd"), src.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `the top entity comes from the generated header, else the last entity declared`() {
        assertEquals("adder", GhdlHarness.topEntity("-- Design:       adder\nentity adder_and_gate is\nentity adder is\n"))
        assertEquals("dummy_test", GhdlHarness.topEntity(knownGood))
    }

    @Test
    fun `(b) real GHDL - a known-good file passes and the record has version, commands and exit codes`(@TempDir dir: File) {
        val ghdl = realGhdl(); assumeTrue(ghdl != null, "GHDL is not installed: skipped, not passed")
        val f = File(dir, "dummy_test.vhd").apply { writeText(knownGood) }
        val r = harness(dir, listOf(ghdl!!)).verify(f)
        assertTrue(r.passed, r.recordFile.readText())
        val rec = r.recordFile.readText()
        assertTrue(rec.contains("GHDL version:     GHDL"), rec)
        assertTrue(rec.contains("-a --std=08"), rec)
        assertTrue(rec.contains("-e --std=08"), rec)
        assertTrue(rec.contains("Exit code:        0"), rec)
    }

    @Test
    fun `(c) real GHDL - a syntax error fails analysis and elaboration is not run`(@TempDir dir: File) {
        val ghdl = realGhdl(); assumeTrue(ghdl != null, "GHDL is not installed: skipped, not passed")
        val f = File(dir, "broken.vhd").apply { writeText(knownGood.replace("end entity dummy_test;", "end entity dummy_test")) }
        val r = harness(dir, listOf(ghdl!!)).verify(f)
        assertFalse(r.passed)
        assertEquals(1, r.steps.size)
        assertNotEquals(0, r.steps.single().exitCode)
        assertTrue(r.diagnostic.startsWith("Analysis failed"), r.diagnostic)
    }

    @Test
    fun `(a, g) real GHDL - generated VHDL passes, and a numbered copy elaborates the unnumbered entity`(@TempDir dir: File) {
        val ghdl = realGhdl(); assumeTrue(ghdl != null, "GHDL is not installed: skipped, not passed")
        val ir = javaClass.getResource("/p8b_example_single_and.json")!!.readText()
        val out = File(dir, "out")
        val first = VhdlPipelineOrchestrator(out.path).processP8aInput(ir) as SynthesisResult.Success
        val second = VhdlPipelineOrchestrator(out.path).processP8aInput(ir) as SynthesisResult.Success
        assertEquals("p8a_test_circuit_2.vhd", second.generatedVhdlFile.name)
        val h = harness(dir, listOf(ghdl!!))
        val a = h.verify(first.generatedVhdlFile)
        assertTrue(a.passed, a.recordFile.readText())
        assertTrue(a.sourceIr!!.contains("SHA-256"), a.sourceIr)
        val g = h.verify(second.generatedVhdlFile)
        assertTrue(g.passed, g.recordFile.readText())
        assertEquals("p8a_test_circuit", g.topEntity)
        assertTrue(g.steps[0].command.last().endsWith("p8a_test_circuit_2.vhd"))
    }

    @Test
    fun `the command line compiles to standard output and rejects to standard error`(@TempDir dir: File) {
        val irText = javaClass.getResource("/p8b_example_single_and.json")!!.readText()
        val ir = File(dir, "c.json").apply { writeText(irText) }
        val out = mutableListOf<String>(); val err = mutableListOf<String>()
        assertEquals(0, runCli(listOf("compile", ir.path, "--out", File(dir, "o").path), { out += it }, { err += it }))
        assertTrue(out.single().contains("entity p8a_test_circuit is"))
        assertTrue(err.any { it.startsWith("Saved:") })

        val bad = File(dir, "bad.json").apply { writeText("{ not json") }
        out.clear(); err.clear()
        assertEquals(1, runCli(listOf("compile", bad.path, "--out", File(dir, "o").path), { out += it }, { err += it }))
        assertTrue(out.isEmpty())
        assertTrue(err.any { it.contains("P8B-FR-01") }, err.toString())
    }
}
