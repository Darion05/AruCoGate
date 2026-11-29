package com.arucogate

import com.arucogate.compile.CompileDiagnostic
import com.arucogate.compile.CompileOutcome
import com.arucogate.compile.CompileSeverity
import com.arucogate.compile.CompileStage
import com.arucogate.compile.VhdlCompiler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private class FakePhoto(override val width: Int = 400, override val height: Int = 300) : Photo

    private class CountingExporter : IrExporter {
        val calls = mutableListOf<String>()
        val graphs = mutableListOf<CircuitGraph>()
        override fun export(graph: CircuitGraph, entityName: String): String {
            calls += entityName
            graphs += graph
            return "/fake/$entityName.json"
        }
    }

    private val dispatcher = StandardTestDispatcher()
    private val exporter = CountingExporter()

    // One fully wired AND gate: no warnings (1 node, 3 ports, 3 edges).
    private val andBlock = Block(Gate.AND.markerId, 500f, 500f)
    private val okFrame = frame(listOf(andBlock), fullyWired(andBlock))
    private val okDetection = Detection(okFrame, extractCircuit(okFrame))

    // Same gate with input B unwired: one warning, exportable after acknowledgement.
    private val warnFrame = frame(listOf(andBlock), inputWire(andBlock, 0) + outputWire(andBlock))
    private val warnDetection = Detection(warnFrame, extractCircuit(warnFrame))
    private val badDetection = Detection(
        FrameMarkers(emptyList(), 400, 300),
        problem = DetectionProblem("No gate blocks were found in the photo.", "Retake.")
    )

    // 3 Nov 2026 14:05 -> default name circuit_20261103_1405
    private val fixedNow = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 3, 14, 5, 0) }.time

    private fun vm(detection: Detection = okDetection) = MainViewModel(
        detector = { detection },
        exporter = exporter,
        work = dispatcher,
        now = { fixedNow }
    )

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun MainViewModel.captureAndDetect(scope: kotlinx.coroutines.test.TestScope) {
        assertTrue(onShutter())
        assertEquals(CaptureState.Capturing, state.value)
        onPhotoCaptured(FakePhoto())
        assertTrue(state.value is CaptureState.Detecting)
        scope.advanceUntilIdle()
    }

    @Test
    fun reject_returnsToPreviewing_andNeverExports() = runTest(dispatcher) {
        val vm = vm()
        vm.captureAndDetect(this)
        assertTrue(vm.state.value is CaptureState.Reviewing)

        vm.reject()
        advanceUntilIdle()

        assertEquals(CaptureState.Previewing, vm.state.value)
        assertEquals(0, exporter.calls.size)
    }

    @Test
    fun approveThenConfirm_exportsExactlyOnce() = runTest(dispatcher) {
        val vm = vm()
        vm.captureAndDetect(this)

        vm.approve()
        val exporting = vm.state.value as CaptureState.Exporting
        assertEquals("circuit_20261103_1405", exporting.entityName)
        assertEquals(null, exporting.nameError)
        assertEquals(0, exporter.calls.size)          // nothing written before Confirm

        vm.confirm("my_circuit")
        vm.confirm("my_circuit")                      // double tap while writing is ignored
        advanceUntilIdle()

        assertEquals(listOf("my_circuit"), exporter.calls)
        val done = vm.state.value as CaptureState.Exported
        assertEquals("/fake/my_circuit.json", done.filePath)
        assertEquals(1, done.nodeCount)
        assertEquals(3, done.edgeCount)
    }

    @Test
    fun confirm_withInvalidOrReservedName_doesNotExport() = runTest(dispatcher) {
        val vm = vm()
        vm.captureAndDetect(this)
        vm.approve()

        vm.confirm("1bad")
        vm.confirm("signal")
        vm.confirm("a__b")
        advanceUntilIdle()

        assertEquals(0, exporter.calls.size)
        val s = vm.state.value as CaptureState.Exporting
        assertTrue(s.nameError != null)
    }

    @Test
    fun backFromExporting_returnsToReviewing_thenBackAgainToPreviewing() = runTest(dispatcher) {
        val vm = vm()
        vm.captureAndDetect(this)
        vm.approve()

        vm.back()
        assertTrue(vm.state.value is CaptureState.Reviewing)
        vm.back()
        assertEquals(CaptureState.Previewing, vm.state.value)
        assertEquals(0, exporter.calls.size)
    }

    @Test
    fun failedDetection_offersOnlyRetake() = runTest(dispatcher) {
        val vm = vm(badDetection)
        vm.captureAndDetect(this)
        assertTrue(vm.state.value is CaptureState.DetectionFailed)

        vm.approve()                                  // no-op
        assertTrue(vm.state.value is CaptureState.DetectionFailed)

        vm.reject()
        assertEquals(CaptureState.Previewing, vm.state.value)
        assertEquals(0, exporter.calls.size)
    }

    @Test
    fun detectorCrash_becomesFailure() = runTest(dispatcher) {
        val vm = MainViewModel(
            detector = { error("boom") }, exporter = exporter, work = dispatcher, now = { fixedNow }
        )
        vm.captureAndDetect(this)
        assertTrue(vm.state.value is CaptureState.DetectionFailed)
    }

    @Test
    fun shutterIsIgnoredUnlessPreviewing() = runTest(dispatcher) {
        val vm = vm()
        assertTrue(vm.onShutter())
        assertEquals(false, vm.onShutter())           // capture already in progress
        vm.onCaptureError()
        assertEquals(CaptureState.Previewing, vm.state.value)
    }

    @Test
    fun warnings_blockApprovalUntilAcknowledged_thenExportTheReviewedGraph() = runTest(dispatcher) {
        val vm = vm(warnDetection)
        vm.captureAndDetect(this)
        val reviewing = vm.state.value as CaptureState.Reviewing
        assertEquals(1, reviewing.detection.graph.warnings.size)

        vm.approve()                                  // not acknowledged: ignored
        assertTrue(vm.state.value is CaptureState.Reviewing)

        vm.setWarningsAcknowledged(true)
        vm.approve()
        assertTrue(vm.state.value is CaptureState.Exporting)

        vm.confirm("half_wired")
        advanceUntilIdle()
        assertEquals(listOf("half_wired"), exporter.calls)
        assertTrue("exporter must receive the graph the user reviewed",
            exporter.graphs.single() === reviewing.detection.graph)
        assertEquals(1, (vm.state.value as CaptureState.Exported).warningCount)
    }

    @Test
    fun backFromExport_keepsAcknowledgement() = runTest(dispatcher) {
        val vm = vm(warnDetection)
        vm.captureAndDetect(this)
        vm.setWarningsAcknowledged(true)
        vm.approve()
        vm.back()
        assertTrue((vm.state.value as CaptureState.Reviewing).warningsAcknowledged)
    }

    @Test
    fun cleanCircuit_needsNoAcknowledgement() = runTest(dispatcher) {
        val vm = vm()
        vm.captureAndDetect(this)
        vm.approve()
        assertTrue(vm.state.value is CaptureState.Exporting)
        assertEquals(3, (vm.state.value as CaptureState.Exporting).detection.portCount)
    }

    // ---- hand-over to P8B after Confirm (SRS P8A-FR-09, P8J-FR-01, PR-04) ----

    private class RecordingCompiler(private val outcome: CompileOutcome) : VhdlCompiler {
        val received = mutableListOf<String>()
        override fun compile(irJson: String): CompileOutcome { received += irJson; return outcome }
    }

    private fun vmWith(compiler: VhdlCompiler, readIr: (String) -> String) = MainViewModel(
        detector = { okDetection }, exporter = exporter, work = dispatcher, now = { fixedNow },
        compiler = compiler, readIr = readIr
    )

    @Test
    fun confirm_handsTheSavedIrFileToP8b_andShowsItsOutcome() = runTest(dispatcher) {
        val generated = CompileOutcome.Generated("entity my_circuit is", java.io.File("/fake/my_circuit.vhd"))
        val p8b = RecordingCompiler(generated)
        val vm = vmWith(p8b) { path -> "IR text of $path" }
        vm.captureAndDetect(this)
        vm.approve()
        assertEquals(null, vm.vhdl.value)                       // nothing handed over before Confirm

        vm.confirm("my_circuit")
        advanceUntilIdle()

        assertEquals(listOf("IR text of /fake/my_circuit.json"), p8b.received)   // the saved file, exactly once
        assertEquals(VhdlStep.Done(generated), vm.vhdl.value)
        assertEquals(null, vm.debugResultTiming)
        assertTrue(vm.state.value is CaptureState.Exported)
    }

    @Test
    fun rejectedCircuit_isShownAsRejected_andDoneReturnsToThePreviewCleared() = runTest(dispatcher) {
        val rejected = CompileOutcome.Rejected(listOf(CompileDiagnostic(CompileSeverity.ERROR, "VR-04", "node_1", "floating")))
        val vm = vmWith(RecordingCompiler(rejected)) { "{}" }
        vm.captureAndDetect(this)
        vm.approve()
        vm.confirm("my_circuit")
        advanceUntilIdle()
        assertEquals(VhdlStep.Done(rejected), vm.vhdl.value)

        vm.done()

        assertEquals(CaptureState.Previewing, vm.state.value)
        assertEquals(null, vm.vhdl.value)
    }

    @Test
    fun unreadableSavedFile_isAProcessingFailure_notACrash() = runTest(dispatcher) {
        val p8b = RecordingCompiler(CompileOutcome.Generated("", java.io.File("x")))
        val vm = vmWith(p8b) { throw java.io.IOException("gone") }
        vm.captureAndDetect(this)
        vm.approve()
        vm.confirm("my_circuit")
        advanceUntilIdle()

        val step = vm.vhdl.value as VhdlStep.Done
        assertTrue(step.outcome is CompileOutcome.Error)
        assertTrue((step.outcome as CompileOutcome.Error).message.contains("gone"))
        assertEquals(emptyList<String>(), p8b.received)
    }

    @Test
    fun debugTimingLinksReviewAndResultAndKeepsRetrySeparate() = runTest(dispatcher) {
        var calls = 0
        val compiler = object : VhdlCompiler {
            override fun compile(irJson: String): CompileOutcome = error("Expected a stage observer")

            override fun compile(irJson: String, onStageTimed: (CompileStage, Long) -> Unit): CompileOutcome {
                onStageTimed(CompileStage.PARSE_AND_VALIDATE, 123L)
                if (++calls == 1) return CompileOutcome.Error("Write failed")
                onStageTimed(CompileStage.GENERATE_AND_SAVE, 456L)
                return generated
            }
        }
        val vm = vmWith(compiler) { "saved IR" }
        val timing = DebugCaptureTiming().apply { shutterNs = System.nanoTime() }
        assertTrue(vm.onShutter())
        vm.onPhotoCaptured(FakePhoto(), timing)
        advanceUntilIdle()

        val review = timing.snapshot()
        assertTrue("capture_to_review" in review.captureStages)
        assertEquals(null, vm.debugResultTiming)
        vm.approve()
        vm.confirm("c01")
        advanceUntilIdle()

        val first = checkNotNull(vm.debugResultTiming)
        assertEquals(review.captureId, first.captureId)
        assertEquals(review.captureStages, first.captureStages)
        assertEquals(1, first.resultAttempt)
        assertEquals("c01", first.entityName)
        assertEquals("error", first.outcome)
        assertEquals(123L, first.resultStages["p8b_parse_and_validate"])
        assertEquals(null, first.resultStages["vhdl_generate_and_save"])
        val confirm = first.resultStages.getValue("confirm_to_result")
        assertTrue(confirm >= first.resultStages.getValue("ir_serialize_and_save"))
        assertTrue(first.resultStages.getValue("approval_to_result") >= confirm)

        vm.retryCompile()
        advanceUntilIdle()

        val retry = checkNotNull(vm.debugResultTiming)
        assertEquals(review.captureId, retry.captureId)
        assertEquals(2, retry.resultAttempt)
        assertEquals("generated", retry.outcome)
        assertEquals(456L, retry.resultStages["vhdl_generate_and_save"])
        assertTrue("retry_to_result" in retry.resultStages)
        assertEquals(null, retry.resultStages["approval_to_result"])
        assertEquals(null, retry.resultStages["ir_serialize_and_save"])

        vm.done()
        assertEquals(null, vm.debugResultTiming)
    }

    // ---- SRS compliance review of main at 35e11b6: P8A-UR-05 ----

    @Test
    fun captureError_returnsToPreviewing_andSaysWhatFailedAndWhatToDo() = runTest(dispatcher) {
        val vm = vm()
        assertTrue(vm.onShutter())
        vm.onCaptureError(CaptureFailure.NOT_TAKEN)
        assertEquals(CaptureState.Previewing, vm.state.value)
        val n = vm.captureNotice.value
        assertTrue("a notice must be shown, not a silent return", n != null)
        assertEquals(captureFailureProblem(CaptureFailure.NOT_TAKEN), n)
    }

    @Test
    fun theNoticeStays_untilDismissedOrTheShutterIsPressedAgain() = runTest(dispatcher) {
        val vm = vm()
        vm.onShutter(); vm.onCaptureError(CaptureFailure.NOT_READABLE)
        assertEquals(captureFailureProblem(CaptureFailure.NOT_READABLE), vm.captureNotice.value)
        vm.dismissCaptureNotice()
        assertEquals(null, vm.captureNotice.value)

        vm.onShutter(); vm.onCaptureError()
        assertTrue(vm.captureNotice.value != null)
        assertTrue(vm.onShutter())
        assertEquals("pressing the shutter again clears the old message", null, vm.captureNotice.value)
    }

    @Test
    fun aCaptureErrorThatArrivesAfterTheUserBackedOut_showsNothing() = runTest(dispatcher) {
        val vm = vm()
        vm.onShutter(); vm.reject()
        vm.onCaptureError()
        assertEquals(null, vm.captureNotice.value)
        assertEquals(CaptureState.Previewing, vm.state.value)
    }

    @Test
    fun aFailedSave_explainsWhatToDo_andDoesNotStartTheHandover() = runTest(dispatcher) {
        val failing = MainViewModel(detector = { okDetection }, exporter = { _, _ -> throw java.io.IOException("No space left on device") },
            work = dispatcher, now = { fixedNow })
        failing.captureAndDetect(this)
        failing.approve()
        failing.confirm("circuit_ok")
        advanceUntilIdle()
        val s = failing.state.value as CaptureState.Exporting
        val msg = s.writeError.orEmpty()
        assertTrue(msg, msg.contains("could not be saved") && msg.contains("No space left on device") && msg.contains("press Confirm again"))
        assertEquals(null, failing.vhdl.value)
    }

    // ---- retry of a processing failure on the unchanged IR (SRS P8B-AVL-02) ----

    /** Gives the outcomes in order, then repeats the last one. */
    private class SequenceCompiler(private vararg val outcomes: CompileOutcome) : VhdlCompiler {
        val received = mutableListOf<String>()
        override fun compile(irJson: String): CompileOutcome { received += irJson; return outcomes[minOf(received.size, outcomes.size) - 1] }
    }

    private val generated = CompileOutcome.Generated("entity my_circuit is", java.io.File("/fake/my_circuit.vhd"))

    @Test
    fun retryAfterAProcessingFailure_runsP8bAgainOnTheSameSavedFile_withoutExportingAgain() = runTest(dispatcher) {
        val p8b = SequenceCompiler(CompileOutcome.Error("disk busy"), generated)
        val reads = mutableListOf<String>()
        val vm = vmWith(p8b) { path -> reads += path; "IR text of $path" }
        vm.captureAndDetect(this); vm.approve(); vm.confirm("my_circuit"); advanceUntilIdle()
        assertTrue((vm.vhdl.value as VhdlStep.Done).outcome is CompileOutcome.Error)

        vm.retryCompile()
        assertEquals(VhdlStep.Running, vm.vhdl.value)
        advanceUntilIdle()

        assertEquals(VhdlStep.Done(generated), vm.vhdl.value)
        assertEquals("P8B got the identical IR text both times", listOf("IR text of /fake/my_circuit.json", "IR text of /fake/my_circuit.json"), p8b.received)
        assertEquals("the same saved file was read both times", listOf("/fake/my_circuit.json", "/fake/my_circuit.json"), reads)
        assertEquals("the IR was written once, not again", listOf("my_circuit"), exporter.calls)
    }

    @Test
    fun aRetryThatFailsAgain_stillShowsTheFailure_andCanBeRetriedAgain() = runTest(dispatcher) {
        val p8b = SequenceCompiler(CompileOutcome.Error("one"), CompileOutcome.Error("two"), generated)
        val vm = vmWith(p8b) { "IR" }
        vm.captureAndDetect(this); vm.approve(); vm.confirm("my_circuit"); advanceUntilIdle()
        vm.retryCompile(); advanceUntilIdle()
        assertEquals("two", ((vm.vhdl.value as VhdlStep.Done).outcome as CompileOutcome.Error).message)
        vm.retryCompile(); advanceUntilIdle()
        assertEquals(VhdlStep.Done(generated), vm.vhdl.value)
        assertEquals(3, p8b.received.size)
    }

    @Test
    fun retryIsIgnored_forARejection_forAGeneratedResult_andWhileTheFirstRunIsStillWorking() = runTest(dispatcher) {
        val rejected = CompileOutcome.Rejected(listOf(CompileDiagnostic(CompileSeverity.ERROR, "VR-04", "node_1", "floating")))
        for (outcome in listOf(rejected, generated)) {
            val p8b = SequenceCompiler(outcome)
            val vm = vmWith(p8b) { "IR" }
            vm.captureAndDetect(this); vm.approve(); vm.confirm("my_circuit"); advanceUntilIdle()
            vm.retryCompile(); advanceUntilIdle()
            assertEquals("a $outcome result is not retried", 1, p8b.received.size)
        }
        val p8b = SequenceCompiler(CompileOutcome.Error("x"))
        val vm = vmWith(p8b) { "IR" }
        vm.captureAndDetect(this); vm.approve(); vm.confirm("my_circuit")
        vm.retryCompile()   // the first run has not finished: nothing to retry yet
        advanceUntilIdle()
        assertEquals(1, p8b.received.size)
    }

    @Test
    fun retryDoesNothingBeforeACircuitIsSaved() = runTest(dispatcher) {
        val p8b = SequenceCompiler(CompileOutcome.Error("x"))
        val vm = vmWith(p8b) { "IR" }
        vm.retryCompile(); advanceUntilIdle()
        assertEquals(emptyList<String>(), p8b.received)
        assertEquals(null, vm.vhdl.value)
    }
}
