package com.arucogate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arucogate.compile.CompileOutcome
import com.arucogate.compile.CompileStage
import com.arucogate.compile.VhdlCompiler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

/**
 * Writes the Circuit Graph IR for exactly the graph the user reviewed. Returns the path written.
 */
fun interface IrExporter {
    fun export(graph: CircuitGraph, entityName: String): String
}

/** P8B's work on the circuit just saved (SRS P8A-FR-09, P8J-FR-01): running, then one of the three outcomes. */
sealed interface VhdlStep {
    object Running : VhdlStep
    data class Done(val outcome: CompileOutcome) : VhdlStep
}

/**
 * [compiler] is the P8B core behind the app's gateway. After Confirm the saved IR file is read back ([readIr]) and that
 * text, the file itself, is what P8B receives (SDD DD-1: the file is the only link between P8A and P8B). With no
 * compiler (unit tests of the capture flow) nothing is handed over.
 */
class MainViewModel(
    private val detector: CircuitDetector,
    private val exporter: IrExporter,
    private val work: CoroutineDispatcher = Dispatchers.Default,
    private val now: () -> Date = { Date() },
    private val compiler: VhdlCompiler? = null,
    private val readIr: (String) -> String = { File(it).readText(Charsets.UTF_8) }
) : ViewModel() {

    private val _state = MutableStateFlow<CaptureState>(CaptureState.Previewing)
    val state: StateFlow<CaptureState> = _state.asStateFlow()

    private val _vhdl = MutableStateFlow<VhdlStep?>(null)
    /** Null until a circuit is saved; then [VhdlStep.Running] and [VhdlStep.Done] for that circuit. */
    val vhdl: StateFlow<VhdlStep?> = _vhdl.asStateFlow()

    private val _captureNotice = MutableStateFlow<DetectionProblem?>(null)
    /** What went wrong with the last capture and what to do (SRS P8A-UR-05); null when there is nothing to show. Cleared by the next shutter press or [dismissCaptureNotice]. */
    val captureNotice: StateFlow<DetectionProblem?> = _captureNotice.asStateFlow()

    private var detectJob: Job? = null
    private var compileJob: Job? = null
    private var captureTiming: DebugCaptureTiming? = null
    private var approvedAtNs: Long? = null
    private var resultAttempt = 0
    internal var debugResultTiming: DebugTimingReport? = null
        private set

    /** Shutter pressed. Returns true if the caller should start a still capture. */
    fun onShutter(): Boolean {
        if (_state.value != CaptureState.Previewing) return false
        captureTiming = null
        approvedAtNs = null
        resultAttempt = 0
        debugResultTiming = null
        _captureNotice.value = null
        _state.value = CaptureState.Capturing
        return true
    }

    /** The still capture failed: back to the preview, with a message that says what failed and what to do (P8A-UR-05). */
    fun onCaptureError(failure: CaptureFailure = CaptureFailure.NOT_TAKEN) {
        if (_state.value == CaptureState.Capturing) {
            _captureNotice.value = captureFailureProblem(failure)
            _state.value = CaptureState.Previewing
        }
    }

    fun dismissCaptureNotice() {
        _captureNotice.value = null
    }

    fun onPhotoCaptured(photo: Photo) = onPhotoCaptured(photo, null)

    internal fun onPhotoCaptured(photo: Photo, timing: DebugCaptureTiming?) {
        // Ignore a late photo if the user already backed out of the capture.
        if (_state.value != CaptureState.Capturing) return
        captureTiming = timing
        _state.value = CaptureState.Detecting(photo)
        detectJob = viewModelScope.launch {
            val result: Detection? = try {
                withContext(work) { detector.detect(photo) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val current = _state.value
            if (current !is CaptureState.Detecting || current.photo !== photo) return@launch
            val review = when {
                result == null -> CaptureState.DetectionFailed(
                    photo, null,
                    DetectionProblem(
                        "The photo couldn't be analysed.",
                        "Retake the photo, holding the phone steady."
                    )
                )
                result.problem != null -> CaptureState.DetectionFailed(photo, result, result.problem)
                else -> CaptureState.Reviewing(photo, result)
            }
            if (timing != null) {
                timing.stages.record("capture_to_review", System.nanoTime() - timing.shutterNs)
            }
            _state.value = review
        }
    }

    /** Retake: discard the photo and the detection result. Nothing is written. */
    fun reject() {
        when (_state.value) {
            CaptureState.Capturing,
            is CaptureState.Detecting,
            is CaptureState.Reviewing,
            is CaptureState.DetectionFailed -> {
                detectJob?.cancel()
                detectJob = null
                _state.value = CaptureState.Previewing
            }
            else -> Unit
        }
    }

    /** The user ticked or unticked "export with these warnings" on the review screen. */
    fun setWarningsAcknowledged(value: Boolean) {
        val s = _state.value as? CaptureState.Reviewing ?: return
        _state.value = s.copy(warningsAcknowledged = value)
    }

    /**
     * Approve the reviewed circuit. If the graph has warnings (missing or conflicting
     * connections) the user must have acknowledged them first; nothing is ever approved silently.
     */
    fun approve() {
        val s = _state.value as? CaptureState.Reviewing ?: return
        if (s.detection.graph.warnings.isNotEmpty() && !s.warningsAcknowledged) return
        approvedAtNs = captureTiming?.let { System.nanoTime() }
        val name = EntityName.default(now())
        _state.value = CaptureState.Exporting(s.photo, s.detection, name, EntityName.validate(name))
    }

    fun onNameChange(name: String) {
        val s = _state.value as? CaptureState.Exporting ?: return
        if (s.writing) return
        _state.value = s.copy(entityName = name, nameError = EntityName.validate(name), writeError = null)
    }

    /** System Back. */
    fun back() {
        when (val s = _state.value) {
            is CaptureState.Exporting ->
                if (!s.writing) {
                    approvedAtNs = null
                    _state.value = CaptureState.Reviewing(s.photo, s.detection, warningsAcknowledged = true)
                }
            is CaptureState.Exported -> done()
            else -> reject()
        }
    }

    /** Writes the IR file. This is the only place the exporter is called. */
    fun confirm(name: String) {
        val s = _state.value as? CaptureState.Exporting ?: return
        if (s.writing) return
        val error = EntityName.validate(name)
        if (error != null) {
            _state.value = s.copy(entityName = name, nameError = error)
            return
        }
        val confirmedAtNs = captureTiming?.let { System.nanoTime() }
        val timings = confirmedAtNs?.let { DebugStageTimes() }
        val writing = s.copy(entityName = name, nameError = null, writing = true, writeError = null)
        _state.value = writing
        viewModelScope.launch {
            val next = try {
                val graph = s.detection.graph
                val path = withContext(work) {
                    timings.measure("ir_serialize_and_save") { exporter.export(graph, name) }
                }
                CaptureState.Exported(path, name, s.detection.nodeCount, s.detection.edgeCount, graph.warnings.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                writing.copy(
                    writing = false,
                    writeError = saveFailureMessage(e.message ?: e.javaClass.simpleName)
                )
            }
            _state.value = next
            if (next is CaptureState.Exported) handOver(next, timings, confirmedAtNs, approvedAtNs)
        }
    }

    /**
     * Passes the saved IR file to P8B in the background, so the screen keeps redrawing and Done stays usable (PR-04).
     * P8B validates it and, only for a valid circuit, generates and saves VHDL (P8J-FR-01).
     */
    private fun handOver(
        exported: CaptureState.Exported,
        timings: DebugStageTimes?,
        startedAtNs: Long?,
        approvalNs: Long? = null,
        retry: Boolean = false
    ) {
        val p8b = compiler ?: return
        compileJob?.cancel()
        debugResultTiming = null
        val capture = captureTiming?.snapshot()
        val attempt = if (capture != null) ++resultAttempt else 0
        _vhdl.value = VhdlStep.Running
        compileJob = viewModelScope.launch {
            val outcome = try {
                withContext(work) {
                    val json = timings.measure("ir_read_back") { readIr(exported.filePath) }
                    if (timings == null) p8b.compile(json)
                    else p8b.compile(json) { stage, nanos ->
                        val name = when (stage) {
                            CompileStage.PARSE_AND_VALIDATE -> "p8b_parse_and_validate"
                            CompileStage.GENERATE_AND_SAVE -> "vhdl_generate_and_save"
                        }
                        timings.record(name, nanos)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CompileOutcome.Error("Couldn't read the saved circuit file: ${e.message ?: e.javaClass.simpleName}")
            }
            if (_state.value !== exported) return@launch
            if (capture != null && timings != null && startedAtNs != null) {
                val resultAt = System.nanoTime()
                timings.record(if (retry) "retry_to_result" else "confirm_to_result", resultAt - startedAtNs)
                approvalNs?.let { timings.record("approval_to_result", resultAt - it) }
                debugResultTiming = capture.copy(
                    resultAttempt = attempt,
                    entityName = exported.entityName,
                    outcome = when (outcome) {
                        is CompileOutcome.Generated -> "generated"
                        is CompileOutcome.Rejected -> "rejected"
                        is CompileOutcome.Error -> "error"
                    },
                    resultStages = timings.snapshot()
                )
            }
            _vhdl.value = VhdlStep.Done(outcome)
        }
    }

    /**
     * Runs P8B again on the SAME saved IR file after a processing failure (SRS P8B-AVL-02: a failed processing run shall be
     * retryable using unchanged source IR, without corrupting or deleting previously saved artefacts). The file is read back from
     * where it was saved; nothing is exported or rewritten, so the IR is exactly what it was. Only a processing failure
     * ([CompileOutcome.Error]) can be retried: a rejection (the circuit broke a rule) gives the same answer every time and needs
     * a new photo, and a run that is still working or has succeeded has nothing to retry. P8B never overwrites its earlier
     * VHDL files (numbered names, P8B-FR-04).
     */
    fun retryCompile() {
        val exported = _state.value as? CaptureState.Exported ?: return
        val step = _vhdl.value as? VhdlStep.Done ?: return
        if (step.outcome !is CompileOutcome.Error) return
        val startedAtNs = captureTiming?.let { System.nanoTime() }
        handOver(exported, startedAtNs?.let { DebugStageTimes() }, startedAtNs, retry = true)
    }

    /** Leaves the result screen for a new photo. Anything P8B is still doing for the old circuit is dropped. */
    fun done() {
        if (_state.value is CaptureState.Exported) {
            compileJob?.cancel()
            compileJob = null
            _vhdl.value = null
            debugResultTiming = null
            captureTiming = null
            _state.value = CaptureState.Previewing
        }
    }
}
