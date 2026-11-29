package com.arucogate

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.camera.core.ImageCapture.OnImageCapturedCallback
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.arucogate.ui.theme.AruCoGateTheme
import org.opencv.android.OpenCVLoader
import com.arucogate.compile.CompileOutcome
import com.arucogate.compile.P8bVhdlCompiler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Long side of the still used for detection and review. Keeps memory bounded on 12+ MP cameras. */
private const val MAX_STILL_SIDE = 2048

// App-wide single threads; they outlive configuration changes so an in-flight
// capture or analysis never lands on a shut-down executor.
private val analysisExecutor: ExecutorService by lazy { Executors.newSingleThreadExecutor() }
private val captureExecutor: ExecutorService by lazy { Executors.newSingleThreadExecutor() }

class MainActivity : ComponentActivity() {
    private var cameraGranted by mutableStateOf(false)
    private var openCvReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // P8A-FR-10 (provisional, CR-01.56): a missing camera permission or a failed library load
        // shows a plain message instead of crashing or trying to capture.
        openCvReady = try {
            OpenCVLoader.initLocal()
        } catch (e: Throwable) {
            Log.e("OpenCV", "OpenCV init failed", e)
            false
        }
        if (!openCvReady) Log.e("OpenCV", "OpenCV init failed")
        cameraGranted = hasRequiredPermissions()
        if (openCvReady && !cameraGranted) {
            ActivityCompat.requestPermissions(this, CAMERAX_PERMISSIONS, 0)
        }
        setContent {
            AruCoGateTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    when {
                        !openCvReady -> ProblemScreen(
                            message = "The image-processing library could not be loaded, so the app cannot read photos.",
                            nextAction = "Close the app and open it again. If this keeps happening, reinstall the app.",
                            buttonLabel = null,
                            onButton = {}
                        )
                        !cameraGranted -> ProblemScreen(
                            message = "The app needs the camera to photograph your circuit, and camera permission is off.",
                            nextAction = "Turn on the Camera permission for this app in Settings, then come back.",
                            buttonLabel = "Open app settings",
                            onButton = {
                                startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                                )
                            }
                        )
                        else -> CaptureFlow()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        cameraGranted = hasRequiredPermissions() // also picks up a grant made in Settings or in the dialog
    }

    private fun hasRequiredPermissions(): Boolean = CAMERAX_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(applicationContext, it) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private val CAMERAX_PERMISSIONS = arrayOf(Manifest.permission.CAMERA)
    }
}

fun mainViewModelFactory(appContext: Context): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        MainViewModel(
            detector = StillDetector(),
            exporter = IrExporter { graph, entityName ->
                // Serialises exactly the graph the user reviewed; only called from MainViewModel.confirm().
                val json = toIrJson(graph, entityName)
                val file = saveGateJson(appContext, json)
                Log.d("GateJson", json)
                file.absolutePath
            },
            // The P8B core, inside the app, with its VHDL kept in app-private storage (P8J-FR-01, P8J-SEC-01).
            compiler = P8bVhdlCompiler(vhdlFolder(appContext))
        )
    }
}

@Composable
private fun CaptureFlow() {
    val appContext = LocalContext.current.applicationContext
    val vm: MainViewModel = viewModel(factory = mainViewModelFactory(appContext))
    val state by vm.state.collectAsState()
    val vhdlStep by vm.vhdl.collectAsState()
    val captureNotice by vm.captureNotice.collectAsState()
    val scope = rememberCoroutineScope()

    // Live analysis is only a framing hint; the exported circuit comes from the still.
    var liveFrame by remember { mutableStateOf<FrameMarkers?>(null) }
    val controller = remember {
        LifecycleCameraController(appContext).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            // The live analysis frame defaults to 640x480 (CameraX 1.3.0-rc01, javap), where a marker is only about
            // 14 px wide and a wire about 1 px, so wires were missed (debug dump, 26 Nov 2026). Ask for 4:3 at 1280x960
            // (the same shape as the default, so the overlay still lines up with the preview). CameraX picks the closest
            // size the camera offers: read the real size from the next debug dump (report.txt, live frame section).
            setImageAnalysisTargetSize(CameraController.OutputSize(android.util.Size(1280, 960)))
        }
    }

    // Hidden developer mode (DeveloperMode.kt): off by default, in every build. Only while it is on are the "Save debug
    // files" / "Save timing report" controls shown, the live frame kept and the capture timing recorded (see DebugExport.kt).
    val devMode = DeveloperMode.instance
    val devEnabled = devMode.enabled
    // The preview follows the display rotation, so the live frame must be turned by the display rotation too (see
    // CameraRotation.kt). The sensor orientation is a constant; the display rotation is read on every frame.
    val sensorDegrees = remember { backCameraSensorDegrees(appContext) }
    val view = LocalView.current
    var debugLive by remember { mutableStateOf<LiveSnapshot?>(null) }   // the live frame when the shutter was pressed
    var debugStillNotes by remember { mutableStateOf<List<String>>(emptyList()) }   // crop and rotation of the still
    var savingDebug by remember { mutableStateOf(false) }
    fun saveDebug(photo: BitmapPhoto, detection: Detection?) {
        if (!devMode.enabled) return
        if (savingDebug) return
        savingDebug = true
        val liveAtShutter = debugLive
        val stillNotes = debugStillNotes
        val timingText = photo.debugTiming?.snapshot()?.text()
        scope.launch {
            val message = try {
                val dir = withContext(Dispatchers.IO) {
                    saveDebugBundle(appContext, liveAtShutter, photo.bitmap, detection, stillNotes, timingText)
                }
                "Debug files saved to ${dir.absolutePath}"
            } catch (e: Exception) {
                Log.e("DebugExport", "Debug save failed", e)
                "Couldn't save the debug files: ${e.message ?: e.javaClass.simpleName}"
            }
            savingDebug = false
            Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
        }
    }

    val live = state == CaptureState.Previewing || state == CaptureState.Capturing
    DisposableEffect(controller, live, devEnabled) {
        if (!devEnabled) LiveDebug.latest = null   // developer mode off: drop any kept frame
        if (live) {
            controller.setImageAnalysisAnalyzer(
                analysisExecutor,
                ArucoAnalyzer(keepSnapshot = devMode.enabled, sensorDegrees = sensorDegrees, displayRotation = { view.display?.rotation ?: -1 }) { liveFrame = it }
            )
        } else {
            controller.clearImageAnalysisAnalyzer()
            liveFrame = null
        }
        onDispose { }
    }

    BackHandler(enabled = state != CaptureState.Previewing) { vm.back() }

    Box(Modifier.fillMaxSize()) {
        // Kept composed underneath the review screens so Retake returns to a ready preview.
        CaptureScreen(
            controller = controller,
            liveFrame = liveFrame,
            notice = captureNotice,
            onDismissNotice = vm::dismissCaptureNotice,
            shutterEnabled = state == CaptureState.Previewing,
            onShutter = {
                if (vm.onShutter()) {
                    debugLive = if (devMode.enabled) LiveDebug.latest else null
                    debugStillNotes = emptyList()
                    takeStill(
                        appContext, controller,
                        // Read now, not when the picture arrives: the phone may be turned before then.
                        rotationDegrees = sensorDegrees?.let { rotationForDisplay(it, view.display?.rotation ?: -1) },
                        onInfo = { debugStillNotes = it },
                        timing = if (devMode.enabled) DebugCaptureTiming() else null,
                        onPhoto = { photo -> vm.onPhotoCaptured(photo, photo.debugTiming) },
                        onError = vm::onCaptureError
                    )
                }
            }
        )

        when (val s = state) {
            CaptureState.Previewing, CaptureState.Capturing -> Unit
            is CaptureState.Detecting -> ReviewScreen(
                photo = s.photo as BitmapPhoto, detection = null, problem = null, detecting = true,
                onRetake = vm::reject, onApprove = {}
            )
            is CaptureState.Reviewing -> ReviewScreen(
                photo = s.photo as BitmapPhoto, detection = s.detection, problem = null, detecting = false,
                onRetake = vm::reject, onApprove = vm::approve,
                onSaveDebug = if (devEnabled) ({ saveDebug(s.photo as BitmapPhoto, s.detection) }) else null,
                savingDebug = savingDebug,
                warningsAcknowledged = s.warningsAcknowledged,
                onAcknowledgeWarnings = vm::setWarningsAcknowledged
            )
            is CaptureState.DetectionFailed -> ReviewScreen(
                photo = s.photo as BitmapPhoto, detection = s.detection, problem = s.problem, detecting = false,
                onRetake = vm::reject, onApprove = {},
                onSaveDebug = if (devEnabled) ({ saveDebug(s.photo as BitmapPhoto, s.detection) }) else null,
                savingDebug = savingDebug
            )
            is CaptureState.Exporting -> ExportScreen(
                state = s, onNameChange = vm::onNameChange, onBack = vm::back, onConfirm = vm::confirm
            )
            is CaptureState.Exported -> {
                // Optional user copies through the system "Save to…" picker (Storage Access Framework):
                // the circuit's JSON (P8A-FR-09) and the generated .vhd (P8J-FR-04).
                fun saveTo(source: String, uri: Uri, what: String) = scope.launch {
                    val message = try {
                        withContext(Dispatchers.IO) { copyIrToDocument(appContext, source, uri) }
                        "${what.replaceFirstChar { it.uppercase() }} saved."
                    } catch (e: Exception) {
                        Log.e("SaveCopy", "Save copy failed", e)
                        "Couldn't save the $what: ${e.message ?: e.javaClass.simpleName}. Try another location."
                    }
                    Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
                }
                val saveJson = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/json")
                ) { uri -> if (uri != null) saveTo(s.filePath, uri, "circuit file") }
                val generated = ((vhdlStep as? VhdlStep.Done)?.outcome as? CompileOutcome.Generated)
                val saveVhdl = rememberLauncherForActivityResult(
                    // octet-stream keeps the .vhd name; a text type can make some pickers add ".txt".
                    ActivityResultContracts.CreateDocument("application/octet-stream")
                ) { uri -> if (uri != null && generated != null) saveTo(generated.file.path, uri, "VHDL file") }
                ExportedScreen(
                    state = s,
                    vhdl = vhdlStep,
                    onSaveCopy = { saveJson.launch("${s.entityName}.json") },
                    onSaveVhdl = { if (generated != null) saveVhdl.launch("${s.entityName}.vhd") },
                    onDone = vm::done,
                    onRetry = vm::retryCompile,
                    onSaveTiming = if (devEnabled && vhdlStep is VhdlStep.Done && vm.debugResultTiming != null) ({
                        vm.debugResultTiming?.let { report ->
                            scope.launch {
                                val message = try {
                                    val file = withContext(Dispatchers.IO) { saveDebugTiming(appContext, report) }
                                    "Timing report saved to ${file.absolutePath}"
                                } catch (e: Exception) {
                                    Log.e("DebugExport", "Timing save failed", e)
                                    "Couldn't save the timing report: ${e.message ?: e.javaClass.simpleName}"
                                }
                                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
                            }
                        }
                    }) else null
                )
            }
        }
    }
}

/**
 * Captures one still with CameraX ImageCapture, crops it to the region the preview showed, rotates it upright
 * (applying rotationDegrees once, here) and downscales it. Detection then runs on this
 * bitmap, so detection coordinates and the displayed photo share one pixel space.
 */
private fun takeStill(
    context: Context,
    controller: LifecycleCameraController,
    /** Clockwise rotation that makes the photo upright like the preview (display rotation), or null: use CameraX's. */
    rotationDegrees: Int?,
    /** What was used (crop, rotation, sizes), for the debug dump. */
    onInfo: (List<String>) -> Unit,
    timing: DebugCaptureTiming?,
    onPhoto: (BitmapPhoto) -> Unit,
    onError: (CaptureFailure) -> Unit
) {
    val main = ContextCompat.getMainExecutor(context)
    if (timing != null) timing.shutterNs = System.nanoTime()
    controller.takePicture(captureExecutor, object : OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            if (timing != null) {
                timing.stages.record("shutter_to_image", System.nanoTime() - timing.shutterNs)
            }
            var notes: List<String> = emptyList()
            val upright: Bitmap = try {
                val src = timing?.stages.measure("still_decode") { image.toBitmap() }
                timing?.stages.measure("still_crop_rotate_resize") {
                    // The preview shows only the part of the camera frame inside its view port (it fills the screen), and
                    // CameraX gives the capture that same region as cropRect. toBitmap() ignores it, so crop here: the
                    // photo then shows what the user framed. A crop outside the frame, or an empty one, means the whole frame.
                    val crop = Rect(image.cropRect)
                        .takeIf { it.intersect(0, 0, src.width, src.height) && !it.isEmpty }
                        ?: Rect(0, 0, src.width, src.height)
                    val scale = minOf(1f, MAX_STILL_SIDE.toFloat() / maxOf(crop.width(), crop.height()))
                    // The preview follows the display rotation, but CameraX's rotationDegrees follows the device-orientation
                    // sensor, and the two can disagree (see CameraRotation.kt). Use the display-based angle when known.
                    val rotation = rotationDegrees ?: image.imageInfo.rotationDegrees
                    notes = listOf(
                        "camera buffer: ${image.width} x ${image.height}; decoded: ${src.width} x ${src.height}; cropRect: ${image.cropRect.toShortString()}; crop used: ${crop.toShortString()}",
                        "rotation: imageInfo.rotationDegrees=${image.imageInfo.rotationDegrees}, display-based=${rotationDegrees ?: "unknown"}, rotation used=$rotation"
                    )
                    val matrix = Matrix().apply {
                        postScale(scale, scale)
                        postRotate(rotation.toFloat())
                    }
                    Bitmap.createBitmap(src, crop.left, crop.top, crop.width(), crop.height(), matrix, true)
                        .also { if (it !== src) src.recycle() }
                }
            } catch (e: Exception) {
                Log.e("Camera", "Couldn't decode photo", e)
                main.execute { onError(CaptureFailure.NOT_READABLE) }
                return
            } finally {
                image.close()
            }
            main.execute {
                onInfo(notes)
                onPhoto(BitmapPhoto(upright).also { it.debugTiming = timing })
            }
        }

        override fun onError(exception: ImageCaptureException) {
            Log.e("Camera", "Couldn't take photo", exception)
            main.execute { onError(CaptureFailure.NOT_TAKEN) }
        }
    })
}

/** Shown instead of the camera when the app cannot start capture (P8A-FR-10). */
@Composable
private fun ProblemScreen(message: String, nextAction: String, buttonLabel: String?, onButton: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
    ) {
        Text(message, style = MaterialTheme.typography.titleMedium)
        Text(nextAction, style = MaterialTheme.typography.bodyMedium)
        if (buttonLabel != null) Button(onClick = onButton) { Text(buttonLabel) }
    }
}
