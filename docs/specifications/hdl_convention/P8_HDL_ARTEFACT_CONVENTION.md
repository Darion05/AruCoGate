# Group P8 HDL Artefact Convention

**Document ID:** P8-HAC-001  
**Revision:** 0.3 (approved by Group P8)  
**Basis:** SRS Draft 02

> Public technical reference transcribed from the approved convention. Rules 1–15 are preserved; historical decision-status material is omitted. Compatibility with the staff reference HDL workflow remains unverified. The formal academic documents and evidence are retained separately.

These 15 rules describe how P8B turns a circuit description into a VHDL file, how the Android app saves it, and how the team checks it on a desktop. The circuit description is the Circuit Graph IR, a JSON file that lists the gates, ports and connections.

## Design files and names

### 1. Write VHDL-2008

Generate complete, synthesizable structural VHDL that works in the staff HDL flow without manual edits. Include the IEEE library and its STD_LOGIC_1164 package wherever a design unit needs them. Use VHDL-2008 for acceptance testing. VHDL-1993 compatibility is not required.

### 2. Put the whole circuit in one file

Include one definition for each gate type the circuit uses, followed by the top-level circuit that connects the gates. The desktop checker must be able to analyse that file on its own. For example, if a circuit has three AND gates, write the AND definition once and use it three times.

### 3. Keep earlier files when saving

Create the output directory if needed. Save the design as a UTF-8 file named `<entityName>.vhd`. If adder.vhd exists, try adder_2.vhd, then adder_3.vhd, until a name is free. Return the path actually used. The top-level entity in each file is still adder. If saving fails, report the affected path.

### 4. Use legal names

Use the IR entityName exactly as supplied. It must start with a lowercase letter, use only lowercase letters, digits and single underscores, and end with a letter or digit. Reject VHDL reserved words. Apply the same identifier and reserved-word checks to circuit port names. Check for duplicate port names within the port list and duplicate node IDs within the node list, ignoring letter case. Give generated signals, gate definitions and instances legal, unambiguous names.

### 5. Keep the circuit ports as drawn

For each circuit input or output, keep its IR name and direction. Declare inputs as IN STD_LOGIC and outputs as OUT STD_LOGIC. Each port carries one bit. Reject any other width with an unsupported-width error that names the port.

*SRS Draft 02 / P8B-FR-01/03/04, P8B-STD-02, P8J-POR-02, VR-01/02/11, MR-01/02.*

## Gates and connections

### 6. Create one instance for each gate

An instance is one use of a gate definition. In the top-level architecture, create one direct entity instance per IR gate and connect its pins by name. Put the logic operation inside the gate definition. This keeps each gate in the diagram visible in the generated design. Use only entity and architecture declarations, STD_LOGIC signals, direct entity instances with named port maps, and concurrent signal assignments for port connections.

### 7. Use the six supported gates

AND, OR, NAND, NOR and XOR each have inputs A and B and output Z. NOT has input A and output Z. Use the matching VHDL operator inside each definition. Reject any other gate type under SRS rule VR-06. These pin names must match the terminals defined in the IR specification.

### 8. Use one signal for a wire and all its branches

A net is one electrical connection, including all its branches. Declare one STD_LOGIC signal per gate-to-gate net, using its validated IR name. Map the driving pin once and connect each receiving pin to that same signal. Two inputs on one gate may share it. More than one distinct source driving the same net or input must trigger VR-05.

### 9. Connect each circuit port to the right pin

Follow the endpoints in the IR. A circuit input can feed several gate pins. A gate can feed a circuit output directly. If it also feeds another gate, use one internal signal for the branches and connect the circuit output to that signal. The net and the circuit port can have different names. A circuit input may connect directly to a circuit output; write it as a direct assignment from the input to the output. An unused circuit input or an undriven circuit output is allowed: warn the user and still generate the VHDL. Do not block generation for these warnings.

### Worked example

This excerpt from a top-level architecture shows an AND output named carry feeding both inputs of an XOR gate and a circuit output named out_z. Read A => carry as “connect pin A to wire carry”.

```vhdl
architecture structural of demo is
    signal carry : STD_LOGIC;
begin
    g1 : entity work.demo_and_gate
        port map (A => in_a, B => in_b, Z => carry);
    g2 : entity work.demo_xor_gate
        port map (A => carry, B => carry, Z => parity);
    out_z <= carry;  -- Connect the same wire to the output port.
end architecture structural;
```

The declaration of demo supplies input ports in_a and in_b and output ports parity and out_z. Both gate definitions appear earlier in the full file.

*SRS Draft 02 / P8B-FR-03, P8A-FR-05, VR-03–06/11, MR-02–04.*

## Validation and Android output

### 10. Validate the graph before writing VHDL

Reject IR files larger than 1,000,000 bytes with a size-limit message. Check the JSON syntax, required fields and IR version. Reject an unsupported IR version, and an empty entity name, port list or node list. For a syntax error, report the line. For a missing or invalid field, name it. Then apply all eleven blocking rules in SRS Draft 02, §3.1.2, Table 1 (VR-01 to VR-11). If a rule fails, identify the rule and affected element, explain how to correct the problem and write no VHDL.

Before saving a valid design, check that its gate definitions exist, every gate pin is mapped once, and the names and connections are correct. If the generator itself fails this check, report a processing failure so the user can distinguish it from a rejected circuit.

### 11. Make repeated runs give the same result

The same IR, generator version and convention version must produce the same validation result and VHDL text on Android and desktop. Use a fixed order for declarations and gate instances. Use the same layout every time: architecture named structural, one instance per statement with a named port map, and consistent indentation and keyword case. Leave timestamps, device paths and numbered save suffixes out of the generated text.

### 12. Identify the design in its header

At the top of each file, record the top-level entity, logical design filename, generator version, convention version and a reference to the exact source IR. State that the app has generated the file and has yet to verify it with GHDL. Keep that header the same if the file is saved again under a numbered filename.

### 13. Save privately and let the user export a copy

Save the generated VHDL in the app’s private storage. Show it on the result screen with its verification status. Let the user choose where to save a .vhd copy through Android’s file picker (Storage Access Framework). Confirm success or explain the saving error. Also offer an optional JSON copy of the approved circuit. This workflow works offline.

### What the user sees

| When this happens | Show the user |
| --- | --- |
| A graph breaks VR-05 | The violated rule (VR-05), the affected input or net, the sources driving it, and a prompt to correct the connection. |
| The app generates a valid design | The VHDL, a statement that the app has not performed GHDL verification and that verification is done separately, and the option to save a copy. |

*SRS Draft 02 / P8B-FR-01/02/04/06, PR-03, P8B-UR-02/03, P8J-STD-01, P8B-REL-02/03, P8J-DAT-01, P8A-FR-09, P8J-FR-04, P8J-IF-01/02.*

## Desktop verification and records

### 14. Give GHDL five seconds per file

Use the local desktop harness to check generated reference designs and supplied VHDL files. Analyse the actual file in VHDL-2008 mode. If analysis passes, elaborate the top-level entity to check that its parts fit together. Start one five-second timer before analysis. If analysis takes four seconds, elaboration has one second left. On timeout, stop GHDL and record a failed check.

For adder_2.vhd, analyse adder_2.vhd and elaborate adder. Treat a missing GHDL executable or an error exit as a failed check. These checks establish that GHDL can analyse and elaborate the design. Checking its truth table requires a separate functional test.

### 15. Keep a fresh record of every check

Record the exact file checked, the source circuit when available, the GHDL version, commands, exit codes, diagnostics and overall result. If someone supplies VHDL alone, record that its source IR was unavailable. Keep earlier records when rerunning a check. Store assessment and regression evidence under version control in the Group P8 repository.

The project requires a local verification route. The team may also use an external service separately. Keep its results if they support a verification claim. The Android app does not run GHDL or automatically send files to that service.

*SRS Draft 02 / P8B-FR-05/06, PR-07, P8B-PLT-03/04, P8B-DAT-02, P8B-SEC-02, P8J-SEC-03.*

## Related resources

- [Circuit Graph IR v1 specification](../ir/P8_IR_SPEC.md).
- [Build and desktop verification instructions](../../../README.md).

The agreed IR format requires the integer `irVersion: 1`; missing, invalid or unsupported versions are rejected. Refer to the IR specification for the complete interface contract. This note records the settled interface and does not change revision 0.3.

Source: Group P8 HDL Artefact Convention, P8-HAC-001, revision 0.3 (approved), based on P8-SRS-001 Draft 02 and P8-HAC-001 proposed revision 0.2.
