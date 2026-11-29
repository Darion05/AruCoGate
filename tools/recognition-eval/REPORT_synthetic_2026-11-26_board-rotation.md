<!-- Measured with tools/recognition-eval on 36 synthetic scenes: the 30 scenes of generate_synthetic.py as it was (images
     regenerated in this run with Python cv2 5.1.0 and checked to be byte-identical to the 30 scenes generated at commit
     e172b96 in the same environment) plus 6 board-rotation scenes (m05_chain4 and m02_tree with the whole picture turned
     90, 180 and 270 degrees). Evaluated with desktop OpenCV 4.9 (Java), JDK 17.
     Comparison, all run in this environment and not taken from earlier reports:
       - code at e172b96 on the original 30 scenes: 141/143 connections (98.6 %), 29/30 exact graphs;
       - code at e172b96 on these 36 scenes: 156/188 connections (83.0 %), 29/36 exact graphs, all 6 rotated scenes fail;
       - this code on these 36 scenes: 188/188 connections, 36/36 exact graphs (below).
     The registered REPORT_synthetic_2026-11-26.md, made in another environment, shows 140/143 (97.9 %) and 28/30 for the
     original 30 scenes, so it is not identical to the e172b96 run above; the two environments were not compared further.
     Synthetic images, not real-photo accuracy. -->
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
| Detection time per image (desktop JVM) | median 35 ms, max 94 ms |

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
| a01_unwired_input_b | 1/1/1 | 89 | 2 | 2/2/2 | yes | 6.1 | - | 92 |
| a02_outputs_shorted | 2/2/2 | 89 | 7 | 4/4/4 | yes | - | problem: The outputs of node_1 (AND) and node_2 (OR) are wired directly together, with no gate input on that wire. | 41 |
| a03_contention_with_load | 3/3/3 | 89 | 9 | 7/7/7 | yes | 13.9 | - | 44 |
| a04_wire_passing_by | 1/1/1 | 89 | 1 | 1/1/1 | yes | - | - | 34 |
| a05_thick_wires_7px | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.2 | - | 28 |
| a06_thin_wires_2px | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 28 |
| a07_small_markers_45px | 1/1/1 | 44 | 3 | 3/3/3 | yes | 6.2 | - | 32 |
| e01_eight_independent | 8/8/8 | 59 | 23 | 22/22/22 | yes | 2.0 | - | 63 |
| e02_eight_pairs | 8/8/8 | 59 | 16 | 16/16/16 | yes | 3.2 | - | 82 |
| l01_dim | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 35 |
| l02_bright_low_contrast | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 32 |
| l03_side_gradient | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 32 |
| l04_soft_focus | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 31 |
| l05_noise_jpeg | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 94 |
| m01_and_not | 2/2/2 | 89 | 4 | 4/4/4 | yes | 12.3 | - | 31 |
| m02_tree | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 38 |
| m03_fanout_input | 2/2/2 | 89 | 8 | 5/5/5 | yes | 6.1 | - | 35 |
| m04_two_outputs | 2/2/2 | 89 | 6 | 6/6/6 | yes | 1.8 | - | 34 |
| m05_chain4 | 4/4/4 | 69 | 12 | 8/8/8 | yes | 11.2 | - | 38 |
| q01_chain4_turn90 | 4/4/4 | 69 | 12 | 8/8/8 | yes | 11.1 | - | 34 |
| q02_chain4_turn180 | 4/4/4 | 69 | 12 | 8/8/8 | yes | 11.1 | - | 45 |
| q03_chain4_turn270 | 4/4/4 | 69 | 12 | 8/8/8 | yes | 11.1 | - | 45 |
| q04_tree_turn90 | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 35 |
| q05_tree_turn180 | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 30 |
| q06_tree_turn270 | 3/3/3 | 89 | 11 | 7/7/7 | yes | 12.7 | - | 31 |
| r01_and_rot15 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 33 |
| r02_and_rot30 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 40 |
| r03_and_rot45 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 34 |
| r04_and_rot90 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 35 |
| r05_and_rot180 | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 37 |
| t01_and | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 36 |
| t02_or | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 41 |
| t03_not | 1/1/1 | 89 | 2 | 2/2/2 | yes | 6.1 | - | 41 |
| t04_nand | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 35 |
| t05_nor | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 34 |
| t06_xor | 1/1/1 | 89 | 3 | 3/3/3 | yes | 6.1 | - | 35 |
