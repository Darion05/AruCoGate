# P8A recognition evaluation

Pipeline: CircuitScanner (DICT_4X4_50) -> detectSegments/relevantSegments -> extractCircuit -> checkDetection/graphProblem,
compiled from app/src/main/java and run with desktop OpenCV (org.openpnp:opencv 4.9.0-0; the app uses OpenCV 4.14 for Android).

Images: 36 (36 synthetic, 0 real). **All images are synthetic: these figures do not measure real-photo accuracy (SRS FR-02/FR-03 remain unverified on real photographs).**

## Summary

| Metric | Value |
|---|---|
| Marker detection recall (correct ID at expected position) | 100.0 % (81/81) |
| Marker detection precision | 100.0 % (81/81) |
| Gate classification accuracy (of position-matched markers) | 100.0 % (81/81) |
| Max orientation error | 1.29 deg |
| Connection recall | 100.0 % (188/188) |
| Connection precision | 100.0 % (188/188) |
| Issue (unwired / contention) agreement, images | 100.0 % (36/36) |
| Complete circuit graph exact match, images | 100.0 % (36/36) |
| Detection time per image (desktop JVM) | median 27 ms, max 78 ms |

## Image pixels -> IR JSON (no P8B)

Each scene's recognised graph is serialised with the app's own `toIrJson`; the JSON text is checked with P8A's own IR v1 checker
(`assertIrV1`) and then compared, from the parsed JSON, with the scene's reference circuit (gate types, gate input pins, connectivity).
Structural validity alone is not counted as correct. **Synthetic scenes only: this is not real-photo accuracy.**
No p8b-core class is on this tool's class path (checked at start-up).

| Measure | Value |
|---|---|
| Scenes whose reference circuit is exportable (IR expected) | 35 |
| IR produced | 35 of 35 |
| IR v1 structure check passed | 35 of 35 |
| IR matches the reference circuit | 35 of 35 |
| **Pixels -> IR passed (produced, structure OK, matches reference)** | **35 of 35** |
| Excluded: reference has a blocking issue, export must be blocked | 1 (blocked as expected: 1) |

Excluded scenes:

- a02_outputs_shorted: reference has a blocking issue (CONTENTION_NO_LOAD); export must be blocked; export blocked by the app: yes

## Uncertainty indicator: OUT-port / IN-port free-end gap

A broken link wire is detected as an output port and an input port whose free ends face each other.
Smallest OUT/IN free-end gap per image (marker sides), split by whether an expected link was missed:

| Images | Gaps (sides) |
|---|---|
| Missed at least one link (0) | - |
| No missed link (36) | 1.8, 2.0, 3.2, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.2, 6.2, 11.1, 11.1, 11.1, 11.2, 12.3, 12.3, 12.3, 12.3, 12.3, 12.3, 12.7, 12.7, 12.7, 12.7, 13.9 |

## By category

| Category | Images | Exact graph | Connection recall |
|---|---|---|---|
| ambiguous | 4 | 100.0 % (4/4) | 100.0 % (14/14) |
| wire-width | 2 | 100.0 % (2/2) | 100.0 % (6/6) |
| marker-size | 1 | 100.0 % (1/1) | 100.0 % (3/3) |
| eight-gates | 2 | 100.0 % (2/2) | 100.0 % (38/38) |
| lighting | 5 | 100.0 % (5/5) | 100.0 % (20/20) |
| multi-gate | 5 | 100.0 % (5/5) | 100.0 % (30/30) |
| board-rotation | 6 | 100.0 % (6/6) | 100.0 % (45/45) |
| orientation | 5 | 100.0 % (5/5) | 100.0 % (15/15) |
| gate-type | 6 | 100.0 % (6/6) | 100.0 % (17/17) |

## Per image

| Image | Markers exp/det/ok | Min side px | Segments | Conn exp/got/ok | Exact | Port gap (s) | Problem / issue differences | ms |
|---|---|---|---|---|---|---|---|---|
| a01_unwired_input_b | 1/1/1 | 89 | 2 | 2/2/2 | yes | 6.1 | - | 73 |
| a02_outputs_shorted | 2/2/2 | 89 | 7 | 4/4/4 | yes | - | problem: The outputs of node_1 (AND) and node_2 (OR) are wired directly together, with no gate input on that wire. | 37 |
| a03_contention_with_load | 3/3/3 | 89 | 9 | 7/7/7 | yes | 13.9 | - | 39 |
| a04_wire_passing_by | 1/1/1 | 89 | 1 | 1/1/1 | yes | - | - | 29 |
| a05_thick_wires_7px | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.2 | - | 25 |
| a06_thin_wires_2px | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 25 |
| a07_small_markers_45px | 1/1/1 | 44 | 3 | 3/3/3 | yes | 6.2 | - | 25 |
| e01_eight_independent | 8/8/8 | 59 | 23 | 22/22/22 | yes | 2.0 | - | 52 |
| e02_eight_pairs | 8/8/8 | 59 | 16 | 16/16/16 | yes | 3.2 | - | 57 |
| l01_dim | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 26 |
| l02_bright_low_contrast | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 26 |
| l03_side_gradient | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 27 |
| l04_soft_focus | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 27 |
| l05_noise_jpeg | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 78 |
| m01_and_not | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 25 |
| m02_tree | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 27 |
| m03_fanout_input | 2/2/2 | 89 | 8 | 5/5/5 | yes | 6.1 | - | 26 |
| m04_two_outputs | 2/2/2 | 89 | 6 | 6/6/6 | yes | 1.8 | - | 26 |
| m05_chain4 | 4/4/4 | 69 | 12 | 8/8/8 | yes | 11.2 | - | 32 |
| q01_chain4_turn90 | 4/4/4 | 69 | 12 | 8/8/8 | yes | 11.1 | - | 38 |
| q02_chain4_turn180 | 4/4/4 | 69 | 12 | 8/8/8 | yes | 11.1 | - | 39 |
| q03_chain4_turn270 | 4/4/4 | 69 | 12 | 8/8/8 | yes | 11.1 | - | 38 |
| q04_tree_turn90 | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 34 |
| q05_tree_turn180 | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 39 |
| q06_tree_turn270 | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 37 |
| r01_and_rot15 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 35 |
| r02_and_rot30 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 25 |
| r03_and_rot45 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 25 |
| r04_and_rot90 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 25 |
| r05_and_rot180 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 22 |
| t01_and | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 23 |
| t02_or | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 24 |
| t03_not | 1/1/1 | 89 | 2 | 2/2/2 | yes | 6.1 | - | 23 |
| t04_nand | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 28 |
| t05_nor | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 31 |
| t06_xor | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 26 |
