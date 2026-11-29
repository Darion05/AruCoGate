"""Collect on-device AruCoGate debug evidence and track physical recognition attempts."""

import argparse
from collections import Counter, defaultdict
from contextlib import contextmanager
import csv
from datetime import datetime, timezone
import hashlib
import importlib.util
from io import StringIO
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
from tempfile import NamedTemporaryFile

from compare_ir import (CORRECT, DETECTION_FAILURE, INCORRECT, MANUAL, compare_export,
                        physical_case, read_json, report_fields, review_hints)

PACKAGE = "com.arucogate"
REMOTE = f"/sdcard/Android/data/{PACKAGE}/files/debug"
MODEL = "SM-G991U"
BUNDLE = re.compile(r"\d{8}_\d{6}(?:_[1-9]\d*)?")
RESULT = re.compile(r"result_([0-9a-f-]{36})_([1-9]\d*)_\d+\.txt")
SAFE = re.compile(r"[A-Za-z0-9][A-Za-z0-9_-]{0,63}")
ENTITY = re.compile(r"[a-z][a-z0-9_]{0,63}")
REVIEW_FILES = ("still_raw.png", "still_overlay.png", "live_raw.png", "live_overlay.png",
                "report.txt", "ir.json")
RESOLVED = {CORRECT, INCORRECT, DETECTION_FAILURE}
FAILED = {INCORRECT, DETECTION_FAILURE}
PRINTED_PILOT_CASES = ("C01", "C08", "C12", "C16", "C24", "C27", "C32", "C36")
TIMING_FIELDS = ("group", "label", "stage", "count", "min_ms", "mean_ms", "median_ms", "p95_ms", "max_ms")
RESULT_FIELDS = ("case", "gate_count", "attempt", "capture_id", "recognition", "procedure",
                 "decision", "capture_conditions", "notes", "timing_reports", "differences", "evidence")


def utc_now():
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def atomic_write(path, data, *, replace=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists() and not replace:
        raise FileExistsError(f"Evidence already exists: {path}")
    with NamedTemporaryFile(dir=path.parent, prefix=".writing-", delete=False) as stream:
        scratch = Path(stream.name)
        stream.write(data)
        stream.flush()
        os.fsync(stream.fileno())
    try:
        os.replace(scratch, path)
    finally:
        if scratch.exists():
            scratch.unlink()


def write_json(path, value):
    atomic_write(path, (json.dumps(value, indent=2, ensure_ascii=False) + "\n").encode("utf-8"))


def copy_fresh(path, data):
    if path.exists():
        if path.read_bytes() != data:
            raise ValueError(f"Device evidence changed after collection: {path}")
    else:
        atomic_write(path, data)


@contextmanager
def session_lock(root):
    root.mkdir(parents=True, exist_ok=True)
    with (root / ".runner.lock").open("a+b") as lock:
        if os.name == "nt":
            import msvcrt
            lock.seek(0)
            try:
                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            except OSError as error:
                raise ValueError(f"Another collector is using {root}") from error
        else:
            import fcntl
            try:
                fcntl.flock(lock.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            except OSError as error:
                raise ValueError(f"Another collector is using {root}") from error
        yield  # the operating system releases the lock on exit or process failure


class Device:
    def __init__(self, adb, serial):
        self.adb = adb
        self.serial = serial

    def run(self, *args, optional=False):
        cmd = [self.adb, "-s", self.serial, *args]
        result = subprocess.run(cmd, capture_output=True, timeout=45)
        if result.returncode:
            if optional:
                return None
            message = (result.stderr or result.stdout).decode("utf-8", errors="replace").strip()
            raise ValueError(f"ADB {args[:2]} failed: {message}")
        return result.stdout

    def shell(self, *args, optional=False):
        data = self.run("shell", *args, optional=optional)
        return None if data is None else data.decode("utf-8", errors="replace").strip()

    def build_metadata(self, repo):
        model = self.shell("getprop", "ro.product.model")
        release = self.shell("getprop", "ro.build.version.release")
        sdk = self.shell("getprop", "ro.build.version.sdk")
        if (model, release, sdk) != (MODEL, "15", "35"):
            raise ValueError(f"Expected {MODEL} / Android 15 / API 35, found {model} / {release} / API {sdk}")
        paths = self.shell("pm", "path", "--user", "0", PACKAGE)
        metadata = self.shell("dumpsys", "package", PACKAGE)
        if "DEBUGGABLE" not in metadata or not paths.startswith("package:"):
            raise ValueError("The installed AruCoGate package must be debuggable")
        apk_hashes = {}
        for entry in paths.splitlines():
            if not entry.startswith("package:"):
                continue
            apk = entry.removeprefix("package:")
            if not re.fullmatch(r"/[A-Za-z0-9_/=.+~-]+\.apk", apk):
                raise ValueError(f"Unexpected Android APK path {apk}")
            hashes = self.shell("sha256sum", apk)
            fingerprint = re.match(r"[0-9a-f]{64}\b", hashes or "")
            if not fingerprint:
                raise ValueError(f"Could not fingerprint Android package {apk}")
            apk_hashes[apk.rsplit("/", 1)[-1]] = fingerprint.group()
        if not apk_hashes:
            raise ValueError("Could not fingerprint the installed application")
        local_apk = repo / "app" / "build" / "outputs" / "apk" / "debug" / "AruCoGate-debug.apk"
        local_matches = (local_apk.is_file() and len(apk_hashes) == 1
                         and digest(local_apk.read_bytes()) == next(iter(apk_hashes.values())))
        return {"serial": self.serial, "model": model, "android": release, "api": sdk,
                "package": PACKAGE, "installed_apk_sha256": apk_hashes,
                "package_metadata": [line.strip() for line in metadata.splitlines()
                                     if any(key in line for key in ("versionName=", "versionCode=", "lastUpdateTime="))],
                "local_debug_apk_matches": local_matches}

    def entries(self):
        listing = self.shell("ls", "-1", REMOTE, optional=True)
        if listing is None:
            state = self.shell(f"if [ -d {REMOTE} ]; then echo present; elif [ -d /sdcard/Android/data/{PACKAGE} ]; then echo absent; fi")
            if state != "absent":
                raise ValueError("Could not list the phone's AruCoGate debug directory")
            return set()
        return {name for name in listing.splitlines() if BUNDLE.fullmatch(name) or RESULT.fullmatch(name)}

    def bundle_files(self, name):
        return self.shell("ls", "-1", f"{REMOTE}/{name}").splitlines()

    def read(self, name):
        return self.run("exec-out", "cat", f"{REMOTE}/{name}")

    def vhdl_names(self):
        listing = self.shell("run-as", PACKAGE, "ls", "-1", "files/vhdl", optional=True)
        return [] if not listing else [x for x in listing.splitlines()
                                       if x.endswith(".vhd") and ENTITY.fullmatch(x[:-4])]

    def vhdl(self, name):
        return self.run("exec-out", "run-as", PACKAGE, "cat", f"files/vhdl/{name}", optional=True)


def checked_references(path, mode, formal_dataset, approval, *, reuse_printed_pilot=False):
    if reuse_printed_pilot and mode != "pilot":
        raise ValueError("--reuse-printed-pilot is available only in pilot mode")
    raw = path.read_bytes()
    references = json.loads(raw.decode("utf-8-sig"))
    cases = references["cases"]
    if references["schema_version"] != 1 or not cases:
        raise ValueError("Expected a nonempty version 1 reference dataset")
    for name, case in cases.items():
        if not SAFE.fullmatch(name) or name.upper() != name:
            raise ValueError(f"Invalid reference case ID {name}")
        physical_case(case)
    if reuse_printed_pilot:
        if set(cases) != {f"C{i:02}" for i in range(1, 41)}:
            raise ValueError("Printed pilot requires the complete C01–C40 reference dataset")
        selected = {name: cases[name] for name in PRINTED_PILOT_CASES}
        if Counter(len(case["gates"]) for case in selected.values()) != {n: 1 for n in range(1, 9)}:
            raise ValueError("Printed pilot must have one arrangement at each gate count")
        blocked = [name for name, case in selected.items() if any(c["blocking"] for c in case.get("concerns", []))]
        if blocked:
            raise ValueError("Pilot reference cases still require review: " + ", ".join(blocked))
        references["cases"] = selected
        references["pilot_design"] = {
            "reused_printed_arrangements": list(PRINTED_PILOT_CASES),
            "source_reference_sha256": digest(raw),
            "capture_requirement": "Fresh photographs in a separate pilot session.",
            "limitation": (
                "The eight printed arrangements also appear in the formal set. Fresh captures provide new "
                "observations with the same designs, so the pilot is not an independent arrangement sample. "
                "Each arrangement contributes 12.5 percentage points to a pilot rate."
            ),
        }
        raw = (json.dumps(references, indent=2, ensure_ascii=False) + "\n").encode("utf-8")
    elif mode == "pilot":
        base = read_json(formal_dataset)
        if path.resolve() == formal_dataset.resolve() or (
                references.get("source") and references["source"].get("sha256")
                and references["source"].get("sha256") == base["source"]["sha256"]):
            raise ValueError("Pilot requires its own independently reviewed arrangements")
    if mode in ("engineering", "formal"):
        if set(cases) != {f"C{i:02}" for i in range(1, 41)} or Counter(
                len(entry["gates"]) for entry in cases.values()) != {n: 5 for n in range(1, 9)}:
            raise ValueError("This run requires C01–C40, five arrangements per gate count")
        blocked = [name for name, case in cases.items() if any(c["blocking"] for c in case.get("concerns", []))]
        if blocked:
            raise ValueError("Reference cases still require review: " + ", ".join(blocked))
    if mode == "formal":
        info = read_json(approval) if approval else {}
        if info.get("dataset_sha256", "").lower() != digest(raw) or not all(
                isinstance(info.get(key), str) and info[key].strip()
                for key in ("reference_review_record", "threshold_approval_record")):
            raise ValueError("Formal assessment requires a reference review and threshold approval for this dataset")
        values = [info.get(key) for key in ("first_attempt_threshold_pct", "cumulative_threshold_pct")]
        if any(type(x) not in (int, float) or not 0 <= x <= 100 for x in values):
            raise ValueError("Formal assessment requires both approved threshold percentages")
    return references, raw


def read_engineering_endorsement(path, name, raw):
    record = read_json(path) if path else {}
    if (record.get("session") != name
            or record.get("dataset_sha256") != digest(raw)
            or record.get("classification") != "pre-acceptance engineering verification"
            or record.get("manager_confirmation") != "outstanding"
            or record.get("thresholds_frozen") is not True
            or not record.get("reference_review") or not record.get("technical_endorsement")):
        raise ValueError("This run needs the frozen technical endorsement for the reviewed dataset and session")
    first = record.get("first_attempt_threshold_pct")
    cumulative = record.get("cumulative_threshold_pct")
    if (type(first) not in (int, float) or type(cumulative) not in (int, float)
            or not 0 <= first <= cumulative <= 100):
        raise ValueError("Frozen engineering thresholds must be valid percentages")
    return record


def validate_report(data, entry, capture=None):
    fields = report_fields(data.decode("utf-8-sig"))
    capture_id = fields.get("capture_id")
    if not capture_id or not re.fullmatch(r"[a-z0-9-]{1,64}", capture_id):
        raise ValueError(f"No valid capture ID in {entry}")
    if capture is not None and capture_id != capture:
        raise ValueError(f"Capture ID disagrees with the file association in {entry}")
    if match := RESULT.fullmatch(entry):
        if (fields.get("timing_version"), capture_id, fields.get("result_attempt")) != ("1", *match.groups()):
            raise ValueError(f"Result timing metadata disagrees with {entry}")
    return fields


class Session:
    def __init__(self, root, references, raw, build):
        self.root = root
        self.cases = references["cases"]
        self.pilot_design = references.get("pilot_design")
        self.engineering_endorsement = build.get("engineering_endorsement")
        self.prior_captures = set()
        if self.engineering_endorsement:
            for selection in root.parent.parent.glob("*/*/cases/*/attempt-*/selection.json"):
                if selection.parents[3] == root:
                    continue
                try:
                    capture = read_json(selection).get("capture_id")
                except (OSError, ValueError, AttributeError):
                    continue
                if isinstance(capture, str) and capture:
                    self.prior_captures.add(capture)
        metadata = root / "session.json"
        fingerprint = digest(raw)
        if metadata.exists():
            old = read_json(metadata)
            current = {k: v for k, v in build.items() if k != "local_debug_apk_matches"}
            previous = {k: v for k, v in old["build"].items() if k != "local_debug_apk_matches"}
            if old["dataset_sha256"] != fingerprint or current != previous:
                raise ValueError("Session has a different device, build, approval or reference dataset")
        else:
            write_json(metadata, {"created_utc": utc_now(), "build": build, "dataset_sha256": fingerprint})
        copy_fresh(root / "reference.json", raw)

    def attempts(self):
        return sorted(self.root.glob("cases/*/attempt-*/plan.json"))

    def path(self, case, number):
        return self.root / "cases" / case / f"attempt-{number:02}"

    def next_action(self, case):
        for number in (1, 2):
            folder = self.path(case, number)
            if not (folder / "plan.json").is_file():
                return "capture", number
            if not (folder / "selection.json").is_file():
                return "collect", number
            result = self.result(case, folder)
            if result["decision"] not in RESOLVED:
                return "review", number
            if result["decision"] == CORRECT:
                return "done", number
        return "done", 2

    def start(self, case, number, baseline, vhdl):
        if self.next_action(case) != ("capture", number):
            raise ValueError(f"{case} attempt {number} is not permitted")
        folder = self.path(case, number)
        write_json(folder / "plan.json", {"case": case, "attempt": number, "started_utc": utc_now(),
                                         "debug_baseline": sorted(baseline), "vhdl_baseline": sorted(vhdl)})
        return folder

    def selected_captures(self):
        found = {}
        for plan in self.attempts():
            selected = plan.parent / "selection.json"
            if selected.exists():
                capture = read_json(selected).get("capture_id")
                if capture:
                    if capture in found:
                        raise ValueError(f"Duplicate saved capture binding {capture}")
                    found[capture] = plan.parent
        return found

    def candidates(self, folder, device, *, ready_only=False):
        plan = read_json(folder / "plan.json")
        entries = device.entries() - set(plan["debug_baseline"])
        known = self.selected_captures()
        candidates = defaultdict(list)
        for entry in sorted(entries):
            if not BUNDLE.fullmatch(entry):
                continue
            files = set(device.bundle_files(entry))
            if "report.txt" not in files:
                continue
            body = device.read(f"{entry}/report.txt")
            if ready_only:
                if not {"still_raw.png", "still_overlay.png"} <= files or not body.endswith(b"\n"):
                    continue
                if "ir.json" not in files and b"\nno graph\n" not in body:
                    continue
                try:
                    if "ir.json" in files:
                        json.loads(device.read(f"{entry}/ir.json"))
                    fields = validate_report(body, entry)
                except (ValueError, UnicodeError):
                    continue
            else:
                fields = validate_report(body, entry)
            capture = fields["capture_id"]
            if capture in self.prior_captures:
                if not ready_only:
                    print("This export is from a photo already recorded in another session. Take a fresh photo.")
                continue
            if capture not in known or known[capture] == folder:
                candidates[capture].append(entry)
        return dict(candidates)

    def bind(self, folder, capture, entries, *, observed_failure=False, competing=None):
        if capture in self.prior_captures:
            raise ValueError("This photo was already recorded in a different session")
        if capture and capture in self.selected_captures():
            raise ValueError(f"The capture ID {capture} has already been used")
        if capture and (not entries or any(not BUNDLE.fullmatch(entry) for entry in entries)):
            raise ValueError("A capture needs at least one valid review bundle")
        if not capture and not observed_failure:
            raise ValueError("A capture ID or an explicitly observed failure is required")
        write_json(folder / "selection.json",
                   {"capture_id": capture, "review_entries": entries, "observed_failure": observed_failure,
                    "other_new_captures": competing or {}, "selected_utc": utc_now()})

    def retrieve(self, folder, device, current_entries=None, *, watch=False):
        plan = read_json(folder / "plan.json")
        selected = read_json(folder / "selection.json")
        capture = selected["capture_id"]
        if not capture:
            return
        raw = folder / "raw"
        for name in selected["review_entries"]:
            destination = raw / name
            complete = destination / "report.txt"
            if complete.exists():
                validate_report(complete.read_bytes(), name, capture)
                continue
            names = set(device.bundle_files(name))
            body = device.read(f"{name}/report.txt")
            validate_report(body, name, capture)
            for filename in REVIEW_FILES:
                if filename != "report.txt" and filename in names:
                    copy_fresh(destination / filename, device.read(f"{name}/{filename}"))
            copy_fresh(complete, body)  # mark the bundle complete only after the raw files exist
        current_entries = device.entries() if current_entries is None else current_entries
        remote_names = current_entries - set(plan["debug_baseline"])
        generated = set()
        for name in sorted(remote_names):
            match = RESULT.fullmatch(name)
            if not match or match[1] != capture:
                continue
            path = raw / name
            body = path.read_bytes() if path.exists() else device.read(name)
            if watch and not body.endswith(b"\n"):
                continue  # the result file is created before the app writes the report
            fields = validate_report(body, name, capture)
            if not path.exists():
                copy_fresh(path, body)
            entity = fields.get("entity_name", "")
            if fields.get("result_outcome") == "generated" and ENTITY.fullmatch(entity):
                generated.add(entity)
        if generated:
            new_vhdl = set(device.vhdl_names()) - set(plan["vhdl_baseline"])
            for entity in sorted(generated):
                matches = [name for name in new_vhdl if re.fullmatch(rf"{re.escape(entity)}(?:_\d+)?\.vhd", name)]
                if len(matches) == 1 and not (raw / matches[0]).exists():
                    data = device.vhdl(matches[0])
                    if data:
                        copy_fresh(raw / matches[0], data)

    def note(self, folder, conditions, notes, mapping=None):
        if conditions not in ("met", "deviation", "unknown"):
            raise ValueError("Capture conditions must be met, deviation or unknown")
        if conditions == "deviation" and not notes.strip():
            raise ValueError("Record the capture-condition or procedure deviation")
        if mapping is not None and not isinstance(mapping, dict):
            raise ValueError("A physical map must be a JSON object")
        revisions = sorted(folder.glob("note-*.json"))
        write_json(folder / f"note-{len(revisions)+1:04}.json",
                   {"capture_conditions": conditions, "notes": notes, "physical_map": mapping,
                    "recorded_utc": utc_now()})

    def result(self, case, folder, mapping=None):
        selected = read_json(folder / "selection.json")
        notes = sorted(folder.glob("note-*.json"))
        latest = (read_json(notes[-1]) if notes
                  else {"capture_conditions": "unknown", "notes": "", "physical_map": None})
        if mapping is None:
            mapping = latest["physical_map"]
        if selected["observed_failure"]:
            fields = {"status": DETECTION_FAILURE,
                      "differences": ["Operator observed an app capture/detection failure without a saved bundle"],
                      "suggested_map": {}, "correspondence": None}
        else:
            primary = folder / "raw" / selected["review_entries"][0]
            fields = compare_export(self.cases[case], primary, mapping)
            duplicates = [folder / "raw" / name for name in selected["review_entries"][1:]]
            for other in duplicates:
                a, b = primary / "ir.json", other / "ir.json"
                if a.is_file() != b.is_file() or (a.is_file() and a.read_bytes() != b.read_bytes()):
                    fields["status"] = MANUAL
                    fields["differences"].append("Conflicting IR in repeated saves of this capture")
                    break
        conditions = latest["capture_conditions"]
        procedure = {"met": "met", "deviation": "deviation", "unknown": "unverified"}[conditions]
        marker = fields.get("physical_evidence", {}).get("marker_size", {})
        size_status = marker.get("status")
        if size_status == "below_minimum":
            procedure = "deviation"
        elif size_status in ("borderline", "unverified") and fields["status"] == CORRECT and procedure == "met":
            procedure = "unverified"
        decision = fields["status"] if procedure == "met" else "procedure_issue"
        timing_count = len({match[2] for path in (folder / "raw").glob("result_*.txt")
                            if (match := RESULT.fullmatch(path.name))})
        return {**fields, "recognition": fields["status"], "procedure": procedure, "decision": decision,
                "capture_conditions": conditions, "notes": latest["notes"], "capture_id": selected["capture_id"],
                "timing_reports": timing_count}

    def write_reports(self, aggregator):
        rows = []
        for plan in self.attempts():
            folder = plan.parent
            meta = read_json(plan)
            case = meta["case"]
            name = folder.relative_to(self.root).as_posix()
            if (folder / "selection.json").is_file():
                assessment = self.result(case, folder)
                result_path = folder / "comparison.json"
                payload = (json.dumps(assessment, indent=2, ensure_ascii=False) + "\n").encode("utf-8")
                if not result_path.exists():
                    atomic_write(result_path, payload)
                elif result_path.read_bytes() != payload:
                    revisions = sorted(folder.glob("comparison-*.json"))
                    if not revisions or revisions[-1].read_bytes() != payload:
                        atomic_write(folder / f"comparison-{len(revisions)+1:04}.json", payload)
                row = {key: assessment.get(key, "") for key in RESULT_FIELDS}
                row["differences"] = " | ".join(assessment["differences"])
            else:
                row = {"decision": "not_yet_tested", "procedure": "unverified"}
            rows.append({**row, "case": case, "gate_count": len(self.cases[case]["gates"]),
                         "attempt": meta["attempt"], "evidence": name})
        recorded = {row["case"] for row in rows}
        for case, entry in sorted(self.cases.items()):
            if case not in recorded:
                rows.append({"case": case, "gate_count": len(entry["gates"]), "attempt": 1,
                             "decision": "not_yet_tested"})
        rows.sort(key=lambda row: (row["case"], row["attempt"]))
        write_csv(self.root / "results.csv", RESULT_FIELDS, rows)
        outcome = summarize_cases(self.cases, rows)
        if self.pilot_design:
            outcome["pilot_design"] = self.pilot_design
        if self.engineering_endorsement:
            endorsed = self.engineering_endorsement
            outcome["engineering_verification"] = endorsed
            if outcome["status"] == "complete":
                outcome["endorsed_thresholds_met"] = {
                    "first_attempt": outcome["first_attempt_pct"] >= endorsed["first_attempt_threshold_pct"],
                    "cumulative": outcome["cumulative_two_attempt_pct"] >= endorsed["cumulative_threshold_pct"],
                }
        atomic_write(self.root / "recognition-summary.json",
                     (json.dumps(outcome, indent=2) + "\n").encode(), replace=True)
        timing_rows, errors = timing_summary(self.root, rows, aggregator)
        write_csv(self.root / "timing.csv", TIMING_FIELDS, timing_rows)
        atomic_write(self.root / "timing-notes.txt", ("\n".join(errors) + ("\n" if errors else "")).encode(),
                     replace=True)
        return outcome


def write_csv(path, headings, rows):
    stream = StringIO(newline="")
    writer = csv.DictWriter(stream, fieldnames=headings)
    writer.writeheader()
    writer.writerows(rows)
    atomic_write(path, stream.getvalue().encode("utf-8-sig"), replace=True)


def summarize_cases(cases, rows):
    decisions = {(row["case"], row["attempt"]): row["decision"] for row in rows}
    counts = Counter()
    pending = {}
    for case in sorted(cases):
        first = decisions.get((case, 1), "not_yet_tested")
        second = decisions.get((case, 2), "not_yet_tested")
        counts["first_recorded"] += int(first != "not_yet_tested")
        counts["first_resolved"] += int(first in RESOLVED)
        counts["first_correct"] += int(first == CORRECT)
        if first == CORRECT:
            counts["cumulative_correct"] += 1
        elif first in FAILED and second in RESOLVED:
            counts["cumulative_correct"] += int(second == CORRECT)
        else:
            pending[case] = first if first not in RESOLVED else f"second_attempt_{second}"
    total = len(cases)
    return {"status": "incomplete" if pending else "complete", "denominator": total,
            "first_recorded": counts["first_recorded"], "first_resolved": counts["first_resolved"],
            "first_correct": counts["first_correct"], "cumulative_correct": counts["cumulative_correct"],
            "first_attempt_pct": 100 * counts["first_correct"] / total if counts["first_resolved"] == total else None,
            "cumulative_two_attempt_pct": None if pending else 100 * counts["cumulative_correct"] / total,
            "pending": pending}


def load_aggregator(path):
    spec = importlib.util.spec_from_file_location("arucogate_device_timings", path)
    aggregator = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(aggregator)
    return aggregator


def timing_summary(root, rows, aggregator):
    groups = defaultdict(list)
    output, notes = [], []
    for row in rows:
        if not row.get("capture_id"):
            continue
        folder = root / row["evidence"] / "raw"
        if not folder.is_dir():
            continue
        paths = []
        for path in aggregator.report_files([folder]):
            try:
                parsed = aggregator.read_report(path)
                if parsed is not None:
                    paths.append(path)
            except (OSError, ValueError) as error:
                notes.append(f"{path.relative_to(root)}: {error}")
        if not paths:
            continue
        groups["overall", "ALL"].extend(paths)
        groups["case", row["case"]].extend(paths)
        groups["gate_count", str(row["gate_count"])].extend(paths)
        if row["decision"] in RESOLVED:
            label = "correct" if row["decision"] == CORRECT else "recognition_failed"
            groups["recognition", label].extend(paths)
    for (kind, label), paths in sorted(groups.items()):
        try:
            samples, cases = aggregator.collect(sorted(set(paths)))
        except ValueError as error:
            notes.append(f"{kind}/{label}: {error}")
            continue
        for _, *values in aggregator.summarize(samples, cases, by_case=False):
            output.append(dict(zip(TIMING_FIELDS, (kind, label, *values))))
    return output, notes


def print_result(result):
    print(f"Recognition: {result['recognition']}. Procedure: {result['procedure']}.")
    marker = result.get("physical_evidence", {}).get("marker_size")
    if marker:
        side = marker["shortest_detected_side_px"]
        value = f"{side:.1f} px" if side is not None else "unavailable"
        print(f"  Shortest marker side {value}. Minimum {marker['minimum_required_px']:.0f} px. "
              f"{marker['status'].replace('_', ' ')}.")
    for line in result["differences"]:
        print(f"  {line}")


def capture_conditions():
    while True:
        answer, _, notes = input("Were the environmental capture conditions met? "
                                 "[y] yes, [d] deviation, [Enter] unknown. Add notes after y or d: ").strip().partition(" ")
        answer = answer.lower()
        if answer in ("", "y", "d"):
            return {"": "unknown", "y": "met", "d": "deviation"}[answer], notes.strip()


def record_observed_failure(session, folder):
    description = input("Describe the failure you saw on the phone, or leave blank to recheck: ").strip()
    if not description:
        return False
    taken = input("Was a photo taken and the failure observed during detection? [y/N]: ").strip().lower()
    conditions, notes = capture_conditions() if taken == "y" else ("deviation", "")
    if notes:
        description += " | " + notes
    if taken != "y":
        description = "Capture/detection sequence unconfirmed. " + description
    session.note(folder, conditions, description)
    session.bind(folder, None, [], observed_failure=True)
    return True


def choose_capture(session, folder, device, *, ready_only=False):
    while True:
        candidates = session.candidates(folder, device, ready_only=ready_only)
        if len(candidates) == 1:
            capture, entries = next(iter(candidates.items()))
            session.bind(folder, capture, entries)
            return True
        if candidates:
            options = list(candidates.items())
            for i, (capture, entries) in enumerate(options, 1):
                print(f"  {i}. {capture} [{', '.join(entries)}]")
            selection = input("Multiple new captures. Enter the intended capture number, or q to suspend: ").strip().lower()
            if selection.isdigit() and 1 <= int(selection) <= len(options):
                capture, entries = options[int(selection)-1]
                competing = {key: value for key, value in options if key != capture}
                session.bind(folder, capture, entries, competing=competing)
                return True
            if selection == "q":
                return False
        else:
            action = input("No new review bundle. [Enter] recheck, n no photo taken yet, f observed app failure, q suspend: ").strip().lower()
            if action == "q":
                return False
            if action == "n":
                print("If you have not pressed the shutter for this attempt, take its first photo now and save the review bundle.")
                input("Press Enter after the export toast to check again: ")
            if action == "f" and record_observed_failure(session, folder):
                return True


def start_watch(session):
    print("Confirm the shared capture setup and that you will check framing, angle and sharpness on each photo.")
    print("If a condition changes or a shot deviates, press d before saving debug files.")
    if input("[y] confirm for this block, [Enter] suspend: ").strip().lower() != "y":
        return None
    name = f"watch-attestation-{len(list(session.root.glob('watch-attestation-*.json')))+1:04}.json"
    write_json(session.root / name, {
        "recorded_utc": utc_now(),
        "scope": "Subsequent captures collected in this watch block without a reported deviation.",
        "operator_attestation": (
            "Shared setup meets the capture conditions. I will check each photograph's framing, angle "
            "and sharpness, and report deviations before saving debug files."
        ),
        "numeric_marker_size": "Checked on each captured still by the collector.",
    })
    return name


def watch_key():
    import msvcrt
    if not msvcrt.kbhit():
        return ""
    key = msvcrt.getwch()
    if key in ("\x00", "\xe0"):
        msvcrt.getwch()
        return ""
    return key.lower()


def watch_capture(session, folder, device, attestation):
    previous = {}
    print("Watching for Save debug files. [d] flag a deviation before saving, [f] report an app failure, [q] suspend.",
          flush=True)
    while True:
        key = watch_key()
        if key == "q":
            return False
        if key == "d":
            description = input("\nDescribe the deviation, or leave blank to keep watching: ").strip()
            if description:
                session.note(folder, "deviation", description)
                print("Deviation recorded. Save the debug files for this photo.", flush=True)
        if key == "f" and record_observed_failure(session, folder):
            return True
        candidates = session.candidates(folder, device, ready_only=True)
        if candidates and candidates == previous:
            if len(candidates) > 1:
                return choose_capture(session, folder, device, ready_only=True)
            capture, entries = next(iter(candidates.items()))
            if not any(folder.glob("note-*.json")):
                session.note(folder, "met", f"Operator confirmed conditions for this block in {attestation}.")
            session.bind(folder, capture, entries)
            return True
        previous = candidates
        time.sleep(0.65)


def reviewed_mapping(reference, primary, result):
    suggested = result["suggested_map"]
    if not (primary / "still_overlay.png").is_file():
        print("The review overlay is unavailable for a physical mapping check.")
        return None
    print(f"Review overlay: {primary / 'still_overlay.png'}")
    for gate in reference["gates"]:
        print(f"  {gate['id']} {gate['type']}, page center {gate.get('center', '?')}: {suggested.get(gate['id'], '?')}")
    for port in reference["ports"]:
        point = port.get("end") or port.get("anchor", "?")
        kind = "implicit input at U-bend" if port.get("implicit") else port["direction"] + " end"
        print(f"  {port['id']} {kind}, page location {point}: {suggested.get(port['id'], '?')}")
    for hint in review_hints((primary / "report.txt").read_text(encoding="utf-8-sig")):
        print("  " + hint)
    choice = "[y] verify shown map, " if suggested else ""
    action = input("Check the physical labels against the board and overlay. "
                   f"{choice}[m] enter a map, [Enter] defer: ").strip().lower()
    if action == "y" and suggested:
        return suggested
    if action == "m":
        entries = input("Enter all pairs, e.g. G1=node_1,I1=PORT:in_a,O1=PORT:out_z: ").strip()
        pairs = [item.split("=", 1) for item in entries.split(",")]
        if not all(len(pair) == 2 and all(value.strip() for value in pair) for pair in pairs):
            raise ValueError("Enter reference=observed pairs separated by commas")
        mapping = {key.strip(): value.strip() for key, value in pairs}
        if len(mapping) != len(pairs):
            raise ValueError("Reference labels in a physical map must be unique")
        return mapping
    return None


def prompt_review(session, case, folder):
    previous = session.result(case, folder)
    if previous["recognition"] != CORRECT:
        print_result(previous)
    selected = read_json(folder / "selection.json")
    conditions, entered = previous["capture_conditions"], ""
    if conditions == "unknown":
        conditions, entered = capture_conditions()
    elif conditions == "deviation":
        if input("A deviation is recorded. Correct the condition record? [y/N]: ").strip().lower() == "y":
            conditions, entered = capture_conditions()
    if selected.get("other_new_captures"):
        print("Other captures appeared after this attempt was prepared. Record a procedure deviation if another photo belongs to this attempt.")
    if previous["procedure"] != "met" and previous["notes"] and conditions == "met" and not entered:
        entered = input("Describe why the previous condition record is being corrected: ").strip()
        if not entered:
            conditions = previous["capture_conditions"]
    notes = entered or previous["notes"]
    while conditions == "deviation" and not notes:
        notes = input("Describe what deviated: ").strip()
    mapping = None
    if selected["capture_id"] and previous.get("requires_operator_mapping"):
        primary = folder / "raw" / selected["review_entries"][0]
        while True:
            try:
                mapping = reviewed_mapping(session.cases[case], primary, previous)
                if mapping is not None:
                    session.result(case, folder, mapping=mapping)
                break
            except ValueError as error:
                print(error)
    if mapping is None and (saved := sorted(folder.glob("note-*.json"))):
        mapping = read_json(saved[-1])["physical_map"]
    session.note(folder, conditions, notes, mapping)
    return session.result(case, folder)


def sync_saved_reports(session, device, *, watch=False):
    recorded = session.selected_captures()
    if recorded:
        remote = device.entries()
        for folder in recorded.values():
            session.retrieve(folder, device, remote, watch=watch)


def interactive(session, device, aggregator, case_filter, *, watch=False):
    sync_saved_reports(session, device, watch=watch)
    schedule = sorted(case_filter or session.cases)
    attestation = None
    if watch and any(session.next_action(case)[0] != "done" for case in schedule):
        attestation = start_watch(session)
        if not attestation:
            return
    for case in schedule:
        while True:
            action, n = session.next_action(case)
            folder = session.path(case, n)
            if action == "done":
                break
            print(f"\n{case} · photograph {n} · {len(session.cases[case]['gates'])} gate(s)")
            if action == "review":
                choice = input("[Enter] review saved attempt, s leave it pending, q suspend: ").strip().lower()
                if choice == "q":
                    return
                if choice == "s":
                    break
            else:
                if action == "capture":
                    if not watch:
                        choice = input("[Enter] prepare this board, s skip for now, q suspend: ").strip().lower()
                        if choice == "q":
                            return
                        if choice == "s":
                            break
                    folder = session.start(case, n, device.entries(), device.vhdl_names())
                    if watch:
                        print(f"{case} photograph {n} is ready. Take one fresh photo and save debug files.", flush=True)
                    else:
                        session.write_reports(aggregator)
                        print("Take one photo and review it on the phone. Save debug files even if recognition fails.")
                        print("If you independently approve, keep the prefilled entity name, confirm, and save the result timing report.")
                else:
                    print("An earlier attempt is pending. If the shutter was never pressed, take the planned photo.")
                    print("If you already took it, save the debug files for that photo.")
                if watch:
                    if not watch_capture(session, folder, device, attestation):
                        return
                else:
                    if input("Press Enter after the export toast(s), or q to suspend: ").strip().lower() == "q":
                        return
                    if not choose_capture(session, folder, device):
                        return
                session.retrieve(folder, device, watch=watch)
            result = session.result(case, folder)
            if not watch or action == "review" or result["capture_conditions"] == "unknown" or (
                    result["capture_conditions"] == "met" and result.get("requires_operator_mapping")):
                result = prompt_review(session, case, folder)
            print_result(result)
            session.write_reports(aggregator)
            if result["decision"] not in RESOLVED:
                if watch:
                    print(f"{case} is held for review. Its recorded attempt is preserved.", flush=True)
                    if result["capture_conditions"] == "deviation":
                        print("Watch block ended. Resume and confirm conditions for the next block.", flush=True)
                        return
                break


def main():
    here = Path(__file__).resolve().parent
    repo = here.parent.parent
    formal = here / "reference" / "c01-c40.json"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode", choices=("physical", "pilot", "engineering", "formal"), required=True)
    parser.add_argument("--session", required=True)
    parser.add_argument("--evidence-root", type=Path, required=True)
    parser.add_argument("--adb", required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--build-commit", required=True)
    parser.add_argument("--references", type=Path, default=formal)
    parser.add_argument("--formal-approval", type=Path)
    parser.add_argument("--engineering-endorsement", type=Path)
    parser.add_argument("--case", action="append")
    parser.add_argument("--reuse-printed-pilot", action="store_true",
                        help="Run the designated eight-case pilot on fresh photos of existing printed arrangements")
    parser.add_argument("--watch-debug", action="store_true",
                        help="Watch for saved debug bundles in an interactive engineering run")
    args = parser.parse_args()
    try:
        if args.watch_debug and (args.mode != "engineering" or os.name != "nt" or not sys.stdin.isatty()):
            raise ValueError("Watch mode requires an interactive Windows console and an engineering session")
        if args.mode == "engineering" and (args.case or args.formal_approval):
            raise ValueError("Engineering verification uses the full 40-case schedule and its technical endorsement")
        if args.engineering_endorsement and args.mode != "engineering":
            raise ValueError("--engineering-endorsement is available only in engineering mode")
        if not SAFE.fullmatch(args.session):
            raise ValueError("Session name must be 1–64 letters, digits, dashes or underscores")
        evidence = args.evidence_root.resolve()
        if evidence.is_relative_to(repo):
            raise ValueError("Use an evidence root outside the source checkout")
        references, raw = checked_references(args.references, args.mode, formal, args.formal_approval,
                                              reuse_printed_pilot=args.reuse_printed_pilot)
        endorsement = (read_engineering_endorsement(args.engineering_endorsement, args.session, raw)
                       if args.mode == "engineering" else None)
        cases = {case.upper() for case in (args.case or [])}
        if not cases <= set(references["cases"]):
            raise ValueError("Unknown case: " + ", ".join(sorted(cases - set(references["cases"]))))
        if not re.fullmatch(r"[a-fA-F0-9]{7,40}", args.build_commit):
            raise ValueError("Provide the Git commit used to build the installed APK")
        revision = subprocess.check_output(
            ["git", "-C", str(repo), "rev-parse", "--verify", f"{args.build_commit}^{{commit}}"], text=True).strip()
        device = Device(args.adb, args.serial)
        build = device.build_metadata(repo)
        build["git_commit"] = revision
        build["git_build_provenance"] = "operator-supplied build commit"
        build["mode"] = args.mode
        if endorsement:
            build["engineering_endorsement"] = endorsement
        if args.formal_approval:
            build["formal_approval"] = read_json(args.formal_approval)
        root = evidence / args.mode / args.session
        aggregator = load_aggregator(here.parent / "device-timing" / "aggregate_timings.py")
        with session_lock(root):
            session = Session(root, references, raw, build)
            print(f"{args.mode} evidence: {root}")
            if endorsement:
                print("Pre-acceptance engineering verification. Manager confirmation outstanding.")
                print(f"Frozen technical thresholds: {endorsement['first_attempt_threshold_pct']}% first attempt, "
                      f"{endorsement['cumulative_threshold_pct']}% cumulative.")
            print(f"Build {revision[:12]} on {build['model']} ({build['serial']})")
            print("CC-01–CC-06: even diffuse light, clear markers, matte light surface and dark wires, all content visible,")
            print("approximately parallel, each marker at least 40 px on its shortest side after resizing (provisional), and a sharp photo.")
            try:
                interactive(session, device, aggregator, cases, watch=args.watch_debug)
            except (EOFError, KeyboardInterrupt):
                print("\nSession suspended. Reuse this command to resume.")
            finally:
                if args.watch_debug:
                    try:
                        sync_saved_reports(session, device, watch=True)
                    except (OSError, ValueError, subprocess.SubprocessError) as error:
                        print(f"Could not check for late result timing reports. Resume to try again. {error}")
                report = session.write_reports(aggregator)
                print(f"Progress: {report['first_resolved']}/{report['denominator']} resolved first attempts, "
                      f"{report['first_correct']} first-attempt matches, {report['cumulative_correct']} cumulative matches.")
                if report["status"] == "complete":
                    print(f"First-attempt rate {report['first_attempt_pct']:.2f}%. "
                          f"Cumulative two-attempt rate {report['cumulative_two_attempt_pct']:.2f}%.")
                else:
                    print("Assessment is incomplete. See recognition-summary.json for pending cases.")
    except (OSError, ValueError, KeyError, TypeError, subprocess.SubprocessError) as error:
        parser.exit(2, f"{error}\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
