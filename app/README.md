# `app/`: P8A, the Android app

P8A turns **one photograph** of ArUco-marked gate blocks and wires into a **Circuit Graph IR v1** JSON file. The
user reviews the detected circuit, approves it (or rejects it and retakes the photo), and only then is the IR written.
On Confirm the app hands the saved IR to the P8B core inside the app and shows the generated VHDL or the faults found, with the notice that the app has not verified the VHDL with GHDL (see `p8b-core/README.md`). The app's display name is **AruCoGate**; the application ID, namespace and Kotlin package are `com.arucogate`.

| | |
|---|---|
| Package | `com.arucogate` (application ID, namespace and Kotlin package; the instrumentation test application is `com.arucogate.test`) |
| Stack | Kotlin 1.8.10, Jetpack Compose (compiler 1.4.3), CameraX, OpenCV; `minSdk` 24, `compileSdk`/`targetSdk` 34 |
| Build | Gradle wrapper 8.0.2, Android Gradle Plugin 8.1.1, JDK 17, Android SDK |
| Code | `src/main/java/com/arucogate/` |
| Tests | `src/test/java/...` (JUnit 4, runs on the JVM); fixture `src/test/resources/ir/p8b_example_single_and.json` |

```bash
./gradlew testDebugUnitTest     # unit tests
./gradlew assembleDebug         # debug APK
```

## Testing P8A on its own, without P8B (SRS P8J-FR-03; ECO-StR6.1 / ECO-AC6.1)

P8A's responsibility ends at the saved Circuit Graph IR v1 file. These checks need no P8B step; the injection seam is
`MainViewModel(compiler = null)`.

| Level | What it shows | Command |
|---|---|---|
| Desktop, image pixels to IR JSON (P8B **absent** from the class path) | recognition, graph, `toIrJson`, IR v1 structure check and comparison with the reference circuit, per synthetic scene | in `tools/recognition-eval/`: `python3 -m pip install -r requirements.txt`, `python3 generate_synthetic.py build/synthetic`, `gradle run --args="build/report.md build/synthetic dataset/real"` (system Gradle 8.x and JDK 17+; the tool has no wrapper), then read the section "Image pixels -> IR JSON" of `build/report.md`. The run exits 0 even if the IR check fails: read the report |
| JVM, workflow with `compiler = null` | shutter, review, approve, Confirm, IR file written and valid IR v1, no VHDL (the detector is a fake built from marker geometry) | `./gradlew :app:testDebugUnitTest --tests "com.arucogate.IndependentP8aWorkflowTest"` |
| Phone, still image to saved IR | the real detector and real storage, with `compiler = null`; not the camera, rotation, screens or taps | `./gradlew installDebug installDebugAndroidTest` then `adb shell am instrument -w -e class com.arucogate.P8aIndependentWorkflowTest com.arucogate.test/androidx.test.runner.AndroidJUnitRunner` |

PowerShell, from the repository folder (one command per line; `&&` is not available in Windows PowerShell 5.1):

```powershell
.\gradlew.bat installDebug installDebugAndroidTest
adb shell am instrument -w -e class com.arucogate.P8aIndependentWorkflowTest com.arucogate.test/androidx.test.runner.AndroidJUnitRunner
```

Do **not** use `connectedDebugAndroidTest` for the phone test: it uninstalls the app afterwards, which deletes its saved files. The
phone test adds one IR file to the app's private `files/ir/`, deletes nothing, and prints the saved path and the IR text.

In the app module the P8B core is on the class path (one Android app), so there "P8B not invoked" means the seam is `null`, the
`vhdl` state stays null and no `.vhd` file appears. The five tests in `src/test/.../compile/` do call P8B on purpose: they are
the A-B seam tests, so the whole `testDebugUnitTest` run is not a P8B-free run.

## Things you must know before editing

- **Eight files are compiled by path** by `tools/recognition-eval/build.gradle.kts`: `CircuitScanner.kt`, `WireDetect.kt`,
  `WireTuning.kt`, `Netlist.kt`, `CircuitGraph.kt`, `GateLibrary.kt`, `Detection.kt`, `CaptureState.kt`. Do not move,
  rename or re-package them.
- **The IR shape is a contract with P8B.** Changing `Netlist.kt` `toIrJson` or the fixture is a cross-team change: coordinate compatible changes to the writer and reader.
- **GHDL never runs in the app**. Any VHDL the app shows is "generated, not verified".
- **Real-photo accuracy** was measured on one phone with printed circuits: 8 of 8 in the pilot and 40 of 40 on the first photograph in the engineering run. The thresholds (90% and 95%) are Group P8's. Synthetic numbers (`tools/recognition-eval/`) are not real-photo accuracy.
- Device verification results and limitations are summarised in the [main README](../README.md). Raw evidence is retained in the separate academic archive.

## Where to read more

See the [project README](../README.md), the [IR specification](../docs/specifications/ir/P8_IR_SPEC.md) and the [P8B core documentation](../p8b-core/README.md).
