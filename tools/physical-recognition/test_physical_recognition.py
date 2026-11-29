"""Controlled fixtures for graph comparison, persistence, protocol and timing."""

from copy import deepcopy
import csv
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from compare_ir import (CORRECT, DETECTION_FAILURE, INCORRECT, MANUAL, compare, compare_export,
                        matching_maps, physical_case, read_json)
from session import (Session, checked_references, copy_fresh, digest, load_aggregator, read_engineering_endorsement,
                     summarize_cases,
                     prompt_review, start_watch, validate_report, watch_capture)
from test_physical_mapping import example_ir, fixture_images, homography

HERE = Path(__file__).resolve().parent
DATASET = HERE / "reference" / "c01-c40.json"
REFERENCES = read_json(DATASET)
CASES = REFERENCES["cases"]
AGGREGATOR = load_aggregator(HERE.parent / "device-timing" / "aggregate_timings.py")
ID1 = "00000000-0000-0000-0000-000000000001"
ID2 = "00000000-0000-0000-0000-000000000002"
ID3 = "00000000-0000-0000-0000-000000000003"
OLD = "20261126_210001"
FIRST = "20261126_210002"
FIRST_DUP = "20261126_210002_2"
SECOND = "20261126_210003"


def make_ir(case):
    graph = physical_case(case)
    ids = {key: (f"different_gate_{key}" if kind == "gate" else f"PORT:different_port_{key}")
           for key, (kind, _) in graph.roles.items()}
    ir = {
        "irVersion": 1, "entityName": "arbitrary",
        "nodes": [{"id": ids[key], "type": label} for key, (kind, label) in graph.roles.items()
                  if kind == "gate"],
        "ports": [{"name": ids[key].split(":", 1)[1], "direction": label, "width": 1}
                  for key, (kind, label) in graph.roles.items() if kind == "port"],
        "edges": [{"id": f"edge_{i}", "sourceNodeId": ids[a], "sourcePort": p, "targetNodeId": ids[b],
                   "targetPort": q, "signalName": f"new_net_{net}"} for i, (a, p, b, q, net) in enumerate(graph.edges)]
    }
    return ir, ids


class GraphTests(unittest.TestCase):
    def test_identical_with_new_ids_order_and_entity(self):
        case = CASES["C03"]
        ir, _ = make_ir(case)
        for field in ("nodes", "ports", "edges"):
            ir[field].reverse()
        self.assertEqual(compare(case, ir)["status"], CORRECT)

    def test_wrong_gate_type(self):
        case = CASES["C01"]
        ir, _ = make_ir(case)
        ir["nodes"][0]["type"] = "OR"
        answer = compare(case, ir)
        self.assertEqual(answer["status"], INCORRECT)
        self.assertTrue(any("Wrong gate type" in d for d in answer["differences"]))

    def test_missing_extra_connection_and_wrong_pin(self):
        case = CASES["C08"]
        ir, ids = make_ir(case)
        ir["edges"][next(i for i, edge in enumerate(ir["edges"])
                         if edge["targetNodeId"] == ids["G2"] and edge["targetPort"] == "A")]["targetPort"] = "B"
        answer = compare(case, ir, ids)
        self.assertEqual(answer["status"], INCORRECT)
        for prefix in ("Missing connection", "Extra connection", "Incorrect terminal association"):
            self.assertTrue(any(d.startswith(prefix) for d in answer["differences"]), answer)

    def test_swapped_physically_distinct_external_inputs(self):
        case = CASES["C01"]
        ir, ids = make_ir(case)
        for edge in ir["edges"]:
            if edge["targetPort"] in ("A", "B"):
                edge["targetPort"] = "B" if edge["targetPort"] == "A" else "A"
        self.assertEqual(compare(case, ir)["status"], MANUAL)
        self.assertEqual(compare(case, ir, ids)["status"], INCORRECT)

    def test_repeated_gate_types_with_ids_and_order_independent(self):
        case = CASES["C17"]
        ir, ids = make_ir(case)
        ir["nodes"].reverse()
        ir["edges"].reverse()
        self.assertEqual(compare(case, ir, ids)["status"], CORRECT)
        self.assertEqual(compare(case, ir)["status"], MANUAL)

    def test_multiple_equal_graph_mappings_must_be_reviewed(self):
        case = {
            "gates": [{"id": name, "type": "NOT"} for name in ("G1", "G2")],
            "ports": [{"id": name, "direction": direction} for name, direction in
                      (("I1", "IN"), ("I2", "IN"), ("O1", "OUT"), ("O2", "OUT"))],
            "nets": [{"id": f"N{i}{pin}", "drivers": [src], "loads": [dst]} for i in (1, 2)
                     for pin, src, dst in (("A", f"I{i}.out", f"G{i}.A"), ("Z", f"G{i}.Z", f"O{i}.in"))],
        }
        ir, ids = make_ir(case)
        answer = compare(case, ir)
        self.assertEqual(answer["status"], MANUAL)
        self.assertIn("Several exact graph mappings", answer["differences"][0])
        self.assertEqual(compare(case, ir, ids)["status"], CORRECT)

    def test_fanout_tied_inputs_and_output_taps(self):
        for name in ("C04", "C08", "C12", "C24", "C26", "C36", "C40"):
            with self.subTest(name=name):
                ir, ids = make_ir(CASES[name])
                self.assertEqual(compare(CASES[name], ir, ids)["status"], CORRECT)
        case = CASES["C08"]
        ir, ids = make_ir(case)
        tap = next(e for e in ir["edges"] if e["sourceNodeId"] == ids["G1"] and e["targetNodeId"] == ids["O1"])
        tap["signalName"] = "incorrect_split"
        result = compare(case, ir)
        self.assertEqual(result["status"], INCORRECT)
        self.assertTrue(any("net membership" in line for line in result["differences"]))
        ir["edges"].remove(tap)
        result = compare(case, ir, ids)
        self.assertEqual(result["status"], INCORRECT)
        self.assertTrue(any("output tap changed" in line for line in result["differences"]))

    def test_merged_nets_and_duplicate_edge(self):
        case = CASES["C01"]
        ir, ids = make_ir(case)
        for e in ir["edges"]:
            e["signalName"] = "merged"
        self.assertEqual(compare(case, ir, ids)["status"], INCORRECT)
        self.assertTrue(any("net membership" in d for d in compare(case, ir)["differences"]))
        ir["edges"].append(deepcopy(ir["edges"][0]))
        self.assertEqual(compare(case, ir)["status"], INCORRECT)

    def test_wrong_ports_and_malformed_ir(self):
        case = CASES["C03"]
        ir, ids = make_ir(case)
        ir["ports"][0]["direction"] = "OUT"
        self.assertIn("Wrong port direction", " ".join(compare(case, ir, ids)["differences"]))
        removed = "PORT:" + ir["ports"].pop(0)["name"]
        ir["edges"] = [edge for edge in ir["edges"]
                       if removed not in (edge["sourceNodeId"], edge["targetNodeId"])]
        self.assertIn("Missing port", " ".join(compare(case, ir)["differences"]))
        self.assertEqual(compare(case, {})["status"], MANUAL)

    def test_reported_detection_failure_takes_precedence_over_matching_ir(self):
        with TemporaryDirectory() as tmp:
            folder = Path(tmp)
            ir, _ = make_ir(CASES["C03"])
            (folder / "ir.json").write_text(json.dumps(ir))
            (folder / "report.txt").write_text("PROBLEM SHOWN TO THE USER: Marker too small\n")
            (folder / "still_raw.png").write_bytes(b"test")
            self.assertEqual(compare_export(CASES["C03"], folder)["status"], DETECTION_FAILURE)
            (folder / "report.txt").unlink()
            self.assertEqual(compare_export(CASES["C03"], folder)["status"], MANUAL)


def review_body(capture, elapsed):
    return f"timing_version=1\ncapture_id={capture}\ntiming_ns.capture_to_review={elapsed}\n".encode()


def result_report(capture, attempt, elapsed, result=100):
    return (review_body(capture, elapsed) +
            f"result_attempt={attempt}\nentity_name=c03_r02\nresult_outcome=generated\n"
            f"timing_ns.confirm_to_result={result}\n".encode())


class FakeDevice:
    def __init__(self):
        self.data = {}
        self.reads = []
        self.hdl = {"old.vhd": b"historical"}

    def review(self, folder, capture, ir, elapsed=1000000, project=None):
        images = fixture_images(CASES["C03"], project or homography(), ir)
        images["report.txt"] += review_body(capture, elapsed)
        self.data.update({f"{folder}/{name}": data for name,data in images.items()})

    def entries(self):
        return {name.split("/", 1)[0] for name in self.data}

    def bundle_files(self, folder):
        return [name.split("/", 1)[1] for name in self.data if name.startswith(folder + "/")]

    def read(self, name):
        self.reads.append(name)
        return self.data[name]

    def vhdl_names(self):
        return self.hdl.keys()

    def vhdl(self, name):
        return self.hdl[name]


class SessionTests(unittest.TestCase):
    def setUp(self):
        scratch = TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name) / "session"
        self.data = {"cases": {"C03": CASES["C03"]}}
        self.raw = json.dumps(self.data).encode()
        self.build = {"serial": "fake", "git_commit": "fake", "installed_apk_sha256": {"base.apk": "fake"}}
        self.session = Session(self.root, self.data, self.raw, self.build)
        self.device = FakeDevice()
        self.ir, _ = example_ir(CASES["C03"])

    def record(self, attempt, bundle, capture, ir, elapsed=1000000):
        session = self.session
        path = session.start("C03", attempt, self.device.entries(), self.device.vhdl_names())
        self.device.review(bundle, capture, ir, elapsed)
        session.bind(path, capture, session.candidates(path, self.device)[capture])
        session.retrieve(path, self.device)
        session.note(path, "met", "fixture")
        return path

    def test_failed_first_is_preserved_and_retake_deduplicates_timings(self):
        self.device.review(OLD, ID3, self.ir)
        incorrect = deepcopy(self.ir)
        incorrect["nodes"][0]["type"] = "AND"
        first = self.record(1, FIRST, ID1, incorrect)
        self.assertEqual(self.session.result("C03", first)["decision"], INCORRECT)
        self.assertEqual(self.session.next_action("C03"), ("capture", 2))
        before = (first / "raw" / FIRST / "ir.json").read_bytes()
        self.session.write_reports(AGGREGATOR)
        first_result = (first / "comparison.json").read_bytes()

        second = self.session.start("C03", 2, self.device.entries(), self.device.vhdl_names())
        self.device.review(SECOND, ID2, self.ir, 2000000)
        for suffix in ("11", "22"):
            name = f"result_{ID2}_1_{suffix}.txt"
            self.device.data[name] = result_report(ID2, 1, 2000000)
        self.device.data[f"result_{ID2}_2_33.txt"] = result_report(ID2, 2, 2000000)
        self.device.data[f"result_{ID3}_1_44.txt"] = result_report(ID3, 1, 1000000)
        self.device.hdl["c03_r02.vhd"] = b"generated"

        resumed = Session(self.root, self.data, self.raw, self.build)
        self.assertEqual(resumed.next_action("C03"), ("collect", 2))
        resumed.bind(second, ID2, resumed.candidates(second, self.device)[ID2])
        resumed.retrieve(second, self.device)
        resumed.note(second, "met", "")
        self.assertEqual(resumed.next_action("C03"), ("done", 2))
        report = resumed.write_reports(AGGREGATOR)
        self.assertEqual(report["first_attempt_pct"], 0.0)
        self.assertEqual(report["cumulative_two_attempt_pct"], 100.0)
        self.assertEqual((first / "raw" / FIRST / "ir.json").read_bytes(), before)
        self.assertEqual((first / "comparison.json").read_bytes(), first_result)
        self.assertEqual((second / "raw" / "c03_r02.vhd").read_bytes(), b"generated")
        self.assertFalse(any(x.startswith(OLD + "/") for x in self.device.reads))
        self.assertNotIn(f"result_{ID3}_1_44.txt", self.device.reads)
        self.assertEqual(resumed.result("C03", second)["timing_reports"], 2)
        with (self.root / "timing.csv").open(encoding="utf-8-sig") as stream:
            rows = list(csv.DictReader(stream))
        overall = {r["stage"]: r for r in rows if r["group"] == "overall"}
        self.assertEqual(overall["capture_to_review"]["count"], "2")
        self.assertEqual(overall["capture_to_review"]["p95_ms"], "2.000000")
        self.assertEqual(overall["confirm_to_result"]["count"], "2")
        self.assertEqual({r["label"] for r in rows if r["group"] == "recognition"},
                         {"correct", "recognition_failed"})

    def test_duplicate_review_and_attempt_are_never_counted_twice(self):
        plan = self.session.start("C03", 1, (), ())
        self.device.review(FIRST, ID1, self.ir)
        self.device.review(FIRST_DUP, ID1, self.ir)
        self.session.bind(plan, ID1, self.session.candidates(plan, self.device)[ID1])
        self.session.retrieve(plan, self.device)
        self.session.note(plan, "met", "")
        with self.assertRaisesRegex(ValueError, "not permitted"):
            self.session.start("C03", 2, (), ())
        with self.assertRaisesRegex(ValueError, "already"):
            self.session.bind(self.session.path("C03", 2), ID1, [FIRST_DUP])
        self.session.write_reports(AGGREGATOR)
        self.assertTrue((plan / "raw" / FIRST_DUP / "report.txt").exists())
        with (self.root / "timing.csv").open(encoding="utf-8-sig") as stream:
            rows = list(csv.DictReader(stream))
        self.assertTrue(all(row["count"] == "1" for row in rows))

    def test_interrupted_collection_and_procedure_review(self):
        plan = self.session.start("C03", 1, (), ())
        self.device.review(FIRST, ID1, self.ir)
        self.session.bind(plan, ID1, [FIRST])
        resumed = Session(self.root, self.data, self.raw, self.build)
        self.assertEqual(resumed.result("C03", plan)["recognition"], MANUAL)
        resumed.retrieve(plan, self.device)
        resumed.note(plan, "deviation", "glare")
        self.assertEqual(resumed.result("C03", plan)["decision"], "procedure_issue")
        self.assertEqual(resumed.next_action("C03"), ("review", 1))
        with self.assertRaisesRegex(ValueError, "not permitted"):
            resumed.start("C03", 2, (), ())
        resumed.note(plan, "met", "corrected recorded condition with evidence")
        self.assertEqual(resumed.result("C03", plan)["decision"], CORRECT)
        self.assertEqual(len(list(plan.glob("note-*.json"))), 2)

    def test_clean_attempt_only_requests_environmental_attestation(self):
        plan = self.session.start("C03", 1, (), ())
        self.device.review(FIRST, ID1, self.ir)
        self.session.bind(plan, ID1, [FIRST])
        self.session.retrieve(plan, self.device)
        with patch("builtins.input", side_effect=["y classroom light"]) as operator, patch("builtins.print"):
            result = prompt_review(self.session, "C03", plan)
        self.assertEqual(operator.call_count, 1)
        self.assertEqual(result["decision"], CORRECT)
        self.assertEqual(result["notes"], "classroom light")
        self.assertEqual(result["physical_evidence"]["status"], "matched")
        self.session.write_reports(AGGREGATOR)
        saved = read_json(plan / "comparison.json")
        self.assertEqual(saved["physical_evidence"]["proposed_map"], result["suggested_map"])

    def test_below_minimum_remains_a_procedure_issue_after_environment_confirmed(self):
        plan = self.session.start("C03", 1, (), ())
        project = lambda p: (360+(p[0]-965)*0.45, 300+(p[1]-790)*0.2)
        self.device.review(FIRST, ID1, self.ir, project=project)
        self.session.bind(plan, ID1, [FIRST])
        self.session.retrieve(plan, self.device)
        self.session.note(plan, "met", "")
        result = self.session.result("C03", plan)
        self.assertEqual(result["physical_evidence"]["marker_size"]["status"], "below_minimum")
        self.assertEqual(result["procedure"], "deviation")
        self.assertEqual(result["decision"], "procedure_issue")

    def test_watch_waits_for_complete_export_and_uses_block_attestation(self):
        folder = self.session.start("C03", 1, (), ())
        self.device.review(FIRST, ID1, self.ir)
        ir_path = f"{FIRST}/ir.json"
        saved_ir = self.device.data.pop(ir_path)
        self.assertEqual(self.session.candidates(folder, self.device, ready_only=True), {})
        with patch("builtins.input", return_value="y"), patch("builtins.print"):
            attestation = start_watch(self.session)
        with patch("session.watch_key", return_value=""), patch(
                "session.time.sleep", side_effect=lambda _: self.device.data.update({ir_path: saved_ir})), patch("builtins.print"):
            self.assertTrue(watch_capture(self.session, folder, self.device, attestation))
        self.session.retrieve(folder, self.device, watch=True)
        result = self.session.result("C03", folder)
        self.assertEqual(result["decision"], CORRECT)
        self.assertIn(attestation, result["notes"])
        self.assertTrue((self.root / attestation).is_file())

    def test_watch_deviation_holds_attempt_after_collection(self):
        folder = self.session.start("C03", 1, (), ())
        self.device.review(FIRST, ID1, self.ir)
        with patch("session.watch_key", side_effect=["d", ""]), patch(
                "session.time.sleep"), patch("builtins.input", return_value="glare"), patch("builtins.print"):
            self.assertTrue(watch_capture(self.session, folder, self.device, "controlled-watch"))
        self.session.retrieve(folder, self.device, watch=True)
        result = self.session.result("C03", folder)
        self.assertEqual(result["decision"], "procedure_issue")
        self.assertEqual(result["notes"], "glare")
        self.assertEqual(self.session.next_action("C03"), ("review", 1))

    def test_raw_file_conflicts_and_result_capture_mismatch(self):
        path = self.root / "example.txt"
        copy_fresh(path, b"original")
        copy_fresh(path, b"original")
        with self.assertRaisesRegex(ValueError, "changed"):
            copy_fresh(path, b"replacement")
        self.assertEqual(path.read_bytes(), b"original")
        with self.assertRaisesRegex(ValueError, "disagrees"):
            validate_report(result_report(ID1, 2, 10), f"result_{ID2}_2_44.txt")
        with self.assertRaisesRegex(ValueError, "disagrees"):
            validate_report(result_report(ID2, 1, 10), f"result_{ID2}_2_44.txt")
        with self.assertRaisesRegex(ValueError, "different device"):
            Session(self.root, self.data, self.raw, {**self.build, "serial": "different"})


class ProtocolTests(unittest.TestCase):
    def test_incomplete_and_rates_use_all_40(self):
        sample = [{"case": f"C{i:02}", "attempt": 1, "decision": CORRECT if i <= 30 else INCORRECT}
                  for i in range(1, 41)]
        incomplete = summarize_cases(CASES, sample[:-1])
        self.assertEqual(incomplete["denominator"], 40)
        self.assertIsNone(incomplete["first_attempt_pct"])
        self.assertIsNone(incomplete["cumulative_two_attempt_pct"])
        no_retries = summarize_cases(CASES, sample)
        self.assertEqual(no_retries["first_attempt_pct"], 75.0)
        self.assertIsNone(no_retries["cumulative_two_attempt_pct"])
        retakes = [{"case": f"C{i:02}", "attempt": 2, "decision": CORRECT if i <= 36 else DETECTION_FAILURE}
                   for i in range(31, 41)]
        final = summarize_cases(CASES, sample + retakes)
        self.assertEqual(final["first_attempt_pct"], 75.0)
        self.assertEqual(final["cumulative_two_attempt_pct"], 90.0)

    def test_formal_needs_approval_and_pilot_reuse_requires_opt_in(self):
        with self.assertRaisesRegex(ValueError, "threshold approval"):
            checked_references(DATASET, "formal", DATASET, None)
        with self.assertRaisesRegex(ValueError, "pilot|Pilot"):
            checked_references(DATASET, "pilot", DATASET, None)
        with TemporaryDirectory() as tmp:
            proof = Path(tmp) / "artificial-test-record.json"
            proof.write_text(json.dumps({"dataset_sha256": digest(DATASET.read_bytes()),
                "reference_review_record": "artificial-reference-test-token",
                "threshold_approval_record": "artificial-threshold-test-token",
                "first_attempt_threshold_pct": 70, "cumulative_threshold_pct": 80}))
            checked_references(DATASET, "formal", DATASET, proof)

    def test_printed_pilot_scopes_both_rates_and_records_reference_reuse(self):
        pilot, raw = checked_references(DATASET, "pilot", DATASET, None, reuse_printed_pilot=True)
        cases = pilot["cases"]
        expected = ("C01", "C08", "C12", "C16", "C24", "C27", "C32", "C36")
        self.assertEqual(tuple(cases), expected)
        self.assertEqual([len(case["gates"]) for case in cases.values()], list(range(1, 9)))
        self.assertEqual(pilot["pilot_design"]["source_reference_sha256"], digest(DATASET.read_bytes()))
        self.assertEqual(json.loads(raw), pilot)
        self.assertEqual(len(read_json(DATASET)["cases"]), 40)
        with self.assertRaisesRegex(ValueError, "only in pilot mode"):
            checked_references(DATASET, "formal", DATASET, None, reuse_printed_pilot=True)
        with TemporaryDirectory() as tmp:
            session = Session(Path(tmp), pilot, raw, {"mode": "pilot"})
            progress = session.write_reports(AGGREGATOR)
            self.assertEqual(progress["denominator"], 8)
            self.assertEqual(progress["pilot_design"]["reused_printed_arrangements"], list(expected))
        rows = [{"case": case, "attempt": 1, "decision": CORRECT if i < 6 else INCORRECT}
                for i, case in enumerate(cases)]
        rows += [{"case": "C32", "attempt": 2, "decision": CORRECT},
                 {"case": "C36", "attempt": 2, "decision": DETECTION_FAILURE}]
        scores = summarize_cases(cases, rows)
        self.assertEqual(scores["first_attempt_pct"], 75.0)
        self.assertEqual(scores["cumulative_two_attempt_pct"], 87.5)

    def test_engineering_endorsement_freezes_full_session_and_rejects_reused_capture(self):
        references, raw = checked_references(DATASET, "engineering", DATASET, None)
        with TemporaryDirectory() as tmp:
            evidence = Path(tmp)
            root = evidence / "engineering" / "engineering-check"
            endorsement_path = evidence / "controlled-technical-endorsement.json"
            record = {
                "session": root.name, "dataset_sha256": digest(raw),
                "classification": "pre-acceptance engineering verification",
                "manager_confirmation": "outstanding", "thresholds_frozen": True,
                "reference_review": "controlled fixture", "technical_endorsement": "controlled fixture",
                "first_attempt_threshold_pct": 90, "cumulative_threshold_pct": 95,
            }
            endorsement_path.write_text(json.dumps(record))
            self.assertEqual(read_engineering_endorsement(endorsement_path, root.name, raw), record)
            prior = evidence / "pilot" / "old" / "cases" / "C03" / "attempt-01"
            prior.mkdir(parents=True)
            (prior / "selection.json").write_text(json.dumps({"capture_id": ID1}))
            build = {"mode": "engineering", "engineering_endorsement": record}
            session = Session(root, references, raw, build)
            plan = session.start("C03", 1, (), ())
            with self.assertRaisesRegex(ValueError, "different session"):
                session.bind(plan, ID1, [FIRST])
            session.bind(plan, ID2, [FIRST])
            summary = session.write_reports(AGGREGATOR)
            self.assertEqual(summary["denominator"], 40)
            self.assertEqual(summary["engineering_verification"], record)
            self.assertNotIn("endorsed_thresholds_met", summary)
            changed = {**build, "engineering_endorsement": {**record, "first_attempt_threshold_pct": 92}}
            with self.assertRaisesRegex(ValueError, "different device, build, approval or reference dataset"):
                Session(root, references, raw, changed)
            with self.assertRaisesRegex(ValueError, "frozen technical endorsement"):
                read_engineering_endorsement(endorsement_path, "wrong-session", raw)

    def test_reference_distribution_distinctness_and_pin_coverage(self):
        seen = []
        self.assertEqual(len(CASES), 40)
        for i, (name, case) in enumerate(CASES.items(), 1):
            self.assertEqual(name, f"C{i:02}")
            self.assertEqual(len(case["gates"]), (i-1)//5+1)
            graph = physical_case(case)
            pins = {terminal for net in case["nets"] for terminal in net["drivers"] + net["loads"]}
            for gate in case["gates"]:
                required = "AZ" if gate["type"] == "NOT" else "ABZ"
                self.assertTrue(all(f"{gate['id']}.{pin}" in pins for pin in required))
            self.assertTrue(all(not matching_maps(other, graph)[0] for other in seen))
            seen.append(graph)
        self.assertEqual({key for key, case in CASES.items() if any(p.get("implicit") for p in case["ports"])},
                         {"C04", "C05", "C19", "C24"})


if __name__ == "__main__":
    unittest.main(verbosity=2)
