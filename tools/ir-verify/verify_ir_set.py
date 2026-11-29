"""Run a set of Circuit Graph IR v1 files through the P8B core and GHDL, and simulate each result.

Two modes:
  --reference-cases   Build one IR per C01-C40 reference circuit (tools/physical-recognition/reference/c01-c40.json),
                      then run it through P8B and GHDL. The expected truth table comes from the reference's own nets,
                      not from the IR or the VHDL. This needs no photographs.
  --evidence DIR      Take every ir.json in a collected session (cases/*/attempt-*/raw/*/ir.json). For each one:
                      structure check, P8B compile, GHDL analysis and elaboration, simulation against the IR's own truth
                      table, and a check that the IR is functionally equivalent to its reference circuit (same truth
                      table up to port naming). Any .vhd that the phone generated is simulated too.

Every step is run; nothing is assumed. Analysis, elaboration and simulation show that the generated VHDL behaves like
the IR. They do not show hardware correctness or recognition accuracy, and they do not replace the pin-level comparison
that the collector already made.
"""

import argparse
import hashlib
from itertools import permutations, product
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

REPO = Path(__file__).resolve().parents[2]
REFERENCE = REPO / "tools" / "physical-recognition" / "reference" / "c01-c40.json"
STRUCTURE = (REPO / "docs" / "testing" / "verification-records" / "2026-11-27_container_tc-int-04_ir-v1" /
             "check_structure.py")
FUNCTIONS = {"AND": lambda a, b: a & b, "OR": lambda a, b: a | b, "NAND": lambda a, b: 1 - (a & b),
             "NOR": lambda a, b: 1 - (a | b), "XOR": lambda a, b: a ^ b, "NOT": lambda a, b=None: 1 - a}


# ---- evaluation ---------------------------------------------------------------------------------------------

def evaluate(types, driver_of, inputs, outputs, vector):
    """types {gate: type}; driver_of {gate pin or output name: source}; a source is ('in', name) or ('gate', id)."""
    cache = {}

    def value(source):
        kind, name = source
        if kind == "in":
            return vector[name]
        if name not in cache:
            a = value(driver_of[(name, "A")])
            b = value(driver_of[(name, "B")]) if types[name] != "NOT" else None
            cache[name] = FUNCTIONS[types[name]](a, b)
        return cache[name]

    return {out: value(driver_of[out]) for out in outputs}


def ir_model(ir):
    ins = [p["name"] for p in ir["ports"] if p["direction"] == "IN"]
    outs = [p["name"] for p in ir["ports"] if p["direction"] == "OUT"]
    types = {n["id"]: n["type"] for n in ir["nodes"]}
    driver_of = {}
    for e in ir["edges"]:
        src = ("in", e["sourceNodeId"][5:]) if e["sourceNodeId"].startswith("PORT:") else ("gate", e["sourceNodeId"])
        dst = e["targetNodeId"]
        key = dst[5:] if dst.startswith("PORT:") else (dst, e["targetPort"])
        driver_of[key] = src
    return ins, outs, types, driver_of


def reference_model(case):
    ins = sorted((p["id"] for p in case["ports"] if p["direction"] == "IN"), key=lambda s: int(s[1:]))
    outs = sorted((p["id"] for p in case["ports"] if p["direction"] == "OUT"), key=lambda s: int(s[1:]))
    types = {g["id"]: g["type"] for g in case["gates"]}
    driver_of = {}
    for net in case["nets"]:
        (driver,) = net["drivers"]
        node, _ = driver.split(".")
        src = ("in", node) if node in ins else ("gate", node)
        for load in net["loads"]:
            node, pin = load.split(".")
            driver_of[node if node in outs else (node, pin)] = src
    return ins, outs, types, driver_of


def truth_columns(model, order=None):
    ins, outs, types, driver_of = model
    vectors = list(product((0, 1), repeat=len(ins)))
    results = [evaluate(types, driver_of, ins, outs, dict(zip(ins, bits))) for bits in vectors]
    return vectors, {out: tuple(r[out] for r in results) for out in outs}


def equivalent(ir_m, ref_m):
    """Same truth table up to renaming and reordering of inputs and outputs."""
    if len(ir_m[0]) != len(ref_m[0]) or len(ir_m[1]) != len(ref_m[1]):
        return False
    ref_ins, ref_outs = ref_m[0], ref_m[1]
    vectors = list(product((0, 1), repeat=len(ref_ins)))
    ref_cols = sorted(tuple(evaluate(ref_m[2], ref_m[3], ref_ins, ref_outs, dict(zip(ref_ins, v)))[o] for v in vectors)
                      for o in ref_outs)
    for perm in permutations(ir_m[0]):
        try:
            ir_cols = sorted(tuple(evaluate(ir_m[2], ir_m[3], ir_m[0], ir_m[1], dict(zip(perm, v)))[o] for v in vectors)
                             for o in ir_m[1])
        except KeyError:  # an unconnected pin: not the same circuit
            return False
        if ir_cols == ref_cols:
            return True
    return False


def testbench(entity, ins, outs, table, source):
    """table(vector dict) -> {output: 0/1}."""
    lines = [f"-- Expected values from {source}, not from P8B.", "library ieee; use ieee.std_logic_1164.all;",
             f"entity tb_{entity} is end entity;", f"architecture sim of tb_{entity} is"]
    lines += [f"  signal {n} : std_logic := '0';" for n in ins] + [f"  signal {n} : std_logic;" for n in outs]
    lines += ["begin", f"  dut : entity work.{entity} port map (" + ", ".join(f"{n} => {n}" for n in ins + outs) + ");",
              "  process begin"]
    count = 0
    for bits in product((0, 1), repeat=len(ins)):
        vec = dict(zip(ins, bits))
        expected = table(vec)
        count += 1
        lines.append("    " + " ".join(f"{n} <= '{vec[n]}';" for n in ins) + " wait for 1 ns;")
        lines += [f"    assert {o} = '{expected[o]}' report \"{entity}: inputs {''.join(map(str, bits))} output {o} "
                  f"expected {expected[o]}\" severity failure;" for o in outs]
    lines += [f"    report \"PASS {entity}: {count} combinations\" severity note;", "    wait;", "  end process;",
              "end architecture;"]
    return "\n".join(lines) + "\n"


# ---- reference circuit -> IR (same naming rules as IR spec section 5) -----------------------------------------

def reference_to_ir(case_id, case):
    ins, outs, types, _ = reference_model(case)
    in_name = {pid: ("in_" + chr(ord("a") + i)) for i, pid in enumerate(ins)}
    out_name = {pid: ("out_z" if i == 0 else f"out_z{i}") for i, pid in enumerate(outs)}
    gates = sorted(types, key=lambda g: int(g[1:]))
    node_id = {g: f"node_{i}" for i, g in enumerate(gates, 1)}
    edges = []
    for net in sorted(case["nets"], key=lambda n: int(n["id"][1:])):
        (driver,) = net["drivers"]
        node, pin = driver.split(".")
        gate_loads = [x for x in net["loads"] if x.split(".")[0] not in outs]
        if node in ins:
            source, name = (f"PORT:{in_name[node]}", "out"), in_name[node]
        else:
            source = (node_id[node], "Z")
            name = (f"sig_{gates.index(node) + 1}" if gate_loads
                    else next(out_name[x.split(".")[0]] for x in net["loads"]))
        for load in net["loads"]:
            target, tpin = load.split(".")
            tgt = (f"PORT:{out_name[target]}", "in") if target in outs else (node_id[target], tpin)
            edges.append({"id": f"edge_{len(edges) + 1}", "sourceNodeId": source[0], "sourcePort": source[1],
                          "targetNodeId": tgt[0], "targetPort": tgt[1], "signalName": name})
    ir = {"irVersion": 1, "entityName": f"ref_{case_id.lower()}",
          "ports": [{"name": in_name[p], "direction": "IN", "width": 1} for p in ins] +
                   [{"name": out_name[p], "direction": "OUT", "width": 1} for p in outs],
          "nodes": [{"id": node_id[g], "type": types[g]} for g in gates], "edges": edges}
    return ir, in_name, out_name


# ---- external tools -------------------------------------------------------------------------------------------

def run(cmd, cwd=None, timeout=120):
    done = subprocess.run(cmd, capture_output=True, timeout=timeout, cwd=cwd)
    return done.returncode, (done.stdout + done.stderr).decode("utf-8", errors="replace")


def ghdl_simulate(ghdl, folder, dut, tb, entity):
    """Analyse, elaborate and run; returns (ok, text)."""
    work = ["--std=08", f"--workdir={folder}"]
    log = []
    for step in ([ghdl, "-a", *work, str(dut), str(tb)], [ghdl, "-e", *work, f"tb_{entity}"],
                 [ghdl, "-r", *work, f"tb_{entity}"]):
        code, text = run(step, cwd=folder)
        log.append(f"$ {' '.join(step[:2])} ...\n{text.strip()}")
        if code:
            return False, "\n".join(log)
    return "PASS" in log[-1], "\n".join(log)


def top_entity(vhdl_text):
    names = re.findall(r"^entity\s+(\w+)\s+is", vhdl_text, flags=re.M | re.I)
    plain = [n for n in names if not n.lower().endswith("_gate")]
    return (plain or names)[-1]


def process(label, ir_path, folder, tools, reference_case=None, derived=None, app_vhdl=None):
    """Run every step for one IR. Returns a result row."""
    folder.mkdir(parents=True, exist_ok=True)
    row = {"label": label, "ir": str(ir_path)}
    ir = json.loads(Path(ir_path).read_text(encoding="utf-8"))
    ins, outs, types, driver_of = ir_model(ir)
    entity = ir["entityName"]

    code, text = run([sys.executable, "-B", str(STRUCTURE), str(ir_path)])
    row["structure"] = "pass" if code == 0 else "FAIL"
    (folder / "structure.txt").write_text(text, encoding="utf-8")

    vhdl_dir = folder / "vhdl"
    shutil.rmtree(vhdl_dir, ignore_errors=True)
    code, text = run([tools["harness"], "compile", str(ir_path), "--out", str(vhdl_dir)])
    (folder / "compile.txt").write_text(f"exit {code}\n{text}", encoding="utf-8")
    vhdl_files = sorted(vhdl_dir.glob("*.vhd"))
    row["p8b"] = "generated" if code == 0 and len(vhdl_files) == 1 else f"NOT GENERATED (exit {code})"
    if row["p8b"] != "generated":
        return row
    row["vhdl"] = str(vhdl_files[0])

    expected_ir = lambda vec: evaluate(types, driver_of, ins, outs, vec)
    source = "an independent evaluation of the IR"
    if derived is not None:  # reference mode: the truth table comes from the reference nets
        ref_ins, ref_outs, ref_types, ref_driver = reference_model(derived["case"])
        in_name, out_name = derived["in_name"], derived["out_name"]
        expected = lambda vec: {out_name[o]: v for o, v in evaluate(
            ref_types, ref_driver, ref_ins, ref_outs, {i: vec[in_name[i]] for i in ref_ins}).items()}
        source = "the reference circuit's own nets"
    else:
        expected = expected_ir
    (folder / f"tb_{entity}.vhd").write_text(testbench(entity, ins, outs, expected, source), encoding="utf-8")
    ok, text = ghdl_simulate(tools["ghdl"], folder, vhdl_files[0], folder / f"tb_{entity}.vhd", entity)
    (folder / "simulation.txt").write_text(text, encoding="utf-8")
    row["simulation"] = "pass" if ok else "FAIL"
    row["vectors"] = 2 ** len(ins)

    if reference_case is not None:
        row["equivalent_to_reference"] = "yes" if equivalent((ins, outs, types, driver_of),
                                                              reference_model(reference_case)) else "NO"
    if app_vhdl:
        app = Path(app_vhdl)
        app_entity = top_entity(app.read_text(encoding="utf-8", errors="replace"))
        app_dir = folder / "app_vhdl"
        app_dir.mkdir(exist_ok=True)
        tb = app_dir / f"tb_{app_entity}.vhd"
        tb.write_text(testbench(app_entity, ins, outs, expected_ir, "an independent evaluation of the debug IR"),
                      encoding="utf-8")
        ok, text = ghdl_simulate(tools["ghdl"], app_dir, app, tb, app_entity)
        (app_dir / "simulation.txt").write_text(text, encoding="utf-8")
        row["phone_vhdl"] = f"{app.name}: " + ("pass" if ok else "FAIL")
    return row


def negative_control(rows, tools, work):
    """Break one generated file and check that the same kind of testbench notices."""
    mutations = (("Z <= not A;", "Z <= A;"), ("Z <= A and B;", "Z <= A or B;"), ("Z <= A or B;", "Z <= A and B;"),
                 ("Z <= A xor B;", "Z <= A or B;"))
    for row in rows:
        if row.get("simulation") != "pass":
            continue
        original = Path(row["vhdl"]).read_text(encoding="utf-8")
        for old, new in mutations:
            if old in original:
                folder = work / "negative-control"
                folder.mkdir(parents=True, exist_ok=True)
                broken = folder / "broken.vhd"
                broken.write_text(original.replace(old, new, 1), encoding="utf-8")
                ir = json.loads(Path(row["ir"]).read_text(encoding="utf-8"))
                ins, outs, types, driver_of = ir_model(ir)
                tb = folder / f"tb_{ir['entityName']}.vhd"
                tb.write_text(testbench(ir["entityName"], ins, outs, lambda v: evaluate(types, driver_of, ins, outs, v),
                                        "the unbroken IR"), encoding="utf-8")
                ok, text = ghdl_simulate(tools["ghdl"], folder, broken, tb, ir["entityName"])
                (folder / "result.txt").write_text(f"{row['label']}: '{old}' -> '{new}'\n{text}", encoding="utf-8")
                if not ok:
                    return f"detected: {row['label']} with '{old}' -> '{new}'"
    return "NOT DETECTED: the control did not fail, so the simulation results above are not trustworthy"


def harness_verify(tools, rows, work):
    """The project's own GHDL check (analysis and elaboration, 5 s budget), one record per file."""
    files = [r["vhdl"] for r in rows if r.get("vhdl")]
    if not files:
        return
    records = work / "harness-records"
    code, text = run([tools["harness"], "verify", *files, "--ghdl", tools["ghdl"], "--records", str(records),
                      "--work", str(work / "harness-work")], timeout=900)
    (work / "harness-verify.txt").write_text(f"exit {code}\n{text}", encoding="utf-8")
    for row in rows:
        if row.get("vhdl"):
            name = Path(row["vhdl"]).name
            line = next((l for l in text.splitlines() if name in l), "")
            row["ghdl_analysis_elaboration"] = "pass" if re.search(r"\bPASS", line) else (
                "FAIL" if line else "no result line")


# ---- discovery ------------------------------------------------------------------------------------------------

def discover(evidence):
    """Yield (label, ir_path, case, decision, phone_vhdl) for every captured ir.json."""
    root = Path(evidence)
    for plan in sorted(root.glob("**/cases/*/attempt-*/plan.json")):
        folder = plan.parent
        case = json.loads(plan.read_text(encoding="utf-8"))["case"]
        decision = ""
        # session.py keeps the first assessment in comparison.json and every later, different one in comparison-NNNN.json
        # (the mapping-v2 replay wrote such revisions), so the current decision is the highest-numbered file.
        history = sorted(folder.glob("comparison-*.json"))[-1:] or sorted(folder.glob("comparison.json"))
        if history:
            decision = json.loads(history[0].read_text(encoding="utf-8")).get("decision", "")
        session = "/".join(plan.relative_to(root).parts[:-4]) or root.name
        raw = folder / "raw"
        phone = sorted(raw.glob("*.vhd"))
        for ir in sorted(raw.glob("*/ir.json")):
            label = f"{session}/{case}/{folder.name}/{ir.parent.name}".replace("/", "__")
            yield label, ir, case, decision, (phone[0] if phone else None)


def find(name, hint):
    path = shutil.which(name)
    if not path and hint:
        path = hint if Path(hint).is_file() else None
    return path


def write_reports(rows, out, title, control, notes):
    (out / "results.json").write_text(json.dumps({"title": title, "negative_control": control, "notes": notes,
                                                  "rows": rows}, indent=2), encoding="utf-8")
    keys = ["structure", "p8b", "ghdl_analysis_elaboration", "simulation", "equivalent_to_reference", "phone_vhdl"]
    lines = [f"# {title}", "", "| Item | decision | " + " | ".join(keys) + " |", "|---|---|" + "---|" * len(keys)]
    for r in rows:
        lines.append(f"| {r['label']} | {r.get('decision', '')} | " + " | ".join(str(r.get(k, "")) for k in keys) + " |")
    passed = sum(1 for r in rows if r.get("p8b") == "generated" and r.get("simulation") == "pass"
                 and r.get("ghdl_analysis_elaboration") == "pass" and r.get("structure") == "pass"
                 and r.get("equivalent_to_reference", "yes") == "yes" and "FAIL" not in r.get("phone_vhdl", ""))
    rejected = [r for r in rows if r.get("p8b", "").startswith("NOT GENERATED")]
    older = [r for r in rows if r.get("structure") == "FAIL"]
    lines += ["", f"P8B rejected {len(rejected)} file(s) and {len(older)} failed the structure check; see each file's compile.txt / structure.txt "
              "for the rule (for example VR-04 for an unwired input, or a missing irVersion in a file written by an older build)."]
    lines += ["", f"**All steps passed: {passed} of {len(rows)}.** Negative control: {control}.", ""]
    lines += [f"- {n}" for n in notes]
    (out / "results.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    return passed == len(rows) and control.startswith("detected")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--reference-cases", action="store_true")
    mode.add_argument("--evidence", help="Folder holding collected sessions (the package's evidence/ folder)")
    parser.add_argument("--out", required=True)
    parser.add_argument("--harness", help="p8b-harness launcher (default: p8b-harness/build/install, see README)")
    parser.add_argument("--ghdl")
    parser.add_argument("--only", nargs="*", help="Evidence mode: only these cases, e.g. C01 C08")
    parser.add_argument("--saved-ir", help="Evidence mode: the package's device-private folder (ir/*.json and vhdl/*.vhd "
                                           "pulled from the phone). Verifies the circuit files the app saved on Confirm, "
                                           "and simulates the phone's VHDL for each")
    args = parser.parse_args(argv)

    suffix = ".bat" if os.name == "nt" else ""
    harness = args.harness or str(REPO / "p8b-harness" / "build" / "install" / "p8b-harness" / "bin" / f"p8b-harness{suffix}")
    ghdl = args.ghdl or shutil.which("ghdl")
    if not Path(harness).is_file() or not ghdl:
        sys.exit("Need the harness (run: ./gradlew :p8b-harness:installDist) and ghdl on the PATH (or --ghdl).")
    tools = {"harness": harness, "ghdl": ghdl}
    out = Path(args.out).resolve()
    out.mkdir(parents=True, exist_ok=True)
    reference = json.loads(REFERENCE.read_text(encoding="utf-8"))["cases"]
    version = run([ghdl, "--version"])[1].splitlines()[0]
    notes = [f"GHDL: {version}", "VHDL-2008. Simulation is exhaustive over every input combination."]

    rows = []
    if args.reference_cases:
        title = "Reference circuits C01-C40 through P8B and GHDL (no photographs)"
        for case_id, case in sorted(reference.items()):
            ir, in_name, out_name = reference_to_ir(case_id, case)
            folder = out / "work" / case_id
            folder.mkdir(parents=True, exist_ok=True)
            ir_path = folder / "ir.json"
            ir_path.write_text(json.dumps(ir, indent=2) + "\n", encoding="utf-8")
            row = process(case_id, ir_path, folder, tools, derived={"case": case, "in_name": in_name, "out_name": out_name})
            rows.append(row)
        notes.append("The IR is built from each reference circuit using the IR specification's naming rules. "
                     "The expected truth tables come from the reference nets. This checks the reference designs and P8B; "
                     "it does not involve recognition.")
    else:
        title = "Captured IR files through P8B and GHDL"
        for label, ir_path, case, decision, phone in discover(args.evidence):
            if args.only and case not in args.only:
                continue
            row = process(label, ir_path, out / "work" / label, tools, reference_case=reference.get(case), app_vhdl=phone)
            row["decision"] = decision
            rows.append(row)
        if args.saved_ir:
            private = Path(args.saved_ir)
            vhdl_files = sorted((private / "vhdl").glob("*.vhd"))
            for ir_path in sorted((private / "ir").glob("*.json")):
                entity = json.loads(ir_path.read_text(encoding="utf-8")).get("entityName", "")
                # the VHDL header carries the SHA-256 of the IR it was generated from; two circuits can share an entity name
                digest = hashlib.sha256(ir_path.read_bytes()).hexdigest()
                phone = next((p for p in vhdl_files if digest in p.read_text(encoding="utf-8", errors="replace")[:2000]), None)
                row = process(f"saved__{ir_path.stem}", ir_path, out / "work" / f"saved__{ir_path.stem}", tools, app_vhdl=phone)
                row["decision"] = "saved on Confirm" + ("" if phone else "; no .vhd on the phone")
                rows.append(row)
        if not rows:
            sys.exit("No cases/*/attempt-*/raw/*/ir.json found under the evidence folder.")
        notes.append("The IR is the debug export (entity name debug_dump), produced by the same function as the saved "
                     "circuit file. 'decision' is the collector's earlier pin-level result, not a new one.")
    harness_verify(tools, rows, out)
    control = negative_control(rows, tools, out)
    ok = write_reports(rows, out, title, control, notes)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
