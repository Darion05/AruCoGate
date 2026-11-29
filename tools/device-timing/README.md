# Printed-board timing reports

Use a debuggable APK and a physical Android phone. Keep the board ID, repetition, expected recognition outcome and any capture-condition deviations in your test notes. These reports record elapsed times and the app's observed results. The test notes provide the expected result for comparison.

## Collect from a Windows PowerShell session

Run from the repository root with USB debugging enabled, the phone authorized and Android SDK Platform Tools on PATH. These commands assume one connected device and use Python 3.9 or later.

```powershell
adb devices -l
.\gradlew.bat installDebug
adb shell am start -n com.arucogate/.MainActivity

$remote = '/sdcard/Android/data/com.arucogate/files/debug'
$root = Join-Path $PWD.Path 'device-timing-data'
$case = 'C01'
$dest = Join-Path $root $case
New-Item -ItemType Directory -Force -Path $dest | Out-Null
$before = @(adb shell "if [ -d '$remote' ]; then ls -1 '$remote'; fi")
if ($LASTEXITCODE -ne 0) { throw 'Could not list the existing debug reports' }
```

Developer mode must be switched on **before** you photograph the circuit: on the capture screen, close the tips card, then hold the information (ⓘ) icon for 5 seconds until "Developer mode enabled" appears. The **Save debug files** and **Save timing report** controls, and the timing data behind the report, exist only for captures taken while it is on. It switches off when the app is restarted.

On the phone, capture the board and tap **Save debug files** on the review screen even if recognition fails. Wait for the save toast. For an approvable capture, tap **Approve**, enter a valid entity name such as `c01` or `c01_r02`, and tap **Confirm**. Once the result is displayed, tap **Save timing report** and wait for its toast before leaving the screen or retrying. Repeat for the planned board repetitions. Retakes each get their own capture ID. Save the first result before retrying a processing error if you want both attempts.

In the same PowerShell session, pull the files created for this case. Repeat the before/after steps with each case ID through C40.

```powershell
$after = @(adb shell "if [ -d '$remote' ]; then ls -1 '$remote'; fi")
if ($LASTEXITCODE -ne 0) { throw 'Could not list the new debug reports' }
$new = @($after | Where-Object { $_ -and $_ -notin $before })
if ($new.Count -eq 0) { throw 'No new debug reports. Check the save toast and the selected device.' }
foreach ($entry in $new) {
    adb pull "$remote/$($entry.Trim())" "$dest"
    if ($LASTEXITCODE -ne 0) { throw "Could not pull $entry" }
}
py -3 .\tools\device-timing\aggregate_timings.py "$root" --by-case |
    Set-Content -Encoding utf8 (Join-Path $root 'summary.csv')
```

To retrieve reports already saved on the phone, `adb pull "$remote" "$root"` copies the debug directory. Put review-only dumps in their case directories if you want them included in per-case summaries. An enclosing C01–C40 folder takes precedence over the result entity name. Case labels propagate to linked review reports. Keep data from different devices or test conditions in separate collections when comparing timing.

## Read the measurements

All timings are elapsed nanoseconds from the monotonic `System.nanoTime()` clock. The CSV presents milliseconds. Each stage has its own sample count, and p95 is the nearest rank (ceil of 0.95 times the count). Older debug dumps without timings are skipped. Timings shared by the review and result reports count once per capture, and result stages count once per attempt. Absent stages are omitted. The result reports identify generation, rejection or processing error. A rejected circuit contributes validation time but has no generation-and-save sample.

| Field | Start and end |
| --- | --- |
| `shutter_to_image` | Immediately before the CameraX `takePicture` call to entry into its successful `ImageProxy` callback. Includes callback scheduling. |
| `still_decode` | Entry to return of `ImageProxy.toBitmap()`. |
| `still_crop_rotate_resize` | Crop and transform preparation through creation of the upright, size-limited bitmap and recycling of the prior bitmap if replaced. CameraX crop metadata handling is included. Crop, rotation and scaling use one bitmap operation. |
| `still_grayscale` | Start of bitmap-to-Mat conversion to the end of grayscale conversion. |
| `aruco_detection` | Start of marker detection through conversion of detector output into the marker list. The first invocation can include lazy scanner initialization. |
| `wire_detection` | Start of wire segment detection through filtering and construction of the frame's wire data. |
| `pin_association_and_graph` | Start to return of circuit extraction, including pin association and graph construction. |
| `capture_to_review` | CameraX shutter command to publication of the ViewModel's review or detection-failed state. Includes preprocessing, recognition, detection checks and dispatch delays. Ends before UI rendering. |
| `ir_serialize_and_save` | Entry to return of the existing IR exporter, including JSON serialization, file write and its existing log call. |
| `ir_read_back` | Entry to return of reading the saved IR file before P8B. |
| `p8b_parse_and_validate` | P8B IR reader entry through validation completion or rejection, using the same stage callback as G6. |
| `vhdl_generate_and_save` | P8B start of VHDL generation and IR hashing through successful write of the VHDL file, using the existing G6 stage callback. |
| `approval_to_result` | Accepted **Approve** to publication of the first completed P8B outcome. Includes time on the naming screen, any failed save before a successful Confirm, and the full Confirm-to-result interval. |
| `confirm_to_result` | Accepted **Confirm** (after name validation) to publication of the first completed P8B outcome. Includes background dispatch, IR export/read-back and P8B. Ends before UI rendering. |
| `retry_to_result` | Accepted P8B retry to publication of that attempt's outcome. The retry reads the same saved IR. |

The two totals for the first result are alternate views of the same attempt. Do not add them to each other or to their component stages. The existing rolling live-preview median remains in the live section of `report.txt`. Exported timings cover the still pipeline, and the time spent saving debug images or timing reports is outside the measured intervals. The standalone G6 instrumented benchmark is unchanged and uses its own report.
