# Device test evidence

Historical on-device debug-build checks of 27 November 2026. These are not newly executed tests or formal acceptance. The preflight reports airplane mode off; no claim of offline operation is made for these runs.

| Run (UTC identifier) | Recorded outcome | JSON | Screenshots |
|---|---|---|---:|
| 20261127T052338Z-preflight | [PASS](20261127T052338Z-preflight/result.md) | [JSON](20261127T052338Z-preflight/result.json) | 0 |
| 20261127T052340Z-tcint07-a | [PASS](20261127T052340Z-tcint07-a/result.md) | [JSON](20261127T052340Z-tcint07-a/result.json) | 2 |
| 20261127T053129Z-tcint07-b | [FAIL](20261127T053129Z-tcint07-b/result.md) | [JSON](20261127T053129Z-tcint07-b/result.json) | 3 |
| 20261127T053314Z-p8a03 | [FAIL](20261127T053314Z-p8a03/result.md) | [JSON](20261127T053314Z-p8a03/result.json) | 2 |
| 20261127T053715Z-p8a03 | [PASS](20261127T053715Z-p8a03/result.md) | [JSON](20261127T053715Z-p8a03/result.json) | 1 |
| 20261127T054236Z-tcint07-a | [PASS](20261127T054236Z-tcint07-a/result.md) | [JSON](20261127T054236Z-tcint07-a/result.json) | 2 |
| 20261127T054330Z-tcint07-b | [PASS](20261127T054330Z-tcint07-b/result.md) | [JSON](20261127T054330Z-tcint07-b/result.json) | 3 |
| 20261127T054512Z-p8a04 | [PASS](20261127T054512Z-p8a04/result.md) | [JSON](20261127T054512Z-p8a04/result.json) | 3 |
| 20261127T054637Z-p8a05-faulty | [FAIL](20261127T054637Z-p8a05-faulty/result.md) | [JSON](20261127T054637Z-p8a05-faulty/result.json) | 2 |
| 20261127T055252Z-p8a05-after | [FAIL](20261127T055252Z-p8a05-after/result.md) | [JSON](20261127T055252Z-p8a05-after/result.json) | 0 |
| 20261127T055252Z-permission | [PASS (manual item pending)](20261127T055252Z-permission/result.md) | [JSON](20261127T055252Z-permission/result.json) | 3 |
| 20261127T055316Z-tcint07-d | [FAIL](20261127T055316Z-tcint07-d/result.md) | [JSON](20261127T055316Z-tcint07-d/result.json) | 0 |
| 20261127T055537Z-tcint07-d | [PASS](20261127T055537Z-tcint07-d/result.md) | [JSON](20261127T055537Z-tcint07-d/result.json) | 0 |
| 20261127T055648Z-p8a05-faulty | [FAIL](20261127T055648Z-p8a05-faulty/result.md) | [JSON](20261127T055648Z-p8a05-faulty/result.json) | 1 |
| 20261127T055722Z-p8a05-after | [FAIL](20261127T055722Z-p8a05-after/result.md) | [JSON](20261127T055722Z-p8a05-after/result.json) | 0 |
| 20261127T055723Z-tcint07-d | [PASS](20261127T055723Z-tcint07-d/result.md) | [JSON](20261127T055723Z-tcint07-d/result.json) | 0 |
| 20261127T055915Z-p8a05-faulty | [PASS](20261127T055915Z-p8a05-faulty/result.md) | [JSON](20261127T055915Z-p8a05-faulty/result.json) | 2 |
| 20261127T060112Z-p8a05-after | [FAIL](20261127T060112Z-p8a05-after/result.md) | [JSON](20261127T060112Z-p8a05-after/result.json) | 0 |

## Corrected photograph (TC-P8A-05)
The final faulty-board review on 27 November at 05:59:15 UTC shows the missing connection and the retake; the corrected C08 image is supported by the separate collector session [tc-p8a-05b](tc-p8a-05b/results.csv), [pin-level comparison](tc-p8a-05b/cases/C08/attempt-01/comparison.json) and [captured IR](tc-p8a-05b/cases/C08/attempt-01/raw/20261127_020104/ir.json). The three earlier corrected-photo automated checks reported no collector decision and remain in the public record; the successful separate collector result must not overwrite them. The separate collector session was incomplete by design for this specific check, not a 40-board recognition run.

## Publication notes

- All 18 recorded runs retain both the Markdown and JSON outcome, including failures and observations.
- 24 screenshots were visually screened and copied with their original status-bar redactions and matching Git blob hashes. The older debug build may show developer controls and the old application name. These are historical evidence, not screenshots of the final signed release.
- The screenshot `20261127T053715Z-p8a03/unapproved_marker_screen.png` could not be retrieved as a complete binary through the current connection. The corresponding result report and other screenshot remain available. A visually reviewed chat-uploaded copy was available, but its Git blob hash differs from the original; it was not substituted. No replacement image was created.
- Raw device logs and installed-app lists are excluded. No extra device-identifying information was added.
- Camera permission check includes the OpenCV load-failure item left for manual inspection. TC-INT-07 C was not executed as an integrated device test.
