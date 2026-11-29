package com.arucogate.compile

import java.io.File

/**
 * The seam between the P8A app and the P8B core (SDD section 7.5, "App to P8B core"): Circuit Graph IR v1
 * JSON text goes in, one of three typed outcomes comes out. The app never uses P8B classes directly; only
 * [P8bVhdlCompiler] does, so P8B stays replaceable and the UI stays free of its types.
 */
fun interface VhdlCompiler {
    fun compile(irJson: String): CompileOutcome

    fun compile(irJson: String, onStageTimed: (CompileStage, Long) -> Unit): CompileOutcome = compile(irJson)
}

enum class CompileStage { PARSE_AND_VALIDATE, GENERATE_AND_SAVE }

/** The three outcomes SDD section 6.3 names. They map one to one onto P8B's result types. */
sealed class CompileOutcome {
    /**
     * VHDL was generated and written to [file]. It has NOT been checked by an HDL tool: nothing in the app
     * may present it as verified (lecturer ruling L1, SRS P8B-PLT-03).
     */
    data class Generated(
        val vhdlText: String,
        val file: File,
        /** Non-blocking warnings (unused circuit input, undriven circuit output; note under SRS Table 1). */
        val warnings: List<CompileDiagnostic> = emptyList()
    ) : CompileOutcome()

    /** Validation Rejection: the input or the circuit broke one or more rules. No VHDL was generated. */
    data class Rejected(val diagnostics: List<CompileDiagnostic>) : CompileOutcome()

    /** Processing Failure: P8B could not finish (a file it could not write, an unexpected failure). */
    data class Error(val message: String) : CompileOutcome()
}

enum class CompileSeverity { ERROR, WARNING }

/** One validation finding: the rule (for example "VR-04"), the element it concerns, and a plain message. */
data class CompileDiagnostic(
    val severity: CompileSeverity,
    val ruleId: String,
    val elementId: String?,
    val message: String
)

/** What a diagnostic means for the user, in plain language, and what to do next (SRS P8J-FR-02, P8A-UR-05). */
data class Explanation(val problem: String, val nextAction: String)

/**
 * Explains one P8B diagnostic for the result screen. The rule ID and the affected element stay visible next to this
 * text (P8B-UR-01); this adds the plain-language reading and a corrective action for the person holding the phone.
 */
fun explain(d: CompileDiagnostic): Explanation {
    val what = d.elementId?.let { " ($it)" }.orEmpty()
    return when (d.ruleId) {
        "P8B-FR-01" -> Explanation(
            "The circuit file could not be read$what.",
            "Retake the photo and approve the circuit again. If this keeps happening, report it: the app wrote a damaged circuit file."
        )
        "P8J-IF-01" -> Explanation(
            "The circuit file uses an IR format version this app cannot read$what.",
            "Retake the photo and approve the circuit again, so the app writes a new circuit file. If this keeps happening, report it: the app and its VHDL generator disagree about the file format."
        )
        "PR-03" -> Explanation(
            "The circuit file is too large to process.",
            "Use a smaller circuit (at most eight gates) and retake the photo."
        )
        "VR-01" -> Explanation(
            "The circuit name$what cannot be used as a VHDL name.",
            "Use a name that starts with a lowercase letter and has only lowercase letters, digits and single underscores, is not a VHDL keyword, and is different from the circuit's input and output names (such as in_a or out_z)."
        )
        "VR-02" -> Explanation(
            "Two circuit inputs, outputs or gates have the same name, or a name is not allowed$what.",
            "Retake the photo. If it happens again, report it: the app should never name two parts the same."
        )
        "VR-03" -> Explanation(
            "A line$what connects things that cannot be connected, for example two outputs, or a pin the gate does not have.",
            "Check that each line runs from a circuit input or a gate output to a gate input or a free end, then retake the photo."
        )
        "VR-04" -> Explanation(
            "A gate input is not connected$what.",
            "Draw a line to every input of that gate, then retake the photo."
        )
        "VR-05" -> Explanation(
            "Two different sources drive the same wire or input$what.",
            "Separate the lines so that each wire comes from only one gate output or circuit input, then retake the photo."
        )
        "VR-06" -> Explanation(
            "A gate$what is not one of the supported types.",
            "Use only the AND, OR, NOT, NAND, NOR and XOR blocks, then retake the photo."
        )
        "VR-07" -> Explanation(
            "A gate's output feeds back into its own input, directly or through other gates$what.",
            "Remove the line that loops back; the circuit must be combinational. Then retake the photo."
        )
        "VR-08" -> Explanation(
            "The circuit has more than eight gates.",
            "Use eight gate blocks or fewer, then retake the photo."
        )
        "VR-09" -> Explanation(
            "A gate's output is not connected to anything$what.",
            "Draw a line from that gate's output to another gate or to a free end (a circuit output), then retake the photo."
        )
        "VR-10" -> Explanation(
            "The circuit needs at least one gate, one circuit input and one circuit output.",
            "Add the missing part (a gate, a line with a free end going in, or a free end coming out), then retake the photo."
        )
        "VR-11" -> Explanation(
            "A wire's name is missing, not allowed, or used twice$what.",
            "Retake the photo. If it happens again, report it: the app names the wires itself."
        )
        "WARN-UNUSED-INPUT" -> Explanation(
            "Circuit input$what is not connected to anything. VHDL was still generated.",
            "If that input is not needed, remove its loose line and retake the photo; otherwise no action is needed."
        )
        "WARN-UNDRIVEN-OUTPUT" -> Explanation(
            "Circuit output$what is not driven by anything. VHDL was still generated.",
            "Connect that output to a gate if it should carry a signal, then retake the photo."
        )
        else -> Explanation(
            "The circuit broke rule ${d.ruleId}$what.",
            "Check the circuit against the capture instructions and retake the photo."
        )
    }
}
