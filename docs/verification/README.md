# Verification evidence

Selected historical verification records for AruCoGate, collected 26–28 November 2026. These are public copies, not newly executed tests, and do not change the SRS, test outcomes or acceptance status.

| Evidence | Record |
|---|---|
| Synthetic recognition | [36 synthetic scenes](recognition/synthetic-pixels-to-ir.md) |
| Printed-board recognition | [40-board engineering session](recognition/engineering/recognition-summary.json), [8-board pilot](recognition/pilot/recognition-summary.json) |
| Recognition timings | [Engineering](performance/engineering/timing.csv), [Pilot](performance/pilot/timing.csv) |
| P8B validation and HDL export timing | [26 November G6 benchmark](performance/g6/device-20261126T102511Z.txt), [27 November G6 benchmark](performance/g6/device-20261127T004502Z.txt) |
| GHDL | [Reference C01–C40](ghdl/reference-c01-c40/results.md), [Captured IR verification](ghdl/captured-ir/results.md) |
| Release | [Final regression and signed-release report](release-verification/README.md) |

## Additional device and integration evidence

- [Device test execution records and screenshots](device-tests/README.md).
- [Engineering per-circuit results](recognition/engineering/results.csv) and [pilot per-circuit results](recognition/pilot/results.csv). The individual case directories contain captured IR, pin-level comparison and capture reports. Some auxiliary files are not published.
- [TC-INT-04 compile outcomes](ghdl/tc-int-04/compile-results.txt), [structure checks](ghdl/tc-int-04/structure-check.txt) and [negative control](ghdl/tc-int-04/structure-check-negative-control.txt).
- [P8B branch fixture outcomes](ghdl/p8b-branch-fixtures/results.md), [captured-IR harness output](ghdl/captured-ir/harness-verify.txt) and [reference negative control](ghdl/reference-c01-c40/negative-control/result.txt).

- [Earlier recognition replay and capture attestation](recognition/engineering/replays/README.md): 36 cases resolved and 4 pending manual review before the mapping revision; the same photographs were subsequently resolved without retakes.
- [Initial GHDL records](ghdl/initial-verification/) and [captured-IR negative control](ghdl/captured-ir/negative-control/).

## Circuit artifacts

- [Reference verification method and complete C01–C40 artifacts](ghdl/reference-c01-c40/README.md), including reference-derived IR, VHDL, harness records, testbenches, simulation logs and negative control.
- [Engineering captured IR cases](recognition/engineering/cases/) and [pilot captured IR and generated VHDL](recognition/pilot/cases/).
- [Saved circuit IR](device-tests/saved-circuits/ir/) and [saved VHDL](device-tests/saved-circuits/vhdl/), including historical rejected or superseded inputs. These are test artifacts, not application source files.
- [Captured-IR verification method and limitations](ghdl/captured-ir/README.md).
- [P8A/P8B independent testability](independent-testability/README.md).

## Scope and limitations

- Synthetic scenes, physical recognition, offline reference-circuit verification and release regression are separate evidence categories. The physical pilot reuses eight arrangements from the engineering set; it is not an independent arrangement sample.
- Engineering recognition is pre-acceptance verification; manager confirmation was outstanding in the source record.
- The captured-IR report retains rejected inputs and other unsuccessful checks. Some auxiliary files referenced by the historical reports are not yet included in this public collection.
- The final release report distinguishes team-reported outcomes from repository checks and inferences. Its underlying local logs, APK and screenshots were not attached to that original record.
- The timing benchmarks retain their original measurement-only status; no new acceptance threshold is asserted here.
- Historical observations and version names refer to the original project repository, not to the history of this public mirror.

## Publication notes

The engineering recognition summary omits three fields containing internal approval correspondence and its chat attribution. Classification, thresholds, dataset hash, manager-confirmation status and measured results are retained. The release report replaces its private baseline commit identifier with a placeholder and clarifies the repository reference. Historical method and capture reports omit private commit or branch identifiers and clarify references to the original project. The previous recognition summary also omits the same three internal correspondence fields as the current summary. The published measurements and conclusions are unchanged. This is a selected, partially migrated collection, not a complete mirror of every original record.

This public collection excludes raw device system logs, installed-app lists and private academic submissions. Some individual artifacts are still absent. See the device evidence index for screenshot coverage and the subsequent upload of the previously missing image. The original evidence remains unchanged in the private project repository. Further evidence requires individual privacy screening before publication.
