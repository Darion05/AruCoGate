package com.arucogate

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader

/**
 * P8A on its own, on the phone: reference photograph -> real detector -> review -> approve -> Confirm -> the IR file saved in
 * the app's private storage, with NO P8B (SRS P8J-FR-03, ECO-StR6.1 / ECO-AC6.1, TC-P8A-06).
 *
 * What runs for real: OpenCV on the device, the app's own StillDetector (CircuitScanner -> wires -> extractCircuit ->
 * checkDetection/graphProblem), the real MainViewModel flow, `toIrJson`, and `saveGateJson` into filesDir/ir.
 * What it does NOT cover: CameraX capture, camera rotation, the screens and touch input (the still is a PNG test asset, and
 * the view model is driven by calls, not by taps), and the factory's wiring (`mainViewModelFactory`): the exporter below is
 * the same two calls, copied. So this is a device-level test of the photograph-to-IR responsibilities from a still image,
 * not a camera-to-storage test of the whole app.
 *
 * P8B: the view model gets `compiler = null`, the existing injection seam, so no compile step exists. The app APK still
 * contains p8b-core (one Android app, SDD DD-10); "not invoked" is shown by the seam, by `vhdl` staying null and by
 * filesDir/vhdl being unchanged. P8B is not exercised by this test.
 *
OpenCV: the reference image was checked with desktop OpenCV 4.9 (tools/recognition-eval); the phone runs OpenCV 4.14. If recognition
 * differs on the phone, that is a version/pipeline finding to report, not a failure of the P8B-free seam.
 *
 * It writes ONE new IR file to filesDir/ir and deletes nothing. Run it without uninstalling the app:
 *   gradlew installDebug installDebugAndroidTest
 *   adb shell am instrument -w -e class com.arucogate.P8aIndependentWorkflowTest com.arucogate.test/androidx.test.runner.AndroidJUnitRunner
 * (not connectedDebugAndroidTest: it uninstalls the app afterwards, which deletes the app's saved files). The saved path and
 * the full IR text are printed in the instrument output.
 */
@RunWith(AndroidJUnit4::class)
class P8aIndependentWorkflowTest {

    @Test
    fun referencePhotograph_isRecognised_approved_andSavedAsValidIr_withoutP8b() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        check(OpenCVLoader.initLocal()) { "OpenCV did not load on this device" }

        // The PNG is 8-bit grey; Utils.bitmapToMat (used by StillDetector) needs ARGB_8888 or RGB_565.
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bitmap = checkNotNull(instrumentation.context.assets.open("p8a_and_not.png").use { BitmapFactory.decodeStream(it, null, options) }) {
            "p8a_and_not.png could not be decoded"
        }
        assertEquals(1600, bitmap.width)
        assertEquals(1200, bitmap.height)

        val vhdlBefore = vhdlFolder(app).list()?.toSortedSet().orEmpty()
        val irBefore = File(app.filesDir, "ir").list()?.toSet().orEmpty()

        val vm = MainViewModel(
            detector = StillDetector(),                                   // the real detector
            exporter = IrExporter { graph, entityName ->                  // the factory's two calls (MainActivity.mainViewModelFactory)
                saveGateJson(app, toIrJson(graph, entityName)).absolutePath
            },
            compiler = null                                               // the seam: P8A without P8B
        )

        assertTrue(vm.onShutter())
        vm.onPhotoCaptured(BitmapPhoto(bitmap))
        val reviewed = runBlocking {
            withTimeout(60_000) { vm.state.first { it is CaptureState.Reviewing || it is CaptureState.DetectionFailed } }
        }
        val reviewing = reviewed as? CaptureState.Reviewing
            ?: error("Recognition did not complete: ${(reviewed as CaptureState.DetectionFailed).problem}")
        assertNull(reviewing.detection.problem)
        assertEquals(listOf("AND", "NOT"), reviewing.detection.graph.nodes.map { it.gate.name })

        vm.approve()
        assertTrue(vm.state.value is CaptureState.Exporting)
        val entityName = "p8a_independent_and_not"
        assertNull("the entity name must be valid or Confirm is refused", EntityName.validate(entityName))
        vm.confirm(entityName)
        val exported = runBlocking {
            withTimeout(60_000) {
                vm.state.first { it is CaptureState.Exported || (it is CaptureState.Exporting && (it.writeError != null || it.nameError != null)) }
            }
        } as? CaptureState.Exported ?: (vm.state.value as CaptureState.Exporting).let { error("The IR file was not saved: name error ${it.nameError}, write error ${it.writeError}") }

        val saved = File(exported.filePath)
        assertTrue("IR file missing: ${saved.path}", saved.isFile)
        val irText = saved.readText(Charsets.UTF_8)
        val root = assertIrV1(irText)                                     // P8A's own IR v1 checker (TestBoard.kt, shared by path)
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

        // No P8B work: no outcome state and nothing new in the VHDL folder; exactly one new IR file.
        assertNull(vm.vhdl.value)
        val vhdlAfter = vhdlFolder(app).list()?.toSortedSet().orEmpty()
        assertEquals(vhdlBefore, vhdlAfter)
        val irAfter = File(app.filesDir, "ir").list()?.toSet().orEmpty()
        assertEquals(setOf(saved.name), irAfter - irBefore)

        val report = buildString {
            appendLine("P8A independent workflow (compiler = null): still image -> real detector -> approve -> Confirm -> saved IR")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("App: ${app.packageName}")
            appendLine("Recognised gates: ${reviewing.detection.graph.nodes.map { it.gate.name }}")
            appendLine("Saved IR file: ${saved.path} (${saved.length()} bytes)")
            appendLine("IR v1 structure check: passed; content equals the reference circuit")
            appendLine("vhdl state: ${vm.vhdl.value}; files/vhdl before: $vhdlBefore, after: $vhdlAfter")
            appendLine("Not covered: CameraX capture, rotation, screens, touch input, mainViewModelFactory wiring")
            appendLine("--- saved IR text ---")
            appendLine(irText)
        }
        instrumentation.sendStatus(0, Bundle().apply { putString(Instrumentation.REPORT_KEY_STREAMRESULT, "\n$report\n") })
    }
}
