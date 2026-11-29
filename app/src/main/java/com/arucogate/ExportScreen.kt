package com.arucogate

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.arucogate.compile.CompileDiagnostic
import com.arucogate.compile.CompileOutcome
import com.arucogate.compile.CompileSeverity
import com.arucogate.compile.explain

/** Export step (SRS P8A-FR-09): naming the circuit. The IR file is written, and handed to P8B, only on Confirm. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    state: CaptureState.Exporting,
    onNameChange: (String) -> Unit,
    onBack: () -> Unit,
    onConfirm: (String) -> Unit
) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .systemBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Export circuit", style = MaterialTheme.typography.headlineSmall)
            Text("Gates (nodes): ${state.detection.nodeCount}")
            Text("Circuit ports: ${state.detection.portCount}")
            Text("Connections (edges): ${state.detection.edgeCount}")
            val warnings = state.detection.graph.warnings.size
            if (warnings > 0) Text(
                "Exported with $warnings acknowledged connection problem(s); P8B will report them.",
                color = MaterialTheme.colorScheme.error
            )

            OutlinedTextField(
                value = state.entityName,
                onValueChange = onNameChange,
                label = { Text("Entity name") },
                singleLine = true,
                enabled = !state.writing,
                isError = state.nameError != null,
                supportingText = {
                    Text(state.nameError ?: "Used as the VHDL entity name.")
                },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrect = false,
                    imeAction = ImeAction.Done
                ),
                modifier = Modifier.fillMaxWidth()
            )

            state.writeError?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onBack,
                    enabled = !state.writing,
                    modifier = Modifier.weight(1f)
                ) { Text("Back") }
                Button(
                    onClick = { onConfirm(state.entityName) },
                    enabled = state.nameError == null && !state.writing,
                    modifier = Modifier.weight(1f)
                ) {
                    if (state.writing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Confirm")
                }
            }
        }
    }
}

/**
 * Result screen (SRS P8J-IF-02, P8J-FR-02, P8A-FR-09, P8J-FR-04): the circuit's IR file is saved and has been handed to
 * P8B. Shows P8B's outcome: the faults (rule, element, plain explanation and next action) with a retake action, or the
 * VHDL with the notice that the app has not verified it with GHDL and a Save copy action; or a processing failure.
 */
@Composable
fun ExportedScreen(
    state: CaptureState.Exported,
    vhdl: VhdlStep?,
    onSaveCopy: () -> Unit,
    onSaveVhdl: () -> Unit,
    onDone: () -> Unit,
    /** Runs P8B again on the same saved circuit file after a processing failure (SRS P8B-AVL-02). */
    onRetry: () -> Unit = {},
    onSaveTiming: (() -> Unit)? = null
) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Circuit approved", style = MaterialTheme.typography.headlineSmall)
            Text("Entity: ${state.entityName}")
            Text("Gates: ${state.nodeCount}   Connections: ${state.edgeCount}")
            if (state.warningCount > 0) Text(
                "Includes ${state.warningCount} acknowledged connection problem(s).",
                color = MaterialTheme.colorScheme.error
            )
            Text("Circuit file (private to this app):", style = MaterialTheme.typography.labelLarge)
            Text(state.filePath, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onSaveCopy, modifier = Modifier.fillMaxWidth()) { Text("Save JSON copy…") }

            when (vhdl) {
                null -> Unit
                VhdlStep.Running -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Checking the circuit and generating VHDL…")
                }
                is VhdlStep.Done -> when (val o = vhdl.outcome) {
                    is CompileOutcome.Generated -> {
                        Text("VHDL generated", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "This VHDL has not been verified with GHDL on this device. Check it on a computer with GHDL.",
                            color = MaterialTheme.colorScheme.error
                        )
                        o.warnings.forEach { DiagnosticCard(it) }
                        Text("Saved in the app as ${o.file.name}", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = onSaveVhdl, modifier = Modifier.fillMaxWidth()) { Text("Save .vhd copy…") }
                        Text(
                            o.vhdlText,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        )
                    }
                    is CompileOutcome.Rejected -> {
                        Text("Circuit not accepted: no VHDL was generated", style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error)
                        o.diagnostics.forEach { DiagnosticCard(it) }
                    }
                    is CompileOutcome.Error -> {
                        Text("VHDL could not be generated", style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error)
                        Text(o.message, style = MaterialTheme.typography.bodySmall)
                        Text("The circuit file is saved and unchanged, so you can run the check again on it. If it keeps happening, restart the app or retake the photo.")
                        Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Try again with the same circuit file") }
                    }
                }
            }

            if (onSaveTiming != null) {
                OutlinedButton(onClick = onSaveTiming, modifier = Modifier.fillMaxWidth()) {
                    Text("Save timing report")
                }
            }

            val retake = (vhdl as? VhdlStep.Done)?.let { it.outcome !is CompileOutcome.Generated } == true
            OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                Text(if (retake) "Retake photo" else "Done")
            }
        }
    }
}

/** One P8B finding: rule and element (P8B-UR-01), what it means and what to do (P8J-FR-02). */
@Composable
private fun DiagnosticCard(d: CompileDiagnostic) {
    val e = explain(d)
    val colour = if (d.severity == CompileSeverity.WARNING) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("${if (d.severity == CompileSeverity.WARNING) "Warning" else "Error"} ${d.ruleId}" + (d.elementId?.let { " · $it" } ?: ""),
            style = MaterialTheme.typography.labelLarge, color = colour)
        Text(e.problem)
        Text("What to do: ${e.nextAction}", style = MaterialTheme.typography.bodySmall)
        Text(d.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
