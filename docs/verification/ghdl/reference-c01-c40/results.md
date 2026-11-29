# Reference circuits C01-C40 through P8B and GHDL (no photographs)

| Item | decision | structure | p8b | ghdl_analysis_elaboration | simulation | equivalent_to_reference | phone_vhdl |
|---|---|---|---|---|---|---|---|
| C01 |  | pass | generated | pass | pass |  |  |
| C02 |  | pass | generated | pass | pass |  |  |
| C03 |  | pass | generated | pass | pass |  |  |
| C04 |  | pass | generated | pass | pass |  |  |
| C05 |  | pass | generated | pass | pass |  |  |
| C06 |  | pass | generated | pass | pass |  |  |
| C07 |  | pass | generated | pass | pass |  |  |
| C08 |  | pass | generated | pass | pass |  |  |
| C09 |  | pass | generated | pass | pass |  |  |
| C10 |  | pass | generated | pass | pass |  |  |
| C11 |  | pass | generated | pass | pass |  |  |
| C12 |  | pass | generated | pass | pass |  |  |
| C13 |  | pass | generated | pass | pass |  |  |
| C14 |  | pass | generated | pass | pass |  |  |
| C15 |  | pass | generated | pass | pass |  |  |
| C16 |  | pass | generated | pass | pass |  |  |
| C17 |  | pass | generated | pass | pass |  |  |
| C18 |  | pass | generated | pass | pass |  |  |
| C19 |  | pass | generated | pass | pass |  |  |
| C20 |  | pass | generated | pass | pass |  |  |
| C21 |  | pass | generated | pass | pass |  |  |
| C22 |  | pass | generated | pass | pass |  |  |
| C23 |  | pass | generated | pass | pass |  |  |
| C24 |  | pass | generated | pass | pass |  |  |
| C25 |  | pass | generated | pass | pass |  |  |
| C26 |  | pass | generated | pass | pass |  |  |
| C27 |  | pass | generated | pass | pass |  |  |
| C28 |  | pass | generated | pass | pass |  |  |
| C29 |  | pass | generated | pass | pass |  |  |
| C30 |  | pass | generated | pass | pass |  |  |
| C31 |  | pass | generated | pass | pass |  |  |
| C32 |  | pass | generated | pass | pass |  |  |
| C33 |  | pass | generated | pass | pass |  |  |
| C34 |  | pass | generated | pass | pass |  |  |
| C35 |  | pass | generated | pass | pass |  |  |
| C36 |  | pass | generated | pass | pass |  |  |
| C37 |  | pass | generated | pass | pass |  |  |
| C38 |  | pass | generated | pass | pass |  |  |
| C39 |  | pass | generated | pass | pass |  |  |
| C40 |  | pass | generated | pass | pass |  |  |

**All steps passed: 40 of 40.** Negative control: detected: C01 with 'Z <= A and B;' -> 'Z <= A or B;'.

- GHDL: GHDL 4.1.0 (Ubuntu 4.1.0+dfsg-0ubuntu2.1) [Dunoon edition]
- VHDL-2008. Simulation is exhaustive over every input combination.
- The IR is built from each reference circuit using the IR specification's naming rules. The expected truth tables come from the reference nets. This checks the reference designs and P8B; it does not involve recognition.
