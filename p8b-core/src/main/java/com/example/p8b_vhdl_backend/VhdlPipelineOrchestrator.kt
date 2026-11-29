package com.example.p8b_vhdl_backend

import java.io.File

/**
 * The three P8B outcomes (SDD section 6.3).
 *  - [Success]: valid circuit; VHDL generated and saved; [warnings] holds the non-blocking warnings (SRS Table 1 note).
 *  - [ValidationError]: Validation Rejection; an input rule (P8B-FR-01, PR-03) or a VR rule was broken; no VHDL.
 *  - [Failure]: Processing Failure; a file could not be read or written, or something unexpected failed.
 */
sealed class SynthesisResult {
    data class Success(
        val generatedVhdlFile: File,
        val vhdlCode: String,
        val warnings: List<Diagnostic> = emptyList()
    ) : SynthesisResult()
    data class ValidationError(val diagnostics: List<Diagnostic>) : SynthesisResult()
    data class Failure(val exception: Exception) : SynthesisResult()
}

/**
 * The P8B core pipeline: read the IR, validate it, generate VHDL, save it. Used unchanged by the Android app and the
 * desktop harness (SRS P8B-PLT-02). It never runs GHDL: verification is done by the separate desktop harness module
 * (SRS P8B-PLT-03, P8B-MTN-03).
 */
class VhdlPipelineOrchestrator(
    private val outputDirectoryPath: String = "build/generated_vhdl",
    /**
     * Called with the elapsed time of each stage, for benchmarking SRS PR-05 and PR-06; does nothing by default, so
     * the outcome is the same with or without it. [Stage.VALIDATION] is reported for every input that reaches the
     * reader, accepted or rejected; [Stage.GENERATION_AND_SAVE] only for an accepted circuit whose file was saved.
     */
    private val onStageTimed: (Stage, Long) -> Unit = { _, _ -> }
) {

    /** The two timed stages. VALIDATION: reading and checking the IR (P8B-FR-01, PR-03, VR rules; SRS PR-05).
     *  GENERATION_AND_SAVE: generating the VHDL and saving the file (SRS PR-06). Times are in nanoseconds. */
    enum class Stage { VALIDATION, GENERATION_AND_SAVE }

    /** IR text, as handed over inside the app. */
    fun processP8aInput(p8aJsonString: String): SynthesisResult =
        run(p8aJsonString) { IrReader.read(p8aJsonString) }

    /** An IR file: its bytes are checked for size and UTF-8 before parsing. */
    fun processIrFile(irFile: File): SynthesisResult {
        val bytes = try {
            irFile.readBytes()
        } catch (e: Exception) {
            return SynthesisResult.Failure(java.io.IOException("Cannot read the IR file ${irFile.path}: ${e.message}", e))
        }
        return run(String(bytes, Charsets.UTF_8)) { IrReader.read(bytes) }
    }

    private fun run(irText: String, read: () -> CircuitGraph): SynthesisResult =
        try {
            val validationStart = System.nanoTime()
            val (circuit, warnings) = try {
                val circuit = read()
                circuit to CircuitValidator().validate(circuit)
            } finally {
                onStageTimed(Stage.VALIDATION, System.nanoTime() - validationStart)
            }
            val generationStart = System.nanoTime()
            val vhdlCode = VhdlGenerator().generate(circuit, VhdlGenerator.sha256Hex(irText))
            val exportedFile = HdlExporter(outputDirectoryPath).exportVhdl(circuit.entityName, vhdlCode)
            onStageTimed(Stage.GENERATION_AND_SAVE, System.nanoTime() - generationStart)
            SynthesisResult.Success(exportedFile, vhdlCode, warnings)
        } catch (e: CircuitValidationException) {
            SynthesisResult.ValidationError(e.diagnostics)
        } catch (e: Exception) {
            SynthesisResult.Failure(e)
        }
}
