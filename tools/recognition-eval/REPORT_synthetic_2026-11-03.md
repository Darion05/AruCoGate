# P8A recognition evaluation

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
| Connection recall | 76.9 % (110/143) |
| Connection precision | 89.4 % (110/123) |
| Issue (unwired / contention) agreement, images | 70.0 % (21/30) |
| Complete circuit graph exact match, images | 63.3 % (19/30) |
| Detection time per image (desktop JVM) | median 44 ms, max 272 ms |

## Uncertainty indicator: OUT-port / IN-port free-end gap

A broken link wire is detected as an output port and an input port whose free ends face each other.
Smallest OUT/IN free-end gap per image (marker sides), split by whether an expected link was missed:

| Images | Gaps (sides) |
|---|---|
| Missed at least one link (7) | 0.5, 0.7, 1.1 |
| No missed link (23) | 1.8, 2.0, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.1, 6.2, 12.3, 12.7, 13.9 |

## By category

| Category | Images | Exact graph | Connection recall |
|---|---|---|---|
| ambiguous | 4 | 100.0 % (4/4) | 100.0 % (14/14) |
| wire-width | 2 | 50.0 % (1/2) | 50.0 % (3/6) |
| marker-size | 1 | 100.0 % (1/1) | 100.0 % (3/3) |
| eight-gates | 2 | 50.0 % (1/2) | 92.1 % (35/38) |
| lighting | 5 | 0.0 % (0/5) | 25.0 % (5/20) |
| multi-gate | 5 | 80.0 % (4/5) | 90.0 % (27/30) |
| orientation | 5 | 40.0 % (2/5) | 40.0 % (6/15) |
| gate-type | 6 | 100.0 % (6/6) | 100.0 % (17/17) |

## Per image

| Image | Markers exp/det/ok | Min side px | Segments | Conn exp/got/ok | Exact | Port gap (s) | Problem / issue differences | ms |
|---|---|---|---|---|---|---|---|---|
| a01_unwired_input_b | 1/1/1 | 89 | 2 | 2/2/2 | yes | 6.1 | - | 181 |
| a02_outputs_shorted | 2/2/2 | 89 | 7 | 4/4/4 | yes | - | problem: The outputs of node_1 (AND) and node_2 (OR) are wired directly together, with no gate input on that wire. | 98 |
| a03_contention_with_load | 3/3/3 | 89 | 9 | 7/7/7 | yes | 13.9 | - | 81 |
| a04_wire_passing_by | 1/1/1 | 89 | 1 | 1/1/1 | yes | - | - | 42 |
| a05_thick_wires_7px | 1/1/1 | 89 | 0 | 3/0/0 | **no** | - | missing O:node_1.Z; missing I:node_1.B; missing I:node_1.A; issues exp [] got [UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_1, UNWIRED_OUTPUT:node_1] | 46 |
| a06_thin_wires_2px | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 41 |
| a07_small_markers_45px | 1/1/1 | 44 | 3 | 3/3/3 | yes | 6.2 | - | 45 |
| e01_eight_independent | 8/8/8 | 59 | 22 | 22/22/22 | yes | 2.0 | - | 130 |
| e02_eight_pairs | 8/8/8 | 59 | 18 | 16/18/13 | **no** | 0.7 | missing L:node_2.Z>node_4.A; missing L:node_5.Z>node_7.A; missing L:node_1.Z>node_3.A; extra L:node_2.Z>node_3.A; extra O:node_5.Z; extra O:node_1.Z; extra I:node_7.A; extra I:node_4.A | 110 |
| l01_dim | 2/2/2 | 89 | 0 | 4/0/0 | **no** | - | missing O:node_2.Z; missing L:node_1.Z>node_2.A; missing I:node_1.B; missing I:node_1.A; issues exp [] got [UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_2, UNWIRED_OUTPUT:node_1, UNWIRED_OUTPUT:node_2] | 37 |
| l02_bright_low_contrast | 2/2/2 | 89 | 1 | 4/1/1 | **no** | - | missing O:node_2.Z; missing L:node_1.Z>node_2.A; missing I:node_1.B; issues exp [] got [UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_2, UNWIRED_OUTPUT:node_1, UNWIRED_OUTPUT:node_2] | 38 |
| l03_side_gradient | 2/2/2 | 89 | 1 | 4/1/1 | **no** | - | missing L:node_1.Z>node_2.A; missing I:node_1.B; missing I:node_1.A; issues exp [] got [UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_2, UNWIRED_OUTPUT:node_1] | 34 |
| l04_soft_focus | 2/2/2 | 89 | 1 | 4/1/1 | **no** | - | missing L:node_1.Z>node_2.A; missing I:node_1.B; missing I:node_1.A; issues exp [] got [UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_2, UNWIRED_OUTPUT:node_1] | 47 |
| l05_noise_jpeg | 2/2/2 | 89 | 4 | 4/4/2 | **no** | 1.1 | missing L:node_1.Z>node_2.A; missing I:node_1.B; extra O:node_1.Z; extra I:node_2.A; issues exp [] got [UNWIRED_INPUT:node_1] | 272 |
| m01_and_not | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 36 |
| m02_tree | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 36 |
| m03_fanout_input | 2/2/2 | 89 | 8 | 5/5/5 | yes | 6.1 | - | 42 |
| m04_two_outputs | 2/2/2 | 89 | 6 | 6/6/6 | yes | 1.8 | - | 39 |
| m05_chain4 | 4/4/4 | 69 | 13 | 8/11/5 | **no** | 0.5 | missing L:node_2.Z>node_3.A; missing L:node_3.Z>node_4.A; missing L:node_1.Z>node_2.A; extra O:node_3.Z; extra O:node_2.Z; extra O:node_1.Z; extra I:node_4.A; extra I:node_3.A; extra I:node_2.A | 51 |
| r01_and_rot15 | 1/1/1 | 89 | 0 | 3/0/0 | **no** | - | missing O:node_1.Z; missing I:node_1.B; missing I:node_1.A; issues exp [] got [UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_1, UNWIRED_OUTPUT:node_1] | 50 |
| r02_and_rot30 | 1/1/1 | 89 | 0 | 3/0/0 | **no** | - | missing O:node_1.Z; missing I:node_1.B; missing I:node_1.A; issues exp [] got [UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_1, UNWIRED_OUTPUT:node_1] | 40 |
| r03_and_rot45 | 1/1/1 | 89 | 0 | 3/0/0 | **no** | - | missing O:node_1.Z; missing I:node_1.B; missing I:node_1.A; issues exp [] got [UNWIRED_INPUT:node_1, UNWIRED_INPUT:node_1, UNWIRED_OUTPUT:node_1] | 44 |
| r04_and_rot90 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 45 |
| r05_and_rot180 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 38 |
| t01_and | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 46 |
| t02_or | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 38 |
| t03_not | 1/1/1 | 89 | 2 | 2/2/2 | yes | 6.1 | - | 41 |
| t04_nand | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 71 |
| t05_nor | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 39 |
| t06_xor | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 38 |
