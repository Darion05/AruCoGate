# IR set verification

Runs Circuit Graph IR v1 files through the P8B core and GHDL, then simulates the generated VHDL against an expected truth
table. Needs Python 3.9+, GHDL on the PATH and the built harness:

```sh
./gradlew :p8b-harness:installDist
python tools/ir-verify/verify_ir_set.py --reference-cases --out build/ir-verify-reference
python tools/ir-verify/verify_ir_set.py --evidence <package>/evidence --saved-ir <package>/device-private --out build/ir-verify-captured
python -m unittest discover -s tools/ir-verify -q
```

- `--reference-cases`: C01-C40 from `tools/physical-recognition/reference/c01-c40.json`, turned into IR by the naming rules of
  `docs/specifications/ir/P8_IR_SPEC.md` section 5. The expected values come from the reference nets. No photographs.
- `--evidence`: every `cases/*/attempt-*/raw/*/ir.json` of the collected sessions. Adds a check that the IR has the same truth
  table as its reference circuit (up to port names) and simulates the `.vhd` the phone generated. `--saved-ir` adds the circuit files the app saved on Confirm (TC-P8A-06) with the phone's `.vhd` for each.
- Each file: structure check (`check_structure.py` of the TC-INT-04 record), `p8b-harness compile`, `p8b-harness verify`
  (GHDL analysis and elaboration), an exhaustive testbench. A deliberately broken VHDL file must fail the same testbench
  (negative control); if it does not, the run reports failure.
- Output: `results.md`, `results.json`, per-file folders, harness records. Exit code 0 only if every step passed.

This shows that the generated VHDL behaves as the IR says and as the reference circuit says. It does not show recognition
accuracy and does not replace the pin-level comparison made by the collector.
