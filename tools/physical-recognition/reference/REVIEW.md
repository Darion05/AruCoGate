# C01–C40 reference review

Source **P8A-FR-02_layout_sheets_C01-C40_v3.pdf**, SHA-256
`5b46aae35a394d81495d787a61f2f12083e77f726db00d00051286f56d6d3d00`.

All 40 printed designs were visually inspected. The gate count is five pages per count from one through eight, and each page differs in gate types, wiring or both. The graph was transcribed from the print by independently decoding the fixed ArUco bit patterns and tracing connected black wire strokes. The AruCoGate detector was never run on the reference PDF. [OpenCV dictionary bit table](https://github.com/opencv/opencv/blob/4.12.0/modules/objdetect/src/aruco/predefined_dictionaries.hpp#L4114) Pin labels follow the marker’s own frame. A is upper-left, B is lower-left, Z is right, and NOT uses A at left center. All observed markers are upright in the PDF.

Gates G1 onward are ordered left to right. Inputs I1 onward and outputs O1 onward are ordered independently, top to bottom. Coordinates in the JSON are measured from the top-left of the rendered 1980 × 1530 page. Wire-end positions are approximate centers of the ink. Use the physical positions and the pin lists below to check correspondence.

C04, C05, C19 and C24 show a joined A/B trace at G1 with no free end. The reviewed reference assumes that each trace be represented as one implicit external input. Its JSON anchor identifies the U-bend; the drawing has no free-end coordinate for it. Both A and B are loads on that input net. The input and connection columns include these implicit inputs and their two connections. Under the SRS touching and crossing convention, solid crosses in these drawings join branches of the same net. Closed wire loops add no gate or external terminal.

C10, C20 and C29 contain two disconnected subcircuits. The expected graphs retain both. The markers on C33, C35, C38 and C40 are among the smallest on the rendered sheets. Check the CC-05 minimum in the image actually used for recognition.

| Circuit ID | Gate count | Gate types (G1 onward) | Inputs | Outputs | Connections | Special characteristics | Reference concerns |
|---|---:|---|---:|---:|---:|---|---|
| C01 | 1 | AND | 2 | 1 | 3 | — | — |
| C02 | 1 | OR | 2 | 1 | 3 | — | — |
| C03 | 1 | NOT | 1 | 1 | 2 | — | — |
| C04 | 1 | NAND | 1 | 1 | 3 | branch, fan-out, tied inputs, implicit input | Implicit input in reviewed reference |
| C05 | 1 | XOR | 1 | 1 | 3 | branch, fan-out, tied inputs, implicit input | Implicit input in reviewed reference |
| C06 | 2 | NOR, NOT | 2 | 1 | 4 | redundant wire loop | Same-net loop |
| C07 | 2 | AND, NOT | 2 | 1 | 4 | redundant wire loop | Same-net loop |
| C08 | 2 | XOR, OR | 3 | 2 | 6 | branch, output tap | — |
| C09 | 2 | NAND, NOR | 2 | 1 | 5 | branch, fan-out, tied inputs, redundant wire loop | Same-net loop |
| C10 | 2 | AND, XOR | 4 | 2 | 6 | two disconnected subcircuits | — |
| C11 | 3 | AND, OR, NOT | 3 | 1 | 6 | — | — |
| C12 | 3 | NAND, NOT, NOT | 2 | 2 | 6 | branch, fan-out | — |
| C13 | 3 | XOR, NOR, AND | 4 | 1 | 7 | — | — |
| C14 | 3 | OR, NAND, NOT | 3 | 2 | 7 | branch, output tap | — |
| C15 | 3 | NOT, XOR, NOR | 3 | 1 | 6 | — | — |
| C16 | 4 | AND, OR, NAND, NOT | 4 | 1 | 8 | redundant wire loop | Same-net loop |
| C17 | 4 | XOR, NOT, NOT, OR | 2 | 1 | 7 | branch, fan-out | — |
| C18 | 4 | NOR, AND, XOR, NOT | 4 | 2 | 9 | branch, output tap | — |
| C19 | 4 | NAND, NOR, AND, XOR | 4 | 1 | 9 | branch, fan-out, tied inputs, implicit input | Implicit input in reviewed reference |
| C20 | 4 | NOT, AND, NOT, OR | 4 | 2 | 8 | two disconnected subcircuits | — |
| C21 | 5 | AND, NAND, OR, NOT, NOT | 4 | 1 | 9 | redundant wire loop | Same-net loop |
| C22 | 5 | XOR, AND, NOR, NAND, NOT | 4 | 1 | 10 | branch, fan-out | — |
| C23 | 5 | OR, XOR, NOT, AND, NOT | 4 | 2 | 10 | branch, output tap | — |
| C24 | 5 | NAND, NOR, XOR, AND, OR | 4 | 1 | 11 | branch, fan-out, tied inputs, implicit input | Implicit input in reviewed reference |
| C25 | 5 | NOT, NAND, XOR, NOT, NOR | 4 | 2 | 10 | branch, fan-out | — |
| C26 | 6 | AND, XOR, NOR, NOT, NAND, NOT | 4 | 1 | 11 | branch, fan-out, tied inputs, redundant wire loop, same-net cross | Same-net loop, Same-net cross |
| C27 | 6 | OR, NAND, AND, XOR, NOT, NOT | 4 | 1 | 11 | branch, fan-out, redundant wire loop | Same-net loop |
| C28 | 6 | NOR, XOR, NOT, AND, NOT, OR | 4 | 2 | 12 | branch, fan-out, tied inputs, output tap | — |
| C29 | 6 | NAND, AND, NOT, NOT, XOR, NOR | 4 | 2 | 12 | branch, fan-out, tied inputs, two disconnected subcircuits | — |
| C30 | 6 | NOT, AND, OR, NOT, NAND, XOR | 4 | 1 | 11 | branch, fan-out | — |
| C31 | 7 | AND, OR, NAND, NOT, XOR, NOR, NOT | 4 | 1 | 13 | branch, fan-out, tied inputs, redundant wire loop, same-net cross | Same-net loop, Same-net cross |
| C32 | 7 | XOR, AND, NAND, NOT, NOT, OR, NOR | 4 | 1 | 13 | branch, fan-out, tied inputs, redundant wire loop, same-net cross | Same-net loop, Same-net cross |
| C33 | 7 | NAND, NOT, OR, NOT, XOR, AND, NOR | 4 | 2 | 14 | branch, fan-out, tied inputs, output tap | — |
| C34 | 7 | NOR, NOT, XOR, AND, NOT, NAND, OR | 4 | 2 | 14 | branch, fan-out, tied inputs | — |
| C35 | 7 | NOT, AND, OR, NOT, NAND, XOR, NOR | 4 | 1 | 13 | branch, fan-out, tied inputs | — |
| C36 | 8 | AND, OR, NOT, NOT, NAND, XOR, NOR, NOT | 4 | 1 | 14 | branch, fan-out, tied inputs, redundant wire loop, same-net cross | Same-net loop, Same-net cross |
| C37 | 8 | XOR, NAND, NOR, NOT, NOT, AND, OR, NOT | 4 | 1 | 14 | branch, fan-out, tied inputs, redundant wire loop, same-net cross | Same-net loop, Same-net cross |
| C38 | 8 | NOR, AND, NOT, XOR, NAND, NOT, OR, NOT | 4 | 2 | 15 | branch, fan-out, tied inputs, output tap | — |
| C39 | 8 | NAND, AND, OR, NOT, XOR, NOR, NOT, AND | 4 | 2 | 16 | branch, fan-out, tied inputs | — |
| C40 | 8 | NOT, XOR, NAND, OR, AND, NOR, XOR, NOT | 4 | 1 | 15 | branch, fan-out, tied inputs | — |

## Net membership for review

Each slash separates one electrical net. Comma-separated destinations share that net. Use the board’s physical labels G, I and O to verify a mapping to a device export.

- **C01**  G1.Z → O1 / I1 → G1.A / I2 → G1.B
- **C02**  G1.Z → O1 / I1 → G1.A / I2 → G1.B
- **C03**  G1.Z → O1 / I1 → G1.A
- **C04**  G1.Z → O1 / I1 → G1.A, G1.B
- **C05**  G1.Z → O1 / I1 → G1.A, G1.B
- **C06**  G1.Z → G2.A / G2.Z → O1 / I1 → G1.A / I2 → G1.B
- **C07**  G1.Z → G2.A / G2.Z → O1 / I1 → G1.A / I2 → G1.B
- **C08**  G1.Z → G2.A, O1 / G2.Z → O2 / I1 → G1.A / I2 → G1.B / I3 → G2.B
- **C09**  G1.Z → G2.A, G2.B / G2.Z → O1 / I1 → G1.A / I2 → G1.B
- **C10**  G1.Z → O1 / G2.Z → O2 / I1 → G1.A / I2 → G1.B / I3 → G2.A / I4 → G2.B
- **C11**  G1.Z → G2.A / G2.Z → G3.A / G3.Z → O1 / I1 → G1.A / I2 → G1.B / I3 → G2.B
- **C12**  G1.Z → G2.A, G3.A / G2.Z → O1 / G3.Z → O2 / I1 → G1.A / I2 → G1.B
- **C13**  G1.Z → G3.A / G2.Z → G3.B / G3.Z → O1 / I1 → G1.A / I2 → G1.B / I3 → G2.A / I4 → G2.B
- **C14**  G1.Z → G2.A / G2.Z → G3.A, O1 / G3.Z → O2 / I1 → G1.A / I2 → G1.B / I3 → G2.B
- **C15**  G1.Z → G2.A / G2.Z → G3.A / G3.Z → O1 / I1 → G1.A / I2 → G2.B / I3 → G3.B
- **C16**  G1.Z → G3.A / G2.Z → G3.B / G3.Z → G4.A / G4.Z → O1 / I1 → G1.A / I2 → G1.B / I3 → G2.A / I4 → G2.B
- **C17**  G1.Z → G2.A, G3.A / G2.Z → G4.A / G3.Z → G4.B / G4.Z → O1 / I1 → G1.A / I2 → G1.B
- **C18**  G1.Z → G2.A / G2.Z → G3.A / G3.Z → G4.A, O1 / G4.Z → O2 / I1 → G1.A / I2 → G1.B / I3 → G2.B / I4 → G3.B
- **C19**  G1.Z → G2.A / G2.Z → G3.A / G3.Z → G4.A / G4.Z → O1 / I1 → G1.A, G1.B / I2 → G2.B / I3 → G3.B / I4 → G4.B
- **C20**  G1.Z → G2.A / G2.Z → O1 / G3.Z → G4.A / G4.Z → O2 / I1 → G1.A / I2 → G2.B / I3 → G3.A / I4 → G4.B
- **C21**  G1.Z → G3.A / G2.Z → G3.B / G3.Z → G4.A / G4.Z → G5.A / G5.Z → O1 / I1 → G1.A / I2 → G1.B / I3 → G2.A / I4 → G2.B
- **C22**  G1.Z → G2.B, G3.A / G2.Z → G4.A / G3.Z → G4.B / G4.Z → G5.A / G5.Z → O1 / I1 → G2.A / I2 → G1.A / I3 → G1.B / I4 → G3.B
- **C23**  G1.Z → G2.A / G2.Z → G3.A, O1 / G3.Z → G4.A / G4.Z → G5.A / G5.Z → O2 / I1 → G1.A / I2 → G1.B / I3 → G2.B / I4 → G4.B
- **C24**  G1.Z → G2.A / G2.Z → G3.A / G3.Z → G4.A / G4.Z → G5.A, G5.B / G5.Z → O1 / I1 → G1.A, G1.B / I2 → G2.B / I3 → G3.B / I4 → G4.B
- **C25**  G1.Z → G2.B, G3.A / G2.Z → G4.A / G3.Z → G5.A / G4.Z → O1 / G5.Z → O2 / I1 → G2.A / I2 → G1.A / I3 → G3.B / I4 → G5.B
- **C26**  G1.Z → G3.A / G2.Z → G3.B / G3.Z → G4.A / G4.Z → G5.A, G5.B / G5.Z → G6.A / G6.Z → O1 / I1 → G1.A / I2 → G1.B / I3 → G2.A / I4 → G2.B
- **C27**  G1.Z → G2.B, G3.A / G2.Z → G4.A / G3.Z → G4.B / G4.Z → G5.A / G5.Z → G6.A / G6.Z → O1 / I1 → G2.A / I2 → G1.A / I3 → G1.B / I4 → G3.B
- **C28**  G1.Z → G2.A / G2.Z → G3.A / G3.Z → G4.A, O1 / G4.Z → G5.A / G5.Z → G6.A, G6.B / G6.Z → O2 / I1 → G1.A / I2 → G1.B / I3 → G2.B / I4 → G4.B
- **C29**  G1.Z → G3.A / G2.Z → G4.A / G3.Z → G5.A, G5.B / G4.Z → G6.A, G6.B / G5.Z → O1 / G6.Z → O2 / I1 → G1.A / I2 → G1.B / I3 → G2.A / I4 → G2.B
- **C30**  G1.Z → G2.B, G3.A / G2.Z → G4.A / G3.Z → G5.A / G4.Z → G6.A / G5.Z → G6.B / G6.Z → O1 / I1 → G2.A / I2 → G1.A / I3 → G3.B / I4 → G5.B
- **C31**  G1.Z → G3.A / G2.Z → G3.B / G3.Z → G4.A / G4.Z → G5.A, G5.B / G5.Z → G6.A, G6.B / G6.Z → G7.A / G7.Z → O1 / I1 → G1.A / I2 → G1.B / I3 → G2.A / I4 → G2.B
- **C32**  G1.Z → G2.B, G3.A / G2.Z → G4.A / G3.Z → G5.A / G4.Z → G6.A / G5.Z → G6.B / G6.Z → G7.A, G7.B / G7.Z → O1 / I1 → G2.A / I2 → G1.A / I3 → G1.B / I4 → G3.B
- **C33**  G1.Z → G2.A / G2.Z → G3.A / G3.Z → G4.A / G4.Z → G5.A, O1 / G5.Z → G6.A, G6.B / G6.Z → G7.A, G7.B / G7.Z → O2 / I1 → G1.A / I2 → G1.B / I3 → G3.B / I4 → G5.B
- **C34**  G1.Z → G2.A, G3.A / G2.Z → G4.B / G3.Z → G5.A / G4.Z → G6.A, G6.B / G5.Z → G7.A, G7.B / G6.Z → O1 / G7.Z → O2 / I1 → G4.A / I2 → G1.A / I3 → G1.B / I4 → G3.B
- **C35**  G1.Z → G2.A / G2.Z → G3.A / G3.Z → G4.A / G4.Z → G5.A / G5.Z → G6.A, G6.B / G6.Z → G7.A, G7.B / G7.Z → O1 / I1 → G1.A / I2 → G2.B / I3 → G3.B / I4 → G5.B
- **C36**  G1.Z → G3.A / G2.Z → G4.A / G3.Z → G5.A / G4.Z → G5.B / G5.Z → G6.A, G6.B / G6.Z → G7.A, G7.B / G7.Z → G8.A / G8.Z → O1 / I1 → G1.A / I2 → G1.B / I3 → G2.A / I4 → G2.B
- **C37**  G1.Z → G2.B, G3.A / G2.Z → G4.A / G3.Z → G5.A / G4.Z → G6.A / G5.Z → G6.B / G6.Z → G7.A, G7.B / G7.Z → G8.A / G8.Z → O1 / I1 → G2.A / I2 → G1.A / I3 → G1.B / I4 → G3.B
- **C38**  G1.Z → G2.A / G2.Z → G3.A / G3.Z → G4.A, O1 / G4.Z → G5.A, G5.B / G5.Z → G6.A / G6.Z → G7.A, G7.B / G7.Z → G8.A / G8.Z → O2 / I1 → G1.A / I2 → G1.B / I3 → G2.B / I4 → G4.B
- **C39**  G1.Z → G2.B, G3.A / G2.Z → G4.A / G3.Z → G5.A, G5.B / G4.Z → G6.A, G6.B / G5.Z → G7.A / G6.Z → G8.A, G8.B / G7.Z → O2 / G8.Z → O1 / I1 → G2.A / I2 → G1.A / I3 → G1.B / I4 → G3.B
- **C40**  G1.Z → G2.B, G3.A / G2.Z → G4.A / G3.Z → G4.B / G4.Z → G5.B, G6.A, G6.B / G5.Z → G7.A / G6.Z → G7.B / G7.Z → G8.A / G8.Z → O1 / I1 → G5.A / I2 → G2.A / I3 → G1.A / I4 → G3.B
