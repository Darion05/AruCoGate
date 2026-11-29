# P8B — circuit validator and VHDL generator

This pure Kotlin/JVM module reads Circuit Graph IR v1 JSON, checks syntax and required fields, validates circuit rules VR-01–VR-11, and generates self-contained structural VHDL-2008. It has no dependency on Android or OpenCV. It is shared by the Android app and the independent desktop harness.

The integrated core originated in the P8B subteam's development branch, with subsequent integration and validation improvements by Group P8. The original development history is retained in the academic repository.

## Independent testing and use

From the repository root (Windows PowerShell):

```powershell
.\gradlew.bat :p8b-core:test
.\gradlew.bat :p8b-harness:test
.\gradlew.bat :p8b-harness:installDist
.\p8b-harness\build\install\p8b-harness\bin\p8b-harness.bat compile app/src/test/resources/ir/p8b_example_single_and.json --out build/vhdl
```

On Linux/macOS, use `./gradlew` and the harness executable `p8b-harness/build/install/p8b-harness/bin/p8b-harness` instead. Compilation returns exit code 0 for generated VHDL, 1 for rejected input, and 2 for processing failure.

For independent GHDL analysis and elaboration, use the harness `verify` command with a VHDL file. GHDL must be available on PATH. Skipped GHDL-dependent tests are not passes. See the [main README](../README.md) for commands and recorded test limitations.

## Technical boundaries

- The [Circuit Graph IR v1 specification](../docs/specifications/ir/P8_IR_SPEC.md) is the shared interface. Missing or unsupported versions are rejected.
- Invalid circuits generate diagnostics and no VHDL. Warnings alone do not block generation.
- Valid circuits produce one self-contained VHDL file with gate definitions and direct entity instantiations. Existing files are preserved using numbered filenames.
- GHDL runs only through the separate desktop harness, never inside Android. Analysis and elaboration do not establish intended logic behaviour.
- Changes to the IR contract must be coordinated with both the writer and the reader.
