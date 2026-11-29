# AruCoGate — Visual Digital Design Compiler

**ECNG 2007 — Computer Systems & Software Design**  
Group P8 | University of the West Indies, St. Augustine  
Academic Year 2026/27

AruCoGate is an offline Android application that converts photographs of ArUco-marked logic-gate blocks and drawn or printed connections into structural VHDL.

The project consists of two independently testable subprojects:

- **P8A — Visual Capture & Circuit Extraction:** Captures photographs, recognises gate markers and connections, constructs the circuit graph and saves the approved Circuit Graph IR.
- **P8B — Circuit Validator & VHDL Compiler:** Validates the Circuit Graph IR, rejects invalid or unsupported circuits and generates structural VHDL for valid circuits.

Both subprojects are integrated into one Android application. Verification using GHDL is performed separately on a desktop computer.

## AI Assistance Acknowledgement

Generative AI tools, including ChatGPT, OpenAI Codex and Anthropic Claude, provided significant assistance with research, requirements analysis, software design, code implementation, debugging, test generation, verification analysis and documentation during the development of AruCoGate.

Group P8 retains responsibility for the correctness, review, testing and technical understanding of the submitted software and documentation. This assistance is acknowledged in accordance with the ECNG 2007 Software Development Lifecycle Project policy on artificial intelligence.

## Third-Party Code Acknowledgement

The initial Android camera application used as the foundation for P8A was adapted from Philipp Lackner's [CameraXGuide](https://github.com/philipplackner/CameraXGuide/tree/taking-photos) project.

Group P8 subsequently extended the application to implement ArUco marker detection, connection recognition, circuit graph construction, user review, Circuit Graph IR generation and integration with the P8B validation and VHDL generation components.

The original camera application is acknowledged as a foundation for the development of AruCoGate.

## System Architecture

```text
Photograph
    |
    v
P8A: Capture and Circuit Recognition
    |
    v
User Review
    |
    +-- Reject --> Retake photograph
    |
    v
Approve and Confirm Circuit Name
    |
    v
Circuit Graph IR v1 (JSON)
    |
    v
P8B: Circuit Validation
    |
    +-- Invalid --> Validation diagnostics
    |
    v
Structural VHDL Generation
    |
    v
Result and Optional File Export
```

P8A uses CameraX and OpenCV/ArUco for image capture and circuit recognition.

P8B is implemented as a pure Kotlin/JVM module (`p8b-core/`). The Android application accesses it through a compiler gateway. The two subprojects communicate internally using the agreed Circuit Graph IR v1 interface.

The desktop harness (`p8b-harness/`) uses the same P8B core and provides independent compilation and GHDL verification. GHDL is neither packaged in nor executed by the Android application.

## Supported Circuits

AruCoGate supports combinational circuits containing one to eight gates of the following types:

| Gate | Inputs |
| --- | --- |
| AND | A, B |
| OR | A, B |
| NOT | A |
| NAND | A, B |
| NOR | A, B |
| XOR | A, B |

All gate outputs are designated Z.

Supported connections include branching, tied inputs and gate outputs feeding both another gate and a circuit output.

Recognition requires compatible ArUco gate layouts and the following capture conditions:

- CC-01: even, diffuse indoor lighting.
- CC-02: no glare, strong shadows or reflections obscuring markers.
- CC-03: plain, matte, light-coloured surface with dark drawn or printed connection lines.
- CC-04: keep all gates and connections visible; no overlapping or obscured markers; at most eight gates.
- CC-05: hold the camera approximately parallel to the surface; each marker's shortest side must be at least 40 pixels in the recognition image after resizing.
- CC-06: keep the photograph in focus and avoid recognition-preventing motion blur.

Marker IDs 0–5 in the ArUco DICT_4X4_50 dictionary represent AND, OR, NOT, NAND, NOR and XOR respectively. Touching or crossing connection lines are interpreted as belonging to the same electrical net.

Sequential logic, feedback loops, freehand gate-symbol recognition, direct circuit editing and larger circuits are outside the assessed scope.

## Application Information

| Item | Value |
| --- | --- |
| Application name | AruCoGate |
| Application version | 1.0 |
| Application ID | `com.arucogate` |
| Kotlin base package | `com.arucogate` |
| Required Android platform | Android 8.0 or later |
| Runtime network dependency | None |
| Runtime permission requested from the user | Camera |
| Circuit interface | Circuit Graph IR v1 |
| Generated HDL standard | IEEE Std 1076-2008 |
| HDL Artefact Convention | Group P8, revision 0.3 |

## Build Requirements

### Application and P8B

- JDK 17
- Android SDK, including SDK Platform 34
- Android Studio or a suitable command-line development environment
- Gradle wrapper 8.0.2
- Android Gradle Plugin 8.1.1
- Kotlin 1.8.10

The Android application uses Jetpack Compose, CameraX 1.3.0-rc01 and OpenCV 4.14.0.

| Android build setting | Value |
| --- | --- |
| `minSdk` | 24 |
| `compileSdk` | 34 |
| `targetSdk` | 34 |

The build configuration permits installation from API level 24. However, the SRS specifies Android 8.0 (API level 26) or later as the required platform.

Physical-device verification was performed on a Samsung SM-G991U running Android 15. Compatibility across every supported Android version has not been independently demonstrated.

### Verification Utilities

Additional dependencies are required for certain verification activities:

- GHDL, available on the system PATH, for desktop HDL verification and GHDL-dependent tests.
- System Gradle 8.x and JDK 17 or later for the standalone recognition evaluator.
- Python 3 with OpenCV and NumPy for synthetic image generation.
- Python 3.9 or later and PyMuPDF for applicable physical-recognition tools.
- ADB for physical-device testing and evidence collection.

Refer to the individual utility README files for their setup instructions.

## Build and Test

Run the following commands from the repository root.

### Linux or macOS

```bash
./gradlew testDebugUnitTest :p8b-core:test :p8b-harness:test
./gradlew assembleDebug
```

### Windows PowerShell

```powershell
.\gradlew.bat testDebugUnitTest :p8b-core:test :p8b-harness:test
.\gradlew.bat assembleDebug
```

The debug APK is generated at:

```text
app/build/outputs/apk/debug/AruCoGate-debug.apk
```

To build the release APK on Windows:

```powershell
.\gradlew.bat assembleRelease
```

The unsigned release APK is generated at:

```text
app/build/outputs/apk/release/AruCoGate-release-unsigned.apk
```

The release APK must be signed before installation. The signed APK is prepared locally for distribution as `AruCoGate.apk`.

Signing keys and credentials are not included in the repository.

GHDL must be installed to execute GHDL-dependent tests. A skipped test is not a passed test.

## Installation

An Android device with a camera is required for the complete photograph-to-VHDL workflow.

Install the signed release APK using the Android package installer or ADB:

```bash
adb install -r AruCoGate.apk
```

Alternatively, install the debug APK:

```bash
adb install -r app/build/outputs/apk/debug/AruCoGate-debug.apk
```

The application may also be installed directly through Android Studio using the `app` configuration.

### Earlier Development Builds

Earlier builds used the application ID `com.plcoding.cameraxguide`. The current application uses `com.arucogate`.

Android treats these as separate applications. Files saved by the earlier application are not automatically migrated to the current application.

Updates to an existing installation must use a compatible signing certificate.

## Using AruCoGate

1. Open AruCoGate and grant camera permission.
2. Arrange the approved ArUco-marked gate blocks and connection lines according to capture conditions CC-01 to CC-06 above.
3. Photograph the circuit.
4. Review the detected gate types, marker IDs and inferred connections.
5. Acknowledge any connection warnings and approve the recognised circuit, or reject the result and retake the photograph.
6. Enter a circuit name and press **Confirm**.
7. Review the processing result:
   - A valid circuit produces structural VHDL.
   - An invalid circuit produces validation diagnostics identifying the violated rules, affected elements and corrective actions. No VHDL is generated for the rejected input.
   - A processing failure is reported separately. Retrying uses the same saved circuit file.
8. Optionally select **Save JSON copy…** or, following successful VHDL generation, **Save .vhd copy…** to export the corresponding file to a chosen location.

The application indicates that generated VHDL has not been verified with GHDL on the Android device.

### File Storage and Persistence

Approved circuit IR files and successfully generated VHDL files are saved in Android internal app-private storage:

```text
files/ir/
files/vhdl/
```

These working files persist across application sessions and device restarts until explicitly deleted or application data is cleared, including through uninstalling.

Previously saved working files are protected against silent overwriting through numbered filename suffixes.

User-exported JSON and VHDL copies are saved separately through Android's Storage Access Framework and are managed by the user.

## Independent Subproject Testing

P8A and P8B support independent testing through reference inputs, test doubles and dedicated verification tools, in accordance with SRS P8J-FR-03 and course requirement ECO-StR6.1.

### P8A — Visual Capture & Circuit Extraction

P8A verification includes:

- Recognition and circuit graph construction tests.
- Circuit Graph IR v1 serialization and structure tests.
- Synthetic image-to-IR evaluation without P8B on the evaluator's class path.
- JVM workflow tests using a null compiler dependency.
- Instrumented Android testing using the real detector and internal storage without invoking P8B.
- Physical printed-circuit recognition verification.

Run the independent JVM workflow tests from the repository root:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.arucogate.IndependentP8aWorkflowTest"
```

Run the independent instrumented device test:

```powershell
.\gradlew.bat installDebug installDebugAndroidTest
adb shell am instrument -w -e class com.arucogate.P8aIndependentWorkflowTest com.arucogate.test/androidx.test.runner.AndroidJUnitRunner
```

The instrumented test processes a supplied still image using the real detector and saves its IR with `compiler = null`. It does not exercise CameraX capture, rotation, touchscreen interactions or the production activity's ViewModel factory wiring.

The Android application includes `p8b-core` as a build dependency. Independent workflow tests prevent P8B execution through the compiler injection interface. The standalone recognition evaluator runs without P8B on its class path.

Do not use `connectedDebugAndroidTest` for this device test when existing application data must be preserved.

Detailed instructions:

- [P8A application and independent tests](app/README.md)
- [Desktop recognition evaluator](tools/recognition-eval/README.md)
- [Physical recognition verification](tools/physical-recognition/README.md)

The recognition evaluator produces a detailed report and may exit successfully even when an IR comparison fails. Inspect the report's image-to-IR results rather than relying solely on the process exit code.

### P8B — Circuit Validator & VHDL Compiler

P8B can be tested independently on a desktop JVM using reference Circuit Graph IR files, without the Android application or P8A recognition implementation.

Verification includes:

- IR parsing and version identification.
- Validation rules VR-01 to VR-11.
- Structural VHDL generation.
- File export and filename collision handling.
- Valid and invalid reference fixtures.
- GHDL analysis and elaboration.
- Logic simulation using applicable reference testbenches.

Run the independent P8B core tests:

```powershell
.\gradlew.bat :p8b-core:test
```

Build the desktop harness and compile a reference circuit:

```powershell
.\gradlew.bat :p8b-harness:installDist

.\p8b-harness\build\install\p8b-harness\bin\p8b-harness.bat compile app/src/test/resources/ir/p8b_example_single_and.json --out build/vhdl
```

Further instructions are available in the [P8B core README](p8b-core/README.md) and the Desktop VHDL Verification section below.

### Joint Integration

The Android application uses the shared P8B core through its compiler gateway. Integration tests verify the JSON interface, validation outcomes and the combined photograph-to-VHDL workflow. The original subteam development history is retained in the separate academic repository; this publication is a source snapshot.

## Desktop VHDL Verification

GHDL verification is performed separately from the Android application.

With GHDL installed and available on the system PATH, build the desktop harness:

```bash
./gradlew :p8b-harness:installDist
```

Verify a generated VHDL file:

```bash
p8b-harness/build/install/p8b-harness/bin/p8b-harness verify my_circuit.vhd --records verification-records
```

Compile a Circuit Graph IR file independently:

```bash
p8b-harness/build/install/p8b-harness/bin/p8b-harness compile circuit.json --out vhdl
```

On Windows PowerShell:

```powershell
.\gradlew.bat :p8b-harness:installDist

.\p8b-harness\build\install\p8b-harness\bin\p8b-harness.bat verify my_circuit.vhd --records verification-records

.\p8b-harness\build\install\p8b-harness\bin\p8b-harness.bat compile circuit.json --out vhdl
```

The harness checks each VHDL file in a separate working directory using VHDL-2008 analysis followed by elaboration, with a combined five-second time limit per file.

Each verification run produces a separate record.

The `compile` command returns:

| Exit code | Meaning |
| --- | --- |
| 0 | Successful compilation |
| 1 | Input or circuit rejected; no VHDL generated |
| 2 | Processing failure |

Successful GHDL analysis and elaboration establish that GHDL accepted the design. They do not, by themselves, establish that the circuit implements its intended logical behaviour. Logic simulation is performed separately where applicable.

## Verification Utilities

The following utilities support development, testing and assessment:

| Utility | Purpose |
| --- | --- |
| [Physical recognition](tools/physical-recognition/) | Printed-board evidence collection and reference graph comparison |
| [Device checks](tools/device-checks/) | Guided physical-device verification |
| [Device timing](tools/device-timing/) | Processing-time collection and reporting |
| [IR verification](tools/ir-verify/) | IR compilation, GHDL verification and applicable logic simulation |
| [Recognition evaluator](tools/recognition-eval/) | Independent synthetic image recognition and IR verification |

These external utilities are not required for normal operation of the Android application.

### Developer Mode

Diagnostic controls are included in both debug and release builds but are hidden by default.

For developers and assessors, holding the information icon for five seconds enables or disables developer mode. The setting is held in memory and resets when the application process restarts.

Developer mode provides controls for saving diagnostic files and timing reports. It must be enabled before capturing a photograph if diagnostic capture and timing evidence are required.

These controls are intended for development and verification rather than normal operation.

## Verification Results

Selected recorded engineering verification results are summarised below.

| Verification activity | Result and conditions |
| --- | --- |
| Printed-board pilot | 8 of 8 circuits correctly recognised. Fresh photographs of eight designs from the 40-circuit reference set were used. |
| Printed-board engineering verification | 40 of 40 circuits correctly recognised on the first attempt using printed boards, one phone and one operator. |
| Independent image-to-IR evaluation | 35 of 35 exportable synthetic scenes passed using desktop OpenCV 4.9. One additional scene was correctly blocked from export. These are not real-photograph accuracy results. |
| Independent P8A device workflow | Passed on the Samsung SM-G991U using a supplied still image and call-driven workflow. P8B was present in the build but not invoked. This was not a camera-to-storage test. |
| First-time user walkthrough | 3 of 3 participants completed the workflow independently on 27 November 2026. |
| P8B validation performance | 20 of 20 reference cases within the approved 100 ms limit, measured using an instrumented debug build on the phone. |
| P8B generation and saving performance | 10 of 10 valid reference cases within the approved 50 ms limit, measured using an instrumented debug build on the phone. |
| P8B original branch fixtures | All 13 unversioned originals rejected. Versioned copies of the four valid fixtures accepted; nine fault cases rejected as expected. |
| P8B fixture HDL verification | GHDL analysis and elaboration passed for the four valid converted fixtures. Truth-table simulation was not performed for this fixture run. |

The recorded regression runs on 28 November 2026 include:

| Test suite | Passed | Failed | Skipped |
| --- | ---: | ---: | ---: |
| Android debug unit tests | 212 | 0 | 0 |
| Android release unit tests | 212 | 0 | 0 |
| P8B core tests | 87 | 0 | 0 |
| P8B desktop harness tests | 12 | 0 | 0 |
| Device-check utility tests | 12 | 0 | 0 |
| Physical-recognition utility tests | 35 | 0 | 0 |
| IR verification utility tests | 6 | 0 | 0 |

GHDL-dependent suites were rerun after GHDL became available. Earlier execution records retain their original skipped-test counts.

These results refer to the software versions and environments recorded in the associated verification evidence. They are not claims of newly executed tests on every subsequent repository revision.

Engineering verification and student-executed tests do not constitute formal staff acceptance. The test documentation and RTM identify outstanding verification activities, external dependencies and limitations.

The detailed academic verification records are retained separately with the original submission. The public repository includes executable tests, reference fixtures and verification utilities. Staff acceptance and compatibility with the staff reference HDL workflow have not been established.

## Repository Structure

The following is an overview of the principal directories and selected implementation files.

```text
app/
    Android application, P8A and joint integration

    src/main/java/com/arucogate/
        MainActivity.kt
        MainViewModel.kt
            Application entry point and state management

        CaptureScreen.kt
        CameraPreview.kt
        ArucoOverlay.kt
            Camera interface and recognition overlays

        ArucoAnalyzer.kt
        CircuitScanner.kt
        GateLibrary.kt
        StillDetector.kt
            Marker detection and circuit recognition

        WireDetect.kt
        WireTuning.kt
            Connection detection

        CircuitGraph.kt
        Netlist.kt
            Circuit graph construction and IR serialization

        ReviewScreen.kt
        ExportScreen.kt
        IrStorage.kt
        EntityName.kt
            Review, naming, storage and export

        compile/
            Android-to-P8B compiler gateway

    src/test/
        JVM unit tests and interface verification

    src/androidTest/
        Android instrumented tests

p8b-core/
    P8B IR reader, validator and VHDL generator

p8b-harness/
    Independent desktop compilation and GHDL verification

tools/
    Recognition, device, timing and IR verification utilities

docs/
    Public technical documentation

docs/specifications/
    Circuit Graph IR specification
```

## Project Documentation

- [Circuit Graph IR specification](docs/specifications/ir/P8_IR_SPEC.md)
- [Android application](app/README.md)
- [P8B core](p8b-core/README.md)
- [Independent recognition evaluator](tools/recognition-eval/README.md)

The formal SRS, SDD, STD, RTM, academic approval records and detailed private evidence are submitted separately and are not included in this public source snapshot.

## Academic Context

AruCoGate was developed by Group P8 at the Department of Electrical & Computer Engineering, University of the West Indies, St. Augustine, as part of the ECNG 2007 Software Development Lifecycle Project.

The project forms part of the IEEE EDS Trinidad & Tobago Digital Design Learning and Tooling Portfolio.

## Additional Technical Resources

- [HDL Artefact Convention — Revision 0.3](docs/specifications/hdl_convention/P8_HDL_ARTEFACT_CONVENTION.md)
- [Printable C01-C40 circuit layouts](tools/physical-recognition/reference/P8A-FR-02_layout_sheets_C01-C40_v3.pdf)
- [Reference circuit graphs](tools/physical-recognition/reference/c01-c40.json)
