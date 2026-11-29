"""Image and metadata fixtures for the physical mapping boundary."""

from copy import deepcopy
from dataclasses import replace
import json
import math
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from compare_ir import CORRECT, INCORRECT, MANUAL, compare_export, physical_case, read_json
from physical_mapping import (GATE_TYPES, MARKER_CODES, ObservedMarker, capture_geometry, center,
                              endpoint_covariances, fit_board, port_correspondence, printed_corners, side_lengths)

HERE = Path(__file__).resolve().parent
CASES = read_json(HERE / "reference" / "c01-c40.json")["cases"]


def homography(origin=(965, 790), destination=(360, 325), scale=0.60, angle=0.0, perspective=(0, 0)):
    # Independent forward generator. Neither the mapper's fit nor its node/port
    # assignment is used to generate the image coordinates or expected IDs.
    cs, sn = math.cos(math.radians(angle)), math.sin(math.radians(angle))
    def project(point):
        x, y = point[0]-origin[0], point[1]-origin[1]
        w = 1 + perspective[0]*x + perspective[1]*y
        return (destination[0] + scale * (cs*x-sn*y) / w,
                destination[1] + scale * (sn*x+cs*y) / w)
    return project


def example_ir(case):
    graph = physical_case(case)
    mapping = {gate["id"]: f"node_{i}" for i,gate in enumerate(case["gates"],1)}
    mapping.update({port["id"]: f"PORT:p_{60-i}" for i,port in enumerate(case["ports"])})
    data = {
        "irVersion": 1,
        "nodes": [{"id": mapping[v], "type": label} for v, (kind, label) in graph.roles.items() if kind == "gate"],
        "ports": [{"name": mapping[v][5:], "direction": label, "width": 1}
                  for v, (kind, label) in graph.roles.items() if kind == "port"],
        "edges": [{"sourceNodeId": mapping[a], "sourcePort": p, "targetNodeId": mapping[b],
                   "targetPort": q, "signalName": n} for a,p,b,q,n in graph.edges],
    }
    return data, mapping


def fixture_images(case, project, ir, size=(720, 650), port_locations=None, occlude=False):
    import pymupdf

    def fill(page, points, rgb):
        page.draw_polyline(list(points), closePath=True, color=None, fill=rgb)

    with pymupdf.open() as original, pymupdf.open() as annotations:
        page = original.new_page(width=size[0], height=size[1])
        annotated = annotations.new_page(width=size[0], height=size[1])
        for gate in case["gates"]:
            a, b, _, d = printed_corners(gate)

            def coordinates(x, y):
                return project((a[0]+(b[0]-a[0])*x/6+(d[0]-a[0])*y/6,
                                a[1]+(b[1]-a[1])*x/6+(d[1]-a[1])*y/6))

            marker = tuple(map(project, printed_corners(gate)))
            fill(page, marker, (0, 0, 0))
            code = MARKER_CODES[gate["marker_id"]]
            for i in range(16):
                if (code >> (15-i)) & 1:
                    x, y = i%4 + 1, i//4 + 1
                    fill(page, (coordinates(x,y), coordinates(x+1,y), coordinates(x+1,y+1), coordinates(x,y+1)),
                         (1, 1, 1))
        annotated.show_pdf_page(annotated.rect, original, 0)
        metadata, sides = [], []
        for gate in case["gates"]:
            corners = tuple(map(project, printed_corners(gate)))
            x,y = center(corners)
            mean = sum(side_lengths(corners))/4
            sides.append(mean)
            metadata.append((x, f"  marker id {gate['marker_id']} ({GATE_TYPES[gate['marker_id']]}): "
                                f"centre ({x:.1f}, {y:.1f}), side {mean:.1f} px"))
            annotated.draw_polyline(corners, closePath=True, color=(0,1,0), width=1.5*max(1.5,*[n/800 for n in size]),
                                    lineCap=1)
            if occlude:
                # Fixture is upright. Mimic a port label covering most of the
                # marker's right edge while leaving its two end sections visible.
                right = corners[1][0]
                top, bottom = corners[1][1], corners[2][1]
                annotated.draw_rect((right-8, top+(bottom-top)*0.16, right+58, top+(bottom-top)*0.84),
                                    color=None, fill=(1,0.65,0.25))
        lines = [f"detection frame size: {size[0]} x {size[1]} px",
                 f"markers: {len(sides)}, median marker side: {sorted(sides)[len(sides)//2]:.1f} px"]
        lines += [line for _,line in sorted(metadata)]
        lines += ["== GRAPH", "Edges in detail:", "  intentionally omitted from geometry fixtures", "Circuit ports:"]
        if port_locations is None:
            port_locations = {p["name"]: project(ref.get("end") or ref["anchor"])
                              for ref,p in zip(case["ports"],ir["ports"])}
        for port in ir["ports"]:
            x,y = port_locations[port["name"]]
            lines.append(f"  {port['name']} ({port['direction']}), free end at ({x:.1f}, {y:.1f})")
        lines += ["ALL issues", "== LIVE FRAME", "  marker id 0 (AND): centre (5.0, 5.0), side 10.0 px"]
        return {"still_raw.png": page.get_pixmap().tobytes("png"),
                "still_overlay.png": annotated.get_pixmap().tobytes("png"),
                "report.txt": ("== STILL (geometry fixture) ==\n" + "\n".join(lines) + "\n").encode(),
                "ir.json": json.dumps(ir).encode()}


class PhysicalMappingTests(unittest.TestCase):
    def setUp(self):
        work = TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.folder = Path(work.name)

    def capture(self, case_name, project, size=(720,650), observed_locations=None):
        case = CASES[case_name]
        data, expected = example_ir(case)
        images = fixture_images(case, project, data, size, observed_locations)
        for name, contents in images.items():
            (self.folder / name).write_bytes(contents)
        return case, data, expected

    def test_scaled_translated_and_rotated_capture_with_two_inputs(self):
        for angle, scale, destination in ((0,0.50,(355,300)), (91,0.55,(300,315)), (179,0.67,(350,324)),
                                           (-72,0.48,(390,297))):
            with self.subTest(angle=angle, scale=scale, destination=destination):
                case, _, expected = self.capture("C01", homography(angle=angle,scale=scale,destination=destination))
                result = compare_export(case, self.folder)
                self.assertEqual(result["status"], CORRECT, result["physical_evidence"]["reasons"])
                self.assertEqual(result["suggested_map"], expected)
                self.assertFalse(result["requires_operator_mapping"])
                self.assertEqual(result["physical_evidence"]["marker_size"]["status"], "meets_minimum")
                self.assertEqual(result["physical_evidence"]["markers"][0]["printed_id"],0)

    def test_perspective_with_repeated_gate_types(self):
        project = homography(angle=-33,scale=0.78,perspective=(0.00021,-0.00027),destination=(500,430))
        case, _, expected = self.capture("C12", project, size=(1060,870))
        evidence = compare_export(case, self.folder)["physical_evidence"]
        self.assertEqual(evidence["status"], "matched", evidence["reasons"])
        self.assertEqual(evidence["proposed_map"], expected)
        self.assertEqual(evidence["gates"]["G2"]["observed_ir_id"], "node_2")
        self.assertEqual(evidence["gates"]["G3"]["observed_ir_id"], "node_3")
        self.assertLess(evidence["projection"]["max_marker_corner_error_px"], 2.0)
        self.assertTrue(all(p["error_px"] < 7 for p in evidence["ports"].values()))

    def test_swapped_a_b_fails_with_same_geometry(self):
        case, device, expected = self.capture("C01", homography(angle=-53,perspective=(0.0002,0.00015)))
        initial = compare_export(case, self.folder)
        self.assertEqual(initial["status"], CORRECT, initial["physical_evidence"]["reasons"])
        altered = deepcopy(device)
        for edge in altered["edges"]:
            if edge["targetPort"] in ("A","B"):
                edge["targetPort"] = "A" if edge["targetPort"] == "B" else "B"
        (self.folder / "ir.json").write_text(json.dumps(altered))
        result = compare_export(case, self.folder)
        self.assertEqual(result["status"], INCORRECT)
        self.assertEqual(result["suggested_map"], expected)
        self.assertEqual(result["physical_evidence"], initial["physical_evidence"])
        self.assertTrue(any("Incorrect terminal association" in s for s in result["differences"]))

    def test_port_direction_cannot_influence_mapping(self):
        case, device, expected = self.capture("C03", homography(angle=161))
        for port in device["ports"]:
            port["direction"] = "OUT" if port["direction"] == "IN" else "IN"
        (self.folder / "ir.json").write_text(json.dumps(device))
        result = compare_export(case, self.folder)
        self.assertEqual(result["status"], INCORRECT)
        self.assertEqual(result["suggested_map"], expected)
        self.assertTrue(any("Wrong port direction" in s for s in result["differences"]))

    def test_ambiguous_coincident_endpoints_require_review(self):
        project = homography()
        case = CASES["C01"]
        data, _ = example_ir(case)
        common = project((561,788))
        locations = {p["name"]: (project(case["ports"][2]["end"]) if i == 2 else common)
                     for i,p in enumerate(data["ports"])}
        case, _, _ = self.capture("C01", project, observed_locations=locations)
        result = compare_export(case, self.folder)
        self.assertEqual(result["status"], MANUAL)
        self.assertTrue(result["requires_operator_mapping"])
        self.assertFalse(result["physical_evidence"]["complete_proposal"])
        self.assertTrue(any("ambiguous" in reason for reason in result["differences"]))

    def test_missing_overlay_prevents_unverified_match(self):
        case, _, _ = self.capture("C03", homography())
        (self.folder / "still_overlay.png").unlink()
        result = compare_export(case, self.folder)
        self.assertEqual(result["status"], MANUAL)
        self.assertEqual(result["physical_evidence"]["marker_size"]["status"], "unverified")
        self.assertTrue(result["requires_operator_mapping"])

    def test_minimum_uses_shortest_side_not_reported_mean(self):
        project = lambda p: (360+(p[0]-965)*0.45, 300+(p[1]-790)*0.20)
        case, ir, _ = self.capture("C01", project)
        report = (self.folder / "report.txt").read_text()
        evidence = capture_geometry(case, ir, self.folder, report)
        size = evidence["marker_size"]
        self.assertEqual(size["status"], "below_minimum")
        self.assertLess(size["shortest_detected_side_px"],40)
        self.assertGreater(size["smallest_reported_mean_px"],40)

    def test_borderline_marker_is_not_verified(self):
        scale = 40 / CASES["C03"]["gates"][0]["side"]
        case, ir, _ = self.capture("C03", homography(scale=scale))
        report = (self.folder / "report.txt").read_text()
        [marker] = capture_geometry(case, ir, self.folder, report)["markers"]
        self.assertTrue(all(38 < side < 42 for side in marker["side_lengths_px"]))
        self.assertEqual(capture_geometry(case, ir, self.folder, report)["marker_size"]["status"],"borderline")



    def test_port_label_partly_obscuring_outline(self):
        case = CASES["C01"]
        ir, expected = example_ir(case)
        for name, contents in fixture_images(case, homography(scale=0.47), ir, occlude=True).items():
            (self.folder / name).write_bytes(contents)
        result = compare_export(case, self.folder)
        self.assertEqual(result["status"], CORRECT, result["physical_evidence"]["reasons"])
        self.assertEqual(result["suggested_map"], expected)

    def test_clipped_reference_endpoint_does_not_pass(self):
        case,_,_ = self.capture("C01", homography(destination=(230,325),scale=0.60))
        result = compare_export(case, self.folder)
        self.assertEqual(result["status"], MANUAL)
        self.assertTrue(any("outside the analyzed image" in r for r in result["differences"]))


class CapturedProjectionTests(unittest.TestCase):
    def test_pose_uses_all_markers_in_engineering_captures(self):
        captured = read_json(HERE / "fixtures" / "engineering_projection.json")["cases"]
        # Printed terminal labels are ordered by their physical position. The
        # C25 upper input is in_b even though the IR lists in_a first.
        input_order = {"C13": "abcd", "C25": "bacd", "C31": "abcd", "C36": "abcd"}
        for case_id, snapshot in captured.items():
            with self.subTest(case=case_id):
                case = CASES[case_id]
                markers = [ObservedMarker(*item) for item in snapshot["markers"]]
                points = [port["end"] for port in case["ports"]]
                order, pose, reference, observed, errors = fit_board(case["gates"], markers, points)
                self.assertEqual(order, tuple(range(len(markers))))
                self.assertLess(max(errors), 3.0)
                rms = math.sqrt(sum(error ** 2 for error in errors) / len(errors))
                projection_error = endpoint_covariances(reference, observed, points, rms)
                ports, _, issues = port_correspondence(
                    case["ports"], points, snapshot["endpoints_px"], pose, projection_error,
                    case["gates"], snapshot["image_size_px"])
                self.assertEqual(issues, [])
                expected = {f"I{i}": f"PORT:in_{suffix}" for i,suffix in enumerate(input_order[case_id], 1)}
                expected["O1"] = "PORT:out_z"
                if case_id == "C25":
                    expected["O2"] = "PORT:out_z1"
                self.assertEqual(ports, expected)

    def test_well_spread_pose_seeds_with_many_identical_marker_ids(self):
        case = CASES["C36"]
        snapshot = read_json(HERE / "fixtures" / "engineering_projection.json")["cases"]["C36"]
        markers = [replace(ObservedMarker(*item), printed_id=0) for item in reversed(snapshot["markers"])]
        gates = [{**gate, "marker_id": 0} for gate in case["gates"]]
        order, _, _, _, errors = fit_board(gates, markers, [port["end"] for port in case["ports"]])
        self.assertEqual(order, tuple(reversed(range(len(gates)))))
        self.assertLess(max(errors), 3.0)
