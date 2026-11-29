package com.example.p8b_vhdl_backend.harness

import com.example.p8b_vhdl_backend.DiagnosticSeverity
import com.example.p8b_vhdl_backend.SynthesisResult
import com.example.p8b_vhdl_backend.VhdlPipelineOrchestrator
import java.io.File
import kotlin.system.exitProcess

private const val USAGE = """Usage:
  compile <ir.json> [--out <folder>]
      Validates the IR with the P8B core and generates VHDL. The VHDL goes to standard output; the saved
      path, warnings and errors go to standard error. Exit code 0 = generated, 1 = rejected, 2 = failure.
  verify <file.vhd>... [--ghdl <ghdl executable>] [--records <folder>] [--work <folder>]
      Runs GHDL analysis and elaboration (VHDL-2008, 5 s per file) on each file in its own work folder and
      writes one new verification record per file. Exit code 0 = all passed, 1 = at least one failed."""

/** The P8B command line (SDD section 9.1): `compile` uses the same core as the app; `verify` is the GHDL harness. */
fun main(args: Array<String>) {
    exitProcess(runCli(args.toList(), System.out::println, System.err::println))
}

internal fun runCli(args: List<String>, out: (String) -> Unit, err: (String) -> Unit): Int {
    fun option(name: String): String? = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    val optionValues = listOf("--out", "--ghdl", "--records", "--work").mapNotNull { option(it) }.toSet()
    val positional = args.drop(1).filter { !it.startsWith("--") && it !in optionValues }

    return when (args.firstOrNull()) {
        "compile" -> {
            val ir = positional.singleOrNull() ?: run { err(USAGE); return 2 }
            val outDir = option("--out") ?: "build/generated_vhdl"
            when (val r = VhdlPipelineOrchestrator(outDir).processIrFile(File(ir))) {
                is SynthesisResult.Success -> {
                    r.warnings.forEach { err("WARNING (${it.ruleId}) ${it.elementId ?: ""}: ${it.message}") }
                    err("Saved: ${r.generatedVhdlFile.path} (not verified with GHDL)")
                    out(r.vhdlCode)
                    0
                }
                is SynthesisResult.ValidationError -> {
                    err("REJECTED: no VHDL was generated.")
                    r.diagnostics.forEach {
                        val tag = if (it.severity == DiagnosticSeverity.WARNING) "WARNING" else "ERROR"
                        err("$tag (${it.ruleId}) ${it.elementId ?: ""}: ${it.message}")
                    }
                    1
                }
                is SynthesisResult.Failure -> {
                    err("FAILED: ${r.exception.message ?: r.exception.javaClass.simpleName}")
                    2
                }
            }
        }
        "verify" -> {
            if (positional.isEmpty()) { err(USAGE); return 2 }
            val harness = GhdlHarness(
                ghdlCommand = listOf(option("--ghdl") ?: "ghdl"),
                recordsDir = File(option("--records") ?: "verification-records"),
                workRoot = option("--work")?.let(::File) ?: File(System.getProperty("java.io.tmpdir"), "p8b-ghdl-work")
            )
            var allPassed = true
            for (path in positional) {
                val r = harness.verify(File(path))
                allPassed = allPassed && r.passed
                out("${if (r.passed) "PASS" else "FAIL"}  $path  ${r.diagnostic}  (record: ${r.recordFile.path})")
            }
            if (allPassed) 0 else 1
        }
        else -> { err(USAGE); 2 }
    }
}
