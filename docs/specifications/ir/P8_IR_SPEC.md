# Circuit Graph IR specification, format version 1 (P8-IRS-001)

| | |
|---|---|
| Document ID | P8-IRS-001 |
| Document version | Unknown (not assigned). Describes IR **format version 1** |
| Status | Approved by Group P8 (G9). Public technical reference for IR format version 1. |
| Replaces | Earlier unversioned proposal; retained in the private academic archive. |
| Authority | SRS v1.0 Final Submission (the fixed requirements baseline). Where this document and the SRS disagree, the SRS governs. No SRS change request is needed for anything below (see section 9) |
| Written by | P8A and P8B: `toIrJson` in `Netlist.kt` (writer), `IrReader.kt` and `CircuitValidator.kt` in `p8b-core` (reader and rules) |

This is the file that P8A writes and P8B reads (SRS P8A-FR-09, P8B-FR-01, P8J-IF-01, P8J-STD-03). Changing it is a contract change.

## 1. File

UTF-8 JSON text, at most 1,000,000 bytes (SRS PR-03). One object with these root fields, in this order (P8A writes them in this order; P8B does not depend on the order):

| Field | Type | Meaning |
|---|---|---|
| `irVersion` | integer | **Mandatory.** The IR format version. The only supported value is `1` |
| `entityName` | string | The VHDL entity name and the file name `<entityName>.vhd` |
| `ports` | array of port | The circuit's inputs and outputs |
| `nodes` | array of node | The gates |
| `edges` | array of edge | The connections |

Unknown extra fields are ignored. Block positions and orientations are not part of the IR (they stay in P8A for the review overlay).

## 2. Version identification (SRS P8J-IF-01, P8J-STD-03)

- `irVersion` is checked **first**, before any other field. If it is not valid, that is the only diagnostic, because without a valid version there is no format to check the rest against.
- It must be a JSON **integer**. `1.0`, `1e0`, `"1"`, `true`, `null`, arrays and objects are the wrong type.
- A file **without** `irVersion` is **not** read as version 1. There is no support for unversioned files.
- A rejected file produces no VHDL (SRS P8B-FR-02).

| Situation | Rule ID | Element | Meaning |
|---|---|---|---|
| Missing, `null`, or not a JSON integer | `P8B-FR-01` | `irVersion` | A required field is missing or invalid |
| An integer other than 1 (including a very large one) | `P8J-IF-01` | `irVersion` | Unsupported IR version; the message names the version found and the one supported |

The generated VHDL header says "Circuit Graph IR v1". IR written by an earlier build of the app, and earlier P8B sample files, have no `irVersion` and are therefore rejected. That is intended.

## 3. Objects

**port**: `name` (string), `direction` (`"IN"` or `"OUT"`), `width` (integer, always `1`; P8B-FR-01). P8A names inputs `in_a`, `in_b`, … (`in_x<n>` after 26) and outputs `out_z`, `out_z1`, …

**node**: `id` (string `node_1` … `node_8`), `type` (one of `AND`, `OR`, `NOT`, `NAND`, `NOR`, `XOR`). P8A numbers gates left to right **in the circuit's own frame**: the direction is taken from the gate markers' own orientation, so the numbers, the port names and the generated VHDL do not change when the board is turned in the photograph.

**edge**: `id` (`edge_1`, …), `sourceNodeId`, `sourcePort`, `targetNodeId`, `targetPort`, `signalName`.

Standardised node and edge numbering applies to P8A-generated identifiers. P8B accepts alternative identifiers subject to applicable uniqueness, reference and validation rules. Extra fields remain permitted as specified in Section 1.

## 4. References and terminals (SRS VR-03)

| End of an edge | `…NodeId` value |
|---|---|
| A gate | the node `id` |
| A circuit port | `PORT:<port name>` |

| Terminal | `sourcePort` / `targetPort` value |
|---|---|
| Gate output | `Z` |
| Gate input | `A`, and `B` for two-input gates. `NOT` has only `A` |
| A circuit input, used as the source of an edge | `out` |
| A circuit output, used as the target of an edge | `in` |

Terminals are case sensitive. An edge runs from a circuit input or a gate output to a gate input or a circuit output. A circuit input may connect directly to a circuit output (VR-03), and then must still meet VR-10.

## 5. Signal names: one name per electrical net (SRS VR-11, P8A-FR-05)

A **net** is every edge from one source terminal: a circuit input, or a gate's output `Z`. **All edges of one net carry the same `signalName`**, whether they end at a gate input or at a circuit output. A branch that feeds a circuit output is part of the net, not a separate wire with the port's name.

How P8A names a net:

| Net | `signalName` of every edge of the net |
|---|---|
| Driven by a circuit input | the input's name (`in_a`) |
| Driven by a gate, and loading at least one gate input | `sig_<n>`, numbered in gate order. This includes a branch to a circuit output |
| Driven by a gate, feeding only circuit outputs | the name of its first output port, so a gate into one output is `out_z` as before |
| Wires with several gate outputs on them (contention) | one shared `sig_<n>`, so that P8B reports it as two drivers (VR-05) |

Wires attached to the same gate output are one net, even if they are drawn as separate wires. P8B checks (VR-11): every `signalName` is a legal, non-reserved VHDL-2008 identifier; all edges from one source share one name (ignoring letter case); and a name that becomes a declared signal does not clash with the entity name, a circuit port, or a gate definition name. Two different sources sharing a name is VR-05 (two drivers).

Examples (a gate `node_1` feeding `node_2` and the circuit output `out_z`): `node_1.Z -> node_2.A @sig_1` and `node_1.Z -> PORT:out_z.in @sig_1`. VHDL: `signal sig_1`, `Z => sig_1`, `out_z <= sig_1;`. A tied-input gate: `node_1.Z -> node_2.A @sig_1` and `node_1.Z -> node_2.B @sig_1`.

## 6. Fan-out and contention

- **Fan-out** (one driver, several loads): one edge per load, all with one `signalName`; P8B writes `Z` once.
- **Contention** (several gate outputs on one wire with a load): several edges with one name, so that one target pin is the target of more than one edge. P8B rejects it (VR-05). When the outputs are wired together with **no** load there is no edge to write, so P8A blocks approval (the SDD: "only retake is offered"). That is a design decision recorded in the SDD; the SRS does not require P8A to pass such a circuit to P8B.

## 7. Validity rules P8B applies (SRS Table 1)

| Rule | Condition |
|---|---|
| VR-01 | `entityName` is a lower-case VHDL-2008 identifier with no double or trailing underscore, not a reserved word. Also reported here (an implementation choice, see section 9): the entity name equals a circuit port name, or would make a gate definition name `<entity>_<type>_gate` (for a gate type that is used) equal a port name, ignoring case |
| VR-02 | Port names are legal and unique; node IDs are unique (ignoring case) |
| VR-03 | Every edge references an existing node or port and legal terminals (section 4); runs from a circuit input or gate output to a gate input or circuit output; no repeated edge |
| VR-04 | Every gate input pin has a connection (counted per pin) |
| VR-05 | No pin and no net is driven by more than one source |
| VR-06 | Every node type is one of the six |
| VR-07 | No feedback loop |
| VR-08 | At most eight gates |
| VR-09 | Every gate output feeds something |
| VR-10 | At least one gate, one circuit input and one circuit output |
| VR-11 | Section 5 |

Input checks (P8B-FR-01, PR-03): UTF-8, valid JSON (line and column reported), required fields present and of the right type, non-empty `entityName`, `ports` and `nodes`, port width 1. Non-blocking warnings: an unused circuit input and an undriven circuit output.

## 8. Examples

Valid: `app/src/test/resources/ir/p8b_example_single_and.json` (the same text as SDD Appendix A): one AND gate, inputs `in_a`, `in_b`, output `out_z`, `"irVersion": 1`, and three edges whose `signalName`s are `in_a`, `in_b` and `out_z`.

Invalid, and what P8B reports (no VHDL in any case):

| Change to the valid example | Rule | Element |
|---|---|---|
| remove `"irVersion"` | `P8B-FR-01` | `irVersion` |
| `"irVersion": 2` | `P8J-IF-01` | `irVersion` |
| `"irVersion": "1"` or `1.0` | `P8B-FR-01` | `irVersion` |
| `"sourcePort": "banana"` on `edge_1` | `VR-03` | `edge_1` |
| a branch `PORT:out_z1` edge named `out_z1` while the gate's other edge is `sig_1` | `VR-11` | `node_1.Z` |

## 9. Decisions recorded here, and their SRS basis

The decisions below are approved by Group P8 (G9). "SRS change request" means a change to the SRS baseline; none is needed.

| Decision | SRS requirement | SRS change request |
|---|---|---|
| The format is version 1, identified by the mandatory integer `irVersion: 1` | P8J-IF-01, P8J-STD-03; the SRS already calls the format "Circuit Graph IR v1"; P8B-FR-01 (missing or invalid field) | No |
| A missing, null, mistyped or unsupported version is rejected with a clear diagnostic; unversioned files are not read as version 1; nothing is generated | P8J-IF-01, P8B-FR-01, P8B-FR-02 | No |
| One signal name per electrical net, a branch to a circuit output included | VR-11 (as written), P8A-FR-05 | No |
| Circuit input terminal `out`, circuit output terminal `in`, gate terminals `A`, `B`, `Z` | VR-03 ("valid terminals defined by the IR specification") | No |
| Gate numbering and port names do not depend on how the board is turned | P8A-FR-02 ("differences in list order or automatically generated identifiers alone shall not count as recognition errors"), P8A-FR-05 | No |
| Entity/port name clashes are reported as VR-01 | P8B-FR-02; Table 1 has no rule that names these cases, so which rule ID carries them is an implementation choice | No |
| Android offers a retry of a processing failure on the unchanged saved IR | P8B-AVL-02 | No |

## 10. Open points

- **O-1.** Approval of this document (SRS action G9: "Both subteams; Group P8 managers approve"): approved.
- **O-2.** Which rule ID should carry an entity-name / port-name clash is an implementation choice; the group may prefer another.
- **O-3.** Staff supply no graph fixtures; Group P8's fixtures are section 8 and the files named there.
