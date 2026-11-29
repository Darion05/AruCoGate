# tcint07-a: PASS

- **PASS** the result screen appeared within 40 s of tapping Confirm
- **OBSERVED** PR-04 responsiveness around Confirm (frames 7, janky 3 (42.86%), p95 89.0 ms, skipped-frame messages 0 (largest 0), tap to result about 2.5 s including adb overhead)
- **PASS** no ANR and no crash in the log during Confirm
- **PASS** no GHDL-like process seen during Confirm (10 process-list polls about every 0.25 s; shorter-lived processes could be missed)
- **PASS** the approved circuit file was saved (one new file in the app's ir folder) (logic_gates_20261127_013115.json)
- **PASS** result screen: VHDL generated
- **PASS** result screen: the notice that the app has not verified the VHDL with GHDL
- **PASS** one new .vhd saved in the app (circuit_20261127_0130.vhd)
- **PASS** result screen offers 'Save .vhd copy…'
- **PASS** saved circuit file has irVersion 1
- **PASS** saved circuit is functionally the reference circuit C01 (truth table up to port names)
- **PASS** phone VHDL simulates to the saved IR's truth table (GHDL, all input combinations) (4 combinations)
