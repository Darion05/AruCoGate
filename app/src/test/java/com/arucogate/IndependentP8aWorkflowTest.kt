package com.arucogate

import java.io.File
import java.util.Calendar
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P8A on its own: the photograph-to-IR responsibilities with NO P8B (SRS P8J-FR-03, ECO-StR6.1 / ECO-AC6.1, TC-P8A-06).
 *
 * The view model is built with `compiler = null`, the existing injection seam (MainViewModel.kt), so nothing is handed to
 * P8B. The test drives the real flow the user sees: shutter -> still -> detection -> review -> approve -> Confirm, and
 * the IR file is really written (the app's own `toIrJson`, to a temporary folder) and then read back as text.
 *
 * What this proves: the capture/review/approve/save workflow, the saved file's conformance to Circuit Graph IR v1
 * (assertIrV1) and its content (gate types, pins, connectivity written out below, not taken from toIrJson) all work with
 * no compile step. What it does NOT prove: recognition of pixels (the detector here is a fake that returns a Detection
 * built from marker geometry, as in MainViewModelTest; pixels -> graph -> IR is checked by tools/recognition-eval and
 * on a phone by the instrumented test P8aIndependentWorkflowTest), and nothing here touches CameraX, rotation or the UI.
 *
 * The class has no import of P8B and no compile step is ever created. The app module still has p8b-core on its class
 * path, so "P8B not invoked" is shown by the seam (`compiler = null`), by `vhdl` staying null, and by no .vhd file existing.
 *
 * Run just this class: ./gradlew :app:testDebugUnitTest --tests "com.arucogate.IndependentP8aWorkflowTest"
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IndependentP8aWorkflowTest {

    @get:Rule val storage = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()

    private class FakePhoto(override val width: Int = 400, override val height: Int = 300) : Photo

    /** The same serialisation as the app's exporter (MainActivity.mainViewModelFactory), writing to a temporary folder. */
    private fun fileExporter(dir: File) = IrExporter { graph, entityName ->
        val file = File(dir, "$entityName.json")
        file.writeText(toIrJson(graph, entityName), Charsets.UTF_8)
        file.absolutePath
    }

    private val fixedNow = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 28, 9, 30, 0) }.time

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(detection: Detection, irDir: File) = MainViewModel(
        detector = { detection },
        exporter = fileExporter(irDir),
        work = dispatcher,
        now = { fixedNow },
        compiler = null            // the seam: P8A without P8B
    )

    private fun MainViewModel.photographAndReview(scope: kotlinx.coroutines.test.TestScope) {
        assertTrue(onShutter())
        onPhotoCaptured(FakePhoto())
        scope.advanceUntilIdle()
    }

    @Test
    fun andIntoNot_isRecognised_approved_andSavedAsValidIr_withoutP8b() = runTest(dispatcher) {
        val and = Block(Gate.AND.markerId, 500f, 500f)
        val not = Block(Gate.NOT.markerId, 500f + 5 * SIDE, 500f)
        val shot = frame(listOf(and, not), inputWire(and, 0) + inputWire(and, 1) + link(and, not, 0) + outputWire(not))
        val irDir = storage.newFolder("ir")
        val vm = viewModel(Detection(shot, extractCircuit(shot)), irDir)

        // Recognition completed and the circuit can be reviewed.
        vm.photographAndReview(this)
        val reviewing = vm.state.value as CaptureState.Reviewing
        assertNull(reviewing.detection.problem)
        assertEquals(listOf("AND", "NOT"), reviewing.detection.graph.nodes.map { it.gate.name })

        // Approved, then Confirm writes the IR. Nothing is handed to P8B.
        vm.approve()
        assertTrue(vm.state.value is CaptureState.Exporting)
        vm.confirm("and_then_not")
        advanceUntilIdle()
        val exported = vm.state.value as CaptureState.Exported

        // The IR file exists and conforms to Circuit Graph IR v1.
        val saved = File(exported.filePath)
        assertTrue("IR file was not written: ${saved.path}", saved.isFile)
        val root = assertIrV1(saved.readText(Charsets.UTF_8))

        // Its content is the reference circuit, written out here independently of toIrJson.
        assertEquals(listOf("in_a:IN", "in_b:IN", "out_z:OUT"), portStrings(root))
        assertEquals(
            listOf(
                "PORT:in_a.out->node_1.A@in_a",
                "PORT:in_b.out->node_1.B@in_b",
                "node_1.Z->node_2.A@sig_1",
                "node_2.Z->PORT:out_z.in@out_z"
            ),
            edgeStrings(root)
        )
        assertEquals(listOf("AND", "NOT"), (root["nodes"] as List<*>).map { (it as Map<*, *>)["type"] })

        // No P8B work: no outcome state, and no VHDL anywhere in the storage.
        assertNull(vm.vhdl.value)
        val vhd = storage.root.walkTopDown().filter { it.isFile && it.extension.equals("vhd", ignoreCase = true) }.toList()
        assertTrue("VHDL file(s) exist: $vhd", vhd.isEmpty())
        assertEquals(listOf("and_then_not.json"), irDir.listFiles()!!.map { it.name })
    }

    @Test
    fun aRejectedPhotograph_savesNothing_andStillTouchesNoP8b() = runTest(dispatcher) {
        val irDir = storage.newFolder("ir")
        val noGates = Detection(
            FrameMarkers(emptyList(), 400, 300),
            problem = DetectionProblem("No gate blocks were found in the photo.", "Retake.")
        )
        val vm = viewModel(noGates, irDir)
        vm.photographAndReview(this)
        assertTrue(vm.state.value is CaptureState.DetectionFailed)   // the user is asked to retake; nothing can be approved
        assertEquals(0, irDir.listFiles()!!.size)
        assertNull(vm.vhdl.value)
    }
}
