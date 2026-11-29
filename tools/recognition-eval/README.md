# P8A recognition evaluation (SRS P8A-FR-02 / FR-03)

Measures the app's still-photo pipeline — `CircuitScanner` (DICT_4X4_50) → `detectSegments` /
`relevantSegments` → `extractCircuit` → `checkDetection` / `graphProblem` — on labelled images.
The tool compiles those app source files unchanged (see `build.gradle.kts`) against desktop OpenCV.
It also takes each recognised graph through the app's own `toIrJson`, checks the IR text with P8A's own IR v1 checker
(`assertIrV1`, from `app/src/test/.../TestBoard.kt`, compiled in by path) and compares the parsed IR with the reference circuit
(gate types, gate input pins, connectivity). A valid structure alone is not counted as correct. **P8B is not used: no p8b-core class
is on this tool's class path, and the tool stops at start-up if one is.** This is P8A's independent photograph-to-IR check
(SRS P8J-FR-03). It writes each IR to `ir/` next to the report.
The run exits 0 even when an IR check fails: it is a report, not a gate (the CI job is informational). Read the section
"Image pixels -> IR JSON" of the report.

To check IR files (for example fixtures from the other subteam) with the same strict P8A checker, without P8B:
`gradle checkIr --args="a.json b.json"` (prints PASS or FAIL with the reason per file; exit 1 if any fail). It enforces P8A's identifier and
signal-name form (`node_1`, `edge_1`, `sig_<n>`), which is stricter than what P8B reads.

```
python3 -m pip install -r requirements.txt
python3 generate_synthetic.py build/synthetic                          # 30 deterministic scenes + ground truth
gradle run --args="build/report.md build/synthetic dataset/real"       # Gradle 8.x, JDK 17+
```

* `generate_synthetic.py` — renders synthetic scenes (gate types, rotations, multi-gate, 8 gates,
  lighting/quality, ambiguous wiring, wire widths, small markers) and writes `<name>.expected.json`.
* `dataset/real/` — put real photographs from the approved device (CC-01..CC-06) here with
  hand-checked `<name>.expected.json` files in the same format, `"synthetic": false`.
* `REPORT_synthetic_2026-11-03.md` — the measured report for the synthetic set at the time of SDD v0.2.
* `REPORT_synthetic_2026-11-26.md` — the same set after the 26 Nov 2026 change to the thin-line check.
* `REPORT_synthetic_2026-11-26_board-rotation.md` — 36 scenes: the same 30 plus 6 with the whole board turned 90/180/270 degrees, after gate numbering and port names were made independent of orientation (latest registered report).

Synthetic results measure the software under controlled conditions only. **They are not real-photo accuracy and not the SRS
baseline.** Recognition on real photographs was assessed separately, on printed boards with the phone: a pilot (8 of 8) and an engineering run
(40 of 40 on the first attempt) by the collector and comparator in `tools/physical-recognition/` (summarised in the main README; detailed records retained in the academic archive). That is engineering verification by Group P8, not a staff acceptance test. The recognition thresholds
(90% on the first attempt, 95% within two photographs; decision G13) are approved by Group P8.
`dataset/real/` is only the place for real photographs with hand-checked `.expected.json` files if this evaluator is to be run on them; the
printed-board evidence is not kept there.
