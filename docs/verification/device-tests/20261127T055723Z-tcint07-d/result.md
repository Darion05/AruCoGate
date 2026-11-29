# tcint07-d: PASS

- **PASS** no GHDL-like package installed on the phone
- **OBSERVED** permissions mentioned for the package (android.permission.CAMERA)
- **OBSERVED** base.apk (553 entries, sha256 ffc58b223d2a782b...)
- **PASS** no GHDL-like file or bare executable inside the installed package
- **OBSERVED** process watches from TC-INT-07 A, B, P8A-03, P8A-04 (7 run(s))
- **PASS** no GHDL-like process in any earlier watch (sampled about every 0.25 s plus adb overhead, so a process shorter than that could be missed; the package listing above and NoGhdlInAppTest carry the conclusion)
