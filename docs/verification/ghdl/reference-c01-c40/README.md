# Reference circuits C01-C40 through P8B and GHDL (27 November 2026)

New record; it replaces nothing. **No photograph, phone or recognition is involved.** It checks the 40 reference circuits that
were reviewed (`tools/physical-recognition/reference/c01-c40.json`, SHA-256 `5768a58b...d617c1` as recorded in the
Test Report) against the P8B core and GHDL, so that the printed-board evidence rests on designs that P8B accepts and that
behave as drawn.

**Environment.** Linux container, JDK 17, GHDL 4.1.0 (Ubuntu 4.1.0+dfsg-0ubuntu2.1) [Dunoon edition], `--std=08`, Python 3.13.
Code: historical project baseline [private commit identifiers omitted]. The original record reports no changes to the app, `p8b-core` or `p8b-harness` since its earlier baseline.
The tool is `tools/ir-verify/verify_ir_set.py --reference-cases` (added with this record).

**Method.** (1) Each reference circuit is written as an IR with the naming rules of `docs/specifications/ir/P8_IR_SPEC.md` section 5
(`ir/`). (2) `check_structure.py` of the TC-INT-04 record. (3) `p8b-harness compile` generates the VHDL (`vhdl/`). (4) `p8b-harness verify`:
GHDL analysis and elaboration (`harness-records/`). (5) An exhaustive testbench (`simulation/`) whose expected values are evaluated
from the **reference nets**, not from the IR and not from P8B; GHDL simulates the generated VHDL against it (2, 4, 8 or 16
input combinations per circuit). (6) Negative control (`negative-control/`): one generated file is deliberately broken
(`Z <= A and B;` to `Z <= A or B;` in C01) and the same kind of testbench must fail.

**Result [RUN].** 40 of 40: structure pass, VHDL generated, analysis and elaboration pass, simulation pass. Negative control detected.
`results.md` / `results.json` hold the table (paths in `results.json` refer to the scratch folder `work/<case>/`; the files are kept here under `ir/`, `vhdl/` and `simulation/`).

**Limits.** The IR is derived from the reference, not captured, so this says nothing about recognition. GHDL results show that the VHDL
behaves as the reference circuit says; they do not show hardware correctness. The VHDL header's IR hash belongs to these derived IR files.
