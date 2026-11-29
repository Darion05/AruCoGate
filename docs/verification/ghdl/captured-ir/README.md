# Printed-board IR verification through P8B and GHDL (27 November 2026)

Public copy of historical record; some referenced auxiliary files are not yet published. Inputs: the evidence package the original printed-board evidence package (text only, from the test PC and phone;
its `manifest.json` lists every file with its SHA-256). Tool: `tools/ir-verify/verify_ir_set.py --evidence <package>/evidence --saved-ir <package>/device-private`
at the commit that adds this record. Linux container, JDK 17, GHDL 4.1.0, `--std=08`. The app, `p8b-core` and `p8b-harness` are unchanged since the earlier project baseline [private commit identifier omitted].

**What each row went through [RUN].** Structure check, `p8b-harness compile`, `p8b-harness verify` (GHDL analysis and elaboration), and an exhaustive simulation
against an independent evaluation of the IR. Captured IRs are also checked to be functionally the reference circuit (same truth table up to port names). Where the phone generated a
`.vhd`, that file is simulated too, paired to its IR by the SHA-256 in the VHDL header. Negative control: a deliberately broken VHDL file fails the same testbench. `decision` is the collector's
earlier pin-level result (latest comparison revision); it was not recomputed.

**Results [RUN]** (`results.md`, `results.json`; 76 rows, 71 pass every step):
- `engineering-40-01`: **40 of 40** pass every step; every one is functionally its reference circuit.
- `printed-pilot-01`: **8 of 8** pass, and the VHDL the phone generated for each simulates correctly.
- Exploratory and device-check sessions (`device-check*`, `exploratory-c08-01`, `tc-p8a-05`, `tc-p8a-05b`): all 6 pass.
- Circuit files the app saved on Confirm (`device-private/ir`, 22 files): 17 pass with the phone's VHDL simulated. The other 5 are explained:
  3 were written by a build before the `irVersion` decision (26 Nov, morning) and are rejected, as decided; 2 are the TC-INT-07 B runs, rejected by P8B with `VR-04` as intended.
- Earlier script runs of 27 Nov (three failed device-check results, see the evidence package) were script gaps, not application defects: a pairing bug in this tool (fixed before this run), a name match that
  fired on the word "signature", an unreadable collapsed review panel, an ambiguous prompt, and a byte-order-mark in the collector's CSV. They are kept as evidence; the later runs are cited.

**Limits.** Simulation shows that the generated VHDL behaves as the IR (and the reference circuit) says. It is not hardware verification, and the engineering recognition results remain pre-acceptance evidence (manager confirmation of the thresholds is outstanding).
