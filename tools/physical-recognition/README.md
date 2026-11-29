# Physical recognition testing

Use an installed AruCoGate debug build on an authorised Android test device. Set up the board under CC-01–CC-06. The collector uses ADB to read exports after you save them on the phone. It keeps raw copies and records the installed APK fingerprint, device, Git build commit you supply, reference dataset, and operator observations.

## Start or resume

From PowerShell, an exploratory device run for C03 is below. The execution-policy flag applies to the child process and leaves the machine setting alone.

~~~powershell
# Run from the repository root
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\physical-recognition\collect.ps1 -Mode physical -Session device-check -BuildCommit YOUR_TESTED_BUILD_COMMIT -Case C03
~~~

Reuse the command and session name to resume. Omit the case filter to walk the entire selected dataset. Context and summaries retain all planned cases. Specify -Serial if several matching phones are connected, and -Adb or -Python if discovery needs an executable path. The launcher supports PowerShell on Windows and Python 3.9 or later. Automatic image geometry uses PyMuPDF in that Python environment. Use -EvidenceRoot to change the default location outside the checkout.

For each prompt:

1. Position the named sheet and prepare the board in the collector before pressing the shutter. Developer mode must be switched on **before** you photograph the circuit: on the capture screen, close the tips card, then hold the information (ⓘ) icon for 5 seconds until "Developer mode enabled" appears. The **Save debug files** and **Save timing report** controls, and the timing data behind the report, exist only for captures taken while it is on. It switches off when the app is restarted. Capture one photograph.
2. Review the detected gates, physical ports and connected pins. Tap **Save debug files**, including when detection fails, and wait for the toast.
3. If you independently approve the review, keep the app's prefilled entity name, tap **Confirm**, and tap **Save timing report** when the result appears. The collector labels the evidence by case and attempt and links the reports by capture ID. Save each result you intend to retain before a P8B retry. A P8B retry belongs to the same photograph.
4. Continue in PowerShell. Enter **y** if you observed that the environmental capture conditions were met, **d** for a deviation, or press **Enter** if unsure. Add notes after y or d if needed. The collector checks marker size and establishes the physical mapping automatically. If the geometry needs review, use the printed layout, overlay and endpoint coordinates to verify a complete proposal, enter a mapping, or defer. When several different new captures appear, select the intended one and record any extra photograph or other procedural deviation.

Capture conditions are operator observations. Record uneven light, shadows, glare, excluded content, a nonparallel or unsharp capture, and other procedural deviations as observed. A missing bundle stays pending. If a photograph reached detection and the app could not save a bundle, the collector can record the observed detection failure and your description. An unconfirmed or untaken photograph is a procedure issue. Resume a pending collection using the same captured photo, or use n if you have yet to press the shutter. If evidence or procedure cannot be resolved, retain the attempt and refer it for adjudication.

The mapper recovers oriented marker corners from the still PNGs and the marker positions in the report. It fits a projective transform from the printed reference, including under rotation and perspective. It assigns port identities by endpoint location, without using generated port direction, IR edges, or connectivity from the report. The comparer then checks gate type, port direction, exact pin assignments and electrical nets against that fixed mapping. Close competing endpoints, unstable gate numbering and incomplete or inconsistent geometry go to manual review.

The numeric part of CC-05 uses the shortest recovered edge across all detected marker outlines. The report's side values are means and cannot by themselves establish a pass. The minimum is 40 px after resizing. Clearly smaller markers are recorded as a procedure deviation. Borderline or unavailable sizes leave an otherwise correct procedure unverified. Photograph setup and the other capture conditions remain operator observations.

The collector never taps Approve. A generated VHDL file is separate from the recognition result.

## Pilot, engineering and formal runs

Use a separately reviewed pilot reference JSON using the schema in [the C01–C40 reference](reference/c01-c40.json), with its own cases and source. For automatic correspondence, include each marker ID, center, side and clockwise angle, and the physical endpoint of each external port. Use the same reference coordinate frame for every point on a board. A separate print source and distinct case labels make the provenance clear.

~~~powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\physical-recognition\collect.ps1 -Mode pilot -Session pilot-01 -BuildCommit YOUR_TESTED_BUILD_COMMIT -References 'C:\path\to\pilot-reference.json'
~~~

For the eight-case pilot using the existing prints, pass `-ReusePrintedPilot` in pilot mode and take fresh photos. The collector uses one board per gate count and records the overlap with the formal set.

Use `-Mode engineering -EngineeringEndorsement <file>` for pre-acceptance verification of all 40 boards. The local endorsement file binds the reviewed dataset, session name and frozen technical thresholds. It records outstanding manager confirmation.

Add `-WatchDebug` to an engineering run to confirm the shared setup once and advance on complete debug exports. Check framing, angle and sharpness on every photo. Press **d** before saving a deviation, or **q** to suspend. Reuse the session name to resume or review saved attempts.

Review the [C01–C40 reference table and net lists](reference/REVIEW.md) and obtain the formal threshold decision after the separate pilot. When those steps are complete, create a local approval-record JSON outside the repo with these fields, using the existing project records:

| Field | Value |
|---|---|
| dataset_sha256 | SHA-256 of the reviewed reference JSON |
| reference_review_record | Identifier or path to the record reviewing that dataset |
| threshold_approval_record | Identifier or path to the recorded approval after the separate pilot |
| first_attempt_threshold_pct | Approved numeric first-attempt percentage |
| cumulative_threshold_pct | Approved numeric cumulative percentage |

~~~powershell
Get-FileHash .\tools\physical-recognition\reference\c01-c40.json -Algorithm SHA256
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\physical-recognition\collect.ps1 -Mode formal -Session formal-01 -BuildCommit YOUR_TESTED_BUILD_COMMIT -FormalApproval 'C:\path\to\formal-approval.json'
~~~

Pass -References if the project reviews and approves a corrected JSON revision. Use its hash. The collector checks that the supplied record references the selected dataset. Review and approval come from the project process.

For P8A-FR-02, the first photograph stays in the results. A second is offered only after a recorded incorrect recognition or detection failure under confirmed conditions. An unresolved comparison or procedure issue pauses that case. The formal denominator is 40 for each rate. The first rate appears once all first attempts are resolved. The cumulative rate appears once all eligible second attempts are resolved. A partial session reports progress and outstanding work. Timing and recognition outputs make no automatic acceptance decision.

## Evidence and verification

The default root is $env:USERPROFILE\AruCoGate-Test-Evidence. Under it, the collector uses physical, pilot, engineering, or formal, then the session name. Keep utility-verification records and G6 performance benchmark exports in their own external folders. The reference JSON and review table live in source. Preserve debug bundles, notes and comparisons in the session. Keep raw device data out of Git.

- session.json and reference.json capture the tested configuration. APK bytes are compared with the local debug APK if available. Git build provenance is the commit you supplied.
- cases/<case>/attempt-01 and attempt-02 hold the plan, linked capture ID, raw exports and versioned notes/comparisons. The comparison records the proposed and applied mappings, oriented corners, shortest-side assessment, fitted transform and endpoint residuals or review reasons. Result reports are associated by capture ID and result attempt. Multiple identical saves contribute one timing sample. Available generated VHDL is copied when its new filename can be located uniquely through the debuggable package. Other output can be exported from the app if needed.
- results.csv is the incremental attempt view. recognition-summary.json shows the denominator, pending cases and any resolved rates. These derived files are regenerated from attempt evidence on resume.
- timing.csv uses the existing device timing aggregator for overall, circuit, gate count and recognition-outcome groups. It reports per-stage count, minimum, mean, median, p95 and maximum in ms. Failed recognition includes incorrect recognition and detection failure with confirmed conditions. Unknown and deviating captures may contribute to overall timing if they have useful data. Approval-to-result appears as its own stage and includes naming time. timing-notes.txt identifies unusable or conflicting timing records.

Run the targeted utility tests with:

~~~powershell
# Run from the repository root
python -B -m unittest discover -s .\tools\physical-recognition -v
~~~

If the Python alias is unavailable on this machine, use:

~~~powershell
& "$env:LOCALAPPDATA\Python\pythoncore-3.15-64\python.exe" -B -m unittest discover -s .\tools\physical-recognition -v
~~~

For a single exported IR or review bundle, use the comparator:

~~~powershell
python -B .\tools\physical-recognition\compare_ir.py .\tools\physical-recognition\reference\c01-c40.json C08 'C:\path\to\review-bundle' --physical-map 'C:\path\to\verified-map.json'
~~~

A map pairs each reference vertex with an observed IR vertex, for example {"G1":"node_1","I1":"PORT:in_a","O1":"PORT:out_z"}. Omit the map to use automatic geometry for a full review export. An IR-only input uses structural comparison and has no marker-size or endpoint measurements. The exit codes are 0 for correct, 1 for incorrect or detection failure, and 2 for a pending review or input error.
