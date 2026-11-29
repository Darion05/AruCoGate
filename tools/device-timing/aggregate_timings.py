#!/usr/bin/env python3
"""Summarize AruCoGate still-capture and result reports as CSV (Python 3.9+)."""

import argparse
import csv
import math
from pathlib import Path
import re
from statistics import mean, median
import sys


CASE = re.compile(r"^c(0[1-9]|[123][0-9]|40)(?:_|$)", re.IGNORECASE)
METADATA = {"timing_version", "capture_id", "result_attempt", "entity_name"}
RESULT_STAGES = {
    "ir_serialize_and_save", "ir_read_back", "p8b_parse_and_validate",
    "vhdl_generate_and_save", "confirm_to_result", "approval_to_result", "retry_to_result",
}


def report_files(inputs):
    files = set()
    for path in inputs:
        if path.is_dir():
            files.update(path.rglob("report.txt"))
            files.update(path.rglob("result_*.txt"))
        elif path.is_file():
            files.add(path)
        else:
            raise ValueError(f"Input does not exist: {path}")
    return sorted(files)


def read_report(path):
    fields = {}
    stages = {}
    for line in path.read_text(encoding="utf-8-sig").splitlines():
        key, _, value = line.partition("=")
        if key in METADATA:
            fields[key] = value
        elif key.startswith("timing_ns."):
            elapsed = int(value)
            if elapsed < 0:
                raise ValueError("negative elapsed time")
            stages[key.removeprefix("timing_ns.")] = elapsed
    if not fields and not stages:
        return None  # Older review reports did not contain device timings.
    if fields.get("timing_version") != "1" or not fields.get("capture_id") or not stages:
        raise ValueError("missing or unsupported timing report fields")
    return fields, stages


def collect(paths):
    samples = {}
    cases = {}
    for path in paths:
        try:
            report = read_report(path)
            if report is None:
                continue
            fields, stages = report
            capture = fields["capture_id"]
            attempt = int(fields.get("result_attempt", "0"))
            if attempt < 0 or ("result_attempt" in fields and attempt == 0):
                raise ValueError("invalid result attempt")
            # An explicit case folder also covers captures that failed before naming.
            candidates = [*reversed(path.parent.parts), fields.get("entity_name", "")]
            matches = [match for name in candidates if (match := CASE.match(name))]
            if matches:
                case = "C" + matches[0].group(1)
                if cases.setdefault(capture, case) != case:
                    raise ValueError(f"conflicting case labels for capture {capture}")
            for stage, elapsed in stages.items():
                if stage in RESULT_STAGES and not attempt:
                    raise ValueError(f"missing result attempt for {stage}")
                key = (capture, attempt if stage in RESULT_STAGES else 0, stage)
                if samples.setdefault(key, elapsed) != elapsed:
                    raise ValueError(f"conflicting duplicate timing for {stage}")
        except (OSError, ValueError) as error:
            raise ValueError(f"{path}: {error}") from error
    if not samples:
        raise ValueError("No device timing samples found")
    return samples, cases


def summarize(samples, cases, by_case):
    groups = {}
    for (capture, _attempt, stage), nanos in samples.items():
        groups.setdefault(("ALL", stage), []).append(nanos)
        if by_case:
            groups.setdefault((cases.get(capture, "UNLABELLED"), stage), []).append(nanos)
    for (case, stage), samples in sorted(groups.items()):
        times = sorted(samples)
        # Nearest-rank p95, including for a single sample.
        p95 = times[math.ceil(0.95 * len(times)) - 1]
        stats = (times[0], mean(times), median(times), p95, times[-1])
        yield case, stage, len(times), *(f"{value / 1_000_000:.6f}" for value in stats)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="+", type=Path, help="Report files or directories to search")
    parser.add_argument("--by-case", action="store_true", help="Also report each C01–C40 case")
    args = parser.parse_args()
    try:
        samples, cases = collect(report_files(args.paths))
    except ValueError as error:
        parser.exit(2, f"{error}\n")
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(("case", "stage", "count", "min_ms", "mean_ms", "median_ms", "p95_ms", "max_ms"))
    writer.writerows(summarize(samples, cases, args.by_case))


if __name__ == "__main__":
    main()
