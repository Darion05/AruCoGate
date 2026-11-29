# tcint07-b: PASS

- **PASS** review warns that an input has no wire (• Input B of node_1 (AND) has no wire. It will be exported unconnected.)
- **PASS** the result screen appeared within 40 s of tapping Confirm
- **OBSERVED** PR-04 responsiveness around Confirm (frames 5, janky 2 (40.0%), p95 48.0 ms, skipped-frame messages 0 (largest 0), tap to result about 2.6 s including adb overhead)
- **PASS** no ANR and no crash in the log during Confirm
- **PASS** no GHDL-like process seen during Confirm (10 process-list polls about every 0.25 s; shorter-lived processes could be missed)
- **PASS** the approved circuit file was saved (one new file in the app's ir folder) (logic_gates_20261127_014502.json)
- **PASS** result screen: circuit not accepted, no VHDL generated
- **PASS** result names rule VR-04 (Error VR-04 · node_1)
- **PASS** result gives a corrective action
- **PASS** no .vhd was written for the rejected circuit (app's vhdl folder unchanged)
