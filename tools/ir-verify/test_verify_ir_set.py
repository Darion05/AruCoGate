"""Tests for verify_ir_set.py. The logic tests need nothing; the end-to-end test needs GHDL and the built harness."""

import json
from pathlib import Path
import shutil
import tempfile
import unittest

import verify_ir_set as v

REFERENCE = json.loads(v.REFERENCE.read_text(encoding="utf-8"))["cases"]
HARNESS = v.REPO / "p8b-harness" / "build" / "install" / "p8b-harness" / "bin" / "p8b-harness"


def captured_ir(case_id, mutate=None):
    """An IR as the app would write it for this circuit, with the debug entity name."""
    ir, _, _ = v.reference_to_ir(case_id, REFERENCE[case_id])
    ir["entityName"] = "debug_dump"
    if mutate:
        mutate(ir)
    return ir


class Discover(unittest.TestCase):
    def test_latest_comparison_revision_wins(self):
        with tempfile.TemporaryDirectory() as tmp:
            attempt = Path(tmp) / "engineering" / "e1" / "cases" / "C13" / "attempt-01"
            raw = attempt / "raw" / "20261127_010101"
            raw.mkdir(parents=True)
            (raw / "ir.json").write_text("{}")
            (attempt / "plan.json").write_text(json.dumps({"case": "C13"}))
            (attempt / "comparison.json").write_text(json.dumps({"decision": "manual_review"}))
            (attempt / "comparison-0001.json").write_text(json.dumps({"decision": "correct"}))
            (found,) = list(v.discover(tmp))
            self.assertEqual(found[3], "correct")


class Logic(unittest.TestCase):
    def test_reference_ir_matches_its_reference(self):
        for case_id, case in REFERENCE.items():
            ir = captured_ir(case_id)
            self.assertTrue(v.equivalent(v.ir_model(ir), v.reference_model(case)), case_id)

    def test_wrong_gate_type_is_not_equivalent(self):
        def swap(ir):
            node = next((n for n in ir["nodes"] if n["type"] != "NOT"), None)
            if node:
                node["type"] = "OR" if node["type"] != "OR" else "AND"
        wrong = [c for c in REFERENCE if not v.equivalent(v.ir_model(captured_ir(c, swap)), v.reference_model(REFERENCE[c]))]
        self.assertTrue(wrong, "changing the first gate's type should change the function of at least some circuits")

    def test_port_order_does_not_matter(self):
        ir = captured_ir("C16")
        ir["ports"].reverse()
        self.assertTrue(v.equivalent(v.ir_model(ir), v.reference_model(REFERENCE["C16"])))


@unittest.skipUnless(shutil.which("ghdl") and HARNESS.is_file(), "needs ghdl and the built p8b-harness")
class EndToEnd(unittest.TestCase):
    def test_discover_and_process(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            attempt = tmp / "engineering" / "e1" / "cases" / "C08" / "attempt-01"
            raw = attempt / "raw" / "20261127_010101"
            raw.mkdir(parents=True)
            (attempt / "plan.json").write_text(json.dumps({"case": "C08"}))
            (attempt / "comparison.json").write_text(json.dumps({"decision": "correct"}))
            (raw / "ir.json").write_text(json.dumps(captured_ir("C08")))
            found = list(v.discover(tmp))
            self.assertEqual(len(found), 1)
            label, ir_path, case, decision, phone = found[0]
            self.assertEqual((case, decision, phone), ("C08", "correct", None))
            tools = {"harness": str(HARNESS), "ghdl": shutil.which("ghdl")}
            row = v.process(label, ir_path, tmp / "work", tools, reference_case=REFERENCE["C08"])
            self.assertEqual((row["structure"], row["p8b"], row["simulation"], row["equivalent_to_reference"]),
                             ("pass", "generated", "pass", "yes"))

    def test_phone_vhdl_is_simulated(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            ir_path = tmp / "ir.json"
            ir_path.write_text(json.dumps(captured_ir("C12")))
            tools = {"harness": str(HARNESS), "ghdl": shutil.which("ghdl")}
            first = v.process("a", ir_path, tmp / "a", tools)
            phone = tmp / "c12_r01.vhd"
            phone.write_text(Path(first["vhdl"]).read_text().replace("debug_dump", "c12_r01"))
            row = v.process("b", ir_path, tmp / "b", tools, app_vhdl=phone)
            self.assertEqual(row["phone_vhdl"], "c12_r01.vhd: pass")


if __name__ == "__main__":
    unittest.main()
