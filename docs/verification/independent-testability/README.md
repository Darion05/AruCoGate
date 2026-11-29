# Independent testability of P8A and P8B: new verification record (28 November 2026)

New record. It does not replace or edit any earlier record. Container run (Linux, JDK 17, Android SDK 34, no physical device, no
GHDL). Requirements: SRS P8J-FR-03, P8J-MTN-01, P8J-CON-04; course ECO-StR6.1 / ECO-AC6.1. Test cases touched: TC-P8A-06, TC-P8B-08,
TC-INT-04. Code state: historical project baseline [private branch and commit identifiers omitted]; this record's own files were added in the commit after it.

## What was run [RUN]

| Check | Command | Result |
|---|---|---|
| P8A workflow with no P8B, JVM (view model, `compiler = null`) | `./gradlew :app:testDebugUnitTest --tests "com.arucogate.IndependentP8aWorkflowTest"` | 2 run, 0 failed, 0 skipped |
| P8A pixels -> IR JSON, P8B absent from the class path | `cd tools/recognition-eval && python3 generate_synthetic.py build/synthetic && gradle run --args="build/report.md build/synthetic dataset/real"` | 35 of 35 exportable synthetic scenes: IR produced, IR v1 structure OK, IR matches the reference circuit; 1 scene excluded (reference blocks export) and blocked as expected. [synthetic recognition report](../recognition/synthetic-pixels-to-ir.md) |
| Same check can fail | temporary mutation, see `negative-control-ir-check.txt` | 33 of 35, both seeded faults named, structure still 35 of 35 |
| P8B alone: fixture -> VHDL | `p8b-harness ... compile` | `p8b-fixture-to-vhdl-cli.txt` (exit 0 for two valid fixtures, 1 for two invalid ones) |
| Android debug unit tests | `./gradlew testDebugUnitTest` | 212 run, 0 failed, 0 skipped (210 before, plus the 2 new) |
| Android release unit tests | `./gradlew testReleaseUnitTest` | 212 run, 0 failed, 0 skipped |
| P8B core | `./gradlew :p8b-core:test` | 87 run, 0 failed, 1 skipped (GHDL-dependent; GHDL not installed) |
| P8B harness | `./gradlew :p8b-harness:test` | 12 run, 0 failed, 3 skipped (GHDL-dependent) |
| Builds | `assembleDebug assembleDebugAndroidTest assembleRelease` | all built. Test asset `p8a_and_not.png` is only in `AruCoGate-debug-androidTest.apk`, not in either app APK. App APK permissions unchanged (CAMERA + the generated `com.arucogate.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`); release APK not debuggable. |
| Python tools | `python3 -m unittest discover` in `tools/device-checks`, `tools/physical-recognition`, `tools/ir-verify` | 12 passed; 35 passed (needs `pymupdf`); 6 run, 2 skipped, 0 failed |

## Run by the owner on a phone [READ]

`com.arucogate.P8aIndependentWorkflowTest`, Samsung SM-G991U, Android 15 (API 35): **OK (1 test)**. Real detector, `compiler = null`, one
new IR file saved and valid IR v1 matching the reference, `files/vhdl` unchanged, nothing deleted. Output and limits:
`device-run_P8aIndependentWorkflowTest_2026-11-28.txt`. The commit of the installed build was not reported (Unknown).

## Not run

- GHDL (`p8b-harness verify`), the P8B team's own branch fixtures, any test with a camera.

## Addendum (same day): with GHDL installed

GHDL 4.1.0 was installed later in the session. Re-run of the GHDL-dependent suites on the same code: `:p8b-core:test` 87 run, 0 failed, 0 skipped; `:p8b-harness:test` 12 run, 0 failed, 0 skipped; `tools/ir-verify` 6 run, 0 failed, 0 skipped. The "skipped" counts in the table above were true when it was written. Fixture runs: [P8B branch fixture outcomes](../ghdl/p8b-branch-fixtures/results.md).

## Limits

- The evaluator exits 0 even when its IR check fails: it is a report, not a gate (the CI job stays informational).
- Recognition numbers here are **synthetic** scenes on desktop OpenCV 4.9 (the app uses 4.14): not real-photo accuracy.
- The JVM test uses a fake detector (marker geometry); the evaluator and the instrumented test use pixels. The instrumented test uses a
  still image and drives the view model by calls: it does not cover CameraX capture, rotation, the screens or the factory wiring.
  Its device run (above) is the owner's; it is a device-level photograph-to-storage test from a still image, not a camera-to-storage test.
- In the app module p8b-core is on the class path (one Android app, SDD DD-10). "No P8B" is shown there by the injection seam
  (`compiler = null`), the `vhdl` state staying null and no `.vhd` file; in the evaluator by P8B being absent from the class path.
