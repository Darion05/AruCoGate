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

## Scope and limitations

- Synthetic scenes, physical recognition, offline reference-circuit verification and release regression are separate evidence categories. The physical pilot reuses eight arrangements from the engineering set; it is not an independent arrangement sample.
- Engineering recognition is pre-acceptance verification; manager confirmation was outstanding in the source record.
- The captured-IR report retains rejected inputs and other unsuccessful checks. Some auxiliary files referenced by the historical reports are not yet included in this public collection.
- The final release report distinguishes team-reported outcomes from repository checks and inferences. Its underlying local logs, APK and screenshots were not attached to that original record.
- The timing benchmarks retain their original measurement-only status; no new acceptance threshold is asserted here.
- Historical observations and version names refer to the original project repository, not to the history of this public mirror.

## Publication notes

The engineering recognition summary omits three fields containing internal approval correspondence and its chat attribution. Classification, thresholds, dataset hash, manager-confirmation status and measured results are retained. The release report replaces its private baseline commit identifier with a placeholder and clarifies the repository reference. Other records in this initial collection are copied as supplied, with their measurements and conclusions unchanged.

This initial collection does not include raw device system logs, installed-app lists, private academic submissions, screenshots or the remaining individual test artifacts. The original evidence remains unchanged in the private project repository. Further evidence requires individual privacy screening before publication.
