# Remaining device checks and evidence export

Everything here runs on your Windows PC with the phone on USB (debug build installed, USB debugging on). Run the commands
from the repository root in PowerShell. The scripts only read the phone and write new folders under
`%USERPROFILE%\AruCoGate-Test-Evidence\device-checks`; nothing existing is changed.

## 1. Device checks (one command)

The tools are included in this source snapshot. Run from the repository root.

Print `tools\device-checks\unapproved_marker_id7.png` once (black square about 3 cm wide; `make_unapproved_marker.py` regenerates it), then:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\device-checks\device-checks.ps1
```

`-Check All` (the default) walks through, in order, and tells you what to do at each prompt (Enter to go on, `s` to skip):

| Step | What you do | What the script checks by itself |
|---|---|---|
| Preflight | nothing | model, Android, debuggable build, APK hash, airplane mode, files saved in the app |
| TC-INT-07 A | printed C01: photo, Approve, stop on the naming screen | taps Confirm itself; result text, GHDL-not-run notice, one new circuit file and one new .vhd, no GHDL process, frame statistics and ANR/crash log (PR-04), then simulates the phone's VHDL on your PC if `ghdl` is on the PATH |
| TC-INT-07 B | same board, one wire to pin B covered with paper; photo; tick "Export anyway"; Approve with warnings; stop on the naming screen | review warning, "Circuit not accepted", rule VR-04, corrective action, circuit file saved, **no** .vhd written, same PR-04 measurements |
| TC-P8A-03 | one photo with no markers, one of the printed ID 7 marker | exact rejection messages, retake prompt, no file written |
| TC-P8A-04 | printed C01: photo, stop on the review screen; answer one y/n about the overlay | Reject (Retake) returns to capture; the app's `ir` folder is unchanged; screenshots saved |
| TC-P8A-05 | part 1 (script): board C08, paper over the wire it names, photo, stop on review; the script taps Retake. Part 2 (collector): remove the paper, photograph again | part 1: the review shows fewer items than the reference, warns of the unwired input, Reject writes no file. Part 2: the collector's pin-level comparison of the corrected photo (its attempt 1) is "correct", and still no file was saved |
| Camera permission | nothing | revokes the permission, launches, taps "Don't allow", checks the explanation, action and settings button, no crash, then grants it again and checks recovery |
| TC-INT-07 D | nothing | pulls the installed APK entries (no GHDL file or bare executable), package list, and reads the process watches from the earlier checks |

Single checks: `-Check TcInt07A, TcInt07B`, `-Check Permission`, and so on (`Preflight`, `TcInt07A`, `TcInt07B`, `TcInt07D`,
`P8A03`, `P8A04`, `P8A05`, `Permission`). Text below the fold is read by scrolling the screen. `-Case C08` overrides the board. `-BuildCommit` has a historical default; pass the actual source revision used for the installed APK.

Each run leaves `result.md` / `result.json` (lines marked PASS, FAIL, OBSERVED or MANUAL), screenshots, UI text, logs and the
files pulled from the phone. OpenCV load failure cannot be induced on a phone; it is recorded as inspected only.
PR-04: the SRS gives no frame or time limit, so the frame statistics are reported as measurements, not as a pass limit.

## 2. Export the evidence package

Includes the pilot and engineering sessions (text only: IRs, reports, comparisons, summaries, timing tables), the replay, the
device checks (with their first-screen screenshots) and any G6 report it finds. It leaves out photographs, PDFs and duplicates, and prints
what it left out.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\physical-recognition\export-evidence.ps1 -PullFromDevice
```

- G6: it searches the evidence root, the repository, Downloads, Desktop, Documents and `C:\CodexWorkspace` / `C:\ClaudeWorkspace`
  for the benchmark report (title line "G6 timing benchmark for SRS PR-05"). If you saved it elsewhere add
  `-G6 C:\path\report.txt` or `-G6Search C:\folder`. `-PullFromDevice` also reads the reports still on the phone
  (`files/g6_timing`) and the saved circuit and VHDL files.
- Read `INDEX.md` in the package: it says if no G6 report was found.
- Keep evidence outside the repository. Do not use `-StageInRepo` for public publication: raw device evidence can contain personal data.

## 3. Verify the collected IR and VHDL

`python tools/ir-verify/verify_ir_set.py --evidence <package>\evidence --saved-ir <package>\device-private --out <folder>` (see
`tools/ir-verify/README.md`): every captured IR through the P8B core, GHDL analysis and elaboration, an exhaustive simulation, and a check
that the IR is functionally the reference circuit. The circuit files the app saved on Confirm (the TC-P8A-06 files) and the .vhd files it
generated are verified as well. The decision column uses the latest comparison revision, so the mapping-v2 replay is respected.
