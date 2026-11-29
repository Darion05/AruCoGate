# Final build, regression and signed-release verification (28 November 2026)

New record; it replaces and edits nothing. It records the last local build, the last full regression run and the smoke test of the signed release APK.

**How to read it.** Every result below was **executed locally by the project team and is reported by them** (the build and regression run on the PC; the smoke checks by the device tester). Nothing in this record was run by the person who wrote it, and no log, XML result file, screenshot or ADB listing was supplied to it: those stay with the team and are **not attached here**. The figures are copied from the team's report [REPORTED]. Two statements were checked against the original project repository [READ]: the tested commit exists and equals the head of the original repository's `main` when this record was written, and the version and SDK values match `app/build.gradle.kts`.

This is final release regression evidence. It is **not formal acceptance testing** and does not replace the recognition, usability, performance and integration evidence already recorded.

## 1. Tested software baseline

| Item | Value |
|---|---|
| Commit | `[private baseline commit omitted]` ("docs: finalize submission documents and formatting", 28 Nov 2026) |
| Relation to `main` [READ] | Ancestor of `main`, and `main`'s head when this record was written: no commit and no file differ between them |
| This record | Added in the documentation-only commit that follows the baseline. That commit changes no code, test, build file or APK and was **not** part of what was tested |

## 2. Verification environment [REPORTED]

| Item | Value |
|---|---|
| PC | Windows 11 amd64 |
| JDK | Oracle JDK **21.0.11 LTS** |
| Gradle | 8.0.2 (the project wrapper) |
| Kotlin | 1.8.10 |
| GHDL | 6.0.0 |
| Device | Samsung SM-G991U, Android 15 |

JDK 21 is the environment actually used. The documented build requirement stays **JDK 17** (`README.md`, `app/README.md`, CI); this record does not change it. The earlier container runs of 28 Nov used JDK 17 and GHDL 4.1.0 (see the two earlier 28 Nov records), so this is a different JDK and GHDL version from those.

## 3. Final regression run [REPORTED]

Command, run locally from the repository root:

```powershell
.\gradlew.bat --no-daemon testDebugUnitTest testReleaseUnitTest :p8b-core:test :p8b-harness:test --rerun-tasks
```

All **55** Gradle tasks executed successfully. The JUnit XML result files were inspected by the team and confirmed:

| Suite | Tests | Passed | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|---:|
| Android debug unit tests | 212 | 212 | 0 | 0 | 0 |
| Android release unit tests | 212 | 212 | 0 | 0 | 0 |
| P8B core | 87 | 87 | 0 | 0 | 0 |
| P8B harness | 12 | 12 | 0 | 0 | 0 |
| **Total** | **523** | **523** | **0** | **0** | **0** |

The 523 are **successful test executions, not 523 distinct test cases**: the 212 Android unit tests were executed once against the debug variant and once against the release variant. The per-suite counts equal those of the container runs recorded on 28 Nov (212, 212, 87, 12). No test was skipped, so the GHDL-dependent P8B tests ran (inferred from "0 skipped" with GHDL 6.0.0 installed [INFERRED]).

## 4. Builds [REPORTED]

```powershell
.\gradlew.bat --no-daemon assembleDebug assembleRelease
```

Both APK builds succeeded.

## 5. Final release artefact [REPORTED]

| Item | Value |
|---|---|
| File name | `AruCoGate.apk` |
| Version name / code | 1.0 / 1 |
| Application ID | `com.arucogate` |
| Minimum / target SDK | 24 / 34 |
| Build type | Release, not debuggable |
| Signing | Signed locally with the **existing Android debug certificate**, for academic distribution |
| Signature checks | APK Signature Schemes v2 and v3 verified; ZIP alignment check passed |
| Package identity, application name, configuration | Verified with `aapt2` |
| APK SHA-256 | `AABC83BE6AE01305FAE855B7BC77C4D1ECF7A22C1CDC735D380BD7AD11B9BA64` |
| Signing certificate SHA-256 | `64bc4ac8b58d5524c795553c42340184d686c1e0ff35e2891c7a348ffa6758a6` |

The signing certificate is the Android **debug** certificate. **It is not a production distribution certificate** and must not be described as one. The APK was not rebuilt or re-signed for this record, and no APK binary, keystore or credential is stored in the repository. The hashes identify the exact file the team tested; this record could not recompute them because the APK was not supplied to it.

## 6. Signed-release smoke test [REPORTED by the device tester]

The device tester (name not recorded) confirms that all **11** checks passed on the installed signed release APK on the Samsung SM-G991U:

| # | Check | Result |
|---:|---|---|
| 1 | Correct application name and icon | Passed |
| 2 | Camera preview operates in airplane mode | Passed |
| 3 | Circuit C01 recognised and VHDL generated | Passed |
| 4 | Circuit C07 recognised and VHDL generated | Passed |
| 5 | Circuit C39 recognised and VHDL generated | Passed |
| 6 | Correct HDL convention header and GHDL disclaimer in the generated VHDL | Passed |
| 7 | JSON copy exported successfully | Passed |
| 8 | VHDL copy exported successfully | Passed |
| 9 | Circuit with a missing required gate input rejected with VR-04 and no VHDL generated | Passed |
| 10 | Developer mode enables and disables correctly | Passed |
| 11 | Developer mode resets after an application process restart | Passed |

Limits of these checks: whether airplane mode stayed on after check 2 is **Unknown**; three circuits were photographed, so this is not a recognition-rate measurement; the results were not collected with the physical-recognition collector and carry no per-attempt evidence.

### Installation-profile issue (not an application defect)

During installation the application was also installed in Samsung's **Dual App** profile (Android user 95). The duplicate was removed from that profile only; the primary application under user 0 stayed installed. Both outcomes were confirmed by the tester with ADB package listings. This is a device installation-profile matter, not a defect of the application, and it did not affect the 11 checks (reported as such by the tester).

## 7. What this record does not do

- It changes **no verification or acceptance status**: the RTM, the STD and the Integration Testing document are unchanged and stay as finalised.
- It does not replace the printed-board recognition (8 of 8 and 40 of 40), usability, performance or integration evidence, and it is not a formal acceptance test.
- It does not describe the debug certificate as a distribution certificate, and it does not publish or attach the APK.

## 8. Evidence held by the team, not attached

The Gradle console output and the JUnit XML result files of section 3, the build output of section 4, the `apksigner`, `zipalign` and `aapt2` output and the two hashes of section 5, and the notes, screenshots and ADB package listings of section 6. If any of these is needed as evidence, the team should add it as a new record: this one does not contain it.
