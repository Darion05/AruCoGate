# P8A recognition evaluation

> Registered 26 Nov 2026, after the change to `keepThinDarkLines` in `WireDetect.kt` (look for the line's darkest pixel first,
> then for lighter paper on both sides at several distances). Run in a Linux container with JDK 21, Gradle 8.14.3 and
> desktop OpenCV 4.9.0 (`org.openpnp:opencv 4.9.0-0`); the scenes were generated with Python OpenCV 5.1.0. The same scenes
> with the previous code gave the figures of `REPORT_synthetic_2026-11-03.md` again (63.3 % exact). Synthetic only: not
> real-photo accuracy.

Pipeline: CircuitScanner (DICT_4X4_50) -> detectSegments/relevantSegments -> extractCircuit -> checkDetection/graphProblem,
compiled from app/src/main/java and run with desktop OpenCV (org.openpnp:opencv 4.9.0-0; the app uses OpenCV 4.14 for Android).

Images: 30 (30 synthetic, 0 real). **All images are synthetic: these figures do not measure real-photo accuracy (SRS FR-02/FR-03 remain unverified on real photographs).**

## Summary

| Metric | Value |
|---|---|
| Marker detection recall (correct ID at expected position) | 100.0 % (60/60) |
| Marker detection precision | 100.0 % (60/60) |
| Gate classification accuracy (of position-matched markers) | 100.0 % (60/60) |
| Max orientation error | 1.29 deg |
| Connection recall | 97.9 % (140/143) |
| Connection precision | 97.2 % (140/144) |
| Issue (unwired / contention) agreement, images | 100.0 % (30/30) |
| Complete circuit graph exact match, images | 93.3 % (28/30) |
| Detection time per image (desktop JVM) | median 44 ms, max 135 ms |

## Uncertainty indicator: OUT-port / IN-port free-end gap

A broken link wire is detected as an output port and an input port whose free ends face each other.
Smallest OUT/IN free-end gap per image (marker sides), split by whether an expected link was missed:

| Images | Gaps (sides) |
|---|---|
| Missed at least one link (2) | 1.0, 3.2 |
| No missed link (28) | 1.8, 2.0, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.2, 11.1, 12.3, 12.3, 12.3, 12.3, 12.3, 12.7, 13.9 |

## By category

| Category | Images | Exact graph | Connection recall |
|---|---|---|---|
| ambiguous | 4 | 100.0 % (4/4) | 100.0 % (14/14) |
| wire-width | 2 | 100.0 % (2/2) | 100.0 % (6/6) |
| marker-size | 1 | 100.0 % (1/1) | 100.0 % (3/3) |
| eight-gates | 2 | 50.0 % (1/2) | 94.7 % (36/38) |
| lighting | 5 | 80.0 % (4/5) | 95.0 % (19/20) |
| multi-gate | 5 | 100.0 % (5/5) | 100.0 % (30/30) |
| orientation | 5 | 100.0 % (5/5) | 100.0 % (15/15) |
| gate-type | 6 | 100.0 % (6/6) | 100.0 % (17/17) |

## Per image

| Image | Markers exp/det/ok | Min side px | Segments | Conn exp/got/ok | Exact | Port gap (s) | Problem / issue differences | ms |
|---|---|---|---|---|---|---|---|---|
| a01_unwired_input_b | 1/1/1 | 89 | 2 | 2/2/2 | yes | 6.1 | - | 92 |
| a02_outputs_shorted | 2/2/2 | 89 | 7 | 4/4/4 | yes | - | problem: The outputs of node_1 (AND) and node_2 (OR) are wired directly together, with no gate input on that wire. | 45 |
| a03_contention_with_load | 3/3/3 | 89 | 9 | 7/7/7 | yes | 13.9 | - | 46 |
| a04_wire_passing_by | 1/1/1 | 89 | 1 | 1/1/1 | yes | - | - | 43 |
| a05_thick_wires_7px | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 42 |
| a06_thin_wires_2px | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 39 |
| a07_small_markers_45px | 1/1/1 | 44 | 3 | 3/3/3 | yes | 6.2 | - | 40 |
| e01_eight_independent | 8/8/8 | 59 | 22 | 22/22/22 | yes | 2.0 | - | 70 |
| e02_eight_pairs | 8/8/8 | 59 | 16 | 16/16/14 | **no** | 3.2 | missing L:node_2.Z>node_4.A; missing L:node_1.Z>node_3.A; extra L:node_2.Z>node_3.A; extra L:node_1.Z>node_4.A | 65 |
| l01_dim | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 41 |
| l02_bright_low_contrast | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 34 |
| l03_side_gradient | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 39 |
| l04_soft_focus | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 34 |
| l05_noise_jpeg | 2/2/2 | 89 | 5 | 4/5/3 | **no** | 1.0 | missing L:node_1.Z>node_2.A; extra O:node_1.Z; extra I:node_2.A | 135 |
| m01_and_not | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 46 |
| m02_tree | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 45 |
| m03_fanout_input | 2/2/2 | 89 | 8 | 5/5/5 | yes | 6.1 | - | 43 |
| m04_two_outputs | 2/2/2 | 89 | 6 | 6/6/6 | yes | 1.8 | - | 36 |
| m05_chain4 | 4/4/4 | 69 | 12 | 8/8/8 | yes | 11.1 | - | 40 |
| r01_and_rot15 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 34 |
| r02_and_rot30 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 36 |
| r03_and_rot45 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 43 |
| r04_and_rot90 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 38 |
| r05_and_rot180 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 48 |
| t01_and | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 46 |
| t02_or | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 44 |
| t03_not | 1/1/1 | 89 | 2 | 2/2/2 | yes | 6.1 | - | 47 |
| t04_nand | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 49 |
| t05_nor | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 47 |
| t06_xor | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 45 |
