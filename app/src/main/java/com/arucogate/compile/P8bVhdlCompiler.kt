package com.arucogate.compile

import com.example.p8b_vhdl_backend.Diagnostic
import com.example.p8b_vhdl_backend.DiagnosticSeverity
import com.example.p8b_vhdl_backend.SynthesisResult
import com.example.p8b_vhdl_backend.VhdlPipelineOrchestrator
import java.io.File
import java.io.IOException

/**
 * Runs the P8B core on Circuit Graph IR text and writes the generated VHDL into [outputDir].
 *
 * Mapping is one to one and adds nothing: P8B's `Success` becomes [CompileOutcome.Generated] (with its non-blocking
 * warnings), `ValidationError` becomes [CompileOutcome.Rejected], `Failure` becomes [CompileOutcome.Error].
 *
 * The P8B core never runs GHDL; GHDL verification is the separate desktop harness module, which the app does not
 * depend on (lecturer ruling L1, SRS P8B-PLT-03, `AGENTS.md` safeguard 5).
 *
 * P8B writes one self-contained file to [outputDir] (HDL convention rule 2): `<entityName>.vhd`, or the next free
 * numbered name such as `<entityName>_2.vhd`; an existing file is never overwritten (SRS P8B-FR-04, P8J-SEC-03).
 */
class P8bVhdlCompiler(private val outputDir: File) : VhdlCompiler {

    override fun compile(irJson: String): CompileOutcome = runPipeline(irJson, null)

    override fun compile(irJson: String, onStageTimed: (CompileStage, Long) -> Unit): CompileOutcome =
        runPipeline(irJson, onStageTimed)

    private fun runPipeline(irJson: String, onStageTimed: ((CompileStage, Long) -> Unit)?): CompileOutcome =
        try {
            val pipeline = if (onStageTimed == null) {
                VhdlPipelineOrchestrator(outputDir.absolutePath)
            } else {
                VhdlPipelineOrchestrator(outputDir.absolutePath) { stage, nanos ->
                    val appStage = when (stage) {
                        VhdlPipelineOrchestrator.Stage.VALIDATION -> CompileStage.PARSE_AND_VALIDATE
                        VhdlPipelineOrchestrator.Stage.GENERATION_AND_SAVE -> CompileStage.GENERATE_AND_SAVE
                    }
                    onStageTimed(appStage, nanos)
                }
            }
            when (val result = pipeline.processP8aInput(irJson)) {
                is SynthesisResult.Success ->
                    CompileOutcome.Generated(result.vhdlCode, result.generatedVhdlFile, result.warnings.map(::toCompile))

                is SynthesisResult.ValidationError ->
                    CompileOutcome.Rejected(result.diagnostics.map(::toCompile))

                is SynthesisResult.Failure -> CompileOutcome.Error(describe(result.exception))
            }
        } catch (e: Exception) {
            // P8B catches its own exceptions; this keeps any other failure from crashing the app (P8B-UR-02).
            CompileOutcome.Error(describe(e))
        }

    private fun toCompile(d: Diagnostic) = CompileDiagnostic(
        severity = if (d.severity == DiagnosticSeverity.WARNING) CompileSeverity.WARNING else CompileSeverity.ERROR,
        ruleId = d.ruleId,
        elementId = d.elementId,
        message = d.message
    )

    // Keeps the exception class name so an unexpected crash can be told apart from a file problem.
    private fun describe(e: Throwable): String {
        val detail = e.message?.lineSequence()?.firstOrNull()?.trim().orEmpty().ifEmpty { "no message" }
        val where = if (e is IOException) " (output folder: ${outputDir.path})" else ""
        return "${e.javaClass.simpleName}: $detail$where"
    }
}
