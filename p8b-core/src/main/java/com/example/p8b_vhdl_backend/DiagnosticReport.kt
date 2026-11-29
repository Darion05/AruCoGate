// File: Diagnostic.kt
package com.example.p8b_vhdl_backend

@Suppress("unused")
enum class DiagnosticSeverity {
    ERROR, WARNING
}

@Suppress("unused")
data class Diagnostic(
    val severity: DiagnosticSeverity,
    val ruleId: String,
    val elementId: String?,
    val message: String
)

class CircuitValidationException(
    val diagnostics: List<Diagnostic>
) : Exception(formatDiagnostics(diagnostics)) {

    companion object {
        private fun formatDiagnostics(diagnostics: List<Diagnostic>): String {
            val sb = StringBuilder()
            sb.appendLine("\n========================================================")
            sb.appendLine("       CIRCUIT GRAPH REJECTED - DIAGNOSTIC REPORT       ")
            sb.appendLine("========================================================")
            diagnostics.forEachIndexed { index, diag ->
                val target = diag.elementId?.let { " [Target: $it]" } ?: ""
                sb.appendLine("${index + 1}. [${diag.severity}] (${diag.ruleId})$target ${diag.message}")
            }
            sb.appendLine("--------------------------------------------------------")
            sb.appendLine("Code generation halted. No VHDL output was written.")
            return sb.toString()
        }
    }
}